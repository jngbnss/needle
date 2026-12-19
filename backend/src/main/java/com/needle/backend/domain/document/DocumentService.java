package com.needle.backend.domain.document;

import com.needle.backend.domain.document.dto.DocumentResponse;
import com.needle.backend.domain.document.dto.ValidatedDocument;
import com.needle.backend.domain.user.AccountStatus;
import com.needle.backend.domain.user.Role;
import com.needle.backend.domain.user.User;
import com.needle.backend.domain.user.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DocumentService {
    private final DocumentRepository documentRepository;
    private final UserRepository userRepository;
    private final DocumentFileValidator fileValidator;

    @Transactional
    public DocumentResponse upload(MultipartFile file, Long userId) {
        Optional<User> result = userRepository.findById(userId);
        if (result.isEmpty() || result.get().getStatus() != AccountStatus.ACTIVE) {
            throw new DocumentException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "다시 로그인해주세요.");
        }
        User user = result.get();
        if (user.getRole() != Role.MANAGER && user.getRole() != Role.ADMIN) {
            throw new DocumentException(HttpStatus.FORBIDDEN, "DOCUMENT_UPLOAD_FORBIDDEN",
                    "매니저와 관리자만 문서를 등록할 수 있습니다.");
        }
        ValidatedDocument validated = fileValidator.validate(file);
        Document document = new Document(validated.filename(), validated.content(), user);
        documentRepository.save(document);
        return new DocumentResponse(document.getId(), document.getFilename(), document.getContent());
    }

    public List<DocumentResponse> findAll() {
        List<DocumentResponse> responses = new ArrayList<>();
        for (Document document : documentRepository.findAll()) {
            responses.add(new DocumentResponse(document.getId(), document.getFilename(), document.getContent()));
        }
        return responses;
    }

    public DocumentResponse findById(Long id) {
        Optional<Document> result = documentRepository.findById(id);
        if (result.isEmpty()) {
            throw new DocumentException(HttpStatus.NOT_FOUND, "DOCUMENT_NOT_FOUND", "문서를 찾을 수 없습니다.");
        }
        Document document = result.get();
        return new DocumentResponse(document.getId(), document.getFilename(), document.getContent());
    }
}
