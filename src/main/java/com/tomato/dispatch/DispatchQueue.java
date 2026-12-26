package com.tomato.dispatch;

import lombok.RequiredArgsConstructor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

// A Redis sorted set. Each entry is an order id, and its score is the time to work on it.
@Component
@RequiredArgsConstructor
@SuppressWarnings("rawtypes")
public class DispatchQueue {

    private static final String KEY = "dispatch:queue";
    private static final Duration HIDE_CLAIMED_JOB = Duration.ofSeconds(15);

    private static final RedisScript<List> CLAIM =
            RedisScript.of(new ClassPathResource("redis/claim-jobs.lua"), List.class);
    private static final RedisScript<Long> SCHEDULE =
            RedisScript.of(new ClassPathResource("redis/schedule-job.lua"), Long.class);

    private final StringRedisTemplate redis;

    // Does nothing if the order is already queued.
    public void add(UUID orderId) {
        redis.execute(SCHEDULE, List.of(KEY), orderId.toString(), "0", "NX");
    }

    public void runAgainAfter(UUID orderId, Duration delay) {
        redis.execute(SCHEDULE, List.of(KEY), orderId.toString(), String.valueOf(delay.toMillis()), "XX");
    }

    public void remove(UUID orderId) {
        redis.opsForZSet().remove(KEY, orderId.toString());
    }

    public List<UUID> claim(int max) {
        List<?> jobs = redis.execute(CLAIM, List.of(KEY),
                String.valueOf(max), String.valueOf(HIDE_CLAIMED_JOB.toMillis()));
        List<UUID> orderIds = new ArrayList<>();
        if (jobs != null) {
            jobs.forEach(job -> orderIds.add(UUID.fromString(job.toString())));
        }
        return orderIds;
    }
}
