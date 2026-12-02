package com.mikle.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ShortnerServiceTest {
    private static final String URL = "https://example.test/article";
    private final ShortnerService service = new ShortnerService();

    @Test
    void firstCandidateUsesSevenCharactersOfTheSha1OfTheUrl() {
        assertThat(service.generateShortUrl(URL, 0)).isEqualTo("4525435");
    }

    @Test
    void retriesHashTheUrlWithTheCurrentAttemptNumber() {
        assertThat(service.generateShortUrl(URL, 1)).isEqualTo("4450733");
        assertThat(service.generateShortUrl(URL, 2)).isEqualTo("ef229bd");
    }

    @Test
    void hashesNonAsciiUrlsAsUtf8() {
        assertThat(service.generateShortUrl("https://example.test/статья", 1))
                .isEqualTo("3f00e4d");
    }
}
