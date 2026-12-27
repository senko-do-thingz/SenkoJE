package com.senkoje.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.app.ApplicationContainer;
import com.senkoje.application.dto.DeckPracticeSummary;
import com.senkoje.application.dto.FsrsHandoffResult;
import com.senkoje.domain.model.Card;
import com.senkoje.domain.model.CardExample;
import com.senkoje.domain.model.CardLearnProgress;
import com.senkoje.domain.model.CardMeaning;
import com.senkoje.domain.model.CardState;
import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.DeckSettings;
import com.senkoje.domain.model.DefinitionLanguage;
import com.senkoje.domain.model.DictionaryEntry;
import com.senkoje.domain.model.DictionaryLanguage;
import com.senkoje.domain.model.PracticeSession;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.ReviewLog;
import com.senkoje.domain.model.ReviewRating;
import com.senkoje.domain.model.ReviewState;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.practice.AnswerMatchOptions;
import com.senkoje.domain.practice.AnswerMatchResult;
import com.senkoje.domain.practice.AnswerMatcher;
import com.senkoje.domain.practice.CardScope;
import com.senkoje.domain.practice.LearnCardOutcome;
import com.senkoje.domain.practice.LearnStepType;
import com.senkoje.domain.practice.MasteryStatus;
import com.senkoje.domain.practice.MatchingPair;
import com.senkoje.domain.practice.PracticeCard;
import com.senkoje.domain.practice.PracticeMode;
import com.senkoje.domain.practice.PromptDirection;
import com.senkoje.domain.practice.ReadingNormalizer;
import com.senkoje.domain.practice.TestConfig;
import com.senkoje.domain.practice.TestGenerator;
import com.senkoje.domain.practice.TestGradeReport;
import com.senkoje.domain.practice.TestGrader;
import com.senkoje.domain.practice.TestQuestion;
import com.senkoje.domain.practice.TestQuestionType;
import com.senkoje.domain.practice.TestSheet;
import com.senkoje.domain.practice.TestSubmission;
import com.senkoje.infrastructure.config.AppDataPathResolver;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Kiểm thử tích hợp cho {@link PracticeSessionService} xác minh nạp thẻ hàng loạt theo {@link CardScope},
 * ràng buộc phạm vi Toàn bộ bộ thẻ (Hợp đồng 5), nguồn đáp án nhiễu từ điển theo ngôn ngữ giải nghĩa,
 * lưu tiến độ Learn/Match và bàn giao an toàn sang FSRS-6 theo đúng Hợp đồng 2.
 */
class PracticeSessionServiceTest {

