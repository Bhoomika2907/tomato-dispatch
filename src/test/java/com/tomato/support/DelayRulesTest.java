package com.tomato.support;

import com.tomato.entity.Order;
import com.tomato.entity.OrderStatus;
import com.tomato.entity.PaymentStatus;
import com.tomato.support.Delay.Reason;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DelayRulesTest {

    private static final Instant NOW = Instant.parse("2026-12-26T12:00:00Z");

    private static Instant ago(Duration limit, int extraMinutes) {
        return NOW.minus(limit).minus(Duration.ofMinutes(extraMinutes));
    }

    private static Order order(OrderStatus status) {
        Order order = new Order();
        order.setStatus(status);
        order.setPaymentStatus(PaymentStatus.PAID);
        order.setPlacedAt(NOW);
        return order;
    }

    private static Reason reason(Order order, boolean riderOnline) {
        return DelayRules.find(order, 0, riderOnline, NOW).orElseThrow().reason();
    }

    @Test
    void anOrderInsideItsLimitIsNotLate() {
        Order order = order(OrderStatus.ACCEPTED);
        order.setAcceptedAt(ago(DelayRules.COOK, 0));
        assertTrue(DelayRules.find(order, 0, true, NOW).isEmpty());
        order.setAcceptedAt(ago(DelayRules.COOK, 7));
        assertEquals(7, DelayRules.find(order, 0, true, NOW).orElseThrow().lateByMinutes());
    }

    @Test
    void aPlacedOrderBlamesThePaymentOrTheRestaurant() {
        Order order = order(OrderStatus.PLACED);
        order.setPlacedAt(ago(DelayRules.ACCEPT, 1));
        assertEquals(Reason.RESTAURANT_NOT_ACCEPTED, reason(order, true));
        order.setPaymentStatus(PaymentStatus.PENDING);
        assertEquals(Reason.WAITING_FOR_PAYMENT, reason(order, true));
    }

    @Test
    void aReadyOrderBlamesTheSearchOrTheRider() {
        Order order = order(OrderStatus.READY);
        order.setReadyAt(ago(DelayRules.FIND_RIDER, 1));
        assertEquals(Reason.NO_RIDER_ACCEPTED, reason(order, true));
        order.setRiderId(UUID.randomUUID());
        order.setAssignedAt(ago(DelayRules.REACH_RESTAURANT, 1));
        assertEquals(Reason.RIDER_LATE_TO_RESTAURANT, reason(order, true));
        assertEquals(Reason.RIDER_OFFLINE, reason(order, false));
    }

    @Test
    void deliveryTimeDependsOnTheDistance() {
        Order order = order(OrderStatus.PICKED_UP);
        order.setPickedUpAt(NOW.minus(Duration.ofMinutes(10)));
        assertEquals(Reason.DELIVERY_SLOW, reason(order, true)); // same place: only 5 minutes allowed
        order.setDeliveryLat(0.02);                              // 2.2 km: about 12 minutes allowed
        assertTrue(DelayRules.find(order, 0, true, NOW).isEmpty());
    }

    @Test
    void finishedOrdersAreNeverLate() {
        assertTrue(DelayRules.find(order(OrderStatus.DELIVERED), 0, true, NOW).isEmpty());
        assertTrue(DelayRules.find(order(OrderStatus.CANCELLED), 0, true, NOW).isEmpty());
    }
}
