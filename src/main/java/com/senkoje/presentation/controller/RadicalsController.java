package com.senkoje.presentation.controller;

import com.senkoje.application.service.CardService;
import com.senkoje.application.service.DeckService;
import com.senkoje.application.service.DictionaryLookupService;
import com.senkoje.application.service.KanjiLookupService;
import com.senkoje.application.service.RadicalService;
import com.senkoje.application.service.RadicalService.FullStudySnapshot;
import com.senkoje.application.service.RadicalService.RadicalCategorySummary;
import com.senkoje.application.service.RadicalService.RadicalDashboardSummary;
import com.senkoje.application.service.RadicalService.RadicalItem;
import com.senkoje.application.service.RadicalService.RadicalQuery;
import com.senkoje.application.service.RadicalService.StudyQuerySnapshot;
import com.senkoje.domain.model.Card;
import com.senkoje.domain.model.CardExample;
import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.DefinitionLanguage;
import com.senkoje.domain.model.KangxiRadical;
import com.senkoje.domain.model.KanjiInfo;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.RadicalCategory;
import com.senkoje.domain.model.RadicalFormula;
import com.senkoje.domain.model.RadicalMasteryStatus;
import com.senkoje.domain.model.RadicalPosition;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.infrastructure.tts.TtsManager;
import com.senkoje.infrastructure.tts.TtsPlaybackResult;
import com.senkoje.presentation.component.KanjiRadicalLinkChipHelper;
import com.senkoje.presentation.component.KanjiStrokeOrderView;
import com.senkoje.presentation.component.RadicalPositionBadgeHelper;
import com.senkoje.presentation.component.RadicalProgressRingView;
import com.senkoje.presentation.i18n.LocalizationManager;
import com.senkoje.presentation.navigation.RefreshableView;
import com.senkoje.presentation.theme.MotionHelper;
import com.senkoje.presentation.theme.SakuraHoverEffectHelper;
import com.senkoje.presentation.theme.SelectableTextHelper;
import com.senkoje.presentation.theme.SmoothScrollHelper;
import com.senkoje.presentation.theme.ThemeManager;
import com.senkoje.presentation.theme.VectorIconHelper;
import com.senkoje.presentation.theme.VectorIconHelper.Icon;
import com.senkoje.presentation.util.BackgroundTaskExecutor;
import com.senkoje.presentation.util.DialogHelper;
import com.senkoje.presentation.view.KanjiDetailDialog;
import com.senkoje.presentation.view.RadicalDetailWindow;
import com.senkoje.presentation.view.RadicalQuickDrillDialog;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import javafx.animation.PauseTransition;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.geometry.Bounds;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import javafx.util.Duration;

/**
 * Bộ điều khiển màn hình học 214 Bộ thủ Khang Hy gọn gàng với 2 tab:
 * - Tab 1 (mặc định): Học bộ thủ (phòng học 2 cột kiểu Kanji tích hợp trực tiếp KanjiStrokeOrderView).
 * - Tab 2: Tổng quan (Bento vòng tròn tiến độ, 6 thẻ chủ đề và thanh Đang mở gần đây).
 */
public class RadicalsController implements RefreshableView {

    /** Hai chế độ hiển thị chính của màn hình 214 Bộ thủ. */
    public enum ViewMode {
        STUDY,
        OVERVIEW
    }

    /** Ba chế độ lọc đơn tầng ở cột trái của tab Học bộ thủ. */
    public enum FilterMode {
        STROKE,
        TOPIC,
        POSITION
    }

    private enum StatusFilter {
        ALL,
        UNLEARNED,
        LEARNING,
        LEARNED
    }

    /** Một lựa chọn hiển thị trong ComboBox lọc động theo chế độ Số nét / Chủ đề / Vị trí. */
    public record FilterOption(String key, Object value) {
        @Override
        public boolean equals(Object o) {
            return o instanceof FilterOption other && Objects.equals(key, other.key);
        }

        @Override
        public int hashCode() {
            return Objects.hashCode(key);
        }
    }

    private static final String ALL_FILTER_KEY = "ALL";
    private static final double DETAIL_PANE_FLOOR_MIN_WIDTH = 460.0;
    private static final double SEARCH_DEBOUNCE_MS = 150.0;
    private static final int SIDEBAR_GRID_COLUMNS = 3;

    private final RadicalService radicalService;
    private final KanjiLookupService kanjiLookupService;
    private final DeckService deckService;
    private final CardService cardService;
    private final LocalizationManager localizationManager;
    private final ThemeManager themeManager;
    private final BackgroundTaskExecutor backgroundTaskExecutor;

    private DictionaryLookupService dictionaryLookupService;
    private TtsManager ttsManager;

    private RadicalProgressRingView progressRingView;
    private KanjiStrokeOrderView strokeOrderView;

    private ViewMode activeViewMode = ViewMode.STUDY;
    private FilterMode activeFilterMode = FilterMode.STROKE;
    private StatusFilter activeStatusFilter = StatusFilter.ALL;
    private FilterOption activeFilterOption = new FilterOption(ALL_FILTER_KEY, null);
    private boolean activeCommonOnly;

    private RadicalItem selectedRadical;
    private RadicalDashboardSummary latestSummary;
    private List<RadicalItem> latestStudyItems = List.of();
    private List<RadicalItem> latestGroupItems = List.of();

    private final Map<Integer, VBox> studyTileNodes = new LinkedHashMap<>();
    private final AtomicLong querySequence = new AtomicLong(0L);
    private final AtomicLong allKanjiSequence = new AtomicLong(0L);
    private final AtomicLong ttsPlaybackGeneration = new AtomicLong(0L);

    private int currentAllKanjiRadicalNumber = -1;
    private int currentRadicalTotalKanjiCount;
    private boolean allRadicalKanjiExpanded;

    private PauseTransition searchDebounce;
    private PauseTransition statusAutoHide;
    private boolean updatingControls;

    @FXML
    private VBox rootPane;

    @FXML
    private Label titleLabel;

    @FXML
    private Label subtitleLabel;

    @FXML
    private Label masterySummaryPill;

    @FXML
    private Button startReviewButton;

    @FXML
    private Button studyTabButton;

    @FXML
    private Button overviewTabButton;

    @FXML
    private Label statusMessageLabel;

    @FXML
    private StackPane tabContentHost;

    // Tab 1: Học bộ thủ
    @FXML
    private SplitPane studySplitPane;

    @FXML
    private VBox studyLeftPane;

    @FXML
    private Label studyProgressLabel;

    @FXML
    private Label studyResultCountLabel;

    @FXML
    private ProgressBar studyProgressBar;

    @FXML
    private TextField studySearchField;

    @FXML
    private ToggleButton commonOnlyToggleBtn;

    @FXML
    private Button filterModeStrokeBtn;

    @FXML
    private Button filterModeTopicBtn;

    @FXML
    private Button filterModePositionBtn;

    @FXML
    private ComboBox<FilterOption> studyFilterComboBox;

    @FXML
    private Button groupMarkLearnedButton;

    @FXML
    private Button statusFilterAllBtn;

    @FXML
    private Button statusFilterUnlearnedBtn;

    @FXML
    private Button statusFilterLearningBtn;

    @FXML
    private Button statusFilterLearnedBtn;

    @FXML
    private ScrollPane studyListScrollPane;

    @FXML
    private GridPane studyTileGridPane;

    @FXML
    private Label studyEmptyLabel;

    @FXML
    private ScrollPane studyDetailScrollPane;

    @FXML
    private VBox studyDetailBox;

    @FXML
    private Label studyHeroGlyphLabel;

    @FXML
    private FlowPane studyVariantsPane;

    @FXML
    private Label studyHeroTitleLabel;

    @FXML
    private Label studyHeroStrokeBadge;

    @FXML
    private HBox studyPositionBadgeBox;

    @FXML
    private Canvas studyPositionMiniCanvas;

    @FXML
    private Label studyHeroPositionLabel;

    @FXML
    private HBox studyMeaningRow;

    @FXML
    private Label studyMeaningPrefixLabel;

    @FXML
    private Label studyMeaningValueLabel;

    @FXML
    private ToggleButton studyToggleEnglishButton;

    @FXML
    private Label studyMeaningEnLabel;

    @FXML
    private Label studyReadingPrefixLabel;

    @FXML
    private Label studyReadingValueLabel;

    @FXML
    private Button studySpeakReadingButton;

    @FXML
    private Button studyToggleLearnedButton;

    @FXML
    private Button studyAddToDeckButton;

    @FXML
    private Button studyPopOutButton;

    @FXML
    private VBox studyMnemonicCard;

    @FXML
    private Label studyMnemonicHeadingLabel;

    @FXML
    private Label studyMnemonicValueLabel;

    @FXML
    private VBox studyFormulasCard;

    @FXML
    private Label studyFormulasHeadingLabel;

    @FXML
    private FlowPane studyFormulasPane;

    @FXML
    private VBox studyStrokeOrderHost;

    @FXML
    private Label studyExampleKanjiHeadingLabel;

    @FXML
    private Button studyShowAllKanjiButton;

    @FXML
    private FlowPane studyExampleKanjiPane;

    @FXML
    private FlowPane studyAllRadicalKanjiPane;

    // Tab 2: Tổng quan (Bento)
    @FXML
    private ScrollPane overviewScrollPane;

    @FXML
    private VBox overviewContentBox;

    @FXML
    private Label progressCardTitleLabel;

    @FXML
    private StackPane progressRingHost;

    @FXML
    private Label masteredLegendLabel;

    @FXML
    private Label masteredCountValueLabel;

    @FXML
    private Label learningLegendLabel;

    @FXML
    private Label learningCountValueLabel;

    @FXML
    private Label unlearnedLegendLabel;

    @FXML
    private Label unlearnedCountValueLabel;

    @FXML
    private Label learningCardTitleLabel;

    @FXML
    private Label learningBigCountLabel;

    @FXML
    private Label learningCardCaptionLabel;

    @FXML
    private Button continueLearningLink;

    @FXML
    private VBox milestoneCardBox;

    @FXML
    private Label milestoneCardTitleLabel;

    @FXML
    private Label milestoneCountLabel;

    @FXML
    private ProgressBar milestoneProgressBar;

    @FXML
    private Label milestoneCaptionLabel;

    @FXML
    private Button syncCommonRadicalsDeckButton;

