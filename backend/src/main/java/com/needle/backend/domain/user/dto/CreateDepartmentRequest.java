package com.needle.backend.domain.user.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.hibernate.validator.constraints.CodePointLength;

public record CreateDepartmentRequest(
        @NotBlank(message = "부서 이름을 입력해주세요.")
        @CodePointLength(max = 100, message = "부서 이름은 100자 이하여야 합니다.")
        @Pattern(regexp = "[^\\x00\\p{Cs}]*", message = "부서 이름에 사용할 수 없는 문자가 있습니다.")
        String name) {
    public CreateDepartmentRequest {
        name = name == null ? null : name.strip();
    }
}
