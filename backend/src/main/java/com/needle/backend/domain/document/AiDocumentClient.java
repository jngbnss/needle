package com.needle.backend.domain.document;

import com.needle.backend.domain.document.dto.DocumentIndexRequest;
import com.needle.backend.domain.document.dto.DocumentIndexResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.*;

import java.net.SocketTimeoutException;
import java.net.http.HttpClient;
import java.net.http.HttpTimeoutException;
import java.time.Duration;

@Component
public class AiDocumentClient {
    private final RestClient restClient;
    private final String serviceToken;

    public AiDocumentClient(@Value("${ai.base-url:http://127.0.0.1:8000}") String baseUrl,
            @Value("${ai.service-token:}") String serviceToken,
            @Value("${ai.timeout-seconds:870}") long timeoutSeconds) {
        this.serviceToken = serviceToken;
        HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(Duration.ofSeconds(timeoutSeconds));
        restClient = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
    }

    public DocumentIndexResponse index(DocumentIndexRequest request) {
        if (!serviceToken.matches("[!-~]{32,256}")) {
            throw error(HttpStatus.SERVICE_UNAVAILABLE, "INDEX_UNAVAILABLE");
        }
        try {
            DocumentIndexResponse response = restClient.post().uri("/api/v1/documents/index")
                    .header("X-AI-Service-Token", serviceToken).contentType(MediaType.APPLICATION_JSON)
                    .body(request).retrieve().body(DocumentIndexResponse.class);
            if (response == null || !request.requestId().equals(response.requestId())
                    || !request.documentId().equals(response.documentId())
                    || response.documentVersion() == null || request.documentVersion() != response.documentVersion()
                    || response.chunkCount() == null || response.chunkCount() < 1) {
                throw error(HttpStatus.BAD_GATEWAY, "INVALID_INDEX_RESPONSE");
            }
            return response;
        } catch (RestClientResponseException exception) {
            int status = exception.getStatusCode().value();
            if (status == 409) throw error(HttpStatus.CONFLICT, "INDEX_CONTENT_CONFLICT");
            if (status == 429) throw error(HttpStatus.TOO_MANY_REQUESTS, "INDEX_BUSY");
            if (status == 504) throw error(HttpStatus.GATEWAY_TIMEOUT, "INDEX_TIMEOUT");
            if (status == 401 || status == 403 || status == 404 || status == 503) {
                throw error(HttpStatus.SERVICE_UNAVAILABLE, "INDEX_UNAVAILABLE");
            }
            throw error(HttpStatus.BAD_GATEWAY, "INDEX_FAILED");
        } catch (ResourceAccessException exception) {
            Throwable cause = exception;
            while (cause != null) {
                if (cause instanceof HttpTimeoutException || cause instanceof SocketTimeoutException) {
                    throw error(HttpStatus.GATEWAY_TIMEOUT, "INDEX_TIMEOUT");
                }
                if (cause == cause.getCause()) break;
                cause = cause.getCause();
            }
            throw error(HttpStatus.SERVICE_UNAVAILABLE, "INDEX_UNAVAILABLE");
        } catch (RestClientException exception) {
            throw error(HttpStatus.BAD_GATEWAY, "INVALID_INDEX_RESPONSE");
        }
    }

    public void purge(long id,String requestId) {
        if(!serviceToken.matches("[!-~]{32,256}")) throw error(HttpStatus.SERVICE_UNAVAILABLE,"INDEX_UNAVAILABLE");
        try {
            java.util.Map<?,?> result=restClient.post().uri("/api/v1/documents/purge")
                .header("X-AI-Service-Token",serviceToken).contentType(MediaType.APPLICATION_JSON)
                .body(java.util.Map.of("documentId",id,"requestId",requestId)).retrieve().body(java.util.Map.class);
            if(result==null || !requestId.equals(result.get("requestId")) || !(result.get("documentId") instanceof Number)
                    || ((Number)result.get("documentId")).longValue()!=id) throw error(HttpStatus.BAD_GATEWAY,"INVALID_INDEX_RESPONSE");
        } catch(RestClientException exception) { throw error(HttpStatus.SERVICE_UNAVAILABLE,"PURGE_UNAVAILABLE"); }
    }

    private DocumentException error(HttpStatus status, String code) {
        return new DocumentException(status, code, "문서 검색 준비를 완료하지 못했습니다. 상태를 확인하고 다시 시도해주세요.");
    }
}
