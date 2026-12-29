package com.senkoje.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.application.dto.DailyQuotaStatus;
import com.senkoje.application.dto.StudySessionSnapshot;
import com.senkoje.application.dto.SubmittedReviewOutcome;
import com.senkoje.domain.fsrs.FsrsParameters;
import com.senkoje.domain.fsrs.FsrsScheduler;
import com.senkoje.domain.fsrs.SchedulingResult;
import com.senkoje.domain.model.Card;
import com.senkoje.domain.model.CardState;
import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.DeckSettings;
import com.senkoje.domain.model.DefinitionLanguage;
import com.senkoje.domain.model.FsrsParameterSet;
import com.senkoje.domain.model.FsrsParameterSet.Source;
import com.senkoje.domain.model.LeechAction;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.ReviewLog;
import com.senkoje.domain.model.ReviewRating;
import com.senkoje.domain.model.ReviewState;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.repository.PersistenceException;
import com.senkoje.domain.service.CardValidator;
import com.senkoje.domain.service.DeckSettingsValidator;
import com.senkoje.domain.service.DeckValidator;
import com.senkoje.persistence.migration.DatabaseMigrator;
import com.senkoje.persistence.repository.SqliteCardRepository;
import com.senkoje.persistence.repository.SqliteDeckRepository;
import com.senkoje.persistence.repository.SqliteFsrsParameterSetRepository;
import com.senkoje.persistence.repository.SqliteReviewLogRepository;
import com.senkoje.persistence.repository.SqliteReviewStateRepository;
import com.senkoje.persistence.repository.SqliteReviewTransactionRepository;
import com.senkoje.persistence.repository.SqliteStudySessionRepository;
import com.senkoje.persistence.sqlite.SqliteConnectionManager;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Kiểm thử tích hợp cho ReviewService xác minh lưu giao dịch nguyên tử,
 * lịch sử nhật ký bất biến sau khi khởi động lại và giới hạn học hằng ngày.
 */
class ReviewServiceTest {

    @TempDir
    Path tempDir;

    private Path dbPath;
    private Instant baseTime;
    private Clock fixedClock;
    private DeckService deckService;
    private CardService cardService;
    private ReviewService reviewService;
    private SqliteReviewStateRepository reviewStateRepository;
    private SqliteReviewLogRepository reviewLogRepository;
    private SqliteStudySessionRepository studySessionRepository;

    @BeforeEach
    void setUp() throws SQLException {
        dbPath = tempDir.resolve("review-service.db");
        baseTime = Instant.parse("2026-05-01T08:00:00Z");
        fixedClock = Clock.fixed(baseTime, ZoneOffset.UTC);

        SqliteConnectionManager manager = new SqliteConnectionManager(dbPath);
        new DatabaseMigrator(manager).migrate();
        wireServices(manager);
    }

    private void wireServices(SqliteConnectionManager manager) {
        SqliteDeckRepository deckRepository = new SqliteDeckRepository(manager);
        SqliteCardRepository cardRepository = new SqliteCardRepository(manager);
        reviewStateRepository = new SqliteReviewStateRepository(manager);
        reviewLogRepository = new SqliteReviewLogRepository(manager);
        studySessionRepository = new SqliteStudySessionRepository(manager);
        SqliteReviewTransactionRepository transactionRepository = new SqliteReviewTransactionRepository(manager);

        deckService = new DeckService(
                deckRepository,
                new DeckValidator(),
                new DeckSettingsValidator(),
                fixedClock
        );
        cardService = new CardService(cardRepository, new CardValidator(), fixedClock);
        reviewService = new ReviewService(
                cardRepository,
                deckRepository,
                reviewStateRepository,
                reviewLogRepository,
                transactionRepository,
                new FsrsScheduler(),
                fixedClock
        );
    }

