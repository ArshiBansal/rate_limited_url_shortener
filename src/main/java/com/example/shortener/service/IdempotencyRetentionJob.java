package com.example.shortener.service;

import com.example.shortener.repository.IdempotencyRecordRepository;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

@Component
public class IdempotencyRetentionJob {
    private final IdempotencyRecordRepository records;

    public IdempotencyRetentionJob(IdempotencyRecordRepository records) {
        this.records = records;
    }

    @Scheduled(cron = "${app.idempotency.retention-cron:0 45 3 * * *}")
    public void deleteExpiredKeys() {
        records.deleteOlderThan(Instant.now().minus(Duration.ofHours(24)));
    }
}
