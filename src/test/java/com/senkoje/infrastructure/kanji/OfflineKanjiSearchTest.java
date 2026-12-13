package com.senkoje.infrastructure.kanji;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.domain.model.KanjiInfo;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Kiểm thử tìm kiếm toàn bộ 2.136 chữ Jouyou Kanji ngoại tuyến theo ký tự Kanji,
 * âm Hán-Việt (có hoặc không dấu), On/Kun bằng Kana hoặc Romaji và nghĩa Việt/Anh.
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

    private static void assertContainsKanji(List<KanjiInfo> results, String expectedKanji) {
        assertFalse(results.isEmpty(), "Expected non-empty Kanji results for " + expectedKanji);
        assertTrue(
                results.stream().anyMatch(info -> expectedKanji.equals(info.kanji())),
                "Expected Kanji " + expectedKanji + " in results"
        );
    }
}
