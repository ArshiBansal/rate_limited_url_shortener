package com.example.shortener.repository;

import com.example.shortener.domain.ApiKeyAuditEvent;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ApiKeyAuditEventRepository extends JpaRepository<ApiKeyAuditEvent, Long> {
    Page<ApiKeyAuditEvent> findAllByOwnerIdOrderByOccurredAtDescIdDesc(String ownerId, Pageable pageable);
}
