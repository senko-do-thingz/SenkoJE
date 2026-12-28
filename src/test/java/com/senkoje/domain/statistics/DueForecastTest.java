package com.senkoje.domain.statistics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Kiểm thử đơn vị cho bộ tính toán dự báo đến hạn DueForecast trong tầng miền.
 */
class DueForecastTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 22);

    @Test
    void shouldProduceThirtyConsecutiveDaysAndFoldOverdueIntoDayZero() {
        List<DailyDueCount> rawCounts = List.of(
                // Các thẻ quá hạn nhiều ngày trước phải được gộp vào ngày 0 (TODAY)
                new DailyDueCount(TODAY.minusDays(5), 3, 1),
                new DailyDueCount(TODAY.minusDays(1), 2, 0),
                // Thẻ đến hạn đúng hôm nay
                new DailyDueCount(TODAY, 4, 2),
                // Thẻ đến hạn trong tương lai và một bản ghi trùng ngày để kiểm tra cộng dồn
                new DailyDueCount(TODAY.plusDays(2), 5, 1),
                new DailyDueCount(TODAY.plusDays(2), 1, 2),
                new DailyDueCount(TODAY.plusDays(29), 7, 0),
                // Ngày 30 trở đi nằm ngoài phạm vi 30 ngày [0..29] nên phải bị loại bỏ
                new DailyDueCount(TODAY.plusDays(30), 99, 50)
        );

        DueForecast forecast = DueForecast.calculate(TODAY, rawCounts);

        assertEquals(DueForecast.DEFAULT_HORIZON_DAYS, forecast.horizonDays());
        assertEquals(TODAY, forecast.days().getFirst().day());
        assertEquals(TODAY.plusDays(29), forecast.days().getLast().day());

        // Ngày 0 = (3 + 2 + 4) thẻ REVIEW và (1 + 0 + 2) thẻ LEARNING/RELEARNING
        assertEquals(new DailyDueCount(TODAY, 9, 3), forecast.days().get(0));
        // Ngày 1 không có thẻ nên phải điền số 0
        assertEquals(new DailyDueCount(TODAY.plusDays(1), 0, 0), forecast.days().get(1));
        // Ngày 2 đã gộp hai bản ghi trùng ngày
        assertEquals(new DailyDueCount(TODAY.plusDays(2), 6, 3), forecast.days().get(2));
        // Ngày 29 là ngày cuối cùng của phạm vi 30 ngày
        assertEquals(new DailyDueCount(TODAY.plusDays(29), 7, 0), forecast.days().get(29));

        assertEquals(22, forecast.totalReviewCount());
        assertEquals(6, forecast.totalLearningCount());
        assertEquals(28, forecast.totalDueCount());
        assertFalse(forecast.isEmpty());
    }

    @Test
    void shouldReturnAllZeroSeriesForEmptyForecast() {
        DueForecast forecast = DueForecast.empty(TODAY, 7);

        assertEquals(7, forecast.horizonDays());
        assertTrue(forecast.isEmpty());
        assertEquals(0, forecast.totalDueCount());
        for (int i = 0; i < 7; i++) {
            assertEquals(new DailyDueCount(TODAY.plusDays(i), 0, 0), forecast.days().get(i));
        }
    }

    @Test
    void shouldRejectInvalidHorizonAndNegativeCounts() {
        assertThrows(IllegalArgumentException.class, () -> DueForecast.calculate(TODAY, 0, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new DailyDueCount(TODAY, -1, 0));
        assertThrows(IllegalArgumentException.class, () -> new DailyDueCount(TODAY, 0, -1));
    }
}
