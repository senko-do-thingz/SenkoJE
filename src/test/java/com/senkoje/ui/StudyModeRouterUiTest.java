package com.senkoje.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.app.ApplicationContainer;
import com.senkoje.domain.model.Card;
import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.DefinitionLanguage;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.practice.PracticeMode;
import com.senkoje.domain.practice.PromptDirection;
import com.senkoje.infrastructure.config.AppDataPathResolver;
import com.senkoje.infrastructure.tts.TtsAvailability;
import com.senkoje.infrastructure.tts.TtsManager;
import com.senkoje.infrastructure.tts.TtsPlaybackRequest;
import com.senkoje.infrastructure.tts.TtsPlaybackResult;
import com.senkoje.infrastructure.tts.TtsService;
import com.senkoje.infrastructure.tts.TtsVoice;
import com.senkoje.infrastructure.tts.UnsupportedTtsProvider;
import com.senkoje.presentation.controller.MainShellController;
import com.senkoje.presentation.controller.StudyWorkspaceController;
import com.senkoje.presentation.controller.study.PracticeLaunchRequest;
import com.senkoje.presentation.controller.study.StudyModePane;
import com.senkoje.presentation.navigation.NavigationSection;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Kiểm thử tích hợp giao diện cho bộ định tuyến StudyWorkspaceController,
 * FsrsStudyPaneController, lớp bảo vệ tiêu điểm TextInputControl, gắn sao thẻ,
 * gợi ý/ghi đè Dictation, cách ly TERM_TO_READING, khóa Toàn bộ bộ thẻ và chốt thoát phiên.
 */
