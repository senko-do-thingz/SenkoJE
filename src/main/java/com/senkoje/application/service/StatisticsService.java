package com.senkoje.application.service;

import com.senkoje.domain.fsrs.FsrsMath;
import com.senkoje.domain.fsrs.FsrsParameters;
import com.senkoje.domain.fsrs.FsrsScheduler;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.repository.StatisticsRepository;
import com.senkoje.domain.statistics.CardMemorySnapshot;
import com.senkoje.domain.statistics.DailyDueCount;
import com.senkoje.domain.statistics.DailyReviewActivity;
import com.senkoje.domain.statistics.DueForecast;
import com.senkoje.domain.statistics.Histogram;
import com.senkoje.domain.statistics.MaturityBreakdown;
import com.senkoje.domain.statistics.RetentionSummary;
import com.senkoje.domain.statistics.ReviewActivity;
import com.senkoje.domain.statistics.StatisticsPeriod;
import com.senkoje.domain.statistics.StatisticsSnapshot;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;

/**
 * Dịch vụ ứng dụng tổng hợp toàn bộ chỉ số thống kê FSRS-6 (dự báo đến hạn, tỷ lệ ghi nhớ thực tế,
 * phân bố độ ổn định/độ khó/xác suất nhớ lại, phân bổ trưởng thành và hoạt động ôn tập theo ngày)
 * theo ngôn ngữ đang học, bộ thẻ tùy chọn và khoảng thời gian lọc.
 *
 * <p>Chỉ đọc dữ liệu từ các bảng FSRS-6 (cards, review_states, review_logs) nên không trộn lẫn
 * các phiên luyện tập phi FSRS như CONJUGATION hoặc LISTENING.
 */
public class StatisticsService {

    private final StatisticsRepository statisticsRepository;
    private final FsrsSchedulerProvider schedulerProvider;
    private final Clock clock;

    /**
     * Khởi tạo dịch vụ thống kê với bộ tham số FSRS-6 mặc định.
     *
     * @param statisticsRepository kho lưu trữ truy vấn thống kê
     * @param clock nguồn thời gian và múi giờ chuẩn của ứng dụng
     */
    public StatisticsService(StatisticsRepository statisticsRepository, Clock clock) {
        this(statisticsRepository, new FsrsMath(FsrsParameters.defaults()), clock);
    }

    /**
     * Khởi tạo dịch vụ thống kê với bộ công thức FSRS-6 tường minh cố định (tương thích ngược).
     *
     * @param statisticsRepository kho lưu trữ truy vấn thống kê
     * @param fsrsMath bộ công thức FSRS-6 dùng để tính xác suất nhớ lại hiện tại
     * @param clock nguồn thời gian và múi giờ chuẩn của ứng dụng
     */
    public StatisticsService(StatisticsRepository statisticsRepository, FsrsMath fsrsMath, Clock clock) {
        this(
                statisticsRepository,
                FsrsSchedulerProvider.fixed(new FsrsScheduler(
                        Objects.requireNonNull(fsrsMath, "fsrsMath must not be null").parameters(),
                        Objects.requireNonNull(clock, "clock must not be null")
                )),
                clock
        );
    }

