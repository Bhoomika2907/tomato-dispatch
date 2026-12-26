package com.tomato.repository;

import com.tomato.entity.Rider;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.UUID;

public interface RiderRepository extends JpaRepository<Rider, UUID> {

    @Modifying
    @Query("update Rider r set r.activeLoad = r.activeLoad - 1 where r.userId = :riderId and r.activeLoad > 0")
    int releaseSlot(@Param("riderId") UUID riderId);
}