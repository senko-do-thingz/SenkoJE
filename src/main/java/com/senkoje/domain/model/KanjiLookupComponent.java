package com.senkoje.domain.model;

/**
 * Mô hình miền bất biến biểu diễn một ký tự bộ thủ hoặc thành phần cấu tạo (KRADFILE)
 * dùng trong bảng chọn đa bộ thủ để tra cứu chữ Hán theo hình dạng.
 *
 * @param glyph ký tự hiển thị của bộ thủ hoặc thành phần (ví dụ: 氵, 木, 艹)
 * @param strokeCount số nét viết trực quan của ký tự thành phần (thường trong khoảng 1..17)
 * @param frequency số lượng chữ Jouyou Kanji có chứa thành phần này
 * @param kangxiNumber số thứ tự bộ thủ Khang Hi (1..214) nếu ánh xạ được, hoặc null
 * @param sinoVietnamese tên âm Hán-Việt của bộ thủ (có thể rỗng nếu không thuộc 214 bộ Khang Hi)
 * @param meaningVi nghĩa tiếng Việt của bộ thủ (có thể rỗng)
 * @param meaningEn nghĩa tiếng Anh của bộ thủ (có thể rỗng)
 */
public record KanjiLookupComponent(
        String glyph,
        int strokeCount,
        int frequency,
        Integer kangxiNumber,
        String sinoVietnamese,
        String meaningVi,
        String meaningEn
) {

    public KanjiLookupComponent {
        if (glyph == null || glyph.isBlank()) {
            throw new IllegalArgumentException("glyph must not be null or blank");
        }
        glyph = glyph.trim();
        if (strokeCount < 1) {
            throw new IllegalArgumentException("strokeCount must be at least 1");
        }
        if (frequency < 0) {
            throw new IllegalArgumentException("frequency must not be negative");
        }
        if (kangxiNumber != null && (kangxiNumber < 1 || kangxiNumber > 214)) {
            throw new IllegalArgumentException("kangxiNumber must be between 1 and 214");
        }
        sinoVietnamese = sinoVietnamese == null ? "" : sinoVietnamese.trim();
        meaningVi = meaningVi == null ? "" : meaningVi.trim();
        meaningEn = meaningEn == null ? "" : meaningEn.trim();
    }

    /**
     * Kiểm tra thành phần này có ánh xạ tới một trong 214 bộ thủ Khang Hi hay không.
     *
     * @return true nếu có số thứ tự bộ thủ Khang Hi hợp lệ
     */
    public boolean isKangxiRadical() {
        return kangxiNumber != null;
    }
}
