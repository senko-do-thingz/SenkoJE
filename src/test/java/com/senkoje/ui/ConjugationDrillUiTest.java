package com.senkoje.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.app.ApplicationContainer;
import com.senkoje.application.service.AppSettingsService;
import com.senkoje.domain.conjugation.ConjugationForm;
import com.senkoje.domain.conjugation.ConjugationRule;
import com.senkoje.domain.conjugation.WordClass;
import com.senkoje.domain.model.CardState;
import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.DefinitionLanguage;
import com.senkoje.domain.model.PracticeSession;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.practice.CardScope;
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
import com.senkoje.presentation.controller.study.ConjugationDrillController;
import com.senkoje.presentation.controller.study.PracticeLaunchRequest;
import com.senkoje.presentation.navigation.NavigationSection;
import com.senkoje.presentation.theme.ThemeManager;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Bounds;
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
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Kiểm thử tích hợp giao diện cho Chế độ Luyện chia thể tiếng Nhật (ConjugationDrillController):
 * thẻ cấu hình, đếm thẻ đủ điều kiện / không hỗ trợ trên luồng nền, chấm đúng/sai, gợi ý từng chữ Kana (Tab),
 * ghi đè đáp án, xác nhận thoát Esc, lưu practice_sessions không ghi FSRS/card_learn_progress,
 * luyện lại câu sai, ẩn ô khởi chạy ở chế độ EN, chuyển chủ đề Dark/Light và ngôn ngữ VI/EN,
 * cùng lớp bảo vệ tiêu điểm TextInputControl.
 */
