package com.example.shortener.config;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.Set;

public record ApiKeyPrincipal(String ownerId, String keyId, boolean administrator, Set<String> scopes) {
    public static final String REQUEST_ATTRIBUTE = ApiKeyPrincipal.class.getName();
    public static final Set<String> ALL_SCOPES = Set.of("links:read", "links:write", "keys:manage");
    public static final Set<String> DEFAULT_SCOPES = Set.of("links:read", "links:write");

    public ApiKeyPrincipal(String ownerId, String keyId, boolean administrator) {
        this(ownerId, keyId, administrator, administrator ? ALL_SCOPES : DEFAULT_SCOPES);
    }

    public ApiKeyPrincipal {
        scopes = Set.copyOf(scopes);
    }

    public boolean hasScope(String scope) {
        return administrator || scopes.contains(scope);
    }

    public void requireScope(String scope) {
        if (!hasScope(scope)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "API key does not have the required scope");
        }
    }
}
