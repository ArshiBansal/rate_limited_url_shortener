package com.example.shortener.service;

import com.example.shortener.domain.ShortLink;
import com.example.shortener.repository.LinkClickRepository;
import com.example.shortener.repository.ShortLinkRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LinkServiceAbuseModerationTest {
    @Test
    void administratorDismissalRestoresAbuseDisabledLink() {
        String alias = "reported-link";
        ShortLink link = new ShortLink(alias, "https://example.com", null);
        link.deactivateForAbuse();
        ShortLinkRepository links = mock(ShortLinkRepository.class);
        when(links.findById(alias)).thenReturn(Optional.of(link));
        LinkService service = new LinkService(
                links,
                mock(LinkClickRepository.class),
                mock(StringRedisTemplate.class),
                new ObjectMapper(),
                "http://localhost:8080");

        service.dismissAbuseReportByAdministrator(alias);

        assertTrue(link.isActive());
        assertFalse(link.isAbuseDisabled());
        verify(links).save(link);
    }

    @Test
    void administratorDismissalKeepsManualDeactivationIntact() {
        String alias = "reported-link";
        ShortLink link = new ShortLink(alias, "https://example.com", null);
        link.deactivate();
        ShortLinkRepository links = mock(ShortLinkRepository.class);
        when(links.findById(alias)).thenReturn(Optional.of(link));
        LinkService service = new LinkService(
                links,
                mock(LinkClickRepository.class),
                mock(StringRedisTemplate.class),
                new ObjectMapper(),
                "http://localhost:8080");

        service.dismissAbuseReportByAdministrator(alias);

        assertFalse(link.isActive());
        assertFalse(link.isAbuseDisabled());
    }
}
