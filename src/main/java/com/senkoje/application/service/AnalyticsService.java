package com.senkoje.application.service;

import com.senkoje.application.dto.DashboardSummary;
import com.senkoje.application.dto.HeatmapDay;
import com.senkoje.application.dto.RecentSessionSummary;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.DeckSettings;
import com.senkoje.domain.model.PracticeSession;
import com.senkoje.domain.model.ReviewLog;
import com.senkoje.domain.model.StudySession;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.repository.CardRepository;
import com.senkoje.domain.repository.DeckRepository;
import com.senkoje.domain.repository.PracticeSessionRepository;
import com.senkoje.domain.repository.ReviewLogRepository;
import com.senkoje.domain.repository.ReviewStateRepository;
import com.senkoje.domain.repository.StudySessionRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Dịch vụ phân tích học tập tính toán toàn bộ chỉ số Dashboard, biểu đồ nhiệt
 * và chuỗi ngày học từ dữ liệu SQLite cục bộ (bao gồm cả FSRS-6 lẫn các phiên luyện tập đa chế độ)
 * theo múi giờ được cấu hình.
 */
public class AnalyticsService {

    public static final int DEFAULT_HEATMAP_DAYS = 84;
    public static final int DEFAULT_RECENT_SESSIONS_LIMIT = 10;
    private static final int STREAK_LOOKBACK_DAYS = 365;

    private final DeckRepository deckRepository;
    private final CardRepository cardRepository;
    private final ReviewStateRepository reviewStateRepository;
    private final ReviewLogRepository reviewLogRepository;
    private final StudySessionRepository studySessionRepository;
    private final PracticeSessionRepository practiceSessionRepository;
    private final Clock clock;

    /**
     * Hàm khởi tạo tương thích ngược không cần kho lưu trữ phiên luyện tập đa chế độ.
     *
     * @param deckRepository kho lưu trữ bộ thẻ
     * @param cardRepository kho lưu trữ thẻ
     * @param reviewStateRepository kho lưu trữ trạng thái ôn tập
     * @param reviewLogRepository kho lưu trữ nhật ký ôn tập
     * @param studySessionRepository kho lưu trữ phiên học FSRS-6
     * @param clock nguồn thời gian và múi giờ chuẩn của ứng dụng
     */
    public AnalyticsService(
            DeckRepository deckRepository,
            CardRepository cardRepository,
            ReviewStateRepository reviewStateRepository,
            ReviewLogRepository reviewLogRepository,
            StudySessionRepository studySessionRepository,
            Clock clock
    ) {
        this(
                deckRepository,
                cardRepository,
                reviewStateRepository,
                reviewLogRepository,
                studySessionRepository,
                null,
                clock
        );
    }

