package com.needle.backend.domain.user;

import com.needle.backend.domain.document.DocumentException;
import com.needle.backend.domain.user.dto.AdminMemberResponse;
import com.needle.backend.global.PageResponse;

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

    public PageResponse<AdminMemberResponse> members(int page,int size,String q) {
        return userRepository.members(page,size,q);
    }

    @Transactional
    public AdminMemberResponse changeRole(Long actorId, Long id, Role role) {
        User actor = userRepository.findById(actorId).orElse(null);
        if(actor == null || actor.getStatus()!=AccountStatus.ACTIVE || actor.getRole()!=Role.ADMIN)
            throw new DocumentException(org.springframework.http.HttpStatus.FORBIDDEN,"ADMIN_REQUIRED","관리자만 변경할 수 있습니다.");
        User target = userRepository.findByIdForUpdate(id).orElse(null);
        if(target == null) throw new DocumentException(org.springframework.http.HttpStatus.NOT_FOUND,"USER_NOT_FOUND","회원을 찾을 수 없습니다.");
        // 관리자 계정은 이 API에서 생성하거나 강등하지 않는다.
        if(role == null || role == Role.ADMIN || target.getRole()==Role.ADMIN || target.getStatus()!=AccountStatus.ACTIVE)
            throw new DocumentException(org.springframework.http.HttpStatus.CONFLICT,"ROLE_CHANGE_NOT_ALLOWED","승인된 직원과 매니저의 역할만 변경할 수 있습니다.");
        if(role==Role.MANAGER && (target.getDepartment()==null || "미배정".equals(target.getDepartment().getName())))
            throw new InvalidDepartmentException();
        target.changeRole(role);
        return AdminMemberResponse.from(target);
    }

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
