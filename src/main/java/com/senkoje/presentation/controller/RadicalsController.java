package com.senkoje.presentation.controller;

import com.senkoje.application.service.CardService;
import com.senkoje.application.service.DeckService;
import com.senkoje.application.service.DictionaryLookupService;
import com.senkoje.application.service.KanjiLookupService;
import com.senkoje.application.service.RadicalService;
import com.senkoje.application.service.RadicalService.RadicalCategorySummary;
import com.senkoje.application.service.RadicalService.RadicalDashboardSummary;
import com.senkoje.application.service.RadicalService.RadicalItem;
import com.senkoje.application.service.RadicalService.RadicalQuery;
import com.senkoje.domain.model.CardExample;
import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.DefinitionLanguage;
import com.senkoje.domain.model.KangxiRadical;
import com.senkoje.domain.model.RadicalCategory;
import com.senkoje.domain.model.RadicalFormula;
import com.senkoje.domain.model.RadicalMasteryStatus;
import com.senkoje.domain.model.RadicalPosition;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.presentation.component.KanjiPositionDiagramView;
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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import javafx.animation.PauseTransition;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextField;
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
 * Bộ điều khiển màn hình học 214 Bộ thủ Khang Hy kết hợp Bảng tổng quan Bento theo chủ đề (Concept 4)
 * và Trình khám phá giải phẫu 7 vị trí ghép chữ Kanji (Concept 2).
 */
public class RadicalsController implements RefreshableView {

    /** Chế độ hiển thị chính của màn hình 214 Bộ thủ. */
    public enum ViewMode {
        OVERVIEW,
        ANATOMY,
        BY_STROKE
    }

    private enum DrillDownMode {
        NONE,
        CATEGORY,
        ALL_214,
        COMMON_ONLY,
        LEARNING_ONLY
    }

    private static final double LEFT_PANE_FLOOR_MIN_WIDTH = 330.0;
    private static final double RIGHT_PANE_FLOOR_MIN_WIDTH = 380.0;

    private final RadicalService radicalService;
    private final KanjiLookupService kanjiLookupService;
    private final DeckService deckService;
    private final CardService cardService;
    private final LocalizationManager localizationManager;
    private final ThemeManager themeManager;
    private final BackgroundTaskExecutor backgroundTaskExecutor;

    private DictionaryLookupService dictionaryLookupService;

    private RadicalProgressRingView progressRingView;
    private KanjiPositionDiagramView positionDiagramView;

    private ViewMode activeViewMode = ViewMode.OVERVIEW;
    private DrillDownMode activeDrillDownMode = DrillDownMode.NONE;
    private RadicalCategory activeDrillDownCategory;
    private RadicalPosition activeAnatomyPosition;
    private Integer activeStrokeFilter;
    private RadicalItem selectedRadical;
    private RadicalDashboardSummary latestSummary;
    private List<RadicalItem> latestAnatomyItems = List.of();
    private List<RadicalItem> latestDrillDownItems = List.of();
    private List<RadicalItem> latestByStrokeItems = List.of();

    private final Map<String, Button> positionTabButtons = new LinkedHashMap<>();
    private final Map<Integer, Button> strokeTabButtons = new LinkedHashMap<>();
    private final Map<Integer, VBox> anatomyCardNodes = new LinkedHashMap<>();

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
    private Button overviewTabButton;

    @FXML
    private Button anatomyTabButton;

    @FXML
    private Button byStrokeTabButton;

    @FXML
    private Label statusMessageLabel;

    @FXML
    private StackPane tabContentHost;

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
    private Label milestoneCardTitleLabel;

    @FXML
    private Label milestoneCountLabel;

    @FXML
    private ProgressBar milestoneProgressBar;

    @FXML
    private Label milestoneCaptionLabel;

    @FXML
    private VBox collectionsSectionBox;

    @FXML
    private Label collectionsHeadingLabel;

    @FXML
    private Button quickAllTopicsButton;

    @FXML
    private Button quickAll214Button;

    @FXML
    private Button quickCommonButton;

    @FXML
    private GridPane categoryGridPane;

    @FXML
    private VBox categoryDrillDownBox;

    @FXML
    private Button backToCategoriesButton;

    @FXML
    private Label drillDownTitleLabel;

    @FXML
    private Label drillDownCountLabel;

    @FXML
    private TextField drillDownSearchField;

    @FXML
    private ComboBox<Integer> drillDownStrokeFilter;

    @FXML
    private ComboBox<String> drillDownStatusFilter;

    @FXML
    private FlowPane drillDownGridPane;

    @FXML
    private Label drillDownEmptyLabel;

    @FXML
    private HBox recentBarBox;

    @FXML
    private Label recentHeadingLabel;

    @FXML
    private FlowPane recentPillsPane;

    @FXML
    private VBox anatomyPane;

    @FXML
    private FlowPane positionStripPane;

    @FXML
    private SplitPane anatomySplitPane;

    @FXML
    private ScrollPane anatomyLeftScrollPane;

    @FXML
    private VBox anatomyLeftBox;

    @FXML
    private Label diagramCardTitleLabel;

    @FXML
    private Label diagramPositionBadge;

    @FXML
    private StackPane diagramHostPane;

    @FXML
    private VBox selectedDetailCard;

    @FXML
    private Label selectedGlyphLabel;

    @FXML
    private Label selectedNameLabel;

    @FXML
    private Label selectedNumberBadge;

    @FXML
    private Label selectedStrokeBadge;

    @FXML
    private Label selectedMeaningLabel;

    @FXML
    private Label selectedReadingLabel;

    @FXML
    private Label selectedVariantsLabel;

    @FXML
    private Label selectedMnemonicLabel;

    @FXML
    private Button toggleMasteryButton;

    @FXML
    private Button strokeOrderButton;

    @FXML
    private Button addToDeckButton;

    @FXML
    private VBox formulasCard;

    @FXML
    private Label formulasCardTitleLabel;

    @FXML
    private VBox formulasListBox;

    @FXML
    private ScrollPane anatomyRightScrollPane;

    @FXML
    private VBox anatomyRightBox;

    @FXML
    private Label anatomyGridHeadingLabel;

    @FXML
    private Label anatomyResultCountLabel;

    @FXML
    private TextField anatomySearchField;

    @FXML
    private ComboBox<Integer> anatomyStrokeFilter;

    @FXML
    private ComboBox<String> anatomyStatusFilter;

    @FXML
    private FlowPane anatomyGridPane;

    @FXML
    private Label anatomyEmptyLabel;

    @FXML
    private VBox byStrokePane;

    @FXML
    private FlowPane strokeStripPane;

    @FXML
    private TextField byStrokeSearchField;

    @FXML
    private ComboBox<String> byStrokeStatusFilter;

    @FXML
    private Label byStrokeCountBadge;

    @FXML
    private ScrollPane byStrokeScrollPane;

    @FXML
    private VBox byStrokeGroupsBox;

    @FXML
    private Label byStrokeEmptyLabel;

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

    @FXML
    private void initialize() {
        setupCustomComponents();
        setupFilterControls();
        setupPositionStrip();
        setupStrokeStrip();
        setupIconsAndPolish();
        setupSelectableLabels();
        bindLocalizedLabels();

        // Cập nhật màu vẽ của Canvas khi người dùng đổi Dark/Light Mode
        applyThemeToCanvasComponents();
        themeManager.themeProperty().addListener((obs, oldVal, newVal) -> applyThemeToCanvasComponents());
        localizationManager.localeProperty().addListener((obs, oldLocale, newLocale) -> onLocaleChanged());

        // Cố định ngưỡng minWidth an toàn cho hai khung SplitPane trong tab Giải phẫu 7 vị trí
        SakuraHoverEffectHelper.installScrollPaneAutoMinWidth(
                anatomyLeftScrollPane, anatomyLeftBox, LEFT_PANE_FLOOR_MIN_WIDTH);
        SakuraHoverEffectHelper.installScrollPaneAutoMinWidth(
                anatomyRightScrollPane, anatomyRightBox, RIGHT_PANE_FLOOR_MIN_WIDTH);
        SmoothScrollHelper.install(overviewScrollPane);
        SmoothScrollHelper.install(anatomyLeftScrollPane);
        SmoothScrollHelper.install(anatomyRightScrollPane);
        SmoothScrollHelper.install(byStrokeScrollPane);

        switchViewMode(ViewMode.OVERVIEW, false);
        refresh();
    }

