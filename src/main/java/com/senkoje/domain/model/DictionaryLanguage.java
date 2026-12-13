package com.senkoje.domain.model;

import java.util.Locale;
import java.util.Optional;

/**
 * Ngôn ngữ mục tiêu được hỗ trợ bởi bộ máy từ điển ngoại tuyến của SenkoJE.
 */
public enum DictionaryLanguage {
    JA,
    EN;

    /**
     * Phân tích mã ngôn ngữ không phân biệt chữ hoa thường sang giá trị {@link DictionaryLanguage}.
     *
     * @param code mã ngôn ngữ đầu vào (ví dụ: "JA", "ja", "EN", "en")
     * @return giá trị ngôn ngữ tương ứng nếu hợp lệ
     */
    public static Optional<DictionaryLanguage> fromCode(String code) {
        if (code == null || code.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(DictionaryLanguage.valueOf(code.trim().toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException exception) {
            return Optional.empty();
        }
    }
}
