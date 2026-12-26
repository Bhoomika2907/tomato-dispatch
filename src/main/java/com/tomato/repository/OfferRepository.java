package com.tomato.repository;

import com.tomato.entity.Offer;
import com.tomato.entity.OfferStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

// Every time check uses the database clock, so all servers agree on when an offer ends.
public interface OfferRepository extends JpaRepository<Offer, UUID> {

    Optional<Offer> findByOrderIdAndStatus(UUID orderId, OfferStatus status);

    long countByOrderId(UUID orderId);

    @Query("select o.orderId from Offer o where o.id = :id and o.riderId = :riderId")
    Optional<UUID> findOrderId(@Param("id") UUID id, @Param("riderId") UUID riderId);

    @Query("select o.riderId from Offer o where o.orderId = :orderId")
    Set<UUID> findRidersAlreadyAsked(@Param("orderId") UUID orderId);

    @Query(value = """
            SELECT * FROM offers
            WHERE rider_id = :riderId AND status = 'PENDING' AND expires_at > clock_timestamp()
            ORDER BY created_at
            """, nativeQuery = true)
    List<Offer> findOpenForRider(@Param("riderId") UUID riderId);

    @Query(value = "SELECT expires_at <= clock_timestamp() FROM offers WHERE id = :id", nativeQuery = true)
    boolean isTimeUp(@Param("id") UUID id);

    @Modifying
    @Query(value = """
            INSERT INTO offers (id, order_id, rider_id, status, created_at, expires_at)
            VALUES (:id, :orderId, :riderId, 'PENDING', clock_timestamp(),
                    clock_timestamp() + :seconds * INTERVAL '1 second')
            """, nativeQuery = true)
    void insertPending(@Param("id") UUID id,
                       @Param("orderId") UUID orderId,
                       @Param("riderId") UUID riderId,
                       @Param("seconds") int seconds);
}
