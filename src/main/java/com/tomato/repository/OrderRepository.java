package com.tomato.repository;

import com.tomato.entity.Order;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OrderRepository extends JpaRepository<Order, UUID> {

    @EntityGraph(attributePaths = "items")
    Optional<Order> findByCustomerIdAndIdempotencyKey(UUID customerId, String idempotencyKey);

    @EntityGraph(attributePaths = "items")
    @Query("select o from Order o where o.id = :id")
    Optional<Order> findWithItems(@Param("id") UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from Order o where o.id = :id")
    Optional<Order> findForUpdate(@Param("id") UUID id);

    Optional<Order> findFirstByCustomerIdOrderByPlacedAtDesc(UUID customerId);

    @Query("""
            select o from Order o
            where o.status in (com.tomato.entity.OrderStatus.PLACED, com.tomato.entity.OrderStatus.ACCEPTED,
                               com.tomato.entity.OrderStatus.READY, com.tomato.entity.OrderStatus.PICKED_UP)
              and o.paymentStatus = com.tomato.entity.PaymentStatus.PAID
            order by o.placedAt desc
            """)
    List<Order> findActivePaid(Limit limit);

    @Query("select o.id from Order o where o.status = com.tomato.entity.OrderStatus.READY and o.riderId is null")
    List<UUID> findIdsWaitingForRider();

    @Query("""
            select o from Order o
            where o.status = com.tomato.entity.OrderStatus.READY
              and o.riderId is not null and o.assignedAt is not null
            """)
    List<Order> findWaitingForPickup();
}