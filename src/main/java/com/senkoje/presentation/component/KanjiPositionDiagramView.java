package com.senkoje.presentation.component;

import com.senkoje.domain.model.RadicalPosition;
import java.util.EnumMap;
import java.util.Map;
import java.util.function.Consumer;
import javafx.geometry.Pos;
import javafx.geometry.VPos;
import javafx.scene.Cursor;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;

/**
 * Thành phần sơ đồ giải phẫu 7 vị trí ghép chữ Kanji tương tác (Hen, Tsukuri, Kanmuri, Ashi, Tare, Nyo, Kamae).
 * Vẽ lưới chữ thập nét đứt, tô sáng vùng vị trí đang chọn bằng sắc hồng anh đào kèm ký tự bộ thủ,
 * đồng thời cung cấp 7 sơ đồ thu nhỏ có thể nhấp để chuyển lọc tức thì.
 */
public class KanjiPositionDiagramView extends VBox {

    private static final double MAIN_SIZE = 188.0;
    private static final double MINI_SIZE = 34.0;

    private static final RadicalPosition[] CLASSIC_POSITIONS = {
            RadicalPosition.HEN,
            RadicalPosition.TSUKURI,
            RadicalPosition.KANMURI,
            RadicalPosition.ASHI,
            RadicalPosition.TARE,
            RadicalPosition.NYO,
            RadicalPosition.KAMAE
    };

    private final Canvas mainCanvas;
    private final HBox miniSelectorRow;
    private final Map<RadicalPosition, VBox> miniButtons = new EnumMap<>(RadicalPosition.class);
    private final Map<RadicalPosition, Canvas> miniCanvases = new EnumMap<>(RadicalPosition.class);

    private RadicalPosition activePosition = RadicalPosition.HEN;
    private String activeGlyph = "氵";
    private boolean lightTheme;
    private Consumer<RadicalPosition> onPositionSelected;

    /**
     * Khởi tạo sơ đồ giải phẫu 7 vị trí cùng thanh 7 biểu đồ thu nhỏ tương tác ở phía dưới.
     */
    public KanjiPositionDiagramView() {
        getStyleClass().add("kanji-position-diagram");
        setAlignment(Pos.CENTER);
        setSpacing(14.0);

        this.mainCanvas = new Canvas(MAIN_SIZE, MAIN_SIZE);
        this.miniSelectorRow = new HBox(6.0);
        this.miniSelectorRow.setAlignment(Pos.CENTER);
        this.miniSelectorRow.getStyleClass().add("radical-mini-diagram-row");

        for (RadicalPosition position : CLASSIC_POSITIONS) {
            Canvas miniCanvas = new Canvas(MINI_SIZE, MINI_SIZE);
            miniCanvases.put(position, miniCanvas);

            Label nameLabel = new Label(position.getJapaneseName());
            nameLabel.getStyleClass().add("radical-mini-diagram-label");

            VBox item = new VBox(4.0, miniCanvas, nameLabel);
            item.setId("miniDiagram_" + position.name());
            item.setAlignment(Pos.CENTER);
            item.setCursor(Cursor.HAND);
            item.getStyleClass().add("radical-mini-diagram-item");
            item.setOnMouseClicked(event -> {
                if (onPositionSelected != null) {
                    onPositionSelected.accept(position);
                }
            });

            miniButtons.put(position, item);
            miniSelectorRow.getChildren().add(item);
        }

        getChildren().addAll(mainCanvas, miniSelectorRow);
        redrawAll();
    }

    /**
     * Đăng ký hàm lắng nghe khi người dùng nhấp vào một trong 7 sơ đồ thu nhỏ.
     *
     * @param listener hàm xử lý vị trí được chọn
     */
    public void setOnPositionSelected(Consumer<RadicalPosition> listener) {
        this.onPositionSelected = listener;
    }

