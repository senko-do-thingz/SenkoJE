package com.senkoje.domain.repository;

import com.senkoje.domain.model.RadicalMasteryStatus;
import com.senkoje.domain.model.RadicalProgress;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Hợp đồng kho lưu trữ tiến độ học tập và lịch sử xem gần đây của 214 bộ thủ Khang Hy.
 */
public interface RadicalProgressRepository {

    /**
     * Nạp toàn bộ bản ghi tiến độ học bộ thủ đã lưu.
     *
     * @return danh sách tiến độ bộ thủ
     */
    List<RadicalProgress> findAll();

    /**
     * Tìm bản ghi tiến độ theo số thứ tự bộ thủ (1..214).
     *
     * @param radicalNumber số thứ tự bộ thủ
     * @return tiến độ nếu đã tồn tại
     */
    Optional<RadicalProgress> findByRadicalNumber(int radicalNumber);

    /**
     * Cập nhật hoặc chèn mới trạng thái nắm vững cho một bộ thủ.
     *
     * @param radicalNumber số thứ tự bộ thủ (1..214)
     * @param status trạng thái nắm vững mới
     * @param updatedAt thời điểm cập nhật
     * @return bản ghi tiến độ sau khi lưu
     */
    RadicalProgress upsertStatus(int radicalNumber, RadicalMasteryStatus status, Instant updatedAt);

    /**
     * Cập nhật hoặc chèn mới hàng loạt trạng thái nắm vững cho nhiều bộ thủ trong một giao dịch nguyên tử.
     *
     * @param radicalNumbers danh sách số thứ tự bộ thủ (1..214)
     * @param status trạng thái nắm vững mới cần áp dụng
     * @param updatedAt thời điểm cập nhật
     */
    void upsertBatchStatus(List<Integer> radicalNumbers, RadicalMasteryStatus status, Instant updatedAt);

    /**
     * Ghi nhận thời điểm mở xem gần nhất cho một bộ thủ mà không làm mất trạng thái nắm vững hiện có.
     *
     * @param radicalNumber số thứ tự bộ thủ (1..214)
     * @param viewedAt thời điểm mở xem
     * @return bản ghi tiến độ sau khi cập nhật
     */
    RadicalProgress recordViewed(int radicalNumber, Instant viewedAt);
}
