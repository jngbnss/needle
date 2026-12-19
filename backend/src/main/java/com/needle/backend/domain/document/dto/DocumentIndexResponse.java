package com.needle.backend.domain.document.dto;

public record DocumentIndexResponse(String requestId, Long documentId,
                                    Integer documentVersion, Integer chunkCount) {
}
