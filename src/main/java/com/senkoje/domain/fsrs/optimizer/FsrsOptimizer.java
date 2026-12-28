package com.senkoje.domain.fsrs.optimizer;

import com.senkoje.domain.fsrs.FsrsParameters;
import com.senkoje.domain.fsrs.optimizer.FsrsLossFunction.EvaluationMetrics;
import com.senkoje.domain.fsrs.optimizer.ReviewSequenceBuilder.CardReviewSequence;
import com.senkoje.domain.fsrs.optimizer.ReviewSequenceBuilder.Dataset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleConsumer;

/**
 * Động cơ tối ưu hóa 21 trọng số FSRS-6 thuần Java, tất định và hoạt động hoàn toàn ngoại tuyến.
 *
 * <p>Kiến trúc và lựa chọn thuật toán:
 * <ul>
 *   <li>Thuật toán tối ưu: Adam (beta1 = 0.9, beta2 = 0.999, epsilon = 1e-8) kết hợp lịch giảm tốc độ học
 *       cosine annealing và kẹp biên bằng {@link FsrsParameterBounds} sau mỗi bước cập nhật.</li>
 *   <li>Tính gradient: sai phân hữu hạn trung tâm (central finite differences, bước h = 1e-5) có tự động
 *       chuyển sang sai phân một phía khi trọng số nằm sát biên hợp lệ. Lựa chọn này tái sử dụng trực tiếp
 *       {@link com.senkoje.domain.fsrs.FsrsMath} làm nguồn chân lý duy nhất mà không sao chép phương trình FSRS-6,
 *       đồng thời vẫn tối ưu 10.000 lượt ôn tập trong khoảng dưới 1 giây nhờ đánh giá chuỗi thẻ tuyến tính O(N).</li>
 *   <li>Điều chuẩn L2 hướng về bộ trọng số mặc định để giảm quá khớp trên tập dữ liệu nhỏ.</li>
 *   <li>Chia tập huấn luyện / kiểm định tất định theo mã thẻ (mặc định 80/20) và theo dõi bộ trọng số có
 *       log loss kiểm định tốt nhất qua các epoch.</li>
 *   <li>Quy tắc chấp nhận: yêu cầu tối thiểu 1000 lượt ôn huấn luyện và 100 thẻ hợp lệ; kết quả chỉ được
 *       đánh dấu {@code accepted = true} khi log loss kiểm định cải thiện tương đối ít nhất 1%.</li>
 * </ul>
 */
public final class FsrsOptimizer {

    public static final int MIN_TRAINING_REVIEWS = 1000;
    public static final int MIN_CARDS = 100;
    public static final double MIN_RELATIVE_IMPROVEMENT = 0.01;

    public static final int DEFAULT_EPOCHS = 5;
    public static final int DEFAULT_BATCH_SIZE = 512;
    public static final double DEFAULT_LEARNING_RATE = 0.04;
    public static final double DEFAULT_L2_REGULARIZATION = 1e-4;
    public static final long DEFAULT_RANDOM_SEED = 42L;
    public static final double DEFAULT_VALIDATION_FRACTION = 0.20;

    private static final double ADAM_BETA1 = 0.9;
    private static final double ADAM_BETA2 = 0.999;
    private static final double ADAM_EPSILON = 1e-8;
    private static final double MIN_LR_RATIO = 0.05;
    private static final double FINITE_DIFFERENCE_STEP = 1e-5;
    private static final String TEMP_EVAL_VERSION = "fsrs-6-optimizer-step";

    private final Config config;
    private final ReviewSequenceBuilder sequenceBuilder;
    private final FsrsLossFunction lossFunction;

    /**
     * Khởi tạo bộ tối ưu hóa FSRS-6 với cấu hình mặc định chuẩn.
     */
    public FsrsOptimizer() {
        this(Config.defaults());
    }

    /**
     * Khởi tạo bộ tối ưu hóa FSRS-6 với cấu hình tùy chỉnh.
     *
     * @param config cấu hình siêu tham số tối ưu hóa
     */
    public FsrsOptimizer(Config config) {
        this.config = Objects.requireNonNull(config, "config must not be null");
        this.sequenceBuilder = new ReviewSequenceBuilder();
        this.lossFunction = new FsrsLossFunction();
    }

