package com.senkoje.domain.fsrs.optimizer;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.domain.fsrs.FsrsMath;
import com.senkoje.domain.fsrs.FsrsMemoryState;
import com.senkoje.domain.fsrs.FsrsParameters;
import com.senkoje.domain.fsrs.optimizer.OptimizationResult.Status;
import com.senkoje.domain.model.CardState;
import com.senkoje.domain.model.ReviewRating;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * Kiểm thử đơn vị cho {@link FsrsParameterBounds}, {@link OptimizationResult} và {@link FsrsOptimizer}.
 */
class FsrsOptimizerTest {

    private static final Instant BASE_TIME = Instant.parse("2026-01-01T08:00:00Z");
    private static final String TEST_PARAM_VERSION = "fsrs-6-user-ja-20260501120000";

    // Bộ trọng số giả lập khác biệt rõ rệt so với mặc định (người học có tốc độ quên nhanh hơn và độ ổn định khởi đầu khác)
    private static final double[] SYNTHETIC_TRUE_WEIGHTS = {
            0.08, 0.45, 0.90, 3.20,
            7.40, 1.15, 2.20, 0.08,
            1.15, 0.35, 0.55, 0.85,
            0.12, 0.38, 1.10, 0.45,
            1.50, 0.40, 0.15, 0.10,
            0.42
    };

    @Test
    void shouldKeepDefaultAndBoundaryWeightsValidForFsrsParameters() {
        assertTrue(FsrsParameterBounds.isWithinBounds(FsrsParameters.defaults()));

        // Cả hai mảng biên dưới và biên trên đều phải tạo được FsrsParameters hợp lệ
        FsrsParameters lowerParams = FsrsParameters.of("fsrs-6-lower", FsrsParameterBounds.lowerBoundsCopy());
        FsrsParameters upperParams = FsrsParameters.of("fsrs-6-upper", FsrsParameterBounds.upperBoundsCopy());
        assertTrue(FsrsParameterBounds.isWithinBounds(lowerParams));
        assertTrue(FsrsParameterBounds.isWithinBounds(upperParams));

        double[] extreme = new double[FsrsParameters.PARAMETER_COUNT];
        for (int i = 0; i < extreme.length; i++) {
            extreme[i] = (i % 3 == 0) ? -999.0 : (i % 3 == 1 ? 999.0 : Double.NaN);
        }
        double[] clamped = FsrsParameterBounds.clampAll(extreme);
        assertTrue(FsrsParameterBounds.isWithinBounds(clamped));
        FsrsParameters clampedParams = FsrsParameters.of("fsrs-6-clamped", clamped);
        assertTrue(FsrsParameterBounds.isWithinBounds(clampedParams));
    }

