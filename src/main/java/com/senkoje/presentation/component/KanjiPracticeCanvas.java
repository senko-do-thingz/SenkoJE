package com.senkoje.presentation.component;

import com.senkoje.domain.kanji.StrokeMatchEvaluator;
import com.senkoje.domain.kanji.StrokeMatchEvaluator.FeedbackReason;
import com.senkoje.domain.kanji.StrokeMatchEvaluator.StrokeEvaluationResult;
import com.senkoje.domain.kanji.StrokeMatchEvaluator.StrokePoint;
import com.senkoje.presentation.i18n.LocalizationManager;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.WeakChangeListener;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Group;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Line;
import javafx.scene.shape.LineTo;
import javafx.scene.shape.MoveTo;
import javafx.scene.shape.Path;
import javafx.scene.shape.Rectangle;
import javafx.scene.shape.SVGPath;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.shape.StrokeLineJoin;
import javafx.scene.transform.Scale;
import javafx.scene.transform.Translate;

/**
 * Bảng trắng luyện viết tay chữ Hán tương tác (180x180) nằm cạnh trình xem thứ tự nét:
 * hỗ trợ hai chế độ Tự do (Freehand) và Theo nét có chấm điểm hình học (Guided Trace),
 * lưới chữ thập 4 góc phần tư, lớp nét mờ gợi ý, bộ đếm số nét trực tiếp,
 * nút Bỏ qua nét để tránh kẹt khi vẽ bằng chuột, hoàn tác (Undo) và tẩy toàn bộ (Clear).
 */
public class KanjiPracticeCanvas extends VBox {

    /**
     * Chế độ hoạt động của bảng luyện viết tay.
     */
    public enum PracticeMode {
        FREEHAND,
        GUIDED
    }

    public static final double CANVAS_SIZE = KanjiStrokeOrderView.CANVAS_SIZE;
    private static final double KANJIVG_VIEWBOX = 109.0;
    private static final double CANVAS_PADDING = 12.0;
    private static final double DRAW_SCALE = (CANVAS_SIZE - 2.0 * CANVAS_PADDING) / KANJIVG_VIEWBOX;
    private static final double GUIDED_START_DOT_RADIUS = 4.2;

    private final LocalizationManager localizationManager;
    private final Label titleLabel;
    private final Pane canvasPane;
    private final Group traceWatermarkGroup;
    private final Group guidedCompletedLayer;
    private final Group guidedTargetLayer;
    private final Group inkLayer;
    private final Circle guidedStartDot;
    private final CheckBox traceGuideCheckBox;
    private final Label strokeCountLabel;
    private final Button undoButton;
    private final Button clearButton;
    private final ToggleButton freehandModeButton;
    private final ToggleButton guidedModeButton;
    private final Button skipStrokeButton;
    private final Label feedbackLabel;
    private final VBox guidedAuxBox;

    private List<String> guideStrokePaths = List.of();
    private final List<Path> userStrokes = new ArrayList<>();
    private final List<StrokePoint> currentStrokeNormalizedPoints = new ArrayList<>();
    private Path currentStroke;
    private boolean currentStrokeDragged;

    private PracticeMode mode = PracticeMode.FREEHAND;
    private int guidedCompletedCount;
    private StrokeEvaluationResult lastEvaluationResult;
    private double currentPenStrokeWidth = 4.5;

    // Giữ tham chiếu mạnh để gắn WeakChangeListener cho sự kiện đổi ngôn ngữ trực tiếp
    private final ChangeListener<Locale> localeChangeListener =
            (obs, oldLocale, newLocale) -> refreshLocalizedDynamicText();

