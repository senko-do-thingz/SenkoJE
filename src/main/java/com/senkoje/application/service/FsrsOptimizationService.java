package com.senkoje.application.service;

import com.senkoje.domain.fsrs.optimizer.FsrsOptimizer;
import com.senkoje.domain.fsrs.optimizer.OptimizationResult;
import com.senkoje.domain.fsrs.optimizer.OptimizationResult.Status;
import com.senkoje.domain.fsrs.optimizer.ReviewHistoryItem;
import com.senkoje.domain.fsrs.optimizer.ReviewSequenceBuilder;
import com.senkoje.domain.model.FsrsParameterSet;
import com.senkoje.domain.model.FsrsParameterSet.Source;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.repository.FsrsParameterSetRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleConsumer;

/**
 * Dịch vụ ứng dụng điều phối quy trình cá nhân hóa FSRS-6 ngoại tuyến theo từng ngôn ngữ học:
 * kiểm tra mức độ đủ dữ liệu, tải lịch sử ôn tập theo luồng, chạy {@link FsrsOptimizer},
 * lưu bộ tham số ở trạng thái chưa kích hoạt, kích hoạt / hoàn nguyên trong giao dịch
 * và xóa bộ đệm {@link FsrsSchedulerProvider} để áp dụng ngay ở lượt ôn tập kế tiếp.
 */
public class FsrsOptimizationService {

    public static final int DEFAULT_HISTORY_LIMIT = 10;

    private static final DateTimeFormatter VERSION_TIMESTAMP_FORMATTER =
            DateTimeFormatter.ofPattern("yyyyMMddHHmmss").withZone(ZoneOffset.UTC);

    private final FsrsParameterSetRepository parameterSetRepository;
    private final FsrsSchedulerProvider schedulerProvider;
    private final FsrsOptimizer optimizer;
    private final ReviewSequenceBuilder sequenceBuilder;
    private final Clock clock;

    /**
     * Khởi tạo dịch vụ tối ưu hóa với động cơ {@link FsrsOptimizer} cấu hình mặc định.
     *
     * @param parameterSetRepository kho lưu trữ bộ tham số FSRS-6
     * @param schedulerProvider nhà cung cấp bộ lập lịch theo ngôn ngữ
     * @param clock nguồn thời gian ứng dụng
     */
    public FsrsOptimizationService(
            FsrsParameterSetRepository parameterSetRepository,
            FsrsSchedulerProvider schedulerProvider,
            Clock clock
    ) {
        this(parameterSetRepository, schedulerProvider, new FsrsOptimizer(), clock);
    }

