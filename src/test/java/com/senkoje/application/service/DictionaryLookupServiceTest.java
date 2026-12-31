package com.senkoje.application.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.application.service.DictionaryLookupService.OnlineLookupSource;
import com.senkoje.application.service.DictionaryLookupService.OnlineSearchOutcome;
import com.senkoje.domain.model.DictionaryEntry;
import com.senkoje.domain.model.DictionaryLanguage;
import com.senkoje.domain.model.DictionarySearchQuery;
import com.senkoje.domain.model.DictionarySearchResult;
import com.senkoje.infrastructure.dictionary.OfflineDictionaryDatasetLoader;
import com.senkoje.infrastructure.dictionary.OnlineDictionaryApiClient;
import com.senkoje.persistence.migration.DatabaseMigrator;
import com.senkoje.persistence.repository.SqliteAppSettingRepository;
import com.senkoje.persistence.repository.SqliteDictionaryOnlineCacheRepository;
import com.senkoje.persistence.repository.SqliteDictionaryRepository;
import com.senkoje.persistence.sqlite.SqliteConnectionManager;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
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

    @Test
    void shouldBlockOnlineCallsByDefaultAndCacheResultsWhenOptInEnabled() {
        AppSettingsService settingsService = new AppSettingsService(new SqliteAppSettingRepository(connectionManager));
        SqliteDictionaryOnlineCacheRepository cacheRepo = new SqliteDictionaryOnlineCacheRepository(connectionManager);
        AtomicInteger networkCalls = new AtomicInteger(0);

        OnlineDictionaryApiClient stubOnlineClient = new OnlineDictionaryApiClient() {
            @Override
            public List<DictionaryEntry> search(DictionaryLanguage language, String rawQuery) {
                networkCalls.incrementAndGet();
                return parseFreeDictionaryResponse("""
                        [
                          {
                            "word": "petrichor",
                            "phonetic": "/ˈpɛt.ɹɪ.kɔː/",
                            "meanings": [
                              {
                                "partOfSpeech": "noun",
                                "definitions": [
                                  { "definition": "The earthy scent produced when rain falls on dry soil." }
                                ]
                              }
                            ]
                          }
                        ]
                        """, rawQuery);
            }
        };

        DictionaryLookupService service = new DictionaryLookupService(
                new SqliteDictionaryRepository(connectionManager),
                new OfflineDictionaryDatasetLoader(),
                cacheRepo,
                stubOnlineClient,
                settingsService,
                Clock.fixed(Instant.parse("2026-12-13T16:00:00Z"), ZoneOffset.UTC)
        );

        // Mặc định opt-in = false -> chặn hoàn toàn cuộc gọi mạng
        assertFalse(service.isOnlineLookupEnabled());
        OnlineSearchOutcome disabledOutcome = service.searchOnline(DictionaryLanguage.EN, "petrichor");
        assertEquals(OnlineLookupSource.DISABLED, disabledOutcome.source());
        assertEquals(0, networkCalls.get());

        // Bật opt-in -> lần đầu gọi API và lưu vào SQLite cache
        settingsService.setOnlineDictionaryLookupEnabled(true);
        OnlineSearchOutcome onlineOutcome = service.searchOnline(DictionaryLanguage.EN, "petrichor");
        assertEquals(OnlineLookupSource.ONLINE, onlineOutcome.source());
        assertEquals(1, onlineOutcome.result().entries().size());
        assertEquals("petrichor", onlineOutcome.result().entries().getFirst().term());
        assertEquals(1, networkCalls.get());

        // Lần thứ hai trả về trực tiếp từ SQLite cache với 0 cuộc gọi mạng mới
        OnlineSearchOutcome cachedOutcome = service.searchOnline(DictionaryLanguage.EN, "petrichor");
        assertEquals(OnlineLookupSource.CACHED, cachedOutcome.source());
        assertEquals(1, cachedOutcome.result().entries().size());
        assertEquals(1, networkCalls.get());
    }

    @Test
    void shouldFindWordsContainingKanjiForAiGekiAndUtsu() {
        List<DictionaryEntry> aiWords = lookupService.findWordsContainingKanji("愛", 10);
        List<String> aiTerms = aiWords.stream().map(DictionaryEntry::term).toList();
        assertTrue(aiWords.size() >= 5, "Expected at least 5 words containing 愛, got: " + aiTerms);
        assertTrue(aiTerms.containsAll(List.of("愛", "愛する", "可愛い", "愛情", "恋愛")),
                "Expected curated 愛 words in results: " + aiTerms);

        List<DictionaryEntry> gekiWords = lookupService.findWordsContainingKanji("撃", 10);
        List<String> gekiTerms = gekiWords.stream().map(DictionaryEntry::term).toList();
        assertTrue(gekiWords.size() >= 5, "Expected at least 5 words containing 撃, got: " + gekiTerms);
        assertTrue(gekiTerms.contains("攻撃"), "Expected 攻撃 in 撃 words: " + gekiTerms);
        assertTrue(gekiTerms.contains("射撃"), "Expected 射撃 in 撃 words: " + gekiTerms);
        assertTrue(gekiTerms.contains("衝撃"), "Expected 衝撃 in 撃 words: " + gekiTerms);

        List<DictionaryEntry> utsuWords = lookupService.findWordsContainingKanji("鬱", 10);
        List<String> utsuTerms = utsuWords.stream().map(DictionaryEntry::term).toList();
        assertTrue(utsuTerms.contains("憂鬱"), "Expected 憂鬱 in 鬱 words: " + utsuTerms);
        assertTrue(utsuTerms.contains("鬱病"), "Expected 鬱病 in 鬱 words: " + utsuTerms);

        // Đầu vào rỗng hoặc giới hạn <= 0 trả về danh sách rỗng an toàn
        assertTrue(lookupService.findWordsContainingKanji(null, 10).isEmpty());
        assertTrue(lookupService.findWordsContainingKanji("   ", 10).isEmpty());
        assertTrue(lookupService.findWordsContainingKanji("愛", 0).isEmpty());
    }

    @Test
    void shouldPickRandomEntriesRespectingLanguageLevelAndNonRepeat() {
        var firstJaN5 = lookupService.pickRandomEntry(DictionaryLanguage.JA, "N5", null);
        assertTrue(firstJaN5.isPresent());
        assertEquals(DictionaryLanguage.JA, firstJaN5.get().language());
        assertEquals("N5", firstJaN5.get().level());

        var secondJaN5 = lookupService.pickRandomEntry(DictionaryLanguage.JA, "N5", firstJaN5.get().entryKey());
        assertTrue(secondJaN5.isPresent());
        assertEquals("N5", secondJaN5.get().level());
        assertNotEquals(firstJaN5.get().entryKey(), secondJaN5.get().entryKey());

        var enB1 = lookupService.pickRandomEntry(DictionaryLanguage.EN, "B1", null);
        assertTrue(enB1.isPresent());
        assertEquals(DictionaryLanguage.EN, enB1.get().language());
        assertEquals("B1", enB1.get().level());

        // Bộ lọc trình độ không tồn tại trả về rỗng an toàn
        assertTrue(lookupService.pickRandomEntry(DictionaryLanguage.EN, "Z9", null).isEmpty());
    }

    @Test
    void shouldFindExactOfflineEntriesByEntryKeyAndReturnEmptyOnMissOrBlank() {
        var taberu = lookupService.findByEntryKey("ja:taberu");
        assertTrue(taberu.isPresent(), "Expected dictionary hit for ja:taberu");
        assertEquals("ja:taberu", taberu.get().entryKey());
        assertEquals("食べる", taberu.get().term());
        assertFalse(taberu.get().meaningsVi().isEmpty());

        var watashi = lookupService.findByEntryKey("  ja:jm:1311110  ");
        assertTrue(watashi.isPresent(), "Expected dictionary hit for trimmed ja:jm:1311110");
        assertEquals("ja:jm:1311110", watashi.get().entryKey());
        assertEquals("私", watashi.get().term());

        assertTrue(lookupService.findByEntryKey("ja:nonexistent_entry_key").isEmpty());
        assertTrue(lookupService.findByEntryKey(null).isEmpty());
        assertTrue(lookupService.findByEntryKey("   ").isEmpty());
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
