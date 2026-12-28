package com.senkoje.domain.fsrs;

import com.senkoje.domain.model.CardState;
import com.senkoje.domain.model.DeckSettings;
import com.senkoje.domain.model.LeechAction;
import com.senkoje.domain.model.ReviewRating;

/**
 * Chính sách thuần miền xác định khi nào một lượt ôn tập đánh dấu thẻ là thẻ khó nhớ (leech).
 * Quy tắc áp dụng cho thẻ đang ở trạng thái REVIEW bị đánh giá AGAIN:
 * kích hoạt lần đầu khi số lần quên mới (newLapses) chạm ngưỡng leechThreshold,
 * sau đó lặp lại sau mỗi max(1, leechThreshold / 2) lần quên bổ sung
 * (tương thích với hành vi chuẩn của các công cụ SRS phổ biến).
 * Khi leechThreshold bằng 0, tính năng phát hiện thẻ khó nhớ được tắt hoàn toàn.
 */
public class LeechPolicy {

    /**
     * Kết quả đánh giá chính sách thẻ khó nhớ cho một lượt ôn tập.
     *
     * @param triggered true nếu lượt ôn tập này kích hoạt cảnh báo thẻ khó nhớ
     * @param shouldSuspend true nếu cần đồng thời tạm ngưng thẻ theo cấu hình của bộ thẻ
     */
    public record LeechEvaluation(boolean triggered, boolean shouldSuspend) {

        public static final LeechEvaluation NOT_TRIGGERED = new LeechEvaluation(false, false);
    }

    /**
     * Kiểm tra một chuyển trạng thái ôn tập có kích hoạt cờ thẻ khó nhớ hay không.
     *
     * @param previousState trạng thái thẻ trước lượt ôn tập
     * @param rating mức đánh giá người học chọn
     * @param newLapses tổng số lần quên của thẻ sau lượt ôn tập này
     * @param leechThreshold ngưỡng phát hiện thẻ khó nhớ của bộ thẻ (0 để tắt)
     * @return true nếu lượt ôn tập kích hoạt cờ thẻ khó nhớ
     */
    public boolean isLeechTriggered(
            CardState previousState,
            ReviewRating rating,
            int newLapses,
            int leechThreshold
    ) {
        if (leechThreshold <= 0) {
            return false;
        }
        if (previousState != CardState.REVIEW || rating != ReviewRating.AGAIN) {
            return false;
        }
        if (newLapses < leechThreshold) {
            return false;
        }
        int repeatStep = Math.max(1, leechThreshold / 2);
        return (newLapses - leechThreshold) % repeatStep == 0;
    }

    /**
     * Đánh giá đồng thời việc kích hoạt cờ thẻ khó nhớ và nhu cầu tạm ngưng thẻ theo cấu hình bộ thẻ.
     *
     * @param previousState trạng thái thẻ trước lượt ôn tập
     * @param rating mức đánh giá người học chọn
     * @param newLapses tổng số lần quên sau lượt ôn tập
     * @param settings cấu hình bộ thẻ (trả về không kích hoạt nếu null)
     * @return kết quả đánh giá gồm cờ kích hoạt và cờ tạm ngưng
     */
    public LeechEvaluation evaluate(
            CardState previousState,
            ReviewRating rating,
            int newLapses,
            DeckSettings settings
    ) {
        if (settings == null) {
            return LeechEvaluation.NOT_TRIGGERED;
        }
        boolean triggered = isLeechTriggered(previousState, rating, newLapses, settings.leechThreshold());
        if (!triggered) {
            return LeechEvaluation.NOT_TRIGGERED;
        }
        boolean shouldSuspend = settings.leechAction() == LeechAction.SUSPEND;
        return new LeechEvaluation(true, shouldSuspend);
    }
}
