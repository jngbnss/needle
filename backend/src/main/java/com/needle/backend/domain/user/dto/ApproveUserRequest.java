package com.needle.backend.domain.user.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record ApproveUserRequest(
        @NotNull(message = "승인할 회원의 부서를 선택해주세요.")
        @Positive(message = "부서 ID는 양수여야 합니다.") Long departmentId) {
}
