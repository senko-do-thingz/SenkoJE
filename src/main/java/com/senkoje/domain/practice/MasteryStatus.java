package com.senkoje.domain.practice;

import java.util.Locale;

/**
 * Trạng thái thành thạo thống nhất 4 mức giữa lịch trình dài hạn FSRS-6
 * và tiến độ ngắn hạn của chế độ Learn.
 */
public enum MasteryStatus {
    UNSTUDIED,
    STILL_LEARNING,
    LEARN_COMPLETED,
    MASTERED;

    /**
     * Chuyển đổi mã chuỗi sang giá trị enum MasteryStatus tương ứng.
     *
     * @param code mã trạng thái thành thạo
     * @return giá trị MasteryStatus hợp lệ
     */
    public static MasteryStatus fromCode(String code) {
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("Mastery status code must not be blank");
        }
        return MasteryStatus.valueOf(code.trim().toUpperCase(Locale.ROOT));
    }
}
