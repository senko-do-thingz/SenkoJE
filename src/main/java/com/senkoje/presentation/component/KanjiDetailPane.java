package com.senkoje.presentation.component;

import com.senkoje.application.service.CardService;
import com.senkoje.application.service.DeckService;
import com.senkoje.application.service.DictionaryLookupService;
import com.senkoje.application.service.KanjiLookupService;
import com.senkoje.application.service.RadicalService;
import com.senkoje.domain.model.DictionaryEntry;
import com.senkoje.domain.model.KanjiDataSource;
import com.senkoje.domain.model.KanjiInfo;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.infrastructure.tts.TtsManager;
import com.senkoje.presentation.i18n.LocalizationManager;
import com.senkoje.presentation.theme.MotionHelper;
import com.senkoje.presentation.theme.SakuraHoverEffectHelper;
import com.senkoje.presentation.theme.SelectableTextHelper;
import com.senkoje.presentation.theme.ThemeManager;
import com.senkoje.presentation.theme.VectorIconHelper;
import com.senkoje.presentation.theme.VectorIconHelper.Icon;
import com.senkoje.presentation.util.BackgroundTaskExecutor;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Pos;
import javafx.geometry.VPos;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.Separator;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Thành phần giao diện dùng chung hiển thị trọn vẹn chi tiết một chữ Hán (Kanji):
 * khối Hero kèm các huy hiệu nguồn/Hán-Việt/JLPT/số nét/khối lớp, trình xem thứ tự nét + bảng luyện viết
 * {@link KanjiStrokeOrderView}, âm On'yomi (Katakana) & Kun'yomi (Hiragana), chip bộ thủ Khang Hi nhấp được,
 * khối nghĩa song ngữ + nút bật/tắt EN (mặc định tắt ở chế độ tiếng Việt), danh sách từ vựng ví dụ tương tác
 * có TTS/sao chép/chip Kanji liên quan và các nút hành động tùy chọn (Tách cửa sổ, Thêm vào bộ thẻ, Tải trực tuyến).
 * Là nguồn sự thật duy nhất cho cả {@code KanjiDetailDialog} và khung chi tiết Kanji trong {@code DictionaryController}.
 */
public class KanjiDetailPane extends VBox {

    /**
     * Ngữ cảnh hiển thị để áp dụng đúng mã định danh node (node ID) và thanh hành động tương ứng.
     */
    public enum PresentationMode {
        DIALOG,
        DICTIONARY_EMBEDDED
    }

    private static final Logger LOGGER = LoggerFactory.getLogger(KanjiDetailPane.class);

    private final PresentationMode mode;
    private final KanjiLookupService kanjiLookupService;
    private final DictionaryLookupService dictionaryLookupService;
    private RadicalService radicalService;
    private final TtsManager ttsManager;
    private final DeckService deckService;
    private final CardService cardService;
    private final LocalizationManager localizationManager;
    private final ThemeManager themeManager;
    private final BackgroundTaskExecutor backgroundTaskExecutor;

    private final Supplier<Window> ownerSupplier;
    private final Consumer<KanjiInfo> onPopOut;
    private final Consumer<KanjiInfo> onAddToDeck;
    private final Consumer<String> onOpenRelatedKanji;
    private final Consumer<DictionaryEntry> onSelectExampleWord;
    private final Consumer<String> onSpeakWord;
    private final Consumer<Boolean> onEnglishToggleChanged;

    private final Label heroLabel;
    private final Label titleHeadingLabel;
    private final FlowPane badgeFlow;
    private final Label sourceBadge;
    private final Label strokesBadge;
    private final Label jlptBadge;
    private final Label gradeBadge;
    private final Label hanVietBadge;
    private final Button popOutButton;
    private final Button addToDeckButton;

    private final HBox loadingRow;
    private final Label loadingLabel;
    private final Label statusMessageLabel;
    private final VBox detailsBox;

    private final KanjiStrokeOrderView strokeOrderView;

    private final Label onyomiHeadingLabel;
    private final Label onyomiValueLabel;
    private final Label kunyomiHeadingLabel;
    private final Label kunyomiValueLabel;

    private final VBox radicalsBlock;
    private final Label radicalsHeadingLabel;
    private final FlowPane radicalsChipsPane;
    private final Label radicalsValueLabel;

    private final VBox meaningsBlock;
    private final Label meaningsHeadingLabel;
    private final ToggleButton toggleEnglishButton;
    private final FlowPane meaningsFlowPane;
    private final Label meaningsValueLabel;
    private final Label englishMeaningsTagLabel;
    private final Label englishMeaningsValueLabel;
    private final HBox englishMeaningsBox;

    private final VBox exampleWordsBox;
    private final Label exampleWordsHeadingLabel;
    private final Label exampleWordsHintLabel;
    private final VBox exampleWordsRows;

    private final Button fetchOnlineButton;
    private final Label onlineHintLabel;
    private final HBox dialogActionRow;

    private final AtomicLong lookupSequence = new AtomicLong(0L);
    private final AtomicLong exampleWordsSequence = new AtomicLong(0L);
    private final AtomicLong ttsGeneration = new AtomicLong(0L);
    private final ChangeListener<Locale> localeListener;

    private String targetKanji = "";
    private KanjiInfo currentInfo;
    private List<DictionaryEntry> lastExampleWords = List.of();
    private boolean updatingEnglishToggle;
    private boolean disposed;

