package com.needle.backend.domain.document.dto;

import com.needle.backend.domain.document.DocumentVisibility;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record DocumentAccessRequest(@NotNull DocumentVisibility visibility,
                                    @Positive Long departmentId, @Positive int expectedVersion) {
}
