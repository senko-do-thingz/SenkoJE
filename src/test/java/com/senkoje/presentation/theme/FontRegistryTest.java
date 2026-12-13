package com.senkoje.presentation.theme;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import javafx.scene.text.Font;
import org.junit.jupiter.api.Test;

/**
 * Kiểm thử đơn vị xác minh bộ phông chữ tiếng Nhật Noto Sans JP được đóng gói và nạp thành công vào JavaFX.
 */
class FontRegistryTest {

    @Test
    void shouldFindAllBundledJapaneseFontResourcesOnClasspath() {
        // Kiểm tra toàn bộ tệp phông chữ Regular, Medium và Bold đều tồn tại trong tài nguyên classpath
        assertTrue(FontRegistry.areAllBundledFontResourcesPresent());
        for (String resourcePath : FontRegistry.BUNDLED_FONT_RESOURCES) {
            assertNotNull(FontRegistry.class.getResource(resourcePath),
                    "Missing bundled font resource: " + resourcePath);
        }
    }

    @Test
    void shouldLoadAllBundledNotoSansJpFacesWithExpectedFamily() {
        // Kiểm tra nạp phông chữ vào JavaFX trả về đầy đủ 3 biến thể thuộc họ Noto Sans JP
        List<Font> firstLoad = FontRegistry.loadBundledFonts();
        assertEquals(FontRegistry.BUNDLED_FONT_RESOURCES.size(), firstLoad.size());

        for (Font font : firstLoad) {
            assertNotNull(font);
            assertNotNull(font.getFamily());
            assertFalse(font.getFamily().isBlank());
            assertTrue(font.getFamily().startsWith(FontRegistry.JAPANESE_FONT_FAMILY),
                    "Unexpected font family: " + font.getFamily());
        }

        // Xác nhận việc gọi lại trả về danh sách đã lưu đệm mà không nạp lại từ đĩa
        List<Font> secondLoad = FontRegistry.loadBundledFonts();
        assertSame(firstLoad, secondLoad);
    }
}
