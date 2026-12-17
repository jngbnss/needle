package com.needle.backend;

import com.jayway.jsonpath.JsonPath;
import com.needle.backend.config.PasswordConfig;
import com.needle.backend.config.SecurityConfig;
import com.needle.backend.domain.department.Department;
import com.needle.backend.domain.department.DepartmentRepository;
import com.needle.backend.domain.user.*;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// 컨트롤러·서비스·해시·세션·CSRF는 실제 객체, DB Repository만 Mock이다.
@WebMvcTest({AuthController.class, AdminUserController.class})
@Import({SecurityConfig.class, PasswordConfig.class, AuthService.class,
        AdminUserService.class, SignupValidator.class})
class AuthFlowMockTests {
    @Autowired MockMvc mvc;
    @Autowired PasswordEncoder encoder;
    @MockitoBean UserRepository users;
    @MockitoBean DepartmentRepository departments;

    @Test
    void signupApprovalLoginSessionRestoreAndLogout() throws Exception {
        Department department = new Department("개발팀");
        ReflectionTestUtils.setField(department, "id", 10L);
        Department unassigned = new Department("미배정");
        ReflectionTestUtils.setField(unassigned, "id", 11L);
        when(departments.findByName("미배정")).thenReturn(Optional.of(unassigned));
        when(departments.findById(10L)).thenReturn(Optional.of(department));
        when(departments.findAll()).thenReturn(List.of(department));
        mvc.perform(get("/api/auth/signup-departments"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(10));

        MockHttpSession memberSession = new MockHttpSession();
        postWithToken("/api/auth/signup", memberSession, """
                {"name":"신입","email":"member@example.test","password":"password1234"}
                """)
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PENDING"));
        ArgumentCaptor<User> captured = ArgumentCaptor.forClass(User.class);
        verify(users).save(captured.capture());
        User member = captured.getValue();
        ReflectionTestUtils.setField(member, "id", 9L);
        assertEquals("미배정", member.getDepartment().getName());
        assertTrue(encoder.matches("password1234", member.getPasswordHash()));
        when(users.findById(9L)).thenReturn(Optional.of(member));
        when(users.findByEmail("member@example.test")).thenReturn(Optional.of(member));
        String loginBody = """
                {"email":"member@example.test","password":"password1234"}
                """;
        postWithToken("/api/auth/login", memberSession, loginBody)
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.error.code").value("ACCOUNT_PENDING"));

        User admin = User.initialAdmin("관리자", "admin@example.test", encoder.encode("password1234"));
        ReflectionTestUtils.setField(admin, "id", 1L);
        when(users.findById(1L)).thenReturn(Optional.of(admin));
        when(users.findByEmail("admin@example.test")).thenReturn(Optional.of(admin));
        when(users.findPending()).thenReturn(List.of(member));
        MockHttpSession adminSession = new MockHttpSession();
        postWithToken("/api/auth/login", adminSession, """
                {"email":"admin@example.test","password":"password1234"}
                """).andExpect(status().isOk());
        mvc.perform(get("/api/admin/users/pending").session(adminSession))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(9));
        postWithToken("/api/admin/users/9/approve", adminSession, "{\"departmentId\":10}")
                .andExpect(status().isNoContent());
        assertEquals(AccountStatus.ACTIVE, member.getStatus());
        assertEquals("개발팀", member.getDepartment().getName());
        assertEquals(Role.EMPLOYEE, member.getRole());

        String oldId = memberSession.getId();
        postWithToken("/api/auth/login", memberSession, loginBody)
                .andExpect(status().isOk()).andExpect(jsonPath("$.role").value("EMPLOYEE"));
        assertNotEquals(oldId, memberSession.getId());
        mvc.perform(get("/api/auth/me").session(memberSession))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(9));
        mvc.perform(get("/api/admin/users/pending").session(memberSession))
                .andExpect(status().isForbidden());
        postWithToken("/api/auth/logout", memberSession, "").andExpect(status().isNoContent());
        assertTrue(memberSession.isInvalid());
        mvc.perform(get("/api/auth/me").session(memberSession)).andExpect(status().isUnauthorized());
    }

    private ResultActions postWithToken(String path, MockHttpSession session, String body) throws Exception {
        String response = mvc.perform(get("/api/auth/csrf").session(session))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String token = JsonPath.read(response, "$.token");
        return mvc.perform(post(path).session(session).header("X-CSRF-TOKEN", token)
                .contentType(APPLICATION_JSON).content(body));
    }
}
