package com.needle.backend.domain.document.dto;

public record DocumentIndexRequest(Long documentId, int documentVersion,
                                   String filename, String content, String requestId) {
    @Override
    public String toString() {
        return "DocumentIndexRequest[documentId=" + documentId + ", content hidden]";
    }
}
