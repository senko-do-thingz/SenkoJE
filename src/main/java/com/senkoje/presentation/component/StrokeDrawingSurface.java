package com.senkoje.presentation.component;

import com.senkoje.domain.kanji.StrokeMatchEvaluator.StrokePoint;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import javafx.scene.Cursor;
import javafx.scene.Group;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.shape.Line;
import javafx.scene.shape.LineTo;
import javafx.scene.shape.MoveTo;
import javafx.scene.shape.Path;
import javafx.scene.shape.Rectangle;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.shape.StrokeLineJoin;

/**
 * Bề mặt bảng vẽ tay chữ Hán dùng chung giữa {@link KanjiPracticeCanvas} và {@link HandwritingInputPane}.
 * Quản lý tập trung toàn bộ sự kiện chuột vẽ nét, giới hạn tọa độ trong khung, đường lưới chữ thập,
 * quy đổi hai chiều sang không gian chuẩn hóa 109x109 của KanjiVG và lịch sử nét vẽ để tránh trùng lặp mã nguồn.
 */
final class StrokeDrawingSurface extends Pane {

    static final double KANJIVG_VIEWBOX = 109.0;

    private final double canvasSize;
    private final double padding;
    private final double drawScale;
    private final Group underlayGroup;
    private final Group inkLayer;
    private final Group overlayGroup;

    private final List<DrawnStroke> drawnStrokes = new ArrayList<>();
    private final List<Path> inkPaths = new ArrayList<>();

    private Path currentStroke;
    private List<StrokePoint> currentStrokePoints;
    private boolean currentStrokeDragged;
    private double penStrokeWidth;
    private boolean retainStrokeOnRelease = true;

    private BooleanSupplier strokeStartAllowed = () -> true;
    private Runnable onStrokeStarted;
    private Consumer<List<StrokePoint>> onStrokeCompleted;
    private Runnable onStrokesChanged;

    /**
     * Khởi tạo bề mặt bảng vẽ vuông với lưới chữ thập 4 góc phần tư và lớp mực thích ứng chủ đề Sáng/Tối.
     *
     * @param canvasSize kích thước cạnh khung vẽ (pixel)
     * @param padding khoảng lề bên trong khi ánh xạ không gian 109x109 của KanjiVG
     * @param initialStrokeWidth độ dày nét bút ban đầu (pixel)
     */
    StrokeDrawingSurface(double canvasSize, double padding, double initialStrokeWidth) {
        this.canvasSize = canvasSize;
        this.padding = padding;
        this.drawScale = (canvasSize - 2.0 * padding) / KANJIVG_VIEWBOX;
        this.penStrokeWidth = initialStrokeWidth;

        setMinSize(canvasSize, canvasSize);
        setPrefSize(canvasSize, canvasSize);
        setMaxSize(canvasSize, canvasSize);
        getStyleClass().add("kanji-practice-canvas");
        setCursor(Cursor.CROSSHAIR);
        setFocusTraversable(true);

        Rectangle clipRect = new Rectangle(canvasSize, canvasSize);
        clipRect.setArcWidth(18.0);
        clipRect.setArcHeight(18.0);
        setClip(clipRect);

        Line verticalGuide = new Line(canvasSize / 2.0, 0, canvasSize / 2.0, canvasSize);
        verticalGuide.getStyleClass().add("kanji-practice-guide");
        verticalGuide.getStrokeDashArray().setAll(4.0, 4.0);
        verticalGuide.setMouseTransparent(true);

        Line horizontalGuide = new Line(0, canvasSize / 2.0, canvasSize, canvasSize / 2.0);
        horizontalGuide.getStyleClass().add("kanji-practice-guide");
        horizontalGuide.getStrokeDashArray().setAll(4.0, 4.0);
        horizontalGuide.setMouseTransparent(true);

        underlayGroup = new Group();
        underlayGroup.setMouseTransparent(true);

        inkLayer = new Group();
        inkLayer.setMouseTransparent(true);

        overlayGroup = new Group();
        overlayGroup.setMouseTransparent(true);

        getChildren().addAll(verticalGuide, horizontalGuide, underlayGroup, inkLayer, overlayGroup);
        installMouseDrawingHandlers();
    }

    /**
     * Nhóm lớp nền nằm dưới lớp mực (dùng cho nét mờ gợi ý và tiến độ chế độ Theo nét).
     */
    Group getUnderlayGroup() {
        return underlayGroup;
    }

    /**
     * Nhóm lớp phủ nằm trên lớp mực (dùng cho chấm đỏ bắt đầu nét ở chế độ Theo nét).
     */
    Group getOverlayGroup() {
        return overlayGroup;
    }

