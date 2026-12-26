package com.tomato.repository;

import com.tomato.entity.Rider;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;

public interface RiderRepository extends JpaRepository<Rider, UUID> {

    // Returns 1 if a slot was reserved, 0 if the rider is full. Safe when many workers run it at once.
    @Modifying
    @Query("update Rider r set r.activeLoad = r.activeLoad + 1 where r.userId = :riderId and r.activeLoad < r.capacity")
    int reserveSlot(@Param("riderId") UUID riderId);

    @Query("select r.userId from Rider r where r.userId in :ids and r.activeLoad < r.capacity")
    Set<UUID> findWithRoom(@Param("ids") Collection<UUID> ids);

    @Modifying
    @Query("update Rider r set r.activeLoad = r.activeLoad - 1 where r.userId = :riderId and r.activeLoad > 0")
    int releaseSlot(@Param("riderId") UUID riderId);
}