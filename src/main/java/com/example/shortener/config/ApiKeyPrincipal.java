package com.example.shortener.config;

public record ApiKeyPrincipal(String ownerId, String keyId, boolean administrator) {
    public static final String REQUEST_ATTRIBUTE = ApiKeyPrincipal.class.getName();
}
