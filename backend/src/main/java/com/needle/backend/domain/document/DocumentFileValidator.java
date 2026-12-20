package com.needle.backend.domain.document;

import com.needle.backend.domain.document.dto.ValidatedDocument;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

@Component
public class DocumentFileValidator {
    private static final int MAX_SIZE = 1024 * 1024;

    public ValidatedDocument validate(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw invalidFile("빈 파일은 업로드할 수 없습니다.");
        }
        String filename = file.getOriginalFilename();
        if (filename == null || filename.isBlank()) {
            throw invalidFile("파일 이름이 필요합니다.");
        }
        filename = filename.strip();
        if (filename.codePointCount(0, filename.length()) > 255
                || filename.contains("/") || filename.contains("\\")
                || !filename.matches("[^\\x00\\p{Cs}\\p{Cc}]*")) {
            throw invalidFile("파일 이름을 확인해주세요.");
        }
        boolean docx = filename.toLowerCase(Locale.ROOT).endsWith(".docx");
        if ((!docx && !filename.toLowerCase(Locale.ROOT).endsWith(".txt")) || filename.length() <= (docx ? 5 : 4)) {
            throw invalidFile("TXT 또는 DOCX 파일만 업로드할 수 있습니다.");
        }
        if (file.getSize() > MAX_SIZE) {
            throw tooLarge();
        }
        try (InputStream input = file.getInputStream()) {
            // 전송된 크기 정보와 실제 읽은 크기를 모두 확인한다.
            byte[] bytes = input.readNBytes(MAX_SIZE + 1);
            if (bytes.length > MAX_SIZE) {
                throw tooLarge();
            }
            String content = docx ? DocxTextExtractor.extract(bytes) : StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString();
            if (content.startsWith("\uFEFF")) {
                content = content.substring(1);
            }
            // 기존 content.isBlank()는 NBSP 등 AI가 공백으로 취급하는 문자를 놓쳤다.
            if (isBlankContent(content)) {
                throw invalidFile("내용이 있는 파일을 선택해주세요.");
            }
            if (content.indexOf('\0') >= 0) {
                throw invalidFile("파일에 사용할 수 없는 문자가 있습니다.");
            }
            return new ValidatedDocument(filename, content, bytes);
        } catch (CharacterCodingException exception) {
            throw invalidFile("UTF-8로 저장한 TXT 파일을 선택해주세요.");
        } catch (IOException exception) {
            throw new DocumentException(HttpStatus.INTERNAL_SERVER_ERROR, "DOCUMENT_READ_FAILED",
                    "파일을 읽지 못했습니다. 다시 시도해주세요.");
        }
    }

    private DocumentException invalidFile(String message) {
        return new DocumentException(HttpStatus.BAD_REQUEST, "INVALID_DOCUMENT_FILE", message);
    }

    private boolean isBlankContent(String content) {
        for (int offset = 0; offset < content.length();) {
            int point = content.codePointAt(offset);
            if (!Character.isWhitespace(point) && !Character.isSpaceChar(point) && point != 0x85) {
                return false;
            }
            offset += Character.charCount(point);
        }
        return true;
    }

    private DocumentException tooLarge() {
        return new DocumentException(HttpStatus.PAYLOAD_TOO_LARGE, "DOCUMENT_TOO_LARGE",
                "파일은 1MB 이하여야 합니다.");
    }
}
