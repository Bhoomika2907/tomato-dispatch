package com.tomato.entity;

import java.util.Set;

public enum OrderStatus {
    PLACED, ACCEPTED, READY, PICKED_UP, DELIVERED, CANCELLED;

    private Set<OrderStatus> nextStatuses() {
        return switch (this) {
            case PLACED -> Set.of(ACCEPTED, CANCELLED);
            case ACCEPTED -> Set.of(READY, CANCELLED);
            case READY -> Set.of(PICKED_UP, CANCELLED);
            case PICKED_UP -> Set.of(DELIVERED);
            case DELIVERED, CANCELLED -> Set.of();
        };
    }

    public boolean canMoveTo(OrderStatus target) {
        return nextStatuses().contains(target);
    }
}