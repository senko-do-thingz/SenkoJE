package com.senkoje.domain.practice;

/**
 * Cấu hình bất biến điều khiển độ linh hoạt khi chấm đáp án gõ tay trong các chế độ luyện tập.
 *
 * @param acceptReadingForJapaneseTerm cho phép nhập cách đọc Kana thay cho từ Kanji trong chiều MEANING_TO_TERM / AUDIO_TO_TERM
 * @param allowKanaEquivalence cho phép xem Hiragana và Katakana tương đương nhau (chuyển qua Unicode thuần)
 * @param allowRomajiInput cho phép nhập Romaji và chuyển sang Kana qua ReadingNormalizer
 * @param ignoreVietnameseDiacritics cho phép bỏ qua dấu tiếng Việt (bao gồm đ -> d) khi chấm nghĩa
 * @param allowTypoTolerance cho phép sai tối đa 1 ký tự (khoảng cách Levenshtein <= 1) với từ >= 5 ký tự (NEAR_MATCH)
 * @param caseInsensitive bỏ qua sự khác biệt chữ hoa/chữ thường cho văn bản Latin
 * @param ignorePunctuation bỏ qua dấu câu cơ bản khi so sánh nghĩa hoặc từ tiếng Anh
 */
public record AnswerMatchOptions(
        boolean acceptReadingForJapaneseTerm,
        boolean allowKanaEquivalence,
        boolean allowRomajiInput,
        boolean ignoreVietnameseDiacritics,
        boolean allowTypoTolerance,
        boolean caseInsensitive,
        boolean ignorePunctuation
) {

    /**
     * Trả về cấu hình mặc định thân thiện cho các chế độ luyện tập (Learn / Test).
     *
     * @return cấu hình mặc định
     */
    public static AnswerMatchOptions defaults() {
        return new AnswerMatchOptions(true, true, true, true, true, true, true);
    }

    /**
     * Trả về cấu hình nghiêm ngặt, yêu cầu khớp chính xác hoàn toàn.
     *
     * @return cấu hình nghiêm ngặt
     */
    public static AnswerMatchOptions strict() {
        return new AnswerMatchOptions(false, false, false, false, false, false, false);
    }

    /**
     * Tạo bản sao với giá trị mới cho tùy chọn chấp nhận cách đọc tiếng Nhật.
     *
     * @param value giá trị mới
     * @return bản sao cấu hình đã cập nhật
     */
    public AnswerMatchOptions withAcceptReadingForJapaneseTerm(boolean value) {
        return new AnswerMatchOptions(
                value,
                allowKanaEquivalence,
                allowRomajiInput,
                ignoreVietnameseDiacritics,
                allowTypoTolerance,
                caseInsensitive,
                ignorePunctuation
        );
    }

    /**
     * Tạo bản sao với giá trị mới cho tùy chọn tương đương Hiragana/Katakana.
     *
     * @param value giá trị mới
     * @return bản sao cấu hình đã cập nhật
     */
    public AnswerMatchOptions withAllowKanaEquivalence(boolean value) {
        return new AnswerMatchOptions(
                acceptReadingForJapaneseTerm,
                value,
                allowRomajiInput,
                ignoreVietnameseDiacritics,
                allowTypoTolerance,
                caseInsensitive,
                ignorePunctuation
        );
    }

    /**
     * Tạo bản sao với giá trị mới cho tùy chọn nhập Romaji.
     *
     * @param value giá trị mới
     * @return bản sao cấu hình đã cập nhật
     */
    public AnswerMatchOptions withAllowRomajiInput(boolean value) {
        return new AnswerMatchOptions(
                acceptReadingForJapaneseTerm,
                allowKanaEquivalence,
                value,
                ignoreVietnameseDiacritics,
                allowTypoTolerance,
                caseInsensitive,
                ignorePunctuation
        );
    }

    /**
     * Tạo bản sao với giá trị mới cho tùy chọn bỏ qua dấu tiếng Việt.
     *
     * @param value giá trị mới
     * @return bản sao cấu hình đã cập nhật
     */
    public AnswerMatchOptions withIgnoreVietnameseDiacritics(boolean value) {
        return new AnswerMatchOptions(
                acceptReadingForJapaneseTerm,
                allowKanaEquivalence,
                allowRomajiInput,
                value,
                allowTypoTolerance,
                caseInsensitive,
                ignorePunctuation
        );
    }

    /**
     * Tạo bản sao với giá trị mới cho tùy chọn dung sai lỗi gõ nhẹ.
     *
     * @param value giá trị mới
     * @return bản sao cấu hình đã cập nhật
     */
    public AnswerMatchOptions withAllowTypoTolerance(boolean value) {
        return new AnswerMatchOptions(
                acceptReadingForJapaneseTerm,
                allowKanaEquivalence,
                allowRomajiInput,
                ignoreVietnameseDiacritics,
                value,
                caseInsensitive,
                ignorePunctuation
        );
    }
}
