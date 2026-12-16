package com.senkoje.presentation.controller;

import com.senkoje.application.service.CardService;
import com.senkoje.application.service.CurriculumLibraryService;
import com.senkoje.application.service.CurriculumLibraryService.CurriculumPackStatus;
import com.senkoje.application.service.CurriculumLibraryService.PackInstallResult;
import com.senkoje.application.service.DeckService;
import com.senkoje.application.service.DictionaryLookupService;
import com.senkoje.application.service.KanjiLookupService;
import com.senkoje.domain.model.CardExample;
import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.CurriculumPack;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.DefinitionLanguage;
import com.senkoje.domain.model.GrammarExample;
import com.senkoje.domain.model.GrammarPoint;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.infrastructure.dictionary.OfflineDictionaryDatasetLoader;
import com.senkoje.infrastructure.tts.TtsManager;
import com.senkoje.infrastructure.tts.TtsPlaybackResult;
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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongConsumer;
import javafx.beans.binding.Bindings;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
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

    private final CurriculumLibraryService curriculumLibraryService;
    private final KanjiLookupService kanjiLookupService;
    private DictionaryLookupService dictionaryLookupService;
    private final DeckService deckService;
    private final CardService cardService;
    private final TtsManager ttsManager;
    private final LocalizationManager localizationManager;
    private final ThemeManager themeManager;
    private final BackgroundTaskExecutor backgroundTaskExecutor;
    private final LongConsumer openStudyHandler;

    private final AtomicLong ttsPlaybackGeneration = new AtomicLong(0);
    private final Set<String> installingPackIds = new LinkedHashSet<>();

    private boolean updatingSelectors;
    private GrammarPoint selectedGrammarPoint;
    private List<CurriculumPackStatus> lastLoadedPacks = List.of();
    private String packStatusKey = "library.packs.status.ready";
    private Object[] packStatusArgs = new Object[0];
    private boolean packStatusError;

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
    private Label packsCountLabel;

    @FXML
    private Label packsStatusLabel;

    @FXML
    private ScrollPane packsScrollPane;

    @FXML
    private VBox packsListContainer;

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
        MotionHelper.installTactileFeedback(addGrammarCardButton);
        SelectableTextHelper.makeSelectable(
                grammarDetailTitleLabel,
                grammarPatternLabel,
                grammarSummaryLabel,
                grammarExplanationLabel,
                grammarUsageLabel
        );
        bindStaticLocalization();
        configureTtsSpeedSelector();
        configureGrammarControls();
        configurePackControls();

        localizationManager.localeProperty().addListener((obs, oldLocale, newLocale) -> refreshLocalizedState());

        loadGrammarPoints();
        loadPacksAsync();
    }

    @Override
    public void refresh() {
        refreshLocalizedState();
        if (ttsSpeedSelector != null) {
            ttsSpeedSelector.syncFromSettings();
        }
        loadPacksAsync();
    }

    private void configureTtsSpeedSelector() {
        if (ttsSpeedHost != null) {
            ttsSpeedSelector = new TtsSpeedSelector(ttsManager, localizationManager, backgroundTaskExecutor);
            ttsSpeedSelector.setId("libraryTtsSpeedSelector");
            ttsSpeedHost.getChildren().setAll(ttsSpeedSelector);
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
     * Kích hoạt cài đặt bất đồng bộ một gói học liệu theo mã gói.
     *
     * @param packId mã gói học liệu cần cài đặt
     */
    public void installPackAsync(String packId) {
        if (packId == null || packId.isBlank() || installingPackIds.contains(packId)) {
            return;
        }
        installingPackIds.add(packId);
        renderPackCards(lastLoadedPacks);

        backgroundTaskExecutor.runAsync(
                () -> curriculumLibraryService.installPack(packId),
                result -> {
                    installingPackIds.remove(packId);
                    handlePackInstallSuccess(result);
                },
                error -> {
                    installingPackIds.remove(packId);
                    showPackStatus("library.packs.status.installFailed", true);
                    renderPackCards(lastLoadedPacks);
                }
        );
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
        loadGrammarPoints();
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
        localizationManager.bind(grammarKanjiHeadingLabel, "library.grammar.heading.kanji");
        localizationManager.bind(grammarKanjiHintLabel, "library.grammar.kanjiHint");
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
            loadGrammarPoints();
        });

        grammarLevelComboBox.valueProperty().addListener((obs, oldVal, newVal) -> {
            if (!updatingSelectors) {
                loadGrammarPoints();
            }
        });

        grammarSearchField.textProperty().addListener((obs, oldText, newText) -> {
            if (!updatingSelectors) {
                loadGrammarPoints();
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
                cellBox.prefWidthProperty().bind(listView.widthProperty().subtract(24));
                cellBox.maxWidthProperty().bind(listView.widthProperty().subtract(24));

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
                displayGrammarDetail(newItem);
            }
        });

        updateGrammarSearchPrompt();
        updateGrammarListPlaceholder();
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

        showPackStatus("library.packs.status.ready", false);
    }

    private void loadGrammarPoints() {
        TargetLanguage language = grammarLanguageComboBox.getValue();
        String level = grammarLevelComboBox.getValue();
        String levelFilter = (level == null || LEVEL_ALL.equals(level)) ? null : level;
        String query = grammarSearchField.getText();

        List<GrammarPoint> points = curriculumLibraryService.listGrammarPoints(language, levelFilter, query);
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
    }

    private void loadPacksAsync() {
        String langCode = packLanguageComboBox.getValue();
        TargetLanguage language = (langCode == null || LANG_ALL.equals(langCode))
                ? null
                : TargetLanguage.fromCode(langCode);
        String level = packLevelComboBox.getValue();
        String levelFilter = (level == null || LEVEL_ALL.equals(level)) ? null : level;

        backgroundTaskExecutor.runAsync(
                () -> curriculumLibraryService.listCurriculumPacks(language, levelFilter),
                packs -> {
                    lastLoadedPacks = packs;
                    renderPackCards(packs);
                },
                error -> showPackStatus("library.packs.status.installFailed", true)
        );
    }

    private void displayGrammarDetail(GrammarPoint point) {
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

        grammarDetailScrollPane.setVvalue(0.0);
        MotionHelper.animateContentSwap(grammarDetailContentBox);
    }

    private void showEmptyGrammarDetail() {
        grammarDetailEmptyBox.setVisible(true);
        grammarDetailEmptyBox.setManaged(true);
        grammarDetailContentBox.setVisible(false);
        grammarDetailContentBox.setManaged(false);
    }

    private void renderPackCards(List<CurriculumPackStatus> packs) {
        packsListContainer.getChildren().clear();
        long installedCount = packs.stream().filter(CurriculumPackStatus::installed).count();
        packsCountLabel.setText(localizationManager.get("library.packs.count", packs.size(), installedCount));

        if (packs.isEmpty()) {
            VBox emptyBox = new VBox(6);
            emptyBox.setAlignment(Pos.CENTER);
            emptyBox.getStyleClass().add("dictionary-list-placeholder");

            Label title = new Label(localizationManager.get("library.packs.emptyTitle"));
            title.getStyleClass().add("empty-state-title");
            title.setWrapText(true);
            title.setMinHeight(Region.USE_PREF_SIZE);

            Label desc = new Label(localizationManager.get("library.packs.emptyDescription"));
            desc.getStyleClass().add("empty-state-description");
            desc.setWrapText(true);
            desc.setMinHeight(Region.USE_PREF_SIZE);

            emptyBox.getChildren().addAll(title, desc);
            packsListContainer.getChildren().add(emptyBox);
            return;
        }

        boolean useEnglish = isEnglishUi();
        for (CurriculumPackStatus status : packs) {
            CurriculumPack pack = status.pack();
            HBox card = new HBox(16);
            card.setAlignment(Pos.CENTER_LEFT);
            card.getStyleClass().add("library-pack-card");
            SakuraHoverEffectHelper.installCursorGlow(card);

            VBox infoBox = new VBox(6);
            HBox.setHgrow(infoBox, Priority.ALWAYS);

            Label title = new Label(useEnglish ? pack.titleEn() : pack.titleVi());
            title.getStyleClass().add("library-pack-title");
            title.setWrapText(true);
            title.setMinHeight(Region.USE_PREF_SIZE);

            FlowPane badgesRow = new FlowPane(8, 6);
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

            Label description = new Label(useEnglish ? pack.descriptionEn() : pack.descriptionVi());
            description.getStyleClass().add("library-pack-description");
            description.setWrapText(true);
            description.setMinHeight(Region.USE_PREF_SIZE);

            infoBox.getChildren().addAll(title, badgesRow, description);

            VBox actionBox = new VBox(6);
            actionBox.setAlignment(Pos.CENTER_RIGHT);
            boolean isInstalling = installingPackIds.contains(pack.packId());

            if (status.installed()) {
                Button openStudyBtn = new Button(localizationManager.get("library.packs.action.openStudy"));
                openStudyBtn.getStyleClass().add("primary-button");
                openStudyBtn.setMinWidth(Region.USE_PREF_SIZE);
                openStudyBtn.setDisable(openStudyHandler == null || status.installedDeckId() == null);
                openStudyBtn.setOnAction(event -> {
                    if (openStudyHandler != null && status.installedDeckId() != null) {
                        openStudyHandler.accept(status.installedDeckId());
                    }
                });
                actionBox.getChildren().add(openStudyBtn);
            } else {
                Button installBtn = new Button(localizationManager.get(
                        isInstalling ? "library.packs.action.installing" : "library.packs.action.install"));
                installBtn.getStyleClass().add("primary-button");
                installBtn.setMinWidth(Region.USE_PREF_SIZE);
                installBtn.setDisable(isInstalling);
                installBtn.setOnAction(event -> installPackAsync(pack.packId()));
                actionBox.getChildren().add(installBtn);
            }

            card.getChildren().addAll(infoBox, actionBox);
            packsListContainer.getChildren().add(card);
        }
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
                dictionaryLookupService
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
        updatingSelectors = true;
        try {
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
        } finally {
            updatingSelectors = false;
        }

        updateGrammarSearchPrompt();
        updateGrammarListPlaceholder();
        grammarCountLabel.setText(localizationManager.get("library.grammar.count", grammarListView.getItems().size()));
        grammarListView.refresh();
        if (selectedGrammarPoint != null) {
            displayGrammarDetail(selectedGrammarPoint);
        }

        showPackStatus(packStatusKey, packStatusError, packStatusArgs);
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

    private boolean isEnglishUi() {
        Locale locale = localizationManager.getLocale();
        return locale != null && "en".equalsIgnoreCase(locale.getLanguage());
    }
}
