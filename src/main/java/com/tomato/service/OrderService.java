package com.tomato.service;

import com.tomato.dispatch.OfferService;
import com.tomato.dispatch.OrderReadyEvent;
import com.tomato.dto.CreateOrderRequest;
import com.tomato.dto.GeoPoint;
import com.tomato.dto.OrderResponse;
import com.tomato.entity.*;
import com.tomato.exception.ApiException;
import com.tomato.realtime.OrderChangedEvent;
import com.tomato.repository.OrderEventRepository;
import com.tomato.repository.OrderRepository;
import com.tomato.repository.RestaurantRepository;
import com.tomato.repository.RiderRepository;
import com.tomato.security.AuthUser;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class OrderService {

    public record CreateResult(OrderResponse order, boolean created) {
    }

    private final OrderRepository orderRepository;
    private final OrderEventRepository orderEventRepository;
    private final RestaurantRepository restaurantRepository;
    private final RiderRepository riderRepository;
    private final TransactionTemplate transactionTemplate;
    private final OfferService offerService;
    private final ApplicationEventPublisher events;

    public CreateResult create(AuthUser customer, String idempotencyKey, CreateOrderRequest request) {
        if (idempotencyKey.isBlank() || idempotencyKey.length() > 100) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_IDEMPOTENCY_KEY",
                    "Idempotency-Key must have 1 to 100 characters");
        }
        String requestHash = sha256(request.toString());

        Optional<CreateResult> earlier = findEarlier(customer.id(), idempotencyKey, requestHash);
        if (earlier.isPresent()) {
            return earlier.get();
        }
        try {
            OrderResponse order = transactionTemplate.execute(
                    status -> insert(customer, idempotencyKey, requestHash, request));
            return new CreateResult(order, true);
        } catch (DataIntegrityViolationException ex) {
            // Two identical requests ran together and the other one won. Return its order.
            return findEarlier(customer.id(), idempotencyKey, requestHash).orElseThrow(() -> ex);
        }
    }

    @Transactional(readOnly = true)
    public OrderResponse get(AuthUser user, UUID orderId) {
        Order order = orderRepository.findWithItems(orderId).orElseThrow(this::orderNotFound);
        requireInvolved(user, order);
        return OrderResponse.from(order);
    }

    @Transactional
    public OrderResponse changeStatus(AuthUser actor, UUID orderId, OrderStatus target) {
        Order order = orderRepository.findForUpdate(orderId).orElseThrow(this::orderNotFound);
        requireInvolved(actor, order);

        OrderStatus current = order.getStatus();
        if (!current.canMoveTo(target)) {
            throw new ApiException(HttpStatus.CONFLICT, "ILLEGAL_TRANSITION",
                    "Order cannot move from " + current + " to " + target);
        }
        requireAllowed(actor, current, target);

        if (target == OrderStatus.ACCEPTED && order.getPaymentStatus() != PaymentStatus.PAID) {
            throw new ApiException(HttpStatus.CONFLICT, "PAYMENT_REQUIRED",
                    "Order cannot be accepted before payment succeeds");
        }
        if (target == OrderStatus.CANCELLED && order.getPaymentStatus() == PaymentStatus.PAID) {
            order.setPaymentStatus(PaymentStatus.REFUND_PENDING);
        }
        boolean finished = target == OrderStatus.DELIVERED || target == OrderStatus.CANCELLED;
        if (finished && order.getRiderId() != null) {
            riderRepository.releaseSlot(order.getRiderId());
        }
        if (target == OrderStatus.CANCELLED) {
            offerService.cancelOpenOffer(orderId);
        }

        order.moveTo(target);
        orderEventRepository.save(new OrderEvent(orderId, current, target, actor.id(), actor.role().name()));
        events.publishEvent(new OrderChangedEvent(orderId));
        if (target == OrderStatus.READY) {
            events.publishEvent(new OrderReadyEvent(orderId));
        }
        return OrderResponse.from(order);
    }

    private OrderResponse insert(AuthUser customer, String key, String requestHash, CreateOrderRequest request) {
        Restaurant restaurant = restaurantRepository.findById(request.restaurantId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
                        "RESTAURANT_NOT_FOUND", "Restaurant not found"));
        GeoPoint delivery = request.delivery() != null
                ? request.delivery()
                : new GeoPoint(restaurant.getLat(), restaurant.getLng());

        Order order = new Order();
        order.setCustomerId(customer.id());
        order.setRestaurantId(restaurant.getUserId());
        order.setPickupLat(restaurant.getLat());
        order.setPickupLng(restaurant.getLng());
        order.setDeliveryLat(delivery.lat());
        order.setDeliveryLng(delivery.lng());
        order.setIdempotencyKey(key);
        order.setRequestHash(requestHash);

        BigDecimal total = BigDecimal.ZERO;
        for (CreateOrderRequest.Item item : request.items()) {
            order.addItem(item.name(), item.quantity(), item.price());
            total = total.add(item.price().multiply(BigDecimal.valueOf(item.quantity())));
        }
        order.setTotal(total.setScale(2, RoundingMode.HALF_UP));

        orderRepository.saveAndFlush(order);
        orderEventRepository.save(
                new OrderEvent(order.getId(), null, OrderStatus.PLACED, customer.id(), customer.role().name()));
        return OrderResponse.from(order);
    }

    private Optional<CreateResult> findEarlier(UUID customerId, String key, String requestHash) {
        return orderRepository.findByCustomerIdAndIdempotencyKey(customerId, key).map(order -> {
            if (!order.getRequestHash().equals(requestHash)) {
                throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED",
                        "This Idempotency-Key was already used with a different body");
            }
            return new CreateResult(OrderResponse.from(order), false);
        });
    }

    private void requireInvolved(AuthUser user, Order order) {
        boolean involved = switch (user.role()) {
            case ADMIN -> true;
            case CUSTOMER -> user.id().equals(order.getCustomerId());
            case RESTAURANT -> user.id().equals(order.getRestaurantId());
            case RIDER -> user.id().equals(order.getRiderId());
        };
        if (!involved) {
            throw forbidden();
        }
    }

    private void requireAllowed(AuthUser actor, OrderStatus current, OrderStatus target) {
        boolean allowed = switch (target) {
            case ACCEPTED, READY -> actor.role() == Role.RESTAURANT;
            case PICKED_UP, DELIVERED -> actor.role() == Role.RIDER;
            case CANCELLED -> switch (actor.role()) {
                case ADMIN, RESTAURANT -> true;
                case CUSTOMER -> current == OrderStatus.PLACED || current == OrderStatus.ACCEPTED;
                case RIDER -> false;
            };
            case PLACED -> false;
        };
        if (!allowed) {
            throw forbidden();
        }
    }

    private ApiException forbidden() {
        return new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "You are not allowed to do this");
    }

    private ApiException orderNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "Order not found");
    }

    private String sha256(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}