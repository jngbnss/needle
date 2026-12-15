package com.needle.backend.domain.user.dto;


import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Pattern;
import org.hibernate.validator.constraints.CodePointLength;

import java.util.Locale;


public record SignupRequest(

        @NotBlank(message = "이름을 입력해주세요.")
        @CodePointLength(max = 100, message = "이름은 100자 이하여야 합니다.")
        @Pattern(regexp = "[^\\x00\\p{Cs}]*", message = "이름에 사용할 수 없는 문자가 있습니다.")
        String name,

        @NotBlank(message = "이메일을 입력해주세요.")
        @Email(message = "이메일 형식이 올바르지 않습니다.")
        @CodePointLength(max = 254, message = "이메일은 254자 이하여야 합니다.")
        @Pattern(regexp = "[^\\x00\\p{Cs}]*", message = "이메일에 사용할 수 없는 문자가 있습니다.")
        String email,

        @NotBlank(message = "비밀번호를 입력해주세요.")
        @CodePointLength(min = 8, max = 64, message = "비밀번호는 8~64자여야 합니다.")
        @Pattern(regexp = "[^\\x00\\p{Cs}]*", message = "비밀번호에 사용할 수 없는 문자가 있습니다.")
        String password,

        @NotNull(message = "부서를 선택해주세요.")
        @Positive(message = "부서 ID는 양수여야 합니다.")
        Long departmentId

) {
    // Normalize before Bean Validation, not after validation in the service.
    public SignupRequest {
        name = name == null ? null : name.strip();
        email = email == null ? null : email.strip().toLowerCase(Locale.ROOT);
    }

    @Override
    public String toString() {
        return "SignupRequest[redacted]";
    }
}
