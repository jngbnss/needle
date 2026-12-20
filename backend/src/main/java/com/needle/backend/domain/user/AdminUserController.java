package com.needle.backend.domain.user;

import com.needle.backend.domain.user.dto.AdminMemberResponse;
import com.needle.backend.domain.user.dto.ChangeRoleRequest;
import com.needle.backend.domain.user.dto.SessionUser;
import com.needle.backend.global.PageResponse;

import com.needle.backend.domain.user.dto.PendingUserResponse;
import com.needle.backend.domain.user.dto.ApproveUserRequest;
import com.needle.backend.domain.user.dto.CreateDepartmentRequest;
import com.needle.backend.domain.department.SignupDepartmentResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminUserController {
    private final AdminUserService adminUserService;

    @GetMapping("/users")
    public PageResponse<AdminMemberResponse> members(
            @RequestParam(defaultValue="0") int page, @RequestParam(defaultValue="20") int size,
            @RequestParam(defaultValue="") String q) { return adminUserService.members(page,size,q); }

    @PatchMapping("/users/{id}/role")
    public AdminMemberResponse role(@PathVariable Long id,
            @Valid @RequestBody ChangeRoleRequest request,
            @org.springframework.security.core.annotation.AuthenticationPrincipal SessionUser actor) {
        return adminUserService.changeRole(actor.id(),id,request.role());
    }

    @GetMapping("/users/pending")
    public List<PendingUserResponse> pending() {
        return adminUserService.findPending();
    }

    @PostMapping("/users/{id}/approve")
    public ResponseEntity<Void> approve(@PathVariable Long id, @Valid @RequestBody ApproveUserRequest request) {
        if (!adminUserService.approve(id, request.departmentId())) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/departments")
    public List<SignupDepartmentResponse> departments() {
        return adminUserService.findDepartments();
    }

    @PostMapping("/departments")
    public SignupDepartmentResponse createDepartment(@Valid @RequestBody CreateDepartmentRequest request) {
        return adminUserService.createDepartment(request.name());
    }
}
