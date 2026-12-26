package com.senkoje.domain.practice;

import com.senkoje.domain.model.ReviewRating;
import java.util.Objects;
import java.util.Optional;

/**
 * Kết quả chấm điểm chi tiết cho một mục thẻ bên trong đề kiểm tra.
 *
 * @param questionNumber số thứ tự câu hỏi trong đề
 * @param questionType loại câu hỏi của mục này
 * @param card thẻ học tập được đánh giá
 * @param correct true nếu người học trả lời đúng
 * @param submittedAnswer chuỗi câu trả lời người học đã nộp (rỗng nếu bỏ trống)
 * @param expectedAnswer đáp án chuẩn để hiển thị so sánh
 * @param matchResult chi tiết so khớp của AnswerMatcher (chỉ có ở câu WRITTEN)
 * @param eligibleFsrsRating mức đánh giá đủ chuẩn bàn giao FSRS-6 theo Hợp đồng 2 (luôn rỗng với TRUE_FALSE và MATCHING)
 */
public record TestItemGrade(
        int questionNumber,
        TestQuestionType questionType,
        PracticeCard card,
        boolean correct,
        String submittedAnswer,
        String expectedAnswer,
        AnswerMatchResult matchResult,
        Optional<ReviewRating> eligibleFsrsRating
) {

    /**
     * Đảm bảo các trường bắt buộc không bị null.
     */
    public TestItemGrade {
        Objects.requireNonNull(questionType, "questionType must not be null");
        Objects.requireNonNull(card, "card must not be null");
        submittedAnswer = submittedAnswer == null ? "" : submittedAnswer;
        expectedAnswer = expectedAnswer == null ? "" : expectedAnswer;
        eligibleFsrsRating = eligibleFsrsRating == null ? Optional.empty() : eligibleFsrsRating;
    }
}
