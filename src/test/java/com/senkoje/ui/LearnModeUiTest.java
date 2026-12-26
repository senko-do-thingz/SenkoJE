package com.senkoje.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.app.ApplicationContainer;
import com.senkoje.domain.model.Card;
import com.senkoje.domain.model.CardExample;
import com.senkoje.domain.model.CardLearnProgress;
import com.senkoje.domain.model.CardState;
import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.DefinitionLanguage;
import com.senkoje.domain.model.PracticeSession;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.ReviewLog;
import com.senkoje.domain.model.ReviewRating;
import com.senkoje.domain.model.ReviewState;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.practice.CardScope;
import com.senkoje.domain.practice.LearnPrompt;
import com.senkoje.domain.practice.LearnStepType;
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
import com.senkoje.presentation.controller.study.LearnModeController;
import com.senkoje.presentation.controller.study.PracticeLaunchRequest;
import com.senkoje.presentation.navigation.NavigationSection;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Random;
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
import javafx.scene.control.CheckBox;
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
 * Kiểm thử tích hợp giao diện cho chế độ Học thích ứng {@link LearnModeController}:
 * xác minh luồng Giai đoạn 1 trắc nghiệm ([1]-[4]) -> Giai đoạn 2 tự luận / TERM_TO_READING (JA)
 * -> màn hình tổng kết vòng và bàn giao an toàn sang FSRS-6 (giữ nguyên thẻ REVIEW đã ổn định),
 * thẻ GRAMMAR tự kiểm tra SELF_CHECK (trần mức HARD), dự phòng AUDIO_TO_TERM khi thiếu giọng đọc,
 * ghi đè "Tôi đã đúng" và gõ lại bắt buộc, điền khuyết Cloze, lưu SQLite tức thời,
 * cô lập ngôn ngữ JA/EN, ẩn cách đọc mặc định và chuyển đổi trực tiếp Dark/Light + VI/EN.
 */
