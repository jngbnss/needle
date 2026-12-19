package com.needle.backend.domain.chat;

import com.needle.backend.domain.chat.dto.ChatRequest;
import com.needle.backend.domain.chat.dto.ChatResponse;
import jakarta.validation.Valid;
import com.needle.backend.domain.user.dto.SessionUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/chat")
@RequiredArgsConstructor
public class ChatController {

    private final ChatService chatService;

    @PostMapping
    public ChatResponse ask(
            @Valid @RequestBody ChatRequest request,
            @AuthenticationPrincipal SessionUser sessionUser
    ) {
        return chatService.ask(request, sessionUser.id());
    }
}