package com.needle.backend.domain.user.dto;
import com.needle.backend.domain.user.Role;
import jakarta.validation.constraints.NotNull;
public record ChangeRoleRequest(@NotNull Role role) {}
