package com.senkoje.presentation.controller;

import com.senkoje.application.service.AppSettingsService;
import com.senkoje.application.service.CardService;
import com.senkoje.application.service.CurriculumLibraryService;
import com.senkoje.application.service.CurriculumLibraryService.CurriculumPackCardPreview;
import com.senkoje.application.service.CurriculumLibraryService.CurriculumPackStatus;
import com.senkoje.application.service.CurriculumLibraryService.PackInstallResult;
import com.senkoje.application.service.DeckService;
import com.senkoje.application.service.DictionaryLookupService;
import com.senkoje.application.service.KanjiLookupService;
import com.senkoje.application.service.RadicalService;
import com.senkoje.application.service.SentenceGeneratorService;
import com.senkoje.domain.generator.GeneratedSentence;
import com.senkoje.domain.generator.GenerationResult;
import com.senkoje.domain.generator.ProficiencyLevelOrder;
import com.senkoje.domain.generator.SentenceToken;
import com.senkoje.domain.model.CardExample;
import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.CurriculumPack;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.DefinitionLanguage;
import com.senkoje.domain.model.DictionaryEntry;
import com.senkoje.domain.model.GrammarExample;
import com.senkoje.domain.model.GrammarPoint;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.repository.ReviewStateRepository;
import com.senkoje.infrastructure.dictionary.OfflineDictionaryDatasetLoader;
import com.senkoje.infrastructure.nlp.FuriganaSegment;
import com.senkoje.infrastructure.nlp.JlptFuriganaFilter;
import com.senkoje.infrastructure.tts.TtsManager;
import com.senkoje.infrastructure.tts.TtsPlaybackResult;
import com.senkoje.infrastructure.tts.TtsVoice;
import com.senkoje.presentation.component.FuriganaView;
import com.senkoje.presentation.component.TtsSpeedDropdownButton;
import com.senkoje.presentation.component.TtsSpeedSelector;
import com.senkoje.presentation.i18n.LocalizationManager;
import com.senkoje.presentation.navigation.RefreshableView;
import com.senkoje.presentation.theme.MotionHelper;
import com.senkoje.presentation.theme.SakuraHoverEffectHelper;
import com.senkoje.presentation.theme.SelectableTextHelper;
import com.senkoje.presentation.theme.ThemeManager;
import com.senkoje.presentation.theme.VectorIconHelper;
import com.senkoje.presentation.theme.VectorIconHelper.Icon;
import com.senkoje.presentation.util.BackgroundTaskExecutor;
import com.senkoje.presentation.util.DialogHelper;
import com.senkoje.presentation.view.KanjiDetailDialog;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiFunction;
import java.util.function.LongConsumer;
import java.util.stream.Collectors;
import javafx.beans.binding.Bindings;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import javafx.util.StringConverter;

/**
 * Bộ điều khiển màn hình Thư viện học liệu và Lý thuyết ngữ pháp (N5-N1, A1-C2),
 * gồm hai thẻ chức năng: Lý thuyết ngữ pháp và Kho bộ thẻ từ vựng có sẵn cài đặt một chạm.
 */
public class CurriculumLibraryController implements RefreshableView {

    public static final String LEVEL_ALL = "ALL";
    public static final String LANG_ALL = "ALL";
    public static final String FURIGANA_HIDE_NONE = "NONE";

    private static final List<String> JA_LEVELS = List.of(LEVEL_ALL, "N5", "N4", "N3", "N2", "N1");
    private static final List<String> EN_LEVELS = List.of(LEVEL_ALL, "A1", "A2", "B1", "B2", "C1", "C2");
    private static final List<String> ALL_LEVELS = List.of(
            LEVEL_ALL, "N5", "N4", "N3", "N2", "N1", "A1", "A2", "B1", "B2", "C1", "C2"
    );
    private static final List<String> GENERATOR_FURIGANA_HIDE_OPTIONS = List.of(
            FURIGANA_HIDE_NONE, "N5", "N4", "N3", "N2", "N1"
    );
    private static final int MAX_DUPLICATE_AVOIDANCE_RETRIES = 8;
    private static final int MAX_INSPECTOR_MEANINGS = 3;
    private static final List<ProficiencyLevel> GENERATOR_JA_LEVELS =
            ProficiencyLevelOrder.orderedScaleLevels(ProficiencyLevel.JLPT_N5);
    private static final List<ProficiencyLevel> GENERATOR_EN_LEVELS =
            ProficiencyLevelOrder.orderedScaleLevels(ProficiencyLevel.CEFR_A1);

    private final CurriculumLibraryService curriculumLibraryService;
    private final KanjiLookupService kanjiLookupService;
    private DictionaryLookupService dictionaryLookupService;
    private RadicalService radicalService;
    private SentenceGeneratorService sentenceGeneratorService;
    private final DeckService deckService;
    private final CardService cardService;
    private final TtsManager ttsManager;
    private final LocalizationManager localizationManager;
    private final ThemeManager themeManager;
    private final BackgroundTaskExecutor backgroundTaskExecutor;
    private final LongConsumer openStudyHandler;
    private LongConsumer openBrowserHandler;
    private ReviewStateRepository reviewStateRepository;
    private AppSettingsService appSettingsService;

    private final AtomicLong ttsPlaybackGeneration = new AtomicLong(0);
    private final AtomicLong grammarLoadSequence = new AtomicLong(0);
    private final AtomicLong generatorRequestSequence = new AtomicLong(0);
    private final AtomicLong generatorVoiceProbeSequence = new AtomicLong(0);
    private final AtomicBoolean generatorTtsActive = new AtomicBoolean(false);
    private final AtomicLong generatorInspectSequence = new AtomicLong(0);
    private final AtomicLong generatorFuriganaFilterSequence = new AtomicLong(0);
    private final AtomicLong packLoadSequence = new AtomicLong(0);
    private final AtomicLong packPreviewSequence = new AtomicLong(0);
    private final Set<String> installingPackIds = new LinkedHashSet<>();
    private final Map<TargetLanguage, Boolean> generatorTtsVoiceAvailability = new HashMap<>();

    private boolean updatingSelectors;
    private boolean updatingGeneratorSelectors;
    private Map<String, Integer> grammarLevelCounts = Map.of();
    private Set<String> generatorSupportedGrammarIds = Set.of();
    private GrammarPoint selectedGrammarPoint;
    private FuriganaView grammarGeneratorFuriganaView;
    private TtsSpeedDropdownButton grammarGeneratorTtsSpeedButton;
    private Tooltip generatorTtsTooltip;
    private Tooltip generatorInspectorCloseTooltip;
    private ProficiencyLevel selectedJaGeneratorVocabLevel = ProficiencyLevel.JLPT_N5;
    private ProficiencyLevel selectedEnGeneratorVocabLevel = ProficiencyLevel.CEFR_A1;
    private String selectedJaFuriganaHideLevel = FURIGANA_HIDE_NONE;
    private String generatorBoundGrammarId;
    private TargetLanguage generatorBoundLanguage;
    private SentenceGeneratorService.GeneratedSentenceView currentGeneratedView;
    private ProficiencyLevel currentGeneratorVocabLevel;
    private boolean currentGeneratorError;
    private String lastGeneratedSurface;
    private SentenceToken inspectedGeneratorToken;
    private DictionaryEntry inspectedGeneratorEntry;
    private String generatorFeedbackKey;
    private Object[] generatorFeedbackArgs = new Object[0];
    private boolean generatorFeedbackError;
    private BiFunction<List<Deck>, CardEditorDialog.CardPrefillData, Optional<CardEditorDialog.CardFormData>>
            saveGeneratedSentenceDialogHandler;
    private List<CurriculumPackStatus> lastLoadedPacks = List.of();
    private Map<Long, PackDeckProgress> deckProgressById = Map.of();
    private CurriculumPackStatus selectedPackStatus;
    private List<CurriculumPackCardPreview> selectedPackCards = List.of();
    private String packStatusKey = "library.packs.status.ready";
    private Object[] packStatusArgs = new Object[0];
    private boolean packStatusError;

    private record PackDeckProgress(int totalCards, int studiedCards, boolean hasStudyTracking) {
    }

    private record LoadedGrammarPayload(
            List<GrammarPoint> points,
            Map<String, Integer> levelCounts,
            Set<String> generatorSupportedIds
    ) {
    }

    private record LoadedPacksPayload(
            List<CurriculumPackStatus> packs,
            Map<Long, PackDeckProgress> progressByDeckId
    ) {
    }

    @FXML
    private VBox rootPane;

    @FXML
    private Label titleLabel;

    @FXML
    private Label subtitleLabel;

    @FXML
    private TabPane libraryTabPane;

    @FXML
    private Tab grammarTab;

    @FXML
    private Tab packsTab;

    @FXML
    private ComboBox<TargetLanguage> grammarLanguageComboBox;

    @FXML
    private ComboBox<String> grammarLevelComboBox;

    @FXML
    private TextField grammarSearchField;

    @FXML
    private Button grammarClearButton;

    @FXML
    private Label grammarCountLabel;

    @FXML
    private Label grammarActionStatusLabel;

    @FXML
    private SplitPane grammarSplitPane;

    @FXML
    private ListView<GrammarPoint> grammarListView;

    @FXML
    private ScrollPane grammarDetailScrollPane;

    @FXML
    private StackPane grammarDetailHost;

    @FXML
    private VBox grammarDetailEmptyBox;

    @FXML
    private Label grammarDetailEmptyTitleLabel;

    @FXML
    private Label grammarDetailEmptyDescLabel;

    @FXML
    private VBox grammarDetailContentBox;

    @FXML
    private Label grammarDetailTitleLabel;

    @FXML
    private Button addGrammarCardButton;

    @FXML
    private Label grammarDetailLangBadge;

    @FXML
    private Label grammarDetailLevelBadge;

    @FXML
    private Label grammarPatternHeadingLabel;

    @FXML
    private Label grammarPatternLabel;

    @FXML
    private Label grammarSummaryHeadingLabel;

    @FXML
    private Label grammarSummaryLabel;

    @FXML
    private Label grammarExplanationHeadingLabel;

    @FXML
    private Label grammarExplanationLabel;

    @FXML
    private VBox grammarUsageBox;

    @FXML
    private Label grammarUsageHeadingLabel;

    @FXML
    private Label grammarUsageLabel;

    @FXML
    private Label grammarExamplesHeadingLabel;

    @FXML
    private Label ttsSpeedLabel;

    @FXML
    private HBox ttsSpeedHost;

    @FXML
    private VBox grammarExamplesContainer;

    private TtsSpeedSelector ttsSpeedSelector;

    @FXML
    private VBox grammarGeneratorSectionBox;

    @FXML
    private Label grammarGeneratorHeadingLabel;

    @FXML
    private Label grammarGeneratorHintLabel;

    @FXML
    private FlowPane grammarGeneratorControlsPane;

    @FXML
    private Button grammarGeneratorButton;

    @FXML
    private ComboBox<ProficiencyLevel> grammarGeneratorVocabLevelComboBox;

    @FXML
    private CheckBox grammarGeneratorFuriganaCheckBox;

    @FXML
    private ComboBox<String> grammarGeneratorFuriganaFilterComboBox;

    @FXML
    private VBox grammarGeneratorOutputCard;

    @FXML
    private VBox grammarGeneratorFuriganaHost;

    @FXML
    private Label grammarGeneratorPlainSentenceLabel;

    @FXML
    private Label grammarGeneratorTranslationLabel;

    @FXML
    private FlowPane grammarGeneratorActionsRow;

    @FXML
    private HBox grammarGeneratorTtsGroup;

    @FXML
    private Button grammarGeneratorSpeakButton;

    @FXML
    private Button grammarGeneratorSaveCardButton;

    @FXML
    private Label grammarGeneratorTtsUnavailableLabel;

    @FXML
    private Label grammarGeneratorFeedbackLabel;

    @FXML
    private VBox grammarGeneratorInspectorBox;

    @FXML
    private FlowPane grammarGeneratorInspectorHeaderFlow;

    @FXML
    private Label grammarGeneratorInspectorTermLabel;

    @FXML
    private Label grammarGeneratorInspectorReadingLabel;

    @FXML
    private FlowPane grammarGeneratorInspectorBadgesPane;

    @FXML
    private Button grammarGeneratorInspectorCloseButton;

    @FXML
    private Label grammarGeneratorInspectorFormNoteLabel;

    @FXML
    private Label grammarGeneratorInspectorMeaningLabel;

    @FXML
    private VBox grammarGeneratorInspectorKanjiBox;

    @FXML
    private Label grammarGeneratorInspectorKanjiHeadingLabel;

    @FXML
    private FlowPane grammarGeneratorInspectorKanjiPane;

    @FXML
    private Label grammarGeneratorUnavailableLabel;

    @FXML
    private VBox grammarKanjiSectionBox;

    @FXML
    private Label grammarKanjiHeadingLabel;

    @FXML
    private Label grammarKanjiHintLabel;

    @FXML
    private FlowPane grammarKanjiChipsPane;

    @FXML
    private ComboBox<String> packLanguageComboBox;

    @FXML
    private ComboBox<String> packLevelComboBox;

    @FXML
    private TextField packSearchField;

    @FXML
    private Button packClearButton;

    @FXML
    private Label packsCountLabel;

    @FXML
    private Label packsStatusLabel;

    @FXML
    private SplitPane packsSplitPane;

    @FXML
    private ListView<CurriculumPackStatus> packsListView;

    @FXML
    private ScrollPane packDetailScrollPane;

    @FXML
    private StackPane packDetailHost;

    @FXML
    private VBox packDetailEmptyBox;

    @FXML
    private Label packDetailEmptyTitleLabel;

    @FXML
    private Label packDetailEmptyDescLabel;

    @FXML
    private VBox packDetailContentBox;

    @FXML
    private Label packDetailTitleLabel;

    @FXML
    private FlowPane packDetailBadgesPane;

    @FXML
    private HBox packDetailActionsBox;

    @FXML
    private Button packInstallButton;

    @FXML
    private Button packOpenStudyButton;

    @FXML
    private Button packBrowseCardsButton;

    @FXML
    private Label packDetailDescLabel;

    @FXML
    private Label packDetailProgressLabel;

    @FXML
    private VBox packBreakdownBox;

    @FXML
    private Label packBreakdownHeadingLabel;

    @FXML
    private FlowPane packBreakdownPane;

    @FXML
    private Label packWordsHeadingLabel;

    @FXML
    private Label packTtsSpeedLabel;

    @FXML
    private HBox packTtsSpeedHost;

    @FXML
    private VBox packWordsContainer;

    private TtsSpeedSelector packTtsSpeedSelector;

    /**
     * Khởi tạo bộ điều khiển Thư viện học liệu và Lý thuyết ngữ pháp.
     */
    public CurriculumLibraryController(
            CurriculumLibraryService curriculumLibraryService,
            KanjiLookupService kanjiLookupService,
            DeckService deckService,
            CardService cardService,
            TtsManager ttsManager,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            LongConsumer openStudyHandler
    ) {
        this.curriculumLibraryService = Objects.requireNonNull(
                curriculumLibraryService, "curriculumLibraryService must not be null");
        this.kanjiLookupService = kanjiLookupService;
        this.deckService = Objects.requireNonNull(deckService, "deckService must not be null");
        this.cardService = Objects.requireNonNull(cardService, "cardService must not be null");
        this.ttsManager = Objects.requireNonNull(ttsManager, "ttsManager must not be null");
        this.localizationManager = Objects.requireNonNull(
                localizationManager, "localizationManager must not be null");
        this.themeManager = Objects.requireNonNull(themeManager, "themeManager must not be null");
        this.backgroundTaskExecutor = Objects.requireNonNull(
                backgroundTaskExecutor, "backgroundTaskExecutor must not be null");
        this.openStudyHandler = openStudyHandler;
    }

    @FXML
    private void initialize() {
        grammarClearButton.setGraphic(VectorIconHelper.createIcon(Icon.CLEAR, 14.0));
        if (packClearButton != null) {
            packClearButton.setGraphic(VectorIconHelper.createIcon(Icon.CLEAR, 14.0));
        }
        MotionHelper.installTactileFeedback(addGrammarCardButton);
        if (packInstallButton != null) {
            MotionHelper.installTactileFeedback(packInstallButton);
        }
        if (packOpenStudyButton != null) {
            MotionHelper.installTactileFeedback(packOpenStudyButton);
        }
        if (packBrowseCardsButton != null) {
            MotionHelper.installTactileFeedback(packBrowseCardsButton);
        }
        SelectableTextHelper.makeSelectable(
                grammarDetailTitleLabel,
                grammarPatternLabel,
                grammarSummaryLabel,
                grammarExplanationLabel,
                grammarUsageLabel,
                packDetailTitleLabel,
                packDetailDescLabel,
                packDetailProgressLabel
        );
        SakuraHoverEffectHelper.installScrollPaneViewportRoundedClip(grammarDetailScrollPane, 13.0);
        SakuraHoverEffectHelper.installScrollPaneViewportRoundedClip(packDetailScrollPane, 13.0);
        SakuraHoverEffectHelper.installScrollPaneAutoMinWidth(grammarDetailScrollPane, grammarDetailHost, 380.0);
        SakuraHoverEffectHelper.installScrollPaneAutoMinWidth(packDetailScrollPane, packDetailHost, 380.0);
        if (packsTab != null) {
            packsTab.selectedProperty().addListener((obs, wasSelected, isSelected) -> {
                if (Boolean.TRUE.equals(isSelected)) {
                    SakuraHoverEffectHelper.syncScrollPaneMinWidthToContent(
                            packDetailScrollPane, packDetailHost, 380.0);
                    SakuraHoverEffectHelper.scheduleScrollPaneMinWidthSync(
                            packDetailScrollPane, packDetailHost, 380.0);
                }
            });
        }
        bindStaticLocalization();
        configureTtsSpeedSelector();
        configureGrammarGeneratorControls();
        configureGrammarControls();
        configurePackControls();

        localizationManager.localeProperty().addListener((obs, oldLocale, newLocale) -> refreshLocalizedState());

        applyActiveLearningLanguage();
        loadGrammarPointsAsync();
        loadPacksAsync();
    }

