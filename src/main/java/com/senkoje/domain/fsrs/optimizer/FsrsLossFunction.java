package com.senkoje.domain.fsrs.optimizer;

import com.senkoje.domain.fsrs.FsrsMath;
import com.senkoje.domain.fsrs.FsrsMemoryState;
import com.senkoje.domain.fsrs.FsrsParameters;
import com.senkoje.domain.fsrs.optimizer.ReviewSequenceBuilder.CardReviewSequence;
import com.senkoje.domain.fsrs.optimizer.ReviewSequenceBuilder.HistoryStep;
import com.senkoje.domain.fsrs.optimizer.ReviewSequenceBuilder.TrainingSample;
import com.senkoje.domain.model.ReviewRating;
import java.util.List;
import java.util.Objects;

/**
 * Hàm mất mát entropy chéo nhị phân (binary cross-entropy) và chỉ số hiệu chuẩn RMSE theo nhóm
 * cho bài toán tối ưu hóa trọng số FSRS-6.
 *
 * <p>Mọi phép tính trạng thái trí nhớ (độ ổn định khởi đầu, cập nhật ngắn hạn w17-w19, cập nhật dài hạn,
 * cập nhật độ khó và đường cong quên với hệ số suy giảm w20) đều gọi trực tiếp qua {@link FsrsMath}
 * và tuyệt đối không sao chép công thức FSRS-6.
 */
public final class FsrsLossFunction {

    public static final double PROBABILITY_EPSILON = 1e-7;
    public static final int DEFAULT_RMSE_BIN_COUNT = 20;

    /**
     * Tính xác suất nhớ lại dự đoán cho một mẫu huấn luyện bằng cách phát lại tiền tố lịch sử qua {@link FsrsMath}.
     *
     * @param sample mẫu huấn luyện cần dự đoán
     * @param math bộ công thức FSRS-6 ứng với bộ trọng số đang xét
     * @return xác suất nhớ lại dự đoán trong đoạn [0.0, 1.0]
     */
    public double predictRetrievability(TrainingSample sample, FsrsMath math) {
        Objects.requireNonNull(sample, "sample must not be null");
        Objects.requireNonNull(math, "math must not be null");

        List<HistoryStep> prefix = sample.historyPrefix();
        FsrsMemoryState state = math.initialMemoryState(prefix.getFirst().rating());
        for (int i = 1; i < prefix.size(); i++) {
            HistoryStep step = prefix.get(i);
            state = math.nextMemoryState(state, step.elapsedDays(), step.rating());
        }
        return math.retrievability(sample.deltaDays(), state.stability());
    }

    /**
     * Tính mất mát entropy chéo nhị phân cho một cặp xác suất dự đoán và nhãn nhớ lại thực tế.
     *
     * @param predictedRetrievability xác suất nhớ lại dự đoán từ đường cong quên FSRS-6
     * @param actualRecall nhãn thực tế (0 nếu quên, 1 nếu nhớ)
     * @return giá trị binary cross-entropy không âm
     */
    public double binaryCrossEntropy(double predictedRetrievability, int actualRecall) {
        if (actualRecall != 0 && actualRecall != 1) {
            throw new IllegalArgumentException("actualRecall must be 0 or 1");
        }
        double safeProb = clampProbability(predictedRetrievability);
        return actualRecall == 1 ? -Math.log(safeProb) : -Math.log(1.0 - safeProb);
    }

    /**
     * Tính mất mát entropy chéo nhị phân cho một mẫu huấn luyện đơn lẻ.
     *
     * @param sample mẫu huấn luyện
     * @param math bộ công thức FSRS-6
     * @return mất mát binary cross-entropy của mẫu
     */
    public double sampleLoss(TrainingSample sample, FsrsMath math) {
        double predicted = predictRetrievability(sample, math);
        return binaryCrossEntropy(predicted, sample.actualRecall());
    }

    /**
     * Tính mất mát entropy chéo nhị phân trung bình trên một danh sách mẫu huấn luyện.
     *
     * @param samples danh sách mẫu huấn luyện không rỗng
     * @param parameters bộ tham số FSRS-6 cần đánh giá
     * @return mất mát trung bình trên toàn bộ mẫu
     */
    public double averageLoss(List<TrainingSample> samples, FsrsParameters parameters) {
        return evaluateSamples(samples, parameters, DEFAULT_RMSE_BIN_COUNT).logLoss();
    }

