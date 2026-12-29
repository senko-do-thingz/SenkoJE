package com.senkoje.application.service;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.application.service.FsrsOptimizationService.EligibilitySummary;
import com.senkoje.application.service.FsrsOptimizationService.OptimizationRunOutcome;
import com.senkoje.domain.fsrs.FsrsMath;
import com.senkoje.domain.fsrs.FsrsMemoryState;
import com.senkoje.domain.fsrs.FsrsParameters;
import com.senkoje.domain.fsrs.optimizer.FsrsOptimizer;
import com.senkoje.domain.fsrs.optimizer.OptimizationResult;
import com.senkoje.domain.model.Card;
import com.senkoje.domain.model.CardState;
import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.DefinitionLanguage;
import com.senkoje.domain.model.FsrsParameterSet;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.ReviewLog;
import com.senkoje.domain.model.ReviewRating;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.service.CardValidator;
import com.senkoje.domain.service.DeckSettingsValidator;
import com.senkoje.domain.service.DeckValidator;
import com.senkoje.persistence.migration.DatabaseMigrator;
import com.senkoje.persistence.repository.SqliteCardRepository;
import com.senkoje.persistence.repository.SqliteDeckRepository;
import com.senkoje.persistence.repository.SqliteFsrsParameterSetRepository;
import com.senkoje.persistence.repository.SqliteReviewLogRepository;
import com.senkoje.persistence.sqlite.SqliteConnectionManager;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Kiểm thử tích hợp cho {@link FsrsOptimizationService} trên SQLite thực tế:
 * xác minh tính toán dữ liệu hợp lệ theo ngôn ngữ, từ chối khi thiếu dữ liệu hoặc không đạt ngưỡng cải thiện 1%,
 * lưu bản ghi chưa kích hoạt khi đạt chuẩn, kích hoạt/hoàn nguyên trong giao dịch, hủy hợp tác và cô lập JA/EN.
 */
class FsrsOptimizationServiceTest {

    private static final double[] SYNTHETIC_TRUE_WEIGHTS = {
            0.08, 0.45, 0.90, 3.20,
            7.40, 1.15, 2.20, 0.08,
            1.15, 0.35, 0.55, 0.85,
            0.12, 0.38, 1.10, 0.45,
            1.50, 0.40, 0.15, 0.10,
            0.42
    };

    @TempDir
    Path tempDir;

    private Instant baseTime;
    private Clock fixedClock;
    private DeckService deckService;
    private CardService cardService;
    private SqliteReviewLogRepository reviewLogRepository;
    private SqliteFsrsParameterSetRepository parameterSetRepository;
    private FsrsSchedulerProvider schedulerProvider;

    @BeforeEach
    void setUp() throws SQLException {
        baseTime = Instant.parse("2026-06-01T08:00:00Z");
        fixedClock = Clock.fixed(baseTime, ZoneOffset.UTC);

        SqliteConnectionManager manager = new SqliteConnectionManager(tempDir.resolve("optimization-service.db"));
        new DatabaseMigrator(manager).migrate();

        SqliteDeckRepository deckRepository = new SqliteDeckRepository(manager);
        SqliteCardRepository cardRepository = new SqliteCardRepository(manager);
        reviewLogRepository = new SqliteReviewLogRepository(manager);
        parameterSetRepository = new SqliteFsrsParameterSetRepository(manager);
        schedulerProvider = new FsrsSchedulerProvider(parameterSetRepository, fixedClock);

        deckService = new DeckService(
                deckRepository,
                new DeckValidator(),
                new DeckSettingsValidator(),
                fixedClock
        );
        cardService = new CardService(cardRepository, new CardValidator(), fixedClock);
    }

