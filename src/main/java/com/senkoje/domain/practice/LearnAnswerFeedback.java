package com.senkoje.domain.practice;

import java.util.Objects;

/**
 * Phản hồi tức thì sau mỗi lượt trả lời, bỏ qua hoặc ghi đè kết quả trong {@link LearnRoundEngine}.
 *
 * @param cardId mã thẻ vừa xử lý
 * @param stepType loại bước kiểm tra vừa thực hiện
 * @param correct true nếu lượt trả lời được công nhận đúng
 * @param matchResult chi tiết so khớp từ AnswerMatcher (có thể null với MCQ hoặc SELF_CHECK)
 * @param expectedAnswer đáp án chuẩn của câu hỏi
 * @param previousStage giai đoạn của thẻ trước lượt trả lời
 * @param newStage giai đoạn của thẻ sau lượt trả lời
 * @param requeued true nếu thẻ bị trả lời sai và được đẩy lại vào hàng đợi của vòng hiện tại
 * @param roundCompleted true nếu toàn bộ thẻ trong vòng hiện tại đã đạt Giai đoạn 2
 */
public record LearnAnswerFeedback(
        long cardId,
        LearnStepType stepType,
        boolean correct,
        AnswerMatchResult matchResult,
        String expectedAnswer,
        int previousStage,
        int newStage,
        boolean requeued,
        boolean roundCompleted
) {

    /**
     * Đảm bảo các trường mô tả phản hồi hợp lệ.
     */
    public LearnAnswerFeedback {
        Objects.requireNonNull(stepType, "stepType must not be null");
        expectedAnswer = expectedAnswer == null ? "" : expectedAnswer;
    }
}