class ConjugationDrillUiTest {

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
    void shouldDefineAllConjugationRuleFormAndWordClassKeysInBothLocales(@TempDir Path tempDir) throws Exception {
        Path dbPath = tempDir.resolve("conjugation-i18n.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            for (String lang : List.of("vi", "en")) {
                container.getLocalizationManager().setLanguage(lang);
                for (ConjugationRule rule : ConjugationRule.values()) {
                    String text = container.getLocalizationManager().get(rule.localizationKey());
                    assertFalse(text.isBlank(), "Blank rule text for " + rule + " in " + lang);
                    assertFalse(text.contains("\u2013") || text.contains("\u2014"));
                }
                for (ConjugationForm form : ConjugationForm.values()) {
                    String key = "conjugation.form." + form.name().toLowerCase(Locale.ROOT);
                    assertFalse(container.getLocalizationManager().get(key).isBlank(),
                            "Blank form label for " + form + " in " + lang);
                }
                for (WordClass wordClass : WordClass.values()) {
                    String key = "conjugation.wordClass." + wordClass.name().toLowerCase(Locale.ROOT);
                    assertFalse(container.getLocalizationManager().get(key).isBlank(),
                            "Blank wordClass label for " + wordClass + " in " + lang);
                }
            }
        }
    }

    @Test
    void shouldCountEligibleCardsRunFullDrillHintOverridePersistAndRetryMissed(@TempDir Path tempDir)
            throws Exception {
        Path dbPath = tempDir.resolve("conjugation-full-flow.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            container.getAppSettingsService().setLearningLanguage(TargetLanguage.JA);
            Deck deck = container.getDeckService().createDeck(
                    "JLPT N5 Verbs",
                    TargetLanguage.JA,
                    DefinitionLanguage.VI,
                    ProficiencyLevel.JLPT_N5,
                    "Conjugation drill test deck"
            );
            // 3 từ đủ điều kiện (Ichidan, Godan, I-Adjective) + 2 danh từ không hỗ trợ + 1 thẻ GRAMMAR bị bỏ qua
            container.getCardService().createCard(
                    deck.id(), CardType.VOCABULARY, "食べる", "たべる", "ăn",
                    "verb", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of()
            );
            container.getCardService().createCard(
                    deck.id(), CardType.VOCABULARY, "書く", "かく", "viết",
                    "verb", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of()
            );
            container.getCardService().createCard(
                    deck.id(), CardType.VOCABULARY, "高い", "たかい", "cao, đắt",
                    "i_adjective", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of()
            );
            container.getCardService().createCard(
                    deck.id(), CardType.VOCABULARY, "図書館", "としょかん", "thư viện",
                    "noun", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of()
            );
            container.getCardService().createCard(
                    deck.id(), CardType.VOCABULARY, "猫", "ねこ", "con mèo",
                    "noun", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of()
            );
            container.getCardService().createCard(
                    deck.id(), CardType.GRAMMAR, "～ている", null, "đang làm gì",
                    "grammar", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of()
            );

            // Nhà cung cấp TTS giả có giọng JA để kiểm tra nút phát âm đáp án tùy chọn chạy ngoài luồng FX
            AtomicReference<String> spokenText = new AtomicReference<>();
            AtomicBoolean spokenOffFx = new AtomicBoolean(false);
            TtsService fakeJaTts = new TtsService() {
                @Override
                public String getProviderId() {
                    return "system";
                }

                @Override
                public TtsAvailability checkAvailability() {
                    return new TtsAvailability(true, "system", "tts.status.ready", "Fake JA");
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
                    spokenOffFx.set(!Platform.isFxApplicationThread());
                    spokenText.set(request.text());
                    return new TtsPlaybackResult(true, "system", "tts.status.played", "");
                }

                @Override
                public void stop() {
                }
            };
            TtsManager ttsManager = new TtsManager(
                    container.getAppSettingsService(),
                    fakeJaTts,
                    new UnsupportedTtsProvider(),
                    new UnsupportedTtsProvider()
            );

            ConjugationDrillController controller = new ConjugationDrillController(
                    container.getPracticeSessionService(),
                    container.getDeckService(),
                    container.getAppSettingsService(),
                    ttsManager,
                    container.getWordClassResolver(),
                    container.getFuriganaSegmentBuilder(),
                    container.getLocalizationManager(),
                    container.getThemeManager(),
                    container.getBackgroundTaskExecutor(),
                    container.getClock(),
                    () -> {
                    }
            );
            controller.setRandomSupplier(() -> new Random(42L));

            Scene scene = runOnFxThread(() -> {
                FXMLLoader loader = new FXMLLoader(
                        ConjugationDrillController.class.getResource("/fxml/study-conjugation-pane.fxml"));
                loader.setControllerFactory(type -> controller);
                Parent root = loader.load();
                Scene created = new Scene(root, 1048, 720);
                container.getThemeManager().registerScene(created);
                controller.initializeForLaunch(new PracticeLaunchRequest(
                        deck.id(),
                        TargetLanguage.JA,
                        PracticeMode.CONJUGATION,
                        CardScope.ALL_ACTIVE,
                        PromptDirection.DICTIONARY_TO_FORM
                ));
                return created;
            });

            // 1. Chờ phân loại WordClass trên luồng nền hoàn tất: 3 đủ điều kiện / 2 không hỗ trợ
            waitUntil(() -> runOnFxThread(() -> !controller.isResolvingPool() && controller.getEligibleCount() == 3));

            runOnFxThread(() -> {
                Parent root = scene.getRoot();
                root.applyCss();
                root.layout();

                assertEquals(3, controller.getEligibleCount());
                assertEquals(2, controller.getUnsupportedCount());
                assertTrue(controller.isJaTtsAvailable());

                Label eligibility = (Label) root.lookup("#conjugationEligibilityLabel");
                assertTrue(eligibility.getText().contains("3"));
                assertTrue(eligibility.getText().contains("2"));

                // Chỉ chọn duy nhất thể TE_FORM để có đúng 3 câu hỏi (1 câu cho mỗi từ đủ điều kiện)
                for (ConjugationForm form : ConjugationForm.allDrillForms()) {
                    CheckBox box = (CheckBox) root.lookup("#formCheckBox_" + form.name());
                    assertNotNull(box, "Missing checkbox for form: " + form);
                    box.setSelected(form == ConjugationForm.TE_FORM);
                }
                for (ConjugationForm nonDrillForm : List.of(
                        ConjugationForm.DICTIONARY,
                        ConjugationForm.MASU_STEM,
                        ConjugationForm.ADVERBIAL,
                        ConjugationForm.PRENOMINAL
                )) {
                    assertNull(
                            root.lookup("#formCheckBox_" + nonDrillForm.name()),
                            "Non-drill form must not appear in Conjugation Drill setup: " + nonDrillForm
                    );
                }

                Button startBtn = (Button) root.lookup("#conjugationStartButton");
                assertFalse(startBtn.isDisabled());
                startBtn.fire();
                assertTrue(controller.isShowingActiveDrill());
                return null;
            });

            // 2. Câu 1: dùng Tab mở gợi ý 2 lần (mỗi lần thêm 1 chữ Kana), rồi nhập đáp án chuẩn -> Đúng + TTS
            String q1ExpectedSurface = runOnFxThread(() -> {
                Parent root = scene.getRoot();
                root.applyCss();
                root.layout();

                ConjugationDrillController.DrillQuestion q1 = controller.getCurrentQuestion();
                assertNotNull(q1);
                assertNotNull(root.lookup("#conjugationDictionaryFuriganaView"));

                TextField answerField = (TextField) root.lookup("#conjugationAnswerField");
                Label hintLabel = (Label) root.lookup("#conjugationHintLabel");
                assertFalse(hintLabel.isVisible());

                // Nhấn Tab lần 1 -> hiện 1 ký tự Kana đầu tiên
                answerField.fireEvent(new KeyEvent(
                        KeyEvent.KEY_PRESSED, "\t", "\t", KeyCode.TAB, false, false, false, false));
                assertTrue(hintLabel.isVisible());
                String reading = q1.canonical().reading();
                assertTrue(hintLabel.getText().contains(reading.substring(0, 1) + "_"));

                // Nhấn Tab lần 2 -> hiện 2 ký tự Kana đầu tiên
                answerField.fireEvent(new KeyEvent(
                        KeyEvent.KEY_PRESSED, "\t", "\t", KeyCode.TAB, false, false, false, false));
                assertTrue(hintLabel.getText().contains(reading.substring(0, 2)));

                // Nhập đáp án đúng và kiểm tra phản hồi + giải thích quy tắc + nút TTS
                answerField.setText(q1.canonical().surface());
                controller.handleSubmitOrContinue();

                assertNotNull(controller.getCurrentAttempt());
                assertTrue(controller.getCurrentAttempt().effectiveCorrect());

                Label ruleLabel = (Label) root.lookup("#conjugationFeedbackRuleLabel");
                assertEquals(
                        container.getLocalizationManager().get(q1.canonical().rule().localizationKey()),
                        ruleLabel.getText()
                );
                Button overrideBtn = (Button) root.lookup("#conjugationOverrideButton");
                assertFalse(overrideBtn.isVisible());

                Button speakBtn = (Button) root.lookup("#conjugationSpeakAnswerButton");
                assertTrue(speakBtn.isVisible() && speakBtn.isManaged());
                speakBtn.fire();
                return q1.canonical().surface();
            });

            waitUntil(() -> q1ExpectedSurface.equals(spokenText.get()));
            assertTrue(spokenOffFx.get(), "TTS playback must run off the JavaFX Application Thread");

            // 3. Câu 2: nhập sai -> hiện nút Ghi đè -> bấm "Tôi đã đúng" -> chuyển sang đúng
            runOnFxThread(() -> {
                controller.handleNextQuestion();
                Parent root = scene.getRoot();
                TextField answerField = (TextField) root.lookup("#conjugationAnswerField");
                answerField.setText("まちがい");
                controller.handleSubmitOrContinue();

                assertFalse(controller.getCurrentAttempt().effectiveCorrect());
                Button overrideBtn = (Button) root.lookup("#conjugationOverrideButton");
                assertTrue(overrideBtn.isVisible() && overrideBtn.isManaged());

                overrideBtn.fire();
                assertTrue(controller.getCurrentAttempt().effectiveCorrect());
                assertTrue(controller.getCurrentAttempt().overridden());
                assertFalse(overrideBtn.isVisible());
                return null;
            });

            // 4. Câu 3: nhập sai (không ghi đè) -> kết thúc sang màn hình Tổng kết
            runOnFxThread(() -> {
                controller.handleNextQuestion();
                Parent root = scene.getRoot();
                TextField answerField = (TextField) root.lookup("#conjugationAnswerField");
                answerField.setText("だめ");
                controller.handleSubmitOrContinue();
                assertFalse(controller.getCurrentAttempt().effectiveCorrect());

                controller.handleNextQuestion();
                assertTrue(controller.isShowingSummary());
                return null;
            });

            // 5. Xác minh practice_sessions được lưu với CONJUGATION + DICTIONARY_TO_FORM, và 0 bản ghi FSRS/learn
            waitUntil(() -> runOnFxThread(() -> controller.getLastSavedSession() != null));

            PracticeSession saved = runOnFxThread(controller::getLastSavedSession);
            assertEquals(deck.id(), saved.deckId());
            assertEquals(TargetLanguage.JA, saved.targetLanguage());
            assertEquals(PracticeSession.MODE_CONJUGATION, saved.studyMode());
            assertEquals(PracticeSession.DIRECTION_DICTIONARY_TO_FORM, saved.promptDirection());
            assertEquals(3, saved.totalItems());
            assertEquals(2, saved.correctItems());

            assertTrue(
                    container.getReviewLogRepository()
                            .findByReviewedAtBetween(Instant.EPOCH, Instant.now().plusSeconds(3600))
                            .isEmpty(),
                    "Conjugation drill must never write FSRS review logs"
            );
            assertTrue(
                    container.getReviewStateRepository().findByDeckId(deck.id()).values().stream()
                            .allMatch(state -> state.state() == CardState.NEW
                                    && state.repetitions() == 0
                                    && state.lastReviewedAt() == null),
                    "Conjugation drill must never modify FSRS review states"
            );
            assertTrue(container.getCardLearnProgressRepository().findByDeckId(deck.id()).isEmpty(),
                    "Conjugation drill must never write card_learn_progress");

            // 6. Xác minh màn hình tổng kết hiển thị điểm số, thống kê thể, câu sai và nút Retry missed
            runOnFxThread(() -> {
                Parent root = scene.getRoot();
                root.applyCss();
                root.layout();

                Label scoreLabel = (Label) root.lookup("#conjugationSummaryScoreLabel");
                assertEquals("67%", scoreLabel.getText());
                assertNotNull(root.lookup("#formBreakdownPill_TE_FORM"));

                Label unsupportedLabel = (Label) root.lookup("#conjugationSummaryUnsupportedLabel");
                assertTrue(unsupportedLabel.isVisible());
                assertTrue(unsupportedLabel.getText().contains("2"));

                Button retryBtn = (Button) root.lookup("#conjugationRetryMissedButton");
                assertTrue(retryBtn.isVisible() && retryBtn.isManaged());
                retryBtn.fire();

                assertTrue(controller.isShowingActiveDrill());
                assertEquals("Câu 1 / 1", ((Label) root.lookup("#conjugationProgressLabel")).getText());
                return null;
            });
        }
    }

    @Test
    void shouldDisableStartWhenZeroEligibleCards(@TempDir Path tempDir) throws Exception {
        Path dbPath = tempDir.resolve("conjugation-zero-eligible.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            Deck deck = container.getDeckService().createDeck(
                    "Nouns Only Deck", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, null);
            container.getCardService().createCard(
                    deck.id(), CardType.VOCABULARY, "学校", "がっこう", "trường học",
                    "noun", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of()
            );
            container.getCardService().createCard(
                    deck.id(), CardType.VOCABULARY, "先生", "せんせい", "giáo viên",
                    "noun", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of()
            );

            ConjugationDrillController controller = new ConjugationDrillController(
                    container.getPracticeSessionService(),
                    container.getDeckService(),
                    container.getAppSettingsService(),
                    null,
                    container.getWordClassResolver(),
                    container.getFuriganaSegmentBuilder(),
                    container.getLocalizationManager(),
                    container.getThemeManager(),
                    container.getBackgroundTaskExecutor(),
                    container.getClock(),
                    () -> {
                    }
            );

            Scene scene = runOnFxThread(() -> {
                FXMLLoader loader = new FXMLLoader(
                        ConjugationDrillController.class.getResource("/fxml/study-conjugation-pane.fxml"));
                loader.setControllerFactory(type -> controller);
                Parent root = loader.load();
                Scene created = new Scene(root, 1048, 720);
                container.getThemeManager().registerScene(created);
                controller.initializeForLaunch(new PracticeLaunchRequest(
                        deck.id(),
                        TargetLanguage.JA,
                        PracticeMode.CONJUGATION,
                        CardScope.ALL_ACTIVE,
                        PromptDirection.DICTIONARY_TO_FORM
                ));
                return created;
            });

            waitUntil(() -> runOnFxThread(() -> !controller.isResolvingPool() && controller.getUnsupportedCount() == 2));

            runOnFxThread(() -> {
                Parent root = scene.getRoot();
                root.applyCss();
                root.layout();
                assertEquals(0, controller.getEligibleCount());
                assertEquals(2, controller.getUnsupportedCount());
                Button startBtn = (Button) root.lookup("#conjugationStartButton");
                Label validationLabel = (Label) root.lookup("#conjugationSetupValidationLabel");
                assertTrue(startBtn.isDisabled());
                assertTrue(validationLabel.isVisible() && validationLabel.isManaged());
                assertFalse(validationLabel.getText().isBlank());
                return null;
            });
        }
    }

    @Test
    void shouldHideTileAndPillInEnModeGuardFocusAndSwitchThemeLocaleAt1280x720(@TempDir Path tempDir)
            throws Exception {
        Path dbPath = tempDir.resolve("conjugation-shell-isolation.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            container.getAppSettingsService().setLearningLanguage(TargetLanguage.JA);
            Deck jaDeck = container.getDeckService().createDeck(
                    "JLPT N5 Practice", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, null);
            container.getCardService().createCard(
                    jaDeck.id(), CardType.VOCABULARY, "食べる", "たべる", "ăn",
                    "verb", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of()
            );
            container.getCardService().createCard(
                    jaDeck.id(), CardType.VOCABULARY, "行く", "いく", "đi",
                    "verb", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of()
            );

            Deck enDeck = container.getDeckService().createDeck(
                    "English B1 Practice", TargetLanguage.EN, DefinitionLanguage.VI, ProficiencyLevel.CEFR_B1, null);
            container.getCardService().createCard(
                    enDeck.id(), CardType.VOCABULARY, "achieve", "/əˈtʃiːv/", "đạt được",
                    "verb", ProficiencyLevel.CEFR_B1, null, null, List.of(), List.of()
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
                shell.openDeckDetail(jaDeck.id());
                return created;
            });

            // 1. Trên bộ thẻ JA: ô Luyện chia thể phải hiển thị và liên kết sâu được
            waitUntil(() -> runOnFxThread(() -> {
                scene.getRoot().applyCss();
                scene.getRoot().layout();
                Button tile = (Button) scene.getRoot().lookup("#modeTileExtraCONJUGATIONButton");
                return tile != null && tile.isVisible() && !tile.isDisabled();
            }));

            runOnFxThread(() -> {
                Button tile = (Button) scene.getRoot().lookup("#modeTileExtraCONJUGATIONButton");
                tile.fire();
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> {
                StudyWorkspaceController study = shell.getStudyWorkspaceController();
                return shell.getActiveSection() == NavigationSection.STUDY
                        && study != null
                        && study.getActiveModePane() instanceof ConjugationDrillController drill
                        && !drill.isResolvingPool()
                        && drill.getEligibleCount() == 2;
            }));

            // 2. Xác minh chuyển chủ đề Dark/Light và ngôn ngữ VI/EN trực tiếp tại 1280x720 không tràn ngang
            ConjugationDrillController drillController = runOnFxThread(() ->
                    (ConjugationDrillController) shell.getStudyWorkspaceController().getActiveModePane());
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

                        Label setupTitle = (Label) root.lookup("#conjugationSetupTitleLabel");
                        assertEquals(
                                "vi".equals(lang)
                                        ? "Cấu hình luyện chia thể tiếng Nhật"
                                        : "Configure Conjugation Drill",
                                setupTitle.getText()
                        );
                        Node setupCard = root.lookup("#conjugationSetupCard");
                        Bounds cardBounds = setupCard.localToScene(setupCard.getLayoutBounds());
                        assertTrue(cardBounds.getMaxX() <= 1280.0 + 1.5,
                                "Setup card overflowed 1280px viewport in " + lang + "/" + theme);
                        return null;
                    });
                }
            }

            // 3. Bắt đầu phiên chia thể, kiểm tra lớp bảo vệ TextInputControl và chốt xác nhận thoát Esc
            AtomicBoolean confirmExit = new AtomicBoolean(false);
            runOnFxThread(() -> {
                drillController.setExitConfirmationHandler(confirmExit::get);
                Button startBtn = (Button) scene.getRoot().lookup("#conjugationStartButton");
                startBtn.fire();
                assertTrue(drillController.isShowingActiveDrill());

                Parent root = scene.getRoot();
                TextField answerField = (TextField) root.lookup("#conjugationAnswerField");
                answerField.requestFocus();

                // Phím thường (Space, R, 1) khi đang gõ trong ô nhập không được kích hoạt phím tắt router
                scene.getRoot().fireEvent(new KeyEvent(
                        KeyEvent.KEY_PRESSED, " ", " ", KeyCode.SPACE, false, false, false, false));
                scene.getRoot().fireEvent(new KeyEvent(
                        KeyEvent.KEY_PRESSED, "r", "r", KeyCode.R, false, false, false, false));
                assertNull(drillController.getCurrentAttempt());

                // Trả lời 1 câu rồi nhấn Esc: khi người dùng hủy xác nhận -> ở lại phiên
                answerField.setText(drillController.getCurrentQuestion().canonical().surface());
                drillController.handleSubmitOrContinue();
                assertNotNull(drillController.getCurrentAttempt());

                scene.getRoot().fireEvent(new KeyEvent(
                        KeyEvent.KEY_PRESSED, "", "", KeyCode.ESCAPE, false, false, false, false));
                assertTrue(drillController.isShowingActiveDrill());

                // Khi xác nhận thoát -> quay về màn hình chọn sạch sẽ
                confirmExit.set(true);
                scene.getRoot().fireEvent(new KeyEvent(
                        KeyEvent.KEY_PRESSED, "", "", KeyCode.ESCAPE, false, false, false, false));
                assertNull(shell.getStudyWorkspaceController().getActiveModePane());
                return null;
            });

            // 4. Kiểm tra nút Chia thể hiển thị trong Study Launcher ở JA và bị ẩn hoàn toàn khi chuyển sang EN
            runOnFxThread(() -> {
                ToggleButton conjPill = (ToggleButton) scene.getRoot().lookup("#conjugationModeButton");
                assertNotNull(conjPill);
                assertTrue(conjPill.isVisible() && conjPill.isManaged());

                container.getAppSettingsService().setLearningLanguage(TargetLanguage.EN);
                scene.getRoot().applyCss();
                scene.getRoot().layout();
                assertFalse(conjPill.isVisible());
                assertFalse(conjPill.isManaged());

                // Mở Deck Detail cho bộ thẻ EN -> ô Luyện chia thể không được xuất hiện
                shell.openDeckDetail(enDeck.id());
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> {
                Label title = (Label) scene.getRoot().lookup("#deckDetailTitleLabel");
                return title != null && "English B1 Practice".equals(title.getText());
            }));

            runOnFxThread(() -> {
                Node enConjugationTile = scene.getRoot().lookup("#modeTileExtraCONJUGATIONButton");
                assertTrue(enConjugationTile == null || !enConjugationTile.isVisible(),
                        "Conjugation tile must be hidden for EN decks");
                return null;
            });
        }
    }

    private static void waitUntil(Callable<Boolean> condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (System.nanoTime() < deadline) {
            if (Boolean.TRUE.equals(condition.call())) {
                return;
            }
            Thread.sleep(40);
        }
        assertTrue(Boolean.TRUE.equals(condition.call()), "Timed out waiting for expected UI state");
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
