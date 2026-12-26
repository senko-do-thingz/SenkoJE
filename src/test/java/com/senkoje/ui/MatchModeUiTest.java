package com.senkoje.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.app.ApplicationContainer;
import com.senkoje.application.service.AppSettingsService;
import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.DefinitionLanguage;
import com.senkoje.domain.model.PracticeSession;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.practice.MatchBoard;
import com.senkoje.domain.practice.MatchPairMode;
import com.senkoje.domain.practice.MatchTile;
import com.senkoje.domain.practice.PracticeMode;
import com.senkoje.infrastructure.config.AppDataPathResolver;
import com.senkoje.presentation.controller.MainShellController;
import com.senkoje.presentation.controller.StudyWorkspaceController;
import com.senkoje.presentation.controller.study.MatchModeController;
import com.senkoje.presentation.navigation.NavigationSection;
import com.senkoje.presentation.theme.ThemeManager;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.GridPane;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Kiểm thử tích hợp giao diện cho chế độ Ghép cặp tính giờ (MatchModeController):
 * ghép cặp trên bảng 6 cặp (12 ô xáo trộn), phạt +1.0s khi ghép sai, lưu kỷ lục cá nhân và Top 5
 * vào bảng SQLite practice_sessions kèm target_language, cắt dòng và chú giải toàn văn kèm biểu ngữ
 * cho thẻ GRAMMAR dài (Hợp đồng 6), ẩn nút Thuật ngữ <-> Cách đọc Kana ở chế độ EN,
 * dừng ngay bộ đếm Timeline khi thoát giữa chừng không lưu thành tích dở (Hợp đồng 5),
 * và xác minh ô khởi chạy thứ 5 (Match) trong Deck Detail Hub vừa khít 1280x720 cả VI/EN lẫn Dark/Light.
 */
