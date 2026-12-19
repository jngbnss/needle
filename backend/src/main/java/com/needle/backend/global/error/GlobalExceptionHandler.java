package com.needle.backend.global.error;

import com.needle.backend.domain.chat.ChatException;
import com.needle.backend.domain.document.DocumentException;
import com.needle.backend.domain.user.AccountPendingException;
import com.needle.backend.domain.user.DuplicateEmailException;
import com.needle.backend.domain.user.InvalidDepartmentException;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.hibernate.exception.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.UUID;

@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(DocumentException.class)
    public ResponseEntity<ErrorResponse> handleDocument(DocumentException exception) {
        return createResponse(exception.getStatus(), exception.getCode(), exception.getMessage());
    }

    @ExceptionHandler(ChatException.class)
    public ResponseEntity<ErrorResponse> handleChat(ChatException exception) {
        ErrorResponse response = new ErrorResponse(exception.getRequestId(),
                new ErrorResponse.ErrorDetail(exception.getCode(), exception.getMessage()));
        return ResponseEntity.status(exception.getStatus())
                .header("X-Request-ID", exception.getRequestId())
                .body(response);
    }

    @ExceptionHandler(DuplicateEmailException.class)
    public ResponseEntity<ErrorResponse> handleDuplicateEmail(
            DuplicateEmailException exception
    ) {
        return createResponse(
                HttpStatus.CONFLICT,
                "EMAIL_ALREADY_EXISTS",
                exception.getMessage()
        );
    }

    @ExceptionHandler(InvalidDepartmentException.class)
    public ResponseEntity<ErrorResponse> handleInvalidDepartment(
            InvalidDepartmentException exception
    ) {
        return createResponse(
                HttpStatus.BAD_REQUEST,
                "INVALID_DEPARTMENT",
                exception.getMessage()
        );
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception exception, Object body, HttpHeaders headers,
            HttpStatusCode status, WebRequest request
    ) {
        String message = status.is5xxServerError()
                ? "서버 오류로 요청을 처리하지 못했습니다."
                : "입력값과 요청 형식을 확인해주세요.";

        if (exception instanceof MethodArgumentNotValidException validation
                && !validation.getBindingResult().getFieldErrors().isEmpty()) {
            message = validation.getBindingResult()
                    .getFieldErrors()
                    .get(0)
                    .getDefaultMessage();
        }

        String code = switch (status.value()) {
            case 400 -> "INVALID_REQUEST";
            case 404 -> "NOT_FOUND";
            case 405 -> "METHOD_NOT_ALLOWED";
            case 406 -> "NOT_ACCEPTABLE";
            case 413 -> "PAYLOAD_TOO_LARGE";
            case 415 -> "UNSUPPORTED_MEDIA_TYPE";
            default -> status.is5xxServerError() ? "INTERNAL_ERROR" : "INVALID_REQUEST";
        };
        var response = createResponse(status, code, message);
        HttpHeaders responseHeaders = new HttpHeaders();
        responseHeaders.putAll(headers);
        responseHeaders.putAll(response.getHeaders());
        return new ResponseEntity<>(response.getBody(), responseHeaders, status);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ErrorResponse> handleDatabaseConstraint(
            DataIntegrityViolationException exception
    ) {
        // Only this known unique constraint means a duplicate email.
        Throwable cause = exception;
        while (cause != null) {
            if (cause instanceof ConstraintViolationException constraint
                    && "23505".equals(constraint.getSQLState())
                    && "departments_name_unique".equals(constraint.getConstraintName())) {
                return createResponse(HttpStatus.CONFLICT, "DEPARTMENT_ALREADY_EXISTS",
                        "이미 등록된 부서입니다. 목록을 새로고침해주세요.");
            }
            if (cause instanceof ConstraintViolationException constraint
                    && "23505".equals(constraint.getSQLState())
                    && "users_email_unique".equals(constraint.getConstraintName())) {
                return createResponse(HttpStatus.CONFLICT, "EMAIL_ALREADY_EXISTS",
                        "이미 가입된 이메일입니다.");
            }
            if (cause == cause.getCause()) {
                break;
            }
            cause = cause.getCause();
        }
        return handleUnexpected(exception);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleUnexpected(Exception exception) {
        var response = createResponse(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR",
                "서버 오류로 요청을 처리하지 못했습니다.");
        // Do not log exception messages/SQL/request bodies: they can contain secrets.
        log.error("Request failed: requestId={}, exceptionType={}",
                response.getBody().requestId(), exception.getClass().getSimpleName());
        return response;
    }

    private ResponseEntity<ErrorResponse> createResponse(
            HttpStatusCode status,
            String code,
            String message
    ) {
        String requestId = UUID.randomUUID().toString();

        ErrorResponse response = new ErrorResponse(
                requestId,
                new ErrorResponse.ErrorDetail(code, message)
        );

        return ResponseEntity.status(status)
                .header("X-Request-ID", requestId)
                .body(response);
    }

    @ExceptionHandler(AccountPendingException.class)
    public ResponseEntity<ErrorResponse> handleAccountPending(
            AccountPendingException exception
    ) {
        return createResponse(
                HttpStatus.FORBIDDEN,
                "ACCOUNT_PENDING",
                exception.getMessage()
        );
    }
}
