package com.senkoje.persistence.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.domain.model.AppSetting;
import com.senkoje.domain.model.Card;
import com.senkoje.domain.model.CardExample;
import com.senkoje.domain.model.CardMeaning;
import com.senkoje.domain.model.CardState;
import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.DeckSettings;
import com.senkoje.domain.model.DefinitionLanguage;
import com.senkoje.domain.model.LeechAction;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.ReviewLog;
import com.senkoje.domain.model.ReviewRating;
import com.senkoje.domain.model.ReviewState;
import com.senkoje.domain.model.StudySession;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.repository.PersistenceException;
import com.senkoje.domain.service.CardValidator;
import com.senkoje.application.service.CardService;
import com.senkoje.infrastructure.exporter.DeckJsonExporter;
import com.senkoje.infrastructure.exporter.ExportCardBundle;
import com.senkoje.persistence.migration.DatabaseMigrator;
import com.senkoje.persistence.sqlite.SqliteConnectionManager;
import java.io.IOException;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Kiểm thử tích hợp SQLite cho toàn bộ 6 kho lưu trữ, giao dịch hoàn tác và ràng buộc khóa ngoại.
 */
class SqliteRepositoriesTest {

    @TempDir
    Path tempDir;

    private SqliteDeckRepository deckRepository;
    private SqliteCardRepository cardRepository;
    private SqliteReviewStateRepository reviewStateRepository;
    private SqliteReviewLogRepository reviewLogRepository;
    private SqliteStudySessionRepository studySessionRepository;
    private SqliteAppSettingRepository appSettingRepository;

    @BeforeEach
    void setUp() throws SQLException {
        SqliteConnectionManager manager = new SqliteConnectionManager(tempDir.resolve("repo-test.db"));
        new DatabaseMigrator(manager).migrate();
        deckRepository = new SqliteDeckRepository(manager);
        cardRepository = new SqliteCardRepository(manager);
        reviewStateRepository = new SqliteReviewStateRepository(manager);
        reviewLogRepository = new SqliteReviewLogRepository(manager);
        studySessionRepository = new SqliteStudySessionRepository(manager);
        appSettingRepository = new SqliteAppSettingRepository(manager);
    }

    @Test
    void shouldPerformCrudSearchAndDuplicationAcrossDeckAndCardRepositories() {
        Instant now = Instant.parse("2026-02-01T00:00:00Z");
        Deck createdDeck = deckRepository.createWithSettings(
                new Deck(null, "JLPT N5 Starter", TargetLanguage.JA, DefinitionLanguage.VI,
                        ProficiencyLevel.JLPT_N5, "Core vocabulary", now, now),
                DeckSettings.defaults(null)
        );
        assertNotNull(createdDeck.id());
        assertTrue(deckRepository.findSettingsByDeckId(createdDeck.id()).isPresent());

        Card createdCard = cardRepository.createWithDetails(
                new Card(null, createdDeck.id(), CardType.VOCABULARY, "飲む", "のむ", "uống",
                        "verb", ProficiencyLevel.JLPT_N5, "{\"jlpt\":\"N5\"}", "Godan verb", false, now, now),
                List.of(new CardMeaning(null, null, DefinitionLanguage.EN, "to drink", 0)),
                List.of(new CardExample(null, null, "水を飲みます。", "Tôi uống nước.", DefinitionLanguage.VI, 0)),
                ReviewState.initialNew(null, now)
        );
        assertNotNull(createdCard.id());
        assertEquals(1, cardRepository.findMeaningsByCardId(createdCard.id()).size());
        assertEquals(1, cardRepository.findExamplesByCardId(createdCard.id()).size());
        assertEquals(CardState.NEW, reviewStateRepository.findByCardId(createdCard.id()).orElseThrow().state());

        // Kiểm tra tìm kiếm và lọc bộ thẻ, thẻ học tập
        assertEquals(1, deckRepository.search("starter", TargetLanguage.JA, ProficiencyLevel.JLPT_N5).size());
        assertEquals(0, deckRepository.search("starter", TargetLanguage.EN, null).size());
        assertEquals(1, cardRepository.search(createdDeck.id(), "uống", CardType.VOCABULARY, false).size());

        // Kiểm tra tạm ngưng thẻ và cập nhật nghĩa bổ sung
        assertTrue(cardRepository.setSuspended(createdCard.id(), true, now.plusSeconds(60)));
        assertTrue(cardRepository.findById(createdCard.id()).orElseThrow().suspended());
        cardRepository.replaceMeanings(createdCard.id(), List.of(
                new CardMeaning(null, createdCard.id(), DefinitionLanguage.EN, "to drink", 0),
                new CardMeaning(null, createdCard.id(), DefinitionLanguage.VI, "uống nước", 1)
        ));
        assertEquals(2, cardRepository.findMeaningsByCardId(createdCard.id()).size());

        // Chuyển trạng thái thẻ gốc sang REVIEW rồi nhân bản bộ thẻ để kiểm tra thẻ nhân bản có trạng thái NEW mới
        reviewStateRepository.save(new ReviewState(
                createdCard.id(), CardState.REVIEW, 5.2, 4.1, null,
                now.plusSeconds(86400), now, 5.0, 1.0, 3, 0, now.plusSeconds(120)
        ));

        Deck duplicated = deckRepository.duplicateWithCards(createdDeck.id(), "JLPT N5 Copy", now.plusSeconds(300));
        assertNotNull(duplicated.id());
        List<Card> copiedCards = cardRepository.findByDeckId(duplicated.id());
        assertEquals(1, copiedCards.size());
        Card copiedCard = copiedCards.getFirst();
        assertEquals(2, cardRepository.findMeaningsByCardId(copiedCard.id()).size());
        assertEquals(1, cardRepository.findExamplesByCardId(copiedCard.id()).size());
        ReviewState copiedState = reviewStateRepository.findByCardId(copiedCard.id()).orElseThrow();
        assertEquals(CardState.NEW, copiedState.state());
        assertEquals(0, copiedState.repetitions());
    }