class MatchModeUiTest {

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
    void shouldPlayShuffledBoardApplyMismatchPenaltyAndPersistPersonalBestAndTop5(@TempDir Path tempDir)
            throws Exception {
        Path dbPath = tempDir.resolve("match-mode-play-and-leaderboard.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            container.getAppSettingsService().setLearningLanguage(TargetLanguage.JA);
            Deck jaDeck = container.getDeckService().createDeck(
                    "JLPT N5 Match Set",
                    TargetLanguage.JA,
                    DefinitionLanguage.VI,
                    ProficiencyLevel.JLPT_N5,
                    "Six vocab cards"
            );
            String[][] vocab = {
                    {"図書館", "としょかん", "thư viện"},
                    {"学校", "がっこう", "trường học"},
                    {"先生", "せんせい", "giáo viên"},
                    {"学生", "がくせい", "học sinh"},
                    {"電車", "でんしゃ", "tàu điện"},
                    {"病院", "びょういん", "bệnh viện"}
            };
            for (String[] entry : vocab) {
                container.getCardService().createCard(
                        jaDeck.id(), CardType.VOCABULARY, entry[0], entry[1], entry[2],
                        "noun", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of()
                );
            }

            // Tạo sẵn 2 thành tích cũ (18.0s và 25.0s) để xác minh tải kỷ lục ngoài luồng FX và vượt kỷ lục mới
            Instant base = Instant.parse("2026-06-01T08:00:00Z");
            container.getPracticeSessionService().savePracticeSession(new PracticeSession(
                    null, jaDeck.id(), TargetLanguage.JA, PracticeSession.MODE_MATCH,
                    PracticeSession.SCOPE_ALL_ACTIVE, PracticeSession.DIRECTION_TERM_TO_MEANING,
                    6, 6, 100.0, 18_000L, base, base.plusMillis(18_000L)
            ));
            container.getPracticeSessionService().savePracticeSession(new PracticeSession(
                    null, jaDeck.id(), TargetLanguage.JA, PracticeSession.MODE_MATCH,
                    PracticeSession.SCOPE_ALL_ACTIVE, PracticeSession.DIRECTION_TERM_TO_MEANING,
                    6, 6, 100.0, 25_000L, base.plusSeconds(60), base.plusSeconds(85)
            ));

            MainShellController shell = new MainShellController(container);
            Scene scene = runOnFxThread(() -> {
                FXMLLoader loader = new FXMLLoader(
                        MainShellController.class.getResource("/fxml/main-shell.fxml"));
                loader.setControllerFactory(type -> shell);
                Parent root = loader.load();
                Scene created = new Scene(root, 1280, 720);
                container.getThemeManager().registerScene(created);
                shell.openStudyForDeck(jaDeck.id(), PracticeMode.MATCH);
                return created;
            });

            waitUntil(() -> runOnFxThread(() -> {
                scene.getRoot().applyCss();
                scene.getRoot().layout();
                MatchModeController match = getActiveMatchController(shell);
                return match != null
                        && match.getCurrentBoard() != null
                        && match.getCurrentBoard().playable()
                        && match.isTimerRunning()
                        && scene.getRoot().lookup("#matchBoardGrid") != null;
            }));

            // 1. Xác minh bảng 6 cặp = 12 ô đã xáo trộn, kỷ lục 18.0s và nút Thuật ngữ <-> Cách đọc Kana hiển thị ở JA
            MatchBoard initialBoard = runOnFxThread(() -> {
                Parent root = scene.getRoot();
                root.applyCss();
                root.layout();

                MatchModeController match = getActiveMatchController(shell);
                assertNotNull(match);
                MatchBoard board = match.getCurrentBoard();
                assertEquals(6, board.pairCount());
                assertEquals(12, board.tiles().size());
                assertFalse(board.predominantlyLongGrammar());

                Label bestLabel = (Label) root.lookup("#matchBestTimeLabel");
                Label pairsLabel = (Label) root.lookup("#matchPairsCounterLabel");
                Label grammarNotice = (Label) root.lookup("#matchGrammarNoticeLabel");
                ToggleButton readingToggle = (ToggleButton) root.lookup("#matchPairModeToggle");
                Node summaryPane = root.lookup("#matchSummaryPane");

                assertTrue(bestLabel.getText().contains("18.0s"));
                assertTrue(pairsLabel.getText().contains("0 / 6"));
                assertFalse(grammarNotice.isVisible());
                assertTrue(readingToggle.isVisible() && readingToggle.isManaged());
                assertFalse(readingToggle.isSelected());
                assertFalse(summaryPane.isVisible());

                // Kiểm tra xáo trộn không để các cặp nằm liền kề nhau theo thứ tự nguyên gốc
                boolean hasAdjacentMismatch = false;
                for (int i = 0; i < board.tiles().size(); i += 2) {
                    if (board.tiles().get(i).cardId() != board.tiles().get(i + 1).cardId()) {
                        hasAdjacentMismatch = true;
                        break;
                    }
                }
                assertTrue(hasAdjacentMismatch, "Match tiles must be shuffled");

                // 2. Chọn ô thứ nhất -> gắn lớp match-tile-selected; nhấp lại -> hủy chọn
                MatchTile firstPrompt = board.tiles().stream()
                        .filter(tile -> tile.side() == MatchTile.TileSide.PROMPT)
                        .findFirst()
                        .orElseThrow();
                Button firstBtn = (Button) root.lookup("#" + MatchModeController.tileNodeId(firstPrompt.tileId()));
                assertNotNull(firstBtn);
                firstBtn.fire();
                assertTrue(firstBtn.getStyleClass().contains("match-tile-selected"));
                firstBtn.fire();
                assertFalse(firstBtn.getStyleClass().contains("match-tile-selected"));

                // 3. Cố tình ghép sai 1 cặp -> cộng phạt +1.0s (1000ms), gắn match-tile-mismatch, hiện +1.0s
                MatchTile wrongAnswer = board.tiles().stream()
                        .filter(tile -> tile.side() == MatchTile.TileSide.ANSWER
                                && tile.cardId() != firstPrompt.cardId())
                        .findFirst()
                        .orElseThrow();
                Button wrongBtn = (Button) root.lookup("#" + MatchModeController.tileNodeId(wrongAnswer.tileId()));
                assertNotNull(wrongBtn);
                firstBtn.fire();
                wrongBtn.fire();

                assertEquals(1, match.getMismatchCount());
                assertEquals(MatchModeController.MISMATCH_PENALTY_MS, match.getPenaltyMs());
                assertTrue(match.getCurrentElapsedMs() >= 1_000L);
                assertTrue(firstBtn.getStyleClass().contains("match-tile-mismatch"));
                assertTrue(wrongBtn.getStyleClass().contains("match-tile-mismatch"));
                Label penaltyBadge = (Label) root.lookup("#matchPenaltyBadgeLabel");
                assertTrue(penaltyBadge.isVisible());
                assertEquals("+1.0s", penaltyBadge.getText());
                Label timerLabel = (Label) root.lookup("#matchTimerLabel");
                assertTrue(timerLabel.getText().endsWith("s"));
                assertFalse("00.0s".equals(timerLabel.getText()));

                // 4. Ghép đúng lần lượt toàn bộ 6 cặp để hoàn thành bảng chơi
                Map<Long, List<MatchTile>> byCard = board.tiles().stream()
                        .collect(Collectors.groupingBy(MatchTile::cardId));
                int expectedMatched = 0;
                for (List<MatchTile> pair : byCard.values()) {
                    Button a = (Button) root.lookup("#" + MatchModeController.tileNodeId(pair.get(0).tileId()));
                    Button b = (Button) root.lookup("#" + MatchModeController.tileNodeId(pair.get(1).tileId()));
                    a.fire();
                    b.fire();
                    expectedMatched++;
                    assertTrue(a.getStyleClass().contains("match-tile-matched"));
                    assertTrue(b.getStyleClass().contains("match-tile-matched"));
                    assertTrue(a.isDisabled());
                    assertTrue(b.isDisabled());
                    assertTrue(pairsLabel.getText().contains(expectedMatched + " / 6"));
                }

                // 5. Vừa ghép xong cặp cuối: dừng đồng hồ ngay lập tức và hiện lớp tổng kết kèm Kỷ lục cá nhân mới
                root.applyCss();
                root.layout();
                assertFalse(match.isTimerRunning());
                assertFalse(match.hasActiveSession());
                assertTrue(summaryPane.isVisible());
                Label newBestBanner = (Label) root.lookup("#matchNewBestBanner");
                assertTrue(newBestBanner.isVisible() && newBestBanner.isManaged());
                return board;
            });
            assertNotNull(initialBoard);

            // Chờ lưu SQLite ngoài luồng FX hoàn tất và bảng xếp hạng Top 5 hiển thị đủ 3 thành tích
            waitUntil(() -> container.getPracticeSessionRepository().findByDeckId(jaDeck.id()).size() == 3);
            waitUntil(() -> runOnFxThread(() -> {
                scene.getRoot().applyCss();
                scene.getRoot().layout();
                return scene.getRoot().lookup("#matchLeaderboardRow_3") != null;
            }));

            List<PracticeSession> savedSessions = container.getPracticeSessionRepository().findByDeckId(jaDeck.id());
            PracticeSession newest = savedSessions.getFirst();
            assertEquals(PracticeSession.MODE_MATCH, newest.studyMode());
            assertEquals(TargetLanguage.JA, newest.targetLanguage());
            assertEquals(100.0, newest.scorePercent(), 0.001);
            assertEquals(6, newest.totalItems());
            assertEquals(6, newest.correctItems());
            assertTrue(newest.durationMs() >= 1_000L, "Saved match duration must include +1.0s penalty");

            List<Long> topDurations = container.getPracticeSessionService().findTopMatchDurations(jaDeck.id(), 5);
            assertEquals(3, topDurations.size());
            assertEquals(newest.durationMs(), topDurations.getFirst());
            assertEquals(18_000L, topDurations.get(1));
            assertEquals(25_000L, topDurations.get(2));

            // 6. Bấm "Chơi lại" để mở ván mới ngay lập tức, sau đó bật chế độ Thuật ngữ <-> Cách đọc Kana
            runOnFxThread(() -> {
                Parent root = scene.getRoot();
                Button playAgainBtn = (Button) root.lookup("#matchPlayAgainButton");
                assertNotNull(playAgainBtn);
                playAgainBtn.fire();

                MatchModeController match = getActiveMatchController(shell);
                assertNotNull(match);
                assertTrue(match.hasActiveSession());
                assertTrue(match.isTimerRunning());
                assertFalse(root.lookup("#matchSummaryPane").isVisible());

                ToggleButton readingToggle = (ToggleButton) root.lookup("#matchPairModeToggle");
                readingToggle.fire();
                assertEquals(MatchPairMode.TERM_TO_READING, match.getSelectedPairMode());
                assertEquals(MatchPairMode.TERM_TO_READING, match.getCurrentBoard().pairMode());
                assertTrue(match.getCurrentBoard().tiles().stream()
                        .filter(tile -> tile.side() == MatchTile.TileSide.ANSWER)
                        .allMatch(tile -> tile.text().matches(".*[\\u3040-\\u309F].*")));

                shell.requestCloseActiveSession();
                return null;
            });
        }
    }

