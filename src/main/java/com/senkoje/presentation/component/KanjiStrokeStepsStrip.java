package com.senkoje.presentation.component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.IntConsumer;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Group;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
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

/**
 * Dải khung bước viết chữ Hán kiểu Jisho.org có thể cuộn ngang:
 * mỗi khung vuông 84x84 biểu diễn bước thứ k (1..N) với các nét 1..k-1 màu nhạt,
 * nét thứ k nổi bật kèm chấm đỏ tại điểm bắt đầu để người học thấy rõ hướng viết.
 */
public class KanjiStrokeStepsStrip extends VBox {

    public static final double FRAME_SIZE = 84.0;
    private static final double KANJIVG_VIEWBOX = 109.0;
    private static final double FRAME_PADDING = 8.0;
    private static final double FRAME_SCALE = (FRAME_SIZE - 2.0 * FRAME_PADDING) / KANJIVG_VIEWBOX;
    private static final double RED_DOT_RADIUS = 3.2;

    private final ScrollPane scrollPane;
    private final HBox framesRow;
    private final List<Pane> frameContainers = new ArrayList<>();
    private IntConsumer onStepSelected;
    private int activeStep = -1;

    /**
     * Khởi tạo dải bước viết chữ Hán cuộn ngang.
     */
    public KanjiStrokeStepsStrip() {
        getStyleClass().add("kanji-steps-strip");
        setSpacing(4);

        framesRow = new HBox(8);
        framesRow.setAlignment(Pos.CENTER_LEFT);
        framesRow.setPadding(new Insets(4, 2, 10, 2));

        scrollPane = new ScrollPane(framesRow);
        scrollPane.setVbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        scrollPane.setFitToHeight(true);
        scrollPane.setMinHeight(FRAME_SIZE + 30.0);
        scrollPane.setPrefHeight(FRAME_SIZE + 30.0);
        scrollPane.getStyleClass().add("kanji-steps-scroll");

        getChildren().add(scrollPane);
    }

    /**
     * Thiết lập hàm gọi lại khi người dùng nhấp vào một khung bước viết k (1-based).
     *
     * @param onStepSelected hàm nhận số bước được chọn (1..N)
     */
    public void setOnStepSelected(IntConsumer onStepSelected) {
        this.onStepSelected = onStepSelected;
    }

    /**
     * Dựng lại danh sách N khung bước viết từ tập đường dẫn SVG KanjiVG theo đúng thứ tự nét.
     *
     * @param strokePaths danh sách đường dẫn SVG theo thứ tự nét
     */
    public void setStrokePaths(List<String> strokePaths) {
        framesRow.getChildren().clear();
        frameContainers.clear();
        activeStep = -1;

        if (strokePaths == null || strokePaths.isEmpty()) {
            return;
        }

        int total = strokePaths.size();
        for (int stepIndex = 0; stepIndex < total; stepIndex++) {
            int stepNumber = stepIndex + 1;
            Pane frameCard = createStepFrame(strokePaths, stepIndex, stepNumber);
            frameContainers.add(frameCard);
            framesRow.getChildren().add(frameCard);
        }
        scrollPane.setHvalue(0.0);
    }

    /**
     * Đánh dấu nổi bật khung bước đang được chọn trên trình phát chính.
     *
     * @param stepNumber số bước hiện tại (1..N)
     */
    public void setActiveStep(int stepNumber) {
        this.activeStep = stepNumber;
        for (int i = 0; i < frameContainers.size(); i++) {
            Pane frame = frameContainers.get(i);
            frame.getStyleClass().remove("kanji-step-frame-active");
            if (i + 1 == stepNumber) {
                frame.getStyleClass().add("kanji-step-frame-active");
            }
        }
    }

    /**
     * Trả về số lượng khung bước viết hiện có.
     *
     * @return tổng số khung bước viết
     */
    public int getFrameCount() {
        return frameContainers.size();
    }

