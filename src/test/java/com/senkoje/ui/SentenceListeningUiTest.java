package com.senkoje.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.app.ApplicationContainer;
import com.senkoje.application.service.AppSettingsService;
import com.senkoje.domain.model.CardExample;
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
import com.senkoje.presentation.controller.DeckDetailController;
import com.senkoje.presentation.controller.StudyWorkspaceController;
import com.senkoje.presentation.controller.study.PracticeLaunchRequest;
import com.senkoje.presentation.controller.study.SentenceListeningController;
import com.senkoje.presentation.theme.ThemeManager;
import com.senkoje.presentation.theme.VectorIconHelper.Icon;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.VBox;
import javafx.scene.text.TextFlow;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Kiểm thử tích hợp giao diện cho chế độ Luyện nghe câu (SentenceListeningController),
 * bao gồm phân chế độ Nghe chép câu (JA/EN), Nghe chọn nghĩa 4 phương án, chặn bắt buộc khi thiếu giọng TTS,
 * phím tắt phát lại R / phát chậm 0.75x Shift+R kèm hủy phát âm cũ, lưu practice_sessions không ghi FSRS-6,
 * cách ly ngôn ngữ JA/EN, và chuyển đổi trực tiếp Dark/Light + VI/EN ở kích thước 1280x720.
 */
