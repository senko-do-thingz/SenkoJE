package com.senkoje.application.dto;

import com.senkoje.domain.practice.MasteryStatus;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Bản tóm tắt tiến độ luyện tập và phân bố trạng thái thành thạo 4 mức thống nhất của một bộ thẻ,
 * phục vụ màn hình Chi tiết bộ thẻ (Deck Detail Hub) và trình khởi chạy chế độ học.
 *
 * @param deckId mã định danh của bộ thẻ
 * @param totalActiveCount tổng số thẻ đang hoạt động (không bị tạm ngưng) trong bộ thẻ
 * @param starredCount số thẻ đang hoạt động được đánh dấu sao
 * @param fsrsDueCount số thẻ đang hoạt động ở trạng thái NEW hoặc đã đến hạn ôn tập FSRS-6
 * @param unstudiedCount số thẻ ở trạng thái UNSTUDIED
 * @param stillLearningCount số thẻ ở trạng thái STILL_LEARNING
 * @param learnCompletedCount số thẻ ở trạng thái LEARN_COMPLETED
 * @param masteredCount số thẻ ở trạng thái MASTERED (đạt ngưỡng ổn định dài hạn FSRS-6)
 * @param masteryByCardId bản đồ bất biến ánh xạ mã thẻ hoạt động sang trạng thái thành thạo tương ứng
 */
public record DeckPracticeSummary(
        long deckId,
        int totalActiveCount,
        int starredCount,
        int fsrsDueCount,
        int unstudiedCount,
        int stillLearningCount,
        int learnCompletedCount,
        int masteredCount,
        Map<Long, MasteryStatus> masteryByCardId
) {

    /**
     * Đảm bảo toàn bộ số lượng đều hợp lệ và bản đồ trạng thái thành thạo là bất biến.
     */
    public DeckPracticeSummary {
        if (deckId <= 0) {
            throw new IllegalArgumentException("deckId must be positive: " + deckId);
        }
        if (totalActiveCount < 0
                || starredCount < 0
                || fsrsDueCount < 0
                || unstudiedCount < 0
                || stillLearningCount < 0
                || learnCompletedCount < 0
                || masteredCount < 0) {
            throw new IllegalArgumentException("DeckPracticeSummary counts must not be negative");
        }
        if (masteryByCardId == null || masteryByCardId.isEmpty()) {
            masteryByCardId = Map.of();
        } else {
            masteryByCardId = Collections.unmodifiableMap(new LinkedHashMap<>(masteryByCardId));
        }
    }

    /**
     * Tính tổng số thẻ chưa thành thạo (UNSTUDIED + STILL_LEARNING) dùng cho phạm vi UNMASTERED_ONLY.
     *
     * @return tổng số thẻ chưa thành thạo trong bộ thẻ
     */
    public int unmasteredCount() {
        return unstudiedCount + stillLearningCount;
    }

    /**
     * Lấy số lượng thẻ tương ứng với một trạng thái thành thạo cụ thể.
     *
     * @param status trạng thái thành thạo cần tra cứu
     * @return số lượng thẻ thuộc trạng thái đó
     */
    public int countByStatus(MasteryStatus status) {
        Objects.requireNonNull(status, "status must not be null");
        return switch (status) {
            case UNSTUDIED -> unstudiedCount;
            case STILL_LEARNING -> stillLearningCount;
            case LEARN_COMPLETED -> learnCompletedCount;
            case MASTERED -> masteredCount;
        };
    }

    /**
     * Trả về bản đồ bất biến chứa số lượng thẻ theo từng giá trị của {@link MasteryStatus}.
     *
     * @return bản đồ phân bố số lượng theo trạng thái thành thạo
     */
    public Map<MasteryStatus, Integer> masteryCounts() {
        Map<MasteryStatus, Integer> counts = new EnumMap<>(MasteryStatus.class);
        counts.put(MasteryStatus.UNSTUDIED, unstudiedCount);
        counts.put(MasteryStatus.STILL_LEARNING, stillLearningCount);
        counts.put(MasteryStatus.LEARN_COMPLETED, learnCompletedCount);
        counts.put(MasteryStatus.MASTERED, masteredCount);
        return Collections.unmodifiableMap(counts);
    }
}
