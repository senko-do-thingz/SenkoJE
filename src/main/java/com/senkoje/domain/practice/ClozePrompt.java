package com.senkoje.domain.practice;

import java.util.Objects;

/**
 * Câu hỏi điền khuyết ngữ cảnh được trích trực tiếp từ câu ví dụ nguyên văn của thẻ học tập.
 *
 * @param maskedSentence câu ví dụ đã che từ mục tiêu bằng chuỗi [____]
 * @param translation bản dịch nghĩa của câu ví dụ đi kèm (chuỗi rỗng nếu không có)
 * @param expectedAnswer từ hoặc cụm từ chính xác cần điền vào chỗ trống
 */
public record ClozePrompt(
        String maskedSentence,
        String translation,
        String expectedAnswer
) {

    /**
     * Đảm bảo các trường cốt lõi của câu điền khuyết hợp lệ và không null.
     */
    public ClozePrompt {
        Objects.requireNonNull(maskedSentence, "maskedSentence must not be null");
        Objects.requireNonNull(expectedAnswer, "expectedAnswer must not be null");
        translation = translation == null ? "" : translation.trim();
    }
}
