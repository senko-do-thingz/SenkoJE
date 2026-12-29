package com.senkoje.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.app.ApplicationContainer;
import com.senkoje.domain.fsrs.FsrsMath;
import com.senkoje.domain.fsrs.FsrsParameters;
import com.senkoje.domain.model.Card;
import com.senkoje.domain.model.CardState;
import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.DefinitionLanguage;
import com.senkoje.domain.model.PracticeSession;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.ReviewLog;
import com.senkoje.domain.model.ReviewRating;
import com.senkoje.domain.model.ReviewState;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.statistics.DailyDueCount;
import com.senkoje.domain.statistics.DailyReviewActivity;
import com.senkoje.domain.statistics.DueForecast;
import com.senkoje.domain.statistics.MaturityBreakdown;
import com.senkoje.domain.statistics.StatisticsPeriod;
import com.senkoje.domain.statistics.StatisticsSnapshot;
import com.senkoje.infrastructure.config.AppDataPathResolver;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Kiểm thử tích hợp cho StatisticsService và SqliteStatisticsRepository trên SQLite thực tế,
 * xác minh lọc ngôn ngữ JA/EN, lọc bộ thẻ, trạng thái hỗn hợp, thẻ tạm ngưng, thẻ quá hạn,
 * ranh giới chu kỳ theo ngày địa phương và tách biệt với phiên luyện tập phi FSRS.
 */
class StatisticsServiceTest {

