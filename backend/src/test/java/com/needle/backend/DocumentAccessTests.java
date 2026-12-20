package com.needle.backend;

import com.needle.backend.domain.document.*;
import com.needle.backend.domain.document.dto.DocumentAccessRequest;
import com.needle.backend.domain.department.*;
import com.needle.backend.domain.user.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.function.Executable;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DocumentAccessTests {
    private final DocumentRepository documents = mock(DocumentRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final DepartmentRepository departments = mock(DepartmentRepository.class);
    private final DocumentService service = new DocumentService(documents, users, new DocumentFileValidator(), departments);
    private Document document;

    @BeforeEach
    void setup() {
        Department first = department(10L, "개발팀");
        Department second = department(20L, "인사팀");
        actor(1L, Role.ADMIN, null);
        User manager = actor(2L, Role.MANAGER, first);
        actor(3L, Role.EMPLOYEE, first);
        actor(4L, Role.EMPLOYEE, second);
        actor(5L, Role.MANAGER, second);
        document = new Document("guide.txt", "이전 본문", manager);
        document.setInitialScope(DocumentVisibility.DEPARTMENT, 10L);
        ReflectionTestUtils.setField(document, "id", 100L);
        when(documents.findById(100L)).thenReturn(Optional.of(document));
        when(documents.findByIdForUpdate(100L)).thenReturn(Optional.of(document));
    }

    @Test
    void departmentReadAndManageAreDifferentPermissions() {
        assertFalse(service.findById(100L, 3L).canManage());
        assertTrue(service.findById(100L, 2L).canManage());
        assertTrue(service.findById(100L, 1L).canManage());
        assertEquals(HttpStatus.NOT_FOUND, failure(new Executable() {
            @Override public void execute() { service.findById(100L, 4L); }
        }).getStatus());
    }

    @Test
    void managersCannotManageAnotherDepartmentOrCompanyDocuments() {
        assertEquals(HttpStatus.NOT_FOUND, failure(new Executable() {
            @Override public void execute() { service.delete(100L, 5L, 1); }
        }).getStatus());
        document.setInitialScope(DocumentVisibility.COMPANY, null);
        assertFalse(service.findById(100L, 2L).canManage());
        assertEquals(HttpStatus.FORBIDDEN, failure(new Executable() {
            @Override public void execute() { service.delete(100L, 2L, 1); }
        }).getStatus());
    }

    @Test
    void replaceAdvancesVersionAndInvalidatesOldIndexAttempt() {
        document.startIndexing("old-attempt", java.time.Instant.now());
        var response = service.replace(100L, 2L, 1, file());
        assertEquals(2, response.documentVersion());
        assertEquals(IndexStatus.PENDING, response.indexStatus());
        assertNull(document.getIndexAttempt());
        assertEquals("새 본문", document.getContent());
        assertEquals(HttpStatus.CONFLICT, failure(new Executable() {
            @Override public void execute() { service.replace(100L, 2L, 1, file()); }
        }).getStatus());
    }

    @Test
    void accessChangeRechecksReadersAndInvalidatesSearchVersion() {
        service.changeAccess(100L, 1L, new DocumentAccessRequest(DocumentVisibility.DEPARTMENT, 20L, 1));
        assertEquals(2, document.getDocumentVersion());
        assertEquals(HttpStatus.NOT_FOUND, failure(new Executable() {
            @Override public void execute() { service.findById(100L, 3L); }
        }).getStatus());
        assertEquals("이전 본문", service.findById(100L, 4L).content());
        verify(documents).findByIdForUpdate(100L);
    }

    @Test
    void managerCannotPublishCompanyWideOrChooseAnotherDepartment() {
        assertEquals(HttpStatus.FORBIDDEN, failure(new Executable() {
            @Override public void execute() { service.upload(file(), 2L, DocumentVisibility.COMPANY, null); }
        }).getStatus());
        assertEquals(HttpStatus.FORBIDDEN, failure(new Executable() {
            @Override public void execute() { service.upload(file(), 2L, DocumentVisibility.DEPARTMENT, 20L); }
        }).getStatus());
        verify(documents, never()).save(any());
    }

    @Test
    void softDeleteHidesContentAndIncrementsVersion() {
        service.delete(100L, 2L, 1);
        assertNotNull(document.getDeletedAt());
        assertEquals(2, document.getDocumentVersion());
        assertEquals("이전 본문", document.getContent());
        assertEquals(HttpStatus.NOT_FOUND, failure(new Executable() {
            @Override public void execute() { service.findById(100L, 1L); }
        }).getStatus());
    }

    @Test
    void searchQueryUsesLatestActorDepartment() {
        service.searchReferences(3L);
        verify(documents).findVisibleCompleted(false, 10L);
        service.searchReferences(4L);
        verify(documents).findVisibleCompleted(false, 20L);
    }

    @Test
    void adminMustSpecifyConsistentScopeAndDepartment() {
        assertEquals(HttpStatus.BAD_REQUEST, failure(new Executable() {
            @Override public void execute() { service.upload(file(), 1L, DocumentVisibility.DEPARTMENT, null); }
        }).getStatus());
        assertEquals(HttpStatus.BAD_REQUEST, failure(new Executable() {
            @Override public void execute() { service.upload(file(), 1L, DocumentVisibility.COMPANY, 10L); }
        }).getStatus());
    }

    @Test
    void restoreKeepsCurrentScopeAndCreatesNewVersion() {
        when(documents.version(100L,1)).thenReturn(new Object[]{1,"old.txt","COMPANY",null,"복원 본문"});
        var response=service.restore(100L,2L,1,1);
        assertEquals(2,response.documentVersion());assertEquals("복원 본문",response.content());
        assertEquals(DocumentVisibility.DEPARTMENT,response.visibility());assertEquals(10L,response.departmentId());
        verify(documents).enqueue(document,"INDEX");
    }
    @Test
    void previousPrivateScopeCannotLeakThroughRestore() {
        when(documents.version(100L,1)).thenReturn(new Object[]{1,"private.txt","DEPARTMENT",20L,"비공개"});
        assertEquals(HttpStatus.NOT_FOUND,failure(new Executable(){public void execute(){service.restore(100L,2L,1,1);}}).getStatus());
        verify(documents,never()).enqueue(any(),any());
    }
    @Test
    void purgeRequiresAdminSoftDeletionAndCurrentVersion() {
        assertEquals(HttpStatus.CONFLICT,failure(new Executable(){public void execute(){service.purge(100L,1L,1);}}).getStatus());
        service.delete(100L,1L,1);
        assertEquals(HttpStatus.FORBIDDEN,failure(new Executable(){public void execute(){service.purge(100L,2L,2);}}).getStatus());
        assertEquals(HttpStatus.CONFLICT,failure(new Executable(){public void execute(){service.purge(100L,1L,1);}}).getStatus());
        service.purge(100L,1L,2);verify(documents).enqueue(document,"PURGE");
    }

    @Test
    void originalDownloadAndRestorePreserveExactBytes() {
        byte[] original=new byte[]{80,75,3,4,5};
        when(documents.version(100L,1)).thenReturn(new Object[]{1,"old.docx","COMPANY",null,"원문",original});
        assertArrayEquals(original,service.original(100L,2L,1).bytes());
        service.restore(100L,2L,1,1);assertArrayEquals(original,document.getOriginalFile());
    }

    private Department department(Long id, String name) {
        Department department = new Department(name);
        ReflectionTestUtils.setField(department, "id", id);
        when(departments.findById(id)).thenReturn(Optional.of(department));
        return department;
    }

    private User actor(Long id, Role role, Department department) {
        User user = mock(User.class);
        when(user.getRole()).thenReturn(role);
        when(user.getStatus()).thenReturn(AccountStatus.ACTIVE);
        when(user.getDepartment()).thenReturn(department);
        when(users.findById(id)).thenReturn(Optional.of(user));
        return user;
    }

    private MockMultipartFile file() {
        return new MockMultipartFile("file", "new.txt", "text/plain", "새 본문".getBytes(StandardCharsets.UTF_8));
    }

    private DocumentException failure(Executable executable) {
        return assertThrows(DocumentException.class, executable);
    }
}