    /**
     * Trả về cấu hình siêu tham số hiện tại của bộ tối ưu hóa.
     *
     * @return đối tượng Config
     */
    public Config config() {
        return config;
    }

    /**
     * Tối ưu hóa 21 trọng số FSRS-6 từ lịch sử ôn tập mà không cần tín hiệu hủy hay callback tiến độ.
     *
     * @param reviewHistory tập hợp các lượt ôn tập lịch sử
     * @param targetParameterVersion mã phiên bản bộ tham số do lớp gọi tạo ra
     * @return kết quả tối ưu hóa bất biến
     */
    public OptimizationResult optimize(
            Collection<ReviewHistoryItem> reviewHistory,
            String targetParameterVersion
    ) {
        return optimize(reviewHistory, targetParameterVersion, () -> false, ignored -> {
        });
    }

    /**
     * Tối ưu hóa 21 trọng số FSRS-6 với hỗ trợ hủy hợp tác và báo cáo tiến độ liên tục trong [0.0, 1.0].
     *
     * @param reviewHistory tập hợp các lượt ôn tập lịch sử
     * @param targetParameterVersion mã phiên bản bộ tham số do lớp gọi tạo ra (ví dụ fsrs-6-user-ja-20260501120000)
     * @param isCancelled hàm kiểm tra yêu cầu hủy hợp tác (nếu null sẽ coi như không bao giờ hủy)
     * @param progressCallback hàm nhận tiến độ trong đoạn [0.0, 1.0] (nếu null sẽ bỏ qua)
     * @return kết quả tối ưu hóa bất biến
     */
    public OptimizationResult optimize(
            Collection<ReviewHistoryItem> reviewHistory,
            String targetParameterVersion,
            BooleanSupplier isCancelled,
            DoubleConsumer progressCallback
    ) {
        Objects.requireNonNull(reviewHistory, "reviewHistory must not be null");
        if (targetParameterVersion == null || targetParameterVersion.isBlank()) {
            throw new IllegalArgumentException("targetParameterVersion must not be blank");
        }
        BooleanSupplier cancelCheck = isCancelled != null ? isCancelled : () -> false;
        DoubleConsumer progress = progressCallback != null ? progressCallback : ignored -> {
        };

        if (cancelCheck.getAsBoolean()) {
            return OptimizationResult.cancelled(0, 0);
        }

        Dataset dataset = sequenceBuilder.buildDataset(reviewHistory);
        int totalReviews = dataset.reviewCount();
        int totalCards = dataset.cardCount();

        if (cancelCheck.getAsBoolean()) {
            return OptimizationResult.cancelled(totalReviews, totalCards);
        }

        // Kiểm tra ngưỡng tối thiểu trước khi chạy thuật toán tối ưu
        if (totalReviews < config.minTrainingReviews() || totalCards < config.minCards()) {
            return OptimizationResult.insufficientData(totalReviews, totalCards);
        }

        // Chia tập huấn luyện và tập kiểm định tất định theo mã thẻ (80/20)
        List<CardReviewSequence> shuffledCards = new ArrayList<>(dataset.sequences());
        Collections.shuffle(shuffledCards, new Random(config.randomSeed()));

        int validationCardCount = Math.max(1, (int) Math.round(totalCards * config.validationFraction()));
        validationCardCount = Math.min(validationCardCount, totalCards - 1);

        List<CardReviewSequence> validationSequences = List.copyOf(shuffledCards.subList(0, validationCardCount));
        List<CardReviewSequence> trainingSequences = new ArrayList<>(
                shuffledCards.subList(validationCardCount, totalCards)
        );

        // Đánh giá chỉ số nền của bộ trọng số mặc định trên tập kiểm định
        FsrsParameters defaultParameters = FsrsParameters.defaults();
        double[] defaultWeights = defaultParameters.weightsCopy();
        EvaluationMetrics baselineMetrics = lossFunction.evaluateSequences(validationSequences, defaultParameters);
        progress.accept(0.0);

        // Khởi tạo trạng thái bộ tối ưu Adam từ bộ trọng số mặc định
        double[] weights = Arrays.copyOf(defaultWeights, defaultWeights.length);
        double[] firstMoment = new double[FsrsParameters.PARAMETER_COUNT];
        double[] secondMoment = new double[FsrsParameters.PARAMETER_COUNT];
        double[] gradientBuffer = new double[FsrsParameters.PARAMETER_COUNT];
        double[] trialWeights = new double[FsrsParameters.PARAMETER_COUNT];

        int trainingReviewCount = countSamples(trainingSequences);
        int estimatedBatchesPerEpoch = Math.max(1, (trainingReviewCount + config.batchSize() - 1) / config.batchSize());
        int estimatedTotalSteps = Math.max(1, estimatedBatchesPerEpoch * config.epochs());

        double[] bestWeights = null;
        EvaluationMetrics bestValidationMetrics = null;
        int globalStep = 0;

        for (int epoch = 0; epoch < config.epochs(); epoch++) {
            if (cancelCheck.getAsBoolean()) {
                return OptimizationResult.cancelled(totalReviews, totalCards);
            }

            // Xáo trộn tập thẻ huấn luyện một cách tất định riêng cho từng epoch
            Collections.shuffle(trainingSequences, new Random(config.randomSeed() + 31L * (epoch + 1L)));
            List<List<CardReviewSequence>> miniBatches = buildMiniBatches(trainingSequences, config.batchSize());
            int batchesInEpoch = miniBatches.size();

            for (int batchIndex = 0; batchIndex < batchesInEpoch; batchIndex++) {
                if (cancelCheck.getAsBoolean()) {
                    return OptimizationResult.cancelled(totalReviews, totalCards);
                }

                List<CardReviewSequence> batch = miniBatches.get(batchIndex);
                computeCentralDifferenceGradients(
                        batch,
                        weights,
                        defaultWeights,
                        trialWeights,
                        gradientBuffer
                );

                globalStep++;
                double currentLr = cosineAnnealedLearningRate(config.learningRate(), globalStep, estimatedTotalSteps);
                double biasCorrection1 = 1.0 - Math.pow(ADAM_BETA1, globalStep);
                double biasCorrection2 = 1.0 - Math.pow(ADAM_BETA2, globalStep);

                for (int j = 0; j < FsrsParameters.PARAMETER_COUNT; j++) {
                    double grad = Double.isFinite(gradientBuffer[j]) ? gradientBuffer[j] : 0.0;
                    firstMoment[j] = ADAM_BETA1 * firstMoment[j] + (1.0 - ADAM_BETA1) * grad;
                    secondMoment[j] = ADAM_BETA2 * secondMoment[j] + (1.0 - ADAM_BETA2) * grad * grad;
                    double mHat = firstMoment[j] / biasCorrection1;
                    double vHat = secondMoment[j] / biasCorrection2;
                    weights[j] -= currentLr * mHat / (Math.sqrt(vHat) + ADAM_EPSILON);
                }
                FsrsParameterBounds.clampInPlace(weights);

                double completedFraction = (epoch + (double) (batchIndex + 1) / batchesInEpoch) / config.epochs();
                progress.accept(Math.min(0.99, Math.max(0.0, completedFraction)));
            }

            FsrsParameters epochCandidate = FsrsParameters.of(targetParameterVersion, weights);
            EvaluationMetrics epochMetrics = lossFunction.evaluateSequences(validationSequences, epochCandidate);
            if (bestValidationMetrics == null || epochMetrics.logLoss() < bestValidationMetrics.logLoss()) {
                bestValidationMetrics = epochMetrics;
                bestWeights = Arrays.copyOf(weights, weights.length);
            }
        }

        if (cancelCheck.getAsBoolean()) {
            return OptimizationResult.cancelled(totalReviews, totalCards);
        }

        FsrsParameters finalParameters = FsrsParameters.of(targetParameterVersion, bestWeights);
        double relativeImprovement = baselineMetrics.logLoss() > 0.0
                ? (baselineMetrics.logLoss() - bestValidationMetrics.logLoss()) / baselineMetrics.logLoss()
                : 0.0;
        boolean accepted = Double.isFinite(relativeImprovement)
                && relativeImprovement >= config.minRelativeImprovement();

        progress.accept(1.0);
        return OptimizationResult.completed(
                finalParameters,
                totalReviews,
                totalCards,
                baselineMetrics.logLoss(),
                bestValidationMetrics.logLoss(),
                baselineMetrics.rmseBins(),
                bestValidationMetrics.rmseBins(),
                accepted
        );
    }

