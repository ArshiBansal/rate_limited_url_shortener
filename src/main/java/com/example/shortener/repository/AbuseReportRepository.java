package com.example.shortener.repository;

import com.example.shortener.domain.AbuseReport;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface AbuseReportRepository extends JpaRepository<AbuseReport, Long> {
    Page<AbuseReport> findAllByOrderByReportedAtDescIdDesc(Pageable pageable);

    Optional<AbuseReport> findByIdAndStatus(Long id, String status);

    List<AbuseReport> findAllByAliasAndStatus(String alias, String status);
}
