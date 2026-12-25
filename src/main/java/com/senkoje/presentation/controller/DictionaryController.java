package com.senkoje.presentation.controller;

import com.senkoje.application.service.AppSettingsService;
import com.senkoje.application.service.CardService;
import com.senkoje.application.service.DeckService;
import com.senkoje.application.service.DictionaryLookupService;
import com.senkoje.application.service.DictionaryLookupService.OnlineLookupSource;
import com.senkoje.application.service.DictionaryLookupService.OnlineSearchOutcome;
import com.senkoje.application.service.KanjiLookupService;
import com.senkoje.application.service.RadicalService;
import com.senkoje.domain.model.CardExample;
import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.DefinitionLanguage;
import com.senkoje.domain.model.DictionaryEntry;
import com.senkoje.domain.model.DictionaryLanguage;
import com.senkoje.domain.model.DictionarySearchQuery;
import com.senkoje.domain.model.DictionarySearchResult;
import com.senkoje.domain.model.KanjiDataSource;
import com.senkoje.domain.model.KanjiInfo;
import com.senkoje.domain.model.KanjiLookupComponent;
import com.senkoje.domain.model.KanjiSearchFilter;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.infrastructure.dictionary.OfflineDictionaryDatasetLoader;
import com.senkoje.infrastructure.kanji.OfflineKanjiDatasetService;
import com.senkoje.infrastructure.tts.TtsManager;
import com.senkoje.infrastructure.tts.TtsPlaybackResult;
import com.senkoje.presentation.component.KanjiRadicalLinkChipHelper;
import com.senkoje.presentation.component.KanjiRadicalPickerPane;
import com.senkoje.presentation.component.KanjiStrokeOrderView;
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
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import javafx.beans.binding.Bindings;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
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
import javafx.util.StringConverter;

/**
 * Bộ điều khiển màn hình Từ điển ngoại tuyến (Tiếng Nhật JA và Tiếng Anh EN),
 * hỗ trợ tìm kiếm Romaji không cần dấu trường âm, lọc trình độ JLPT/CEFR,
 * mở hộp thoại Kanji viết tay, phát âm TTS ngoại tuyến và thêm nhanh vào bộ thẻ.
 */
public class DictionaryController implements RefreshableView {

    public static final String LEVEL_ALL = "ALL";
    public static final String GRADE_ALL = "ALL";
    public static final String STROKE_ALL = "ALL";
    public static final String STROKE_20_PLUS = "20+";
    private static final List<String> JA_LEVELS = List.of(LEVEL_ALL, "N5", "N4", "N3", "N2", "N1");
    private static final List<String> EN_LEVELS = List.of(LEVEL_ALL, "A1", "A2", "B1", "B2", "C1", "C2");
    private static final List<String> KANJI_GRADES = List.of(GRADE_ALL, "1", "2", "3", "4", "5", "6", "8");
    private static final List<String> KANJI_STROKES = List.of(
            STROKE_ALL, "1", "2", "3", "4", "5", "6", "7", "8", "9", "10",
            "11", "12", "13", "14", "15", "16", "17", "18", "19", STROKE_20_PLUS
    );
    private static final int KANJI_SEARCH_LIMIT = KanjiSearchFilter.DEFAULT_SEARCH_LIMIT;
    private static final int KANJI_BROWSE_LIMIT = KanjiSearchFilter.DEFAULT_BROWSE_LIMIT;

    /**
     * Chế độ tra cứu trong màn hình Từ điển: tiếng Nhật (JA), chữ Hán (KANJI) hoặc tiếng Anh (EN).
     */
    public enum SearchMode {
        JA,
        KANJI,
        EN
    }

    private final DictionaryLookupService dictionaryLookupService;
    private final KanjiLookupService kanjiLookupService;
    private final DeckService deckService;
    private final CardService cardService;
    private final TtsManager ttsManager;
    private final LocalizationManager localizationManager;
    private final ThemeManager themeManager;
    private final BackgroundTaskExecutor backgroundTaskExecutor;
    private AppSettingsService appSettingsService;
    private RadicalService radicalService;

    private final AtomicLong searchSequence = new AtomicLong(0);
    private final AtomicLong kanjiWordsSequence = new AtomicLong(0);
    private final AtomicLong ttsPlaybackGeneration = new AtomicLong(0);

    private DictionarySearchResult lastSearchResult;
    private DictionaryEntry selectedEntry;
    private OnlineLookupSource lastEntrySource = OnlineLookupSource.OFFLINE;
    private List<KanjiInfo> lastQueryKanjiMatches = List.of();
    private List<KanjiInfo> lastKanjiModeResults = List.of();
    private List<DictionaryEntry> lastKanjiExampleWords = List.of();
    private KanjiInfo selectedKanjiInfo;
    private boolean hasKanjiModeSearched;
    private boolean updatingSelectors;
    private boolean showEnglishMeanings;
    private boolean updatingEnglishToggles;
    private List<String> selectedRadicalComponents = List.of();
    private boolean radicalPickerLoading;
    private String activeStatusKey;
    private Object[] activeStatusArgs = new Object[0];
    private boolean activeStatusError;

    @FXML
    private VBox rootPane;

    @FXML
    private Label titleLabel;

    @FXML
    private Label subtitleLabel;

    @FXML
    private ComboBox<SearchMode> languageComboBox;

    @FXML
    private ComboBox<String> levelFilterComboBox;

    @FXML
    private HBox kanjiFilterBar;

    @FXML
    private Label kanjiFilterHeadingLabel;

    @FXML
    private ComboBox<String> kanjiGradeFilterComboBox;

    @FXML
    private ComboBox<String> kanjiStrokeFilterComboBox;

    @FXML
    private ToggleButton radicalPickerToggleButton;

    @FXML
    private VBox radicalPickerHost;

    private KanjiRadicalPickerPane kanjiRadicalPickerPane;

    @FXML
    private TextField searchField;

    @FXML
    private Button searchButton;

    @FXML
    private Button randomWordButton;

    @FXML
    private Button searchOnlineButton;

    @FXML
    private Button clearButton;

    @FXML
    private ProgressIndicator loadingIndicator;

    @FXML
    private Label resultStatusLabel;

    @FXML
    private Label relaxedMatchHintLabel;

    @FXML
    private VBox queryKanjiStripBox;

    @FXML
    private Label queryKanjiHeadingLabel;

    @FXML
    private Label queryKanjiHintLabel;

    @FXML
    private FlowPane queryKanjiChipsPane;

    @FXML
    private SplitPane mainSplitPane;

    @FXML
    private ListView<DictionaryEntry> resultsListView;

    @FXML
    private ListView<KanjiInfo> kanjiResultsListView;

    @FXML
    private ScrollPane detailScrollPane;

    @FXML
    private StackPane detailHostPane;

    @FXML
    private VBox detailEmptyBox;

    @FXML
    private Label detailEmptyTitleLabel;

    @FXML
    private Label detailEmptyDescriptionLabel;

    @FXML
    private VBox detailContentBox;

    @FXML
    private Label detailTermLabel;

    @FXML
    private Button speakTermButton;

    @FXML
    private HBox ttsSpeedHost;

    @FXML
    private Button addToDeckButton;

    private TtsSpeedSelector ttsSpeedSelector;

    @FXML
    private Label detailReadingLabel;

    @FXML
    private Label detailLevelBadge;

    @FXML
    private Label detailPosBadge;

    @FXML
    private Label detailHanVietBadge;

    @FXML
    private Label detailSourceBadge;

    @FXML
    private Label meaningsHeadingLabel;

    @FXML
    private VBox meaningsSectionCard;

    @FXML
    private FlowPane meaningsFlowPane;

    @FXML
    private ToggleButton toggleEnglishMeaningButton;

    @FXML
    private Label primaryMeaningsLabel;

    @FXML
    private HBox secondaryMeaningsBox;

    @FXML
    private Label secondaryMeaningsHeadingLabel;

    @FXML
    private Label secondaryMeaningsLabel;

    @FXML
    private VBox exampleSectionBox;

    @FXML
    private Label exampleHeadingLabel;

    @FXML
    private Button speakExampleButton;

    @FXML
    private Label exampleSentenceLabel;

    @FXML
    private Label exampleReadingLabel;

    @FXML
    private Label exampleMeaningLabel;

    @FXML
    private VBox kanjiSectionBox;

    @FXML
    private Label kanjiSectionHeadingLabel;

    @FXML
    private Label kanjiSectionHintLabel;

    @FXML
    private FlowPane kanjiChipsPane;

    @FXML
    private VBox kanjiDetailContentBox;

    @FXML
    private Label kanjiDetailCharLabel;

    @FXML
    private Button openKanjiBoardButton;

    @FXML
    private Button addKanjiToDeckButton;

    @FXML
    private Label kanjiDetailHanVietBadge;

    @FXML
    private Label kanjiDetailJlptBadge;

    @FXML
    private Label kanjiDetailStrokesBadge;

    @FXML
    private Label kanjiDetailGradeBadge;

    @FXML
    private VBox kanjiDetailStrokeHost;

    private KanjiStrokeOrderView kanjiDetailStrokeOrderView;

    @FXML
    private Label kanjiDetailOnyomiHeadingLabel;

    @FXML
    private Label kanjiDetailOnyomiLabel;

    @FXML
    private Label kanjiDetailKunyomiHeadingLabel;

    @FXML
    private Label kanjiDetailKunyomiLabel;

    @FXML
    private Label kanjiDetailMeaningsHeadingLabel;

    @FXML
    private VBox kanjiDetailMeaningsCard;

    @FXML
    private FlowPane kanjiDetailMeaningsFlowPane;

    @FXML
    private ToggleButton toggleKanjiEnglishMeaningButton;

    @FXML
    private Label kanjiDetailPrimaryMeaningsLabel;

    @FXML
    private HBox kanjiDetailSecondaryMeaningsBox;

    @FXML
    private Label kanjiDetailSecondaryMeaningsHeadingLabel;

    @FXML
    private Label kanjiDetailSecondaryMeaningsLabel;

    @FXML
    private VBox kanjiDetailRadicalsBox;

    @FXML
    private Label kanjiDetailRadicalsHeadingLabel;

    @FXML
    private FlowPane kanjiDetailRadicalsChipsPane;

    @FXML
    private Label kanjiDetailRadicalsLabel;

    @FXML
    private VBox kanjiExampleWordsBox;

    @FXML
    private Label kanjiExampleWordsHeadingLabel;

    @FXML
    private Label kanjiExampleWordsHintLabel;

    @FXML
    private VBox kanjiExampleWordsListBox;

    /**
     * Khởi tạo bộ điều khiển Từ điển với đầy đủ các dịch vụ tra cứu, Kanji, bộ thẻ, thẻ và TTS.
     */
    public DictionaryController(
            DictionaryLookupService dictionaryLookupService,
            KanjiLookupService kanjiLookupService,
            DeckService deckService,
            CardService cardService,
            TtsManager ttsManager,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor
    ) {
        this.dictionaryLookupService = Objects.requireNonNull(
                dictionaryLookupService, "dictionaryLookupService must not be null");
        this.kanjiLookupService = kanjiLookupService;
        this.deckService = Objects.requireNonNull(deckService, "deckService must not be null");
        this.cardService = Objects.requireNonNull(cardService, "cardService must not be null");
        this.ttsManager = Objects.requireNonNull(ttsManager, "ttsManager must not be null");
        this.localizationManager = Objects.requireNonNull(
                localizationManager, "localizationManager must not be null");
        this.themeManager = Objects.requireNonNull(themeManager, "themeManager must not be null");
        this.backgroundTaskExecutor = Objects.requireNonNull(
                backgroundTaskExecutor, "backgroundTaskExecutor must not be null");
    }

    @FXML
    private void initialize() {
        configureActionIconsAndMotion();
        configureEmbeddedKanjiStrokeView();
        SakuraHoverEffectHelper.installScrollPaneViewportRoundedClip(detailScrollPane, 13.0);
        SakuraHoverEffectHelper.installScrollPaneAutoMinWidth(detailScrollPane, detailHostPane, 380.0);
        bindStaticLocalization();
        configureTtsSpeedSelector();
        configureLanguageSelector();
        configureLevelFilterSelector();
        configureKanjiBrowseFilters();
        configureResultsListView();
        configureKanjiResultsListView();
        configureEnglishMeaningToggles();
        configureKeyboardShortcuts();

        localizationManager.localeProperty().addListener((obs, oldLocale, newLocale) -> refreshLocalizedState());

        updatePromptAndPlaceholder();
        applyActiveLearningLanguage();
        showLocalizedStatus("dictionary.status.ready", false);
        showEmptyDetailState();
    }

    /**
     * Gắn dịch vụ cài đặt để khóa Từ điển theo Ngôn ngữ đang học (JA hoặc EN) không trộn lẫn.
     *
     * @param appSettingsService dịch vụ cài đặt ứng dụng (có thể null)
     */
    public void setAppSettingsService(AppSettingsService appSettingsService) {
        this.appSettingsService = appSettingsService;
        if (languageComboBox != null) {
            applyActiveLearningLanguage();
        }
    }

    /**
     * Gắn tùy chọn dịch vụ 214 Bộ thủ Khang Hi để các chip bộ thủ trong khung chi tiết Kanji
     * có thể nhấp mở trực tiếp cửa sổ {@link com.senkoje.presentation.view.RadicalDetailWindow}.
     *
     * @param radicalService dịch vụ bộ thủ Khang Hi (có thể null)
     */
    public void setRadicalService(RadicalService radicalService) {
        this.radicalService = radicalService;
    }

    @Override
    public void refresh() {
        applyActiveLearningLanguage();
        refreshLocalizedState();
        if (ttsSpeedSelector != null) {
            ttsSpeedSelector.syncFromSettings();
        }
    }

