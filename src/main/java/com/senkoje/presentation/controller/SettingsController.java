package com.senkoje.presentation.controller;

import com.senkoje.application.dto.TtsPreferences;
import com.senkoje.application.dto.TypingPreferences;
import com.senkoje.application.service.AppSettingsService;
import com.senkoje.application.service.FsrsOptimizationService;
import com.senkoje.application.service.FsrsOptimizationService.EligibilitySummary;
import com.senkoje.application.service.FsrsOptimizationService.OptimizationRunOutcome;
import com.senkoje.domain.fsrs.FsrsParameters;
import com.senkoje.domain.fsrs.optimizer.OptimizationResult;
import com.senkoje.domain.model.DeckSettings;
import com.senkoje.domain.model.FsrsParameterSet;
import com.senkoje.domain.model.FsrsParameterSet.Source;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.service.DeckSettingsValidator;
import com.senkoje.domain.service.DomainValidationException;
import com.senkoje.infrastructure.tts.TtsAvailability;
import com.senkoje.infrastructure.tts.TtsManager;
import com.senkoje.infrastructure.tts.TtsVoice;
import com.senkoje.presentation.i18n.LocalizationManager;
import com.senkoje.presentation.navigation.RefreshableView;
import com.senkoje.presentation.theme.MotionHelper;
import com.senkoje.presentation.theme.ThemeManager;
import com.senkoje.presentation.theme.VectorIconHelper;
import com.senkoje.presentation.theme.VectorIconHelper.Icon;
import com.senkoje.presentation.util.BackgroundTaskExecutor;
import com.senkoje.presentation.util.DialogHelper;
import java.nio.file.Path;
import java.text.NumberFormat;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiPredicate;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Slider;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import javafx.util.StringConverter;

/**
 * Bộ điều khiển màn hình Cài đặt quản lý ngôn ngữ giao diện, chế độ tối/sáng,
 * cấu hình TTS ngoại tuyến, thông số FSRS-6 mặc định, điểm vào sao lưu/khôi phục và thông tin ứng dụng.
 */
public class SettingsController implements RefreshableView {

    public static final String KEY_SRS_RETENTION = "srs.default.desired_retention";
    public static final String KEY_SRS_MAX_INTERVAL = "srs.default.maximum_interval";
    public static final String KEY_SRS_NEW_CARDS = "srs.default.new_cards_per_day";
    public static final String KEY_SRS_MAX_REVIEWS = "srs.default.maximum_reviews_per_day";
    public static final String KEY_SRS_LEARNING_STEPS = "srs.default.learning_steps";
    public static final String KEY_SRS_RELEARNING_STEPS = "srs.default.relearning_steps";
    public static final String KEY_SRS_ENABLE_FUZZING = "srs.default.enable_fuzzing";

