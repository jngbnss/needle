package com.needle.backend;
import com.needle.backend.domain.document.*;
import com.needle.backend.domain.user.User;
import jakarta.persistence.*;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class DocumentWorkOwnershipTests {
 private final EntityManager em=mock(EntityManager.class);
 private final Query query=mock(Query.class,RETURNS_SELF);
 private final DocumentWorkState state=new DocumentWorkState();
 private final DocumentWorkState.Job old=new DocumentWorkState.Job(1,10,1,"INDEX","old-owner",1);
 private Document document() {
  ReflectionTestUtils.setField(state,"em",em);
  Document d=new Document("guide.txt","본문",mock(User.class));
  d.startIndexing("new-owner",java.time.Instant.now());
  when(em.find(Document.class,10L,LockModeType.PESSIMISTIC_WRITE)).thenReturn(d);
  when(em.createNativeQuery(anyString())).thenReturn(query);
  return d;
 }
 @Test void staleClaimCannotOverwriteNewOwnerAttempt() {
  Document d=document();when(query.getResultList()).thenReturn(List.of());
  assertNull(state.begin(old));assertEquals("new-owner",d.getIndexAttempt());
 }
 @Test void currentOwnerCanBegin() {
  Document d=document();when(query.getResultList()).thenReturn(List.of(1L));
  assertNotNull(state.begin(old));assertEquals("old-owner",d.getIndexAttempt());
 }
 @Test void completionLocksDocumentBeforeJobLikeEnqueue() {
  document();when(query.executeUpdate()).thenReturn(1);
  state.finish(old,null,false);
  var order=inOrder(em);order.verify(em).find(Document.class,10L,LockModeType.PESSIMISTIC_WRITE);
  order.verify(em).createNativeQuery(anyString());
 }
}
