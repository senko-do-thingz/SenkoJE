package com.senkoje.presentation.controller.study;

import com.senkoje.application.dto.FsrsHandoffResult;
import com.senkoje.application.service.AppSettingsService;
import com.senkoje.application.service.CardService;
import com.senkoje.application.service.DeckService;
import com.senkoje.application.service.DictionaryLookupService;
import com.senkoje.application.service.KanjiLookupService;
import com.senkoje.application.service.PracticeSessionService;
import com.senkoje.application.service.RadicalService;
import com.senkoje.domain.model.CardLearnProgress;
import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.PracticeSession;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.practice.AnswerMatchOptions;
import com.senkoje.domain.practice.AnswerMatchResult;
import com.senkoje.domain.practice.AnswerMatcher;
import com.senkoje.domain.practice.CardScope;
import com.senkoje.domain.practice.ClozePromptBuilder;
import com.senkoje.domain.practice.DistractorSelector;
import com.senkoje.domain.practice.LearnAnswerFeedback;
import com.senkoje.domain.practice.LearnCardOutcome;
import com.senkoje.domain.practice.LearnPrompt;
import com.senkoje.domain.practice.LearnRoundConfig;
import com.senkoje.domain.practice.LearnRoundEngine;
import com.senkoje.domain.practice.LearnRoundSummary;
import com.senkoje.domain.practice.LearnStepType;
import com.senkoje.domain.practice.PracticeCard;
import com.senkoje.domain.practice.PracticeExample;
import com.senkoje.domain.practice.PracticeMode;
import com.senkoje.domain.practice.PromptDirection;
import com.senkoje.infrastructure.tts.TtsManager;
import com.senkoje.infrastructure.tts.TtsPlaybackResult;
import com.senkoje.infrastructure.tts.TtsVoice;
import com.senkoje.presentation.component.TtsSpeedSelector;
import com.senkoje.presentation.i18n.LocalizationManager;
import com.senkoje.presentation.theme.MotionHelper;
import com.senkoje.presentation.theme.SelectableTextHelper;
import com.senkoje.presentation.theme.ThemeManager;
import com.senkoje.presentation.theme.VectorIconHelper;
import com.senkoje.presentation.theme.VectorIconHelper.Icon;
import com.senkoje.presentation.util.BackgroundTaskExecutor;
import com.senkoje.presentation.util.DialogHelper;
import com.senkoje.presentation.view.KanjiDetailDialog;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import javafx.beans.value.ChangeListener;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.Toggle;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.SVGPath;
import javafx.stage.Window;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Bộ điều khiển chế độ Học thích ứng (Adaptive Learn Mode) triển khai hợp đồng {@link StudyModePane}:
 * điều phối từng vòng 7 thẻ bằng {@link LearnRoundEngine}, lưu ngay tiến độ thẻ vào SQLite trên luồng nền,
 * hỗ trợ Giai đoạn 1 trắc nghiệm 2x2 kèm đáp án nhiễu thông minh, Giai đoạn 2 hồi tưởng chủ động
 * (tự luận, gõ cách đọc tiếng Nhật TERM_TO_READING, nghe trước AUDIO_TO_TERM, điền khuyết ngữ cảnh Cloze
 * và tự kiểm tra ngữ pháp SELF_CHECK) cùng bước bàn giao an toàn thẻ NEW/DUE sang FSRS-6 sau mỗi vòng.
 */
public class LearnModeController implements StudyModePane {

    private static final Logger LOGGER = LoggerFactory.getLogger(LearnModeController.class);
    private static final String STAR_SVG_PATH =
            "M12 2l3.09 6.26L22 9.27l-5 4.87 1.18 6.88L12 17.77l-6.18 3.25L7 14.14 2 9.27l6.91-1.01L12 2z";
    private static final int PREFETCH_DICTIONARY_DISTRACTOR_LIMIT = 24;
    private static final long REPLAY_DEBOUNCE_NANOS = 350_000_000L;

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

    private final ToggleGroup directionToggleGroup = new ToggleGroup();
    private final Map<TargetLanguage, Boolean> voiceAvailabilityByLanguage = new EnumMap<>(TargetLanguage.class);
    private final Map<Long, Boolean> cardStarOverrides = new HashMap<>();
    private final Map<Long, Integer> currentStagesByCardId = new LinkedHashMap<>();
    private final Object dbWriteLock = new Object();
    private final ArrayDeque<Runnable> dbWriteQueue = new ArrayDeque<>();
    private boolean dbWriteDraining = false;

    private Random random = new Random();
    private int configuredRoundSize = LearnRoundConfig.DEFAULT_ROUND_SIZE;
    private BooleanSupplier resetConfirmationSupplier;

    private PracticeLaunchRequest launchRequest;
    private Deck activeDeck;
    private CardScope activeScope = CardScope.ALL_ACTIVE;
    private PromptDirection activeDirection = PromptDirection.TERM_TO_MEANING;
    private boolean showReadingEnabled = false;
    private boolean allowKanaRomaji = true;
    private boolean ignoreViDiacritics = true;
    private boolean enableCloze = false;

    private List<PracticeCard> loadedSessionCards = List.of();
    private List<PracticeCard> loadedDistractorPool = List.of();
    private List<String> prefetchedDictionaryDistractors = List.of();

    private AnswerMatcher answerMatcher;
    private LearnRoundConfig activeConfig;
    private LearnRoundEngine engine;
    private LearnPrompt activePrompt;
    private LearnPrompt displayedPrompt;
    private LearnAnswerFeedback lastFeedback;
    private String lastUserSubmittedInput = "";
    private boolean lastSubmissionWasSkip = false;
    private boolean lastSubmissionWasOverridden = false;

    private boolean sessionActive = false;
    private boolean awaitingContinue = false;
    private boolean awaitingTypoRetry = false;
    private boolean selfCheckRevealed = false;
    private boolean mcqHintRevealed = false;
    private int writtenHintStep = 0;
    private boolean currentCardStarred = false;
    private boolean togglingStar = false;

    private long sessionLoadGeneration = 0L;
    private long summaryCheckGeneration = 0L;
    private long ttsPlaybackGeneration = 0L;
    private boolean ttsPlaying = false;
    private long lastPlaybackRequestNanos = 0L;
    private String lastAutoPlayedPromptToken = "";

    private Instant roundStartedAt;
    private int unsavedRoundAttempts = 0;
    private int unsavedRoundCorrect = 0;
    private boolean roundSessionSaved = false;

    private LearnRoundSummary activeRoundSummary;
    private boolean summaryAllAlreadyMastered = false;
    private int eligibleFsrsCount = 0;
    private boolean handoffInProgress = false;
    private boolean roundFsrsHandedOff = false;
    private FsrsHandoffResult lastHandoffResult;

    private final List<Button> mcqOptionButtons = new ArrayList<>(4);
    private TtsSpeedSelector ttsSpeedSelector;
    private Tooltip showReadingTooltip;
    private Tooltip starButtonTooltip;
    private Tooltip audioDirectionTooltip;
    private ChangeListener<Locale> localeListener;

    @FXML
    private StackPane learnRootPane;
    @FXML
    private VBox learnLoadingBox;
    @FXML
    private Label learnLoadingLabel;
    @FXML
    private VBox learnEmptyBox;
    @FXML
    private Label learnEmptyTitleLabel;
    @FXML
    private Label learnEmptyDescriptionLabel;
    @FXML
    private Button learnEmptyResetButton;
    @FXML
    private Button learnEmptyBackButton;

    @FXML
    private VBox learnActivePane;
    @FXML
    private Label learnDeckTitleLabel;
    @FXML
    private Label learnModeBadgeLabel;
    @FXML
    private Label learnCardTypeBadgeLabel;
    @FXML
    private Label learnCardLevelBadgeLabel;
    @FXML
    private Label learnRoundProgressLabel;
    @FXML
    private Button learnCloseButton;
    @FXML
    private GridPane learnSegmentedProgressBar;
    @FXML
    private ColumnConstraints learnMasteredCol;
    @FXML
    private ColumnConstraints learnFamiliarCol;
    @FXML
    private ColumnConstraints learnUnseenCol;
    @FXML
    private Region learnProgressMasteredSegment;
    @FXML
    private Region learnProgressFamiliarSegment;
    @FXML
    private Region learnProgressUnseenSegment;
    @FXML
    private Label learnProgressLegendLabel;

    @FXML
    private ToggleButton learnShowReadingButton;
    @FXML
    private Button learnStarButton;
    @FXML
    private Button learnReplayAudioButton;
    @FXML
    private HBox learnTtsSpeedHost;
    @FXML
    private ToggleButton learnOptionsButton;

    @FXML
    private VBox learnOptionsBar;
    @FXML
    private Label learnOptionsDirectionLabel;
    @FXML
    private ToggleButton learnDirTermToMeaningButton;
    @FXML
    private ToggleButton learnDirMeaningToTermButton;
    @FXML
    private ToggleButton learnDirTermToReadingButton;
    @FXML
    private ToggleButton learnDirAudioToTermButton;
    @FXML
    private Label learnOptionsMatchingLabel;
    @FXML
    private CheckBox learnAllowKanaRomajiCheckBox;
    @FXML
    private CheckBox learnIgnoreViDiacriticsCheckBox;
    @FXML
    private CheckBox learnEnableClozeCheckBox;

    @FXML
    private Label learnAudioFallbackBanner;
    @FXML
    private Label learnStatusBannerLabel;

    @FXML
    private VBox learnStageCard;
    @FXML
    private Label learnStepBadgeLabel;
    @FXML
    private Label learnPromptCueLabel;
    @FXML
    private Label learnPromptMainLabel;
    @FXML
    private Label learnPromptReadingLabel;
    @FXML
    private Label learnPromptSecondaryLabel;

    @FXML
    private HBox learnAudioHeroBox;
    @FXML
    private Button learnAudioHeroButton;
    @FXML
    private Label learnAudioSpeakingLabel;
    @FXML
    private Label learnAudioReadyHintLabel;

    @FXML
    private VBox learnMcqSectionBox;
    @FXML
    private GridPane learnMcqGrid;
    @FXML
    private Button learnMcqOption0;
    @FXML
    private Button learnMcqOption1;
    @FXML
    private Button learnMcqOption2;
    @FXML
    private Button learnMcqOption3;
    @FXML
    private HBox learnMcqActionRow;
    @FXML
    private Button learnMcqHintButton;
    @FXML
    private Button learnSkipButton;

    @FXML
    private VBox learnWrittenSectionBox;
    @FXML
    private TextField learnWrittenInputField;
    @FXML
    private Button learnWrittenHintButton;
    @FXML
    private Button learnSubmitWrittenButton;
    @FXML
    private Label learnWrittenHintLabel;
    @FXML
    private Button learnWrittenSkipButton;

    @FXML
    private VBox learnSelfCheckSectionBox;
    @FXML
    private Button learnSelfCheckRevealButton;
    @FXML
    private VBox learnSelfCheckAnswerBox;
    @FXML
    private Label learnSelfCheckReadingLabel;
    @FXML
    private Label learnSelfCheckMeaningLabel;
    @FXML
    private VBox learnSelfCheckExamplesBox;
    @FXML
    private VBox learnSelfCheckKanjiHost;
    @FXML
    private Label learnSelfCheckHardCapLabel;
    @FXML
    private Button learnSelfCheckStillLearningButton;
    @FXML
    private Button learnSelfCheckKnewItButton;

    @FXML
    private VBox learnFeedbackBox;
    @FXML
    private Label learnFeedbackTitleLabel;
    @FXML
    private Label learnFeedbackDetailLabel;
    @FXML
    private Label learnFeedbackDiffLabel;
    @FXML
    private VBox learnFeedbackKanjiHost;
    @FXML
    private VBox learnRetryBox;
    @FXML
    private Label learnRetryPromptLabel;
    @FXML
    private TextField learnRetryInputField;
    @FXML
    private Button learnRetryCheckButton;
    @FXML
    private Label learnRetryErrorLabel;
    @FXML
    private Button learnOverrideButton;
    @FXML
    private Button learnContinueButton;
    @FXML
    private Label learnShortcutFooterLabel;

    @FXML
    private ScrollPane learnSummaryScrollPane;
    @FXML
    private VBox learnSummaryPane;
    @FXML
    private Label learnSummaryBadgeLabel;
    @FXML
    private Label learnSummaryTitleLabel;
    @FXML
    private Label learnSummarySubtitleLabel;
    @FXML
    private Label learnSummaryMasteredValueLabel;
    @FXML
    private Label learnSummaryMasteredCaptionLabel;
    @FXML
    private Label learnSummaryFirstTryValueLabel;
    @FXML
    private Label learnSummaryFirstTryCaptionLabel;
    @FXML
    private Label learnSummaryAttemptsValueLabel;
    @FXML
    private Label learnSummaryAttemptsCaptionLabel;
    @FXML
    private VBox learnFsrsHandoffBox;
    @FXML
    private Label learnFsrsHandoffHeadingLabel;
    @FXML
    private Label learnFsrsHandoffDescriptionLabel;
    @FXML
    private Button learnHandoffFsrsButton;
    @FXML
    private Label learnFsrsHandoffResultLabel;
    @FXML
    private Label learnFsrsNoEligibleLabel;
    @FXML
    private Label learnSummaryCardsHeadingLabel;
    @FXML
    private VBox learnSummaryCardListBox;
    @FXML
    private Button learnContinueNextRoundButton;
    @FXML
    private Button learnResetProgressButton;
    @FXML
    private Button learnFinishButton;

