package com.needle.backend;

import com.needle.backend.domain.user.dto.SessionUser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.json.JsonParserFactory;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(LoginIntegrationTests.TestEndpoints.class)
class LoginIntegrationTests {

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private final JsonMapper json = JsonMapper.builder().build();
    private static final String PASSWORD = "login-test-password-123";

    private CookieManager cookies;
    private HttpClient client;
    private Long departmentId;
    private Long userId;
    private String email;

    // 실제 PostgreSQL을 사용하므로 전용 테스트 DB에서 실행한다.
    @BeforeEach
    void setUp() {
        cookies = new CookieManager();
        cookies.setCookiePolicy(CookiePolicy.ACCEPT_ALL);
        client = HttpClient.newBuilder()
                .cookieHandler(cookies)
                .connectTimeout(Duration.ofSeconds(10))
                .build();

        departmentId = jdbc.queryForObject(
                "INSERT INTO backend.departments (name) VALUES (?) RETURNING id",
                Long.class, "login-test-" + UUID.randomUUID());
        email = UUID.randomUUID() + "@example.test";
        userId = jdbc.queryForObject(
                """
                INSERT INTO backend.users
                    (name, email, password_hash, department_id, role, status)
                VALUES (?, ?, ?, ?, ?, ?) RETURNING id
                """,
                Long.class, "로그인 테스트", email,
                passwordEncoder.encode(PASSWORD), departmentId,
                "EMPLOYEE", "ACTIVE");
    }

    // 공용 데이터를 비우지 않고 이 테스트가 만든 데이터만 정리한다.
    @AfterEach
    void tearDown() {
        if (client != null) {
            client.close();
        }
        if (departmentId != null) {
            jdbc.update("DELETE FROM backend.users WHERE department_id = ?", departmentId);
            jdbc.update("DELETE FROM backend.departments WHERE id = ?", departmentId);
        }
    }

    @Test
    void emailWhitespaceAndCaseAreNormalizedBeforeValidation() throws Exception {
        CsrfData csrf = getCsrf();
        HttpResponse<String> response = login(
                "  " + email.toUpperCase(java.util.Locale.ROOT) + "  ", PASSWORD, csrf);
        assertEquals(200, response.statusCode(), response.body());
        assertEquals(email, parse(response).get("email"));
    }

    @Test
    void frontendRoleNamesArePreservedInResponseAndSession() throws Exception {
        for (String role : List.of("EMPLOYEE", "MANAGER", "ADMIN")) {
            jdbc.update("UPDATE backend.users SET role = ? WHERE id = ?", role, userId);
            CsrfData csrf = getCsrf();
            HttpResponse<String> response = login(email, PASSWORD, csrf);
            assertEquals(200, response.statusCode(), response.body());
            assertEquals(role, parse(response).get("role"));
            HttpResponse<String> sessionResponse = get("/api/test/login-user");
            assertEquals(200, sessionResponse.statusCode(), sessionResponse.body());
            assertEquals("ROLE_" + role, parse(sessionResponse).get("authority"));
        }
    }

    @Test
    void wrongPasswordDoesNotExposePendingStatus() throws Exception {
        jdbc.update("UPDATE backend.users SET status = 'PENDING' WHERE id = ?", userId);
        CsrfData csrf = getCsrf();
        assertError(login(email, "wrong-password", csrf), 401, "INVALID_CREDENTIALS");
    }

    @Test
    void activeUserCanLogin() throws Exception {
        CsrfData csrf = getCsrf();
        HttpResponse<String> response = login(email, PASSWORD, csrf);

        assertEquals(200, response.statusCode(), response.body());
        Map<String, Object> body = parse(response);
        assertEquals(userId.longValue(), ((Number) body.get("id")).longValue());
        assertEquals("로그인 테스트", body.get("name"));
        assertEquals(email, body.get("email"));
        assertEquals("EMPLOYEE", body.get("role"));
        assertFalse(body.containsKey("password"));
        assertFalse(body.containsKey("passwordHash"));
        assertFalse(response.body().contains(PASSWORD));
        assertEquals(4, body.size());
    }

    @Test
    void invalidCredentialsReturn401() throws Exception {
        CsrfData csrf = getCsrf();
        assertError(login("missing-" + email, PASSWORD, csrf),
                401, "INVALID_CREDENTIALS");
        assertError(login(email, "wrong-password", csrf),
                401, "INVALID_CREDENTIALS");
        assertEquals(401, get("/api/test/login-user").statusCode());
    }

    @Test
    void pendingUserCannotLogin() throws Exception {
        jdbc.update("UPDATE backend.users SET status = 'PENDING' WHERE id = ?", userId);
        CsrfData csrf = getCsrf();
        assertError(login(email, PASSWORD, csrf), 403, "ACCOUNT_PENDING");
        assertEquals(401, get("/api/test/login-user").statusCode());
    }