    /**
     * Khởi tạo bảng trắng luyện viết tay chữ Hán song ngữ Việt/Anh.
     *
     * @param localizationManager trình quản lý đa ngôn ngữ
     */
    public KanjiPracticeCanvas(LocalizationManager localizationManager) {
        this.localizationManager = Objects.requireNonNull(
                localizationManager, "localizationManager must not be null");

        setSpacing(8);
        setAlignment(Pos.TOP_LEFT);
        getStyleClass().add("kanji-practice-panel");

        titleLabel = new Label();
        localizationManager.bind(titleLabel, "kanji.practice.title");
        titleLabel.getStyleClass().add("kanji-stroke-step-label");
        titleLabel.setMinHeight(20.0);
        titleLabel.setPrefHeight(20.0);
        titleLabel.setMaxHeight(20.0);
        titleLabel.setAlignment(Pos.CENTER_LEFT);

        // Bề mặt bảng trắng 180x180 cắt gọn nghiêm ngặt trong khung viền
        canvasPane = new Pane();
        canvasPane.setMinSize(CANVAS_SIZE, CANVAS_SIZE);
        canvasPane.setPrefSize(CANVAS_SIZE, CANVAS_SIZE);
        canvasPane.setMaxSize(CANVAS_SIZE, CANVAS_SIZE);
        canvasPane.getStyleClass().add("kanji-practice-canvas");
        canvasPane.setCursor(Cursor.CROSSHAIR);

        Rectangle clipRect = new Rectangle(CANVAS_SIZE, CANVAS_SIZE);
        clipRect.setArcWidth(18.0);
        clipRect.setArcHeight(18.0);
        canvasPane.setClip(clipRect);

        Line verticalGuide = new Line(CANVAS_SIZE / 2.0, 0, CANVAS_SIZE / 2.0, CANVAS_SIZE);
        verticalGuide.getStyleClass().add("kanji-practice-guide");
        verticalGuide.getStrokeDashArray().setAll(4.0, 4.0);
        verticalGuide.setMouseTransparent(true);

        Line horizontalGuide = new Line(0, CANVAS_SIZE / 2.0, CANVAS_SIZE, CANVAS_SIZE / 2.0);
        horizontalGuide.getStyleClass().add("kanji-practice-guide");
        horizontalGuide.getStrokeDashArray().setAll(4.0, 4.0);
        horizontalGuide.setMouseTransparent(true);

        traceWatermarkGroup = new Group();
        traceWatermarkGroup.setMouseTransparent(true);

        guidedCompletedLayer = new Group();
        guidedCompletedLayer.setMouseTransparent(true);

        guidedTargetLayer = new Group();
        guidedTargetLayer.setMouseTransparent(true);

        inkLayer = new Group();
        inkLayer.setMouseTransparent(true);

        guidedStartDot = new Circle(GUIDED_START_DOT_RADIUS);
        guidedStartDot.getStyleClass().add("kanji-stroke-start-dot");
        guidedStartDot.setMouseTransparent(true);
        guidedStartDot.setVisible(false);

        canvasPane.getChildren().addAll(
                verticalGuide,
                horizontalGuide,
                traceWatermarkGroup,
                guidedCompletedLayer,
                guidedTargetLayer,
                inkLayer,
                guidedStartDot
        );
        installMouseDrawingHandlers();

        traceGuideCheckBox = new CheckBox();
        localizationManager.bind(traceGuideCheckBox, "kanji.practice.traceGuide");
        traceGuideCheckBox.setSelected(true);
        traceGuideCheckBox.setMinWidth(Region.USE_PREF_SIZE);
        traceGuideCheckBox.getStyleClass().add("kanji-practice-trace-toggle");
        traceGuideCheckBox.selectedProperty().addListener((obs, oldVal, newVal) ->
                traceWatermarkGroup.setVisible(Boolean.TRUE.equals(newVal) && !guideStrokePaths.isEmpty()));

        strokeCountLabel = new Label();
        strokeCountLabel.setMinWidth(Region.USE_PREF_SIZE);
        strokeCountLabel.getStyleClass().add("kanji-practice-stroke-counter");

        HBox traceGuideRow = new HBox(6, traceGuideCheckBox, strokeCountLabel);
        traceGuideRow.setAlignment(Pos.CENTER_LEFT);
        traceGuideRow.setMinHeight(36.0);
        traceGuideRow.setPrefHeight(36.0);
        traceGuideRow.setMaxHeight(36.0);

        undoButton = new Button();
        localizationManager.bind(undoButton, "kanji.practice.undo");
        undoButton.setMinWidth(Region.USE_PREF_SIZE);
        undoButton.getStyleClass().add("secondary-button");
        undoButton.setOnAction(event -> undoLastStroke());

        clearButton = new Button();
        localizationManager.bind(clearButton, "kanji.practice.clear");
        clearButton.setMinWidth(Region.USE_PREF_SIZE);
        clearButton.getStyleClass().add("secondary-button");
        clearButton.setOnAction(event -> clear());

        HBox actionButtons = new HBox(8, undoButton, clearButton);
        actionButtons.setAlignment(Pos.CENTER_LEFT);
        actionButtons.setMinHeight(34.0);
        actionButtons.setPrefHeight(34.0);
        actionButtons.setMaxHeight(34.0);

        // Hàng 3: công tắc chọn chế độ Tự do (mặc định) và Theo nét có kiểm tra thứ tự
        ToggleGroup modeToggleGroup = new ToggleGroup();
        freehandModeButton = new ToggleButton();
        localizationManager.bind(freehandModeButton, "kanji.practice.mode.freehand");
        freehandModeButton.setMinWidth(Region.USE_PREF_SIZE);
        freehandModeButton.getStyleClass().addAll("secondary-button", "kanji-compact-toggle");
        freehandModeButton.setToggleGroup(modeToggleGroup);
        freehandModeButton.setSelected(true);
        freehandModeButton.setOnAction(event -> {
            if (!freehandModeButton.isSelected()) {
                freehandModeButton.setSelected(true);
                return;
            }
            setMode(PracticeMode.FREEHAND);
        });

        guidedModeButton = new ToggleButton();
        localizationManager.bind(guidedModeButton, "kanji.practice.mode.guided");
        guidedModeButton.setMinWidth(Region.USE_PREF_SIZE);
        guidedModeButton.getStyleClass().addAll("secondary-button", "kanji-compact-toggle");
        guidedModeButton.setToggleGroup(modeToggleGroup);
        guidedModeButton.setDisable(true);
        guidedModeButton.setOnAction(event -> {
            if (!guidedModeButton.isSelected()) {
                guidedModeButton.setSelected(true);
                return;
            }
            setMode(PracticeMode.GUIDED);
        });

        HBox modeRow = new HBox(6, freehandModeButton, guidedModeButton);
        modeRow.setAlignment(Pos.CENTER_LEFT);
        modeRow.setMinHeight(32.0);
        modeRow.setPrefHeight(32.0);
        modeRow.setMaxHeight(32.0);

        // Khối phụ trợ chỉ hiện ở chế độ Theo nét: nút Bỏ qua nét + dòng gợi ý ngắn gọn
        skipStrokeButton = new Button();
        localizationManager.bind(skipStrokeButton, "kanji.practice.skipStroke");
        skipStrokeButton.getStyleClass().addAll("secondary-button", "kanji-compact-toggle");
        skipStrokeButton.setOnAction(event -> skipCurrentStroke());

        feedbackLabel = new Label();
        feedbackLabel.getStyleClass().add("kanji-practice-feedback-label");
        feedbackLabel.setWrapText(true);
        feedbackLabel.setMaxWidth(196.0);

        guidedAuxBox = new VBox(4, skipStrokeButton, feedbackLabel);
        guidedAuxBox.setAlignment(Pos.TOP_LEFT);
        guidedAuxBox.setVisible(false);
        guidedAuxBox.setManaged(false);

        getChildren().addAll(titleLabel, canvasPane, traceGuideRow, actionButtons, modeRow, guidedAuxBox);

        localizationManager.localeProperty().addListener(new WeakChangeListener<>(localeChangeListener));

        refreshButtonStates();
        refreshLocalizedDynamicText();
    }