    /**
     * Khởi tạo khung chi tiết chữ Hán dùng chung cho hộp thoại nổi hoặc màn hình Từ điển.
     */
    public KanjiDetailPane(
            PresentationMode mode,
            KanjiLookupService kanjiLookupService,
            DictionaryLookupService dictionaryLookupService,
            RadicalService radicalService,
            TtsManager ttsManager,
            DeckService deckService,
            CardService cardService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            Supplier<Window> ownerSupplier,
            Consumer<KanjiInfo> onPopOut,
            Consumer<KanjiInfo> onAddToDeck,
            Consumer<String> onOpenRelatedKanji,
            Consumer<DictionaryEntry> onSelectExampleWord,
            Consumer<String> onSpeakWord,
            Consumer<Boolean> onEnglishToggleChanged
    ) {
        this.mode = Objects.requireNonNull(mode, "mode must not be null");
        this.kanjiLookupService = Objects.requireNonNull(
                kanjiLookupService, "kanjiLookupService must not be null");
        this.dictionaryLookupService = dictionaryLookupService;
        this.radicalService = radicalService;
        this.ttsManager = ttsManager;
        this.deckService = deckService;
        this.cardService = cardService;
        this.localizationManager = Objects.requireNonNull(
                localizationManager, "localizationManager must not be null");
        this.themeManager = themeManager;
        this.backgroundTaskExecutor = Objects.requireNonNull(
                backgroundTaskExecutor, "backgroundTaskExecutor must not be null");
        this.ownerSupplier = ownerSupplier;
        this.onPopOut = onPopOut;
        this.onAddToDeck = onAddToDeck;
        this.onOpenRelatedKanji = onOpenRelatedKanji;
        this.onSelectExampleWord = onSelectExampleWord;
        this.onSpeakWord = onSpeakWord;
        this.onEnglishToggleChanged = onEnglishToggleChanged;

        boolean dialogMode = mode == PresentationMode.DIALOG;
        setSpacing(dialogMode ? 14 : 10);
        setMaxWidth(Double.MAX_VALUE);
        if (dialogMode) {
            getStyleClass().add("kanji-dialog-root");
        }

        // 1. Khối tiêu đề Hero và các huy hiệu
        heroLabel = new Label();
        heroLabel.getStyleClass().add(dialogMode ? "kanji-dialog-hero" : "dictionary-hero-term");
        heroLabel.setAlignment(Pos.CENTER);
        heroLabel.setMinHeight(Region.USE_PREF_SIZE);

        titleHeadingLabel = new Label();
        titleHeadingLabel.getStyleClass().add("section-title");
        titleHeadingLabel.setWrapText(true);

        badgeFlow = new FlowPane(8, dialogMode ? 8 : 6);
        badgeFlow.setAlignment(Pos.CENTER_LEFT);

        sourceBadge = new Label();
        sourceBadge.getStyleClass().add("badge");

        strokesBadge = new Label();
        strokesBadge.getStyleClass().add(dialogMode ? "badge" : "dictionary-pos-badge");
        strokesBadge.setMinWidth(Region.USE_PREF_SIZE);

        jlptBadge = new Label();
        jlptBadge.getStyleClass().addAll(dialogMode ? List.of("badge", "badge-accent") : List.of("dictionary-level-badge"));
        jlptBadge.setMinWidth(Region.USE_PREF_SIZE);

        gradeBadge = new Label();
        gradeBadge.getStyleClass().add(dialogMode ? "badge" : "dictionary-pos-badge");
        gradeBadge.setMinWidth(Region.USE_PREF_SIZE);

        hanVietBadge = new Label();
        hanVietBadge.getStyleClass().addAll(dialogMode ? List.of("badge", "badge-accent") : List.of("dictionary-hanviet-badge"));
        hanVietBadge.setMinWidth(Region.USE_PREF_SIZE);
        if (!dialogMode) {
            hanVietBadge.setId("kanjiDetailHanVietBadge");
        }

        popOutButton = new Button();
        popOutButton.getStyleClass().add("secondary-button");
        popOutButton.setMinWidth(Region.USE_PREF_SIZE);
        popOutButton.setGraphic(VectorIconHelper.createIcon(Icon.EXTERNAL_LINK, 14.0));
        MotionHelper.installTactileFeedback(popOutButton);
        popOutButton.setVisible(onPopOut != null);
        popOutButton.setManaged(onPopOut != null);
        popOutButton.setOnAction(event -> {
            if (currentInfo != null && onPopOut != null) {
                onPopOut.accept(currentInfo);
            }
        });

        addToDeckButton = new Button();
        addToDeckButton.setId(dialogMode ? "kanjiDialogAddToDeckButton" : "addKanjiToDeckButton");
        addToDeckButton.getStyleClass().add("primary-button");
        addToDeckButton.setGraphic(VectorIconHelper.createIcon(Icon.PLUS, 13.0, "vector-icon-white"));
        addToDeckButton.setMinWidth(Region.USE_PREF_SIZE);
        MotionHelper.installTactileFeedback(addToDeckButton);
        boolean showAddToDeck = onAddToDeck != null;
        addToDeckButton.setVisible(showAddToDeck);
        addToDeckButton.setManaged(showAddToDeck);
        addToDeckButton.setOnAction(event -> {
            if (currentInfo != null && onAddToDeck != null) {
                onAddToDeck.accept(currentInfo);
            }
        });

        Region headerTopContainer;
        if (dialogMode) {
            VBox headerMetaBox = new VBox(10, titleHeadingLabel, badgeFlow);
            headerMetaBox.setAlignment(Pos.CENTER_LEFT);
            HBox.setHgrow(headerMetaBox, Priority.ALWAYS);
            HBox headerRow = new HBox(16, heroLabel, headerMetaBox);
            headerRow.setAlignment(Pos.CENTER_LEFT);
            headerTopContainer = headerRow;
        } else {
            Region spacer = new Region();
            HBox.setHgrow(spacer, Priority.ALWAYS);
            HBox topBar = new HBox(10, heroLabel, spacer, popOutButton, addToDeckButton);
            topBar.setAlignment(Pos.CENTER_LEFT);
            VBox heroCard = new VBox(8, topBar, badgeFlow);
            heroCard.setPadding(new javafx.geometry.Insets(12, 16, 12, 16));
            heroCard.getStyleClass().add("dictionary-hero-card");
            headerTopContainer = heroCard;
        }

        // 2. Thanh tải dữ liệu và nhãn trạng thái (dùng trong chế độ hộp thoại)
        ProgressIndicator spinner = new ProgressIndicator();
        spinner.setPrefSize(18, 18);
        loadingLabel = new Label();
        loadingLabel.getStyleClass().add("muted-label");
        loadingRow = new HBox(8, spinner, loadingLabel);
        loadingRow.setAlignment(Pos.CENTER_LEFT);
        loadingRow.setVisible(false);
        loadingRow.setManaged(false);

        statusMessageLabel = new Label();
        statusMessageLabel.getStyleClass().add("muted-label");
        statusMessageLabel.setWrapText(true);
        statusMessageLabel.setVisible(false);
        statusMessageLabel.setManaged(false);

        // 3. Trình xem thứ tự nét viết & bảng luyện viết tay
        strokeOrderView = new KanjiStrokeOrderView(localizationManager);
        if (!dialogMode) {
            strokeOrderView.setId("dictionaryKanjiStrokeOrderView");
        }

        // 4. Khối On'yomi, Kun'yomi, Bộ thủ Khang Hi (chip nhấp được) và Nghĩa song ngữ
        onyomiHeadingLabel = new Label();
        onyomiHeadingLabel.getStyleClass().add(dialogMode ? "study-detail-heading" : "dictionary-section-heading");
        onyomiHeadingLabel.setMinHeight(Region.USE_PREF_SIZE);
        onyomiValueLabel = new Label();
        onyomiValueLabel.getStyleClass().addAll(
                dialogMode ? List.of("study-detail-body", "japanese-text") : List.of("dictionary-example-sentence"));
        onyomiValueLabel.setWrapText(true);
        onyomiValueLabel.setMinHeight(Region.USE_PREF_SIZE);

        kunyomiHeadingLabel = new Label();
        kunyomiHeadingLabel.getStyleClass().add(dialogMode ? "study-detail-heading" : "dictionary-section-heading");
        kunyomiHeadingLabel.setMinHeight(Region.USE_PREF_SIZE);
        kunyomiValueLabel = new Label();
        kunyomiValueLabel.getStyleClass().addAll(
                dialogMode ? List.of("study-detail-body", "japanese-text") : List.of("dictionary-example-sentence"));
        kunyomiValueLabel.setWrapText(true);
        kunyomiValueLabel.setMinHeight(Region.USE_PREF_SIZE);

        radicalsHeadingLabel = new Label();
        radicalsHeadingLabel.getStyleClass().add(dialogMode ? "study-detail-heading" : "dictionary-section-heading");
        radicalsHeadingLabel.setMinHeight(Region.USE_PREF_SIZE);

        radicalsChipsPane = new FlowPane(dialogMode ? 7 : 8, dialogMode ? 7 : 8);
        radicalsChipsPane.setId(dialogMode ? "kanjiDialogRadicalsChipsPane" : "kanjiDetailRadicalsChipsPane");
        radicalsChipsPane.setAlignment(Pos.CENTER_LEFT);
        radicalsChipsPane.setVisible(false);
        radicalsChipsPane.setManaged(false);

        radicalsValueLabel = new Label();
        radicalsValueLabel.getStyleClass().addAll(
                dialogMode
                        ? List.of("study-detail-body", "japanese-text")
                        : List.of("dictionary-secondary-meaning"));
        radicalsValueLabel.setWrapText(true);
        radicalsValueLabel.setMinHeight(Region.USE_PREF_SIZE);

        radicalsBlock = new VBox(6, radicalsHeadingLabel, radicalsChipsPane, radicalsValueLabel);
        radicalsBlock.getStyleClass().add(dialogMode ? "study-detail-block" : "dictionary-section-card");
        if (!dialogMode) {
            radicalsBlock.setPadding(new javafx.geometry.Insets(11, 16, 11, 16));
        }

        meaningsHeadingLabel = new Label();
        meaningsHeadingLabel.getStyleClass().add(dialogMode ? "study-detail-heading" : "dictionary-section-heading");
        meaningsHeadingLabel.setMinHeight(Region.USE_PREF_SIZE);
        Region meaningsSpacer = new Region();
        HBox.setHgrow(meaningsSpacer, Priority.ALWAYS);

        toggleEnglishButton = new ToggleButton();
        toggleEnglishButton.setId(dialogMode ? "kanjiDialogToggleEnglishButton" : "toggleKanjiEnglishMeaningButton");
        toggleEnglishButton.getStyleClass().add("dictionary-toggle-button");
        toggleEnglishButton.setMinWidth(Region.USE_PREF_SIZE);
        toggleEnglishButton.setSelected(false);
        toggleEnglishButton.selectedProperty().addListener((obs, oldVal, newVal) -> {
            if (updatingEnglishToggle) {
                return;
            }
            updateMeaningsDisplay();
            if (onEnglishToggleChanged != null) {
                onEnglishToggleChanged.accept(Boolean.TRUE.equals(newVal));
            }
        });

        HBox meaningsHeaderRow = new HBox(8, meaningsHeadingLabel, meaningsSpacer, toggleEnglishButton);
        meaningsHeaderRow.setAlignment(Pos.CENTER_LEFT);

        meaningsValueLabel = new Label();
        meaningsValueLabel.getStyleClass().add(dialogMode ? "study-detail-body" : "dictionary-primary-meaning");
        meaningsValueLabel.setWrapText(true);
        meaningsValueLabel.setMinHeight(Region.USE_PREF_SIZE);
        if (!dialogMode) {
            meaningsValueLabel.setId("kanjiDetailPrimaryMeaningsLabel");
        }

        englishMeaningsTagLabel = new Label("EN");
        englishMeaningsTagLabel.getStyleClass().add("inline-meaning-lang-tag");
        englishMeaningsTagLabel.setMinWidth(Region.USE_PREF_SIZE);
        englishMeaningsTagLabel.setMinHeight(Region.USE_PREF_SIZE);
        englishMeaningsTagLabel.setVisible(false);
        englishMeaningsTagLabel.setManaged(false);

        englishMeaningsValueLabel = new Label();
        englishMeaningsValueLabel.setId(dialogMode
                ? "kanjiDialogEnglishMeaningsValue"
                : "kanjiDetailSecondaryMeaningsLabel");
        englishMeaningsValueLabel.getStyleClass().add("dictionary-secondary-meaning");
        englishMeaningsValueLabel.setWrapText(true);
        englishMeaningsValueLabel.setMinHeight(Region.USE_PREF_SIZE);
        englishMeaningsValueLabel.setVisible(false);
        englishMeaningsValueLabel.setManaged(false);

        englishMeaningsBox = new HBox(6, englishMeaningsTagLabel, englishMeaningsValueLabel);
        englishMeaningsBox.setId(dialogMode ? "kanjiDialogEnglishMeaningsBox" : "kanjiDetailSecondaryMeaningsBox");
        englishMeaningsBox.setAlignment(Pos.CENTER_LEFT);
        englishMeaningsBox.setVisible(false);
        englishMeaningsBox.setManaged(false);

        meaningsFlowPane = new FlowPane(12, 6, meaningsValueLabel, englishMeaningsBox);
        meaningsFlowPane.setId(dialogMode ? "kanjiDialogMeaningsFlowPane" : "kanjiDetailMeaningsFlowPane");
        meaningsFlowPane.setAlignment(Pos.CENTER_LEFT);
        meaningsFlowPane.setRowValignment(VPos.CENTER);

        meaningsBlock = new VBox(6, meaningsHeaderRow, meaningsFlowPane);
        meaningsBlock.setId(dialogMode ? "kanjiDialogMeaningsBlock" : "kanjiDetailMeaningsCard");
        meaningsBlock.getStyleClass().add(dialogMode ? "study-detail-block" : "dictionary-section-card");
        if (!dialogMode) {
            meaningsBlock.setPadding(new javafx.geometry.Insets(11, 16, 11, 16));
        }
        meaningsBlock.widthProperty().addListener((obs, oldW, newW) -> {
            double inner = newW.doubleValue() - meaningsBlock.snappedLeftInset() - meaningsBlock.snappedRightInset();
            if (inner > 20.0) {
                meaningsFlowPane.setPrefWrapLength(inner);
            }
        });

        SelectableTextHelper.makeSelectable(
                radicalsValueLabel,
                onyomiValueLabel,
                kunyomiValueLabel,
                meaningsValueLabel,
                englishMeaningsValueLabel
        );

        // 5. Khối từ vựng ví dụ tương tác (TTS + sao chép + chip Kanji liên quan hoặc tra cứu từ)
        exampleWordsHeadingLabel = new Label();
        exampleWordsHeadingLabel.getStyleClass().add(
                dialogMode ? "study-detail-heading" : "dictionary-section-heading");
        exampleWordsHeadingLabel.setMinHeight(Region.USE_PREF_SIZE);

        exampleWordsHintLabel = new Label();
        exampleWordsHintLabel.getStyleClass().add("dictionary-sub-heading");
        exampleWordsHintLabel.setWrapText(true);
        exampleWordsHintLabel.setMinHeight(Region.USE_PREF_SIZE);
        exampleWordsHintLabel.setVisible(!dialogMode);
        exampleWordsHintLabel.setManaged(!dialogMode);

        exampleWordsRows = new VBox(dialogMode ? 4 : 6);
        exampleWordsRows.setId(dialogMode ? "kanjiDialogExampleWordsRows" : "kanjiExampleWordsListBox");

        exampleWordsBox = new VBox(dialogMode ? 6 : 8, exampleWordsHeadingLabel, exampleWordsHintLabel, exampleWordsRows);
        exampleWordsBox.setId(dialogMode ? "kanjiDialogExampleWordsBox" : "kanjiExampleWordsBox");
        exampleWordsBox.getStyleClass().add(dialogMode ? "study-detail-block" : "dictionary-section-card");
        if (!dialogMode) {
            exampleWordsBox.setPadding(new javafx.geometry.Insets(11, 16, 11, 16));
        }
        exampleWordsBox.setVisible(false);
        exampleWordsBox.setManaged(false);

        detailsBox = new VBox(10);
        if (dialogMode) {
            VBox onyomiBlock = new VBox(4, onyomiHeadingLabel, onyomiValueLabel);
            onyomiBlock.getStyleClass().add("study-detail-block");
            VBox kunyomiBlock = new VBox(4, kunyomiHeadingLabel, kunyomiValueLabel);
            kunyomiBlock.getStyleClass().add("study-detail-block");

            GridPane infoGrid = new GridPane();
            infoGrid.setHgap(10);
            infoGrid.setVgap(10);
            ColumnConstraints leftCol = new ColumnConstraints();
            leftCol.setPercentWidth(50);
            leftCol.setHgrow(Priority.ALWAYS);
            ColumnConstraints rightCol = new ColumnConstraints();
            rightCol.setPercentWidth(50);
            rightCol.setHgrow(Priority.ALWAYS);
            infoGrid.getColumnConstraints().addAll(leftCol, rightCol);
            GridPane.setHgrow(onyomiBlock, Priority.ALWAYS);
            GridPane.setHgrow(kunyomiBlock, Priority.ALWAYS);
            GridPane.setHgrow(radicalsBlock, Priority.ALWAYS);
            GridPane.setHgrow(meaningsBlock, Priority.ALWAYS);

            infoGrid.add(onyomiBlock, 0, 0);
            infoGrid.add(kunyomiBlock, 1, 0);
            infoGrid.add(radicalsBlock, 0, 1, 2, 1);
            infoGrid.add(meaningsBlock, 0, 2, 2, 1);

            detailsBox.getChildren().addAll(strokeOrderView, infoGrid, exampleWordsBox);
            detailsBox.setVisible(false);
            detailsBox.setManaged(false);
        } else {
            VBox readingsCard = new VBox(
                    6,
                    onyomiHeadingLabel,
                    onyomiValueLabel,
                    kunyomiHeadingLabel,
                    kunyomiValueLabel
            );
            readingsCard.setPadding(new javafx.geometry.Insets(11, 16, 11, 16));
            readingsCard.getStyleClass().add("dictionary-section-card");
            detailsBox.getChildren().addAll(
                    strokeOrderView,
                    readingsCard,
                    meaningsBlock,
                    radicalsBlock,
                    exampleWordsBox
            );
        }

        // 6. Hàng hành động chân hộp thoại (Tải chi tiết trực tuyến + Thêm vào bộ thẻ trong Dialog)
        fetchOnlineButton = new Button();
        fetchOnlineButton.getStyleClass().add("secondary-button");
        fetchOnlineButton.setOnAction(event -> triggerOnlineRefresh());

        onlineHintLabel = new Label();
        onlineHintLabel.getStyleClass().add("muted-label");
        onlineHintLabel.setWrapText(true);
        onlineHintLabel.setMinHeight(Region.USE_PREF_SIZE);

        dialogActionRow = new HBox(10, fetchOnlineButton);
        dialogActionRow.setAlignment(Pos.CENTER_LEFT);
        if (dialogMode && showAddToDeck) {
            dialogActionRow.getChildren().add(addToDeckButton);
        }

        if (dialogMode) {
            getChildren().addAll(
                    headerTopContainer,
                    new Separator(),
                    loadingRow,
                    statusMessageLabel,
                    detailsBox,
                    dialogActionRow,
                    onlineHintLabel
            );
        } else {
            getChildren().addAll(headerTopContainer, detailsBox);
        }

        localeListener = (obs, oldLocale, newLocale) -> refreshLocale();
        localizationManager.localeProperty().addListener(localeListener);

        refreshStaticLabels();
        syncOnlineButtonState();
    }