    /**
     * Trả về danh sách bất biến các khung bước viết (phục vụ kiểm thử tự động).
     *
     * @return danh sách các khung bước
     */
    public List<Pane> getFrames() {
        return Collections.unmodifiableList(frameContainers);
    }

    /**
     * Trả về ScrollPane cuộn ngang của dải bước viết (phục vụ kiểm thử tự động).
     *
     * @return ScrollPane cuộn ngang
     */
    public ScrollPane getScrollPane() {
        return scrollPane;
    }

    private Pane createStepFrame(List<String> allStrokes, int stepIndex, int stepNumber) {
        Pane canvas = new Pane();
        canvas.setMinSize(FRAME_SIZE, FRAME_SIZE);
        canvas.setPrefSize(FRAME_SIZE, FRAME_SIZE);
        canvas.setMaxSize(FRAME_SIZE, FRAME_SIZE);
        canvas.getStyleClass().add("kanji-step-frame-canvas");

        // Lưới chữ thập 4 góc phần tư nét đứt giống Jisho.org
        Line vGuide = new Line(FRAME_SIZE / 2.0, 0, FRAME_SIZE / 2.0, FRAME_SIZE);
        vGuide.getStyleClass().add("kanji-stroke-guide");
        vGuide.getStrokeDashArray().setAll(3.0, 3.0);

        Line hGuide = new Line(0, FRAME_SIZE / 2.0, FRAME_SIZE, FRAME_SIZE / 2.0);
        hGuide.getStyleClass().add("kanji-stroke-guide");
        hGuide.getStrokeDashArray().setAll(3.0, 3.0);

        Group strokesGroup = new Group();
        for (int i = 0; i <= stepIndex; i++) {
            SVGPath svg = createMiniSvgPath(allStrokes.get(i));
            svg.getStyleClass().add(i == stepIndex ? "kanji-step-stroke-current" : "kanji-step-stroke-prior");
            strokesGroup.getChildren().add(svg);
        }

        // Chấm đỏ đặt đúng tại tọa độ điểm bắt đầu của nét thứ k
        double[] start = KanjiStrokeOrderView.extractStartPoint(allStrokes.get(stepIndex));
        double dotX = clamp(FRAME_PADDING + start[0] * FRAME_SCALE, 5.0, FRAME_SIZE - 5.0);
        double dotY = clamp(FRAME_PADDING + start[1] * FRAME_SCALE, 5.0, FRAME_SIZE - 5.0);

        Circle redStartDot = new Circle(dotX, dotY, RED_DOT_RADIUS);
        redStartDot.getStyleClass().add("kanji-stroke-start-dot");

        Label indexLabel = new Label(String.valueOf(stepNumber));
        indexLabel.getStyleClass().add("kanji-step-frame-number");
        indexLabel.setLayoutX(4);
        indexLabel.setLayoutY(2);

        canvas.getChildren().addAll(vGuide, hGuide, strokesGroup, redStartDot, indexLabel);

        StackPane frameWrapper = new StackPane(canvas);
        frameWrapper.getStyleClass().add("kanji-step-frame");
        frameWrapper.setOnMouseClicked(event -> {
            if (onStepSelected != null) {
                onStepSelected.accept(stepNumber);
            }
        });
        return frameWrapper;
    }

    private static SVGPath createMiniSvgPath(String pathData) {
        SVGPath svgPath = new SVGPath();
        svgPath.setContent(pathData);
        svgPath.setFill(Color.TRANSPARENT);
        svgPath.setStrokeWidth(4.0);
        svgPath.setStrokeLineCap(StrokeLineCap.ROUND);
        svgPath.setStrokeLineJoin(StrokeLineJoin.ROUND);
        svgPath.getTransforms().addAll(
                new Translate(FRAME_PADDING, FRAME_PADDING),
                new Scale(FRAME_SCALE, FRAME_SCALE)
        );
        return svgPath;
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
