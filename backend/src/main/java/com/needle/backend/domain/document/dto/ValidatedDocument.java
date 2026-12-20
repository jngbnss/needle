package com.needle.backend.domain.document.dto;
import java.nio.charset.StandardCharsets;
public record ValidatedDocument(String filename,String content,byte[] originalFile) {
 public ValidatedDocument(String filename,String content) { this(filename,content,content.getBytes(StandardCharsets.UTF_8)); }
 @Override public String toString(){return "ValidatedDocument[content hidden]";}
}