    /**
     * Cập nhật tùy chọn dịch vụ 214 Bộ thủ Khang Hi sau khi khởi tạo (ví dụ khi gắn từ MainShellController).
     *
     * @param radicalService dịch vụ bộ thủ Khang Hi (có thể null)
     */
    public void setRadicalService(RadicalService radicalService) {
        this.radicalService = radicalService;
    }

    /**
     * Tra cứu bất đồng bộ thông tin chi tiết một chữ Hán và nạp từ vựng ví dụ (chủ yếu dùng trong Dialog).
     *
     * @param kanjiChar ký tự chữ Hán cần tra cứu
     */
    public void loadKanjiAsync(String kanjiChar) {
        if (disposed) {
            return;
        }
        String trimmed = kanjiChar == null ? "" : kanjiChar.trim();
        this.targetKanji = trimmed;
        configureHeroCopyMenu(trimmed);
        heroLabel.setText(trimmed);
        titleHeadingLabel.setText(localizationManager.get("kanji.dialog.title", trimmed));

        long reqId = lookupSequence.incrementAndGet();
        setLoadingState(true);
        backgroundTaskExecutor.runAsync(
                () -> kanjiLookupService.lookup(trimmed),
                resultOpt -> {
                    if (disposed || reqId != lookupSequence.get()) {
                        return;
                    }
                    applyLookupResult(resultOpt);
                },
                error -> {
                    if (disposed || reqId != lookupSequence.get()) {
                        return;
                    }
                    LOGGER.warn("Failed to lookup Kanji '{}'", trimmed, error);
                    setLoadingState(false);
                    showStatusMessage(localizationManager.get("kanji.dialog.notFound"));
                }
        );

        loadExampleWordsAsync(trimmed);
    }

