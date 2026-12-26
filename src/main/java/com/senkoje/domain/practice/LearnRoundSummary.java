package com.senkoje.domain.practice;

import com.senkoje.domain.model.ReviewRating;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Bản tổng kết bất biến sau khi kết thúc (hoặc thoát giữa chừng) một vòng của {@link LearnRoundEngine}.
 *
 * @param roundIndex chỉ số vòng hiện tại (bắt đầu từ 0)
 * @param totalRounds tổng số vòng trong toàn phiên Learn
 * @param cardsInRound tổng số thẻ thuộc vòng hiện tại
 * @param masteredInRound số thẻ trong vòng hiện tại đã đạt Giai đoạn 2
 * @param totalAttempts tổng số lượt trả lời đã thực hiện trong vòng
 * @param correctAttempts tổng số lượt trả lời đúng trong vòng
 * @param accuracyPercent tỷ lệ chính xác theo phần trăm (0.0 đến 100.0)
 * @param outcomes danh sách kết quả chi tiết cho từng thẻ trong vòng
 * @param fsrsHandoffRatings ánh xạ cardId -> ReviewRating dành riêng cho các thẻ đủ chuẩn bàn giao FSRS-6 (Hợp đồng 2)
 */
public record LearnRoundSummary(
        int roundIndex,
        int totalRounds,
        int cardsInRound,
        int masteredInRound,
        int totalAttempts,
        int correctAttempts,
        double accuracyPercent,
        List<LearnCardOutcome> outcomes,
        Map<Long, ReviewRating> fsrsHandoffRatings
) {

    /**
     * Bảo vệ tính bất biến cho danh sách kết quả và bảng ánh xạ điểm FSRS-6.
     */
    public LearnRoundSummary {
        outcomes = outcomes == null ? List.of() : List.copyOf(outcomes);
        if (fsrsHandoffRatings == null || fsrsHandoffRatings.isEmpty()) {
            fsrsHandoffRatings = Map.of();
        } else {
            fsrsHandoffRatings = Collections.unmodifiableMap(new LinkedHashMap<>(fsrsHandoffRatings));
        }
    }
}
