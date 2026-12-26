package com.tomato.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public record CreateOrderRequest(
        @JsonProperty("restaurant_id") @JsonAlias("restaurantId")
        @NotNull UUID restaurantId,

        @NotEmpty @Size(max = 50) List<@NotNull @Valid Item> items,

        @JsonAlias({"delivery_location", "deliveryLocation", "dropoff", "drop", "location"})
        @Valid GeoPoint delivery
) {

    public record Item(
            @JsonAlias({"item_name", "title"})
            @NotBlank @Size(max = 200) String name,

            @JsonAlias("qty")
            @NotNull @Min(1) @Max(100) Integer quantity,

            @JsonAlias({"unit_price", "unitPrice"})
            @NotNull @DecimalMin("0") @Digits(integer = 6, fraction = 2) BigDecimal price
    ) {
    }
}