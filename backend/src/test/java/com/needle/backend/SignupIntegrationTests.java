package com.needle.backend;

import com.needle.backend.domain.user.dto.SignupRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.json.JsonParserFactory;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.json.JsonWriteFeature;

import java.net.URI;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SignupIntegrationTests {
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder encoder;
    private final JsonMapper json = JsonMapper.builder(JsonFactory.builder()
            .enable(JsonWriteFeature.ESCAPE_NON_ASCII).build()).build();
    private Long departmentId;
    private String email;

    @BeforeEach
    void prepareDepartment() {
        departmentId = jdbc.queryForObject(
                "INSERT INTO backend.departments (name) VALUES (?) RETURNING id", Long.class,
                "signup-test-" + UUID.randomUUID());
        email = UUID.randomUUID() + "@example.test";
    }

    @AfterEach
    void cleanOwnData() {
        if (departmentId != null) {
            jdbc.update("DELETE FROM backend.users WHERE department_id = ?", departmentId);
            jdbc.update("DELETE FROM backend.departments WHERE id = ?", departmentId);
        }
    }

    private Map<String, Object> validRequest() {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("name", "가입 테스트");
        values.put("email", email);
        values.put("password", "test-password-123");
        values.put("departmentId", departmentId);
        return values;
    }

    private HttpResponse<String> send(String method, String path, String body, String contentType)
            throws Exception {
        byte[] bytes = null;
        if (body != null) {
            bytes = body.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        }
        return sendBytes(method, path, bytes, contentType);
    }

    // 각 요청마다 별도 브라우저처럼 쿠키와 CSRF 토큰을 준비한다.
    // 잘못된 JSON/파일 형식 검사는 CSRF 검사를 통과한 뒤 컨트롤러까지 도달해야 한다.
    private HttpResponse<String> sendBytes(
            String method, String path, byte[] body, String contentType
    ) throws Exception {
        CookieManager cookies = new CookieManager();
        cookies.setCookiePolicy(CookiePolicy.ACCEPT_ALL);
        try (HttpClient client = HttpClient.newBuilder().cookieHandler(cookies).build()) {
            HttpRequest.Builder builder = HttpRequest.newBuilder(
                    URI.create("http://localhost:" + port + path))
                    .timeout(Duration.ofSeconds(20));
            if (contentType != null) {
                builder.header("Content-Type", contentType);
            }
            if (!"GET".equals(method)) {
                HttpRequest tokenRequest = HttpRequest.newBuilder(
                        URI.create("http://localhost:" + port + "/api/auth/csrf"))
                        .timeout(Duration.ofSeconds(20)).GET().build();
                HttpResponse<String> tokenResponse = client.send(
                        tokenRequest, HttpResponse.BodyHandlers.ofString());
                assertEquals(200, tokenResponse.statusCode(), tokenResponse.body());
                Map<String, Object> token = JsonParserFactory.getJsonParser()
                        .parseMap(tokenResponse.body());
                builder.header((String) token.get("headerName"), (String) token.get("token"));
            }
            if (body == null) {
                builder.method(method, HttpRequest.BodyPublishers.noBody());
            } else {
                builder.method(method, HttpRequest.BodyPublishers.ofByteArray(body));
            }
            HttpResponse<String> response = client.send(
                    builder.build(), HttpResponse.BodyHandlers.ofString());
            if ("/api/auth/signup".equals(path) && response.statusCode() == 201) {
                // CSRF용 세션이 있어도 회원가입 자체가 로그인 상태를 만들면 안 된다.
                HttpRequest protectedRequest = HttpRequest.newBuilder(
                        URI.create("http://localhost:" + port + "/api/auth/me"))
                        .timeout(Duration.ofSeconds(20)).GET().build();
                assertEquals(401, client.send(protectedRequest,
                        HttpResponse.BodyHandlers.ofString()).statusCode());
            }
            return response;
        }
    }

    private HttpResponse<String> signup(Map<String, Object> body) throws Exception {
        return send("POST", "/api/auth/signup", json.writeValueAsString(body), "application/json");
    }

    @SuppressWarnings("unchecked")
    private void assertError(HttpResponse<String> response, int status, String code) {
        assertEquals(status, response.statusCode(), response.body());
        var body = JsonParserFactory.getJsonParser().parseMap(response.body());
        String id = (String) body.get("requestId");
        assertNotNull(id);
        assertDoesNotThrow(() -> UUID.fromString(id));
        assertEquals(id, response.headers().firstValue("X-Request-ID").orElseThrow());
        Map<String, Object> error = (Map<String, Object>) body.get("error");
        assertEquals(code, error.get("code"));
        assertFalse(((String) error.get("message")).isBlank());
        assertFalse(response.body().contains("password_hash"));
        assertFalse(response.body().contains("test-password-123"));
    }

    @Test
    void signupNormalizesInputsHashesPasswordAndDoesNotAuthenticate() throws Exception {
        var request = validRequest();
        request.put("name", "  가입 테스트  ");
        request.put("email", "  " + email.toUpperCase(java.util.Locale.ROOT) + "  ");
        var response = signup(request);
        assertEquals(201, response.statusCode(), response.body());
        var body = JsonParserFactory.getJsonParser().parseMap(response.body());
        assertEquals("가입 테스트", body.get("name"));
        assertEquals(email, body.get("email"));
        assertEquals("EMPLOYEE", body.get("role"));
        assertEquals("PENDING", body.get("status"));
        assertEquals(departmentId.longValue(), ((Number) body.get("departmentId")).longValue());
        assertEquals(6, body.size());
        assertFalse(response.headers().firstValue("Set-Cookie").isPresent());
        String hash = jdbc.queryForObject("SELECT password_hash FROM backend.users WHERE email = ?",
                String.class, email);
        assertNotEquals(request.get("password"), hash);
        assertTrue(encoder.matches((String) request.get("password"), hash));
        assertFalse(encoder.matches("wrong-password", hash));
        assertFalse(response.body().contains("password"));
    }

    @Test
    void duplicateNormalizedEmailReturns409AndDoesNotInsertAgain() throws Exception {
        assertEquals(201, signup(validRequest()).statusCode());
        var duplicate = validRequest();
        duplicate.put("email", " " + email.toUpperCase(java.util.Locale.ROOT) + " ");
        assertError(signup(duplicate), 409, "EMAIL_ALREADY_EXISTS");
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM backend.users WHERE email = ?",
                Integer.class, email));
    }

    static List<Arguments> invalidFields() {
        return List.of(
                Arguments.of("name", null), Arguments.of("name", ""),
                Arguments.of("name", " \t\n"), Arguments.of("name", "가".repeat(101)),
                Arguments.of("name", "😀".repeat(101)), Arguments.of("name", "a\u0000b"),
                Arguments.of("name", "bad\uD800"), Arguments.of("name", 123),
                Arguments.of("email", null), Arguments.of("email", ""),
                Arguments.of("email", " "), Arguments.of("email", "not-an-email"),
                Arguments.of("email", "a b@example.com"), Arguments.of("email", "a".repeat(255)),
                Arguments.of("email", true), Arguments.of("password", null),
                Arguments.of("password", ""), Arguments.of("password", "1234567"),
                Arguments.of("password", " ".repeat(8)), Arguments.of("password", "x".repeat(65)),
                Arguments.of("password", "😀".repeat(65)), Arguments.of("password", "abc\u0000defgh"),
                Arguments.of("password", 12345678), Arguments.of("departmentId", null),
                Arguments.of("departmentId", 0), Arguments.of("departmentId", -1),
                Arguments.of("departmentId", "1"), Arguments.of("departmentId", 1.5),
                Arguments.of("departmentId", true));
    }

    @ParameterizedTest(name = "reject invalid {0}: {index}")
    @MethodSource("invalidFields")
    void invalidFieldIs400AndLeavesNoUser(String field, Object value) throws Exception {
        var body = validRequest();
        body.put(field, value);
        assertError(signup(body), 400, "INVALID_REQUEST");
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM backend.users WHERE department_id = ?",
                Integer.class, departmentId));
    }

    static List<String> requiredFields() {
        return List.of("name", "email", "password", "departmentId");
    }

    @ParameterizedTest
    @MethodSource("requiredFields")
    void missingFieldIs400(String field) throws Exception {
        var body = validRequest();
        body.remove(field);
        assertError(signup(body), 400, "INVALID_REQUEST");
    }

    static List<String> unexpectedFields() {
        return List.of("role", "status", "id", "allowedScopes", "passwordConfirm");
    }

    @ParameterizedTest
    @MethodSource("unexpectedFields")
    void clientCannotAddPrivilegeOrUnknownFields(String field) throws Exception {
        var body = validRequest();
        body.put(field, "SUPER_ADMIN");
        assertError(signup(body), 400, "INVALID_REQUEST");
    }

    static List<Arguments> acceptedBoundaries() {
        return List.of(Arguments.of("이", "12345678"),
                Arguments.of("가".repeat(100), "x".repeat(64)),
                Arguments.of("😀".repeat(100), "😀".repeat(64)));
    }

    @ParameterizedTest
    @MethodSource("acceptedBoundaries")
    void unicodeCodePointBoundariesAreAccepted(String name, String password) throws Exception {
        var body = validRequest();
        body.put("name", name);
        body.put("password", password);
        var response = signup(body);
        assertEquals(201, response.statusCode(), response.body());
        String hash = jdbc.queryForObject("SELECT password_hash FROM backend.users WHERE email = ?",
                String.class, email);
        assertTrue(encoder.matches(password, hash));
    }

    @Test
    void passwordWhitespaceIsNotTrimmed() throws Exception {
        String password = " password-with-spaces ";
        var body = validRequest();
        body.put("password", password);
        assertEquals(201, signup(body).statusCode());
        String hash = jdbc.queryForObject("SELECT password_hash FROM backend.users WHERE email = ?",
                String.class, email);
        assertTrue(encoder.matches(password, hash));
        assertFalse(encoder.matches(password.strip(), hash));
    }

    @Test
    void samePasswordForTwoUsersProducesDifferentHashes() throws Exception {
        var body = validRequest();
        assertEquals(201, signup(body).statusCode());
        body.put("email", UUID.randomUUID() + "@example.test");
        assertEquals(201, signup(body).statusCode());
        List<String> hashes = jdbc.queryForList(
                "SELECT password_hash FROM backend.users WHERE department_id = ?", String.class, departmentId);
        assertEquals(2, hashes.size());
        assertNotEquals(hashes.get(0), hashes.get(1));
    }

    @Test
    void email254IsAcceptedBut255IsRejected() throws Exception {
        String address = "a".repeat(64) + "@" + "b".repeat(63) + "." + "c".repeat(63) + "." + "d".repeat(61);
        assertEquals(254, address.length());
        var body = validRequest();
        body.put("email", address);
        assertEquals(201, signup(body).statusCode());
        body.put("email", address + "d");
        assertError(signup(body), 400, "INVALID_REQUEST");
    }

    @Test
    void unknownAndReservedDepartmentsAreRejected() throws Exception {
        var body = validRequest();
        body.put("departmentId", Long.MAX_VALUE);
        assertError(signup(body), 400, "INVALID_DEPARTMENT");
        body.put("departmentId", jdbc.queryForObject(
                "SELECT id FROM backend.departments WHERE name = '미배정'", Long.class));
        assertError(signup(body), 400, "INVALID_DEPARTMENT");
    }

    static List<String> malformedJson() {
        return List.of("", "{", "null", "[]", "123", "\"text\"", "{} {}",
                "{\"email\":\"a@example.test\",\"email\":\"b@example.test\"}");
    }

    @ParameterizedTest
    @MethodSource("malformedJson")
    void invalidJsonIs400(String body) throws Exception {
        assertError(send("POST", "/api/auth/signup", body, "application/json"), 400, "INVALID_REQUEST");
    }

    @Test
    void missingOrWrongContentTypeIs415() throws Exception {
        String body = json.writeValueAsString(validRequest());
        assertError(send("POST", "/api/auth/signup", body, null), 415, "UNSUPPORTED_MEDIA_TYPE");
        assertError(send("POST", "/api/auth/signup", body, "text/plain"), 415, "UNSUPPORTED_MEDIA_TYPE");
    }

    @Test
    void malformedUtf8IsRejected() throws Exception {
        byte[] prefix = "{\"name\":\"".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] suffix = "\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        var bytes = new java.io.ByteArrayOutputStream();
        bytes.write(prefix);
        bytes.write(new byte[]{(byte) 0xc3, 0x28});
        bytes.write(suffix);
        assertError(sendBytes("POST", "/api/auth/signup", bytes.toByteArray(),
                "application/json"), 400, "INVALID_REQUEST");
    }

    @Test
    void anonymousUnsupportedMethodCannotBypassPostOnlyPublicRule() throws Exception {
        var response = send("PUT", "/api/auth/signup", "{}", "application/json");
        assertEquals(401, response.statusCode());
    }

    @Test
    void departmentListExposesOnlyIdAndNameAndHidesReservedDepartment() throws Exception {
        var response = send("GET", "/api/auth/signup-departments", null, null);
        assertEquals(200, response.statusCode());
        List<Object> list = JsonParserFactory.getJsonParser().parseList(response.body());
        assertFalse(list.isEmpty());
        for (Object item : list) {
            Map<?, ?> department = (Map<?, ?>) item;
            assertEquals(java.util.Set.of("id", "name"), department.keySet());
            assertNotEquals("미배정", department.get("name"));
        }
        jdbc.update("DELETE FROM backend.departments WHERE id = ?", departmentId);
        departmentId = null;
        assertEquals("[]", send("GET", "/api/auth/signup-departments", null, null).body());
    }

    @Test
    void simultaneousDuplicateSignupHasOneWinner() throws Exception {
        String body = json.writeValueAsString(validRequest());
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> {
                ready.countDown(); start.await();
                return send("POST", "/api/auth/signup", body, "application/json");
            });
            var second = executor.submit(() -> {
                ready.countDown(); start.await();
                return send("POST", "/api/auth/signup", body, "application/json");
            });
            assertTrue(ready.await(5, java.util.concurrent.TimeUnit.SECONDS));
            start.countDown();
            var a = first.get(30, java.util.concurrent.TimeUnit.SECONDS);
            var b = second.get(30, java.util.concurrent.TimeUnit.SECONDS);
            List<Integer> statuses = new ArrayList<>(List.of(a.statusCode(), b.statusCode()));
            statuses.sort(Integer::compareTo);
            assertEquals(List.of(201, 409), statuses);
            assertError(a.statusCode() == 409 ? a : b, 409, "EMAIL_ALREADY_EXISTS");
        }
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM backend.users WHERE email = ?",
                Integer.class, email));
    }

    @Test
    void requestToStringDoesNotExposePassword() {
        var request = new SignupRequest("이름", email, "do-not-log-this-password", departmentId);
        assertFalse(request.toString().contains("do-not-log-this-password"));
    }
}
