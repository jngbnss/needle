package com.needle.backend;
import com.needle.backend.domain.document.*;
import com.needle.backend.domain.document.dto.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class DocumentIndexServiceTests {
 @Test void retryQueuesWorkWithoutCallingAi() {
  DocumentService documents=mock(DocumentService.class);
  DocumentIndexService service=new DocumentIndexService(documents);
  DocumentResponse response=new DocumentResponse(1L,"guide.txt","본문");
  when(documents.requestIndex(1L,7L)).thenReturn(response);
  assertSame(response,service.index(1L,7L));
  verify(documents).requestIndex(1L,7L);
 }
}
