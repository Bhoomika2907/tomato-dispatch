package com.tomato.support;

import com.tomato.dto.GeoPoint;
import com.tomato.entity.Order;
import com.tomato.entity.PaymentStatus;
import com.tomato.realtime.EtaCalculator;
import com.tomato.support.Delay.Reason;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

// Each stage of an order has a time limit. Past the limit, the stage itself is the reason.
// Plain rules on database times, with no AI, so the reason is always true and easy to test.
public final class DelayRules {

    static final Duration PAYMENT = Duration.ofMinutes(5);
    static final Duration ACCEPT = Duration.ofMinutes(5);
    static final Duration COOK = Duration.ofMinutes(20);
    static final Duration FIND_RIDER = Duration.ofMinutes(2);
    static final Duration REACH_RESTAURANT = Duration.ofMinutes(15);
    static final Duration DELIVERY_EXTRA = Duration.ofMinutes(5);

    private DelayRules() {
    }

    public static Optional<Delay> find(Order order, long ridersAsked, boolean riderOnline, Instant now) {
        return switch (order.getStatus()) {
            case PLACED -> order.getPaymentStatus() == PaymentStatus.PAID
                    ? late(order.getPlacedAt(), ACCEPT, now, Reason.RESTAURANT_NOT_ACCEPTED,
                    "the restaurant has not accepted the order yet")
                    : late(order.getPlacedAt(), PAYMENT, now, Reason.WAITING_FOR_PAYMENT,
                    "the payment has not arrived yet");
            case ACCEPTED -> late(order.getAcceptedAt(), COOK, now, Reason.FOOD_NOT_READY,
                    "the restaurant is still preparing the food");
            case READY -> order.getRiderId() == null
                    ? late(order.getReadyAt(), FIND_RIDER, now, Reason.NO_RIDER_ACCEPTED, ridersAsked == 0
                    ? "the food is ready, but no rider is free nearby"
                    : "the food is ready, but no rider has accepted yet (offers sent: " + ridersAsked + ")")
                    : riderLate(order.getAssignedAt(), REACH_RESTAURANT, now, riderOnline,
                    Reason.RIDER_LATE_TO_RESTAURANT, "the rider has not picked up the food yet");
            case PICKED_UP -> riderLate(order.getPickedUpAt(), deliveryLimit(order), now, riderOnline,
                    Reason.DELIVERY_SLOW, "the rider is taking longer than expected on the way");
            case DELIVERED, CANCELLED -> Optional.empty();
        };
    }

    private static Duration deliveryLimit(Order order) {
        GeoPoint pickup = new GeoPoint(order.getPickupLat(), order.getPickupLng());
        GeoPoint delivery = new GeoPoint(order.getDeliveryLat(), order.getDeliveryLng());
        return Duration.ofSeconds(EtaCalculator.secondsToCustomer(pickup, pickup, delivery, true))
                .plus(DELIVERY_EXTRA);
    }

    private static Optional<Delay> riderLate(Instant since, Duration limit, Instant now, boolean riderOnline,
                                             Reason reason, String message) {
        return riderOnline
                ? late(since, limit, now, reason, message)
                : late(since, limit, now, Reason.RIDER_OFFLINE, "we have lost contact with the rider's phone");
    }

    private static Optional<Delay> late(Instant since, Duration limit, Instant now, Reason reason, String message) {
        Duration over = Duration.between(since, now).minus(limit);
        return over.isPositive()
                ? Optional.of(new Delay(reason, message, Math.max(1, over.toMinutes())))
                : Optional.empty();
    }
}
