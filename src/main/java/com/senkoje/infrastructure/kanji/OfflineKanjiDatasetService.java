package com.senkoje.infrastructure.kanji;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.senkoje.domain.model.KanjiDataSource;
import com.senkoje.domain.model.KanjiInfo;
import com.senkoje.infrastructure.nlp.KanaConverter;
import com.senkoje.infrastructure.nlp.RomajiSearchNormalizer;
import java.io.IOException;
import java.io.InputStream;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Dịch vụ tra cứu chữ Hán ngoại tuyến dựa trên tập dữ liệu 2.136 chữ Jouyou Kanji (nguồn KANJIDIC2)
 * và tập dữ liệu thứ tự nét viết tay (nguồn KanjiVG) được đóng gói sẵn trong tài nguyên ứng dụng.
 * Cả hai tệp đều được nạp lười một lần và lưu trong bộ nhớ để tra cứu tức thì.
 */
public class OfflineKanjiDatasetService {

    private static final Logger LOGGER = LoggerFactory.getLogger(OfflineKanjiDatasetService.class);
    private static final Pattern COMBINING_MARKS = Pattern.compile("\\p{InCombiningDiacriticalMarks}+");

    public static final String DEFAULT_DATASET_RESOURCE = "/kanji/jouyou_kanji.json";
    public static final String DEFAULT_STROKES_RESOURCE = "/kanji/kanji_strokes.json";
    public static final String DEFAULT_RADICAL_STROKES_RESOURCE = "/kanji/radical_strokes.json";

    private static final TypeReference<Map<String, DatasetEntry>> DATASET_MAP_TYPE = new TypeReference<>() {
    };
    private static final TypeReference<Map<String, List<String>>> STROKES_MAP_TYPE = new TypeReference<>() {
    };

    private final String resourcePath;
    private final String strokesResourcePath;
    private final String radicalStrokesResourcePath;
    private final ObjectMapper objectMapper;
    private volatile Map<String, KanjiInfo> cachedEntries;
    private volatile Map<String, List<String>> cachedStrokePaths;
    private volatile Map<String, List<String>> cachedRadicalStrokePaths;

    /**
     * Khởi tạo dịch vụ với tệp dữ liệu Jouyou Kanji và tệp thứ tự nét viết mặc định trong classpath.
     */
    public OfflineKanjiDatasetService() {
        this(DEFAULT_DATASET_RESOURCE, DEFAULT_STROKES_RESOURCE, DEFAULT_RADICAL_STROKES_RESOURCE);
    }

    /**
     * Khởi tạo dịch vụ với đường dẫn tài nguyên JSON tùy chỉnh (hữu ích cho kiểm thử).
     *
     * @param resourcePath đường dẫn tài nguyên trong classpath
     */
    public OfflineKanjiDatasetService(String resourcePath) {
        this(resourcePath, DEFAULT_STROKES_RESOURCE, DEFAULT_RADICAL_STROKES_RESOURCE);
    }

    /**
     * Khởi tạo dịch vụ với đường dẫn tùy chỉnh cho cả dữ liệu từ điển Kanji và dữ liệu nét viết SVG.
     *
     * @param resourcePath đường dẫn tệp dữ liệu từ điển Kanji trong classpath
     * @param strokesResourcePath đường dẫn tệp dữ liệu nét viết KanjiVG trong classpath
     */
    public OfflineKanjiDatasetService(String resourcePath, String strokesResourcePath) {
        this(resourcePath, strokesResourcePath, DEFAULT_RADICAL_STROKES_RESOURCE);
    }

    /**
     * Khởi tạo dịch vụ với đường dẫn tùy chỉnh cho dữ liệu Kanji, nét viết Kanji và nét viết bộ thủ Khang Hy.
     *
     * @param resourcePath đường dẫn tệp dữ liệu từ điển Kanji trong classpath
     * @param strokesResourcePath đường dẫn tệp dữ liệu nét viết KanjiVG trong classpath
     * @param radicalStrokesResourcePath đường dẫn tệp dữ liệu nét viết bổ sung cho bộ thủ và biến thể
     */
    public OfflineKanjiDatasetService(
            String resourcePath,
            String strokesResourcePath,
            String radicalStrokesResourcePath
    ) {
        this.resourcePath = Objects.requireNonNull(resourcePath, "resourcePath must not be null");
        this.strokesResourcePath = Objects.requireNonNull(strokesResourcePath, "strokesResourcePath must not be null");
        this.radicalStrokesResourcePath = Objects.requireNonNull(
                radicalStrokesResourcePath, "radicalStrokesResourcePath must not be null");
        this.objectMapper = new ObjectMapper();
    }

