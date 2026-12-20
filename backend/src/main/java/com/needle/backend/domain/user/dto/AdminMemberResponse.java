package com.needle.backend.domain.user.dto;
import com.needle.backend.domain.user.*;
public record AdminMemberResponse(Long id, String name, String email, Role role, AccountStatus status, Long departmentId) {
 public static AdminMemberResponse from(User u) {
  return new AdminMemberResponse(u.getId(),u.getName(),u.getEmail(),u.getRole(),u.getStatus(),u.getDepartment()==null?null:u.getDepartment().getId());
 }
}