    /**
     * Khởi tạo bộ điều khiển chế độ Học thích ứng với đầy đủ dịch vụ cần thiết.
     *
     * @param practiceSessionService dịch vụ quản lý dữ liệu và bàn giao FSRS-6 cho các chế độ luyện tập
     * @param deckService dịch vụ truy xuất thông tin bộ thẻ
     * @param cardService dịch vụ thẻ hỗ trợ đánh dấu sao và thêm thẻ từ hộp thoại Kanji (có thể null)
     * @param appSettingsService dịch vụ cấu hình ứng dụng (có thể null)
     * @param ttsManager trình điều phối phát âm TTS ngoại tuyến (có thể null)
     * @param kanjiLookupService dịch vụ tra cứu Kanji cho dải chip chữ Hán (có thể null)
     * @param dictionaryLookupService dịch vụ tra cứu từ điển cho hộp thoại Kanji (có thể null)
     * @param radicalService dịch vụ 214 Bộ thủ Khang Hy cho hộp thoại Kanji (có thể null)
     * @param localizationManager trình quản lý song ngữ VI/EN
     * @param themeManager trình quản lý chủ đề Sáng/Tối
     * @param backgroundTaskExecutor bộ thực thi tác vụ nền bảo vệ luồng giao diện JavaFX
     * @param clock nguồn đồng hồ chuẩn (mặc định UTC nếu null)
     * @param onReturnToLauncher hành động quay lại màn hình chọn chế độ học (có thể null)
     */
    public LearnModeController(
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
            Runnable onReturnToLauncher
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
    }

    /**
     * Thiết lập bộ sinh số ngẫu nhiên xác định phục vụ kiểm thử lặp lại.
     *
     * @param random nguồn ngẫu nhiên tùy chọn
     */
    public void setRandom(Random random) {
        this.random = random == null ? new Random() : random;
    }

    /**
     * Thiết lập số thẻ mỗi vòng (mặc định 7 thẻ theo đặc tả).
     *
     * @param roundSize số thẻ mỗi vòng (tối thiểu 1)
     */
    public void setRoundSize(int roundSize) {
        this.configuredRoundSize = Math.max(1, roundSize);
    }

    /**
     * Thiết lập bộ xác nhận tùy chỉnh cho thao tác đặt lại tiến độ Học (thuận tiện cho kiểm thử tự động).
     *
     * @param resetConfirmationSupplier hàm trả về true nếu người dùng đồng ý đặt lại
     */
    public void setResetConfirmationSupplier(BooleanSupplier resetConfirmationSupplier) {
        this.resetConfirmationSupplier = resetConfirmationSupplier;
    }

    @FXML
    private void initialize() {
        mcqOptionButtons.clear();
        mcqOptionButtons.add(learnMcqOption0);
        mcqOptionButtons.add(learnMcqOption1);
        mcqOptionButtons.add(learnMcqOption2);
        mcqOptionButtons.add(learnMcqOption3);

        configureIconsAndMotion();
        configureDirectionToggleGroup();
        configureTtsSpeedSelector();
        SelectableTextHelper.makeSelectable(
                learnPromptMainLabel, learnPromptReadingLabel, learnPromptSecondaryLabel,
                learnSelfCheckReadingLabel, learnSelfCheckMeaningLabel
        );
        bindStaticLocalizedLabels();

        // Đảm bảo nút Hiện cách đọc mặc định ở trạng thái TẮT để tránh lộ đáp án khi hồi tưởng
        showReadingEnabled = false;
        learnShowReadingButton.setSelected(false);

        localeListener = (obs, oldLocale, newLocale) -> refreshLocalization();
        localizationManager.localeProperty().addListener(localeListener);
        updateStarButtonUi();
    }

    /**
     * Khởi chạy phiên Học thích ứng bất đồng bộ từ yêu cầu cấu hình (nạp thẻ, tiến độ Learn,
     * bộ đáp án nhiễu từ điển dự phòng và kiểm tra giọng đọc TTS hoàn toàn ngoài luồng JavaFX).
     *
     * @param request yêu cầu khởi chạy chế độ Học cho một bộ thẻ cụ thể
     */
    public void startSession(PracticeLaunchRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        if (request.deckId() == null) {
            throw new IllegalArgumentException("Learn mode requires a concrete deckId (Contract 5)");
        }

        this.launchRequest = request;
        this.activeScope = request.scope();
        this.activeDirection = request.direction();
        this.showReadingEnabled = false;
        if (learnShowReadingButton != null) {
            learnShowReadingButton.setSelected(false);
        }
        if (ttsSpeedSelector != null) {
            ttsSpeedSelector.syncFromSettings();
        }

        cancelTtsPlayback();
        clearInteractiveState();
        showLoadingPane();

        long loadGen = ++sessionLoadGeneration;
        long deckId = request.deckId();
        CardScope scope = request.scope();

        backgroundTaskExecutor.runAsync(
                () -> loadSessionDataOffFx(deckId, scope),
                data -> {
                    if (loadGen != sessionLoadGeneration) {
                        return;
                    }
                    applyLoadedSessionData(data);
                },
                error -> {
                    if (loadGen != sessionLoadGeneration) {
                        return;
                    }
                    sessionActive = false;
                    showEmptyPane(false);
                    showError(error);
                }
        );
    }

    @Override
    public Node getRootNode() {
        return learnRootPane;
    }

    @Override
    public boolean hasActiveSession() {
        return sessionActive;
    }

    @Override
    public boolean confirmExitIfNeeded() {
        // Hợp đồng 5: tiến độ từng thẻ đã được lưu tức thời vào SQLite nên luôn thoát an toàn
        return true;
    }

    @Override
    public void finishAndCleanup() {
        cancelTtsPlayback();
        persistPartialSessionIfNeeded();
        sessionActive = false;
        if (localeListener != null) {
            localizationManager.localeProperty().removeListener(localeListener);
            localeListener = null;
        }
    }

    @Override
    public boolean handleKeyEvent(KeyEvent event) {
        if (learnRootPane == null || !learnRootPane.isVisible() || learnRootPane.getScene() == null) {
            return false;
        }
        if (event.getCode() == KeyCode.ESCAPE) {
            event.consume();
            handleCloseSession();
            return true;
        }
        if (!learnActivePane.isVisible() || engine == null) {
            return false;
        }

        // Bảo vệ kép khi tiêu điểm nằm trong ô nhập văn bản chỉnh sửa được
        if (isTypingInTextInput(event)
                || event.isControlDown()
                || event.isMetaDown()
                || event.isShortcutDown()
                || event.isAltDown()) {
            return false;
        }

        KeyCode code = event.getCode();
        if (awaitingContinue) {
            if (code == KeyCode.ENTER || code == KeyCode.SPACE) {
                event.consume();
                handleContinueAfterFeedback();
                return true;
            }
            if (code == KeyCode.R) {
                event.consume();
                handleReplayAudio();
                return true;
            }
            if (code == KeyCode.S) {
                event.consume();
                handleToggleStarCard();
                return true;
            }
            return false;
        }

        if (awaitingTypoRetry) {
            if (code == KeyCode.R) {
                event.consume();
                handleReplayAudio();
                return true;
            }
            return false;
        }

        if (activePrompt == null) {
            return false;
        }

        switch (code) {
            case DIGIT1, NUMPAD1 -> {
                if (activePrompt.stepType() == LearnStepType.MULTIPLE_CHOICE) {
                    event.consume();
                    selectMcqOption(0);
                    return true;
                }
                if (activePrompt.stepType() == LearnStepType.SELF_CHECK && selfCheckRevealed) {
                    event.consume();
                    handleSelfCheckStillLearning();
                    return true;
                }
                return false;
            }
            case DIGIT2, NUMPAD2 -> {
                if (activePrompt.stepType() == LearnStepType.MULTIPLE_CHOICE) {
                    event.consume();
                    selectMcqOption(1);
                    return true;
                }
                if (activePrompt.stepType() == LearnStepType.SELF_CHECK && selfCheckRevealed) {
                    event.consume();
                    handleSelfCheckKnewIt();
                    return true;
                }
                return false;
            }
            case DIGIT3, NUMPAD3 -> {
                if (activePrompt.stepType() == LearnStepType.MULTIPLE_CHOICE) {
                    event.consume();
                    selectMcqOption(2);
                    return true;
                }
                return false;
            }
            case DIGIT4, NUMPAD4 -> {
                if (activePrompt.stepType() == LearnStepType.MULTIPLE_CHOICE) {
                    event.consume();
                    selectMcqOption(3);
                    return true;
                }
                return false;
            }
            case SPACE -> {
                if (activePrompt.stepType() == LearnStepType.SELF_CHECK && !selfCheckRevealed) {
                    event.consume();
                    handleRevealSelfCheck();
                    return true;
                }
                return false;
            }
            case R -> {
                event.consume();
                handleReplayAudio();
                return true;
            }
            case S -> {
                event.consume();
                handleToggleStarCard();
                return true;
            }
            default -> {
                return false;
            }
        }
    }

    @Override
    public void refreshLocalization() {
        updateOptionControlsForLanguage();
        updateStarButtonUi();
        if (learnActivePane.isVisible() && engine != null) {
            updateHeaderAndProgress();
            updateAudioFallbackBannerVisibility();
            if (displayedPrompt != null) {
                renderPromptChrome(displayedPrompt);
                if (awaitingContinue || awaitingTypoRetry) {
                    renderFeedbackBanner();
                } else if (displayedPrompt.stepType() == LearnStepType.WRITTEN
                        || displayedPrompt.stepType() == LearnStepType.READING_INPUT
                        || displayedPrompt.stepType() == LearnStepType.AUDIO_INPUT) {
                    if (writtenHintStep > 0) {
                        renderWrittenProgressiveHint(displayedPrompt);
                    }
                }
            }
        } else if (learnSummaryScrollPane.isVisible() && activeRoundSummary != null) {
            renderSummaryContent(activeRoundSummary, summaryAllAlreadyMastered);
        }
    }

    /**
     * Trả về câu hỏi hiện đang hiển thị cho kiểm thử giao diện và kiểm tra trạng thái.
     *
     * @return câu hỏi Learn đang hiển thị hoặc null nếu đang ở màn hình tổng kết/rỗng
     */
    public LearnPrompt getDisplayedPrompt() {
        return displayedPrompt;
    }

    /**
     * Trả về bộ máy {@link LearnRoundEngine} hiện hành (phục vụ xác minh trong kiểm thử UI).
     *
     * @return thể hiện bộ máy vòng học hoặc null nếu chưa tải xong
     */
    public LearnRoundEngine getEngine() {
        return engine;
    }

    /**
     * Trả về bản tổng kết vòng gần nhất đang hiển thị trên màn hình điểm dừng (hoặc null).
     *
     * @return bản tổng kết vòng học hoặc null
     */
    public LearnRoundSummary getActiveRoundSummary() {
        return activeRoundSummary;
    }

    /**
     * Trả về kết quả bàn giao FSRS-6 gần nhất của vòng hiện tại (hoặc null nếu chưa bàn giao).
     *
     * @return kết quả bàn giao FSRS-6 hoặc null
     */
    public FsrsHandoffResult getLastHandoffResult() {
        return lastHandoffResult;
    }

    /**
     * Kiểm tra trạng thái bật/tắt nút Hiện cách đọc hiện tại.
     *
     * @return true nếu đang bật Hiện cách đọc
     */
    public boolean isShowReadingEnabled() {
        return showReadingEnabled;
    }

    /**
     * Kiểm tra bộ điều khiển có đang hiển thị màn hình tổng kết vòng hay không.
     *
     * @return true nếu đang ở màn hình tổng kết vòng
     */
    public boolean isShowingSummary() {
        return learnSummaryScrollPane != null && learnSummaryScrollPane.isVisible();
    }

    /**
     * Kiểm tra phiên có đang chờ người học gõ lại đáp án sau lượt trả lời sai hay không.
     *
     * @return true nếu đang yêu cầu gõ lại đáp án
     */
    public boolean isAwaitingTypoRetry() {
        return awaitingTypoRetry;
    }

    @FXML
    private void handleToggleShowReading() {
        showReadingEnabled = learnShowReadingButton.isSelected();
        if (displayedPrompt != null) {
            updatePromptReadingVisibility(displayedPrompt);
        }
    }

    @FXML
    private void handleToggleOptionsBar() {
        boolean show = learnOptionsButton.isSelected();
        learnOptionsBar.setVisible(show);
        learnOptionsBar.setManaged(show);
    }

