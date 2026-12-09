package com.example.shortener.service;

import com.example.shortener.domain.AbuseReport;
import com.example.shortener.repository.AbuseReportRepository;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AbuseReportServiceTest {
    private static final String ALIAS = "reported-link";
    private static final String ACTOR_KEY_ID = "admin-key-id";

    @Test
    void submissionStoresPendingReportWithoutDisablingLink() {
        AbuseReportRepository reports = mock(AbuseReportRepository.class);
        LinkService links = mock(LinkService.class);
        when(reports.saveAndFlush(any(AbuseReport.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        AbuseReportService service = new AbuseReportService(reports, links);

        AbuseReportService.ReportAccepted accepted = service.submit(ALIAS, "  Suspicious destination  ");

        assertEquals(ALIAS, accepted.alias());
        assertEquals("PENDING", accepted.status());
        verify(links).validateAbuseReportTarget(ALIAS);
        verify(links, never()).disableForAbuse(ALIAS);
    }

    @Test
    void administratorDisableRecordsResolutionAndActorForPendingReports() {
        AbuseReportRepository reports = mock(AbuseReportRepository.class);
        LinkService links = mock(LinkService.class);
        AbuseReport first = new AbuseReport(ALIAS, "First report");
        AbuseReport second = new AbuseReport(ALIAS, "Second report");
        when(reports.findByIdAndStatus(12L, "PENDING")).thenReturn(Optional.of(first));
        when(reports.findAllByAliasAndStatus(ALIAS, "PENDING")).thenReturn(List.of(first, second));
        AbuseReportService service = new AbuseReportService(reports, links);

        service.disableByAdministrator(12L, ACTOR_KEY_ID);

        verify(links).disableForAbuse(ALIAS);
        assertResolved(first, "ADMIN_DISABLED");
        assertResolved(second, "ADMIN_DISABLED");
    }

    @Test
    void administratorReactivationRecordsResolutionAndActor() {
        AbuseReportRepository reports = mock(AbuseReportRepository.class);
        LinkService links = mock(LinkService.class);
        AbuseReport report = new AbuseReport(ALIAS, "Reported destination");
        when(reports.findByIdAndStatus(13L, "PENDING")).thenReturn(Optional.of(report));
        when(reports.findAllByAliasAndStatus(ALIAS, "PENDING")).thenReturn(List.of(report));
        AbuseReportService service = new AbuseReportService(reports, links);

        service.reactivateByAdministrator(13L, ACTOR_KEY_ID);

        verify(links).reactivateAbuseDisabledByAdmin(ALIAS);
        assertResolved(report, "ADMIN_REACTIVATED");
    }

    @Test
    void administratorDismissalRecordsResolutionAndActor() {
        AbuseReportRepository reports = mock(AbuseReportRepository.class);
        LinkService links = mock(LinkService.class);
        AbuseReport report = new AbuseReport(ALIAS, "Non-actionable report");
        when(reports.findByIdAndStatus(14L, "PENDING")).thenReturn(Optional.of(report));
        when(reports.findAllByAliasAndStatus(ALIAS, "PENDING")).thenReturn(List.of(report));
        AbuseReportService service = new AbuseReportService(reports, links);

        service.dismissByAdministrator(14L, ACTOR_KEY_ID);

        verify(links).dismissAbuseReportByAdministrator(ALIAS);
        assertResolved(report, "ADMIN_DISMISSED");
    }

    private void assertResolved(AbuseReport report, String resolution) {
        assertEquals("RESOLVED", report.getStatus());
        assertEquals(resolution, report.getResolution());
        assertEquals(ACTOR_KEY_ID, report.getResolvedByKeyId());
    }
}
