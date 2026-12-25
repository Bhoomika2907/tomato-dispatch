package com.tomato.config;

import com.tomato.entity.Role;
import com.tomato.entity.User;
import com.tomato.repository.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

@Component
public class DataSeeder implements CommandLineRunner {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final String seedPassword;

    public DataSeeder(UserRepository userRepository,
                      PasswordEncoder passwordEncoder,
                      @Value("${app.seed.password:}") String seedPassword) {
        this.userRepository = userRepository;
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
            if (!userRepository.existsByEmail(email)) {
                userRepository.save(new User("Demo " + name, email, passwordEncoder.encode(seedPassword), role));
            }
        }
    }
}