package com.senkoje.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.app.ApplicationContainer;
import com.senkoje.domain.model.Card;
import com.senkoje.domain.model.CardExample;
import com.senkoje.domain.model.CardMeaning;
import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.DefinitionLanguage;
import com.senkoje.domain.model.PracticeSession;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.practice.PracticeCard;
import com.senkoje.domain.practice.PracticeMode;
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
import com.senkoje.presentation.controller.study.FreeFlashcardController;
import com.senkoje.presentation.navigation.NavigationSection;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Kiểm thử tích hợp giao diện cho chế độ Thẻ ghi nhớ tự do kiểu Quizlet (FreeFlashcardController):
 * khởi chạy qua StudyWorkspaceController, lật thẻ bằng Space, phân loại Đã biết / Đang học,
 * lặp lại thẻ Đang học, trộn thẻ, đổi chiều mặt trước/sau, gắn sao lưu SQLite, lưu PracticeSession
 * (kể cả khi thoát giữa chừng), cách ly ngôn ngữ JA/EN, cổng TTS và chuyển đổi VI/EN cùng Dark/Light.
 */
class FreeFlashcardUiTest {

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
    void shouldLaunchFlipSortStarReviewStillLearningAndPersistPracticeSession(@TempDir Path tempDir)
            throws Exception {
        Path dbPath = tempDir.resolve("free-flashcards-core.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            container.getAppSettingsService().setLearningLanguage(TargetLanguage.JA);
            Deck deck = container.getDeckService().createDeck(
                    "JLPT N5 Core", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, null);
            Card card1 = container.getCardService().createCard(
                    deck.id(), CardType.VOCABULARY, "図書館", "としょかん", "thư viện",
                    "noun", ProficiencyLevel.JLPT_N5, null, null,
                    List.of(new CardMeaning(null, null, DefinitionLanguage.VI, "phòng đọc sách", 1)),
                    List.of(new CardExample(null, null, "図書館で本を読みます。", "Tôi đọc sách ở thư viện.", DefinitionLanguage.VI, 0))
            );
            container.getCardService().createCard(
                    deck.id(), CardType.VOCABULARY, "学校", "がっこう", "trường học",
                    "noun", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of()
            );
            container.getCardService().createCard(
                    deck.id(), CardType.VOCABULARY, "先生", "せんせい", "giáo viên",
                    "noun", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of()
            );

            AtomicReference<MainShellController> shellRef = new AtomicReference<>();
            Scene scene = runOnFxThread(() -> {
                MainShellController shell = new MainShellController(container);
                shellRef.set(shell);
                FXMLLoader loader = new FXMLLoader(MainShellController.class.getResource("/fxml/main-shell.fxml"));
                loader.setControllerFactory(type -> shell);
                Parent root = loader.load();
                Scene created = new Scene(root, 1280, 720);
                container.getThemeManager().registerScene(created);
                shell.openStudyForDeck(deck.id(), PracticeMode.FREE_FLASHCARD);
                return created;
            });

            waitUntil(() -> runOnFxThread(() -> {
                StudyWorkspaceController study = shellRef.get().getStudyWorkspaceController();
                return study != null
                        && study.getActiveModePane() instanceof FreeFlashcardController ffc
                        && ffc.isLoaded()
                        && ffc.hasActiveSession();
            }));

            FreeFlashcardController freeController = runOnFxThread(() ->
                    (FreeFlashcardController) shellRef.get().getStudyWorkspaceController().getActiveModePane());

            runOnFxThread(() -> {
                Parent root = scene.getRoot();
                root.applyCss();
                root.layout();

                // Kiểm tra nút Furigana hiện trong JA, mặc định TẮT và cách đọc ẩn trên mặt trước
                ToggleButton furiganaToggle = (ToggleButton) root.lookup("#freeFlashFuriganaButton");
                ToggleButton showReadingToggle = (ToggleButton) root.lookup("#freeFlashShowReadingButton");
                Label frontTerm = (Label) root.lookup("#freeFlashFrontTermLabel");
                Label frontReading = (Label) root.lookup("#freeFlashFrontReadingLabel");
                StackPane furiganaHost = (StackPane) root.lookup("#freeFlashFuriganaHost");
                Label counter = (Label) root.lookup("#freeFlashProgressCounterLabel");

                assertNotNull(furiganaToggle);
                assertNotNull(showReadingToggle);
                assertNotNull(frontTerm);
                assertNotNull(frontReading);
                assertNotNull(furiganaHost);
                assertNotNull(counter);

                assertTrue(furiganaToggle.isVisible() && furiganaToggle.isManaged());
                assertFalse(furiganaToggle.isSelected());
                assertFalse(showReadingToggle.isSelected());
                assertEquals("1 / 3", counter.getText());
                assertEquals("図書館", frontTerm.getText());
                assertFalse(frontReading.isVisible());
                assertFalse(frontReading.isManaged());
                assertFalse(furiganaHost.isVisible());

                // Bật Hiện cách đọc -> hiển thị としょかん trên mặt trước; tắt -> ẩn lại
                showReadingToggle.fire();
                assertTrue(frontReading.isVisible());
                assertEquals("としょかん", frontReading.getText());
                showReadingToggle.fire();
                assertFalse(frontReading.isVisible());

                // Bật Furigana -> hiển thị FuriganaView kèm nhãn ruby としょかん
                furiganaToggle.fire();
                assertTrue(furiganaHost.isVisible());
                assertFalse(frontTerm.isVisible());
                boolean hasRubyReading = furiganaHost.lookupAll(".furigana-ruby").stream()
                        .filter(Label.class::isInstance)
                        .map(Label.class::cast)
                        .anyMatch(label -> "としょかん".equals(label.getText()));
                assertTrue(hasRubyReading, "FuriganaView must render ruby reading above Kanji");
                furiganaToggle.fire();
                assertFalse(furiganaHost.isVisible());
                assertTrue(frontTerm.isVisible());

                // Nhấn phím Space để lật sang mặt sau
                scene.getRoot().fireEvent(new KeyEvent(
                        KeyEvent.KEY_PRESSED, " ", " ", KeyCode.SPACE, false, false, false, false));
                assertTrue(freeController.isCardFlipped());
                return null;
            });

            // Chờ hiệu ứng lật thẻ đạt điểm giữa để mặt sau hiển thị đầy đủ
            waitUntil(() -> runOnFxThread(() -> {
                VBox backPane = (VBox) scene.getRoot().lookup("#freeFlashBackPane");
                return backPane != null && backPane.isVisible();
            }));

            runOnFxThread(() -> {
                Parent root = scene.getRoot();
                root.applyCss();
                root.layout();

                Label backMeaning = (Label) root.lookup("#freeFlashBackMeaningLabel");
                Label backReading = (Label) root.lookup("#freeFlashBackReadingLabel");
                Node extraBlock = root.lookup("#freeFlashExtraMeaningsBlock");
                Node examplesBlock = root.lookup("#freeFlashExamplesBlock");
                Node kanjiSection = root.lookup("#freeFlashKanjiChipsSection");
                Button replayAudio = (Button) root.lookup("#freeFlashReplayAudioButton");

                assertNotNull(backMeaning);
                assertEquals("thư viện", backMeaning.getText());
                assertNotNull(backReading);
                assertEquals("としょかん", backReading.getText());
                assertNotNull(extraBlock);
                assertNotNull(examplesBlock);
                assertNotNull(kanjiSection);
                assertFalse(kanjiSection.lookupAll(".kanji-chip").isEmpty());
                assertNotNull(replayAudio);

                // Nhấn phím S để gắn sao thẻ hiện tại và lưu bền vững vào SQLite
                assertFalse(freeController.isCurrentCardStarred());
                scene.getRoot().fireEvent(new KeyEvent(
                        KeyEvent.KEY_PRESSED, "s", "s", KeyCode.S, false, false, false, false));
                assertTrue(freeController.isCurrentCardStarred());
                return null;
            });

            waitUntil(() -> container.getCardService().getCard(card1.id()).orElseThrow().starred());

            // Phân loại 3 thẻ: thẻ 1 -> Đang học (phím 1), thẻ 2 -> Đã biết (mũi tên Phải), thẻ 3 -> Đang học (mũi tên Trái)
            runOnFxThread(() -> {
                scene.getRoot().fireEvent(new KeyEvent(
                        KeyEvent.KEY_PRESSED, "1", "1", KeyCode.DIGIT1, false, false, false, false));
                assertEquals(1, freeController.getStillLearningCount());
                assertEquals(0, freeController.getKnowCount());
                assertEquals(1, freeController.getCurrentCardIndex());

                scene.getRoot().fireEvent(new KeyEvent(
                        KeyEvent.KEY_PRESSED, "", "", KeyCode.RIGHT, false, false, false, false));
                assertEquals(1, freeController.getStillLearningCount());
                assertEquals(1, freeController.getKnowCount());
                assertEquals(2, freeController.getCurrentCardIndex());

                scene.getRoot().fireEvent(new KeyEvent(
                        KeyEvent.KEY_PRESSED, "", "", KeyCode.LEFT, false, false, false, false));
                assertTrue(freeController.isSessionCompleted());
                assertEquals(2, freeController.getStillLearningCount());
                assertEquals(1, freeController.getKnowCount());
                return null;
            });

            // Xác minh bản ghi PracticeSession đã được lưu xuống SQLite kèm đúng target_language
            waitUntil(() -> !container.getPracticeSessionRepository().findByDeckId(deck.id()).isEmpty());
            List<PracticeSession> savedSessions = container.getPracticeSessionRepository().findByDeckId(deck.id());
            assertEquals(1, savedSessions.size());
            PracticeSession firstSaved = savedSessions.getFirst();
            assertEquals(PracticeSession.MODE_FREE_FLASHCARD, firstSaved.studyMode());
            assertEquals(TargetLanguage.JA, firstSaved.targetLanguage());
            assertEquals(deck.id(), firstSaved.deckId());
            assertEquals(3, firstSaved.totalItems());
            assertEquals(1, firstSaved.correctItems());

            // Nhấn "Ôn lại thẻ Đang học" -> chỉ nạp 2 thẻ Đang học và giữ nguyên trạng thái gắn sao của thẻ 1
            runOnFxThread(() -> {
                Parent root = scene.getRoot();
                VBox completePane = (VBox) root.lookup("#freeFlashCompletePane");
                Label knowVal = (Label) root.lookup("#freeFlashSummaryKnowValueLabel");
                Label learningVal = (Label) root.lookup("#freeFlashSummaryLearningValueLabel");
                Button reviewLearningBtn = (Button) root.lookup("#freeFlashReviewLearningButton");
                assertNotNull(completePane);
                assertTrue(completePane.isVisible());
                assertEquals("1", knowVal.getText());
                assertEquals("2", learningVal.getText());
                assertTrue(reviewLearningBtn.isVisible() && reviewLearningBtn.isManaged());

                reviewLearningBtn.fire();
                assertTrue(freeController.hasActiveSession());
                assertEquals(2, freeController.getTotalCardsInRound());
                assertEquals(card1.id(), freeController.getCurrentCard().cardId());
                assertTrue(freeController.isCurrentCardStarred());

                // Đánh dấu Đã biết cho cả 2 thẻ -> màn hình hoàn thành ẩn nút Ôn lại thẻ Đang học
                Button knowBtn = (Button) root.lookup("#freeFlashKnowButton");
                knowBtn.fire();
                knowBtn.fire();
                assertTrue(freeController.isSessionCompleted());
                assertEquals(2, freeController.getKnowCount());
                assertEquals(0, freeController.getStillLearningCount());
                assertFalse(reviewLearningBtn.isVisible());
                assertFalse(reviewLearningBtn.isManaged());

                // Nhấn Học lại tất cả -> khôi phục đủ 3 thẻ ban đầu
                Button restartAllBtn = (Button) root.lookup("#freeFlashRestartAllButton");
                restartAllBtn.fire();
                assertTrue(freeController.hasActiveSession());
                assertEquals(3, freeController.getTotalCardsInRound());
                return null;
            });

            waitUntil(() -> container.getPracticeSessionRepository().findByDeckId(deck.id()).size() == 2);
            runOnFxThread(() -> {
                shellRef.get().requestCloseActiveSession();
                return null;
            });
        }
    }

