package com.tomato.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.util.UUID;

public record PaymentWebhook(String id, String type, Data data) {

    public record Data(@JsonProperty("order_id") UUID orderId, BigDecimal amount) {
    }
}