    @Test
    void shouldReduceValidationLossAndMoveTowardGeneratingParametersOnSyntheticData() {
        FsrsParameters generatingParams = FsrsParameters.of("fsrs-6-synthetic-truth", SYNTHETIC_TRUE_WEIGHTS);
        List<ReviewHistoryItem> history = generateSyntheticHistory(generatingParams, 300, 10, 101L);

        FsrsOptimizer optimizer = new FsrsOptimizer();
        List<Double> progressTrace = new ArrayList<>();
        OptimizationResult result = optimizer.optimize(
                history,
                TEST_PARAM_VERSION,
                () -> false,
                progressTrace::add
        );

        assertEquals(Status.OPTIMIZED, result.status());
        assertTrue(result.accepted(), "Expected >= 1% relative validation log loss improvement");
        assertEquals(TEST_PARAM_VERSION, result.parameters().parameterVersion());
        assertEquals(300, result.cardCount());
        assertEquals(3000, result.reviewCount());
        assertTrue(result.logLossAfter() < result.logLossBefore());
        assertTrue(result.relativeLogLossImprovement() >= FsrsOptimizer.MIN_RELATIVE_IMPROVEMENT);
        assertTrue(Double.isFinite(result.rmseBefore()) && result.rmseBefore() >= 0.0);
        assertTrue(Double.isFinite(result.rmseAfter()) && result.rmseAfter() >= 0.0);
        assertTrue(FsrsParameterBounds.isWithinBounds(result.parameters()));

        // Kiểm tra bộ trọng số tối ưu tiến gần hơn tới bộ trọng số sinh dữ liệu so với bộ mặc định
        double defaultDistance = euclideanDistance(
                FsrsParameters.defaults().weightsCopy(),
                SYNTHETIC_TRUE_WEIGHTS
        );
        double optimizedDistance = euclideanDistance(
                result.parameters().weightsCopy(),
                SYNTHETIC_TRUE_WEIGHTS
        );
        assertTrue(
                optimizedDistance < defaultDistance,
                "Expected optimized weights to move closer to generating weights (before="
                        + defaultDistance + ", after=" + optimizedDistance + ")"
        );

        // Kiểm tra tiến độ tăng đơn điệu và kết thúc tại 1.0
        assertFalse(progressTrace.isEmpty());
        assertEquals(0.0, progressTrace.getFirst(), 1e-9);
        assertEquals(1.0, progressTrace.getLast(), 1e-9);
        for (int i = 1; i < progressTrace.size(); i++) {
            assertTrue(progressTrace.get(i) >= progressTrace.get(i - 1));
        }
    }

    @Test
    void shouldReturnInsufficientDataWithoutFittingWhenBelowThresholds() {
        FsrsParameters generatingParams = FsrsParameters.of("fsrs-6-synthetic-truth", SYNTHETIC_TRUE_WEIGHTS);
        FsrsOptimizer optimizer = new FsrsOptimizer();

        // Trường hợp 1: đủ số thẻ (120 >= 100) nhưng thiếu tổng lượt ôn (120 * 5 = 600 < 1000)
        List<ReviewHistoryItem> tooFewReviews = generateSyntheticHistory(generatingParams, 120, 5, 202L);
        OptimizationResult reviewResult = optimizer.optimize(tooFewReviews, TEST_PARAM_VERSION);
        assertTrue(reviewResult.isInsufficientData());
        assertFalse(reviewResult.accepted());
        assertEquals(120, reviewResult.cardCount());
        assertEquals(600, reviewResult.reviewCount());
        assertEquals(FsrsParameters.defaults(), reviewResult.parameters());
        assertTrue(Double.isNaN(reviewResult.logLossBefore()));

        // Trường hợp 2: đủ tổng lượt ôn (80 * 15 = 1200 >= 1000) nhưng thiếu số thẻ (80 < 100)
        List<ReviewHistoryItem> tooFewCards = generateSyntheticHistory(generatingParams, 80, 15, 303L);
        OptimizationResult cardResult = optimizer.optimize(tooFewCards, TEST_PARAM_VERSION);
        assertTrue(cardResult.isInsufficientData());
        assertFalse(cardResult.accepted());
        assertEquals(80, cardResult.cardCount());
        assertEquals(1200, cardResult.reviewCount());
        assertEquals(FsrsParameters.defaults(), cardResult.parameters());
    }

    @Test
    void shouldRespectCooperativeCancellationBeforeAndDuringOptimization() {
        FsrsParameters generatingParams = FsrsParameters.of("fsrs-6-synthetic-truth", SYNTHETIC_TRUE_WEIGHTS);
        List<ReviewHistoryItem> history = generateSyntheticHistory(generatingParams, 150, 8, 404L);
        FsrsOptimizer optimizer = new FsrsOptimizer();

        // Hủy ngay từ đầu
        OptimizationResult immediateCancel = optimizer.optimize(
                history,
                TEST_PARAM_VERSION,
                () -> true,
                ignored -> {
                }
        );
        assertTrue(immediateCancel.isCancelled());
        assertFalse(immediateCancel.accepted());

        // Hủy giữa chừng ngay sau khi hoàn tất mini-batch đầu tiên
        AtomicBoolean cancelled = new AtomicBoolean(false);
        AtomicInteger callbackCount = new AtomicInteger(0);
        OptimizationResult midRunCancel = optimizer.optimize(
                history,
                TEST_PARAM_VERSION,
                cancelled::get,
                progress -> {
                    if (callbackCount.incrementAndGet() >= 2) {
                        cancelled.set(true);
                    }
                }
        );
        assertTrue(midRunCancel.isCancelled());
        assertFalse(midRunCancel.accepted());
        assertTrue(callbackCount.get() >= 2);
    }