    @Test
    void shouldPersistReviewHistorySessionsAppSettingsAndEnforceCascadeDeletes() {
        Instant now = Instant.parse("2026-03-01T10:00:00Z");
        Deck deck = deckRepository.createWithSettings(
                new Deck(null, "English B1", TargetLanguage.EN, DefinitionLanguage.VI,
                        ProficiencyLevel.CEFR_B1, "Collocations", now, now),
                DeckSettings.defaults(null)
        );
        Card card = cardRepository.createWithDetails(
                new Card(null, deck.id(), CardType.PHRASE, "make a decision", null, "đưa ra quyết định",
                        "phrase", ProficiencyLevel.CEFR_B1, null, null, false, now, now),
                List.of(),
                List.of(),
                ReviewState.initialNew(null, now)
        );

        StudySession session = studySessionRepository.create(
                new StudySession(null, deck.id(), now, null, 0, 0)
        );
        StudySession completedSession = studySessionRepository.update(
                new StudySession(session.id(), deck.id(), now, now.plusSeconds(180), 1, 180)
        );
        assertEquals(1, studySessionRepository.findByDeckId(deck.id()).size());
        assertEquals(180, completedSession.durationSeconds());

        ReviewState dueState = reviewStateRepository.save(new ReviewState(
                card.id(), CardState.LEARNING, 1.8, 4.5, 0,
                now.plusSeconds(600), now, 0.0, 0.0, 1, 0, now
        ));
        assertEquals(1, reviewStateRepository.findDueByDeckId(deck.id(), now.plusSeconds(600)).size());
        assertEquals(1, reviewStateRepository.findByState(CardState.LEARNING).size());

        ReviewLog log = reviewLogRepository.append(new ReviewLog(
                null, card.id(), session.id(), ReviewRating.GOOD, now, 1100,
                CardState.NEW, CardState.LEARNING, 0.0, dueState.stability(),
                0.0, dueState.difficulty(), 0.0, 0.0, "FSRS-6", "default-v1"
        ));
        assertNotNull(log.id());
        assertEquals(1, reviewLogRepository.findByCardId(card.id()).size());
        assertEquals(1, reviewLogRepository.findBySessionId(session.id()).size());
        assertEquals(1, reviewLogRepository.findByReviewedAtBetween(now.minusSeconds(10), now.plusSeconds(10)).size());

        // Kiểm tra CRUD và upsert khóa duy nhất trên app_settings
        appSettingRepository.save(new AppSetting("ui.theme", "dark", now));
        appSettingRepository.save(new AppSetting("ui.theme", "light", now.plusSeconds(5)));
        assertEquals("light", appSettingRepository.findByKey("ui.theme").orElseThrow().settingValue());
        assertTrue(appSettingRepository.deleteByKey("ui.theme"));
        assertTrue(appSettingRepository.findByKey("ui.theme").isEmpty());

        // Kiểm tra xóa deck kéo theo xóa thẻ, trạng thái và nhật ký nhưng giữ phiên học với deck_id = NULL
        assertTrue(deckRepository.deleteById(deck.id()));
        assertTrue(cardRepository.findById(card.id()).isEmpty());
        assertTrue(reviewStateRepository.findByCardId(card.id()).isEmpty());
        assertTrue(reviewLogRepository.findByCardId(card.id()).isEmpty());
        assertNull(studySessionRepository.findById(session.id()).orElseThrow().deckId());
    }

