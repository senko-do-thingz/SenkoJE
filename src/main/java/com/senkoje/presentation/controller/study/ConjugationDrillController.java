package com.senkoje.presentation.controller.study;

import com.senkoje.application.dto.TypingPreferences;
import com.senkoje.application.service.AppSettingsService;
import com.senkoje.application.service.DeckService;
import com.senkoje.application.service.PracticeSessionService;
import com.senkoje.domain.conjugation.ConjugationAnswerChecker;
import com.senkoje.domain.conjugation.ConjugationForm;
import com.senkoje.domain.conjugation.ConjugationResult;
import com.senkoje.domain.conjugation.ConjugationTarget;
import com.senkoje.domain.conjugation.Conjugator;
import com.senkoje.domain.conjugation.WordClass;
import com.senkoje.domain.conjugation.WordClassResolver;
import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.PracticeSession;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.practice.CardScope;
import com.senkoje.domain.practice.PracticeCard;
import com.senkoje.domain.practice.PracticeMode;
import com.senkoje.infrastructure.nlp.FuriganaSegment;
import com.senkoje.infrastructure.nlp.FuriganaSegmentBuilder;
import com.senkoje.infrastructure.nlp.KanaConverter;
import com.senkoje.infrastructure.tts.TtsManager;
import com.senkoje.infrastructure.tts.TtsVoice;
import com.senkoje.presentation.component.FuriganaView;
import com.senkoje.presentation.i18n.LocalizationManager;
import com.senkoje.presentation.theme.MotionHelper;
import com.senkoje.presentation.theme.ThemeManager;
import com.senkoje.presentation.theme.VectorIconHelper;
import com.senkoje.presentation.theme.VectorIconHelper.Icon;
import com.senkoje.presentation.util.BackgroundTaskExecutor;
import com.senkoje.presentation.util.DialogHelper;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.Toggle;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

/**
 * Bộ điều khiển Chế độ Luyện chia thể tiếng Nhật (Conjugation Drill Mode) triển khai {@link StudyModePane}.
 * Chỉ áp dụng cho bộ thẻ tiếng Nhật (JA), phân loại nhóm từ bằng {@link WordClassResolver} trên luồng nền,
 * chấm đáp án qua {@link ConjugationAnswerChecker}, giải thích quy tắc theo {@code conjugation.rule.*},
 * hỗ trợ gợi ý từng chữ Kana (Tab), ghi đè đáp án đúng, phát âm TTS tùy chọn khi có giọng JA,
 * và chỉ lưu lịch sử {@code practice_sessions} (tuyệt đối không ghi FSRS hay {@code card_learn_progress}).
 */
public class ConjugationDrillController implements StudyModePane {

    private static final int COUNT_ALL = -1;
    private static final long REPLAY_DEBOUNCE_NANOS = 350_000_000L;

    private static final List<FormGroupSpec> FORM_GROUPS = List.of(
            new FormGroupSpec("conjugation.group.polite", List.of(
                    ConjugationForm.POLITE_PRESENT,
                    ConjugationForm.POLITE_NEGATIVE,
                    ConjugationForm.POLITE_PAST,
                    ConjugationForm.POLITE_PAST_NEGATIVE
            )),
            new FormGroupSpec("conjugation.group.plain", List.of(
                    ConjugationForm.PLAIN_NEGATIVE,
                    ConjugationForm.PLAIN_PAST,
                    ConjugationForm.PLAIN_PAST_NEGATIVE
            )),
            new FormGroupSpec("conjugation.group.teConditional", List.of(
                    ConjugationForm.TE_FORM,
                    ConjugationForm.CONDITIONAL_BA,
                    ConjugationForm.CONDITIONAL_TARA
            )),
            new FormGroupSpec("conjugation.group.voice", List.of(
                    ConjugationForm.POTENTIAL,
                    ConjugationForm.PASSIVE,
                    ConjugationForm.CAUSATIVE,
                    ConjugationForm.CAUSATIVE_PASSIVE
            )),
            new FormGroupSpec("conjugation.group.other", List.of(
                    ConjugationForm.VOLITIONAL,
                    ConjugationForm.IMPERATIVE,
                    ConjugationForm.DESIRE_TAI
            ))
    );

    private static final Set<ConjugationForm> DEFAULT_SELECTED_FORMS = EnumSet.of(
            ConjugationForm.POLITE_PRESENT,
            ConjugationForm.POLITE_NEGATIVE,
            ConjugationForm.POLITE_PAST,
            ConjugationForm.POLITE_PAST_NEGATIVE,
            ConjugationForm.PLAIN_NEGATIVE,
            ConjugationForm.PLAIN_PAST,
            ConjugationForm.PLAIN_PAST_NEGATIVE,
            ConjugationForm.TE_FORM
    );

    private enum Phase {
        SETUP,
        ACTIVE_DRILL,
        SUMMARY
    }

    private final PracticeSessionService practiceSessionService;
    private final DeckService deckService;
    private final AppSettingsService appSettingsService;
    private final TtsManager ttsManager;
    private final WordClassResolver wordClassResolver;
    private final FuriganaSegmentBuilder furiganaSegmentBuilder;
    private final LocalizationManager localizationManager;
    private final ThemeManager themeManager;
    private final BackgroundTaskExecutor backgroundTaskExecutor;
    private final Clock clock;
    private final Runnable onReturnToLauncher;

    private final Conjugator conjugator = new Conjugator();
    private final ConjugationAnswerChecker answerChecker;

    private final ToggleGroup questionCountGroup = new ToggleGroup();
    private final ToggleGroup scopeGroup = new ToggleGroup();
    private final ToggleGroup scriptGroup = new ToggleGroup();

    private final Map<ConjugationForm, CheckBox> formCheckBoxes = new EnumMap<>(ConjugationForm.class);
    private final Map<String, Label> formGroupTitleLabels = new LinkedHashMap<>();
    private final Map<Long, Optional<WordClass>> wordClassSessionCache = new ConcurrentHashMap<>();

    private FuriganaView dictionaryFuriganaView;
    private Phase currentPhase = Phase.SETUP;
    private Long currentDeckId;
    private Deck currentDeck;
    private CardScope selectedScope = CardScope.ALL_ACTIVE;
    private int selectedQuestionCount = 10;
    private boolean kanaOnly = false;
    private boolean romajiTolerance = true;
    private boolean romajiUserModified = false;

    private List<EligibleCard> eligibleCards = List.of();
    private int unsupportedVocabCount = 0;
    private boolean resolvingPool = false;
    private boolean jaTtsAvailable = false;

    private List<DrillQuestion> drillQueue = List.of();
    private final List<DrillAttempt> attemptHistory = new ArrayList<>();
    private int currentQuestionIndex = 0;
    private int revealedHintKana = 0;
    private boolean awaitingContinue = false;
    private DrillAttempt currentAttempt;
    private Instant sessionStartedAt;
    private long lastDurationMs = 0L;
    private PracticeSession lastSavedSession;

    private long poolLoadGeneration = 0L;
    private long ttsPlaybackGeneration = 0L;
    private boolean ttsPlaying = false;
    private long lastPlaybackRequestNanos = 0L;

    private BooleanSupplier exitConfirmationHandler;
    private Supplier<Random> randomSupplier = Random::new;
    private ChangeListener<Locale> localeListener;
    private Consumer<TargetLanguage> learningLanguageListener;

    @FXML
    private StackPane conjugationRootPane;

    @FXML
    private VBox conjugationSetupPane;
    @FXML
    private Label conjugationSetupDeckTitleLabel;
    @FXML
    private Label conjugationSetupModeBadge;
    @FXML
    private Label conjugationSetupLangBadge;
    @FXML
    private Label conjugationSetupLevelBadge;
    @FXML
    private Button conjugationBackFromSetupButton;
    @FXML
    private ScrollPane conjugationSetupScrollPane;
    @FXML
    private VBox conjugationSetupCard;
    @FXML
    private Label conjugationSetupTitleLabel;
    @FXML
    private Label conjugationSetupSubtitleLabel;
    @FXML
    private Label conjugationEligibilityLabel;
    @FXML
    private Label conjugationFormsHeadingLabel;
    @FXML
    private Button conjugationSelectAllFormsButton;
    @FXML
    private Button conjugationResetFormsButton;
    @FXML
    private GridPane conjugationFormGroupsGrid;
    @FXML
    private Label conjugationQuestionCountLabel;
    @FXML
    private ToggleButton count10Button;
    @FXML
    private ToggleButton count20Button;
    @FXML
    private ToggleButton countAllButton;
    @FXML
    private Label conjugationScriptLabel;
    @FXML
    private ToggleButton scriptKanjiOrKanaButton;
    @FXML
    private ToggleButton scriptKanaOnlyButton;
    @FXML
    private Label conjugationScopeLabel;
    @FXML
    private ToggleButton scopeAllActiveButton;
    @FXML
    private ToggleButton scopeFsrsDueButton;
    @FXML
    private ToggleButton scopeStarredOnlyButton;
    @FXML
    private ToggleButton scopeUnmasteredOnlyButton;
    @FXML
    private Label conjugationTypingLabel;
    @FXML
    private CheckBox romajiToleranceCheckBox;
    @FXML
    private Label conjugationSetupValidationLabel;
    @FXML
    private Button conjugationStartButton;

