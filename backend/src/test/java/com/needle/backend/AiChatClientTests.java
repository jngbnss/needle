package com.needle.backend;

import com.needle.backend.domain.chat.AiChatClient;
import com.needle.backend.domain.chat.ChatException;
import com.needle.backend.domain.chat.dto.AiChatRequest;
import com.needle.backend.domain.chat.dto.ChatResponse;
import com.needle.backend.domain.document.dto.DocumentSearchReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.ResponseActions;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

// 네트워크만 Mock으로 교체한다. 실제 AI 서버·Docker·DB는 사용하지 않는다.
class AiChatClientTests {
    private static final String BASE_URL = "http://ai.test";
    private static final String TOKEN = "test-token-" + "x".repeat(32);
    private static final String REQUEST_ID = "request-1";
    private static final String SOURCE = """
            {"documentId":900001,"documentVersion":1,"chunkOrder":0,
             "chunkText":"식대 규정","sourceLocation":"meal_policy.txt:chars[0:100]"}
            """;
    private static final String REPLY = """
            {"requestId":"request-1","answer":"하루 1만원입니다.","sources":[%s]}
            """.formatted(SOURCE);

    private final AiChatRequest request = new AiChatRequest(
            "식대 얼마야?", List.of("PUBLIC"), List.of(), REQUEST_ID);