    @Test
    void shouldPersistReviewStateAndImmutableLogsAcrossDatabaseRestart() {
        Deck deck = deckService.createDeck(
                "JLPT N4 Vocabulary",
                TargetLanguage.JA,
                DefinitionLanguage.VI,
                ProficiencyLevel.JLPT_N4,
                "Core N4 vocabulary"
        );
        deckService.updateDeckSettings(new DeckSettings(
                deck.id(), 0.90, 36500, 20, 200, "1m,10m", "10m", false
        ));
        Card card = cardService.createCard(
                deck.id(), CardType.VOCABULARY, "食べる", "たべる", "ăn",
                "verb", ProficiencyLevel.JLPT_N4, null, null, List.of(), List.of()
        );

        // Xem trước không làm thay đổi trạng thái trong SQLite
        Map<ReviewRating, SchedulingResult> preview = reviewService.previewReview(card.id(), baseTime);
        assertEquals(4, preview.size());
        assertEquals(CardState.NEW, reviewStateRepository.findByCardId(card.id()).orElseThrow().state());
        assertTrue(reviewLogRepository.findByCardId(card.id()).isEmpty());

        // Lượt 1: NEW + GOOD -> LEARNING bước 1
        SchedulingResult first = reviewService.submitReview(card.id(), ReviewRating.GOOD, null, 1800, baseTime);
        assertNotNull(first.reviewLog().id());
        assertEquals(CardState.LEARNING, first.nextState().state());
        assertEquals(1, first.nextState().step());

        // Lượt 2: LEARNING bước 1 + GOOD -> tốt nghiệp sang REVIEW
        Instant secondTime = baseTime.plus(Duration.ofMinutes(10));
        SchedulingResult second = reviewService.submitReview(card.id(), ReviewRating.GOOD, null, 1200, secondTime);
        assertEquals(CardState.REVIEW, second.nextState().state());

        // Giả lập khởi động lại ứng dụng bằng cách khởi tạo lại toàn bộ connection manager và service
        SqliteConnectionManager restartedManager = new SqliteConnectionManager(dbPath);
        wireServices(restartedManager);

        ReviewState reloadedState = reviewStateRepository.findByCardId(card.id()).orElseThrow();
        assertEquals(CardState.REVIEW, reloadedState.state());
        assertEquals(2, reloadedState.repetitions());
        assertEquals(second.nextState().dueAt(), reloadedState.dueAt());

        List<ReviewLog> history = reviewService.getCardReviewHistory(card.id());
        assertEquals(2, history.size());
        assertEquals(CardState.NEW, history.get(0).previousState());
        assertEquals(CardState.LEARNING, history.get(0).nextState());
        assertEquals(1800, history.get(0).responseTimeMs());
        assertEquals(CardState.LEARNING, history.get(1).previousState());
        assertEquals(CardState.REVIEW, history.get(1).nextState());
        assertEquals("FSRS-6", history.get(1).algorithmVersion());
        assertEquals("fsrs-6-default-v1", history.get(1).parameterVersion());
    }

    @Test
    void shouldRollbackReviewStateWhenReviewLogAppendFailsInTransaction() {
        Deck deck = deckService.createDeck(
                "Atomicity Check",
                TargetLanguage.EN,
                DefinitionLanguage.VI,
                ProficiencyLevel.CEFR_B1,
                null
        );
        Card card = cardService.createCard(
                deck.id(), CardType.VOCABULARY, "resilient", "/rɪˈzɪljənt/", "kiên cường",
                "adjective", ProficiencyLevel.CEFR_B1, null, null, List.of(), List.of()
        );

        // Truyền sessionId không tồn tại để vi phạm khóa ngoại khi chèn review_logs
        assertThrows(
                PersistenceException.class,
                () -> reviewService.submitReview(card.id(), ReviewRating.GOOD, 999999L, 900, baseTime)
        );

        // Xác nhận trạng thái review_states vẫn giữ nguyên NEW do toàn bộ giao dịch đã hoàn tác
        ReviewState unchanged = reviewStateRepository.findByCardId(card.id()).orElseThrow();
        assertEquals(CardState.NEW, unchanged.state());
        assertEquals(0, unchanged.repetitions());
        assertTrue(reviewLogRepository.findByCardId(card.id()).isEmpty());
    }

