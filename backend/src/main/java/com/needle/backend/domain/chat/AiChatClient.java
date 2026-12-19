package com.needle.backend.domain.chat;

import com.needle.backend.domain.chat.dto.AiChatRequest;
import com.needle.backend.domain.chat.dto.ChatResponse;
import com.needle.backend.domain.chat.dto.ChatSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.net.SocketTimeoutException;
import java.net.http.HttpClient;
import java.net.http.HttpTimeoutException;
import java.time.Duration;

@Component
public class AiChatClient {

    private final RestClient restClient;
    private final String serviceToken;

    public AiChatClient(
            @Value("${ai.base-url:http://127.0.0.1:8000}")
            String baseUrl,

            @Value("${ai.service-token:}")
            String serviceToken,

            // 기존: @Value("${ai.timeout-seconds:120}")
            // AI 준비 600초 + 답변 240초보다 길고, 프론트 제한 900초보다 짧게 기다린다.
            @Value("${ai.timeout-seconds:870}")
            long timeoutSeconds
    ) {
        this.serviceToken = serviceToken;

        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();

        JdkClientHttpRequestFactory requestFactory =
                new JdkClientHttpRequestFactory(httpClient);

        requestFactory.setReadTimeout(Duration.ofSeconds(timeoutSeconds));

        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(requestFactory)
                .build();
    }

    public ChatResponse ask(AiChatRequest request) {
        if (!serviceToken.matches("[!-~]{32,256}")) {
            throw new ChatException(HttpStatus.SERVICE_UNAVAILABLE, "AI_UNAVAILABLE",
                    "AI 연결 설정이 준비되지 않았습니다.", request.requestId());
        }

        try {
            ChatResponse response = restClient.post()
                    .uri("/api/v1/chat")
                    .header("X-AI-Service-Token", serviceToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(ChatResponse.class);

            if (!isValidResponse(response, request)) {
                throw new ChatException(HttpStatus.BAD_GATEWAY, "INVALID_AI_RESPONSE",
                        "AI 답변을 정상적으로 받지 못했습니다.", request.requestId());
            }
            return response;
        } catch (RestClientResponseException exception) {
            throw convertHttpError(exception.getStatusCode().value(), request.requestId());
        } catch (ResourceAccessException exception) {
            if (isTimeout(exception)) {
                throw new ChatException(HttpStatus.GATEWAY_TIMEOUT, "TIMEOUT",
                        "AI 답변 시간이 초과되었습니다. 잠시 후 다시 시도해주세요.", request.requestId());
            }
            throw new ChatException(HttpStatus.SERVICE_UNAVAILABLE, "AI_UNAVAILABLE",
                    "AI 서버에 연결할 수 없습니다. 잠시 후 다시 시도해주세요.", request.requestId());
        } catch (RestClientException exception) {
            throw new ChatException(HttpStatus.BAD_GATEWAY, "INVALID_AI_RESPONSE",
                    "AI 답변을 정상적으로 받지 못했습니다.", request.requestId());
        }
    }

    private boolean isValidResponse(ChatResponse response, AiChatRequest request) {
        if (response == null || !request.requestId().equals(response.requestId())
                || response.answer() == null || response.answer().isBlank()
                || response.sources() == null || response.sources().size() > 5) {
            return false;
        }
        for (ChatSource source : response.sources()) {
            if (source == null || source.documentId() == null || source.documentId() <= 0
                    || source.documentVersion() == null || source.documentVersion() <= 0
                    || source.chunkOrder() == null || source.chunkOrder() < 0
                    || source.chunkText() == null || source.chunkText().isBlank()
                    || source.sourceLocation() == null || source.sourceLocation().isBlank()) {
                return false;
            }
            if (request.allowedDocuments() != null) {
                boolean allowed = false;
                for (var reference : request.allowedDocuments()) {
                    if (reference.documentId().equals(source.documentId())
                            && reference.documentVersion() == source.documentVersion()) {
                        allowed = true;
                        break;
                    }
                }
                if (!allowed) return false;
            }
        }
        return true;
    }

    private ChatException convertHttpError(int status, String requestId) {
        if (status == 429) {
            return new ChatException(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_REQUESTS",
                    "AI 요청이 많습니다. 잠시 후 다시 시도해주세요.", requestId);
        }
        if (status == 504) {
            return new ChatException(HttpStatus.GATEWAY_TIMEOUT, "TIMEOUT",
                    "AI 답변 시간이 초과되었습니다. 잠시 후 다시 시도해주세요.", requestId);
        }
        if (status == 401 || status == 403 || status == 404 || status == 503) {
            return new ChatException(HttpStatus.SERVICE_UNAVAILABLE, "AI_UNAVAILABLE",
                    "AI 서비스를 이용할 수 없습니다. 잠시 후 다시 시도해주세요.", requestId);
        }
        return new ChatException(HttpStatus.BAD_GATEWAY, "AI_ERROR",
                "AI 답변 처리 중 문제가 발생했습니다.", requestId);
    }

    private boolean isTimeout(Throwable exception) {
        Throwable cause = exception;
        while (cause != null) {
            if (cause instanceof HttpTimeoutException || cause instanceof SocketTimeoutException) {
                return true;
            }
            if (cause == cause.getCause()) {
                break;
            }
            cause = cause.getCause();
        }
        return false;
    }
}
