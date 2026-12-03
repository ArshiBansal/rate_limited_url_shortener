package com.example.shortener.service;

import com.example.shortener.repository.LinkClickRepository;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class LinkClickRetentionJobTest {
    @Test
    void deletesEventsOlderThanConfiguredRetentionPeriod() {
        LinkClickRepository clicks = mock(LinkClickRepository.class);
        LinkClickRetentionJob job = new LinkClickRetentionJob(clicks, 90);
        Instant before = Instant.now().minus(Duration.ofDays(90)).minusSeconds(1);

        job.deleteExpiredEvents();

        org.mockito.ArgumentCaptor<Instant> cutoff = org.mockito.ArgumentCaptor.forClass(Instant.class);
        verify(clicks).deleteOlderThan(cutoff.capture());
        assertTrue(cutoff.getValue().isAfter(before));
        assertTrue(cutoff.getValue().isBefore(Instant.now().minus(Duration.ofDays(90)).plusSeconds(1)));
    }
}
