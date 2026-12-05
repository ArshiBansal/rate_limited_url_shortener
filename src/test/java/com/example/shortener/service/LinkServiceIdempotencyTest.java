package com.example.shortener.service;

import com.example.shortener.api.LinkRequests;
import com.example.shortener.domain.IdempotencyRecord;
import com.example.shortener.domain.ShortLink;
import com.example.shortener.repository.IdempotencyRecordRepository;
import com.example.shortener.repository.LinkClickRepository;
import com.example.shortener.repository.ShortLinkRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LinkServiceIdempotencyTest {
    @Test
    void retryReturnsOriginalLinkWithoutCreatingAnother() {
        String ownerId = "owner";
        String key = "retry-1";
        String alias = "idem-123";
        AtomicReference<IdempotencyRecord> stored = new AtomicReference<>();
        IdempotencyRecordRepository idempotency = mock(IdempotencyRecordRepository.class);
        when(idempotency.insertIfAbsent(eq(ownerId), eq(key), anyString())).thenAnswer(invocation -> {
            if (stored.get() != null) {
                return 0;
            }
            stored.set(new IdempotencyRecord(ownerId, key, invocation.getArgument(2)));
            return 1;
        });
        when(idempotency.findByOwnerIdAndIdempotencyKey(ownerId, key))
                .thenAnswer(invocation -> Optional.ofNullable(stored.get()));

        ShortLinkRepository links = mock(ShortLinkRepository.class);
        when(links.existsById(alias)).thenReturn(false);
        when(links.saveAndFlush(any(ShortLink.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(links.findById(alias)).thenAnswer(invocation -> Optional.of(new ShortLink(
                alias, "https://example.com", null, ownerId)));

        LinkService service = new LinkService(
                links,
                mock(LinkClickRepository.class),
                idempotency,
                mock(StringRedisTemplate.class),
                new ObjectMapper(),
                "http://localhost:8080");
        LinkRequests.CreateLink request = new LinkRequests.CreateLink("https://example.com", alias, null);

        assertEquals(alias, service.create(request, ownerId, key).alias());
        assertEquals(alias, service.create(request, ownerId, key).alias());

        verify(links).saveAndFlush(any(ShortLink.class));
        verify(idempotency).save(any(IdempotencyRecord.class));
    }

    @Test
    void reusingIdempotencyKeyForDifferentRequestConflicts() {
        String ownerId = "owner";
        String key = "retry-2";
        IdempotencyRecordRepository idempotency = mock(IdempotencyRecordRepository.class);
        when(idempotency.insertIfAbsent(eq(ownerId), eq(key), anyString())).thenReturn(0);
        when(idempotency.findByOwnerIdAndIdempotencyKey(ownerId, key))
                .thenReturn(Optional.of(new IdempotencyRecord(ownerId, key, "different-request-hash")));
        ShortLinkRepository links = mock(ShortLinkRepository.class);

        LinkService service = new LinkService(
                links,
                mock(LinkClickRepository.class),
                idempotency,
                mock(StringRedisTemplate.class),
                new ObjectMapper(),
                "http://localhost:8080");

        assertThrows(LinkConflictException.class, () -> service.create(
                new LinkRequests.CreateLink("https://example.com", "idem-123", null),
                ownerId,
                key));
        verify(links, never()).saveAndFlush(any(ShortLink.class));
    }
}
