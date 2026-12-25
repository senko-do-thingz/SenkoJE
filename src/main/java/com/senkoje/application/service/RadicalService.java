package com.senkoje.application.service;

import com.senkoje.domain.model.KangxiRadical;
import com.senkoje.domain.model.RadicalCategory;
import com.senkoje.domain.model.RadicalMasteryStatus;
import com.senkoje.domain.model.RadicalPosition;
import com.senkoje.domain.model.RadicalProgress;
import com.senkoje.domain.repository.RadicalProgressRepository;
import com.senkoje.infrastructure.kanji.OfflineRadicalDatasetLoader;
import java.text.Normalizer;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Dịch vụ ứng dụng quản lý tra cứu, lọc đa tiêu chí, tính toán thống kê tổng quan Bento
 * và cập nhật tiến độ nắm vững cho 214 bộ thủ Khang Hy.
 */
public class RadicalService {

    private static final Pattern COMBINING_MARKS = Pattern.compile("\\p{InCombiningDiacriticalMarks}+");
    private static final int RECENT_RADICALS_LIMIT = 6;

    private final OfflineRadicalDatasetLoader datasetLoader;
    private final RadicalProgressRepository progressRepository;
    private final Clock clock;
    private volatile Map<Integer, KangxiRadical> cachedByNumber;
    private volatile Map<String, KangxiRadical> cachedByGlyph;

