package com.tomato.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record EvalActorsRequest(
        @NotNull @Min(0) @Max(1000) Integer riders,
        @NotNull @Min(0) @Max(1000) Integer restaurants,
        @NotNull @Min(0) @Max(1000) Integer customers,
        @NotNull @Valid GeoPoint near,
        @JsonProperty("rider_capacity") @Min(1) @Max(20) Integer riderCapacity
) {
}