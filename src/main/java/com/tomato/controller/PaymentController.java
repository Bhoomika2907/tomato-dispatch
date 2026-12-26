package com.tomato.controller;

import com.tomato.dto.PaymentWebhook;
import com.tomato.dto.WebhookResponse;
import com.tomato.exception.ApiException;
import com.tomato.security.WebhookSignatureVerifier;
import com.tomato.service.PaymentService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

@RestController
@RequestMapping("/api/payments")
@RequiredArgsConstructor
public class PaymentController {

    private final WebhookSignatureVerifier signatureVerifier;
    private final PaymentService paymentService;
    private final JsonMapper jsonMapper;

    // We take the raw bytes because the signature covers the exact body that was sent.
    @PostMapping("/webhook")
    public WebhookResponse webhook(@RequestHeader(name = "X-Signature", required = false) String signature,
                                   @RequestBody byte[] rawBody) {
        signatureVerifier.verify(signature, rawBody);
        return paymentService.handle(parse(rawBody));
    }

    private PaymentWebhook parse(byte[] rawBody) {
        try {
            return jsonMapper.readValue(rawBody, PaymentWebhook.class);
        } catch (JacksonException ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "MALFORMED_JSON", "Webhook body is not valid JSON");
        }
    }
}