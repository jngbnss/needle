package com.needle.backend.domain.chat;

import com.needle.backend.domain.chat.dto.AiChatRequest;
import com.needle.backend.domain.chat.dto.ChatRequest;
import com.needle.backend.domain.chat.dto.ChatResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import com.needle.backend.domain.document.DocumentService;
import com.needle.backend.domain.document.dto.DocumentSearchReference;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ChatService {

    private final AiChatClient aiChatClient;
    private final DocumentService documentService;

    @Value("${ai.document-search-enabled:false}")
    private boolean documentSearchEnabled;

    public ChatResponse ask(ChatRequest request, Long userId) {
        documentService.requireActiveUser(userId);
        String requestId = UUID.randomUUID().toString();

        AiChatRequest aiRequest = new AiChatRequest(
                request.question(),
                List.of("PUBLIC"),
                List.of(),
                requestId
        );

        if (documentSearchEnabled) {
            List<DocumentSearchReference> documents = documentService.searchReferences(userId);
            if (documents.size() > 256) {
                throw new ChatException(HttpStatus.SERVICE_UNAVAILABLE, "SEARCH_LIMIT_EXCEEDED",
                        "검색 대상 문서가 많아 검색 설정을 조정해야 합니다.", requestId);
            }
            if (documents.isEmpty()) {
                return new ChatResponse(requestId, "검색 준비가 완료된 문서가 없습니다. 문서함에서 상태를 확인해주세요.", List.of());
            }
            aiRequest = new AiChatRequest(request.question(), List.of("UPLOADED"), List.of(), requestId, documents);
        }
        ChatResponse response = aiChatClient.ask(aiRequest);
        documentService.requireActiveUser(userId);
        // 응답 본문을 내보내기 전에 현재 접근 범위·버전을 새 트랜잭션으로 다시 확인한다.
        if (documentSearchEnabled && !aiRequest.allowedDocuments().equals(documentService.searchReferences(userId))) {
            throw new ChatException(HttpStatus.CONFLICT, "DOCUMENT_CONTEXT_CHANGED",
                    "답변 생성 중 문서나 권한이 변경됐습니다. 다시 질문해주세요.", requestId);
        }
        return response;
    }
}
