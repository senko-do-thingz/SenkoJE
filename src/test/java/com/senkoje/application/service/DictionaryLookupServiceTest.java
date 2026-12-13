package com.senkoje.application.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.domain.model.DictionaryEntry;
import com.senkoje.domain.model.DictionaryLanguage;
import com.senkoje.domain.model.DictionarySearchQuery;
import com.senkoje.domain.model.DictionarySearchResult;
import com.senkoje.infrastructure.dictionary.OfflineDictionaryDatasetLoader;
import com.senkoje.persistence.migration.DatabaseMigrator;
import com.senkoje.persistence.repository.SqliteDictionaryRepository;
import com.senkoje.persistence.sqlite.SqliteConnectionManager;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Kiểm thử dịch vụ tra cứu từ điển ngoại tuyến {@link DictionaryLookupService}:
 * xếp hạng khớp Romaji không cần dấu trường âm, khớp nghĩa tiếng Việt/tiếng Anh,
 * trích xuất chữ Hán và xử lý an toàn đầu vào rỗng hoặc chứa ký tự đặc biệt FTS5.
 */
class DictionaryLookupServiceTest {

    @TempDir
    Path tempDir;

    private SqliteConnectionManager connectionManager;
    private DictionaryLookupService lookupService;

    @BeforeEach
    void setUp() throws SQLException {
        connectionManager = new SqliteConnectionManager(tempDir.resolve("dictionary-service.db"));
        new DatabaseMigrator(connectionManager).migrate();
        SqliteDictionaryRepository repository = new SqliteDictionaryRepository(connectionManager);
        OfflineDictionaryDatasetLoader loader = new OfflineDictionaryDatasetLoader();
        lookupService = new DictionaryLookupService(repository, loader);
    }

    @Test
    void shouldPrioritizeExactKanaKokoAheadOfRelaxedLongVowelKoukou() {
        DictionarySearchResult result = lookupService.search(DictionaryLanguage.JA, "koko");

        assertTrue(result.entries().size() >= 2, "Expected both ここ and 高校 to match 'koko'");
        assertEquals("ここ", result.entries().get(0).term());
        assertTrue(result.entries().stream().anyMatch(entry -> "高校".equals(entry.term())));
        int kokoIndex = indexOfTerm(result.entries(), "ここ");
        int koukouIndex = indexOfTerm(result.entries(), "高校");
        assertTrue(kokoIndex < koukouIndex, "Exact Kana 'ここ' must rank ahead of relaxed 'こうこう (高校)'");
        assertTrue(result.usedRelaxedRomajiMatch(), "Should flag relaxed Romaji matching when 高校 matches 'koko'");
        assertTrue(result.extractedKanji().containsAll(List.of("高", "校")));
    }

    @Test
    void shouldFindTokyoAcrossKanjiKanaMacronAndNonMacronRomajiVariants() {
        for (String query : List.of("tokyo", "toukyou", "tōkyō", "とうきょう", "東京")) {
            DictionarySearchResult result = lookupService.search(DictionaryLanguage.JA, query);
            assertFalse(result.entries().isEmpty(), "Expected match for query: " + query);
            assertEquals("東京", result.entries().get(0).term(),
                    "Expected 東京 as top result for query: " + query);
            assertTrue(result.extractedKanji().containsAll(List.of("東", "京")));
        }

        // Xác minh cờ khớp mở rộng bật đúng khi người dùng gõ không trường âm "tokyo"
        assertTrue(lookupService.search(DictionaryLanguage.JA, "tokyo").usedRelaxedRomajiMatch());
        assertFalse(lookupService.search(DictionaryLanguage.JA, "東京").usedRelaxedRomajiMatch());
    }

