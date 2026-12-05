package com.example.shortener.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;

public final class LinkRequests {
    private LinkRequests() {
    }

    public record CreateLink(
            @NotBlank @Size(max = 2048) String originalUrl,
            @Size(max = 32) String customAlias,
            Instant expiresAt) {
    }

    public record BulkCreateLinks(@NotEmpty @Size(max = 100) List<@Valid CreateLink> links) {
    }
}
