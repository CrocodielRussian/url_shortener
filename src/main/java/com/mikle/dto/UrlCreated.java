package com.mikle.dto;

public record UrlCreated(
        Long userId,
        String longUrl,
        String shortUrl
) {}