    private void applyActiveLearningLanguage() {
        if (appSettingsService == null || languageComboBox == null) {
            return;
        }
        TargetLanguage activeLang = appSettingsService.getLearningLanguage();
        SearchMode currentMode = getSelectedSearchMode();
        boolean languageChanged = false;
        updatingSelectors = true;
        try {
            if (activeLang == TargetLanguage.EN) {
                languageComboBox.setVisible(false);
                languageComboBox.setManaged(false);
                languageComboBox.getItems().setAll(SearchMode.EN);
                if (currentMode != SearchMode.EN) {
                    languageChanged = true;
                }
                languageComboBox.setValue(SearchMode.EN);
                populateLevelOptionsForMode(SearchMode.EN,
                        EN_LEVELS.contains(getSelectedLevelFilter()) ? getSelectedLevelFilter() : LEVEL_ALL);
            } else {
                languageComboBox.setVisible(true);
                languageComboBox.setManaged(true);
                languageComboBox.getItems().setAll(SearchMode.JA, SearchMode.KANJI);
                SearchMode nextMode = currentMode == SearchMode.KANJI ? SearchMode.KANJI : SearchMode.JA;
                if (currentMode == SearchMode.EN) {
                    languageChanged = true;
                }
                languageComboBox.setValue(nextMode);
                populateLevelOptionsForMode(nextMode,
                        JA_LEVELS.contains(getSelectedLevelFilter()) ? getSelectedLevelFilter() : LEVEL_ALL);
            }
        } finally {
            updatingSelectors = false;
        }

        if (activeLang == TargetLanguage.EN) {
            updateResultsListVisibility(SearchMode.EN);
            renderQueryKanjiStrip(List.of());
            if (kanjiSectionBox != null) {
                kanjiSectionBox.setVisible(false);
                kanjiSectionBox.setManaged(false);
            }
            if (kanjiDetailContentBox != null) {
                kanjiDetailContentBox.setVisible(false);
                kanjiDetailContentBox.setManaged(false);
            }
        } else {
            updateResultsListVisibility(getSelectedSearchMode());
        }

        if (languageChanged) {
            selectedEntry = null;
            selectedKanjiInfo = null;
            hasKanjiModeSearched = false;
            resultsListView.getItems().clear();
            kanjiResultsListView.getItems().clear();
            showEmptyDetailState();
            updateListPlaceholder(false);
            showLocalizedStatus("dictionary.status.ready", false);
        }

        syncEnglishToggleButtons();
        updateRadicalPickerToggleText();
        updatePromptAndPlaceholder();
    }

    private void configureActionIconsAndMotion() {
        searchButton.setGraphic(VectorIconHelper.createIcon(Icon.SEARCH, 15.0, "vector-icon-white"));
        if (randomWordButton != null) {
            randomWordButton.setGraphic(VectorIconHelper.createIcon(Icon.SHUFFLE, 15.0));
            Tooltip randomTip = new Tooltip();
            localizationManager.bindTooltip(randomTip, "dictionary.action.randomWordTooltip");
            randomWordButton.setTooltip(randomTip);
            MotionHelper.installTactileFeedback(randomWordButton);
        }
        if (searchOnlineButton != null) {
            searchOnlineButton.setGraphic(VectorIconHelper.createIcon(Icon.GLOBE, 14.0));
        }
        // Nút xóa tích hợp bên trong ô tìm kiếm, chỉ hiển thị khi ô có văn bản
        clearButton.setText("");
        clearButton.setGraphic(VectorIconHelper.createIcon(Icon.CLEAR, 13.0));
        Tooltip clearTip = new Tooltip();
        localizationManager.bindTooltip(clearTip, "dictionary.action.clear");
        clearButton.setTooltip(clearTip);
        searchField.textProperty().addListener((obs, oldText, newText) -> {
            boolean hasText = newText != null && !newText.isEmpty();
            clearButton.setVisible(hasText);
            clearButton.setManaged(hasText);
        });
        boolean initialHasText = searchField.getText() != null && !searchField.getText().isEmpty();
        clearButton.setVisible(initialHasText);
        clearButton.setManaged(initialHasText);

        speakTermButton.setGraphic(VectorIconHelper.createIcon(Icon.SPEAKER, 15.0));
        openKanjiBoardButton.setGraphic(VectorIconHelper.createIcon(Icon.EXTERNAL_LINK, 14.0));

        // Nút phát âm câu ví dụ dạng tròn nổi bật theo phong cách Hanami Studio
        speakExampleButton.setText("");
        speakExampleButton.setGraphic(VectorIconHelper.createIcon(Icon.PLAY_SOLID, 14.0, "vector-icon-solid-white"));
        Tooltip exampleTip = new Tooltip();
        localizationManager.bindTooltip(exampleTip, "dictionary.action.listenExample");
        speakExampleButton.setTooltip(exampleTip);

        MotionHelper.installTactileFeedback(searchButton);
        MotionHelper.installTactileFeedback(addToDeckButton);
        MotionHelper.installTactileFeedback(addKanjiToDeckButton);
        MotionHelper.installTactileFeedback(speakExampleButton);

        // Đồng bộ độ rộng quấn dòng của FlowPane nghĩa Việt/Anh theo kích thước thẻ chứa
        bindInlineMeaningsWrapLength(meaningsSectionCard, meaningsFlowPane);
        bindInlineMeaningsWrapLength(kanjiDetailMeaningsCard, kanjiDetailMeaningsFlowPane);

        // Cho phép bôi đen và sao chép toàn bộ nội dung từ vựng và chữ Hán trong Từ điển
        SelectableTextHelper.makeSelectable(
                detailTermLabel,
                detailReadingLabel,
                primaryMeaningsLabel,
                secondaryMeaningsLabel,
                exampleSentenceLabel,
                exampleReadingLabel,
                exampleMeaningLabel,
                kanjiDetailCharLabel,
                kanjiDetailOnyomiLabel,
                kanjiDetailKunyomiLabel,
                kanjiDetailPrimaryMeaningsLabel,
                kanjiDetailSecondaryMeaningsLabel,
                kanjiDetailRadicalsLabel
        );
    }

    private void configureTtsSpeedSelector() {
        if (ttsSpeedHost != null) {
            ttsSpeedSelector = new TtsSpeedSelector(ttsManager, localizationManager, backgroundTaskExecutor);
            ttsSpeedSelector.setId("dictionaryTtsSpeedSelector");
            ttsSpeedHost.getChildren().setAll(ttsSpeedSelector);
        }
    }

    private void configureEmbeddedKanjiStrokeView() {
        if (kanjiDetailStrokeHost == null) {
            return;
        }
        kanjiDetailStrokeOrderView = new KanjiStrokeOrderView(localizationManager);
        kanjiDetailStrokeOrderView.setId("dictionaryKanjiStrokeOrderView");
        kanjiDetailStrokeHost.getChildren().setAll(kanjiDetailStrokeOrderView);

        // Dừng hoạt ảnh thứ tự nét gọn gàng khi người dùng rời màn hình Từ điển
        if (rootPane != null) {
            rootPane.sceneProperty().addListener((obs, oldScene, newScene) -> {
                if (newScene == null && kanjiDetailStrokeOrderView != null) {
                    kanjiDetailStrokeOrderView.stopAnimation();
                }
            });
        }
    }

    /**
     * Trả về thành phần KanjiStrokeOrderView được nhúng trực tiếp trong khung chi tiết Kanji (phục vụ kiểm thử UI).
     *
     * @return thành phần hiển thị thứ tự nét và bảng luyện viết
     */
    public KanjiStrokeOrderView getKanjiDetailStrokeOrderView() {
        return kanjiDetailStrokeOrderView;
    }

    /**
     * Đặt chuỗi tìm kiếm vào ô nhập và kích hoạt tra cứu bất đồng bộ (thuận tiện cho kiểm thử và gọi lập trình).
     *
     * @param rawQuery chuỗi truy vấn cần tìm
     */
    public void search(String rawQuery) {
        searchField.setText(rawQuery == null ? "" : rawQuery);
        handleSearch();
    }

    /**
     * Thực thi tra cứu từ điển trên luồng nền với bộ đếm thế hệ để kết quả cũ không ghi đè truy vấn mới.
     */
    @FXML
    public void handleSearch() {
        String rawQuery = searchField.getText();
        SearchMode mode = getSelectedSearchMode();
        if (mode != SearchMode.KANJI && (rawQuery == null || rawQuery.isBlank())) {
            searchSequence.incrementAndGet();
            lastSearchResult = null;
            selectedEntry = null;
            lastQueryKanjiMatches = List.of();
            lastKanjiModeResults = List.of();
            selectedKanjiInfo = null;
            hasKanjiModeSearched = false;
            resultsListView.getItems().clear();
            kanjiResultsListView.getItems().clear();
            renderQueryKanjiStrip(List.of());
            updateRelaxedHintVisibility(false);
            showEmptyDetailState();
            updateListPlaceholder(false);
            showLocalizedStatus("dictionary.status.emptyQuery", false);
            return;
        }

        String selectedLevel = getSelectedLevelFilter();
        String effectiveLevel = LEVEL_ALL.equals(selectedLevel) ? null : selectedLevel;
        long requestId = searchSequence.incrementAndGet();
        setLoading(true);
        showLocalizedStatus("dictionary.status.searching", false);

        if (mode == SearchMode.KANJI) {
            KanjiSearchFilter filter = buildKanjiSearchFilter(rawQuery);
            updateRelaxedHintVisibility(false);
            renderQueryKanjiStrip(List.of());
            backgroundTaskExecutor.runAsync(
                    () -> {
                        if (kanjiLookupService == null) {
                            return new KanjiSearchPayload(List.of(), Set.of());
                        }
                        List<KanjiInfo> results = kanjiLookupService.searchKanji(filter);
                        Set<String> compatible = kanjiLookupService.findCompatibleComponents(
                                filter.requiredComponents(),
                                filter.jlptLevel(),
                                filter.grade(),
                                filter.minStrokes(),
                                filter.maxStrokes()
                        );
                        return new KanjiSearchPayload(results, compatible);
                    },
                    payload -> {
                        if (requestId != searchSequence.get()) {
                            return;
                        }
                        setLoading(false);
                        applyKanjiModeResults(filter, payload.results());
                        if (kanjiRadicalPickerPane != null) {
                            kanjiRadicalPickerPane.applyCompatibleComponents(payload.compatibleComponents());
                        }
                    },
                    error -> {
                        if (requestId != searchSequence.get()) {
                            return;
                        }
                        setLoading(false);
                        showLocalizedStatus("dictionary.status.searchFailed", true);
                    }
            );
            return;
        }

        DictionaryLanguage language = mode == SearchMode.EN ? DictionaryLanguage.EN : DictionaryLanguage.JA;
        DictionarySearchQuery query = new DictionarySearchQuery(
                language,
                rawQuery,
                effectiveLevel,
                DictionarySearchQuery.DEFAULT_LIMIT
        );

        backgroundTaskExecutor.runAsync(
                () -> {
                    DictionarySearchResult vocabResult = dictionaryLookupService.search(query);
                    List<KanjiInfo> queryKanji = List.of();
                    if (language == DictionaryLanguage.JA && kanjiLookupService != null) {
                        List<String> rawKanjiChars = OfflineDictionaryDatasetLoader.extractUniqueKanji(rawQuery);
                        if (!rawKanjiChars.isEmpty()) {
                            List<KanjiInfo> resolved = new ArrayList<>();
                            for (String k : rawKanjiChars) {
                                kanjiLookupService.lookup(k).ifPresent(resolved::add);
                            }
                            queryKanji = List.copyOf(resolved);
                        }
                    }
                    return new VocabAndKanjiSearchPayload(vocabResult, queryKanji);
                },
                payload -> {
                    if (requestId != searchSequence.get()) {
                        return;
                    }
                    setLoading(false);
                    applySearchResult(payload.vocabResult(), payload.queryKanji());
                },
                error -> {
                    if (requestId != searchSequence.get()) {
                        return;
                    }
                    setLoading(false);
                    updateRelaxedHintVisibility(false);
                    renderQueryKanjiStrip(List.of());
                    showLocalizedStatus("dictionary.status.searchFailed", true);
                }
        );
    }

    private record VocabAndKanjiSearchPayload(
            DictionarySearchResult vocabResult,
            List<KanjiInfo> queryKanji
    ) {
    }

    private record KanjiSearchPayload(
            List<KanjiInfo> results,
            Set<String> compatibleComponents
    ) {
    }

    private record RadicalPickerInitPayload(
            Map<Integer, List<KanjiLookupComponent>> groupedComponents,
            Set<String> compatibleComponents
    ) {
    }

    /**
     * Thực thi tra cứu bổ sung trực tuyến (tùy chọn) qua Jisho / Free Dictionary API hoặc KanjiAPI
     * khi người dùng chủ động nhấn nút Tìm trực tuyến.
     * Luôn ưu tiên đọc từ bộ nhớ đệm SQLite trước; không bao giờ gọi mạng khi tùy chọn đang tắt.
     */
    @FXML
    public void handleSearchOnline() {
        if (getSelectedSearchMode() == SearchMode.KANJI) {
            handleSearchKanjiOnline();
            return;
        }
        String rawQuery = searchField.getText();
        if (rawQuery == null || rawQuery.isBlank()) {
            showLocalizedStatus("dictionary.status.emptyQuery", false);
            return;
        }
        DictionaryLanguage language = getSelectedLanguage();
        long requestId = searchSequence.incrementAndGet();
        setLoading(true);
        showLocalizedStatus("dictionary.online.searching", false);

        backgroundTaskExecutor.runAsync(
                () -> dictionaryLookupService.searchOnline(language, rawQuery),
                outcome -> {
                    if (requestId != searchSequence.get()) {
                        return;
                    }
                    setLoading(false);
                    applyOnlineSearchOutcome(outcome);
                },
                error -> {
                    if (requestId != searchSequence.get()) {
                        return;
                    }
                    setLoading(false);
                    showLocalizedStatus("dictionary.online.unavailable", true);
                }
        );
    }

