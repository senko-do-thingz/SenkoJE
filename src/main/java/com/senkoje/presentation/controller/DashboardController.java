package com.senkoje.presentation.controller;

import com.senkoje.application.dto.DashboardSummary;
import com.senkoje.application.dto.HeatmapDay;
import com.senkoje.application.dto.RecentSessionSummary;
import com.senkoje.application.service.AnalyticsService;
import com.senkoje.application.service.AppSettingsService;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.presentation.i18n.LocalizationManager;
import com.senkoje.presentation.navigation.RefreshableView;
import com.senkoje.presentation.theme.MotionHelper;
import com.senkoje.presentation.theme.SakuraHoverEffectHelper;
import com.senkoje.presentation.theme.VectorIconHelper;
import com.senkoje.presentation.theme.VectorIconHelper.Icon;
import com.senkoje.presentation.util.BackgroundTaskExecutor;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;

/**
 * Bộ điều khiển màn hình Tổng quan (Dashboard) theo ngôn ngữ Hanami Studio:
 * hiển thị 6 thẻ chỉ số KPI kèm huy hiệu biểu tượng, hàng Bento bất đối xứng gồm
 * biểu đồ nhiệt hoa anh đào 24 tuần + thẻ Tiến độ hôm nay, và danh sách phiên học gần đây.
 */
public class DashboardController implements RefreshableView {

    private static final int DISPLAY_HEATMAP_WEEKS = 24;
    private static final int DISPLAY_HEATMAP_DAYS = DISPLAY_HEATMAP_WEEKS * 7;
    private static final DateTimeFormatter SESSION_TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final DateTimeFormatter HEATMAP_DATE_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private final AnalyticsService analyticsService;
    private final LocalizationManager localizationManager;
    private final BackgroundTaskExecutor backgroundTaskExecutor;
    private final ZoneId displayZone;
    private final Runnable onNavigateToDecks;
    private final Runnable onNavigateToStudy;
    private AppSettingsService appSettingsService;

    private DashboardSummary latestSummary;

    @FXML
    private Label titleLabel;
    @FXML
    private Label subtitleLabel;
    @FXML
    private Button refreshButton;

    @FXML
    private VBox emptyStateBox;
    @FXML
    private Label emptyTitleLabel;
    @FXML
    private Label emptyDescriptionLabel;
    @FXML
    private Button emptyActionButton;

    @FXML
    private VBox kpiDecksCard;
    @FXML
    private VBox kpiCardsCard;
    @FXML
    private VBox kpiDueCard;
    @FXML
    private VBox kpiNewCard;
    @FXML
    private VBox kpiReviewsCard;
    @FXML
    private VBox kpiTimeCard;

    @FXML
    private StackPane kpiDecksIconHost;
    @FXML
    private StackPane kpiCardsIconHost;
    @FXML
    private StackPane kpiDueIconHost;
    @FXML
    private StackPane kpiNewIconHost;
    @FXML
    private StackPane kpiReviewsIconHost;
    @FXML
    private StackPane kpiTimeIconHost;

    @FXML
    private Label totalDecksLabel;
    @FXML
    private Label totalDecksValue;
    @FXML
    private Label totalCardsLabel;
    @FXML
    private Label totalCardsValue;
    @FXML
    private Label dueTodayLabel;
    @FXML
    private Label dueTodayValue;
    @FXML
    private Label newAvailableLabel;
    @FXML
    private Label newAvailableValue;
    @FXML
    private Label reviewsTodayLabel;
    @FXML
    private Label reviewsTodayValue;
    @FXML
    private Label studyTimeTodayLabel;
    @FXML
    private Label studyTimeTodayValue;
    @FXML
    private Label currentStreakLabel;
    @FXML
    private Label currentStreakValue;

    @FXML
    private VBox heatmapCard;
    @FXML
    private Label heatmapTitleLabel;
    @FXML
    private Label heatmapSubtitleLabel;
    @FXML
    private HBox heatmapLegendBox;
    @FXML
    private GridPane heatmapGrid;

    @FXML
    private VBox todayFocusCard;
    @FXML
    private Label focusTitleLabel;
    @FXML
    private Label focusSubtitleLabel;
    @FXML
    private Label focusProgressTextLabel;
    @FXML
    private ProgressBar focusProgressBar;
    @FXML
    private Label focusStatusLabel;
    @FXML
    private Button focusStartStudyButton;
    @FXML
    private Button focusOpenDecksButton;

    @FXML
    private Label recentTitleLabel;
    @FXML
    private VBox recentSessionsContainer;

