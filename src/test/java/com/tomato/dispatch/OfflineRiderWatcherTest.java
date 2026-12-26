package com.tomato.dispatch;

import com.tomato.dto.RiderLocation;
import com.tomato.entity.Order;
import com.tomato.repository.OrderRepository;
import com.tomato.service.RiderLocationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OfflineRiderWatcherTest {

    private static final Instant START = Instant.parse("2026-01-01T10:00:00Z");

    private final OrderRepository orders = mock(OrderRepository.class);
    private final RiderLocationService locations = mock(RiderLocationService.class);
    private final OfferService offers = mock(OfferService.class);
    private final OfflineRiderWatcher watcher = new OfflineRiderWatcher(orders, locations, offers);
    private final UUID rider = UUID.randomUUID();
    private final Order order = new Order();

    @BeforeEach
    void oneOrderWaitsForItsRider() {
        order.setRiderId(rider);
        order.setAssignedAt(START.minusSeconds(60)); // Already silent for the first minute.
        when(orders.findWaitingForPickup()).thenReturn(List.of(order));
        when(locations.isAnyoneOnline()).thenReturn(true);
        when(locations.find(rider)).thenReturn(Optional.empty());
    }

    @Test
    void takesTheOrderBackOnlyAfterTheExtraMinute() {
        watcher.check(START);
        watcher.check(START.plusSeconds(59));
        verify(offers, never()).takeBack(any(), any());

        watcher.check(START.plusSeconds(60));
        verify(offers).takeBack(any(), any());
    }

    @Test
    void aRiderWhoJustAcceptedGetsTwoFullMinutes() {
        order.setAssignedAt(START);
        watcher.check(START);
        watcher.check(START.plusSeconds(119));
        verify(offers, never()).takeBack(any(), any());

        watcher.check(START.plusSeconds(120));
        verify(offers).takeBack(any(), any());
    }

    @Test
    void aRiderWhoComesBackKeepsTheOrder() {
        watcher.check(START);
        when(locations.find(rider)).thenReturn(Optional.of(new RiderLocation(rider, 1, 1, START)));
        watcher.check(START.plusSeconds(50));
        when(locations.find(rider)).thenReturn(Optional.empty());
        watcher.check(START.plusSeconds(70));
        verify(offers, never()).takeBack(any(), any());
    }

    @Test
    void ifRedisIsDownNobodyLosesAnOrder() {
        watcher.watch();
        when(locations.isAnyoneOnline()).thenThrow(new IllegalStateException("Redis is down"));
        watcher.watch();
        verify(offers, never()).takeBack(any(), any());
    }
}