    /**
     * Tính mất mát entropy chéo nhị phân trung bình trên danh sách chuỗi thẻ theo độ phức tạp tuyến tính O(N).
     * Kết quả khớp chính xác với việc đánh giá từng {@link TrainingSample} tương ứng.
     *
     * @param sequences danh sách chuỗi ôn tập theo thẻ không rỗng
     * @param parameters bộ tham số FSRS-6 cần đánh giá
     * @return mất mát trung bình trên toàn bộ lượt ôn tập
     */
    public double averageLossForSequences(List<CardReviewSequence> sequences, FsrsParameters parameters) {
        Objects.requireNonNull(sequences, "sequences must not be null");
        Objects.requireNonNull(parameters, "parameters must not be null");
        if (sequences.isEmpty()) {
            throw new IllegalArgumentException("sequences must not be empty");
        }

        FsrsMath math = new FsrsMath(parameters);
        double totalLoss = 0.0;
        int totalSamples = 0;

        for (CardReviewSequence sequence : sequences) {
            List<HistoryStep> steps = sequence.steps();
            FsrsMemoryState state = math.initialMemoryState(steps.getFirst().rating());
            int lastIndex = steps.size() - 1;
            for (int i = 1; i <= lastIndex; i++) {
                HistoryStep step = steps.get(i);
                double predicted = math.retrievability(step.elapsedDays(), state.stability());
                int actualRecall = step.rating() == ReviewRating.AGAIN ? 0 : 1;
                totalLoss += binaryCrossEntropy(predicted, actualRecall);
                totalSamples++;
                // Không cần cập nhật trạng thái sau bước cuối cùng của thẻ
                if (i < lastIndex) {
                    state = math.nextMemoryState(state, step.elapsedDays(), step.rating());
                }
            }
        }
        return totalLoss / totalSamples;
    }

    /**
     * Đánh giá đồng thời log loss và RMSE theo 20 nhóm xác suất dự đoán trên danh sách mẫu huấn luyện.
     *
     * @param samples danh sách mẫu huấn luyện không rỗng
     * @param parameters bộ tham số FSRS-6
     * @return cặp chỉ số log loss và RMSE(bins)
     */
    public EvaluationMetrics evaluateSamples(List<TrainingSample> samples, FsrsParameters parameters) {
        return evaluateSamples(samples, parameters, DEFAULT_RMSE_BIN_COUNT);
    }

    /**
     * Đánh giá đồng thời log loss và RMSE theo số nhóm xác suất dự đoán chỉ định trên danh sách mẫu huấn luyện.
     *
     * @param samples danh sách mẫu huấn luyện không rỗng
     * @param parameters bộ tham số FSRS-6
     * @param binCount số nhóm hiệu chuẩn (mặc định 20)
     * @return cặp chỉ số log loss và RMSE(bins)
     */
    public EvaluationMetrics evaluateSamples(
            List<TrainingSample> samples,
            FsrsParameters parameters,
            int binCount
    ) {
        Objects.requireNonNull(samples, "samples must not be null");
        Objects.requireNonNull(parameters, "parameters must not be null");
        if (samples.isEmpty()) {
            throw new IllegalArgumentException("samples must not be empty");
        }
        validateBinCount(binCount);

        FsrsMath math = new FsrsMath(parameters);
        BinAccumulator accumulator = new BinAccumulator(binCount);
        for (TrainingSample sample : samples) {
            double predicted = predictRetrievability(sample, math);
            accumulator.add(predicted, sample.actualRecall(), binaryCrossEntropy(predicted, sample.actualRecall()));
        }
        return accumulator.toMetrics();
    }

    /**
     * Đánh giá đồng thời log loss và RMSE theo 20 nhóm xác suất dự đoán trên danh sách chuỗi thẻ.
     *
     * @param sequences danh sách chuỗi ôn tập theo thẻ không rỗng
     * @param parameters bộ tham số FSRS-6
     * @return cặp chỉ số log loss và RMSE(bins)
     */
    public EvaluationMetrics evaluateSequences(List<CardReviewSequence> sequences, FsrsParameters parameters) {
        return evaluateSequences(sequences, parameters, DEFAULT_RMSE_BIN_COUNT);
    }

    /**
     * Đánh giá đồng thời log loss và RMSE theo số nhóm chỉ định trên danh sách chuỗi thẻ với độ phức tạp tuyến tính.
     *
     * @param sequences danh sách chuỗi ôn tập theo thẻ không rỗng
     * @param parameters bộ tham số FSRS-6
     * @param binCount số nhóm hiệu chuẩn (mặc định 20)
     * @return cặp chỉ số log loss và RMSE(bins)
     */
    public EvaluationMetrics evaluateSequences(
            List<CardReviewSequence> sequences,
            FsrsParameters parameters,
            int binCount
    ) {
        Objects.requireNonNull(sequences, "sequences must not be null");
        Objects.requireNonNull(parameters, "parameters must not be null");
        if (sequences.isEmpty()) {
            throw new IllegalArgumentException("sequences must not be empty");
        }
        validateBinCount(binCount);

        FsrsMath math = new FsrsMath(parameters);
        BinAccumulator accumulator = new BinAccumulator(binCount);
        for (CardReviewSequence sequence : sequences) {
            List<HistoryStep> steps = sequence.steps();
            FsrsMemoryState state = math.initialMemoryState(steps.getFirst().rating());
            int lastIndex = steps.size() - 1;
            for (int i = 1; i <= lastIndex; i++) {
                HistoryStep step = steps.get(i);
                double predicted = math.retrievability(step.elapsedDays(), state.stability());
                int actualRecall = step.rating() == ReviewRating.AGAIN ? 0 : 1;
                accumulator.add(predicted, actualRecall, binaryCrossEntropy(predicted, actualRecall));
                if (i < lastIndex) {
                    state = math.nextMemoryState(state, step.elapsedDays(), step.rating());
                }
            }
        }
        return accumulator.toMetrics();
    }

