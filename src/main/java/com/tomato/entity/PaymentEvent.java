package com.tomato.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "payment_events")
@Getter
@NoArgsConstructor
public class PaymentEvent {

    @Id
    @Column(name = "event_id")
    private String eventId;

    @Column(name = "order_id")
    private UUID orderId;

    @Column(precision = 12, scale = 2)
    private BigDecimal amount;

    @Column(name = "received_at")
    private Instant receivedAt;
}