package com.mikle.service;

import com.mikle.dto.UrlCreated;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@RequiredArgsConstructor
public class UrlCacheListener {
    private final UrlCacheService cache;
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onUrlCreated(UrlCreated event) {
        cache.putUserLongToShort(event.userId(), event.longUrl(), event.shortUrl());
        cache.putShortToLong(event.shortUrl(), event.longUrl());
    }
}
