package com.senkoje.application.service;

import com.senkoje.domain.model.DictionaryEntry;
import com.senkoje.domain.model.DictionaryLanguage;
import com.senkoje.domain.model.DictionarySearchQuery;
import com.senkoje.domain.model.DictionarySearchResult;
import com.senkoje.domain.model.NormalizedDictionaryQuery;
import com.senkoje.domain.repository.DictionaryOnlineCacheRepository;
import com.senkoje.domain.repository.DictionaryRepository;
import com.senkoje.infrastructure.dictionary.OfflineDictionaryDataset;
import com.senkoje.infrastructure.dictionary.OfflineDictionaryDatasetLoader;
import com.senkoje.infrastructure.dictionary.OnlineDictionaryApiClient;
import com.senkoje.infrastructure.nlp.KanaConverter;
import com.senkoje.infrastructure.nlp.RomajiSearchNormalizer;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Dịch vụ điều phối tra cứu từ điển song ngữ ngoại tuyến (tiếng Nhật và tiếng Anh).
 * Hỗ trợ khởi tạo nạp dữ liệu lười, lặp lại an toàn (idempotent), chuẩn hóa truy vấn Romaji
 * không phân biệt trường âm và trích xuất chữ Hán từ kết quả tiếng Nhật để liên kết với trình tra cứu Kanji.
 */
public class DictionaryLookupService {

    private static final Logger LOGGER = LoggerFactory.getLogger(DictionaryLookupService.class);

    private final DictionaryRepository dictionaryRepository;
    private final OfflineDictionaryDatasetLoader datasetLoader;
    private final DictionaryOnlineCacheRepository onlineCacheRepository;
    private final OnlineDictionaryApiClient onlineApiClient;
    private final AppSettingsService appSettingsService;
    private final Clock clock;
    private volatile boolean initialized;

    /**
     * Nguồn dữ liệu của kết quả tra cứu từ điển trực tuyến tùy chọn.
     */
    public enum OnlineLookupSource {
        OFFLINE,
        CACHED,
        ONLINE,
        DISABLED,
        UNAVAILABLE
    }

    /**
     * Kết quả trả về của thao tác tra cứu từ điển trực tuyến tùy chọn kèm nguồn gốc dữ liệu.
     *
     * @param result kết quả tìm kiếm chuẩn
     * @param source nguồn dữ liệu (CACHED, ONLINE, DISABLED hoặc UNAVAILABLE)
     */
    public record OnlineSearchOutcome(
            DictionarySearchResult result,
            OnlineLookupSource source
    ) {
    }

    /**
     * Khởi tạo dịch vụ tra cứu từ điển thuần ngoại tuyến (tương thích ngược).
     *
     * @param dictionaryRepository kho lưu trữ từ điển
     * @param datasetLoader bộ nạp dữ liệu từ điển ngoại tuyến từ tài nguyên JSON
     */
    public DictionaryLookupService(
            DictionaryRepository dictionaryRepository,
            OfflineDictionaryDatasetLoader datasetLoader
    ) {
        this(dictionaryRepository, datasetLoader, null, null, null, Clock.systemUTC());
    }

    /**
     * Khởi tạo dịch vụ tra cứu từ điển đầy đủ kèm bộ nhớ đệm SQLite và trình khách API trực tuyến tùy chọn.
     *
     * @param dictionaryRepository kho lưu trữ từ điển ngoại tuyến
     * @param datasetLoader bộ nạp bộ từ điển ngoại tuyến
     * @param onlineCacheRepository kho lưu trữ bộ nhớ đệm trực tuyến (có thể null)
     * @param onlineApiClient trình khách HTTP Jisho / Free Dictionary tùy chọn (có thể null)
     * @param appSettingsService dịch vụ cấu hình đọc cờ opt-in (có thể null)
     * @param clock nguồn thời gian ứng dụng
     */
    public DictionaryLookupService(
            DictionaryRepository dictionaryRepository,
            OfflineDictionaryDatasetLoader datasetLoader,
            DictionaryOnlineCacheRepository onlineCacheRepository,
            OnlineDictionaryApiClient onlineApiClient,
            AppSettingsService appSettingsService,
            Clock clock
    ) {
        this.dictionaryRepository = Objects.requireNonNull(
                dictionaryRepository, "dictionaryRepository must not be null");
        this.datasetLoader = Objects.requireNonNull(
                datasetLoader, "datasetLoader must not be null");
        this.onlineCacheRepository = onlineCacheRepository;
        this.onlineApiClient = onlineApiClient;
        this.appSettingsService = appSettingsService;
        this.clock = clock == null ? Clock.systemUTC() : clock;
    }

