package com.example.shortener.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "api_key_audit_events")
public class ApiKeyAuditEvent {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "owner_id", nullable = false, length = 36, updatable = false)
    private String ownerId;

    @Column(name = "key_id", nullable = false, length = 36, updatable = false)
    private String keyId;

    @Column(name = "actor_key_id", length = 36, updatable = false)
    private String actorKeyId;

    @Column(name = "event_type", nullable = false, length = 16, updatable = false)
    private String eventType;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    protected ApiKeyAuditEvent() {
    }

    public ApiKeyAuditEvent(String ownerId, String keyId, String actorKeyId, String eventType) {
        this.ownerId = ownerId;
        this.keyId = keyId;
        this.actorKeyId = actorKeyId;
        this.eventType = eventType;
    }

    @PrePersist
    void setOccurredAt() {
        if (occurredAt == null) {
            occurredAt = Instant.now();
        }
    }

    public Long getId() {
        return id;
    }

    public String getOwnerId() {
        return ownerId;
    }

    public String getKeyId() {
        return keyId;
    }

    public String getActorKeyId() {
        return actorKeyId;
    }

    public String getEventType() {
        return eventType;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }
}
