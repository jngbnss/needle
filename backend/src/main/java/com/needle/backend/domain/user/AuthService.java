
package com.needle.backend.domain.user;

import com.needle.backend.domain.department.Department;
import com.needle.backend.domain.department.DepartmentRepository;
import com.needle.backend.domain.department.SignupDepartmentResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AuthService {

    private final UserRepository userRepository;
    private final DepartmentRepository departmentRepository;
    private final SignupValidator signupValidator;
    private final PasswordEncoder passwordEncoder;

    @Transactional
    public SignupResponse signup(SignupRequest request) {
        String name = request.name().strip();
        String email = request.email()
                .strip()
                .toLowerCase(Locale.ROOT);

        Department department = signupValidator.validate(
                email,
                request.departmentId()
        );

        String passwordHash = passwordEncoder.encode(
                request.password()
        );

        User user = new User(
                name,
                email,
                passwordHash,
                department
        );

        userRepository.save(user);

        return new SignupResponse(
                user.getId(),
                user.getName(),
                user.getEmail(),
                department.getId(),
                user.getRole(),
                user.getStatus()
        );
    }

    public List<SignupDepartmentResponse> findSignupDepartments() {
        List<Department> departments = departmentRepository.findAll();
        List<SignupDepartmentResponse> responses = new ArrayList<>();

        for (Department department : departments) {
            if (!signupValidator.isSignupAllowed(department)) {
                continue;
            }

            responses.add(new SignupDepartmentResponse(
                    department.getId(),
                    department.getName()
            ));
        }

        return responses;
    }
}
