package com.senkoje.domain.statistics;

import java.util.Optional;

/**
 * Kết quả tỷ lệ ghi nhớ thực tế cho một nhóm lượt ôn tập kèm kích thước mẫu.
 *
 * @param passedCount số lượt ôn tập đạt yêu cầu (đánh giá Hard, Good hoặc Easy)
 * @param totalCount tổng số lượt ôn tập hợp lệ trong nhóm
 */
public record RetentionRate(int passedCount, int totalCount) {

    /**
     * Kiểm tra các ràng buộc không âm và số lượt đạt không vượt quá tổng mẫu.
     */
    public RetentionRate {
        if (passedCount < 0) {
            throw new IllegalArgumentException("passedCount must not be negative");
        }
        if (totalCount < 0) {
            throw new IllegalArgumentException("totalCount must not be negative");
        }
        if (passedCount > totalCount) {
            throw new IllegalArgumentException("passedCount must not exceed totalCount");
        }
    }

    /**
     * Tạo đối tượng tỷ lệ ghi nhớ rỗng với cỡ mẫu bằng 0.
     *
     * @return RetentionRate rỗng
     */
    public static RetentionRate empty() {
        return new RetentionRate(0, 0);
    }

    /**
     * Tính tỷ lệ ghi nhớ trong đoạn [0.0, 1.0], trả về rỗng khi cỡ mẫu nhỏ hơn 1.
     *
     * @return Optional chứa tỷ lệ đạt hoặc rỗng khi chưa có mẫu nào
     */
    public Optional<Double> passRate() {
        if (totalCount < 1) {
            return Optional.empty();
        }
        return Optional.of((double) passedCount / totalCount);
    }

    /**
     * Trả về số lượt quên thẻ (Again) trong nhóm.
     *
     * @return số lượt không đạt
     */
    public int failedCount() {
        return totalCount - passedCount;
    }

    /**
     * Trả về kích thước mẫu của nhóm ôn tập.
     *
     * @return tổng số lượt ôn tập trong nhóm
     */
    public int sampleSize() {
        return totalCount;
    }

    /**
     * Kiểm tra xem nhóm có ít nhất một lượt ôn tập để tính tỷ lệ hay không.
     *
     * @return true nếu có dữ liệu
     */
    public boolean hasData() {
        return totalCount > 0;
    }
}
