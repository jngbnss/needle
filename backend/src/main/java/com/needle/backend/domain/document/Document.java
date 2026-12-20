package com.needle.backend.domain.document;

import com.needle.backend.domain.user.User;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Entity
@Table(name = "documents", schema = "backend")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Document {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 255)
    private String filename;

    @Column(nullable = false, columnDefinition = "text")
    private String content;

    @Column(name="original_file",columnDefinition="bytea")
    private byte[] originalFile;

    public void setOriginalFile(byte[] originalFile) { this.originalFile=originalFile.clone(); }

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "uploaded_by", nullable = false)
    private User uploadedBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    // AI 검색 준비 상태
    @Enumerated(EnumType.STRING)
    @Column(name = "index_status", nullable = false, length = 20)
    private IndexStatus indexStatus;

    // AI에 전달할 문서 내용의 버전
    @Column(name = "document_version", nullable = false)
    private int documentVersion;

    @Column(name = "index_attempt", length = 36)
    private String indexAttempt;

    @Column(name = "index_started_at")
    private Instant indexStartedAt;

    @Column(name = "index_error_code", length = 64)
    private String indexErrorCode;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private DocumentVisibility visibility = DocumentVisibility.COMPANY;

    @Column(name = "department_id")
    private Long departmentId;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public void setInitialScope(DocumentVisibility visibility, Long departmentId) {
        this.visibility = visibility;
        this.departmentId = departmentId;
    }

    public void revise(String filename, String content, DocumentVisibility visibility, Long departmentId) {
        advanceVersion();
        this.filename = filename;
        this.content = content;
        this.visibility = visibility;
        this.departmentId = departmentId;
        this.updatedAt = Instant.now();
    }

    public void softDelete() {
        advanceVersion();
        deletedAt = Instant.now();
        updatedAt = deletedAt;
        indexStatus = IndexStatus.FAILED;
        indexErrorCode = "DOCUMENT_DELETED";
    }

    private void advanceVersion() {
        if (documentVersion == Integer.MAX_VALUE) {
            throw new DocumentException(org.springframework.http.HttpStatus.CONFLICT, "DOCUMENT_VERSION_LIMIT", "문서 버전 한도에 도달했습니다.");
        }
        documentVersion++;
        indexStatus = IndexStatus.PENDING;
        indexAttempt = null;
        indexStartedAt = null;
        indexErrorCode = null;
    }

    public void markPending() {
        if(indexStatus!=IndexStatus.PROCESSING && indexStatus!=IndexStatus.COMPLETED) {
            indexStatus=IndexStatus.PENDING; indexErrorCode=null;
        }
    }

    public void startIndexing(String attempt, Instant startedAt) {
        indexStatus = IndexStatus.PROCESSING;
        indexAttempt = attempt;
        indexStartedAt = startedAt;
        indexErrorCode = null;
    }

    public Document(String filename, String content, User uploadedBy) {
        this.filename = filename;
        this.content = content;
        this.uploadedBy = uploadedBy;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
        this.indexStatus = IndexStatus.PENDING;
        this.documentVersion = 1;
    }
}