class SentenceListeningUiTest {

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
    void shouldRunJapaneseDictationWithKanaAcceptanceReplayShortcutsAndPersistSessionWithoutFsrs(
            @TempDir Path tempDir
    ) throws Exception {
        Path dbPath = tempDir.resolve("listening-ja-dictation.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            container.getAppSettingsService().setLearningLanguage(TargetLanguage.JA);
            Deck jaDeck = container.getDeckService().createDeck(
                    "JLPT N5 Listening",
                    TargetLanguage.JA,
                    DefinitionLanguage.VI,
                    ProficiencyLevel.JLPT_N5,
                    null
            );
            container.getCardService().createCard(
                    jaDeck.id(), CardType.VOCABULARY, "図書館", "としょかん", "thư viện",
                    "noun", ProficiencyLevel.JLPT_N5, null, null, List.of(),
                    List.of(
                            new CardExample(null, null, "今日は図書館で本を読みます。", "Hôm nay tôi đọc sách ở thư viện.",
                                    DefinitionLanguage.VI, 0),
                            new CardExample(null, null, "本です", "Đây là sách.",
                                    DefinitionLanguage.VI, 1) // Quá ngắn (< 4 ký tự) -> bị lọc
                    )
            );
            container.getCardService().createCard(
                    jaDeck.id(), CardType.VOCABULARY, "学校", "がっこう", "trường học",
                    "noun", ProficiencyLevel.JLPT_N5, null, null, List.of(),
                    List.of(
                            new CardExample(null, null, "毎日学校へ行きます。", "Mỗi ngày tôi đi đến trường.",
                                    DefinitionLanguage.VI, 0)
                    )
            );

            RecordingTtsService fakeTts = new RecordingTtsService(Set.of(TargetLanguage.JA));
            try (TtsManager ttsManager = createTtsManager(container, fakeTts)) {

            StudyWorkspaceController router = new StudyWorkspaceController(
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
            router.setCardService(container.getCardService());

            AtomicReference<SentenceListeningController> controllerRef = new AtomicReference<>();
            router.registerPracticeMode(PracticeMode.LISTENING, (request, onReturn) -> {
                SentenceListeningController ctrl = new SentenceListeningController(
                        container.getPracticeSessionService(),
                        container.getDeckService(),
                        container.getAppSettingsService(),
                        ttsManager,
                        container.getJapaneseTokenizerService(),
                        container.getLocalizationManager(),
                        container.getThemeManager(),
                        container.getBackgroundTaskExecutor(),
                        container.getClock(),
                        onReturn,
                        () -> {
                        },
                        new com.senkoje.domain.practice.SentenceDictationGrader(),
                        new Random(7),
                        0L
                );
                try {
                    FXMLLoader loader = new FXMLLoader(
                            SentenceListeningController.class.getResource("/fxml/study-listening-pane.fxml"));
                    loader.setControllerFactory(type -> ctrl);
                    loader.load();
                } catch (Exception ex) {
                    throw new RuntimeException(ex);
                }
                ctrl.initializeForLaunch(request);
                controllerRef.set(ctrl);
                return ctrl;
            });

            Scene scene = runOnFxThread(() -> {
                FXMLLoader loader = new FXMLLoader(
                        StudyWorkspaceController.class.getResource("/fxml/study-workspace-view.fxml"));
                loader.setControllerFactory(type -> router);
                Parent root = loader.load();
                Scene created = new Scene(root, 1280, 720);
                container.getThemeManager().registerScene(created);
                router.openStudyForDeck(jaDeck.id(), PracticeMode.LISTENING);
                return created;
            });

            waitUntil(() -> runOnFxThread(() -> {
                scene.getRoot().applyCss();
                scene.getRoot().layout();
                Node setupPane = scene.getRoot().lookup("#listeningSetupPane");
                Button startBtn = (Button) scene.getRoot().lookup("#startListeningButton");
                return setupPane != null && setupPane.isVisible() && startBtn != null && !startBtn.isDisabled();
            }));

            // Bắt đầu phiên Nghe chép câu
            runOnFxThread(() -> {
                Label avail = (Label) scene.getRoot().lookup("#listeningSetupAvailabilityLabel");
                assertTrue(avail.getText().contains("2"), "Should report 2 eligible JA sentences");
                ((Button) scene.getRoot().lookup("#startListeningButton")).fire();
                return null;
            });

            waitUntil(() -> fakeTts.requests.size() >= 1);
            assertTrue(fakeTts.spokenOffFx.get(), "TTS must run off JavaFX Application Thread");

            // Kiểm tra phím tắt R (tốc độ thường) và Shift+R (phát chậm 0.75x) khi tiêu điểm ngoài TextField
            int beforeReplayCount = fakeTts.requests.size();
            runOnFxThread(() -> {
                Node stageCard = scene.getRoot().lookup("#listeningStageCard");
                stageCard.requestFocus();
                scene.getRoot().fireEvent(new KeyEvent(
                        KeyEvent.KEY_PRESSED, "r", "r", KeyCode.R, false, false, false, false));
                return null;
            });
            waitUntil(() -> fakeTts.requests.size() >= beforeReplayCount + 1);
            assertEquals(1.0, fakeTts.requests.get(fakeTts.requests.size() - 1).speechRate(), 0.01);

            int beforeSlowCount = fakeTts.requests.size();
            runOnFxThread(() -> {
                Node stageCard = scene.getRoot().lookup("#listeningStageCard");
                stageCard.requestFocus();
                scene.getRoot().fireEvent(new KeyEvent(
                        KeyEvent.KEY_PRESSED, "R", "R", KeyCode.R, true, false, false, false));
                return null;
            });
            waitUntil(() -> fakeTts.requests.size() >= beforeSlowCount + 1);
            assertEquals(0.75, fakeTts.requests.get(fakeTts.requests.size() - 1).speechRate(), 0.01);

            // Bảo vệ tiêu điểm: gõ phím R khi tiêu điểm nằm trong TextField tuyệt đối không kích hoạt phát lại
            int countBeforeFocusGuard = fakeTts.requests.size();
            runOnFxThread(() -> {
                TextField input = (TextField) scene.getRoot().lookup("#listeningDictationInputField");
                input.requestFocus();
                scene.getRoot().fireEvent(new KeyEvent(
                        KeyEvent.KEY_PRESSED, "r", "r", KeyCode.R, false, false, false, false));
                return null;
            });
            Thread.sleep(120);
            assertEquals(countBeforeFocusGuard, fakeTts.requests.size(),
                    "Pressing R inside TextField must not trigger replay shortcut");

            // Câu 1: nhập bằng Kana thuần túy để kiểm tra chấp nhận Kana cho câu Kanji (qua Kuromoji nền)
            SentenceListeningController ctrl = controllerRef.get();
            String firstSentence = runOnFxThread(() -> ctrl.getCurrentPrompt().sentence());
            String firstKanaAnswer = firstSentence.contains("図書館")
                    ? "きょうはとしょかんでほんをよみます"
                    : "まいにちがっこうへいきます";

            runOnFxThread(() -> {
                TextField input = (TextField) scene.getRoot().lookup("#listeningDictationInputField");
                input.setText(firstKanaAnswer);
                ((Button) scene.getRoot().lookup("#listeningSubmitDictationButton")).fire();
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> {
                scene.getRoot().applyCss();
                scene.getRoot().layout();
                Node feedback = scene.getRoot().lookup("#listeningFeedbackBox");
                return feedback != null && feedback.isVisible();
            }));

            int stopCountBeforeNext = fakeTts.stopCalls.get();
            runOnFxThread(() -> {
                assertEquals(1, ctrl.getSessionResults().size());
                assertTrue(ctrl.getSessionResults().get(0).passed(),
                        "Pure Kana reading must pass Japanese sentence dictation");
                TextFlow diffFlow = (TextFlow) scene.getRoot().lookup("#listeningDiffTextFlow");
                assertFalse(diffFlow.getChildren().isEmpty());
                ((Button) scene.getRoot().lookup("#listeningNextButton")).fire();
                return null;
            });

            // Chuyển câu tiếp theo phải gọi hủy phát âm cũ (stop)
            waitUntil(() -> fakeTts.stopCalls.get() > stopCountBeforeNext);

            // Câu 2: gõ sai để kiểm tra đánh dấu chưa đạt và hoàn thành phiên
            runOnFxThread(() -> {
                TextField input = (TextField) scene.getRoot().lookup("#listeningDictationInputField");
                input.setText("ぜんぜんちがう");
                ((Button) scene.getRoot().lookup("#listeningSubmitDictationButton")).fire();
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> ctrl.getSessionResults().size() == 2));

            runOnFxThread(() -> {
                assertFalse(ctrl.getSessionResults().get(1).passed());
                ((Button) scene.getRoot().lookup("#listeningNextButton")).fire();
                return null;
            });

            // Chờ màn hình tổng kết và xác minh lưu practice_sessions với study_mode = LISTENING, không ghi FSRS
            waitUntil(() -> runOnFxThread(() -> {
                scene.getRoot().applyCss();
                scene.getRoot().layout();
                return ctrl.isSessionCompleted() && ctrl.isSessionPersisted();
            }));

            List<PracticeSession> persisted = container.getPracticeSessionRepository()
                    .findRecentByLanguage(TargetLanguage.JA, 10);
            assertEquals(1, persisted.size());
            PracticeSession saved = persisted.get(0);
            assertEquals(PracticeSession.MODE_LISTENING, saved.studyMode());
            assertEquals(PracticeSession.DIRECTION_AUDIO_TO_SENTENCE, saved.promptDirection());
            assertEquals(jaDeck.id(), saved.deckId());
            assertEquals(2, saved.totalItems());
            assertEquals(1, saved.correctItems());
            assertEquals(50.0, saved.scorePercent(), 0.1);
            // Xác minh tuyệt đối không có bất kỳ bản ghi FSRS review_logs nào được tạo ra
            assertEquals(0, container.getReviewLogRepository()
                    .findByReviewedAtBetween(Instant.EPOCH, Instant.now().plusSeconds(3600)).size());

            runOnFxThread(() -> {
                VBox resultsBox = (VBox) scene.getRoot().lookup("#listeningSummaryResultsBox");
                assertEquals(2, resultsBox.getChildren().size());
                Button retryMissedBtn = (Button) scene.getRoot().lookup("#listeningSummaryRetryMissedButton");
                assertTrue(retryMissedBtn.isVisible());
                router.requestCloseActiveSession();
                return null;
            });
            }
        }
    }

    @Test
    void shouldRunEnglishMeaningSubModeWithIsolationAndThemeLocaleSwitching(@TempDir Path tempDir)
            throws Exception {
        Path dbPath = tempDir.resolve("listening-en-meaning.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            container.getAppSettingsService().setLearningLanguage(TargetLanguage.EN);
            Deck enDeck = container.getDeckService().createDeck(
                    "English B1 Listening",
                    TargetLanguage.EN,
                    DefinitionLanguage.VI,
                    ProficiencyLevel.CEFR_B1,
                    null
            );
            String[][] samples = {
                    {"sustainable", "Sustainable energy protects our planet.", "Năng lượng bền vững bảo vệ hành tinh."},
                    {"resilient", "Resilient communities recover quickly after storms.", "Cộng đồng kiên cường phục hồi nhanh sau bão."},
                    {"collaborate", "Teams collaborate closely on this project.", "Các nhóm hợp tác chặt chẽ trong dự án này."},
                    {"innovative", "Innovative designs reduce daily energy waste.", "Thiết kế sáng tạo giúp giảm lãng phí năng lượng."},
                    {"untranslated", "This sentence has no Vietnamese translation.", ""} // Bị bỏ qua trong chế độ Meaning
            };
            for (String[] row : samples) {
                container.getCardService().createCard(
                        enDeck.id(), CardType.VOCABULARY, row[0], "", "meaning",
                        "word", ProficiencyLevel.CEFR_B1, null, null, List.of(),
                        List.of(new CardExample(null, null, row[1], row[2], DefinitionLanguage.VI, 0))
                );
            }

            RecordingTtsService fakeTts = new RecordingTtsService(Set.of(TargetLanguage.EN));
            try (TtsManager ttsManager = createTtsManager(container, fakeTts)) {

            SentenceListeningController ctrl = new SentenceListeningController(
                    container.getPracticeSessionService(),
                    container.getDeckService(),
                    container.getAppSettingsService(),
                    ttsManager,
                    container.getJapaneseTokenizerService(),
                    container.getLocalizationManager(),
                    container.getThemeManager(),
                    container.getBackgroundTaskExecutor(),
                    container.getClock(),
                    () -> {
                    },
                    () -> {
                    },
                    new com.senkoje.domain.practice.SentenceDictationGrader(),
                    new Random(11),
                    0L
            );

            Scene scene = runOnFxThread(() -> {
                FXMLLoader loader = new FXMLLoader(
                        SentenceListeningController.class.getResource("/fxml/study-listening-pane.fxml"));
                loader.setControllerFactory(type -> ctrl);
                Parent root = loader.load();
                Scene created = new Scene(root, 1048, 720);
                container.getThemeManager().registerScene(created);
                ctrl.initializeForLaunch(new PracticeLaunchRequest(
                        enDeck.id(), TargetLanguage.EN, PracticeMode.LISTENING,
                        CardScope.ALL_ACTIVE, PromptDirection.AUDIO_TO_SENTENCE));
                return created;
            });

            waitUntil(() -> runOnFxThread(() -> {
                Node setupPane = scene.getRoot().lookup("#listeningSetupPane");
                return setupPane != null && setupPane.isVisible();
            }));

            // Kiểm tra cách ly EN (không rò rỉ Kanji/Kana) và chuyển đổi trực tiếp Dark/Light + VI/EN tại 1280x720
            for (String theme : List.of(AppSettingsService.THEME_DARK, AppSettingsService.THEME_LIGHT)) {
                for (String lang : List.of("vi", "en")) {
                    runOnFxThread(() -> {
                        container.getThemeManager().setTheme(theme);
                        container.getLocalizationManager().setLanguage(lang);
                        ctrl.refreshLocalization();
                        Parent root = scene.getRoot();
                        root.applyCss();
                        root.layout();

                        String expectedCss = AppSettingsService.THEME_DARK.equals(theme)
                                ? ThemeManager.DARK_THEME_STYLESHEET
                                : ThemeManager.LIGHT_THEME_STYLESHEET;
                        assertTrue(scene.getStylesheets().stream().anyMatch(u -> u.endsWith(expectedCss)));

                        Label hint = (Label) root.lookup("#listeningSubModeHintLabel");
                        assertFalse(hint.getText().toLowerCase().contains("kanji"),
                                "EN listening hint must not mention Kanji");
                        assertFalse(hint.getText().toLowerCase().contains("kana"),
                                "EN listening hint must not mention Kana");

                        Node setupCard = root.lookup("#listeningSetupCard");
                        Bounds cardBounds = setupCard.localToScene(setupCard.getLayoutBounds());
                        assertTrue(cardBounds.getMaxX() <= 1048.5,
                                "Setup card must fit inside 1048px content pane in " + lang + "/" + theme);
                        return null;
                    });
                }
            }

            // Chọn phân chế độ Nghe chọn nghĩa (AUDIO_TO_MEANING): câu không có bản dịch phải bị loại (4 câu hợp lệ)
            runOnFxThread(() -> {
                ToggleButton meaningToggle = (ToggleButton) scene.getRoot().lookup("#listeningSubModeMeaningButton");
                meaningToggle.fire();
                assertEquals(PromptDirection.AUDIO_TO_MEANING, ctrl.getSelectedSubMode());
                Label avail = (Label) scene.getRoot().lookup("#listeningSetupAvailabilityLabel");
                assertTrue(avail.getText().contains("4"), "Only 4 translated EN examples should be eligible");
                ((Button) scene.getRoot().lookup("#startListeningButton")).fire();
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> {
                Node activePane = scene.getRoot().lookup("#listeningActivePane");
                return activePane != null && activePane.isVisible();
            }));

            // Trả lời đúng tất cả 4 câu trắc nghiệm nghĩa
            for (int step = 0; step < 4; step++) {
                runOnFxThread(() -> {
                    String expectedTranslation = ctrl.getCurrentPrompt().translation();
                    Button matchingBtn = null;
                    for (int idx = 0; idx < 4; idx++) {
                        Button optBtn = (Button) scene.getRoot().lookup("#listeningMeaningOption" + idx);
                        assertTrue(optBtn.isVisible(), "All 4 meaning options must be visible");
                        if (optBtn.getText().contains(expectedTranslation)) {
                            matchingBtn = optBtn;
                        }
                    }
                    assertNotNull(matchingBtn, "Correct translation option must be present among 4 options");
                    matchingBtn.fire();
                    return null;
                });

                runOnFxThread(() -> {
                    assertTrue(scene.getRoot().lookup("#listeningFeedbackBox").isVisible());
                    ((Button) scene.getRoot().lookup("#listeningNextButton")).fire();
                    return null;
                });
            }

            waitUntil(() -> runOnFxThread(() -> {
                scene.getRoot().applyCss();
                scene.getRoot().layout();
                return ctrl.isSessionCompleted() && ctrl.isSessionPersisted();
            }));
            List<PracticeSession> sessions = container.getPracticeSessionRepository()
                    .findRecentByLanguage(TargetLanguage.EN, 10);
            assertEquals(1, sessions.size());
            assertEquals(PracticeSession.MODE_LISTENING, sessions.get(0).studyMode());
            assertEquals(PracticeSession.DIRECTION_AUDIO_TO_MEANING, sessions.get(0).promptDirection());
            assertEquals(4, sessions.get(0).totalItems());
            assertEquals(4, sessions.get(0).correctItems());
            assertEquals(100.0, sessions.get(0).scorePercent(), 0.1);
            assertEquals(0, container.getReviewLogRepository()
                    .findByReviewedAtBetween(Instant.EPOCH, Instant.now().plusSeconds(3600)).size());
            }
        }
    }

    @Test
    void shouldGateListeningOnDeckDetailAndListeningPaneWhenTtsVoiceIsUnavailable(@TempDir Path tempDir)
            throws Exception {
        Path dbPath = tempDir.resolve("listening-no-voice-gating.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            Deck jaDeck = container.getDeckService().createDeck(
                    "No Voice Deck", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, null);
            container.getCardService().createCard(
                    jaDeck.id(), CardType.VOCABULARY, "学校", "がっこう", "trường học",
                    "noun", ProficiencyLevel.JLPT_N5, null, null, List.of(),
                    List.of(new CardExample(null, null, "毎日学校へ行きます。", "Mỗi ngày đi học.",
                            DefinitionLanguage.VI, 0))
            );

            // Nhà cung cấp TTS giả không có giọng đọc nào
            RecordingTtsService noVoiceTts = new RecordingTtsService(Set.of());
            try (TtsManager ttsManager = createTtsManager(container, noVoiceTts)) {

            AtomicInteger settingsClicks = new AtomicInteger(0);
            DeckDetailController detailController = new DeckDetailController(
                    container.getDeckService(),
                    container.getCardService(),
                    container.getPracticeSessionService(),
                    container.getAppSettingsService(),
                    ttsManager,
                    container.getLocalizationManager(),
                    container.getThemeManager(),
                    container.getBackgroundTaskExecutor(),
                    () -> {
                    },
                    (deckId, mode) -> {
                    }
            );
            detailController.setOnNavigateSettings(settingsClicks::incrementAndGet);

            Scene detailScene = runOnFxThread(() -> {
                FXMLLoader loader = new FXMLLoader(
                        DeckDetailController.class.getResource("/fxml/deck-detail-view.fxml"));
                loader.setControllerFactory(type -> detailController);
                Parent root = loader.load();
                detailController.registerExtraModeTile(
                        PracticeMode.LISTENING,
                        "listening.deckTile.title",
                        "listening.deckTile.subtitle",
                        Icon.SPEAKER,
                        "vector-icon-blue",
                        "kpi-icon-blue"
                );
                Scene created = new Scene(root, 1048, 720);
                container.getThemeManager().registerScene(created);
                detailController.openDeck(jaDeck.id());
                return created;
            });

            waitUntil(() -> runOnFxThread(() -> {
                detailScene.getRoot().applyCss();
                detailScene.getRoot().layout();
                return detailController.getCurrentDeck() != null;
            }));

            runOnFxThread(() -> {
                detailScene.getRoot().applyCss();
                detailScene.getRoot().layout();
                Button listeningTile = (Button) detailScene.getRoot().lookup("#modeTileExtraLISTENINGButton");
                Hyperlink settingsLink = (Hyperlink) detailScene.getRoot().lookup("#modeTileListeningSettingsLink");
                Label subtitle = (Label) detailScene.getRoot().lookup("#modeTileExtraLISTENINGButtonSubtitle");
                assertNotNull(listeningTile);
                assertNotNull(settingsLink);
                assertTrue(listeningTile.isDisabled(), "Listening tile must be disabled when TTS voice is absent");
                assertTrue(listeningTile.getStyleClass().contains("deck-detail-mode-tile-tts-disabled"));
                assertTrue(subtitle.getText().contains("JA"));
                assertTrue(settingsLink.isVisible() && settingsLink.isManaged());
                settingsLink.fire();
                assertEquals(1, settingsClicks.get(), "Settings TTS link must navigate to Settings");
                return null;
            });

            // Kiểm tra màn hình SentenceListeningController cũng chặn bắt buộc nếu mở trực tiếp không có giọng TTS
            SentenceListeningController listeningCtrl = new SentenceListeningController(
                    container.getPracticeSessionService(),
                    container.getDeckService(),
                    container.getAppSettingsService(),
                    ttsManager,
                    container.getJapaneseTokenizerService(),
                    container.getLocalizationManager(),
                    container.getThemeManager(),
                    container.getBackgroundTaskExecutor(),
                    container.getClock(),
                    () -> {
                    },
                    settingsClicks::incrementAndGet
            );

            Scene listeningScene = runOnFxThread(() -> {
                FXMLLoader loader = new FXMLLoader(
                        SentenceListeningController.class.getResource("/fxml/study-listening-pane.fxml"));
                loader.setControllerFactory(type -> listeningCtrl);
                Parent root = loader.load();
                Scene created = new Scene(root, 1048, 720);
                container.getThemeManager().registerScene(created);
                listeningCtrl.initializeForLaunch(new PracticeLaunchRequest(
                        jaDeck.id(), TargetLanguage.JA, PracticeMode.LISTENING,
                        CardScope.ALL_ACTIVE, PromptDirection.AUDIO_TO_SENTENCE));
                return created;
            });

            waitUntil(() -> runOnFxThread(() -> {
                listeningScene.getRoot().applyCss();
                listeningScene.getRoot().layout();
                Node gated = listeningScene.getRoot().lookup("#listeningGatedPane");
                return gated != null && gated.isVisible();
            }));

            runOnFxThread(() -> {
                listeningScene.getRoot().applyCss();
                listeningScene.getRoot().layout();
                assertFalse(listeningCtrl.isVoiceAvailable());
                Button openSettingsBtn = (Button) listeningScene.getRoot().lookup("#listeningOpenSettingsButton");
                assertNotNull(openSettingsBtn);
                assertTrue(openSettingsBtn.isVisible() && openSettingsBtn.isManaged());
                openSettingsBtn.fire();
                assertEquals(2, settingsClicks.get());
                return null;
            });

            // Kiểm tra màn hình khởi động StudyWorkspaceController cũng chặn Listening khi thiếu giọng TTS
            StudyWorkspaceController launcherCtrl = new StudyWorkspaceController(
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
            launcherCtrl.setCardService(container.getCardService());
            launcherCtrl.setOnNavigateSettings(settingsClicks::incrementAndGet);
            launcherCtrl.registerPracticeMode(PracticeMode.LISTENING, (req, onReturn) -> listeningCtrl);

            Scene launcherScene = runOnFxThread(() -> {
                FXMLLoader loader = new FXMLLoader(
                        StudyWorkspaceController.class.getResource("/fxml/study-workspace-view.fxml"));
                loader.setControllerFactory(type -> launcherCtrl);
                Parent root = loader.load();
                Scene created = new Scene(root, 1280, 720);
                container.getThemeManager().registerScene(created);
                launcherCtrl.refresh();
                return created;
            });

            waitUntil(() -> runOnFxThread(() -> {
                launcherScene.getRoot().applyCss();
                launcherScene.getRoot().layout();
                return launcherScene.getRoot().lookup("#launcherDeckRow_" + jaDeck.id()) != null;
            }));

            runOnFxThread(() -> {
                Parent root = launcherScene.getRoot();
                root.applyCss();
                root.layout();
                ToggleButton listeningBtn = (ToggleButton) root.lookup("#listeningModeButton");
                assertNotNull(listeningBtn);
                listeningBtn.fire();
                root.applyCss();
                root.layout();

                Node noticeBox = root.lookup("#launcherTtsNoticeBox");
                Hyperlink launcherLink = (Hyperlink) root.lookup("#launcherListeningSettingsLink");
                Button startBtn = (Button) root.lookup("#startSessionButton");
                assertTrue(noticeBox.isVisible() && noticeBox.isManaged());
                assertTrue(launcherLink.isVisible() && launcherLink.isManaged());
                assertTrue(startBtn.isDisabled());
                launcherLink.fire();
                assertEquals(3, settingsClicks.get());
                return null;
            });
            }
        }
    }

    private static TtsManager createTtsManager(ApplicationContainer container, TtsService systemService) {
        return new TtsManager(
                container.getAppSettingsService(),
                systemService,
                new UnsupportedTtsProvider(),
                new UnsupportedTtsProvider()
        );
    }

    private static void waitUntil(Callable<Boolean> condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (System.nanoTime() < deadline) {
            if (Boolean.TRUE.equals(condition.call())) {
                return;
            }
            Thread.sleep(35);
        }
        assertTrue(Boolean.TRUE.equals(condition.call()), "Timed out waiting for asynchronous UI state");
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

    private static final class RecordingTtsService implements TtsService {

        private final Set<TargetLanguage> supportedLanguages;
        private final List<TtsPlaybackRequest> requests = new CopyOnWriteArrayList<>();
        private final AtomicInteger stopCalls = new AtomicInteger(0);
        private final AtomicBoolean spokenOffFx = new AtomicBoolean(false);

        private RecordingTtsService(Set<TargetLanguage> supportedLanguages) {
            this.supportedLanguages = supportedLanguages;
        }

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
            if (supportedLanguages.contains(language)) {
                return List.of(new TtsVoice("FakeVoice-" + language.name(), "Fake " + language.name(), language));
            }
            return List.of();
        }

        @Override
        public TtsPlaybackResult speak(TtsPlaybackRequest request) {
            spokenOffFx.set(!Platform.isFxApplicationThread());
            requests.add(request);
            return new TtsPlaybackResult(true, "system", "tts.status.played", "");
        }

        @Override
        public void stop() {
            stopCalls.incrementAndGet();
        }
    }
}
