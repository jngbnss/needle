package com.needle.backend.domain.user;

public record SignupResponse( Long id,
                              String name,
                              String email,
                              Long departmentId,
                              Role role,
                              AccountStatus status) {
}
