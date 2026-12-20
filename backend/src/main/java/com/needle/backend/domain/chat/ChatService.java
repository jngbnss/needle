package com.needle.backend.domain.chat;

import com.needle.backend.domain.chat.dto.AiChatRequest;
import com.needle.backend.domain.chat.dto.ChatRequest;
import com.needle.backend.domain.chat.dto.ChatResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import com.needle.backend.domain.document.DocumentService;
import com.needle.backend.domain.document.dto.DocumentSearchReference;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ChatService {

    private final AiChatClient aiChatClient;
    private final DocumentService documentService;

    @Value("${ai.document-search-enabled:false}")
    private boolean documentSearchEnabled;

    public ChatResponse ask(ChatRequest request, Long userId) {
        documentService.requireActiveUser(userId);
        String requestId = UUID.randomUUID().toString();

        AiChatRequest aiRequest = new AiChatRequest(
                request.question(),
                List.of("PUBLIC"),
                List.of(),
                requestId
        );

        if (documentSearchEnabled) {
            List<DocumentSearchReference> documents = documentService.searchReferences(userId);
            if (documents.size() > 256) {
                return askBatches(request,userId,requestId);
            }
            if (documents.isEmpty()) {
                return new ChatResponse(requestId, "검색 준비가 완료된 문서가 없습니다. 문서함에서 상태를 확인해주세요.", List.of());
            }
            aiRequest = new AiChatRequest(request.question(), List.of("UPLOADED"), List.of(), requestId, documents);
        }
        ChatResponse response = aiChatClient.ask(aiRequest);
        documentService.requireActiveUser(userId);
        // 응답 본문을 내보내기 전에 현재 접근 범위·버전을 새 트랜잭션으로 다시 확인한다.
        if (documentSearchEnabled && !aiRequest.allowedDocuments().equals(documentService.searchReferences(userId))) {
            throw new ChatException(HttpStatus.CONFLICT, "DOCUMENT_CONTEXT_CHANGED",
                    "답변 생성 중 문서나 권한이 변경됐습니다. 다시 질문해주세요.", requestId);
        }
        return response;
    }
    // 256개는 한 번의 전송 크기다. 전체 문서 개수 제한으로 사용하지 않는다.
    private ChatResponse askBatches(ChatRequest request,Long userId,String requestId) {
        long deadline=System.nanoTime()+java.time.Duration.ofSeconds(850).toNanos();
        java.security.MessageDigest before=digest();
        java.util.List<AiChatClient.Candidate> best=new java.util.ArrayList<>();
        long after=0;
        while(true) {
            List<DocumentSearchReference> page=documentService.searchPage(userId,after);
            if(page.isEmpty())break;
            record(before,page);
            best.addAll(aiChatClient.search(request.question(),page,requestId,remaining(deadline,requestId)));
            best.sort(new java.util.Comparator<AiChatClient.Candidate>() {
                @Override public int compare(AiChatClient.Candidate a,AiChatClient.Candidate b) {
                    int distance=Double.compare(a.distance(),b.distance());
                    return distance!=0?distance:Long.compare(a.documentId(),b.documentId());
                }
            });
            while(best.size()>5)best.removeLast();
            after=page.getLast().documentId();
            if(page.size()<256)break;
        }
        List<DocumentSearchReference> selected=new java.util.ArrayList<>();
        for(AiChatClient.Candidate c:best) {
            DocumentSearchReference ref=new DocumentSearchReference(c.documentId(),c.documentVersion());
            if(!selected.contains(ref))selected.add(ref);
        }
        ChatResponse response=selected.isEmpty()
            ? new ChatResponse(requestId,"찾은 문서에서 답변할 근거를 확인할 수 없습니다.",List.of())
            : aiChatClient.ask(new AiChatRequest(request.question(),List.of("UPLOADED"),List.of(),requestId,selected),remaining(deadline,requestId));
        documentService.requireActiveUser(userId);
        java.security.MessageDigest current=digest(); after=0;
        while(true) {
            remaining(deadline,requestId);
            List<DocumentSearchReference> page=documentService.searchPage(userId,after);
            if(page.isEmpty())break;
            record(current,page); after=page.getLast().documentId(); if(page.size()<256)break;
        }
        if(!java.util.Arrays.equals(before.digest(),current.digest()))
            throw new ChatException(HttpStatus.CONFLICT,"DOCUMENT_CONTEXT_CHANGED","문서나 권한이 변경됐습니다. 다시 질문해주세요.",requestId);
        return response;
    }
    private long remaining(long deadline,String requestId) {
        long millis=java.time.Duration.ofNanos(deadline-System.nanoTime()).toMillis();
        if(millis<=0)throw new ChatException(HttpStatus.GATEWAY_TIMEOUT,"TIMEOUT","검색 시간이 초과되었습니다.",requestId);
        return millis;
    }
    private java.security.MessageDigest digest() {
        try { return java.security.MessageDigest.getInstance("SHA-256"); }
        catch(java.security.NoSuchAlgorithmException error) { throw new IllegalStateException(error); }
    }
    private void record(java.security.MessageDigest digest,List<DocumentSearchReference> refs) {
        for(DocumentSearchReference ref:refs) digest.update((ref.documentId()+":"+ref.documentVersion()+";").getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
}
