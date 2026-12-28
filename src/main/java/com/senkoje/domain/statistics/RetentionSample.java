package com.senkoje.domain.statistics;

import com.senkoje.domain.model.CardState;
import com.senkoje.domain.model.ReviewRating;
import java.util.Objects;

/**
 * Mẫu dữ liệu rút gọn của một lượt ôn tập dùng để tính toán tỷ lệ ghi nhớ thực tế trong tầng miền.
 *
 * @param previousState trạng thái thẻ trước lượt ôn tập
 * @param rating mức đánh giá người học chọn trong lượt ôn tập
 * @param previousStability độ ổn định trí nhớ trước lượt ôn tập tính theo ngày
 */
public record RetentionSample(
        CardState previousState,
        ReviewRating rating,
        double previousStability
) {

    /**
     * Kiểm tra tính hợp lệ của trạng thái, đánh giá và độ ổn định trước ôn tập.
     */
    public RetentionSample {
        Objects.requireNonNull(previousState, "previousState must not be null");
        Objects.requireNonNull(rating, "rating must not be null");
        if (!Double.isFinite(previousStability) || previousStability < 0.0) {
            throw new IllegalArgumentException("previousStability must be finite and non-negative");
        }
    }
}
