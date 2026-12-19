package com.needle.backend;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

import java.sql.DriverManager;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class RoleMigrationTests {

    @Test
    void v3RenamesRolesWithoutPromotingDepartmentManagers() throws Exception {
        String baseUrl = System.getenv("BACKEND_DB_URL");
        assertNotNull(baseUrl, "Use the documented disposable PostgreSQL test database");
        String user = System.getenv().getOrDefault("BACKEND_DB_USER", "needle_backend");
        String password = System.getenv("BACKEND_DB_PASSWORD");
        String database = "needle_migration_test_" + UUID.randomUUID().toString().replace("-", "");
        String testUrl = baseUrl.replaceFirst("(jdbc:postgresql://[^/]+/)[^?]+", "$1" + database);
        assertNotEquals(baseUrl, testUrl);

        try (var admin = DriverManager.getConnection(baseUrl, user, password)) {
            admin.createStatement().execute("CREATE DATABASE " + database);
            try {
                Flyway.configure().dataSource(testUrl, user, password)
                        .defaultSchema("backend").schemas("backend").target("2").load().migrate();
                try (var connection = DriverManager.getConnection(testUrl, user, password)) {
                    connection.createStatement().executeUpdate("""
                            INSERT INTO backend.users
                                (name, email, password_hash, role, status, department_id)
                            VALUES
                                ('employee', 'employee@example.test', 'unchanged-1', 'EMPLOYEE', 'ACTIVE',
                                 (SELECT id FROM backend.departments WHERE name = '미배정')),
                                ('department manager', 'manager@example.test', 'unchanged-2', 'ADMIN', 'ACTIVE',
                                 (SELECT id FROM backend.departments WHERE name = '미배정')),
                                ('administrator', 'admin@example.test', 'unchanged-3', 'SUPER_ADMIN', 'ACTIVE', NULL)
                            """);
                }

                var flyway = Flyway.configure().dataSource(testUrl, user, password)
                        // 역할 변환 테스트는 V3까지만 실행해 후속 마이그레이션과 분리한다.
                        .defaultSchema("backend").schemas("backend").target("3").load();
                assertEquals(1, flyway.migrate().migrationsExecuted);
                assertEquals(0, flyway.migrate().migrationsExecuted);

                try (var connection = DriverManager.getConnection(testUrl, user, password)) {
                    var rows = connection.createStatement().executeQuery(
                            "SELECT role, password_hash, status, department_id FROM backend.users ORDER BY id");
                    assertTrue(rows.next());
                    assertEquals("EMPLOYEE", rows.getString("role"));
                    assertEquals("unchanged-1", rows.getString("password_hash"));
                    assertTrue(rows.next());
                    assertEquals("MANAGER", rows.getString("role"));
                    assertEquals("unchanged-2", rows.getString("password_hash"));
                    assertNotNull(rows.getObject("department_id"));
                    assertTrue(rows.next());
                    assertEquals("ADMIN", rows.getString("role"));
                    assertEquals("unchanged-3", rows.getString("password_hash"));
                    assertEquals("ACTIVE", rows.getString("status"));
                    assertNull(rows.getObject("department_id"));
                    assertFalse(rows.next());

                    try {
                        connection.createStatement().executeUpdate(
                                "UPDATE backend.users SET department_id = NULL WHERE role = 'MANAGER'");
                        fail("Department managers must still belong to a department");
                    } catch (java.sql.SQLException expected) {
                        assertEquals("23514", expected.getSQLState());
                    }
                }
            } finally {
                admin.createStatement().execute("DROP DATABASE " + database + " WITH (FORCE)");
            }
        }
    }
}
