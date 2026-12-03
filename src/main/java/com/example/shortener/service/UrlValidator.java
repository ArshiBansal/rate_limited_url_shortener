package com.example.shortener.service;

import java.net.URI;

public final class UrlValidator {
    private UrlValidator() {
    }

    public static String validate(String value) {
        final URI uri;
        try {
            uri = URI.create(value);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("originalUrl must be a valid absolute HTTP or HTTPS URL");
        }

        String scheme = uri.getScheme();
        if (scheme == null
                || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))
                || uri.getHost() == null
                || uri.getUserInfo() != null) {
            throw new IllegalArgumentException("originalUrl must be a valid absolute HTTP or HTTPS URL");
        }
        return uri.toASCIIString();
    }
}
