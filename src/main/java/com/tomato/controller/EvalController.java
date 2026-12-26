package com.tomato.controller;

import com.tomato.dto.EvalActorsRequest;
import com.tomato.dto.EvalActorsResponse;
import com.tomato.service.EvalService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/eval")
@ConditionalOnProperty(name = "app.eval.enabled", havingValue = "true")
@RequiredArgsConstructor
public class EvalController {

    private final EvalService evalService;

    @PostMapping("/actors")
    public EvalActorsResponse createActors(@Valid @RequestBody EvalActorsRequest request) {
        return evalService.createActors(request);
    }
}