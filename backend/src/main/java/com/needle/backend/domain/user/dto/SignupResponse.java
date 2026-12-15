package com.needle.backend.domain.user.dto;

import com.needle.backend.domain.user.AccountStatus;
import com.needle.backend.domain.user.Role;

public record SignupResponse(Long id,
                             String name,
                             String email,
                             Long departmentId,
                             Role role,
                             AccountStatus status) {
}
