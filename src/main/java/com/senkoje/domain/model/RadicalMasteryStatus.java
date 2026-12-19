package com.senkoje.domain.model;

/**
 * Trạng thái nắm vững của người học đối với từng bộ thủ Khang Hy.
 */
public enum RadicalMasteryStatus {
    UNLEARNED,
    LEARNING,
    MASTERED;

    /**
     * Chuyển vòng trạng thái học bộ thủ theo trình tự: Chưa học -> Đang học -> Đã thuộc -> Chưa học.
     *
     * @return trạng thái kế tiếp
     */
    public RadicalMasteryStatus nextStatus() {
        return switch (this) {
            case UNLEARNED -> LEARNING;
            case LEARNING -> MASTERED;
            case MASTERED -> UNLEARNED;
        };
    }
}
