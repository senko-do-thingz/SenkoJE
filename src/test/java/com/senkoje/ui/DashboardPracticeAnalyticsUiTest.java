package com.senkoje.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.app.ApplicationContainer;
import com.senkoje.application.dto.DashboardSummary;
import com.senkoje.application.dto.RecentSessionSummary;
import com.senkoje.application.service.AnalyticsService;
import com.senkoje.domain.model.Card;
import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.DefinitionLanguage;
import com.senkoje.domain.model.PracticeSession;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.ReviewRating;
import com.senkoje.domain.model.StudySession;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.infrastructure.config.AppDataPathResolver;
import com.senkoje.presentation.controller.DashboardController;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Kiểm thử tích hợp UI và dịch vụ phân tích cho Hợp đồng 7:
 * xác minh bảng {@code practice_sessions} đóng góp vào thời lượng học hằng ngày, biểu đồ nhiệt,
 * chuỗi ngày học và huy hiệu chế độ trên danh sách phiên học gần đây theo ngôn ngữ đích (JA vs EN)
 * mà không làm phồng chỉ số KPI lượt ôn FSRS-6 ({@code reviewsCompletedToday}).
 */
class DashboardPracticeAnalyticsUiTest {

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
    void shouldIntegratePracticeSessionsIntoDashboardAnalyticsAndModeBadgesWithStrictLanguageIsolation(
            @TempDir Path tempDir
    ) throws Exception {
        Instant today = LocalDate.of(2026, 11, 22).atTime(15, 0).atZone(VIETNAM_ZONE).toInstant();
        Instant yesterday = LocalDate.of(2026, 11, 21).atTime(19, 0).atZone(VIETNAM_ZONE).toInstant();
        Clock fixedClock = Clock.fixed(today, VIETNAM_ZONE);

        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                tempDir.resolve("dashboard-practice-analytics.db"),
                new AppDataPathResolver(),
                fixedClock
        )) {
            Deck jaDeck = container.getDeckService().createDeck(
                    "JLPT N5 Từ vựng", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, "JA");
            Deck enDeck = container.getDeckService().createDeck(
                    "English IELTS Core", TargetLanguage.EN, DefinitionLanguage.VI, ProficiencyLevel.CEFR_B2, "EN");

            Card jaCard = container.getCardService().createCard(
                    jaDeck.id(), CardType.VOCABULARY, "食べる", "たべる", "ăn", "verb",
                    ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of());
            container.getCardService().createCard(
                    enDeck.id(), CardType.VOCABULARY, "resilient", "/rɪˈzɪl.jənt/", "kiên cường", "adj",
                    ProficiencyLevel.CEFR_B2, null, null, List.of(), List.of());

            // 1. Dữ liệu tiếng Nhật (JA):
            //    - Hôm qua: 1 phiên Learn (6 mục, 120 giây) giúp duy trì chuỗi 2 ngày dù hôm qua không ôn FSRS
            container.getPracticeSessionService().savePracticeSession(new PracticeSession(
                    null, jaDeck.id(), TargetLanguage.JA, PracticeSession.MODE_LEARN,
                    PracticeSession.SCOPE_ALL_ACTIVE, PracticeSession.DIRECTION_TERM_TO_MEANING,
                    6, 5, 83.3, 120_000L, yesterday.minusSeconds(120), yesterday));

            //    - Hôm nay: 1 phiên FSRS (90 giây) + đúng 1 review_log FSRS
            StudySession jaFsrsSession = container.getStudySessionRepository().create(new StudySession(
                    null, jaDeck.id(), today.minusSeconds(600), today.minusSeconds(510), 1, 90));
            container.getReviewService().submitReview(
                    jaCard.id(), ReviewRating.GOOD, jaFsrsSession.id(), 2000, today.minusSeconds(520));

            //    - Hôm nay: 3 phiên luyện tập JA (FREE_FLASHCARD toàn bộ thẻ 45s, TEST 180s, MATCH 30s)
            container.getPracticeSessionService().savePracticeSession(new PracticeSession(
                    null, null, TargetLanguage.JA, PracticeSession.MODE_FREE_FLASHCARD,
                    PracticeSession.SCOPE_ALL_ACTIVE, PracticeSession.DIRECTION_TERM_TO_MEANING,
                    5, 4, 80.0, 45_000L, today.minusSeconds(400), today.minusSeconds(355)));
            container.getPracticeSessionService().savePracticeSession(new PracticeSession(
                    null, jaDeck.id(), TargetLanguage.JA, PracticeSession.MODE_TEST,
                    PracticeSession.SCOPE_ALL_ACTIVE, PracticeSession.DIRECTION_TERM_TO_MEANING,
                    8, 7, 87.5, 180_000L, today.minusSeconds(300), today.minusSeconds(120)));
            container.getPracticeSessionService().savePracticeSession(new PracticeSession(
                    null, jaDeck.id(), TargetLanguage.JA, PracticeSession.MODE_MATCH,
                    PracticeSession.SCOPE_ALL_ACTIVE, PracticeSession.DIRECTION_TERM_TO_MEANING,
                    6, 6, 100.0, 30_000L, today.minusSeconds(60), today.minusSeconds(30)));

            // 2. Dữ liệu tiếng Anh (EN):
            //    - Chỉ có 1 phiên Learn hôm nay (12 mục, 240 giây), không có lượt ôn FSRS-6 nào
            container.getPracticeSessionService().savePracticeSession(new PracticeSession(
                    null, enDeck.id(), TargetLanguage.EN, PracticeSession.MODE_LEARN,
                    PracticeSession.SCOPE_ALL_ACTIVE, PracticeSession.DIRECTION_TERM_TO_MEANING,
                    12, 11, 91.7, 240_000L, today.minusSeconds(250), today.minusSeconds(10)));

            // Kiểm tra AnalyticsService cho JA
            DashboardSummary jaSummary = container.getAnalyticsService().getDashboardSummary(today, TargetLanguage.JA);
            assertEquals(1, jaSummary.reviewsCompletedToday(),
                    "Practice sessions must never inflate FSRS reviewsCompletedToday");
            assertEquals(345, jaSummary.dailyStudyTimeSeconds(),
                    "JA dailyStudyTimeSeconds must combine FSRS (90s) + practice (45s + 180s + 30s)");
            assertEquals(2, jaSummary.currentStreakDays(),
                    "JA streak must count yesterday's practice session plus today");
            assertEquals(20, jaSummary.heatmapDays().getLast().reviewCount(),
                    "JA heatmap today must sum 1 FSRS review + 5 + 8 + 6 practice items");
            assertEquals(3, jaSummary.heatmapDays().getLast().intensityLevel());
            assertEquals(5, jaSummary.recentSessions().size());
            assertEquals(
                    List.of("MATCH", "TEST", "FREE_FLASHCARD", "FSRS", "LEARN"),
                    jaSummary.recentSessions().stream().map(RecentSessionSummary::studyMode).toList()
            );
            assertTrue(jaSummary.recentSessions().stream()
                    .noneMatch(s -> "English IELTS Core".equals(s.deckTitle())));

            // Kiểm tra AnalyticsService cho EN (cô lập hoàn toàn với JA)
            DashboardSummary enSummary = container.getAnalyticsService().getDashboardSummary(today, TargetLanguage.EN);
            assertEquals(0, enSummary.reviewsCompletedToday());
            assertEquals(240, enSummary.dailyStudyTimeSeconds());
            assertEquals(1, enSummary.currentStreakDays());
            assertEquals(12, enSummary.heatmapDays().getLast().reviewCount());
            assertEquals(2, enSummary.heatmapDays().getLast().intensityLevel());
            assertEquals(1, enSummary.recentSessions().size());
            assertEquals("LEARN", enSummary.recentSessions().getFirst().studyMode());
            assertEquals("English IELTS Core", enSummary.recentSessions().getFirst().deckTitle());

            // 3. Kiểm tra giao diện DashboardController thực tế (1280x720, vi/en, dark/light)
            container.getAppSettingsService().setLearningLanguage(TargetLanguage.JA);
            DashboardController controller = new DashboardController(
                    container.getAnalyticsService(),
                    container.getLocalizationManager(),
                    container.getBackgroundTaskExecutor(),
                    VIETNAM_ZONE,
                    () -> {
                    },
                    () -> {
                    }
            );
            controller.setAppSettingsService(container.getAppSettingsService());

            Parent root = runOnFxThread(() -> {
                container.getThemeManager().setTheme("dark");
                container.getLocalizationManager().setLanguage("vi");
                FXMLLoader loader = new FXMLLoader(
                        DashboardController.class.getResource("/fxml/dashboard-view.fxml"));
                loader.setControllerFactory(type -> controller);
                Parent loaded = loader.load();
                Scene scene = new Scene(loaded, 1280, 720);
                container.getThemeManager().registerScene(scene);
                controller.refresh();
                return loaded;
            });

            waitUntil(() -> runOnFxThread(() -> {
                root.applyCss();
                root.layout();
                VBox recentBox = (VBox) root.lookup("#recentSessionsContainer");
                return recentBox != null && recentBox.getChildren().size() == 5;
            }));

            // Xác minh chế độ tiếng Việt (Dark Mode) cho JA
            runOnFxThread(() -> {
                root.applyCss();
                root.layout();
                Label reviewsToday = (Label) root.lookup("#reviewsTodayValue");
                Label studyTimeToday = (Label) root.lookup("#studyTimeTodayValue");
                Label streakValue = (Label) root.lookup("#currentStreakValue");
                assertEquals("1", reviewsToday.getText());
                assertEquals("5p 45g", studyTimeToday.getText());
                assertEquals("2 ngày", streakValue.getText());

                Set<String> viBadges = collectModeBadgeTexts(root);
                assertEquals(Set.of("FSRS", "Thẻ ghi nhớ", "Học thích ứng", "Kiểm tra", "Ghép thẻ"), viBadges);
                assertModeBadgesNotTruncated(root, "vi-dark");
                return null;
            });

            // Chuyển sang tiếng Anh + Light Mode -> huy hiệu tự đổi ngôn ngữ ngay lập tức mà không bị cắt chữ
            runOnFxThread(() -> {
                container.getThemeManager().setTheme("light");
                container.getLocalizationManager().setLanguage("en");
                root.applyCss();
                root.layout();
                root.applyCss();
                root.layout();

                Label studyTimeToday = (Label) root.lookup("#studyTimeTodayValue");
                Label streakValue = (Label) root.lookup("#currentStreakValue");
                assertEquals("5m 45s", studyTimeToday.getText());
                assertEquals("2 days", streakValue.getText());

                Set<String> enBadges = collectModeBadgeTexts(root);
                assertEquals(Set.of("FSRS", "Flashcards", "Learn", "Test", "Match"), enBadges);
                assertModeBadgesNotTruncated(root, "en-light");
                return null;
            });

            // Đổi ngôn ngữ đang học sang EN và làm mới -> chỉ hiện 1 phiên EN Learn, không rò rỉ dữ liệu JA
            runOnFxThread(() -> {
                container.getAppSettingsService().setLearningLanguage(TargetLanguage.EN);
                controller.refresh();
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> {
                root.applyCss();
                root.layout();
                VBox recentBox = (VBox) root.lookup("#recentSessionsContainer");
                return recentBox != null && recentBox.getChildren().size() == 1;
            }));

            runOnFxThread(() -> {
                root.applyCss();
                root.layout();
                Label reviewsToday = (Label) root.lookup("#reviewsTodayValue");
                Label studyTimeToday = (Label) root.lookup("#studyTimeTodayValue");
                assertEquals("0", reviewsToday.getText());
                assertEquals("4m 0s", studyTimeToday.getText());

                Set<String> enOnlyBadges = collectModeBadgeTexts(root);
                assertEquals(Set.of("Learn"), enOnlyBadges);

                Set<String> deckTitles = root.lookupAll("#recentSessionsContainer .deck-card-title").stream()
                        .filter(Label.class::isInstance)
                        .map(node -> ((Label) node).getText())
                        .collect(Collectors.toSet());
                assertEquals(Set.of("English IELTS Core"), deckTitles);
                assertFalse(deckTitles.contains("JLPT N5 Từ vựng"));
                return null;
            });
        }
    }

    @Test
    void shouldIgnoreZeroItemPracticeSessionsForStreakAndCapMergedRecentSessionsToTen(@TempDir Path tempDir)
            throws Exception {
        Instant today = LocalDate.of(2026, 11, 22).atTime(16, 0).atZone(VIETNAM_ZONE).toInstant();
        Clock fixedClock = Clock.fixed(today, VIETNAM_ZONE);

        // Xác minh hàm khởi tạo tương thích ngược 7 tham số của RecentSessionSummary mặc định về FSRS
        RecentSessionSummary legacySummary = new RecentSessionSummary(
                1L, 10L, "Deck", today.minusSeconds(60), today, 5, 60);
        assertEquals(RecentSessionSummary.MODE_FSRS, legacySummary.studyMode());

        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                tempDir.resolve("dashboard-practice-edge-cases.db"),
                new AppDataPathResolver(),
                fixedClock
        )) {
            Deck jaDeck = container.getDeckService().createDeck(
                    "JA Edge", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, null);

            // Lưu một phiên luyện tập rỗng (totalItems = 0) -> tuyệt đối không tăng heatmap hay chuỗi ngày học
            container.getPracticeSessionService().savePracticeSession(new PracticeSession(
                    null, jaDeck.id(), TargetLanguage.JA, PracticeSession.MODE_FREE_FLASHCARD,
                    PracticeSession.SCOPE_ALL_ACTIVE, PracticeSession.DIRECTION_TERM_TO_MEANING,
                    0, 0, 0.0, 10_000L, today.minusSeconds(10), today));

            DashboardSummary zeroItemSummary = container.getAnalyticsService()
                    .getDashboardSummary(today, TargetLanguage.JA);
            assertEquals(0, zeroItemSummary.currentStreakDays());
            assertEquals(0, zeroItemSummary.heatmapDays().getLast().reviewCount());
            assertEquals(10, zeroItemSummary.dailyStudyTimeSeconds());

            // Tạo thêm 11 phiên luyện tập khác (mỗi phiên 20 giây) để xác minh hợp nhất giới hạn 10 phiên nhưng cộng đủ thời lượng
            for (int i = 0; i < 11; i++) {
                Instant start = today.minusSeconds(1000L - (i * 50L));
                container.getPracticeSessionService().savePracticeSession(new PracticeSession(
                        null, jaDeck.id(), TargetLanguage.JA, PracticeSession.MODE_LEARN,
                        PracticeSession.SCOPE_ALL_ACTIVE, PracticeSession.DIRECTION_TERM_TO_MEANING,
                        2, 2, 100.0, 20_000L, start, start.plusSeconds(20)));
            }

            DashboardSummary cappedSummary = container.getAnalyticsService()
                    .getDashboardSummary(today, TargetLanguage.JA);
            assertEquals(AnalyticsService.DEFAULT_RECENT_SESSIONS_LIMIT, cappedSummary.recentSessions().size());
            assertEquals(10 + (11 * 20), cappedSummary.dailyStudyTimeSeconds());
            assertEquals(22, cappedSummary.heatmapDays().getLast().reviewCount());
            assertEquals(1, cappedSummary.currentStreakDays());
            assertEquals(0, cappedSummary.reviewsCompletedToday());

            // Xác minh hàm khởi tạo tương thích ngược 6 tham số của AnalyticsService vẫn hoạt động không lỗi
            AnalyticsService legacyAnalytics = new AnalyticsService(
                    container.getDeckRepository(),
                    container.getCardRepository(),
                    container.getReviewStateRepository(),
                    container.getReviewLogRepository(),
                    container.getStudySessionRepository(),
                    fixedClock
            );
            DashboardSummary legacyDashboard = legacyAnalytics.getDashboardSummary(today, TargetLanguage.JA);
            assertEquals(0, legacyDashboard.dailyStudyTimeSeconds());
            assertTrue(legacyDashboard.recentSessions().isEmpty());
        }
    }

    @Test
    void shouldRenderConjugationAndListeningModeBadgesAcrossThemesLocalesAndLanguages(@TempDir Path tempDir)
            throws Exception {
        Instant today = LocalDate.of(2026, 11, 22).atTime(15, 0).atZone(VIETNAM_ZONE).toInstant();
        Instant yesterday = LocalDate.of(2026, 11, 21).atTime(18, 0).atZone(VIETNAM_ZONE).toInstant();
        Clock fixedClock = Clock.fixed(today, VIETNAM_ZONE);

        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                tempDir.resolve("dashboard-conjugation-listening.db"),
                new AppDataPathResolver(),
                fixedClock
        )) {
            Deck jaDeck = container.getDeckService().createDeck(
                    "JLPT N4 Chia thể", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N4, "JA");
            Deck enDeck = container.getDeckService().createDeck(
                    "English Listening", TargetLanguage.EN, DefinitionLanguage.VI, ProficiencyLevel.CEFR_B1, "EN");

            // JA: 1 phiên CONJUGATION hôm qua (8 mục, 110s) + 1 phiên LISTENING hôm nay (7 mục, 150s)
            container.getPracticeSessionService().savePracticeSession(new PracticeSession(
                    null, jaDeck.id(), TargetLanguage.JA, PracticeSession.MODE_CONJUGATION,
                    PracticeSession.SCOPE_ALL_ACTIVE, PracticeSession.DIRECTION_DICTIONARY_TO_FORM,
                    8, 7, 87.5, 110_000L, yesterday.minusSeconds(110), yesterday));
            container.getPracticeSessionService().savePracticeSession(new PracticeSession(
                    null, jaDeck.id(), TargetLanguage.JA, PracticeSession.MODE_LISTENING,
                    PracticeSession.SCOPE_ALL_ACTIVE, PracticeSession.DIRECTION_AUDIO_TO_SENTENCE,
                    7, 6, 85.7, 150_000L, today.minusSeconds(150), today));

            // EN: 1 phiên LISTENING hôm nay (5 mục, 95s)
            container.getPracticeSessionService().savePracticeSession(new PracticeSession(
                    null, enDeck.id(), TargetLanguage.EN, PracticeSession.MODE_LISTENING,
                    PracticeSession.SCOPE_ALL_ACTIVE, PracticeSession.DIRECTION_AUDIO_TO_MEANING,
                    5, 5, 100.0, 95_000L, today.minusSeconds(95), today));

            container.getAppSettingsService().setLearningLanguage(TargetLanguage.JA);
            DashboardController controller = new DashboardController(
                    container.getAnalyticsService(),
                    container.getLocalizationManager(),
                    container.getBackgroundTaskExecutor(),
                    VIETNAM_ZONE,
                    () -> {
                    },
                    () -> {
                    }
            );
            controller.setAppSettingsService(container.getAppSettingsService());

            Parent root = runOnFxThread(() -> {
                container.getThemeManager().setTheme("dark");
                container.getLocalizationManager().setLanguage("vi");
                FXMLLoader loader = new FXMLLoader(
                        DashboardController.class.getResource("/fxml/dashboard-view.fxml"));
                loader.setControllerFactory(type -> controller);
                Parent loaded = loader.load();
                Scene scene = new Scene(loaded, 1280, 720);
                container.getThemeManager().registerScene(scene);
                controller.refresh();
                return loaded;
            });

            waitUntil(() -> runOnFxThread(() -> {
                root.applyCss();
                root.layout();
                VBox recentBox = (VBox) root.lookup("#recentSessionsContainer");
                return recentBox != null && recentBox.getChildren().size() == 2;
            }));

            // Xác minh tiếng Việt + Dark Mode ở 1280x720
            runOnFxThread(() -> {
                root.applyCss();
                root.layout();
                Label reviewsToday = (Label) root.lookup("#reviewsTodayValue");
                Label studyTimeToday = (Label) root.lookup("#studyTimeTodayValue");
                Label streakValue = (Label) root.lookup("#currentStreakValue");
                assertEquals("0", reviewsToday.getText());
                assertEquals("2p 30g", studyTimeToday.getText());
                assertEquals("2 ngày", streakValue.getText());

                assertEquals(Set.of("Chia thể", "Luyện nghe"), collectModeBadgeTexts(root));
                assertEquals(1, root.lookupAll(".recent-session-mode-badge-conjugation").size());
                assertEquals(1, root.lookupAll(".recent-session-mode-badge-listening").size());
                assertModeBadgesNotTruncated(root, "v14-vi-dark");
                return null;
            });

            // Chuyển trực tiếp sang tiếng Anh + Light Mode ở 1280x720
            runOnFxThread(() -> {
                container.getThemeManager().setTheme("light");
                container.getLocalizationManager().setLanguage("en");
                root.applyCss();
                root.layout();
                root.applyCss();
                root.layout();

                Label studyTimeToday = (Label) root.lookup("#studyTimeTodayValue");
                Label streakValue = (Label) root.lookup("#currentStreakValue");
                assertEquals("2m 30s", studyTimeToday.getText());
                assertEquals("2 days", streakValue.getText());

                assertEquals(Set.of("Conjugation", "Listening"), collectModeBadgeTexts(root));
                assertModeBadgesNotTruncated(root, "v14-en-light");
                return null;
            });

            // Đổi ngôn ngữ học sang EN -> chỉ hiển thị phiên Listening của EN
            runOnFxThread(() -> {
                container.getAppSettingsService().setLearningLanguage(TargetLanguage.EN);
                controller.refresh();
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> {
                root.applyCss();
                root.layout();
                VBox recentBox = (VBox) root.lookup("#recentSessionsContainer");
                return recentBox != null && recentBox.getChildren().size() == 1;
            }));

            runOnFxThread(() -> {
                root.applyCss();
                root.layout();
                Label studyTimeToday = (Label) root.lookup("#studyTimeTodayValue");
                assertEquals("1m 35s", studyTimeToday.getText());
                assertEquals(Set.of("Listening"), collectModeBadgeTexts(root));
                assertEquals(0, root.lookupAll(".recent-session-mode-badge-conjugation").size());
                assertEquals(1, root.lookupAll(".recent-session-mode-badge-listening").size());
                assertModeBadgesNotTruncated(root, "v14-en-isolated");
                return null;
            });
        }
    }

    private static Set<String> collectModeBadgeTexts(Parent root) {
        return root.lookupAll("#recentSessionsContainer .recent-session-mode-badge").stream()
                .filter(Label.class::isInstance)
                .map(node -> ((Label) node).getText())
                .collect(Collectors.toSet());
    }

    private static void assertModeBadgesNotTruncated(Parent root, String contextLabel) {
        Set<Node> badges = root.lookupAll("#recentSessionsContainer .recent-session-mode-badge");
        assertFalse(badges.isEmpty(), "Expected recent session mode badges in " + contextLabel);
        for (Node node : badges) {
            assertNotNull(node);
            Label badge = (Label) node;
            double prefWidth = badge.prefWidth(-1);
            double actualWidth = badge.getWidth();
            assertTrue(
                    actualWidth + 0.5 >= prefWidth,
                    "Mode badge truncated in " + contextLabel + ": '" + badge.getText()
                            + "' actualWidth=" + actualWidth + " < prefWidth=" + prefWidth
            );
        }
    }

    private static void waitUntil(Callable<Boolean> condition) throws Exception {
        long deadline = System.currentTimeMillis() + 10_000L;
        while (System.currentTimeMillis() < deadline) {
            if (Boolean.TRUE.equals(condition.call())) {
                return;
            }
            Thread.sleep(40);
        }
        throw new AssertionError("Timed out waiting for Dashboard UI update");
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
