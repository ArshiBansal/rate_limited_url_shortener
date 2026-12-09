package com.example.shortener.config;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

@Component
public class ShortenerMetrics {
    private final MeterRegistry registry;

    public ShortenerMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    public void databaseFailure() {
        registry.counter("shortener.database.failures").increment();
    }

    public void redisFailure(RedisOperation operation) {
        registry.counter("shortener.redis.failures", "operation", operation.tagValue()).increment();
    }

    public enum RedisOperation {
        CACHE_READ("cache_read"),
        CACHE_WRITE("cache_write"),
        CACHE_INVALIDATION("cache_invalidation"),
        RATE_LIMIT("rate_limit");

        private final String tagValue;

        RedisOperation(String tagValue) {
            this.tagValue = tagValue;
        }

        public String tagValue() {
            return tagValue;
        }
    }
}
