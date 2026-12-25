package com.example.shortener.service;

import com.example.shortener.repository.AbuseReportRepository;
import com.example.shortener.repository.ApiKeyAuditEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

@Component
public class AuditDataRetentionJob {
    private static final Logger log = LoggerFactory.getLogger(AuditDataRetentionJob.class);

    private final AbuseReportRepository abuseReports;
    private final ApiKeyAuditEventRepository auditEvents;
    private final int abuseReportRetentionDays;
    private final int apiKeyAuditRetentionDays;

    public AuditDataRetentionJob(
            AbuseReportRepository abuseReports,
            ApiKeyAuditEventRepository auditEvents,
            @Value("${app.abuse-report.retention-days:0}") int abuseReportRetentionDays,
            @Value("${app.api-key.audit-retention-days:0}") int apiKeyAuditRetentionDays) {
        if (abuseReportRetentionDays < 0 || apiKeyAuditRetentionDays < 0) {
            throw new IllegalArgumentException("Audit retention days must not be negative");
        }
        this.abuseReports = abuseReports;
        this.auditEvents = auditEvents;
        this.abuseReportRetentionDays = abuseReportRetentionDays;
        this.apiKeyAuditRetentionDays = apiKeyAuditRetentionDays;
    }

    @Scheduled(cron = "${app.audit-retention.cron:0 45 3 * * *}")
    public void deleteExpiredData() {
        Instant now = Instant.now();
        if (abuseReportRetentionDays > 0) {
            Instant cutoff = now.minus(Duration.ofDays(abuseReportRetentionDays));
            int deleted = abuseReports.deleteResolvedBefore(cutoff);
            if (deleted > 0) {
                log.info("Deleted {} resolved abuse reports older than {}", deleted, cutoff);
            }
        }
        if (apiKeyAuditRetentionDays > 0) {
            Instant cutoff = now.minus(Duration.ofDays(apiKeyAuditRetentionDays));
            int deleted = auditEvents.deleteOlderThan(cutoff);
            if (deleted > 0) {
                log.info("Deleted {} API-key audit events older than {}", deleted, cutoff);
            }
        }
    }
}