    /**
     * Gắn dịch vụ cài đặt để khóa Thư viện ngữ pháp và Kho bộ thẻ theo Ngôn ngữ đang học (JA hoặc EN).
     *
     * @param appSettingsService dịch vụ cài đặt ứng dụng (có thể null)
     */
    public void setAppSettingsService(AppSettingsService appSettingsService) {
        this.appSettingsService = appSettingsService;
        if (grammarLanguageComboBox != null) {
            applyActiveLearningLanguage();
            loadGrammarPointsAsync();
            loadPacksAsync();
        }
    }

    private void applyActiveLearningLanguage() {
        if (appSettingsService == null || grammarLanguageComboBox == null || packLanguageComboBox == null) {
            return;
        }
        TargetLanguage activeLang = appSettingsService.getLearningLanguage();
        List<String> scopedLevels = activeLang == TargetLanguage.EN ? EN_LEVELS : JA_LEVELS;

        grammarLanguageComboBox.setVisible(false);
        grammarLanguageComboBox.setManaged(false);
        packLanguageComboBox.setVisible(false);
        packLanguageComboBox.setManaged(false);

        updatingSelectors = true;
        try {
            grammarLanguageComboBox.getItems().setAll(activeLang);
            grammarLanguageComboBox.setValue(activeLang);
            String currentGLevel = grammarLevelComboBox.getValue();
            grammarLevelComboBox.getItems().setAll(scopedLevels);
            grammarLevelComboBox.setValue(scopedLevels.contains(currentGLevel) ? currentGLevel : LEVEL_ALL);

            packLanguageComboBox.getItems().setAll(activeLang.name());
            packLanguageComboBox.setValue(activeLang.name());
            String currentPLevel = packLevelComboBox.getValue();
            packLevelComboBox.getItems().setAll(scopedLevels);
            packLevelComboBox.setValue(scopedLevels.contains(currentPLevel) ? currentPLevel : LEVEL_ALL);
        } finally {
            updatingSelectors = false;
        }
        updateGrammarSearchPrompt();
    }

    @Override
    public void refresh() {
        applyActiveLearningLanguage();
        refreshLocalizedState();
        if (ttsSpeedSelector != null) {
            ttsSpeedSelector.syncFromSettings();
        }
        if (packTtsSpeedSelector != null) {
            packTtsSpeedSelector.syncFromSettings();
        }
        if (grammarGeneratorTtsSpeedButton != null) {
            grammarGeneratorTtsSpeedButton.syncFromSettings();
        }
        generatorTtsVoiceAvailability.clear();
        if (selectedGrammarPoint != null
                && grammarGeneratorSectionBox != null
                && grammarGeneratorSectionBox.isVisible()) {
            probeGeneratorTtsVoiceAsync(selectedGrammarPoint.language());
        }
        loadGrammarPointsAsync();
        loadPacksAsync();
    }

    private void configureTtsSpeedSelector() {
        if (ttsSpeedHost != null) {
            ttsSpeedSelector = new TtsSpeedSelector(ttsManager, localizationManager, backgroundTaskExecutor);
            ttsSpeedSelector.setId("libraryTtsSpeedSelector");
            ttsSpeedHost.getChildren().setAll(ttsSpeedSelector);
        }
        if (packTtsSpeedHost != null) {
            packTtsSpeedSelector = new TtsSpeedSelector(ttsManager, localizationManager, backgroundTaskExecutor);
            packTtsSpeedSelector.setId("libraryPackTtsSpeedSelector");
            packTtsSpeedHost.getChildren().setAll(packTtsSpeedSelector);
        }
    }

    /**
     * Chuyển đổi thẻ đang hiển thị (0 = Lý thuyết ngữ pháp, 1 = Kho bộ thẻ có sẵn).
     *
     * @param tabIndex chỉ số thẻ cần chọn
     */
    public void selectTab(int tabIndex) {
        if (tabIndex >= 0 && tabIndex < libraryTabPane.getTabs().size()) {
            libraryTabPane.getSelectionModel().select(tabIndex);
        }
    }

    /**
     * Chọn ngôn ngữ lọc cho thẻ Lý thuyết ngữ pháp (thuận tiện cho kiểm thử và gọi lập trình).
     *
     * @param language ngôn ngữ đích JA hoặc EN
     */
    public void selectGrammarLanguage(TargetLanguage language) {
        if (language != null) {
            grammarLanguageComboBox.setValue(language);
        }
    }

    /**
     * Chọn trình độ lọc cho thẻ Lý thuyết ngữ pháp.
     *
     * @param levelCode mã trình độ hoặc ALL
     */
    public void selectGrammarLevel(String levelCode) {
        if (levelCode != null && grammarLevelComboBox.getItems().contains(levelCode)) {
            grammarLevelComboBox.setValue(levelCode);
        }
    }

    /**
     * Đặt từ khóa tìm kiếm trên thẻ Lý thuyết ngữ pháp.
     *
     * @param keyword chuỗi tìm kiếm
     */
    public void setGrammarSearchText(String keyword) {
        grammarSearchField.setText(keyword == null ? "" : keyword);
    }

    /**
     * Lấy danh sách điểm ngữ pháp đang hiển thị trong ListView.
     *
     * @return danh sách bất biến các điểm ngữ pháp hiện tại
     */
    public List<GrammarPoint> getDisplayedGrammarPoints() {
        return List.copyOf(grammarListView.getItems());
    }

    /**
     * Lấy danh sách gói học liệu đang hiển thị trong thẻ Kho bộ thẻ có sẵn.
     *
     * @return danh sách trạng thái gói học liệu hiện tại
     */
    public List<CurriculumPackStatus> getDisplayedPacks() {
        return lastLoadedPacks;
    }

    /**
     * Đặt từ khóa tìm kiếm trên thẻ Kho bộ thẻ có sẵn (khớp tên gói, mô tả hoặc từ vựng bên trong).
     *
     * @param keyword chuỗi tìm kiếm
     */
    public void setPackSearchText(String keyword) {
        if (packSearchField != null) {
            packSearchField.setText(keyword == null ? "" : keyword);
        }
    }

    /**
     * Gắn dịch vụ sinh câu ví dụ ngoại tuyến cho thẻ Lý thuyết ngữ pháp.
     * Nếu giao diện đã khởi tạo và có điểm ngữ pháp đang chọn, tự động làm mới khối sinh câu.
     *
     * @param sentenceGeneratorService dịch vụ sinh câu ngoại tuyến (có thể null)
     */
    public void setSentenceGeneratorService(SentenceGeneratorService sentenceGeneratorService) {
        this.sentenceGeneratorService = sentenceGeneratorService;
        if (grammarListView != null) {
            loadGrammarPointsAsync();
        }
        if (grammarGeneratorSectionBox != null) {
            if (selectedGrammarPoint != null) {
                refreshGrammarGeneratorForSelection(selectedGrammarPoint);
            } else {
                cancelGeneratorTtsPlayback();
                generatorRequestSequence.incrementAndGet();
                clearGeneratorCachedState();
                clearGeneratorOutputNodes();
                setGrammarGeneratorVisible(false);
            }
        }
    }

    /**
     * Gắn hàm xử lý hộp thoại tùy chỉnh khi lưu câu ví dụ vừa sinh vào bộ thẻ
     * (chủ yếu dùng cho kiểm thử tự động không mở hộp thoại chặn).
     *
     * @param handler hàm nhận danh sách bộ thẻ đã lọc theo ngôn ngữ đích và dữ liệu điền sẵn
     */
    public void setSaveGeneratedSentenceDialogHandler(
            BiFunction<List<Deck>, CardEditorDialog.CardPrefillData, Optional<CardEditorDialog.CardFormData>> handler
    ) {
        this.saveGeneratedSentenceDialogHandler = handler;
    }

    /**
     * Xây dựng dữ liệu điền sẵn {@link CardEditorDialog.CardPrefillData} dạng {@link CardType#PHRASE}
     * cho một câu ví dụ vừa sinh từ điểm ngữ pháp đang xem.
     *
     * @param point điểm ngữ pháp hiện tại
     * @param sentence câu ví dụ vừa sinh thành công
     * @param rawSegments danh sách phân đoạn Furigana gốc chưa qua bộ lọc JLPT
     * @return đối tượng dữ liệu điền sẵn để mở hộp thoại tạo thẻ
     */
    public CardEditorDialog.CardPrefillData buildGeneratedSentenceCardPrefill(
            GrammarPoint point,
            GeneratedSentence sentence,
            List<FuriganaSegment> rawSegments
    ) {
        Objects.requireNonNull(point, "point must not be null");
        Objects.requireNonNull(sentence, "sentence must not be null");
        boolean isJapanese = point.language() == TargetLanguage.JA;
        boolean useEnglish = isEnglishUi();

        String term = sentence.surfaceText();
        String reading = isJapanese ? sentence.readingText() : "";
        String preferredTranslation = useEnglish ? sentence.translationEn() : sentence.translationVi();
        String fallbackTranslation = useEnglish ? sentence.translationVi() : sentence.translationEn();
        String meaning = firstNonBlank(preferredTranslation, fallbackTranslation);
        if (meaning == null) {
            meaning = "";
        }
        String partOfSpeech = localizePartOfSpeech("phrase", useEnglish);
        String furigana = "";
        if (isJapanese && rawSegments != null && !rawSegments.isEmpty()) {
            furigana = rawSegments.stream()
                    .map(FuriganaSegment::toBracketNotation)
                    .collect(Collectors.joining());
        }
        String level = point.level() == null ? "" : point.level().code();

        return new CardEditorDialog.CardPrefillData(
                point.language(),
                CardType.PHRASE,
                term,
                reading,
                meaning,
                partOfSpeech,
                furigana,
                level,
                List.of()
        );
    }

    /**
     * Chọn một điểm ngữ pháp theo mã định danh trong danh sách bên trái (thuận tiện cho kiểm thử và gọi lập trình).
     *
     * @param grammarPointId mã điểm ngữ pháp cần chọn
     */
    public void selectGrammarPointById(String grammarPointId) {
        if (grammarPointId == null || grammarListView == null) {
            return;
        }
        for (GrammarPoint point : grammarListView.getItems()) {
            if (point.id().equals(grammarPointId)) {
                grammarListView.getSelectionModel().select(point);
                return;
            }
        }
    }

    /**
     * Chọn một gói bộ thẻ theo mã gói trong danh sách bên trái (thuận tiện cho kiểm thử và gọi lập trình).
     *
     * @param packId mã gói cần chọn
     */
    public void selectPackById(String packId) {
        if (packId == null || packsListView == null) {
            return;
        }
        for (CurriculumPackStatus status : packsListView.getItems()) {
            if (status.pack().packId().equals(packId)) {
                packsListView.getSelectionModel().select(status);
                return;
            }
        }
    }

    /**
     * Lấy trạng thái gói bộ thẻ đang được chọn xem trước ở khung bên phải.
     *
     * @return trạng thái gói đang chọn (hoặc null nếu chưa chọn)
     */
    public CurriculumPackStatus getSelectedPackStatus() {
        return selectedPackStatus;
    }

    /**
     * Lấy danh sách thẻ xem trước của gói bộ thẻ đang được chọn.
     *
     * @return danh sách bất biến các thẻ xem trước hiện tại
     */
    public List<CurriculumPackCardPreview> getDisplayedPackPreviewCards() {
        return selectedPackCards;
    }

    /**
     * Gắn bộ xử lý điều hướng sang Trình duyệt thẻ khi người dùng nhấn Duyệt thẻ trên gói đã cài đặt.
     *
     * @param openBrowserHandler hàm nhận mã bộ thẻ để mở trong Trình duyệt thẻ (có thể null)
     */
    public void setOpenBrowserHandler(LongConsumer openBrowserHandler) {
        this.openBrowserHandler = openBrowserHandler;
    }

    /**
     * Gắn kho lưu trữ trạng thái ôn tập tùy chọn để hiển thị tiến độ học thực tế (số thẻ đã học / tổng thẻ).
     *
     * @param reviewStateRepository kho lưu trữ trạng thái ôn tập FSRS-6 (có thể null)
     */
    public void setReviewStateRepository(ReviewStateRepository reviewStateRepository) {
        this.reviewStateRepository = reviewStateRepository;
    }

    /**
     * Kích hoạt cài đặt bất đồng bộ một gói học liệu theo mã gói.
     *
     * @param packId mã gói học liệu cần cài đặt
     */
    public void installPackAsync(String packId) {
        if (packId == null || packId.isBlank() || installingPackIds.contains(packId)) {
            return;
        }
        installingPackIds.add(packId);
        packsListView.refresh();
        if (selectedPackStatus != null && selectedPackStatus.pack().packId().equals(packId)) {
            updateSelectedPackHeaderActions(selectedPackStatus);
        }

        backgroundTaskExecutor.runAsync(
                () -> curriculumLibraryService.installPack(packId),
                result -> {
                    installingPackIds.remove(packId);
                    handlePackInstallSuccess(result);
                },
                error -> {
                    installingPackIds.remove(packId);
                    showPackStatus("library.packs.status.installFailed", true);
                    packsListView.refresh();
                    if (selectedPackStatus != null) {
                        updateSelectedPackHeaderActions(selectedPackStatus);
                    }
                }
        );
    }

    @FXML
    private void handleClearPackFilter() {
        updatingSelectors = true;
        try {
            packLanguageComboBox.setValue(LANG_ALL);
            packLevelComboBox.getItems().setAll(ALL_LEVELS);
            packLevelComboBox.setValue(LEVEL_ALL);
            if (packSearchField != null) {
                packSearchField.clear();
            }
        } finally {
            updatingSelectors = false;
        }
        loadPacksAsync();
    }

    @FXML
    private void handleInstallSelectedPack() {
        if (selectedPackStatus != null && !selectedPackStatus.installed()) {
            installPackAsync(selectedPackStatus.pack().packId());
        }
    }

    @FXML
    private void handleOpenSelectedPackStudy() {
        if (selectedPackStatus != null
                && selectedPackStatus.installed()
                && selectedPackStatus.installedDeckId() != null
                && openStudyHandler != null) {
            openStudyHandler.accept(selectedPackStatus.installedDeckId());
        }
    }

    @FXML
    private void handleBrowseSelectedPackCards() {
        if (selectedPackStatus != null
                && selectedPackStatus.installed()
                && selectedPackStatus.installedDeckId() != null
                && openBrowserHandler != null) {
            openBrowserHandler.accept(selectedPackStatus.installedDeckId());
        }
    }

    @FXML
    private void handleGenerateRandomSentence() {
        GrammarPoint point = selectedGrammarPoint;
        if (point == null || sentenceGeneratorService == null) {
            return;
        }
        ProficiencyLevel vocabLevel = resolveActiveGeneratorVocabLevel(point.language());
        regenerateGrammarSentenceAsync(point, vocabLevel);
    }

    @FXML
    private void handleSpeakGeneratedSentence() {
        if (currentGeneratedView == null
                || !(currentGeneratedView.result() instanceof GenerationResult.Success success)) {
            return;
        }
        TargetLanguage language = resolveCurrentGeneratorLanguage();
        if (!Boolean.TRUE.equals(generatorTtsVoiceAvailability.get(language))) {
            return;
        }
        String surface = success.sentence().surfaceText();
        if (surface == null || surface.isBlank()) {
            return;
        }
        generatorTtsActive.set(true);
        long generation = ttsPlaybackGeneration.incrementAndGet();
        backgroundTaskExecutor.runAsync(
                () -> {
                    ttsManager.stop();
                    return ttsManager.speak(surface, language);
                },
                result -> {
                    if (generation == ttsPlaybackGeneration.get()) {
                        generatorTtsActive.set(false);
                        if (result != null && !result.succeeded()) {
                            showGeneratorFeedback("tts.status.failed", true);
                            showGrammarActionStatus("tts.status.failed", true);
                        }
                    }
                },
                error -> {
                    if (generation == ttsPlaybackGeneration.get()) {
                        generatorTtsActive.set(false);
                        showGeneratorFeedback("tts.status.failed", true);
                        showGrammarActionStatus("tts.status.failed", true);
                    }
                }
        );
    }

    @FXML
    private void handleSaveGeneratedSentenceToDeck() {
        GrammarPoint point = selectedGrammarPoint;
        if (point == null
                || currentGeneratedView == null
                || !(currentGeneratedView.result() instanceof GenerationResult.Success success)) {
            return;
        }
        CardEditorDialog.CardPrefillData prefill = buildGeneratedSentenceCardPrefill(
                point,
                success.sentence(),
                currentGeneratedView.furiganaSegments()
        );
        TargetLanguage targetLanguage = point.language();

        backgroundTaskExecutor.runAsync(
                () -> deckService.listAllDecks().stream()
                        .filter(deck -> deck.targetLanguage() == targetLanguage)
                        .toList(),
                decks -> openSaveGeneratedSentenceDialog(decks, prefill),
                error -> {
                    showGeneratorFeedback("library.grammar.generator.status.sentenceSaveFailed", true);
                    showGrammarActionStatus("library.grammar.generator.status.sentenceSaveFailed", true);
                }
        );
    }

