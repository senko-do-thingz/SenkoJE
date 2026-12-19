package com.senkoje.infrastructure.kanji;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.domain.model.KangxiRadical;
import com.senkoje.domain.model.RadicalCategory;
import com.senkoje.domain.model.RadicalFormula;
import com.senkoje.domain.model.RadicalPosition;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Kiểm thử toàn vẹn dữ liệu cho bộ 214 bộ thủ Khang Hy ngoại tuyến đóng gói trong kangxi_radicals.json.
 */
class OfflineRadicalDatasetLoaderTest {

    @Test
    void shouldLoadExactly214UniqueRadicalsWithCompleteMetadata() {
        OfflineRadicalDatasetLoader loader = new OfflineRadicalDatasetLoader();
        List<KangxiRadical> radicals = loader.loadAll();

        assertEquals(214, radicals.size(), "Phải nạp đủ chính xác 214 bộ thủ Khang Hy");

        Set<Integer> seenNumbers = new HashSet<>();
        Set<RadicalCategory> seenCategories = EnumSet.noneOf(RadicalCategory.class);
        Set<RadicalPosition> seenPositions = EnumSet.noneOf(RadicalPosition.class);
        int commonCount = 0;

        for (int i = 0; i < radicals.size(); i++) {
            KangxiRadical radical = radicals.get(i);
            assertEquals(i + 1, radical.number(), "Số thứ tự bộ thủ phải liên tiếp từ 1 đến 214");
            assertTrue(seenNumbers.add(radical.number()));
            assertFalse(radical.symbol().isBlank(), "Ký tự bộ thủ không được rỗng: #" + radical.number());
            assertTrue(radical.strokeCount() >= 1 && radical.strokeCount() <= 17);
            assertFalse(radical.sinoVietnamese().isBlank(), "Tên Hán-Việt không được rỗng: #" + radical.number());
            assertFalse(radical.meaningVi().isBlank(), "Nghĩa tiếng Việt không được rỗng: #" + radical.number());
            assertFalse(radical.meaningEn().isBlank(), "Nghĩa tiếng Anh không được rỗng: #" + radical.number());
            assertFalse(radical.readingJa().isBlank(), "Cách đọc tiếng Nhật không được rỗng: #" + radical.number());
            assertFalse(radical.mnemonicVi().isBlank(), "Mẹo ghi nhớ tiếng Việt không được rỗng: #" + radical.number());
            assertFalse(radical.mnemonicEn().isBlank(), "Mẹo ghi nhớ tiếng Anh không được rỗng: #" + radical.number());
            assertNotNull(radical.category());
            assertNotNull(radical.position());
            assertFalse(radical.exampleKanji().isEmpty(), "Phải có ít nhất một chữ Kanji ví dụ: #" + radical.number());

            for (RadicalFormula formula : radical.compositionFormulas()) {
                assertFalse(formula.radical().isBlank());
                assertFalse(formula.other().isBlank());
                assertFalse(formula.result().isBlank());
                assertFalse(formula.resultMeaningVi().isBlank());
            }

            seenCategories.add(radical.category());
            seenPositions.add(radical.position());
            if (radical.common()) {
                commonCount++;
            }
        }

        assertEquals(EnumSet.allOf(RadicalCategory.class), seenCategories,
                "Phải có đủ cả 6 nhóm chủ đề Bento");
        for (RadicalPosition pos : RadicalPosition.values()) {
            assertTrue(seenPositions.contains(pos), "Thiếu vị trí giải phẫu: " + pos);
        }
        assertTrue(commonCount >= 50, "Phải có ít nhất 50 bộ thủ phổ biến, hiện có: " + commonCount);
    }

    @Test
    void shouldContainZeroEmojisAndZeroEmOrEnDashesInDatasetResource() throws Exception {
        try (InputStream stream = getClass().getResourceAsStream(OfflineRadicalDatasetLoader.DEFAULT_RESOURCE_PATH)) {
            assertNotNull(stream);
            String json = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            assertFalse(json.contains("\u2013"), "Tệp JSON không được chứa en-dash");
            assertFalse(json.contains("\u2014"), "Tệp JSON không được chứa em-dash");

            // Kiểm tra không chứa ký tự emoji (khối surrogate/biểu tượng màu)
            for (int offset = 0; offset < json.length(); ) {
                int cp = json.codePointAt(offset);
                boolean isEmojiBlock = (cp >= 0x1F300 && cp <= 0x1FAFF)
                        || (cp >= 0x2600 && cp <= 0x27BF);
                assertFalse(isEmojiBlock, "Phát hiện ký tự emoji không hợp lệ: U+" + Integer.toHexString(cp));
                offset += Character.charCount(cp);
            }
        }
    }
}
