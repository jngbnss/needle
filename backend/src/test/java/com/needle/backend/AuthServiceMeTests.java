package com.needle.backend;

import com.needle.backend.domain.department.DepartmentRepository;
import com.needle.backend.domain.user.AccountStatus;
import com.needle.backend.domain.user.AuthService;
import com.needle.backend.domain.user.SignupValidator;
import com.needle.backend.domain.user.User;
import com.needle.backend.domain.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

// 실제 DB 대신 Repository를 가짜로 만들어 승인 상태 검사 자체를 확인한다.
class AuthServiceMeTests {
    private UserRepository repository;
    private AuthService service;

    @BeforeEach
    void setUp() {
        repository = mock(UserRepository.class);
        service = new AuthService(repository, mock(DepartmentRepository.class),
                mock(SignupValidator.class), mock(PasswordEncoder.class));
    }

    @Test
    void existingActiveMemberIsReturned() {
        User user = mock(User.class);
        when(user.getStatus()).thenReturn(AccountStatus.ACTIVE);
        when(repository.findById(7L)).thenReturn(Optional.of(user));
        assertSame(user, service.findActiveUserById(7L).orElseThrow());
    }

    @Test
    void deletedMemberIsAnEmptyResult() {
        when(repository.findById(7L)).thenReturn(Optional.empty());
        assertTrue(service.findActiveUserById(7L).isEmpty());
    }

    @Test
    void pendingMemberIsAnEmptyResult() {
        User user = mock(User.class);
        when(user.getStatus()).thenReturn(AccountStatus.PENDING);
        when(repository.findById(7L)).thenReturn(Optional.of(user));
        assertTrue(service.findActiveUserById(7L).isEmpty());
    }
}
