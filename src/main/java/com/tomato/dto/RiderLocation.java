package com.tomato.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.UUID;

public record RiderLocation(
        @JsonProperty("rider_id") UUID riderId,
        double lat,
        double lng,
        @JsonProperty("last_seen") Instant lastSeen
) {
}