    /**
     * Khởi tạo bộ điều khiển Dashboard với điều hướng mặc định sang bộ thẻ.
     *
     * @param analyticsService dịch vụ tổng hợp dữ liệu học tập
     * @param localizationManager trình quản lý đa ngôn ngữ
     * @param backgroundTaskExecutor bộ thực thi nền tránh chặn luồng JavaFX
     * @param displayZone múi giờ hiển thị (Asia/Ho_Chi_Minh)
     * @param onNavigateToDecks hành động chuyển sang màn hình Thư viện bộ thẻ
     */
    public DashboardController(
            AnalyticsService analyticsService,
            LocalizationManager localizationManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            ZoneId displayZone,
            Runnable onNavigateToDecks
    ) {
        this(analyticsService, localizationManager, backgroundTaskExecutor, displayZone,
                onNavigateToDecks, onNavigateToDecks);
    }

    /**
     * Khởi tạo bộ điều khiển Dashboard đầy đủ với cả điều hướng sang Bộ thẻ và Không gian ôn tập.
     *
     * @param analyticsService dịch vụ tổng hợp dữ liệu học tập
     * @param localizationManager trình quản lý đa ngôn ngữ
     * @param backgroundTaskExecutor bộ thực thi nền tránh chặn luồng JavaFX
     * @param displayZone múi giờ hiển thị (Asia/Ho_Chi_Minh)
     * @param onNavigateToDecks hành động chuyển sang màn hình Thư viện bộ thẻ
     * @param onNavigateToStudy hành động chuyển thẳng sang Không gian ôn tập
     */
    public DashboardController(
            AnalyticsService analyticsService,
            LocalizationManager localizationManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            ZoneId displayZone,
            Runnable onNavigateToDecks,
            Runnable onNavigateToStudy
    ) {
        this.analyticsService = Objects.requireNonNull(analyticsService, "analyticsService must not be null");
        this.localizationManager = Objects.requireNonNull(
                localizationManager, "localizationManager must not be null");
        this.backgroundTaskExecutor = Objects.requireNonNull(
                backgroundTaskExecutor, "backgroundTaskExecutor must not be null");
        this.displayZone = Objects.requireNonNull(displayZone, "displayZone must not be null");
        this.onNavigateToDecks = Objects.requireNonNull(onNavigateToDecks, "onNavigateToDecks must not be null");
        this.onNavigateToStudy = Objects.requireNonNull(onNavigateToStudy, "onNavigateToStudy must not be null");
    }

    @FXML
    private void initialize() {
        configureIconsAndMotion();
        bindLocalizedLabels();
        renderHeatmapLegend();

        // Cập nhật lại định dạng động (ngày, phút, chú giải biểu đồ nhiệt, tiến độ) khi đổi ngôn ngữ
        localizationManager.localeProperty().addListener((obs, oldLocale, newLocale) -> {
            renderHeatmapLegend();
            if (latestSummary != null) {
                renderSummary(latestSummary, false);
            }
        });
    }

    @FXML
    private void handleRefresh() {
        refresh();
    }

    @FXML
    private void handleOpenDecks() {
        onNavigateToDecks.run();
    }

    @FXML
    private void handleStartStudy() {
        onNavigateToStudy.run();
    }

    /**
     * Gắn dịch vụ cài đặt để lọc chỉ số Bảng điều khiển theo Ngôn ngữ đang học hiện hành (JA hoặc EN).
     *
     * @param appSettingsService dịch vụ cài đặt ứng dụng (có thể null)
     */
    public void setAppSettingsService(AppSettingsService appSettingsService) {
        this.appSettingsService = appSettingsService;
    }

    @Override
    public void refresh() {
        backgroundTaskExecutor.runAsync(
                () -> {
                    TargetLanguage activeLang = appSettingsService == null
                            ? null
                            : appSettingsService.getLearningLanguage();
                    return analyticsService.getDashboardSummary(activeLang);
                },
                summary -> {
                    latestSummary = summary;
                    renderSummary(summary, true);
                },
                error -> {
                    // Giữ giao diện ổn định nếu gặp lỗi đọc tạm thời
                }
        );
    }

