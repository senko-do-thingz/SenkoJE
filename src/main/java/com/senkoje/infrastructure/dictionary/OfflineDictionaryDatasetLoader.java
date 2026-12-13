package com.senkoje.infrastructure.dictionary;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.senkoje.domain.model.DictionaryEntry;
import com.senkoje.domain.model.DictionaryLanguage;
import com.senkoje.infrastructure.nlp.KanaConverter;
import com.senkoje.infrastructure.nlp.RomajiSearchNormalizer;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.zip.GZIPInputStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Bộ nạp tài nguyên từ điển song ngữ ngoại tuyến (tiếng Nhật và tiếng Anh) từ tệp JSON trong classpath.
 * Tự động chuẩn hóa khóa Hiragana, khóa rút gọn trường âm Kana/Romaji và trích xuất chữ Hán cho mỗi mục từ JA.
 */
public class OfflineDictionaryDatasetLoader {

    private static final Logger LOGGER = LoggerFactory.getLogger(OfflineDictionaryDatasetLoader.class);

    public static final String DEFAULT_JA_RESOURCE = "/dictionary/ja_dictionary_core.json.gz";
    public static final String DEFAULT_EN_RESOURCE = "/dictionary/en_dictionary_core.json.gz";

    private final String jaResourcePath;
    private final String enResourcePath;
    private final ObjectMapper objectMapper;

    /**
     * Khởi tạo bộ nạp với đường dẫn tài nguyên JSON mặc định cho từ điển tiếng Nhật và tiếng Anh.
     */
    public OfflineDictionaryDatasetLoader() {
        this(DEFAULT_JA_RESOURCE, DEFAULT_EN_RESOURCE);
    }

    /**
     * Khởi tạo bộ nạp với đường dẫn tài nguyên tùy chỉnh (hữu ích cho kiểm thử tự động).
     *
     * @param jaResourcePath đường dẫn tệp từ điển tiếng Nhật trong classpath
     * @param enResourcePath đường dẫn tệp từ điển tiếng Anh trong classpath
     */
    public OfflineDictionaryDatasetLoader(String jaResourcePath, String enResourcePath) {
        this.jaResourcePath = Objects.requireNonNull(jaResourcePath, "jaResourcePath must not be null");
        this.enResourcePath = Objects.requireNonNull(enResourcePath, "enResourcePath must not be null");
        this.objectMapper = new ObjectMapper();
    }

    /**
     * Nạp bộ từ điển tiếng Nhật ngoại tuyến từ tài nguyên JSON.
     *
     * @return gói dữ liệu từ điển tiếng Nhật đã chuẩn hóa đầy đủ khóa tìm kiếm
     */
    public OfflineDictionaryDataset loadJapaneseDataset() {
        return loadDataset(jaResourcePath, DictionaryLanguage.JA);
    }

    /**
     * Nạp bộ từ điển tiếng Anh ngoại tuyến từ tài nguyên JSON.
     *
     * @return gói dữ liệu từ điển tiếng Anh đã chuẩn hóa
     */
    public OfflineDictionaryDataset loadEnglishDataset() {
        return loadDataset(enResourcePath, DictionaryLanguage.EN);
    }

    /**
     * Nạp cả hai bộ từ điển ngoại tuyến (tiếng Nhật và tiếng Anh).
     *
     * @return danh sách hai gói dữ liệu từ điển theo thứ tự JA, EN
     */
    public List<OfflineDictionaryDataset> loadAllDatasets() {
        return List.of(loadJapaneseDataset(), loadEnglishDataset());
    }

    private OfflineDictionaryDataset loadDataset(String resourcePath, DictionaryLanguage expectedLanguage) {
        try (InputStream rawStream = getClass().getResourceAsStream(resourcePath)) {
            if (rawStream == null) {
                throw new IllegalStateException("Bundled offline dictionary resource not found: " + resourcePath);
            }
            InputStream stream = resourcePath.endsWith(".gz")
                    ? new GZIPInputStream(rawStream)
                    : rawStream;
            RawDatasetPayload payload = objectMapper.readValue(stream, RawDatasetPayload.class);
            if (payload == null || payload.entries() == null) {
                throw new IllegalStateException("Bundled offline dictionary resource is empty: " + resourcePath);
            }

            DictionaryLanguage language = DictionaryLanguage.fromCode(payload.language())
                    .orElse(expectedLanguage);
            if (language != expectedLanguage) {
                throw new IllegalStateException(
                        "Dictionary resource language mismatch for " + resourcePath
                                + ": expected " + expectedLanguage + " but found " + language);
            }

            List<DictionaryEntry> entries = new ArrayList<>(payload.entries().size());
            Set<String> seenKeys = new LinkedHashSet<>(payload.entries().size());
            for (RawEntry raw : payload.entries()) {
                if (raw == null) {
                    continue;
                }
                DictionaryEntry entry = mapEntry(raw, language);
                if (!seenKeys.add(entry.entryKey())) {
                    throw new IllegalStateException(
                            "Duplicate dictionary entry_key detected in " + resourcePath + ": " + entry.entryKey());
                }
                entries.add(entry);
            }

            OfflineDictionaryDataset dataset = new OfflineDictionaryDataset(
                    payload.datasetKey(),
                    payload.version(),
                    language,
                    entries
            );
            LOGGER.info("Loaded {} offline {} dictionary entries (version {}) from {}",
                    entries.size(), language, dataset.version(), resourcePath);
            return dataset;
        } catch (IOException exception) {
            throw new IllegalStateException(
                    "Failed to load bundled offline dictionary resource: " + resourcePath, exception);
        }
    }