    private static final ZoneId VIETNAM_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    @Test
    void shouldLoadPracticeCardsInBatchFilterByScopeAndEnforceAllDecksContract5(@TempDir Path tempDir)
            throws SQLException {
        Instant now = LocalDate.of(2026, 11, 22).atTime(10, 0).atZone(VIETNAM_ZONE).toInstant();
        Clock fixedClock = Clock.fixed(now, VIETNAM_ZONE);

        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                tempDir.resolve("practice-batch-scope.db"), new AppDataPathResolver(), fixedClock)) {
            PracticeSessionService service = container.getPracticeSessionService();

            Deck jaDeck1 = container.getDeckService().createDeck(
                    "JLPT N5 Core", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, "Core");
            Deck jaDeck2 = container.getDeckService().createDeck(
                    "JLPT N5 Extra", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, "Extra");
            Deck enDeck = container.getDeckService().createDeck(
                    "English B1", TargetLanguage.EN, DefinitionLanguage.VI, ProficiencyLevel.CEFR_B1, "EN");

            // Thẻ 1: NEW + chưa luyện Learn -> UNSTUDIED, có đánh dấu sao, nghĩa phụ và ví dụ
            Card card1Unstudied = container.getCardService().createCard(
                    jaDeck1.id(), CardType.VOCABULARY, "図書館", "としょかん", "thư viện", "noun",
                    ProficiencyLevel.JLPT_N5, null, null,
                    List.of(new CardMeaning(null, null, DefinitionLanguage.VI, "nhà sách công cộng", 1)),
                    List.of(new CardExample(null, null, "私は図書館へ行きます。", "Tôi đi thư viện.",
                            DefinitionLanguage.VI, 1)));
            container.getCardRepository().setStarred(card1Unstudied.id(), true, now);

            // Thẻ 2: NEW + Learn stage 1 -> STILL_LEARNING
            Card card2StillLearning = container.getCardService().createCard(
                    jaDeck1.id(), CardType.VOCABULARY, "学校", "がっこう", "trường học", "noun",
                    ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of());
            service.recordCardLearnProgress(card2StillLearning.id(), CardLearnProgress.STAGE_FAMILIAR, true, now);

            // Thẻ 3: NEW + Learn stage 2 -> LEARN_COMPLETED (loại khỏi UNMASTERED_ONLY theo Hợp đồng 1)
            Card card3LearnCompleted = container.getCardService().createCard(
                    jaDeck1.id(), CardType.VOCABULARY, "病院", "びょういん", "bệnh viện", "noun",
                    ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of());
            service.recordCardLearnProgress(card3LearnCompleted.id(), CardLearnProgress.STAGE_MASTERED, true, now);

            // Thẻ 4: REVIEW ổn định >= 21 ngày, due trong tương lai -> MASTERED, có đánh dấu sao
            Card card4Mastered = container.getCardService().createCard(
                    jaDeck1.id(), CardType.VOCABULARY, "先生", "せんせい", "giáo viên", "noun",
                    ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of());
            container.getCardRepository().setStarred(card4Mastered.id(), true, now);
            container.getReviewStateRepository().save(new ReviewState(
                    card4Mastered.id(), CardState.REVIEW, 25.0, 4.5, 0,
                    now.plus(10, ChronoUnit.DAYS), now.minus(15, ChronoUnit.DAYS),
                    15.0, 25.0, 4, 0, now));

            // Thẻ 5: REVIEW ổn định < 21 ngày và đã đến hạn -> STILL_LEARNING & FSRS_DUE
            Card card5DueReview = container.getCardService().createCard(
                    jaDeck1.id(), CardType.VOCABULARY, "学生", "がくせい", "học sinh", "noun",
                    ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of());
            container.getReviewStateRepository().save(new ReviewState(
                    card5DueReview.id(), CardState.REVIEW, 5.0, 5.0, 0,
                    now.minus(1, ChronoUnit.HOURS), now.minus(5, ChronoUnit.DAYS),
                    5.0, 5.0, 2, 0, now));

            // Thẻ 6: bị tạm ngưng (kể cả có sao) -> luôn bị loại khỏi mọi phạm vi luyện tập
            Card card6Suspended = container.getCardService().createCard(
                    jaDeck1.id(), CardType.VOCABULARY, "駅", "えき", "nhà ga", "noun",
                    ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of());
            container.getCardRepository().setStarred(card6Suspended.id(), true, now);
            container.getCardService().suspendCard(card6Suspended.id());

            // Thẻ ở bộ JA thứ hai và bộ EN để kiểm tra chế độ Toàn bộ bộ thẻ
            Card jaDeck2Card = container.getCardService().createCard(
                    jaDeck2.id(), CardType.VOCABULARY, "水", "みず", "nước", "noun",
                    ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of());
            Card enDeckCard = container.getCardService().createCard(
                    enDeck.id(), CardType.VOCABULARY, "river", "/ˈrɪv.ər/", "dòng sông", "noun",
                    ProficiencyLevel.CEFR_B1, null, null, List.of(), List.of());

            // 1. Xác minh DeckPracticeSummary với đủ 4 trạng thái MasteryStatus
            DeckPracticeSummary summary = service.loadDeckPracticeSummary(jaDeck1.id(), now);
            assertEquals(5, summary.totalActiveCount());
            assertEquals(2, summary.starredCount());
            assertEquals(4, summary.fsrsDueCount());
            assertEquals(1, summary.unstudiedCount());
            assertEquals(2, summary.stillLearningCount());
            assertEquals(1, summary.learnCompletedCount());
            assertEquals(1, summary.masteredCount());
            assertEquals(3, summary.unmasteredCount());
            assertEquals(MasteryStatus.UNSTUDIED, summary.masteryByCardId().get(card1Unstudied.id()));
            assertEquals(MasteryStatus.STILL_LEARNING, summary.masteryByCardId().get(card2StillLearning.id()));
            assertEquals(MasteryStatus.LEARN_COMPLETED, summary.masteryByCardId().get(card3LearnCompleted.id()));
            assertEquals(MasteryStatus.MASTERED, summary.masteryByCardId().get(card4Mastered.id()));
            assertEquals(MasteryStatus.STILL_LEARNING, summary.masteryByCardId().get(card5DueReview.id()));
            assertFalse(summary.masteryByCardId().containsKey(card6Suspended.id()));

            // 2. Xác minh nạp hàng loạt cho cả 4 phạm vi lọc (ALL_ACTIVE, STARRED_ONLY, UNMASTERED_ONLY, FSRS_DUE)
            List<PracticeCard> allActive = service.loadPracticeCards(
                    jaDeck1.id(), TargetLanguage.JA, CardScope.ALL_ACTIVE, PracticeMode.LEARN, now);
            assertEquals(5, allActive.size());
            PracticeCard loadedCard1 = allActive.stream()
                    .filter(c -> c.cardId() == card1Unstudied.id()).findFirst().orElseThrow();
            assertEquals(List.of("nhà sách công cộng"), loadedCard1.extraMeanings());
            assertEquals(1, loadedCard1.examples().size());
            assertEquals("私は図書館へ行きます。", loadedCard1.examples().getFirst().sentence());

            Set<Long> starredIds = service.loadPracticeCards(
                            jaDeck1.id(), TargetLanguage.JA, CardScope.STARRED_ONLY, PracticeMode.LEARN, now)
                    .stream().map(PracticeCard::cardId).collect(Collectors.toSet());
            assertEquals(Set.of(card1Unstudied.id(), card4Mastered.id()), starredIds);

            Set<Long> unmasteredIds = service.loadPracticeCards(
                            jaDeck1.id(), TargetLanguage.JA, CardScope.UNMASTERED_ONLY, PracticeMode.LEARN, now)
                    .stream().map(PracticeCard::cardId).collect(Collectors.toSet());
            assertEquals(Set.of(card1Unstudied.id(), card2StillLearning.id(), card5DueReview.id()), unmasteredIds);

            Set<Long> fsrsDueIds = service.loadPracticeCards(
                            jaDeck1.id(), TargetLanguage.JA, CardScope.FSRS_DUE, PracticeMode.TEST, now)
                    .stream().map(PracticeCard::cardId).collect(Collectors.toSet());
            assertEquals(Set.of(card1Unstudied.id(), card2StillLearning.id(),
                    card3LearnCompleted.id(), card5DueReview.id()), fsrsDueIds);

            // Lọc khác ngôn ngữ đích trên một bộ thẻ phải trả về rỗng
            assertTrue(service.loadPracticeCards(
                    jaDeck1.id(), TargetLanguage.EN, CardScope.ALL_ACTIVE, PracticeMode.LEARN, now).isEmpty());

            // 3. Xác minh Hợp đồng 5: deckId == null chỉ hợp lệ với FREE_FLASHCARD và cô lập chặt theo ngôn ngữ
            Set<Long> jaAllDecksIds = service.loadPracticeCards(
                            null, TargetLanguage.JA, CardScope.ALL_ACTIVE, PracticeMode.FREE_FLASHCARD, now)
                    .stream().map(PracticeCard::cardId).collect(Collectors.toSet());
            assertEquals(6, jaAllDecksIds.size());
            assertTrue(jaAllDecksIds.contains(jaDeck2Card.id()));
            assertFalse(jaAllDecksIds.contains(enDeckCard.id()));
            assertFalse(jaAllDecksIds.contains(card6Suspended.id()));

            assertThrows(IllegalArgumentException.class, () -> service.loadPracticeCards(
                    null, TargetLanguage.JA, CardScope.ALL_ACTIVE, PracticeMode.LEARN, now));
            assertThrows(IllegalArgumentException.class, () -> service.loadPracticeCards(
                    null, TargetLanguage.JA, CardScope.ALL_ACTIVE, PracticeMode.TEST, now));
            assertThrows(IllegalArgumentException.class, () -> service.loadPracticeCards(
                    null, TargetLanguage.JA, CardScope.ALL_ACTIVE, PracticeMode.MATCH, now));
            assertThrows(IllegalArgumentException.class, () -> service.loadPracticeCards(
                    null, TargetLanguage.JA, CardScope.ALL_ACTIVE, PracticeMode.CONJUGATION, now));
            assertThrows(IllegalArgumentException.class, () -> service.loadPracticeCards(
                    null, TargetLanguage.JA, CardScope.ALL_ACTIVE, PracticeMode.LISTENING, now));
        }
    }

    @Test
    void shouldWireReadingNormalizerAndDictionaryDistractorSupplierMatchingDefinitionLanguage(@TempDir Path tempDir)
            throws SQLException {
        Instant now = LocalDate.of(2026, 11, 22).atTime(10, 0).atZone(VIETNAM_ZONE).toInstant();
        Clock fixedClock = Clock.fixed(now, VIETNAM_ZONE);

        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                tempDir.resolve("practice-helpers.db"), new AppDataPathResolver(), fixedClock)) {
            PracticeSessionService service = container.getPracticeSessionService();

            // 1. Xác minh ReadingNormalizer chuyển Romaji và Katakana sang Hiragana, tích hợp sạch với AnswerMatcher
            ReadingNormalizer normalizer = service.getReadingNormalizer();
            assertNotNull(normalizer);
            assertEquals("としょかん", normalizer.normalizeToKana("toshokan"));
            assertEquals("としょかん", normalizer.normalizeToKana("トショカン"));
            assertEquals("とうきょう", normalizer.normalizeToKana("tōkyō"));

            AnswerMatcher matcher = service.createAnswerMatcher();
            PracticeCard jaCard = new PracticeCard(
                    1L, 1L, CardType.VOCABULARY, TargetLanguage.JA, DefinitionLanguage.VI,
                    "図書館", "としょかん", "thư viện", "noun", ProficiencyLevel.JLPT_N5,
                    false, false, List.of(), List.of());
            AnswerMatchResult romajiMatch = matcher.match(
                    jaCard, PromptDirection.TERM_TO_READING, "toshokan", AnswerMatchOptions.defaults());
            assertTrue(romajiMatch.isAccepted());

            // 2. Xác minh nguồn đáp án nhiễu từ điển chọn đúng ngôn ngữ giải nghĩa và lấy nghĩa ngắn gọn nhất
            container.getDictionaryRepository().upsertBatch(List.of(
                    new DictionaryEntry(
                            "ja_n5_water", DictionaryLanguage.JA, "水", "みず", "水[みず]", "", "THỦY",
                            "noun", "N5",
                            List.of("nước uống tinh khiết hàng ngày", "nước"),
                            List.of("fresh drinking water", "water"),
                            "", "", "", "", "みず", "みず", "mizu", List.of("水")
                    ),
                    new DictionaryEntry(
                            "ja_n4_en_only", DictionaryLanguage.JA, "空", "そら", "空[そら]", "", "KHÔNG",
                            "noun", "N4",
                            List.of(),
                            List.of("sky", "the blue sky above"),
                            "", "", "", "", "そら", "そら", "sora", List.of("空")
                    )
            ));

            Supplier<Optional<String>> viN5Supplier = service.createDictionaryDistractorSupplier(
                    TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5);
            assertEquals(Optional.of("nước"), viN5Supplier.get());

            Supplier<Optional<String>> enN5Supplier = service.createDictionaryDistractorSupplier(
                    TargetLanguage.JA, DefinitionLanguage.EN, ProficiencyLevel.JLPT_N5);
            assertEquals(Optional.of("water"), enN5Supplier.get());

            // Mục từ N4 không có nghĩa tiếng Việt -> supplier VI phải trả về Optional.empty() sạch sẽ (không lấy nghĩa EN)
            Supplier<Optional<String>> viN4Supplier = service.createDictionaryDistractorSupplier(
                    TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N4);
            assertEquals(Optional.empty(), viN4Supplier.get());

            Supplier<Optional<String>> enN4Supplier = service.createDictionaryDistractorSupplier(
                    TargetLanguage.JA, DefinitionLanguage.EN, ProficiencyLevel.JLPT_N4);
            assertEquals(Optional.of("sky"), enN4Supplier.get());
        }
    }

    @Test
    void shouldPersistLearnProgressPracticeSessionsAndMatchBestDurations(@TempDir Path tempDir) throws SQLException {
        Instant now = LocalDate.of(2026, 11, 22).atTime(11, 0).atZone(VIETNAM_ZONE).toInstant();
        Clock fixedClock = Clock.fixed(now, VIETNAM_ZONE);

        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                tempDir.resolve("practice-persistence.db"), new AppDataPathResolver(), fixedClock)) {
            PracticeSessionService service = container.getPracticeSessionService();

            Deck jaDeck = container.getDeckService().createDeck(
                    "JLPT N5 Verbs", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, null);
            Card card = container.getCardService().createCard(
                    jaDeck.id(), CardType.VOCABULARY, "食べる", "たべる", "ăn", "verb",
                    ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of());

            // Ghi nhận tiến độ Learn tức thời qua các lượt đúng và sai
            CardLearnProgress step1 = service.recordCardLearnProgress(card.id(), 1, true, now);
            assertEquals(1, step1.stage());
            assertEquals(1, step1.consecutiveCorrect());
            assertEquals(1, step1.totalAttempts());
            assertEquals(1, step1.totalCorrect());

            CardLearnProgress step2Wrong = service.recordCardLearnProgress(card.id(), 1, false, now.plusSeconds(15));
            assertEquals(0, step2Wrong.consecutiveCorrect());
            assertEquals(2, step2Wrong.totalAttempts());
            assertEquals(1, step2Wrong.totalCorrect());

            CardLearnProgress step3Mastered = service.recordCardLearnProgress(card.id(), 2, true, now.plusSeconds(30));
            assertEquals(2, step3Mastered.stage());
            assertEquals(1, step3Mastered.consecutiveCorrect());
            assertEquals(3, step3Mastered.totalAttempts());
            assertEquals(2, step3Mastered.totalCorrect());
            assertEquals(Map.of(card.id(), 2), service.loadLearnStagesByDeckId(jaDeck.id()));

            // Đặt lại tiến độ Learn của bộ thẻ
            assertEquals(1, service.resetDeckLearnProgress(jaDeck.id()));
            assertTrue(service.loadLearnStagesByDeckId(jaDeck.id()).isEmpty());

            // Lưu phiên Free Flashcard toàn bộ bộ thẻ và các phiên Match để kiểm tra kỷ lục
            PracticeSession freeAllDecks = service.savePracticeSession(new PracticeSession(
                    null, null, TargetLanguage.JA, PracticeSession.MODE_FREE_FLASHCARD,
                    PracticeSession.SCOPE_ALL_ACTIVE, PracticeSession.DIRECTION_TERM_TO_MEANING,
                    5, 4, 80.0, 42_000L, now.minusSeconds(42), now));
            assertNotNull(freeAllDecks.id());
            assertEquals(TargetLanguage.JA, freeAllDecks.targetLanguage());

            service.savePracticeSession(new PracticeSession(
                    null, jaDeck.id(), TargetLanguage.JA, PracticeSession.MODE_MATCH,
                    PracticeSession.SCOPE_ALL_ACTIVE, PracticeSession.DIRECTION_TERM_TO_MEANING,
                    6, 6, 100.0, 18_500L, now.minusSeconds(20), now));
            service.savePracticeSession(new PracticeSession(
                    null, jaDeck.id(), TargetLanguage.JA, PracticeSession.MODE_MATCH,
                    PracticeSession.SCOPE_ALL_ACTIVE, PracticeSession.DIRECTION_TERM_TO_MEANING,
                    6, 6, 100.0, 12_300L, now.minusSeconds(13), now));
            service.savePracticeSession(new PracticeSession(
                    null, jaDeck.id(), TargetLanguage.JA, PracticeSession.MODE_MATCH,
                    PracticeSession.SCOPE_ALL_ACTIVE, PracticeSession.DIRECTION_TERM_TO_MEANING,
                    6, 6, 100.0, 15_100L, now.minusSeconds(16), now));

            assertEquals(Optional.of(12_300L), service.findBestMatchDurationMs(jaDeck.id()));
            assertEquals(List.of(12_300L, 15_100L), service.findTopMatchDurations(jaDeck.id(), 2));

            // Từ chối lưu phiên LEARN với deckId = null (Hợp đồng 5) và sai ngôn ngữ bộ thẻ
            assertThrows(IllegalArgumentException.class, () -> service.savePracticeSession(new PracticeSession(
                    null, null, TargetLanguage.JA, PracticeSession.MODE_LEARN,
                    PracticeSession.SCOPE_ALL_ACTIVE, PracticeSession.DIRECTION_TERM_TO_MEANING,
                    5, 5, 100.0, 10_000L, now.minusSeconds(10), now)));
            assertThrows(IllegalArgumentException.class, () -> service.savePracticeSession(new PracticeSession(
                    null, jaDeck.id(), TargetLanguage.EN, PracticeSession.MODE_LEARN,
                    PracticeSession.SCOPE_ALL_ACTIVE, PracticeSession.DIRECTION_TERM_TO_MEANING,
                    5, 5, 100.0, 10_000L, now.minusSeconds(10), now)));
        }
    }

    @Test
    void shouldEnforceContract2FsrsHandoffForNewAndDueOnlyWithNullSessionIdAndRejectMatureReview(@TempDir Path tempDir)
            throws SQLException {
        Instant now = LocalDate.of(2026, 11, 22).atTime(12, 0).atZone(VIETNAM_ZONE).toInstant();
        Clock fixedClock = Clock.fixed(now, VIETNAM_ZONE);

        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                tempDir.resolve("practice-handoff-contract2.db"), new AppDataPathResolver(), fixedClock)) {
            PracticeSessionService service = container.getPracticeSessionService();

            Deck deck = container.getDeckService().createDeck(
                    "JLPT N5 Handoff", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, null);

            Card newCard = container.getCardService().createCard(
                    deck.id(), CardType.VOCABULARY, "山", "やま", "núi", "noun",
                    ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of());
            Card dueReviewCard = container.getCardService().createCard(
                    deck.id(), CardType.VOCABULARY, "川", "かわ", "sông", "noun",
                    ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of());
            Card matureFutureCard = container.getCardService().createCard(
                    deck.id(), CardType.VOCABULARY, "海", "うみ", "biển", "noun",
                    ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of());
            Card suspendedNewCard = container.getCardService().createCard(
                    deck.id(), CardType.VOCABULARY, "森", "もり", "rừng", "noun",
                    ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of());
            container.getCardService().suspendCard(suspendedNewCard.id());

            // Thiết lập trạng thái REVIEW đã đến hạn cho dueReviewCard và REVIEW chưa đến hạn cho matureFutureCard
            container.getReviewStateRepository().save(new ReviewState(
                    dueReviewCard.id(), CardState.REVIEW, 6.0, 4.8, 0,
                    now.minus(30, ChronoUnit.MINUTES), now.minus(6, ChronoUnit.DAYS),
                    6.0, 6.0, 2, 0, now.minus(6, ChronoUnit.DAYS)));

            ReviewState originalMatureState = new ReviewState(
                    matureFutureCard.id(), CardState.REVIEW, 24.0, 4.2, 0,
                    now.plus(7, ChronoUnit.DAYS), now.minus(17, ChronoUnit.DAYS),
                    17.0, 24.0, 5, 0, now.minus(17, ChronoUnit.DAYS));
            container.getReviewStateRepository().save(originalMatureState);

            Map<Long, ReviewRating> candidates = new LinkedHashMap<>();
            candidates.put(newCard.id(), ReviewRating.GOOD);
            candidates.put(dueReviewCard.id(), ReviewRating.HARD);
            candidates.put(matureFutureCard.id(), ReviewRating.GOOD);
            candidates.put(suspendedNewCard.id(), ReviewRating.GOOD);

            assertEquals(2, service.countEligibleFsrsCards(candidates.keySet(), now));

            FsrsHandoffResult result = service.handoffEligibleCardsToFsrs(candidates, now);
            assertEquals(2, result.eligibleCount());
            assertEquals(2, result.syncedCount());
            assertEquals(0, result.quotaSkippedCount());
            assertEquals(2, result.ineligibleSkippedCount());

            // Xác minh thẻ NEW và DUE đã nhận đúng 1 nhật ký ôn tập với sessionId = null
            List<ReviewLog> newLogs = container.getReviewLogRepository().findByCardId(newCard.id());
            assertEquals(1, newLogs.size());
            assertNull(newLogs.getFirst().sessionId(), "Handoff review_log must always pass sessionId = null");
            assertEquals(ReviewRating.GOOD, newLogs.getFirst().rating());

            List<ReviewLog> dueLogs = container.getReviewLogRepository().findByCardId(dueReviewCard.id());
            assertEquals(1, dueLogs.size());
            assertNull(dueLogs.getFirst().sessionId(), "Handoff review_log must always pass sessionId = null");
            assertEquals(ReviewRating.HARD, dueLogs.getFirst().rating());

            // Xác minh thẻ REVIEW chưa đến hạn tuyệt đối không bị ôn sớm và thẻ suspended bị bỏ qua hoàn toàn
            assertTrue(container.getReviewLogRepository().findByCardId(matureFutureCard.id()).isEmpty());
            assertEquals(
                    originalMatureState,
                    container.getReviewStateRepository().findByCardId(matureFutureCard.id()).orElseThrow()
            );
            assertTrue(container.getReviewLogRepository().findByCardId(suspendedNewCard.id()).isEmpty());
        }
    }

    @Test
    void shouldEnforceContract2ForLearnOutcomesAndTestReports(@TempDir Path tempDir) throws SQLException {
        Instant now = LocalDate.of(2026, 11, 22).atTime(14, 0).atZone(VIETNAM_ZONE).toInstant();
        Clock fixedClock = Clock.fixed(now, VIETNAM_ZONE);

        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                tempDir.resolve("practice-learn-test-handoff.db"), new AppDataPathResolver(), fixedClock)) {
            PracticeSessionService service = container.getPracticeSessionService();

            Deck learnDeck = container.getDeckService().createDeck(
                    "JLPT N5 Learn", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, null);

            Card vocabClean = container.getCardService().createCard(
                    learnDeck.id(), CardType.VOCABULARY, "本", "ほん", "sách", "noun",
                    ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of());
            Card vocabMcqOnly = container.getCardService().createCard(
                    learnDeck.id(), CardType.VOCABULARY, "車", "くるま", "xe hơi", "noun",
                    ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of());
            Card grammarSelfPass = container.getCardService().createCard(
                    learnDeck.id(), CardType.GRAMMAR, "N1 は N2 です", "", "N1 là N2", "grammar",
                    ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of());
            Card grammarSelfFail = container.getCardService().createCard(
                    learnDeck.id(), CardType.GRAMMAR, "Vて + ください", "", "Xin hãy làm V", "grammar",
                    ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of());
            Card matureLearnCard = container.getCardService().createCard(
                    learnDeck.id(), CardType.VOCABULARY, "猫", "ねこ", "mèo", "noun",
                    ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of());
            container.getReviewStateRepository().save(new ReviewState(
                    matureLearnCard.id(), CardState.REVIEW, 30.0, 4.0, 0,
                    now.plus(12, ChronoUnit.DAYS), now.minus(18, ChronoUnit.DAYS),
                    18.0, 30.0, 6, 0, now.minus(18, ChronoUnit.DAYS)));

            Map<Long, PracticeCard> learnCardsById = service.loadPracticeCards(
                            learnDeck.id(), TargetLanguage.JA, CardScope.ALL_ACTIVE, PracticeMode.LEARN, now)
                    .stream().collect(Collectors.toMap(PracticeCard::cardId, c -> c));

            List<LearnCardOutcome> outcomes = List.of(
                    new LearnCardOutcome(learnCardsById.get(vocabClean.id()), 0, 2, true,
                            LearnStepType.WRITTEN, true, true, true, false, false, false, false, 2, 2),
                    // Chỉ mới xong Giai đoạn 1 MCQ -> bắt buộc loại khỏi bàn giao FSRS-6
                    new LearnCardOutcome(learnCardsById.get(vocabMcqOnly.id()), 0, 1, false,
                            null, true, true, null, false, false, false, false, 1, 1),
                    // Thẻ GRAMMAR tự kiểm tra đạt lần đầu -> giới hạn tối đa ở HARD
                    new LearnCardOutcome(learnCardsById.get(grammarSelfPass.id()), 1, 2, true,
                            LearnStepType.SELF_CHECK, false, null, true, false, false, false, false, 1, 1),
                    // Thẻ GRAMMAR tự kiểm tra sai lần đầu -> AGAIN
                    new LearnCardOutcome(learnCardsById.get(grammarSelfFail.id()), 1, 2, true,
                            LearnStepType.SELF_CHECK, false, null, false, false, false, false, false, 2, 1),
                    // Thẻ REVIEW chưa đến hạn -> bị loại ở bước kiểm tra điều kiện FSRS-6
                    new LearnCardOutcome(learnCardsById.get(matureLearnCard.id()), 0, 2, true,
                            LearnStepType.WRITTEN, true, true, true, false, false, false, false, 2, 2)
            );

            FsrsHandoffResult learnHandoff = service.handoffLearnOutcomes(outcomes, now);
            assertEquals(3, learnHandoff.eligibleCount());
            assertEquals(3, learnHandoff.syncedCount());
            assertEquals(0, learnHandoff.quotaSkippedCount());
            assertEquals(2, learnHandoff.ineligibleSkippedCount());

            assertEquals(ReviewRating.GOOD,
                    container.getReviewLogRepository().findByCardId(vocabClean.id()).getFirst().rating());
            assertNull(container.getReviewLogRepository().findByCardId(vocabClean.id()).getFirst().sessionId());
            assertTrue(container.getReviewLogRepository().findByCardId(vocabMcqOnly.id()).isEmpty());
            assertEquals(ReviewRating.HARD,
                    container.getReviewLogRepository().findByCardId(grammarSelfPass.id()).getFirst().rating());
            assertEquals(ReviewRating.AGAIN,
                    container.getReviewLogRepository().findByCardId(grammarSelfFail.id()).getFirst().rating());
            assertTrue(container.getReviewLogRepository().findByCardId(matureLearnCard.id()).isEmpty());

            // Kiểm tra bàn giao từ TestGradeReport: WRITTEN -> GOOD, MCQ -> HARD, loại TRUE_FALSE & MATCHING
            Deck testDeck = container.getDeckService().createDeck(
                    "English Test Deck", TargetLanguage.EN, DefinitionLanguage.EN, ProficiencyLevel.CEFR_B1, null);
            for (int i = 1; i <= 8; i++) {
                container.getCardService().createCard(
                        testDeck.id(), CardType.VOCABULARY, "term" + i, "", "meaning" + i, "noun",
                        ProficiencyLevel.CEFR_B1, null, null, List.of(), List.of());
            }

            List<PracticeCard> testCards = service.loadPracticeCards(
                    testDeck.id(), TargetLanguage.EN, CardScope.ALL_ACTIVE, PracticeMode.TEST, now);
            TestGenerator generator = new TestGenerator();
            TestGrader grader = service.createTestGrader();
            TestConfig config = new TestConfig(
                    8, PromptDirection.TERM_TO_MEANING, EnumSet.allOf(TestQuestionType.class),
                    false, AnswerMatchOptions.defaults());
            TestSheet sheet = generator.generate(testCards, testCards, config, null, new Random(123L));

            TestSubmission.Builder subBuilder = TestSubmission.builder();
            Long writtenCardId = null;
            Long mcqCardId = null;
            Long trueFalseCardId = null;
            Long matchingCardId = null;
            for (TestQuestion question : sheet.questions()) {
                switch (question) {
                    case TestQuestion.WrittenQuestion wq -> {
                        subBuilder.written(wq.questionNumber(), wq.expectedAnswer());
                        if (writtenCardId == null) {
                            writtenCardId = wq.card().cardId();
                        }
                    }
                    case TestQuestion.MultipleChoiceQuestion mcq -> {
                        subBuilder.multipleChoice(mcq.questionNumber(), mcq.correctAnswer());
                        if (mcqCardId == null) {
                            mcqCardId = mcq.card().cardId();
                        }
                    }
                    case TestQuestion.TrueFalseQuestion tf -> {
                        subBuilder.trueFalse(tf.questionNumber(), tf.statementTrue());
                        if (trueFalseCardId == null) {
                            trueFalseCardId = tf.card().cardId();
                        }
                    }
                    case TestQuestion.MatchingQuestion matching -> {
                        Map<Long, String> pairs = new LinkedHashMap<>();
                        for (MatchingPair pair : matching.pairs()) {
                            pairs.put(pair.cardId(), pair.answerText());
                            if (matchingCardId == null) {
                                matchingCardId = pair.cardId();
                            }
                        }
                        subBuilder.matching(matching.questionNumber(), pairs);
                    }
                }
            }

            assertNotNull(writtenCardId);
            assertNotNull(mcqCardId);
            assertNotNull(trueFalseCardId);
            assertNotNull(matchingCardId);

            TestGradeReport report = grader.grade(sheet, subBuilder.build());
            FsrsHandoffResult testHandoff = service.handoffTestReport(report, now);
            assertEquals(report.eligibleFsrsRatings().size(), testHandoff.eligibleCount());
            assertEquals(report.eligibleFsrsRatings().size(), testHandoff.syncedCount());
            assertTrue(testHandoff.ineligibleSkippedCount() >= 2);

            assertEquals(ReviewRating.GOOD,
                    container.getReviewLogRepository().findByCardId(writtenCardId).getFirst().rating());
            assertNull(container.getReviewLogRepository().findByCardId(writtenCardId).getFirst().sessionId());
            assertEquals(ReviewRating.HARD,
                    container.getReviewLogRepository().findByCardId(mcqCardId).getFirst().rating());
            assertTrue(container.getReviewLogRepository().findByCardId(trueFalseCardId).isEmpty());
            assertTrue(container.getReviewLogRepository().findByCardId(matchingCardId).isEmpty());
        }
    }

    @Test
    void shouldHandleDailyLimitExceededGracefullyWithoutAbortingRemainingCards(@TempDir Path tempDir)
            throws SQLException {
        Instant now = LocalDate.of(2026, 11, 22).atTime(15, 0).atZone(VIETNAM_ZONE).toInstant();
        Clock fixedClock = Clock.fixed(now, VIETNAM_ZONE);

        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                tempDir.resolve("practice-quota-handoff.db"), new AppDataPathResolver(), fixedClock)) {
            PracticeSessionService service = container.getPracticeSessionService();

            Deck deck = container.getDeckService().createDeck(
                    "Quota Deck", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, null);
            // Giới hạn chỉ 1 thẻ NEW mỗi ngày nhưng cho phép tới 10 thẻ REVIEW
            container.getDeckService().updateDeckSettings(new DeckSettings(
                    deck.id(),
                    DeckSettings.DEFAULT_DESIRED_RETENTION,
                    DeckSettings.DEFAULT_MAXIMUM_INTERVAL,
                    1,
                    10,
                    DeckSettings.DEFAULT_LEARNING_STEPS,
                    DeckSettings.DEFAULT_RELEARNING_STEPS,
                    DeckSettings.DEFAULT_ENABLE_FUZZING
            ));

            Card new1 = container.getCardService().createCard(
                    deck.id(), CardType.VOCABULARY, "犬", "いぬ", "chó", "noun",
                    ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of());
            Card new2 = container.getCardService().createCard(
                    deck.id(), CardType.VOCABULARY, "鳥", "とり", "chim", "noun",
                    ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of());
            Card dueReview = container.getCardService().createCard(
                    deck.id(), CardType.VOCABULARY, "魚", "さかな", "cá", "noun",
                    ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of());
            container.getReviewStateRepository().save(new ReviewState(
                    dueReview.id(), CardState.REVIEW, 4.0, 5.0, 0,
                    now.minus(10, ChronoUnit.MINUTES), now.minus(4, ChronoUnit.DAYS),
                    4.0, 4.0, 2, 0, now.minus(4, ChronoUnit.DAYS)));

            Map<Long, ReviewRating> candidates = new LinkedHashMap<>();
            candidates.put(new1.id(), ReviewRating.GOOD);
            candidates.put(new2.id(), ReviewRating.GOOD);
            candidates.put(dueReview.id(), ReviewRating.GOOD);

            // Thẻ new1 thành công, new2 bị bỏ qua do vượt hạn mức ngày, dueReview vẫn được xử lý bình thường
            FsrsHandoffResult result = service.handoffEligibleCardsToFsrs(candidates, now);
            assertEquals(3, result.eligibleCount());
            assertEquals(2, result.syncedCount());
            assertEquals(1, result.quotaSkippedCount());
            assertEquals(0, result.ineligibleSkippedCount());
            assertTrue(result.hasSyncedCards());
            assertTrue(result.hasQuotaSkippedCards());

            assertEquals(1, container.getReviewLogRepository().findByCardId(new1.id()).size());
            assertNull(container.getReviewLogRepository().findByCardId(new1.id()).getFirst().sessionId());
            assertTrue(container.getReviewLogRepository().findByCardId(new2.id()).isEmpty());
            assertEquals(1, container.getReviewLogRepository().findByCardId(dueReview.id()).size());
            assertNull(container.getReviewLogRepository().findByCardId(dueReview.id()).getFirst().sessionId());
        }
    }

    @Test
    void shouldPersistConjugationAndListeningSessionsAndRejectNullDeckScope(@TempDir Path tempDir)
            throws SQLException {
        Instant now = LocalDate.of(2026, 11, 22).atTime(16, 0).atZone(VIETNAM_ZONE).toInstant();
        Clock fixedClock = Clock.fixed(now, VIETNAM_ZONE);

        assertFalse(PracticeMode.CONJUGATION.supportsAllDecks());
        assertFalse(PracticeMode.LISTENING.supportsAllDecks());
        assertEquals(PracticeMode.CONJUGATION, PracticeMode.fromCode("conjugation"));
        assertEquals(PracticeMode.LISTENING, PracticeMode.fromCode("listening"));
        assertEquals(PromptDirection.DICTIONARY_TO_FORM, PromptDirection.fromCode("dictionary_to_form"));
        assertEquals(PromptDirection.AUDIO_TO_SENTENCE, PromptDirection.fromCode("audio_to_sentence"));
        assertEquals(PromptDirection.AUDIO_TO_MEANING, PromptDirection.fromCode("audio_to_meaning"));
        assertTrue(PromptDirection.DICTIONARY_TO_FORM.isJapaneseOnly());
        assertFalse(PromptDirection.AUDIO_TO_SENTENCE.isJapaneseOnly());
        assertFalse(PromptDirection.AUDIO_TO_MEANING.isJapaneseOnly());

        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                tempDir.resolve("practice-conjugation-listening.db"), new AppDataPathResolver(), fixedClock)) {
            PracticeSessionService service = container.getPracticeSessionService();

            Deck jaDeck = container.getDeckService().createDeck(
                    "JLPT N4 Verbs", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N4, null);
            Deck enDeck = container.getDeckService().createDeck(
                    "English Listening B1", TargetLanguage.EN, DefinitionLanguage.VI, ProficiencyLevel.CEFR_B1, null);

            PracticeSession conjugation = service.savePracticeSession(new PracticeSession(
                    null, jaDeck.id(), TargetLanguage.JA, PracticeSession.MODE_CONJUGATION,
                    PracticeSession.SCOPE_ALL_ACTIVE, PracticeSession.DIRECTION_DICTIONARY_TO_FORM,
                    12, 10, 83.3, 95_000L, now.minusSeconds(180), now.minusSeconds(85)));
            PracticeSession jaListening = service.savePracticeSession(new PracticeSession(
                    null, jaDeck.id(), TargetLanguage.JA, PracticeSession.MODE_LISTENING,
                    PracticeSession.SCOPE_ALL_ACTIVE, PracticeSession.DIRECTION_AUDIO_TO_SENTENCE,
                    8, 7, 87.5, 64_000L, now.minusSeconds(70), now.minusSeconds(6)));
            PracticeSession enListening = service.savePracticeSession(new PracticeSession(
                    null, enDeck.id(), TargetLanguage.EN, PracticeSession.MODE_LISTENING,
                    PracticeSession.SCOPE_STARRED_ONLY, PracticeSession.DIRECTION_AUDIO_TO_MEANING,
                    6, 6, 100.0, 40_000L, now.minusSeconds(50), now.minusSeconds(10)));

            assertNotNull(conjugation.id());
            assertNotNull(jaListening.id());
            assertNotNull(enListening.id());

            PracticeSession reloadedConjugation = container.getPracticeSessionRepository()
                    .findById(conjugation.id()).orElseThrow();
            assertEquals(PracticeSession.MODE_CONJUGATION, reloadedConjugation.studyMode());
            assertEquals(PracticeSession.DIRECTION_DICTIONARY_TO_FORM, reloadedConjugation.promptDirection());

            PracticeSession reloadedEnListening = container.getPracticeSessionRepository()
                    .findById(enListening.id()).orElseThrow();
            assertEquals(PracticeSession.MODE_LISTENING, reloadedEnListening.studyMode());
            assertEquals(PracticeSession.DIRECTION_AUDIO_TO_MEANING, reloadedEnListening.promptDirection());
            assertEquals(TargetLanguage.EN, reloadedEnListening.targetLanguage());

            // Hợp đồng 5: từ chối lưu phiên CONJUGATION hoặc LISTENING với deckId = null
            assertThrows(IllegalArgumentException.class, () -> service.savePracticeSession(new PracticeSession(
                    null, null, TargetLanguage.JA, PracticeSession.MODE_CONJUGATION,
                    PracticeSession.SCOPE_ALL_ACTIVE, PracticeSession.DIRECTION_DICTIONARY_TO_FORM,
                    5, 5, 100.0, 10_000L, now.minusSeconds(10), now)));
            assertThrows(IllegalArgumentException.class, () -> service.savePracticeSession(new PracticeSession(
                    null, null, TargetLanguage.EN, PracticeSession.MODE_LISTENING,
                    PracticeSession.SCOPE_ALL_ACTIVE, PracticeSession.DIRECTION_AUDIO_TO_MEANING,
                    5, 5, 100.0, 10_000L, now.minusSeconds(10), now)));
        }
    }
}