class StudyModeRouterUiTest {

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
    void shouldGuardShortcutsInsideTextInputAndPersistStarToggleToSqlite(@TempDir Path tempDir) throws Exception {
        Path dbPath = tempDir.resolve("study-router-focus-star.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            Deck deck = container.getDeckService().createDeck(
                    "JLPT N5 Core", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, null);
            Card card = container.getCardService().createCard(
                    deck.id(), CardType.VOCABULARY, "図書館", "としょかん", "thư viện",
                    "noun", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of()
            );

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
            controller.setCardService(container.getCardService());

            Scene scene = runOnFxThread(() -> {
                FXMLLoader loader = new FXMLLoader(
                        StudyWorkspaceController.class.getResource("/fxml/study-workspace-view.fxml"));
                loader.setControllerFactory(type -> controller);
                Parent root = loader.load();
                Scene created = new Scene(root, 1100, 720);
                container.getThemeManager().registerScene(created);
                controller.setDictationMode(true);
                controller.startStudyForDeck(deck.id());
                return created;
            });

            waitUntil(() -> runOnFxThread(() -> controller.getCurrentSnapshot() != null
                    && !controller.getCurrentSnapshot().isCompleted()));

            runOnFxThread(() -> {
                Parent root = scene.getRoot();
                root.applyCss();
                root.layout();

                TextField inputField = (TextField) root.lookup("#dictationInputField");
                Button starButton = (Button) root.lookup("#studyStarCardButton");
                assertNotNull(inputField);
                assertNotNull(starButton);
                assertFalse(controller.getFsrsStudyPaneController().isCurrentCardStarred());

                // Khi tiêu điểm nằm trong TextField, các phím Space, 1 và S tuyệt đối không được kích hoạt phím tắt
                inputField.requestFocus();
                scene.getRoot().fireEvent(new KeyEvent(
                        KeyEvent.KEY_PRESSED, " ", " ", KeyCode.SPACE, false, false, false, false));
                scene.getRoot().fireEvent(new KeyEvent(
                        KeyEvent.KEY_PRESSED, "1", "1", KeyCode.DIGIT1, false, false, false, false));
                scene.getRoot().fireEvent(new KeyEvent(
                        KeyEvent.KEY_PRESSED, "s", "s", KeyCode.S, false, false, false, false));
                assertFalse(controller.isAnswerRevealed());
                assertEquals(0, controller.getCurrentSnapshot().completedReviews());
                assertFalse(controller.getFsrsStudyPaneController().isCurrentCardStarred());

                // Bấm trực tiếp nút gắn sao để cập nhật trạng thái tức thì và lưu vào SQLite
                starButton.fire();
                assertTrue(controller.getFsrsStudyPaneController().isCurrentCardStarred());
                assertTrue(starButton.getStyleClass().contains("study-star-button-active"));
                return null;
            });

            waitUntil(() -> container.getCardService().getCard(card.id()).orElseThrow().starred());

            // Chuyển tiêu điểm khỏi ô nhập liệu rồi bấm phím S để bỏ gắn sao và xác minh lưu SQLite
            runOnFxThread(() -> {
                Parent root = scene.getRoot();
                Node flashcard = root.lookup("#flashcardContainer");
                assertNotNull(flashcard);
                flashcard.requestFocus();
                scene.getRoot().fireEvent(new KeyEvent(
                        KeyEvent.KEY_PRESSED, "s", "s", KeyCode.S, false, false, false, false));
                assertFalse(controller.getFsrsStudyPaneController().isCurrentCardStarred());
                return null;
            });

            waitUntil(() -> !container.getCardService().getCard(card.id()).orElseThrow().starred());
            runOnFxThread(() -> {
                controller.finishActiveSessionIfNeeded();
                return null;
            });
        }
    }

    @Test
    void shouldSupportProgressiveDictationHintOverrideAndAudioFirstVoiceGating(@TempDir Path tempDir)
            throws Exception {
        Path dbPath = tempDir.resolve("study-router-dictation-upgrade.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            container.getAppSettingsService().setLearningLanguage(TargetLanguage.JA);
            Deck deck = container.getDeckService().createDeck(
                    "JLPT N5 Dictation", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, null);
            container.getCardService().createCard(
                    deck.id(), CardType.VOCABULARY, "図書館", "としょかん", "thư viện",
                    "noun", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of()
            );

            // Nhà cung cấp TTS giả chỉ có giọng tiếng Nhật (JA), không có giọng tiếng Anh (EN)
            TtsService fakeJaOnlySystem = new TtsService() {
                @Override
                public String getProviderId() {
                    return "system";
                }

                @Override
                public TtsAvailability checkAvailability() {
                    return new TtsAvailability(true, "system", "tts.status.ready", "Fake System");
                }

                @Override
                public List<TtsVoice> listVoices(TargetLanguage language) {
                    if (language == TargetLanguage.JA) {
                        return List.of(new TtsVoice("Haruka", "Haruka (ja-JP)", TargetLanguage.JA));
                    }
                    return List.of();
                }

                @Override
                public TtsPlaybackResult speak(TtsPlaybackRequest request) {
                    return new TtsPlaybackResult(true, "system", "tts.status.played", "");
                }

                @Override
                public void stop() {
                }
            };
            TtsManager ttsManager = new TtsManager(
                    container.getAppSettingsService(),
                    fakeJaOnlySystem,
                    new UnsupportedTtsProvider(),
                    new UnsupportedTtsProvider()
            );

            StudyWorkspaceController controller = new StudyWorkspaceController(
                    container.getStudySessionService(),
                    container.getDeckService(),
                    container.getAppSettingsService(),
                    ttsManager,
                    container.getLocalizationManager(),
                    container.getThemeManager(),
                    container.getBackgroundTaskExecutor(),
                    () -> {
                    }
            );
            controller.setCardService(container.getCardService());

            Scene scene = runOnFxThread(() -> {
                FXMLLoader loader = new FXMLLoader(
                        StudyWorkspaceController.class.getResource("/fxml/study-workspace-view.fxml"));
                loader.setControllerFactory(type -> controller);
                Parent root = loader.load();
                Scene created = new Scene(root, 1100, 720);
                container.getThemeManager().registerScene(created);
                controller.setDictationMode(true);
                controller.startStudyForDeck(deck.id());
                return created;
            });

            waitUntil(() -> runOnFxThread(() -> controller.getCurrentSnapshot() != null
                    && !controller.getCurrentSnapshot().isCompleted()));

            // Chờ kiểm tra giọng đọc TTS trên luồng nền hoàn tất để mở khóa nút Nghe trước cho tiếng Nhật
            waitUntil(() -> runOnFxThread(() -> {
                ToggleButton audioToggle = (ToggleButton) scene.getRoot().lookup("#dictationAudioFirstToggle");
                return audioToggle != null && audioToggle.isVisible() && !audioToggle.isDisabled();
            }));

            runOnFxThread(() -> {
                Parent root = scene.getRoot();
                root.applyCss();
                root.layout();
                Button hintButton = (Button) root.lookup("#dictationHintButton");
                Label hintLabel = (Label) root.lookup("#dictationHintLabel");
                TextField inputField = (TextField) root.lookup("#dictationInputField");
                Button overrideButton = (Button) root.lookup("#dictationOverrideButton");
                ToggleButton audioToggle = (ToggleButton) root.lookup("#dictationAudioFirstToggle");

                assertNotNull(hintButton);
                assertNotNull(hintLabel);
                assertNotNull(inputField);
                assertNotNull(overrideButton);
                assertNotNull(audioToggle);

                // Bước gợi ý 1: hiển thị cách đọc Kana; Bước 2: mở thêm ký tự đầu của Kanji
                assertFalse(hintLabel.isVisible());
                hintButton.fire();
                assertTrue(hintLabel.isVisible());
                assertTrue(hintLabel.getText().contains("としょかん"));

                hintButton.fire();
                assertTrue(hintLabel.getText().contains("図__"));

                // Gửi đáp án sai -> hiện nút Ghi đè "Tôi đã đúng"
                inputField.setText("としょかん");
                controller.handleSubmitDictation();
                assertNotNull(controller.getLastDictationResult());
                assertFalse(controller.getLastDictationResult().correct());
                assertTrue(overrideButton.isVisible() && overrideButton.isManaged());

                // Nhấn nút ghi đè -> chuyển kết quả sang đúng và ẩn nút ghi đè
                overrideButton.fire();
                assertTrue(controller.getLastDictationResult().correct());
                assertFalse(overrideButton.isVisible());
                assertFalse(overrideButton.isManaged());

                controller.finishActiveSessionIfNeeded();
                return null;
            });

            // Kiểm tra giọng đọc rỗng cho EN -> nút Audio-First phải bị vô hiệu hóa kèm chú giải
            Deck enDeck = container.getDeckService().createDeck(
                    "EN No Voice Deck", TargetLanguage.EN, DefinitionLanguage.VI, ProficiencyLevel.CEFR_B1, null);
            container.getCardService().createCard(
                    enDeck.id(), CardType.VOCABULARY, "achieve", "/əˈtʃiːv/", "đạt được",
                    "verb", ProficiencyLevel.CEFR_B1, null, null, List.of(), List.of()
            );
            runOnFxThread(() -> {
                controller.setDictationMode(true);
                controller.startStudyForDeck(enDeck.id());
                return null;
            });
            waitUntil(() -> runOnFxThread(() -> controller.getCurrentSnapshot() != null
                    && !controller.getCurrentSnapshot().isCompleted()
                    && controller.getCurrentSnapshot().currentCard() != null
                    && controller.getCurrentSnapshot().currentCard().deck().targetLanguage() == TargetLanguage.EN));
            runOnFxThread(() -> {
                Parent root = scene.getRoot();
                root.applyCss();
                root.layout();
                ToggleButton audioToggle = (ToggleButton) root.lookup("#dictationAudioFirstToggle");
                assertNotNull(audioToggle);
                assertTrue(audioToggle.isVisible());
                assertTrue(audioToggle.isDisabled());
                assertNotNull(audioToggle.getTooltip());
                assertFalse(audioToggle.getTooltip().getText().isBlank());
                controller.finishActiveSessionIfNeeded();
                return null;
            });
        }
    }

    @Test
    void shouldBlockNavigationAndWindowCloseWhenConfirmExitReturnsFalse(@TempDir Path tempDir) throws Exception {
        Path dbPath = tempDir.resolve("study-router-exit-guard.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            Deck deck = container.getDeckService().createDeck(
                    "JLPT N4 Test Deck", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N4, null);
            container.getCardService().createCard(
                    deck.id(), CardType.VOCABULARY, "約束", "やくそく", "lời hứa",
                    "noun", ProficiencyLevel.JLPT_N4, null, null, List.of(), List.of()
            );

            AtomicBoolean allowExit = new AtomicBoolean(false);
            AtomicBoolean activeSessionFlag = new AtomicBoolean(true);
            AtomicInteger cleanupCalls = new AtomicInteger(0);
            AtomicInteger nonEscapeKeyCalls = new AtomicInteger(0);
            AtomicReference<PracticeLaunchRequest> capturedRequest = new AtomicReference<>();

            runOnFxThread(() -> {
                MainShellController shellController = new MainShellController(container);
                FXMLLoader loader = new FXMLLoader(
                        MainShellController.class.getResource("/fxml/main-shell.fxml"));
                loader.setControllerFactory(type -> shellController);
                Parent root = loader.load();
                Scene scene = new Scene(root, 1280, 720);
                container.getThemeManager().registerScene(scene);

                // Điều hướng sang Không gian ôn tập và đăng ký chế độ Test giả lập có xác nhận thoát
                shellController.navigateTo(NavigationSection.STUDY);
                StudyWorkspaceController studyController = shellController.getStudyWorkspaceController();
                assertNotNull(studyController);

                TextField testAnswerInput = new TextField();
                VBox mockTestRoot = new VBox(testAnswerInput);
                StudyModePane mockTestPane = new StudyModePane() {
                    @Override
                    public Node getRootNode() {
                        return mockTestRoot;
                    }

                    @Override
                    public boolean hasActiveSession() {
                        return activeSessionFlag.get();
                    }

                    @Override
                    public boolean confirmExitIfNeeded() {
                        return allowExit.get();
                    }

                    @Override
                    public void finishAndCleanup() {
                        activeSessionFlag.set(false);
                        cleanupCalls.incrementAndGet();
                    }

                    @Override
                    public boolean handleKeyEvent(KeyEvent event) {
                        if (event.getCode() != KeyCode.ESCAPE) {
                            nonEscapeKeyCalls.incrementAndGet();
                            return true;
                        }
                        return false;
                    }

                    @Override
                    public void refreshLocalization() {
                    }
                };

                studyController.registerPracticeMode(PracticeMode.TEST, (request, onReturn) -> {
                    capturedRequest.set(request);
                    activeSessionFlag.set(true);
                    return mockTestPane;
                });

                // Liên kết sâu mở chế độ Test cho bộ thẻ cụ thể
                shellController.openStudyForDeck(deck.id(), PracticeMode.TEST);
                assertNotNull(capturedRequest.get());
                assertEquals(deck.id(), capturedRequest.get().deckId());
                assertEquals(PracticeMode.TEST, capturedRequest.get().mode());
                assertEquals(mockTestPane, studyController.getActiveModePane());

                // Kiểm tra lớp bảo vệ tiêu điểm cho TextField bên trong chế độ Test tùy biến
                testAnswerInput.requestFocus();
                scene.getRoot().fireEvent(new KeyEvent(
                        KeyEvent.KEY_PRESSED, " ", " ", KeyCode.SPACE, false, false, false, false));
                scene.getRoot().fireEvent(new KeyEvent(
                        KeyEvent.KEY_PRESSED, "1", "1", KeyCode.DIGIT1, false, false, false, false));
                scene.getRoot().fireEvent(new KeyEvent(
                        KeyEvent.KEY_PRESSED, "s", "s", KeyCode.S, false, false, false, false));
                assertEquals(0, nonEscapeKeyCalls.get());

                // Khi confirmExitIfNeeded() trả về false: cả điều hướng thanh bên lẫn đóng cửa sổ đều bị chặn
                shellController.navigateTo(NavigationSection.DASHBOARD);
                assertEquals(NavigationSection.STUDY, shellController.getActiveSection());
                assertEquals(0, cleanupCalls.get());
                assertEquals(mockTestPane, studyController.getActiveModePane());

                assertFalse(shellController.requestCloseActiveSession());
                assertEquals(0, cleanupCalls.get());
                assertEquals(mockTestPane, studyController.getActiveModePane());

                // Khi người dùng xác nhận đồng ý thoát: điều hướng sang Tổng quan thành công và gọi dọn dẹp
                allowExit.set(true);
                shellController.navigateTo(NavigationSection.DASHBOARD);
                assertEquals(NavigationSection.DASHBOARD, shellController.getActiveSection());
                assertEquals(1, cleanupCalls.get());
                assertNull(studyController.getActiveModePane());

                // Mở lại Test và kiểm tra requestCloseActiveSession() cho luồng đóng cửa sổ (X)
                shellController.openStudyForDeck(deck.id(), PracticeMode.TEST);
                allowExit.set(false);
                assertFalse(shellController.requestCloseActiveSession());
                assertEquals(1, cleanupCalls.get());

                allowExit.set(true);
                assertTrue(shellController.requestCloseActiveSession());
                assertEquals(2, cleanupCalls.get());
                assertNull(studyController.getActiveModePane());
                return null;
            });
        }
    }

    @Test
    void shouldIsolateTermToReadingByLanguageAndDisableAllDecksForLearnAndTest(@TempDir Path tempDir)
            throws Exception {
        Path dbPath = tempDir.resolve("study-router-launcher-rules.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            container.getAppSettingsService().setLearningLanguage(TargetLanguage.JA);
            Deck jaDeck = container.getDeckService().createDeck(
                    "JLPT N5 Set", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, null);
            Card card1 = container.getCardService().createCard(
                    jaDeck.id(), CardType.VOCABULARY, "学校", "がっこう", "trường học",
                    "noun", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of()
            );
            container.getCardService().setStarred(card1.id(), true);

            Deck enDeck = container.getDeckService().createDeck(
                    "English B1 Set", TargetLanguage.EN, DefinitionLanguage.VI, ProficiencyLevel.CEFR_B1, null);
            container.getCardService().createCard(
                    enDeck.id(), CardType.VOCABULARY, "resilient", "/rɪˈzɪl.jənt/", "kiên cường",
                    "adjective", ProficiencyLevel.CEFR_B1, null, null, List.of(), List.of()
            );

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
            controller.setCardService(container.getCardService());

            Scene scene = runOnFxThread(() -> {
                FXMLLoader loader = new FXMLLoader(
                        StudyWorkspaceController.class.getResource("/fxml/study-workspace-view.fxml"));
                loader.setControllerFactory(type -> controller);
                Parent root = loader.load();
                Scene created = new Scene(root, 1280, 720);
                container.getThemeManager().registerScene(created);
                controller.refresh();
                return created;
            });

            waitUntil(() -> runOnFxThread(() -> {
                Parent root = scene.getRoot();
                root.applyCss();
                root.layout();
                return root.lookup("#launcherAllDecksRow") != null;
            }));

            runOnFxThread(() -> {
                Parent root = scene.getRoot();
                root.applyCss();
                root.layout();
                ToggleButton termToReadingButton = (ToggleButton) root.lookup("#directionTermToReadingButton");
                ToggleButton freeFlashcardButton = (ToggleButton) root.lookup("#freeFlashcardModeButton");
                ToggleButton learnButton = (ToggleButton) root.lookup("#learnModeButton");
                ToggleButton testButton = (ToggleButton) root.lookup("#testModeButton");
                ToggleButton fsrsButton = (ToggleButton) root.lookup("#fsrsReviewModeButton");

                assertNotNull(termToReadingButton);
                assertNotNull(freeFlashcardButton);
                assertNotNull(learnButton);
                assertNotNull(testButton);
                assertNotNull(fsrsButton);

                // Trong chế độ học JA: TERM_TO_READING hiển thị đầy đủ
                assertTrue(termToReadingButton.isVisible());
                assertTrue(termToReadingButton.isManaged());
                termToReadingButton.fire();
                assertEquals(PromptDirection.TERM_TO_READING, controller.getSelectedPromptDirection());

                // FSRS Review và Free Flashcards cho phép chọn "Tất cả bộ thẻ"
                Node allDecksFsrs = root.lookup("#launcherAllDecksRow");
                assertNotNull(allDecksFsrs);
                assertFalse(allDecksFsrs.isDisabled());

                freeFlashcardButton.fire();
                root.applyCss();
                root.layout();
                Node allDecksFree = root.lookup("#launcherAllDecksRow");
                assertNotNull(allDecksFree);
                assertFalse(allDecksFree.isDisabled());

                // Chế độ Learn và Test bắt buộc vô hiệu hóa "Tất cả bộ thẻ" (Hợp đồng 5)
                learnButton.fire();
                root.applyCss();
                root.layout();
                Node allDecksLearn = root.lookup("#launcherAllDecksRow");
                assertNotNull(allDecksLearn);
                assertTrue(allDecksLearn.isDisabled());

                testButton.fire();
                root.applyCss();
                root.layout();
                Node allDecksTest = root.lookup("#launcherAllDecksRow");
                assertNotNull(allDecksTest);
                assertTrue(allDecksTest.isDisabled());

                // Chuyển ngôn ngữ đang học sang EN -> ẩn hoàn toàn TERM_TO_READING và tự chuyển chiều mặc định
                container.getAppSettingsService().setLearningLanguage(TargetLanguage.EN);
                assertFalse(termToReadingButton.isVisible());
                assertFalse(termToReadingButton.isManaged());
                assertEquals(PromptDirection.TERM_TO_MEANING, controller.getSelectedPromptDirection());

                // Chuyển lại sang JA -> hiển thị lại TERM_TO_READING
                container.getAppSettingsService().setLearningLanguage(TargetLanguage.JA);
                assertTrue(termToReadingButton.isVisible());
                assertTrue(termToReadingButton.isManaged());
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
        throw new AssertionError("Timed out waiting for asynchronous JavaFX UI state");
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
