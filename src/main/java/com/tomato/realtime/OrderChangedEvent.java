package com.tomato.realtime;

import java.util.UUID;

public record OrderChangedEvent(UUID orderId) {
}
