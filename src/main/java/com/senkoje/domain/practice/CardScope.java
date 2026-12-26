package com.senkoje.domain.practice;

import java.util.Locale;

/**
 * Phạm vi lọc thẻ đầu vào cho các chế độ học và luyện tập.
 */
public enum CardScope {
    FSRS_DUE,
    ALL_ACTIVE,
    STARRED_ONLY,
    UNMASTERED_ONLY;

    /**
     * Chuyển đổi mã chuỗi sang giá trị enum CardScope tương ứng.
     *
     * @param code mã phạm vi lọc thẻ
     * @return giá trị CardScope hợp lệ
     */
    public static CardScope fromCode(String code) {
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("Card scope code must not be blank");
        }
        return CardScope.valueOf(code.trim().toUpperCase(Locale.ROOT));
    }
}
