package com.example.shortener.service;

import com.example.shortener.config.ApiKeyPrincipal;
import com.example.shortener.domain.ApiKey;
import com.example.shortener.repository.ApiKeyAuditEventRepository;
import com.example.shortener.repository.ApiKeyRepository;
import com.example.shortener.repository.LinkOwnerRepository;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.Instant;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ApiKeyServiceTest {
    @Test
    void newKeysDefaultToReadWriteAndExpireAfterNinetyDays() {
        ApiKeyRepository apiKeys = mock(ApiKeyRepository.class);
        when(apiKeys.saveAndFlush(any(ApiKey.class))).thenAnswer(invocation -> invocation.getArgument(0));
        ApiKeyService service = service(apiKeys);
        Instant before = Instant.now();

        ApiKeyService.KeyCreated created = service.createKey(
                "owner", "actor", "automation", null, ApiKeyPrincipal.ALL_SCOPES);

        assertEquals(ApiKeyPrincipal.DEFAULT_SCOPES, Set.copyOf(created.scopes()));
        assertTrue(Duration.between(before.plus(Duration.ofDays(90)), created.expiresAt()).abs().toSeconds() < 2);
        verify(apiKeys).saveAndFlush(any(ApiKey.class));
    }

    @Test
    void keysCannotGrantScopesTheIssuerDoesNotHave() {
        ApiKeyRepository apiKeys = mock(ApiKeyRepository.class);
        ApiKeyService service = service(apiKeys);

        assertThrows(ResponseStatusException.class, () -> service.createKey(
                "owner", "actor", "elevated", Set.of("links:read", "keys:manage"),
                ApiKeyPrincipal.DEFAULT_SCOPES));

        verify(apiKeys, never()).saveAndFlush(any(ApiKey.class));
    }

    private ApiKeyService service(ApiKeyRepository apiKeys) {
        return new ApiKeyService(
                apiKeys,
                mock(LinkOwnerRepository.class),
                mock(ApiKeyAuditEventRepository.class));
    }
}