    @FXML
    private VBox conjugationActivePane;
    @FXML
    private Label conjugationActiveDeckTitleLabel;
    @FXML
    private Label conjugationActiveModeBadge;
    @FXML
    private Label conjugationProgressLabel;
    @FXML
    private Label conjugationLiveScoreLabel;
    @FXML
    private Button conjugationExitButton;
    @FXML
    private ProgressBar conjugationProgressBar;
    @FXML
    private ScrollPane conjugationActiveScrollPane;
    @FXML
    private VBox conjugationStageCard;
    @FXML
    private Label conjugationPromptCueLabel;
    @FXML
    private Label conjugationTargetFormLabel;
    @FXML
    private HBox conjugationFuriganaHost;
    @FXML
    private Label conjugationMeaningLabel;
    @FXML
    private TextField conjugationAnswerField;
    @FXML
    private Button conjugationHintButton;
    @FXML
    private Button conjugationCheckButton;
    @FXML
    private Label conjugationHintLabel;
    @FXML
    private VBox conjugationFeedbackBox;
    @FXML
    private Label conjugationFeedbackTitleLabel;
    @FXML
    private Label conjugationFeedbackWordClassLabel;
    @FXML
    private Button conjugationSpeakAnswerButton;
    @FXML
    private Label conjugationFeedbackCanonicalLabel;
    @FXML
    private Label conjugationFeedbackYourAnswerLabel;
    @FXML
    private Label conjugationFeedbackAlternativesLabel;
    @FXML
    private Label conjugationFeedbackRuleLabel;
    @FXML
    private Label conjugationTtsStatusLabel;
    @FXML
    private Button conjugationOverrideButton;
    @FXML
    private Button conjugationContinueButton;
    @FXML
    private Label conjugationShortcutFooterLabel;

    @FXML
    private VBox conjugationSummaryPane;
    @FXML
    private Label conjugationSummaryDeckTitleLabel;
    @FXML
    private Label conjugationSummaryModeBadge;
    @FXML
    private ScrollPane conjugationSummaryScrollPane;
    @FXML
    private Label conjugationSummaryScoreLabel;
    @FXML
    private Label conjugationSummaryTitleLabel;
    @FXML
    private Label conjugationSummarySubtitleLabel;
    @FXML
    private Label conjugationSummaryFractionLabel;
    @FXML
    private Label conjugationSummaryDurationLabel;
    @FXML
    private Label conjugationSummaryUnsupportedLabel;
    @FXML
    private Button conjugationRetryMissedButton;
    @FXML
    private Button conjugationNewDrillButton;
    @FXML
    private Button conjugationSummaryBackButton;
    @FXML
    private Label conjugationBreakdownHeadingLabel;
    @FXML
    private FlowPane conjugationFormBreakdownBox;
    @FXML
    private Label conjugationMissedHeadingLabel;
    @FXML
    private Label conjugationPerfectLabel;
    @FXML
    private VBox conjugationMissedListBox;

    /**
     * Khởi tạo bộ điều khiển Chế độ Luyện chia thể tiếng Nhật với đầy đủ dịch vụ cần thiết.
     *
     * @param practiceSessionService dịch vụ luyện tập dùng nạp thẻ và lưu bản ghi practice_sessions
     * @param deckService dịch vụ bộ thẻ dùng truy xuất thông tin bộ thẻ
     * @param appSettingsService dịch vụ cài đặt tùy chọn để đọc cấu hình luyện gõ và lắng nghe ngôn ngữ học
     * @param ttsManager trình điều phối phát âm TTS ngoại tuyến (có thể null)
     * @param wordClassResolver bộ phân loại nhóm từ tiếng Nhật (Kuromoji)
     * @param furiganaSegmentBuilder bộ căn chỉnh Furigana cho thành phần {@link FuriganaView}
     * @param localizationManager trình quản lý song ngữ VI/EN
     * @param themeManager trình quản lý chủ đề Sáng/Tối
     * @param backgroundTaskExecutor bộ thực thi tác vụ nền bảo vệ luồng giao diện JavaFX
     * @param clock nguồn đồng hồ chuẩn tính thời lượng phiên
     * @param onReturnToLauncher hành động quay lại màn hình chọn chế độ học
     */
    public ConjugationDrillController(
            PracticeSessionService practiceSessionService,
            DeckService deckService,
            AppSettingsService appSettingsService,
            TtsManager ttsManager,
            WordClassResolver wordClassResolver,
            FuriganaSegmentBuilder furiganaSegmentBuilder,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            Clock clock,
            Runnable onReturnToLauncher
    ) {
        this.practiceSessionService = Objects.requireNonNull(
                practiceSessionService, "practiceSessionService must not be null");
        this.deckService = Objects.requireNonNull(deckService, "deckService must not be null");
        this.appSettingsService = appSettingsService;
        this.ttsManager = ttsManager;
        this.wordClassResolver = Objects.requireNonNull(wordClassResolver, "wordClassResolver must not be null");
        this.furiganaSegmentBuilder = furiganaSegmentBuilder == null
                ? new FuriganaSegmentBuilder()
                : furiganaSegmentBuilder;
        this.localizationManager = Objects.requireNonNull(
                localizationManager, "localizationManager must not be null");
        this.themeManager = Objects.requireNonNull(themeManager, "themeManager must not be null");
        this.backgroundTaskExecutor = Objects.requireNonNull(
                backgroundTaskExecutor, "backgroundTaskExecutor must not be null");
        this.clock = clock == null ? Clock.systemUTC() : clock;
        this.onReturnToLauncher = onReturnToLauncher;
        this.answerChecker = new ConjugationAnswerChecker(conjugator, practiceSessionService.getReadingNormalizer());
    }

    /**
     * Gắn hàm xác nhận thoát tùy chỉnh (hữu ích cho kiểm thử giao diện không chặn hộp thoại hệ thống).
     *
     * @param exitConfirmationHandler hàm trả về true nếu đồng ý thoát phiên đang làm
     */
    public void setExitConfirmationHandler(BooleanSupplier exitConfirmationHandler) {
        this.exitConfirmationHandler = exitConfirmationHandler;
    }

    /**
     * Gắn bộ sinh số ngẫu nhiên tùy chỉnh để kiểm thử thứ tự câu hỏi tất định.
     *
     * @param randomSupplier nhà cung cấp đối tượng Random
     */
    public void setRandomSupplier(Supplier<Random> randomSupplier) {
        this.randomSupplier = randomSupplier == null ? Random::new : randomSupplier;
    }

    @FXML
    private void initialize() {
        configureIconsAndMotion();
        configureFormChecklistGrid();
        configureSetupControls();
        configureQuestionStage();
        bindStaticLabels();

        localeListener = (obs, oldVal, newVal) -> refreshLocalization();
        localizationManager.localeProperty().addListener(localeListener);

        if (appSettingsService != null) {
            learningLanguageListener = newLang -> Platform.runLater(() -> {
                if (newLang != TargetLanguage.JA && conjugationRootPane != null
                        && conjugationRootPane.getScene() != null) {
                    // Cách ly nghiêm JA/EN: thoát chế độ Luyện chia thể ngay khi đổi sang ngôn ngữ học EN
                    finishAndCleanup();
                    if (onReturnToLauncher != null) {
                        onReturnToLauncher.run();
                    }
                }
            });
            appSettingsService.addLearningLanguageListener(learningLanguageListener);
        }

        showPhase(Phase.SETUP);
    }

    /**
     * Khởi tạo chế độ Luyện chia thể từ yêu cầu khởi chạy một bộ thẻ tiếng Nhật cụ thể.
     *
     * @param request yêu cầu khởi chạy chứa deckId và phạm vi thẻ ban đầu
     */
    public void initializeForLaunch(PracticeLaunchRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        if (request.deckId() == null) {
            throw new IllegalArgumentException("Conjugation Drill requires a single deck (deckId != null)");
        }
        this.currentDeckId = request.deckId();
        this.wordClassSessionCache.clear();
        this.eligibleCards = List.of();
        this.unsupportedVocabCount = 0;
        this.lastSavedSession = null;
        this.romajiUserModified = false;

        CardScope initialScope = request.scope() == null ? CardScope.ALL_ACTIVE : request.scope();
        selectScopeToggle(initialScope);
        showPhase(Phase.SETUP);
        loadSetupPoolAsync(true);
    }

    @Override
    public Node getRootNode() {
        return conjugationRootPane;
    }

    @Override
    public boolean hasActiveSession() {
        return currentPhase == Phase.ACTIVE_DRILL && !drillQueue.isEmpty();
    }

