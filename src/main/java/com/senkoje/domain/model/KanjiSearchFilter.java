package com.senkoje.domain.model;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Tham số truy vấn và bộ lọc bất biến cho tìm kiếm hoặc duyệt chữ Hán (Kanji),
 * hỗ trợ kết hợp từ khóa văn bản với trình độ JLPT, khối lớp học, khoảng số nét
 * và danh sách thành phần bộ thủ bắt buộc.
 *
 * @param rawQuery chuỗi truy vấn văn bản tùy chọn (có thể rỗng khi duyệt theo bộ lọc)
 * @param jlptLevel cấp độ JLPT trong khoảng 1..5 (5 là N5, 1 là N1, hoặc null nếu lấy tất cả)
 * @param grade khối lớp học Nhật Bản trong khoảng 1..8 (1..6 tiểu học, 8 trung học, hoặc null)
 * @param minStrokes số nét tối thiểu (>= 1 hoặc null nếu không giới hạn dưới)
 * @param maxStrokes số nét tối đa (>= 1 hoặc null nếu không giới hạn trên)
 * @param requiredComponents danh sách ký tự thành phần cấu tạo bắt buộc phải xuất hiện trong chữ Hán
 * @param limit giới hạn số lượng kết quả tối đa trong khoảng an toàn [1, MAX_LIMIT]
 */
public record KanjiSearchFilter(
        String rawQuery,
        Integer jlptLevel,
        Integer grade,
        Integer minStrokes,
        Integer maxStrokes,
        List<String> requiredComponents,
        int limit
) {

    /** Giới hạn kết quả mặc định khi tìm kiếm bằng từ khóa văn bản. */
    public static final int DEFAULT_SEARCH_LIMIT = 50;

    /** Giới hạn kết quả mặc định khi duyệt chữ Hán không cần nhập từ khóa. */
    public static final int DEFAULT_BROWSE_LIMIT = 100;

    /** Giới hạn tối đa an toàn đủ để duyệt toàn bộ tập 2.136 Jouyou Kanji cùng bộ nhớ đệm. */
    public static final int MAX_LIMIT = 2500;

    public KanjiSearchFilter {
        rawQuery = rawQuery == null ? "" : rawQuery.trim();
        if (jlptLevel != null && (jlptLevel < 1 || jlptLevel > 5)) {
            throw new IllegalArgumentException("jlptLevel must be between 1 and 5");
        }
        if (grade != null && (grade < 1 || grade > 8)) {
            throw new IllegalArgumentException("grade must be between 1 and 8");
        }
        if (minStrokes != null && minStrokes < 1) {
            throw new IllegalArgumentException("minStrokes must be at least 1");
        }
        if (maxStrokes != null && maxStrokes < 1) {
            throw new IllegalArgumentException("maxStrokes must be at least 1");
        }
        if (minStrokes != null && maxStrokes != null && maxStrokes < minStrokes) {
            throw new IllegalArgumentException("maxStrokes must be greater than or equal to minStrokes");
        }
        if (requiredComponents == null || requiredComponents.isEmpty()) {
            requiredComponents = List.of();
        } else {
            Set<String> normalized = new LinkedHashSet<>();
            for (String component : requiredComponents) {
                if (component != null && !component.isBlank()) {
                    normalized.add(component.trim());
                }
            }
            requiredComponents = List.copyOf(new ArrayList<>(normalized));
        }
        if (limit <= 0) {
            limit = rawQuery.isEmpty() ? DEFAULT_BROWSE_LIMIT : DEFAULT_SEARCH_LIMIT;
        } else if (limit > MAX_LIMIT) {
            limit = MAX_LIMIT;
        }
    }

    /**
     * Khởi tạo bộ lọc duyệt toàn bộ chữ Hán theo thứ tự mặc định JLPT N5 -> N1.
     *
     * @param limit giới hạn số lượng kết quả trả về
     * @return bộ lọc duyệt chữ Hán với từ khóa rỗng
     */
    public static KanjiSearchFilter browseAll(int limit) {
        return new KanjiSearchFilter("", null, null, null, null, List.of(), limit);
    }

    /**
     * Khởi tạo bộ lọc tìm kiếm hoặc duyệt chữ Hán với tùy chọn lọc chính xác một số nét cụ thể.
     *
     * @param rawQuery chuỗi truy vấn văn bản tùy chọn
     * @param jlptLevel cấp độ JLPT (1..5 hoặc null)
     * @param grade khối lớp học (1..8 hoặc null)
     * @param exactStrokes số nét chính xác (hoặc null nếu không lọc theo số nét)
     * @param requiredComponents danh sách thành phần bộ thủ bắt buộc
     * @param limit giới hạn số kết quả
     * @return bản ghi KanjiSearchFilter tương ứng
     */
    public static KanjiSearchFilter ofExactStrokes(
            String rawQuery,
            Integer jlptLevel,
            Integer grade,
            Integer exactStrokes,
            List<String> requiredComponents,
            int limit
    ) {
        return new KanjiSearchFilter(
                rawQuery,
                jlptLevel,
                grade,
                exactStrokes,
                exactStrokes,
                requiredComponents,
                limit
        );
    }

    /**
     * Kiểm tra chuỗi truy vấn văn bản có đang trống hay không.
     *
     * @return true nếu đang ở chế độ duyệt không có từ khóa văn bản
     */
    public boolean isBlankQuery() {
        return rawQuery.isEmpty();
    }

    /**
     * Kiểm tra xem có ít nhất một điều kiện lọc cấu trúc nào đang được kích hoạt hay không.
     *
     * @return true nếu đang lọc theo JLPT, khối lớp, số nét hoặc thành phần bộ thủ
     */
    public boolean hasActiveFilters() {
        return jlptLevel != null
                || grade != null
                || minStrokes != null
                || maxStrokes != null
                || !requiredComponents.isEmpty();
    }

    /**
     * Kiểm tra một bản ghi chữ Hán có thỏa mãn toàn bộ điều kiện lọc siêu dữ liệu
     * (JLPT, khối lớp, khoảng số nét và tập thành phần bộ thủ bắt buộc) hay không.
     *
     * @param info bản ghi chữ Hán cần kiểm tra
     * @return true nếu chữ Hán thỏa mãn tất cả điều kiện lọc hiện tại
     */
    public boolean matchesMetadata(KanjiInfo info) {
        if (info == null) {
            return false;
        }
        if (jlptLevel != null && !jlptLevel.equals(info.jlptLevel())) {
            return false;
        }
        if (grade != null && !grade.equals(info.grade())) {
            return false;
        }
        if (minStrokes != null && info.strokes() < minStrokes) {
            return false;
        }
        if (maxStrokes != null && info.strokes() > maxStrokes) {
            return false;
        }
        if (!requiredComponents.isEmpty()) {
            List<String> kanjiComponents = info.components();
            if (kanjiComponents.isEmpty()) {
                return false;
            }
            for (String required : requiredComponents) {
                if (!kanjiComponents.contains(required)) {
                    return false;
                }
            }
        }
        return true;
    }
}
