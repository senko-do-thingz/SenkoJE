package com.senkoje.persistence.repository;

import com.senkoje.domain.model.RadicalMasteryStatus;
import com.senkoje.domain.model.RadicalProgress;
import com.senkoje.domain.repository.RadicalProgressRepository;
import com.senkoje.persistence.sqlite.SqliteConnectionManager;
import com.senkoje.persistence.sqlite.SqliteTransactionExecutor;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Triển khai SQLite cho kho lưu trữ tiến độ học tập 214 bộ thủ Khang Hy trong bảng radical_progress.
 */
public class SqliteRadicalProgressRepository implements RadicalProgressRepository {

    private final SqliteTransactionExecutor transactionExecutor;

    /**
     * Khởi tạo kho lưu trữ tiến độ bộ thủ sử dụng trình quản lý kết nối SQLite.
     *
     * @param connectionManager trình quản lý kết nối SQLite
     */
    public SqliteRadicalProgressRepository(SqliteConnectionManager connectionManager) {
        this.transactionExecutor = new SqliteTransactionExecutor(connectionManager);
    }

    @Override
    public List<RadicalProgress> findAll() {
        String sql = """
                SELECT radical_number, status, last_viewed_at, updated_at
                FROM radical_progress
                ORDER BY radical_number ASC
                """;
        return transactionExecutor.executeRead("list all radical progress", connection -> {
            List<RadicalProgress> results = new ArrayList<>();
            try (PreparedStatement ps = connection.prepareStatement(sql);
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    results.add(mapRow(rs));
                }
            }
            return results;
        });
    }

    @Override
    public Optional<RadicalProgress> findByRadicalNumber(int radicalNumber) {
        String sql = """
                SELECT radical_number, status, last_viewed_at, updated_at
                FROM radical_progress
                WHERE radical_number = ?
                """;
        return transactionExecutor.executeRead("find radical progress by number", connection -> {
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setInt(1, radicalNumber);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        return Optional.of(mapRow(rs));
                    }
                    return Optional.empty();
                }
            }
        });
    }

    @Override
    public RadicalProgress upsertStatus(int radicalNumber, RadicalMasteryStatus status, Instant updatedAt) {
        Objects.requireNonNull(status, "status must not be null");
        Objects.requireNonNull(updatedAt, "updatedAt must not be null");
        String sql = """
                INSERT INTO radical_progress (radical_number, status, last_viewed_at, updated_at)
                VALUES (?, ?, ?, ?)
                ON CONFLICT(radical_number) DO UPDATE SET
                    status = excluded.status,
                    last_viewed_at = COALESCE(radical_progress.last_viewed_at, excluded.last_viewed_at),
                    updated_at = excluded.updated_at
                """;
        return transactionExecutor.executeInTransaction("upsert radical status", connection -> {
            String timestamp = updatedAt.toString();
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setInt(1, radicalNumber);
                ps.setString(2, status.name());
                ps.setString(3, timestamp);
                ps.setString(4, timestamp);
                ps.executeUpdate();
            }
            try (PreparedStatement select = connection.prepareStatement("""
                    SELECT radical_number, status, last_viewed_at, updated_at
                    FROM radical_progress
                    WHERE radical_number = ?
                    """)) {
                select.setInt(1, radicalNumber);
                try (ResultSet rs = select.executeQuery()) {
                    if (rs.next()) {
                        return mapRow(rs);
                    }
                }
            }
            return new RadicalProgress(radicalNumber, status, updatedAt, updatedAt);
        });
    }

    @Override
    public void upsertBatchStatus(List<Integer> radicalNumbers, RadicalMasteryStatus status, Instant updatedAt) {
        Objects.requireNonNull(radicalNumbers, "radicalNumbers must not be null");
        Objects.requireNonNull(status, "status must not be null");
        Objects.requireNonNull(updatedAt, "updatedAt must not be null");
        if (radicalNumbers.isEmpty()) {
            return;
        }
        String sql = """
                INSERT INTO radical_progress (radical_number, status, last_viewed_at, updated_at)
                VALUES (?, ?, NULL, ?)
                ON CONFLICT(radical_number) DO UPDATE SET
                    status = excluded.status,
                    updated_at = excluded.updated_at
                """;
        transactionExecutor.executeInTransaction("upsert batch radical status", connection -> {
            String timestamp = updatedAt.toString();
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                for (Integer number : radicalNumbers) {
                    if (number == null || number < 1 || number > 214) {
                        continue;
                    }
                    ps.setInt(1, number);
                    ps.setString(2, status.name());
                    ps.setString(3, timestamp);
                    ps.addBatch();
                }
                ps.executeBatch();
            }
            return null;
        });
    }

    @Override
    public RadicalProgress recordViewed(int radicalNumber, Instant viewedAt) {
        Objects.requireNonNull(viewedAt, "viewedAt must not be null");
        String sql = """
                INSERT INTO radical_progress (radical_number, status, last_viewed_at, updated_at)
                VALUES (?, 'UNLEARNED', ?, ?)
                ON CONFLICT(radical_number) DO UPDATE SET
                    last_viewed_at = excluded.last_viewed_at,
                    updated_at = excluded.updated_at
                """;
        return transactionExecutor.executeInTransaction("record radical viewed", connection -> {
            String timestamp = viewedAt.toString();
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setInt(1, radicalNumber);
                ps.setString(2, timestamp);
                ps.setString(3, timestamp);
                ps.executeUpdate();
            }
            try (PreparedStatement select = connection.prepareStatement("""
                    SELECT radical_number, status, last_viewed_at, updated_at
                    FROM radical_progress
                    WHERE radical_number = ?
                    """)) {
                select.setInt(1, radicalNumber);
                try (ResultSet rs = select.executeQuery()) {
                    if (rs.next()) {
                        return mapRow(rs);
                    }
                }
            }
            return new RadicalProgress(radicalNumber, RadicalMasteryStatus.UNLEARNED, viewedAt, viewedAt);
        });
    }

    private RadicalProgress mapRow(ResultSet rs) throws SQLException {
        String lastViewedRaw = rs.getString("last_viewed_at");
        Instant lastViewedAt = (lastViewedRaw == null || lastViewedRaw.isBlank())
                ? null
                : Instant.parse(lastViewedRaw);
        return new RadicalProgress(
                rs.getInt("radical_number"),
                RadicalMasteryStatus.valueOf(rs.getString("status")),
                lastViewedAt,
                Instant.parse(rs.getString("updated_at"))
        );
    }
}