    @Test
    void shouldEnforceDailyNewCardAndReviewLimitsAndBuildBoundedQueue() {
        Deck deck = deckService.createDeck(
                "Daily Limit Deck",
                TargetLanguage.JA,
                DefinitionLanguage.VI,
                ProficiencyLevel.JLPT_N5,
                null
        );
        deckService.updateDeckSettings(new DeckSettings(
                deck.id(), 0.90, 36500, 1, 1, "1m,10m", "10m", false
        ));

        Card newCard1 = cardService.createCard(
                deck.id(), CardType.VOCABULARY, "水", "みず", "nước",
                "noun", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of()
        );
        Card newCard2 = cardService.createCard(
                deck.id(), CardType.VOCABULARY, "火", "ひ", "lửa",
                "noun", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of()
        );
        Card reviewCard1 = cardService.createCard(
                deck.id(), CardType.VOCABULARY, "山", "やま", "núi",
                "noun", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of()
        );
        Card reviewCard2 = cardService.createCard(
                deck.id(), CardType.VOCABULARY, "川", "かわ", "sông",
                "noun", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of()
        );

        // Thiết lập sẵn hai thẻ ở trạng thái REVIEW đã đến hạn ôn tập
        Instant past = baseTime.minus(Duration.ofDays(5));
        reviewStateRepository.save(new ReviewState(
                reviewCard1.id(), CardState.REVIEW, 5.0, 4.5, null,
                baseTime.minus(Duration.ofHours(1)), past, 5.0, 2.0, 2, 0, past
        ));
        reviewStateRepository.save(new ReviewState(
                reviewCard2.id(), CardState.REVIEW, 5.0, 4.5, null,
                baseTime.minus(Duration.ofMinutes(30)), past, 5.0, 2.0, 2, 0, past
        ));

        // Hàng đợi ngày bị giới hạn đúng 1 thẻ REVIEW và 1 thẻ NEW
        List<ReviewState> queue = reviewService.getDueStudyQueue(deck.id(), baseTime);
        assertEquals(2, queue.size());
        assertEquals(reviewCard1.id(), queue.get(0).cardId());
        assertEquals(newCard1.id(), queue.get(1).cardId());

        // Học xong 1 thẻ mới -> chạm giới hạn thẻ mới trong ngày
        reviewService.submitReview(newCard1.id(), ReviewRating.GOOD, null, 1000, baseTime);
        assertThrows(
                DailyLimitExceededException.class,
                () -> reviewService.submitReview(newCard2.id(), ReviewRating.GOOD, null, 1000, baseTime)
        );

        // Thẻ newCard1 đang ở trạng thái LEARNING vẫn có thể hoàn tất bước học ngắn hạn trong cùng ngày
        SchedulingResult graduatedNewCard = reviewService.submitReview(
                newCard1.id(), ReviewRating.GOOD, null, 1100, baseTime.plus(Duration.ofMinutes(10))
        );
        assertEquals(CardState.REVIEW, graduatedNewCard.nextState().state());

        // Ôn xong 1 thẻ REVIEW -> chạm giới hạn ôn tập trong ngày
        reviewService.submitReview(reviewCard1.id(), ReviewRating.GOOD, null, 1500, baseTime);
        assertThrows(
                DailyLimitExceededException.class,
                () -> reviewService.submitReview(reviewCard2.id(), ReviewRating.GOOD, null, 1500, baseTime)
        );

        DailyQuotaStatus quotaToday = reviewService.getDailyQuotaStatus(deck.id(), baseTime);
        assertEquals(1, quotaToday.newCardsReviewedToday());
        assertEquals(0, quotaToday.remainingNewCards());
        assertEquals(1, quotaToday.reviewsCompletedToday());
        assertEquals(0, quotaToday.remainingReviews());

        // Sang ngày hôm sau hạn mức được đặt lại tự động
        Instant nextDay = baseTime.plus(Duration.ofDays(1));
        DailyQuotaStatus quotaNextDay = reviewService.getDailyQuotaStatus(deck.id(), nextDay);
        assertEquals(1, quotaNextDay.remainingNewCards());
        assertEquals(1, quotaNextDay.remainingReviews());
    }

