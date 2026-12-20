package com.needle.backend;
import com.needle.backend.domain.document.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.zip.*;
import static org.junit.jupiter.api.Assertions.*;
class DocxTests {
 private byte[] zip(String xml) throws Exception {
  var out=new ByteArrayOutputStream();
  try(var zip=new ZipOutputStream(out)) {
   zip.putNextEntry(new ZipEntry("[Content_Types].xml"));zip.write("<Types/>".getBytes(StandardCharsets.UTF_8));zip.closeEntry();
   zip.putNextEntry(new ZipEntry("word/document.xml"));zip.write(xml.getBytes(StandardCharsets.UTF_8));zip.closeEntry();
  } return out.toByteArray();
 }
 private String xml(String text) { return "<w:document xmlns:w='http://schemas.openxmlformats.org/wordprocessingml/2006/main'><w:body><w:p><w:r><w:t>"+text+"</w:t></w:r></w:p></w:body></w:document>"; }
 @Test void extractsKoreanParagraphs() throws Exception {
  var file=new MockMultipartFile("file","안내.DOCX","application/octet-stream",zip(xml("안내문 😀")));
  assertEquals("안내문 😀\n",new DocumentFileValidator().validate(file).content());
 }
 @Test void rejectsDtdAndExternalEntity() throws Exception {
  byte[] file=zip("<!DOCTYPE x [<!ENTITY secret SYSTEM 'file:///private'>]>"+xml("&secret;"));
  assertThrows(DocumentException.class,new org.junit.jupiter.api.function.Executable(){public void execute(){DocxTextExtractor.extract(file);}});
 }
 @Test void rejectsZipBomb() throws Exception {
  byte[] file=zip(xml("a".repeat(9*1024*1024)));
  assertThrows(DocumentException.class,new org.junit.jupiter.api.function.Executable(){public void execute(){DocxTextExtractor.extract(file);}});
 }
 @Test void rejectsRenamedNonZipAndEmptyDocx() throws Exception {
  assertThrows(DocumentException.class,new org.junit.jupiter.api.function.Executable(){public void execute(){DocxTextExtractor.extract(new byte[]{1,2,3});}});
  var empty=new MockMultipartFile("file","empty.docx","application/octet-stream",zip(xml(" ")));
  assertThrows(DocumentException.class,new org.junit.jupiter.api.function.Executable(){public void execute(){new DocumentFileValidator().validate(empty);}});
 }
}