    double getCanvasSize() {
        return canvasSize;
    }

    double getPenStrokeWidth() {
        return penStrokeWidth;
    }

    void setPenStrokeWidth(double penStrokeWidth) {
        this.penStrokeWidth = penStrokeWidth;
    }

    void setRetainStrokeOnRelease(boolean retainStrokeOnRelease) {
        this.retainStrokeOnRelease = retainStrokeOnRelease;
    }

    void setStrokeStartAllowed(BooleanSupplier strokeStartAllowed) {
        this.strokeStartAllowed = strokeStartAllowed == null ? () -> true : strokeStartAllowed;
    }

    void setOnStrokeStarted(Runnable onStrokeStarted) {
        this.onStrokeStarted = onStrokeStarted;
    }

    void setOnStrokeCompleted(Consumer<List<StrokePoint>> onStrokeCompleted) {
        this.onStrokeCompleted = onStrokeCompleted;
    }

    void setOnStrokesChanged(Runnable onStrokesChanged) {
        this.onStrokesChanged = onStrokesChanged;
    }

    /**
     * Trả về danh sách bất biến các đối tượng Path nét vẽ hiện đang lưu trên bảng.
     */
    List<Path> getInkPaths() {
        return Collections.unmodifiableList(inkPaths);
    }

    /**
     * Trả về bản chụp bất biến toàn bộ các nét đã vẽ dưới dạng tọa độ chuẩn hóa 109x109 của KanjiVG.
     */
    List<List<StrokePoint>> getNormalizedStrokes() {
        List<List<StrokePoint>> snapshot = new ArrayList<>(drawnStrokes.size());
        for (DrawnStroke stroke : drawnStrokes) {
            snapshot.add(List.copyOf(stroke.points()));
        }
        return List.copyOf(snapshot);
    }

    int getStrokeCount() {
        return drawnStrokes.size();
    }

    boolean isEmpty() {
        return drawnStrokes.isEmpty();
    }

    /**
     * Thêm một nét vẽ theo mảng cặp tọa độ [x0, y0, x1, y1, ...] trong hệ tọa độ của bảng vẽ.
     *
     * @param xyPairs mảng cặp tọa độ chẵn trong khung bảng vẽ
     */
    void addStroke(double... xyPairs) {
        if (xyPairs == null || xyPairs.length < 2) {
            return;
        }
        List<StrokePoint> normalized = new ArrayList<>(xyPairs.length / 2);
        for (int i = 0; i + 1 < xyPairs.length; i += 2) {
            normalized.add(toNormalizedPoint(clamp(xyPairs[i]), clamp(xyPairs[i + 1])));
        }
        if (!retainStrokeOnRelease) {
            notifyStrokeCompleted(List.copyOf(normalized));
            return;
        }

        double startX = clamp(xyPairs[0]);
        double startY = clamp(xyPairs[1]);
        Path strokePath = createInkPath(startX, startY);
        if (xyPairs.length == 2) {
            strokePath.getElements().add(new LineTo(clamp(startX + 0.1), clamp(startY + 0.1)));
        } else {
            for (int i = 2; i + 1 < xyPairs.length; i += 2) {
                strokePath.getElements().add(new LineTo(clamp(xyPairs[i]), clamp(xyPairs[i + 1])));
            }
        }
        commitRetainedStroke(strokePath, normalized);
    }

    /**
     * Thêm một nét vẽ từ chuỗi tọa độ chuẩn hóa 109x109 của KanjiVG và hiển thị tương ứng trên bảng vẽ.
     *
     * @param normalizedPoints danh sách điểm trong không gian 109x109
     */
    void addNormalizedStroke(List<StrokePoint> normalizedPoints) {
        if (normalizedPoints == null || normalizedPoints.isEmpty()) {
            return;
        }
        double[] xyPairs = new double[normalizedPoints.size() * 2];
        for (int i = 0; i < normalizedPoints.size(); i++) {
            StrokePoint point = normalizedPoints.get(i);
            xyPairs[i * 2] = fromNormalizedCoordinate(point.x());
            xyPairs[i * 2 + 1] = fromNormalizedCoordinate(point.y());
        }
        addStroke(xyPairs);
    }

    /**
     * Hoàn tác nét vẽ gần nhất trên bề mặt bảng vẽ.
     *
     * @return {@code true} nếu đã xóa được một nét
     */
    boolean undoLastStroke() {
        if (drawnStrokes.isEmpty()) {
            return false;
        }
        DrawnStroke removed = drawnStrokes.remove(drawnStrokes.size() - 1);
        inkPaths.remove(inkPaths.size() - 1);
        inkLayer.getChildren().remove(removed.path());
        currentStroke = null;
        currentStrokePoints = null;
        notifyStrokesChanged();
        return true;
    }

