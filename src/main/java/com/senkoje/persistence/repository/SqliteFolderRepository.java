package com.senkoje.persistence.repository;

import com.senkoje.domain.model.Folder;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.repository.FolderRepository;
import com.senkoje.domain.repository.PersistenceException;
import com.senkoje.persistence.sqlite.SqliteConnectionManager;
import com.senkoje.persistence.sqlite.SqliteTransactionExecutor;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Triển khai SQLite cho kho lưu trữ thư mục bộ thẻ và bảng liên kết nhiều-nhiều deck_folders
 * sử dụng PreparedStatement có tham số hóa và giao dịch tường minh.
 */
public class SqliteFolderRepository implements FolderRepository {

    private final SqliteTransactionExecutor transactionExecutor;

    /**
     * Khởi tạo kho lưu trữ thư mục sử dụng trình quản lý kết nối SQLite dùng chung.
     *
     * @param connectionManager trình quản lý kết nối SQLite
     */
    public SqliteFolderRepository(SqliteConnectionManager connectionManager) {
        this.transactionExecutor = new SqliteTransactionExecutor(connectionManager);
    }

    @Override
    public Folder create(Folder folder) {
        Objects.requireNonNull(folder, "folder must not be null");
        String sql = """
                INSERT INTO folders (name, description, target_language, sort_order, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """;
        return transactionExecutor.executeInTransaction("create folder", connection -> {
            try (PreparedStatement ps = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
                ps.setString(1, folder.name());
                setNullableString(ps, 2, folder.description());
                ps.setString(3, folder.targetLanguageCode());
                ps.setInt(4, folder.sortOrder());
                ps.setString(5, folder.createdAt().toString());
                ps.setString(6, folder.updatedAt().toString());
                ps.executeUpdate();
                try (ResultSet keys = ps.getGeneratedKeys()) {
                    if (!keys.next()) {
                        throw new SQLException("Failed to retrieve generated folder id");
                    }
                    long generatedId = keys.getLong(1);
                    return new Folder(
                            generatedId,
                            folder.name(),
                            folder.description(),
                            folder.targetLanguage(),
                            folder.sortOrder(),
                            folder.createdAt(),
                            folder.updatedAt()
                    );
                }
            }
        });
    }

