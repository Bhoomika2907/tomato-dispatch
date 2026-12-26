package com.tomato.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.tomato.entity.Order;
import com.tomato.entity.OrderStatus;
import com.tomato.entity.PaymentStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record OrderResponse(
        UUID id,
        OrderStatus status,
        BigDecimal total,
        @JsonProperty("payment_status") PaymentStatus paymentStatus,
        @JsonProperty("customer_id") UUID customerId,
        @JsonProperty("restaurant_id") UUID restaurantId,
        @JsonProperty("rider_id") UUID riderId,
        List<Item> items,
        GeoPoint pickup,
        GeoPoint delivery,
        @JsonProperty("created_at") Instant createdAt
) {

    public record Item(String name, int quantity, BigDecimal price) {
    }

    public static OrderResponse from(Order order) {
        List<Item> items = order.getItems().stream()
                .map(i -> new Item(i.getName(), i.getQuantity(), i.getUnitPrice()))
                .toList();
        return new OrderResponse(
                order.getId(), order.getStatus(), order.getTotal(), order.getPaymentStatus(),
                order.getCustomerId(), order.getRestaurantId(), order.getRiderId(), items,
                new GeoPoint(order.getPickupLat(), order.getPickupLng()),
                new GeoPoint(order.getDeliveryLat(), order.getDeliveryLng()),
                order.getPlacedAt());
    }
}