    private void handleSearchKanjiOnline() {
        String rawQuery = searchField.getText();
        if (rawQuery == null || rawQuery.isBlank()) {
            showLocalizedStatus("dictionary.status.emptyQuery", false);
            return;
        }
        if (kanjiLookupService == null) {
            showLocalizedStatus("dictionary.online.unavailable", true);
            return;
        }
        List<String> kanjiChars = KanjiLookupService.extractUniqueKanji(rawQuery);
        if (kanjiChars.isEmpty()) {
            showLocalizedStatus("dictionary.kanji.onlineNeedKanji", false);
            return;
        }
        if (!kanjiLookupService.isOnlineLookupEnabled()) {
            showLocalizedStatus("kanji.dialog.onlineDisabledHint", false);
            return;
        }

        long requestId = searchSequence.incrementAndGet();
        setLoading(true);
        showLocalizedStatus("dictionary.online.searching", false);

        backgroundTaskExecutor.runAsync(
                () -> {
                    List<KanjiInfo> resolved = new ArrayList<>();
                    for (String kanjiChar : kanjiChars) {
                        Optional<KanjiInfo> infoOpt = kanjiLookupService.hasOfflineKanji(kanjiChar)
                                ? kanjiLookupService.refreshOnline(kanjiChar)
                                : kanjiLookupService.lookup(kanjiChar);
                        infoOpt.ifPresent(resolved::add);
                    }
                    return List.copyOf(resolved);
                },
                resolved -> {
                    if (requestId != searchSequence.get()) {
                        return;
                    }
                    setLoading(false);
                    applyOnlineKanjiResults(resolved);
                },
                error -> {
                    if (requestId != searchSequence.get()) {
                        return;
                    }
                    setLoading(false);
                    showLocalizedStatus("dictionary.online.unavailable", true);
                }
        );
    }

    private void applyOnlineKanjiResults(List<KanjiInfo> resolved) {
        hasKanjiModeSearched = true;
        if (resolved == null || resolved.isEmpty()) {
            lastKanjiModeResults = List.of();
            selectedKanjiInfo = null;
            kanjiResultsListView.getItems().clear();
            showEmptyDetailState();
            updateListPlaceholder(true);
            showLocalizedStatus("dictionary.online.unavailable", true);
            return;
        }
        lastKanjiModeResults = List.copyOf(resolved);
        kanjiResultsListView.getItems().setAll(lastKanjiModeResults);
        updateListPlaceholder(true);
        kanjiResultsListView.getSelectionModel().selectFirst();
        displayKanjiDetails(lastKanjiModeResults.getFirst());

        boolean fetchedFreshOnline = lastKanjiModeResults.stream()
                .anyMatch(item -> item.source() == KanjiDataSource.ONLINE_API);
        String statusKey = fetchedFreshOnline
                ? "dictionary.online.loadedOnline"
                : "dictionary.online.loadedCached";
        showLocalizedStatus(statusKey, false, lastKanjiModeResults.size());
    }

    private void applyOnlineSearchOutcome(OnlineSearchOutcome outcome) {
        if (outcome == null) {
            showLocalizedStatus("dictionary.online.unavailable", true);
            return;
        }
        if (outcome.source() == OnlineLookupSource.DISABLED) {
            showLocalizedStatus("dictionary.online.disabledHint", false);
            return;
        }
        if (outcome.source() == OnlineLookupSource.UNAVAILABLE || outcome.result().entries().isEmpty()) {
            showLocalizedStatus("dictionary.online.unavailable", true);
            return;
        }

        lastEntrySource = outcome.source();
        lastSearchResult = outcome.result();
        List<DictionaryEntry> entries = outcome.result().entries();
        resultsListView.getItems().setAll(entries);
        updateRelaxedHintVisibility(false);
        updateListPlaceholder(true);

        String statusKey = outcome.source() == OnlineLookupSource.CACHED
                ? "dictionary.online.loadedCached"
                : "dictionary.online.loadedOnline";
        showLocalizedStatus(statusKey, false, entries.size());
        resultsListView.getSelectionModel().selectFirst();
        displayEntryDetails(entries.getFirst());
    }

    private void configureKeyboardShortcuts() {
        if (rootPane == null) {
            return;
        }
        // Phím tắt Ctrl+Shift+R (hoặc Cmd+Shift+R trên macOS) để chọn nhanh từ ngẫu nhiên không ảnh hưởng nhập liệu
        rootPane.addEventHandler(KeyEvent.KEY_PRESSED, event -> {
            if ((event.isControlDown() || event.isMetaDown())
                    && event.isShiftDown()
                    && event.getCode() == KeyCode.R) {
                handleRandomWord();
                event.consume();
            }
        });
    }

    /**
     * Chọn ngẫu nhiên một mục từ (hoặc một chữ Hán khi đang ở chế độ Kanji) ngoại tuyến
     * theo ngôn ngữ và trình độ đang chọn trong thanh công cụ.
     */
    @FXML
    public void handleRandomWord() {
        SearchMode currentMode = getSelectedSearchMode();
        String selectedLevel = getSelectedLevelFilter();
        String effectiveLevel = LEVEL_ALL.equals(selectedLevel) ? null : selectedLevel;

        if (currentMode == SearchMode.KANJI) {
            String excludeKanji = selectedKanjiInfo != null ? selectedKanjiInfo.kanji() : null;
            KanjiSearchFilter randomFilter = buildKanjiSearchFilter("", KanjiSearchFilter.MAX_LIMIT);
            long requestId = searchSequence.incrementAndGet();
            setLoading(true);
            showLocalizedStatus("dictionary.kanji.pickingRandom", false);

            backgroundTaskExecutor.runAsync(
                    () -> kanjiLookupService == null
                            ? Optional.<KanjiInfo>empty()
                            : kanjiLookupService.pickRandomKanji(randomFilter, excludeKanji),
                    kanjiOpt -> {
                        if (requestId != searchSequence.get()) {
                            return;
                        }
                        setLoading(false);
                        applyRandomKanjiResult(kanjiOpt, effectiveLevel);
                    },
                    error -> {
                        if (requestId != searchSequence.get()) {
                            return;
                        }
                        setLoading(false);
                        showLocalizedStatus("dictionary.status.searchFailed", true);
                    }
            );
            return;
        }

        DictionaryLanguage language = currentMode == SearchMode.EN
                ? DictionaryLanguage.EN
                : DictionaryLanguage.JA;
        String excludeEntryKey = selectedEntry != null ? selectedEntry.entryKey() : null;

        long requestId = searchSequence.incrementAndGet();
        setLoading(true);
        showLocalizedStatus("dictionary.status.pickingRandom", false);

        backgroundTaskExecutor.runAsync(
                () -> dictionaryLookupService.pickRandomEntry(language, effectiveLevel, excludeEntryKey),
                entryOpt -> {
                    if (requestId != searchSequence.get()) {
                        return;
                    }
                    setLoading(false);
                    applyRandomWordResult(entryOpt, effectiveLevel);
                },
                error -> {
                    if (requestId != searchSequence.get()) {
                        return;
                    }
                    setLoading(false);
                    showLocalizedStatus("dictionary.status.searchFailed", true);
                }
        );
    }

    private void applyRandomKanjiResult(Optional<KanjiInfo> kanjiOpt, String effectiveLevel) {
        hasKanjiModeSearched = true;
        updateRelaxedHintVisibility(false);
        renderQueryKanjiStrip(List.of());

        if (kanjiOpt == null || kanjiOpt.isEmpty()) {
            lastKanjiModeResults = List.of();
            selectedKanjiInfo = null;
            kanjiResultsListView.getItems().clear();
            showEmptyDetailState();
            updateListPlaceholder(true);
            showLocalizedStatus("dictionary.kanji.randomNoMatch", false);
            return;
        }

        KanjiInfo picked = kanjiOpt.get();
        lastKanjiModeResults = List.of(picked);
        resultsListView.setVisible(false);
        resultsListView.setManaged(false);
        kanjiResultsListView.setVisible(true);
        kanjiResultsListView.setManaged(true);
        kanjiResultsListView.getItems().setAll(picked);
        updateListPlaceholder(true);
        kanjiResultsListView.getSelectionModel().selectFirst();
        displayKanjiDetails(picked);

        if (effectiveLevel != null && !effectiveLevel.isBlank()) {
            showLocalizedStatus("dictionary.kanji.randomPickedWithLevel", false, picked.kanji(), effectiveLevel);
        } else {
            showLocalizedStatus("dictionary.kanji.randomPicked", false, picked.kanji());
        }
    }

    private void applyRandomWordResult(Optional<DictionaryEntry> entryOpt, String effectiveLevel) {
        lastEntrySource = OnlineLookupSource.OFFLINE;
        lastSearchResult = null;
        lastQueryKanjiMatches = List.of();
        renderQueryKanjiStrip(List.of());
        updateRelaxedHintVisibility(false);

        if (entryOpt == null || entryOpt.isEmpty()) {
            selectedEntry = null;
            resultsListView.getItems().clear();
            showEmptyDetailState();
            updateListPlaceholder(true);
            showLocalizedStatus("dictionary.status.randomNoMatch", false);
            return;
        }

        DictionaryEntry entry = entryOpt.get();
        resultsListView.setVisible(true);
        resultsListView.setManaged(true);
        kanjiResultsListView.setVisible(false);
        kanjiResultsListView.setManaged(false);
        resultsListView.getItems().setAll(entry);
        updateListPlaceholder(true);
        resultsListView.getSelectionModel().selectFirst();
        displayEntryDetails(entry);

        if (effectiveLevel != null && !effectiveLevel.isBlank()) {
            showLocalizedStatus("dictionary.status.randomPickedWithLevel", false, entry.term(), effectiveLevel);
        } else {
            showLocalizedStatus("dictionary.status.randomPicked", false, entry.term());
        }
    }

    /**
     * Xóa từ khóa tìm kiếm, danh sách kết quả và đưa khung chi tiết về trạng thái ban đầu.
     */
    @FXML
    public void handleClear() {
        searchSequence.incrementAndGet();
        ttsPlaybackGeneration.incrementAndGet();
        searchField.clear();
        resetKanjiBrowseFiltersSilently();
        lastSearchResult = null;
        selectedEntry = null;
        lastQueryKanjiMatches = List.of();
        lastKanjiModeResults = List.of();
        selectedKanjiInfo = null;
        hasKanjiModeSearched = false;
        resultsListView.getItems().clear();
        kanjiResultsListView.getItems().clear();
        renderQueryKanjiStrip(List.of());
        setLoading(false);
        updateRelaxedHintVisibility(false);
        showEmptyDetailState();
        updateListPlaceholder(false);
        showLocalizedStatus("dictionary.status.ready", false);
    }

    /**
     * Mở hộp thoại KanjiDetailDialog (thứ tự nét và bảng luyện viết) cho chữ Hán đang chọn ở chế độ Kanji.
     */
    @FXML
    public void handleOpenSelectedKanjiBoard() {
        if (selectedKanjiInfo != null) {
            openKanjiInspector(selectedKanjiInfo.kanji());
        }
    }

    /**
     * Mở hộp thoại Thêm vào bộ thẻ điền sẵn thông tin chữ Hán đang chọn ở chế độ Kanji.
     */
    @FXML
    public void handleAddKanjiToDeck() {
        if (selectedKanjiInfo == null) {
            return;
        }
        CardEditorDialog.CardPrefillData prefill = KanjiDetailDialog.buildKanjiCardPrefill(
                selectedKanjiInfo, localizationManager);
        backgroundTaskExecutor.runAsync(
                deckService::listAllDecks,
                decks -> openAddToDeckDialog(decks, prefill),
                error -> showLocalizedStatus("dictionary.status.saveFailed", true)
        );
    }

    /**
     * Phát âm từ chính của mục từ đang chọn thông qua TtsManager trên luồng nền.
     */
    @FXML
    public void handleSpeakTerm() {
        if (selectedEntry == null) {
            return;
        }
        String textToSpeak = selectedEntry.term();
        speakOffline(textToSpeak, toTargetLanguage(selectedEntry.language()));
    }

    /**
     * Phát âm câu ví dụ của mục từ đang chọn thông qua TtsManager trên luồng nền.
     */
    @FXML
    public void handleSpeakExample() {
        if (selectedEntry == null || selectedEntry.exampleSentence().isBlank()) {
            return;
        }
        speakOffline(selectedEntry.exampleSentence(), toTargetLanguage(selectedEntry.language()));
    }

    /**
     * Mở hộp thoại Thêm vào bộ thẻ (tái sử dụng CardEditorDialog và DeckEditorDialog)
     * với toàn bộ thông tin điền sẵn từ mục từ đang chọn.
     */
    @FXML
    public void handleAddToDeck() {
        CardEditorDialog.CardPrefillData prefill = buildAddToDeckPrefill();
        if (prefill == null) {
            return;
        }

        backgroundTaskExecutor.runAsync(
                deckService::listAllDecks,
                decks -> openAddToDeckDialog(decks, prefill),
                error -> showLocalizedStatus("dictionary.status.saveFailed", true)
        );
    }