    /**
     * Cập nhật lớp nét mờ gợi ý theo chữ Hán hiện tại và xóa sạch các nét viết cũ trên bảng.
     *
     * @param strokePaths danh sách đường dẫn SVG KanjiVG của chữ Hán
     */
    public void setGuideStrokePaths(List<String> strokePaths) {
        this.guideStrokePaths = strokePaths == null ? List.of() : List.copyOf(strokePaths);
        this.currentPenStrokeWidth = computeAdaptivePenWidth(this.guideStrokePaths.size());
        clear();
        traceWatermarkGroup.getChildren().clear();

        if (this.guideStrokePaths.isEmpty()) {
            traceGuideCheckBox.setDisable(true);
            traceWatermarkGroup.setVisible(false);
            guidedModeButton.setDisable(true);
            if (mode == PracticeMode.GUIDED) {
                setMode(PracticeMode.FREEHAND);
            }
            refreshLocalizedDynamicText();
            refreshButtonStates();
            return;
        }

        traceGuideCheckBox.setDisable(false);
        guidedModeButton.setDisable(false);
        double adaptiveGuideWidth = KanjiStrokeOrderView.computeAdaptiveStrokeWidth(this.guideStrokePaths.size());
        for (String pathData : this.guideStrokePaths) {
            SVGPath guidePath = createScaledSvgPath(pathData, adaptiveGuideWidth);
            guidePath.getStyleClass().add("kanji-practice-watermark");
            traceWatermarkGroup.getChildren().add(guidePath);
        }
        traceWatermarkGroup.setVisible(traceGuideCheckBox.isSelected());
        refreshGuidedVisuals();
        refreshLocalizedDynamicText();
        refreshButtonStates();
    }

