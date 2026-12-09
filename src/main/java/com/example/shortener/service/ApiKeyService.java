package com.example.shortener.service;

import com.example.shortener.config.ApiKeyInterceptor;
import com.example.shortener.config.ApiKeyPrincipal;
import com.example.shortener.domain.ApiKey;
import com.example.shortener.domain.ApiKeyAuditEvent;
import com.example.shortener.domain.LinkOwner;
import com.example.shortener.repository.ApiKeyAuditEventRepository;
import com.example.shortener.repository.ApiKeyRepository;
import com.example.shortener.repository.LinkOwnerRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

@Service
public class ApiKeyService {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Duration KEY_LIFETIME = Duration.ofDays(90);

    private final ApiKeyRepository apiKeys;
    private final LinkOwnerRepository owners;
    private final ApiKeyAuditEventRepository auditEvents;

    public ApiKeyService(
            ApiKeyRepository apiKeys,
            LinkOwnerRepository owners,
            ApiKeyAuditEventRepository auditEvents) {
        this.apiKeys = apiKeys;
        this.owners = owners;
        this.auditEvents = auditEvents;
    }

    @Transactional
    public KeyCreated createOwner(String name, String actorKeyId, Set<String> requestedScopes) {
        String ownerId = UUID.randomUUID().toString();
        owners.save(new LinkOwner(ownerId, name.trim()));
        return createKey(ownerId, actorKeyId, "Initial key", requestedScopes, ApiKeyPrincipal.ALL_SCOPES);
    }

    @Transactional
    public KeyCreated createKey(
            String ownerId,
            String actorKeyId,
            String name,
            Set<String> requestedScopes,
            Set<String> actorScopes) {
        Set<String> scopes = normalizeScopes(requestedScopes, actorScopes);
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String token = "sk_" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        ApiKey key = new ApiKey(
                UUID.randomUUID().toString(),
                ownerId,
                ApiKeyInterceptor.hash(token),
                name.trim(),
                scopes,
                Instant.now().plus(KEY_LIFETIME));
        apiKeys.saveAndFlush(key);
        auditEvents.save(new ApiKeyAuditEvent(ownerId, key.getId(), actorKeyId, "CREATED"));
        return new KeyCreated(
                key.getId(), ownerId, key.getName(), token, key.getCreatedAt(), key.getExpiresAt(), sorted(scopes));
    }

    @Transactional
    public void revokeKey(String ownerId, String keyId, String actorKeyId) {
        ApiKey key = apiKeys.findByIdAndOwnerIdAndActiveTrue(keyId, ownerId)
                .orElseThrow(() -> new ApiKeyNotFoundException(keyId));
        key.revoke();
        apiKeys.save(key);
        auditEvents.save(new ApiKeyAuditEvent(ownerId, keyId, actorKeyId, "REVOKED"));
    }

    @Transactional(readOnly = true)
    public Page<KeyMetadata> listKeys(String ownerId, Pageable pageable) {
        return apiKeys.findAllByOwnerId(ownerId, pageable).map(key -> new KeyMetadata(
                key.getId(),
                key.getName(),
                key.isActive() && key.getExpiresAt().isAfter(Instant.now()),
                key.getCreatedAt(),
                key.getExpiresAt(),
                key.getLastUsedAt(),
                key.getRevokedAt(),
                sorted(key.getScopes())));
    }

    @Transactional(readOnly = true)
    public Page<AuditEvent> listAuditEvents(String ownerId, Pageable pageable) {
        return auditEvents.findAllByOwnerIdOrderByOccurredAtDescIdDesc(ownerId, pageable)
                .map(event -> new AuditEvent(
                        event.getId(),
                        event.getKeyId(),
                        event.getActorKeyId(),
                        event.getEventType(),
                        event.getOccurredAt()));
    }

    private Set<String> normalizeScopes(Set<String> requestedScopes, Set<String> actorScopes) {
        Set<String> scopes = requestedScopes == null
                ? ApiKeyPrincipal.DEFAULT_SCOPES
                : requestedScopes;
        if (scopes.isEmpty() || scopes.stream().anyMatch(scope -> scope == null)) {
            throw new IllegalArgumentException("At least one valid scope is required");
        }
        scopes = Set.copyOf(scopes);
        if (!ApiKeyPrincipal.ALL_SCOPES.containsAll(scopes)) {
            throw new IllegalArgumentException("Scopes must be links:read, links:write, or keys:manage");
        }
        if (!actorScopes.containsAll(scopes)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "API keys cannot grant scopes the caller does not have");
        }
        return scopes;
    }

    private List<String> sorted(Set<String> scopes) {
        return List.copyOf(new TreeSet<>(scopes));
    }

    public record KeyCreated(
            String keyId,
            String ownerId,
            String name,
            String apiKey,
            Instant createdAt,
            Instant expiresAt,
            List<String> scopes) {
    }

    public record KeyMetadata(
            String keyId,
            String name,
            boolean active,
            Instant createdAt,
            Instant expiresAt,
            Instant lastUsedAt,
            Instant revokedAt,
            List<String> scopes) {
    }

    public record AuditEvent(Long id, String keyId, String actorKeyId, String eventType, Instant occurredAt) {
    }
}