    @FXML
    private void handleMatchingOptionsChanged() {
        allowKanaRomaji = learnAllowKanaRomajiCheckBox.isSelected();
        ignoreViDiacritics = learnIgnoreViDiacriticsCheckBox.isSelected();
        enableCloze = learnEnableClozeCheckBox.isSelected();
        rebuildEnginePreservingStages();
    }

    @FXML
    public void handleToggleStarCard() {
        LearnPrompt targetPrompt = displayedPrompt != null ? displayedPrompt : activePrompt;
        if (targetPrompt == null || cardService == null || togglingStar) {
            return;
        }
        long cardId = targetPrompt.card().cardId();
        boolean previousStarred = currentCardStarred;
        boolean nextStarred = !previousStarred;

        togglingStar = true;
        currentCardStarred = nextStarred;
        cardStarOverrides.put(cardId, nextStarred);
        updateStarButtonUi();
        learnStarButton.setDisable(true);

        backgroundTaskExecutor.runAsync(
                () -> cardService.setStarred(cardId, nextStarred),
                updated -> {
                    togglingStar = false;
                    if (!Boolean.TRUE.equals(updated)) {
                        cardStarOverrides.put(cardId, previousStarred);
                        if (isDisplayingCard(cardId)) {
                            currentCardStarred = previousStarred;
                        }
                    }
                    updateStarButtonUi();
                },
                error -> {
                    togglingStar = false;
                    cardStarOverrides.put(cardId, previousStarred);
                    if (isDisplayingCard(cardId)) {
                        currentCardStarred = previousStarred;
                    }
                    updateStarButtonUi();
                    showError(error);
                }
        );
    }

    @FXML
    public void handleReplayAudio() {
        LearnPrompt targetPrompt = displayedPrompt != null ? displayedPrompt : activePrompt;
        if (targetPrompt == null || activeDeck == null) {
            return;
        }
        if (ttsManager == null) {
            showTransientStatus(localizationManager.get("tts.status.disabled"));
            return;
        }
        if (!isAudioVoiceAvailableForDeck()) {
            showTransientStatus(localizationManager.get("practice.learn.audio.fallbackBanner"));
            return;
        }

        // Chống nhấp/nhấn phím R liên tiếp để không tạo hàng đợi tiến trình PowerShell trên Windows
        long nowNanos = System.nanoTime();
        if (ttsPlaying || (nowNanos - lastPlaybackRequestNanos) < REPLAY_DEBOUNCE_NANOS) {
            return;
        }
        lastPlaybackRequestNanos = nowNanos;
        ttsPlaying = true;

        String textToSpeak = targetPrompt.card().term();
        TargetLanguage language = activeDeck.targetLanguage();
        long generation = ++ttsPlaybackGeneration;

        updateSpeakingUiState(true);
        backgroundTaskExecutor.runAsync(
                () -> ttsManager.speak(textToSpeak, language),
                result -> handleTtsPlaybackFinished(generation, result),
                error -> {
                    if (generation != ttsPlaybackGeneration) {
                        return;
                    }
                    ttsPlaying = false;
                    updateSpeakingUiState(false);
                    showTransientStatus(localizationManager.get("tts.status.failed"));
                }
        );
    }

    @FXML
    private void handleMcqOption0() {
        selectMcqOption(0);
    }

    @FXML
    private void handleMcqOption1() {
        selectMcqOption(1);
    }

    @FXML
    private void handleMcqOption2() {
        selectMcqOption(2);
    }

    @FXML
    private void handleMcqOption3() {
        selectMcqOption(3);
    }

    @FXML
    private void handleMcqHint() {
        if (engine == null || activePrompt == null || awaitingContinue || awaitingTypoRetry) {
            return;
        }
        if (activePrompt.stepType() != LearnStepType.MULTIPLE_CHOICE) {
            return;
        }
        engine.markHintUsed();
        mcqHintRevealed = true;
        learnMcqHintButton.setDisable(true);
        if (activePrompt.card().hasReading() && activePrompt.effectiveDirection() != PromptDirection.TERM_TO_READING) {
            learnPromptReadingLabel.setText(activePrompt.card().reading());
            learnPromptReadingLabel.setVisible(true);
            learnPromptReadingLabel.setManaged(true);
        } else {
            // Hiển thị gợi ý ký tự đầu nếu thẻ không có cách đọc riêng hoặc đang hỏi chính cách đọc
            String mask = buildProgressivePrefixMask(activePrompt.expectedAnswer(), 1);
            learnPromptSecondaryLabel.setText(localizationManager.get("study.override.hintPrefix", mask));
            learnPromptSecondaryLabel.setVisible(true);
            learnPromptSecondaryLabel.setManaged(true);
        }
    }

    @FXML
    public void handleWrittenHint() {
        if (engine == null || activePrompt == null || awaitingContinue || awaitingTypoRetry) {
            return;
        }
        if (!isWrittenStep(activePrompt.stepType())) {
            return;
        }
        engine.markHintUsed();
        writtenHintStep++;
        renderWrittenProgressiveHint(activePrompt);
    }

    @FXML
    public void handleSubmitWritten() {
        if (engine == null || activePrompt == null || awaitingContinue || awaitingTypoRetry) {
            return;
        }
        if (!isWrittenStep(activePrompt.stepType())) {
            return;
        }
        cancelTtsPlayback();
        String userInput = learnWrittenInputField.getText() == null ? "" : learnWrittenInputField.getText().trim();
        lastUserSubmittedInput = userInput;
        lastSubmissionWasSkip = false;
        lastSubmissionWasOverridden = false;

        LearnPrompt answeredPrompt = activePrompt;
        LearnAnswerFeedback feedback = engine.submitWrittenAnswer(userInput);
        recordAnswerProgressAndMetrics(feedback);

        displayedPrompt = answeredPrompt;
        lastFeedback = feedback;
        learnWrittenInputField.setDisable(true);
        learnSubmitWrittenButton.setDisable(true);
        learnWrittenHintButton.setDisable(true);
        learnWrittenSkipButton.setDisable(true);

        if (feedback.correct()) {
            awaitingContinue = true;
            awaitingTypoRetry = false;
        } else {
            // Trả lời sai ở Giai đoạn 2: yêu cầu gõ lại đáp án đúng hoặc chọn Ghi đè
            awaitingContinue = false;
            awaitingTypoRetry = true;
        }

        updatePromptReadingVisibility(answeredPrompt);
        updateHeaderAndProgress();
        renderFeedbackBanner();

        if (awaitingTypoRetry) {
            learnRetryInputField.clear();
            learnRetryErrorLabel.setVisible(false);
            learnRetryErrorLabel.setManaged(false);
            learnRetryInputField.requestFocus();
        } else {
            learnStageCard.requestFocus();
        }
    }

    @FXML
    public void handleSubmitTypoRetry() {
        if (!awaitingTypoRetry || displayedPrompt == null || answerMatcher == null) {
            return;
        }
        String retryText = learnRetryInputField.getText() == null ? "" : learnRetryInputField.getText().trim();
        AnswerMatchResult retryResult = answerMatcher.match(
                displayedPrompt.card(),
                displayedPrompt.effectiveDirection(),
                retryText,
                activeConfig.matchOptions()
        );
        if (retryResult.isAccepted()) {
            awaitingTypoRetry = false;
            awaitingContinue = false;
            learnRetryErrorLabel.setVisible(false);
            learnRetryErrorLabel.setManaged(false);
            advanceToNextPromptOrSummary();
        } else {
            learnRetryErrorLabel.setText(localizationManager.get(
                    "practice.learn.retry.mismatch", displayedPrompt.expectedAnswer()));
            learnRetryErrorLabel.setVisible(true);
            learnRetryErrorLabel.setManaged(true);
            learnRetryInputField.selectAll();
            learnRetryInputField.requestFocus();
        }
    }

    @FXML
    public void handleOverrideCorrect() {
        if (engine == null || lastFeedback == null || lastFeedback.correct() || lastSubmissionWasSkip) {
            return;
        }
        cancelTtsPlayback();
        LearnAnswerFeedback overrideFeedback = engine.overrideLastIncorrect();
        lastFeedback = overrideFeedback;
        lastSubmissionWasOverridden = true;

        // Cập nhật bộ đếm đúng nhưng đảm bảo không bao giờ vượt quá tổng lượt trả lời
        if (unsavedRoundCorrect < unsavedRoundAttempts) {
            unsavedRoundCorrect++;
        }
        currentStagesByCardId.put(overrideFeedback.cardId(), overrideFeedback.newStage());
        enqueueOrderedWrite(() -> practiceSessionService.recordCardLearnProgress(
                overrideFeedback.cardId(), overrideFeedback.newStage(), true));

        awaitingTypoRetry = false;
        awaitingContinue = false;
        updateHeaderAndProgress();
        showTransientStatus(localizationManager.get("practice.learn.feedback.overridden"));
        advanceToNextPromptOrSummary();
    }

    @FXML
    public void handleSkipCurrent() {
        if (engine == null || activePrompt == null || awaitingContinue || awaitingTypoRetry) {
            return;
        }
        cancelTtsPlayback();
        LearnPrompt skippedPrompt = activePrompt;
        lastUserSubmittedInput = "";
        lastSubmissionWasSkip = true;
        lastSubmissionWasOverridden = false;

        LearnAnswerFeedback feedback = engine.skipCurrent();
        recordAnswerProgressAndMetrics(feedback);

        displayedPrompt = skippedPrompt;
        lastFeedback = feedback;
        awaitingContinue = true;
        awaitingTypoRetry = false;

        if (skippedPrompt.stepType() == LearnStepType.MULTIPLE_CHOICE) {
            highlightMcqButtons(skippedPrompt, -1);
            learnMcqHintButton.setDisable(true);
            learnSkipButton.setDisable(true);
        } else if (isWrittenStep(skippedPrompt.stepType())) {
            learnWrittenInputField.setDisable(true);
            learnSubmitWrittenButton.setDisable(true);
            learnWrittenHintButton.setDisable(true);
            learnWrittenSkipButton.setDisable(true);
        }

        updatePromptReadingVisibility(skippedPrompt);
        updateHeaderAndProgress();
        renderFeedbackBanner();
        learnStageCard.requestFocus();
    }

    @FXML
    public void handleRevealSelfCheck() {
        if (activePrompt == null || activePrompt.stepType() != LearnStepType.SELF_CHECK || selfCheckRevealed) {
            return;
        }
        selfCheckRevealed = true;
        renderSelfCheckRevealedState(activePrompt);
    }

    @FXML
    public void handleSelfCheckStillLearning() {
        submitSelfCheck(false);
    }

    @FXML
    public void handleSelfCheckKnewIt() {
        submitSelfCheck(true);
    }

    @FXML
    public void handleContinueAfterFeedback() {
        if (!awaitingContinue || awaitingTypoRetry) {
            return;
        }
        awaitingContinue = false;
        advanceToNextPromptOrSummary();
    }

    @FXML
    public void handleHandoffToFsrs() {
        if (activeRoundSummary == null || roundFsrsHandedOff || handoffInProgress || eligibleFsrsCount <= 0) {
            return;
        }
        handoffInProgress = true;
        learnHandoffFsrsButton.setDisable(true);
        learnHandoffFsrsButton.setText(localizationManager.get("practice.learn.handoff.syncing"));

        List<LearnCardOutcome> outcomes = activeRoundSummary.outcomes();
        backgroundTaskExecutor.runAsync(
                () -> practiceSessionService.handoffLearnOutcomes(outcomes),
                result -> {
                    handoffInProgress = false;
                    roundFsrsHandedOff = true;
                    lastHandoffResult = result;
                    renderFsrsHandoffResult(result);
                },
                error -> {
                    handoffInProgress = false;
                    learnHandoffFsrsButton.setDisable(false);
                    learnHandoffFsrsButton.setText(
                            localizationManager.get("practice.learn.handoff.cta", eligibleFsrsCount));
                    showError(error);
                }
        );
    }

    @FXML
    public void handleContinueNextRound() {
        if (engine == null || !engine.hasNextRound()) {
            return;
        }
        while (engine.hasNextRound()) {
            engine.advanceToNextRound();
            if (!engine.isRoundComplete()) {
                break;
            }
        }
        if (engine.isRoundComplete()) {
            showRoundSummary(engine.buildRoundSummary(), true);
            return;
        }

        resetRoundTrackingForNewRound();
        activeRoundSummary = null;
        lastHandoffResult = null;
        showActiveLearnPane();
        advanceToNextPromptOrSummary();
    }

    @FXML
    public void handleResetLearnProgress() {
        if (activeDeck == null) {
            return;
        }
        if (!confirmResetLearnProgress()) {
            return;
        }
        cancelTtsPlayback();
        long deckId = activeDeck.id();
        showLoadingPane();

        long loadGen = ++sessionLoadGeneration;
        backgroundTaskExecutor.runAsync(
                () -> {
                    practiceSessionService.resetDeckLearnProgress(deckId);
                    return loadSessionDataOffFx(deckId, activeScope);
                },
                data -> {
                    if (loadGen != sessionLoadGeneration) {
                        return;
                    }
                    applyLoadedSessionData(data);
                },
                error -> {
                    if (loadGen != sessionLoadGeneration) {
                        return;
                    }
                    showError(error);
                    showActiveLearnPane();
                }
        );
    }