    /**
     * Khởi tạo dịch vụ 214 bộ thủ Khang Hy với bộ nạp ngoại tuyến, kho tiến độ SQLite và nguồn đồng hồ.
     *
     * @param datasetLoader bộ nạp dữ liệu JSON ngoại tuyến 214 bộ thủ
     * @param progressRepository kho lưu trữ tiến độ học bộ thủ
     * @param clock nguồn thời gian ứng dụng
     */
    public RadicalService(
            OfflineRadicalDatasetLoader datasetLoader,
            RadicalProgressRepository progressRepository,
            Clock clock
    ) {
        this.datasetLoader = Objects.requireNonNull(datasetLoader, "datasetLoader must not be null");
        this.progressRepository = Objects.requireNonNull(progressRepository, "progressRepository must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * Trả về toàn bộ 214 bộ thủ Khang Hy kèm trạng thái học hiện tại.
     *
     * @return danh sách 214 bộ thủ kèm tiến độ
     */
    public List<RadicalItem> listAllRadicals() {
        return queryRadicals(RadicalQuery.all());
    }

    /**
     * Truy vấn và lọc danh sách bộ thủ theo chủ đề, vị trí ghép chữ, số nét, trạng thái, bộ phổ biến và từ khóa.
     *
     * @param query bộ lọc truy vấn
     * @return danh sách bộ thủ phù hợp kèm trạng thái hiện tại
     */
    public List<RadicalItem> queryRadicals(RadicalQuery query) {
        List<KangxiRadical> allRadicals = datasetLoader.loadAll();
        Map<Integer, RadicalProgress> progressMap = loadProgressMap();
        return filterRadicals(allRadicals, progressMap, query);
    }

    /**
     * Truy vấn đồng thời danh sách hiển thị và danh sách cả nhóm đang chọn từ cùng một bản chụp SQLite duy nhất
     * để tránh mở truy vấn cơ sở dữ liệu hai lần cho mỗi thao tác gõ phím hoặc chuyển bộ lọc.
     *
     * @param listQuery tiêu chí lọc danh sách bộ thủ (có thể bao gồm từ khóa tìm kiếm và trạng thái)
     * @param groupQuery tiêu chí lọc cả nhóm phục vụ đánh dấu hàng loạt (có thể null khi chọn Tất cả)
     * @return kết quả gộp danh sách hiển thị và danh sách nhóm từ cùng một thời điểm
     */
    public StudyQuerySnapshot queryStudySnapshot(RadicalQuery listQuery, RadicalQuery groupQuery) {
        List<KangxiRadical> allRadicals = datasetLoader.loadAll();
        Map<Integer, RadicalProgress> progressMap = loadProgressMap();
        List<RadicalItem> listItems = filterRadicals(allRadicals, progressMap, listQuery);
        List<RadicalItem> groupItems = groupQuery == null
                ? List.of()
                : filterRadicals(allRadicals, progressMap, groupQuery);
        return new StudyQuerySnapshot(listItems, groupItems);
    }

    /**
     * Tải toàn bộ dữ liệu màn hình 214 Bộ thủ (tổng quan Bento, danh sách đang lọc, nhóm hiện tại và bộ thủ đang chọn)
     * trong đúng một lần đọc bản chụp tiến độ từ SQLite.
     *
     * @param listQuery tiêu chí lọc danh sách bộ thủ
     * @param groupQuery tiêu chí lọc nhóm hiện tại (có thể null)
     * @param selectedNumber số thứ tự bộ thủ đang chọn cần làm mới (có thể null)
     * @return bản chụp đồng nhất cho toàn bộ giao diện 214 Bộ thủ
     */
    public FullStudySnapshot loadFullSnapshot(
            RadicalQuery listQuery,
            RadicalQuery groupQuery,
            Integer selectedNumber
    ) {
        List<KangxiRadical> allRadicals = datasetLoader.loadAll();
        Map<Integer, RadicalProgress> progressMap = loadProgressMap();

        RadicalDashboardSummary summary = buildDashboardSummary(allRadicals, progressMap);
        List<RadicalItem> listItems = filterRadicals(allRadicals, progressMap, listQuery);
        List<RadicalItem> groupItems = groupQuery == null
                ? List.of()
                : filterRadicals(allRadicals, progressMap, groupQuery);

        RadicalItem refreshedSelected = null;
        if (selectedNumber != null && selectedNumber >= 1 && selectedNumber <= 214) {
            for (KangxiRadical radical : allRadicals) {
                if (radical.number() == selectedNumber) {
                    RadicalProgress progress = progressMap.get(selectedNumber);
                    RadicalMasteryStatus status = progress == null
                            ? RadicalMasteryStatus.UNLEARNED
                            : progress.status();
                    refreshedSelected = new RadicalItem(
                            radical, status, progress == null ? null : progress.lastViewedAt());
                    break;
                }
            }
        }
        return new FullStudySnapshot(summary, listItems, groupItems, refreshedSelected);
    }

    private List<RadicalItem> filterRadicals(
            List<KangxiRadical> allRadicals,
            Map<Integer, RadicalProgress> progressMap,
            RadicalQuery query
    ) {
        RadicalQuery effectiveQuery = query == null ? RadicalQuery.all() : query;
        String rawSearch = effectiveQuery.searchQuery() == null ? "" : effectiveQuery.searchQuery().trim();
        String lowerSearch = rawSearch.toLowerCase(Locale.ROOT);
        String foldedSearch = foldDiacritics(rawSearch);

        List<RadicalItem> results = new ArrayList<>();
        for (KangxiRadical radical : allRadicals) {
            RadicalProgress progress = progressMap.get(radical.number());
            RadicalMasteryStatus status = progress == null ? RadicalMasteryStatus.UNLEARNED : progress.status();

            if (effectiveQuery.category() != null && radical.category() != effectiveQuery.category()) {
                continue;
            }
            if (effectiveQuery.position() != null && radical.position() != effectiveQuery.position()) {
                continue;
            }
            if (effectiveQuery.strokeCount() != null && radical.strokeCount() != effectiveQuery.strokeCount()) {
                continue;
            }
            if (effectiveQuery.status() != null && status != effectiveQuery.status()) {
                continue;
            }
            if (effectiveQuery.commonOnly() && !radical.common()) {
                continue;
            }
            if (!rawSearch.isEmpty() && !matchesSearch(radical, rawSearch, lowerSearch, foldedSearch)) {
                continue;
            }
            results.add(new RadicalItem(radical, status, progress == null ? null : progress.lastViewedAt()));
        }
        return List.copyOf(results);
    }

    /**
     * Tìm một bộ thủ cụ thể theo số thứ tự chuẩn Khang Hy (1..214).
     *
     * @param radicalNumber số thứ tự bộ thủ
     * @return bản ghi bộ thủ kèm tiến độ nếu tồn tại
     */
    public Optional<RadicalItem> findByNumber(int radicalNumber) {
        return findRadicalDefinitionByNumber(radicalNumber).map(this::attachProgress);
    }

    /**
     * Tìm một bộ thủ Khang Hy theo ký tự chính hoặc biến thể thường gặp (ví dụ: 水 hoặc 氵 -> bộ #85),
     * ưu tiên khớp ký tự chính trước rồi mới xét biến thể.
     *
     * @param glyph ký tự bộ thủ hoặc biến thể cần tra cứu
     * @return bản ghi bộ thủ kèm tiến độ học hiện tại nếu tìm thấy
     */
    public Optional<RadicalItem> findBySymbolOrVariant(String glyph) {
        return findRadicalDefinitionBySymbolOrVariant(glyph).map(this::attachProgress);
    }

    /**
     * Tra cứu nhanh định nghĩa tĩnh của bộ thủ theo số thứ tự (1..214) trong bộ nhớ mà không truy vấn SQLite.
     *
     * @param radicalNumber số thứ tự bộ thủ Khang Hy
     * @return định nghĩa bộ thủ nếu hợp lệ
     */
    public Optional<KangxiRadical> findRadicalDefinitionByNumber(int radicalNumber) {
        if (radicalNumber < 1 || radicalNumber > 214) {
            return Optional.empty();
        }
        ensureLookupMapsLoaded();
        return Optional.ofNullable(cachedByNumber.get(radicalNumber));
    }

    /**
     * Tra cứu nhanh định nghĩa tĩnh của bộ thủ theo ký tự chính hoặc biến thể trong bộ nhớ mà không truy vấn SQLite.
     *
     * @param glyph ký tự bộ thủ hoặc biến thể
     * @return định nghĩa bộ thủ Khang Hy tương ứng nếu tìm thấy
     */
    public Optional<KangxiRadical> findRadicalDefinitionBySymbolOrVariant(String glyph) {
        if (glyph == null || glyph.isBlank()) {
            return Optional.empty();
        }
        ensureLookupMapsLoaded();
        return Optional.ofNullable(cachedByGlyph.get(glyph.trim()));
    }

    private RadicalItem attachProgress(KangxiRadical radical) {
        Optional<RadicalProgress> progressOpt = progressRepository.findByRadicalNumber(radical.number());
        RadicalMasteryStatus status = progressOpt.map(RadicalProgress::status).orElse(RadicalMasteryStatus.UNLEARNED);
        Instant lastViewedAt = progressOpt.map(RadicalProgress::lastViewedAt).orElse(null);
        return new RadicalItem(radical, status, lastViewedAt);
    }

    private void ensureLookupMapsLoaded() {
        if (cachedByNumber != null && cachedByGlyph != null) {
            return;
        }
        synchronized (this) {
            if (cachedByNumber != null && cachedByGlyph != null) {
                return;
            }
            List<KangxiRadical> all = datasetLoader.loadAll();
            Map<Integer, KangxiRadical> byNumber = new HashMap<>(all.size());
            Map<String, KangxiRadical> byGlyph = new LinkedHashMap<>(all.size() * 2);
            // Ưu tiên ánh xạ ký tự chính trước để biến thể không ghi đè ký tự gốc của bộ thủ khác
            for (KangxiRadical radical : all) {
                byNumber.put(radical.number(), radical);
                byGlyph.putIfAbsent(radical.symbol(), radical);
            }
            for (KangxiRadical radical : all) {
                for (String variant : radical.variants()) {
                    if (variant != null && !variant.isBlank()) {
                        byGlyph.putIfAbsent(variant.trim(), radical);
                    }
                }
            }
            cachedByNumber = Collections.unmodifiableMap(byNumber);
            cachedByGlyph = Collections.unmodifiableMap(byGlyph);
        }
    }

    /**
     * Tính toán toàn bộ số liệu tổng hợp cho bảng tổng quan Bento (tiến độ vòng tròn, 6 chủ đề và 6 bộ thủ mở gần đây).
     *
     * @return bản tóm tắt tổng quan 214 bộ thủ
     */
    public RadicalDashboardSummary getDashboardSummary() {
        List<KangxiRadical> allRadicals = datasetLoader.loadAll();
        Map<Integer, RadicalProgress> progressMap = loadProgressMap();
        return buildDashboardSummary(allRadicals, progressMap);
    }

    private RadicalDashboardSummary buildDashboardSummary(
            List<KangxiRadical> allRadicals,
            Map<Integer, RadicalProgress> progressMap
    ) {

        int mastered = 0;
        int learning = 0;
        int unlearned = 0;
        int commonTotal = 0;
        int commonMastered = 0;

        Map<RadicalCategory, Integer> totalByCategory = new EnumMap<>(RadicalCategory.class);
        Map<RadicalCategory, Integer> masteredByCategory = new EnumMap<>(RadicalCategory.class);
        Map<RadicalCategory, List<String>> previewGlyphsByCategory = new EnumMap<>(RadicalCategory.class);
        for (RadicalCategory category : RadicalCategory.values()) {
            totalByCategory.put(category, 0);
            masteredByCategory.put(category, 0);
            previewGlyphsByCategory.put(category, new ArrayList<>());
        }

        Map<Integer, KangxiRadical> radicalByNumber = new HashMap<>(allRadicals.size());
        for (KangxiRadical radical : allRadicals) {
            radicalByNumber.put(radical.number(), radical);
            RadicalProgress progress = progressMap.get(radical.number());
            RadicalMasteryStatus status = progress == null ? RadicalMasteryStatus.UNLEARNED : progress.status();
            switch (status) {
                case MASTERED -> mastered++;
                case LEARNING -> learning++;
                case UNLEARNED -> unlearned++;
            }
            if (radical.common()) {
                commonTotal++;
                if (status == RadicalMasteryStatus.MASTERED) {
                    commonMastered++;
                }
            }
            RadicalCategory cat = radical.category();
            totalByCategory.put(cat, totalByCategory.get(cat) + 1);
            if (status == RadicalMasteryStatus.MASTERED) {
                masteredByCategory.put(cat, masteredByCategory.get(cat) + 1);
            }
            List<String> previews = previewGlyphsByCategory.get(cat);
            if (previews.size() < 5 && (radical.common() || previews.size() < 5)) {
                // Ưu tiên chọn các bộ thủ phổ biến để hiển thị xem trước trên thẻ chủ đề
                if (radical.common()) {
                    previews.add(radical.symbol());
                }
            }
        }

        // Bổ sung cho đủ 5 ký tự xem trước nếu chủ đề có ít hơn 5 bộ phổ biến
        for (KangxiRadical radical : allRadicals) {
            List<String> previews = previewGlyphsByCategory.get(radical.category());
            if (previews.size() < 5 && !previews.contains(radical.symbol())) {
                previews.add(radical.symbol());
            }
        }

        List<RadicalCategorySummary> categories = new ArrayList<>();
        for (RadicalCategory category : RadicalCategory.values()) {
            categories.add(new RadicalCategorySummary(
                    category,
                    masteredByCategory.get(category),
                    totalByCategory.get(category),
                    List.copyOf(previewGlyphsByCategory.get(category))
            ));
        }

        List<RadicalItem> recentRadicals = progressMap.values().stream()
                .filter(progress -> progress.lastViewedAt() != null)
                .sorted(Comparator.comparing(RadicalProgress::lastViewedAt).reversed())
                .limit(RECENT_RADICALS_LIMIT)
                .map(progress -> {
                    KangxiRadical radical = radicalByNumber.get(progress.radicalNumber());
                    if (radical == null) {
                        return null;
                    }
                    return new RadicalItem(radical, progress.status(), progress.lastViewedAt());
                })
                .filter(Objects::nonNull)
                .toList();

        int totalCount = allRadicals.size();
        double masteredPercent = totalCount == 0 ? 0.0 : (mastered * 100.0) / totalCount;

        return new RadicalDashboardSummary(
                totalCount,
                mastered,
                learning,
                unlearned,
                masteredPercent,
                commonMastered,
                commonTotal,
                List.copyOf(categories),
                recentRadicals
        );
    }

    /**
     * Đặt tường minh trạng thái nắm vững cho một bộ thủ và lưu bền vững vào SQLite.
     *
     * @param radicalNumber số thứ tự bộ thủ (1..214)
     * @param status trạng thái nắm vững mới
     * @return bản ghi tiến độ sau khi lưu
     */
    public RadicalProgress setStatus(int radicalNumber, RadicalMasteryStatus status) {
        Objects.requireNonNull(status, "status must not be null");
        return progressRepository.upsertStatus(radicalNumber, status, Instant.now(clock));
    }

    /**
     * Cập nhật hàng loạt trạng thái nắm vững cho nhiều bộ thủ (ví dụ cả nhóm cùng số nét)
     * trong một giao dịch SQLite nguyên tử duy nhất.
     *
     * @param radicalNumbers danh sách số thứ tự bộ thủ cần cập nhật
     * @param status trạng thái nắm vững mục tiêu
     */
    public void markBatchStatus(List<Integer> radicalNumbers, RadicalMasteryStatus status) {
        Objects.requireNonNull(radicalNumbers, "radicalNumbers must not be null");
        Objects.requireNonNull(status, "status must not be null");
        if (radicalNumbers.isEmpty()) {
            return;
        }
        progressRepository.upsertBatchStatus(radicalNumbers, status, Instant.now(clock));
    }

    /**
     * Chuyển vòng trạng thái nắm vững của bộ thủ (UNLEARNED -> LEARNING -> MASTERED -> UNLEARNED).
     *
     * @param radicalNumber số thứ tự bộ thủ (1..214)
     * @return bản ghi tiến độ sau khi chuyển đổi
     */
    public RadicalProgress toggleStatus(int radicalNumber) {
        RadicalMasteryStatus current = progressRepository.findByRadicalNumber(radicalNumber)
                .map(RadicalProgress::status)
                .orElse(RadicalMasteryStatus.UNLEARNED);
        return setStatus(radicalNumber, current.nextStatus());
    }

    /**
     * Ghi nhận thời điểm người học mở xem một bộ thủ để hiển thị trên thanh "Đang mở gần đây".
     *
     * @param radicalNumber số thứ tự bộ thủ (1..214)
     * @return bản ghi tiến độ sau khi cập nhật
     */
    public RadicalProgress recordViewed(int radicalNumber) {
        return progressRepository.recordViewed(radicalNumber, Instant.now(clock));
    }

    /**
     * Trả về danh sách các số nét hiện có trong bộ dữ liệu (1..17) phục vụ bộ lọc dropdown.
     *
     * @return danh sách số nét tăng dần không trùng lặp
     */
    public List<Integer> listAvailableStrokeCounts() {
        return datasetLoader.loadAll().stream()
                .map(KangxiRadical::strokeCount)
                .distinct()
                .sorted()
                .toList();
    }

    private Map<Integer, RadicalProgress> loadProgressMap() {
        List<RadicalProgress> allProgress = progressRepository.findAll();
        Map<Integer, RadicalProgress> map = new HashMap<>(allProgress.size());
        for (RadicalProgress progress : allProgress) {
            map.put(progress.radicalNumber(), progress);
        }
        return map;
    }

    private boolean matchesSearch(
            KangxiRadical radical,
            String rawSearch,
            String lowerSearch,
            String foldedSearch
    ) {
        if (String.valueOf(radical.number()).equals(rawSearch)
                || ("#" + radical.number()).equals(rawSearch)) {
            return true;
        }
        if (radical.symbol().contains(rawSearch)) {
            return true;
        }
        for (String variant : radical.variants()) {
            if (variant.contains(rawSearch)) {
                return true;
            }
        }
        if (containsFolded(radical.sinoVietnamese(), lowerSearch, foldedSearch)) {
            return true;
        }
        if (containsFolded(radical.meaningVi(), lowerSearch, foldedSearch)) {
            return true;
        }
        if (containsFolded(radical.meaningEn(), lowerSearch, foldedSearch)) {
            return true;
        }
        if (containsFolded(radical.readingJa(), lowerSearch, foldedSearch)) {
            return true;
        }
        for (String kanji : radical.exampleKanji()) {
            if (kanji.contains(rawSearch)) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsFolded(String field, String lowerSearch, String foldedSearch) {
        if (field == null || field.isBlank()) {
            return false;
        }
        if (field.toLowerCase(Locale.ROOT).contains(lowerSearch)) {
            return true;
        }
        return !foldedSearch.isEmpty() && foldDiacritics(field).contains(foldedSearch);
    }

    private static String foldDiacritics(String input) {
        if (input == null || input.isBlank()) {
            return "";
        }
        String normalized = Normalizer.normalize(input.trim(), Normalizer.Form.NFD);
        String stripped = COMBINING_MARKS.matcher(normalized).replaceAll("");
        return stripped.replace('đ', 'd').replace('Đ', 'd').toLowerCase(Locale.ROOT);
    }

    /**
     * Bản ghi kết hợp giữa dữ liệu tĩnh của một bộ thủ Khang Hy và trạng thái học hiện tại của người dùng.
     */
    public record RadicalItem(
            KangxiRadical radical,
            RadicalMasteryStatus status,
            Instant lastViewedAt
    ) {
    }

    /**
     * Tiêu chí lọc đa chiều khi tìm kiếm bộ thủ.
     */
    public record RadicalQuery(
            RadicalCategory category,
            RadicalPosition position,
            Integer strokeCount,
            RadicalMasteryStatus status,
            boolean commonOnly,
            String searchQuery
    ) {
        public static RadicalQuery all() {
            return new RadicalQuery(null, null, null, null, false, "");
        }
    }

    /**
     * Số liệu tiến độ và 5 ký tự xem trước cho từng thẻ chủ đề trong lưới Bento 3x2.
     */
    public record RadicalCategorySummary(
            RadicalCategory category,
            int masteredCount,
            int totalCount,
            List<String> previewGlyphs
    ) {
        public double progressRatio() {
            return totalCount <= 0 ? 0.0 : (double) masteredCount / (double) totalCount;
        }
    }

    /**
     * Kết quả truy vấn gộp danh sách hiển thị và danh sách nhóm từ cùng một bản chụp tiến độ SQLite.
     */
    public record StudyQuerySnapshot(
            List<RadicalItem> studyItems,
            List<RadicalItem> groupItems
    ) {
    }

    /**
     * Bản chụp đồng nhất toàn bộ dữ liệu giao diện 214 Bộ thủ từ một lần đọc SQLite duy nhất.
     */
    public record FullStudySnapshot(
            RadicalDashboardSummary summary,
            List<RadicalItem> studyItems,
            List<RadicalItem> groupItems,
            RadicalItem refreshedSelected
    ) {
    }

    /**
     * Số liệu tổng hợp cho bảng điều khiển Bento của màn hình 214 Bộ thủ.
     */
    public record RadicalDashboardSummary(
            int totalCount,
            int masteredCount,
            int learningCount,
            int unlearnedCount,
            double masteredPercent,
            int commonMilestoneCompleted,
            int commonMilestoneTarget,
            List<RadicalCategorySummary> categories,
            List<RadicalItem> recentRadicals
    ) {
    }
}