    @FXML
    private VBox collectionsSectionBox;

    @FXML
    private Label collectionsHeadingLabel;

    @FXML
    private GridPane categoryGridPane;

    @FXML
    private HBox recentBarBox;

    @FXML
    private Label recentHeadingLabel;

    @FXML
    private FlowPane recentPillsPane;

    /**
     * Khởi tạo bộ điều khiển màn hình 214 Bộ thủ Khang Hy bằng tiêm phụ thuộc qua hàm khởi tạo.
     */
    public RadicalsController(
            RadicalService radicalService,
            KanjiLookupService kanjiLookupService,
            DeckService deckService,
            CardService cardService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor
    ) {
        this.radicalService = Objects.requireNonNull(radicalService, "radicalService must not be null");
        this.kanjiLookupService = Objects.requireNonNull(kanjiLookupService, "kanjiLookupService must not be null");
        this.deckService = Objects.requireNonNull(deckService, "deckService must not be null");
        this.cardService = Objects.requireNonNull(cardService, "cardService must not be null");
        this.localizationManager = Objects.requireNonNull(localizationManager, "localizationManager must not be null");
        this.themeManager = Objects.requireNonNull(themeManager, "themeManager must not be null");
        this.backgroundTaskExecutor = Objects.requireNonNull(
                backgroundTaskExecutor, "backgroundTaskExecutor must not be null");
    }

    /**
     * Tiêm tùy chọn dịch vụ tra cứu từ điển để hộp thoại KanjiDetailDialog hiển thị thêm ví dụ từ vựng.
     *
     * @param dictionaryLookupService dịch vụ tra cứu từ điển song ngữ
     */
    public void setDictionaryLookupService(DictionaryLookupService dictionaryLookupService) {
        this.dictionaryLookupService = dictionaryLookupService;
    }

    /**
     * Tiêm tùy chọn trình phát âm TTS ngoại tuyến để phát âm cách đọc tiếng Nhật của từng bộ thủ.
     *
     * @param ttsManager trình quản lý phát âm TTS ngoại tuyến
     */
    public void setTtsManager(TtsManager ttsManager) {
        this.ttsManager = ttsManager;
        if (studySpeakReadingButton != null) {
            studySpeakReadingButton.setDisable(ttsManager == null);
        }
    }

    @FXML
    private void initialize() {
        setupCustomComponents();
        setupFilterControls();
        setupIconsAndPolish();
        setupSelectableLabels();
        setupKeyboardNavigation();
        bindLocalizedLabels();

        applyThemeToCanvasComponents();
        themeManager.themeProperty().addListener((obs, oldVal, newVal) -> applyThemeToCanvasComponents());
        localizationManager.localeProperty().addListener((obs, oldLocale, newLocale) -> onLocaleChanged());

        SakuraHoverEffectHelper.installScrollPaneAutoMinWidth(
                studyDetailScrollPane, studyDetailBox, DETAIL_PANE_FLOOR_MIN_WIDTH);
        SmoothScrollHelper.install(studyListScrollPane);
        SmoothScrollHelper.install(studyDetailScrollPane);
        SmoothScrollHelper.install(overviewScrollPane);
        MotionHelper.installSmoothDropdown(studyFilterComboBox);

        switchViewMode(ViewMode.STUDY, false);
        refresh();
    }

    @Override
    public void refresh() {
        loadAllAsync(true);
    }

    /**
     * Trả về chế độ tab đang kích hoạt (STUDY hoặc OVERVIEW).
     *
     * @return chế độ hiển thị hiện tại
     */
    public ViewMode getActiveViewMode() {
        return activeViewMode;
    }

    /**
     * Trả về chế độ lọc hiện tại ở cột trái (STROKE, TOPIC hoặc POSITION).
     *
     * @return chế độ lọc hiện tại
     */
    public FilterMode getActiveFilterMode() {
        return activeFilterMode;
    }

    /**
     * Trả về bộ thủ đang được chọn trong phòng học.
     *
     * @return bộ thủ đang chọn hoặc null nếu chưa nạp xong
     */
    public RadicalItem getSelectedRadical() {
        return selectedRadical;
    }

    /**
     * Trả về thành phần KanjiStrokeOrderView được nhúng trực tiếp trong cột chi tiết (phục vụ kiểm thử UI).
     *
     * @return thành phần hiển thị thứ tự nét và bảng luyện viết tay
     */
    public KanjiStrokeOrderView getStrokeOrderView() {
        return strokeOrderView;
    }

    /**
     * Chuyển sang Tab 1: Học bộ thủ (mặc định).
     */
    @FXML
    public void handleShowStudyTab() {
        switchViewMode(ViewMode.STUDY, true);
    }

    /**
     * Chuyển sang Tab 2: Tổng quan tiến độ Bento.
     */
    @FXML
    public void handleShowOverviewTab() {
        switchViewMode(ViewMode.OVERVIEW, true);
    }

    /**
     * Mở hộp thoại Ôn tập nhanh (Radical Quick Drill - 10 câu hỏi gợi nhớ chủ động)
     * và tự động làm mới tiến độ học sau khi hoàn thành.
     */
    @FXML
    public void handleStartReview() {
        Window owner = rootPane == null || rootPane.getScene() == null ? null : rootPane.getScene().getWindow();
        RadicalQuickDrillDialog.show(
                owner,
                latestStudyItems,
                radicalService,
                kanjiLookupService,
                dictionaryLookupService,
                ttsManager,
                localizationManager,
                themeManager,
                backgroundTaskExecutor,
                this::openAddToDeckForRadical,
                () -> loadAllAsync(false)
        );
    }

    /**
     * Chuyển từ thẻ "Cần ôn / Đang học" trên tab Tổng quan sang tab Học bộ thủ ưu tiên các bộ đang học.
     */
    @FXML
    public void handleContinueLearning() {
        boolean hasLearning = latestSummary != null && latestSummary.learningCount() > 0;
        activeStatusFilter = hasLearning ? StatusFilter.LEARNING : StatusFilter.UNLEARNED;
        setCommonOnlyState(false);
        updateStatusPillStyles();
        switchViewMode(ViewMode.STUDY, true);
        SmoothScrollHelper.resetToTop(studyListScrollPane);
        reloadStudyListAsync(true);
    }

    /**
     * Nhấp vào thẻ mục tiêu bộ thủ phổ biến trên Tab 2 để nhảy thẳng sang Tab 1 với bộ lọc Phổ biến bật sẵn
     * (bỏ qua nếu người dùng nhấp trực tiếp vào nút đồng bộ bộ thẻ FSRS nằm bên trong thẻ).
     */
    @FXML
    public void handleOpenCommonRadicals(MouseEvent event) {
        if (event != null && isDescendantOf(event.getTarget(), syncCommonRadicalsDeckButton)) {
            return;
        }
        openCommonRadicalsInStudy();
    }

    /**
     * Tạo hoặc đồng bộ một chạm bộ thẻ FSRS-6 cho toàn bộ bộ thủ phổ biến (bỏ qua thẻ trùng tự động).
     */
    @FXML
    public void handleSyncCommonRadicalsDeck(ActionEvent event) {
        if (event != null) {
            event.consume();
        }
        if (syncCommonRadicalsDeckButton != null) {
            syncCommonRadicalsDeckButton.setDisable(true);
        }
        backgroundTaskExecutor.runAsync(
                this::syncCommonRadicalsDeck,
                result -> {
                    if (syncCommonRadicalsDeckButton != null) {
                        syncCommonRadicalsDeckButton.setDisable(false);
                    }
                    if (result.addedCount() > 0) {
                        showLocalizedStatus("radicals.status.commonDeckSynced", false,
                                result.deck().title(), result.addedCount(), result.skippedCount());
                    } else {
                        showLocalizedStatus("radicals.status.commonDeckAlreadySynced", false,
                                result.deck().title(), result.skippedCount());
                    }
                },
                error -> {
                    if (syncCommonRadicalsDeckButton != null) {
                        syncCommonRadicalsDeckButton.setDisable(false);
                    }
                    showLocalizedStatus("radicals.status.saveFailed", true);
                }
        );
    }

    /**
     * Tạo mới hoặc đồng bộ bộ thẻ FSRS-6 cho tất cả bộ thủ phổ biến với cơ chế chống trùng lặp thẻ.
     *
     * @return kết quả đồng bộ gồm bộ thẻ đích, số thẻ mới thêm và số thẻ trùng đã bỏ qua
     */
    public CommonDeckSyncResult syncCommonRadicalsDeck() {
        String viTitle = "214 Bộ thủ - Bộ phổ biến";
        String enTitle = "Common Kangxi Radicals";
        String desiredTitle = localizationManager.get("radicals.commonDeck.title");
        String description = localizationManager.get("radicals.commonDeck.description");

        Deck targetDeck = deckService.listAllDecks().stream()
                .filter(deck -> deck.title() != null
                        && (deck.title().equalsIgnoreCase(desiredTitle)
                                || deck.title().equalsIgnoreCase(viTitle)
                                || deck.title().equalsIgnoreCase(enTitle)))
                .findFirst()
                .orElseGet(() -> deckService.createDeck(
                        desiredTitle,
                        TargetLanguage.JA,
                        isVietnameseLocale() ? DefinitionLanguage.VI : DefinitionLanguage.EN,
                        ProficiencyLevel.JLPT_N5,
                        description
                ));

        Set<String> existingTerms = new LinkedHashSet<>();
        for (Card existing : cardService.listCardsByDeck(targetDeck.id())) {
            if (existing.term() != null && !existing.term().isBlank()) {
                existingTerms.add(existing.term().trim());
            }
        }

        List<RadicalItem> commonItems = radicalService.queryRadicals(
                new RadicalQuery(null, null, null, null, true, ""));
        int added = 0;
        int skipped = 0;
        for (RadicalItem item : commonItems) {
            KangxiRadical radical = item.radical();
            if (existingTerms.contains(radical.symbol())) {
                skipped++;
                continue;
            }
            CardEditorDialog.CardPrefillData prefill = buildRadicalCardPrefill(radical);
            cardService.createCard(
                    targetDeck.id(),
                    prefill.cardType(),
                    prefill.term(),
                    prefill.reading(),
                    prefill.meaning(),
                    prefill.partOfSpeech(),
                    ProficiencyLevel.JLPT_N5,
                    null,
                    "",
                    List.of(),
                    prefill.examples()
            );
            existingTerms.add(radical.symbol());
            added++;
        }
        return new CommonDeckSyncResult(targetDeck, added, skipped);
    }