    @Test
    void shouldProduceIdenticalWeightsDeterministicallyForSameSeedAndShuffledInputOrder() {
        FsrsParameters generatingParams = FsrsParameters.of("fsrs-6-synthetic-truth", SYNTHETIC_TRUE_WEIGHTS);
        List<ReviewHistoryItem> originalOrder = generateSyntheticHistory(generatingParams, 160, 8, 505L);
        List<ReviewHistoryItem> shuffledOrder = new ArrayList<>(originalOrder);
        Collections.shuffle(shuffledOrder, new Random(9999L));

        FsrsOptimizer optimizer = new FsrsOptimizer();
        OptimizationResult firstRun = optimizer.optimize(originalOrder, TEST_PARAM_VERSION);
        OptimizationResult secondRun = optimizer.optimize(shuffledOrder, TEST_PARAM_VERSION);

        assertEquals(Status.OPTIMIZED, firstRun.status());
        assertEquals(firstRun.status(), secondRun.status());
        assertEquals(firstRun.accepted(), secondRun.accepted());
        assertArrayEquals(firstRun.parameters().weightsCopy(), secondRun.parameters().weightsCopy(), 0.0);
        assertEquals(firstRun.logLossBefore(), secondRun.logLossBefore(), 0.0);
        assertEquals(firstRun.logLossAfter(), secondRun.logLossAfter(), 0.0);
        assertEquals(firstRun.rmseBefore(), secondRun.rmseBefore(), 0.0);
        assertEquals(firstRun.rmseAfter(), secondRun.rmseAfter(), 0.0);
    }

    @Test
    void shouldNotAcceptWhenValidationImprovementIsBelowOnePercent() {
        // Dữ liệu được sinh trực tiếp từ chính bộ trọng số mặc định nên khó cải thiện quá 1%
        List<ReviewHistoryItem> defaultHistory = generateSyntheticHistory(FsrsParameters.defaults(), 200, 7, 606L);
        FsrsOptimizer optimizer = new FsrsOptimizer();

        OptimizationResult result = optimizer.optimize(defaultHistory, TEST_PARAM_VERSION);

        assertEquals(Status.OPTIMIZED, result.status());
        assertFalse(
                result.accepted(),
                "Expected optimization on default-generated data not to pass the 1% relative improvement threshold"
        );
        assertTrue(FsrsParameterBounds.isWithinBounds(result.parameters()));
    }

    @Test
    void shouldOptimizeTenThousandReviewsReliablyAndMeasureRuntimeWithoutFlakyTimingAssertion() {
        // 1.000 thẻ x 10 lượt sau lượt đầu = đúng 10.000 lượt huấn luyện (11.000 bản ghi đầu vào)
        FsrsParameters generatingParams = FsrsParameters.of("fsrs-6-synthetic-truth", SYNTHETIC_TRUE_WEIGHTS);
        List<ReviewHistoryItem> history = generateSyntheticHistory(generatingParams, 1000, 10, 707L);

        FsrsOptimizer optimizer = new FsrsOptimizer();
        long startNanos = System.nanoTime();
        OptimizationResult result = optimizer.optimize(history, TEST_PARAM_VERSION);
        long elapsedMillis = (System.nanoTime() - startNanos) / 1_000_000L;

        System.out.println("FSRS-6 optimizer 10,000-review benchmark runtime: " + elapsedMillis + " ms");

        assertEquals(Status.OPTIMIZED, result.status());
        assertEquals(1000, result.cardCount());
        assertEquals(10_000, result.reviewCount());
        assertTrue(result.accepted());
        assertTrue(result.logLossAfter() < result.logLossBefore());
        assertTrue(FsrsParameterBounds.isWithinBounds(result.parameters()));
    }

