package com.senkoje.presentation.controller.study;

import com.senkoje.application.dto.FsrsHandoffResult;
import com.senkoje.application.service.AppSettingsService;
import com.senkoje.application.service.CardService;
import com.senkoje.application.service.DeckService;
import com.senkoje.application.service.DictionaryLookupService;
import com.senkoje.application.service.KanjiLookupService;
import com.senkoje.application.service.PracticeSessionService;
import com.senkoje.application.service.RadicalService;
import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.PracticeSession;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.practice.AnswerMatchOptions;
import com.senkoje.domain.practice.CardScope;
import com.senkoje.domain.practice.MatchingPair;
import com.senkoje.domain.practice.PracticeCard;
import com.senkoje.domain.practice.PracticeMode;
import com.senkoje.domain.practice.PromptDirection;
import com.senkoje.domain.practice.TestConfig;
import com.senkoje.domain.practice.TestGenerator;
import com.senkoje.domain.practice.TestGradeReport;
import com.senkoje.domain.practice.TestGrader;
import com.senkoje.domain.practice.TestItemGrade;
import com.senkoje.domain.practice.TestQuestion;
import com.senkoje.domain.practice.TestQuestionType;
import com.senkoje.domain.practice.TestSheet;
import com.senkoje.domain.practice.TestSubmission;
import com.senkoje.infrastructure.tts.TtsManager;
import com.senkoje.infrastructure.tts.TtsPlaybackResult;
import com.senkoje.presentation.i18n.LocalizationManager;
import com.senkoje.presentation.theme.MotionHelper;
import com.senkoje.presentation.theme.SelectableTextHelper;
import com.senkoje.presentation.theme.ThemeManager;
import com.senkoje.presentation.theme.VectorIconHelper;
import com.senkoje.presentation.theme.VectorIconHelper.Icon;
import com.senkoje.presentation.util.BackgroundTaskExecutor;
import com.senkoje.presentation.util.DialogHelper;
import com.senkoje.presentation.util.StudyIntervalFormatter;
import com.senkoje.presentation.view.KanjiDetailDialog;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.fxml.FXML;
import javafx.geometry.Bounds;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.RadioButton;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.Toggle;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Stop;
import javafx.scene.shape.ArcType;
import javafx.scene.shape.StrokeLineCap;
import javafx.stage.Window;

/**
 * Bộ điều khiển Chế độ Kiểm tra tùy chỉnh (Configurable Test Mode) triển khai hợp đồng {@link StudyModePane}.
 * Quản lý trọn vẹn 3 giai đoạn: Thẻ cấu hình đề (số lượng câu, phạm vi thẻ, chiều gợi ý có cách ly JA/EN,
 * 4 dạng câu hỏi + điền khuyết Cloze), Phiếu làm bài có dải nhảy số thứ tự và chốt xác nhận thoát
 * giữa chừng theo Hợp đồng 5, cùng Màn hình kết quả với vòng tròn điểm số, đối chiếu chi tiết,
 * bàn giao tùy chọn sang FSRS-6 (Hợp đồng 2) và làm lại riêng các câu sai.
 */
public class TestModeController implements StudyModePane {

    private static final double SCORE_RING_SIZE = 116.0;
    private static final double SCORE_RING_STROKE = 10.0;

    private enum Phase {
        SETUP,
        ACTIVE_TEST,
        RESULTS
    }

    private final PracticeSessionService practiceSessionService;
    private final DeckService deckService;
    private final CardService cardService;
    private final AppSettingsService appSettingsService;
    private final TtsManager ttsManager;
    private final KanjiLookupService kanjiLookupService;
    private final DictionaryLookupService dictionaryLookupService;
    private final RadicalService radicalService;
    private final LocalizationManager localizationManager;
    private final ThemeManager themeManager;
    private final BackgroundTaskExecutor backgroundTaskExecutor;
    private final Clock clock;
    private final Runnable onReturnToLauncher;
    private final Consumer<Long> onOpenLearn;
    private final BooleanSupplier canOpenLearn;
    private final TestGenerator testGenerator = new TestGenerator();

    private final ToggleGroup questionCountGroup = new ToggleGroup();
    private final ToggleGroup scopeGroup = new ToggleGroup();
    private final ToggleGroup directionGroup = new ToggleGroup();

    private final Map<Integer, String> selectedChoices = new LinkedHashMap<>();
    private final Map<Integer, String> writtenAnswers = new LinkedHashMap<>();
    private final Map<Integer, Boolean> trueFalseAnswers = new LinkedHashMap<>();
    private final Map<Integer, Map<Long, String>> matchingAnswers = new LinkedHashMap<>();
    private final Map<Integer, Button> jumpButtonsByNumber = new LinkedHashMap<>();
    private final Map<Integer, Node> questionCardsByNumber = new LinkedHashMap<>();
    private final List<Runnable> activeLocaleUpdaters = new ArrayList<>();

    private Phase currentPhase = Phase.SETUP;
    private Long currentDeckId;
    private Deck currentDeck;
    private TargetLanguage currentLearningLanguage = TargetLanguage.JA;
    private CardScope selectedScope = CardScope.ALL_ACTIVE;
    private PromptDirection selectedDirection = PromptDirection.TERM_TO_MEANING;
    private int selectedQuestionCount = TestConfig.DEFAULT_QUESTION_COUNT;

    private List<PracticeCard> allDeckCards = List.of();
    private List<PracticeCard> scopedCards = List.of();
    private boolean loadingDeckData = false;
    private boolean generatingTest = false;
    private long dataLoadGeneration = 0L;
    private long testGenGeneration = 0L;
    private long ttsPlaybackGeneration = 0L;
    private long resultsAsyncGeneration = 0L;

    private TestSheet currentSheet;
    private TestConfig lastTestConfig;
    private TestGradeReport lastGradeReport;
    private PracticeSession lastSavedSession;
    private Instant testStartedAt;
    private long lastDurationMs = 0L;
    private boolean activeTestSubmitted = false;
    private boolean retakeMode = false;
    private int eligibleFsrsCount = 0;
    private boolean fsrsHandoffCompleted = false;
    private FsrsHandoffResult lastHandoffResult;

    private BooleanSupplier exitConfirmationHandler;
    private Supplier<Random> randomSupplier = Random::new;

    private Canvas scoreRingCanvas;
    private Label scoreRingPercentLabel;
    private Label scoreRingFractionLabel;

    private ChangeListener<String> themeListener;
    private ChangeListener<Locale> localeListener;
    private Consumer<TargetLanguage> learningLanguageListener;

    @FXML
    private StackPane testRootPane;
    @FXML
    private VBox testSetupPane;
    @FXML
    private Label testSetupDeckTitleLabel;
    @FXML
    private Label testSetupModeBadge;
    @FXML
    private Label testSetupLangBadge;
    @FXML
    private Label testSetupLevelBadge;
    @FXML
    private Button testBackFromSetupButton;
    @FXML
    private ScrollPane testSetupScrollPane;
    @FXML
    private VBox testSetupCard;
    @FXML
    private Label testSetupTitleLabel;
    @FXML
    private Label testSetupSubtitleLabel;
    @FXML
    private Label testSetupAvailabilityLabel;
    @FXML
    private Label testQuestionCountLabel;
    @FXML
    private ToggleButton count5Button;
    @FXML
    private ToggleButton count10Button;
    @FXML
    private ToggleButton count20Button;
    @FXML
    private ToggleButton countAllButton;
    @FXML
    private Label testScopeLabel;
    @FXML
    private ToggleButton testScopeAllButton;
    @FXML
    private ToggleButton testScopeStarredButton;
    @FXML
    private ToggleButton testScopeUnmasteredButton;
    @FXML
    private Label testDirectionLabel;
    @FXML
    private ToggleButton testDirTermToMeaningButton;
    @FXML
    private ToggleButton testDirMeaningToTermButton;
    @FXML
    private ToggleButton testDirTermToReadingButton;
    @FXML
    private Label testQuestionTypesLabel;
    @FXML
    private CheckBox typeMultipleChoiceCheckBox;
    @FXML
    private CheckBox typeWrittenCheckBox;
    @FXML
    private CheckBox typeTrueFalseCheckBox;
    @FXML
    private CheckBox typeMatchingCheckBox;
    @FXML
    private CheckBox enableClozeCheckBox;
    @FXML
    private Label testGrammarNoteLabel;
    @FXML
    private Label testSetupValidationLabel;
    @FXML
    private Button startTestButton;

    @FXML
    private VBox testActivePane;
    @FXML
    private Label testActiveDeckTitleLabel;
    @FXML
    private Label testActiveModeBadge;
    @FXML
    private Label testAnsweredCounterLabel;
    @FXML
    private Button testExitActiveButton;
    @FXML
    private FlowPane testJumpStripPane;
    @FXML
    private ScrollPane testActiveScrollPane;
    @FXML
    private VBox testQuestionsContainer;
    @FXML
    private HBox testActiveBottomBar;
    @FXML
    private Label testActiveBottomHintLabel;
    @FXML
    private Button submitTestButton;

    @FXML
    private VBox testResultsPane;
    @FXML
    private Label testResultsDeckTitleLabel;
    @FXML
    private Label testResultsModeBadge;
    @FXML
    private Label testAudioStatusLabel;
    @FXML
    private ScrollPane testResultsScrollPane;
    @FXML
    private StackPane testScoreRingHost;
    @FXML
    private Label testResultsTitleLabel;
    @FXML
    private Label testResultsSubtitleLabel;
    @FXML
    private Label testBreakdownHeadingLabel;
    @FXML
    private FlowPane testTypeBreakdownBox;
    @FXML
    private Button retakeMissedButton;
    @FXML
    private Button practiceMissedInLearnButton;
    @FXML
    private Button newTestButton;
    @FXML
    private Button backToStudyHubButton;
    @FXML
    private VBox testFsrsHandoffBox;
    @FXML
    private Label testFsrsHandoffTitleLabel;
    @FXML
    private Label testFsrsHandoffDescLabel;
    @FXML
    private Button graduateToFsrsButton;
    @FXML
    private Label testFsrsHandoffStatusLabel;
    @FXML
    private Label testReviewHeadingLabel;
    @FXML
    private VBox testResultsItemsContainer;

