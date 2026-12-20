package com.needle.backend;
import com.needle.backend.domain.document.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
@SpringBootTest
@EnabledIfEnvironmentVariable(named="BACKEND_DB_URL",matches=".+")
class DocumentWorkflowPersistenceTests {
 @Autowired JdbcTemplate jdbc;
 @Autowired DocumentService service;
 @Autowired DocumentWorkState jobs;
 private Long actor,id;
 @BeforeEach void setup() {
  actor=jdbc.queryForObject("insert into backend.users(name,email,password_hash,role,status) values('workflow',?,'unused','ADMIN','ACTIVE') returning id",Long.class,UUID.randomUUID()+"@example.test");
  var result=service.upload(new MockMultipartFile("file","workflow.txt","text/plain","본문".getBytes(StandardCharsets.UTF_8)),actor);
  id=result.id();
 }
 @AfterEach void cleanup() {
  if(id!=null) { jdbc.update("delete from backend.document_work where document_id=?",id);jdbc.update("delete from backend.documents where id=?",id); }
  if(actor!=null)jdbc.update("delete from backend.users where id=?",actor);
 }
 @Test void uploadAtomicallyCreatesHistoryAndJobAndListOmitsFullBody() {
  assertEquals(1,jdbc.queryForObject("select count(*) from backend.document_versions where document_id=?",Integer.class,id));
  assertEquals("PENDING",jdbc.queryForObject("select status from backend.document_work where document_id=?",String.class,id));
  var page=service.page(actor,0,1,"workflow");assertFalse(page.items().isEmpty());assertEquals("본문",page.items().getFirst().preview());
  assertTrue(service.page(actor,0,20,"%_").items().isEmpty());
 }
 @Test void expiredLeaseCannotCompleteNewAttempt() {
  // Select only this test's job even when other test data left queued work.
  jdbc.update("update backend.document_work set available_at=now()+interval '1 day' where status='PENDING' and document_id<>?",id);
  var first=jobs.claim();assertNotNull(first);assertEquals(id.longValue(),first.documentId());
  assertNotNull(jobs.begin(first));
  jdbc.update("update backend.document_work set lease_until=now()-interval '1 second' where id=?",first.id());
  var second=jobs.claim();assertNotNull(second);assertNotEquals(first.token(),second.token());jobs.begin(second);
  assertNull(jobs.begin(first)); // reclaimed job cannot overwrite the new attempt
  jobs.finish(first,null,true);
  assertEquals("PROCESSING",jdbc.queryForObject("select index_status from backend.documents where id=?",String.class,id));
  jobs.finish(second,null,true);
  assertEquals("COMPLETED",jdbc.queryForObject("select index_status from backend.documents where id=?",String.class,id));
 }
 @Test void restoreCreatesNewVersionAndPurgeCascadesHistory() {
  service.replace(id,actor,1,new MockMultipartFile("file","new.txt","text/plain","새 본문".getBytes(StandardCharsets.UTF_8)));
  assertEquals("본문",service.restore(id,actor,1,2).content());
  assertEquals(3,service.history(id,actor,0,20).size());
  service.delete(id,actor,3);service.purge(id,actor,4);
  jdbc.update("update backend.document_work set status='DONE' where kind='INDEX' and document_id=?",id);
  jdbc.update("update backend.document_work set available_at=now()+interval '1 day' where status='PENDING' and document_id<>?",id);
  var job=jobs.claim();assertNotNull(job);assertEquals("PURGE",job.kind());
  assertTrue(jobs.purgeAllowed(job));jobs.finish(job,null,false);
  assertEquals(0,jdbc.queryForObject("select count(*) from backend.documents where id=?",Integer.class,id));
  assertEquals(0,jdbc.queryForObject("select count(*) from backend.document_versions where document_id=?",Integer.class,id));
 }
}
