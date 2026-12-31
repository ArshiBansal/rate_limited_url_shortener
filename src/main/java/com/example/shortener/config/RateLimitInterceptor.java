package com.example.shortener.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Component
public class RateLimitInterceptor implements HandlerInterceptor {
    private static final Logger log = LoggerFactory.getLogger(RateLimitInterceptor.class);
    private static final String FIXED_WINDOW_SCRIPT = """
            local count = redis.call('INCR', KEYS[1])
            if count == 1 then redis.call('PEXPIRE', KEYS[1], ARGV[1]) end
            local ttl = redis.call('PTTL', KEYS[1])
            return {count, ttl}
            """;
    private static final String SLIDING_WINDOW_SCRIPT = """
            local now = tonumber(ARGV[1])
            local window = tonumber(ARGV[2])
            local limit = tonumber(ARGV[3])
            redis.call('ZREMRANGEBYSCORE', KEYS[1], 0, now - window)
            local count = redis.call('ZCARD', KEYS[1])
            local oldest = redis.call('ZRANGE', KEYS[1], 0, 0, 'WITHSCORES')
            local ttl = window
            if #oldest > 0 then ttl = math.max(1, window - (now - tonumber(oldest[2]))) end
            if count >= limit then return {count + 1, ttl} end
            redis.call('ZADD', KEYS[1], now, ARGV[4])
            redis.call('PEXPIRE', KEYS[1], window)
            return {count + 1, ttl}
            """;

    private final StringRedisTemplate redis;
    private final int managementLimit;
    private final int redirectLimit;
    private final int apiKeyLimit;
    private final long windowMillis;
    private final boolean failOpen;
    private final String algorithm;
    private final TrustedProxyClientIpResolver clientIpResolver;
    private final ShortenerMetrics metrics;

    @Autowired
    public RateLimitInterceptor(
            StringRedisTemplate redis,
            @Value("${app.rate-limit.management-max-requests:${app.rate-limit.max-requests:100}}") int managementLimit,
            @Value("${app.rate-limit.redirect-max-requests:1000}") int redirectLimit,
            @Value("${app.rate-limit.api-key-max-requests:0}") int apiKeyLimit,
            @Value("${app.rate-limit.window-seconds:60}") long windowSeconds,
            @Value("${app.rate-limit.algorithm:fixed-window}") String algorithm,
            @Value("${app.rate-limit.fail-open:false}") boolean failOpen,
            @Value("${app.rate-limit.trusted-proxies:}") String trustedProxies,
            ShortenerMetrics metrics) {
        if (managementLimit < 1 || redirectLimit < 1 || apiKeyLimit < 0 || windowSeconds < 1) {
            throw new IllegalArgumentException("Rate-limit counts and window must be positive (API key limit may be zero)");
        }
        if (!algorithm.equals("fixed-window") && !algorithm.equals("sliding-window")) {
            throw new IllegalArgumentException("Rate-limit algorithm must be fixed-window or sliding-window");
        }
        this.redis = redis;
        this.managementLimit = managementLimit;
        this.redirectLimit = redirectLimit;
        this.apiKeyLimit = apiKeyLimit;
        this.windowMillis = Math.multiplyExact(windowSeconds, 1000);
        this.algorithm = algorithm;
        this.failOpen = failOpen;
        this.clientIpResolver = new TrustedProxyClientIpResolver(trustedProxies);
        this.metrics = metrics;
    }

    public RateLimitInterceptor(
            StringRedisTemplate redis,
            int limit,
            long windowSeconds,
            String algorithm,
            boolean failOpen,
            String trustedProxies) {
        this(redis, limit, limit, 0, windowSeconds, algorithm, failOpen, trustedProxies,
                new ShortenerMetrics(new SimpleMeterRegistry()));
    }