    @FXML
    private void handleCloseGeneratorInspector() {
        clearGeneratorInspector();
    }

    @FXML
    private void handleClearGrammarFilter() {
        updatingSelectors = true;
        try {
            grammarLevelComboBox.setValue(LEVEL_ALL);
            grammarSearchField.clear();
        } finally {
            updatingSelectors = false;
        }
        loadGrammarPointsAsync();
    }

    @FXML
    private void handleAddGrammarToDeck() {
        GrammarPoint point = selectedGrammarPoint;
        if (point == null) {
            return;
        }
        boolean useEnglish = isEnglishUi();
        List<CardExample> prefillExamples = new ArrayList<>();
        int order = 1;
        for (GrammarExample example : point.examples()) {
            String sentence = example.reading().isBlank()
                    ? example.sentence()
                    : example.sentence() + " (" + example.reading() + ")";
            String translation = useEnglish ? example.meaningEn() : example.meaningVi();
            DefinitionLanguage transLang = useEnglish ? DefinitionLanguage.EN : DefinitionLanguage.VI;
            prefillExamples.add(new CardExample(null, null, sentence, translation, transLang, order++));
        }

        CardEditorDialog.CardPrefillData prefill = new CardEditorDialog.CardPrefillData(
                point.language(),
                CardType.GRAMMAR,
                point.title(),
                point.pattern(),
                useEnglish ? point.summaryEn() : point.summaryVi(),
                "Grammar",
                "",
                point.level().code(),
                prefillExamples
        );

        backgroundTaskExecutor.runAsync(
                deckService::listAllDecks,
                decks -> openAddGrammarCardDialog(decks, prefill),
                error -> showGrammarActionStatus("library.grammar.status.saveFailed", true)
        );
    }

    private void bindStaticLocalization() {
        localizationManager.bind(titleLabel, "library.title");
        localizationManager.bind(subtitleLabel, "library.subtitle");
        grammarTab.textProperty().bind(Bindings.createStringBinding(
                () -> localizationManager.get("library.tab.grammar"), localizationManager.localeProperty()));
        packsTab.textProperty().bind(Bindings.createStringBinding(
                () -> localizationManager.get("library.tab.packs"), localizationManager.localeProperty()));
        localizationManager.bind(grammarClearButton, "dictionary.action.clear");
        localizationManager.bind(grammarDetailEmptyTitleLabel, "library.grammar.detailEmptyTitle");
        localizationManager.bind(grammarDetailEmptyDescLabel, "library.grammar.detailEmptyDescription");
        localizationManager.bind(addGrammarCardButton, "library.grammar.action.addCard");
        localizationManager.bind(grammarPatternHeadingLabel, "library.grammar.heading.pattern");
        localizationManager.bind(grammarSummaryHeadingLabel, "library.grammar.heading.summary");
        localizationManager.bind(grammarExplanationHeadingLabel, "library.grammar.heading.explanation");
        localizationManager.bind(grammarUsageHeadingLabel, "library.grammar.heading.usageNotes");
        localizationManager.bind(grammarExamplesHeadingLabel, "library.grammar.heading.examples");
        if (ttsSpeedLabel != null) {
            localizationManager.bind(ttsSpeedLabel, "tts.speed.label");
        }
        if (grammarGeneratorHeadingLabel != null) {
            localizationManager.bind(grammarGeneratorHeadingLabel, "library.grammar.generator.heading");
        }
        if (grammarGeneratorHintLabel != null) {
            localizationManager.bind(grammarGeneratorHintLabel, "library.grammar.generator.hint");
        }
        if (grammarGeneratorButton != null) {
            localizationManager.bind(grammarGeneratorButton, "library.grammar.generator.action.generate");
        }
        if (grammarGeneratorFuriganaCheckBox != null) {
            localizationManager.bind(grammarGeneratorFuriganaCheckBox, "library.grammar.generator.showFurigana");
        }
        if (grammarGeneratorSpeakButton != null) {
            localizationManager.bind(grammarGeneratorSpeakButton, "library.grammar.generator.action.listen");
        }
        if (grammarGeneratorSaveCardButton != null) {
            localizationManager.bind(grammarGeneratorSaveCardButton, "library.grammar.generator.action.saveToDeck");
        }
        if (grammarGeneratorInspectorKanjiHeadingLabel != null) {
            localizationManager.bind(
                    grammarGeneratorInspectorKanjiHeadingLabel,
                    "library.grammar.generator.inspector.kanjiHeading"
            );
        }
        localizationManager.bind(grammarKanjiHeadingLabel, "library.grammar.heading.kanji");
        localizationManager.bind(grammarKanjiHintLabel, "library.grammar.kanjiHint");
        if (packClearButton != null) {
            localizationManager.bind(packClearButton, "dictionary.action.clear");
        }
        if (packDetailEmptyTitleLabel != null) {
            localizationManager.bind(packDetailEmptyTitleLabel, "library.packs.detailEmptyTitle");
        }
        if (packDetailEmptyDescLabel != null) {
            localizationManager.bind(packDetailEmptyDescLabel, "library.packs.detailEmptyDescription");
        }
        if (packOpenStudyButton != null) {
            localizationManager.bind(packOpenStudyButton, "library.packs.action.openStudy");
        }
        if (packBrowseCardsButton != null) {
            localizationManager.bind(packBrowseCardsButton, "library.packs.action.browseCards");
        }
        if (packBreakdownHeadingLabel != null) {
            localizationManager.bind(packBreakdownHeadingLabel, "library.packs.heading.breakdown");
        }
        if (packTtsSpeedLabel != null) {
            localizationManager.bind(packTtsSpeedLabel, "tts.speed.label");
        }
    }

    private void configureGrammarControls() {
        grammarLanguageComboBox.setConverter(new StringConverter<>() {
            @Override
            public String toString(TargetLanguage language) {
                if (language == null) {
                    return "";
                }
                return formatLanguage(language);
            }

            @Override
            public TargetLanguage fromString(String value) {
                return TargetLanguage.JA;
            }
        });
        grammarLanguageComboBox.getItems().setAll(TargetLanguage.JA, TargetLanguage.EN);
        grammarLanguageComboBox.setValue(TargetLanguage.JA);

        grammarLevelComboBox.setConverter(createGrammarLevelConverter());
        grammarLevelComboBox.setCellFactory(listView -> createGrammarLevelCell());
        grammarLevelComboBox.setButtonCell(createGrammarLevelCell());
        grammarLevelComboBox.getItems().setAll(JA_LEVELS);
        grammarLevelComboBox.setValue(LEVEL_ALL);

        grammarLanguageComboBox.valueProperty().addListener((obs, oldLang, newLang) -> {
            if (updatingSelectors || newLang == null) {
                return;
            }
            updatingSelectors = true;
            try {
                grammarLevelCounts = Map.of();
                generatorSupportedGrammarIds = Set.of();
                List<String> levels = newLang == TargetLanguage.JA ? JA_LEVELS : EN_LEVELS;
                grammarLevelComboBox.getItems().setAll(levels);
                grammarLevelComboBox.setValue(LEVEL_ALL);
                refreshGrammarLevelComboBoxRendering();
            } finally {
                updatingSelectors = false;
            }
            updateGrammarSearchPrompt();
            loadGrammarPointsAsync();
        });

        grammarLevelComboBox.valueProperty().addListener((obs, oldVal, newVal) -> {
            if (!updatingSelectors) {
                loadGrammarPointsAsync();
            }
        });

        grammarSearchField.textProperty().addListener((obs, oldText, newText) -> {
            if (!updatingSelectors) {
                loadGrammarPointsAsync();
            }
        });

        grammarListView.setCellFactory(listView -> new ListCell<>() {
            @Override
            protected void updateItem(GrammarPoint item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setGraphic(null);
                    setText(null);
                    return;
                }
                VBox cellBox = new VBox(4);
                cellBox.getStyleClass().add("dictionary-list-card");
                SakuraHoverEffectHelper.installCursorGlow(cellBox);
                cellBox.setMinWidth(0.0);
                cellBox.prefWidthProperty().bind(Bindings.max(0.0, listView.widthProperty().subtract(32)));
                cellBox.maxWidthProperty().bind(Bindings.max(0.0, listView.widthProperty().subtract(32)));

                HBox topRow = new HBox(8);
                topRow.setAlignment(Pos.CENTER_LEFT);
                Label title = new Label(item.title());
                title.getStyleClass().add("dictionary-cell-term");
                title.setWrapText(true);
                title.setMinHeight(Region.USE_PREF_SIZE);
                HBox.setHgrow(title, Priority.ALWAYS);
                title.setMaxWidth(Double.MAX_VALUE);

                Label levelBadge = new Label(item.level().code());
                levelBadge.getStyleClass().add("dictionary-level-badge");
                levelBadge.setMinWidth(Region.USE_PREF_SIZE);
                levelBadge.setMinHeight(Region.USE_PREF_SIZE);
                if (generatorSupportedGrammarIds.contains(item.id())) {
                    Label generatorBadge = new Label(localizationManager.get("library.grammar.badge.generator"));
                    generatorBadge.getStyleClass().add("library-generator-supported-badge");
                    generatorBadge.setMinWidth(Region.USE_PREF_SIZE);
                    generatorBadge.setMinHeight(Region.USE_PREF_SIZE);
                    generatorBadge.setTooltip(new Tooltip(
                            localizationManager.get("library.grammar.badge.generatorTooltip")));
                    topRow.getChildren().addAll(title, generatorBadge, levelBadge);
                } else {
                    topRow.getChildren().addAll(title, levelBadge);
                }

                Label pattern = new Label(item.pattern());
                pattern.getStyleClass().add("dictionary-cell-reading");
                pattern.setWrapText(true);
                pattern.setMinHeight(Region.USE_PREF_SIZE);

                Label summary = new Label(isEnglishUi() ? item.summaryEn() : item.summaryVi());
                summary.getStyleClass().add("dictionary-cell-meaning");
                summary.setWrapText(true);
                summary.setMinHeight(Region.USE_PREF_SIZE);

                cellBox.getChildren().addAll(topRow, pattern, summary);
                setGraphic(cellBox);
                setText(null);
            }
        });

        grammarListView.getSelectionModel().selectedItemProperty().addListener((obs, oldItem, newItem) -> {
            selectedGrammarPoint = newItem;
            if (newItem == null) {
                showEmptyGrammarDetail();
            } else {
                displayGrammarDetail(newItem, false);
            }
        });

