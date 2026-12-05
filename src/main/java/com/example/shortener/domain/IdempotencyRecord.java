package com.example.shortener.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.io.Serializable;
import java.time.Instant;

@Entity
@Table(name = "link_idempotency")
@IdClass(IdempotencyRecord.Key.class)
public class IdempotencyRecord {
    @Id
    @Column(name = "owner_id", length = 36, nullable = false, updatable = false)
    private String ownerId;

    @Id
    @Column(name = "idempotency_key", length = 128, nullable = false, updatable = false)
    private String idempotencyKey;

    @Column(name = "request_hash", length = 64, nullable = false, updatable = false)
    private String requestHash;

    @Column(name = "alias", length = 32)
    private String alias;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected IdempotencyRecord() {
    }

    public IdempotencyRecord(String ownerId, String idempotencyKey, String requestHash) {
        this.ownerId = ownerId;
        this.idempotencyKey = idempotencyKey;
        this.requestHash = requestHash;
    }

    @PrePersist
    void setCreatedAt() {
        if (createdAt == null) {
            createdAt = Instant.now();
        }
    }

    public String getRequestHash() {
        return requestHash;
    }

    public String getAlias() {
        return alias;
    }

    public void setAlias(String alias) {
        this.alias = alias;
    }

    public static class Key implements Serializable {
        private String ownerId;
        private String idempotencyKey;

        public Key() {
        }

        public Key(String ownerId, String idempotencyKey) {
            this.ownerId = ownerId;
            this.idempotencyKey = idempotencyKey;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof Key key)) {
                return false;
            }
            return java.util.Objects.equals(ownerId, key.ownerId)
                    && java.util.Objects.equals(idempotencyKey, key.idempotencyKey);
        }

        @Override
        public int hashCode() {
            return java.util.Objects.hash(ownerId, idempotencyKey);
        }
    }
}
