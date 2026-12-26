package com.tomato.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.tomato.entity.OrderStatus;

import java.time.Instant;
import java.util.UUID;

// eta_seconds and estimated_arrival are null until a rider is assigned and online.
public record TrackingUpdate(
        @JsonProperty("order_id") UUID orderId,
        OrderStatus status,
        @JsonProperty("rider_id") UUID riderId,
        @JsonProperty("rider_location") RiderLocation riderLocation,
        @JsonProperty("eta_seconds") Long etaSeconds,
        @JsonProperty("estimated_arrival") Instant estimatedArrival
) {
}