    @Test
    void shouldFlagLeechAtThresholdPreserveOnNonTriggeringReviewsAndRepeatEveryHalfThreshold() {
        Deck deck = deckService.createDeck(
                "Leech Tag Deck",
                TargetLanguage.JA,
                DefinitionLanguage.VI,
                ProficiencyLevel.JLPT_N3,
                null
        );
        // Ngưỡng 4 -> kích hoạt lần đầu tại lapses = 4, lặp lại sau mỗi max(1, 4 / 2) = 2 lần quên (6, 8, ...)
        deckService.updateDeckSettings(new DeckSettings(
                deck.id(), 0.90, 36500, 20, 200, "1m,10m", "10m", false, 4, LeechAction.TAG_ONLY
        ));
        Card card = cardService.createCard(
                deck.id(), CardType.VOCABULARY, "微妙", "びみょう", "tinh tế, khó nói",
                "na-adj", ProficiencyLevel.JLPT_N3, null, null, List.of(), List.of()
        );

        // Thiết lập thẻ ở REVIEW với lapses = 3 (chưa chạm ngưỡng 4)
        Instant past = baseTime.minus(Duration.ofDays(3));
        reviewStateRepository.save(new ReviewState(
                card.id(), CardState.REVIEW, 4.0, 6.0, null,
                baseTime.minus(Duration.ofHours(1)), past, 3.0, 2.0, 5, 3, past
        ));

        // Đánh giá AGAIN lần thứ 4 -> kích hoạt leech TAG_ONLY, không tạm ngưng
        Instant firstTriggerTime = baseTime;
        SchedulingResult hit4 = reviewService.submitReview(card.id(), ReviewRating.AGAIN, null, 1200, firstTriggerTime);
        assertEquals(4, hit4.nextState().lapses());
        assertTrue(hit4.leechTriggered());
        assertFalse(hit4.leechSuspended());
        Card afterHit4 = cardService.getCard(card.id()).orElseThrow();
        assertEquals(Optional.of(firstTriggerTime), afterHit4.leechFlaggedAt());
        assertFalse(afterHit4.suspended());

        // Học lại thành công (RELEARNING -> REVIEW): lượt ôn không kích hoạt leech KHÔNG được xóa leechFlaggedAt sẵn có
        Instant recoverTime = firstTriggerTime.plus(Duration.ofMinutes(10));
        SchedulingResult recovered = reviewService.submitReview(card.id(), ReviewRating.GOOD, null, 900, recoverTime);
        assertEquals(CardState.REVIEW, recovered.nextState().state());
        assertFalse(recovered.leechTriggered());
        assertEquals(Optional.of(firstTriggerTime), cardService.getCard(card.id()).orElseThrow().leechFlaggedAt());

        // Đánh giá AGAIN lần thứ 5 -> KHÔNG kích hoạt lại (4 + 2 = 6 mới lặp), vẫn giữ dấu thời gian cũ
        Instant lapse5Time = recoverTime.plus(Duration.ofDays(2));
        SchedulingResult hit5 = reviewService.submitReview(card.id(), ReviewRating.AGAIN, null, 1100, lapse5Time);
        assertEquals(5, hit5.nextState().lapses());
        assertFalse(hit5.leechTriggered());
        assertEquals(Optional.of(firstTriggerTime), cardService.getCard(card.id()).orElseThrow().leechFlaggedAt());

        // Quay lại REVIEW rồi quên lần thứ 6 -> kích hoạt lặp lại và cập nhật dấu thời gian leech mới
        Instant recover5Time = lapse5Time.plus(Duration.ofMinutes(10));
        reviewService.submitReview(card.id(), ReviewRating.GOOD, null, 800, recover5Time);
        Instant lapse6Time = recover5Time.plus(Duration.ofDays(2));
        SchedulingResult hit6 = reviewService.submitReview(card.id(), ReviewRating.AGAIN, null, 1300, lapse6Time);
        assertEquals(6, hit6.nextState().lapses());
        assertTrue(hit6.leechTriggered());
        assertFalse(hit6.leechSuspended());
        assertEquals(Optional.of(lapse6Time), cardService.getCard(card.id()).orElseThrow().leechFlaggedAt());
    }

