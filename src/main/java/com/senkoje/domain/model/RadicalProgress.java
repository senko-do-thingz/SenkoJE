package com.senkoje.domain.model;

import java.time.Instant;
import java.util.Objects;

/**
 * Bản ghi tiến độ học tập và thời điểm mở xem gần nhất của một bộ thủ Khang Hy.
 *
 * @param radicalNumber số thứ tự bộ thủ Khang Hy (1..214)
 * @param status trạng thái nắm vững hiện tại
 * @param lastViewedAt thời điểm người học mở xem bộ thủ gần nhất (có thể null)
 * @param updatedAt thời điểm cập nhật bản ghi gần nhất
 */
public record RadicalProgress(
        int radicalNumber,
        RadicalMasteryStatus status,
        Instant lastViewedAt,
        Instant updatedAt
) {

    public RadicalProgress {
        if (radicalNumber < 1 || radicalNumber > 214) {
            throw new IllegalArgumentException("radicalNumber must be between 1 and 214: " + radicalNumber);
        }
        status = Objects.requireNonNull(status, "status must not be null");
        updatedAt = Objects.requireNonNull(updatedAt, "updatedAt must not be null");
    }
}
