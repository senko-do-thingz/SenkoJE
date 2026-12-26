package com.senkoje.domain.model;

import java.time.Instant;
import java.util.Objects;

/**
 * Bản ghi tiến độ nắm vững ngắn hạn của một thẻ học tập trong chế độ Learn.
 *
 * @param cardId mã thẻ tương ứng (phải dương)
 * @param stage giai đoạn học hiện tại (0: chưa học, 1: quen thuộc, 2: đã hoàn thành vòng Learn)
 * @param consecutiveCorrect số lần trả lời đúng liên tiếp hiện tại
 * @param totalAttempts tổng số lượt trả lời đã thực hiện trong chế độ Learn
 * @param totalCorrect tổng số lượt trả lời đúng trong chế độ Learn
 * @param lastPracticedAt thời điểm luyện tập gần nhất của thẻ (có thể null)
 * @param updatedAt thời điểm cập nhật bản ghi gần nhất
 */
public record CardLearnProgress(
        long cardId,
        int stage,
        int consecutiveCorrect,
        int totalAttempts,
        int totalCorrect,
        Instant lastPracticedAt,
        Instant updatedAt
) {

    public static final int STAGE_UNSEEN = 0;
    public static final int STAGE_FAMILIAR = 1;
    public static final int STAGE_MASTERED = 2;

    /**
     * Xác thực các ràng buộc miền tương ứng với lược đồ bảng card_learn_progress.
     */
    public CardLearnProgress {
        if (cardId <= 0) {
            throw new IllegalArgumentException("cardId must be positive: " + cardId);
        }
        if (stage < STAGE_UNSEEN || stage > STAGE_MASTERED) {
            throw new IllegalArgumentException("stage must be between 0 and 2: " + stage);
        }
        if (consecutiveCorrect < 0) {
            throw new IllegalArgumentException("consecutiveCorrect must not be negative: " + consecutiveCorrect);
        }
        if (totalAttempts < 0) {
            throw new IllegalArgumentException("totalAttempts must not be negative: " + totalAttempts);
        }
        if (totalCorrect < 0) {
            throw new IllegalArgumentException("totalCorrect must not be negative: " + totalCorrect);
        }
        updatedAt = Objects.requireNonNull(updatedAt, "updatedAt must not be null");
    }

    /**
     * Tạo bản ghi tiến độ Learn khởi đầu ở giai đoạn chưa học (stage 0) cho một thẻ.
     *
     * @param cardId mã thẻ tương ứng
     * @param now thời điểm khởi tạo
     * @return bản ghi CardLearnProgress mặc định
     */
    public static CardLearnProgress initial(long cardId, Instant now) {
        return new CardLearnProgress(cardId, STAGE_UNSEEN, 0, 0, 0, null, now);
    }
}
