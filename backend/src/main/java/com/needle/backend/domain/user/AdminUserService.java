package com.needle.backend.domain.user;

import com.needle.backend.domain.user.dto.PendingUserResponse;
import com.needle.backend.domain.department.Department;
import com.needle.backend.domain.department.DepartmentRepository;
import com.needle.backend.domain.department.SignupDepartmentResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AdminUserService {
    private final UserRepository userRepository;
    private final DepartmentRepository departmentRepository;

    public List<SignupDepartmentResponse> findDepartments() {
        List<SignupDepartmentResponse> responses = new ArrayList<>();
        for (Department department : departmentRepository.findAll()) {
            if (!"미배정".equals(department.getName())) {
                responses.add(new SignupDepartmentResponse(department.getId(), department.getName()));
            }
        }
        return responses;
    }

    @Transactional
    public SignupDepartmentResponse createDepartment(String name) {
        if ("미배정".equals(name)) {
            throw new InvalidDepartmentException();
        }
        Optional<Department> existing = departmentRepository.findByName(name);
        if (existing.isPresent()) {
            Department department = existing.get();
            return new SignupDepartmentResponse(department.getId(), department.getName());
        }
        Department department = new Department(name);
        departmentRepository.save(department);
        return new SignupDepartmentResponse(department.getId(), department.getName());
    }

    public List<PendingUserResponse> findPending() {
        List<PendingUserResponse> responses = new ArrayList<>();
        for (User user : userRepository.findPending()) {
            responses.add(new PendingUserResponse(user.getId(), user.getName(), user.getEmail()));
        }
        return responses;
    }

    // 승인된 회원에게 다시 요청해도 같은 결과이며 역할은 변경하지 않는다.
    @Transactional
    public boolean approve(Long id, Long departmentId) {
        Optional<User> result = userRepository.findById(id);
        if (result.isEmpty()) {
            return false;
        }
        User user = result.get();
        if (user.getStatus() == AccountStatus.ACTIVE) {
            return true;
        }
        Optional<Department> department = departmentRepository.findById(departmentId);
        if (department.isEmpty() || "미배정".equals(department.get().getName())) {
            throw new InvalidDepartmentException();
        }
        user.approve(department.get());
        return true;
    }
}
