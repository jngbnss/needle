package com.needle.backend;

import com.needle.backend.config.SecurityConfig;
import com.needle.backend.domain.user.AuthController;
import com.needle.backend.domain.user.AuthService;
import com.needle.backend.domain.user.dto.SessionUser;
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

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// 실제 DB 없이 SecurityFilterChain의 로그아웃 처리를 검증한다.
@WebMvcTest(AuthController.class)
@Import(SecurityConfig.class)
class AuthLogoutControllerTests {
    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private AuthService authService;

    @Test
    void logoutInvalidatesSessionAndRejectsReuse() throws Exception {
        MockHttpSession session = authenticatedSession();
        mvc.perform(post("/api/auth/logout").session(session).with(csrf()))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""))
                .andExpect(cookie().maxAge("JSESSIONID", 0));

        assertTrue(session.isInvalid());
        assertNull(SecurityContextHolder.getContext().getAuthentication());
        mvc.perform(get("/api/auth/me").session(session))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(authService);
    }

    @Test
    void missingCsrfDoesNotLogOut() throws Exception {
        MockHttpSession session = authenticatedSession();
        mvc.perform(post("/api/auth/logout").session(session))
                .andExpect(status().isForbidden());
        assertFalse(session.isInvalid());
        assertNotNull(session.getAttribute(
                HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY));
    }

    @Test
    void invalidCsrfDoesNotLogOut() throws Exception {
        MockHttpSession session = authenticatedSession();
        mvc.perform(post("/api/auth/logout").session(session).with(csrf().useInvalidToken()))
                .andExpect(status().isForbidden());
        assertFalse(session.isInvalid());
    }

    @Test
    void getRequestDoesNotLogOut() throws Exception {
        MockHttpSession session = authenticatedSession();
        mvc.perform(get("/api/auth/logout").session(session))
                .andExpect(status().isNotFound());
        assertFalse(session.isInvalid());
    }

    @Test
    void logoutWithCsrfIsSafeWhenAlreadyLoggedOut() throws Exception {
        mvc.perform(post("/api/auth/logout").with(csrf()))
                .andExpect(status().isNoContent());
        verifyNoInteractions(authService);
    }

    private MockHttpSession authenticatedSession() {
        MockHttpSession session = new MockHttpSession();
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                new SessionUser(7L), null,
                List.of(new SimpleGrantedAuthority("ROLE_EMPLOYEE"))));
        session.setAttribute(
                HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, context);
        return session;
    }
}
