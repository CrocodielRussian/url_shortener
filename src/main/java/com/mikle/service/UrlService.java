package com.mikle.service;

import com.mikle.model.Url;
import com.mikle.model.User;
import com.mikle.repository.UrlRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class UrlService {

    private final UrlRepository urlRepository;
    private final ShortnerService shortnerService;
    private final UrlCacheService urlCacheService;

    @Transactional
    public Url addUrl(String longUrl, User user) {
        Long userId = user.getId();

        String cachedShortUrl =
                urlCacheService.findShortUrlByUserIdAndLongUrl(userId, longUrl);

        if (cachedShortUrl != null) {
            return urlRepository.findByUserIdAndLongUrl(userId, longUrl)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        }

        Optional<Url> existingUrl =
                urlRepository.findByUserIdAndLongUrl(userId, longUrl);

        if (existingUrl.isPresent()) {
            Url url = existingUrl.get();
            cache(url);
            return url;
        }

        Url newUrl = new Url();
        newUrl.setUser(user);
        newUrl.setLongUrl(longUrl);
        newUrl.setShortUrl(shortnerService.generateShortUrl(longUrl));

        Url savedUrl = urlRepository.save(newUrl);
        cache(savedUrl);
        return savedUrl;
    }

    @Transactional(readOnly = true)
    public String resolveLongUrl(String shortUrl) {
        String longUrl = urlCacheService.findLongUrlByShortUrl(shortUrl);

        if (longUrl == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }

        return longUrl;
    }

    @Transactional(readOnly = true)
    public Url getUrl(Long urlId, User user) {
        return urlRepository.findByIdAndUserId(urlId, user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    @Transactional
    public void deleteUrl(Long urlId, User user) {
        Url url = getUrl(urlId, user);
        urlRepository.delete(url);
        urlCacheService.evictUserLongToShort(user.getId(), url.getLongUrl());
        urlCacheService.evictShortToLong(url.getShortUrl());
    }

    @Transactional
    public void clearUrls(User user) {
        List<Url> urls = urlRepository.findByUserId(user.getId());

        for (Url url : urls) {
            urlCacheService.evictUserLongToShort(user.getId(), url.getLongUrl());
            urlCacheService.evictShortToLong(url.getShortUrl());
        }

        urlRepository.deleteByUserId(user.getId());
    }

    @Transactional(readOnly = true)
    public List<Url> getUserUrls(User user) {
        return urlRepository.findByUserId(user.getId());
    }

    private void cache(Url url) {
        urlCacheService.putUserLongToShort(
                url.getUser().getId(),
                url.getLongUrl(),
                url.getShortUrl()
        );
        urlCacheService.putShortToLong(url.getShortUrl(), url.getLongUrl());
    }
}