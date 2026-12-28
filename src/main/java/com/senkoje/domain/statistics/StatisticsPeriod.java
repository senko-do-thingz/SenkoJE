package com.senkoje.domain.statistics;

import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * Khoảng thời gian lọc dữ liệu thống kê học tập FSRS-6.
 */
public enum StatisticsPeriod {
    LAST_7_DAYS(7),
    LAST_30_DAYS(30),
    LAST_90_DAYS(90),
    LAST_365_DAYS(365),
    ALL_TIME(null);

    private final Integer days;

    StatisticsPeriod(Integer days) {
        this.days = days;
    }

    /**
     * Trả về số ngày của khoảng thời gian cố định hoặc rỗng nếu là toàn bộ lịch sử.
     *
     * @return số ngày của khoảng thống kê
     */
    public OptionalInt dayCount() {
        return days == null ? OptionalInt.empty() : OptionalInt.of(days);
    }

    /**
     * Kiểm tra xem khoảng thời gian có bao gồm toàn bộ lịch sử học tập hay không.
     *
     * @return true nếu là ALL_TIME
     */
    public boolean isAllTime() {
        return days == null;
    }

    /**
     * Xác định ngày bắt đầu địa phương (bao gồm) tính ngược từ ngày hiện tại theo cùng quy ước của AnalyticsService.
     *
     * @param today ngày hiện tại theo múi giờ địa phương
     * @return ngày bắt đầu của khoảng cố định hoặc rỗng nếu là ALL_TIME
     */
    public Optional<LocalDate> resolveStartDate(LocalDate today) {
        Objects.requireNonNull(today, "today must not be null");
        if (days == null) {
            return Optional.empty();
        }
        return Optional.of(today.minusDays(days - 1L));
    }
}
