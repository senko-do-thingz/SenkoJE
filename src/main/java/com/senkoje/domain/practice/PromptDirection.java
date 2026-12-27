package com.senkoje.domain.practice;

import java.util.Locale;

/**
 * Chiều gợi ý và đáp án cần hồi tưởng trong các chế độ luyện tập.
 */
public enum PromptDirection {
    TERM_TO_MEANING,
    MEANING_TO_TERM,
    TERM_TO_READING,
    AUDIO_TO_TERM,
    DICTIONARY_TO_FORM,
    AUDIO_TO_SENTENCE,
    AUDIO_TO_MEANING;

    /**
     * Chuyển đổi mã chuỗi sang giá trị enum PromptDirection tương ứng.
     *
     * @param code mã chiều gợi ý
     * @return giá trị PromptDirection hợp lệ
     */
    public static PromptDirection fromCode(String code) {
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("Prompt direction code must not be blank");
        }
        return PromptDirection.valueOf(code.trim().toUpperCase(Locale.ROOT));
    }

    /**
     * Kiểm tra chiều gợi ý hiện tại có chỉ dành riêng cho bộ thẻ tiếng Nhật hay không.
     *
     * @return true nếu là chiều kiểm tra cách đọc (TERM_TO_READING) hoặc chia thể tiếng Nhật (DICTIONARY_TO_FORM)
     */
    public boolean isJapaneseOnly() {
        return this == TERM_TO_READING || this == DICTIONARY_TO_FORM;
    }
}