    /**
     * Hiển thị trực tiếp một bản ghi {@link KanjiInfo} đã có sẵn (chủ yếu dùng trong Từ điển Kanji).
     *
     * @param info thông tin chữ Hán cần hiển thị
     */
    public void displayKanji(KanjiInfo info) {
        if (disposed) {
            return;
        }
        strokeOrderView.stopAnimation();
        if (info == null) {
            this.currentInfo = null;
            this.targetKanji = "";
            strokeOrderView.setStrokePaths(List.of());
            return;
        }
        this.targetKanji = info.kanji();
        configureHeroCopyMenu(info.kanji());
        applyLookupResult(Optional.of(info));
        loadExampleWordsAsync(info.kanji());
    }

    /**
     * Đồng bộ trạng thái bật/tắt nghĩa tiếng Anh tham khảo từ bộ điều khiển cha (ví dụ DictionaryController).
     *
     * @param show true để hiện nghĩa tiếng Anh nội tuyến khi đang ở giao diện tiếng Việt
     */
    public void setShowEnglishMeanings(boolean show) {
        boolean effective = isVietnameseLocale() && show;
        updatingEnglishToggle = true;
        try {
            toggleEnglishButton.setSelected(effective);
        } finally {
            updatingEnglishToggle = false;
        }
        updateMeaningsDisplay();
    }

