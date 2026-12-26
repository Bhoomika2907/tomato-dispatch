package com.tomato.service;

import com.tomato.dto.EvalActorsRequest;
import com.tomato.dto.EvalActorsResponse;
import com.tomato.dto.GeoPoint;
import com.tomato.entity.Restaurant;
import com.tomato.entity.Rider;
import com.tomato.entity.Role;
import com.tomato.entity.User;
import com.tomato.security.JwtService;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

@Service
@RequiredArgsConstructor
public class EvalService {

    private static final double SPREAD_DEGREES = 0.015;

    private final EntityManager entityManager;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final RiderLocationService locationService;

    @Transactional
    public EvalActorsResponse createActors(EvalActorsRequest request) {
        // BCrypt is slow on purpose, so we hash one random password once and reuse it.
        String passwordHash = passwordEncoder.encode(UUID.randomUUID().toString());
        int capacity = request.riderCapacity() == null ? 2 : request.riderCapacity();

        List<EvalActorsResponse.RiderActor> riders = new ArrayList<>();
        for (int i = 0; i < request.riders(); i++) {
            User user = createUser(Role.RIDER, passwordHash);
            entityManager.persist(new Rider(user.getId(), capacity));
            locationService.record(user.getId(), randomPointNear(request.near()));
            riders.add(new EvalActorsResponse.RiderActor(user.getId(), tokenFor(user), capacity));
        }

        List<EvalActorsResponse.Actor> restaurants = new ArrayList<>();
        for (int i = 0; i < request.restaurants(); i++) {
            User user = createUser(Role.RESTAURANT, passwordHash);
            GeoPoint place = randomPointNear(request.near());
            entityManager.persist(new Restaurant(user.getId(), user.getName(), place.lat(), place.lng()));
            restaurants.add(new EvalActorsResponse.Actor(user.getId(), tokenFor(user)));
        }

        List<EvalActorsResponse.Actor> customers = new ArrayList<>();
        for (int i = 0; i < request.customers(); i++) {
            User user = createUser(Role.CUSTOMER, passwordHash);
            customers.add(new EvalActorsResponse.Actor(user.getId(), tokenFor(user)));
        }
        return new EvalActorsResponse(riders, restaurants, customers);
    }

    private User createUser(Role role, String passwordHash) {
        String name = role.name().toLowerCase();
        User user = new User("Eval " + name, name + "-" + UUID.randomUUID() + "@eval.tomato.test", passwordHash, role);
        entityManager.persist(user);
        return user;
    }

    private String tokenFor(User user) {
        return jwtService.createToken(user.getId(), user.getRole());
    }

    private GeoPoint randomPointNear(GeoPoint center) {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        return new GeoPoint(
                center.lat() + random.nextDouble(-SPREAD_DEGREES, SPREAD_DEGREES),
                center.lng() + random.nextDouble(-SPREAD_DEGREES, SPREAD_DEGREES));
    }
}