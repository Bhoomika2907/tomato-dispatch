package com.tomato.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.UUID;

@Entity
@Table(name = "riders")
@Getter
@NoArgsConstructor
public class Rider {

    @Id
    @Column(name = "user_id")
    private UUID userId;

    private int capacity;

    @Column(name = "active_load")
    private int activeLoad;

    public Rider(UUID userId, int capacity) {
        this.userId = userId;
        this.capacity = capacity;
    }
}