package com.mikle.service;

import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

@Service
public class ShortnerService {
    public static final int MAX_ATTEMPTS = 9;
    private static final int CODE_LENGTH = 7;

    public String generateShortUrl(String longUrl, int attempt) {
        String input = attempt == 0 ? longUrl : longUrl + ":" + attempt;
        try {
            MessageDigest sha1 = MessageDigest.getInstance("SHA-1");
            byte[] hash = sha1.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash).substring(0, CODE_LENGTH);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-1 is unavailable", e);
        }
    }
}
