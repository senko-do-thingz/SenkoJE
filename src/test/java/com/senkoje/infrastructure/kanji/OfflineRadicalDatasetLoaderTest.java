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
            assertFalse(radical.readingJaKana().isBlank(), "Cách đọc Kana không được rỗng: #" + radical.number());
            assertFalse(radical.mnemonicVi().isBlank(), "Mẹo ghi nhớ tiếng Việt không được rỗng: #" + radical.number());
            assertFalse(radical.mnemonicEn().isBlank(), "Mẹo ghi nhớ tiếng Anh không được rỗng: #" + radical.number());
            assertNotNull(radical.category());
            assertNotNull(radical.position());
            assertFalse(radical.exampleKanji().isEmpty(), "Phải có ít nhất một chữ Kanji ví dụ: #" + radical.number());

            for (RadicalFormula formula : radical.compositionFormulas()) {
                assertFalse(formula.radical().isBlank());
                assertFalse(formula.radicalMeaningEn().isBlank(), "Thiếu radicalMeaningEn ở #" + radical.number());
                assertFalse(formula.other().isBlank());
                assertFalse(formula.otherMeaningEn().isBlank(), "Thiếu otherMeaningEn ở #" + radical.number());
                assertFalse(formula.result().isBlank());
                assertFalse(formula.resultMeaningVi().isBlank());
                assertFalse(formula.resultMeaningEn().isBlank(), "Thiếu resultMeaningEn ở #" + radical.number());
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
    void shouldVerifyAcademicAccuracyBilingualFormulasKanaReadingsAndOfflineLinks() {
        OfflineRadicalDatasetLoader loader = new OfflineRadicalDatasetLoader();
        OfflineKanjiDatasetService kanjiDataset = new OfflineKanjiDatasetService();
        List<KangxiRadical> radicals = loader.loadAll();

        // Các bộ hiếm không có chữ ghép Jouyou nào ngoài chính ký tự gốc của bộ thủ
        Set<Integer> rareStandaloneOnlyRadicals = Set.of(204, 208, 214);
        // Bộ #114 (禸) dùng công thức thành phần lồng nhau hợp lệ (人 + 禺 = 偶, trong đó 偶 chứa thành phần 禸)
        Set<Integer> nestedComponentRadicals = Set.of(114);

        for (KangxiRadical radical : radicals) {
            // 1. Xác minh 214/214 có readingJaKana thuần Kana, không lẫn ký tự Latin
            assertFalse(radical.readingJaKana().isBlank(), "Thiếu readingJaKana ở #" + radical.number());
            assertFalse(radical.readingJaKana().matches(".*[A-Za-z].*"),
                    "readingJaKana không được chứa ký tự Latin ở #" + radical.number() + ": " + radical.readingJaKana());

            // 2. Xác minh số nét hiển thị khớp với SVG nếu ký tự chính có dữ liệu KanjiVG
            List<String> primaryStrokes = kanjiDataset.findStrokePaths(radical.symbol());
            if (!primaryStrokes.isEmpty()) {
                assertEquals(primaryStrokes.size(), radical.strokeCount(),
                        "Số nét của #" + radical.number() + " (" + radical.symbol() + ") phải khớp SVG");
            }

            // 3. Xác minh mọi chữ exampleKanji có thể bấm đều tồn tại trong jouyou_kanji.json
            for (String example : radical.exampleKanji()) {
                if (rareStandaloneOnlyRadicals.contains(radical.number()) && example.equals(radical.symbol())) {
                    continue;
                }
                assertTrue(kanjiDataset.findByKanji(example).isPresent(),
                        "exampleKanji không tồn tại ngoại tuyến ở #" + radical.number() + ": " + example);
            }

            // 4. Xác minh công thức ghép chữ không vòng tròn vô nghĩa, chứa bộ thủ/biến thể và kết quả hợp lệ
            Set<String> allowedGlyphs = new HashSet<>();
            allowedGlyphs.add(radical.symbol());
            allowedGlyphs.addAll(radical.variants());

            for (RadicalFormula formula : radical.compositionFormulas()) {
                assertFalse(formula.radical().equals(formula.result()),
                        "Công thức vòng tròn (radical == result) ở #" + radical.number());
                assertFalse(formula.other().equals(formula.result()),
                        "Công thức vòng tròn (other == result) ở #" + radical.number());

                if (!formula.etymology()) {
                    assertFalse(formula.result().equals(radical.symbol()),
                            "Công thức thường không được tự tham chiếu ở #" + radical.number());
                    boolean containsDirect = allowedGlyphs.contains(formula.radical())
                            || allowedGlyphs.contains(formula.other());
                    assertTrue(containsDirect || nestedComponentRadicals.contains(radical.number()),
                            "Công thức ở #" + radical.number() + " không chứa bộ thủ hay biến thể: "
                                    + formula.radical() + " + " + formula.other() + " = " + formula.result());
                    assertTrue(kanjiDataset.findByKanji(formula.result()).isPresent(),
                            "Kết quả công thức không có trong jouyou_kanji.json ở #" + radical.number()
                                    + ": " + formula.result());
                }
            }
        }

        // Kiểm tra điểm các bộ thủ trọng yếu đã được sửa chuẩn học thuật
        KangxiRadical blood = radicals.get(143 - 1);
        assertTrue(blood.compositionFormulas().stream().anyMatch(f -> f.etymology() && "血".equals(f.result())));

        KangxiRadical see = radicals.get(147 - 1);
        assertTrue(see.compositionFormulas().stream().anyMatch(f -> f.etymology() && "見".equals(f.result())));

        KangxiRadical flute = radicals.get(214 - 1);
        assertFalse(flute.exampleKanji().contains("躍"));
        assertFalse(flute.exampleKanji().contains("曜"));
        assertTrue(flute.compositionFormulas().isEmpty());

        KangxiRadical wheat = radicals.get(199 - 1);
        assertEquals(7, wheat.strokeCount());
        assertEquals(11, wheat.traditionalStrokeCount());

        KangxiRadical leek = radicals.get(179 - 1);
        assertEquals(List.of("繊"), leek.exampleKanji());

        KangxiRadical rat = radicals.get(208 - 1);
        assertEquals(List.of("鼠"), rat.exampleKanji());

        KangxiRadical even = radicals.get(210 - 1);
        assertTrue(even.compositionFormulas().stream()
                .noneMatch(f -> f.resultMeaningEn().contains("Etc.")));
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
