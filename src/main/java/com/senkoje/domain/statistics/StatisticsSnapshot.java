package com.senkoje.domain.statistics;

import com.senkoje.domain.model.TargetLanguage;
import java.time.Instant;
import java.util.Objects;

/**
 * Ảnh chụp tổng hợp toàn bộ dữ liệu thống kê FSRS-6 tại một thời điểm tường minh,
 * được lọc theo ngôn ngữ đang học, bộ thẻ tùy chọn và khoảng thời gian thống kê.
 *
 * @param languageFilter ngôn ngữ mục tiêu đang lọc (có thể null khi tổng hợp mọi ngôn ngữ)
 * @param deckId mã bộ thẻ đang lọc (có thể null khi tổng hợp tất cả bộ thẻ)
 * @param period khoảng thời gian thống kê đã chọn
 * @param asOf mốc thời gian tính toán thống kê
 * @param dueForecast dự báo thẻ đến hạn trong các ngày sắp tới
 * @param retentionSummary tổng hợp tỷ lệ ghi nhớ thực tế
 * @param stabilityHistogram biểu đồ phân bố độ ổn định trí nhớ theo ngày
 * @param difficultyHistogram biểu đồ phân bố độ khó thẻ (1-10)
 * @param retrievabilityHistogram biểu đồ phân bố xác suất nhớ lại hiện tại (0%-100%)
 * @param maturityBreakdown phân bổ mức độ trưởng thành của tập thẻ
 * @param reviewActivity chuỗi hoạt động ôn tập theo ngày và thời lượng
 */
public record StatisticsSnapshot(
        TargetLanguage languageFilter,
        Long deckId,
        StatisticsPeriod period,
        Instant asOf,
        DueForecast dueForecast,
        RetentionSummary retentionSummary,
        Histogram stabilityHistogram,
        Histogram difficultyHistogram,
        Histogram retrievabilityHistogram,
        MaturityBreakdown maturityBreakdown,
        ReviewActivity reviewActivity
) {

    /**
     * Kiểm tra các thành phần bắt buộc không được null.
     */
    public StatisticsSnapshot {
        Objects.requireNonNull(period, "period must not be null");
        Objects.requireNonNull(asOf, "asOf must not be null");
        Objects.requireNonNull(dueForecast, "dueForecast must not be null");
        Objects.requireNonNull(retentionSummary, "retentionSummary must not be null");
        Objects.requireNonNull(stabilityHistogram, "stabilityHistogram must not be null");
        Objects.requireNonNull(difficultyHistogram, "difficultyHistogram must not be null");
        Objects.requireNonNull(retrievabilityHistogram, "retrievabilityHistogram must not be null");
        Objects.requireNonNull(maturityBreakdown, "maturityBreakdown must not be null");
        Objects.requireNonNull(reviewActivity, "reviewActivity must not be null");
    }

    /**
     * Kiểm tra xem trong khoảng thời gian đã chọn có lượt ôn tập FSRS-6 nào hay không.
     *
     * @return true nếu có ít nhất một lượt ôn tập
     */
    public boolean hasReviews() {
        return !reviewActivity.isEmpty();
    }

    /**
     * Kiểm tra xem phạm vi lọc hiện tại có chứa ít nhất một thẻ học tập hay không.
     *
     * @return true nếu có ít nhất một thẻ
     */
    public boolean hasCards() {
        return !maturityBreakdown.isEmpty();
    }

    /**
     * Kiểm tra xem ảnh chụp thống kê có hoàn toàn trống dữ liệu hay không.
     *
     * @return true nếu không có cả thẻ lẫn lượt ôn tập
     */
    public boolean isEmpty() {
        return !hasCards() && !hasReviews();
    }
}
