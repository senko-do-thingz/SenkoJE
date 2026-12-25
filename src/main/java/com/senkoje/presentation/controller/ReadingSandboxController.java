package com.senkoje.presentation.controller;

import com.senkoje.application.service.AppSettingsService;
import com.senkoje.application.service.CardService;
import com.senkoje.application.service.DeckService;
import com.senkoje.application.service.DictionaryLookupService;
import com.senkoje.application.service.KanjiLookupService;
import com.senkoje.application.service.RadicalService;
import com.senkoje.domain.model.CardExample;
import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.infrastructure.nlp.EnglishReadingDocument;
import com.senkoje.infrastructure.nlp.EnglishSentence;
import com.senkoje.infrastructure.nlp.EnglishTextTokenizer;
import com.senkoje.infrastructure.nlp.EnglishToken;
import com.senkoje.infrastructure.nlp.FuriganaSegment;
import com.senkoje.infrastructure.nlp.FuriganaSegmentBuilder;
import com.senkoje.infrastructure.nlp.JapaneseToken;
import com.senkoje.infrastructure.nlp.JapaneseTokenizerService;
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
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import javafx.util.StringConverter;

/**
 * Bộ điều khiển màn hình Không gian thực hành đọc (Reading Sandbox):
 * hỗ trợ phân tích tiếng Nhật ngoại tuyến bằng Kuromoji (tải lười trên luồng nền), hiển thị và chỉnh sửa Furigana,
 * tách câu và từ tiếng Anh ngoại tuyến, phát âm TTS tùy chọn và quy trình thêm từ vựng vào bộ thẻ.
 */
public class ReadingSandboxController implements RefreshableView {

    private final JapaneseTokenizerService japaneseTokenizerService;
    private final FuriganaSegmentBuilder furiganaSegmentBuilder;
    private final EnglishTextTokenizer englishTextTokenizer;
    private final DeckService deckService;
    private final CardService cardService;
    private final TtsManager ttsManager;
    private final KanjiLookupService kanjiLookupService;
    private DictionaryLookupService dictionaryLookupService;
    private RadicalService radicalService;
    private AppSettingsService appSettingsService;
    private final LocalizationManager localizationManager;
    private final ThemeManager themeManager;
    private final BackgroundTaskExecutor backgroundTaskExecutor;

    private final FuriganaView furiganaView = new FuriganaView();
    private final AtomicLong analysisSequence = new AtomicLong(0);
    private final AtomicLong ttsPlaybackGeneration = new AtomicLong(0);

    private boolean updatingLanguageSelector = false;
    private TargetLanguage lastAppliedLearningLanguage;
    private String lastAnalyzedText = "";
    private List<FuriganaSegment> currentJapaneseSegments = List.of();
    private int selectedJapaneseIndex = -1;
    private FuriganaSegment selectedJapaneseSegment;

    private EnglishReadingDocument currentEnglishDocument;
    private EnglishToken selectedEnglishToken;
    private Label selectedEnglishTokenNode;

    private String activeStatusKey;
    private Object[] activeStatusArgs = new Object[0];
    private boolean activeStatusError;
    private String persistentStatusKey;
    private Object[] persistentStatusArgs = new Object[0];

    @FXML
    private VBox rootPane;

    @FXML
    private Label titleLabel;

    @FXML
    private Label subtitleLabel;

    @FXML
    private Label languageLabel;

    @FXML
    private ComboBox<TargetLanguage> languageComboBox;

    @FXML
    private CheckBox showFuriganaCheckBox;

    @FXML
    private Button analyzeButton;

    @FXML
    private Button speakTextButton;

    @FXML
    private HBox ttsSpeedHost;

    private TtsSpeedSelector ttsSpeedSelector;

    @FXML
    private Button clearButton;

    @FXML
    private HBox loadingBox;

    @FXML
    private Label loadingLabel;

    @FXML
    private Label statusLabel;

    @FXML
    private Label inputSectionLabel;

    @FXML
    private TextArea inputTextArea;

    @FXML
    private Label outputSectionLabel;

    @FXML
    private Label outputStatsLabel;

    @FXML
    private ScrollPane outputScrollPane;

    @FXML
    private StackPane outputContentStack;

    @FXML
    private VBox outputEmptyState;

    @FXML
    private Label outputEmptyTitleLabel;

    @FXML
    private Label outputEmptyDescriptionLabel;

    @FXML
    private VBox japaneseOutputContainer;

    @FXML
    private VBox englishOutputContainer;

    @FXML
    private Label inspectorTitleLabel;

    @FXML
    private VBox inspectorEmptyState;

    @FXML
    private Label inspectorEmptyTitleLabel;

    @FXML
    private Label inspectorEmptyDescriptionLabel;

    @FXML
    private VBox inspectorDetailBox;

    @FXML
    private Label inspectorSurfaceLabel;

    @FXML
    private Label inspectorPosBadge;

    @FXML
    private Label surfaceKeyLabel;

    @FXML
    private Label surfaceValueLabel;

    @FXML
    private Label baseFormKeyLabel;

    @FXML
    private Label baseFormValueLabel;