    /**
     * Xóa sạch toàn bộ nét mực đang có trên bề mặt bảng vẽ.
     */
    void clearStrokes() {
        drawnStrokes.clear();
        inkPaths.clear();
        inkLayer.getChildren().clear();
        currentStroke = null;
        currentStrokePoints = null;
        currentStrokeDragged = false;
        notifyStrokesChanged();
    }

    /**
     * Quy đổi tọa độ từ hệ KanjiVG (109x109) sang tọa độ pixel trên bề mặt bảng vẽ hiện tại.
     */
    double fromNormalizedCoordinate(double kanjiCoordinate) {
        return padding + kanjiCoordinate * drawScale;
    }

    /**
     * Quy đổi tọa độ từ bề mặt bảng vẽ sang điểm chuẩn hóa 109x109 của KanjiVG.
     */
    StrokePoint toNormalizedPoint(double canvasX, double canvasY) {
        return new StrokePoint(
                (canvasX - padding) / drawScale,
                (canvasY - padding) / drawScale
        );
    }

    private void installMouseDrawingHandlers() {
        setOnMousePressed(event -> {
            if (!event.isPrimaryButtonDown() || !strokeStartAllowed.getAsBoolean()) {
                return;
            }
            requestFocus();
            double x = clamp(event.getX());
            double y = clamp(event.getY());
            currentStroke = createInkPath(x, y);
            currentStrokeDragged = false;
            currentStrokePoints = new ArrayList<>();
            currentStrokePoints.add(toNormalizedPoint(x, y));

            if (retainStrokeOnRelease) {
                drawnStrokes.add(new DrawnStroke(currentStroke, currentStrokePoints));
                inkPaths.add(currentStroke);
            }
            inkLayer.getChildren().add(currentStroke);
            if (onStrokeStarted != null) {
                onStrokeStarted.run();
            }
        });

        setOnMouseDragged(event -> {
            if (currentStroke == null) {
                return;
            }
            double x = clamp(event.getX());
            double y = clamp(event.getY());
            currentStrokeDragged = true;
            currentStroke.getElements().add(new LineTo(x, y));
            currentStrokePoints.add(toNormalizedPoint(x, y));
        });

        setOnMouseReleased(event -> {
            if (currentStroke == null) {
                return;
            }
            if (!currentStrokeDragged) {
                double x = clamp(event.getX());
                double y = clamp(event.getY());
                currentStroke.getElements().add(new LineTo(clamp(x + 0.1), clamp(y + 0.1)));
            }
            List<StrokePoint> completedPoints = List.copyOf(currentStrokePoints);
            if (!retainStrokeOnRelease) {
                inkLayer.getChildren().remove(currentStroke);
            }
            currentStroke = null;
            currentStrokePoints = null;
            notifyStrokeCompleted(completedPoints);
            if (retainStrokeOnRelease) {
                notifyStrokesChanged();
            }
        });
    }

    private void commitRetainedStroke(Path strokePath, List<StrokePoint> normalizedPoints) {
        List<StrokePoint> copy = new ArrayList<>(normalizedPoints);
        drawnStrokes.add(new DrawnStroke(strokePath, copy));
        inkPaths.add(strokePath);
        inkLayer.getChildren().add(strokePath);
        notifyStrokeCompleted(List.copyOf(copy));
        notifyStrokesChanged();
    }

    private Path createInkPath(double startX, double startY) {
        Path path = new Path(new MoveTo(startX, startY));
        path.setFill(Color.TRANSPARENT);
        path.setStrokeWidth(penStrokeWidth);
        path.setStrokeLineCap(StrokeLineCap.ROUND);
        path.setStrokeLineJoin(StrokeLineJoin.ROUND);
        path.getStyleClass().add("kanji-practice-ink");
        return path;
    }

    private void notifyStrokeCompleted(List<StrokePoint> completedPoints) {
        if (onStrokeCompleted != null) {
            onStrokeCompleted.accept(completedPoints);
        }
    }

    private void notifyStrokesChanged() {
        if (onStrokesChanged != null) {
            onStrokesChanged.run();
        }
    }

    private double clamp(double coordinate) {
        return Math.max(0.0, Math.min(canvasSize, coordinate));
    }

    private record DrawnStroke(Path path, List<StrokePoint> points) {
    }
}