    public RateLimitInterceptor(
            StringRedisTemplate redis,
            int managementLimit,
            int redirectLimit,
            int apiKeyLimit,
            long windowSeconds,
            String algorithm,
            boolean failOpen,
            String trustedProxies) {
        this(redis, managementLimit, redirectLimit, apiKeyLimit, windowSeconds, algorithm, failOpen, trustedProxies,
                new ShortenerMetrics(new SimpleMeterRegistry()));
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws IOException {
        String requestUri = request.getRequestURI();
        String scope = requestUri.startsWith("/api/v1/") || requestUri.equals("/abuse/reports")
                ? "management"
                : "redirect";
        int limit = scope.equals("management") ? managementLimit : redirectLimit;
        String client = clientIpResolver.resolve(request);
        try {
            return checkBucket("rate-limit:" + scope + ":ip:" + client, limit, response, scope);
        } catch (DataAccessException exception) {
            metrics.redisFailure(ShortenerMetrics.RedisOperation.RATE_LIMIT);
            return handleRedisFailure(response, limit, exception);
        }
    }

    public boolean checkApiKey(HttpServletRequest request, HttpServletResponse response) throws IOException {
        Object value = request.getAttribute(ApiKeyPrincipal.REQUEST_ATTRIBUTE);
        if (apiKeyLimit == 0 || !(value instanceof ApiKeyPrincipal principal)) {
            return true;
        }
        try {
            return checkBucket("rate-limit:api-key:" + principal.keyId(), apiKeyLimit, response, "api-key");
        } catch (DataAccessException exception) {
            metrics.redisFailure(ShortenerMetrics.RedisOperation.RATE_LIMIT);
            return handleRedisFailure(response, apiKeyLimit, exception);
        }
    }

    private boolean handleRedisFailure(
            HttpServletResponse response,
            int limit,
            DataAccessException exception) throws IOException {
        log.warn("Redis rate limiter unavailable; configured fail-open={}", failOpen, exception);
        if (failOpen) {
            response.setHeader("X-RateLimit-Limit", Integer.toString(limit));
            response.setHeader("X-RateLimit-Remaining", "unavailable");
            return true;
        }
        response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
        response.setContentType("application/problem+json");
        response.getWriter().write("{\"title\":\"Rate limiter unavailable\",\"status\":503,\"detail\":\"Request could not be checked against the rate limit\"}");
        return false;
    }

    private boolean checkBucket(String key, int limit, HttpServletResponse response, String scope) throws IOException {
        List<?> result = execute(key, limit);
        if (result == null || result.size() < 2) {
            throw new DataAccessResourceFailureException("Redis rate-limit script returned an invalid result");
        }
        long count = ((Number) result.get(0)).longValue();
        long ttl = Math.max(1, ((Number) result.get(1)).longValue());
        response.setHeader("X-RateLimit-Limit", Integer.toString(limit));
        response.setHeader("X-RateLimit-Remaining", Long.toString(Math.max(0, limit - count)));
        response.setHeader("X-RateLimit-Reset", Long.toString(Instant.now().plusMillis(ttl).getEpochSecond()));
        response.setHeader("X-RateLimit-Scope", scope);
        if (count > limit) {
            reject(response, ttl);
            return false;
        }
        return true;
    }

    private List<?> execute(String key, int limit) {
        if (algorithm.equals("fixed-window")) {
            DefaultRedisScript<List> script = new DefaultRedisScript<>(FIXED_WINDOW_SCRIPT, List.class);
            return redis.execute(script, List.of(key), Long.toString(windowMillis));
        }
        DefaultRedisScript<List> script = new DefaultRedisScript<>(SLIDING_WINDOW_SCRIPT, List.class);
        long now = System.currentTimeMillis();
        return redis.execute(
                script,
                List.of(key),
                Long.toString(now),
                Long.toString(windowMillis),
                Integer.toString(limit),
                now + ":" + UUID.randomUUID());
    }

    private void reject(HttpServletResponse response, long ttlMillis) throws IOException {
        long retryAfter = Math.max(1, (ttlMillis + 999) / 1000);
        response.setStatus(429);
        response.setHeader("Retry-After", Long.toString(retryAfter));
        response.setContentType("application/problem+json");
        response.getWriter().write("{\"title\":\"Too Many Requests\",\"status\":429,\"detail\":\"Rate limit exceeded\"}");
    }
}
