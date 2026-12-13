package com.senkoje.presentation.controller;

import com.senkoje.application.service.CardService;
import com.senkoje.application.service.DeckService;
import com.senkoje.application.service.DictionaryLookupService;
import com.senkoje.application.service.KanjiLookupService;
import com.senkoje.domain.model.CardExample;
import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.DefinitionLanguage;
import com.senkoje.domain.model.DictionaryEntry;
import com.senkoje.domain.model.DictionaryLanguage;
import com.senkoje.domain.model.DictionarySearchQuery;
import com.senkoje.domain.model.DictionarySearchResult;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.infrastructure.tts.TtsManager;
import com.senkoje.infrastructure.tts.TtsPlaybackResult;
import com.senkoje.presentation.component.TtsSpeedSelector;
import com.senkoje.presentation.i18n.LocalizationManager;
import com.senkoje.presentation.navigation.RefreshableView;
import com.senkoje.presentation.theme.ThemeManager;
import com.senkoje.presentation.util.BackgroundTaskExecutor;
import com.senkoje.presentation.util.DialogHelper;
import com.senkoje.presentation.view.KanjiDetailDialog;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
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
 * Bộ điều khiển màn hình Từ điển ngoại tuyến (Tiếng Nhật JA và Tiếng Anh EN),
 * hỗ trợ tìm kiếm Romaji không cần dấu trường âm, lọc trình độ JLPT/CEFR,
 * mở hộp thoại Kanji viết tay, phát âm TTS ngoại tuyến và thêm nhanh vào bộ thẻ.
 */
public class DictionaryController implements RefreshableView {

    public static final String LEVEL_ALL = "ALL";
    private static final List<String> JA_LEVELS = List.of(LEVEL_ALL, "N5", "N4", "N3", "N2", "N1");
    private static final List<String> EN_LEVELS = List.of(LEVEL_ALL, "A1", "A2", "B1", "B2", "C1", "C2");

    private final DictionaryLookupService dictionaryLookupService;
    private final KanjiLookupService kanjiLookupService;
    private final DeckService deckService;
    private final CardService cardService;
    private final TtsManager ttsManager;
    private final LocalizationManager localizationManager;
    private final ThemeManager themeManager;
    private final BackgroundTaskExecutor backgroundTaskExecutor;

    private final AtomicLong searchSequence = new AtomicLong(0);
    private final AtomicLong ttsPlaybackGeneration = new AtomicLong(0);

    private DictionarySearchResult lastSearchResult;
    private DictionaryEntry selectedEntry;
    private boolean updatingSelectors;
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
    private ComboBox<DictionaryLanguage> languageComboBox;

    @FXML
    private ComboBox<String> levelFilterComboBox;

    @FXML
    private TextField searchField;

    @FXML
    private Button searchButton;

    @FXML
    private Button clearButton;

    @FXML
    private ProgressIndicator loadingIndicator;

    @FXML
    private Label resultStatusLabel;

    @FXML
    private Label relaxedMatchHintLabel;

    @FXML
    private SplitPane mainSplitPane;

    @FXML
    private ListView<DictionaryEntry> resultsListView;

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
    private Label meaningsHeadingLabel;

    @FXML
    private Label primaryMeaningsLabel;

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
        bindStaticLocalization();
        configureTtsSpeedSelector();
        configureLanguageSelector();
        configureLevelFilterSelector();
        configureResultsListView();

        localizationManager.localeProperty().addListener((obs, oldLocale, newLocale) -> refreshLocalizedState());

