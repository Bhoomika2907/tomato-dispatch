package com.tomato.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.tomato.entity.OrderStatus;

import java.util.Collection;
import java.util.UUID;

// tools_used is empty when we do not know the answer. chosen_by is "claude" or "rules".
public record SupportAnswer(
        String answer,
        @JsonProperty("order_id") UUID orderId,
        OrderStatus status,
        @JsonProperty("tools_used") Collection<String> toolsUsed,
        @JsonProperty("chosen_by") String chosenBy
) {
}