    @Override
    public Optional<Folder> findById(long folderId) {
        String sql = """
                SELECT id, name, description, target_language, sort_order, created_at, updated_at
                FROM folders
                WHERE id = ?
                """;
        return transactionExecutor.executeRead("find folder by id", connection -> {
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setLong(1, folderId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        return Optional.of(mapFolder(rs));
                    }
                    return Optional.empty();
                }
            }
        });
    }

    @Override
    public Folder update(Folder folder) {
        Objects.requireNonNull(folder, "folder must not be null");
        if (folder.id() == null) {
            throw new IllegalArgumentException("Folder id must not be null for update");
        }
        String sql = """
                UPDATE folders
                SET name = ?, description = ?, target_language = ?, sort_order = ?, updated_at = ?
                WHERE id = ?
                """;
        return transactionExecutor.executeInTransaction("update folder", connection -> {
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setString(1, folder.name());
                setNullableString(ps, 2, folder.description());
                ps.setString(3, folder.targetLanguageCode());
                ps.setInt(4, folder.sortOrder());
                ps.setString(5, folder.updatedAt().toString());
                ps.setLong(6, folder.id());
                int updated = ps.executeUpdate();
                if (updated == 0) {
                    throw new PersistenceException("Folder not found for update: " + folder.id());
                }
            }
            return folder;
        });
    }

    @Override
    public boolean deleteById(long folderId) {
        String sql = "DELETE FROM folders WHERE id = ?";
        return transactionExecutor.executeInTransaction("delete folder", connection -> {
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setLong(1, folderId);
                return ps.executeUpdate() > 0;
            }
        });
    }

    @Override
    public List<Folder> listAll() {
        String sql = """
                SELECT id, name, description, target_language, sort_order, created_at, updated_at
                FROM folders
                ORDER BY sort_order ASC, id ASC
                """;
        return transactionExecutor.executeRead("list all folders", connection -> {
            List<Folder> results = new ArrayList<>();
            try (PreparedStatement ps = connection.prepareStatement(sql);
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    results.add(mapFolder(rs));
                }
            }
            return results;
        });
    }

    @Override
    public List<Folder> listByLanguage(TargetLanguage language) {
        if (language == null) {
            return listAll();
        }
        String sql = """
                SELECT id, name, description, target_language, sort_order, created_at, updated_at
                FROM folders
                WHERE target_language = ? OR target_language = 'ALL'
                ORDER BY sort_order ASC, id ASC
                """;
        return transactionExecutor.executeRead("list folders by language", connection -> {
            List<Folder> results = new ArrayList<>();
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setString(1, language.name());
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        results.add(mapFolder(rs));
                    }
                }
            }
            return results;
        });
    }

    @Override
    public void addDeckToFolder(long folderId, long deckId, Instant addedAt) {
        Objects.requireNonNull(addedAt, "addedAt must not be null");
        // Dùng ON CONFLICT DO NOTHING thay vì INSERT OR IGNORE để vẫn bảo vệ ràng buộc khóa ngoại
        String sql = """
                INSERT INTO deck_folders (folder_id, deck_id, sort_order, added_at)
                VALUES (?, ?, 0, ?)
                ON CONFLICT(folder_id, deck_id) DO NOTHING
                """;
        transactionExecutor.executeInTransaction("add deck to folder", connection -> {
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setLong(1, folderId);
                ps.setLong(2, deckId);
                ps.setString(3, addedAt.toString());
                ps.executeUpdate();
            }
            return null;
        });
    }

    @Override
    public boolean removeDeckFromFolder(long folderId, long deckId) {
        String sql = "DELETE FROM deck_folders WHERE folder_id = ? AND deck_id = ?";
        return transactionExecutor.executeInTransaction("remove deck from folder", connection -> {
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setLong(1, folderId);
                ps.setLong(2, deckId);
                return ps.executeUpdate() > 0;
            }
        });
    }

    @Override
    public void setDeckFolders(long deckId, List<Long> folderIds, Instant addedAt) {
        Objects.requireNonNull(addedAt, "addedAt must not be null");
        Set<Long> desiredFolderIds = new LinkedHashSet<>();
        if (folderIds != null) {
            for (Long folderId : folderIds) {
                Objects.requireNonNull(folderId, "folderId in folderIds must not be null");
                desiredFolderIds.add(folderId);
            }
        }

        String selectExistingSql = "SELECT folder_id FROM deck_folders WHERE deck_id = ?";
        String deleteMembershipSql = "DELETE FROM deck_folders WHERE folder_id = ? AND deck_id = ?";
        String insertMembershipSql = """
                INSERT INTO deck_folders (folder_id, deck_id, sort_order, added_at)
                VALUES (?, ?, 0, ?)
                ON CONFLICT(folder_id, deck_id) DO NOTHING
                """;

        transactionExecutor.executeInTransaction("set deck folders", connection -> {
            Set<Long> existingFolderIds = new LinkedHashSet<>();
            try (PreparedStatement ps = connection.prepareStatement(selectExistingSql)) {
                ps.setLong(1, deckId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        existingFolderIds.add(rs.getLong("folder_id"));
                    }
                }
            }

            // Gỡ bỏ các thư mục không còn được chọn bằng lệnh lô an toàn
            List<Long> toRemove = new ArrayList<>();
            for (Long existingId : existingFolderIds) {
                if (!desiredFolderIds.contains(existingId)) {
                    toRemove.add(existingId);
                }
            }
            if (!toRemove.isEmpty()) {
                try (PreparedStatement ps = connection.prepareStatement(deleteMembershipSql)) {
                    for (Long folderId : toRemove) {
                        ps.setLong(1, folderId);
                        ps.setLong(2, deckId);
                        ps.addBatch();
                    }
                    ps.executeBatch();
                }
            }

            // Thêm các liên kết thư mục mới trong khi giữ nguyên thời điểm added_at của liên kết cũ
            List<Long> toAdd = new ArrayList<>();
            for (Long desiredId : desiredFolderIds) {
                if (!existingFolderIds.contains(desiredId)) {
                    toAdd.add(desiredId);
                }
            }
            if (!toAdd.isEmpty()) {
                try (PreparedStatement ps = connection.prepareStatement(insertMembershipSql)) {
                    for (Long folderId : toAdd) {
                        ps.setLong(1, folderId);
                        ps.setLong(2, deckId);
                        ps.setString(3, addedAt.toString());
                        ps.addBatch();
                    }
                    ps.executeBatch();
                }
            }
            return null;
        });
    }

    @Override
    public List<Long> findDeckIdsByFolderId(long folderId) {
        return findDeckIdsByFolderId(folderId, null);
    }

    @Override
    public List<Long> findDeckIdsByFolderId(long folderId, TargetLanguage languageFilter) {
        String sql = languageFilter == null
                ? """
                SELECT df.deck_id
                FROM deck_folders df
                INNER JOIN decks d ON d.id = df.deck_id
                WHERE df.folder_id = ?
                ORDER BY df.sort_order ASC, d.id ASC
                """
                : """
                SELECT df.deck_id
                FROM deck_folders df
                INNER JOIN decks d ON d.id = df.deck_id
                WHERE df.folder_id = ?
                  AND d.target_language = ?
                ORDER BY df.sort_order ASC, d.id ASC
                """;
        return transactionExecutor.executeRead("find deck ids by folder id", connection -> {
            List<Long> results = new ArrayList<>();
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setLong(1, folderId);
                if (languageFilter != null) {
                    ps.setString(2, languageFilter.name());
                }
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        results.add(rs.getLong("deck_id"));
                    }
                }
            }
            return results;
        });
    }

    @Override
    public List<Long> findFolderIdsByDeckId(long deckId) {
        String sql = """
                SELECT df.folder_id
                FROM deck_folders df
                INNER JOIN folders f ON f.id = df.folder_id
                WHERE df.deck_id = ?
                ORDER BY f.sort_order ASC, f.id ASC
                """;
        return transactionExecutor.executeRead("find folder ids by deck id", connection -> {
            List<Long> results = new ArrayList<>();
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setLong(1, deckId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        results.add(rs.getLong("folder_id"));
                    }
                }
            }
            return results;
        });
    }

    @Override
    public List<Long> findUncategorizedDeckIds(TargetLanguage languageFilter) {
        String sql = languageFilter == null
                ? """
                SELECT d.id
                FROM decks d
                WHERE NOT EXISTS (
                    SELECT 1 FROM deck_folders df WHERE df.deck_id = d.id
                )
                ORDER BY d.id ASC
                """
                : """
                SELECT d.id
                FROM decks d
                WHERE d.target_language = ?
                  AND NOT EXISTS (
                      SELECT 1 FROM deck_folders df WHERE df.deck_id = d.id
                  )
                ORDER BY d.id ASC
                """;
        return transactionExecutor.executeRead("find uncategorized deck ids", connection -> {
            List<Long> results = new ArrayList<>();
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                if (languageFilter != null) {
                    ps.setString(1, languageFilter.name());
                }
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        results.add(rs.getLong("id"));
                    }
                }
            }
            return results;
        });
    }

    @Override
    public Map<Long, Integer> countDecksByFolderId(TargetLanguage languageFilter) {
        // Đặt điều kiện ngôn ngữ bộ thẻ trong mệnh đề ON để vẫn giữ các thư mục trống có số đếm bằng 0
        String sql = languageFilter == null
                ? """
                SELECT f.id AS folder_id, COUNT(d.id) AS deck_count
                FROM folders f
                LEFT JOIN deck_folders df ON df.folder_id = f.id
                LEFT JOIN decks d ON d.id = df.deck_id
                GROUP BY f.id
                ORDER BY f.sort_order ASC, f.id ASC
                """
                : """
                SELECT f.id AS folder_id, COUNT(d.id) AS deck_count
                FROM folders f
                LEFT JOIN deck_folders df ON df.folder_id = f.id
                LEFT JOIN decks d ON d.id = df.deck_id AND d.target_language = ?
                WHERE f.target_language = 'ALL' OR f.target_language = ?
                GROUP BY f.id
                ORDER BY f.sort_order ASC, f.id ASC
                """;
        return transactionExecutor.executeRead("count decks by folder id", connection -> {
            Map<Long, Integer> counts = new LinkedHashMap<>();
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                if (languageFilter != null) {
                    ps.setString(1, languageFilter.name());
                    ps.setString(2, languageFilter.name());
                }
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        counts.put(rs.getLong("folder_id"), rs.getInt("deck_count"));
                    }
                }
            }
            return counts;
        });
    }

    private Folder mapFolder(ResultSet rs) throws SQLException {
        return new Folder(
                rs.getLong("id"),
                rs.getString("name"),
                rs.getString("description"),
                Folder.parseTargetLanguageCode(rs.getString("target_language")),
                rs.getInt("sort_order"),
                Instant.parse(rs.getString("created_at")),
                Instant.parse(rs.getString("updated_at"))
        );
    }

    private void setNullableString(PreparedStatement ps, int index, String value) throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.VARCHAR);
        } else {
            ps.setString(index, value);
        }
    }
}
