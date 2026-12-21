package com.senkoje.domain.model;

import java.util.Objects;

/**
 * Công thức ghép chữ minh họa cách một bộ thủ kết hợp với thành phần khác để tạo thành chữ Kanji hoàn chỉnh,
 * hoặc công thức chiết tự nguồn gốc (etymology) của chính bộ thủ đó.
 *
 * @param radical ký tự bộ thủ (hoặc biến thể) tham gia ghép
 * @param radicalMeaningVi nghĩa ngắn gọn tiếng Việt của bộ thủ
 * @param radicalMeaningEn nghĩa ngắn gọn tiếng Anh của bộ thủ
 * @param other thành phần ghép cùng
 * @param otherMeaningVi nghĩa ngắn gọn tiếng Việt của thành phần ghép cùng
 * @param otherMeaningEn nghĩa ngắn gọn tiếng Anh của thành phần ghép cùng
 * @param result chữ Kanji kết quả
 * @param resultMeaningVi nghĩa và âm Hán-Việt của chữ Kanji kết quả (tiếng Việt)
 * @param resultMeaningEn nghĩa tiếng Anh của chữ Kanji kết quả
 * @param etymology đánh dấu true nếu đây là công thức chiết tự nguồn gốc của chính bộ thủ
 */
public record RadicalFormula(
        String radical,
        String radicalMeaningVi,
        String radicalMeaningEn,
        String other,
        String otherMeaningVi,
        String otherMeaningEn,
        String result,
        String resultMeaningVi,
        String resultMeaningEn,
        boolean etymology
) {

    public RadicalFormula {
        radical = Objects.requireNonNull(radical, "radical must not be null").trim();
        radicalMeaningVi = Objects.requireNonNull(radicalMeaningVi, "radicalMeaningVi must not be null").trim();
        radicalMeaningEn = radicalMeaningEn == null ? "" : radicalMeaningEn.trim();
        other = Objects.requireNonNull(other, "other must not be null").trim();
        otherMeaningVi = Objects.requireNonNull(otherMeaningVi, "otherMeaningVi must not be null").trim();
        otherMeaningEn = otherMeaningEn == null ? "" : otherMeaningEn.trim();
        result = Objects.requireNonNull(result, "result must not be null").trim();
        resultMeaningVi = Objects.requireNonNull(resultMeaningVi, "resultMeaningVi must not be null").trim();
        resultMeaningEn = resultMeaningEn == null ? "" : resultMeaningEn.trim();
    }

    /**
     * Hàm khởi tạo tương thích ngược chỉ gồm các trường tiếng Việt và mặc định etymology = false.
     */
    public RadicalFormula(
            String radical,
            String radicalMeaningVi,
            String other,
            String otherMeaningVi,
            String result,
            String resultMeaningVi
    ) {
        this(radical, radicalMeaningVi, "", other, otherMeaningVi, "", result, resultMeaningVi, "", false);
    }

    /**
     * Trả về nghĩa kết quả theo ngôn ngữ hiển thị (ưu tiên tiếng Anh khi không phải locale tiếng Việt).
     *
     * @param vietnamese true nếu giao diện đang ở tiếng Việt
     * @return chuỗi nghĩa tương ứng với ngôn ngữ hiện tại
     */
    public String localizedResultMeaning(boolean vietnamese) {
        if (vietnamese) {
            return resultMeaningVi;
        }
        return !resultMeaningEn.isBlank() ? resultMeaningEn : resultMeaningVi;
    }

    /**
     * Tạo chuỗi giải thích đầy đủ cho tooltip theo ngôn ngữ hiện tại.
     *
     * @param vietnamese true nếu giao diện đang ở tiếng Việt
     * @return chuỗi giải thích song ngữ không rò rỉ ngôn ngữ khác
     */
    public String localizedTooltip(boolean vietnamese) {
        String radMeaning = vietnamese ? radicalMeaningVi : (!radicalMeaningEn.isBlank() ? radicalMeaningEn : radicalMeaningVi);
        String othMeaning = vietnamese ? otherMeaningVi : (!otherMeaningEn.isBlank() ? otherMeaningEn : otherMeaningVi);
        String resMeaning = localizedResultMeaning(vietnamese);
        return radical + " (" + radMeaning + ") + " + other + " (" + othMeaning + ") = " + result + " (" + resMeaning + ")";
    }
}
