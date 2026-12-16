
package com.needle.backend.domain.user;

import com.needle.backend.domain.department.Department;
import com.needle.backend.domain.department.DepartmentRepository;
import com.needle.backend.domain.department.SignupDepartmentResponse;
import com.needle.backend.domain.user.dto.LoginRequest;
import com.needle.backend.domain.user.dto.SignupRequest;
import com.needle.backend.domain.user.dto.SignupResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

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

    // 추가: 회원 번호로 조회하고 현재 승인 상태인지 확인한다.
    public Optional<User> findActiveUserById(Long id) {
        Optional<User> result = userRepository.findById(id);

        if (result.isEmpty()) {
            return Optional.empty();
        }

        User user = result.get();

        if (user.getStatus() != AccountStatus.ACTIVE) {
            return Optional.empty();
        }

        return result;
    }

    public Optional<User> authenticate(LoginRequest request) {
        String email = request.email()
                .strip()
                .toLowerCase(Locale.ROOT);

        Optional<User> result = userRepository.findByEmail(email);

        if (result.isEmpty()) {
            return Optional.empty();
        }

        User user = result.get();

        boolean passwordMatches = passwordEncoder.matches(
                request.password(),
                user.getPasswordHash()
        );

        if (!passwordMatches) {
            return Optional.empty();
        }

        if (user.getStatus() != AccountStatus.ACTIVE) {
            throw new AccountPendingException();
        }

        return result;
    }
}
