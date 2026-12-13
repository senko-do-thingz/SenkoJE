package com.senkoje.presentation.component;

import com.senkoje.presentation.i18n.LocalizationManager;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.geometry.Bounds;
import javafx.geometry.Pos;
import javafx.scene.Group;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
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
 * Hỗ trợ lưới chữ thập 4 góc phần tư, số thứ tự nét, phát hoạt ảnh từng nét, lùi/tiến nét và đặt lại.
 */
public class KanjiStrokeOrderView extends VBox {

    public static final double CANVAS_SIZE = 180.0;
    private static final double KANJIVG_VIEWBOX = 109.0;
    private static final double CANVAS_PADDING = 12.0;
    private static final double DRAW_SCALE = (CANVAS_SIZE - 2.0 * CANVAS_PADDING) / KANJIVG_VIEWBOX;
    private static final double STROKE_ANIMATION_MS = 520.0;

    private static final Pattern MOVE_TO_PATTERN = Pattern.compile(
            "^[Mm]\\s*(-?\\d+(?:\\.\\d+)?)[\\s,]+(-?\\d+(?:\\.\\d+)?)");

    private final LocalizationManager localizationManager;

    private final Pane canvasPane;
    private final Group watermarkGroup;
    private final Group strokesGroup;
    private final Group numbersGroup;
    private final Label unavailableLabel;

    private final Label headingLabel;
    private final Label stepLabel;
    private final Button playPauseButton;
    private final Button prevButton;
    private final Button nextButton;
    private final Button resetButton;
    private final HBox controlsRow;

    private List<String> strokePaths = List.of();
    private final List<SVGPath> activeStrokeNodes = new ArrayList<>();
    private final List<StackPane> numberBadges = new ArrayList<>();
    private int visibleStrokeCount;
    private boolean playing;
    private Timeline activeTimeline;

    /**
     * Khởi tạo thành phần xem thứ tự nét viết chữ Hán tương tác với hỗ trợ song ngữ Việt/Anh.
     *
     * @param localizationManager trình quản lý đa ngôn ngữ
     */
    public KanjiStrokeOrderView(LocalizationManager localizationManager) {
        this.localizationManager = Objects.requireNonNull(
                localizationManager, "localizationManager must not be null");

        setSpacing(8);
        getStyleClass().addAll("study-detail-block", "kanji-stroke-section");

        headingLabel = new Label(localizationManager.get("kanji.stroke.heading"));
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
        numbersGroup = new Group();

        canvasPane.getChildren().addAll(
                verticalGuide,
                horizontalGuide,
                watermarkGroup,
                strokesGroup,
                numbersGroup
        );

        stepLabel = new Label();
        stepLabel.getStyleClass().add("kanji-stroke-step-label");
        stepLabel.setWrapText(true);

        unavailableLabel = new Label(localizationManager.get("kanji.stroke.unavailable"));
        unavailableLabel.getStyleClass().add("muted-label");
        unavailableLabel.setWrapText(true);
        unavailableLabel.setVisible(false);
        unavailableLabel.setManaged(false);

        playPauseButton = new Button(localizationManager.get("kanji.stroke.play"));
        playPauseButton.getStyleClass().add("primary-button");
        playPauseButton.setOnAction(event -> togglePlayPause());

        prevButton = new Button("<");
        prevButton.getStyleClass().add("secondary-button");
        prevButton.setTooltip(new Tooltip(localizationManager.get("kanji.stroke.previous")));
        prevButton.setOnAction(event -> stepPrevious());

        nextButton = new Button(">");
        nextButton.getStyleClass().add("secondary-button");
        nextButton.setTooltip(new Tooltip(localizationManager.get("kanji.stroke.next")));
        nextButton.setOnAction(event -> stepNext());

        resetButton = new Button(localizationManager.get("kanji.stroke.reset"));
        resetButton.getStyleClass().add("secondary-button");
        resetButton.setOnAction(event -> reset());

        controlsRow = new HBox(8, playPauseButton, prevButton, nextButton, resetButton);
        controlsRow.setAlignment(Pos.CENTER_LEFT);

        Label hintLabel = new Label(localizationManager.get("kanji.stroke.hint"));
        hintLabel.getStyleClass().add("muted-label");
        hintLabel.setWrapText(true);

        VBox rightColumn = new VBox(10, stepLabel, controlsRow, hintLabel, unavailableLabel);
        rightColumn.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(rightColumn, Priority.ALWAYS);

        HBox bodyRow = new HBox(16, canvasPane, rightColumn);
        bodyRow.setAlignment(Pos.CENTER_LEFT);

        getChildren().addAll(headingLabel, bodyRow);

        setStrokePaths(List.of());
    }

