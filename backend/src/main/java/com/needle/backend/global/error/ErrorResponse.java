
package com.needle.backend.global.error;

public record ErrorResponse(
        String requestId,
        ErrorDetail error
) {

    public record ErrorDetail(
            String code,
            String message
    ) {
    }
}