    @Test
    void anonymousUserCannotAccessProtectedApi() throws Exception {
        assertEquals(401, get("/api/test/login-user").statusCode());
    }

    @Test
    void sessionKeepsAuthentication() throws Exception {
        CsrfData csrf = getCsrf();
        HttpResponse<String> loginResponse = login(email, PASSWORD, csrf);
        assertEquals(200, loginResponse.statusCode(), loginResponse.body());

        HttpResponse<String> response = get("/api/test/login-user");
        assertEquals(200, response.statusCode(), response.body());
        assertEquals(userId.longValue(), ((Number) parse(response).get("id")).longValue());
    }

    @Test
    void loginChangesSessionId() throws Exception {
        CsrfData csrf = getCsrf();
        String beforeLogin = sessionId();
        assertNotNull(beforeLogin);

        HttpResponse<String> response = login(email, PASSWORD, csrf);
        assertEquals(200, response.statusCode(), response.body());
        String afterLogin = sessionId();
        assertNotNull(afterLogin);
        assertNotEquals(beforeLogin, afterLogin);
    }

    @Test
    void missingCsrfTokenIsRejected() throws Exception {
        getCsrf();
        assertEquals(403, login(email, PASSWORD, null).statusCode());
        assertEquals(401, get("/api/test/login-user").statusCode());
    }

    @Test
    void invalidCsrfTokenIsRejected() throws Exception {
        CsrfData csrf = getCsrf();
        CsrfData invalid = new CsrfData(csrf.headerName(), "invalid-token");
        assertEquals(403, login(email, PASSWORD, invalid).statusCode());
        assertEquals(401, get("/api/test/login-user").statusCode());
    }

    @Test
    void successfulLoginInvalidatesOldCsrfToken() throws Exception {
        CsrfData oldCsrf = getCsrf();
        HttpResponse<String> firstLogin = login(email, PASSWORD, oldCsrf);
        assertEquals(200, firstLogin.statusCode(), firstLogin.body());

        assertEquals(403, login(email, PASSWORD, oldCsrf).statusCode());

        CsrfData newCsrf = getCsrf();
        HttpResponse<String> nextLogin = login(email, PASSWORD, newCsrf);
        assertEquals(200, nextLogin.statusCode(), nextLogin.body());
    }

    private CsrfData getCsrf() throws Exception {
        HttpResponse<String> response = get("/api/auth/csrf");
        assertEquals(200, response.statusCode(), response.body());
        Map<String, Object> body = parse(response);
        String headerName = (String) body.get("headerName");
        String token = (String) body.get("token");
        assertNotNull(headerName);
        assertNotNull(token);
        assertFalse(token.isBlank());
        return new CsrfData(headerName, token);
    }

    private HttpResponse<String> get(String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(address(path))
                .timeout(Duration.ofSeconds(20)).GET().build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> login(
            String loginEmail, String password, CsrfData csrf
    ) throws Exception {
        String body = json.writeValueAsString(
                Map.of("email", loginEmail, "password", password));
        HttpRequest.Builder builder = HttpRequest.newBuilder(address("/api/auth/login"))
                .timeout(Duration.ofSeconds(20))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (csrf != null) {
            builder.header(csrf.headerName(), csrf.token());
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private URI address(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    private Map<String, Object> parse(HttpResponse<String> response) {
        return JsonParserFactory.getJsonParser().parseMap(response.body());
    }

    private void assertError(
            HttpResponse<String> response, int expectedStatus, String expectedCode
    ) {
        assertEquals(expectedStatus, response.statusCode(), response.body());
        Map<String, Object> body = parse(response);
        Object errorValue = body.get("error");
        assertInstanceOf(Map.class, errorValue);
        Map<?, ?> error = (Map<?, ?>) errorValue;
        assertEquals(expectedCode, error.get("code"));
        assertNotNull(error.get("message"));
        assertNotNull(body.get("requestId"));
        assertEquals(body.get("requestId"),
                response.headers().firstValue("X-Request-ID").orElseThrow());
        assertFalse(response.body().contains(PASSWORD));
    }

    private String sessionId() {
        for (HttpCookie cookie : cookies.getCookieStore().getCookies()) {
            if ("JSESSIONID".equals(cookie.getName())) {
                return cookie.getValue();
            }
        }
        return null;
    }

    private record CsrfData(String headerName, String token) {
    }

    // 테스트 환경에서만 등록되는 주소로 실제 세션 인증 복원을 확인한다.
    @RestController
    static class TestEndpoints {
        @GetMapping("/api/test/login-user")
        public Map<String, Object> loginUser(Authentication authentication) {
            SessionUser user = (SessionUser) authentication.getPrincipal();
            return Map.of("id", user.id(), "authority",
                    authentication.getAuthorities().iterator().next().getAuthority());
        }
    }
}
