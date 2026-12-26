package com.senkoje.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.senkoje.app.ApplicationContainer;
import com.senkoje.application.service.CardService;
import com.senkoje.application.service.DeckService;
import com.senkoje.domain.model.Card;
import com.senkoje.domain.model.CardExample;
import com.senkoje.domain.model.CardLearnProgress;
import com.senkoje.domain.model.CardMeaning;
import com.senkoje.domain.model.CardState;
import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.DeckSettings;
import com.senkoje.domain.model.DefinitionLanguage;
import com.senkoje.domain.model.PracticeSession;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.ReviewState;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.service.CardValidator;
import com.senkoje.domain.service.DeckSettingsValidator;
import com.senkoje.domain.service.DeckValidator;
import com.senkoje.infrastructure.config.AppDataPathResolver;
import com.senkoje.infrastructure.exporter.DeckExportPackage;
import com.senkoje.infrastructure.exporter.DeckJsonExporter;
import com.senkoje.infrastructure.exporter.ExportCardBundle;
import com.senkoje.infrastructure.importer.AtomicDeckImporter;
import com.senkoje.infrastructure.importer.DeckJsonImporter;
import com.senkoje.infrastructure.importer.DuplicateStrategy;
import com.senkoje.infrastructure.importer.ImportPreviewReport;
import com.senkoje.infrastructure.importer.ImportResult;
import com.senkoje.persistence.migration.DatabaseMigrator;
import com.senkoje.persistence.repository.SqliteCardLearnProgressRepository;
import com.senkoje.persistence.repository.SqliteCardRepository;
import com.senkoje.persistence.repository.SqliteDeckRepository;
import com.senkoje.persistence.repository.SqlitePracticeSessionRepository;
import com.senkoje.persistence.repository.SqliteReviewStateRepository;
import com.senkoje.persistence.sqlite.SqliteConnectionManager;
import java.io.IOException;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Kiểm thử tích hợp toàn diện cho lược đồ V12, sửa dữ liệu due_at của thẻ NEW cũ,
 * vòng đời cờ starred an toàn, truy vấn nạp theo lô và hai kho lưu trữ practice_sessions, card_learn_progress.
 */
class QuizletSchemaAndStarredLifecycleTest {

