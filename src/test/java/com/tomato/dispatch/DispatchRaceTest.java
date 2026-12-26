package com.tomato.dispatch;

import com.tomato.dto.CreateOrderRequest;
import com.tomato.dto.EvalActorsRequest;
import com.tomato.dto.EvalActorsResponse;
import com.tomato.dto.GeoPoint;
import com.tomato.entity.Offer;
import com.tomato.entity.OfferStatus;
import com.tomato.entity.Order;
import com.tomato.entity.OrderStatus;
import com.tomato.entity.PaymentStatus;
import com.tomato.entity.Role;
import com.tomato.exception.ApiException;
import com.tomato.repository.OfferRepository;
import com.tomato.repository.OrderRepository;
import com.tomato.repository.RiderRepository;
import com.tomato.security.AuthUser;
import com.tomato.service.EvalService;
import com.tomato.service.OrderService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;

// Runs many threads at the same instant against the real Postgres and Redis.
@SpringBootTest
class DispatchRaceTest {

    // Riders are far from the restaurant, so the background worker leaves these orders alone.
    private static final GeoPoint RIDERS = new GeoPoint(-60.0, 10.0);
    private static final GeoPoint RESTAURANT = new GeoPoint(-70.0, 100.0);

    @Autowired private OfferService offerService;
    @Autowired private OrderService orderService;
    @Autowired private EvalService evalService;
    @Autowired private OrderRepository orderRepository;
    @Autowired private OfferRepository offerRepository;
    @Autowired private RiderRepository riderRepository;
    @Autowired private JdbcTemplate jdbc;

    private final List<UUID> orders = new ArrayList<>();
    private AuthUser restaurant;
    private AuthUser customer;

    @BeforeEach
    void createActors() {
        EvalActorsResponse actors = evalService.createActors(new EvalActorsRequest(0, 1, 1, RESTAURANT, null));
        restaurant = new AuthUser(actors.restaurants().getFirst().id(), Role.RESTAURANT);
        customer = new AuthUser(actors.customers().getFirst().id(), Role.CUSTOMER);
    }

    @AfterEach
    void cancelLeftovers() {
        for (UUID id : orders) {
            if (orderRepository.findById(id).orElseThrow().getStatus() != OrderStatus.CANCELLED) {
                orderService.changeStatus(restaurant, id, OrderStatus.CANCELLED);
            }
        }
    }

    @Test
    void twentyWorkersOfferOneOrderButOnlyOneOfferIsMade() throws Exception {
        UUID order = readyOrder();
        List<UUID> riders = riders(20, 2);

        List<Boolean> offered = atTheSameTime(20, i -> offerService.offer(order, riders.get(i)));

        assertEquals(1, offered.stream().filter(made -> made).count());
        assertEquals(1, riders.stream().mapToInt(this::load).sum());
    }

    @Test
    void twentyOrdersWantOneRiderButOnlyTheFreeSlotsAreFilled() throws Exception {
        UUID rider = riders(1, 2).getFirst();
        List<UUID> ready = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            ready.add(readyOrder());
        }

        List<Boolean> offered = atTheSameTime(20, i -> offerService.offer(ready.get(i), rider));

