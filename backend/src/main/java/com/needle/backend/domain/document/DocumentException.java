package com.needle.backend.domain.document;

import lombok.Getter;
import org.springframework.http.HttpStatus;

@Getter
public class DocumentException extends RuntimeException {
    private final HttpStatus status;
    private final String code;

    public DocumentException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }
}