    /** Kết quả tạo/đồng bộ bộ thẻ FSRS-6 cho nhóm bộ thủ phổ biến. */
    public record CommonDeckSyncResult(Deck deck, int addedCount, int skippedCount) {
    }

    private static boolean isDescendantOf(Object target, Node ancestor) {
        if (ancestor == null || !(target instanceof Node node)) {
            return false;
        }
        Node cursor = node;
        while (cursor != null) {
            if (cursor == ancestor) {
                return true;
            }
            cursor = cursor.getParent();
        }
        return false;
    }

    /**
     * Chuyển sang Tab 1 và kích hoạt bộ lọc chỉ hiển thị các bộ thủ phổ biến.
     */
    public void openCommonRadicalsInStudy() {
        this.activeFilterMode = FilterMode.STROKE;
        this.activeStatusFilter = StatusFilter.ALL;
        setCommonOnlyState(true);
        updateFilterModePillStyles();
        updateStatusPillStyles();
        clearSearchSilently();
        populateFilterComboBox(FilterMode.STROKE, ALL_FILTER_KEY);
        switchViewMode(ViewMode.STUDY, true);
        SmoothScrollHelper.resetToTop(studyListScrollPane);
        reloadStudyListAsync(true);
    }

    /**
     * Bật hoặc tắt bộ lọc chỉ hiển thị các bộ thủ phổ biến trên thanh bên Tab 1.
     */
    @FXML
    public void handleToggleCommonOnly() {
        if (updatingControls) {
            return;
        }
        activeCommonOnly = commonOnlyToggleBtn != null && commonOnlyToggleBtn.isSelected();
        SmoothScrollHelper.resetToTop(studyListScrollPane);
        reloadStudyListAsync(true);
    }

    @FXML
    public void handleSelectStrokeFilterMode() {
        selectFilterMode(FilterMode.STROKE);
    }

    @FXML
    public void handleSelectTopicFilterMode() {
        selectFilterMode(FilterMode.TOPIC);
    }

    @FXML
    public void handleSelectPositionFilterMode() {
        selectFilterMode(FilterMode.POSITION);
    }

    @FXML
    public void handleStatusFilterAll() {
        selectStatusFilter(StatusFilter.ALL);
    }

    @FXML
    public void handleStatusFilterUnlearned() {
        selectStatusFilter(StatusFilter.UNLEARNED);
    }

    @FXML
    public void handleStatusFilterLearning() {
        selectStatusFilter(StatusFilter.LEARNING);
    }

    @FXML
    public void handleStatusFilterLearned() {
        selectStatusFilter(StatusFilter.LEARNED);
    }

    /**
     * Bật hoặc tắt hiển thị nghĩa tiếng Anh nội tuyến ngay trên dòng Nghĩa của thẻ Hero.
     */
    @FXML
    public void handleToggleEnglishMeaning() {
        updateEnglishMeaningVisibility();
    }

    /**
     * Chuyển vòng 3 trạng thái (Chưa học -> Đang học -> Đã học -> Chưa học) cho bộ thủ đang chọn
     * và đồng bộ tức thì toàn bộ màn hình cùng các cửa sổ nổi đang mở.
     */
    @FXML
    public void handleToggleSelectedLearned() {
        if (selectedRadical == null) {
            return;
        }
        int targetNumber = selectedRadical.radical().number();

        backgroundTaskExecutor.runAsync(
                () -> {
                    radicalService.toggleStatus(targetNumber);
                    return radicalService.findByNumber(targetNumber).orElse(null);
                },
                updated -> {
                    if (updated != null) {
                        selectedRadical = updated;
                        renderSelectedRadicalDetail(updated);
                        RadicalDetailWindow.syncMasteryStatus(updated.radical().number(), updated.status());
                    }
                    loadAllAsync(false);
                },
                error -> showLocalizedStatus("radicals.status.updateFailed", true)
        );
    }

    /**
     * Đánh dấu hàng loạt cả nhóm đang lọc (ví dụ toàn bộ 6 bộ 1 nét) là Đã học hoặc Đặt lại Chưa học.
     */
    @FXML
    public void handleToggleGroupLearned() {
        if (latestGroupItems == null || latestGroupItems.isEmpty() || isAllFilterSelected()) {
            return;
        }
        boolean allLearned = latestGroupItems.stream()
                .allMatch(item -> item.status() == RadicalMasteryStatus.MASTERED);
        RadicalMasteryStatus nextStatus = allLearned
                ? RadicalMasteryStatus.UNLEARNED
                : RadicalMasteryStatus.MASTERED;
        List<Integer> groupNumbers = latestGroupItems.stream()
                .map(item -> item.radical().number())
                .toList();

        backgroundTaskExecutor.runAsync(
                () -> {
                    radicalService.markBatchStatus(groupNumbers, nextStatus);
                    return null;
                },
                ignored -> loadAllAsync(false),
                error -> showLocalizedStatus("radicals.status.updateFailed", true)
        );
    }

    /**
     * Mở hộp thoại Thêm vào bộ thẻ FSRS-6 với dữ liệu điền sẵn từ bộ thủ đang chọn.
     */
    @FXML
    public void handleAddSelectedToDeck() {
        if (selectedRadical == null) {
            return;
        }
        openAddToDeckForRadical(selectedRadical.radical());
    }

    /**
     * Phát âm cách đọc tiếng Nhật (Kana chính trước dấu "/") của bộ thủ đang chọn qua TtsManager trên luồng nền.
     */
    @FXML
    public void handleSpeakSelectedRadical() {
        if (selectedRadical == null || ttsManager == null) {
            return;
        }
        String kana = selectedRadical.radical().primaryJapaneseKanaReading();
        if (kana == null || kana.isBlank()) {
            return;
        }
        long generation = ttsPlaybackGeneration.incrementAndGet();
        backgroundTaskExecutor.runAsync(
                () -> ttsManager.speak(kana, TargetLanguage.JA),
                result -> handleRadicalTtsResult(generation, result),
                error -> {
                    if (generation == ttsPlaybackGeneration.get()) {
                        showLocalizedStatus("tts.status.playbackFailed", true);
                    }
                }
        );
    }

    private void handleRadicalTtsResult(long generation, TtsPlaybackResult result) {
        if (generation != ttsPlaybackGeneration.get() || result == null) {
            return;
        }
        if (!result.cancelled() && !result.succeeded()) {
            showLocalizedStatus(result.statusCode(), true);
        }
    }

    /**
     * Mở rộng hoặc thu gọn danh sách toàn bộ chữ Jouyou Kanji có chứa bộ thủ đang chọn.
     */
    @FXML
    public void handleToggleShowAllKanji() {
        if (selectedRadical == null || studyShowAllKanjiButton == null || studyAllRadicalKanjiPane == null) {
            return;
        }
        if (allRadicalKanjiExpanded) {
            allRadicalKanjiExpanded = false;
            studyAllRadicalKanjiPane.setVisible(false);
            studyAllRadicalKanjiPane.setManaged(false);
            updateShowAllKanjiButtonText();
            return;
        }

        allRadicalKanjiExpanded = true;
        updateShowAllKanjiButtonText();
        KangxiRadical radical = selectedRadical.radical();
        long reqId = allKanjiSequence.incrementAndGet();
        List<String> glyphs = radical.allGlyphs();

        backgroundTaskExecutor.runAsync(
                () -> kanjiLookupService.findKanjiByRadical(radical.number(), glyphs, 500),
                kanjiList -> {
                    if (reqId != allKanjiSequence.get()
                            || selectedRadical == null
                            || selectedRadical.radical().number() != radical.number()) {
                        return;
                    }
                    studyAllRadicalKanjiPane.getChildren().clear();
                    for (KanjiInfo info : kanjiList) {
                        studyAllRadicalKanjiPane.getChildren().add(
                                KanjiRadicalLinkChipHelper.createKanjiWithJlptChip(info, this::openKanjiDialog));
                    }
                    boolean show = allRadicalKanjiExpanded && !kanjiList.isEmpty();
                    studyAllRadicalKanjiPane.setVisible(show);
                    studyAllRadicalKanjiPane.setManaged(show);
                },
                error -> { }
        );
    }

    /**
     * Tách bộ thủ đang học ra cửa sổ nổi độc lập (hỗ trợ mở song song nhiều bộ thủ giống KanjiDetailDialog).
     */
    @FXML
    public void handlePopOutSelectedRadical() {
        if (selectedRadical == null) {
            return;
        }
        Window owner = rootPane.getScene() == null ? null : rootPane.getScene().getWindow();
        RadicalDetailWindow.show(
                owner,
                selectedRadical,
                radicalService,
                kanjiLookupService,
                dictionaryLookupService,
                ttsManager,
                localizationManager,
                themeManager,
                backgroundTaskExecutor,
                this::openAddToDeckForRadical,
                () -> loadAllAsync(false)
        );
    }

    private void openAddToDeckForRadical(KangxiRadical radical) {
        if (radical == null) {
            return;
        }
        CardEditorDialog.CardPrefillData prefill = buildRadicalCardPrefill(radical);
        backgroundTaskExecutor.runAsync(
                deckService::listAllDecks,
                decks -> openAddToDeckDialog(decks, prefill),
                error -> showLocalizedStatus("radicals.status.saveFailed", true)
        );
    }

    /**
     * Chuyển chế độ lọc đơn tầng (Số nét / Chủ đề / Vị trí) và cập nhật danh sách lựa chọn trong ComboBox.
     *
     * @param mode chế độ lọc mục tiêu
     */
    public void selectFilterMode(FilterMode mode) {
        if (mode == null) {
            return;
        }
        this.activeFilterMode = mode;
        updateFilterModePillStyles();
        populateFilterComboBox(mode, ALL_FILTER_KEY);
        SmoothScrollHelper.resetToTop(studyListScrollPane);
        reloadStudyListAsync(true);
    }

    /**
     * Chuyển nhanh sang lọc theo một số nét cụ thể (1..17) hoặc null cho Tất cả nét.
     *
     * @param strokeCount số nét cần lọc (1..17) hoặc null
     */
    public void selectStrokeCount(Integer strokeCount) {
        this.activeFilterMode = FilterMode.STROKE;
        updateFilterModePillStyles();
        String key = (strokeCount == null || strokeCount <= 0) ? ALL_FILTER_KEY : "STROKE_" + strokeCount;
        populateFilterComboBox(FilterMode.STROKE, key);
        SmoothScrollHelper.resetToTop(studyListScrollPane);
        reloadStudyListAsync(true);
    }

