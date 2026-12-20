package com.needle.backend;

import com.needle.backend.config.SecurityConfig;
import com.needle.backend.domain.user.*;
import com.needle.backend.domain.user.dto.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(AdminUserController.class)
@Import(SecurityConfig.class)
class AdminApprovalTests {
    @Autowired MockMvc mvc;
    @MockitoBean AuthService authService;
    @MockitoBean AdminUserService adminUserService;

    @Test
    void adminCanListAndApprove() throws Exception {
        currentRole(Role.ADMIN);
        when(adminUserService.findPending()).thenReturn(List.of(new PendingUserResponse(9L, "회원", "member@example.test")));
        when(adminUserService.approve(9L, 10L)).thenReturn(true);
        MockHttpSession session = session(Role.ADMIN);
        mvc.perform(get("/api/admin/users/pending").session(session))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(9))
                .andExpect(jsonPath("$[0].passwordHash").doesNotExist());
        mvc.perform(post("/api/admin/users/9/approve").session(session).with(csrf()).contentType("application/json").content("{\"departmentId\":10}"))
                .andExpect(status().isNoContent());
        verify(adminUserService).approve(9L, 10L);
    }

    @Test
    void anonymousIsUnauthorized() throws Exception {
        mvc.perform(get("/api/admin/users/pending")).andExpect(status().isUnauthorized());
        verifyNoInteractions(adminUserService);
    }

    @Test
    void employeeAndManagerCannotApprove() throws Exception {
        for (Role role : List.of(Role.EMPLOYEE, Role.MANAGER)) {
            currentRole(role);
            mvc.perform(get("/api/admin/users/pending").session(session(role)))
                    .andExpect(status().isForbidden());
            mvc.perform(post("/api/admin/users/9/approve").session(session(role)).with(csrf()).contentType("application/json").content("{\"departmentId\":10}"))
                    .andExpect(status().isForbidden());
        }
        verifyNoInteractions(adminUserService);
    }

    @Test
    void revokedAdminRoleCannotUseOldSession() throws Exception {
        currentRole(Role.EMPLOYEE);
        mvc.perform(post("/api/admin/users/9/approve").session(session(Role.ADMIN)).with(csrf()).contentType("application/json").content("{\"departmentId\":10}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(adminUserService);
    }

    @Test
    void revokedApprovalInvalidatesSessionWithoutMeCall() throws Exception {
        when(authService.findActiveUserById(7L)).thenReturn(Optional.empty());
        MockHttpSession session = session(Role.ADMIN);
        mvc.perform(get("/api/admin/users/pending").session(session))
                .andExpect(status().isUnauthorized());
        assertTrue(session.isInvalid());
        mvc.perform(get("/api/admin/users/pending").session(session))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(adminUserService);
    }

    @Test
    void approvalRequiresCsrfAndMissingMemberIs404() throws Exception {
        currentRole(Role.ADMIN);
        mvc.perform(post("/api/admin/users/99/approve").session(session(Role.ADMIN)))
                .andExpect(status().isForbidden());
        verifyNoInteractions(adminUserService);
        mvc.perform(post("/api/admin/users/99/approve").session(session(Role.ADMIN)).with(csrf()).contentType("application/json").content("{\"departmentId\":10}"))
                .andExpect(status().isNotFound());
    }

    private void currentRole(Role role) {
        User user = mock(User.class);
        when(user.getRole()).thenReturn(role);
        when(authService.findActiveUserById(7L)).thenReturn(Optional.of(user));
    }

    @Test
    void adminMustSelectDepartmentAndCanCreateOne() throws Exception {
        currentRole(Role.ADMIN);
        mvc.perform(post("/api/admin/users/9/approve").session(session(Role.ADMIN)).with(csrf())
                        .contentType("application/json").content("{}"))
                .andExpect(status().isBadRequest());
        verify(adminUserService, never()).approve(anyLong(), any());
        when(adminUserService.createDepartment("신규팀")).thenReturn(
                new com.needle.backend.domain.department.SignupDepartmentResponse(10L, "신규팀"));
        mvc.perform(post("/api/admin/departments").session(session(Role.ADMIN)).with(csrf())
                        .contentType("application/json").content("{\"name\":\" 신규팀 \"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("신규팀"));
        mvc.perform(post("/api/admin/departments").session(session(Role.ADMIN)).with(csrf())
                        .contentType("application/json").content("{\"name\":\" \"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void employeeCannotCreateDepartmentAndAdminNeedsCsrf() throws Exception {
        currentRole(Role.EMPLOYEE);
        mvc.perform(post("/api/admin/departments").session(session(Role.EMPLOYEE)).with(csrf())
                        .contentType("application/json").content("{\"name\":\"신규팀\"}"))
                .andExpect(status().isForbidden());
        currentRole(Role.ADMIN);
        mvc.perform(post("/api/admin/departments").session(session(Role.ADMIN))
                        .contentType("application/json").content("{\"name\":\"신규팀\"}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(adminUserService);
    }

    @Test
    void roleChangesRequireAdminCsrfAndValidBody() throws Exception {
        currentRole(Role.EMPLOYEE);
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch("/api/admin/users/9/role")
            .session(session(Role.EMPLOYEE)).with(csrf()).contentType("application/json").content("{\"role\":\"MANAGER\"}"))
            .andExpect(status().isForbidden());
        currentRole(Role.ADMIN);
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch("/api/admin/users/9/role")
            .session(session(Role.ADMIN)).contentType("application/json").content("{\"role\":\"MANAGER\"}"))
            .andExpect(status().isForbidden());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch("/api/admin/users/9/role")
            .session(session(Role.ADMIN)).with(csrf()).contentType("application/json").content("{}"))
            .andExpect(status().isBadRequest());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch("/api/admin/users/9/role")
            .session(session(Role.ADMIN)).with(csrf()).contentType("application/json").content("{\"role\":\"MANAGER\"}"))
            .andExpect(status().isOk());
        verify(adminUserService).changeRole(7L,9L,Role.MANAGER);
    }

    private MockHttpSession session(Role role) {
        MockHttpSession session = new MockHttpSession();
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                new SessionUser(7L), null, List.of(new SimpleGrantedAuthority("ROLE_" + role.name()))));
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, context);
        return session;
    }
}