    private static final DeckSettingsValidator SRS_VALIDATOR = new DeckSettingsValidator();
    private static final DateTimeFormatter HISTORY_TIME_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());

    private final AppSettingsService appSettingsService;
    private final TtsManager ttsManager;
    private final FsrsOptimizationService fsrsOptimizationService;
    private final LocalizationManager localizationManager;
    private final ThemeManager themeManager;
    private final BackgroundTaskExecutor backgroundTaskExecutor;
    private final Path databasePath;

    private boolean loadingControls = false;
    private final ToggleGroup tabGroup = new ToggleGroup();

    // Trạng thái điều phối bất đồng bộ và hủy hợp tác cho mục Cá nhân hóa FSRS-6
    private final AtomicLong personalizationLoadGeneration = new AtomicLong(0L);
    private final AtomicLong optimizationGeneration = new AtomicLong(0L);
    private volatile AtomicBoolean activeOptimizationCancelFlag;
    private boolean optimizationRunning = false;
    private double latestOptimizationProgress = 0.0;
    private TargetLanguage personalizationLanguage = TargetLanguage.JA;
    private String latestActiveParameterVersion = FsrsParameters.DEFAULT_PARAMETER_VERSION;
    private EligibilitySummary latestEligibility;
    private List<FsrsParameterSet> latestHistory = List.of();
    private OptimizationRunOutcome latestOptimizationOutcome;
    private BiPredicate<String, String> confirmationHandler;

    @FXML
    private VBox settingsRootPane;
    @FXML
    private ScrollPane settingsScrollPane;

    @FXML
    private ToggleButton appearanceTabButton;
    @FXML
    private ToggleButton dictionaryTabButton;
    @FXML
    private ToggleButton ttsTabButton;
    @FXML
    private ToggleButton srsTabButton;

    @FXML
    private VBox appearanceTabPane;
    @FXML
    private VBox dictionaryTabPane;
    @FXML
    private VBox ttsTabPane;
    @FXML
    private VBox srsTabPane;

    @FXML
    private Region statusDot;
    @FXML
    private Button resetDefaultsButton;
    @FXML
    private Button saveAllButton;

    @FXML
    private Label titleLabel;
    @FXML
    private Label subtitleLabel;
    @FXML
    private Label statusMessageLabel;

    @FXML
    private Label appearanceSectionLabel;
    @FXML
    private Label learningLanguageFieldLabel;
    @FXML
    private Label learningLanguageHintLabel;
    @FXML
    private ComboBox<TargetLanguage> learningLanguageComboBox;
    @FXML
    private Label languageFieldLabel;
    @FXML
    private ComboBox<String> languageComboBox;
    @FXML
    private Label themeFieldLabel;
    @FXML
    private ComboBox<String> themeComboBox;

    @FXML
    private VBox kanjiHeaderRow;
    @FXML
    private HBox kanjiToggleRow;
    @FXML
    private Label kanjiSectionLabel;
    @FXML
    private Label kanjiNoteLabel;
    @FXML
    private CheckBox onlineKanjiLookupCheckBox;

    @FXML
    private CheckBox onlineDictionaryLookupCheckBox;

    @FXML
    private Label ttsSectionLabel;
    @FXML
    private CheckBox ttsEnabledCheckBox;
    @FXML
    private Label ttsProviderFieldLabel;
    @FXML
    private ComboBox<String> ttsProviderComboBox;
    @FXML
    private Label speechRateFieldLabel;
    @FXML
    private Slider speechRateSlider;
    @FXML
    private HBox jaVoiceRow;
    @FXML
    private Label jaVoiceFieldLabel;
    @FXML
    private ComboBox<VoiceOption> jaVoiceComboBox;
    @FXML
    private Button previewJaVoiceButton;
    @FXML
    private HBox enVoiceRow;
    @FXML
    private Label enVoiceFieldLabel;
    @FXML
    private ComboBox<VoiceOption> enVoiceComboBox;
    @FXML
    private Button previewEnVoiceButton;
    @FXML
    private Label ttsAvailabilityStatusLabel;
    @FXML
    private Button testTtsButton;

    @FXML
    private Label typingSectionLabel;
    @FXML
    private Label typingNoteLabel;
    @FXML
    private CheckBox typingEnCaseInsensitiveCheckBox;
    @FXML
    private CheckBox typingEnIgnorePunctuationCheckBox;
    @FXML
    private CheckBox typingStrictMatchingCheckBox;

    @FXML
    private Label srsSectionLabel;
    @FXML
    private Label srsNoteLabel;
    @FXML
    private Label retentionFieldLabel;
    @FXML
    private TextField retentionField;
    @FXML
    private Label maxIntervalFieldLabel;
    @FXML
    private TextField maxIntervalField;
    @FXML
    private Label newCardsFieldLabel;
    @FXML
    private TextField newCardsField;
    @FXML
    private Label maxReviewsFieldLabel;
    @FXML
    private TextField maxReviewsField;
    @FXML
    private Label learningStepsFieldLabel;
    @FXML
    private TextField learningStepsField;
    @FXML
    private Label relearningStepsFieldLabel;
    @FXML
    private TextField relearningStepsField;
    @FXML
    private CheckBox fuzzingCheckBox;

    @FXML
    private VBox fsrsPersonalizationSection;
    @FXML
    private Label fsrsPersonalizationTitleLabel;
    @FXML
    private Label fsrsPersonalizationSubtitleLabel;
    @FXML
    private Label fsrsPersonalizationLangBadge;
    @FXML
    private VBox fsrsPersonalizationStatusBox;
    @FXML
    private Label fsrsActiveVersionLabel;
    @FXML
    private Label fsrsActiveModeBadge;
    @FXML
    private Label fsrsActiveVersionValue;
    @FXML
    private Label fsrsEligibilityLabel;
    @FXML
    private Label fsrsEligibilityValue;
    @FXML
    private Label fsrsEligibilityHintLabel;
    @FXML
    private Button optimizeFsrsButton;
    @FXML
    private Button cancelOptimizeFsrsButton;
    @FXML
    private Button resetFsrsParametersButton;
    @FXML
    private VBox fsrsOptimizeProgressBox;
    @FXML
    private Label fsrsOptimizeProgressLabel;
    @FXML
    private ProgressBar fsrsOptimizeProgressBar;
    @FXML
    private VBox fsrsOptimizeResultCard;
    @FXML
    private Label fsrsResultTitleLabel;
    @FXML
    private Label fsrsResultStatusBadge;
    @FXML
    private Label fsrsResultVersionLabel;
    @FXML
    private Label fsrsResultLogLossLabel;
    @FXML
    private Label fsrsResultRmseLabel;
    @FXML
    private Label fsrsResultDatasetLabel;
    @FXML
    private Label fsrsResultHintLabel;
    @FXML
    private Button applyOptimizedFsrsButton;
    @FXML
    private Button discardOptimizedFsrsButton;
    @FXML
    private VBox fsrsHistorySection;
    @FXML
    private Label fsrsHistoryTitleLabel;
    @FXML
    private Label fsrsHistoryEmptyLabel;
    @FXML
    private VBox fsrsHistoryListContainer;

    @FXML
    private Label backupSectionLabel;
    @FXML
    private Label databasePathFieldLabel;
    @FXML
    private Label databasePathValueLabel;
    @FXML
    private Button backupButton;
    @FXML
    private Button restoreButton;
    @FXML
    private Label backupNoticeLabel;

    @FXML
    private Label aboutSectionLabel;
    @FXML
    private Label aboutNameLabel;
    @FXML
    private Label aboutVersionLabel;
    @FXML
    private Label aboutAuthorLabel;
    @FXML
    private Label aboutLicenseLabel;
    @FXML
    private Label aboutLicenseValueLabel;
    @FXML
    private Label aboutRuntimeLabel;
    @FXML
    private Label aboutRuntimeValueLabel;

    /**
     * Khởi tạo bộ điều khiển màn hình Cài đặt.
     *
     * @param appSettingsService dịch vụ cài đặt ứng dụng
     * @param localizationManager trình quản lý đa ngôn ngữ
     * @param themeManager trình quản lý chủ đề
     * @param backgroundTaskExecutor bộ thực thi tác vụ nền
     * @param databasePath đường dẫn tệp cơ sở dữ liệu SQLite đang dùng
     */
    public SettingsController(
            AppSettingsService appSettingsService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            Path databasePath
    ) {
        this(appSettingsService, null, localizationManager, themeManager, backgroundTaskExecutor, databasePath);
    }

    /**
     * Khởi tạo bộ điều khiển màn hình Cài đặt kèm trình điều phối TTS ngoại tuyến (tương thích ngược).
     *
     * @param appSettingsService dịch vụ cài đặt ứng dụng
     * @param ttsManager trình điều phối TTS ngoại tuyến (có thể null khi kiểm thử độc lập)
     * @param localizationManager trình quản lý đa ngôn ngữ
     * @param themeManager trình quản lý chủ đề
     * @param backgroundTaskExecutor bộ thực thi tác vụ nền
     * @param databasePath đường dẫn tệp cơ sở dữ liệu SQLite đang dùng
     */
    public SettingsController(
            AppSettingsService appSettingsService,
            TtsManager ttsManager,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            Path databasePath
    ) {
        this(
                appSettingsService,
                ttsManager,
                null,
                localizationManager,
                themeManager,
                backgroundTaskExecutor,
                databasePath
        );
    }

    /**
     * Khởi tạo bộ điều khiển màn hình Cài đặt đầy đủ gồm trình điều phối TTS và dịch vụ tối ưu FSRS-6.
     *
     * @param appSettingsService dịch vụ cài đặt ứng dụng
     * @param ttsManager trình điều phối TTS ngoại tuyến (có thể null khi kiểm thử độc lập)
     * @param fsrsOptimizationService dịch vụ tối ưu hóa và cá nhân hóa bộ tham số FSRS-6 (có thể null)
     * @param localizationManager trình quản lý đa ngôn ngữ
     * @param themeManager trình quản lý chủ đề
     * @param backgroundTaskExecutor bộ thực thi tác vụ nền
     * @param databasePath đường dẫn tệp cơ sở dữ liệu SQLite đang dùng
     */
    public SettingsController(
            AppSettingsService appSettingsService,
            TtsManager ttsManager,
            FsrsOptimizationService fsrsOptimizationService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            Path databasePath
    ) {
        this.appSettingsService = Objects.requireNonNull(
                appSettingsService, "appSettingsService must not be null");
        this.ttsManager = ttsManager;
        this.fsrsOptimizationService = fsrsOptimizationService;
        this.localizationManager = Objects.requireNonNull(
                localizationManager, "localizationManager must not be null");
        this.themeManager = Objects.requireNonNull(themeManager, "themeManager must not be null");
        this.backgroundTaskExecutor = Objects.requireNonNull(
                backgroundTaskExecutor, "backgroundTaskExecutor must not be null");
        this.databasePath = Objects.requireNonNull(databasePath, "databasePath must not be null");
    }

    /**
     * Thiết lập bộ xử lý xác nhận tùy chỉnh (hữu ích cho kiểm thử giao diện headless không chặn modal).
     *
     * @param confirmationHandler hàm nhận (tiêu đề, nội dung) và trả về true nếu xác nhận
     */
    public void setConfirmationHandler(BiPredicate<String, String> confirmationHandler) {
        this.confirmationHandler = confirmationHandler;
    }

    /**
     * Hủy an toàn tiến trình tối ưu hóa FSRS-6 đang chạy (nếu có) khi rời khỏi màn hình Cài đặt hoặc đổi ngôn ngữ học.
     */
    public void cancelPendingOptimization() {
        AtomicBoolean cancelFlag = activeOptimizationCancelFlag;
        if (cancelFlag != null) {
            cancelFlag.set(true);
        }
        optimizationGeneration.incrementAndGet();
        if (optimizationRunning) {
            optimizationRunning = false;
            latestOptimizationProgress = 0.0;
            activeOptimizationCancelFlag = null;
            updateOptimizationRunningControls();
            showStatus(localizationManager.get("settings.fsrs.personalization.status.cancelled"), false);
        }
    }

    @FXML
    private void initialize() {
        testTtsButton.setGraphic(VectorIconHelper.createIcon(Icon.SPEAKER, 15.0));
        if (previewJaVoiceButton != null) {
            previewJaVoiceButton.setGraphic(VectorIconHelper.createIcon(Icon.SPEAKER, 14.0));
        }
        if (previewEnVoiceButton != null) {
            previewEnVoiceButton.setGraphic(VectorIconHelper.createIcon(Icon.SPEAKER, 14.0));
        }
        saveAllButton.setGraphic(VectorIconHelper.createIcon(Icon.CHECK, 15.0, "vector-icon-white"));
        backupButton.setGraphic(VectorIconHelper.createIcon(Icon.FOLDER, 15.0));
        restoreButton.setGraphic(VectorIconHelper.createIcon(Icon.REFRESH, 15.0));
        MotionHelper.installTactileFeedback(saveAllButton);
        configureFsrsPersonalizationControls();
        configureTabs();
        bindLocalizedLabels();
        configureSelectors();
        databasePathValueLabel.setText(databasePath.toString());
        String javaVersion = System.getProperty("java.version", "25");
        String javafxVersion = System.getProperty("javafx.runtime.version", "25");
        aboutRuntimeValueLabel.setText("Java " + javaVersion + " / JavaFX " + javafxVersion);

        speechRateSlider.valueProperty().addListener((obs, oldVal, newVal) -> updateSpeechRateLabel());
        localizationManager.localeProperty().addListener((obs, oldVal, newVal) -> {
            updateSpeechRateLabel();
            refreshComboBoxDisplays();
            renderFsrsPersonalizationView();
        });
        if (settingsRootPane != null) {
            // Hủy an toàn mọi phiên tối ưu hóa đang chạy nếu màn hình Cài đặt bị gỡ khỏi Scene
            settingsRootPane.sceneProperty().addListener((obs, oldScene, newScene) -> {
                if (newScene == null) {
                    cancelPendingOptimization();
                }
            });
        }
        updateSpeechRateLabel();
        showStatus(localizationManager.get("settings.status.ready"), false);
    }

    private void configureTabs() {
        appearanceTabButton.setToggleGroup(tabGroup);
        dictionaryTabButton.setToggleGroup(tabGroup);
        ttsTabButton.setToggleGroup(tabGroup);
        srsTabButton.setToggleGroup(tabGroup);
        tabGroup.selectedToggleProperty().addListener((obs, oldToggle, newToggle) -> {
            if (newToggle == null) {
                if (oldToggle != null) {
                    oldToggle.setSelected(true);
                } else {
                    appearanceTabButton.setSelected(true);
                }
                return;
            }
            updateActiveTabPane();
            // Khi chuyển sang tab TTS, xóa bộ nhớ đệm và quét lại giọng đọc hệ điều hành mới nhất
            if (newToggle == ttsTabButton && !loadingControls) {
                refreshTtsVoicesOnTabActivation();
            } else if (newToggle == srsTabButton && !loadingControls) {
                refreshFsrsPersonalizationAsync(resolveCurrentLearningLanguage());
            }
        });
        // Mặc định mở Tab 1 (Giao diện & Ngôn ngữ) khi người dùng truy cập màn hình Cài đặt
        appearanceTabButton.setSelected(true);
        updateActiveTabPane();
    }

    private void updateActiveTabPane() {
        setPaneVisible(appearanceTabPane, appearanceTabButton.isSelected());
        setPaneVisible(dictionaryTabPane, dictionaryTabButton.isSelected());
        setPaneVisible(ttsTabPane, ttsTabButton.isSelected());
        setPaneVisible(srsTabPane, srsTabButton.isSelected());
    }

    private void setPaneVisible(VBox pane, boolean visible) {
        if (pane != null) {
            pane.setVisible(visible);
            pane.setManaged(visible);
        }
    }

    @FXML
    private void handleSaveAll() {
        try {
            DeckSettings candidate = new DeckSettings(
                    null,
                    Double.parseDouble(retentionField.getText().trim()),
                    Integer.parseInt(maxIntervalField.getText().trim()),
                    Integer.parseInt(newCardsField.getText().trim()),
                    Integer.parseInt(maxReviewsField.getText().trim()),
                    learningStepsField.getText().trim(),
                    relearningStepsField.getText().trim(),
                    fuzzingCheckBox.isSelected()
            );
            SRS_VALIDATOR.validate(candidate);

            double roundedRate = Math.round(speechRateSlider.getValue() * 10.0) / 10.0;
            String selectedJaVoice = jaVoiceComboBox.getValue() == null ? "" : jaVoiceComboBox.getValue().id();
            String selectedEnVoice = enVoiceComboBox.getValue() == null ? "" : enVoiceComboBox.getValue().id();
            TtsPreferences ttsPrefs = new TtsPreferences(
                    ttsEnabledCheckBox.isSelected(),
                    ttsProviderComboBox.getValue(),
                    roundedRate,
                    selectedJaVoice,
                    selectedEnVoice
            );
            TypingPreferences typingPrefs = new TypingPreferences(
                    typingEnCaseInsensitiveCheckBox.isSelected(),
                    typingEnIgnorePunctuationCheckBox.isSelected(),
                    typingStrictMatchingCheckBox.isSelected()
            );

            backgroundTaskExecutor.runAsyncVoid(() -> {
                appSettingsService.saveTtsPreferences(ttsPrefs);
                appSettingsService.saveTypingPreferences(typingPrefs);
                appSettingsService.setRawSetting(KEY_SRS_RETENTION, Double.toString(candidate.desiredRetention()));
                appSettingsService.setRawSetting(KEY_SRS_MAX_INTERVAL, Integer.toString(candidate.maximumInterval()));
                appSettingsService.setRawSetting(KEY_SRS_NEW_CARDS, Integer.toString(candidate.newCardsPerDay()));
                appSettingsService.setRawSetting(KEY_SRS_MAX_REVIEWS,
                        Integer.toString(candidate.maximumReviewsPerDay()));
                appSettingsService.setRawSetting(KEY_SRS_LEARNING_STEPS, candidate.learningSteps());
                appSettingsService.setRawSetting(KEY_SRS_RELEARNING_STEPS, candidate.relearningSteps());
                appSettingsService.setRawSetting(KEY_SRS_ENABLE_FUZZING, Boolean.toString(candidate.enableFuzzing()));
            }, () -> {
                showStatus(localizationManager.get("settings.saved"), false);
                refreshTtsAvailabilityStatus();
            }, error -> showStatus(extractErrorMessage(error), true));
        } catch (NumberFormatException exception) {
            showStatus(localizationManager.get("deckSettings.validation.invalidNumber"), true);
        } catch (DomainValidationException exception) {
            showStatus(String.join("; ", exception.getErrors()), true);
        }
    }

    @FXML
    private void handleResetDefaults() {
        loadingControls = true;
        try {
            ttsEnabledCheckBox.setSelected(true);
            ttsProviderComboBox.setValue("system");
            speechRateSlider.setValue(1.0);
            applyVoiceChoices(jaVoiceComboBox, List.of(), "");
            applyVoiceChoices(enVoiceComboBox, List.of(), "");

            typingEnCaseInsensitiveCheckBox.setSelected(true);
            typingEnIgnorePunctuationCheckBox.setSelected(true);
            typingStrictMatchingCheckBox.setSelected(false);

            retentionField.setText(Double.toString(DeckSettings.DEFAULT_DESIRED_RETENTION));
            maxIntervalField.setText(Integer.toString(DeckSettings.DEFAULT_MAXIMUM_INTERVAL));
            newCardsField.setText(Integer.toString(DeckSettings.DEFAULT_NEW_CARDS_PER_DAY));
            maxReviewsField.setText(Integer.toString(DeckSettings.DEFAULT_MAXIMUM_REVIEWS_PER_DAY));
            learningStepsField.setText(DeckSettings.DEFAULT_LEARNING_STEPS);
            relearningStepsField.setText(DeckSettings.DEFAULT_RELEARNING_STEPS);
            fuzzingCheckBox.setSelected(DeckSettings.DEFAULT_ENABLE_FUZZING);
            updateSpeechRateLabel();
        } finally {
            loadingControls = false;
        }
        handleSaveAll();
    }

    @FXML
    private void handleSaveTts() {
        double roundedRate = Math.round(speechRateSlider.getValue() * 10.0) / 10.0;
        String selectedJaVoice = jaVoiceComboBox.getValue() == null ? "" : jaVoiceComboBox.getValue().id();
        String selectedEnVoice = enVoiceComboBox.getValue() == null ? "" : enVoiceComboBox.getValue().id();
        TtsPreferences prefs = new TtsPreferences(
                ttsEnabledCheckBox.isSelected(),
                ttsProviderComboBox.getValue(),
                roundedRate,
                selectedJaVoice,
                selectedEnVoice
        );
        backgroundTaskExecutor.runAsyncVoid(
                () -> appSettingsService.saveTtsPreferences(prefs),
                () -> {
                    showStatus(localizationManager.get("settings.saved"), false);
                    refreshTtsAvailabilityStatus();
                },
                error -> showStatus(extractErrorMessage(error), true)
        );
    }

    @FXML
    private void handleTestTts() {
        if (ttsManager == null) {
            showStatus(localizationManager.get("tts.status.disabled"), true);
            return;
        }
        testTtsButton.setDisable(true);
        TargetLanguage activeLang = appSettingsService.getLearningLanguage();
        VoiceOption activeOption = activeLang == TargetLanguage.EN
                ? enVoiceComboBox.getValue()
                : jaVoiceComboBox.getValue();
        String sampleText = buildVoicePreviewText(activeLang, activeOption, resolveDefaultVoiceLabel(activeLang));
        String providerId = ttsProviderComboBox.getValue();
        double rate = speechRateSlider.getValue();
        String voiceId = activeOption == null ? "" : activeOption.id();
        backgroundTaskExecutor.runAsync(
                () -> ttsManager.previewVoice(providerId, sampleText, activeLang, rate, voiceId),
                result -> {
                    testTtsButton.setDisable(false);
                    showStatus(localizationManager.get(result.statusCode()), !result.succeeded());
                },
                error -> {
                    testTtsButton.setDisable(false);
                    showStatus(extractErrorMessage(error), true);
                }
        );
    }

    @FXML
    private void handlePreviewJaVoice() {
        previewVoiceSelection(TargetLanguage.JA, jaVoiceComboBox.getValue(), previewJaVoiceButton);
    }

    @FXML
    private void handlePreviewEnVoice() {
        previewVoiceSelection(TargetLanguage.EN, enVoiceComboBox.getValue(), previewEnVoiceButton);
    }

    private void previewVoiceSelection(TargetLanguage language, VoiceOption option, Button triggerButton) {
        if (ttsManager == null) {
            showStatus(localizationManager.get("tts.status.disabled"), true);
            return;
        }
        String providerId = ttsProviderComboBox.getValue();
        double rate = speechRateSlider.getValue();
        String voiceId = option == null ? "" : option.id();
        String previewText = buildVoicePreviewText(language, option, resolveDefaultVoiceLabel(language));
        if (triggerButton != null) {
            triggerButton.setDisable(true);
        }
        backgroundTaskExecutor.runAsync(
                () -> ttsManager.previewVoice(providerId, previewText, language, rate, voiceId),
                result -> {
                    if (triggerButton != null) {
                        triggerButton.setDisable(false);
                    }
                    showStatus(localizationManager.get(result.statusCode()), !result.succeeded());
                },
                error -> {
                    if (triggerButton != null) {
                        triggerButton.setDisable(false);
                    }
                    showStatus(extractErrorMessage(error), true);
                }
        );
    }

    /**
     * Xây dựng câu giới thiệu mẫu khi nghe thử giọng đọc trong Cài đặt theo ngôn ngữ đích và tên giọng đang chọn.
     *
     * @param language ngôn ngữ đích (EN hoặc JA)
     * @param option tùy chọn giọng đọc đang chọn (có thể null hoặc mặc định hệ thống)
     * @param defaultVoiceLabel tên hiển thị mặc định khi người dùng chọn giọng hệ thống
     * @return chuỗi câu mẫu để phát âm thử
     */
    public static String buildVoicePreviewText(
            TargetLanguage language,
            VoiceOption option,
            String defaultVoiceLabel
    ) {
        String voiceName;
        if (option != null && !option.isSystemDefault()
                && option.displayName() != null && !option.displayName().isBlank()) {
            voiceName = option.displayName().trim();
        } else if (defaultVoiceLabel != null && !defaultVoiceLabel.isBlank()) {
            voiceName = defaultVoiceLabel.trim();
        } else {
            voiceName = "SenkoJE";
        }
        if (language == TargetLanguage.EN) {
            return "Hello, I am " + voiceName + ", nice to meet you.";
        }
        return "こんにちは、" + voiceName + "です。よろしくお願いします。";
    }

    private String resolveDefaultVoiceLabel(TargetLanguage language) {
        return localizationManager.get(language == TargetLanguage.EN
                ? "settings.tts.defaultVoiceNameEn"
                : "settings.tts.defaultVoiceNameJa");
    }

    @FXML
    private void handleSaveTyping() {
        TypingPreferences prefs = new TypingPreferences(
                typingEnCaseInsensitiveCheckBox.isSelected(),
                typingEnIgnorePunctuationCheckBox.isSelected(),
                typingStrictMatchingCheckBox.isSelected()
        );
        backgroundTaskExecutor.runAsyncVoid(
                () -> appSettingsService.saveTypingPreferences(prefs),
                () -> showStatus(localizationManager.get("settings.saved"), false),
                error -> showStatus(extractErrorMessage(error), true)
        );
    }

    @FXML
    private void handleSaveSrsDefaults() {
        try {
            DeckSettings candidate = new DeckSettings(
                    null,
                    Double.parseDouble(retentionField.getText().trim()),
                    Integer.parseInt(maxIntervalField.getText().trim()),
                    Integer.parseInt(newCardsField.getText().trim()),
                    Integer.parseInt(maxReviewsField.getText().trim()),
                    learningStepsField.getText().trim(),
                    relearningStepsField.getText().trim(),
                    fuzzingCheckBox.isSelected()
            );
            SRS_VALIDATOR.validate(candidate);

            backgroundTaskExecutor.runAsyncVoid(() -> {
                appSettingsService.setRawSetting(KEY_SRS_RETENTION, Double.toString(candidate.desiredRetention()));
                appSettingsService.setRawSetting(KEY_SRS_MAX_INTERVAL, Integer.toString(candidate.maximumInterval()));
                appSettingsService.setRawSetting(KEY_SRS_NEW_CARDS, Integer.toString(candidate.newCardsPerDay()));
                appSettingsService.setRawSetting(KEY_SRS_MAX_REVIEWS,
                        Integer.toString(candidate.maximumReviewsPerDay()));
                appSettingsService.setRawSetting(KEY_SRS_LEARNING_STEPS, candidate.learningSteps());
                appSettingsService.setRawSetting(KEY_SRS_RELEARNING_STEPS, candidate.relearningSteps());
                appSettingsService.setRawSetting(KEY_SRS_ENABLE_FUZZING, Boolean.toString(candidate.enableFuzzing()));
            }, () -> showStatus(localizationManager.get("settings.saved"), false),
                    error -> showStatus(extractErrorMessage(error), true));
        } catch (NumberFormatException exception) {
            showStatus(localizationManager.get("deckSettings.validation.invalidNumber"), true);
        } catch (DomainValidationException exception) {
            showStatus(String.join("; ", exception.getErrors()), true);
        }
    }

    @FXML
    private void handleBackupEntryPoint() {
        DialogHelper.showInfo(
                getWindow(),
                localizationManager.get("settings.backup.action.backup"),
                localizationManager.get("settings.backup.phaseNotice"),
                themeManager
        );
    }

    @FXML
    private void handleRestoreEntryPoint() {
        DialogHelper.showInfo(
                getWindow(),
                localizationManager.get("settings.backup.action.restore"),
                localizationManager.get("settings.backup.phaseNotice"),
                themeManager
        );
    }

    @Override
    public void refresh() {
        backgroundTaskExecutor.runAsync(() -> new LoadedSettings(
                appSettingsService.getInterfaceLanguage(),
                appSettingsService.getLearningLanguage(),
                appSettingsService.getTheme(),
                appSettingsService.isOnlineKanjiLookupEnabled(),
                appSettingsService.isOnlineDictionaryLookupEnabled(),
                appSettingsService.getTtsPreferences(),
                appSettingsService.getTypingPreferences(),
                appSettingsService.getRawSetting(KEY_SRS_RETENTION)
                        .orElse(Double.toString(DeckSettings.DEFAULT_DESIRED_RETENTION)),
                appSettingsService.getRawSetting(KEY_SRS_MAX_INTERVAL)
                        .orElse(Integer.toString(DeckSettings.DEFAULT_MAXIMUM_INTERVAL)),
                appSettingsService.getRawSetting(KEY_SRS_NEW_CARDS)
                        .orElse(Integer.toString(DeckSettings.DEFAULT_NEW_CARDS_PER_DAY)),
                appSettingsService.getRawSetting(KEY_SRS_MAX_REVIEWS)
                        .orElse(Integer.toString(DeckSettings.DEFAULT_MAXIMUM_REVIEWS_PER_DAY)),
                appSettingsService.getRawSetting(KEY_SRS_LEARNING_STEPS)
                        .orElse(DeckSettings.DEFAULT_LEARNING_STEPS),
                appSettingsService.getRawSetting(KEY_SRS_RELEARNING_STEPS)
                        .orElse(DeckSettings.DEFAULT_RELEARNING_STEPS),
                Boolean.parseBoolean(appSettingsService.getRawSetting(KEY_SRS_ENABLE_FUZZING)
                        .orElse(Boolean.toString(DeckSettings.DEFAULT_ENABLE_FUZZING)))
        ), this::applyLoadedSettings, error -> showStatus(extractErrorMessage(error), true));
    }

    private void applyLoadedSettings(LoadedSettings loaded) {
        loadingControls = true;
        try {
            languageComboBox.setValue(loaded.language());
            if (learningLanguageComboBox != null) {
                learningLanguageComboBox.setValue(loaded.learningLanguage());
            }
            themeComboBox.setValue(loaded.theme());
            applyLearningLanguageVisibility(loaded.learningLanguage());
            if (onlineKanjiLookupCheckBox != null) {
                onlineKanjiLookupCheckBox.setSelected(loaded.onlineKanjiLookupEnabled());
            }
            if (onlineDictionaryLookupCheckBox != null) {
                onlineDictionaryLookupCheckBox.setSelected(loaded.onlineDictionaryLookupEnabled());
            }

            ttsEnabledCheckBox.setSelected(loaded.tts().enabled());
            ttsProviderComboBox.setValue(loaded.tts().provider());
            speechRateSlider.setValue(loaded.tts().speechRate());
            applyVoiceChoices(jaVoiceComboBox, List.of(), loaded.tts().japaneseVoice());
            applyVoiceChoices(enVoiceComboBox, List.of(), loaded.tts().englishVoice());

            typingEnCaseInsensitiveCheckBox.setSelected(loaded.typing().caseInsensitiveEnglish());
            typingEnIgnorePunctuationCheckBox.setSelected(loaded.typing().ignoreEnglishPunctuation());
            typingStrictMatchingCheckBox.setSelected(loaded.typing().strictCharacterMatching());

            retentionField.setText(loaded.srsRetention());
            maxIntervalField.setText(loaded.srsMaxInterval());
            newCardsField.setText(loaded.srsNewCards());
            maxReviewsField.setText(loaded.srsMaxReviews());
            learningStepsField.setText(loaded.srsLearningSteps());
            relearningStepsField.setText(loaded.srsRelearningSteps());
            fuzzingCheckBox.setSelected(loaded.srsEnableFuzzing());
            updateSpeechRateLabel();
            refreshTtsAvailabilityStatus();
            loadVoicesForProviderAsync(
                    loaded.tts().provider(),
                    loaded.tts().japaneseVoice(),
                    loaded.tts().englishVoice(),
                    true
            );
            if (personalizationLanguage != loaded.learningLanguage()) {
                cancelPendingOptimization();
                latestOptimizationOutcome = null;
            }
            personalizationLanguage = loaded.learningLanguage();
            refreshFsrsPersonalizationAsync(loaded.learningLanguage());
        } finally {
            loadingControls = false;
        }
    }

    private void bindLocalizedLabels() {
        localizationManager.bind(titleLabel, "settings.title");
        localizationManager.bind(subtitleLabel, "settings.subtitle");

        localizationManager.bind(appearanceTabButton, "settings.tab.appearance");
        localizationManager.bind(dictionaryTabButton, "settings.tab.dictionary");
        localizationManager.bind(ttsTabButton, "settings.tab.tts");
        localizationManager.bind(srsTabButton, "settings.tab.srs");
        localizationManager.bind(resetDefaultsButton, "settings.action.resetDefaults");
        localizationManager.bind(saveAllButton, "settings.action.saveAll");

        localizationManager.bind(appearanceSectionLabel, "settings.section.appearance");
        if (learningLanguageFieldLabel != null) {
            localizationManager.bind(learningLanguageFieldLabel, "settings.field.learningLanguage");
        }
        if (learningLanguageHintLabel != null) {
            localizationManager.bind(learningLanguageHintLabel, "settings.field.learningLanguageHint");
        }
        localizationManager.bind(languageFieldLabel, "settings.field.language");
        localizationManager.bind(themeFieldLabel, "settings.field.theme");

        if (kanjiSectionLabel != null) {
            localizationManager.bind(kanjiSectionLabel, "settings.section.kanji");
        }
        if (kanjiNoteLabel != null) {
            localizationManager.bind(kanjiNoteLabel, "settings.kanji.note");
        }
        if (onlineKanjiLookupCheckBox != null) {
            localizationManager.bind(onlineKanjiLookupCheckBox, "settings.kanji.onlineLookupEnabled");
        }
        if (onlineDictionaryLookupCheckBox != null) {
            localizationManager.bind(onlineDictionaryLookupCheckBox, "settings.dictionary.onlineLookupEnabled");
        }

        localizationManager.bind(ttsSectionLabel, "settings.section.tts");
        localizationManager.bind(ttsEnabledCheckBox, "settings.field.ttsEnabled");
        localizationManager.bind(ttsProviderFieldLabel, "settings.field.ttsProvider");
        localizationManager.bind(jaVoiceFieldLabel, "settings.field.jaVoice");
        localizationManager.bind(enVoiceFieldLabel, "settings.field.enVoice");
        if (previewJaVoiceButton != null) {
            localizationManager.bind(previewJaVoiceButton, "settings.tts.previewVoice");
        }
        if (previewEnVoiceButton != null) {
            localizationManager.bind(previewEnVoiceButton, "settings.tts.previewVoice");
        }
        localizationManager.bind(testTtsButton, "settings.tts.test");

        localizationManager.bind(typingSectionLabel, "settings.section.typing");
        localizationManager.bind(typingNoteLabel, "settings.typing.note");
        localizationManager.bind(typingEnCaseInsensitiveCheckBox, "settings.typing.enCaseInsensitive");
        localizationManager.bind(typingEnIgnorePunctuationCheckBox, "settings.typing.enIgnorePunctuation");
        localizationManager.bind(typingStrictMatchingCheckBox, "settings.typing.strictMatching");

        localizationManager.bind(srsSectionLabel, "settings.section.srs");
        localizationManager.bind(srsNoteLabel, "settings.srs.note");
        localizationManager.bind(retentionFieldLabel, "deckSettings.desiredRetention");
        localizationManager.bind(maxIntervalFieldLabel, "deckSettings.maximumInterval");
        localizationManager.bind(newCardsFieldLabel, "deckSettings.newCardsPerDay");
        localizationManager.bind(maxReviewsFieldLabel, "deckSettings.maximumReviewsPerDay");
        localizationManager.bind(learningStepsFieldLabel, "deckSettings.learningSteps");
        localizationManager.bind(relearningStepsFieldLabel, "deckSettings.relearningSteps");
        localizationManager.bind(fuzzingCheckBox, "deckSettings.enableFuzzing");

        if (fsrsPersonalizationTitleLabel != null) {
            localizationManager.bind(fsrsPersonalizationTitleLabel, "settings.fsrs.personalization.title");
            localizationManager.bind(fsrsPersonalizationSubtitleLabel, "settings.fsrs.personalization.subtitle");
            localizationManager.bind(fsrsActiveVersionLabel, "settings.fsrs.personalization.activeVersionLabel");
            localizationManager.bind(fsrsEligibilityLabel, "settings.fsrs.personalization.eligibilityLabel");
            localizationManager.bind(optimizeFsrsButton, "settings.fsrs.personalization.action.optimize");
            localizationManager.bind(cancelOptimizeFsrsButton, "settings.fsrs.personalization.action.cancel");
            localizationManager.bind(resetFsrsParametersButton, "settings.fsrs.personalization.action.resetDefaults");
            localizationManager.bind(fsrsResultTitleLabel, "settings.fsrs.personalization.result.title");
            localizationManager.bind(applyOptimizedFsrsButton, "settings.fsrs.personalization.action.apply");
            localizationManager.bind(discardOptimizedFsrsButton, "settings.fsrs.personalization.action.discard");
            localizationManager.bind(fsrsHistoryTitleLabel, "settings.fsrs.personalization.history.title");
            localizationManager.bind(fsrsHistoryEmptyLabel, "settings.fsrs.personalization.history.empty");
        }

        localizationManager.bind(backupSectionLabel, "settings.section.backup");
        localizationManager.bind(databasePathFieldLabel, "settings.backup.databasePath");
        localizationManager.bind(backupButton, "settings.backup.action.backup");
        localizationManager.bind(restoreButton, "settings.backup.action.restore");
        localizationManager.bind(backupNoticeLabel, "settings.backup.phaseNotice");

        localizationManager.bind(aboutSectionLabel, "settings.section.about");
        localizationManager.bind(aboutNameLabel, "settings.about.name");
        localizationManager.bind(aboutVersionLabel, "settings.about.version");
        localizationManager.bind(aboutAuthorLabel, "settings.about.author");
        localizationManager.bind(aboutLicenseLabel, "settings.about.license");
        localizationManager.bind(aboutLicenseValueLabel, "settings.about.licenseValue");
        localizationManager.bind(aboutRuntimeLabel, "settings.about.runtime");
    }

    private void configureSelectors() {
        if (learningLanguageComboBox != null) {
            learningLanguageComboBox.getItems().setAll(TargetLanguage.JA, TargetLanguage.EN);
            learningLanguageComboBox.setConverter(new StringConverter<>() {
                @Override
                public String toString(TargetLanguage lang) {
                    return lang == null ? "" : localizationManager.get("targetLang." + lang.name());
                }

                @Override
                public TargetLanguage fromString(String string) {
                    return null;
                }
            });
            learningLanguageComboBox.valueProperty().addListener((obs, oldVal, newVal) -> {
                if (!loadingControls && newVal != null && newVal != oldVal) {
                    applyLearningLanguageVisibility(newVal);
                    cancelPendingOptimization();
                    latestOptimizationOutcome = null;
                    personalizationLanguage = newVal;
                    backgroundTaskExecutor.runAsyncVoid(
                            () -> appSettingsService.setLearningLanguage(newVal),
                            () -> {
                                showStatus(localizationManager.get("settings.saved"), false);
                                refreshFsrsPersonalizationAsync(newVal);
                            },
                            error -> showStatus(extractErrorMessage(error), true)
                    );
                }
            });
        }

        languageComboBox.getItems().setAll("vi", "en");
        languageComboBox.setConverter(new StringConverter<>() {
            @Override
            public String toString(String code) {
                return code == null ? "" : localizationManager.get("lang." + code);
            }

            @Override
            public String fromString(String string) {
                return null;
            }
        });
        languageComboBox.valueProperty().addListener((obs, oldVal, newVal) -> {
            if (!loadingControls && newVal != null) {
                localizationManager.setLanguage(newVal);
                showStatus(localizationManager.get("settings.saved"), false);
            }
        });

        themeComboBox.getItems().setAll(AppSettingsService.THEME_DARK, AppSettingsService.THEME_LIGHT);
        themeComboBox.setConverter(new StringConverter<>() {
            @Override
            public String toString(String code) {
                return code == null ? "" : localizationManager.get("theme." + code);
            }

            @Override
            public String fromString(String string) {
                return null;
            }
        });
        themeComboBox.valueProperty().addListener((obs, oldVal, newVal) -> {
            if (!loadingControls && newVal != null) {
                themeManager.setTheme(newVal);
                showStatus(localizationManager.get("settings.saved"), false);
            }
        });

        if (onlineKanjiLookupCheckBox != null) {
            onlineKanjiLookupCheckBox.selectedProperty().addListener((obs, oldVal, newVal) -> {
                if (!loadingControls && newVal != null) {
                    backgroundTaskExecutor.runAsyncVoid(
                            () -> appSettingsService.setOnlineKanjiLookupEnabled(newVal),
                            () -> showStatus(localizationManager.get("settings.saved"), false),
                            error -> showStatus(extractErrorMessage(error), true)
                    );
                }
            });
        }
        if (onlineDictionaryLookupCheckBox != null) {
            onlineDictionaryLookupCheckBox.selectedProperty().addListener((obs, oldVal, newVal) -> {
                if (!loadingControls && newVal != null) {
                    backgroundTaskExecutor.runAsyncVoid(
                            () -> appSettingsService.setOnlineDictionaryLookupEnabled(newVal),
                            () -> showStatus(localizationManager.get("settings.saved"), false),
                            error -> showStatus(extractErrorMessage(error), true)
                    );
                }
            });
        }

        ttsProviderComboBox.getItems().setAll("system", "bundled", "unsupported");
        ttsProviderComboBox.setConverter(new StringConverter<>() {
            @Override
            public String toString(String provider) {
                return provider == null ? "" : localizationManager.get("settings.ttsProvider." + provider);
            }

            @Override
            public String fromString(String string) {
                return null;
            }
        });
        ttsProviderComboBox.valueProperty().addListener((obs, oldVal, newVal) -> {
            if (!loadingControls && newVal != null) {
                String currentJa = jaVoiceComboBox.getValue() == null ? "" : jaVoiceComboBox.getValue().id();
                String currentEn = enVoiceComboBox.getValue() == null ? "" : enVoiceComboBox.getValue().id();
                loadVoicesForProviderAsync(newVal, currentJa, currentEn, true);
            }
        });

        configureVoiceComboBox(jaVoiceComboBox, TargetLanguage.JA, previewJaVoiceButton);
        configureVoiceComboBox(enVoiceComboBox, TargetLanguage.EN, previewEnVoiceButton);
    }

    private void applyLearningLanguageVisibility(TargetLanguage learningLanguage) {
        boolean isJa = learningLanguage != TargetLanguage.EN;
        // Tab 2: Cập nhật tiêu đề tab, ẩn toàn bộ phần Kanji và bỏ tên Jisho khi đang học tiếng Anh
        if (dictionaryTabButton != null) {
            localizationManager.bind(
                    dictionaryTabButton,
                    isJa ? "settings.tab.dictionary" : "settings.tab.dictionaryOnly"
            );
        }
        setRegionVisible(kanjiHeaderRow, isJa);
        setRegionVisible(kanjiToggleRow, isJa);
        if (onlineDictionaryLookupCheckBox != null) {
            localizationManager.bind(
                    onlineDictionaryLookupCheckBox,
                    isJa ? "settings.dictionary.onlineLookupEnabled" : "settings.dictionary.onlineLookupEnabled.en"
            );
        }

        // Tab 3: Chỉ hiển thị giọng đọc, ghi chú gõ tiếng Nhật và tùy chọn gõ của ngôn ngữ đang học
        setRegionVisible(jaVoiceRow, isJa);
        setRegionVisible(enVoiceRow, !isJa);
        setRegionVisible(typingNoteLabel, isJa);
        setRegionVisible(typingStrictMatchingCheckBox, isJa);
        setRegionVisible(typingEnCaseInsensitiveCheckBox, !isJa);
        setRegionVisible(typingEnIgnorePunctuationCheckBox, !isJa);
    }

    private static void setRegionVisible(Region region, boolean visible) {
        if (region != null) {
            region.setVisible(visible);
            region.setManaged(visible);
        }
    }

    private void configureVoiceComboBox(
            ComboBox<VoiceOption> comboBox,
            TargetLanguage language,
            Button previewButton
    ) {
        comboBox.setConverter(new StringConverter<>() {
            @Override
            public String toString(VoiceOption option) {
                return formatVoiceOption(option);
            }

            @Override
            public VoiceOption fromString(String string) {
                return null;
            }
        });
        comboBox.setCellFactory(listView -> createVoiceOptionCell());
        comboBox.setButtonCell(createVoiceOptionCell());
        // Tự động phát thử giọng đọc khi người dùng chủ động đổi lựa chọn trong danh sách
        comboBox.valueProperty().addListener((obs, oldVal, newVal) -> {
            if (!loadingControls
                    && ttsEnabledCheckBox.isSelected()
                    && newVal != null
                    && !Objects.equals(oldVal, newVal)) {
                previewVoiceSelection(language, newVal, previewButton);
            }
        });
    }

    private ListCell<VoiceOption> createVoiceOptionCell() {
        return new ListCell<>() {
            @Override
            protected void updateItem(VoiceOption item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : formatVoiceOption(item));
            }
        };
    }

    private String formatVoiceOption(VoiceOption option) {
        if (option == null || option.isSystemDefault()) {
            return localizationManager.get("settings.tts.systemDefault");
        }
        return option.displayName();
    }

    /**
     * Xóa bộ nhớ đệm giọng đọc TTS và nạp lại danh sách giọng hệ điều hành khi người dùng mở tab TTS.
     */
    private void refreshTtsVoicesOnTabActivation() {
        if (ttsManager == null) {
            return;
        }
        String providerId = ttsProviderComboBox.getValue();
        if (providerId == null || providerId.isBlank()) {
            ttsManager.invalidateVoiceCache();
            return;
        }
        String currentJa = jaVoiceComboBox.getValue() == null ? "" : jaVoiceComboBox.getValue().id();
        String currentEn = enVoiceComboBox.getValue() == null ? "" : enVoiceComboBox.getValue().id();
        loadVoicesForProviderAsync(providerId, currentJa, currentEn, true);
    }

    private void loadVoicesForProviderAsync(
            String providerId,
            String savedJaVoice,
            String savedEnVoice,
            boolean invalidateCache
    ) {
        if (ttsManager == null) {
            applyVoiceChoices(jaVoiceComboBox, List.of(), savedJaVoice);
            applyVoiceChoices(enVoiceComboBox, List.of(), savedEnVoice);
            return;
        }
        if (invalidateCache) {
            ttsManager.invalidateVoiceCache();
        }
        backgroundTaskExecutor.runAsync(
                () -> new DetectedVoices(
                        ttsManager.listVoicesForProvider(providerId, TargetLanguage.JA),
                        ttsManager.listVoicesForProvider(providerId, TargetLanguage.EN)
                ),
                detected -> {
                    applyVoiceChoices(jaVoiceComboBox, detected.jaVoices(), savedJaVoice);
                    applyVoiceChoices(enVoiceComboBox, detected.enVoices(), savedEnVoice);
                },
                error -> {
                    applyVoiceChoices(jaVoiceComboBox, List.of(), savedJaVoice);
                    applyVoiceChoices(enVoiceComboBox, List.of(), savedEnVoice);
                }
        );
    }

    private void applyVoiceChoices(
            ComboBox<VoiceOption> comboBox,
            List<TtsVoice> detectedVoices,
            String savedVoiceId
    ) {
        String normalizedSaved = savedVoiceId == null ? "" : savedVoiceId.trim();
        List<VoiceOption> options = new ArrayList<>();
        // Mục đầu tiên luôn là mặc định hệ thống (lưu thành chuỗi rỗng trong app_settings)
        VoiceOption defaultOption = new VoiceOption("", "");
        options.add(defaultOption);

        VoiceOption selected = defaultOption;
        for (TtsVoice voice : detectedVoices) {
            VoiceOption option = new VoiceOption(voice.id(), voice.displayName());
            options.add(option);
            if (!normalizedSaved.isEmpty() && normalizedSaved.equals(voice.id())) {
                selected = option;
            }
        }
        // Giữ nguyên giọng đọc đã lưu trước đó ngay cả khi hiện chưa phát hiện trên máy
        if (!normalizedSaved.isEmpty() && selected == defaultOption) {
            VoiceOption preserved = new VoiceOption(normalizedSaved, normalizedSaved);
            options.add(preserved);
            selected = preserved;
        }

        loadingControls = true;
        try {
            comboBox.getItems().setAll(options);
            comboBox.setValue(selected);
        } finally {
            loadingControls = false;
        }
    }

    private void refreshComboBoxDisplays() {
        loadingControls = true;
        try {
            String lang = languageComboBox.getValue();
            languageComboBox.setValue(null);
            languageComboBox.setValue(lang);

            if (learningLanguageComboBox != null) {
                TargetLanguage learningLang = learningLanguageComboBox.getValue();
                learningLanguageComboBox.setValue(null);
                learningLanguageComboBox.setValue(learningLang);
            }

            String theme = themeComboBox.getValue();
            themeComboBox.setValue(null);
            themeComboBox.setValue(theme);

            String provider = ttsProviderComboBox.getValue();
            ttsProviderComboBox.setValue(null);
            ttsProviderComboBox.setValue(provider);

            VoiceOption jaVoice = jaVoiceComboBox.getValue();
            jaVoiceComboBox.setValue(null);
            jaVoiceComboBox.setValue(jaVoice);

            VoiceOption enVoice = enVoiceComboBox.getValue();
            enVoiceComboBox.setValue(null);
            enVoiceComboBox.setValue(enVoice);
        } finally {
            loadingControls = false;
        }
    }

    private void updateSpeechRateLabel() {
        String formattedRate = String.format(Locale.ROOT, "%.1f", speechRateSlider.getValue());
        speechRateFieldLabel.setText(localizationManager.get("settings.field.speechRate", formattedRate));
    }

    private void refreshTtsAvailabilityStatus() {
        if (ttsAvailabilityStatusLabel == null) {
            return;
        }
        if (ttsManager == null) {
            ttsAvailabilityStatusLabel.setText(localizationManager.get("tts.status.disabled"));
            return;
        }
        backgroundTaskExecutor.runAsync(
                ttsManager::checkActiveAvailability,
                this::applyTtsAvailability,
                error -> ttsAvailabilityStatusLabel.setText(localizationManager.get("tts.status.failed"))
        );
    }

    private void applyTtsAvailability(TtsAvailability availability) {
        if (availability == null) {
            return;
        }
        String text = localizationManager.get(availability.reasonCode());
        if (ttsAvailabilityStatusLabel != null) {
            ttsAvailabilityStatusLabel.setText(text);
        }
        showStatus(text, !availability.available());
    }

    private void showStatus(String message, boolean error) {
        statusMessageLabel.setText(message);
        statusMessageLabel.getStyleClass().removeAll("status-success", "status-error");
        statusMessageLabel.getStyleClass().add(error ? "status-error" : "status-success");
        if (statusDot != null) {
            statusDot.getStyleClass().removeAll("settings-status-dot-error");
            if (error) {
                statusDot.getStyleClass().add("settings-status-dot-error");
            }
        }
    }

    private String extractErrorMessage(Throwable error) {
        return error == null || error.getMessage() == null
                ? localizationManager.get("common.error")
                : error.getMessage();
    }

    private Window getWindow() {
        return titleLabel != null && titleLabel.getScene() != null ? titleLabel.getScene().getWindow() : null;
    }

    @FXML
    private void handleOptimizeFsrsParameters() {
        if (fsrsOptimizationService == null || optimizationRunning) {
            return;
        }
        TargetLanguage targetLanguage = resolveCurrentLearningLanguage();
        personalizationLanguage = targetLanguage;

        long runId = optimizationGeneration.incrementAndGet();
        AtomicBoolean cancelFlag = new AtomicBoolean(false);
        activeOptimizationCancelFlag = cancelFlag;
        optimizationRunning = true;
        latestOptimizationProgress = 0.0;
        latestOptimizationOutcome = null;
        updateOptimizationRunningControls();
        renderResultCard();

        backgroundTaskExecutor.runAsync(
                () -> fsrsOptimizationService.optimize(
                        targetLanguage,
                        () -> cancelFlag.get() || Thread.currentThread().isInterrupted(),
                        progressValue -> Platform.runLater(() -> {
                            if (runId != optimizationGeneration.get() || !optimizationRunning) {
                                return;
                            }
                            latestOptimizationProgress = Math.max(0.0, Math.min(1.0, progressValue));
                            updateOptimizationProgressDisplay();
                        })
                ),
                outcome -> {
                    if (runId != optimizationGeneration.get()) {
                        return;
                    }
                    optimizationRunning = false;
                    activeOptimizationCancelFlag = null;
                    updateOptimizationRunningControls();

                    if (outcome.optimizationResult().isCancelled()) {
                        showStatus(localizationManager.get("settings.fsrs.personalization.status.cancelled"), false);
                        return;
                    }
                    if (outcome.optimizationResult().isInsufficientData()) {
                        latestOptimizationOutcome = null;
                        renderResultCard();
                        refreshFsrsPersonalizationAsync(targetLanguage);
                        return;
                    }
                    latestOptimizationOutcome = outcome;
                    renderResultCard();
                    // Tải lại lịch sử ngay để bộ tham số mới lưu (chưa kích hoạt) hiển thị tức thì trong danh sách
                    refreshFsrsPersonalizationAsync(targetLanguage);
                },
                error -> {
                    if (runId != optimizationGeneration.get()) {
                        return;
                    }
                    optimizationRunning = false;
                    activeOptimizationCancelFlag = null;
                    updateOptimizationRunningControls();
                    showStatus(extractErrorMessage(error), true);
                }
        );
    }

    @FXML
    private void handleCancelOptimizeFsrs() {
        cancelPendingOptimization();
    }

    @FXML
    private void handleApplyOptimizedFsrs() {
        if (fsrsOptimizationService == null || latestOptimizationOutcome == null) {
            return;
        }
        OptimizationResult result = latestOptimizationOutcome.optimizationResult();
        if (!result.accepted() || latestOptimizationOutcome.savedParameterSet().isEmpty()) {
            return;
        }
        FsrsParameterSet saved = latestOptimizationOutcome.savedParameterSet().get();
        activateParameterSetWithConfirmation(saved, true);
    }

    @FXML
    private void handleDiscardOptimizedFsrs() {
        latestOptimizationOutcome = null;
        renderResultCard();
        showStatus(localizationManager.get("settings.fsrs.personalization.status.discarded"), false);
    }

    @FXML
    private void handleResetFsrsParameters() {
        if (fsrsOptimizationService == null || optimizationRunning) {
            return;
        }
        boolean confirmed = confirmAction(
                localizationManager.get("settings.fsrs.personalization.confirm.resetTitle"),
                localizationManager.get("settings.fsrs.personalization.confirm.resetMessage")
        );
        if (!confirmed) {
            return;
        }
        TargetLanguage targetLanguage = resolveCurrentLearningLanguage();
        resetFsrsParametersButton.setDisable(true);
        backgroundTaskExecutor.runAsyncVoid(
                () -> fsrsOptimizationService.resetToDefaults(targetLanguage),
                () -> {
                    showStatus(localizationManager.get("settings.fsrs.personalization.status.resetDone"), false);
                    refreshFsrsPersonalizationAsync(targetLanguage);
                },
                error -> {
                    updateOptimizationRunningControls();
                    showStatus(extractErrorMessage(error), true);
                }
        );
    }

    private void activateParameterSetWithConfirmation(FsrsParameterSet parameterSet, boolean clearResultCard) {
        if (fsrsOptimizationService == null || parameterSet == null || parameterSet.id() == null) {
            return;
        }
        boolean confirmed = confirmAction(
                localizationManager.get("settings.fsrs.personalization.confirm.activateTitle"),
                localizationManager.get(
                        "settings.fsrs.personalization.confirm.activateMessage",
                        parameterSet.parameterVersion()
                )
        );
        if (!confirmed) {
            return;
        }
        TargetLanguage targetLanguage = parameterSet.targetLanguage();
        backgroundTaskExecutor.runAsync(
                () -> fsrsOptimizationService.activate(parameterSet.id()),
                activated -> {
                    if (clearResultCard) {
                        latestOptimizationOutcome = null;
                        renderResultCard();
                    }
                    showStatus(
                            localizationManager.get(
                                    "settings.fsrs.personalization.status.activated",
                                    activated.parameterVersion()
                            ),
                            false
                    );
                    refreshFsrsPersonalizationAsync(targetLanguage);
                },
                error -> showStatus(extractErrorMessage(error), true)
        );
    }

    private boolean confirmAction(String title, String message) {
        if (confirmationHandler != null) {
            return confirmationHandler.test(title, message);
        }
        return DialogHelper.showConfirmation(
                getWindow(),
                title,
                message,
                localizationManager,
                themeManager
        );
    }

    private void configureFsrsPersonalizationControls() {
        if (fsrsPersonalizationSection == null) {
            return;
        }
        boolean available = fsrsOptimizationService != null;
        setRegionVisible(fsrsPersonalizationSection, available);
        if (!available) {
            return;
        }
        if (fsrsPersonalizationLangBadge != null) {
            fsrsPersonalizationLangBadge.getStyleClass().add("badge-accent");
        }
        if (optimizeFsrsButton != null) {
            optimizeFsrsButton.setGraphic(VectorIconHelper.createIcon(Icon.SPARKLES, 14.0, "vector-icon-white"));
            MotionHelper.installTactileFeedback(optimizeFsrsButton);
        }
        if (cancelOptimizeFsrsButton != null) {
            cancelOptimizeFsrsButton.setGraphic(VectorIconHelper.createIcon(Icon.CLEAR, 14.0));
        }
        if (resetFsrsParametersButton != null) {
            resetFsrsParametersButton.setGraphic(VectorIconHelper.createIcon(Icon.REFRESH, 14.0));
        }
        if (applyOptimizedFsrsButton != null) {
            applyOptimizedFsrsButton.setGraphic(VectorIconHelper.createIcon(Icon.CHECK, 14.0, "vector-icon-white"));
            MotionHelper.installTactileFeedback(applyOptimizedFsrsButton);
        }
        updateOptimizationRunningControls();
    }

    private void refreshFsrsPersonalizationAsync(TargetLanguage language) {
        if (fsrsOptimizationService == null || fsrsPersonalizationSection == null) {
            return;
        }
        TargetLanguage targetLanguage = language == null ? TargetLanguage.JA : language;
        long generation = personalizationLoadGeneration.incrementAndGet();
        backgroundTaskExecutor.runAsync(
                () -> new LoadedPersonalizationState(
                        targetLanguage,
                        fsrsOptimizationService.getActiveParameterVersion(targetLanguage),
                        fsrsOptimizationService.getEligibility(targetLanguage),
                        fsrsOptimizationService.listHistory(targetLanguage)
                ),
                loaded -> {
                    if (generation != personalizationLoadGeneration.get()) {
                        return;
                    }
                    personalizationLanguage = loaded.language();
                    latestActiveParameterVersion = loaded.activeParameterVersion();
                    latestEligibility = loaded.eligibility();
                    latestHistory = loaded.history();
                    renderFsrsPersonalizationView();
                },
                error -> {
                    if (generation != personalizationLoadGeneration.get()) {
                        return;
                    }
                    showStatus(extractErrorMessage(error), true);
                }
        );
    }

    private void renderFsrsPersonalizationView() {
        if (fsrsOptimizationService == null || fsrsPersonalizationSection == null) {
            return;
        }
        Locale currentLocale = localizationManager.localeProperty().get();
        NumberFormat integerFormat = NumberFormat.getIntegerInstance(currentLocale);

        if (fsrsPersonalizationLangBadge != null) {
            String langKey = personalizationLanguage == TargetLanguage.EN ? "targetLang.EN" : "targetLang.JA";
            fsrsPersonalizationLangBadge.setText(localizationManager.get(langKey));
        }

        String activeVersion = (latestActiveParameterVersion == null || latestActiveParameterVersion.isBlank())
                ? FsrsParameters.DEFAULT_PARAMETER_VERSION
                : latestActiveParameterVersion;
        boolean isDefault = FsrsParameters.DEFAULT_PARAMETER_VERSION.equals(activeVersion);

        if (fsrsActiveVersionValue != null) {
            fsrsActiveVersionValue.setText(activeVersion);
        }
        if (fsrsActiveModeBadge != null) {
            fsrsActiveModeBadge.setText(localizationManager.get(
                    isDefault
                            ? "settings.fsrs.personalization.badgeDefault"
                            : "settings.fsrs.personalization.badgePersonalized"
            ));
            fsrsActiveModeBadge.getStyleClass().removeAll("fsrs-badge-neutral", "fsrs-badge-success");
            fsrsActiveModeBadge.getStyleClass().add(isDefault ? "fsrs-badge-neutral" : "fsrs-badge-success");
        }

        EligibilitySummary eligibility = latestEligibility != null
                ? latestEligibility
                : new EligibilitySummary(
                        personalizationLanguage,
                        0,
                        0,
                        fsrsOptimizationService.getOptimizerConfig().minTrainingReviews(),
                        fsrsOptimizationService.getOptimizerConfig().minCards()
                );

        if (fsrsEligibilityValue != null) {
            fsrsEligibilityValue.setText(localizationManager.get(
                    "settings.fsrs.personalization.eligibilityValue",
                    integerFormat.format(eligibility.eligibleReviews()),
                    integerFormat.format(eligibility.minRequiredReviews()),
                    integerFormat.format(eligibility.eligibleCards()),
                    integerFormat.format(eligibility.minRequiredCards())
            ));
        }
        if (fsrsEligibilityHintLabel != null) {
            if (eligibility.isEligible()) {
                fsrsEligibilityHintLabel.setText(
                        localizationManager.get("settings.fsrs.personalization.readyHint"));
            } else {
                fsrsEligibilityHintLabel.setText(localizationManager.get(
                        "settings.fsrs.personalization.insufficientHint",
                        integerFormat.format(eligibility.minRequiredReviews()),
                        integerFormat.format(eligibility.minRequiredCards())
                ));
            }
        }

        updateOptimizationRunningControls();
        renderResultCard();
        renderHistoryList();
    }

    private void updateOptimizationRunningControls() {
        if (fsrsPersonalizationSection == null || fsrsOptimizationService == null) {
            return;
        }
        boolean isEligible = latestEligibility != null && latestEligibility.isEligible();
        boolean isDefault = FsrsParameters.DEFAULT_PARAMETER_VERSION.equals(latestActiveParameterVersion);

        if (optimizeFsrsButton != null) {
            optimizeFsrsButton.setDisable(optimizationRunning || !isEligible);
        }
        if (cancelOptimizeFsrsButton != null) {
            cancelOptimizeFsrsButton.setVisible(optimizationRunning);
            cancelOptimizeFsrsButton.setManaged(optimizationRunning);
            cancelOptimizeFsrsButton.setDisable(!optimizationRunning);
        }
        if (resetFsrsParametersButton != null) {
            resetFsrsParametersButton.setDisable(optimizationRunning || isDefault);
        }
        if (fsrsOptimizeProgressBox != null) {
            fsrsOptimizeProgressBox.setVisible(optimizationRunning);
            fsrsOptimizeProgressBox.setManaged(optimizationRunning);
        }
        if (fsrsHistoryListContainer != null) {
            fsrsHistoryListContainer.setDisable(optimizationRunning);
        }
        updateOptimizationProgressDisplay();
    }

    private void updateOptimizationProgressDisplay() {
        if (fsrsOptimizeProgressBar != null) {
            fsrsOptimizeProgressBar.setProgress(latestOptimizationProgress);
        }
        if (fsrsOptimizeProgressLabel != null) {
            int percent = (int) Math.round(latestOptimizationProgress * 100.0);
            fsrsOptimizeProgressLabel.setText(
                    localizationManager.get("settings.fsrs.personalization.progress", percent)
            );
        }
    }

    private void renderResultCard() {
        if (fsrsOptimizeResultCard == null) {
            return;
        }
        if (latestOptimizationOutcome == null) {
            setRegionVisible(fsrsOptimizeResultCard, false);
            return;
        }

        OptimizationResult result = latestOptimizationOutcome.optimizationResult();
        if (result.status() != OptimizationResult.Status.OPTIMIZED) {
            setRegionVisible(fsrsOptimizeResultCard, false);
            return;
        }

        setRegionVisible(fsrsOptimizeResultCard, true);
        boolean accepted = result.accepted() && latestOptimizationOutcome.savedParameterSet().isPresent();
        Locale currentLocale = localizationManager.localeProperty().get();
        NumberFormat integerFormat = NumberFormat.getIntegerInstance(currentLocale);

        fsrsOptimizeResultCard.getStyleClass().remove("fsrs-personalization-result-rejected");
        if (!accepted) {
            fsrsOptimizeResultCard.getStyleClass().add("fsrs-personalization-result-rejected");
        }

        if (fsrsResultStatusBadge != null) {
            fsrsResultStatusBadge.setText(localizationManager.get(
                    accepted
                            ? "settings.fsrs.personalization.result.badgeAccepted"
                            : "settings.fsrs.personalization.result.badgeRejected"
            ));
            fsrsResultStatusBadge.getStyleClass().removeAll("fsrs-badge-success", "fsrs-badge-warning");
            fsrsResultStatusBadge.getStyleClass().add(accepted ? "fsrs-badge-success" : "fsrs-badge-warning");
        }

        if (fsrsResultVersionLabel != null) {
            fsrsResultVersionLabel.setText(localizationManager.get(
                    "settings.fsrs.personalization.result.version",
                    result.parameters().parameterVersion()
            ));
        }

        double relativePct = result.relativeLogLossImprovement() * 100.0;
        String signedDelta = String.format(
                currentLocale,
                "%+.2f%%",
                -relativePct
        );
        if (fsrsResultLogLossLabel != null) {
            fsrsResultLogLossLabel.setText(localizationManager.get(
                    "settings.fsrs.personalization.result.logLoss",
                    formatMetric(currentLocale, result.logLossBefore()),
                    formatMetric(currentLocale, result.logLossAfter()),
                    signedDelta
            ));
        }
        if (fsrsResultRmseLabel != null) {
            fsrsResultRmseLabel.setText(localizationManager.get(
                    "settings.fsrs.personalization.result.rmse",
                    formatMetric(currentLocale, result.rmseBefore()),
                    formatMetric(currentLocale, result.rmseAfter())
            ));
        }
        if (fsrsResultDatasetLabel != null) {
            fsrsResultDatasetLabel.setText(localizationManager.get(
                    "settings.fsrs.personalization.result.dataset",
                    integerFormat.format(result.reviewCount()),
                    integerFormat.format(result.cardCount())
            ));
        }
        if (fsrsResultHintLabel != null) {
            fsrsResultHintLabel.setText(localizationManager.get(
                    accepted
                            ? "settings.fsrs.personalization.result.acceptedHint"
                            : "settings.fsrs.personalization.result.rejectedHint"
            ));
        }
        if (applyOptimizedFsrsButton != null) {
            applyOptimizedFsrsButton.setDisable(!accepted || optimizationRunning);
        }
    }

    private void renderHistoryList() {
        if (fsrsHistoryListContainer == null || fsrsHistoryEmptyLabel == null) {
            return;
        }
        fsrsHistoryListContainer.getChildren().clear();
        boolean empty = latestHistory == null || latestHistory.isEmpty();
        setRegionVisible(fsrsHistoryEmptyLabel, empty);
        setRegionVisible(fsrsHistoryListContainer, !empty);
        if (empty) {
            return;
        }

        Locale currentLocale = localizationManager.localeProperty().get();
        NumberFormat integerFormat = NumberFormat.getIntegerInstance(currentLocale);

        for (FsrsParameterSet entry : latestHistory) {
            HBox row = new HBox(12);
            row.setAlignment(Pos.CENTER_LEFT);
            row.getStyleClass().add("fsrs-history-row");
            if (entry.active()) {
                row.getStyleClass().add("fsrs-history-row-active");
            }

            VBox infoBox = new VBox(3);
            HBox.setHgrow(infoBox, Priority.ALWAYS);

            HBox titleRow = new HBox(8);
            titleRow.setAlignment(Pos.CENTER_LEFT);
            Label versionLabel = new Label(entry.parameterVersion());
            versionLabel.getStyleClass().add("fsrs-history-version");
            titleRow.getChildren().add(versionLabel);

            String sourceKey = entry.source() == Source.MANUAL_IMPORT
                    ? "settings.fsrs.personalization.history.source.MANUAL_IMPORT"
                    : "settings.fsrs.personalization.history.source.OPTIMIZED";
            Label sourceBadge = new Label(localizationManager.get(sourceKey));
            sourceBadge.getStyleClass().add("fsrs-badge-neutral");
            sourceBadge.setMinWidth(Region.USE_PREF_SIZE);
            titleRow.getChildren().add(sourceBadge);

            if (entry.active()) {
                Label activeBadge = new Label(
                        localizationManager.get("settings.fsrs.personalization.history.activeBadge"));
                activeBadge.getStyleClass().add("fsrs-badge-success");
                activeBadge.setMinWidth(Region.USE_PREF_SIZE);
                titleRow.getChildren().add(activeBadge);
            }

            String formattedTime = HISTORY_TIME_FORMATTER.format(entry.createdAt());
            String metricsText;
            if (entry.logLossBefore() != null && entry.logLossAfter() != null
                    && entry.rmseBefore() != null && entry.rmseAfter() != null) {
                metricsText = formattedTime + " | " + localizationManager.get(
                        "settings.fsrs.personalization.history.metrics",
                        formatMetric(currentLocale, entry.logLossBefore()),
                        formatMetric(currentLocale, entry.logLossAfter()),
                        formatMetric(currentLocale, entry.rmseBefore()),
                        formatMetric(currentLocale, entry.rmseAfter()),
                        integerFormat.format(entry.reviewCount()),
                        integerFormat.format(entry.cardCount())
                );
            } else {
                metricsText = formattedTime + " | " + localizationManager.get(
                        "settings.fsrs.personalization.history.metricsNoEval",
                        integerFormat.format(entry.reviewCount()),
                        integerFormat.format(entry.cardCount())
                );
            }
            Label metaLabel = new Label(metricsText);
            metaLabel.getStyleClass().add("fsrs-history-meta");
            metaLabel.setWrapText(true);

            infoBox.getChildren().addAll(titleRow, metaLabel);
            row.getChildren().add(infoBox);

            Button activateButton = new Button(
                    localizationManager.get("settings.fsrs.personalization.action.activate"));
            activateButton.getStyleClass().add("secondary-button");
            activateButton.setMinWidth(Region.USE_PREF_SIZE);
            activateButton.setDisable(entry.active() || optimizationRunning);
            activateButton.setOnAction(event -> activateParameterSetWithConfirmation(entry, false));
            row.getChildren().add(activateButton);

            fsrsHistoryListContainer.getChildren().add(row);
        }
    }

    private TargetLanguage resolveCurrentLearningLanguage() {
        if (learningLanguageComboBox != null && learningLanguageComboBox.getValue() != null) {
            return learningLanguageComboBox.getValue();
        }
        return appSettingsService.getLearningLanguage();
    }

    private static String formatMetric(Locale locale, double value) {
        return Double.isFinite(value) ? String.format(locale, "%.4f", value) : "--";
    }

    private record LoadedPersonalizationState(
            TargetLanguage language,
            String activeParameterVersion,
            EligibilitySummary eligibility,
            List<FsrsParameterSet> history
    ) {
    }

    private record DetectedVoices(List<TtsVoice> jaVoices, List<TtsVoice> enVoices) {
    }

    /**
     * Tùy chọn giọng đọc hiển thị trong ComboBox cài đặt TTS.
     *
     * @param id mã giọng đọc lưu trong app_settings (rỗng nghĩa là mặc định hệ thống)
     * @param displayName tên hiển thị trên giao diện
     */
    public record VoiceOption(String id, String displayName) {
        public boolean isSystemDefault() {
            return id == null || id.isEmpty();
        }
    }

    private record LoadedSettings(
            String language,
            TargetLanguage learningLanguage,
            String theme,
            boolean onlineKanjiLookupEnabled,
            boolean onlineDictionaryLookupEnabled,
            TtsPreferences tts,
            TypingPreferences typing,
            String srsRetention,
            String srsMaxInterval,
            String srsNewCards,
            String srsMaxReviews,
            String srsLearningSteps,
            String srsRelearningSteps,
            boolean srsEnableFuzzing
    ) {
    }
}
