package com.needle.backend.domain.document.dto;

import com.needle.backend.domain.document.Document;
import com.needle.backend.domain.document.IndexStatus;
import com.needle.backend.domain.document.DocumentVisibility;

public record DocumentResponse(Long id, String filename, String content,
                               int documentVersion, IndexStatus indexStatus, String indexErrorCode,
                               DocumentVisibility visibility, Long departmentId, boolean canManage) {
    public DocumentResponse(Long id, String filename, String content) {
        this(id, filename, content, 1, IndexStatus.PENDING, null);
    }

    public DocumentResponse(Long id, String filename, String content, int version, IndexStatus status, String code) {
        this(id, filename, content, version, status, code, DocumentVisibility.COMPANY, null, false);
    }

    public static DocumentResponse from(Document document) {
        return from(document, false);
    }

    public static DocumentResponse from(Document document, boolean canManage) {
        return new DocumentResponse(document.getId(), document.getFilename(), document.getContent(),
                document.getDocumentVersion(), document.getIndexStatus(), document.getIndexErrorCode(),
                document.getVisibility(), document.getDepartmentId(), canManage);
    }
}
