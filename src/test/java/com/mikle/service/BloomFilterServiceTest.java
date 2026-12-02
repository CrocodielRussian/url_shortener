package com.mikle.service;

import com.mikle.repository.UrlRepository;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class BloomFilterServiceTest {
    private final UrlRepository repository = mock(UrlRepository.class);
    private final BloomFilterService filter = new BloomFilterService(repository);

    @Test
    void loadsPreviouslyStoredCodes() {
        when(repository.findAllShortUrls()).thenReturn(List.of("1234567", "fedcba9"));

        filter.init();

        assertThat(filter.mightExist("1234567")).isTrue();
        assertThat(filter.mightExist("fedcba9")).isTrue();
    }

    @Test
    void remembersAddedCodes() {
        filter.init();

        filter.add("cafe123");
        filter.add("deadbee");

        assertThat(filter.mightExist("cafe123")).isTrue();
        assertThat(filter.mightExist("deadbee")).isTrue();
    }
}
