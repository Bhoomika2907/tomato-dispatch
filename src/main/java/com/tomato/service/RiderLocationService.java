package com.tomato.service;

import com.tomato.dto.GeoPoint;
import com.tomato.dto.NearbyRider;
import com.tomato.dto.RiderLocation;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
@SuppressWarnings("rawtypes")
public class RiderLocationService {

    private static final String OFFLINE_AFTER_SECONDS = "60";
    private static final List<String> KEYS = List.of("riders:positions", "riders:last_seen");

    private static final RedisScript<Long> RECORD = script("record-location", Long.class);
    private static final RedisScript<List> GET = script("get-location", List.class);
    private static final RedisScript<List> NEAREST = script("nearest-riders", List.class);
    private static final RedisScript<Long> REMOVE_OFFLINE = script("remove-offline", Long.class);

    private final StringRedisTemplate redis;

    public RiderLocation record(UUID riderId, GeoPoint point) {
        Long seen = redis.execute(RECORD, KEYS,
                riderId.toString(), point.lng().toString(), point.lat().toString());
        return new RiderLocation(riderId, point.lat(), point.lng(), Instant.ofEpochSecond(seen));
    }

    // Empty means the rider is offline.
    public Optional<RiderLocation> find(UUID riderId) {
        List<?> row = redis.execute(GET, KEYS, riderId.toString(), OFFLINE_AFTER_SECONDS);
        if (row == null || row.isEmpty()) {
            return Optional.empty();
        }
        double lng = Double.parseDouble(row.get(0).toString());
        double lat = Double.parseDouble(row.get(1).toString());
        long seen = (long) Double.parseDouble(row.get(2).toString());
        return Optional.of(new RiderLocation(riderId, lat, lng, Instant.ofEpochSecond(seen)));
    }

    public List<NearbyRider> findNearest(double lat, double lng, double radiusKm, int limit) {
        List<?> rows = redis.execute(NEAREST, KEYS,
                String.valueOf(lng), String.valueOf(lat), String.valueOf(radiusKm),
                String.valueOf(limit), OFFLINE_AFTER_SECONDS);
        List<NearbyRider> riders = new ArrayList<>();
        for (int i = 0; rows != null && i + 1 < rows.size(); i += 2) {
            riders.add(new NearbyRider(
                    UUID.fromString(rows.get(i).toString()),
                    Double.parseDouble(rows.get(i + 1).toString())));
        }
        return riders;
    }

    public boolean isAnyoneOnline() {
        Long count = redis.opsForZSet().zCard(KEYS.get(1));
        return count != null && count > 0;
    }

    @Scheduled(fixedDelay = 10_000)
    public void removeOfflineRiders() {
        Long removed = redis.execute(REMOVE_OFFLINE, KEYS, OFFLINE_AFTER_SECONDS);
        if (removed != null && removed > 0) {
            log.info("{} riders went offline", removed);
        }
    }

    private static <T> RedisScript<T> script(String name, Class<T> resultType) {
        return RedisScript.of(new ClassPathResource("redis/" + name + ".lua"), resultType);
    }
}
