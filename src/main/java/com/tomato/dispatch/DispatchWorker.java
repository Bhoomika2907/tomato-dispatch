package com.tomato.dispatch;

import com.tomato.repository.OrderRepository;
import com.tomato.service.RiderLocationService;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Slf4j
@Component
@RequiredArgsConstructor
public class DispatchWorker {

    private static final int THREADS = 4;
    private static final int BATCH = 20;

    private final DispatchQueue queue;
    private final DispatchService dispatchService;
    private final OrderRepository orderRepository;
    private final RiderLocationService locationService;
    private final ExecutorService threads = Executors.newFixedThreadPool(THREADS);

    // Runs only after the database commit, so the worker always sees the READY order.
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onOrderReady(OrderReadyEvent event) {
        try {
            queue.add(event.orderId());
        } catch (RuntimeException ex) {
            log.warn("Could not queue order {}, addMissingOrders will: {}", event.orderId(), ex.getMessage());
        }
    }

    // With no riders online there is nothing to do, so an idle app never wakes Postgres.
    @Scheduled(fixedDelay = 200)
    public void work() {
        try {
            if (!locationService.isAnyoneOnline()) {
                return;
            }
            List<UUID> jobs = queue.claim(BATCH);
            CompletableFuture.allOf(jobs.stream()
                    .map(orderId -> CompletableFuture.runAsync(() -> process(orderId), threads))
                    .toArray(CompletableFuture[]::new)).join();
        } catch (RuntimeException ex) {
            log.warn("Dispatch could not run: {}", ex.getMessage());
        }
    }

    // Postgres is the source of truth. If Redis lost the queue, this rebuilds it.
    @Scheduled(fixedDelay = 30_000)
    public void addMissingOrders() {
        if (locationService.isAnyoneOnline()) {
            orderRepository.findIdsWaitingForRider().forEach(queue::add);
        }
    }

    private void process(UUID orderId) {
        try {
            Optional<Duration> again = dispatchService.dispatch(orderId);
            if (again.isPresent()) {
                queue.runAgainAfter(orderId, again.get());
            } else {
                queue.remove(orderId);
            }
        } catch (RuntimeException ex) {
            // The job is only hidden, so it comes back by itself.
            log.error("Dispatch failed for order {}", orderId, ex);
        }
    }

    @PreDestroy
    void stop() {
        threads.shutdown();
    }
}
