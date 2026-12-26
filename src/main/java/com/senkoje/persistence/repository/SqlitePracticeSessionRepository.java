package com.senkoje.persistence.repository;

import com.senkoje.domain.model.PracticeSession;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.repository.PracticeSessionRepository;
import com.senkoje.persistence.sqlite.SqliteConnectionManager;
import com.senkoje.persistence.sqlite.SqliteTransactionExecutor;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Triển khai SQLite cho kho lưu trữ lịch sử các phiên luyện tập đa chế độ trong bảng practice_sessions.
 */
public class SqlitePracticeSessionRepository implements PracticeSessionRepository {

    private final SqliteTransactionExecutor transactionExecutor;

    /**
     * Khởi tạo kho lưu trữ phiên luyện tập sử dụng trình quản lý kết nối SQLite dùng chung.
     *
     * @param connectionManager trình quản lý kết nối SQLite
     */
    public SqlitePracticeSessionRepository(SqliteConnectionManager connectionManager) {
        this.transactionExecutor = new SqliteTransactionExecutor(connectionManager);
    }

    @Override
    public PracticeSession save(PracticeSession session) {
        Objects.requireNonNull(session, "session must not be null");
        String sql = """
                INSERT INTO practice_sessions (
                    deck_id, target_language, study_mode, card_scope, prompt_direction,
                    total_items, correct_items, score_percent, duration_ms, started_at, completed_at
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """;
        return transactionExecutor.executeInTransaction("save practice session", connection -> {
            try (PreparedStatement ps = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
                if (session.deckId() == null) {
                    ps.setNull(1, Types.INTEGER);
                } else {
                    ps.setLong(1, session.deckId());
                }
                ps.setString(2, session.targetLanguage().name());
                ps.setString(3, session.studyMode());
                ps.setString(4, session.cardScope());
                ps.setString(5, session.promptDirection());
                ps.setInt(6, session.totalItems());
                ps.setInt(7, session.correctItems());
                ps.setDouble(8, session.scorePercent());
                ps.setLong(9, session.durationMs());
                ps.setString(10, session.startedAt().toString());
                ps.setString(11, session.completedAt().toString());
                ps.executeUpdate();
                try (ResultSet keys = ps.getGeneratedKeys()) {
                    if (!keys.next()) {
                        throw new SQLException("Failed to retrieve generated practice_session id");
                    }
                    return new PracticeSession(
                            keys.getLong(1),
                            session.deckId(),
                            session.targetLanguage(),
                            session.studyMode(),
                            session.cardScope(),
                            session.promptDirection(),
                            session.totalItems(),
                            session.correctItems(),
                            session.scorePercent(),
                            session.durationMs(),
                            session.startedAt(),
                            session.completedAt()
                    );
                }
            }
        });
    }

