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
                fetchedAt,
                List.of("M15,20 L40,45", "M50,15 L50,90"),
                List.of("MIÊU"),
                List.of("Khuyển", "Thảo", "Điền"),
                List.of("con mèo"),
                94,
                List.of("犭", "艹", "田")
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
        assertEquals(94, loaded.mainRadicalNumber());
        assertEquals(List.of("犭", "艹", "田"), loaded.components());
        assertEquals(List.of("MIÊU"), loaded.hanViet());
        assertEquals(List.of("Khuyển", "Thảo", "Điền"), loaded.radicalsVi());
        assertEquals(List.of("con mèo"), loaded.meaningsVi());
        assertEquals(List.of("M15,20 L40,45", "M50,15 L50,90"), loaded.strokePaths());
        // Bản ghi tải từ ONLINE_API sau khi lưu đệm phải được đọc lại với nguồn ONLINE_CACHE
        assertEquals(KanjiDataSource.ONLINE_CACHE, loaded.source());
        assertEquals(fetchedAt, loaded.fetchedAt());

        // Kiểm tra cập nhật ghi đè (upsert) toàn bộ trường mở rộng khi làm mới dữ liệu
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
                refreshedAt,
                List.of("M15,20 L40,45"),
                List.of("MIÊU", "MÈO"),
                List.of("Khuyển"),
                List.of("con mèo", "họ mèo"),
                94,
                List.of("犭", "苗")
        );
        repository.save(updatedCat);
        assertEquals(1L, repository.countCached());
        KanjiInfo reloaded = repository.findByKanji("猫").orElseThrow();
        assertEquals(List.of("cat", "feline"), reloaded.meanings());
        assertEquals(94, reloaded.mainRadicalNumber());
        assertEquals(List.of("犭", "苗"), reloaded.components());
        assertEquals(List.of("MIÊU", "MÈO"), reloaded.hanViet());
        assertEquals(List.of("Khuyển"), reloaded.radicalsVi());
        assertEquals(List.of("con mèo", "họ mèo"), reloaded.meaningsVi());
        assertEquals(List.of("M15,20 L40,45"), reloaded.strokePaths());

        // Kiểm tra xóa bản ghi
        assertTrue(repository.deleteByKanji("猫"));
        assertFalse(repository.deleteByKanji("猫"));
        assertEquals(0L, repository.countCached());
    }
}
