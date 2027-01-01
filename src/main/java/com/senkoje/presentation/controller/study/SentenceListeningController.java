package com.senkoje.presentation.controller.study;

import com.senkoje.application.service.AppSettingsService;
import com.senkoje.application.service.DeckService;
import com.senkoje.application.service.PracticeSessionService;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.PracticeSession;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.practice.CardScope;
import com.senkoje.domain.practice.PracticeCard;
import com.senkoje.domain.practice.PracticeExample;
import com.senkoje.domain.practice.PracticeMode;
import com.senkoje.domain.practice.PromptDirection;
import com.senkoje.domain.practice.SentenceDictationGrader;
import com.senkoje.domain.practice.SentenceDictationGrader.DictationGrade;
import com.senkoje.domain.practice.SentenceDictationGrader.DiffSegment;
import com.senkoje.domain.practice.SentenceDictationGrader.DiffStatus;
import com.senkoje.domain.practice.SentenceDictationGrader.ReadingSpan;
import com.senkoje.infrastructure.nlp.JapaneseToken;
import com.senkoje.infrastructure.nlp.JapaneseTokenizerService;
import com.senkoje.infrastructure.nlp.KanaConverter;
import com.senkoje.infrastructure.tts.TtsManager;
import com.senkoje.infrastructure.tts.TtsPlaybackResult;
import com.senkoje.infrastructure.tts.TtsVoice;
import com.senkoje.presentation.component.TtsSpeedSelector;
import com.senkoje.presentation.i18n.LocalizationManager;
import com.senkoje.presentation.theme.MotionHelper;
import com.senkoje.presentation.theme.SmoothScrollHelper;
import com.senkoje.presentation.theme.ThemeManager;
import com.senkoje.presentation.theme.VectorIconHelper;
import com.senkoje.presentation.theme.VectorIconHelper.Icon;
import com.senkoje.presentation.util.BackgroundTaskExecutor;
import com.senkoje.presentation.util.DialogHelper;
import java.text.Normalizer;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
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
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import javafx.stage.Window;

/**
 * Bộ điều khiển chế độ Luyện nghe câu (Sentence Listening Mode) triển khai hợp đồng {@link StudyModePane}:
 * hỗ trợ cả bộ thẻ tiếng Nhật (JA) và tiếng Anh (EN), lọc câu ví dụ từ card_examples theo quy tắc độ dài,
 * cung cấp hai phân chế độ Nghe chép câu (AUDIO_TO_SENTENCE) và Nghe chọn nghĩa 4 phương án (AUDIO_TO_MEANING),
 * bắt buộc kiểm tra giọng đọc TTS ngoại tuyến khả dụng, hỗ trợ phím tắt phát lại R / phát chậm 0.75x Shift+R
 * kèm chống lặp nhanh và hủy phát âm cũ khi chuyển câu hoặc thoát, chấm tiếng Nhật bằng Kuromoji ngoài luồng JavaFX,
 * và lưu bản ghi phiên vào practice_sessions với study_mode = LISTENING mà tuyệt đối không ghi FSRS-6.
 */
public class SentenceListeningController implements StudyModePane {

    /**
     * Tốc độ phát chậm cố định (0.75x) khi kích hoạt phát chậm (Shift+R hoặc nút Chậm 0.75x).
     */
    public static final double SLOW_REPLAY_RATE = 0.75;

    /**
     * Khoảng chống nhấn lặp mặc định (mili giây) cho cùng một hành động phát lại TTS.
     */
    public static final long DEFAULT_REPLAY_DEBOUNCE_MS = 250L;

    private static final int COUNT_ALL = Integer.MAX_VALUE;

    private final PracticeSessionService practiceSessionService;
    private final DeckService deckService;
    private final AppSettingsService appSettingsService;
    private final TtsManager ttsManager;
    private final JapaneseTokenizerService japaneseTokenizerService;
    private final LocalizationManager localizationManager;
    private final ThemeManager themeManager;
    private final BackgroundTaskExecutor backgroundTaskExecutor;
    private final Clock clock;
    private final Runnable onReturnToLauncher;
    private final Runnable onNavigateSettings;
    private final SentenceDictationGrader grader;
    private final Random random;
    private final long replayDebounceMs;

    private final ToggleGroup subModeGroup = new ToggleGroup();
    private final ToggleGroup countGroup = new ToggleGroup();
    private final ToggleGroup scopeGroup = new ToggleGroup();
    private final AtomicLong playbackGeneration = new AtomicLong(0L);

    private TtsSpeedSelector ttsSpeedSelector;
    private Button[] meaningOptionButtons;

    private PracticeLaunchRequest currentRequest;
    private Deck currentDeck;
    private TargetLanguage activeLanguage = TargetLanguage.JA;
    private boolean voiceAvailable = false;
    private boolean singleDeckMissing = false;

    private List<PracticeCard> allActiveCards = List.of();
    private List<PracticeCard> starredCards = List.of();
    private List<PracticeCard> unmasteredCards = List.of();
    private List<PracticeExample> allDeckExamples = List.of();

    private PromptDirection selectedSubMode = PromptDirection.AUDIO_TO_SENTENCE;
    private int selectedQuestionCount = 10;
    private CardScope selectedScope = CardScope.ALL_ACTIVE;

    private List<ListeningPrompt> sessionPrompts = List.of();
    private final List<SentenceResult> sessionResults = new ArrayList<>();
    private int currentIndex = 0;
    private boolean currentAnswered = false;
    private boolean gradingInProgress = false;
    private boolean sessionActive = false;
    private boolean sessionCompleted = false;
    private boolean sessionPersisted = false;
    private Instant sessionStartedAt;
    private long lastCompletedDurationMs = 0L;
    private List<String> currentMeaningOptions = List.of();

    private long loadGeneration = 0L;
    private long gradingGeneration = 0L;
    private long lastReplayNanos = 0L;
    private boolean lastReplayWasSlow = false;
    private boolean speakingNow = false;
    private boolean speakingSlowNow = false;
    private boolean playbackFailed = false;
    private boolean inSummaryStage = false;
    private boolean inSetupStage = false;
    private boolean inGatedStage = false;

    @FXML
    private StackPane listeningRootPane;
    @FXML
    private VBox listeningLoadingBox;
    @FXML
    private Label listeningLoadingLabel;

    @FXML
    private VBox listeningGatedPane;
    @FXML
    private StackPane listeningGatedIconHost;
    @FXML
    private Label listeningGatedTitleLabel;
    @FXML
    private Label listeningGatedDescriptionLabel;
    @FXML
    private Button listeningOpenSettingsButton;
    @FXML
    private Button listeningGatedBackButton;

    @FXML
    private VBox listeningSetupPane;
    @FXML
    private Label listeningSetupDeckTitleLabel;
    @FXML
    private Label listeningSetupModeBadge;
    @FXML
    private Label listeningSetupLangBadge;
    @FXML
    private Label listeningSetupLevelBadge;
    @FXML
    private Button listeningBackFromSetupButton;
    @FXML
    private ScrollPane listeningSetupScrollPane;
    @FXML
    private VBox listeningSetupCard;
    @FXML
    private Label listeningSetupTitleLabel;
    @FXML
    private Label listeningSetupSubtitleLabel;
    @FXML
    private Label listeningSetupAvailabilityLabel;
    @FXML
    private Label listeningSubModeLabel;
    @FXML
    private ToggleButton listeningSubModeDictationButton;
    @FXML
    private ToggleButton listeningSubModeMeaningButton;
    @FXML
    private Label listeningSubModeHintLabel;
    @FXML
    private Label listeningCountLabel;
    @FXML
    private ToggleButton listeningCount5Button;
    @FXML
    private ToggleButton listeningCount10Button;
    @FXML
    private ToggleButton listeningCount20Button;
    @FXML
    private ToggleButton listeningCountAllButton;
    @FXML
    private Label listeningScopeLabel;
    @FXML
    private ToggleButton listeningScopeAllButton;
    @FXML
    private ToggleButton listeningScopeStarredButton;
    @FXML
    private ToggleButton listeningScopeUnmasteredButton;
    @FXML
    private Label listeningSetupValidationLabel;
    @FXML
    private Button startListeningButton;

