package com.needle.backend.domain.chat.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.hibernate.validator.constraints.CodePointLength;

public record ChatRequest(
        @NotBlank(message = "질문을 입력해주세요.")
        @CodePointLength(
                max = 2000,
                message = "질문은 2000자 이하여야 합니다."
        )
        // AI가 거절하는 NUL·고립 surrogate는 전송 전에 400으로 안내한다.
        @Pattern(
                regexp = "[^\\x00\\p{Cs}]*",
                message = "질문에 사용할 수 없는 문자가 있습니다."
        )
        String question
) {
    // AI의 validate_question과 같은 공백 목록이다. 정상 이모지는 허용한다.
    private static final String AI_WHITESPACE =
            "\t\n\u000B\f\r \u0085\u00A0\u1680\u2000\u2001\u2002\u2003"
                    + "\u2004\u2005\u2006\u2007\u2008\u2009\u200A\u2028\u2029"
                    + "\u202F\u205F\u3000";

    public ChatRequest {
        // 기존: question = question == null ? null : question.strip();
        // strip()은 NBSP 등 일부 AI 공백을 제거하지 못해 입력 오류가 AI 오류로 바뀔 수 있었다.
        question = normalizeQuestion(question);
    }

    private static String normalizeQuestion(String question) {
        if (question == null) {
            return null;
        }
        int start = 0;
        int end = question.length();
        while (start < end && AI_WHITESPACE.indexOf(question.charAt(start)) >= 0) {
            start++;
        }
        while (end > start && AI_WHITESPACE.indexOf(question.charAt(end - 1)) >= 0) {
            end--;
        }
        return question.substring(start, end);
    }
}
