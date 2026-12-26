package com.senkoje.domain.repository;

import com.senkoje.domain.model.CardLearnProgress;
import java.util.Map;
import java.util.Optional;

/**
 * Giao diện kho lưu trữ tiến độ nắm vững ngắn hạn của từng thẻ trong chế độ Learn.
 */
public interface CardLearnProgressRepository {

    /**
     * Lưu mới hoặc cập nhật tiến độ Learn hiện tại cho một thẻ theo mã thẻ.
     *
     * @param progress bản ghi tiến độ Learn cần lưu
     * @return bản ghi tiến độ đã được lưu
     */
    CardLearnProgress upsert(CardLearnProgress progress);

    /**
     * Tìm tiến độ Learn của một thẻ theo mã thẻ.
     *
     * @param cardId mã thẻ
     * @return tiến độ Learn nếu đã tồn tại
     */
    Optional<CardLearnProgress> findByCardId(long cardId);

    /**
     * Nạp toàn bộ tiến độ Learn của các thẻ thuộc một bộ thẻ theo dạng bản đồ theo mã thẻ.
     * Chỉ chứa các mã thẻ đã có bản ghi trong bảng card_learn_progress.
     *
     * @param deckId mã bộ thẻ
     * @return bản đồ ánh xạ từ mã thẻ sang tiến độ Learn tương ứng
     */
    Map<Long, CardLearnProgress> findByDeckId(long deckId);

    /**
     * Đặt lại (xóa toàn bộ) tiến độ Learn của mọi thẻ thuộc một bộ thẻ xác định.
     *
     * @param deckId mã bộ thẻ cần đặt lại tiến độ
     * @return số bản ghi tiến độ đã được xóa
     */
    int resetByDeckId(long deckId);

    /**
     * Xóa bản ghi tiến độ Learn của một thẻ cụ thể.
     *
     * @param cardId mã thẻ cần xóa tiến độ
     * @return true nếu có bản ghi bị xóa
     */
    boolean deleteByCardId(long cardId);
}