    private void configureIconsAndMotion() {
        refreshButton.setGraphic(VectorIconHelper.createIcon(Icon.REFRESH, 15.0));
        focusStartStudyButton.setGraphic(VectorIconHelper.createIcon(Icon.STUDY, 15.0, "vector-icon-white"));
        focusOpenDecksButton.setGraphic(VectorIconHelper.createIcon(Icon.DECKS, 15.0));
        emptyActionButton.setGraphic(VectorIconHelper.createIcon(Icon.DECKS, 15.0, "vector-icon-white"));

        kpiDecksIconHost.getChildren().setAll(
                VectorIconHelper.createKpiIconBadge(Icon.DECKS, "kpi-icon-sakura", "vector-icon-sakura"));
        kpiCardsIconHost.getChildren().setAll(
                VectorIconHelper.createKpiIconBadge(Icon.CARD_BROWSER, "kpi-icon-violet", "vector-icon-violet"));
        kpiDueIconHost.getChildren().setAll(
                VectorIconHelper.createKpiIconBadge(Icon.FLAME, "kpi-icon-amber", "vector-icon-amber"));
        kpiNewIconHost.getChildren().setAll(
                VectorIconHelper.createKpiIconBadge(Icon.SPARKLES, "kpi-icon-blue", "vector-icon-blue"));
        kpiReviewsIconHost.getChildren().setAll(
                VectorIconHelper.createKpiIconBadge(Icon.CHECK, "kpi-icon-emerald", "vector-icon-emerald"));
        kpiTimeIconHost.getChildren().setAll(
                VectorIconHelper.createKpiIconBadge(Icon.CLOCK, "kpi-icon-cyan", "vector-icon-cyan"));

        MotionHelper.installTactileFeedback(focusStartStudyButton);
        MotionHelper.installTactileFeedback(focusOpenDecksButton);
        MotionHelper.installTactileFeedback(refreshButton);
    }

    private void bindLocalizedLabels() {
        localizationManager.bind(titleLabel, "dashboard.title");
        localizationManager.bind(subtitleLabel, "dashboard.subtitle");
        localizationManager.bind(refreshButton, "common.refresh");

        localizationManager.bind(emptyTitleLabel, "dashboard.empty.title");
        localizationManager.bind(emptyDescriptionLabel, "dashboard.empty.description");
        localizationManager.bind(emptyActionButton, "dashboard.empty.action");

        localizationManager.bind(totalDecksLabel, "dashboard.metric.totalDecks");
        localizationManager.bind(totalCardsLabel, "dashboard.metric.totalCards");
        localizationManager.bind(dueTodayLabel, "dashboard.metric.dueToday");
        localizationManager.bind(newAvailableLabel, "dashboard.metric.newAvailable");
        localizationManager.bind(reviewsTodayLabel, "dashboard.metric.reviewsToday");
        localizationManager.bind(studyTimeTodayLabel, "dashboard.metric.studyTimeToday");
        localizationManager.bind(currentStreakLabel, "dashboard.metric.currentStreak");

        localizationManager.bind(heatmapTitleLabel, "dashboard.heatmap.title");
        localizationManager.bind(heatmapSubtitleLabel, "dashboard.heatmap.subtitle");
        localizationManager.bind(focusTitleLabel, "dashboard.focus.title");
        localizationManager.bind(focusSubtitleLabel, "dashboard.focus.subtitle");
        localizationManager.bind(focusStartStudyButton, "dashboard.focus.startStudy");
        localizationManager.bind(focusOpenDecksButton, "dashboard.focus.openDecks");
        localizationManager.bind(recentTitleLabel, "dashboard.recent.title");
    }

    private void renderSummary(DashboardSummary summary, boolean animate) {
        boolean empty = summary.isEmpty();
        emptyStateBox.setVisible(empty);
        emptyStateBox.setManaged(empty);

        totalDecksValue.setText(Integer.toString(summary.totalDecks()));
        totalCardsValue.setText(Integer.toString(summary.totalCards()));
        dueTodayValue.setText(Integer.toString(summary.cardsDueToday()));
        newAvailableValue.setText(Integer.toString(summary.newCardsAvailable()));
        reviewsTodayValue.setText(Integer.toString(summary.reviewsCompletedToday()));
        studyTimeTodayValue.setText(formatDuration(summary.dailyStudyTimeSeconds()));
        currentStreakValue.setText(localizationManager.get("dashboard.metric.daysSuffix", summary.currentStreakDays()));

        renderTodayFocus(summary, animate);
        renderHeatmap(summary);
        renderRecentSessions(summary);

        if (animate && isShowingInWindow()) {
            MotionHelper.animateStaggeredEntrance(List.of(
                    kpiDecksCard, kpiCardsCard, kpiDueCard, kpiNewCard, kpiReviewsCard, kpiTimeCard,
                    heatmapCard, todayFocusCard
            ));
        }
    }

    private boolean isShowingInWindow() {
        return titleLabel != null
                && titleLabel.getScene() != null
                && titleLabel.getScene().getWindow() != null
                && titleLabel.getScene().getWindow().isShowing();
    }

