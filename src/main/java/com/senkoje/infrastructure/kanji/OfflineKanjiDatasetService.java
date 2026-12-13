package com.senkoje.infrastructure.kanji;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.senkoje.domain.model.KanjiDataSource;
import com.senkoje.domain.model.KanjiInfo;
import java.io.IOException;
import java.io.InputStream;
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
 * được đóng gói sẵn trong tài nguyên ứng dụng. Nạp lười một lần và lưu trong bộ nhớ để tra cứu tức thì.
 */
public class OfflineKanjiDatasetService {

    private static final Logger LOGGER = LoggerFactory.getLogger(OfflineKanjiDatasetService.class);

    public static final String DEFAULT_DATASET_RESOURCE = "/kanji/jouyou_kanji.json";

    private static final TypeReference<Map<String, DatasetEntry>> DATASET_MAP_TYPE = new TypeReference<>() {
    };

    private final String resourcePath;
    private final ObjectMapper objectMapper;
    private volatile Map<String, KanjiInfo> cachedEntries;

    /**
     * Khởi tạo dịch vụ với tệp dữ liệu Jouyou Kanji mặc định trong classpath.
     */
    public OfflineKanjiDatasetService() {
        this(DEFAULT_DATASET_RESOURCE);
    }

    /**
     * Khởi tạo dịch vụ với đường dẫn tài nguyên JSON tùy chỉnh (hữu ích cho kiểm thử).
     *
     * @param resourcePath đường dẫn tài nguyên trong classpath
     */
    public OfflineKanjiDatasetService(String resourcePath) {
        this.resourcePath = Objects.requireNonNull(resourcePath, "resourcePath must not be null");
        this.objectMapper = new ObjectMapper();
    }

    /**
     * Tra cứu thông tin chữ Hán từ tập dữ liệu ngoại tuyến đóng gói sẵn.
     *
     * @param kanjiChar ký tự chữ Hán cần tra cứu
     * @return thông tin chữ Hán nếu tồn tại trong tập Jouyou Kanji ngoại tuyến
     */
    public Optional<KanjiInfo> findByKanji(String kanjiChar) {
        if (kanjiChar == null || kanjiChar.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(loadDatasetIfNeeded().get(kanjiChar.trim()));
    }

    /**
     * Trả về tổng số mục chữ Hán có trong tập dữ liệu ngoại tuyến.
     *
     * @return số lượng chữ Hán ngoại tuyến
     */
    public int size() {
        return loadDatasetIfNeeded().size();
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
                            null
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
            List<String> meanings
    ) {
    }
}
