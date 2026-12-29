package com.senkoje.presentation.component;

import com.senkoje.domain.kanji.StrokeMatchEvaluator;
import com.senkoje.presentation.i18n.LocalizationManager;
import com.senkoje.presentation.theme.MotionHelper;
import com.senkoje.presentation.theme.VectorIconHelper;
import com.senkoje.presentation.theme.VectorIconHelper.Icon;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.WeakChangeListener;
import javafx.geometry.Bounds;
import javafx.geometry.Pos;
import javafx.scene.Group;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Line;
import javafx.scene.shape.SVGPath;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.shape.StrokeLineJoin;
import javafx.scene.transform.Scale;
import javafx.scene.transform.Translate;
import javafx.util.Duration;

/**
 * Thành phần giao diện JavaFX hiển thị và mô phỏng tương tác thứ tự nét viết tay của chữ Hán (Kanji)
 * dựa trên dữ liệu vector ngoại tuyến KanjiVG (hệ tọa độ chuẩn 109x109).
 * Tích hợp trình phát hoạt ảnh theo tốc độ tùy chỉnh (0.5x / 1x / 1.5x), chế độ lặp lại,
 * tùy chọn bật/tắt số thứ tự nét 1..N chống chồng lấn, độ dày nét thích ứng cho chữ nhiều nét,
 * dải bước viết kiểu Jisho.org và bảng trắng luyện viết tay (Tự do / Theo nét) ngay bên cạnh.
 */
public class KanjiStrokeOrderView extends VBox {

    public static final double CANVAS_SIZE = 180.0;
    private static final double PLAY_PAUSE_FIXED_WIDTH = 104.0;
    private static final double PREVIEW_COLUMN_FIXED_WIDTH = 286.0;
    private static final double LABEL_ROW_HEIGHT = 20.0;
    private static final double CONTROL_ROW_1_HEIGHT = 36.0;
    private static final double CONTROL_ROW_2_HEIGHT = 34.0;
    private static final double CONTROL_ROW_3_HEIGHT = 32.0;
    private static final double KANJIVG_VIEWBOX = 109.0;
    private static final double CANVAS_PADDING = 12.0;
    private static final double DRAW_SCALE = (CANVAS_SIZE - 2.0 * CANVAS_PADDING) / KANJIVG_VIEWBOX;
    private static final double MIN_STROKE_DURATION_MS = 260.0;
    private static final double MAX_STROKE_DURATION_MS = 780.0;
    private static final double LOOP_RESTART_DELAY_MS = 420.0;
    private static final double ACTIVE_START_DOT_RADIUS = 4.0;
    private static final double BADGE_MIN_CLEARANCE = 14.0;

    private static final double[][] BADGE_NUDGE_OFFSETS = {
            { 6.0, -10.0 },
            { -14.0, -10.0 },
            { 6.0, 6.0 },
            { -14.0, 6.0 },
            { 0.0, -14.0 },
            { 0.0, 10.0 },
            { 12.0, -2.0 },
            { -18.0, -2.0 }
    };

    private static final Pattern MOVE_TO_PATTERN = Pattern.compile(
            "^[Mm]\\s*(-?\\d+(?:\\.\\d+)?)[\\s,]+(-?\\d+(?:\\.\\d+)?)");

    private final LocalizationManager localizationManager;

    private final Pane canvasPane;
    private final Group watermarkGroup;
    private final Group strokesGroup;
    private final Group strokeNumbersGroup;
    private final Circle activeStrokeStartDot;
    private final Label unavailableLabel;
    private final Label variantNoticeLabel;

    private final Label headingLabel;
    private final Label stepLabel;
    private final Button playPauseButton;
    private final Button prevButton;
    private final Button nextButton;
    private final Button resetButton;
    private final ToggleButton showStepsToggle;
    private final ToggleButton showNumbersToggle;
    private final ToggleButton speed05Button;
    private final ToggleButton speed10Button;
    private final ToggleButton speed15Button;
    private final ToggleButton loopToggle;
    private final HBox controlsRow;
    private final HBox stepsToggleRow;
    private final HBox playbackOptionsRow;
    private final HBox workspaceRow;
    private final VBox previewColumn;
    private final KanjiPracticeCanvas practiceCanvas;
    private final KanjiStrokeStepsStrip stepsStrip;

    private List<String> strokePaths = List.of();
    private final List<SVGPath> activeStrokeNodes = new ArrayList<>();
    private int visibleStrokeCount;
    private boolean playing;
    private double playbackSpeed = 1.0;
    private double currentStrokeWidth = 3.4;
    private Timeline activeTimeline;
    private PauseTransition loopDelayTransition;
    private String customUnavailableMessage;
    // Giữ tham chiếu mạnh tới bộ lắng nghe cục bộ để đăng ký WeakChangeListener tránh rò rỉ bộ nhớ ở cửa sổ phụ
    private final ChangeListener<Locale> localeChangeListener =
            (obs, oldLocale, newLocale) -> refreshLocalizedDynamicText();

