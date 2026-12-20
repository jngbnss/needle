package com.needle.backend;
import com.needle.backend.domain.chat.*;
import com.needle.backend.domain.document.dto.*;
import com.sun.net.httpserver.*;
import org.junit.jupiter.api.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
class AiSearchContractTests {
 private HttpServer server;
 private String reply;
 private boolean authenticated;
 private AiChatClient client;
 @BeforeEach void setup() throws Exception {
  server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
  server.createContext("/api/v1/documents/search",new HttpHandler(){
   @Override public void handle(HttpExchange exchange) throws java.io.IOException {
    authenticated=("t".repeat(32)).equals(exchange.getRequestHeaders().getFirst("X-AI-Service-Token"));
    exchange.getRequestBody().readAllBytes();
    byte[] body=reply.getBytes(StandardCharsets.UTF_8);exchange.getResponseHeaders().set("Content-Type","application/json");
    exchange.sendResponseHeaders(200,body.length);exchange.getResponseBody().write(body);exchange.close();
   }
  });
  server.start();client=new AiChatClient("http://127.0.0.1:"+server.getAddress().getPort(),"t".repeat(32),5);
 }
 @AfterEach void close(){server.stop(0);}
 @Test void sendsAuthenticatedRequestAndValidatesCandidates() {
  reply="{\"requestId\":\"r\",\"candidates\":[{\"documentId\":1,\"documentVersion\":2,\"distance\":0.1}]}";
  assertEquals(1,client.search("질문",List.of(new DocumentSearchReference(1L,2)),"r",2000).size());assertTrue(authenticated);
 }
 @Test void rejectsWrongVersionOrMissingScoreOrRequestId() {
  for(String bad:List.of(
   "{\"requestId\":\"r\",\"candidates\":[{\"documentId\":1,\"documentVersion\":1,\"distance\":0.1}]}",
   "{\"requestId\":\"r\",\"candidates\":[{\"documentId\":1,\"documentVersion\":2}]}",
   "{\"requestId\":\"wrong\",\"candidates\":[]}")) {
   reply=bad;
   assertThrows(ChatException.class,new org.junit.jupiter.api.function.Executable(){public void execute(){client.search("질문",List.of(new DocumentSearchReference(1L,2)),"r",2000);}});
  }
 }
}