    @Override
    public boolean confirmExitIfNeeded() {
        // Chỉ yêu cầu xác nhận khi phiên đang chạy và người học đã trả lời ít nhất 1 câu
        if (!hasActiveSession() || attemptHistory.isEmpty()) {
            return true;
        }
        if (exitConfirmationHandler != null) {
            return exitConfirmationHandler.getAsBoolean();
        }
        return DialogHelper.showConfirmation(
                getWindow(),
                localizationManager.get("conjugation.exit.confirmTitle"),
                localizationManager.get("conjugation.exit.confirmMessage", attemptHistory.size()),
                localizationManager,
                themeManager
        );
    }

    @Override
    public void finishAndCleanup() {
        poolLoadGeneration++;
        stopTtsPlayback();
        if (localeListener != null) {
            localizationManager.localeProperty().removeListener(localeListener);
            localeListener = null;
        }
        if (appSettingsService != null && learningLanguageListener != null) {
            appSettingsService.removeLearningLanguageListener(learningLanguageListener);
            learningLanguageListener = null;
        }
        drillQueue = List.of();
        attemptHistory.clear();
        currentAttempt = null;
        awaitingContinue = false;
        currentPhase = Phase.SETUP;
    }

    @Override
    public boolean handleKeyEvent(KeyEvent event) {
        if (event == null) {
            return false;
        }
        if (event.getCode() == KeyCode.ESCAPE) {
            if (hasActiveSession()) {
                // Trả về false để StudyWorkspaceController gọi confirmExitIfNeeded() và dọn dẹp an toàn
                return false;
            }
            event.consume();
            handleBackToStudyHub();
            return true;
        }
        if (currentPhase != Phase.ACTIVE_DRILL || drillQueue.isEmpty()) {
            return false;
        }
        if (event.getCode() == KeyCode.TAB && !awaitingContinue) {
            event.consume();
            handleRevealHint();
            return true;
        }
        if (event.getCode() == KeyCode.ENTER && awaitingContinue) {
            event.consume();
            handleNextQuestion();
            return true;
        }
        if (event.getCode() == KeyCode.R && awaitingContinue && jaTtsAvailable) {
            event.consume();
            handleSpeakCorrectAnswer();
            return true;
        }
        return false;
    }

    @Override
    public void refreshLocalization() {
        updateLocalizedFormLabels();
        updateSetupDynamicLabels();
        if (currentPhase == Phase.ACTIVE_DRILL && !drillQueue.isEmpty()) {
            renderActiveQuestionText();
            if (awaitingContinue && currentAttempt != null) {
                renderFeedback(currentAttempt);
            }
        } else if (currentPhase == Phase.SUMMARY) {
            renderSummaryView();
        }
    }

    /**
     * Trả về số lượng thẻ đủ điều kiện chia thể trong phạm vi hiện tại (phục vụ kiểm thử).
     *
     * @return số thẻ đủ điều kiện
     */
    public int getEligibleCount() {
        return eligibleCards.size();
    }

    /**
     * Trả về số lượng thẻ VOCABULARY không thể phân loại chắc chắn trong phạm vi hiện tại (phục vụ kiểm thử).
     *
     * @return số thẻ không hỗ trợ
     */
    public int getUnsupportedCount() {
        return unsupportedVocabCount;
    }

    /**
     * Kiểm tra trạng thái đang tải và phân loại bộ thẻ trên luồng nền hay không.
     *
     * @return true nếu đang phân loại
     */
    public boolean isResolvingPool() {
        return resolvingPool;
    }

    /**
     * Kiểm tra đang hiển thị màn hình cấu hình hay không.
     *
     * @return true nếu đang ở giai đoạn SETUP
     */
    public boolean isShowingSetup() {
        return currentPhase == Phase.SETUP;
    }

    /**
     * Kiểm tra đang hiển thị màn hình câu hỏi hay không.
     *
     * @return true nếu đang ở giai đoạn ACTIVE_DRILL
     */
    public boolean isShowingActiveDrill() {
        return currentPhase == Phase.ACTIVE_DRILL;
    }

    /**
     * Kiểm tra đang hiển thị màn hình tổng kết hay không.
     *
     * @return true nếu đang ở giai đoạn SUMMARY
     */
    public boolean isShowingSummary() {
        return currentPhase == Phase.SUMMARY;
    }

    /**
     * Trả về câu hỏi chia thể hiện tại đang hiển thị (hoặc null nếu không trong phiên).
     *
     * @return câu hỏi hiện tại hoặc null
     */
    public DrillQuestion getCurrentQuestion() {
        if (currentPhase != Phase.ACTIVE_DRILL
                || drillQueue.isEmpty()
                || currentQuestionIndex < 0
                || currentQuestionIndex >= drillQueue.size()) {
            return null;
        }
        return drillQueue.get(currentQuestionIndex);
    }

    /**
     * Trả về kết quả lượt trả lời hiện tại sau khi kiểm tra (hoặc null nếu chưa gửi đáp án).
     *
     * @return lượt trả lời hiện tại hoặc null
     */
    public DrillAttempt getCurrentAttempt() {
        return currentAttempt;
    }

    /**
     * Trả về bản ghi {@link PracticeSession} gần nhất đã lưu vào SQLite (phục vụ kiểm thử).
     *
     * @return bản ghi phiên luyện tập đã lưu hoặc null nếu chưa hoàn tất lưu
     */
    public PracticeSession getLastSavedSession() {
        return lastSavedSession;
    }

    /**
     * Trả về trạng thái khả dụng giọng đọc TTS tiếng Nhật đã kiểm tra trên luồng nền.
     *
     * @return true nếu có giọng đọc JA khả dụng
     */
    public boolean isJaTtsAvailable() {
        return jaTtsAvailable;
    }

    @FXML
    private void handleBackToStudyHub() {
        if (hasActiveSession() && !confirmExitIfNeeded()) {
            return;
        }
        finishAndCleanup();
        if (onReturnToLauncher != null) {
            onReturnToLauncher.run();
        }
    }

    @FXML
    private void handleExitActiveDrill() {
        handleBackToStudyHub();
    }

    @FXML
    private void handleSelectAllForms() {
        for (CheckBox box : formCheckBoxes.values()) {
            box.setSelected(true);
        }
        updateSetupDynamicLabels();
    }

    @FXML
    private void handleResetDefaultForms() {
        for (Map.Entry<ConjugationForm, CheckBox> entry : formCheckBoxes.entrySet()) {
            entry.getValue().setSelected(DEFAULT_SELECTED_FORMS.contains(entry.getKey()));
        }
        updateSetupDynamicLabels();
    }

    @FXML
    private void handleStartDrill() {
        if (resolvingPool || currentDeck == null || currentDeck.targetLanguage() != TargetLanguage.JA) {
            return;
        }
        Set<ConjugationForm> selectedForms = collectSelectedForms();
        List<DrillQuestion> queue = buildDrillQueue(eligibleCards, selectedForms, selectedQuestionCount);
        if (queue.isEmpty()) {
            updateSetupDynamicLabels();
            return;
        }
        startDrillWithQuestions(queue);
    }

    @FXML
    public void handleSubmitOrContinue() {
        if (currentPhase != Phase.ACTIVE_DRILL || drillQueue.isEmpty()) {
            return;
        }
        if (awaitingContinue) {
            handleNextQuestion();
            return;
        }
        DrillQuestion question = getCurrentQuestion();
        if (question == null) {
            return;
        }
        String rawInput = conjugationAnswerField.getText() == null ? "" : conjugationAnswerField.getText().trim();
        ConjugationAnswerChecker.CheckResult checkResult = answerChecker.check(
                question.target(),
                question.form(),
                rawInput,
                romajiTolerance,
                kanaOnly
        );

        DrillAttempt attempt = new DrillAttempt(question, rawInput, checkResult, false);
        currentAttempt = attempt;
        attemptHistory.add(attempt);
        awaitingContinue = true;

        conjugationAnswerField.setEditable(false);
        conjugationHintButton.setDisable(true);
        conjugationCheckButton.setDisable(true);

        renderFeedback(attempt);
        updateActiveProgressBarAndCounters();
        if (conjugationContinueButton != null) {
            conjugationContinueButton.requestFocus();
        }
    }

    @FXML
    public void handleRevealHint() {
        if (currentPhase != Phase.ACTIVE_DRILL || awaitingContinue) {
            return;
        }
        DrillQuestion question = getCurrentQuestion();
        if (question == null) {
            return;
        }
        String canonicalReading = question.canonical().reading();
        int totalLength = canonicalReading.length();
        if (totalLength == 0 || revealedHintKana >= totalLength) {
            conjugationHintButton.setDisable(true);
            return;
        }
        revealedHintKana++;
        updateHintLabelDisplay(canonicalReading);
        if (revealedHintKana >= totalLength) {
            conjugationHintButton.setDisable(true);
        }
    }

    @FXML
    public void handleOverrideCorrect() {
        if (currentPhase != Phase.ACTIVE_DRILL || !awaitingContinue || currentAttempt == null) {
            return;
        }
        if (currentAttempt.effectiveCorrect()) {
            return;
        }
        DrillAttempt overridden = currentAttempt.withOverridden();
        currentAttempt = overridden;
        if (!attemptHistory.isEmpty()) {
            attemptHistory.set(attemptHistory.size() - 1, overridden);
        }
        renderFeedback(overridden);
        updateActiveProgressBarAndCounters();
    }