    /**
     * Nạp danh sách đường dẫn SVG thứ tự nét viết cho chữ Hán hiện tại.
     * Mặc định hiển thị đầy đủ tất cả các nét kèm số thứ tự để người học quan sát ngay lập tức.
     *
     * @param paths danh sách chuỗi đường dẫn SVG theo đúng thứ tự nét viết (có thể rỗng hoặc null)
     */
    public void setStrokePaths(List<String> paths) {
        stopAnimation();
        this.strokePaths = paths == null ? List.of() : List.copyOf(paths);
        watermarkGroup.getChildren().clear();
        strokesGroup.getChildren().clear();
        numbersGroup.getChildren().clear();
        activeStrokeNodes.clear();
        numberBadges.clear();

        if (this.strokePaths.isEmpty()) {
            visibleStrokeCount = 0;
            canvasPane.setVisible(false);
            canvasPane.setManaged(false);
            stepLabel.setVisible(false);
            stepLabel.setManaged(false);
            controlsRow.setVisible(false);
            controlsRow.setManaged(false);
            unavailableLabel.setVisible(true);
            unavailableLabel.setManaged(true);
            return;
        }

        canvasPane.setVisible(true);
        canvasPane.setManaged(true);
        stepLabel.setVisible(true);
        stepLabel.setManaged(true);
        controlsRow.setVisible(true);
        controlsRow.setManaged(true);
        unavailableLabel.setVisible(false);
        unavailableLabel.setManaged(false);

        for (int i = 0; i < this.strokePaths.size(); i++) {
            String pathData = this.strokePaths.get(i);
            SVGPath watermarkPath = createScaledSvgPath(pathData);
            watermarkPath.getStyleClass().add("kanji-stroke-watermark");
            watermarkGroup.getChildren().add(watermarkPath);

            SVGPath strokePath = createScaledSvgPath(pathData);
            strokePath.getStyleClass().add("kanji-stroke-completed");
            strokesGroup.getChildren().add(strokePath);
            activeStrokeNodes.add(strokePath);

            StackPane badge = createNumberBadge(i + 1, pathData);
            numbersGroup.getChildren().add(badge);
            numberBadges.add(badge);
        }

        visibleStrokeCount = this.strokePaths.size();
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
     * Đặt lại trạng thái về nét đầu tiên (nét 1) để người dùng tự bấm từng bước hoặc phát lại.
     */
    public void reset() {
        if (strokePaths.isEmpty()) {
            return;
        }
        stopAnimation();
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
     * Trả về nhãn hiển thị chỉ số nét hiện tại (phục vụ kiểm thử tự động).
     *
     * @return nhãn chỉ số nét
     */
    public Label getStepLabel() {
        return stepLabel;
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
            StackPane badge = numberBadges.get(i);
            boolean visible = i < visibleStrokeCount;
            boolean isCurrent = i == visibleStrokeCount - 1;

            strokeNode.setVisible(visible);
            strokeNode.getStyleClass().removeAll("kanji-stroke-completed", "kanji-stroke-active");
            strokeNode.getStyleClass().add(isCurrent ? "kanji-stroke-active" : "kanji-stroke-completed");
            if (!playing || !isCurrent) {
                strokeNode.getStrokeDashArray().clear();
                strokeNode.setStrokeDashOffset(0.0);
            }

            badge.setVisible(visible);
            badge.getStyleClass().removeAll("kanji-stroke-number-badge-active");
            if (isCurrent) {
                badge.getStyleClass().add("kanji-stroke-number-badge-active");
            }
        }
        if (total > 0) {
            stepLabel.setText(localizationManager.get("kanji.stroke.step", visibleStrokeCount, total));
        }
        refreshControlsState();
    }

    private void refreshControlsState() {
        int total = strokePaths.size();
        playPauseButton.setText(localizationManager.get(
                playing ? "kanji.stroke.pause" : "kanji.stroke.play"));
        playPauseButton.setDisable(total == 0);
        prevButton.setDisable(total == 0 || visibleStrokeCount <= 1);
        nextButton.setDisable(total == 0 || visibleStrokeCount >= total);
        resetButton.setDisable(total == 0);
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

    private static StackPane createNumberBadge(int strokeNumber, String pathData) {
        double[] start = extractStartPoint(pathData);
        double cx = clamp(CANVAS_PADDING + start[0] * DRAW_SCALE, 10.0, CANVAS_SIZE - 10.0);
        double cy = clamp(CANVAS_PADDING + start[1] * DRAW_SCALE, 10.0, CANVAS_SIZE - 10.0);

        Circle circle = new Circle(7.5);
        circle.getStyleClass().add("kanji-stroke-number-circle");

        Label numLabel = new Label(String.valueOf(strokeNumber));
        numLabel.getStyleClass().add("kanji-stroke-number-text");

        StackPane badge = new StackPane(circle, numLabel);
        badge.getStyleClass().add("kanji-stroke-number-badge");
        badge.setMouseTransparent(true);
        badge.setLayoutX(cx - 7.5);
        badge.setLayoutY(cy - 7.5);
        return badge;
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
