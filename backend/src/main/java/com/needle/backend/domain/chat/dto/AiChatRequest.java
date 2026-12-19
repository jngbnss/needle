package com.needle.backend.domain.chat.dto;

import java.util.List;

public record AiChatRequest(
        String question,
        List<String> allowedScopes,
        List<String> conversationHistory,
        String requestId
) {
}