    /**
     * Chuyển từ Tab 2 (Tổng quan) hoặc lời gọi ngoài sang Tab 1 lọc theo một chủ đề cụ thể.
     *
     * @param category chủ đề bộ thủ cần mở
     */
    public void openTopicInStudy(RadicalCategory category) {
        this.activeFilterMode = FilterMode.TOPIC;
        this.activeStatusFilter = StatusFilter.ALL;
        setCommonOnlyState(false);
        updateFilterModePillStyles();
        updateStatusPillStyles();
        clearSearchSilently();
        String key = category == null ? ALL_FILTER_KEY : category.name();
        populateFilterComboBox(FilterMode.TOPIC, key);
        switchViewMode(ViewMode.STUDY, true);
        SmoothScrollHelper.resetToTop(studyListScrollPane);
        reloadStudyListAsync(true);
    }

    /**
     * Mở một bộ thủ cụ thể ngay trong Tab 1 (ví dụ khi nhấp từ thanh Đang mở gần đây trên Tab 2).
     *
     * @param item bản ghi bộ thủ cần hiển thị
     */
    public void openRadicalInStudy(RadicalItem item) {
        if (item == null) {
            return;
        }
        this.activeFilterMode = FilterMode.STROKE;
        this.activeStatusFilter = StatusFilter.ALL;
        setCommonOnlyState(false);
        updateFilterModePillStyles();
        updateStatusPillStyles();
        clearSearchSilently();
        populateFilterComboBox(FilterMode.STROKE, ALL_FILTER_KEY);
        switchViewMode(ViewMode.STUDY, true);
        selectRadical(item);
        reloadStudyListAsync(false);
    }

    /**
     * Chọn một bộ thủ để hiển thị đầy đủ nghĩa, mẹo nhớ, công thức ghép chữ, thứ tự nét viết
     * và ghi nhận vào danh sách Đang mở gần đây.
     *
     * @param item bộ thủ cần chọn
     */
    public void selectRadical(RadicalItem item) {
        if (item == null) {
            return;
        }
        this.selectedRadical = item;
        renderSelectedRadicalDetail(item);
        updateStudyTileSelectionStyles(item.radical().number());
        SmoothScrollHelper.resetToTop(studyDetailScrollPane);

        int radicalNumber = item.radical().number();
        backgroundTaskExecutor.runAsync(
                () -> {
                    radicalService.recordViewed(radicalNumber);
                    return radicalService.getDashboardSummary();
                },
                summary -> {
                    latestSummary = summary;
                    renderDashboardSummary(summary);
                },
                error -> {
                    // Không làm gián đoạn thao tác học nếu ghi nhận lịch sử xem gần đây gặp sự cố nhỏ
                }
        );
    }

    private void selectStatusFilter(StatusFilter statusFilter) {
        this.activeStatusFilter = statusFilter;
        updateStatusPillStyles();
        SmoothScrollHelper.resetToTop(studyListScrollPane);
        reloadStudyListAsync(true);
    }

    private void setupCustomComponents() {
        this.progressRingView = new RadicalProgressRingView();
        progressRingHost.getChildren().setAll(progressRingView);

        this.strokeOrderView = new KanjiStrokeOrderView(localizationManager);
        this.strokeOrderView.setId("radicalStrokeOrderView");
        this.strokeOrderView.setUnavailableMessage(localizationManager.get("radicals.stroke.unavailable"));
        studyStrokeOrderHost.getChildren().setAll(strokeOrderView);
    }

