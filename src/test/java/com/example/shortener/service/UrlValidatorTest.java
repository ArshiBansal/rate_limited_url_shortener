package com.example.shortener.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class UrlValidatorTest {
    @Test
    void acceptsHttpAndHttpsUrls() {
        assertEquals("https://example.com/a?q=hello%20world",
                UrlValidator.validate("https://example.com/a?q=hello%20world"));
        assertEquals("http://example.org",
                UrlValidator.validate("http://example.org"));
    }

    @Test
    void rejectsUnsupportedOrUnsafeUrls() {
        assertThrows(IllegalArgumentException.class, () -> UrlValidator.validate("javascript:alert(1)"));
        assertThrows(IllegalArgumentException.class, () -> UrlValidator.validate("ftp://example.com/file"));
        assertThrows(IllegalArgumentException.class, () -> UrlValidator.validate("https://user@example.com/"));
        assertThrows(IllegalArgumentException.class, () -> UrlValidator.validate("https:///missing-host"));
    }

    @Test
    void rejectsUnicodeUrlThatExpandsPastStorageLimitWhenNormalized() {
        String originalUrl = "https://example.com/" + "é".repeat(400);

        assertThrows(IllegalArgumentException.class, () -> UrlValidator.validate(originalUrl));
    }
}