    /**
     * Chuyển đổi giữa chế độ luyện viết Tự do (FREEHAND) và Theo nét có kiểm tra (GUIDED).
     *
     * @param newMode chế độ luyện viết mới
     */
    public void setMode(PracticeMode newMode) {
        PracticeMode resolved = newMode == null ? PracticeMode.FREEHAND : newMode;
        if (resolved == PracticeMode.GUIDED && guideStrokePaths.isEmpty()) {
            resolved = PracticeMode.FREEHAND;
        }
        this.mode = resolved;
        freehandModeButton.setSelected(resolved == PracticeMode.FREEHAND);
        guidedModeButton.setSelected(resolved == PracticeMode.GUIDED);

        boolean isGuided = resolved == PracticeMode.GUIDED;
        guidedAuxBox.setVisible(isGuided);
        guidedAuxBox.setManaged(isGuided);

        clear();
    }

    /**
     * Trả về chế độ luyện viết hiện tại.
     *
     * @return chế độ FREEHAND hoặc GUIDED
     */
    public PracticeMode getMode() {
        return mode;
    }

    /**
     * Bỏ qua nét mục tiêu hiện tại trong chế độ Theo nét để người dùng chuột không bao giờ bị kẹt.
     */
    public void skipCurrentStroke() {
        if (mode != PracticeMode.GUIDED || guidedCompletedCount >= guideStrokePaths.size()) {
            return;
        }
        guidedCompletedCount++;
        lastEvaluationResult = new StrokeEvaluationResult(true, FeedbackReason.MATCHED);
        refreshGuidedVisuals();
        refreshButtonStates();
        refreshLocalizedDynamicText();
    }

    /**
     * Hoàn tác nét viết gần nhất của người dùng (hoặc lùi lại 1 nét ở chế độ Theo nét).
     */
    public void undoLastStroke() {
        if (mode == PracticeMode.GUIDED) {
            if (guidedCompletedCount <= 0) {
                return;
            }
            guidedCompletedCount--;
            lastEvaluationResult = null;
            refreshGuidedVisuals();
            refreshButtonStates();
            refreshLocalizedDynamicText();
            return;
        }
        if (userStrokes.isEmpty()) {
            return;
        }
        Path removed = userStrokes.remove(userStrokes.size() - 1);
        inkLayer.getChildren().remove(removed);
        currentStroke = null;
        refreshButtonStates();
        refreshLocalizedDynamicText();
    }