    @Test
    void shouldRollbackMultiTableTransactionsAndEnforceForeignKeys() {
        Instant now = Instant.parse("2026-04-01T00:00:00Z");

        // Vi phạm CHECK constraint trên deck_settings phải hoàn tác luôn bản ghi decks vừa chèn
        DeckSettings invalidSettings = new DeckSettings(null, 1.5, 36500, 20, 200, "1m", "10m", true);
        assertThrows(PersistenceException.class, () -> deckRepository.createWithSettings(
                new Deck(null, "Rollback Deck", TargetLanguage.JA, DefinitionLanguage.VI,
                        ProficiencyLevel.JLPT_N4, null, now, now),
                invalidSettings
        ));
        assertTrue(deckRepository.findAll().isEmpty());

        // Vi phạm khóa ngoại khi tạo thẻ cho deck_id không tồn tại
        assertThrows(PersistenceException.class, () -> cardRepository.createWithDetails(
                new Card(null, 9999L, CardType.VOCABULARY, "犬", "いぬ", "con chó",
                        "noun", ProficiencyLevel.JLPT_N5, null, null, false, now, now),
                List.of(),
                List.of(),
                ReviewState.initialNew(null, now)
        ));

        // Vi phạm CHECK constraint trên card_meanings (displayOrder < 0) phải hoàn tác luôn bản ghi cards
        Deck validDeck = deckRepository.createWithSettings(
                new Deck(null, "Valid Deck", TargetLanguage.JA, DefinitionLanguage.VI,
                        ProficiencyLevel.JLPT_N5, null, now, now),
                DeckSettings.defaults(null)
        );
        assertThrows(PersistenceException.class, () -> cardRepository.createWithDetails(
                new Card(null, validDeck.id(), CardType.VOCABULARY, "猫", "ねこ", "con mèo",
                        "noun", ProficiencyLevel.JLPT_N5, null, null, false, now, now),
                List.of(new CardMeaning(null, null, DefinitionLanguage.EN, "cat", -5)),
                List.of(),
                ReviewState.initialNew(null, now)
        ));
        assertFalse(cardRepository.findByDeckId(validDeck.id()).iterator().hasNext());
    }

