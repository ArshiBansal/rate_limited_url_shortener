package com.example.shortener.service;

import com.example.shortener.api.LinkRequests;
import com.example.shortener.domain.ShortLink;
import com.example.shortener.repository.LinkClickRepository;
import com.example.shortener.repository.ShortLinkRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LinkServiceCreateTest {
    @Test
    void mapsAliasPrimaryKeyViolationToConflict() {
        String alias = "custom-alias";
        ShortLinkRepository links = mock(ShortLinkRepository.class);
        when(links.existsById(alias)).thenReturn(false);
        when(links.saveAndFlush(any(ShortLink.class))).thenThrow(integrityViolation("short_links_pkey"));

        LinkService service = service(links);

        assertThrows(LinkConflictException.class,
                () -> service.create(new LinkRequests.CreateLink("https://example.com", alias, null)));
    }

    @Test
    void propagatesUnrelatedIntegrityViolation() {
        String alias = "custom-alias";
        ShortLinkRepository links = mock(ShortLinkRepository.class);
        when(links.existsById(alias)).thenReturn(false);
        DataIntegrityViolationException databaseFailure = integrityViolation("short_links_alias_format");
        when(links.saveAndFlush(any(ShortLink.class))).thenThrow(databaseFailure);

        LinkService service = service(links);

        DataIntegrityViolationException actual = assertThrows(DataIntegrityViolationException.class,
                () -> service.create(new LinkRequests.CreateLink("https://example.com", alias, null)));

        assertSame(databaseFailure, actual);
        verify(links).saveAndFlush(any(ShortLink.class));
    }

    private LinkService service(ShortLinkRepository links) {
        return new LinkService(
                links,
                mock(LinkClickRepository.class),
                mock(StringRedisTemplate.class),
                new ObjectMapper(),
                "http://localhost:8080");
    }

    private DataIntegrityViolationException integrityViolation(String constraintName) {
        ConstraintViolationException cause = new ConstraintViolationException(
                "constraint violation", new SQLException("database constraint failed"), constraintName);
        return new DataIntegrityViolationException("database integrity violation", cause);
    }
}
