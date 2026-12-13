package com.senkoje.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.app.ApplicationContainer;
import com.senkoje.application.dto.DashboardSummary;
import com.senkoje.application.dto.StudySessionSnapshot;
import com.senkoje.application.service.KanjiLookupService;
import com.senkoje.domain.model.Card;
import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.DeckSettings;
import com.senkoje.domain.model.DefinitionLanguage;
import com.senkoje.domain.model.KanjiDataSource;
import com.senkoje.domain.model.KanjiInfo;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.ReviewRating;
import com.senkoje.domain.model.ReviewState;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.infrastructure.backup.BackupMetadata;
import com.senkoje.infrastructure.config.AppDataPathResolver;
import com.senkoje.infrastructure.exporter.ExportCardBundle;
import com.senkoje.infrastructure.kanji.OnlineKanjiApiClient;
import com.senkoje.infrastructure.nlp.JapaneseToken;
import com.senkoje.persistence.migration.DatabaseMigrator;
import com.senkoje.persistence.sqlite.SqliteConnectionManager;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Kiểm thử tích hợp đầu cuối ngoại tuyến xác nhận đầy đủ các tiêu chí hoàn thành (Definition of Done):
 * cài đặt mới, luồng học FSRS-6 bền vững qua khởi động lại, NLP ngoại tuyến, nhập xuất, sao lưu,
 * nâng cấp an toàn từ lược đồ cũ và không có lời gọi mạng trong mã nguồn ứng dụng.
 */
class OfflineEndToEndReleaseVerificationTest {

    private static final Clock FIXED_CLOCK = Clock.fixed(
            Instant.parse("2026-12-12T06:00:00Z"),
            ZoneId.of("Asia/Ho_Chi_Minh")
    );

    private static final Pattern FORBIDDEN_NETWORK_IMPORT = Pattern.compile(
            "^\\s*import\\s+(java\\.net\\.http\\.|java\\.net\\.HttpURLConnection|java\\.net\\.Socket|java\\.net\\.ServerSocket|javax\\.net\\.ssl\\.)",
            Pattern.MULTILINE
    );

    @TempDir
    Path tempDir;

    @Test
    void freshInstallOfflineWorkflowPersistsAcrossApplicationRestart() throws Exception {
        Path dbPath = tempDir.resolve("fresh-install").resolve("senkoje.db");
        AppDataPathResolver resolver = new AppDataPathResolver("Windows 11", tempDir.toString(), tempDir.toString());

        long deckId;
        long cardId;
        Instant expectedDue;

        // Phiên 1: Khởi chạy cài mới, tạo bộ thẻ, thêm thẻ, ôn tập FSRS-6, xuất dữ liệu và sao lưu
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(dbPath, resolver, FIXED_CLOCK)) {
            Deck deck = container.getDeckService().createDeck(
                    "Offline Verification Deck",
                    TargetLanguage.JA,
                    DefinitionLanguage.VI,
                    ProficiencyLevel.JLPT_N5,
                    "End-to-end offline test"
            );
            deckId = deck.id();

            Card card = container.getCardService().createCard(
                    deckId,
                    CardType.VOCABULARY,
                    "勉強",
                    "べんきょう",
                    "học tập",
                    "noun",
                    ProficiencyLevel.JLPT_N5,
                    null,
                    "Offline study test",
                    List.of(),
                    List.of()
            );
            cardId = card.id();

            StudySessionSnapshot session = container.getStudySessionService().startSession(deckId);
            assertNotNull(session.currentCard());
            container.getStudySessionService().submitCurrentCardReview(
                    session.session().id(),
                    cardId,
                    session.presentationSeq(),
                    ReviewRating.EASY
            );

            ReviewState state = container.getReviewStateRepository().findByCardId(cardId).orElseThrow();
            assertEquals(1, state.repetitions());
            expectedDue = state.dueAt();
            assertNotNull(expectedDue);

            // Kiểm tra Kuromoji NLP ngoại tuyến
            List<JapaneseToken> tokens = container.getJapaneseTokenizerService().tokenize("日本語を勉強します");
            assertFalse(tokens.isEmpty());

            // Kiểm tra xuất JSON và sao lưu SQLite trực tuyến ngoại tuyến
            DeckSettings settings = container.getDeckService().getDeckSettings(deckId).orElseThrow();
            Path exportJson = tempDir.resolve("offline-export.json");
            container.getDeckJsonExporter().exportDeck(
                    deck,
                    settings,
                    List.of(new ExportCardBundle(card, List.of(), List.of())),
                    exportJson
            );
            assertTrue(Files.exists(exportJson));

            Path backupPath = tempDir.resolve("offline-backup.db");
            BackupMetadata backupMetadata = container.getSqliteBackupService().createBackup(backupPath);
            assertEquals(1, backupMetadata.deckCount());
            assertEquals(1, backupMetadata.cardCount());
        }

