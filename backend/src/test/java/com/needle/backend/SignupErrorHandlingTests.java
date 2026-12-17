package com.needle.backend;

import com.needle.backend.global.error.GlobalExceptionHandler;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.*;

class SignupErrorHandlingTests {
    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void onlyKnownEmailUniqueViolationBecomes409() {
        var sql = new SQLException("sensitive-db-message", "23505");
        var constraint = new ConstraintViolationException("sensitive-sql", sql, "users_email_unique");
        var response = handler.handleDatabaseConstraint(
                new DataIntegrityViolationException("sensitive-wrapper", constraint));
        assertEquals(409, response.getStatusCode().value());
        assertEquals("EMAIL_ALREADY_EXISTS", response.getBody().error().code());
        assertFalse(response.getBody().toString().contains("sensitive"));
        assertEquals(response.getBody().requestId(), response.getHeaders().getFirst("X-Request-ID"));
    }

    @Test
    void knownDepartmentDuplicateBecomes409WithoutLeakingDetails() {
        var constraint = new ConstraintViolationException("sensitive-sql",
                new SQLException("sensitive-db-message", "23505"), "departments_name_unique");
        var response = handler.handleDatabaseConstraint(new DataIntegrityViolationException("secret", constraint));
        assertEquals(409, response.getStatusCode().value());
        assertEquals("DEPARTMENT_ALREADY_EXISTS", response.getBody().error().code());
        assertFalse(response.getBody().toString().contains("sensitive"));
        assertFalse(response.getBody().toString().contains("secret"));
    }

    @Test
    void unknownUniqueConstraintStillUsesSafe500() {
        var constraint = new ConstraintViolationException("sensitive-sql",
                new SQLException("sensitive-db-message", "23505"), "unknown_unique_constraint");
        var response = handler.handleDatabaseConstraint(new DataIntegrityViolationException("secret", constraint));
        assertEquals(500, response.getStatusCode().value());
        assertEquals("INTERNAL_ERROR", response.getBody().error().code());
        assertFalse(response.getBody().toString().contains("sensitive"));
        assertFalse(response.getBody().toString().contains("secret"));
    }

    @Test
    void foreignKeyFailureAndUnknownExceptionsUseSafe500() {
        var constraint = new ConstraintViolationException("private password",
                new SQLException("SELECT private_data", "23503"), "users_department_fk");
        var response = handler.handleDatabaseConstraint(new DataIntegrityViolationException("secret", constraint));
        assertEquals(500, response.getStatusCode().value());
        assertFalse(response.getBody().toString().contains("private"));
        assertFalse(response.getBody().toString().contains("SELECT"));
        var unknown = handler.handleUnexpected(new IllegalStateException("password=secret"));
        assertEquals(500, unknown.getStatusCode().value());
        assertFalse(unknown.getBody().toString().contains("secret"));
    }
}
