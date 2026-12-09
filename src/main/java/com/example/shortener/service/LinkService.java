package com.example.shortener.service;

import com.example.shortener.api.LinkRequests;
import com.example.shortener.api.LinkResponses;
import com.example.shortener.config.ShortenerMetrics;
import com.example.shortener.config.ShortenerMetrics.RedisOperation;
import com.example.shortener.domain.ShortLink;
import com.example.shortener.domain.IdempotencyRecord;
import com.example.shortener.repository.IdempotencyRecordRepository;
import com.example.shortener.repository.LinkClickRepository;
import com.example.shortener.repository.ShortLinkRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.hibernate.exception.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.HexFormat;
import java.util.regex.Pattern;

@Service
public class LinkService {
    private static final String ALIAS_PRIMARY_KEY_CONSTRAINT = "short_links_pkey";
    private static final Logger log = LoggerFactory.getLogger(LinkService.class);
    private static final Pattern ALIAS_PATTERN = Pattern.compile("[A-Za-z0-9_-]{3,32}");
    private static final String CACHE_PREFIX = "short-link:v2:";
    private static final Duration MAX_CACHE_TTL = Duration.ofSeconds(5);
    private static final String DEFAULT_OWNER_ID = "00000000-0000-0000-0000-000000000001";
    private static final char[] ALPHABET = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ".toCharArray();
    private static final SecureRandom RANDOM = new SecureRandom();

    private final ShortLinkRepository links;
    private final LinkClickRepository clicks;
    private final IdempotencyRecordRepository idempotencyRecords;
    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final String publicBaseUrl;
    private final ShortenerMetrics metrics;

    @Autowired
    public LinkService(
            ShortLinkRepository links,
            LinkClickRepository clicks,
            IdempotencyRecordRepository idempotencyRecords,
            StringRedisTemplate redis,
            ObjectMapper objectMapper,
            @Value("${app.public-base-url:http://localhost:8080}") String publicBaseUrl,
            ShortenerMetrics metrics) {
        this.links = links;
        this.clicks = clicks;
        this.idempotencyRecords = idempotencyRecords;
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.publicBaseUrl = publicBaseUrl.replaceAll("/+$", "");
        this.metrics = metrics;
    }

    public LinkService(
            ShortLinkRepository links,
            LinkClickRepository clicks,
            IdempotencyRecordRepository idempotencyRecords,
            StringRedisTemplate redis,
            ObjectMapper objectMapper,
            String publicBaseUrl) {
        this(links, clicks, idempotencyRecords, redis, objectMapper, publicBaseUrl,
                new ShortenerMetrics(new SimpleMeterRegistry()));
    }

    public LinkService(
            ShortLinkRepository links,
            LinkClickRepository clicks,
            StringRedisTemplate redis,
            ObjectMapper objectMapper,
            String publicBaseUrl) {
        this(links, clicks, null, redis, objectMapper, publicBaseUrl);
    }

    @Transactional
    public LinkResponses.Link create(LinkRequests.CreateLink request) {
        return create(request, DEFAULT_OWNER_ID, null);
    }

