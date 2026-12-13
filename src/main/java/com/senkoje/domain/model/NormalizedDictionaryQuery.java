package com.senkoje.domain.model;

import java.util.Objects;

/**
 * Truy vấn tìm kiếm từ điển đã được bổ sung các khóa chuẩn hóa (Hiragana, Katakana,
 * khóa rút gọn trường âm và khóa Romaji gọn) để tầng lưu trữ thực hiện truy vấn và xếp hạng.
 *
 * @param query truy vấn tìm kiếm gốc
 * @param containsKanji true nếu truy vấn gốc chứa chữ Hán
 * @param containsKana true nếu truy vấn gốc chứa Hiragana hoặc Katakana
 * @param hiraganaCandidate ứng viên Hiragana tương ứng với truy vấn
 * @param katakanaCandidate ứng viên Katakana tương ứng với truy vấn
 * @param collapsedKanaKey khóa Hiragana đã rút gọn trường âm
 * @param compactRomajiKey khóa Romaji ASCII gọn không phân biệt trường âm
 */
public record NormalizedDictionaryQuery(
        DictionarySearchQuery query,
        boolean containsKanji,
        boolean containsKana,
        String hiraganaCandidate,
        String katakanaCandidate,
        String collapsedKanaKey,
        String compactRomajiKey
) {

    public NormalizedDictionaryQuery {
        query = Objects.requireNonNull(query, "query must not be null");
        hiraganaCandidate = hiraganaCandidate == null ? "" : hiraganaCandidate.trim();
        katakanaCandidate = katakanaCandidate == null ? "" : katakanaCandidate.trim();
        collapsedKanaKey = collapsedKanaKey == null ? "" : collapsedKanaKey.trim();
        compactRomajiKey = compactRomajiKey == null ? "" : compactRomajiKey.trim();
    }

    /**
     * Tạo truy vấn chuẩn hóa cơ bản chỉ giữ nguyên chuỗi gốc (phù hợp với tìm kiếm tiếng Anh
     * hoặc khi gọi trực tiếp kho lưu trữ không cần tách Romaji).
     *
     * @param query truy vấn tìm kiếm gốc
     * @return truy vấn chuẩn hóa cơ bản
     */
    public static NormalizedDictionaryQuery fromRawQuery(DictionarySearchQuery query) {
        return new NormalizedDictionaryQuery(query, false, false, "", "", "", "");
    }
}
