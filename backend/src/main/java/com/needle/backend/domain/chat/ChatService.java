package com.needle.backend.domain.chat;

import com.needle.backend.domain.chat.dto.AiChatRequest;
import com.needle.backend.domain.chat.dto.ChatRequest;
import com.needle.backend.domain.chat.dto.ChatResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import com.needle.backend.domain.document.DocumentRepository;
import com.needle.backend.domain.document.dto.DocumentSearchReference;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ChatService {

    private final AiChatClient aiChatClient;
    private final DocumentRepository documentRepository;

    @Value("${ai.document-search-enabled:false}")
    private boolean documentSearchEnabled;

    public ChatResponse ask(ChatRequest request) {
        String requestId = UUID.randomUUID().toString();

        AiChatRequest aiRequest = new AiChatRequest(
                request.question(),
                List.of("PUBLIC"),
                List.of(),
                requestId
        );

        if (documentSearchEnabled) {
            List<DocumentSearchReference> documents = documentRepository.findCompletedForSearch();
            if (documents.size() > 256) {
                throw new ChatException(HttpStatus.SERVICE_UNAVAILABLE, "SEARCH_LIMIT_EXCEEDED",
                        "검색 대상 문서가 많아 검색 설정을 조정해야 합니다.", requestId);
            }
            if (documents.isEmpty()) {
                return new ChatResponse(requestId, "검색 준비가 완료된 문서가 없습니다. 문서함에서 상태를 확인해주세요.", List.of());
            }
            aiRequest = new AiChatRequest(request.question(), List.of("UPLOADED"), List.of(), requestId, documents);
        }
        return aiChatClient.ask(aiRequest);
    }
}