    @Test
    void shouldNotTriggerLeechWhenThresholdIsZeroDisabled() {
        Deck deck = deckService.createDeck(
                "Leech Disabled Deck",
                TargetLanguage.EN,
                DefinitionLanguage.VI,
                ProficiencyLevel.CEFR_B2,
                null
        );
        deckService.updateDeckSettings(new DeckSettings(
                deck.id(), 0.90, 36500, 20, 200, "1m,10m", "10m", false, 0, LeechAction.SUSPEND
        ));
        Card card = cardService.createCard(
                deck.id(), CardType.VOCABULARY, "ubiquitous", "/juːˈbɪkwɪtəs/", "phổ biến khắp nơi",
                "adjective", ProficiencyLevel.CEFR_C1, null, null, List.of(), List.of()
        );

        Instant past = baseTime.minus(Duration.ofDays(4));
        reviewStateRepository.save(new ReviewState(
                card.id(), CardState.REVIEW, 4.0, 6.0, null,
                baseTime.minus(Duration.ofHours(1)), past, 4.0, 2.0, 15, 10, past
        ));

        SchedulingResult result = reviewService.submitReview(card.id(), ReviewRating.AGAIN, null, 1500, baseTime);
        assertEquals(11, result.nextState().lapses());
        assertFalse(result.leechTriggered());
        assertFalse(result.leechSuspended());
        Card reloaded = cardService.getCard(card.id()).orElseThrow();
        assertFalse(reloaded.isLeech());
        assertFalse(reloaded.suspended());
    }

    @Test
    void shouldSuspendLeechCardInSameTransactionAndNotRequeueInStudySession() {
        Deck deck = deckService.createDeck(
                "Leech Suspend Deck",
                TargetLanguage.JA,
                DefinitionLanguage.VI,
                ProficiencyLevel.JLPT_N2,
                null
        );
        deckService.updateDeckSettings(new DeckSettings(
                deck.id(), 0.90, 36500, 20, 200, "1m,10m", "10m", false, 3, LeechAction.SUSPEND
        ));
        Card card = cardService.createCard(
                deck.id(), CardType.VOCABULARY, "懸念", "けねん", "mối lo ngại",
                "noun", ProficiencyLevel.JLPT_N1, null, null, List.of(), List.of()
        );

        Instant past = baseTime.minus(Duration.ofDays(3));
        reviewStateRepository.save(new ReviewState(
                card.id(), CardState.REVIEW, 5.0, 6.5, null,
                baseTime.minus(Duration.ofHours(1)), past, 3.0, 2.0, 4, 2, past
        ));

        StudySessionService sessionService = new StudySessionService(
                reviewService, cardService, deckService, studySessionRepository, fixedClock);
        StudySessionSnapshot started = sessionService.startSession(deck.id());
        assertEquals(1, started.remainingCards());

        SubmittedReviewOutcome outcome = sessionService.submitCurrentCardReview(
                started.session().id(),
                card.id(),
                started.presentationSeq(),
                ReviewRating.AGAIN
        );

        assertTrue(outcome.schedulingResult().leechTriggered());
        assertTrue(outcome.schedulingResult().leechSuspended());
        // Vì thẻ đã bị tạm ngưng tự động nên không được đưa lại vào hàng đợi học lại trong cùng phiên
        assertTrue(outcome.sessionSnapshot().isCompleted());
        assertEquals(0, outcome.sessionSnapshot().remainingCards());

        Card reloaded = cardService.getCard(card.id()).orElseThrow();
        assertEquals(Optional.of(baseTime), reloaded.leechFlaggedAt());
        assertTrue(reloaded.suspended());
        assertTrue(reviewService.getDueStudyQueue(deck.id(), baseTime).isEmpty());
    }