    @Test
    void shouldEscapeLikeWildcardsInDeckAndCardSearchQueries() {
        Instant now = Instant.parse("2026-04-02T00:00:00Z");
        Deck literalPercentDeck = deckRepository.createWithSettings(
                new Deck(null, "100% Essential Kanji", TargetLanguage.JA, DefinitionLanguage.VI,
                        ProficiencyLevel.JLPT_N5, "Score 100%", now, now),
                DeckSettings.defaults(null)
        );
        Deck literalUnderscoreDeck = deckRepository.createWithSettings(
                new Deck(null, "N5_core_words", TargetLanguage.JA, DefinitionLanguage.VI,
                        ProficiencyLevel.JLPT_N5, "Underscore deck", now, now),
                DeckSettings.defaults(null)
        );
        deckRepository.createWithSettings(
                new Deck(null, "N5XcoreXwords", TargetLanguage.JA, DefinitionLanguage.VI,
                        ProficiencyLevel.JLPT_N5, "Plain deck without wildcards", now, now),
                DeckSettings.defaults(null)
        );

        // Tìm kiếm với '%' và '_' chỉ được khớp ký tự nghĩa đen chứ không mở rộng thành ký tự đại diện
        List<Deck> percentDeckMatches = deckRepository.search("100%", null, null);
        assertEquals(1, percentDeckMatches.size());
        assertEquals(literalPercentDeck.id(), percentDeckMatches.getFirst().id());

        List<Deck> underscoreDeckMatches = deckRepository.search("n5_core", null, null);
        assertEquals(1, underscoreDeckMatches.size());
        assertEquals(literalUnderscoreDeck.id(), underscoreDeckMatches.getFirst().id());

        Card percentCard = cardRepository.createWithDetails(
                new Card(null, literalPercentDeck.id(), CardType.PHRASE, "50% off", null, "giảm 50%",
                        "phrase", ProficiencyLevel.CEFR_A2, null, "Note with \\ backslash", false, now, now),
                List.of(),
                List.of(),
                ReviewState.initialNew(null, now)
        );
        Card underscoreCard = cardRepository.createWithDetails(
                new Card(null, literalPercentDeck.id(), CardType.VOCABULARY, "snake_case", null, "kiểu gạch dưới",
                        "noun", ProficiencyLevel.CEFR_B1, null, null, false, now, now),
                List.of(),
                List.of(),
                ReviewState.initialNew(null, now)
        );
        cardRepository.createWithDetails(
                new Card(null, literalPercentDeck.id(), CardType.VOCABULARY, "snakeXcase", null, "không gạch dưới",
                        "noun", ProficiencyLevel.CEFR_B1, null, null, false, now, now),
                List.of(),
                List.of(),
                ReviewState.initialNew(null, now)
        );

        List<Card> percentCardMatches = cardRepository.search(literalPercentDeck.id(), "50%", null, null);
        assertEquals(1, percentCardMatches.size());
        assertEquals(percentCard.id(), percentCardMatches.getFirst().id());

        List<Card> underscoreCardMatches = cardRepository.search(literalPercentDeck.id(), "snake_case", null, null);
        assertEquals(1, underscoreCardMatches.size());
        assertEquals(underscoreCard.id(), underscoreCardMatches.getFirst().id());

        List<Card> backslashCardMatches = cardRepository.search(literalPercentDeck.id(), "\\", null, null);
        assertEquals(1, backslashCardMatches.size());
        assertEquals(percentCard.id(), backslashCardMatches.getFirst().id());
    }

    @Test
    void shouldSaveMultipleAppSettingsAtomicallyAndRollbackOnFailure() {
        Instant now = Instant.parse("2026-04-03T00:00:00Z");
        appSettingRepository.saveAll(List.of(
                new AppSetting("window.width", "1280", now),
                new AppSetting("window.height", "720", now)
        ));
        assertEquals("1280", appSettingRepository.findByKey("window.width").orElseThrow().settingValue());
        assertEquals("720", appSettingRepository.findByKey("window.height").orElseThrow().settingValue());

        // Bản ghi thứ hai vi phạm ràng buộc NOT NULL phải hoàn tác cả bản ghi đầu tiên trong cùng giao dịch
        assertThrows(PersistenceException.class, () -> appSettingRepository.saveAll(List.of(
                new AppSetting("window.width", "1600", now.plusSeconds(10)),
                new AppSetting("window.height", null, now.plusSeconds(10))
        )));
        assertEquals("1280", appSettingRepository.findByKey("window.width").orElseThrow().settingValue());
        assertEquals("720", appSettingRepository.findByKey("window.height").orElseThrow().settingValue());
    }

