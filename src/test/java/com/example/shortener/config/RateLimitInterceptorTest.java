package com.example.shortener.config;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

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
        StringRedisTemplate failOpenRedis = unavailableRedis();
        RateLimitInterceptor failOpen =
                new RateLimitInterceptor(failOpenRedis, 10, 60, "fixed-window", true, "");
        MockHttpServletResponse failOpenResponse = new MockHttpServletResponse();
        assertTrue(failOpen.preHandle(request(), failOpenResponse, null));
        assertEquals("unavailable", failOpenResponse.getHeader("X-RateLimit-Remaining"));

        StringRedisTemplate failClosedRedis = unavailableRedis();
        RateLimitInterceptor failClosed =
                new RateLimitInterceptor(failClosedRedis, 10, 60, "fixed-window", false, "");
        MockHttpServletResponse failClosedResponse = new MockHttpServletResponse();
        assertFalse(failClosed.preHandle(request(), failClosedResponse, null));
        assertEquals(503, failClosedResponse.getStatus());
        assertTrue(failClosedResponse.getContentAsString().contains("Rate limiter unavailable"));
    }

    private StringRedisTemplate unavailableRedis() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        doThrow(new DataAccessResourceFailureException("Redis unavailable"))
                .when(redis).execute(any(RedisScript.class), anyList(), any(Object[].class));
        return redis;
    }

    private MockHttpServletRequest request() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("192.0.2.10");
        return request;
    }
}