    @Transactional
    public LinkResponses.Link create(LinkRequests.CreateLink request, String ownerId, String idempotencyKey) {
        String originalUrl = UrlValidator.validate(request.originalUrl());
        if (request.expiresAt() != null && !request.expiresAt().isAfter(Instant.now())) {
            throw new IllegalArgumentException("expiresAt must be in the future");
        }
        validateIdempotencyKey(idempotencyKey);

        String requestedAlias = request.customAlias();
        if (requestedAlias != null && !requestedAlias.isBlank() && !ALIAS_PATTERN.matcher(requestedAlias).matches()) {
            throw new IllegalArgumentException("customAlias must be 3-32 letters, numbers, underscores, or hyphens");
        }
        String requestHash = requestHash(originalUrl, requestedAlias, request.expiresAt());
        if (idempotencyKey != null) {
            int inserted = idempotencyRecords.insertIfAbsent(ownerId, idempotencyKey, requestHash);
            if (inserted == 0) {
                IdempotencyRecord existing = idempotencyRecords.findByOwnerIdAndIdempotencyKey(ownerId, idempotencyKey)
                        .orElseThrow(() -> new IllegalStateException("Idempotency record disappeared"));
                if (!existing.getRequestHash().equals(requestHash)) {
                    throw new LinkConflictException("Idempotency-Key was already used with a different request");
                }
                if (existing.getAlias() == null) {
                    throw new IllegalStateException("Idempotency record has no associated link");
                }
                return toResponse(links.findById(existing.getAlias())
                        .orElseThrow(() -> new IllegalStateException("Idempotent link no longer exists")));
            }
        }

        String alias = requestedAlias == null || requestedAlias.isBlank() ? generateAlias() : requestedAlias;
        if (links.existsById(alias)) {
            throw new LinkConflictException("The requested alias is already in use");
        }

        ShortLink link = new ShortLink(alias, originalUrl, request.expiresAt(), ownerId);
        try {
            ShortLink saved = links.saveAndFlush(link);
            if (idempotencyKey != null) {
                IdempotencyRecord record = idempotencyRecords
                        .findByOwnerIdAndIdempotencyKey(ownerId, idempotencyKey)
                        .orElseThrow(() -> new IllegalStateException("Idempotency record disappeared"));
                record.setAlias(saved.getAlias());
                idempotencyRecords.save(record);
            }
            return toResponse(saved);
        } catch (DataIntegrityViolationException exception) {
            if (isAliasPrimaryKeyViolation(exception)) {
                throw new LinkConflictException("The requested alias is already in use");
            }
            throw exception;
        }
    }

    @Transactional
    public List<LinkResponses.Link> createBulk(List<LinkRequests.CreateLink> requests, String ownerId) {
        return requests.stream().map(request -> create(request, ownerId, null)).toList();
    }

    @Transactional(readOnly = true)
    public Page<LinkResponses.Link> list(Pageable pageable) {
        return list(DEFAULT_OWNER_ID, pageable);
    }

