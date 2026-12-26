package com.tomato.controller;

import com.tomato.dto.DelayReport;
import com.tomato.dto.SupportAnswer;
import com.tomato.dto.SupportRequest;
import com.tomato.security.AuthUser;
import com.tomato.security.RateLimiter;
import com.tomato.support.DelayService;
import com.tomato.support.SupportService;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class SupportController {

    // Each question can cost money when Claude is on.
    private static final int QUESTIONS_PER_MINUTE = 10;

    private final SupportService supportService;
    private final DelayService delayService;
    private final RateLimiter rateLimiter;

    @PostMapping("/support/ask")
    @PreAuthorize("hasRole('CUSTOMER')")
    public SupportAnswer ask(@Parameter(hidden = true) @AuthenticationPrincipal AuthUser user,
                             @Valid @RequestBody SupportRequest request) {
        rateLimiter.check("support", user.id(), QUESTIONS_PER_MINUTE);
        return supportService.ask(user, request);
    }

    @GetMapping("/ops/delays")
    @PreAuthorize("hasRole('ADMIN')")
    public DelayReport delays() {
        return delayService.report();
    }
}