    /**
     * Tính thành phần điều chuẩn L2 hướng về bộ trọng số mặc định: (strength / 2) * sum((w_i - w_default_i)^2).
     *
     * @param weights mảng 21 trọng số hiện tại
     * @param defaultWeights mảng 21 trọng số mặc định làm tâm điều chuẩn
     * @param strength hệ số điều chuẩn không âm
     * @return giá trị phạt L2 không âm
     */
    public double l2Penalty(double[] weights, double[] defaultWeights, double strength) {
        if (weights == null || defaultWeights == null
                || weights.length != FsrsParameters.PARAMETER_COUNT
                || defaultWeights.length != FsrsParameters.PARAMETER_COUNT) {
            throw new IllegalArgumentException(
                    "Weight arrays must have length " + FsrsParameters.PARAMETER_COUNT
            );
        }
        if (!Double.isFinite(strength) || strength < 0.0) {
            throw new IllegalArgumentException("L2 regularization strength must be finite and non-negative");
        }
        if (strength == 0.0) {
            return 0.0;
        }
        double squaredNorm = 0.0;
        for (int i = 0; i < FsrsParameters.PARAMETER_COUNT; i++) {
            double diff = weights[i] - defaultWeights[i];
            squaredNorm += diff * diff;
        }
        return 0.5 * strength * squaredNorm;
    }

    private double clampProbability(double predicted) {
        if (!Double.isFinite(predicted)) {
            return PROBABILITY_EPSILON;
        }
        return Math.max(PROBABILITY_EPSILON, Math.min(1.0 - PROBABILITY_EPSILON, predicted));
    }

    private void validateBinCount(int binCount) {
        if (binCount < 1) {
            throw new IllegalArgumentException("binCount must be at least 1");
        }
    }

    /**
     * Kết quả đánh giá độ chính xác của một bộ trọng số FSRS-6 trên tập dữ liệu.
     *
     * @param logLoss mất mát entropy chéo nhị phân trung bình
     * @param rmseBins sai số căn bậc hai trung bình theo các nhóm xác suất dự đoán (RMSE bins)
     * @param sampleCount tổng số mẫu đã đánh giá
     */
    public record EvaluationMetrics(double logLoss, double rmseBins, int sampleCount) {
    }

    /**
     * Bộ tích lũy dùng chung để tính log loss và RMSE theo nhóm xác suất dự đoán trong đúng một lượt duyệt.
     */
    private static final class BinAccumulator {

        private final int binCount;
        private final double[] predictedSums;
        private final double[] actualSums;
        private final int[] counts;
        private double totalLoss;
        private int totalSamples;

        private BinAccumulator(int binCount) {
            this.binCount = binCount;
            this.predictedSums = new double[binCount];
            this.actualSums = new double[binCount];
            this.counts = new int[binCount];
        }

        private void add(double predicted, int actualRecall, double loss) {
            double bounded = Double.isFinite(predicted) ? Math.max(0.0, Math.min(1.0, predicted)) : 0.0;
            int binIndex = Math.min(binCount - 1, Math.max(0, (int) Math.floor(bounded * binCount)));
            predictedSums[binIndex] += bounded;
            actualSums[binIndex] += actualRecall;
            counts[binIndex]++;
            totalLoss += loss;
            totalSamples++;
        }

        private EvaluationMetrics toMetrics() {
            double meanLogLoss = totalLoss / totalSamples;
            double weightedSquaredError = 0.0;
            for (int b = 0; b < binCount; b++) {
                if (counts[b] > 0) {
                    double meanPredicted = predictedSums[b] / counts[b];
                    double meanActual = actualSums[b] / counts[b];
                    double diff = meanPredicted - meanActual;
                    weightedSquaredError += counts[b] * diff * diff;
                }
            }
            double rmseBins = Math.sqrt(weightedSquaredError / totalSamples);
            return new EvaluationMetrics(meanLogLoss, rmseBins, totalSamples);
        }
    }
}