    private MockRestServiceServer server;
    private RestClient mockTransport;
    private AiChatClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE_URL);
        server = MockRestServiceServer.bindTo(builder).build();
        mockTransport = builder.build();
        client = clientWithToken(TOKEN);
    }

    @AfterEach
    void verifyRequests() {
        // 요청이 누락되거나 자동 재전송되면 테스트가 실패한다.
        server.verify();
    }

    @Test
    void sendsContractAndReceivesAnswerAndSources() {
        expectRequest()
                .andExpect(jsonPath("$.question").value("식대 얼마야?"))
                .andExpect(jsonPath("$.allowedScopes[0]").value("PUBLIC"))
                .andExpect(jsonPath("$.allowedScopes.length()").value(1))
                .andExpect(jsonPath("$.conversationHistory.length()").value(0))
                .andExpect(jsonPath("$.requestId").value(REQUEST_ID))
                .andExpect(jsonPath("$.length()").value(4))
                .andRespond(withSuccess(REPLY, MediaType.APPLICATION_JSON));

        ChatResponse result = client.ask(request);
        assertEquals(REQUEST_ID, result.requestId());
        assertEquals("하루 1만원입니다.", result.answer());
        assertEquals(1, result.sources().size());
        assertEquals(900001L, result.sources().getFirst().documentId());
        assertEquals("식대 규정", result.sources().getFirst().chunkText());
    }

    @Test
    void answerWithoutEvidenceMayHaveEmptySources() {
        expectRequest().andRespond(withSuccess("""
                {"requestId":"request-1","answer":"근거를 찾지 못했습니다.","sources":[]}
                """, MediaType.APPLICATION_JSON));
        assertTrue(client.ask(request).sources().isEmpty());
    }

    @Test
    void uploadedModeRejectsSourcesOutsideBackendSelectedVersions() {
        expectRequest().andRespond(withSuccess(REPLY, MediaType.APPLICATION_JSON));
        AiChatRequest restricted = new AiChatRequest("질문", List.of("UPLOADED"), List.of(), REQUEST_ID,
                List.of(new DocumentSearchReference(1L, 1)));
        ChatException error = assertThrows(ChatException.class, new Executable() {
            @Override public void execute() { client.ask(restricted); }
        });
        assertEquals("INVALID_AI_RESPONSE", error.getCode());
    }

    @ParameterizedTest
    @CsvSource({
            "429, 429, TOO_MANY_REQUESTS",
            "504, 504, TIMEOUT",
            "401, 503, AI_UNAVAILABLE",
            "403, 503, AI_UNAVAILABLE",
            "404, 503, AI_UNAVAILABLE",
            "503, 503, AI_UNAVAILABLE",
            "500, 502, AI_ERROR"
    })
    void convertsHttpErrorsWithoutExposingUpstreamDetails(int upstream, int expected, String code) {
        expectRequest().andRespond(withStatus(HttpStatus.valueOf(upstream))
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\":\"private upstream details\"}"));
        ChatException error = askFailure(client);
        assertEquals(expected, error.getStatus().value());
        assertEquals(code, error.getCode());
        assertEquals(REQUEST_ID, error.getRequestId());
        assertFalse(error.getMessage().contains("private"));
        assertFalse(error.getMessage().contains(TOKEN));
    }

    @ParameterizedTest
    @MethodSource("invalidReplies")
    void rejectsMalformedOrIncompleteReplies(String reply) {
        expectRequest().andRespond(withSuccess(reply, MediaType.APPLICATION_JSON));
        ChatException error = askFailure(client);
        assertEquals(HttpStatus.BAD_GATEWAY, error.getStatus());
        assertEquals("INVALID_AI_RESPONSE", error.getCode());
        assertEquals(REQUEST_ID, error.getRequestId());
    }

    static List<String> invalidReplies() {
        return List.of(
                "not-json",
                REPLY.replace("request-1", "different-request"),
                "{\"requestId\":\"request-1\",\"sources\":[]}",
                "{\"requestId\":\"request-1\",\"answer\":\"   \",\"sources\":[]}",
                "{\"requestId\":\"request-1\",\"answer\":\"답변\",\"sources\":null}",
                "{\"requestId\":\"request-1\",\"answer\":\"답변\",\"sources\":[null]}",
                REPLY.replace("900001", "0"),
                REPLY.replace("\"documentVersion\":1", "\"documentVersion\":0"),
                REPLY.replace("\"chunkOrder\":0", "\"chunkOrder\":-1"),
                REPLY.replace("식대 규정", " ")
        );
    }

    @Test
    void rejectsEmptyResponse() {
        expectRequest().andRespond(withNoContent());
        assertEquals("INVALID_AI_RESPONSE", askFailure(client).getCode());
    }

    @Test
    void connectionFailureBecomesUnavailable() {
        expectRequest().andRespond(withException(new IOException("private network details")));
        ChatException error = askFailure(client);
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, error.getStatus());
        assertEquals("AI_UNAVAILABLE", error.getCode());
        assertFalse(error.getMessage().contains("private"));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void transportTimeoutBecomes504(boolean useJdkTimeout) {
        IOException timeout;
        if (useJdkTimeout) {
            timeout = new HttpTimeoutException("private timeout details");
        } else {
            timeout = new SocketTimeoutException("private timeout details");
        }
        expectRequest().andRespond(withException(timeout));
        ChatException error = askFailure(client);
        assertEquals(HttpStatus.GATEWAY_TIMEOUT, error.getStatus());
        assertEquals("TIMEOUT", error.getCode());
        assertEquals(REQUEST_ID, error.getRequestId());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "short", "token with spaces", "한글토큰"})
    void invalidTokenStopsBeforeNetworkRequest(String token) {
        // 응답을 등록하지 않으므로 네트워크 요청이 발생하면 실패한다.
        ChatException error = askFailure(clientWithToken(token));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, error.getStatus());
        assertEquals("AI_UNAVAILABLE", error.getCode());
        assertEquals(REQUEST_ID, error.getRequestId());
    }

    private AiChatClient clientWithToken(String token) {
        AiChatClient target = new AiChatClient(BASE_URL, token, 120);
        // 운영 코드를 바꾸지 않고 테스트용 HTTP 통신 도구로 교체한다.
        ReflectionTestUtils.setField(target, "restClient", mockTransport);
        return target;
    }

    private ResponseActions expectRequest() {
        return server.expect(requestTo(BASE_URL + "/api/v1/chat"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("X-AI-Service-Token", TOKEN))
                .andExpect(content().contentType(MediaType.APPLICATION_JSON));
    }

    private ChatException askFailure(AiChatClient target) {
        return assertThrows(ChatException.class, new Executable() {
            @Override
            public void execute() {
                target.ask(request);
            }
        });
    }
}