        // Phiên 2: Khởi động lại ApplicationContainer trên cùng tệp SQLite và xác minh dữ liệu bền vững
        try (ApplicationContainer restarted = ApplicationContainer.createForDatabase(dbPath, resolver, FIXED_CLOCK)) {
            Deck reloadedDeck = restarted.getDeckService().getDeck(deckId).orElseThrow();
            assertEquals("Offline Verification Deck", reloadedDeck.title());

            ReviewState reloadedState = restarted.getReviewStateRepository().findByCardId(cardId).orElseThrow();
            assertEquals(1, reloadedState.repetitions());
            assertEquals(expectedDue, reloadedState.dueAt());
            assertEquals(1, restarted.getReviewLogRepository().findByCardId(cardId).size());

            DashboardSummary summary = restarted.getAnalyticsService().getDashboardSummary();
            assertEquals(1, summary.totalDecks());
            assertEquals(1, summary.totalCards());
            assertEquals(1, summary.reviewsCompletedToday());
        }
    }

    @Test
    void upgradePathFromV1ThroughApplicationContainerPreservesLegacyDataAndCreatesSafetyBackup() throws Exception {
        Path appDir = tempDir.resolve("upgrade-install");
        Path dbPath = appDir.resolve("senkoje.db");
        Files.createDirectories(appDir);
        SqliteConnectionManager manager = new SqliteConnectionManager(dbPath);

        // Mô phỏng cơ sở dữ liệu người dùng từ phiên bản lược đồ V1 cũ
        Flyway.configure()
                .dataSource(manager.getJdbcUrl(), null, null)
                .locations(DatabaseMigrator.DEFAULT_MIGRATION_LOCATION)
                .target("1")
                .load()
                .migrate();

        String now = "2026-12-12T05:00:00Z";
        try (Connection connection = manager.openConnection();
             PreparedStatement stmt = connection.prepareStatement(
                     "INSERT INTO decks (title, target_language, definition_language, level, description, created_at, updated_at) "
                             + "VALUES ('Legacy Deck V1', 'JA', 'vi', 'JLPT_N5', 'Pre-upgrade', ?, ?)",
                     Statement.RETURN_GENERATED_KEYS
             )) {
            stmt.setString(1, now);
            stmt.setString(2, now);
            stmt.executeUpdate();
            try (ResultSet keys = stmt.getGeneratedKeys()) {
                assertTrue(keys.next());
            }
        }

        AppDataPathResolver resolver = new AppDataPathResolver("Linux", appDir.toString(), appDir.toString());
        try (ApplicationContainer upgraded = ApplicationContainer.createForDatabase(dbPath, resolver, FIXED_CLOCK)) {
            List<Deck> decks = upgraded.getDeckService().listAllDecks();
            assertEquals(1, decks.size());
            assertEquals("Legacy Deck V1", decks.getFirst().title());
        }

        // Xác minh bản sao lưu an toàn trước nâng cấp đã được tạo trong thư mục backups/
        Path backupsDir = appDir.resolve(DatabaseMigrator.SAFETY_BACKUP_DIR_NAME);
        assertTrue(Files.isDirectory(backupsDir));
        try (Stream<Path> backupFiles = Files.list(backupsDir)) {
            List<Path> createdBackups = backupFiles
                    .filter(p -> p.getFileName().toString().startsWith("senkoje-pre-upgrade-"))
                    .toList();
            assertEquals(1, createdBackups.size());
        }
    }

    @Test
    void productionSourceRestrictsNetworkImportsToOptInKanjiClientOnly() throws IOException {
        Path mainSourceRoot = Path.of("src", "main", "java");
        assertTrue(Files.isDirectory(mainSourceRoot));

        try (Stream<Path> javaFiles = Files.walk(mainSourceRoot)) {
            List<Path> files = javaFiles.filter(path -> path.toString().endsWith(".java")).toList();
            assertFalse(files.isEmpty());
            for (Path file : files) {
                String normalizedPath = file.toString().replace('\\', '/');
                if (normalizedPath.endsWith("com/senkoje/infrastructure/kanji/OnlineKanjiApiClient.java")
                        || normalizedPath.endsWith("com/senkoje/infrastructure/dictionary/OnlineDictionaryApiClient.java")) {
                    // Chỉ hai trình khách tùy chọn (opt-in) trong tầng infrastructure được phép dùng java.net.http
                    continue;
                }
                String content = Files.readString(file, StandardCharsets.UTF_8);
                assertFalse(
                        FORBIDDEN_NETWORK_IMPORT.matcher(content).find(),
                        "Forbidden network client/socket import found in " + file
                );
            }
        }
    }

    @Test
    void onlineKanjiLookupRemainsDisabledByDefaultAndMakesZeroNetworkCalls() throws Exception {
        Path dbPath = tempDir.resolve("offline-kanji-guard.db");
        AppDataPathResolver resolver = new AppDataPathResolver("Windows 11", tempDir.toString(), tempDir.toString());

        try (ApplicationContainer container = ApplicationContainer.createForDatabase(dbPath, resolver, FIXED_CLOCK)) {
            assertFalse(container.getAppSettingsService().isOnlineKanjiLookupEnabled());
            assertFalse(container.getAppSettingsService().isOnlineDictionaryLookupEnabled());
            assertFalse(container.getDictionaryLookupService().isOnlineLookupEnabled());

            AtomicInteger networkCalls = new AtomicInteger(0);
            OnlineKanjiApiClient guardedClient = new OnlineKanjiApiClient(FIXED_CLOCK) {
                @Override
                public Optional<KanjiInfo> fetchKanji(String kanjiChar) {
                    networkCalls.incrementAndGet();
                    throw new AssertionError("Network call must never occur when onlineKanjiLookupEnabled is false");
                }
            };

            KanjiLookupService guardedService = new KanjiLookupService(
                    container.getKanjiCacheRepository(),
                    container.getOfflineKanjiDatasetService(),
                    guardedClient,
                    container.getAppSettingsService(),
                    FIXED_CLOCK
            );

            // Chữ Jouyou Kanji giải quyết tức thì từ dữ liệu ngoại tuyến mà không gọi mạng
            KanjiInfo water = guardedService.lookup("水").orElseThrow();
            assertEquals(KanjiDataSource.OFFLINE_DATASET, water.source());

            // Chữ hiếm ngoài tập Jouyou và thao tác làm mới cũng không bao giờ gọi mạng khi tùy chọn đang tắt
            assertTrue(guardedService.lookup("譛").isEmpty());
            assertEquals(KanjiDataSource.OFFLINE_DATASET, guardedService.refreshOnline("水").orElseThrow().source());
            assertEquals(0, networkCalls.get());
        }
    }
}
