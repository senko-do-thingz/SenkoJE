package com.senkoje.persistence.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.domain.model.DictionaryEntry;
import com.senkoje.domain.model.DictionaryLanguage;
import com.senkoje.persistence.migration.DatabaseMigrator;
import com.senkoje.persistence.sqlite.SqliteConnectionManager;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Kiểm thử tích hợp SQLite cho SqliteDictionaryOnlineCacheRepository,
 * bảo đảm bộ nhớ đệm trực tuyến độc lập với dictionary_entries và không bị xóa khi nâng cấp bộ từ điển ngoại tuyến.
 */
class SqliteDictionaryOnlineCacheRepositoryTest {

    @TempDir
    Path tempDir;

    @Test
    void shouldPersistCacheSeparatelyAndSurviveOfflineDictionaryReseeding() throws Exception {
        SqliteConnectionManager manager = new SqliteConnectionManager(tempDir.resolve("online-cache.db"));
        new DatabaseMigrator(manager).migrate();

        SqliteDictionaryOnlineCacheRepository cacheRepo = new SqliteDictionaryOnlineCacheRepository(manager);
        SqliteDictionaryRepository offlineRepo = new SqliteDictionaryRepository(manager);

        DictionaryEntry onlineEntry = new DictionaryEntry(
                "online:freedict:serendipity:noun:0",
                DictionaryLanguage.EN,
                "serendipity",
                "",
                "",
                "/ˌsɛɹ.ənˈdɪp.ɪ.ti/",
                "",
                "noun",
                "",
                List.of(),
                List.of("The occurrence of finding valuable things not sought for."),
                "It was pure serendipity.",
                "",
                "",
                "It was pure serendipity.",
                "",
                "",
                "",
                List.of()
        );

        cacheRepo.saveEntries(
                DictionaryLanguage.EN,
                "serendipity",
                List.of(onlineEntry),
                "freedictionary",
                Instant.parse("2026-12-13T15:00:00Z")
        );
        assertEquals(1, cacheRepo.countCachedEntries());

        // Mô phỏng nâng cấp phiên bản từ điển ngoại tuyến qua seedIfOutdated
        offlineRepo.seedIfOutdated("en_dictionary_core", "v-test-2", DictionaryLanguage.EN, List.of());

        // Bộ nhớ đệm trực tuyến vẫn còn nguyên vẹn
        List<DictionaryEntry> loaded = cacheRepo.findByLanguageAndQuery(DictionaryLanguage.EN, "SERENDIPITY");
        assertEquals(1, loaded.size());
        assertEquals("serendipity", loaded.getFirst().term());
        assertTrue(loaded.getFirst().entryKey().startsWith("online:freedict:"));
    }
}