    /**
     * Tính tỷ lệ tiến độ ôn tập trong ngày (0.0 đến 1.0):
     * luôn trả về 0.0 khi chưa ôn thẻ nào hôm nay để tránh thanh tiến độ đầy 100% ở trạng thái trống 0 / 0.
     *
     * @param reviewedToday số thẻ đã ôn hôm nay
     * @param dueToday số thẻ còn đến hạn hôm nay
     * @return giá trị tiến độ nằm trong đoạn [0.0, 1.0]
     */
    public static double calculateTodayFocusProgress(int reviewedToday, int dueToday) {
        int safeReviewed = Math.max(0, reviewedToday);
        int safeDue = Math.max(0, dueToday);
        if (safeReviewed == 0) {
            return 0.0;
        }
        if (safeDue == 0) {
            return 1.0;
        }
        return Math.min(1.0, (double) safeReviewed / (safeReviewed + safeDue));
    }

    private void renderTodayFocus(DashboardSummary summary, boolean animate) {
        int reviewedToday = Math.max(0, summary.reviewsCompletedToday());
        int dueToday = Math.max(0, summary.cardsDueToday());
        int newAvailable = Math.max(0, summary.newCardsAvailable());

        double progress = calculateTodayFocusProgress(reviewedToday, dueToday);

        focusProgressTextLabel.setText(localizationManager.get(
                "dashboard.focus.progress", reviewedToday, reviewedToday + dueToday));

        if (dueToday == 0 && newAvailable == 0 && reviewedToday > 0) {
            focusStatusLabel.setText(localizationManager.get("dashboard.focus.allCaughtUp"));
        } else {
            focusStatusLabel.setText(localizationManager.get(
                    "dashboard.focus.remaining", dueToday, newAvailable));
        }

        if (animate) {
            MotionHelper.animateProgressBar(focusProgressBar, progress);
        } else {
            focusProgressBar.setProgress(progress);
        }
    }

    private void renderHeatmap(DashboardSummary summary) {
        heatmapGrid.getChildren().clear();
        List<HeatmapDay> sourceDays = summary.heatmapDays();
        List<HeatmapDay> displayDays = buildExpandedHeatmapDays(sourceDays);

        int index = 0;
        for (HeatmapDay day : displayDays) {
            int col = index / 7;
            int row = index % 7;
            Rectangle cell = new Rectangle(15, 15);
            cell.getStyleClass().add("heatmap-cell-" + day.intensityLevel());
            String tooltipText = localizationManager.get(
                    "dashboard.heatmap.tooltip",
                    HEATMAP_DATE_FORMATTER.format(day.date()),
                    day.reviewCount()
            );
            Tooltip.install(cell, new Tooltip(tooltipText));
            heatmapGrid.add(cell, col, row);
            index++;
        }
    }

    private List<HeatmapDay> buildExpandedHeatmapDays(List<HeatmapDay> sourceDays) {
        if (sourceDays == null || sourceDays.isEmpty()) {
            LocalDate today = LocalDate.now(displayZone);
            List<HeatmapDay> blank = new ArrayList<>(DISPLAY_HEATMAP_DAYS);
            for (int i = DISPLAY_HEATMAP_DAYS - 1; i >= 0; i--) {
                blank.add(new HeatmapDay(today.minusDays(i), 0, 0));
            }
            return blank;
        }
        if (sourceDays.size() >= DISPLAY_HEATMAP_DAYS) {
            return sourceDays.subList(sourceDays.size() - DISPLAY_HEATMAP_DAYS, sourceDays.size());
        }
        int missing = DISPLAY_HEATMAP_DAYS - sourceDays.size();
        LocalDate earliestDate = sourceDays.getFirst().date();
        List<HeatmapDay> expanded = new ArrayList<>(DISPLAY_HEATMAP_DAYS);
        for (int i = missing; i >= 1; i--) {
            expanded.add(new HeatmapDay(earliestDate.minusDays(i), 0, 0));
        }
        expanded.addAll(sourceDays);
        return expanded;
    }