    /**
     * Kiểm tra nút bật/tắt nghĩa tiếng Anh có đang được chọn hay không.
     *
     * @return true nếu đang bật
     */
    public boolean isShowEnglishMeanings() {
        return isVietnameseLocale() && toggleEnglishButton.isSelected();
    }

    /**
     * Hiển thị một dòng thông báo trạng thái ngắn (ví dụ sau khi lưu thẻ vào bộ thẻ).
     *
     * @param message nội dung thông báo
     */
    public void showStatusMessage(String message) {
        boolean visible = message != null && !message.isBlank();
        statusMessageLabel.setText(visible ? message : "");
        statusMessageLabel.setVisible(visible);
        statusMessageLabel.setManaged(visible);
    }

    /**
     * Cập nhật toàn bộ nhãn tĩnh, huy hiệu, nghĩa và từ ví dụ khi đổi trực tiếp ngôn ngữ VI <-> EN.
     */
    public void refreshLocale() {
        if (disposed) {
            return;
        }
        refreshStaticLabels();
        syncOnlineButtonState();
        if (currentInfo != null) {
            renderKanjiInfo(currentInfo);
            renderExampleWords(lastExampleWords);
        } else if (!targetKanji.isBlank()) {
            titleHeadingLabel.setText(localizationManager.get("kanji.dialog.title", targetKanji));
        }
    }

    /**
     * Dừng hoàn toàn hoạt ảnh thứ tự nét, hủy mọi truy vấn nền đang chờ và gỡ bộ lắng nghe ngôn ngữ.
     */
    public void dispose() {
        if (disposed) {
            return;
        }
        disposed = true;
        lookupSequence.incrementAndGet();
        exampleWordsSequence.incrementAndGet();
        ttsGeneration.incrementAndGet();
        strokeOrderView.stopAnimation();
        localizationManager.localeProperty().removeListener(localeListener);
    }

    public Label getHeroLabel() {
        return heroLabel;
    }

    public Label getSourceBadge() {
        return sourceBadge;
    }

    public Label getStrokesBadge() {
        return strokesBadge;
    }

    public Label getJlptBadge() {
        return jlptBadge;
    }

    public Label getHanVietBadge() {
        return hanVietBadge;
    }

    public KanjiStrokeOrderView getStrokeOrderView() {
        return strokeOrderView;
    }

    public Label getRadicalsValueLabel() {
        return radicalsValueLabel;
    }

    public Label getOnyomiValueLabel() {
        return onyomiValueLabel;
    }

    public Label getKunyomiValueLabel() {
        return kunyomiValueLabel;
    }

    public Label getMeaningsValueLabel() {
        return meaningsValueLabel;
    }

    public ToggleButton getToggleEnglishButton() {
        return toggleEnglishButton;
    }

    public Label getEnglishMeaningsValueLabel() {
        return englishMeaningsValueLabel;
    }

    public Button getFetchOnlineButton() {
        return fetchOnlineButton;
    }

    public VBox getDetailsBox() {
        return detailsBox;
    }

    public Label getStatusMessageLabel() {
        return statusMessageLabel;
    }

    public VBox getExampleWordsRows() {
        return exampleWordsRows;
    }

    public List<DictionaryEntry> getLastExampleWords() {
        return lastExampleWords;
    }

    public KanjiInfo getCurrentInfo() {
        return currentInfo;
    }

    private void refreshStaticLabels() {
        boolean dialogMode = mode == PresentationMode.DIALOG;
        loadingLabel.setText(localizationManager.get("kanji.dialog.loading"));
        radicalsHeadingLabel.setText(localizationManager.get(
                dialogMode ? "kanji.dialog.radicals" : "dictionary.kanji.radicals"));
        onyomiHeadingLabel.setText(localizationManager.get(
                dialogMode ? "kanji.dialog.onyomi" : "dictionary.kanji.onyomi"));
        kunyomiHeadingLabel.setText(localizationManager.get(
                dialogMode ? "kanji.dialog.kunyomi" : "dictionary.kanji.kunyomi"));
        toggleEnglishButton.setText(localizationManager.get("dictionary.action.showEnglish"));
        exampleWordsHeadingLabel.setText(localizationManager.get(
                dialogMode ? "kanji.dialog.exampleWords" : "dictionary.kanji.exampleWords"));
        exampleWordsHintLabel.setText(localizationManager.get("dictionary.kanji.exampleWordsHint"));
        popOutButton.setText(localizationManager.get("dictionary.kanji.openBoard"));
        addToDeckButton.setText(localizationManager.get("dictionary.action.addToDeck"));
        fetchOnlineButton.setText(localizationManager.get("kanji.dialog.fetchOnline"));
        onlineHintLabel.setText(localizationManager.get("kanji.dialog.onlineDisabledHint"));
        if (!targetKanji.isBlank()) {
            titleHeadingLabel.setText(localizationManager.get("kanji.dialog.title", targetKanji));
        }
    }

