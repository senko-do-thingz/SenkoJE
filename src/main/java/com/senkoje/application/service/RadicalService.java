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
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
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
    private static final int COMMON_MILESTONE_TARGET = 50;

    private final OfflineRadicalDatasetLoader datasetLoader;
    private final RadicalProgressRepository progressRepository;
    private final Clock clock;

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
        RadicalQuery effectiveQuery = query == null ? RadicalQuery.all() : query;
        List<KangxiRadical> allRadicals = datasetLoader.loadAll();
        Map<Integer, RadicalProgress> progressMap = loadProgressMap();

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
        if (radicalNumber < 1 || radicalNumber > 214) {
            return Optional.empty();
        }
        Map<Integer, RadicalProgress> progressMap = loadProgressMap();
        for (KangxiRadical radical : datasetLoader.loadAll()) {
            if (radical.number() == radicalNumber) {
                RadicalProgress progress = progressMap.get(radicalNumber);
                RadicalMasteryStatus status = progress == null ? RadicalMasteryStatus.UNLEARNED : progress.status();
                return Optional.of(new RadicalItem(radical, status, progress == null ? null : progress.lastViewedAt()));
            }
        }
        return Optional.empty();
    }

    /**
     * Tính toán toàn bộ số liệu tổng hợp cho bảng tổng quan Bento (tiến độ vòng tròn, 6 chủ đề và 6 bộ thủ mở gần đây).
     *
     * @return bản tóm tắt tổng quan 214 bộ thủ
     */
    public RadicalDashboardSummary getDashboardSummary() {
        List<KangxiRadical> allRadicals = datasetLoader.loadAll();
        Map<Integer, RadicalProgress> progressMap = loadProgressMap();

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
        int milestoneTarget = Math.min(COMMON_MILESTONE_TARGET, Math.max(1, commonTotal));

        return new RadicalDashboardSummary(
                totalCount,
                mastered,
                learning,
                unlearned,
                masteredPercent,
                Math.min(commonMastered, milestoneTarget),
                milestoneTarget,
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
