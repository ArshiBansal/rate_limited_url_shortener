package com.example.shortener.service;

import com.example.shortener.config.ApiKeyInterceptor;
import com.example.shortener.domain.ApiKey;
import com.example.shortener.domain.LinkOwner;
import com.example.shortener.repository.ApiKeyRepository;
import com.example.shortener.repository.LinkOwnerRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.UUID;

@Service
public class ApiKeyService {
    private static final SecureRandom RANDOM = new SecureRandom();

    private final ApiKeyRepository apiKeys;
    private final LinkOwnerRepository owners;

    public ApiKeyService(ApiKeyRepository apiKeys, LinkOwnerRepository owners) {
        this.apiKeys = apiKeys;
        this.owners = owners;
    }

    @Transactional
    public KeyCreated createOwner(String name) {
        String ownerId = UUID.randomUUID().toString();
        owners.save(new LinkOwner(ownerId, name.trim()));
        return createKey(ownerId, "Initial key");
    }

    @Transactional
    public KeyCreated createKey(String ownerId, String name) {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String token = "sk_" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        ApiKey key = new ApiKey(
                UUID.randomUUID().toString(),
                ownerId,
                ApiKeyInterceptor.hash(token),
                name.trim());
        apiKeys.saveAndFlush(key);
        return new KeyCreated(key.getId(), ownerId, key.getName(), token, key.getCreatedAt());
    }

    @Transactional
    public void revokeKey(String ownerId, String keyId) {
        ApiKey key = apiKeys.findByIdAndOwnerIdAndActiveTrue(keyId, ownerId)
                .orElseThrow(() -> new LinkNotFoundException("API key not found"));
        key.revoke();
        apiKeys.save(key);
    }

    public record KeyCreated(String keyId, String ownerId, String name, String apiKey, java.time.Instant createdAt) {
    }
}