    /**
     * Đảm bảo cả hai bộ từ điển ngoại tuyến (JA và EN) đã được nạp đầy đủ vào SQLite
     * với đúng phiên bản hiện tại. Phương thức an toàn luồng và lặp lại nhanh (idempotent).
     */
    public void ensureInitialized() {
        if (initialized) {
            return;
        }
        synchronized (this) {
            if (initialized) {
                return;
            }
            for (OfflineDictionaryDataset dataset : datasetLoader.loadAllDatasets()) {
                boolean seeded = dictionaryRepository.seedIfOutdated(
                        dataset.datasetKey(),
                        dataset.version(),
                        dataset.language(),
                        dataset.entries()
                );
                if (seeded) {
                    LOGGER.info("Seeded offline {} dictionary ({} entries, version {}) into SQLite",
                            dataset.language(), dataset.entries().size(), dataset.version());
                }
            }
            initialized = true;
        }
    }

    /**
     * Kiểm tra dịch vụ đã hoàn tất khởi tạo nạp dữ liệu trong phiên làm việc hiện tại hay chưa.
     *
     * @return true nếu đã sẵn sàng tra cứu
     */
    public boolean isInitialized() {
        return initialized;
    }

    /**
     * Trả về tổng số mục từ hiện có trong kho từ điển theo ngôn ngữ.
     *
     * @param language ngôn ngữ cần đếm (JA hoặc EN)
     * @return số lượng mục từ đã lưu trong SQLite
     */
    public long countEntries(DictionaryLanguage language) {
        Objects.requireNonNull(language, "language must not be null");
        ensureInitialized();
        return dictionaryRepository.countByLanguage(language);
    }

    /**
     * Tra cứu từ điển ngoại tuyến theo truy vấn đầu vào, trả về danh sách kết quả đã xếp hạng,
     * danh sách chữ Hán duy nhất (với JA) và cờ báo khớp Romaji rút gọn trường âm.
     *
     * @param query truy vấn tìm kiếm
     * @return kết quả tra cứu từ điển bất biến
     */
    public DictionarySearchResult search(DictionarySearchQuery query) {
        if (query == null) {
            return DictionarySearchResult.empty(new DictionarySearchQuery(DictionaryLanguage.JA, ""));
        }
        if (query.isBlankQuery()) {
            return DictionarySearchResult.empty(query);
        }

        ensureInitialized();

        if (query.language() == DictionaryLanguage.JA) {
            return searchJapanese(query);
        }
        return searchEnglish(query);
    }

    /**
     * Phương thức tiện ích tra cứu nhanh không cần tự khởi tạo đối tượng truy vấn.
     *
     * @param language ngôn ngữ cần tra cứu
     * @param rawQuery chuỗi truy vấn thô
     * @return kết quả tra cứu từ điển
     */
    public DictionarySearchResult search(DictionaryLanguage language, String rawQuery) {
        DictionaryLanguage safeLanguage = language == null ? DictionaryLanguage.JA : language;
        return search(new DictionarySearchQuery(safeLanguage, rawQuery));
    }

    /**
     * Tra cứu trực tiếp một mục từ ngoại tuyến theo khóa định danh duy nhất (entryKey).
     *
     * @param entryKey khóa định danh mục từ (ví dụ: "ja:taberu", "ja:jm:1311110")
     * @return mục từ tương ứng nếu tồn tại trong SQLite
     */
    public Optional<DictionaryEntry> findByEntryKey(String entryKey) {
        if (entryKey == null || entryKey.isBlank()) {
            return Optional.empty();
        }
        ensureInitialized();
        return dictionaryRepository.findByEntryKey(entryKey.trim());
    }

    /**
     * Tìm các từ vựng tiếng Nhật chứa một chữ Hán (Kanji) cụ thể từ từ điển ngoại tuyến SQLite.
     *
     * @param kanjiChar ký tự chữ Hán cần tìm từ vựng minh họa
     * @param limit số lượng kết quả tối đa
     * @return danh sách bất biến các từ vựng chứa chữ Hán đó
     */
    public List<DictionaryEntry> findWordsContainingKanji(String kanjiChar, int limit) {
        if (kanjiChar == null || kanjiChar.isBlank() || limit <= 0) {
            return List.of();
        }
        ensureInitialized();
        return dictionaryRepository.findWordsContainingKanji(kanjiChar.trim(), limit);
    }

