package com.senkoje.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.app.ApplicationContainer;
import com.senkoje.application.dto.DashboardSummary;
import com.senkoje.application.dto.StudySessionSnapshot;
import com.senkoje.application.dto.TtsPreferences;
import com.senkoje.domain.model.Card;
import com.senkoje.domain.model.CardState;
import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.DefinitionLanguage;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.ReviewLog;
import com.senkoje.domain.model.ReviewRating;
import com.senkoje.domain.model.ReviewState;
import com.senkoje.domain.model.StudySession;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.infrastructure.config.AppDataPathResolver;
import com.senkoje.infrastructure.importer.AtomicDeckImporter;
import com.senkoje.infrastructure.importer.DeckJsonImporter;
import com.senkoje.infrastructure.importer.DuplicateStrategy;
import com.senkoje.infrastructure.importer.ImportPreviewReport;
import com.senkoje.infrastructure.importer.ImportResult;
import com.senkoje.infrastructure.tts.ProcessExecutionResult;
import com.senkoje.infrastructure.tts.ProcessRunner;
import com.senkoje.infrastructure.tts.SystemTtsProvider;
import com.senkoje.infrastructure.tts.TtsManager;
import com.senkoje.infrastructure.tts.TtsVoice;
import com.senkoje.infrastructure.tts.UnsupportedTtsProvider;
import com.senkoje.persistence.migration.DatabaseMigrator;
import com.senkoje.persistence.repository.SqliteAppSettingRepository;
import com.senkoje.persistence.sqlite.SqliteConnectionManager;
import com.senkoje.presentation.controller.SettingsController;
import com.senkoje.presentation.controller.SettingsController.VoiceOption;
import com.senkoje.presentation.controller.StudyWorkspaceController;
import com.senkoje.presentation.i18n.LocalizationManager;
import com.senkoje.presentation.theme.ThemeManager;
import com.senkoje.presentation.util.BackgroundTaskExecutor;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ToggleButton;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Bộ kiểm thử hồi quy cho Tác vụ 12.1 xác minh toàn bộ 5 bản sửa nền tảng:
 * due_at = NULL cho thẻ NEW nhập vào và loại trừ NEW trong findDueByDeckId,
 * cô lập ngôn ngữ phiên học Toàn bộ bộ thẻ, cô lập ngôn ngữ cùng thời lượng cả ngày trong AnalyticsService,
 * PRAGMA busy_timeout = 5000 giữ journal_mode DELETE và bộ nhớ đệm giọng đọc TTS có làm mới trong Cài đặt.
 */
class Task121FoundationFixesTest {

    private static final ZoneId VIETNAM_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    @BeforeAll
    static void initJavaFxToolkit() throws InterruptedException {
        CountDownLatch latch = new CountDownLatch(1);
        try {
            Platform.startup(latch::countDown);
        } catch (IllegalStateException alreadyStarted) {
            latch.countDown();
        }
        assertTrue(latch.await(15, TimeUnit.SECONDS), "JavaFX toolkit failed to start");
    }

