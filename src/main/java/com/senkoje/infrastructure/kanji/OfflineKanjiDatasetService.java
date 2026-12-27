package com.senkoje.infrastructure.kanji;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.senkoje.domain.kanji.HandwritingRecognizer;
import com.senkoje.domain.model.KangxiRadical;
import com.senkoje.domain.model.KanjiDataSource;
import com.senkoje.domain.model.KanjiInfo;
import com.senkoje.domain.model.KanjiLookupComponent;
import com.senkoje.domain.model.KanjiSearchFilter;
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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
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
    private static final Pattern WORD_SPLIT = Pattern.compile("[^\\p{L}\\p{Nd}]+");

    private static final Comparator<KanjiInfo> BROWSE_COMPARATOR = Comparator
            .comparingInt((KanjiInfo info) -> info.jlptLevel() == null ? 0 : -info.jlptLevel())
            .thenComparingInt(info -> info.grade() == null ? 99 : info.grade())
            .thenComparingInt(KanjiInfo::strokes)
            .thenComparing(KanjiInfo::kanji);

    // Số nét trực quan dự phòng cho 7 thành phần KRADFILE không nằm trong 214 bộ Khang Hi và tập SVG nét viết
    private static final Map<String, Integer> FALLBACK_COMPONENT_STROKES = Map.of(
            "マ", 2,
            "乃", 2,
            "也", 3,
            "勿", 4,
            "巴", 4,
            "并", 6,
            "奄", 8
    );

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
    private final OfflineRadicalDatasetLoader radicalDatasetLoader;
    private final ObjectMapper objectMapper;
    private final Object handwritingRecognizerLock = new Object();
    private volatile Map<String, KanjiInfo> cachedEntries;
    private volatile List<IndexedKanji> cachedIndex;
    private volatile Map<String, IndexedKanji> cachedIndexByKanji;
    private volatile Map<String, List<String>> cachedStrokePaths;
    private volatile Map<String, List<String>> cachedRadicalStrokePaths;
    private volatile Map<Integer, List<KanjiLookupComponent>> cachedLookupComponents;
    private volatile HandwritingRecognizer cachedHandwritingRecognizer;

    /**
     * Khởi tạo dịch vụ với tệp dữ liệu Jouyou Kanji và tệp thứ tự nét viết mặc định trong classpath.
     */
    public OfflineKanjiDatasetService() {
        this(
                DEFAULT_DATASET_RESOURCE,
                DEFAULT_STROKES_RESOURCE,
                DEFAULT_RADICAL_STROKES_RESOURCE,
                new OfflineRadicalDatasetLoader()
        );
    }

    /**
     * Khởi tạo dịch vụ với bộ nạp 214 bộ thủ Khang Hy dùng chung nhằm tránh phân tích trùng tệp JSON.
     *
     * @param radicalDatasetLoader bộ nạp dữ liệu bộ thủ Khang Hy dùng chung
     */
    public OfflineKanjiDatasetService(OfflineRadicalDatasetLoader radicalDatasetLoader) {
        this(
                DEFAULT_DATASET_RESOURCE,
                DEFAULT_STROKES_RESOURCE,
                DEFAULT_RADICAL_STROKES_RESOURCE,
                radicalDatasetLoader
        );
    }

    /**
     * Khởi tạo dịch vụ với đường dẫn tài nguyên JSON tùy chỉnh (hữu ích cho kiểm thử).
     *
     * @param resourcePath đường dẫn tài nguyên trong classpath
     */
    public OfflineKanjiDatasetService(String resourcePath) {
        this(
                resourcePath,
                DEFAULT_STROKES_RESOURCE,
                DEFAULT_RADICAL_STROKES_RESOURCE,
                new OfflineRadicalDatasetLoader()
        );
    }

    /**
     * Khởi tạo dịch vụ với đường dẫn tùy chỉnh cho cả dữ liệu từ điển Kanji và dữ liệu nét viết SVG.
     *
     * @param resourcePath đường dẫn tệp dữ liệu từ điển Kanji trong classpath
     * @param strokesResourcePath đường dẫn tệp dữ liệu nét viết KanjiVG trong classpath
     */
    public OfflineKanjiDatasetService(String resourcePath, String strokesResourcePath) {
        this(
                resourcePath,
                strokesResourcePath,
                DEFAULT_RADICAL_STROKES_RESOURCE,
                new OfflineRadicalDatasetLoader()
        );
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
        this(
                resourcePath,
                strokesResourcePath,
                radicalStrokesResourcePath,
                new OfflineRadicalDatasetLoader()
        );
    }

    /**
     * Khởi tạo dịch vụ với đầy đủ đường dẫn tài nguyên và bộ nạp bộ thủ Khang Hy dùng chung.
     *
     * @param resourcePath đường dẫn tệp dữ liệu từ điển Kanji trong classpath
     * @param strokesResourcePath đường dẫn tệp dữ liệu nét viết KanjiVG trong classpath
     * @param radicalStrokesResourcePath đường dẫn tệp dữ liệu nét viết bổ sung cho bộ thủ và biến thể
     * @param radicalDatasetLoader bộ nạp dữ liệu bộ thủ Khang Hy dùng chung
     */
    public OfflineKanjiDatasetService(
            String resourcePath,
            String strokesResourcePath,
            String radicalStrokesResourcePath,
            OfflineRadicalDatasetLoader radicalDatasetLoader
    ) {
        this.resourcePath = Objects.requireNonNull(resourcePath, "resourcePath must not be null");
        this.strokesResourcePath = Objects.requireNonNull(strokesResourcePath, "strokesResourcePath must not be null");
        this.radicalStrokesResourcePath = Objects.requireNonNull(
                radicalStrokesResourcePath, "radicalStrokesResourcePath must not be null");
        this.radicalDatasetLoader = Objects.requireNonNull(
                radicalDatasetLoader, "radicalDatasetLoader must not be null");
        this.objectMapper = new ObjectMapper();
    }

    /**
     * Chủ động nạp trước toàn bộ tập dữ liệu Jouyou Kanji và thứ tự nét viết KanjiVG vào bộ nhớ đệm.
     * Phương thức lũy đẳng và an toàn đa luồng, dùng để gọi trên luồng nền trước khi giao diện JavaFX truy vấn.
     */
    public void warmUp() {
        loadDatasetIfNeeded();
        loadStrokesIfNeeded();
        loadRadicalStrokesIfNeeded();
    }

    /**
     * Kiểm tra toàn bộ 3 tệp dữ liệu Kanji và nét viết ngoại tuyến đã nằm sẵn trong bộ nhớ đệm hay chưa.
     *
     * @return {@code true} nếu dữ liệu đã được nạp xong và sẵn sàng truy vấn tức thì không chặn I/O
     */
    public boolean isLoaded() {
        return cachedEntries != null
                && cachedStrokePaths != null
                && cachedRadicalStrokePaths != null;
    }

    /**
     * Trả về bộ nạp bộ thủ Khang Hy đang được dịch vụ sử dụng (phục vụ kiểm thử chia sẻ phụ thuộc).
     *
     * @return thể hiện {@link OfflineRadicalDatasetLoader} được tiêm vào
     */
    public OfflineRadicalDatasetLoader getRadicalDatasetLoader() {
        return radicalDatasetLoader;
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
     * Trả về bộ nhận diện chữ Hán viết tay ngoại tuyến dùng chung (khởi tạo lười một lần từ dữ liệu nét
     * đã nạp của {@code kanji_strokes.json}, không bao giờ phân tích lại tệp JSON hai lần).
     * Nên gọi trên luồng nền (ví dụ qua {@code BackgroundTaskExecutor}) ở lần sử dụng đầu tiên.
     *
     * @return thể hiện {@link HandwritingRecognizer} bất biến và an toàn đa luồng
     */
    public HandwritingRecognizer getHandwritingRecognizer() {
        HandwritingRecognizer existing = cachedHandwritingRecognizer;
        if (existing != null) {
            return existing;
        }
        synchronized (handwritingRecognizerLock) {
            if (cachedHandwritingRecognizer != null) {
                return cachedHandwritingRecognizer;
            }
            Map<String, List<String>> strokePaths = loadStrokesIfNeeded();
            HandwritingRecognizer built = new HandwritingRecognizer(strokePaths);
            cachedHandwritingRecognizer = built;
            LOGGER.info("Initialized offline HandwritingRecognizer with {} Kanji templates",
                    built.getCandidateCount());
            return built;
        }
    }

    /**
     * Kiểm tra bộ nhận diện chữ Hán viết tay đã được khởi tạo trong bộ nhớ đệm hay chưa.
     *
     * @return {@code true} nếu bộ nhận diện đã sẵn sàng truy vấn ngay
     */
    public boolean isHandwritingRecognizerLoaded() {
        return cachedHandwritingRecognizer != null;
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
     * âm On/Kun bằng Kana hoặc Romaji không cần dấu trường âm, tên/ký tự bộ thủ và nghĩa tiếng Việt hoặc tiếng Anh.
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
        KanjiSearchFilter filter = new KanjiSearchFilter(
                rawQuery,
                parseJlptLevel(levelFilter),
                null,
                null,
                null,
                List.of(),
                limit
        );
        return searchKanji(filter);
    }

    /**
     * Tìm kiếm hoặc duyệt toàn bộ 2.136 chữ Jouyou Kanji ngoại tuyến dựa trên bộ lọc có cấu trúc {@link KanjiSearchFilter}.
     * Khi truy vấn văn bản để trống, trả về danh sách duyệt sắp xếp ưu tiên JLPT N5 -> N1, khối lớp và số nét tăng dần.
     * Toàn bộ khóa chuẩn hóa được tính sẵn một lần khi nạp dữ liệu để tránh cấp phát lặp lại trên mỗi truy vấn.
     *
     * @param filter bộ lọc tìm kiếm hoặc duyệt chữ Hán
     * @return danh sách bất biến các chữ Hán phù hợp kèm dữ liệu đường dẫn nét viết SVG nếu có
     */
    public List<KanjiInfo> searchKanji(KanjiSearchFilter filter) {
        if (filter == null) {
            return List.of();
        }
        List<IndexedKanji> index = loadIndexIfNeeded();
        if (filter.isBlankQuery()) {
            List<KanjiInfo> matched = new ArrayList<>();
            for (IndexedKanji entry : index) {
                if (matchesIndexedMetadata(entry, filter)) {
                    matched.add(entry.info());
                }
            }
            matched.sort(BROWSE_COMPARATOR);
            return attachStrokesAndLimit(matched, filter.limit());
        }

        PreparedQuery query = prepareQuery(filter.rawQuery());
        List<ScoredKanji> matches = new ArrayList<>();
        for (IndexedKanji entry : index) {
            if (!matchesIndexedMetadata(entry, filter)) {
                continue;
            }
            int score = scoreIndexedKanji(entry, query);
            if (score > 0) {
                matches.add(new ScoredKanji(entry.info(), score));
            }
        }

        matches.sort(Comparator
                .comparingInt(ScoredKanji::score).reversed()
                .thenComparingInt(item -> item.info().jlptLevel() == null ? 0 : -item.info().jlptLevel())
                .thenComparingInt(item -> item.info().strokes())
                .thenComparing(item -> item.info().kanji()));

        int count = Math.min(filter.limit(), matches.size());
        List<KanjiInfo> results = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            KanjiInfo base = matches.get(i).info();
            List<String> strokes = findStrokePaths(base.kanji());
            results.add(strokes.isEmpty() ? base : base.withStrokePaths(strokes));
        }
        return List.copyOf(results);
    }

    private List<KanjiInfo> attachStrokesAndLimit(List<KanjiInfo> sorted, int limit) {
        int count = Math.min(limit, sorted.size());
        List<KanjiInfo> results = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            KanjiInfo base = sorted.get(i);
            List<String> strokes = findStrokePaths(base.kanji());
            results.add(strokes.isEmpty() ? base : base.withStrokePaths(strokes));
        }
        return List.copyOf(results);
    }

    private static boolean matchesIndexedMetadata(IndexedKanji entry, KanjiSearchFilter filter) {
        KanjiInfo info = entry.info();
        if (filter.jlptLevel() != null && !filter.jlptLevel().equals(info.jlptLevel())) {
            return false;
        }
        if (filter.grade() != null && !filter.grade().equals(info.grade())) {
            return false;
        }
        if (filter.minStrokes() != null && info.strokes() < filter.minStrokes()) {
            return false;
        }
        if (filter.maxStrokes() != null && info.strokes() > filter.maxStrokes()) {
            return false;
        }
        if (!filter.requiredComponents().isEmpty()) {
            Set<String> rawComponents = entry.rawComponentSet();
            if (rawComponents.isEmpty()) {
                return false;
            }
            for (String required : filter.requiredComponents()) {
                if (!rawComponents.contains(required)) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Liệt kê toàn bộ các thành phần bộ thủ tra cứu có trong tập 2.136 Jouyou Kanji,
     * phân nhóm theo số nét viết trực quan (tăng dần 1..17), bổ sung tên và nghĩa Khang Hi
     * từ {@link OfflineRadicalDatasetLoader} nếu khớp bộ thủ Khang Hi.
     *
     * @return bản đồ bất biến số nét -> danh sách thành phần sắp xếp theo tần suất giảm dần
     */
    public Map<Integer, List<KanjiLookupComponent>> listAvailableLookupComponents() {
        Map<Integer, List<KanjiLookupComponent>> existing = cachedLookupComponents;
        if (existing != null) {
            return existing;
        }
        synchronized (this) {
            if (cachedLookupComponents != null) {
                return cachedLookupComponents;
            }
            Map<String, KanjiInfo> entries = loadDatasetIfNeeded();
            Map<String, Integer> frequencyByGlyph = new LinkedHashMap<>();
            for (KanjiInfo info : entries.values()) {
                for (String component : info.components()) {
                    if (component != null && !component.isBlank()) {
                        frequencyByGlyph.merge(component.trim(), 1, Integer::sum);
                    }
                }
            }

            Map<String, KangxiRadical> radicalByGlyph = buildRadicalLookupMap();
            Map<Integer, List<KanjiLookupComponent>> grouped = new TreeMap<>();
            for (Map.Entry<String, Integer> freqEntry : frequencyByGlyph.entrySet()) {
                String glyph = freqEntry.getKey();
                int frequency = freqEntry.getValue();
                KangxiRadical radical = radicalByGlyph.get(glyph);
                int strokes = resolveComponentStrokeCount(glyph, entries, radical);

                KanjiLookupComponent component = new KanjiLookupComponent(
                        glyph,
                        strokes,
                        frequency,
                        radical == null ? null : radical.number(),
                        radical == null ? "" : radical.sinoVietnamese(),
                        radical == null ? "" : radical.meaningVi(),
                        radical == null ? "" : radical.meaningEn()
                );
                grouped.computeIfAbsent(strokes, ignored -> new ArrayList<>()).add(component);
            }

            Comparator<KanjiLookupComponent> componentOrder = Comparator
                    .comparingInt(KanjiLookupComponent::frequency).reversed()
                    .thenComparing(KanjiLookupComponent::glyph);

            Map<Integer, List<KanjiLookupComponent>> immutableGrouped = new LinkedHashMap<>(grouped.size());
            for (Map.Entry<Integer, List<KanjiLookupComponent>> groupEntry : grouped.entrySet()) {
                groupEntry.getValue().sort(componentOrder);
                immutableGrouped.put(groupEntry.getKey(), List.copyOf(groupEntry.getValue()));
            }

            cachedLookupComponents = Collections.unmodifiableMap(immutableGrouped);
            return cachedLookupComponents;
        }
    }

    /**
     * Tìm tập tất cả các thành phần bộ thủ còn khả năng kết hợp với danh sách thành phần đang chọn
     * và các bộ lọc JLPT, khối lớp, số nét chính xác để tự động vô hiệu hóa các nút không thể cho ra kết quả.
     *
     * @param selectedComponents danh sách ký tự thành phần hiện đang chọn
     * @param jlptLevel bộ lọc cấp độ JLPT (1..5 hoặc null)
     * @param grade bộ lọc khối lớp học (1..8 hoặc null)
     * @param strokeCount bộ lọc số nét chính xác (hoặc null)
     * @return tập bất biến các ký tự thành phần vẫn còn ít nhất một chữ Hán phù hợp
     */
    public Set<String> findCompatibleComponents(
            List<String> selectedComponents,
            Integer jlptLevel,
            Integer grade,
            Integer strokeCount
    ) {
        return findCompatibleComponents(selectedComponents, jlptLevel, grade, strokeCount, strokeCount);
    }

    /**
     * Tìm tập tất cả các thành phần bộ thủ còn khả năng kết hợp với danh sách thành phần đang chọn
     * và các bộ lọc JLPT, khối lớp, khoảng số nét.
     *
     * @param selectedComponents danh sách ký tự thành phần hiện đang chọn
     * @param jlptLevel bộ lọc cấp độ JLPT (1..5 hoặc null)
     * @param grade bộ lọc khối lớp học (1..8 hoặc null)
     * @param minStrokes số nét tối thiểu (hoặc null)
     * @param maxStrokes số nét tối đa (hoặc null)
     * @return tập bất biến các ký tự thành phần vẫn còn ít nhất một chữ Hán phù hợp
     */
    public Set<String> findCompatibleComponents(
            List<String> selectedComponents,
            Integer jlptLevel,
            Integer grade,
            Integer minStrokes,
            Integer maxStrokes
    ) {
        KanjiSearchFilter filter = new KanjiSearchFilter(
                "",
                jlptLevel,
                grade,
                minStrokes,
                maxStrokes,
                selectedComponents == null ? List.of() : selectedComponents,
                KanjiSearchFilter.MAX_LIMIT
        );
        Set<String> compatible = new LinkedHashSet<>();
        for (IndexedKanji entry : loadIndexIfNeeded()) {
            if (matchesIndexedMetadata(entry, filter)) {
                compatible.addAll(entry.rawComponentSet());
            }
        }
        return Collections.unmodifiableSet(compatible);
    }

    /**
     * Tìm toàn bộ chữ Jouyou Kanji chứa một bộ thủ Khang Hi cụ thể (ưu tiên chữ có bộ thủ này làm
     * bộ thủ chính {@code mainRadicalNumber} trước, sau đó tới các chữ chứa bộ thủ hoặc biến thể trong
     * danh sách thành phần, sắp xếp theo JLPT N5 -> N1 và số nét tăng dần).
     *
     * @param radicalNumber số thứ tự bộ thủ Khang Hi (1..214)
     * @param glyphs danh sách ký tự đại diện của bộ thủ (ký tự chính và các biến thể)
     * @param limit giới hạn số kết quả tối đa (<= 0 để lấy toàn bộ)
     * @return danh sách bất biến các chữ Hán phù hợp
     */
    public List<KanjiInfo> findKanjiByRadical(int radicalNumber, List<String> glyphs, int limit) {
        Set<String> normalizedGlyphs = normalizeGlyphs(glyphs);
        List<KanjiInfo> primaryMatches = new ArrayList<>();
        List<KanjiInfo> componentMatches = new ArrayList<>();

        for (IndexedKanji entry : loadIndexIfNeeded()) {
            KanjiInfo info = entry.info();
            if (Integer.valueOf(radicalNumber).equals(info.mainRadicalNumber())) {
                primaryMatches.add(info);
            } else if (!normalizedGlyphs.isEmpty() && containsAnyComponent(entry.rawComponentSet(), normalizedGlyphs)) {
                componentMatches.add(info);
            }
        }

        primaryMatches.sort(BROWSE_COMPARATOR);
        componentMatches.sort(BROWSE_COMPARATOR);

        List<KanjiInfo> combined = new ArrayList<>(primaryMatches.size() + componentMatches.size());
        combined.addAll(primaryMatches);
        combined.addAll(componentMatches);

        int effectiveLimit = limit <= 0 ? combined.size() : Math.min(limit, combined.size());
        return List.copyOf(combined.subList(0, effectiveLimit));
    }

    /**
     * Đếm nhanh tổng số chữ Jouyou Kanji liên quan tới một bộ thủ Khang Hi (theo bộ thủ chính hoặc thành phần).
     *
     * @param radicalNumber số thứ tự bộ thủ Khang Hi (1..214)
     * @param glyphs danh sách ký tự đại diện và biến thể của bộ thủ
     * @return tổng số chữ Jouyou Kanji khớp
     */
    public int countKanjiByRadical(int radicalNumber, List<String> glyphs) {
        Set<String> normalizedGlyphs = normalizeGlyphs(glyphs);
        int count = 0;
        for (IndexedKanji entry : loadIndexIfNeeded()) {
            KanjiInfo info = entry.info();
            if (Integer.valueOf(radicalNumber).equals(info.mainRadicalNumber())
                    || (!normalizedGlyphs.isEmpty()
                            && containsAnyComponent(entry.rawComponentSet(), normalizedGlyphs))) {
                count++;
            }
        }
        return count;
    }

    private static Set<String> normalizeGlyphs(List<String> glyphs) {
        if (glyphs == null || glyphs.isEmpty()) {
            return Set.of();
        }
        Set<String> result = new LinkedHashSet<>();
        for (String glyph : glyphs) {
            if (glyph != null && !glyph.isBlank()) {
                result.add(glyph.trim());
            }
        }
        return result;
    }

    private static boolean containsAnyComponent(Set<String> components, Set<String> targetGlyphs) {
        if (components.isEmpty()) {
            return false;
        }
        for (String glyph : targetGlyphs) {
            if (components.contains(glyph)) {
                return true;
            }
        }
        return false;
    }

    private Map<String, KangxiRadical> buildRadicalLookupMap() {
        List<KangxiRadical> radicals = radicalDatasetLoader.loadAll();
        Map<String, KangxiRadical> map = new LinkedHashMap<>();
        // Ưu tiên ánh xạ ký tự chính trước để biến thể không ghi đè ký tự gốc của bộ khác
        for (KangxiRadical radical : radicals) {
            map.putIfAbsent(radical.symbol(), radical);
        }
        for (KangxiRadical radical : radicals) {
            for (String variant : radical.variants()) {
                if (variant != null && !variant.isBlank()) {
                    map.putIfAbsent(variant.trim(), radical);
                }
            }
        }
        return map;
    }

    private int resolveComponentStrokeCount(
            String glyph,
            Map<String, KanjiInfo> entries,
            KangxiRadical radical
    ) {
        List<String> svgStrokes = findStrokePaths(glyph);
        if (!svgStrokes.isEmpty()) {
            return svgStrokes.size();
        }
        KanjiInfo asKanji = entries.get(glyph);
        if (asKanji != null && asKanji.strokes() > 0) {
            return asKanji.strokes();
        }
        if (radical != null && radical.strokeCount() > 0) {
            return radical.strokeCount();
        }
        return FALLBACK_COMPONENT_STROKES.getOrDefault(glyph, 1);
    }

    private static PreparedQuery prepareQuery(String rawQuery) {
        String trimmed = rawQuery.trim();
        String queryLower = trimmed.toLowerCase(Locale.ROOT);
        String queryFolded = foldDiacritics(trimmed);
        List<String> queryTokensFolded = tokenizeFolded(queryFolded);
        String radicalFolded = stripRadicalPrefixOrSuffix(queryFolded);
        List<String> radicalTokensFolded = radicalFolded.equals(queryFolded)
                ? queryTokensFolded
                : tokenizeFolded(radicalFolded);
        String queryHiragana = KanaConverter.katakanaToHiragana(trimmed);
        String queryCollapsedKana = RomajiSearchNormalizer.collapseLongVowelsKana(queryHiragana);
        String queryRomaji = RomajiSearchNormalizer.toNormalizedCompactRomajiKey(trimmed);
        return new PreparedQuery(
                trimmed,
                queryLower,
                queryFolded,
                queryTokensFolded,
                radicalFolded,
                radicalTokensFolded,
                queryHiragana,
                queryCollapsedKana,
                queryRomaji
        );
    }

    private int scoreIndexedKanji(IndexedKanji entry, PreparedQuery query) {
        KanjiInfo info = entry.info();
        int best = 0;
        if (info.kanji().equals(query.raw())) {
            return 1000;
        }
        if (query.raw().contains(info.kanji())) {
            best = Math.max(best, 900);
        }

        // Khớp âm Hán-Việt (có dấu và không dấu)
        int hvCount = entry.hanVietFolded().size();
        for (int i = 0; i < hvCount; i++) {
            String hvLower = entry.hanVietLower().get(i);
            String hvFolded = entry.hanVietFolded().get(i);
            if (hvLower.equals(query.lower()) || hvFolded.equals(query.folded())) {
                best = Math.max(best, 800);
            } else if (query.folded().length() >= 2 && hvFolded.startsWith(query.folded())) {
                best = Math.max(best, 650);
            } else if (query.folded().length() >= 4 && hvFolded.contains(query.folded())) {
                best = Math.max(best, 320);
            }
        }

        // Khớp âm On'yomi và Kun'yomi theo Kana hoặc Romaji rút gọn trường âm
        best = Math.max(best, scoreIndexedReadings(entry.onyomi(), query));
        best = Math.max(best, scoreIndexedReadings(entry.kunyomi(), query));

        // Khớp trực tiếp theo ký tự thành phần hoặc bộ thủ (ví dụ: 氵, 艹, 亻)
        if (entry.componentSet().contains(query.raw())) {
            int componentScore = query.raw().equals(entry.primaryRadicalGlyph()) ? 670 : 640;
            best = Math.max(best, componentScore);
        }

        // Khớp nghĩa tiếng Việt và tiếng Anh theo ranh giới từ phân tầng
        for (IndexedMeaning meaningVi : entry.meaningsVi()) {
            best = Math.max(best, scoreIndexedMeaning(meaningVi, query));
        }
        for (IndexedMeaning meaningEn : entry.meaningsEn()) {
            best = Math.max(best, scoreIndexedMeaning(meaningEn, query));
        }

        // Khớp tên bộ thủ tiếng Việt (Hán-Việt) và tiếng Anh
        for (IndexedRadicalName radVi : entry.radicalNamesVi()) {
            best = Math.max(best, scoreIndexedRadicalName(radVi, query));
        }
        for (IndexedRadicalName radEn : entry.radicalNamesEn()) {
            best = Math.max(best, scoreIndexedRadicalName(radEn, query));
        }
        return best;
    }

    private static int scoreIndexedReadings(List<IndexedReading> readings, PreparedQuery query) {
        int best = 0;
        String queryHiragana = query.hiragana();
        String queryCollapsedKana = query.collapsedKana();
        String queryRomaji = query.romaji();
        for (IndexedReading reading : readings) {
            String hira = reading.hiragana();
            String collapsed = reading.collapsedKana();
            String romaji = reading.romaji();

            if (!queryHiragana.isEmpty() && (hira.equals(queryHiragana) || collapsed.equals(queryCollapsedKana))) {
                best = Math.max(best, 760);
            } else if (!queryRomaji.isEmpty() && romaji.equals(queryRomaji)) {
                best = Math.max(best, 750);
            } else if (!queryHiragana.isEmpty()
                    && (hira.startsWith(queryHiragana) || collapsed.startsWith(queryCollapsedKana))) {
                best = Math.max(best, 610);
            } else if (!queryRomaji.isEmpty() && queryRomaji.length() >= 2 && romaji.startsWith(queryRomaji)) {
                best = Math.max(best, 600);
            } else if (!queryRomaji.isEmpty() && queryRomaji.length() >= 3 && romaji.contains(queryRomaji)) {
                best = Math.max(best, 450);
            }
        }
        return best;
    }

    private static int scoreIndexedMeaning(IndexedMeaning meaning, PreparedQuery query) {
        if (meaning.folded().isEmpty() || query.folded().isEmpty()) {
            return 0;
        }
        // Tầng 1: Khớp chính xác toàn bộ chuỗi nghĩa
        if (meaning.lower().equals(query.lower()) || meaning.folded().equals(query.folded())) {
            return 720;
        }

        List<String> queryTokens = query.tokensFolded();
        List<String> meaningTokens = meaning.tokensFolded();
        if (!queryTokens.isEmpty() && !meaningTokens.isEmpty()) {
            if (queryTokens.size() == 1) {
                String token = queryTokens.getFirst();
                // Tầng 2: Khớp chính xác trọn vẹn một từ trong nghĩa (không dính chuỗi con giữa từ)
                if (meaningTokens.contains(token)) {
                    return 580;
                }
                // Tầng 3: Khớp tiền tố từ (chỉ áp dụng từ 2 ký tự trở lên)
                if (token.length() >= 2) {
                    for (String mToken : meaningTokens) {
                        if (mToken.startsWith(token)) {
                            return 420;
                        }
                    }
                }
            } else {
                // Truy vấn nhiều từ: ưu tiên khớp cụm từ liên tiếp theo ranh giới từ
                if (containsContiguousTokens(meaningTokens, queryTokens)) {
                    return 580;
                }
                if (meaningTokens.containsAll(queryTokens)) {
                    return 540;
                }
                if (meaning.folded().startsWith(query.folded())) {
                    return 420;
                }
            }
        }

        // Tầng 4: Dự phòng khớp chuỗi con chỉ khi truy vấn đủ dài (>= 4 ký tự)
        if (query.folded().length() >= 4
                && (meaning.lower().contains(query.lower()) || meaning.folded().contains(query.folded()))) {
            return 260;
        }
        return 0;
    }

    private static int scoreIndexedRadicalName(IndexedRadicalName radicalName, PreparedQuery query) {
        String targetFolded = query.radicalFolded();
        if (radicalName.folded().isEmpty() || targetFolded.isEmpty()) {
            return 0;
        }
        if (radicalName.lower().equals(query.lower()) || radicalName.folded().equals(targetFolded)) {
            return 390;
        }
        List<String> queryTokens = query.radicalTokensFolded();
        List<String> radicalTokens = radicalName.tokensFolded();
        if (!queryTokens.isEmpty() && !radicalTokens.isEmpty()) {
            if (queryTokens.size() == 1) {
                String token = queryTokens.getFirst();
                if (radicalTokens.contains(token)) {
                    return 340;
                }
                if (token.length() >= 3) {
                    for (String rToken : radicalTokens) {
                        if (rToken.startsWith(token)) {
                            return 280;
                        }
                    }
                }
            } else if (containsContiguousTokens(radicalTokens, queryTokens)) {
                return 340;
            }
        }
        return 0;
    }

    private static boolean containsContiguousTokens(List<String> haystack, List<String> needle) {
        if (needle.isEmpty() || haystack.size() < needle.size()) {
            return false;
        }
        int maxStart = haystack.size() - needle.size();
        for (int i = 0; i <= maxStart; i++) {
            boolean allMatch = true;
            for (int j = 0; j < needle.size(); j++) {
                if (!haystack.get(i + j).equals(needle.get(j))) {
                    allMatch = false;
                    break;
                }
            }
            if (allMatch) {
                return true;
            }
        }
        return false;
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
        loadDatasetIfNeeded();
        IndexedKanji precomputed = cachedIndexByKanji == null ? null : cachedIndexByKanji.get(info.kanji());
        IndexedKanji target = (precomputed != null && precomputed.info().equals(info))
                ? precomputed
                : buildIndexedKanji(info);
        return scoreIndexedKanji(target, prepareQuery(rawQuery));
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
                int level = Integer.parseInt(normalized.substring(1));
                return (level >= 1 && level <= 5) ? level : null;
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

    private static List<String> tokenizeFolded(String folded) {
        if (folded == null || folded.isBlank()) {
            return List.of();
        }
        String[] parts = WORD_SPLIT.split(folded);
        List<String> tokens = new ArrayList<>(parts.length);
        for (String part : parts) {
            if (!part.isEmpty()) {
                tokens.add(part);
            }
        }
        return List.copyOf(tokens);
    }

    private static String stripRadicalPrefixOrSuffix(String queryFolded) {
        String result = queryFolded;
        if (result.startsWith("bo ") && result.length() > 3) {
            result = result.substring(3).trim();
        } else if (result.startsWith("radical ") && result.length() > 8) {
            result = result.substring(8).trim();
        } else if (result.endsWith(" radical") && result.length() > 8) {
            result = result.substring(0, result.length() - 8).trim();
        }
        return result.isEmpty() ? queryFolded : result;
    }

    private static IndexedKanji buildIndexedKanji(KanjiInfo info) {
        List<String> hvLower = new ArrayList<>(info.hanViet().size());
        List<String> hvFolded = new ArrayList<>(info.hanViet().size());
        for (String hv : info.hanViet()) {
            if (hv != null && !hv.isBlank()) {
                hvLower.add(hv.toLowerCase(Locale.ROOT).trim());
                hvFolded.add(foldDiacritics(hv));
            }
        }

        List<IndexedReading> onReadings = indexReadings(info.onyomi());
        List<IndexedReading> kunReadings = indexReadings(info.kunyomi());
        List<IndexedMeaning> viMeanings = indexMeanings(info.meaningsVi());
        List<IndexedMeaning> enMeanings = indexMeanings(info.meanings());

        Set<String> rawCompSet = new LinkedHashSet<>(info.components());
        Set<String> compSet = new LinkedHashSet<>(rawCompSet);
        String primaryGlyph = extractPrimaryRadicalGlyph(info.radicals());
        if (primaryGlyph != null && !primaryGlyph.isBlank()) {
            compSet.add(primaryGlyph);
        }

        List<IndexedRadicalName> radVi = indexRadicalNames(info.radicalsVi());
        List<IndexedRadicalName> radEn = indexRadicalNames(info.radicals());

        return new IndexedKanji(
                info,
                List.copyOf(hvLower),
                List.copyOf(hvFolded),
                onReadings,
                kunReadings,
                viMeanings,
                enMeanings,
                Collections.unmodifiableSet(rawCompSet),
                Collections.unmodifiableSet(compSet),
                primaryGlyph,
                radVi,
                radEn
        );
    }

    private static String extractPrimaryRadicalGlyph(List<String> radicals) {
        if (radicals == null || radicals.isEmpty()) {
            return null;
        }
        String first = radicals.getFirst();
        if (first == null) {
            return null;
        }
        int open = first.lastIndexOf('(');
        int close = first.lastIndexOf(')');
        if (open >= 0 && close > open + 1) {
            return first.substring(open + 1, close).trim();
        }
        return null;
    }

    private static List<IndexedReading> indexReadings(List<String> readings) {
        if (readings == null || readings.isEmpty()) {
            return List.of();
        }
        List<IndexedReading> indexed = new ArrayList<>(readings.size());
        for (String reading : readings) {
            if (reading == null || reading.isBlank()) {
                continue;
            }
            String cleaned = reading.replace(".", "").replace("-", "").trim();
            if (cleaned.isEmpty()) {
                continue;
            }
            String hira = KanaConverter.katakanaToHiragana(cleaned);
            String collapsed = RomajiSearchNormalizer.collapseLongVowelsKana(hira);
            String romaji = RomajiSearchNormalizer.toNormalizedCompactRomajiKey(hira);
            indexed.add(new IndexedReading(hira, collapsed, romaji));
        }
        return List.copyOf(indexed);
    }

    private static List<IndexedMeaning> indexMeanings(List<String> meanings) {
        if (meanings == null || meanings.isEmpty()) {
            return List.of();
        }
        List<IndexedMeaning> indexed = new ArrayList<>(meanings.size());
        for (String meaning : meanings) {
            if (meaning == null || meaning.isBlank()) {
                continue;
            }
            String lower = meaning.toLowerCase(Locale.ROOT).trim();
            String folded = foldDiacritics(meaning);
            indexed.add(new IndexedMeaning(lower, folded, tokenizeFolded(folded)));
        }
        return List.copyOf(indexed);
    }

    private static List<IndexedRadicalName> indexRadicalNames(List<String> radicalNames) {
        if (radicalNames == null || radicalNames.isEmpty()) {
            return List.of();
        }
        List<IndexedRadicalName> indexed = new ArrayList<>(radicalNames.size());
        for (String name : radicalNames) {
            if (name == null || name.isBlank()) {
                continue;
            }
            String lower = name.toLowerCase(Locale.ROOT).trim();
            String folded = foldDiacritics(name);
            indexed.add(new IndexedRadicalName(lower, folded, tokenizeFolded(folded)));
        }
        return List.copyOf(indexed);
    }

    private List<IndexedKanji> loadIndexIfNeeded() {
        List<IndexedKanji> existing = cachedIndex;
        if (existing != null) {
            return existing;
        }
        loadDatasetIfNeeded();
        return cachedIndex;
    }

    private record PreparedQuery(
            String raw,
            String lower,
            String folded,
            List<String> tokensFolded,
            String radicalFolded,
            List<String> radicalTokensFolded,
            String hiragana,
            String collapsedKana,
            String romaji
    ) {
    }

    private record IndexedReading(String hiragana, String collapsedKana, String romaji) {
    }

    private record IndexedMeaning(String lower, String folded, List<String> tokensFolded) {
    }

    private record IndexedRadicalName(String lower, String folded, List<String> tokensFolded) {
    }

    private record IndexedKanji(
            KanjiInfo info,
            List<String> hanVietLower,
            List<String> hanVietFolded,
            List<IndexedReading> onyomi,
            List<IndexedReading> kunyomi,
            List<IndexedMeaning> meaningsVi,
            List<IndexedMeaning> meaningsEn,
            Set<String> rawComponentSet,
            Set<String> componentSet,
            String primaryRadicalGlyph,
            List<IndexedRadicalName> radicalNamesVi,
            List<IndexedRadicalName> radicalNamesEn
    ) {
    }

    private record ScoredKanji(KanjiInfo info, int score) {
    }

    /**
     * Mở luồng tài nguyên cho tệp dữ liệu nét viết KanjiVG (có thể ghi đè trong kiểm thử để đếm số lần nạp).
     *
     * @return luồng đọc tệp JSON nét viết KanjiVG hoặc {@code null} nếu không tìm thấy
     */
    protected InputStream openStrokesResourceStream() {
        return getClass().getResourceAsStream(strokesResourcePath);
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
            try (InputStream stream = openStrokesResourceStream()) {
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
                List<IndexedKanji> indexedList = new ArrayList<>(rawMap.size());
                Map<String, IndexedKanji> indexedMap = new LinkedHashMap<>(rawMap.size());
                for (Map.Entry<String, DatasetEntry> entry : rawMap.entrySet()) {
                    String kanji = entry.getKey();
                    DatasetEntry data = entry.getValue();
                    if (kanji == null || kanji.isBlank() || data == null) {
                        continue;
                    }
                    String trimmedKanji = kanji.trim();
                    KanjiInfo info = new KanjiInfo(
                            trimmedKanji,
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
                    );
                    resolved.put(trimmedKanji, info);
                    IndexedKanji indexed = buildIndexedKanji(info);
                    indexedList.add(indexed);
                    indexedMap.put(trimmedKanji, indexed);
                }
                cachedIndex = List.copyOf(indexedList);
                cachedIndexByKanji = Collections.unmodifiableMap(indexedMap);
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
