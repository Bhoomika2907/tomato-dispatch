package com.tomato.controller;

import com.tomato.dto.AuthResponse;
import com.tomato.dto.LoginRequest;
import com.tomato.dto.RegisterRequest;
import com.tomato.dto.UserResponse;
import com.tomato.security.AuthUser;
import com.tomato.security.RateLimiter;
import com.tomato.service.AuthService;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    // Slows down password guessing on one account.
    private static final int LOGINS_PER_MINUTE = 30;

    private final AuthService authService;
    private final RateLimiter rateLimiter;

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthResponse register(@Valid @RequestBody RegisterRequest request) {
        return authService.register(request);
    }

    @PostMapping("/login")
    public AuthResponse login(@Valid @RequestBody LoginRequest request) {
        rateLimiter.check("login", request.email().trim().toLowerCase(), LOGINS_PER_MINUTE);
        return authService.login(request);
    }

    @GetMapping("/me")
    public UserResponse me(@Parameter(hidden = true) @AuthenticationPrincipal AuthUser user) {
        return authService.me(user.id());
    }
}