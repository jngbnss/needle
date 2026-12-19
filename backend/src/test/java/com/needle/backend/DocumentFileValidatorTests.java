package com.needle.backend;

import com.needle.backend.domain.document.DocumentException;
import com.needle.backend.domain.document.DocumentFileValidator;
import com.needle.backend.domain.document.dto.ValidatedDocument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

// 파일 저장·DB·Docker 없이 실제 검사기를 검증한다.
class DocumentFileValidatorTests {
    private final DocumentFileValidator validator = new DocumentFileValidator();
    private static final int MAX_SIZE = 1024 * 1024;

    @Test
    void validUtf8PreservesTextAndAllowsUppercaseExtension() {
        ValidatedDocument result = validator.validate(file("GUIDE.TXT", "첫째 줄\n둘째 줄 😀"));
        assertEquals("GUIDE.TXT", result.filename());
        assertEquals("첫째 줄\n둘째 줄 😀", result.content());
    }

    @Test
    void removesUtf8Bom() {
        assertEquals("안내", validator.validate(file("guide.txt", "\uFEFF안내")).content());
    }

    @Test
    void exactlyOneMegabyteIsAcceptedAndOneExtraByteIsRejected() {
        byte[] bytes = new byte[MAX_SIZE];
        Arrays.fill(bytes, (byte) 'a');
        assertEquals(MAX_SIZE, validator.validate(new MockMultipartFile(
                "file", "guide.txt", "text/plain", bytes)).content().length());
        DocumentException error = invalid(new MockMultipartFile(
                "file", "guide.txt", "text/plain", Arrays.copyOf(bytes, MAX_SIZE + 1)));
        assertEquals(HttpStatus.PAYLOAD_TOO_LARGE, error.getStatus());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", ".txt", "guide.pdf", "../guide.txt", "C:\\guide.txt", "bad\0.txt", "bad\uD800.txt"})
    void invalidFilenameIsRejected(String name) {
        assertEquals(HttpStatus.BAD_REQUEST, invalid(file(name, "본문")).getStatus());
    }

    @Test
    void longFilenameIsRejected() {
        assertEquals(HttpStatus.BAD_REQUEST, invalid(file("가".repeat(252) + ".txt", "본문")).getStatus());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " \r\n\t", "\uFEFF", "a\0b", "\u00A0\u0085\u202F"})
    void emptyOrUnstorableContentIsRejected(String content) {
        assertEquals(HttpStatus.BAD_REQUEST, invalid(file("guide.txt", content)).getStatus());
    }

    @Test
    void missingFileAndMalformedUtf8AreRejected() {
        assertEquals(HttpStatus.BAD_REQUEST, invalid(null).getStatus());
        DocumentException error = invalid(new MockMultipartFile(
                "file", "guide.txt", "text/plain", new byte[]{(byte) 0xC3, 0x28}));
        assertEquals(HttpStatus.BAD_REQUEST, error.getStatus());
        assertTrue(error.getMessage().contains("UTF-8"));
    }

    @Test
    void actualStreamSizeIsCheckedEvenWhenReportedSizeIsWrong() throws Exception {
        MultipartFile file = mock(MultipartFile.class);
        when(file.isEmpty()).thenReturn(false);
        when(file.getOriginalFilename()).thenReturn("guide.txt");
        when(file.getSize()).thenReturn(1L);
        when(file.getInputStream()).thenReturn(new ByteArrayInputStream(new byte[MAX_SIZE + 1]));
        assertEquals(HttpStatus.PAYLOAD_TOO_LARGE, invalid(file).getStatus());
    }

    @Test
    void readFailureReturnsSafeMessage() throws Exception {
        MultipartFile file = mock(MultipartFile.class);
        when(file.isEmpty()).thenReturn(false);
        when(file.getOriginalFilename()).thenReturn("guide.txt");
        when(file.getInputStream()).thenThrow(new IOException("private storage details"));
        DocumentException error = invalid(file);
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, error.getStatus());
        assertFalse(error.getMessage().contains("private"));
    }

    private MockMultipartFile file(String name, String content) {
        return new MockMultipartFile("file", name, "text/plain", content.getBytes(StandardCharsets.UTF_8));
    }

    private DocumentException invalid(MultipartFile file) {
        return assertThrows(DocumentException.class, new Executable() {
            @Override
            public void execute() {
                validator.validate(file);
            }
        });
    }
}
