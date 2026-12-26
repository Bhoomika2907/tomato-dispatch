package com.tomato.dispatch;

import com.tomato.dto.NearbyRider;
import com.tomato.repository.OfferRepository;
import com.tomato.repository.RiderRepository;
import com.tomato.service.RiderLocationService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

// Decides who gets the next offer. Redis suggests riders, Postgres (OfferService) decides.
@Service
@RequiredArgsConstructor
public class DispatchService {

    private static final double[] SEARCH_RADIUS_KM = {3, 5, 8};
    private static final int MAX_CANDIDATES = 200;

    private final OfferService offerService;
    private final OfferRepository offerRepository;
    private final RiderRepository riderRepository;
    private final RiderLocationService locationService;

    // Returns when to look at this order again. Empty means dispatch is finished.
    public Optional<Duration> dispatch(UUID orderId) {
        OfferService.Check check = offerService.check(orderId);
        return switch (check.need()) {
            case NOTHING -> Optional.empty();
            case WAIT_FOR_ANSWER -> Optional.of(Duration.ofSeconds(1));
            case RIDER -> Optional.of(offerToNearest(orderId, check)
                    ? Duration.ofSeconds(OfferService.OFFER_SECONDS)
                    : retryDelay(check.readyAt()));
        };
    }

    private boolean offerToNearest(UUID orderId, OfferService.Check check) {
        Set<UUID> alreadyAsked = offerRepository.findRidersAlreadyAsked(orderId);
        List<UUID> free = List.of();
        for (double radius : SEARCH_RADIUS_KM) {
            free = freeRiders(check, radius);
            for (UUID riderId : free) {
                if (!alreadyAsked.contains(riderId) && offerService.offer(orderId, riderId)) {
                    return true;
                }
            }
        }
        // Nobody new is free, so ask an earlier rider again.
        for (UUID riderId : free) {
            if (alreadyAsked.contains(riderId) && offerService.offer(orderId, riderId)) {
                return true;
            }
        }
        return false;
    }

    // Nearest first. A quick filter only: offer() checks the slot again safely.
    private List<UUID> freeRiders(OfferService.Check check, double radiusKm) {
        List<UUID> nearest = locationService
                .findNearest(check.pickupLat(), check.pickupLng(), radiusKm, MAX_CANDIDATES)
                .stream().map(NearbyRider::riderId).toList();
        if (nearest.isEmpty()) {
            return nearest;
        }
        Set<UUID> withRoom = riderRepository.findWithRoom(nearest);
        return nearest.stream().filter(withRoom::contains).toList();
    }

    // Retry every 2 seconds at first, then more slowly, up to every 30 seconds.
    // After an hour, every 10 minutes, so forgotten orders do not slow down new ones.
    private Duration retryDelay(Instant readyAt) {
        long waited = Duration.between(readyAt, Instant.now()).toSeconds();
        return waited > 3600 ? Duration.ofMinutes(10) : Duration.ofSeconds(Math.clamp(waited / 10, 2, 30));
    }
}
