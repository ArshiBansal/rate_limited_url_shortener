package com.example.shortener.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "short_links")
public class ShortLink {
    public static final int ORIGINAL_URL_MAX_LENGTH = 2048;

    @Id
    @Column(length = 32, nullable = false, updatable = false)
    private String alias;

    @Column(name = "original_url", length = ORIGINAL_URL_MAX_LENGTH, nullable = false)
    private String originalUrl;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(nullable = false)
    private boolean active;

    @Column(name = "click_count", nullable = false)
    private long clickCount;

    @Column(name = "last_clicked_at")
    private Instant lastClickedAt;

    protected ShortLink() {
    }

    public ShortLink(String alias, String originalUrl, Instant expiresAt) {
        this.alias = alias;
        this.originalUrl = originalUrl;
        this.expiresAt = expiresAt;
        this.active = true;
    }

    @PrePersist
    void setCreatedAt() {
        if (createdAt == null) {
            createdAt = Instant.now();
        }
    }

    public String getAlias() {
        return alias;
    }

    public String getOriginalUrl() {
        return originalUrl;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public boolean isActive() {
        return active;
    }

    public long getClickCount() {
        return clickCount;
    }

    public Instant getLastClickedAt() {
        return lastClickedAt;
    }

    public void deactivate() {
        active = false;
    }
}