    /**
     * Khởi tạo bộ điều khiển Chế độ Kiểm tra với đầy đủ dịch vụ ứng dụng và hàm điều hướng.
     *
     * @param practiceSessionService dịch vụ luyện tập dùng nạp thẻ, chấm bài, lưu phiên và bàn giao FSRS-6
     * @param deckService dịch vụ bộ thẻ để lấy thông tin tiêu đề, ngôn ngữ và trình độ
     * @param cardService dịch vụ thẻ học tập tùy chọn cho hộp thoại chi tiết Kanji
     * @param appSettingsService dịch vụ cài đặt tùy chọn để lắng nghe ngôn ngữ đang học
     * @param ttsManager trình điều phối phát âm TTS ngoại tuyến tùy chọn
     * @param kanjiLookupService dịch vụ tra cứu Kanji tùy chọn cho chip chữ Hán trên màn hình kết quả
     * @param dictionaryLookupService dịch vụ tra cứu từ điển tùy chọn cho hộp thoại Kanji
     * @param radicalService dịch vụ 214 Bộ thủ Khang Hy tùy chọn cho hộp thoại Kanji
     * @param localizationManager trình quản lý đa ngôn ngữ
     * @param themeManager trình quản lý chủ đề Sáng/Tối
     * @param backgroundTaskExecutor bộ thực thi tác vụ nền tránh chặn luồng giao diện JavaFX
     * @param clock nguồn đồng hồ tính thời lượng bài kiểm tra
     * @param onReturnToLauncher hành động quay lại màn hình chọn chế độ học
     * @param onOpenLearn hành động mở nhanh chế độ Học thích ứng cho bộ thẻ hiện tại (có thể null)
     * @param canOpenLearn hàm kiểm tra chế độ Học thích ứng đã được đăng ký hay chưa (có thể null)
     */
    public TestModeController(
            PracticeSessionService practiceSessionService,
            DeckService deckService,
            CardService cardService,
            AppSettingsService appSettingsService,
            TtsManager ttsManager,
            KanjiLookupService kanjiLookupService,
            DictionaryLookupService dictionaryLookupService,
            RadicalService radicalService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            Clock clock,
            Runnable onReturnToLauncher,
            Consumer<Long> onOpenLearn,
            BooleanSupplier canOpenLearn
    ) {
        this.practiceSessionService = Objects.requireNonNull(
                practiceSessionService, "practiceSessionService must not be null");
        this.deckService = Objects.requireNonNull(deckService, "deckService must not be null");
        this.cardService = cardService;
        this.appSettingsService = appSettingsService;
        this.ttsManager = ttsManager;
        this.kanjiLookupService = kanjiLookupService;
        this.dictionaryLookupService = dictionaryLookupService;
        this.radicalService = radicalService;
        this.localizationManager = Objects.requireNonNull(
                localizationManager, "localizationManager must not be null");
        this.themeManager = Objects.requireNonNull(themeManager, "themeManager must not be null");
        this.backgroundTaskExecutor = Objects.requireNonNull(
                backgroundTaskExecutor, "backgroundTaskExecutor must not be null");
        this.clock = clock == null ? Clock.systemUTC() : clock;
        this.onReturnToLauncher = onReturnToLauncher;
        this.onOpenLearn = onOpenLearn;
        this.canOpenLearn = canOpenLearn == null ? () -> false : canOpenLearn;
    }

    /**
     * Gắn hàm xác nhận thoát tùy chỉnh phục vụ kiểm thử UI tự động không bị chặn bởi hộp thoại modal.
     *
     * @param handler hàm trả về true nếu đồng ý thoát hoặc false để hủy thoát (null để dùng hộp thoại mặc định)
     */
    public void setExitConfirmationHandler(BooleanSupplier handler) {
        this.exitConfirmationHandler = handler;
    }

    /**
     * Gắn bộ cung cấp số ngẫu nhiên phục vụ kiểm thử tất định.
     *
     * @param randomSupplier nhà cung cấp đối tượng Random (null để dùng ngẫu nhiên mặc định)
     */
    public void setRandomSupplier(Supplier<Random> randomSupplier) {
        this.randomSupplier = randomSupplier == null ? Random::new : randomSupplier;
    }

    @FXML
    private void initialize() {
        configureIconsAndMotion();
        bindStaticLabels();
        configureSetupControls();
        initializeScoreRingView();

        themeListener = (obs, oldTheme, newTheme) -> redrawScoreRing();
        themeManager.themeProperty().addListener(themeListener);

        localeListener = (obs, oldLocale, newLocale) -> refreshLocalization();
        localizationManager.localeProperty().addListener(localeListener);

        if (appSettingsService != null) {
            currentLearningLanguage = appSettingsService.getLearningLanguage();
            learningLanguageListener = language -> {
                Runnable apply = () -> {
                    currentLearningLanguage = language == null ? TargetLanguage.JA : language;
                    updateDirectionVisibilityForLanguage();
                };
                if (Platform.isFxApplicationThread()) {
                    apply.run();
                } else {
                    Platform.runLater(apply);
                }
            };
            appSettingsService.addLearningLanguageListener(learningLanguageListener);
        }

        updateDirectionVisibilityForLanguage();
        updateClozeToggleState();
        updateSetupValidationState();
        showPhase(Phase.SETUP);
    }

    /**
     * Khởi tạo màn hình cấu hình Kiểm tra theo yêu cầu khởi chạy từ StudyWorkspaceController.
     *
     * @param request yêu cầu chứa mã bộ thẻ, ngôn ngữ học, phạm vi thẻ và chiều gợi ý ban đầu
     */
    public void initializeForLaunch(PracticeLaunchRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        if (request.deckId() == null) {
            throw new IllegalArgumentException("Test mode requires a concrete single deckId");
        }
        this.currentDeckId = request.deckId();
        this.currentLearningLanguage = request.learningLanguage();
        this.selectedScope = normalizeTestScope(request.scope());
        this.selectedDirection = normalizeTestDirection(request.direction());
        this.retakeMode = false;
        this.activeTestSubmitted = false;
        this.currentSheet = null;
        this.lastGradeReport = null;
        this.lastSavedSession = null;

        selectScopeToggle(this.selectedScope);
        updateDirectionVisibilityForLanguage();
        selectDirectionToggle(this.selectedDirection);
        showPhase(Phase.SETUP);
        loadDeckAndCardsAsync(true);
    }

    @Override
    public Node getRootNode() {
        return testRootPane;
    }

    @Override
    public boolean hasActiveSession() {
        return currentPhase == Phase.ACTIVE_TEST && currentSheet != null && !activeTestSubmitted;
    }

    @Override
    public boolean confirmExitIfNeeded() {
        // Hợp đồng 5: chỉ hỏi xác nhận khi bài kiểm tra đang làm chưa nộp và đã có ít nhất 1 câu trả lời
        if (!hasActiveSession() || countAnsweredItems() < 1) {
            return true;
        }
        if (exitConfirmationHandler != null) {
            return exitConfirmationHandler.getAsBoolean();
        }
        return DialogHelper.showConfirmation(
                getWindow(),
                localizationManager.get("practice.test.exit.confirmTitle"),
                localizationManager.get("practice.test.exit.confirmMessage"),
                localizationManager,
                themeManager
        );
    }

    @Override
    public void finishAndCleanup() {
        dataLoadGeneration++;
        testGenGeneration++;
        resultsAsyncGeneration++;
        stopTtsPlayback();
        if (themeListener != null) {
            themeManager.themeProperty().removeListener(themeListener);
            themeListener = null;
        }
        if (localeListener != null) {
            localizationManager.localeProperty().removeListener(localeListener);
            localeListener = null;
        }
        if (appSettingsService != null && learningLanguageListener != null) {
            appSettingsService.removeLearningLanguageListener(learningLanguageListener);
            learningLanguageListener = null;
        }
        activeTestSubmitted = true;
        currentPhase = Phase.SETUP;
        clearActiveAnswers();
    }

    @Override
    public boolean handleKeyEvent(KeyEvent event) {
        if (event == null || event.getCode() != KeyCode.ESCAPE) {
            return false;
        }
        // Khi bài kiểm tra đang hoạt động, trả về false để StudyWorkspaceController chạy luồng confirmExitIfNeeded
        if (hasActiveSession()) {
            return false;
        }
        event.consume();
        handleBackToStudyHub();
        return true;
    }

    @Override
    public void refreshLocalization() {
        updateSetupAvailabilityLabel();
        updateSetupValidationState();
        updateDirectionVisibilityForLanguage();

        if (currentPhase == Phase.ACTIVE_TEST && currentSheet != null) {
            // Cập nhật nhãn động tại chỗ mà không làm mất bất kỳ đáp án nào người dùng đã nhập
            for (Runnable updater : activeLocaleUpdaters) {
                updater.run();
            }
            updateAnsweredProgressUi();
        } else if (currentPhase == Phase.RESULTS && lastGradeReport != null) {
            renderResultsView(lastGradeReport);
        }
    }

    /**
     * Trả về đề kiểm tra hiện hành (phục vụ kiểm thử tích hợp giao diện).
     *
     * @return đề kiểm tra đang hiển thị hoặc vừa chấm xong
     */
    public TestSheet getCurrentSheet() {
        return currentSheet;
    }

    /**
     * Trả về báo cáo chấm điểm gần nhất (phục vụ kiểm thử tích hợp giao diện).
     *
     * @return báo cáo chấm điểm hoặc null nếu chưa nộp bài
     */
    public TestGradeReport getLastGradeReport() {
        return lastGradeReport;
    }

    /**
     * Trả về bản ghi phiên luyện tập gần nhất đã lưu vào SQLite (phục vụ kiểm thử).
     *
     * @return bản ghi PracticeSession đã lưu hoặc null nếu chưa lưu xong
     */
    public PracticeSession getLastSavedSession() {
        return lastSavedSession;
    }

    /**
     * Trả về kết quả bàn giao FSRS-6 gần nhất nếu người dùng đã bấm nút đồng bộ.
     *
     * @return kết quả bàn giao hoặc null
     */
    public FsrsHandoffResult getLastHandoffResult() {
        return lastHandoffResult;
    }

    /**
     * Đếm số mục thẻ người dùng đã nhập câu trả lời trong bài kiểm tra hiện tại.
     *
     * @return số mục đã có câu trả lời
     */
    public int countAnsweredItems() {
        if (currentSheet == null) {
            return 0;
        }
        int answered = 0;
        for (TestQuestion question : currentSheet.questions()) {
            answered += countAnsweredInQuestion(question);
        }
        return answered;
    }

