package com.senkoje.presentation.component;

import com.senkoje.presentation.i18n.LocalizationManager;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Group;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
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
 * hỗ trợ nền giấy trắng độ tương phản cao, lưới chữ thập 4 góc phần tư, lớp nét mờ gợi ý bật/tắt được,
 * lưu lịch sử từng nét viết tự do để hoàn tác (Undo) hoặc tẩy toàn bộ (Clear).
 */
public class KanjiPracticeCanvas extends VBox {

    public static final double CANVAS_SIZE = KanjiStrokeOrderView.CANVAS_SIZE;
    private static final double KANJIVG_VIEWBOX = 109.0;
    private static final double CANVAS_PADDING = 12.0;
    private static final double DRAW_SCALE = (CANVAS_SIZE - 2.0 * CANVAS_PADDING) / KANJIVG_VIEWBOX;
    private static final double PEN_STROKE_WIDTH = 4.5;

    private final Label titleLabel;
    private final Pane canvasPane;
    private final Group traceWatermarkGroup;
    private final Group inkLayer;
    private final CheckBox traceGuideCheckBox;
    private final Button undoButton;
    private final Button clearButton;

    private final List<Path> userStrokes = new ArrayList<>();
    private Path currentStroke;
    private boolean currentStrokeDragged;

    /**
     * Khởi tạo bảng trắng luyện viết tay chữ Hán song ngữ Việt/Anh.
     *
     * @param localizationManager trình quản lý đa ngôn ngữ
     */
    public KanjiPracticeCanvas(LocalizationManager localizationManager) {
        Objects.requireNonNull(localizationManager, "localizationManager must not be null");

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

        inkLayer = new Group();
        inkLayer.setMouseTransparent(true);

        canvasPane.getChildren().addAll(verticalGuide, horizontalGuide, traceWatermarkGroup, inkLayer);
        installMouseDrawingHandlers();

        traceGuideCheckBox = new CheckBox();
        localizationManager.bind(traceGuideCheckBox, "kanji.practice.traceGuide");
        traceGuideCheckBox.setSelected(true);
        traceGuideCheckBox.getStyleClass().add("kanji-practice-trace-toggle");
        traceGuideCheckBox.selectedProperty().addListener((obs, oldVal, newVal) ->
                traceWatermarkGroup.setVisible(Boolean.TRUE.equals(newVal)));

        HBox traceGuideRow = new HBox(traceGuideCheckBox);
        traceGuideRow.setAlignment(Pos.CENTER_LEFT);
        traceGuideRow.setMinHeight(36.0);
        traceGuideRow.setPrefHeight(36.0);
        traceGuideRow.setMaxHeight(36.0);

        undoButton = new Button();
        localizationManager.bind(undoButton, "kanji.practice.undo");
        undoButton.getStyleClass().add("secondary-button");
        undoButton.setOnAction(event -> undoLastStroke());

        clearButton = new Button();
        localizationManager.bind(clearButton, "kanji.practice.clear");
        clearButton.getStyleClass().add("secondary-button");
        clearButton.setOnAction(event -> clear());

        HBox actionButtons = new HBox(8, undoButton, clearButton);
        actionButtons.setAlignment(Pos.CENTER_LEFT);
        actionButtons.setMinHeight(34.0);
        actionButtons.setPrefHeight(34.0);
        actionButtons.setMaxHeight(34.0);

        getChildren().addAll(titleLabel, canvasPane, traceGuideRow, actionButtons);
        refreshButtonStates();
    }

