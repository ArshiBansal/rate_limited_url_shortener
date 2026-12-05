package com.example.shortener.api;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class LinkResponses {
    private LinkResponses() {
    }

    public record Link(
            String alias,
            String originalUrl,
            String shortUrl,
            Instant createdAt,
            Instant expiresAt,
            boolean active,
            long clickCount,
            Instant lastClickedAt) {
    }

    public record DailyClicks(LocalDate day, long clicks) {
    }

    public record LinkStats(
            String alias,
            long totalClicks,
            Instant lastClickedAt,
            LocalDate from,
            LocalDate to,
            List<DailyClicks> clicksByDay) {
    }
}