    @FXML
    public void handleNextQuestion() {
        if (currentPhase != Phase.ACTIVE_DRILL || !awaitingContinue) {
            return;
        }
        stopTtsPlayback();
        if (currentQuestionIndex + 1 >= drillQueue.size()) {
            completeDrillAndShowSummary();
            return;
        }
        currentQuestionIndex++;
        displayCurrentQuestion();
    }

    @FXML
    public void handleSpeakCorrectAnswer() {
        if (!jaTtsAvailable || ttsManager == null || currentAttempt == null) {
            return;
        }
        long nowNanos = System.nanoTime();
        if (ttsPlaying || (nowNanos - lastPlaybackRequestNanos) < REPLAY_DEBOUNCE_NANOS) {
            return;
        }
        lastPlaybackRequestNanos = nowNanos;
        ttsPlaying = true;

        String textToSpeak = currentAttempt.checkResult().canonical().surface();
        long generation = ++ttsPlaybackGeneration;
        conjugationSpeakAnswerButton.setDisable(true);
        hideTtsStatus();

        backgroundTaskExecutor.runAsync(
                () -> {
                    ttsManager.stop();
                    return ttsManager.speak(textToSpeak, TargetLanguage.JA);
                },
                result -> {
                    if (generation != ttsPlaybackGeneration) {
                        return;
                    }
                    ttsPlaying = false;
                    conjugationSpeakAnswerButton.setDisable(false);
                    if (result != null && !result.succeeded() && !result.cancelled()
                            && result.statusCode() != null && !result.statusCode().isBlank()) {
                        showTtsStatus(localizationManager.get(result.statusCode()));
                    }
                },
                error -> {
                    if (generation != ttsPlaybackGeneration) {
                        return;
                    }
                    ttsPlaying = false;
                    conjugationSpeakAnswerButton.setDisable(false);
                    showTtsStatus(localizationManager.get("tts.status.failed"));
                }
        );
    }

    @FXML
    private void handleRetryMissed() {
        List<DrillQuestion> missedQuestions = collectMissedAttempts().stream()
                .map(DrillAttempt::question)
                .toList();
        if (missedQuestions.isEmpty()) {
            return;
        }
        startDrillWithQuestions(missedQuestions);
    }

    @FXML
    private void handleNewDrill() {
        stopTtsPlayback();
        showPhase(Phase.SETUP);
        updateSetupDynamicLabels();
    }

    private void startDrillWithQuestions(List<DrillQuestion> questions) {
        stopTtsPlayback();
        this.drillQueue = List.copyOf(questions);
        this.attemptHistory.clear();
        this.currentQuestionIndex = 0;
        this.currentAttempt = null;
        this.awaitingContinue = false;
        this.sessionStartedAt = clock.instant();
        this.lastDurationMs = 0L;
        this.lastSavedSession = null;

        showPhase(Phase.ACTIVE_DRILL);
        displayCurrentQuestion();
    }

    private void displayCurrentQuestion() {
        DrillQuestion question = getCurrentQuestion();
        if (question == null) {
            return;
        }
        currentAttempt = null;
        awaitingContinue = false;
        revealedHintKana = 0;

        conjugationAnswerField.clear();
        conjugationAnswerField.setEditable(true);
        conjugationHintButton.setDisable(false);
        conjugationCheckButton.setDisable(false);

        conjugationHintLabel.setText("");
        conjugationHintLabel.setVisible(false);
        conjugationHintLabel.setManaged(false);

        conjugationFeedbackBox.setVisible(false);
        conjugationFeedbackBox.setManaged(false);
        hideTtsStatus();

        // Hiển thị thể từ điển kèm Furigana qua thành phần FuriganaView tái sử dụng
        FuriganaSegment segment = furiganaSegmentBuilder.buildSegment(
                question.target().term(),
                question.target().reading()
        );
        dictionaryFuriganaView.setSegments(List.of(segment));

        renderActiveQuestionText();
        updateActiveProgressBarAndCounters();
        MotionHelper.animateContentSwap(conjugationStageCard);
        Platform.runLater(() -> {
            if (currentPhase == Phase.ACTIVE_DRILL && conjugationAnswerField != null) {
                conjugationAnswerField.requestFocus();
            }
        });
    }

    private void renderActiveQuestionText() {
        DrillQuestion question = getCurrentQuestion();
        if (question == null) {
            return;
        }
        if (currentDeck != null) {
            conjugationActiveDeckTitleLabel.setText(currentDeck.title());
        }
        String formLabel = localizeForm(question.form());
        conjugationTargetFormLabel.setText(localizationManager.get("conjugation.question.targetFormPrefix", formLabel));
        conjugationMeaningLabel.setText(question.card().meaning());
        conjugationAnswerField.setPromptText(localizationManager.get(
                kanaOnly ? "conjugation.question.inputPromptKanaOnly" : "conjugation.question.inputPromptKanjiOrKana"));
        if (revealedHintKana > 0) {
            updateHintLabelDisplay(question.canonical().reading());
        }
        updateActiveProgressBarAndCounters();
    }

    private void updateHintLabelDisplay(String canonicalReading) {
        int clamped = Math.min(revealedHintKana, canonicalReading.length());
        StringBuilder masked = new StringBuilder(canonicalReading.length());
        masked.append(canonicalReading, 0, clamped);
        for (int i = clamped; i < canonicalReading.length(); i++) {
            masked.append('_');
        }
        conjugationHintLabel.setText(localizationManager.get("conjugation.question.hintDisplay", masked.toString()));
        conjugationHintLabel.setVisible(true);
        conjugationHintLabel.setManaged(true);
    }

    private void renderFeedback(DrillAttempt attempt) {
        ConjugationAnswerChecker.CheckResult check = attempt.checkResult();
        ConjugationResult canonical = check.canonical();

        conjugationFeedbackBox.getStyleClass().removeAll(
                "conjugation-feedback-correct", "conjugation-feedback-incorrect");
        conjugationFeedbackBox.getStyleClass().add(
                attempt.effectiveCorrect() ? "conjugation-feedback-correct" : "conjugation-feedback-incorrect");

        String titleKey;
        if (attempt.overridden()) {
            titleKey = "conjugation.feedback.overridden";
        } else if (check.correct()) {
            titleKey = check.canonicalMatch()
                    ? "conjugation.feedback.correct"
                    : "conjugation.feedback.correctAlternative";
        } else {
            titleKey = "conjugation.feedback.incorrect";
        }
        conjugationFeedbackTitleLabel.setText(localizationManager.get(titleKey));
        conjugationFeedbackWordClassLabel.setText(localizeWordClass(attempt.question().target().wordClass()));

        String canonicalText = canonical.surface().equals(canonical.reading())
                ? localizationManager.get("conjugation.feedback.canonical", canonical.surface())
                : localizationManager.get(
                        "conjugation.feedback.canonicalWithReading", canonical.surface(), canonical.reading());
        conjugationFeedbackCanonicalLabel.setText(canonicalText);

        boolean showYourAnswer = !attempt.effectiveCorrect() && !attempt.userInput().isBlank();
        conjugationFeedbackYourAnswerLabel.setText(
                showYourAnswer ? localizationManager.get("conjugation.feedback.yourAnswer", attempt.userInput()) : "");
        conjugationFeedbackYourAnswerLabel.setVisible(showYourAnswer);
        conjugationFeedbackYourAnswerLabel.setManaged(showYourAnswer);

        List<String> alternatives = check.alternativeAnswers();
        boolean hasAlternatives = !alternatives.isEmpty();
        conjugationFeedbackAlternativesLabel.setText(
                hasAlternatives
                        ? localizationManager.get("conjugation.feedback.alternatives", String.join(", ", alternatives))
                        : "");
        conjugationFeedbackAlternativesLabel.setVisible(hasAlternatives);
        conjugationFeedbackAlternativesLabel.setManaged(hasAlternatives);

        // Hiển thị giải thích quy tắc ngữ pháp bản địa hóa trực tiếp từ ConjugationRule.localizationKey()
        conjugationFeedbackRuleLabel.setText(localizationManager.get(canonical.rule().localizationKey()));

        boolean showSpeakButton = jaTtsAvailable && ttsManager != null;
        conjugationSpeakAnswerButton.setVisible(showSpeakButton);
        conjugationSpeakAnswerButton.setManaged(showSpeakButton);
        conjugationSpeakAnswerButton.setDisable(ttsPlaying);
        conjugationSpeakAnswerButton.setTooltip(new Tooltip(
                localizationManager.get("conjugation.question.speakTooltip")));
        if (showSpeakButton) {
            ttsManager.prefetchAsync(canonical.surface(), TargetLanguage.JA);
        }

        boolean showOverride = !attempt.effectiveCorrect();
        conjugationOverrideButton.setVisible(showOverride);
        conjugationOverrideButton.setManaged(showOverride);

        boolean isLast = currentQuestionIndex + 1 >= drillQueue.size();
        conjugationContinueButton.setText(localizationManager.get(
                isLast ? "conjugation.feedback.finishButton" : "conjugation.feedback.nextButton"));

        conjugationFeedbackBox.setVisible(true);
        conjugationFeedbackBox.setManaged(true);
    }

