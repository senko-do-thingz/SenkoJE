package com.senkoje.domain.statistics;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Dự báo khối lượng thẻ đến hạn trong N ngày tiếp theo (mặc định 30 ngày),
 * trong đó mọi thẻ quá hạn trước ngày hôm nay được gộp vào ngày 0 (hôm nay).
 *
 * @param days danh sách liên tục các ngày từ hôm nay đến hết phạm vi dự báo
 */
public record DueForecast(List<DailyDueCount> days) {

    public static final int DEFAULT_HORIZON_DAYS = 30;

    /**
     * Tạo bản sao bất biến cho danh sách ngày dự báo.
     */
    public DueForecast {
        Objects.requireNonNull(days, "days must not be null");
        days = List.copyOf(days);
    }

    /**
     * Tính dự báo đến hạn cho 30 ngày mặc định kể từ ngày hiện tại.
     *
     * @param today ngày hiện tại theo múi giờ địa phương
     * @param rawCounts các bản ghi tổng hợp thô theo ngày (có thể thưa hoặc chứa ngày quá hạn)
     * @return dự báo đến hạn liên tục trong 30 ngày
     */
    public static DueForecast calculate(LocalDate today, List<DailyDueCount> rawCounts) {
        return calculate(today, DEFAULT_HORIZON_DAYS, rawCounts);
    }

    /**
     * Tính dự báo đến hạn cho số ngày chỉ định kể từ ngày hiện tại.
     * Mọi thẻ có ngày đến hạn trước ngày hiện tại đều được gộp vào ngày 0;
     * mọi thẻ nằm sau phạm vi dự báo sẽ bị bỏ qua.
     *
     * @param today ngày hiện tại theo múi giờ địa phương
     * @param horizonDays số ngày dự báo (phải lớn hơn hoặc bằng 1)
     * @param rawCounts các bản ghi tổng hợp thô theo ngày
     * @return dự báo đến hạn liên tục gồm đúng horizonDays phần tử
     */
    public static DueForecast calculate(LocalDate today, int horizonDays, List<DailyDueCount> rawCounts) {
        Objects.requireNonNull(today, "today must not be null");
        Objects.requireNonNull(rawCounts, "rawCounts must not be null");
        if (horizonDays < 1) {
            throw new IllegalArgumentException("horizonDays must be at least 1");
        }

        int[] reviewCounts = new int[horizonDays];
        int[] learningCounts = new int[horizonDays];

        for (DailyDueCount entry : rawCounts) {
            Objects.requireNonNull(entry, "rawCounts must not contain null entries");
            long dayOffset = ChronoUnit.DAYS.between(today, entry.day());
            if (dayOffset < 0L) {
                // Gộp toàn bộ thẻ quá hạn về ngày 0 (hôm nay)
                reviewCounts[0] += entry.reviewCount();
                learningCounts[0] += entry.learningCount();
            } else if (dayOffset < horizonDays) {
                int index = (int) dayOffset;
                reviewCounts[index] += entry.reviewCount();
                learningCounts[index] += entry.learningCount();
            }
        }

        List<DailyDueCount> series = new ArrayList<>(horizonDays);
        for (int i = 0; i < horizonDays; i++) {
            series.add(new DailyDueCount(today.plusDays(i), reviewCounts[i], learningCounts[i]));
        }
        return new DueForecast(series);
    }

    /**
     * Tạo dự báo rỗng (tất cả bộ đếm bằng 0) cho số ngày chỉ định.
     *
     * @param today ngày hiện tại theo múi giờ địa phương
     * @param horizonDays số ngày dự báo
     * @return dự báo rỗng
     */
    public static DueForecast empty(LocalDate today, int horizonDays) {
        return calculate(today, horizonDays, List.of());
    }

    /**
     * Trả về số ngày có trong chuỗi dự báo.
     *
     * @return số ngày dự báo
     */
    public int horizonDays() {
        return days.size();
    }

    /**
     * Trả về tổng số thẻ REVIEW đến hạn trong toàn bộ phạm vi dự báo.
     *
     * @return tổng số thẻ ôn tập dài hạn
     */
    public int totalReviewCount() {
        int total = 0;
        for (DailyDueCount day : days) {
            total += day.reviewCount();
        }
        return total;
    }

    /**
     * Trả về tổng số thẻ LEARNING và RELEARNING đến hạn trong toàn bộ phạm vi dự báo.
     *
     * @return tổng số thẻ đang học hoặc học lại
     */
    public int totalLearningCount() {
        int total = 0;
        for (DailyDueCount day : days) {
            total += day.learningCount();
        }
        return total;
    }

    /**
     * Trả về tổng số thẻ đến hạn trong toàn bộ phạm vi dự báo.
     *
     * @return tổng số thẻ đến hạn
     */
    public int totalDueCount() {
        return totalReviewCount() + totalLearningCount();
    }

    /**
     * Kiểm tra xem không có thẻ nào đến hạn trong toàn bộ phạm vi dự báo hay không.
     *
     * @return true nếu tổng số thẻ đến hạn bằng 0
     */
    public boolean isEmpty() {
        return totalDueCount() == 0;
    }
}