    @FXML
    private Label hiraganaKeyLabel;

    @FXML
    private Label hiraganaValueLabel;

    @FXML
    private Label katakanaKeyLabel;

    @FXML
    private Label katakanaValueLabel;

    @FXML
    private Label posKeyLabel;

    @FXML
    private Label posValueLabel;

    @FXML
    private VBox furiganaEditBox;

    @FXML
    private Label editReadingLabel;

    @FXML
    private TextField customReadingField;

    @FXML
    private Button applyReadingButton;

    @FXML
    private Button resetReadingButton;

    @FXML
    private Label furiganaPreviewKeyLabel;

    @FXML
    private Label furiganaPreviewValueLabel;

    @FXML
    private Label contextSentenceHeadingLabel;

    @FXML
    private Label contextSentenceValueLabel;

    @FXML
    private Label nlpBoundaryLabel;

    @FXML
    private Button speakTokenButton;

    @FXML
    private VBox inspectorKanjiContainer;

    @FXML
    private Button addToDeckButton;

    /**
     * Khởi tạo bộ điều khiển Không gian thực hành đọc với đầy đủ dịch vụ NLP, thẻ, bộ thẻ và TTS.
     */
    public ReadingSandboxController(
            JapaneseTokenizerService japaneseTokenizerService,
            FuriganaSegmentBuilder furiganaSegmentBuilder,
            EnglishTextTokenizer englishTextTokenizer,
            DeckService deckService,
            CardService cardService,
            TtsManager ttsManager,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor
    ) {
        this(
                japaneseTokenizerService,
                furiganaSegmentBuilder,
                englishTextTokenizer,
                deckService,
                cardService,
                ttsManager,
                null,
                localizationManager,
                themeManager,
                backgroundTaskExecutor
        );
    }

    /**
     * Khởi tạo bộ điều khiển Không gian thực hành đọc kèm dịch vụ tra cứu chữ Hán Kanji.
     */
    public ReadingSandboxController(
            JapaneseTokenizerService japaneseTokenizerService,
            FuriganaSegmentBuilder furiganaSegmentBuilder,
            EnglishTextTokenizer englishTextTokenizer,
            DeckService deckService,
            CardService cardService,
            TtsManager ttsManager,
            KanjiLookupService kanjiLookupService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor
    ) {
        this.japaneseTokenizerService = Objects.requireNonNull(
                japaneseTokenizerService, "japaneseTokenizerService must not be null");
        this.furiganaSegmentBuilder = Objects.requireNonNull(
                furiganaSegmentBuilder, "furiganaSegmentBuilder must not be null");
        this.englishTextTokenizer = Objects.requireNonNull(
                englishTextTokenizer, "englishTextTokenizer must not be null");
        this.deckService = Objects.requireNonNull(deckService, "deckService must not be null");
        this.cardService = Objects.requireNonNull(cardService, "cardService must not be null");
        this.ttsManager = Objects.requireNonNull(ttsManager, "ttsManager must not be null");
        this.kanjiLookupService = kanjiLookupService;
        this.localizationManager = Objects.requireNonNull(
                localizationManager, "localizationManager must not be null");
        this.themeManager = Objects.requireNonNull(themeManager, "themeManager must not be null");
        this.backgroundTaskExecutor = Objects.requireNonNull(
                backgroundTaskExecutor, "backgroundTaskExecutor must not be null");
    }

    @FXML
    private void initialize() {
        analyzeButton.setGraphic(VectorIconHelper.createIcon(Icon.SPARKLES, 15.0, "vector-icon-white"));
        speakTextButton.setGraphic(VectorIconHelper.createIcon(Icon.SPEAKER, 15.0));
        clearButton.setGraphic(VectorIconHelper.createIcon(Icon.CLEAR, 14.0));
        speakTokenButton.setGraphic(VectorIconHelper.createIcon(Icon.SPEAKER, 15.0));
        addToDeckButton.setGraphic(VectorIconHelper.createIcon(Icon.PLUS, 15.0, "vector-icon-white"));
        MotionHelper.installTactileFeedback(analyzeButton);
        MotionHelper.installTactileFeedback(addToDeckButton);
        SelectableTextHelper.makeSelectable(
                inspectorSurfaceLabel,
                surfaceValueLabel,
                baseFormValueLabel,
                hiraganaValueLabel,
                katakanaValueLabel,
                posValueLabel,
                furiganaPreviewValueLabel,
                contextSentenceValueLabel
        );
        bindStaticLocalization();
        configureTtsSpeedSelector();
        configureLanguageSelector();
        configureFuriganaComponent();

        localizationManager.localeProperty().addListener((obs, oldLocale, newLocale) -> refreshLocalizedState());
        applyActiveLearningLanguage();
        updateLanguageDependentControls();
    }

    @Override
    public void refresh() {
        applyActiveLearningLanguage();
        refreshLocalizedState();
        if (ttsSpeedSelector != null) {
            ttsSpeedSelector.syncFromSettings();
        }
    }

