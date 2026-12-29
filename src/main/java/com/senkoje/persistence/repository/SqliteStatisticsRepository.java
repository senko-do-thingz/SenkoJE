package com.senkoje.persistence.repository;

import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.repository.StatisticsRepository;
import com.senkoje.domain.statistics.CardMemorySnapshot;
import com.senkoje.domain.statistics.DailyDueCount;
import com.senkoje.domain.statistics.DailyReviewActivity;
import com.senkoje.domain.statistics.MaturityBreakdown;
import com.senkoje.domain.statistics.RetentionSummary;
import com.senkoje.persistence.sqlite.SqliteConnectionManager;
import com.senkoje.persistence.sqlite.SqliteTransactionExecutor;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.zone.ZoneOffsetTransition;
import java.time.zone.ZoneRules;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Triển khai SQLite cho StatisticsRepository sử dụng gom nhóm GROUP BY trực tiếp trong SQL
 * trên các bảng FSRS-6 (decks, cards, review_states, review_logs) mà không tải toàn bộ review_logs vào bộ nhớ.
 */
public class SqliteStatisticsRepository implements StatisticsRepository {

    // Mốc chuẩn để kiểm tra xem múi giờ có còn chuyển tiếp giờ mùa hè (DST) trong dữ liệu hiện đại hay không
    private static final Instant MODERN_EPOCH = Instant.parse("1980-01-01T00:00:00Z");

    private final SqliteTransactionExecutor transactionExecutor;

    /**
     * Khởi tạo kho lưu trữ thống kê sử dụng trình quản lý kết nối SQLite.
     *
     * @param connectionManager trình quản lý kết nối SQLite
     */
    public SqliteStatisticsRepository(SqliteConnectionManager connectionManager) {
        this.transactionExecutor = new SqliteTransactionExecutor(connectionManager);
    }

    @Override
    public List<DailyDueCount> findDailyDueCounts(
            TargetLanguage languageFilter,
            Long deckId,
            LocalDate today,
            Instant horizonEndExclusive,
            ZoneId zone
    ) {
        Objects.requireNonNull(today, "today must not be null");
        Objects.requireNonNull(horizonEndExclusive, "horizonEndExclusive must not be null");
        Objects.requireNonNull(zone, "zone must not be null");

        Instant todayStart = today.atStartOfDay(zone).toInstant();
        String todayStartBound = formatBoundaryInstant(todayStart);
        String horizonEndBound = formatBoundaryInstant(horizonEndExclusive);
        Optional<String> constantOffsetModifier = resolveConstantOffsetModifier(zone, todayStart, horizonEndExclusive);

        if (constantOffsetModifier.isPresent()) {
            return queryDueCountsWithConstantOffset(
                    languageFilter,
                    deckId,
                    today,
                    todayStartBound,
                    horizonEndBound,
                    constantOffsetModifier.get()
            );
        }
        return queryDueCountsWithDstFallback(
                languageFilter,
                deckId,
                today,
                todayStartBound,
                horizonEndBound,
                zone
        );
    }