    @Test
    void shouldClampLongGrammarTilesWithFullTooltipAndShowGrammarAdvisoryNotice(@TempDir Path tempDir)
            throws Exception {
        Path dbPath = tempDir.resolve("match-mode-grammar.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            container.getAppSettingsService().setLearningLanguage(TargetLanguage.JA);
            Deck grammarDeck = container.getDeckService().createDeck(
                    "JLPT N3 Grammar Patterns",
                    TargetLanguage.JA,
                    DefinitionLanguage.VI,
                    ProficiencyLevel.JLPT_N3,
                    "Mostly long grammar entries"
            );
            String longFormula1 = "〜わけではない / 〜というわけではない (không hẳn là..., không có nghĩa là hoàn toàn như vậy trong mọi ngữ cảnh giao tiếp trang trọng)";
            String longMeaning1 = "Diễn tả sự phủ định một phần để làm dịu nhận định, nhấn mạnh rằng sự việc không hoàn toàn đúng như suy đoán ban đầu của người nghe trong hội thoại tự nhiên";
            String longFormula2 = "〜とは限らない (không nhất thiết lúc nào cũng..., chưa chắc đã luôn đúng trong mọi hoàn cảnh thực tế)";
            String longMeaning2 = "Dùng khi muốn nêu ngoại lệ đối với một quy luật phổ biến, thường đi kèm các phó từ như かならずしも để nhấn mạnh sự thận trọng";
            String longFormula3 = "〜ついでに (nhân tiện làm việc A thì tranh thủ kết hợp làm luôn việc B mà không tốn thêm công sức)";
            String longMeaning3 = "Biểu thị tận dụng cơ hội của một hành động chính để thực hiện thêm một hành động phụ thuận đường hoặc cùng thời điểm";

            container.getCardService().createCard(
                    grammarDeck.id(), CardType.GRAMMAR, longFormula1, "", longMeaning1,
                    "grammar", ProficiencyLevel.JLPT_N3, null, null, List.of(), List.of()
            );
            container.getCardService().createCard(
                    grammarDeck.id(), CardType.GRAMMAR, longFormula2, "", longMeaning2,
                    "grammar", ProficiencyLevel.JLPT_N3, null, null, List.of(), List.of()
            );
            container.getCardService().createCard(
                    grammarDeck.id(), CardType.GRAMMAR, longFormula3, "", longMeaning3,
                    "grammar", ProficiencyLevel.JLPT_N3, null, null, List.of(), List.of()
            );
            container.getCardService().createCard(
                    grammarDeck.id(), CardType.VOCABULARY, "確認", "かくにん", "xác nhận",
                    "noun", ProficiencyLevel.JLPT_N3, null, null, List.of(), List.of()
            );

            MainShellController shell = new MainShellController(container);
            Scene scene = runOnFxThread(() -> {
                FXMLLoader loader = new FXMLLoader(
                        MainShellController.class.getResource("/fxml/main-shell.fxml"));
                loader.setControllerFactory(type -> shell);
                Parent root = loader.load();
                Scene created = new Scene(root, 1280, 720);
                container.getThemeManager().registerScene(created);
                shell.openStudyForDeck(grammarDeck.id(), PracticeMode.MATCH);
                return created;
            });

            waitUntil(() -> runOnFxThread(() -> {
                MatchModeController match = getActiveMatchController(shell);
                return match != null && match.getCurrentBoard() != null && match.getCurrentBoard().playable();
            }));

            runOnFxThread(() -> {
                Parent root = scene.getRoot();
                root.applyCss();
                root.layout();

                MatchModeController match = getActiveMatchController(shell);
                assertNotNull(match);
                MatchBoard board = match.getCurrentBoard();
                assertTrue(board.predominantlyLongGrammar());
                assertEquals(4, board.pairCount());

                // Biểu ngữ cảnh báo GRAMMAR dài phải hiển thị rõ ở cả tiếng Việt và tiếng Anh
                Label grammarNotice = (Label) root.lookup("#matchGrammarNoticeLabel");
                assertNotNull(grammarNotice);
                assertTrue(grammarNotice.isVisible() && grammarNotice.isManaged());
                assertFalse(grammarNotice.getText().isBlank());

                container.getLocalizationManager().setLanguage("en");
                root.applyCss();
                root.layout();
                assertTrue(grammarNotice.getText().contains("Learn"));

                // Mọi ô thẻ phải bọc dòng, giới hạn chiều cao cố định (<= 130px) và có Tooltip chứa trọn toàn văn
                for (MatchTile tile : board.tiles()) {
                    Button tileBtn = (Button) root.lookup("#" + MatchModeController.tileNodeId(tile.tileId()));
                    assertNotNull(tileBtn);
                    assertTrue(tileBtn.isWrapText());
                    assertNotNull(tileBtn.getTooltip(), "Every match tile must have a full-text tooltip");
                    assertEquals(tile.text(), tileBtn.getTooltip().getText());
                    assertTrue(tileBtn.getHeight() <= 130.0,
                            "Long grammar tile height must stay clamped, actual=" + tileBtn.getHeight());
                }

                shell.requestCloseActiveSession();
                return null;
            });
        }
    }

