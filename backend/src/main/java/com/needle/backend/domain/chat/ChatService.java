package com.needle.backend.domain.chat;

import com.needle.backend.domain.chat.dto.AiChatRequest;
import com.needle.backend.domain.chat.dto.ChatRequest;
import com.needle.backend.domain.chat.dto.ChatResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ChatService {

    private final AiChatClient aiChatClient;

    public ChatResponse ask(ChatRequest request) {
        String requestId = UUID.randomUUID().toString();

        AiChatRequest aiRequest = new AiChatRequest(
                request.question(),
                List.of("PUBLIC"),
                List.of(),
                requestId
        );

        return aiChatClient.ask(aiRequest);
    }
}