    /**
     * Tính gradient mất mát theo từng trọng số bằng sai phân hữu hạn trung tâm kèm đạo hàm phạt L2 giải tích.
     * Khi một trọng số chạm biên dưới hoặc biên trên, bước kẹp tự động chuyển về sai phân tiến hoặc lùi hợp lệ.
     */
    private void computeCentralDifferenceGradients(
            List<CardReviewSequence> batch,
            double[] weights,
            double[] defaultWeights,
            double[] trialWeights,
            double[] gradientOut
    ) {
        System.arraycopy(weights, 0, trialWeights, 0, FsrsParameters.PARAMETER_COUNT);
        double baseLoss = Double.NaN;

        for (int j = 0; j < FsrsParameters.PARAMETER_COUNT; j++) {
            double original = weights[j];
            double lower = FsrsParameterBounds.lowerBound(j);
            double upper = FsrsParameterBounds.upperBound(j);

            double plus = Math.min(upper, original + FINITE_DIFFERENCE_STEP);
            double minus = Math.max(lower, original - FINITE_DIFFERENCE_STEP);
            double span = plus - minus;

            double dataGrad;
            if (span <= 0.0) {
                dataGrad = 0.0;
            } else {
                double lossPlus;
                if (plus == original) {
                    if (Double.isNaN(baseLoss)) {
                        baseLoss = lossFunction.averageLossForSequences(
                                batch,
                                FsrsParameters.of(TEMP_EVAL_VERSION, weights)
                        );
                    }
                    lossPlus = baseLoss;
                } else {
                    trialWeights[j] = plus;
                    lossPlus = lossFunction.averageLossForSequences(
                            batch,
                            FsrsParameters.of(TEMP_EVAL_VERSION, trialWeights)
                    );
                }

                double lossMinus;
                if (minus == original) {
                    if (Double.isNaN(baseLoss)) {
                        baseLoss = lossFunction.averageLossForSequences(
                                batch,
                                FsrsParameters.of(TEMP_EVAL_VERSION, weights)
                        );
                    }
                    lossMinus = baseLoss;
                } else {
                    trialWeights[j] = minus;
                    lossMinus = lossFunction.averageLossForSequences(
                            batch,
                            FsrsParameters.of(TEMP_EVAL_VERSION, trialWeights)
                    );
                }

                trialWeights[j] = original;
                dataGrad = (lossPlus - lossMinus) / span;
            }

            // Cộng đạo hàm chính xác của phạt điều chuẩn L2 hướng về bộ trọng số mặc định
            double l2Grad = config.l2Regularization() * (original - defaultWeights[j]);
            gradientOut[j] = dataGrad + l2Grad;
        }
    }

