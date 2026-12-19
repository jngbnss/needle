package com.needle.backend.domain.chat;

import lombok.Getter;
import org.springframework.http.HttpStatus;

@Getter
public class ChatException extends RuntimeException {
    private final HttpStatus status;
    private final String code;
    private final String requestId;

    public ChatException(HttpStatus status, String code, String message, String requestId) {
        super(message);
        this.status = status;
        this.code = code;
        this.requestId = requestId;
    }
}
