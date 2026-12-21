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
}