    private void renderRecentSessions(DashboardSummary summary) {
        recentSessionsContainer.getChildren().clear();
        List<RecentSessionSummary> sessions = summary.recentSessions();
        if (sessions == null || sessions.isEmpty()) {
            Label emptyLabel = new Label(localizationManager.get("dashboard.recent.empty"));
            emptyLabel.getStyleClass().add("muted-label");
            recentSessionsContainer.getChildren().add(emptyLabel);
            return;
        }

        for (RecentSessionSummary session : sessions) {
            HBox row = new HBox(12);
            row.setAlignment(Pos.CENTER_LEFT);
            row.getStyleClass().add("session-row-card");

            Label deckBadge = new Label(session.deckTitle() != null
                    ? session.deckTitle()
                    : localizationManager.get("dashboard.recent.allDecks"));
            deckBadge.getStyleClass().add("deck-card-title");
            deckBadge.setStyle("-fx-font-size: 13.5px;");

            Label modeBadge = createSessionModeBadge(session.studyMode());

            HBox titleRow = new HBox(8, deckBadge, modeBadge);
            titleRow.setAlignment(Pos.CENTER_LEFT);

            Label dateLabel = new Label(SESSION_TIME_FORMATTER.format(session.startedAt().atZone(displayZone)));
            dateLabel.getStyleClass().add("muted-label");

            VBox leftInfo = new VBox(3, titleRow, dateLabel);
            HBox.setHgrow(leftInfo, Priority.ALWAYS);

            Label reviewedBadge = new Label(localizationManager.get(
                    "dashboard.recent.cardsSuffix", session.cardsReviewed()));
            reviewedBadge.getStyleClass().addAll("badge", "badge-sakura");
            reviewedBadge.setMinWidth(Region.USE_PREF_SIZE);

            Label durationBadge = new Label(formatDuration(session.durationSeconds()));
            durationBadge.getStyleClass().addAll("badge", "badge-accent");
            durationBadge.setMinWidth(Region.USE_PREF_SIZE);

            row.getChildren().addAll(leftInfo, reviewedBadge, durationBadge);
            SakuraHoverEffectHelper.installCursorGlow(row);
            recentSessionsContainer.getChildren().add(row);
        }
    }

    private Label createSessionModeBadge(String studyMode) {
        String normalizedMode = studyMode == null ? RecentSessionSummary.MODE_FSRS : studyMode.trim();
        String labelText;
        String modeStyleClass;
        switch (normalizedMode) {
            case "FREE_FLASHCARD" -> {
                labelText = localizationManager.get("dashboard.sessionMode.freeFlashcard");
                modeStyleClass = "recent-session-mode-badge-flashcard";
            }
            case "LEARN" -> {
                labelText = localizationManager.get("dashboard.sessionMode.learn");
                modeStyleClass = "recent-session-mode-badge-learn";
            }
            case "TEST" -> {
                labelText = localizationManager.get("dashboard.sessionMode.test");
                modeStyleClass = "recent-session-mode-badge-test";
            }
            case "MATCH" -> {
                labelText = localizationManager.get("dashboard.sessionMode.match");
                modeStyleClass = "recent-session-mode-badge-match";
            }
            case "CONJUGATION" -> {
                labelText = localizationManager.get("dashboard.sessionMode.conjugation");
                modeStyleClass = "recent-session-mode-badge-conjugation";
            }
            case "LISTENING" -> {
                labelText = localizationManager.get("dashboard.sessionMode.listening");
                modeStyleClass = "recent-session-mode-badge-listening";
            }
            default -> {
                labelText = localizationManager.get("dashboard.sessionMode.fsrs");
                modeStyleClass = "recent-session-mode-badge-fsrs";
            }
        }
        Label modeBadge = new Label(labelText);
        modeBadge.getStyleClass().addAll("recent-session-mode-badge", modeStyleClass);
        modeBadge.setMinWidth(Region.USE_PREF_SIZE);
        return modeBadge;
    }

    private void renderHeatmapLegend() {
        heatmapLegendBox.getChildren().clear();
        Label lessLabel = new Label(localizationManager.get("dashboard.heatmap.less"));
        lessLabel.getStyleClass().add("muted-label");
        heatmapLegendBox.getChildren().add(lessLabel);

        for (int level = 0; level <= 4; level++) {
            Rectangle swatch = new Rectangle(12, 12);
            swatch.getStyleClass().add("heatmap-cell-" + level);
            heatmapLegendBox.getChildren().add(swatch);
        }

        Label moreLabel = new Label(localizationManager.get("dashboard.heatmap.more"));
        moreLabel.getStyleClass().add("muted-label");
        heatmapLegendBox.getChildren().add(moreLabel);
    }

    private String formatDuration(int totalSeconds) {
        int safeSeconds = Math.max(0, totalSeconds);
        int minutes = safeSeconds / 60;
        int seconds = safeSeconds % 60;
        return localizationManager.get("dashboard.metric.minutesFormat", minutes, seconds);
    }
}