    /**
     * Tạo bản ghi dữ liệu điền sẵn cho {@link CardEditorDialog} từ mục từ đang chọn.
     *
     * @return dữ liệu điền sẵn hoặc null nếu chưa chọn mục từ nào
     */
    public CardEditorDialog.CardPrefillData buildAddToDeckPrefill() {
        if (selectedEntry == null) {
            return null;
        }
        TargetLanguage targetLanguage = toTargetLanguage(selectedEntry.language());
        String readingOrIpa = selectedEntry.language() == DictionaryLanguage.JA
                ? selectedEntry.reading()
                : selectedEntry.ipa();
        String furigana = selectedEntry.language() == DictionaryLanguage.JA
                ? selectedEntry.furigana()
                : "";
        String primaryMeaning = isVietnameseLocale()
                ? firstNonBlank(joinMeanings(selectedEntry.meaningsVi()), joinMeanings(selectedEntry.meaningsEn()))
                : joinMeanings(selectedEntry.meaningsEn());

        List<CardExample> examples = new ArrayList<>();
        if (!selectedEntry.exampleSentence().isBlank()) {
            String translation = isVietnameseLocale()
                    ? firstNonBlank(selectedEntry.exampleMeaningVi(), selectedEntry.exampleMeaningEn())
                    : (selectedEntry.exampleMeaningEn() == null ? "" : selectedEntry.exampleMeaningEn());
            examples.add(new CardExample(
                    null,
                    null,
                    selectedEntry.exampleSentence(),
                    translation,
                    isVietnameseLocale() ? DefinitionLanguage.VI : DefinitionLanguage.EN,
                    0
            ));
        }

        return new CardEditorDialog.CardPrefillData(
                targetLanguage,
                CardType.VOCABULARY,
                selectedEntry.term(),
                readingOrIpa,
                primaryMeaning,
                selectedEntry.partOfSpeech(),
                furigana,
                selectedEntry.level(),
                examples
        );
    }

    /**
     * Xử lý kết quả phát âm TTS theo thế hệ yêu cầu hiện tại, bỏ qua phản hồi đã bị hủy hoặc lỗi thời.
     *
     * @param generation chỉ số thế hệ phát âm
     * @param result kết quả phát âm từ TtsManager
     */
    public void handleTtsResult(long generation, TtsPlaybackResult result) {
        if (generation != ttsPlaybackGeneration.get() || result == null) {
            return;
        }
        if (result.cancelled() || result.succeeded()) {
            restoreSearchResultStatus();
            return;
        }
        showLocalizedStatus(result.statusCode(), true);
    }

    public SearchMode getSelectedSearchMode() {
        SearchMode selected = languageComboBox.getValue();
        return selected == null ? SearchMode.JA : selected;
    }

    public void setSearchMode(SearchMode mode) {
        if (mode != null) {
            languageComboBox.setValue(mode);
        }
    }

    public DictionaryLanguage getSelectedLanguage() {
        return getSelectedSearchMode() == SearchMode.EN ? DictionaryLanguage.EN : DictionaryLanguage.JA;
    }

    public String getSelectedLevelFilter() {
        String selected = levelFilterComboBox.getValue();
        return (selected == null || selected.isBlank()) ? LEVEL_ALL : selected;
    }

    public DictionarySearchResult getLastSearchResult() {
        return lastSearchResult;
    }

    public DictionaryEntry getSelectedEntry() {
        return selectedEntry;
    }

    public KanjiInfo getSelectedKanjiInfo() {
        return selectedKanjiInfo;
    }

    public List<KanjiInfo> getLastQueryKanjiMatches() {
        return lastQueryKanjiMatches;
    }

    public List<KanjiInfo> getLastKanjiModeResults() {
        return lastKanjiModeResults;
    }

    public List<DictionaryEntry> getLastKanjiExampleWords() {
        return lastKanjiExampleWords;
    }

    public VBox getKanjiExampleWordsListBox() {
        return kanjiExampleWordsListBox;
    }

    public ListView<DictionaryEntry> getResultsListView() {
        return resultsListView;
    }

    public ListView<KanjiInfo> getKanjiResultsListView() {
        return kanjiResultsListView;
    }

    public ComboBox<SearchMode> getLanguageComboBox() {
        return languageComboBox;
    }

    public ComboBox<String> getLevelFilterComboBox() {
        return levelFilterComboBox;
    }

    public ComboBox<String> getKanjiGradeFilterComboBox() {
        return kanjiGradeFilterComboBox;
    }

    public ComboBox<String> getKanjiStrokeFilterComboBox() {
        return kanjiStrokeFilterComboBox;
    }

    public ToggleButton getRadicalPickerToggleButton() {
        return radicalPickerToggleButton;
    }

    public KanjiRadicalPickerPane getKanjiRadicalPickerPane() {
        return kanjiRadicalPickerPane;
    }

    /**
     * Mở rộng hoặc thu gọn bảng chọn đa bộ thủ trong chế độ tra cứu chữ Hán (Kanji).
     */
    @FXML
    public void handleToggleRadicalPicker() {
        if (radicalPickerToggleButton == null || radicalPickerHost == null) {
            return;
        }
        boolean show = getSelectedSearchMode() == SearchMode.KANJI && radicalPickerToggleButton.isSelected();
        radicalPickerHost.setVisible(show);
        radicalPickerHost.setManaged(show);
        if (show) {
            ensureRadicalPickerLoaded();
        }
    }

    private void ensureRadicalPickerLoaded() {
        if (kanjiRadicalPickerPane == null || kanjiLookupService == null) {
            return;
        }
        KanjiSearchFilter currentFilter = buildKanjiSearchFilter("");
        if (kanjiRadicalPickerPane.isLoaded()) {
            backgroundTaskExecutor.runAsync(
                    () -> kanjiLookupService.findCompatibleComponents(
                            currentFilter.requiredComponents(),
                            currentFilter.jlptLevel(),
                            currentFilter.grade(),
                            currentFilter.minStrokes(),
                            currentFilter.maxStrokes()
                    ),
                    compatible -> kanjiRadicalPickerPane.applyCompatibleComponents(compatible),
                    error -> { }
            );
            return;
        }
        if (radicalPickerLoading) {
            return;
        }
        radicalPickerLoading = true;
        backgroundTaskExecutor.runAsync(
                () -> {
                    Map<Integer, List<KanjiLookupComponent>> grouped =
                            kanjiLookupService.listAvailableLookupComponents();
                    Set<String> compatible = kanjiLookupService.findCompatibleComponents(
                            currentFilter.requiredComponents(),
                            currentFilter.jlptLevel(),
                            currentFilter.grade(),
                            currentFilter.minStrokes(),
                            currentFilter.maxStrokes()
                    );
                    return new RadicalPickerInitPayload(grouped, compatible);
                },
                payload -> {
                    radicalPickerLoading = false;
                    kanjiRadicalPickerPane.setComponentsByStroke(payload.groupedComponents());
                    kanjiRadicalPickerPane.applyCompatibleComponents(payload.compatibleComponents());
                },
                error -> radicalPickerLoading = false
        );
    }

    private void handleRadicalSelectionChanged(List<String> selected) {
        selectedRadicalComponents = selected == null ? List.of() : List.copyOf(selected);
        updateRadicalPickerToggleText();
        if (getSelectedSearchMode() == SearchMode.KANJI) {
            handleSearch();
        }
    }

    private void updateRadicalPickerToggleText() {
        if (radicalPickerToggleButton == null) {
            return;
        }
        if (selectedRadicalComponents.isEmpty()) {
            radicalPickerToggleButton.setText(localizationManager.get("dictionary.kanji.radicalPicker.toggle"));
        } else {
            radicalPickerToggleButton.setText(localizationManager.get(
                    "dictionary.kanji.radicalPicker.toggleCount", selectedRadicalComponents.size()));
        }
    }

    /**
     * Xây dựng bộ lọc tìm kiếm hoặc duyệt chữ Hán {@link KanjiSearchFilter} từ trạng thái thanh công cụ hiện tại.
     *
     * @param rawQuery chuỗi từ khóa người dùng nhập (có thể rỗng khi duyệt)
     * @return bản ghi bộ lọc chữ Hán tương ứng
     */
    public KanjiSearchFilter buildKanjiSearchFilter(String rawQuery) {
        String normalized = rawQuery == null ? "" : rawQuery.trim();
        int limit = normalized.isEmpty() ? KANJI_BROWSE_LIMIT : KANJI_SEARCH_LIMIT;
        return buildKanjiSearchFilter(normalized, limit);
    }

    private KanjiSearchFilter buildKanjiSearchFilter(String rawQuery, int limit) {
        Integer jlptLevel = OfflineKanjiDatasetService.parseJlptLevel(getSelectedLevelFilter());
        Integer grade = parseSelectedKanjiGrade();
        Integer minStrokes = null;
        Integer maxStrokes = null;
        String strokeValue = getSelectedKanjiStrokeFilter();
        if (STROKE_20_PLUS.equals(strokeValue)) {
            minStrokes = 20;
        } else if (!STROKE_ALL.equals(strokeValue)) {
            try {
                int parsed = Integer.parseInt(strokeValue);
                if (parsed >= 1) {
                    minStrokes = parsed;
                    maxStrokes = parsed;
                }
            } catch (NumberFormatException ignored) {
                // Bỏ qua giá trị số nét không hợp lệ
            }
        }
        return new KanjiSearchFilter(
                rawQuery, jlptLevel, grade, minStrokes, maxStrokes, selectedRadicalComponents, limit);
    }