    private DictionaryEntry mapEntry(RawEntry raw, DictionaryLanguage language) {
        String term = safeTrim(raw.term());
        String reading = safeTrim(raw.reading());
        String readingHiragana = "";
        String collapsedKanaKey = "";
        String compactRomajiKey = "";
        List<String> kanjiChars = List.of();

        if (language == DictionaryLanguage.JA) {
            String kanaSource = reading.isEmpty() ? term : reading;
            readingHiragana = safeTrim(raw.readingHiragana());
            if (readingHiragana.isEmpty() && !kanaSource.isEmpty()) {
                readingHiragana = KanaConverter.katakanaToHiragana(kanaSource);
            }

            collapsedKanaKey = safeTrim(raw.collapsedKanaKey());
            if (collapsedKanaKey.isEmpty() && !readingHiragana.isEmpty()) {
                collapsedKanaKey = RomajiSearchNormalizer.collapseLongVowelsKana(readingHiragana);
            }

            compactRomajiKey = safeTrim(raw.compactRomajiKey());
            if (compactRomajiKey.isEmpty() && !readingHiragana.isEmpty()) {
                compactRomajiKey = RomajiSearchNormalizer.toNormalizedCompactRomajiKey(readingHiragana);
            }

            kanjiChars = extractUniqueKanji(term);
        }

        return new DictionaryEntry(
                raw.entryKey(),
                language,
                term,
                reading,
                raw.furigana(),
                raw.ipa(),
                raw.hanViet(),
                raw.partOfSpeech(),
                raw.level(),
                raw.meaningsVi(),
                raw.meaningsEn(),
                raw.exampleSentence(),
                raw.exampleReading(),
                raw.exampleMeaningVi(),
                raw.exampleMeaningEn(),
                readingHiragana,
                collapsedKanaKey,
                compactRomajiKey,
                kanjiChars
        );
    }

    /**
     * Trích xuất danh sách các ký tự chữ Hán (Kanji) duy nhất theo đúng thứ tự xuất hiện trong chuỗi.
     *
     * @param text chuỗi tiếng Nhật cần trích xuất chữ Hán
     * @return danh sách bất biến các ký tự Kanji duy nhất
     */
    public static List<String> extractUniqueKanji(String text) {
        if (text == null || text.isEmpty()) {
            return List.of();
        }
        Set<String> unique = new LinkedHashSet<>();
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (KanaConverter.isKanji(ch)) {
                unique.add(String.valueOf(ch));
            }
        }
        return List.copyOf(unique);
    }

    private static String safeTrim(String value) {
        return value == null ? "" : value.trim();
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record RawDatasetPayload(
            @JsonProperty("dataset_key") String datasetKey,
            String version,
            String language,
            List<RawEntry> entries
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record RawEntry(
            @JsonProperty("entry_key") String entryKey,
            String term,
            String reading,
            String furigana,
            String ipa,
            @JsonProperty("han_viet") String hanViet,
            @JsonProperty("part_of_speech") String partOfSpeech,
            String level,
            @JsonProperty("meanings_vi") List<String> meaningsVi,
            @JsonProperty("meanings_en") List<String> meaningsEn,
            @JsonProperty("example_sentence") String exampleSentence,
            @JsonProperty("example_reading") String exampleReading,
            @JsonProperty("example_meaning_vi") String exampleMeaningVi,
            @JsonProperty("example_meaning_en") String exampleMeaningEn,
            @JsonProperty("reading_hiragana") String readingHiragana,
            @JsonProperty("collapsed_kana_key") String collapsedKanaKey,
            @JsonProperty("compact_romaji_key") String compactRomajiKey
    ) {
    }
}
