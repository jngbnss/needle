package com.needle.backend;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.boot.json.JsonParserFactory;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class BackendApplicationTests {

    @LocalServerPort
    int port;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    Flyway flyway;

    @Test
    void healthChecksTheRealDatabaseWithoutExposingDetails() throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/health"))
                .timeout(Duration.ofSeconds(10)).GET().build();
        try (var client = HttpClient.newHttpClient()) {
            var response = client.send(request, HttpResponse.BodyHandlers.ofString());
            assertEquals(200, response.statusCode());
            var body = JsonParserFactory.getJsonParser().parseMap(response.body());
            assertEquals("UP", body.get("status"));
            assertFalse(body.containsKey("components"));
            assertFalse(body.containsKey("details"));
        }
    }

    @Test
    void rerunningMigrationsPreservesUserData() {
        String email = UUID.randomUUID() + "@example.test";
        try {
            jdbc.update("INSERT INTO backend.users (name, email, password_hash, department_id) "
                            + "VALUES (?, ?, ?, (SELECT id FROM backend.departments WHERE name = '미배정'))",
                    "Migration test", email, "test-only-placeholder");
            assertEquals(0, flyway.migrate().migrationsExecuted);
            assertEquals(1, jdbc.queryForObject(
                    "SELECT count(*) FROM backend.users WHERE email = ?", Integer.class, email));
            assertEquals(2, jdbc.queryForObject(
                    "SELECT count(*) FROM backend.flyway_schema_history WHERE version IN ('1', '2') AND success",
                    Integer.class));
        } finally {
            jdbc.update("DELETE FROM backend.users WHERE email = ?", email);
        }
    }

    @Test
    void databaseRejectsDuplicateEmailsAndInvalidRoles() {
        String email = UUID.randomUUID() + "@example.test";
        try {
            jdbc.update("INSERT INTO backend.users (name, email, password_hash, department_id) "
                            + "VALUES (?, ?, ?, (SELECT id FROM backend.departments WHERE name = '미배정'))",
                    "Constraint test", email, "test-only-placeholder");
            assertEquals("EMPLOYEE", jdbc.queryForObject(
                    "SELECT role FROM backend.users WHERE email = ?", String.class, email));
            assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
                    "INSERT INTO backend.users (name, email, password_hash, department_id) "
                            + "VALUES (?, ?, ?, (SELECT id FROM backend.departments WHERE name = '미배정'))",
                    "Duplicate", email, "test-only-placeholder"));
            assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
                    "UPDATE backend.users SET role = 'OWNER' WHERE email = ?", email));
        } finally {
            jdbc.update("DELETE FROM backend.users WHERE email = ?", email);
        }
    }

}
