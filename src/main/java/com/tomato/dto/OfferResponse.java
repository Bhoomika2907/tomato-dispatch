package com.tomato.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.tomato.entity.Offer;
import com.tomato.entity.OfferStatus;
import com.tomato.entity.Order;

import java.time.Instant;
import java.util.UUID;

public record OfferResponse(
        @JsonProperty("offer_id") UUID offerId,
        @JsonProperty("order_id") UUID orderId,
        @JsonProperty("rider_id") UUID riderId,
        OfferStatus status,
        GeoPoint pickup,
        GeoPoint delivery,
        @JsonProperty("expires_at") Instant expiresAt
) {

    public static OfferResponse from(Offer offer, Order order) {
        return new OfferResponse(offer.getId(), offer.getOrderId(), offer.getRiderId(), offer.getStatus(),
                new GeoPoint(order.getPickupLat(), order.getPickupLng()),
                new GeoPoint(order.getDeliveryLat(), order.getDeliveryLng()),
                offer.getExpiresAt());
    }
}
