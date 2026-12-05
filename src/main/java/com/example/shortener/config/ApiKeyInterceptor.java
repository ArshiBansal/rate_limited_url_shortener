package com.example.shortener.config;

import com.example.shortener.domain.ApiKey;
import com.example.shortener.repository.ApiKeyRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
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
    public static final String DEFAULT_OWNER_ID = "00000000-0000-0000-0000-000000000001";
    private final byte[] expectedKey;
    private final ApiKeyRepository apiKeys;
    private final RateLimitInterceptor rateLimiter;

    public ApiKeyInterceptor(
            @Value("${app.api-key}") String expectedKey,
            ApiKeyRepository apiKeys,
            RateLimitInterceptor rateLimiter) {
        if (expectedKey == null || expectedKey.isBlank()) {
            throw new IllegalArgumentException("API_KEY must not be blank");
        }
        this.expectedKey = expectedKey.getBytes(StandardCharsets.UTF_8);
        this.apiKeys = apiKeys;
        this.rateLimiter = rateLimiter;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws IOException {
        String authorization = request.getHeader("Authorization");
        String provided = authorization != null && authorization.startsWith("Bearer ")
                ? authorization.substring("Bearer ".length())
                : "";
        if (MessageDigest.isEqual(expectedKey, provided.getBytes(StandardCharsets.UTF_8))) {
            request.setAttribute(ApiKeyPrincipal.REQUEST_ATTRIBUTE,
                    new ApiKeyPrincipal(DEFAULT_OWNER_ID, "bootstrap", true));
            return rateLimiter.checkApiKey(request, response);
        }
        if (!provided.isBlank()) {
            ApiKey key = apiKeys.findByKeyHashAndActiveTrue(hash(provided)).orElse(null);
            if (key != null) {
                request.setAttribute(ApiKeyPrincipal.REQUEST_ATTRIBUTE,
                        new ApiKeyPrincipal(key.getOwnerId(), key.getId(), false));
                return rateLimiter.checkApiKey(request, response);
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