    @Test
    void shouldRollbackLeechFlagAndSuspensionWhenReviewTransactionFails() {
        Deck deck = deckService.createDeck(
                "Leech Rollback Deck",
                TargetLanguage.EN,
                DefinitionLanguage.VI,
                ProficiencyLevel.CEFR_B2,
                null
        );
        deckService.updateDeckSettings(new DeckSettings(
                deck.id(), 0.90, 36500, 20, 200, "1m,10m", "10m", false, 2, LeechAction.SUSPEND
        ));
        Card card = cardService.createCard(
                deck.id(), CardType.VOCABULARY, "ephemeral", "/ɪˈfemərəl/", "phù du, ngắn ngủi",
                "adjective", ProficiencyLevel.CEFR_C1, null, null, List.of(), List.of()
        );

        Instant past = baseTime.minus(Duration.ofDays(2));
        reviewStateRepository.save(new ReviewState(
                card.id(), CardState.REVIEW, 3.5, 5.5, null,
                baseTime.minus(Duration.ofHours(1)), past, 2.0, 1.0, 3, 1, past
        ));

        // Gây lỗi khóa ngoại review_logs bằng sessionId không tồn tại -> toàn bộ giao dịch phải hoàn tác
        assertThrows(
                PersistenceException.class,
                () -> reviewService.submitReview(card.id(), ReviewRating.AGAIN, 888888L, 1000, baseTime)
        );

        ReviewState unchangedState = reviewStateRepository.findByCardId(card.id()).orElseThrow();
        assertEquals(CardState.REVIEW, unchangedState.state());
        assertEquals(1, unchangedState.lapses());
        assertTrue(reviewLogRepository.findByCardId(card.id()).isEmpty());

        Card unchangedCard = cardService.getCard(card.id()).orElseThrow();
        assertFalse(unchangedCard.isLeech());
        assertTrue(unchangedCard.leechFlaggedAt().isEmpty());
        assertFalse(unchangedCard.suspended());
    }