    @Test
    void shouldSupportAllDecksShuffleFlipSideAndPersistPartialSessionOnMidSessionExit(@TempDir Path tempDir)
            throws Exception {
        Path dbPath = tempDir.resolve("free-flashcards-all-decks.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            container.getAppSettingsService().setLearningLanguage(TargetLanguage.JA);
            Deck jaDeckA = container.getDeckService().createDeck(
                    "JA Set A", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, null);
            Deck jaDeckB = container.getDeckService().createDeck(
                    "JA Set B", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N4, null);
            Deck enDeck = container.getDeckService().createDeck(
                    "EN Isolated", TargetLanguage.EN, DefinitionLanguage.VI, ProficiencyLevel.CEFR_B1, null);

            container.getCardService().createCard(
                    jaDeckA.id(), CardType.VOCABULARY, "山", "やま", "núi",
                    "noun", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of());
            container.getCardService().createCard(
                    jaDeckA.id(), CardType.VOCABULARY, "川", "かわ", "sông",
                    "noun", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of());
            container.getCardService().createCard(
                    jaDeckB.id(), CardType.VOCABULARY, "海", "うみ", "biển",
                    "noun", ProficiencyLevel.JLPT_N4, null, null, List.of(), List.of());
            container.getCardService().createCard(
                    jaDeckB.id(), CardType.VOCABULARY, "空", "そら", "bầu trời",
                    "noun", ProficiencyLevel.JLPT_N4, null, null, List.of(), List.of());
            container.getCardService().createCard(
                    enDeck.id(), CardType.VOCABULARY, "ocean", "/ˈoʊ.ʃən/", "đại dương",
                    "noun", ProficiencyLevel.CEFR_B1, null, null, List.of(), List.of());

            AtomicReference<MainShellController> shellRef = new AtomicReference<>();
            Scene scene = runOnFxThread(() -> {
                MainShellController shell = new MainShellController(container);
                shellRef.set(shell);
                FXMLLoader loader = new FXMLLoader(MainShellController.class.getResource("/fxml/main-shell.fxml"));
                loader.setControllerFactory(type -> shell);
                Parent root = loader.load();
                Scene created = new Scene(root, 1280, 720);
                container.getThemeManager().registerScene(created);
                shell.openStudyForDeck(null, PracticeMode.FREE_FLASHCARD);
                return created;
            });

            waitUntil(() -> runOnFxThread(() -> {
                StudyWorkspaceController study = shellRef.get().getStudyWorkspaceController();
                return study != null
                        && study.getActiveModePane() instanceof FreeFlashcardController ffc
                        && ffc.isLoaded()
                        && ffc.hasActiveSession();
            }));

            FreeFlashcardController freeController = runOnFxThread(() ->
                    (FreeFlashcardController) shellRef.get().getStudyWorkspaceController().getActiveModePane());

            runOnFxThread(() -> {
                Parent root = scene.getRoot();
                root.applyCss();
                root.layout();

                // Chỉ nạp 4 thẻ tiếng Nhật, không bao giờ trộn thẻ tiếng Anh
                assertEquals(4, freeController.getTotalCardsInRound());
                assertTrue(freeController.getActiveQueueSnapshot().stream()
                        .allMatch(card -> card.targetLanguage() == TargetLanguage.JA));

                // Kiểm tra trộn thẻ làm thay đổi thứ tự và tắt trộn khôi phục đúng thứ tự gốc
                List<Long> originalOrder = freeController.getActiveQueueSnapshot().stream()
                        .map(PracticeCard::cardId)
                        .toList();
                ToggleButton shuffleBtn = (ToggleButton) root.lookup("#freeFlashShuffleButton");
                assertNotNull(shuffleBtn);
                shuffleBtn.fire();
                assertTrue(freeController.isShuffleEnabled());
                List<Long> shuffledOrder = freeController.getActiveQueueSnapshot().stream()
                        .map(PracticeCard::cardId)
                        .toList();
                assertNotEquals(originalOrder, shuffledOrder);

                shuffleBtn.fire();
                assertFalse(freeController.isShuffleEnabled());
                List<Long> restoredOrder = freeController.getActiveQueueSnapshot().stream()
                        .map(PracticeCard::cardId)
                        .toList();
                assertEquals(originalOrder, restoredOrder);

                // Kiểm tra đảo chiều Nghĩa trước -> mặt trước hiện nghĩa và ẩn cách đọc
                ToggleButton flipSideBtn = (ToggleButton) root.lookup("#freeFlashFlipSideButton");
                Label frontTerm = (Label) root.lookup("#freeFlashFrontTermLabel");
                Label frontReading = (Label) root.lookup("#freeFlashFrontReadingLabel");
                PracticeCard firstCard = freeController.getCurrentCard();
                flipSideBtn.fire();
                assertTrue(freeController.isMeaningFirst());
                assertEquals(firstCard.meaning(), frontTerm.getText());
                assertFalse(frontReading.isVisible());

                // Phân loại đúng 1 thẻ rồi chuyển sang Tổng quan giữa phiên -> lưu phiên dở dang (Hợp đồng 5)
                Button knowBtn = (Button) root.lookup("#freeFlashKnowButton");
                knowBtn.fire();
                assertEquals(1, freeController.getKnowCount());
                shellRef.get().navigateTo(NavigationSection.DASHBOARD);
                assertEquals(NavigationSection.DASHBOARD, shellRef.get().getActiveSection());
                assertNull(shellRef.get().getStudyWorkspaceController().getActiveModePane());
                return null;
            });

            waitUntil(() -> !container.getPracticeSessionRepository()
                    .findRecentByLanguage(TargetLanguage.JA, 10).isEmpty());
            List<PracticeSession> partialSessions = container.getPracticeSessionRepository()
                    .findRecentByLanguage(TargetLanguage.JA, 10);
            assertEquals(1, partialSessions.size());
            PracticeSession partial = partialSessions.getFirst();
            assertNull(partial.deckId());
            assertEquals(TargetLanguage.JA, partial.targetLanguage());
            assertEquals(PracticeSession.MODE_FREE_FLASHCARD, partial.studyMode());
            assertEquals(1, partial.totalItems());
            assertEquals(1, partial.correctItems());
        }
    }

