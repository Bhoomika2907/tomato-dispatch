package com.tomato.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.tomato.entity.OrderStatus;
import com.tomato.support.Delay;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public record DelayReport(
        int count,
        @JsonProperty("by_reason") Map<Delay.Reason, Long> byReason,
        List<Entry> delays
) {

    public record Entry(
            @JsonProperty("order_id") UUID orderId,
            OrderStatus status,
            @JsonProperty("restaurant_id") UUID restaurantId,
            @JsonProperty("rider_id") UUID riderId,
            Delay.Reason reason,
            String message,
            @JsonProperty("late_by_minutes") long lateByMinutes
    ) {
    }
}