    /**
     * Sinh dữ liệu lịch sử ôn tập giả lập từ một bộ tham số FSRS-6 cho trước với hạt giống tất định.
     * Bao gồm cả các lượt ôn trong ngày (ngắn hạn) lẫn các lượt ôn cách ngày để kiểm tra đầy đủ công thức FSRS-6.
     */
    private List<ReviewHistoryItem> generateSyntheticHistory(
            FsrsParameters generatingParameters,
            int cardCount,
            int reviewsAfterFirst,
            long seed
    ) {
        FsrsMath math = new FsrsMath(generatingParameters);
        Random random = new Random(seed);
        List<ReviewHistoryItem> items = new ArrayList<>(cardCount * (reviewsAfterFirst + 1));

        for (int cardIndex = 0; cardIndex < cardCount; cardIndex++) {
            long cardId = cardIndex + 1L;
            Instant currentTime = BASE_TIME.plusSeconds(cardIndex * 3600L);

            ReviewRating initialRating = sampleInitialRating(random);
            items.add(new ReviewHistoryItem(cardId, currentTime, initialRating, CardState.NEW));
            FsrsMemoryState state = math.initialMemoryState(initialRating);

            for (int r = 0; r < reviewsAfterFirst; r++) {
                double deltaDays;
                CardState prevState;
                if (r == 0 && random.nextDouble() < 0.25) {
                    // Khoảng 25% thẻ có lượt ôn lại trong ngày để kích hoạt nhánh ổn định ngắn hạn w17-w19
                    deltaDays = 0.05 + random.nextDouble() * 0.45;
                    prevState = CardState.LEARNING;
                } else {
                    double targetRetention = 0.70 + random.nextDouble() * 0.25;
                    int scheduled = math.nextIntervalDays(state.stability(), targetRetention, 365);
                    double jitter = 0.6 + random.nextDouble() * 1.4;
                    deltaDays = Math.max(1.0, scheduled * jitter);
                    prevState = CardState.REVIEW;
                }

                long deltaMillis = Math.max(1_000L, Math.round(deltaDays * 86_400_000.0));
                currentTime = currentTime.plusMillis(deltaMillis);

                double actualElapsed = deltaMillis / 86_400_000.0;
                double recallProbability = math.retrievability(actualElapsed, state.stability());
                boolean recalled = random.nextDouble() < recallProbability;

                ReviewRating rating;
                if (!recalled) {
                    rating = ReviewRating.AGAIN;
                } else {
                    double draw = random.nextDouble();
                    if (draw < 0.15) {
                        rating = ReviewRating.HARD;
                    } else if (draw < 0.85) {
                        rating = ReviewRating.GOOD;
                    } else {
                        rating = ReviewRating.EASY;
                    }
                }

                items.add(new ReviewHistoryItem(cardId, currentTime, rating, prevState));
                state = math.nextMemoryState(state, actualElapsed, rating);
            }
        }
        return items;
    }

    private ReviewRating sampleInitialRating(Random random) {
        double draw = random.nextDouble();
        if (draw < 0.15) {
            return ReviewRating.AGAIN;
        }
        if (draw < 0.35) {
            return ReviewRating.HARD;
        }
        if (draw < 0.85) {
            return ReviewRating.GOOD;
        }
        return ReviewRating.EASY;
    }

    private double euclideanDistance(double[] a, double[] b) {
        double sumSq = 0.0;
        for (int i = 0; i < a.length; i++) {
            double diff = a[i] - b[i];
            sumSq += diff * diff;
        }
        return Math.sqrt(sumSq);
    }
}
