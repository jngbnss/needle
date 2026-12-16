package com.needle.backend;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

import java.sql.DriverManager;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class MigrationUpgradeTests {

    @Test
    void existingV1UsersArePreservedAndNotAutomaticallyApprovedOrPromoted() throws Exception {
        String baseUrl = System.getenv("BACKEND_DB_URL");
        assertNotNull(baseUrl, "Run with the documented disposable PostgreSQL test environment");
        String user = System.getenv().getOrDefault("BACKEND_DB_USER", "needle_backend");
        String password = System.getenv("BACKEND_DB_PASSWORD");
        String database = "needle_migration_test_" + UUID.randomUUID().toString().replace("-", "");
        String testUrl = baseUrl.replaceFirst("(jdbc:postgresql://[^/]+/)[^?]+", "$1" + database);
        assertNotEquals(baseUrl, testUrl);

        try (var admin = DriverManager.getConnection(baseUrl, user, password)) {
            admin.createStatement().execute("CREATE DATABASE " + database);
            try {
                Flyway.configure().dataSource(testUrl, user, password)
                        .defaultSchema("backend").schemas("backend")
                        .target("1").load().migrate();
                try (var connection = DriverManager.getConnection(testUrl, user, password)) {
                    connection.createStatement().executeUpdate("""
                            INSERT INTO backend.users (name, email, password_hash, role) VALUES
                            ('old employee', 'old-user@example.test', 'unchanged-hash-1', 'USER'),
                            ('old admin', 'old-admin@example.test', 'unchanged-hash-2', 'ADMIN')
                            """);
                }
                var flyway = Flyway.configure().dataSource(testUrl, user, password)
                        .defaultSchema("backend").schemas("backend").target("2").load();
                assertEquals(1, flyway.migrate().migrationsExecuted);
                assertEquals(0, flyway.migrate().migrationsExecuted);

                try (var connection = DriverManager.getConnection(testUrl, user, password)) {
                    var rows = connection.createStatement().executeQuery("""
                            SELECT u.id, u.email, u.password_hash, u.role, u.status, d.name
                            FROM backend.users u JOIN backend.departments d ON d.id = u.department_id
                            ORDER BY u.id
                            """);
                    assertTrue(rows.next());
                    assertEquals(1, rows.getLong("id"));
                    assertEquals("old-user@example.test", rows.getString("email"));
                    assertEquals("unchanged-hash-1", rows.getString("password_hash"));
                    assertEquals("EMPLOYEE", rows.getString("role"));
                    assertEquals("PENDING", rows.getString("status"));
                    assertEquals("미배정", rows.getString("name"));
                    assertTrue(rows.next());
                    assertEquals(2, rows.getLong("id"));
                    assertEquals("old-admin@example.test", rows.getString("email"));
                    assertEquals("unchanged-hash-2", rows.getString("password_hash"));
                    assertEquals("EMPLOYEE", rows.getString("role"));
                    assertEquals("PENDING", rows.getString("status"));
                    assertFalse(rows.next());

                    assertThrows(java.sql.SQLException.class, () -> connection.createStatement().executeUpdate(
                            "UPDATE backend.users SET department_id = NULL WHERE id = 1"));
                    assertThrows(java.sql.SQLException.class, () -> connection.createStatement().executeUpdate(
                            "UPDATE backend.users SET status = 'INVALID' WHERE id = 1"));
                    assertThrows(java.sql.SQLException.class, () -> connection.createStatement().executeUpdate(
                            "UPDATE backend.users SET department_id = 999999 WHERE id = 1"));
                    assertThrows(java.sql.SQLException.class, () -> connection.createStatement().executeUpdate(
                            "DELETE FROM backend.departments WHERE name = '미배정'"));
                    assertEquals(1, connection.createStatement().executeUpdate(
                            "UPDATE backend.users SET role = 'SUPER_ADMIN', department_id = NULL WHERE id = 1"));
                }
            } finally {
                // Only the uniquely named disposable database created in this test is removed.
                admin.createStatement().execute("DROP DATABASE " + database + " WITH (FORCE)");
            }
        }
    }
}
