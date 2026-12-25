package com.tomato.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

public record AuthResponse(
        String token,
        @JsonProperty("expires_in_seconds") long expiresInSeconds,
        UserResponse user
) {
}