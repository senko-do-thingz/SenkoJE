package com.senkoje.domain.statistics;

import java.time.LocalDate;
import java.util.Objects;

/**
 * Thống kê hoạt động ôn tập FSRS-6 trong một ngày địa phương cụ thể.
 *
 * @param day ngày địa phương
 * @param reviewCount tổng số lượt ôn tập FSRS-6 trong ngày
 * @param totalResponseTimeMs tổng thời gian phản hồi (mili giây) của các lượt có ghi nhận thời gian
 * @param timedReviewCount số lượt ôn tập trong ngày có ghi nhận response_time_ms khác null
 */
public record DailyReviewActivity(
        LocalDate day,
        int reviewCount,
        long totalResponseTimeMs,
        int timedReviewCount
) {

    /**
     * Kiểm tra tính hợp lệ của ngày và các bộ đếm không âm.
     */
    public DailyReviewActivity {
        Objects.requireNonNull(day, "day must not be null");
        if (reviewCount < 0) {
            throw new IllegalArgumentException("reviewCount must not be negative");
        }
        if (totalResponseTimeMs < 0L) {
            throw new IllegalArgumentException("totalResponseTimeMs must not be negative");
        }
        if (timedReviewCount < 0 || timedReviewCount > reviewCount) {
            throw new IllegalArgumentException("timedReviewCount must be between 0 and reviewCount");
        }
    }

    /**
     * Hàm khởi tạo tiện lợi khi mọi lượt ôn tập trong ngày đều có thời gian phản hồi.
     *
     * @param day ngày địa phương
     * @param reviewCount số lượt ôn tập
     * @param totalResponseTimeMs tổng thời gian phản hồi tính bằng mili giây
     */
    public DailyReviewActivity(LocalDate day, int reviewCount, long totalResponseTimeMs) {
        this(day, reviewCount, totalResponseTimeMs, reviewCount);
    }

    /**
     * Trả về tổng thời gian ôn tập trong ngày tính bằng giây.
     *
     * @return tổng thời gian ôn tập theo giây
     */
    public double totalTimeSeconds() {
        return totalResponseTimeMs / 1000.0;
    }
}
