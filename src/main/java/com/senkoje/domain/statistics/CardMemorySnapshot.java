package com.senkoje.domain.statistics;

import java.time.Instant;

/**
 * Ảnh chụp rút gọn trạng thái trí nhớ hiện tại của một thẻ đang hoạt động để dựng biểu đồ phân bố
 * độ ổn định, độ khó và xác suất nhớ lại hiện tại bằng FsrsMath.
 *
 * @param stability độ ổn định trí nhớ hiện tại tính theo ngày
 * @param difficulty độ khó ước lượng hiện tại trong đoạn [1.0, 10.0]
 * @param lastReviewedAt thời điểm ôn tập gần nhất (có thể null nếu dữ liệu cũ thiếu mốc thời gian)
 */
public record CardMemorySnapshot(
        double stability,
        double difficulty,
        Instant lastReviewedAt
) {

    /**
     * Kiểm tra các giá trị số học hợp lệ cho độ ổn định và độ khó.
     */
    public CardMemorySnapshot {
        if (!Double.isFinite(stability) || stability < 0.0) {
            throw new IllegalArgumentException("stability must be finite and non-negative");
        }
        if (!Double.isFinite(difficulty) || difficulty < 0.0) {
            throw new IllegalArgumentException("difficulty must be finite and non-negative");
        }
    }
}