    /**
     * Cập nhật vị trí ghép chữ và ký tự bộ thủ đang hiển thị trên sơ đồ chính.
     *
     * @param position vị trí giải phẫu cần tô sáng (nếu null hoặc STANDALONE sẽ hiển thị trung tâm)
     * @param glyph ký tự bộ thủ (hoặc biến thể) cần vẽ bên trong vùng tô sáng
     */
    public void updateDiagram(RadicalPosition position, String glyph) {
        this.activePosition = position == null ? RadicalPosition.STANDALONE : position;
        this.activeGlyph = (glyph == null || glyph.isBlank()) ? "" : glyph.trim();
        redrawAll();
    }

    /**
     * Cập nhật chế độ màu Sáng/Tối để bảng màu lưới và vùng tô sáng hài hòa với chủ đề hiện hành.
     *
     * @param lightTheme true nếu đang bật Chế độ sáng
     */
    public void setLightTheme(boolean lightTheme) {
        if (this.lightTheme != lightTheme) {
            this.lightTheme = lightTheme;
            redrawAll();
        }
    }

    /**
     * Trả về vị trí đang được tô sáng trên sơ đồ.
     *
     * @return vị trí giải phẫu hiện tại
     */
    public RadicalPosition getActivePosition() {
        return activePosition;
    }

    /**
     * Trả về ký tự bộ thủ đang hiển thị trên sơ đồ.
     *
     * @return ký tự bộ thủ hiện tại
     */
    public String getActiveGlyph() {
        return activeGlyph;
    }

    private void redrawAll() {
        drawMainDiagram();
        for (RadicalPosition position : CLASSIC_POSITIONS) {
            boolean selected = position == activePosition;
            VBox item = miniButtons.get(position);
            if (item != null) {
                item.getStyleClass().remove("radical-mini-diagram-item-active");
                if (selected) {
                    item.getStyleClass().add("radical-mini-diagram-item-active");
                }
            }
            drawMiniDiagram(miniCanvases.get(position), position, selected);
        }
    }

    private void drawMainDiagram() {
        GraphicsContext gc = mainCanvas.getGraphicsContext2D();
        gc.clearRect(0, 0, MAIN_SIZE, MAIN_SIZE);

        double pad = 8.0;
        double box = MAIN_SIZE - pad * 2.0;

        // Nền khung Kanji chính
        gc.setFill(lightTheme ? Color.web("#FAF6FD") : Color.web("#141120"));
        gc.fillRoundRect(pad, pad, box, box, 12.0, 12.0);

        // Đường lưới chữ thập và đường chéo nét đứt hỗ trợ định vị
        gc.save();
        gc.setStroke(lightTheme ? Color.rgb(139, 127, 166, 0.28) : Color.rgb(255, 255, 255, 0.13));
        gc.setLineWidth(1.0);
        gc.setLineDashes(4.0, 4.0);
        double mid = pad + box / 2.0;
        gc.strokeLine(mid, pad + 2, mid, pad + box - 2);
        gc.strokeLine(pad + 2, mid, pad + box - 2, mid);
        gc.strokeLine(pad + 6, pad + 6, pad + box - 6, pad + box - 6);
        gc.strokeLine(pad + box - 6, pad + 6, pad + 6, pad + box - 6);
        gc.restore();

        // Viền ngoài của khung ô Kanji
        gc.setStroke(lightTheme ? Color.web("#D6C6E4") : Color.rgb(255, 255, 255, 0.18));
        gc.setLineWidth(1.4);
        gc.strokeRoundRect(pad, pad, box, box, 12.0, 12.0);

        // Tô sáng vùng giải phẫu theo vị trí đang chọn
        Color highlightFill = lightTheme ? Color.rgb(236, 72, 153, 0.20) : Color.rgb(255, 107, 157, 0.28);
        Color highlightStroke = lightTheme ? Color.web("#DB2777") : Color.web("#FF6B9D");
        drawPositionZone(gc, activePosition, pad, box, highlightFill, highlightStroke, 2.0, 8.0);

        // Vẽ ký tự bộ thủ chính giữa vùng được tô sáng bằng phông Noto Sans JP
        if (!activeGlyph.isEmpty()) {
            double[] glyphAnchor = computeGlyphAnchor(activePosition, pad, box);
            double fontSize = computeGlyphFontSize(activePosition);
            gc.setFill(lightTheme ? Color.web("#1E1630") : Color.web("#FFF5FA"));
            gc.setFont(Font.font("Noto Sans JP", FontWeight.BOLD, fontSize));
            gc.setTextAlign(TextAlignment.CENTER);
            gc.setTextBaseline(VPos.CENTER);
            gc.fillText(activeGlyph, glyphAnchor[0], glyphAnchor[1]);
        }
    }

