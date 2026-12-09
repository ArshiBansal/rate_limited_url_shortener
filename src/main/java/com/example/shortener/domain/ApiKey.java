package com.example.shortener.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Arrays;
import java.util.Set;
import java.util.TreeSet;

@Entity
@Table(name = "api_keys")
public class ApiKey {
    @Id
    @Column(length = 36, nullable = false, updatable = false)
    private String id;

    @Column(name = "owner_id", length = 36, nullable = false, updatable = false)
    private String ownerId;

    @Column(name = "key_hash", length = 64, nullable = false, unique = true, updatable = false)
    private String keyHash;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(nullable = false)
    private boolean active;

    @Column(name = "scopes", nullable = false, length = 200)
    private String scopes;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    @Column(name = "last_used_at")
    private Instant lastUsedAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    protected ApiKey() {
    }

    public ApiKey(String id, String ownerId, String keyHash, String name, Set<String> scopes, Instant expiresAt) {
        this.id = id;
        this.ownerId = ownerId;
        this.keyHash = keyHash;
        this.name = name;
        this.scopes = serializeScopes(scopes);
        this.expiresAt = expiresAt;
        this.active = true;
    }

    @PrePersist
    void setCreatedAt() {
        if (createdAt == null) {
            createdAt = Instant.now();
        }
    }

    public String getId() {
        return id;
    }

    public String getOwnerId() {
        return ownerId;
    }

    public String getKeyHash() {
        return keyHash;
    }

    public String getName() {
        return name;
    }

    public boolean isActive() {
        return active;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getLastUsedAt() {
        return lastUsedAt;
    }

    public Set<String> getScopes() {
        return Set.copyOf(Arrays.asList(scopes.split(",")));
    }

    public Instant getRevokedAt() {
        return revokedAt;
    }

    public static String serializeScopes(Set<String> scopes) {
        return String.join(",", new TreeSet<>(scopes));
    }

    public void revoke() {
        active = false;
        revokedAt = Instant.now();
    }
}
