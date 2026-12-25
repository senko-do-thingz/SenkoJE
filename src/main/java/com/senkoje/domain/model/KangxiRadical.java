package com.senkoje.domain.model;

import java.util.List;
import java.util.Objects;

/**
 * Mô hình miền bất biến biểu diễn một trong 214 bộ thủ Khang Hy kèm biến thể, nghĩa song ngữ,
 * cách đọc tiếng Nhật (Kana và Romaji), số nét hiện đại/truyền thống, phân loại chủ đề,
 * vị trí giải phẫu, mẹo ghi nhớ và các công thức ghép chữ Kanji.
 *
 * @param number số thứ tự chuẩn Khang Hy (1..214)
 * @param symbol ký tự bộ thủ chính
 * @param variants danh sách biến thể thường gặp khi ghép chữ
 * @param strokeCount số nét viết của ký tự hiển thị chính (1..17)
 * @param traditionalStrokeCount số nét theo Khang Hy truyền thống khi khác với dạng Shinjitai (có thể null)
 * @param sinoVietnamese tên gọi Hán-Việt
 * @param meaningVi nghĩa tiếng Việt ngắn gọn
 * @param meaningEn nghĩa tiếng Anh ngắn gọn
 * @param readingJa cách đọc và tên gọi tiếng Nhật bằng Romaji
 * @param readingJaKana cách đọc và tên gọi tiếng Nhật bằng Hiragana/Katakana
 * @param category nhóm chủ đề ngữ nghĩa (6 chủ đề Bento)
 * @param position vị trí ghép chữ điển hình trong cấu trúc Kanji
 * @param common đánh dấu bộ thủ tần suất cao cần ưu tiên học trước
 * @param mnemonicVi mẹo ghi nhớ trực quan tiếng Việt
 * @param mnemonicEn mẹo ghi nhớ trực quan tiếng Anh
 * @param exampleKanji danh sách chữ Kanji Jouyou tiêu biểu chứa bộ thủ này
 * @param compositionFormulas danh sách công thức ghép chữ minh họa
 */
public record KangxiRadical(
        int number,
        String symbol,
        List<String> variants,
        int strokeCount,
        Integer traditionalStrokeCount,
        String sinoVietnamese,
        String meaningVi,
        String meaningEn,
        String readingJa,
        String readingJaKana,
        RadicalCategory category,
        RadicalPosition position,
        boolean common,
        String mnemonicVi,
        String mnemonicEn,
        List<String> exampleKanji,
        List<RadicalFormula> compositionFormulas
) {

    public KangxiRadical {
        if (number < 1 || number > 214) {
            throw new IllegalArgumentException("Kangxi radical number must be between 1 and 214: " + number);
        }
        if (strokeCount < 1 || strokeCount > 17) {
            throw new IllegalArgumentException("Stroke count must be between 1 and 17: " + strokeCount);
        }
        if (traditionalStrokeCount != null && (traditionalStrokeCount < 1 || traditionalStrokeCount > 17)) {
            throw new IllegalArgumentException(
                    "Traditional stroke count must be between 1 and 17: " + traditionalStrokeCount);
        }
        symbol = Objects.requireNonNull(symbol, "symbol must not be null").trim();
        variants = variants == null ? List.of() : List.copyOf(variants);
        sinoVietnamese = Objects.requireNonNull(sinoVietnamese, "sinoVietnamese must not be null").trim();
        meaningVi = Objects.requireNonNull(meaningVi, "meaningVi must not be null").trim();
        meaningEn = Objects.requireNonNull(meaningEn, "meaningEn must not be null").trim();
        readingJa = Objects.requireNonNull(readingJa, "readingJa must not be null").trim();
        readingJaKana = readingJaKana == null ? "" : readingJaKana.trim();
        category = Objects.requireNonNull(category, "category must not be null");
        position = Objects.requireNonNull(position, "position must not be null");
        mnemonicVi = mnemonicVi == null ? "" : mnemonicVi.trim();
        mnemonicEn = mnemonicEn == null ? "" : mnemonicEn.trim();
        exampleKanji = exampleKanji == null ? List.of() : List.copyOf(exampleKanji);
        compositionFormulas = compositionFormulas == null ? List.of() : List.copyOf(compositionFormulas);
    }

    /**
     * Hàm khởi tạo tương thích ngược chưa có readingJaKana và traditionalStrokeCount.
     */
    public KangxiRadical(
            int number,
            String symbol,
            List<String> variants,
            int strokeCount,
            String sinoVietnamese,
            String meaningVi,
            String meaningEn,
            String readingJa,
            RadicalCategory category,
            RadicalPosition position,
            boolean common,
            String mnemonicVi,
            String mnemonicEn,
            List<String> exampleKanji,
            List<RadicalFormula> compositionFormulas
    ) {
        this(number, symbol, variants, strokeCount, null, sinoVietnamese, meaningVi, meaningEn,
                readingJa, "", category, position, common, mnemonicVi, mnemonicEn, exampleKanji, compositionFormulas);
    }

    /**
     * Định dạng chuỗi cách đọc tiếng Nhật gồm Kana kèm Romaji (ví dụ: "みず / さんずい (mizu / sanzui)").
     *
     * @return chuỗi hiển thị cách đọc tiếng Nhật đầy đủ
     */
    public String formattedJapaneseReading() {
        if (!readingJaKana.isBlank() && !readingJa.isBlank()) {
            return readingJaKana + " (" + readingJa + ")";
        }
        return !readingJaKana.isBlank() ? readingJaKana : readingJa;
    }

    /**
     * Trích xuất cách đọc Kana chính đầu tiên (trước dấu "/") phục vụ phát âm TTS tiếng Nhật ngoại tuyến.
     *
     * @return chuỗi Kana chính hoặc ký tự bộ thủ nếu chưa có Kana
     */
    public String primaryJapaneseKanaReading() {
        if (readingJaKana.isBlank()) {
            return symbol;
        }
        int slashIndex = readingJaKana.indexOf('/');
        String primary = slashIndex >= 0 ? readingJaKana.substring(0, slashIndex) : readingJaKana;
        String trimmed = primary.trim();
        return trimmed.isEmpty() ? symbol : trimmed;
    }

    /**
     * Trả về danh sách bất biến gồm ký tự chính và toàn bộ các biến thể của bộ thủ.
     *
     * @return danh sách ký tự đại diện cho bộ thủ
     */
    public List<String> allGlyphs() {
        if (variants.isEmpty()) {
            return List.of(symbol);
        }
        List<String> all = new java.util.ArrayList<>(1 + variants.size());
        all.add(symbol);
        for (String variant : variants) {
            if (variant != null && !variant.isBlank() && !all.contains(variant.trim())) {
                all.add(variant.trim());
            }
        }
        return List.copyOf(all);
    }
}