    private List<List<CardReviewSequence>> buildMiniBatches(
            List<CardReviewSequence> trainingSequences,
            int targetBatchSize
    ) {
        List<List<CardReviewSequence>> batches = new ArrayList<>();
        List<CardReviewSequence> currentBatch = new ArrayList<>();
        int currentSampleCount = 0;

        for (CardReviewSequence sequence : trainingSequences) {
            currentBatch.add(sequence);
            currentSampleCount += sequence.trainingSampleCount();
            if (currentSampleCount >= targetBatchSize) {
                batches.add(currentBatch);
                currentBatch = new ArrayList<>();
                currentSampleCount = 0;
            }
        }
        if (!currentBatch.isEmpty()) {
            batches.add(currentBatch);
        }
        return batches;
    }

    private int countSamples(List<CardReviewSequence> sequences) {
        int total = 0;
        for (CardReviewSequence sequence : sequences) {
            total += sequence.trainingSampleCount();
        }
        return total;
    }

    private double cosineAnnealedLearningRate(double baseLearningRate, int step, int totalSteps) {
        double progress = Math.min(1.0, (double) (step - 1) / Math.max(1, totalSteps));
        double cosineFactor = 0.5 * (1.0 + Math.cos(Math.PI * progress));
        return baseLearningRate * (MIN_LR_RATIO + (1.0 - MIN_LR_RATIO) * cosineFactor);
    }

