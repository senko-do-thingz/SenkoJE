package com.senkoje.infrastructure.kanji;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.domain.model.KanjiInfo;
import com.senkoje.domain.model.KanjiSearchFilter;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Kiểm thử tìm kiếm và duyệt toàn bộ 2.136 chữ Jouyou Kanji ngoại tuyến theo ký tự Kanji,
 * âm Hán-Việt (có hoặc không dấu), On/Kun bằng Kana hoặc Romaji, ranh giới từ nghĩa Việt/Anh,
 * tên/ký tự bộ thủ và duyệt không cần từ khóa theo JLPT, khối lớp và số nét.
 */
class OfflineKanjiSearchTest {

    @Test
    void shouldFindGekiAndUtsuByKanjiHanVietAndRomajiOffline() {
        OfflineKanjiDatasetService service = new OfflineKanjiDatasetService();

        assertContainsKanji(service.searchKanji("撃", null, 20), "撃");
        assertContainsKanji(service.searchKanji("鬱", null, 20), "鬱");
        assertContainsKanji(service.searchKanji("kich", null, 30), "撃");
        assertContainsKanji(service.searchKanji("uat", null, 30), "鬱");
        assertContainsKanji(service.searchKanji("geki", null, 30), "撃");
        assertContainsKanji(service.searchKanji("utsu", null, 30), "鬱");
        assertContainsKanji(service.searchKanji("げき", null, 30), "撃");
        assertContainsKanji(service.searchKanji("うつ", null, 30), "鬱");
    }

    @Test
    void shouldBrowseKanjiWithEmptyQueryByJlptGradeAndExactStrokeCount() {
        OfflineKanjiDatasetService service = new OfflineKanjiDatasetService();

        // Duyệt toàn bộ chữ JLPT N5 khi truy vấn rỗng
        KanjiSearchFilter n5Filter = new KanjiSearchFilter("", 5, null, null, null, List.of(), 200);
        List<KanjiInfo> n5Results = service.searchKanji(n5Filter);
        assertFalse(n5Results.isEmpty(), "Expected N5 browse results");
        assertTrue(n5Results.stream().allMatch(info -> Integer.valueOf(5).equals(info.jlptLevel())),
                "Every browsed Kanji must match JLPT N5");

        // Duyệt theo khối lớp 1 (80 chữ Kyouiku lớp 1)
        KanjiSearchFilter grade1Filter = new KanjiSearchFilter("", null, 1, null, null, List.of(), 200);
        List<KanjiInfo> grade1Results = service.searchKanji(grade1Filter);
        assertEquals(80, grade1Results.size(), "Expected all 80 Grade 1 Kanji");
        assertTrue(grade1Results.stream().allMatch(info -> Integer.valueOf(1).equals(info.grade())));

        // Duyệt chính xác 4 nét
        KanjiSearchFilter fourStrokesFilter = KanjiSearchFilter.ofExactStrokes("", null, null, 4, List.of(), 200);
        List<KanjiInfo> fourStrokeResults = service.searchKanji(fourStrokesFilter);
        assertFalse(fourStrokeResults.isEmpty(), "Expected 4-stroke Kanji");
        assertTrue(fourStrokeResults.stream().allMatch(info -> info.strokes() == 4));
        assertContainsKanji(fourStrokeResults, "水");
        assertContainsKanji(fourStrokeResults, "日");

        // Duyệt nhóm 20+ nét
        KanjiSearchFilter heavyStrokesFilter = new KanjiSearchFilter("", null, null, 20, null, List.of(), 200);
        List<KanjiInfo> heavyResults = service.searchKanji(heavyStrokesFilter);
        assertFalse(heavyResults.isEmpty(), "Expected 20+ stroke Kanji");
        assertTrue(heavyResults.stream().allMatch(info -> info.strokes() >= 20));
        assertContainsKanji(heavyResults, "鬱");

        // Duyệt tất cả không bộ lọc phải ưu tiên N5 lên đầu danh sách
        List<KanjiInfo> browseAll = service.searchKanji(KanjiSearchFilter.browseAll(50));
        assertEquals(50, browseAll.size());
        assertEquals(5, browseAll.getFirst().jlptLevel(), "Default browse order must start with JLPT N5");
    }

