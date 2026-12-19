package com.needle.backend.domain.document;

import com.needle.backend.domain.document.dto.DocumentIndexRequest;
import com.needle.backend.domain.document.dto.DocumentResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class DocumentIndexService {
    private final DocumentIndexStateService state;
    private final AiDocumentClient client;
    private final DocumentService documents;

    // AI 대기 중에는 백엔드 DB 트랜잭션을 유지하지 않는다.
    public DocumentResponse index(Long id, Long userId) {
        DocumentIndexRequest request = state.begin(id, userId);
        if (request == null) return documents.findById(id, userId);
        try {
            client.index(request);
            if (!state.finish(request, IndexStatus.COMPLETED, null)) {
                throw new DocumentException(HttpStatus.CONFLICT, "INDEX_STALE_RESULT", "새 처리 요청이 있어 상태를 다시 확인해주세요.");
            }
        } catch (DocumentException exception) {
            state.finish(request, IndexStatus.FAILED, exception.getCode());
            throw exception;
        } catch (RuntimeException exception) {
            state.finish(request, IndexStatus.FAILED, "INDEX_FAILED");
            throw new DocumentException(HttpStatus.BAD_GATEWAY, "INDEX_FAILED", "문서 검색 준비에 실패했습니다.");
        }
        return documents.findById(id, userId);
    }
}
