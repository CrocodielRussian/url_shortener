package com.mikle.service;

import com.mikle.dto.UrlCreated;
import com.mikle.model.Url;
import com.mikle.model.User;
import com.mikle.repository.UrlRepository;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class UrlServiceTest {
    private static final String LONG_URL = "https://example.test/page";
    private static final String SHORT_CODE = "abcdef1";
    private final UrlRepository urls = mock(UrlRepository.class);
    private final ShortnerService shortener = mock(ShortnerService.class);
    private final UrlCacheService cache = mock(UrlCacheService.class);
    private final ApplicationEventPublisher eventPublisher = mock(ApplicationEventPublisher.class);
    private final UrlService service = new UrlService(urls, shortener, cache, eventPublisher);
    private final User owner = new User();

    @BeforeEach
    void assignOwnerId() {
        owner.setId(1L);
    }

    @Test
    void createsAUrlOwnedByTheCallerAndPublishesItsCacheEvent() {
        Url stored = existingUrl();
        when(shortener.generateShortUrl(LONG_URL, 0)).thenReturn(SHORT_CODE);
        when(urls.insertIfAbsent(owner.getId(), LONG_URL, SHORT_CODE))
                .thenReturn(Optional.of(stored));

        Url result = service.addUrl(LONG_URL, owner);

        assertThat(result.getId()).isEqualTo(42L);
        assertThat(result.getLongUrl()).isEqualTo(LONG_URL);
        assertThat(result.getShortUrl()).isEqualTo(SHORT_CODE);
        assertThat(result.getUser()).isSameAs(owner);
        verify(eventPublisher).publishEvent(new UrlCreated(owner.getId(), LONG_URL, SHORT_CODE));
        verifyNoInteractions(cache);
    }

    @Test
    void returnsAnExistingOwnersUrlWithoutGeneratingAnotherCode() {
        Url stored = existingUrl();
        when(urls.findByUserIdAndLongUrl(owner.getId(), LONG_URL)).thenReturn(Optional.of(stored));

        assertThat(service.addUrl(LONG_URL, owner)).isSameAs(stored);
        verifyNoInteractions(shortener);
        verify(urls, never()).insertIfAbsent(anyLong(), anyString(), anyString());
        verify(eventPublisher).publishEvent(new UrlCreated(owner.getId(), LONG_URL, SHORT_CODE));
        verifyNoInteractions(cache);
    }

    @Test
    void reportsExhaustionWithoutPublishingACacheEvent() {
        for (int attempt = 0; attempt < ShortnerService.MAX_ATTEMPTS; attempt++) {
            when(shortener.generateShortUrl(LONG_URL, attempt)).thenReturn("000000" + attempt);
        }

        assertThatExceptionOfType(ShortCodeExhaustedException.class)
                .isThrownBy(() -> service.addUrl(LONG_URL, owner));

        verify(urls, times(ShortnerService.MAX_ATTEMPTS))
                .insertIfAbsent(eq(owner.getId()), eq(LONG_URL), anyString());
        verifyNoInteractions(cache, eventPublisher);
    }

    @Test
    void resolvesKnownShortCodeAndReportsUnknownCodeAsNotFound() {
        when(cache.findLongUrlByShortUrl(SHORT_CODE)).thenReturn(LONG_URL);

        assertThat(service.resolveLongUrl(SHORT_CODE)).isEqualTo(LONG_URL);
        assertThatExceptionOfType(ResponseStatusException.class)
                .isThrownBy(() -> service.resolveLongUrl("badc0de"))
                .satisfies(error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void doesNotReturnOrDeleteAnotherOwnersUrl() {
        Url stored = existingUrl();
        User other = new User();
        other.setId(2L);
        when(urls.findByIdAndUserId(stored.getId(), owner.getId())).thenReturn(Optional.of(stored));

        assertThat(service.getUrl(stored.getId(), owner)).isSameAs(stored);
        assertThatExceptionOfType(ResponseStatusException.class)
                .isThrownBy(() -> service.getUrl(stored.getId(), other))
                .satisfies(error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThatExceptionOfType(ResponseStatusException.class)
                .isThrownBy(() -> service.deleteUrl(stored.getId(), other))
                .satisfies(error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        verify(urls, never()).delete(any(Url.class));
        verifyNoInteractions(cache);
    }

    @Test
    void listsTheOwnersUrlsAndEvictsBothMappingsWhenDeletingOne() {
        Url stored = existingUrl();
        when(urls.findByUserId(owner.getId())).thenReturn(List.of(stored));
        when(urls.findByIdAndUserId(stored.getId(), owner.getId())).thenReturn(Optional.of(stored));

        assertThat(service.getUserUrls(owner)).containsExactly(stored);

        service.deleteUrl(stored.getId(), owner);

        verify(urls).delete(stored);
        verify(cache).evictShortToLong(SHORT_CODE);
        verify(cache).evictUserLongToShort(owner.getId(), LONG_URL);
    }

    private Url existingUrl() {
        Url stored = new Url();
        stored.setId(42L);
        stored.setUser(owner);
        stored.setLongUrl(LONG_URL);
        stored.setShortUrl(SHORT_CODE);
        return stored;
    }
}
