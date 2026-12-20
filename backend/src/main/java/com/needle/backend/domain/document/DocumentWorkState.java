package com.needle.backend.domain.document;
import com.needle.backend.domain.document.dto.DocumentIndexRequest;
import jakarta.persistence.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;
@Service
public class DocumentWorkState {
 @PersistenceContext private EntityManager em;
 public record Job(long id,long documentId,int version,String kind,String token,int attempts) {}
 @Transactional
 public Job claim() {
  String token=UUID.randomUUID().toString();
  // 잃어버린 작업도 재시작 후 다시 가져온다. SKIP LOCKED로 여러 서버가 같은 일을 잡지 않는다.
  List<Object[]> rows=em.createNativeQuery("with next as (select id from backend.document_work where "
   + "(status='PENDING' and available_at<=now()) or (status='RUNNING' and lease_until<now()) "
   + "order by id for update skip locked limit 1) update backend.document_work w set status='RUNNING',attempts=attempts+1,"
   + "lease_token=:token,lease_until=now()+interval '900 seconds' from next where w.id=next.id returning w.id,w.document_id,w.document_version,w.kind,w.attempts",Object[].class)
   .setParameter("token",token).getResultList();
  if(rows.isEmpty()) return null;
  Object[] v=rows.getFirst();return new Job(((Number)v[0]).longValue(),((Number)v[1]).longValue(),((Number)v[2]).intValue(),(String)v[3],token,((Number)v[4]).intValue());
 }
 @Transactional
 public DocumentIndexRequest begin(Job job) {
  Document d=em.find(Document.class,job.documentId(),LockModeType.PESSIMISTIC_WRITE);
  if(!owns(job) || d==null || d.getDeletedAt()!=null || d.getDocumentVersion()!=job.version() || d.getIndexStatus()==IndexStatus.COMPLETED) return null;
  d.startIndexing(job.token(),java.time.Instant.now());
  return new DocumentIndexRequest(d.getId(),d.getDocumentVersion(),d.getFilename(),d.getContent(),job.token());
 }
 @Transactional
 public boolean purgeAllowed(Job job) {
  Document d=em.find(Document.class,job.documentId(),LockModeType.PESSIMISTIC_WRITE);
  return owns(job) && d!=null && d.getDeletedAt()!=null && d.getDocumentVersion()==job.version();
 }
 @Transactional
 public void finish(Job job,String code,boolean indexed) {
  // enqueue와 같은 문서 → 작업 순서로 잠가 교착을 막는다.
  em.find(Document.class,job.documentId(),LockModeType.PESSIMISTIC_WRITE);
  // 응답이 늦은 이전 작업자는 현재 작업 상태를 바꿀 수 없다.
  int changed=em.createNativeQuery("update backend.document_work set status=:status,error_code=:code,available_at=now()+(:delay * interval '1 second'),lease_until=null "
   + "where id=:id and status='RUNNING' and lease_token=:token")
   .setParameter("status",code==null?"DONE":job.attempts()>=5?"FAILED":"PENDING")
   .setParameter("code",code).setParameter("delay",Math.min(300,15*(1<<Math.min(5,job.attempts()))))
   .setParameter("id",job.id()).setParameter("token",job.token()).executeUpdate();
  if(changed==0) return;
  if("PURGE".equals(job.kind()) && code==null) {
   em.createNativeQuery("delete from backend.documents where id=:id and document_version=:v and deleted_at is not null")
    .setParameter("id",job.documentId()).setParameter("v",job.version()).executeUpdate();
  } else if(indexed) {
   em.createQuery("update Document d set d.indexStatus=:s,d.indexErrorCode=:code where d.id=:id and d.documentVersion=:v and d.indexAttempt=:token and d.deletedAt is null")
    .setParameter("s",code==null?IndexStatus.COMPLETED:job.attempts()>=5?IndexStatus.FAILED:IndexStatus.PENDING)
    .setParameter("code",code).setParameter("id",job.documentId()).setParameter("v",job.version()).setParameter("token",job.token()).executeUpdate();
  }
 }
 // 문서 잠금을 잡은 뒤 작업 소유권을 재확인한다. 만료된 작업자가 새 시도를 덮지 못한다.
 private boolean owns(Job job) {
  return !em.createNativeQuery("select id from backend.document_work where id=:id and status='RUNNING' and lease_token=:token for update")
    .setParameter("id",job.id()).setParameter("token",job.token()).getResultList().isEmpty();
 }
}
