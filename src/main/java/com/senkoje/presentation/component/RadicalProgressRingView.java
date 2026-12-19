package com.senkoje.presentation.component;

import javafx.geometry.Pos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Stop;
import javafx.scene.shape.ArcType;
import javafx.scene.shape.StrokeLineCap;

/**
 * Thành phần biểu đồ vòng tròn tiến độ học 214 bộ thủ vẽ bằng JavaFX Canvas sắc nét,
 * sử dụng dải màu chuyển sắc hoa anh đào (#FF5C93 -> #D968C8) và tự động thích ứng Chế độ tối/sáng.
 */
public class RadicalProgressRingView extends StackPane {

    private static final double RING_SIZE = 114.0;
    private static final double STROKE_WIDTH = 9.5;

    private final Canvas canvas;
    private final Label fractionLabel;
    private final Label percentLabel;

    private int masteredCount;
    private int totalCount = 214;
    private double progressRatio;
    private boolean lightTheme;

    /**
     * Khởi tạo vòng tròn tiến độ bộ thủ với nhãn tỷ lệ và phần trăm căn giữa.
     */
    public RadicalProgressRingView() {
        getStyleClass().add("radical-progress-ring");
        setAlignment(Pos.CENTER);
        setMinSize(RING_SIZE, RING_SIZE);
        setPrefSize(RING_SIZE, RING_SIZE);
        setMaxSize(RING_SIZE, RING_SIZE);

        this.canvas = new Canvas(RING_SIZE, RING_SIZE);
        this.fractionLabel = new Label("0 / 214");
        this.fractionLabel.getStyleClass().add("radical-ring-fraction");
        this.percentLabel = new Label("0%");
        this.percentLabel.getStyleClass().add("radical-ring-percent");

        VBox centerBox = new VBox(2.0, fractionLabel, percentLabel);
        centerBox.setAlignment(Pos.CENTER);
        centerBox.setMouseTransparent(true);

        getChildren().addAll(canvas, centerBox);
        redraw();
    }

    /**
     * Cập nhật số lượng bộ thủ đã thuộc, tổng số bộ thủ và văn bản phụ phần trăm.
     *
     * @param mastered số bộ thủ đã thuộc
     * @param total tổng số bộ thủ (214)
     * @param percentCaption chuỗi phần trăm đã bản địa hóa (ví dụ "19.6% đã thuộc")
     */
    public void updateProgress(int mastered, int total, String percentCaption) {
        this.masteredCount = Math.max(0, mastered);
        this.totalCount = Math.max(1, total);
        this.progressRatio = Math.max(0.0, Math.min(1.0, (double) this.masteredCount / (double) this.totalCount));
        fractionLabel.setText(this.masteredCount + " / " + this.totalCount);
        percentLabel.setText(percentCaption == null ? "" : percentCaption);
        redraw();
    }

    /**
     * Cập nhật chế độ màu Sáng/Tối để vẽ rãnh nền vòng tròn có độ tương phản chuẩn.
     *
     * @param lightTheme true nếu đang bật Chế độ sáng
     */
    public void setLightTheme(boolean lightTheme) {
        if (this.lightTheme != lightTheme) {
            this.lightTheme = lightTheme;
            redraw();
        }
    }

    private void redraw() {
        GraphicsContext gc = canvas.getGraphicsContext2D();
        gc.clearRect(0, 0, RING_SIZE, RING_SIZE);

        double pad = STROKE_WIDTH / 2.0 + 3.0;
        double diameter = RING_SIZE - pad * 2.0;

        // Vẽ rãnh vòng tròn nền
        gc.setStroke(lightTheme ? Color.rgb(214, 198, 228, 0.55) : Color.rgb(255, 255, 255, 0.10));
        gc.setLineWidth(STROKE_WIDTH);
        gc.setLineCap(StrokeLineCap.ROUND);
        gc.strokeOval(pad, pad, diameter, diameter);

        // Vẽ cung tiến độ chuyển sắc hồng hoa anh đào theo chiều kim đồng hồ từ đỉnh 12 giờ
        if (progressRatio > 0.001) {
            LinearGradient gradient = lightTheme
                    ? new LinearGradient(0, 0, 1, 1, true, CycleMethod.NO_CYCLE,
                            new Stop(0.0, Color.web("#EC4899")),
                            new Stop(1.0, Color.web("#A855F7")))
                    : new LinearGradient(0, 0, 1, 1, true, CycleMethod.NO_CYCLE,
                            new Stop(0.0, Color.web("#FF5C93")),
                            new Stop(1.0, Color.web("#D968C8")));
            gc.setStroke(gradient);
            gc.setLineWidth(STROKE_WIDTH);
            gc.setLineCap(StrokeLineCap.ROUND);
            double sweep = -360.0 * progressRatio;
            gc.strokeArc(pad, pad, diameter, diameter, 90.0, sweep, ArcType.OPEN);
        }
    }
}