    @Test
    void shouldCountEligibilityPerLanguageDropIncompleteHistoryAndReturnInsufficientData() {
        Deck jaDeck = deckService.createDeck(
                "JA Core", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, null);
        Deck enDeck = deckService.createDeck(
                "EN Core", TargetLanguage.EN, DefinitionLanguage.VI, ProficiencyLevel.CEFR_B1, null);

        // Thẻ JA hợp lệ có 3 lượt ôn (sinh 2 mẫu huấn luyện)
        Card jaValid = createCard(jaDeck.id(), "水", "nước");
        appendLog(jaValid.id(), baseTime, ReviewRating.GOOD, CardState.NEW, CardState.LEARNING);
        appendLog(jaValid.id(), baseTime.plus(Duration.ofDays(1)), ReviewRating.GOOD, CardState.LEARNING, CardState.REVIEW);
        appendLog(jaValid.id(), baseTime.plus(Duration.ofDays(4)), ReviewRating.AGAIN, CardState.REVIEW, CardState.RELEARNING);

        // Thẻ JA bị cắt cụt lịch sử (lượt đầu không phải NEW) -> phải bị loại
        Card jaIncomplete = createCard(jaDeck.id(), "火", "lửa");
        appendLog(jaIncomplete.id(), baseTime, ReviewRating.GOOD, CardState.REVIEW, CardState.REVIEW);
        appendLog(jaIncomplete.id(), baseTime.plus(Duration.ofDays(3)), ReviewRating.GOOD, CardState.REVIEW, CardState.REVIEW);

        // Thẻ JA chỉ có 1 lượt ôn -> phải bị loại
        Card jaSingle = createCard(jaDeck.id(), "木", "cây");
        appendLog(jaSingle.id(), baseTime, ReviewRating.GOOD, CardState.NEW, CardState.LEARNING);

        // Thẻ EN hợp lệ có 2 lượt ôn (1 mẫu) -> không được tính vào JA
        Card enValid = createCard(enDeck.id(), "water", "nước");
        appendLog(enValid.id(), baseTime, ReviewRating.GOOD, CardState.NEW, CardState.LEARNING);
        appendLog(enValid.id(), baseTime.plus(Duration.ofDays(2)), ReviewRating.GOOD, CardState.LEARNING, CardState.REVIEW);

        FsrsOptimizationService service = new FsrsOptimizationService(
                parameterSetRepository,
                schedulerProvider,
                fixedClock
        );

        EligibilitySummary jaEligibility = service.getEligibility(TargetLanguage.JA);
        assertEquals(2, jaEligibility.eligibleReviews());
        assertEquals(1, jaEligibility.eligibleCards());
        assertEquals(FsrsOptimizer.MIN_TRAINING_REVIEWS, jaEligibility.minRequiredReviews());
        assertEquals(FsrsOptimizer.MIN_CARDS, jaEligibility.minRequiredCards());
        assertFalse(jaEligibility.isEligible());

        EligibilitySummary enEligibility = service.getEligibility(TargetLanguage.EN);
        assertEquals(1, enEligibility.eligibleReviews());
        assertEquals(1, enEligibility.eligibleCards());
        assertFalse(enEligibility.isEligible());

        OptimizationRunOutcome outcome = service.optimize(TargetLanguage.JA, () -> false, ignored -> {
        });
        assertTrue(outcome.optimizationResult().isInsufficientData());
        assertTrue(outcome.savedParameterSet().isEmpty());
        assertTrue(service.listHistory(TargetLanguage.JA).isEmpty());
    }