    @Test
    void shouldHideKanaReadingToggleInEnglishModeAndEnforceSingleDeckContract5(@TempDir Path tempDir)
            throws Exception {
        Path dbPath = tempDir.resolve("match-mode-en-isolation.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            container.getAppSettingsService().setLearningLanguage(TargetLanguage.EN);
            Deck enDeck = container.getDeckService().createDeck(
                    "English Academic B2",
                    TargetLanguage.EN,
                    DefinitionLanguage.VI,
                    ProficiencyLevel.CEFR_B2,
                    "EN match cards"
            );
            container.getCardService().createCard(
                    enDeck.id(), CardType.VOCABULARY, "resilient", "/rɪˈzɪl.jənt/", "kiên cường",
                    "adjective", ProficiencyLevel.CEFR_B2, null, null, List.of(), List.of()
            );
            container.getCardService().createCard(
                    enDeck.id(), CardType.VOCABULARY, "sustainable", "/səˈsteɪ.nə.bəl/", "bền vững",
                    "adjective", ProficiencyLevel.CEFR_B2, null, null, List.of(), List.of()
            );
            container.getCardService().createCard(
                    enDeck.id(), CardType.VOCABULARY, "pragmatic", "/præɡˈmæt.ɪk/", "thực tế",
                    "adjective", ProficiencyLevel.CEFR_B2, null, null, List.of(), List.of()
            );

            MainShellController shell = new MainShellController(container);
            Scene scene = runOnFxThread(() -> {
                FXMLLoader loader = new FXMLLoader(
                        MainShellController.class.getResource("/fxml/main-shell.fxml"));
                loader.setControllerFactory(type -> shell);
                Parent root = loader.load();
                Scene created = new Scene(root, 1280, 720);
                container.getThemeManager().registerScene(created);
                shell.navigateTo(NavigationSection.STUDY);
                return created;
            });

            // Chờ màn hình chọn Không gian ôn tập tải danh sách bộ thẻ EN
            waitUntil(() -> runOnFxThread(() -> {
                scene.getRoot().applyCss();
                scene.getRoot().layout();
                return scene.getRoot().lookup("#launcherAllDecksRow") != null;
            }));

            // 1. Xác minh nút #matchModeButton hiển thị, chọn Match sẽ vô hiệu hóa "Tất cả bộ thẻ" (Hợp đồng 5)
            runOnFxThread(() -> {
                Parent root = scene.getRoot();
                ToggleButton matchPill = (ToggleButton) root.lookup("#matchModeButton");
                assertNotNull(matchPill);
                assertTrue(matchPill.isVisible() && matchPill.isManaged());
                matchPill.fire();
                root.applyCss();
                root.layout();

                Node allDecksRow = root.lookup("#launcherAllDecksRow");
                assertNotNull(allDecksRow);
                assertTrue(allDecksRow.isDisabled(),
                        "All Decks must be disabled when Match mode is selected (Contract 5)");

                // Bấm Bắt đầu để vào phiên Match Mode cho bộ thẻ EN
                Button startBtn = (Button) root.lookup("#startSessionButton");
                assertFalse(startBtn.isDisabled());
                startBtn.fire();
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> {
                MatchModeController match = getActiveMatchController(shell);
                return match != null && match.getCurrentBoard() != null && match.getCurrentBoard().playable();
            }));

            // 2. Xác minh nút Thuật ngữ <-> Cách đọc Kana bị ẩn hoàn toàn ở chế độ học EN
            runOnFxThread(() -> {
                Parent root = scene.getRoot();
                root.applyCss();
                root.layout();
                MatchModeController match = getActiveMatchController(shell);
                assertNotNull(match);
                ToggleButton readingToggle = (ToggleButton) root.lookup("#matchPairModeToggle");
                assertNotNull(readingToggle);
                assertFalse(readingToggle.isVisible(), "Kana reading toggle must be hidden in EN mode");
                assertFalse(readingToggle.isManaged(), "Kana reading toggle must be unmanaged in EN mode");
                assertEquals(MatchPairMode.TERM_TO_MEANING, match.getSelectedPairMode());

                // Hoàn thành ván EN để xác minh practice_sessions lưu đúng target_language = EN
                Map<Long, List<MatchTile>> byCard = match.getCurrentBoard().tiles().stream()
                        .collect(Collectors.groupingBy(MatchTile::cardId));
                for (List<MatchTile> pair : byCard.values()) {
                    ((Button) root.lookup("#" + MatchModeController.tileNodeId(pair.get(0).tileId()))).fire();
                    ((Button) root.lookup("#" + MatchModeController.tileNodeId(pair.get(1).tileId()))).fire();
                }
                return null;
            });

            waitUntil(() -> container.getPracticeSessionRepository().findByDeckId(enDeck.id()).size() == 1);
            PracticeSession saved = container.getPracticeSessionRepository().findByDeckId(enDeck.id()).getFirst();
            assertEquals(TargetLanguage.EN, saved.targetLanguage());
            assertEquals(PracticeSession.MODE_MATCH, saved.studyMode());
            assertEquals(3, saved.totalItems());
            assertEquals(100.0, saved.scorePercent(), 0.001);
        }
    }

