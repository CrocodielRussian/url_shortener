package com.mikle.controller;

import com.mikle.dto.UrlRequest;
import com.mikle.dto.UrlResponse;
import com.mikle.model.Url;
import com.mikle.model.User;
import com.mikle.security.CurrentUserService;
import com.mikle.service.UrlService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/url")
@RequiredArgsConstructor
public class UrlController {

    @Value("${app.base-url}")
    private String baseUrl;

    private final UrlService urlService;
    private final CurrentUserService currentUserService;

    @PostMapping
    public ResponseEntity<UrlResponse> add(
            @Valid @RequestBody UrlRequest request,
            Authentication authentication
    ) {
        User user = currentUserService.getCurrentUser(authentication);
        Url url = urlService.addUrl(request.url(), user);
        return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(url));
    }

    @GetMapping("/my")
    public ResponseEntity<List<UrlResponse>> getUrls(Authentication authentication) {
        User user = currentUserService.getCurrentUser(authentication);
        List<UrlResponse> urls = urlService.getUserUrls(user)
                .stream()
                .map(this::toResponse)
                .toList();
        return ResponseEntity.ok(urls);
    }

    @GetMapping("/{id}")
    public ResponseEntity<UrlResponse> getUrl(
            @PathVariable Long id,
            Authentication authentication
    ) {
        User user = currentUserService.getCurrentUser(authentication);
        return ResponseEntity.ok(toResponse(urlService.getUrl(id, user)));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(
            @PathVariable Long id,
            Authentication authentication
    ) {
        User user = currentUserService.getCurrentUser(authentication);
        urlService.deleteUrl(id, user);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping
    public ResponseEntity<Void> clearUrls(Authentication authentication) {
        User user = currentUserService.getCurrentUser(authentication);
        urlService.clearUrls(user);
        return ResponseEntity.noContent().build();
    }

    private UrlResponse toResponse(Url url) {
        return new UrlResponse(
                url.getId(),
                baseUrl.replaceAll("/$", "") + "/" + url.getShortUrl(),
                url.getLongUrl()
        );
    }
}