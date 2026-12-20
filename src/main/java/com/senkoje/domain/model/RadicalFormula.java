package com.senkoje.domain.model;

import java.util.Objects;

/**
 * Công thức ghép chữ minh họa cách một bộ thủ kết hợp với thành phần khác để tạo thành chữ Kanji hoàn chỉnh.
 *
 * @param radical ký tự bộ thủ (hoặc biến thể) tham gia ghép
 * @param radicalMeaningVi nghĩa ngắn gọn tiếng Việt của bộ thủ
 * @param other thành phần ghép cùng
 * @param otherMeaningVi nghĩa ngắn gọn tiếng Việt của thành phần ghép cùng
 * @param result chữ Kanji kết quả
 * @param resultMeaningVi nghĩa và âm Hán-Việt của chữ Kanji kết quả
 */
public record RadicalFormula(
        String radical,
        String radicalMeaningVi,
        String other,
        String otherMeaningVi,
        String result,
        String resultMeaningVi
) {

    public RadicalFormula {
        radical = Objects.requireNonNull(radical, "radical must not be null").trim();
        radicalMeaningVi = Objects.requireNonNull(radicalMeaningVi, "radicalMeaningVi must not be null").trim();
        other = Objects.requireNonNull(other, "other must not be null").trim();
        otherMeaningVi = Objects.requireNonNull(otherMeaningVi, "otherMeaningVi must not be null").trim();
        result = Objects.requireNonNull(result, "result must not be null").trim();
        resultMeaningVi = Objects.requireNonNull(resultMeaningVi, "resultMeaningVi must not be null").trim();
    }
}