        updateGrammarSearchPrompt();
        updateGrammarListPlaceholder();
    }

    private void configureGrammarGeneratorControls() {
        if (grammarGeneratorSectionBox == null) {
            return;
        }
        grammarGeneratorButton.setGraphic(VectorIconHelper.createIcon(Icon.SHUFFLE, 14.0, "vector-icon-white"));
        MotionHelper.installTactileFeedback(grammarGeneratorButton);

        if (grammarGeneratorSpeakButton != null) {
            grammarGeneratorSpeakButton.setGraphic(VectorIconHelper.createIcon(Icon.SPEAKER, 14.0));
            MotionHelper.installTactileFeedback(grammarGeneratorSpeakButton);
        }
        if (grammarGeneratorTtsGroup != null) {
            grammarGeneratorTtsSpeedButton = new TtsSpeedDropdownButton(
                    ttsManager, localizationManager, backgroundTaskExecutor, false
            );
            grammarGeneratorTtsSpeedButton.setId("grammarGeneratorTtsSpeedButton");
            grammarGeneratorTtsGroup.getChildren().add(grammarGeneratorTtsSpeedButton);
            TtsSpeedDropdownButton.configureSplitGroup(
                    grammarGeneratorTtsGroup, grammarGeneratorSpeakButton, grammarGeneratorTtsSpeedButton);
            grammarGeneratorTtsSpeedButton.setOnRateChanged(rate -> {
                TargetLanguage lang = resolveCurrentGeneratorLanguage();
                if (ttsManager != null
                        && lang != null
                        && !Boolean.FALSE.equals(generatorTtsVoiceAvailability.get(lang))
                        && currentGeneratedView != null
                        && currentGeneratedView.result() instanceof GenerationResult.Success success) {
                    ttsManager.prefetchAsync(success.sentence().surfaceText(), lang, rate);
                }
            });

            generatorTtsTooltip = new Tooltip(localizationManager.get("library.grammar.generator.tts.tooltip"));
            Tooltip.install(grammarGeneratorTtsGroup, generatorTtsTooltip);
        }
        if (grammarGeneratorSaveCardButton != null) {
            grammarGeneratorSaveCardButton.setGraphic(VectorIconHelper.createIcon(Icon.PLUS, 14.0));
            MotionHelper.installTactileFeedback(grammarGeneratorSaveCardButton);
        }
        if (grammarGeneratorInspectorCloseButton != null) {
            grammarGeneratorInspectorCloseButton.setGraphic(VectorIconHelper.createIcon(Icon.CLEAR, 13.0));
            MotionHelper.installTactileFeedback(grammarGeneratorInspectorCloseButton);
            generatorInspectorCloseTooltip = new Tooltip(
                    localizationManager.get("library.grammar.generator.inspector.closeTooltip"));
            grammarGeneratorInspectorCloseButton.setTooltip(generatorInspectorCloseTooltip);
            grammarGeneratorInspectorCloseButton.setAccessibleText(
                    localizationManager.get("library.grammar.generator.inspector.closeTooltip"));
        }

        grammarGeneratorFuriganaView = new FuriganaView();
        grammarGeneratorFuriganaView.setId("grammarGeneratorFuriganaView");
        grammarGeneratorFuriganaView.setMinWidth(0.0);
        grammarGeneratorFuriganaView.setMaxWidth(Double.MAX_VALUE);
        grammarGeneratorFuriganaView.showFuriganaProperty().bind(grammarGeneratorFuriganaCheckBox.selectedProperty());
        grammarGeneratorFuriganaView.setOnSegmentSelected(this::handleGeneratorSegmentSelected);
        grammarGeneratorFuriganaHost.getChildren().setAll(grammarGeneratorFuriganaView);

        SelectableTextHelper.makeSelectable(
                grammarGeneratorPlainSentenceLabel,
                grammarGeneratorTranslationLabel,
                grammarGeneratorInspectorTermLabel,
                grammarGeneratorInspectorReadingLabel,
                grammarGeneratorInspectorMeaningLabel
        );

        grammarGeneratorVocabLevelComboBox.setConverter(new StringConverter<>() {
            @Override
            public String toString(ProficiencyLevel level) {
                return formatGeneratorVocabLevel(level);
            }

            @Override
            public ProficiencyLevel fromString(String value) {
                return grammarGeneratorVocabLevelComboBox.getValue();
            }
        });
        grammarGeneratorVocabLevelComboBox.setCellFactory(listView -> createGeneratorVocabLevelCell());
        grammarGeneratorVocabLevelComboBox.setButtonCell(createGeneratorVocabLevelCell());

        if (grammarGeneratorFuriganaFilterComboBox != null) {
            grammarGeneratorFuriganaFilterComboBox.setConverter(new StringConverter<>() {
                @Override
                public String toString(String code) {
                    return formatGeneratorFuriganaFilter(code);
                }

                @Override
                public String fromString(String value) {
                    return grammarGeneratorFuriganaFilterComboBox.getValue();
                }
            });
            grammarGeneratorFuriganaFilterComboBox.setCellFactory(listView -> createGeneratorFuriganaFilterCell());
            grammarGeneratorFuriganaFilterComboBox.setButtonCell(createGeneratorFuriganaFilterCell());
            grammarGeneratorFuriganaFilterComboBox.disableProperty()
                    .bind(grammarGeneratorFuriganaCheckBox.selectedProperty().not());
        }

        updatingGeneratorSelectors = true;
        try {
            grammarGeneratorVocabLevelComboBox.getItems().setAll(GENERATOR_JA_LEVELS);
            grammarGeneratorVocabLevelComboBox.setValue(selectedJaGeneratorVocabLevel);
            if (grammarGeneratorFuriganaFilterComboBox != null) {
                grammarGeneratorFuriganaFilterComboBox.getItems().setAll(GENERATOR_FURIGANA_HIDE_OPTIONS);
                grammarGeneratorFuriganaFilterComboBox.setValue(selectedJaFuriganaHideLevel);
            }
        } finally {
            updatingGeneratorSelectors = false;
        }

        grammarGeneratorVocabLevelComboBox.valueProperty().addListener((obs, oldLevel, newLevel) -> {
            if (updatingGeneratorSelectors || newLevel == null) {
                return;
            }
            GrammarPoint point = selectedGrammarPoint;
            if (point == null) {
                return;
            }
            if (point.language() == TargetLanguage.JA && newLevel.isJlpt()) {
                selectedJaGeneratorVocabLevel = newLevel;
            } else if (point.language() == TargetLanguage.EN && newLevel.isCefr()) {
                selectedEnGeneratorVocabLevel = newLevel;
            }
            regenerateGrammarSentenceAsync(point, newLevel);
        });

        if (grammarGeneratorFuriganaFilterComboBox != null) {
            grammarGeneratorFuriganaFilterComboBox.valueProperty().addListener((obs, oldVal, newVal) -> {
                if (updatingGeneratorSelectors || newVal == null) {
                    return;
                }
                selectedJaFuriganaHideLevel = newVal;
                applyGeneratorFuriganaDisplay();
            });
        }
    }

    private ListCell<ProficiencyLevel> createGeneratorVocabLevelCell() {
        return new ListCell<>() {
            @Override
            protected void updateItem(ProficiencyLevel item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else {
                    setText(formatGeneratorVocabLevel(item));
                }
            }
        };
    }

    private String formatGeneratorVocabLevel(ProficiencyLevel level) {
        if (level == null) {
            return "";
        }
        return localizationManager.get("library.grammar.generator.vocabLevelItem", level.code());
    }

    private ListCell<String> createGeneratorFuriganaFilterCell() {
        return new ListCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else {
                    setText(formatGeneratorFuriganaFilter(item));
                }
            }
        };
    }

    private String formatGeneratorFuriganaFilter(String code) {
        if (code == null || FURIGANA_HIDE_NONE.equals(code)) {
            return localizationManager.get("library.grammar.generator.furiganaFilter.none");
        }
        return localizationManager.get("library.grammar.generator.furiganaFilter.hideLevel", code);
    }

    private ProficiencyLevel syncGeneratorControlsForLanguage(TargetLanguage language) {
        boolean isEnglish = language == TargetLanguage.EN;
        boolean isJapanese = language == TargetLanguage.JA;
        List<ProficiencyLevel> allowedLevels = isEnglish ? GENERATOR_EN_LEVELS : GENERATOR_JA_LEVELS;
        ProficiencyLevel preferred = isEnglish ? selectedEnGeneratorVocabLevel : selectedJaGeneratorVocabLevel;
        ProficiencyLevel resolved = allowedLevels.contains(preferred) ? preferred : allowedLevels.getFirst();

        if (grammarGeneratorVocabLevelComboBox != null) {
            updatingGeneratorSelectors = true;
            try {
                grammarGeneratorVocabLevelComboBox.getItems().setAll(allowedLevels);
                grammarGeneratorVocabLevelComboBox.setValue(resolved);
                if (grammarGeneratorFuriganaFilterComboBox != null) {
                    grammarGeneratorFuriganaFilterComboBox.setValue(selectedJaFuriganaHideLevel);
                }
            } finally {
                updatingGeneratorSelectors = false;
            }
        }
        if (grammarGeneratorFuriganaCheckBox != null) {
            grammarGeneratorFuriganaCheckBox.setVisible(isJapanese);
            grammarGeneratorFuriganaCheckBox.setManaged(isJapanese);
        }
        if (grammarGeneratorFuriganaFilterComboBox != null) {
            grammarGeneratorFuriganaFilterComboBox.setVisible(isJapanese);
            grammarGeneratorFuriganaFilterComboBox.setManaged(isJapanese);
        }
        return resolved;
    }

    private TargetLanguage resolveCurrentGeneratorLanguage() {
        if (generatorBoundLanguage != null) {
            return generatorBoundLanguage;
        }
        return selectedGrammarPoint != null ? selectedGrammarPoint.language() : TargetLanguage.JA;
    }

    private ProficiencyLevel resolveActiveGeneratorVocabLevel(TargetLanguage language) {
        ProficiencyLevel selected = grammarGeneratorVocabLevelComboBox == null
                ? null
                : grammarGeneratorVocabLevelComboBox.getValue();
        if (language == TargetLanguage.EN) {
            if (selected != null && selected.isCefr()) {
                return selected;
            }
            return selectedEnGeneratorVocabLevel;
        }
        if (selected != null && selected.isJlpt()) {
            return selected;
        }
        return selectedJaGeneratorVocabLevel;
    }

    private void refreshGrammarGeneratorForSelection(GrammarPoint point) {
        if (grammarGeneratorSectionBox == null) {
            return;
        }
        cancelGeneratorTtsPlayback();
        clearGeneratorInspector();
        clearGeneratorFeedback(true);

        if (point == null || sentenceGeneratorService == null) {
            generatorRequestSequence.incrementAndGet();
            clearGeneratorCachedState();
            clearGeneratorOutputNodes();
            setGrammarGeneratorVisible(false);
            if (grammarGeneratorButton != null) {
                grammarGeneratorButton.setDisable(false);
            }
            return;
        }

        long requestId = generatorRequestSequence.incrementAndGet();
        // Ẩn ngay khung sinh câu khi đổi mục để các điểm ngữ pháp chưa hỗ trợ không bao giờ bị nhấp nháy khung
        setGrammarGeneratorVisible(false);
        clearGeneratorOutputNodes();
        currentGeneratedView = null;
        currentGeneratorVocabLevel = null;
        currentGeneratorError = false;
        lastGeneratedSurface = null;
        generatorBoundGrammarId = point.id();
        generatorBoundLanguage = point.language();

        ProficiencyLevel vocabLevel = syncGeneratorControlsForLanguage(point.language());
        grammarGeneratorButton.setDisable(true);

        // Chạy kiểm tra hỗ trợ (có thể kích hoạt nạp lười bộ từ điển) và sinh câu đầu tiên ngoài luồng JavaFX
        backgroundTaskExecutor.runAsync(
                () -> {
                    if (!sentenceGeneratorService.hasGeneratorSupport(point.id())) {
                        return null;
                    }
                    return generateAvoidingImmediateDuplicate(point.id(), vocabLevel, null);
                },
                view -> {
                    if (requestId != generatorRequestSequence.get()
                            || selectedGrammarPoint == null
                            || !point.id().equals(selectedGrammarPoint.id())) {
                        return;
                    }
                    grammarGeneratorButton.setDisable(false);
                    if (view == null || isUnsupportedGrammarResult(view)) {
                        clearGeneratorOutputNodes();
                        setGrammarGeneratorVisible(false);
                        return;
                    }
                    setGrammarGeneratorVisible(true);
                    applyGeneratedSentenceView(point, vocabLevel, view);
                    probeGeneratorTtsVoiceAsync(point.language());
                    SakuraHoverEffectHelper.scheduleScrollPaneMinWidthSync(
                            grammarDetailScrollPane, grammarDetailHost, 380.0);
                },
                error -> {
                    if (requestId != generatorRequestSequence.get()
                            || selectedGrammarPoint == null
                            || !point.id().equals(selectedGrammarPoint.id())) {
                        return;
                    }
                    grammarGeneratorButton.setDisable(false);
                    if (grammarGeneratorSectionBox.isVisible()) {
                        currentGeneratedView = null;
                        currentGeneratorVocabLevel = vocabLevel;
                        currentGeneratorError = true;
                        renderGrammarGeneratorOutput(true);
                    }
                }
        );
    }

    private void regenerateGrammarSentenceAsync(GrammarPoint point, ProficiencyLevel vocabLevel) {
        if (grammarGeneratorSectionBox == null || point == null
                || sentenceGeneratorService == null || vocabLevel == null) {
            return;
        }
        cancelGeneratorTtsPlayback();
        clearGeneratorInspector();
        clearGeneratorFeedback(true);

        long requestId = generatorRequestSequence.incrementAndGet();
        String previousSurface = lastGeneratedSurface;
        grammarGeneratorButton.setDisable(true);

        backgroundTaskExecutor.runAsync(
                () -> generateAvoidingImmediateDuplicate(point.id(), vocabLevel, previousSurface),
                view -> {
                    if (requestId != generatorRequestSequence.get()
                            || selectedGrammarPoint == null
                            || !point.id().equals(selectedGrammarPoint.id())) {
                        return;
                    }
                    grammarGeneratorButton.setDisable(false);
                    if (view == null || isUnsupportedGrammarResult(view)) {
                        clearGeneratorOutputNodes();
                        setGrammarGeneratorVisible(false);
                        return;
                    }
                    setGrammarGeneratorVisible(true);
                    applyGeneratedSentenceView(point, vocabLevel, view);
                    probeGeneratorTtsVoiceAsync(point.language());
                    SakuraHoverEffectHelper.scheduleScrollPaneMinWidthSync(
                            grammarDetailScrollPane, grammarDetailHost, 380.0);
                },
                error -> {
                    if (requestId != generatorRequestSequence.get()
                            || selectedGrammarPoint == null
                            || !point.id().equals(selectedGrammarPoint.id())) {
                        return;
                    }
                    grammarGeneratorButton.setDisable(false);
                    if (grammarGeneratorSectionBox.isVisible()) {
                        currentGeneratedView = null;
                        currentGeneratorVocabLevel = vocabLevel;
                        currentGeneratorError = true;
                        renderGrammarGeneratorOutput(true);
                    }
                }
        );
    }

    private SentenceGeneratorService.GeneratedSentenceView generateAvoidingImmediateDuplicate(
            String grammarPointId,
            ProficiencyLevel vocabLevel,
            String previousSurface
    ) {
        SentenceGeneratorService.GeneratedSentenceView view =
                sentenceGeneratorService.generateSentence(grammarPointId, vocabLevel, null);
        if (previousSurface == null || view == null) {
            return view;
        }
        // Thử lại tối đa MAX_DUPLICATE_AVOIDANCE_RETRIES lần để tránh lặp đúng câu ngay trước đó
        for (int attempt = 0; attempt < MAX_DUPLICATE_AVOIDANCE_RETRIES; attempt++) {
            if (!(view.result() instanceof GenerationResult.Success success)) {
                return view;
            }
            if (!previousSurface.equals(success.sentence().surfaceText())) {
                return view;
            }
            SentenceGeneratorService.GeneratedSentenceView nextView =
                    sentenceGeneratorService.generateSentence(grammarPointId, vocabLevel, null);
            if (nextView == null) {
                return view;
            }
            view = nextView;
        }
        return view;
    }

    private void applyGeneratedSentenceView(
            GrammarPoint point,
            ProficiencyLevel vocabLevel,
            SentenceGeneratorService.GeneratedSentenceView view
    ) {
        generatorBoundGrammarId = point.id();
        generatorBoundLanguage = point.language();
        currentGeneratedView = view;
        currentGeneratorVocabLevel = vocabLevel;
        currentGeneratorError = false;
        if (view.result() instanceof GenerationResult.Success success) {
            lastGeneratedSurface = success.sentence().surfaceText();
            if (ttsManager != null && !Boolean.FALSE.equals(generatorTtsVoiceAvailability.get(point.language()))) {
                ttsManager.prefetchAsync(success.sentence().surfaceText(), point.language());
            }
        }
        renderGrammarGeneratorOutput(true);
    }

    private void refreshGrammarGeneratorLocalization() {
        if (grammarGeneratorSectionBox == null) {
            return;
        }
        updatingGeneratorSelectors = true;
        try {
            if (grammarGeneratorVocabLevelComboBox != null) {
                ProficiencyLevel current = grammarGeneratorVocabLevelComboBox.getValue();
                grammarGeneratorVocabLevelComboBox.setButtonCell(createGeneratorVocabLevelCell());
                grammarGeneratorVocabLevelComboBox.setCellFactory(lv -> createGeneratorVocabLevelCell());
                grammarGeneratorVocabLevelComboBox.setValue(null);
                grammarGeneratorVocabLevelComboBox.setValue(current);
            }
            if (grammarGeneratorFuriganaFilterComboBox != null) {
                String currentFilter = grammarGeneratorFuriganaFilterComboBox.getValue();
                grammarGeneratorFuriganaFilterComboBox.setButtonCell(createGeneratorFuriganaFilterCell());
                grammarGeneratorFuriganaFilterComboBox.setCellFactory(lv -> createGeneratorFuriganaFilterCell());
                grammarGeneratorFuriganaFilterComboBox.setValue(null);
                grammarGeneratorFuriganaFilterComboBox.setValue(currentFilter);
            }
        } finally {
            updatingGeneratorSelectors = false;
        }
        if (generatorInspectorCloseTooltip != null) {
            String closeTip = localizationManager.get("library.grammar.generator.inspector.closeTooltip");
            generatorInspectorCloseTooltip.setText(closeTip);
            if (grammarGeneratorInspectorCloseButton != null) {
                grammarGeneratorInspectorCloseButton.setAccessibleText(closeTip);
            }
        }
        if (grammarGeneratorSectionBox.isVisible()) {
            renderGrammarGeneratorOutput(false);
            updateGeneratorTtsUiState(resolveCurrentGeneratorLanguage());
            if (generatorFeedbackKey != null) {
                showGeneratorFeedback(generatorFeedbackKey, generatorFeedbackError, generatorFeedbackArgs);
                showGrammarActionStatus(generatorFeedbackKey, generatorFeedbackError, generatorFeedbackArgs);
            }
            if (inspectedGeneratorToken != null) {
                renderGeneratorInspectorCard();
            }
        }
    }

    private void renderGrammarGeneratorOutput(boolean refreshFuriganaSegments) {
        if (grammarGeneratorSectionBox == null) {
            return;
        }
        if (currentGeneratorError) {
            hideGeneratorSentenceNodes();
            grammarGeneratorUnavailableLabel.setText(localizationManager.get("library.grammar.generator.status.error"));
            grammarGeneratorUnavailableLabel.setVisible(true);
            grammarGeneratorUnavailableLabel.setManaged(true);
            return;
        }
        if (currentGeneratedView == null) {
            clearGeneratorOutputNodes();
            return;
        }

        GenerationResult result = currentGeneratedView.result();
        if (result instanceof GenerationResult.Success success) {
            grammarGeneratorUnavailableLabel.setText("");
            grammarGeneratorUnavailableLabel.setVisible(false);
            grammarGeneratorUnavailableLabel.setManaged(false);

            TargetLanguage language = resolveCurrentGeneratorLanguage();

            if (language == TargetLanguage.JA) {
                if (refreshFuriganaSegments) {
                    applyGeneratorFuriganaDisplay();
                } else {
                    grammarGeneratorFuriganaHost.setVisible(true);
                    grammarGeneratorFuriganaHost.setManaged(true);
                }

                grammarGeneratorPlainSentenceLabel.setText("");
                grammarGeneratorPlainSentenceLabel.setVisible(false);
                grammarGeneratorPlainSentenceLabel.setManaged(false);
            } else {
                grammarGeneratorFuriganaView.clear();
                grammarGeneratorFuriganaHost.setVisible(false);
                grammarGeneratorFuriganaHost.setManaged(false);

                grammarGeneratorPlainSentenceLabel.setText(success.sentence().surfaceText());
                grammarGeneratorPlainSentenceLabel.setVisible(true);
                grammarGeneratorPlainSentenceLabel.setManaged(true);
            }

            // Ưu tiên bản dịch theo ngôn ngữ giao diện hiện tại, dự phòng bản dịch còn lại và ẩn sạch nếu cả hai đều trống
            String preferredTranslation = isEnglishUi()
                    ? success.sentence().translationEn()
                    : success.sentence().translationVi();
            String fallbackTranslation = isEnglishUi()
                    ? success.sentence().translationVi()
                    : success.sentence().translationEn();
            String displayTranslation = firstNonBlank(preferredTranslation, fallbackTranslation);
            if (displayTranslation != null) {
                grammarGeneratorTranslationLabel.setText(displayTranslation);
                grammarGeneratorTranslationLabel.setVisible(true);
                grammarGeneratorTranslationLabel.setManaged(true);
            } else {
                grammarGeneratorTranslationLabel.setText("");
                grammarGeneratorTranslationLabel.setVisible(false);
                grammarGeneratorTranslationLabel.setManaged(false);
            }

            if (grammarGeneratorActionsRow != null) {
                grammarGeneratorActionsRow.setVisible(true);
                grammarGeneratorActionsRow.setManaged(true);
            }
            updateGeneratorTtsUiState(language);
            return;
        }

        if (result instanceof GenerationResult.Unavailable unavailable) {
            hideGeneratorSentenceNodes();
            if (unavailable.reason() == GenerationResult.UnavailableReason.UNSUPPORTED_GRAMMAR_POINT) {
                grammarGeneratorUnavailableLabel.setText("");
                grammarGeneratorUnavailableLabel.setVisible(false);
                grammarGeneratorUnavailableLabel.setManaged(false);
                setGrammarGeneratorVisible(false);
                return;
            }
            String message = formatUnavailableMessage(unavailable);
            grammarGeneratorUnavailableLabel.setText(message);
            grammarGeneratorUnavailableLabel.setVisible(true);
            grammarGeneratorUnavailableLabel.setManaged(true);
        }
    }

    private void applyGeneratorFuriganaDisplay() {
        if (currentGeneratedView == null
                || !(currentGeneratedView.result() instanceof GenerationResult.Success)
                || resolveCurrentGeneratorLanguage() != TargetLanguage.JA) {
            return;
        }
        List<FuriganaSegment> rawSegments = currentGeneratedView.furiganaSegments();
        String hideCode = selectedJaFuriganaHideLevel == null ? FURIGANA_HIDE_NONE : selectedJaFuriganaHideLevel;
        long filterSeq = generatorFuriganaFilterSequence.incrementAndGet();

        if (FURIGANA_HIDE_NONE.equals(hideCode) || kanjiLookupService == null) {
            grammarGeneratorFuriganaView.setSegments(rawSegments);
            grammarGeneratorFuriganaHost.setVisible(true);
            grammarGeneratorFuriganaHost.setManaged(true);
            return;
        }

        ProficiencyLevel hideLevel = ProficiencyLevel.of(hideCode);
        SentenceGeneratorService.GeneratedSentenceView targetView = currentGeneratedView;
        // Thực thi lọc cấp độ JLPT ngoài luồng JavaFX để tránh nạp tập dữ liệu Kanji trên FX Thread
        backgroundTaskExecutor.runAsync(
                () -> JlptFuriganaFilter.filterSegments(
                        rawSegments,
                        hideLevel,
                        kanjiLookupService::findOfflineJlptLevel
                ),
                filteredSegments -> {
                    if (filterSeq != generatorFuriganaFilterSequence.get()
                            || currentGeneratedView != targetView
                            || resolveCurrentGeneratorLanguage() != TargetLanguage.JA) {
                        return;
                    }
                    grammarGeneratorFuriganaView.setSegments(filteredSegments);
                    grammarGeneratorFuriganaHost.setVisible(true);
                    grammarGeneratorFuriganaHost.setManaged(true);
                },
                error -> {
                    if (filterSeq != generatorFuriganaFilterSequence.get()
                            || currentGeneratedView != targetView
                            || resolveCurrentGeneratorLanguage() != TargetLanguage.JA) {
                        return;
                    }
                    grammarGeneratorFuriganaView.setSegments(rawSegments);
                    grammarGeneratorFuriganaHost.setVisible(true);
                    grammarGeneratorFuriganaHost.setManaged(true);
                }
        );
    }

    private void probeGeneratorTtsVoiceAsync(TargetLanguage language) {
        if (language == null || grammarGeneratorSpeakButton == null) {
            return;
        }
        Boolean cached = generatorTtsVoiceAvailability.get(language);
        if (cached != null) {
            updateGeneratorTtsUiState(language);
            return;
        }
        // Vô hiệu hóa tạm thời trong khi kiểm tra giọng đọc ngoại tuyến trên luồng nền
        grammarGeneratorSpeakButton.setDisable(true);
        if (grammarGeneratorTtsSpeedButton != null) {
            grammarGeneratorTtsSpeedButton.setDisable(true);
        }
        if (grammarGeneratorTtsUnavailableLabel != null) {
            grammarGeneratorTtsUnavailableLabel.setText("");
            grammarGeneratorTtsUnavailableLabel.setVisible(false);
            grammarGeneratorTtsUnavailableLabel.setManaged(false);
        }

        long probeId = generatorVoiceProbeSequence.incrementAndGet();
        backgroundTaskExecutor.runAsync(
                () -> {
                    List<TtsVoice> voices = ttsManager.listActiveVoices(language);
                    return voices != null && !voices.isEmpty();
                },
                available -> {
                    boolean hasVoice = Boolean.TRUE.equals(available);
                    generatorTtsVoiceAvailability.put(language, hasVoice);
                    if (probeId == generatorVoiceProbeSequence.get()
                            && resolveCurrentGeneratorLanguage() == language) {
                        updateGeneratorTtsUiState(language);
                        if (hasVoice
                                && ttsManager != null
                                && currentGeneratedView != null
                                && currentGeneratedView.result() instanceof GenerationResult.Success success) {
                            ttsManager.prefetchAsync(success.sentence().surfaceText(), language);
                        }
                    }
                },
                error -> {
                    generatorTtsVoiceAvailability.put(language, false);
                    if (probeId == generatorVoiceProbeSequence.get()
                            && resolveCurrentGeneratorLanguage() == language) {
                        updateGeneratorTtsUiState(language);
                    }
                }
        );
    }

    private void updateGeneratorTtsUiState(TargetLanguage language) {
        if (grammarGeneratorSpeakButton == null) {
            return;
        }
        Boolean availability = language == null ? null : generatorTtsVoiceAvailability.get(language);
        boolean available = Boolean.TRUE.equals(availability);
        boolean confirmedUnavailable = Boolean.FALSE.equals(availability);

        grammarGeneratorSpeakButton.setDisable(!available);
        if (grammarGeneratorTtsSpeedButton != null) {
            grammarGeneratorTtsSpeedButton.setDisable(!available);
        }

        if (confirmedUnavailable) {
            String langName = formatLanguage(language);
            if (generatorTtsTooltip != null) {
                generatorTtsTooltip.setText(localizationManager.get(
                        "library.grammar.generator.tts.unavailableTooltip", langName));
            }
            if (grammarGeneratorTtsUnavailableLabel != null) {
                boolean showNote = grammarGeneratorActionsRow != null && grammarGeneratorActionsRow.isVisible();
                grammarGeneratorTtsUnavailableLabel.setText(showNote
                        ? localizationManager.get("library.grammar.generator.tts.unavailableReason", langName)
                        : "");
                grammarGeneratorTtsUnavailableLabel.setVisible(showNote);
                grammarGeneratorTtsUnavailableLabel.setManaged(showNote);
            }
        } else {
            if (generatorTtsTooltip != null) {
                generatorTtsTooltip.setText(localizationManager.get("library.grammar.generator.tts.tooltip"));
            }
            if (grammarGeneratorTtsUnavailableLabel != null) {
                grammarGeneratorTtsUnavailableLabel.setText("");
                grammarGeneratorTtsUnavailableLabel.setVisible(false);
                grammarGeneratorTtsUnavailableLabel.setManaged(false);
            }
        }
    }

    private void cancelGeneratorTtsPlayback() {
        if (generatorTtsActive.getAndSet(false)) {
            ttsPlaybackGeneration.incrementAndGet();
            backgroundTaskExecutor.runAsync(
                    () -> {
                        ttsManager.stop();
                        return null;
                    },
                    ignored -> { },
                    error -> { }
            );
        }
    }

    private void handleGeneratorSegmentSelected(int index, FuriganaSegment segment) {
        if (currentGeneratedView == null
                || !(currentGeneratedView.result() instanceof GenerationResult.Success success)) {
            return;
        }
        List<SentenceToken> tokens = success.sentence().tokens();
        if (index < 0 || index >= tokens.size()) {
            return;
        }
        SentenceToken token = tokens.get(index);
        if (token.literal()) {
            return;
        }

        inspectedGeneratorToken = token;
        inspectedGeneratorEntry = null;
        long inspectId = generatorInspectSequence.incrementAndGet();

        if (token.entryKey() != null && dictionaryLookupService != null) {
            String entryKey = token.entryKey();
            backgroundTaskExecutor.runAsync(
                    () -> dictionaryLookupService.findByEntryKey(entryKey),
                    entryOpt -> {
                        if (inspectId != generatorInspectSequence.get() || inspectedGeneratorToken != token) {
                            return;
                        }
                        inspectedGeneratorEntry = entryOpt.orElse(null);
                        renderGeneratorInspectorCard();
                    },
                    error -> {
                        if (inspectId != generatorInspectSequence.get() || inspectedGeneratorToken != token) {
                            return;
                        }
                        inspectedGeneratorEntry = null;
                        renderGeneratorInspectorCard();
                    }
            );
        } else {
            renderGeneratorInspectorCard();
        }
    }

    private void renderGeneratorInspectorCard() {
        if (grammarGeneratorInspectorBox == null) {
            return;
        }
        SentenceToken token = inspectedGeneratorToken;
        if (token == null) {
            grammarGeneratorInspectorBox.setVisible(false);
            grammarGeneratorInspectorBox.setManaged(false);
            return;
        }

        DictionaryEntry entry = inspectedGeneratorEntry;
        boolean useEnglish = isEnglishUi();
        grammarGeneratorInspectorBadgesPane.getChildren().clear();
        grammarGeneratorInspectorKanjiPane.getChildren().clear();

        String kanjiSource;
        if (entry != null) {
            grammarGeneratorInspectorTermLabel.setText(entry.term());
            String reading = !entry.reading().isBlank() ? entry.reading() : token.baseReading();
            boolean showReading = reading != null && !reading.isBlank() && !reading.equals(entry.term());
            grammarGeneratorInspectorReadingLabel.setText(showReading ? reading : "");
            grammarGeneratorInspectorReadingLabel.setVisible(showReading);
            grammarGeneratorInspectorReadingLabel.setManaged(showReading);

            if (!token.surface().equals(entry.term())) {
                grammarGeneratorInspectorFormNoteLabel.setText(localizationManager.get(
                        "library.grammar.generator.inspector.formNote", token.surface(), entry.term()));
                grammarGeneratorInspectorFormNoteLabel.setVisible(true);
                grammarGeneratorInspectorFormNoteLabel.setManaged(true);
            } else {
                grammarGeneratorInspectorFormNoteLabel.setText("");
                grammarGeneratorInspectorFormNoteLabel.setVisible(false);
                grammarGeneratorInspectorFormNoteLabel.setManaged(false);
            }

            String rawPos = !entry.partOfSpeech().isBlank() ? entry.partOfSpeech() : token.partOfSpeech();
            String localizedPos = localizePartOfSpeech(rawPos, useEnglish);
            if (!localizedPos.isBlank()) {
                addGeneratorInspectorBadge(localizedPos, "dictionary-pos-badge");
            }

            String levelCode = token.level() != null ? token.level().code() : entry.level();
            if (levelCode != null && !levelCode.isBlank()) {
                addGeneratorInspectorBadge(levelCode, "dictionary-level-badge");
            }

            if (!useEnglish && !entry.hanViet().isBlank()) {
                addGeneratorInspectorBadge(
                        localizationManager.get("dictionary.detail.hanVietPrefix", entry.hanViet()),
                        "dictionary-hanviet-badge"
                );
            }

            String meaningText = resolveDictionaryInspectorMeaning(entry, token, useEnglish);
            grammarGeneratorInspectorMeaningLabel.setText(meaningText);
            kanjiSource = token.surface() + entry.term();
        } else {
            grammarGeneratorInspectorTermLabel.setText(token.surface());
            boolean showReading = token.reading() != null
                    && !token.reading().isBlank()
                    && !token.reading().equals(token.surface());
            grammarGeneratorInspectorReadingLabel.setText(showReading ? token.reading() : "");
            grammarGeneratorInspectorReadingLabel.setVisible(showReading);
            grammarGeneratorInspectorReadingLabel.setManaged(showReading);

            if (!token.baseForm().equals(token.surface())) {
                grammarGeneratorInspectorFormNoteLabel.setText(localizationManager.get(
                        "library.grammar.generator.inspector.formNote", token.surface(), token.baseForm()));
                grammarGeneratorInspectorFormNoteLabel.setVisible(true);
                grammarGeneratorInspectorFormNoteLabel.setManaged(true);
            } else {
                grammarGeneratorInspectorFormNoteLabel.setText("");
                grammarGeneratorInspectorFormNoteLabel.setVisible(false);
                grammarGeneratorInspectorFormNoteLabel.setManaged(false);
            }

            String localizedPos = localizePartOfSpeech(token.partOfSpeech(), useEnglish);
            if (!localizedPos.isBlank()) {
                addGeneratorInspectorBadge(localizedPos, "dictionary-pos-badge");
            }
            if (token.level() != null) {
                addGeneratorInspectorBadge(token.level().code(), "dictionary-level-badge");
            }
            addGeneratorInspectorBadge(
                    localizationManager.get("library.grammar.generator.inspector.inlineBadge"),
                    "badge",
                    "library-generator-inline-badge"
            );

            String gloss = useEnglish
                    ? firstNonBlank(token.glossEn(), token.glossVi())
                    : firstNonBlank(token.glossVi(), token.glossEn());
            grammarGeneratorInspectorMeaningLabel.setText(gloss != null
                    ? gloss
                    : localizationManager.get("library.grammar.generator.inspector.noGloss"));
            kanjiSource = token.surface() + token.baseForm();
        }

        List<String> kanjiChars = KanjiLookupService.extractUniqueKanji(kanjiSource);
        if (kanjiLookupService != null && !kanjiChars.isEmpty()) {
            for (String kanji : kanjiChars) {
                Button chip = new Button(kanji);
                chip.getStyleClass().add("kanji-chip");
                chip.setMinWidth(Region.USE_PREF_SIZE);
                chip.setOnAction(event -> openKanjiInspector(kanji));
                MotionHelper.installTactileFeedback(chip);
                SakuraHoverEffectHelper.installCursorGlow(chip);
                grammarGeneratorInspectorKanjiPane.getChildren().add(chip);
            }
            grammarGeneratorInspectorKanjiBox.setVisible(true);
            grammarGeneratorInspectorKanjiBox.setManaged(true);
        } else {
            grammarGeneratorInspectorKanjiBox.setVisible(false);
            grammarGeneratorInspectorKanjiBox.setManaged(false);
        }

        grammarGeneratorInspectorBox.setVisible(true);
        grammarGeneratorInspectorBox.setManaged(true);
        SakuraHoverEffectHelper.scheduleScrollPaneMinWidthSync(
                grammarDetailScrollPane, grammarDetailHost, 380.0);
    }

    private void addGeneratorInspectorBadge(String text, String... styleClasses) {
        Label badge = new Label(text);
        badge.getStyleClass().addAll(styleClasses);
        badge.setMinWidth(Region.USE_PREF_SIZE);
        badge.setMinHeight(Region.USE_PREF_SIZE);
        grammarGeneratorInspectorBadgesPane.getChildren().add(badge);
    }

    private String resolveDictionaryInspectorMeaning(
            DictionaryEntry entry,
            SentenceToken token,
            boolean useEnglish
    ) {
        List<String> preferred = useEnglish ? entry.meaningsEn() : entry.meaningsVi();
        List<String> fallback = useEnglish ? entry.meaningsVi() : entry.meaningsEn();
        List<String> chosen = !preferred.isEmpty() ? preferred : fallback;
        if (!chosen.isEmpty()) {
            return chosen.stream()
                    .limit(MAX_INSPECTOR_MEANINGS)
                    .collect(Collectors.joining("; "));
        }
        String tokenGloss = useEnglish
                ? firstNonBlank(token.glossEn(), token.glossVi())
                : firstNonBlank(token.glossVi(), token.glossEn());
        return tokenGloss != null
                ? tokenGloss
                : localizationManager.get("library.grammar.generator.inspector.noGloss");
    }

    private void clearGeneratorInspector() {
        generatorInspectSequence.incrementAndGet();
        inspectedGeneratorToken = null;
        inspectedGeneratorEntry = null;
        if (grammarGeneratorInspectorBox != null) {
            grammarGeneratorInspectorBox.setVisible(false);
            grammarGeneratorInspectorBox.setManaged(false);
        }
        if (grammarGeneratorInspectorTermLabel != null) {
            grammarGeneratorInspectorTermLabel.setText("");
        }
        if (grammarGeneratorInspectorReadingLabel != null) {
            grammarGeneratorInspectorReadingLabel.setText("");
            grammarGeneratorInspectorReadingLabel.setVisible(false);
            grammarGeneratorInspectorReadingLabel.setManaged(false);
        }
        if (grammarGeneratorInspectorBadgesPane != null) {
            grammarGeneratorInspectorBadgesPane.getChildren().clear();
        }
        if (grammarGeneratorInspectorFormNoteLabel != null) {
            grammarGeneratorInspectorFormNoteLabel.setText("");
            grammarGeneratorInspectorFormNoteLabel.setVisible(false);
            grammarGeneratorInspectorFormNoteLabel.setManaged(false);
        }
        if (grammarGeneratorInspectorMeaningLabel != null) {
            grammarGeneratorInspectorMeaningLabel.setText("");
        }
        if (grammarGeneratorInspectorKanjiPane != null) {
            grammarGeneratorInspectorKanjiPane.getChildren().clear();
        }
        if (grammarGeneratorInspectorKanjiBox != null) {
            grammarGeneratorInspectorKanjiBox.setVisible(false);
            grammarGeneratorInspectorKanjiBox.setManaged(false);
        }
    }

    private void openSaveGeneratedSentenceDialog(
            List<Deck> availableDecks,
            CardEditorDialog.CardPrefillData prefill
    ) {
        Optional<CardEditorDialog.CardFormData> formResult;
        if (saveGeneratedSentenceDialogHandler != null) {
            formResult = saveGeneratedSentenceDialogHandler.apply(availableDecks, prefill);
        } else {
            Window owner = rootPane.getScene() == null ? null : rootPane.getScene().getWindow();
            formResult = CardEditorDialog.showForNewCard(
                    owner,
                    availableDecks,
                    prefill,
                    () -> createNewDeckOnTheFly(owner),
                    localizationManager,
                    themeManager
            );
        }
        formResult.ifPresent(this::saveGeneratedSentenceCard);
    }

    private void saveGeneratedSentenceCard(CardEditorDialog.CardFormData form) {
        backgroundTaskExecutor.runAsync(
                () -> {
                    cardService.createCard(
                            form.deckId(),
                            form.cardType(),
                            form.term(),
                            form.reading(),
                            form.meaning(),
                            form.partOfSpeech(),
                            form.level(),
                            form.extraDataJson(),
                            form.notes(),
                            form.meanings(),
                            form.examples()
                    );
                    return deckService.getDeck(form.deckId()).map(Deck::title).orElse("#" + form.deckId());
                },
                deckTitle -> {
                    showGeneratorFeedback("library.grammar.generator.status.sentenceSaved", false, deckTitle);
                    showGrammarActionStatus("library.grammar.generator.status.sentenceSaved", false, deckTitle);
                },
                error -> {
                    showGeneratorFeedback("library.grammar.generator.status.sentenceSaveFailed", true);
                    showGrammarActionStatus("library.grammar.generator.status.sentenceSaveFailed", true);
                }
        );
    }

    private void showGeneratorFeedback(String key, boolean isError, Object... args) {
        generatorFeedbackKey = key;
        generatorFeedbackArgs = args == null ? new Object[0] : args;
        generatorFeedbackError = isError;
        if (grammarGeneratorFeedbackLabel == null) {
            return;
        }
        grammarGeneratorFeedbackLabel.setText(localizationManager.get(key, generatorFeedbackArgs));
        grammarGeneratorFeedbackLabel.setVisible(true);
        grammarGeneratorFeedbackLabel.setManaged(true);
        grammarGeneratorFeedbackLabel.getStyleClass().remove("library-generator-feedback-error");
        if (isError) {
            grammarGeneratorFeedbackLabel.getStyleClass().add("library-generator-feedback-error");
        }
    }

    private void clearGeneratorFeedback(boolean clearActionStatus) {
        boolean hadGeneratorFeedback = generatorFeedbackKey != null;
        generatorFeedbackKey = null;
        generatorFeedbackArgs = new Object[0];
        generatorFeedbackError = false;
        if (grammarGeneratorFeedbackLabel != null) {
            grammarGeneratorFeedbackLabel.setText("");
            grammarGeneratorFeedbackLabel.setVisible(false);
            grammarGeneratorFeedbackLabel.setManaged(false);
            grammarGeneratorFeedbackLabel.getStyleClass().remove("library-generator-feedback-error");
        }
        if (clearActionStatus && hadGeneratorFeedback && grammarActionStatusLabel != null) {
            grammarActionStatusLabel.setText("");
            grammarActionStatusLabel.setVisible(false);
            grammarActionStatusLabel.setManaged(false);
            grammarActionStatusLabel.getStyleClass().remove("dictionary-status-error");
        }
    }

    private String formatUnavailableMessage(GenerationResult.Unavailable unavailable) {
        ProficiencyLevel activeLevel = currentGeneratorVocabLevel != null
                ? currentGeneratorVocabLevel
                : resolveActiveGeneratorVocabLevel(generatorBoundLanguage);
        String activeCode = activeLevel == null ? "" : activeLevel.code();
        return switch (unavailable.reason()) {
            case INSUFFICIENT_VOCABULARY -> {
                if (unavailable.minimumRequiredLevel() != null) {
                    yield localizationManager.get(
                            "library.grammar.generator.status.unavailableLevel",
                            activeCode,
                            unavailable.minimumRequiredLevel().code()
                    );
                }
                yield localizationManager.get("library.grammar.generator.status.unavailableGeneric", activeCode);
            }
            case BLOCKLIST_EXHAUSTED ->
                    localizationManager.get("library.grammar.generator.status.blocklistExhausted");
            case UNSUPPORTED_GRAMMAR_POINT -> "";
        };
    }

    private void hideGeneratorSentenceNodes() {
        clearGeneratorInspector();
        if (grammarGeneratorFuriganaView != null) {
            grammarGeneratorFuriganaView.clear();
        }
        if (grammarGeneratorFuriganaHost != null) {
            grammarGeneratorFuriganaHost.setVisible(false);
            grammarGeneratorFuriganaHost.setManaged(false);
        }
        if (grammarGeneratorPlainSentenceLabel != null) {
            grammarGeneratorPlainSentenceLabel.setText("");
            grammarGeneratorPlainSentenceLabel.setVisible(false);
            grammarGeneratorPlainSentenceLabel.setManaged(false);
        }
        if (grammarGeneratorTranslationLabel != null) {
            grammarGeneratorTranslationLabel.setText("");
            grammarGeneratorTranslationLabel.setVisible(false);
            grammarGeneratorTranslationLabel.setManaged(false);
        }
        if (grammarGeneratorActionsRow != null) {
            grammarGeneratorActionsRow.setVisible(false);
            grammarGeneratorActionsRow.setManaged(false);
        }
        if (grammarGeneratorTtsUnavailableLabel != null) {
            grammarGeneratorTtsUnavailableLabel.setText("");
            grammarGeneratorTtsUnavailableLabel.setVisible(false);
            grammarGeneratorTtsUnavailableLabel.setManaged(false);
        }
    }

    private void clearGeneratorOutputNodes() {
        hideGeneratorSentenceNodes();
        clearGeneratorFeedback(false);
        if (grammarGeneratorUnavailableLabel != null) {
            grammarGeneratorUnavailableLabel.setText("");
            grammarGeneratorUnavailableLabel.setVisible(false);
            grammarGeneratorUnavailableLabel.setManaged(false);
        }
    }

    private void clearGeneratorCachedState() {
        generatorBoundGrammarId = null;
        generatorBoundLanguage = null;
        currentGeneratedView = null;
        currentGeneratorVocabLevel = null;
        currentGeneratorError = false;
        lastGeneratedSurface = null;
        clearGeneratorInspector();
    }

    private void setGrammarGeneratorVisible(boolean visible) {
        if (grammarGeneratorSectionBox != null) {
            grammarGeneratorSectionBox.setVisible(visible);
            grammarGeneratorSectionBox.setManaged(visible);
        }
    }

    private static boolean isUnsupportedGrammarResult(SentenceGeneratorService.GeneratedSentenceView view) {
        return view.result() instanceof GenerationResult.Unavailable unavailable
                && unavailable.reason() == GenerationResult.UnavailableReason.UNSUPPORTED_GRAMMAR_POINT;
    }

    private static String firstNonBlank(String primary, String fallback) {
        if (primary != null && !primary.isBlank()) {
            return primary;
        }
        if (fallback != null && !fallback.isBlank()) {
            return fallback;
        }
        return null;
    }

    private void configurePackControls() {
        packLanguageComboBox.setConverter(new StringConverter<>() {
            @Override
            public String toString(String code) {
                if (code == null || LANG_ALL.equals(code)) {
                    return localizationManager.get("common.all");
                }
                return "JA".equals(code)
                        ? localizationManager.get("targetLang.JA")
                        : localizationManager.get("targetLang.EN");
            }

            @Override
            public String fromString(String value) {
                return LANG_ALL;
            }
        });
        packLanguageComboBox.getItems().setAll(LANG_ALL, "JA", "EN");
        packLanguageComboBox.setValue(LANG_ALL);

        packLevelComboBox.setConverter(createLevelConverter());
        packLevelComboBox.getItems().setAll(ALL_LEVELS);
        packLevelComboBox.setValue(LEVEL_ALL);

        packLanguageComboBox.valueProperty().addListener((obs, oldLang, newLang) -> {
            if (updatingSelectors || newLang == null) {
                return;
            }
            updatingSelectors = true;
            try {
                List<String> levels = switch (newLang) {
                    case "JA" -> JA_LEVELS;
                    case "EN" -> EN_LEVELS;
                    default -> ALL_LEVELS;
                };
                packLevelComboBox.getItems().setAll(levels);
                packLevelComboBox.setValue(LEVEL_ALL);
            } finally {
                updatingSelectors = false;
            }
            loadPacksAsync();
        });

        packLevelComboBox.valueProperty().addListener((obs, oldVal, newVal) -> {
            if (!updatingSelectors) {
                loadPacksAsync();
            }
        });

        if (packSearchField != null) {
            packSearchField.textProperty().addListener((obs, oldText, newText) -> {
                if (!updatingSelectors) {
                    loadPacksAsync();
                }
            });
        }

        if (packsListView != null) {
            packsListView.setCellFactory(listView -> new ListCell<>() {
                @Override
                protected void updateItem(CurriculumPackStatus status, boolean empty) {
                    super.updateItem(status, empty);
                    if (empty || status == null) {
                        setGraphic(null);
                        setText(null);
                        return;
                    }
                    CurriculumPack pack = status.pack();
                    boolean useEnglish = isEnglishUi();

                    VBox cellBox = new VBox(5);
                    cellBox.getStyleClass().add("dictionary-list-card");
                    SakuraHoverEffectHelper.installCursorGlow(cellBox);
                    cellBox.setMinWidth(0.0);
                    cellBox.prefWidthProperty().bind(Bindings.max(0.0, listView.widthProperty().subtract(32)));
                    cellBox.maxWidthProperty().bind(Bindings.max(0.0, listView.widthProperty().subtract(32)));

                    Label title = new Label(useEnglish ? pack.titleEn() : pack.titleVi());
                    title.getStyleClass().add("dictionary-cell-term");
                    title.setWrapText(true);
                    title.setMinHeight(Region.USE_PREF_SIZE);

                    FlowPane badgesRow = new FlowPane(6, 4);
                    badgesRow.setAlignment(Pos.CENTER_LEFT);

                    Label langBadge = new Label(formatLanguage(pack.language()));
                    langBadge.getStyleClass().add("dictionary-pos-badge");
                    langBadge.setMinWidth(Region.USE_PREF_SIZE);
                    langBadge.setMinHeight(Region.USE_PREF_SIZE);

                    Label levelBadge = new Label(pack.level().code());
                    levelBadge.getStyleClass().add("dictionary-level-badge");
                    levelBadge.setMinWidth(Region.USE_PREF_SIZE);
                    levelBadge.setMinHeight(Region.USE_PREF_SIZE);

                    Label countBadge = new Label(localizationManager.get("library.packs.cardCount", pack.cardCount()));
                    countBadge.getStyleClass().add("library-count-badge");
                    countBadge.setMinWidth(Region.USE_PREF_SIZE);
                    countBadge.setMinHeight(Region.USE_PREF_SIZE);

                    badgesRow.getChildren().addAll(langBadge, levelBadge, countBadge);

                    if (status.installed()) {
                        Label installedBadge = new Label(localizationManager.get("library.packs.badge.installed"));
                        installedBadge.getStyleClass().add("library-installed-badge");
                        installedBadge.setMinWidth(Region.USE_PREF_SIZE);
                        installedBadge.setMinHeight(Region.USE_PREF_SIZE);
                        badgesRow.getChildren().add(installedBadge);
                    }

                    cellBox.getChildren().addAll(title, badgesRow);

                    if (status.installed()) {
                        String progressText = formatInstalledProgressText(status);
                        Label progressLbl = new Label(progressText);
                        progressLbl.getStyleClass().add("dictionary-cell-meaning");
                        progressLbl.setWrapText(true);
                        progressLbl.setMinHeight(Region.USE_PREF_SIZE);
                        cellBox.getChildren().add(progressLbl);
                    }

                    setGraphic(cellBox);
                    setText(null);
                }
            });

            packsListView.getSelectionModel().selectedItemProperty().addListener((obs, oldItem, newItem) -> {
                selectedPackStatus = newItem;
                if (newItem == null) {
                    showEmptyPackDetail();
                } else {
                    displayPackDetail(newItem);
                }
            });
        }

        updatePackSearchPrompt();
        updatePacksListPlaceholder();
        showPackStatus("library.packs.status.ready", false);
    }

    private void loadGrammarPointsAsync() {
        TargetLanguage language = grammarLanguageComboBox.getValue();
        String level = grammarLevelComboBox.getValue();
        String levelFilter = (level == null || LEVEL_ALL.equals(level)) ? null : level;
        String query = grammarSearchField.getText();
        long requestId = grammarLoadSequence.incrementAndGet();

        // Nạp tập dữ liệu ngữ pháp, số lượng theo trình độ và tập hỗ trợ sinh câu ngoài luồng JavaFX
        backgroundTaskExecutor.runAsync(
                () -> {
                    List<GrammarPoint> points = curriculumLibraryService.listGrammarPoints(language, levelFilter, query);
                    Map<String, Integer> levelCounts = curriculumLibraryService.countGrammarPointsByLevel(language);
                    Set<String> supportedIds = sentenceGeneratorService != null
                            ? sentenceGeneratorService.supportedGrammarPointIds(language)
                            : Set.of();
                    return new LoadedGrammarPayload(points, levelCounts, supportedIds);
                },
                payload -> {
                    if (requestId != grammarLoadSequence.get()) {
                        return;
                    }
                    grammarLevelCounts = payload.levelCounts();
                    generatorSupportedGrammarIds = payload.generatorSupportedIds();
                    refreshGrammarLevelComboBoxRendering();

                    List<GrammarPoint> points = payload.points();
                    grammarListView.getItems().setAll(points);
                    grammarListView.refresh();
                    grammarCountLabel.setText(localizationManager.get("library.grammar.count", points.size()));
                    updateGrammarListPlaceholder();

                    if (points.isEmpty()) {
                        selectedGrammarPoint = null;
                        showEmptyGrammarDetail();
                    } else if (selectedGrammarPoint != null && points.contains(selectedGrammarPoint)) {
                        grammarListView.getSelectionModel().select(selectedGrammarPoint);
                    } else {
                        grammarListView.getSelectionModel().selectFirst();
                    }
                },
                error -> {
                    if (requestId == grammarLoadSequence.get()) {
                        grammarLevelCounts = Map.of();
                        generatorSupportedGrammarIds = Set.of();
                        refreshGrammarLevelComboBoxRendering();
                        grammarListView.getItems().clear();
                        grammarCountLabel.setText(localizationManager.get("library.grammar.count", 0));
                        selectedGrammarPoint = null;
                        showEmptyGrammarDetail();
                        updateGrammarListPlaceholder();
                    }
                }
        );
    }

    private void loadPacksAsync() {
        String langCode = packLanguageComboBox.getValue();
        TargetLanguage language = (langCode == null || LANG_ALL.equals(langCode))
                ? null
                : TargetLanguage.fromCode(langCode);
        String level = packLevelComboBox.getValue();
        String levelFilter = (level == null || LEVEL_ALL.equals(level)) ? null : level;
        String searchQuery = packSearchField == null ? null : packSearchField.getText();
        long requestId = packLoadSequence.incrementAndGet();

        backgroundTaskExecutor.runAsync(
                () -> {
                    List<CurriculumPackStatus> packs = curriculumLibraryService.listCurriculumPacks(
                            language, levelFilter, searchQuery);
                    Map<Long, PackDeckProgress> progressMap = new HashMap<>();
                    for (CurriculumPackStatus status : packs) {
                        if (status.installed() && status.installedDeckId() != null) {
                            long deckId = status.installedDeckId();
                            int totalCards = cardService.listCardsByDeck(deckId).size();
                            if (reviewStateRepository != null) {
                                int newCards = reviewStateRepository.findNewByDeckId(deckId, Integer.MAX_VALUE).size();
                                int studiedCards = Math.max(0, totalCards - newCards);
                                progressMap.put(deckId, new PackDeckProgress(totalCards, studiedCards, true));
                            } else {
                                progressMap.put(deckId, new PackDeckProgress(totalCards, 0, false));
                            }
                        }
                    }
                    return new LoadedPacksPayload(packs, Map.copyOf(progressMap));
                },
                payload -> {
                    if (requestId != packLoadSequence.get()) {
                        return;
                    }
                    lastLoadedPacks = payload.packs();
                    deckProgressById = payload.progressByDeckId();
                    renderPackCards(payload.packs());
                },
                error -> {
                    if (requestId == packLoadSequence.get()) {
                        showPackStatus("library.packs.status.installFailed", true);
                    }
                }
        );
    }

    private void displayGrammarDetail(GrammarPoint point, boolean localeRefresh) {
        grammarDetailEmptyBox.setVisible(false);
        grammarDetailEmptyBox.setManaged(false);
        grammarDetailContentBox.setVisible(true);
        grammarDetailContentBox.setManaged(true);

        boolean useEnglish = isEnglishUi();
        grammarDetailTitleLabel.setText(point.title());
        grammarDetailLangBadge.setText(formatLanguage(point.language()));
        grammarDetailLevelBadge.setText(point.level().code());
        grammarPatternLabel.setText(point.pattern());
        grammarSummaryLabel.setText(useEnglish ? point.summaryEn() : point.summaryVi());
        grammarExplanationLabel.setText(useEnglish ? point.explanationEn() : point.explanationVi());

        String usageNotes = useEnglish ? point.usageNotesEn() : point.usageNotesVi();
        boolean hasUsage = usageNotes != null && !usageNotes.isBlank();
        grammarUsageBox.setVisible(hasUsage);
        grammarUsageBox.setManaged(hasUsage);
        grammarUsageLabel.setText(hasUsage ? usageNotes : "");

        // Hiển thị danh sách ví dụ kèm Furigana và nút phát âm TTS ngoại tuyến
        grammarExamplesContainer.getChildren().clear();
        Set<String> allKanji = new LinkedHashSet<>();
        for (GrammarExample example : point.examples()) {
            VBox exCard = new VBox(4);
            exCard.getStyleClass().add("library-example-card");

            HBox headerRow = new HBox(8);
            headerRow.setAlignment(Pos.CENTER_LEFT);
            Label sentenceLabel = new Label(example.sentence());
            sentenceLabel.getStyleClass().add("dictionary-example-sentence");
            sentenceLabel.setWrapText(true);
            sentenceLabel.setMinHeight(Region.USE_PREF_SIZE);
            HBox.setHgrow(sentenceLabel, Priority.ALWAYS);
            SelectableTextHelper.makeSelectable(sentenceLabel);

            Button listenBtn = new Button(localizationManager.get("library.grammar.action.listenExample"));
            listenBtn.getStyleClass().add("secondary-button");
            listenBtn.setMinWidth(Region.USE_PREF_SIZE);
            listenBtn.setOnAction(event -> speakOffline(example.sentence(), point.language()));

            headerRow.getChildren().addAll(sentenceLabel, listenBtn);
            exCard.getChildren().add(headerRow);

            if (!example.reading().isBlank()) {
                Label readingLabel = new Label(example.reading());
                readingLabel.getStyleClass().add("dictionary-example-reading");
                readingLabel.setWrapText(true);
                readingLabel.setMinHeight(Region.USE_PREF_SIZE);
                SelectableTextHelper.makeSelectable(readingLabel);
                exCard.getChildren().add(readingLabel);
            }

            Label meaningLabel = new Label(useEnglish ? example.meaningEn() : example.meaningVi());
            meaningLabel.getStyleClass().add("dictionary-example-meaning");
            meaningLabel.setWrapText(true);
            meaningLabel.setMinHeight(Region.USE_PREF_SIZE);
            SelectableTextHelper.makeSelectable(meaningLabel);
            exCard.getChildren().add(meaningLabel);

            grammarExamplesContainer.getChildren().add(exCard);

            if (point.language() == TargetLanguage.JA) {
                allKanji.addAll(OfflineDictionaryDatasetLoader.extractUniqueKanji(example.sentence()));
            }
        }

        // Hiển thị thẻ chip Kanji có thể nhấp để mở hộp thoại KanjiDetailDialog
        grammarKanjiChipsPane.getChildren().clear();
        if (point.language() == TargetLanguage.JA && !allKanji.isEmpty() && kanjiLookupService != null) {
            for (String kanji : allKanji) {
                Button chip = new Button(kanji);
                chip.getStyleClass().add("kanji-chip");
                chip.setMinWidth(Region.USE_PREF_SIZE);
                chip.setOnAction(event -> openKanjiInspector(kanji));
                MotionHelper.installTactileFeedback(chip);
                SakuraHoverEffectHelper.installCursorGlow(chip);
                grammarKanjiChipsPane.getChildren().add(chip);
            }
            grammarKanjiSectionBox.setVisible(true);
            grammarKanjiSectionBox.setManaged(true);
        } else {
            grammarKanjiSectionBox.setVisible(false);
            grammarKanjiSectionBox.setManaged(false);
        }

        if (localeRefresh) {
            refreshGrammarGeneratorLocalization();
        } else {
            refreshGrammarGeneratorForSelection(point);
            grammarDetailScrollPane.setVvalue(0.0);
            MotionHelper.animateContentSwap(grammarDetailContentBox);
        }
        SakuraHoverEffectHelper.syncScrollPaneMinWidthToContent(grammarDetailScrollPane, grammarDetailHost, 380.0);
        SakuraHoverEffectHelper.scheduleScrollPaneMinWidthSync(grammarDetailScrollPane, grammarDetailHost, 380.0);
    }

    private void showEmptyGrammarDetail() {
        cancelGeneratorTtsPlayback();
        generatorRequestSequence.incrementAndGet();
        clearGeneratorCachedState();
        clearGeneratorOutputNodes();
        clearGeneratorFeedback(true);
        setGrammarGeneratorVisible(false);
        if (grammarGeneratorButton != null) {
            grammarGeneratorButton.setDisable(false);
        }
        grammarDetailEmptyBox.setVisible(true);
        grammarDetailEmptyBox.setManaged(true);
        grammarDetailContentBox.setVisible(false);
        grammarDetailContentBox.setManaged(false);
    }

    private void renderPackCards(List<CurriculumPackStatus> packs) {
        long installedCount = packs.stream().filter(CurriculumPackStatus::installed).count();
        packsCountLabel.setText(localizationManager.get("library.packs.count", packs.size(), installedCount));

        String previousPackId = selectedPackStatus == null ? null : selectedPackStatus.pack().packId();
        packsListView.getItems().setAll(packs);
        updatePacksListPlaceholder();

        if (packs.isEmpty()) {
            selectedPackStatus = null;
            selectedPackCards = List.of();
            showEmptyPackDetail();
            return;
        }

        CurriculumPackStatus toSelect = packs.getFirst();
        if (previousPackId != null) {
            for (CurriculumPackStatus candidate : packs) {
                if (candidate.pack().packId().equals(previousPackId)) {
                    toSelect = candidate;
                    break;
                }
            }
        }
        boolean alreadySelected = packsListView.getSelectionModel().getSelectedItem() == toSelect;
        packsListView.getSelectionModel().select(toSelect);
        selectedPackStatus = toSelect;
        if (alreadySelected) {
            displayPackDetail(toSelect);
        }
    }

    private void showEmptyPackDetail() {
        packDetailEmptyBox.setVisible(true);
        packDetailEmptyBox.setManaged(true);
        packDetailContentBox.setVisible(false);
        packDetailContentBox.setManaged(false);
    }

    private void displayPackDetail(CurriculumPackStatus status) {
        if (status == null) {
            showEmptyPackDetail();
            return;
        }
        packDetailEmptyBox.setVisible(false);
        packDetailEmptyBox.setManaged(false);
        packDetailContentBox.setVisible(true);
        packDetailContentBox.setManaged(true);

        CurriculumPack pack = status.pack();
        boolean useEnglish = isEnglishUi();

        packDetailTitleLabel.setText(useEnglish ? pack.titleEn() : pack.titleVi());
        packDetailDescLabel.setText(useEnglish ? pack.descriptionEn() : pack.descriptionVi());

        packDetailBadgesPane.getChildren().clear();
        Label langBadge = new Label(formatLanguage(pack.language()));
        langBadge.getStyleClass().add("dictionary-pos-badge");
        langBadge.setMinWidth(Region.USE_PREF_SIZE);

        Label levelBadge = new Label(pack.level().code());
        levelBadge.getStyleClass().add("dictionary-level-badge");
        levelBadge.setMinWidth(Region.USE_PREF_SIZE);

        Label countBadge = new Label(localizationManager.get("library.packs.cardCount", pack.cardCount()));
        countBadge.getStyleClass().add("library-count-badge");
        countBadge.setMinWidth(Region.USE_PREF_SIZE);

        Label categoryBadge = new Label(localizationManager.get("library.packs.category.vocabulary"));
        categoryBadge.getStyleClass().add("badge");
        categoryBadge.setMinWidth(Region.USE_PREF_SIZE);

        packDetailBadgesPane.getChildren().addAll(langBadge, levelBadge, countBadge, categoryBadge);
        if (status.installed()) {
            Label installedBadge = new Label(localizationManager.get("library.packs.badge.installed"));
            installedBadge.getStyleClass().add("library-installed-badge");
            installedBadge.setMinWidth(Region.USE_PREF_SIZE);
            packDetailBadgesPane.getChildren().add(installedBadge);
        }

        if (status.installed()) {
            packDetailProgressLabel.setText(formatInstalledProgressText(status));
            packDetailProgressLabel.setVisible(true);
            packDetailProgressLabel.setManaged(true);
        } else {
            packDetailProgressLabel.setText("");
            packDetailProgressLabel.setVisible(false);
            packDetailProgressLabel.setManaged(false);
        }

        updateSelectedPackHeaderActions(status);

        // Nạp bất đồng bộ danh sách từ vựng xem trước trong gói (có lưu đệm lười ở CurriculumLibraryService)
        long previewRequestId = packPreviewSequence.incrementAndGet();
        packWordsHeadingLabel.setText(localizationManager.get("library.packs.heading.words", pack.cardCount()));
        packBreakdownPane.getChildren().clear();
        packWordsContainer.getChildren().clear();

        Label loadingLabel = new Label(localizationManager.get("library.packs.status.loadingPreview"));
        loadingLabel.getStyleClass().add("muted-label");
        packWordsContainer.getChildren().add(loadingLabel);

        backgroundTaskExecutor.runAsync(
                () -> curriculumLibraryService.loadPackCardsPreview(pack.packId()),
                cards -> {
                    if (previewRequestId != packPreviewSequence.get()) {
                        return;
                    }
                    selectedPackCards = cards;
                    renderPackBreakdown(cards);
                    renderPackWordPreviewCards(pack, cards);
                },
                error -> {
                    if (previewRequestId == packPreviewSequence.get()) {
                        packWordsContainer.getChildren().clear();
                        showPackStatus("library.packs.status.installFailed", true);
                    }
                }
        );

        packDetailScrollPane.setVvalue(0.0);
        MotionHelper.animateContentSwap(packDetailContentBox);
        SakuraHoverEffectHelper.syncScrollPaneMinWidthToContent(packDetailScrollPane, packDetailHost, 380.0);
        SakuraHoverEffectHelper.scheduleScrollPaneMinWidthSync(packDetailScrollPane, packDetailHost, 380.0);
    }

    private void updateSelectedPackHeaderActions(CurriculumPackStatus status) {
        if (status == null) {
            return;
        }
        boolean installed = status.installed();
        boolean isInstalling = installingPackIds.contains(status.pack().packId());

        packInstallButton.setVisible(!installed);
        packInstallButton.setManaged(!installed);
        packInstallButton.setDisable(isInstalling);
        packInstallButton.setText(localizationManager.get(
                isInstalling ? "library.packs.action.installing" : "library.packs.action.install"));

        packOpenStudyButton.setVisible(installed);
        packOpenStudyButton.setManaged(installed);
        packOpenStudyButton.setDisable(openStudyHandler == null || status.installedDeckId() == null);

        boolean canBrowse = installed && openBrowserHandler != null && status.installedDeckId() != null;
        packBrowseCardsButton.setVisible(canBrowse);
        packBrowseCardsButton.setManaged(canBrowse);
    }

    private void renderPackBreakdown(List<CurriculumPackCardPreview> cards) {
        packBreakdownPane.getChildren().clear();
        Label totalChip = new Label(localizationManager.get("library.packs.breakdown.total", cards.size()));
        totalChip.getStyleClass().addAll("badge", "badge-accent");
        totalChip.setMinWidth(Region.USE_PREF_SIZE);
        packBreakdownPane.getChildren().add(totalChip);

        boolean useEnglish = isEnglishUi();
        Map<String, Integer> posCounts = new LinkedHashMap<>();
        for (CurriculumPackCardPreview card : cards) {
            String pos = localizePartOfSpeech(card.partOfSpeech(), useEnglish);
            if (pos.isBlank()) {
                pos = "-";
            }
            posCounts.merge(pos, 1, Integer::sum);
        }
        for (Map.Entry<String, Integer> entry : posCounts.entrySet()) {
            Label chip = new Label(localizationManager.get(
                    "library.packs.breakdown.pos", entry.getKey(), entry.getValue()));
            chip.getStyleClass().add("badge");
            chip.setMinWidth(Region.USE_PREF_SIZE);
            packBreakdownPane.getChildren().add(chip);
        }
    }

    private void renderPackWordPreviewCards(CurriculumPack pack, List<CurriculumPackCardPreview> cards) {
        packWordsHeadingLabel.setText(localizationManager.get("library.packs.heading.words", cards.size()));
        packWordsContainer.getChildren().clear();

        boolean useEnglish = isEnglishUi();
        boolean isJapanese = pack.language() == TargetLanguage.JA;

        for (CurriculumPackCardPreview card : cards) {
            VBox wordCard = new VBox(6);
            wordCard.getStyleClass().add("library-example-card");

            HBox topRow = new HBox(8);
            topRow.setAlignment(Pos.CENTER_LEFT);

            VBox termColumn = new VBox(2);
            HBox.setHgrow(termColumn, Priority.ALWAYS);

            HBox termLine = new HBox(8);
            termLine.setAlignment(Pos.CENTER_LEFT);

            Label termLabel = new Label(card.term());
            termLabel.getStyleClass().add("dictionary-cell-term");
            if (isJapanese) {
                termLabel.getStyleClass().add("japanese-text");
            }
            termLabel.setWrapText(true);
            termLabel.setMinHeight(Region.USE_PREF_SIZE);
            SelectableTextHelper.makeSelectable(termLabel);
            termLine.getChildren().add(termLabel);

            if (!card.reading().isBlank() && !card.reading().equals(card.term())) {
                Label readingLabel = new Label(card.reading());
                readingLabel.getStyleClass().add("dictionary-cell-reading");
                if (isJapanese) {
                    readingLabel.getStyleClass().add("japanese-text");
                }
                readingLabel.setWrapText(true);
                readingLabel.setMinHeight(Region.USE_PREF_SIZE);
                SelectableTextHelper.makeSelectable(readingLabel);
                termLine.getChildren().add(readingLabel);
            }

            String localizedPos = localizePartOfSpeech(card.partOfSpeech(), useEnglish);
            if (!localizedPos.isBlank()) {
                Label posBadge = new Label(localizedPos);
                posBadge.getStyleClass().add("dictionary-pos-badge");
                posBadge.setMinWidth(Region.USE_PREF_SIZE);
                posBadge.setMinHeight(Region.USE_PREF_SIZE);
                termLine.getChildren().add(posBadge);
            }

            String primaryMeaning = useEnglish && !card.meaningEn().isBlank()
                    ? card.meaningEn()
                    : card.meaningVi();
            Label meaningLabel = new Label(primaryMeaning);
            meaningLabel.getStyleClass().add("dictionary-primary-meaning");
            meaningLabel.setWrapText(true);
            meaningLabel.setMinHeight(Region.USE_PREF_SIZE);
            SelectableTextHelper.makeSelectable(meaningLabel);

            termColumn.getChildren().addAll(termLine, meaningLabel);

            Button listenBtn = new Button(localizationManager.get("library.packs.action.listenWord"));
            listenBtn.getStyleClass().addAll("secondary-button", "compact-action-button");
            listenBtn.setGraphic(VectorIconHelper.createIcon(Icon.SPEAKER, 13.0));
            listenBtn.setMinWidth(Region.USE_PREF_SIZE);
            listenBtn.setOnAction(event -> speakOffline(card.term(), pack.language()));
            SakuraHoverEffectHelper.installCursorGlow(listenBtn);

            Button addWordBtn = new Button(localizationManager.get("library.packs.action.addWord"));
            addWordBtn.getStyleClass().addAll("secondary-button", "compact-action-button");
            addWordBtn.setMinWidth(Region.USE_PREF_SIZE);
            addWordBtn.setOnAction(event -> handleAddSinglePackWord(pack, card));
            SakuraHoverEffectHelper.installCursorGlow(addWordBtn);

            HBox actionsBox = new HBox(6, listenBtn, addWordBtn);
            actionsBox.setAlignment(Pos.CENTER_RIGHT);

            topRow.getChildren().addAll(termColumn, actionsBox);
            wordCard.getChildren().add(topRow);

            if (!card.exampleSentence().isBlank()) {
                Label exSentence = new Label(card.exampleSentence());
                exSentence.getStyleClass().add("dictionary-example-sentence");
                if (isJapanese) {
                    exSentence.getStyleClass().add("japanese-text");
                }
                exSentence.setWrapText(true);
                exSentence.setMinHeight(Region.USE_PREF_SIZE);
                SelectableTextHelper.makeSelectable(exSentence);
                wordCard.getChildren().add(exSentence);

                String displayExampleTrans;
                if (useEnglish) {
                    // Ở giao diện tiếng Anh: gói tiếng Nhật hiển thị bản dịch tiếng Anh; gói tiếng Anh không lộ bản dịch tiếng Việt
                    displayExampleTrans = isJapanese
                            ? (!card.exampleTranslationEn().isBlank()
                                    ? card.exampleTranslationEn()
                                    : card.exampleTranslationVi())
                            : "";
                } else {
                    displayExampleTrans = !card.exampleTranslationVi().isBlank()
                            ? card.exampleTranslationVi()
                            : card.exampleTranslationEn();
                }

                if (!displayExampleTrans.isBlank()) {
                    Label exTrans = new Label(displayExampleTrans);
                    exTrans.getStyleClass().add("dictionary-example-meaning");
                    exTrans.setWrapText(true);
                    exTrans.setMinHeight(Region.USE_PREF_SIZE);
                    SelectableTextHelper.makeSelectable(exTrans);
                    wordCard.getChildren().add(exTrans);
                }
            }

            if (isJapanese && kanjiLookupService != null) {
                List<String> kanjiChars = OfflineDictionaryDatasetLoader.extractUniqueKanji(card.term());
                if (!kanjiChars.isEmpty()) {
                    FlowPane kanjiPane = new FlowPane(6, 6);
                    kanjiPane.setAlignment(Pos.CENTER_LEFT);
                    for (String kanji : kanjiChars) {
                        Button chip = new Button(kanji);
                        chip.getStyleClass().add("kanji-chip");
                        chip.setMinWidth(Region.USE_PREF_SIZE);
                        chip.setOnAction(event -> openKanjiInspector(kanji));
                        MotionHelper.installTactileFeedback(chip);
                        SakuraHoverEffectHelper.installCursorGlow(chip);
                        kanjiPane.getChildren().add(chip);
                    }
                    wordCard.getChildren().add(kanjiPane);
                }
            }

            packWordsContainer.getChildren().add(wordCard);
        }
    }

    private void handleAddSinglePackWord(CurriculumPack pack, CurriculumPackCardPreview card) {
        boolean useEnglish = isEnglishUi();
        String meaning = useEnglish && !card.meaningEn().isBlank() ? card.meaningEn() : card.meaningVi();
        String localizedPos = localizePartOfSpeech(card.partOfSpeech(), useEnglish);
        DefinitionLanguage preferredLang = useEnglish ? DefinitionLanguage.EN : DefinitionLanguage.VI;
        List<CardExample> filteredExamples = new ArrayList<>();
        Map<String, CardExample> uniqueBySentence = new LinkedHashMap<>();
        for (CardExample ex : card.examples()) {
            String key = ex.sentence() == null ? "" : ex.sentence().trim();
            CardExample existing = uniqueBySentence.get(key);
            if (existing == null || (ex.translationLanguage() == preferredLang
                    && existing.translationLanguage() != preferredLang)) {
                uniqueBySentence.put(key, ex);
            }
        }
        int order = 1;
        for (CardExample ex : uniqueBySentence.values()) {
            filteredExamples.add(new CardExample(
                    null, null, ex.sentence(), ex.translation(), ex.translationLanguage(), order++));
        }

        CardEditorDialog.CardPrefillData prefill = new CardEditorDialog.CardPrefillData(
                pack.language(),
                CardType.VOCABULARY,
                card.term(),
                card.reading(),
                meaning,
                localizedPos,
                card.notes(),
                card.levelCode(),
                filteredExamples
        );
        backgroundTaskExecutor.runAsync(
                deckService::listAllDecks,
                decks -> openAddPackWordDialog(decks, prefill),
                error -> showPackStatus("library.packs.status.wordSaveFailed", true)
        );
    }

    private void openAddPackWordDialog(List<Deck> availableDecks, CardEditorDialog.CardPrefillData prefill) {
        Window owner = rootPane.getScene() == null ? null : rootPane.getScene().getWindow();
        Optional<CardEditorDialog.CardFormData> formResult = CardEditorDialog.showForNewCard(
                owner,
                availableDecks,
                prefill,
                () -> createNewDeckOnTheFly(owner),
                localizationManager,
                themeManager
        );
        formResult.ifPresent(this::savePackWordCard);
    }

    private void savePackWordCard(CardEditorDialog.CardFormData form) {
        backgroundTaskExecutor.runAsync(
                () -> {
                    cardService.createCard(
                            form.deckId(),
                            form.cardType(),
                            form.term(),
                            form.reading(),
                            form.meaning(),
                            form.partOfSpeech(),
                            form.level(),
                            form.extraDataJson(),
                            form.notes(),
                            form.meanings(),
                            form.examples()
                    );
                    return deckService.getDeck(form.deckId()).map(Deck::title).orElse("#" + form.deckId());
                },
                deckTitle -> showPackStatus("library.packs.status.wordSaved", false, form.term(), deckTitle),
                error -> showPackStatus("library.packs.status.wordSaveFailed", true)
        );
    }

    private String formatInstalledProgressText(CurriculumPackStatus status) {
        Long deckId = status.installedDeckId();
        PackDeckProgress progress = deckId == null ? null : deckProgressById.get(deckId);
        if (progress != null && progress.hasStudyTracking()) {
            return localizationManager.get(
                    "library.packs.progress.studied", progress.studiedCards(), progress.totalCards());
        }
        int total = progress != null ? progress.totalCards() : status.installedCardCount();
        return localizationManager.get("library.packs.progress.total", total);
    }

    private void updatePackSearchPrompt() {
        if (packSearchField != null) {
            packSearchField.setPromptText(localizationManager.get("library.packs.searchPrompt"));
        }
    }

    private void updatePacksListPlaceholder() {
        if (packsListView == null) {
            return;
        }
        VBox placeholder = new VBox(6);
        placeholder.setAlignment(Pos.CENTER);
        placeholder.getStyleClass().add("dictionary-list-placeholder");

        Label title = new Label(localizationManager.get("library.packs.emptyTitle"));
        title.getStyleClass().add("empty-state-title");
        title.setWrapText(true);
        title.setMinHeight(Region.USE_PREF_SIZE);

        Label desc = new Label(localizationManager.get("library.packs.emptyDescription"));
        desc.getStyleClass().add("empty-state-description");
        desc.setWrapText(true);
        desc.setMinHeight(Region.USE_PREF_SIZE);

        placeholder.getChildren().addAll(title, desc);
        packsListView.setPlaceholder(placeholder);
    }

    private void handlePackInstallSuccess(PackInstallResult result) {
        String packTitle = lastLoadedPacks.stream()
                .map(CurriculumPackStatus::pack)
                .filter(p -> p.packId().equals(result.packId()))
                .findFirst()
                .map(p -> isEnglishUi() ? p.titleEn() : p.titleVi())
                .orElse(result.packId());

        if (result.alreadyInstalled()) {
            showPackStatus("library.packs.status.alreadyInstalled", false, packTitle);
        } else {
            showPackStatus("library.packs.status.installed", false, packTitle, result.importedCards());
        }
        loadPacksAsync();
    }

    private void openAddGrammarCardDialog(List<Deck> availableDecks, CardEditorDialog.CardPrefillData prefill) {
        Window owner = rootPane.getScene() == null ? null : rootPane.getScene().getWindow();
        Optional<CardEditorDialog.CardFormData> formResult = CardEditorDialog.showForNewCard(
                owner,
                availableDecks,
                prefill,
                () -> createNewDeckOnTheFly(owner),
                localizationManager,
                themeManager
        );
        formResult.ifPresent(this::saveGrammarCard);
    }

    private Optional<Deck> createNewDeckOnTheFly(Window owner) {
        Optional<DeckEditorDialog.DeckFormData> deckForm = DeckEditorDialog.showAndWait(
                owner, null, localizationManager, themeManager);
        if (deckForm.isEmpty()) {
            return Optional.empty();
        }
        DeckEditorDialog.DeckFormData form = deckForm.get();
        try {
            return Optional.of(deckService.createDeck(
                    form.title(),
                    form.targetLanguage(),
                    form.definitionLanguage(),
                    form.level(),
                    form.description()
            ));
        } catch (RuntimeException exception) {
            DialogHelper.showError(owner, exception.getMessage(), localizationManager, themeManager);
            return Optional.empty();
        }
    }

    private void saveGrammarCard(CardEditorDialog.CardFormData form) {
        backgroundTaskExecutor.runAsync(
                () -> {
                    cardService.createCard(
                            form.deckId(),
                            form.cardType(),
                            form.term(),
                            form.reading(),
                            form.meaning(),
                            form.partOfSpeech(),
                            form.level(),
                            form.extraDataJson(),
                            form.notes(),
                            form.meanings(),
                            form.examples()
                    );
                    return deckService.getDeck(form.deckId()).map(Deck::title).orElse("#" + form.deckId());
                },
                deckTitle -> showGrammarActionStatus("library.grammar.status.cardSaved", false, form.term(), deckTitle),
                error -> showGrammarActionStatus("library.grammar.status.saveFailed", true)
        );
    }

    /**
     * Gắn dịch vụ tra cứu từ điển tùy chọn để hiển thị từ vựng ví dụ trong hộp thoại chi tiết Kanji.
     *
     * @param dictionaryLookupService dịch vụ tra cứu từ điển (có thể null)
     */
    public void setDictionaryLookupService(DictionaryLookupService dictionaryLookupService) {
        this.dictionaryLookupService = dictionaryLookupService;
    }

    /**
     * Gắn tùy chọn dịch vụ 214 Bộ thủ Khang Hi để hộp thoại KanjiDetailDialog mở từ Thư viện có liên kết bộ thủ.
     */
    public void setRadicalService(RadicalService radicalService) {
        this.radicalService = radicalService;
    }

    private void openKanjiInspector(String kanjiChar) {
        if (kanjiLookupService == null || kanjiChar == null || kanjiChar.isBlank()) {
            return;
        }
        Window owner = rootPane.getScene() == null ? null : rootPane.getScene().getWindow();
        KanjiDetailDialog.show(
                owner,
                kanjiChar,
                kanjiLookupService,
                localizationManager,
                themeManager,
                backgroundTaskExecutor,
                dictionaryLookupService,
                radicalService,
                ttsManager,
                deckService,
                cardService
        );
    }

    private void speakOffline(String text, TargetLanguage language) {
        if (text == null || text.isBlank()) {
            return;
        }
        long generation = ttsPlaybackGeneration.incrementAndGet();
        backgroundTaskExecutor.runAsync(
                () -> ttsManager.speak(text, language),
                result -> {
                    if (generation == ttsPlaybackGeneration.get() && result != null && !result.succeeded()) {
                        showGrammarActionStatus("tts.status.failed", true);
                    }
                },
                error -> {
                    if (generation == ttsPlaybackGeneration.get()) {
                        showGrammarActionStatus("tts.status.failed", true);
                    }
                }
        );
    }

    private void refreshLocalizedState() {
        SakuraHoverEffectHelper.syncScrollPaneMinWidthToContent(grammarDetailScrollPane, grammarDetailHost, 380.0);
        SakuraHoverEffectHelper.scheduleScrollPaneMinWidthSync(grammarDetailScrollPane, grammarDetailHost, 380.0);
        SakuraHoverEffectHelper.syncScrollPaneMinWidthToContent(packDetailScrollPane, packDetailHost, 380.0);
        SakuraHoverEffectHelper.scheduleScrollPaneMinWidthSync(packDetailScrollPane, packDetailHost, 380.0);
        updatingSelectors = true;
        try {
            if (appSettingsService != null) {
                TargetLanguage activeLang = appSettingsService.getLearningLanguage();
                List<String> scopedLevels = activeLang == TargetLanguage.EN ? EN_LEVELS : JA_LEVELS;
                String grammarLevel = grammarLevelComboBox.getValue();
                grammarLanguageComboBox.getItems().setAll(activeLang);
                grammarLanguageComboBox.setValue(activeLang);
                grammarLevelComboBox.getItems().setAll(scopedLevels);
                grammarLevelComboBox.setValue(scopedLevels.contains(grammarLevel) ? grammarLevel : LEVEL_ALL);

                String packLevel = packLevelComboBox.getValue();
                packLanguageComboBox.getItems().setAll(activeLang.name());
                packLanguageComboBox.setValue(activeLang.name());
                packLevelComboBox.getItems().setAll(scopedLevels);
                packLevelComboBox.setValue(scopedLevels.contains(packLevel) ? packLevel : LEVEL_ALL);
            } else {
                TargetLanguage grammarLang = grammarLanguageComboBox.getValue();
                String grammarLevel = grammarLevelComboBox.getValue();
                grammarLanguageComboBox.getItems().setAll(TargetLanguage.JA, TargetLanguage.EN);
                grammarLanguageComboBox.setValue(grammarLang != null ? grammarLang : TargetLanguage.JA);

                List<String> gLevels = grammarLanguageComboBox.getValue() == TargetLanguage.JA ? JA_LEVELS : EN_LEVELS;
                grammarLevelComboBox.getItems().setAll(gLevels);
                grammarLevelComboBox.setValue(gLevels.contains(grammarLevel) ? grammarLevel : LEVEL_ALL);

                String packLang = packLanguageComboBox.getValue();
                String packLevel = packLevelComboBox.getValue();
                packLanguageComboBox.getItems().setAll(LANG_ALL, "JA", "EN");
                packLanguageComboBox.setValue(packLang != null ? packLang : LANG_ALL);

                List<String> pLevels = switch (packLanguageComboBox.getValue()) {
                    case "JA" -> JA_LEVELS;
                    case "EN" -> EN_LEVELS;
                    default -> ALL_LEVELS;
                };
                packLevelComboBox.getItems().setAll(pLevels);
                packLevelComboBox.setValue(pLevels.contains(packLevel) ? packLevel : LEVEL_ALL);
            }
        } finally {
            updatingSelectors = false;
        }

        updateGrammarSearchPrompt();
        updateGrammarListPlaceholder();
        refreshGrammarLevelComboBoxRendering();
        grammarCountLabel.setText(localizationManager.get("library.grammar.count", grammarListView.getItems().size()));
        grammarListView.refresh();
        if (selectedGrammarPoint != null) {
            displayGrammarDetail(selectedGrammarPoint, true);
        }

        updatePackSearchPrompt();
        updatePacksListPlaceholder();
        showPackStatus(packStatusKey, packStatusError, packStatusArgs);
        packsListView.refresh();
        renderPackCards(lastLoadedPacks);
    }

    private void updateGrammarSearchPrompt() {
        boolean isJa = grammarLanguageComboBox.getValue() != TargetLanguage.EN;
        grammarSearchField.setPromptText(localizationManager.get(
                isJa ? "library.grammar.searchPromptJa" : "library.grammar.searchPromptEn"));
    }

    private void updateGrammarListPlaceholder() {
        VBox placeholder = new VBox(6);
        placeholder.setAlignment(Pos.CENTER);
        placeholder.getStyleClass().add("dictionary-list-placeholder");

        Label title = new Label(localizationManager.get("library.grammar.emptyTitle"));
        title.getStyleClass().add("empty-state-title");
        title.setWrapText(true);
        title.setMinHeight(Region.USE_PREF_SIZE);

        Label desc = new Label(localizationManager.get("library.grammar.emptyDescription"));
        desc.getStyleClass().add("empty-state-description");
        desc.setWrapText(true);
        desc.setMinHeight(Region.USE_PREF_SIZE);

        placeholder.getChildren().addAll(title, desc);
        grammarListView.setPlaceholder(placeholder);
    }

    private void showGrammarActionStatus(String key, boolean isError, Object... args) {
        grammarActionStatusLabel.setText(localizationManager.get(key, args));
        grammarActionStatusLabel.setVisible(true);
        grammarActionStatusLabel.setManaged(true);
        grammarActionStatusLabel.getStyleClass().remove("dictionary-status-error");
        if (isError) {
            grammarActionStatusLabel.getStyleClass().add("dictionary-status-error");
        }
    }

    private void showPackStatus(String key, boolean isError, Object... args) {
        packStatusKey = key;
        packStatusArgs = args == null ? new Object[0] : args;
        packStatusError = isError;
        packsStatusLabel.setText(localizationManager.get(key, packStatusArgs));
        packsStatusLabel.getStyleClass().remove("dictionary-status-error");
        if (isError) {
            packsStatusLabel.getStyleClass().add("dictionary-status-error");
        }
    }

    private String formatGrammarLevelLabel(String code) {
        if (code == null || LEVEL_ALL.equals(code)) {
            int total = 0;
            for (Integer count : grammarLevelCounts.values()) {
                if (count != null) {
                    total += count;
                }
            }
            String allLabel = localizationManager.get("common.all");
            if (total > 0) {
                return localizationManager.get("library.grammar.levelWithCount", allLabel, total);
            }
            return allLabel;
        }
        Integer count = grammarLevelCounts.get(code);
        if (count != null) {
            return localizationManager.get("library.grammar.levelWithCount", code, count);
        }
        return code;
    }

    private ListCell<String> createGrammarLevelCell() {
        return new ListCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : formatGrammarLevelLabel(item));
            }
        };
    }

    private StringConverter<String> createGrammarLevelConverter() {
        return new StringConverter<>() {
            @Override
            public String toString(String code) {
                return formatGrammarLevelLabel(code);
            }

            @Override
            public String fromString(String value) {
                return LEVEL_ALL;
            }
        };
    }

    // Làm mới nhãn hiển thị (kèm số lượng từng trình độ) trên hộp chọn trình độ mà không kích hoạt nạp lại bất đồng bộ
    private void refreshGrammarLevelComboBoxRendering() {
        if (grammarLevelComboBox == null) {
            return;
        }
        boolean previousUpdating = updatingSelectors;
        updatingSelectors = true;
        try {
            String selected = grammarLevelComboBox.getValue();
            grammarLevelComboBox.setCellFactory(listView -> createGrammarLevelCell());
            ListCell<String> buttonCell = createGrammarLevelCell();
            grammarLevelComboBox.setButtonCell(buttonCell);
            grammarLevelComboBox.setValue(null);
            grammarLevelComboBox.setValue(selected);
            if (selected != null) {
                buttonCell.setText(formatGrammarLevelLabel(selected));
            }
        } finally {
            updatingSelectors = previousUpdating;
        }
    }

    private StringConverter<String> createLevelConverter() {
        return new StringConverter<>() {
            @Override
            public String toString(String code) {
                if (code == null || LEVEL_ALL.equals(code)) {
                    return localizationManager.get("common.all");
                }
                return code;
            }

            @Override
            public String fromString(String value) {
                return LEVEL_ALL;
            }
        };
    }

    private String formatLanguage(TargetLanguage language) {
        return language == TargetLanguage.JA
                ? localizationManager.get("targetLang.JA")
                : localizationManager.get("targetLang.EN");
    }

    /**
     * Bản địa hóa nhãn từ loại (Danh từ <-> Noun, Động từ <-> Verb, ...) theo ngôn ngữ giao diện hiện tại.
     *
     * @param rawPos chuỗi từ loại gốc từ dữ liệu gói học liệu
     * @param englishUi true nếu đang hiển thị giao diện tiếng Anh, false nếu tiếng Việt
     * @return nhãn từ loại đã bản địa hóa sạch sẽ
     */
    public static String localizePartOfSpeech(String rawPos, boolean englishUi) {
        if (rawPos == null || rawPos.isBlank()) {
            return "";
        }
        String normalized = rawPos.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "danh từ", "noun" -> englishUi ? "Noun" : "Danh từ";
            case "động từ", "verb" -> englishUi ? "Verb" : "Động từ";
            case "tính từ -i", "tính từ đuôi i", "i-adjective", "i_adjective" ->
                    englishUi ? "i-Adjective" : "Tính từ đuôi i";
            case "tính từ -na", "tính từ đuôi na", "na-adjective", "na_adjective" ->
                    englishUi ? "na-Adjective" : "Tính từ đuôi na";
            case "tính từ", "adjective" -> englishUi ? "Adjective" : "Tính từ";
            case "phó từ", "trạng từ", "adverb" -> englishUi ? "Adverb" : "Phó từ";
            case "liên từ", "conjunction" -> englishUi ? "Conjunction" : "Liên từ";
            case "trợ từ", "particle" -> englishUi ? "Particle" : "Trợ từ";
            case "cụm từ", "phrase", "expression" -> englishUi ? "Phrase" : "Cụm từ";
            case "giới từ", "preposition" -> englishUi ? "Preposition" : "Giới từ";
            case "đại từ", "pronoun" -> englishUi ? "Pronoun" : "Đại từ";
            case "số từ", "numeral" -> englishUi ? "Numeral" : "Số từ";
            case "thán từ", "interjection" -> englishUi ? "Interjection" : "Thán từ";
            default -> rawPos.trim();
        };
    }

    private boolean isEnglishUi() {
        Locale locale = localizationManager.getLocale();
        return locale != null && "en".equalsIgnoreCase(locale.getLanguage());
    }
}
