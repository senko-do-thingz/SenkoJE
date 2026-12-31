package com.senkoje.application.service;

import com.senkoje.domain.kanji.HandwritingRecognizer;
import com.senkoje.domain.model.KanjiDataSource;
import com.senkoje.domain.model.KanjiInfo;
import com.senkoje.domain.model.KanjiLookupComponent;
import com.senkoje.domain.model.KanjiSearchFilter;
import com.senkoje.domain.repository.KanjiCacheRepository;
import com.senkoje.infrastructure.kanji.OfflineKanjiDatasetService;
import com.senkoje.infrastructure.kanji.OnlineKanjiApiClient;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Dịch vụ điều phối tra cứu chữ Hán theo kiến trúc ưu tiên ngoại tuyến (offline-first):
 * 1. Bộ nhớ đệm SQLite cục bộ (kanji_cache) kèm chính sách hết hạn TTL an toàn ngoại tuyến (30 ngày)
 * 2. Bộ dữ liệu 2.136 Jouyou Kanji ngoại tuyến đóng gói sẵn
 * 3. Trình khách API trực tuyến tùy chọn (chỉ gọi khi người dùng đã bật trong Cài đặt) và ghi đệm vào SQLite.
 */
public class KanjiLookupService {

    /**
     * Thời hạn tươi mặc định cho bản ghi bộ nhớ đệm trực tuyến (30 ngày).
     * Khi quá hạn, dịch vụ chỉ thử làm mới nếu tùy chọn tra cứu trực tuyến đang bật và luôn dự phòng về cache nếu mất mạng.
     */
    public static final Duration ONLINE_CACHE_TTL = Duration.ofDays(30);

    private static final Logger LOGGER = LoggerFactory.getLogger(KanjiLookupService.class);

    private final KanjiCacheRepository kanjiCacheRepository;
    private final OfflineKanjiDatasetService offlineDatasetService;
    private final OnlineKanjiApiClient onlineApiClient;
    private final AppSettingsService appSettingsService;
    private final Clock clock;

