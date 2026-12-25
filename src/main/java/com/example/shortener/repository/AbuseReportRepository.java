package com.example.shortener.repository;

import com.example.shortener.domain.AbuseReport;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface AbuseReportRepository extends JpaRepository<AbuseReport, Long> {
    Page<AbuseReport> findAllByOrderByReportedAtDescIdDesc(Pageable pageable);

    Optional<AbuseReport> findByIdAndStatus(Long id, String status);

    List<AbuseReport> findAllByAliasAndStatus(String alias, String status);

    @Modifying
    @Transactional
    @Query("delete from AbuseReport report where report.status = 'RESOLVED' and report.resolvedAt < :cutoff")
    int deleteResolvedBefore(@Param("cutoff") Instant cutoff);
}
