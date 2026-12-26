package com.senkoje.domain.practice;

import java.util.Locale;

/**
 * Các dạng câu hỏi được hỗ trợ trong chế độ kiểm tra (Test Mode).
 */
public enum TestQuestionType {
    MULTIPLE_CHOICE,
    WRITTEN,
    TRUE_FALSE,
    MATCHING;

    /**
     * Chuyển đổi mã chuỗi sang giá trị enum TestQuestionType tương ứng.
     *
     * @param code mã loại câu hỏi
     * @return giá trị TestQuestionType hợp lệ
     */
    public static TestQuestionType fromCode(String code) {
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("Test question type code must not be blank");
        }
        return TestQuestionType.valueOf(code.trim().toUpperCase(Locale.ROOT));
    }
}
