package com.example.shortener.service;

import com.example.shortener.domain.ShortLink;
import com.example.shortener.repository.LinkClickRepository;
import com.example.shortener.repository.ShortLinkRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Instant;
import java.util.Optional;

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
    void deactivatedLinkIsNotServedWhenRedisInvalidationFails() {
        String alias = "stale-cache";
        ShortLink link = new ShortLink(alias, "https://example.com/destination", null);
        ShortLinkRepository links = mock(ShortLinkRepository.class);
        LinkClickRepository clicks = mock(LinkClickRepository.class);
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(links.findById(alias)).thenReturn(Optional.of(link));
        when(redis.opsForValue()).thenReturn(values);
        when(values.get("short-link:" + alias))
                .thenReturn("{\"originalUrl\":\"https://example.com/destination\",\"expiresAt\":null}");
        doThrow(new DataAccessResourceFailureException("Redis unavailable"))
                .when(redis).delete("short-link:" + alias);

        LinkService service = new LinkService(links, clicks, redis, new ObjectMapper(), "http://localhost:8080");
        service.deactivate(alias);

        assertThrows(LinkNotFoundException.class, () -> service.resolveAndRecordClick(alias));
        verify(clicks, never()).recordClick(any(), any());
        verify(links, never()).recordClick(any(), any());
    }

    @Test
    void cachedDestinationIsNotServedAfterDatabaseExpiry() {
        String alias = "expired-cache";
        ShortLinkRepository links = mock(ShortLinkRepository.class);
        LinkClickRepository clicks = mock(LinkClickRepository.class);
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.get("short-link:" + alias))
                .thenReturn("{\"originalUrl\":\"https://example.com/destination\",\"expiresAt\":null}");
        when(links.existsActiveAndUnexpired(eq(alias), any(Instant.class))).thenReturn(false);

        LinkService service = new LinkService(links, clicks, redis, new ObjectMapper(), "http://localhost:8080");

        assertThrows(LinkNotFoundException.class, () -> service.resolveAndRecordClick(alias));
        verify(clicks, never()).recordClick(any(), any());
    }
}
