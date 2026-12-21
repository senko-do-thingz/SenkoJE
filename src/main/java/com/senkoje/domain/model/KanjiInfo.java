package com.senkoje.domain.model;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Mô hình miền bất biến biểu diễn thông tin chi tiết của một chữ Hán (Kanji):
 * số nét, cấp độ JLPT, khối lớp học, bộ thủ chính Khang Hi (1..214), danh sách ký tự
 * thành phần cấu tạo (KRADFILE), tên bộ thủ (tiếng Anh/tiếng Việt), âm On, âm Kun,
 * âm Hán-Việt, nghĩa (tiếng Anh/tiếng Việt), thứ tự nét viết SVG và nguồn dữ liệu.
 *
 * @param kanji ký tự chữ Hán đơn lẻ
 * @param strokes tổng số nét viết
 * @param jlptLevel cấp độ JLPT (5 tương ứng N5 đến 1 tương ứng N1, có thể null nếu không xác định)
 * @param grade khối lớp học theo phân loại Nhật Bản (có thể null)
 * @param radicals danh sách tên bộ thủ hoặc thành phần cấu tạo (tiếng Anh)
 * @param onyomi danh sách âm đọc On'yomi (Katakana)
 * @param kunyomi danh sách âm đọc Kun'yomi (Hiragana)
 * @param meanings danh sách nghĩa giải thích (tiếng Anh)
 * @param source nguồn dữ liệu (ngoại tuyến, bộ nhớ đệm cục bộ hoặc API trực tuyến)
 * @param fetchedAt thời điểm tải hoặc lưu đệm dữ liệu (có thể null với tập dữ liệu tĩnh ngoại tuyến)
 * @param strokePaths danh sách chuỗi đường dẫn SVG theo đúng thứ tự nét viết (hệ tọa độ chuẩn 109x109 của KanjiVG)
 * @param hanViet danh sách âm đọc Hán-Việt chuẩn tiếng Việt
 * @param radicalsVi danh sách tên bộ thủ hoặc thành phần cấu tạo bằng tiếng Việt
 * @param meaningsVi danh sách nghĩa giải thích bằng tiếng Việt
 * @param mainRadicalNumber số thứ tự bộ thủ Khang Hi chính trong khoảng 1..214 (có thể null với chữ ngoài bộ dữ liệu)
 * @param components danh sách bất biến các ký tự thành phần cấu tạo lấy từ KRADFILE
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
        List<String> strokePaths,
        List<String> hanViet,
        List<String> radicalsVi,
        List<String> meaningsVi,
        Integer mainRadicalNumber,
        List<String> components
) {

    public KanjiInfo {
        if (kanji == null || kanji.isBlank()) {
            throw new IllegalArgumentException("kanji must not be null or blank");
        }
        kanji = kanji.trim();
        if (strokes < 0) {
            throw new IllegalArgumentException("strokes must not be negative");
        }
        if (mainRadicalNumber != null && (mainRadicalNumber < 1 || mainRadicalNumber > 214)) {
            throw new IllegalArgumentException("mainRadicalNumber must be between 1 and 214");
        }
        radicals = radicals == null ? List.of() : List.copyOf(radicals);
        onyomi = onyomi == null ? List.of() : List.copyOf(onyomi);
        kunyomi = kunyomi == null ? List.of() : List.copyOf(kunyomi);
        meanings = meanings == null ? List.of() : List.copyOf(meanings);
        Objects.requireNonNull(source, "source must not be null");
        strokePaths = strokePaths == null ? List.of() : List.copyOf(strokePaths);
        hanViet = hanViet == null ? List.of() : List.copyOf(hanViet);
        radicalsVi = radicalsVi == null ? List.of() : List.copyOf(radicalsVi);
        meaningsVi = meaningsVi == null ? List.of() : List.copyOf(meaningsVi);
        components = components == null ? List.of() : List.copyOf(components);
    }

    /**
     * Hàm khởi tạo rút gọn mặc định không có đường dẫn nét viết SVG, trường tiếng Việt và cấu trúc bộ thủ.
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
        this(kanji, strokes, jlptLevel, grade, radicals, onyomi, kunyomi, meanings,
                source, fetchedAt, List.of(), List.of(), List.of(), List.of(), null, List.of());
    }

    /**
     * Hàm khởi tạo rút gọn có đường dẫn nét viết SVG nhưng chưa có trường tiếng Việt và cấu trúc bộ thủ.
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
            Instant fetchedAt,
            List<String> strokePaths
    ) {
        this(kanji, strokes, jlptLevel, grade, radicals, onyomi, kunyomi, meanings,
                source, fetchedAt, strokePaths, List.of(), List.of(), List.of(), null, List.of());
    }

    /**
     * Hàm khởi tạo tương thích ngược có trường tiếng Việt nhưng chưa có số bộ thủ Khang Hi và thành phần KRADFILE.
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
            Instant fetchedAt,
            List<String> strokePaths,
            List<String> hanViet,
            List<String> radicalsVi,
            List<String> meaningsVi
    ) {
        this(kanji, strokes, jlptLevel, grade, radicals, onyomi, kunyomi, meanings,
                source, fetchedAt, strokePaths, hanViet, radicalsVi, meaningsVi, null, List.of());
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
                strokePaths,
                hanViet,
                radicalsVi,
                meaningsVi,
                mainRadicalNumber,
                components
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
                newStrokePaths,
                hanViet,
                radicalsVi,
                meaningsVi,
                mainRadicalNumber,
                components
        );
    }

    /**
     * Tạo bản sao mới của thông tin chữ Hán với các trường Hán-Việt, bộ thủ tiếng Việt và nghĩa tiếng Việt.
     *
     * @param newHanViet danh sách âm Hán-Việt
     * @param newRadicalsVi danh sách bộ thủ tiếng Việt
     * @param newMeaningsVi danh sách nghĩa tiếng Việt
     * @return bản ghi KanjiInfo mới
     */
    public KanjiInfo withVietnameseDetails(
            List<String> newHanViet,
            List<String> newRadicalsVi,
            List<String> newMeaningsVi
    ) {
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
                strokePaths,
                newHanViet,
                newRadicalsVi,
                newMeaningsVi,
                mainRadicalNumber,
                components
        );
    }

    /**
     * Tạo bản sao mới của thông tin chữ Hán với số bộ thủ Khang Hi chính và danh sách thành phần cấu tạo.
     *
     * @param newMainRadicalNumber số thứ tự bộ thủ Khang Hi chính (1..214 hoặc null)
     * @param newComponents danh sách ký tự thành phần cấu tạo KRADFILE
     * @return bản ghi KanjiInfo mới
     */
    public KanjiInfo withRadicalStructure(Integer newMainRadicalNumber, List<String> newComponents) {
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
                strokePaths,
                hanViet,
                radicalsVi,
                meaningsVi,
                newMainRadicalNumber,
                newComponents
        );
    }
}
