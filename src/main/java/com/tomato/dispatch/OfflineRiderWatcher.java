package com.tomato.dispatch;

import com.tomato.entity.Order;
import com.tomato.repository.OrderRepository;
import com.tomato.service.RiderLocationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

// If a rider accepts an order and then disappears before pickup, someone else must get it.
@Slf4j
@Component
@RequiredArgsConstructor
public class OfflineRiderWatcher {

    // A rider counts as offline after 60 silent seconds. We wait 60 more, so 2 minutes in total.
    private static final Duration EXTRA_WAIT = Duration.ofSeconds(60);
    private static final Duration MIN_ASSIGNED = Duration.ofMinutes(2);

    private final OrderRepository orderRepository;
    private final RiderLocationService locationService;
    private final OfferService offerService;

    // Rider id -> when this server first noticed that the rider is offline.
    // Kept in memory on purpose: if Redis loses its data, riders have a minute to appear again.
    private final Map<UUID, Instant> missingSince = new HashMap<>();

    @Scheduled(fixedDelay = 10_000)
    public void watch() {
        try {
            check(Instant.now());
        } catch (RuntimeException ex) {
            missingSince.clear(); // We could not look, so start counting again.
            log.warn("Could not check for offline riders: {}", ex.getMessage());
        }
    }

    void check(Instant now) {
        if (!locationService.isAnyoneOnline()) {
            missingSince.clear();
            return; // Nobody could take over the order.
        }
        List<Order> waiting = orderRepository.findWaitingForPickup();
        Set<UUID> missing = new HashSet<>();
        waiting.stream().map(Order::getRiderId).distinct()
                .filter(rider -> locationService.find(rider).isEmpty())
                .forEach(missing::add);
        missingSince.keySet().retainAll(missing);
        missing.forEach(rider -> missingSince.putIfAbsent(rider, now));

        for (Order order : waiting) {
            Instant since = missingSince.get(order.getRiderId());
            if (since != null && !now.isBefore(since.plus(EXTRA_WAIT))
                    && !now.isBefore(order.getAssignedAt().plus(MIN_ASSIGNED))
                    && offerService.takeBack(order.getId(), order.getRiderId())) {
                log.info("Rider {} went offline, order {} goes to someone else", order.getRiderId(), order.getId());
            }
        }
    }
}
