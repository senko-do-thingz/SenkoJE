package com.senkoje.domain.fsrs;

import com.senkoje.domain.model.ReviewLog;
import com.senkoje.domain.model.ReviewState;
import java.time.Duration;
import java.util.Objects;

/**
 * Kết quả bất biến của một phép tính lập lịch FSRS-6 gồm trạng thái tiếp theo,
 * bản ghi nhật ký ôn tập tương ứng, khoảng thời gian đến lần ôn kế tiếp và kết quả phát hiện thẻ khó nhớ.
 *
 * @param nextState trạng thái lập lịch FSRS-6 mới của thẻ
 * @param reviewLog bản ghi nhật ký ôn tập bất biến cần lưu
 * @param scheduledInterval khoảng thời gian chờ đến thời điểm đến hạn tiếp theo
 * @param leechTriggered true nếu lượt ôn tập này kích hoạt phát hiện thẻ khó nhớ (leech)
 * @param leechSuspended true nếu thẻ đồng thời bị tạm ngưng tự động theo hành động leech của bộ thẻ
 */
public record SchedulingResult(
        ReviewState nextState,
        ReviewLog reviewLog,
        Duration scheduledInterval,
        boolean leechTriggered,
        boolean leechSuspended
) {

    /**
     * Đảm bảo các thành phần kết quả lập lịch không bị null hoặc âm.
     */
    public SchedulingResult {
        Objects.requireNonNull(nextState, "nextState must not be null");
        Objects.requireNonNull(reviewLog, "reviewLog must not be null");
        Objects.requireNonNull(scheduledInterval, "scheduledInterval must not be null");
        if (scheduledInterval.isNegative()) {
            throw new IllegalArgumentException("scheduledInterval must not be negative");
        }
    }

    /**
     * Hàm khởi tạo tương thích ngược cho bộ lập lịch FSRS-6 thuần túy khi chưa áp dụng chính sách leech.
     */
    public SchedulingResult(
            ReviewState nextState,
            ReviewLog reviewLog,
            Duration scheduledInterval
    ) {
        this(nextState, reviewLog, scheduledInterval, false, false);
    }
}
