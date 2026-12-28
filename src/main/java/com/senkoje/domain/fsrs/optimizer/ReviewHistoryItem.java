package com.senkoje.domain.fsrs.optimizer;

import com.senkoje.domain.model.CardState;
import com.senkoje.domain.model.ReviewLog;
import com.senkoje.domain.model.ReviewRating;
import java.time.Instant;
import java.util.Objects;

/**
 * Bản ghi đầu vào đại diện cho một lượt ôn tập lịch sử dùng để tối ưu hóa 21 trọng số FSRS-6.
 * Bộ tối ưu luôn tự tính lại số ngày trôi qua từ các mốc thời gian và không tin cậy cột elapsed_days đã lưu.
 *
 * @param cardId mã định danh thẻ được ôn tập
 * @param reviewedAt thời điểm thực hiện lượt ôn tập
 * @param rating mức đánh giá từ 1 đến 4 của người học
 * @param previousState trạng thái thẻ trước lượt ôn tập (có thể null khi không có siêu dữ liệu trạng thái)
 */
public record ReviewHistoryItem(
        long cardId,
        Instant reviewedAt,
        ReviewRating rating,
        CardState previousState
) {

    /**
     * Kiểm tra các trường bắt buộc của bản ghi lịch sử ôn tập.
     */
    public ReviewHistoryItem {
        Objects.requireNonNull(reviewedAt, "reviewedAt must not be null");
        Objects.requireNonNull(rating, "rating must not be null");
    }

    /**
     * Khởi tạo bản ghi lịch sử ôn tập tối giản với ba trường cốt lõi không kèm trạng thái trước đó.
     *
     * @param cardId mã định danh thẻ được ôn tập
     * @param reviewedAt thời điểm thực hiện lượt ôn tập
     * @param rating mức đánh giá từ 1 đến 4 của người học
     */
    public ReviewHistoryItem(long cardId, Instant reviewedAt, ReviewRating rating) {
        this(cardId, reviewedAt, rating, null);
    }

    /**
     * Chuyển đổi một bản ghi ReviewLog miền sang đầu vào cho bộ tối ưu hóa.
     *
     * @param reviewLog bản ghi nhật ký ôn tập nguồn
     * @return bản ghi lịch sử ôn tập tương ứng
     */
    public static ReviewHistoryItem fromReviewLog(ReviewLog reviewLog) {
        Objects.requireNonNull(reviewLog, "reviewLog must not be null");
        if (reviewLog.cardId() == null) {
            throw new IllegalArgumentException("reviewLog.cardId must not be null");
        }
        return new ReviewHistoryItem(
                reviewLog.cardId(),
                reviewLog.reviewedAt(),
                reviewLog.rating(),
                reviewLog.previousState()
        );
    }

    /**
     * Cho biết người học có nhớ lại thẻ thành công hay không (Hard, Good, Easy là nhớ; Again là quên).
     *
     * @return true nếu đánh giá khác AGAIN
     */
    public boolean isRecalled() {
        return rating != ReviewRating.AGAIN;
    }

    /**
     * Trả về nhãn nhị phân thực tế của lượt ôn tập: 1 nếu nhớ lại và 0 nếu quên.
     *
     * @return 1 nếu nhớ lại thành công, 0 nếu đánh giá AGAIN
     */
    public int actualRecall() {
        return isRecalled() ? 1 : 0;
    }
}
