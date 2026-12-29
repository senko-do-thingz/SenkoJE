package com.senkoje.presentation.controller;

import com.senkoje.application.service.AppSettingsService;
import com.senkoje.application.service.DeckService;
import com.senkoje.application.service.StatisticsService;
import com.senkoje.domain.fsrs.FsrsParameters;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.statistics.DailyDueCount;
import com.senkoje.domain.statistics.DailyReviewActivity;
import com.senkoje.domain.statistics.DueForecast;
import com.senkoje.domain.statistics.Histogram;
import com.senkoje.domain.statistics.HistogramBucket;
import com.senkoje.domain.statistics.MaturityBreakdown;
import com.senkoje.domain.statistics.RetentionRate;
import com.senkoje.domain.statistics.RetentionSummary;
import com.senkoje.domain.statistics.ReviewActivity;
import com.senkoje.domain.statistics.StatisticsPeriod;
import com.senkoje.domain.statistics.StatisticsSnapshot;
import com.senkoje.presentation.i18n.LocalizationManager;
import com.senkoje.presentation.navigation.RefreshableView;
import com.senkoje.presentation.theme.MotionHelper;
import com.senkoje.presentation.theme.VectorIconHelper;
import com.senkoje.presentation.theme.VectorIconHelper.Icon;
import com.senkoje.presentation.util.BackgroundTaskExecutor;
import java.time.Clock;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.chart.BarChart;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.StackedBarChart;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;

/**
 * Bộ điều khiển màn hình Thống kê FSRS-6 (Statistics) hiển thị hàng chỉ số KPI
 * (bao gồm tỷ lệ ghi nhớ thực tế, tổng lượt ôn, thời gian trung bình và số thẻ khó nhớ thực tế),
 * dự báo đến hạn 30 ngày, hoạt động ôn tập theo ngày, thanh phân bổ trưởng thành 6 nhóm
 * và các biểu đồ phân bố độ ổn định, độ khó và xác suất nhớ lại hiện tại.
 */
public class StatisticsController implements RefreshableView {

    private static final DateTimeFormatter SHORT_DATE_FORMATTER = DateTimeFormatter.ofPattern("dd/MM");
    private static final DateTimeFormatter FULL_DATE_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final int MAX_VISIBLE_ACTIVITY_TICKS = 35;

    private static final StringConverter<Number> INTEGER_TICK_FORMATTER = new StringConverter<>() {
        @Override
        public String toString(Number value) {
            if (value == null) {
                return "";
            }
            double d = value.doubleValue();
            if (Math.abs(d - Math.rint(d)) > 1e-6) {
                return "";
            }
            return Long.toString(Math.round(d));
        }

        @Override
        public Number fromString(String text) {
            return Long.parseLong(text);
        }
    };

    private final StatisticsService statisticsService;
    private final DeckService deckService;
    private final AppSettingsService appSettingsService;
    private final LocalizationManager localizationManager;
    private final BackgroundTaskExecutor backgroundTaskExecutor;
    private final Clock clock;

    // Bộ đếm thế hệ đơn điệu giúp loại bỏ kết quả bất đồng bộ cũ khi người dùng đổi bộ lọc nhanh
    private final AtomicLong loadGeneration = new AtomicLong(0L);

    private boolean updatingFilters;
    private StatisticsSnapshot latestSnapshot;
    private int latestLeechCount;
    private String latestParameterVersion = FsrsParameters.DEFAULT_PARAMETER_VERSION;
    private TargetLanguage latestLanguage = TargetLanguage.JA;

    @FXML
    private ScrollPane statisticsScrollPane;
    @FXML
    private VBox statisticsRootContainer;

    @FXML
    private Label titleLabel;
    @FXML
    private Label subtitleLabel;
    @FXML
    private Button refreshButton;

    @FXML
    private HBox filterToolbar;
    @FXML
    private Label deckFilterLabel;
    @FXML
    private ComboBox<DeckFilterOption> deckFilterComboBox;
    @FXML
    private Label periodFilterLabel;
    @FXML
    private ComboBox<StatisticsPeriod> periodFilterComboBox;
    @FXML
    private Label activeLanguageBadgeLabel;

    @FXML
    private VBox loadingStateBox;
    @FXML
    private Label loadingLabel;

    @FXML
    private VBox emptyStateBox;
    @FXML
    private StackPane emptyIconHost;
    @FXML
    private Label emptyTitleLabel;
    @FXML
    private Label emptyDescriptionLabel;

    @FXML
    private VBox contentBox;

    @FXML
    private GridPane kpiGrid;
    @FXML
    private VBox kpiOverallRetentionCard;
    @FXML
    private VBox kpiYoungRetentionCard;
    @FXML
    private VBox kpiMatureRetentionCard;
    @FXML
    private VBox kpiReviewsCard;
    @FXML
    private VBox kpiAvgTimeCard;
    @FXML
    private VBox kpiLeechCard;

    @FXML
    private StackPane kpiOverallRetentionIconHost;
    @FXML
    private StackPane kpiYoungRetentionIconHost;
    @FXML
    private StackPane kpiMatureRetentionIconHost;
    @FXML
    private StackPane kpiReviewsIconHost;
    @FXML
    private StackPane kpiAvgTimeIconHost;
    @FXML
    private StackPane kpiLeechIconHost;

    @FXML
    private Label overallRetentionLabel;
    @FXML
    private Label overallRetentionValue;
    @FXML
    private Label overallRetentionSubLabel;
    @FXML
    private Label youngRetentionLabel;
    @FXML
    private Label youngRetentionValue;
    @FXML
    private Label youngRetentionSubLabel;
    @FXML
    private Label matureRetentionLabel;
    @FXML
    private Label matureRetentionValue;
    @FXML
    private Label matureRetentionSubLabel;
    @FXML
    private Label reviewsCountLabel;
    @FXML
    private Label reviewsCountValue;
    @FXML
    private Label reviewsCountSubLabel;
    @FXML
    private Label avgTimeLabel;
    @FXML
    private Label avgTimeValue;
    @FXML
    private Label avgTimeSubLabel;
    @FXML
    private Label leechCountLabel;
    @FXML
    private Label leechCountValue;
    @FXML
    private Label leechCountSubLabel;
    @FXML
    private HBox kpiParameterCard;
    @FXML
    private StackPane kpiParameterIconHost;
    @FXML
    private Label activeParameterTitleLabel;
    @FXML
    private Label activeParameterModeBadge;
    @FXML
    private Label activeParameterVersionValue;