    private void updateActiveProgressBarAndCounters() {
        int total = drillQueue.size();
        int currentNumber = Math.min(currentQuestionIndex + 1, total);
        int answered = attemptHistory.size();
        int correct = countCorrectAttempts();

        conjugationProgressLabel.setText(
                localizationManager.get("conjugation.question.progress", currentNumber, total));
        conjugationLiveScoreLabel.setText(
                localizationManager.get("conjugation.question.liveScore", correct, answered));
        conjugationProgressBar.setProgress(total <= 0 ? 0.0 : (double) answered / total);
    }

    private void completeDrillAndShowSummary() {
        Instant started = sessionStartedAt == null ? clock.instant() : sessionStartedAt;
        Instant completed = clock.instant();
        if (completed.isBefore(started)) {
            completed = started;
        }
        lastDurationMs = Math.max(0L, Duration.between(started, completed).toMillis());

        int totalItems = attemptHistory.size();
        int correctItems = countCorrectAttempts();
        double scorePercent = totalItems == 0 ? 0.0 : (correctItems * 100.0) / totalItems;

        showPhase(Phase.SUMMARY);
        renderSummaryView();

        // Chỉ lưu phiên practice_sessions (CONJUGATION, DICTIONARY_TO_FORM) ngoài luồng FX; không ghi FSRS hay card_learn_progress
        if (currentDeck != null && currentDeck.id() != null && totalItems > 0) {
            PracticeSession sessionToSave = new PracticeSession(
                    null,
                    currentDeck.id(),
                    TargetLanguage.JA,
                    PracticeSession.MODE_CONJUGATION,
                    selectedScope.name(),
                    PracticeSession.DIRECTION_DICTIONARY_TO_FORM,
                    totalItems,
                    correctItems,
                    scorePercent,
                    lastDurationMs,
                    started,
                    completed
            );
            backgroundTaskExecutor.runAsync(
                    () -> practiceSessionService.savePracticeSession(sessionToSave),
                    saved -> this.lastSavedSession = saved,
                    this::showError
            );
        }
    }

    private void renderSummaryView() {
        if (currentDeck != null) {
            conjugationSummaryDeckTitleLabel.setText(currentDeck.title());
        }
        int total = attemptHistory.size();
        int correct = countCorrectAttempts();
        int percent = total == 0 ? 0 : (int) Math.round((correct * 100.0) / total);

        conjugationSummaryScoreLabel.setText(percent + "%");
        conjugationSummaryFractionLabel.setText(
                localizationManager.get("conjugation.summary.fraction", correct, total));
        conjugationSummaryDurationLabel.setText(
                localizationManager.get("conjugation.summary.duration", formatDuration(lastDurationMs)));

        boolean hasUnsupported = unsupportedVocabCount > 0;
        conjugationSummaryUnsupportedLabel.setText(
                hasUnsupported
                        ? localizationManager.get("conjugation.summary.unsupportedNote", unsupportedVocabCount)
                        : "");
        conjugationSummaryUnsupportedLabel.setVisible(hasUnsupported);
        conjugationSummaryUnsupportedLabel.setManaged(hasUnsupported);

        // Thống kê độ chính xác theo từng thể chia
        conjugationFormBreakdownBox.getChildren().clear();
        Map<ConjugationForm, int[]> statsByForm = new EnumMap<>(ConjugationForm.class);
        for (DrillAttempt attempt : attemptHistory) {
            int[] pair = statsByForm.computeIfAbsent(attempt.question().form(), key -> new int[2]);
            pair[1]++;
            if (attempt.effectiveCorrect()) {
                pair[0]++;
            }
        }
        for (Map.Entry<ConjugationForm, int[]> entry : statsByForm.entrySet()) {
            int formCorrect = entry.getValue()[0];
            int formTotal = entry.getValue()[1];
            int formPct = formTotal == 0 ? 0 : (int) Math.round((formCorrect * 100.0) / formTotal);
            Label pill = new Label(localizationManager.get(
                    "conjugation.summary.breakdownItem",
                    localizeForm(entry.getKey()),
                    formCorrect,
                    formTotal,
                    formPct
            ));
            pill.setId("formBreakdownPill_" + entry.getKey().name());
            pill.getStyleClass().add("conjugation-breakdown-pill");
            if (formPct >= 80) {
                pill.getStyleClass().add("conjugation-breakdown-pill-high");
            } else if (formPct < 60) {
                pill.getStyleClass().add("conjugation-breakdown-pill-low");
            }
            conjugationFormBreakdownBox.getChildren().add(pill);
        }

        // Danh sách các câu làm sai và nút Luyện lại các câu sai
        List<DrillAttempt> missed = collectMissedAttempts();
        conjugationMissedHeadingLabel.setText(
                localizationManager.get("conjugation.summary.missedHeading", missed.size()));
        conjugationMissedListBox.getChildren().clear();

        boolean perfect = missed.isEmpty();
        conjugationPerfectLabel.setVisible(perfect);
        conjugationPerfectLabel.setManaged(perfect);
        conjugationMissedListBox.setVisible(!perfect);
        conjugationMissedListBox.setManaged(!perfect);

        conjugationRetryMissedButton.setVisible(!perfect);
        conjugationRetryMissedButton.setManaged(!perfect);
        if (!perfect) {
            conjugationRetryMissedButton.setText(
                    localizationManager.get("conjugation.summary.retryMissed", missed.size()));
            for (DrillAttempt attempt : missed) {
                conjugationMissedListBox.getChildren().add(buildMissedItemRow(attempt));
            }
        }
    }

    private VBox buildMissedItemRow(DrillAttempt attempt) {
        DrillQuestion question = attempt.question();
        ConjugationResult canonical = attempt.checkResult().canonical();

        String dictDisplay = question.target().term().equals(question.target().reading())
                ? question.target().term()
                : question.target().term() + " (" + question.target().reading() + ")";
        Label termLabel = new Label(dictDisplay + " - " + question.card().meaning());
        termLabel.getStyleClass().add("conjugation-missed-term");
        termLabel.setWrapText(true);

        Label formBadge = new Label(localizeForm(question.form()));
        formBadge.getStyleClass().addAll("badge", "badge-accent");
        formBadge.setMinWidth(Region.USE_PREF_SIZE);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox headerRow = new HBox(8, termLabel, spacer, formBadge);
        headerRow.setAlignment(Pos.CENTER_LEFT);

        String expectedDisplay = canonical.surface().equals(canonical.reading())
                ? canonical.surface()
                : canonical.surface() + " (" + canonical.reading() + ")";
        Label expectedLabel = new Label(
                localizationManager.get("conjugation.summary.missedExpected", expectedDisplay));
        expectedLabel.getStyleClass().add("conjugation-missed-answer-expected");
        expectedLabel.setWrapText(true);

        VBox row = new VBox(4, headerRow, expectedLabel);
        if (!attempt.userInput().isBlank()) {
            Label wrongLabel = new Label(
                    localizationManager.get("conjugation.summary.missedYourAnswer", attempt.userInput()));
            wrongLabel.getStyleClass().add("conjugation-missed-answer-wrong");
            wrongLabel.setWrapText(true);
            row.getChildren().add(wrongLabel);
        }

        Label ruleLabel = new Label(localizationManager.get(canonical.rule().localizationKey()));
        ruleLabel.getStyleClass().add("muted-label");
        ruleLabel.setWrapText(true);
        row.getChildren().add(ruleLabel);

        row.getStyleClass().add("conjugation-missed-row");
        return row;
    }

