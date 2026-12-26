package com.senkoje.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.app.ApplicationContainer;
import com.senkoje.domain.model.CardExample;
import com.senkoje.domain.model.CardState;
import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.DefinitionLanguage;
import com.senkoje.domain.model.PracticeSession;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.ReviewState;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.practice.MatchingPair;
import com.senkoje.domain.practice.PracticeMode;
import com.senkoje.domain.practice.TestGradeReport;
import com.senkoje.domain.practice.TestQuestion;
import com.senkoje.domain.practice.TestQuestionType;
import com.senkoje.domain.practice.TestSheet;
import com.senkoje.infrastructure.config.AppDataPathResolver;
import com.senkoje.presentation.controller.MainShellController;
import com.senkoje.presentation.controller.StudyWorkspaceController;
import com.senkoje.presentation.controller.study.TestModeController;
import com.senkoje.presentation.navigation.NavigationSection;
import java.nio.file.Path;
import java.time.Clock;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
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
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.RadioButton;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Kiểm thử tích hợp giao diện cho Chế độ Kiểm tra tùy chỉnh (Task 13.5):
 * xác minh sinh và chấm đủ 4 dạng câu hỏi (bao gồm chiều TERM_TO_READING tiếng Nhật),
 * bảo vệ bộ thẻ nhỏ và thẻ GRAMMAR không ép gõ công thức, chốt xác nhận thoát giữa chừng (Hợp đồng 5),
 * lưu PracticeSession vào SQLite, bàn giao tùy chọn FSRS-6 (Hợp đồng 2),
 * làm lại câu sai, cách ly JA/EN và chuyển đổi trực tiếp Dark/Light + VI/EN.
 */
