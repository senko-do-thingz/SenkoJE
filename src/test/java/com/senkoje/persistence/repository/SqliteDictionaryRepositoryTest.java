package com.senkoje.persistence.repository;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.domain.model.DictionaryEntry;
import com.senkoje.domain.model.DictionaryLanguage;
import com.senkoje.domain.model.DictionarySearchQuery;
import com.senkoje.domain.model.NormalizedDictionaryQuery;
import com.senkoje.persistence.migration.DatabaseMigrator;
import com.senkoje.persistence.sqlite.SqliteConnectionManager;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Kiểm thử tích hợp SQLite và FTS5 cho {@link SqliteDictionaryRepository}:
 * nạp lặp lại an toàn (idempotent), chèn theo lô, xếp hạng kết quả, lọc trình độ và chống lỗi cú pháp FTS5.
 */
class SqliteDictionaryRepositoryTest {

    @TempDir
    Path tempDir;

    private SqliteDictionaryRepository repository;

    @BeforeEach
    void setUp() throws SQLException {
        SqliteConnectionManager connectionManager = new SqliteConnectionManager(tempDir.resolve("dictionary-repo.db"));
        new DatabaseMigrator(connectionManager).migrate();
        repository = new SqliteDictionaryRepository(connectionManager);
    }

    @Test
    void shouldSeedIdempotentlyAndReseedWhenVersionChanges() {
        List<DictionaryEntry> initialEntries = List.of(
                sampleJaEntry("ja:koko", "ここ", "ここ", "N5", "ở đây", "here", "ここ", "ここ", "koko", List.of()),
                sampleJaEntry("ja:koukou", "高校", "こうこう", "N4", "trường cấp ba", "high school",
                        "こうこう", "ここ", "koko", List.of("高", "校"))
        );

        assertTrue(repository.seedIfOutdated("ja_test", "v1", DictionaryLanguage.JA, initialEntries));
        assertEquals(2L, repository.countByLanguage(DictionaryLanguage.JA));
        assertEquals(Optional.of("v1"), repository.findDatasetVersion("ja_test"));

        // Gọi lại với cùng phiên bản phải bỏ qua nhanh (idempotent)
        assertFalse(repository.seedIfOutdated("ja_test", "v1", DictionaryLanguage.JA, initialEntries));
        assertEquals(2L, repository.countByLanguage(DictionaryLanguage.JA));

        // Khi tăng phiên bản phải thay thế dữ liệu sạch sẽ trong giao dịch
        List<DictionaryEntry> updatedEntries = List.of(
                sampleJaEntry("ja:tokyo", "東京", "とうきょう", "N5", "Tokyo", "Tokyo",
                        "とうきょう", "ときょ", "tokyo", List.of("東", "京"))
        );
        assertTrue(repository.seedIfOutdated("ja_test", "v2", DictionaryLanguage.JA, updatedEntries));
        assertEquals(1L, repository.countByLanguage(DictionaryLanguage.JA));
        assertEquals(Optional.of("v2"), repository.findDatasetVersion("ja_test"));
    }

    @Test
    void shouldRankExactKanaMatchAheadOfRelaxedLongVowelMatchAndSupportLevelFilter() {
        repository.upsertBatch(List.of(
                sampleJaEntry("ja:koukou", "高校", "こうこう", "N4", "trường cấp ba", "high school",
                        "こうこう", "ここ", "koko", List.of("高", "校")),
                sampleJaEntry("ja:koko", "ここ", "ここ", "N5", "ở đây", "here",
                        "ここ", "ここ", "koko", List.of()),
                sampleJaEntry("ja:toshokan", "図書館", "としょかん", "N5", "thư viện", "library",
                        "としょかん", "としょかん", "toshokan", List.of("図", "書", "館"))
        ));

        NormalizedDictionaryQuery kokoQuery = new NormalizedDictionaryQuery(
                new DictionarySearchQuery(DictionaryLanguage.JA, "koko"),
                false, false, "ここ", "ココ", "ここ", "koko"
        );
        List<DictionaryEntry> results = repository.search(kokoQuery);

        assertEquals(2, results.size());
        assertEquals("ここ", results.get(0).term());
        assertEquals("高校", results.get(1).term());

        // Kiểm tra lọc theo trình độ N4 chỉ trả về 高校
        NormalizedDictionaryQuery n4Query = new NormalizedDictionaryQuery(
                new DictionarySearchQuery(DictionaryLanguage.JA, "koko", "N4"),
                false, false, "ここ", "ココ", "ここ", "koko"
        );
        List<DictionaryEntry> n4Results = repository.search(n4Query);
        assertEquals(1, n4Results.size());
        assertEquals("高校", n4Results.get(0).term());

        // Kiểm tra tìm kiếm FTS5 theo nghĩa tiếng Việt tìm thấy 図書館
        List<DictionaryEntry> meaningResults = repository.search(
                new DictionarySearchQuery(DictionaryLanguage.JA, "thư viện"));
        assertFalse(meaningResults.isEmpty());
        assertEquals("図書館", meaningResults.get(0).term());
    }

