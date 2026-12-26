package com.tomato.realtime;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.UUID;

// Redis Pub/Sub tells every server that something changed, because the customer
// may be connected to a different server than the rider.
// Messages look like "ORDER:<id>" or "RIDER:<id>". record-location.lua sends the RIDER ones.
@Slf4j
@Component
@RequiredArgsConstructor
public class TrackingMessages {

    private static final String CHANNEL = "tracking";

    private final StringRedisTemplate redis;

    // Runs only after the database commit, so a reader always sees the new status.
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onOrderChanged(OrderChangedEvent event) {
        try {
            redis.convertAndSend(CHANNEL, "ORDER:" + event.orderId());
        } catch (RuntimeException ex) {
            log.warn("Could not announce order {}: {}", event.orderId(), ex.getMessage());
        }
    }

    @Configuration
    static class Listener {

        @Bean
        RedisMessageListenerContainer trackingListener(RedisConnectionFactory connections, TrackingService tracking) {
            RedisMessageListenerContainer container = new RedisMessageListenerContainer();
            container.setConnectionFactory(connections);
            container.addMessageListener((message, pattern) -> {
                String[] parts = message.toString().split(":");
                UUID id = UUID.fromString(parts[1]);
                if (parts[0].equals("ORDER")) {
                    tracking.orderChanged(id);
                } else {
                    tracking.riderMoved(id);
                }
            }, new ChannelTopic(CHANNEL));
            return container;
        }
    }
}
