package com.needle.backend;

import com.needle.backend.domain.document.*;
import com.needle.backend.domain.document.dto.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.*;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.net.http.HttpTimeoutException;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class AiDocumentClientTests {
    private final DocumentIndexRequest request = new DocumentIndexRequest(1L, 1, "guide.txt", "본문", "request-1");
    private AiDocumentClient client;
    private MockRestServiceServer server;

    @BeforeEach
    void setup() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://ai.test");
        server = MockRestServiceServer.bindTo(builder).build();
        client = new AiDocumentClient("http://ai.test", "x".repeat(32), 870);
        ReflectionTestUtils.setField(client, "restClient", builder.build());
    }

    @AfterEach void verify() { server.verify(); }

    @Test
    void postsDocumentAndAcceptsCorrelatedReply() {
        server.expect(requestTo("http://ai.test/api/v1/documents/index"))
                .andExpect(method(HttpMethod.POST)).andExpect(header("X-AI-Service-Token", "x".repeat(32)))
                .andExpect(jsonPath("$.documentId").value(1)).andExpect(jsonPath("$.content").value("본문"))
                .andRespond(withSuccess("{\"requestId\":\"request-1\",\"documentId\":1,\"documentVersion\":1,\"chunkCount\":2}", MediaType.APPLICATION_JSON));
        assertEquals(2, client.index(request).chunkCount());
    }

    @Test
    void rejectsWrongVersionOrDocument() {
        server.expect(anything()).andRespond(withSuccess(
                "{\"requestId\":\"request-1\",\"documentId\":99,\"documentVersion\":1,\"chunkCount\":2}", MediaType.APPLICATION_JSON));
        assertEquals("INVALID_INDEX_RESPONSE", fail().getCode());
    }

    @ParameterizedTest
    @CsvSource({"409,INDEX_CONTENT_CONFLICT", "429,INDEX_BUSY", "503,INDEX_UNAVAILABLE", "504,INDEX_TIMEOUT", "500,INDEX_FAILED"})
    void convertsErrorsWithoutLeakingUpstreamBody(int status, String code) {
        server.expect(anything()).andRespond(withStatus(HttpStatus.valueOf(status)).body("private failure"));
        DocumentException error = fail();
        assertEquals(code, error.getCode());
        assertFalse(error.getMessage().contains("private"));
    }

    @Test
    void timeoutDoesNotTriggerAutomaticRetry() {
        server.expect(anything()).andRespond(withException(new HttpTimeoutException("private timeout")));
        assertEquals("INDEX_TIMEOUT", fail().getCode());
    }

    private DocumentException fail() {
        return assertThrows(DocumentException.class, new Executable() {
            @Override public void execute() { client.index(request); }
        });
    }
}
