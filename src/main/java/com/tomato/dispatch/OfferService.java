package com.tomato.dispatch;

import com.tomato.dto.OfferResponse;
import com.tomato.entity.Offer;
import com.tomato.entity.OfferStatus;
import com.tomato.entity.Order;
import com.tomato.entity.OrderStatus;
import com.tomato.exception.ApiException;
import com.tomato.realtime.OrderChangedEvent;
import com.tomato.repository.OfferRepository;
import com.tomato.repository.OrderRepository;
import com.tomato.repository.RiderRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

// Every change here locks the order first, then touches at most one rider.
// Using the same order everywhere means two transactions can never wait for each other.
@Service
@RequiredArgsConstructor
public class OfferService {

    public static final int OFFER_SECONDS = 30;

    private final OfferRepository offerRepository;
    private final OrderRepository orderRepository;
    private final RiderRepository riderRepository;
    private final ApplicationEventPublisher events;

    public enum Need { NOTHING, WAIT_FOR_ANSWER, RIDER }

    public record Check(Need need, double pickupLat, double pickupLng, Instant readyAt) {
    }

    // What does this order need now? Also closes an offer that ran out of time.
    @Transactional
    public Check check(UUID orderId) {
        Order order = orderRepository.findForUpdate(orderId).orElse(null);
        if (!needsRider(order)) {
            return new Check(Need.NOTHING, 0, 0, null);
        }
        Need need = Need.RIDER;
        Optional<Offer> open = offerRepository.findByOrderIdAndStatus(orderId, OfferStatus.PENDING);
        if (open.isPresent()) {
            if (offerRepository.isTimeUp(open.get().getId())) {
                close(open.get(), OfferStatus.EXPIRED);
            } else {
                need = Need.WAIT_FOR_ANSWER;
            }
        }
        return new Check(need, order.getPickupLat(), order.getPickupLng(), order.getReadyAt());
    }

    // Returns false if the rider is full or the order no longer needs an offer.
    @Transactional
    public boolean offer(UUID orderId, UUID riderId) {
        Order order = orderRepository.findForUpdate(orderId).orElse(null);
        if (!needsRider(order)
                || offerRepository.findByOrderIdAndStatus(orderId, OfferStatus.PENDING).isPresent()
                || riderRepository.reserveSlot(riderId) == 0) {
            return false;
        }
        offerRepository.insertPending(UUID.randomUUID(), orderId, riderId, OFFER_SECONDS);
        return true;
    }

    @Transactional
    public OfferResponse accept(UUID riderId, UUID offerId) {
        // Read only the order id first. The offer itself is read after the lock, so it is up to date.
        UUID orderId = offerRepository.findOrderId(offerId, riderId).orElseThrow(this::offerNotFound);
        Order order = orderRepository.findForUpdate(orderId).orElseThrow(this::offerNotFound);
        Offer offer = offerRepository.findById(offerId).orElseThrow(this::offerNotFound);

        if (offer.getStatus() == OfferStatus.ACCEPTED) {
            return OfferResponse.from(offer, order); // The rider tapped twice.
        }
        if (offer.getStatus() == OfferStatus.CANCELLED) {
            throw new ApiException(HttpStatus.CONFLICT, "OFFER_CANCELLED", "The order was cancelled");
        }
        if (offer.getStatus() == OfferStatus.EXPIRED || offerRepository.isTimeUp(offerId)) {
            throw new ApiException(HttpStatus.CONFLICT, "OFFER_EXPIRED", "This offer has expired");
        }
        // The rider's slot was already reserved when the offer was made.
        offer.setStatus(OfferStatus.ACCEPTED);
        order.setRiderId(riderId);
        order.setAssignedAt(Instant.now());
        events.publishEvent(new OrderChangedEvent(orderId));
        return OfferResponse.from(offer, order);
    }

    // The rider went offline before pickup, so the order needs a new rider.
    // Returns false if the rider picked it up, or it changed, just before we got the lock.
    @Transactional
    public boolean takeBack(UUID orderId, UUID riderId) {
        Order order = orderRepository.findForUpdate(orderId).orElse(null);
        if (order == null || order.getStatus() != OrderStatus.READY || !riderId.equals(order.getRiderId())) {
            return false;
        }
        order.setRiderId(null);
        order.setAssignedAt(null);
        offerRepository.findByOrderIdAndStatus(orderId, OfferStatus.ACCEPTED)
                .ifPresent(offer -> close(offer, OfferStatus.EXPIRED));
        events.publishEvent(new OrderChangedEvent(orderId));
        events.publishEvent(new OrderReadyEvent(orderId)); // Back into the dispatch queue.
        return true;
    }

    // Called while cancelling an order. The caller already holds the order lock.
    @Transactional
    public void cancelOpenOffer(UUID orderId) {
        offerRepository.findByOrderIdAndStatus(orderId, OfferStatus.PENDING)
                .ifPresent(offer -> close(offer, OfferStatus.CANCELLED));
    }

    @Transactional(readOnly = true)
    public List<OfferResponse> findOpen(UUID riderId) {
        List<Offer> offers = offerRepository.findOpenForRider(riderId);
        Map<UUID, Order> orders = orderRepository.findAllById(offers.stream().map(Offer::getOrderId).toList())
                .stream().collect(Collectors.toMap(Order::getId, Function.identity()));
        return offers.stream().map(offer -> OfferResponse.from(offer, orders.get(offer.getOrderId()))).toList();
    }

    private boolean needsRider(Order order) {
        return order != null && order.getStatus() == OrderStatus.READY && order.getRiderId() == null;
    }

    private void close(Offer offer, OfferStatus status) {
        offer.setStatus(status);
        riderRepository.releaseSlot(offer.getRiderId());
    }

    private ApiException offerNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "OFFER_NOT_FOUND", "Offer not found");
    }
}