    /**
     * Tra cứu thông tin chữ Hán từ tập dữ liệu ngoại tuyến đóng gói sẵn, kèm danh sách đường dẫn nét viết SVG nếu có.
     *
     * @param kanjiChar ký tự chữ Hán cần tra cứu
     * @return thông tin chữ Hán nếu tồn tại trong tập Jouyou Kanji ngoại tuyến
     */
    public Optional<KanjiInfo> findByKanji(String kanjiChar) {
        if (kanjiChar == null || kanjiChar.isBlank()) {
            return Optional.empty();
        }
        String trimmed = kanjiChar.trim();
        KanjiInfo base = loadDatasetIfNeeded().get(trimmed);
        if (base == null) {
            return Optional.empty();
        }
        List<String> strokes = findStrokePaths(trimmed);
        return Optional.of(strokes.isEmpty() ? base : base.withStrokePaths(strokes));
    }

    /**
     * Tra cứu danh sách đường dẫn SVG theo đúng thứ tự nét viết tay (hệ tọa độ 109x109 của KanjiVG).
     *
     * @param kanjiChar ký tự chữ Hán cần lấy nét viết
     * @return danh sách bất biến các chuỗi đường dẫn SVG, hoặc danh sách rỗng nếu không có dữ liệu
     */
    public List<String> findStrokePaths(String kanjiChar) {
        if (kanjiChar == null || kanjiChar.isBlank()) {
            return List.of();
        }
        String trimmed = kanjiChar.trim();
        List<String> paths = loadStrokesIfNeeded().get(trimmed);
        if (paths != null && !paths.isEmpty()) {
            return paths;
        }
        List<String> radicalPaths = loadRadicalStrokesIfNeeded().get(trimmed);
        return radicalPaths == null ? List.of() : radicalPaths;
    }

    /**
     * Trả về tổng số bộ thủ và biến thể bổ sung có dữ liệu nét viết SVG trong radical_strokes.json.
     *
     * @return số lượng mục nét viết bổ sung của bộ thủ
     */
    public int radicalStrokeDatasetSize() {
        return loadRadicalStrokesIfNeeded().size();
    }

    /**
     * Trả về tổng số mục chữ Hán có trong tập dữ liệu ngoại tuyến.
     *
     * @return số lượng chữ Hán ngoại tuyến
     */
    public int size() {
        return loadDatasetIfNeeded().size();
    }

    /**
     * Trả về tổng số chữ Hán có dữ liệu thứ tự nét viết SVG trong tập KanjiVG ngoại tuyến.
     *
     * @return số lượng chữ Hán có dữ liệu nét viết
     */
    public int strokeDatasetSize() {
        return loadStrokesIfNeeded().size();
    }

    /**
     * Trả về toàn bộ các mục chữ Hán ngoại tuyến trong tập Jouyou Kanji (phục vụ kiểm thử toàn vẹn dữ liệu).
     *
     * @return tập hợp bất biến các bản ghi KanjiInfo ngoại tuyến
     */
    public Collection<KanjiInfo> findAll() {
        return loadDatasetIfNeeded().values();
    }