    /**
     * Tẩy sạch toàn bộ các nét viết tay của người dùng và đặt lại tiến độ chế độ Theo nét về nét 1.
     */
    public void clear() {
        userStrokes.clear();
        inkLayer.getChildren().clear();
        currentStroke = null;
        currentStrokeNormalizedPoints.clear();
        guidedCompletedCount = 0;
        lastEvaluationResult = null;
        refreshGuidedVisuals();
        refreshButtonStates();
        refreshLocalizedDynamicText();
    }

    /**
     * Thêm một nét viết theo chuỗi tọa độ (x0, y0, x1, y1, ...) trong hệ tọa độ 180x180.
     * Ở chế độ Tự do, nét được lưu trực tiếp; ở chế độ Theo nét, nét được chấm điểm qua StrokeMatchEvaluator.
     *
     * @param xyPairs mảng cặp tọa độ chẵn [x0, y0, x1, y1, ...] trong hệ tọa độ 180x180
     */
    public void addStroke(double... xyPairs) {
        if (xyPairs == null || xyPairs.length < 2) {
            return;
        }
        if (mode == PracticeMode.GUIDED) {
            List<StrokePoint> normalized = new ArrayList<>();
            for (int i = 0; i + 1 < xyPairs.length; i += 2) {
                normalized.add(toKanjiVgPoint(clamp(xyPairs[i]), clamp(xyPairs[i + 1])));
            }
            evaluateGuidedStroke(normalized);
            return;
        }

        Path stroke = createInkPath(clamp(xyPairs[0]), clamp(xyPairs[1]));
        if (xyPairs.length == 2) {
            stroke.getElements().add(new LineTo(clamp(xyPairs[0] + 0.1), clamp(xyPairs[1] + 0.1)));
        } else {
            for (int i = 2; i + 1 < xyPairs.length; i += 2) {
                stroke.getElements().add(new LineTo(clamp(xyPairs[i]), clamp(xyPairs[i + 1])));
            }
        }
        userStrokes.add(stroke);
        inkLayer.getChildren().add(stroke);
        refreshButtonStates();
        refreshLocalizedDynamicText();
    }

    /**
     * Bật hoặc tắt lớp nét mờ gợi ý trên bảng luyện viết.
     *
     * @param enabled true để hiển thị nét mờ gợi ý
     */
    public void setTraceGuideEnabled(boolean enabled) {
        traceGuideCheckBox.setSelected(enabled);
    }

    /**
     * Kiểm tra lớp nét mờ gợi ý có đang hiển thị hay không.
     *
     * @return true nếu nét mờ gợi ý đang bật
     */
    public boolean isTraceGuideVisible() {
        return traceWatermarkGroup.isVisible();
    }

    /**
     * Trả về danh sách bất biến lịch sử các nét người dùng đã vẽ ở chế độ Tự do.
     *
     * @return danh sách nét đã vẽ
     */
    public List<Path> getUserStrokes() {
        return Collections.unmodifiableList(userStrokes);
    }

    /**
     * Trả về số nét đã hoàn thành (khóa hoặc bỏ qua) trong chế độ Theo nét.
     *
     * @return số nét đã hoàn thành
     */
    public int getGuidedCompletedCount() {
        return guidedCompletedCount;
    }

    /**
     * Trả về kết quả chấm điểm gần nhất ở chế độ Theo nét (có thể null nếu chưa vẽ nét nào).
     *
     * @return kết quả StrokeEvaluationResult gần nhất
     */
    public StrokeEvaluationResult getLastEvaluationResult() {
        return lastEvaluationResult;
    }

