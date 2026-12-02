package com.mikle.service;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
public class ShortCodeExhaustedException extends RuntimeException {
    public ShortCodeExhaustedException() {
        super("Could not allocate a short URL code");
    }
}