    private void configureTtsSpeedSelector() {
        if (ttsSpeedHost != null) {
            ttsSpeedSelector = new TtsSpeedSelector(ttsManager, localizationManager, backgroundTaskExecutor);
            ttsSpeedSelector.setId("readingTtsSpeedSelector");
            ttsSpeedHost.getChildren().setAll(ttsSpeedSelector);
        }
    }

    /**
     * Chạy phân tích văn bản hiện có trong ô nhập trên luồng nền (không bao giờ chạy Kuromoji trên FX Thread).
     */
    @FXML
    public void handleAnalyze() {
        String text = inputTextArea.getText();
        TargetLanguage language = getSelectedLanguage();
        if (text == null || text.isBlank()) {
            showLocalizedStatus(
                    language == TargetLanguage.JA ? "reading.status.emptyInput.ja" : "reading.status.emptyInput.en",
                    false
            );
            return;
        }
        long requestId = analysisSequence.incrementAndGet();
        boolean firstKuromojiLoad = language == TargetLanguage.JA && !japaneseTokenizerService.isLoaded();

        setLoadingState(true, localizationManager.get(
                firstKuromojiLoad ? "reading.status.loadingDictionary" : "reading.status.analyzing"));
        hideStatus();

        if (language == TargetLanguage.JA) {
            backgroundTaskExecutor.runAsync(
                    () -> {
                        List<JapaneseToken> tokens = japaneseTokenizerService.tokenize(text);
                        return furiganaSegmentBuilder.buildSegments(tokens);
                    },
                    segments -> {
                        if (requestId != analysisSequence.get()) {
                            return;
                        }
                        setLoadingState(false, "");
                        displayJapaneseResult(text, segments);
                    },
                    error -> {
                        if (requestId != analysisSequence.get()) {
                            return;
                        }
                        setLoadingState(false, "");
                        showLocalizedStatus("reading.status.analysisFailed", true);
                    }
            );
        } else {
            backgroundTaskExecutor.runAsync(
                    () -> englishTextTokenizer.analyze(text),
                    document -> {
                        if (requestId != analysisSequence.get()) {
                            return;
                        }
                        setLoadingState(false, "");
                        displayEnglishResult(text, document);
                    },
                    error -> {
                        if (requestId != analysisSequence.get()) {
                            return;
                        }
                        setLoadingState(false, "");
                        showLocalizedStatus("reading.status.analysisFailed", true);
                    }
            );
        }
    }

    /**
     * Xóa toàn bộ văn bản nhập, kết quả phân tích và bảng kiểm tra token.
     */
    @FXML
    public void handleClear() {
        analysisSequence.incrementAndGet();
        ttsPlaybackGeneration.incrementAndGet();
        inputTextArea.clear();
        clearAnalysisOutput();
        clearPersistentStatus();
        hideStatus();
    }

    /**
     * Phát âm đoạn văn bản đang bôi đen hoặc toàn bộ văn bản trong ô nhập thông qua TtsManager trên luồng nền.
     */
    @FXML
    public void handleSpeakText() {
        String selected = inputTextArea.getSelectedText();
        String textToSpeak = (selected != null && !selected.isBlank()) ? selected : inputTextArea.getText();
        speakOffline(textToSpeak, getSelectedLanguage());
    }

    /**
     * Phát âm từ vựng đang được chọn trong bảng kiểm tra token.
     */
    @FXML
    public void handleSpeakSelectedToken() {
        if (getSelectedLanguage() == TargetLanguage.JA && selectedJapaneseSegment != null) {
            String spoken = selectedJapaneseSegment.surface();
            speakOffline(spoken, TargetLanguage.JA);
        } else if (getSelectedLanguage() == TargetLanguage.EN && selectedEnglishToken != null) {
            speakOffline(selectedEnglishToken.text(), TargetLanguage.EN);
        }
    }

    /**
     * Áp dụng cách đọc Furigana do người dùng chỉnh sửa cho token tiếng Nhật đang chọn.
     */
    @FXML
    public void handleApplyCustomReading() {
        if (selectedJapaneseSegment == null || selectedJapaneseIndex < 0) {
            return;
        }
        String customReading = customReadingField.getText();
        FuriganaSegment updated = furiganaSegmentBuilder.withCustomReading(selectedJapaneseSegment, customReading);
        furiganaView.updateSegment(selectedJapaneseIndex, updated);
        currentJapaneseSegments = furiganaView.getSegments();
        selectedJapaneseSegment = updated;
        populateJapaneseInspector(updated);

        String displayReading = updated.effectiveReading() == null
                ? localizationManager.get("common.none")
                : updated.effectiveReading();
        showPersistentLocalizedStatus("reading.status.readingUpdated", updated.surface(), displayReading);
    }

    /**
     * Khôi phục cách đọc gốc từ Kuromoji cho token tiếng Nhật đang chọn.
     */
    @FXML
    public void handleResetReading() {
        if (selectedJapaneseSegment == null || selectedJapaneseIndex < 0 || selectedJapaneseSegment.token() == null) {
            return;
        }
        FuriganaSegment restored = furiganaSegmentBuilder.buildSegment(selectedJapaneseSegment.token());
        furiganaView.updateSegment(selectedJapaneseIndex, restored);
        currentJapaneseSegments = furiganaView.getSegments();
        selectedJapaneseSegment = restored;
        populateJapaneseInspector(restored);
        showPersistentLocalizedStatus("reading.status.readingReset", restored.surface());
    }

