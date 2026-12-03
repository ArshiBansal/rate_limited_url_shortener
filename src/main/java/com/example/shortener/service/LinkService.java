package com.example.shortener.service;

import com.example.shortener.api.LinkRequests;
import com.example.shortener.api.LinkResponses;
import com.example.shortener.domain.ShortLink;
import com.example.shortener.repository.LinkClickRepository;
import com.example.shortener.repository.ShortLinkRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.hibernate.exception.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

@Service
public class LinkService {
    private static final String ALIAS_PRIMARY_KEY_CONSTRAINT = "short_links_pkey";
    private static final Logger log = LoggerFactory.getLogger(LinkService.class);
    private static final Pattern ALIAS_PATTERN = Pattern.compile("[A-Za-z0-9_-]{3,32}");
    private static final String CACHE_PREFIX = "short-link:";
    private static final Duration DEFAULT_CACHE_TTL = Duration.ofHours(24);
    private static final char[] ALPHABET = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ".toCharArray();
    private static final SecureRandom RANDOM = new SecureRandom();

    private final ShortLinkRepository links;
    private final LinkClickRepository clicks;
    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final String publicBaseUrl;

    public LinkService(
            ShortLinkRepository links,
            LinkClickRepository clicks,
            StringRedisTemplate redis,
            ObjectMapper objectMapper,
            @Value("${app.public-base-url:http://localhost:8080}") String publicBaseUrl) {
        this.links = links;
        this.clicks = clicks;
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.publicBaseUrl = publicBaseUrl.replaceAll("/+$", "");
    }

    @Transactional
    public LinkResponses.Link create(LinkRequests.CreateLink request) {
        String originalUrl = UrlValidator.validate(request.originalUrl());
        if (request.expiresAt() != null && !request.expiresAt().isAfter(Instant.now())) {
            throw new IllegalArgumentException("expiresAt must be in the future");
        }

        String requestedAlias = request.customAlias();
        if (requestedAlias != null && !requestedAlias.isBlank() && !ALIAS_PATTERN.matcher(requestedAlias).matches()) {
            throw new IllegalArgumentException("customAlias must be 3-32 letters, numbers, underscores, or hyphens");
        }
        String alias = requestedAlias == null || requestedAlias.isBlank() ? generateAlias() : requestedAlias;
        if (links.existsById(alias)) {
            throw new LinkConflictException("The requested alias is already in use");
        }

        ShortLink link = new ShortLink(alias, originalUrl, request.expiresAt());
        try {
            return toResponse(links.saveAndFlush(link));
        } catch (DataIntegrityViolationException exception) {
            if (isAliasPrimaryKeyViolation(exception)) {
                throw new LinkConflictException("The requested alias is already in use");
            }
            throw exception;
        }
    }

    @Transactional(readOnly = true)
    public Page<LinkResponses.Link> list(Pageable pageable) {
        return links.findAllByOrderByCreatedAtDesc(pageable).map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public LinkResponses.Link get(String alias) {
        return toResponse(requireActive(alias));
    }

    @Transactional
    public void deactivate(String alias) {
        ShortLink link = requireActive(alias);
        link.deactivate();
        links.save(link);
        try {
            redis.delete(CACHE_PREFIX + alias);
        } catch (DataAccessException exception) {
            log.warn("Redis cache invalidation failed for alias {}; database state remains authoritative", alias, exception);
        }
    }

    @Transactional
    public String resolveAndRecordClick(String alias) {
        Optional<CachedLink> cachedLink = getCached(alias);
        CachedLink cached;
        if (cachedLink.isPresent()) {
            if (!links.existsActiveAndUnexpired(alias, Instant.now())) {
                throw new LinkNotFoundException(alias);
            }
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
        ShortLink link = requireActive(alias);
        Instant from = Instant.now().minus(Duration.ofDays(30));
        List<LinkResponses.DailyClicks> daily = clicks.findDailyClicks(alias, from).stream()
                .map(item -> new LinkResponses.DailyClicks(item.getDay(), item.getClicks()))
                .toList();
        return new LinkResponses.LinkStats(alias, link.getClickCount(), link.getLastClickedAt(), daily);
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
            log.warn("Redis cache read failed; falling back to PostgreSQL for alias {}", alias, exception);
            return Optional.empty();
        } catch (JsonProcessingException exception) {
            log.warn("Invalid Redis cache entry for alias {}; falling back to PostgreSQL", alias, exception);
            return Optional.empty();
        }
    }

    private CachedLink loadAndCache(String alias) {
        ShortLink link = requireActive(alias);
        CachedLink cached = new CachedLink(link.getOriginalUrl(), link.getExpiresAt());
        Duration ttl = DEFAULT_CACHE_TTL;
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
            log.warn("Redis cache write failed; serving alias {} from PostgreSQL", alias, exception);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not encode cached link", exception);
        }
        return cached;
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
