package com.senkoje.domain.practice;

import java.util.Objects;

/**
 * Một cặp ghép nối (gợi ý - đáp án đúng) bên trong câu hỏi nối cặp {@link TestQuestion.MatchingQuestion}.
 *
 * @param card thẻ học tập nguồn của cặp này
 * @param promptText nội dung cột gợi ý
 * @param answerText nội dung đáp án đúng cần nối ở cột lựa chọn
 */
public record MatchingPair(
        PracticeCard card,
        String promptText,
        String answerText
) {

    /**
     * Đảm bảo thẻ nguồn và nội dung cặp nối không bị null.
     */
    public MatchingPair {
        Objects.requireNonNull(card, "card must not be null");
        promptText = promptText == null ? "" : promptText;
        answerText = answerText == null ? "" : answerText;
    }

    /**
     * Trả về mã thẻ nguồn của cặp ghép nối.
     *
     * @return mã định danh thẻ
     */
    public long cardId() {
        return card.cardId();
    }
}