    /**
     * Chọn ngẫu nhiên một mục từ trong từ điển ngoại tuyến theo ngôn ngữ và trình độ tùy chọn.
     *
     * @param language ngôn ngữ cần chọn (mặc định JA nếu null)
     * @param levelCode mã trình độ (null, rỗng hoặc ALL sẽ chọn mọi trình độ)
     * @param excludeEntryKey khóa mục từ cần loại trừ để tránh lặp lại khi có >= 2 kết quả
     * @return mục từ ngẫu nhiên nếu tìm thấy
     */
    public Optional<DictionaryEntry> pickRandomEntry(
            DictionaryLanguage language,
            String levelCode,
            String excludeEntryKey
    ) {
        DictionaryLanguage safeLanguage = language == null ? DictionaryLanguage.JA : language;
        ensureInitialized();
        String normalizedLevel = (levelCode == null || levelCode.isBlank() || "ALL".equalsIgnoreCase(levelCode.trim()))
                ? null
                : levelCode.trim().toUpperCase(Locale.ROOT);
        String normalizedExclude = (excludeEntryKey == null || excludeEntryKey.isBlank())
                ? null
                : excludeEntryKey.trim();
        return dictionaryRepository.findRandomEntry(safeLanguage, normalizedLevel, normalizedExclude);
    }

    /**
     * Kiểm tra tùy chọn tra cứu từ điển trực tuyến có đang được người dùng bật hay không (mặc định false).
     *
     * @return true nếu được phép gọi API trực tuyến khi người dùng chủ động nhấn Tìm trực tuyến
     */
    public boolean isOnlineLookupEnabled() {
        return appSettingsService != null && appSettingsService.isOnlineDictionaryLookupEnabled();
    }

    /**
     * Thực hiện tra cứu bổ sung trực tuyến theo yêu cầu tường minh của người dùng.
     * Luôn ưu tiên đọc từ bảng dictionary_online_cache trước; chỉ gọi Jisho / Free Dictionary API
     * khi tùy chọn onlineDictionaryLookupEnabled = true và cache chưa có dữ liệu.
     *
     * @param language ngôn ngữ cần tra cứu (JA hoặc EN)
     * @param rawQuery từ khóa tìm kiếm
     * @return kết quả kèm nguồn gốc (CACHED, ONLINE, DISABLED hoặc UNAVAILABLE)
     */
    public OnlineSearchOutcome searchOnline(DictionaryLanguage language, String rawQuery) {
        DictionaryLanguage safeLang = language == null ? DictionaryLanguage.JA : language;
        DictionarySearchQuery query = new DictionarySearchQuery(safeLang, rawQuery == null ? "" : rawQuery);
        if (query.isBlankQuery()) {
            return new OnlineSearchOutcome(DictionarySearchResult.empty(query), OnlineLookupSource.OFFLINE);
        }

        String normalizedKey = query.rawQuery().trim().toLowerCase(Locale.ROOT);
        // Bước 1: Kiểm tra bộ nhớ đệm SQLite cục bộ trước (100% ngoại tuyến)
        if (onlineCacheRepository != null) {
            List<DictionaryEntry> cached = onlineCacheRepository.findByLanguageAndQuery(safeLang, normalizedKey);
            if (!cached.isEmpty()) {
                List<String> kanji = safeLang == DictionaryLanguage.JA
                        ? extractUniqueKanji(query.rawQuery(), cached)
                        : List.of();
                return new OnlineSearchOutcome(
                        new DictionarySearchResult(query, cached, kanji, false),
                        OnlineLookupSource.CACHED
                );
            }
        }

        // Bước 2: Chặn tuyệt đối mọi cuộc gọi mạng nếu người dùng chưa bật tùy chọn trong Cài đặt
        if (!isOnlineLookupEnabled() || onlineApiClient == null) {
            return new OnlineSearchOutcome(DictionarySearchResult.empty(query), OnlineLookupSource.DISABLED);
        }

        // Bước 3: Gọi API trực tuyến và lưu đệm ngay vào SQLite cho các lần tra cứu ngoại tuyến sau này
        List<DictionaryEntry> fetched = onlineApiClient.search(safeLang, query.rawQuery());
        if (fetched.isEmpty()) {
            return new OnlineSearchOutcome(DictionarySearchResult.empty(query), OnlineLookupSource.UNAVAILABLE);
        }

        if (onlineCacheRepository != null) {
            String provider = safeLang == DictionaryLanguage.JA ? "jisho" : "freedictionary";
            onlineCacheRepository.saveEntries(safeLang, normalizedKey, fetched, provider, clock.instant());
        }

        List<String> kanji = safeLang == DictionaryLanguage.JA
                ? extractUniqueKanji(query.rawQuery(), fetched)
                : List.of();
        return new OnlineSearchOutcome(
                new DictionarySearchResult(query, fetched, kanji, false),
                OnlineLookupSource.ONLINE
        );
    }