    @Test
    void shouldPersistLeechSettingsAndCardLeechLifecycleParity() throws IOException {
        Instant now = Instant.parse("2026-04-10T08:00:00Z");
        Instant flaggedAt = Instant.parse("2026-04-12T09:30:00Z");

        DeckSettings customSettings = new DeckSettings(
                null, 0.88, 3650, 15, 150, "1m,10m", "10m", true, 5, LeechAction.SUSPEND);
        Deck deck = deckRepository.createWithSettings(
                new Deck(null, "Leech Parity Deck", TargetLanguage.JA, DefinitionLanguage.VI,
                        ProficiencyLevel.JLPT_N3, "Testing leech lifecycle", now, now),
                customSettings
        );
        DeckSettings loadedSettings = deckRepository.findSettingsByDeckId(deck.id()).orElseThrow();
        assertEquals(5, loadedSettings.leechThreshold());
        assertEquals(LeechAction.SUSPEND, loadedSettings.leechAction());

        // Tạo 2 thẻ có cờ leech (1 đang hoạt động, 1 tạm ngưng) và 1 thẻ thường
        Card leechActive = cardRepository.createWithDetails(
                new Card(null, deck.id(), CardType.VOCABULARY, "曖昧", "あいまい", "mơ hồ",
                        "na-adj", ProficiencyLevel.JLPT_N2, null, null, false, true, now, now, Optional.of(flaggedAt)),
                List.of(),
                List.of(),
                ReviewState.initialNew(null, now)
        );
        Card leechSuspended = cardRepository.createWithDetails(
                new Card(null, deck.id(), CardType.VOCABULARY, "躊躇", "ちゅうちょ", "do dự",
                        "noun", ProficiencyLevel.JLPT_N1, null, null, true, false, now, now, Optional.of(flaggedAt)),
                List.of(),
                List.of(),
                ReviewState.initialNew(null, now)
        );
        Card normalCard = cardRepository.createWithDetails(
                new Card(null, deck.id(), CardType.VOCABULARY, "本", "ほん", "sách",
                        "noun", ProficiencyLevel.JLPT_N5, null, null, false, false, now, now, Optional.empty()),
                List.of(),
                List.of(),
                ReviewState.initialNew(null, now)
        );

        assertEquals(Optional.of(flaggedAt), leechActive.leechFlaggedAt());
        assertEquals(Optional.of(flaggedAt), cardRepository.findById(leechActive.id()).orElseThrow().leechFlaggedAt());
        assertEquals(2, cardRepository.countLeechesByDeckId(deck.id()));
        assertEquals(2, cardRepository.search(deck.id(), null, null, null, null, true).size());
        assertEquals(1, cardRepository.search(deck.id(), null, null, null, null, false).size());

        // CardService.editCard và SqliteCardRepository.update phải giữ nguyên leechFlaggedAt
        CardService service = new CardService(
                cardRepository, new CardValidator(), Clock.fixed(now.plusSeconds(120), ZoneOffset.UTC));
        Card edited = service.editCard(
                leechActive.id(), CardType.VOCABULARY, "曖昧", "あいまい", "mơ hồ, không rõ ràng",
                "na-adj", ProficiencyLevel.JLPT_N2, null, "Updated note"
        );
        assertEquals(Optional.of(flaggedAt), edited.leechFlaggedAt());
        assertEquals(Optional.of(flaggedAt), cardRepository.findById(leechActive.id()).orElseThrow().leechFlaggedAt());

        // Nhân bản bộ thẻ giữ nguyên cấu hình leech của bộ thẻ nhưng đặt lại leech_flagged_at về rỗng trên thẻ sao chép
        Deck copy = deckRepository.duplicateWithCards(deck.id(), "Leech Parity Copy", now.plusSeconds(300));
        DeckSettings copiedSettings = deckRepository.findSettingsByDeckId(copy.id()).orElseThrow();
        assertEquals(5, copiedSettings.leechThreshold());
        assertEquals(LeechAction.SUSPEND, copiedSettings.leechAction());
        assertEquals(0, cardRepository.countLeechesByDeckId(copy.id()));
        for (Card copiedCard : cardRepository.findByDeckId(copy.id())) {
            assertFalse(copiedCard.isLeech());
            assertTrue(copiedCard.leechFlaggedAt().isEmpty());
        }

        // Xuất JSON không được ghi trường trạng thái leech của thẻ
        DeckJsonExporter exporter = new DeckJsonExporter(Clock.fixed(now, ZoneOffset.UTC));
        String exportedJson = exporter.exportDeckToString(
                deck,
                loadedSettings,
                List.of(ExportCardBundle.ofSingleCard(edited))
        );
        assertFalse(exportedJson.contains("leech_flagged_at"));
        assertFalse(exportedJson.contains("leechFlaggedAt"));

        // Xóa cờ leech đơn lẻ và hàng loạt
        assertTrue(cardRepository.clearLeechFlag(leechActive.id(), now.plusSeconds(400)));
        assertFalse(cardRepository.findById(leechActive.id()).orElseThrow().isLeech());
        assertEquals(1, cardRepository.countLeechesByDeckId(deck.id()));

        int cleared = cardRepository.clearLeechFlagsBatch(
                List.of(leechSuspended.id(), normalCard.id()), now.plusSeconds(500));
        assertEquals(1, cleared);
        assertEquals(0, cardRepository.countLeechesByDeckId(deck.id()));
    }
}
