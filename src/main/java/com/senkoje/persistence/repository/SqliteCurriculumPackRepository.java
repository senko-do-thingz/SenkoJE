package com.senkoje.persistence.repository;

import com.senkoje.domain.model.InstalledCurriculumPack;
import com.senkoje.domain.repository.CurriculumPackRepository;
import com.senkoje.domain.repository.PersistenceException;
import com.senkoje.persistence.sqlite.SqliteConnectionManager;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Triển khai SQLite cho kho lưu trữ trạng thái cài đặt các gói học liệu tích hợp sẵn.
 */
public class SqliteCurriculumPackRepository implements CurriculumPackRepository {

    private final SqliteConnectionManager connectionManager;

    /**
     * Khởi tạo kho lưu trữ gói học liệu SQLite.
     *
     * @param connectionManager trình quản lý kết nối SQLite
     */
    public SqliteCurriculumPackRepository(SqliteConnectionManager connectionManager) {
        this.connectionManager = Objects.requireNonNull(connectionManager, "connectionManager must not be null");
    }

    @Override
    public List<InstalledCurriculumPack> findAll() {
        String sql = """
                SELECT pack_id, pack_version, deck_id, installed_card_count, installed_at
                FROM installed_curriculum_packs
                ORDER BY installed_at ASC, pack_id ASC
                """;
        try (Connection connection = connectionManager.openConnection();
             PreparedStatement ps = connection.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            List<InstalledCurriculumPack> result = new ArrayList<>();
            while (rs.next()) {
                result.add(mapRow(rs));
            }
            return List.copyOf(result);
        } catch (SQLException exception) {
            throw new PersistenceException("Failed to load installed curriculum packs", exception);
        }
    }

    @Override
    public Optional<InstalledCurriculumPack> findByPackId(String packId) {
        if (packId == null || packId.isBlank()) {
            return Optional.empty();
        }
        String sql = """
                SELECT pack_id, pack_version, deck_id, installed_card_count, installed_at
                FROM installed_curriculum_packs
                WHERE pack_id = ?
                """;
        try (Connection connection = connectionManager.openConnection();
             PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, packId.trim());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapRow(rs));
                }
                return Optional.empty();
            }
        } catch (SQLException exception) {
            throw new PersistenceException("Failed to find installed curriculum pack: " + packId, exception);
        }
    }

    @Override
    public void upsert(InstalledCurriculumPack installedPack) {
        Objects.requireNonNull(installedPack, "installedPack must not be null");
        String sql = """
                INSERT INTO installed_curriculum_packs (
                    pack_id, pack_version, deck_id, installed_card_count, installed_at
                ) VALUES (?, ?, ?, ?, ?)
                ON CONFLICT(pack_id) DO UPDATE SET
                    pack_version = excluded.pack_version,
                    deck_id = excluded.deck_id,
                    installed_card_count = excluded.installed_card_count,
                    installed_at = excluded.installed_at
                """;
        try (Connection connection = connectionManager.openConnection();
             PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, installedPack.packId());
            ps.setString(2, installedPack.packVersion());
            ps.setLong(3, installedPack.deckId());
            ps.setInt(4, installedPack.installedCardCount());
            ps.setString(5, installedPack.installedAt().toString());
            ps.executeUpdate();
        } catch (SQLException exception) {
            throw new PersistenceException(
                    "Failed to upsert installed curriculum pack: " + installedPack.packId(), exception);
        }
    }

    @Override
    public boolean deleteByPackId(String packId) {
        if (packId == null || packId.isBlank()) {
            return false;
        }
        String sql = "DELETE FROM installed_curriculum_packs WHERE pack_id = ?";
        try (Connection connection = connectionManager.openConnection();
             PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, packId.trim());
            return ps.executeUpdate() > 0;
        } catch (SQLException exception) {
            throw new PersistenceException("Failed to delete installed curriculum pack: " + packId, exception);
        }
    }

    private static InstalledCurriculumPack mapRow(ResultSet rs) throws SQLException {
        return new InstalledCurriculumPack(
                rs.getString("pack_id"),
                rs.getString("pack_version"),
                rs.getLong("deck_id"),
                rs.getInt("installed_card_count"),
                Instant.parse(rs.getString("installed_at"))
        );
    }
}