    @Test
    void shouldFindLoanwordsAndAssimilatedRomajiAndVietnameseMeaningsInJapaneseDictionary() {
        // Từ ngoại lai Katakana có dấu trường âm ー
        for (String coffeeQuery : List.of("kohi", "koohii", "コーヒー")) {
            DictionarySearchResult coffeeResult = lookupService.search(DictionaryLanguage.JA, coffeeQuery);
            assertFalse(coffeeResult.entries().isEmpty(), "Expected match for coffee query: " + coffeeQuery);
            assertEquals("コーヒー", coffeeResult.entries().get(0).term());
        }

        // Đồng hóa âm mũi m -> n (shimbun -> しんぶん -> 新聞)
        DictionarySearchResult shinbunResult = lookupService.search(DictionaryLanguage.JA, "shimbun");
        assertFalse(shinbunResult.entries().isEmpty());
        assertEquals("新聞", shinbunResult.entries().get(0).term());

        // Tra cứu theo nghĩa tiếng Việt và tiếng Anh trong từ điển tiếng Nhật
        DictionarySearchResult viResult = lookupService.search(DictionaryLanguage.JA, "thư viện");
        assertFalse(viResult.entries().isEmpty());
        assertEquals("図書館", viResult.entries().get(0).term());
        assertEquals(List.of("図", "書", "館"), viResult.extractedKanji().subList(0, 3));

        DictionarySearchResult enMeaningResult = lookupService.search(DictionaryLanguage.JA, "library");
        assertFalse(enMeaningResult.entries().isEmpty());
        assertEquals("図書館", enMeaningResult.entries().get(0).term());
    }

    @Test
    void shouldSearchEnglishDictionaryByTermPrefixLevelAndVietnameseMeaning() {
        DictionarySearchResult exact = lookupService.search(DictionaryLanguage.EN, "library");
        assertFalse(exact.entries().isEmpty());
        assertEquals("library", exact.entries().get(0).term());
        assertTrue(exact.extractedKanji().isEmpty());
        assertFalse(exact.usedRelaxedRomajiMatch());

        DictionarySearchResult viMeaning = lookupService.search(DictionaryLanguage.EN, "thư viện");
        assertFalse(viMeaning.entries().isEmpty());
        assertEquals("library", viMeaning.entries().get(0).term());

        DictionarySearchResult levelFiltered = lookupService.search(
                new DictionarySearchQuery(DictionaryLanguage.EN, "c", "C2", 20));
        assertFalse(levelFiltered.entries().isEmpty());
        assertTrue(levelFiltered.entries().stream().allMatch(entry -> "C2".equals(entry.level())));
    }

    @Test
    void shouldHandleNullEmptyAndSpecialCharacterQueriesSafelyAndRemainIdempotent() {
        assertTrue(lookupService.search(null).entries().isEmpty());
        assertTrue(lookupService.search(DictionaryLanguage.JA, null).entries().isEmpty());
        assertTrue(lookupService.search(DictionaryLanguage.JA, "   ").entries().isEmpty());
        assertTrue(lookupService.search(DictionaryLanguage.EN, "").entries().isEmpty());

        for (String special : List.of("c++", "(test)", "\"", "AND NOT", "foo:bar*")) {
            assertDoesNotThrow(() -> lookupService.search(DictionaryLanguage.JA, special));
            assertDoesNotThrow(() -> lookupService.search(DictionaryLanguage.EN, special));
        }

        // Tra cứu các từ ghép Jouyou mở rộng (攻撃, 射撃, 憂鬱, 鬱病)
        for (String compound : List.of("攻撃", "射撃", "憂鬱", "鬱病")) {
            DictionarySearchResult res = lookupService.search(DictionaryLanguage.JA, compound);
            assertFalse(res.entries().isEmpty(), "Expected expanded JA match for " + compound);
            assertEquals(compound, res.entries().get(0).term());
        }

        // Gọi ensureInitialized nhiều lần và trên thực thể mới dùng chung SQLite vẫn nhanh và giữ nguyên số lượng
        lookupService.ensureInitialized();
        long jaCount = lookupService.countEntries(DictionaryLanguage.JA);
        long enCount = lookupService.countEntries(DictionaryLanguage.EN);
        assertTrue(jaCount >= 2000, "Expected at least 2,000 JA entries in SQLite");
        assertTrue(enCount >= 1500, "Expected at least 1,500 EN entries in SQLite");

        DictionaryLookupService secondService = new DictionaryLookupService(
                new SqliteDictionaryRepository(connectionManager),
                new OfflineDictionaryDatasetLoader()
        );
        secondService.ensureInitialized();
        assertEquals(jaCount, secondService.countEntries(DictionaryLanguage.JA));
        assertEquals(enCount, secondService.countEntries(DictionaryLanguage.EN));
    }

    private static int indexOfTerm(List<DictionaryEntry> entries, String term) {
        for (int i = 0; i < entries.size(); i++) {
            if (term.equals(entries.get(i).term())) {
                return i;
            }
        }
        return -1;
    }
}