    /**
     * Khởi tạo thành phần xem thứ tự nét viết chữ Hán tương tác kèm bảng luyện viết và dải bước viết.
     *
     * @param localizationManager trình quản lý đa ngôn ngữ
     */
    public KanjiStrokeOrderView(LocalizationManager localizationManager) {
        this.localizationManager = Objects.requireNonNull(
                localizationManager, "localizationManager must not be null");

        setSpacing(10);
        getStyleClass().addAll("study-detail-block", "kanji-stroke-section");

        headingLabel = new Label();
        localizationManager.bind(headingLabel, "kanji.stroke.heading");
        headingLabel.getStyleClass().add("study-detail-heading");

        // Khung vuông 180x180 mô phỏng ô tập viết chữ Hán kèm lưới chữ thập 4 góc phần tư
        canvasPane = new Pane();
        canvasPane.setMinSize(CANVAS_SIZE, CANVAS_SIZE);
        canvasPane.setPrefSize(CANVAS_SIZE, CANVAS_SIZE);
        canvasPane.setMaxSize(CANVAS_SIZE, CANVAS_SIZE);
        canvasPane.getStyleClass().add("kanji-stroke-canvas");

        Line verticalGuide = new Line(CANVAS_SIZE / 2.0, 0, CANVAS_SIZE / 2.0, CANVAS_SIZE);
        verticalGuide.getStyleClass().add("kanji-stroke-guide");
        verticalGuide.getStrokeDashArray().setAll(4.0, 4.0);

        Line horizontalGuide = new Line(0, CANVAS_SIZE / 2.0, CANVAS_SIZE, CANVAS_SIZE / 2.0);
        horizontalGuide.getStyleClass().add("kanji-stroke-guide");
        horizontalGuide.getStrokeDashArray().setAll(4.0, 4.0);

        watermarkGroup = new Group();
        strokesGroup = new Group();
        strokeNumbersGroup = new Group();
        strokeNumbersGroup.setMouseTransparent(true);

        // Chấm đỏ duy nhất đánh dấu điểm bắt đầu của nét đang hoạt ảnh hoặc đang chọn trên khung xem trước
        activeStrokeStartDot = new Circle(ACTIVE_START_DOT_RADIUS);
        activeStrokeStartDot.getStyleClass().add("kanji-stroke-start-dot");
        activeStrokeStartDot.setMouseTransparent(true);
        activeStrokeStartDot.setVisible(false);

        canvasPane.getChildren().addAll(
                verticalGuide,
                horizontalGuide,
                watermarkGroup,
                strokesGroup,
                strokeNumbersGroup,
                activeStrokeStartDot
        );

        stepLabel = new Label();
        stepLabel.getStyleClass().add("kanji-stroke-step-label");
        stepLabel.setMinHeight(LABEL_ROW_HEIGHT);
        stepLabel.setPrefHeight(LABEL_ROW_HEIGHT);
        stepLabel.setMaxHeight(LABEL_ROW_HEIGHT);
        stepLabel.setAlignment(Pos.CENTER_LEFT);

        unavailableLabel = new Label(localizationManager.get("kanji.stroke.unavailable"));
        unavailableLabel.getStyleClass().addAll("muted-label", "kanji-stroke-unavailable-label");
        unavailableLabel.setWrapText(true);
        unavailableLabel.setAlignment(Pos.CENTER_LEFT);
        unavailableLabel.setMaxWidth(Double.MAX_VALUE);
        unavailableLabel.setVisible(false);
        unavailableLabel.setManaged(false);

        variantNoticeLabel = new Label();
        variantNoticeLabel.getStyleClass().addAll("muted-label", "kanji-stroke-variant-notice");
        variantNoticeLabel.setWrapText(true);
        variantNoticeLabel.setAlignment(Pos.CENTER_LEFT);
        variantNoticeLabel.setMaxWidth(Double.MAX_VALUE);
        variantNoticeLabel.setVisible(false);
        variantNoticeLabel.setManaged(false);

        playPauseButton = new Button(localizationManager.get("kanji.stroke.play"));
        playPauseButton.getStyleClass().add("primary-button");
        playPauseButton.setMinWidth(PLAY_PAUSE_FIXED_WIDTH);
        playPauseButton.setPrefWidth(PLAY_PAUSE_FIXED_WIDTH);
        playPauseButton.setMaxWidth(PLAY_PAUSE_FIXED_WIDTH);
        playPauseButton.setAlignment(Pos.CENTER);
        playPauseButton.setOnAction(event -> togglePlayPause());

        // Nút lùi/tiến nét dùng biểu tượng vector và padding 0 để không bị cắt nét trong khung 34x34
        prevButton = new Button();
        prevButton.setGraphic(VectorIconHelper.createIcon(Icon.CHEVRON_LEFT, 15.0));
        prevButton.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        prevButton.setAlignment(Pos.CENTER);
        prevButton.getStyleClass().addAll("secondary-button", "kanji-stroke-step-btn");
        prevButton.setMinSize(34.0, 34.0);
        prevButton.setPrefSize(34.0, 34.0);
        Tooltip prevTooltip = new Tooltip();
        localizationManager.bindTooltip(prevTooltip, "kanji.stroke.previous");
        prevButton.setTooltip(prevTooltip);
        prevButton.accessibleTextProperty().bind(prevTooltip.textProperty());
        prevButton.setOnAction(event -> stepPrevious());

        nextButton = new Button();
        nextButton.setGraphic(VectorIconHelper.createIcon(Icon.CHEVRON_RIGHT, 15.0));
        nextButton.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        nextButton.setAlignment(Pos.CENTER);
        nextButton.getStyleClass().addAll("secondary-button", "kanji-stroke-step-btn");
        nextButton.setMinSize(34.0, 34.0);
        nextButton.setPrefSize(34.0, 34.0);
        Tooltip nextTooltip = new Tooltip();
        localizationManager.bindTooltip(nextTooltip, "kanji.stroke.next");
        nextButton.setTooltip(nextTooltip);
        nextButton.accessibleTextProperty().bind(nextTooltip.textProperty());
        nextButton.setOnAction(event -> stepNext());

        resetButton = new Button();
        localizationManager.bind(resetButton, "kanji.stroke.reset");
        resetButton.getStyleClass().add("secondary-button");
        resetButton.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        resetButton.setOnAction(event -> reset());

        // Hàng 1 cột trái: cố định chiều cao 36px để thẳng hàng với hộp kiểm "Nét mờ gợi ý" ở cột phải
        controlsRow = new HBox(6, playPauseButton, prevButton, nextButton, resetButton);
        controlsRow.setAlignment(Pos.CENTER_LEFT);
        controlsRow.setMinHeight(CONTROL_ROW_1_HEIGHT);
        controlsRow.setPrefHeight(CONTROL_ROW_1_HEIGHT);
        controlsRow.setMaxHeight(CONTROL_ROW_1_HEIGHT);

        // Hàng 2 cột trái: "Hiện bước viết" + "Số thứ tự" cố định 34px để thẳng hàng tuyệt đối với "Quay lại nét" / "Tẩy hết"
        showStepsToggle = new ToggleButton();
        localizationManager.bind(showStepsToggle, "kanji.stroke.showSteps");
        showStepsToggle.getStyleClass().addAll("secondary-button", "kanji-steps-toggle");
        showStepsToggle.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        showStepsToggle.selectedProperty().addListener((obs, oldVal, newVal) -> updateStepsStripVisibility());

        showNumbersToggle = new ToggleButton();
        localizationManager.bind(showNumbersToggle, "kanji.stroke.showNumbers");
        showNumbersToggle.getStyleClass().addAll("secondary-button", "kanji-steps-toggle");
        showNumbersToggle.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        showNumbersToggle.selectedProperty().addListener((obs, oldVal, newVal) -> rebuildStrokeNumberBadges());

        stepsToggleRow = new HBox(6, showStepsToggle, showNumbersToggle);
        stepsToggleRow.setAlignment(Pos.CENTER_LEFT);
        stepsToggleRow.setMinHeight(CONTROL_ROW_2_HEIGHT);
        stepsToggleRow.setPrefHeight(CONTROL_ROW_2_HEIGHT);
        stepsToggleRow.setMaxHeight(CONTROL_ROW_2_HEIGHT);

        // Hàng 3 cột trái: bộ chọn tốc độ 0.5x / 1x / 1.5x và nút bật/tắt Lặp lại
        ToggleGroup speedGroup = new ToggleGroup();
        speed05Button = createSpeedButton("0.5x", 0.5, speedGroup);
        speed10Button = createSpeedButton("1x", 1.0, speedGroup);
        speed15Button = createSpeedButton("1.5x", 1.5, speedGroup);
        speed10Button.setSelected(true);

        loopToggle = new ToggleButton();
        localizationManager.bind(loopToggle, "kanji.stroke.loop");
        loopToggle.getStyleClass().addAll("secondary-button", "kanji-compact-toggle");
        loopToggle.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);

