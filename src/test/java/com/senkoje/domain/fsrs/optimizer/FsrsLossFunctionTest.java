package com.senkoje.domain.fsrs.optimizer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.domain.fsrs.FsrsMath;
import com.senkoje.domain.fsrs.FsrsMemoryState;
import com.senkoje.domain.fsrs.FsrsParameters;
import com.senkoje.domain.fsrs.optimizer.FsrsLossFunction.EvaluationMetrics;
import com.senkoje.domain.fsrs.optimizer.ReviewSequenceBuilder.Dataset;
import com.senkoje.domain.fsrs.optimizer.ReviewSequenceBuilder.TrainingSample;
import com.senkoje.domain.model.CardState;
import com.senkoje.domain.model.ReviewRating;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Kiểm thử đơn vị cho {@link FsrsLossFunction}, đối chiếu trực tiếp với giá trị tính tay qua {@link FsrsMath}.
 */
class FsrsLossFunctionTest {

    private static final double EPSILON = 1e-12;
    private static final Instant BASE_TIME = Instant.parse("2026-05-01T08:00:00Z");

    private final ReviewSequenceBuilder sequenceBuilder = new ReviewSequenceBuilder();
    private final FsrsLossFunction lossFunction = new FsrsLossFunction();

    @Test
    void shouldMatchHandComputedLossForTinyLongTermAndSameDaySequences() {
        FsrsParameters parameters = FsrsParameters.defaults();
        FsrsMath math = new FsrsMath(parameters);

        // Chuỗi 1 (thẻ 1): GOOD -> 3 ngày -> GOOD
        // Chuỗi 2 (thẻ 2): AGAIN -> 6 giờ (0.25 ngày, ngắn hạn) -> GOOD -> 2 ngày -> AGAIN
        List<ReviewHistoryItem> items = List.of(
                new ReviewHistoryItem(1L, BASE_TIME, ReviewRating.GOOD, CardState.NEW),
                new ReviewHistoryItem(1L, BASE_TIME.plus(Duration.ofDays(3)), ReviewRating.GOOD, CardState.REVIEW),

                new ReviewHistoryItem(2L, BASE_TIME, ReviewRating.AGAIN, CardState.NEW),
                new ReviewHistoryItem(2L, BASE_TIME.plus(Duration.ofHours(6)), ReviewRating.GOOD, CardState.LEARNING),
                new ReviewHistoryItem(2L, BASE_TIME.plus(Duration.ofHours(54)), ReviewRating.AGAIN, CardState.REVIEW)
        );

        Dataset dataset = sequenceBuilder.buildDataset(items);
        assertEquals(3, dataset.reviewCount());

        // Tính tay chuỗi 1
        FsrsMemoryState card1State0 = math.initialMemoryState(ReviewRating.GOOD);
        double expectedR1 = math.retrievability(3.0, card1State0.stability());
        double expectedLoss1 = -Math.log(expectedR1);

        // Tính tay chuỗi 2 (bước 1 ngắn hạn sau 0.25 ngày dùng shortTermStability w17..w19)
        FsrsMemoryState card2State0 = math.initialMemoryState(ReviewRating.AGAIN);
        double expectedR2a = math.retrievability(0.25, card2State0.stability());
        double expectedLoss2a = -Math.log(expectedR2a);

        FsrsMemoryState card2State1 = math.nextMemoryState(card2State0, 0.25, ReviewRating.GOOD);
        // Xác nhận trạng thái sau bước trong ngày khớp chính xác với shortTermStability của FsrsMath
        assertEquals(
                math.shortTermStability(card2State0.stability(), ReviewRating.GOOD),
                card2State1.stability(),
                EPSILON
        );
        double expectedR2b = math.retrievability(2.0, card2State1.stability());
        double expectedLoss2b = -Math.log(1.0 - expectedR2b);

        List<TrainingSample> samples = dataset.samples();
        assertEquals(expectedR1, lossFunction.predictRetrievability(samples.get(0), math), EPSILON);
        assertEquals(expectedLoss1, lossFunction.sampleLoss(samples.get(0), math), EPSILON);

        assertEquals(expectedR2a, lossFunction.predictRetrievability(samples.get(1), math), EPSILON);
        assertEquals(expectedLoss2a, lossFunction.sampleLoss(samples.get(1), math), EPSILON);

        assertEquals(expectedR2b, lossFunction.predictRetrievability(samples.get(2), math), EPSILON);
        assertEquals(expectedLoss2b, lossFunction.sampleLoss(samples.get(2), math), EPSILON);

        double expectedAverageLoss = (expectedLoss1 + expectedLoss2a + expectedLoss2b) / 3.0;
        assertEquals(expectedAverageLoss, lossFunction.averageLoss(samples, parameters), EPSILON);
        assertEquals(expectedAverageLoss, lossFunction.averageLossForSequences(dataset.sequences(), parameters), EPSILON);
    }

