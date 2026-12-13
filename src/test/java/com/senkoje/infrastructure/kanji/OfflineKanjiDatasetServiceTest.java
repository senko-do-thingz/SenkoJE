package com.senkoje.infrastructure.kanji;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.domain.model.KanjiDataSource;
import com.senkoje.domain.model.KanjiInfo;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * Kiểm thử đơn vị cho dịch vụ tra cứu tập dữ liệu 2.136 Jouyou Kanji ngoại tuyến.
 */
class OfflineKanjiDatasetServiceTest {

    @Test
    void shouldLoadAll2136JouyouKanjiAndResolveCommonEntriesOffline() {
        // Xác minh tập dữ liệu đóng gói sẵn có đủ 2.136 chữ Jouyou Kanji và tra cứu tức thì
        OfflineKanjiDatasetService service = new OfflineKanjiDatasetService();
        assertEquals(2136, service.size());

        Optional<KanjiInfo> sunOpt = service.findByKanji("日");
        assertTrue(sunOpt.isPresent());
        KanjiInfo sun = sunOpt.get();
        assertEquals("日", sun.kanji());
        assertEquals(4, sun.strokes());
        assertEquals(5, sun.jlptLevel());
        assertEquals(1, sun.grade());
        assertFalse(sun.onyomi().isEmpty());
        assertFalse(sun.kunyomi().isEmpty());
        assertFalse(sun.meanings().isEmpty());
        assertEquals(KanjiDataSource.OFFLINE_DATASET, sun.source());

        Optional<KanjiInfo> learnOpt = service.findByKanji("学");
        assertTrue(learnOpt.isPresent());
        assertEquals(8, learnOpt.get().strokes());
        assertEquals(8, learnOpt.get().strokePaths().size());
        assertEquals(KanjiDataSource.OFFLINE_DATASET, learnOpt.get().source());
    }

    @Test
    void shouldLoadBundledKanjiVgStrokePathsInOrderForSampleKanji() {
        OfflineKanjiDatasetService service = new OfflineKanjiDatasetService();
        assertEquals(2136, service.strokeDatasetSize());

        assertEquals(9, service.findStrokePaths("食").size());
        assertEquals(8, service.findStrokePaths("学").size());
        assertEquals(4, service.findStrokePaths("日").size());
        assertEquals(13, service.findStrokePaths("漢").size());

        // Xác minh mỗi đường dẫn SVG đều bắt đầu bằng lệnh di chuyển M/m hợp lệ của KanjiVG
        for (String path : service.findStrokePaths("食")) {
            assertFalse(path.isBlank());
            assertTrue(path.startsWith("M") || path.startsWith("m"));
        }
        assertTrue(service.findStrokePaths("あ").isEmpty());
    }

    @Test
    void shouldProvideVietnameseHanVietRadicalsAndMeaningsForAll2136JouyouKanji() {
        OfflineKanjiDatasetService service = new OfflineKanjiDatasetService();
        assertEquals(2136, service.size());

        for (String sample : new String[] { "食", "学", "日", "漢" }) {
            KanjiInfo info = service.findByKanji(sample).orElseThrow();
            assertFalse(info.hanViet().isEmpty(), "Missing hanViet for " + sample);
            assertFalse(info.radicalsVi().isEmpty(), "Missing radicalsVi for " + sample);
            assertFalse(info.meaningsVi().isEmpty(), "Missing meaningsVi for " + sample);
        }

        // Xác minh toàn bộ 2.136 chữ Jouyou Kanji đều có đầy đủ nghĩa tiếng Việt và bộ thủ tiếng Việt
        for (KanjiInfo entry : service.findAll()) {
            assertFalse(entry.hanViet().isEmpty(), "Missing hanViet for " + entry.kanji());
            assertFalse(entry.radicalsVi().isEmpty(), "Missing radicalsVi for " + entry.kanji());
            assertFalse(entry.meaningsVi().isEmpty(), "Missing meaningsVi for " + entry.kanji());
        }
    }

    @Test
    void shouldReturnEmptyForBlankOrNonKanjiInput() {
        OfflineKanjiDatasetService service = new OfflineKanjiDatasetService();
        assertTrue(service.findByKanji(null).isEmpty());
        assertTrue(service.findByKanji("   ").isEmpty());
        assertTrue(service.findByKanji("あ").isEmpty());
        assertTrue(service.findByKanji("A").isEmpty());
    }
}