    /**
     * Kiểm tra chế độ đang ở màn hình bài kiểm tra đang làm hay không.
     *
     * @return true nếu đang ở giao diện phiếu làm bài
     */
    public boolean isShowingActiveTest() {
        return currentPhase == Phase.ACTIVE_TEST;
    }

    /**
     * Kiểm tra chế độ đang ở màn hình kết quả chấm điểm hay không.
     *
     * @return true nếu đang ở giao diện kết quả
     */
    public boolean isShowingResults() {
        return currentPhase == Phase.RESULTS;
    }

    @FXML
    private void handleStartTest() {
        if (loadingDeckData || generatingTest || currentDeck == null) {
            return;
        }
        Set<TestQuestionType> enabledTypes = collectEnabledQuestionTypes();
        if (enabledTypes.isEmpty() || scopedCards.isEmpty()) {
            updateSetupValidationState();
            return;
        }
        PromptDirection effectiveDirection = isJapaneseContext()
                ? selectedDirection
                : (selectedDirection == PromptDirection.TERM_TO_READING
                        ? PromptDirection.TERM_TO_MEANING
                        : selectedDirection);
        boolean enableCloze = enabledTypes.contains(TestQuestionType.WRITTEN)
                && enableClozeCheckBox != null
                && enableClozeCheckBox.isSelected();

        TestConfig config = new TestConfig(
                selectedQuestionCount,
                effectiveDirection,
                enabledTypes,
                enableCloze,
                AnswerMatchOptions.defaults()
        );
        retakeMode = false;
        generateAndStartTestAsync(scopedCards, allDeckCards, config);
    }

    @FXML
    private void handleSubmitTest() {
        if (currentPhase != Phase.ACTIVE_TEST || currentSheet == null || activeTestSubmitted) {
            return;
        }
        activeTestSubmitted = true;
        stopTtsPlayback();

        TestSubmission submission = buildCurrentSubmission();
        TestGrader grader = practiceSessionService.createTestGrader();
        TestGradeReport report = grader.grade(currentSheet, submission);
        lastGradeReport = report;
        lastHandoffResult = null;
        fsrsHandoffCompleted = false;
        eligibleFsrsCount = 0;

        Instant started = testStartedAt == null ? clock.instant() : testStartedAt;
        Instant completed = clock.instant();
        if (completed.isBefore(started)) {
            completed = started;
        }
        lastDurationMs = Math.max(0L, Duration.between(started, completed).toMillis());

        renderResultsView(report);
        showPhase(Phase.RESULTS);
        if (testResultsScrollPane != null) {
            testResultsScrollPane.setVvalue(0.0);
        }

        persistSessionAndProbeFsrsAsync(report, started, completed, lastDurationMs);
    }

    @FXML
    private void handleExitActiveTest() {
        if (!confirmExitIfNeeded()) {
            return;
        }
        finishAndCleanup();
        if (onReturnToLauncher != null) {
            onReturnToLauncher.run();
        } else {
            showPhase(Phase.SETUP);
        }
    }

    @FXML
    private void handleRetakeMissed() {
        if (lastGradeReport == null || lastGradeReport.missedCards().isEmpty() || currentDeck == null) {
            return;
        }
        List<PracticeCard> missedCards = lastGradeReport.missedCards();
        TestConfig baseConfig = lastTestConfig == null ? TestConfig.defaults() : lastTestConfig;
        TestConfig retakeConfig = new TestConfig(
                missedCards.size(),
                baseConfig.direction(),
                baseConfig.enabledTypes(),
                baseConfig.enableCloze(),
                baseConfig.matchOptions()
        );
        retakeMode = true;
        List<PracticeCard> pool = allDeckCards.isEmpty() ? missedCards : allDeckCards;
        generateAndStartTestAsync(missedCards, pool, retakeConfig);
    }

    @FXML
    private void handlePracticeMissedInLearn() {
        if (currentDeckId == null || onOpenLearn == null || !canOpenLearn.getAsBoolean()) {
            return;
        }
        Long targetDeckId = currentDeckId;
        finishAndCleanup();
        onOpenLearn.accept(targetDeckId);
    }

    @FXML
    private void handleNewTest() {
        stopTtsPlayback();
        retakeMode = false;
        activeTestSubmitted = false;
        currentSheet = null;
        clearActiveAnswers();
        showPhase(Phase.SETUP);
        loadDeckAndCardsAsync(false);
    }

    @FXML
    private void handleBackToStudyHub() {
        if (!confirmExitIfNeeded()) {
            return;
        }
        finishAndCleanup();
        if (onReturnToLauncher != null) {
            onReturnToLauncher.run();
        }
    }

    @FXML
    private void handleGraduateToFsrs() {
        if (lastGradeReport == null || fsrsHandoffCompleted || graduateToFsrsButton == null) {
            return;
        }
        graduateToFsrsButton.setDisable(true);
        TestGradeReport reportToSync = lastGradeReport;
        long generation = resultsAsyncGeneration;
        backgroundTaskExecutor.runAsync(
                () -> practiceSessionService.handoffTestReport(reportToSync),
                result -> {
                    if (generation != resultsAsyncGeneration) {
                        return;
                    }
                    lastHandoffResult = result;
                    fsrsHandoffCompleted = true;
                    updateFsrsHandoffStatusUi();
                },
                error -> {
                    if (generation != resultsAsyncGeneration) {
                        return;
                    }
                    graduateToFsrsButton.setDisable(false);
                    showError(error);
                }
        );
    }

    private void loadDeckAndCardsAsync(boolean loadAllPool) {
        if (currentDeckId == null) {
            return;
        }
        long generation = ++dataLoadGeneration;
        long deckId = currentDeckId;
        CardScope scopeToLoad = selectedScope;
        loadingDeckData = true;
        updateSetupAvailabilityLabel();
        updateSetupValidationState();

        backgroundTaskExecutor.runAsync(() -> {
            Deck deck = deckService.getDeck(deckId)
                    .orElseThrow(() -> new IllegalArgumentException("Deck not found: " + deckId));
            List<PracticeCard> pool = loadAllPool || allDeckCards.isEmpty()
                    ? practiceSessionService.loadPracticeCards(
                            deckId, deck.targetLanguage(), CardScope.ALL_ACTIVE, PracticeMode.TEST)
                    : allDeckCards;
            List<PracticeCard> scoped = scopeToLoad == CardScope.ALL_ACTIVE
                    ? pool
                    : practiceSessionService.loadPracticeCards(
                            deckId, deck.targetLanguage(), scopeToLoad, PracticeMode.TEST);
            return new LoadedDeckPayload(deck, pool, scoped);
        }, payload -> {
            if (generation != dataLoadGeneration) {
                return;
            }
            loadingDeckData = false;
            currentDeck = payload.deck();
            allDeckCards = payload.allActiveCards();
            scopedCards = payload.scopedCards();
            applyDeckHeaders(currentDeck);
            updateDirectionVisibilityForLanguage();
            updateSetupAvailabilityLabel();
            updateSetupValidationState();
        }, error -> {
            if (generation != dataLoadGeneration) {
                return;
            }
            loadingDeckData = false;
            updateSetupAvailabilityLabel();
            updateSetupValidationState();
            showError(error);
        });
    }

    private void generateAndStartTestAsync(
            List<PracticeCard> sourceCards,
            List<PracticeCard> distractorPool,
            TestConfig config
    ) {
        if (currentDeck == null || sourceCards.isEmpty()) {
            return;
        }
        long generation = ++testGenGeneration;
        generatingTest = true;
        if (startTestButton != null) {
            startTestButton.setDisable(true);
        }
        if (retakeMissedButton != null) {
            retakeMissedButton.setDisable(true);
        }

        Deck deckSnapshot = currentDeck;
        List<PracticeCard> sourceSnapshot = List.copyOf(sourceCards);
        List<PracticeCard> poolSnapshot = List.copyOf(distractorPool);
        Random random = randomSupplier.get();

        backgroundTaskExecutor.runAsync(() -> {
            Supplier<Optional<String>> fallbackSupplier =
                    practiceSessionService.createDictionaryDistractorSupplier(
                            deckSnapshot.targetLanguage(),
                            deckSnapshot.definitionLanguage(),
                            deckSnapshot.level()
                    );
            return testGenerator.generate(sourceSnapshot, poolSnapshot, config, fallbackSupplier, random);
        }, sheet -> {
            if (generation != testGenGeneration) {
                return;
            }
            generatingTest = false;
            if (retakeMissedButton != null) {
                retakeMissedButton.setDisable(false);
            }
            updateSetupValidationState();
            if (sheet.isEmpty()) {
                showPhase(Phase.SETUP);
                return;
            }
            currentSheet = sheet;
            lastTestConfig = config;
            lastGradeReport = null;
            lastSavedSession = null;
            activeTestSubmitted = false;
            testStartedAt = clock.instant();
            clearActiveAnswers();
            renderActiveTestSheet(sheet);
            showPhase(Phase.ACTIVE_TEST);
            if (testActiveScrollPane != null) {
                testActiveScrollPane.setVvalue(0.0);
            }
        }, error -> {
            if (generation != testGenGeneration) {
                return;
            }
            generatingTest = false;
            if (retakeMissedButton != null) {
                retakeMissedButton.setDisable(false);
            }
            updateSetupValidationState();
            showError(error);
        });
    }

    private void persistSessionAndProbeFsrsAsync(
            TestGradeReport report,
            Instant startedAt,
            Instant completedAt,
            long durationMs
    ) {
        if (currentDeck == null || currentSheet == null) {
            return;
        }
        long generation = ++resultsAsyncGeneration;
        PracticeSession session = new PracticeSession(
                null,
                currentDeck.id(),
                currentDeck.targetLanguage(),
                PracticeSession.MODE_TEST,
                selectedScope.name(),
                currentSheet.config().direction().name(),
                report.totalItems(),
                report.correctItems(),
                report.scorePercent(),
                durationMs,
                startedAt,
                completedAt
        );
        Set<Long> eligibleCandidateIds = report.eligibleFsrsRatings().keySet();

        backgroundTaskExecutor.runAsync(() -> {
            PracticeSession saved = practiceSessionService.savePracticeSession(session);
            int eligibleCount = practiceSessionService.countEligibleFsrsCards(eligibleCandidateIds);
            return new PostSubmitPayload(saved, eligibleCount);
        }, payload -> {
            if (generation != resultsAsyncGeneration) {
                return;
            }
            lastSavedSession = payload.savedSession();
            eligibleFsrsCount = payload.eligibleFsrsCount();
            updateFsrsHandoffBannerUi();
        }, error -> {
            if (generation != resultsAsyncGeneration) {
                return;
            }
            showError(error);
        });
    }