    @Test
    void shouldStopTimelineImmediatelyOnExitWithoutSavingIncompleteRun(@TempDir Path tempDir) throws Exception {
        Path dbPath = tempDir.resolve("match-mode-contract5-cleanup.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            container.getAppSettingsService().setLearningLanguage(TargetLanguage.JA);
            Deck deck = container.getDeckService().createDeck(
                    "Contract 5 Cleanup Deck",
                    TargetLanguage.JA,
                    DefinitionLanguage.VI,
                    ProficiencyLevel.JLPT_N5,
                    null
            );
            container.getCardService().createCard(
                    deck.id(), CardType.VOCABULARY, "山", "やま", "núi",
                    "noun", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of()
            );
            container.getCardService().createCard(
                    deck.id(), CardType.VOCABULARY, "川", "かわ", "sông",
                    "noun", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of()
            );
            container.getCardService().createCard(
                    deck.id(), CardType.VOCABULARY, "海", "うみ", "biển",
                    "noun", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of()
            );

            MainShellController shell = new MainShellController(container);
            Scene scene = runOnFxThread(() -> {
                FXMLLoader loader = new FXMLLoader(
                        MainShellController.class.getResource("/fxml/main-shell.fxml"));
                loader.setControllerFactory(type -> shell);
                Parent root = loader.load();
                Scene created = new Scene(root, 1280, 720);
                container.getThemeManager().registerScene(created);
                shell.openStudyForDeck(deck.id(), PracticeMode.MATCH);
                return created;
            });

            waitUntil(() -> runOnFxThread(() -> {
                MatchModeController match = getActiveMatchController(shell);
                return match != null
                        && match.getCurrentBoard() != null
                        && match.getCurrentBoard().playable()
                        && match.isTimerRunning();
            }));

            // Ghép dở 1 cặp rồi điều hướng sang Tổng quan: Timeline phải dừng tức thì và KHÔNG lưu thành tích dở
            MatchModeController captured = runOnFxThread(() -> {
                Parent root = scene.getRoot();
                root.applyCss();
                root.layout();
                MatchModeController match = getActiveMatchController(shell);
                assertNotNull(match);
                assertTrue(match.hasActiveSession());
                assertTrue(match.confirmExitIfNeeded());
                assertTrue(match.isTimerRunning());

                MatchTile firstPrompt = match.getCurrentBoard().tiles().stream()
                        .filter(tile -> tile.side() == MatchTile.TileSide.PROMPT)
                        .findFirst()
                        .orElseThrow();
                MatchTile firstAnswer = match.getCurrentBoard().tiles().stream()
                        .filter(tile -> tile.cardId() == firstPrompt.cardId()
                                && tile.side() == MatchTile.TileSide.ANSWER)
                        .findFirst()
                        .orElseThrow();
                ((Button) root.lookup("#" + MatchModeController.tileNodeId(firstPrompt.tileId()))).fire();
                ((Button) root.lookup("#" + MatchModeController.tileNodeId(firstAnswer.tileId()))).fire();

                shell.navigateTo(NavigationSection.DASHBOARD);
                assertEquals(NavigationSection.DASHBOARD, shell.getActiveSection());
                assertFalse(match.isTimerRunning(), "Stopwatch Timeline must stop immediately on exit");
                assertFalse(match.hasActiveSession());
                return match;
            });
            assertNotNull(captured);

            // Chờ ngắn để đảm bảo không có tác vụ nền nào ghi nhầm lượt chơi chưa hoàn thành vào SQLite
            Thread.sleep(250);
            assertTrue(container.getPracticeSessionRepository().findByDeckId(deck.id()).isEmpty(),
                    "Incomplete Match run must never be saved as a personal best");
            assertTrue(container.getPracticeSessionService().findBestMatchDurationMs(deck.id()).isEmpty());
        }
    }

