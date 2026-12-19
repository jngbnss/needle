package com.needle.backend;

import com.needle.backend.domain.chat.AiChatClient;
import com.needle.backend.domain.chat.ChatException;
import com.needle.backend.domain.chat.ChatService;
import com.needle.backend.domain.chat.dto.AiChatRequest;
import com.needle.backend.domain.chat.dto.ChatRequest;
import com.needle.backend.domain.chat.dto.ChatResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;

import java.util.List;
import java.util.UUID;
import com.needle.backend.domain.document.DocumentRepository;
import com.needle.backend.domain.document.dto.DocumentSearchReference;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

// AI 서버 호출만 Mock으로 바꾸고 실제 서비스를 검증한다.
class ChatServiceTests {
    private final AiChatClient client = mock(AiChatClient.class);
    private final DocumentRepository documents = mock(DocumentRepository.class);
    private final ChatService service = new ChatService(client, documents);

    @Test
    void sendsPublicScopeEmptyHistoryAndNormalizedQuestion() {
        ChatResponse response = new ChatResponse("request-1", "답변입니다.", List.of());
        when(client.ask(any(AiChatRequest.class))).thenReturn(response);

        assertSame(response, service.ask(new ChatRequest("  식대 얼마야?  ")));

        ArgumentCaptor<AiChatRequest> captured = ArgumentCaptor.forClass(AiChatRequest.class);
        verify(client).ask(captured.capture());
        AiChatRequest sent = captured.getValue();
        assertEquals("식대 얼마야?", sent.question());
        assertEquals(List.of("PUBLIC"), sent.allowedScopes());
        assertTrue(sent.conversationHistory().isEmpty());
        assertEquals(sent.requestId(), UUID.fromString(sent.requestId()).toString());
    }

    @Test
    void eachQuestionGetsItsOwnRequestId() {
        when(client.ask(any(AiChatRequest.class)))
                .thenReturn(new ChatResponse("request-1", "답변입니다.", List.of()));
        service.ask(new ChatRequest("첫 번째 질문"));
        service.ask(new ChatRequest("두 번째 질문"));

        ArgumentCaptor<AiChatRequest> captured = ArgumentCaptor.forClass(AiChatRequest.class);
        verify(client, times(2)).ask(captured.capture());
        assertNotEquals(captured.getAllValues().get(0).requestId(),
                captured.getAllValues().get(1).requestId());
    }

    @Test
    void uploadedModeSendsOnlyServerSelectedCompletedVersions() {
        ReflectionTestUtils.setField(service, "documentSearchEnabled", true);
        var references = List.of(new DocumentSearchReference(1L, 2));
        when(documents.findCompletedForSearch()).thenReturn(references);
        when(client.ask(any(AiChatRequest.class))).thenReturn(new ChatResponse("request-1", "답변", List.of()));
        service.ask(new ChatRequest("문서 질문"));
        ArgumentCaptor<AiChatRequest> sent = ArgumentCaptor.forClass(AiChatRequest.class);
        verify(client).ask(sent.capture());
        assertEquals(List.of("UPLOADED"), sent.getValue().allowedScopes());
        assertEquals(references, sent.getValue().allowedDocuments());
    }

    @Test
    void noCompletedDocumentReturnsGuidanceWithoutCallingAi() {
        ReflectionTestUtils.setField(service, "documentSearchEnabled", true);
        when(documents.findCompletedForSearch()).thenReturn(List.of());
        ChatResponse response = service.ask(new ChatRequest("질문"));
        assertTrue(response.sources().isEmpty());
        assertTrue(response.answer().contains("검색 준비"));
        verifyNoInteractions(client);
    }

    @Test
    void aiErrorIsPassedToExceptionHandlerWithoutRetry() {
        ChatException failure = new ChatException(HttpStatus.GATEWAY_TIMEOUT,
                "TIMEOUT", "AI 답변 시간이 초과되었습니다.", "request-1");
        when(client.ask(any(AiChatRequest.class))).thenThrow(failure);

        ChatException actual = assertThrows(ChatException.class, new Executable() {
            @Override
            public void execute() {
                service.ask(new ChatRequest("식대 얼마야?"));
            }
        });
        assertSame(failure, actual);
        verify(client, times(1)).ask(any(AiChatRequest.class));
    }
}