    @Test
    void shouldResolvePerLanguageSchedulerRecordParameterVersionAndApplyRollbackImmediately() {
        SqliteConnectionManager manager = new SqliteConnectionManager(dbPath);
        SqliteDeckRepository deckRepository = new SqliteDeckRepository(manager);
        SqliteCardRepository cardRepository = new SqliteCardRepository(manager);
        SqliteFsrsParameterSetRepository parameterSetRepository = new SqliteFsrsParameterSetRepository(manager);
        FsrsSchedulerProvider schedulerProvider = new FsrsSchedulerProvider(parameterSetRepository, fixedClock);
        FsrsOptimizationService optimizationService = new FsrsOptimizationService(
                parameterSetRepository,
                schedulerProvider,
                fixedClock
        );
        ReviewService personalizedReviewService = new ReviewService(
                cardRepository,
                deckRepository,
                reviewStateRepository,
                reviewLogRepository,
                new SqliteReviewTransactionRepository(manager),
                schedulerProvider,
                fixedClock
        );

        Deck jaDeck = deckService.createDeck(
                "JA Personalized Deck", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N4, null);
        Deck enDeck = deckService.createDeck(
                "EN Default Deck", TargetLanguage.EN, DefinitionLanguage.VI, ProficiencyLevel.CEFR_B1, null);
        deckService.updateDeckSettings(new DeckSettings(
                jaDeck.id(), 0.90, 36500, 20, 200, "", "10m", false));
        deckService.updateDeckSettings(new DeckSettings(
                enDeck.id(), 0.90, 36500, 20, 200, "", "10m", false));

        Card jaCard = cardService.createCard(
                jaDeck.id(), CardType.VOCABULARY, "勉強", "べんきょう", "học tập",
                "noun", ProficiencyLevel.JLPT_N4, null, null, List.of(), List.of());
        Card enCard = cardService.createCard(
                enDeck.id(), CardType.VOCABULARY, "study", "/ˈstʌdi/", "học tập",
                "verb", ProficiencyLevel.CEFR_B1, null, null, List.of(), List.of());

        // Kích hoạt bộ tham số cá nhân hóa riêng cho JA với trọng số w2 (Good initial stability) khác mặc định rõ rệt
        double[] customJaWeights = FsrsParameters.defaults().weightsCopy();
        customJaWeights[2] = 12.5;
        FsrsParameterSet savedJa = parameterSetRepository.insert(new FsrsParameterSet(
                null,
                TargetLanguage.JA,
                "fsrs-6-user-ja-20260501080000",
                customJaWeights,
                Source.OPTIMIZED,
                1500,
                150,
                0.48,
                0.41,
                0.06,
                0.04,
                false,
                baseTime
        ));
        optimizationService.activate(savedJa.id());

        // previewReview phải phản ánh đúng bộ tham số của ngôn ngữ từng bộ thẻ
        Map<ReviewRating, SchedulingResult> jaPreview = personalizedReviewService.previewReview(jaCard.id(), baseTime);
        Map<ReviewRating, SchedulingResult> enPreview = personalizedReviewService.previewReview(enCard.id(), baseTime);
        assertEquals("fsrs-6-user-ja-20260501080000", jaPreview.get(ReviewRating.GOOD).reviewLog().parameterVersion());
        assertEquals(12.5, jaPreview.get(ReviewRating.GOOD).nextState().stability(), 1e-6);
        assertEquals(FsrsParameters.DEFAULT_PARAMETER_VERSION,
                enPreview.get(ReviewRating.GOOD).reviewLog().parameterVersion());
        assertEquals(FsrsParameters.defaults().weight(2), enPreview.get(ReviewRating.GOOD).nextState().stability(), 1e-6);

        // submitReview phải ghi chính xác review_logs.parameter_version theo ngôn ngữ của bộ thẻ
        SchedulingResult jaSubmitted = personalizedReviewService.submitReview(
                jaCard.id(), ReviewRating.GOOD, null, 1100, baseTime);
        SchedulingResult enSubmitted = personalizedReviewService.submitReview(
                enCard.id(), ReviewRating.GOOD, null, 1200, baseTime);
        assertEquals("fsrs-6-user-ja-20260501080000", jaSubmitted.reviewLog().parameterVersion());
        assertEquals(FsrsParameters.DEFAULT_PARAMETER_VERSION, enSubmitted.reviewLog().parameterVersion());
        assertEquals("fsrs-6-user-ja-20260501080000",
                reviewLogRepository.findByCardId(jaCard.id()).getFirst().parameterVersion());
        assertEquals(FsrsParameters.DEFAULT_PARAMETER_VERSION,
                reviewLogRepository.findByCardId(enCard.id()).getFirst().parameterVersion());

        // Hoàn nguyên JA về mặc định -> có hiệu lực ngay ở lượt ôn kế tiếp mà không cần khởi động lại
        optimizationService.resetToDefaults(TargetLanguage.JA);
        Instant nextReviewTime = baseTime.plus(Duration.ofDays(13));
        Map<ReviewRating, SchedulingResult> jaPreviewAfterReset =
                personalizedReviewService.previewReview(jaCard.id(), nextReviewTime);
        assertEquals(FsrsParameters.DEFAULT_PARAMETER_VERSION,
                jaPreviewAfterReset.get(ReviewRating.GOOD).reviewLog().parameterVersion());

        SchedulingResult jaAfterReset = personalizedReviewService.submitReview(
                jaCard.id(), ReviewRating.GOOD, null, 1000, nextReviewTime);
        assertEquals(FsrsParameters.DEFAULT_PARAMETER_VERSION, jaAfterReset.reviewLog().parameterVersion());

        // Nhật ký cũ giữ nguyên phiên bản cá nhân hóa, nhật ký mới ghi nhận phiên bản mặc định
        List<ReviewLog> jaLogs = reviewLogRepository.findByCardId(jaCard.id());
        assertEquals(2, jaLogs.size());
        assertEquals("fsrs-6-user-ja-20260501080000", jaLogs.get(0).parameterVersion());
        assertEquals(FsrsParameters.DEFAULT_PARAMETER_VERSION, jaLogs.get(1).parameterVersion());
    }
}
