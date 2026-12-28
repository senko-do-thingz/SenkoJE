package com.senkoje.domain.statistics;

import com.senkoje.domain.model.CardState;
import com.senkoje.domain.model.ReviewRating;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Tổng hợp tỷ lệ ghi nhớ thực tế (true retention) của các lượt ôn tập thẻ ở trạng thái REVIEW.
 *
 * <p>Quy ước phân loại:
 * - Chỉ xét các bản ghi nhật ký có previous_state = REVIEW.
 * - Một lượt ôn tập được tính là đạt (pass) khi rating >= 2 (HARD, GOOD hoặc EASY) và quên khi là AGAIN (1).
 * - Phân tách thẻ trẻ (young: previous_stability < 21 ngày) và thẻ trưởng thành (mature: previous_stability >= 21 ngày)
 *   dựa trên previous_stability thay vì scheduled_days của review_logs, vì trong FsrsScheduler cột scheduled_days
 *   lưu khoảng cách mới sau khi đánh giá (nên mọi lượt AGAIN sẽ bị rút về dưới 21 ngày và làm sai lệch tỷ lệ trưởng thành).
 *   Độ ổn định trước ôn tập phản ánh đúng độ trưởng thành trí nhớ trước khi người học trả lời.
 *
 * @param overall tỷ lệ ghi nhớ tổng thể của mọi thẻ REVIEW
 * @param young tỷ lệ ghi nhớ của nhóm thẻ trẻ (previous_stability < 21 ngày)
 * @param mature tỷ lệ ghi nhớ của nhóm thẻ trưởng thành (previous_stability >= 21 ngày)
 */
public record RetentionSummary(
        RetentionRate overall,
        RetentionRate young,
        RetentionRate mature
) {

    public static final double MATURE_STABILITY_THRESHOLD_DAYS = 21.0;
    public static final int PASS_MIN_RATING = ReviewRating.HARD.getValue();

    /**
     * Xác minh tính nhất quán giữa nhóm tổng thể và tổng hai nhóm trẻ và trưởng thành.
     */
    public RetentionSummary {
        Objects.requireNonNull(overall, "overall must not be null");
        Objects.requireNonNull(young, "young must not be null");
        Objects.requireNonNull(mature, "mature must not be null");
        if (overall.passedCount() != young.passedCount() + mature.passedCount()
                || overall.totalCount() != young.totalCount() + mature.totalCount()) {
            throw new IllegalArgumentException("overall retention counts must equal young plus mature counts");
        }
    }

    /**
     * Tạo bảng tổng hợp rỗng khi chưa có lượt ôn tập REVIEW nào.
     *
     * @return RetentionSummary rỗng với mọi tỷ lệ là Optional.empty()
     */
    public static RetentionSummary empty() {
        return new RetentionSummary(RetentionRate.empty(), RetentionRate.empty(), RetentionRate.empty());
    }

    /**
     * Dựng bảng tổng hợp tỷ lệ ghi nhớ trực tiếp từ các bộ đếm đã gom nhóm từ cơ sở dữ liệu.
     *
     * @param youngPassed số lượt đạt ở nhóm thẻ trẻ
     * @param youngTotal tổng số lượt ở nhóm thẻ trẻ
     * @param maturePassed số lượt đạt ở nhóm thẻ trưởng thành
     * @param matureTotal tổng số lượt ở nhóm thẻ trưởng thành
     * @return đối tượng RetentionSummary nhất quán
     */
    public static RetentionSummary fromCounts(
            int youngPassed,
            int youngTotal,
            int maturePassed,
            int matureTotal
    ) {
        RetentionRate youngRate = new RetentionRate(youngPassed, youngTotal);
        RetentionRate matureRate = new RetentionRate(maturePassed, matureTotal);
        RetentionRate overallRate = new RetentionRate(
                youngPassed + maturePassed,
                youngTotal + matureTotal
        );
        return new RetentionSummary(overallRate, youngRate, matureRate);
    }

    /**
     * Tính tỷ lệ ghi nhớ thực tế từ danh sách các mẫu lượt ôn tập trong tầng miền.
     *
     * @param samples danh sách mẫu lượt ôn tập
     * @return đối tượng RetentionSummary
     */
    public static RetentionSummary calculate(List<RetentionSample> samples) {
        Objects.requireNonNull(samples, "samples must not be null");
        int youngTotal = 0;
        int youngPassed = 0;
        int matureTotal = 0;
        int maturePassed = 0;

        for (RetentionSample sample : samples) {
            Objects.requireNonNull(sample, "samples must not contain null elements");
            if (sample.previousState() != CardState.REVIEW) {
                continue;
            }
            boolean passed = sample.rating().getValue() >= PASS_MIN_RATING;
            if (sample.previousStability() >= MATURE_STABILITY_THRESHOLD_DAYS) {
                matureTotal++;
                if (passed) {
                    maturePassed++;
                }
            } else {
                youngTotal++;
                if (passed) {
                    youngPassed++;
                }
            }
        }
        return fromCounts(youngPassed, youngTotal, maturePassed, matureTotal);
    }

    /**
     * Trả về tỷ lệ ghi nhớ tổng thể hoặc rỗng khi chưa có mẫu.
     *
     * @return tỷ lệ tổng thể trong [0.0, 1.0]
     */
    public Optional<Double> overallRate() {
        return overall.passRate();
    }

    /**
     * Trả về tỷ lệ ghi nhớ thẻ trẻ hoặc rỗng khi chưa có mẫu thẻ trẻ.
     *
     * @return tỷ lệ thẻ trẻ trong [0.0, 1.0]
     */
    public Optional<Double> youngRate() {
        return young.passRate();
    }

    /**
     * Trả về tỷ lệ ghi nhớ thẻ trưởng thành hoặc rỗng khi chưa có mẫu thẻ trưởng thành.
     *
     * @return tỷ lệ thẻ trưởng thành trong [0.0, 1.0]
     */
    public Optional<Double> matureRate() {
        return mature.passRate();
    }

    /**
     * Trả về tổng kích thước mẫu dùng để tính tỷ lệ ghi nhớ.
     *
     * @return tổng số lượt ôn tập REVIEW
     */
    public int totalSampleSize() {
        return overall.sampleSize();
    }

    /**
     * Kiểm tra xem có mẫu ôn tập REVIEW nào trong giai đoạn hay không.
     *
     * @return true nếu không có mẫu nào
     */
    public boolean isEmpty() {
        return !overall.hasData();
    }
}
