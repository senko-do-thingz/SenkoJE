package com.senkoje.presentation.theme;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import javafx.scene.image.Image;
import javafx.stage.Stage;

/**
 * Tiện ích nạp và áp dụng biểu tượng logo chính thức của SenkoJE
 * cho cửa sổ ứng dụng JavaFX và thanh tiêu đề.
 */
public final class AppIconHelper {

    public static final String ICON_32_PATH = "/icons/senkoje-logo-32.png";
    public static final String ICON_64_PATH = "/icons/senkoje-logo-64.png";
    public static final String ICON_256_PATH = "/icons/senkoje-logo-256.png";

    private static final List<String> WINDOW_ICON_PATHS = List.of(
            ICON_32_PATH,
            ICON_64_PATH,
            ICON_256_PATH
    );

    private AppIconHelper() {
    }

    /**
     * Gắn đầy đủ các kích thước biểu tượng SenkoJE cho một cửa sổ Stage JavaFX.
     * Bỏ qua an toàn nếu thiếu tài nguyên hoặc cửa sổ truyền vào null.
     *
     * @param stage cửa sổ JavaFX cần gắn biểu tượng
     */
    public static void applyAppIcons(Stage stage) {
        if (stage == null) {
            return;
        }
        List<Image> icons = loadWindowIcons();
        if (!icons.isEmpty()) {
            stage.getIcons().setAll(icons);
        }
    }

    /**
     * Nạp danh sách đối tượng ảnh biểu tượng cửa sổ ở nhiều độ phân giải (32px, 64px, 256px).
     *
     * @return danh sách bất biến các ảnh biểu tượng hợp lệ
     */
    public static List<Image> loadWindowIcons() {
        List<Image> images = new ArrayList<>(WINDOW_ICON_PATHS.size());
        for (String path : WINDOW_ICON_PATHS) {
            Image image = loadImage(path);
            if (image != null) {
                images.add(image);
            }
        }
        return List.copyOf(images);
    }

    /**
     * Nạp ảnh logo kích thước vừa (64x64) dùng hiển thị trên thanh bên điều hướng.
     *
     * @return đối tượng ảnh JavaFX hoặc null nếu không tìm thấy tài nguyên
     */
    public static Image loadSidebarLogo() {
        return loadImage(ICON_64_PATH);
    }

    private static Image loadImage(String resourcePath) {
        Objects.requireNonNull(resourcePath, "resourcePath must not be null");
        try (InputStream stream = AppIconHelper.class.getResourceAsStream(resourcePath)) {
            if (stream == null) {
                return null;
            }
            Image image = new Image(stream);
            return image.isError() ? null : image;
        } catch (Exception ignored) {
            return null;
        }
    }
}