    private Integer parseSelectedKanjiGrade() {
        String gradeValue = getSelectedKanjiGradeFilter();
        if (GRADE_ALL.equals(gradeValue)) {
            return null;
        }
        try {
            int parsed = Integer.parseInt(gradeValue);
            return (parsed >= 1 && parsed <= 8) ? parsed : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private String getSelectedKanjiGradeFilter() {
        if (kanjiGradeFilterComboBox == null) {
            return GRADE_ALL;
        }
        String value = kanjiGradeFilterComboBox.getValue();
        return (value == null || value.isBlank()) ? GRADE_ALL : value;
    }

    private String getSelectedKanjiStrokeFilter() {
        if (kanjiStrokeFilterComboBox == null) {
            return STROKE_ALL;
        }
        String value = kanjiStrokeFilterComboBox.getValue();
        return (value == null || value.isBlank()) ? STROKE_ALL : value;
    }

    public FlowPane getKanjiChipsPane() {
        return kanjiChipsPane;
    }

    public FlowPane getQueryKanjiChipsPane() {
        return queryKanjiChipsPane;
    }

    public ToggleButton getToggleEnglishMeaningButton() {
        return toggleEnglishMeaningButton;
    }

    public ToggleButton getToggleKanjiEnglishMeaningButton() {
        return toggleKanjiEnglishMeaningButton;
    }

    public boolean isShowEnglishMeanings() {
        return showEnglishMeanings;
    }

    /**
     * Xử lý bật/tắt hiển thị nghĩa tiếng Anh tham khảo trong khung chi tiết từ vựng (chỉ ở chế độ tiếng Việt).
     */
    @FXML
    public void handleToggleEnglishMeanings() {
        if (updatingEnglishToggles) {
            return;
        }
        applyShowEnglishMeanings(isVietnameseLocale()
                && toggleEnglishMeaningButton != null
                && toggleEnglishMeaningButton.isSelected());
    }

    /**
     * Xử lý bật/tắt hiển thị nghĩa tiếng Anh tham khảo trong khung chi tiết chữ Hán (chỉ ở chế độ tiếng Việt).
     */
    @FXML
    public void handleToggleKanjiEnglishMeanings() {
        if (updatingEnglishToggles) {
            return;
        }
        applyShowEnglishMeanings(isVietnameseLocale()
                && toggleKanjiEnglishMeaningButton != null
                && toggleKanjiEnglishMeaningButton.isSelected());
    }

    private void configureEnglishMeaningToggles() {
        if (toggleEnglishMeaningButton != null) {
            toggleEnglishMeaningButton.selectedProperty().addListener((obs, oldVal, newVal) -> {
                if (!updatingEnglishToggles) {
                    applyShowEnglishMeanings(isVietnameseLocale() && Boolean.TRUE.equals(newVal));
                }
            });
        }
        if (toggleKanjiEnglishMeaningButton != null) {
            toggleKanjiEnglishMeaningButton.selectedProperty().addListener((obs, oldVal, newVal) -> {
                if (!updatingEnglishToggles) {
                    applyShowEnglishMeanings(isVietnameseLocale() && Boolean.TRUE.equals(newVal));
                }
            });
        }
        syncEnglishToggleButtons();
    }

    private void applyShowEnglishMeanings(boolean enabled) {
        showEnglishMeanings = isVietnameseLocale() && enabled;
        syncEnglishToggleButtons();
        if (selectedEntry != null && detailContentBox.isVisible()) {
            updateEntryMeaningAndExampleSection(selectedEntry);
        }
        if (selectedKanjiInfo != null && kanjiDetailContentBox.isVisible()) {
            updateKanjiMeaningsSection(selectedKanjiInfo);
        }
    }

    private void syncEnglishToggleButtons() {
        boolean viLocale = isVietnameseLocale();
        boolean isJapaneseEntryOrMode = selectedEntry != null
                ? selectedEntry.language() == DictionaryLanguage.JA
                : getSelectedSearchMode() != SearchMode.EN;
        boolean allowEntryEnglishToggle = viLocale && isJapaneseEntryOrMode;
        if (!viLocale) {
            showEnglishMeanings = false;
        }
        updatingEnglishToggles = true;
        try {
            if (toggleEnglishMeaningButton != null) {
                toggleEnglishMeaningButton.setVisible(allowEntryEnglishToggle);
                toggleEnglishMeaningButton.setManaged(allowEntryEnglishToggle);
                toggleEnglishMeaningButton.setSelected(allowEntryEnglishToggle && showEnglishMeanings);
            }
            if (toggleKanjiEnglishMeaningButton != null) {
                toggleKanjiEnglishMeaningButton.setVisible(viLocale);
                toggleKanjiEnglishMeaningButton.setManaged(viLocale);
                toggleKanjiEnglishMeaningButton.setSelected(viLocale && showEnglishMeanings);
            }
        } finally {
            updatingEnglishToggles = false;
        }
    }

    private void applySearchResult(DictionarySearchResult result, List<KanjiInfo> queryKanji) {
        lastEntrySource = OnlineLookupSource.OFFLINE;
        lastSearchResult = result;
        lastQueryKanjiMatches = queryKanji == null ? List.of() : queryKanji;
        List<DictionaryEntry> entries = result.entries();
        resultsListView.getItems().setAll(entries);
        updateRelaxedHintVisibility(result.usedRelaxedRomajiMatch());
        renderQueryKanjiStrip(lastQueryKanjiMatches);
        updateListPlaceholder(true);

        if (entries.isEmpty()) {
            selectedEntry = null;
            if (!lastQueryKanjiMatches.isEmpty()) {
                displayKanjiDetails(lastQueryKanjiMatches.getFirst());
                showLocalizedStatus("dictionary.kanji.resultCount", false, lastQueryKanjiMatches.size());
            } else {
                showEmptyDetailState();
                showLocalizedStatus("dictionary.status.noResults", false, result.query().rawQuery());
            }
            return;
        }

        showLocalizedStatus("dictionary.status.resultCount", false, entries.size());
        resultsListView.getSelectionModel().selectFirst();
        displayEntryDetails(entries.getFirst());
    }

    private void applyKanjiModeResults(KanjiSearchFilter filter, List<KanjiInfo> kanjiResults) {
        hasKanjiModeSearched = true;
        lastKanjiModeResults = kanjiResults == null ? List.of() : List.copyOf(kanjiResults);
        kanjiResultsListView.getItems().setAll(lastKanjiModeResults);
        updateListPlaceholder(true);

        boolean isBrowse = filter == null || filter.isBlankQuery();
        if (lastKanjiModeResults.isEmpty()) {
            selectedKanjiInfo = null;
            showEmptyDetailState();
            if (isBrowse) {
                showLocalizedStatus("dictionary.kanji.browseNoResults", false);
            } else {
                showLocalizedStatus("dictionary.kanji.noResults", false, filter.rawQuery());
            }
            return;
        }

        if (isBrowse) {
            showLocalizedStatus("dictionary.kanji.browseCount", false, lastKanjiModeResults.size());
        } else {
            showLocalizedStatus("dictionary.kanji.resultCount", false, lastKanjiModeResults.size());
        }
        kanjiResultsListView.getSelectionModel().selectFirst();
        displayKanjiDetails(lastKanjiModeResults.getFirst());
    }

    private void renderQueryKanjiStrip(List<KanjiInfo> queryKanji) {
        if (queryKanjiStripBox == null || queryKanjiChipsPane == null) {
            return;
        }
        queryKanjiChipsPane.getChildren().clear();
        if (queryKanji == null || queryKanji.isEmpty() || getSelectedSearchMode() != SearchMode.JA) {
            queryKanjiStripBox.setVisible(false);
            queryKanjiStripBox.setManaged(false);
            return;
        }
        boolean viLocale = isVietnameseLocale();
        for (KanjiInfo info : queryKanji) {
            String hv = (viLocale && !info.hanViet().isEmpty()) ? String.join(", ", info.hanViet()) : "";
            String strokesText = info.strokes() > 0
                    ? localizationManager.get("dictionary.kanji.strokes", info.strokes())
                    : "";
            String meta = hv.isBlank()
                    ? strokesText
                    : (strokesText.isBlank() ? hv : hv + " - " + strokesText);

            Label glyphLbl = new Label(info.kanji());
            glyphLbl.getStyleClass().add("dictionary-kanji-glyph");
            Label metaLbl = new Label(meta);
            metaLbl.getStyleClass().add("dictionary-kanji-meta");
            HBox cardContent = new HBox(10, glyphLbl, metaLbl);
            cardContent.setAlignment(Pos.CENTER_LEFT);

            Button cardBtn = new Button();
            cardBtn.setGraphic(cardContent);
            cardBtn.getStyleClass().add("dictionary-kanji-card-button");
            cardBtn.setMinWidth(Region.USE_PREF_SIZE);
            cardBtn.setOnAction(event -> openKanjiInspector(info.kanji()));
            MotionHelper.installTactileFeedback(cardBtn);
            SakuraHoverEffectHelper.installCursorGlow(cardBtn);
            queryKanjiChipsPane.getChildren().add(cardBtn);
        }
        queryKanjiStripBox.setVisible(true);
        queryKanjiStripBox.setManaged(true);
    }

    private void displayKanjiDetails(KanjiInfo info) {
        if (kanjiDetailStrokeOrderView != null) {
            kanjiDetailStrokeOrderView.stopAnimation();
        }
        selectedKanjiInfo = info;
        if (info == null) {
            showEmptyDetailState();
            return;
        }
        detailEmptyBox.setVisible(false);
        detailEmptyBox.setManaged(false);
        detailContentBox.setVisible(false);
        detailContentBox.setManaged(false);
        kanjiDetailContentBox.setVisible(true);
        kanjiDetailContentBox.setManaged(true);

        kanjiDetailCharLabel.setText(info.kanji());
        if (kanjiDetailStrokeOrderView != null) {
            List<String> paths = !info.strokePaths().isEmpty()
                    ? info.strokePaths()
                    : (kanjiLookupService == null ? List.of() : kanjiLookupService.findStrokePaths(info.kanji()));
            kanjiDetailStrokeOrderView.setStrokePaths(paths);
        }

        boolean viLocale = isVietnameseLocale();
        syncEnglishToggleButtons();

        String hanViet = String.join(", ", info.hanViet());
        boolean hasHv = viLocale && !hanViet.isBlank();
        kanjiDetailHanVietBadge.setText(hasHv
                ? localizationManager.get("dictionary.detail.hanVietPrefix", hanViet)
                : "");
        kanjiDetailHanVietBadge.setVisible(hasHv);
        kanjiDetailHanVietBadge.setManaged(hasHv);

        boolean hasJlpt = info.jlptLevel() != null;
        kanjiDetailJlptBadge.setText(hasJlpt ? "N" + info.jlptLevel() : "");
        kanjiDetailJlptBadge.setVisible(hasJlpt);
        kanjiDetailJlptBadge.setManaged(hasJlpt);

        boolean hasStrokes = info.strokes() > 0;
        kanjiDetailStrokesBadge.setText(hasStrokes
                ? localizationManager.get("dictionary.kanji.strokes", info.strokes())
                : "");
        kanjiDetailStrokesBadge.setVisible(hasStrokes);
        kanjiDetailStrokesBadge.setManaged(hasStrokes);

        boolean hasGrade = info.grade() != null && info.grade() > 0;
        kanjiDetailGradeBadge.setText(hasGrade
                ? localizationManager.get("dictionary.kanji.grade", info.grade())
                : "");
        kanjiDetailGradeBadge.setVisible(hasGrade);
        kanjiDetailGradeBadge.setManaged(hasGrade);

        kanjiDetailOnyomiLabel.setText(info.onyomi().isEmpty() ? "-" : String.join(" / ", info.onyomi()));
        kanjiDetailKunyomiLabel.setText(info.kunyomi().isEmpty() ? "-" : String.join(" / ", info.kunyomi()));

        updateKanjiMeaningsSection(info);

        String radicals = viLocale
                ? firstNonBlank(String.join(", ", info.radicalsVi()), String.join(", ", info.radicals()))
                : String.join(", ", info.radicals());
        boolean hasChips = kanjiDetailRadicalsChipsPane != null
                && KanjiRadicalLinkChipHelper.populateRadicalChips(
                        kanjiDetailRadicalsChipsPane,
                        info,
                        () -> rootPane == null || rootPane.getScene() == null ? null : rootPane.getScene().getWindow(),
                        radicalService,
                        kanjiLookupService,
                        dictionaryLookupService,
                        ttsManager,
                        deckService,
                        cardService,
                        localizationManager,
                        themeManager,
                        backgroundTaskExecutor
                );
        boolean hasRadicals = hasChips || !radicals.isBlank();
        kanjiDetailRadicalsBox.setVisible(hasRadicals);
        kanjiDetailRadicalsBox.setManaged(hasRadicals);
        if (kanjiDetailRadicalsChipsPane != null) {
            kanjiDetailRadicalsChipsPane.setVisible(hasChips);
            kanjiDetailRadicalsChipsPane.setManaged(hasChips);
        }
        kanjiDetailRadicalsLabel.setText(radicals);
        kanjiDetailRadicalsLabel.setVisible(!hasChips && !radicals.isBlank());
        kanjiDetailRadicalsLabel.setManaged(!hasChips && !radicals.isBlank());

        loadKanjiExampleWordsAsync(info.kanji());
        detailScrollPane.setVvalue(0.0);
        MotionHelper.animateContentSwap(kanjiDetailContentBox);
        // Đồng bộ tức thì minWidth theo KanjiStrokeOrderView để không cắt mép phải bảng luyện viết ở 1280x720
        SakuraHoverEffectHelper.syncScrollPaneMinWidthToContent(detailScrollPane, detailHostPane, 380.0);
        SakuraHoverEffectHelper.scheduleScrollPaneMinWidthSync(detailScrollPane, detailHostPane, 380.0);
    }

    private void bindInlineMeaningsWrapLength(VBox containerCard, FlowPane flowPane) {
        if (containerCard == null || flowPane == null) {
            return;
        }
        containerCard.widthProperty().addListener((obs, oldW, newW) -> {
            double innerWidth = newW.doubleValue()
                    - containerCard.snappedLeftInset()
                    - containerCard.snappedRightInset();
            if (innerWidth > 20.0) {
                flowPane.setPrefWrapLength(innerWidth);
            }
        });
    }

    private void updateKanjiMeaningsSection(KanjiInfo info) {
        boolean viLocale = isVietnameseLocale();
        if (viLocale) {
            String viText = joinMeanings(info.meaningsVi());
            String enText = joinMeanings(info.meanings());
            if (viText.isBlank() && !enText.isBlank()) {
                kanjiDetailMeaningsHeadingLabel.setText(localizationManager.get("dictionary.detail.meaningsEnFallback"));
                kanjiDetailPrimaryMeaningsLabel.setText(enText);
                setInlineSecondaryMeaning(
                        kanjiDetailSecondaryMeaningsBox,
                        kanjiDetailSecondaryMeaningsHeadingLabel,
                        kanjiDetailSecondaryMeaningsLabel,
                        false,
                        ""
                );
            } else {
                kanjiDetailMeaningsHeadingLabel.setText(localizationManager.get("dictionary.detail.meaningsVi"));
                kanjiDetailPrimaryMeaningsLabel.setText(viText);
                boolean revealEn = showEnglishMeanings && !enText.isBlank();
                setInlineSecondaryMeaning(
                        kanjiDetailSecondaryMeaningsBox,
                        kanjiDetailSecondaryMeaningsHeadingLabel,
                        kanjiDetailSecondaryMeaningsLabel,
                        revealEn,
                        enText
                );
            }
        } else {
            // Chế độ giao diện tiếng Anh: chỉ hiển thị nghĩa tiếng Anh, tuyệt đối không hiển thị tiếng Việt
            kanjiDetailMeaningsHeadingLabel.setText(localizationManager.get("dictionary.detail.meaningsEn"));
            kanjiDetailPrimaryMeaningsLabel.setText(joinMeanings(info.meanings()));
            setInlineSecondaryMeaning(
                    kanjiDetailSecondaryMeaningsBox,
                    kanjiDetailSecondaryMeaningsHeadingLabel,
                    kanjiDetailSecondaryMeaningsLabel,
                    false,
                    ""
            );
        }
    }

    private static void setInlineSecondaryMeaning(
            HBox groupBox,
            Label tagLabel,
            Label valueLabel,
            boolean visible,
            String text
    ) {
        if (groupBox != null) {
            groupBox.setVisible(visible);
            groupBox.setManaged(visible);
        }
        if (tagLabel != null) {
            tagLabel.setText(visible ? "EN" : "");
            tagLabel.setVisible(visible);
            tagLabel.setManaged(visible);
        }
        if (valueLabel != null) {
            valueLabel.setText(visible ? text : "");
            valueLabel.setVisible(visible);
            valueLabel.setManaged(visible);
        }
    }

    private void loadKanjiExampleWordsAsync(String kanjiChar) {
        if (kanjiExampleWordsBox == null || kanjiExampleWordsListBox == null) {
            return;
        }
        long reqId = kanjiWordsSequence.incrementAndGet();
        lastKanjiExampleWords = List.of();
        kanjiExampleWordsListBox.getChildren().clear();
        kanjiExampleWordsBox.setVisible(false);
        kanjiExampleWordsBox.setManaged(false);

        backgroundTaskExecutor.runAsync(
                () -> dictionaryLookupService.findWordsContainingKanji(kanjiChar, 10),
                words -> {
                    if (reqId != kanjiWordsSequence.get()) {
                        return;
                    }
                    lastKanjiExampleWords = words == null ? List.of() : words;
                    renderKanjiExampleWords(lastKanjiExampleWords);
                },
                error -> { }
        );
    }

    private void renderKanjiExampleWords(List<DictionaryEntry> words) {
        if (kanjiExampleWordsBox == null || kanjiExampleWordsListBox == null) {
            return;
        }
        kanjiExampleWordsListBox.getChildren().clear();
        if (words == null || words.isEmpty()) {
            kanjiExampleWordsBox.setVisible(false);
            kanjiExampleWordsBox.setManaged(false);
            return;
        }

        for (DictionaryEntry word : words) {
            HBox row = new HBox(10);
            row.setAlignment(Pos.CENTER_LEFT);
            row.getStyleClass().add("dictionary-example-word-row");
            SakuraHoverEffectHelper.installCursorGlow(row);

            VBox textCol = new VBox(2);
            HBox.setHgrow(textCol, Priority.ALWAYS);

            HBox topLine = new HBox(8);
            topLine.setAlignment(Pos.CENTER_LEFT);
            Label termLbl = new Label(word.term());
            termLbl.getStyleClass().add("dictionary-cell-term");
            termLbl.setMinWidth(Region.USE_PREF_SIZE);

            Label readingLbl = new Label(word.reading().equals(word.term()) ? "" : word.reading());
            readingLbl.getStyleClass().add("dictionary-cell-reading");
            readingLbl.setVisible(!readingLbl.getText().isBlank());
            readingLbl.setManaged(!readingLbl.getText().isBlank());

            topLine.getChildren().addAll(termLbl, readingLbl);
            if (!word.level().isBlank()) {
                Label lvlLbl = new Label(word.level());
                lvlLbl.getStyleClass().add("dictionary-level-badge");
                lvlLbl.setMinWidth(Region.USE_PREF_SIZE);
                topLine.getChildren().add(lvlLbl);
            }

            Label meaningLbl = new Label(resolvePrimaryMeaningsText(word));
            meaningLbl.getStyleClass().add("dictionary-cell-meaning");
            meaningLbl.setWrapText(true);
            meaningLbl.setMinHeight(Region.USE_PREF_SIZE);

            SelectableTextHelper.makeSelectable(termLbl, readingLbl, meaningLbl);

            textCol.getChildren().addAll(topLine, meaningLbl);

            Button speakBtn = new Button(localizationManager.get("dictionary.action.listen"));
            speakBtn.getStyleClass().add("secondary-button");
            speakBtn.setMinWidth(Region.USE_PREF_SIZE);
            speakBtn.setOnAction(event -> {
                event.consume();
                speakOffline(word.term(), TargetLanguage.JA);
            });

            row.setOnMouseClicked(event -> {
                if (event.getTarget() instanceof Button
                        || !event.isStillSincePress()
                        || SelectableTextHelper.hasActiveSelection(row)) {
                    return;
                }
                setSearchMode(SearchMode.JA);
                search(word.term());
            });

            row.getChildren().addAll(textCol, speakBtn);
            kanjiExampleWordsListBox.getChildren().add(row);
        }

        kanjiExampleWordsBox.setVisible(true);
        kanjiExampleWordsBox.setManaged(true);
    }

    private void openKanjiInspector(String kanji) {
        if (kanjiLookupService == null || kanji == null || kanji.isBlank()) {
            return;
        }
        Window owner = rootPane.getScene() == null ? null : rootPane.getScene().getWindow();
        KanjiDetailDialog.show(
                owner,
                kanji,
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

    private static String joinNonBlank(List<String> first, List<String> second) {
        List<String> all = new ArrayList<>();
        if (first != null) {
            all.addAll(first);
        }
        if (second != null) {
            all.addAll(second);
        }
        return String.join(", ", all);
    }

    private void displayEntryDetails(DictionaryEntry entry) {
        if (kanjiDetailStrokeOrderView != null) {
            kanjiDetailStrokeOrderView.stopAnimation();
        }
        selectedEntry = entry;
        if (entry == null) {
            showEmptyDetailState();
            return;
        }

        detailEmptyBox.setVisible(false);
        detailEmptyBox.setManaged(false);
        kanjiDetailContentBox.setVisible(false);
        kanjiDetailContentBox.setManaged(false);
        detailContentBox.setVisible(true);
        detailContentBox.setManaged(true);

        detailTermLabel.setText(entry.term());

        // Hiển thị cách đọc / Furigana cho tiếng Nhật hoặc phiên âm IPA cho tiếng Anh
        String readingLine = formatReadingLine(entry);
        boolean hasReadingLine = readingLine != null && !readingLine.isBlank();
        detailReadingLabel.setText(hasReadingLine ? readingLine : "");
        detailReadingLabel.setVisible(hasReadingLine);
        detailReadingLabel.setManaged(hasReadingLine);

        // Huy hiệu trình độ, từ loại và Hán-Việt
        boolean hasLevel = !entry.level().isBlank();
        detailLevelBadge.setText(hasLevel ? entry.level() : "");
        detailLevelBadge.setVisible(hasLevel);
        detailLevelBadge.setManaged(hasLevel);

        boolean hasPos = !entry.partOfSpeech().isBlank();
        detailPosBadge.setText(hasPos ? formatPartOfSpeech(entry.partOfSpeech()) : "");
        detailPosBadge.setVisible(hasPos);
        detailPosBadge.setManaged(hasPos);

        boolean viLocale = isVietnameseLocale();
        syncEnglishToggleButtons();

        boolean hasHanViet = viLocale && entry.language() == DictionaryLanguage.JA && !entry.hanViet().isBlank();
        detailHanVietBadge.setText(hasHanViet
                ? localizationManager.get("dictionary.detail.hanVietPrefix", entry.hanViet())
                : "");
        detailHanVietBadge.setVisible(hasHanViet);
        detailHanVietBadge.setManaged(hasHanViet);

        updateEntrySourceBadge(entry);

        // Hiển thị nghĩa và câu ví dụ theo ngôn ngữ giao diện và trạng thái nút bật/tắt nghĩa tiếng Anh
        updateEntryMeaningAndExampleSection(entry);

        // Dải nút chip chữ Hán có thể nhấp mở KanjiDetailDialog (kèm nét viết tay và bảng trắng)
        populateKanjiChips(entry);
        detailScrollPane.setVvalue(0.0);
        MotionHelper.animateContentSwap(detailContentBox);
        SakuraHoverEffectHelper.syncScrollPaneMinWidthToContent(detailScrollPane, detailHostPane, 380.0);
        SakuraHoverEffectHelper.scheduleScrollPaneMinWidthSync(detailScrollPane, detailHostPane, 380.0);
    }

    /**
     * Định dạng dòng cách đọc (Hiragana/Furigana cho tiếng Nhật hoặc IPA cho tiếng Anh),
     * loại bỏ phần ngoặc Furigana dư thừa khi trùng hệt mẫu {@code term[reading]}.
     *
     * @param entry mục từ điển cần định dạng cách đọc
     * @return chuỗi cách đọc gọn gàng để hiển thị trên một dòng
     */
    public static String formatReadingLine(DictionaryEntry entry) {
        if (entry == null) {
            return "";
        }
        if (entry.language() != DictionaryLanguage.JA) {
            return entry.ipa() == null ? "" : entry.ipa().trim();
        }
        String term = entry.term() == null ? "" : entry.term().trim();
        String reading = entry.reading() == null ? "" : entry.reading().trim();
        String furigana = entry.furigana() == null ? "" : entry.furigana().trim();

        boolean redundantFurigana = furigana.isBlank()
                || furigana.equals(term)
                || furigana.equals(reading)
                || (!reading.isBlank() && furigana.equals(term + "[" + reading + "]"));

        if (redundantFurigana) {
            return reading;
        }
        return reading.isBlank() ? furigana : reading + "  (" + furigana + ")";
    }

    private void updateEntryMeaningAndExampleSection(DictionaryEntry entry) {
        boolean viLocale = isVietnameseLocale();
        if (viLocale) {
            String viText = joinMeanings(entry.meaningsVi());
            String enText = joinMeanings(entry.meaningsEn());

            if (viText.isBlank() && !enText.isBlank()) {
                // Dự phòng an toàn cho kết quả trực tuyến chưa có bản dịch tiếng Việt
                meaningsHeadingLabel.setText(localizationManager.get("dictionary.detail.meaningsEnFallback"));
                primaryMeaningsLabel.setText(enText);
                setInlineSecondaryMeaning(
                        secondaryMeaningsBox,
                        secondaryMeaningsHeadingLabel,
                        secondaryMeaningsLabel,
                        false,
                        ""
                );
            } else {
                meaningsHeadingLabel.setText(localizationManager.get("dictionary.detail.meaningsVi"));
                primaryMeaningsLabel.setText(viText);

                boolean revealEn = showEnglishMeanings
                        && entry.language() == DictionaryLanguage.JA
                        && !enText.isBlank();
                setInlineSecondaryMeaning(
                        secondaryMeaningsBox,
                        secondaryMeaningsHeadingLabel,
                        secondaryMeaningsLabel,
                        revealEn,
                        enText
                );
            }
        } else {
            // Chế độ giao diện tiếng Anh: tuyệt đối không hiển thị nghĩa tiếng Việt
            String enText = joinMeanings(entry.meaningsEn());
            meaningsHeadingLabel.setText(localizationManager.get("dictionary.detail.meaningsEn"));
            primaryMeaningsLabel.setText(enText.isBlank()
                    ? localizationManager.get("dictionary.detail.enUnavailableOffline")
                    : enText);
            setInlineSecondaryMeaning(
                    secondaryMeaningsBox,
                    secondaryMeaningsHeadingLabel,
                    secondaryMeaningsLabel,
                    false,
                    ""
            );
        }

        // Câu ví dụ minh họa
        boolean hasExample = !entry.exampleSentence().isBlank();
        exampleSectionBox.setVisible(hasExample);
        exampleSectionBox.setManaged(hasExample);
        if (hasExample) {
            exampleSentenceLabel.setText(entry.exampleSentence());

            boolean hasExReading = !entry.exampleReading().isBlank();
            exampleReadingLabel.setText(hasExReading ? entry.exampleReading() : "");
            exampleReadingLabel.setVisible(hasExReading);
            exampleReadingLabel.setManaged(hasExReading);

            String exVi = entry.exampleMeaningVi() == null ? "" : entry.exampleMeaningVi().trim();
            String exEn = entry.exampleMeaningEn() == null ? "" : entry.exampleMeaningEn().trim();
            String exMeaning;
            if (viLocale) {
                if (exVi.isBlank()) {
                    exMeaning = exEn;
                } else if (showEnglishMeanings && !exEn.isBlank() && !exEn.equals(exVi)) {
                    exMeaning = exVi + "\n" + exEn;
                } else {
                    exMeaning = exVi;
                }
            } else {
                exMeaning = exEn;
            }
            exampleMeaningLabel.setText(exMeaning);
            exampleMeaningLabel.setVisible(!exMeaning.isBlank());
            exampleMeaningLabel.setManaged(!exMeaning.isBlank());
        }
    }

    private void populateKanjiChips(DictionaryEntry entry) {
        kanjiChipsPane.getChildren().clear();
        if (entry.language() != DictionaryLanguage.JA || entry.kanjiChars().isEmpty() || kanjiLookupService == null) {
            kanjiSectionBox.setVisible(false);
            kanjiSectionBox.setManaged(false);
            return;
        }

        for (String kanji : entry.kanjiChars()) {
            Button chip = new Button(kanji);
            chip.getStyleClass().add("kanji-chip");
            chip.setMinWidth(Region.USE_PREF_SIZE);
            chip.setTooltip(new Tooltip(localizationManager.get("kanji.chips.tooltip", kanji)));
            chip.setOnAction(event -> {
                Window owner = rootPane.getScene() == null ? null : rootPane.getScene().getWindow();
                KanjiDetailDialog.show(
                        owner,
                        kanji,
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
            });
            kanjiChipsPane.getChildren().add(chip);
        }

        kanjiSectionBox.setVisible(true);
        kanjiSectionBox.setManaged(true);
    }

    private void showEmptyDetailState() {
        if (kanjiDetailStrokeOrderView != null) {
            kanjiDetailStrokeOrderView.stopAnimation();
        }
        detailContentBox.setVisible(false);
        detailContentBox.setManaged(false);
        if (kanjiDetailContentBox != null) {
            kanjiDetailContentBox.setVisible(false);
            kanjiDetailContentBox.setManaged(false);
        }
        detailEmptyBox.setVisible(true);
        detailEmptyBox.setManaged(true);
        SakuraHoverEffectHelper.syncScrollPaneMinWidthToContent(detailScrollPane, detailHostPane, 380.0);
        SakuraHoverEffectHelper.scheduleScrollPaneMinWidthSync(detailScrollPane, detailHostPane, 380.0);
    }

    private void configureLanguageSelector() {
        languageComboBox.getItems().setAll(SearchMode.JA, SearchMode.KANJI, SearchMode.EN);
        languageComboBox.setValue(SearchMode.JA);
        languageComboBox.setConverter(new StringConverter<>() {
            @Override
            public String toString(SearchMode mode) {
                if (mode == null) {
                    return "";
                }
                return switch (mode) {
                    case JA -> localizationManager.get("dictionary.mode.ja");
                    case KANJI -> localizationManager.get("dictionary.mode.kanji");
                    case EN -> localizationManager.get("dictionary.mode.en");
                };
            }

            @Override
            public SearchMode fromString(String string) {
                return null;
            }
        });

        languageComboBox.valueProperty().addListener((obs, oldMode, newMode) -> {
            if (updatingSelectors || newMode == null || newMode == oldMode) {
                return;
            }
            ttsPlaybackGeneration.incrementAndGet();
            updateResultsListVisibility(newMode);
            populateLevelOptionsForMode(newMode, LEVEL_ALL);
            resetKanjiBrowseFiltersSilently();
            updatePromptAndPlaceholder();
            renderQueryKanjiStrip(List.of());
            String currentText = searchField.getText();
            if (currentText != null && !currentText.isBlank()) {
                handleSearch();
            } else {
                lastSearchResult = null;
                selectedEntry = null;
                lastKanjiModeResults = List.of();
                selectedKanjiInfo = null;
                hasKanjiModeSearched = false;
                resultsListView.getItems().clear();
                kanjiResultsListView.getItems().clear();
                updateRelaxedHintVisibility(false);
                showEmptyDetailState();
                updateListPlaceholder(false);
                showLocalizedStatus("dictionary.status.ready", false);
            }
        });
    }

    private void updateResultsListVisibility(SearchMode mode) {
        boolean isKanji = mode == SearchMode.KANJI;
        resultsListView.setVisible(!isKanji);
        resultsListView.setManaged(!isKanji);
        kanjiResultsListView.setVisible(isKanji);
        kanjiResultsListView.setManaged(isKanji);
        if (kanjiFilterBar != null) {
            kanjiFilterBar.setVisible(isKanji);
            kanjiFilterBar.setManaged(isKanji);
        }
        if (!isKanji) {
            if (kanjiDetailStrokeOrderView != null) {
                kanjiDetailStrokeOrderView.stopAnimation();
            }
            if (radicalPickerToggleButton != null) {
                radicalPickerToggleButton.setSelected(false);
            }
            if (radicalPickerHost != null) {
                radicalPickerHost.setVisible(false);
                radicalPickerHost.setManaged(false);
            }
        }
        if (searchOnlineButton != null) {
            searchOnlineButton.setVisible(true);
            searchOnlineButton.setManaged(true);
        }
    }

    private void updateEntrySourceBadge(DictionaryEntry entry) {
        if (detailSourceBadge == null) {
            return;
        }
        boolean isOnlineEntry = entry != null && entry.entryKey() != null && entry.entryKey().startsWith("online:");
        if (lastEntrySource == OnlineLookupSource.ONLINE && isOnlineEntry) {
            detailSourceBadge.setText(localizationManager.get("dictionary.source.online"));
            detailSourceBadge.setVisible(true);
            detailSourceBadge.setManaged(true);
        } else if (isOnlineEntry || lastEntrySource == OnlineLookupSource.CACHED) {
            detailSourceBadge.setText(localizationManager.get("dictionary.source.cached"));
            detailSourceBadge.setVisible(true);
            detailSourceBadge.setManaged(true);
        } else {
            detailSourceBadge.setText("");
            detailSourceBadge.setVisible(false);
            detailSourceBadge.setManaged(false);
        }
    }

    private void configureLevelFilterSelector() {
        populateLevelOptionsForMode(SearchMode.JA, LEVEL_ALL);
        levelFilterComboBox.setConverter(new StringConverter<>() {
            @Override
            public String toString(String levelCode) {
                if (levelCode == null || LEVEL_ALL.equals(levelCode)) {
                    return localizationManager.get("common.all");
                }
                return levelCode;
            }

            @Override
            public String fromString(String string) {
                return null;
            }
        });

        levelFilterComboBox.valueProperty().addListener((obs, oldVal, newVal) -> {
            if (updatingSelectors || newVal == null || Objects.equals(oldVal, newVal)) {
                return;
            }
            if (getSelectedSearchMode() == SearchMode.KANJI) {
                // Ở chế độ Kanji, thay đổi bộ lọc JLPT sẽ tự động duyệt danh sách ngay cả khi ô tìm kiếm trống
                handleSearch();
                return;
            }
            String currentText = searchField.getText();
            if (currentText != null && !currentText.isBlank()) {
                handleSearch();
            }
        });
    }

    private void configureKanjiBrowseFilters() {
        if (kanjiGradeFilterComboBox != null) {
            kanjiGradeFilterComboBox.getItems().setAll(KANJI_GRADES);
            kanjiGradeFilterComboBox.setValue(GRADE_ALL);
            kanjiGradeFilterComboBox.setConverter(new StringConverter<>() {
                @Override
                public String toString(String gradeCode) {
                    if (gradeCode == null || GRADE_ALL.equals(gradeCode)) {
                        return localizationManager.get("dictionary.kanji.filter.gradeAll");
                    }
                    if ("8".equals(gradeCode)) {
                        return localizationManager.get("dictionary.kanji.filter.gradeSecondary");
                    }
                    return localizationManager.get("dictionary.kanji.grade", gradeCode);
                }

                @Override
                public String fromString(String string) {
                    return null;
                }
            });
            kanjiGradeFilterComboBox.valueProperty().addListener((obs, oldVal, newVal) -> {
                if (updatingSelectors || newVal == null || Objects.equals(oldVal, newVal)) {
                    return;
                }
                if (getSelectedSearchMode() == SearchMode.KANJI) {
                    handleSearch();
                }
            });
            MotionHelper.installSmoothDropdown(kanjiGradeFilterComboBox);
        }

        if (kanjiStrokeFilterComboBox != null) {
            kanjiStrokeFilterComboBox.getItems().setAll(KANJI_STROKES);
            kanjiStrokeFilterComboBox.setValue(STROKE_ALL);
            kanjiStrokeFilterComboBox.setConverter(new StringConverter<>() {
                @Override
                public String toString(String strokeCode) {
                    if (strokeCode == null || STROKE_ALL.equals(strokeCode)) {
                        return localizationManager.get("dictionary.kanji.filter.strokesAll");
                    }
                    if (STROKE_20_PLUS.equals(strokeCode)) {
                        return localizationManager.get("dictionary.kanji.filter.strokes20Plus");
                    }
                    return localizationManager.get("dictionary.kanji.strokes", strokeCode);
                }

                @Override
                public String fromString(String string) {
                    return null;
                }
            });
            kanjiStrokeFilterComboBox.valueProperty().addListener((obs, oldVal, newVal) -> {
                if (updatingSelectors || newVal == null || Objects.equals(oldVal, newVal)) {
                    return;
                }
                if (getSelectedSearchMode() == SearchMode.KANJI) {
                    handleSearch();
                }
            });
            MotionHelper.installSmoothDropdown(kanjiStrokeFilterComboBox);
        }

        if (radicalPickerHost != null) {
            kanjiRadicalPickerPane = new KanjiRadicalPickerPane(localizationManager);
            kanjiRadicalPickerPane.setId("kanjiRadicalPickerPane");
            kanjiRadicalPickerPane.setOnSelectionChanged(this::handleRadicalSelectionChanged);
            radicalPickerHost.getChildren().setAll(kanjiRadicalPickerPane);
        }
        updateRadicalPickerToggleText();
    }

    private void resetKanjiBrowseFiltersSilently() {
        boolean previous = updatingSelectors;
        updatingSelectors = true;
        try {
            if (kanjiGradeFilterComboBox != null) {
                kanjiGradeFilterComboBox.setValue(GRADE_ALL);
            }
            if (kanjiStrokeFilterComboBox != null) {
                kanjiStrokeFilterComboBox.setValue(STROKE_ALL);
            }
            selectedRadicalComponents = List.of();
            if (kanjiRadicalPickerPane != null) {
                kanjiRadicalPickerPane.clearSelection(false);
            }
            updateRadicalPickerToggleText();
        } finally {
            updatingSelectors = previous;
        }
    }

    private void populateLevelOptionsForMode(SearchMode mode, String desiredValue) {
        List<String> levels = mode == SearchMode.EN ? EN_LEVELS : JA_LEVELS;
        String valueToSelect = levels.contains(desiredValue) ? desiredValue : LEVEL_ALL;
        boolean previous = updatingSelectors;
        updatingSelectors = true;
        try {
            levelFilterComboBox.getItems().setAll(levels);
            levelFilterComboBox.setValue(valueToSelect);
        } finally {
            updatingSelectors = previous;
        }
    }

    private void configureResultsListView() {
        resultsListView.setCellFactory(listView -> new DictionaryEntryListCell(listView));
        resultsListView.getSelectionModel().selectedItemProperty().addListener((obs, oldEntry, newEntry) -> {
            if (newEntry != null) {
                displayEntryDetails(newEntry);
            }
        });
        updateListPlaceholder(false);
    }

    private void configureKanjiResultsListView() {
        kanjiResultsListView.setCellFactory(listView -> new KanjiInfoListCell(listView));
        kanjiResultsListView.getSelectionModel().selectedItemProperty().addListener((obs, oldKanji, newKanji) -> {
            if (newKanji != null) {
                displayKanjiDetails(newKanji);
            }
        });
    }

    private void bindStaticLocalization() {
        localizationManager.bind(titleLabel, "dictionary.title");
        localizationManager.bind(subtitleLabel, "dictionary.subtitle");
        localizationManager.bind(searchButton, "common.search");
        if (randomWordButton != null) {
            localizationManager.bind(randomWordButton, "dictionary.action.randomWord");
        }
        if (searchOnlineButton != null) {
            localizationManager.bind(searchOnlineButton, "dictionary.action.searchOnline");
        }
        localizationManager.bind(detailEmptyTitleLabel, "dictionary.empty.detailTitle");
        localizationManager.bind(detailEmptyDescriptionLabel, "dictionary.empty.detailDescription");
        localizationManager.bind(speakTermButton, "dictionary.action.listen");
        localizationManager.bind(addToDeckButton, "dictionary.action.addToDeck");
        localizationManager.bind(exampleHeadingLabel, "dictionary.detail.exampleHeading");
        localizationManager.bind(kanjiSectionHeadingLabel, "dictionary.detail.kanjiHeading");
        localizationManager.bind(kanjiSectionHintLabel, "dictionary.detail.kanjiHint");
        localizationManager.bind(relaxedMatchHintLabel, "dictionary.hint.relaxedRomaji");
        localizationManager.bind(queryKanjiHeadingLabel, "dictionary.queryKanji.heading");
        localizationManager.bind(queryKanjiHintLabel, "dictionary.queryKanji.hint");
        localizationManager.bind(openKanjiBoardButton, "dictionary.kanji.openBoard");
        localizationManager.bind(addKanjiToDeckButton, "dictionary.action.addToDeck");
        localizationManager.bind(kanjiDetailOnyomiHeadingLabel, "dictionary.kanji.onyomi");
        localizationManager.bind(kanjiDetailKunyomiHeadingLabel, "dictionary.kanji.kunyomi");
        localizationManager.bind(kanjiDetailRadicalsHeadingLabel, "dictionary.kanji.radicals");
        if (kanjiFilterHeadingLabel != null) {
            localizationManager.bind(kanjiFilterHeadingLabel, "dictionary.kanji.filter.heading");
        }
        if (kanjiExampleWordsHeadingLabel != null) {
            localizationManager.bind(kanjiExampleWordsHeadingLabel, "dictionary.kanji.exampleWords");
        }
        if (kanjiExampleWordsHintLabel != null) {
            localizationManager.bind(kanjiExampleWordsHintLabel, "dictionary.kanji.exampleWordsHint");
        }
        if (toggleEnglishMeaningButton != null) {
            localizationManager.bind(toggleEnglishMeaningButton, "dictionary.action.showEnglish");
        }
        if (toggleKanjiEnglishMeaningButton != null) {
            localizationManager.bind(toggleKanjiEnglishMeaningButton, "dictionary.action.showEnglish");
        }
    }

    private void refreshLocalizedState() {
        SakuraHoverEffectHelper.scheduleScrollPaneMinWidthSync(detailScrollPane, detailHostPane, 380.0);
        SearchMode currentMode = getSelectedSearchMode();
        String currentLevel = getSelectedLevelFilter();
        String currentGrade = getSelectedKanjiGradeFilter();
        String currentStroke = getSelectedKanjiStrokeFilter();
        updatingSelectors = true;
        try {
            if (appSettingsService != null) {
                TargetLanguage activeLang = appSettingsService.getLearningLanguage();
                if (activeLang == TargetLanguage.EN) {
                    languageComboBox.getItems().setAll(SearchMode.EN);
                    languageComboBox.setValue(SearchMode.EN);
                    currentMode = SearchMode.EN;
                } else {
                    languageComboBox.getItems().setAll(SearchMode.JA, SearchMode.KANJI);
                    SearchMode nextMode = currentMode == SearchMode.KANJI ? SearchMode.KANJI : SearchMode.JA;
                    languageComboBox.setValue(nextMode);
                    currentMode = nextMode;
                }
            } else {
                languageComboBox.getItems().setAll(SearchMode.JA, SearchMode.KANJI, SearchMode.EN);
                languageComboBox.setValue(currentMode);
            }
            List<String> levels = currentMode == SearchMode.EN ? EN_LEVELS : JA_LEVELS;
            levelFilterComboBox.getItems().setAll(levels);
            levelFilterComboBox.setValue(levels.contains(currentLevel) ? currentLevel : LEVEL_ALL);
            if (kanjiGradeFilterComboBox != null) {
                kanjiGradeFilterComboBox.getItems().setAll(KANJI_GRADES);
                kanjiGradeFilterComboBox.setValue(KANJI_GRADES.contains(currentGrade) ? currentGrade : GRADE_ALL);
            }
            if (kanjiStrokeFilterComboBox != null) {
                kanjiStrokeFilterComboBox.getItems().setAll(KANJI_STROKES);
                kanjiStrokeFilterComboBox.setValue(KANJI_STROKES.contains(currentStroke) ? currentStroke : STROKE_ALL);
            }
        } finally {
            updatingSelectors = false;
        }

        syncEnglishToggleButtons();
        updateRadicalPickerToggleText();
        updatePromptAndPlaceholder();
        resultsListView.refresh();
        kanjiResultsListView.refresh();
        renderQueryKanjiStrip(lastQueryKanjiMatches);

        if (activeStatusKey != null) {
            renderStatus(localizationManager.get(activeStatusKey, activeStatusArgs), activeStatusError);
        }

        if (currentMode == SearchMode.KANJI && selectedKanjiInfo != null) {
            displayKanjiDetails(selectedKanjiInfo);
        } else if (selectedEntry != null) {
            displayEntryDetails(selectedEntry);
        } else if (selectedKanjiInfo != null && kanjiDetailContentBox.isVisible()) {
            displayKanjiDetails(selectedKanjiInfo);
        }
    }

    private void updatePromptAndPlaceholder() {
        SearchMode mode = getSelectedSearchMode();
        String promptKey = switch (mode) {
            case JA -> "dictionary.search.promptJa";
            case KANJI -> "dictionary.search.promptKanji";
            case EN -> "dictionary.search.promptEn";
        };
        searchField.setPromptText(localizationManager.get(promptKey));
        boolean hasSearched = mode == SearchMode.KANJI ? hasKanjiModeSearched : lastSearchResult != null;
        updateListPlaceholder(hasSearched);
    }

    private void updateListPlaceholder(boolean hasSearched) {
        resultsListView.setPlaceholder(createListPlaceholderNode(
                hasSearched ? "dictionary.empty.noMatchesTitle" : "dictionary.empty.listTitle",
                hasSearched ? "dictionary.empty.noMatchesDescription" : "dictionary.empty.listDescription"
        ));
        if (kanjiResultsListView != null) {
            kanjiResultsListView.setPlaceholder(createListPlaceholderNode(
                    hasSearched ? "dictionary.kanji.empty.noMatchesTitle" : "dictionary.kanji.empty.listTitle",
                    hasSearched ? "dictionary.kanji.empty.noMatchesDescription" : "dictionary.kanji.empty.listDescription"
            ));
        }
    }

    private VBox createListPlaceholderNode(String titleKey, String descriptionKey) {
        VBox placeholder = new VBox(6);
        placeholder.setAlignment(Pos.CENTER);
        placeholder.getStyleClass().add("dictionary-list-placeholder");

        Label title = new Label(localizationManager.get(titleKey));
        title.getStyleClass().add("empty-state-title");
        title.setWrapText(true);
        title.setMinHeight(Region.USE_PREF_SIZE);

        Label desc = new Label(localizationManager.get(descriptionKey));
        desc.getStyleClass().add("empty-state-description");
        desc.setWrapText(true);
        desc.setMinHeight(Region.USE_PREF_SIZE);

        placeholder.getChildren().addAll(title, desc);
        return placeholder;
    }

    private void openAddToDeckDialog(List<Deck> availableDecks, CardEditorDialog.CardPrefillData prefill) {
        Window owner = rootPane.getScene() == null ? null : rootPane.getScene().getWindow();
        Optional<CardEditorDialog.CardFormData> formResult = CardEditorDialog.showForNewCard(
                owner,
                availableDecks,
                prefill,
                () -> createNewDeckOnTheFly(owner),
                localizationManager,
                themeManager
        );
        formResult.ifPresent(this::saveNewCard);
    }

    private Optional<Deck> createNewDeckOnTheFly(Window owner) {
        Optional<DeckEditorDialog.DeckFormData> deckForm = DeckEditorDialog.showAndWait(
                owner,
                null,
                localizationManager,
                themeManager
        );
        if (deckForm.isEmpty()) {
            return Optional.empty();
        }
        DeckEditorDialog.DeckFormData form = deckForm.get();
        try {
            Deck created = deckService.createDeck(
                    form.title(),
                    form.targetLanguage(),
                    form.definitionLanguage(),
                    form.level(),
                    form.description()
            );
            return Optional.of(created);
        } catch (RuntimeException exception) {
            DialogHelper.showError(owner, exception.getMessage(), localizationManager, themeManager);
            return Optional.empty();
        }
    }

    private void saveNewCard(CardEditorDialog.CardFormData form) {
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
                deckTitle -> showLocalizedStatus("dictionary.status.cardSaved", false, form.term(), deckTitle),
                error -> showLocalizedStatus("dictionary.status.saveFailed", true)
        );
    }

    private void speakOffline(String text, TargetLanguage language) {
        if (text == null || text.isBlank()) {
            return;
        }
        long generation = ttsPlaybackGeneration.incrementAndGet();
        backgroundTaskExecutor.runAsync(
                () -> ttsManager.speak(text, language),
                result -> handleTtsResult(generation, result),
                error -> {
                    if (generation == ttsPlaybackGeneration.get()) {
                        showLocalizedStatus("tts.status.playbackFailed", true);
                    }
                }
        );
    }

    private void restoreSearchResultStatus() {
        if (lastSearchResult == null) {
            showLocalizedStatus("dictionary.status.ready", false);
        } else if (lastSearchResult.entries().isEmpty()) {
            showLocalizedStatus("dictionary.status.noResults", false, lastSearchResult.query().rawQuery());
        } else {
            showLocalizedStatus("dictionary.status.resultCount", false, lastSearchResult.entries().size());
        }
    }

    private void setLoading(boolean loading) {
        loadingIndicator.setVisible(loading);
        loadingIndicator.setManaged(loading);
    }

    private void updateRelaxedHintVisibility(boolean visible) {
        relaxedMatchHintLabel.setVisible(visible);
        relaxedMatchHintLabel.setManaged(visible);
    }

    private void showLocalizedStatus(String key, boolean isError, Object... args) {
        activeStatusKey = key;
        activeStatusArgs = args == null ? new Object[0] : args;
        activeStatusError = isError;
        renderStatus(localizationManager.get(key, activeStatusArgs), isError);
    }

    private void renderStatus(String message, boolean isError) {
        resultStatusLabel.setText(message);
        resultStatusLabel.getStyleClass().removeAll("dictionary-status-error");
        if (isError) {
            resultStatusLabel.getStyleClass().add("dictionary-status-error");
        }
    }

    private boolean isVietnameseLocale() {
        return "vi".equalsIgnoreCase(localizationManager.getCurrentLanguage());
    }

    private String resolvePrimaryMeaningsText(DictionaryEntry entry) {
        if (isVietnameseLocale()) {
            String vi = joinMeanings(entry.meaningsVi());
            return vi.isBlank() ? joinMeanings(entry.meaningsEn()) : vi;
        }
        String en = joinMeanings(entry.meaningsEn());
        return en.isBlank() ? localizationManager.get("dictionary.detail.enUnavailableOffline") : en;
    }

    private String formatPartOfSpeech(String pos) {
        String key = "dictionary.pos." + pos.trim().toLowerCase().replace(' ', '_').replace('-', '_');
        String localized = localizationManager.get(key);
        return localized.equals(key) ? pos : localized;
    }

    private static String joinMeanings(List<String> meanings) {
        if (meanings == null || meanings.isEmpty()) {
            return "";
        }
        return String.join("; ", meanings);
    }

    private static String firstNonBlank(String primary, String fallback) {
        if (primary != null && !primary.isBlank()) {
            return primary;
        }
        return fallback == null ? "" : fallback;
    }

    private static TargetLanguage toTargetLanguage(DictionaryLanguage language) {
        return language == DictionaryLanguage.EN ? TargetLanguage.EN : TargetLanguage.JA;
    }

    /**
     * Ô hiển thị tùy chỉnh cho từng mục từ trong danh sách kết quả bên trái.
     */
    private final class DictionaryEntryListCell extends ListCell<DictionaryEntry> {

        private final VBox container = new VBox(4);
        private final HBox topRow = new HBox(8);
        private final Label termLabel = new Label();
        private final Label subLabel = new Label();
        private final Region spacer = new Region();
        private final Label levelBadge = new Label();
        private final Label meaningLabel = new Label();

        private DictionaryEntryListCell(ListView<DictionaryEntry> listView) {
            container.getStyleClass().addAll("dictionary-result-cell", "dictionary-list-card");
            SakuraHoverEffectHelper.installCursorGlow(container);
            // Giới hạn chiều rộng thẻ gọn trong khung ListView để tự xuống dòng và tránh thanh cuộn ngang / đè viền
            container.setMinWidth(0.0);
            container.prefWidthProperty().bind(Bindings.max(0.0, listView.widthProperty().subtract(32)));
            container.maxWidthProperty().bind(Bindings.max(0.0, listView.widthProperty().subtract(32)));

            topRow.setAlignment(Pos.CENTER_LEFT);
            HBox.setHgrow(spacer, Priority.ALWAYS);

            termLabel.getStyleClass().add("dictionary-cell-term");
            termLabel.setMinWidth(Region.USE_PREF_SIZE);
            subLabel.getStyleClass().add("dictionary-cell-reading");
            subLabel.setWrapText(true);
            subLabel.setMinHeight(Region.USE_PREF_SIZE);
            subLabel.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(subLabel, Priority.SOMETIMES);
            levelBadge.getStyleClass().add("dictionary-level-badge");
            levelBadge.setMinWidth(Region.USE_PREF_SIZE);

            meaningLabel.getStyleClass().add("dictionary-cell-meaning");
            meaningLabel.setWrapText(true);
            meaningLabel.setMinHeight(Region.USE_PREF_SIZE);
            meaningLabel.setMaxWidth(Double.MAX_VALUE);

            topRow.getChildren().addAll(termLabel, subLabel, spacer, levelBadge);
            container.getChildren().addAll(topRow, meaningLabel);
        }

        @Override
        protected void updateItem(DictionaryEntry entry, boolean empty) {
            super.updateItem(entry, empty);
            if (empty || entry == null) {
                setText(null);
                setGraphic(null);
                return;
            }

            termLabel.setText(entry.term());
            String secondary = entry.language() == DictionaryLanguage.JA
                    ? (entry.reading().equals(entry.term()) ? "" : entry.reading())
                    : entry.ipa();
            subLabel.setText(secondary);
            subLabel.setVisible(!secondary.isBlank());
            subLabel.setManaged(!secondary.isBlank());

            boolean hasLevel = !entry.level().isBlank();
            levelBadge.setText(hasLevel ? entry.level() : "");
            levelBadge.setVisible(hasLevel);
            levelBadge.setManaged(hasLevel);

            meaningLabel.setText(resolvePrimaryMeaningsText(entry));
            setText(null);
            setGraphic(container);
        }
    }

    /**
     * Ô hiển thị tùy chỉnh cho từng chữ Hán (KanjiInfo) khi tra cứu ở chế độ Chữ Hán (Kanji),
     * tách biệt rõ ràng âm On'yomi (Katakana) và Kun'yomi (Hiragana) bằng nhãn gọn.
     */
    private final class KanjiInfoListCell extends ListCell<KanjiInfo> {

        private final VBox container = new VBox(4);
        private final HBox topRow = new HBox(8);
        private final Label kanjiLabel = new Label();
        private final Label hanVietLabel = new Label();
        private final Region spacer = new Region();
        private final Label levelBadge = new Label();
        private final VBox readingsBox = new VBox(3);
        private final HBox onRow = new HBox(6);
        private final Label onTagLabel = new Label("ON");
        private final Label onValuesLabel = new Label();
        private final HBox kunRow = new HBox(6);
        private final Label kunTagLabel = new Label("KUN");
        private final Label kunValuesLabel = new Label();
        private final Label meaningLabel = new Label();

        private KanjiInfoListCell(ListView<KanjiInfo> listView) {
            container.getStyleClass().addAll("dictionary-result-cell", "dictionary-list-card");
            SakuraHoverEffectHelper.installCursorGlow(container);
            // Giới hạn chiều rộng thẻ chữ Hán gọn trong khung ListView để tự xuống dòng và không sinh thanh cuộn ngang
            container.setMinWidth(0.0);
            container.prefWidthProperty().bind(Bindings.max(0.0, listView.widthProperty().subtract(32)));
            container.maxWidthProperty().bind(Bindings.max(0.0, listView.widthProperty().subtract(32)));

            topRow.setAlignment(Pos.CENTER_LEFT);
            HBox.setHgrow(spacer, Priority.ALWAYS);

            kanjiLabel.getStyleClass().add("dictionary-cell-term");
            kanjiLabel.setMinWidth(Region.USE_PREF_SIZE);
            hanVietLabel.getStyleClass().add("dictionary-hanviet-badge");
            hanVietLabel.setMinWidth(Region.USE_PREF_SIZE);
            levelBadge.getStyleClass().add("dictionary-level-badge");
            levelBadge.setMinWidth(Region.USE_PREF_SIZE);

            onRow.setAlignment(Pos.TOP_LEFT);
            onTagLabel.getStyleClass().add("dictionary-reading-tag-on");
            onTagLabel.setMinWidth(Region.USE_PREF_SIZE);
            onValuesLabel.getStyleClass().add("dictionary-cell-reading");
            onValuesLabel.setWrapText(true);
            onValuesLabel.setMinHeight(Region.USE_PREF_SIZE);
            onValuesLabel.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(onValuesLabel, Priority.ALWAYS);
            onRow.getChildren().addAll(onTagLabel, onValuesLabel);

            kunRow.setAlignment(Pos.TOP_LEFT);
            kunTagLabel.getStyleClass().add("dictionary-reading-tag-kun");
            kunTagLabel.setMinWidth(Region.USE_PREF_SIZE);
            kunValuesLabel.getStyleClass().add("dictionary-cell-reading");
            kunValuesLabel.setWrapText(true);
            kunValuesLabel.setMinHeight(Region.USE_PREF_SIZE);
            kunValuesLabel.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(kunValuesLabel, Priority.ALWAYS);
            kunRow.getChildren().addAll(kunTagLabel, kunValuesLabel);

            readingsBox.getChildren().addAll(onRow, kunRow);

            meaningLabel.getStyleClass().add("dictionary-cell-meaning");
            meaningLabel.setWrapText(true);
            meaningLabel.setMinHeight(Region.USE_PREF_SIZE);
            meaningLabel.setMaxWidth(Double.MAX_VALUE);

            topRow.getChildren().addAll(kanjiLabel, hanVietLabel, spacer, levelBadge);
            container.getChildren().addAll(topRow, readingsBox, meaningLabel);
        }

        @Override
        protected void updateItem(KanjiInfo info, boolean empty) {
            super.updateItem(info, empty);
            if (empty || info == null) {
                setText(null);
                setGraphic(null);
                return;
            }
            boolean viLocale = isVietnameseLocale();
            kanjiLabel.setText(info.kanji());
            String hv = viLocale ? String.join(", ", info.hanViet()) : "";
            hanVietLabel.setText(hv);
            hanVietLabel.setVisible(!hv.isBlank());
            hanVietLabel.setManaged(!hv.isBlank());

            boolean hasLevel = info.jlptLevel() != null;
            levelBadge.setText(hasLevel ? "N" + info.jlptLevel() : "");
            levelBadge.setVisible(hasLevel);
            levelBadge.setManaged(hasLevel);

            String onText = String.join(", ", info.onyomi());
            boolean hasOn = !onText.isBlank();
            onValuesLabel.setText(onText);
            onRow.setVisible(hasOn);
            onRow.setManaged(hasOn);

            String kunText = String.join(", ", info.kunyomi());
            boolean hasKun = !kunText.isBlank();
            kunValuesLabel.setText(kunText);
            kunRow.setVisible(hasKun);
            kunRow.setManaged(hasKun);

            boolean hasReadings = hasOn || hasKun;
            readingsBox.setVisible(hasReadings);
            readingsBox.setManaged(hasReadings);

            String meaning = viLocale
                    ? firstNonBlank(joinMeanings(info.meaningsVi()), joinMeanings(info.meanings()))
                    : joinMeanings(info.meanings());
            meaningLabel.setText(meaning);

            setText(null);
            setGraphic(container);
        }
    }
}
