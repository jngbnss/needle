package com.needle.backend;

import com.needle.backend.domain.document.*;
import com.needle.backend.domain.document.dto.DocumentResponse;
import com.needle.backend.domain.user.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import com.needle.backend.domain.department.Department;
import com.needle.backend.domain.department.DepartmentRepository;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DocumentServiceTests {
    private final DocumentRepository documents = mock(DocumentRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final DepartmentRepository departments = mock(DepartmentRepository.class);
    @BeforeEach void setup() { activeUser(Role.ADMIN); }
    private final DocumentService service = new DocumentService(documents, users, new DocumentFileValidator(), departments);

    @ParameterizedTest
    @EnumSource(value = Role.class, names = {"MANAGER", "ADMIN"})
    void managerAndAdminCanSaveDocumentWithActualUploader(Role role) {
        User user = activeUser(role);
        DocumentResponse response = service.upload(file("guide.txt", "문서 본문"), 7L);
        ArgumentCaptor<Document> saved = ArgumentCaptor.forClass(Document.class);
        verify(documents).save(saved.capture());
        assertSame(user, saved.getValue().getUploadedBy());
        assertEquals("guide.txt", response.filename());
        assertEquals("문서 본문", response.content());
        assertNotNull(saved.getValue().getCreatedAt());
    }

    @Test
    void employeeCannotUpload() {
        activeUser(Role.EMPLOYEE);
        assertEquals(HttpStatus.FORBIDDEN, uploadFailure(file("guide.txt", "본문")).getStatus());
        verifyNoInteractions(documents);
    }

    @Test
    void missingAndPendingMemberCannotUpload() {
        when(users.findById(7L)).thenReturn(Optional.empty());
        assertEquals(HttpStatus.UNAUTHORIZED, uploadFailure(file("guide.txt", "본문")).getStatus());
        User user = activeUser(Role.ADMIN);
        when(user.getStatus()).thenReturn(AccountStatus.PENDING);
        assertEquals(HttpStatus.UNAUTHORIZED, uploadFailure(file("guide.txt", "본문")).getStatus());
        verifyNoInteractions(documents);
    }

    @Test
    void badFileIsNotSaved() {
        activeUser(Role.ADMIN);
        assertEquals(HttpStatus.BAD_REQUEST, uploadFailure(file("guide.pdf", "본문")).getStatus());
        verifyNoInteractions(documents);
    }

    @Test
    void returnsListAndEmptyList() {
        Document document = new Document("guide.txt", "본문", mock(User.class));
        ReflectionTestUtils.setField(document, "id", 1L);
        when(documents.findVisible(true, null)).thenReturn(List.of(document)).thenReturn(List.of());
        assertEquals(List.of(DocumentResponse.from(document, true)), service.findAll(7L));
        assertTrue(service.findAll(7L).isEmpty());
    }

    @Test
    void findsDocumentById() {
        Document document = new Document("guide.txt", "전체 본문", mock(User.class));
        ReflectionTestUtils.setField(document, "id", 1L);
        when(documents.findById(1L)).thenReturn(Optional.of(document));
        assertEquals(DocumentResponse.from(document, true), service.findById(1L, 7L));
    }

    @Test
    void missingDocumentIs404() {
        when(documents.findById(99L)).thenReturn(Optional.empty());
        DocumentException error = assertThrows(DocumentException.class, new Executable() {
            @Override
            public void execute() {
                service.findById(99L, 7L);
            }
        });
        assertEquals(HttpStatus.NOT_FOUND, error.getStatus());
        assertEquals("DOCUMENT_NOT_FOUND", error.getCode());
    }

    private User activeUser(Role role) {
        User user = mock(User.class);
        when(user.getRole()).thenReturn(role);
        if (role == Role.MANAGER) {
            Department department = new Department("개발팀");
            ReflectionTestUtils.setField(department, "id", 10L);
            when(user.getDepartment()).thenReturn(department);
            when(departments.findById(10L)).thenReturn(Optional.of(department));
        }
        when(user.getStatus()).thenReturn(AccountStatus.ACTIVE);
        when(users.findById(7L)).thenReturn(Optional.of(user));
        return user;
    }

    private MockMultipartFile file(String name, String content) {
        return new MockMultipartFile("file", name, "text/plain", content.getBytes(StandardCharsets.UTF_8));
    }

    private DocumentException uploadFailure(MockMultipartFile file) {
        return assertThrows(DocumentException.class, new Executable() {
            @Override
            public void execute() {
                service.upload(file, 7L);
            }
        });
    }
}
