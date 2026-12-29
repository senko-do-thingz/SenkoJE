package com.senkoje.presentation.theme;

import java.util.Objects;
import javafx.geometry.Pos;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.SVGPath;

/**
 * Tiện ích tạo biểu tượng vector SVG sắc nét không phụ thuộc độ phân giải cho toàn bộ giao diện Hanami Studio.
 * Màu sắc biểu tượng tự động thích ứng theo chủ đề Sáng/Tối và trạng thái kích hoạt thông qua lớp CSS.
 */
public final class VectorIconHelper {

    /**
     * Danh mục các biểu tượng vector chuẩn 24x24 sử dụng trong ứng dụng.
     */
    public enum Icon {
        // Điều hướng thanh bên (11 mục)
        DASHBOARD("M3 3h7v7H3zM14 3h7v7h-7zM14 14h7v7h-7zM3 14h7v7H3z", false),
        STATISTICS("M4 20h16M7 20v-7M12 20V8M17 20v-11", false),
        DECKS("M12 2L2 7l10 5 10-5-10-5zM2 12l10 5 10-5M2 17l10 5 10-5", false),
        STUDY("M5 3l14 9-14 9V3z", false),
        READING("M2 4h7a4 4 0 0 1 3 1.4A4 4 0 0 1 15 4h7v15h-7a3 3 0 0 0-3 3 3 3 0 0 0-3-3H2V4zM12 5.4V22", false),
        DICTIONARY("M4 19.5A2.5 2.5 0 0 1 6.5 17H20M6.5 2H20v20H6.5A2.5 2.5 0 0 1 4 19.5v-15A2.5 2.5 0 0 1 6.5 2zM10 10a2.5 2.5 0 1 0 5 0 2.5 2.5 0 1 0-5 0M14.3 11.8L16 13.5", false),
        RADICALS("M4 4h6v6H4zM14 4h6v6h-6zM4 14h6v6H4zM14 14h6v6h-6zM10 7h4M7 10v4", false),
        LIBRARY("M19 21l-7-5-7 5V5a2 2 0 0 1 2-2h10a2 2 0 0 1 2 2z", false),
        CARD_BROWSER("M3 5h18v14H3zM3 10h18M9 10v9", false),
        IMPORT_EXPORT("M7 16V4m0 0L3 8m4-4l4 4M17 8v12m0 0l4-4m-4 4l-4-4", false),
        SETTINGS("M12 15a3 3 0 1 0 0-6 3 3 0 0 0 0 6zM19.4 15a1.65 1.65 0 0 0 .33 1.82l.06.06a2 2 0 1 1-2.83 2.83l-.06-.06a1.65 1.65 0 0 0-1.82-.33 1.65 1.65 0 0 0-1 1.51V21a2 2 0 1 1-4 0v-.09A1.65 1.65 0 0 0 9 19.4a1.65 1.65 0 0 0-1.82.33l-.06.06a2 2 0 1 1-2.83-2.83l.06-.06a1.65 1.65 0 0 0 .33-1.82 1.65 1.65 0 0 0-1.51-1H3a2 2 0 1 1 0-4h.09A1.65 1.65 0 0 0 4.6 9a1.65 1.65 0 0 0-.33-1.82l-.06-.06a2 2 0 1 1 2.83-2.83l.06.06a1.65 1.65 0 0 0 1.82.33H9a1.65 1.65 0 0 0 1-1.51V3a2 2 0 1 1 4 0v.09a1.65 1.65 0 0 0 1 1.51 1.65 1.65 0 0 0 1.82-.33l.06-.06a2 2 0 1 1 2.83 2.83l-.06.06a1.65 1.65 0 0 0-.33 1.82V9c.26.6.85 1 1.51 1H21a2 2 0 1 1 0 4h-.09a1.65 1.65 0 0 0-1.51 1z", false),

