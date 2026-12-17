package com.needle.backend;

import com.needle.backend.domain.user.*;
import com.needle.backend.domain.department.Department;
import com.needle.backend.domain.department.DepartmentRepository;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AdminUserServiceTests {
    private final UserRepository repository = mock(UserRepository.class);
    private final PasswordEncoder encoder = mock(PasswordEncoder.class);
    private final DepartmentRepository departments = mock(DepartmentRepository.class);
    private final AdminUserService service = new AdminUserService(repository, departments);

    @Test
    void approvalIsRepeatableAndKeepsEmployeeRole() {
        User user = new User("회원", "member@example.test", "hash", null);
        when(repository.findById(9L)).thenReturn(Optional.of(user));
        Department department = new Department("개발팀");
        when(departments.findById(10L)).thenReturn(Optional.of(department));
        assertTrue(service.approve(9L, 10L));
        assertTrue(service.approve(9L, 10L));
        assertEquals(AccountStatus.ACTIVE, user.getStatus());
        assertEquals(Role.EMPLOYEE, user.getRole());
        assertEquals("개발팀", user.getDepartment().getName());
    }

    @Test
    void missingMemberCannotBeApproved() {
        when(repository.findById(9L)).thenReturn(Optional.empty());
        assertFalse(service.approve(9L, 10L));
    }

    @Test
    void invalidOrUnassignedDepartmentDoesNotActivateMember() {
        User user = new User("회원", "member@example.test", "hash", null);
        when(repository.findById(9L)).thenReturn(Optional.of(user));
        when(departments.findById(10L)).thenReturn(Optional.empty());
        assertThrows(InvalidDepartmentException.class, () -> service.approve(9L, 10L));
        when(departments.findById(10L)).thenReturn(Optional.of(new Department("미배정")));
        assertThrows(InvalidDepartmentException.class, () -> service.approve(9L, 10L));
        assertEquals(AccountStatus.PENDING, user.getStatus());
    }

    @Test
    void departmentCreationIsRepeatableAndUnassignedIsExcluded() {
        when(departments.findByName("개발팀")).thenReturn(Optional.of(new Department("개발팀")));
        assertEquals("개발팀", service.createDepartment("개발팀").name());
        verify(departments, never()).save(any());
        assertThrows(InvalidDepartmentException.class, () -> service.createDepartment("미배정"));
        when(departments.findAll()).thenReturn(List.of(new Department("미배정"), new Department("개발팀")));
        assertEquals(1, service.findDepartments().size());
    }

    @Test
    void newDepartmentIsSaved() {
        when(departments.findByName("신규팀")).thenReturn(Optional.empty());
        assertEquals("신규팀", service.createDepartment("신규팀").name());
        verify(departments).save(any(Department.class));
    }

    @Test
    void pendingListDoesNotExposePassword() {
        when(repository.findPending()).thenReturn(List.of(new User("회원", "member@example.test", "secret", null)));
        assertEquals("member@example.test", service.findPending().getFirst().email());
    }

    @Test
    void bootstrapNormalizesEmailHashesPasswordAndCreatesActiveAdmin() {
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            InitialAdminService bootstrap = new InitialAdminService(repository, encoder, factory.getValidator());
            when(encoder.encode("password1234")).thenReturn("encoded");
            bootstrap.createIfAbsent(" 관리자 ", " ADMIN@example.test ", "password1234");
            ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
            verify(repository).save(saved.capture());
            assertEquals("admin@example.test", saved.getValue().getEmail());
            assertEquals("encoded", saved.getValue().getPasswordHash());
            assertEquals(Role.ADMIN, saved.getValue().getRole());
            assertEquals(AccountStatus.ACTIVE, saved.getValue().getStatus());
            verify(repository).lockAdminBootstrap();
        }
    }

    @Test
    void bootstrapDoesNotResetExistingAdmin() {
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            when(repository.existsAdmin()).thenReturn(true);
            new InitialAdminService(repository, encoder, factory.getValidator()).createIfAbsent("", "", "");
            verify(repository, never()).save(any());
            verifyNoInteractions(encoder);
        }
    }

    @Test
    void bootstrapRejectsBadSettingsAndExistingMemberEmail() {
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            InitialAdminService bootstrap = new InitialAdminService(repository, encoder, factory.getValidator());
            assertThrows(IllegalStateException.class, () -> bootstrap.createIfAbsent("", "bad", "short"));
            when(repository.existsByEmail("member@example.test")).thenReturn(true);
            assertThrows(IllegalStateException.class,
                    () -> bootstrap.createIfAbsent("관리자", "member@example.test", "password1234"));
            verify(repository, never()).save(any());
            verifyNoInteractions(encoder);
        }
    }
}
