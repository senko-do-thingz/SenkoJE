package com.senkoje.persistence.repository;

import com.senkoje.domain.model.CardLearnProgress;
import com.senkoje.domain.repository.CardLearnProgressRepository;
import com.senkoje.persistence.sqlite.SqliteConnectionManager;
import com.senkoje.persistence.sqlite.SqliteTransactionExecutor;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Triển khai SQLite cho kho lưu trữ tiến độ học ngắn hạn của từng thẻ trong bảng card_learn_progress.
 */
public class SqliteCardLearnProgressRepository implements CardLearnProgressRepository {

    private final SqliteTransactionExecutor transactionExecutor;

    /**
     * Khởi tạo kho lưu trữ tiến độ Learn sử dụng trình quản lý kết nối SQLite dùng chung.
     *
     * @param connectionManager trình quản lý kết nối SQLite
     */
    public SqliteCardLearnProgressRepository(SqliteConnectionManager connectionManager) {
        this.transactionExecutor = new SqliteTransactionExecutor(connectionManager);
    }

    @Override
    public CardLearnProgress upsert(CardLearnProgress progress) {
        Objects.requireNonNull(progress, "progress must not be null");
        String sql = """
                INSERT INTO card_learn_progress (
                    card_id, stage, consecutive_correct, total_attempts, total_correct,
                    last_practiced_at, updated_at
                )
                VALUES (?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(card_id) DO UPDATE SET
                    stage = excluded.stage,
                    consecutive_correct = excluded.consecutive_correct,
                    total_attempts = excluded.total_attempts,
                    total_correct = excluded.total_correct,
                    last_practiced_at = excluded.last_practiced_at,
                    updated_at = excluded.updated_at
                """;
        return transactionExecutor.executeInTransaction("upsert card learn progress", connection -> {
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setLong(1, progress.cardId());
                ps.setInt(2, progress.stage());
                ps.setInt(3, progress.consecutiveCorrect());
                ps.setInt(4, progress.totalAttempts());
                ps.setInt(5, progress.totalCorrect());
                if (progress.lastPracticedAt() == null) {
                    ps.setNull(6, Types.VARCHAR);
                } else {
                    ps.setString(6, progress.lastPracticedAt().toString());
                }
                ps.setString(7, progress.updatedAt().toString());
                ps.executeUpdate();
            }
            return progress;
        });
    }

    @Override
    public Optional<CardLearnProgress> findByCardId(long cardId) {
        String sql = """
                SELECT card_id, stage, consecutive_correct, total_attempts, total_correct,
                       last_practiced_at, updated_at
                FROM card_learn_progress
                WHERE card_id = ?
                """;
        return transactionExecutor.executeRead("find card learn progress by card id", connection -> {
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setLong(1, cardId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        return Optional.of(mapProgress(rs));
                    }
                    return Optional.empty();
                }
            }
        });
    }

    @Override
    public Map<Long, CardLearnProgress> findByDeckId(long deckId) {
        String sql = """
                SELECT clp.card_id, clp.stage, clp.consecutive_correct, clp.total_attempts,
                       clp.total_correct, clp.last_practiced_at, clp.updated_at
                FROM card_learn_progress clp
                INNER JOIN cards c ON c.id = clp.card_id
                WHERE c.deck_id = ?
                ORDER BY clp.card_id ASC
                """;
        return transactionExecutor.executeRead("find card learn progress by deck id", connection -> {
            Map<Long, CardLearnProgress> results = new LinkedHashMap<>();
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setLong(1, deckId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        CardLearnProgress item = mapProgress(rs);
                        results.put(item.cardId(), item);
                    }
                }
            }
            return results;
        });
    }

    @Override
    public int resetByDeckId(long deckId) {
        String sql = """
                DELETE FROM card_learn_progress
                WHERE card_id IN (SELECT id FROM cards WHERE deck_id = ?)
                """;
        return transactionExecutor.executeInTransaction("reset card learn progress by deck id", connection -> {
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setLong(1, deckId);
                return ps.executeUpdate();
            }
        });
    }

    @Override
    public boolean deleteByCardId(long cardId) {
        String sql = "DELETE FROM card_learn_progress WHERE card_id = ?";
        return transactionExecutor.executeInTransaction("delete card learn progress by card id", connection -> {
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setLong(1, cardId);
                return ps.executeUpdate() > 0;
            }
        });
    }

    private CardLearnProgress mapProgress(ResultSet rs) throws SQLException {
        String rawLastPracticed = rs.getString("last_practiced_at");
        Instant lastPracticedAt = (rawLastPracticed == null || rawLastPracticed.isBlank())
                ? null
                : Instant.parse(rawLastPracticed);
        return new CardLearnProgress(
                rs.getLong("card_id"),
                rs.getInt("stage"),
                rs.getInt("consecutive_correct"),
                rs.getInt("total_attempts"),
                rs.getInt("total_correct"),
                lastPracticedAt,
                Instant.parse(rs.getString("updated_at"))
        );
    }
}