    /**
     * Khởi tạo dịch vụ thống kê với nhà cung cấp bộ lập lịch FSRS-6 theo từng ngôn ngữ học.
     *
     * @param statisticsRepository kho lưu trữ truy vấn thống kê
     * @param schedulerProvider nhà cung cấp bộ lập lịch FSRS-6 theo ngôn ngữ mục tiêu
     * @param clock nguồn thời gian và múi giờ chuẩn của ứng dụng
     */
    public StatisticsService(
            StatisticsRepository statisticsRepository,
            FsrsSchedulerProvider schedulerProvider,
            Clock clock
    ) {
        this.statisticsRepository = Objects.requireNonNull(
                statisticsRepository,
                "statisticsRepository must not be null"
        );
        this.schedulerProvider = Objects.requireNonNull(
                schedulerProvider,
                "schedulerProvider must not be null"
        );
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * Tổng hợp ảnh chụp thống kê FSRS-6 tại thời điểm hiện tại của đồng hồ ứng dụng.
     *
     * @param languageFilter ngôn ngữ mục tiêu cần lọc (có thể null để tính tất cả)
     * @param deckId mã bộ thẻ cần lọc (có thể null để tính tất cả bộ thẻ)
     * @param period khoảng thời gian thống kê
     * @return ảnh chụp thống kê đầy đủ
     */
    public StatisticsSnapshot getSnapshot(
            TargetLanguage languageFilter,
            Long deckId,
            StatisticsPeriod period
    ) {
        return getSnapshot(languageFilter, deckId, period, clock.instant());
    }

    /**
     * Tổng hợp ảnh chụp thống kê FSRS-6 tại mốc thời gian tường minh với dự báo đến hạn 30 ngày mặc định.
     *
     * @param languageFilter ngôn ngữ mục tiêu cần lọc (có thể null để tính tất cả)
     * @param deckId mã bộ thẻ cần lọc (có thể null để tính tất cả bộ thẻ)
     * @param period khoảng thời gian thống kê
     * @param asOf mốc thời gian tính toán tường minh
     * @return ảnh chụp thống kê đầy đủ
     */
    public StatisticsSnapshot getSnapshot(
            TargetLanguage languageFilter,
            Long deckId,
            StatisticsPeriod period,
            Instant asOf
    ) {
        return getSnapshot(languageFilter, deckId, period, asOf, DueForecast.DEFAULT_HORIZON_DAYS);
    }

    /**
     * Tổng hợp ảnh chụp thống kê FSRS-6 tại mốc thời gian tường minh với số ngày dự báo tùy chỉnh.
     * Dùng lại đúng quy ước ranh giới ngày địa phương từ AnalyticsService.
     *
     * @param languageFilter ngôn ngữ mục tiêu cần lọc (có thể null để tính tất cả)
     * @param deckId mã bộ thẻ cần lọc (có thể null để tính tất cả bộ thẻ)
     * @param period khoảng thời gian thống kê
     * @param asOf mốc thời gian tính toán tường minh
     * @param forecastHorizonDays số ngày dự báo thẻ đến hạn (phải lớn hơn hoặc bằng 1)
     * @return ảnh chụp thống kê đầy đủ
     */
    public StatisticsSnapshot getSnapshot(
            TargetLanguage languageFilter,
            Long deckId,
            StatisticsPeriod period,
            Instant asOf,
            int forecastHorizonDays
    ) {
        Objects.requireNonNull(period, "period must not be null");
        Objects.requireNonNull(asOf, "asOf must not be null");
        if (forecastHorizonDays < 1) {
            throw new IllegalArgumentException("forecastHorizonDays must be at least 1");
        }

        ZoneId zone = clock.getZone();
        // Dùng chung bộ hàm quy ước ranh giới ngày địa phương với AnalyticsService
        LocalDate today = AnalyticsService.localDateOf(asOf, zone);
        Instant periodStartInclusive = period.resolveStartDate(today)
                .map(startDate -> AnalyticsService.startOfLocalDay(startDate, zone))
                .orElse(null);
        Instant todayEndExclusive = AnalyticsService.endOfLocalDayExclusive(today, zone);
        Instant forecastEndExclusive = AnalyticsService.startOfLocalDay(
                today.plusDays(forecastHorizonDays),
                zone
        );

        List<DailyDueCount> rawDueCounts = statisticsRepository.findDailyDueCounts(
                languageFilter,
                deckId,
                today,
                forecastEndExclusive,
                zone
        );
        DueForecast dueForecast = DueForecast.calculate(today, forecastHorizonDays, rawDueCounts);

        RetentionSummary retentionSummary = statisticsRepository.findRetentionSummary(
                languageFilter,
                deckId,
                periodStartInclusive,
                todayEndExclusive
        );

        List<DailyReviewActivity> rawActivity = statisticsRepository.findDailyReviewActivity(
                languageFilter,
                deckId,
                periodStartInclusive,
                todayEndExclusive,
                zone
        );
        ReviewActivity reviewActivity = ReviewActivity.calculate(period, today, rawActivity);

        MaturityBreakdown maturityBreakdown = statisticsRepository.findMaturityBreakdown(
                languageFilter,
                deckId
        );

        List<CardMemorySnapshot> activeMemorySnapshots = statisticsRepository.findActiveCardMemorySnapshots(
                languageFilter,
                deckId
        );
        Histogram stabilityHistogram = Histogram.forStabilityFromSnapshots(activeMemorySnapshots);
        Histogram difficultyHistogram = Histogram.forDifficultyFromSnapshots(activeMemorySnapshots);
        // Dùng công thức FSRS-6 đang kích hoạt của ngôn ngữ lọc (rơi về mặc định nếu languageFilter == null)
        FsrsMath activeMath = schedulerProvider.getScheduler(languageFilter).math();
        Histogram retrievabilityHistogram = Histogram.forRetrievability(activeMemorySnapshots, asOf, activeMath);

        return new StatisticsSnapshot(
                languageFilter,
                deckId,
                period,
                asOf,
                dueForecast,
                retentionSummary,
                stabilityHistogram,
                difficultyHistogram,
                retrievabilityHistogram,
                maturityBreakdown,
                reviewActivity
        );
    }

    /**
     * Đếm số lượng thẻ đang bị gắn cờ khó nhớ (leech) theo ngôn ngữ đang học và bộ thẻ tùy chọn.
     *
     * @param languageFilter ngôn ngữ mục tiêu cần lọc (có thể null để tính mọi ngôn ngữ)
     * @param deckId mã bộ thẻ cần lọc (có thể null để tính tất cả bộ thẻ)
     * @return số lượng thẻ khó nhớ
     */
    public int countLeeches(TargetLanguage languageFilter, Long deckId) {
        return statisticsRepository.countLeeches(languageFilter, deckId);
    }

    /**
     * Lấy mã phiên bản bộ tham số FSRS-6 đang có hiệu lực cho ngôn ngữ lọc (rơi về mặc định nếu null).
     *
     * @param languageFilter ngôn ngữ mục tiêu đang lọc (có thể null)
     * @return chuỗi parameter_version đang áp dụng
     */
    public String getActiveParameterVersion(TargetLanguage languageFilter) {
        if (languageFilter == null) {
            return FsrsParameters.DEFAULT_PARAMETER_VERSION;
        }
        return schedulerProvider.getActiveParameterVersion(languageFilter);
    }
}
