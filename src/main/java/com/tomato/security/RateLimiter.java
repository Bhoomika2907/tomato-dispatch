package com.tomato.security;

import com.tomato.exception.ApiException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.util.List;

// Counts requests per minute in Redis, so the limit is shared by all servers.
@Slf4j
@Component
@RequiredArgsConstructor
@SuppressWarnings("rawtypes")
public class RateLimiter {

    private static final String WINDOW_SECONDS = "60";
    private static final RedisScript<List> COUNT =
            RedisScript.of(new ClassPathResource("redis/count-request.lua"), List.class);

    private final StringRedisTemplate redis;

    public void check(String action, Object who, int perMinute) {
        long count;
        long secondsLeft;
        try {
            List<?> result = redis.execute(COUNT, List.of("rate:" + action + ":" + who), WINDOW_SECONDS);
            count = ((Number) result.get(0)).longValue();
            secondsLeft = ((Number) result.get(1)).longValue();
        } catch (RuntimeException ex) {
            // Better to serve without a limit than to refuse everyone because Redis is down.
            log.warn("Rate limit skipped: {}", ex.getMessage());
            return;
        }
        if (count > perMinute) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED",
                    "Too many requests. Try again in " + Math.max(1, secondsLeft) + " seconds");
        }
    }
}
