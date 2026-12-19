package com.needle.backend.domain.chat.dto;

import java.util.List;

public record ChatResponse(
        String requestId,
        String answer,
        List<ChatSource> sources
) {
}