class TestModeUiTest {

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
    void shouldGenerateGradeAllFourTypesPersistSessionHandoffFsrsAndRetakeMissed(@TempDir Path tempDir)
            throws Exception {
        Path dbPath = tempDir.resolve("test-mode-full-flow.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            container.getAppSettingsService().setLearningLanguage(TargetLanguage.JA);
            Deck jaDeck = container.getDeckService().createDeck(
                    "JLPT N5 Comprehensive",
                    TargetLanguage.JA,
                    DefinitionLanguage.VI,
                    ProficiencyLevel.JLPT_N5,
                    null
            );

            // Tạo 8 thẻ từ vựng tiếng Nhật có đầy đủ Kanji và cách đọc Kana để sinh đủ 4 dạng câu hỏi
            String[][] vocab = {
                    {"図書館", "としょかん", "thư viện"},
                    {"学校", "がっこう", "trường học"},
                    {"先生", "せんせい", "giáo viên"},
                    {"学生", "がくせい", "học sinh"},
                    {"病院", "びょういん", "bệnh viện"},
                    {"駅", "えき", "nhà ga"},
                    {"空港", "くうこう", "sân bay"},
                    {"銀行", "ぎんこう", "ngân hàng"}
            };
            for (String[] row : vocab) {
                container.getCardService().createCard(
                        jaDeck.id(), CardType.VOCABULARY, row[0], row[1], row[2],
                        "noun", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of()
                );
            }

            AtomicReference<MainShellController> shellRef = new AtomicReference<>();
            Scene scene = runOnFxThread(() -> {
                MainShellController shell = new MainShellController(container);
                shellRef.set(shell);
                FXMLLoader loader = new FXMLLoader(MainShellController.class.getResource("/fxml/main-shell.fxml"));
                loader.setControllerFactory(type -> shell);
                Parent root = loader.load();
                Scene created = new Scene(root, 1280, 720);
                container.getThemeManager().registerScene(created);
                shell.openStudyForDeck(jaDeck.id(), PracticeMode.TEST);
                return created;
            });

            StudyWorkspaceController studyController = runOnFxThread(
                    () -> shellRef.get().getStudyWorkspaceController());
            assertNotNull(studyController);
            assertTrue(studyController.getActiveModePane() instanceof TestModeController);
            TestModeController testController = (TestModeController) studyController.getActiveModePane();
            testController.setRandomSupplier(() -> new Random(42L));

            // Chờ nạp danh sách thẻ trên luồng nền hoàn tất
            waitUntil(() -> runOnFxThread(() -> {
                Button startBtn = (Button) lookup(scene, "#startTestButton");
                return startBtn != null && !startBtn.isDisabled();
            }));

            // Chọn chiều TERM_TO_READING (tiếng Nhật) và số lượng "All" rồi bắt đầu bài kiểm tra
            runOnFxThread(() -> {
                ToggleButton readingDir = (ToggleButton) lookup(scene, "#testDirTermToReadingButton");
                ToggleButton countAll = (ToggleButton) lookup(scene, "#countAllButton");
                Button startBtn = (Button) lookup(scene, "#startTestButton");
                assertNotNull(readingDir);
                assertTrue(readingDir.isVisible() && readingDir.isManaged());
                readingDir.fire();
                countAll.fire();
                startBtn.fire();
                return null;
            });

            waitUntil(() -> runOnFxThread(testController::isShowingActiveTest));

            // Xác minh đề sinh đủ 4 dạng câu hỏi và trả lời đúng gần hết, cố tình làm sai đúng 1 câu WRITTEN
            AtomicReference<Long> missedCardIdRef = new AtomicReference<>();
            Set<Long> eligibleQuestionCardIds = new HashSet<>();
            Set<Long> excludedQuestionCardIds = new HashSet<>();

            runOnFxThread(() -> {
                TestSheet sheet = testController.getCurrentSheet();
                assertNotNull(sheet);
                assertEquals(8, sheet.totalItems());

                Set<TestQuestionType> presentTypes = EnumSet.noneOf(TestQuestionType.class);
                for (TestQuestion q : sheet.questions()) {
                    presentTypes.add(q.type());
                }
                assertEquals(EnumSet.allOf(TestQuestionType.class), presentTypes);

                Parent root = scene.getRoot();
                root.applyCss();
                root.layout();

                boolean intentionallyMissedOne = false;
                for (TestQuestion q : sheet.questions()) {
                    switch (q) {
                        case TestQuestion.MultipleChoiceQuestion mcq -> {
                            eligibleQuestionCardIds.add(mcq.card().cardId());
                            selectMcqChoice(root, mcq.questionNumber(), mcq.correctAnswer());
                        }
                        case TestQuestion.WrittenQuestion written -> {
                            eligibleQuestionCardIds.add(written.card().cardId());
                            TextField input = (TextField) root.lookup("#testWrittenInput_" + written.questionNumber());
                            assertNotNull(input);
                            if (!intentionallyMissedOne) {
                                // Cố tình nhập sai 1 câu để kiểm thử luồng làm lại câu sai
                                input.setText("まちがい");
                                missedCardIdRef.set(written.card().cardId());
                                intentionallyMissedOne = true;
                            } else {
                                // Nhập đúng cách đọc bằng Hiragana/Katakana chuẩn
                                input.setText(written.expectedAnswer());
                            }
                        }
                        case TestQuestion.TrueFalseQuestion tf -> {
                            excludedQuestionCardIds.add(tf.card().cardId());
                            String id = (tf.statementTrue() ? "#testTfTrue_" : "#testTfFalse_") + tf.questionNumber();
                            ToggleButton pill = (ToggleButton) root.lookup(id);
                            assertNotNull(pill);
                            pill.fire();
                        }
                        case TestQuestion.MatchingQuestion matching -> {
                            for (MatchingPair pair : matching.pairs()) {
                                excludedQuestionCardIds.add(pair.cardId());
                                @SuppressWarnings("unchecked")
                                ComboBox<String> combo = (ComboBox<String>) root.lookup(
                                        "#testMatchingCombo_" + matching.questionNumber() + "_" + pair.cardId());
                                assertNotNull(combo);
                                combo.setValue(pair.answerText());
                            }
                        }
                    }
                }

                // Kiểm tra bộ đếm số câu đã trả lời và đánh dấu dải nhảy số thứ tự
                assertEquals(8, testController.countAnsweredItems());
                Button firstJump = (Button) root.lookup("#testJumpButton_1");
                assertNotNull(firstJump);
                assertTrue(firstJump.getStyleClass().contains("test-mode-jump-pill-answered"));

                // Nộp bài kiểm tra
                Button submitBtn = (Button) root.lookup("#submitTestButton");
                assertNotNull(submitBtn);
                submitBtn.fire();
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> testController.isShowingResults()
                    && testController.getLastSavedSession() != null));

            // Xác minh kết quả chấm điểm, lưu PracticeSession vào SQLite và hiển thị nút bàn giao FSRS-6
            runOnFxThread(() -> {
                TestGradeReport report = testController.getLastGradeReport();
                assertNotNull(report);
                assertEquals(8, report.totalItems());
                assertEquals(7, report.correctItems());
                assertEquals(1, report.missedCards().size());
                assertEquals(missedCardIdRef.get(), report.missedCards().getFirst().cardId());
                assertEquals(4, report.breakdownByType().size());

                // Nút làm lại câu sai phải hiển thị vì chưa đạt 100%
                Button retakeBtn = (Button) lookup(scene, "#retakeMissedButton");
                assertNotNull(retakeBtn);
                assertTrue(retakeBtn.isVisible() && retakeBtn.isManaged());

                // Kiểm tra bàn giao FSRS-6 (Hợp đồng 2): chỉ thẻ MCQ/WRITTEN mới đủ điều kiện
                Button graduateBtn = (Button) lookup(scene, "#graduateToFsrsButton");
                assertNotNull(graduateBtn);
                assertTrue(graduateBtn.isVisible() && !graduateBtn.isDisabled());
                graduateBtn.fire();
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> testController.getLastHandoffResult() != null));

            // Xác minh SQLite: PracticeSession có study_mode = "TEST" và target_language = JA
            List<PracticeSession> persistedSessions = container.getPracticeSessionRepository()
                    .findRecentByLanguage(TargetLanguage.JA, 10);
            assertEquals(1, persistedSessions.size());
            PracticeSession saved = persistedSessions.getFirst();
            assertEquals(PracticeSession.MODE_TEST, saved.studyMode());
            assertEquals(TargetLanguage.JA, saved.targetLanguage());
            assertEquals(jaDeck.id(), saved.deckId());
            assertEquals(8, saved.totalItems());
            assertEquals(7, saved.correctItems());

            // Xác minh Hợp đồng 2 trong SQLite: thẻ TRUE_FALSE/MATCHING vẫn giữ nguyên trạng thái NEW
            assertEquals(eligibleQuestionCardIds.size(), testController.getLastHandoffResult().syncedCount());
            for (Long excludedId : excludedQuestionCardIds) {
                ReviewState state = container.getReviewStateRepository().findByCardId(excludedId).orElseThrow();
                assertEquals(CardState.NEW, state.state());
                assertEquals(0, state.repetitions());
            }
            for (Long eligibleId : eligibleQuestionCardIds) {
                ReviewState state = container.getReviewStateRepository().findByCardId(eligibleId).orElseThrow();
                assertTrue(state.repetitions() >= 1);
            }

            // Nhấn "Làm lại các câu sai" -> sinh đề tập trung duy nhất vào 1 thẻ đã trả lời sai
            runOnFxThread(() -> {
                Button retakeBtn = (Button) lookup(scene, "#retakeMissedButton");
                retakeBtn.fire();
                return null;
            });

            waitUntil(() -> runOnFxThread(testController::isShowingActiveTest));

            runOnFxThread(() -> {
                TestSheet retakeSheet = testController.getCurrentSheet();
                assertNotNull(retakeSheet);
                assertEquals(1, retakeSheet.totalItems());
                assertEquals(missedCardIdRef.get(), retakeSheet.questions().getFirst().sourceCards().getFirst().cardId());

                // Trả lời đúng 100% bài làm lại để xác minh nút Retake bị ẩn khi đạt 100%
                Parent root = scene.getRoot();
                root.applyCss();
                root.layout();
                TestQuestion q = retakeSheet.questions().getFirst();
                answerQuestionCorrectly(root, q);
                Button submitBtn = (Button) root.lookup("#submitTestButton");
                submitBtn.fire();
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> testController.isShowingResults()
                    && testController.getLastGradeReport() != null
                    && testController.getLastGradeReport().scorePercent() == 100.0));

            runOnFxThread(() -> {
                Button retakeBtn = (Button) lookup(scene, "#retakeMissedButton");
                assertFalse(retakeBtn.isVisible());
                assertFalse(retakeBtn.isManaged());
                return null;
            });
        }
    }

