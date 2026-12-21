package com.senkoje.presentation.component;

import com.senkoje.domain.model.RadicalPosition;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

/**
 * Tiện ích gọn nhẹ vẽ huy hiệu thu nhỏ minh họa vị trí ghép chữ Kanji lên Canvas.
 */
public final class RadicalPositionBadgeHelper {

    private RadicalPositionBadgeHelper() {
    }

    /**
     * Vẽ biểu tượng thu nhỏ minh họa vị trí ghép chữ Kanji lên một Canvas kích thước tùy ý.
     *
     * @param canvas khung Canvas cần vẽ
     * @param position vị trí giải phẫu cần tô sáng
     * @param lightTheme true nếu đang bật Chế độ sáng
     */
    public static void drawCompactPositionBadge(Canvas canvas, RadicalPosition position, boolean lightTheme) {
        if (canvas == null) {
            return;
        }
        double size = Math.min(canvas.getWidth(), canvas.getHeight());
        if (size <= 0.0) {
            return;
        }
        RadicalPosition effective = position == null ? RadicalPosition.STANDALONE : position;
        GraphicsContext gc = canvas.getGraphicsContext2D();
        gc.clearRect(0, 0, canvas.getWidth(), canvas.getHeight());

        double pad = 2.0;
        double box = size - pad * 2.0;

        gc.setFill(lightTheme ? Color.web("#FFF1F6") : Color.web("#261B34"));
        gc.fillRoundRect(pad, pad, box, box, 4.0, 4.0);

        gc.setStroke(lightTheme ? Color.web("#EC4899") : Color.web("#FF6B9D"));
        gc.setLineWidth(1.2);
        gc.strokeRoundRect(pad, pad, box, box, 4.0, 4.0);

        Color fill = lightTheme ? Color.rgb(236, 72, 153, 0.36) : Color.rgb(255, 107, 157, 0.45);
        Color stroke = lightTheme ? Color.web("#DB2777") : Color.web("#FF88B1");
        drawPositionZone(gc, effective, pad + 1.5, box - 3.0, fill, stroke, 0.9, 2.5, lightTheme);
    }

    private static void drawPositionZone(
            GraphicsContext gc,
            RadicalPosition position,
            double pad,
            double box,
            Color fill,
            Color stroke,
            double lineWidth,
            double radius,
            boolean lightTheme
    ) {
        gc.setFill(fill);
        gc.setStroke(stroke);
        gc.setLineWidth(lineWidth);

        switch (position) {
            case HEN -> {
                double w = box * 0.36;
                gc.fillRoundRect(pad, pad, w, box, radius, radius);
                gc.strokeRoundRect(pad, pad, w, box, radius, radius);
            }
            case TSUKURI -> {
                double w = box * 0.36;
                double x = pad + box - w;
                gc.fillRoundRect(x, pad, w, box, radius, radius);
                gc.strokeRoundRect(x, pad, w, box, radius, radius);
            }
            case KANMURI -> {
                double h = box * 0.36;
                gc.fillRoundRect(pad, pad, box, h, radius, radius);
                gc.strokeRoundRect(pad, pad, box, h, radius, radius);
            }
            case ASHI -> {
                double h = box * 0.36;
                double y = pad + box - h;
                gc.fillRoundRect(pad, y, box, h, radius, radius);
                gc.strokeRoundRect(pad, y, box, h, radius, radius);
            }
            case TARE -> {
                // Hình chữ L ngược bao phía trên và bên trái
                double band = box * 0.32;
                double[] xs = {pad, pad + box, pad + box, pad + band, pad + band, pad};
                double[] ys = {pad, pad, pad + band, pad + band, pad + box, pad + box};
                gc.fillPolygon(xs, ys, 6);
                gc.strokePolygon(xs, ys, 6);
            }
            case NYO -> {
                // Hình chữ L bao bên trái và dưới đáy
                double band = box * 0.32;
                double[] xs = {pad, pad + band, pad + band, pad + box, pad + box, pad};
                double[] ys = {pad, pad, pad + box - band, pad + box - band, pad + box, pad + box};
                gc.fillPolygon(xs, ys, 6);
                gc.strokePolygon(xs, ys, 6);
            }
            case KAMAE -> {
                // Khung bao quanh bên ngoài, để trống ô lõi ở giữa
                double band = box * 0.22;
                gc.fillRoundRect(pad, pad, box, box, radius, radius);
                gc.strokeRoundRect(pad, pad, box, box, radius, radius);
                gc.setFill(lightTheme ? Color.web("#FAF6FD") : Color.web("#141120"));
                gc.fillRoundRect(pad + band, pad + band, box - band * 2.0, box - band * 2.0, radius * 0.6, radius * 0.6);
                gc.strokeRoundRect(pad + band, pad + band, box - band * 2.0, box - band * 2.0, radius * 0.6, radius * 0.6);
            }
            case STANDALONE -> {
                double inset = box * 0.14;
                gc.fillRoundRect(pad + inset, pad + inset, box - inset * 2.0, box - inset * 2.0, radius, radius);
                gc.strokeRoundRect(pad + inset, pad + inset, box - inset * 2.0, box - inset * 2.0, radius, radius);
            }
        }
    }
}