    @FXML
    private VBox dueForecastCard;
    @FXML
    private Label dueForecastTitleLabel;
    @FXML
    private Label dueForecastSubtitleLabel;
    @FXML
    private Label dueForecastTotalBadge;
    @FXML
    private StackedBarChart<String, Number> dueForecastChart;
    @FXML
    private CategoryAxis dueForecastXAxis;
    @FXML
    private NumberAxis dueForecastYAxis;

    @FXML
    private VBox reviewActivityCard;
    @FXML
    private Label reviewActivityTitleLabel;
    @FXML
    private Label reviewActivitySubtitleLabel;
    @FXML
    private Label reviewActivityTotalBadge;
    @FXML
    private BarChart<String, Number> reviewActivityChart;
    @FXML
    private CategoryAxis reviewActivityXAxis;
    @FXML
    private NumberAxis reviewActivityYAxis;
    @FXML
    private HBox reviewActivityRangeRow;
    @FXML
    private Label reviewActivityRangeStartLabel;
    @FXML
    private Label reviewActivityRangeMidLabel;
    @FXML
    private Label reviewActivityRangeEndLabel;

    @FXML
    private VBox maturityCard;
    @FXML
    private Label maturityTitleLabel;
    @FXML
    private Label maturitySubtitleLabel;
    @FXML
    private Label maturityTotalBadge;
    @FXML
    private GridPane maturitySegmentedBar;
    @FXML
    private ColumnConstraints maturityNewCol;
    @FXML
    private ColumnConstraints maturityLearningCol;
    @FXML
    private ColumnConstraints maturityRelearningCol;
    @FXML
    private ColumnConstraints maturityYoungCol;
    @FXML
    private ColumnConstraints maturityMatureCol;
    @FXML
    private ColumnConstraints maturitySuspendedCol;
    @FXML
    private Region maturityNewSegment;
    @FXML
    private Region maturityLearningSegment;
    @FXML
    private Region maturityRelearningSegment;
    @FXML
    private Region maturityYoungSegment;
    @FXML
    private Region maturityMatureSegment;
    @FXML
    private Region maturitySuspendedSegment;
    @FXML
    private GridPane maturityLegendGrid;

    @FXML
    private GridPane histogramsRowGrid;
    @FXML
    private VBox stabilityCard;
    @FXML
    private Label stabilityTitleLabel;
    @FXML
    private Label stabilitySubtitleLabel;
    @FXML
    private BarChart<String, Number> stabilityChart;
    @FXML
    private CategoryAxis stabilityXAxis;
    @FXML
    private NumberAxis stabilityYAxis;

    @FXML
    private VBox difficultyCard;
    @FXML
    private Label difficultyTitleLabel;
    @FXML
    private Label difficultySubtitleLabel;
    @FXML
    private BarChart<String, Number> difficultyChart;
    @FXML
    private CategoryAxis difficultyXAxis;
    @FXML
    private NumberAxis difficultyYAxis;

    @FXML
    private VBox retrievabilityCard;
    @FXML
    private Label retrievabilityTitleLabel;
    @FXML
    private Label retrievabilitySubtitleLabel;
    @FXML
    private BarChart<String, Number> retrievabilityChart;
    @FXML
    private CategoryAxis retrievabilityXAxis;
    @FXML
    private NumberAxis retrievabilityYAxis;

    /**
     * Lựa chọn bộ thẻ trong thanh lọc (null deckId đại diện cho tất cả bộ thẻ thuộc ngôn ngữ đang học).
     *
     * @param deckId mã bộ thẻ hoặc null nếu chọn tất cả bộ thẻ
     * @param title tên bộ thẻ (null khi chọn tất cả bộ thẻ)
     */
    public record DeckFilterOption(Long deckId, String title) {
        public static DeckFilterOption allDecks() {
            return new DeckFilterOption(null, null);
        }

        public boolean isAllDecks() {
            return deckId == null;
        }
    }

    private record LoadedStatisticsData(
            TargetLanguage language,
            List<Deck> decks,
            Long effectiveDeckId,
            StatisticsSnapshot snapshot,
            int leechCount,
            String activeParameterVersion
    ) {
    }