    @Override
    public RetentionSummary findRetentionSummary(
            TargetLanguage languageFilter,
            Long deckId,
            Instant startInclusive,
            Instant endExclusive
    ) {
        Objects.requireNonNull(endExclusive, "endExclusive must not be null");

        StringBuilder sql = new StringBuilder("""
                SELECT
                    COALESCE(SUM(CASE WHEN rl.previous_stability < ? THEN 1 ELSE 0 END), 0) AS young_total,
                    COALESCE(SUM(CASE WHEN rl.previous_stability < ? AND rl.rating >= ? THEN 1 ELSE 0 END), 0) AS young_passed,
                    COALESCE(SUM(CASE WHEN rl.previous_stability >= ? THEN 1 ELSE 0 END), 0) AS mature_total,
                    COALESCE(SUM(CASE WHEN rl.previous_stability >= ? AND rl.rating >= ? THEN 1 ELSE 0 END), 0) AS mature_passed
                FROM review_logs rl
                INNER JOIN cards c ON c.id = rl.card_id
                INNER JOIN decks d ON d.id = c.deck_id
                WHERE rl.previous_state = 'REVIEW'
                  AND rl.reviewed_at < ?
                """);
        if (startInclusive != null) {
            sql.append(" AND rl.reviewed_at >= ?");
        }
        if (languageFilter != null) {
            sql.append(" AND d.target_language = ?");
        }
        if (deckId != null) {
            sql.append(" AND c.deck_id = ?");
        }

        return transactionExecutor.executeRead("aggregate FSRS retention summary", connection -> {
            try (PreparedStatement ps = connection.prepareStatement(sql.toString())) {
                int index = 1;
                double matureThreshold = RetentionSummary.MATURE_STABILITY_THRESHOLD_DAYS;
                int passMinRating = RetentionSummary.PASS_MIN_RATING;
                ps.setDouble(index++, matureThreshold);
                ps.setDouble(index++, matureThreshold);
                ps.setInt(index++, passMinRating);
                ps.setDouble(index++, matureThreshold);
                ps.setDouble(index++, matureThreshold);
                ps.setInt(index++, passMinRating);
                ps.setString(index++, formatBoundaryInstant(endExclusive));
                if (startInclusive != null) {
                    ps.setString(index++, formatBoundaryInstant(startInclusive));
                }
                if (languageFilter != null) {
                    ps.setString(index++, languageFilter.name());
                }
                if (deckId != null) {
                    ps.setLong(index++, deckId);
                }

                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return RetentionSummary.empty();
                    }
                    int youngTotal = rs.getInt("young_total");
                    int youngPassed = rs.getInt("young_passed");
                    int matureTotal = rs.getInt("mature_total");
                    int maturePassed = rs.getInt("mature_passed");
                    return RetentionSummary.fromCounts(youngPassed, youngTotal, maturePassed, matureTotal);
                }
            }
        });
    }

    @Override
    public List<DailyReviewActivity> findDailyReviewActivity(
            TargetLanguage languageFilter,
            Long deckId,
            Instant startInclusive,
            Instant endExclusive,
            ZoneId zone
    ) {
        Objects.requireNonNull(endExclusive, "endExclusive must not be null");
        Objects.requireNonNull(zone, "zone must not be null");

        String startBound = startInclusive == null ? null : formatBoundaryInstant(startInclusive);
        String endBound = formatBoundaryInstant(endExclusive);
        Optional<String> constantOffsetModifier = resolveConstantOffsetModifier(zone, startInclusive, endExclusive);

        if (constantOffsetModifier.isPresent()) {
            return queryActivityWithConstantOffset(
                    languageFilter,
                    deckId,
                    startBound,
                    endBound,
                    constantOffsetModifier.get()
            );
        }
        return queryActivityWithDstFallback(
                languageFilter,
                deckId,
                startBound,
                endBound,
                zone
        );
    }

    @Override
    public MaturityBreakdown findMaturityBreakdown(TargetLanguage languageFilter, Long deckId) {
        StringBuilder sql = new StringBuilder("""
                SELECT
                    COALESCE(SUM(CASE WHEN c.suspended = 0 AND COALESCE(rs.state, 'NEW') = 'NEW' THEN 1 ELSE 0 END), 0) AS new_count,
                    COALESCE(SUM(CASE WHEN c.suspended = 0 AND rs.state = 'LEARNING' THEN 1 ELSE 0 END), 0) AS learning_count,
                    COALESCE(SUM(CASE WHEN c.suspended = 0 AND rs.state = 'RELEARNING' THEN 1 ELSE 0 END), 0) AS relearning_count,
                    COALESCE(SUM(CASE WHEN c.suspended = 0 AND rs.state = 'REVIEW' AND rs.stability < ? THEN 1 ELSE 0 END), 0) AS young_review_count,
                    COALESCE(SUM(CASE WHEN c.suspended = 0 AND rs.state = 'REVIEW' AND rs.stability >= ? THEN 1 ELSE 0 END), 0) AS mature_review_count,
                    COALESCE(SUM(CASE WHEN c.suspended = 1 THEN 1 ELSE 0 END), 0) AS suspended_count
                FROM decks d
                INNER JOIN cards c ON c.deck_id = d.id
                LEFT JOIN review_states rs ON rs.card_id = c.id
                WHERE 1 = 1
                """);
        if (languageFilter != null) {
            sql.append(" AND d.target_language = ?");
        }
        if (deckId != null) {
            sql.append(" AND c.deck_id = ?");
        }

        return transactionExecutor.executeRead("aggregate card maturity breakdown", connection -> {
            try (PreparedStatement ps = connection.prepareStatement(sql.toString())) {
                int index = 1;
                double matureThreshold = RetentionSummary.MATURE_STABILITY_THRESHOLD_DAYS;
                ps.setDouble(index++, matureThreshold);
                ps.setDouble(index++, matureThreshold);
                if (languageFilter != null) {
                    ps.setString(index++, languageFilter.name());
                }
                if (deckId != null) {
                    ps.setLong(index++, deckId);
                }

                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return MaturityBreakdown.empty();
                    }
                    return new MaturityBreakdown(
                            rs.getInt("new_count"),
                            rs.getInt("learning_count"),
                            rs.getInt("relearning_count"),
                            rs.getInt("young_review_count"),
                            rs.getInt("mature_review_count"),
                            rs.getInt("suspended_count")
                    );
                }
            }
        });
    }

    @Override
    public List<CardMemorySnapshot> findActiveCardMemorySnapshots(TargetLanguage languageFilter, Long deckId) {
        StringBuilder sql = new StringBuilder("""
                SELECT rs.stability, rs.difficulty, rs.last_reviewed_at
                FROM decks d
                INNER JOIN cards c ON c.deck_id = d.id
                INNER JOIN review_states rs ON rs.card_id = c.id
                WHERE c.suspended = 0
                  AND rs.state != 'NEW'
                  AND rs.stability > 0.0
                """);
        if (languageFilter != null) {
            sql.append(" AND d.target_language = ?");
        }
        if (deckId != null) {
            sql.append(" AND c.deck_id = ?");
        }

        return transactionExecutor.executeRead("load active card memory snapshots", connection -> {
            List<CardMemorySnapshot> results = new ArrayList<>();
            try (PreparedStatement ps = connection.prepareStatement(sql.toString())) {
                int index = 1;
                if (languageFilter != null) {
                    ps.setString(index++, languageFilter.name());
                }
                if (deckId != null) {
                    ps.setLong(index++, deckId);
                }

                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        String rawLastReviewedAt = rs.getString("last_reviewed_at");
                        Instant lastReviewedAt = rawLastReviewedAt == null ? null : Instant.parse(rawLastReviewedAt);
                        results.add(new CardMemorySnapshot(
                                rs.getDouble("stability"),
                                rs.getDouble("difficulty"),
                                lastReviewedAt
                        ));
                    }
                }
            }
            return results;
        });
    }

    @Override
    public int countLeeches(TargetLanguage languageFilter, Long deckId) {
        // Tận dụng chỉ mục idx_cards_deck_leech để đếm thẻ khó nhớ theo ngôn ngữ đang học và bộ thẻ tùy chọn
        StringBuilder sql = new StringBuilder("""
                SELECT COUNT(*)
                FROM decks d
                INNER JOIN cards c ON c.deck_id = d.id
                WHERE c.leech_flagged_at IS NOT NULL
                """);
        if (languageFilter != null) {
            sql.append(" AND d.target_language = ?");
        }
        if (deckId != null) {
            sql.append(" AND c.deck_id = ?");
        }

        return transactionExecutor.executeRead("count flagged leech cards for statistics", connection -> {
            try (PreparedStatement ps = connection.prepareStatement(sql.toString())) {
                int index = 1;
                if (languageFilter != null) {
                    ps.setString(index++, languageFilter.name());
                }
                if (deckId != null) {
                    ps.setLong(index++, deckId);
                }

                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? rs.getInt(1) : 0;
                }
            }
        });
    }

    private List<DailyDueCount> queryDueCountsWithConstantOffset(
            TargetLanguage languageFilter,
            Long deckId,
            LocalDate today,
            String todayStartBound,
            String horizonEndBound,
            String offsetModifier
    ) {
        // Mọi thẻ quá hạn trước đầu ngày hôm nay được gom trực tiếp vào ngày today ngay trong SQL
        StringBuilder sql = new StringBuilder("""
                SELECT
                    CASE
                        WHEN rs.due_at < ? THEN ?
                        ELSE date(rs.due_at, ?)
                    END AS due_day,
                    COALESCE(SUM(CASE WHEN rs.state = 'REVIEW' THEN 1 ELSE 0 END), 0) AS review_count,
                    COALESCE(SUM(CASE WHEN rs.state IN ('LEARNING', 'RELEARNING') THEN 1 ELSE 0 END), 0) AS learning_count
                FROM review_states rs
                INNER JOIN cards c ON c.id = rs.card_id
                INNER JOIN decks d ON d.id = c.deck_id
                WHERE c.suspended = 0
                  AND rs.state != 'NEW'
                  AND rs.due_at IS NOT NULL
                  AND rs.due_at < ?
                """);
        if (languageFilter != null) {
            sql.append(" AND d.target_language = ?");
        }
        if (deckId != null) {
            sql.append(" AND c.deck_id = ?");
        }
        sql.append(" GROUP BY due_day ORDER BY due_day ASC");

        return transactionExecutor.executeRead("aggregate daily due forecast", connection -> {
            List<DailyDueCount> results = new ArrayList<>();
            try (PreparedStatement ps = connection.prepareStatement(sql.toString())) {
                int index = 1;
                ps.setString(index++, todayStartBound);
                ps.setString(index++, today.toString());
                ps.setString(index++, offsetModifier);
                ps.setString(index++, horizonEndBound);
                if (languageFilter != null) {
                    ps.setString(index++, languageFilter.name());
                }
                if (deckId != null) {
                    ps.setLong(index++, deckId);
                }

                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        String rawDay = rs.getString("due_day");
                        if (rawDay == null) {
                            continue;
                        }
                        results.add(new DailyDueCount(
                                LocalDate.parse(rawDay),
                                rs.getInt("review_count"),
                                rs.getInt("learning_count")
                        ));
                    }
                }
            }
            return results;
        });
    }

    private List<DailyDueCount> queryDueCountsWithDstFallback(
            TargetLanguage languageFilter,
            Long deckId,
            LocalDate today,
            String todayStartBound,
            String horizonEndBound,
            ZoneId zone
    ) {
        // Khi khoảng dự báo cắt qua mốc đổi giờ mùa hè (DST), gom nhóm theo khung 15 phút UTC trong SQL rồi quy đổi sang ngày địa phương
        StringBuilder sql = new StringBuilder("""
                SELECT
                    CASE
                        WHEN rs.due_at < ? THEN 'OVERDUE'
                        ELSE strftime('%Y-%m-%dT%H:', rs.due_at)
                             || printf('%02d', (CAST(strftime('%M', rs.due_at) AS INTEGER) / 15) * 15)
                             || ':00Z'
                    END AS due_slot,
                    COALESCE(SUM(CASE WHEN rs.state = 'REVIEW' THEN 1 ELSE 0 END), 0) AS review_count,
                    COALESCE(SUM(CASE WHEN rs.state IN ('LEARNING', 'RELEARNING') THEN 1 ELSE 0 END), 0) AS learning_count
                FROM review_states rs
                INNER JOIN cards c ON c.id = rs.card_id
                INNER JOIN decks d ON d.id = c.deck_id
                WHERE c.suspended = 0
                  AND rs.state != 'NEW'
                  AND rs.due_at IS NOT NULL
                  AND rs.due_at < ?
                """);
        if (languageFilter != null) {
            sql.append(" AND d.target_language = ?");
        }
        if (deckId != null) {
            sql.append(" AND c.deck_id = ?");
        }
        sql.append(" GROUP BY due_slot ORDER BY due_slot ASC");

        return transactionExecutor.executeRead("aggregate daily due forecast across DST boundary", connection -> {
            Map<LocalDate, DailyDueCount> merged = new TreeMap<>();
            try (PreparedStatement ps = connection.prepareStatement(sql.toString())) {
                int index = 1;
                ps.setString(index++, todayStartBound);
                ps.setString(index++, horizonEndBound);
                if (languageFilter != null) {
                    ps.setString(index++, languageFilter.name());
                }
                if (deckId != null) {
                    ps.setLong(index++, deckId);
                }

                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        String slot = rs.getString("due_slot");
                        if (slot == null) {
                            continue;
                        }
                        LocalDate localDay = "OVERDUE".equals(slot)
                                ? today
                                : Instant.parse(slot).atZone(zone).toLocalDate();
                        int reviewCount = rs.getInt("review_count");
                        int learningCount = rs.getInt("learning_count");
                        merged.merge(
                                localDay,
                                new DailyDueCount(localDay, reviewCount, learningCount),
                                (left, right) -> new DailyDueCount(
                                        localDay,
                                        left.reviewCount() + right.reviewCount(),
                                        left.learningCount() + right.learningCount()
                                )
                        );
                    }
                }
            }
            return new ArrayList<>(merged.values());
        });
    }

    private List<DailyReviewActivity> queryActivityWithConstantOffset(
            TargetLanguage languageFilter,
            Long deckId,
            String startBound,
            String endBound,
            String offsetModifier
    ) {
        StringBuilder sql = new StringBuilder("""
                SELECT
                    date(rl.reviewed_at, ?) AS review_day,
                    COUNT(*) AS review_count,
                    COALESCE(SUM(rl.response_time_ms), 0) AS total_response_time_ms,
                    COUNT(rl.response_time_ms) AS timed_review_count
                FROM review_logs rl
                INNER JOIN cards c ON c.id = rl.card_id
                INNER JOIN decks d ON d.id = c.deck_id
                WHERE rl.reviewed_at < ?
                """);
        if (startBound != null) {
            sql.append(" AND rl.reviewed_at >= ?");
        }
        if (languageFilter != null) {
            sql.append(" AND d.target_language = ?");
        }
        if (deckId != null) {
            sql.append(" AND c.deck_id = ?");
        }
        sql.append(" GROUP BY review_day ORDER BY review_day ASC");

        return transactionExecutor.executeRead("aggregate daily review activity", connection -> {
            List<DailyReviewActivity> results = new ArrayList<>();
            try (PreparedStatement ps = connection.prepareStatement(sql.toString())) {
                int index = 1;
                ps.setString(index++, offsetModifier);
                ps.setString(index++, endBound);
                if (startBound != null) {
                    ps.setString(index++, startBound);
                }
                if (languageFilter != null) {
                    ps.setString(index++, languageFilter.name());
                }
                if (deckId != null) {
                    ps.setLong(index++, deckId);
                }

                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        String rawDay = rs.getString("review_day");
                        if (rawDay == null) {
                            continue;
                        }
                        results.add(mapDailyReviewActivity(LocalDate.parse(rawDay), rs));
                    }
                }
            }
            return results;
        });
    }

    private List<DailyReviewActivity> queryActivityWithDstFallback(
            TargetLanguage languageFilter,
            Long deckId,
            String startBound,
            String endBound,
            ZoneId zone
    ) {
        // Gom nhóm theo khung 15 phút UTC trong SQL rồi gộp theo ngày địa phương để xử lý chính xác mọi chuyển tiếp DST
        StringBuilder sql = new StringBuilder("""
                SELECT
                    strftime('%Y-%m-%dT%H:', rl.reviewed_at)
                        || printf('%02d', (CAST(strftime('%M', rl.reviewed_at) AS INTEGER) / 15) * 15)
                        || ':00Z' AS review_slot,
                    COUNT(*) AS review_count,
                    COALESCE(SUM(rl.response_time_ms), 0) AS total_response_time_ms,
                    COUNT(rl.response_time_ms) AS timed_review_count
                FROM review_logs rl
                INNER JOIN cards c ON c.id = rl.card_id
                INNER JOIN decks d ON d.id = c.deck_id
                WHERE rl.reviewed_at < ?
                """);
        if (startBound != null) {
            sql.append(" AND rl.reviewed_at >= ?");
        }
        if (languageFilter != null) {
            sql.append(" AND d.target_language = ?");
        }
        if (deckId != null) {
            sql.append(" AND c.deck_id = ?");
        }
        sql.append(" GROUP BY review_slot ORDER BY review_slot ASC");

        return transactionExecutor.executeRead("aggregate daily review activity across DST boundary", connection -> {
            Map<LocalDate, DailyReviewActivity> merged = new TreeMap<>();
            try (PreparedStatement ps = connection.prepareStatement(sql.toString())) {
                int index = 1;
                ps.setString(index++, endBound);
                if (startBound != null) {
                    ps.setString(index++, startBound);
                }
                if (languageFilter != null) {
                    ps.setString(index++, languageFilter.name());
                }
                if (deckId != null) {
                    ps.setLong(index++, deckId);
                }

                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        String slot = rs.getString("review_slot");
                        if (slot == null) {
                            continue;
                        }
                        LocalDate localDay = Instant.parse(slot).atZone(zone).toLocalDate();
                        DailyReviewActivity entry = mapDailyReviewActivity(localDay, rs);
                        merged.merge(localDay, entry, (left, right) -> new DailyReviewActivity(
                                localDay,
                                left.reviewCount() + right.reviewCount(),
                                left.totalResponseTimeMs() + right.totalResponseTimeMs(),
                                left.timedReviewCount() + right.timedReviewCount()
                        ));
                    }
                }
            }
            return new ArrayList<>(merged.values());
        });
    }

    private static DailyReviewActivity mapDailyReviewActivity(LocalDate day, ResultSet rs) throws SQLException {
        int reviewCount = rs.getInt("review_count");
        long totalResponseTimeMs = Math.max(0L, rs.getLong("total_response_time_ms"));
        int timedReviewCount = rs.getInt("timed_review_count");
        return new DailyReviewActivity(day, reviewCount, totalResponseTimeMs, timedReviewCount);
    }

    /**
     * Xác định bộ sửa đổi độ lệch giây cố định cho hàm date() của SQLite nếu múi giờ không đổi giờ mùa hè
     * trong khoảng thời gian truy vấn.
     */
    private static Optional<String> resolveConstantOffsetModifier(
            ZoneId zone,
            Instant rangeStart,
            Instant rangeEnd
    ) {
        ZoneRules rules = zone.getRules();
        if (rules.isFixedOffset()) {
            return Optional.of(formatOffsetModifier(rules.getOffset(rangeEnd).getTotalSeconds()));
        }
        Instant checkStart = rangeStart != null ? rangeStart : MODERN_EPOCH;
        ZoneOffsetTransition nextTransition = rules.nextTransition(checkStart.minusNanos(1));
        if (nextTransition == null || !nextTransition.getInstant().isBefore(rangeEnd)) {
            return Optional.of(formatOffsetModifier(rules.getOffset(rangeEnd).getTotalSeconds()));
        }
        return Optional.empty();
    }

    private static String formatOffsetModifier(int offsetSeconds) {
        return (offsetSeconds >= 0 ? "+" : "") + offsetSeconds + " seconds";
    }

    /**
     * Chuyển mốc Instant đầu ngày (giây tròn) thành chuỗi tiền tố ISO-8601 bỏ hậu tố 'Z' để phép so sánh
     * chuỗi trong SQLite vừa tận dụng chỉ mục vừa không bỏ sót các dấu thời gian có phần thập phân giây ở giây 00.
     */
    private static String formatBoundaryInstant(Instant instant) {
        String iso = instant.toString();
        if (instant.getNano() == 0 && iso.endsWith("Z")) {
            return iso.substring(0, iso.length() - 1);
        }
        return iso;
    }
}
