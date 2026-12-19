package com.needle.backend.domain.document;

import com.needle.backend.domain.user.Role;
import com.needle.backend.domain.user.User;
import org.springframework.http.HttpStatus;

public final class DocumentPolicy {
    private DocumentPolicy() { }

    public static Long departmentId(User user) {
        return user.getDepartment() == null ? null : user.getDepartment().getId();
    }

    public static boolean canRead(Document document, User user) {
        return document.getDeletedAt() == null && (user.getRole() == Role.ADMIN
                || document.getVisibility() == DocumentVisibility.COMPANY
                || document.getDepartmentId() != null && document.getDepartmentId().equals(departmentId(user)));
    }

    public static boolean canManage(Document document, User user) {
        return canRead(document, user) && (user.getRole() == Role.ADMIN
                || user.getRole() == Role.MANAGER && document.getVisibility() == DocumentVisibility.DEPARTMENT
                && document.getDepartmentId() != null && document.getDepartmentId().equals(departmentId(user)));
    }

    public static void requireRead(Document document, User user) {
        if (!canRead(document, user)) {
            throw new DocumentException(HttpStatus.NOT_FOUND, "DOCUMENT_NOT_FOUND", "문서를 찾을 수 없습니다.");
        }
    }

    public static void requireManage(Document document, User user) {
        requireRead(document, user);
        if (!canManage(document, user)) {
            throw new DocumentException(HttpStatus.FORBIDDEN, "DOCUMENT_MANAGE_FORBIDDEN", "이 문서를 관리할 권한이 없습니다.");
        }
    }
}
