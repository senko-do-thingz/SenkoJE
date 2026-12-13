package com.senkoje.persistence.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.domain.model.KanjiDataSource;
import com.senkoje.domain.model.KanjiInfo;
import com.senkoje.persistence.migration.DatabaseMigrator;
import com.senkoje.persistence.sqlite.SqliteConnectionManager;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Kiểm thử tích hợp SQLite cho kho lưu trữ bộ nhớ đệm chữ Hán SqliteKanjiCacheRepository.
 */
class SqliteKanjiCacheRepositoryTest {

    @TempDir
    Path tempDir;

    @Test
    void shouldSaveUpdateReadAndDeleteKanjiCacheEntries() throws SQLException {
        SqliteConnectionManager manager = new SqliteConnectionManager(tempDir.resolve("kanji-cache.db"));
        new DatabaseMigrator(manager).migrate();
        SqliteKanjiCacheRepository repository = new SqliteKanjiCacheRepository(manager);

        assertEquals(0L, repository.countCached());
        assertTrue(repository.findByKanji("猫").isEmpty());

        Instant fetchedAt = Instant.parse("2026-12-13T04:00:00Z");
        KanjiInfo cat = new KanjiInfo(
                "猫",
                11,
                3,
                8,
                List.of("Animal", "Seedling"),
                List.of("ビョウ"),
                List.of("ねこ"),
                List.of("cat"),
                KanjiDataSource.ONLINE_API,
                fetchedAt
        );
        repository.save(cat);

        assertEquals(1L, repository.countCached());
        Optional<KanjiInfo> loadedOpt = repository.findByKanji("猫");
        assertTrue(loadedOpt.isPresent());
        KanjiInfo loaded = loadedOpt.get();
        assertEquals("猫", loaded.kanji());
        assertEquals(11, loaded.strokes());
        assertEquals(3, loaded.jlptLevel());
        assertEquals(8, loaded.grade());
        assertEquals(List.of("Animal", "Seedling"), loaded.radicals());
        assertEquals(List.of("ビョウ"), loaded.onyomi());
        assertEquals(List.of("ねこ"), loaded.kunyomi());
        assertEquals(List.of("cat"), loaded.meanings());
        // Bản ghi tải từ ONLINE_API sau khi lưu đệm phải được đọc lại với nguồn ONLINE_CACHE
        assertEquals(KanjiDataSource.ONLINE_CACHE, loaded.source());
        assertEquals(fetchedAt, loaded.fetchedAt());

        // Kiểm tra cập nhật ghi đè (upsert) khi làm mới dữ liệu
        Instant refreshedAt = Instant.parse("2026-12-13T05:00:00Z");
        KanjiInfo updatedCat = new KanjiInfo(
                "猫",
                11,
                3,
                8,
                List.of("Animal"),
                List.of("ビョウ"),
                List.of("ねこ"),
                List.of("cat", "feline"),
                KanjiDataSource.ONLINE_API,
                refreshedAt
        );
        repository.save(updatedCat);
        assertEquals(1L, repository.countCached());
        assertEquals(List.of("cat", "feline"), repository.findByKanji("猫").orElseThrow().meanings());

        // Kiểm tra xóa bản ghi
        assertTrue(repository.deleteByKanji("猫"));
        assertFalse(repository.deleteByKanji("猫"));
        assertEquals(0L, repository.countCached());
    }
}