    @Test
    void shouldHandleSmallDeckAndGrammarCardsSafelyWithoutRawFormulaTyping(@TempDir Path tempDir) throws Exception {
        Path dbPath = tempDir.resolve("test-mode-small-grammar.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            container.getAppSettingsService().setLearningLanguage(TargetLanguage.JA);
            Deck grammarDeck = container.getDeckService().createDeck(
                    "JLPT N5 Grammar & Small",
                    TargetLanguage.JA,
                    DefinitionLanguage.VI,
                    ProficiencyLevel.JLPT_N5,
                    null
            );

            // Bộ thẻ nhỏ chỉ gồm 3 thẻ (2 thẻ GRAMMAR + 1 thẻ VOCABULARY có câu ví dụ Cloze)
            container.getCardService().createCard(
                    grammarDeck.id(), CardType.GRAMMAR, "N1 は N2 です", "", "N1 là N2",
                    "grammar", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of()
            );
            container.getCardService().createCard(
                    grammarDeck.id(), CardType.GRAMMAR, "V(thể て) + ください", "", "Xin hãy làm V",
                    "grammar", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of()
            );
            container.getCardService().createCard(
                    grammarDeck.id(), CardType.VOCABULARY, "約束", "やくそく", "lời hứa",
                    "noun", ProficiencyLevel.JLPT_N5, null, null, List.of(),
                    List.of(new CardExample(
                            null, null, "友達と約束をしました。", "Tôi đã hứa với bạn.", DefinitionLanguage.VI, 0))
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
                shell.openStudyForDeck(grammarDeck.id(), PracticeMode.TEST);
                return created;
            });

            TestModeController testController = runOnFxThread(
                    () -> (TestModeController) shellRef.get().getStudyWorkspaceController().getActiveModePane());
            testController.setRandomSupplier(() -> new Random(99L));

            waitUntil(() -> runOnFxThread(() -> {
                Button startBtn = (Button) lookup(scene, "#startTestButton");
                return startBtn != null && !startBtn.isDisabled();
            }));

            // Kiểm tra xác thực khi bỏ chọn toàn bộ 4 dạng câu hỏi -> nút Start bị vô hiệu hóa kèm cảnh báo
            runOnFxThread(() -> {
                Parent root = scene.getRoot();
                root.applyCss();
                root.layout();
                CheckBox mcqCb = (CheckBox) root.lookup("#typeMultipleChoiceCheckBox");
                CheckBox writtenCb = (CheckBox) root.lookup("#typeWrittenCheckBox");
                CheckBox tfCb = (CheckBox) root.lookup("#typeTrueFalseCheckBox");
                CheckBox matchingCb = (CheckBox) root.lookup("#typeMatchingCheckBox");
                CheckBox clozeCb = (CheckBox) root.lookup("#enableClozeCheckBox");
                Button startBtn = (Button) root.lookup("#startTestButton");
                Label validationLbl = (Label) root.lookup("#testSetupValidationLabel");

                mcqCb.setSelected(false);
                writtenCb.setSelected(false);
                tfCb.setSelected(false);
                matchingCb.setSelected(false);
                assertTrue(startBtn.isDisabled());
                assertTrue(validationLbl.isVisible());
                assertTrue(clozeCb.isDisabled());

                // Chỉ bật duy nhất WRITTEN + Cloze: thẻ GRAMMAR tuyệt đối không bị ép sang WrittenQuestion
                writtenCb.setSelected(true);
                assertFalse(clozeCb.isDisabled());
                clozeCb.setSelected(true);
                assertFalse(startBtn.isDisabled());
                startBtn.fire();
                return null;
            });

            waitUntil(() -> runOnFxThread(testController::isShowingActiveTest));

            runOnFxThread(() -> {
                TestSheet sheet = testController.getCurrentSheet();
                assertNotNull(sheet);
                assertEquals(3, sheet.totalItems());

                int clozeWrittenCount = 0;
                for (TestQuestion q : sheet.questions()) {
                    if (q instanceof TestQuestion.WrittenQuestion wq) {
                        // Bảo vệ Hợp đồng 6: không bao giờ có thẻ GRAMMAR ở dạng WRITTEN
                        assertFalse(wq.card().isGrammar());
                        assertTrue(wq.isCloze());
                        clozeWrittenCount++;
                    }
                }
                assertEquals(1, clozeWrittenCount);
                return null;
            });
        }
    }

    @Test
    void shouldEnforceContract5MidTestExitConfirmationAndFocusGuard(@TempDir Path tempDir) throws Exception {
        Path dbPath = tempDir.resolve("test-mode-exit-guard.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            container.getAppSettingsService().setLearningLanguage(TargetLanguage.JA);
            Deck deck = container.getDeckService().createDeck(
                    "Exit Guard Deck", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, null);
            container.getCardService().createCard(
                    deck.id(), CardType.VOCABULARY, "桜", "さくら", "hoa anh đào",
                    "noun", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of()
            );
            container.getCardService().createCard(
                    deck.id(), CardType.VOCABULARY, "海", "うみ", "biển",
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
                shell.openStudyForDeck(deck.id(), PracticeMode.TEST);
                return created;
            });

            TestModeController testController = runOnFxThread(
                    () -> (TestModeController) shellRef.get().getStudyWorkspaceController().getActiveModePane());
            AtomicBoolean confirmResponse = new AtomicBoolean(false);
            AtomicInteger promptCount = new AtomicInteger(0);
            testController.setExitConfirmationHandler(() -> {
                promptCount.incrementAndGet();
                return confirmResponse.get();
            });

            waitUntil(() -> runOnFxThread(() -> {
                Button startBtn = (Button) lookup(scene, "#startTestButton");
                return startBtn != null && !startBtn.isDisabled();
            }));

            // Chỉ bật WRITTEN để kiểm tra đồng thời lớp bảo vệ TextInputControl và chốt xác nhận thoát
            runOnFxThread(() -> {
                Parent root = scene.getRoot();
                root.applyCss();
                root.layout();
                ((CheckBox) root.lookup("#typeMultipleChoiceCheckBox")).setSelected(false);
                ((CheckBox) root.lookup("#typeTrueFalseCheckBox")).setSelected(false);
                ((CheckBox) root.lookup("#typeMatchingCheckBox")).setSelected(false);
                ((CheckBox) root.lookup("#typeWrittenCheckBox")).setSelected(true);
                ((Button) root.lookup("#startTestButton")).fire();
                return null;
            });

            waitUntil(() -> runOnFxThread(testController::isShowingActiveTest));

            runOnFxThread(() -> {
                Parent root = scene.getRoot();
                root.applyCss();
                root.layout();
                TextField writtenField = (TextField) root.lookup("#testWrittenInput_1");
                assertNotNull(writtenField);

                // Nhập 1 câu trả lời và xác minh lớp bảo vệ phím tắt trên ô nhập văn bản
                writtenField.requestFocus();
                scene.getRoot().fireEvent(new KeyEvent(
                        KeyEvent.KEY_PRESSED, " ", " ", KeyCode.SPACE, false, false, false, false));
                writtenField.setText("hoa anh dao");
                assertEquals(1, testController.countAnsweredItems());
                assertTrue(testController.hasActiveSession());

                // Khi người dùng bấm Hủy (false): chặn cả điều hướng thanh bên lẫn đóng cửa sổ (X)
                confirmResponse.set(false);
                shellRef.get().navigateTo(NavigationSection.DASHBOARD);
                assertEquals(NavigationSection.STUDY, shellRef.get().getActiveSection());
                assertTrue(testController.isShowingActiveTest());
                assertEquals(1, promptCount.get());

                assertFalse(shellRef.get().requestCloseActiveSession());
                assertTrue(testController.isShowingActiveTest());
                assertEquals(2, promptCount.get());

                // Khi người dùng xác nhận đồng ý thoát (true): rời màn hình sạch sẽ
                confirmResponse.set(true);
                shellRef.get().navigateTo(NavigationSection.DASHBOARD);
                assertEquals(NavigationSection.DASHBOARD, shellRef.get().getActiveSection());
                assertEquals(3, promptCount.get());
                assertNull(shellRef.get().getStudyWorkspaceController().getActiveModePane());
                return null;
            });
        }
    }

    @Test
    void shouldIsolateTermToReadingInEnModeAndSupportDarkLightAndViEnLiveSwitching(@TempDir Path tempDir)
            throws Exception {
        Path dbPath = tempDir.resolve("test-mode-isolation-themes.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            container.getAppSettingsService().setLearningLanguage(TargetLanguage.EN);
            Deck enDeck = container.getDeckService().createDeck(
                    "English B1 Vocab", TargetLanguage.EN, DefinitionLanguage.VI, ProficiencyLevel.CEFR_B1, null);
            container.getCardService().createCard(
                    enDeck.id(), CardType.VOCABULARY, "resilient", "/rɪˈzɪl.jənt/", "kiên cường",
                    "adjective", ProficiencyLevel.CEFR_B1, null, null, List.of(), List.of()
            );
            container.getCardService().createCard(
                    enDeck.id(), CardType.VOCABULARY, "coherent", "/koʊˈhɪr.ənt/", "mạch lạc",
                    "adjective", ProficiencyLevel.CEFR_B1, null, null, List.of(), List.of()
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
                shell.openStudyForDeck(enDeck.id(), PracticeMode.TEST);
                return created;
            });

            TestModeController testController = runOnFxThread(
                    () -> (TestModeController) shellRef.get().getStudyWorkspaceController().getActiveModePane());

            waitUntil(() -> runOnFxThread(() -> {
                Button startBtn = (Button) lookup(scene, "#startTestButton");
                return startBtn != null && !startBtn.isDisabled();
            }));

            runOnFxThread(() -> {
                Parent root = scene.getRoot();
                root.applyCss();
                root.layout();
                ToggleButton readingDir = (ToggleButton) root.lookup("#testDirTermToReadingButton");
                Label setupTitle = (Label) root.lookup("#testSetupTitleLabel");
                assertNotNull(readingDir);
                assertNotNull(setupTitle);

                // Trong chế độ học EN: nút TERM_TO_READING bị ẩn hoàn toàn
                assertFalse(readingDir.isVisible());
                assertFalse(readingDir.isManaged());

                // Chuyển đổi trực tiếp VI -> EN và Dark -> Light
                container.getLocalizationManager().setLanguage("vi");
                assertEquals("Thiết lập bài kiểm tra", setupTitle.getText());
                container.getLocalizationManager().setLanguage("en");
                assertEquals("Configure Practice Test", setupTitle.getText());

                container.getThemeManager().setTheme("light");
                assertTrue(scene.getStylesheets().stream().anyMatch(s -> s.contains("light-theme.css")));
                container.getThemeManager().setTheme("dark");
                assertTrue(scene.getStylesheets().stream().anyMatch(s -> s.contains("dark-theme.css")));

                // Chạy bài kiểm tra tiếng Anh, kiểm tra bảo toàn câu trả lời khi đổi ngôn ngữ trực tiếp
                ((CheckBox) root.lookup("#typeMultipleChoiceCheckBox")).setSelected(false);
                ((CheckBox) root.lookup("#typeTrueFalseCheckBox")).setSelected(false);
                ((CheckBox) root.lookup("#typeMatchingCheckBox")).setSelected(false);
                ((CheckBox) root.lookup("#typeWrittenCheckBox")).setSelected(true);
                ((Button) root.lookup("#startTestButton")).fire();
                return null;
            });

            waitUntil(() -> runOnFxThread(testController::isShowingActiveTest));

            runOnFxThread(() -> {
                Parent root = scene.getRoot();
                root.applyCss();
                root.layout();
                TextField firstInput = (TextField) root.lookup("#testWrittenInput_1");
                assertNotNull(firstInput);
                firstInput.setText("kiên cường");

                // Đổi ngôn ngữ giao diện giữa lúc làm bài -> đáp án đang gõ phải được giữ nguyên
                container.getLocalizationManager().setLanguage("vi");
                assertEquals("kiên cường", firstInput.getText());
                Label counter = (Label) root.lookup("#testAnsweredCounterLabel");
                assertTrue(counter.getText().contains("1 / 2"));

                // Nộp bài và kiểm tra đổi chủ đề Dark/Light trên màn hình kết quả có vòng tròn điểm số
                ((Button) root.lookup("#submitTestButton")).fire();
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> testController.isShowingResults()
                    && testController.getLastSavedSession() != null));

            runOnFxThread(() -> {
                container.getThemeManager().setTheme("light");
                container.getLocalizationManager().setLanguage("en");
                Label resultsTitle = (Label) lookup(scene, "#testResultsTitleLabel");
                assertEquals("Test Results", resultsTitle.getText());
                assertEquals(TargetLanguage.EN, testController.getLastSavedSession().targetLanguage());
                return null;
            });
        }
    }

    private static Node lookup(Scene scene, String selector) {
        Parent root = scene.getRoot();
        root.applyCss();
        root.layout();
        return root.lookup(selector);
    }

    private static void selectMcqChoice(Parent root, int questionNumber, String targetChoice) {
        for (int i = 0; i < 6; i++) {
            Node node = root.lookup("#testMcqOption_" + questionNumber + "_" + i);
            if (node instanceof RadioButton radio && targetChoice.equals(radio.getUserData())) {
                radio.fire();
                return;
            }
        }
        throw new AssertionError("Could not find MCQ option '" + targetChoice + "' for Q" + questionNumber);
    }

    private static void answerQuestionCorrectly(Parent root, TestQuestion q) {
        switch (q) {
            case TestQuestion.MultipleChoiceQuestion mcq ->
                    selectMcqChoice(root, mcq.questionNumber(), mcq.correctAnswer());
            case TestQuestion.WrittenQuestion written -> {
                TextField input = (TextField) root.lookup("#testWrittenInput_" + written.questionNumber());
                assertNotNull(input);
                input.setText(written.expectedAnswer());
            }
            case TestQuestion.TrueFalseQuestion tf -> {
                String id = (tf.statementTrue() ? "#testTfTrue_" : "#testTfFalse_") + tf.questionNumber();
                ToggleButton pill = (ToggleButton) root.lookup(id);
                assertNotNull(pill);
                pill.fire();
            }
            case TestQuestion.MatchingQuestion matching -> {
                for (MatchingPair pair : matching.pairs()) {
                    @SuppressWarnings("unchecked")
                    ComboBox<String> combo = (ComboBox<String>) root.lookup(
                            "#testMatchingCombo_" + matching.questionNumber() + "_" + pair.cardId());
                    assertNotNull(combo);
                    combo.setValue(pair.answerText());
                }
            }
        }
    }

    private static void waitUntil(Callable<Boolean> condition) throws Exception {
        long deadline = System.currentTimeMillis() + 12_000L;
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