    private void loadSetupPoolAsync(boolean initialLoad) {
        if (currentDeckId == null) {
            return;
        }
        long deckId = currentDeckId;
        CardScope scopeSnapshot = selectedScope;
        long generation = ++poolLoadGeneration;
        resolvingPool = true;
        updateSetupDynamicLabels();

        backgroundTaskExecutor.runAsync(
                () -> {
                    Deck deck = deckService.getDeck(deckId).orElse(null);
                    TypingPreferences typingPrefs = appSettingsService != null
                            ? appSettingsService.getTypingPreferences()
                            : null;
                    boolean hasJaVoice = false;
                    if (ttsManager != null) {
                        List<TtsVoice> voices = ttsManager.listActiveVoices(TargetLanguage.JA);
                        hasJaVoice = voices != null && !voices.isEmpty();
                    }
                    if (deck == null || deck.targetLanguage() != TargetLanguage.JA) {
                        return new PoolLoadResult(deck, List.of(), 0, typingPrefs, hasJaVoice);
                    }

                    List<PracticeCard> cards = practiceSessionService.loadPracticeCards(
                            deckId,
                            TargetLanguage.JA,
                            scopeSnapshot,
                            PracticeMode.CONJUGATION
                    );
                    List<EligibleCard> resolved = new ArrayList<>();
                    int unsupported = 0;

                    for (PracticeCard card : cards) {
                        if (card == null || card.cardType() != CardType.VOCABULARY) {
                            continue;
                        }
                        Optional<WordClass> wordClassOpt = wordClassSessionCache.computeIfAbsent(
                                card.cardId(),
                                id -> wordClassResolver.resolve(card.term(), card.reading())
                        );
                        if (wordClassOpt.isEmpty()) {
                            unsupported++;
                            continue;
                        }
                        Optional<ConjugationTarget> targetOpt = buildValidatedTarget(card, wordClassOpt.get());
                        if (targetOpt.isEmpty()) {
                            unsupported++;
                            continue;
                        }
                        resolved.add(new EligibleCard(card, targetOpt.get()));
                    }
                    return new PoolLoadResult(deck, List.copyOf(resolved), unsupported, typingPrefs, hasJaVoice);
                },
                result -> {
                    if (generation != poolLoadGeneration) {
                        return;
                    }
                    resolvingPool = false;
                    currentDeck = result.deck();
                    eligibleCards = result.eligibleCards();
                    unsupportedVocabCount = result.unsupportedVocabCount();
                    jaTtsAvailable = result.hasJaVoice();

                    if (initialLoad && !romajiUserModified && result.typingPreferences() != null) {
                        // Đọc cài đặt luyện gõ hiện có: khi không bật khớp ký tự nghiêm ngặt thì bật dung sai Romaji
                        romajiTolerance = !result.typingPreferences().strictCharacterMatching();
                        romajiToleranceCheckBox.setSelected(romajiTolerance);
                    }

                    renderSetupHeader();
                    updateSetupDynamicLabels();
                },
                error -> {
                    if (generation != poolLoadGeneration) {
                        return;
                    }
                    resolvingPool = false;
                    updateSetupDynamicLabels();
                    showError(error);
                }
        );
    }

    private Optional<ConjugationTarget> buildValidatedTarget(PracticeCard card, WordClass wordClass) {
        String term = card.term() == null ? "" : card.term().trim();
        if (term.isEmpty()) {
            return Optional.empty();
        }
        String reading = card.reading() == null ? "" : card.reading().trim();
        if (reading.isEmpty()) {
            // Không phỏng đoán cách đọc cho từ chứa Kanji nếu thẻ thiếu cách đọc Kana
            if (KanaConverter.containsKanji(term)) {
                return Optional.empty();
            }
            reading = term;
        }
        try {
            ConjugationTarget target = new ConjugationTarget(term, reading, wordClass);
            // Xác thực bộ chia thể xử lý được ít nhất một thể cơ bản để tránh lỗi giữa chừng
            conjugator.conjugate(target, ConjugationForm.POLITE_PRESENT);
            return Optional.of(target);
        } catch (IllegalArgumentException invalidTarget) {
            return Optional.empty();
        }
    }

    private List<DrillQuestion> buildDrillQueue(
            List<EligibleCard> pool,
            Set<ConjugationForm> selectedForms,
            int maxQuestions
    ) {
        if (pool.isEmpty() || selectedForms.isEmpty()) {
            return List.of();
        }
        Random rng = randomSupplier.get();
        List<EligibleCard> shuffledCards = new ArrayList<>(pool);
        Collections.shuffle(shuffledCards, rng);

        List<ConjugationForm> shuffledForms = new ArrayList<>(selectedForms);
        Collections.shuffle(shuffledForms, rng);

        // Phân bổ đều theo vòng qua các thẻ để tránh lặp liên tiếp cùng một từ vựng
        List<List<DrillQuestion>> bucketsPerCard = new ArrayList<>(shuffledCards.size());
        for (EligibleCard eligible : shuffledCards) {
            List<DrillQuestion> cardQuestions = new ArrayList<>();
            List<ConjugationForm> localForms = new ArrayList<>(shuffledForms);
            Collections.shuffle(localForms, rng);
            for (ConjugationForm form : localForms) {
                if (!form.isSupportedFor(eligible.target().wordClass())) {
                    continue;
                }
                try {
                    ConjugationResult canonical = conjugator.conjugate(eligible.target(), form);
                    cardQuestions.add(new DrillQuestion(eligible.card(), eligible.target(), form, canonical));
                } catch (IllegalArgumentException ignored) {
                    // Bỏ qua cặp từ-thể không hợp lệ thay vì phỏng đoán
                }
            }
            if (!cardQuestions.isEmpty()) {
                bucketsPerCard.add(cardQuestions);
            }
        }

        List<DrillQuestion> interleaved = new ArrayList<>();
        int depth = 0;
        boolean addedAny = true;
        while (addedAny) {
            addedAny = false;
            for (List<DrillQuestion> bucket : bucketsPerCard) {
                if (depth < bucket.size()) {
                    interleaved.add(bucket.get(depth));
                    addedAny = true;
                }
            }
            depth++;
        }

        if (maxQuestions == COUNT_ALL || maxQuestions >= interleaved.size()) {
            return List.copyOf(interleaved);
        }
        return List.copyOf(interleaved.subList(0, maxQuestions));
    }

    private int countCompatiblePairs(List<EligibleCard> pool, Set<ConjugationForm> selectedForms) {
        int count = 0;
        for (EligibleCard eligible : pool) {
            for (ConjugationForm form : selectedForms) {
                if (form.isSupportedFor(eligible.target().wordClass())) {
                    count++;
                }
            }
        }
        return count;
    }

    private Set<ConjugationForm> collectSelectedForms() {
        Set<ConjugationForm> selected = EnumSet.noneOf(ConjugationForm.class);
        for (Map.Entry<ConjugationForm, CheckBox> entry : formCheckBoxes.entrySet()) {
            if (entry.getValue().isSelected()) {
                selected.add(entry.getKey());
            }
        }
        return selected;
    }

    private int countCorrectAttempts() {
        int count = 0;
        for (DrillAttempt attempt : attemptHistory) {
            if (attempt.effectiveCorrect()) {
                count++;
            }
        }
        return count;
    }

    private List<DrillAttempt> collectMissedAttempts() {
        List<DrillAttempt> missed = new ArrayList<>();
        for (DrillAttempt attempt : attemptHistory) {
            if (!attempt.effectiveCorrect()) {
                missed.add(attempt);
            }
        }
        return missed;
    }

    private void renderSetupHeader() {
        if (currentDeck == null) {
            conjugationSetupDeckTitleLabel.setText("");
            conjugationSetupLangBadge.setVisible(false);
            conjugationSetupLangBadge.setManaged(false);
            conjugationSetupLevelBadge.setVisible(false);
            conjugationSetupLevelBadge.setManaged(false);
            return;
        }
        conjugationSetupDeckTitleLabel.setText(currentDeck.title());
        conjugationSetupLangBadge.setText(currentDeck.targetLanguage().name());
        conjugationSetupLangBadge.setVisible(true);
        conjugationSetupLangBadge.setManaged(true);

        String levelCode = currentDeck.level() != null ? currentDeck.level().code() : "";
        boolean hasLevel = !levelCode.isBlank();
        conjugationSetupLevelBadge.setText(
                currentDeck.level() != null && currentDeck.level().isJlpt() ? "JLPT " + levelCode : levelCode);
        conjugationSetupLevelBadge.setVisible(hasLevel);
        conjugationSetupLevelBadge.setManaged(hasLevel);
    }

    private void updateSetupDynamicLabels() {
        conjugationEligibilityLabel.getStyleClass().remove("conjugation-eligibility-empty");
        if (resolvingPool) {
            conjugationEligibilityLabel.setText(localizationManager.get("conjugation.setup.resolving"));
            countAllButton.setText(localizationManager.get("conjugation.setup.countAllPlain"));
            conjugationStartButton.setText(localizationManager.get("conjugation.setup.startButtonDisabled"));
            conjugationStartButton.setDisable(true);
            hideSetupValidation();
            return;
        }

        if (currentDeck != null && currentDeck.targetLanguage() != TargetLanguage.JA) {
            conjugationEligibilityLabel.setText(localizationManager.get("conjugation.setup.eligibility", 0, 0));
            conjugationEligibilityLabel.getStyleClass().add("conjugation-eligibility-empty");
            showSetupValidation(localizationManager.get("conjugation.setup.error.japaneseOnly"));
            conjugationStartButton.setText(localizationManager.get("conjugation.setup.startButtonDisabled"));
            conjugationStartButton.setDisable(true);
            return;
        }

        int eligible = eligibleCards.size();
        conjugationEligibilityLabel.setText(
                localizationManager.get("conjugation.setup.eligibility", eligible, unsupportedVocabCount));
        if (eligible == 0) {
            conjugationEligibilityLabel.getStyleClass().add("conjugation-eligibility-empty");
        }

        Set<ConjugationForm> selectedForms = collectSelectedForms();
        int compatiblePairs = countCompatiblePairs(eligibleCards, selectedForms);
        countAllButton.setText(compatiblePairs > 0
                ? localizationManager.get("conjugation.setup.countAll", compatiblePairs)
                : localizationManager.get("conjugation.setup.countAllPlain"));

        if (eligible == 0) {
            showSetupValidation(localizationManager.get("conjugation.setup.error.noEligible"));
            conjugationStartButton.setText(localizationManager.get("conjugation.setup.startButtonDisabled"));
            conjugationStartButton.setDisable(true);
            return;
        }
        if (selectedForms.isEmpty()) {
            showSetupValidation(localizationManager.get("conjugation.setup.error.noForms"));
            conjugationStartButton.setText(localizationManager.get("conjugation.setup.startButtonDisabled"));
            conjugationStartButton.setDisable(true);
            return;
        }
        if (compatiblePairs == 0) {
            showSetupValidation(localizationManager.get("conjugation.setup.error.noCompatiblePairs"));
            conjugationStartButton.setText(localizationManager.get("conjugation.setup.startButtonDisabled"));
            conjugationStartButton.setDisable(true);
            return;
        }

        hideSetupValidation();
        int plannedCount = selectedQuestionCount == COUNT_ALL
                ? compatiblePairs
                : Math.min(selectedQuestionCount, compatiblePairs);
        conjugationStartButton.setText(localizationManager.get("conjugation.setup.startButton", plannedCount));
        conjugationStartButton.setDisable(false);
    }

