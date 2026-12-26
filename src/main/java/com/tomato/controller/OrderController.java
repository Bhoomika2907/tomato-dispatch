package com.tomato.controller;

import com.tomato.dto.CreateOrderRequest;
import com.tomato.dto.OrderResponse;
import com.tomato.dto.StatusRequest;
import com.tomato.realtime.TrackingService;
import com.tomato.security.AuthUser;
import com.tomato.service.OrderService;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.UUID;

@RestController
@RequestMapping("/api/orders")
@RequiredArgsConstructor
public class OrderController {

    private final OrderService orderService;
    private final TrackingService trackingService;

    @PostMapping
    @PreAuthorize("hasRole('CUSTOMER')")
    public ResponseEntity<OrderResponse> create(@Parameter(hidden = true) @AuthenticationPrincipal AuthUser user,
                                                @RequestHeader("Idempotency-Key") String idempotencyKey,
                                                @Valid @RequestBody CreateOrderRequest request) {
        OrderService.CreateResult result = orderService.create(user, idempotencyKey, request);
        HttpStatus status = result.created() ? HttpStatus.CREATED : HttpStatus.OK;
        return ResponseEntity.status(status).body(result.order());
    }

    @GetMapping("/{id}")
    public OrderResponse get(@Parameter(hidden = true) @AuthenticationPrincipal AuthUser user,
                             @PathVariable("id") UUID id) {
        return orderService.get(user, id);
    }

    @GetMapping(value = "/{id}/track", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<SseEmitter> track(@Parameter(hidden = true) @AuthenticationPrincipal AuthUser user,
                                            @PathVariable("id") UUID id) {
        return ResponseEntity.ok()
                .header("X-Accel-Buffering", "no") // Asks proxies to pass each update on at once.
                .body(trackingService.track(user, id));
    }

    @PostMapping("/{id}/status")
    public OrderResponse changeStatus(@Parameter(hidden = true) @AuthenticationPrincipal AuthUser user,
                                      @PathVariable("id") UUID id,
                                      @Valid @RequestBody StatusRequest request) {
        return orderService.changeStatus(user, id, request.status());
    }
}