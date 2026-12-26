package com.senkoje.domain.practice;

import java.util.List;
import java.util.Objects;

/**
 * Kết quả bất biến sau khi chấm câu trả lời gõ tay bằng {@link AnswerMatcher}.
 *
 * @param kind phân loại mức độ khớp (EXACT_MATCH, NEAR_MATCH hoặc INCORRECT)
 * @param normalizedInput chuỗi người học nhập sau khi chuẩn hóa
 * @param matchedAnswer đáp án chuẩn khớp được (null nếu sai)
 * @param acceptedAnswers danh sách toàn bộ đáp án hợp lệ của thẻ theo chiều hỏi hiện tại
 * @param feedbackCode mã phản hồi phục vụ hiển thị thông báo đa ngôn ngữ
 * @param editDistance khoảng cách Levenshtein nhỏ nhất đo được (0 nếu khớp chính xác, -1 nếu không áp dụng)
 */
public record AnswerMatchResult(
        MatchKind kind,
        String normalizedInput,
        String matchedAnswer,
        List<String> acceptedAnswers,
        String feedbackCode,
        int editDistance
) {

    /**
     * Mức độ chính xác của câu trả lời người học.
     */
    public enum MatchKind {
        EXACT_MATCH,
        NEAR_MATCH,
        INCORRECT
    }

    /**
     * Bảo vệ tính bất biến và không null cho các trường kết quả.
     */
    public AnswerMatchResult {
        Objects.requireNonNull(kind, "kind must not be null");
        normalizedInput = normalizedInput == null ? "" : normalizedInput;
        acceptedAnswers = acceptedAnswers == null ? List.of() : List.copyOf(acceptedAnswers);
        Objects.requireNonNull(feedbackCode, "feedbackCode must not be null");
    }

    /**
     * Kiểm tra câu trả lời có được công nhận là đạt hay không (bao gồm khớp chính xác và gần đúng).
     *
     * @return true nếu kind là EXACT_MATCH hoặc NEAR_MATCH
     */
    public boolean isAccepted() {
        return kind == MatchKind.EXACT_MATCH || kind == MatchKind.NEAR_MATCH;
    }

    /**
     * Kiểm tra câu trả lời có khớp chính xác hoàn toàn hay không.
     *
     * @return true nếu kind là EXACT_MATCH
     */
    public boolean isExact() {
        return kind == MatchKind.EXACT_MATCH;
    }

    /**
     * Kiểm tra câu trả lời có thuộc diện gần đúng (lỗi gõ nhẹ) hay không.
     *
     * @return true nếu kind là NEAR_MATCH
     */
    public boolean isNearMatch() {
        return kind == MatchKind.NEAR_MATCH;
    }
}
