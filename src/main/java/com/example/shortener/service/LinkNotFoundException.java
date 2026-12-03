package com.example.shortener.service;

public class LinkNotFoundException extends RuntimeException {
    public LinkNotFoundException(String alias) {
        super("No active link exists for alias '" + alias + "'");
    }
}