    private void showSetupValidation(String message) {
        conjugationSetupValidationLabel.setText(message);
        conjugationSetupValidationLabel.setVisible(true);
        conjugationSetupValidationLabel.setManaged(true);
    }

    private void hideSetupValidation() {
        conjugationSetupValidationLabel.setText("");
        conjugationSetupValidationLabel.setVisible(false);
        conjugationSetupValidationLabel.setManaged(false);
    }

    private void configureIconsAndMotion() {
        conjugationBackFromSetupButton.setGraphic(VectorIconHelper.createIcon(Icon.CHEVRON_LEFT, 14.0));
        conjugationStartButton.setGraphic(VectorIconHelper.createIcon(Icon.PLAY_SOLID, 13.0, "vector-icon-solid-white"));
        conjugationExitButton.setGraphic(VectorIconHelper.createIcon(Icon.EXIT, 14.0));
        conjugationSpeakAnswerButton.setGraphic(VectorIconHelper.createIcon(Icon.SPEAKER, 14.0));
        conjugationRetryMissedButton.setGraphic(
                VectorIconHelper.createIcon(Icon.REFRESH, 14.0, "vector-icon-white"));

        MotionHelper.installTactileFeedback(conjugationBackFromSetupButton);
        MotionHelper.installTactileFeedback(conjugationStartButton);
        MotionHelper.installTactileFeedback(conjugationExitButton);
        MotionHelper.installTactileFeedback(conjugationHintButton);
        MotionHelper.installTactileFeedback(conjugationCheckButton);
        MotionHelper.installTactileFeedback(conjugationSpeakAnswerButton);
        MotionHelper.installTactileFeedback(conjugationOverrideButton);
        MotionHelper.installTactileFeedback(conjugationContinueButton);
        MotionHelper.installTactileFeedback(conjugationRetryMissedButton);
        MotionHelper.installTactileFeedback(conjugationNewDrillButton);
        MotionHelper.installTactileFeedback(conjugationSummaryBackButton);
    }

    private void configureFormChecklistGrid() {
        conjugationFormGroupsGrid.getChildren().clear();
        conjugationFormGroupsGrid.getColumnConstraints().clear();
        formCheckBoxes.clear();
        formGroupTitleLabels.clear();

        // Chia 2 cột đều nhau để 5 nhóm thể hiển thị gọn gàng trên màn hình 1280x720
        for (int col = 0; col < 2; col++) {
            ColumnConstraints cc = new ColumnConstraints();
            cc.setPercentWidth(50.0);
            cc.setHgrow(Priority.ALWAYS);
            cc.setFillWidth(true);
            conjugationFormGroupsGrid.getColumnConstraints().add(cc);
        }

        for (int i = 0; i < FORM_GROUPS.size(); i++) {
            FormGroupSpec group = FORM_GROUPS.get(i);
            Label titleLabel = new Label();
            titleLabel.getStyleClass().add("conjugation-form-group-title");
            formGroupTitleLabels.put(group.titleKey(), titleLabel);

            VBox card = new VBox(5, titleLabel);
            card.getStyleClass().add("conjugation-form-group-card");
            card.setMaxWidth(Double.MAX_VALUE);

            for (ConjugationForm form : group.forms()) {
                CheckBox checkBox = new CheckBox();
                checkBox.setId("formCheckBox_" + form.name());
                checkBox.getStyleClass().add("conjugation-form-checkbox");
                checkBox.setSelected(DEFAULT_SELECTED_FORMS.contains(form));
                checkBox.setFocusTraversable(false);
                checkBox.selectedProperty().addListener((obs, oldVal, newVal) -> updateSetupDynamicLabels());
                formCheckBoxes.put(form, checkBox);
                card.getChildren().add(checkBox);
            }

            int col = i % 2;
            int row = i / 2;
            // Nhóm cuối cùng (Other) trải ngang 2 cột với FlowPane gọn gàng để bố cục cân đối
            if (i == FORM_GROUPS.size() - 1 && col == 0) {
                FlowPane horizontalChecks = new FlowPane(16, 6);
                card.getChildren().removeIf(node -> node instanceof CheckBox);
                for (ConjugationForm form : group.forms()) {
                    horizontalChecks.getChildren().add(formCheckBoxes.get(form));
                }
                card.getChildren().add(horizontalChecks);
                GridPane.setColumnSpan(card, 2);
            }
            GridPane.setHgrow(card, Priority.ALWAYS);
            GridPane.setFillWidth(card, true);
            conjugationFormGroupsGrid.add(card, col, row);
        }
        updateLocalizedFormLabels();
    }

    private void updateLocalizedFormLabels() {
        for (Map.Entry<String, Label> entry : formGroupTitleLabels.entrySet()) {
            entry.getValue().setText(localizationManager.get(entry.getKey()));
        }
        for (Map.Entry<ConjugationForm, CheckBox> entry : formCheckBoxes.entrySet()) {
            entry.getValue().setText(localizeForm(entry.getKey()));
        }
    }

    private void configureSetupControls() {
        count10Button.setToggleGroup(questionCountGroup);
        count20Button.setToggleGroup(questionCountGroup);
        countAllButton.setToggleGroup(questionCountGroup);
        count10Button.setUserData(10);
        count20Button.setUserData(20);
        countAllButton.setUserData(COUNT_ALL);
        count10Button.setSelected(true);
        questionCountGroup.selectedToggleProperty().addListener((obs, oldToggle, newToggle) -> {
            if (newToggle == null) {
                if (oldToggle != null) {
                    oldToggle.setSelected(true);
                }
                return;
            }
            selectedQuestionCount = (Integer) newToggle.getUserData();
            updateSetupDynamicLabels();
        });

        scopeAllActiveButton.setToggleGroup(scopeGroup);
        scopeFsrsDueButton.setToggleGroup(scopeGroup);
        scopeStarredOnlyButton.setToggleGroup(scopeGroup);
        scopeUnmasteredOnlyButton.setToggleGroup(scopeGroup);
        scopeAllActiveButton.setUserData(CardScope.ALL_ACTIVE);
        scopeFsrsDueButton.setUserData(CardScope.FSRS_DUE);
        scopeStarredOnlyButton.setUserData(CardScope.STARRED_ONLY);
        scopeUnmasteredOnlyButton.setUserData(CardScope.UNMASTERED_ONLY);
        scopeAllActiveButton.setSelected(true);
        scopeGroup.selectedToggleProperty().addListener((obs, oldToggle, newToggle) -> {
            if (newToggle == null) {
                if (oldToggle != null) {
                    oldToggle.setSelected(true);
                }
                return;
            }
            CardScope nextScope = (CardScope) newToggle.getUserData();
            if (nextScope != selectedScope) {
                selectedScope = nextScope;
                loadSetupPoolAsync(false);
            }
        });

        scriptKanjiOrKanaButton.setToggleGroup(scriptGroup);
        scriptKanaOnlyButton.setToggleGroup(scriptGroup);
        scriptKanjiOrKanaButton.setUserData(Boolean.FALSE);
        scriptKanaOnlyButton.setUserData(Boolean.TRUE);
        scriptKanjiOrKanaButton.setSelected(true);
        scriptGroup.selectedToggleProperty().addListener((obs, oldToggle, newToggle) -> {
            if (newToggle == null) {
                if (oldToggle != null) {
                    oldToggle.setSelected(true);
                }
                return;
            }
            kanaOnly = Boolean.TRUE.equals(newToggle.getUserData());
        });

        romajiToleranceCheckBox.selectedProperty().addListener((obs, oldVal, newVal) -> {
            romajiTolerance = Boolean.TRUE.equals(newVal);
            romajiUserModified = true;
        });
    }

