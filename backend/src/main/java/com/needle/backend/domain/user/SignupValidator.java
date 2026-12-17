
package com.needle.backend.domain.user;

import com.needle.backend.domain.department.Department;
import com.needle.backend.domain.department.DepartmentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class SignupValidator {

    private static final String UNASSIGNED_DEPARTMENT = "미배정";

    private final UserRepository userRepository;
    private final DepartmentRepository departmentRepository;

    public Department validate(String email, Long departmentId) {
        if (userRepository.existsByEmail(email)) {
            throw new DuplicateEmailException();
        }

        // 부서를 모르면 기존 미배정 부서에 승인 대기로 등록한다.
        if (departmentId == null) {
            return departmentRepository.findByName(UNASSIGNED_DEPARTMENT)
                    .orElseThrow(InvalidDepartmentException::new);
        }

        Department department = departmentRepository.findById(departmentId)
                .orElseThrow(InvalidDepartmentException::new);

        if (!isSignupAllowed(department)) {
            throw new InvalidDepartmentException();
        }

        return department;
    }

    public boolean isSignupAllowed(Department department) {
        return !UNASSIGNED_DEPARTMENT.equals(department.getName());
    }
}
