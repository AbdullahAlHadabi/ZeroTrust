package com.sentinel.auth.dto;

import com.sentinel.auth.model.Role;

public record AuthResponse(
        String token,
        String username,
        Role role,
        String message) {
}