    /**
     * Tìm kiếm toàn bộ 2.136 chữ Jouyou Kanji ngoại tuyến theo ký tự Kanji, âm Hán-Việt (có hoặc không dấu),
     * âm On/Kun bằng Kana hoặc Romaji không cần dấu trường âm, và nghĩa tiếng Việt hoặc tiếng Anh.
     *
     * @param rawQuery chuỗi truy vấn tìm kiếm
     * @param levelFilter lọc trình độ JLPT (N5-N1 hoặc null/ALL để lấy tất cả)
     * @param limit giới hạn số kết quả trả về
     * @return danh sách bất biến các chữ Hán phù hợp đã xếp hạng theo độ liên quan
     */
    public List<KanjiInfo> searchKanji(String rawQuery, String levelFilter, int limit) {
        if (rawQuery == null || rawQuery.isBlank() || limit <= 0) {
            return List.of();
        }
        String trimmed = rawQuery.trim();
        Integer targetJlpt = parseJlptLevel(levelFilter);

        String queryLower = trimmed.toLowerCase(Locale.ROOT);
        String queryFolded = foldDiacritics(trimmed);
        String queryHiragana = KanaConverter.katakanaToHiragana(trimmed);
        String queryCollapsedKana = RomajiSearchNormalizer.collapseLongVowelsKana(queryHiragana);
        String queryRomaji = RomajiSearchNormalizer.toNormalizedCompactRomajiKey(trimmed);

        List<ScoredKanji> matches = new ArrayList<>();
        for (KanjiInfo info : loadDatasetIfNeeded().values()) {
            if (targetJlpt != null && !targetJlpt.equals(info.jlptLevel())) {
                continue;
            }
            int score = scoreKanjiMatch(info, trimmed, queryLower, queryFolded, queryHiragana, queryCollapsedKana, queryRomaji);
            if (score > 0) {
                matches.add(new ScoredKanji(info, score));
            }
        }

        matches.sort(Comparator
                .comparingInt(ScoredKanji::score).reversed()
                .thenComparingInt(item -> item.info().jlptLevel() == null ? 0 : -item.info().jlptLevel())
                .thenComparingInt(item -> item.info().strokes()));

        int count = Math.min(limit, matches.size());
        List<KanjiInfo> results = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            KanjiInfo base = matches.get(i).info();
            List<String> strokes = findStrokePaths(base.kanji());
            results.add(strokes.isEmpty() ? base : base.withStrokePaths(strokes));
        }
        return List.copyOf(results);
    }

    private int scoreKanjiMatch(
            KanjiInfo info,
            String rawQuery,
            String queryLower,
            String queryFolded,
            String queryHiragana,
            String queryCollapsedKana,
            String queryRomaji
    ) {
        int best = 0;
        if (info.kanji().equals(rawQuery)) {
            return 1000;
        }
        if (rawQuery.contains(info.kanji())) {
            best = Math.max(best, 900);
        }

        // Khớp âm Hán-Việt (có dấu và không dấu)
        for (String hv : info.hanViet()) {
            String hvLower = hv.toLowerCase(Locale.ROOT);
            String hvFolded = foldDiacritics(hv);
            if (hvLower.equals(queryLower) || hvFolded.equals(queryFolded)) {
                best = Math.max(best, 800);
            } else if (hvFolded.startsWith(queryFolded)) {
                best = Math.max(best, 650);
            } else if (queryFolded.length() >= 2 && hvFolded.contains(queryFolded)) {
                best = Math.max(best, 500);
            }
        }

        // Khớp âm On'yomi và Kun'yomi theo Kana hoặc Romaji rút gọn trường âm
        best = Math.max(best, scoreReadings(info.onyomi(), queryHiragana, queryCollapsedKana, queryRomaji));
        best = Math.max(best, scoreReadings(info.kunyomi(), queryHiragana, queryCollapsedKana, queryRomaji));

        // Khớp nghĩa tiếng Việt và tiếng Anh
        for (String meaningVi : info.meaningsVi()) {
            best = Math.max(best, scoreMeaning(meaningVi, queryLower, queryFolded));
        }
        for (String meaningEn : info.meanings()) {
            best = Math.max(best, scoreMeaning(meaningEn, queryLower, queryFolded));
        }
        return best;
    }

    private int scoreReadings(
            List<String> readings,
            String queryHiragana,
            String queryCollapsedKana,
            String queryRomaji
    ) {
        int best = 0;
        for (String reading : readings) {
            String cleaned = reading.replace(".", "").replace("-", "").trim();
            if (cleaned.isEmpty()) {
                continue;
            }
            String hira = KanaConverter.katakanaToHiragana(cleaned);
            String collapsed = RomajiSearchNormalizer.collapseLongVowelsKana(hira);
            String romaji = RomajiSearchNormalizer.toNormalizedCompactRomajiKey(hira);

            if (!queryHiragana.isEmpty() && (hira.equals(queryHiragana) || collapsed.equals(queryCollapsedKana))) {
                best = Math.max(best, 760);
            } else if (!queryRomaji.isEmpty() && romaji.equals(queryRomaji)) {
                best = Math.max(best, 750);
            } else if (!queryHiragana.isEmpty() && (hira.startsWith(queryHiragana) || collapsed.startsWith(queryCollapsedKana))) {
                best = Math.max(best, 610);
            } else if (!queryRomaji.isEmpty() && queryRomaji.length() >= 2 && romaji.startsWith(queryRomaji)) {
                best = Math.max(best, 600);
            } else if (!queryRomaji.isEmpty() && queryRomaji.length() >= 3 && romaji.contains(queryRomaji)) {
                best = Math.max(best, 450);
            }
        }
        return best;
    }

    private int scoreMeaning(String meaning, String queryLower, String queryFolded) {
        if (meaning == null || meaning.isBlank()) {
            return 0;
        }
        String mLower = meaning.toLowerCase(Locale.ROOT).trim();
        String mFolded = foldDiacritics(meaning);
        if (mLower.equals(queryLower) || mFolded.equals(queryFolded)) {
            return 420;
        }
        if (queryFolded.length() >= 2 && (mLower.contains(queryLower) || mFolded.contains(queryFolded))) {
            return 320;
        }
        return 0;
    }

    /**
     * Tính điểm độ khớp của một bản ghi KanjiInfo bất kỳ (bao gồm cả mục đã lưu đệm ngoài Jouyou)
     * so với chuỗi truy vấn tìm kiếm.
     *
     * @param info bản ghi thông tin chữ Hán cần chấm điểm
     * @param rawQuery chuỗi truy vấn tìm kiếm
     * @return điểm độ khớp (lớn hơn 0 nếu khớp, 0 nếu không khớp)
     */
    public int scoreMatch(KanjiInfo info, String rawQuery) {
        if (info == null || rawQuery == null || rawQuery.isBlank()) {
            return 0;
        }
        String trimmed = rawQuery.trim();
        String queryLower = trimmed.toLowerCase(Locale.ROOT);
        String queryFolded = foldDiacritics(trimmed);
        String queryHiragana = KanaConverter.katakanaToHiragana(trimmed);
        String queryCollapsedKana = RomajiSearchNormalizer.collapseLongVowelsKana(queryHiragana);
        String queryRomaji = RomajiSearchNormalizer.toNormalizedCompactRomajiKey(trimmed);
        return scoreKanjiMatch(info, trimmed, queryLower, queryFolded, queryHiragana, queryCollapsedKana, queryRomaji);
    }

    /**
     * Phân tích bộ lọc trình độ JLPT (N5-N1 hoặc ALL/null) thành số nguyên tương ứng.
     *
     * @param levelFilter chuỗi bộ lọc trình độ
     * @return cấp độ JLPT (1..5) hoặc null nếu không lọc
     */
    public static Integer parseJlptLevel(String levelFilter) {
        if (levelFilter == null || levelFilter.isBlank() || "ALL".equalsIgnoreCase(levelFilter.trim())) {
            return null;
        }
        String normalized = levelFilter.trim().toUpperCase(Locale.ROOT);
        if (normalized.startsWith("N") && normalized.length() == 2) {
            try {
                return Integer.parseInt(normalized.substring(1));
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private static String foldDiacritics(String input) {
        if (input == null || input.isBlank()) {
            return "";
        }
        String normalized = Normalizer.normalize(input.trim(), Normalizer.Form.NFD);
        String stripped = COMBINING_MARKS.matcher(normalized).replaceAll("");
        return stripped.replace('đ', 'd').replace('Đ', 'd').toLowerCase(Locale.ROOT);
    }

    private record ScoredKanji(KanjiInfo info, int score) {
    }

    private Map<String, List<String>> loadStrokesIfNeeded() {
        Map<String, List<String>> existing = cachedStrokePaths;
        if (existing != null) {
            return existing;
        }
        synchronized (this) {
            if (cachedStrokePaths != null) {
                return cachedStrokePaths;
            }
            try (InputStream stream = getClass().getResourceAsStream(strokesResourcePath)) {
                if (stream == null) {
                    throw new IllegalStateException("Bundled offline kanji strokes dataset not found: " + strokesResourcePath);
                }
                Map<String, List<String>> rawMap = objectMapper.readValue(stream, STROKES_MAP_TYPE);
                Map<String, List<String>> resolved = new LinkedHashMap<>(rawMap.size());
                for (Map.Entry<String, List<String>> entry : rawMap.entrySet()) {
                    String kanji = entry.getKey();
                    List<String> paths = entry.getValue();
                    if (kanji == null || kanji.isBlank() || paths == null || paths.isEmpty()) {
                        continue;
                    }
                    resolved.put(kanji.trim(), List.copyOf(paths));
                }
                cachedStrokePaths = Collections.unmodifiableMap(resolved);
                LOGGER.info("Loaded {} offline KanjiVG stroke order entries from {}",
                        cachedStrokePaths.size(), strokesResourcePath);
                return cachedStrokePaths;
            } catch (IOException exception) {
                throw new IllegalStateException(
                        "Failed to load bundled offline kanji strokes dataset: " + strokesResourcePath, exception);
            }
        }
    }

    private Map<String, List<String>> loadRadicalStrokesIfNeeded() {
        Map<String, List<String>> existing = cachedRadicalStrokePaths;
        if (existing != null) {
            return existing;
        }
        synchronized (this) {
            if (cachedRadicalStrokePaths != null) {
                return cachedRadicalStrokePaths;
            }
            try (InputStream stream = getClass().getResourceAsStream(radicalStrokesResourcePath)) {
                if (stream == null) {
                    LOGGER.warn("Bundled offline radical strokes dataset not found: {}", radicalStrokesResourcePath);
                    cachedRadicalStrokePaths = Map.of();
                    return cachedRadicalStrokePaths;
                }
                Map<String, List<String>> rawMap = objectMapper.readValue(stream, STROKES_MAP_TYPE);
                Map<String, List<String>> resolved = new LinkedHashMap<>(rawMap.size());
                for (Map.Entry<String, List<String>> entry : rawMap.entrySet()) {
                    String glyph = entry.getKey();
                    List<String> paths = entry.getValue();
                    if (glyph == null || glyph.isBlank() || paths == null || paths.isEmpty()) {
                        continue;
                    }
                    resolved.put(glyph.trim(), List.copyOf(paths));
                }
                cachedRadicalStrokePaths = Collections.unmodifiableMap(resolved);
                LOGGER.info("Loaded {} offline KanjiVG radical/variant stroke order entries from {}",
                        cachedRadicalStrokePaths.size(), radicalStrokesResourcePath);
                return cachedRadicalStrokePaths;
            } catch (IOException exception) {
                throw new IllegalStateException(
                        "Failed to load bundled offline radical strokes dataset: " + radicalStrokesResourcePath,
                        exception);
            }
        }
    }

    private Map<String, KanjiInfo> loadDatasetIfNeeded() {
        Map<String, KanjiInfo> existing = cachedEntries;
        if (existing != null) {
            return existing;
        }
        synchronized (this) {
            if (cachedEntries != null) {
                return cachedEntries;
            }
            try (InputStream stream = getClass().getResourceAsStream(resourcePath)) {
                if (stream == null) {
                    throw new IllegalStateException("Bundled offline kanji dataset not found: " + resourcePath);
                }
                Map<String, DatasetEntry> rawMap = objectMapper.readValue(stream, DATASET_MAP_TYPE);
                Map<String, KanjiInfo> resolved = new LinkedHashMap<>(rawMap.size());
                for (Map.Entry<String, DatasetEntry> entry : rawMap.entrySet()) {
                    String kanji = entry.getKey();
                    DatasetEntry data = entry.getValue();
                    if (kanji == null || kanji.isBlank() || data == null) {
                        continue;
                    }
                    resolved.put(kanji.trim(), new KanjiInfo(
                            kanji.trim(),
                            Math.max(0, data.strokes()),
                            data.jlpt(),
                            data.grade(),
                            data.radicals(),
                            data.onyomi(),
                            data.kunyomi(),
                            data.meanings(),
                            KanjiDataSource.OFFLINE_DATASET,
                            null,
                            List.of(),
                            data.hanViet(),
                            data.radicalsVi(),
                            data.meaningsVi(),
                            data.mainRadical(),
                            data.components()
                    ));
                }
                cachedEntries = Collections.unmodifiableMap(resolved);
                LOGGER.info("Loaded {} offline Jouyou Kanji entries from {}", cachedEntries.size(), resourcePath);
                return cachedEntries;
            } catch (IOException exception) {
                throw new IllegalStateException("Failed to load bundled offline kanji dataset: " + resourcePath, exception);
            }
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record DatasetEntry(
            int strokes,
            Integer jlpt,
            Integer grade,
            @JsonProperty("main_radical") Integer mainRadical,
            List<String> components,
            List<String> radicals,
            List<String> onyomi,
            List<String> kunyomi,
            List<String> meanings,
            @JsonProperty("han_viet") List<String> hanViet,
            @JsonProperty("radicals_vi") List<String> radicalsVi,
            @JsonProperty("meanings_vi") List<String> meaningsVi
    ) {
    }
}
