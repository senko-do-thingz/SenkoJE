package com.senkoje.domain.practice;

import com.senkoje.domain.model.CardState;
import com.senkoje.domain.model.ReviewState;
import java.util.Objects;

/**
 * Bộ phân giải trạng thái thành thạo 4 mức thống nhất theo Hợp đồng 1.
 * Đảm bảo sự ưu tiên tất định giữa lịch sử ôn tập dài hạn FSRS-6 và tiến độ
 * ngắn hạn của chế độ Learn nhằm tránh nghịch lý hạ bậc khi đưa thẻ vào FSRS-6.
 */
public class MasteryStatusResolver {

    /**
     * Ngưỡng độ ổn định trí nhớ FSRS-6 (tính theo ngày) để một thẻ ở trạng thái REVIEW
     * được công nhận là đã thành thạo dài hạn.
     */
    public static final double FSRS_MASTERED_STABILITY_DAYS = 21.0;

    /**
     * Xác định trạng thái thành thạo thống nhất từ trạng thái FSRS-6 và giai đoạn Learn hiện tại.
     *
     * @param reviewState trạng thái FSRS-6 của thẻ (có thể null nếu chưa có bản ghi)
     * @param learnStage giai đoạn trong chế độ Learn (0, 1, 2 hoặc null nếu chưa luyện)
     * @return trạng thái {@link MasteryStatus} tương ứng
     */
    public MasteryStatus resolve(ReviewState reviewState, Integer learnStage) {
        // Nếu thẻ đã có lịch sử ôn tập FSRS-6 (repetitions > 0), trạng thái FSRS-6 luôn được ưu tiên
        if (reviewState != null && reviewState.repetitions() > 0) {
            if (reviewState.state() == CardState.REVIEW
                    && reviewState.stability() >= FSRS_MASTERED_STABILITY_DAYS) {
                return MasteryStatus.MASTERED;
            }
            return MasteryStatus.STILL_LEARNING;
        }

        // Nếu thẻ chưa từng ôn FSRS-6 (null hoặc repetitions == 0), suy luận từ tiến độ Learn Mode
        if (learnStage != null && learnStage >= 2) {
            return MasteryStatus.LEARN_COMPLETED;
        }
        if (learnStage != null && learnStage == 1) {
            return MasteryStatus.STILL_LEARNING;
        }
        return MasteryStatus.UNSTUDIED;
    }

    /**
     * Kiểm tra một trạng thái thành thạo có thuộc nhóm chưa thành thạo dùng cho bộ lọc
     * {@link CardScope#UNMASTERED_ONLY} hay không.
     *
     * @param status trạng thái thành thạo đã phân giải
     * @return true nếu trạng thái là UNSTUDIED hoặc STILL_LEARNING
     */
    public boolean isUnmastered(MasteryStatus status) {
        Objects.requireNonNull(status, "status must not be null");
        return status == MasteryStatus.UNSTUDIED || status == MasteryStatus.STILL_LEARNING;
    }

    /**
     * Kiểm tra trực tiếp thẻ có thuộc phạm vi chưa thành thạo dựa trên dữ liệu FSRS-6 và Learn.
     *
     * @param reviewState trạng thái FSRS-6 của thẻ (có thể null)
     * @param learnStage giai đoạn Learn hiện tại (có thể null)
     * @return true nếu trạng thái phân giải là UNSTUDIED hoặc STILL_LEARNING
     */
    public boolean isUnmastered(ReviewState reviewState, Integer learnStage) {
        return isUnmastered(resolve(reviewState, learnStage));
    }
}
