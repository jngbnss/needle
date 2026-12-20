package com.needle.backend.domain.document;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import com.needle.backend.domain.user.dto.SessionUser;
@RestController @RequestMapping("/api/admin/documents") @RequiredArgsConstructor
public class AdminDocumentController {
 private final DocumentService documents;
 @GetMapping("/{id}/purge-status")
 public java.util.Map<String,Object> status(@PathVariable Long id,@AuthenticationPrincipal SessionUser user) {
  return documents.purgeStatus(id,user.id());
 }
 @PostMapping("/{id}/purge") @ResponseStatus(HttpStatus.ACCEPTED)
 public void purge(@PathVariable Long id,@RequestParam int expectedVersion,@AuthenticationPrincipal SessionUser user) {
  documents.purge(id,user.id(),expectedVersion);
 }
}