    private void drawMiniDiagram(Canvas canvas, RadicalPosition position, boolean selected) {
        if (canvas == null) {
            return;
        }
        GraphicsContext gc = canvas.getGraphicsContext2D();
        gc.clearRect(0, 0, MINI_SIZE, MINI_SIZE);

        double pad = 3.0;
        double box = MINI_SIZE - pad * 2.0;

        gc.setFill(lightTheme
                ? (selected ? Color.web("#FFF1F6") : Color.web("#F5EFFA"))
                : (selected ? Color.web("#2B1C34") : Color.web("#1B1729")));
        gc.fillRoundRect(pad, pad, box, box, 5.0, 5.0);

        gc.setStroke(selected
                ? (lightTheme ? Color.web("#DB2777") : Color.web("#FF6B9D"))
                : (lightTheme ? Color.web("#D6C6E4") : Color.rgb(255, 255, 255, 0.16)));
        gc.setLineWidth(selected ? 1.5 : 1.0);
        gc.strokeRoundRect(pad, pad, box, box, 5.0, 5.0);

        Color fill = selected
                ? (lightTheme ? Color.rgb(236, 72, 153, 0.34) : Color.rgb(255, 107, 157, 0.42))
                : (lightTheme ? Color.rgb(219, 39, 119, 0.18) : Color.rgb(255, 107, 157, 0.22));
        Color stroke = selected
                ? (lightTheme ? Color.web("#DB2777") : Color.web("#FF88B1"))
                : (lightTheme ? Color.rgb(219, 39, 119, 0.45) : Color.rgb(255, 107, 157, 0.55));
        drawPositionZone(gc, position, pad + 2.0, box - 4.0, fill, stroke, 1.0, 3.0);
    }

    /**
     * Vẽ biểu tượng thu nhỏ minh họa vị trí ghép chữ Kanji lên một Canvas kích thước tùy ý
     * (tái sử dụng trong thẻ tiêu đề bộ thủ mà không cần cột sơ đồ cồng kềnh).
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
        drawPositionZoneStatic(gc, effective, pad + 1.5, box - 3.0, fill, stroke, 0.9, 2.5, lightTheme);
    }

    private void drawPositionZone(
            GraphicsContext gc,
            RadicalPosition position,
            double pad,
            double box,
            Color fill,
            Color stroke,
            double lineWidth,
            double radius
    ) {
        drawPositionZoneStatic(gc, position, pad, box, fill, stroke, lineWidth, radius, lightTheme);
    }

    private static void drawPositionZoneStatic(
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

    private double[] computeGlyphAnchor(RadicalPosition position, double pad, double box) {
        return switch (position) {
            case HEN -> new double[]{pad + box * 0.18, pad + box * 0.50};
            case TSUKURI -> new double[]{pad + box * 0.82, pad + box * 0.50};
            case KANMURI -> new double[]{pad + box * 0.50, pad + box * 0.19};
            case ASHI -> new double[]{pad + box * 0.50, pad + box * 0.81};
            case TARE -> new double[]{pad + box * 0.25, pad + box * 0.25};
            case NYO -> new double[]{pad + box * 0.25, pad + box * 0.78};
            case KAMAE, STANDALONE -> new double[]{pad + box * 0.50, pad + box * 0.50};
        };
    }

    private double computeGlyphFontSize(RadicalPosition position) {
        return switch (position) {
            case HEN, TSUKURI, KANMURI, ASHI -> 42.0;
            case TARE, NYO -> 38.0;
            case KAMAE, STANDALONE -> 56.0;
        };
    }
}
