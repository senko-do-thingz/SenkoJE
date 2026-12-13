package com.senkoje.domain.model;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Mô hình miền bất biến biểu diễn thông tin chi tiết của một chữ Hán (Kanji):
 * số nét, cấp độ JLPT, khối lớp học, bộ thủ, âm On, âm Kun, nghĩa, thứ tự nét viết SVG và nguồn dữ liệu.
 *
 * @param kanji ký tự chữ Hán đơn lẻ
 * @param strokes tổng số nét viết
 * @param jlptLevel cấp độ JLPT (5 tương ứng N5 đến 1 tương ứng N1, có thể null nếu không xác định)
 * @param grade khối lớp học theo phân loại Nhật Bản (có thể null)
 * @param radicals danh sách bộ thủ hoặc thành phần cấu tạo
 * @param onyomi danh sách âm đọc On'yomi
 * @param kunyomi danh sách âm đọc Kun'yomi
 * @param meanings danh sách nghĩa giải thích
 * @param source nguồn dữ liệu (ngoại tuyến, bộ nhớ đệm cục bộ hoặc API trực tuyến)
 * @param fetchedAt thời điểm tải hoặc lưu đệm dữ liệu (có thể null với tập dữ liệu tĩnh ngoại tuyến)
 * @param strokePaths danh sách chuỗi đường dẫn SVG theo đúng thứ tự nét viết (hệ tọa độ chuẩn 109x109 của KanjiVG)
 */
public record KanjiInfo(
        String kanji,
        int strokes,
        Integer jlptLevel,
        Integer grade,
        List<String> radicals,
        List<String> onyomi,
        List<String> kunyomi,
        List<String> meanings,
        KanjiDataSource source,
        Instant fetchedAt,
        List<String> strokePaths
) {

    public KanjiInfo {
        if (kanji == null || kanji.isBlank()) {
            throw new IllegalArgumentException("kanji must not be null or blank");
        }
        kanji = kanji.trim();
        if (strokes < 0) {
            throw new IllegalArgumentException("strokes must not be negative");
        }
        radicals = radicals == null ? List.of() : List.copyOf(radicals);
        onyomi = onyomi == null ? List.of() : List.copyOf(onyomi);
        kunyomi = kunyomi == null ? List.of() : List.copyOf(kunyomi);
        meanings = meanings == null ? List.of() : List.copyOf(meanings);
        Objects.requireNonNull(source, "source must not be null");
        strokePaths = strokePaths == null ? List.of() : List.copyOf(strokePaths);
    }

    /**
     * Hàm khởi tạo rút gọn mặc định không có dữ liệu đường dẫn nét viết SVG.
     */
    public KanjiInfo(
            String kanji,
            int strokes,
            Integer jlptLevel,
            Integer grade,
            List<String> radicals,
            List<String> onyomi,
            List<String> kunyomi,
            List<String> meanings,
            KanjiDataSource source,
            Instant fetchedAt
    ) {
        this(kanji, strokes, jlptLevel, grade, radicals, onyomi, kunyomi, meanings, source, fetchedAt, List.of());
    }

    /**
     * Tạo bản sao mới của thông tin chữ Hán với nguồn dữ liệu và thời điểm cập nhật mới.
     *
     * @param newSource nguồn dữ liệu mới
     * @param newFetchedAt thời điểm cập nhật mới
     * @return bản ghi KanjiInfo mới
     */
    public KanjiInfo withSource(KanjiDataSource newSource, Instant newFetchedAt) {
        return new KanjiInfo(
                kanji,
                strokes,
                jlptLevel,
                grade,
                radicals,
                onyomi,
                kunyomi,
                meanings,
                newSource,
                newFetchedAt,
                strokePaths
        );
    }

    /**
     * Tạo bản sao mới của thông tin chữ Hán với danh sách đường dẫn nét viết SVG được cập nhật.
     *
     * @param newStrokePaths danh sách đường dẫn SVG theo đúng thứ tự nét viết
     * @return bản ghi KanjiInfo mới
     */
    public KanjiInfo withStrokePaths(List<String> newStrokePaths) {
        return new KanjiInfo(
                kanji,
                strokes,
                jlptLevel,
                grade,
                radicals,
                onyomi,
                kunyomi,
                meanings,
                source,
                fetchedAt,
                newStrokePaths
        );
    }
}
