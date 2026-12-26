package com.senkoje.application.dto;

/**
 * Kết quả tổng hợp sau khi bàn giao an toàn các thẻ luyện tập đủ điều kiện sang lịch trình FSRS-6
 * theo Hợp đồng 2 (chỉ chấp nhận thẻ NEW hoặc đã đến hạn due_at <= now, không bao giờ ôn sớm thẻ REVIEW).
 *
 * @param eligibleCount tổng số thẻ đủ điều kiện bàn giao FSRS-6 (NEW hoặc due_at <= now và không tạm ngưng)
 * @param syncedCount số thẻ đã ghi nhận thành công vào FSRS-6 với sessionId = null
 * @param quotaSkippedCount số thẻ đủ điều kiện nhưng bị bỏ qua do đã chạm hạn mức ngày của bộ thẻ
 * @param ineligibleSkippedCount số thẻ bị bỏ qua vì không đủ điều kiện (thẻ REVIEW chưa đến hạn, bị tạm ngưng
 *                               hoặc thuộc câu hỏi không được phép bàn giao theo Hợp đồng 2)
 */
public record FsrsHandoffResult(
        int eligibleCount,
        int syncedCount,
        int quotaSkippedCount,
        int ineligibleSkippedCount
) {

    /**
     * Xác thực toàn bộ bộ đếm đều không âm để bảo vệ tính nhất quán của báo cáo bàn giao.
     */
    public FsrsHandoffResult {
        if (eligibleCount < 0) {
            throw new IllegalArgumentException("eligibleCount must not be negative: " + eligibleCount);
        }
        if (syncedCount < 0) {
            throw new IllegalArgumentException("syncedCount must not be negative: " + syncedCount);
        }
        if (quotaSkippedCount < 0) {
            throw new IllegalArgumentException("quotaSkippedCount must not be negative: " + quotaSkippedCount);
        }
        if (ineligibleSkippedCount < 0) {
            throw new IllegalArgumentException("ineligibleSkippedCount must not be negative: " + ineligibleSkippedCount);
        }
    }

    /**
     * Trả về kết quả bàn giao rỗng khi không có thẻ ứng viên nào để xử lý.
     *
     * @return kết quả rỗng với toàn bộ bộ đếm bằng 0
     */
    public static FsrsHandoffResult empty() {
        return new FsrsHandoffResult(0, 0, 0, 0);
    }

    /**
     * Kiểm tra xem có ít nhất một thẻ đã được đồng bộ thành công sang FSRS-6 hay không.
     *
     * @return true nếu syncedCount > 0
     */
    public boolean hasSyncedCards() {
        return syncedCount > 0;
    }

    /**
     * Kiểm tra xem có thẻ nào bị bỏ qua vì chạm hạn mức ngày hay không.
     *
     * @return true nếu quotaSkippedCount > 0
     */
    public boolean hasQuotaSkippedCards() {
        return quotaSkippedCount > 0;
    }
}