    /**
     * Trả về độ dày nét bút thích ứng hiện tại theo tổng số nét của chữ Hán.
     *
     * @return độ dày nét bút (px)
     */
    public double getCurrentPenStrokeWidth() {
        return currentPenStrokeWidth;
    }

    /**
     * Trả về nhãn tiêu đề của bảng luyện viết tay (phục vụ kiểm thử tự động).
     *
     * @return nhãn tiêu đề bảng luyện viết
     */
    public Label getTitleLabel() {
        return titleLabel;
    }

    /**
     * Trả về nhãn bộ đếm số nét hiện tại (phục vụ kiểm thử tự động).
     *
     * @return nhãn bộ đếm số nét
     */
    public Label getStrokeCountLabel() {
        return strokeCountLabel;
    }

    /**
     * Trả về nhãn phản hồi gợi ý trong chế độ Theo nét (phục vụ kiểm thử tự động).
     *
     * @return nhãn phản hồi
     */
    public Label getFeedbackLabel() {
        return feedbackLabel;
    }

    /**
     * Trả về bề mặt bảng vẽ (phục vụ kiểm thử sự kiện chuột).
     *
     * @return Pane bảng vẽ
     */
    public Pane getCanvasPane() {
        return canvasPane;
    }

    /**
     * Trả về chấm đỏ đánh dấu điểm bắt đầu của nét mục tiêu ở chế độ Theo nét.
     *
     * @return hình tròn chấm đỏ
     */
    public Circle getGuidedStartDot() {
        return guidedStartDot;
    }

    /**
     * Trả về hộp kiểm bật/tắt nét mờ gợi ý (phục vụ kiểm thử tự động).
     *
     * @return CheckBox nét mờ gợi ý
     */
    public CheckBox getTraceGuideCheckBox() {
        return traceGuideCheckBox;
    }

    /**
     * Trả về nút quay lại nét gần nhất (phục vụ kiểm thử tự động).
     *
     * @return nút Undo
     */
    public Button getUndoButton() {
        return undoButton;
    }

    /**
     * Trả về nút tẩy hết toàn bộ nét (phục vụ kiểm thử tự động).
     *
     * @return nút Clear
     */
    public Button getClearButton() {
        return clearButton;
    }

    /**
     * Trả về nút chọn chế độ Tự do (phục vụ kiểm thử tự động).
     *
     * @return ToggleButton Tự do
     */
    public ToggleButton getFreehandModeButton() {
        return freehandModeButton;
    }

    /**
     * Trả về nút chọn chế độ Theo nét (phục vụ kiểm thử tự động).
     *
     * @return ToggleButton Theo nét
     */
    public ToggleButton getGuidedModeButton() {
        return guidedModeButton;
    }

    /**
     * Trả về nút Bỏ qua nét trong chế độ Theo nét (phục vụ kiểm thử tự động).
     *
     * @return nút Bỏ qua nét
     */
    public Button getSkipStrokeButton() {
        return skipStrokeButton;
    }

    /**
     * Tính độ dày nét bút thích ứng theo tổng số nét để chữ nhiều nét (như 鬱, 難, 響) không bị dính mực.
     *
     * @param totalStrokes tổng số nét của chữ Hán
     * @return độ dày nét bút (px)
     */
    static double computeAdaptivePenWidth(int totalStrokes) {
        if (totalStrokes >= 19) {
            return 2.8;
        }
        if (totalStrokes >= 11) {
            return 3.6;
        }
        return 4.5;
    }

    /**
     * Quy đổi tọa độ từ hệ KanjiVG (109x109) sang tọa độ khung bảng vẽ (180x180).
     *
     * @param kanjiCoordinate tọa độ x hoặc y trong hệ 109x109
     * @return tọa độ tương ứng trên canvas 180x180
     */
    public static double fromKanjiVgCoordinate(double kanjiCoordinate) {
        return CANVAS_PADDING + kanjiCoordinate * DRAW_SCALE;
    }