    /**
     * Cấu hình siêu tham số bất biến cho {@link FsrsOptimizer}.
     *
     * @param epochs số vòng lặp qua toàn bộ tập huấn luyện (mặc định 5)
     * @param batchSize kích thước mục tiêu của mỗi mini-batch theo số lượt ôn (mặc định 512)
     * @param learningRate tốc độ học khởi đầu của Adam (mặc định 0.04)
     * @param l2Regularization hệ số điều chuẩn L2 hướng về bộ trọng số mặc định (mặc định 1e-4)
     * @param randomSeed hạt giống tất định cho chia tập kiểm định và xáo trộn mini-batch
     * @param validationFraction tỷ lệ thẻ dành cho tập kiểm định (mặc định 0.20)
     * @param minTrainingReviews ngưỡng tối thiểu tổng số lượt ôn huấn luyện (mặc định 1000)
     * @param minCards ngưỡng tối thiểu số thẻ hợp lệ (mặc định 100)
     * @param minRelativeImprovement ngưỡng cải thiện tương đối tối thiểu của log loss kiểm định (mặc định 0.01)
     */
    public record Config(
            int epochs,
            int batchSize,
            double learningRate,
            double l2Regularization,
            long randomSeed,
            double validationFraction,
            int minTrainingReviews,
            int minCards,
            double minRelativeImprovement
    ) {

        /**
         * Kiểm tra tính hợp lệ của toàn bộ siêu tham số tối ưu hóa.
         */
        public Config {
            if (epochs < 1) {
                throw new IllegalArgumentException("epochs must be at least 1");
            }
            if (batchSize < 1) {
                throw new IllegalArgumentException("batchSize must be at least 1");
            }
            if (!Double.isFinite(learningRate) || learningRate <= 0.0) {
                throw new IllegalArgumentException("learningRate must be finite and positive");
            }
            if (!Double.isFinite(l2Regularization) || l2Regularization < 0.0) {
                throw new IllegalArgumentException("l2Regularization must be finite and non-negative");
            }
            if (!Double.isFinite(validationFraction) || validationFraction <= 0.0 || validationFraction > 0.5) {
                throw new IllegalArgumentException("validationFraction must be in (0.0, 0.5]");
            }
            if (minTrainingReviews < 1) {
                throw new IllegalArgumentException("minTrainingReviews must be at least 1");
            }
            if (minCards < 2) {
                throw new IllegalArgumentException("minCards must be at least 2");
            }
            if (!Double.isFinite(minRelativeImprovement) || minRelativeImprovement < 0.0) {
                throw new IllegalArgumentException("minRelativeImprovement must be finite and non-negative");
            }
        }

        /**
         * Trả về bộ cấu hình mặc định chuẩn của động cơ tối ưu FSRS-6.
         *
         * @return cấu hình mặc định
         */
        public static Config defaults() {
            return new Config(
                    DEFAULT_EPOCHS,
                    DEFAULT_BATCH_SIZE,
                    DEFAULT_LEARNING_RATE,
                    DEFAULT_L2_REGULARIZATION,
                    DEFAULT_RANDOM_SEED,
                    DEFAULT_VALIDATION_FRACTION,
                    MIN_TRAINING_REVIEWS,
                    MIN_CARDS,
                    MIN_RELATIVE_IMPROVEMENT
            );
        }
    }
}
