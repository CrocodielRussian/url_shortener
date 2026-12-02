package com.mikle.integration;

import com.mikle.dto.UrlResponse;
import com.mikle.model.User;
import com.mikle.service.UrlCacheService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class UrlLifecycleIT extends UrlIntegrationSupport {
    @Autowired UrlCacheService cacheLookups;

    @Test
    void keepsOwnersSeparateWhenTheyShortenTheSameLongUrl() throws Exception {
        String shared = "https://example.test/shared";
        User alice = saveUser("alice");
        User bob = saveUser("bob");

        UrlResponse first = create("alice", shared);
        assertThat(create("alice", shared)).isEqualTo(first);
        assertThat(urls.findByUserId(alice.getId())).hasSize(1);
        UrlResponse second = create("bob", shared);
        assertThat(second.id()).isNotEqualTo(first.id());
        assertThat(second.shortUrl()).isNotEqualTo(first.shortUrl());
        assertThat(urls.count()).isEqualTo(2);
        assertMappings(alice, first);
        assertMappings(bob, second);

        mvc.perform(get(API + "/{id}", first.id()).with(caller("bob", READ)))
                .andExpect(status().isNotFound());
        mvc.perform(delete(API + "/{id}", first.id()).with(caller("bob", DELETE)))
                .andExpect(status().isNotFound());
        mvc.perform(get(API + "/my").with(caller("alice", READ)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(first.id().intValue()));
        mvc.perform(get(API + "/my").with(caller("bob", READ)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(second.id().intValue()));

        mvc.perform(delete(API).with(caller("bob", DELETE))).andExpect(status().isNoContent());

        assertMissingMappings(bob, second);
        assertMappings(alice, first);
        mvc.perform(get(API + "/my").with(caller("bob", READ)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/" + code(second))).andExpect(status().isNotFound());
        mvc.perform(get("/" + code(first)))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION, shared));

        mvc.perform(delete(API + "/{id}", first.id()).with(caller("alice", DELETE)))
                .andExpect(status().isNoContent());
        assertMissingMappings(alice, first);
        assertThat(urls.count()).isZero();
    }

    @Test
    void resolvesColdAndWarmRedisWithoutCachingMisses() throws Exception {
        String code = "0c01dca";
        String longUrl = "https://example.test/cold-cache";
        User owner = saveUser("cold-owner");

        mvc.perform(get("/" + code)).andExpect(status().isNotFound());
        assertThat(redis.hasKey("shortToLong::" + code)).isFalse();
        assertThat(cacheLookups.findShortUrlByUserIdAndLongUrl(owner.getId(), longUrl)).isNull();
        assertThat(redis.hasKey("userLongToShort::" + ownerKey(owner, longUrl))).isFalse();
        storeUrl(owner, code, longUrl);

        mvc.perform(get("/" + code))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION, longUrl));
        assertThat(redis.hasKey("shortToLong::" + code)).isTrue();
        assertThat(cache("shortToLong").get(code, String.class)).isEqualTo(longUrl);

        assertThat(cache("userLongToShort").get(ownerKey(owner, longUrl))).isNull();
        UrlResponse reused = create(owner.getKeycloakSubject(), longUrl);
        assertThat(code(reused)).isEqualTo(code);
        assertThat(urls.count()).isEqualTo(1);
        assertMappings(owner, reused);

        String cachedMarker = "https://example.test/warm-cache";
        cache("shortToLong").put(code, cachedMarker);
        mvc.perform(get("/" + code))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION, cachedMarker));
    }

    private void assertMappings(User owner, UrlResponse url) {
        assertThat(redis.hasKey("shortToLong::" + code(url))).isTrue();
        assertThat(redis.hasKey("userLongToShort::" + ownerKey(owner, url.longUrl()))).isTrue();
        assertThat(cache("shortToLong").get(code(url), String.class)).isEqualTo(url.longUrl());
        assertThat(cache("userLongToShort").get(ownerKey(owner, url.longUrl()), String.class))
                .isEqualTo(code(url));
    }

    private void assertMissingMappings(User owner, UrlResponse url) {
        assertThat(redis.hasKey("shortToLong::" + code(url))).isFalse();
        assertThat(redis.hasKey("userLongToShort::" + ownerKey(owner, url.longUrl()))).isFalse();
    }
}
