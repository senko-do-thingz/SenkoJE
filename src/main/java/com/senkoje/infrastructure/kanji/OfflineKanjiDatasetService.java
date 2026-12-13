package com.senkoje.infrastructure.kanji;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.senkoje.domain.model.KanjiDataSource;
import com.senkoje.domain.model.KanjiInfo;
import java.io.IOException;
import java.io.InputStream;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Dịch vụ tra cứu chữ Hán ngoại tuyến dựa trên tập dữ liệu 2.136 chữ Jouyou Kanji (nguồn KANJIDIC2)
 * và tập dữ liệu thứ tự nét viết tay (nguồn KanjiVG) được đóng gói sẵn trong tài nguyên ứng dụng.
 * Cả hai tệp đều được nạp lười một lần và lưu trong bộ nhớ để tra cứu tức thì.
 */
public class OfflineKanjiDatasetService {

    private static final Logger LOGGER = LoggerFactory.getLogger(OfflineKanjiDatasetService.class);

    public static final String DEFAULT_DATASET_RESOURCE = "/kanji/jouyou_kanji.json";
    public static final String DEFAULT_STROKES_RESOURCE = "/kanji/kanji_strokes.json";

    private static final TypeReference<Map<String, DatasetEntry>> DATASET_MAP_TYPE = new TypeReference<>() {
    };
    private static final TypeReference<Map<String, List<String>>> STROKES_MAP_TYPE = new TypeReference<>() {
    };

    private final String resourcePath;
    private final String strokesResourcePath;
    private final ObjectMapper objectMapper;
    private volatile Map<String, KanjiInfo> cachedEntries;
    private volatile Map<String, List<String>> cachedStrokePaths;

    /**
     * Khởi tạo dịch vụ với tệp dữ liệu Jouyou Kanji và tệp thứ tự nét viết mặc định trong classpath.
     */
    public OfflineKanjiDatasetService() {
        this(DEFAULT_DATASET_RESOURCE, DEFAULT_STROKES_RESOURCE);
    }

    /**
     * Khởi tạo dịch vụ với đường dẫn tài nguyên JSON tùy chỉnh (hữu ích cho kiểm thử).
     *
     * @param resourcePath đường dẫn tài nguyên trong classpath
     */
    public OfflineKanjiDatasetService(String resourcePath) {
        this(resourcePath, DEFAULT_STROKES_RESOURCE);
    }

    /**
     * Khởi tạo dịch vụ với đường dẫn tùy chỉnh cho cả dữ liệu từ điển Kanji và dữ liệu nét viết SVG.
     *
     * @param resourcePath đường dẫn tệp dữ liệu từ điển Kanji trong classpath
     * @param strokesResourcePath đường dẫn tệp dữ liệu nét viết KanjiVG trong classpath
     */
    public OfflineKanjiDatasetService(String resourcePath, String strokesResourcePath) {
        this.resourcePath = Objects.requireNonNull(resourcePath, "resourcePath must not be null");
        this.strokesResourcePath = Objects.requireNonNull(strokesResourcePath, "strokesResourcePath must not be null");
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
        List<String> paths = loadStrokesIfNeeded().get(kanjiChar.trim());
        return paths == null ? List.of() : paths;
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
                            data.meaningsVi()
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
