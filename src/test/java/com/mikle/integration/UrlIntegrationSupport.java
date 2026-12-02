package com.mikle.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mikle.dto.UrlRequest;
import com.mikle.dto.UrlResponse;
import com.mikle.model.Url;
import com.mikle.model.User;
import com.mikle.repository.UrlRepository;
import com.mikle.repository.UserRepository;
import com.mikle.service.UrlService;
import java.net.URI;
import java.util.Objects;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.lifecycle.Startables;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Tag("integration")
@SpringBootTest(properties = {
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.open-in-view=false",
        "app.base-url=https://short.test/",
})
@AutoConfigureMockMvc
abstract class UrlIntegrationSupport {
    static final String BASE_URL = "https://short.test";
    static final String API = "/api/url";
    static final String READ = "url:read";
    static final String WRITE = "url:write";
    static final String DELETE = "url:delete";

    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");
    private static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine")
            .withExposedPorts(6379);

    static {
        // Share the containers for the lifetime of the test JVM and its cached Spring contexts.
        Startables.deepStart(Stream.of(POSTGRES, REDIS)).join();
    }

    @DynamicPropertySource
    static void serviceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", REDIS::getFirstMappedPort);
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UrlRepository urls;
    @Autowired UserRepository users;
    @Autowired UrlService service;
    @Autowired CacheManager cacheManager;
    @Autowired StringRedisTemplate redis;
    @Autowired PlatformTransactionManager transactions;

    @BeforeEach
    void resetDatabaseAndCaches() {
        urls.deleteAllInBatch();
        users.deleteAllInBatch();
        cache("shortToLong").clear();
        cache("userLongToShort").clear();
    }

    JwtRequestPostProcessor caller(String subject, String... scopes) {
        return jwt().jwt(token -> token.subject(subject).claim("preferred_username", subject))
                .authorities(Stream.of(scopes)
                        .map(scope -> new SimpleGrantedAuthority("SCOPE_" + scope))
                        .toArray(SimpleGrantedAuthority[]::new));
    }

    UrlResponse create(String subject, String longUrl) throws Exception {
        String body = mvc.perform(post(API)
                        .with(caller(subject, WRITE))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(new UrlRequest(longUrl))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json.readValue(body, UrlResponse.class);
    }

    User saveUser(String subject) {
        User user = new User();
        user.setUsername(subject);
        user.setKeycloakSubject(subject);
        return users.saveAndFlush(user);
    }

    Url storeUrl(User owner, String code, String longUrl) {
        Url url = new Url();
        url.setUser(owner);
        url.setShortUrl(code);
        url.setLongUrl(longUrl);
        return urls.saveAndFlush(url);
    }

    Cache cache(String name) {
        return Objects.requireNonNull(cacheManager.getCache(name), name);
    }

    String code(UrlResponse url) {
        return URI.create(url.shortUrl()).getPath().substring(1);
    }

    String ownerKey(User owner, String longUrl) {
        return owner.getId() + ":" + longUrl;
    }
}