    private void installMouseDrawingHandlers() {
        canvasPane.setOnMousePressed(event -> {
            if (!event.isPrimaryButtonDown()) {
                return;
            }
            if (mode == PracticeMode.GUIDED && guidedCompletedCount >= guideStrokePaths.size()) {
                return;
            }
            double x = clamp(event.getX());
            double y = clamp(event.getY());
            currentStroke = createInkPath(x, y);
            currentStrokeDragged = false;
            currentStrokeNormalizedPoints.clear();
            currentStrokeNormalizedPoints.add(toKanjiVgPoint(x, y));
            if (mode == PracticeMode.FREEHAND) {
                userStrokes.add(currentStroke);
            }
            inkLayer.getChildren().add(currentStroke);
            refreshButtonStates();
            refreshLocalizedDynamicText();
        });

        canvasPane.setOnMouseDragged(event -> {
            if (currentStroke == null) {
                return;
            }
            double x = clamp(event.getX());
            double y = clamp(event.getY());
            currentStrokeDragged = true;
            currentStroke.getElements().add(new LineTo(x, y));
            currentStrokeNormalizedPoints.add(toKanjiVgPoint(x, y));
        });

        canvasPane.setOnMouseReleased(event -> {
            if (currentStroke == null) {
                return;
            }
            if (!currentStrokeDragged) {
                double x = clamp(event.getX());
                double y = clamp(event.getY());
                currentStroke.getElements().add(new LineTo(clamp(x + 0.1), clamp(y + 0.1)));
            }
            if (mode == PracticeMode.GUIDED) {
                inkLayer.getChildren().remove(currentStroke);
                List<StrokePoint> snapshot = List.copyOf(currentStrokeNormalizedPoints);
                currentStroke = null;
                currentStrokeNormalizedPoints.clear();
                evaluateGuidedStroke(snapshot);
            } else {
                currentStroke = null;
                currentStrokeNormalizedPoints.clear();
            }
        });
    }

    private void evaluateGuidedStroke(List<StrokePoint> normalizedPoints) {
        if (guidedCompletedCount >= guideStrokePaths.size()) {
            return;
        }
        String expectedPath = guideStrokePaths.get(guidedCompletedCount);
        StrokeEvaluationResult result = StrokeMatchEvaluator.evaluate(expectedPath, normalizedPoints);
        lastEvaluationResult = result;
        if (result.accepted()) {
            guidedCompletedCount++;
        }
        refreshGuidedVisuals();
        refreshButtonStates();
        refreshLocalizedDynamicText();
    }

    private void refreshGuidedVisuals() {
        guidedCompletedLayer.getChildren().clear();
        guidedTargetLayer.getChildren().clear();

        if (mode != PracticeMode.GUIDED || guideStrokePaths.isEmpty()) {
            guidedStartDot.setVisible(false);
            return;
        }

        double adaptiveWidth = KanjiStrokeOrderView.computeAdaptiveStrokeWidth(guideStrokePaths.size());
        for (int i = 0; i < guidedCompletedCount && i < guideStrokePaths.size(); i++) {
            SVGPath completed = createScaledSvgPath(guideStrokePaths.get(i), adaptiveWidth);
            completed.getStyleClass().add("kanji-practice-guided-completed");
            guidedCompletedLayer.getChildren().add(completed);
        }

        if (guidedCompletedCount < guideStrokePaths.size()) {
            String targetPathData = guideStrokePaths.get(guidedCompletedCount);
            SVGPath target = createScaledSvgPath(targetPathData, adaptiveWidth + 0.6);
            target.getStyleClass().add("kanji-practice-guided-target");
            guidedTargetLayer.getChildren().add(target);

            double[] start = KanjiStrokeOrderView.extractStartPoint(targetPathData);
            guidedStartDot.setCenterX(clampRange(fromKanjiVgCoordinate(start[0]), 6.0, CANVAS_SIZE - 6.0));
            guidedStartDot.setCenterY(clampRange(fromKanjiVgCoordinate(start[1]), 6.0, CANVAS_SIZE - 6.0));
            guidedStartDot.setVisible(true);
        } else {
            guidedStartDot.setVisible(false);
        }
    }

