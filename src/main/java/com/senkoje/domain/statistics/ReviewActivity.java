package com.senkoje.domain.statistics;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Tổng hợp hoạt động ôn tập FSRS-6 theo từng ngày trong khoảng thời gian đã chọn,
 * kèm tổng lượt ôn tập, tổng thời lượng và thời gian trung bình mỗi lượt tính theo giây.
 *
 * @param days chuỗi liên tục hoạt động ôn tập theo ngày địa phương
 * @param totalReviews tổng số lượt ôn tập FSRS-6 trong giai đoạn
 * @param totalReviewTimeMs tổng thời gian phản hồi tính bằng mili giây
 * @param timedReviewCount số lượt ôn tập có ghi nhận thời gian phản hồi khác null
 */
public record ReviewActivity(
        List<DailyReviewActivity> days,
        int totalReviews,
        long totalReviewTimeMs,
        int timedReviewCount
) {

    /**
     * Tạo bản sao bất biến cho danh sách ngày và kiểm tra ràng buộc bộ đếm.
     */
    public ReviewActivity {
        Objects.requireNonNull(days, "days must not be null");
        if (totalReviews < 0) {
            throw new IllegalArgumentException("totalReviews must not be negative");
        }
        if (totalReviewTimeMs < 0L) {
            throw new IllegalArgumentException("totalReviewTimeMs must not be negative");
        }
        if (timedReviewCount < 0 || timedReviewCount > totalReviews) {
            throw new IllegalArgumentException("timedReviewCount must be between 0 and totalReviews");
        }
        days = List.copyOf(days);
    }

    /**
     * Tổng hợp chuỗi hoạt động ôn tập liên tục theo ngày từ dữ liệu thô đã gom nhóm theo ngày.
     * Với khoảng thời gian cố định, mọi ngày trống đều được điền giá trị 0 để vẽ biểu đồ liên tục.
     * Với ALL_TIME, chuỗi trải dài từ ngày ôn tập đầu tiên đến ngày hiện tại (hoặc rỗng nếu chưa có lượt nào).
     *
     * @param period khoảng thời gian thống kê
     * @param today ngày hiện tại theo múi giờ địa phương
     * @param rawDays danh sách bản ghi hoạt động thô theo ngày
     * @return đối tượng ReviewActivity đầy đủ
     */
    public static ReviewActivity calculate(
            StatisticsPeriod period,
            LocalDate today,
            List<DailyReviewActivity> rawDays
    ) {
        Objects.requireNonNull(period, "period must not be null");
        Objects.requireNonNull(today, "today must not be null");
        Objects.requireNonNull(rawDays, "rawDays must not be null");

        Optional<LocalDate> fixedStartDate = period.resolveStartDate(today);
        Map<LocalDate, DailyReviewActivity> mergedByDay = new HashMap<>();
        LocalDate earliestDay = null;

        for (DailyReviewActivity entry : rawDays) {
            Objects.requireNonNull(entry, "rawDays must not contain null entries");
            LocalDate day = entry.day();
            if (day.isAfter(today)) {
                continue;
            }
            if (fixedStartDate.isPresent() && day.isBefore(fixedStartDate.get())) {
                continue;
            }
            if (earliestDay == null || day.isBefore(earliestDay)) {
                earliestDay = day;
            }
            mergedByDay.merge(day, entry, (left, right) -> new DailyReviewActivity(
                    day,
                    left.reviewCount() + right.reviewCount(),
                    left.totalResponseTimeMs() + right.totalResponseTimeMs(),
                    left.timedReviewCount() + right.timedReviewCount()
            ));
        }

        LocalDate startDate;
        if (fixedStartDate.isPresent()) {
            startDate = fixedStartDate.get();
        } else {
            if (earliestDay == null) {
                return new ReviewActivity(List.of(), 0, 0L, 0);
            }
            startDate = earliestDay;
        }

        List<DailyReviewActivity> series = new ArrayList<>();
        int totalReviews = 0;
        long totalReviewTimeMs = 0L;
        int timedReviewCount = 0;

        for (LocalDate cursor = startDate; !cursor.isAfter(today); cursor = cursor.plusDays(1)) {
            DailyReviewActivity daily = mergedByDay.getOrDefault(
                    cursor,
                    new DailyReviewActivity(cursor, 0, 0L, 0)
            );
            series.add(daily);
            totalReviews += daily.reviewCount();
            totalReviewTimeMs += daily.totalResponseTimeMs();
            timedReviewCount += daily.timedReviewCount();
        }

        return new ReviewActivity(series, totalReviews, totalReviewTimeMs, timedReviewCount);
    }

    /**
     * Trả về tổng thời gian ôn tập trong giai đoạn tính bằng giây.
     *
     * @return tổng thời gian ôn tập theo giây
     */
    public double totalReviewTimeSeconds() {
        return totalReviewTimeMs / 1000.0;
    }

    /**
     * Trả về thời gian ôn tập trung bình mỗi lượt (tính bằng giây) trên các lượt có ghi nhận thời gian,
     * hoặc rỗng nếu không có lượt nào ghi nhận thời gian phản hồi.
     *
     * @return Optional chứa số giây trung bình mỗi lượt
     */
    public Optional<Double> averageSecondsPerReview() {
        if (timedReviewCount < 1) {
            return Optional.empty();
        }
        return Optional.of((totalReviewTimeMs / 1000.0) / timedReviewCount);
    }

    /**
     * Kiểm tra xem có lượt ôn tập nào trong giai đoạn hay không.
     *
     * @return true nếu tổng lượt ôn tập bằng 0
     */
    public boolean isEmpty() {
        return totalReviews == 0;
    }
}