    /**
     * Mở hộp thoại Thêm vào bộ thẻ (tái sử dụng CardEditorDialog và DeckEditorDialog)
     * với dữ liệu điền sẵn gồm thuật ngữ, cách đọc, Furigana, từ loại và câu ví dụ ngữ cảnh.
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
                error -> showRawStatus(error.getMessage(), true)
        );
    }

    /**
     * Tạo bản ghi dữ liệu điền sẵn cho hộp thoại Thêm vào bộ thẻ từ token đang chọn (phục vụ cả UI và kiểm thử).
     *
     * @return dữ liệu điền sẵn hoặc null nếu chưa chọn token
     */
    public CardEditorDialog.CardPrefillData buildAddToDeckPrefill() {
        TargetLanguage language = getSelectedLanguage();
        if (language == TargetLanguage.JA && selectedJapaneseSegment != null) {
            JapaneseToken token = selectedJapaneseSegment.token();
            String term = token != null && token.baseForm() != null && !token.baseForm().isBlank()
                    ? token.baseForm()
                    : selectedJapaneseSegment.surface();
            String reading = selectedJapaneseSegment.effectiveReading();
            // Nếu dạng nguyên thể khác dạng bề mặt (động từ chia thể), ưu tiên cách đọc chỉnh sửa nếu có
            String furiganaNotation = selectedJapaneseSegment.hasFurigana()
                    ? selectedJapaneseSegment.toBracketNotation()
                    : null;
            String partOfSpeech = token == null ? null : token.partOfSpeech();
            String contextSentence = token == null
                    ? ""
                    : japaneseTokenizerService.extractContextSentence(
                            lastAnalyzedText, token.startOffset(), token.endOffset());

            List<CardExample> examples = contextSentence.isBlank()
                    ? List.of()
                    : List.of(new CardExample(null, null, contextSentence, null, null, 0));

            return new CardEditorDialog.CardPrefillData(
                    TargetLanguage.JA,
                    CardType.VOCABULARY,
                    term,
                    reading,
                    "",
                    partOfSpeech,
                    furiganaNotation,
                    examples
            );
        }

        if (language == TargetLanguage.EN && selectedEnglishToken != null && currentEnglishDocument != null) {
            String term = selectedEnglishToken.normalizedWord() != null
                    ? selectedEnglishToken.normalizedWord()
                    : selectedEnglishToken.text();
            String contextSentence = currentEnglishDocument.getSentenceText(selectedEnglishToken.sentenceIndex());
            List<CardExample> examples = contextSentence.isBlank()
                    ? List.of()
                    : List.of(new CardExample(null, null, contextSentence, null, null, 0));

            return new CardEditorDialog.CardPrefillData(
                    TargetLanguage.EN,
                    CardType.VOCABULARY,
                    term,
                    null,
                    "",
                    null,
                    null,
                    examples
            );
        }
        return null;
    }

    /**
     * Trả về thành phần FuriganaView hiện tại để hỗ trợ kiểm thử và chụp ảnh giao diện.
     *
     * @return thành phần FuriganaView
     */
    public FuriganaView getFuriganaView() {
        return furiganaView;
    }