    @Test
    void shouldStoreNullDueAtForImportedNewCardsAndExcludeLegacyNewCardsFromFindDue(@TempDir Path tempDir)
            throws Exception {
        Instant now = LocalDate.of(2026, 11, 22).atTime(10, 0).atZone(VIETNAM_ZONE).toInstant();
        Clock fixedClock = Clock.fixed(now, VIETNAM_ZONE);

        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                tempDir.resolve("importer-due-fix.db"), new AppDataPathResolver(), fixedClock)) {
            String json = """
                    {
                      "schema_version": "1.0",
                      "deck": {
                        "title": "Imported JA N5",
                        "target_language": "JA",
                        "definition_language": "vi",
                        "level": "N5"
                      },
                      "cards": [
                        { "term": "水", "reading": "みず", "meaning": "nước" },
                        { "term": "火", "reading": "ひ", "meaning": "lửa" }
                      ]
                    }
                    """;
            DeckJsonImporter jsonImporter = new DeckJsonImporter();
            ImportPreviewReport preview = jsonImporter.generatePreviewFromString(json, Set.of());
            AtomicDeckImporter importer = new AtomicDeckImporter(container.getConnectionManager(), fixedClock);
            ImportResult importResult = importer.executeImport(preview, null, DuplicateStrategy.SKIP);

            assertEquals(2, importResult.importedCount());
            long deckId = importResult.targetDeckId();
            List<Card> cards = container.getCardRepository().findByDeckId(deckId);
            assertEquals(2, cards.size());

            // Mọi thẻ NEW vừa nhập phải có due_at = NULL giống ReviewState.initialNew(...)
            for (Card card : cards) {
                ReviewState state = container.getReviewStateRepository().findByCardId(card.id()).orElseThrow();
                assertEquals(CardState.NEW, state.state());
                assertNull(state.dueAt(), "Imported NEW card must have due_at = NULL");
            }

            assertTrue(
                    container.getReviewStateRepository().findDueByDeckId(deckId, now.plusSeconds(3600)).isEmpty(),
                    "Newly imported NEW cards must not appear in findDueByDeckId"
            );

            // Dashboard không được tính trùng thẻ NEW vừa nhập vào cả cardsDueToday lẫn newCardsAvailable
            DashboardSummary summary = container.getAnalyticsService().getDashboardSummary(now, TargetLanguage.JA);
            assertEquals(0, summary.cardsDueToday());
            assertEquals(2, summary.newCardsAvailable());

            // Mô phỏng dữ liệu cũ có thẻ NEW bị gán due_at trong quá khứ -> findDueByDeckId vẫn phải loại trừ
            long legacyNewCardId = cards.get(0).id();
            long dueLearningCardId = cards.get(1).id();
            try (Connection conn = container.getConnectionManager().openConnection();
                 PreparedStatement ps = conn.prepareStatement(
                         "UPDATE review_states SET due_at = ? WHERE card_id = ?")) {
                ps.setString(1, now.minusSeconds(600).toString());
                ps.setLong(2, legacyNewCardId);
                assertEquals(1, ps.executeUpdate());
            }

            // Chuyển thẻ thứ hai sang trạng thái LEARNING đã đến hạn để đảm bảo thẻ đến hạn thật vẫn được trả về
            container.getReviewStateRepository().save(new ReviewState(
                    dueLearningCardId,
                    CardState.LEARNING,
                    1.5,
                    4.0,
                    0,
                    now.minusSeconds(60),
                    now.minusSeconds(120),
                    0.0,
                    0.0,
                    1,
                    0,
                    now.minusSeconds(120)
            ));

            List<ReviewState> dueStates = container.getReviewStateRepository().findDueByDeckId(deckId, now);
            assertEquals(1, dueStates.size());
            assertEquals(dueLearningCardId, dueStates.getFirst().cardId());
            assertEquals(CardState.LEARNING, dueStates.getFirst().state());
        }
    }

    @Test
    void shouldIsolateAllDecksStudySessionByLanguageAndPreserveLegacyOverload(@TempDir Path tempDir) throws Exception {
        Instant now = LocalDate.of(2026, 11, 22).atTime(10, 0).atZone(VIETNAM_ZONE).toInstant();
        Clock fixedClock = Clock.fixed(now, VIETNAM_ZONE);

        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                tempDir.resolve("study-session-lang-isolation.db"), new AppDataPathResolver(), fixedClock)) {
            Deck jaDeck = container.getDeckService().createDeck(
                    "JA Core", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, null);
            Deck enDeck = container.getDeckService().createDeck(
                    "EN Core", TargetLanguage.EN, DefinitionLanguage.VI, ProficiencyLevel.CEFR_B1, null);

            container.getCardService().createCard(
                    jaDeck.id(), CardType.VOCABULARY, "山", "やま", "núi",
                    "noun", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of());
            container.getCardService().createCard(
                    jaDeck.id(), CardType.VOCABULARY, "川", "かわ", "sông",
                    "noun", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of());
            Card enCard = container.getCardService().createCard(
                    enDeck.id(), CardType.VOCABULARY, "river", "/ˈrɪv.ər/", "dòng sông",
                    "noun", ProficiencyLevel.CEFR_B1, null, null, List.of(), List.of());

            StudySessionService service = container.getStudySessionService();

            // Kiểm tra tương thích ngược cho phương thức 1 tham số và khả năng lọc theo ngôn ngữ cho phương thức 2 tham số
            assertEquals(3, service.countAvailableStudyCards(null));
            assertEquals(2, service.countAvailableStudyCards(null, TargetLanguage.JA));
            assertEquals(1, service.countAvailableStudyCards(null, TargetLanguage.EN));

            StudySessionSnapshot enOnly = service.startSession(null, TargetLanguage.EN);
            assertEquals(1, enOnly.initialQueueSize());
            assertNotNull(enOnly.currentCard());
            assertEquals(TargetLanguage.EN, enOnly.currentCard().deck().targetLanguage());
            assertEquals(enCard.id(), enOnly.currentCard().card().id());
            service.finishSession(enOnly.session().id());

            StudySessionSnapshot jaOnly = service.startSession(null, TargetLanguage.JA);
            assertEquals(2, jaOnly.initialQueueSize());
            assertNotNull(jaOnly.currentCard());
            assertEquals(TargetLanguage.JA, jaOnly.currentCard().deck().targetLanguage());
            service.finishSession(jaOnly.session().id());

            StudySessionSnapshot allLanguages = service.startSession(null);
            assertEquals(3, allLanguages.initialQueueSize());
            service.finishSession(allLanguages.session().id());

            // Kiểm tra StudyWorkspaceController truyền ngôn ngữ đang học (EN) khi khởi chạy phiên Toàn bộ bộ thẻ
            container.getAppSettingsService().setLearningLanguage(TargetLanguage.EN);
            StudyWorkspaceController controller = new StudyWorkspaceController(
                    container.getStudySessionService(),
                    container.getDeckService(),
                    container.getAppSettingsService(),
                    container.getLocalizationManager(),
                    container.getThemeManager(),
                    container.getBackgroundTaskExecutor(),
                    () -> {
                    }
            );

            runOnFxThread(() -> {
                FXMLLoader loader = new FXMLLoader(
                        StudyWorkspaceController.class.getResource("/fxml/study-workspace-view.fxml"));
                loader.setControllerFactory(type -> controller);
                Parent root = loader.load();
                Scene scene = new Scene(root, 1000, 720);
                container.getThemeManager().registerScene(scene);
                controller.startStudyForDeck(null);
                return scene;
            });

            waitUntil(() -> runOnFxThread(() -> controller.getCurrentSnapshot() != null
                    && !controller.getCurrentSnapshot().isCompleted()));

            runOnFxThread(() -> {
                StudySessionSnapshot uiSnapshot = controller.getCurrentSnapshot();
                assertEquals(1, uiSnapshot.initialQueueSize());
                assertEquals(TargetLanguage.EN, uiSnapshot.currentCard().deck().targetLanguage());
                assertEquals(enCard.id(), uiSnapshot.currentCard().card().id());
                controller.handleExitSession();
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> controller.getCurrentSnapshot() != null
                    && controller.getCurrentSnapshot().isCompleted()));
        }
    }

    @Test
    void shouldIsolateAnalyticsByLanguageAndSumFullDayStudyTimeBeyondTenSessions(@TempDir Path tempDir)
            throws Exception {
        Instant today = LocalDate.of(2026, 11, 22).atTime(15, 0).atZone(VIETNAM_ZONE).toInstant();
        Instant yesterday = LocalDate.of(2026, 11, 21).atTime(20, 0).atZone(VIETNAM_ZONE).toInstant();
        Instant todayStart = LocalDate.of(2026, 11, 22).atStartOfDay(VIETNAM_ZONE).toInstant();
        Instant todayEndExclusive = LocalDate.of(2026, 11, 23).atStartOfDay(VIETNAM_ZONE).toInstant();
        Clock fixedClock = Clock.fixed(today, VIETNAM_ZONE);

        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                tempDir.resolve("analytics-isolation.db"), new AppDataPathResolver(), fixedClock)) {
            Deck jaDeck = container.getDeckService().createDeck(
                    "JLPT N5", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, null);
            Deck enDeck = container.getDeckService().createDeck(
                    "English B1", TargetLanguage.EN, DefinitionLanguage.VI, ProficiencyLevel.CEFR_B1, null);

            Card jaCard1 = container.getCardService().createCard(
                    jaDeck.id(), CardType.VOCABULARY, "食べる", "たべる", "ăn",
                    "verb", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of());
            Card jaCard2 = container.getCardService().createCard(
                    jaDeck.id(), CardType.VOCABULARY, "飲む", "のむ", "uống",
                    "verb", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of());
            Card enCard = container.getCardService().createCard(
                    enDeck.id(), CardType.VOCABULARY, "achieve", "/əˈtʃiːv/", "đạt được",
                    "verb", ProficiencyLevel.CEFR_B1, null, null, List.of(), List.of());

            // Tạo 1 phiên JA hôm qua (300 giây) không được cộng vào thời lượng hôm nay
            StudySession jaYesterdaySession = container.getStudySessionRepository().create(
                    new StudySession(null, jaDeck.id(), yesterday.minusSeconds(300), yesterday, 1, 300));
            container.getReviewService().submitReview(
                    jaCard1.id(), ReviewRating.GOOD, jaYesterdaySession.id(), 2000, yesterday);

            // Tạo 11 phiên đơn bộ thẻ JA hôm nay (mỗi phiên 60 giây = 660 giây) vượt quá giới hạn findRecent(10)
            for (int i = 0; i < 11; i++) {
                Instant start = todayStart.plusSeconds(3600L + (i * 300L));
                container.getStudySessionRepository().create(
                        new StudySession(null, jaDeck.id(), start, start.plusSeconds(60), 1, 60));
            }

            // Tạo thêm 1 phiên tổng hợp JA (deck_id = NULL) hôm nay (120 giây) liên kết qua review_logs thẻ JA
            StudySession jaAllDecksSession = container.getStudySessionRepository().create(
                    new StudySession(null, null, today.minusSeconds(120), today, 2, 120));
            container.getReviewService().submitReview(
                    jaCard1.id(), ReviewRating.GOOD, jaAllDecksSession.id(), 1800, today.minusSeconds(60));
            container.getReviewService().submitReview(
                    jaCard2.id(), ReviewRating.GOOD, jaAllDecksSession.id(), 2200, today);

            // Kiểm tra khi EN chưa có lượt ôn hay phiên nào: Dashboard EN không được rò rỉ dữ liệu JA
            DashboardSummary enBeforeActivity = container.getAnalyticsService()
                    .getDashboardSummary(today, TargetLanguage.EN);
            assertEquals(1, enBeforeActivity.totalDecks());
            assertEquals(0, enBeforeActivity.reviewsCompletedToday());
            assertEquals(0, enBeforeActivity.dailyStudyTimeSeconds());
            assertEquals(0, enBeforeActivity.currentStreakDays());
            assertTrue(enBeforeActivity.recentSessions().isEmpty());
            assertEquals(0, enBeforeActivity.heatmapDays().getLast().reviewCount());

            // Ghi nhận 1 phiên EN hôm nay (150 giây) và 1 lượt ôn EN
            StudySession enSession = container.getStudySessionRepository().create(
                    new StudySession(null, enDeck.id(), today.minusSeconds(150), today, 1, 150));
            container.getReviewService().submitReview(
                    enCard.id(), ReviewRating.GOOD, enSession.id(), 1500, today);

            // Xác minh truy vấn kho lưu trữ lọc ngôn ngữ chính xác
            List<ReviewLog> jaLogs = container.getReviewLogRepository().findByReviewedAtBetweenAndLanguage(
                    yesterday.minusSeconds(60), todayEndExclusive.minusNanos(1), TargetLanguage.JA);
            List<ReviewLog> enLogs = container.getReviewLogRepository().findByReviewedAtBetweenAndLanguage(
                    yesterday.minusSeconds(60), todayEndExclusive.minusNanos(1), TargetLanguage.EN);
            assertEquals(3, jaLogs.size());
            assertEquals(1, enLogs.size());

            List<StudySession> enRecent = container.getStudySessionRepository()
                    .findRecentByLanguage(10, TargetLanguage.EN);
            assertEquals(1, enRecent.size());
            assertEquals(enSession.id(), enRecent.getFirst().id());

            List<StudySession> jaRecentAll = container.getStudySessionRepository()
                    .findRecentByLanguage(20, TargetLanguage.JA);
            assertEquals(13, jaRecentAll.size());
            assertTrue(jaRecentAll.stream().anyMatch(s -> s.id().equals(jaAllDecksSession.id())));
            assertFalse(jaRecentAll.stream().anyMatch(s -> s.id().equals(enSession.id())));

            // Tổng thời lượng JA hôm nay phải cộng đủ 11 * 60 + 120 = 780 giây (không bị cắt ở 10 phiên gần nhất)
            assertEquals(780, container.getStudySessionRepository()
                    .sumDurationSecondsBetween(todayStart, todayEndExclusive, TargetLanguage.JA));
            assertEquals(150, container.getStudySessionRepository()
                    .sumDurationSecondsBetween(todayStart, todayEndExclusive, TargetLanguage.EN));
            assertEquals(930, container.getStudySessionRepository()
                    .sumDurationSecondsBetween(todayStart, todayEndExclusive, null));

            // Xác minh AnalyticsService cho JA, EN và tổng hợp không lọc
            DashboardSummary jaSummary = container.getAnalyticsService().getDashboardSummary(today, TargetLanguage.JA);
            assertEquals(1, jaSummary.totalDecks());
            assertEquals(2, jaSummary.reviewsCompletedToday());
            assertEquals(780, jaSummary.dailyStudyTimeSeconds());
            assertEquals(2, jaSummary.currentStreakDays());
            assertEquals(AnalyticsService.DEFAULT_RECENT_SESSIONS_LIMIT, jaSummary.recentSessions().size());
            assertEquals(2, jaSummary.heatmapDays().getLast().reviewCount());

            DashboardSummary enSummary = container.getAnalyticsService().getDashboardSummary(today, TargetLanguage.EN);
            assertEquals(1, enSummary.totalDecks());
            assertEquals(1, enSummary.reviewsCompletedToday());
            assertEquals(150, enSummary.dailyStudyTimeSeconds());
            assertEquals(1, enSummary.currentStreakDays());
            assertEquals(1, enSummary.recentSessions().size());
            assertEquals("English B1", enSummary.recentSessions().getFirst().deckTitle());
            assertEquals(1, enSummary.heatmapDays().getLast().reviewCount());

            DashboardSummary allSummary = container.getAnalyticsService().getDashboardSummary(today, null);
            assertEquals(2, allSummary.totalDecks());
            assertEquals(3, allSummary.reviewsCompletedToday());
            assertEquals(930, allSummary.dailyStudyTimeSeconds());
        }
    }

    @Test
    void shouldConfigureSqliteBusyTimeout5000AndKeepDefaultDeleteJournalMode(@TempDir Path tempDir) throws Exception {
        SqliteConnectionManager manager = new SqliteConnectionManager(tempDir.resolve("pragma-check.db"));
        try (Connection connection = manager.openConnection();
             Statement statement = connection.createStatement()) {
            try (ResultSet fkRs = statement.executeQuery("PRAGMA foreign_keys")) {
                assertTrue(fkRs.next());
                assertEquals(1, fkRs.getInt(1), "PRAGMA foreign_keys must be enabled");
            }
            try (ResultSet busyRs = statement.executeQuery("PRAGMA busy_timeout")) {
                assertTrue(busyRs.next());
                assertEquals(
                        SqliteConnectionManager.DEFAULT_BUSY_TIMEOUT_MS,
                        busyRs.getInt(1),
                        "PRAGMA busy_timeout must be 5000ms"
                );
            }
            try (ResultSet journalRs = statement.executeQuery("PRAGMA journal_mode")) {
                assertTrue(journalRs.next());
                assertEquals(
                        "delete",
                        journalRs.getString(1).toLowerCase(Locale.ROOT),
                        "SQLite journal_mode must remain default DELETE"
                );
            }
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldCacheSystemTtsVoicesPerLanguageAndInvalidateOnSettingsTtsTab(@TempDir Path tempDir) throws Exception {
        Path dbPath = tempDir.resolve("tts-voice-cache.db");
        SqliteConnectionManager manager = new SqliteConnectionManager(dbPath);
        new DatabaseMigrator(manager).migrate();
        AppSettingsService settingsService = new AppSettingsService(new SqliteAppSettingRepository(manager));
        settingsService.saveTtsPreferences(new TtsPreferences(true, SystemTtsProvider.PROVIDER_ID, 1.0, "", ""));

        AtomicReference<String> simulatedWindowsVoices = new AtomicReference<>(
                "Microsoft David Desktop|en-US");
        AtomicInteger probeCalls = new AtomicInteger(0);

        ProcessRunner dynamicRunner = new ProcessRunner() {
            @Override
            public ProcessExecutionResult run(List<String> command, Map<String, String> environment, Duration timeout) {
                probeCalls.incrementAndGet();
                return new ProcessExecutionResult(0, simulatedWindowsVoices.get(), "", false, false);
            }

            @Override
            public void cancelActive() {
            }
        };

        SystemTtsProvider systemProvider = new SystemTtsProvider("Windows 11", dynamicRunner);
        TtsManager ttsManager = new TtsManager(
                settingsService, systemProvider, new UnsupportedTtsProvider(), new UnsupportedTtsProvider());

        // Gọi lặp lại listActiveVoices(JA) khi chưa có giọng JA chỉ được gọi PowerShell đúng 1 lần
        assertTrue(ttsManager.listActiveVoices(TargetLanguage.JA).isEmpty());
        assertTrue(ttsManager.listActiveVoices(TargetLanguage.JA).isEmpty());
        assertTrue(ttsManager.listActiveVoices(TargetLanguage.JA).isEmpty());
        assertEquals(1, probeCalls.get(), "Repeated JA voice checks must hit in-memory cache");

        // Gọi lặp lại listActiveVoices(EN) chỉ gọi thêm 1 lần cho ngôn ngữ EN
        List<TtsVoice> enVoices = ttsManager.listActiveVoices(TargetLanguage.EN);
        assertEquals(1, enVoices.size());
        assertEquals("Microsoft David Desktop", enVoices.getFirst().id());
        assertEquals(1, ttsManager.listActiveVoices(TargetLanguage.EN).size());
        assertEquals(2, probeCalls.get(), "Repeated EN voice checks must hit in-memory cache");

        // Giả lập người dùng cài thêm gói giọng đọc ja-JP trên Windows trong lúc ứng dụng đang chạy
        simulatedWindowsVoices.set("Microsoft David Desktop|en-US\nMicrosoft Haruka Desktop|ja-JP");
        assertTrue(
                ttsManager.listActiveVoices(TargetLanguage.JA).isEmpty(),
                "Cached empty JA voice list must remain until invalidated"
        );
        assertEquals(2, probeCalls.get());

        // Gọi invalidateVoiceCache() trực tiếp phải phát hiện ngay giọng tiếng Nhật mới cài
        ttsManager.invalidateVoiceCache();
        List<TtsVoice> refreshedJa = ttsManager.listActiveVoices(TargetLanguage.JA);
        assertEquals(1, refreshedJa.size());
        assertEquals("Microsoft Haruka Desktop", refreshedJa.getFirst().id());
        assertEquals(3, probeCalls.get());

        // Kiểm tra tích hợp SettingsController: khi mở tab TTS phải xóa bộ nhớ đệm và nạp giọng đọc mới cài thêm
        simulatedWindowsVoices.set("Microsoft David Desktop|en-US");
        LocalizationManager localizationManager = new LocalizationManager(settingsService);
        ThemeManager themeManager = new ThemeManager(settingsService);

        try (BackgroundTaskExecutor executor = new BackgroundTaskExecutor()) {
            SettingsController controller = new SettingsController(
                    settingsService, ttsManager, localizationManager, themeManager, executor, dbPath);

            Scene scene = runOnFxThread(() -> {
                FXMLLoader loader = new FXMLLoader(
                        SettingsController.class.getResource("/fxml/settings-view.fxml"));
                loader.setControllerFactory(type -> controller);
                Parent root = loader.load();
                Scene created = new Scene(root, 1000, 760);
                themeManager.registerScene(created);
                controller.refresh();
                return created;
            });

            waitUntil(() -> runOnFxThread(() -> {
                Parent root = scene.getRoot();
                root.applyCss();
                root.layout();
                ComboBox<VoiceOption> enBox = (ComboBox<VoiceOption>) root.lookup("#enVoiceComboBox");
                return enBox != null && enBox.getItems().size() == 2;
            }));

            runOnFxThread(() -> {
                Parent root = scene.getRoot();
                root.applyCss();
                root.layout();
                ComboBox<VoiceOption> jaBox = (ComboBox<VoiceOption>) root.lookup("#jaVoiceComboBox");
                assertNotNull(jaBox);
                // Ban đầu chỉ có mục Mặc định hệ thống vì chưa cài giọng ja-JP
                assertEquals(1, jaBox.getItems().size());

                // Cài thêm giọng ja-JP mới rồi chuyển sang tab TTS -> phải tự làm mới bộ nhớ đệm và hiển thị giọng mới
                simulatedWindowsVoices.set("Microsoft David Desktop|en-US\nMicrosoft Ayumi Desktop|ja-JP");
                ToggleButton ttsTabButton = (ToggleButton) root.lookup("#ttsTabButton");
                assertNotNull(ttsTabButton);
                ttsTabButton.fire();
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> {
                Parent root = scene.getRoot();
                root.applyCss();
                root.layout();
                ComboBox<VoiceOption> jaBox = (ComboBox<VoiceOption>) root.lookup("#jaVoiceComboBox");
                return jaBox != null && jaBox.getItems().stream()
                        .anyMatch(opt -> "Microsoft Ayumi Desktop".equals(opt.id()));
            }));

            runOnFxThread(() -> {
                Parent root = scene.getRoot();
                root.applyCss();
                root.layout();
                ComboBox<VoiceOption> jaBox = (ComboBox<VoiceOption>) root.lookup("#jaVoiceComboBox");
                assertEquals(2, jaBox.getItems().size());
                assertTrue(jaBox.getItems().stream().anyMatch(opt -> "Microsoft Ayumi Desktop".equals(opt.id())));
                return null;
            });
        }
    }

    private static void waitUntil(Callable<Boolean> condition) throws Exception {
        long deadline = System.currentTimeMillis() + 10_000L;
        while (System.currentTimeMillis() < deadline) {
            if (Boolean.TRUE.equals(condition.call())) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("Timed out waiting for asynchronous UI condition");
    }

    private static <T> T runOnFxThread(Callable<T> action) throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<T> result = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Platform.runLater(() -> {
            try {
                result.set(action.call());
            } catch (Throwable throwable) {
                failure.set(throwable);
            } finally {
                latch.countDown();
            }
        });
        assertTrue(latch.await(20, TimeUnit.SECONDS), "Timed out waiting for FX Application Thread");
        if (failure.get() != null) {
            if (failure.get() instanceof Exception exception) {
                throw exception;
            }
            throw new AssertionError(failure.get());
        }
        return result.get();
    }
}
