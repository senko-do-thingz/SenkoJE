package com.senkoje.persistence.repository;

import com.senkoje.domain.fsrs.optimizer.ReviewHistoryItem;
import com.senkoje.domain.model.CardState;
import com.senkoje.domain.model.FsrsParameterSet;
import com.senkoje.domain.model.FsrsParameterSet.Source;
import com.senkoje.domain.model.ReviewRating;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.repository.FsrsParameterSetRepository;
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
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Triển khai SQLite cho {@link FsrsParameterSetRepository} quản lý bộ tham số FSRS-6 cá nhân hóa
 * theo ngôn ngữ (JA/EN), kích hoạt/hoàn nguyên trong giao dịch và đọc luồng lịch sử ôn tập.
 */
public class SqliteFsrsParameterSetRepository implements FsrsParameterSetRepository {

    private final SqliteTransactionExecutor transactionExecutor;

    /**
     * Khởi tạo kho lưu trữ bộ tham số FSRS-6 sử dụng trình quản lý kết nối SQLite.
     *
     * @param connectionManager trình quản lý kết nối SQLite
     */
    public SqliteFsrsParameterSetRepository(SqliteConnectionManager connectionManager) {
        this(new SqliteTransactionExecutor(connectionManager));
    }

    /**
     * Khởi tạo kho lưu trữ bộ tham số FSRS-6 tái sử dụng bộ thực thi giao dịch SQLite.
     *
     * @param transactionExecutor bộ thực thi giao dịch SQLite
     */
    public SqliteFsrsParameterSetRepository(SqliteTransactionExecutor transactionExecutor) {
        this.transactionExecutor = Objects.requireNonNull(
                transactionExecutor,
                "transactionExecutor must not be null"
        );
    }

    @Override
    public FsrsParameterSet insert(FsrsParameterSet parameterSet) {
        Objects.requireNonNull(parameterSet, "parameterSet must not be null");
        String sql = """
                INSERT INTO fsrs_parameter_sets (
                    target_language, parameter_version, weights, source,
                    review_count, card_count, log_loss_before, log_loss_after,
                    rmse_before, rmse_after, is_active, created_at
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """;
        return transactionExecutor.executeInTransaction("insert FSRS parameter set", connection -> {
            // Nếu bản ghi chèn mới yêu cầu kích hoạt ngay, hủy kích hoạt bản ghi cũ của cùng ngôn ngữ trước
            if (parameterSet.active()) {
                try (PreparedStatement deactivatePs = connection.prepareStatement("""
                        UPDATE fsrs_parameter_sets
                        SET is_active = 0
                        WHERE target_language = ? AND is_active = 1
                        """)) {
                    deactivatePs.setString(1, parameterSet.targetLanguage().name());
                    deactivatePs.executeUpdate();
                }
            }

            try (PreparedStatement ps = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
                ps.setString(1, parameterSet.targetLanguage().name());
                ps.setString(2, parameterSet.parameterVersion());
                ps.setString(3, FsrsParameterSet.serializeWeights(parameterSet.weights()));
                ps.setString(4, parameterSet.source().name());
                ps.setInt(5, parameterSet.reviewCount());
                ps.setInt(6, parameterSet.cardCount());
                setNullableDouble(ps, 7, parameterSet.logLossBefore());
                setNullableDouble(ps, 8, parameterSet.logLossAfter());
                setNullableDouble(ps, 9, parameterSet.rmseBefore());
                setNullableDouble(ps, 10, parameterSet.rmseAfter());
                ps.setInt(11, parameterSet.active() ? 1 : 0);
                ps.setString(12, parameterSet.createdAt().toString());
                ps.executeUpdate();

                try (ResultSet keys = ps.getGeneratedKeys()) {
                    if (!keys.next()) {
                        throw new SQLException("Failed to retrieve generated fsrs_parameter_sets id");
                    }
                    long generatedId = keys.getLong(1);
                    return new FsrsParameterSet(
                            generatedId,
                            parameterSet.targetLanguage(),
                            parameterSet.parameterVersion(),
                            parameterSet.weights(),
                            parameterSet.source(),
                            parameterSet.reviewCount(),
                            parameterSet.cardCount(),
                            parameterSet.logLossBefore(),
                            parameterSet.logLossAfter(),
                            parameterSet.rmseBefore(),
                            parameterSet.rmseAfter(),
                            parameterSet.active(),
                            parameterSet.createdAt()
                    );
                }
            }
        });
    }