    @Transactional(readOnly = true)
    public Page<LinkResponses.Link> list(String ownerId, Pageable pageable) {
        return links.findAllByOwnerId(ownerId, pageable).map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public LinkResponses.Link get(String alias) {
        return get(DEFAULT_OWNER_ID, alias);
    }

    @Transactional(readOnly = true)
    public LinkResponses.Link get(String ownerId, String alias) {
        return toResponse(requireOwnedActive(ownerId, alias));
    }

    @Transactional
    public void deactivate(String alias) {
        deactivate(DEFAULT_OWNER_ID, alias);
    }

    @Transactional
    public void deactivate(String ownerId, String alias) {
        ShortLink link = requireOwnedActive(ownerId, alias);
        link.deactivate();
        links.save(link);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    invalidateCache(alias);
                }
            });
        } else {
            invalidateCache(alias);
        }
    }

    @Transactional
    public void purgeData(String ownerId, String alias) {
        ShortLink link = links.findByAliasAndOwnerId(alias, ownerId)
                .orElseThrow(() -> new LinkNotFoundException(alias));
        clicks.deleteAllByAlias(alias);
        if (idempotencyRecords != null) {
            idempotencyRecords.deleteAllByOwnerIdAndAlias(ownerId, alias);
        }
        link.purgeClickAnalytics();
        links.save(link);
    }

    @Transactional
    public void disableForAbuse(String alias) {
        ShortLink link = links.findById(alias).orElseThrow(() -> new LinkNotFoundException(alias));
        link.deactivateForAbuse();
        links.save(link);
        invalidateAfterCommit(alias);
    }

    @Transactional(readOnly = true)
    public void validateAbuseReportTarget(String alias) {
        links.findById(alias).orElseThrow(() -> new LinkNotFoundException(alias));
    }

    @Transactional
    public void reactivateAbuseDisabled(String ownerId, String alias) {
        ShortLink link = links.findByAliasAndOwnerId(alias, ownerId)
                .orElseThrow(() -> new LinkNotFoundException(alias));
        reactivateIfEligible(link, alias);
    }

    @Transactional
    public void reactivateAbuseDisabledByAdmin(String alias) {
        ShortLink link = links.findById(alias).orElseThrow(() -> new LinkNotFoundException(alias));
        reactivateIfEligible(link, alias);
    }

    @Transactional
    public void dismissAbuseReportByAdministrator(String alias) {
        ShortLink link = links.findById(alias).orElseThrow(() -> new LinkNotFoundException(alias));
        if (link.isAbuseDisabled()
                && (link.getExpiresAt() == null || link.getExpiresAt().isAfter(Instant.now()))) {
            link.reactivateFromAbuse();
            links.save(link);
            invalidateAfterCommit(alias);
        }
    }

    @Transactional
    public String resolveAndRecordClick(String alias) {
        Optional<CachedLink> cachedLink = getCached(alias);
        CachedLink cached;
        if (cachedLink.isPresent()) {
            cached = cachedLink.get();
        } else {
            cached = loadAndCache(alias);
        }
        Instant now = Instant.now();
        clicks.recordClick(alias, now);
        links.recordClick(alias, now);
        return cached.originalUrl();
    }

    @Transactional(readOnly = true)
    public LinkResponses.LinkStats stats(String alias) {
        LocalDate to = LocalDate.now(ZoneOffset.UTC);
        return stats(DEFAULT_OWNER_ID, alias, to.minusDays(29), to);
    }

    @Transactional(readOnly = true)
    public LinkResponses.LinkStats stats(String ownerId, String alias, LocalDate from, LocalDate to) {
        LocalDate end = to == null ? LocalDate.now(ZoneOffset.UTC) : to;
        LocalDate start = from == null ? end.minusDays(29) : from;
        if (start.isAfter(end)) {
            throw new IllegalArgumentException("from must be on or before to");
        }
        if (Duration.between(start.atStartOfDay(), end.plusDays(1).atStartOfDay()).toDays() > 366) {
            throw new IllegalArgumentException("Analytics date range must not exceed 366 days");
        }

        ShortLink link = requireOwnedActive(ownerId, alias);
        Instant fromInstant = start.atStartOfDay().toInstant(ZoneOffset.UTC);
        Instant untilInstant = end.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC);
        List<LinkResponses.DailyClicks> daily = clicks.findDailyClicksBetween(alias, fromInstant, untilInstant).stream()
                .map(item -> new LinkResponses.DailyClicks(item.getDay(), item.getClicks()))
                .toList();
        return new LinkResponses.LinkStats(alias, link.getClickCount(), link.getLastClickedAt(), start, end, daily);
    }

    private ShortLink requireOwnedActive(String ownerId, String alias) {
        ShortLink link = links.findByAliasAndOwnerId(alias, ownerId)
                .filter(ShortLink::isActive)
                .orElseThrow(() -> new LinkNotFoundException(alias));
        if (link.getExpiresAt() != null && !link.getExpiresAt().isAfter(Instant.now())) {
            throw new LinkNotFoundException(alias);
        }
        return link;
    }

    private ShortLink requireActive(String alias) {
        ShortLink link = links.findById(alias)
                .filter(ShortLink::isActive)
                .orElseThrow(() -> new LinkNotFoundException(alias));
        if (link.getExpiresAt() != null && !link.getExpiresAt().isAfter(Instant.now())) {
            throw new LinkNotFoundException(alias);
        }
        return link;
    }

    private void reactivateIfEligible(ShortLink link, String alias) {
        if (!link.isAbuseDisabled()) {
            throw new LinkConflictException("Link is not disabled for abuse");
        }
        if (link.getExpiresAt() != null && !link.getExpiresAt().isAfter(Instant.now())) {
            throw new LinkNotFoundException(alias);
        }
        link.reactivateFromAbuse();
        links.save(link);
        invalidateAfterCommit(alias);
    }

    private void invalidateAfterCommit(String alias) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    invalidateCache(alias);
                }
            });
        } else {
            invalidateCache(alias);
        }
    }

    private Optional<CachedLink> getCached(String alias) {
        try {
            String value = redis.opsForValue().get(CACHE_PREFIX + alias);
            if (value == null) {
                return Optional.empty();
            }
            CachedLink cached = objectMapper.readValue(value, CachedLink.class);
            if (cached.expiresAt() != null && !cached.expiresAt().isAfter(Instant.now())) {
                redis.delete(CACHE_PREFIX + alias);
                throw new LinkNotFoundException(alias);
            }
            return Optional.of(cached);
        } catch (DataAccessException exception) {
            metrics.redisFailure(RedisOperation.CACHE_READ);
            log.warn("Redis cache read failed; falling back to PostgreSQL for alias {}", alias, exception);
            return Optional.empty();
        } catch (JsonProcessingException exception) {
            log.warn("Invalid Redis cache entry for alias {}; falling back to PostgreSQL", alias, exception);
            return Optional.empty();
        }
    }

    private void invalidateCache(String alias) {
        try {
            redis.delete(CACHE_PREFIX + alias);
        } catch (DataAccessException exception) {
            metrics.redisFailure(RedisOperation.CACHE_INVALIDATION);
            log.warn("Redis cache invalidation failed for alias {}; stale state is bounded by cache TTL",
                    alias, exception);
        }
    }

    private CachedLink loadAndCache(String alias) {
        ShortLink link = requireActive(alias);
        CachedLink cached = new CachedLink(link.getOriginalUrl(), link.getExpiresAt());
        Duration ttl = MAX_CACHE_TTL;
        if (link.getExpiresAt() != null) {
            Duration untilExpiry = Duration.between(Instant.now(), link.getExpiresAt());
            if (untilExpiry.isNegative() || untilExpiry.isZero()) {
                throw new LinkNotFoundException(alias);
            }
            if (untilExpiry.compareTo(ttl) < 0) {
                ttl = untilExpiry;
            }
        }
        try {
            redis.opsForValue().set(CACHE_PREFIX + alias, objectMapper.writeValueAsString(cached), ttl);
        } catch (DataAccessException exception) {
            metrics.redisFailure(RedisOperation.CACHE_WRITE);
            log.warn("Redis cache write failed; serving alias {} from PostgreSQL", alias, exception);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not encode cached link", exception);
        }
        return cached;
    }

    private String requestHash(String originalUrl, String alias, Instant expiresAt) {
        String canonical = originalUrl + "\n" + (alias == null ? "" : alias) + "\n"
                + (expiresAt == null ? "" : expiresAt.toString());
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private void validateIdempotencyKey(String key) {
        if (key != null && !key.matches("[A-Za-z0-9._:-]{1,128}")) {
            throw new IllegalArgumentException("Idempotency-Key must be 1-128 safe ASCII characters");
        }
        if (key != null && idempotencyRecords == null) {
            throw new IllegalStateException("Idempotency support is not configured");
        }
    }

    private LinkResponses.Link toResponse(ShortLink link) {
        return new LinkResponses.Link(
                link.getAlias(),
                link.getOriginalUrl(),
                publicBaseUrl + "/" + link.getAlias(),
                link.getCreatedAt(),
                link.getExpiresAt(),
                link.isActive(),
                link.getClickCount(),
                link.getLastClickedAt());
    }

    private String generateAlias() {
        for (int attempt = 0; attempt < 10; attempt++) {
            StringBuilder alias = new StringBuilder(7);
            for (int i = 0; i < 7; i++) {
                alias.append(ALPHABET[RANDOM.nextInt(ALPHABET.length)]);
            }
            if (!links.existsById(alias.toString())) {
                return alias.toString();
            }
        }
        throw new IllegalStateException("Could not allocate a unique short-link alias");
    }

    private boolean isAliasPrimaryKeyViolation(DataIntegrityViolationException exception) {
        Throwable cause = exception;
        while (cause != null) {
            if (cause instanceof ConstraintViolationException violation
                    && ALIAS_PRIMARY_KEY_CONSTRAINT.equals(violation.getConstraintName())) {
                return true;
            }
            cause = cause.getCause();
        }
        return false;
    }

    private record CachedLink(String originalUrl, Instant expiresAt) {
    }
}