    @Test
    void shouldMatchHandComputedTwentyBinRmseAndSequenceVsSampleEquivalence() {
        FsrsParameters parameters = FsrsParameters.defaults();
        FsrsMath math = new FsrsMath(parameters);

        // Ba thẻ nhỏ với độ trễ đa dạng để phủ nhiều nhóm xác suất dự đoán
        List<ReviewHistoryItem> items = List.of(
                new ReviewHistoryItem(10L, BASE_TIME, ReviewRating.EASY, CardState.NEW),
                new ReviewHistoryItem(10L, BASE_TIME.plus(Duration.ofDays(8)), ReviewRating.GOOD, CardState.REVIEW),
                new ReviewHistoryItem(10L, BASE_TIME.plus(Duration.ofDays(38)), ReviewRating.HARD, CardState.REVIEW),

                new ReviewHistoryItem(11L, BASE_TIME, ReviewRating.AGAIN, CardState.NEW),
                new ReviewHistoryItem(11L, BASE_TIME.plus(Duration.ofDays(5)), ReviewRating.AGAIN, CardState.REVIEW),

                new ReviewHistoryItem(12L, BASE_TIME, ReviewRating.GOOD, CardState.NEW),
                new ReviewHistoryItem(12L, BASE_TIME.plus(Duration.ofDays(2)), ReviewRating.GOOD, CardState.REVIEW)
        );

        Dataset dataset = sequenceBuilder.buildDataset(items);
        EvaluationMetrics fromSamples = lossFunction.evaluateSamples(dataset.samples(), parameters);
        EvaluationMetrics fromSequences = lossFunction.evaluateSequences(dataset.sequences(), parameters);

        assertEquals(4, fromSamples.sampleCount());
        assertEquals(fromSamples.sampleCount(), fromSequences.sampleCount());
        assertEquals(fromSamples.logLoss(), fromSequences.logLoss(), EPSILON);
        assertEquals(fromSamples.rmseBins(), fromSequences.rmseBins(), EPSILON);

        // Đối chiếu tính tay RMSE 20 nhóm trên từng mẫu
        double[] predSums = new double[20];
        double[] actualSums = new double[20];
        int[] counts = new int[20];
        for (TrainingSample sample : dataset.samples()) {
            double p = lossFunction.predictRetrievability(sample, math);
            int bin = Math.min(19, Math.max(0, (int) Math.floor(p * 20)));
            predSums[bin] += p;
            actualSums[bin] += sample.actualRecall();
            counts[bin]++;
        }
        double weightedSq = 0.0;
        for (int b = 0; b < 20; b++) {
            if (counts[b] > 0) {
                double diff = (predSums[b] / counts[b]) - (actualSums[b] / counts[b]);
                weightedSq += counts[b] * diff * diff;
            }
        }
        double expectedRmse = Math.sqrt(weightedSq / dataset.reviewCount());
        assertEquals(expectedRmse, fromSequences.rmseBins(), EPSILON);
    }

    @Test
    void shouldClampExtremeProbabilitiesAndComputeL2RegularizationAccurately() {
        // Kiểm tra an toàn số học khi xác suất bằng 0.0 hoặc 1.0 (ví dụ deltaDays = 0)
        double lossFailAtOne = lossFunction.binaryCrossEntropy(1.0, 0);
        double lossPassAtZero = lossFunction.binaryCrossEntropy(0.0, 1);
        assertTrue(Double.isFinite(lossFailAtOne));
        assertTrue(Double.isFinite(lossPassAtZero));
        assertEquals(
                -Math.log(1.0 - (1.0 - FsrsLossFunction.PROBABILITY_EPSILON)),
                lossFailAtOne,
                EPSILON
        );
        assertEquals(-Math.log(FsrsLossFunction.PROBABILITY_EPSILON), lossPassAtZero, EPSILON);

        double[] defaults = FsrsParameters.defaults().weightsCopy();
        double[] shifted = FsrsParameters.defaults().weightsCopy();
        shifted[0] += 0.5;
        shifted[20] += 0.2;
        double expectedPenalty = 0.5 * 0.01 * (0.5 * 0.5 + 0.2 * 0.2);
        assertEquals(expectedPenalty, lossFunction.l2Penalty(shifted, defaults, 0.01), EPSILON);
    }
}
