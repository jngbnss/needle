package com.needle.backend;

import com.needle.backend.config.SecurityConfig;
import com.needle.backend.domain.chat.ChatController;
import com.needle.backend.domain.chat.ChatException;
import com.needle.backend.domain.chat.ChatService;
import com.needle.backend.domain.chat.dto.ChatRequest;
import com.needle.backend.domain.chat.dto.ChatResponse;
import com.needle.backend.domain.chat.dto.ChatSource;
import com.needle.backend.domain.user.AuthService;
import com.needle.backend.domain.user.Role;
import com.needle.backend.domain.user.User;
import com.needle.backend.domain.user.dto.SessionUser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// DB·AI 서버 없이 실제 보안 필터와 컨트롤러를 검증한다.
@WebMvcTest(ChatController.class)
@Import(SecurityConfig.class)
class ChatControllerTests {
    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private ChatService chatService;

    @MockitoBean
    private AuthService authService;

    @Test
    void loggedInMemberReceivesAnswerAndSources() throws Exception {
        ChatSource source = new ChatSource(900001L, 1, 0,
                "식대는 하루 1만원입니다.", "meal_policy.txt:chars[0:100]");
        when(chatService.ask(any(ChatRequest.class), eq(7L))).thenReturn(
                new ChatResponse("request-1", "하루 1만원입니다.", List.of(source)));

        mvc.perform(post("/api/chat").session(authenticatedSession()).with(csrf())
                        .contentType("application/json")
                        .content("{\"question\":\"  식대 얼마야?  \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requestId").value("request-1"))
                .andExpect(jsonPath("$.answer").value("하루 1만원입니다."))
                .andExpect(jsonPath("$.sources[0].documentId").value(900001))
                .andExpect(jsonPath("$.sources[0].chunkText").value("식대는 하루 1만원입니다."));
        verify(chatService).ask(new ChatRequest("식대 얼마야?"), 7L);
    }

    @Test
    void anonymousMemberCannotAsk() throws Exception {
        mvc.perform(post("/api/chat").with(csrf()).contentType("application/json")
                        .content("{\"question\":\"식대 얼마야?\"}"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(chatService);
    }

    @Test
    void missingCsrfIsRejected() throws Exception {
        mvc.perform(post("/api/chat").session(authenticatedSession())
                        .contentType("application/json").content("{\"question\":\"식대 얼마야?\"}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(chatService);
    }

    @Test
    void blankQuestionIsRejected() throws Exception {
        mvc.perform(post("/api/chat").session(authenticatedSession()).with(csrf())
                        .contentType("application/json").content("{\"question\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
        verifyNoInteractions(chatService);
    }

    @Test
    void oversizedQuestionIsRejected() throws Exception {
        mvc.perform(post("/api/chat").session(authenticatedSession()).with(csrf())
                        .contentType("application/json")
                        .content("{\"question\":\"" + "가".repeat(2001) + "\"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(chatService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"\\u0000", "\\ud800", "\\udc00", "\\u00a0", "\\u0085", "\\u2007", "\\u202f"})
    void invalidCharactersAndAiWhitespaceAreRejectedBeforeAiCall(String escapedQuestion) throws Exception {
        mvc.perform(post("/api/chat").session(authenticatedSession()).with(csrf())
                        .contentType("application/json")
                        .content("{\"question\":\"" + escapedQuestion + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
        verifyNoInteractions(chatService);
    }

    @Test
    void aiWhitespaceIsRemovedBeforeLengthValidation() throws Exception {
        String question = "가".repeat(2000);
        when(chatService.ask(new ChatRequest(question), 7L)).thenReturn(
                new ChatResponse("request-1", "답변입니다.", List.of()));
        mvc.perform(post("/api/chat").session(authenticatedSession()).with(csrf())
                        .contentType("application/json")
                        .content("{\"question\":\"\\u00a0" + question + "\\u202f\"}"))
                .andExpect(status().isOk());
        verify(chatService).ask(new ChatRequest(question), 7L);
    }

    @Test
    void validEmojiIsAllowedAndInternalSpacesAreKept() throws Exception {
        String question = "😀 식대 얼마야?";
        when(chatService.ask(new ChatRequest(question), 7L)).thenReturn(
                new ChatResponse("request-1", "답변입니다.", List.of()));
        mvc.perform(post("/api/chat").session(authenticatedSession()).with(csrf())
                        .contentType("application/json")
                        .content("{\"question\":\"" + question + "\"}"))
                .andExpect(status().isOk());
        verify(chatService).ask(new ChatRequest(question), 7L);
    }

    @Test
    void clientCannotSupplyDocumentScopes() throws Exception {
        mvc.perform(post("/api/chat").session(authenticatedSession()).with(csrf())
                        .contentType("application/json")
                        .content("{\"question\":\"식대 얼마야?\",\"allowedScopes\":[\"DEPT:secret\"]}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(chatService);
    }

    @Test
    void revokedMemberCannotAsk() throws Exception {
        MockHttpSession session = authenticatedSession();
        when(authService.findActiveUserById(7L)).thenReturn(Optional.empty());
        mvc.perform(post("/api/chat").session(session).with(csrf())
                        .contentType("application/json").content("{\"question\":\"식대 얼마야?\"}"))
                .andExpect(status().isUnauthorized());
        assertTrue(session.isInvalid());
        verifyNoInteractions(chatService);
    }

    @Test
    void aiFailureReturnsMessageAndRequestId() throws Exception {
        when(chatService.ask(any(ChatRequest.class), eq(7L))).thenThrow(new ChatException(
                HttpStatus.SERVICE_UNAVAILABLE, "AI_UNAVAILABLE",
                "AI 서버에 연결할 수 없습니다.", "request-1"));
        mvc.perform(post("/api/chat").session(authenticatedSession()).with(csrf())
                        .contentType("application/json").content("{\"question\":\"식대 얼마야?\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("X-Request-ID", "request-1"))
                .andExpect(jsonPath("$.requestId").value("request-1"))
                .andExpect(jsonPath("$.error.code").value("AI_UNAVAILABLE"))
                .andExpect(jsonPath("$.error.message").value("AI 서버에 연결할 수 없습니다."));
    }

    private MockHttpSession authenticatedSession() {
        User user = mock(User.class);
        when(user.getRole()).thenReturn(Role.EMPLOYEE);
        when(authService.findActiveUserById(7L)).thenReturn(Optional.of(user));
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                new SessionUser(7L), null,
                List.of(new SimpleGrantedAuthority("ROLE_EMPLOYEE"))));
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, context);
        return session;
    }
}