        updatePromptAndPlaceholder();
        showLocalizedStatus("dictionary.status.ready", false);
        showEmptyDetailState();
    }

    @Override
    public void refresh() {
        refreshLocalizedState();
        if (ttsSpeedSelector != null) {
            ttsSpeedSelector.syncFromSettings();
        }
    }

    private void configureTtsSpeedSelector() {
        if (ttsSpeedHost != null) {
            ttsSpeedSelector = new TtsSpeedSelector(ttsManager, localizationManager, backgroundTaskExecutor);
            ttsSpeedSelector.setId("dictionaryTtsSpeedSelector");
            ttsSpeedHost.getChildren().setAll(ttsSpeedSelector);
        }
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
        if (rawQuery == null || rawQuery.isBlank()) {
            searchSequence.incrementAndGet();
            lastSearchResult = null;
            selectedEntry = null;
            resultsListView.getItems().clear();
            updateRelaxedHintVisibility(false);
            showEmptyDetailState();
            updateListPlaceholder(false);
            showLocalizedStatus("dictionary.status.emptyQuery", false);
            return;
        }

        DictionaryLanguage language = getSelectedLanguage();
        String selectedLevel = getSelectedLevelFilter();
        DictionarySearchQuery query = new DictionarySearchQuery(
                language,
                rawQuery,
                LEVEL_ALL.equals(selectedLevel) ? null : selectedLevel,
                DictionarySearchQuery.DEFAULT_LIMIT
        );

        long requestId = searchSequence.incrementAndGet();
        setLoading(true);
        showLocalizedStatus("dictionary.status.searching", false);

        backgroundTaskExecutor.runAsync(
                () -> dictionaryLookupService.search(query),
                result -> {
                    if (requestId != searchSequence.get()) {
                        return;
                    }
                    setLoading(false);
                    applySearchResult(result);
                },
                error -> {
                    if (requestId != searchSequence.get()) {
                        return;
                    }
                    setLoading(false);
                    updateRelaxedHintVisibility(false);
                    showLocalizedStatus("dictionary.status.searchFailed", true);
                }
        );
    }

    /**
     * Xóa từ khóa tìm kiếm, danh sách kết quả và đưa khung chi tiết về trạng thái ban đầu.
     */
    @FXML
    public void handleClear() {
        searchSequence.incrementAndGet();
        ttsPlaybackGeneration.incrementAndGet();
        searchField.clear();
        lastSearchResult = null;
        selectedEntry = null;
        resultsListView.getItems().clear();
        setLoading(false);
        updateRelaxedHintVisibility(false);
        showEmptyDetailState();
        updateListPlaceholder(false);
        showLocalizedStatus("dictionary.status.ready", false);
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
        String primaryMeaning = resolvePrimaryMeaningsText(selectedEntry);

        List<CardExample> examples = new ArrayList<>();
        if (!selectedEntry.exampleSentence().isBlank()) {
            String translation = isVietnameseLocale()
                    ? firstNonBlank(selectedEntry.exampleMeaningVi(), selectedEntry.exampleMeaningEn())
                    : firstNonBlank(selectedEntry.exampleMeaningEn(), selectedEntry.exampleMeaningVi());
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

    public DictionaryLanguage getSelectedLanguage() {
        DictionaryLanguage selected = languageComboBox.getValue();
        return selected == null ? DictionaryLanguage.JA : selected;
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

    public ListView<DictionaryEntry> getResultsListView() {
        return resultsListView;
    }

    public ComboBox<DictionaryLanguage> getLanguageComboBox() {
        return languageComboBox;
    }

    public ComboBox<String> getLevelFilterComboBox() {
        return levelFilterComboBox;
    }

    public FlowPane getKanjiChipsPane() {
        return kanjiChipsPane;
    }

    private void applySearchResult(DictionarySearchResult result) {
        lastSearchResult = result;
        List<DictionaryEntry> entries = result.entries();
        resultsListView.getItems().setAll(entries);
        updateRelaxedHintVisibility(result.usedRelaxedRomajiMatch());
        updateListPlaceholder(true);

        if (entries.isEmpty()) {
            selectedEntry = null;
            showEmptyDetailState();
            showLocalizedStatus("dictionary.status.noResults", false, result.query().rawQuery());
            return;
        }

        showLocalizedStatus("dictionary.status.resultCount", false, entries.size());
        resultsListView.getSelectionModel().selectFirst();
        displayEntryDetails(entries.getFirst());
    }

    private void displayEntryDetails(DictionaryEntry entry) {
        selectedEntry = entry;
        if (entry == null) {
            showEmptyDetailState();
            return;
        }

        detailEmptyBox.setVisible(false);
        detailEmptyBox.setManaged(false);
        detailContentBox.setVisible(true);
        detailContentBox.setManaged(true);

        detailTermLabel.setText(entry.term());

        // Hiển thị cách đọc / Furigana cho tiếng Nhật hoặc phiên âm IPA cho tiếng Anh
        String readingLine;
        if (entry.language() == DictionaryLanguage.JA) {
            if (!entry.furigana().isBlank() && !entry.furigana().equals(entry.term())) {
                readingLine = entry.reading().isBlank()
                        ? entry.furigana()
                        : entry.reading() + "  (" + entry.furigana() + ")";
            } else {
                readingLine = entry.reading();
            }
        } else {
            readingLine = entry.ipa();
        }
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

        boolean hasHanViet = entry.language() == DictionaryLanguage.JA && !entry.hanViet().isBlank();
        detailHanVietBadge.setText(hasHanViet
                ? localizationManager.get("dictionary.detail.hanVietPrefix", entry.hanViet())
                : "");
        detailHanVietBadge.setVisible(hasHanViet);
        detailHanVietBadge.setManaged(hasHanViet);

        // Hiển thị nghĩa chính theo ngôn ngữ giao diện hiện tại và nghĩa song ngữ phụ
        boolean viLocale = isVietnameseLocale();
        String primaryText = viLocale
                ? joinMeanings(entry.meaningsVi())
                : joinMeanings(entry.meaningsEn());
        String secondaryText = viLocale
                ? joinMeanings(entry.meaningsEn())
                : joinMeanings(entry.meaningsVi());

        meaningsHeadingLabel.setText(localizationManager.get(
                viLocale ? "dictionary.detail.meaningsVi" : "dictionary.detail.meaningsEn"));
        primaryMeaningsLabel.setText(primaryText.isBlank() ? secondaryText : primaryText);

        boolean hasSecondary = !secondaryText.isBlank() && !secondaryText.equals(primaryText);
        secondaryMeaningsHeadingLabel.setText(localizationManager.get(
                viLocale ? "dictionary.detail.meaningsEn" : "dictionary.detail.meaningsVi"));
        secondaryMeaningsLabel.setText(secondaryText);
        secondaryMeaningsHeadingLabel.setVisible(hasSecondary);
        secondaryMeaningsHeadingLabel.setManaged(hasSecondary);
        secondaryMeaningsLabel.setVisible(hasSecondary);
        secondaryMeaningsLabel.setManaged(hasSecondary);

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

            String exMeaning = viLocale
                    ? firstNonBlank(entry.exampleMeaningVi(), entry.exampleMeaningEn())
                    : firstNonBlank(entry.exampleMeaningEn(), entry.exampleMeaningVi());
            exampleMeaningLabel.setText(exMeaning);
            exampleMeaningLabel.setVisible(!exMeaning.isBlank());
            exampleMeaningLabel.setManaged(!exMeaning.isBlank());
        }

        // Dải nút chip chữ Hán có thể nhấp mở KanjiDetailDialog (kèm nét viết tay và bảng trắng)
        populateKanjiChips(entry);
        detailScrollPane.setVvalue(0.0);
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
                        backgroundTaskExecutor
                );
            });
            kanjiChipsPane.getChildren().add(chip);
        }

        kanjiSectionBox.setVisible(true);
        kanjiSectionBox.setManaged(true);
    }

    private void showEmptyDetailState() {
        detailContentBox.setVisible(false);
        detailContentBox.setManaged(false);
        detailEmptyBox.setVisible(true);
        detailEmptyBox.setManaged(true);
    }

    private void configureLanguageSelector() {
        languageComboBox.getItems().setAll(DictionaryLanguage.JA, DictionaryLanguage.EN);
        languageComboBox.setValue(DictionaryLanguage.JA);
        languageComboBox.setConverter(new StringConverter<>() {
            @Override
            public String toString(DictionaryLanguage language) {
                if (language == null) {
                    return "";
                }
                return localizationManager.get("targetLang." + language.name());
            }

            @Override
            public DictionaryLanguage fromString(String string) {
                return null;
            }
        });

        languageComboBox.valueProperty().addListener((obs, oldLang, newLang) -> {
            if (updatingSelectors || newLang == null || newLang == oldLang) {
                return;
            }
            ttsPlaybackGeneration.incrementAndGet();
            populateLevelOptionsForLanguage(newLang, LEVEL_ALL);
            updatePromptAndPlaceholder();
            String currentText = searchField.getText();
            if (currentText != null && !currentText.isBlank()) {
                handleSearch();
            } else {
                lastSearchResult = null;
                selectedEntry = null;
                resultsListView.getItems().clear();
                updateRelaxedHintVisibility(false);
                showEmptyDetailState();
                showLocalizedStatus("dictionary.status.ready", false);
            }
        });
    }

    private void configureLevelFilterSelector() {
        populateLevelOptionsForLanguage(DictionaryLanguage.JA, LEVEL_ALL);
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
            String currentText = searchField.getText();
            if (currentText != null && !currentText.isBlank()) {
                handleSearch();
            }
        });
    }

    private void populateLevelOptionsForLanguage(DictionaryLanguage language, String desiredValue) {
        List<String> levels = language == DictionaryLanguage.JA ? JA_LEVELS : EN_LEVELS;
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
        resultsListView.setCellFactory(listView -> new DictionaryEntryListCell());
        resultsListView.getSelectionModel().selectedItemProperty().addListener((obs, oldEntry, newEntry) -> {
            if (newEntry != null) {
                displayEntryDetails(newEntry);
            }
        });
        updateListPlaceholder(false);
    }

    private void bindStaticLocalization() {
        localizationManager.bind(titleLabel, "dictionary.title");
        localizationManager.bind(subtitleLabel, "dictionary.subtitle");
        localizationManager.bind(searchButton, "common.search");
        localizationManager.bind(clearButton, "dictionary.action.clear");
        localizationManager.bind(detailEmptyTitleLabel, "dictionary.empty.detailTitle");
        localizationManager.bind(detailEmptyDescriptionLabel, "dictionary.empty.detailDescription");
        localizationManager.bind(speakTermButton, "dictionary.action.listen");
        localizationManager.bind(speakExampleButton, "dictionary.action.listenExample");
        localizationManager.bind(addToDeckButton, "dictionary.action.addToDeck");
        localizationManager.bind(exampleHeadingLabel, "dictionary.detail.exampleHeading");
        localizationManager.bind(kanjiSectionHeadingLabel, "dictionary.detail.kanjiHeading");
        localizationManager.bind(kanjiSectionHintLabel, "dictionary.detail.kanjiHint");
        localizationManager.bind(relaxedMatchHintLabel, "dictionary.hint.relaxedRomaji");
    }

    private void refreshLocalizedState() {
        DictionaryLanguage currentLang = getSelectedLanguage();
        String currentLevel = getSelectedLevelFilter();
        updatingSelectors = true;
        try {
            languageComboBox.getItems().setAll(DictionaryLanguage.JA, DictionaryLanguage.EN);
            languageComboBox.setValue(currentLang);
            List<String> levels = currentLang == DictionaryLanguage.JA ? JA_LEVELS : EN_LEVELS;
            levelFilterComboBox.getItems().setAll(levels);
            levelFilterComboBox.setValue(levels.contains(currentLevel) ? currentLevel : LEVEL_ALL);
        } finally {
            updatingSelectors = false;
        }

        updatePromptAndPlaceholder();
        resultsListView.refresh();

        if (activeStatusKey != null) {
            renderStatus(localizationManager.get(activeStatusKey, activeStatusArgs), activeStatusError);
        }

        if (selectedEntry != null) {
            displayEntryDetails(selectedEntry);
        }
    }

    private void updatePromptAndPlaceholder() {
        boolean isJa = getSelectedLanguage() == DictionaryLanguage.JA;
        searchField.setPromptText(localizationManager.get(
                isJa ? "dictionary.search.promptJa" : "dictionary.search.promptEn"));
        updateListPlaceholder(lastSearchResult != null);
    }

    private void updateListPlaceholder(boolean hasSearched) {
        VBox placeholder = new VBox(6);
        placeholder.setAlignment(Pos.CENTER);
        placeholder.getStyleClass().add("dictionary-list-placeholder");

        Label title = new Label(localizationManager.get(
                hasSearched ? "dictionary.empty.noMatchesTitle" : "dictionary.empty.listTitle"));
        title.getStyleClass().add("empty-state-title");
        title.setWrapText(true);
        title.setMinHeight(Region.USE_PREF_SIZE);

        Label desc = new Label(localizationManager.get(
                hasSearched ? "dictionary.empty.noMatchesDescription" : "dictionary.empty.listDescription"));
        desc.getStyleClass().add("empty-state-description");
        desc.setWrapText(true);
        desc.setMinHeight(Region.USE_PREF_SIZE);

        placeholder.getChildren().addAll(title, desc);
        resultsListView.setPlaceholder(placeholder);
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
        List<String> primary = isVietnameseLocale() ? entry.meaningsVi() : entry.meaningsEn();
        List<String> fallback = isVietnameseLocale() ? entry.meaningsEn() : entry.meaningsVi();
        String joined = joinMeanings(primary);
        return joined.isBlank() ? joinMeanings(fallback) : joined;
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

        private DictionaryEntryListCell() {
            container.getStyleClass().add("dictionary-result-cell");
            topRow.setAlignment(Pos.CENTER_LEFT);
            HBox.setHgrow(spacer, Priority.ALWAYS);

            termLabel.getStyleClass().add("dictionary-cell-term");
            termLabel.setMinWidth(Region.USE_PREF_SIZE);
            subLabel.getStyleClass().add("dictionary-cell-reading");
            levelBadge.getStyleClass().add("dictionary-level-badge");
            levelBadge.setMinWidth(Region.USE_PREF_SIZE);

            meaningLabel.getStyleClass().add("dictionary-cell-meaning");
            meaningLabel.setWrapText(true);
            meaningLabel.setMinHeight(Region.USE_PREF_SIZE);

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
}