    private static final Instant BASE_TIME = Instant.parse("2026-12-20T08:00:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(BASE_TIME, ZoneOffset.UTC);

    @TempDir
    Path tempDir;

    private SqliteConnectionManager connectionManager;
    private SqliteDeckRepository deckRepository;
    private SqliteCardRepository cardRepository;
    private SqliteReviewStateRepository reviewStateRepository;
    private SqlitePracticeSessionRepository practiceSessionRepository;
    private SqliteCardLearnProgressRepository cardLearnProgressRepository;
    private DeckService deckService;
    private CardService cardService;

    @BeforeEach
    void setUp() throws SQLException {
        connectionManager = new SqliteConnectionManager(tempDir.resolve("quizlet-v12.db"));
        new DatabaseMigrator(connectionManager, DatabaseMigrator.DEFAULT_MIGRATION_LOCATION, FIXED_CLOCK).migrate();

        deckRepository = new SqliteDeckRepository(connectionManager);
        cardRepository = new SqliteCardRepository(connectionManager);
        reviewStateRepository = new SqliteReviewStateRepository(connectionManager);
        practiceSessionRepository = new SqlitePracticeSessionRepository(connectionManager);
        cardLearnProgressRepository = new SqliteCardLearnProgressRepository(connectionManager);

        deckService = new DeckService(
                deckRepository,
                new DeckValidator(),
                new DeckSettingsValidator(),
                FIXED_CLOCK
        );
        cardService = new CardService(cardRepository, new CardValidator(), FIXED_CLOCK);
    }

    @Test
    void v12MigrationRepairsLegacyNewCardDueAtAndEnforcesConstraints() throws SQLException {
        Path upgradeDb = tempDir.resolve("upgrade-v11-to-v12.db");
        SqliteConnectionManager manager = new SqliteConnectionManager(upgradeDb);

        // Nạp lược đồ cũ đến V11 và tạo dữ liệu thẻ NEW cũ bị gán due_at khác NULL
        Flyway.configure()
                .dataSource(manager.getJdbcUrl(), null, null)
                .locations(DatabaseMigrator.DEFAULT_MIGRATION_LOCATION)
                .target("11")
                .load()
                .migrate();

        try (Connection conn = manager.openConnection();
             Statement stmt = conn.createStatement()) {
            stmt.execute("""
                    INSERT INTO decks (id, title, target_language, definition_language, level, created_at, updated_at)
                    VALUES (1, 'Legacy V11 Deck', 'JA', 'vi', 'N5', '2026-12-01T00:00:00Z', '2026-12-01T00:00:00Z')
                    """);
            stmt.execute("""
                    INSERT INTO cards (id, deck_id, card_type, term, meaning, suspended, created_at, updated_at)
                    VALUES (10, 1, 'VOCABULARY', '山', 'núi', 0, '2026-12-01T00:00:00Z', '2026-12-01T00:00:00Z')
                    """);
            stmt.execute("""
                    INSERT INTO cards (id, deck_id, card_type, term, meaning, suspended, created_at, updated_at)
                    VALUES (11, 1, 'VOCABULARY', '川', 'sông', 0, '2026-12-01T00:00:00Z', '2026-12-01T00:00:00Z')
                    """);
            stmt.execute("""
                    INSERT INTO review_states (card_id, state, stability, difficulty, step, due_at, last_reviewed_at,
                                               scheduled_days, elapsed_days, repetitions, lapses, updated_at)
                    VALUES (10, 'NEW', 0.0, 0.0, NULL, '2026-12-01T00:00:00Z', NULL,
                            0.0, 0.0, 0, 0, '2026-12-01T00:00:00Z')
                    """);
            stmt.execute("""
                    INSERT INTO review_states (card_id, state, stability, difficulty, step, due_at, last_reviewed_at,
                                               scheduled_days, elapsed_days, repetitions, lapses, updated_at)
                    VALUES (11, 'REVIEW', 12.5, 4.5, NULL, '2026-12-25T00:00:00Z', '2026-12-12T00:00:00Z',
                            13.0, 5.0, 3, 0, '2026-12-12T00:00:00Z')
                    """);
        }

        // Nâng cấp lên V12 và xác minh thẻ NEW được đưa due_at về NULL trong khi thẻ REVIEW giữ nguyên
        new DatabaseMigrator(manager, DatabaseMigrator.DEFAULT_MIGRATION_LOCATION, FIXED_CLOCK).migrateSafely();

        try (Connection conn = manager.openConnection();
             Statement stmt = conn.createStatement()) {
            try (ResultSet rs = stmt.executeQuery("SELECT due_at FROM review_states WHERE card_id = 10")) {
                assertTrue(rs.next());
                assertNull(rs.getObject("due_at"), "Thẻ NEW cũ phải được xóa due_at về NULL trong V12");
            }
            try (ResultSet rs = stmt.executeQuery("SELECT due_at FROM review_states WHERE card_id = 11")) {
                assertTrue(rs.next());
                assertEquals("2026-12-25T00:00:00Z", rs.getString("due_at"));
            }
            try (ResultSet rs = stmt.executeQuery("SELECT starred FROM cards WHERE id = 10")) {
                assertTrue(rs.next());
                assertEquals(0, rs.getInt("starred"));
            }

            // Kiểm tra ràng buộc CHECK trên cards.starred, practice_sessions và card_learn_progress
            assertThrows(SQLException.class, () -> stmt.execute(
                    "UPDATE cards SET starred = 2 WHERE id = 10"));
            assertThrows(SQLException.class, () -> stmt.execute("""
                    INSERT INTO practice_sessions (
                        deck_id, target_language, study_mode, card_scope, prompt_direction,
                        total_items, correct_items, score_percent, duration_ms, started_at, completed_at
                    ) VALUES (1, 'FR', 'LEARN', 'ALL_ACTIVE', 'TERM_TO_MEANING', 5, 5, 100.0, 1000,
                              '2026-12-20T08:00:00Z', '2026-12-20T08:01:00Z')
                    """));
            assertThrows(SQLException.class, () -> stmt.execute("""
                    INSERT INTO practice_sessions (
                        deck_id, target_language, study_mode, card_scope, prompt_direction,
                        total_items, correct_items, score_percent, duration_ms, started_at, completed_at
                    ) VALUES (1, 'JA', 'LEARN', 'ALL_ACTIVE', 'TERM_TO_MEANING', 5, 5, 101.0, 1000,
                              '2026-12-20T08:00:00Z', '2026-12-20T08:01:00Z')
                    """));
            assertThrows(SQLException.class, () -> stmt.execute("""
                    INSERT INTO card_learn_progress (card_id, stage, consecutive_correct, total_attempts, total_correct, updated_at)
                    VALUES (10, 3, 0, 0, 0, '2026-12-20T08:00:00Z')
                    """));

            // Xác minh hành vi ON DELETE SET NULL của practice_sessions và ON DELETE CASCADE của card_learn_progress
            stmt.execute("""
                    INSERT INTO practice_sessions (
                        id, deck_id, target_language, study_mode, card_scope, prompt_direction,
                        total_items, correct_items, score_percent, duration_ms, started_at, completed_at
                    ) VALUES (50, 1, 'JA', 'LEARN', 'ALL_ACTIVE', 'TERM_TO_READING', 7, 6, 85.7, 30000,
                              '2026-12-20T08:00:00Z', '2026-12-20T08:00:30Z')
                    """);
            stmt.execute("""
                    INSERT INTO card_learn_progress (card_id, stage, consecutive_correct, total_attempts, total_correct, updated_at)
                    VALUES (10, 2, 2, 3, 2, '2026-12-20T08:00:30Z')
                    """);

            stmt.execute("DELETE FROM decks WHERE id = 1");

            try (PreparedStatement ps = conn.prepareStatement("SELECT deck_id, target_language FROM practice_sessions WHERE id = 50");
                 ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertNull(rs.getObject("deck_id"), "Xóa deck phải đặt deck_id của practice_sessions về NULL");
                assertEquals("JA", rs.getString("target_language"));
            }
            try (PreparedStatement ps = conn.prepareStatement("SELECT COUNT(*) FROM card_learn_progress WHERE card_id = 10");
                 ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(0, rs.getInt(1), "Xóa card kéo theo xóa card_learn_progress");
            }
        }
    }

    @Test
    void editCardAndSuspendPreserveStarredAndBatchStarUpdatesWork() {
        Deck deck = deckService.createDeck(
                "JLPT N5 Core", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, "Core"
        );
        Card card1 = cardService.createCard(
                deck.id(), CardType.VOCABULARY, "図書館", "としょかん", "thư viện",
                "noun", ProficiencyLevel.JLPT_N5, null, "Ghi chú cũ", List.of(), List.of()
        );
        Card card2 = cardService.createCard(
                deck.id(), CardType.VOCABULARY, "病院", "びょういん", "bệnh viện",
                "noun", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of()
        );

        assertFalse(card1.starred());
        assertTrue(cardService.setStarred(card1.id(), true));
        assertTrue(cardService.getCard(card1.id()).orElseThrow().starred());

        // Chỉnh sửa toàn bộ nội dung thẻ đã đánh dấu sao tuyệt đối không được làm mất cờ starred
        Card edited = cardService.editCard(
                card1.id(),
                CardType.VOCABULARY,
                "図書館 (sửa)",
                "としょかん",
                "thư viện thành phố",
                "noun",
                ProficiencyLevel.JLPT_N4,
                "{\"note\":\"updated\"}",
                "Ghi chú mới"
        );
        assertTrue(edited.starred(), "CardService.editCard phải giữ nguyên starred = true");
        assertTrue(cardService.getCard(card1.id()).orElseThrow().starred());

        // Tạm ngưng và kích hoạt lại thẻ cũng giữ nguyên cờ starred
        assertTrue(cardService.suspendCard(card1.id()));
        assertTrue(cardService.getCard(card1.id()).orElseThrow().starred());
        assertTrue(cardService.unsuspendCard(card1.id()));
        assertTrue(cardService.getCard(card1.id()).orElseThrow().starred());

        // Hàm trợ giúp withStarred và SqliteCardRepository.update phải lưu đúng cờ starred mới
        Card unstarredCopy = edited.withStarred(false);
        assertFalse(unstarredCopy.starred());
        assertEquals(edited.term(), unstarredCopy.term());
        cardRepository.update(unstarredCopy);
        assertFalse(cardService.getCard(card1.id()).orElseThrow().starred());

        // Cập nhật hàng loạt setStarredBatch bỏ qua giá trị null, trùng lặp và mã không tồn tại
        int updatedCount = cardService.setStarredBatch(
                Arrays.asList(card1.id(), card2.id(), card1.id(), null, 99999L),
                true
        );
        assertEquals(2, updatedCount);
        assertEquals(2, cardService.searchCards(deck.id(), null, null, null, true).size());
        assertEquals(0, cardService.searchCards(deck.id(), null, null, null, false).size());

        assertEquals(1, cardService.setStarredBatch(List.of(card2.id()), false));
        assertEquals(1, cardService.searchCards(deck.id(), null, null, null, true).size());
        assertEquals(card1.id(), cardService.searchCards(deck.id(), null, null, null, true).getFirst().id());
        assertEquals(0, cardService.setStarredBatch(List.of(), true));
    }

    @Test
    void duplicateDeckPreservesStarredWithFreshNewStatesAndEmptyLearnProgress() {
        Deck sourceDeck = deckService.createDeck(
                "Source Deck", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, "Desc"
        );
        Card starredCard = cardService.createCard(
                sourceDeck.id(), CardType.VOCABULARY, "猫", "ねこ", "mèo",
                "noun", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of()
        );
        Card normalCard = cardService.createCard(
                sourceDeck.id(), CardType.VOCABULARY, "犬", "いぬ", "chó",
                "noun", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of()
        );
        cardService.setStarred(starredCard.id(), true);
        cardLearnProgressRepository.upsert(new CardLearnProgress(
                starredCard.id(), CardLearnProgress.STAGE_MASTERED, 2, 2, 2, BASE_TIME, BASE_TIME
        ));

        Deck duplicated = deckRepository.duplicateWithCards(sourceDeck.id(), "Duplicated Deck", BASE_TIME.plusSeconds(60));
        List<Card> copiedCards = cardRepository.findByDeckId(duplicated.id());
        assertEquals(2, copiedCards.size());

        Card copiedStarred = copiedCards.stream().filter(c -> "猫".equals(c.term())).findFirst().orElseThrow();
        Card copiedNormal = copiedCards.stream().filter(c -> "犬".equals(c.term())).findFirst().orElseThrow();

        assertTrue(copiedStarred.starred(), "Nhân bản bộ thẻ phải giữ nguyên cờ starred = true");
        assertFalse(copiedNormal.starred(), "Nhân bản bộ thẻ phải giữ nguyên cờ starred = false");

        // Bộ thẻ nhân bản có trạng thái FSRS NEW với due_at = NULL và tiến độ Learn trống
        Map<Long, ReviewState> duplicatedStates = reviewStateRepository.findByDeckId(duplicated.id());
        assertEquals(2, duplicatedStates.size());
        assertEquals(CardState.NEW, duplicatedStates.get(copiedStarred.id()).state());
        assertNull(duplicatedStates.get(copiedStarred.id()).dueAt());
        assertTrue(cardLearnProgressRepository.findByDeckId(duplicated.id()).isEmpty());
    }

    @Test
    void jsonExportImportRoundTripLegacyFallbackAndOverwriteStarredPreservation() throws IOException {
        Deck sourceDeck = deckService.createDeck(
                "Export Starred Deck", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, "Desc"
        );
        Card starredCard = cardService.createCard(
                sourceDeck.id(), CardType.VOCABULARY, "水", "みず", "nước",
                "noun", ProficiencyLevel.JLPT_N5, null, "Quan trọng", List.of(), List.of()
        );
        Card unstarredCard = cardService.createCard(
                sourceDeck.id(), CardType.VOCABULARY, "火", "ひ", "lửa",
                "noun", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of()
        );
        cardService.setStarred(starredCard.id(), true);
        Card persistedStarred = cardService.getCard(starredCard.id()).orElseThrow();
        Card persistedUnstarred = cardService.getCard(unstarredCard.id()).orElseThrow();

        DeckJsonExporter exporter = new DeckJsonExporter(FIXED_CLOCK);
        DeckSettings settings = deckRepository.findSettingsByDeckId(sourceDeck.id()).orElseThrow();
        String exportedJson = exporter.exportDeckToString(
                sourceDeck,
                settings,
                List.of(
                        ExportCardBundle.ofSingleCard(persistedStarred),
                        ExportCardBundle.ofSingleCard(persistedUnstarred)
                )
        );

        // Kiểm tra Jackson giải tuần tự hóa chuẩn DeckExportPackage.Root cho cả JSON mới và JSON v1.0 cũ
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        DeckExportPackage.Root parsedRoot = mapper.readValue(exportedJson, DeckExportPackage.Root.class);
        assertEquals(Boolean.TRUE, parsedRoot.cards().get(0).starred());
        assertEquals(Boolean.FALSE, parsedRoot.cards().get(1).starred());

        String legacyJsonWithoutStarred = """
                {
                  "schema_version": "1.0",
                  "deck": {
                    "title": "Legacy V1 Deck",
                    "target_language": "JA",
                    "definition_language": "vi",
                    "level": "N5"
                  },
                  "cards": [
                    { "term": "水", "reading": "みず", "meaning": "nước tinh khiết", "notes": "Ghi đè mới" },
                    { "term": "火", "reading": "ひ", "meaning": "ngọn lửa", "starred": true }
                  ]
                }
                """;
        DeckExportPackage.Root legacyRoot = mapper.readValue(legacyJsonWithoutStarred, DeckExportPackage.Root.class);
        assertNull(legacyRoot.cards().get(0).starred(), "JSON v1.0 cũ thiếu starred phải giải ra null");
        assertEquals(Boolean.TRUE, legacyRoot.cards().get(1).starred());

        // Nhập vòng khép kín JSON vừa xuất vào bộ thẻ mới phải bảo toàn đúng trạng thái starred
        DeckJsonImporter jsonImporter = new DeckJsonImporter(FIXED_CLOCK);
        AtomicDeckImporter atomicImporter = new AtomicDeckImporter(connectionManager, FIXED_CLOCK);

        ImportPreviewReport roundTripPreview = jsonImporter.generatePreviewFromString(exportedJson, Set.of());
        assertTrue(roundTripPreview.items().get(0).card().starred());
        assertFalse(roundTripPreview.items().get(1).card().starred());

        ImportResult imported = atomicImporter.executeImport(roundTripPreview, null, DuplicateStrategy.SKIP);
        List<Card> importedCards = cardRepository.findByDeckId(imported.targetDeckId());
        assertEquals(2, importedCards.size());
        assertTrue(importedCards.stream().filter(c -> "水".equals(c.term())).findFirst().orElseThrow().starred());
        assertFalse(importedCards.stream().filter(c -> "火".equals(c.term())).findFirst().orElseThrow().starred());

        // Nhập ghi đè (OVERWRITE) từ JSON cũ thiếu starred vào bộ thẻ đích phải GIỮ NGUYÊN starred = 1 của '水'
        // và nâng starred lên 1 cho '火' khi dữ liệu nhập có starred = true
        ImportPreviewReport overwritePreview = jsonImporter.generatePreviewFromString(
                legacyJsonWithoutStarred,
                Set.of("水", "火")
        );
        assertFalse(overwritePreview.items().get(0).card().starred());
        assertTrue(overwritePreview.items().get(1).card().starred());

        ImportResult overwriteResult = atomicImporter.executeImport(
                overwritePreview,
                imported.targetDeckId(),
                DuplicateStrategy.OVERWRITE
        );
        assertEquals(2, overwriteResult.importedCount());

        List<Card> afterOverwrite = cardRepository.findByDeckId(imported.targetDeckId());
        Card waterAfter = afterOverwrite.stream().filter(c -> "水".equals(c.term())).findFirst().orElseThrow();
        Card fireAfter = afterOverwrite.stream().filter(c -> "火".equals(c.term())).findFirst().orElseThrow();
        assertEquals("nước tinh khiết", waterAfter.meaning());
        assertTrue(waterAfter.starred(), "OVERWRITE không được làm mất cờ starred = 1 đã có");
        assertEquals("ngọn lửa", fireAfter.meaning());
        assertTrue(fireAfter.starred(), "OVERWRITE phải bật starred = 1 khi dữ liệu nhập đánh dấu sao");
    }

    @Test
    void batchReadQueriesLoadMeaningsExamplesAndReviewStatesScopedByDeck() {
        Deck deck1 = deckService.createDeck(
                "Deck One", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, "D1"
        );
        Deck deck2 = deckService.createDeck(
                "Deck Two", TargetLanguage.EN, DefinitionLanguage.VI, ProficiencyLevel.CEFR_B1, "D2"
        );

        Card d1Card1 = cardService.createCard(
                deck1.id(), CardType.VOCABULARY, "食べる", "たべる", "ăn", "verb", ProficiencyLevel.JLPT_N5, null, null,
                List.of(
                        new CardMeaning(null, null, DefinitionLanguage.EN, "consume", 2),
                        new CardMeaning(null, null, DefinitionLanguage.EN, "eat", 1)
                ),
                List.of(
                        new CardExample(null, null, "パンを食べる。", "Ăn bánh mì.", DefinitionLanguage.VI, 2),
                        new CardExample(null, null, "ご飯を食べる。", "Ăn cơm.", DefinitionLanguage.VI, 1)
                )
        );
        Card d1Card2NoSubs = cardService.createCard(
                deck1.id(), CardType.VOCABULARY, "飲む", "のむ", "uống", "verb", ProficiencyLevel.JLPT_N5, null, null,
                List.of(), List.of()
        );
        Card d2Card = cardService.createCard(
                deck2.id(), CardType.VOCABULARY, "apple", "/ˈæp.əl/", "quả táo", "noun", ProficiencyLevel.CEFR_A1, null, null,
                List.of(new CardMeaning(null, null, DefinitionLanguage.EN, "fruit", 1)),
                List.of(new CardExample(null, null, "I eat an apple.", "Tôi ăn táo.", DefinitionLanguage.VI, 1))
        );

        // Cập nhật trạng thái FSRS của d1Card1 sang REVIEW để kiểm tra map trả về chính xác
        ReviewState updatedState = new ReviewState(
                d1Card1.id(), CardState.REVIEW, 25.0, 4.1, null, BASE_TIME.plusSeconds(86400),
                BASE_TIME, 25.0, 7.0, 4, 0, BASE_TIME
        );
        reviewStateRepository.save(updatedState);

        Map<Long, List<CardMeaning>> meaningsByDeck1 = cardRepository.findMeaningsByDeckId(deck1.id());
        assertEquals(1, meaningsByDeck1.size());
        assertFalse(meaningsByDeck1.containsKey(d1Card2NoSubs.id()));
        assertFalse(meaningsByDeck1.containsKey(d2Card.id()));
        List<CardMeaning> c1Meanings = meaningsByDeck1.get(d1Card1.id());
        assertEquals(List.of("eat", "consume"), c1Meanings.stream().map(CardMeaning::meaning).toList());

        Map<Long, List<CardExample>> examplesByDeck1 = cardRepository.findExamplesByDeckId(deck1.id());
        assertEquals(1, examplesByDeck1.size());
        assertFalse(examplesByDeck1.containsKey(d1Card2NoSubs.id()));
        assertFalse(examplesByDeck1.containsKey(d2Card.id()));
        List<CardExample> c1Examples = examplesByDeck1.get(d1Card1.id());
        assertEquals(List.of("ご飯を食べる。", "パンを食べる。"), c1Examples.stream().map(CardExample::sentence).toList());

        Map<Long, ReviewState> statesByDeck1 = reviewStateRepository.findByDeckId(deck1.id());
        assertEquals(2, statesByDeck1.size());
        assertFalse(statesByDeck1.containsKey(d2Card.id()));
        assertEquals(CardState.REVIEW, statesByDeck1.get(d1Card1.id()).state());
        assertEquals(25.0, statesByDeck1.get(d1Card1.id()).stability());
        assertEquals(CardState.NEW, statesByDeck1.get(d1Card2NoSubs.id()).state());
    }

    @Test
    void practiceSessionRepositorySupportsNullDeckLanguageIsolationDateRangesAndMatchBest() {
        Deck jaDeck = deckService.createDeck(
                "JA Deck", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, "JA"
        );
        Deck enDeck = deckService.createDeck(
                "EN Deck", TargetLanguage.EN, DefinitionLanguage.VI, ProficiencyLevel.CEFR_B1, "EN"
        );

        PracticeSession jaAllDecksFlashcard = practiceSessionRepository.save(new PracticeSession(
                null,
                null,
                TargetLanguage.JA,
                PracticeSession.MODE_FREE_FLASHCARD,
                PracticeSession.SCOPE_ALL_ACTIVE,
                PracticeSession.DIRECTION_TERM_TO_MEANING,
                15,
                12,
                80.0,
                45000L,
                Instant.parse("2026-12-20T08:00:00Z"),
                Instant.parse("2026-12-20T08:00:45Z")
        ));
        PracticeSession jaMatchSlow = practiceSessionRepository.save(new PracticeSession(
                null,
                jaDeck.id(),
                TargetLanguage.JA,
                PracticeSession.MODE_MATCH,
                PracticeSession.SCOPE_ALL_ACTIVE,
                PracticeSession.DIRECTION_TERM_TO_READING,
                6,
                6,
                100.0,
                18500L,
                Instant.parse("2026-12-20T09:00:00Z"),
                Instant.parse("2026-12-20T09:00:18Z")
        ));
        PracticeSession jaMatchFast = practiceSessionRepository.save(new PracticeSession(
                null,
                jaDeck.id(),
                TargetLanguage.JA,
                PracticeSession.MODE_MATCH,
                PracticeSession.SCOPE_ALL_ACTIVE,
                PracticeSession.DIRECTION_TERM_TO_MEANING,
                6,
                6,
                100.0,
                11200L,
                Instant.parse("2026-12-20T10:00:00Z"),
                Instant.parse("2026-12-20T10:00:11Z")
        ));
        PracticeSession jaTest = practiceSessionRepository.save(new PracticeSession(
                null,
                jaDeck.id(),
                TargetLanguage.JA,
                PracticeSession.MODE_TEST,
                PracticeSession.SCOPE_STARRED_ONLY,
                PracticeSession.DIRECTION_AUDIO_TO_TERM,
                10,
                9,
                90.0,
                5000L,
                Instant.parse("2026-12-21T08:00:00Z"),
                Instant.parse("2026-12-21T08:05:00Z")
        ));
        PracticeSession enLearn = practiceSessionRepository.save(new PracticeSession(
                null,
                enDeck.id(),
                TargetLanguage.EN,
                PracticeSession.MODE_LEARN,
                PracticeSession.SCOPE_UNMASTERED_ONLY,
                PracticeSession.DIRECTION_MEANING_TO_TERM,
                7,
                7,
                100.0,
                60000L,
                Instant.parse("2026-12-20T09:30:00Z"),
                Instant.parse("2026-12-20T09:31:00Z")
        ));

        assertNotNull(jaAllDecksFlashcard.id());
        assertNull(practiceSessionRepository.findById(jaAllDecksFlashcard.id()).orElseThrow().deckId());

        // Lọc gần nhất theo ngôn ngữ phải bao gồm cả phiên All-Decks (deck_id IS NULL) của đúng ngôn ngữ
        List<PracticeSession> recentJa = practiceSessionRepository.findRecentByLanguage(TargetLanguage.JA, 10);
        assertEquals(4, recentJa.size());
        assertEquals(jaTest.id(), recentJa.get(0).id());
        assertEquals(jaAllDecksFlashcard.id(), recentJa.get(3).id());

        List<PracticeSession> recentEn = practiceSessionRepository.findRecentByLanguage(TargetLanguage.EN, 10);
        assertEquals(1, recentEn.size());
        assertEquals(enLearn.id(), recentEn.getFirst().id());

        assertEquals(5, practiceSessionRepository.findRecentByLanguage(null, 10).size());
        assertTrue(practiceSessionRepository.findRecentByLanguage(TargetLanguage.JA, 0).isEmpty());

        // Lọc theo khoảng thời gian started_at và completed_at tách biệt tuyệt đối JA và EN
        Instant dayStart = Instant.parse("2026-12-20T00:00:00Z");
        Instant dayEndExclusive = Instant.parse("2026-12-21T00:00:00Z");
        List<PracticeSession> startedJaDay1 = practiceSessionRepository.findStartedBetweenByLanguage(
                TargetLanguage.JA, dayStart, dayEndExclusive
        );
        assertEquals(3, startedJaDay1.size());
        assertEquals(jaAllDecksFlashcard.id(), startedJaDay1.get(0).id());
        assertEquals(jaMatchSlow.id(), startedJaDay1.get(1).id());
        assertEquals(jaMatchFast.id(), startedJaDay1.get(2).id());

        List<PracticeSession> completedEnDay1 = practiceSessionRepository.findCompletedBetweenByLanguage(
                TargetLanguage.EN, dayStart, dayEndExclusive
        );
        assertEquals(1, completedEnDay1.size());
        assertEquals(enLearn.id(), completedEnDay1.getFirst().id());

        // Kỷ lục Match chỉ tính study_mode = 'MATCH' của đúng bộ thẻ (bỏ qua jaTest 5000ms)
        assertEquals(Optional.of(11200L), practiceSessionRepository.findBestMatchDurationMs(jaDeck.id()));
        assertEquals(List.of(11200L, 18500L), practiceSessionRepository.findTopMatchDurations(jaDeck.id(), 5));
        assertTrue(practiceSessionRepository.findBestMatchDurationMs(enDeck.id()).isEmpty());
        assertTrue(practiceSessionRepository.findTopMatchDurations(jaDeck.id(), 0).isEmpty());

        assertEquals(3, practiceSessionRepository.findByDeckId(jaDeck.id()).size());
        assertTrue(practiceSessionRepository.deleteById(jaMatchSlow.id()));
        assertTrue(practiceSessionRepository.findById(jaMatchSlow.id()).isEmpty());
    }

    @Test
    void cardLearnProgressRepositorySupportsUpsertDeckQueryAndResetIsolation() {
        Deck deckA = deckService.createDeck(
                "Learn Deck A", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, "A"
        );
        Deck deckB = deckService.createDeck(
                "Learn Deck B", TargetLanguage.EN, DefinitionLanguage.VI, ProficiencyLevel.CEFR_A2, "B"
        );
        Card cardA1 = cardService.createCard(
                deckA.id(), CardType.VOCABULARY, "学校", "がっこう", "trường học", "noun", null, null, null, List.of(), List.of()
        );
        Card cardA2 = cardService.createCard(
                deckA.id(), CardType.VOCABULARY, "先生", "せんせい", "giáo viên", "noun", null, null, null, List.of(), List.of()
        );
        Card cardB1 = cardService.createCard(
                deckB.id(), CardType.VOCABULARY, "morning", "/ˈmɔːr.nɪŋ/", "buổi sáng", "noun", null, null, null, List.of(), List.of()
        );

        assertTrue(cardLearnProgressRepository.findByCardId(cardA1.id()).isEmpty());

        CardLearnProgress stage1 = new CardLearnProgress(
                cardA1.id(), CardLearnProgress.STAGE_FAMILIAR, 1, 1, 1, BASE_TIME, BASE_TIME
        );
        cardLearnProgressRepository.upsert(stage1);
        assertEquals(stage1, cardLearnProgressRepository.findByCardId(cardA1.id()).orElseThrow());

        // Cập nhật đè tiến độ của cùng một thẻ lên giai đoạn 2 không tạo bản ghi trùng
        Instant later = BASE_TIME.plusSeconds(120);
        CardLearnProgress stage2 = new CardLearnProgress(
                cardA1.id(), CardLearnProgress.STAGE_MASTERED, 2, 2, 2, later, later
        );
        cardLearnProgressRepository.upsert(stage2);
        assertEquals(stage2, cardLearnProgressRepository.findByCardId(cardA1.id()).orElseThrow());

        cardLearnProgressRepository.upsert(CardLearnProgress.initial(cardA2.id(), BASE_TIME));
        cardLearnProgressRepository.upsert(new CardLearnProgress(
                cardB1.id(), CardLearnProgress.STAGE_FAMILIAR, 1, 2, 1, later, later
        ));

        Map<Long, CardLearnProgress> deckAProgress = cardLearnProgressRepository.findByDeckId(deckA.id());
        assertEquals(2, deckAProgress.size());
        assertEquals(CardLearnProgress.STAGE_MASTERED, deckAProgress.get(cardA1.id()).stage());
        assertEquals(CardLearnProgress.STAGE_UNSEEN, deckAProgress.get(cardA2.id()).stage());
        assertNull(deckAProgress.get(cardA2.id()).lastPracticedAt());
        assertFalse(deckAProgress.containsKey(cardB1.id()));

        // Đặt lại tiến độ của deckA chỉ xóa thẻ thuộc deckA, giữ nguyên deckB
        int resetCount = cardLearnProgressRepository.resetByDeckId(deckA.id());
        assertEquals(2, resetCount);
        assertTrue(cardLearnProgressRepository.findByDeckId(deckA.id()).isEmpty());
        assertEquals(1, cardLearnProgressRepository.findByDeckId(deckB.id()).size());

        assertTrue(cardLearnProgressRepository.deleteByCardId(cardB1.id()));
        assertTrue(cardLearnProgressRepository.findByCardId(cardB1.id()).isEmpty());
    }

    @Test
    void applicationContainerWiresNewPracticeRepositories() throws SQLException {
        Path containerDb = tempDir.resolve("container-v12.db");
        AppDataPathResolver resolver = new AppDataPathResolver("Linux", tempDir.toString(), null);
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(containerDb, resolver, FIXED_CLOCK)) {
            assertNotNull(container.getPracticeSessionRepository());
            assertNotNull(container.getCardLearnProgressRepository());
            assertTrue(container.getPracticeSessionRepository().findRecentByLanguage(TargetLanguage.JA, 5).isEmpty());
        }
    }
}
