package com.needle.backend;

import com.needle.backend.domain.document.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

// PostgreSQL 테스트 환경이 있는 CI에서 실제 V5·행 잠금·조건부 상태 변경을 검증한다.
@SpringBootTest
@EnabledIfEnvironmentVariable(named = "BACKEND_DB_URL", matches = ".+")
class DocumentIndexPersistenceTests {
    @Autowired JdbcTemplate jdbc;
    @Autowired DocumentIndexStateService state;
    @Autowired DocumentRepository documents;
    @Autowired DocumentService documentService;
    private Long userId;
    private Long documentId;

    @BeforeEach
    void setup() {
        userId = jdbc.queryForObject("INSERT INTO backend.users(name,email,password_hash,role,status) "
                        + "VALUES ('index tester',?,'unused','ADMIN','ACTIVE') RETURNING id", Long.class,
                "index-" + UUID.randomUUID() + "@example.test");
        documentId = jdbc.queryForObject("INSERT INTO backend.documents(filename,content,uploaded_by) "
                + "VALUES ('guide.txt','본문',?) RETURNING id", Long.class, userId);
    }

    @AfterEach
    void clean() {
        if (documentId != null) jdbc.update("DELETE FROM backend.documents WHERE id=?", documentId);
        if (userId != null) jdbc.update("DELETE FROM backend.users WHERE id=?", userId);
    }

    @Test
    void claimAndCompleteArePersistedAndOnlyCompletedDocumentsAreSearchable() {
        assertFalse(isSearchable());
        var request = state.begin(documentId, userId);
        assertEquals("PROCESSING", jdbc.queryForObject("SELECT index_status FROM backend.documents WHERE id=?", String.class, documentId));
        assertThrows(DocumentException.class, new Executable() {
            @Override public void execute() { state.begin(documentId, userId); }
        });
        assertTrue(state.finish(request, IndexStatus.COMPLETED, null));
        assertTrue(isSearchable());
        assertNull(state.begin(documentId, userId));
    }

    @Test
    void expiredAttemptCannotOverwriteNewAttempt() {
        var first = state.begin(documentId, userId);
        jdbc.update("UPDATE backend.documents SET index_started_at = CURRENT_TIMESTAMP - INTERVAL '16 minutes' WHERE id=?", documentId);
        var second = state.begin(documentId, userId);
        assertFalse(state.finish(first, IndexStatus.COMPLETED, null));
        assertTrue(state.finish(second, IndexStatus.COMPLETED, null));
        assertFalse(state.finish(first, IndexStatus.FAILED, "OLD_ERROR"));
        assertEquals("COMPLETED", jdbc.queryForObject("SELECT index_status FROM backend.documents WHERE id=?", String.class, documentId));
    }

    private boolean isSearchable() {
        for (var reference : documents.findCompletedForSearch()) {
            if (reference.documentId().equals(documentId)) return true;
        }
        return false;
    }

    @Test
    void deletionInvalidatesInFlightIndexAndRemovesSearchAndDetail() {
        var request = state.begin(documentId, userId);
        documentService.delete(documentId, userId, 1);
        assertFalse(state.finish(request, IndexStatus.COMPLETED, null));
        assertFalse(isSearchable());
        assertThrows(DocumentException.class, new Executable() {
            @Override public void execute() { documentService.findById(documentId, userId); }
        });
    }

    @Test
    void actualScopeQueriesExcludeAnotherDepartmentAndDeletedRows() {
        Long department = jdbc.queryForObject("INSERT INTO backend.departments(name) VALUES (?) RETURNING id",
                Long.class, "scope-" + UUID.randomUUID());
        Long privateDocument = null;
        try {
            privateDocument = jdbc.queryForObject("INSERT INTO backend.documents(filename,content,uploaded_by,visibility,department_id,index_status) "
                            + "VALUES ('private.txt','private',?,'DEPARTMENT',?,'COMPLETED') RETURNING id",
                    Long.class, userId, department);
            assertEquals(1, documents.findVisibleCompleted(false, department).size());
            assertTrue(documents.findVisibleCompleted(false, -1L).isEmpty());
            jdbc.update("UPDATE backend.documents SET deleted_at=CURRENT_TIMESTAMP WHERE id=?", privateDocument);
            assertTrue(documents.findVisibleCompleted(false, department).isEmpty());
        } finally {
            if (privateDocument != null) jdbc.update("DELETE FROM backend.documents WHERE id=?", privateDocument);
            jdbc.update("DELETE FROM backend.departments WHERE id=?", department);
        }
    }
}
