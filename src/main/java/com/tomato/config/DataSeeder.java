package com.tomato.config;

import com.tomato.dto.GeoPoint;
import com.tomato.entity.Role;
import com.tomato.entity.User;
import com.tomato.repository.UserRepository;
import com.tomato.service.ProfileService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

@Component
public class DataSeeder implements CommandLineRunner {

    private static final GeoPoint BENGALURU = new GeoPoint(12.9716, 77.5946);

    private final UserRepository userRepository;
    private final ProfileService profileService;
    private final PasswordEncoder passwordEncoder;
    private final String seedPassword;

    public DataSeeder(UserRepository userRepository,
                      ProfileService profileService,
                      PasswordEncoder passwordEncoder,
                      @Value("${app.seed.password:}") String seedPassword) {
        this.userRepository = userRepository;
        this.profileService = profileService;
        this.passwordEncoder = passwordEncoder;
        this.seedPassword = seedPassword;
    }

    @Override
    public void run(String... args) {
        if (seedPassword.isBlank()) {
            return;
        }
        for (Role role : Role.values()) {
            String name = role.name().toLowerCase();
            String email = name + "@tomato.test";
            User user = userRepository.findByEmail(email)
                    .orElseGet(() -> userRepository.save(
                            new User("Demo " + name, email, passwordEncoder.encode(seedPassword), role)));
            profileService.createIfMissing(user, BENGALURU);
        }
    }
}