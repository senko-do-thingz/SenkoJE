package com.senkoje.presentation.component;

import com.senkoje.presentation.i18n.LocalizationManager;
import com.senkoje.presentation.theme.MotionHelper;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.WeakChangeListener;
import javafx.geometry.Bounds;
import javafx.geometry.Pos;
import javafx.scene.Group;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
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
 * Tích hợp trình phát hoạt ảnh từng nét kèm chấm đỏ điểm bắt đầu, dải bước viết kiểu Jisho.org bật/tắt được
 * và bảng trắng luyện viết tay tự do ngay bên cạnh.
 */
public class KanjiStrokeOrderView extends VBox {

    public static final double CANVAS_SIZE = 180.0;
    private static final double PLAY_PAUSE_FIXED_WIDTH = 104.0;
    private static final double PREVIEW_COLUMN_FIXED_WIDTH = 286.0;
    private static final double LABEL_ROW_HEIGHT = 20.0;
    private static final double CONTROL_ROW_1_HEIGHT = 36.0;
    private static final double CONTROL_ROW_2_HEIGHT = 34.0;
    private static final double KANJIVG_VIEWBOX = 109.0;
    private static final double CANVAS_PADDING = 12.0;
    private static final double DRAW_SCALE = (CANVAS_SIZE - 2.0 * CANVAS_PADDING) / KANJIVG_VIEWBOX;
    private static final double STROKE_ANIMATION_MS = 520.0;
    private static final double ACTIVE_START_DOT_RADIUS = 4.0;

    private static final Pattern MOVE_TO_PATTERN = Pattern.compile(
            "^[Mm]\\s*(-?\\d+(?:\\.\\d+)?)[\\s,]+(-?\\d+(?:\\.\\d+)?)");

    private final LocalizationManager localizationManager;

    private final Pane canvasPane;
    private final Group watermarkGroup;
    private final Group strokesGroup;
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
    private final HBox controlsRow;
    private final HBox stepsToggleRow;
    private final HBox workspaceRow;
    private final VBox previewColumn;
    private final KanjiPracticeCanvas practiceCanvas;
    private final KanjiStrokeStepsStrip stepsStrip;

    private List<String> strokePaths = List.of();
    private final List<SVGPath> activeStrokeNodes = new ArrayList<>();
    private int visibleStrokeCount;
    private boolean playing;
    private Timeline activeTimeline;
    private String customUnavailableMessage;
    // Giữ tham chiếu mạnh tới bộ lắng nghe cục bộ để đăng ký WeakChangeListener tránh rò rỉ bộ nhớ ở cửa sổ phụ
    private final ChangeListener<Locale> localeChangeListener = (obs, oldLocale, newLocale) -> refreshLocalizedDynamicText();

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

        prevButton = new Button("<");
        prevButton.getStyleClass().add("secondary-button");
        prevButton.setMinWidth(34.0);
        prevButton.setPrefWidth(34.0);
        Tooltip prevTooltip = new Tooltip();
        localizationManager.bindTooltip(prevTooltip, "kanji.stroke.previous");
        prevButton.setTooltip(prevTooltip);
        prevButton.setOnAction(event -> stepPrevious());

        nextButton = new Button(">");
        nextButton.getStyleClass().add("secondary-button");
        nextButton.setMinWidth(34.0);
        nextButton.setPrefWidth(34.0);
        Tooltip nextTooltip = new Tooltip();
        localizationManager.bindTooltip(nextTooltip, "kanji.stroke.next");
        nextButton.setTooltip(nextTooltip);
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

        // Hàng 2 cột trái: nút "Hiện bước viết" cố định chiều cao 34px để thẳng hàng tuyệt đối với "Quay lại nét" / "Tẩy hết"
        showStepsToggle = new ToggleButton();
        localizationManager.bind(showStepsToggle, "kanji.stroke.showSteps");
        showStepsToggle.getStyleClass().addAll("secondary-button", "kanji-steps-toggle");
        showStepsToggle.selectedProperty().addListener((obs, oldVal, newVal) -> updateStepsStripVisibility());