    /**
     * Khởi tạo bộ điều khiển màn hình Thống kê với các dịch vụ ứng dụng cần thiết.
     *
     * @param statisticsService dịch vụ tổng hợp thống kê FSRS-6
     * @param deckService dịch vụ bộ thẻ để tải danh sách bộ thẻ theo ngôn ngữ đang học
     * @param appSettingsService dịch vụ cài đặt để đọc ngôn ngữ đang học hiện hành (có thể null)
     * @param localizationManager trình quản lý đa ngôn ngữ VI/EN
     * @param backgroundTaskExecutor bộ thực thi tác vụ nền
     * @param clock nguồn thời gian ứng dụng
     */
    public StatisticsController(
            StatisticsService statisticsService,
            DeckService deckService,
            AppSettingsService appSettingsService,
            LocalizationManager localizationManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            Clock clock
    ) {
        this.statisticsService = Objects.requireNonNull(statisticsService, "statisticsService must not be null");
        this.deckService = Objects.requireNonNull(deckService, "deckService must not be null");
        this.appSettingsService = appSettingsService;
        this.localizationManager = Objects.requireNonNull(
                localizationManager, "localizationManager must not be null");
        this.backgroundTaskExecutor = Objects.requireNonNull(
                backgroundTaskExecutor, "backgroundTaskExecutor must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @FXML
    private void initialize() {
        configureIconsAndCharts();
        configureFilterControls();
        bindLocalizedLabels();
        updateActiveLanguageBadge(resolveActiveLanguage());

        // Tự động cập nhật nhãn trục, chú giải, tooltip, bộ lọc và KPI khi chuyển ngôn ngữ VI <-> EN
        localizationManager.localeProperty().addListener((obs, oldLocale, newLocale) -> {
            refreshFilterComboRenderers();
            updateActiveLanguageBadge(latestLanguage);
            updateChartAxisLabels();
            if (latestSnapshot != null) {
                renderSnapshot(latestSnapshot, latestLeechCount, latestParameterVersion);
            }
        });
    }

    @FXML
    private void handleRefresh() {
        refresh();
    }

    @Override
    public void refresh() {
        long generation = loadGeneration.incrementAndGet();
        Long requestedDeckId = getSelectedDeckId();
        StatisticsPeriod requestedPeriod = getSelectedPeriod();
        showLoadingState();

        backgroundTaskExecutor.runAsync(
                () -> {
                    TargetLanguage activeLanguage = resolveActiveLanguage();
                    List<Deck> languageDecks = deckService.searchDecks(null, activeLanguage, null);
                    Long effectiveDeckId = resolveValidDeckId(requestedDeckId, languageDecks);
                    StatisticsSnapshot snapshot = statisticsService.getSnapshot(
                            activeLanguage,
                            effectiveDeckId,
                            requestedPeriod,
                            clock.instant()
                    );
                    int leechCount = statisticsService.countLeeches(activeLanguage, effectiveDeckId);
                    String activeParameterVersion = statisticsService.getActiveParameterVersion(activeLanguage);
                    return new LoadedStatisticsData(
                            activeLanguage,
                            languageDecks,
                            effectiveDeckId,
                            snapshot,
                            leechCount,
                            activeParameterVersion
                    );
                },
                loaded -> {
                    if (generation != loadGeneration.get()) {
                        return;
                    }
                    latestLanguage = loaded.language();
                    latestSnapshot = loaded.snapshot();
                    latestLeechCount = loaded.leechCount();
                    latestParameterVersion = loaded.activeParameterVersion();
                    syncDeckFilterItems(loaded.decks(), loaded.effectiveDeckId());
                    updateActiveLanguageBadge(loaded.language());
                    renderSnapshot(loaded.snapshot(), loaded.leechCount(), loaded.activeParameterVersion());
                },
                error -> {
                    if (generation != loadGeneration.get()) {
                        return;
                    }
                    showEmptyState();
                }
        );
    }

    private void configureIconsAndCharts() {
        refreshButton.setGraphic(VectorIconHelper.createIcon(Icon.REFRESH, 15.0));
        MotionHelper.installTactileFeedback(refreshButton);

        // Gắn các lớp CSS phụ bằng API JavaFX để tránh dấu phẩy thừa trong thuộc tính styleClass của FXML
        activeLanguageBadgeLabel.getStyleClass().add("badge-accent");
        loadingStateBox.getStyleClass().add("statistics-loading-box");
        dueForecastTotalBadge.getStyleClass().add("badge-sakura");
        reviewActivityTotalBadge.getStyleClass().add("badge-accent");
        maturityTotalBadge.getStyleClass().add("badge-accent");
        dueForecastChart.getStyleClass().add("statistics-forecast-chart");
        reviewActivityChart.getStyleClass().add("statistics-activity-chart");
        stabilityChart.getStyleClass().add("statistics-stability-chart");
        difficultyChart.getStyleClass().add("statistics-difficulty-chart");
        retrievabilityChart.getStyleClass().add("statistics-retrievability-chart");

        emptyIconHost.getChildren().setAll(
                VectorIconHelper.createKpiIconBadge(Icon.STATISTICS, "kpi-icon-sakura", "vector-icon-sakura"));

        kpiOverallRetentionIconHost.getChildren().setAll(
                VectorIconHelper.createKpiIconBadge(Icon.CHECK, "kpi-icon-emerald", "vector-icon-emerald"));
        kpiYoungRetentionIconHost.getChildren().setAll(
                VectorIconHelper.createKpiIconBadge(Icon.SPARKLES, "kpi-icon-blue", "vector-icon-blue"));
        kpiMatureRetentionIconHost.getChildren().setAll(
                VectorIconHelper.createKpiIconBadge(Icon.GRADUATION, "kpi-icon-violet", "vector-icon-violet"));
        kpiReviewsIconHost.getChildren().setAll(
                VectorIconHelper.createKpiIconBadge(Icon.STATISTICS, "kpi-icon-sakura", "vector-icon-sakura"));
        kpiAvgTimeIconHost.getChildren().setAll(
                VectorIconHelper.createKpiIconBadge(Icon.CLOCK, "kpi-icon-cyan", "vector-icon-cyan"));
        kpiLeechIconHost.getChildren().setAll(
                VectorIconHelper.createKpiIconBadge(Icon.FLAME, "kpi-icon-danger", "vector-icon-danger"));
        if (kpiParameterIconHost != null) {
            kpiParameterIconHost.getChildren().setAll(
                    VectorIconHelper.createKpiIconBadge(Icon.SETTINGS, "kpi-icon-violet", "vector-icon-violet"));
        }

        // Tắt hoàn toàn hiệu ứng animation của mọi biểu đồ JavaFX để tránh lỗi hiển thị khi làm mới nhanh hoặc chạy headless
        dueForecastChart.setAnimated(false);
        reviewActivityChart.setAnimated(false);
        stabilityChart.setAnimated(false);
        difficultyChart.setAnimated(false);
        retrievabilityChart.setAnimated(false);

        dueForecastXAxis.setAnimated(false);
        dueForecastYAxis.setAnimated(false);
        reviewActivityXAxis.setAnimated(false);
        reviewActivityYAxis.setAnimated(false);
        stabilityXAxis.setAnimated(false);
        stabilityYAxis.setAnimated(false);
        difficultyXAxis.setAnimated(false);
        difficultyYAxis.setAnimated(false);
        retrievabilityXAxis.setAnimated(false);
        retrievabilityYAxis.setAnimated(false);

        dueForecastXAxis.setAutoRanging(false);
        reviewActivityXAxis.setAutoRanging(false);
        stabilityXAxis.setAutoRanging(false);
        difficultyXAxis.setAutoRanging(false);
        retrievabilityXAxis.setAutoRanging(false);
    }

    private void configureFilterControls() {
        updatingFilters = true;
        try {
            deckFilterComboBox.setItems(FXCollections.observableArrayList(DeckFilterOption.allDecks()));
            deckFilterComboBox.setValue(DeckFilterOption.allDecks());

            periodFilterComboBox.setItems(FXCollections.observableArrayList(StatisticsPeriod.values()));
            periodFilterComboBox.setValue(StatisticsPeriod.LAST_30_DAYS);

            refreshFilterComboRenderers();
        } finally {
            updatingFilters = false;
        }

        deckFilterComboBox.valueProperty().addListener((obs, oldVal, newVal) -> {
            if (!updatingFilters && newVal != null) {
                refresh();
            }
        });
        periodFilterComboBox.valueProperty().addListener((obs, oldVal, newVal) -> {
            if (!updatingFilters && newVal != null) {
                refresh();
            }
        });
    }

    private void refreshFilterComboRenderers() {
        boolean previousFlag = updatingFilters;
        updatingFilters = true;
        try {
            deckFilterComboBox.setCellFactory(listView -> createDeckFilterCell());
            deckFilterComboBox.setButtonCell(createDeckFilterCell());
            DeckFilterOption currentDeck = deckFilterComboBox.getValue();
            if (currentDeck != null) {
                deckFilterComboBox.setValue(null);
                deckFilterComboBox.setValue(currentDeck);
            }

            periodFilterComboBox.setCellFactory(listView -> createPeriodFilterCell());
            periodFilterComboBox.setButtonCell(createPeriodFilterCell());
            StatisticsPeriod currentPeriod = periodFilterComboBox.getValue();
            if (currentPeriod != null) {
                periodFilterComboBox.setValue(null);
                periodFilterComboBox.setValue(currentPeriod);
            }
        } finally {
            updatingFilters = previousFlag;
        }
    }

    private ListCell<DeckFilterOption> createDeckFilterCell() {
        return new ListCell<>() {
            @Override
            protected void updateItem(DeckFilterOption item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else if (item.isAllDecks()) {
                    setText(localizationManager.get("statistics.filter.allDecks"));
                } else {
                    setText(item.title());
                }
            }
        };
    }

    private ListCell<StatisticsPeriod> createPeriodFilterCell() {
        return new ListCell<>() {
            @Override
            protected void updateItem(StatisticsPeriod item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else {
                    setText(formatPeriodLabel(item));
                }
            }
        };
    }

    private void bindLocalizedLabels() {
        localizationManager.bind(titleLabel, "statistics.title");
        localizationManager.bind(subtitleLabel, "statistics.subtitle");
        localizationManager.bind(refreshButton, "common.refresh");

        localizationManager.bind(deckFilterLabel, "statistics.filter.deck");
        localizationManager.bind(periodFilterLabel, "statistics.filter.period");

        localizationManager.bind(loadingLabel, "statistics.loading");
        localizationManager.bind(emptyTitleLabel, "statistics.empty.title");
        localizationManager.bind(emptyDescriptionLabel, "statistics.empty.description");

        localizationManager.bind(overallRetentionLabel, "statistics.kpi.overallRetention");
        localizationManager.bind(youngRetentionLabel, "statistics.kpi.youngRetention");
        localizationManager.bind(matureRetentionLabel, "statistics.kpi.matureRetention");
        localizationManager.bind(reviewsCountLabel, "statistics.kpi.reviews");
        localizationManager.bind(avgTimeLabel, "statistics.kpi.avgTime");
        localizationManager.bind(leechCountLabel, "statistics.kpi.leeches");
        if (activeParameterTitleLabel != null) {
            localizationManager.bind(activeParameterTitleLabel, "statistics.kpi.parameterVersion");
        }

        localizationManager.bind(dueForecastTitleLabel, "statistics.forecast.title");
        localizationManager.bind(dueForecastSubtitleLabel, "statistics.forecast.subtitle");

        localizationManager.bind(reviewActivityTitleLabel, "statistics.activity.title");
        localizationManager.bind(reviewActivitySubtitleLabel, "statistics.activity.subtitle");

        localizationManager.bind(maturityTitleLabel, "statistics.maturity.title");
        localizationManager.bind(maturitySubtitleLabel, "statistics.maturity.subtitle");

        localizationManager.bind(stabilityTitleLabel, "statistics.stability.title");
        localizationManager.bind(stabilitySubtitleLabel, "statistics.stability.subtitle");

        localizationManager.bind(difficultyTitleLabel, "statistics.difficulty.title");
        localizationManager.bind(difficultySubtitleLabel, "statistics.difficulty.subtitle");

        localizationManager.bind(retrievabilityTitleLabel, "statistics.retrievability.title");
        localizationManager.bind(retrievabilitySubtitleLabel, "statistics.retrievability.subtitle");

        updateChartAxisLabels();
    }

    private void updateChartAxisLabels() {
        dueForecastXAxis.setLabel(localizationManager.get("statistics.axis.day"));
        dueForecastYAxis.setLabel(localizationManager.get("statistics.axis.cards"));

        reviewActivityXAxis.setLabel(localizationManager.get("statistics.axis.day"));
        reviewActivityYAxis.setLabel(localizationManager.get("statistics.axis.reviews"));

        stabilityXAxis.setLabel(localizationManager.get("statistics.axis.stabilityDays"));
        stabilityYAxis.setLabel(localizationManager.get("statistics.axis.cards"));

        difficultyXAxis.setLabel(localizationManager.get("statistics.axis.difficulty"));
        difficultyYAxis.setLabel(localizationManager.get("statistics.axis.cards"));

        retrievabilityXAxis.setLabel(localizationManager.get("statistics.axis.retrievability"));
        retrievabilityYAxis.setLabel(localizationManager.get("statistics.axis.cards"));
    }

    private void updateActiveLanguageBadge(TargetLanguage language) {
        TargetLanguage effective = language == null ? TargetLanguage.JA : language;
        String key = effective == TargetLanguage.EN ? "targetLang.EN" : "targetLang.JA";
        activeLanguageBadgeLabel.setText(localizationManager.get(key));
    }

    private void syncDeckFilterItems(List<Deck> decks, Long selectedDeckId) {
        List<DeckFilterOption> options = new ArrayList<>(decks.size() + 1);
        DeckFilterOption allOption = DeckFilterOption.allDecks();
        options.add(allOption);
        DeckFilterOption selectedOption = allOption;

        for (Deck deck : decks) {
            DeckFilterOption option = new DeckFilterOption(deck.id(), deck.title());
            options.add(option);
            if (selectedDeckId != null && selectedDeckId.equals(deck.id())) {
                selectedOption = option;
            }
        }

        updatingFilters = true;
        try {
            deckFilterComboBox.setItems(FXCollections.observableArrayList(options));
            deckFilterComboBox.setValue(selectedOption);
            deckFilterComboBox.setButtonCell(createDeckFilterCell());
        } finally {
            updatingFilters = false;
        }
    }

    private void showLoadingState() {
        setSectionVisible(loadingStateBox, true);
        setSectionVisible(emptyStateBox, false);
        setSectionVisible(contentBox, false);
    }

    private void showEmptyState() {
        setSectionVisible(loadingStateBox, false);
        setSectionVisible(emptyStateBox, true);
        setSectionVisible(contentBox, false);
    }

    private void showContentState() {
        setSectionVisible(loadingStateBox, false);
        setSectionVisible(emptyStateBox, false);
        setSectionVisible(contentBox, true);
    }

    private void renderSnapshot(StatisticsSnapshot snapshot, int leechCount, String activeParameterVersion) {
        if (snapshot == null || !snapshot.hasReviews()) {
            showEmptyState();
            return;
        }

        showContentState();
        renderKpiRow(snapshot, leechCount, activeParameterVersion);
        renderDueForecastChart(snapshot.dueForecast());
        renderReviewActivityChart(snapshot.reviewActivity());
        renderMaturityBreakdown(snapshot.maturityBreakdown());
        renderStabilityHistogram(snapshot.stabilityHistogram());
        renderDifficultyHistogram(snapshot.difficultyHistogram());
        renderRetrievabilityHistogram(snapshot.retrievabilityHistogram());
    }

    private void renderKpiRow(StatisticsSnapshot snapshot, int leechCount, String activeParameterVersion) {
        RetentionSummary retention = snapshot.retentionSummary();
        renderRetentionCard(retention.overall(), overallRetentionValue, overallRetentionSubLabel);
        renderRetentionCard(retention.young(), youngRetentionValue, youngRetentionSubLabel);
        renderRetentionCard(retention.mature(), matureRetentionValue, matureRetentionSubLabel);

        ReviewActivity activity = snapshot.reviewActivity();
        reviewsCountValue.setText(Integer.toString(activity.totalReviews()));
        reviewsCountSubLabel.setText(localizationManager.get(
                "statistics.kpi.totalTime",
                formatDurationCompact(activity.totalReviewTimeMs())
        ));

        Optional<Double> avgSeconds = activity.averageSecondsPerReview();
        if (avgSeconds.isPresent()) {
            avgTimeValue.setText(localizationManager.get(
                    "statistics.kpi.secondsValue",
                    formatOneDecimal(avgSeconds.get())
            ));
            avgTimeSubLabel.setText(localizationManager.get(
                    "statistics.kpi.timedSample",
                    activity.timedReviewCount()
            ));
        } else {
            avgTimeValue.setText("--");
            avgTimeSubLabel.setText(localizationManager.get("statistics.kpi.noData"));
        }

        leechCountValue.setText(Integer.toString(Math.max(0, leechCount)));
        leechCountSubLabel.setText(localizationManager.get(
                leechCount == 1 ? "statistics.kpi.leechSubSingular" : "statistics.kpi.leechSubPlural"
        ));

        renderActiveParameterBanner(activeParameterVersion);
    }

    private void renderActiveParameterBanner(String activeParameterVersion) {
        String effectiveVersion = (activeParameterVersion == null || activeParameterVersion.isBlank())
                ? FsrsParameters.DEFAULT_PARAMETER_VERSION
                : activeParameterVersion.trim();
        boolean isDefault = FsrsParameters.DEFAULT_PARAMETER_VERSION.equals(effectiveVersion);
        if (activeParameterVersionValue != null) {
            activeParameterVersionValue.setText(effectiveVersion);
            Tooltip versionTooltip = new Tooltip(
                    localizationManager.get("statistics.kpi.parameterTooltip", effectiveVersion)
            );
            versionTooltip.getStyleClass().add("statistics-chart-tooltip");
            activeParameterVersionValue.setTooltip(versionTooltip);
        }
        if (activeParameterModeBadge != null) {
            activeParameterModeBadge.setText(localizationManager.get(
                    isDefault
                            ? "statistics.kpi.parameterMode.default"
                            : "statistics.kpi.parameterMode.personalized"
            ));
            activeParameterModeBadge.getStyleClass().removeAll("fsrs-badge-neutral", "fsrs-badge-success");
            activeParameterModeBadge.getStyleClass().add(
                    isDefault ? "fsrs-badge-neutral" : "fsrs-badge-success"
            );
        }
    }

    private void renderRetentionCard(RetentionRate rate, Label valueLabel, Label subLabel) {
        Optional<Double> passRate = rate.passRate();
        if (passRate.isPresent()) {
            valueLabel.setText(formatPercent(passRate.get() * 100.0));
            subLabel.setText(localizationManager.get(
                    "statistics.kpi.retentionSample",
                    rate.passedCount(),
                    rate.sampleSize()
            ));
        } else {
            valueLabel.setText("--");
            subLabel.setText(localizationManager.get("statistics.kpi.noData"));
        }
    }

    private void renderDueForecastChart(DueForecast forecast) {
        dueForecastTotalBadge.setText(localizationManager.get(
                "statistics.forecast.totalBadge",
                forecast.totalDueCount()
        ));

        List<DailyDueCount> days = forecast.days();
        List<String> categories = new ArrayList<>(days.size());
        XYChart.Series<String, Number> reviewSeries = new XYChart.Series<>();
        reviewSeries.setName(localizationManager.get("statistics.forecast.series.review"));
        XYChart.Series<String, Number> learningSeries = new XYChart.Series<>();
        learningSeries.setName(localizationManager.get("statistics.forecast.series.learning"));

        int maxStack = 0;
        for (int i = 0; i < days.size(); i++) {
            DailyDueCount entry = days.get(i);
            String categoryLabel = SHORT_DATE_FORMATTER.format(entry.day());
            categories.add(categoryLabel);
            reviewSeries.getData().add(new XYChart.Data<>(categoryLabel, entry.reviewCount()));
            learningSeries.getData().add(new XYChart.Data<>(categoryLabel, entry.learningCount()));
            maxStack = Math.max(maxStack, entry.totalCount());
        }

        dueForecastXAxis.setCategories(FXCollections.observableArrayList(categories));
        dueForecastXAxis.setTickLabelsVisible(true);
        dueForecastXAxis.setTickLabelRotation(-45.0);
        configureCountYAxis(dueForecastYAxis, maxStack);

        dueForecastChart.getData().setAll(List.of(reviewSeries, learningSeries));
        dueForecastXAxis.requestAxisLayout();
        dueForecastYAxis.requestAxisLayout();

        for (int i = 0; i < days.size(); i++) {
            DailyDueCount entry = days.get(i);
            String dayDisplay = i == 0
                    ? FULL_DATE_FORMATTER.format(entry.day()) + " ("
                            + localizationManager.get("statistics.forecast.todayTick") + ")"
                    : FULL_DATE_FORMATTER.format(entry.day());
            String tooltipText = localizationManager.get(
                    "statistics.forecast.tooltip",
                    dayDisplay,
                    entry.reviewCount(),
                    entry.learningCount(),
                    entry.totalCount()
            );
            installBarTooltip(reviewSeries.getData().get(i), tooltipText);
            installBarTooltip(learningSeries.getData().get(i), tooltipText);
        }
    }

    private void renderReviewActivityChart(ReviewActivity activity) {
        reviewActivityTotalBadge.setText(localizationManager.get(
                "statistics.activity.totalBadge",
                activity.totalReviews()
        ));

        List<DailyReviewActivity> days = activity.days();
        List<String> categories = new ArrayList<>(days.size());
        XYChart.Series<String, Number> series = new XYChart.Series<>();
        series.setName(localizationManager.get("statistics.activity.series.reviews"));

        boolean denseRange = days.size() > MAX_VISIBLE_ACTIVITY_TICKS;
        int maxCount = 0;
        for (DailyReviewActivity entry : days) {
            // Khi phạm vi lớn hơn 35 ngày, dùng chuỗi ngày đầy đủ làm khóa duy nhất và hiển thị dải ngày ở thanh bên dưới
            String categoryKey = denseRange
                    ? FULL_DATE_FORMATTER.format(entry.day())
                    : SHORT_DATE_FORMATTER.format(entry.day());
            categories.add(categoryKey);
            series.getData().add(new XYChart.Data<>(categoryKey, entry.reviewCount()));
            maxCount = Math.max(maxCount, entry.reviewCount());
        }

        reviewActivityXAxis.setCategories(FXCollections.observableArrayList(categories));
        reviewActivityXAxis.setTickLabelsVisible(!denseRange);
        reviewActivityXAxis.setTickLabelRotation(days.size() <= 10 ? 0.0 : -45.0);
        reviewActivityChart.setCategoryGap(denseRange ? 1.5 : (days.size() <= 10 ? 18.0 : 4.0));
        configureCountYAxis(reviewActivityYAxis, maxCount);

        if (denseRange && !days.isEmpty()) {
            reviewActivityRangeStartLabel.setText(FULL_DATE_FORMATTER.format(days.getFirst().day()));
            reviewActivityRangeMidLabel.setText(FULL_DATE_FORMATTER.format(days.get(days.size() / 2).day()));
            reviewActivityRangeEndLabel.setText(FULL_DATE_FORMATTER.format(days.getLast().day()));
            setSectionVisible(reviewActivityRangeRow, true);
        } else {
            setSectionVisible(reviewActivityRangeRow, false);
        }

        reviewActivityChart.getData().setAll(List.of(series));
        reviewActivityXAxis.requestAxisLayout();
        reviewActivityYAxis.requestAxisLayout();

        for (int i = 0; i < days.size(); i++) {
            DailyReviewActivity entry = days.get(i);
            String tooltipText = localizationManager.get(
                    "statistics.activity.tooltip",
                    FULL_DATE_FORMATTER.format(entry.day()),
                    entry.reviewCount(),
                    formatDurationCompact(entry.totalResponseTimeMs())
            );
            installBarTooltip(series.getData().get(i), tooltipText);
        }
    }

    private void renderMaturityBreakdown(MaturityBreakdown breakdown) {
        int total = breakdown.totalCards();
        maturityTotalBadge.setText(localizationManager.get("statistics.maturity.totalBadge", total));

        int[] counts = {
                breakdown.newCount(),
                breakdown.learningCount(),
                breakdown.relearningCount(),
                breakdown.youngReviewCount(),
                breakdown.matureReviewCount(),
                breakdown.suspendedCount()
        };
        ColumnConstraints[] columns = {
                maturityNewCol,
                maturityLearningCol,
                maturityRelearningCol,
                maturityYoungCol,
                maturityMatureCol,
                maturitySuspendedCol
        };
        Region[] segments = {
                maturityNewSegment,
                maturityLearningSegment,
                maturityRelearningSegment,
                maturityYoungSegment,
                maturityMatureSegment,
                maturitySuspendedSegment
        };
        String[] labelKeys = {
                "statistics.maturity.new",
                "statistics.maturity.learning",
                "statistics.maturity.relearning",
                "statistics.maturity.young",
                "statistics.maturity.mature",
                "statistics.maturity.suspended"
        };
        String[] swatchClasses = {
                "statistics-maturity-new",
                "statistics-maturity-learning",
                "statistics-maturity-relearning",
                "statistics-maturity-young",
                "statistics-maturity-mature",
                "statistics-maturity-suspended"
        };

        int firstVisibleIndex = -1;
        int lastVisibleIndex = -1;
        for (int i = 0; i < counts.length; i++) {
            if (counts[i] > 0) {
                if (firstVisibleIndex < 0) {
                    firstVisibleIndex = i;
                }
                lastVisibleIndex = i;
            }
        }

        for (int i = 0; i < counts.length; i++) {
            double pct = total > 0 ? (counts[i] * 100.0) / total : 0.0;
            columns[i].setPercentWidth(pct);
            Region segment = segments[i];
            boolean visible = counts[i] > 0;
            segment.setVisible(visible);
            segment.setManaged(visible);
            segment.getStyleClass().removeAll(
                    "statistics-maturity-segment-first",
                    "statistics-maturity-segment-last",
                    "statistics-maturity-segment-single"
            );
            if (visible) {
                if (i == firstVisibleIndex && i == lastVisibleIndex) {
                    segment.getStyleClass().add("statistics-maturity-segment-single");
                } else if (i == firstVisibleIndex) {
                    segment.getStyleClass().add("statistics-maturity-segment-first");
                } else if (i == lastVisibleIndex) {
                    segment.getStyleClass().add("statistics-maturity-segment-last");
                }
                String tip = localizationManager.get(
                        "statistics.maturity.tooltip",
                        localizationManager.get(labelKeys[i]),
                        counts[i],
                        formatPercent(pct)
                );
                Tooltip.install(segment, createStyledTooltip(tip));
            }
        }

        maturityLegendGrid.getChildren().clear();
        for (int i = 0; i < counts.length; i++) {
            double pct = total > 0 ? (counts[i] * 100.0) / total : 0.0;

            Region dot = new Region();
            dot.getStyleClass().addAll("statistics-maturity-dot", swatchClasses[i]);

            Label nameLabel = new Label(localizationManager.get(labelKeys[i]));
            nameLabel.getStyleClass().add("statistics-maturity-legend-name");

            Region spacer = new Region();
            HBox.setHgrow(spacer, Priority.ALWAYS);

            Label valueLabel = new Label(localizationManager.get(
                    "statistics.maturity.legendValue",
                    counts[i],
                    formatPercent(pct)
            ));
            valueLabel.getStyleClass().add("statistics-maturity-legend-value");
            valueLabel.setMinWidth(Region.USE_PREF_SIZE);

            HBox item = new HBox(8, dot, nameLabel, spacer, valueLabel);
            item.setAlignment(Pos.CENTER_LEFT);
            item.getStyleClass().add("statistics-maturity-legend-item");
            maturityLegendGrid.add(item, i % 3, i / 3);
        }
    }

    private void renderStabilityHistogram(Histogram histogram) {
        List<HistogramBucket> buckets = histogram.buckets();
        List<String> categories = new ArrayList<>(buckets.size());
        XYChart.Series<String, Number> series = new XYChart.Series<>();
        int maxCount = 0;

        for (HistogramBucket bucket : buckets) {
            String label = formatStabilityBucketLabel(bucket);
            categories.add(label);
            series.getData().add(new XYChart.Data<>(label, bucket.count()));
            maxCount = Math.max(maxCount, bucket.count());
        }

        stabilityXAxis.setCategories(FXCollections.observableArrayList(categories));
        stabilityXAxis.setTickLabelRotation(0.0);
        configureCountYAxis(stabilityYAxis, maxCount);
        stabilityChart.getData().setAll(List.of(series));

        for (int i = 0; i < buckets.size(); i++) {
            HistogramBucket bucket = buckets.get(i);
            String tooltipText = localizationManager.get(
                    "statistics.stability.tooltip",
                    formatStabilityBucketLabel(bucket),
                    bucket.count()
            );
            installBarTooltip(series.getData().get(i), tooltipText);
        }
    }

    private void renderDifficultyHistogram(Histogram histogram) {
        List<HistogramBucket> buckets = histogram.buckets();
        List<String> categories = new ArrayList<>(buckets.size());
        XYChart.Series<String, Number> series = new XYChart.Series<>();
        int maxCount = 0;

        for (HistogramBucket bucket : buckets) {
            String label = formatIntegerRange(bucket.lowerBound(), bucket.upperBound());
            categories.add(label);
            series.getData().add(new XYChart.Data<>(label, bucket.count()));
            maxCount = Math.max(maxCount, bucket.count());
        }

        difficultyXAxis.setCategories(FXCollections.observableArrayList(categories));
        difficultyXAxis.setTickLabelRotation(0.0);
        configureCountYAxis(difficultyYAxis, maxCount);
        difficultyChart.getData().setAll(List.of(series));

        for (int i = 0; i < buckets.size(); i++) {
            HistogramBucket bucket = buckets.get(i);
            String tooltipText = localizationManager.get(
                    "statistics.difficulty.tooltip",
                    formatIntegerRange(bucket.lowerBound(), bucket.upperBound()),
                    bucket.count()
            );
            installBarTooltip(series.getData().get(i), tooltipText);
        }
    }

    private void renderRetrievabilityHistogram(Histogram histogram) {
        List<HistogramBucket> buckets = histogram.buckets();
        List<String> categories = new ArrayList<>(buckets.size());
        XYChart.Series<String, Number> series = new XYChart.Series<>();
        int maxCount = 0;

        for (HistogramBucket bucket : buckets) {
            String label = formatPercentRange(bucket.lowerBound(), bucket.upperBound());
            categories.add(label);
            series.getData().add(new XYChart.Data<>(label, bucket.count()));
            maxCount = Math.max(maxCount, bucket.count());
        }

        retrievabilityXAxis.setCategories(FXCollections.observableArrayList(categories));
        retrievabilityXAxis.setTickLabelRotation(0.0);
        configureCountYAxis(retrievabilityYAxis, maxCount);
        retrievabilityChart.getData().setAll(List.of(series));

        for (int i = 0; i < buckets.size(); i++) {
            HistogramBucket bucket = buckets.get(i);
            String tooltipText = localizationManager.get(
                    "statistics.retrievability.tooltip",
                    formatPercentRange(bucket.lowerBound(), bucket.upperBound()),
                    bucket.count()
            );
            installBarTooltip(series.getData().get(i), tooltipText);
        }
    }

    private void configureCountYAxis(NumberAxis yAxis, int maxValue) {
        yAxis.setAutoRanging(false);
        yAxis.setLowerBound(0.0);
        int tickUnit = computeNiceIntegerTickUnit(maxValue);
        int upperBound = maxValue <= 4
                ? 4
                : Math.max(tickUnit, ((maxValue + tickUnit - 1) / tickUnit) * tickUnit);
        yAxis.setTickUnit(tickUnit);
        yAxis.setUpperBound(upperBound);
        yAxis.setMinorTickVisible(false);
        yAxis.setTickLabelFormatter(INTEGER_TICK_FORMATTER);
    }

    private static int computeNiceIntegerTickUnit(int maxValue) {
        if (maxValue <= 4) {
            return 1;
        }
        double rawStep = maxValue / 5.0;
        double magnitude = Math.pow(10.0, Math.floor(Math.log10(rawStep)));
        double fraction = rawStep / magnitude;
        double niceFactor;
        if (fraction <= 1.0) {
            niceFactor = 1.0;
        } else if (fraction <= 2.0) {
            niceFactor = 2.0;
        } else if (fraction <= 5.0) {
            niceFactor = 5.0;
        } else {
            niceFactor = 10.0;
        }
        return Math.max(1, (int) Math.round(niceFactor * magnitude));
    }

    private void installBarTooltip(XYChart.Data<String, Number> data, String tooltipText) {
        Tooltip tooltip = createStyledTooltip(tooltipText);
        Node existingNode = data.getNode();
        if (existingNode != null) {
            Tooltip.install(existingNode, tooltip);
        }
        data.nodeProperty().addListener((obs, oldNode, newNode) -> {
            if (oldNode != null) {
                Tooltip.uninstall(oldNode, tooltip);
            }
            if (newNode != null) {
                Tooltip.install(newNode, tooltip);
            }
        });
    }

    private static Tooltip createStyledTooltip(String text) {
        Tooltip tooltip = new Tooltip(text);
        tooltip.getStyleClass().add("statistics-chart-tooltip");
        return tooltip;
    }

    private String formatPeriodLabel(StatisticsPeriod period) {
        return switch (period) {
            case LAST_7_DAYS -> localizationManager.get("statistics.period.last7Days");
            case LAST_30_DAYS -> localizationManager.get("statistics.period.last30Days");
            case LAST_90_DAYS -> localizationManager.get("statistics.period.last90Days");
            case LAST_365_DAYS -> localizationManager.get("statistics.period.last365Days");
            case ALL_TIME -> localizationManager.get("statistics.period.allTime");
        };
    }

    private String formatStabilityBucketLabel(HistogramBucket bucket) {
        long lower = Math.round(bucket.lowerBound());
        if (bucket.isUpperUnbounded()) {
            return lower + "+";
        }
        long upper = Math.round(bucket.upperBound());
        return lower + "-" + upper;
    }

    private static String formatIntegerRange(double lowerBound, double upperBound) {
        return Math.round(lowerBound) + "-" + Math.round(upperBound);
    }

    private static String formatPercentRange(double lowerBound, double upperBound) {
        return Math.round(lowerBound * 100.0) + "-" + Math.round(upperBound * 100.0) + "%";
    }

    private static String formatPercent(double value) {
        return String.format(Locale.ROOT, "%.1f%%", value);
    }

    private static String formatOneDecimal(double value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }

    private String formatDurationCompact(long totalMs) {
        long totalSeconds = Math.max(0L, Math.round(totalMs / 1000.0));
        long hours = totalSeconds / 3600L;
        long minutes = (totalSeconds % 3600L) / 60L;
        long seconds = totalSeconds % 60L;
        if (hours > 0L) {
            return localizationManager.get("statistics.duration.hoursMinutes", hours, minutes);
        }
        if (minutes > 0L) {
            return localizationManager.get("statistics.duration.minutesSeconds", minutes, seconds);
        }
        return localizationManager.get("statistics.duration.secondsOnly", seconds);
    }

    private TargetLanguage resolveActiveLanguage() {
        return appSettingsService == null ? TargetLanguage.JA : appSettingsService.getLearningLanguage();
    }

    private Long getSelectedDeckId() {
        DeckFilterOption selected = deckFilterComboBox == null ? null : deckFilterComboBox.getValue();
        return selected == null ? null : selected.deckId();
    }

    private StatisticsPeriod getSelectedPeriod() {
        StatisticsPeriod selected = periodFilterComboBox == null ? null : periodFilterComboBox.getValue();
        return selected == null ? StatisticsPeriod.LAST_30_DAYS : selected;
    }

    private static Long resolveValidDeckId(Long requestedDeckId, List<Deck> languageDecks) {
        if (requestedDeckId == null) {
            return null;
        }
        for (Deck deck : languageDecks) {
            if (requestedDeckId.equals(deck.id())) {
                return requestedDeckId;
            }
        }
        return null;
    }

    private static void setSectionVisible(Node node, boolean visible) {
        node.setVisible(visible);
        node.setManaged(visible);
    }
}
