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
@Table(name = "abuse_reports")
public class AbuseReport {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 32, updatable = false)
    private String alias;

    @Column(nullable = false, length = 500, updatable = false)
    private String reason;

    @Column(nullable = false, length = 16)
    private String status;

    @Column(length = 32)
    private String resolution;

    @Column(name = "reported_at", nullable = false, updatable = false)
    private Instant reportedAt;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @Column(name = "resolved_by_key_id", length = 36)
    private String resolvedByKeyId;

    protected AbuseReport() {
    }

    public AbuseReport(String alias, String reason) {
        this.alias = alias;
        this.reason = reason;
        this.status = "PENDING";
    }

    @PrePersist
    void setReportedAt() {
        if (reportedAt == null) {
            reportedAt = Instant.now();
        }
    }

    public void resolve(String resolution, String actorKeyId) {
        status = "RESOLVED";
        this.resolution = resolution;
        resolvedByKeyId = actorKeyId;
        resolvedAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public String getAlias() {
        return alias;
    }

    public String getReason() {
        return reason;
    }

    public String getStatus() {
        return status;
    }

    public String getResolution() {
        return resolution;
    }

    public Instant getReportedAt() {
        return reportedAt;
    }

    public Instant getResolvedAt() {
        return resolvedAt;
    }

    public String getResolvedByKeyId() {
        return resolvedByKeyId;
    }
}