    /**
     * Cập nhật lớp nét mờ gợi ý theo chữ Hán hiện tại và xóa sạch các nét viết cũ trên bảng.
     *
     * @param strokePaths danh sách đường dẫn SVG KanjiVG của chữ Hán
     */
    public void setGuideStrokePaths(List<String> strokePaths) {
        clear();
        traceWatermarkGroup.getChildren().clear();
        if (strokePaths == null || strokePaths.isEmpty()) {
            traceGuideCheckBox.setDisable(true);
            traceWatermarkGroup.setVisible(false);
            return;
        }
        traceGuideCheckBox.setDisable(false);
        for (String pathData : strokePaths) {
            SVGPath guidePath = new SVGPath();
            guidePath.setContent(pathData);
            guidePath.setFill(Color.TRANSPARENT);
            guidePath.setStrokeWidth(3.4);
            guidePath.setStrokeLineCap(StrokeLineCap.ROUND);
            guidePath.setStrokeLineJoin(StrokeLineJoin.ROUND);
            guidePath.getStyleClass().add("kanji-practice-watermark");
            guidePath.getTransforms().addAll(
                    new Translate(CANVAS_PADDING, CANVAS_PADDING),
                    new Scale(DRAW_SCALE, DRAW_SCALE)
            );
            traceWatermarkGroup.getChildren().add(guidePath);
        }
        traceWatermarkGroup.setVisible(traceGuideCheckBox.isSelected());
    }

    /**
     * Hoàn tác nét viết gần nhất của người dùng khỏi bảng luyện viết.
     */
    public void undoLastStroke() {
        if (userStrokes.isEmpty()) {
            return;
        }
        Path removed = userStrokes.remove(userStrokes.size() - 1);
        inkLayer.getChildren().remove(removed);
        currentStroke = null;
        refreshButtonStates();
    }

    /**
     * Tẩy sạch toàn bộ các nét viết tay của người dùng trên bảng trắng.
     */
    public void clear() {
        userStrokes.clear();
        inkLayer.getChildren().clear();
        currentStroke = null;
        refreshButtonStates();
    }

    /**
     * Thêm một nét viết tự do theo chuỗi tọa độ (x0, y0, x1, y1, ...) phục vụ kiểm thử và mô phỏng vẽ.
     *
     * @param xyPairs mảng cặp tọa độ chẵn [x0, y0, x1, y1, ...] trong hệ tọa độ 180x180
     */
    public void addStroke(double... xyPairs) {
        if (xyPairs == null || xyPairs.length < 2) {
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
     * Trả về danh sách bất biến lịch sử các nét người dùng đã vẽ.
     *
     * @return danh sách nét đã vẽ
     */
    public List<Path> getUserStrokes() {
        return Collections.unmodifiableList(userStrokes);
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
     * Trả về bề mặt bảng vẽ (phục vụ kiểm thử sự kiện chuột).
     *
     * @return Pane bảng vẽ
     */
    public Pane getCanvasPane() {
        return canvasPane;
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

    private void installMouseDrawingHandlers() {
        canvasPane.setOnMousePressed(event -> {
            if (!event.isPrimaryButtonDown()) {
                return;
            }
            double x = clamp(event.getX());
            double y = clamp(event.getY());
            currentStroke = createInkPath(x, y);
            currentStrokeDragged = false;
            userStrokes.add(currentStroke);
            inkLayer.getChildren().add(currentStroke);
            refreshButtonStates();
        });

        canvasPane.setOnMouseDragged(event -> {
            if (currentStroke == null) {
                return;
            }
            currentStrokeDragged = true;
            currentStroke.getElements().add(new LineTo(clamp(event.getX()), clamp(event.getY())));
        });

        canvasPane.setOnMouseReleased(event -> {
            if (currentStroke != null && !currentStrokeDragged) {
                double x = clamp(event.getX());
                double y = clamp(event.getY());
                currentStroke.getElements().add(new LineTo(clamp(x + 0.1), clamp(y + 0.1)));
            }
            currentStroke = null;
        });
    }

    private static Path createInkPath(double startX, double startY) {
        Path path = new Path(new MoveTo(startX, startY));
        path.setFill(Color.TRANSPARENT);
        path.setStrokeWidth(PEN_STROKE_WIDTH);
        path.setStrokeLineCap(StrokeLineCap.ROUND);
        path.setStrokeLineJoin(StrokeLineJoin.ROUND);
        path.getStyleClass().add("kanji-practice-ink");
        return path;
    }

    private void refreshButtonStates() {
        boolean empty = userStrokes.isEmpty();
        undoButton.setDisable(empty);
        clearButton.setDisable(empty);
    }

    private static double clamp(double coordinate) {
        return Math.max(0.0, Math.min(CANVAS_SIZE, coordinate));
    }
}