    @Override
    public void refresh() {
        loadDashboardAndAnatomyAsync(true);
    }

    /**
     * Trả về chế độ tab đang kích hoạt (OVERVIEW hoặc ANATOMY).
     *
     * @return chế độ hiển thị hiện tại
     */
    public ViewMode getActiveViewMode() {
        return activeViewMode;
    }

    /**
     * Trả về vị trí giải phẫu đang được lọc ở tab 2 (null nghĩa là Tất cả vị trí).
     *
     * @return vị trí giải phẫu đang chọn
     */
    public RadicalPosition getActiveAnatomyPosition() {
        return activeAnatomyPosition;
    }

    /**
     * Trả về bộ thủ đang được chọn ở tab Giải phẫu 7 vị trí.
     *
     * @return bộ thủ đang chọn hoặc null nếu chưa nạp xong
     */
    public RadicalItem getSelectedRadical() {
        return selectedRadical;
    }

    /**
     * Chuyển sang tab Tổng quan & Chủ đề (Concept 4).
     */
    @FXML
    public void handleShowOverviewTab() {
        switchViewMode(ViewMode.OVERVIEW, true);
    }

    /**
     * Chuyển sang tab Giải phẫu 7 vị trí (Concept 2).
     */
    @FXML
    public void handleShowAnatomyTab() {
        switchViewMode(ViewMode.ANATOMY, true);
    }

    /**
     * Chuyển sang tab Theo số nét (nhóm 1 nét .. 17 nét).
     */
    @FXML
    public void handleShowByStrokeTab() {
        switchViewMode(ViewMode.BY_STROKE, true);
    }

    /**
     * Mở nhanh danh sách các bộ thủ chưa thuộc hoặc đang học để bắt đầu ôn tập ngay.
     */
    @FXML
    public void handleStartReview() {
        activeAnatomyPosition = null;
        updatePositionStripActiveStyles();
        if (anatomyStatusFilter != null) {
            updatingControls = true;
            try {
                anatomyStatusFilter.setValue(RadicalMasteryStatus.LEARNING.name());
            } finally {
                updatingControls = false;
            }
        }
        switchViewMode(ViewMode.ANATOMY, true);
        reloadAnatomyGridAsync(true);
    }

    /**
     * Chuyển nhanh sang danh sách các bộ thủ ở trạng thái Đang học từ thẻ thống kê Bento.
     */
    @FXML
    public void handleContinueLearning() {
        openDrillDown(DrillDownMode.LEARNING_ONLY, null);
    }

    /**
     * Quay về lưới 6 thẻ chủ đề Bento trên tab Tổng quan.
     */
    @FXML
    public void handleShowCategoriesOverview() {
        activeDrillDownMode = DrillDownMode.NONE;
        activeDrillDownCategory = null;
        updateOverviewSubViewVisibility();
        updateQuickPillStyles();
    }

    /**
     * Mở danh sách đầy đủ 214 bộ thủ ngay trong tab Tổng quan.
     */
    @FXML
    public void handleOpenAll214List() {
        openDrillDown(DrillDownMode.ALL_214, null);
    }

    /**
     * Mở danh sách ~50 bộ thủ phổ biến cần ưu tiên học trước.
     */
    @FXML
    public void handleOpenCommonList() {
        openDrillDown(DrillDownMode.COMMON_ONLY, null);
    }

