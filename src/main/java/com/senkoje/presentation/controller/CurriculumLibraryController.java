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
import com.senkoje.domain.generator.GenerationResult;
import com.senkoje.domain.generator.ProficiencyLevelOrder;
import com.senkoje.domain.model.CardExample;
import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.CurriculumPack;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.DefinitionLanguage;
import com.senkoje.domain.model.GrammarExample;
import com.senkoje.domain.model.GrammarPoint;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.repository.ReviewStateRepository;
import com.senkoje.infrastructure.dictionary.OfflineDictionaryDatasetLoader;
import com.senkoje.infrastructure.tts.TtsManager;
import com.senkoje.infrastructure.tts.TtsPlaybackResult;
import com.senkoje.presentation.component.FuriganaView;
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
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongConsumer;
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

    private static final List<String> JA_LEVELS = List.of(LEVEL_ALL, "N5", "N4", "N3", "N2", "N1");
    private static final List<String> EN_LEVELS = List.of(LEVEL_ALL, "A1", "A2", "B1", "B2", "C1", "C2");
    private static final List<String> ALL_LEVELS = List.of(
            LEVEL_ALL, "N5", "N4", "N3", "N2", "N1", "A1", "A2", "B1", "B2", "C1", "C2"
    );
    private static final int MAX_DUPLICATE_AVOIDANCE_RETRIES = 8;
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
    private final AtomicLong packLoadSequence = new AtomicLong(0);
    private final AtomicLong packPreviewSequence = new AtomicLong(0);
    private final Set<String> installingPackIds = new LinkedHashSet<>();

    private boolean updatingSelectors;
    private boolean updatingGeneratorSelectors;
    private GrammarPoint selectedGrammarPoint;
    private FuriganaView grammarGeneratorFuriganaView;
    private ProficiencyLevel selectedJaGeneratorVocabLevel = ProficiencyLevel.JLPT_N5;
    private ProficiencyLevel selectedEnGeneratorVocabLevel = ProficiencyLevel.CEFR_A1;
    private String generatorBoundGrammarId;
    private TargetLanguage generatorBoundLanguage;
    private SentenceGeneratorService.GeneratedSentenceView currentGeneratedView;
    private ProficiencyLevel currentGeneratorVocabLevel;
    private boolean currentGeneratorError;
    private String lastGeneratedSurface;
    private List<CurriculumPackStatus> lastLoadedPacks = List.of();
    private Map<Long, PackDeckProgress> deckProgressById = Map.of();
    private CurriculumPackStatus selectedPackStatus;
    private List<CurriculumPackCardPreview> selectedPackCards = List.of();
    private String packStatusKey = "library.packs.status.ready";
    private Object[] packStatusArgs = new Object[0];
    private boolean packStatusError;

    private record PackDeckProgress(int totalCards, int studiedCards, boolean hasStudyTracking) {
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
    private VBox grammarGeneratorOutputCard;

    @FXML
    private VBox grammarGeneratorFuriganaHost;

    @FXML
    private Label grammarGeneratorPlainSentenceLabel;

    @FXML
    private Label grammarGeneratorTranslationLabel;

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
        if (grammarGeneratorSectionBox != null) {
            if (selectedGrammarPoint != null) {
                refreshGrammarGeneratorForSelection(selectedGrammarPoint);
            } else {
                generatorRequestSequence.incrementAndGet();
                clearGeneratorCachedState();
                clearGeneratorOutputNodes();
                setGrammarGeneratorVisible(false);
            }
        }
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

        grammarLevelComboBox.setConverter(createLevelConverter());
        grammarLevelComboBox.getItems().setAll(JA_LEVELS);
        grammarLevelComboBox.setValue(LEVEL_ALL);

        grammarLanguageComboBox.valueProperty().addListener((obs, oldLang, newLang) -> {
            if (updatingSelectors || newLang == null) {
                return;
            }
            updatingSelectors = true;
            try {
                List<String> levels = newLang == TargetLanguage.JA ? JA_LEVELS : EN_LEVELS;
                grammarLevelComboBox.getItems().setAll(levels);
                grammarLevelComboBox.setValue(LEVEL_ALL);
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
                topRow.getChildren().addAll(title, levelBadge);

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

        grammarGeneratorFuriganaView = new FuriganaView();
        grammarGeneratorFuriganaView.setId("grammarGeneratorFuriganaView");
        grammarGeneratorFuriganaView.setMinWidth(0.0);
        grammarGeneratorFuriganaView.setMaxWidth(Double.MAX_VALUE);
        grammarGeneratorFuriganaView.showFuriganaProperty().bind(grammarGeneratorFuriganaCheckBox.selectedProperty());
        grammarGeneratorFuriganaHost.getChildren().setAll(grammarGeneratorFuriganaView);

        SelectableTextHelper.makeSelectable(grammarGeneratorPlainSentenceLabel, grammarGeneratorTranslationLabel);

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

        updatingGeneratorSelectors = true;
        try {
            grammarGeneratorVocabLevelComboBox.getItems().setAll(GENERATOR_JA_LEVELS);
            grammarGeneratorVocabLevelComboBox.setValue(selectedJaGeneratorVocabLevel);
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

    private ProficiencyLevel syncGeneratorControlsForLanguage(TargetLanguage language) {
        boolean isEnglish = language == TargetLanguage.EN;
        List<ProficiencyLevel> allowedLevels = isEnglish ? GENERATOR_EN_LEVELS : GENERATOR_JA_LEVELS;
        ProficiencyLevel preferred = isEnglish ? selectedEnGeneratorVocabLevel : selectedJaGeneratorVocabLevel;
        ProficiencyLevel resolved = allowedLevels.contains(preferred) ? preferred : allowedLevels.getFirst();

        if (grammarGeneratorVocabLevelComboBox != null) {
            updatingGeneratorSelectors = true;
            try {
                grammarGeneratorVocabLevelComboBox.getItems().setAll(allowedLevels);
                grammarGeneratorVocabLevelComboBox.setValue(resolved);
            } finally {
                updatingGeneratorSelectors = false;
            }
        }
        if (grammarGeneratorFuriganaCheckBox != null) {
            boolean isJapanese = language == TargetLanguage.JA;
            grammarGeneratorFuriganaCheckBox.setVisible(isJapanese);
            grammarGeneratorFuriganaCheckBox.setManaged(isJapanese);
        }
        return resolved;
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
                        renderGrammarGeneratorOutput();
                    }
                }
        );
    }

    private void regenerateGrammarSentenceAsync(GrammarPoint point, ProficiencyLevel vocabLevel) {
        if (grammarGeneratorSectionBox == null || point == null
                || sentenceGeneratorService == null || vocabLevel == null) {
            return;
        }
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
                        renderGrammarGeneratorOutput();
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
        }
        renderGrammarGeneratorOutput();
    }

    private void refreshGrammarGeneratorLocalization() {
        if (grammarGeneratorSectionBox == null) {
            return;
        }
        if (grammarGeneratorVocabLevelComboBox != null) {
            updatingGeneratorSelectors = true;
            try {
                ProficiencyLevel current = grammarGeneratorVocabLevelComboBox.getValue();
                grammarGeneratorVocabLevelComboBox.setButtonCell(createGeneratorVocabLevelCell());
                grammarGeneratorVocabLevelComboBox.setCellFactory(lv -> createGeneratorVocabLevelCell());
                grammarGeneratorVocabLevelComboBox.setValue(null);
                grammarGeneratorVocabLevelComboBox.setValue(current);
            } finally {
                updatingGeneratorSelectors = false;
            }
        }
        if (grammarGeneratorSectionBox.isVisible()) {
            renderGrammarGeneratorOutput();
        }
    }

    private void renderGrammarGeneratorOutput() {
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

            TargetLanguage language = generatorBoundLanguage != null
                    ? generatorBoundLanguage
                    : (selectedGrammarPoint != null ? selectedGrammarPoint.language() : TargetLanguage.JA);

            if (language == TargetLanguage.JA) {
                grammarGeneratorFuriganaView.setSegments(currentGeneratedView.furiganaSegments());
                grammarGeneratorFuriganaHost.setVisible(true);
                grammarGeneratorFuriganaHost.setManaged(true);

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
    }

    private void clearGeneratorOutputNodes() {
        hideGeneratorSentenceNodes();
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

        // Nạp và lọc tập dữ liệu ngữ pháp JSON trên luồng nền để không chặn luồng JavaFX
        backgroundTaskExecutor.runAsync(
                () -> curriculumLibraryService.listGrammarPoints(language, levelFilter, query),
                points -> {
                    if (requestId != grammarLoadSequence.get()) {
                        return;
                    }
                    grammarListView.getItems().setAll(points);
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
        generatorRequestSequence.incrementAndGet();
        clearGeneratorCachedState();
        clearGeneratorOutputNodes();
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
                        showGrammarActionStatus("tts.status.playbackFailed", true);
                    }
                },
                error -> {
                    if (generation == ttsPlaybackGeneration.get()) {
                        showGrammarActionStatus("tts.status.playbackFailed", true);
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
            case "tính từ -i", "tính từ đuôi i", "i-adjective" -> englishUi ? "i-Adjective" : "Tính từ đuôi i";
            case "tính từ -na", "tính từ đuôi na", "na-adjective" -> englishUi ? "na-Adjective" : "Tính từ đuôi na";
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
