package com.senkoje.presentation.controller;

import com.senkoje.application.dto.StudySessionSnapshot;
import com.senkoje.application.service.AppSettingsService;
import com.senkoje.application.service.CardService;
import com.senkoje.application.service.DeckService;
import com.senkoje.application.service.DictionaryLookupService;
import com.senkoje.application.service.KanjiLookupService;
import com.senkoje.application.service.RadicalService;
import com.senkoje.application.service.StudySessionService;
import com.senkoje.domain.model.Card;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.practice.CardScope;
import com.senkoje.domain.practice.PracticeMode;
import com.senkoje.domain.practice.PromptDirection;
import com.senkoje.domain.service.TypingEvaluationResult;
import com.senkoje.infrastructure.tts.TtsManager;
import com.senkoje.infrastructure.tts.TtsVoice;
import com.senkoje.presentation.controller.study.FsrsStudyPaneController;
import com.senkoje.presentation.controller.study.PracticeLaunchRequest;
import com.senkoje.presentation.controller.study.PracticeModeLauncher;
import com.senkoje.presentation.controller.study.StudyModePane;
import com.senkoje.presentation.i18n.LocalizationManager;
import com.senkoje.presentation.navigation.RefreshableView;
import com.senkoje.presentation.theme.MotionHelper;
import com.senkoje.presentation.theme.SakuraHoverEffectHelper;
import com.senkoje.presentation.theme.SmoothScrollHelper;
import com.senkoje.presentation.theme.ThemeManager;
import com.senkoje.presentation.theme.VectorIconHelper;
import com.senkoje.presentation.theme.VectorIconHelper.Icon;
import com.senkoje.presentation.util.BackgroundTaskExecutor;
import com.senkoje.presentation.util.DialogHelper;
import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import javafx.application.Platform;
import javafx.event.EventHandler;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextInputControl;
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
import javafx.stage.Window;

/**
 * Bộ điều phối Không gian ôn tập dạng bộ định tuyến mỏng (Mode Router):
 * hiển thị màn hình chọn chế độ, phạm vi thẻ, chiều gợi ý và bộ thẻ,
 * nạp động khung chế độ tương ứng (FSRS-6 hoặc các chế độ luyện tập đã đăng ký),
 * áp đặt giới hạn một bộ thẻ cho Learn/Test/Match (Hợp đồng 5),
 * bảo vệ phím tắt khi tiêu điểm nằm trong ô nhập văn bản và điều phối thoát phiên an toàn.
 */
public class StudyWorkspaceController implements RefreshableView {

    private final StudySessionService studySessionService;
    private final DeckService deckService;
    private final AppSettingsService appSettingsService;
    private final TtsManager ttsManager;
    private final KanjiLookupService kanjiLookupService;
    private DictionaryLookupService dictionaryLookupService;
    private RadicalService radicalService;
    private CardService cardService;
    private final LocalizationManager localizationManager;
    private final ThemeManager themeManager;
    private final BackgroundTaskExecutor backgroundTaskExecutor;
    private final Runnable onNavigateDashboard;
    private Runnable onNavigateSettings;

    private final Map<PracticeMode, PracticeModeLauncher> practiceLaunchers = new EnumMap<>(PracticeMode.class);
    private final ToggleGroup primaryModeGroup = new ToggleGroup();
    private final ToggleGroup launcherModeGroup = new ToggleGroup();
    private final ToggleGroup cardScopeGroup = new ToggleGroup();
    private final ToggleGroup promptDirectionGroup = new ToggleGroup();

    private FsrsStudyPaneController fsrsStudyPaneController;
    private StudyModePane activePane;
    private List<DeckOption> availableDecks = List.of();
    private DeckOption selectedLauncherDeck;
    private PracticeMode selectedPracticeMode = null;
    private CardScope selectedScope = CardScope.FSRS_DUE;
    private PromptDirection selectedDirection = PromptDirection.TERM_TO_MEANING;
    private TargetLanguage currentLearningLanguage = TargetLanguage.JA;
    private boolean audioFirstVoiceAvailable = false;
    private boolean dictationMode = false;
    private long launcherLoadGeneration = 0L;
    private Scene attachedScene;

    private final EventHandler<KeyEvent> shortcutHandler = this::handleKeyPressed;

    @FXML
    private StackPane rootPane;
    @FXML
    private ScrollPane launcherScrollPane;
    @FXML
    private VBox launcherPane;
    @FXML
    private Label launcherTitleLabel;
    @FXML
    private Label launcherSubtitleLabel;
    @FXML
    private VBox launcherFocusCard;
    @FXML
    private HBox studyModeBar;
    @FXML
    private ToggleButton fsrsReviewModeButton;
    @FXML
    private ToggleButton freeFlashcardModeButton;
    @FXML
    private ToggleButton learnModeButton;
    @FXML
    private ToggleButton testModeButton;
    @FXML
    private ToggleButton matchModeButton;
    @FXML
    private ToggleButton conjugationModeButton;
    @FXML
    private ToggleButton listeningModeButton;
    @FXML
    private HBox fsrsSubModeBar;
    @FXML
    private ToggleButton flashcardModeButton;
    @FXML
    private ToggleButton dictationModeButton;
    @FXML
    private VBox launcherConfigBox;
    @FXML
    private HBox cardScopeRow;
    @FXML
    private Label cardScopeLabel;
    @FXML
    private FlowPane cardScopePillsPane;
    @FXML
    private ToggleButton scopeFsrsDueButton;
    @FXML
    private ToggleButton scopeAllActiveButton;
    @FXML
    private ToggleButton scopeStarredOnlyButton;
    @FXML
    private ToggleButton scopeUnmasteredOnlyButton;
    @FXML
    private HBox promptDirectionRow;
    @FXML
    private Label promptDirectionLabel;
    @FXML
    private FlowPane promptDirectionPillsPane;
    @FXML
    private ToggleButton directionTermToMeaningButton;
    @FXML
    private ToggleButton directionMeaningToTermButton;
    @FXML
    private ToggleButton directionTermToReadingButton;
    @FXML
    private ToggleButton directionAudioToTermButton;
    @FXML
    private ScrollPane launcherDeckScrollPane;
    @FXML
    private VBox launcherDeckListBox;
    @FXML
    private Button startSessionButton;
    @FXML
    private Label queueSummaryLabel;
    @FXML
    private HBox launcherTtsNoticeBox;
    @FXML
    private Label launcherTtsNoticeLabel;
    @FXML
    private Hyperlink launcherListeningSettingsLink;
    @FXML
    private HBox shortcutKeycapsBox;
    @FXML
    private VBox launcherEmptyBox;
    @FXML
    private Label launcherEmptyTitleLabel;
    @FXML
    private Label launcherEmptyDescriptionLabel;
    @FXML
    private StackPane activeModeHost;

    private Tooltip audioDirectionTooltip;

    /**
     * Khởi tạo bộ điều phối Không gian ôn tập với các dịch vụ ứng dụng cốt lõi.
     *
     * @param studySessionService dịch vụ quản lý phiên học tập FSRS-6
     * @param deckService dịch vụ bộ thẻ để liệt kê danh sách bộ thẻ có thể học
     * @param localizationManager trình quản lý đa ngôn ngữ
     * @param themeManager trình quản lý chủ đề
     * @param backgroundTaskExecutor bộ thực thi tác vụ nền
     * @param onNavigateDashboard hành động quay về màn hình Tổng quan
     */
    public StudyWorkspaceController(
            StudySessionService studySessionService,
            DeckService deckService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            Runnable onNavigateDashboard
    ) {
        this(
                studySessionService,
                deckService,
                null,
                localizationManager,
                themeManager,
                backgroundTaskExecutor,
                onNavigateDashboard
        );
    }