    /**
     * Khởi tạo dịch vụ tra cứu chữ Hán với đầy đủ tầng lưu đệm, tập dữ liệu ngoại tuyến và trình khách API tùy chọn.
     *
     * @param kanjiCacheRepository kho lưu trữ bộ nhớ đệm SQLite cục bộ
     * @param offlineDatasetService dịch vụ tra cứu 2.136 Jouyou Kanji ngoại tuyến
     * @param onlineApiClient trình khách API trực tuyến tùy chọn (có thể null trong chế độ thuần ngoại tuyến)
     * @param appSettingsService dịch vụ đọc tùy chọn bật/tắt tra cứu trực tuyến
     * @param clock nguồn đồng hồ ứng dụng
     */
    public KanjiLookupService(
            KanjiCacheRepository kanjiCacheRepository,
            OfflineKanjiDatasetService offlineDatasetService,
            OnlineKanjiApiClient onlineApiClient,
            AppSettingsService appSettingsService,
            Clock clock
    ) {
        this.kanjiCacheRepository = Objects.requireNonNull(
                kanjiCacheRepository, "kanjiCacheRepository must not be null");
        this.offlineDatasetService = Objects.requireNonNull(
                offlineDatasetService, "offlineDatasetService must not be null");
        this.onlineApiClient = onlineApiClient;
        this.appSettingsService = Objects.requireNonNull(
                appSettingsService, "appSettingsService must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * Tra cứu thông tin chữ Hán theo thứ tự ưu tiên: SQLite cache -> Tập dữ liệu ngoại tuyến -> API trực tuyến (nếu được bật).
     *
     * @param kanjiChar ký tự chữ Hán cần tra cứu
     * @return thông tin chữ Hán nếu tìm thấy
     */
    public Optional<KanjiInfo> lookup(String kanjiChar) {
        String normalized = normalizeKanji(kanjiChar);
        if (normalized == null) {
            return Optional.empty();
        }

        // Bước 1: Kiểm tra bộ nhớ đệm SQLite cục bộ trước và áp dụng chính sách TTL an toàn ngoại tuyến
        Optional<KanjiInfo> cached = kanjiCacheRepository.findByKanji(normalized);
        if (cached.isPresent()) {
            KanjiInfo cachedEntry = cached.get();
            KanjiInfo enrichedCached = attachOfflineEnrichment(cachedEntry);
            // Nếu bản ghi còn hạn hoặc tra cứu trực tuyến đang tắt -> trả về ngay ngoại tuyến với 0 kết nối mạng
            if (!isOnlineCacheExpired(cachedEntry) || !isOnlineLookupAllowed()) {
                return Optional.of(enrichedCached);
            }
            // Bản ghi ONLINE_CACHE đã quá hạn TTL và người dùng cho phép tra cứu trực tuyến -> thử làm mới có dự phòng an toàn
            Optional<KanjiInfo> offlineFallback = offlineDatasetService.findByKanji(normalized);
            try {
                Optional<KanjiInfo> refreshed = fetchAndCacheOnline(
                        normalized,
                        offlineFallback.isPresent() ? offlineFallback : Optional.of(enrichedCached)
                );
                if (refreshed.isPresent()) {
                    return refreshed;
                }
            } catch (RuntimeException exception) {
                LOGGER.warn("Failed to refresh expired cached Kanji {} online; falling back to local cache",
                        normalized, exception);
            }
            return Optional.of(enrichedCached);
        }

        // Bước 2: Tra cứu tức thì trong tập dữ liệu 2.136 Jouyou Kanji ngoại tuyến
        Optional<KanjiInfo> offline = offlineDatasetService.findByKanji(normalized);
        if (offline.isPresent()) {
            return offline;
        }

        // Bước 3: Chỉ gọi API trực tuyến khi người dùng chủ động bật tùy chọn onlineKanjiLookupEnabled
        if (!isOnlineLookupAllowed()) {
            return Optional.empty();
        }
        return fetchAndCacheOnline(normalized, Optional.empty());
    }

    /**
     * Chủ động làm mới thông tin chữ Hán từ API trực tuyến khi người dùng nhấn nút tải trực tuyến trong hộp thoại chi tiết.
     * Nếu tùy chọn trực tuyến đang tắt hoặc mất mạng, tự động quay về dữ liệu cục bộ sẵn có.
     *
     * @param kanjiChar ký tự chữ Hán cần làm mới
     * @return thông tin chữ Hán mới nhất hoặc dữ liệu dự phòng cục bộ
     */
    public Optional<KanjiInfo> refreshOnline(String kanjiChar) {
        String normalized = normalizeKanji(kanjiChar);
        if (normalized == null) {
            return Optional.empty();
        }
        if (!isOnlineLookupAllowed()) {
            return lookup(normalized);
        }
        Optional<KanjiInfo> offlineFallback = offlineDatasetService.findByKanji(normalized);
        Optional<KanjiInfo> fetched = fetchAndCacheOnline(normalized, offlineFallback);
        if (fetched.isPresent()) {
            return fetched;
        }
        // Nếu mất mạng hoặc API lỗi, dự phòng an toàn bằng dữ liệu trong cache hoặc tập ngoại tuyến
        return kanjiCacheRepository.findByKanji(normalized)
                .map(this::attachOfflineEnrichment)
                .or(() -> offlineFallback);
    }

    /**
     * Tìm kiếm toàn bộ 2.136 chữ Jouyou Kanji ngoại tuyến cùng các chữ Hán ngoài Jouyou đã lưu đệm trong kanji_cache
     * theo ký tự Kanji, Hán-Việt (có hoặc không dấu), On/Kun (Kana hoặc Romaji), bộ thủ hoặc nghĩa Việt/Anh.
     *
     * @param rawQuery từ khóa tìm kiếm
     * @param levelFilter lọc JLPT N5-N1 (hoặc null/ALL)
     * @param limit giới hạn số kết quả tối đa
     * @return danh sách các chữ Hán khớp truy vấn
     */
    public List<KanjiInfo> searchKanji(String rawQuery, String levelFilter, int limit) {
        if (rawQuery == null || rawQuery.isBlank() || limit <= 0) {
            return List.of();
        }
        KanjiSearchFilter filter = new KanjiSearchFilter(
                rawQuery,
                OfflineKanjiDatasetService.parseJlptLevel(levelFilter),
                null,
                null,
                null,
                List.of(),
                limit
        );
        return searchKanji(filter);
    }

    /**
     * Tìm kiếm hoặc duyệt chữ Hán (bao gồm duyệt khi từ khóa trống) trên cả tập 2.136 Jouyou Kanji ngoại tuyến
     * và các chữ Hán ngoài Jouyou đã lưu đệm trong bảng kanji_cache.
     *
     * @param filter bộ lọc tìm kiếm hoặc duyệt chữ Hán có cấu trúc
     * @return danh sách bất biến các chữ Hán phù hợp
     */
    public List<KanjiInfo> searchKanji(KanjiSearchFilter filter) {
        if (filter == null) {
            return List.of();
        }
        List<KanjiInfo> offlineResults = offlineDatasetService.searchKanji(filter);
        List<KanjiInfo> cachedEntries = kanjiCacheRepository.findAll();
        if (cachedEntries.isEmpty()) {
            return offlineResults;
        }

        List<ScoredCachedKanji> cachedMatches = new ArrayList<>();
        for (KanjiInfo cached : cachedEntries) {
            // Bỏ qua chữ thuộc tập Jouyou vì đã được lập chỉ mục và xếp hạng sẵn trong offlineResults
            if (offlineDatasetService.findByKanji(cached.kanji()).isPresent()) {
                continue;
            }
            KanjiInfo enriched = attachOfflineEnrichment(cached);
            if (!filter.matchesMetadata(enriched)) {
                continue;
            }
            if (filter.isBlankQuery()) {
                cachedMatches.add(new ScoredCachedKanji(enriched, 1));
            } else {
                int score = offlineDatasetService.scoreMatch(enriched, filter.rawQuery());
                if (score > 0) {
                    cachedMatches.add(new ScoredCachedKanji(enriched, score));
                }
            }
        }
        if (cachedMatches.isEmpty()) {
            return offlineResults;
        }

        cachedMatches.sort(Comparator
                .comparingInt(ScoredCachedKanji::score).reversed()
                .thenComparingInt(item -> item.info().strokes())
                .thenComparing(item -> item.info().kanji()));

        Map<String, KanjiInfo> merged = new LinkedHashMap<>();
        // Ưu tiên đặt các chữ ngoài Jouyou khớp chính xác ký tự Kanji lên đầu danh sách
        for (ScoredCachedKanji match : cachedMatches) {
            if (match.score() >= 900) {
                merged.putIfAbsent(match.info().kanji(), match.info());
            }
        }
        for (KanjiInfo offline : offlineResults) {
            merged.putIfAbsent(offline.kanji(), offline);
        }
        for (ScoredCachedKanji match : cachedMatches) {
            if (match.score() < 900) {
                merged.putIfAbsent(match.info().kanji(), match.info());
            }
        }

        int limit = filter.limit();
        List<KanjiInfo> result = new ArrayList<>(Math.min(limit, merged.size()));
        for (KanjiInfo item : merged.values()) {
            if (result.size() >= limit) {
                break;
            }
            result.add(item);
        }
        return List.copyOf(result);
    }

    /**
     * Chọn ngẫu nhiên một chữ Hán trong tập Jouyou Kanji ngoại tuyến khớp với bộ lọc trình độ JLPT,
     * ưu tiên tránh lặp lại chữ Hán vừa hiển thị trước đó nếu còn lựa chọn khác.
     *
     * @param levelFilter lọc JLPT N5-N1 (hoặc null/ALL để chọn mọi cấp độ)
     * @param excludeKanji ký tự chữ Hán cần tránh lặp lại (có thể null)
     * @return thông tin chữ Hán ngẫu nhiên kèm dữ liệu nét viết SVG nếu có
     */
    public Optional<KanjiInfo> pickRandomKanji(String levelFilter, String excludeKanji) {
        KanjiSearchFilter filter = new KanjiSearchFilter(
                "",
                OfflineKanjiDatasetService.parseJlptLevel(levelFilter),
                null,
                null,
                null,
                List.of(),
                KanjiSearchFilter.MAX_LIMIT
        );
        return pickRandomKanji(filter, excludeKanji);
    }

    /**
     * Chọn ngẫu nhiên một chữ Hán trong tập Jouyou Kanji ngoại tuyến thỏa mãn toàn bộ bộ lọc
     * (JLPT, khối lớp, số nét và thành phần bộ thủ), tránh lặp lại chữ vừa hiển thị nếu có thể.
     *
     * @param filter bộ lọc siêu dữ liệu cần áp dụng (có thể null để chọn toàn bộ Jouyou)
     * @param excludeKanji ký tự chữ Hán cần tránh lặp lại (có thể null)
     * @return thông tin chữ Hán ngẫu nhiên kèm dữ liệu nét viết SVG nếu có
     */
    public Optional<KanjiInfo> pickRandomKanji(KanjiSearchFilter filter, String excludeKanji) {
        List<KanjiInfo> candidates = new ArrayList<>();
        for (KanjiInfo info : offlineDatasetService.findAll()) {
            if (filter == null || filter.matchesMetadata(info)) {
                candidates.add(info);
            }
        }
        if (candidates.isEmpty()) {
            return Optional.empty();
        }

        String normalizedExclude = normalizeKanji(excludeKanji);
        List<KanjiInfo> pool = candidates;
        if (normalizedExclude != null && candidates.size() > 1) {
            List<KanjiInfo> filtered = new ArrayList<>(candidates.size());
            for (KanjiInfo info : candidates) {
                if (!normalizedExclude.equals(info.kanji())) {
                    filtered.add(info);
                }
            }
            if (!filtered.isEmpty()) {
                pool = filtered;
            }
        }

        KanjiInfo picked = pool.get(ThreadLocalRandom.current().nextInt(pool.size()));
        List<String> strokes = offlineDatasetService.findStrokePaths(picked.kanji());
        return Optional.of(strokes.isEmpty() ? picked : picked.withStrokePaths(strokes));
    }

    private record ScoredCachedKanji(KanjiInfo info, int score) {
    }

    /**
     * Tra cứu danh sách đường dẫn SVG thứ tự nét viết tay ngoại tuyến (KanjiVG) cho một ký tự Kanji hoặc bộ thủ.
     *
     * @param kanjiChar ký tự cần lấy thứ tự nét viết
     * @return danh sách bất biến các chuỗi đường dẫn SVG, hoặc rỗng nếu không có dữ liệu
     */
    public List<String> findStrokePaths(String kanjiChar) {
        String normalized = normalizeKanji(kanjiChar);
        if (normalized == null) {
            return List.of();
        }
        return offlineDatasetService.findStrokePaths(normalized);
    }

    /**
     * Liệt kê toàn bộ thành phần bộ thủ tra cứu đã nhóm theo số nét (1..17) phục vụ bảng chọn đa bộ thủ.
     *
     * @return bản đồ bất biến số nét -> danh sách thành phần bộ thủ
     */
    public Map<Integer, List<KanjiLookupComponent>> listAvailableLookupComponents() {
        return offlineDatasetService.listAvailableLookupComponents();
    }

    /**
     * Tìm tập các thành phần bộ thủ còn khả năng kết hợp với bộ lọc hiện tại (JLPT, khối lớp, khoảng số nét
     * và danh sách thành phần đang chọn).
     *
     * @param selectedComponents danh sách thành phần hiện đang chọn
     * @param jlptLevel cấp độ JLPT (1..5 hoặc null)
     * @param grade khối lớp học (1..8 hoặc null)
     * @param minStrokes số nét tối thiểu (hoặc null)
     * @param maxStrokes số nét tối đa (hoặc null)
     * @return tập các ký tự thành phần vẫn còn ít nhất một chữ Hán thỏa mãn
     */
    public Set<String> findCompatibleComponents(
            List<String> selectedComponents,
            Integer jlptLevel,
            Integer grade,
            Integer minStrokes,
            Integer maxStrokes
    ) {
        return offlineDatasetService.findCompatibleComponents(
                selectedComponents, jlptLevel, grade, minStrokes, maxStrokes);
    }

    /**
     * Tìm danh sách chữ Jouyou Kanji chứa bộ thủ Khang Hi theo số bộ thủ chính và các ký tự biến thể,
     * ưu tiên chữ lấy bộ thủ này làm bộ chính, sắp xếp theo JLPT N5 -> N1 và số nét tăng dần.
     *
     * @param radicalNumber số thứ tự bộ thủ Khang Hi (1..214)
     * @param glyphs danh sách ký tự chính và biến thể của bộ thủ
     * @param limit giới hạn số kết quả tối đa (<= 0 để lấy toàn bộ)
     * @return danh sách bất biến các chữ Jouyou Kanji phù hợp
     */
    public List<KanjiInfo> findKanjiByRadical(int radicalNumber, List<String> glyphs, int limit) {
        return offlineDatasetService.findKanjiByRadical(radicalNumber, glyphs, limit);
    }

    /**
     * Đếm nhanh số lượng chữ Jouyou Kanji chứa một bộ thủ Khang Hi cụ thể.
     *
     * @param radicalNumber số thứ tự bộ thủ Khang Hi (1..214)
     * @param glyphs danh sách ký tự chính và biến thể của bộ thủ
     * @return tổng số chữ Jouyou Kanji chứa bộ thủ này
     */
    public int countKanjiByRadical(int radicalNumber, List<String> glyphs) {
        return offlineDatasetService.countKanjiByRadical(radicalNumber, glyphs);
    }

    /**
     * Trả về bộ nhận diện chữ Hán viết tay ngoại tuyến dùng chung (khởi tạo lười một lần trên tập KanjiVG).
     * Cần gọi trên luồng nền qua {@code BackgroundTaskExecutor} để tránh phân tích dữ liệu trên luồng JavaFX.
     *
     * @return thể hiện {@link HandwritingRecognizer} bất biến và an toàn đa luồng
     */
    public HandwritingRecognizer getHandwritingRecognizer() {
        return offlineDatasetService.getHandwritingRecognizer();
    }

    /**
     * Chủ động nạp trước toàn bộ tập dữ liệu Jouyou Kanji và thứ tự nét KanjiVG vào bộ nhớ trên luồng nền
     * để tránh giải mã JSON nặng trên luồng giao diện JavaFX.
     */
    public void warmUpOfflineDatasets() {
        offlineDatasetService.warmUp();
    }

    /**
     * Kiểm tra toàn bộ dữ liệu Kanji và nét viết ngoại tuyến đã sẵn sàng trong bộ nhớ đệm hay chưa.
     *
     * @return {@code true} nếu dữ liệu đã được nạp sẵn
     */
    public boolean isOfflineDatasetLoaded() {
        return offlineDatasetService.isLoaded();
    }

    /**
     * Kiểm tra nhanh trong bộ nhớ xem ký tự chữ Hán có tồn tại trong tập Jouyou Kanji ngoại tuyến hay không.
     *
     * @param kanjiChar ký tự cần kiểm tra
     * @return true nếu có sẵn trong tập dữ liệu ngoại tuyến (không truy vấn SQLite hay mạng)
     */
    public boolean hasOfflineKanji(String kanjiChar) {
        String normalized = normalizeKanji(kanjiChar);
        return normalized != null && offlineDatasetService.findByKanji(normalized).isPresent();
    }

    /**
     * Tra cứu nhanh cấp độ JLPT (5 tương ứng N5 đến 1 tương ứng N1) của một ký tự chữ Hán
     * thuần túy từ tập dữ liệu Jouyou Kanji ngoại tuyến (không truy vấn SQLite hay mạng).
     *
     * @param kanjiChar ký tự chữ Hán cần tra cứu cấp độ JLPT
     * @return số nguyên cấp độ JLPT nếu tồn tại trong bộ dữ liệu ngoại tuyến
     */
    public Optional<Integer> findOfflineJlptLevel(String kanjiChar) {
        String normalized = normalizeKanji(kanjiChar);
        if (normalized == null) {
            return Optional.empty();
        }
        return offlineDatasetService.findByKanji(normalized).map(KanjiInfo::jlptLevel);
    }

    /**
     * Kiểm tra tùy chọn tra cứu Kanji trực tuyến có đang được người dùng bật hay không.
     *
     * @return true nếu được phép gọi API trực tuyến
     */
    public boolean isOnlineLookupEnabled() {
        return appSettingsService.isOnlineKanjiLookupEnabled();
    }

    /**
     * Trích xuất danh sách các ký tự chữ Hán (Kanji) duy nhất theo đúng thứ tự xuất hiện trong văn bản đầu vào.
     *
     * @param text chuỗi tiếng Nhật cần trích xuất chữ Hán
     * @return danh sách ký tự Kanji duy nhất
     */
    public static List<String> extractUniqueKanji(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        Set<String> seen = new LinkedHashSet<>();
        text.codePoints().forEach(codePoint -> {
            if (isKanjiCodePoint(codePoint)) {
                seen.add(new String(Character.toChars(codePoint)));
            }
        });
        return new ArrayList<>(seen);
    }

    /**
     * Kiểm tra một mã điểm Unicode có thuộc nhóm chữ Hán (CJK Unified Ideographs) hay không.
     *
     * @param codePoint mã điểm Unicode cần kiểm tra
     * @return true nếu là chữ Hán
     */
    public static boolean isKanjiCodePoint(int codePoint) {
        Character.UnicodeBlock block = Character.UnicodeBlock.of(codePoint);
        return block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS
                || block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A
                || block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_B
                || block == Character.UnicodeBlock.CJK_COMPATIBILITY_IDEOGRAPHS;
    }

    private boolean isOnlineLookupAllowed() {
        return onlineApiClient != null && appSettingsService.isOnlineKanjiLookupEnabled();
    }

    private boolean isOnlineCacheExpired(KanjiInfo cached) {
        if (cached == null || cached.source() != KanjiDataSource.ONLINE_CACHE) {
            return false;
        }
        Instant fetchedAt = cached.fetchedAt();
        if (fetchedAt == null) {
            return false;
        }
        return fetchedAt.plus(ONLINE_CACHE_TTL).isBefore(clock.instant());
    }

    private Optional<KanjiInfo> fetchAndCacheOnline(String normalizedKanji, Optional<KanjiInfo> offlineFallback) {
        Optional<KanjiInfo> fetchedOpt = onlineApiClient.fetchKanji(normalizedKanji);
        if (fetchedOpt.isEmpty()) {
            return Optional.empty();
        }
        KanjiInfo fetched = fetchedOpt.get();
        // Giữ lại danh sách bộ thủ từ dữ liệu ngoại tuyến nếu API trực tuyến không cung cấp trường radicals
        List<String> mergedRadicals = fetched.radicals().isEmpty() && offlineFallback.isPresent()
                ? offlineFallback.get().radicals()
                : fetched.radicals();
        List<String> mergedStrokePaths = !fetched.strokePaths().isEmpty()
                ? fetched.strokePaths()
                : offlineDatasetService.findStrokePaths(normalizedKanji);
        List<String> mergedHanViet = !fetched.hanViet().isEmpty()
                ? fetched.hanViet()
                : offlineFallback.map(KanjiInfo::hanViet).orElse(List.of());
        List<String> mergedRadicalsVi = !fetched.radicalsVi().isEmpty()
                ? fetched.radicalsVi()
                : offlineFallback.map(KanjiInfo::radicalsVi).orElse(List.of());
        List<String> mergedMeaningsVi = !fetched.meaningsVi().isEmpty()
                ? fetched.meaningsVi()
                : offlineFallback.map(KanjiInfo::meaningsVi).orElse(List.of());
        Integer mergedMainRadical = fetched.mainRadicalNumber() != null
                ? fetched.mainRadicalNumber()
                : offlineFallback.map(KanjiInfo::mainRadicalNumber).orElse(null);
        List<String> mergedComponents = !fetched.components().isEmpty()
                ? fetched.components()
                : offlineFallback.map(KanjiInfo::components).orElse(List.of());

        KanjiInfo enriched = new KanjiInfo(
                fetched.kanji(),
                fetched.strokes() > 0 ? fetched.strokes()
                        : offlineFallback.map(KanjiInfo::strokes).orElse(0),
                fetched.jlptLevel() != null ? fetched.jlptLevel()
                        : offlineFallback.map(KanjiInfo::jlptLevel).orElse(null),
                fetched.grade() != null ? fetched.grade()
                        : offlineFallback.map(KanjiInfo::grade).orElse(null),
                mergedRadicals,
                fetched.onyomi().isEmpty() && offlineFallback.isPresent()
                        ? offlineFallback.get().onyomi() : fetched.onyomi(),
                fetched.kunyomi().isEmpty() && offlineFallback.isPresent()
                        ? offlineFallback.get().kunyomi() : fetched.kunyomi(),
                fetched.meanings().isEmpty() && offlineFallback.isPresent()
                        ? offlineFallback.get().meanings() : fetched.meanings(),
                KanjiDataSource.ONLINE_API,
                fetched.fetchedAt() == null ? clock.instant() : fetched.fetchedAt(),
                mergedStrokePaths,
                mergedHanViet,
                mergedRadicalsVi,
                mergedMeaningsVi,
                mergedMainRadical,
                mergedComponents
        );
        kanjiCacheRepository.save(enriched);
        return Optional.of(enriched);
    }

    private KanjiInfo attachOfflineEnrichment(KanjiInfo info) {
        KanjiInfo result = info;
        if (result.strokePaths().isEmpty()) {
            List<String> offlineStrokes = offlineDatasetService.findStrokePaths(result.kanji());
            if (!offlineStrokes.isEmpty()) {
                result = result.withStrokePaths(offlineStrokes);
            }
        }
        Optional<KanjiInfo> offlineOpt = offlineDatasetService.findByKanji(result.kanji());
        if (offlineOpt.isEmpty()) {
            return result;
        }

        // Không bao giờ để bản ghi kanji_cache làm mất hoặc ghi đè bằng trường rỗng các siêu dữ liệu giàu hơn của bộ Jouyou ngoại tuyến
        KanjiInfo offline = offlineOpt.get();
        int strokes = result.strokes() > 0 ? result.strokes() : offline.strokes();
        Integer jlptLevel = result.jlptLevel() != null ? result.jlptLevel() : offline.jlptLevel();
        Integer grade = result.grade() != null ? result.grade() : offline.grade();
        List<String> radicals = result.radicals().isEmpty() ? offline.radicals() : result.radicals();
        List<String> onyomi = result.onyomi().isEmpty() ? offline.onyomi() : result.onyomi();
        List<String> kunyomi = result.kunyomi().isEmpty() ? offline.kunyomi() : result.kunyomi();
        List<String> meanings = result.meanings().isEmpty() ? offline.meanings() : result.meanings();
        List<String> strokePaths = result.strokePaths().isEmpty() ? offline.strokePaths() : result.strokePaths();
        List<String> hanViet = result.hanViet().isEmpty() ? offline.hanViet() : result.hanViet();
        List<String> radicalsVi = result.radicalsVi().isEmpty() ? offline.radicalsVi() : result.radicalsVi();
        List<String> meaningsVi = result.meaningsVi().isEmpty() ? offline.meaningsVi() : result.meaningsVi();
        Integer mainRadicalNumber = result.mainRadicalNumber() != null
                ? result.mainRadicalNumber()
                : offline.mainRadicalNumber();
        List<String> components = result.components().isEmpty() ? offline.components() : result.components();

        return new KanjiInfo(
                result.kanji(),
                strokes,
                jlptLevel,
                grade,
                radicals,
                onyomi,
                kunyomi,
                meanings,
                result.source(),
                result.fetchedAt(),
                strokePaths,
                hanViet,
                radicalsVi,
                meaningsVi,
                mainRadicalNumber,
                components
        );
    }

    private static String normalizeKanji(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        int firstCodePoint = trimmed.codePointAt(0);
        return new String(Character.toChars(firstCodePoint));
    }
}
