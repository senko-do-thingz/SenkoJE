package com.senkoje.domain.practice;

import java.util.Locale;

/**
 * Chế độ luyện tập bổ trợ ngoài lịch trình ôn tập FSRS-6 cốt lõi.
 */
public enum PracticeMode {
    FREE_FLASHCARD,
    LEARN,
    TEST,
    MATCH,
    CONJUGATION,
    LISTENING;

    /**
     * Chuyển đổi mã chuỗi sang giá trị enum PracticeMode tương ứng.
     *
     * @param code mã chế độ luyện tập
     * @return giá trị PracticeMode hợp lệ
     */
    public static PracticeMode fromCode(String code) {
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("Practice mode code must not be blank");
        }
        return PracticeMode.valueOf(code.trim().toUpperCase(Locale.ROOT));
    }

    /**
     * Kiểm tra xem chế độ hiện tại có hỗ trợ phạm vi học toàn bộ bộ thẻ hay không.
     * Theo Hợp đồng 5, chỉ chế độ thẻ ghi nhớ tự do cho phép gộp nhiều bộ thẻ.
     *
     * @return true nếu chế độ hỗ trợ phạm vi toàn bộ bộ thẻ
     */
    public boolean supportsAllDecks() {
        return this == FREE_FLASHCARD;
    }
}