    /**
     * Lấy ngôn ngữ đọc đang được chọn trên thanh công cụ.
     *
     * @return ngôn ngữ đích (JA hoặc EN)
     */
    public TargetLanguage getSelectedLanguage() {
        TargetLanguage selected = languageComboBox.getValue();
        return selected == null ? TargetLanguage.JA : selected;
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
        formResult.ifPresent(form -> saveNewCard(form));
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
                deckTitle -> showPersistentLocalizedStatus("reading.status.cardSaved", form.term(), deckTitle),
                error -> showRawStatus(error.getMessage(), true)
        );
    }

    private void displayJapaneseResult(String sourceText, List<FuriganaSegment> segments) {
        lastAnalyzedText = sourceText;
        currentJapaneseSegments = segments;
        currentEnglishDocument = null;
        selectedJapaneseIndex = -1;
        selectedJapaneseSegment = null;
        selectedEnglishToken = null;
        selectedEnglishTokenNode = null;

        furiganaView.setSegments(segments);
        showOutputMode(true, false);

        long wordCount = segments.stream().filter(FuriganaSegment::isInspectable).count();
        outputStatsLabel.setText(localizationManager.get("reading.output.statsJa", wordCount));
        outputStatsLabel.setVisible(true);
        outputStatsLabel.setManaged(true);

        resetInspectorToEmpty();
        showPersistentLocalizedStatus("reading.status.readyJa", wordCount);
    }

    private void displayEnglishResult(String sourceText, EnglishReadingDocument document) {
        lastAnalyzedText = sourceText;
        currentEnglishDocument = document;
        currentJapaneseSegments = List.of();
        selectedJapaneseIndex = -1;
        selectedJapaneseSegment = null;
        selectedEnglishToken = null;
        selectedEnglishTokenNode = null;

        englishOutputContainer.getChildren().clear();
        for (EnglishSentence sentence : document.sentences()) {
            VBox sentenceCard = new VBox(6);
            sentenceCard.getStyleClass().add("reading-en-sentence");

            Label sentenceHeader = new Label();
            // Ràng buộc động tiêu đề từng câu tiếng Anh để tự cập nhật ngay khi đổi ngôn ngữ giao diện
            localizationManager.bind(sentenceHeader, "reading.inspector.sentenceLabel", sentence.index() + 1);
            sentenceHeader.getStyleClass().add("reading-en-sentence-header");

            FlowPane tokenFlow = new FlowPane();
            tokenFlow.setHgap(2);
            tokenFlow.setVgap(4);
            tokenFlow.setAlignment(Pos.CENTER_LEFT);

            for (EnglishToken token : sentence.tokens()) {
                if (token.text().isBlank()) {
                    continue;
                }
                Label tokenLabel = new Label(token.text());
                if (token.word()) {
                    tokenLabel.getStyleClass().add("reading-en-token");
                    SakuraHoverEffectHelper.installCursorGlow(tokenLabel);
                    tokenLabel.setCursor(Cursor.HAND);
                    tokenLabel.setOnMouseClicked(event -> selectEnglishToken(token, tokenLabel));
                } else {
                    tokenLabel.getStyleClass().add("reading-en-punctuation");
                }
                tokenFlow.getChildren().add(tokenLabel);
            }

            sentenceCard.getChildren().addAll(sentenceHeader, tokenFlow);
            englishOutputContainer.getChildren().add(sentenceCard);
        }

        showOutputMode(false, true);

        long wordCount = document.tokens().stream().filter(EnglishToken::word).count();
        outputStatsLabel.setText(localizationManager.get(
                "reading.output.statsEn", document.sentences().size(), wordCount));
        outputStatsLabel.setVisible(true);
        outputStatsLabel.setManaged(true);

        resetInspectorToEmpty();
        showPersistentLocalizedStatus("reading.status.readyEn", document.sentences().size(), wordCount);
    }

    private void onJapaneseSegmentSelected(int index, FuriganaSegment segment) {
        selectedJapaneseIndex = index;
        selectedJapaneseSegment = segment;
        selectedEnglishToken = null;
        selectedEnglishTokenNode = null;
        populateJapaneseInspector(segment);
    }

    private void selectEnglishToken(EnglishToken token, Label tokenNode) {
        if (selectedEnglishTokenNode != null) {
            selectedEnglishTokenNode.getStyleClass().remove("reading-en-token-selected");
        }
        selectedEnglishToken = token;
        selectedEnglishTokenNode = tokenNode;
        if (!tokenNode.getStyleClass().contains("reading-en-token-selected")) {
            tokenNode.getStyleClass().add("reading-en-token-selected");
        }
        populateEnglishInspector(token);
    }

    private void populateJapaneseInspector(FuriganaSegment segment) {
        JapaneseToken token = segment.token();
        inspectorEmptyState.setVisible(false);
        inspectorEmptyState.setManaged(false);
        inspectorDetailBox.setVisible(true);
        inspectorDetailBox.setManaged(true);

        inspectorSurfaceLabel.setText(segment.surface());
        String pos1 = token == null || token.partOfSpeechLevel1().isBlank()
                ? localizationManager.get("common.unknown")
                : token.partOfSpeechLevel1();
        inspectorPosBadge.setText(pos1);
        inspectorPosBadge.setVisible(true);
        inspectorPosBadge.setManaged(true);

        surfaceValueLabel.setText(segment.surface());
        baseFormKeyLabel.setText(localizationManager.get("reading.inspector.baseForm"));
        baseFormValueLabel.setText(token == null ? segment.surface() : token.baseForm());

        setRowVisible(hiraganaKeyLabel, hiraganaValueLabel, true);
        setRowVisible(katakanaKeyLabel, katakanaValueLabel, true);
        setRowVisible(posKeyLabel, posValueLabel, true);

        String none = localizationManager.get("common.none");
        hiraganaValueLabel.setText(segment.effectiveReading() == null ? none : segment.effectiveReading());
        katakanaValueLabel.setText(token == null || token.readingKatakana() == null ? none : token.readingKatakana());
        posValueLabel.setText(token == null || token.partOfSpeech().isBlank() ? none : token.partOfSpeech());

        // Hiển thị dải chip chữ Hán có thể nhấp để mở hộp thoại tra cứu chi tiết Kanji
        updateInspectorKanjiChips(segment.surface());

        // Cho phép người dùng chỉnh sửa cách đọc Furigana đối với từ có chữ Hán
        boolean canEditFurigana = token != null && token.hasKanji();
        furiganaEditBox.setVisible(canEditFurigana);
        furiganaEditBox.setManaged(canEditFurigana);
        if (canEditFurigana) {
            customReadingField.setText(segment.effectiveReading() == null ? "" : segment.effectiveReading());
            furiganaPreviewValueLabel.setText(segment.toBracketNotation());
        }

        String contextSentence = token == null
                ? ""
                : japaneseTokenizerService.extractContextSentence(
                        lastAnalyzedText, token.startOffset(), token.endOffset());
        contextSentenceValueLabel.setText(contextSentence.isBlank() ? none : contextSentence);
        nlpBoundaryLabel.setText(localizationManager.get("reading.notice.jaBoundary"));
    }

    private void populateEnglishInspector(EnglishToken token) {
        inspectorEmptyState.setVisible(false);
        inspectorEmptyState.setManaged(false);
        inspectorDetailBox.setVisible(true);
        inspectorDetailBox.setManaged(true);

        inspectorSurfaceLabel.setText(token.text());
        inspectorPosBadge.setText("EN");
        inspectorPosBadge.setVisible(true);
        inspectorPosBadge.setManaged(true);

        surfaceValueLabel.setText(token.text());
        baseFormKeyLabel.setText(localizationManager.get("reading.inspector.normalizedWord"));
        baseFormValueLabel.setText(token.normalizedWord() == null ? token.text() : token.normalizedWord());

        setRowVisible(hiraganaKeyLabel, hiraganaValueLabel, false);
        setRowVisible(katakanaKeyLabel, katakanaValueLabel, false);
        setRowVisible(posKeyLabel, posValueLabel, false);

        updateInspectorKanjiChips(null);

        furiganaEditBox.setVisible(false);
        furiganaEditBox.setManaged(false);

        String sentence = currentEnglishDocument == null
                ? ""
                : currentEnglishDocument.getSentenceText(token.sentenceIndex());
        contextSentenceValueLabel.setText(sentence.isBlank() ? localizationManager.get("common.none") : sentence);
        nlpBoundaryLabel.setText(localizationManager.get("reading.notice.enBoundary"));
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
     * Gắn tùy chọn dịch vụ 214 Bộ thủ Khang Hi để hộp thoại KanjiDetailDialog mở từ Reading Sandbox có liên kết bộ thủ.
     */
    public void setRadicalService(RadicalService radicalService) {
        this.radicalService = radicalService;
    }

    /**
     * Gắn dịch vụ cài đặt để khóa Không gian luyện đọc theo Ngôn ngữ đang học hiện hành (JA hoặc EN).
     *
     * @param appSettingsService dịch vụ cài đặt ứng dụng (có thể null)
     */
    public void setAppSettingsService(AppSettingsService appSettingsService) {
        this.appSettingsService = appSettingsService;
        if (languageComboBox != null) {
            applyActiveLearningLanguage();
        }
    }

    private void applyActiveLearningLanguage() {
        if (appSettingsService == null || languageComboBox == null) {
            return;
        }
        TargetLanguage activeLang = appSettingsService.getLearningLanguage();
        languageComboBox.setVisible(false);
        languageComboBox.setManaged(false);
        if (languageLabel != null) {
            languageLabel.setVisible(false);
            languageLabel.setManaged(false);
        }
        TargetLanguage current = languageComboBox.getValue();
        boolean languageChanged = (lastAppliedLearningLanguage != null && lastAppliedLearningLanguage != activeLang)
                || (current != null && current != activeLang);
        if (current != activeLang || languageComboBox.getItems().size() != 1) {
            updatingLanguageSelector = true;
            try {
                languageComboBox.getItems().setAll(activeLang);
                languageComboBox.setValue(activeLang);
            } finally {
                updatingLanguageSelector = false;
            }
        }
        lastAppliedLearningLanguage = activeLang;
        if (languageChanged) {
            // Xóa toàn bộ văn bản nhập, kết quả phân tích và thông báo cũ khi đổi ngôn ngữ đang học
            handleClear();
        }
        updateLanguageDependentControls();
    }

    private void updateInspectorKanjiChips(String sourceText) {
        if (inspectorKanjiContainer == null) {
            return;
        }
        inspectorKanjiContainer.getChildren().clear();
        VBox chipSection = KanjiDetailDialog.createKanjiChipSection(
                sourceText,
                () -> rootPane == null || rootPane.getScene() == null ? null : rootPane.getScene().getWindow(),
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
        if (chipSection == null) {
            inspectorKanjiContainer.setVisible(false);
            inspectorKanjiContainer.setManaged(false);
        } else {
            inspectorKanjiContainer.getChildren().add(chipSection);
            inspectorKanjiContainer.setVisible(true);
            inspectorKanjiContainer.setManaged(true);
        }
    }

    private void speakOffline(String text, TargetLanguage language) {
        if (text == null || text.isBlank()) {
            showLocalizedStatus("tts.status.emptyText", false);
            return;
        }
        long generation = ttsPlaybackGeneration.incrementAndGet();
        showLocalizedStatus("study.audio.playing", false);
        backgroundTaskExecutor.runAsync(
                () -> ttsManager.speak(text, language),
                result -> handleTtsResult(generation, result),
                error -> {
                    if (generation == ttsPlaybackGeneration.get()) {
                        showLocalizedStatus("tts.status.failed", true);
                    }
                }
        );
    }

    /**
     * Xử lý kết quả phát âm TTS theo thế hệ yêu cầu hiện tại, bỏ qua các phản hồi trễ hoặc đã bị hủy.
     *
     * @param generation chỉ số thế hệ yêu cầu phát âm
     * @param result kết quả phát âm trả về từ TtsManager
     */
    public void handleTtsResult(long generation, TtsPlaybackResult result) {
        if (generation != ttsPlaybackGeneration.get() || result == null) {
            return;
        }
        if (result.cancelled() || result.succeeded()) {
            restorePersistentStatusOrHide();
            return;
        }
        showLocalizedStatus(result.statusCode(), true);
    }

    /**
     * Trả về chỉ số thế hệ phát âm TTS hiện tại (phục vụ kiểm thử hủy và phản hồi trễ).
     *
     * @return giá trị bộ đếm thế hệ TTS hiện tại
     */
    public long getCurrentTtsPlaybackGeneration() {
        return ttsPlaybackGeneration.get();
    }

    private void configureLanguageSelector() {
        languageComboBox.getItems().setAll(TargetLanguage.JA, TargetLanguage.EN);
        languageComboBox.setValue(TargetLanguage.JA);
        languageComboBox.setConverter(new StringConverter<>() {
            @Override
            public String toString(TargetLanguage language) {
                if (language == null) {
                    return "";
                }
                return localizationManager.get("targetLang." + language.name());
            }

            @Override
            public TargetLanguage fromString(String string) {
                return null;
            }
        });
        languageComboBox.valueProperty().addListener((obs, oldLang, newLang) -> {
            // Bỏ qua sự kiện nội bộ khi chỉ làm mới nhãn bản địa hóa cho ComboBox
            if (updatingLanguageSelector || newLang == null || newLang == oldLang) {
                return;
            }
            ttsPlaybackGeneration.incrementAndGet();
            updateLanguageDependentControls();
            clearAnalysisOutput();
            clearPersistentStatus();
            hideStatus();
        });
    }

    private void configureFuriganaComponent() {
        japaneseOutputContainer.getChildren().setAll(furiganaView);
        furiganaView.showFuriganaProperty().bind(showFuriganaCheckBox.selectedProperty());
        furiganaView.setOnSegmentSelected(this::onJapaneseSegmentSelected);
    }

    private void bindStaticLocalization() {
        localizationManager.bind(titleLabel, "reading.title");
        localizationManager.bind(languageLabel, "reading.toolbar.language");
        localizationManager.bind(showFuriganaCheckBox, "reading.toolbar.showFurigana");
        localizationManager.bind(analyzeButton, "reading.toolbar.analyze");
        localizationManager.bind(speakTextButton, "reading.toolbar.speakText");
        localizationManager.bind(clearButton, "reading.toolbar.clear");
        localizationManager.bind(inputSectionLabel, "reading.input.title");
        localizationManager.bind(outputSectionLabel, "reading.output.title");
        localizationManager.bind(outputEmptyTitleLabel, "reading.output.emptyTitle");
        localizationManager.bind(inspectorTitleLabel, "reading.inspector.title");
        localizationManager.bind(inspectorEmptyTitleLabel, "reading.inspector.emptyTitle");
        localizationManager.bind(surfaceKeyLabel, "reading.inspector.surface");
        localizationManager.bind(hiraganaKeyLabel, "reading.inspector.readingHiragana");
        localizationManager.bind(katakanaKeyLabel, "reading.inspector.readingKatakana");
        localizationManager.bind(posKeyLabel, "reading.inspector.partOfSpeech");
        localizationManager.bind(editReadingLabel, "reading.inspector.editReading");
        localizationManager.bind(applyReadingButton, "reading.inspector.applyReading");
        localizationManager.bind(resetReadingButton, "reading.inspector.resetReading");
        localizationManager.bind(furiganaPreviewKeyLabel, "reading.inspector.furiganaPreview");
        localizationManager.bind(contextSentenceHeadingLabel, "reading.inspector.contextSentence");
        localizationManager.bind(speakTokenButton, "reading.action.speakToken");
        localizationManager.bind(addToDeckButton, "reading.action.addToDeck");
    }

    private void refreshLocalizedState() {
        // Cập nhật lại chuỗi hiển thị trong ComboBox ngôn ngữ mà không làm xóa kết quả phân tích đang xem
        TargetLanguage current = getSelectedLanguage();
        updatingLanguageSelector = true;
        try {
            if (appSettingsService != null) {
                TargetLanguage activeLang = appSettingsService.getLearningLanguage();
                languageComboBox.getItems().setAll(activeLang);
                languageComboBox.setValue(activeLang);
            } else {
                languageComboBox.getItems().setAll(TargetLanguage.JA, TargetLanguage.EN);
                languageComboBox.setValue(current);
            }
        } finally {
            updatingLanguageSelector = false;
        }
        updateLanguageDependentControls();

        // Cập nhật lại huy hiệu thống kê từ/câu đang hiển thị theo ngôn ngữ giao diện mới
        if (!currentJapaneseSegments.isEmpty()) {
            long wordCount = currentJapaneseSegments.stream().filter(FuriganaSegment::isInspectable).count();
            outputStatsLabel.setText(localizationManager.get("reading.output.statsJa", wordCount));
        } else if (currentEnglishDocument != null) {
            long wordCount = currentEnglishDocument.tokens().stream().filter(EnglishToken::word).count();
            outputStatsLabel.setText(localizationManager.get(
                    "reading.output.statsEn", currentEnglishDocument.sentences().size(), wordCount));
        }

        // Cập nhật lại dải trạng thái nếu đang hiển thị khóa bản địa hóa
        if (activeStatusKey != null) {
            renderStatus(localizationManager.get(activeStatusKey, activeStatusArgs), activeStatusError);
        }

        if (selectedJapaneseSegment != null) {
            populateJapaneseInspector(selectedJapaneseSegment);
        } else if (selectedEnglishToken != null) {
            populateEnglishInspector(selectedEnglishToken);
        }
    }

    private void updateLanguageDependentControls() {
        boolean isJa = getSelectedLanguage() == TargetLanguage.JA;
        showFuriganaCheckBox.setVisible(isJa);
        showFuriganaCheckBox.setManaged(isJa);
        subtitleLabel.setText(localizationManager.get(
                isJa ? "reading.subtitle.ja" : "reading.subtitle.en"));
        outputEmptyDescriptionLabel.setText(localizationManager.get(
                isJa ? "reading.output.emptyDescription.ja" : "reading.output.emptyDescription.en"));
        inspectorEmptyDescriptionLabel.setText(localizationManager.get(
                isJa ? "reading.inspector.emptyDescription.ja" : "reading.inspector.emptyDescription.en"));
        inputTextArea.setPromptText(localizationManager.get(
                isJa ? "reading.input.promptJa" : "reading.input.promptEn"));
        customReadingField.setPromptText(localizationManager.get("reading.inspector.editReadingPrompt"));
    }

    private void clearAnalysisOutput() {
        lastAnalyzedText = "";
        currentJapaneseSegments = List.of();
        currentEnglishDocument = null;
        selectedJapaneseIndex = -1;
        selectedJapaneseSegment = null;
        selectedEnglishToken = null;
        selectedEnglishTokenNode = null;
        furiganaView.clear();
        englishOutputContainer.getChildren().clear();
        outputStatsLabel.setVisible(false);
        outputStatsLabel.setManaged(false);
        showOutputMode(false, false);
        resetInspectorToEmpty();
    }

    private void showOutputMode(boolean showJapanese, boolean showEnglish) {
        boolean empty = !showJapanese && !showEnglish;
        outputEmptyState.setVisible(empty);
        outputEmptyState.setManaged(empty);
        japaneseOutputContainer.setVisible(showJapanese);
        japaneseOutputContainer.setManaged(showJapanese);
        englishOutputContainer.setVisible(showEnglish);
        englishOutputContainer.setManaged(showEnglish);
    }

    private void resetInspectorToEmpty() {
        inspectorEmptyState.setVisible(true);
        inspectorEmptyState.setManaged(true);
        inspectorDetailBox.setVisible(false);
        inspectorDetailBox.setManaged(false);
    }

    private void setLoadingState(boolean loading, String message) {
        loadingBox.setVisible(loading);
        loadingBox.setManaged(loading);
        loadingLabel.setText(message);
        analyzeButton.setDisable(loading);
    }

    private void showPersistentLocalizedStatus(String key, Object... args) {
        persistentStatusKey = key;
        persistentStatusArgs = args == null ? new Object[0] : args;
        showLocalizedStatus(key, false, persistentStatusArgs);
    }

    private void showLocalizedStatus(String key, boolean error, Object... args) {
        activeStatusKey = key;
        activeStatusArgs = args == null ? new Object[0] : args;
        activeStatusError = error;
        renderStatus(localizationManager.get(key, activeStatusArgs), error);
    }

    private void showRawStatus(String message, boolean error) {
        activeStatusKey = null;
        activeStatusArgs = new Object[0];
        activeStatusError = error;
        renderStatus(message, error);
    }

    private void restorePersistentStatusOrHide() {
        if (persistentStatusKey != null) {
            showLocalizedStatus(persistentStatusKey, false, persistentStatusArgs);
        } else {
            hideStatus();
        }
    }

    private void clearPersistentStatus() {
        persistentStatusKey = null;
        persistentStatusArgs = new Object[0];
    }

    private void renderStatus(String message, boolean error) {
        statusLabel.setText(message == null ? "" : message);
        statusLabel.getStyleClass().removeAll("status-error", "status-success", "muted-label");
        statusLabel.getStyleClass().add(error ? "status-error" : "status-success");
        statusLabel.setVisible(true);
        statusLabel.setManaged(true);
    }

    private void hideStatus() {
        activeStatusKey = null;
        activeStatusArgs = new Object[0];
        activeStatusError = false;
        statusLabel.setText("");
        statusLabel.setVisible(false);
        statusLabel.setManaged(false);
    }

    private static void setRowVisible(Label keyLabel, Label valueLabel, boolean visible) {
        keyLabel.setVisible(visible);
        keyLabel.setManaged(visible);
        valueLabel.setVisible(visible);
        valueLabel.setManaged(visible);
    }
}
