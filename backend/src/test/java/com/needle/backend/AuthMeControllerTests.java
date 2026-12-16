package com.needle.backend;

import com.needle.backend.config.SecurityConfig;
import com.needle.backend.domain.user.AuthController;
import com.needle.backend.domain.user.AuthService;
import com.needle.backend.domain.user.Role;
import com.needle.backend.domain.user.User;
import com.needle.backend.domain.user.dto.SessionUser;
import org.junit.jupiter.api.BeforeEach;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// DB·Docker·실제 HTTP 서버 없이 Spring Security 검사까지 포함한다.
@WebMvcTest(AuthController.class)
@Import(SecurityConfig.class)
class AuthMeControllerTests {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private AuthService authService;

    private User user;

    @BeforeEach
    void setUp() {
        user = mock(User.class);
        when(user.getId()).thenReturn(7L);
        when(user.getName()).thenReturn("최신 이름");
        when(user.getEmail()).thenReturn("member@example.test");
        when(user.getRole()).thenReturn(Role.EMPLOYEE);
    }

    @Test
    void meReturnsLatestProfileAndWorksAgainWithSameSession() throws Exception {
        when(authService.findActiveUserById(7L)).thenReturn(Optional.of(user));
        MockHttpSession session = authenticatedSession(Role.EMPLOYEE);

        mvc.perform(get("/api/auth/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(7))
                .andExpect(jsonPath("$.name").value("최신 이름"))
                .andExpect(jsonPath("$.email").value("member@example.test"))
                .andExpect(jsonPath("$.role").value("EMPLOYEE"))
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist());

        when(user.getName()).thenReturn("다시 변경한 이름");
        mvc.perform(get("/api/auth/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("다시 변경한 이름"));
    }

    @Test
    void noSessionIs401WithoutCallingService() throws Exception {
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
        verifyNoInteractions(authService);
    }

    @Test
    void unauthenticatedSessionIsNotEnough() throws Exception {
        mvc.perform(get("/api/auth/me").session(new MockHttpSession()))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(authService);
    }

    @Test
    void invalidatedSessionCannotBeUsedAsAuthentication() throws Exception {
        MockHttpSession expired = authenticatedSession(Role.EMPLOYEE);
        expired.invalidate();
        mvc.perform(get("/api/auth/me").session(expired))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(authService);
        // 실제 컨테이너의 30분 만료 시계는 이 테스트에서 검증하지 않는다.
    }

    @Test
    void missingOrUnapprovedMemberInvalidatesLoginSession() throws Exception {
        when(authService.findActiveUserById(7L)).thenReturn(Optional.empty());
        MockHttpSession session = authenticatedSession(Role.EMPLOYEE);

        mvc.perform(get("/api/auth/me").session(session))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("UNAUTHENTICATED"))
                .andExpect(header().exists("X-Request-ID"));

        assertTrue(session.isInvalid());
        when(authService.findActiveUserById(7L)).thenReturn(Optional.of(user));
        mvc.perform(get("/api/auth/me").session(session))
                .andExpect(status().isUnauthorized());
        verify(authService, times(1)).findActiveUserById(7L);
    }

    @Test
    void meReplacesOldAdminAuthorityWithCurrentEmployeeRole() throws Exception {
        when(authService.findActiveUserById(7L)).thenReturn(Optional.of(user));
        MockHttpSession session = authenticatedSession(Role.ADMIN);

        mvc.perform(get("/api/auth/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("EMPLOYEE"));

        SecurityContext saved = (SecurityContext) session.getAttribute(
                HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
        assertNotNull(saved);
        assertEquals("ROLE_EMPLOYEE", saved.getAuthentication()
                .getAuthorities().iterator().next().getAuthority());
        mvc.perform(get("/api/auth/me").session(session)).andExpect(status().isOk());
    }

    @Test
    void clientSuppliedIdCannotSelectAnotherMember() throws Exception {
        when(authService.findActiveUserById(7L)).thenReturn(Optional.of(user));
        mvc.perform(get("/api/auth/me").param("id", "999")
                        .session(authenticatedSession(Role.EMPLOYEE)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(7));
        verify(authService).findActiveUserById(7L);
        verify(authService, never()).findActiveUserById(999L);
    }

    private MockHttpSession authenticatedSession(Role role) {
        MockHttpSession session = new MockHttpSession();
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                new SessionUser(7L), null,
                List.of(new SimpleGrantedAuthority("ROLE_" + role.name()))));
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, context);
        return session;
    }
}