    private void renderActiveTestSheet(TestSheet sheet) {
        testQuestionsContainer.getChildren().clear();
        testJumpStripPane.getChildren().clear();
        jumpButtonsByNumber.clear();
        questionCardsByNumber.clear();
        activeLocaleUpdaters.clear();

        for (TestQuestion question : sheet.questions()) {
            int qNum = question.questionNumber();

            Button jumpButton = new Button(Integer.toString(qNum));
            jumpButton.setId("testJumpButton_" + qNum);
            jumpButton.getStyleClass().add("test-mode-jump-pill");
            jumpButton.setFocusTraversable(false);
            Tooltip jumpTip = new Tooltip(localizationManager.get("practice.test.active.jumpTooltip", qNum));
            jumpButton.setTooltip(jumpTip);
            activeLocaleUpdaters.add(() ->
                    jumpTip.setText(localizationManager.get("practice.test.active.jumpTooltip", qNum)));
            jumpButton.setOnAction(event -> scrollToQuestion(qNum));
            MotionHelper.installTactileFeedback(jumpButton);
            jumpButtonsByNumber.put(qNum, jumpButton);
            testJumpStripPane.getChildren().add(jumpButton);

            VBox cardNode = buildActiveQuestionCard(question);
            cardNode.setId("testQuestionCard_" + qNum);
            questionCardsByNumber.put(qNum, cardNode);
            testQuestionsContainer.getChildren().add(cardNode);
        }

        updateAnsweredProgressUi();
    }

    private VBox buildActiveQuestionCard(TestQuestion question) {
        VBox card = new VBox(12);
        card.getStyleClass().addAll("card-panel", "test-mode-question-card");

        int qNum = question.questionNumber();
        Label numberBadge = new Label(localizationManager.get("practice.test.question.number", qNum));
        numberBadge.getStyleClass().addAll("badge", "badge-sakura");
        numberBadge.setMinWidth(Region.USE_PREF_SIZE);

        Label typeBadge = new Label(localizeQuestionType(question.type()));
        typeBadge.getStyleClass().addAll("badge", "badge-accent");
        typeBadge.setMinWidth(Region.USE_PREF_SIZE);

        HBox headerRow = new HBox(8, numberBadge, typeBadge);
        headerRow.setAlignment(Pos.CENTER_LEFT);

        if (question.sourceCards().size() == 1) {
            PracticeCard singleCard = question.sourceCards().getFirst();
            if (singleCard.cardType() != CardType.VOCABULARY) {
                Label cardTypeBadge = new Label(localizationManager.get("cardType." + singleCard.cardType().name()));
                cardTypeBadge.getStyleClass().addAll("badge", "badge-pos");
                cardTypeBadge.setMinWidth(Region.USE_PREF_SIZE);
                headerRow.getChildren().add(cardTypeBadge);
                activeLocaleUpdaters.add(() ->
                        cardTypeBadge.setText(localizationManager.get("cardType." + singleCard.cardType().name())));
            }
        }

        activeLocaleUpdaters.add(() -> {
            numberBadge.setText(localizationManager.get("practice.test.question.number", qNum));
            typeBadge.setText(localizeQuestionType(question.type()));
        });

        card.getChildren().add(headerRow);

        switch (question) {
            case TestQuestion.MultipleChoiceQuestion mcq -> populateMultipleChoiceBody(card, mcq);
            case TestQuestion.WrittenQuestion written -> populateWrittenBody(card, written);
            case TestQuestion.TrueFalseQuestion tf -> populateTrueFalseBody(card, tf);
            case TestQuestion.MatchingQuestion matching -> populateMatchingBody(card, matching);
        }
        return card;
    }

    private void populateMultipleChoiceBody(VBox card, TestQuestion.MultipleChoiceQuestion mcq) {
        Label promptLabel = createWrappedPromptLabel(mcq.promptText());
        card.getChildren().add(promptLabel);

        VBox optionsBox = new VBox(8);
        ToggleGroup optionGroup = new ToggleGroup();
        int optionIndex = 0;
        for (String optionText : mcq.options()) {
            RadioButton optionButton = new RadioButton(optionText);
            optionButton.setId("testMcqOption_" + mcq.questionNumber() + "_" + optionIndex);
            optionButton.setToggleGroup(optionGroup);
            optionButton.setUserData(optionText);
            optionButton.setWrapText(true);
            optionButton.setMaxWidth(Double.MAX_VALUE);
            optionButton.getStyleClass().add("test-mode-mcq-option");
            optionsBox.getChildren().add(optionButton);
            optionIndex++;
        }

        optionGroup.selectedToggleProperty().addListener((obs, oldToggle, newToggle) -> {
            if (newToggle == null) {
                selectedChoices.remove(mcq.questionNumber());
            } else {
                selectedChoices.put(mcq.questionNumber(), String.valueOf(newToggle.getUserData()));
            }
            updateJumpPillState(mcq);
            updateAnsweredProgressUi();
        });

        card.getChildren().add(optionsBox);
    }

    private void populateWrittenBody(VBox card, TestQuestion.WrittenQuestion written) {
        if (written.isCloze()) {
            Label clozeCue = new Label(localizationManager.get("practice.test.question.clozeCue"));
            clozeCue.getStyleClass().add("test-mode-question-cue");
            clozeCue.setWrapText(true);
            activeLocaleUpdaters.add(() ->
                    clozeCue.setText(localizationManager.get("practice.test.question.clozeCue")));
            card.getChildren().add(clozeCue);
        }

        Label promptLabel = createWrappedPromptLabel(written.promptText());
        card.getChildren().add(promptLabel);

        if (written.isCloze() && !written.clozePrompt().translation().isBlank()) {
            Label translationLabel = new Label(written.clozePrompt().translation());
            translationLabel.getStyleClass().add("muted-label");
            translationLabel.setWrapText(true);
            SelectableTextHelper.makeSelectable(translationLabel);
            card.getChildren().add(translationLabel);
        }

        if (written.effectiveDirection() == PromptDirection.TERM_TO_READING) {
            Label readingCue = new Label(localizationManager.get("practice.test.question.readingCue"));
            readingCue.getStyleClass().add("test-mode-question-cue");
            readingCue.setWrapText(true);
            activeLocaleUpdaters.add(() ->
                    readingCue.setText(localizationManager.get("practice.test.question.readingCue")));
            card.getChildren().add(readingCue);
        }

        TextField inputField = new TextField();
        inputField.setId("testWrittenInput_" + written.questionNumber());
        inputField.getStyleClass().add("test-mode-written-input");
        inputField.setPromptText(localizationManager.get("practice.test.question.writtenPrompt"));
        activeLocaleUpdaters.add(() ->
                inputField.setPromptText(localizationManager.get("practice.test.question.writtenPrompt")));

        inputField.textProperty().addListener((obs, oldText, newText) -> {
            String trimmed = newText == null ? "" : newText.trim();
            if (trimmed.isEmpty()) {
                writtenAnswers.remove(written.questionNumber());
            } else {
                writtenAnswers.put(written.questionNumber(), newText);
            }
            updateJumpPillState(written);
            updateAnsweredProgressUi();
        });

        card.getChildren().add(inputField);
    }

    private void populateTrueFalseBody(VBox card, TestQuestion.TrueFalseQuestion tf) {
        Label cueLabel = new Label(localizationManager.get("practice.test.question.trueFalseCue"));
        cueLabel.getStyleClass().add("test-mode-question-cue");
        cueLabel.setWrapText(true);
        activeLocaleUpdaters.add(() ->
                cueLabel.setText(localizationManager.get("practice.test.question.trueFalseCue")));
        card.getChildren().add(cueLabel);

        VBox statementBox = new VBox(8);
        statementBox.getStyleClass().add("test-mode-tf-statement-box");
        Label promptLabel = createWrappedPromptLabel(tf.promptText());
        Label arrowLabel = new Label("->");
        arrowLabel.getStyleClass().add("test-mode-tf-arrow");
        Label displayedLabel = new Label(tf.displayedAnswer());
        displayedLabel.getStyleClass().add("test-mode-tf-displayed");
        displayedLabel.setWrapText(true);
        displayedLabel.setMaxWidth(Double.MAX_VALUE);
        SelectableTextHelper.makeSelectable(displayedLabel);
        statementBox.getChildren().addAll(promptLabel, arrowLabel, displayedLabel);
        card.getChildren().add(statementBox);

        ToggleGroup tfGroup = new ToggleGroup();
        ToggleButton truePill = new ToggleButton(localizationManager.get("practice.test.question.true"));
        truePill.setId("testTfTrue_" + tf.questionNumber());
        truePill.setToggleGroup(tfGroup);
        truePill.setUserData(Boolean.TRUE);
        truePill.getStyleClass().addAll("test-mode-tf-pill", "test-mode-tf-true");
        truePill.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(truePill, Priority.ALWAYS);

        ToggleButton falsePill = new ToggleButton(localizationManager.get("practice.test.question.false"));
        falsePill.setId("testTfFalse_" + tf.questionNumber());
        falsePill.setToggleGroup(tfGroup);
        falsePill.setUserData(Boolean.FALSE);
        falsePill.getStyleClass().addAll("test-mode-tf-pill", "test-mode-tf-false");
        falsePill.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(falsePill, Priority.ALWAYS);

        activeLocaleUpdaters.add(() -> {
            truePill.setText(localizationManager.get("practice.test.question.true"));
            falsePill.setText(localizationManager.get("practice.test.question.false"));
        });

        tfGroup.selectedToggleProperty().addListener((obs, oldToggle, newToggle) -> {
            if (newToggle == null) {
                trueFalseAnswers.remove(tf.questionNumber());
            } else {
                trueFalseAnswers.put(tf.questionNumber(), (Boolean) newToggle.getUserData());
            }
            updateJumpPillState(tf);
            updateAnsweredProgressUi();
        });

        HBox pillsRow = new HBox(10, truePill, falsePill);
        pillsRow.setAlignment(Pos.CENTER_LEFT);
        card.getChildren().add(pillsRow);
    }

