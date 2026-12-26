package com.tomato.repository;

import com.tomato.entity.PaymentEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.UUID;

public interface PaymentEventRepository extends JpaRepository<PaymentEvent, String> {

    // Returns 1 if this event is new, 0 if we have already seen it.
    @Modifying
    @Query(value = """
            INSERT INTO payment_events (event_id, order_id, amount, received_at)
            VALUES (:eventId, :orderId, :amount, now())
            ON CONFLICT (event_id) DO NOTHING
            """, nativeQuery = true)
    int insertIfNew(@Param("eventId") String eventId,
                    @Param("orderId") UUID orderId,
                    @Param("amount") BigDecimal amount);
}