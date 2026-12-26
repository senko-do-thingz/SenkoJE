package com.senkoje.domain.practice;

import com.senkoje.domain.model.ReviewRating;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Báo cáo chấm điểm bất biến do {@link TestGrader} trả về sau khi chấm xong toàn bộ đề kiểm tra.
 *
 * @param totalItems tổng số mục thẻ trong đề
 * @param correctItems số mục trả lời đúng
 * @param scorePercent điểm phần trăm (từ 0.0 đến 100.0)
 * @param itemGrades danh sách kết quả chi tiết từng mục theo đúng thứ tự đề
 * @param missedCards danh sách các thẻ trả lời sai (không trùng lặp) phục vụ làm lại hoặc luyện Learn
 * @param breakdownByType thống kê số câu đúng và tổng số câu theo từng loại câu hỏi
 * @param eligibleFsrsRatings ánh xạ cardId -> ReviewRating hợp lệ theo Hợp đồng 2 (loại trừ TRUE_FALSE và MATCHING)
 */
public record TestGradeReport(
        int totalItems,
        int correctItems,
        double scorePercent,
        List<TestItemGrade> itemGrades,
        List<PracticeCard> missedCards,
        Map<TestQuestionType, TypeScoreBreakdown> breakdownByType,
        Map<Long, ReviewRating> eligibleFsrsRatings
) {

    /**
     * Thống kê tổng số mục và số mục trả lời đúng cho một loại câu hỏi cụ thể.
     *
     * @param total tổng số mục thuộc loại câu hỏi này
     * @param correct số mục trả lời đúng
     */
    public record TypeScoreBreakdown(int total, int correct) {

        /**
         * Tính tỷ lệ phần trăm chính xác của loại câu hỏi này.
         *
         * @return tỷ lệ phần trăm từ 0.0 đến 100.0
         */
        public double accuracyPercent() {
            return total == 0 ? 0.0 : (correct * 100.0) / total;
        }
    }

    /**
     * Bảo vệ tính bất biến cho các danh sách và bảng ánh xạ trong báo cáo chấm điểm.
     */
    public TestGradeReport {
        itemGrades = itemGrades == null ? List.of() : List.copyOf(itemGrades);
        missedCards = missedCards == null ? List.of() : List.copyOf(missedCards);
        if (breakdownByType == null || breakdownByType.isEmpty()) {
            breakdownByType = Map.of();
        } else {
            breakdownByType = Collections.unmodifiableMap(new LinkedHashMap<>(breakdownByType));
        }
        if (eligibleFsrsRatings == null || eligibleFsrsRatings.isEmpty()) {
            eligibleFsrsRatings = Map.of();
        } else {
            eligibleFsrsRatings = Collections.unmodifiableMap(new LinkedHashMap<>(eligibleFsrsRatings));
        }
    }
}