    private void syncOnlineButtonState() {
        boolean onlineEnabled = kanjiLookupService.isOnlineLookupEnabled();
        fetchOnlineButton.setDisable(!onlineEnabled);
        fetchOnlineButton.setTooltip(onlineEnabled
                ? null
                : new Tooltip(localizationManager.get("kanji.dialog.onlineDisabledHint")));
        onlineHintLabel.setVisible(!onlineEnabled);
        onlineHintLabel.setManaged(!onlineEnabled);
    }

    private void setLoadingState(boolean loading) {
        loadingRow.setVisible(loading);
        loadingRow.setManaged(loading);
        if (loading) {
            statusMessageLabel.setVisible(false);
            statusMessageLabel.setManaged(false);
            if (kanjiLookupService.isOnlineLookupEnabled()) {
                fetchOnlineButton.setDisable(true);
            }
        } else {
            fetchOnlineButton.setDisable(!kanjiLookupService.isOnlineLookupEnabled());
        }
    }

    private void triggerOnlineRefresh() {
        if (targetKanji.isBlank() || disposed) {
            return;
        }
        long reqId = lookupSequence.incrementAndGet();
        setLoadingState(true);
        backgroundTaskExecutor.runAsync(
                () -> kanjiLookupService.refreshOnline(targetKanji),
                refreshed -> {
                    if (disposed || reqId != lookupSequence.get()) {
                        return;
                    }
                    applyLookupResult(refreshed);
                    if (refreshed.isEmpty() || refreshed.get().source() != KanjiDataSource.ONLINE_API) {
                        showStatusMessage(localizationManager.get("kanji.dialog.onlineFailed"));
                    }
                },
                error -> {
                    if (disposed || reqId != lookupSequence.get()) {
                        return;
                    }
                    LOGGER.warn("Failed to refresh Kanji '{}' online", targetKanji, error);
                    setLoadingState(false);
                    showStatusMessage(localizationManager.get("kanji.dialog.onlineFailed"));
                }
        );
    }

    private void applyLookupResult(Optional<KanjiInfo> resultOpt) {
        setLoadingState(false);
        if (resultOpt.isEmpty()) {
            currentInfo = null;
            strokeOrderView.setStrokePaths(List.of());
            if (mode == PresentationMode.DIALOG) {
                detailsBox.setVisible(false);
                detailsBox.setManaged(false);
            }
            badgeFlow.getChildren().clear();
            showStatusMessage(localizationManager.get("kanji.dialog.notFound"));
            return;
        }

        currentInfo = resultOpt.get();
        renderKanjiInfo(currentInfo);
        detailsBox.setVisible(true);
        detailsBox.setManaged(true);
    }

