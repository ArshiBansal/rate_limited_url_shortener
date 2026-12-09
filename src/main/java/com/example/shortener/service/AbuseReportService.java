package com.example.shortener.service;

import com.example.shortener.domain.AbuseReport;
import com.example.shortener.repository.AbuseReportRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;

@Service
public class AbuseReportService {
    private final AbuseReportRepository reports;
    private final LinkService links;

    public AbuseReportService(AbuseReportRepository reports, LinkService links) {
        this.reports = reports;
        this.links = links;
    }

    @Transactional
    public ReportAccepted submit(String alias, String reason) {
        links.validateAbuseReportTarget(alias);
        AbuseReport report = reports.saveAndFlush(new AbuseReport(alias, reason.trim()));
        return new ReportAccepted(report.getId(), report.getAlias(), report.getStatus());
    }

    @Transactional(readOnly = true)
    public Page<ReportView> list(Pageable pageable) {
        return reports.findAllByOrderByReportedAtDescIdDesc(pageable).map(this::toView);
    }

    @Transactional
    public void reactivateByOwner(String ownerId, String alias, String actorKeyId) {
        links.reactivateAbuseDisabled(ownerId, alias);
        resolvePending(alias, "OWNER_REACTIVATED", actorKeyId);
    }

    @Transactional
    public void reactivateByAdministrator(Long reportId, String actorKeyId) {
        AbuseReport report = requirePendingReport(reportId);
        links.reactivateAbuseDisabledByAdmin(report.getAlias());
        resolvePending(report.getAlias(), "ADMIN_REACTIVATED", actorKeyId);
    }

    @Transactional
    public void disableByAdministrator(Long reportId, String actorKeyId) {
        AbuseReport report = requirePendingReport(reportId);
        links.disableForAbuse(report.getAlias());
        resolvePending(report.getAlias(), "ADMIN_DISABLED", actorKeyId);
    }

    @Transactional
    public void dismissByAdministrator(Long reportId, String actorKeyId) {
        AbuseReport report = requirePendingReport(reportId);
        links.dismissAbuseReportByAdministrator(report.getAlias());
        resolvePending(report.getAlias(), "ADMIN_DISMISSED", actorKeyId);
    }

    private AbuseReport requirePendingReport(Long reportId) {
        return reports.findByIdAndStatus(reportId, "PENDING")
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Abuse report not found"));
    }

    private void resolvePending(String alias, String resolution, String actorKeyId) {
        for (AbuseReport report : reports.findAllByAliasAndStatus(alias, "PENDING")) {
            report.resolve(resolution, actorKeyId);
        }
    }

    private ReportView toView(AbuseReport report) {
        return new ReportView(
                report.getId(),
                report.getAlias(),
                report.getReason(),
                report.getStatus(),
                report.getResolution(),
                report.getReportedAt(),
                report.getResolvedAt(),
                report.getResolvedByKeyId());
    }

    public record ReportAccepted(Long reportId, String alias, String status) {
    }

    public record ReportView(
            Long reportId,
            String alias,
            String reason,
            String status,
            String resolution,
            Instant reportedAt,
            Instant resolvedAt,
            String resolvedByKeyId) {
    }
}
