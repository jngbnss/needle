package com.needle.backend.domain.document;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.zip.*;
import javax.xml.stream.*;
import org.springframework.http.HttpStatus;

// Word를 실행하거나 외부 링크를 읽지 않고 본문 XML의 글자만 추출한다.
public final class DocxTextExtractor {
 private DocxTextExtractor() {}
 public static String extract(byte[] file) {
  byte[] document=null; boolean types=false; int entries=0,total=0;
  try(ZipInputStream zip=new ZipInputStream(new ByteArrayInputStream(file))) {
   ZipEntry entry;
   while((entry=zip.getNextEntry())!=null) {
    String name=entry.getName();
    if(++entries>128 || name.startsWith("/") || name.contains("..") || name.contains("\\") || name.toLowerCase(java.util.Locale.ROOT).contains("vbaproject")) throw invalid();
    ByteArrayOutputStream data=new ByteArrayOutputStream(); byte[] buffer=new byte[4096]; int read;
    while((read=zip.read(buffer))!=-1) {
     total+=read; if(total>8*1024*1024) throw invalid();
     if("word/document.xml".equals(name)) data.write(buffer,0,read);
    }
    if("[Content_Types].xml".equals(name)) types=true;
    if("word/document.xml".equals(name)) { if(document!=null)throw invalid(); document=data.toByteArray(); }
   }
   if(!types || document==null) throw invalid();
   return parse(document);
  } catch(IOException | XMLStreamException error) { throw invalid(); }
 }
 private static String parse(byte[] xml) throws XMLStreamException {
  XMLInputFactory factory=XMLInputFactory.newFactory();
  factory.setProperty(XMLInputFactory.SUPPORT_DTD,false);
  factory.setProperty("javax.xml.stream.isSupportingExternalEntities",false);
  XMLStreamReader reader=factory.createXMLStreamReader(new ByteArrayInputStream(xml));
  StringBuilder text=new StringBuilder(); int depth=0; boolean inText=false;
  try {
   while(reader.hasNext()) {
    int event=reader.next();
    if(event==XMLStreamConstants.DTD || event==XMLStreamConstants.ENTITY_REFERENCE)throw invalid();
    if(event==XMLStreamConstants.START_ELEMENT) {
     if(++depth>128)throw invalid();
     boolean word=isWord(reader.getNamespaceURI()); String name=reader.getLocalName();
     if(word && "t".equals(name))inText=true;
     if(word && "tab".equals(name))text.append('\t');
     if(word && ("br".equals(name)||"cr".equals(name)))text.append('\n');
    } else if(event==XMLStreamConstants.END_ELEMENT) {
     if(isWord(reader.getNamespaceURI())) {
      if("t".equals(reader.getLocalName()))inText=false;
      if("p".equals(reader.getLocalName()))text.append('\n');
     }
     depth--;
    } else if((event==XMLStreamConstants.CHARACTERS || event==XMLStreamConstants.CDATA)&&inText) text.append(reader.getText());
    if(text.length()>1024*1024)throw invalid();
   }
  } finally { reader.close(); }
  String content=text.toString();
  if(content.getBytes(StandardCharsets.UTF_8).length>1024*1024)throw invalid();
  return content;
 }
 private static boolean isWord(String namespace) {
  return "http://schemas.openxmlformats.org/wordprocessingml/2006/main".equals(namespace)
   || "http://purl.oclc.org/ooxml/wordprocessingml/main".equals(namespace);
 }
 private static DocumentException invalid() {
  return new DocumentException(HttpStatus.BAD_REQUEST,"INVALID_DOCUMENT_FILE","본문이 있는 올바른 DOCX 파일인지 확인해주세요. 암호화·매크로·과도한 압축 파일은 지원하지 않습니다.");
 }
}