    @FXML
    public void handleFinishSession() {
        handleCloseSession();
    }

    @FXML
    public void handleCloseSession() {
        finishAndCleanup();
        if (onReturnToLauncher != null) {
            onReturnToLauncher.run();
        }
    }

    private void selectMcqOption(int optionIndex) {
        if (engine == null || activePrompt == null || awaitingContinue || awaitingTypoRetry) {
            return;
        }
        if (activePrompt.stepType() != LearnStepType.MULTIPLE_CHOICE) {
            return;
        }
        if (optionIndex < 0 || optionIndex >= activePrompt.choices().size()) {
            return;
        }
        cancelTtsPlayback();
        LearnPrompt answeredPrompt = activePrompt;
        String chosenText = answeredPrompt.choices().get(optionIndex);

        lastUserSubmittedInput = chosenText;
        lastSubmissionWasSkip = false;
        lastSubmissionWasOverridden = false;

        LearnAnswerFeedback feedback = engine.submitChoice(chosenText);
        recordAnswerProgressAndMetrics(feedback);

        displayedPrompt = answeredPrompt;
        lastFeedback = feedback;
        awaitingContinue = true;
        awaitingTypoRetry = false;

        highlightMcqButtons(answeredPrompt, optionIndex);
        learnMcqHintButton.setDisable(true);
        learnSkipButton.setDisable(true);

        updatePromptReadingVisibility(answeredPrompt);
        updateHeaderAndProgress();
        renderFeedbackBanner();
        learnStageCard.requestFocus();
    }

    private void submitSelfCheck(boolean knewIt) {
        if (engine == null || activePrompt == null || activePrompt.stepType() != LearnStepType.SELF_CHECK
                || !selfCheckRevealed) {
            return;
        }
        cancelTtsPlayback();
        LearnAnswerFeedback feedback = engine.submitSelfCheck(knewIt);
        recordAnswerProgressAndMetrics(feedback);
        selfCheckRevealed = false;
        updateHeaderAndProgress();
        advanceToNextPromptOrSummary();
    }

    private LearnSessionLoadData loadSessionDataOffFx(long deckId, CardScope scope) {
        Deck deck = deckService.getDeck(deckId)
                .orElseThrow(() -> new IllegalArgumentException("Deck not found: " + deckId));

        List<PracticeCard> sessionCards = practiceSessionService.loadPracticeCards(
                deckId, deck.targetLanguage(), scope, PracticeMode.LEARN);
        List<PracticeCard> distractorPool = scope == CardScope.ALL_ACTIVE
                ? sessionCards
                : practiceSessionService.loadPracticeCards(
                        deckId, deck.targetLanguage(), CardScope.ALL_ACTIVE, PracticeMode.LEARN);
        Map<Long, Integer> initialStages = practiceSessionService.loadLearnStagesByDeckId(deckId);

        // Nạp sẵn đáp án nhiễu từ điển trên luồng nền khi bộ thẻ ít hơn 4 thẻ không phải ngữ pháp
        List<String> prefetchedDistractors = List.of();
        long nonGrammarCount = distractorPool.stream()
                .filter(card -> card != null && !card.suspended() && card.cardType() != CardType.GRAMMAR)
                .count();
        if (nonGrammarCount < 4) {
            prefetchedDistractors = prefetchDictionaryDistractorsOffFx(deck);
        }

        // Kiểm tra giọng đọc TTS ngoại tuyến có lưu đệm ngay trên luồng nền (Hợp đồng 7)
        boolean hasVoice = false;
        if (ttsManager != null) {
            List<TtsVoice> voices = ttsManager.listActiveVoices(deck.targetLanguage());
            hasVoice = voices != null && !voices.isEmpty();
        }

        return new LearnSessionLoadData(
                deck,
                List.copyOf(sessionCards),
                List.copyOf(distractorPool),
                Map.copyOf(initialStages),
                prefetchedDistractors,
                hasVoice
        );
    }

    private List<String> prefetchDictionaryDistractorsOffFx(Deck deck) {
        List<String> collected = new ArrayList<>();
        try {
            Supplier<Optional<String>> supplier = practiceSessionService.createDictionaryDistractorSupplier(
                    deck.targetLanguage(), deck.definitionLanguage(), deck.level());
            int emptyHits = 0;
            for (int i = 0; i < PREFETCH_DICTIONARY_DISTRACTOR_LIMIT && emptyHits < 4; i++) {
                Optional<String> gloss = supplier.get();
                if (gloss.isPresent() && !gloss.get().isBlank()) {
                    collected.add(gloss.get().trim());
                    emptyHits = 0;
                } else {
                    emptyHits++;
                }
            }
        } catch (RuntimeException exception) {
            LOGGER.debug("Skipping dictionary fallback prefetch for deck {}", deck.id(), exception);
        }
        return List.copyOf(collected);
    }

    private void applyLoadedSessionData(LearnSessionLoadData data) {
        this.activeDeck = data.deck();
        this.loadedSessionCards = data.sessionCards();
        this.loadedDistractorPool = data.distractorPool();
        this.prefetchedDictionaryDistractors = data.prefetchedDistractors();
        this.voiceAvailabilityByLanguage.put(data.deck().targetLanguage(), data.hasTtsVoice());
        this.cardStarOverrides.clear();
        this.currentStagesByCardId.clear();
        this.currentStagesByCardId.putAll(data.initialStages());

        // Cô lập chặt ngôn ngữ JA/EN: ẩn và hạ chiều TERM_TO_READING nếu bộ thẻ là tiếng Anh
        if (activeDeck.targetLanguage() != TargetLanguage.JA && activeDirection == PromptDirection.TERM_TO_READING) {
            activeDirection = PromptDirection.TERM_TO_MEANING;
        }

        updateOptionControlsForLanguage();

        if (loadedSessionCards.isEmpty()) {
            sessionActive = false;
            boolean canReset = activeScope == CardScope.UNMASTERED_ONLY && !loadedDistractorPool.isEmpty();
            showEmptyPane(canReset);
            return;
        }

        buildEngineFromCurrentState();
        resetRoundTrackingForNewRound();
        sessionActive = true;

        // Trường hợp mọi thẻ trong phạm vi đều đã đạt Giai đoạn 2 từ phiên trước
        if (engine.isSessionComplete()) {
            showRoundSummary(engine.buildRoundSummary(), true);
            return;
        }
        while (engine.isRoundComplete() && engine.hasNextRound()) {
            engine.advanceToNextRound();
        }

        showActiveLearnPane();
        advanceToNextPromptOrSummary();
    }

    private void buildEngineFromCurrentState() {
        this.answerMatcher = practiceSessionService.createAnswerMatcher();
        boolean isJapanese = isJapaneseDeck();
        AnswerMatchOptions matchOptions = AnswerMatchOptions.defaults()
                .withAcceptReadingForJapaneseTerm(isJapanese && allowKanaRomaji)
                .withAllowKanaEquivalence(isJapanese && allowKanaRomaji)
                .withAllowRomajiInput(isJapanese && allowKanaRomaji)
                .withIgnoreVietnameseDiacritics(ignoreViDiacritics);

        PromptDirection effectiveDirection = (!isJapanese && activeDirection == PromptDirection.TERM_TO_READING)
                ? PromptDirection.TERM_TO_MEANING
                : activeDirection;

        this.activeConfig = new LearnRoundConfig(
                configuredRoundSize,
                effectiveDirection,
                enableCloze,
                matchOptions
        );

        // Xếp các thẻ chưa hoàn thành (stage < 2) lên đầu để vòng đầu tiên luôn có bài tập ngay
        List<PracticeCard> orderedCards = orderUnmasteredCardsFirst(loadedSessionCards, currentStagesByCardId);
        Supplier<Optional<String>> memoryFallbackSupplier = createInMemoryDistractorSupplier();

        this.engine = new LearnRoundEngine(
                orderedCards,
                loadedDistractorPool,
                currentStagesByCardId,
                activeConfig,
                answerMatcher,
                new DistractorSelector(),
                new ClozePromptBuilder(),
                memoryFallbackSupplier,
                random
        );
    }

    private void rebuildEnginePreservingStages() {
        if (activeDeck == null || loadedSessionCards.isEmpty()) {
            return;
        }
        cancelTtsPlayback();
        awaitingContinue = false;
        awaitingTypoRetry = false;
        lastFeedback = null;
        buildEngineFromCurrentState();

        if (engine.isSessionComplete()) {
            showRoundSummary(engine.buildRoundSummary(), true);
            return;
        }
        while (engine.isRoundComplete() && engine.hasNextRound()) {
            engine.advanceToNextRound();
        }
        showActiveLearnPane();
        advanceToNextPromptOrSummary();
    }

    private Supplier<Optional<String>> createInMemoryDistractorSupplier() {
        if (prefetchedDictionaryDistractors.isEmpty()) {
            return null;
        }
        List<String> pool = prefetchedDictionaryDistractors;
        AtomicInteger cursor = new AtomicInteger(0);
        return () -> {
            int idx = cursor.getAndIncrement();
            if (idx >= pool.size()) {
                return Optional.empty();
            }
            return Optional.of(pool.get(idx));
        };
    }

    private void advanceToNextPromptOrSummary() {
        cancelTtsPlayback();
        hideTransientStatus();
        if (engine == null) {
            return;
        }
        Optional<LearnPrompt> nextOpt = engine.currentPrompt();
        if (nextOpt.isEmpty()) {
            LearnRoundSummary summary = engine.buildRoundSummary();
            persistRoundSessionIfNeeded(summary);
            showRoundSummary(summary, false);
            return;
        }

        LearnPrompt prompt = nextOpt.get();
        activePrompt = prompt;
        displayedPrompt = prompt;
        lastFeedback = null;
        lastUserSubmittedInput = "";
        lastSubmissionWasSkip = false;
        lastSubmissionWasOverridden = false;
        awaitingContinue = false;
        awaitingTypoRetry = false;
        selfCheckRevealed = false;
        mcqHintRevealed = false;
        writtenHintStep = 0;

        currentCardStarred = cardStarOverrides.getOrDefault(
                prompt.card().cardId(), prompt.card().starred());
        renderActivePrompt(prompt);
    }

    private void renderActivePrompt(LearnPrompt prompt) {
        updateHeaderAndProgress();
        updateStarButtonUi();
        updateAudioFallbackBannerVisibility();
        renderPromptChrome(prompt);

        // Ẩn khối phản hồi cũ trước khi hiển thị bước câu hỏi mới
        learnFeedbackBox.setVisible(false);
        learnFeedbackBox.setManaged(false);
        learnRetryBox.setVisible(false);
        learnRetryBox.setManaged(false);
        learnOverrideButton.setVisible(false);
        learnOverrideButton.setManaged(false);

        boolean isMcq = prompt.stepType() == LearnStepType.MULTIPLE_CHOICE;
        boolean isWritten = isWrittenStep(prompt.stepType());
        boolean isSelfCheck = prompt.stepType() == LearnStepType.SELF_CHECK;

        learnMcqSectionBox.setVisible(isMcq);
        learnMcqSectionBox.setManaged(isMcq);
        learnWrittenSectionBox.setVisible(isWritten);
        learnWrittenSectionBox.setManaged(isWritten);
        learnSelfCheckSectionBox.setVisible(isSelfCheck);
        learnSelfCheckSectionBox.setManaged(isSelfCheck);

        if (isMcq) {
            renderMcqSection(prompt);
        } else if (isWritten) {
            renderWrittenSection(prompt);
        } else if (isSelfCheck) {
            renderSelfCheckInitialState(prompt);
        }

        // Tự động phát âm ngoại tuyến cho bước AUDIO_INPUT khi đã xác nhận có giọng đọc
        if (prompt.stepType() == LearnStepType.AUDIO_INPUT && isAudioVoiceAvailableForDeck()) {
            String token = engine.getCurrentRoundIndex() + ":" + prompt.card().cardId() + ":" + unsavedRoundAttempts;
            if (!token.equals(lastAutoPlayedPromptToken)) {
                lastAutoPlayedPromptToken = token;
                handleReplayAudio();
            }
        }
    }