    /**
     * Chuyển vòng trạng thái học (Chưa học -> Đang học -> Đã thuộc) của bộ thủ đang chọn.
     */
    @FXML
    public void handleToggleSelectedMastery() {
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
                    }
                    loadDashboardAndAnatomyAsync(false);
                },
                error -> showLocalizedStatus("radicals.status.updateFailed", true)
        );
    }

    /**
     * Mở hộp thoại chi tiết chữ Kanji và bảng tập viết nét (tái sử dụng KanjiDetailDialog)
     * cho ký tự bộ thủ đang chọn.
     */
    @FXML
    public void handleOpenStrokeOrder() {
        if (selectedRadical == null) {
            return;
        }
        openKanjiDialog(selectedRadical.radical().symbol());
    }

    /**
     * Mở hộp thoại Thêm vào bộ thẻ FSRS-6 (tái sử dụng CardEditorDialog) với dữ liệu điền sẵn từ bộ thủ đang chọn.
     */
    @FXML
    public void handleAddSelectedToDeck() {
        if (selectedRadical == null) {
            return;
        }
        CardEditorDialog.CardPrefillData prefill = buildRadicalCardPrefill(selectedRadical.radical());
        backgroundTaskExecutor.runAsync(
                deckService::listAllDecks,
                decks -> openAddToDeckDialog(decks, prefill),
                error -> showLocalizedStatus("radicals.status.saveFailed", true)
        );
    }

    /**
     * Lọc tab Giải phẫu theo một vị trí cụ thể (có thể gọi từ sơ đồ thu nhỏ hoặc kiểm thử UI).
     *
     * @param position vị trí cần lọc (null để hiển thị tất cả 214 bộ thủ)
     */
    public void selectAnatomyPosition(RadicalPosition position) {
        this.activeAnatomyPosition = position;
        updatePositionStripActiveStyles();
        updateAnatomyGridHeading();
        if (position != null) {
            String glyph = selectedRadical != null && selectedRadical.radical().position() == position
                    ? resolveDiagramGlyph(selectedRadical.radical())
                    : "";
            positionDiagramView.updateDiagram(position, glyph);
        }
        reloadAnatomyGridAsync(true);
    }

    /**
     * Chọn một bộ thủ cụ thể để cập nhật tức thì sơ đồ giải phẫu, công thức ghép chữ và ghi nhận mở xem gần đây.
     *
     * @param item bản ghi bộ thủ cần chọn
     */
    public void selectRadical(RadicalItem item) {
        if (item == null) {
            return;
        }
        this.selectedRadical = item;
        renderSelectedRadicalDetail(item);
        updateAnatomyCardSelectionStyles(item.radical().number());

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
                    // Không làm gián đoạn thao tác xem bộ thủ nếu ghi nhận lịch sử gặp sự cố nhỏ
                }
        );
    }

    private void setupCustomComponents() {
        this.progressRingView = new RadicalProgressRingView();
        progressRingHost.getChildren().setAll(progressRingView);

        this.positionDiagramView = new KanjiPositionDiagramView();
        this.positionDiagramView.setOnPositionSelected(this::selectAnatomyPosition);
        diagramHostPane.getChildren().setAll(positionDiagramView);
    }

    private void setupFilterControls() {
        configureStrokeComboBox(drillDownStrokeFilter, () -> reloadDrillDownGridAsync());
        configureStrokeComboBox(anatomyStrokeFilter, () -> reloadAnatomyGridAsync(true));
        configureStatusComboBox(drillDownStatusFilter, () -> reloadDrillDownGridAsync());
        configureStatusComboBox(anatomyStatusFilter, () -> reloadAnatomyGridAsync(true));
        configureStatusComboBox(byStrokeStatusFilter, () -> reloadByStrokeGridAsync());

        drillDownSearchField.textProperty().addListener((obs, oldVal, newVal) -> {
            if (!updatingControls && activeDrillDownMode != DrillDownMode.NONE) {
                reloadDrillDownGridAsync();
            }
        });
        anatomySearchField.textProperty().addListener((obs, oldVal, newVal) -> {
            if (!updatingControls) {
                reloadAnatomyGridAsync(true);
            }
        });
        byStrokeSearchField.textProperty().addListener((obs, oldVal, newVal) -> {
            if (!updatingControls) {
                reloadByStrokeGridAsync();
            }
        });
    }

    private void configureStrokeComboBox(ComboBox<Integer> comboBox, Runnable onChange) {
        List<Integer> strokes = new ArrayList<>();
        strokes.add(0);
        for (int i = 1; i <= 17; i++) {
            strokes.add(i);
        }
        comboBox.getItems().setAll(strokes);
        comboBox.setValue(0);
        comboBox.setCellFactory(list -> new ListCell<>() {
            @Override
            protected void updateItem(Integer item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else {
                    setText(formatStrokeOption(item));
                }
            }
        });
        comboBox.setButtonCell(new ListCell<>() {
            @Override
            protected void updateItem(Integer item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(formatStrokeOption(0));
                } else {
                    setText(formatStrokeOption(item));
                }
            }
        });
        comboBox.valueProperty().addListener((obs, oldVal, newVal) -> {
            if (!updatingControls) {
                onChange.run();
            }
        });
    }

    private void configureStatusComboBox(ComboBox<String> comboBox, Runnable onChange) {
        comboBox.getItems().setAll(
                "ALL",
                RadicalMasteryStatus.UNLEARNED.name(),
                RadicalMasteryStatus.LEARNING.name(),
                RadicalMasteryStatus.MASTERED.name()
        );
        comboBox.setValue("ALL");
        comboBox.setCellFactory(list -> new ListCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else {
                    setText(formatStatusOption(item));
                }
            }
        });
        comboBox.setButtonCell(new ListCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(formatStatusOption("ALL"));
                } else {
                    setText(formatStatusOption(item));
                }
            }
        });
        comboBox.valueProperty().addListener((obs, oldVal, newVal) -> {
            if (!updatingControls) {
                onChange.run();
            }
        });
    }

    private void setupPositionStrip() {
        positionStripPane.getChildren().clear();
        positionTabButtons.clear();

        addPositionTabButton("ALL", null, "radicals.position.all");
        addPositionTabButton(RadicalPosition.HEN.name(), RadicalPosition.HEN, RadicalPosition.HEN.getLabelKey());
        addPositionTabButton(RadicalPosition.TSUKURI.name(), RadicalPosition.TSUKURI, RadicalPosition.TSUKURI.getLabelKey());
        addPositionTabButton(RadicalPosition.KANMURI.name(), RadicalPosition.KANMURI, RadicalPosition.KANMURI.getLabelKey());
        addPositionTabButton(RadicalPosition.ASHI.name(), RadicalPosition.ASHI, RadicalPosition.ASHI.getLabelKey());
        addPositionTabButton(RadicalPosition.TARE.name(), RadicalPosition.TARE, RadicalPosition.TARE.getLabelKey());
        addPositionTabButton(RadicalPosition.NYO.name(), RadicalPosition.NYO, RadicalPosition.NYO.getLabelKey());
        addPositionTabButton(RadicalPosition.KAMAE.name(), RadicalPosition.KAMAE, RadicalPosition.KAMAE.getLabelKey());

        activeAnatomyPosition = RadicalPosition.HEN;
        updatePositionStripActiveStyles();
    }

    private void setupStrokeStrip() {
        strokeStripPane.getChildren().clear();
        strokeTabButtons.clear();

        Button allBtn = new Button();
        allBtn.setId("strokeTab_0");
        allBtn.getStyleClass().add("radical-position-pill");
        localizationManager.bind(allBtn, "radicals.strokes.all");
        allBtn.setOnAction(event -> selectStrokeFilter(null));
        MotionHelper.installTactileFeedback(allBtn);
        strokeTabButtons.put(0, allBtn);
        strokeStripPane.getChildren().add(allBtn);

        for (int s = 1; s <= 17; s++) {
            final int strokeValue = s;
            Button btn = new Button(localizationManager.get("radicals.strokes.short", strokeValue));
            btn.setId("strokeTab_" + strokeValue);
            btn.getStyleClass().add("radical-position-pill");
            btn.setOnAction(event -> selectStrokeFilter(strokeValue));
            MotionHelper.installTactileFeedback(btn);
            strokeTabButtons.put(strokeValue, btn);
            strokeStripPane.getChildren().add(btn);
        }

        activeStrokeFilter = null;
        updateStrokeStripActiveStyles();
    }

    /**
     * Lọc tab Theo số nét theo một số nét cụ thể (null để hiển thị tất cả nhóm 1..17 nét).
     *
     * @param strokeCount số nét cần lọc hoặc null
     */
    public void selectStrokeFilter(Integer strokeCount) {
        this.activeStrokeFilter = strokeCount;
        updateStrokeStripActiveStyles();
        reloadByStrokeGridAsync();
    }

    private void updateStrokeStripActiveStyles() {
        int activeKey = activeStrokeFilter == null ? 0 : activeStrokeFilter;
        for (Map.Entry<Integer, Button> entry : strokeTabButtons.entrySet()) {
            Button btn = entry.getValue();
            btn.getStyleClass().remove("radical-position-pill-active");
            if (entry.getKey() == activeKey) {
                btn.getStyleClass().add("radical-position-pill-active");
            }
        }
    }

    private void addPositionTabButton(String key, RadicalPosition position, String labelKey) {
        Button button = new Button();
        button.setId("positionTab_" + key);
        button.getStyleClass().add("radical-position-pill");
        localizationManager.bind(button, labelKey);
        button.setOnAction(event -> selectAnatomyPosition(position));
        MotionHelper.installTactileFeedback(button);
        positionTabButtons.put(key, button);
        positionStripPane.getChildren().add(button);
    }

    private void setupIconsAndPolish() {
        backToCategoriesButton.setGraphic(VectorIconHelper.createIcon(Icon.ARROW_LEFT, 14.0));
        backToCategoriesButton.setContentDisplay(ContentDisplay.LEFT);

        continueLearningLink.setGraphic(VectorIconHelper.createIcon(Icon.ARROW_RIGHT, 13.0, "vector-icon-accent"));
        continueLearningLink.setContentDisplay(ContentDisplay.RIGHT);

        addToDeckButton.setGraphic(VectorIconHelper.createIcon(Icon.PLUS, 14.0, "vector-icon-white"));
        addToDeckButton.setContentDisplay(ContentDisplay.LEFT);

        strokeOrderButton.setGraphic(VectorIconHelper.createIcon(Icon.EDIT, 14.0));
        strokeOrderButton.setContentDisplay(ContentDisplay.LEFT);

        MotionHelper.installTactileFeedback(startReviewButton);
        MotionHelper.installTactileFeedback(overviewTabButton);
        MotionHelper.installTactileFeedback(anatomyTabButton);
        MotionHelper.installTactileFeedback(byStrokeTabButton);
        MotionHelper.installTactileFeedback(toggleMasteryButton);
        MotionHelper.installTactileFeedback(strokeOrderButton);
        MotionHelper.installTactileFeedback(addToDeckButton);
    }

    private void setupSelectableLabels() {
        SelectableTextHelper.makeSelectable(
                selectedNameLabel,
                selectedMeaningLabel,
                selectedReadingLabel,
                selectedVariantsLabel,
                selectedMnemonicLabel
        );
    }

    private void bindLocalizedLabels() {
        localizationManager.bind(titleLabel, "radicals.title");
        localizationManager.bind(subtitleLabel, "radicals.subtitle");
        localizationManager.bind(startReviewButton, "radicals.action.startReview");
        localizationManager.bind(overviewTabButton, "radicals.tab.overview");
        localizationManager.bind(anatomyTabButton, "radicals.tab.anatomy");
        localizationManager.bind(byStrokeTabButton, "radicals.tab.byStroke");

        localizationManager.bind(progressCardTitleLabel, "radicals.bento.progressTitle");
        localizationManager.bind(masteredLegendLabel, "radicals.status.mastered");
        localizationManager.bind(learningLegendLabel, "radicals.status.learning");
        localizationManager.bind(unlearnedLegendLabel, "radicals.status.unlearned");
        localizationManager.bind(learningCardTitleLabel, "radicals.bento.learningTitle");
        localizationManager.bind(learningCardCaptionLabel, "radicals.bento.learningCaption");
        localizationManager.bind(continueLearningLink, "radicals.bento.continueLearning");
        localizationManager.bind(milestoneCardTitleLabel, "radicals.bento.milestoneTitle");
        localizationManager.bind(milestoneCaptionLabel, "radicals.bento.milestoneCaption");

        localizationManager.bind(collectionsHeadingLabel, "radicals.bento.collectionsHeading");
        localizationManager.bind(quickAllTopicsButton, "radicals.quick.allTopics");
        localizationManager.bind(quickAll214Button, "radicals.quick.all214");
        localizationManager.bind(quickCommonButton, "radicals.quick.common");
        localizationManager.bind(backToCategoriesButton, "radicals.action.backToTopics");
        localizationManager.bind(recentHeadingLabel, "radicals.recent.heading");

        localizationManager.bind(diagramCardTitleLabel, "radicals.anatomy.diagramTitle");
        localizationManager.bind(formulasCardTitleLabel, "radicals.anatomy.formulasTitle");
        localizationManager.bind(strokeOrderButton, "radicals.action.strokeOrder");
        localizationManager.bind(addToDeckButton, "radicals.action.addToDeck");
        localizationManager.bind(drillDownEmptyLabel, "radicals.empty.noMatches");
        localizationManager.bind(anatomyEmptyLabel, "radicals.empty.noMatches");
        localizationManager.bind(byStrokeEmptyLabel, "radicals.empty.noMatches");

        localizationManager.bindPrompt(drillDownSearchField, "radicals.search.prompt");
        localizationManager.bindPrompt(anatomySearchField, "radicals.search.prompt");
        localizationManager.bindPrompt(byStrokeSearchField, "radicals.search.prompt");
    }

    private void onLocaleChanged() {
        refreshComboBoxDisplay(drillDownStrokeFilter);
        refreshComboBoxDisplay(anatomyStrokeFilter);
        refreshComboBoxDisplay(drillDownStatusFilter);
        refreshComboBoxDisplay(anatomyStatusFilter);
        refreshComboBoxDisplay(byStrokeStatusFilter);
        for (int s = 1; s <= 17; s++) {
            Button btn = strokeTabButtons.get(s);
            if (btn != null) {
                btn.setText(localizationManager.get("radicals.strokes.short", s));
            }
        }
        if (latestSummary != null) {
            renderDashboardSummary(latestSummary);
        }
        if (activeDrillDownMode != DrillDownMode.NONE) {
            updateDrillDownTitle();
            renderRadicalGrid(drillDownGridPane, drillDownEmptyLabel, latestDrillDownItems, false);
        }
        updateAnatomyGridHeading();
        renderRadicalGrid(anatomyGridPane, anatomyEmptyLabel, latestAnatomyItems, true);
        renderByStrokeGroups(latestByStrokeItems);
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
        if (positionDiagramView != null) {
            positionDiagramView.setLightTheme(isLight);
        }
    }

    private void switchViewMode(ViewMode mode, boolean animated) {
        this.activeViewMode = mode;
        boolean overview = mode == ViewMode.OVERVIEW;
        boolean anatomy = mode == ViewMode.ANATOMY;
        boolean byStroke = mode == ViewMode.BY_STROKE;

        overviewScrollPane.setVisible(overview);
        overviewScrollPane.setManaged(overview);
        anatomyPane.setVisible(anatomy);
        anatomyPane.setManaged(anatomy);
        byStrokePane.setVisible(byStroke);
        byStrokePane.setManaged(byStroke);

        overviewTabButton.getStyleClass().remove("radical-mode-tab-active");
        anatomyTabButton.getStyleClass().remove("radical-mode-tab-active");
        byStrokeTabButton.getStyleClass().remove("radical-mode-tab-active");

        if (overview) {
            overviewTabButton.getStyleClass().add("radical-mode-tab-active");
            if (animated) {
                MotionHelper.animateContentSwap(overviewScrollPane);
            }
        } else if (anatomy) {
            anatomyTabButton.getStyleClass().add("radical-mode-tab-active");
            if (animated) {
                MotionHelper.animateContentSwap(anatomyPane);
            }
            SakuraHoverEffectHelper.scheduleScrollPaneMinWidthSync(
                    anatomyLeftScrollPane, anatomyLeftBox, LEFT_PANE_FLOOR_MIN_WIDTH);
            SakuraHoverEffectHelper.scheduleScrollPaneMinWidthSync(
                    anatomyRightScrollPane, anatomyRightBox, RIGHT_PANE_FLOOR_MIN_WIDTH);
        } else {
            byStrokeTabButton.getStyleClass().add("radical-mode-tab-active");
            if (animated) {
                MotionHelper.animateContentSwap(byStrokePane);
            }
        }
    }

    private void loadDashboardAndAnatomyAsync(boolean selectFirstIfMissing) {
        RadicalQuery anatomyQuery = buildAnatomyQuery();
        RadicalQuery drillQuery = activeDrillDownMode != DrillDownMode.NONE ? buildDrillDownQuery() : null;
        RadicalQuery byStrokeQuery = buildByStrokeQuery();

        backgroundTaskExecutor.runAsync(
                () -> {
                    RadicalDashboardSummary summary = radicalService.getDashboardSummary();
                    List<RadicalItem> anatomyItems = radicalService.queryRadicals(anatomyQuery);
                    List<RadicalItem> drillItems = drillQuery == null ? List.of() : radicalService.queryRadicals(drillQuery);
                    List<RadicalItem> byStrokeItems = radicalService.queryRadicals(byStrokeQuery);
                    return new LoadedSnapshot(summary, anatomyItems, drillItems, byStrokeItems);
                },
                snapshot -> {
                    latestSummary = snapshot.summary();
                    renderDashboardSummary(snapshot.summary());

                    latestAnatomyItems = snapshot.anatomyItems();
                    updateAnatomyGridHeading();
                    renderRadicalGrid(anatomyGridPane, anatomyEmptyLabel, latestAnatomyItems, true);

                    if (selectedRadical != null) {
                        Optional<RadicalItem> refreshedSelection = latestAnatomyItems.stream()
                                .filter(item -> item.radical().number() == selectedRadical.radical().number())
                                .findFirst();
                        if (refreshedSelection.isPresent()) {
                            selectedRadical = refreshedSelection.get();
                            renderSelectedRadicalDetail(selectedRadical);
                            updateAnatomyCardSelectionStyles(selectedRadical.radical().number());
                        } else if (selectFirstIfMissing && !latestAnatomyItems.isEmpty()) {
                            selectedRadical = latestAnatomyItems.getFirst();
                            renderSelectedRadicalDetail(selectedRadical);
                            updateAnatomyCardSelectionStyles(selectedRadical.radical().number());
                        }
                    } else if (!latestAnatomyItems.isEmpty()) {
                        // Mặc định chọn bộ thủ đầu tiên hiển thị ngay trên cùng lưới phải để viền hồng đồng bộ rõ ràng
                        RadicalItem defaultPick = latestAnatomyItems.getFirst();
                        selectedRadical = defaultPick;
                        renderSelectedRadicalDetail(defaultPick);
                        updateAnatomyCardSelectionStyles(defaultPick.radical().number());
                    }

                    if (activeDrillDownMode != DrillDownMode.NONE) {
                        latestDrillDownItems = snapshot.drillDownItems();
                        updateDrillDownTitle();
                        renderRadicalGrid(drillDownGridPane, drillDownEmptyLabel, latestDrillDownItems, false);
                    }

                    latestByStrokeItems = snapshot.byStrokeItems();
                    renderByStrokeGroups(latestByStrokeItems);
                },
                error -> showLocalizedStatus("radicals.status.loadFailed", true)
        );
    }

    private void reloadByStrokeGridAsync() {
        RadicalQuery query = buildByStrokeQuery();
        backgroundTaskExecutor.runAsync(
                () -> radicalService.queryRadicals(query),
                items -> {
                    latestByStrokeItems = items;
                    renderByStrokeGroups(items);
                },
                error -> showLocalizedStatus("radicals.status.loadFailed", true)
        );
    }

    private RadicalQuery buildByStrokeQuery() {
        RadicalMasteryStatus status = parseStatusFilter(byStrokeStatusFilter == null ? null : byStrokeStatusFilter.getValue());
        String search = byStrokeSearchField == null ? "" : byStrokeSearchField.getText();
        return new RadicalQuery(null, null, activeStrokeFilter, status, false, search);
    }

    private void reloadAnatomyGridAsync(boolean reselectIfMissing) {
        RadicalQuery query = buildAnatomyQuery();
        backgroundTaskExecutor.runAsync(
                () -> radicalService.queryRadicals(query),
                items -> {
                    latestAnatomyItems = items;
                    updateAnatomyGridHeading();
                    renderRadicalGrid(anatomyGridPane, anatomyEmptyLabel, items, true);
                    if (items.isEmpty()) {
                        if (activeAnatomyPosition != null) {
                            positionDiagramView.updateDiagram(activeAnatomyPosition, "");
                        }
                        return;
                    }
                    boolean stillPresent = selectedRadical != null && items.stream()
                            .anyMatch(item -> item.radical().number() == selectedRadical.radical().number());
                    if (stillPresent) {
                        updateAnatomyCardSelectionStyles(selectedRadical.radical().number());
                    } else if (reselectIfMissing) {
                        selectedRadical = items.getFirst();
                        renderSelectedRadicalDetail(selectedRadical);
                        updateAnatomyCardSelectionStyles(selectedRadical.radical().number());
                    }
                },
                error -> showLocalizedStatus("radicals.status.loadFailed", true)
        );
    }

    private void reloadDrillDownGridAsync() {
        RadicalQuery query = buildDrillDownQuery();
        backgroundTaskExecutor.runAsync(
                () -> radicalService.queryRadicals(query),
                items -> {
                    latestDrillDownItems = items;
                    updateDrillDownTitle();
                    renderRadicalGrid(drillDownGridPane, drillDownEmptyLabel, items, false);
                },
                error -> showLocalizedStatus("radicals.status.loadFailed", true)
        );
    }

    private RadicalQuery buildAnatomyQuery() {
        Integer stroke = anatomyStrokeFilter == null ? null : anatomyStrokeFilter.getValue();
        Integer effectiveStroke = (stroke == null || stroke <= 0) ? null : stroke;
        RadicalMasteryStatus status = parseStatusFilter(anatomyStatusFilter == null ? null : anatomyStatusFilter.getValue());
        String search = anatomySearchField == null ? "" : anatomySearchField.getText();
        return new RadicalQuery(null, activeAnatomyPosition, effectiveStroke, status, false, search);
    }

    private RadicalQuery buildDrillDownQuery() {
        Integer stroke = drillDownStrokeFilter == null ? null : drillDownStrokeFilter.getValue();
        Integer effectiveStroke = (stroke == null || stroke <= 0) ? null : stroke;
        RadicalMasteryStatus status = parseStatusFilter(drillDownStatusFilter == null ? null : drillDownStatusFilter.getValue());
        String search = drillDownSearchField == null ? "" : drillDownSearchField.getText();

        RadicalCategory category = activeDrillDownMode == DrillDownMode.CATEGORY ? activeDrillDownCategory : null;
        boolean commonOnly = activeDrillDownMode == DrillDownMode.COMMON_ONLY;
        if (activeDrillDownMode == DrillDownMode.LEARNING_ONLY && status == null) {
            status = RadicalMasteryStatus.LEARNING;
        }
        return new RadicalQuery(category, null, effectiveStroke, status, commonOnly, search);
    }

    private void openDrillDown(DrillDownMode mode, RadicalCategory category) {
        this.activeDrillDownMode = mode;
        this.activeDrillDownCategory = category;

        updatingControls = true;
        try {
            drillDownSearchField.setText("");
            drillDownStrokeFilter.setValue(0);
            drillDownStatusFilter.setValue(mode == DrillDownMode.LEARNING_ONLY
                    ? RadicalMasteryStatus.LEARNING.name()
                    : "ALL");
        } finally {
            updatingControls = false;
        }

        updateOverviewSubViewVisibility();
        updateQuickPillStyles();
        updateDrillDownTitle();
        reloadDrillDownGridAsync();
    }

    private void updateOverviewSubViewVisibility() {
        boolean showDrillDown = activeDrillDownMode != DrillDownMode.NONE;
        collectionsSectionBox.setVisible(!showDrillDown);
        collectionsSectionBox.setManaged(!showDrillDown);
        categoryDrillDownBox.setVisible(showDrillDown);
        categoryDrillDownBox.setManaged(showDrillDown);
    }

    private void updateQuickPillStyles() {
        quickAllTopicsButton.getStyleClass().remove("radical-quick-pill-active");
        quickAll214Button.getStyleClass().remove("radical-quick-pill-active");
        quickCommonButton.getStyleClass().remove("radical-quick-pill-active");

        switch (activeDrillDownMode) {
            case NONE, CATEGORY, LEARNING_ONLY -> quickAllTopicsButton.getStyleClass().add("radical-quick-pill-active");
            case ALL_214 -> quickAll214Button.getStyleClass().add("radical-quick-pill-active");
            case COMMON_ONLY -> quickCommonButton.getStyleClass().add("radical-quick-pill-active");
        }
    }

    private void updateDrillDownTitle() {
        String title = switch (activeDrillDownMode) {
            case CATEGORY -> activeDrillDownCategory == null
                    ? localizationManager.get("radicals.quick.all214")
                    : localizationManager.get(activeDrillDownCategory.getLabelKey());
            case ALL_214 -> localizationManager.get("radicals.quick.all214");
            case COMMON_ONLY -> localizationManager.get("radicals.quick.common");
            case LEARNING_ONLY -> localizationManager.get("radicals.bento.learningTitle");
            case NONE -> "";
        };
        drillDownTitleLabel.setText(title);
        drillDownCountLabel.setText(localizationManager.get("radicals.count.badge", latestDrillDownItems.size()));
    }

    private void renderDashboardSummary(RadicalDashboardSummary summary) {
        if (summary == null) {
            return;
        }
        masterySummaryPill.setText(localizationManager.get(
                "radicals.header.masteryPill", summary.masteredCount(), summary.totalCount()));

        String percentText = localizationManager.get(
                "radicals.bento.percentMastered",
                String.format(Locale.ROOT, "%.1f", summary.masteredPercent()));
        progressRingView.updateProgress(summary.masteredCount(), summary.totalCount(), percentText);

        masteredCountValueLabel.setText(String.valueOf(summary.masteredCount()));
        learningCountValueLabel.setText(String.valueOf(summary.learningCount()));
        unlearnedCountValueLabel.setText(String.valueOf(summary.unlearnedCount()));

        learningBigCountLabel.setText(String.valueOf(summary.learningCount()));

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
        VBox card = new VBox(9.0);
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
        card.setOnMouseClicked(event -> openDrillDown(DrillDownMode.CATEGORY, catSummary.category()));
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
            pill.getStyleClass().addAll("radical-recent-pill", "japanese-text");
            pill.setOnAction(event -> openRadicalInAnatomy(item));
            SakuraHoverEffectHelper.installCursorGlow(pill);
            MotionHelper.installTactileFeedback(pill);
            recentPillsPane.getChildren().add(pill);
        }
    }

    private void renderRadicalGrid(
            FlowPane targetPane,
            Label emptyLabel,
            List<RadicalItem> items,
            boolean isAnatomyGrid
    ) {
        targetPane.getChildren().clear();
        if (isAnatomyGrid) {
            anatomyCardNodes.clear();
            anatomyResultCountLabel.setText(localizationManager.get("radicals.count.badge", items.size()));
        }

        boolean empty = items == null || items.isEmpty();
        emptyLabel.setVisible(empty);
        emptyLabel.setManaged(empty);
        if (empty) {
            return;
        }

        for (RadicalItem item : items) {
            VBox card = buildRadicalGridCard(item, isAnatomyGrid);
            targetPane.getChildren().add(card);
            if (isAnatomyGrid) {
                anatomyCardNodes.put(item.radical().number(), card);
            }
        }

        if (isAnatomyGrid && selectedRadical != null) {
            updateAnatomyCardSelectionStyles(selectedRadical.radical().number());
        }
    }

    private VBox buildRadicalGridCard(RadicalItem item, boolean isAnatomyGrid) {
        KangxiRadical radical = item.radical();
        VBox card = new VBox(8.0);
        card.setId((isAnatomyGrid ? "anatomyCard_" : "drillCard_") + radical.number());
        card.getStyleClass().add("radical-grid-card");
        card.setCursor(Cursor.HAND);

        // Hàng trên: Ký tự bộ thủ + tên Hán-Việt + nghĩa + huy hiệu số nét + chấm tiến độ
        Label glyphLabel = new Label(resolveCardGlyph(radical, isAnatomyGrid));
        glyphLabel.getStyleClass().addAll("radical-card-glyph", "japanese-text");

        Label nameLabel = new Label(radical.sinoVietnamese());
        nameLabel.getStyleClass().add("radical-card-name");

        Label meaningLabel = new Label("(" + localizedMeaning(radical) + ")");
        meaningLabel.getStyleClass().add("radical-card-meaning");
        meaningLabel.setWrapText(true);
        meaningLabel.setMinWidth(0.0);
        meaningLabel.setMinHeight(Region.USE_PREF_SIZE);

        VBox textColumn = new VBox(2.0, nameLabel, meaningLabel);
        textColumn.setAlignment(Pos.CENTER_LEFT);
        textColumn.setMinWidth(0.0);
        HBox.setHgrow(textColumn, Priority.ALWAYS);

        Label strokeBadge = new Label(localizationManager.get("radicals.strokes.short", radical.strokeCount()));
        strokeBadge.getStyleClass().add("radical-stroke-badge");
        strokeBadge.setMinWidth(Region.USE_PREF_SIZE);

        Region masteryDot = new Region();
        masteryDot.getStyleClass().addAll("radical-legend-dot", statusDotClass(item.status()));

        HBox badgeRow = new HBox(5.0, strokeBadge, masteryDot);
        badgeRow.setAlignment(Pos.CENTER_RIGHT);
        badgeRow.setMinWidth(Region.USE_PREF_SIZE);

        HBox topRow = new HBox(10.0, glyphLabel, textColumn, badgeRow);
        topRow.setAlignment(Pos.CENTER_LEFT);

        // Hàng dưới: 3 chữ Kanji ví dụ có thể nhấp để mở KanjiDetailDialog
        HBox examplesRow = new HBox(8.0);
        examplesRow.setAlignment(Pos.CENTER_LEFT);
        int limit = Math.min(3, radical.exampleKanji().size());
        for (int i = 0; i < limit; i++) {
            String kanji = radical.exampleKanji().get(i);
            Button kanjiBtn = new Button(kanji);
            kanjiBtn.getStyleClass().addAll("radical-example-kanji-btn", "japanese-text");
            kanjiBtn.setOnAction(event -> {
                event.consume();
                openKanjiDialog(kanji);
            });
            examplesRow.getChildren().add(kanjiBtn);
        }

        card.getChildren().addAll(topRow, examplesRow);
        card.setOnMouseClicked(event -> {
            if (isAnatomyGrid) {
                selectRadical(item);
            } else {
                openRadicalInAnatomy(item);
            }
        });
        SakuraHoverEffectHelper.installCursorGlow(card);
        return card;
    }

    private void openRadicalInAnatomy(RadicalItem item) {
        if (item == null) {
            return;
        }
        KangxiRadical radical = item.radical();
        activeAnatomyPosition = radical.position().isClassicAnatomyPosition() ? radical.position() : null;
        updatePositionStripActiveStyles();
        updatingControls = true;
        try {
            anatomySearchField.setText("");
            anatomyStrokeFilter.setValue(0);
            anatomyStatusFilter.setValue("ALL");
        } finally {
            updatingControls = false;
        }
        selectedRadical = item;
        switchViewMode(ViewMode.ANATOMY, true);
        renderSelectedRadicalDetail(item);
        reloadAnatomyGridAsync(false);
        scrollAnatomyGridToRadical(radical.number());
    }

    private void scrollAnatomyGridToRadical(int radicalNumber) {
        javafx.application.Platform.runLater(() -> {
            VBox card = anatomyCardNodes.get(radicalNumber);
            if (card == null || anatomyRightBox == null || anatomyRightScrollPane == null) {
                return;
            }
            anatomyRightBox.applyCss();
            anatomyRightBox.layout();
            double contentHeight = anatomyRightBox.getHeight();
            double viewportHeight = anatomyRightScrollPane.getViewportBounds().getHeight();
            double overflow = contentHeight - viewportHeight;
            if (overflow <= 1.0) {
                anatomyRightScrollPane.setVvalue(0.0);
                return;
            }
            double cardY = card.localToScene(0, 0).getY() - anatomyRightBox.localToScene(0, 0).getY();
            double targetV = Math.max(0.0, Math.min(1.0, (cardY - 24.0) / overflow));
            anatomyRightScrollPane.setVvalue(targetV);
        });
    }

    private void renderByStrokeGroups(List<RadicalItem> items) {
        byStrokeGroupsBox.getChildren().clear();
        byStrokeCountBadge.setText(localizationManager.get("radicals.count.badge", items == null ? 0 : items.size()));

        boolean empty = items == null || items.isEmpty();
        byStrokeEmptyLabel.setVisible(empty);
        byStrokeEmptyLabel.setManaged(empty);
        if (empty) {
            return;
        }

        Map<Integer, List<RadicalItem>> grouped = new LinkedHashMap<>();
        for (RadicalItem item : items) {
            grouped.computeIfAbsent(item.radical().strokeCount(), key -> new ArrayList<>()).add(item);
        }

        for (Map.Entry<Integer, List<RadicalItem>> entry : grouped.entrySet()) {
            byStrokeGroupsBox.getChildren().add(buildStrokeGroupSection(entry.getKey(), entry.getValue()));
        }
    }

    private VBox buildStrokeGroupSection(int strokeCount, List<RadicalItem> groupItems) {
        VBox section = new VBox(10.0);
        section.setId("strokeGroup_" + strokeCount);
        section.getStyleClass().addAll("card-panel", "radical-stroke-group-card");

        int total = groupItems.size();
        int learned = (int) groupItems.stream()
                .filter(item -> item.status() == RadicalMasteryStatus.MASTERED)
                .count();
        boolean allLearned = total > 0 && learned == total;

        Label strokeTitle = new Label(localizationManager.get("radicals.strokes.short", strokeCount));
        strokeTitle.getStyleClass().add("radical-stroke-group-title");

        Label totalPill = new Label(localizationManager.get("radicals.count.badge", total));
        totalPill.getStyleClass().add("radical-stroke-badge");

        Label progressPill = new Label(localizationManager.get("radicals.strokes.groupProgress", learned, total));
        progressPill.setId("strokeGroupProgress_" + strokeCount);
        progressPill.getStyleClass().add("radical-category-count");

        ProgressBar groupProgressBar = new ProgressBar(total == 0 ? 0.0 : (double) learned / (double) total);
        groupProgressBar.setPrefWidth(130.0);
        groupProgressBar.getStyleClass().add("radical-category-progress");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button groupActionBtn = new Button(localizationManager.get(
                allLearned ? "radicals.strokes.resetUnlearned" : "radicals.strokes.markAllLearned"));
        groupActionBtn.setId("strokeGroupToggle_" + strokeCount);
        groupActionBtn.getStyleClass().add(allLearned ? "secondary-button" : "radical-group-mark-btn");
        groupActionBtn.setGraphic(VectorIconHelper.createIcon(
                allLearned ? Icon.REFRESH : Icon.CHECK,
                13.0,
                allLearned ? "vector-icon-primary" : "vector-icon-accent"));
        groupActionBtn.setContentDisplay(ContentDisplay.LEFT);
        List<Integer> groupNumbers = groupItems.stream()
                .map(item -> item.radical().number())
                .toList();
        RadicalMasteryStatus nextGroupStatus = allLearned
                ? RadicalMasteryStatus.UNLEARNED
                : RadicalMasteryStatus.MASTERED;
        groupActionBtn.setOnAction(event -> handleMarkStrokeGroup(groupNumbers, nextGroupStatus));
        MotionHelper.installTactileFeedback(groupActionBtn);

        HBox header = new HBox(10.0, strokeTitle, totalPill, progressPill, groupProgressBar, spacer, groupActionBtn);
        header.setAlignment(Pos.CENTER_LEFT);

        FlowPane cardsFlow = new FlowPane(10.0, 10.0);
        for (RadicalItem item : groupItems) {
            cardsFlow.getChildren().add(buildStrokeRadicalCard(item));
        }

        section.getChildren().addAll(header, cardsFlow);
        return section;
    }

    private VBox buildStrokeRadicalCard(RadicalItem item) {
        KangxiRadical radical = item.radical();
        boolean learned = item.status() == RadicalMasteryStatus.MASTERED;

        VBox card = new VBox(8.0);
        card.setId("strokeCard_" + radical.number());
        card.getStyleClass().add("radical-stroke-item-card");
        if (learned) {
            card.getStyleClass().add("radical-stroke-item-card-learned");
        }
        card.setCursor(Cursor.HAND);

        Label numLabel = new Label("#" + radical.number());
        numLabel.getStyleClass().add("radical-stroke-badge");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button toggleBtn = new Button(localizationManager.get(
                learned ? "radicals.strokes.learned" : "radicals.strokes.unlearned"));
        toggleBtn.setId("strokeLearnedToggle_" + radical.number());
        toggleBtn.getStyleClass().add("radical-learned-toggle-btn");
        if (learned) {
            toggleBtn.getStyleClass().add("radical-learned-toggle-btn-active");
            toggleBtn.setGraphic(VectorIconHelper.createIcon(Icon.CHECK, 12.0, "vector-icon-white"));
            toggleBtn.setContentDisplay(ContentDisplay.LEFT);
        }
        toggleBtn.setOnAction(event -> {
            event.consume();
            handleToggleIndividualLearned(radical.number(), item.status());
        });
        MotionHelper.installTactileFeedback(toggleBtn);

        HBox topBar = new HBox(6.0, numLabel, spacer, toggleBtn);
        topBar.setAlignment(Pos.CENTER_LEFT);

        Label glyphLabel = new Label(radical.symbol());
        glyphLabel.getStyleClass().addAll("radical-card-glyph", "japanese-text");

        String nameText = radical.variants().isEmpty()
                ? radical.sinoVietnamese()
                : radical.sinoVietnamese() + " (" + String.join(" ", radical.variants()) + ")";
        Label nameLabel = new Label(nameText);
        nameLabel.getStyleClass().add("radical-card-name");
        nameLabel.setWrapText(true);
        nameLabel.setMinHeight(Region.USE_PREF_SIZE);

        Label meaningLabel = new Label(localizedMeaning(radical));
        meaningLabel.getStyleClass().add("radical-card-meaning");
        meaningLabel.setWrapText(true);
        meaningLabel.setMinWidth(0.0);
        meaningLabel.setMinHeight(Region.USE_PREF_SIZE);

        VBox infoCol = new VBox(2.0, nameLabel, meaningLabel);
        infoCol.setAlignment(Pos.CENTER_LEFT);
        infoCol.setMinWidth(0.0);
        HBox.setHgrow(infoCol, Priority.ALWAYS);

        HBox body = new HBox(10.0, glyphLabel, infoCol);
        body.setAlignment(Pos.CENTER_LEFT);

        card.getChildren().addAll(topBar, body);
        card.setOnMouseClicked(event -> openRadicalInAnatomy(item));
        SakuraHoverEffectHelper.installCursorGlow(card);
        return card;
    }

    private void handleToggleIndividualLearned(int radicalNumber, RadicalMasteryStatus currentStatus) {
        RadicalMasteryStatus next = currentStatus == RadicalMasteryStatus.MASTERED
                ? RadicalMasteryStatus.UNLEARNED
                : RadicalMasteryStatus.MASTERED;
        backgroundTaskExecutor.runAsync(
                () -> {
                    radicalService.setStatus(radicalNumber, next);
                    return null;
                },
                ignored -> loadDashboardAndAnatomyAsync(false),
                error -> showLocalizedStatus("radicals.status.updateFailed", true)
        );
    }

    private void handleMarkStrokeGroup(List<Integer> radicalNumbers, RadicalMasteryStatus targetStatus) {
        backgroundTaskExecutor.runAsync(
                () -> {
                    radicalService.markBatchStatus(radicalNumbers, targetStatus);
                    return null;
                },
                ignored -> loadDashboardAndAnatomyAsync(false),
                error -> showLocalizedStatus("radicals.status.updateFailed", true)
        );
    }

    private void renderSelectedRadicalDetail(RadicalItem item) {
        if (item == null) {
            return;
        }
        KangxiRadical radical = item.radical();

        positionDiagramView.updateDiagram(radical.position(), resolveDiagramGlyph(radical));
        diagramPositionBadge.setText(localizationManager.get(radical.position().getLabelKey()));

        selectedGlyphLabel.setText(radical.symbol());
        selectedNameLabel.setText(radical.sinoVietnamese());
        selectedNumberBadge.setText("#" + radical.number());
        selectedStrokeBadge.setText(localizationManager.get("radicals.strokes.short", radical.strokeCount()));
        selectedMeaningLabel.setText(localizedMeaning(radical));
        selectedReadingLabel.setText(radical.readingJa());

        if (!radical.variants().isEmpty()) {
            selectedVariantsLabel.setText(localizationManager.get(
                    "radicals.detail.variants", String.join("  ", radical.variants())));
            selectedVariantsLabel.setVisible(true);
            selectedVariantsLabel.setManaged(true);
        } else {
            selectedVariantsLabel.setVisible(false);
            selectedVariantsLabel.setManaged(false);
        }

        String mnemonic = isVietnameseLocale() ? radical.mnemonicVi() : radical.mnemonicEn();
        selectedMnemonicLabel.setText(mnemonic == null ? "" : mnemonic);

        updateMasteryToggleButton(item.status());
        renderFormulasCard(radical.compositionFormulas());

        SakuraHoverEffectHelper.scheduleScrollPaneMinWidthSync(
                anatomyLeftScrollPane, anatomyLeftBox, LEFT_PANE_FLOOR_MIN_WIDTH);
    }

    private void updateMasteryToggleButton(RadicalMasteryStatus status) {
        String key = switch (status) {
            case UNLEARNED -> "radicals.action.markLearning";
            case LEARNING -> "radicals.action.markMastered";
            case MASTERED -> "radicals.action.statusMastered";
        };
        toggleMasteryButton.setText(localizationManager.get(key));
        toggleMasteryButton.getStyleClass().remove("radical-mastered-btn");
        if (status == RadicalMasteryStatus.MASTERED) {
            toggleMasteryButton.getStyleClass().add("radical-mastered-btn");
            toggleMasteryButton.setGraphic(VectorIconHelper.createIcon(Icon.CHECK, 14.0, "vector-icon-emerald"));
        } else {
            toggleMasteryButton.setGraphic(VectorIconHelper.createIcon(Icon.SPARKLES, 14.0, "vector-icon-accent"));
        }
        toggleMasteryButton.setContentDisplay(ContentDisplay.LEFT);
    }

    private void renderFormulasCard(List<RadicalFormula> formulas) {
        formulasListBox.getChildren().clear();
        if (formulas == null || formulas.isEmpty()) {
            Label empty = new Label(localizationManager.get("radicals.anatomy.noFormulas"));
            empty.getStyleClass().add("screen-subtitle");
            formulasListBox.getChildren().add(empty);
            return;
        }
        for (RadicalFormula formula : formulas) {
            HBox row = new HBox(8.0);
            row.setAlignment(Pos.CENTER);
            row.getStyleClass().add("radical-formula-row");

            VBox leftTerm = buildFormulaTermBox(formula.radical(), formula.radicalMeaningVi(), false);
            Label plus = new Label("+");
            plus.getStyleClass().add("radical-formula-operator");
            VBox midTerm = buildFormulaTermBox(formula.other(), formula.otherMeaningVi(), false);
            Label equals = new Label("=");
            equals.getStyleClass().add("radical-formula-operator");
            VBox resultTerm = buildFormulaTermBox(formula.result(), formula.resultMeaningVi(), true);
            resultTerm.setCursor(Cursor.HAND);
            resultTerm.setOnMouseClicked(event -> openKanjiDialog(formula.result()));
            MotionHelper.installTactileFeedback(resultTerm);

            HBox.setHgrow(leftTerm, Priority.ALWAYS);
            HBox.setHgrow(midTerm, Priority.ALWAYS);
            HBox.setHgrow(resultTerm, Priority.ALWAYS);
            row.getChildren().addAll(leftTerm, plus, midTerm, equals, resultTerm);
            formulasListBox.getChildren().add(row);
        }
    }

    private VBox buildFormulaTermBox(String glyph, String caption, boolean highlightResult) {
        Label glyphLabel = new Label(glyph);
        glyphLabel.getStyleClass().addAll(
                highlightResult ? "radical-formula-result-glyph" : "radical-formula-glyph",
                "japanese-text"
        );
        Label captionLabel = new Label(caption);
        captionLabel.getStyleClass().add("radical-formula-caption");

        VBox box = new VBox(2.0, glyphLabel, captionLabel);
        box.setAlignment(Pos.CENTER);
        box.getStyleClass().add(highlightResult ? "radical-formula-result-box" : "radical-formula-term-box");
        return box;
    }

    private void updatePositionStripActiveStyles() {
        String activeKey = activeAnatomyPosition == null ? "ALL" : activeAnatomyPosition.name();
        for (Map.Entry<String, Button> entry : positionTabButtons.entrySet()) {
            Button btn = entry.getValue();
            btn.getStyleClass().remove("radical-position-pill-active");
            if (entry.getKey().equals(activeKey)) {
                btn.getStyleClass().add("radical-position-pill-active");
            }
        }
    }

    private void updateAnatomyGridHeading() {
        if (activeAnatomyPosition == null) {
            anatomyGridHeadingLabel.setText(localizationManager.get("radicals.anatomy.gridHeadingAll"));
        } else {
            anatomyGridHeadingLabel.setText(localizationManager.get(
                    "radicals.anatomy.gridHeadingPosition",
                    localizationManager.get(activeAnatomyPosition.getLabelKey())
            ));
        }
    }

    private void updateAnatomyCardSelectionStyles(int selectedNumber) {
        for (Map.Entry<Integer, VBox> entry : anatomyCardNodes.entrySet()) {
            VBox card = entry.getValue();
            card.getStyleClass().remove("radical-grid-card-selected");
            if (entry.getKey() == selectedNumber) {
                card.getStyleClass().add("radical-grid-card-selected");
            }
        }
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
                dictionaryLookupService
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
                    first.resultMeaningVi(),
                    isVietnameseLocale() ? DefinitionLanguage.VI : DefinitionLanguage.EN,
                    0
            ));
        }
        return new CardEditorDialog.CardPrefillData(
                TargetLanguage.JA,
                CardType.VOCABULARY,
                radical.symbol(),
                radical.readingJa(),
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
                deckTitle -> showLocalizedStatus("radicals.status.cardSaved", false, form.term(), deckTitle),
                error -> showLocalizedStatus("radicals.status.saveFailed", true)
        );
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

    private String resolveDiagramGlyph(KangxiRadical radical) {
        if (!radical.variants().isEmpty() && radical.position().isClassicAnatomyPosition()) {
            return radical.variants().getFirst();
        }
        return radical.symbol();
    }

    private String resolveCardGlyph(KangxiRadical radical, boolean isAnatomyGrid) {
        if (isAnatomyGrid && !radical.variants().isEmpty() && radical.position() == RadicalPosition.HEN) {
            return radical.variants().getFirst();
        }
        return radical.symbol();
    }

    private String localizedMeaning(KangxiRadical radical) {
        return isVietnameseLocale() ? radical.meaningVi() : radical.meaningEn();
    }

    private boolean isVietnameseLocale() {
        Locale locale = localizationManager.getLocale();
        return locale == null || "vi".equalsIgnoreCase(locale.getLanguage());
    }

    private String formatStrokeOption(int stroke) {
        if (stroke <= 0) {
            return localizationManager.get("radicals.filter.allStrokes");
        }
        return localizationManager.get("radicals.strokes.short", stroke);
    }

    private String formatStatusOption(String raw) {
        if (raw == null || "ALL".equals(raw)) {
            return localizationManager.get("radicals.filter.allStatuses");
        }
        return switch (RadicalMasteryStatus.valueOf(raw)) {
            case UNLEARNED -> localizationManager.get("radicals.status.unlearned");
            case LEARNING -> localizationManager.get("radicals.status.learning");
            case MASTERED -> localizationManager.get("radicals.status.mastered");
        };
    }

    private static RadicalMasteryStatus parseStatusFilter(String raw) {
        if (raw == null || raw.isBlank() || "ALL".equals(raw)) {
            return null;
        }
        return RadicalMasteryStatus.valueOf(raw);
    }

    private static String statusDotClass(RadicalMasteryStatus status) {
        return switch (status) {
            case MASTERED -> "radical-dot-mastered";
            case LEARNING -> "radical-dot-learning";
            case UNLEARNED -> "radical-dot-unlearned";
        };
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

    private record LoadedSnapshot(
            RadicalDashboardSummary summary,
            List<RadicalItem> anatomyItems,
            List<RadicalItem> drillDownItems,
            List<RadicalItem> byStrokeItems
    ) {
    }
}
