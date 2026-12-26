package com.senkoje.domain.practice;

import java.util.Locale;

/**
 * Kiểu ghép cặp giữa hai mặt ô trong chế độ trò chơi nối cặp (Match Mode).
 */
public enum MatchPairMode {
    TERM_TO_MEANING,
    TERM_TO_READING;

    /**
     * Chuyển đổi mã chuỗi sang giá trị enum MatchPairMode tương ứng.
     *
     * @param code mã kiểu ghép cặp
     * @return giá trị MatchPairMode hợp lệ
     */
    public static MatchPairMode fromCode(String code) {
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("Match pair mode code must not be blank");
        }
        return MatchPairMode.valueOf(code.trim().toUpperCase(Locale.ROOT));
    }
}
