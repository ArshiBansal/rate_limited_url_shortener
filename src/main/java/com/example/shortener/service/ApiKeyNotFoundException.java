package com.example.shortener.service;

public class ApiKeyNotFoundException extends RuntimeException {
    public ApiKeyNotFoundException(String keyId) {
        super("No active API key exists with id '" + keyId + "'");
    }
}
