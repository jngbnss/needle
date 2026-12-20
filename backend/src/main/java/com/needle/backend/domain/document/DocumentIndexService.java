package com.needle.backend.domain.document;
import com.needle.backend.domain.document.dto.DocumentResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
@Service @RequiredArgsConstructor
public class DocumentIndexService {
 private final DocumentService documents;
 // AI를 HTTP 요청에서 기다리지 않고 문서 저장과 같은 DB 작업 목록에 등록한다.
 public DocumentResponse index(Long id,Long userId) { return documents.requestIndex(id,userId); }
}