    @Test
    void shouldRegisterFifthMatchTileInDeckDetailAndFit1280x720InViEnAndBothThemes(@TempDir Path tempDir)
            throws Exception {
        Path dbPath = tempDir.resolve("match-mode-deck-detail-tile.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            container.getAppSettingsService().setLearningLanguage(TargetLanguage.JA);
            Deck deck = container.getDeckService().createDeck(
                    "JLPT N5 Hub Deck",
                    TargetLanguage.JA,
                    DefinitionLanguage.VI,
                    ProficiencyLevel.JLPT_N5,
                    "Deck for 5-tile verification"
            );
            container.getCardService().createCard(
                    deck.id(), CardType.VOCABULARY, "花", "はな", "bông hoa",
                    "noun", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of()
            );
            container.getCardService().createCard(
                    deck.id(), CardType.VOCABULARY, "木", "き", "cái cây",
                    "noun", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of()
            );

            MainShellController shell = new MainShellController(container);
            Scene scene = runOnFxThread(() -> {
                FXMLLoader loader = new FXMLLoader(
                        MainShellController.class.getResource("/fxml/main-shell.fxml"));
                loader.setControllerFactory(type -> shell);
                Parent root = loader.load();
                Scene created = new Scene(root, 1280, 720);
                container.getThemeManager().registerScene(created);
                assertFalse(shell.isSidebarCollapsed());
                shell.openDeckDetail(deck.id());
                return created;
            });

            waitUntil(() -> runOnFxThread(() -> {
                scene.getRoot().applyCss();
                scene.getRoot().layout();
                Label title = (Label) scene.getRoot().lookup("#deckDetailTitleLabel");
                Button matchTile = (Button) scene.getRoot().lookup("#modeTileExtraMATCHButton");
                return title != null
                        && "JLPT N5 Hub Deck".equals(title.getText())
                        && matchTile != null
                        && !matchTile.isDisabled();
            }));

            // Kiểm tra cả 5 ô chế độ học (bao gồm ô Match thứ 5) vừa khít 1280x720 ở VI/EN và Dark/Light
            for (String theme : List.of(AppSettingsService.THEME_DARK, AppSettingsService.THEME_LIGHT)) {
                for (String lang : List.of("vi", "en")) {
                    runOnFxThread(() -> {
                        container.getThemeManager().setTheme(theme);
                        container.getLocalizationManager().setLanguage(lang);
                        Parent root = scene.getRoot();
                        root.applyCss();
                        root.layout();

                        String expectedCss = AppSettingsService.THEME_DARK.equals(theme)
                                ? ThemeManager.DARK_THEME_STYLESHEET
                                : ThemeManager.LIGHT_THEME_STYLESHEET;
                        assertTrue(scene.getStylesheets().stream().anyMatch(url -> url.endsWith(expectedCss)));

                        ScrollPane scrollPane = (ScrollPane) root.lookup("#deckDetailScrollPane");
                        GridPane strip = (GridPane) root.lookup("#modeLaunchStrip");
                        Bounds scrollBounds = scrollPane.localToScene(scrollPane.getLayoutBounds());
                        Bounds stripBounds = strip.localToScene(strip.getLayoutBounds());
                        assertTrue(stripBounds.getMaxX() <= scrollBounds.getMaxX() + 1.5,
                                "5-tile strip overflowed viewport in " + lang + "/" + theme);

                        List<String> fiveTileIds = List.of(
                                "#modeTileFsrsButton",
                                "#modeTileFlashcardsButton",
                                "#modeTileLearnButton",
                                "#modeTileTestButton",
                                "#modeTileExtraMATCHButton"
                        );
                        double previousMaxX = -1.0;
                        for (String tileId : fiveTileIds) {
                            Button tile = (Button) root.lookup(tileId);
                            assertNotNull(tile, "Missing tile: " + tileId);
                            Bounds tileBounds = tile.localToScene(tile.getLayoutBounds());
                            assertTrue(tileBounds.getWidth() >= 175.0,
                                    "Tile " + tileId + " too narrow in " + lang + "/" + theme
                                            + ": " + tileBounds.getWidth());
                            assertTrue(tileBounds.getMinX() >= previousMaxX - 0.5,
                                    "Tile " + tileId + " overlapped previous tile in " + lang + "/" + theme);
                            assertTrue(tileBounds.getMaxX() <= stripBounds.getMaxX() + 1.5,
                                    "Tile " + tileId + " overflowed strip in " + lang + "/" + theme);
                            previousMaxX = tileBounds.getMaxX();

                            Label titleLbl = (Label) root.lookup(tileId + "Title");
                            assertNotNull(titleLbl);
                            assertTrue(titleLbl.prefWidth(-1) <= titleLbl.getWidth() + 2.0,
                                    "Title truncated for " + tileId + " in " + lang + "/" + theme);
                        }

                        Label matchTitle = (Label) root.lookup("#modeTileExtraMATCHButtonTitle");
                        assertEquals("vi".equals(lang) ? "Ghép cặp" : "Match", matchTitle.getText());
                        return null;
                    });
                }
            }

            // Nhấp ô Match thứ 5 để liên kết sâu thẳng vào phiên Ghép cặp tính giờ
            runOnFxThread(() -> {
                Button matchTile = (Button) scene.getRoot().lookup("#modeTileExtraMATCHButton");
                matchTile.fire();
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> {
                MatchModeController match = getActiveMatchController(shell);
                return shell.getActiveSection() == NavigationSection.STUDY
                        && match != null
                        && match.getCurrentBoard() != null
                        && match.getCurrentBoard().playable()
                        && match.isTimerRunning();
            }));

            runOnFxThread(() -> {
                shell.requestCloseActiveSession();
                return null;
            });
        }
    }

    private static MatchModeController getActiveMatchController(MainShellController shell) {
        StudyWorkspaceController study = shell.getStudyWorkspaceController();
        if (study != null && study.getActiveModePane() instanceof MatchModeController matchController) {
            return matchController;
        }
        return null;
    }

    private static void waitUntil(Callable<Boolean> condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(12);
        while (System.nanoTime() < deadline) {
            if (Boolean.TRUE.equals(condition.call())) {
                return;
            }
            Thread.sleep(35);
        }
        assertTrue(Boolean.TRUE.equals(condition.call()), "Timed out waiting for expected Match Mode UI state");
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
