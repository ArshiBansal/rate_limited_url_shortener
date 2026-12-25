package com.example.shortener.repository;

import com.example.shortener.domain.ApiKeyAuditEvent;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

public interface ApiKeyAuditEventRepository extends JpaRepository<ApiKeyAuditEvent, Long> {
    Page<ApiKeyAuditEvent> findAllByOwnerIdOrderByOccurredAtDescIdDesc(String ownerId, Pageable pageable);

    @Modifying
    @Transactional
    @Query("delete from ApiKeyAuditEvent auditEvent where auditEvent.occurredAt < :cutoff")
    int deleteOlderThan(@Param("cutoff") Instant cutoff);
}
