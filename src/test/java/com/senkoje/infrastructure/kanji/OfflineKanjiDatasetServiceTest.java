package com.senkoje.infrastructure.kanji;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.domain.model.KanjiDataSource;
import com.senkoje.domain.model.KanjiInfo;
import com.senkoje.domain.model.KangxiRadical;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;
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
    void shouldProvideValidKangxiMainRadicalComponentsAndCleanCanonicalNamesForAll2136JouyouKanji() {
        OfflineKanjiDatasetService service = new OfflineKanjiDatasetService();
        assertEquals(2136, service.size());

        List<String> bannedTokens = List.of(
                "psychopath", "viking", "cleat", "geoduck", "jackhammer",
                "drunkard", "yakuza", "poop", "helicopter", "narwhal",
                "tsunami", "scooter"
        );

        // Kiểm tra toàn bộ 2.136 chữ đều có bộ thủ chính 1..214, danh sách thành phần và tên bộ thủ sạch
        for (KanjiInfo entry : service.findAll()) {
            Integer mainRadical = entry.mainRadicalNumber();
            assertNotNull(mainRadical, "Missing mainRadicalNumber for " + entry.kanji());
            assertTrue(mainRadical >= 1 && mainRadical <= 214,
                    "Out-of-range mainRadicalNumber " + mainRadical + " for " + entry.kanji());
            assertFalse(entry.components().isEmpty(), "Empty components for " + entry.kanji());
            assertFalse(entry.radicals().isEmpty(), "Empty English radicals for " + entry.kanji());
            assertFalse(entry.radicalsVi().isEmpty(), "Empty Vietnamese radicals for " + entry.kanji());

            for (String radicalEn : entry.radicals()) {
                String lower = radicalEn.toLowerCase(Locale.ROOT);
                for (String banned : bannedTokens) {
                    assertFalse(lower.contains(banned),
                            "Found banned WaniKani token '" + banned + "' in " + entry.kanji() + ": " + radicalEn);
                }
            }
        }
    }

    @Test
    void shouldStoreAllOnyomiInKatakanaWithoutHiraganaAndProvideAccurateKokujiMeanings() {
        OfflineKanjiDatasetService service = new OfflineKanjiDatasetService();

        // Xác minh toàn bộ âm On'yomi đều dùng Katakana và không chứa bất kỳ ký tự Hiragana nào
        for (KanjiInfo entry : service.findAll()) {
            for (String reading : entry.onyomi()) {
                assertFalse(reading.isBlank(), "Blank onyomi for " + entry.kanji());
                boolean hasKatakana = false;
                for (int i = 0; i < reading.length(); i++) {
                    char ch = reading.charAt(i);
                    assertFalse(ch >= 0x3041 && ch <= 0x3096,
                            "Found Hiragana in onyomi for " + entry.kanji() + ": " + reading);
                    if (ch >= 0x30A1 && ch <= 0x30F6) {
                        hasKatakana = true;
                    }
                }
                assertTrue(hasKatakana, "Expected Katakana in onyomi for " + entry.kanji() + ": " + reading);
            }
        }

        // Xác minh chữ Quốc tự 働 có nghĩa tiếng Việt chính xác về lao động / làm việc
        KanjiInfo work = service.findByKanji("働").orElseThrow();
        assertEquals(9, work.mainRadicalNumber());
        assertEquals(List.of("ドウ"), work.onyomi());
        assertTrue(
                work.meaningsVi().stream().anyMatch(m -> m.toLowerCase(Locale.ROOT).contains("làm việc")),
                "Expected work-related Vietnamese meaning for 働, got: " + work.meaningsVi()
        );
    }

    @Test
    void shouldProvideKanjiVgStrokePathsForAll214KangxiRadicalsAndKeyVariants() {
        OfflineKanjiDatasetService kanjiService = new OfflineKanjiDatasetService();
        OfflineRadicalDatasetLoader radicalLoader = new OfflineRadicalDatasetLoader();
        List<KangxiRadical> radicals = radicalLoader.loadAll();
        Pattern validMoveCommand = Pattern.compile("^[Mm]\\s*-?\\d+(?:\\.\\d+)?[\\s,]+-?\\d+(?:\\.\\d+)?");

        assertEquals(214, radicals.size());
        assertTrue(kanjiService.radicalStrokeDatasetSize() >= 100,
                "Expected supplemental radical/variant stroke entries in radical_strokes.json");

        // Xác minh 214/214 bộ thủ Khang Hy đều có đường dẫn SVG hợp lệ (trực tiếp hoặc qua biến thể)
        for (KangxiRadical radical : radicals) {
            List<String> paths = kanjiService.findStrokePaths(radical.symbol());
            if (paths.isEmpty()) {
                for (String variant : radical.variants()) {
                    paths = kanjiService.findStrokePaths(variant);
                    if (!paths.isEmpty()) {
                        break;
                    }
                }
            }
            assertFalse(paths.isEmpty(), "Missing stroke paths for radical #" + radical.number() + " " + radical.symbol());
            for (String path : paths) {
                assertTrue(validMoveCommand.matcher(path.trim()).find(),
                        "Invalid SVG path start for radical #" + radical.number() + ": " + path);
            }
        }

        // Xác minh 12 bộ thủ phổ biến từng bị thiếu cùng các biến thể vị trí quan trọng đều có nét viết SVG
        for (String commonGlyph : new String[] {
                "囗", "宀", "广", "彳", "攵", "疒", "禾", "艹", "辶", "阝", "隹", "頁",
                "亻", "氵", "扌", "忄", "犭", "礻", "衤", "刂", "灬"
        }) {
            List<String> paths = kanjiService.findStrokePaths(commonGlyph);
            assertFalse(paths.isEmpty(), "Missing stroke paths for common radical/variant: " + commonGlyph);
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

    @Test
    void shouldShareInjectedRadicalLoaderAndWarmUpIdempotently() {
        AtomicInteger loadAllCalls = new AtomicInteger(0);
        OfflineRadicalDatasetLoader sharedLoader = new OfflineRadicalDatasetLoader() {
            @Override
            public List<KangxiRadical> loadAll() {
                loadAllCalls.incrementAndGet();
                return super.loadAll();
            }
        };

        OfflineKanjiDatasetService service = new OfflineKanjiDatasetService(sharedLoader);
        assertSame(sharedLoader, service.getRadicalDatasetLoader());
        assertFalse(service.isLoaded());

        service.warmUp();
        assertTrue(service.isLoaded());
        // Gọi warmUp() lặp lại phải lũy đẳng và giữ nguyên dữ liệu trong bộ nhớ đệm
        service.warmUp();
        assertTrue(service.isLoaded());

        // Xây dựng bảng thành phần tra cứu phải tái sử dụng đúng sharedLoader thay vì tạo bộ nạp mới
        assertFalse(service.listAvailableLookupComponents().isEmpty());
        assertEquals(1, loadAllCalls.get());
        // Kết quả listAvailableLookupComponents đã được đệm, không gọi lại loadAll()
        assertFalse(service.listAvailableLookupComponents().isEmpty());
        assertEquals(1, loadAllCalls.get());
    }
}
