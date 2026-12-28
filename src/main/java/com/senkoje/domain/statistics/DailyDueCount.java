package com.senkoje.domain.statistics;

import java.time.LocalDate;
import java.util.Objects;

/**
 * Số lượng thẻ đến hạn trong một ngày địa phương cụ thể, phân tách giữa thẻ ôn tập dài hạn và thẻ đang học ngắn hạn.
 *
 * @param day ngày địa phương đến hạn
 * @param reviewCount số thẻ ở trạng thái REVIEW đến hạn
 * @param learningCount số thẻ ở trạng thái LEARNING hoặc RELEARNING đến hạn
 */
public record DailyDueCount(
        LocalDate day,
        int reviewCount,
        int learningCount
) {

    /**
     * Kiểm tra tính hợp lệ của ngày và các bộ đếm không âm.
     */
    public DailyDueCount {
        Objects.requireNonNull(day, "day must not be null");
        if (reviewCount < 0) {
            throw new IllegalArgumentException("reviewCount must not be negative");
        }
        if (learningCount < 0) {
            throw new IllegalArgumentException("learningCount must not be negative");
        }
    }

    /**
     * Trả về tổng số thẻ đến hạn trong ngày (cả ôn tập dài hạn lẫn học ngắn hạn).
     *
     * @return tổng số thẻ đến hạn
     */
    public int totalCount() {
        return reviewCount + learningCount;
    }
}