    /**
     * Khởi tạo dịch vụ phân tích đầy đủ với cả kho lưu trữ phiên FSRS-6 và phiên luyện tập đa chế độ.
     *
     * @param deckRepository kho lưu trữ bộ thẻ
     * @param cardRepository kho lưu trữ thẻ
     * @param reviewStateRepository kho lưu trữ trạng thái ôn tập
     * @param reviewLogRepository kho lưu trữ nhật ký ôn tập
     * @param studySessionRepository kho lưu trữ phiên học FSRS-6
     * @param practiceSessionRepository kho lưu trữ phiên luyện tập đa chế độ (có thể null khi kiểm thử cũ)
     * @param clock nguồn thời gian và múi giờ chuẩn của ứng dụng
     */
    public AnalyticsService(
            DeckRepository deckRepository,
            CardRepository cardRepository,
            ReviewStateRepository reviewStateRepository,
            ReviewLogRepository reviewLogRepository,
            StudySessionRepository studySessionRepository,
            PracticeSessionRepository practiceSessionRepository,
            Clock clock
    ) {
        this.deckRepository = Objects.requireNonNull(deckRepository, "deckRepository must not be null");
        this.cardRepository = Objects.requireNonNull(cardRepository, "cardRepository must not be null");
        this.reviewStateRepository = Objects.requireNonNull(
                reviewStateRepository, "reviewStateRepository must not be null");
        this.reviewLogRepository = Objects.requireNonNull(
                reviewLogRepository, "reviewLogRepository must not be null");
        this.studySessionRepository = Objects.requireNonNull(
                studySessionRepository, "studySessionRepository must not be null");
        this.practiceSessionRepository = practiceSessionRepository;
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * Tổng hợp toàn bộ chỉ số Dashboard tại thời điểm hiện tại.
     *
     * @return đối tượng DashboardSummary
     */
    public DashboardSummary getDashboardSummary() {
        return getDashboardSummary(clock.instant(), null);
    }

    /**
     * Tổng hợp chỉ số Dashboard theo ngôn ngữ đang học hiện hành (JA hoặc EN, hoặc null để tổng hợp toàn bộ).
     *
     * @param languageFilter ngôn ngữ cần lọc (null để tính tất cả)
     * @return đối tượng DashboardSummary
     */
    public DashboardSummary getDashboardSummary(TargetLanguage languageFilter) {
        return getDashboardSummary(clock.instant(), languageFilter);
    }

    /**
     * Tổng hợp toàn bộ chỉ số Dashboard tại một mốc thời gian tường minh để hỗ trợ kiểm thử tất định.
     *
     * @param asOf mốc thời gian tính toán
     * @return đối tượng DashboardSummary
     */
    public DashboardSummary getDashboardSummary(Instant asOf) {
        return getDashboardSummary(asOf, null);
    }

    /**
     * Tổng hợp chỉ số Dashboard tại mốc thời gian tường minh kèm tùy chọn lọc theo ngôn ngữ đang học.
     *
     * @param asOf mốc thời gian tính toán
     * @param languageFilter ngôn ngữ cần lọc (null để tính tất cả)
     * @return đối tượng DashboardSummary
     */
    public DashboardSummary getDashboardSummary(Instant asOf, TargetLanguage languageFilter) {
        Objects.requireNonNull(asOf, "asOf must not be null");
        ZoneId zone = clock.getZone();
        LocalDate today = localDateOf(asOf, zone);
        Instant todayStart = startOfLocalDay(today, zone);
        Instant todayEndExclusive = endOfLocalDayExclusive(today, zone);
        Instant todayEndInclusive = todayEndExclusive.minusNanos(1);

        List<Deck> allDecks = deckRepository.findAll().stream()
                .filter(d -> languageFilter == null || d.targetLanguage() == languageFilter)
                .toList();
        Map<Long, String> deckTitlesById = new HashMap<>();
        int totalDecks = allDecks.size();
        int cardsDueToday = 0;
        int newCardsAvailable = 0;
        int totalCards = 0;

        for (Deck deck : allDecks) {
            if (deck.id() == null) {
                continue;
            }
            deckTitlesById.put(deck.id(), deck.title());
            cardsDueToday += reviewStateRepository.findDueByDeckId(deck.id(), asOf).size();
            totalCards += cardRepository.findByDeckId(deck.id()).size();

            int newLimit = deckRepository.findSettingsByDeckId(deck.id())
                    .map(DeckSettings::newCardsPerDay)
                    .orElse(DeckSettings.DEFAULT_NEW_CARDS_PER_DAY);
            int newReviewedToday = reviewLogRepository.countNewCardsReviewedBetween(
                    deck.id(), todayStart, todayEndExclusive);
            int remainingNewQuota = Math.max(0, newLimit - newReviewedToday);
            if (remainingNewQuota > 0) {
                newCardsAvailable += reviewStateRepository.findNewByDeckId(deck.id(), remainingNewQuota).size();
            }
        }

        // Đọc toàn bộ nhật ký ôn tập trong 365 ngày gần nhất một lần duy nhất (lọc theo ngôn ngữ nếu có)
        LocalDate lookbackStartDate = today.minusDays(STREAK_LOOKBACK_DAYS - 1L);
        Instant lookbackStart = startOfLocalDay(lookbackStartDate, zone);
        List<ReviewLog> recentLogs = languageFilter == null
                ? reviewLogRepository.findByReviewedAtBetween(lookbackStart, todayEndInclusive)
                : reviewLogRepository.findByReviewedAtBetweenAndLanguage(
                        lookbackStart, todayEndInclusive, languageFilter);

        Map<LocalDate, Integer> dailyFsrsReviewCounts = new HashMap<>();
        long todayResponseTimeMs = 0L;
        for (ReviewLog log : recentLogs) {
            LocalDate reviewDate = log.reviewedAt().atZone(zone).toLocalDate();
            dailyFsrsReviewCounts.merge(reviewDate, 1, Integer::sum);
            if (reviewDate.equals(today) && log.responseTimeMs() != null && log.responseTimeMs() > 0) {
                todayResponseTimeMs += log.responseTimeMs();
            }
        }

        // Chỉ số KPI reviewsCompletedToday giữ nguyên phạm vi thuần FSRS-6 theo Hợp đồng 7
        int reviewsCompletedToday = dailyFsrsReviewCounts.getOrDefault(today, 0);

        // Hợp nhất hoạt động luyện tập đa chế độ (totalItems > 0) vào biểu đồ nhiệt, chuỗi ngày học và thời lượng hôm nay
        Map<LocalDate, Integer> dailyActivityCounts = new HashMap<>(dailyFsrsReviewCounts);
        long practiceStudyTimeSecondsToday = 0L;
        if (practiceSessionRepository != null) {
            List<PracticeSession> completedPracticeSessions = practiceSessionRepository
                    .findCompletedBetweenByLanguage(languageFilter, lookbackStart, todayEndExclusive);
            for (PracticeSession practiceSession : completedPracticeSessions) {
                Instant completedAt = practiceSession.completedAt();
                if (practiceSession.totalItems() > 0) {
                    LocalDate practiceDate = completedAt.atZone(zone).toLocalDate();
                    dailyActivityCounts.merge(practiceDate, practiceSession.totalItems(), Integer::sum);
                }
                if (!completedAt.isBefore(todayStart) && completedAt.isBefore(todayEndExclusive)
                        && practiceSession.durationMs() > 0) {
                    practiceStudyTimeSecondsToday += practiceSession.durationMs() / 1000L;
                }
            }
        }

        int currentStreakDays = calculateStreakDays(today, dailyActivityCounts);
        List<HeatmapDay> heatmapDays = buildHeatmap(today, dailyActivityCounts);

        // Hợp nhất danh sách phiên FSRS-6 và phiên luyện tập gần nhất khớp ngôn ngữ, sắp xếp giảm dần theo startedAt
        List<StudySession> rawRecentSessions = languageFilter == null
                ? studySessionRepository.findRecent(DEFAULT_RECENT_SESSIONS_LIMIT)
                : studySessionRepository.findRecentByLanguage(DEFAULT_RECENT_SESSIONS_LIMIT, languageFilter);
        List<PracticeSession> rawRecentPracticeSessions = practiceSessionRepository == null
                ? List.of()
                : practiceSessionRepository.findRecentByLanguage(languageFilter, DEFAULT_RECENT_SESSIONS_LIMIT);

        List<RecentSessionSummary> mergedRecentSessions = new ArrayList<>(
                rawRecentSessions.size() + rawRecentPracticeSessions.size());

        for (StudySession session : rawRecentSessions) {
            String deckTitle = session.deckId() == null ? null : deckTitlesById.get(session.deckId());
            mergedRecentSessions.add(new RecentSessionSummary(
                    session.id(),
                    session.deckId(),
                    deckTitle,
                    session.startedAt(),
                    session.completedAt(),
                    session.cardsReviewed(),
                    session.durationSeconds(),
                    RecentSessionSummary.MODE_FSRS
            ));
        }

        for (PracticeSession practiceSession : rawRecentPracticeSessions) {
            String deckTitle = practiceSession.deckId() == null
                    ? null
                    : deckTitlesById.get(practiceSession.deckId());
            int durationSeconds = (int) Math.min(
                    Integer.MAX_VALUE,
                    Math.max(0L, practiceSession.durationMs() / 1000L)
            );
            mergedRecentSessions.add(new RecentSessionSummary(
                    practiceSession.id() == null ? 0L : practiceSession.id(),
                    practiceSession.deckId(),
                    deckTitle,
                    practiceSession.startedAt(),
                    practiceSession.completedAt(),
                    practiceSession.totalItems(),
                    durationSeconds,
                    practiceSession.studyMode()
            ));
        }

        mergedRecentSessions.sort(Comparator
                .comparing(RecentSessionSummary::startedAt, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(RecentSessionSummary::completedAt, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(RecentSessionSummary::sessionId, Comparator.reverseOrder()));

        List<RecentSessionSummary> recentSessions = mergedRecentSessions.size() > DEFAULT_RECENT_SESSIONS_LIMIT
                ? List.copyOf(mergedRecentSessions.subList(0, DEFAULT_RECENT_SESSIONS_LIMIT))
                : List.copyOf(mergedRecentSessions);

        long fsrsStudyTimeSeconds = studySessionRepository.sumDurationSecondsBetween(
                todayStart, todayEndExclusive, languageFilter);
        int dailyStudyTimeSeconds = (int) Math.min(
                Integer.MAX_VALUE,
                Math.max(0L, fsrsStudyTimeSeconds + practiceStudyTimeSecondsToday)
        );

        // Nếu chưa có bản ghi phiên học nào trong ngày nhưng đã có lượt ôn tập FSRS-6, ước lượng từ response_time_ms
        if (dailyStudyTimeSeconds == 0 && todayResponseTimeMs > 0) {
            dailyStudyTimeSeconds = (int) Math.max(1L, Math.round(todayResponseTimeMs / 1000.0));
        }

        return new DashboardSummary(
                totalDecks,
                totalCards,
                cardsDueToday,
                newCardsAvailable,
                reviewsCompletedToday,
                dailyStudyTimeSeconds,
                currentStreakDays,
                List.copyOf(heatmapDays),
                recentSessions
        );
    }

    /**
     * Chuyển đổi một mốc thời gian sang ngày địa phương theo múi giờ chuẩn của dịch vụ.
     *
     * @param instant mốc thời gian cần chuyển đổi
     * @param zone múi giờ địa phương
     * @return ngày địa phương tương ứng
     */
    public static LocalDate localDateOf(Instant instant, ZoneId zone) {
        Objects.requireNonNull(instant, "instant must not be null");
        Objects.requireNonNull(zone, "zone must not be null");
        return instant.atZone(zone).toLocalDate();
    }

    /**
     * Tính mốc bắt đầu (bao gồm) của một ngày địa phương theo múi giờ chỉ định.
     *
     * @param date ngày địa phương
     * @param zone múi giờ địa phương
     * @return mốc Instant bắt đầu ngày (00:00 địa phương)
     */
    public static Instant startOfLocalDay(LocalDate date, ZoneId zone) {
        Objects.requireNonNull(date, "date must not be null");
        Objects.requireNonNull(zone, "zone must not be null");
        return date.atStartOfDay(zone).toInstant();
    }

    /**
     * Tính mốc kết thúc (loại trừ) của một ngày địa phương theo múi giờ chỉ định.
     *
     * @param date ngày địa phương
     * @param zone múi giờ địa phương
     * @return mốc Instant bắt đầu ngày kế tiếp (00:00 địa phương hôm sau)
     */
    public static Instant endOfLocalDayExclusive(LocalDate date, ZoneId zone) {
        Objects.requireNonNull(date, "date must not be null");
        Objects.requireNonNull(zone, "zone must not be null");
        return date.plusDays(1).atStartOfDay(zone).toInstant();
    }

    private int calculateStreakDays(LocalDate today, Map<LocalDate, Integer> dailyActivityCounts) {
        // Nếu hôm nay đã có hoạt động học tập thì đếm lùi từ hôm nay; nếu chưa thì giữ chuỗi tính đến hôm qua
        LocalDate cursor = dailyActivityCounts.getOrDefault(today, 0) > 0 ? today : today.minusDays(1);
        int streak = 0;
        while (dailyActivityCounts.getOrDefault(cursor, 0) > 0) {
            streak++;
            cursor = cursor.minusDays(1);
        }
        return streak;
    }

    private List<HeatmapDay> buildHeatmap(LocalDate today, Map<LocalDate, Integer> dailyActivityCounts) {
        List<HeatmapDay> days = new ArrayList<>(DEFAULT_HEATMAP_DAYS);
        LocalDate startDate = today.minusDays(DEFAULT_HEATMAP_DAYS - 1L);
        for (int i = 0; i < DEFAULT_HEATMAP_DAYS; i++) {
            LocalDate date = startDate.plusDays(i);
            int count = dailyActivityCounts.getOrDefault(date, 0);
            days.add(new HeatmapDay(date, count, resolveIntensityLevel(count)));
        }
        return days;
    }

    private int resolveIntensityLevel(int reviewCount) {
        if (reviewCount <= 0) {
            return 0;
        }
        if (reviewCount < 5) {
            return 1;
        }
        if (reviewCount < 15) {
            return 2;
        }
        if (reviewCount < 30) {
            return 3;
        }
        return 4;
    }
}
