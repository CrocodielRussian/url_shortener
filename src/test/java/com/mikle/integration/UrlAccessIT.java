package com.mikle.integration;

import com.mikle.dto.UrlRequest;
import com.mikle.dto.UrlResponse;
import com.mikle.model.User;
import com.mikle.service.ShortnerService;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class UrlAccessIT extends UrlIntegrationSupport {
    private static final String SUBJECT = "access-user";
    private static final String LONG_URL = "https://example.test/access";
    private static final String SHORT_URL_PATTERN = Pattern.quote(BASE_URL) + "/[0-9a-f]{7}";

    @Autowired ShortnerService shortener;

    @ParameterizedTest
    @MethodSource("protectedRoutes")
    void distinguishesMissingAuthenticationFromMissingAuthority(
            HttpMethod method, String path, String unrelatedScope) throws Exception {
        mvc.perform(request(method, path)).andExpect(status().isUnauthorized());
        mvc.perform(request(method, path).with(caller(SUBJECT, unrelatedScope)))
                .andExpect(status().isForbidden());

        assertThat(users.count()).isZero();
        assertThat(urls.count()).isZero();
    }

    static Stream<Arguments> protectedRoutes() {
        return Stream.of(
                Arguments.of(HttpMethod.GET, API + "/my", WRITE),
                Arguments.of(HttpMethod.GET, API + "/1", DELETE),
                Arguments.of(HttpMethod.POST, API, READ),
                Arguments.of(HttpMethod.DELETE, API + "/1", WRITE),
                Arguments.of(HttpMethod.DELETE, API, READ)
        );
    }

    @ParameterizedTest
    @MethodSource("invalidUrls")
    void rejectsInvalidUrlBeforeCreatingAnything(String candidate) throws Exception {
        mvc.perform(post(API).with(caller(SUBJECT, WRITE))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(new UrlRequest(candidate))))
                .andExpect(status().isBadRequest());

        assertThat(urls.count()).isZero();
    }

    static Stream<String> invalidUrls() {
        return Stream.of("", " ", "ftp://example.test/file", "https://",
                "https://" + "a".repeat(2041));
    }

    @Test
    void createsReadsRedirectsAndDeletesWithIndividualScopes() throws Exception {
        UrlResponse response = create(SUBJECT, LONG_URL);

        assertThat(response.id()).isPositive();
        assertThat(response.shortUrl()).matches(SHORT_URL_PATTERN);
        assertThat(response.longUrl()).isEqualTo(LONG_URL);

        mvc.perform(get(API + "/{id}", response.id()).with(caller(SUBJECT, READ)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(response.id().intValue()))
                .andExpect(jsonPath("$.shortUrl").value(response.shortUrl()))
                .andExpect(jsonPath("$.longUrl").value(LONG_URL));
        mvc.perform(get("/" + code(response)))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION, LONG_URL));
        mvc.perform(delete(API + "/{id}", response.id()).with(caller(SUBJECT, DELETE)))
                .andExpect(status().isNoContent());
        mvc.perform(get(API + "/{id}", response.id()).with(caller(SUBJECT, READ)))
                .andExpect(status().isNotFound());
        mvc.perform(get("/" + code(response))).andExpect(status().isNotFound());
    }

    @Test
    void allowsAnonymousRedirectForAStoredSevenCharacterCode() throws Exception {
        String code = "1234abc";
        mvc.perform(get("/{code}", code)).andExpect(status().isNotFound());
        storeUrl(saveUser(SUBJECT), code, LONG_URL);

        mvc.perform(get("/{code}", code))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION, LONG_URL));
    }

    @ParameterizedTest
    @ValueSource(strings = {"123abc", "1234abcd", "1234abcde", "1234ABC", "1234abg"})
    void rejectsMalformedCodesInTheControllerAndKeepsThemOutOfThePublicRoute(String code)
            throws Exception {
        storeUrl(saveUser(SUBJECT), code, LONG_URL);

        mvc.perform(get("/{code}", code)).andExpect(status().isUnauthorized());
        mvc.perform(get("/{code}", code).with(caller(SUBJECT, READ)))
                .andExpect(status().isNotFound());
    }

    @Test
    void usesTheThirdSha1CandidateWhenTheFirstTwoCodesAreTaken() throws Exception {
        String longUrl = "https://example.test/article";
        User previousOwner = saveUser("previous-owner");
        storeUrl(previousOwner, "4525435", "https://example.test/first");
        storeUrl(previousOwner, "4450733", "https://example.test/second");

        UrlResponse created = create(SUBJECT, longUrl);

        assertThat(code(created)).isEqualTo("ef229bd");
        assertThat(urls.count()).isEqualTo(3);
        mvc.perform(get("/{code}", code(created)))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION, longUrl));
    }

    @Test
    void returns503WithoutCreatingAUrlOrCacheMappingsWhenEveryCandidateIsTaken() throws Exception {
        User previousOwner = saveUser("previous-owner");
        User requester = saveUser(SUBJECT);
        for (int attempt = 0; attempt < ShortnerService.MAX_ATTEMPTS; attempt++) {
            storeUrl(previousOwner, shortener.generateShortUrl(LONG_URL, attempt),
                    "https://example.test/occupied/" + attempt);
        }

        mvc.perform(post(API).with(caller(SUBJECT, WRITE))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(new UrlRequest(LONG_URL))))
                .andExpect(status().isServiceUnavailable());

        assertThat(urls.count()).isEqualTo(ShortnerService.MAX_ATTEMPTS);
        assertThat(urls.findByUserId(requester.getId())).isEmpty();
        assertThat(cache("userLongToShort").get(ownerKey(requester, LONG_URL))).isNull();
        for (int attempt = 0; attempt < ShortnerService.MAX_ATTEMPTS; attempt++) {
            assertThat(cache("shortToLong").get(shortener.generateShortUrl(LONG_URL, attempt))).isNull();
        }
    }

    @Test
    void acceptsAnHttpUrlOfExactly2048Characters() throws Exception {
        String value = "http://example.test/" + "a".repeat(2028);
        assertThat(value).hasSize(2048);

        mvc.perform(post(API).with(caller(SUBJECT, WRITE))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(new UrlRequest(value))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.shortUrl", matchesPattern(SHORT_URL_PATTERN)))
                .andExpect(jsonPath("$.longUrl").value(value));
    }
}
