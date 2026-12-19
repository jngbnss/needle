package com.needle.backend;

import com.needle.backend.domain.document.*;
import com.needle.backend.domain.document.dto.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.http.HttpStatus;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DocumentIndexServiceTests {
    private final DocumentIndexStateService state = mock(DocumentIndexStateService.class);
    private final AiDocumentClient client = mock(AiDocumentClient.class);
    private final DocumentService documents = mock(DocumentService.class);
    private final DocumentIndexService service = new DocumentIndexService(state, client, documents);
    private final DocumentIndexRequest request = new DocumentIndexRequest(1L, 1, "guide.txt", "본문", "attempt-1");

    @Test
    void successfulIndexMarksCompleted() {
        when(state.begin(1L, 7L)).thenReturn(request);
        when(state.finish(request, IndexStatus.COMPLETED, null)).thenReturn(true);
        DocumentResponse response = new DocumentResponse(1L, "guide.txt", "본문", 1, IndexStatus.COMPLETED, null);
        when(documents.findById(1L, 7L)).thenReturn(response);
        assertSame(response, service.index(1L, 7L));
        var order = inOrder(state, client);
        order.verify(state).begin(1L, 7L);
        order.verify(client).index(request);
        order.verify(state).finish(request, IndexStatus.COMPLETED, null);
    }

    @Test
    void completedDocumentIsNotSentAgain() {
        when(state.begin(1L, 7L)).thenReturn(null);
        service.index(1L, 7L);
        verifyNoInteractions(client);
    }

    @Test
    void failureRecordsSafeCodeAndDoesNotDeleteDocument() {
        when(state.begin(1L, 7L)).thenReturn(request);
        DocumentException failure = new DocumentException(HttpStatus.SERVICE_UNAVAILABLE, "INDEX_UNAVAILABLE", "연결 실패");
        when(client.index(request)).thenThrow(failure);
        assertSame(failure, failIndex());
        verify(state).finish(request, IndexStatus.FAILED, "INDEX_UNAVAILABLE");
        verifyNoInteractions(documents);
    }

    @Test
    void staleCompletionIsNotReportedAsSuccess() {
        when(state.begin(1L, 7L)).thenReturn(request);
        when(state.finish(request, IndexStatus.COMPLETED, null)).thenReturn(false);
        assertEquals("INDEX_STALE_RESULT", failIndex().getCode());
    }

    private DocumentException failIndex() {
        return assertThrows(DocumentException.class, new Executable() {
            @Override public void execute() { service.index(1L, 7L); }
        });
    }
}
