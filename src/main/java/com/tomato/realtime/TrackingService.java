package com.tomato.realtime;

import com.tomato.dto.GeoPoint;
import com.tomato.dto.OrderResponse;
import com.tomato.dto.RiderLocation;
import com.tomato.dto.TrackingUpdate;
import com.tomato.entity.OrderStatus;
import com.tomato.security.AuthUser;
import com.tomato.service.OrderService;
import com.tomato.service.RiderLocationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.locks.ReentrantLock;

// Keeps the open SSE connections of this server and sends each one the latest state.
@Slf4j
@Service
@RequiredArgsConstructor
public class TrackingService {

    private static final long NO_TIMEOUT = 0L;

    private final OrderService orderService;
    private final RiderLocationService locationService;

    private final Set<Viewer> viewers = ConcurrentHashMap.newKeySet();
    // One cheap virtual thread per send, so one slow phone cannot delay the others.
    private final ExecutorService senders = Executors.newVirtualThreadPerTaskExecutor();

    // One person watching one order.
    private static class Viewer {
        final AuthUser user;
        final SseEmitter emitter = new SseEmitter(NO_TIMEOUT);
        final ReentrantLock lock = new ReentrantLock(); // one send at a time
        volatile OrderResponse order;

        Viewer(AuthUser user, OrderResponse order) {
            this.user = user;
            this.order = order;
        }
    }

    public SseEmitter track(AuthUser user, UUID orderId) {
        // Throws 403 or 404 here, before the stream opens.
        Viewer viewer = new Viewer(user, orderService.get(user, orderId));
        viewer.emitter.onCompletion(() -> viewers.remove(viewer));
        viewer.emitter.onError(error -> viewers.remove(viewer));
        // Join first and read again after, so a change in between is not missed.
        viewers.add(viewer);
        refresh(viewer, true);
        return viewer.emitter;
    }

    void orderChanged(UUID orderId) {
        viewers.stream().filter(v -> v.order.id().equals(orderId)).forEach(v -> refresh(v, true));
    }

    // A ping reads only Redis, never Postgres.
    void riderMoved(UUID riderId) {
        viewers.stream().filter(v -> riderId.equals(v.order.riderId())).forEach(v -> refresh(v, false));
    }

    // Keeps connections alive, finds closed ones, and repairs any missed Pub/Sub message.
    @Scheduled(fixedDelay = 15_000)
    public void refreshAll() {
        viewers.forEach(v -> refresh(v, true));
    }

    // Lets the app shut down without waiting for open streams. Clients reconnect to the new version.
    @EventListener(ContextClosedEvent.class)
    public void closeAll() {
        viewers.forEach(v -> v.emitter.complete());
    }

    private void refresh(Viewer viewer, boolean reloadOrder) {
        senders.execute(() -> {
            viewer.lock.lock();
            try {
                if (!viewers.contains(viewer)) {
                    return;
                }
                if (reloadOrder) {
                    viewer.order = orderService.get(viewer.user, viewer.order.id());
                }
                viewer.emitter.send(currentState(viewer.order), MediaType.APPLICATION_JSON);
                if (isFinal(viewer.order.status())) {
                    viewers.remove(viewer);
                    viewer.emitter.complete();
                }
            } catch (IOException | IllegalStateException ex) {
                viewers.remove(viewer); // The customer closed the page.
            } catch (RuntimeException ex) {
                log.warn("Could not refresh order {}: {}", viewer.order.id(), ex.getMessage());
            } finally {
                viewer.lock.unlock();
            }
        });
    }

    private TrackingUpdate currentState(OrderResponse order) {
        RiderLocation rider = order.riderId() == null || isFinal(order.status())
                ? null
                : locationService.find(order.riderId()).orElse(null);
        Long eta = rider == null ? null : EtaCalculator.secondsToCustomer(
                new GeoPoint(rider.lat(), rider.lng()), order.pickup(), order.delivery(),
                order.status() == OrderStatus.PICKED_UP);
        Instant arrival = eta == null ? null : Instant.now().plusSeconds(eta);
        return new TrackingUpdate(order.id(), order.status(), order.riderId(), rider, eta, arrival);
    }

    private boolean isFinal(OrderStatus status) {
        return status == OrderStatus.DELIVERED || status == OrderStatus.CANCELLED;
    }
}
