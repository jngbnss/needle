package com.needle.backend;

import com.needle.backend.config.SecurityConfig;
import com.needle.backend.domain.document.*;
import com.needle.backend.domain.document.dto.DocumentResponse;
import com.needle.backend.domain.user.*;
import com.needle.backend.domain.user.dto.SessionUser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(DocumentController.class)
@Import(SecurityConfig.class)
class DocumentControllerTests {
    @Autowired MockMvc mvc;
    @MockitoBean DocumentService documentService;
    @MockitoBean DocumentIndexService indexService;
    @MockitoBean AuthService authService;

    @ParameterizedTest
    @EnumSource(value = Role.class, names = {"MANAGER", "ADMIN"})
    void uploadReturns201AndUsesSessionUserInsteadOfClientId(Role role) throws Exception {
        MockMultipartFile file = file();
        when(indexService.index(1L, 7L)).thenReturn(new DocumentResponse(1L, "guide.txt", "본문"));
        when(documentService.upload(any(), eq(7L), isNull(), isNull())).thenReturn(new DocumentResponse(1L, "guide.txt", "본문"));
        mvc.perform(multipart("/api/documents").file(file).param("userId", "99")
                        .session(session(role)).with(csrf()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.filename").value("guide.txt"))
                .andExpect(jsonPath("$.content").value("본문"))
                .andExpect(jsonPath("$.uploadedBy").doesNotExist());
        verify(documentService).upload(file, 7L, null, null);
    }

    @Test
    void employeeCannotUploadButCanRead() throws Exception {
        MockHttpSession session = session(Role.EMPLOYEE);
        mvc.perform(multipart("/api/documents").file(file()).session(session).with(csrf()))
                .andExpect(status().isForbidden());
        verifyNoInteractions(documentService);
        when(documentService.page(7L,0,20,"")).thenReturn(new com.needle.backend.global.PageResponse<>(List.of(),0,20,0));
        mvc.perform(get("/api/documents").session(session))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
    }

    @Test
    void anonymousCannotReadOrUpload() throws Exception {
        mvc.perform(get("/api/documents")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/documents/1")).andExpect(status().isUnauthorized());
        mvc.perform(multipart("/api/documents").file(file()).with(csrf()))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(documentService);
    }

    @Test
    void uploadRequiresCsrfAndFilePart() throws Exception {
        MockHttpSession session = session(Role.ADMIN);
        mvc.perform(multipart("/api/documents").file(file()).session(session))
                .andExpect(status().isForbidden());
        mvc.perform(multipart("/api/documents").session(session).with(csrf()))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(documentService);
    }

    @Test
    void revokedRoleCannotUseOldAdminSessionToUpload() throws Exception {
        MockHttpSession session = session(Role.ADMIN);
        User employee = mock(User.class);
        when(employee.getRole()).thenReturn(Role.EMPLOYEE);
        when(authService.findActiveUserById(7L)).thenReturn(Optional.of(employee));
        mvc.perform(multipart("/api/documents").file(file()).session(session).with(csrf()))
                .andExpect(status().isForbidden());
        verifyNoInteractions(documentService);
    }

    @Test
    void revokedApprovalInvalidatesSessionAndBlocksRead() throws Exception {
        MockHttpSession session = session(Role.ADMIN);
        when(authService.findActiveUserById(7L)).thenReturn(Optional.empty());
        mvc.perform(get("/api/documents").session(session)).andExpect(status().isUnauthorized());
        assertTrue(session.isInvalid());
        verifyNoInteractions(documentService);
    }

    @Test
    void listAndDetailReturnFrontendContract() throws Exception {
        MockHttpSession session = session(Role.EMPLOYEE);
        DocumentResponse response = new DocumentResponse(1L, "guide.txt", "전체 본문");
        when(documentService.page(7L,0,20,"")).thenReturn(new com.needle.backend.global.PageResponse<>(List.of(new com.needle.backend.domain.document.dto.DocumentListItem(1L,"guide.txt","미리보기",1,IndexStatus.PENDING,null,DocumentVisibility.COMPANY,null,false)),0,20,1));
        when(documentService.findById(1L, 7L)).thenReturn(response);
        mvc.perform(get("/api/documents").session(session))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].filename").value("guide.txt"));
        mvc.perform(get("/api/documents/1").session(session))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content").value("전체 본문"));
    }

    @Test
    void missingDocumentHasStructured404AndRequestId() throws Exception {
        when(documentService.findById(99L, 7L)).thenThrow(new DocumentException(
                HttpStatus.NOT_FOUND, "DOCUMENT_NOT_FOUND", "문서를 찾을 수 없습니다."));
        mvc.perform(get("/api/documents/99").session(session(Role.EMPLOYEE)))
                .andExpect(status().isNotFound())
                .andExpect(header().exists("X-Request-ID"))
                .andExpect(jsonPath("$.error.code").value("DOCUMENT_NOT_FOUND"));
    }

    @Test
    void invalidAndOversizedFilesReturnSafeErrors() throws Exception {
        MockHttpSession session = session(Role.ADMIN);
        when(documentService.upload(any(), eq(7L), isNull(), isNull())).thenThrow(new DocumentException(
                HttpStatus.BAD_REQUEST, "INVALID_DOCUMENT_FILE", "UTF-8 파일을 선택해주세요."));
        mvc.perform(multipart("/api/documents").file(file()).session(session).with(csrf()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_DOCUMENT_FILE"));
        when(documentService.upload(any(), eq(7L), isNull(), isNull())).thenThrow(new DocumentException(
                HttpStatus.PAYLOAD_TOO_LARGE, "DOCUMENT_TOO_LARGE", "파일은 1MB 이하여야 합니다."));
        mvc.perform(multipart("/api/documents").file(file()).session(session).with(csrf()))
                .andExpect(status().isPayloadTooLarge());
    }

    @Test
    void indexRetryRequiresManagerRoleAndCsrf() throws Exception {
        mvc.perform(post("/api/documents/1/index").session(session(Role.EMPLOYEE)).with(csrf()))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/documents/1/index").session(session(Role.ADMIN)))
                .andExpect(status().isForbidden());
        verifyNoInteractions(indexService);
        when(indexService.index(1L, 7L)).thenReturn(new DocumentResponse(1L, "guide.txt", "본문", 1, IndexStatus.COMPLETED, null));
        mvc.perform(post("/api/documents/1/index").session(session(Role.ADMIN)).with(csrf()))
                .andExpect(status().isAccepted()).andExpect(jsonPath("$.indexStatus").value("COMPLETED"));
    }

    @Test
    void uploadReturnsPendingWithoutWaitingForAi() throws Exception {
        DocumentResponse saved = new DocumentResponse(1L, "guide.txt", "본문");
        when(documentService.upload(any(), eq(7L), isNull(), isNull())).thenReturn(saved);

        mvc.perform(multipart("/api/documents").file(file()).session(session(Role.ADMIN)).with(csrf()))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.indexStatus").value("PENDING"));
        verifyNoInteractions(indexService);
    }

    @Test
    void employeeCannotModifyAccessReplaceOrDelete() throws Exception {
        MockHttpSession employee = session(Role.EMPLOYEE);
        mvc.perform(delete("/api/documents/1").param("expectedVersion", "1").session(employee).with(csrf()))
                .andExpect(status().isForbidden());
        mvc.perform(patch("/api/documents/1/access").session(employee).with(csrf())
                        .contentType("application/json").content("{\"visibility\":\"COMPANY\",\"expectedVersion\":1}"))
                .andExpect(status().isForbidden());
        mvc.perform(multipart(org.springframework.http.HttpMethod.PUT, "/api/documents/1")
                        .file(file()).param("expectedVersion", "1").session(employee).with(csrf()))
                .andExpect(status().isForbidden());
        verifyNoInteractions(documentService, indexService);
    }

    @Test
    void deletingRequiresCsrfAndPassesVersionAndActor() throws Exception {
        MockHttpSession admin = session(Role.ADMIN);
        mvc.perform(delete("/api/documents/1").param("expectedVersion", "2").session(admin))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/documents/1").param("expectedVersion", "2").session(admin).with(csrf()))
                .andExpect(status().isNoContent());
        verify(documentService).delete(1L, 7L, 2);
    }

    private MockMultipartFile file() {
        return new MockMultipartFile("file", "guide.txt", "text/plain", "본문".getBytes(StandardCharsets.UTF_8));
    }

    private MockHttpSession session(Role role) {
        User user = mock(User.class);
        when(user.getRole()).thenReturn(role);
        when(authService.findActiveUserById(7L)).thenReturn(Optional.of(user));
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(new SessionUser(7L), null,
                List.of(new SimpleGrantedAuthority("ROLE_" + role.name()))));
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, context);
        return session;
    }
}
