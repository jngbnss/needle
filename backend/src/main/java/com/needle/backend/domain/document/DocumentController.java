package com.needle.backend.domain.document;

import com.needle.backend.domain.document.dto.DocumentResponse;
import com.needle.backend.domain.user.dto.SessionUser;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@RestController
@RequestMapping("/api/documents")
@RequiredArgsConstructor
public class DocumentController {
    private final DocumentService documentService;

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public DocumentResponse upload(@RequestPart("file") MultipartFile file,
            @AuthenticationPrincipal SessionUser sessionUser) {
        if (sessionUser == null) {
            throw new DocumentException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "다시 로그인해주세요.");
        }
        return documentService.upload(file, sessionUser.id());
    }

    @GetMapping
    public List<DocumentResponse> findAll() {
        return documentService.findAll();
    }

    @GetMapping("/{id}")
    public DocumentResponse findById(@PathVariable Long id) {
        return documentService.findById(id);
    }
}
