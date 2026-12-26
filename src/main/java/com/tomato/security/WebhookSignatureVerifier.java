package com.tomato.security;

import com.tomato.exception.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;

@Component
public class WebhookSignatureVerifier {

    private static final long TOLERANCE_SECONDS = 300;

    private final byte[] secret;

    public WebhookSignatureVerifier(@Value("${app.payments.webhook-secret}") String secret) {
        if (secret.isBlank()) {
            throw new IllegalStateException("PAYMENT_WEBHOOK_SECRET is not set");
        }
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
    }

    // Header format: t=<unix seconds>,v1=<hex HMAC-SHA256(secret, "<t>.<raw body>")>
    public void verify(String header, byte[] rawBody) {
        String timestamp = null;
        String signature = null;
        for (String part : header == null ? new String[0] : header.split(",")) {
            String trimmed = part.trim();
            if (trimmed.startsWith("t=")) {
                timestamp = trimmed.substring(2);
            } else if (trimmed.startsWith("v1=")) {
                signature = trimmed.substring(3);
            }
        }
        if (timestamp == null || signature == null) {
            throw rejected("X-Signature header is missing or malformed");
        }

        try {
            byte[] received = HexFormat.of().parseHex(signature);
            byte[] expected = hmac(timestamp, rawBody);
            // Constant-time comparison: the time taken does not reveal how many bytes matched.
            if (!MessageDigest.isEqual(expected, received)) {
                throw rejected("Signature does not match");
            }
            long ageSeconds = Instant.now().getEpochSecond() - Long.parseLong(timestamp);
            if (Math.abs(ageSeconds) > TOLERANCE_SECONDS) {
                throw rejected("Signature timestamp is too old");
            }
        } catch (IllegalArgumentException ex) {
            throw rejected("X-Signature header is missing or malformed");
        }
    }

    private byte[] hmac(String timestamp, byte[] rawBody) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            mac.update((timestamp + ".").getBytes(StandardCharsets.UTF_8));
            return mac.doFinal(rawBody);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private ApiException rejected(String message) {
        return new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_SIGNATURE", message);
    }
}