    @Test
    void shouldOptimizePersistInactiveActivateRollbackResetAndPreserveHistoryOrder() {
        Deck jaDeck = deckService.createDeck(
                "JA Synthetic", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N4, null);
        Deck enDeck = deckService.createDeck(
                "EN Untouched", TargetLanguage.EN, DefinitionLanguage.VI, ProficiencyLevel.CEFR_B1, null);

        // Tạo bộ trọng số khác mặc định rõ rệt để dữ liệu tổng hợp cải thiện mạnh log loss kiểm định
        FsrsParameters generatingParams = FsrsParameters.of("fsrs-6-synthetic", SYNTHETIC_TRUE_WEIGHTS);

        // Gieo 120 thẻ JA x 9 lượt ôn (960 mẫu huấn luyện) và cấu hình ngưỡng kiểm thử gọn để chạy nhanh, tất định
        seedSyntheticHistory(jaDeck.id(), generatingParams, 120, 9, 101L);
        // Gieo thêm 5 thẻ EN để đảm bảo EN không bao giờ bị ảnh hưởng khi tối ưu và kích hoạt JA
        seedSyntheticHistory(enDeck.id(), FsrsParameters.defaults(), 5, 4, 999L);

        FsrsOptimizer.Config fastConfig = new FsrsOptimizer.Config(
                5,
                256,
                0.04,
                1e-4,
                42L,
                0.20,
                500,
                50,
                0.01
        );
        FsrsOptimizationService service = new FsrsOptimizationService(
                parameterSetRepository,
                schedulerProvider,
                new FsrsOptimizer(fastConfig),
                fixedClock
        );

        EligibilitySummary jaEligibility = service.getEligibility(TargetLanguage.JA);
        assertTrue(jaEligibility.isEligible());
        assertEquals(120, jaEligibility.eligibleCards());
        assertEquals(960, jaEligibility.eligibleReviews());

        List<Double> progressUpdates = new ArrayList<>();
        OptimizationRunOutcome firstRun = service.optimize(
                TargetLanguage.JA,
                () -> false,
                progressUpdates::add
        );
        assertEquals(OptimizationResult.Status.OPTIMIZED, firstRun.optimizationResult().status());
        assertTrue(firstRun.optimizationResult().accepted(),
                "Synthetic non-default history must achieve >= 1% validation log loss improvement");
        assertTrue(firstRun.optimizationResult().logLossAfter() < firstRun.optimizationResult().logLossBefore());
        assertFalse(progressUpdates.isEmpty());
        assertEquals(1.0, progressUpdates.getLast(), 1e-6);

        // Bản ghi vừa tối ưu phải được lưu ở trạng thái CHƯA kích hoạt và giữ chính xác 21 trọng số
        FsrsParameterSet savedFirst = firstRun.savedParameterSet().orElseThrow();
        assertFalse(savedFirst.active());
        assertEquals("fsrs-6-user-ja-20260601080000", savedFirst.parameterVersion());
        assertArrayEquals(
                firstRun.optimizationResult().parameters().weightsCopy(),
                savedFirst.weights(),
                1e-12
        );
        assertEquals(
                FsrsParameters.DEFAULT_PARAMETER_VERSION,
                schedulerProvider.getActiveParameterVersion(TargetLanguage.JA)
        );

        // Kích hoạt bộ tham số thứ nhất -> có hiệu lực ngay cho JA, EN vẫn mặc định
        FsrsParameterSet activatedFirst = service.activate(savedFirst.id());
        assertTrue(activatedFirst.active());
        assertEquals(savedFirst.parameterVersion(), schedulerProvider.getActiveParameterVersion(TargetLanguage.JA));
        assertEquals(FsrsParameters.DEFAULT_PARAMETER_VERSION, schedulerProvider.getActiveParameterVersion(TargetLanguage.EN));

        // Chạy tối ưu lần 2 trong cùng giây (Clock.fixed) -> tự sinh hậu tố -2 không vi phạm UNIQUE
        OptimizationRunOutcome secondRun = service.optimize(TargetLanguage.JA, () -> false, ignored -> {
        });
        FsrsParameterSet savedSecond = secondRun.savedParameterSet().orElseThrow();
        assertEquals("fsrs-6-user-ja-20260601080000-2", savedSecond.parameterVersion());
        assertFalse(savedSecond.active());

        // Kích hoạt lần 2 -> tự động tắt is_active của lần 1 trong cùng giao dịch
        service.activate(savedSecond.id());
        assertEquals(savedSecond.parameterVersion(), schedulerProvider.getActiveParameterVersion(TargetLanguage.JA));
        assertFalse(parameterSetRepository.findById(savedFirst.id()).orElseThrow().active());
        assertTrue(parameterSetRepository.findById(savedSecond.id()).orElseThrow().active());

        // Hoàn nguyên bằng cách kích hoạt lại lần 1 từ lịch sử
        service.activate(savedFirst.id());
        assertEquals(savedFirst.parameterVersion(), schedulerProvider.getActiveParameterVersion(TargetLanguage.JA));
        assertTrue(parameterSetRepository.findById(savedFirst.id()).orElseThrow().active());
        assertFalse(parameterSetRepository.findById(savedSecond.id()).orElseThrow().active());

        // Đặt lại về mặc định -> không còn bản ghi kích hoạt nhưng lịch sử vẫn giữ nguyên thứ tự mới nhất trước
        service.resetToDefaults(TargetLanguage.JA);
        assertEquals(FsrsParameters.DEFAULT_PARAMETER_VERSION, schedulerProvider.getActiveParameterVersion(TargetLanguage.JA));
        assertTrue(service.getActiveParameterSet(TargetLanguage.JA).isEmpty());
        List<FsrsParameterSet> history = service.listHistory(TargetLanguage.JA);
        assertEquals(2, history.size());
        assertEquals(savedSecond.id(), history.get(0).id());
        assertEquals(savedFirst.id(), history.get(1).id());
    }