    private void selectScopeToggle(CardScope scope) {
        selectedScope = scope == null ? CardScope.ALL_ACTIVE : scope;
        Toggle target = switch (selectedScope) {
            case ALL_ACTIVE -> scopeAllActiveButton;
            case FSRS_DUE -> scopeFsrsDueButton;
            case STARRED_ONLY -> scopeStarredOnlyButton;
            case UNMASTERED_ONLY -> scopeUnmasteredOnlyButton;
        };
        if (target != null) {
            target.setSelected(true);
        }
    }

    private void configureQuestionStage() {
        dictionaryFuriganaView = new FuriganaView();
        dictionaryFuriganaView.setId("conjugationDictionaryFuriganaView");
        dictionaryFuriganaView.setShowFurigana(true);
        dictionaryFuriganaView.setMaxWidth(Region.USE_PREF_SIZE);
        conjugationFuriganaHost.getChildren().setAll(dictionaryFuriganaView);

        // Chặn phím Tab ngay trên ô nhập để mở gợi ý thêm 1 chữ Kana mà không làm mất tiêu điểm gõ
        conjugationAnswerField.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.TAB
                    && !event.isShiftDown()
                    && !event.isControlDown()
                    && !event.isAltDown()
                    && !event.isMetaDown()
                    && currentPhase == Phase.ACTIVE_DRILL
                    && !awaitingContinue) {
                event.consume();
                handleRevealHint();
            }
        });
    }

    private void bindStaticLabels() {
        localizationManager.bind(conjugationSetupModeBadge, "conjugation.badge.mode");
        localizationManager.bind(conjugationActiveModeBadge, "conjugation.badge.mode");
        localizationManager.bind(conjugationSummaryModeBadge, "conjugation.badge.mode");
        localizationManager.bind(conjugationBackFromSetupButton, "conjugation.action.backToHub");
        localizationManager.bind(conjugationSetupTitleLabel, "conjugation.setup.title");
        localizationManager.bind(conjugationSetupSubtitleLabel, "conjugation.setup.subtitle");
        localizationManager.bind(conjugationFormsHeadingLabel, "conjugation.setup.section.forms");
        localizationManager.bind(conjugationSelectAllFormsButton, "conjugation.setup.action.selectAll");
        localizationManager.bind(conjugationResetFormsButton, "conjugation.setup.action.resetDefaults");
        localizationManager.bind(conjugationQuestionCountLabel, "conjugation.setup.section.questionCount");
        localizationManager.bind(conjugationScopeLabel, "conjugation.setup.section.scope");
        localizationManager.bind(scopeAllActiveButton, "study.scope.allActive");
        localizationManager.bind(scopeFsrsDueButton, "study.scope.fsrsDue");
        localizationManager.bind(scopeStarredOnlyButton, "study.scope.starredOnly");
        localizationManager.bind(scopeUnmasteredOnlyButton, "study.scope.unmasteredOnly");
        localizationManager.bind(conjugationScriptLabel, "conjugation.setup.section.script");
        localizationManager.bind(scriptKanjiOrKanaButton, "conjugation.setup.script.kanjiOrKana");
        localizationManager.bind(scriptKanaOnlyButton, "conjugation.setup.script.kanaOnly");
        localizationManager.bind(conjugationTypingLabel, "conjugation.setup.section.typing");
        localizationManager.bind(romajiToleranceCheckBox, "conjugation.setup.romajiTolerance");

        localizationManager.bind(conjugationExitButton, "conjugation.question.exitButton");
        localizationManager.bind(conjugationPromptCueLabel, "conjugation.question.promptCue");
        localizationManager.bind(conjugationHintButton, "conjugation.question.hintButton");
        localizationManager.bind(conjugationCheckButton, "conjugation.question.checkButton");
        localizationManager.bind(conjugationSpeakAnswerButton, "conjugation.question.speakAnswer");
        localizationManager.bind(conjugationOverrideButton, "conjugation.feedback.overrideButton");
        localizationManager.bind(conjugationShortcutFooterLabel, "conjugation.question.shortcutFooter");

        localizationManager.bind(conjugationSummaryTitleLabel, "conjugation.summary.title");
        localizationManager.bind(conjugationSummarySubtitleLabel, "conjugation.summary.subtitle");
        localizationManager.bind(conjugationBreakdownHeadingLabel, "conjugation.summary.breakdownHeading");
        localizationManager.bind(conjugationPerfectLabel, "conjugation.summary.perfect");
        localizationManager.bind(conjugationNewDrillButton, "conjugation.summary.newDrill");
        localizationManager.bind(conjugationSummaryBackButton, "conjugation.summary.backToHub");
    }

    private void showPhase(Phase phase) {
        this.currentPhase = phase;
        boolean setup = phase == Phase.SETUP;
        boolean active = phase == Phase.ACTIVE_DRILL;
        boolean summary = phase == Phase.SUMMARY;

        conjugationSetupPane.setVisible(setup);
        conjugationSetupPane.setManaged(setup);
        conjugationActivePane.setVisible(active);
        conjugationActivePane.setManaged(active);
        conjugationSummaryPane.setVisible(summary);
        conjugationSummaryPane.setManaged(summary);
    }

    private void stopTtsPlayback() {
        ttsPlaybackGeneration++;
        ttsPlaying = false;
        if (ttsManager != null) {
            backgroundTaskExecutor.submitFireAndForget(ttsManager::stop);
        }
    }

    private void showTtsStatus(String message) {
        if (conjugationTtsStatusLabel == null) {
            return;
        }
        conjugationTtsStatusLabel.setText(message);
        conjugationTtsStatusLabel.setVisible(true);
        conjugationTtsStatusLabel.setManaged(true);
    }

    private void hideTtsStatus() {
        if (conjugationTtsStatusLabel == null) {
            return;
        }
        conjugationTtsStatusLabel.setText("");
        conjugationTtsStatusLabel.setVisible(false);
        conjugationTtsStatusLabel.setManaged(false);
    }

    private String localizeForm(ConjugationForm form) {
        return localizationManager.get("conjugation.form." + form.name().toLowerCase(Locale.ROOT));
    }

    private String localizeWordClass(WordClass wordClass) {
        return localizationManager.get("conjugation.wordClass." + wordClass.name().toLowerCase(Locale.ROOT));
    }

    private static String formatDuration(long durationMs) {
        long totalSeconds = Math.max(0L, durationMs / 1000L);
        long minutes = totalSeconds / 60L;
        long seconds = totalSeconds % 60L;
        if (minutes > 0) {
            return minutes + "m " + seconds + "s";
        }
        return seconds + "s";
    }

    private Window getWindow() {
        return conjugationRootPane != null && conjugationRootPane.getScene() != null
                ? conjugationRootPane.getScene().getWindow()
                : null;
    }

    private void showError(Throwable error) {
        String message = error == null || error.getMessage() == null
                ? localizationManager.get("common.error")
                : error.getMessage();
        DialogHelper.showError(getWindow(), message, localizationManager, themeManager);
    }

    private record FormGroupSpec(String titleKey, List<ConjugationForm> forms) {
    }

    private record EligibleCard(PracticeCard card, ConjugationTarget target) {
    }

    private record PoolLoadResult(
            Deck deck,
            List<EligibleCard> eligibleCards,
            int unsupportedVocabCount,
            TypingPreferences typingPreferences,
            boolean hasJaVoice
    ) {
    }

    /**
     * Bản ghi bất biến biểu diễn một câu hỏi luyện chia thể trong hàng đợi phiên học.
     *
     * @param card thẻ từ vựng gốc của bộ thẻ
     * @param target từ mục tiêu thể từ điển đã phân loại chắc chắn
     * @param form thể ngữ pháp mục tiêu cần chia
     * @param canonical đáp án chia thể chuẩn kèm quy tắc ngữ pháp áp dụng
     */
    public record DrillQuestion(
            PracticeCard card,
            ConjugationTarget target,
            ConjugationForm form,
            ConjugationResult canonical
    ) {
    }

    /**
     * Bản ghi bất biến biểu diễn kết quả trả lời của người học cho một câu chia thể.
     *
     * @param question câu hỏi chia thể
     * @param userInput chuỗi đáp án người học đã nhập
     * @param checkResult kết quả chấm tự động từ {@link ConjugationAnswerChecker}
     * @param overridden true nếu người học đã bấm Ghi đè "Tôi đã đúng"
     */
    public record DrillAttempt(
            DrillQuestion question,
            String userInput,
            ConjugationAnswerChecker.CheckResult checkResult,
            boolean overridden
    ) {
        /**
         * Trả về trạng thái đúng cuối cùng sau khi xét cả ghi đè thủ công.
         *
         * @return true nếu câu này được tính là đúng
         */
        public boolean effectiveCorrect() {
            return overridden || checkResult.correct();
        }

        /**
         * Tạo bản sao đánh dấu câu trả lời đã được người học ghi đè là đúng.
         *
         * @return bản ghi mới với {@code overridden = true}
         */
        public DrillAttempt withOverridden() {
            return new DrillAttempt(question, userInput, checkResult, true);
        }
    }
}