        playbackOptionsRow = new HBox(6, speed05Button, speed10Button, speed15Button, loopToggle);
        playbackOptionsRow.setAlignment(Pos.CENTER_LEFT);
        playbackOptionsRow.setMinHeight(CONTROL_ROW_3_HEIGHT);
        playbackOptionsRow.setPrefHeight(CONTROL_ROW_3_HEIGHT);
        playbackOptionsRow.setMaxHeight(CONTROL_ROW_3_HEIGHT);

        // Cố định bề rộng cột trái để cột luyện viết tay bên phải không bao giờ dịch chuyển khi đổi Phát <-> Tạm dừng
        previewColumn = new VBox(8, stepLabel, canvasPane, unavailableLabel, controlsRow, stepsToggleRow, playbackOptionsRow);
        previewColumn.setAlignment(Pos.TOP_LEFT);
        previewColumn.setMinWidth(PREVIEW_COLUMN_FIXED_WIDTH);
        previewColumn.setPrefWidth(PREVIEW_COLUMN_FIXED_WIDTH);
        previewColumn.setMaxWidth(PREVIEW_COLUMN_FIXED_WIDTH);

        // Bảng luyện viết tay đồng bộ cùng chiều cao từng hàng với cột xem trước bên trái
        practiceCanvas = new KanjiPracticeCanvas(localizationManager);

        workspaceRow = new HBox(24, previewColumn, practiceCanvas);
        workspaceRow.setAlignment(Pos.TOP_LEFT);

        stepsStrip = new KanjiStrokeStepsStrip();
        stepsStrip.setOnStepSelected(this::jumpToStroke);
        stepsStrip.setVisible(false);
        stepsStrip.setManaged(false);

        getChildren().addAll(headingLabel, variantNoticeLabel, workspaceRow, stepsStrip);

        localizationManager.localeProperty().addListener(new WeakChangeListener<>(localeChangeListener));

