package com.mikle.integration;

import com.mikle.dto.UrlRequest;
import com.mikle.model.Url;
import com.mikle.model.User;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class UrlTransactionIT extends UrlIntegrationSupport {
    @Test
    void committedCreateAndDeleteAreVisibleToPublicRedirects() throws Exception {
        User owner = saveUser("commit-owner");
        String longUrl = "https://example.test/commit";
        TransactionTemplate transaction = new TransactionTemplate(transactions);

        Url committed = transaction.execute(status -> {
            Url created = service.addUrl(longUrl, owner);
            assertThat(cache("shortToLong").get(created.getShortUrl())).isNull();
            assertThat(cache("userLongToShort").get(ownerKey(owner, longUrl))).isNull();
            return created;
        });
        assertThat(committed).isNotNull();
        assertThat(cache("shortToLong").get(committed.getShortUrl(), String.class)).isEqualTo(longUrl);
        assertThat(cache("userLongToShort").get(ownerKey(owner, longUrl), String.class))
                .isEqualTo(committed.getShortUrl());

        mvc.perform(get("/" + committed.getShortUrl()))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION, longUrl));

        transaction.executeWithoutResult(status -> service.deleteUrl(committed.getId(), owner));

        assertThat(urls.findById(committed.getId())).isEmpty();
        mvc.perform(get("/" + committed.getShortUrl())).andExpect(status().isNotFound());
    }

    @Test
    void rolledBackCreateLeavesNeitherPublicRedirectNorOwnerCacheEntry() throws Exception {
        User owner = saveUser("rollback-create-owner");
        String longUrl = "https://example.test/rollback-create";
        TransactionTemplate transaction = new TransactionTemplate(transactions);

        Url rolledBack = transaction.execute(status -> {
            Url url = service.addUrl(longUrl, owner);
            status.setRollbackOnly();
            return url;
        });
        assertThat(rolledBack).isNotNull();
        assertThat(urls.findById(rolledBack.getId())).isEmpty();

        String publicMapping = cache("shortToLong").get(rolledBack.getShortUrl(), String.class);
        String ownerMapping = cache("userLongToShort").get(ownerKey(owner, longUrl), String.class);
        int publicStatus = mvc.perform(get("/" + rolledBack.getShortUrl()))
                .andReturn().getResponse().getStatus();
        int retryStatus = mvc.perform(post(API).with(caller(owner.getKeycloakSubject(), WRITE))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(new UrlRequest(longUrl))))
                .andReturn().getResponse().getStatus();
        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(publicStatus).as("public redirect status after rollback").isEqualTo(404);
            softly.assertThat(publicMapping).as("public mapping after rollback").isNull();
            softly.assertThat(ownerMapping).as("owner mapping after rollback").isNull();
            softly.assertThat(retryStatus).as("retry of the same POST after rollback").isEqualTo(201);
        });
    }

    @Test
    void rolledBackDeletePreservesTheCommittedUrlAndItsPublicRedirect() throws Exception {
        User owner = saveUser("rollback-delete-owner");
        String longUrl = "https://example.test/rollback-delete";
        Url committed = service.addUrl(longUrl, owner);
        TransactionTemplate transaction = new TransactionTemplate(transactions);

        transaction.executeWithoutResult(status -> {
            service.deleteUrl(committed.getId(), owner);
            status.setRollbackOnly();
        });

        assertThat(urls.findById(committed.getId())).isPresent();
        mvc.perform(get("/" + committed.getShortUrl()))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION, longUrl));
        assertThat(cache("shortToLong").get(committed.getShortUrl(), String.class)).isEqualTo(longUrl);
    }
}