        // Nút thao tác và chỉ báo
        SEARCH("M11 19a8 8 0 1 0 0-16 8 8 0 0 0 0 16zM21 21l-4.35-4.35", false),
        GLOBE("M12 22a10 10 0 1 0 0-20 10 10 0 0 0 0 20zM2 12h20M12 2a15.3 15.3 0 0 1 4 10 15.3 15.3 0 0 1-4 10 15.3 15.3 0 0 1-4-10 15.3 15.3 0 0 1 4-10z", false),
        CLEAR("M18 6L6 18M6 6l12 12", false),
        SPEAKER("M11 5L6 9H2v6h4l5 4V5zM15.54 8.46a5 5 0 0 1 0 7.07M19.07 4.93a10 10 0 0 1 0 14.14", false),
        PLAY_SOLID("M7 4.5v15l12-7.5-12-7.5z", true),
        PLUS("M12 5v14M5 12h14", false),
        REFRESH("M23 4v6h-6M1 20v-6h6M3.51 9a9 9 0 0 1 14.85-3.36L23 10M1 14l4.64 4.36A9 9 0 0 0 20.49 15", false),
        EDIT("M11 4H4a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2v-7M18.5 2.5a2.12 2.12 0 0 1 3 3L12 15l-4 1 1-4 9.5-9.5z", false),
        TRASH("M3 6h18M8 6V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v2m3 0v14a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V6h14zM10 11v6M14 11v6", false),
        FILTER("M22 3H2l8 9.46V19l4 2v-8.54L22 3z", false),
        SUN("M12 17a5 5 0 1 0 0-10 5 5 0 0 0 0 10zM12 1v2M12 21v2M4.22 4.22l1.42 1.42M18.36 18.36l1.42 1.42M1 12h2M21 12h2M4.22 19.78l1.42-1.42M18.36 5.64l1.42-1.42", false),
        MOON("M21 12.79A9 9 0 1 1 11.21 3 7 7 0 0 0 21 12.79z", false),
        FOLDER("M22 19a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h5l2 3h9a2 2 0 0 1 2 2z", false),
        CHEVRON_LEFT("M15 18l-6-6 6-6", false),
        CHEVRON_RIGHT("M9 18l6-6-6-6", false),
        CARET_DOWN("M7 10l5 5 5-5z", true),
        PAUSE("M6 4h4v16H6zM14 4h4v16h-4z", false),
        EXIT("M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4M16 17l5-5-5-5M21 12H9", false),
        CHECK("M20 6L9 17l-5-5", false),
        DOWNLOAD("M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4M7 10l5 5 5-5M12 15V3", false),
        UPLOAD("M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4M17 8l-5-5-5 5M12 3v12", false),
        SPARKLES("M12 3l1.9 5.1L19 10l-5.1 1.9L12 17l-1.9-5.1L5 10l5.1-1.9L12 3z", false),
        CLOCK("M12 22a10 10 0 1 0 0-20 10 10 0 0 0 0 20zM12 6v6l4 2", false),
        FLAME("M12 2c.5 3.5-2 5.5-2 8.5a4 4 0 0 0 8 0c0-2.5-1.5-4.5-2.5-5.5-.2 1.5-1 2.5-2 2.5.5-2.5-.5-4.5-1.5-5.5zM8.5 11.5C7 13 6 14.8 6 16.5a6 6 0 0 0 12 0", false),
        GRADUATION("M22 10L12 5 2 10l10 5 10-5zM6 12v5c0 1.7 2.7 3 6 3s6-1.3 6-3v-5", false),
        COPY("M8 8h12v12H8zM4 16V4h12", false),
        EXTERNAL_LINK("M18 13v6a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2h6M15 3h6v6M10 14L21 3", false),
        SHUFFLE("M16 3h5v5M4 20L21 3M21 16v5h-5M15 15l6 6M4 4l5 5", false),
        STAR("M12 2l3.09 6.26L22 9.27l-5 4.87 1.18 6.88L12 17.77l-6.18 3.25L7 14.14 2 9.27l6.91-1.01L12 2z", false),
        STAR_SOLID("M12 2l3.09 6.26L22 9.27l-5 4.87 1.18 6.88L12 17.77l-6.18 3.25L7 14.14 2 9.27l6.91-1.01L12 2z", true),
        MORE_HORIZONTAL("M5 12m-1.6 0a1.6 1.6 0 1 0 3.2 0a1.6 1.6 0 1 0 -3.2 0M12 12m-1.6 0a1.6 1.6 0 1 0 3.2 0a1.6 1.6 0 1 0 -3.2 0M19 12m-1.6 0a1.6 1.6 0 1 0 3.2 0a1.6 1.6 0 1 0 -3.2 0", true),

