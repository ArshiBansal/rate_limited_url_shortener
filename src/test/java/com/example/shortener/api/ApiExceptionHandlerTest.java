package com.example.shortener.api;

import com.example.shortener.config.ShortenerMetrics;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.ProblemDetail;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ApiExceptionHandlerTest {
    @Test
    void databaseFailuresReturnServiceUnavailableAndIncrementMetric() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        ApiExceptionHandler handler = new ApiExceptionHandler(new ShortenerMetrics(registry));

        ProblemDetail response = handler.databaseUnavailable(
                new DataAccessResourceFailureException("database unavailable"));

        assertEquals(503, response.getStatus());
        assertEquals(1.0, registry.get("shortener.database.failures").counter().count());
    }
}
