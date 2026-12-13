package com.senkoje.domain.model;

import java.util.List;
import java.util.Objects;

/**
 * Kết quả trả về của một lượt tra cứu từ điển, bao gồm danh sách mục từ đã xếp hạng,
 * tập chữ Hán duy nhất trích xuất từ kết quả tiếng Nhật và cờ nhận diện khớp Romaji mở rộng.
 *
 * @param query truy vấn tìm kiếm gốc
 * @param entries danh sách mục từ khớp đã được xếp hạng ưu tiên
 * @param extractedKanji danh sách chữ Hán duy nhất rút ra từ các mục từ kết quả
 * @param usedRelaxedRomajiMatch true nếu có kết quả khớp nhờ khóa rút gọn trường âm Romaji/Kana
 */
public record DictionarySearchResult(
        DictionarySearchQuery query,
        List<DictionaryEntry> entries,
        List<String> extractedKanji,
        boolean usedRelaxedRomajiMatch
) {

    public DictionarySearchResult {
        query = Objects.requireNonNull(query, "query must not be null");
        entries = entries == null ? List.of() : List.copyOf(entries);
        extractedKanji = extractedKanji == null ? List.of() : List.copyOf(extractedKanji);
    }

    /**
     * Tạo kết quả tra cứu rỗng cho truy vấn đầu vào.
     *
     * @param query truy vấn tìm kiếm gốc
     * @return kết quả rỗng an toàn
     */
    public static DictionarySearchResult empty(DictionarySearchQuery query) {
        return new DictionarySearchResult(query, List.of(), List.of(), false);
    }
}
