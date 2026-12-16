
package com.needle.backend.domain.user;

public class InvalidDepartmentException extends RuntimeException {

    public InvalidDepartmentException() {
        super("가입할 수 있는 부서를 선택해주세요.");
    }
}
