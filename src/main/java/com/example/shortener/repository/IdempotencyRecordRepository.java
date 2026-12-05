package com.example.shortener.repository;

import com.example.shortener.domain.IdempotencyRecord;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

public interface IdempotencyRecordRepository
        extends JpaRepository<IdempotencyRecord, IdempotencyRecord.Key> {
    @Modifying
    @Query(value = """
            insert into link_idempotency (owner_id, idempotency_key, request_hash)
            values (:ownerId, :key, :requestHash)
            on conflict (owner_id, idempotency_key) do nothing
            """, nativeQuery = true)
    int insertIfAbsent(
            @Param("ownerId") String ownerId,
            @Param("key") String key,
            @Param("requestHash") String requestHash);

    Optional<IdempotencyRecord> findByOwnerIdAndIdempotencyKey(String ownerId, String idempotencyKey);

    @Modifying
    @Transactional
    @Query("delete from IdempotencyRecord record where record.createdAt < :cutoff")
    int deleteOlderThan(@Param("cutoff") java.time.Instant cutoff);
}