    private DictionarySearchResult searchJapanese(DictionarySearchQuery query) {
        RomajiSearchNormalizer.SearchQueryProfile profile = RomajiSearchNormalizer.buildSearchProfile(query.rawQuery());
        NormalizedDictionaryQuery normalized = new NormalizedDictionaryQuery(
                query,
                profile.containsKanji(),
                profile.containsKana(),
                profile.hiraganaCandidate(),
                profile.katakanaCandidate(),
                profile.collapsedKanaKey(),
                profile.compactRomajiKey()
        );

        List<DictionaryEntry> entries = mergeWithCachedEntries(DictionaryLanguage.JA, query.rawQuery(), dictionaryRepository.search(normalized));
        List<String> extractedKanji = extractUniqueKanji(query.rawQuery(), entries);
        boolean usedRelaxedRomajiMatch = detectRelaxedRomajiMatch(entries, normalized);
        return new DictionarySearchResult(query, entries, extractedKanji, usedRelaxedRomajiMatch);
    }

    private DictionarySearchResult searchEnglish(DictionarySearchQuery query) {
        NormalizedDictionaryQuery normalized = NormalizedDictionaryQuery.fromRawQuery(query);
        List<DictionaryEntry> entries = mergeWithCachedEntries(DictionaryLanguage.EN, query.rawQuery(), dictionaryRepository.search(normalized));
        return new DictionarySearchResult(query, entries, List.of(), false);
    }

    private List<DictionaryEntry> mergeWithCachedEntries(
            DictionaryLanguage language,
            String rawQuery,
            List<DictionaryEntry> offlineEntries
    ) {
        if (onlineCacheRepository == null || rawQuery == null || rawQuery.isBlank()) {
            return offlineEntries;
        }
        List<DictionaryEntry> cached = onlineCacheRepository.findByLanguageAndQuery(language, rawQuery.trim().toLowerCase(Locale.ROOT));
        if (cached.isEmpty()) {
            return offlineEntries;
        }
        List<DictionaryEntry> merged = new ArrayList<>(offlineEntries);
        Set<String> seenTerms = new LinkedHashSet<>();
        for (DictionaryEntry entry : offlineEntries) {
            seenTerms.add(entry.term().toLowerCase(Locale.ROOT));
        }
        for (DictionaryEntry entry : cached) {
            if (seenTerms.add(entry.term().toLowerCase(Locale.ROOT))) {
                merged.add(entry);
            }
        }
        return List.copyOf(merged);
    }

    private static List<String> extractUniqueKanji(String rawQuery, List<DictionaryEntry> entries) {
        Set<String> kanjiSet = new LinkedHashSet<>();
        collectKanji(rawQuery, kanjiSet);
        for (DictionaryEntry entry : entries) {
            collectKanji(entry.term(), kanjiSet);
        }
        return List.copyOf(kanjiSet);
    }

    private static void collectKanji(String text, Set<String> target) {
        if (text == null || text.isEmpty()) {
            return;
        }
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (KanaConverter.isKanji(ch)) {
                target.add(String.valueOf(ch));
            }
        }
    }

    private static boolean detectRelaxedRomajiMatch(
            List<DictionaryEntry> entries,
            NormalizedDictionaryQuery normalized
    ) {
        if (entries.isEmpty()) {
            return false;
        }
        String collapsed = normalized.collapsedKanaKey();
        String compact = normalized.compactRomajiKey();
        if (collapsed.isEmpty() && compact.isEmpty()) {
            return false;
        }
        String raw = normalized.query().rawQuery();
        String hira = normalized.hiraganaCandidate();
        String kata = normalized.katakanaCandidate();

        for (DictionaryEntry entry : entries) {
            boolean exactMatch = entry.term().equals(raw)
                    || entry.reading().equals(raw)
                    || entry.readingHiragana().equals(raw)
                    || (!hira.isEmpty() && (entry.term().equals(hira)
                    || entry.reading().equals(hira)
                    || entry.readingHiragana().equals(hira)))
                    || (!kata.isEmpty() && (entry.term().equals(kata)
                    || entry.reading().equals(kata)));
            if (!exactMatch) {
                boolean relaxedMatch = (!collapsed.isEmpty() && entry.collapsedKanaKey().equals(collapsed))
                        || (!compact.isEmpty() && entry.compactRomajiKey().equals(compact));
                if (relaxedMatch) {
                    return true;
                }
            }
        }
        return false;
    }
}
