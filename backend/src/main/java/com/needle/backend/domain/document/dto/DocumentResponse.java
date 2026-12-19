package com.needle.backend.domain.document.dto;

import com.needle.backend.domain.document.Document;
import com.needle.backend.domain.document.IndexStatus;

public record DocumentResponse(Long id, String filename, String content,
                               int documentVersion, IndexStatus indexStatus, String indexErrorCode) {
    public DocumentResponse(Long id, String filename, String content) {
        this(id, filename, content, 1, IndexStatus.PENDING, null);
    }

    public static DocumentResponse from(Document document) {
        return new DocumentResponse(document.getId(), document.getFilename(), document.getContent(),
                document.getDocumentVersion(), document.getIndexStatus(), document.getIndexErrorCode());
    }
}