    @Test
    void shouldRankWordBoundaryMeaningsAboveSubstringNoise() {
        OfflineKanjiDatasetService service = new OfflineKanjiDatasetService();

        KanjiInfo naka = service.findByKanji("中").orElseThrow();
        KanjiInfo uchi = service.findByKanji("内").orElseThrow();
        KanjiInfo king = service.findByKanji("王").orElseThrow();
        KanjiInfo hand = service.findByKanji("手").orElseThrow();
        KanjiInfo plant = service.findByKanji("植").orElseThrow();

        // Truy vấn ngắn "in" khớp mạnh với "In" (中) và tiền tố "Inside" (内), không nhiễu với "King" (王)
        int scoreNaka = service.scoreMatch(naka, "in");
        int scoreUchi = service.scoreMatch(uchi, "in");
        int scoreKing = service.scoreMatch(king, "in");
        assertTrue(scoreNaka > scoreUchi, "Exact meaning 'In' must outrank prefix 'Inside'");
        assertTrue(scoreUchi > scoreKing, "Word-prefix 'Inside' must outrank substring noise 'King'");
        assertEquals(0, scoreKing, "Short query 'in' must not match substring inside 'King'");

        // Truy vấn ngắn "an" không khớp nhiễu với "Hand" hay "Plant"
        assertEquals(0, service.scoreMatch(hand, "an"), "Short query 'an' must not match substring inside 'Hand'");
        assertEquals(0, service.scoreMatch(plant, "an"), "Short query 'an' must not match substring inside 'Plant'");

        List<KanjiInfo> inResults = service.searchKanji("in", null, 40);
        int idxNaka = indexOfKanji(inResults, "中");
        int idxKing = indexOfKanji(inResults, "王");
        assertTrue(idxNaka >= 0, "Expected 中 in results for 'in'");
        assertEquals(-1, idxKing, "王 (King) must not pollute top results for 'in'");
    }

    @Test
    void shouldSearchKanjiByRadicalGlyphAndBilingualRadicalName() {
        OfflineKanjiDatasetService service = new OfflineKanjiDatasetService();

        // Tìm theo ký tự bộ thủ / thành phần trực tiếp
        List<KanjiInfo> waterRadicalGlyph = service.searchKanji("氵", null, 50);
        assertContainsKanji(waterRadicalGlyph, "海");

        List<KanjiInfo> grassRadicalGlyph = service.searchKanji("艹", null, 50);
        assertContainsKanji(grassRadicalGlyph, "花");

        // Tìm theo tên bộ thủ tiếng Anh và Hán-Việt
        List<KanjiInfo> enclosureMatches = service.searchKanji("enclosure", null, 50);
        assertContainsKanji(enclosureMatches, "四");

        List<KanjiInfo> thuyRadicalMatches = service.searchKanji("bộ thủy", null, 50);
        assertContainsKanji(thuyRadicalMatches, "海");
        assertContainsKanji(thuyRadicalMatches, "水");
    }

    private static int indexOfKanji(List<KanjiInfo> results, String kanji) {
        for (int i = 0; i < results.size(); i++) {
            if (kanji.equals(results.get(i).kanji())) {
                return i;
            }
        }
        return -1;
    }

    private static void assertContainsKanji(List<KanjiInfo> results, String expectedKanji) {
        assertFalse(results.isEmpty(), "Expected non-empty Kanji results for " + expectedKanji);
        assertTrue(
                results.stream().anyMatch(info -> expectedKanji.equals(info.kanji())),
                "Expected Kanji " + expectedKanji + " in results"
        );
    }
}
