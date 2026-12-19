package com.needle.backend.domain.document;

import com.needle.backend.domain.document.dto.DocumentIndexRequest;
import com.needle.backend.domain.user.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class DocumentIndexStateService {
    private final DocumentRepository documents;
    private final UserRepository users;

    // 문서 상태를 변경하는 동안만 짧게 DB 잠금을 유지한다.
    @Transactional
    public DocumentIndexRequest begin(Long id, Long userId) {
        Optional<User> actor = users.findById(userId);
        if (actor.isEmpty() || actor.get().getStatus() != AccountStatus.ACTIVE) {
            throw new DocumentException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "다시 로그인해주세요.");
        }
        Role role = actor.get().getRole();
        if (role != Role.MANAGER && role != Role.ADMIN) {
            throw new DocumentException(HttpStatus.FORBIDDEN, "INDEX_FORBIDDEN", "매니저와 관리자만 처리할 수 있습니다.");
        }
        Optional<Document> found = documents.findByIdForUpdate(id);
        if (found.isEmpty()) {
            throw new DocumentException(HttpStatus.NOT_FOUND, "DOCUMENT_NOT_FOUND", "문서를 찾을 수 없습니다.");
        }
        Document document = found.get();
        DocumentPolicy.requireManage(document, actor.get());
        if (document.getIndexStatus() == IndexStatus.COMPLETED) return null;
        Instant now = Instant.now();
        if (document.getIndexStatus() == IndexStatus.PROCESSING && document.getIndexStartedAt() != null
                && document.getIndexStartedAt().isAfter(now.minusSeconds(900))) {
            throw new DocumentException(HttpStatus.CONFLICT, "INDEX_PROCESSING", "이미 검색 준비 중입니다.");
        }
        String attempt = UUID.randomUUID().toString();
        document.startIndexing(attempt, now);
        return new DocumentIndexRequest(id, document.getDocumentVersion(), document.getFilename(),
                document.getContent(), attempt);
    }

    // 이전 요청의 늦은 응답이 새 요청의 상태를 덮어쓰지 못하게 한다.
    @Transactional
    public boolean finish(DocumentIndexRequest request, IndexStatus status, String code) {
        return documents.finishIndexing(request.documentId(), request.documentVersion(), request.requestId(), status, code);
    }
}