class LearnModeUiTest {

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
    void shouldCompleteJaMcqToTermToReadingRoundAndHandoffOnlyNewCardsToFsrs(@TempDir Path tempDir)
            throws Exception {
        Instant now = LocalDate.of(2026, 12, 10).atTime(9, 30).atZone(VIETNAM_ZONE).toInstant();
        Clock fixedClock = Clock.fixed(now, VIETNAM_ZONE);
        Path dbPath = tempDir.resolve("learn-ja-round-handoff.db");

        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath, new AppDataPathResolver(), fixedClock)) {
            container.getAppSettingsService().setLearningLanguage(TargetLanguage.JA);

            Deck deck = container.getDeckService().createDeck(
                    "JLPT N5 Learn Core", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, null);
            Card card1New = container.getCardService().createCard(
                    deck.id(), CardType.VOCABULARY, "図書館", "としょかん", "thư viện",
                    "noun", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of());
            Card card2New = container.getCardService().createCard(
                    deck.id(), CardType.VOCABULARY, "学校", "がっこう", "trường học",
                    "noun", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of());
            Card card3Mature = container.getCardService().createCard(
                    deck.id(), CardType.VOCABULARY, "病院", "びょういん", "bệnh viện",
                    "noun", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of());

            // Thiết lập thẻ 3 ở trạng thái REVIEW đã ổn định với hạn ôn sau 12 ngày (tuyệt đối không được ôn sớm)
            Instant matureDueAt = now.plus(12, ChronoUnit.DAYS);
            ReviewState originalMatureState = new ReviewState(
                    card3Mature.id(), CardState.REVIEW, 28.0, 4.2, 0,
                    matureDueAt, now.minus(16, ChronoUnit.DAYS),
                    16.0, 28.0, 5, 0, now);
            container.getReviewStateRepository().save(originalMatureState);

            AtomicReference<MainShellController> shellRef = new AtomicReference<>();
            Scene scene = runOnFxThread(() -> {
                MainShellController shell = new MainShellController(container);
                shellRef.set(shell);
                FXMLLoader loader = new FXMLLoader(
                        MainShellController.class.getResource("/fxml/main-shell.fxml"));
                loader.setControllerFactory(type -> shell);
                Parent root = loader.load();
                Scene created = new Scene(root, 1280, 720);
                container.getThemeManager().registerScene(created);
                // Mở trực tiếp chế độ Learn qua MainShellController để kiểm thử luồng đăng ký thật
                shell.openStudyForDeck(deck.id(), PracticeMode.LEARN);
                return created;
            });

            waitUntil(() -> runOnFxThread(() -> {
                StudyWorkspaceController study = shellRef.get().getStudyWorkspaceController();
                return study != null
                        && study.getActiveModePane() instanceof LearnModeController learn
                        && learn.getDisplayedPrompt() != null;
            }));

            LearnModeController learnController = runOnFxThread(() ->
                    (LearnModeController) shellRef.get().getStudyWorkspaceController().getActiveModePane());

            // 1. Xác minh nút Hiện cách đọc mặc định TẮT và cách đọc bị ẩn trên câu hỏi đầu tiên
            runOnFxThread(() -> {
                Parent root = scene.getRoot();
                root.applyCss();
                root.layout();

                ToggleButton showReadingBtn = (ToggleButton) root.lookup("#learnShowReadingButton");
                Label readingLabel = (Label) root.lookup("#learnPromptReadingLabel");
                Button starBtn = (Button) root.lookup("#learnStarButton");
                assertNotNull(showReadingBtn);
                assertNotNull(readingLabel);
                assertNotNull(starBtn);

                assertFalse(showReadingBtn.isSelected());
                assertFalse(readingLabel.isVisible());

                // Bật Hiện cách đọc -> lộ cách đọc Kana ngay lập tức; tắt lại -> ẩn trở lại
                showReadingBtn.fire();
                assertTrue(showReadingBtn.isSelected());
                assertTrue(readingLabel.isVisible());
                assertFalse(readingLabel.getText().isBlank());

                showReadingBtn.fire();
                assertFalse(showReadingBtn.isSelected());
                assertFalse(readingLabel.isVisible());

                // Bấm gắn sao thẻ đang học và xác minh lưu xuống SQLite
                starBtn.fire();
                return null;
            });

            long firstCardId = runOnFxThread(() -> learnController.getDisplayedPrompt().card().cardId());
            waitUntil(() -> container.getCardService().getCard(firstCardId).orElseThrow().starred());

            // 2. Mở thanh Tùy chọn và chuyển sang chiều TERM_TO_READING (chỉ hiện trong chế độ JA)
            runOnFxThread(() -> {
                Parent root = scene.getRoot();
                ToggleButton optionsBtn = (ToggleButton) root.lookup("#learnOptionsButton");
                ToggleButton termToReadingBtn = (ToggleButton) root.lookup("#learnDirTermToReadingButton");
                CheckBox kanaRomajiCheck = (CheckBox) root.lookup("#learnAllowKanaRomajiCheckBox");
                assertNotNull(optionsBtn);
                assertNotNull(termToReadingBtn);
                assertNotNull(kanaRomajiCheck);

                optionsBtn.fire();
                assertTrue(termToReadingBtn.isVisible() && termToReadingBtn.isManaged());
                assertTrue(kanaRomajiCheck.isVisible() && kanaRomajiCheck.isManaged());
                termToReadingBtn.fire();
                return null;
            });

            // 3. Hoàn thành cả vòng 3 thẻ: Giai đoạn 1 dùng phím tắt [1]-[4], Giai đoạn 2 gõ Romaji/Katakana cho TERM_TO_READING
            int safetyGuard = 0;
            while (!runOnFxThread(learnController::isShowingSummary) && safetyGuard < 20) {
                safetyGuard++;
                runOnFxThread(() -> {
                    Parent root = scene.getRoot();
                    LearnPrompt prompt = learnController.getDisplayedPrompt();
                    assertNotNull(prompt);
                    if (prompt.stepType() == LearnStepType.MULTIPLE_CHOICE) {
                        int correctIdx = findCorrectChoiceIndex(prompt);
                        assertTrue(correctIdx >= 0);
                        KeyCode digitCode = KeyCode.valueOf("DIGIT" + (correctIdx + 1));
                        root.requestFocus();
                        root.fireEvent(new KeyEvent(
                                KeyEvent.KEY_PRESSED, "", "", digitCode, false, false, false, false));
                        Button continueBtn = (Button) root.lookup("#learnContinueButton");
                        assertNotNull(continueBtn);
                        assertTrue(continueBtn.isVisible());
                        continueBtn.fire();
                    } else {
                        assertEquals(LearnStepType.READING_INPUT, prompt.stepType());
                        TextField input = (TextField) root.lookup("#learnWrittenInputField");
                        Button checkBtn = (Button) root.lookup("#learnSubmitWrittenButton");
                        assertNotNull(input);
                        assertNotNull(checkBtn);
                        // Thử nhập Romaji cho 図書館 ("toshokan") để xác minh ReadingNormalizer hoạt động
                        String typed = "図書館".equals(prompt.card().term())
                                ? "toshokan"
                                : prompt.expectedAnswer();
                        input.setText(typed);
                        checkBtn.fire();
                        Button continueBtn = (Button) root.lookup("#learnContinueButton");
                        assertNotNull(continueBtn);
                        assertTrue(continueBtn.isVisible());
                        continueBtn.fire();
                    }
                    return null;
                });
            }

            assertTrue(runOnFxThread(learnController::isShowingSummary), "Should reach Round Summary");

            // 4. Chờ nút CTA bàn giao FSRS-6 hiện đúng 2 thẻ NEW (bỏ qua thẻ REVIEW ổn định)
            waitUntil(() -> runOnFxThread(() -> {
                Parent root = scene.getRoot();
                root.applyCss();
                root.layout();
                Button handoffBtn = (Button) root.lookup("#learnHandoffFsrsButton");
                return handoffBtn != null && handoffBtn.isVisible() && !handoffBtn.isDisabled();
            }));

            runOnFxThread(() -> {
                Button handoffBtn = (Button) scene.getRoot().lookup("#learnHandoffFsrsButton");
                assertNotNull(handoffBtn);
                assertTrue(handoffBtn.getText().contains("2"),
                        "Expected 2 eligible NEW cards in CTA text, got: " + handoffBtn.getText());
                handoffBtn.fire();
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> learnController.getLastHandoffResult() != null));

            // 5. Xác minh kết quả bàn giao FSRS-6 và độ nguyên vẹn của thẻ REVIEW ổn định trong SQLite
            runOnFxThread(() -> {
                var result = learnController.getLastHandoffResult();
                assertNotNull(result);
                assertEquals(2, result.eligibleCount());
                assertEquals(2, result.syncedCount());
                assertEquals(0, result.quotaSkippedCount());
                Label resultLbl = (Label) scene.getRoot().lookup("#learnFsrsHandoffResultLabel");
                assertNotNull(resultLbl);
                assertTrue(resultLbl.isVisible());
                assertTrue(resultLbl.getText().contains("2"));
                return null;
            });

            // Chờ hàng đợi ghi tuần tự hoàn tất vào SQLite
            waitUntil(() -> container.getCardLearnProgressRepository().findByCardId(card1New.id())
                    .map(p -> p.stage() == CardLearnProgress.STAGE_MASTERED).orElse(false)
                    && !container.getPracticeSessionRepository().findRecentByLanguage(TargetLanguage.JA, 5).isEmpty());

            // Kiểm tra 2 thẻ NEW đã rời trạng thái NEW, còn thẻ REVIEW ổn định giữ nguyên 100%
            ReviewState card1State = container.getReviewStateRepository().findByCardId(card1New.id()).orElseThrow();
            ReviewState card2State = container.getReviewStateRepository().findByCardId(card2New.id()).orElseThrow();
            ReviewState card3StateAfter = container.getReviewStateRepository().findByCardId(card3Mature.id()).orElseThrow();
            assertTrue(card1State.repetitions() >= 1);
            assertTrue(card2State.repetitions() >= 1);
            assertEquals(originalMatureState.repetitions(), card3StateAfter.repetitions());
            assertEquals(originalMatureState.stability(), card3StateAfter.stability(), 0.0001);
            assertEquals(originalMatureState.dueAt(), card3StateAfter.dueAt());

            // Xác minh practice_sessions ghi nhận đúng chế độ LEARN và ngôn ngữ đích JA
            List<PracticeSession> sessions = container.getPracticeSessionRepository()
                    .findRecentByLanguage(TargetLanguage.JA, 5);
            assertFalse(sessions.isEmpty());
            assertEquals(PracticeSession.MODE_LEARN, sessions.getFirst().studyMode());
            assertEquals(TargetLanguage.JA, sessions.getFirst().targetLanguage());
        }
    }

    @Test
    void shouldRenderGrammarSelfCheckWithoutFormulaTextFieldAndCapFsrsAtHard(@TempDir Path tempDir)
            throws Exception {
        Instant now = LocalDate.of(2026, 12, 10).atTime(10, 0).atZone(VIETNAM_ZONE).toInstant();
        Clock fixedClock = Clock.fixed(now, VIETNAM_ZONE);
        Path dbPath = tempDir.resolve("learn-grammar-selfcheck.db");

        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath, new AppDataPathResolver(), fixedClock)) {
            Deck deck = container.getDeckService().createDeck(
                    "JLPT N5 Grammar", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, null);
            Card grammarCard = container.getCardService().createCard(
                    deck.id(), CardType.GRAMMAR, "N1 は N2 です", "", "N1 là N2",
                    "grammar", ProficiencyLevel.JLPT_N5, null, null, List.of(),
                    List.of(new CardExample(null, null, "私は学生です。", "Tôi là học sinh.",
                            DefinitionLanguage.VI, 1)));

            LearnModeController controller = createStandaloneController(container, null, fixedClock);
            Scene scene = loadControllerScene(controller, container);

            runOnFxThread(() -> {
                controller.startSession(new PracticeLaunchRequest(
                        deck.id(), TargetLanguage.JA, PracticeMode.LEARN,
                        CardScope.ALL_ACTIVE, PromptDirection.TERM_TO_MEANING));
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> controller.getDisplayedPrompt() != null));

            runOnFxThread(() -> {
                Parent root = scene.getRoot();
                root.applyCss();
                root.layout();

                // Bộ 1 thẻ GRAMMAR (không kéo từ điển làm nhiễu) định tuyến thẳng sang SELF_CHECK, tuyệt đối không hiện ô gõ công thức
                assertEquals(LearnStepType.SELF_CHECK, controller.getDisplayedPrompt().stepType());
                VBox selfCheckBox = (VBox) root.lookup("#learnSelfCheckSectionBox");
                VBox writtenBox = (VBox) root.lookup("#learnWrittenSectionBox");
                Button revealBtn = (Button) root.lookup("#learnSelfCheckRevealButton");
                Button knewItBtn = (Button) root.lookup("#learnSelfCheckKnewItButton");
                assertNotNull(selfCheckBox);
                assertNotNull(writtenBox);
                assertNotNull(revealBtn);
                assertNotNull(knewItBtn);

                assertTrue(selfCheckBox.isVisible() && selfCheckBox.isManaged());
                assertFalse(writtenBox.isVisible());
                assertTrue(revealBtn.isVisible());

                revealBtn.fire();
                assertTrue(knewItBtn.isVisible());
                knewItBtn.fire();
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> {
                Parent root = scene.getRoot();
                root.applyCss();
                root.layout();
                Button handoffBtn = (Button) root.lookup("#learnHandoffFsrsButton");
                return controller.isShowingSummary() && handoffBtn != null && handoffBtn.isVisible()
                        && !handoffBtn.isDisabled();
            }));

            runOnFxThread(() -> {
                ((Button) scene.getRoot().lookup("#learnHandoffFsrsButton")).fire();
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> controller.getLastHandoffResult() != null));

            // Xác minh Hợp đồng 2: tự kiểm tra ngữ pháp giới hạn mức đánh giá FSRS-6 tối đa ở HARD
            List<ReviewLog> logs = container.getReviewLogRepository().findByCardId(grammarCard.id());
            assertEquals(1, logs.size());
            assertEquals(ReviewRating.HARD, logs.getFirst().rating());
        }
    }

    @Test
    void shouldShowAudioFallbackBannerWhenNoTtsVoiceAvailableAndAutoPlayWhenVoiceExists(@TempDir Path tempDir)
            throws Exception {
        Instant now = LocalDate.of(2026, 12, 10).atTime(11, 0).atZone(VIETNAM_ZONE).toInstant();
        Clock fixedClock = Clock.fixed(now, VIETNAM_ZONE);
        Path dbPath = tempDir.resolve("learn-audio-fallback.db");

        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath, new AppDataPathResolver(), fixedClock)) {
            Deck deck = container.getDeckService().createDeck(
                    "JA Audio Deck", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, null);
            Card card = container.getCardService().createCard(
                    deck.id(), CardType.VOCABULARY, "図書館", "としょかん", "thư viện",
                    "noun", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of());
            // Đặt sẵn Giai đoạn 1 để đi thẳng vào Giai đoạn 2 (AUDIO_INPUT)
            container.getPracticeSessionService().recordCardLearnProgress(
                    card.id(), CardLearnProgress.STAGE_FAMILIAR, true, now);

            // Trường hợp 1: listActiveVoices trả về rỗng -> hiện biểu ngữ dự phòng cùng nghĩa và cách đọc
            TtsManager emptyVoiceTts = new TtsManager(
                    container.getAppSettingsService(),
                    createFakeTtsService(List.of(), new AtomicInteger()),
                    new UnsupportedTtsProvider(),
                    new UnsupportedTtsProvider()
            );
            LearnModeController fallbackController = createStandaloneController(container, emptyVoiceTts, fixedClock);
            Scene fallbackScene = loadControllerScene(fallbackController, container);

            runOnFxThread(() -> {
                fallbackController.startSession(new PracticeLaunchRequest(
                        deck.id(), TargetLanguage.JA, PracticeMode.LEARN,
                        CardScope.ALL_ACTIVE, PromptDirection.AUDIO_TO_TERM));
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> fallbackController.getDisplayedPrompt() != null));

            runOnFxThread(() -> {
                Parent root = fallbackScene.getRoot();
                root.applyCss();
                root.layout();

                assertEquals(LearnStepType.AUDIO_INPUT, fallbackController.getDisplayedPrompt().stepType());
                Label fallbackBanner = (Label) root.lookup("#learnAudioFallbackBanner");
                Node audioHeroBox = root.lookup("#learnAudioHeroBox");
                Label promptMain = (Label) root.lookup("#learnPromptMainLabel");
                Label promptReading = (Label) root.lookup("#learnPromptReadingLabel");

                assertNotNull(fallbackBanner);
                assertNotNull(audioHeroBox);
                assertTrue(fallbackBanner.isVisible() && fallbackBanner.isManaged());
                assertFalse(audioHeroBox.isVisible());
                assertEquals("thư viện", promptMain.getText());
                assertTrue(promptReading.isVisible());
                assertEquals("としょかん", promptReading.getText());
                fallbackController.finishAndCleanup();
                return null;
            });

            // Trường hợp 2: có giọng đọc tiếng Nhật -> ẩn biểu ngữ dự phòng, hiện vùng nghe và tự động phát âm
            AtomicInteger speakCalls = new AtomicInteger(0);
            TtsManager availableVoiceTts = new TtsManager(
                    container.getAppSettingsService(),
                    createFakeTtsService(
                            List.of(new TtsVoice("Haruka", "Haruka (ja-JP)", TargetLanguage.JA)),
                            speakCalls),
                    new UnsupportedTtsProvider(),
                    new UnsupportedTtsProvider()
            );
            LearnModeController audioController = createStandaloneController(container, availableVoiceTts, fixedClock);
            Scene audioScene = loadControllerScene(audioController, container);

            runOnFxThread(() -> {
                audioController.startSession(new PracticeLaunchRequest(
                        deck.id(), TargetLanguage.JA, PracticeMode.LEARN,
                        CardScope.ALL_ACTIVE, PromptDirection.AUDIO_TO_TERM));
                return null;
            });

            waitUntil(() -> speakCalls.get() >= 1);

            runOnFxThread(() -> {
                Parent root = audioScene.getRoot();
                root.applyCss();
                root.layout();
                Label fallbackBanner = (Label) root.lookup("#learnAudioFallbackBanner");
                Node audioHeroBox = root.lookup("#learnAudioHeroBox");
                assertNotNull(fallbackBanner);
                assertNotNull(audioHeroBox);
                assertFalse(fallbackBanner.isVisible());
                assertTrue(audioHeroBox.isVisible() && audioHeroBox.isManaged());
                audioController.finishAndCleanup();
                return null;
            });
        }
    }

    @Test
    void shouldHandleOverrideTypoRetryClozeAndPersistProgress(@TempDir Path tempDir) throws Exception {
        Instant now = LocalDate.of(2026, 12, 10).atTime(12, 0).atZone(VIETNAM_ZONE).toInstant();
        Clock fixedClock = Clock.fixed(now, VIETNAM_ZONE);
        Path dbPath = tempDir.resolve("learn-override-cloze.db");

        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath, new AppDataPathResolver(), fixedClock)) {
            Deck deck = container.getDeckService().createDeck(
                    "JA Cloze & Override", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, null);
            Card card1 = container.getCardService().createCard(
                    deck.id(), CardType.VOCABULARY, "図書館", "としょかん", "thư viện",
                    "noun", ProficiencyLevel.JLPT_N5, null, null, List.of(),
                    List.of(new CardExample(null, null, "毎日図書館で勉強します。", "Mỗi ngày tôi học ở thư viện.",
                            DefinitionLanguage.VI, 1)));
            Card card2 = container.getCardService().createCard(
                    deck.id(), CardType.VOCABULARY, "学校", "がっこう", "trường học",
                    "noun", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of());

            container.getPracticeSessionService().recordCardLearnProgress(
                    card1.id(), CardLearnProgress.STAGE_FAMILIAR, true, now);
            container.getPracticeSessionService().recordCardLearnProgress(
                    card2.id(), CardLearnProgress.STAGE_FAMILIAR, true, now);

            LearnModeController controller = createStandaloneController(container, null, fixedClock);
            Scene scene = loadControllerScene(controller, container);

            runOnFxThread(() -> {
                controller.startSession(new PracticeLaunchRequest(
                        deck.id(), TargetLanguage.JA, PracticeMode.LEARN,
                        CardScope.ALL_ACTIVE, PromptDirection.TERM_TO_MEANING));
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> controller.getDisplayedPrompt() != null));

            // 1. Bật tùy chọn Cloze -> xác minh thẻ 1 hiển thị câu ví dụ che từ mục tiêu [____]
            runOnFxThread(() -> {
                Parent root = scene.getRoot();
                root.applyCss();
                root.layout();
                ((ToggleButton) root.lookup("#learnOptionsButton")).fire();
                CheckBox clozeCheck = (CheckBox) root.lookup("#learnEnableClozeCheckBox");
                assertNotNull(clozeCheck);
                clozeCheck.fire();
                root.applyCss();
                root.layout();

                LearnPrompt clozePrompt = controller.getDisplayedPrompt();
                assertNotNull(clozePrompt);
                assertTrue(clozePrompt.isCloze());
                Label promptMain = (Label) root.lookup("#learnPromptMainLabel");
                assertNotNull(promptMain);
                assertEquals("毎日[____]で勉強します。", promptMain.getText());

                // Gõ sai -> hiện khối gõ lại bắt buộc + nút Ghi đè; bấm Ghi đè "Tôi đã đúng" để đi tiếp mượt mà
                TextField writtenField = (TextField) root.lookup("#learnWrittenInputField");
                writtenField.setText("sai đáp án");
                ((Button) root.lookup("#learnSubmitWrittenButton")).fire();

                assertTrue(controller.isAwaitingTypoRetry());
                Button overrideBtn = (Button) root.lookup("#learnOverrideButton");
                Node retryBox = root.lookup("#learnRetryBox");
                assertTrue(overrideBtn.isVisible() && overrideBtn.isManaged());
                assertTrue(retryBox.isVisible());

                overrideBtn.fire();
                assertFalse(controller.isAwaitingTypoRetry());
                // Sau khi ghi đè thẻ 1, tự động chuyển ngay sang thẻ 2
                assertNotNull(controller.getDisplayedPrompt());
                assertEquals(card2.id(), controller.getDisplayedPrompt().card().cardId());

                // Thẻ 2: gõ sai -> kiểm tra lỗi gõ lại rồi gõ lại đúng để tiếp tục
                writtenField.setText("nhà ga");
                ((Button) root.lookup("#learnSubmitWrittenButton")).fire();
                assertTrue(controller.isAwaitingTypoRetry());

                TextField retryField = (TextField) root.lookup("#learnRetryInputField");
                Button retryCheckBtn = (Button) root.lookup("#learnRetryCheckButton");
                retryField.setText("sai nữa");
                retryCheckBtn.fire();
                assertTrue(controller.isAwaitingTypoRetry());
                assertTrue(root.lookup("#learnRetryErrorLabel").isVisible());

                retryField.setText("trường học");
                retryCheckBtn.fire();
                assertFalse(controller.isAwaitingTypoRetry());
                return null;
            });

            waitUntil(() -> container.getCardLearnProgressRepository().findByCardId(card1.id())
                    .map(p -> p.stage() == CardLearnProgress.STAGE_MASTERED).orElse(false));
            runOnFxThread(() -> {
                controller.finishAndCleanup();
                return null;
            });
        }
    }

    @Test
    void shouldIsolateJapaneseControlsInEnModeSupportThemeAndLocaleSwitchingAndSavePartialExit(@TempDir Path tempDir)
            throws Exception {
        Instant now = LocalDate.of(2026, 12, 10).atTime(13, 0).atZone(VIETNAM_ZONE).toInstant();
        Clock fixedClock = Clock.fixed(now, VIETNAM_ZONE);
        Path dbPath = tempDir.resolve("learn-en-isolation-theme-exit.db");

        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath, new AppDataPathResolver(), fixedClock)) {
            container.getAppSettingsService().setLearningLanguage(TargetLanguage.EN);
            Deck enDeck = container.getDeckService().createDeck(
                    "English B1 Vocab", TargetLanguage.EN, DefinitionLanguage.VI, ProficiencyLevel.CEFR_B1, null);
            Card en1 = container.getCardService().createCard(
                    enDeck.id(), CardType.VOCABULARY, "morning", "/ˈmɔːr.nɪŋ/", "buổi sáng",
                    "noun", ProficiencyLevel.CEFR_B1, null, null, List.of(), List.of());
            container.getCardService().createCard(
                    enDeck.id(), CardType.VOCABULARY, "evening", "/ˈiːv.nɪŋ/", "buổi tối",
                    "noun", ProficiencyLevel.CEFR_B1, null, null, List.of(), List.of());

            LearnModeController controller = createStandaloneController(container, null, fixedClock);
            Scene scene = loadControllerScene(controller, container);

            runOnFxThread(() -> {
                controller.startSession(new PracticeLaunchRequest(
                        enDeck.id(), TargetLanguage.EN, PracticeMode.LEARN,
                        CardScope.ALL_ACTIVE, PromptDirection.TERM_TO_READING));
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> controller.getDisplayedPrompt() != null));

            runOnFxThread(() -> {
                Parent root = scene.getRoot();
                root.applyCss();
                root.layout();

                // Trong chế độ EN: ẩn hoàn toàn TERM_TO_READING và tùy chọn Kana/Romaji
                ((ToggleButton) root.lookup("#learnOptionsButton")).fire();
                ToggleButton termToReadingBtn = (ToggleButton) root.lookup("#learnDirTermToReadingButton");
                CheckBox kanaRomajiCheck = (CheckBox) root.lookup("#learnAllowKanaRomajiCheckBox");
                ToggleButton showReadingBtn = (ToggleButton) root.lookup("#learnShowReadingButton");
                Label readingLabel = (Label) root.lookup("#learnPromptReadingLabel");

                assertFalse(termToReadingBtn.isVisible());
                assertFalse(termToReadingBtn.isManaged());
                assertFalse(kanaRomajiCheck.isVisible());
                assertFalse(kanaRomajiCheck.isManaged());

                // Phiên âm IPA bị ẩn mặc định cho tới khi bật Show Reading
                assertFalse(showReadingBtn.isSelected());
                assertFalse(readingLabel.isVisible());
                showReadingBtn.fire();
                assertTrue(readingLabel.isVisible());
                assertTrue(readingLabel.getText().contains("/"));

                // Kiểm tra chuyển đổi trực tiếp giữa Dark/Light và VI/EN không lỗi
                container.getThemeManager().setTheme("light");
                container.getLocalizationManager().setLanguage("en");
                root.applyCss();
                root.layout();
                Label badge = (Label) root.lookup("#learnModeBadgeLabel");
                assertEquals("Learn Mode", badge.getText());

                container.getLocalizationManager().setLanguage("vi");
                container.getThemeManager().setTheme("dark");
                root.applyCss();
                root.layout();
                assertEquals("Học thích ứng", badge.getText());

                // Trả lời đúng 1 câu trắc nghiệm rồi thoát giữa chừng (Hợp đồng 5)
                LearnPrompt current = controller.getDisplayedPrompt();
                int correctIdx = findCorrectChoiceIndex(current);
                ((Button) root.lookup("#learnMcqOption" + correctIdx)).fire();
                assertTrue(controller.confirmExitIfNeeded());
                controller.finishAndCleanup();
                return null;
            });

            // Xác minh tiến độ thẻ và phiên học dở dang đều đã lưu xuống SQLite
            waitUntil(() -> container.getCardLearnProgressRepository().findByCardId(en1.id()).isPresent()
                    && !container.getPracticeSessionRepository().findRecentByLanguage(TargetLanguage.EN, 5).isEmpty());

            CardLearnProgress savedProgress = container.getCardLearnProgressRepository()
                    .findByCardId(en1.id()).orElseThrow();
            assertEquals(CardLearnProgress.STAGE_FAMILIAR, savedProgress.stage());
            PracticeSession partialSession = container.getPracticeSessionRepository()
                    .findRecentByLanguage(TargetLanguage.EN, 5).getFirst();
            assertEquals(PracticeSession.MODE_LEARN, partialSession.studyMode());
            assertEquals(TargetLanguage.EN, partialSession.targetLanguage());
            assertEquals(1, partialSession.totalItems());
            assertEquals(1, partialSession.correctItems());
        }
    }

    private static LearnModeController createStandaloneController(
            ApplicationContainer container,
            TtsManager customTtsManager,
            Clock clock
    ) {
        LearnModeController controller = new LearnModeController(
                container.getPracticeSessionService(),
                container.getDeckService(),
                container.getCardService(),
                container.getAppSettingsService(),
                customTtsManager,
                container.getKanjiLookupService(),
                container.getDictionaryLookupService(),
                container.getRadicalService(),
                container.getLocalizationManager(),
                container.getThemeManager(),
                container.getBackgroundTaskExecutor(),
                clock,
                () -> {
                }
        );
        controller.setRandom(new Random(7L));
        return controller;
    }

    private static Scene loadControllerScene(LearnModeController controller, ApplicationContainer container)
            throws Exception {
        return runOnFxThread(() -> {
            FXMLLoader loader = new FXMLLoader(
                    LearnModeController.class.getResource("/fxml/study-learn-pane.fxml"));
            loader.setControllerFactory(type -> controller);
            Parent root = loader.load();
            Scene scene = new Scene(root, 1280, 720);
            container.getThemeManager().registerScene(scene);
            return scene;
        });
    }

    private static TtsService createFakeTtsService(List<TtsVoice> voices, AtomicInteger speakCounter) {
        return new TtsService() {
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
                return voices;
            }

            @Override
            public TtsPlaybackResult speak(TtsPlaybackRequest request) {
                speakCounter.incrementAndGet();
                return new TtsPlaybackResult(true, "system", "tts.status.played", "");
            }

            @Override
            public void stop() {
            }
        };
    }

    private static int findCorrectChoiceIndex(LearnPrompt prompt) {
        String expected = prompt.expectedAnswer().trim();
        List<String> choices = prompt.choices();
        for (int i = 0; i < choices.size(); i++) {
            if (choices.get(i).trim().equals(expected)) {
                return i;
            }
        }
        return -1;
    }

    private static void waitUntil(Callable<Boolean> condition) throws Exception {
        long deadline = System.currentTimeMillis() + 12_000L;
        while (System.currentTimeMillis() < deadline) {
            if (Boolean.TRUE.equals(condition.call())) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("Timed out waiting for asynchronous Learn mode UI state");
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