        stepsToggleRow = new HBox(showStepsToggle);
        stepsToggleRow.setAlignment(Pos.CENTER_LEFT);
        stepsToggleRow.setMinHeight(CONTROL_ROW_2_HEIGHT);
        stepsToggleRow.setPrefHeight(CONTROL_ROW_2_HEIGHT);
        stepsToggleRow.setMaxHeight(CONTROL_ROW_2_HEIGHT);

        // Cố định bề rộng cột trái để cột luyện viết tay bên phải không bao giờ dịch chuyển khi đổi Phát <-> Tạm dừng
        previewColumn = new VBox(8, stepLabel, canvasPane, unavailableLabel, controlsRow, stepsToggleRow);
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
     * Mặc định hiển thị đầy đủ tất cả các nét kèm số thứ tự và làm sạch bảng luyện viết.
     * Khi không có dữ liệu SVG, giữ nguyên bảng luyện viết tay bên phải để người học vẫn tập viết tự do.
     *
     * @param paths danh sách chuỗi đường dẫn SVG theo đúng thứ tự nét viết (có thể rỗng hoặc null)
     */
    public void setStrokePaths(List<String> paths) {
        stopAnimation();
        this.strokePaths = paths == null ? List.of() : List.copyOf(paths);
        watermarkGroup.getChildren().clear();
        strokesGroup.getChildren().clear();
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
        unavailableLabel.setVisible(false);
        unavailableLabel.setManaged(false);

        for (String pathData : this.strokePaths) {
            SVGPath watermarkPath = createScaledSvgPath(pathData);
            watermarkPath.getStyleClass().add("kanji-stroke-watermark");
            watermarkGroup.getChildren().add(watermarkPath);

            SVGPath strokePath = createScaledSvgPath(pathData);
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
     * Bắt đầu hoặc tiếp tục phát hoạt ảnh vẽ từng nét theo đúng thứ tự.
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
     * Dừng hoàn toàn mọi hoạt ảnh JavaFX Timeline đang chạy (nên gọi khi đóng hộp thoại).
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
        if (!playing || visibleStrokeCount >= strokePaths.size()) {
            playing = false;
            refreshStrokeVisuals();
            return;
        }
        int targetIndex = visibleStrokeCount;
        visibleStrokeCount++;
        refreshStrokeVisuals();

        SVGPath currentStroke = activeStrokeNodes.get(targetIndex);
        double dashLength = estimateStrokeLength(currentStroke);
        currentStroke.getStrokeDashArray().setAll(dashLength, dashLength);
        currentStroke.setStrokeDashOffset(dashLength);

        Timeline timeline = new Timeline(
                new KeyFrame(Duration.ZERO, new KeyValue(currentStroke.strokeDashOffsetProperty(), dashLength)),
                new KeyFrame(Duration.millis(STROKE_ANIMATION_MS),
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
        refreshControlsState();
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
        stepsToggleRow.setVisible(showMultiStrokeControls);
        stepsToggleRow.setManaged(showMultiStrokeControls);
        if (!showMultiStrokeControls) {
            showStepsToggle.setSelected(false);
            stepsStrip.setVisible(false);
            stepsStrip.setManaged(false);
        }
    }

    private static SVGPath createScaledSvgPath(String pathData) {
        SVGPath svgPath = new SVGPath();
        svgPath.setContent(pathData);
        svgPath.setFill(Color.TRANSPARENT);
        svgPath.setStrokeWidth(3.4);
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

    private static double estimateStrokeLength(SVGPath stroke) {
        Bounds bounds = stroke.getBoundsInLocal();
        double rough = (bounds.getWidth() + bounds.getHeight()) * 1.65 + 24.0;
        return Math.max(48.0, rough);
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
