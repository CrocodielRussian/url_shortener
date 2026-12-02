package com.mikle.service;

import com.mikle.dto.UrlCreated;
import com.mikle.model.Url;
import com.mikle.model.User;
import com.mikle.repository.UrlRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class UrlService {

    private final UrlRepository urlRepository;
    private final ShortnerService shortnerService;
    private final UrlCacheService urlCacheService;
    private final ApplicationEventPublisher events;

    @Transactional
    public Url addUrl(String longUrl, User user) {
        Long userId = user.getId();

        Optional<Url> existingUrl = urlRepository.findByUserIdAndLongUrl(userId, longUrl);
        if (existingUrl.isPresent()) {
            return publishCacheUpdate(existingUrl.get());
        }

        Set<String> triedCodes = new HashSet<>();
        for (int attempt = 0; attempt < ShortnerService.MAX_ATTEMPTS; attempt++) {
            String code = shortnerService.generateShortUrl(longUrl, attempt);
            if (!triedCodes.add(code)) {
                continue;
            }

            Optional<Url> savedUrl = urlRepository.insertIfAbsent(userId, longUrl, code);
            if (savedUrl.isPresent()) {
                return publishCacheUpdate(savedUrl.get());
            }

            existingUrl = urlRepository.findByUserIdAndLongUrl(userId, longUrl);
            if (existingUrl.isPresent()) {
                return publishCacheUpdate(existingUrl.get());
            }
        }
        throw new ShortCodeExhaustedException();
    }

    private Url publishCacheUpdate(Url url) {
        events.publishEvent(new UrlCreated(
                url.getUser().getId(),
                url.getLongUrl(),
                url.getShortUrl()
        ));
        return url;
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
}
