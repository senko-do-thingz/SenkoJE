package com.senkoje.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.domain.model.KanjiDataSource;
import com.senkoje.domain.model.KanjiInfo;
import com.senkoje.infrastructure.kanji.OfflineKanjiDatasetService;
import com.senkoje.infrastructure.kanji.OnlineKanjiApiClient;
import com.senkoje.persistence.migration.DatabaseMigrator;
import com.senkoje.persistence.repository.SqliteAppSettingRepository;
import com.senkoje.persistence.repository.SqliteKanjiCacheRepository;
import com.senkoje.persistence.sqlite.SqliteConnectionManager;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Kiểm thử đơn vị cho KanjiLookupService: thứ tự ưu tiên cache -> ngoại tuyến -> API tùy chọn,
 * tự động ghi đệm SQLite và đảm bảo không gọi mạng khi tùy chọn bị tắt.
 */
class KanjiLookupServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-13T04:45:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);

    @TempDir
    Path tempDir;

    @Test
    void shouldPreferOfflineDatasetWhenOnlineDisabledAndCacheOnlineResultsWhenEnabled() throws SQLException {
        SqliteConnectionManager manager = new SqliteConnectionManager(tempDir.resolve("kanji-lookup.db"));
        new DatabaseMigrator(manager).migrate();

        AppSettingsService settingsService = new AppSettingsService(new SqliteAppSettingRepository(manager), FIXED_CLOCK);
        SqliteKanjiCacheRepository cacheRepo = new SqliteKanjiCacheRepository(manager);
        OfflineKanjiDatasetService offlineDataset = new OfflineKanjiDatasetService();

        AtomicInteger apiCalls = new AtomicInteger(0);
        OnlineKanjiApiClient mockClient = new OnlineKanjiApiClient(FIXED_CLOCK) {
            @Override
            public Optional<KanjiInfo> fetchKanji(String kanjiChar) {
                apiCalls.incrementAndGet();
                if ("螢".equals(kanjiChar)) {
                    return Optional.of(new KanjiInfo(
                            "螢",
                            16,
                            1,
                            9,
                            List.of(),
                            List.of("ケイ"),
                            List.of("ほたる"),
                            List.of("firefly"),
                            KanjiDataSource.ONLINE_API,
                            FIXED_NOW
                    ));
                }
                return Optional.empty();
            }
        };

        KanjiLookupService service = new KanjiLookupService(
                cacheRepo, offlineDataset, mockClient, settingsService, FIXED_CLOCK);

        // Mặc định tắt tra cứu trực tuyến
        assertFalse(settingsService.isOnlineKanjiLookupEnabled());
        KanjiInfo sunOffline = service.lookup("日").orElseThrow();
        assertEquals(KanjiDataSource.OFFLINE_DATASET, sunOffline.source());
        assertEquals(4, sunOffline.strokePaths().size());
        assertEquals(72, sunOffline.mainRadicalNumber());
        assertFalse(sunOffline.components().isEmpty());
        assertTrue(service.lookup("螢").isEmpty());
        assertEquals(0, apiCalls.get());

        // Khi người dùng chủ động bật tra cứu trực tuyến, chữ hiếm ngoài Jouyou sẽ gọi API và lưu đệm vào SQLite
        settingsService.setOnlineKanjiLookupEnabled(true);
        KanjiInfo firstFetch = service.lookup("螢").orElseThrow();
        assertEquals(KanjiDataSource.ONLINE_API, firstFetch.source());
        assertEquals(1, apiCalls.get());
        assertEquals(1L, cacheRepo.countCached());

        // Lần tra cứu thứ hai đọc thẳng từ SQLite cache mà không gọi lại mạng
        KanjiInfo cachedFetch = service.lookup("螢").orElseThrow();
        assertEquals(KanjiDataSource.ONLINE_CACHE, cachedFetch.source());
        assertEquals(1, apiCalls.get());

        // Khi bản ghi SQLite cache của chữ Jouyou không lưu strokePaths, dữ liệu tiếng Việt và cấu trúc bộ thủ, dịch vụ vẫn tự gắn đủ từ tập ngoại tuyến
        cacheRepo.save(sunOffline
                .withStrokePaths(List.of())
                .withVietnameseDetails(List.of(), List.of(), List.of())
                .withRadicalStructure(null, List.of())
                .withSource(KanjiDataSource.ONLINE_CACHE, FIXED_NOW));
        KanjiInfo sunCached = service.lookup("日").orElseThrow();
        assertEquals(KanjiDataSource.ONLINE_CACHE, sunCached.source());
        assertEquals(4, sunCached.strokePaths().size());
        assertEquals(72, sunCached.mainRadicalNumber());
        assertFalse(sunCached.components().isEmpty());
        assertFalse(sunCached.hanViet().isEmpty());
        assertFalse(sunCached.radicalsVi().isEmpty());
        assertFalse(sunCached.meaningsVi().isEmpty());
    }

    @Test
    void shouldExtractUniqueKanjiCharactersInAppearanceOrder() {
        List<String> extracted = KanjiLookupService.extractUniqueKanji("日本語を毎日勉強します。日本!");
        assertEquals(List.of("日", "本", "語", "毎", "勉", "強"), extracted);
    }

    @Test
    void shouldPickRandomKanjiRespectingJlptFilterAndExcludePrevious() throws SQLException {
        SqliteConnectionManager manager = new SqliteConnectionManager(tempDir.resolve("kanji-random.db"));
        new DatabaseMigrator(manager).migrate();

        AppSettingsService settingsService = new AppSettingsService(new SqliteAppSettingRepository(manager), FIXED_CLOCK);
        SqliteKanjiCacheRepository cacheRepo = new SqliteKanjiCacheRepository(manager);
        OfflineKanjiDatasetService offlineDataset = new OfflineKanjiDatasetService();
        KanjiLookupService service = new KanjiLookupService(
                cacheRepo, offlineDataset, null, settingsService, FIXED_CLOCK);

        KanjiInfo firstN5 = service.pickRandomKanji("N5", null).orElseThrow();
        assertEquals(5, firstN5.jlptLevel());
        assertFalse(firstN5.strokePaths().isEmpty());

        KanjiInfo secondN5 = service.pickRandomKanji("N5", firstN5.kanji()).orElseThrow();
        assertEquals(5, secondN5.jlptLevel());
        assertFalse(firstN5.kanji().equals(secondN5.kanji()),
                "Random Kanji pick must avoid repeating excluded Kanji when other candidates exist");

        assertTrue(service.pickRandomKanji("ALL", null).isPresent());
    }

    @Test
    void shouldIncludeCachedNonJouyouKanjiInSearchKanji() throws SQLException {
        SqliteConnectionManager manager = new SqliteConnectionManager(tempDir.resolve("kanji-cache-search.db"));
        new DatabaseMigrator(manager).migrate();

        AppSettingsService settingsService = new AppSettingsService(new SqliteAppSettingRepository(manager), FIXED_CLOCK);
        SqliteKanjiCacheRepository cacheRepo = new SqliteKanjiCacheRepository(manager);
        OfflineKanjiDatasetService offlineDataset = new OfflineKanjiDatasetService();
        KanjiLookupService service = new KanjiLookupService(
                cacheRepo, offlineDataset, null, settingsService, FIXED_CLOCK);

        // Chữ 鞄 nằm ngoài tập 2.136 Jouyou Kanji nhưng đã được lưu đệm trong kanji_cache
        assertFalse(service.hasOfflineKanji("鞄"));
        cacheRepo.save(new KanjiInfo(
                "鞄",
                14,
                null,
                null,
                List.of("革", "包"),
                List.of("ハク", "ホウ"),
                List.of("かばん"),
                List.of("suitcase", "briefcase"),
                KanjiDataSource.ONLINE_API,
                FIXED_NOW
        ));

        // Tìm theo chính ký tự Kanji phải trả về chữ 鞄 đầu tiên
        List<KanjiInfo> exactMatches = service.searchKanji("鞄", null, 20);
        assertFalse(exactMatches.isEmpty());
        assertEquals("鞄", exactMatches.getFirst().kanji());

        // Tìm theo cách đọc Kun'yomi hoặc nghĩa tiếng Anh phải tìm thấy chữ đã lưu đệm
        List<KanjiInfo> readingMatches = service.searchKanji("かばん", null, 20);
        assertTrue(readingMatches.stream().anyMatch(item -> "鞄".equals(item.kanji())));

        List<KanjiInfo> meaningMatches = service.searchKanji("briefcase", null, 20);
        assertTrue(meaningMatches.stream().anyMatch(item -> "鞄".equals(item.kanji())));

        // Khi lọc JLPT N5, chữ ngoài Jouyou không có cấp độ N5 sẽ bị loại khỏi kết quả
        List<KanjiInfo> n5Matches = service.searchKanji("鞄", "N5", 20);
        assertTrue(n5Matches.isEmpty());
    }
}