    private void renderPromptChrome(LearnPrompt prompt) {
        PracticeCard card = prompt.card();
        learnCardTypeBadgeLabel.setText(localizationManager.get("cardType." + card.cardType().name()));
        String levelText = card.level() != null
                ? card.level().code()
                : (activeDeck != null ? activeDeck.level().code() : "");
        learnCardLevelBadgeLabel.setText(levelText);

        learnStepBadgeLabel.setText(resolveStepBadgeText(prompt));
        learnPromptCueLabel.setText(resolvePromptCueText(prompt));

        boolean isAudioStep = prompt.stepType() == LearnStepType.AUDIO_INPUT;
        boolean audioVoiceReady = isAudioVoiceAvailableForDeck();
        boolean showAudioHero = isAudioStep && audioVoiceReady;

        learnAudioHeroBox.setVisible(showAudioHero);
        learnAudioHeroBox.setManaged(showAudioHero);
        learnAudioHeroButton.setText(localizationManager.get("practice.learn.audio.playButton"));
        learnAudioSpeakingLabel.setText(localizationManager.get("practice.learn.audio.speaking"));
        learnAudioReadyHintLabel.setText(localizationManager.get("practice.learn.audio.ready"));
        updateSpeakingUiState(ttsPlaying);

        // Quyết định văn bản chính hiển thị trên thẻ câu hỏi
        String mainPromptText;
        if (isAudioStep) {
            // Khi có giọng đọc: giữ bí mật văn bản để ưu tiên nghe; khi thiếu giọng: hiển thị nghĩa dự phòng
            mainPromptText = audioVoiceReady ? "" : card.meaning();
        } else {
            mainPromptText = prompt.promptText();
        }
        learnPromptMainLabel.setText(mainPromptText);
        boolean hasMainText = mainPromptText != null && !mainPromptText.isBlank();
        learnPromptMainLabel.setVisible(hasMainText);
        learnPromptMainLabel.setManaged(hasMainText);

        // Điều chỉnh cỡ chữ linh hoạt cho mẫu ngữ pháp, cụm từ dài hoặc câu điền khuyết Cloze
        boolean useCompactPromptFont = card.cardType() == CardType.GRAMMAR
                || card.cardType() == CardType.PHRASE
                || prompt.isCloze()
                || mainPromptText.length() > 26;
        learnPromptMainLabel.getStyleClass().removeAll("learn-mode-prompt-term", "learn-mode-prompt-long");
        learnPromptMainLabel.getStyleClass().add(
                useCompactPromptFont ? "learn-mode-prompt-long" : "learn-mode-prompt-term");

        // Hiển thị bản dịch ngữ cảnh cho Cloze (hoặc ẩn nếu không áp dụng)
        if (prompt.isCloze()) {
            String clozeCue = !prompt.clozePrompt().translation().isBlank()
                    ? prompt.clozePrompt().translation()
                    : card.meaning();
            learnPromptSecondaryLabel.setText(clozeCue);
            learnPromptSecondaryLabel.setVisible(!clozeCue.isBlank());
            learnPromptSecondaryLabel.setManaged(!clozeCue.isBlank());
        } else if (!mcqHintRevealed) {
            learnPromptSecondaryLabel.setText("");
            learnPromptSecondaryLabel.setVisible(false);
            learnPromptSecondaryLabel.setManaged(false);
        }

        updatePromptReadingVisibility(prompt);
        updateShortcutFooter(prompt);
    }

    private void updatePromptReadingVisibility(LearnPrompt prompt) {
        PracticeCard card = prompt.card();
        if (!card.hasReading()) {
            learnPromptReadingLabel.setText("");
            learnPromptReadingLabel.setVisible(false);
            learnPromptReadingLabel.setManaged(false);
            return;
        }

        boolean audioFallback = prompt.stepType() == LearnStepType.AUDIO_INPUT && !isAudioVoiceAvailableForDeck();
        boolean revealedAfterAnswer = awaitingContinue || awaitingTypoRetry;
        boolean allowedWithShowReading = prompt.effectiveDirection() == PromptDirection.TERM_TO_MEANING
                && showReadingEnabled;
        boolean allowedWithHint = mcqHintRevealed && prompt.effectiveDirection() != PromptDirection.TERM_TO_READING;

        boolean shouldShow = audioFallback || revealedAfterAnswer || allowedWithShowReading || allowedWithHint;
        learnPromptReadingLabel.setText(shouldShow ? card.reading() : "");
        learnPromptReadingLabel.setVisible(shouldShow);
        learnPromptReadingLabel.setManaged(shouldShow);
    }

    private void renderMcqSection(LearnPrompt prompt) {
        List<String> choices = prompt.choices();
        for (int i = 0; i < mcqOptionButtons.size(); i++) {
            Button btn = mcqOptionButtons.get(i);
            btn.getStyleClass().removeAll("learn-mode-option-correct", "learn-mode-option-wrong");
            if (i < choices.size()) {
                String choice = choices.get(i);
                btn.setText("[" + (i + 1) + "] " + choice);
                btn.setUserData(choice);
                btn.setDisable(false);
                btn.setVisible(true);
                btn.setManaged(true);
            } else {
                btn.setText("");
                btn.setUserData(null);
                btn.setDisable(true);
                btn.setVisible(false);
                btn.setManaged(false);
            }
        }
        boolean canShowReadingHint = prompt.card().hasReading()
                && prompt.effectiveDirection() != PromptDirection.TERM_TO_READING;
        learnMcqHintButton.setText(localizationManager.get(
                canShowReadingHint ? "practice.learn.mcq.hintReading" : "practice.learn.mcq.hintCue"));
        learnMcqHintButton.setDisable(mcqHintRevealed);
        learnSkipButton.setDisable(false);
    }

    private void highlightMcqButtons(LearnPrompt prompt, int selectedIndex) {
        List<String> choices = prompt.choices();
        String expectedTrimmed = prompt.expectedAnswer().trim();
        for (int i = 0; i < choices.size() && i < mcqOptionButtons.size(); i++) {
            Button btn = mcqOptionButtons.get(i);
            btn.setDisable(true);
            btn.getStyleClass().removeAll("learn-mode-option-correct", "learn-mode-option-wrong");
            String choice = choices.get(i).trim();
            if (choice.equals(expectedTrimmed)) {
                btn.getStyleClass().add("learn-mode-option-correct");
            } else if (i == selectedIndex) {
                btn.getStyleClass().add("learn-mode-option-wrong");
            }
        }
    }

    private void renderWrittenSection(LearnPrompt prompt) {
        learnWrittenInputField.clear();
        learnWrittenInputField.setDisable(false);
        learnWrittenInputField.setPromptText(resolveWrittenPlaceholder(prompt));
        learnSubmitWrittenButton.setDisable(false);
        learnWrittenHintButton.setDisable(isWrittenHintExhausted(prompt));
        learnWrittenSkipButton.setDisable(false);
        learnWrittenHintLabel.setText("");
        learnWrittenHintLabel.setVisible(false);
        learnWrittenHintLabel.setManaged(false);
        learnWrittenInputField.requestFocus();
    }

    private void renderWrittenProgressiveHint(LearnPrompt prompt) {
        String expected = prompt.expectedAnswer();
        if (expected.isBlank()) {
            return;
        }
        boolean hasDistinctJaReading = isJapaneseDeck()
                && prompt.card().hasReading()
                && (prompt.effectiveDirection() == PromptDirection.MEANING_TO_TERM
                        || prompt.effectiveDirection() == PromptDirection.AUDIO_TO_TERM)
                && !prompt.card().reading().equals(expected);

        String hintText;
        if (hasDistinctJaReading) {
            String readingCue = localizationManager.get("study.override.hintReading", prompt.card().reading());
            if (writtenHintStep == 1) {
                hintText = readingCue;
            } else {
                String mask = buildProgressivePrefixMask(expected, writtenHintStep - 1);
                hintText = readingCue + "  |  " + mask;
            }
        } else {
            String mask = buildProgressivePrefixMask(expected, writtenHintStep);
            hintText = localizationManager.get("study.override.hintPrefix", mask);
        }

        learnWrittenHintLabel.setText(hintText);
        learnWrittenHintLabel.setVisible(true);
        learnWrittenHintLabel.setManaged(true);
        learnWrittenHintButton.setDisable(isWrittenHintExhausted(prompt));
    }

    private boolean isWrittenHintExhausted(LearnPrompt prompt) {
        String expected = prompt.expectedAnswer();
        if (expected.isBlank()) {
            return true;
        }
        boolean hasDistinctJaReading = isJapaneseDeck()
                && prompt.card().hasReading()
                && (prompt.effectiveDirection() == PromptDirection.MEANING_TO_TERM
                        || prompt.effectiveDirection() == PromptDirection.AUDIO_TO_TERM)
                && !prompt.card().reading().equals(expected);
        int maxSteps = countNonWhitespaceCodePoints(expected) + (hasDistinctJaReading ? 1 : 0);
        return writtenHintStep >= maxSteps;
    }

    private void renderSelfCheckInitialState(LearnPrompt prompt) {
        selfCheckRevealed = false;
        learnSelfCheckRevealButton.setVisible(true);
        learnSelfCheckRevealButton.setManaged(true);
        learnSelfCheckAnswerBox.setVisible(false);
        learnSelfCheckAnswerBox.setManaged(false);
        learnSelfCheckExamplesBox.getChildren().clear();
        learnSelfCheckKanjiHost.getChildren().clear();
    }

    private void renderSelfCheckRevealedState(LearnPrompt prompt) {
        PracticeCard card = prompt.card();
        learnSelfCheckRevealButton.setVisible(false);
        learnSelfCheckRevealButton.setManaged(false);
        learnSelfCheckAnswerBox.setVisible(true);
        learnSelfCheckAnswerBox.setManaged(true);

        if (card.hasReading()) {
            learnSelfCheckReadingLabel.setText(card.reading());
            learnSelfCheckReadingLabel.setVisible(true);
            learnSelfCheckReadingLabel.setManaged(true);
        } else {
            learnSelfCheckReadingLabel.setVisible(false);
            learnSelfCheckReadingLabel.setManaged(false);
        }

        String meaningsText = String.join(" ; ", card.allMeanings());
        learnSelfCheckMeaningLabel.setText(meaningsText.isBlank() ? card.meaning() : meaningsText);

        learnSelfCheckExamplesBox.getChildren().clear();
        if (!card.examples().isEmpty()) {
            for (PracticeExample example : card.examples()) {
                VBox exRow = new VBox(2);
                exRow.getStyleClass().add("study-example-row");
                Label sentenceLbl = new Label(example.sentence());
                sentenceLbl.getStyleClass().add("study-example-sentence");
                sentenceLbl.setWrapText(true);
                SelectableTextHelper.makeSelectable(sentenceLbl);
                exRow.getChildren().add(sentenceLbl);
                if (!example.translation().isBlank()) {
                    Label transLbl = new Label(example.translation());
                    transLbl.getStyleClass().add("muted-label");
                    transLbl.setWrapText(true);
                    SelectableTextHelper.makeSelectable(transLbl);
                    exRow.getChildren().add(transLbl);
                }
                learnSelfCheckExamplesBox.getChildren().add(exRow);
            }
            learnSelfCheckExamplesBox.setVisible(true);
            learnSelfCheckExamplesBox.setManaged(true);
        } else {
            learnSelfCheckExamplesBox.setVisible(false);
            learnSelfCheckExamplesBox.setManaged(false);
        }

        populateKanjiChips(learnSelfCheckKanjiHost, card);
    }

    private void renderFeedbackBanner() {
        if (lastFeedback == null || displayedPrompt == null) {
            return;
        }
        PracticeCard card = displayedPrompt.card();
        boolean correct = lastFeedback.correct();
        boolean nearMatch = lastFeedback.matchResult() != null && lastFeedback.matchResult().isNearMatch();

        learnFeedbackBox.getStyleClass().removeAll("learn-mode-feedback-correct", "learn-mode-feedback-incorrect");
        learnFeedbackBox.getStyleClass().add(correct ? "learn-mode-feedback-correct" : "learn-mode-feedback-incorrect");

        if (lastSubmissionWasOverridden && correct) {
            learnFeedbackTitleLabel.setText(localizationManager.get("practice.learn.feedback.overridden"));
        } else if (correct && nearMatch) {
            learnFeedbackTitleLabel.setText(localizationManager.get("practice.learn.feedback.nearMatch"));
        } else if (correct) {
            learnFeedbackTitleLabel.setText(localizationManager.get("practice.learn.feedback.correct"));
        } else if (lastSubmissionWasSkip) {
            learnFeedbackTitleLabel.setText(localizationManager.get("practice.learn.feedback.skipped"));
        } else {
            learnFeedbackTitleLabel.setText(localizationManager.get("practice.learn.feedback.incorrect"));
        }

        String fullCardSummary = card.hasReading()
                ? localizationManager.get("practice.learn.feedback.fullCard",
                        card.term(), card.reading(), card.meaning())
                : localizationManager.get("practice.learn.feedback.fullCardNoReading",
                        card.term(), card.meaning());

        if (correct) {
            if (nearMatch && !lastUserSubmittedInput.isBlank()) {
                learnFeedbackDetailLabel.setText(localizationManager.get(
                        "practice.learn.feedback.nearDiff",
                        lastUserSubmittedInput,
                        lastFeedback.expectedAnswer()));
                learnFeedbackDiffLabel.setText(fullCardSummary);
                learnFeedbackDiffLabel.setVisible(true);
                learnFeedbackDiffLabel.setManaged(true);
            } else {
                learnFeedbackDetailLabel.setText(fullCardSummary);
                learnFeedbackDiffLabel.setVisible(false);
                learnFeedbackDiffLabel.setManaged(false);
            }
        } else {
            String expectedLine = localizationManager.get(
                    "practice.learn.feedback.expected", lastFeedback.expectedAnswer());
            if (!lastSubmissionWasSkip && !lastUserSubmittedInput.isBlank()) {
                String yourLine = localizationManager.get(
                        "practice.learn.feedback.yourAnswer", lastUserSubmittedInput);
                learnFeedbackDetailLabel.setText(yourLine + "   |   " + expectedLine);
            } else {
                learnFeedbackDetailLabel.setText(expectedLine);
            }
            learnFeedbackDiffLabel.setText(fullCardSummary);
            learnFeedbackDiffLabel.setVisible(true);
            learnFeedbackDiffLabel.setManaged(true);
        }

        populateKanjiChips(learnFeedbackKanjiHost, card);

        boolean showRetry = awaitingTypoRetry;
        learnRetryBox.setVisible(showRetry);
        learnRetryBox.setManaged(showRetry);
        learnRetryPromptLabel.setText(localizationManager.get("practice.learn.retry.prompt"));
        learnRetryInputField.setPromptText(localizationManager.get("practice.learn.retry.placeholder"));
        learnRetryCheckButton.setText(localizationManager.get("practice.learn.retry.check"));

        boolean showOverride = !correct && !lastSubmissionWasSkip && isWrittenStep(lastFeedback.stepType());
        learnOverrideButton.setVisible(showOverride);
        learnOverrideButton.setManaged(showOverride);
        learnOverrideButton.setText(localizationManager.get("practice.learn.overrideButton"));

        learnContinueButton.setVisible(!showRetry);
        learnContinueButton.setManaged(!showRetry);
        learnContinueButton.setDisable(showRetry);
        learnContinueButton.setText(localizationManager.get("practice.learn.action.continue"));

        learnFeedbackBox.setVisible(true);
        learnFeedbackBox.setManaged(true);
    }