    private void renderKanjiInfo(KanjiInfo info) {
        boolean dialogMode = mode == PresentationMode.DIALOG;
        boolean viLocale = isVietnameseLocale();

        heroLabel.setText(info.kanji());
        badgeFlow.getChildren().clear();

        if (dialogMode) {
            applySourceBadge(info.source());
            badgeFlow.getChildren().add(sourceBadge);
            if (info.strokes() > 0) {
                strokesBadge.setText(localizationManager.get("kanji.dialog.strokes", info.strokes()));
                badgeFlow.getChildren().add(strokesBadge);
            }
            if (info.jlptLevel() != null) {
                jlptBadge.setText(localizationManager.get("kanji.dialog.jlpt", info.jlptLevel()));
                badgeFlow.getChildren().add(jlptBadge);
            }
            if (info.grade() != null) {
                gradeBadge.setText(localizationManager.get("kanji.dialog.grade", info.grade()));
                badgeFlow.getChildren().add(gradeBadge);
            }
            if (viLocale && !info.hanViet().isEmpty()) {
                hanVietBadge.setText(localizationManager.get(
                        "kanji.dialog.hanViet", String.join(", ", info.hanViet())));
                badgeFlow.getChildren().add(hanVietBadge);
            } else {
                hanVietBadge.setText("");
            }
        } else {
            boolean hasHv = viLocale && !info.hanViet().isEmpty();
            hanVietBadge.setText(hasHv
                    ? localizationManager.get("dictionary.detail.hanVietPrefix", String.join(", ", info.hanViet()))
                    : "");
            hanVietBadge.setVisible(hasHv);
            hanVietBadge.setManaged(hasHv);
            badgeFlow.getChildren().add(hanVietBadge);

            boolean hasJlpt = info.jlptLevel() != null;
            jlptBadge.setText(hasJlpt ? "N" + info.jlptLevel() : "");
            jlptBadge.setVisible(hasJlpt);
            jlptBadge.setManaged(hasJlpt);
            badgeFlow.getChildren().add(jlptBadge);

            boolean hasStrokes = info.strokes() > 0;
            strokesBadge.setText(hasStrokes
                    ? localizationManager.get("dictionary.kanji.strokes", info.strokes())
                    : "");
            strokesBadge.setVisible(hasStrokes);
            strokesBadge.setManaged(hasStrokes);
            badgeFlow.getChildren().add(strokesBadge);

            boolean hasGrade = info.grade() != null && info.grade() > 0;
            gradeBadge.setText(hasGrade
                    ? localizationManager.get("dictionary.kanji.grade", info.grade())
                    : "");
            gradeBadge.setVisible(hasGrade);
            gradeBadge.setManaged(hasGrade);
            badgeFlow.getChildren().add(gradeBadge);
        }

        List<String> strokes = !info.strokePaths().isEmpty()
                ? info.strokePaths()
                : kanjiLookupService.findStrokePaths(info.kanji());
        strokeOrderView.setStrokePaths(strokes);

        String none = dialogMode ? localizationManager.get("common.none") : "-";
        onyomiValueLabel.setText(formatList(info.onyomi(), " / ", none));
        kunyomiValueLabel.setText(formatList(info.kunyomi(), " / ", none));

        String radicalsText;
        if (viLocale) {
            List<String> displayRadicals = info.radicalsVi().isEmpty() ? info.radicals() : info.radicalsVi();
            radicalsText = formatList(displayRadicals, ", ", dialogMode ? none : "");
        } else {
            radicalsText = formatList(info.radicals(), ", ", dialogMode ? none : "");
        }
        radicalsValueLabel.setText(radicalsText);

        boolean hasChips = KanjiRadicalLinkChipHelper.populateRadicalChips(
                radicalsChipsPane,
                info,
                resolveOwnerSupplier(),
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
        radicalsChipsPane.setVisible(hasChips);
        radicalsChipsPane.setManaged(hasChips);
        radicalsValueLabel.setVisible(!hasChips && !radicalsText.isBlank());
        radicalsValueLabel.setManaged(!hasChips && !radicalsText.isBlank());
        if (!dialogMode) {
            boolean showRadicalsBlock = hasChips || !radicalsText.isBlank();
            radicalsBlock.setVisible(showRadicalsBlock);
            radicalsBlock.setManaged(showRadicalsBlock);
        }

        updateMeaningsDisplay();
    }

    private void updateMeaningsDisplay() {
        KanjiInfo info = currentInfo;
        boolean dialogMode = mode == PresentationMode.DIALOG;
        boolean viLocale = isVietnameseLocale();

        toggleEnglishButton.setVisible(viLocale);
        toggleEnglishButton.setManaged(viLocale);
        if (!viLocale) {
            updatingEnglishToggle = true;
            try {
                toggleEnglishButton.setSelected(false);
            } finally {
                updatingEnglishToggle = false;
            }
        }
        if (info == null) {
            return;
        }

        String delimiter = dialogMode ? ", " : "; ";
        String none = localizationManager.get("common.none");
        if (!viLocale) {
            meaningsHeadingLabel.setText(localizationManager.get(
                    dialogMode ? "kanji.dialog.meanings" : "dictionary.detail.meaningsEn"));
            meaningsValueLabel.setText(formatList(info.meanings(), delimiter, dialogMode ? none : ""));
            setInlineEnglishVisible(false, "");
            return;
        }

        String viText = joinList(info.meaningsVi(), delimiter);
        String enText = joinList(info.meanings(), delimiter);
        if (!viText.isBlank()) {
            meaningsHeadingLabel.setText(localizationManager.get(
                    dialogMode ? "kanji.dialog.meanings" : "dictionary.detail.meaningsVi"));
            meaningsValueLabel.setText(viText);
            boolean showEn = toggleEnglishButton.isSelected() && !enText.isBlank();
            setInlineEnglishVisible(showEn, enText);
        } else if (!enText.isBlank()) {
            meaningsHeadingLabel.setText(localizationManager.get(
                    dialogMode ? "kanji.dialog.meanings" : "dictionary.detail.meaningsEnFallback"));
            meaningsValueLabel.setText(dialogMode
                    ? enText + " " + localizationManager.get("kanji.dialog.englishFallbackNote")
                    : enText);
            setInlineEnglishVisible(false, "");
        } else {
            meaningsHeadingLabel.setText(localizationManager.get(
                    dialogMode ? "kanji.dialog.meanings" : "dictionary.detail.meaningsVi"));
            meaningsValueLabel.setText(dialogMode ? none : "");
            setInlineEnglishVisible(false, "");
        }
    }

    private void setInlineEnglishVisible(boolean visible, String text) {
        englishMeaningsTagLabel.setText(visible ? "EN" : "");
        englishMeaningsTagLabel.setVisible(visible);
        englishMeaningsTagLabel.setManaged(visible);
        englishMeaningsValueLabel.setText(visible ? text : "");
        englishMeaningsValueLabel.setVisible(visible);
        englishMeaningsValueLabel.setManaged(visible);
        englishMeaningsBox.setVisible(visible);
        englishMeaningsBox.setManaged(visible);
    }

    private void loadExampleWordsAsync(String kanjiChar) {
        long reqId = exampleWordsSequence.incrementAndGet();
        lastExampleWords = List.of();
        exampleWordsRows.getChildren().clear();
        exampleWordsBox.setVisible(false);
        exampleWordsBox.setManaged(false);

        if (dictionaryLookupService == null || kanjiChar == null || kanjiChar.isBlank()) {
            return;
        }
        int limit = mode == PresentationMode.DIALOG ? 6 : 10;
        backgroundTaskExecutor.runAsync(
                () -> dictionaryLookupService.findWordsContainingKanji(kanjiChar, limit),
                words -> {
                    if (disposed || reqId != exampleWordsSequence.get()) {
                        return;
                    }
                    lastExampleWords = words == null ? List.of() : List.copyOf(words);
                    renderExampleWords(lastExampleWords);
                },
                error -> LOGGER.warn("Failed to load example words for Kanji '{}'", kanjiChar, error)
        );
    }

    private void renderExampleWords(List<DictionaryEntry> words) {
        exampleWordsRows.getChildren().clear();
        if (words == null || words.isEmpty()) {
            exampleWordsBox.setVisible(false);
            exampleWordsBox.setManaged(false);
            return;
        }
        boolean dialogMode = mode == PresentationMode.DIALOG;
        boolean viLocale = isVietnameseLocale();

        for (DictionaryEntry word : words) {
            HBox row = new HBox(dialogMode ? 8 : 10);
            row.setAlignment(Pos.CENTER_LEFT);
            row.getStyleClass().add("dictionary-example-word-row");
            if (!dialogMode) {
                SakuraHoverEffectHelper.installCursorGlow(row);
            }

            VBox textCol = new VBox(2);
            HBox.setHgrow(textCol, Priority.ALWAYS);

            HBox topLine = new HBox(dialogMode ? 6 : 8);
            topLine.setAlignment(Pos.CENTER_LEFT);
            Label termLbl = new Label(word.term());
            termLbl.getStyleClass().addAll("dictionary-cell-term", "japanese-text");
            termLbl.setMinWidth(Region.USE_PREF_SIZE);
            topLine.getChildren().add(termLbl);

            if (!word.reading().isBlank() && !word.reading().equals(word.term())) {
                Label readingLbl = new Label(word.reading());
                readingLbl.getStyleClass().addAll("dictionary-cell-reading", "japanese-text");
                topLine.getChildren().add(readingLbl);
            }
            if (!word.level().isBlank()) {
                Label levelLbl = new Label(word.level());
                levelLbl.getStyleClass().add("dictionary-level-badge");
                levelLbl.setMinWidth(Region.USE_PREF_SIZE);
                topLine.getChildren().add(levelLbl);
            }

            String meaning = viLocale
                    ? (!word.meaningsVi().isEmpty()
                            ? String.join("; ", word.meaningsVi())
                            : String.join("; ", word.meaningsEn()))
                    : (!word.meaningsEn().isEmpty()
                            ? String.join("; ", word.meaningsEn())
                            : localizationManager.get("dictionary.detail.enUnavailableOffline"));
            Label meaningLbl = new Label(meaning);
            meaningLbl.getStyleClass().add("dictionary-cell-meaning");
            meaningLbl.setWrapText(true);
            meaningLbl.setMinHeight(Region.USE_PREF_SIZE);
            SelectableTextHelper.makeSelectable(termLbl, meaningLbl);
            textCol.getChildren().addAll(topLine, meaningLbl);

            HBox rowActions = new HBox(6);
            rowActions.setAlignment(Pos.CENTER_RIGHT);

            if (dialogMode && onOpenRelatedKanji != null) {
                for (String otherKanji : KanjiLookupService.extractUniqueKanji(word.term())) {
                    if (!targetKanji.equals(otherKanji) && kanjiLookupService.hasOfflineKanji(otherKanji)) {
                        Button miniKanjiBtn = new Button(otherKanji);
                        miniKanjiBtn.getStyleClass().addAll("kanji-chip", "japanese-text");
                        miniKanjiBtn.setMinWidth(Region.USE_PREF_SIZE);
                        miniKanjiBtn.setTooltip(new Tooltip(
                                localizationManager.get("kanji.chips.tooltip", otherKanji)));
                        miniKanjiBtn.setOnAction(ev -> onOpenRelatedKanji.accept(otherKanji));
                        rowActions.getChildren().add(miniKanjiBtn);
                    }
                }
            }

            if (onSpeakWord != null || ttsManager != null) {
                Button speakBtn = dialogMode ? new Button() : new Button(localizationManager.get("dictionary.action.listen"));
                if (dialogMode) {
                    speakBtn.getStyleClass().add("radical-speak-button");
                    speakBtn.setGraphic(VectorIconHelper.createIcon(Icon.SPEAKER, 13.0));
                    speakBtn.setTooltip(new Tooltip(localizationManager.get("dictionary.action.listen")));
                    MotionHelper.installTactileFeedback(speakBtn);
                } else {
                    speakBtn.getStyleClass().add("secondary-button");
                    speakBtn.setGraphic(VectorIconHelper.createIcon(Icon.SPEAKER, 13.0));
                    speakBtn.setMinWidth(Region.USE_PREF_SIZE);
                }
                speakBtn.setOnMouseClicked(MouseEvent::consume);
                speakBtn.setOnAction(ev -> {
                    ev.consume();
                    if (onSpeakWord != null) {
                        onSpeakWord.accept(word.term());
                    } else if (ttsManager != null) {
                        speakTermDirectly(word.term());
                    }
                });
                if (ttsManager != null) {
                    speakBtn.getStyleClass().add("tts-split-speak-btn");
                    TtsSpeedDropdownButton speedBtn = new TtsSpeedDropdownButton(
                            ttsManager,
                            localizationManager,
                            backgroundTaskExecutor,
                            dialogMode
                    );
                    HBox speakGroup = new HBox(0, speakBtn, speedBtn);
                    speakGroup.getStyleClass().add("tts-speak-split-group");
                    speakGroup.setAlignment(Pos.CENTER_LEFT);
                    rowActions.getChildren().add(speakGroup);
                } else {
                    rowActions.getChildren().add(speakBtn);
                }
            }

            if (dialogMode) {
                Button copyBtn = new Button();
                copyBtn.getStyleClass().add("radical-speak-button");
                copyBtn.setGraphic(VectorIconHelper.createIcon(Icon.COPY, 13.0));
                copyBtn.setTooltip(new Tooltip(localizationManager.get("common.copy")));
                copyBtn.setOnAction(ev -> {
                    ev.consume();
                    ClipboardContent clip = new ClipboardContent();
                    clip.putString(word.term());
                    Clipboard.getSystemClipboard().setContent(clip);
                });
                MotionHelper.installTactileFeedback(copyBtn);
                rowActions.getChildren().add(copyBtn);
            } else if (onSelectExampleWord != null) {
                row.setOnMouseClicked(event -> {
                    if (event.getTarget() instanceof Button
                            || !event.isStillSincePress()
                            || SelectableTextHelper.hasActiveSelection(row)) {
                        return;
                    }
                    onSelectExampleWord.accept(word);
                });
            }

            row.getChildren().addAll(textCol, rowActions);
            exampleWordsRows.getChildren().add(row);
        }

        exampleWordsBox.setVisible(true);
        exampleWordsBox.setManaged(true);
    }

    private void speakTermDirectly(String term) {
        long gen = ttsGeneration.incrementAndGet();
        backgroundTaskExecutor.runAsync(
                () -> ttsManager.speak(term, TargetLanguage.JA),
                result -> {
                    if (gen == ttsGeneration.get() && result != null
                            && !result.cancelled() && !result.succeeded()) {
                        LOGGER.warn("Kanji example word TTS failed for '{}': {}", term, result.statusCode());
                    }
                },
                err -> {
                    if (gen == ttsGeneration.get()) {
                        LOGGER.warn("Kanji example word TTS threw error for '{}'", term, err);
                    }
                }
        );
    }

    private void configureHeroCopyMenu(String kanji) {
        if (kanji == null || kanji.isBlank()) {
            heroLabel.setContextMenu(null);
            return;
        }
        MenuItem copyItem = new MenuItem(localizationManager.get("common.copy"));
        copyItem.setOnAction(event -> {
            ClipboardContent clip = new ClipboardContent();
            clip.putString(kanji);
            Clipboard.getSystemClipboard().setContent(clip);
        });
        heroLabel.setContextMenu(new ContextMenu(copyItem));
    }

    private void applySourceBadge(KanjiDataSource source) {
        sourceBadge.getStyleClass().removeAll("kanji-badge-offline", "kanji-badge-cache", "kanji-badge-online");
        switch (source) {
            case OFFLINE_DATASET -> {
                sourceBadge.setText(localizationManager.get("kanji.source.offline"));
                sourceBadge.getStyleClass().add("kanji-badge-offline");
            }
            case ONLINE_CACHE -> {
                sourceBadge.setText(localizationManager.get("kanji.source.cache"));
                sourceBadge.getStyleClass().add("kanji-badge-cache");
            }
            case ONLINE_API -> {
                sourceBadge.setText(localizationManager.get("kanji.source.online"));
                sourceBadge.getStyleClass().add("kanji-badge-online");
            }
        }
    }

    private Supplier<Window> resolveOwnerSupplier() {
        return () -> {
            if (ownerSupplier != null) {
                Window provided = ownerSupplier.get();
                if (provided != null) {
                    return provided;
                }
            }
            return getScene() == null ? null : getScene().getWindow();
        };
    }

    private boolean isVietnameseLocale() {
        Locale locale = localizationManager.getLocale();
        return locale == null || "vi".equalsIgnoreCase(locale.getLanguage());
    }

    private static String joinList(List<String> values, String delimiter) {
        if (values == null || values.isEmpty()) {
            return "";
        }
        return String.join(delimiter, values);
    }

    private static String formatList(List<String> values, String delimiter, String fallback) {
        if (values == null || values.isEmpty()) {
            return fallback;
        }
        return String.join(delimiter, values);
    }
}
