package com.tomato.service;

import com.tomato.dto.GeoPoint;
import com.tomato.entity.Restaurant;
import com.tomato.entity.Rider;
import com.tomato.entity.Role;
import com.tomato.entity.User;
import com.tomato.repository.RestaurantRepository;
import com.tomato.repository.RiderRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class ProfileService {

    private static final int DEFAULT_CAPACITY = 2;

    private final RestaurantRepository restaurantRepository;
    private final RiderRepository riderRepository;

    public void createIfMissing(User user, GeoPoint location) {
        if (user.getRole() == Role.RESTAURANT && !restaurantRepository.existsById(user.getId())) {
            restaurantRepository.save(
                    new Restaurant(user.getId(), user.getName(), location.lat(), location.lng()));
        }
        if (user.getRole() == Role.RIDER && !riderRepository.existsById(user.getId())) {
            riderRepository.save(new Rider(user.getId(), DEFAULT_CAPACITY));
        }
    }
}