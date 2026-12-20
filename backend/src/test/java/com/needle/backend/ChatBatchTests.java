package com.needle.backend;
import com.needle.backend.domain.chat.*;
import com.needle.backend.domain.chat.dto.*;
import com.needle.backend.domain.document.*;
import com.needle.backend.domain.document.dto.*;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class ChatBatchTests {
 private final AiChatClient ai=mock(AiChatClient.class);
 private final DocumentService documents=mock(DocumentService.class);
 private final ChatService service=new ChatService(ai,documents);
 private final List<DocumentSearchReference> first=new ArrayList<>();
 @BeforeEach void setup() {
  ReflectionTestUtils.setField(service,"documentSearchEnabled",true);
  for(long id=1;id<=256;id++)first.add(new DocumentSearchReference(id,1));
  List<DocumentSearchReference> probe=new ArrayList<>(first);probe.add(new DocumentSearchReference(257L,1));
  when(documents.searchReferences(7L)).thenReturn(probe);
  when(documents.searchPage(7L,0)).thenReturn(first);
  when(documents.searchPage(7L,256)).thenReturn(List.of(new DocumentSearchReference(257L,1)));
  when(ai.search(anyString(),eq(first),anyString(),anyLong())).thenReturn(List.of(new AiChatClient.Candidate(1L,1,0.3)));
  when(ai.search(anyString(),eq(List.of(new DocumentSearchReference(257L,1))),anyString(),anyLong())).thenReturn(List.of(new AiChatClient.Candidate(257L,1,0.1)));
  when(ai.ask(any(AiChatRequest.class),anyLong())).thenReturn(new ChatResponse("request","답변",List.of()));
 }
 @Test void searchesBeyond256AndGeneratesOnceFromBestDocuments() {
  assertEquals("답변",service.ask(new ChatRequest("질문"),7L).answer());
  var sent=ArgumentCaptor.forClass(AiChatRequest.class);verify(ai).ask(sent.capture(),anyLong());
  assertEquals(List.of(new DocumentSearchReference(257L,1),new DocumentSearchReference(1L,1)),sent.getValue().allowedDocuments());
  verify(ai,times(2)).search(anyString(),anyList(),anyString(),anyLong());
 }
 @Test void changedPermissionsDiscardEntireBatchAnswer() {
  when(documents.searchPage(7L,0)).thenReturn(first).thenReturn(List.of());
  var error=assertThrows(ChatException.class,new org.junit.jupiter.api.function.Executable(){public void execute(){service.ask(new ChatRequest("질문"),7L);}});
  assertEquals("DOCUMENT_CONTEXT_CHANGED",error.getCode());
 }
 @Test void noRelevantCandidateSkipsLanguageModel() {
  when(ai.search(anyString(),anyList(),anyString(),anyLong())).thenReturn(List.of());
  assertTrue(service.ask(new ChatRequest("질문"),7L).sources().isEmpty());
  verify(ai,never()).ask(any(AiChatRequest.class),anyLong());
 }
}
