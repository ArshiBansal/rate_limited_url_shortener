package com.example.shortener.service;

import com.example.shortener.domain.ShortLink;
import com.example.shortener.repository.LinkClickRepository;
import com.example.shortener.repository.ShortLinkRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LinkServiceCacheTest {
    @Test
    void failedInvalidationLeavesOnlyShortLivedCachedDestination() {
        String alias = "stale-cache";
        ShortLink link = new ShortLink(alias, "https://example.com/destination", null);
        ShortLinkRepository links = mock(ShortLinkRepository.class);
        LinkClickRepository clicks = mock(LinkClickRepository.class);
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(links.findByAliasAndOwnerId(eq(alias), any())).thenReturn(Optional.of(link));
        when(redis.opsForValue()).thenReturn(values);
        when(values.get("short-link:v2:" + alias))
                .thenReturn("{\"originalUrl\":\"https://example.com/destination\",\"expiresAt\":null}");
        doThrow(new DataAccessResourceFailureException("Redis unavailable"))
                .when(redis).delete("short-link:v2:" + alias);

        LinkService service = service(links, clicks, redis);
        service.deactivate(alias);

        assertEquals("https://example.com/destination", service.resolveAndRecordClick(alias));
        verify(clicks).recordClick(eq(alias), any(Instant.class));
        verify(links, never()).existsActiveAndUnexpired(eq(alias), any(Instant.class));
    }

    @Test
    void expiredCachedDestinationIsNotServed() {
        String alias = "expired-cache";
        ShortLinkRepository links = mock(ShortLinkRepository.class);
        LinkClickRepository clicks = mock(LinkClickRepository.class);
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.get("short-link:v2:" + alias))
                .thenReturn("{\"originalUrl\":\"https://example.com/destination\",\"expiresAt\":\"2000-01-01T00:00:00Z\"}");

        LinkService service = service(links, clicks, redis);

        assertThrows(LinkNotFoundException.class, () -> service.resolveAndRecordClick(alias));
        verify(clicks, never()).recordClick(any(), any());
    }

    @Test
    void cacheMissUsesBoundedTtl() {
        String alias = "cache-ttl";
        ShortLink link = new ShortLink(alias, "https://example.com/destination", null);
        ShortLinkRepository links = mock(ShortLinkRepository.class);
        LinkClickRepository clicks = mock(LinkClickRepository.class);
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(links.findById(alias)).thenReturn(Optional.of(link));
        when(redis.opsForValue()).thenReturn(values);

        LinkService service = service(links, clicks, redis);
        service.resolveAndRecordClick(alias);

        verify(values).set(eq("short-link:v2:" + alias), any(String.class), eq(Duration.ofSeconds(5)));
    }

    private LinkService service(ShortLinkRepository links, LinkClickRepository clicks, StringRedisTemplate redis) {
        return new LinkService(
                links,
                clicks,
                redis,
                new ObjectMapper().registerModule(new JavaTimeModule()),
                "http://localhost:8080");
    }
}
