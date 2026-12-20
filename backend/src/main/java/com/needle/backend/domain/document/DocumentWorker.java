package com.needle.backend.domain.document;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
@Component @RequiredArgsConstructor
@ConditionalOnProperty(name="app.document-worker.enabled",havingValue="true",matchIfMissing=true)
public class DocumentWorker {
 private final DocumentWorkState state;
 private final AiDocumentClient client;
 @Scheduled(fixedDelayString="${app.document-worker.delay-ms:3000}")
 public void runOne() {
  DocumentWorkState.Job job=state.claim(); if(job==null)return;
  boolean indexed=false;
  try {
   if("PURGE".equals(job.kind())) { if(state.purgeAllowed(job)) client.purge(job.documentId(),job.token()); }
   else {
    var request=state.begin(job);
    if(request!=null) { indexed=true; client.index(request); }
   }
   state.finish(job,null,indexed);
  } catch(RuntimeException error) {
   state.finish(job,error instanceof DocumentException ? ((DocumentException)error).getCode():"INDEX_FAILED",indexed);
  }
 }
}