    @Override
    public Optional<PracticeSession> findById(long id) {
        String sql = """
                SELECT id, deck_id, target_language, study_mode, card_scope, prompt_direction,
                       total_items, correct_items, score_percent, duration_ms, started_at, completed_at
                FROM practice_sessions
                WHERE id = ?
                """;
        return transactionExecutor.executeRead("find practice session by id", connection -> {
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setLong(1, id);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        return Optional.of(mapPracticeSession(rs));
                    }
                    return Optional.empty();
                }
            }
        });
    }

    @Override
    public List<PracticeSession> findByDeckId(long deckId) {
        String sql = """
                SELECT id, deck_id, target_language, study_mode, card_scope, prompt_direction,
                       total_items, correct_items, score_percent, duration_ms, started_at, completed_at
                FROM practice_sessions
                WHERE deck_id = ?
                ORDER BY completed_at DESC, id DESC
                """;
        return transactionExecutor.executeRead("find practice sessions by deck id", connection -> {
            List<PracticeSession> sessions = new ArrayList<>();
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setLong(1, deckId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        sessions.add(mapPracticeSession(rs));
                    }
                }
            }
            return sessions;
        });
    }

    @Override
    public List<PracticeSession> findRecentByLanguage(TargetLanguage targetLanguage, int limit) {
        if (limit <= 0) {
            return List.of();
        }
        String sql = targetLanguage == null
                ? """
                  SELECT id, deck_id, target_language, study_mode, card_scope, prompt_direction,
                         total_items, correct_items, score_percent, duration_ms, started_at, completed_at
                  FROM practice_sessions
                  ORDER BY completed_at DESC, id DESC
                  LIMIT ?
                  """
                : """
                  SELECT id, deck_id, target_language, study_mode, card_scope, prompt_direction,
                         total_items, correct_items, score_percent, duration_ms, started_at, completed_at
                  FROM practice_sessions
                  WHERE target_language = ?
                  ORDER BY completed_at DESC, id DESC
                  LIMIT ?
                  """;
        return transactionExecutor.executeRead("find recent practice sessions by language", connection -> {
            List<PracticeSession> sessions = new ArrayList<>();
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                if (targetLanguage == null) {
                    ps.setInt(1, limit);
                } else {
                    ps.setString(1, targetLanguage.name());
                    ps.setInt(2, limit);
                }
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        sessions.add(mapPracticeSession(rs));
                    }
                }
            }
            return sessions;
        });
    }

    @Override
    public List<PracticeSession> findStartedBetweenByLanguage(
            TargetLanguage targetLanguage,
            Instant startInclusive,
            Instant endExclusive
    ) {
        return findBetweenByTimestampColumn("started_at", targetLanguage, startInclusive, endExclusive);
    }

    @Override
    public List<PracticeSession> findCompletedBetweenByLanguage(
            TargetLanguage targetLanguage,
            Instant startInclusive,
            Instant endExclusive
    ) {
        return findBetweenByTimestampColumn("completed_at", targetLanguage, startInclusive, endExclusive);
    }

    @Override
    public Optional<Long> findBestMatchDurationMs(long deckId) {
        List<Long> top = findTopMatchDurations(deckId, 1);
        return top.isEmpty() ? Optional.empty() : Optional.of(top.getFirst());
    }

    @Override
    public List<Long> findTopMatchDurations(long deckId, int limit) {
        if (limit <= 0) {
            return List.of();
        }
        // Tận dụng trực tiếp chỉ mục idx_practice_sessions_match_best trên (deck_id, study_mode, duration_ms)
        String sql = """
                SELECT duration_ms
                FROM practice_sessions
                WHERE deck_id = ?
                  AND study_mode = 'MATCH'
                ORDER BY duration_ms ASC, completed_at ASC, id ASC
                LIMIT ?
                """;
        return transactionExecutor.executeRead("find top match durations by deck id", connection -> {
            List<Long> durations = new ArrayList<>();
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setLong(1, deckId);
                ps.setInt(2, limit);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        durations.add(rs.getLong("duration_ms"));
                    }
                }
            }
            return durations;
        });
    }

    @Override
    public boolean deleteById(long id) {
        String sql = "DELETE FROM practice_sessions WHERE id = ?";
        return transactionExecutor.executeInTransaction("delete practice session", connection -> {
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setLong(1, id);
                return ps.executeUpdate() > 0;
            }
        });
    }

    private List<PracticeSession> findBetweenByTimestampColumn(
            String timestampColumn,
            TargetLanguage targetLanguage,
            Instant startInclusive,
            Instant endExclusive
    ) {
        Objects.requireNonNull(startInclusive, "startInclusive must not be null");
        Objects.requireNonNull(endExclusive, "endExclusive must not be null");

        String sql = targetLanguage == null
                ? "SELECT id, deck_id, target_language, study_mode, card_scope, prompt_direction, "
                        + "total_items, correct_items, score_percent, duration_ms, started_at, completed_at "
                        + "FROM practice_sessions "
                        + "WHERE " + timestampColumn + " >= ? AND " + timestampColumn + " < ? "
                        + "ORDER BY " + timestampColumn + " ASC, id ASC"
                : "SELECT id, deck_id, target_language, study_mode, card_scope, prompt_direction, "
                        + "total_items, correct_items, score_percent, duration_ms, started_at, completed_at "
                        + "FROM practice_sessions "
                        + "WHERE target_language = ? AND " + timestampColumn + " >= ? AND " + timestampColumn + " < ? "
                        + "ORDER BY " + timestampColumn + " ASC, id ASC";

        return transactionExecutor.executeRead("find practice sessions by " + timestampColumn + " range", connection -> {
            List<PracticeSession> sessions = new ArrayList<>();
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                if (targetLanguage == null) {
                    ps.setString(1, startInclusive.toString());
                    ps.setString(2, endExclusive.toString());
                } else {
                    ps.setString(1, targetLanguage.name());
                    ps.setString(2, startInclusive.toString());
                    ps.setString(3, endExclusive.toString());
                }
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        sessions.add(mapPracticeSession(rs));
                    }
                }
            }
            return sessions;
        });
    }

    private PracticeSession mapPracticeSession(ResultSet rs) throws SQLException {
        Object rawDeckId = rs.getObject("deck_id");
        Long deckId = rawDeckId == null ? null : ((Number) rawDeckId).longValue();
        return new PracticeSession(
                rs.getLong("id"),
                deckId,
                TargetLanguage.fromCode(rs.getString("target_language")),
                rs.getString("study_mode"),
                rs.getString("card_scope"),
                rs.getString("prompt_direction"),
                rs.getInt("total_items"),
                rs.getInt("correct_items"),
                rs.getDouble("score_percent"),
                rs.getLong("duration_ms"),
                Instant.parse(rs.getString("started_at")),
                Instant.parse(rs.getString("completed_at"))
        );
    }
}