    /**
     * Khởi tạo bộ điều phối Không gian ôn tập kèm dịch vụ cài đặt ứng dụng.
     *
     * @param studySessionService dịch vụ quản lý phiên học tập FSRS-6
     * @param deckService dịch vụ bộ thẻ
     * @param appSettingsService dịch vụ cài đặt ứng dụng (có thể null khi kiểm thử độc lập)
     * @param localizationManager trình quản lý đa ngôn ngữ
     * @param themeManager trình quản lý chủ đề
     * @param backgroundTaskExecutor bộ thực thi tác vụ nền
     * @param onNavigateDashboard hành động quay về màn hình Tổng quan
     */
    public StudyWorkspaceController(
            StudySessionService studySessionService,
            DeckService deckService,
            AppSettingsService appSettingsService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            Runnable onNavigateDashboard
    ) {
        this(
                studySessionService,
                deckService,
                appSettingsService,
                null,
                localizationManager,
                themeManager,
                backgroundTaskExecutor,
                onNavigateDashboard
        );
    }

    /**
     * Khởi tạo bộ điều phối Không gian ôn tập kèm dịch vụ cài đặt và trình điều phối TTS ngoại tuyến.
     *
     * @param studySessionService dịch vụ quản lý phiên học tập FSRS-6
     * @param deckService dịch vụ bộ thẻ
     * @param appSettingsService dịch vụ cài đặt ứng dụng (có thể null)
     * @param ttsManager trình điều phối phát âm TTS ngoại tuyến (có thể null)
     * @param localizationManager trình quản lý đa ngôn ngữ
     * @param themeManager trình quản lý chủ đề
     * @param backgroundTaskExecutor bộ thực thi tác vụ nền
     * @param onNavigateDashboard hành động quay về màn hình Tổng quan
     */
    public StudyWorkspaceController(
            StudySessionService studySessionService,
            DeckService deckService,
            AppSettingsService appSettingsService,
            TtsManager ttsManager,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            Runnable onNavigateDashboard
    ) {
        this(
                studySessionService,
                deckService,
                appSettingsService,
                ttsManager,
                null,
                localizationManager,
                themeManager,
                backgroundTaskExecutor,
                onNavigateDashboard
        );
    }

    /**
     * Khởi tạo bộ điều phối Không gian ôn tập đầy đủ kèm dịch vụ tra cứu chữ Hán Kanji.
     */
    public StudyWorkspaceController(
            StudySessionService studySessionService,
            DeckService deckService,
            AppSettingsService appSettingsService,
            TtsManager ttsManager,
            KanjiLookupService kanjiLookupService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            Runnable onNavigateDashboard
    ) {
        this.studySessionService = Objects.requireNonNull(
                studySessionService, "studySessionService must not be null");
        this.deckService = Objects.requireNonNull(deckService, "deckService must not be null");
        this.appSettingsService = appSettingsService;
        this.ttsManager = ttsManager;
        this.kanjiLookupService = kanjiLookupService;
        this.localizationManager = Objects.requireNonNull(
                localizationManager, "localizationManager must not be null");
        this.themeManager = Objects.requireNonNull(themeManager, "themeManager must not be null");
        this.backgroundTaskExecutor = Objects.requireNonNull(
                backgroundTaskExecutor, "backgroundTaskExecutor must not be null");
        this.onNavigateDashboard = onNavigateDashboard;
    }

    /**
     * Gắn dịch vụ tra cứu từ điển tùy chọn cho hộp thoại chi tiết Kanji trong khung FSRS-6.
     *
     * @param dictionaryLookupService dịch vụ tra cứu từ điển (có thể null)
     */
    public void setDictionaryLookupService(DictionaryLookupService dictionaryLookupService) {
        this.dictionaryLookupService = dictionaryLookupService;
        if (fsrsStudyPaneController != null) {
            fsrsStudyPaneController.setDictionaryLookupService(dictionaryLookupService);
        }
    }

    /**
     * Gắn tùy chọn dịch vụ 214 Bộ thủ Khang Hy cho hộp thoại chi tiết Kanji.
     *
     * @param radicalService dịch vụ bộ thủ (có thể null)
     */
    public void setRadicalService(RadicalService radicalService) {
        this.radicalService = radicalService;
        if (fsrsStudyPaneController != null) {
            fsrsStudyPaneController.setRadicalService(radicalService);
        }
    }

    /**
     * Gắn tùy chọn dịch vụ thẻ học tập để thống kê số thẻ hoạt động/gắn sao và bật nút gắn sao trực tiếp.
     *
     * @param cardService dịch vụ thẻ học tập (có thể null)
     */
    public void setCardService(CardService cardService) {
        this.cardService = cardService;
        if (fsrsStudyPaneController != null) {
            fsrsStudyPaneController.setCardService(cardService);
        }
    }

    /**
     * Gắn hành động điều hướng sang màn hình Cài đặt TTS khi chế độ Nghe câu thiếu giọng đọc ngoại tuyến.
     *
     * @param onNavigateSettings hàm mở màn hình Cài đặt (có thể null)
     */
    public void setOnNavigateSettings(Runnable onNavigateSettings) {
        this.onNavigateSettings = onNavigateSettings;
        if (rootPane != null) {
            if (Platform.isFxApplicationThread()) {
                updateLauncherQueueSummary();
            } else {
                Platform.runLater(this::updateLauncherQueueSummary);
            }
        }
    }

    /**
     * Đăng ký bộ khởi chạy cho một chế độ luyện tập (Flashcards, Learn, Test hoặc Match).
     * Ngay khi được đăng ký, nút chế độ tương ứng trên màn hình chọn sẽ tự động kích hoạt.
     *
     * @param mode chế độ luyện tập cần đăng ký
     * @param launcher bộ khởi tạo màn hình con StudyModePane tương ứng
     */
    public void registerPracticeMode(PracticeMode mode, PracticeModeLauncher launcher) {
        Objects.requireNonNull(mode, "mode must not be null");
        Objects.requireNonNull(launcher, "launcher must not be null");
        practiceLaunchers.put(mode, launcher);
        Runnable uiRefresh = () -> {
            if (mode == PracticeMode.MATCH && matchModeButton != null) {
                matchModeButton.setVisible(true);
                matchModeButton.setManaged(true);
            }
            if (mode == PracticeMode.LISTENING && listeningModeButton != null) {
                listeningModeButton.setVisible(true);
                listeningModeButton.setManaged(true);
            }
            updateModePillStates();
            updateLauncherQueueSummary();
        };
        if (rootPane != null) {
            if (Platform.isFxApplicationThread()) {
                uiRefresh.run();
            } else {
                Platform.runLater(uiRefresh);
            }
        }
    }

    /**
     * Kiểm tra một chế độ luyện tập đã được đăng ký bộ khởi chạy hay chưa.
     *
     * @param mode chế độ luyện tập cần kiểm tra
     * @return true nếu chế độ đã sẵn sàng khởi chạy
     */
    public boolean isPracticeModeRegistered(PracticeMode mode) {
        return mode != null && practiceLaunchers.containsKey(mode);
    }