    private void setupFilterControls() {
        studyFilterComboBox.setCellFactory(list -> new ListCell<>() {
            @Override
            protected void updateItem(FilterOption item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : formatFilterOption(item));
            }
        });
        studyFilterComboBox.setButtonCell(new ListCell<>() {
            @Override
            protected void updateItem(FilterOption item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? formatFilterOption(new FilterOption(ALL_FILTER_KEY, null)) : formatFilterOption(item));
            }
        });
        studyFilterComboBox.valueProperty().addListener((obs, oldVal, newVal) -> {
            if (!updatingControls && newVal != null) {
                activeFilterOption = newVal;
                SmoothScrollHelper.resetToTop(studyListScrollPane);
                reloadStudyListAsync(true);
            }
        });

        searchDebounce = new PauseTransition(Duration.millis(SEARCH_DEBOUNCE_MS));
        searchDebounce.setOnFinished(event -> {
            SmoothScrollHelper.resetToTop(studyListScrollPane);
            reloadStudyListAsync(true);
        });

        studySearchField.textProperty().addListener((obs, oldVal, newVal) -> {
            if (!updatingControls) {
                searchDebounce.playFromStart();
            }
        });

        populateFilterComboBox(FilterMode.STROKE, ALL_FILTER_KEY);
        updateFilterModePillStyles();
        updateStatusPillStyles();
    }

    private void clearSearchSilently() {
        if (searchDebounce != null) {
            searchDebounce.stop();
        }
        updatingControls = true;
        try {
            if (studySearchField != null) {
                studySearchField.setText("");
            }
        } finally {
            updatingControls = false;
        }
    }

    private void setCommonOnlyState(boolean commonOnly) {
        this.activeCommonOnly = commonOnly;
        if (commonOnlyToggleBtn != null) {
            updatingControls = true;
            try {
                commonOnlyToggleBtn.setSelected(commonOnly);
            } finally {
                updatingControls = false;
            }
        }
    }

    private void populateFilterComboBox(FilterMode mode, String targetKey) {
        List<FilterOption> options = new ArrayList<>();
        options.add(new FilterOption(ALL_FILTER_KEY, null));

        switch (mode) {
            case STROKE -> {
                for (int s = 1; s <= 17; s++) {
                    options.add(new FilterOption("STROKE_" + s, s));
                }
            }
            case TOPIC -> {
                for (RadicalCategory cat : RadicalCategory.values()) {
                    options.add(new FilterOption(cat.name(), cat));
                }
            }
            case POSITION -> {
                for (RadicalPosition pos : List.of(
                        RadicalPosition.HEN,
                        RadicalPosition.TSUKURI,
                        RadicalPosition.KANMURI,
                        RadicalPosition.ASHI,
                        RadicalPosition.TARE,
                        RadicalPosition.NYO,
                        RadicalPosition.KAMAE,
                        RadicalPosition.STANDALONE)) {
                    options.add(new FilterOption(pos.name(), pos));
                }
            }
        }

        FilterOption selected = options.stream()
                .filter(opt -> opt.key().equals(targetKey))
                .findFirst()
                .orElse(options.getFirst());

        updatingControls = true;
        try {
            studyFilterComboBox.getItems().setAll(options);
            studyFilterComboBox.setValue(selected);
            activeFilterOption = selected;
        } finally {
            updatingControls = false;
        }
    }

    private void setupIconsAndPolish() {
        continueLearningLink.setGraphic(VectorIconHelper.createIcon(Icon.ARROW_RIGHT, 13.0, "vector-icon-accent"));
        continueLearningLink.setContentDisplay(ContentDisplay.RIGHT);

        studyAddToDeckButton.setGraphic(VectorIconHelper.createIcon(Icon.PLUS, 13.0));
        studyAddToDeckButton.setContentDisplay(ContentDisplay.LEFT);

        studyPopOutButton.setGraphic(VectorIconHelper.createIcon(Icon.EXTERNAL_LINK, 13.0));
        studyPopOutButton.setContentDisplay(ContentDisplay.LEFT);

        if (studySpeakReadingButton != null) {
            studySpeakReadingButton.setGraphic(VectorIconHelper.createIcon(Icon.SPEAKER, 14.0));
            studySpeakReadingButton.setTooltip(new Tooltip(localizationManager.get("radicals.action.listenTooltip")));
            studySpeakReadingButton.setDisable(ttsManager == null);
            MotionHelper.installTactileFeedback(studySpeakReadingButton);
        }
        if (studyShowAllKanjiButton != null) {
            MotionHelper.installTactileFeedback(studyShowAllKanjiButton);
        }
        if (syncCommonRadicalsDeckButton != null) {
            syncCommonRadicalsDeckButton.setGraphic(VectorIconHelper.createIcon(Icon.PLUS, 12.0, "vector-icon-accent"));
            syncCommonRadicalsDeckButton.setContentDisplay(ContentDisplay.LEFT);
            syncCommonRadicalsDeckButton.setTooltip(new Tooltip(
                    localizationManager.get("radicals.action.syncCommonDeckTooltip")));
            MotionHelper.installTactileFeedback(syncCommonRadicalsDeckButton);
        }

        MotionHelper.installTactileFeedback(startReviewButton);
        MotionHelper.installTactileFeedback(studyTabButton);
        MotionHelper.installTactileFeedback(overviewTabButton);
        MotionHelper.installTactileFeedback(filterModeStrokeBtn);
        MotionHelper.installTactileFeedback(filterModeTopicBtn);
        MotionHelper.installTactileFeedback(filterModePositionBtn);
        MotionHelper.installTactileFeedback(statusFilterAllBtn);
        MotionHelper.installTactileFeedback(statusFilterUnlearnedBtn);
        MotionHelper.installTactileFeedback(statusFilterLearningBtn);
        MotionHelper.installTactileFeedback(statusFilterLearnedBtn);
        MotionHelper.installTactileFeedback(commonOnlyToggleBtn);
        MotionHelper.installTactileFeedback(groupMarkLearnedButton);
        MotionHelper.installTactileFeedback(studyToggleLearnedButton);
        MotionHelper.installTactileFeedback(studyAddToDeckButton);
        MotionHelper.installTactileFeedback(studyPopOutButton);
        MotionHelper.installTactileFeedback(studyToggleEnglishButton);

        Region learningFilterDot = new Region();
        learningFilterDot.getStyleClass().addAll("radical-tile-dot", "radical-dot-learning");
        statusFilterLearningBtn.setGraphic(learningFilterDot);
        statusFilterLearningBtn.setContentDisplay(ContentDisplay.LEFT);
        statusFilterLearningBtn.setGraphicTextGap(4.0);

        studyToggleEnglishButton.setTooltip(new Tooltip(localizationManager.get("radicals.study.toggleEnglishTooltip")));
        studyToggleLearnedButton.setTooltip(new Tooltip(localizationManager.get("radicals.action.cycleStatusTooltip")));
        commonOnlyToggleBtn.setTooltip(new Tooltip(localizationManager.get("radicals.study.filter.commonTooltip")));

        if (milestoneCardBox != null) {
            milestoneCardBox.setCursor(Cursor.HAND);
            SakuraHoverEffectHelper.installCursorGlow(milestoneCardBox);
            MotionHelper.installTactileFeedback(milestoneCardBox);
        }
    }

    private void setupSelectableLabels() {
        // Chỉ gắn TextArea chọn văn bản cho đoạn Mẹo ghi nhớ nhiều dòng; giữ các nhãn một dòng trên Hero là Label thuần để căn đường tâm ngang tuyệt đối
        SelectableTextHelper.makeSelectable(studyMnemonicValueLabel);
    }

    private void setupKeyboardNavigation() {
        // Cho phép dùng phím mũi tên hoặc J/K để duyệt nhanh các bộ thủ trong lưới cột trái khi không nhập ô tìm kiếm
        studySplitPane.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (activeViewMode != ViewMode.STUDY || latestStudyItems == null || latestStudyItems.isEmpty()) {
                return;
            }
            if (event.getTarget() instanceof TextInputControl) {
                return;
            }
            KeyCode code = event.getCode();
            int delta = switch (code) {
                case RIGHT, J -> 1;
                case LEFT, K -> -1;
                case DOWN -> SIDEBAR_GRID_COLUMNS;
                case UP -> -SIDEBAR_GRID_COLUMNS;
                default -> 0;
            };
            if (delta == 0) {
                return;
            }
            stepSelectedRadical(delta);
            event.consume();
        });
    }

    private void stepSelectedRadical(int delta) {
        if (latestStudyItems == null || latestStudyItems.isEmpty()) {
            return;
        }
        int currentIndex = -1;
        if (selectedRadical != null) {
            int currentNumber = selectedRadical.radical().number();
            for (int i = 0; i < latestStudyItems.size(); i++) {
                if (latestStudyItems.get(i).radical().number() == currentNumber) {
                    currentIndex = i;
                    break;
                }
            }
        }
        int nextIndex = currentIndex < 0
                ? 0
                : Math.max(0, Math.min(latestStudyItems.size() - 1, currentIndex + delta));
        if (nextIndex == currentIndex && selectedRadical != null) {
            return;
        }
        RadicalItem target = latestStudyItems.get(nextIndex);
        selectRadical(target);
        scrollTileIntoView(target.radical().number());
    }

    private void scrollTileIntoView(int radicalNumber) {
        VBox tile = studyTileNodes.get(radicalNumber);
        if (tile == null || studyListScrollPane == null || studyListScrollPane.getContent() == null) {
            return;
        }
        Bounds contentBounds = studyListScrollPane.getContent().getBoundsInLocal();
        Bounds viewportBounds = studyListScrollPane.getViewportBounds();
        double scrollableHeight = contentBounds.getHeight() - viewportBounds.getHeight();
        if (scrollableHeight <= 0.0) {
            return;
        }
        Bounds tileBounds = tile.getBoundsInParent();
        double targetCenterY = tileBounds.getMinY() + (tileBounds.getHeight() / 2.0);
        double desiredVvalue = (targetCenterY - (viewportBounds.getHeight() / 2.0)) / scrollableHeight;
        studyListScrollPane.setVvalue(Math.max(0.0, Math.min(1.0, desiredVvalue)));
    }

    private void bindLocalizedLabels() {
        localizationManager.bind(titleLabel, "radicals.title");
        localizationManager.bind(subtitleLabel, "radicals.subtitle");
        localizationManager.bind(startReviewButton, "radicals.action.startReview");
        localizationManager.bind(studyTabButton, "radicals.tab.study");
        localizationManager.bind(overviewTabButton, "radicals.tab.overview");

        localizationManager.bind(filterModeStrokeBtn, "radicals.study.filter.stroke");
        localizationManager.bind(filterModeTopicBtn, "radicals.study.filter.topic");
        localizationManager.bind(filterModePositionBtn, "radicals.study.filter.position");
        localizationManager.bind(statusFilterAllBtn, "radicals.study.status.all");
        localizationManager.bind(statusFilterUnlearnedBtn, "radicals.study.status.unlearned");
        localizationManager.bind(statusFilterLearningBtn, "radicals.study.status.learning");
        localizationManager.bind(statusFilterLearnedBtn, "radicals.study.status.learned");
        localizationManager.bind(commonOnlyToggleBtn, "radicals.study.filter.common");
        localizationManager.bindPrompt(studySearchField, "radicals.search.prompt");
        localizationManager.bind(studyEmptyLabel, "radicals.empty.noMatches");

        localizationManager.bind(studyMeaningPrefixLabel, "radicals.study.meaningPrefix");
        localizationManager.bind(studyReadingPrefixLabel, "radicals.study.readingPrefix");
        localizationManager.bind(studyAddToDeckButton, "radicals.action.addToDeck");
        localizationManager.bind(studyPopOutButton, "radicals.action.popOut");
        localizationManager.bind(studyMnemonicHeadingLabel, "radicals.study.mnemonicTitle");
        localizationManager.bind(studyFormulasHeadingLabel, "radicals.study.formulasTitle");
        localizationManager.bind(studyExampleKanjiHeadingLabel, "radicals.study.exampleKanjiTitle");

        localizationManager.bind(progressCardTitleLabel, "radicals.bento.progressTitle");
        localizationManager.bind(masteredLegendLabel, "radicals.status.mastered");
        localizationManager.bind(learningLegendLabel, "radicals.status.learning");
        localizationManager.bind(unlearnedLegendLabel, "radicals.status.unlearned");
        localizationManager.bind(learningCardTitleLabel, "radicals.bento.learningTitle");
        localizationManager.bind(learningCardCaptionLabel, "radicals.bento.learningCaption");
        localizationManager.bind(continueLearningLink, "radicals.bento.continueLearning");
        localizationManager.bind(milestoneCaptionLabel, "radicals.bento.milestoneCaption");
        if (syncCommonRadicalsDeckButton != null) {
            localizationManager.bind(syncCommonRadicalsDeckButton, "radicals.action.syncCommonDeck");
        }
        localizationManager.bind(collectionsHeadingLabel, "radicals.bento.collectionsHeading");
        localizationManager.bind(recentHeadingLabel, "radicals.recent.heading");
    }

    private void onLocaleChanged() {
        refreshComboBoxDisplay(studyFilterComboBox);
        if (strokeOrderView != null) {
            strokeOrderView.setUnavailableMessage(localizationManager.get("radicals.stroke.unavailable"));
        }
        if (studyToggleEnglishButton != null && studyToggleEnglishButton.getTooltip() != null) {
            studyToggleEnglishButton.getTooltip().setText(localizationManager.get("radicals.study.toggleEnglishTooltip"));
        }
        if (studyToggleLearnedButton != null && studyToggleLearnedButton.getTooltip() != null) {
            studyToggleLearnedButton.getTooltip().setText(localizationManager.get("radicals.action.cycleStatusTooltip"));
        }
        if (commonOnlyToggleBtn != null && commonOnlyToggleBtn.getTooltip() != null) {
            commonOnlyToggleBtn.getTooltip().setText(localizationManager.get("radicals.study.filter.commonTooltip"));
        }
        if (studySpeakReadingButton != null && studySpeakReadingButton.getTooltip() != null) {
            studySpeakReadingButton.getTooltip().setText(localizationManager.get("radicals.action.listenTooltip"));
        }
        if (syncCommonRadicalsDeckButton != null && syncCommonRadicalsDeckButton.getTooltip() != null) {
            syncCommonRadicalsDeckButton.getTooltip().setText(
                    localizationManager.get("radicals.action.syncCommonDeckTooltip"));
        }
        updateShowAllKanjiButtonText();
        if (latestSummary != null) {
            renderDashboardSummary(latestSummary);
        }
        updateGroupActionButton();
        renderStudyTiles(latestStudyItems);
        if (selectedRadical != null) {
            renderSelectedRadicalDetail(selectedRadical);
        }
    }

    private <T> void refreshComboBoxDisplay(ComboBox<T> comboBox) {
        if (comboBox == null) {
            return;
        }
        T current = comboBox.getValue();
        updatingControls = true;
        try {
            comboBox.setValue(null);
            comboBox.setValue(current);
        } finally {
            updatingControls = false;
        }
    }

    private void applyThemeToCanvasComponents() {
        boolean isLight = !themeManager.isDarkTheme();
        if (progressRingView != null) {
            progressRingView.setLightTheme(isLight);
        }
        if (selectedRadical != null && studyPositionMiniCanvas != null) {
            RadicalPositionBadgeHelper.drawCompactPositionBadge(
                    studyPositionMiniCanvas, selectedRadical.radical().position(), isLight);
        }
    }

    private void switchViewMode(ViewMode mode, boolean animated) {
        this.activeViewMode = mode;
        boolean study = mode == ViewMode.STUDY;
        boolean overview = mode == ViewMode.OVERVIEW;

        studySplitPane.setVisible(study);
        studySplitPane.setManaged(study);
        overviewScrollPane.setVisible(overview);
        overviewScrollPane.setManaged(overview);

        studyTabButton.getStyleClass().remove("radical-mode-tab-active");
        overviewTabButton.getStyleClass().remove("radical-mode-tab-active");

        if (study) {
            studyTabButton.getStyleClass().add("radical-mode-tab-active");
            if (animated) {
                MotionHelper.animateContentSwap(studySplitPane);
            }
            SakuraHoverEffectHelper.scheduleScrollPaneMinWidthSync(
                    studyDetailScrollPane, studyDetailBox, DETAIL_PANE_FLOOR_MIN_WIDTH);
        } else {
            overviewTabButton.getStyleClass().add("radical-mode-tab-active");
            if (animated) {
                MotionHelper.animateContentSwap(overviewScrollPane);
            }
            if (strokeOrderView != null) {
                strokeOrderView.stopAnimation();
            }
        }
    }

    private void loadAllAsync(boolean selectFirstIfMissing) {
        long sequence = querySequence.incrementAndGet();
        RadicalQuery listQuery = buildStudyQuery(true, true);
        RadicalQuery groupQuery = isAllFilterSelected() ? null : buildStudyQuery(false, false);
        Integer selectedNumber = selectedRadical == null ? null : selectedRadical.radical().number();

        backgroundTaskExecutor.runAsync(
                () -> radicalService.loadFullSnapshot(listQuery, groupQuery, selectedNumber),
                snapshot -> {
                    latestSummary = snapshot.summary();
                    renderDashboardSummary(snapshot.summary());

                    if (sequence != querySequence.get()) {
                        return;
                    }
                    latestStudyItems = snapshot.studyItems();
                    latestGroupItems = snapshot.groupItems();
                    updateGroupActionButton();
                    renderStudyTiles(latestStudyItems);

                    if (snapshot.refreshedSelected() != null) {
                        selectedRadical = snapshot.refreshedSelected();
                        renderSelectedRadicalDetail(selectedRadical);
                        updateStudyTileSelectionStyles(selectedRadical.radical().number());
                    } else if (selectFirstIfMissing && !latestStudyItems.isEmpty()) {
                        selectedRadical = latestStudyItems.getFirst();
                        renderSelectedRadicalDetail(selectedRadical);
                        updateStudyTileSelectionStyles(selectedRadical.radical().number());
                    } else if (selectedRadical != null) {
                        updateStudyTileSelectionStyles(selectedRadical.radical().number());
                    }
                },
                error -> showLocalizedStatus("radicals.status.loadFailed", true)
        );
    }

    private void reloadStudyListAsync(boolean reselectIfMissing) {
        long sequence = querySequence.incrementAndGet();
        RadicalQuery listQuery = buildStudyQuery(true, true);
        RadicalQuery groupQuery = isAllFilterSelected() ? null : buildStudyQuery(false, false);

        backgroundTaskExecutor.runAsync(
                () -> radicalService.queryStudySnapshot(listQuery, groupQuery),
                snapshot -> {
                    if (sequence != querySequence.get()) {
                        return;
                    }
                    latestStudyItems = snapshot.studyItems();
                    latestGroupItems = snapshot.groupItems();
                    updateGroupActionButton();
                    renderStudyTiles(latestStudyItems);

                    if (latestStudyItems.isEmpty()) {
                        return;
                    }
                    boolean stillPresent = selectedRadical != null && latestStudyItems.stream()
                            .anyMatch(item -> item.radical().number() == selectedRadical.radical().number());
                    if (stillPresent) {
                        updateStudyTileSelectionStyles(selectedRadical.radical().number());
                    } else if (reselectIfMissing) {
                        selectedRadical = latestStudyItems.getFirst();
                        renderSelectedRadicalDetail(selectedRadical);
                        updateStudyTileSelectionStyles(selectedRadical.radical().number());
                    }
                },
                error -> showLocalizedStatus("radicals.status.loadFailed", true)
        );
    }

    private RadicalQuery buildStudyQuery(boolean includeSearch, boolean includeStatus) {
        RadicalCategory category = null;
        RadicalPosition position = null;
        Integer strokeCount = null;

        if (activeFilterOption != null && activeFilterOption.value() != null) {
            switch (activeFilterMode) {
                case STROKE -> strokeCount = (Integer) activeFilterOption.value();
                case TOPIC -> category = (RadicalCategory) activeFilterOption.value();
                case POSITION -> position = (RadicalPosition) activeFilterOption.value();
            }
        }
        String search = includeSearch && studySearchField != null ? studySearchField.getText() : "";
        RadicalMasteryStatus statusFilter = includeStatus ? resolveStatusFilter() : null;
        return new RadicalQuery(category, position, strokeCount, statusFilter, activeCommonOnly, search);
    }

    private RadicalMasteryStatus resolveStatusFilter() {
        return switch (activeStatusFilter) {
            case ALL -> null;
            case UNLEARNED -> RadicalMasteryStatus.UNLEARNED;
            case LEARNING -> RadicalMasteryStatus.LEARNING;
            case LEARNED -> RadicalMasteryStatus.MASTERED;
        };
    }

    private boolean isAllFilterSelected() {
        return activeFilterOption == null || ALL_FILTER_KEY.equals(activeFilterOption.key());
    }

    private void updateGroupActionButton() {
        boolean show = !isAllFilterSelected() && latestGroupItems != null && !latestGroupItems.isEmpty();
        groupMarkLearnedButton.setVisible(show);
        groupMarkLearnedButton.setManaged(show);
        if (!show) {
            return;
        }
        int total = latestGroupItems.size();
        int learned = (int) latestGroupItems.stream()
                .filter(item -> item.status() == RadicalMasteryStatus.MASTERED)
                .count();
        boolean allLearned = learned == total;

        groupMarkLearnedButton.setText(localizationManager.get(
                allLearned ? "radicals.study.groupReset" : "radicals.study.groupMarkAll"));
        groupMarkLearnedButton.setTooltip(new Tooltip(
                localizationManager.get("radicals.study.groupSummary", learned, total)));
        groupMarkLearnedButton.getStyleClass().removeAll("radical-group-mark-btn", "secondary-button");
        groupMarkLearnedButton.getStyleClass().add(allLearned ? "secondary-button" : "radical-group-mark-btn");
        groupMarkLearnedButton.setGraphic(VectorIconHelper.createIcon(
                allLearned ? Icon.REFRESH : Icon.CHECK,
                12.0,
                allLearned ? "vector-icon-primary" : "vector-icon-accent"));
        groupMarkLearnedButton.setContentDisplay(ContentDisplay.LEFT);
    }

    private void renderStudyTiles(List<RadicalItem> items) {
        studyTileGridPane.getChildren().clear();
        studyTileNodes.clear();
        studyResultCountLabel.setText(localizationManager.get("radicals.count.badge", items == null ? 0 : items.size()));

        boolean empty = items == null || items.isEmpty();
        studyEmptyLabel.setVisible(empty);
        studyEmptyLabel.setManaged(empty);
        if (empty) {
            return;
        }

        int col = 0;
        int row = 0;
        for (RadicalItem item : items) {
            VBox tile = buildStudyTile(item);
            studyTileGridPane.add(tile, col, row);
            studyTileNodes.put(item.radical().number(), tile);
            col++;
            if (col == 3) {
                col = 0;
                row++;
            }
        }

        if (selectedRadical != null) {
            updateStudyTileSelectionStyles(selectedRadical.radical().number());
        }
    }

    private VBox buildStudyTile(RadicalItem item) {
        KangxiRadical radical = item.radical();
        RadicalMasteryStatus status = item.status() == null ? RadicalMasteryStatus.UNLEARNED : item.status();

        Label metaLabel = new Label("#" + radical.number());
        metaLabel.getStyleClass().add("radical-tile-meta");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Region masteryDot = new Region();
        masteryDot.setId("studyTileDot_" + radical.number());
        String dotClass = switch (status) {
            case MASTERED -> "radical-dot-mastered";
            case LEARNING -> "radical-dot-learning";
            case UNLEARNED -> "radical-dot-unlearned";
        };
        masteryDot.getStyleClass().addAll("radical-tile-dot", dotClass);

        HBox topRow = new HBox(4.0, metaLabel, spacer, masteryDot);
        topRow.setAlignment(Pos.CENTER_LEFT);

        Label glyphLabel = new Label(radical.symbol());
        glyphLabel.getStyleClass().addAll("radical-tile-glyph", "japanese-text");

        Label nameLabel = new Label(radical.sinoVietnamese());
        nameLabel.getStyleClass().add("radical-tile-name");
        nameLabel.setMaxWidth(Double.MAX_VALUE);
        nameLabel.setAlignment(Pos.CENTER);

        VBox tile = new VBox(2.0, topRow, glyphLabel, nameLabel);
        tile.setId("studyTile_" + radical.number());
        tile.setAlignment(Pos.CENTER);
        tile.setCursor(Cursor.HAND);
        tile.setMaxWidth(Double.MAX_VALUE);
        tile.getStyleClass().add("radical-study-tile");
        if (status == RadicalMasteryStatus.MASTERED) {
            tile.getStyleClass().add("radical-study-tile-learned");
        } else if (status == RadicalMasteryStatus.LEARNING) {
            tile.getStyleClass().add("radical-study-tile-learning");
        }
        tile.setOnMouseClicked(event -> {
            studyLeftPane.requestFocus();
            selectRadical(item);
        });
        return tile;
    }

    private void updateStudyTileSelectionStyles(int selectedNumber) {
        for (Map.Entry<Integer, VBox> entry : studyTileNodes.entrySet()) {
            VBox tile = entry.getValue();
            tile.getStyleClass().remove("radical-study-tile-selected");
            if (entry.getKey() == selectedNumber) {
                tile.getStyleClass().add("radical-study-tile-selected");
            }
        }
    }

    private void renderSelectedRadicalDetail(RadicalItem item) {
        if (item == null) {
            return;
        }
        KangxiRadical radical = item.radical();

        studyHeroGlyphLabel.setText(radical.symbol());
        renderVariantChips(radical.variants());

        studyHeroTitleLabel.setText("#" + radical.number() + "  " + radical.sinoVietnamese());
        String strokeText = localizationManager.get("radicals.strokes.short", radical.strokeCount());
        if (radical.traditionalStrokeCount() != null
                && !radical.traditionalStrokeCount().equals(radical.strokeCount())) {
            strokeText = strokeText + " (" + radical.traditionalStrokeCount() + ")";
            studyHeroStrokeBadge.setTooltip(new Tooltip(
                    localizationManager.get(
                            "radicals.strokes.traditionalTooltip", radical.traditionalStrokeCount())));
        } else {
            studyHeroStrokeBadge.setTooltip(null);
        }
        studyHeroStrokeBadge.setText(strokeText);
        studyHeroPositionLabel.setText(localizationManager.get(radical.position().getLabelKey()));
        RadicalPositionBadgeHelper.drawCompactPositionBadge(
                studyPositionMiniCanvas, radical.position(), !themeManager.isDarkTheme());

        if (isVietnameseLocale()) {
            studyMeaningValueLabel.setText(radical.meaningVi());
            studyMeaningEnLabel.setText(radical.meaningEn() == null ? "" : radical.meaningEn());
        } else {
            studyMeaningValueLabel.setText(radical.meaningEn());
            studyMeaningEnLabel.setText("");
        }
        updateEnglishMeaningVisibility();

        studyReadingValueLabel.setText(radical.formattedJapaneseReading());
        updateStudyLearnedButton(item.status());

        String mnemonic = isVietnameseLocale() ? radical.mnemonicVi() : radical.mnemonicEn();
        studyMnemonicValueLabel.setText(mnemonic == null ? "" : mnemonic);

        renderCompactFormulas(radical.compositionFormulas());
        renderExampleKanjiChips(radical.exampleKanji());
        refreshDynamicRadicalKanjiCount(radical);

        // Nạp thứ tự nét viết vào KanjiStrokeOrderView (tự động dự phòng biến thể nếu ký tự chính chưa có dữ liệu KanjiVG)
        ResolvedStrokePaths resolved = resolveStrokePaths(radical);
        strokeOrderView.setStrokePaths(resolved.paths());
        strokeOrderView.setVariantNotice(resolved.variantFallback()
                ? localizationManager.get("radicals.stroke.variantNotice", resolved.glyph())
                : null);

        SakuraHoverEffectHelper.scheduleScrollPaneMinWidthSync(
                studyDetailScrollPane, studyDetailBox, DETAIL_PANE_FLOOR_MIN_WIDTH);
    }

    private void updateEnglishMeaningVisibility() {
        boolean showToggle = isVietnameseLocale()
                && selectedRadical != null
                && selectedRadical.radical().meaningEn() != null
                && !selectedRadical.radical().meaningEn().isBlank();
        studyToggleEnglishButton.setVisible(showToggle);
        studyToggleEnglishButton.setManaged(showToggle);

        boolean showEnText = showToggle && studyToggleEnglishButton.isSelected();
        studyMeaningEnLabel.setVisible(showEnText);
        studyMeaningEnLabel.setManaged(showEnText);
    }

    private ResolvedStrokePaths resolveStrokePaths(KangxiRadical radical) {
        List<String> primary = kanjiLookupService.findStrokePaths(radical.symbol());
        if (!primary.isEmpty()) {
            return new ResolvedStrokePaths(radical.symbol(), primary, false);
        }
        for (String variant : radical.variants()) {
            List<String> fallback = kanjiLookupService.findStrokePaths(variant);
            if (!fallback.isEmpty()) {
                return new ResolvedStrokePaths(variant, fallback, true);
            }
        }
        return new ResolvedStrokePaths(radical.symbol(), List.of(), false);
    }

    private record ResolvedStrokePaths(String glyph, List<String> paths, boolean variantFallback) {
    }

    private void renderVariantChips(List<String> variants) {
        studyVariantsPane.getChildren().clear();
        boolean hasVariants = variants != null && !variants.isEmpty();
        studyVariantsPane.setVisible(hasVariants);
        studyVariantsPane.setManaged(hasVariants);
        if (!hasVariants) {
            return;
        }
        for (String variant : variants) {
            Label chip = new Label(variant);
            chip.getStyleClass().addAll("radical-variant-chip", "japanese-text");
            studyVariantsPane.getChildren().add(chip);
        }
    }

    private void updateStudyLearnedButton(RadicalMasteryStatus status) {
        RadicalMasteryStatus effective = status == null ? RadicalMasteryStatus.UNLEARNED : status;
        studyToggleLearnedButton.getStyleClass().removeAll(
                "radical-study-learned-btn-active",
                "radical-study-learned-btn-learning");
        switch (effective) {
            case MASTERED -> {
                studyToggleLearnedButton.setText(localizationManager.get("radicals.action.statusLearned"));
                studyToggleLearnedButton.getStyleClass().add("radical-study-learned-btn-active");
                studyToggleLearnedButton.setGraphic(VectorIconHelper.createIcon(Icon.CHECK, 13.0, "vector-icon-white"));
            }
            case LEARNING -> {
                studyToggleLearnedButton.setText(localizationManager.get("radicals.action.statusLearning"));
                studyToggleLearnedButton.getStyleClass().add("radical-study-learned-btn-learning");
                Region dot = new Region();
                dot.getStyleClass().addAll("radical-tile-dot", "radical-dot-learning");
                studyToggleLearnedButton.setGraphic(dot);
            }
            case UNLEARNED -> {
                studyToggleLearnedButton.setText(localizationManager.get("radicals.action.statusUnlearned"));
                Region dot = new Region();
                dot.getStyleClass().addAll("radical-tile-dot", "radical-dot-unlearned");
                studyToggleLearnedButton.setGraphic(dot);
            }
        }
        studyToggleLearnedButton.setContentDisplay(ContentDisplay.LEFT);
    }

    private void renderCompactFormulas(List<RadicalFormula> formulas) {
        studyFormulasPane.getChildren().clear();
        if (formulas == null || formulas.isEmpty()) {
            Label empty = new Label(localizationManager.get("radicals.anatomy.noFormulas"));
            empty.getStyleClass().add("screen-subtitle");
            empty.setWrapText(true);
            studyFormulasPane.getChildren().add(empty);
            return;
        }
        int limit = Math.min(2, formulas.size());
        boolean viLocale = isVietnameseLocale();
        for (int i = 0; i < limit; i++) {
            RadicalFormula formula = formulas.get(i);
            Label exprLabel = new Label(formula.radical() + " + " + formula.other() + " =");
            exprLabel.getStyleClass().addAll("radical-formula-chip-expr", "japanese-text");
            exprLabel.setAlignment(Pos.CENTER_LEFT);
            exprLabel.setMinHeight(26.0);

            String resultMeaning = formula.localizedResultMeaning(viLocale);
            boolean availableOffline = kanjiLookupService.hasOfflineKanji(formula.result());

            Button resultBtn = new Button(formula.result());
            resultBtn.getStyleClass().addAll("radical-formula-chip-result", "japanese-text");
            resultBtn.setAlignment(Pos.CENTER);
            resultBtn.setMinHeight(26.0);
            resultBtn.setTooltip(new Tooltip(formula.localizedTooltip(viLocale)));
            if (availableOffline) {
                resultBtn.setOnAction(event -> openKanjiDialog(formula.result()));
                MotionHelper.installTactileFeedback(resultBtn);
            } else {
                // Vô hiệu hóa nhấn mở hộp thoại với ký tự hiếm ngoài bộ Jouyou ngoại tuyến để tránh báo lỗi không tìm thấy
                resultBtn.setDisable(true);
            }

            Label meaningLbl = new Label(resultMeaning);
            meaningLbl.getStyleClass().add("radical-formula-chip-caption");
            meaningLbl.setAlignment(Pos.CENTER_LEFT);
            meaningLbl.setMinHeight(26.0);

            HBox chip = new HBox(7.0, exprLabel, resultBtn, meaningLbl);
            chip.setAlignment(Pos.CENTER_LEFT);
            chip.getStyleClass().add("radical-formula-chip");
            studyFormulasPane.getChildren().add(chip);
        }
    }

    private void renderExampleKanjiChips(List<String> examples) {
        studyExampleKanjiPane.getChildren().clear();
        if (examples == null || examples.isEmpty()) {
            return;
        }
        for (String kanji : examples) {
            Button chip = new Button(kanji);
            chip.getStyleClass().addAll("radical-example-chip", "japanese-text");
            if (kanjiLookupService.hasOfflineKanji(kanji)) {
                chip.setOnAction(event -> openKanjiDialog(kanji));
                MotionHelper.installTactileFeedback(chip);
            } else {
                // Không mở hộp thoại tra cứu với ký tự hiếm không có trong tập Jouyou ngoại tuyến
                chip.setDisable(true);
            }
            studyExampleKanjiPane.getChildren().add(chip);
        }
    }

    private void renderDashboardSummary(RadicalDashboardSummary summary) {
        if (summary == null) {
            return;
        }
        String summaryText = localizationManager.get(
                "radicals.header.masteryPill", summary.masteredCount(), summary.totalCount());
        masterySummaryPill.setText(summaryText);
        studyProgressLabel.setText(localizationManager.get(
                "radicals.study.progress", summary.masteredCount(), summary.totalCount()));

        double overallRatio = summary.totalCount() <= 0
                ? 0.0
                : (double) summary.masteredCount() / (double) summary.totalCount();
        MotionHelper.animateProgressBar(studyProgressBar, overallRatio);

        String percentText = localizationManager.get(
                "radicals.bento.percentMastered",
                String.format(Locale.ROOT, "%.1f", summary.masteredPercent()));
        progressRingView.updateProgress(summary.masteredCount(), summary.totalCount(), percentText);

        masteredCountValueLabel.setText(String.valueOf(summary.masteredCount()));
        learningCountValueLabel.setText(String.valueOf(summary.learningCount()));
        unlearnedCountValueLabel.setText(String.valueOf(summary.unlearnedCount()));
        learningBigCountLabel.setText(String.valueOf(summary.learningCount()));

        milestoneCardTitleLabel.setText(localizationManager.get(
                "radicals.bento.milestoneTitle", summary.commonMilestoneTarget()));
        milestoneCountLabel.setText(summary.commonMilestoneCompleted() + " / " + summary.commonMilestoneTarget());
        double milestoneRatio = summary.commonMilestoneTarget() <= 0
                ? 0.0
                : (double) summary.commonMilestoneCompleted() / (double) summary.commonMilestoneTarget();
        MotionHelper.animateProgressBar(milestoneProgressBar, milestoneRatio);

        renderCategoryBentoGrid(summary.categories());
        renderRecentRadicalsBar(summary.recentRadicals());
    }

    private void renderCategoryBentoGrid(List<RadicalCategorySummary> categories) {
        categoryGridPane.getChildren().clear();
        int col = 0;
        int row = 0;
        for (RadicalCategorySummary catSummary : categories) {
            VBox card = buildCategoryBentoCard(catSummary);
            categoryGridPane.add(card, col, row);
            col++;
            if (col == 3) {
                col = 0;
                row++;
            }
        }
    }

    private VBox buildCategoryBentoCard(RadicalCategorySummary catSummary) {
        VBox card = new VBox(8.0);
        card.setId("categoryCard_" + catSummary.category().name());
        card.getStyleClass().addAll("card-panel", "radical-category-card");
        card.setCursor(Cursor.HAND);

        Node icon = VectorIconHelper.createIcon(iconForCategory(catSummary.category()), 17.0, "vector-icon-accent");
        Label title = new Label(localizationManager.get(catSummary.category().getLabelKey()));
        title.getStyleClass().add("radical-category-title");
        HBox.setHgrow(title, Priority.ALWAYS);

        Label countBadge = new Label(catSummary.masteredCount() + " / " + catSummary.totalCount());
        countBadge.getStyleClass().add("radical-category-count");

        HBox header = new HBox(8.0, icon, title, countBadge);
        header.setAlignment(Pos.CENTER_LEFT);

        ProgressBar progressBar = new ProgressBar(catSummary.progressRatio());
        progressBar.setMaxWidth(Double.MAX_VALUE);
        progressBar.getStyleClass().add("radical-category-progress");

        HBox previewRow = new HBox(8.0);
        previewRow.setAlignment(Pos.CENTER_LEFT);
        for (String glyph : catSummary.previewGlyphs()) {
            Label glyphLabel = new Label(glyph);
            glyphLabel.getStyleClass().addAll("radical-preview-glyph", "japanese-text");
            StackPane microBox = new StackPane(glyphLabel);
            microBox.getStyleClass().add("radical-preview-microbox");
            HBox.setHgrow(microBox, Priority.ALWAYS);
            previewRow.getChildren().add(microBox);
        }

        card.getChildren().addAll(header, progressBar, previewRow);
        card.setOnMouseClicked(event -> openTopicInStudy(catSummary.category()));
        SakuraHoverEffectHelper.installCursorGlow(card);
        MotionHelper.installTactileFeedback(card);
        return card;
    }

    private void renderRecentRadicalsBar(List<RadicalItem> recentItems) {
        recentPillsPane.getChildren().clear();
        if (recentItems == null || recentItems.isEmpty()) {
            Label emptyRecent = new Label(localizationManager.get("radicals.recent.empty"));
            emptyRecent.getStyleClass().add("screen-subtitle");
            recentPillsPane.getChildren().add(emptyRecent);
            return;
        }
        for (RadicalItem item : recentItems) {
            KangxiRadical radical = item.radical();
            Button pill = new Button(radical.symbol() + "  " + radical.sinoVietnamese());
            pill.setId("recentPill_" + radical.number());
            pill.getStyleClass().addAll("radical-recent-pill", "japanese-text");
            pill.setOnAction(event -> openRadicalInStudy(item));
            SakuraHoverEffectHelper.installCursorGlow(pill);
            MotionHelper.installTactileFeedback(pill);
            recentPillsPane.getChildren().add(pill);
        }
    }

    private void updateFilterModePillStyles() {
        filterModeStrokeBtn.getStyleClass().remove("radical-filter-mode-pill-active");
        filterModeTopicBtn.getStyleClass().remove("radical-filter-mode-pill-active");
        filterModePositionBtn.getStyleClass().remove("radical-filter-mode-pill-active");

        switch (activeFilterMode) {
            case STROKE -> filterModeStrokeBtn.getStyleClass().add("radical-filter-mode-pill-active");
            case TOPIC -> filterModeTopicBtn.getStyleClass().add("radical-filter-mode-pill-active");
            case POSITION -> filterModePositionBtn.getStyleClass().add("radical-filter-mode-pill-active");
        }
    }

    private void updateStatusPillStyles() {
        statusFilterAllBtn.getStyleClass().remove("radical-status-pill-active");
        statusFilterUnlearnedBtn.getStyleClass().remove("radical-status-pill-active");
        statusFilterLearningBtn.getStyleClass().removeAll(
                "radical-status-pill-active", "radical-status-pill-learning-active");
        statusFilterLearnedBtn.getStyleClass().remove("radical-status-pill-active");

        switch (activeStatusFilter) {
            case ALL -> statusFilterAllBtn.getStyleClass().add("radical-status-pill-active");
            case UNLEARNED -> statusFilterUnlearnedBtn.getStyleClass().add("radical-status-pill-active");
            case LEARNING -> statusFilterLearningBtn.getStyleClass().add("radical-status-pill-learning-active");
            case LEARNED -> statusFilterLearnedBtn.getStyleClass().add("radical-status-pill-active");
        }
    }

    private String formatFilterOption(FilterOption option) {
        if (option == null || ALL_FILTER_KEY.equals(option.key()) || option.value() == null) {
            return switch (activeFilterMode) {
                case STROKE -> localizationManager.get("radicals.filter.allStrokes");
                case TOPIC -> localizationManager.get("radicals.study.allTopics");
                case POSITION -> localizationManager.get("radicals.position.all");
            };
        }
        if (option.value() instanceof Integer strokes) {
            return localizationManager.get("radicals.strokes.short", strokes);
        }
        if (option.value() instanceof RadicalCategory category) {
            return localizationManager.get(category.getLabelKey());
        }
        if (option.value() instanceof RadicalPosition position) {
            return localizationManager.get(position.getLabelKey());
        }
        return option.key();
    }

    private void refreshDynamicRadicalKanjiCount(KangxiRadical radical) {
        if (studyShowAllKanjiButton == null || studyAllRadicalKanjiPane == null || radical == null) {
            return;
        }
        if (currentAllKanjiRadicalNumber != radical.number()) {
            currentAllKanjiRadicalNumber = radical.number();
            allRadicalKanjiExpanded = false;
            currentRadicalTotalKanjiCount = 0;
            ttsPlaybackGeneration.incrementAndGet();
            studyAllRadicalKanjiPane.getChildren().clear();
            studyAllRadicalKanjiPane.setVisible(false);
            studyAllRadicalKanjiPane.setManaged(false);
            studyShowAllKanjiButton.setVisible(false);
            studyShowAllKanjiButton.setManaged(false);

            long reqId = allKanjiSequence.incrementAndGet();
            List<String> glyphs = radical.allGlyphs();
            backgroundTaskExecutor.runAsync(
                    () -> kanjiLookupService.countKanjiByRadical(radical.number(), glyphs),
                    count -> {
                        if (reqId != allKanjiSequence.get()
                                || selectedRadical == null
                                || selectedRadical.radical().number() != radical.number()) {
                            return;
                        }
                        currentRadicalTotalKanjiCount = count;
                        updateShowAllKanjiButtonText();
                    },
                    error -> { }
            );
        } else {
            updateShowAllKanjiButtonText();
        }
    }

    private void updateShowAllKanjiButtonText() {
        if (studyShowAllKanjiButton == null) {
            return;
        }
        if (currentRadicalTotalKanjiCount <= 0) {
            studyShowAllKanjiButton.setVisible(false);
            studyShowAllKanjiButton.setManaged(false);
            return;
        }
        String key = allRadicalKanjiExpanded ? "radicals.study.hideAllKanji" : "radicals.study.showAllKanji";
        studyShowAllKanjiButton.setText(localizationManager.get(key, currentRadicalTotalKanjiCount));
        studyShowAllKanjiButton.setVisible(true);
        studyShowAllKanjiButton.setManaged(true);
    }

    private void openKanjiDialog(String kanjiChar) {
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

    private CardEditorDialog.CardPrefillData buildRadicalCardPrefill(KangxiRadical radical) {
        String meaning = isVietnameseLocale()
                ? radical.sinoVietnamese() + " - " + radical.meaningVi()
                : radical.meaningEn() + " (" + radical.sinoVietnamese() + ")";
        List<CardExample> examples = new ArrayList<>();
        if (!radical.compositionFormulas().isEmpty()) {
            RadicalFormula first = radical.compositionFormulas().getFirst();
            examples.add(new CardExample(
                    null,
                    null,
                    first.radical() + " + " + first.other() + " = " + first.result(),
                    first.localizedResultMeaning(isVietnameseLocale()),
                    isVietnameseLocale() ? DefinitionLanguage.VI : DefinitionLanguage.EN,
                    0
            ));
        }
        return new CardEditorDialog.CardPrefillData(
                TargetLanguage.JA,
                CardType.VOCABULARY,
                radical.symbol(),
                radical.formattedJapaneseReading(),
                meaning,
                "Radical #" + radical.number(),
                "",
                radical.common() ? "N5" : "N3",
                examples
        );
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
                    String deckTitle = deckService.getDeck(form.deckId())
                            .map(Deck::title)
                            .orElse("#" + form.deckId());
                    if (cardService.existsByDeckIdAndTerm(form.deckId(), form.term())) {
                        return new CardSaveOutcome(deckTitle, true);
                    }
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
                    return new CardSaveOutcome(deckTitle, false);
                },
                outcome -> {
                    if (outcome.duplicate()) {
                        showLocalizedStatus("radicals.status.duplicateCardSkipped", false,
                                form.term(), outcome.deckTitle());
                    } else {
                        showLocalizedStatus("radicals.status.cardSaved", false,
                                form.term(), outcome.deckTitle());
                    }
                },
                error -> showLocalizedStatus("radicals.status.saveFailed", true)
        );
    }

    private record CardSaveOutcome(String deckTitle, boolean duplicate) {
    }

    private void showLocalizedStatus(String key, boolean error, Object... args) {
        statusMessageLabel.setText(localizationManager.get(key, args));
        statusMessageLabel.getStyleClass().removeAll("status-banner-error", "status-banner-success");
        statusMessageLabel.getStyleClass().add(error ? "status-banner-error" : "status-banner-success");
        statusMessageLabel.setVisible(true);
        statusMessageLabel.setManaged(true);

        if (statusAutoHide != null) {
            statusAutoHide.stop();
        }
        statusAutoHide = new PauseTransition(Duration.seconds(4.0));
        statusAutoHide.setOnFinished(event -> {
            statusMessageLabel.setVisible(false);
            statusMessageLabel.setManaged(false);
        });
        statusAutoHide.play();
    }

    private boolean isVietnameseLocale() {
        Locale locale = localizationManager.getLocale();
        return locale == null || "vi".equalsIgnoreCase(locale.getLanguage());
    }

    private static Icon iconForCategory(RadicalCategory category) {
        return switch (category) {
            case NATURE_WEATHER -> Icon.CATEGORY_NATURE;
            case PEOPLE_BODY -> Icon.CATEGORY_PEOPLE;
            case ANIMALS_CREATURES -> Icon.CATEGORY_ANIMALS;
            case PLANTS_BOTANY -> Icon.CATEGORY_PLANTS;
            case DAILY_LIFE_TOOLS -> Icon.CATEGORY_TOOLS;
            case ACTION_ABSTRACT -> Icon.CATEGORY_ACTION;
        };
    }
}