        // Biểu tượng chủ đề 214 Bộ thủ Khang Hy và mũi tên điều hướng
        CATEGORY_NATURE("M18 10h-1.26A8 8 0 1 0 9 20h9a5 5 0 0 0 0-10z", false),
        CATEGORY_PEOPLE("M20 21v-2a4 4 0 0 0-4-4H8a4 4 0 0 0-4 4v2M12 11a4 4 0 1 0 0-8 4 4 0 0 0 0 8z", false),
        CATEGORY_ANIMALS("M12 21c-3.5 0-6-2.2-6-5.2 0-2 1.3-3.5 3-4.3 1-.5 2-.8 3-.8s2 .3 3 .8c1.7.8 3 2.3 3 4.3 0 3-2.5 5.2-6 5.2zM6.5 9.5a1.5 1.5 0 1 0 0-3 1.5 1.5 0 0 0 0 3zM17.5 9.5a1.5 1.5 0 1 0 0-3 1.5 1.5 0 0 0 0 3zM10 6.5a1.5 1.5 0 1 0 0-3 1.5 1.5 0 0 0 0 3zM14 6.5a1.5 1.5 0 1 0 0-3 1.5 1.5 0 0 0 0 3z", false),
        CATEGORY_PLANTS("M12 22V10M12 14c-4.5 0-7-2.8-7-7 4.2 0 7 2.5 7 7zM12 11c4.5 0 7-2.8 7-7-4.2 0-7 2.5-7 7z", false),
        CATEGORY_TOOLS("M3 10.5L12 3l9 7.5V20a1 1 0 0 1-1 1h-5v-6H9v6H4a1 1 0 0 1-1-1v-9.5z", false),
        CATEGORY_ACTION("M12 22a10 10 0 1 0 0-20 10 10 0 0 0 0 20zM16.24 7.76l-2.12 6.36-6.36 2.12 2.12-6.36 6.36-2.12z", false),
        ARROW_LEFT("M19 12H5M12 19l-7-7 7-7", false),
        ARROW_RIGHT("M5 12h14M12 5l7 7-7 7", false);

        private final String svgPath;
        private final boolean solid;

        Icon(String svgPath, boolean solid) {
            this.svgPath = svgPath;
            this.solid = solid;
        }

        public String getSvgPath() {
            return svgPath;
        }

        public boolean isSolid() {
            return solid;
        }
    }

    private VectorIconHelper() {
    }

    /**
     * Tạo nút hiển thị biểu tượng vector SVG kích thước tùy chỉnh, tự động căn giữa trong khung vuông.
     *
     * @param icon loại biểu tượng cần tạo
     * @param size kích thước hiển thị (pixel)
     * @param extraStyleClasses các lớp CSS bổ sung (ví dụ vector-icon-white, vector-icon-accent)
     * @return nút đồ họa JavaFX sẵn sàng gắn vào Button hoặc hộp chứa
     */
    public static Node createIcon(Icon icon, double size, String... extraStyleClasses) {
        Objects.requireNonNull(icon, "icon must not be null");
        double clampedSize = Math.max(10.0, size);

        SVGPath path = new SVGPath();
        path.setContent(icon.getSvgPath());
        path.getStyleClass().add(icon.isSolid() ? "vector-icon-solid" : "vector-icon");
        if (extraStyleClasses != null) {
            for (String styleClass : extraStyleClasses) {
                if (styleClass != null && !styleClass.isBlank()) {
                    path.getStyleClass().add(styleClass);
                }
            }
        }

        double scale = clampedSize / 24.0;
        path.setScaleX(scale);
        path.setScaleY(scale);

        // Bọc trong Group để kích thước bố cục phản ánh đúng tỉ lệ sau khi co giãn
        Group scaledGroup = new Group(path);
        StackPane container = new StackPane(scaledGroup);
        container.setAlignment(Pos.CENTER);
        container.setMinSize(clampedSize, clampedSize);
        container.setPrefSize(clampedSize, clampedSize);
        container.setMaxSize(clampedSize, clampedSize);
        container.setMouseTransparent(true);
        return container;
    }

    /**
     * Tạo biểu tượng kích thước mặc định 16px cho nút bấm và thanh điều hướng.
     *
     * @param icon loại biểu tượng cần tạo
     * @return nút đồ họa 16x16
     */
    public static Node createIcon(Icon icon) {
        return createIcon(icon, 16.0);
    }

    /**
     * Tạo huy hiệu biểu tượng bo tròn dùng cho các thẻ chỉ số KPI trên Bảng điều khiển.
     *
     * @param icon loại biểu tượng bên trong huy hiệu
     * @param badgeTintClass lớp CSS màu nền huy hiệu (ví dụ kpi-icon-sakura)
     * @param iconTintClass lớp CSS màu nét biểu tượng (ví dụ vector-icon-sakura)
     * @return khung huy hiệu 32x32 chứa biểu tượng vector
     */
    public static StackPane createKpiIconBadge(Icon icon, String badgeTintClass, String iconTintClass) {
        Node iconNode = createIcon(icon, 16.0, iconTintClass);
        StackPane badge = new StackPane(iconNode);
        badge.setAlignment(Pos.CENTER);
        badge.getStyleClass().addAll("kpi-icon-badge", badgeTintClass);
        return badge;
    }
}