    @Override
    public Optional<FsrsParameterSet> findById(long id) {
        String sql = """
                SELECT id, target_language, parameter_version, weights, source,
                       review_count, card_count, log_loss_before, log_loss_after,
                       rmse_before, rmse_after, is_active, created_at
                FROM fsrs_parameter_sets
                WHERE id = ?
                """;
        return transactionExecutor.executeRead("find FSRS parameter set by id", connection -> {
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setLong(1, id);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
                }
            }
        });
    }

    @Override
    public Optional<FsrsParameterSet> findActiveByLanguage(TargetLanguage targetLanguage) {
        Objects.requireNonNull(targetLanguage, "targetLanguage must not be null");
        String sql = """
                SELECT id, target_language, parameter_version, weights, source,
                       review_count, card_count, log_loss_before, log_loss_after,
                       rmse_before, rmse_after, is_active, created_at
                FROM fsrs_parameter_sets
                WHERE target_language = ? AND is_active = 1
                LIMIT 1
                """;
        return transactionExecutor.executeRead("find active FSRS parameter set by language", connection -> {
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setString(1, targetLanguage.name());
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
                }
            }
        });
    }

    @Override
    public List<FsrsParameterSet> findRecentByLanguage(TargetLanguage targetLanguage, int limit) {
        Objects.requireNonNull(targetLanguage, "targetLanguage must not be null");
        if (limit < 1) {
            throw new IllegalArgumentException("limit must be at least 1");
        }
        String sql = """
                SELECT id, target_language, parameter_version, weights, source,
                       review_count, card_count, log_loss_before, log_loss_after,
                       rmse_before, rmse_after, is_active, created_at
                FROM fsrs_parameter_sets
                WHERE target_language = ?
                ORDER BY created_at DESC, id DESC
                LIMIT ?
                """;
        return transactionExecutor.executeRead("find recent FSRS parameter sets by language", connection -> {
            List<FsrsParameterSet> results = new ArrayList<>();
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setString(1, targetLanguage.name());
                ps.setInt(2, limit);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        results.add(mapRow(rs));
                    }
                }
            }
            return List.copyOf(results);
        });
    }

    @Override
    public boolean existsByParameterVersion(String parameterVersion) {
        if (parameterVersion == null || parameterVersion.isBlank()) {
            return false;
        }
        String sql = "SELECT 1 FROM fsrs_parameter_sets WHERE parameter_version = ? LIMIT 1";
        return transactionExecutor.executeRead("check FSRS parameter version existence", connection -> {
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setString(1, parameterVersion.trim());
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next();
                }
            }
        });
    }

    @Override
    public FsrsParameterSet activate(long id) {
        return transactionExecutor.executeInTransaction("activate FSRS parameter set", connection -> {
            FsrsParameterSet target;
            String findSql = """
                    SELECT id, target_language, parameter_version, weights, source,
                           review_count, card_count, log_loss_before, log_loss_after,
                           rmse_before, rmse_after, is_active, created_at
                    FROM fsrs_parameter_sets
                    WHERE id = ?
                    """;
            try (PreparedStatement findPs = connection.prepareStatement(findSql)) {
                findPs.setLong(1, id);
                try (ResultSet rs = findPs.executeQuery()) {
                    if (!rs.next()) {
                        throw new IllegalArgumentException("FSRS parameter set not found: " + id);
                    }
                    target = mapRow(rs);
                }
            }

            // Hủy kích hoạt toàn bộ bộ tham số cũ của cùng ngôn ngữ TRƯỚC khi bật is_active = 1
            // để luôn thỏa mãn chỉ mục duy nhất từng phần idx_fsrs_parameter_sets_active
            try (PreparedStatement deactivatePs = connection.prepareStatement("""
                    UPDATE fsrs_parameter_sets
                    SET is_active = 0
                    WHERE target_language = ? AND is_active = 1
                    """)) {
                deactivatePs.setString(1, target.targetLanguage().name());
                deactivatePs.executeUpdate();
            }

            try (PreparedStatement activatePs = connection.prepareStatement("""
                    UPDATE fsrs_parameter_sets
                    SET is_active = 1
                    WHERE id = ?
                    """)) {
                activatePs.setLong(1, id);
                int updated = activatePs.executeUpdate();
                if (updated != 1) {
                    throw new SQLException("Expected to activate exactly 1 FSRS parameter set row for id=" + id);
                }
            }

            return target.withActive(true);
        });
    }

    @Override
    public int deactivateAllForLanguage(TargetLanguage targetLanguage) {
        Objects.requireNonNull(targetLanguage, "targetLanguage must not be null");
        String sql = """
                UPDATE fsrs_parameter_sets
                SET is_active = 0
                WHERE target_language = ? AND is_active = 1
                """;
        return transactionExecutor.executeInTransaction("deactivate FSRS parameter sets for language", connection -> {
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setString(1, targetLanguage.name());
                return ps.executeUpdate();
            }
        });
    }

    @Override
    public void streamReviewHistoryByLanguage(
            TargetLanguage targetLanguage,
            Consumer<ReviewHistoryItem> consumer,
            BooleanSupplier isCancelled
    ) {
        Objects.requireNonNull(targetLanguage, "targetLanguage must not be null");
        Objects.requireNonNull(consumer, "consumer must not be null");
        BooleanSupplier cancelCheck = isCancelled != null ? isCancelled : () -> false;
        if (cancelCheck.getAsBoolean()) {
            return;
        }

        // Chỉ đọc các cột cần thiết cho ReviewHistoryItem, lọc theo decks.target_language và sắp theo card_id + thời gian
        String sql = """
                SELECT rl.card_id, rl.reviewed_at, rl.rating, rl.previous_state
                FROM review_logs rl
                INNER JOIN cards c ON c.id = rl.card_id
                INNER JOIN decks d ON d.id = c.deck_id
                WHERE d.target_language = ?
                ORDER BY rl.card_id ASC, rl.reviewed_at ASC, rl.id ASC
                """;
        transactionExecutor.executeRead("stream review history by target language", connection -> {
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setString(1, targetLanguage.name());
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        if (cancelCheck.getAsBoolean()) {
                            return null;
                        }
                        long cardId = rs.getLong("card_id");
                        Instant reviewedAt = Instant.parse(rs.getString("reviewed_at"));
                        ReviewRating rating = ReviewRating.fromValue(rs.getInt("rating"));
                        String rawPreviousState = rs.getString("previous_state");
                        CardState previousState = (rawPreviousState == null || rawPreviousState.isBlank())
                                ? null
                                : CardState.fromCode(rawPreviousState);
                        consumer.accept(new ReviewHistoryItem(cardId, reviewedAt, rating, previousState));
                    }
                }
            }
            return null;
        });
    }

    private static void setNullableDouble(PreparedStatement ps, int index, Double value) throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.REAL);
        } else {
            ps.setDouble(index, value);
        }
    }

    private static Double getNullableDouble(ResultSet rs, String column) throws SQLException {
        Object raw = rs.getObject(column);
        return raw == null ? null : ((Number) raw).doubleValue();
    }

    private static FsrsParameterSet mapRow(ResultSet rs) throws SQLException {
        return new FsrsParameterSet(
                rs.getLong("id"),
                TargetLanguage.fromCode(rs.getString("target_language")),
                rs.getString("parameter_version"),
                FsrsParameterSet.parseWeights(rs.getString("weights")),
                Source.fromCode(rs.getString("source")),
                rs.getInt("review_count"),
                rs.getInt("card_count"),
                getNullableDouble(rs, "log_loss_before"),
                getNullableDouble(rs, "log_loss_after"),
                getNullableDouble(rs, "rmse_before"),
                getNullableDouble(rs, "rmse_after"),
                rs.getInt("is_active") == 1,
                Instant.parse(rs.getString("created_at"))
        );
    }
}
