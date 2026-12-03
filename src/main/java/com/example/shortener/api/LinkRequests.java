package com.example.shortener.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public final class LinkRequests {
    private LinkRequests() {
    }

    public record CreateLink(
            @NotBlank @Size(max = 2048) String originalUrl,
            @Size(max = 32) String customAlias,
            Instant expiresAt) {
    }
}
