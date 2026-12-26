package com.tomato.support;

import com.fasterxml.jackson.annotation.JsonProperty;

public record Delay(Reason reason, String message, @JsonProperty("late_by_minutes") long lateByMinutes) {

    public enum Reason {
        WAITING_FOR_PAYMENT,
        RESTAURANT_NOT_ACCEPTED,
        FOOD_NOT_READY,
        NO_RIDER_ACCEPTED,
        RIDER_LATE_TO_RESTAURANT,
        RIDER_OFFLINE,
        DELIVERY_SLOW
    }
}
