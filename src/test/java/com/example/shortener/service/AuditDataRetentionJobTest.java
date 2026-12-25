package com.example.shortener.service;

import com.example.shortener.repository.AbuseReportRepository;
import com.example.shortener.repository.ApiKeyAuditEventRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class AuditDataRetentionJobTest {
    @Test
    void doesNotDeleteDataWhenRetentionIsDisabled() {
        AbuseReportRepository abuseReports = mock(AbuseReportRepository.class);
        ApiKeyAuditEventRepository auditEvents = mock(ApiKeyAuditEventRepository.class);
        AuditDataRetentionJob job = new AuditDataRetentionJob(abuseReports, auditEvents, 0, 0);

        job.deleteExpiredData();

        verifyNoInteractions(abuseReports, auditEvents);
    }

    @Test
    void deletesDataOlderThanEachConfiguredRetentionPeriod() {
        AbuseReportRepository abuseReports = mock(AbuseReportRepository.class);
        ApiKeyAuditEventRepository auditEvents = mock(ApiKeyAuditEventRepository.class);
        AuditDataRetentionJob job = new AuditDataRetentionJob(abuseReports, auditEvents, 30, 60);
        Instant before = Instant.now();

        job.deleteExpiredData();

        ArgumentCaptor<Instant> abuseCutoff = ArgumentCaptor.forClass(Instant.class);
        verify(abuseReports).deleteResolvedBefore(abuseCutoff.capture());
        assertCutoffWithin(abuseCutoff.getValue(), before, 30);

        ArgumentCaptor<Instant> auditCutoff = ArgumentCaptor.forClass(Instant.class);
        verify(auditEvents).deleteOlderThan(auditCutoff.capture());
        assertCutoffWithin(auditCutoff.getValue(), before, 60);
    }

    private void assertCutoffWithin(Instant cutoff, Instant before, int retentionDays) {
        Instant expected = before.minus(Duration.ofDays(retentionDays));
        assertTrue(cutoff.isAfter(expected.minusSeconds(1)));
        assertTrue(cutoff.isBefore(expected.plusSeconds(1)));
    }
}
