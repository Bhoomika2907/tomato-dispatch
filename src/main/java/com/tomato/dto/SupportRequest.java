package com.tomato.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.UUID;

// Without an order_id, we answer about the customer's newest order.
public record SupportRequest(
        @NotBlank @Size(max = 500) @JsonAlias({"message", "query"}) String question,
        @JsonProperty("order_id") @JsonAlias("orderId") UUID orderId
) {
}
