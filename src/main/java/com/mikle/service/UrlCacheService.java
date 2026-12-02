package com.mikle.service;

import com.mikle.repository.UrlRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.CachePut;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import com.mikle.model.Url;
import org.springframework.web.server.ResponseStatusException;

@Component
@RequiredArgsConstructor
public class UrlCacheService {

    private final UrlRepository urlRepository;

    @Cacheable(
            cacheNames = "shortToLong",
            key = "#shortUrl",
            unless = "#result == null"
    )
    public String findLongUrlByShortUrl(String shortUrl) {
        return urlRepository.findLongUrlByShortUrl(shortUrl).map(Url::getLongUrl)
                .orElseThrow(
                    () -> new ResponseStatusException(HttpStatus.NOT_FOUND)
                );
    }

    @Cacheable(
            cacheNames = "userLongToShort",
            key = "#userId + ':' + #longUrl",
            unless = "#result == null"
    )
    public String findShortUrlByUserIdAndLongUrl(Long userId, String longUrl) {
        return urlRepository.findShortUrlByUserIdAndLongUrl(userId, longUrl).map(Url::getShortUrl)
                .orElseThrow(
                        () -> new ResponseStatusException(HttpStatus.NOT_FOUND)
                );
    }

    @CachePut(cacheNames = "shortToLong", key = "#shortUrl")
    public String putShortToLong(String shortUrl, String longUrl) {
        return longUrl;
    }

    @CachePut(cacheNames = "userLongToShort", key = "#userId + ':' + #longUrl")
    public String putUserLongToShort(Long userId, String longUrl, String shortUrl) {
        return shortUrl;
    }

    @CacheEvict(cacheNames = "shortToLong", key = "#shortUrl")
    public void evictShortToLong(String shortUrl) {
    }

    @CacheEvict(cacheNames = "userLongToShort", key = "#userId + ':' + #longUrl")
    public void evictUserLongToShort(Long userId, String longUrl) {
    }
}