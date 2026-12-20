package com.needle.backend.domain.document;

import com.needle.backend.domain.document.dto.DocumentListItem;
import com.needle.backend.domain.document.dto.VersionSummary;
import com.needle.backend.global.PageResponse;

import com.needle.backend.domain.document.dto.DocumentResponse;
import com.needle.backend.domain.document.dto.DocumentAccessRequest;
import jakarta.validation.Valid;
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
    private final DocumentIndexService indexService;

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public DocumentResponse upload(@RequestPart("file") MultipartFile file,
            @AuthenticationPrincipal SessionUser sessionUser,
            @RequestParam(required = false) DocumentVisibility visibility,
            @RequestParam(required = false) Long departmentId) {
        if (sessionUser == null) {
            throw new DocumentException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "다시 로그인해주세요.");
        }
        DocumentResponse saved = documentService.upload(file, sessionUser.id(), visibility, departmentId);
        return saved;
    }

    @ResponseStatus(HttpStatus.ACCEPTED)
    @PostMapping("/{id}/index")
    public DocumentResponse index(@PathVariable Long id, @AuthenticationPrincipal SessionUser sessionUser) {
        if (sessionUser == null) {
            throw new DocumentException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "다시 로그인해주세요.");
        }
        return indexService.index(id, sessionUser.id());
    }

    @GetMapping
    public PageResponse<DocumentListItem> findAll(
            @AuthenticationPrincipal SessionUser sessionUser, @RequestParam(defaultValue="0") int page,
            @RequestParam(defaultValue="20") int size,@RequestParam(defaultValue="") String q) {
        return documentService.page(sessionUser.id(),page,size,q);
    }

    @GetMapping("/{id}")
    public DocumentResponse findById(@PathVariable Long id, @AuthenticationPrincipal SessionUser sessionUser) {
        return documentService.findById(id, sessionUser.id());
    }

    @PutMapping(value = "/{id}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public DocumentResponse replace(@PathVariable Long id, @RequestParam int expectedVersion,
            @RequestPart("file") MultipartFile file, @AuthenticationPrincipal SessionUser sessionUser) {
        return documentService.replace(id, sessionUser.id(), expectedVersion, file);
    }

    @PatchMapping("/{id}/access")
    public DocumentResponse access(@PathVariable Long id, @Valid @RequestBody DocumentAccessRequest request,
            @AuthenticationPrincipal SessionUser sessionUser) {
        return documentService.changeAccess(id, sessionUser.id(), request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id, @RequestParam int expectedVersion,
            @AuthenticationPrincipal SessionUser sessionUser) {
        documentService.delete(id, sessionUser.id(), expectedVersion);
    }

    @GetMapping("/{id}/versions")
    public List<VersionSummary> versions(@PathVariable Long id,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,@AuthenticationPrincipal SessionUser user) {
        return documentService.history(id,user.id(),page,size);
    }
    @GetMapping("/{id}/versions/{version}/original")
    public org.springframework.http.ResponseEntity<byte[]> original(@PathVariable Long id,@PathVariable int version,
            @AuthenticationPrincipal SessionUser user) {
        DocumentService.OriginalFile file=documentService.original(id,user.id(),version);
        return org.springframework.http.ResponseEntity.ok().contentType(MediaType.APPLICATION_OCTET_STREAM)
            .header("X-Content-Type-Options","nosniff")
            .header("Content-Disposition",org.springframework.http.ContentDisposition.attachment().filename(file.filename(),java.nio.charset.StandardCharsets.UTF_8).build().toString())
            .body(file.bytes());
    }
    @PostMapping("/{id}/versions/{version}/restore")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public DocumentResponse restore(@PathVariable Long id,@PathVariable int version,@RequestParam int expectedVersion,
            @AuthenticationPrincipal SessionUser user) { return documentService.restore(id,user.id(),version,expectedVersion); }
}