    @FXML
    private VBox listeningActivePane;
    @FXML
    private Label listeningActiveDeckTitleLabel;
    @FXML
    private Label listeningActiveSubModeBadge;
    @FXML
    private Label listeningActiveLangBadge;
    @FXML
    private Label listeningProgressLabel;
    @FXML
    private Label listeningScorePillLabel;
    @FXML
    private Button listeningExitButton;
    @FXML
    private ProgressBar listeningProgressBar;
    @FXML
    private ScrollPane listeningActiveScrollPane;
    @FXML
    private VBox listeningStageCard;
    @FXML
    private HBox listeningAudioHeroBox;
    @FXML
    private Button listeningReplayButton;
    @FXML
    private Button listeningSlowReplayButton;
    @FXML
    private HBox listeningTtsSpeedHost;
    @FXML
    private Label listeningSpeakingIndicatorLabel;
    @FXML
    private Label listeningAudioStatusLabel;
    @FXML
    private VBox listeningDictationSection;
    @FXML
    private Label listeningDictationCueLabel;
    @FXML
    private TextField listeningDictationInputField;
    @FXML
    private Button listeningSubmitDictationButton;
    @FXML
    private HBox listeningSkipRow;
    @FXML
    private Button listeningSkipButton;
    @FXML
    private VBox listeningMeaningSection;
    @FXML
    private Label listeningMeaningCueLabel;
    @FXML
    private GridPane listeningMeaningGrid;
    @FXML
    private Button listeningMeaningOption0;
    @FXML
    private Button listeningMeaningOption1;
    @FXML
    private Button listeningMeaningOption2;
    @FXML
    private Button listeningMeaningOption3;
    @FXML
    private VBox listeningFeedbackBox;
    @FXML
    private Label listeningFeedbackBadge;
    @FXML
    private Button listeningNextButton;
    @FXML
    private VBox listeningDiffSection;
    @FXML
    private Label listeningDiffHeadingLabel;
    @FXML
    private TextFlow listeningDiffTextFlow;
    @FXML
    private VBox listeningRevealBox;
    @FXML
    private Label listeningOriginalHeadingLabel;
    @FXML
    private Label listeningOriginalSentenceLabel;
    @FXML
    private Label listeningTranslationLabel;
    @FXML
    private Label listeningSourceCardLabel;
    @FXML
    private Label listeningShortcutFooterLabel;

    @FXML
    private VBox listeningSummaryPane;
    @FXML
    private ScrollPane listeningSummaryScrollPane;
    @FXML
    private VBox listeningSummaryCard;
    @FXML
    private Label listeningSummaryTitleLabel;
    @FXML
    private Label listeningSummarySubtitleLabel;
    @FXML
    private Label listeningSummaryScoreLabel;
    @FXML
    private Label listeningSummaryScoreCaptionLabel;
    @FXML
    private Label listeningSummaryPassedLabel;
    @FXML
    private Label listeningSummaryPassedCaptionLabel;
    @FXML
    private Label listeningSummaryDurationLabel;
    @FXML
    private Label listeningSummaryDurationCaptionLabel;
    @FXML
    private Label listeningSummaryNoteLabel;
    @FXML
    private Button listeningSummaryRetryMissedButton;
    @FXML
    private Button listeningSummaryPracticeAgainButton;
    @FXML
    private Button listeningSummaryBackButton;
    @FXML
    private Label listeningSummaryResultsHeadingLabel;
    @FXML
    private VBox listeningSummaryResultsBox;

    /**
     * Khởi tạo bộ điều khiển Luyện nghe câu với cấu hình mặc định.
     */
    public SentenceListeningController(
            PracticeSessionService practiceSessionService,
            DeckService deckService,
            AppSettingsService appSettingsService,
            TtsManager ttsManager,
            JapaneseTokenizerService japaneseTokenizerService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            Clock clock,
            Runnable onReturnToLauncher,
            Runnable onNavigateSettings
    ) {
        this(
                practiceSessionService,
                deckService,
                appSettingsService,
                ttsManager,
                japaneseTokenizerService,
                localizationManager,
                themeManager,
                backgroundTaskExecutor,
                clock,
                onReturnToLauncher,
                onNavigateSettings,
                new SentenceDictationGrader(),
                new Random(),
                DEFAULT_REPLAY_DEBOUNCE_MS
        );
    }

