package com.senkoje.presentation.theme;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import javafx.scene.text.Font;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Bộ đăng ký và nạp phông chữ tiếng Nhật được đóng gói sẵn trong ứng dụng (Noto Sans JP).
 * Đảm bảo chữ Kanji và Kana hiển thị sắc nét, đồng nhất trên Windows, Linux và macOS mà không phụ thuộc phông hệ thống.
 */
public final class FontRegistry {

    private static final Logger LOGGER = LoggerFactory.getLogger(FontRegistry.class);

    public static final String JAPANESE_FONT_FAMILY = "Noto Sans JP";

    public static final String NOTO_SANS_JP_REGULAR = "/fonts/NotoSansJP-Regular.otf";
    public static final String NOTO_SANS_JP_MEDIUM = "/fonts/NotoSansJP-Medium.otf";
    public static final String NOTO_SANS_JP_BOLD = "/fonts/NotoSansJP-Bold.otf";

    public static final List<String> BUNDLED_FONT_RESOURCES = List.of(
            NOTO_SANS_JP_REGULAR,
            NOTO_SANS_JP_MEDIUM,
            NOTO_SANS_JP_BOLD
    );

    private static final double DEFAULT_LOAD_SIZE = 14.0;

    private static volatile List<Font> cachedLoadedFonts;

    private FontRegistry() {
        // Ngăn khởi tạo lớp tiện ích tĩnh
    }

    /**
     * Nạp toàn bộ các biến thể phông chữ tiếng Nhật đóng gói sẵn vào bộ máy đồ họa JavaFX một lần duy nhất.
     * Phương thức an toàn khi gọi lặp lại và không làm gián đoạn khởi động nếu môi trường thiếu bộ máy đồ họa.
     *
     * @return danh sách bất biến các đối tượng Font đã nạp thành công
     */
    public static List<Font> loadBundledFonts() {
        List<Font> existing = cachedLoadedFonts;
        if (existing != null) {
            return existing;
        }
        synchronized (FontRegistry.class) {
            if (cachedLoadedFonts != null) {
                return cachedLoadedFonts;
            }
            List<Font> loaded = new ArrayList<>();
            for (String resourcePath : BUNDLED_FONT_RESOURCES) {
                Font font = loadSingleFont(resourcePath);
                if (font != null) {
                    loaded.add(font);
                }
            }
            cachedLoadedFonts = Collections.unmodifiableList(loaded);
            LOGGER.info("Loaded {} bundled Japanese font faces for family '{}'", loaded.size(), JAPANESE_FONT_FAMILY);
            return cachedLoadedFonts;
        }
    }

    /**
     * Kiểm tra toàn bộ tệp phông chữ đóng gói sẵn có tồn tại trong classpath hay không.
     *
     * @return true nếu tất cả tệp phông chữ đều sẵn sàng
     */
    public static boolean areAllBundledFontResourcesPresent() {
        for (String resourcePath : BUNDLED_FONT_RESOURCES) {
            if (FontRegistry.class.getResource(resourcePath) == null) {
                return false;
            }
        }
        return true;
    }

    private static Font loadSingleFont(String resourcePath) {
        try (InputStream stream = FontRegistry.class.getResourceAsStream(resourcePath)) {
            if (stream == null) {
                LOGGER.warn("Bundled font resource not found on classpath: {}", resourcePath);
                return null;
            }
            Font loaded = Font.loadFont(stream, DEFAULT_LOAD_SIZE);
            if (loaded == null) {
                LOGGER.warn("JavaFX could not parse bundled font resource: {}", resourcePath);
                return null;
            }
            LOGGER.debug("Loaded bundled font '{}' (family='{}', style='{}') from {}",
                    loaded.getName(), loaded.getFamily(), loaded.getStyle(), resourcePath);
            return loaded;
        } catch (IOException | RuntimeException exception) {
            LOGGER.warn("Failed to load bundled font resource {}: {}", resourcePath, exception.getMessage());
            return null;
        }
    }
}
