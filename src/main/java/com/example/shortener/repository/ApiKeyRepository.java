package com.example.shortener.repository;

import com.example.shortener.domain.ApiKey;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import java.util.Optional;

public interface ApiKeyRepository extends JpaRepository<ApiKey, String> {
    Optional<ApiKey> findByKeyHashAndActiveTrueAndExpiresAtAfter(String keyHash, Instant now);

    Optional<ApiKey> findByIdAndOwnerIdAndActiveTrue(String id, String ownerId);

    Page<ApiKey> findAllByOwnerId(String ownerId, Pageable pageable);

    @Modifying
    @Transactional
    @Query("update ApiKey key set key.lastUsedAt = :usedAt where key.id = :keyId and key.active = true")
    int updateLastUsedAt(@Param("keyId") String keyId, @Param("usedAt") Instant usedAt);
}
