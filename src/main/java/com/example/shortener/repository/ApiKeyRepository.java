package com.example.shortener.repository;

import com.example.shortener.domain.ApiKey;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ApiKeyRepository extends JpaRepository<ApiKey, String> {
    Optional<ApiKey> findByKeyHashAndActiveTrue(String keyHash);

    Optional<ApiKey> findByIdAndOwnerIdAndActiveTrue(String id, String ownerId);
}