    private void refreshLocalizedDynamicText() {
        int total = guideStrokePaths.size();
        int currentCount = (mode == PracticeMode.GUIDED) ? guidedCompletedCount : userStrokes.size();
        if (total > 0) {
            strokeCountLabel.setText(localizationManager.get("kanji.practice.strokeCount", currentCount, total));
        } else {
            strokeCountLabel.setText(localizationManager.get("kanji.practice.strokeCountFree", currentCount));
        }

        feedbackLabel.getStyleClass().removeAll("kanji-practice-feedback-hint", "kanji-practice-feedback-success");
        if (mode != PracticeMode.GUIDED || total == 0) {
            feedbackLabel.setText("");
            return;
        }

        if (guidedCompletedCount >= total) {
            feedbackLabel.setText(localizationManager.get("kanji.practice.guided.completed", total));
            feedbackLabel.getStyleClass().add("kanji-practice-feedback-success");
            return;
        }

        if (lastEvaluationResult != null && !lastEvaluationResult.accepted()) {
            feedbackLabel.getStyleClass().add("kanji-practice-feedback-hint");
            switch (lastEvaluationResult.reason()) {
                case WRONG_START -> feedbackLabel.setText(localizationManager.get("kanji.practice.guided.wrongStart"));
                case WRONG_DIRECTION ->
                        feedbackLabel.setText(localizationManager.get("kanji.practice.guided.wrongDirection"));
                case OFF_PATH, MATCHED ->
                        feedbackLabel.setText(localizationManager.get("kanji.practice.guided.offPath"));
            }
        } else {
            feedbackLabel.setText(localizationManager.get("kanji.practice.guided.ready", guidedCompletedCount + 1));
        }
    }

    private Path createInkPath(double startX, double startY) {
        Path path = new Path(new MoveTo(startX, startY));
        path.setFill(Color.TRANSPARENT);
        path.setStrokeWidth(currentPenStrokeWidth);
        path.setStrokeLineCap(StrokeLineCap.ROUND);
        path.setStrokeLineJoin(StrokeLineJoin.ROUND);
        path.getStyleClass().add("kanji-practice-ink");
        return path;
    }

    private static SVGPath createScaledSvgPath(String pathData, double strokeWidth) {
        SVGPath path = new SVGPath();
        path.setContent(pathData);
        path.setFill(Color.TRANSPARENT);
        path.setStrokeWidth(strokeWidth);
        path.setStrokeLineCap(StrokeLineCap.ROUND);
        path.setStrokeLineJoin(StrokeLineJoin.ROUND);
        path.getTransforms().addAll(
                new Translate(CANVAS_PADDING, CANVAS_PADDING),
                new Scale(DRAW_SCALE, DRAW_SCALE)
        );
        return path;
    }

    private void refreshButtonStates() {
        boolean empty = (mode == PracticeMode.GUIDED)
                ? guidedCompletedCount == 0
                : userStrokes.isEmpty();
        undoButton.setDisable(empty);
        clearButton.setDisable(empty);
        skipStrokeButton.setDisable(mode != PracticeMode.GUIDED || guidedCompletedCount >= guideStrokePaths.size());
    }

    private static StrokePoint toKanjiVgPoint(double canvasX, double canvasY) {
        return new StrokePoint(
                (canvasX - CANVAS_PADDING) / DRAW_SCALE,
                (canvasY - CANVAS_PADDING) / DRAW_SCALE
        );
    }

    private static double clamp(double coordinate) {
        return clampRange(coordinate, 0.0, CANVAS_SIZE);
    }

    private static double clampRange(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
