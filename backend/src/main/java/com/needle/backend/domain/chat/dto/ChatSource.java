package com.needle.backend.domain.chat.dto;

public record ChatSource(
        Long documentId,
        Integer documentVersion,
        Integer chunkOrder,
        String chunkText,
        String sourceLocation
) {
}