    private void populateMatchingBody(VBox card, TestQuestion.MatchingQuestion matching) {
        Label cueLabel = new Label(localizationManager.get("practice.test.question.matchingCue"));
        cueLabel.getStyleClass().add("test-mode-question-cue");
        cueLabel.setWrapText(true);
        activeLocaleUpdaters.add(() ->
                cueLabel.setText(localizationManager.get("practice.test.question.matchingCue")));
        card.getChildren().add(cueLabel);

        VBox rowsBox = new VBox(10);
        int qNum = matching.questionNumber();
        for (MatchingPair pair : matching.pairs()) {
            Label pairPrompt = new Label(pair.promptText());
            pairPrompt.getStyleClass().add("test-mode-matching-prompt");
            pairPrompt.setWrapText(true);
            pairPrompt.setMaxWidth(Double.MAX_VALUE);
            SelectableTextHelper.makeSelectable(pairPrompt);
            HBox.setHgrow(pairPrompt, Priority.ALWAYS);

            ComboBox<String> answerCombo = new ComboBox<>();
            answerCombo.setId("testMatchingCombo_" + qNum + "_" + pair.cardId());
            answerCombo.getStyleClass().add("test-mode-matching-combo");
            answerCombo.setPrefWidth(270);
            answerCombo.setMinWidth(210);
            answerCombo.setMaxWidth(320);
            answerCombo.getItems().setAll(matching.shuffledAnswerChoices());
            answerCombo.setPromptText(localizationManager.get("practice.test.question.matchingSelect"));
            answerCombo.setCellFactory(listView -> createWrappingComboCell());
            answerCombo.setButtonCell(createWrappingComboCell());
            MotionHelper.installSmoothDropdown(answerCombo);

            activeLocaleUpdaters.add(() ->
                    answerCombo.setPromptText(localizationManager.get("practice.test.question.matchingSelect")));

            answerCombo.valueProperty().addListener((obs, oldVal, newVal) -> {
                Map<Long, String> blockMap = matchingAnswers.computeIfAbsent(qNum, ignored -> new LinkedHashMap<>());
                if (newVal == null || newVal.isBlank()) {
                    blockMap.remove(pair.cardId());
                } else {
                    blockMap.put(pair.cardId(), newVal);
                }
                updateJumpPillState(matching);
                updateAnsweredProgressUi();
            });

            HBox row = new HBox(14, pairPrompt, answerCombo);
            row.setAlignment(Pos.CENTER_LEFT);
            row.getStyleClass().add("test-mode-matching-row");
            rowsBox.getChildren().add(row);
        }
        card.getChildren().add(rowsBox);
    }

