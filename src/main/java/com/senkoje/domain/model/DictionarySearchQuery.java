package com.senkoje.domain.model;

import java.util.Locale;
import java.util.Objects;

/**
 * Tham số truy vấn tìm kiếm từ điển bất biến gồm ngôn ngữ, chuỗi tìm kiếm,
 * bộ lọc trình độ tùy chọn và giới hạn số kết quả an toàn.
 *
 * @param language ngôn ngữ từ điển cần tra cứu (JA hoặc EN)
 * @param rawQuery chuỗi truy vấn thô do người dùng nhập
 * @param levelFilter bộ lọc trình độ tùy chọn (N5-N1, A1-C2 hoặc null nếu lấy tất cả)
 * @param limit số lượng kết quả tối đa trong khoảng an toàn [1, MAX_LIMIT]
 */
public record DictionarySearchQuery(
        DictionaryLanguage language,
        String rawQuery,
        String levelFilter,
        int limit
) {

    public static final int DEFAULT_LIMIT = 30;
    public static final int MAX_LIMIT = 100;

    public DictionarySearchQuery {
        language = Objects.requireNonNull(language, "language must not be null");
        rawQuery = rawQuery == null ? "" : rawQuery.trim();
        levelFilter = (levelFilter == null || levelFilter.isBlank())
                ? null
                : levelFilter.trim().toUpperCase(Locale.ROOT);
        if (limit <= 0) {
            limit = DEFAULT_LIMIT;
        } else if (limit > MAX_LIMIT) {
            limit = MAX_LIMIT;
        }
    }

    /**
     * Khởi tạo truy vấn tìm kiếm với giới hạn kết quả mặc định và không lọc trình độ.
     *
     * @param language ngôn ngữ cần tra cứu
     * @param rawQuery chuỗi truy vấn thô
     */
    public DictionarySearchQuery(DictionaryLanguage language, String rawQuery) {
        this(language, rawQuery, null, DEFAULT_LIMIT);
    }

    /**
     * Khởi tạo truy vấn tìm kiếm có bộ lọc trình độ và giới hạn kết quả mặc định.
     *
     * @param language ngôn ngữ cần tra cứu
     * @param rawQuery chuỗi truy vấn thô
     * @param levelFilter trình độ cần lọc (hoặc null)
     */
    public DictionarySearchQuery(DictionaryLanguage language, String rawQuery, String levelFilter) {
        this(language, rawQuery, levelFilter, DEFAULT_LIMIT);
    }

    /**
     * Kiểm tra chuỗi truy vấn có bị trống sau khi cắt khoảng trắng hay không.
     *
     * @return true nếu không có nội dung tìm kiếm
     */
    public boolean isBlankQuery() {
        return rawQuery.isEmpty();
    }
}
