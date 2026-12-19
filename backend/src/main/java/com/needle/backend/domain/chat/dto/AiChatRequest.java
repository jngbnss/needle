package com.needle.backend.domain.chat.dto;

import java.util.List;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.needle.backend.domain.document.dto.DocumentSearchReference;

public record AiChatRequest(
        String question,
        List<String> allowedScopes,
        List<String> conversationHistory,
        String requestId,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        List<DocumentSearchReference> allowedDocuments
) {
    public AiChatRequest(String question, List<String> allowedScopes,
                         List<String> conversationHistory, String requestId) {
        this(question, allowedScopes, conversationHistory, requestId, null);
    }
}