    private static final ZoneId VIETNAM_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    @Test
    void shouldReturnCleanEmptySnapshotWhenDatabaseHasNoData(@TempDir Path tempDir) throws SQLException {
        Instant asOf = LocalDate.of(2026, 11, 22).atTime(10, 0).atZone(VIETNAM_ZONE).toInstant();
        Clock fixedClock = Clock.fixed(asOf, VIETNAM_ZONE);

        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                tempDir.resolve("empty-statistics.db"), new AppDataPathResolver(), fixedClock)) {
            StatisticsSnapshot thirtyDays = container.getStatisticsService().getSnapshot(
                    TargetLanguage.JA, null, StatisticsPeriod.LAST_30_DAYS, asOf
            );

            assertTrue(thirtyDays.isEmpty());
            assertFalse(thirtyDays.hasCards());
            assertFalse(thirtyDays.hasReviews());
            assertEquals(DueForecast.DEFAULT_HORIZON_DAYS, thirtyDays.dueForecast().horizonDays());
            assertTrue(thirtyDays.dueForecast().isEmpty());
            assertTrue(thirtyDays.retentionSummary().isEmpty());
            assertTrue(thirtyDays.retentionSummary().overallRate().isEmpty());
            assertEquals(7, thirtyDays.stabilityHistogram().bucketCount());
            assertTrue(thirtyDays.stabilityHistogram().isEmpty());
            assertEquals(9, thirtyDays.difficultyHistogram().bucketCount());
            assertTrue(thirtyDays.difficultyHistogram().isEmpty());
            assertEquals(10, thirtyDays.retrievabilityHistogram().bucketCount());
            assertTrue(thirtyDays.retrievabilityHistogram().isEmpty());
            assertEquals(MaturityBreakdown.empty(), thirtyDays.maturityBreakdown());
            assertEquals(30, thirtyDays.reviewActivity().days().size());
            assertEquals(0, thirtyDays.reviewActivity().totalReviews());
            assertTrue(thirtyDays.reviewActivity().averageSecondsPerReview().isEmpty());

            StatisticsSnapshot allTime = container.getStatisticsService().getSnapshot(
                    TargetLanguage.JA, null, StatisticsPeriod.ALL_TIME, asOf
            );
            assertTrue(allTime.reviewActivity().days().isEmpty());
            assertEquals(0, allTime.reviewActivity().totalReviews());
            assertEquals(0, container.getStatisticsService().countLeeches(TargetLanguage.JA, null));
            assertEquals(0, container.getStatisticsService().countLeeches(TargetLanguage.EN, null));
            assertEquals(0, container.getStatisticsService().countLeeches(null, null));
        }
    }

    @Test
    void shouldAggregateStatisticsWithLanguageIsolationDeckFilterStatesOverdueAndPeriodBoundaries(
            @TempDir Path tempDir
    ) throws SQLException {
        LocalDate today = LocalDate.of(2026, 11, 22);
        Instant asOf = today.atTime(10, 0).atZone(VIETNAM_ZONE).toInstant();
        Clock fixedClock = Clock.fixed(asOf, VIETNAM_ZONE);

        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                tempDir.resolve("seeded-statistics.db"), new AppDataPathResolver(), fixedClock)) {
            // Tạo 2 bộ thẻ tiếng Nhật và 1 bộ thẻ tiếng Anh để kiểm tra cô lập ngôn ngữ và lọc theo bộ thẻ
            Deck jaDeck1 = container.getDeckService().createDeck(
                    "JA Core 1", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, "Deck 1");
            Deck jaDeck2 = container.getDeckService().createDeck(
                    "JA Core 2", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N4, "Deck 2");
            Deck enDeck = container.getDeckService().createDeck(
                    "EN Core", TargetLanguage.EN, DefinitionLanguage.VI, ProficiencyLevel.CEFR_B1, "EN Deck");

            // Bộ JA 1 gồm đủ 6 nhóm trưởng thành: NEW, LEARNING, RELEARNING, young REVIEW, mature REVIEW, suspended
            Card jaNew = createCard(container, jaDeck1.id(), "水", "みず", "nước");
            Card jaLearning = createCard(container, jaDeck1.id(), "火", "ひ", "lửa");
            Card jaRelearning = createCard(container, jaDeck1.id(), "木", "き", "cây");
            Card jaYoungOverdue = createCard(container, jaDeck1.id(), "金", "きん", "vàng");
            Card jaMatureFuture = createCard(container, jaDeck1.id(), "土", "つち", "đất");
            Card jaSuspended = createCard(container, jaDeck1.id(), "日", "ひ", "mặt trời");

            // Bộ JA 2: 1 thẻ mature REVIEW đến hạn sau 35 ngày (ngoài cửa sổ dự báo 30 ngày)
            Card jaDeck2MatureFar = createCard(container, jaDeck2.id(), "月", "つき", "mặt trăng");

            // Bộ EN: 1 thẻ young REVIEW đến hạn hôm nay để kiểm tra cô lập JA/EN
            Card enYoungToday = createCard(container, enDeck.id(), "focus", null, "tập trung");

            // Tạm ngưng thẻ jaSuspended ngay cả khi đang có trạng thái REVIEW quá hạn
            container.getCardService().suspendCard(jaSuspended.id());

            // Gieo trạng thái FSRS-6 tường minh trong review_states
            // jaNew giữ nguyên NEW
            saveState(container, jaLearning.id(), CardState.LEARNING, 0.8, 6.2, 0,
                    today.atTime(15, 0).atZone(VIETNAM_ZONE).toInstant(),
                    asOf.minusSeconds(1800), 0.1);
            saveState(container, jaRelearning.id(), CardState.RELEARNING, 2.5, 8.4, 0,
                    today.minusDays(1).atTime(9, 0).atZone(VIETNAM_ZONE).toInstant(),
                    today.minusDays(1).atTime(8, 0).atZone(VIETNAM_ZONE).toInstant(), 0.01);
            saveState(container, jaYoungOverdue.id(), CardState.REVIEW, 10.0, 4.5, null,
                    today.minusDays(3).atTime(8, 0).atZone(VIETNAM_ZONE).toInstant(),
                    today.minusDays(13).atTime(8, 0).atZone(VIETNAM_ZONE).toInstant(), 10.0);
            saveState(container, jaMatureFuture.id(), CardState.REVIEW, 45.0, 2.5, null,
                    today.plusDays(5).atTime(8, 0).atZone(VIETNAM_ZONE).toInstant(),
                    today.minusDays(5).atTime(8, 0).atZone(VIETNAM_ZONE).toInstant(), 45.0);
            saveState(container, jaSuspended.id(), CardState.REVIEW, 120.0, 9.5, null,
                    today.minusDays(2).atTime(8, 0).atZone(VIETNAM_ZONE).toInstant(),
                    today.minusDays(10).atTime(8, 0).atZone(VIETNAM_ZONE).toInstant(), 120.0);
            saveState(container, jaDeck2MatureFar.id(), CardState.REVIEW, 400.0, 1.5, null,
                    today.plusDays(35).atTime(8, 0).atZone(VIETNAM_ZONE).toInstant(),
                    today.minusDays(2).atTime(8, 0).atZone(VIETNAM_ZONE).toInstant(), 400.0);
            saveState(container, enYoungToday.id(), CardState.REVIEW, 8.0, 5.0, null,
                    today.atTime(12, 0).atZone(VIETNAM_ZONE).toInstant(),
                    today.minusDays(2).atTime(12, 0).atZone(VIETNAM_ZONE).toInstant(), 8.0);

            // Gieo nhật ký review_logs kiểm tra ranh giới LAST_7_DAYS (2026-11-16..2026-11-22) theo giờ Việt Nam UTC+7
            Instant justBefore7DayStart = LocalDate.of(2026, 11, 15).atTime(23, 59, 59)
                    .atZone(VIETNAM_ZONE).toInstant();
            Instant exact7DayStartSubSecond = LocalDate.of(2026, 11, 16).atTime(0, 0, 0)
                    .atZone(VIETNAM_ZONE).toInstant().plusMillis(250);
            Instant midPeriodDay = LocalDate.of(2026, 11, 20).atTime(14, 0).atZone(VIETNAM_ZONE).toInstant();
            Instant todayMorning = today.atTime(9, 30).atZone(VIETNAM_ZONE).toInstant();
            Instant afterTodayBoundary = today.plusDays(1).atTime(0, 0, 1).atZone(VIETNAM_ZONE).toInstant();

            // 1. Nhật ký JA Deck 1 nằm NGAY TRƯỚC ranh giới 7 ngày (2026-11-15 23:59:59 +07:00) -> chỉ tính trong 30 ngày / ALL_TIME
            appendLog(container, jaMatureFuture.id(), ReviewRating.AGAIN, justBefore7DayStart, 6000,
                    CardState.REVIEW, CardState.RELEARNING, 30.0, 2.0);
            // 2. Nhật ký JA Deck 1 đúng đầu ngày 2026-11-16 (+250ms) -> tính trong LAST_7_DAYS (young REVIEW pass)
            appendLog(container, jaYoungOverdue.id(), ReviewRating.GOOD, exact7DayStartSubSecond, 4000,
                    CardState.REVIEW, CardState.REVIEW, 10.0, 18.0);
            // 3. Nhật ký JA Deck 1 hôm 2026-11-20 -> young REVIEW fail (AGAIN), không có response_time_ms (NULL)
            appendLog(container, jaYoungOverdue.id(), ReviewRating.AGAIN, midPeriodDay, null,
                    CardState.REVIEW, CardState.RELEARNING, 15.0, 1.5);
            // 4. Nhật ký JA Deck 1 hôm nay -> mature REVIEW pass (HARD = rating 2)
            appendLog(container, jaMatureFuture.id(), ReviewRating.HARD, todayMorning, 8000,
                    CardState.REVIEW, CardState.REVIEW, 25.0, 35.0);
            // 5. Nhật ký JA Deck 1 hôm nay với previous_state = LEARNING -> tính vào ReviewActivity nhưng KHÔNG tính vào true retention
            appendLog(container, jaLearning.id(), ReviewRating.GOOD, todayMorning.plusSeconds(30), 2000,
                    CardState.LEARNING, CardState.REVIEW, 0.8, 2.0);
            // 6. Nhật ký JA Deck 2 hôm nay -> mature REVIEW pass (EASY = rating 4)
            appendLog(container, jaDeck2MatureFar.id(), ReviewRating.EASY, todayMorning.plusSeconds(60), 3000,
                    CardState.REVIEW, CardState.REVIEW, 100.0, 400.0);
            // 7. Nhật ký tương lai sau cuối ngày hôm nay -> không được tính vào snapshot tại asOf
            appendLog(container, jaMatureFuture.id(), ReviewRating.GOOD, afterTodayBoundary, 5000,
                    CardState.REVIEW, CardState.REVIEW, 45.0, 90.0);
            // 8. Nhật ký bộ thẻ tiếng Anh hôm nay -> không được rò rỉ sang thống kê JA
            appendLog(container, enYoungToday.id(), ReviewRating.GOOD, todayMorning, 5000,
                    CardState.REVIEW, CardState.REVIEW, 8.0, 14.0);

            // 9. Gieo phiên luyện tập CONJUGATION và LISTENING (Phase 17) để xác minh không trộn vào thống kê FSRS
            container.getPracticeSessionService().savePracticeSession(new PracticeSession(
                    null, jaDeck1.id(), TargetLanguage.JA, PracticeSession.MODE_CONJUGATION,
                    PracticeSession.SCOPE_ALL_ACTIVE, PracticeSession.DIRECTION_DICTIONARY_TO_FORM,
                    15, 12, 80.0, 45_000L, todayMorning.minusSeconds(45), todayMorning));
            container.getPracticeSessionService().savePracticeSession(new PracticeSession(
                    null, jaDeck1.id(), TargetLanguage.JA, PracticeSession.MODE_LISTENING,
                    PracticeSession.SCOPE_ALL_ACTIVE, PracticeSession.DIRECTION_AUDIO_TO_SENTENCE,
                    8, 7, 87.5, 60_000L, todayMorning.minusSeconds(60), todayMorning));

            // --- Kiểm tra toàn bộ ngôn ngữ JA trong 7 ngày gần nhất ---
            StatisticsSnapshot ja7Days = container.getStatisticsService().getSnapshot(
                    TargetLanguage.JA, null, StatisticsPeriod.LAST_7_DAYS, asOf
            );

            // Phân bổ trưởng thành JA (7 thẻ tổng: 1 new, 1 learning, 1 relearning, 1 young, 2 mature, 1 suspended)
            assertEquals(new MaturityBreakdown(1, 1, 1, 1, 2, 1), ja7Days.maturityBreakdown());
            assertEquals(7, ja7Days.maturityBreakdown().totalCards());

            // Dự báo đến hạn 30 ngày cho JA:
            // Ngày 0: jaYoungOverdue (REVIEW, quá hạn) + jaLearning (LEARNING, hôm nay) + jaRelearning (RELEARNING, quá hạn) -> (1, 2)
            // Ngày +5: jaMatureFuture (REVIEW) -> (1, 0)
            // jaSuspended (tạm ngưng), jaNew (NEW), jaDeck2MatureFar (+35 ngày), enYoungToday (EN) đều bị loại trừ
            assertEquals(30, ja7Days.dueForecast().horizonDays());
            assertEquals(new DailyDueCount(today, 1, 2), ja7Days.dueForecast().days().get(0));
            assertEquals(new DailyDueCount(today.plusDays(5), 1, 0), ja7Days.dueForecast().days().get(5));
            assertEquals(4, ja7Days.dueForecast().totalDueCount());

            // True retention JA trong 7 ngày:
            // Young REVIEW: 2 mẫu (GOOD + AGAIN) -> 1/2 = 0.5
            // Mature REVIEW: 2 mẫu (HARD ở deck1 + EASY ở deck2) -> 2/2 = 1.0
            // Overall: 3/4 = 0.75 (lượt LEARNING bị loại trừ, lượt ngày 15/11 và ngày 23/11 bị loại trừ)
            assertEquals(4, ja7Days.retentionSummary().totalSampleSize());
            assertEquals(0.5, ja7Days.retentionSummary().youngRate().orElseThrow(), 1e-9);
            assertEquals(1.0, ja7Days.retentionSummary().matureRate().orElseThrow(), 1e-9);
            assertEquals(0.75, ja7Days.retentionSummary().overallRate().orElseThrow(), 1e-9);

            // ReviewActivity JA trong 7 ngày: 5 lượt (2026-11-16: 1, 2026-11-20: 1 null time, 2026-11-22: 3)
            // Tổng thời gian: 4000 + 8000 + 2000 + 3000 = 17000 ms trên 4 lượt có ghi nhận thời gian -> 4.25 giây/lượt
            assertEquals(7, ja7Days.reviewActivity().days().size());
            assertEquals(5, ja7Days.reviewActivity().totalReviews());
            assertEquals(17_000L, ja7Days.reviewActivity().totalReviewTimeMs());
            assertEquals(4, ja7Days.reviewActivity().timedReviewCount());
            assertEquals(4.25, ja7Days.reviewActivity().averageSecondsPerReview().orElseThrow(), 1e-9);
            assertEquals(new DailyReviewActivity(LocalDate.of(2026, 11, 16), 1, 4000L, 1),
                    ja7Days.reviewActivity().days().get(0));
            assertEquals(new DailyReviewActivity(LocalDate.of(2026, 11, 20), 1, 0L, 0),
                    ja7Days.reviewActivity().days().get(4));
            assertEquals(new DailyReviewActivity(today, 3, 13_000L, 3),
                    ja7Days.reviewActivity().days().get(6));

            // Biểu đồ phân bố JA (5 thẻ đang hoạt động đã qua NEW: stability 0.8, 2.5, 10.0, 45.0, 400.0; loại NEW và suspended)
            assertEquals(5, ja7Days.stabilityHistogram().totalCount());
            assertEquals(List.of(1, 1, 0, 1, 1, 0, 1),
                    ja7Days.stabilityHistogram().buckets().stream().map(b -> b.count()).toList());
            // Độ khó: 1.5 ([1,2)), 2.5 ([2,3)), 4.5 ([4,5)), 6.2 ([6,7)), 8.4 ([8,9))
            assertEquals(5, ja7Days.difficultyHistogram().totalCount());
            assertEquals(List.of(1, 1, 0, 1, 0, 1, 0, 1, 0),
                    ja7Days.difficultyHistogram().buckets().stream().map(b -> b.count()).toList());
            // Xác suất nhớ lại tính bằng FsrsMath phải khớp đủ 5 thẻ đang hoạt động
            assertEquals(5, ja7Days.retrievabilityHistogram().totalCount());
            FsrsMath fsrsMath = new FsrsMath(FsrsParameters.defaults());
            double youngOverdueR = fsrsMath.retrievability(
                    fsrsMath.elapsedDays(today.minusDays(13).atTime(8, 0).atZone(VIETNAM_ZONE).toInstant(), asOf),
                    10.0
            );
            assertTrue(youngOverdueR < 0.9);

            // --- Kiểm tra ranh giới chu kỳ LAST_30_DAYS bao gồm thêm lượt quên ngày 2026-11-15 ---
            StatisticsSnapshot ja30Days = container.getStatisticsService().getSnapshot(
                    TargetLanguage.JA, null, StatisticsPeriod.LAST_30_DAYS, asOf
            );
            assertEquals(30, ja30Days.reviewActivity().days().size());
            assertEquals(6, ja30Days.reviewActivity().totalReviews());
            // Mature retention đổi từ 2/2 thành 2/3 do cộng thêm lượt AGAIN ngày 15/11
            assertEquals(2.0 / 3.0, ja30Days.retentionSummary().matureRate().orElseThrow(), 1e-9);
            assertEquals(5, ja30Days.retentionSummary().totalSampleSize());

            // --- Kiểm tra ALL_TIME trải dài liên tục từ ngày 2026-11-15 đến 2026-11-22 (8 ngày) ---
            StatisticsSnapshot jaAllTime = container.getStatisticsService().getSnapshot(
                    TargetLanguage.JA, null, StatisticsPeriod.ALL_TIME, asOf
            );
            assertEquals(8, jaAllTime.reviewActivity().days().size());
            assertEquals(LocalDate.of(2026, 11, 15), jaAllTime.reviewActivity().days().getFirst().day());
            assertEquals(today, jaAllTime.reviewActivity().days().getLast().day());
            assertEquals(6, jaAllTime.reviewActivity().totalReviews());

            // --- Kiểm tra lọc theo từng bộ thẻ (jaDeck1) ---
            StatisticsSnapshot jaDeck1Only = container.getStatisticsService().getSnapshot(
                    TargetLanguage.JA, jaDeck1.id(), StatisticsPeriod.LAST_7_DAYS, asOf
            );
            assertEquals(new MaturityBreakdown(1, 1, 1, 1, 1, 1), jaDeck1Only.maturityBreakdown());
            assertEquals(4, jaDeck1Only.reviewActivity().totalReviews());
            assertEquals(3, jaDeck1Only.retentionSummary().totalSampleSize());
            assertEquals(4, jaDeck1Only.stabilityHistogram().totalCount());

            // --- Kiểm tra cô lập ngôn ngữ EN ---
            StatisticsSnapshot enSnapshot = container.getStatisticsService().getSnapshot(
                    TargetLanguage.EN, null, StatisticsPeriod.LAST_7_DAYS, asOf
            );
            assertEquals(new MaturityBreakdown(0, 0, 0, 1, 0, 0), enSnapshot.maturityBreakdown());
            assertEquals(1, enSnapshot.dueForecast().totalDueCount());
            assertEquals(new DailyDueCount(today, 1, 0), enSnapshot.dueForecast().days().get(0));
            assertEquals(1, enSnapshot.reviewActivity().totalReviews());
            assertEquals(1.0, enSnapshot.retentionSummary().youngRate().orElseThrow(), 1e-9);
            assertTrue(enSnapshot.retentionSummary().matureRate().isEmpty());

            // --- Kiểm tra lọc chéo không khớp ngôn ngữ (JA + enDeck) phải trả về rỗng ---
            StatisticsSnapshot mismatched = container.getStatisticsService().getSnapshot(
                    TargetLanguage.JA, enDeck.id(), StatisticsPeriod.ALL_TIME, asOf
            );
            assertTrue(mismatched.isEmpty());

            // --- Kiểm tra tổng hợp toàn bộ ngôn ngữ khi languageFilter = null ---
            StatisticsSnapshot allLanguages = container.getStatisticsService().getSnapshot(
                    null, null, StatisticsPeriod.LAST_7_DAYS, asOf
            );
            assertEquals(8, allLanguages.maturityBreakdown().totalCards());
            assertEquals(6, allLanguages.reviewActivity().totalReviews());
            assertEquals(5, allLanguages.dueForecast().totalDueCount());

            // --- Kiểm tra đếm thẻ khó nhớ (leech) với cô lập ngôn ngữ JA/EN và lọc theo bộ thẻ ---
            assertEquals(0, container.getStatisticsService().countLeeches(TargetLanguage.JA, null));
            flagAsLeech(container, jaRelearning, asOf.minusSeconds(3600));
            flagAsLeech(container, jaSuspended, asOf.minusSeconds(1800));
            flagAsLeech(container, jaDeck2MatureFar, asOf.minusSeconds(900));
            flagAsLeech(container, enYoungToday, asOf.minusSeconds(600));

            assertEquals(3, container.getStatisticsService().countLeeches(TargetLanguage.JA, null));
            assertEquals(2, container.getStatisticsService().countLeeches(TargetLanguage.JA, jaDeck1.id()));
            assertEquals(1, container.getStatisticsService().countLeeches(TargetLanguage.JA, jaDeck2.id()));
            assertEquals(1, container.getStatisticsService().countLeeches(TargetLanguage.EN, null));
            assertEquals(1, container.getStatisticsService().countLeeches(TargetLanguage.EN, enDeck.id()));
            assertEquals(0, container.getStatisticsService().countLeeches(TargetLanguage.JA, enDeck.id()));
            assertEquals(4, container.getStatisticsService().countLeeches(null, null));
        }
    }

    @Test
    void shouldHandleDstTransitionTimezoneAccuratelyInActivityAndForecast(@TempDir Path tempDir) throws SQLException {
        // Kiểm tra nhánh dự phòng gom nhóm khi khoảng thời gian cắt qua mốc chuyển đổi DST (America/New_York tháng 3/2026)
        ZoneId newYork = ZoneId.of("America/New_York");
        LocalDate today = LocalDate.of(2026, 3, 10);
        Instant asOf = today.atTime(12, 0).atZone(newYork).toInstant();
        Clock fixedClock = Clock.fixed(asOf, newYork);

        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                tempDir.resolve("dst-statistics.db"), new AppDataPathResolver(), fixedClock)) {
            Deck enDeck = container.getDeckService().createDeck(
                    "EN DST", TargetLanguage.EN, DefinitionLanguage.EN, ProficiencyLevel.CEFR_B2, "DST test");
            Card card = createCard(container, enDeck.id(), "resilient", null, "able to recover quickly");

            // Ngày 2026-03-08 chuyển từ EST (UTC-5) sang EDT (UTC-4)
            Instant beforeDst = LocalDate.of(2026, 3, 7).atTime(23, 30).atZone(newYork).toInstant();
            Instant afterDst = LocalDate.of(2026, 3, 9).atTime(0, 30).atZone(newYork).toInstant();
            saveState(container, card.id(), CardState.REVIEW, 5.0, 5.0, null,
                    LocalDate.of(2026, 3, 12).atTime(0, 30).atZone(newYork).toInstant(),
                    afterDst, 3.0);

            appendLog(container, card.id(), ReviewRating.GOOD, beforeDst, 2000,
                    CardState.REVIEW, CardState.REVIEW, 3.0, 5.0);
            appendLog(container, card.id(), ReviewRating.GOOD, afterDst, 4000,
                    CardState.REVIEW, CardState.REVIEW, 5.0, 8.0);

            StatisticsSnapshot snapshot = container.getStatisticsService().getSnapshot(
                    TargetLanguage.EN, enDeck.id(), StatisticsPeriod.LAST_7_DAYS, asOf
            );

            assertEquals(2, snapshot.reviewActivity().totalReviews());
            assertEquals(3.0, snapshot.reviewActivity().averageSecondsPerReview().orElseThrow(), 1e-9);
            assertEquals(1, snapshot.reviewActivity().days().stream()
                    .filter(d -> d.day().equals(LocalDate.of(2026, 3, 7)))
                    .findFirst().orElseThrow().reviewCount());
            assertEquals(1, snapshot.reviewActivity().days().stream()
                    .filter(d -> d.day().equals(LocalDate.of(2026, 3, 9)))
                    .findFirst().orElseThrow().reviewCount());
            assertEquals(1, snapshot.dueForecast().days().get(2).reviewCount());
        }
    }

    private static void flagAsLeech(ApplicationContainer container, Card card, Instant flaggedAt) {
        Card reloaded = container.getCardRepository().findById(card.id()).orElseThrow();
        container.getCardRepository().update(reloaded.withLeechFlaggedAt(Optional.of(flaggedAt)));
    }

    private static Card createCard(
            ApplicationContainer container,
            long deckId,
            String term,
            String reading,
            String meaning
    ) {
        return container.getCardService().createCard(
                deckId,
                CardType.VOCABULARY,
                term,
                reading,
                meaning,
                "noun",
                ProficiencyLevel.JLPT_N5,
                null,
                null,
                List.of(),
                List.of()
        );
    }

    private static void saveState(
            ApplicationContainer container,
            long cardId,
            CardState state,
            double stability,
            double difficulty,
            Integer step,
            Instant dueAt,
            Instant lastReviewedAt,
            double scheduledDays
    ) {
        container.getReviewStateRepository().save(new ReviewState(
                cardId,
                state,
                stability,
                difficulty,
                step,
                dueAt,
                lastReviewedAt,
                scheduledDays,
                1.0,
                3,
                0,
                lastReviewedAt
        ));
    }

    private static void appendLog(
            ApplicationContainer container,
            long cardId,
            ReviewRating rating,
            Instant reviewedAt,
            Integer responseTimeMs,
            CardState previousState,
            CardState nextState,
            double previousStability,
            double nextStability
    ) {
        container.getReviewLogRepository().append(new ReviewLog(
                null,
                cardId,
                null,
                rating,
                reviewedAt,
                responseTimeMs,
                previousState,
                nextState,
                previousStability,
                nextStability,
                5.0,
                5.0,
                1.0,
                nextStability,
                FsrsParameters.ALGORITHM_VERSION,
                FsrsParameters.DEFAULT_PARAMETER_VERSION
        ));
    }
}