    /**
     * Khởi tạo bộ điều khiển Luyện nghe câu với bộ chấm, nguồn ngẫu nhiên và ngưỡng chống lặp tùy chỉnh
     * phục vụ kiểm thử tích hợp giao diện tất định.
     */
    public SentenceListeningController(
            PracticeSessionService practiceSessionService,
            DeckService deckService,
            AppSettingsService appSettingsService,
            TtsManager ttsManager,
            JapaneseTokenizerService japaneseTokenizerService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            Clock clock,
            Runnable onReturnToLauncher,
            Runnable onNavigateSettings,
            SentenceDictationGrader grader,
            Random random,
            long replayDebounceMs
    ) {
        this.practiceSessionService = Objects.requireNonNull(
                practiceSessionService, "practiceSessionService must not be null");
        this.deckService = Objects.requireNonNull(deckService, "deckService must not be null");
        this.appSettingsService = appSettingsService;
        this.ttsManager = ttsManager;
        this.japaneseTokenizerService = japaneseTokenizerService;
        this.localizationManager = Objects.requireNonNull(
                localizationManager, "localizationManager must not be null");
        this.themeManager = Objects.requireNonNull(themeManager, "themeManager must not be null");
        this.backgroundTaskExecutor = Objects.requireNonNull(
                backgroundTaskExecutor, "backgroundTaskExecutor must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.onReturnToLauncher = onReturnToLauncher;
        this.onNavigateSettings = onNavigateSettings;
        this.grader = grader == null ? new SentenceDictationGrader() : grader;
        this.random = random == null ? new Random() : random;
        this.replayDebounceMs = Math.max(0L, replayDebounceMs);
    }

    @FXML
    private void initialize() {
        meaningOptionButtons = new Button[] {
                listeningMeaningOption0,
                listeningMeaningOption1,
                listeningMeaningOption2,
                listeningMeaningOption3
        };
        configureIconsAndMotion();
        configureSetupToggles();
        installTtsSpeedSelector();

        SmoothScrollHelper.install(listeningSetupScrollPane);
        SmoothScrollHelper.install(listeningActiveScrollPane);
        SmoothScrollHelper.install(listeningSummaryScrollPane);

        // Hủy ngay phát âm đang chạy nếu khung giao diện bị tách khỏi Scene
        listeningRootPane.sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene == null) {
                cancelActivePlayback();
            }
        });

        refreshLocalization();
    }

    /**
     * Khởi chạy màn hình thiết lập Luyện nghe câu cho bộ thẻ được yêu cầu.
     * Mọi truy vấn bộ thẻ, danh sách câu ví dụ và kiểm tra giọng đọc TTS đều chạy ngoài luồng JavaFX.
     *
     * @param request yêu cầu khởi chạy từ bộ định tuyến hoặc màn hình Chi tiết bộ thẻ
     */
    public void initializeForLaunch(PracticeLaunchRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        cancelActivePlayback();
        long generation = ++loadGeneration;
        this.currentRequest = request;
        this.activeLanguage = request.learningLanguage();
        this.sessionActive = false;
        this.sessionCompleted = false;
        this.sessionPersisted = false;
        this.sessionResults.clear();
        this.sessionPrompts = List.of();
        this.currentIndex = 0;
        this.currentAnswered = false;
        this.gradingInProgress = false;
        this.singleDeckMissing = false;

        if (request.direction() == PromptDirection.AUDIO_TO_MEANING) {
            selectedSubMode = PromptDirection.AUDIO_TO_MEANING;
            listeningSubModeMeaningButton.setSelected(true);
        } else {
            selectedSubMode = PromptDirection.AUDIO_TO_SENTENCE;
            listeningSubModeDictationButton.setSelected(true);
        }

        if (request.scope() == CardScope.STARRED_ONLY) {
            selectedScope = CardScope.STARRED_ONLY;
            listeningScopeStarredButton.setSelected(true);
        } else if (request.scope() == CardScope.UNMASTERED_ONLY) {
            selectedScope = CardScope.UNMASTERED_ONLY;
            listeningScopeUnmasteredButton.setSelected(true);
        } else {
            selectedScope = CardScope.ALL_ACTIVE;
            listeningScopeAllButton.setSelected(true);
        }

        if (request.deckId() == null) {
            singleDeckMissing = true;
            voiceAvailable = false;
            showGatedStage();
            return;
        }

        showLoadingStage();
        long deckId = request.deckId();

        backgroundTaskExecutor.runAsync(() -> {
            Optional<Deck> deckOpt = deckService.getDeck(deckId);
            if (deckOpt.isEmpty()) {
                return null;
            }
            Deck deck = deckOpt.get();
            boolean hasVoice = false;
            if (ttsManager != null) {
                List<TtsVoice> voices = ttsManager.listActiveVoices(deck.targetLanguage());
                hasVoice = voices != null && !voices.isEmpty();
            }
            List<PracticeCard> allCards = practiceSessionService.loadPracticeCards(
                    deckId, deck.targetLanguage(), CardScope.ALL_ACTIVE, PracticeMode.LISTENING);
            List<PracticeCard> starred = practiceSessionService.loadPracticeCards(
                    deckId, deck.targetLanguage(), CardScope.STARRED_ONLY, PracticeMode.LISTENING);
            List<PracticeCard> unmastered = practiceSessionService.loadPracticeCards(
                    deckId, deck.targetLanguage(), CardScope.UNMASTERED_ONLY, PracticeMode.LISTENING);
            return new ListeningDeckLoadData(deck, hasVoice, allCards, starred, unmastered);
        }, data -> {
            if (generation != loadGeneration) {
                return;
            }
            if (data == null) {
                singleDeckMissing = true;
                voiceAvailable = false;
                showGatedStage();
                return;
            }
            this.currentDeck = data.deck();
            this.activeLanguage = data.deck().targetLanguage();
            this.voiceAvailable = data.voiceAvailable();
            this.allActiveCards = data.allActiveCards();
            this.starredCards = data.starredCards();
            this.unmasteredCards = data.unmasteredCards();
            this.allDeckExamples = collectAllRawExamples(this.allActiveCards);

            if (!this.voiceAvailable) {
                showGatedStage();
                return;
            }

            List<ListeningPrompt> anyDictationEligible = buildEligiblePrompts(this.allActiveCards, false);
            if (anyDictationEligible.isEmpty()) {
                showGatedStage();
                return;
            }

            if (ttsSpeedSelector != null) {
                ttsSpeedSelector.syncFromSettings();
            }
            showSetupStage();
        }, this::showError);
    }

    @Override
    public Node getRootNode() {
        return listeningRootPane;
    }

    @Override
    public boolean hasActiveSession() {
        return sessionActive && !sessionCompleted;
    }

    @Override
    public boolean confirmExitIfNeeded() {
        if (!sessionActive || sessionCompleted || sessionResults.isEmpty()) {
            return true;
        }
        return DialogHelper.showConfirmation(
                getWindow(),
                localizationManager.get("listening.exit.confirmTitle"),
                localizationManager.get(
                        "listening.exit.confirmMessage",
                        sessionResults.size(),
                        sessionPrompts.size()
                ),
                localizationManager,
                themeManager
        );
    }

    @Override
    public void finishAndCleanup() {
        cancelActivePlayback();
        loadGeneration++;
        gradingGeneration++;
        sessionActive = false;
        gradingInProgress = false;
    }

    @Override
    public boolean handleKeyEvent(KeyEvent event) {
        if (event == null || !sessionActive || sessionCompleted) {
            return false;
        }
        KeyCode code = event.getCode();
        if (code == KeyCode.ESCAPE) {
            event.consume();
            handleExitSession();
            return true;
        }
        if (code == KeyCode.R) {
            event.consume();
            if (event.isShiftDown()) {
                handleReplaySlow();
            } else {
                handleReplayNormal();
            }
            return true;
        }
        if (currentAnswered && (code == KeyCode.ENTER || code == KeyCode.SPACE)) {
            event.consume();
            handleNextSentence();
            return true;
        }
        if (!currentAnswered && selectedSubMode == PromptDirection.AUDIO_TO_MEANING) {
            int optionIndex = switch (code) {
                case DIGIT1, NUMPAD1 -> 0;
                case DIGIT2, NUMPAD2 -> 1;
                case DIGIT3, NUMPAD3 -> 2;
                case DIGIT4, NUMPAD4 -> 3;
                default -> -1;
            };
            if (optionIndex >= 0 && optionIndex < currentMeaningOptions.size()) {
                event.consume();
                selectMeaningOption(optionIndex);
                return true;
            }
        }
        return false;
    }

    @Override
    public void refreshLocalization() {
        if (listeningLoadingLabel != null) {
            listeningLoadingLabel.setText(localizationManager.get("listening.loading"));
        }
        if (listeningSetupModeBadge != null) {
            listeningSetupModeBadge.setText(localizationManager.get("listening.badge"));
        }
        if (listeningBackFromSetupButton != null) {
            listeningBackFromSetupButton.setText(localizationManager.get("listening.setup.back"));
        }
        if (listeningSetupTitleLabel != null) {
            listeningSetupTitleLabel.setText(localizationManager.get("listening.setup.title"));
        }
        if (listeningSetupSubtitleLabel != null) {
            listeningSetupSubtitleLabel.setText(localizationManager.get("listening.setup.subtitle"));
        }
        if (listeningSubModeLabel != null) {
            listeningSubModeLabel.setText(localizationManager.get("listening.setup.subModeLabel"));
        }
        if (listeningSubModeDictationButton != null) {
            listeningSubModeDictationButton.setText(localizationManager.get("listening.setup.subMode.dictation"));
        }
        if (listeningSubModeMeaningButton != null) {
            listeningSubModeMeaningButton.setText(localizationManager.get("listening.setup.subMode.meaning"));
        }
        if (listeningCountLabel != null) {
            listeningCountLabel.setText(localizationManager.get("listening.setup.countLabel"));
        }
        if (listeningScopeLabel != null) {
            listeningScopeLabel.setText(localizationManager.get("listening.setup.scopeLabel"));
        }
        if (listeningScopeAllButton != null) {
            listeningScopeAllButton.setText(localizationManager.get("listening.setup.scope.all"));
        }
        if (listeningScopeStarredButton != null) {
            listeningScopeStarredButton.setText(localizationManager.get("listening.setup.scope.starred"));
        }
        if (listeningScopeUnmasteredButton != null) {
            listeningScopeUnmasteredButton.setText(localizationManager.get("listening.setup.scope.unmastered"));
        }
        if (listeningExitButton != null) {
            listeningExitButton.setText(localizationManager.get("listening.active.exit"));
        }
        if (listeningReplayButton != null) {
            listeningReplayButton.setText(localizationManager.get("listening.active.replay"));
        }
        if (listeningSlowReplayButton != null) {
            listeningSlowReplayButton.setText(localizationManager.get("listening.active.slowReplay"));
        }
        if (listeningDictationInputField != null) {
            listeningDictationInputField.setPromptText(localizationManager.get("listening.dictation.placeholder"));
        }
        if (listeningSubmitDictationButton != null) {
            listeningSubmitDictationButton.setText(localizationManager.get(
                    gradingInProgress ? "listening.dictation.grading" : "listening.dictation.check"));
        }
        if (listeningSkipButton != null) {
            listeningSkipButton.setText(localizationManager.get("listening.dictation.skip"));
        }
        if (listeningMeaningCueLabel != null) {
            listeningMeaningCueLabel.setText(localizationManager.get("listening.meaning.cue"));
        }
        if (listeningDiffHeadingLabel != null) {
            listeningDiffHeadingLabel.setText(localizationManager.get("listening.feedback.diffHeading"));
        }
        if (listeningOriginalHeadingLabel != null) {
            listeningOriginalHeadingLabel.setText(localizationManager.get("listening.feedback.originalLabel"));
        }
        if (listeningGatedBackButton != null) {
            listeningGatedBackButton.setText(localizationManager.get("listening.empty.backButton"));
        }
        if (listeningOpenSettingsButton != null) {
            listeningOpenSettingsButton.setText(localizationManager.get("listening.tts.openSettingsLink"));
        }
        if (listeningSummaryTitleLabel != null) {
            listeningSummaryTitleLabel.setText(localizationManager.get("listening.summary.title"));
        }
        if (listeningSummaryScoreCaptionLabel != null) {
            listeningSummaryScoreCaptionLabel.setText(localizationManager.get("listening.summary.metricScore"));
        }
        if (listeningSummaryPassedCaptionLabel != null) {
            listeningSummaryPassedCaptionLabel.setText(localizationManager.get("listening.summary.metricPassed"));
        }
        if (listeningSummaryDurationCaptionLabel != null) {
            listeningSummaryDurationCaptionLabel.setText(localizationManager.get("listening.summary.metricDuration"));
        }
        if (listeningSummaryNoteLabel != null) {
            listeningSummaryNoteLabel.setText(localizationManager.get("listening.summary.noFsrsNote"));
        }
        if (listeningSummaryPracticeAgainButton != null) {
            listeningSummaryPracticeAgainButton.setText(localizationManager.get("listening.summary.practiceAgain"));
        }
        if (listeningSummaryBackButton != null) {
            listeningSummaryBackButton.setText(localizationManager.get("listening.summary.backToHub"));
        }

        if (inGatedStage) {
            updateGatedTexts();
        }
        if (inSetupStage) {
            updateSetupAvailabilityAndValidation();
        }
        if (sessionActive && !sessionCompleted) {
            updateActiveChromeTexts();
            updateSpeakingIndicator();
            if (currentAnswered && !sessionResults.isEmpty()) {
                renderFeedbackForResult(sessionResults.get(sessionResults.size() - 1));
            }
        }
        if (inSummaryStage) {
            renderSummaryContent();
        }
    }

    /**
     * Trả về phân chế độ đang chọn (AUDIO_TO_SENTENCE hoặc AUDIO_TO_MEANING).
     *
     * @return phân chế độ hiện hành
     */
    public PromptDirection getSelectedSubMode() {
        return selectedSubMode;
    }

    /**
     * Kiểm tra trạng thái giọng đọc TTS có sẵn sàng cho bộ thẻ hiện hành hay không.
     *
     * @return true nếu có ít nhất một giọng đọc khả dụng
     */
    public boolean isVoiceAvailable() {
        return voiceAvailable;
    }

    /**
     * Trả về bộ chọn tốc độ TTS gắn trên màn hình luyện nghe (phục vụ kiểm thử giao diện).
     *
     * @return thể hiện {@link TtsSpeedSelector} hoặc null nếu không có TtsManager
     */
    public TtsSpeedSelector getTtsSpeedSelector() {
        return ttsSpeedSelector;
    }

    /**
     * Trả về danh sách bất biến các câu hỏi đã nạp cho phiên luyện nghe hiện tại.
     *
     * @return danh sách câu hỏi luyện nghe
     */
    public List<ListeningPrompt> getSessionPrompts() {
        return sessionPrompts;
    }

    /**
     * Trả về câu hỏi hiện đang hiển thị (hoặc null nếu phiên chưa bắt đầu).
     *
     * @return câu hỏi hiện tại hoặc null
     */
    public ListeningPrompt getCurrentPrompt() {
        if (!sessionActive || currentIndex < 0 || currentIndex >= sessionPrompts.size()) {
            return null;
        }
        return sessionPrompts.get(currentIndex);
    }

    /**
     * Trả về danh sách kết quả từng câu đã chấm trong phiên hiện tại.
     *
     * @return danh sách bất biến kết quả từng câu
     */
    public List<SentenceResult> getSessionResults() {
        return List.copyOf(sessionResults);
    }

    /**
     * Kiểm tra phiên luyện nghe đã hoàn tất và hiển thị màn hình tổng kết hay chưa.
     *
     * @return true nếu đang ở màn hình tổng kết
     */
    public boolean isSessionCompleted() {
        return sessionCompleted;
    }

    /**
     * Kiểm tra bản ghi phiên luyện nghe đã được lưu thành công vào SQLite hay chưa.
     *
     * @return true nếu đã lưu practice_sessions
     */
    public boolean isSessionPersisted() {
        return sessionPersisted;
    }

    @FXML
    private void handleOpenTtsSettings() {
        cancelActivePlayback();
        if (onNavigateSettings != null) {
            onNavigateSettings.run();
        }
    }

    @FXML
    private void handleExitSession() {
        if (!confirmExitIfNeeded()) {
            return;
        }
        finishAndCleanup();
        if (onReturnToLauncher != null) {
            onReturnToLauncher.run();
        }
    }

    @FXML
    private void handleStartSession() {
        if (!voiceAvailable || currentDeck == null) {
            showGatedStage();
            return;
        }
        boolean requireTranslation = selectedSubMode == PromptDirection.AUDIO_TO_MEANING;
        List<ListeningPrompt> eligible = buildEligiblePrompts(getScopedCards(), requireTranslation);
        if (eligible.isEmpty()) {
            updateSetupAvailabilityAndValidation();
            return;
        }
        if (requireTranslation && countDistinctPromptTranslations(eligible) < 2) {
            updateSetupAvailabilityAndValidation();
            return;
        }

        List<ListeningPrompt> shuffled = new ArrayList<>(eligible);
        Collections.shuffle(shuffled, random);
        int limit = selectedQuestionCount == COUNT_ALL
                ? shuffled.size()
                : Math.min(selectedQuestionCount, shuffled.size());
        beginActiveRound(List.copyOf(shuffled.subList(0, limit)));
    }

    @FXML
    public void handleReplayNormal() {
        if (!sessionActive || sessionCompleted) {
            return;
        }
        ListeningPrompt prompt = getCurrentPrompt();
        if (prompt == null) {
            return;
        }
        double normalRate = ttsSpeedSelector != null && ttsSpeedSelector.getValue() != null
                ? ttsSpeedSelector.getValue()
                : (ttsManager != null ? ttsManager.getSpeechRate() : 1.0);
        triggerDebouncedPlayback(prompt.sentence(), normalRate, false);
    }

    @FXML
    public void handleReplaySlow() {
        if (!sessionActive || sessionCompleted) {
            return;
        }
        ListeningPrompt prompt = getCurrentPrompt();
        if (prompt == null) {
            return;
        }
        triggerDebouncedPlayback(prompt.sentence(), SLOW_REPLAY_RATE, true);
    }

    @FXML
    public void handleSubmitDictation() {
        if (!sessionActive || sessionCompleted || selectedSubMode != PromptDirection.AUDIO_TO_SENTENCE) {
            return;
        }
        if (currentAnswered) {
            handleNextSentence();
            return;
        }
        if (gradingInProgress) {
            return;
        }
        ListeningPrompt prompt = getCurrentPrompt();
        if (prompt == null) {
            return;
        }
        String rawInput = listeningDictationInputField.getText() == null
                ? ""
                : listeningDictationInputField.getText().trim();
        gradeDictationAsync(prompt, rawInput, false);
    }

    @FXML
    private void handleSkipDictation() {
        if (!sessionActive || sessionCompleted || currentAnswered || gradingInProgress) {
            return;
        }
        ListeningPrompt prompt = getCurrentPrompt();
        if (prompt == null) {
            return;
        }
        gradeDictationAsync(prompt, "", true);
    }

    @FXML
    private void handleMeaningOption0() {
        selectMeaningOption(0);
    }

    @FXML
    private void handleMeaningOption1() {
        selectMeaningOption(1);
    }

    @FXML
    private void handleMeaningOption2() {
        selectMeaningOption(2);
    }

    @FXML
    private void handleMeaningOption3() {
        selectMeaningOption(3);
    }

    @FXML
    public void handleNextSentence() {
        if (!sessionActive || !currentAnswered) {
            return;
        }
        cancelActivePlayback();
        if (currentIndex + 1 >= sessionPrompts.size()) {
            completeSessionAndShowSummary();
            return;
        }
        currentIndex++;
        presentCurrentSentence();
    }

    @FXML
    private void handleRetryMissed() {
        List<ListeningPrompt> missed = new ArrayList<>();
        for (SentenceResult result : sessionResults) {
            if (!result.passed()) {
                missed.add(result.prompt());
            }
        }
        if (missed.isEmpty()) {
            showSetupStage();
            return;
        }
        Collections.shuffle(missed, random);
        beginActiveRound(List.copyOf(missed));
    }

    @FXML
    private void handlePracticeAgain() {
        cancelActivePlayback();
        sessionActive = false;
        sessionCompleted = false;
        showSetupStage();
    }

    private void beginActiveRound(List<ListeningPrompt> prompts) {
        cancelActivePlayback();
        this.sessionPrompts = prompts;
        this.sessionResults.clear();
        this.currentIndex = 0;
        this.currentAnswered = false;
        this.gradingInProgress = false;
        this.sessionActive = true;
        this.sessionCompleted = false;
        this.sessionPersisted = false;
        this.sessionStartedAt = clock.instant();
        this.lastCompletedDurationMs = 0L;
        this.lastReplayNanos = 0L;

        showActiveStage();
        presentCurrentSentence();
    }

    private void presentCurrentSentence() {
        ListeningPrompt prompt = getCurrentPrompt();
        if (prompt == null) {
            return;
        }
        currentAnswered = false;
        gradingInProgress = false;
        playbackFailed = false;
        listeningAudioStatusLabel.setVisible(false);
        listeningAudioStatusLabel.setManaged(false);
        listeningFeedbackBox.setVisible(false);
        listeningFeedbackBox.setManaged(false);
        listeningFeedbackBox.getStyleClass().removeAll(
                "listening-feedback-box-passed", "listening-feedback-box-failed");

        boolean isDictation = selectedSubMode == PromptDirection.AUDIO_TO_SENTENCE;
        listeningDictationSection.setVisible(isDictation);
        listeningDictationSection.setManaged(isDictation);
        listeningMeaningSection.setVisible(!isDictation);
        listeningMeaningSection.setManaged(!isDictation);

        if (isDictation) {
            listeningDictationInputField.clear();
            listeningDictationInputField.setDisable(false);
            listeningSubmitDictationButton.setDisable(false);
            listeningSkipButton.setDisable(false);
            setPaneVisible(listeningSkipRow, true);
            listeningDictationInputField.requestFocus();
        } else {
            PracticeExample targetExample = new PracticeExample(prompt.sentence(), prompt.translation());
            currentMeaningOptions = grader.buildMeaningOptions(targetExample, allDeckExamples, random);
            for (int i = 0; i < meaningOptionButtons.length; i++) {
                Button btn = meaningOptionButtons[i];
                btn.getStyleClass().removeAll("listening-option-correct", "listening-option-incorrect");
                if (i < currentMeaningOptions.size()) {
                    btn.setText((i + 1) + ". " + currentMeaningOptions.get(i));
                    btn.setDisable(false);
                    btn.setVisible(true);
                    btn.setManaged(true);
                } else {
                    btn.setText("");
                    btn.setDisable(true);
                    btn.setVisible(false);
                    btn.setManaged(false);
                }
            }
            listeningStageCard.requestFocus();
        }

        updateActiveChromeTexts();
        double normalRate = ttsSpeedSelector != null && ttsSpeedSelector.getValue() != null
                ? ttsSpeedSelector.getValue()
                : (ttsManager != null ? ttsManager.getSpeechRate() : 1.0);
        // Tự động phát câu mới ngay khi chuyển câu mà không bị chặn bởi debounce của câu trước
        lastReplayNanos = 0L;
        startPlayback(prompt.sentence(), normalRate, false);
        if (ttsManager != null) {
            ttsManager.prefetchAsync(prompt.sentence(), activeLanguage, SLOW_REPLAY_RATE);
        }
    }

    private void gradeDictationAsync(ListeningPrompt prompt, String userInput, boolean skipped) {
        gradingInProgress = true;
        long gen = ++gradingGeneration;
        listeningDictationInputField.setDisable(true);
        listeningSubmitDictationButton.setDisable(true);
        listeningSkipButton.setDisable(true);
        listeningSubmitDictationButton.setText(localizationManager.get("listening.dictation.grading"));

        TargetLanguage lang = activeLanguage;
        backgroundTaskExecutor.runAsync(() -> {
            if (lang == TargetLanguage.EN) {
                return grader.gradeEnglish(prompt.sentence(), userInput);
            }
            // Tiếng Nhật: trích xuất cách đọc Kana bằng Kuromoji trên luồng nền rồi chấm thuần miền
            List<ReadingSpan> expectedSpans = extractJapaneseReadingSpans(prompt.sentence());
            String userKana = extractJapaneseKanaReading(userInput);
            if (expectedSpans.isEmpty()) {
                return grader.gradeJapanese(prompt.sentence(), prompt.sentence(), userInput, userKana);
            }
            return grader.gradeJapaneseWithSpans(prompt.sentence(), expectedSpans, userInput, userKana);
        }, grade -> {
            if (gen != gradingGeneration || !sessionActive || sessionCompleted) {
                return;
            }
            gradingInProgress = false;
            currentAnswered = true;
            setPaneVisible(listeningSkipRow, false);
            listeningSubmitDictationButton.setText(localizationManager.get("listening.dictation.check"));

            boolean passed = !skipped && grade.passed();
            SentenceResult result = new SentenceResult(
                    prompt,
                    userInput,
                    passed,
                    skipped ? 0.0 : grade.similarity(),
                    grade.diffSegments(),
                    skipped
            );
            sessionResults.add(result);
            updateActiveChromeTexts();
            renderFeedbackForResult(result);
            prefetchNextPromptIfPresent();
            listeningNextButton.requestFocus();
        }, error -> {
            if (gen != gradingGeneration) {
                return;
            }
            gradingInProgress = false;
            listeningDictationInputField.setDisable(false);
            listeningSubmitDictationButton.setDisable(false);
            listeningSkipButton.setDisable(false);
            listeningSubmitDictationButton.setText(localizationManager.get("listening.dictation.check"));
            showError(error);
        });
    }

    private void selectMeaningOption(int optionIndex) {
        if (!sessionActive || sessionCompleted || currentAnswered
                || selectedSubMode != PromptDirection.AUDIO_TO_MEANING
                || optionIndex < 0 || optionIndex >= currentMeaningOptions.size()) {
            return;
        }
        ListeningPrompt prompt = getCurrentPrompt();
        if (prompt == null) {
            return;
        }
        String chosen = currentMeaningOptions.get(optionIndex);
        boolean correct = prompt.translation().trim().equalsIgnoreCase(chosen.trim());
        currentAnswered = true;

        for (int i = 0; i < currentMeaningOptions.size() && i < meaningOptionButtons.length; i++) {
            Button btn = meaningOptionButtons[i];
            btn.setDisable(true);
            String optText = currentMeaningOptions.get(i);
            if (prompt.translation().trim().equalsIgnoreCase(optText.trim())) {
                btn.getStyleClass().add("listening-option-correct");
            } else if (i == optionIndex && !correct) {
                btn.getStyleClass().add("listening-option-incorrect");
            }
        }

        SentenceResult result = new SentenceResult(
                prompt,
                chosen,
                correct,
                correct ? 1.0 : 0.0,
                List.of(),
                false
        );
        sessionResults.add(result);
        updateActiveChromeTexts();
        renderFeedbackForResult(result);
        prefetchNextPromptIfPresent();
        listeningNextButton.requestFocus();
    }

    private void prefetchNextPromptIfPresent() {
        if (ttsManager == null || currentIndex + 1 >= sessionPrompts.size()) {
            return;
        }
        ListeningPrompt nextPrompt = sessionPrompts.get(currentIndex + 1);
        if (ttsSpeedSelector != null && ttsSpeedSelector.getValue() != null) {
            ttsManager.prefetchAsync(nextPrompt.sentence(), activeLanguage, ttsSpeedSelector.getValue());
        } else {
            ttsManager.prefetchAsync(nextPrompt.sentence(), activeLanguage);
        }
    }

    private void renderFeedbackForResult(SentenceResult result) {
        listeningFeedbackBox.setVisible(true);
        listeningFeedbackBox.setManaged(true);
        listeningFeedbackBox.getStyleClass().removeAll(
                "listening-feedback-box-passed", "listening-feedback-box-failed");
        listeningFeedbackBox.getStyleClass().add(
                result.passed() ? "listening-feedback-box-passed" : "listening-feedback-box-failed");

        listeningFeedbackBadge.getStyleClass().removeAll(
                "test-mode-status-correct", "test-mode-status-incorrect");
        listeningFeedbackBadge.getStyleClass().add(
                result.passed() ? "test-mode-status-correct" : "test-mode-status-incorrect");

        boolean isDictation = selectedSubMode == PromptDirection.AUDIO_TO_SENTENCE;
        if (isDictation) {
            int pct = (int) Math.round(result.similarity() * 100.0);
            listeningFeedbackBadge.setText(localizationManager.get(
                    result.passed() ? "listening.feedback.passed" : "listening.feedback.failed", pct));
        } else {
            listeningFeedbackBadge.setText(localizationManager.get(
                    result.passed()
                            ? "listening.feedback.meaningCorrect"
                            : "listening.feedback.meaningIncorrect"));
        }

        boolean isLast = currentIndex + 1 >= sessionPrompts.size();
        listeningNextButton.setText(localizationManager.get(
                isLast ? "listening.feedback.finish" : "listening.feedback.next"));

        // Hiển thị đối chiếu màu cho phân chế độ Nghe chép câu
        boolean showDiff = isDictation && !result.diffSegments().isEmpty();
        listeningDiffSection.setVisible(showDiff);
        listeningDiffSection.setManaged(showDiff);
        listeningDiffTextFlow.getChildren().clear();
        if (showDiff) {
            boolean addSpaceBetweenWords = activeLanguage == TargetLanguage.EN;
            List<DiffSegment> segments = result.diffSegments();
            for (int i = 0; i < segments.size(); i++) {
                DiffSegment segment = segments.get(i);
                if (addSpaceBetweenWords && i > 0) {
                    Text space = new Text(" ");
                    space.getStyleClass().add("listening-diff-match");
                    listeningDiffTextFlow.getChildren().add(space);
                }
                Text node = new Text(segment.text());
                String styleClass = switch (segment.status()) {
                    case MATCH -> "listening-diff-match";
                    case MISSING -> "listening-diff-missing";
                    case EXTRA -> "listening-diff-extra";
                };
                node.getStyleClass().add(styleClass);
                listeningDiffTextFlow.getChildren().add(node);
            }
        }

        listeningOriginalSentenceLabel.setText(result.prompt().sentence());
        boolean hasTranslation = !result.prompt().translation().isBlank();
        listeningTranslationLabel.setText(hasTranslation
                ? localizationManager.get("listening.feedback.translationLabel") + " " + result.prompt().translation()
                : "");
        listeningTranslationLabel.setVisible(hasTranslation);
        listeningTranslationLabel.setManaged(hasTranslation);

        boolean hasCardContext = !result.prompt().cardTerm().isBlank();
        listeningSourceCardLabel.setText(hasCardContext
                ? localizationManager.get(
                        "listening.feedback.sourceCard",
                        result.prompt().cardTerm(),
                        result.prompt().cardMeaning())
                : "");
        listeningSourceCardLabel.setVisible(hasCardContext);
        listeningSourceCardLabel.setManaged(hasCardContext);
    }

    private void completeSessionAndShowSummary() {
        cancelActivePlayback();
        sessionActive = false;
        sessionCompleted = true;
        Instant completedAt = clock.instant();
        Instant startedAt = sessionStartedAt == null ? completedAt : sessionStartedAt;
        if (completedAt.isBefore(startedAt)) {
            completedAt = startedAt;
        }
        lastCompletedDurationMs = Math.max(0L, Duration.between(startedAt, completedAt).toMillis());

        int total = sessionResults.size();
        int passed = (int) sessionResults.stream().filter(SentenceResult::passed).count();
        double scorePercent = total == 0 ? 0.0 : Math.round((passed * 1000.0) / total) / 10.0;

        showSummaryStage();

        if (currentDeck != null && currentDeck.id() != null && total > 0) {
            PracticeSession practiceSession = new PracticeSession(
                    null,
                    currentDeck.id(),
                    activeLanguage,
                    PracticeSession.MODE_LISTENING,
                    selectedScope.name(),
                    selectedSubMode.name(),
                    total,
                    passed,
                    Math.max(0.0, Math.min(100.0, scorePercent)),
                    lastCompletedDurationMs,
                    startedAt,
                    completedAt
            );
            // Lưu lịch sử phiên luyện nghe vào practice_sessions ngoài luồng JavaFX (tuyệt đối không ghi FSRS-6)
            backgroundTaskExecutor.runAsync(
                    () -> practiceSessionService.savePracticeSession(practiceSession),
                    saved -> sessionPersisted = true,
                    this::showError
            );
        }
    }

    private void renderSummaryContent() {
        int total = sessionResults.size();
        int passed = (int) sessionResults.stream().filter(SentenceResult::passed).count();
        int missedCount = total - passed;
        int pct = total == 0 ? 0 : (int) Math.round((passed * 100.0) / total);

        String subModeLabel = localizationManager.get(
                selectedSubMode == PromptDirection.AUDIO_TO_MEANING
                        ? "listening.setup.subMode.meaning"
                        : "listening.setup.subMode.dictation");
        String deckName = currentDeck == null ? "" : currentDeck.title();
        listeningSummarySubtitleLabel.setText(
                localizationManager.get("listening.summary.subtitle", deckName, subModeLabel));

        listeningSummaryScoreLabel.setText(pct + "%");
        listeningSummaryPassedLabel.setText(passed + " / " + total);
        listeningSummaryDurationLabel.setText(formatDuration(lastCompletedDurationMs));

        boolean hasMissed = missedCount > 0;
        listeningSummaryRetryMissedButton.setVisible(hasMissed);
        listeningSummaryRetryMissedButton.setManaged(hasMissed);
        if (hasMissed) {
            listeningSummaryRetryMissedButton.setText(
                    localizationManager.get("listening.summary.retryMissed", missedCount));
        }

        listeningSummaryResultsHeadingLabel.setText(
                localizationManager.get("listening.summary.resultsHeading", total));
        listeningSummaryResultsBox.getChildren().clear();

        for (int i = 0; i < sessionResults.size(); i++) {
            SentenceResult item = sessionResults.get(i);
            listeningSummaryResultsBox.getChildren().add(createSummaryItemCard(i + 1, item));
        }
    }

    private VBox createSummaryItemCard(int index, SentenceResult item) {
        Label indexLabel = new Label("#" + index);
        indexLabel.getStyleClass().addAll("badge", "badge-accent");
        indexLabel.setMinWidth(Region.USE_PREF_SIZE);

        Label statusBadge = new Label();
        statusBadge.getStyleClass().add("badge");
        statusBadge.getStyleClass().add(
                item.passed() ? "test-mode-status-correct" : "test-mode-status-incorrect");
        statusBadge.setMinWidth(Region.USE_PREF_SIZE);
        if (selectedSubMode == PromptDirection.AUDIO_TO_SENTENCE) {
            int pct = (int) Math.round(item.similarity() * 100.0);
            statusBadge.setText(localizationManager.get(
                    item.passed() ? "listening.feedback.passed" : "listening.feedback.failed", pct));
        } else {
            statusBadge.setText(localizationManager.get(
                    item.passed()
                            ? "listening.feedback.meaningCorrect"
                            : "listening.feedback.meaningIncorrect"));
        }

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button replayBtn = new Button();
        replayBtn.getStyleClass().addAll("secondary-button", "test-mode-audio-button");
        replayBtn.setGraphic(VectorIconHelper.createIcon(Icon.SPEAKER, 13.0));
        replayBtn.setTooltip(new Tooltip(localizationManager.get("listening.summary.replayTooltip")));
        replayBtn.setFocusTraversable(false);
        replayBtn.setOnAction(event -> {
            double rate = ttsSpeedSelector != null && ttsSpeedSelector.getValue() != null
                    ? ttsSpeedSelector.getValue()
                    : 1.0;
            startPlayback(item.prompt().sentence(), rate, false);
        });

        HBox topRow = new HBox(8, indexLabel, statusBadge, spacer, replayBtn);
        topRow.setAlignment(Pos.CENTER_LEFT);

        Label sentenceLabel = new Label(item.prompt().sentence());
        sentenceLabel.getStyleClass().add("listening-original-sentence");
        sentenceLabel.setWrapText(true);

        VBox card = new VBox(6, topRow, sentenceLabel);
        card.getStyleClass().add("listening-summary-item-card");
        card.getStyleClass().add(
                item.passed() ? "listening-summary-item-passed" : "listening-summary-item-failed");

        if (!item.prompt().translation().isBlank()) {
            Label transLabel = new Label(item.prompt().translation());
            transLabel.getStyleClass().add("listening-translation-text");
            transLabel.setWrapText(true);
            card.getChildren().add(transLabel);
        }

        if (!item.passed() || !item.userAnswer().isBlank()) {
            String answerDisplay = item.skipped() || item.userAnswer().isBlank()
                    ? localizationManager.get("listening.summary.skippedAnswer")
                    : item.userAnswer();
            Label answerLabel = new Label(
                    localizationManager.get("listening.summary.yourAnswer", answerDisplay));
            answerLabel.getStyleClass().add(
                    item.passed() ? "test-mode-answer-correct" : "test-mode-answer-incorrect");
            answerLabel.setWrapText(true);
            card.getChildren().add(answerLabel);
        }

        return card;
    }

    private void triggerDebouncedPlayback(String sentence, double rate, boolean slow) {
        long nowNanos = System.nanoTime();
        long elapsedMs = (nowNanos - lastReplayNanos) / 1_000_000L;
        if (lastReplayNanos > 0L && slow == lastReplayWasSlow && elapsedMs < replayDebounceMs) {
            return;
        }
        lastReplayNanos = nowNanos;
        lastReplayWasSlow = slow;
        startPlayback(sentence, rate, slow);
    }

    private void startPlayback(String sentence, double rate, boolean slow) {
        if (ttsManager == null || sentence == null || sentence.isBlank()) {
            return;
        }
        long gen = playbackGeneration.incrementAndGet();
        speakingNow = true;
        speakingSlowNow = slow;
        playbackFailed = false;
        updateSpeakingIndicator();
        listeningAudioStatusLabel.setVisible(false);
        listeningAudioStatusLabel.setManaged(false);

        TargetLanguage language = activeLanguage;
        backgroundTaskExecutor.runAsync(() -> {
            if (gen != playbackGeneration.get()) {
                return null;
            }
            ttsManager.stop();
            if (gen != playbackGeneration.get()) {
                return null;
            }
            return ttsManager.speak(sentence, language, rate);
        }, result -> {
            if (gen != playbackGeneration.get()) {
                return;
            }
            speakingNow = false;
            speakingSlowNow = false;
            updateSpeakingIndicator();
            if (result != null && !result.succeeded() && !result.cancelled()) {
                playbackFailed = true;
                listeningAudioStatusLabel.setText(localizationManager.get("listening.active.playbackFailed"));
                listeningAudioStatusLabel.setVisible(true);
                listeningAudioStatusLabel.setManaged(true);
            }
        }, error -> {
            if (gen != playbackGeneration.get()) {
                return;
            }
            speakingNow = false;
            speakingSlowNow = false;
            updateSpeakingIndicator();
            playbackFailed = true;
            listeningAudioStatusLabel.setText(localizationManager.get("listening.active.playbackFailed"));
            listeningAudioStatusLabel.setVisible(true);
            listeningAudioStatusLabel.setManaged(true);
        });
    }

    private void cancelActivePlayback() {
        playbackGeneration.incrementAndGet();
        speakingNow = false;
        speakingSlowNow = false;
        updateSpeakingIndicator();
        if (ttsManager != null) {
            backgroundTaskExecutor.runAsync(() -> {
                ttsManager.stop();
                return null;
            }, ignored -> {
            }, ignored -> {
            });
        }
    }

    private void updateSpeakingIndicator() {
        if (listeningSpeakingIndicatorLabel == null) {
            return;
        }
        listeningSpeakingIndicatorLabel.setVisible(speakingNow);
        listeningSpeakingIndicatorLabel.setManaged(speakingNow);
        if (speakingNow) {
            listeningSpeakingIndicatorLabel.setText(localizationManager.get(
                    speakingSlowNow ? "listening.active.playingSlow" : "listening.active.playing"));
        }
    }

    private List<ReadingSpan> extractJapaneseReadingSpans(String sentence) {
        if (sentence == null || sentence.isBlank() || japaneseTokenizerService == null) {
            return List.of();
        }
        List<JapaneseToken> tokens = japaneseTokenizerService.tokenize(sentence);
        List<ReadingSpan> spans = new ArrayList<>(tokens.size());
        for (JapaneseToken token : tokens) {
            if (token.isPunctuationOrWhitespace()) {
                spans.add(new ReadingSpan(token.surface(), ""));
            } else if (token.readingHiragana() != null && !token.readingHiragana().isBlank()) {
                spans.add(new ReadingSpan(token.surface(), token.readingHiragana()));
            } else {
                spans.add(new ReadingSpan(token.surface(), KanaConverter.katakanaToHiragana(token.surface())));
            }
        }
        return spans;
    }

    private String extractJapaneseKanaReading(String userInput) {
        if (userInput == null || userInput.isBlank()) {
            return "";
        }
        String normalizedInput = Normalizer.normalize(userInput.trim(), Normalizer.Form.NFKC);
        if (japaneseTokenizerService == null) {
            return KanaConverter.katakanaToHiragana(normalizedInput);
        }
        List<JapaneseToken> tokens = japaneseTokenizerService.tokenize(normalizedInput);
        StringBuilder builder = new StringBuilder();
        for (JapaneseToken token : tokens) {
            if (token.isPunctuationOrWhitespace()) {
                continue;
            }
            if (token.readingHiragana() != null && !token.readingHiragana().isBlank()) {
                builder.append(token.readingHiragana());
            } else {
                builder.append(KanaConverter.katakanaToHiragana(token.surface()));
            }
        }
        return builder.toString();
    }

    private List<PracticeCard> getScopedCards() {
        return switch (selectedScope) {
            case STARRED_ONLY -> starredCards;
            case UNMASTERED_ONLY -> unmasteredCards;
            case ALL_ACTIVE, FSRS_DUE -> allActiveCards;
        };
    }

    private List<ListeningPrompt> buildEligiblePrompts(List<PracticeCard> cards, boolean requireTranslation) {
        if (cards == null || cards.isEmpty()) {
            return List.of();
        }
        Set<String> seenSentences = new HashSet<>();
        List<ListeningPrompt> result = new ArrayList<>();
        for (PracticeCard card : cards) {
            if (card == null || card.examples().isEmpty()) {
                continue;
            }
            for (PracticeExample example : card.examples()) {
                if (example == null || !example.hasSentence()) {
                    continue;
                }
                if (!SentenceDictationGrader.isEligibleSentence(example.sentence(), activeLanguage)) {
                    continue;
                }
                if (requireTranslation && example.translation().isBlank()) {
                    continue;
                }
                String dedupKey = Normalizer.normalize(example.sentence().trim(), Normalizer.Form.NFC)
                        .toLowerCase(Locale.ROOT);
                if (seenSentences.add(dedupKey)) {
                    result.add(new ListeningPrompt(
                            card.cardId(),
                            card.term(),
                            card.meaning(),
                            example.sentence(),
                            example.translation()
                    ));
                }
            }
        }
        return List.copyOf(result);
    }

    private static List<PracticeExample> collectAllRawExamples(List<PracticeCard> cards) {
        if (cards == null || cards.isEmpty()) {
            return List.of();
        }
        List<PracticeExample> all = new ArrayList<>();
        for (PracticeCard card : cards) {
            if (card != null && !card.examples().isEmpty()) {
                all.addAll(card.examples());
            }
        }
        return List.copyOf(all);
    }

    private static int countRawExamples(List<PracticeCard> cards) {
        if (cards == null || cards.isEmpty()) {
            return 0;
        }
        int total = 0;
        for (PracticeCard card : cards) {
            if (card != null) {
                total += card.examples().size();
            }
        }
        return total;
    }

    private static int countDistinctPromptTranslations(List<ListeningPrompt> prompts) {
        List<PracticeExample> examples = new ArrayList<>(prompts.size());
        for (ListeningPrompt prompt : prompts) {
            examples.add(new PracticeExample(prompt.sentence(), prompt.translation()));
        }
        return SentenceDictationGrader.countDistinctTranslations(examples);
    }

    private void configureSetupToggles() {
        listeningSubModeDictationButton.setToggleGroup(subModeGroup);
        listeningSubModeMeaningButton.setToggleGroup(subModeGroup);
        listeningSubModeDictationButton.setUserData(PromptDirection.AUDIO_TO_SENTENCE);
        listeningSubModeMeaningButton.setUserData(PromptDirection.AUDIO_TO_MEANING);
        subModeGroup.selectedToggleProperty().addListener((obs, oldToggle, newToggle) -> {
            if (newToggle == null) {
                if (oldToggle != null) {
                    oldToggle.setSelected(true);
                }
                return;
            }
            selectedSubMode = (PromptDirection) newToggle.getUserData();
            updateSetupAvailabilityAndValidation();
        });

        listeningCount5Button.setToggleGroup(countGroup);
        listeningCount10Button.setToggleGroup(countGroup);
        listeningCount20Button.setToggleGroup(countGroup);
        listeningCountAllButton.setToggleGroup(countGroup);
        listeningCount5Button.setUserData(5);
        listeningCount10Button.setUserData(10);
        listeningCount20Button.setUserData(20);
        listeningCountAllButton.setUserData(COUNT_ALL);
        countGroup.selectedToggleProperty().addListener((obs, oldToggle, newToggle) -> {
            if (newToggle == null) {
                if (oldToggle != null) {
                    oldToggle.setSelected(true);
                }
                return;
            }
            selectedQuestionCount = (Integer) newToggle.getUserData();
            updateSetupAvailabilityAndValidation();
        });

        listeningScopeAllButton.setToggleGroup(scopeGroup);
        listeningScopeStarredButton.setToggleGroup(scopeGroup);
        listeningScopeUnmasteredButton.setToggleGroup(scopeGroup);
        listeningScopeAllButton.setUserData(CardScope.ALL_ACTIVE);
        listeningScopeStarredButton.setUserData(CardScope.STARRED_ONLY);
        listeningScopeUnmasteredButton.setUserData(CardScope.UNMASTERED_ONLY);
        scopeGroup.selectedToggleProperty().addListener((obs, oldToggle, newToggle) -> {
            if (newToggle == null) {
                if (oldToggle != null) {
                    oldToggle.setSelected(true);
                }
                return;
            }
            selectedScope = (CardScope) newToggle.getUserData();
            updateSetupAvailabilityAndValidation();
        });
    }

    private void installTtsSpeedSelector() {
        if (ttsManager == null || listeningTtsSpeedHost == null) {
            return;
        }
        ttsSpeedSelector = new TtsSpeedSelector(ttsManager, localizationManager, backgroundTaskExecutor);
        ttsSpeedSelector.setId("listeningTtsSpeedSelector");
        listeningTtsSpeedHost.getChildren().setAll(ttsSpeedSelector);
    }

    private void configureIconsAndMotion() {
        listeningGatedIconHost.getChildren().setAll(
                VectorIconHelper.createKpiIconBadge(Icon.SPEAKER, "kpi-icon-sakura", "vector-icon-sakura"));
        listeningBackFromSetupButton.setGraphic(VectorIconHelper.createIcon(Icon.CHEVRON_LEFT, 14.0));
        listeningExitButton.setGraphic(VectorIconHelper.createIcon(Icon.EXIT, 14.0));
        listeningReplayButton.setGraphic(VectorIconHelper.createIcon(Icon.SPEAKER, 14.0, "vector-icon-white"));
        listeningSlowReplayButton.setGraphic(VectorIconHelper.createIcon(Icon.CLOCK, 14.0));
        startListeningButton.setGraphic(VectorIconHelper.createIcon(Icon.PLAY_SOLID, 13.0, "vector-icon-solid-white"));
        listeningOpenSettingsButton.setGraphic(VectorIconHelper.createIcon(Icon.SETTINGS, 14.0, "vector-icon-white"));

        MotionHelper.installTactileFeedback(startListeningButton);
        MotionHelper.installTactileFeedback(listeningReplayButton);
        MotionHelper.installTactileFeedback(listeningSlowReplayButton);
        MotionHelper.installTactileFeedback(listeningSubmitDictationButton);
        MotionHelper.installTactileFeedback(listeningNextButton);
    }

    private void updateSetupAvailabilityAndValidation() {
        if (currentDeck != null) {
            listeningSetupDeckTitleLabel.setText(currentDeck.title());
            listeningSetupLangBadge.setText(activeLanguage.name());
            listeningSetupLevelBadge.setText(currentDeck.level().code());
        }

        boolean requireTranslation = selectedSubMode == PromptDirection.AUDIO_TO_MEANING;
        List<PracticeCard> scopedCards = getScopedCards();
        int rawCount = countRawExamples(scopedCards);
        List<ListeningPrompt> eligible = buildEligiblePrompts(scopedCards, requireTranslation);
        int eligibleCount = eligible.size();
        int skippedCount = Math.max(0, rawCount - eligibleCount);

        listeningCountAllButton.setText(localizationManager.get("listening.setup.countAll", eligibleCount));

        if (eligibleCount > 0) {
            listeningSetupAvailabilityLabel.setText(
                    localizationManager.get("listening.setup.availability", eligibleCount, skippedCount));
        } else {
            listeningSetupAvailabilityLabel.setText(localizationManager.get("listening.setup.availabilityNone"));
        }

        if (requireTranslation) {
            listeningSubModeHintLabel.setText(localizationManager.get("listening.setup.subModeHint.meaning"));
        } else {
            listeningSubModeHintLabel.setText(localizationManager.get(
                    activeLanguage == TargetLanguage.JA
                            ? "listening.setup.subModeHint.dictation.ja"
                            : "listening.setup.subModeHint.dictation.en"));
        }

        String validationError = null;
        if (eligibleCount == 0) {
            validationError = localizationManager.get("listening.setup.validation.noSentences");
        } else if (requireTranslation && countDistinctPromptTranslations(eligible) < 2) {
            validationError = localizationManager.get("listening.setup.validation.meaningMin");
        }

        if (validationError != null) {
            listeningSetupValidationLabel.setText(validationError);
            listeningSetupValidationLabel.setVisible(true);
            listeningSetupValidationLabel.setManaged(true);
            startListeningButton.setDisable(true);
            startListeningButton.setText(localizationManager.get("listening.setup.startDisabled"));
        } else {
            listeningSetupValidationLabel.setVisible(false);
            listeningSetupValidationLabel.setManaged(false);
            int plannedCount = selectedQuestionCount == COUNT_ALL
                    ? eligibleCount
                    : Math.min(selectedQuestionCount, eligibleCount);
            startListeningButton.setDisable(false);
            startListeningButton.setText(localizationManager.get("listening.setup.start", plannedCount));
        }
    }

    private void updateActiveChromeTexts() {
        if (currentDeck != null) {
            listeningActiveDeckTitleLabel.setText(currentDeck.title());
        }
        listeningActiveLangBadge.setText(activeLanguage.name());
        boolean isDictation = selectedSubMode == PromptDirection.AUDIO_TO_SENTENCE;
        listeningActiveSubModeBadge.setText(localizationManager.get(
                isDictation ? "listening.setup.subMode.dictation" : "listening.setup.subMode.meaning"));

        int total = sessionPrompts.size();
        int displayNum = total == 0 ? 0 : Math.min(currentIndex + 1, total);
        listeningProgressLabel.setText(localizationManager.get("listening.active.progress", displayNum, total));

        int passed = (int) sessionResults.stream().filter(SentenceResult::passed).count();
        listeningScorePillLabel.setText(
                localizationManager.get("listening.active.score", passed, sessionResults.size()));

        double progress = total == 0 ? 0.0 : (double) sessionResults.size() / total;
        listeningProgressBar.setProgress(progress);

        if (isDictation) {
            listeningDictationCueLabel.setText(localizationManager.get(
                    activeLanguage == TargetLanguage.JA
                            ? "listening.dictation.cue.ja"
                            : "listening.dictation.cue.en"));
            listeningShortcutFooterLabel.setText(localizationManager.get("listening.shortcut.dictation"));
        } else {
            listeningMeaningCueLabel.setText(localizationManager.get("listening.meaning.cue"));
            listeningShortcutFooterLabel.setText(localizationManager.get("listening.shortcut.meaning"));
        }

        if (playbackFailed) {
            listeningAudioStatusLabel.setText(localizationManager.get("listening.active.playbackFailed"));
        }
    }

    private void updateGatedTexts() {
        if (singleDeckMissing) {
            listeningGatedTitleLabel.setText(localizationManager.get("listening.empty.title"));
            listeningGatedDescriptionLabel.setText(localizationManager.get("listening.empty.singleDeckDescription"));
            listeningOpenSettingsButton.setVisible(false);
            listeningOpenSettingsButton.setManaged(false);
            return;
        }
        if (!voiceAvailable) {
            listeningGatedTitleLabel.setText(localizationManager.get("listening.tts.gatedTitle"));
            listeningGatedDescriptionLabel.setText(
                    localizationManager.get("listening.tts.gatedDescription", activeLanguage.name()));
            boolean hasSettingsNav = onNavigateSettings != null;
            listeningOpenSettingsButton.setVisible(hasSettingsNav);
            listeningOpenSettingsButton.setManaged(hasSettingsNav);
            return;
        }
        listeningGatedTitleLabel.setText(localizationManager.get("listening.empty.title"));
        listeningGatedDescriptionLabel.setText(localizationManager.get(
                activeLanguage == TargetLanguage.JA
                        ? "listening.empty.description.ja"
                        : "listening.empty.description.en"));
        listeningOpenSettingsButton.setVisible(false);
        listeningOpenSettingsButton.setManaged(false);
    }

    private void showLoadingStage() {
        inGatedStage = false;
        inSetupStage = false;
        inSummaryStage = false;
        setPaneVisible(listeningLoadingBox, true);
        setPaneVisible(listeningGatedPane, false);
        setPaneVisible(listeningSetupPane, false);
        setPaneVisible(listeningActivePane, false);
        setPaneVisible(listeningSummaryPane, false);
    }

    private void showGatedStage() {
        inGatedStage = true;
        inSetupStage = false;
        inSummaryStage = false;
        updateGatedTexts();
        setPaneVisible(listeningLoadingBox, false);
        setPaneVisible(listeningGatedPane, true);
        setPaneVisible(listeningSetupPane, false);
        setPaneVisible(listeningActivePane, false);
        setPaneVisible(listeningSummaryPane, false);
    }

    private void showSetupStage() {
        inGatedStage = false;
        inSetupStage = true;
        inSummaryStage = false;
        updateSetupAvailabilityAndValidation();
        setPaneVisible(listeningLoadingBox, false);
        setPaneVisible(listeningGatedPane, false);
        setPaneVisible(listeningSetupPane, true);
        setPaneVisible(listeningActivePane, false);
        setPaneVisible(listeningSummaryPane, false);
    }

    private void showActiveStage() {
        inGatedStage = false;
        inSetupStage = false;
        inSummaryStage = false;
        setPaneVisible(listeningLoadingBox, false);
        setPaneVisible(listeningGatedPane, false);
        setPaneVisible(listeningSetupPane, false);
        setPaneVisible(listeningActivePane, true);
        setPaneVisible(listeningSummaryPane, false);
    }

    private void showSummaryStage() {
        inGatedStage = false;
        inSetupStage = false;
        inSummaryStage = true;
        renderSummaryContent();
        setPaneVisible(listeningLoadingBox, false);
        setPaneVisible(listeningGatedPane, false);
        setPaneVisible(listeningSetupPane, false);
        setPaneVisible(listeningActivePane, false);
        setPaneVisible(listeningSummaryPane, true);
    }

    private static void setPaneVisible(Node node, boolean visible) {
        if (node != null) {
            node.setVisible(visible);
            node.setManaged(visible);
        }
    }

    private static String formatDuration(long durationMs) {
        long totalSeconds = Math.max(0L, durationMs / 1000L);
        long minutes = totalSeconds / 60L;
        long seconds = totalSeconds % 60L;
        if (minutes > 0L) {
            return minutes + "m " + seconds + "s";
        }
        return seconds + "s";
    }

    private Window getWindow() {
        return listeningRootPane != null && listeningRootPane.getScene() != null
                ? listeningRootPane.getScene().getWindow()
                : null;
    }

    private void showError(Throwable error) {
        String message = error == null || error.getMessage() == null
                ? localizationManager.get("common.error")
                : error.getMessage();
        DialogHelper.showError(getWindow(), message, localizationManager, themeManager);
    }

    /**
     * Bản ghi đại diện một câu ví dụ luyện nghe gắn kèm thông tin thẻ nguồn.
     *
     * @param cardId mã thẻ chứa câu ví dụ
     * @param cardTerm thuật ngữ của thẻ nguồn
     * @param cardMeaning nghĩa chính của thẻ nguồn
     * @param sentence câu ví dụ bằng ngôn ngữ đích
     * @param translation bản dịch nghĩa của câu ví dụ
     */
    public record ListeningPrompt(
            long cardId,
            String cardTerm,
            String cardMeaning,
            String sentence,
            String translation
    ) {
        public ListeningPrompt {
            cardTerm = cardTerm == null ? "" : cardTerm.trim();
            cardMeaning = cardMeaning == null ? "" : cardMeaning.trim();
            sentence = sentence == null ? "" : sentence.trim();
            translation = translation == null ? "" : translation.trim();
        }
    }

    /**
     * Bản ghi kết quả chấm điểm cho từng câu trong phiên luyện nghe.
     *
     * @param prompt câu hỏi gốc
     * @param userAnswer nội dung người học nhập hoặc phương án nghĩa đã chọn
     * @param passed true nếu đạt ngưỡng (90% cho nghe chép hoặc chọn đúng nghĩa)
     * @param similarity tỷ lệ tương đồng trong [0.0, 1.0]
     * @param diffSegments danh sách đoạn đối chiếu hiển thị (dùng cho nghe chép)
     * @param skipped true nếu người học bấm bỏ qua câu này
     */
    public record SentenceResult(
            ListeningPrompt prompt,
            String userAnswer,
            boolean passed,
            double similarity,
            List<DiffSegment> diffSegments,
            boolean skipped
    ) {
        public SentenceResult {
            userAnswer = userAnswer == null ? "" : userAnswer;
            diffSegments = diffSegments == null ? List.of() : List.copyOf(diffSegments);
        }
    }

    private record ListeningDeckLoadData(
            Deck deck,
            boolean voiceAvailable,
            List<PracticeCard> allActiveCards,
            List<PracticeCard> starredCards,
            List<PracticeCard> unmasteredCards
    ) {
    }
}