    private void populateKanjiChips(VBox host, PracticeCard card) {
        host.getChildren().clear();
        if (isJapaneseDeck() && kanjiLookupService != null) {
            VBox section = KanjiDetailDialog.createKanjiChipSection(
                    card.term(),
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
            if (section != null) {
                host.getChildren().add(section);
                host.setVisible(true);
                host.setManaged(true);
                return;
            }
        }
        host.setVisible(false);
        host.setManaged(false);
    }

    private void showRoundSummary(LearnRoundSummary summary, boolean allAlreadyMastered) {
        cancelTtsPlayback();
        this.activeRoundSummary = summary;
        this.summaryAllAlreadyMastered = allAlreadyMastered;
        this.activePrompt = null;
        this.displayedPrompt = null;
        this.awaitingContinue = false;
        this.awaitingTypoRetry = false;
        this.roundFsrsHandedOff = false;
        this.handoffInProgress = false;
        this.lastHandoffResult = null;
        this.eligibleFsrsCount = 0;

        renderSummaryContent(summary, allAlreadyMastered);
        showSummaryPane();

        // Kiểm tra bất đồng bộ số thẻ NEW/DUE đủ điều kiện bàn giao FSRS-6 (Hợp đồng 2)
        learnFsrsHandoffBox.setVisible(false);
        learnFsrsHandoffBox.setManaged(false);
        learnHandoffFsrsButton.setVisible(false);
        learnHandoffFsrsButton.setManaged(false);
        learnHandoffFsrsButton.setDisable(true);
        learnFsrsHandoffResultLabel.setVisible(false);
        learnFsrsHandoffResultLabel.setManaged(false);
        learnFsrsNoEligibleLabel.setVisible(false);
        learnFsrsNoEligibleLabel.setManaged(false);

        Set<Long> candidateIds = summary.fsrsHandoffRatings().keySet();
        if (allAlreadyMastered || candidateIds.isEmpty()) {
            if (!allAlreadyMastered && summary.cardsInRound() > 0) {
                learnFsrsNoEligibleLabel.setText(localizationManager.get("practice.learn.handoff.noneEligible"));
                learnFsrsNoEligibleLabel.setVisible(true);
                learnFsrsNoEligibleLabel.setManaged(true);
            }
            return;
        }

        long checkGen = ++summaryCheckGeneration;
        backgroundTaskExecutor.runAsync(
                () -> practiceSessionService.countEligibleFsrsCards(candidateIds),
                eligibleCount -> {
                    if (checkGen != summaryCheckGeneration) {
                        return;
                    }
                    int safeCount = eligibleCount == null ? 0 : eligibleCount;
                    this.eligibleFsrsCount = safeCount;
                    if (safeCount > 0) {
                        learnFsrsHandoffBox.setVisible(true);
                        learnFsrsHandoffBox.setManaged(true);
                        learnHandoffFsrsButton.setVisible(true);
                        learnHandoffFsrsButton.setManaged(true);
                        learnHandoffFsrsButton.setDisable(false);
                        learnHandoffFsrsButton.setText(
                                localizationManager.get("practice.learn.handoff.cta", safeCount));
                        learnFsrsNoEligibleLabel.setVisible(false);
                        learnFsrsNoEligibleLabel.setManaged(false);
                    } else {
                        learnFsrsHandoffBox.setVisible(false);
                        learnFsrsHandoffBox.setManaged(false);
                        learnFsrsNoEligibleLabel.setText(
                                localizationManager.get("practice.learn.handoff.noneEligible"));
                        learnFsrsNoEligibleLabel.setVisible(true);
                        learnFsrsNoEligibleLabel.setManaged(true);
                    }
                },
                error -> LOGGER.warn("Failed to count eligible FSRS handoff cards for Learn round", error)
        );
    }

    private void renderSummaryContent(LearnRoundSummary summary, boolean allAlreadyMastered) {
        learnSummaryBadgeLabel.setText(localizationManager.get("practice.learn.badge"));
        boolean hasNext = engine != null && engine.hasNextRound();

        if (allAlreadyMastered) {
            learnSummaryTitleLabel.setText(localizationManager.get("practice.learn.summary.allMasteredTitle"));
            learnSummarySubtitleLabel.setText(localizationManager.get("practice.learn.summary.allMasteredSubtitle"));
        } else if (!hasNext) {
            learnSummaryTitleLabel.setText(localizationManager.get("practice.learn.summary.sessionTitle"));
            learnSummarySubtitleLabel.setText(localizationManager.get("practice.learn.summary.subtitle"));
        } else {
            learnSummaryTitleLabel.setText(localizationManager.get(
                    "practice.learn.summary.roundTitle",
                    summary.roundIndex() + 1,
                    Math.max(1, summary.totalRounds())));
            learnSummarySubtitleLabel.setText(localizationManager.get("practice.learn.summary.subtitle"));
        }

        learnSummaryMasteredValueLabel.setText(summary.masteredInRound() + " / " + summary.cardsInRound());
        learnSummaryFirstTryValueLabel.setText(Math.round(computeFirstTryAccuracy(summary)) + "%");
        learnSummaryAttemptsValueLabel.setText(summary.correctAttempts() + " / " + summary.totalAttempts());

        learnContinueNextRoundButton.setVisible(hasNext && !allAlreadyMastered);
        learnContinueNextRoundButton.setManaged(hasNext && !allAlreadyMastered);

        if (roundFsrsHandedOff && lastHandoffResult != null) {
            renderFsrsHandoffResult(lastHandoffResult);
        } else if (eligibleFsrsCount > 0 && !handoffInProgress) {
            learnHandoffFsrsButton.setText(localizationManager.get("practice.learn.handoff.cta", eligibleFsrsCount));
        }

        // Hiển thị danh sách các thẻ đã luyện trong vòng kèm huy hiệu trạng thái
        learnSummaryCardListBox.getChildren().clear();
        for (LearnCardOutcome outcome : summary.outcomes()) {
            PracticeCard card = outcome.card();
            HBox row = new HBox(10);
            row.setAlignment(Pos.CENTER_LEFT);
            row.getStyleClass().add("learn-mode-summary-row");

            String leftText = card.hasReading()
                    ? card.term() + " (" + card.reading() + ")"
                    : card.term();
            Label termLbl = new Label(leftText);
            termLbl.getStyleClass().add("study-detail-heading");
            termLbl.setWrapText(true);

            Label meaningLbl = new Label(card.meaning());
            meaningLbl.getStyleClass().add("muted-label");
            meaningLbl.setWrapText(true);
            HBox.setHgrow(meaningLbl, Priority.ALWAYS);

            Label stageBadge = new Label(resolveStageLabel(outcome.currentStage()));
            stageBadge.getStyleClass().add("badge");
            if (outcome.currentStage() >= CardLearnProgress.STAGE_MASTERED) {
                stageBadge.getStyleClass().add("learn-mode-stage-pill-mastered");
            } else if (outcome.currentStage() == CardLearnProgress.STAGE_FAMILIAR) {
                stageBadge.getStyleClass().add("learn-mode-stage-pill-familiar");
            }
            stageBadge.setMinWidth(Region.USE_PREF_SIZE);

            row.getChildren().addAll(termLbl, meaningLbl, stageBadge);
            learnSummaryCardListBox.getChildren().add(row);
        }
    }

    private void renderFsrsHandoffResult(FsrsHandoffResult result) {
        learnFsrsHandoffBox.setVisible(true);
        learnFsrsHandoffBox.setManaged(true);
        learnHandoffFsrsButton.setDisable(true);
        learnHandoffFsrsButton.setText(
                localizationManager.get("practice.learn.handoff.cta", eligibleFsrsCount));

        String message;
        if (result.syncedCount() > 0 && result.quotaSkippedCount() > 0) {
            message = localizationManager.get(
                    "practice.learn.handoff.syncedWithQuota",
                    result.syncedCount(),
                    result.quotaSkippedCount());
        } else if (result.syncedCount() > 0) {
            message = localizationManager.get("practice.learn.handoff.synced", result.syncedCount());
        } else {
            message = localizationManager.get(
                    "practice.learn.handoff.noneSynced", result.quotaSkippedCount());
        }
        learnFsrsHandoffResultLabel.setText(message);
        learnFsrsHandoffResultLabel.setVisible(true);
        learnFsrsHandoffResultLabel.setManaged(true);
    }

    private void recordAnswerProgressAndMetrics(LearnAnswerFeedback feedback) {
        unsavedRoundAttempts++;
        if (feedback.correct()) {
            unsavedRoundCorrect++;
        }
        currentStagesByCardId.put(feedback.cardId(), feedback.newStage());
        // Hợp đồng 5: lưu ngay tiến độ thẻ sau mỗi câu trả lời trên luồng nền theo thứ tự chặt chẽ
        enqueueOrderedWrite(() -> practiceSessionService.recordCardLearnProgress(
                feedback.cardId(), feedback.newStage(), feedback.correct()));
    }

    private void persistRoundSessionIfNeeded(LearnRoundSummary summary) {
        if (roundSessionSaved || activeDeck == null) {
            return;
        }
        int totalItems = Math.max(unsavedRoundAttempts, summary.totalAttempts());
        int correctItems = Math.min(totalItems, Math.max(unsavedRoundCorrect, summary.correctAttempts()));
        if (totalItems <= 0) {
            return;
        }
        roundSessionSaved = true;
        savePracticeSessionOffFx(totalItems, correctItems);
    }

    private void persistPartialSessionIfNeeded() {
        if (roundSessionSaved || activeDeck == null || unsavedRoundAttempts <= 0) {
            return;
        }
        roundSessionSaved = true;
        int totalItems = unsavedRoundAttempts;
        int correctItems = Math.min(totalItems, unsavedRoundCorrect);
        savePracticeSessionOffFx(totalItems, correctItems);
    }

    private void savePracticeSessionOffFx(int totalItems, int correctItems) {
        Instant started = roundStartedAt == null ? clock.instant() : roundStartedAt;
        Instant completed = clock.instant();
        if (completed.isBefore(started)) {
            completed = started;
        }
        long durationMs = Math.max(0L, Duration.between(started, completed).toMillis());
        double scorePercent = totalItems == 0 ? 0.0 : Math.min(100.0, Math.max(0.0, (correctItems * 100.0) / totalItems));

        PracticeSession session = new PracticeSession(
                null,
                activeDeck.id(),
                activeDeck.targetLanguage(),
                PracticeSession.MODE_LEARN,
                activeScope.name(),
                activeDirection.name(),
                totalItems,
                correctItems,
                scorePercent,
                durationMs,
                started,
                completed
        );
        enqueueOrderedWrite(() -> practiceSessionService.savePracticeSession(session));
    }

    private void enqueueOrderedWrite(Runnable work) {
        boolean shouldSchedule;
        synchronized (dbWriteLock) {
            dbWriteQueue.addLast(work);
            shouldSchedule = !dbWriteDraining;
            if (shouldSchedule) {
                dbWriteDraining = true;
            }
        }
        if (shouldSchedule) {
            backgroundTaskExecutor.submitFireAndForget(this::drainDbWriteQueue);
        }
    }

    private void drainDbWriteQueue() {
        while (true) {
            Runnable next;
            synchronized (dbWriteLock) {
                next = dbWriteQueue.pollFirst();
                if (next == null) {
                    dbWriteDraining = false;
                    return;
                }
            }
            try {
                next.run();
            } catch (RuntimeException exception) {
                LOGGER.warn("Failed to execute queued Learn mode SQLite persistence task", exception);
            }
        }
    }

    private void updateHeaderAndProgress() {
        if (activeDeck != null) {
            learnDeckTitleLabel.setText(activeDeck.title());
        }
        if (engine == null) {
            return;
        }
        int roundNumber = engine.getCurrentRoundIndex() + 1;
        int totalRounds = Math.max(1, engine.getTotalRounds());
        int totalInRound = Math.max(1, engine.getRoundCardCount());
        int mastered = engine.getMasteredCountInRound();
        int familiar = engine.getFamiliarCountInRound();
        int unseen = Math.max(0, totalInRound - mastered - familiar);

        learnRoundProgressLabel.setText(localizationManager.get(
                "practice.learn.roundProgress", roundNumber, totalRounds, mastered, totalInRound));
        learnProgressLegendLabel.setText(localizationManager.get(
                "practice.learn.progressLegend", mastered, familiar, unseen));

        double masteredPct = (mastered * 100.0) / totalInRound;
        double familiarPct = (familiar * 100.0) / totalInRound;
        double unseenPct = Math.max(0.0, 100.0 - masteredPct - familiarPct);

        learnMasteredCol.setPercentWidth(masteredPct);
        learnFamiliarCol.setPercentWidth(familiarPct);
        learnUnseenCol.setPercentWidth(unseenPct);

        learnProgressMasteredSegment.getStyleClass().removeAll(
                "learn-mode-progress-mastered", "learn-mode-progress-mastered-full");
        learnProgressMasteredSegment.getStyleClass().add(
                familiar == 0 ? "learn-mode-progress-mastered-full" : "learn-mode-progress-mastered");

        learnProgressFamiliarSegment.getStyleClass().removeAll(
                "learn-mode-progress-familiar", "learn-mode-progress-familiar-only");
        learnProgressFamiliarSegment.getStyleClass().add(
                mastered == 0 ? "learn-mode-progress-familiar-only" : "learn-mode-progress-familiar");
    }

    private void updateOptionControlsForLanguage() {
        boolean isJapanese = isJapaneseDeck();
        // Cô lập chặt JA/EN: ẩn chiều đọc và tùy chọn Kana/Romaji khi đang học tiếng Anh
        learnDirTermToReadingButton.setVisible(isJapanese);
        learnDirTermToReadingButton.setManaged(isJapanese);
        learnAllowKanaRomajiCheckBox.setVisible(isJapanese);
        learnAllowKanaRomajiCheckBox.setManaged(isJapanese);

        if (!isJapanese && activeDirection == PromptDirection.TERM_TO_READING) {
            activeDirection = PromptDirection.TERM_TO_MEANING;
        }
        selectDirectionToggleSilently(activeDirection);

        if (audioDirectionTooltip == null) {
            audioDirectionTooltip = new Tooltip();
            learnDirAudioToTermButton.setTooltip(audioDirectionTooltip);
        }
        boolean hasVoice = isAudioVoiceAvailableForDeck();
        audioDirectionTooltip.setText(localizationManager.get(
                hasVoice ? "study.direction.audioFirstTooltip" : "study.direction.audioUnavailableTooltip"));
    }

    private void updateAudioFallbackBannerVisibility() {
        boolean showFallback = activeDirection == PromptDirection.AUDIO_TO_TERM && !isAudioVoiceAvailableForDeck();
        learnAudioFallbackBanner.setText(localizationManager.get("practice.learn.audio.fallbackBanner"));
        learnAudioFallbackBanner.setVisible(showFallback);
        learnAudioFallbackBanner.setManaged(showFallback);
    }

    private void updateStarButtonUi() {
        if (learnStarButton == null) {
            return;
        }
        learnStarButton.getStyleClass().remove("study-star-button-active");
        if (currentCardStarred) {
            learnStarButton.getStyleClass().add("study-star-button-active");
        }
        learnStarButton.setGraphic(createStarIcon(currentCardStarred));
        learnStarButton.setText(localizationManager.get(
                currentCardStarred ? "study.star.remove" : "study.star.add"));
        if (starButtonTooltip == null) {
            starButtonTooltip = new Tooltip();
            learnStarButton.setTooltip(starButtonTooltip);
        }
        starButtonTooltip.setText(localizationManager.get(
                currentCardStarred ? "study.star.tooltipRemove" : "study.star.tooltipAdd"));

        boolean canToggle = cardService != null && !togglingStar && displayedPrompt != null;
        learnStarButton.setDisable(!canToggle);
    }

    private void updateSpeakingUiState(boolean speaking) {
        if (learnAudioSpeakingLabel != null) {
            learnAudioSpeakingLabel.setVisible(speaking);
            learnAudioSpeakingLabel.setManaged(speaking);
        }
        if (learnAudioReadyHintLabel != null) {
            learnAudioReadyHintLabel.setVisible(!speaking);
            learnAudioReadyHintLabel.setManaged(!speaking);
        }
        if (learnReplayAudioButton != null) {
            learnReplayAudioButton.setDisable(speaking);
        }
        if (learnAudioHeroButton != null) {
            learnAudioHeroButton.setDisable(speaking);
        }
    }

    private void handleTtsPlaybackFinished(long generation, TtsPlaybackResult result) {
        if (generation != ttsPlaybackGeneration) {
            return;
        }
        ttsPlaying = false;
        updateSpeakingUiState(false);
        if (result == null) {
            showTransientStatus(localizationManager.get("tts.status.failed"));
        } else if (!result.cancelled() && !result.succeeded()) {
            showTransientStatus(localizationManager.get(result.statusCode()));
        }
    }

    private void cancelTtsPlayback() {
        ttsPlaybackGeneration++;
        ttsPlaying = false;
        updateSpeakingUiState(false);
        if (ttsManager != null) {
            backgroundTaskExecutor.submitFireAndForget(ttsManager::stop);
        }
    }

    private void configureDirectionToggleGroup() {
        learnDirTermToMeaningButton.setToggleGroup(directionToggleGroup);
        learnDirMeaningToTermButton.setToggleGroup(directionToggleGroup);
        learnDirTermToReadingButton.setToggleGroup(directionToggleGroup);
        learnDirAudioToTermButton.setToggleGroup(directionToggleGroup);

        learnDirTermToMeaningButton.setUserData(PromptDirection.TERM_TO_MEANING);
        learnDirMeaningToTermButton.setUserData(PromptDirection.MEANING_TO_TERM);
        learnDirTermToReadingButton.setUserData(PromptDirection.TERM_TO_READING);
        learnDirAudioToTermButton.setUserData(PromptDirection.AUDIO_TO_TERM);

        directionToggleGroup.selectedToggleProperty().addListener((obs, oldToggle, newToggle) -> {
            if (newToggle == null) {
                if (oldToggle != null) {
                    oldToggle.setSelected(true);
                } else {
                    learnDirTermToMeaningButton.setSelected(true);
                }
                return;
            }
            PromptDirection chosen = (PromptDirection) newToggle.getUserData();
            if (chosen != null && chosen != activeDirection) {
                activeDirection = chosen;
                updateAudioFallbackBannerVisibility();
                rebuildEnginePreservingStages();
            }
        });
    }

    private void selectDirectionToggleSilently(PromptDirection direction) {
        Toggle target = switch (direction) {
            case TERM_TO_MEANING, DICTIONARY_TO_FORM, AUDIO_TO_SENTENCE, AUDIO_TO_MEANING ->
                    learnDirTermToMeaningButton;
            case MEANING_TO_TERM -> learnDirMeaningToTermButton;
            case TERM_TO_READING -> learnDirTermToReadingButton;
            case AUDIO_TO_TERM -> learnDirAudioToTermButton;
        };
        if (target != null && directionToggleGroup.getSelectedToggle() != target) {
            target.setSelected(true);
        }
    }

    private void configureTtsSpeedSelector() {
        if (learnTtsSpeedHost == null) {
            return;
        }
        learnTtsSpeedHost.getChildren().clear();
        if (ttsManager != null) {
            ttsSpeedSelector = new TtsSpeedSelector(ttsManager, localizationManager, backgroundTaskExecutor);
            learnTtsSpeedHost.getChildren().add(ttsSpeedSelector);
            learnTtsSpeedHost.setVisible(true);
            learnTtsSpeedHost.setManaged(true);
        } else {
            learnTtsSpeedHost.setVisible(false);
            learnTtsSpeedHost.setManaged(false);
        }
    }

    private void configureIconsAndMotion() {
        learnReplayAudioButton.setGraphic(VectorIconHelper.createIcon(Icon.SPEAKER, 15.0));
        learnAudioHeroButton.setGraphic(VectorIconHelper.createIcon(Icon.SPEAKER, 16.0, "vector-icon-white"));
        learnOptionsButton.setGraphic(VectorIconHelper.createIcon(Icon.SETTINGS, 14.0));
        learnCloseButton.setGraphic(VectorIconHelper.createIcon(Icon.EXIT, 14.0));
        learnContinueNextRoundButton.setGraphic(VectorIconHelper.createIcon(Icon.ARROW_RIGHT, 14.0, "vector-icon-white"));
        learnResetProgressButton.setGraphic(VectorIconHelper.createIcon(Icon.REFRESH, 14.0));
        learnHandoffFsrsButton.setGraphic(VectorIconHelper.createIcon(Icon.SPARKLES, 15.0, "vector-icon-white"));

        MotionHelper.installTactileFeedback(learnCloseButton);
        MotionHelper.installTactileFeedback(learnReplayAudioButton);
        MotionHelper.installTactileFeedback(learnAudioHeroButton);
        MotionHelper.installTactileFeedback(learnSubmitWrittenButton);
        MotionHelper.installTactileFeedback(learnContinueButton);
        MotionHelper.installTactileFeedback(learnSelfCheckRevealButton);
        MotionHelper.installTactileFeedback(learnSelfCheckStillLearningButton);
        MotionHelper.installTactileFeedback(learnSelfCheckKnewItButton);
        MotionHelper.installTactileFeedback(learnHandoffFsrsButton);
        MotionHelper.installTactileFeedback(learnContinueNextRoundButton);
        MotionHelper.installTactileFeedback(learnResetProgressButton);
        MotionHelper.installTactileFeedback(learnFinishButton);
        for (Button btn : mcqOptionButtons) {
            MotionHelper.installTactileFeedback(btn);
        }
    }

    private void bindStaticLocalizedLabels() {
        localizationManager.bind(learnLoadingLabel, "practice.learn.loading");
        localizationManager.bind(learnEmptyTitleLabel, "practice.learn.emptyTitle");
        localizationManager.bind(learnEmptyDescriptionLabel, "practice.learn.emptyDescription");
        localizationManager.bind(learnEmptyResetButton, "practice.learn.summary.resetProgress");
        localizationManager.bind(learnEmptyBackButton, "practice.learn.backToStudy");

        localizationManager.bind(learnModeBadgeLabel, "practice.learn.badge");
        localizationManager.bind(learnShowReadingButton, "practice.learn.showReading");
        localizationManager.bind(learnReplayAudioButton, "study.action.replayAudio");
        localizationManager.bind(learnOptionsButton, "practice.learn.optionsButton");
        localizationManager.bind(learnCloseButton, "practice.learn.close");

        showReadingTooltip = new Tooltip();
        localizationManager.bindTooltip(showReadingTooltip, "practice.learn.showReadingTooltip");
        learnShowReadingButton.setTooltip(showReadingTooltip);

        localizationManager.bind(learnOptionsDirectionLabel, "practice.learn.optionsDirection");
        localizationManager.bind(learnDirTermToMeaningButton, "study.direction.termToMeaning");
        localizationManager.bind(learnDirMeaningToTermButton, "study.direction.meaningToTerm");
        localizationManager.bind(learnDirTermToReadingButton, "study.direction.termToReading");
        localizationManager.bind(learnDirAudioToTermButton, "study.direction.audioToTerm");
        localizationManager.bind(learnOptionsMatchingLabel, "practice.learn.optionsMatching");
        localizationManager.bind(learnAllowKanaRomajiCheckBox, "practice.learn.optionKanaRomaji");
        localizationManager.bind(learnIgnoreViDiacriticsCheckBox, "practice.learn.optionViDiacritics");
        localizationManager.bind(learnEnableClozeCheckBox, "practice.learn.optionCloze");

        localizationManager.bind(learnSkipButton, "practice.learn.action.skip");
        localizationManager.bind(learnWrittenSkipButton, "practice.learn.action.skip");
        localizationManager.bind(learnWrittenHintButton, "study.override.hintButton");
        localizationManager.bind(learnSubmitWrittenButton, "practice.learn.action.check");

        localizationManager.bind(learnSelfCheckRevealButton, "practice.learn.selfCheck.reveal");
        localizationManager.bind(learnSelfCheckStillLearningButton, "practice.learn.selfCheck.stillLearning");
        localizationManager.bind(learnSelfCheckKnewItButton, "practice.learn.selfCheck.knewIt");
        localizationManager.bind(learnSelfCheckHardCapLabel, "practice.learn.selfCheck.hardCapHint");

        localizationManager.bind(learnSummaryMasteredCaptionLabel, "practice.learn.summary.masteredCaption");
        localizationManager.bind(learnSummaryFirstTryCaptionLabel, "practice.learn.summary.firstTryCaption");
        localizationManager.bind(learnSummaryAttemptsCaptionLabel, "practice.learn.summary.attemptsCaption");
        localizationManager.bind(learnFsrsHandoffHeadingLabel, "practice.learn.handoff.heading");
        localizationManager.bind(learnFsrsHandoffDescriptionLabel, "practice.learn.handoff.description");
        localizationManager.bind(learnSummaryCardsHeadingLabel, "practice.learn.summary.cardsHeading");
        localizationManager.bind(learnContinueNextRoundButton, "practice.learn.summary.continueNextRound");
        localizationManager.bind(learnResetProgressButton, "practice.learn.summary.resetProgress");
        localizationManager.bind(learnFinishButton, "practice.learn.summary.finish");
    }

    private String resolveStepBadgeText(LearnPrompt prompt) {
        if (prompt.isCloze()) {
            return localizationManager.get("practice.learn.step.cloze");
        }
        return switch (prompt.stepType()) {
            case MULTIPLE_CHOICE -> localizationManager.get("practice.learn.step.mcq");
            case WRITTEN -> localizationManager.get("practice.learn.step.written");
            case READING_INPUT -> localizationManager.get("practice.learn.step.reading");
            case AUDIO_INPUT -> localizationManager.get("practice.learn.step.audio");
            case SELF_CHECK -> localizationManager.get("practice.learn.step.selfCheck");
        };
    }

    private String resolvePromptCueText(LearnPrompt prompt) {
        if (prompt.isCloze()) {
            return localizationManager.get("practice.learn.cue.cloze");
        }
        return switch (prompt.stepType()) {
            case MULTIPLE_CHOICE -> switch (prompt.effectiveDirection()) {
                case TERM_TO_MEANING, AUDIO_TO_MEANING -> localizationManager.get("practice.learn.cue.mcqMeaning");
                case MEANING_TO_TERM, AUDIO_TO_TERM, DICTIONARY_TO_FORM, AUDIO_TO_SENTENCE ->
                        localizationManager.get("practice.learn.cue.mcqTerm");
                case TERM_TO_READING -> localizationManager.get("practice.learn.cue.mcqReading");
            };
            case WRITTEN -> prompt.effectiveDirection() == PromptDirection.TERM_TO_MEANING
                    ? localizationManager.get("practice.learn.cue.writtenMeaning")
                    : localizationManager.get("practice.learn.cue.writtenTerm");
            case READING_INPUT -> localizationManager.get(allowKanaRomaji
                    ? "practice.learn.cue.readingInput"
                    : "practice.learn.cue.readingInputKanaOnly");
            case AUDIO_INPUT -> localizationManager.get(isAudioVoiceAvailableForDeck()
                    ? "practice.learn.cue.audioInput"
                    : "practice.learn.cue.audioFallback");
            case SELF_CHECK -> localizationManager.get("practice.learn.cue.selfCheck");
        };
    }

    private String resolveWrittenPlaceholder(LearnPrompt prompt) {
        if (prompt.isCloze()) {
            return localizationManager.get("practice.learn.written.placeholderCloze");
        }
        return switch (prompt.stepType()) {
            case READING_INPUT -> localizationManager.get("practice.learn.written.placeholderReading");
            case AUDIO_INPUT -> localizationManager.get("practice.learn.written.placeholderTerm");
            case WRITTEN -> prompt.effectiveDirection() == PromptDirection.TERM_TO_MEANING
                    ? localizationManager.get("practice.learn.written.placeholderMeaning")
                    : localizationManager.get("practice.learn.written.placeholderTerm");
            default -> localizationManager.get("practice.learn.written.placeholderMeaning");
        };
    }

    private void updateShortcutFooter(LearnPrompt prompt) {
        String key = switch (prompt.stepType()) {
            case MULTIPLE_CHOICE -> "practice.learn.shortcuts.mcq";
            case SELF_CHECK -> "practice.learn.shortcuts.selfCheck";
            case WRITTEN, READING_INPUT, AUDIO_INPUT -> "practice.learn.shortcuts.written";
        };
        learnShortcutFooterLabel.setText(localizationManager.get(key));
    }

    private String resolveStageLabel(int stage) {
        if (stage >= CardLearnProgress.STAGE_MASTERED) {
            return localizationManager.get("practice.learn.summary.stageMastered");
        }
        if (stage == CardLearnProgress.STAGE_FAMILIAR) {
            return localizationManager.get("practice.learn.summary.stageFamiliar");
        }
        return localizationManager.get("practice.learn.summary.stageUnseen");
    }

    private void resetRoundTrackingForNewRound() {
        roundStartedAt = clock.instant();
        unsavedRoundAttempts = 0;
        unsavedRoundCorrect = 0;
        roundSessionSaved = false;
        lastAutoPlayedPromptToken = "";
    }

    private void clearInteractiveState() {
        activePrompt = null;
        displayedPrompt = null;
        lastFeedback = null;
        activeRoundSummary = null;
        lastHandoffResult = null;
        awaitingContinue = false;
        awaitingTypoRetry = false;
        selfCheckRevealed = false;
        mcqHintRevealed = false;
        writtenHintStep = 0;
        roundFsrsHandedOff = false;
        handoffInProgress = false;
        eligibleFsrsCount = 0;
        hideTransientStatus();
    }

    private boolean confirmResetLearnProgress() {
        if (resetConfirmationSupplier != null) {
            return resetConfirmationSupplier.getAsBoolean();
        }
        Window window = getWindow();
        if (window == null || !window.isShowing()) {
            return true;
        }
        return DialogHelper.showConfirmation(
                window,
                localizationManager.get("practice.learn.reset.confirmTitle"),
                localizationManager.get("practice.learn.reset.confirmMessage"),
                localizationManager,
                themeManager
        );
    }

    private boolean isJapaneseDeck() {
        if (activeDeck != null) {
            return activeDeck.targetLanguage() == TargetLanguage.JA;
        }
        if (launchRequest != null) {
            return launchRequest.learningLanguage() == TargetLanguage.JA;
        }
        return appSettingsService == null || appSettingsService.getLearningLanguage() == TargetLanguage.JA;
    }

    private boolean isAudioVoiceAvailableForDeck() {
        TargetLanguage lang = activeDeck != null
                ? activeDeck.targetLanguage()
                : (launchRequest != null ? launchRequest.learningLanguage() : TargetLanguage.JA);
        return Boolean.TRUE.equals(voiceAvailabilityByLanguage.get(lang));
    }

    private boolean isDisplayingCard(long cardId) {
        return displayedPrompt != null && displayedPrompt.card().cardId() == cardId;
    }

    private boolean isTypingInTextInput(KeyEvent event) {
        Node focusOwner = learnRootPane != null && learnRootPane.getScene() != null
                ? learnRootPane.getScene().getFocusOwner()
                : null;
        boolean focusEditable = focusOwner instanceof TextInputControl input && input.isEditable();
        boolean targetEditable = event.getTarget() instanceof TextInputControl input && input.isEditable();
        return focusEditable || targetEditable;
    }

    private void showLoadingPane() {
        setPaneVisibility(true, false, false, false);
    }

    private void showEmptyPane(boolean canReset) {
        learnEmptyResetButton.setVisible(canReset);
        learnEmptyResetButton.setManaged(canReset);
        setPaneVisibility(false, true, false, false);
    }

    private void showActiveLearnPane() {
        setPaneVisibility(false, false, true, false);
    }

    private void showSummaryPane() {
        setPaneVisibility(false, false, false, true);
    }

    private void setPaneVisibility(boolean loading, boolean empty, boolean active, boolean summary) {
        learnLoadingBox.setVisible(loading);
        learnLoadingBox.setManaged(loading);
        learnEmptyBox.setVisible(empty);
        learnEmptyBox.setManaged(empty);
        learnActivePane.setVisible(active);
        learnActivePane.setManaged(active);
        learnSummaryScrollPane.setVisible(summary);
        learnSummaryScrollPane.setManaged(summary);
    }

    private void showTransientStatus(String message) {
        learnStatusBannerLabel.setText(message);
        learnStatusBannerLabel.setVisible(true);
        learnStatusBannerLabel.setManaged(true);
    }

    private void hideTransientStatus() {
        if (learnStatusBannerLabel != null) {
            learnStatusBannerLabel.setText("");
            learnStatusBannerLabel.setVisible(false);
            learnStatusBannerLabel.setManaged(false);
        }
    }

    private Window getWindow() {
        return learnRootPane != null && learnRootPane.getScene() != null
                ? learnRootPane.getScene().getWindow()
                : null;
    }

    private void showError(Throwable error) {
        String message = error == null || error.getMessage() == null
                ? localizationManager.get("common.error")
                : error.getMessage();
        Window window = getWindow();
        if (window != null && window.isShowing()) {
            DialogHelper.showError(window, message, localizationManager, themeManager);
        } else {
            LOGGER.warn("Learn mode error: {}", message, error);
        }
    }

    private static boolean isWrittenStep(LearnStepType stepType) {
        return stepType == LearnStepType.WRITTEN
                || stepType == LearnStepType.READING_INPUT
                || stepType == LearnStepType.AUDIO_INPUT;
    }

    private static List<PracticeCard> orderUnmasteredCardsFirst(
            List<PracticeCard> cards,
            Map<Long, Integer> stagesByCardId
    ) {
        List<PracticeCard> notMastered = new ArrayList<>(cards.size());
        List<PracticeCard> alreadyMastered = new ArrayList<>();
        for (PracticeCard card : cards) {
            int stage = stagesByCardId.getOrDefault(card.cardId(), 0);
            if (stage < CardLearnProgress.STAGE_MASTERED) {
                notMastered.add(card);
            } else {
                alreadyMastered.add(card);
            }
        }
        notMastered.addAll(alreadyMastered);
        return List.copyOf(notMastered);
    }

    private static double computeFirstTryAccuracy(LearnRoundSummary summary) {
        int firstTryTotal = 0;
        int firstTryCorrect = 0;
        for (LearnCardOutcome outcome : summary.outcomes()) {
            if (outcome.stage1FirstAttemptCorrect() != null) {
                firstTryTotal++;
                if (Boolean.TRUE.equals(outcome.stage1FirstAttemptCorrect())) {
                    firstTryCorrect++;
                }
            }
            if (outcome.stage2FirstAttemptCorrect() != null) {
                firstTryTotal++;
                if (Boolean.TRUE.equals(outcome.stage2FirstAttemptCorrect())
                        || outcome.stage2OverriddenOnFirstAttempt()) {
                    firstTryCorrect++;
                }
            }
        }
        if (firstTryTotal == 0) {
            return summary.totalAttempts() == 0 ? 100.0 : summary.accuracyPercent();
        }
        return (firstTryCorrect * 100.0) / firstTryTotal;
    }

    private static String buildProgressivePrefixMask(String target, int revealedCharacters) {
        int[] codePoints = target.codePoints().toArray();
        StringBuilder builder = new StringBuilder(codePoints.length);
        int revealedSoFar = 0;
        for (int cp : codePoints) {
            if (Character.isWhitespace(cp) || cp == '\u3000') {
                builder.appendCodePoint(cp);
            } else if (revealedSoFar < revealedCharacters) {
                builder.appendCodePoint(cp);
                revealedSoFar++;
            } else {
                builder.append('_');
            }
        }
        return builder.toString();
    }

    private static int countNonWhitespaceCodePoints(String target) {
        int count = 0;
        int[] codePoints = target.codePoints().toArray();
        for (int cp : codePoints) {
            if (!Character.isWhitespace(cp) && cp != '\u3000') {
                count++;
            }
        }
        return count;
    }

    private static Node createStarIcon(boolean filled) {
        SVGPath path = new SVGPath();
        path.setContent(STAR_SVG_PATH);
        path.getStyleClass().add(filled ? "study-star-icon-filled" : "study-star-icon-outline");
        double scale = 15.0 / 24.0;
        path.setScaleX(scale);
        path.setScaleY(scale);

        Group scaledGroup = new Group(path);
        StackPane container = new StackPane(scaledGroup);
        container.setAlignment(Pos.CENTER);
        container.setMinSize(15.0, 15.0);
        container.setPrefSize(15.0, 15.0);
        container.setMaxSize(15.0, 15.0);
        container.setMouseTransparent(true);
        return container;
    }

    private record LearnSessionLoadData(
            Deck deck,
            List<PracticeCard> sessionCards,
            List<PracticeCard> distractorPool,
            Map<Long, Integer> initialStages,
            List<String> prefetchedDistractors,
            boolean hasTtsVoice
    ) {
    }
}
