package com.senkoje.domain.statistics;

/**
 * Phân bổ trạng thái trưởng thành của tập thẻ thành 6 nhóm loại trừ lẫn nhau.
 * Thẻ bị tạm ngưng (suspended) chỉ được tính vào suspendedCount để tổng 6 nhóm luôn bằng tổng số thẻ.
 * Trong nhóm thẻ REVIEW đang hoạt động, thẻ trẻ có stability < 21 ngày và thẻ trưởng thành có stability >= 21 ngày.
 *
 * @param newCount số thẻ chưa học (NEW, không bị tạm ngưng)
 * @param learningCount số thẻ đang học ngắn hạn (LEARNING, không bị tạm ngưng)
 * @param relearningCount số thẻ đang học lại (RELEARNING, không bị tạm ngưng)
 * @param youngReviewCount số thẻ ôn tập trẻ (REVIEW với stability < 21 ngày, không bị tạm ngưng)
 * @param matureReviewCount số thẻ ôn tập trưởng thành (REVIEW với stability >= 21 ngày, không bị tạm ngưng)
 * @param suspendedCount số thẻ đang bị tạm ngưng (suspended = 1)
 */
public record MaturityBreakdown(
        int newCount,
        int learningCount,
        int relearningCount,
        int youngReviewCount,
        int matureReviewCount,
        int suspendedCount
) {

    /**
     * Kiểm tra toàn bộ 6 bộ đếm đều không âm.
     */
    public MaturityBreakdown {
        if (newCount < 0) {
            throw new IllegalArgumentException("newCount must not be negative");
        }
        if (learningCount < 0) {
            throw new IllegalArgumentException("learningCount must not be negative");
        }
        if (relearningCount < 0) {
            throw new IllegalArgumentException("relearningCount must not be negative");
        }
        if (youngReviewCount < 0) {
            throw new IllegalArgumentException("youngReviewCount must not be negative");
        }
        if (matureReviewCount < 0) {
            throw new IllegalArgumentException("matureReviewCount must not be negative");
        }
        if (suspendedCount < 0) {
            throw new IllegalArgumentException("suspendedCount must not be negative");
        }
    }

    /**
     * Tạo đối tượng phân bổ rỗng với tất cả bộ đếm bằng 0.
     *
     * @return MaturityBreakdown rỗng
     */
    public static MaturityBreakdown empty() {
        return new MaturityBreakdown(0, 0, 0, 0, 0, 0);
    }

    /**
     * Trả về tổng số thẻ trên cả 6 nhóm.
     *
     * @return tổng số thẻ
     */
    public int totalCards() {
        return newCount + learningCount + relearningCount + youngReviewCount + matureReviewCount + suspendedCount;
    }

    /**
     * Trả về tổng số thẻ đang hoạt động (không bị tạm ngưng).
     *
     * @return tổng số thẻ hoạt động
     */
    public int activeCards() {
        return totalCards() - suspendedCount;
    }

    /**
     * Trả về tổng số thẻ đang ở trạng thái REVIEW (cả trẻ lẫn trưởng thành).
     *
     * @return tổng số thẻ ôn tập dài hạn
     */
    public int reviewCount() {
        return youngReviewCount + matureReviewCount;
    }

    /**
     * Kiểm tra xem tập thẻ có hoàn toàn rỗng hay không.
     *
     * @return true nếu không có thẻ nào
     */
    public boolean isEmpty() {
        return totalCards() == 0;
    }
}
