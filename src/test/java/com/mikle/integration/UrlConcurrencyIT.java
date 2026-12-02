package com.mikle.integration;

import com.mikle.model.Url;
import com.mikle.model.User;
import com.mikle.service.ShortnerService;
import java.util.List;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.HttpHeaders;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

class UrlConcurrencyIT extends UrlIntegrationSupport {
    @MockBean ShortnerService shortener;

    @Test
    void concurrentCreationForTheSameOwnerAndUrlReturnsOneIdentity() throws Exception {
        User owner = saveUser("concurrent-owner");
        String longUrl = "https://example.test/concurrent";
        CyclicBarrier candidatesReady = new CyclicBarrier(2);
        AtomicInteger candidates = new AtomicInteger();
        when(shortener.generateShortUrl(longUrl, 0)).thenAnswer(call -> {
            int candidate = candidates.incrementAndGet();
            awaitBothCandidates(candidatesReady);
            return String.format("%07x", candidate);
        });

        Request request = new Request(owner, longUrl);
        List<Url> results = race(request, request);
        List<Url> stored = urls.findByUserId(owner.getId());

        assertThat(stored).hasSize(1);
        Url actual = stored.getFirst();
        assertThat(actual.getLongUrl()).isEqualTo(longUrl);
        assertCacheAndRedirect(actual.getShortUrl(), owner, longUrl);
        String unused = actual.getShortUrl().equals("0000001") ? "0000002" : "0000001";
        assertThat(cache("shortToLong").get(unused)).isNull();
        assertThat(results).allSatisfy(result -> {
            assertThat(result.getId()).isEqualTo(actual.getId());
            assertThat(result.getShortUrl()).isEqualTo(actual.getShortUrl());
        });
    }

    @Test
    void handlesConcurrentShortCodeCollisionWithoutWrongRedisMappings() throws Exception {
        User alice = saveUser("collision-alice");
        User bob = saveUser("collision-bob");
        Request first = new Request(alice, "https://example.test/concurrent/alice");
        Request second = new Request(bob, "https://example.test/concurrent/bob");
        CyclicBarrier candidatesReady = new CyclicBarrier(2);
        String collision = "000000c";
        when(shortener.generateShortUrl(first.longUrl(), 0)).thenAnswer(call -> {
            awaitBothCandidates(candidatesReady);
            return collision;
        });
        when(shortener.generateShortUrl(second.longUrl(), 0)).thenAnswer(call -> {
            awaitBothCandidates(candidatesReady);
            return collision;
        });
        when(shortener.generateShortUrl(first.longUrl(), 1)).thenReturn("c000001");
        when(shortener.generateShortUrl(second.longUrl(), 1)).thenReturn("c000002");

        List<Url> results = race(first, second);

        List<Url> stored = urls.findAll();
        assertThat(stored).hasSize(2).extracting(Url::getShortUrl)
                .doesNotHaveDuplicates().contains(collision);
        assertPersistedAndRoutable(first, results.get(0));
        assertPersistedAndRoutable(second, results.get(1));
    }

    private List<Url> race(Request first, Request second) throws Exception {
        ExecutorService workers = Executors.newFixedThreadPool(2);
        try {
            Future<Url> left = workers.submit(() -> createInNewTransaction(first));
            Future<Url> right = workers.submit(() -> createInNewTransaction(second));
            return List.of(left.get(20, TimeUnit.SECONDS), right.get(20, TimeUnit.SECONDS));
        } finally {
            workers.shutdownNow();
        }
    }

    private Url createInNewTransaction(Request request) {
        return new TransactionTemplate(transactions).execute(status ->
                service.addUrl(request.longUrl(), request.user()));
    }

    private void assertPersistedAndRoutable(Request request, Url returned) throws Exception {
        Url persisted = urls.findByUserIdAndLongUrl(request.user().getId(), request.longUrl())
                .orElseThrow();
        assertThat(returned.getId()).isEqualTo(persisted.getId());
        assertThat(returned.getShortUrl()).isEqualTo(persisted.getShortUrl());
        assertCacheAndRedirect(persisted.getShortUrl(), request.user(), request.longUrl());
    }

    private static void awaitBothCandidates(CyclicBarrier barrier) {
        try {
            barrier.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Short code generation was interrupted", exception);
        } catch (BrokenBarrierException | TimeoutException exception) {
            throw new IllegalStateException("Both transactions did not reach short code generation", exception);
        }
    }

    private void assertCacheAndRedirect(String code, User owner, String longUrl) throws Exception {
        assertThat(cache("shortToLong").get(code, String.class)).isEqualTo(longUrl);
        assertThat(cache("userLongToShort").get(ownerKey(owner, longUrl), String.class)).isEqualTo(code);
        var redirect = mvc.perform(get("/" + code)).andReturn().getResponse();
        assertThat(redirect.getStatus()).isEqualTo(302);
        assertThat(redirect.getHeader(HttpHeaders.LOCATION)).isEqualTo(longUrl);
    }

    private record Request(User user, String longUrl) {}
}
