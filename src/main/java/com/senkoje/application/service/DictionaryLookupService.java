package com.senkoje.application.service;

import com.senkoje.domain.model.DictionaryEntry;
import com.senkoje.domain.model.DictionaryLanguage;
import com.senkoje.domain.model.DictionarySearchQuery;
import com.senkoje.domain.model.DictionarySearchResult;
import com.senkoje.domain.model.NormalizedDictionaryQuery;
import com.senkoje.domain.repository.DictionaryRepository;
import com.senkoje.infrastructure.dictionary.OfflineDictionaryDataset;
import com.senkoje.infrastructure.dictionary.OfflineDictionaryDatasetLoader;
import com.senkoje.infrastructure.nlp.KanaConverter;
import com.senkoje.infrastructure.nlp.RomajiSearchNormalizer;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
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
    private volatile boolean initialized;

    /**
     * Khởi tạo dịch vụ tra cứu từ điển với kho lưu trữ SQLite và bộ nạp tài nguyên ngoại tuyến.
     *
     * @param dictionaryRepository kho lưu trữ từ điển
     * @param datasetLoader bộ nạp dữ liệu từ điển ngoại tuyến từ tài nguyên JSON
     */
    public DictionaryLookupService(
            DictionaryRepository dictionaryRepository,
            OfflineDictionaryDatasetLoader datasetLoader
    ) {
        this.dictionaryRepository = Objects.requireNonNull(
                dictionaryRepository, "dictionaryRepository must not be null");
        this.datasetLoader = Objects.requireNonNull(
                datasetLoader, "datasetLoader must not be null");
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

        List<DictionaryEntry> entries = dictionaryRepository.search(normalized);
        List<String> extractedKanji = extractUniqueKanji(query.rawQuery(), entries);
        boolean usedRelaxedRomajiMatch = detectRelaxedRomajiMatch(entries, normalized);
        return new DictionarySearchResult(query, entries, extractedKanji, usedRelaxedRomajiMatch);
    }

    private DictionarySearchResult searchEnglish(DictionarySearchQuery query) {
        NormalizedDictionaryQuery normalized = NormalizedDictionaryQuery.fromRawQuery(query);
        List<DictionaryEntry> entries = dictionaryRepository.search(normalized);
        return new DictionarySearchResult(query, entries, List.of(), false);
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
