package com.example.shortener.config;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

class RateLimitInterceptorTest {
    @Test
    void redisFailureHonorsFailOpenAndFailClosedSettings() throws Exception {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        ShortenerMetrics metrics = new ShortenerMetrics(registry);
        StringRedisTemplate failOpenRedis = unavailableRedis();
        RateLimitInterceptor failOpen =
                new RateLimitInterceptor(failOpenRedis, 10, 10, 0, 60, "fixed-window", true, "", metrics);
        MockHttpServletResponse failOpenResponse = new MockHttpServletResponse();
        assertTrue(failOpen.preHandle(request(), failOpenResponse, null));
        assertEquals("unavailable", failOpenResponse.getHeader("X-RateLimit-Remaining"));
        assertEquals(1.0, registry.get("shortener.redis.failures")
                .tag("operation", "rate_limit").counter().count());

        StringRedisTemplate failClosedRedis = unavailableRedis();
        RateLimitInterceptor failClosed =
                new RateLimitInterceptor(failClosedRedis, 10, 60, "fixed-window", false, "");
        MockHttpServletResponse failClosedResponse = new MockHttpServletResponse();
        assertFalse(failClosed.preHandle(request(), failClosedResponse, null));
        assertEquals(503, failClosedResponse.getStatus());
        assertTrue(failClosedResponse.getContentAsString().contains("Rate limiter unavailable"));
    }

    @Test
    void managementRedirectAndApiKeyBucketsUseSeparateLimits() throws Exception {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        org.mockito.Mockito.when(redis.execute(any(RedisScript.class), anyList(), any(Object[].class)))
                .thenReturn(List.of(1L, 30_000L));
        RateLimitInterceptor interceptor = new RateLimitInterceptor(redis, 10, 100, 2, 60, "fixed-window", true, "");

        MockHttpServletRequest management = request("/api/v1/links");
        MockHttpServletResponse managementResponse = new MockHttpServletResponse();
        assertTrue(interceptor.preHandle(management, managementResponse, null));
        assertEquals("10", managementResponse.getHeader("X-RateLimit-Limit"));
        assertEquals("management", managementResponse.getHeader("X-RateLimit-Scope"));

        management.setAttribute(ApiKeyPrincipal.REQUEST_ATTRIBUTE, new ApiKeyPrincipal("owner", "key-id", false));
        assertTrue(interceptor.checkApiKey(management, managementResponse));
        assertEquals("2", managementResponse.getHeader("X-RateLimit-Limit"));
        assertEquals("api-key", managementResponse.getHeader("X-RateLimit-Scope"));

        MockHttpServletResponse redirectResponse = new MockHttpServletResponse();
        assertTrue(interceptor.preHandle(request("/short-alias"), redirectResponse, null));
        assertEquals("100", redirectResponse.getHeader("X-RateLimit-Limit"));
        assertEquals("redirect", redirectResponse.getHeader("X-RateLimit-Scope"));

        MockHttpServletResponse abuseReportResponse = new MockHttpServletResponse();
        assertTrue(interceptor.preHandle(request("/abuse/reports"), abuseReportResponse, null));
        assertEquals("10", abuseReportResponse.getHeader("X-RateLimit-Limit"));
        assertEquals("management", abuseReportResponse.getHeader("X-RateLimit-Scope"));
    }

    private StringRedisTemplate unavailableRedis() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        doThrow(new DataAccessResourceFailureException("Redis unavailable"))
                .when(redis).execute(any(RedisScript.class), anyList(), any(Object[].class));
        return redis;
    }

    private MockHttpServletRequest request() {
        return request("/");
    }

    private MockHttpServletRequest request(String uri) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("192.0.2.10");
        request.setRequestURI(uri);
        return request;
    }
}
