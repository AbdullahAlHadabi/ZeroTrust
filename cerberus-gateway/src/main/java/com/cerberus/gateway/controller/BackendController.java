package com.cerberus.gateway.controller;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class BackendController {

    @GetMapping("/users/me")
    public Map<String, Object> usersMe(Authentication auth) {
        return Map.of(
                "endpoint", "/api/users/me",
                "authenticatedAs", auth.getName(),
                "message", "User profile for " + auth.getName(),
                "role", "client",
                "timestamp", Instant.now().toString()
        );
    }

    @GetMapping("/payments/balance")
    public Map<String, Object> paymentsBalance(Authentication auth) {
        return Map.of(
                "endpoint", "/api/payments/balance",
                "authenticatedAs", auth.getName(),
                "balance", 42_000.00,
                "currency", "USD",
                "timestamp", Instant.now().toString()
        );
    }
}