    @FXML
    private void initialize() {
        loadFsrsStudyPane();
        configureIconsAndMotion();
        bindLocalizedLabels();
        configurePrimaryModeSelector();
        configureFsrsSubModeToggle();
        configureCardScopeSelector();
        configurePromptDirectionSelector();

        rootPane.sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (oldScene != null) {
                oldScene.removeEventFilter(KeyEvent.KEY_PRESSED, shortcutHandler);
            }
            attachedScene = newScene;
            if (newScene != null) {
                newScene.addEventFilter(KeyEvent.KEY_PRESSED, shortcutHandler);
            }
        });

        localizationManager.localeProperty().addListener((obs, oldVal, newVal) -> {
            updateModePillStates();
            updateScopeControlsForSelectedMode();
            updateDirectionControlsForLanguage();
            renderLauncherDeckList();
            renderShortcutKeycaps();
            updateLauncherQueueSummary();
            if (activePane != null) {
                activePane.refreshLocalization();
            }
        });

        if (appSettingsService != null) {
            appSettingsService.addLearningLanguageListener(lang -> {
                Runnable applyLanguage = () -> {
                    currentLearningLanguage = lang == null ? TargetLanguage.JA : lang;
                    updateModePillStates();
                    updateDirectionControlsForLanguage();
                    if (activePane == null || !activePane.hasActiveSession()) {
                        loadLauncherDecks(null);
                    }
                };
                if (Platform.isFxApplicationThread()) {
                    applyLanguage.run();
                } else {
                    Platform.runLater(applyLanguage);
                }
            });
        }

        updateModePillStates();
        updateScopeControlsForSelectedMode();
        updateDirectionControlsForLanguage();
        showLauncherPane();
    }

    @Override
    public void refresh() {
        if (fsrsStudyPaneController != null) {
            fsrsStudyPaneController.syncTtsSpeedFromSettings();
        }
        // Nếu đang có phiên học hoạt động thì giữ nguyên phiên hiện tại thay vì hủy ngang
        if (activePane != null && activePane.hasActiveSession()) {
            return;
        }
        if (activePane != null) {
            clearActivePaneAndShowLauncher();
        }
        loadLauncherDecks(null);
    }

    /**
     * Bắt đầu trực tiếp phiên ôn tập FSRS-6 cho một bộ thẻ chỉ định (giữ tương thích ngược).
     *
     * @param deckId mã bộ thẻ cần học (null để học toàn bộ bộ thẻ)
     */
    public void startStudyForDeck(Long deckId) {
        openStudyForDeck(deckId, null);
    }

    /**
     * Mở chế độ ôn tập FSRS-6 cho một bộ thẻ chỉ định.
     *
     * @param deckId mã bộ thẻ cần học (null để học toàn bộ bộ thẻ)
     */
    public void openStudyForDeck(Long deckId) {
        openStudyForDeck(deckId, null);
    }

    /**
     * Liên kết sâu vào một bộ thẻ cụ thể theo chế độ FSRS-6 (mode == null) hoặc một chế độ luyện tập bất kỳ.
     *
     * @param deckId mã bộ thẻ cần học (null chỉ hợp lệ với FSRS Review và Free Flashcards)
     * @param mode chế độ luyện tập cần mở (null để mở FSRS-6 Review)
     */
    public void openStudyForDeck(Long deckId, PracticeMode mode) {
        if (mode == null) {
            if (activePane != null && activePane != fsrsStudyPaneController && !requestCloseActiveSession()) {
                return;
            }
            selectPrimaryMode(null);
            boolean requestAudioFirst = dictationMode
                    && selectedDirection == PromptDirection.AUDIO_TO_TERM
                    && audioFirstVoiceAvailable;
            mountModePane(fsrsStudyPaneController);
            fsrsStudyPaneController.setDictationMode(dictationMode);
            fsrsStudyPaneController.startStudyForDeck(deckId, requestAudioFirst, null);
            return;
        }

        if (activePane != null && activePane.hasActiveSession() && !requestCloseActiveSession()) {
            return;
        }
        selectPrimaryMode(mode);

        // Thực thi Hợp đồng 5: Learn, Test và Match bắt buộc chọn một bộ thẻ cụ thể
        if (deckId == null && !mode.supportsAllDecks()) {
            clearActivePaneAndShowLauncher();
            loadLauncherDecks(null);
            showSingleDeckRequiredMessage();
            return;
        }

        PracticeModeLauncher launcher = practiceLaunchers.get(mode);
        if (launcher == null) {
            clearActivePaneAndShowLauncher();
            loadLauncherDecks(deckId);
            return;
        }

        PromptDirection effectiveDirection = mode == PracticeMode.CONJUGATION
                ? PromptDirection.DICTIONARY_TO_FORM
                : resolveEffectiveDirection();
        PracticeLaunchRequest request = new PracticeLaunchRequest(
                deckId,
                currentLearningLanguage,
                mode,
                selectedScope,
                effectiveDirection
        );
        StudyModePane pane = launcher.launch(request, this::handleReturnToLauncherFromActiveMode);
        if (pane != null) {
            mountModePane(pane);
        } else {
            clearActivePaneAndShowLauncher();
            loadLauncherDecks(deckId);
        }
    }

    /**
     * Yêu cầu đóng phiên học hiện tại trước khi chuyển màn hình hoặc đóng cửa sổ ứng dụng (Hợp đồng 5).
     * Nếu chế độ hiện hành yêu cầu xác nhận và người dùng chọn hủy thì giữ nguyên phiên học và trả về false.
     *
     * @return true nếu được phép đóng hoặc không có phiên học hoạt động; false nếu người dùng hủy bỏ
     */
    public boolean requestCloseActiveSession() {
        if (activePane == null) {
            return true;
        }
        if (!activePane.hasActiveSession()) {
            activePane.finishAndCleanup();
            clearActivePaneAndShowLauncher();
            return true;
        }
        if (!activePane.confirmExitIfNeeded()) {
            return false;
        }
        activePane.finishAndCleanup();
        clearActivePaneAndShowLauncher();
        return true;
    }

    /**
     * Đóng phiên học hiện tại một cách an toàn (ủy quyền sạch sang requestCloseActiveSession).
     */
    public void finishActiveSessionIfNeeded() {
        requestCloseActiveSession();
    }

    /**
     * Bật hoặc tắt chế độ luyện nghe chép / gõ đáp án (Dictation) cho khung FSRS-6.
     *
     * @param enabled true để bật Dictation, false để quay về thẻ ghi nhớ thường
     */
    public void setDictationMode(boolean enabled) {
        this.dictationMode = enabled;
        syncFsrsSubModeToggle(enabled);
        if (fsrsStudyPaneController != null) {
            fsrsStudyPaneController.setDictationMode(enabled);
        }
    }

    /**
     * Kiểm tra chế độ Dictation của FSRS-6 có đang bật hay không.
     *
     * @return true nếu đang bật chế độ Dictation
     */
    public boolean isDictationMode() {
        return fsrsStudyPaneController != null ? fsrsStudyPaneController.isDictationMode() : dictationMode;
    }

    /**
     * Ủy quyền chấm bài Dictation cho khung FSRS-6 (giữ tương thích ngược cho kiểm thử UI).
     */
    public void handleSubmitDictation() {
        if (fsrsStudyPaneController != null) {
            fsrsStudyPaneController.handleSubmitDictation();
        }
    }

    /**
     * Ủy quyền lật đáp án cho khung FSRS-6 (giữ tương thích ngược).
     */
    public void handleRevealAnswer() {
        if (fsrsStudyPaneController != null) {
            fsrsStudyPaneController.handleRevealAnswer();
        }
    }

    /**
     * Ủy quyền phát lại âm thanh cho khung FSRS-6 (giữ tương thích ngược).
     */
    public void handleReplayAudio() {
        if (fsrsStudyPaneController != null) {
            fsrsStudyPaneController.handleReplayAudio();
        }
    }

    /**
     * Thoát phiên học đang hiển thị trên khung hiện hành.
     */
    public void handleExitSession() {
        if (activePane == fsrsStudyPaneController && fsrsStudyPaneController != null) {
            fsrsStudyPaneController.handleExitSession();
        } else {
            requestCloseActiveSession();
        }
    }

    /**
     * Truy xuất kết quả chấm bài Dictation gần nhất từ khung FSRS-6 (phục vụ kiểm thử tích hợp UI).
     *
     * @return kết quả chấm bài gần nhất hoặc null
     */
    public TypingEvaluationResult getLastDictationResult() {
        return fsrsStudyPaneController == null ? null : fsrsStudyPaneController.getLastDictationResult();
    }

    /**
     * Truy xuất ảnh chụp phiên học FSRS-6 hiện tại (phục vụ kiểm thử tích hợp UI).
     *
     * @return ảnh chụp phiên học hiện tại hoặc null nếu chưa bắt đầu
     */
    public StudySessionSnapshot getCurrentSnapshot() {
        return fsrsStudyPaneController == null ? null : fsrsStudyPaneController.getCurrentSnapshot();
    }

    /**
     * Kiểm tra mặt sau của thẻ FSRS-6 hiện tại đã được lật hay chưa.
     *
     * @return true nếu đáp án đã được hiển thị
     */
    public boolean isAnswerRevealed() {
        return fsrsStudyPaneController != null && fsrsStudyPaneController.isAnswerRevealed();
    }

    /**
     * Truy xuất khung chế độ đang gắn vào vùng hiển thị chính (null nếu đang ở màn hình chọn).
     *
     * @return khung chế độ đang hoạt động hoặc null
     */
    public StudyModePane getActiveModePane() {
        return activePane;
    }

    /**
     * Truy xuất bộ điều khiển khung FSRS-6 đã được nạp sẵn.
     *
     * @return bộ điều khiển FSRS-6
     */
    public FsrsStudyPaneController getFsrsStudyPaneController() {
        return fsrsStudyPaneController;
    }

    /**
     * Truy xuất chế độ luyện tập đang chọn trên màn hình khởi động (null là Ôn tập FSRS-6).
     *
     * @return chế độ luyện tập đang chọn hoặc null
     */
    public PracticeMode getSelectedPracticeMode() {
        return selectedPracticeMode;
    }

    /**
     * Truy xuất phạm vi thẻ đang chọn trên màn hình khởi động.
     *
     * @return phạm vi thẻ đang chọn
     */
    public CardScope getSelectedCardScope() {
        return selectedScope;
    }

    /**
     * Truy xuất chiều gợi ý đang chọn trên màn hình khởi động.
     *
     * @return chiều gợi ý đang chọn
     */
    public PromptDirection getSelectedPromptDirection() {
        return selectedDirection;
    }

    @FXML
    private void handleOpenTtsSettingsFromLauncher() {
        if (onNavigateSettings != null) {
            onNavigateSettings.run();
        }
    }

    @FXML
    private void handleStartSelectedDeck() {
        if (selectedLauncherDeck == null) {
            return;
        }
        Long deckId = selectedLauncherDeck.deckId();
        if (selectedPracticeMode == null) {
            dictationMode = dictationModeButton != null && dictationModeButton.isSelected();
            boolean requestAudioFirst = dictationMode
                    && selectedDirection == PromptDirection.AUDIO_TO_TERM
                    && audioFirstVoiceAvailable;
            startSessionButton.setDisable(true);
            mountModePane(fsrsStudyPaneController);
            fsrsStudyPaneController.setDictationMode(dictationMode);
            fsrsStudyPaneController.startStudyForDeck(deckId, requestAudioFirst, () -> startSessionButton.setDisable(false));
            return;
        }
        openStudyForDeck(deckId, selectedPracticeMode);
    }

    /**
     * Bộ lọc phím tắt tập trung của Không gian ôn tập kèm lớp bảo vệ tiêu điểm TextInputControl (Hợp đồng 5).
     * Mọi phím không kèm phím bổ trợ (Space, 1-4, R, S, Left, Right) sẽ bị bỏ qua khi người dùng đang gõ
     * trong ô nhập văn bản chỉnh sửa được, chỉ giữ riêng phím Esc đi qua an toàn.
     *
     * @param event sự kiện nhấn phím JavaFX
     */
    private void handleKeyPressed(KeyEvent event) {
        if (activePane == null
                || activeModeHost == null
                || !activeModeHost.isVisible()
                || rootPane == null
                || !rootPane.isVisible()
                || rootPane.getScene() == null) {
            return;
        }

        boolean isEscape = event.getCode() == KeyCode.ESCAPE;
        if (!isEscape) {
            if (isTypingInTextInput(event)
                    || event.isControlDown()
                    || event.isMetaDown()
                    || event.isShortcutDown()
                    || event.isAltDown()) {
                return;
            }
        }

        boolean handled = activePane.handleKeyEvent(event);
        if (!handled && isEscape && activePane.hasActiveSession()) {
            event.consume();
            requestCloseActiveSession();
        }
    }

    private boolean isTypingInTextInput(KeyEvent event) {
        Node focusOwner = attachedScene == null ? null : attachedScene.getFocusOwner();
        boolean focusInEditableInput = focusOwner instanceof TextInputControl input && input.isEditable();
        boolean targetInEditableInput = event.getTarget() instanceof TextInputControl targetInput
                && targetInput.isEditable();
        return focusInEditableInput || targetInEditableInput;
    }

    private void loadFsrsStudyPane() {
        fsrsStudyPaneController = new FsrsStudyPaneController(
                studySessionService,
                deckService,
                appSettingsService,
                ttsManager,
                kanjiLookupService,
                localizationManager,
                themeManager,
                backgroundTaskExecutor,
                this::handleReturnToLauncherFromActiveMode,
                this::handleNavigateDashboardFromActiveMode
        );
        fsrsStudyPaneController.setDictionaryLookupService(dictionaryLookupService);
        fsrsStudyPaneController.setRadicalService(radicalService);
        fsrsStudyPaneController.setCardService(cardService);
        fsrsStudyPaneController.setDictationMode(dictationMode);

        FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/study-fsrs-pane.fxml"));
        loader.setControllerFactory(type -> fsrsStudyPaneController);
        try {
            Node paneRoot = loader.load();
            if (paneRoot instanceof Parent parentRoot) {
                SakuraHoverEffectHelper.installCursorGlowInSubtree(
                        parentRoot,
                        "metric-card",
                        "card-panel",
                        "kanji-chip",
                        "secondary-button",
                        "study-rate-button"
                );
                SmoothScrollHelper.installInSubtree(parentRoot);
            }
        } catch (IOException exception) {
            throw new IllegalStateException("Failed to load FSRS study pane FXML", exception);
        }
    }

    private void mountModePane(StudyModePane pane) {
        if (pane == null || pane.getRootNode() == null) {
            return;
        }
        activePane = pane;
        activeModeHost.getChildren().setAll(pane.getRootNode());
        showActiveModeHost();
    }

    private void handleReturnToLauncherFromActiveMode() {
        clearActivePaneAndShowLauncher();
        loadLauncherDecks(null);
    }

    private void handleNavigateDashboardFromActiveMode() {
        clearActivePaneAndShowLauncher();
        if (onNavigateDashboard != null) {
            onNavigateDashboard.run();
        }
    }

    private void clearActivePaneAndShowLauncher() {
        activePane = null;
        if (activeModeHost != null) {
            activeModeHost.getChildren().clear();
        }
        showLauncherPane();
    }

    private void loadLauncherDecks(Long preferredDeckId) {
        long generation = ++launcherLoadGeneration;
        backgroundTaskExecutor.runAsync(() -> {
            TargetLanguage activeLang = appSettingsService != null
                    ? appSettingsService.getLearningLanguage()
                    : TargetLanguage.JA;
            boolean hasTtsVoice = false;
            if (ttsManager != null) {
                List<TtsVoice> voices = ttsManager.listActiveVoices(activeLang);
                hasTtsVoice = voices != null && !voices.isEmpty();
            }

            List<Deck> decks = deckService.searchDecks(null, activeLang, null);
            List<DeckOption> options = new ArrayList<>();
            int allDueCount = 0;
            int allActiveCount = 0;
            int allStarredCount = 0;
            for (Deck deck : decks) {
                int dueCount = studySessionService.countAvailableStudyCards(deck.id());
                int activeCount = dueCount;
                int starredCount = 0;
                if (cardService != null) {
                    List<Card> deckCards = cardService.listCardsByDeck(deck.id());
                    int activeCounter = 0;
                    int starredCounter = 0;
                    for (Card card : deckCards) {
                        if (!card.suspended()) {
                            activeCounter++;
                            if (card.starred()) {
                                starredCounter++;
                            }
                        }
                    }
                    activeCount = activeCounter;
                    starredCount = starredCounter;
                }
                allDueCount += dueCount;
                allActiveCount += activeCount;
                allStarredCount += starredCount;
                options.add(new DeckOption(deck.id(), deck, dueCount, activeCount, starredCount));
            }
            options.add(new DeckOption(null, null, allDueCount, allActiveCount, allStarredCount));
            return new LauncherLoadData(activeLang, hasTtsVoice, List.copyOf(options));
        }, loadData -> {
            if (generation != launcherLoadGeneration) {
                return;
            }
            currentLearningLanguage = loadData.learningLanguage();
            audioFirstVoiceAvailable = loadData.hasTtsVoice();
            availableDecks = loadData.options();
            updateModePillStates();
            selectBestLauncherDeck(preferredDeckId);
            updateDirectionControlsForLanguage();
            renderLauncherDeckList();
            updateLauncherQueueSummary();
        }, this::showError);
    }

    private void selectBestLauncherDeck(Long preferredDeckId) {
        boolean allDecksAllowed = isAllDecksAllowedForSelectedMode();
        DeckOption candidate = null;
        if (preferredDeckId != null) {
            candidate = findDeckOptionById(preferredDeckId);
        } else if (selectedLauncherDeck != null) {
            DeckOption preserved = findDeckOptionById(selectedLauncherDeck.deckId());
            if (preserved != null && (allDecksAllowed || preserved.deckId() != null)) {
                candidate = preserved;
            }
        }
        if (candidate == null) {
            // Ưu tiên chọn sẵn bộ thẻ cụ thể đầu tiên đang có thẻ sẵn sàng
            for (DeckOption option : availableDecks) {
                if (!allDecksAllowed && option.deckId() == null) {
                    continue;
                }
                if (resolveEffectiveCardCount(option) > 0) {
                    candidate = option;
                    break;
                }
            }
        }
        if (candidate == null) {
            for (DeckOption option : availableDecks) {
                if (allDecksAllowed || option.deckId() != null) {
                    candidate = option;
                    break;
                }
            }
        }
        selectedLauncherDeck = candidate;
    }

    private DeckOption findDeckOptionById(Long deckId) {
        for (DeckOption option : availableDecks) {
            if (Objects.equals(option.deckId(), deckId)) {
                return option;
            }
        }
        return null;
    }

    private void updateLauncherQueueSummary() {
        boolean hasConcreteDecks = availableDecks.stream().anyMatch(option -> option.deckId() != null);
        launcherEmptyBox.setVisible(!hasConcreteDecks);
        launcherEmptyBox.setManaged(!hasConcreteDecks);
        if (launcherFocusCard != null) {
            launcherFocusCard.setVisible(hasConcreteDecks);
            launcherFocusCard.setManaged(hasConcreteDecks);
        }
        if (!hasConcreteDecks) {
            startSessionButton.setText(localizationManager.get("study.launcher.start"));
            startSessionButton.setDisable(true);
            return;
        }

        if (selectedPracticeMode != null && !isPracticeModeRegistered(selectedPracticeMode)) {
            hideLauncherTtsNotice();
            showQueueMessage(localizationManager.get("study.mode.comingSoon"));
            startSessionButton.setText(localizationManager.get("study.launcher.start"));
            startSessionButton.setDisable(true);
            return;
        }

        if (selectedPracticeMode == PracticeMode.LISTENING && !audioFirstVoiceAvailable) {
            hideQueueMessage();
            showLauncherTtsNotice();
            startSessionButton.setText(localizationManager.get("study.launcher.start"));
            startSessionButton.setDisable(true);
            return;
        }
        hideLauncherTtsNotice();

        boolean allDecksAllowed = isAllDecksAllowedForSelectedMode();
        if (selectedLauncherDeck == null || (!allDecksAllowed && selectedLauncherDeck.deckId() == null)) {
            showSingleDeckRequiredMessage();
            startSessionButton.setText(localizationManager.get("study.launcher.start"));
            startSessionButton.setDisable(true);
            return;
        }

        int readyCount = resolveEffectiveCardCount(selectedLauncherDeck);
        if (readyCount <= 0) {
            String emptyKey = selectedPracticeMode != null && selectedScope == CardScope.STARRED_ONLY
                    ? "study.scope.noStarredCards"
                    : "study.launcher.noCardsReady";
            showQueueMessage(localizationManager.get(emptyKey));
            startSessionButton.setText(localizationManager.get("study.launcher.start"));
            startSessionButton.setDisable(true);
        } else if (selectedPracticeMode == PracticeMode.MATCH && readyCount < 2) {
            showQueueMessage(localizationManager.get("practice.match.minCardsRequired"));
            startSessionButton.setText(localizationManager.get("study.launcher.start"));
            startSessionButton.setDisable(true);
        } else {
            hideQueueMessage();
            startSessionButton.setText(localizationManager.get("study.launcher.startWithCount", readyCount));
            startSessionButton.setDisable(false);
        }
    }

    private int resolveEffectiveCardCount(DeckOption option) {
        if (option == null) {
            return 0;
        }
        if (selectedPracticeMode == null) {
            return option.fsrsDueCount();
        }
        return switch (selectedScope) {
            case FSRS_DUE -> option.fsrsDueCount();
            case STARRED_ONLY -> option.starredCount();
            case ALL_ACTIVE, UNMASTERED_ONLY -> option.totalActiveCount();
        };
    }

    private boolean isAllDecksAllowedForSelectedMode() {
        return selectedPracticeMode == null || selectedPracticeMode.supportsAllDecks();
    }

    private void renderLauncherDeckList() {
        if (launcherDeckListBox == null) {
            return;
        }
        launcherDeckListBox.getChildren().clear();
        boolean allDecksAllowed = isAllDecksAllowedForSelectedMode();
        for (DeckOption option : availableDecks) {
            boolean isAllDecksRow = option.deckId() == null;
            boolean rowDisabled = isAllDecksRow && !allDecksAllowed;
            boolean isSelected = !rowDisabled
                    && selectedLauncherDeck != null
                    && Objects.equals(option.deckId(), selectedLauncherDeck.deckId());
            HBox row = createLauncherDeckRow(option, isSelected, rowDisabled);
            launcherDeckListBox.getChildren().add(row);
        }
    }

    private HBox createLauncherDeckRow(DeckOption option, boolean isSelected, boolean disabled) {
        String title = option.deck() == null
                ? localizationManager.get("study.launcher.allDecks")
                : option.deck().title();
        Label titleLbl = new Label(title);
        titleLbl.getStyleClass().add("launcher-deck-title");

        HBox row = new HBox(8);
        row.setId(option.deckId() == null ? "launcherAllDecksRow" : "launcherDeckRow_" + option.deckId());
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("launcher-deck-row");
        if (isSelected) {
            row.getStyleClass().add("launcher-deck-row-selected");
        }
        if (disabled) {
            row.getStyleClass().add("launcher-deck-row-disabled");
            row.setDisable(true);
            Tooltip disabledTip = new Tooltip(localizationManager.get("study.mode.allDecksDisabledTooltip"));
            Tooltip.install(row, disabledTip);
        }
        row.getChildren().add(titleLbl);

        if (option.deck() != null) {
            Label langBadge = new Label(option.deck().targetLanguage().name());
            langBadge.getStyleClass().addAll("badge", "badge-accent");
            langBadge.setMinWidth(Region.USE_PREF_SIZE);

            Label levelBadge = new Label(option.deck().level().code());
            levelBadge.getStyleClass().addAll("badge", "badge-pos");
            levelBadge.setMinWidth(Region.USE_PREF_SIZE);
            row.getChildren().addAll(langBadge, levelBadge);
        }

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Label dueBadge = new Label(localizationManager.get("study.mode.deckDueBadge", option.fsrsDueCount()));
        dueBadge.getStyleClass().add("badge");
        if (option.fsrsDueCount() > 0) {
            dueBadge.getStyleClass().add(isSelected ? "badge-sakura" : "badge-warning");
        }
        dueBadge.setMinWidth(Region.USE_PREF_SIZE);

        Label activeBadge = new Label(localizationManager.get("study.mode.deckActiveBadge", option.totalActiveCount()));
        activeBadge.getStyleClass().addAll("badge", "study-deck-stat-badge");
        activeBadge.setMinWidth(Region.USE_PREF_SIZE);

        Label starredBadge = new Label(localizationManager.get("study.mode.deckStarredBadge", option.starredCount()));
        starredBadge.getStyleClass().addAll(
                "badge",
                option.starredCount() > 0 ? "study-deck-star-badge" : "study-deck-stat-badge"
        );
        starredBadge.setMinWidth(Region.USE_PREF_SIZE);

        row.getChildren().addAll(spacer, dueBadge, activeBadge, starredBadge);
        if (!disabled) {
            row.setOnMouseClicked(event -> {
                selectedLauncherDeck = option;
                renderLauncherDeckList();
                updateLauncherQueueSummary();
            });
            SakuraHoverEffectHelper.installCursorGlow(row);
        }
        return row;
    }

    private void configurePrimaryModeSelector() {
        fsrsReviewModeButton.setToggleGroup(primaryModeGroup);
        freeFlashcardModeButton.setToggleGroup(primaryModeGroup);
        learnModeButton.setToggleGroup(primaryModeGroup);
        testModeButton.setToggleGroup(primaryModeGroup);
        matchModeButton.setToggleGroup(primaryModeGroup);
        if (conjugationModeButton != null) {
            conjugationModeButton.setToggleGroup(primaryModeGroup);
        }
        if (listeningModeButton != null) {
            listeningModeButton.setToggleGroup(primaryModeGroup);
            listeningModeButton.setUserData(PracticeMode.LISTENING);
        }

        fsrsReviewModeButton.setUserData(null);
        freeFlashcardModeButton.setUserData(PracticeMode.FREE_FLASHCARD);
        learnModeButton.setUserData(PracticeMode.LEARN);
        testModeButton.setUserData(PracticeMode.TEST);
        matchModeButton.setUserData(PracticeMode.MATCH);
        if (conjugationModeButton != null) {
            conjugationModeButton.setUserData(PracticeMode.CONJUGATION);
        }

        fsrsReviewModeButton.setSelected(true);
        primaryModeGroup.selectedToggleProperty().addListener((obs, oldToggle, newToggle) -> {
            if (newToggle == null) {
                if (oldToggle != null) {
                    oldToggle.setSelected(true);
                } else {
                    fsrsReviewModeButton.setSelected(true);
                }
                return;
            }
            PracticeMode nextMode = (PracticeMode) newToggle.getUserData();
            handlePrimaryModeSelected(nextMode);
        });
    }

    private void handlePrimaryModeSelected(PracticeMode nextMode) {
        PracticeMode previousMode = selectedPracticeMode;
        selectedPracticeMode = nextMode;

        boolean isFsrs = nextMode == null;
        if (fsrsSubModeBar != null) {
            fsrsSubModeBar.setVisible(isFsrs);
            fsrsSubModeBar.setManaged(isFsrs);
        }
        boolean showPromptDirections = nextMode != PracticeMode.CONJUGATION
                && nextMode != PracticeMode.LISTENING;
        if (promptDirectionRow != null) {
            promptDirectionRow.setVisible(showPromptDirections);
            promptDirectionRow.setManaged(showPromptDirections);
        }
        if (isFsrs) {
            selectCardScope(CardScope.FSRS_DUE);
        } else if (previousMode == null && selectedScope == CardScope.FSRS_DUE) {
            selectCardScope(CardScope.ALL_ACTIVE);
        }
        updateScopeControlsForSelectedMode();
        updateDirectionControlsForLanguage();

        // Khi chuyển sang Learn/Test/Match mà đang chọn "Tất cả bộ thẻ", tự chuyển sang bộ thẻ cụ thể đầu tiên
        if (!isAllDecksAllowedForSelectedMode()
                && selectedLauncherDeck != null
                && selectedLauncherDeck.deckId() == null) {
            selectBestLauncherDeck(null);
        }

        renderLauncherDeckList();
        updateLauncherQueueSummary();
    }

    private void selectPrimaryMode(PracticeMode mode) {
        Toggle target = switch (mode) {
            case null -> fsrsReviewModeButton;
            case FREE_FLASHCARD -> freeFlashcardModeButton;
            case LEARN -> learnModeButton;
            case TEST -> testModeButton;
            case MATCH -> matchModeButton;
            case CONJUGATION -> conjugationModeButton;
            case LISTENING -> listeningModeButton;
        };
        if (target != null && target != primaryModeGroup.getSelectedToggle()) {
            target.setSelected(true);
        } else {
            handlePrimaryModeSelected(mode);
        }
    }

    private void updateModePillStates() {
        if (fsrsReviewModeButton == null) {
            return;
        }
        fsrsReviewModeButton.setText(localizationManager.get("study.mode.fsrsReview"));
        applyPracticeModePillState(freeFlashcardModeButton, PracticeMode.FREE_FLASHCARD, "study.mode.freeFlashcard");
        applyPracticeModePillState(learnModeButton, PracticeMode.LEARN, "study.mode.learn");
        applyPracticeModePillState(testModeButton, PracticeMode.TEST, "study.mode.test");
        if (matchModeButton != null) {
            matchModeButton.setVisible(true);
            matchModeButton.setManaged(true);
        }
        applyPracticeModePillState(matchModeButton, PracticeMode.MATCH, "study.mode.match");
        if (conjugationModeButton != null) {
            // Cách ly ngôn ngữ JA/EN: chỉ hiển thị nút Chia thể khi ngôn ngữ đang học là tiếng Nhật
            boolean showConjugation = currentLearningLanguage == TargetLanguage.JA;
            conjugationModeButton.setVisible(showConjugation);
            conjugationModeButton.setManaged(showConjugation);
            applyPracticeModePillState(conjugationModeButton, PracticeMode.CONJUGATION, "study.mode.conjugation");
            if (!showConjugation && selectedPracticeMode == PracticeMode.CONJUGATION) {
                fsrsReviewModeButton.setSelected(true);
            }
        }
        if (listeningModeButton != null) {
            listeningModeButton.setVisible(true);
            listeningModeButton.setManaged(true);
        }
        applyPracticeModePillState(listeningModeButton, PracticeMode.LISTENING, "study.mode.listening");
    }

    private void applyPracticeModePillState(ToggleButton button, PracticeMode mode, String labelKey) {
        if (button == null) {
            return;
        }
        boolean registered = isPracticeModeRegistered(mode);
        String baseLabel = localizationManager.get(labelKey);
        button.getStyleClass().remove("study-mode-pill-coming-soon");
        if (registered) {
            button.setText(baseLabel);
            button.setTooltip(null);
        } else {
            button.setText(baseLabel);
            button.getStyleClass().add("study-mode-pill-coming-soon");
            button.setTooltip(new Tooltip(localizationManager.get("study.mode.comingSoon")));
        }
    }

    private void configureFsrsSubModeToggle() {
        flashcardModeButton.setToggleGroup(launcherModeGroup);
        dictationModeButton.setToggleGroup(launcherModeGroup);
        flashcardModeButton.setSelected(!dictationMode);
        dictationModeButton.setSelected(dictationMode);

        launcherModeGroup.selectedToggleProperty().addListener((obs, oldToggle, newToggle) -> {
            if (newToggle == null) {
                if (oldToggle != null) {
                    oldToggle.setSelected(true);
                } else {
                    flashcardModeButton.setSelected(true);
                }
                return;
            }
            dictationMode = newToggle == dictationModeButton;
            if (fsrsStudyPaneController != null) {
                fsrsStudyPaneController.setDictationMode(dictationMode);
            }
        });
    }

    private void syncFsrsSubModeToggle(boolean dictation) {
        if (flashcardModeButton == null || dictationModeButton == null) {
            return;
        }
        if (dictation) {
            dictationModeButton.setSelected(true);
        } else {
            flashcardModeButton.setSelected(true);
        }
    }

    private void configureCardScopeSelector() {
        scopeFsrsDueButton.setToggleGroup(cardScopeGroup);
        scopeAllActiveButton.setToggleGroup(cardScopeGroup);
        scopeStarredOnlyButton.setToggleGroup(cardScopeGroup);
        scopeUnmasteredOnlyButton.setToggleGroup(cardScopeGroup);

        scopeFsrsDueButton.setUserData(CardScope.FSRS_DUE);
        scopeAllActiveButton.setUserData(CardScope.ALL_ACTIVE);
        scopeStarredOnlyButton.setUserData(CardScope.STARRED_ONLY);
        scopeUnmasteredOnlyButton.setUserData(CardScope.UNMASTERED_ONLY);

        scopeFsrsDueButton.setSelected(true);
        cardScopeGroup.selectedToggleProperty().addListener((obs, oldToggle, newToggle) -> {
            if (newToggle == null) {
                if (oldToggle != null) {
                    oldToggle.setSelected(true);
                } else {
                    scopeFsrsDueButton.setSelected(true);
                }
                return;
            }
            selectedScope = (CardScope) newToggle.getUserData();
            updateLauncherQueueSummary();
        });
    }

    private void selectCardScope(CardScope scope) {
        selectedScope = scope == null ? CardScope.FSRS_DUE : scope;
        Toggle target = switch (selectedScope) {
            case FSRS_DUE -> scopeFsrsDueButton;
            case ALL_ACTIVE -> scopeAllActiveButton;
            case STARRED_ONLY -> scopeStarredOnlyButton;
            case UNMASTERED_ONLY -> scopeUnmasteredOnlyButton;
        };
        if (target != null) {
            target.setSelected(true);
        }
    }

    private void updateScopeControlsForSelectedMode() {
        if (scopeAllActiveButton == null) {
            return;
        }
        boolean lockToFsrsDue = selectedPracticeMode == null;
        Tooltip lockedTip = lockToFsrsDue
                ? new Tooltip(localizationManager.get("study.scope.fsrsLockedTooltip"))
                : null;
        scopeAllActiveButton.setDisable(lockToFsrsDue);
        scopeStarredOnlyButton.setDisable(lockToFsrsDue);
        scopeUnmasteredOnlyButton.setDisable(lockToFsrsDue);
        scopeAllActiveButton.setTooltip(lockedTip);
        scopeStarredOnlyButton.setTooltip(lockedTip);
        scopeUnmasteredOnlyButton.setTooltip(lockedTip);
    }

    private void configurePromptDirectionSelector() {
        directionTermToMeaningButton.setToggleGroup(promptDirectionGroup);
        directionMeaningToTermButton.setToggleGroup(promptDirectionGroup);
        directionTermToReadingButton.setToggleGroup(promptDirectionGroup);
        directionAudioToTermButton.setToggleGroup(promptDirectionGroup);

        directionTermToMeaningButton.setUserData(PromptDirection.TERM_TO_MEANING);
        directionMeaningToTermButton.setUserData(PromptDirection.MEANING_TO_TERM);
        directionTermToReadingButton.setUserData(PromptDirection.TERM_TO_READING);
        directionAudioToTermButton.setUserData(PromptDirection.AUDIO_TO_TERM);

        directionTermToMeaningButton.setSelected(true);
        promptDirectionGroup.selectedToggleProperty().addListener((obs, oldToggle, newToggle) -> {
            if (newToggle == null) {
                if (oldToggle != null) {
                    oldToggle.setSelected(true);
                } else {
                    directionTermToMeaningButton.setSelected(true);
                }
                return;
            }
            selectedDirection = (PromptDirection) newToggle.getUserData();
        });
    }

    private void updateDirectionControlsForLanguage() {
        if (directionTermToReadingButton == null || directionAudioToTermButton == null) {
            return;
        }
        // Chế độ Luyện chia thể và Luyện nghe câu có thiết lập chiều riêng nên ẩn hàng chọn chiều gợi ý chung
        if (promptDirectionRow != null) {
            boolean showDirectionRow = selectedPracticeMode != PracticeMode.CONJUGATION
                    && selectedPracticeMode != PracticeMode.LISTENING;
            promptDirectionRow.setVisible(showDirectionRow);
            promptDirectionRow.setManaged(showDirectionRow);
        }
        // Cách ly ngôn ngữ JA/EN: chỉ hiển thị chiều Thuật ngữ -> Cách đọc khi đang học tiếng Nhật
        boolean isJapanese = currentLearningLanguage == TargetLanguage.JA;
        directionTermToReadingButton.setVisible(isJapanese);
        directionTermToReadingButton.setManaged(isJapanese);
        if (!isJapanese && selectedDirection == PromptDirection.TERM_TO_READING) {
            selectedDirection = PromptDirection.TERM_TO_MEANING;
            directionTermToMeaningButton.setSelected(true);
        }

        // Gating Audio-First theo danh sách giọng đọc TTS khả dụng cho ngôn ngữ đang học
        directionAudioToTermButton.setDisable(!audioFirstVoiceAvailable);
        if (audioDirectionTooltip == null) {
            audioDirectionTooltip = new Tooltip();
            directionAudioToTermButton.setTooltip(audioDirectionTooltip);
        }
        if (!audioFirstVoiceAvailable) {
            audioDirectionTooltip.setText(localizationManager.get("study.direction.audioUnavailableTooltip"));
            if (selectedDirection == PromptDirection.AUDIO_TO_TERM) {
                selectedDirection = PromptDirection.TERM_TO_MEANING;
                directionTermToMeaningButton.setSelected(true);
            }
        } else {
            audioDirectionTooltip.setText(localizationManager.get("study.direction.audioFirstTooltip"));
        }
    }

    private PromptDirection resolveEffectiveDirection() {
        if (selectedDirection == PromptDirection.TERM_TO_READING && currentLearningLanguage != TargetLanguage.JA) {
            return PromptDirection.TERM_TO_MEANING;
        }
        if (selectedDirection == PromptDirection.AUDIO_TO_TERM && !audioFirstVoiceAvailable) {
            return PromptDirection.TERM_TO_MEANING;
        }
        return selectedDirection;
    }

    private void renderShortcutKeycaps() {
        if (shortcutKeycapsBox == null) {
            return;
        }
        shortcutKeycapsBox.getChildren().setAll(
                createKeycapHint("Space", localizationManager.get("study.launcher.shortcutFlip")),
                createKeycapHint("1-4", localizationManager.get("study.launcher.shortcutRate")),
                createKeycapHint("R", localizationManager.get("study.launcher.shortcutReplay")),
                createKeycapHint("S", localizationManager.get("study.star.shortcutHint")),
                createKeycapHint("Esc", localizationManager.get("study.launcher.shortcutExit"))
        );
    }

    private HBox createKeycapHint(String keyText, String description) {
        Label keyCap = new Label(keyText);
        keyCap.getStyleClass().add("shortcut-keycap");
        Label desc = new Label(description);
        desc.getStyleClass().add("muted-label");
        HBox item = new HBox(6, keyCap, desc);
        item.setAlignment(Pos.CENTER);
        return item;
    }

    private void configureIconsAndMotion() {
        startSessionButton.setGraphic(VectorIconHelper.createIcon(Icon.PLAY_SOLID, 13.0, "vector-icon-solid-white"));
        MotionHelper.installTactileFeedback(startSessionButton);
    }

    private void bindLocalizedLabels() {
        localizationManager.bind(launcherTitleLabel, "study.launcher.title");
        localizationManager.bind(launcherSubtitleLabel, "study.launcher.subtitle");
        localizationManager.bind(flashcardModeButton, "study.launcher.modeFlashcard");
        localizationManager.bind(dictationModeButton, "study.launcher.modeDictation");
        localizationManager.bind(cardScopeLabel, "study.scope.label");
        localizationManager.bind(scopeFsrsDueButton, "study.scope.fsrsDue");
        localizationManager.bind(scopeAllActiveButton, "study.scope.allActive");
        localizationManager.bind(scopeStarredOnlyButton, "study.scope.starredOnly");
        localizationManager.bind(scopeUnmasteredOnlyButton, "study.scope.unmasteredOnly");
        localizationManager.bind(promptDirectionLabel, "study.direction.label");
        localizationManager.bind(directionTermToMeaningButton, "study.direction.termToMeaning");
        localizationManager.bind(directionMeaningToTermButton, "study.direction.meaningToTerm");
        localizationManager.bind(directionTermToReadingButton, "study.direction.termToReading");
        localizationManager.bind(directionAudioToTermButton, "study.direction.audioToTerm");
        localizationManager.bind(launcherEmptyTitleLabel, "study.launcher.emptyTitle");
        localizationManager.bind(launcherEmptyDescriptionLabel, "study.launcher.emptyDescription");
        renderShortcutKeycaps();
    }

    private void showSingleDeckRequiredMessage() {
        showQueueMessage(localizationManager.get("study.mode.singleDeckOnly"));
    }

    private void showQueueMessage(String message) {
        queueSummaryLabel.setText(message);
        queueSummaryLabel.setVisible(true);
        queueSummaryLabel.setManaged(true);
    }

    private void hideQueueMessage() {
        queueSummaryLabel.setText("");
        queueSummaryLabel.setVisible(false);
        queueSummaryLabel.setManaged(false);
    }

    private void showLauncherTtsNotice() {
        if (launcherTtsNoticeBox == null) {
            return;
        }
        launcherTtsNoticeLabel.setText(
                localizationManager.get("listening.tts.noVoiceBanner", currentLearningLanguage.name()));
        launcherListeningSettingsLink.setText(localizationManager.get("listening.tts.openSettingsLink"));
        boolean hasSettingsLink = onNavigateSettings != null;
        launcherListeningSettingsLink.setVisible(hasSettingsLink);
        launcherListeningSettingsLink.setManaged(hasSettingsLink);
        launcherTtsNoticeBox.setVisible(true);
        launcherTtsNoticeBox.setManaged(true);
    }

    private void hideLauncherTtsNotice() {
        if (launcherTtsNoticeBox == null) {
            return;
        }
        launcherTtsNoticeBox.setVisible(false);
        launcherTtsNoticeBox.setManaged(false);
    }

    private void showLauncherPane() {
        if (launcherScrollPane != null) {
            launcherScrollPane.setVisible(true);
            launcherScrollPane.setManaged(true);
        }
        launcherPane.setVisible(true);
        launcherPane.setManaged(true);
        activeModeHost.setVisible(false);
        activeModeHost.setManaged(false);
    }

    private void showActiveModeHost() {
        if (launcherScrollPane != null) {
            launcherScrollPane.setVisible(false);
            launcherScrollPane.setManaged(false);
        }
        launcherPane.setVisible(false);
        launcherPane.setManaged(false);
        activeModeHost.setVisible(true);
        activeModeHost.setManaged(true);
    }

    private Window getWindow() {
        return rootPane != null && rootPane.getScene() != null ? rootPane.getScene().getWindow() : null;
    }

    private void showError(Throwable error) {
        String message = error == null || error.getMessage() == null
                ? localizationManager.get("common.error")
                : error.getMessage();
        DialogHelper.showError(getWindow(), message, localizationManager, themeManager);
    }

    private record DeckOption(
            Long deckId,
            Deck deck,
            int fsrsDueCount,
            int totalActiveCount,
            int starredCount
    ) {
    }

    private record LauncherLoadData(
            TargetLanguage learningLanguage,
            boolean hasTtsVoice,
            List<DeckOption> options
    ) {
    }
}