    @Test
    void shouldNotPersistWhenOptimizationIsRejectedOrCancelled() {
        Deck jaDeck = deckService.createDeck(
                "JA Rejected Test", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, null);
        seedSyntheticHistory(jaDeck.id(), FsrsParameters.defaults(), 30, 6, 777L);

        // Ngưỡng cải thiện 95% chắc chắn không thể đạt -> accepted == false và không được lưu vào bảng
        FsrsOptimizer.Config impossibleThresholdConfig = new FsrsOptimizer.Config(
                3,
                128,
                0.04,
                1e-4,
                42L,
                0.20,
                100,
                20,
                0.95
        );
        FsrsOptimizationService service = new FsrsOptimizationService(
                parameterSetRepository,
                schedulerProvider,
                new FsrsOptimizer(impossibleThresholdConfig),
                fixedClock
        );

        OptimizationRunOutcome rejected = service.optimize(TargetLanguage.JA, () -> false, ignored -> {
        });
        assertEquals(OptimizationResult.Status.OPTIMIZED, rejected.optimizationResult().status());
        assertFalse(rejected.optimizationResult().accepted());
        assertTrue(Double.isFinite(rejected.optimizationResult().logLossBefore()));
        assertTrue(Double.isFinite(rejected.optimizationResult().logLossAfter()));
        assertTrue(rejected.savedParameterSet().isEmpty());
        assertTrue(service.listHistory(TargetLanguage.JA).isEmpty());

        // Kiểm tra hủy hợp tác ngay từ đầu hoặc giữa tiến trình -> CANCELLED và không lưu dòng nào
        AtomicBoolean cancelled = new AtomicBoolean(true);
        OptimizationRunOutcome cancelledRun = service.optimize(TargetLanguage.JA, cancelled::get, ignored -> {
        });
        assertTrue(cancelledRun.optimizationResult().isCancelled());
        assertTrue(cancelledRun.savedParameterSet().isEmpty());
        assertTrue(service.listHistory(TargetLanguage.JA).isEmpty());
    }

    private Card createCard(long deckId, String term, String meaning) {
        return cardService.createCard(
                deckId,
                CardType.VOCABULARY,
                term,
                null,
                meaning,
                "noun",
                ProficiencyLevel.JLPT_N5,
                null,
                null,
                List.of(),
                List.of()
        );
    }

    private void appendLog(
            long cardId,
            Instant reviewedAt,
            ReviewRating rating,
            CardState previousState,
            CardState nextState
    ) {
        reviewLogRepository.append(new ReviewLog(
                null,
                cardId,
                null,
                rating,
                reviewedAt,
                1500,
                previousState,
                nextState,
                1.0,
                2.0,
                5.0,
                5.0,
                1.0,
                2.0,
                FsrsParameters.ALGORITHM_VERSION,
                FsrsParameters.DEFAULT_PARAMETER_VERSION
        ));
    }

    private void seedSyntheticHistory(
            long deckId,
            FsrsParameters generatingParams,
            int cardCount,
            int reviewsPerCard,
            long seed
    ) {
        FsrsMath math = new FsrsMath(generatingParams);
        Random random = new Random(seed);
        for (int c = 0; c < cardCount; c++) {
            Card card = createCard(deckId, "term-" + c, "meaning-" + c);
            Instant timestamp = baseTime.minus(Duration.ofDays(120)).plus(Duration.ofMinutes(c));
            ReviewRating firstRating = ReviewRating.values()[1 + random.nextInt(3)];
            FsrsMemoryState memory = math.initialMemoryState(firstRating);
            appendLog(card.id(), timestamp, firstRating, CardState.NEW, CardState.REVIEW);

            for (int r = 1; r < reviewsPerCard; r++) {
                double deltaDays = 1.0 + random.nextInt(14);
                timestamp = timestamp.plus(Duration.ofHours(Math.round(deltaDays * 24.0)));
                double retrievability = math.retrievability(deltaDays, memory.stability());
                boolean recalled = random.nextDouble() < retrievability;
                ReviewRating rating = recalled
                        ? (random.nextDouble() < 0.75 ? ReviewRating.GOOD : ReviewRating.HARD)
                        : ReviewRating.AGAIN;
                memory = math.nextMemoryState(memory, deltaDays, rating);
                appendLog(card.id(), timestamp, rating, CardState.REVIEW, CardState.REVIEW);
            }
        }
    }
}