    @Test
    void shouldSafelyHandleFtsSpecialCharactersAndBlankQueriesWithoutCrashing() {
        repository.upsertBatch(List.of(
                sampleEnEntry("en:library", "library", "/ˈlaɪ.brər.i/", "A1", "thư viện", "building with books"),
                sampleEnEntry("en:context", "context", "/ˈkɒn.tekst/", "B1", "ngữ cảnh", "surrounding text")
        ));

        assertTrue(repository.search(new DictionarySearchQuery(DictionaryLanguage.EN, "")).isEmpty());
        assertTrue(repository.search(new DictionarySearchQuery(DictionaryLanguage.EN, "   ")).isEmpty());

        for (String trickyQuery : List.of("c++", "(test)", "\"", "\"unclosed", "AND OR NOT", "***", "a:b^2", "()[]{}")) {
            assertDoesNotThrow(() -> repository.search(new DictionarySearchQuery(DictionaryLanguage.EN, trickyQuery)),
                    "FTS5 query must not throw on punctuation input: " + trickyQuery);
        }

        // Xác minh hàm xây dựng truy vấn FTS5 trả về chuỗi rỗng khi chỉ có ký tự đặc biệt
        assertEquals("", SqliteDictionaryRepository.buildSafeFtsQuery("\"***()"));
        assertEquals("\"c\"*", SqliteDictionaryRepository.buildSafeFtsQuery("c++"));
        assertEquals("\"test\"*", SqliteDictionaryRepository.buildSafeFtsQuery("(test)"));
    }

    @Test
    void shouldPickRandomEntryWithLanguageLevelAndExclusionFallback() {
        repository.upsertBatch(List.of(
                sampleJaEntry("ja:n5:1", "学生", "がくせい", "N5", "học sinh", "student",
                        "がくせい", "がくせい", "gakusei", List.of("学", "生")),
                sampleJaEntry("ja:n5:2", "先生", "せんせい", "N5", "giáo viên", "teacher",
                        "せんせい", "せんせ", "sensei", List.of("先", "生")),
                sampleJaEntry("ja:n3:1", "経験", "けいけん", "N3", "kinh nghiệm", "experience",
                        "けいけん", "けいけん", "keiken", List.of("経", "験")),
                sampleEnEntry("en:b1:1", "strategy", "/ˈstræt.ə.dʒi/", "B1", "chiến lược", "strategy")
        ));

        // Khi có >= 2 mục khớp JA + N5, loại trừ mục hiện tại phải trả về mục còn lại
        var excludedPick = repository.findRandomEntry(DictionaryLanguage.JA, "N5", "ja:n5:1");
        assertTrue(excludedPick.isPresent());
        assertEquals("ja:n5:2", excludedPick.get().entryKey());

        // Khi chỉ có đúng 1 mục khớp EN + B1, loại trừ chính nó vẫn fallback an toàn về mục duy nhất đó
        var singleFallback = repository.findRandomEntry(DictionaryLanguage.EN, "B1", "en:b1:1");
        assertTrue(singleFallback.isPresent());
        assertEquals("en:b1:1", singleFallback.get().entryKey());

        // Khi không có mục nào khớp bộ lọc EN + C2 -> trả về Optional.empty() an toàn
        var emptyPick = repository.findRandomEntry(DictionaryLanguage.EN, "C2", null);
        assertTrue(emptyPick.isEmpty());
    }

    @Test
    void shouldFindEntryByExactEntryKeyAndHandleMissOrBlank() {
        repository.upsertBatch(List.of(
                sampleJaEntry("ja:taberu", "食べる", "たべる", "N5", "ăn", "to eat",
                        "たべる", "たべる", "taberu", List.of("食")),
                sampleJaEntry("ja:jm:1311110", "私", "わたし", "N5", "tôi", "I",
                        "わたし", "わたし", "watashi", List.of("私"))
        ));

        Optional<DictionaryEntry> taberu = repository.findByEntryKey("ja:taberu");
        assertTrue(taberu.isPresent());
        assertEquals("食べる", taberu.get().term());
        assertEquals("たべる", taberu.get().reading());

        Optional<DictionaryEntry> watashi = repository.findByEntryKey("  ja:jm:1311110  ");
        assertTrue(watashi.isPresent());
        assertEquals("私", watashi.get().term());

        assertTrue(repository.findByEntryKey("ja:missing").isEmpty());
        assertTrue(repository.findByEntryKey(null).isEmpty());
        assertTrue(repository.findByEntryKey("   ").isEmpty());
    }

    private static DictionaryEntry sampleJaEntry(
            String key,
            String term,
            String reading,
            String level,
            String meaningVi,
            String meaningEn,
            String readingHiragana,
            String collapsedKanaKey,
            String compactRomajiKey,
            List<String> kanjiChars
    ) {
        return new DictionaryEntry(
                key,
                DictionaryLanguage.JA,
                term,
                reading,
                term,
                "",
                "",
                "noun",
                level,
                List.of(meaningVi),
                List.of(meaningEn),
                "",
                "",
                "",
                "",
                readingHiragana,
                collapsedKanaKey,
                compactRomajiKey,
                kanjiChars
        );
    }

    private static DictionaryEntry sampleEnEntry(
            String key,
            String term,
            String ipa,
            String level,
            String meaningVi,
            String meaningEn
    ) {
        return new DictionaryEntry(
                key,
                DictionaryLanguage.EN,
                term,
                "",
                "",
                ipa,
                "",
                "noun",
                level,
                List.of(meaningVi),
                List.of(meaningEn),
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                List.of()
        );
    }
}