    private ListCell<String> createWrappingComboCell() {
        return new ListCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setTooltip(null);
                } else {
                    setText(item);
                    setWrapText(true);
                    setTooltip(new Tooltip(item));
                }
            }
        };
    }

    private void renderResultsView(TestGradeReport report) {
        if (currentDeck != null) {
            testResultsDeckTitleLabel.setText(currentDeck.title());
        }
        testResultsTitleLabel.setText(localizationManager.get("practice.test.results.title"));

        String formattedDuration = StudyIntervalFormatter.formatTimer((int) Math.max(0L, lastDurationMs / 1000L));
        String subtitleKey = retakeMode
                ? "practice.test.results.retakeSubtitle"
                : "practice.test.results.subtitle";
        testResultsSubtitleLabel.setText(localizationManager.get(
                subtitleKey, report.correctItems(), report.totalItems(), formattedDuration));

        updateScoreRingValues(report.scorePercent(), report.correctItems(), report.totalItems());
        renderTypeBreakdown(report);
        updateResultsActionButtons(report);
        updateFsrsHandoffBannerUi();
        renderResultComparisonCards(report);
    }

    private void renderTypeBreakdown(TestGradeReport report) {
        testTypeBreakdownBox.getChildren().clear();
        for (Map.Entry<TestQuestionType, TestGradeReport.TypeScoreBreakdown> entry
                : report.breakdownByType().entrySet()) {
            TestQuestionType type = entry.getKey();
            TestGradeReport.TypeScoreBreakdown breakdown = entry.getValue();
            long roundedPercent = Math.round(breakdown.accuracyPercent());
            Label chip = new Label(localizationManager.get(
                    "practice.test.results.breakdownItem",
                    localizeQuestionType(type),
                    breakdown.correct(),
                    breakdown.total(),
                    roundedPercent
            ));
            chip.getStyleClass().add("test-mode-breakdown-chip");
            testTypeBreakdownBox.getChildren().add(chip);
        }
    }

    private void updateResultsActionButtons(TestGradeReport report) {
        boolean hasMissed = !report.missedCards().isEmpty();
        retakeMissedButton.setVisible(hasMissed);
        retakeMissedButton.setManaged(hasMissed);
        retakeMissedButton.setDisable(false);

        boolean showLearnCta = hasMissed && onOpenLearn != null && canOpenLearn.getAsBoolean();
        practiceMissedInLearnButton.setVisible(showLearnCta);
        practiceMissedInLearnButton.setManaged(showLearnCta);
    }

    private void updateFsrsHandoffBannerUi() {
        boolean showBanner = eligibleFsrsCount > 0 || fsrsHandoffCompleted;
        testFsrsHandoffBox.setVisible(showBanner);
        testFsrsHandoffBox.setManaged(showBanner);
        if (!showBanner) {
            return;
        }
        graduateToFsrsButton.setText(
                localizationManager.get("practice.test.results.fsrsButton", eligibleFsrsCount));
        graduateToFsrsButton.setDisable(fsrsHandoffCompleted);
        updateFsrsHandoffStatusUi();
    }

    private void updateFsrsHandoffStatusUi() {
        if (!fsrsHandoffCompleted || lastHandoffResult == null) {
            testFsrsHandoffStatusLabel.setVisible(false);
            testFsrsHandoffStatusLabel.setManaged(false);
            return;
        }
        String message;
        if (lastHandoffResult.syncedCount() > 0 && lastHandoffResult.quotaSkippedCount() > 0) {
            message = localizationManager.get(
                    "practice.test.results.fsrsSyncedWithQuota",
                    lastHandoffResult.syncedCount(),
                    lastHandoffResult.quotaSkippedCount()
            );
        } else if (lastHandoffResult.syncedCount() > 0) {
            message = localizationManager.get(
                    "practice.test.results.fsrsSynced",
                    lastHandoffResult.syncedCount()
            );
        } else {
            message = localizationManager.get(
                    "practice.test.results.fsrsNoneSynced",
                    lastHandoffResult.quotaSkippedCount(),
                    lastHandoffResult.ineligibleSkippedCount()
            );
        }
        testFsrsHandoffStatusLabel.setText(message);
        testFsrsHandoffStatusLabel.setVisible(true);
        testFsrsHandoffStatusLabel.setManaged(true);
    }

    private void renderResultComparisonCards(TestGradeReport report) {
        testResultsItemsContainer.getChildren().clear();
        Map<Integer, TestQuestion> questionByNumber = new LinkedHashMap<>();
        if (currentSheet != null) {
            for (TestQuestion q : currentSheet.questions()) {
                questionByNumber.put(q.questionNumber(), q);
            }
        }

        int itemIndex = 0;
        for (TestItemGrade item : report.itemGrades()) {
            TestQuestion sourceQuestion = questionByNumber.get(item.questionNumber());
            VBox resultCard = buildResultComparisonCard(item, sourceQuestion, itemIndex);
            testResultsItemsContainer.getChildren().add(resultCard);
            itemIndex++;
        }
    }

    private VBox buildResultComparisonCard(TestItemGrade item, TestQuestion sourceQuestion, int index) {
        VBox card = new VBox(10);
        card.setId("testResultItemCard_" + index);
        card.getStyleClass().addAll(
                "card-panel",
                "test-mode-result-card",
                item.correct() ? "test-mode-result-card-correct" : "test-mode-result-card-incorrect"
        );

        Label numberBadge = new Label(localizationManager.get("practice.test.question.number", item.questionNumber()));
        numberBadge.getStyleClass().addAll("badge", "badge-accent");
        numberBadge.setMinWidth(Region.USE_PREF_SIZE);

        Label typeBadge = new Label(localizeQuestionType(item.questionType()));
        typeBadge.getStyleClass().addAll("badge", "badge-pos");
        typeBadge.setMinWidth(Region.USE_PREF_SIZE);

        Label statusPill = new Label(localizationManager.get(
                item.correct() ? "practice.test.results.correct" : "practice.test.results.incorrect"));
        statusPill.getStyleClass().addAll(
                "badge",
                item.correct() ? "test-mode-status-correct" : "test-mode-status-incorrect"
        );
        statusPill.setMinWidth(Region.USE_PREF_SIZE);

        HBox headerRow = new HBox(8, numberBadge, typeBadge, statusPill);
        headerRow.setAlignment(Pos.CENTER_LEFT);

        if (item.matchResult() != null && item.matchResult().isNearMatch()) {
            Label nearBadge = new Label(localizationManager.get("practice.test.results.nearMatch"));
            nearBadge.getStyleClass().addAll("badge", "badge-warning");
            nearBadge.setMinWidth(Region.USE_PREF_SIZE);
            headerRow.getChildren().add(nearBadge);
        }

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button replayButton = new Button(localizationManager.get("practice.test.results.playAudio"));
        replayButton.getStyleClass().addAll("secondary-button", "test-mode-audio-button");
        replayButton.setGraphic(VectorIconHelper.createIcon(Icon.SPEAKER, 14.0));
        replayButton.setFocusTraversable(false);
        replayButton.setMinWidth(Region.USE_PREF_SIZE);
        replayButton.setOnAction(event -> playCardAudioAsync(item.card(), replayButton));
        MotionHelper.installTactileFeedback(replayButton);

        headerRow.getChildren().addAll(spacer, replayButton);
        card.getChildren().add(headerRow);

        // Hiển thị nội dung câu hỏi và cách đọc bổ trợ (Kana cho JA hoặc IPA cho EN)
        String promptSummary = resolveResultPromptSummary(item, sourceQuestion);
        Label promptLabel = createWrappedPromptLabel(promptSummary);
        card.getChildren().add(promptLabel);

        if (item.card().hasReading()) {
            Label readingLabel = new Label(item.card().reading());
            readingLabel.getStyleClass().add("test-mode-result-reading");
            readingLabel.setWrapText(true);
            SelectableTextHelper.makeSelectable(readingLabel);
            card.getChildren().add(readingLabel);
        }

        // Bảng đối chiếu câu trả lời của người học và đáp án chuẩn
        VBox comparisonBox = new VBox(6);
        comparisonBox.getStyleClass().add("test-mode-comparison-box");

        String formattedSubmitted = formatSubmittedAnswer(item);
        String formattedExpected = formatExpectedAnswer(item);

        HBox userRow = createComparisonRow(
                localizationManager.get("practice.test.results.yourAnswer"),
                formattedSubmitted,
                item.correct() ? "test-mode-answer-correct" : "test-mode-answer-incorrect"
        );
        HBox expectedRow = createComparisonRow(
                localizationManager.get("practice.test.results.expectedAnswer"),
                formattedExpected,
                "test-mode-answer-expected"
        );
        comparisonBox.getChildren().addAll(userRow, expectedRow);

        if (sourceQuestion instanceof TestQuestion.TrueFalseQuestion tf && !tf.statementTrue()) {
            HBox actualRow = createComparisonRow(
                    localizationManager.get("practice.test.results.actualCorrect"),
                    tf.actualCorrectAnswer(),
                    "test-mode-answer-expected"
            );
            comparisonBox.getChildren().add(actualRow);
        }
        card.getChildren().add(comparisonBox);

        // Hiển thị dải chip chữ Hán có thể nhấp ở chế độ tiếng Nhật
        if (item.card().isJapanese()) {
            VBox kanjiChipSection = KanjiDetailDialog.createKanjiChipSection(
                    item.card().term(),
                    this::getWindow,
                    kanjiLookupService,
                    dictionaryLookupService,
                    radicalService,
                    ttsManager,
                    deckService,
                    cardService,
                    localizationManager,
                    themeManager,
                    backgroundTaskExecutor
            );
            if (kanjiChipSection != null) {
                card.getChildren().add(kanjiChipSection);
            }
        }

        return card;
    }

    private HBox createComparisonRow(String labelText, String valueText, String valueStyleClass) {
        Label keyLabel = new Label(labelText + ":");
        keyLabel.getStyleClass().add("test-mode-comparison-key");
        keyLabel.setMinWidth(132);

        Label valLabel = new Label(valueText);
        valLabel.getStyleClass().addAll("test-mode-comparison-value", valueStyleClass);
        valLabel.setWrapText(true);
        valLabel.setMaxWidth(Double.MAX_VALUE);
        SelectableTextHelper.makeSelectable(valLabel);
        HBox.setHgrow(valLabel, Priority.ALWAYS);

        HBox row = new HBox(10, keyLabel, valLabel);
        row.setAlignment(Pos.TOP_LEFT);
        return row;
    }

    private String resolveResultPromptSummary(TestItemGrade item, TestQuestion sourceQuestion) {
        if (sourceQuestion == null) {
            return item.card().term();
        }
        return switch (sourceQuestion) {
            case TestQuestion.MultipleChoiceQuestion mcq -> mcq.promptText();
            case TestQuestion.WrittenQuestion written -> written.promptText();
            case TestQuestion.TrueFalseQuestion tf -> tf.promptText() + "  ->  " + tf.displayedAnswer();
            case TestQuestion.MatchingQuestion matching -> {
                for (MatchingPair pair : matching.pairs()) {
                    if (pair.cardId() == item.card().cardId()) {
                        yield pair.promptText();
                    }
                }
                yield item.card().term();
            }
        };
    }

    private String formatSubmittedAnswer(TestItemGrade item) {
        if (item.submittedAnswer() == null || item.submittedAnswer().isBlank()) {
            return localizationManager.get("practice.test.results.noAnswer");
        }
        if (item.questionType() == TestQuestionType.TRUE_FALSE) {
            return "true".equalsIgnoreCase(item.submittedAnswer().trim())
                    ? localizationManager.get("practice.test.question.true")
                    : localizationManager.get("practice.test.question.false");
        }
        return item.submittedAnswer();
    }

    private String formatExpectedAnswer(TestItemGrade item) {
        if (item.questionType() == TestQuestionType.TRUE_FALSE) {
            return "true".equalsIgnoreCase(item.expectedAnswer().trim())
                    ? localizationManager.get("practice.test.question.true")
                    : localizationManager.get("practice.test.question.false");
        }
        return item.expectedAnswer();
    }

    private void playCardAudioAsync(PracticeCard card, Button triggerButton) {
        if (card == null) {
            return;
        }
        if (ttsManager == null) {
            showAudioStatus(localizationManager.get("tts.status.disabled"), true);
            return;
        }
        long generation = ++ttsPlaybackGeneration;
        if (triggerButton != null) {
            triggerButton.setDisable(true);
        }
        showAudioStatus(localizationManager.get("study.audio.playing"), false);
        backgroundTaskExecutor.runAsync(
                () -> ttsManager.speak(card.term(), card.targetLanguage()),
                result -> {
                    if (generation != ttsPlaybackGeneration) {
                        return;
                    }
                    if (triggerButton != null) {
                        triggerButton.setDisable(false);
                    }
                    handleTtsResult(result);
                },
                error -> {
                    if (generation != ttsPlaybackGeneration) {
                        return;
                    }
                    if (triggerButton != null) {
                        triggerButton.setDisable(false);
                    }
                    showAudioStatus(localizationManager.get("tts.status.failed"), true);
                }
        );
    }

    private void handleTtsResult(TtsPlaybackResult result) {
        if (result == null || result.cancelled() || result.succeeded()) {
            hideAudioStatus();
            return;
        }
        String statusCode = result.statusCode() == null || result.statusCode().isBlank()
                ? "tts.status.failed"
                : result.statusCode();
        showAudioStatus(localizationManager.get(statusCode), true);
    }

    private void showAudioStatus(String text, boolean isError) {
        if (testAudioStatusLabel == null) {
            return;
        }
        testAudioStatusLabel.setText(text);
        testAudioStatusLabel.getStyleClass().remove("study-status-banner-error");
        if (isError) {
            testAudioStatusLabel.getStyleClass().add("study-status-banner-error");
        }
        testAudioStatusLabel.setVisible(true);
        testAudioStatusLabel.setManaged(true);
    }

    private void hideAudioStatus() {
        if (testAudioStatusLabel == null) {
            return;
        }
        testAudioStatusLabel.setText("");
        testAudioStatusLabel.setVisible(false);
        testAudioStatusLabel.setManaged(false);
    }

    private void stopTtsPlayback() {
        ttsPlaybackGeneration++;
        if (ttsManager != null) {
            backgroundTaskExecutor.submitFireAndForget(ttsManager::stop);
        }
        hideAudioStatus();
    }

    private void initializeScoreRingView() {
        scoreRingCanvas = new Canvas(SCORE_RING_SIZE, SCORE_RING_SIZE);
        scoreRingPercentLabel = new Label("0%");
        scoreRingPercentLabel.getStyleClass().add("test-mode-ring-percent");
        scoreRingFractionLabel = new Label("0 / 0");
        scoreRingFractionLabel.getStyleClass().add("test-mode-ring-fraction");

        VBox centerBox = new VBox(2.0, scoreRingPercentLabel, scoreRingFractionLabel);
        centerBox.setAlignment(Pos.CENTER);
        centerBox.setMouseTransparent(true);

        testScoreRingHost.setMinSize(SCORE_RING_SIZE, SCORE_RING_SIZE);
        testScoreRingHost.setPrefSize(SCORE_RING_SIZE, SCORE_RING_SIZE);
        testScoreRingHost.setMaxSize(SCORE_RING_SIZE, SCORE_RING_SIZE);
        testScoreRingHost.getChildren().setAll(scoreRingCanvas, centerBox);
        redrawScoreRing();
    }

    private void updateScoreRingValues(double scorePercent, int correct, int total) {
        long rounded = Math.round(scorePercent);
        scoreRingPercentLabel.setText(rounded + "%");
        scoreRingFractionLabel.setText(correct + " / " + total);
        redrawScoreRing();
    }

    private void redrawScoreRing() {
        if (scoreRingCanvas == null) {
            return;
        }
        double percent = lastGradeReport == null ? 0.0 : lastGradeReport.scorePercent();
        double ratio = Math.max(0.0, Math.min(1.0, percent / 100.0));
        boolean lightTheme = !themeManager.isDarkTheme();

        GraphicsContext gc = scoreRingCanvas.getGraphicsContext2D();
        gc.clearRect(0, 0, SCORE_RING_SIZE, SCORE_RING_SIZE);

        double pad = SCORE_RING_STROKE / 2.0 + 4.0;
        double diameter = SCORE_RING_SIZE - pad * 2.0;

        // Vẽ rãnh nền của vòng tròn điểm số theo mẫu RadicalProgressRingView
        gc.setStroke(lightTheme ? Color.rgb(214, 198, 228, 0.55) : Color.rgb(255, 255, 255, 0.10));
        gc.setLineWidth(SCORE_RING_STROKE);
        gc.setLineCap(StrokeLineCap.ROUND);
        gc.strokeOval(pad, pad, diameter, diameter);

        if (ratio > 0.001) {
            LinearGradient arcGradient = createScoreArcGradient(percent, lightTheme);
            gc.setStroke(arcGradient);
            gc.setLineWidth(SCORE_RING_STROKE);
            gc.setLineCap(StrokeLineCap.ROUND);
            gc.strokeArc(pad, pad, diameter, diameter, 90.0, -360.0 * ratio, ArcType.OPEN);
        }
    }

    private static LinearGradient createScoreArcGradient(double percent, boolean lightTheme) {
        if (percent >= 80.0) {
            return lightTheme
                    ? new LinearGradient(0, 0, 1, 1, true, CycleMethod.NO_CYCLE,
                            new Stop(0.0, Color.web("#10B981")),
                            new Stop(1.0, Color.web("#047857")))
                    : new LinearGradient(0, 0, 1, 1, true, CycleMethod.NO_CYCLE,
                            new Stop(0.0, Color.web("#34D399")),
                            new Stop(1.0, Color.web("#10B981")));
        }
        if (percent >= 50.0) {
            return lightTheme
                    ? new LinearGradient(0, 0, 1, 1, true, CycleMethod.NO_CYCLE,
                            new Stop(0.0, Color.web("#EC4899")),
                            new Stop(1.0, Color.web("#A855F7")))
                    : new LinearGradient(0, 0, 1, 1, true, CycleMethod.NO_CYCLE,
                            new Stop(0.0, Color.web("#FF5C93")),
                            new Stop(1.0, Color.web("#D968C8")));
        }
        return lightTheme
                ? new LinearGradient(0, 0, 1, 1, true, CycleMethod.NO_CYCLE,
                        new Stop(0.0, Color.web("#F43F5E")),
                        new Stop(1.0, Color.web("#BE123C")))
                : new LinearGradient(0, 0, 1, 1, true, CycleMethod.NO_CYCLE,
                        new Stop(0.0, Color.web("#FB7185")),
                        new Stop(1.0, Color.web("#F43F5E")));
    }

    private void configureSetupControls() {
        count5Button.setToggleGroup(questionCountGroup);
        count10Button.setToggleGroup(questionCountGroup);
        count20Button.setToggleGroup(questionCountGroup);
        countAllButton.setToggleGroup(questionCountGroup);

        count5Button.setUserData(5);
        count10Button.setUserData(10);
        count20Button.setUserData(20);
        countAllButton.setUserData(TestConfig.ALL_QUESTIONS);

        count10Button.setSelected(true);
        questionCountGroup.selectedToggleProperty().addListener((obs, oldToggle, newToggle) -> {
            if (newToggle == null) {
                keepToggleSelected(oldToggle, count10Button);
                return;
            }
            selectedQuestionCount = (Integer) newToggle.getUserData();
        });

        testScopeAllButton.setToggleGroup(scopeGroup);
        testScopeStarredButton.setToggleGroup(scopeGroup);
        testScopeUnmasteredButton.setToggleGroup(scopeGroup);

        testScopeAllButton.setUserData(CardScope.ALL_ACTIVE);
        testScopeStarredButton.setUserData(CardScope.STARRED_ONLY);
        testScopeUnmasteredButton.setUserData(CardScope.UNMASTERED_ONLY);

        testScopeAllButton.setSelected(true);
        scopeGroup.selectedToggleProperty().addListener((obs, oldToggle, newToggle) -> {
            if (newToggle == null) {
                keepToggleSelected(oldToggle, testScopeAllButton);
                return;
            }
            CardScope nextScope = (CardScope) newToggle.getUserData();
            if (nextScope != selectedScope) {
                selectedScope = nextScope;
                if (currentDeckId != null) {
                    loadDeckAndCardsAsync(false);
                }
            }
        });

        testDirTermToMeaningButton.setToggleGroup(directionGroup);
        testDirMeaningToTermButton.setToggleGroup(directionGroup);
        testDirTermToReadingButton.setToggleGroup(directionGroup);

        testDirTermToMeaningButton.setUserData(PromptDirection.TERM_TO_MEANING);
        testDirMeaningToTermButton.setUserData(PromptDirection.MEANING_TO_TERM);
        testDirTermToReadingButton.setUserData(PromptDirection.TERM_TO_READING);

        testDirTermToMeaningButton.setSelected(true);
        directionGroup.selectedToggleProperty().addListener((obs, oldToggle, newToggle) -> {
            if (newToggle == null) {
                keepToggleSelected(oldToggle, testDirTermToMeaningButton);
                return;
            }
            selectedDirection = (PromptDirection) newToggle.getUserData();
        });

        ChangeListener<Boolean> typeSelectionListener = (obs, oldVal, newVal) -> {
            updateClozeToggleState();
            updateSetupValidationState();
        };
        typeMultipleChoiceCheckBox.selectedProperty().addListener(typeSelectionListener);
        typeWrittenCheckBox.selectedProperty().addListener(typeSelectionListener);
        typeTrueFalseCheckBox.selectedProperty().addListener(typeSelectionListener);
        typeMatchingCheckBox.selectedProperty().addListener(typeSelectionListener);
    }

    private void updateClozeToggleState() {
        if (enableClozeCheckBox == null || typeWrittenCheckBox == null) {
            return;
        }
        boolean writtenEnabled = typeWrittenCheckBox.isSelected();
        enableClozeCheckBox.setDisable(!writtenEnabled);
        if (!writtenEnabled && enableClozeCheckBox.isSelected()) {
            enableClozeCheckBox.setSelected(false);
        }
    }

    private void updateDirectionVisibilityForLanguage() {
        if (testDirTermToReadingButton == null) {
            return;
        }
        // Cách ly ngôn ngữ JA/EN: chỉ hiển thị chiều Thuật ngữ -> Cách đọc khi đang ở ngữ cảnh tiếng Nhật
        boolean showReadingDirection = isJapaneseContext();
        testDirTermToReadingButton.setVisible(showReadingDirection);
        testDirTermToReadingButton.setManaged(showReadingDirection);
        if (!showReadingDirection && selectedDirection == PromptDirection.TERM_TO_READING) {
            selectedDirection = PromptDirection.TERM_TO_MEANING;
            testDirTermToMeaningButton.setSelected(true);
        }
    }

    private boolean isJapaneseContext() {
        if (currentLearningLanguage != TargetLanguage.JA) {
            return false;
        }
        return currentDeck == null || currentDeck.targetLanguage() == TargetLanguage.JA;
    }

    private void updateSetupAvailabilityLabel() {
        if (testSetupAvailabilityLabel == null) {
            return;
        }
        if (loadingDeckData) {
            testSetupAvailabilityLabel.setText(localizationManager.get("practice.test.setup.loadingCards"));
        } else {
            testSetupAvailabilityLabel.setText(
                    localizationManager.get("practice.test.setup.availableCount", scopedCards.size()));
        }
    }

    private void updateSetupValidationState() {
        if (startTestButton == null || testSetupValidationLabel == null) {
            return;
        }
        Set<TestQuestionType> enabled = collectEnabledQuestionTypes();
        if (enabled.isEmpty()) {
            testSetupValidationLabel.setText(localizationManager.get("practice.test.setup.validation.noType"));
            testSetupValidationLabel.setVisible(true);
            testSetupValidationLabel.setManaged(true);
            startTestButton.setDisable(true);
            return;
        }
        if (!loadingDeckData && currentDeck != null && scopedCards.isEmpty()) {
            testSetupValidationLabel.setText(localizationManager.get("practice.test.setup.validation.noCards"));
            testSetupValidationLabel.setVisible(true);
            testSetupValidationLabel.setManaged(true);
            startTestButton.setDisable(true);
            return;
        }
        testSetupValidationLabel.setText("");
        testSetupValidationLabel.setVisible(false);
        testSetupValidationLabel.setManaged(false);
        startTestButton.setDisable(loadingDeckData || generatingTest || currentDeck == null);
    }

    private Set<TestQuestionType> collectEnabledQuestionTypes() {
        EnumSet<TestQuestionType> types = EnumSet.noneOf(TestQuestionType.class);
        if (typeMultipleChoiceCheckBox != null && typeMultipleChoiceCheckBox.isSelected()) {
            types.add(TestQuestionType.MULTIPLE_CHOICE);
        }
        if (typeWrittenCheckBox != null && typeWrittenCheckBox.isSelected()) {
            types.add(TestQuestionType.WRITTEN);
        }
        if (typeTrueFalseCheckBox != null && typeTrueFalseCheckBox.isSelected()) {
            types.add(TestQuestionType.TRUE_FALSE);
        }
        if (typeMatchingCheckBox != null && typeMatchingCheckBox.isSelected()) {
            types.add(TestQuestionType.MATCHING);
        }
        return types;
    }

    private void applyDeckHeaders(Deck deck) {
        if (deck == null) {
            return;
        }
        testSetupDeckTitleLabel.setText(deck.title());
        testActiveDeckTitleLabel.setText(deck.title());
        testResultsDeckTitleLabel.setText(deck.title());
        testSetupLangBadge.setText(deck.targetLanguage().name());
        testSetupLevelBadge.setText(deck.level().code());
    }

    private void updateJumpPillState(TestQuestion question) {
        Button pill = jumpButtonsByNumber.get(question.questionNumber());
        if (pill == null) {
            return;
        }
        pill.getStyleClass().removeAll("test-mode-jump-pill-answered", "test-mode-jump-pill-partial");
        int answered = countAnsweredInQuestion(question);
        int total = question.itemCount();
        if (answered >= total && total > 0) {
            pill.getStyleClass().add("test-mode-jump-pill-answered");
        } else if (answered > 0) {
            pill.getStyleClass().add("test-mode-jump-pill-partial");
        }
    }

    private void updateAnsweredProgressUi() {
        if (currentSheet == null) {
            return;
        }
        int answered = countAnsweredItems();
        int total = currentSheet.totalItems();
        testAnsweredCounterLabel.setText(
                localizationManager.get("practice.test.active.answeredCounter", answered, total));
        if (answered >= total && total > 0) {
            testActiveBottomHintLabel.setText(
                    localizationManager.get("practice.test.active.allAnswered", total));
        } else {
            testActiveBottomHintLabel.setText(
                    localizationManager.get("practice.test.active.remainingHint", answered, total));
        }
    }

    private int countAnsweredInQuestion(TestQuestion question) {
        return switch (question) {
            case TestQuestion.MultipleChoiceQuestion mcq -> {
                String choice = selectedChoices.get(mcq.questionNumber());
                yield choice != null && !choice.isBlank() ? 1 : 0;
            }
            case TestQuestion.WrittenQuestion written -> {
                String text = writtenAnswers.get(written.questionNumber());
                yield text != null && !text.isBlank() ? 1 : 0;
            }
            case TestQuestion.TrueFalseQuestion tf ->
                    trueFalseAnswers.get(tf.questionNumber()) != null ? 1 : 0;
            case TestQuestion.MatchingQuestion matching -> {
                Map<Long, String> pairs = matchingAnswers.get(matching.questionNumber());
                if (pairs == null || pairs.isEmpty()) {
                    yield 0;
                }
                int count = 0;
                for (MatchingPair pair : matching.pairs()) {
                    String value = pairs.get(pair.cardId());
                    if (value != null && !value.isBlank()) {
                        count++;
                    }
                }
                yield count;
            }
        };
    }

    private TestSubmission buildCurrentSubmission() {
        TestSubmission.Builder builder = TestSubmission.builder();
        for (Map.Entry<Integer, String> entry : selectedChoices.entrySet()) {
            builder.multipleChoice(entry.getKey(), entry.getValue());
        }
        for (Map.Entry<Integer, String> entry : writtenAnswers.entrySet()) {
            builder.written(entry.getKey(), entry.getValue());
        }
        for (Map.Entry<Integer, Boolean> entry : trueFalseAnswers.entrySet()) {
            if (entry.getValue() != null) {
                builder.trueFalse(entry.getKey(), entry.getValue());
            }
        }
        for (Map.Entry<Integer, Map<Long, String>> entry : matchingAnswers.entrySet()) {
            builder.matching(entry.getKey(), entry.getValue());
        }
        return builder.build();
    }

    private void clearActiveAnswers() {
        selectedChoices.clear();
        writtenAnswers.clear();
        trueFalseAnswers.clear();
        matchingAnswers.clear();
        jumpButtonsByNumber.clear();
        questionCardsByNumber.clear();
        activeLocaleUpdaters.clear();
    }

    private void scrollToQuestion(int questionNumber) {
        Node cardNode = questionCardsByNumber.get(questionNumber);
        if (cardNode == null || testActiveScrollPane == null || testQuestionsContainer == null) {
            return;
        }
        Bounds contentBounds = testQuestionsContainer.getBoundsInLocal();
        Bounds viewportBounds = testActiveScrollPane.getViewportBounds();
        double scrollableHeight = contentBounds.getHeight() - viewportBounds.getHeight();
        if (scrollableHeight <= 0.0) {
            testActiveScrollPane.setVvalue(0.0);
            return;
        }
        Bounds cardBounds = cardNode.getBoundsInParent();
        double targetY = Math.max(0.0, cardBounds.getMinY() - 12.0);
        double vvalue = Math.min(1.0, Math.max(0.0, targetY / scrollableHeight));
        testActiveScrollPane.setVvalue(vvalue);
    }

    private void showPhase(Phase phase) {
        this.currentPhase = phase;
        setPaneVisible(testSetupPane, phase == Phase.SETUP);
        setPaneVisible(testActivePane, phase == Phase.ACTIVE_TEST);
        setPaneVisible(testResultsPane, phase == Phase.RESULTS);
    }

    private static void setPaneVisible(Node pane, boolean visible) {
        if (pane != null) {
            pane.setVisible(visible);
            pane.setManaged(visible);
        }
    }

    private Label createWrappedPromptLabel(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("test-mode-prompt-text");
        label.setWrapText(true);
        label.setMaxWidth(Double.MAX_VALUE);
        SelectableTextHelper.makeSelectable(label);
        return label;
    }

    private String localizeQuestionType(TestQuestionType type) {
        return switch (type) {
            case MULTIPLE_CHOICE -> localizationManager.get("practice.test.type.MULTIPLE_CHOICE");
            case WRITTEN -> localizationManager.get("practice.test.type.WRITTEN");
            case TRUE_FALSE -> localizationManager.get("practice.test.type.TRUE_FALSE");
            case MATCHING -> localizationManager.get("practice.test.type.MATCHING");
        };
    }

    private void selectScopeToggle(CardScope scope) {
        Toggle target = switch (scope) {
            case STARRED_ONLY -> testScopeStarredButton;
            case UNMASTERED_ONLY -> testScopeUnmasteredButton;
            case ALL_ACTIVE, FSRS_DUE -> testScopeAllButton;
        };
        if (target != null) {
            target.setSelected(true);
        }
    }

    private void selectDirectionToggle(PromptDirection direction) {
        Toggle target = switch (direction) {
            case MEANING_TO_TERM -> testDirMeaningToTermButton;
            case TERM_TO_READING -> isJapaneseContext()
                    ? testDirTermToReadingButton
                    : testDirTermToMeaningButton;
            case TERM_TO_MEANING, AUDIO_TO_TERM, DICTIONARY_TO_FORM, AUDIO_TO_SENTENCE, AUDIO_TO_MEANING ->
                    testDirTermToMeaningButton;
        };
        if (target != null) {
            target.setSelected(true);
        }
    }

    private static CardScope normalizeTestScope(CardScope scope) {
        if (scope == CardScope.STARRED_ONLY || scope == CardScope.UNMASTERED_ONLY) {
            return scope;
        }
        return CardScope.ALL_ACTIVE;
    }

    private PromptDirection normalizeTestDirection(PromptDirection direction) {
        if (direction == PromptDirection.MEANING_TO_TERM) {
            return PromptDirection.MEANING_TO_TERM;
        }
        if (direction == PromptDirection.TERM_TO_READING && isJapaneseContext()) {
            return PromptDirection.TERM_TO_READING;
        }
        return PromptDirection.TERM_TO_MEANING;
    }

    private static void keepToggleSelected(Toggle previous, Toggle fallback) {
        if (previous != null) {
            previous.setSelected(true);
        } else if (fallback != null) {
            fallback.setSelected(true);
        }
    }

    private void configureIconsAndMotion() {
        startTestButton.setGraphic(VectorIconHelper.createIcon(Icon.PLAY_SOLID, 13.0, "vector-icon-solid-white"));
        submitTestButton.setGraphic(VectorIconHelper.createIcon(Icon.CHECK, 14.0, "vector-icon-white"));
        testExitActiveButton.setGraphic(VectorIconHelper.createIcon(Icon.EXIT, 14.0));
        testBackFromSetupButton.setGraphic(VectorIconHelper.createIcon(Icon.CHEVRON_LEFT, 14.0));
        retakeMissedButton.setGraphic(VectorIconHelper.createIcon(Icon.REFRESH, 14.0, "vector-icon-white"));
        graduateToFsrsButton.setGraphic(VectorIconHelper.createIcon(Icon.GRADUATION, 14.0, "vector-icon-white"));
        MotionHelper.installTactileFeedback(startTestButton);
        MotionHelper.installTactileFeedback(submitTestButton);
        MotionHelper.installTactileFeedback(testExitActiveButton);
        MotionHelper.installTactileFeedback(testBackFromSetupButton);
        MotionHelper.installTactileFeedback(retakeMissedButton);
        MotionHelper.installTactileFeedback(practiceMissedInLearnButton);
        MotionHelper.installTactileFeedback(newTestButton);
        MotionHelper.installTactileFeedback(backToStudyHubButton);
        MotionHelper.installTactileFeedback(graduateToFsrsButton);
    }

    private void bindStaticLabels() {
        localizationManager.bind(testSetupModeBadge, "practice.test.badge");
        localizationManager.bind(testActiveModeBadge, "practice.test.badge");
        localizationManager.bind(testResultsModeBadge, "practice.test.badge");
        localizationManager.bind(testBackFromSetupButton, "practice.test.setup.backToHub");
        localizationManager.bind(testSetupTitleLabel, "practice.test.setup.title");
        localizationManager.bind(testSetupSubtitleLabel, "practice.test.setup.subtitle");
        localizationManager.bind(testQuestionCountLabel, "practice.test.setup.questionCount");
        localizationManager.bind(countAllButton, "practice.test.setup.countAll");
        localizationManager.bind(testScopeLabel, "practice.test.setup.scope");
        localizationManager.bind(testScopeAllButton, "practice.test.setup.scopeAll");
        localizationManager.bind(testScopeStarredButton, "practice.test.setup.scopeStarred");
        localizationManager.bind(testScopeUnmasteredButton, "practice.test.setup.scopeUnmastered");
        localizationManager.bind(testDirectionLabel, "practice.test.setup.direction");
        localizationManager.bind(testDirTermToMeaningButton, "study.direction.termToMeaning");
        localizationManager.bind(testDirMeaningToTermButton, "study.direction.meaningToTerm");
        localizationManager.bind(testDirTermToReadingButton, "study.direction.termToReading");
        localizationManager.bind(testQuestionTypesLabel, "practice.test.setup.questionTypes");
        localizationManager.bind(typeMultipleChoiceCheckBox, "practice.test.setup.typeMultipleChoice");
        localizationManager.bind(typeWrittenCheckBox, "practice.test.setup.typeWritten");
        localizationManager.bind(typeTrueFalseCheckBox, "practice.test.setup.typeTrueFalse");
        localizationManager.bind(typeMatchingCheckBox, "practice.test.setup.typeMatching");
        localizationManager.bind(enableClozeCheckBox, "practice.test.setup.enableCloze");
        localizationManager.bind(testGrammarNoteLabel, "practice.test.setup.grammarNote");
        localizationManager.bind(startTestButton, "practice.test.setup.start");
        localizationManager.bind(testExitActiveButton, "practice.test.active.exit");
        localizationManager.bind(submitTestButton, "practice.test.active.submit");
        localizationManager.bind(testBreakdownHeadingLabel, "practice.test.results.breakdownTitle");
        localizationManager.bind(retakeMissedButton, "practice.test.results.retakeMissed");
        localizationManager.bind(practiceMissedInLearnButton, "practice.test.results.practiceMissedLearn");
        localizationManager.bind(newTestButton, "practice.test.results.newTest");
        localizationManager.bind(backToStudyHubButton, "practice.test.results.backToHub");
        localizationManager.bind(testFsrsHandoffTitleLabel, "practice.test.results.fsrsTitle");
        localizationManager.bind(testFsrsHandoffDescLabel, "practice.test.results.fsrsDescription");
        localizationManager.bind(testReviewHeadingLabel, "practice.test.results.reviewHeading");
    }

    private Window getWindow() {
        return testRootPane != null && testRootPane.getScene() != null
                ? testRootPane.getScene().getWindow()
                : null;
    }

    private void showError(Throwable error) {
        String message = error == null || error.getMessage() == null
                ? localizationManager.get("common.error")
                : error.getMessage();
        DialogHelper.showError(getWindow(), message, localizationManager, themeManager);
    }

    private record LoadedDeckPayload(
            Deck deck,
            List<PracticeCard> allActiveCards,
            List<PracticeCard> scopedCards
    ) {
    }

    private record PostSubmitPayload(
            PracticeSession savedSession,
            int eligibleFsrsCount
    ) {
    }
}
