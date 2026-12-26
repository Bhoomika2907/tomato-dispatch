package com.tomato.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.UUID;

public record NearbyRider(
        @JsonProperty("rider_id") UUID riderId,
        @JsonProperty("distance_km") double distanceKm
) {
}
