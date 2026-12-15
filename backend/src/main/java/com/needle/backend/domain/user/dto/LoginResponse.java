package com.needle.backend.domain.user.dto;

import com.needle.backend.domain.user.Role;

public record LoginResponse(
        Long id,
        String name,
        String email,
        Role role
) {
}
