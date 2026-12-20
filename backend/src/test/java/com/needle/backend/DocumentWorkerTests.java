package com.needle.backend;
import com.needle.backend.domain.document.*;
import com.needle.backend.domain.document.dto.*;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import static org.mockito.Mockito.*;
class DocumentWorkerTests {
 private final DocumentWorkState state=mock(DocumentWorkState.class);
 private final AiDocumentClient ai=mock(AiDocumentClient.class);
 private final DocumentWorker worker=new DocumentWorker(state,ai);
 private final DocumentWorkState.Job job=new DocumentWorkState.Job(1,10,2,"INDEX","attempt",1);
 @Test void completesOnlyAfterAiSuccess() {
  when(state.claim()).thenReturn(job);
  DocumentIndexRequest request=new DocumentIndexRequest(10L,2,"guide.txt","본문","attempt");
  when(state.begin(job)).thenReturn(request);
  worker.runOne(); var order=inOrder(state,ai);
  order.verify(state).claim();order.verify(state).begin(job);order.verify(ai).index(request);order.verify(state).finish(job,null,true);
 }
 @Test void retryRecordsSafeErrorCode() {
  when(state.claim()).thenReturn(job);
  DocumentIndexRequest request=new DocumentIndexRequest(10L,2,"guide.txt","본문","attempt");
  when(state.begin(job)).thenReturn(request);
  when(ai.index(request)).thenThrow(new DocumentException(HttpStatus.SERVICE_UNAVAILABLE,"INDEX_UNAVAILABLE","private"));
  worker.runOne();verify(state).finish(job,"INDEX_UNAVAILABLE",true);
 }
 @Test void staleVersionNeverCallsAi() {
  when(state.claim()).thenReturn(job);worker.runOne();verifyNoInteractions(ai);verify(state).finish(job,null,false);
 }
 @Test void purgeWaitsForAiBeforeRemovingBackendData() {
  var purge=new DocumentWorkState.Job(2,10,3,"PURGE","purge",1);
  when(state.claim()).thenReturn(purge);when(state.purgeAllowed(purge)).thenReturn(true);
  worker.runOne();var order=inOrder(ai,state);order.verify(ai).purge(10,"purge");order.verify(state).finish(purge,null,false);
 }
 @Test void purgeFailureRetainsBackendData() {
  var purge=new DocumentWorkState.Job(2,10,3,"PURGE","purge",1);
  when(state.claim()).thenReturn(purge);when(state.purgeAllowed(purge)).thenReturn(true);
  doThrow(new RuntimeException("private")).when(ai).purge(10,"purge");
  worker.runOne();verify(state).finish(purge,"INDEX_FAILED",false);verify(state,never()).finish(purge,null,false);
 }
}