    @Test
    void shouldIsolateEnglishModeGateAutoPlayVoicesAndSwitchViEnAndDarkLightThemes(@TempDir Path tempDir)
            throws Exception {
        Path dbPath = tempDir.resolve("free-flashcards-en-isolation.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            container.getAppSettingsService().setLearningLanguage(TargetLanguage.EN);
            Deck enDeck = container.getDeckService().createDeck(
                    "English B2", TargetLanguage.EN, DefinitionLanguage.VI, ProficiencyLevel.CEFR_B2, null);
            container.getCardService().createCard(
                    enDeck.id(), CardType.VOCABULARY, "resilient", "/rɪˈzɪl.jənt/", "kiên cường",
                    "adjective", ProficiencyLevel.CEFR_B2, null, null, List.of(), List.of());

            Deck jaDeck = container.getDeckService().createDeck(
                    "JA Voice Test", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, null);
            container.getCardService().createCard(
                    jaDeck.id(), CardType.VOCABULARY, "本", "ほん", "quyển sách",
                    "noun", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of());

            AtomicInteger spokenCount = new AtomicInteger(0);
            TtsService jaOnlyTts = new TtsService() {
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
                    spokenCount.incrementAndGet();
                    return new TtsPlaybackResult(true, "system", "tts.status.played", "");
                }

                @Override
                public void stop() {
                }
            };
            TtsManager ttsManager = new TtsManager(
                    container.getAppSettingsService(),
                    jaOnlyTts,
                    new UnsupportedTtsProvider(),
                    new UnsupportedTtsProvider()
            );

            StudyWorkspaceController studyController = new StudyWorkspaceController(
                    container.getStudySessionService(),
                    container.getDeckService(),
                    container.getAppSettingsService(),
                    ttsManager,
                    container.getKanjiLookupService(),
                    container.getLocalizationManager(),
                    container.getThemeManager(),
                    container.getBackgroundTaskExecutor(),
                    () -> { }
            );
            studyController.setCardService(container.getCardService());
            studyController.registerPracticeMode(PracticeMode.FREE_FLASHCARD, (request, onReturn) -> {
                FreeFlashcardController ffc = new FreeFlashcardController(
                        container.getPracticeSessionService(),
                        container.getDeckService(),
                        container.getCardService(),
                        ttsManager,
                        container.getKanjiLookupService(),
                        container.getDictionaryLookupService(),
                        container.getRadicalService(),
                        container.getFuriganaSegmentBuilder(),
                        container.getLocalizationManager(),
                        container.getThemeManager(),
                        container.getBackgroundTaskExecutor(),
                        container.getClock(),
                        onReturn,
                        () -> false,
                        null
                );
                FXMLLoader paneLoader = new FXMLLoader(
                        FreeFlashcardController.class.getResource("/fxml/study-free-flashcard-pane.fxml"));
                paneLoader.setControllerFactory(type -> ffc);
                try {
                    paneLoader.load();
                } catch (Exception ex) {
                    throw new RuntimeException(ex);
                }
                ffc.startSession(request);
                return ffc;
            });

            Scene scene = runOnFxThread(() -> {
                FXMLLoader loader = new FXMLLoader(
                        StudyWorkspaceController.class.getResource("/fxml/study-workspace-view.fxml"));
                loader.setControllerFactory(type -> studyController);
                Parent root = loader.load();
                Scene created = new Scene(root, 1280, 720);
                container.getThemeManager().registerScene(created);
                studyController.openStudyForDeck(enDeck.id(), PracticeMode.FREE_FLASHCARD);
                return created;
            });

            waitUntil(() -> runOnFxThread(() ->
                    studyController.getActiveModePane() instanceof FreeFlashcardController ffc
                            && ffc.isLoaded()
                            && ffc.hasActiveSession()));

            runOnFxThread(() -> {
                Parent root = scene.getRoot();
                root.applyCss();
                root.layout();

                ToggleButton furiganaBtn = (ToggleButton) root.lookup("#freeFlashFuriganaButton");
                ToggleButton autoPlayBtn = (ToggleButton) root.lookup("#freeFlashAutoPlayButton");
                ToggleButton showReadingBtn = (ToggleButton) root.lookup("#freeFlashShowReadingButton");
                Label frontReading = (Label) root.lookup("#freeFlashFrontReadingLabel");
                Button knowBtn = (Button) root.lookup("#freeFlashKnowButton");

                // Chế độ EN: ẩn hoàn toàn nút Furigana, ẩn IPA mặc định, khóa Tự phát âm khi không có giọng EN
                assertNotNull(furiganaBtn);
                assertFalse(furiganaBtn.isVisible());
                assertFalse(furiganaBtn.isManaged());
                assertTrue(autoPlayBtn.isDisabled());
                assertFalse(frontReading.isVisible());

                // Bật Hiện cách đọc -> hiển thị phiên âm IPA
                showReadingBtn.fire();
                assertTrue(frontReading.isVisible());
                assertEquals("/rɪˈzɪl.jənt/", frontReading.getText());

                // Lật thẻ -> không có chip chữ Hán ở mặt sau của thẻ tiếng Anh
                FreeFlashcardController ffc = (FreeFlashcardController) studyController.getActiveModePane();
                ffc.handleFlipCard();
                assertNull(root.lookup("#freeFlashKanjiChipsSection"));

                // Kiểm tra chuyển đổi song ngữ VI <-> EN trực tiếp và Dark <-> Light Mode không lỗi
                container.getLocalizationManager().setLanguage("en");
                assertEquals("Shuffle", ((ToggleButton) root.lookup("#freeFlashShuffleButton")).getText());
                assertTrue(knowBtn.getText().contains("Know"));

                container.getLocalizationManager().setLanguage("vi");
                assertEquals("Trộn thẻ", ((ToggleButton) root.lookup("#freeFlashShuffleButton")).getText());
                assertTrue(knowBtn.getText().contains("Đã biết"));

                container.getThemeManager().setTheme("light");
                root.applyCss();
                root.layout();
                assertTrue(scene.getStylesheets().stream().anyMatch(s -> s.contains("light-theme.css")));

                container.getThemeManager().setTheme("dark");
                root.applyCss();
                root.layout();
                assertTrue(scene.getStylesheets().stream().anyMatch(s -> s.contains("dark-theme.css")));

                studyController.requestCloseActiveSession();
                return null;
            });

            // Chuyển sang JA -> kiểm tra nút Tự phát âm TTS được mở khóa khi có giọng JA và phát âm khi bật
            runOnFxThread(() -> {
                container.getAppSettingsService().setLearningLanguage(TargetLanguage.JA);
                studyController.openStudyForDeck(jaDeck.id(), PracticeMode.FREE_FLASHCARD);
                return null;
            });

            waitUntil(() -> runOnFxThread(() ->
                    studyController.getActiveModePane() instanceof FreeFlashcardController ffc
                            && ffc.isLoaded()
                            && ffc.hasActiveSession()
                            && ffc.getActiveLanguage() == TargetLanguage.JA));

            runOnFxThread(() -> {
                Parent root = scene.getRoot();
                ToggleButton autoPlayBtn = (ToggleButton) root.lookup("#freeFlashAutoPlayButton");
                assertNotNull(autoPlayBtn);
                assertFalse(autoPlayBtn.isDisabled());
                autoPlayBtn.fire();
                assertTrue(autoPlayBtn.isSelected());
                return null;
            });

            waitUntil(() -> spokenCount.get() >= 1);
            runOnFxThread(() -> {
                studyController.requestCloseActiveSession();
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
