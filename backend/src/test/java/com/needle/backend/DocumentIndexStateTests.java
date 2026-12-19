package com.needle.backend;

import com.needle.backend.domain.document.*;
import com.needle.backend.domain.document.dto.DocumentIndexRequest;
import com.needle.backend.domain.user.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DocumentIndexStateTests {
    private final DocumentRepository documents = mock(DocumentRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final DocumentIndexStateService service = new DocumentIndexStateService(documents, users);
    private final User user = mock(User.class);
    private final Document document = new Document("guide.txt", "본문", user);

    @BeforeEach
    void setup() {
        when(user.getRole()).thenReturn(Role.ADMIN);
        when(user.getStatus()).thenReturn(AccountStatus.ACTIVE);
        when(users.findById(7L)).thenReturn(Optional.of(user));
        when(documents.findByIdForUpdate(1L)).thenReturn(Optional.of(document));
    }

    @Test
    void claimsPendingDocumentAndBlocksDuplicateRequest() {
        DocumentIndexRequest request = service.begin(1L, 7L);
        assertEquals(IndexStatus.PROCESSING, document.getIndexStatus());
        assertEquals(request.requestId(), document.getIndexAttempt());
        assertEquals("INDEX_PROCESSING", failBegin().getCode());
    }

    @Test
    void completedDocumentIsAlreadyDone() {
        ReflectionTestUtils.setField(document, "indexStatus", IndexStatus.COMPLETED);
        assertNull(service.begin(1L, 7L));
    }

    @Test
    void failedAndExpiredJobsCanBeClaimedAgainWithNewAttempt() {
        ReflectionTestUtils.setField(document, "indexStatus", IndexStatus.FAILED);
        DocumentIndexRequest first = service.begin(1L, 7L);
        ReflectionTestUtils.setField(document, "indexStartedAt", Instant.now().minusSeconds(901));
        DocumentIndexRequest second = service.begin(1L, 7L);
        assertNotEquals(first.requestId(), second.requestId());
        assertEquals(1, second.documentVersion());
    }

    @Test
    void employeePendingAndMissingMemberCannotClaim() {
        when(user.getRole()).thenReturn(Role.EMPLOYEE);
        assertEquals(HttpStatus.FORBIDDEN, failBegin().getStatus());
        when(user.getStatus()).thenReturn(AccountStatus.PENDING);
        assertEquals(HttpStatus.UNAUTHORIZED, failBegin().getStatus());
        when(users.findById(7L)).thenReturn(Optional.empty());
        assertEquals(HttpStatus.UNAUTHORIZED, failBegin().getStatus());
        verifyNoInteractions(documents);
    }

    @Test
    void missingDocumentIs404AndFinishUsesAttemptFence() {
        when(documents.findByIdForUpdate(1L)).thenReturn(Optional.empty());
        assertEquals(HttpStatus.NOT_FOUND, failBegin().getStatus());
        DocumentIndexRequest request = new DocumentIndexRequest(1L, 1, "guide.txt", "본문", "old-attempt");
        when(documents.finishIndexing(1L, 1, "old-attempt", IndexStatus.COMPLETED, null)).thenReturn(false);
        assertFalse(service.finish(request, IndexStatus.COMPLETED, null));
    }

    private DocumentException failBegin() {
        return assertThrows(DocumentException.class, new Executable() {
            @Override public void execute() { service.begin(1L, 7L); }
        });
    }
}
