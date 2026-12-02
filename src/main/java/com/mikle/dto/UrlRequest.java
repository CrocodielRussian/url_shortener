package com.mikle.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record UrlRequest(
        @NotBlank
        @Size(max = 2048)
        @Pattern(regexp = "https?://.+", message = "Only HTTP(S) URLs are supported")
        String url
) {}