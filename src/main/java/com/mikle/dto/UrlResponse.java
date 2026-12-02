package com.mikle.dto;

public record UrlResponse(
        Long id,
        String shortUrl,
        String longUrl
) {}