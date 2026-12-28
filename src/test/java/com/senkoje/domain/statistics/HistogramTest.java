package com.senkoje.domain.statistics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.domain.fsrs.FsrsMath;
import com.senkoje.domain.fsrs.FsrsParameters;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Kiểm thử đơn vị cho các biểu đồ phân bố độ ổn định, độ khó và xác suất nhớ lại trong tầng miền.
 */
class HistogramTest {

    @Test
    void shouldBucketStabilityIntoSevenLogLikeBuckets() {
        List<Double> values = Arrays.asList(
                0.0, 0.5, 0.999,   // [0, 1) -> 3
                1.0, 2.999,        // [1, 3) -> 2
                3.0, 6.5,          // [3, 7) -> 2
                7.0, 20.9,         // [7, 21) -> 2
                21.0, 89.9,        // [21, 90) -> 2
                90.0, 364.9,       // [90, 365) -> 2
                365.0, 999.0,      // [365, +inf) -> 2
                -1.0, Double.NaN, Double.POSITIVE_INFINITY, null // bỏ qua giá trị không hợp lệ
        );

        Histogram histogram = Histogram.forStability(values);

        assertEquals(7, histogram.bucketCount());
        assertEquals(15, histogram.totalCount());
        assertEquals(List.of(3, 2, 2, 2, 2, 2, 2),
                histogram.buckets().stream().map(HistogramBucket::count).toList());
        assertEquals(0.0, histogram.buckets().get(0).lowerBound());
        assertEquals(1.0, histogram.buckets().get(0).upperBound());
        assertEquals(365.0, histogram.buckets().get(6).lowerBound());
        assertTrue(histogram.buckets().get(6).isUpperUnbounded());
        assertFalse(histogram.buckets().get(6).upperInclusive());
    }

    @Test
    void shouldBucketDifficultyIntoNineBucketsIncludingUpperBoundTen() {
        List<Double> values = Arrays.asList(
                0.0, 0.99,         // ngoài [1, 10] -> bỏ qua
                1.0, 1.999,        // [1, 2) -> 2
                2.0,               // [2, 3) -> 1
                5.5,               // [5, 6) -> 1
                9.0, 9.5, 10.0,    // [9, 10] -> 3
                10.1, Double.NaN, null // ngoài [1, 10] -> bỏ qua
        );

        Histogram histogram = Histogram.forDifficulty(values);

        assertEquals(9, histogram.bucketCount());
        assertEquals(7, histogram.totalCount());
        assertEquals(List.of(2, 1, 0, 0, 1, 0, 0, 0, 3),
                histogram.buckets().stream().map(HistogramBucket::count).toList());
        assertFalse(histogram.buckets().get(7).upperInclusive());
        assertTrue(histogram.buckets().get(8).upperInclusive());
        assertTrue(histogram.buckets().get(8).contains(10.0));
    }

    @Test
    void shouldComputeRetrievabilityHistogramUsingFsrsMathIntoTenTenPercentBuckets() {
        FsrsMath fsrsMath = new FsrsMath(FsrsParameters.defaults());
        Instant asOf = Instant.parse("2026-11-22T12:00:00Z");

        // Thẻ 1: vừa ôn ngay tại asOf -> elapsed = 0 -> R = 1.0 -> ngăn [0.9, 1.0] (chỉ số 9)
        CardMemorySnapshot freshCard = new CardMemorySnapshot(10.0, 5.0, asOf);
        // Thẻ 2: đúng thời gian bằng stability -> R(S, S) = 0.90 theo đặc tả FSRS-6 -> ngăn [0.9, 1.0] (chỉ số 9)
        CardMemorySnapshot atStabilityCard = new CardMemorySnapshot(10.0, 5.0, asOf.minus(10, ChronoUnit.DAYS));
        // Thẻ 3: quá hạn rất lâu để xác suất nhớ lại thấp hơn rõ rệt
        CardMemorySnapshot decayedCard = new CardMemorySnapshot(5.0, 6.0, asOf.minus(40, ChronoUnit.DAYS));
        double expectedDecayedR = fsrsMath.retrievability(40.0, 5.0);
        int expectedDecayedBucket = Math.min(9, (int) Math.floor(expectedDecayedR * 10.0));
        // Thẻ 4: thiếu lastReviewedAt hoặc stability = 0 phải bị bỏ qua
        CardMemorySnapshot unreviewed = new CardMemorySnapshot(0.0, 0.0, null);

        Histogram histogram = Histogram.forRetrievability(
                List.of(freshCard, atStabilityCard, decayedCard, unreviewed),
                asOf,
                fsrsMath
        );

        assertEquals(10, histogram.bucketCount());
        assertEquals(3, histogram.totalCount());
        assertTrue(histogram.buckets().get(9).upperInclusive());
        assertEquals(2, histogram.buckets().get(9).count());
        assertEquals(1, histogram.buckets().get(expectedDecayedBucket).count());
        assertTrue(expectedDecayedBucket < 9);
    }

    @Test
    void shouldPlaceExactBoundaryRetrievabilityValuesIntoExpectedBuckets() {
        Histogram histogram = Histogram.forRetrievabilityValues(
                List.of(0.0, 0.1, 0.2, 0.3, 0.4, 0.5, 0.6, 0.7, 0.8, 0.9, 1.0)
        );

        assertEquals(10, histogram.bucketCount());
        assertEquals(11, histogram.totalCount());
        assertEquals(List.of(1, 1, 1, 1, 1, 1, 1, 1, 1, 2),
                histogram.buckets().stream().map(HistogramBucket::count).toList());
    }

    @Test
    void shouldReturnZeroFilledBucketsWhenInputsAreEmpty() {
        Histogram emptyStability = Histogram.forStability(List.of());
        Histogram emptyDifficulty = Histogram.forDifficulty(List.of());
        Histogram emptyRetrievability = Histogram.forRetrievabilityValues(List.of());

        assertEquals(7, emptyStability.bucketCount());
        assertTrue(emptyStability.isEmpty());
        assertEquals(9, emptyDifficulty.bucketCount());
        assertTrue(emptyDifficulty.isEmpty());
        assertEquals(10, emptyRetrievability.bucketCount());
        assertTrue(emptyRetrievability.isEmpty());
    }
}
