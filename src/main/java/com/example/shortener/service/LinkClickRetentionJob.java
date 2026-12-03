package com.example.shortener.service;

import com.example.shortener.repository.LinkClickRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

@Component
public class LinkClickRetentionJob {
    private static final Logger log = LoggerFactory.getLogger(LinkClickRetentionJob.class);

    private final LinkClickRepository clicks;
    private final int retentionDays;

    public LinkClickRetentionJob(
            LinkClickRepository clicks,
            @Value("${app.analytics.retention-days:90}") int retentionDays) {
        if (retentionDays < 1) {
            throw new IllegalArgumentException("Analytics retention days must be positive");
        }
        this.clicks = clicks;
        this.retentionDays = retentionDays;
    }

    @Scheduled(cron = "${app.analytics.retention-cron:0 15 3 * * *}")
    public void deleteExpiredEvents() {
        Instant cutoff = Instant.now().minus(Duration.ofDays(retentionDays));
        int deleted = clicks.deleteOlderThan(cutoff);
        if (deleted > 0) {
            log.info("Deleted {} click events older than {}", deleted, cutoff);
        }
    }
}