        assertEquals(2, offered.stream().filter(made -> made).count());
        assertEquals(2, load(rider));
    }

    @Test
    void acceptingTwentyTimesTakesOneSlot() throws Exception {
        UUID rider = riders(1, 5).getFirst();
        UUID order = readyOrder();
        UUID offer = offer(order, rider);

        List<String> results = atTheSameTime(20, i -> accept(rider, offer));

        assertEquals(20, results.stream().filter("ACCEPTED"::equals).count());
        assertEquals(1, load(rider));
        assertEquals(rider, orderRepository.findById(order).orElseThrow().getRiderId());
    }

    @Test
    void acceptAndCancelTogetherNeverLoseASlot() throws Exception {
        for (int round = 0; round < 10; round++) {
            UUID rider = riders(1, 1).getFirst();
            UUID order = readyOrder();
            UUID offer = offer(order, rider);

            atTheSameTime(2, i -> i == 0
                    ? accept(rider, offer)
                    : orderService.changeStatus(restaurant, order, OrderStatus.CANCELLED).status().name());

            assertEquals(OrderStatus.CANCELLED, orderRepository.findById(order).orElseThrow().getStatus());
            assertEquals(0, load(rider));
        }
    }

    @Test
    void aLateAcceptAlwaysFailsAndTheSlotIsFreedOnce() throws Exception {
        UUID rider = riders(1, 3).getFirst();
        offer(readyOrder(), rider); // a second offer, whose slot must stay reserved
        UUID order = readyOrder();
        UUID offer = offer(order, rider);
        jdbc.update("UPDATE offers SET expires_at = clock_timestamp() WHERE id = ?", offer);

        // Half the threads accept late, the other half are workers closing the offer.
        List<String> results = atTheSameTime(20, i -> i % 2 == 0
                ? accept(rider, offer)
                : offerService.check(order).need().name());

        assertEquals(10, results.stream().filter("OFFER_EXPIRED"::equals).count());
        assertEquals(OfferStatus.EXPIRED, offerRepository.findById(offer).orElseThrow().getStatus());
        assertEquals(1, load(rider));
    }

    @Test
    void anOrderTakenBackGoesToANewRiderAndFreesTheSlotOnce() throws Exception {
        List<UUID> two = riders(2, 2);
        UUID gone = two.get(0);
        offer(readyOrder(), gone); // a second offer, whose slot must stay reserved
        UUID order = readyOrder();
        UUID first = offer(order, gone);
        accept(gone, first);

        List<Boolean> taken = atTheSameTime(20, i -> offerService.takeBack(order, gone));

        assertEquals(1, taken.stream().filter(done -> done).count());
        assertEquals(1, load(gone));
        assertEquals("OFFER_EXPIRED", accept(gone, first));
        assertEquals("ACCEPTED", accept(two.get(1), offer(order, two.get(1))));
        assertEquals(two.get(1), orderRepository.findById(order).orElseThrow().getRiderId());
    }

    @Test
    void pickupAndTakeBackTogetherHaveOneWinner() throws Exception {
        for (int round = 0; round < 10; round++) {
            UUID rider = riders(1, 1).getFirst();
            UUID order = readyOrder();
            accept(rider, offer(order, rider));

            List<Boolean> won = atTheSameTime(2, i -> i == 0 ? pickUp(rider, order) : offerService.takeBack(order, rider));

            assertEquals(1, won.stream().filter(done -> done).count());
            assertEquals(won.get(0) ? 1 : 0, load(rider));
            if (won.get(0)) { // A picked up order cannot be cancelled, so finish it.
                orderService.changeStatus(new AuthUser(rider, Role.RIDER), order, OrderStatus.DELIVERED);
                orders.remove(order);
            }
        }
    }

    @Test
    void twentyIdenticalOrdersCreateOne() throws Exception {
        String key = UUID.randomUUID().toString();
        List<UUID> ids = atTheSameTime(20, i -> orderService.create(customer, key, body()).order().id());
        orders.add(ids.getFirst());
        assertEquals(1, ids.stream().distinct().count());
    }

    private interface Job<T> {
        T run(int number) throws Exception;
    }

    // Every thread waits at the gate, then all start together.
    private <T> List<T> atTheSameTime(int threads, Job<T> job) throws Exception {
        CountDownLatch gate = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Future<T>> running = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                int number = i;
                Callable<T> task = () -> {
                    gate.await();
                    return job.run(number);
                };
                running.add(pool.submit(task));
            }
            gate.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> result : running) {
                results.add(result.get());
            }
            return results;
        }
    }

    private String accept(UUID rider, UUID offer) {
        try {
            return offerService.accept(rider, offer).status().name();
        } catch (ApiException ex) {
            return ex.getCode();
        }
    }

    private boolean pickUp(UUID rider, UUID order) {
        try {
            orderService.changeStatus(new AuthUser(rider, Role.RIDER), order, OrderStatus.PICKED_UP);
            return true;
        } catch (ApiException ex) {
            return false;
        }
    }

    private UUID offer(UUID order, UUID rider) {
        assertEquals(true, offerService.offer(order, rider));
        return offerRepository.findByOrderIdAndStatus(order, OfferStatus.PENDING).map(Offer::getId).orElseThrow();
    }

    private int load(UUID rider) {
        return riderRepository.findById(rider).orElseThrow().getActiveLoad();
    }

    private List<UUID> riders(int count, int capacity) {
        return evalService.createActors(new EvalActorsRequest(count, 0, 0, RIDERS, capacity))
                .riders().stream().map(EvalActorsResponse.RiderActor::id).toList();
    }

    private UUID readyOrder() {
        UUID id = orderService.create(customer, UUID.randomUUID().toString(), body()).order().id();
        orders.add(id);
        Order order = orderRepository.findById(id).orElseThrow();
        order.setPaymentStatus(PaymentStatus.PAID);
        orderRepository.save(order);
        orderService.changeStatus(restaurant, id, OrderStatus.ACCEPTED);
        orderService.changeStatus(restaurant, id, OrderStatus.READY);
        return id;
    }

    private CreateOrderRequest body() {
        return new CreateOrderRequest(restaurant.id(),
                List.of(new CreateOrderRequest.Item("Dosa", 1, BigDecimal.TEN)), null);
    }
}
