package com.senkoje.domain.statistics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.domain.model.CardState;
import com.senkoje.domain.model.ReviewRating;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Kiểm thử đơn vị cho bộ tính toán tỷ lệ ghi nhớ thực tế RetentionSummary trong tầng miền.
 */
class RetentionSummaryTest {

    @Test
    void shouldReturnEmptyOptionalsWhenSampleSizeIsZero() {
        RetentionSummary summary = RetentionSummary.calculate(List.of());

        assertTrue(summary.isEmpty());
        assertEquals(0, summary.totalSampleSize());
        assertTrue(summary.overallRate().isEmpty());
        assertTrue(summary.youngRate().isEmpty());
        assertTrue(summary.matureRate().isEmpty());
    }

    @Test
    void shouldFilterOnlyReviewPreviousStateAndSplitYoungAndMatureAtTwentyOneDays() {
        List<RetentionSample> samples = List.of(
                // Các trạng thái không phải REVIEW phải bị bỏ qua hoàn toàn
                new RetentionSample(CardState.NEW, ReviewRating.AGAIN, 0.0),
                new RetentionSample(CardState.LEARNING, ReviewRating.GOOD, 1.5),
                new RetentionSample(CardState.RELEARNING, ReviewRating.EASY, 30.0),
                // Nhóm thẻ trẻ (previous_stability < 21.0): 3 đạt (HARD, GOOD, EASY) và 1 quên (AGAIN) -> 0.75
                new RetentionSample(CardState.REVIEW, ReviewRating.HARD, 5.0),
                new RetentionSample(CardState.REVIEW, ReviewRating.GOOD, 12.5),
                new RetentionSample(CardState.REVIEW, ReviewRating.EASY, 20.999),
                new RetentionSample(CardState.REVIEW, ReviewRating.AGAIN, 10.0),
                // Nhóm thẻ trưởng thành (previous_stability >= 21.0): đúng biên 21.0 đạt, 60.0 quên -> 0.50
                new RetentionSample(CardState.REVIEW, ReviewRating.GOOD, 21.0),
                new RetentionSample(CardState.REVIEW, ReviewRating.AGAIN, 60.0)
        );

        RetentionSummary summary = RetentionSummary.calculate(samples);

        assertFalse(summary.isEmpty());
        assertEquals(6, summary.totalSampleSize());
        assertEquals(4, summary.young().sampleSize());
        assertEquals(3, summary.young().passedCount());
        assertEquals(1, summary.young().failedCount());
        assertEquals(0.75, summary.youngRate().orElseThrow(), 1e-9);

        assertEquals(2, summary.mature().sampleSize());
        assertEquals(1, summary.mature().passedCount());
        assertEquals(1, summary.mature().failedCount());
        assertEquals(0.5, summary.matureRate().orElseThrow(), 1e-9);

        assertEquals(4, summary.overall().passedCount());
        assertEquals(4.0 / 6.0, summary.overallRate().orElseThrow(), 1e-9);
    }

    @Test
    void shouldKeepSubgroupOptionalEmptyWhenOnlyOneSubgroupHasSamples() {
        RetentionSummary youngOnly = RetentionSummary.fromCounts(2, 3, 0, 0);
        assertEquals(2.0 / 3.0, youngOnly.overallRate().orElseThrow(), 1e-9);
        assertEquals(2.0 / 3.0, youngOnly.youngRate().orElseThrow(), 1e-9);
        assertTrue(youngOnly.matureRate().isEmpty());

        RetentionSummary matureOnly = RetentionSummary.fromCounts(0, 0, 4, 4);
        assertEquals(1.0, matureOnly.overallRate().orElseThrow(), 1e-9);
        assertTrue(matureOnly.youngRate().isEmpty());
        assertEquals(1.0, matureOnly.matureRate().orElseThrow(), 1e-9);
    }

    @Test
    void shouldRejectInconsistentOrInvalidRetentionCounts() {
        assertThrows(IllegalArgumentException.class, () -> new RetentionRate(3, 2));
        assertThrows(IllegalArgumentException.class, () -> new RetentionRate(-1, 2));
        assertThrows(
                IllegalArgumentException.class,
                () -> new RetentionSummary(
                        new RetentionRate(2, 2),
                        new RetentionRate(1, 1),
                        new RetentionRate(0, 1)
                )
        );
    }
}