        setStrokePaths(List.of());
    }

    /**
     * Nạp danh sách đường dẫn SVG thứ tự nét viết cho chữ Hán hiện tại.
     * Tự động điều chỉnh độ dày nét theo tổng số nét để chữ nhiều nét luôn rõ ràng.
     * Khi không có dữ liệu SVG, giữ nguyên bảng luyện viết tay bên phải để người học vẫn tập viết tự do.
     *
     * @param paths danh sách chuỗi đường dẫn SVG theo đúng thứ tự nét viết (có thể rỗng hoặc null)
     */
    public void setStrokePaths(List<String> paths) {
        stopAnimation();
        this.strokePaths = paths == null ? List.of() : List.copyOf(paths);
        this.currentStrokeWidth = computeAdaptiveStrokeWidth(this.strokePaths.size());
        watermarkGroup.getChildren().clear();
        strokesGroup.getChildren().clear();
        strokeNumbersGroup.getChildren().clear();
        activeStrokeNodes.clear();
        activeStrokeStartDot.setVisible(false);

        stepsStrip.setStrokePaths(this.strokePaths);
        practiceCanvas.setGuideStrokePaths(this.strokePaths);

        workspaceRow.setVisible(true);
        workspaceRow.setManaged(true);

        if (this.strokePaths.isEmpty()) {
            visibleStrokeCount = 0;
            stepLabel.setVisible(false);
            stepLabel.setManaged(false);
            canvasPane.setVisible(false);
            canvasPane.setManaged(false);
            controlsRow.setVisible(false);
            controlsRow.setManaged(false);
            stepsToggleRow.setVisible(false);
            stepsToggleRow.setManaged(false);
            playbackOptionsRow.setVisible(false);
            playbackOptionsRow.setManaged(false);
            stepsStrip.setVisible(false);
            stepsStrip.setManaged(false);
            unavailableLabel.setVisible(true);
            unavailableLabel.setManaged(true);
            updateStepsStripVisibility();
            refreshControlsState();
            return;
        }

        stepLabel.setVisible(true);
        stepLabel.setManaged(true);
        canvasPane.setVisible(true);
        canvasPane.setManaged(true);
        controlsRow.setVisible(true);
        controlsRow.setManaged(true);
        playbackOptionsRow.setVisible(true);
        playbackOptionsRow.setManaged(true);
        unavailableLabel.setVisible(false);
        unavailableLabel.setManaged(false);

        for (String pathData : this.strokePaths) {
            SVGPath watermarkPath = createScaledSvgPath(pathData, currentStrokeWidth);
            watermarkPath.getStyleClass().add("kanji-stroke-watermark");
            watermarkGroup.getChildren().add(watermarkPath);

            SVGPath strokePath = createScaledSvgPath(pathData, currentStrokeWidth);
            strokePath.getStyleClass().add("kanji-stroke-completed");
            strokesGroup.getChildren().add(strokePath);
            activeStrokeNodes.add(strokePath);
        }

        visibleStrokeCount = this.strokePaths.size();
        refreshStrokeVisuals();
        updateStepsStripVisibility();
    }

    /**
     * Nhảy trực tiếp đến bước viết thứ k (1..N), ví dụ khi người dùng nhấp vào một khung trong dải bước viết.
     *
     * @param stepNumber số thứ tự nét cần hiển thị (1..N)
     */
    public void jumpToStroke(int stepNumber) {
        if (strokePaths.isEmpty()) {
            return;
        }
        stopAnimation();
        visibleStrokeCount = Math.max(1, Math.min(strokePaths.size(), stepNumber));
        refreshStrokeVisuals();
    }

    /**
     * Chuyển đổi giữa trạng thái đang phát hoạt ảnh và tạm dừng.
     */
    public void togglePlayPause() {
        if (strokePaths.isEmpty()) {
            return;
        }
        if (playing) {
            pause();
        } else {
            play();
        }
    }

    /**
     * Bắt đầu hoặc tiếp tục phát hoạt ảnh vẽ từng nét theo đúng thứ tự và tốc độ đang chọn.
     * Nếu đang hiển thị đầy đủ toàn bộ nét, hoạt ảnh sẽ tự động chạy lại từ nét đầu tiên.
     */
    public void play() {
        if (strokePaths.isEmpty()) {
            return;
        }
        stopActiveTimelineOnly();
        playing = true;
        if (visibleStrokeCount >= strokePaths.size()) {
            visibleStrokeCount = 0;
        }
        refreshControlsState();
        animateNextStroke();
    }

    /**
     * Tạm dừng hoạt ảnh đang chạy và giữ nguyên các nét đã hiển thị.
     */
    public void pause() {
        stopAnimation();
        refreshStrokeVisuals();
    }

    /**
     * Lùi lại một nét viết trước đó (tối thiểu là nét 1).
     */
    public void stepPrevious() {
        if (strokePaths.isEmpty() || visibleStrokeCount <= 1) {
            return;
        }
        stopAnimation();
        visibleStrokeCount--;
        refreshStrokeVisuals();
    }

    /**
     * Tiến tới nét viết tiếp theo (tối đa bằng tổng số nét của chữ Hán).
     */
    public void stepNext() {
        if (strokePaths.isEmpty() || visibleStrokeCount >= strokePaths.size()) {
            return;
        }
        stopAnimation();
        visibleStrokeCount++;
        refreshStrokeVisuals();
    }

    /**
     * Đặt lại trạng thái về nét đầu tiên (nét 1) và làm sạch bảng luyện viết tay.
     */
    public void reset() {
        if (strokePaths.isEmpty()) {
            return;
        }
        stopAnimation();
        practiceCanvas.clear();
        visibleStrokeCount = 1;
        refreshStrokeVisuals();
    }

    /**
     * Dừng hoàn toàn mọi hoạt ảnh JavaFX Timeline hoặc bộ trễ lặp đang chạy (nên gọi khi đóng hộp thoại).
     */
    public void stopAnimation() {
        stopActiveTimelineOnly();
        playing = false;
        for (SVGPath node : activeStrokeNodes) {
            node.getStrokeDashArray().clear();
            node.setStrokeDashOffset(0.0);
        }
        refreshControlsState();
    }

    /**
     * Thiết lập tốc độ phát hoạt ảnh (0.5, 1.0 hoặc 1.5).
     *
     * @param speed hệ số tốc độ phát
     */
    public void setPlaybackSpeed(double speed) {
        if (speed <= 0.75) {
            playbackSpeed = 0.5;
            speed05Button.setSelected(true);
        } else if (speed >= 1.25) {
            playbackSpeed = 1.5;
            speed15Button.setSelected(true);
        } else {
            playbackSpeed = 1.0;
            speed10Button.setSelected(true);
        }
    }

    /**
     * Trả về hệ số tốc độ phát hoạt ảnh hiện tại.
     *
     * @return hệ số tốc độ (0.5, 1.0 hoặc 1.5)
     */
    public double getPlaybackSpeed() {
        return playbackSpeed;
    }

    /**
     * Bật hoặc tắt chế độ lặp lại liên tục khi phát hoạt ảnh.
     *
     * @param enabled true để bật lặp lại
     */
    public void setLoopEnabled(boolean enabled) {
        loopToggle.setSelected(enabled);
    }

    /**
     * Kiểm tra chế độ lặp lại có đang bật hay không.
     *
     * @return true nếu đang bật lặp lại
     */
    public boolean isLoopEnabled() {
        return loopToggle.isSelected();
    }

    /**
     * Bật hoặc tắt lớp hiển thị số thứ tự nét 1..N trên khung xem trước.
     *
     * @param enabled true để hiển thị số thứ tự nét
     */
    public void setShowNumbersEnabled(boolean enabled) {
        showNumbersToggle.setSelected(enabled);
    }

    /**
     * Kiểm tra lớp hiển thị số thứ tự nét có đang bật hay không.
     *
     * @return true nếu đang bật số thứ tự nét
     */
    public boolean isShowNumbersEnabled() {
        return showNumbersToggle.isSelected();
    }

    /**
     * Trả về độ dày nét vẽ thích ứng hiện đang áp dụng cho chữ Hán.
     *
     * @return độ dày nét (px)
     */
    public double getCurrentStrokeWidth() {
        return currentStrokeWidth;
    }

    /**
     * Tính độ dày nét thích ứng theo tổng số nét để chữ nhiều nét (như 鬱, 難, 響) vẫn tách bạch rõ nét.
     *
     * @param totalStrokes tổng số nét
     * @return độ dày nét vẽ (3.4px cho <= 10 nét, 2.8px cho 11..18 nét, 2.2px cho >= 19 nét)
     */
    public static double computeAdaptiveStrokeWidth(int totalStrokes) {
        if (totalStrokes >= 19) {
            return 2.2;
        }
        if (totalStrokes >= 11) {
            return 2.8;
        }
        return 3.4;
    }

    /**
     * Tính thời lượng hoạt ảnh tỉ lệ thuận theo độ dài đường dẫn SVG (giới hạn 260ms - 780ms ở tốc độ 1x)
     * và chia theo hệ số tốc độ phát hiện tại.
     *
     * @param svgPath chuỗi đường dẫn SVG KanjiVG
     * @param speed hệ số tốc độ (0.5, 1.0, 1.5)
     * @return thời lượng hoạt ảnh tính bằng mili-giây
     */
    public static double calculateStrokeDurationMillis(String svgPath, double speed) {
        double pathLength = StrokeMatchEvaluator.estimatePathLength(svgPath);
        double baseDuration = clamp(220.0 + pathLength * 4.5, MIN_STROKE_DURATION_MS, MAX_STROKE_DURATION_MS);
        double safeSpeed = speed <= 0.0 ? 1.0 : speed;
        return baseDuration / safeSpeed;
    }

    /**
     * Trả về tổng số nét viết đã nạp.
     *
     * @return tổng số nét
     */
    public int getTotalStrokes() {
        return strokePaths.size();
    }

    /**
     * Trả về số nét hiện đang hiển thị trên khung tập viết.
     *
     * @return số nét đang hiển thị
     */
    public int getVisibleStrokeCount() {
        return visibleStrokeCount;
    }

    /**
     * Kiểm tra hoạt ảnh vẽ từng nét có đang chạy hay không.
     *
     * @return true nếu đang phát hoạt ảnh
     */
    public boolean isPlaying() {
        return playing;
    }

    /**
     * Trả về nhãn tiêu đề của khung thứ tự nét viết (phục vụ kiểm thử tự động).
     *
     * @return nhãn tiêu đề
     */
    public Label getHeadingLabel() {
        return headingLabel;
    }

    /**
     * Trả về nhãn hiển thị chỉ số nét hiện tại (phục vụ kiểm thử tự động).
     *
     * @return nhãn chỉ số nét
     */
    public Label getStepLabel() {
        return stepLabel;
    }

    /**
     * Tùy chỉnh thông báo hiển thị khi không có dữ liệu thứ tự nét viết (ví dụ ngữ cảnh bộ thủ thay vì chữ Hán).
     *
     * @param message nội dung thông báo thay thế
     */
    public void setUnavailableMessage(String message) {
        if (message != null && !message.isBlank()) {
            customUnavailableMessage = message;
            unavailableLabel.setText(message);
        }
    }

    /**
     * Trả về nhãn thông báo khi không có dữ liệu thứ tự nét viết (phục vụ kiểm thử tự động).
     *
     * @return nhãn thông báo không khả dụng
     */
    public Label getUnavailableLabel() {
        return unavailableLabel;
    }

    /**
     * Hiển thị hoặc ẩn chú thích nhỏ khi thứ tự nét viết đang hiển thị theo một biến thể của bộ thủ.
     *
     * @param notice nội dung chú thích (null hoặc chuỗi rỗng để ẩn)
     */
    public void setVariantNotice(String notice) {
        boolean show = notice != null && !notice.isBlank();
        variantNoticeLabel.setText(show ? notice.trim() : "");
        variantNoticeLabel.setVisible(show);
        variantNoticeLabel.setManaged(show);
    }

    /**
     * Trả về nhãn chú thích biến thể (phục vụ kiểm thử tự động).
     *
     * @return nhãn chú thích biến thể
     */
    public Label getVariantNoticeLabel() {
        return variantNoticeLabel;
    }

    /**
     * Trả về nút Phát / Tạm dừng (phục vụ kiểm thử tự động).
     *
     * @return nút Phát / Tạm dừng
     */
    public Button getPlayPauseButton() {
        return playPauseButton;
    }

    /**
     * Trả về nút lùi nét (phục vụ kiểm thử tự động).
     *
     * @return nút lùi nét
     */
    public Button getPrevButton() {
        return prevButton;
    }

    /**
     * Trả về nút tiến nét (phục vụ kiểm thử tự động).
     *
     * @return nút tiến nét
     */
    public Button getNextButton() {
        return nextButton;
    }

    /**
     * Trả về nút đặt lại (phục vụ kiểm thử tự động).
     *
     * @return nút đặt lại
     */
    public Button getResetButton() {
        return resetButton;
    }

    /**
     * Trả về nút bật/tắt dải bước viết kiểu Jisho.org (phục vụ kiểm thử tự động).
     *
     * @return ToggleButton bật/tắt dải bước viết
     */
    public ToggleButton getShowStepsToggle() {
        return showStepsToggle;
    }

    /**
     * Trả về nút bật/tắt số thứ tự nét 1..N (phục vụ kiểm thử tự động).
     *
     * @return ToggleButton bật/tắt số thứ tự nét
     */
    public ToggleButton getShowNumbersToggle() {
        return showNumbersToggle;
    }

    /**
     * Trả về nút tốc độ 0.5x (phục vụ kiểm thử tự động).
     *
     * @return ToggleButton 0.5x
     */
    public ToggleButton getSpeed05Button() {
        return speed05Button;
    }

    /**
     * Trả về nút tốc độ 1x (phục vụ kiểm thử tự động).
     *
     * @return ToggleButton 1x
     */
    public ToggleButton getSpeed10Button() {
        return speed10Button;
    }

    /**
     * Trả về nút tốc độ 1.5x (phục vụ kiểm thử tự động).
     *
     * @return ToggleButton 1.5x
     */
    public ToggleButton getSpeed15Button() {
        return speed15Button;
    }

    /**
     * Trả về nút bật/tắt lặp lại hoạt ảnh (phục vụ kiểm thử tự động).
     *
     * @return ToggleButton lặp lại
     */
    public ToggleButton getLoopToggle() {
        return loopToggle;
    }

    /**
     * Trả về hàng tùy chọn tốc độ và lặp lại hoạt ảnh (phục vụ kiểm thử ẩn trên chữ 1 nét).
     *
     * @return HBox hàng tùy chọn tốc độ và lặp lại
     */
    public HBox getPlaybackOptionsRow() {
        return playbackOptionsRow;
    }

    /**
     * Trả về dải khung bước viết kiểu Jisho.org (phục vụ kiểm thử tự động).
     *
     * @return thành phần KanjiStrokeStepsStrip
     */
    public KanjiStrokeStepsStrip getStepsStrip() {
        return stepsStrip;
    }

    /**
     * Trả về cột xem trước thứ tự nét bên trái (phục vụ kiểm thử cố định bố cục).
     *
     * @return VBox cột xem trước thứ tự nét
     */
    public VBox getPreviewColumn() {
        return previewColumn;
    }

    /**
     * Trả về bảng trắng luyện viết tay tương tác (phục vụ kiểm thử tự động).
     *
     * @return thành phần KanjiPracticeCanvas
     */
    public KanjiPracticeCanvas getPracticeCanvas() {
        return practiceCanvas;
    }

    /**
     * Trả về chấm đỏ đánh dấu điểm bắt đầu của nét đang hoạt ảnh trên khung xem trước.
     *
     * @return hình tròn chấm đỏ điểm bắt đầu nét
     */
    public Circle getActiveStrokeStartDot() {
        return activeStrokeStartDot;
    }

    private ToggleButton createSpeedButton(String label, double speed, ToggleGroup group) {
        ToggleButton button = new ToggleButton(label);
        button.getStyleClass().addAll("secondary-button", "kanji-compact-toggle");
        button.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        button.setToggleGroup(group);
        Tooltip tooltip = new Tooltip();
        localizationManager.bindTooltip(tooltip, "kanji.stroke.speedTooltip");
        button.setTooltip(tooltip);
        button.setOnAction(event -> {
            if (!button.isSelected()) {
                button.setSelected(true);
                return;
            }
            playbackSpeed = speed;
        });
        return button;
    }

    private void refreshLocalizedDynamicText() {
        int total = strokePaths.size();
        if (total > 0 && visibleStrokeCount > 0) {
            stepLabel.setText(localizationManager.get("kanji.stroke.step", visibleStrokeCount, total));
        }
        playPauseButton.setText(localizationManager.get(
                playing ? "kanji.stroke.pause" : "kanji.stroke.play"));
        if (customUnavailableMessage == null) {
            unavailableLabel.setText(localizationManager.get("kanji.stroke.unavailable"));
        }
    }

    private void updateStepsStripVisibility() {
        boolean show = showStepsToggle.isSelected() && strokePaths.size() > 1;
        MotionHelper.animateVisibility(stepsStrip, show);
    }

    private void animateNextStroke() {
        if (!playing) {
            return;
        }
        if (visibleStrokeCount >= strokePaths.size()) {
            if (loopToggle.isSelected() && !strokePaths.isEmpty()) {
                PauseTransition delay = new PauseTransition(Duration.millis(LOOP_RESTART_DELAY_MS));
                delay.setOnFinished(event -> {
                    loopDelayTransition = null;
                    if (playing) {
                        visibleStrokeCount = 0;
                        animateNextStroke();
                    }
                });
                loopDelayTransition = delay;
                delay.play();
            } else {
                playing = false;
                refreshStrokeVisuals();
            }
            return;
        }

        int targetIndex = visibleStrokeCount;
        visibleStrokeCount++;
        refreshStrokeVisuals();

        SVGPath currentStroke = activeStrokeNodes.get(targetIndex);
        double dashLength = estimateStrokeDashLength(currentStroke, strokePaths.get(targetIndex));
        double durationMs = calculateStrokeDurationMillis(strokePaths.get(targetIndex), playbackSpeed);

        currentStroke.getStrokeDashArray().setAll(dashLength, dashLength);
        currentStroke.setStrokeDashOffset(dashLength);

        Timeline timeline = new Timeline(
                new KeyFrame(Duration.ZERO, new KeyValue(currentStroke.strokeDashOffsetProperty(), dashLength)),
                new KeyFrame(Duration.millis(durationMs),
                        new KeyValue(currentStroke.strokeDashOffsetProperty(), 0.0))
        );
        timeline.setOnFinished(event -> {
            currentStroke.getStrokeDashArray().clear();
            currentStroke.setStrokeDashOffset(0.0);
            activeTimeline = null;
            if (playing) {
                animateNextStroke();
            } else {
                refreshControlsState();
            }
        });
        activeTimeline = timeline;
        timeline.play();
    }

    private void stopActiveTimelineOnly() {
        if (activeTimeline != null) {
            activeTimeline.stop();
            activeTimeline = null;
        }
        if (loopDelayTransition != null) {
            loopDelayTransition.stop();
            loopDelayTransition = null;
        }
    }

    private void refreshStrokeVisuals() {
        int total = activeStrokeNodes.size();
        for (int i = 0; i < total; i++) {
            SVGPath strokeNode = activeStrokeNodes.get(i);
            boolean visible = i < visibleStrokeCount;
            boolean isCurrent = i == visibleStrokeCount - 1;

            strokeNode.setVisible(visible);
            strokeNode.getStyleClass().removeAll("kanji-stroke-completed", "kanji-stroke-active");
            strokeNode.getStyleClass().add(isCurrent ? "kanji-stroke-active" : "kanji-stroke-completed");
            if (!playing || !isCurrent) {
                strokeNode.getStrokeDashArray().clear();
                strokeNode.setStrokeDashOffset(0.0);
            }
        }
        if (total > 0 && visibleStrokeCount > 0) {
            stepLabel.setText(localizationManager.get("kanji.stroke.step", visibleStrokeCount, total));
            double[] start = extractStartPoint(strokePaths.get(visibleStrokeCount - 1));
            activeStrokeStartDot.setCenterX(clamp(CANVAS_PADDING + start[0] * DRAW_SCALE, 6.0, CANVAS_SIZE - 6.0));
            activeStrokeStartDot.setCenterY(clamp(CANVAS_PADDING + start[1] * DRAW_SCALE, 6.0, CANVAS_SIZE - 6.0));
            activeStrokeStartDot.setVisible(true);
            stepsStrip.setActiveStep(visibleStrokeCount);
        } else {
            activeStrokeStartDot.setVisible(false);
        }
        rebuildStrokeNumberBadges();
        refreshControlsState();
    }

    private void rebuildStrokeNumberBadges() {
        strokeNumbersGroup.getChildren().clear();
        if (!showNumbersToggle.isSelected() || strokePaths.size() <= 1 || visibleStrokeCount <= 0) {
            return;
        }

        List<double[]> placedCenters = new ArrayList<>();
        int limit = Math.min(visibleStrokeCount, strokePaths.size());
        for (int i = 0; i < limit; i++) {
            double[] start = extractStartPoint(strokePaths.get(i));
            double anchorX = CANVAS_PADDING + start[0] * DRAW_SCALE;
            double anchorY = CANVAS_PADDING + start[1] * DRAW_SCALE;
            double[] pos = findNonOverlappingBadgePosition(anchorX, anchorY, placedCenters);
            placedCenters.add(pos);

            Label badge = new Label(String.valueOf(i + 1));
            badge.getStyleClass().add("kanji-stroke-number-badge");
            badge.setMouseTransparent(true);
            badge.setLayoutX(pos[0]);
            badge.setLayoutY(pos[1]);
            strokeNumbersGroup.getChildren().add(badge);
        }
    }

    private static double[] findNonOverlappingBadgePosition(
            double anchorX,
            double anchorY,
            List<double[]> placed
    ) {
        double bestX = clamp(anchorX + BADGE_NUDGE_OFFSETS[0][0], 3.0, CANVAS_SIZE - 18.0);
        double bestY = clamp(anchorY + BADGE_NUDGE_OFFSETS[0][1], 3.0, CANVAS_SIZE - 16.0);
        double bestMinDist = -1.0;

        for (double[] offset : BADGE_NUDGE_OFFSETS) {
            double candidateX = clamp(anchorX + offset[0], 3.0, CANVAS_SIZE - 18.0);
            double candidateY = clamp(anchorY + offset[1], 3.0, CANVAS_SIZE - 16.0);
            double minDist = Double.MAX_VALUE;
            for (double[] other : placed) {
                double d = Math.hypot(candidateX - other[0], candidateY - other[1]);
                if (d < minDist) {
                    minDist = d;
                }
            }
            if (minDist >= BADGE_MIN_CLEARANCE) {
                return new double[] { candidateX, candidateY };
            }
            if (minDist > bestMinDist) {
                bestMinDist = minDist;
                bestX = candidateX;
                bestY = candidateY;
            }
        }
        return new double[] { bestX, bestY };
    }

    private void refreshControlsState() {
        int total = strokePaths.size();
        boolean showMultiStrokeControls = total > 1;
        playPauseButton.setText(localizationManager.get(
                playing ? "kanji.stroke.pause" : "kanji.stroke.play"));
        playPauseButton.setDisable(total == 0);
        prevButton.setVisible(showMultiStrokeControls);
        prevButton.setManaged(showMultiStrokeControls);
        prevButton.setDisable(total == 0 || visibleStrokeCount <= 1);
        nextButton.setVisible(showMultiStrokeControls);
        nextButton.setManaged(showMultiStrokeControls);
        nextButton.setDisable(total == 0 || visibleStrokeCount >= total);
        resetButton.setVisible(showMultiStrokeControls);
        resetButton.setManaged(showMultiStrokeControls);
        resetButton.setDisable(total == 0);
        showStepsToggle.setVisible(showMultiStrokeControls);
        showStepsToggle.setManaged(showMultiStrokeControls);
        showStepsToggle.setDisable(total == 0);
        showNumbersToggle.setVisible(showMultiStrokeControls);
        showNumbersToggle.setManaged(showMultiStrokeControls);
        showNumbersToggle.setDisable(total == 0);
        stepsToggleRow.setVisible(showMultiStrokeControls);
        stepsToggleRow.setManaged(showMultiStrokeControls);
        // Ẩn luôn hàng tốc độ / lặp lại đối với chữ 1 nét để giữ cột trái gọn sạch tuyệt đối chỉ có nút Phát
        playbackOptionsRow.setVisible(showMultiStrokeControls);
        playbackOptionsRow.setManaged(showMultiStrokeControls);
        if (!showMultiStrokeControls) {
            showStepsToggle.setSelected(false);
            showNumbersToggle.setSelected(false);
            loopToggle.setSelected(false);
            stepsStrip.setVisible(false);
            stepsStrip.setManaged(false);
            strokeNumbersGroup.getChildren().clear();
        }
    }

    private static SVGPath createScaledSvgPath(String pathData, double strokeWidth) {
        SVGPath svgPath = new SVGPath();
        svgPath.setContent(pathData);
        svgPath.setFill(Color.TRANSPARENT);
        svgPath.setStrokeWidth(strokeWidth);
        svgPath.setStrokeLineCap(StrokeLineCap.ROUND);
        svgPath.setStrokeLineJoin(StrokeLineJoin.ROUND);
        svgPath.getTransforms().addAll(
                new Translate(CANVAS_PADDING, CANVAS_PADDING),
                new Scale(DRAW_SCALE, DRAW_SCALE)
        );
        return svgPath;
    }

    /**
     * Trích xuất tọa độ điểm bắt đầu (x, y) từ lệnh M/m đầu tiên trong chuỗi đường dẫn SVG KanjiVG.
     *
     * @param pathData chuỗi đường dẫn SVG
     * @return mảng 2 phần tử [x, y] trong hệ tọa độ 109x109
     */
    static double[] extractStartPoint(String pathData) {
        if (pathData == null || pathData.isBlank()) {
            return new double[] { KANJIVG_VIEWBOX / 2.0, KANJIVG_VIEWBOX / 2.0 };
        }
        Matcher matcher = MOVE_TO_PATTERN.matcher(pathData.trim());
        if (matcher.find()) {
            try {
                double x = Double.parseDouble(matcher.group(1));
                double y = Double.parseDouble(matcher.group(2));
                return new double[] { x, y };
            } catch (NumberFormatException ignored) {
                // Dự phòng về tâm khung nếu định dạng số không hợp lệ
            }
        }
        return new double[] { KANJIVG_VIEWBOX / 2.0, KANJIVG_VIEWBOX / 2.0 };
    }

    private static double estimateStrokeDashLength(SVGPath stroke, String pathData) {
        double exactSvgLength = StrokeMatchEvaluator.estimatePathLength(pathData);
        if (exactSvgLength > 1.0) {
            return Math.max(48.0, exactSvgLength * 1.15 + 12.0);
        }
        Bounds bounds = stroke.getBoundsInLocal();
        double rough = (bounds.getWidth() + bounds.getHeight()) * 1.65 + 24.0;
        return Math.max(48.0, rough);
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
