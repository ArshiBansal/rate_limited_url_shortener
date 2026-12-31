package com.example.shortener.config;

import com.example.shortener.domain.ApiKey;
import com.example.shortener.repository.ApiKeyRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

@Component
public class ApiKeyInterceptor implements HandlerInterceptor {
    private static final Logger log = LoggerFactory.getLogger(ApiKeyInterceptor.class);
    public static final String DEFAULT_OWNER_ID = "00000000-0000-0000-0000-000000000001";
    private final byte[] expectedKey;
    private final ApiKeyRepository apiKeys;
    private final RateLimitInterceptor rateLimiter;
    private final ShortenerMetrics metrics;

    public ApiKeyInterceptor(
            @Value("${app.api-key.value}") String expectedKey,
            ApiKeyRepository apiKeys,
            RateLimitInterceptor rateLimiter,
            ShortenerMetrics metrics) {
        if (expectedKey == null || expectedKey.isBlank()) {
            throw new IllegalArgumentException("API_KEY must not be blank");
        }
        this.expectedKey = expectedKey.getBytes(StandardCharsets.UTF_8);
        this.apiKeys = apiKeys;
        this.rateLimiter = rateLimiter;
        this.metrics = metrics;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws IOException {
        String authorization = request.getHeader("Authorization");
        String bearerPrefix = "Bearer ";
        String provided = authorization != null
                && authorization.regionMatches(true, 0, bearerPrefix, 0, bearerPrefix.length())
                ? authorization.substring(bearerPrefix.length())
                : "";
        if (MessageDigest.isEqual(expectedKey, provided.getBytes(StandardCharsets.UTF_8))) {
            request.setAttribute(ApiKeyPrincipal.REQUEST_ATTRIBUTE,
                    new ApiKeyPrincipal(DEFAULT_OWNER_ID, "bootstrap", true, ApiKeyPrincipal.ALL_SCOPES));
            return rateLimiter.checkApiKey(request, response);
        }
        if (!provided.isBlank()) {
            try {
                ApiKey key = apiKeys.findByKeyHashAndActiveTrueAndExpiresAtAfter(hash(provided), java.time.Instant.now())
                        .orElse(null);
                if (key != null) {
                    request.setAttribute(ApiKeyPrincipal.REQUEST_ATTRIBUTE,
                            new ApiKeyPrincipal(key.getOwnerId(), key.getId(), false, key.getScopes()));
                    apiKeys.updateLastUsedAt(key.getId(), java.time.Instant.now());
                    return rateLimiter.checkApiKey(request, response);
                }
            } catch (DataAccessException exception) {
                metrics.databaseFailure();
                log.warn("Database unavailable during API-key authentication", exception);
                response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
                response.setContentType("application/problem+json");
                response.getWriter().write("{\"title\":\"Authentication unavailable\",\"status\":503,\"detail\":\"API keys could not be verified\"}");
                return false;
            }
        }
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType("application/problem+json");
        response.getWriter().write("{\"title\":\"Unauthorized\",\"status\":401,\"detail\":\"A valid Bearer API key is required\"}");
        return false;
    }

    public static String hash(String key) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(key.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }
}