    /**
     * Khởi tạo dịch vụ tối ưu hóa với thể hiện {@link FsrsOptimizer} tùy chỉnh (hữu ích cho kiểm thử).
     *
     * @param parameterSetRepository kho lưu trữ bộ tham số FSRS-6
     * @param schedulerProvider nhà cung cấp bộ lập lịch theo ngôn ngữ
     * @param optimizer động cơ tối ưu hóa FSRS-6
     * @param clock nguồn thời gian ứng dụng
     */
    public FsrsOptimizationService(
            FsrsParameterSetRepository parameterSetRepository,
            FsrsSchedulerProvider schedulerProvider,
            FsrsOptimizer optimizer,
            Clock clock
    ) {
        this.parameterSetRepository = Objects.requireNonNull(
                parameterSetRepository,
                "parameterSetRepository must not be null"
        );
        this.schedulerProvider = Objects.requireNonNull(
                schedulerProvider,
                "schedulerProvider must not be null"
        );
        this.optimizer = Objects.requireNonNull(optimizer, "optimizer must not be null");
        this.sequenceBuilder = new ReviewSequenceBuilder();
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * Trả về cấu hình siêu tham số hiện hành của động cơ tối ưu hóa (gồm ngưỡng tối thiểu).
     *
     * @return cấu hình FsrsOptimizer.Config
     */
    public FsrsOptimizer.Config getOptimizerConfig() {
        return optimizer.config();
    }

    /**
     * Tính toán số lượt ôn tập và số thẻ hợp lệ cho quá trình tối ưu hóa của một ngôn ngữ học
     * bằng cách duyệt luồng từng thẻ (bộ nhớ O(1) theo từng thẻ) theo đúng quy tắc của {@link ReviewSequenceBuilder}.
     *
     * @param targetLanguage ngôn ngữ mục tiêu cần kiểm tra
     * @return bản tóm tắt mức độ đủ dữ liệu tối ưu hóa
     */
    public EligibilitySummary getEligibility(TargetLanguage targetLanguage) {
        Objects.requireNonNull(targetLanguage, "targetLanguage must not be null");
        int[] counters = new int[2]; // counters[0] = eligibleReviews, counters[1] = eligibleCards
        long[] currentCardId = {Long.MIN_VALUE};
        List<ReviewHistoryItem> currentCardBuffer = new ArrayList<>();

        parameterSetRepository.streamReviewHistoryByLanguage(
                targetLanguage,
                item -> {
                    if (!currentCardBuffer.isEmpty() && item.cardId() != currentCardId[0]) {
                        accumulateCardEligibility(currentCardBuffer, counters);
                        currentCardBuffer.clear();
                    }
                    currentCardId[0] = item.cardId();
                    currentCardBuffer.add(item);
                },
                () -> false
        );
        if (!currentCardBuffer.isEmpty()) {
            accumulateCardEligibility(currentCardBuffer, counters);
        }

        FsrsOptimizer.Config config = optimizer.config();
        return new EligibilitySummary(
                targetLanguage,
                counters[0],
                counters[1],
                config.minTrainingReviews(),
                config.minCards()
        );
    }

    /**
     * Lấy bộ tham số cá nhân hóa đang kích hoạt cho một ngôn ngữ mục tiêu (rỗng nếu đang dùng mặc định).
     *
     * @param targetLanguage ngôn ngữ mục tiêu
     * @return bộ tham số đang kích hoạt nếu có
     */
    public Optional<FsrsParameterSet> getActiveParameterSet(TargetLanguage targetLanguage) {
        Objects.requireNonNull(targetLanguage, "targetLanguage must not be null");
        return parameterSetRepository.findActiveByLanguage(targetLanguage);
    }

    /**
     * Lấy mã phiên bản bộ tham số đang có hiệu lực cho một ngôn ngữ mục tiêu
     * (trả về {@code fsrs-6-default-v1} khi chưa kích hoạt bộ tham số cá nhân hóa).
     *
     * @param targetLanguage ngôn ngữ mục tiêu
     * @return mã phiên bản bộ tham số hiện hành
     */
    public String getActiveParameterVersion(TargetLanguage targetLanguage) {
        Objects.requireNonNull(targetLanguage, "targetLanguage must not be null");
        return schedulerProvider.getActiveParameterVersion(targetLanguage);
    }

    /**
     * Lấy danh sách lịch sử tối đa 10 bộ tham số gần nhất của một ngôn ngữ mục tiêu.
     *
     * @param targetLanguage ngôn ngữ mục tiêu
     * @return danh sách các bộ tham số sắp xếp mới nhất trước
     */
    public List<FsrsParameterSet> listHistory(TargetLanguage targetLanguage) {
        return listHistory(targetLanguage, DEFAULT_HISTORY_LIMIT);
    }

    /**
     * Lấy danh sách lịch sử các bộ tham số gần nhất của một ngôn ngữ mục tiêu với giới hạn chỉ định.
     *
     * @param targetLanguage ngôn ngữ mục tiêu
     * @param limit số bản ghi tối đa
     * @return danh sách các bộ tham số sắp xếp mới nhất trước
     */
    public List<FsrsParameterSet> listHistory(TargetLanguage targetLanguage, int limit) {
        Objects.requireNonNull(targetLanguage, "targetLanguage must not be null");
        return parameterSetRepository.findRecentByLanguage(targetLanguage, limit);
    }

    /**
     * Tải luồng lịch sử ôn tập theo ngôn ngữ mục tiêu, chạy {@link FsrsOptimizer} với hỗ trợ hủy hợp tác
     * và báo cáo tiến độ, đồng thời lưu kết quả ở trạng thái chưa kích hoạt nếu đạt tiêu chuẩn chấp nhận.
     *
     * <p>Hàm này thực hiện đọc SQLite và tính toán nặng; tầng trình bày phải gọi trên {@code BackgroundTaskExecutor}.
     *
     * @param targetLanguage ngôn ngữ mục tiêu cần tối ưu hóa (JA hoặc EN)
     * @param isCancelled hàm kiểm tra tín hiệu hủy hợp tác (có thể null)
     * @param progressCallback hàm nhận tiến độ trong đoạn [0.0, 1.0] (có thể null)
     * @return kết quả tối ưu hóa kèm bản ghi đã lưu (chỉ có mặt khi hoàn tất và {@code accepted == true})
     */
    public OptimizationRunOutcome optimize(
            TargetLanguage targetLanguage,
            BooleanSupplier isCancelled,
            DoubleConsumer progressCallback
    ) {
        Objects.requireNonNull(targetLanguage, "targetLanguage must not be null");
        BooleanSupplier cancelCheck = isCancelled != null ? isCancelled : () -> false;
        DoubleConsumer progress = progressCallback != null ? progressCallback : ignored -> {
        };

        if (cancelCheck.getAsBoolean()) {
            return new OptimizationRunOutcome(OptimizationResult.cancelled(0, 0), Optional.empty());
        }

        progress.accept(0.0);
        List<ReviewHistoryItem> historyItems = new ArrayList<>();
        parameterSetRepository.streamReviewHistoryByLanguage(
                targetLanguage,
                historyItems::add,
                cancelCheck
        );

        if (cancelCheck.getAsBoolean()) {
            return new OptimizationRunOutcome(OptimizationResult.cancelled(0, 0), Optional.empty());
        }

        Instant createdAt = clock.instant();
        String targetParameterVersion = buildUniqueParameterVersion(targetLanguage, createdAt);
        OptimizationResult result = optimizer.optimize(
                historyItems,
                targetParameterVersion,
                cancelCheck,
                progress
        );

        // Chỉ lưu vào fsrs_parameter_sets ở trạng thái chưa kích hoạt khi tối ưu hoàn tất và đạt ngưỡng chấp nhận (>= 1%)
        if (result.status() == Status.OPTIMIZED && result.accepted()) {
            FsrsParameterSet toSave = new FsrsParameterSet(
                    null,
                    targetLanguage,
                    result.parameters().parameterVersion(),
                    result.parameters().weightsCopy(),
                    Source.OPTIMIZED,
                    result.reviewCount(),
                    result.cardCount(),
                    result.logLossBefore(),
                    result.logLossAfter(),
                    result.rmseBefore(),
                    result.rmseAfter(),
                    false,
                    createdAt
            );
            FsrsParameterSet saved = parameterSetRepository.insert(toSave);
            return new OptimizationRunOutcome(result, Optional.of(saved));
        }

        return new OptimizationRunOutcome(result, Optional.empty());
    }

    /**
     * Kích hoạt nguyên tử một bộ tham số đã lưu và xóa bộ đệm bộ lập lịch của ngôn ngữ đó
     * để thay đổi có hiệu lực ngay từ lượt ôn tập kế tiếp mà không cần khởi động lại.
     *
     * @param parameterSetId mã định danh bộ tham số cần kích hoạt
     * @return bộ tham số đã được kích hoạt
     */
    public FsrsParameterSet activate(long parameterSetId) {
        FsrsParameterSet activated = parameterSetRepository.activate(parameterSetId);
        schedulerProvider.invalidate(activated.targetLanguage());
        return activated;
    }

    /**
     * Đặt lại ngôn ngữ mục tiêu về bộ tham số FSRS-6 mặc định trong một giao dịch duy nhất
     * và xóa bộ đệm bộ lập lịch tương ứng.
     *
     * @param targetLanguage ngôn ngữ mục tiêu cần quay về mặc định
     */
    public void resetToDefaults(TargetLanguage targetLanguage) {
        Objects.requireNonNull(targetLanguage, "targetLanguage must not be null");
        parameterSetRepository.deactivateAllForLanguage(targetLanguage);
        schedulerProvider.invalidate(targetLanguage);
    }

    private void accumulateCardEligibility(List<ReviewHistoryItem> singleCardItems, int[] counters) {
        ReviewSequenceBuilder.Dataset cardDataset = sequenceBuilder.buildDataset(singleCardItems);
        counters[0] += cardDataset.reviewCount();
        counters[1] += cardDataset.cardCount();
    }

    private String buildUniqueParameterVersion(TargetLanguage targetLanguage, Instant createdAt) {
        String baseVersion = "fsrs-6-user-"
                + targetLanguage.name().toLowerCase(Locale.ROOT)
                + "-"
                + VERSION_TIMESTAMP_FORMATTER.format(createdAt);
        if (!parameterSetRepository.existsByParameterVersion(baseVersion)) {
            return baseVersion;
        }
        int suffix = 2;
        while (parameterSetRepository.existsByParameterVersion(baseVersion + "-" + suffix)) {
            suffix++;
        }
        return baseVersion + "-" + suffix;
    }

    /**
     * Bản tóm tắt mức độ đủ dữ liệu lịch sử ôn tập của một ngôn ngữ cho quá trình tối ưu FSRS-6.
     *
     * @param targetLanguage ngôn ngữ mục tiêu
     * @param eligibleReviews số lượt ôn huấn luyện hợp lệ hiện có
     * @param eligibleCards số thẻ hợp lệ hiện có
     * @param minRequiredReviews ngưỡng lượt ôn tối thiểu yêu cầu
     * @param minRequiredCards ngưỡng số thẻ tối thiểu yêu cầu
     */
    public record EligibilitySummary(
            TargetLanguage targetLanguage,
            int eligibleReviews,
            int eligibleCards,
            int minRequiredReviews,
            int minRequiredCards
    ) {
        /**
         * Cho biết tập dữ liệu hiện tại đã đáp ứng cả hai ngưỡng tối thiểu để chạy tối ưu hay chưa.
         *
         * @return true nếu đủ cả số lượt ôn và số thẻ tối thiểu
         */
        public boolean isEligible() {
            return eligibleReviews >= minRequiredReviews && eligibleCards >= minRequiredCards;
        }
    }

    /**
     * Kết quả tổng hợp sau một lần chạy tối ưu hóa qua {@link FsrsOptimizationService}.
     *
     * @param optimizationResult kết quả chi tiết từ động cơ tối ưu hóa miền
     * @param savedParameterSet bản ghi đã lưu ở trạng thái chưa kích hoạt nếu đạt ngưỡng chấp nhận
     */
    public record OptimizationRunOutcome(
            OptimizationResult optimizationResult,
            Optional<FsrsParameterSet> savedParameterSet
    ) {
        /**
         * Kiểm tra các thành phần bắt buộc không được null.
         */
        public OptimizationRunOutcome {
            Objects.requireNonNull(optimizationResult, "optimizationResult must not be null");
            Objects.requireNonNull(savedParameterSet, "savedParameterSet must not be null");
        }
    }
}
