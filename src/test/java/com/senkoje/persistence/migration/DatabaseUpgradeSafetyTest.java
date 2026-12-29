package com.senkoje.persistence.migration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.persistence.sqlite.SqliteConnectionManager;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Kiểm thử cơ chế nâng cấp cơ sở dữ liệu an toàn của DatabaseMigrator:
 * cài đặt mới, nâng cấp từ phiên bản lược đồ cũ (V1 lên V8) và hoàn tác khi di trú hoặc kiểm tra toàn vẹn thất bại.
 */
class DatabaseUpgradeSafetyTest {

    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-12-12T05:30:00Z"), ZoneOffset.UTC);

    @TempDir
    Path tempDir;

    @Test
    void freshInstallMigratesWithoutSafetyBackup() throws Exception {
        Path dbPath = tempDir.resolve("senkoje.db");
        SqliteConnectionManager connectionManager = new SqliteConnectionManager(dbPath);
        DatabaseMigrator migrator = new DatabaseMigrator(
                connectionManager,
                DatabaseMigrator.DEFAULT_MIGRATION_LOCATION,
                FIXED_CLOCK
        );

        UpgradeSafetyResult result = migrator.migrateSafely();

        assertFalse(result.existingDatabaseDetected());
        assertNull(result.safetyBackupPath());
        assertEquals(16, result.migrationsExecuted());
        assertEquals("16", result.targetSchemaVersion());
        assertTrue(result.integrityVerified());
        assertTrue(Files.exists(dbPath));
    }

    @Test
    void existingUpToDateDatabaseSkipsRedundantSafetyBackupAndVerifiesIntegrity() throws Exception {
        Path dbPath = tempDir.resolve("senkoje.db");
        SqliteConnectionManager connectionManager = new SqliteConnectionManager(dbPath);
        DatabaseMigrator migrator = new DatabaseMigrator(
                connectionManager,
                DatabaseMigrator.DEFAULT_MIGRATION_LOCATION,
                FIXED_CLOCK
        );

        migrator.migrateSafely();
        UpgradeSafetyResult secondRun = migrator.migrateSafely();

        assertTrue(secondRun.existingDatabaseDetected());
        assertNull(secondRun.safetyBackupPath());
        assertEquals(0, secondRun.migrationsExecuted());
        assertTrue(secondRun.integrityVerified());
    }

    @Test
    void upgradeFromV1ToLatestCreatesSafetyBackupAndPreservesData() throws Exception {
        Path dbPath = tempDir.resolve("senkoje.db");
        SqliteConnectionManager connectionManager = new SqliteConnectionManager(dbPath);

        // Khởi tạo cơ sở dữ liệu cũ chỉ ở phiên bản lược đồ V1 và chèn dữ liệu người dùng
        Flyway.configure()
                .dataSource(connectionManager.getJdbcUrl(), null, null)
                .locations(DatabaseMigrator.DEFAULT_MIGRATION_LOCATION)
                .target("1")
                .load()
                .migrate();
        insertSampleV1DeckAndCard(connectionManager, "Legacy N5 Deck", "日本", "Japan");

        DatabaseMigrator migrator = new DatabaseMigrator(
                connectionManager,
                DatabaseMigrator.DEFAULT_MIGRATION_LOCATION,
                FIXED_CLOCK
        );

        UpgradeSafetyResult result = migrator.migrateSafely();

        assertTrue(result.existingDatabaseDetected());
        assertNotNull(result.safetyBackupPath());
        assertTrue(Files.exists(result.safetyBackupPath()));
        assertTrue(result.safetyBackupPath().getFileName().toString().startsWith("senkoje-pre-upgrade-20261212-053000-000"));
        assertEquals(15, result.migrationsExecuted());
        assertEquals("16", result.targetSchemaVersion());
        assertTrue(result.integrityVerified());

        // Dữ liệu V1 vẫn nguyên vẹn sau khi nâng cấp lên V16 và các bảng mới từ V7 đến V16 đã tồn tại
        assertEquals(1, countRows(connectionManager, "decks"));
        assertEquals(1, countRows(connectionManager, "cards"));
        assertEquals(0, countRows(connectionManager, "dictionary_entries"));
        assertEquals(0, countRows(connectionManager, "installed_curriculum_packs"));
        assertEquals(0, countRows(connectionManager, "dictionary_online_cache"));
        assertEquals(0, countRows(connectionManager, "radical_progress"));
        assertEquals(0, countRows(connectionManager, "practice_sessions"));
        assertEquals(0, countRows(connectionManager, "card_learn_progress"));
        assertEquals(0, countRows(connectionManager, "folders"));
        assertEquals(0, countRows(connectionManager, "deck_folders"));
        assertEquals(0, countRows(connectionManager, "fsrs_parameter_sets"));
        assertEquals("0", querySingleString(connectionManager, "SELECT starred FROM cards LIMIT 1"));
        assertEquals("Legacy N5 Deck", querySingleString(connectionManager, "SELECT title FROM decks LIMIT 1"));
        assertEquals("日本", querySingleString(connectionManager, "SELECT term FROM cards LIMIT 1"));

        // Bản sao lưu an toàn vượt qua PRAGMA integrity_check
        DatabaseMigrator.verifyIntegrityPragma(result.safetyBackupPath());
    }

    @Test
    void simulatedMigrationFailurePreservesOriginalDatabaseAndSafetyBackup() throws Exception {
        Path dbPath = tempDir.resolve("senkoje.db");
        SqliteConnectionManager connectionManager = new SqliteConnectionManager(dbPath);

        // Chuẩn bị thư mục kịch bản di trú gồm V1..V5 hợp lệ và một V6 lỗi cố ý
        Path migrationDir = tempDir.resolve("migrations-with-failure");
        Files.createDirectories(migrationDir);
        copyAllDefaultMigrations(migrationDir);

        // Chạy V1..V5 trước để tạo cơ sở dữ liệu hiện có kèm dữ liệu học tập
        DatabaseMigrator initialMigrator = new DatabaseMigrator(
                connectionManager,
                "filesystem:" + migrationDir.toAbsolutePath(),
                FIXED_CLOCK
        );
        initialMigrator.migrateSafely();
        insertSampleV1DeckAndCard(connectionManager, "Protected Deck", "猫", "Cat");

        // Thêm bản di trú V17 hỏng cú pháp để mô phỏng lỗi nâng cấp
        Files.writeString(
                migrationDir.resolve("V17__broken_upgrade.sql"),
                "ALTER TABLE decks ADD COLUMN temp_col TEXT;\nTHIS IS INVALID SQL SYNTAX FOR TESTING;\n",
                StandardCharsets.UTF_8
        );

        DatabaseMigrator failingMigrator = new DatabaseMigrator(
                connectionManager,
                "filesystem:" + migrationDir.toAbsolutePath(),
                FIXED_CLOCK
        );

        DatabaseUpgradeException thrown = assertThrows(
                DatabaseUpgradeException.class,
                failingMigrator::migrateSafely
        );

        assertEquals(dbPath.toAbsolutePath().normalize(), thrown.getDatabasePath());
        assertNotNull(thrown.getSafetyBackupPath());
        assertTrue(Files.exists(thrown.getSafetyBackupPath()));
        assertTrue(thrown.isOriginalDatabaseRestored());

        // Cơ sở dữ liệu gốc sau hoàn tác vẫn toàn vẹn và còn nguyên dữ liệu học tập
        DatabaseMigrator.verifyIntegrityPragma(dbPath);
        assertEquals(1, countRows(connectionManager, "decks"));
        assertEquals("Protected Deck", querySingleString(connectionManager, "SELECT title FROM decks LIMIT 1"));
        assertEquals("猫", querySingleString(connectionManager, "SELECT term FROM cards LIMIT 1"));
        // Cột lỗi từ V17 không tồn tại sau khi hoàn tác
        assertEquals("16", querySingleString(
                connectionManager,
                "SELECT version FROM flyway_schema_history WHERE success = 1 ORDER BY installed_rank DESC LIMIT 1"
        ));
    }

    @Test
    void upgradeFromV10ToV11PreservesExistingKanjiCacheRowsWithDefaultedMetadataColumns() throws Exception {
        Path dbPath = tempDir.resolve("senkoje-v10-cache.db");
        SqliteConnectionManager connectionManager = new SqliteConnectionManager(dbPath);

        // Khởi tạo cơ sở dữ liệu ở phiên bản V10 và chèn sẵn một bản ghi kanji_cache theo lược đồ cũ (V6)
        Flyway.configure()
                .dataSource(connectionManager.getJdbcUrl(), null, null)
                .locations(DatabaseMigrator.DEFAULT_MIGRATION_LOCATION)
                .target("10")
                .load()
                .migrate();
        try (Connection connection = connectionManager.openConnection();
             Statement statement = connection.createStatement()) {
            statement.execute("""
                    INSERT INTO kanji_cache (
                        kanji_char, strokes, jlpt_level, grade,
                        radicals_json, onyomi_json, kunyomi_json, meanings_json,
                        source, fetched_at
                    )
                    VALUES (
                        '鞄', 14, NULL, NULL,
                        '["Leather","Wrap"]', '["ハク"]', '["かばん"]', '["suitcase"]',
                        'ONLINE_CACHE', '2026-12-01T00:00:00Z'
                    )
                    """);
        }

        DatabaseMigrator migrator = new DatabaseMigrator(
                connectionManager,
                DatabaseMigrator.DEFAULT_MIGRATION_LOCATION,
                FIXED_CLOCK
        );
        UpgradeSafetyResult result = migrator.migrateSafely();

        assertTrue(result.existingDatabaseDetected());
        assertNotNull(result.safetyBackupPath());
        assertEquals(6, result.migrationsExecuted());
        assertEquals("16", result.targetSchemaVersion());
        assertTrue(result.integrityVerified());

        // Xác minh bản ghi kanji_cache cũ còn nguyên vẹn và các cột mới có giá trị mặc định hợp lệ
        assertEquals(1, countRows(connectionManager, "kanji_cache"));
        try (Connection connection = connectionManager.openConnection();
             PreparedStatement ps = connection.prepareStatement(
                     "SELECT strokes, meanings_json, main_radical_number, components_json, "
                             + "han_viet_json, radicals_vi_json, meanings_vi_json, stroke_paths_json "
                             + "FROM kanji_cache WHERE kanji_char = '鞄'");
             ResultSet rs = ps.executeQuery()) {
            assertTrue(rs.next());
            assertEquals(14, rs.getInt("strokes"));
            assertEquals("[\"suitcase\"]", rs.getString("meanings_json"));
            assertNull(rs.getObject("main_radical_number"));
            assertEquals("[]", rs.getString("components_json"));
            assertEquals("[]", rs.getString("han_viet_json"));
            assertEquals("[]", rs.getString("radicals_vi_json"));
            assertEquals("[]", rs.getString("meanings_vi_json"));
            assertEquals("[]", rs.getString("stroke_paths_json"));
        }
    }

    @Test
    void simulatedIntegrityCheckFailureRollsBackToPreUpgradeDatabase() throws Exception {
        Path dbPath = tempDir.resolve("senkoje.db");
        SqliteConnectionManager connectionManager = new SqliteConnectionManager(dbPath);

        Flyway.configure()
                .dataSource(connectionManager.getJdbcUrl(), null, null)
                .locations(DatabaseMigrator.DEFAULT_MIGRATION_LOCATION)
                .target("1")
                .load()
                .migrate();
        insertSampleV1DeckAndCard(connectionManager, "Pre-Upgrade V1 Deck", "水", "Water");

        DatabaseMigrator failingIntegrityMigrator = new DatabaseMigrator(
                connectionManager,
                DatabaseMigrator.DEFAULT_MIGRATION_LOCATION,
                FIXED_CLOCK,
                path -> {
                    throw new SQLException("Simulated PRAGMA integrity_check corruption");
                }
        );

        DatabaseUpgradeException thrown = assertThrows(
                DatabaseUpgradeException.class,
                failingIntegrityMigrator::migrateSafely
        );

        assertTrue(thrown.isOriginalDatabaseRestored());
        assertNotNull(thrown.getSafetyBackupPath());
        assertTrue(Files.exists(thrown.getSafetyBackupPath()));

        // Kiểm tra cơ sở dữ liệu đã hoàn tác đúng về phiên bản V1 gốc
        DatabaseMigrator.verifyIntegrityPragma(dbPath);
        assertEquals("1", querySingleString(
                connectionManager,
                "SELECT version FROM flyway_schema_history WHERE success = 1 ORDER BY installed_rank DESC LIMIT 1"
        ));
        assertEquals("Pre-Upgrade V1 Deck", querySingleString(connectionManager, "SELECT title FROM decks LIMIT 1"));
    }

    @Test
    void upgradeFromV13ToV14RebuildsPracticeSessionsPreservingExistingRowsAndIndexes() throws Exception {
        Path dbPath = tempDir.resolve("senkoje-v13-to-v14.db");
        SqliteConnectionManager connectionManager = new SqliteConnectionManager(dbPath);

        // Khởi tạo cơ sở dữ liệu ở phiên bản V13 và chèn sẵn dữ liệu practice_sessions đa chế độ (kể cả deck_id NULL)
        Flyway.configure()
                .dataSource(connectionManager.getJdbcUrl(), null, null)
                .locations(DatabaseMigrator.DEFAULT_MIGRATION_LOCATION)
                .target("13")
                .load()
                .migrate();
        try (Connection connection = connectionManager.openConnection();
             Statement statement = connection.createStatement()) {
            statement.execute("""
                    INSERT INTO decks (id, title, target_language, definition_language, level, created_at, updated_at)
                    VALUES (1, 'N5 Core', 'JA', 'vi', 'N5', '2026-12-01T00:00:00Z', '2026-12-01T00:00:00Z'),
                           (2, 'EN Core', 'EN', 'vi', 'B1', '2026-12-01T00:00:00Z', '2026-12-01T00:00:00Z')
                    """);
            statement.execute("""
                    INSERT INTO practice_sessions (
                        id, deck_id, target_language, study_mode, card_scope, prompt_direction,
                        total_items, correct_items, score_percent, duration_ms, started_at, completed_at
                    ) VALUES
                        (10, NULL, 'JA', 'FREE_FLASHCARD', 'ALL_ACTIVE', 'TERM_TO_MEANING',
                         12, 10, 83.3, 45000, '2026-12-10T08:00:00Z', '2026-12-10T08:00:45Z'),
                        (20, 1, 'JA', 'LEARN', 'UNMASTERED_ONLY', 'TERM_TO_READING',
                         7, 6, 85.7, 90000, '2026-12-11T09:00:00Z', '2026-12-11T09:01:30Z'),
                        (30, 2, 'EN', 'MATCH', 'STARRED_ONLY', 'MEANING_TO_TERM',
                         6, 6, 100.0, 14200, '2026-12-12T04:00:00Z', '2026-12-12T04:00:14Z')
                    """);
        }

        DatabaseMigrator migrator = new DatabaseMigrator(
                connectionManager,
                DatabaseMigrator.DEFAULT_MIGRATION_LOCATION,
                FIXED_CLOCK
        );
        UpgradeSafetyResult result = migrator.migrateSafely();

        assertTrue(result.existingDatabaseDetected());
        assertNotNull(result.safetyBackupPath());
        assertTrue(Files.exists(result.safetyBackupPath()));
        assertEquals(3, result.migrationsExecuted());
        assertEquals("16", result.targetSchemaVersion());
        assertTrue(result.integrityVerified());

        // Toàn bộ 3 bản ghi V13 được bảo toàn nguyên vẹn từng cột, bảng tạm đã được đổi tên sạch
        assertEquals(3, countRows(connectionManager, "practice_sessions"));
        assertEquals("0", querySingleString(
                connectionManager,
                "SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name = 'practice_sessions_new'"
        ));

        try (Connection connection = connectionManager.openConnection();
             Statement statement = connection.createStatement()) {
            try (ResultSet rs = statement.executeQuery(
                    "SELECT id, deck_id, target_language, study_mode, card_scope, prompt_direction, "
                            + "total_items, correct_items, score_percent, duration_ms, started_at, completed_at "
                            + "FROM practice_sessions ORDER BY id ASC")) {
                assertTrue(rs.next());
                assertEquals(10L, rs.getLong("id"));
                assertNull(rs.getObject("deck_id"));
                assertEquals("JA", rs.getString("target_language"));
                assertEquals("FREE_FLASHCARD", rs.getString("study_mode"));
                assertEquals("ALL_ACTIVE", rs.getString("card_scope"));
                assertEquals("TERM_TO_MEANING", rs.getString("prompt_direction"));
                assertEquals(12, rs.getInt("total_items"));
                assertEquals(10, rs.getInt("correct_items"));
                assertEquals(83.3, rs.getDouble("score_percent"), 0.001);
                assertEquals(45000L, rs.getLong("duration_ms"));
                assertEquals("2026-12-10T08:00:00Z", rs.getString("started_at"));
                assertEquals("2026-12-10T08:00:45Z", rs.getString("completed_at"));

                assertTrue(rs.next());
                assertEquals(20L, rs.getLong("id"));
                assertEquals(1L, rs.getLong("deck_id"));
                assertEquals("LEARN", rs.getString("study_mode"));
                assertEquals("TERM_TO_READING", rs.getString("prompt_direction"));

                assertTrue(rs.next());
                assertEquals(30L, rs.getLong("id"));
                assertEquals(2L, rs.getLong("deck_id"));
                assertEquals("MATCH", rs.getString("study_mode"));
                assertEquals(14200L, rs.getLong("duration_ms"));

                assertFalse(rs.next());
            }

            // Xác minh đầy đủ 3 chỉ mục gốc tồn tại sau khi tái tạo bảng
            assertEquals("3", querySingleString(
                    connectionManager,
                    "SELECT COUNT(*) FROM sqlite_master WHERE type = 'index' AND tbl_name = 'practice_sessions' "
                            + "AND name IN ('idx_practice_sessions_lang_completed', "
                            + "'idx_practice_sessions_deck_mode', 'idx_practice_sessions_match_best')"
            ));

            // Xác minh bảng sau nâng cấp chấp nhận các chế độ và chiều gợi ý mới đồng thời giữ ràng buộc chặt
            statement.execute("""
                    INSERT INTO practice_sessions (
                        deck_id, target_language, study_mode, card_scope, prompt_direction,
                        total_items, correct_items, score_percent, duration_ms, started_at, completed_at
                    ) VALUES
                        (1, 'JA', 'CONJUGATION', 'ALL_ACTIVE', 'DICTIONARY_TO_FORM',
                         10, 8, 80.0, 55000, '2026-12-12T05:00:00Z', '2026-12-12T05:00:55Z'),
                        (1, 'JA', 'LISTENING', 'ALL_ACTIVE', 'AUDIO_TO_SENTENCE',
                         5, 4, 80.0, 72000, '2026-12-12T05:10:00Z', '2026-12-12T05:11:12Z'),
                        (2, 'EN', 'LISTENING', 'ALL_ACTIVE', 'AUDIO_TO_MEANING',
                         6, 6, 100.0, 41000, '2026-12-12T05:20:00Z', '2026-12-12T05:20:41Z')
                    """);
            assertEquals(6, countRows(connectionManager, "practice_sessions"));
            assertTrue(Long.parseLong(querySingleString(
                    connectionManager,
                    "SELECT MIN(id) FROM practice_sessions WHERE study_mode IN ('CONJUGATION', 'LISTENING')"
            )) > 30L);

            assertThrows(SQLException.class, () -> statement.execute("""
                    INSERT INTO practice_sessions (
                        deck_id, target_language, study_mode, card_scope, prompt_direction,
                        total_items, correct_items, score_percent, duration_ms, started_at, completed_at
                    ) VALUES (
                        1, 'JA', 'UNSUPPORTED', 'ALL_ACTIVE', 'DICTIONARY_TO_FORM',
                        5, 5, 100.0, 1000, '2026-12-12T05:30:00Z', '2026-12-12T05:30:01Z'
                    )
                    """));
        }
    }

    @Test
    void upgradeFromV14ToV15PreservesRowsAppliesLeechDefaultsIndexAndCheckConstraints() throws Exception {
        Path dbPath = tempDir.resolve("senkoje-v14-to-v15.db");
        SqliteConnectionManager connectionManager = new SqliteConnectionManager(dbPath);

        // Khởi tạo cơ sở dữ liệu ở phiên bản V14 và chèn sẵn bộ thẻ, cấu hình cùng thẻ học tập
        Flyway.configure()
                .dataSource(connectionManager.getJdbcUrl(), null, null)
                .locations(DatabaseMigrator.DEFAULT_MIGRATION_LOCATION)
                .target("14")
                .load()
                .migrate();
        try (Connection connection = connectionManager.openConnection();
             Statement statement = connection.createStatement()) {
            statement.execute("""
                    INSERT INTO decks (id, title, target_language, definition_language, level, created_at, updated_at)
                    VALUES (1, 'N4 Deck', 'JA', 'vi', 'N4', '2026-12-01T00:00:00Z', '2026-12-01T00:00:00Z')
                    """);
            statement.execute("""
                    INSERT INTO deck_settings (deck_id, desired_retention, maximum_interval, new_cards_per_day,
                                               maximum_reviews_per_day, learning_steps, relearning_steps, enable_fuzzing)
                    VALUES (1, 0.88, 3650, 15, 150, '1m,10m', '10m', 1)
                    """);
            statement.execute("""
                    INSERT INTO cards (id, deck_id, card_type, term, reading, meaning, suspended, starred, created_at, updated_at)
                    VALUES (10, 1, 'VOCABULARY', '勉強', 'べんきょう', 'học tập', 0, 1,
                            '2026-12-01T00:00:00Z', '2026-12-01T00:00:00Z')
                    """);
        }

        DatabaseMigrator migrator = new DatabaseMigrator(
                connectionManager,
                DatabaseMigrator.DEFAULT_MIGRATION_LOCATION,
                FIXED_CLOCK
        );
        UpgradeSafetyResult result = migrator.migrateSafely();

        assertTrue(result.existingDatabaseDetected());
        assertNotNull(result.safetyBackupPath());
        assertTrue(Files.exists(result.safetyBackupPath()));
        assertEquals(2, result.migrationsExecuted());
        assertEquals("16", result.targetSchemaVersion());
        assertTrue(result.integrityVerified());

        try (Connection connection = connectionManager.openConnection();
             Statement statement = connection.createStatement()) {
            // Dữ liệu deck_settings hiện có được giữ nguyên kèm giá trị mặc định (8, TAG_ONLY)
            try (ResultSet rs = statement.executeQuery(
                    "SELECT desired_retention, leech_threshold, leech_action FROM deck_settings WHERE deck_id = 1")) {
                assertTrue(rs.next());
                assertEquals(0.88, rs.getDouble("desired_retention"), 0.0001);
                assertEquals(8, rs.getInt("leech_threshold"));
                assertEquals("TAG_ONLY", rs.getString("leech_action"));
            }

            // Dữ liệu cards hiện có được giữ nguyên với leech_flagged_at = NULL
            try (ResultSet rs = statement.executeQuery(
                    "SELECT term, starred, leech_flagged_at FROM cards WHERE id = 10")) {
                assertTrue(rs.next());
                assertEquals("勉強", rs.getString("term"));
                assertEquals(1, rs.getInt("starred"));
                assertNull(rs.getString("leech_flagged_at"));
            }

            // Chỉ mục idx_cards_deck_leech tồn tại sau nâng cấp
            assertEquals("1", querySingleString(
                    connectionManager,
                    "SELECT COUNT(*) FROM sqlite_master WHERE type = 'index' AND name = 'idx_cards_deck_leech'"
            ));

            // Ràng buộc CHECK từ chối ngưỡng ngoài [0, 99] và hành động không hợp lệ
            assertThrows(SQLException.class, () -> statement.execute(
                    "UPDATE deck_settings SET leech_threshold = -1 WHERE deck_id = 1"));
            assertThrows(SQLException.class, () -> statement.execute(
                    "UPDATE deck_settings SET leech_threshold = 100 WHERE deck_id = 1"));
            assertThrows(SQLException.class, () -> statement.execute(
                    "UPDATE deck_settings SET leech_action = 'DELETE' WHERE deck_id = 1"));
        }
    }

    @Test
    void upgradeFromV15ToV16PreservesExistingDataAndCreatesFsrsParameterSetsTable() throws Exception {
        Path dbPath = tempDir.resolve("senkoje-v15-to-v16.db");
        SqliteConnectionManager connectionManager = new SqliteConnectionManager(dbPath);

        // Khởi tạo cơ sở dữ liệu ở phiên bản V15 và gieo sẵn dữ liệu ôn tập hiện có
        Flyway.configure()
                .dataSource(connectionManager.getJdbcUrl(), null, null)
                .locations(DatabaseMigrator.DEFAULT_MIGRATION_LOCATION)
                .target("15")
                .load()
                .migrate();
        try (Connection connection = connectionManager.openConnection();
             Statement statement = connection.createStatement()) {
            statement.execute("""
                    INSERT INTO decks (id, title, target_language, definition_language, level, created_at, updated_at)
                    VALUES (1, 'N3 Core', 'JA', 'vi', 'N3', '2026-12-01T00:00:00Z', '2026-12-01T00:00:00Z')
                    """);
            statement.execute("""
                    INSERT INTO cards (id, deck_id, card_type, term, meaning, suspended, created_at, updated_at)
                    VALUES (10, 1, 'VOCABULARY', '習慣', 'thói quen', 0,
                            '2026-12-01T00:00:00Z', '2026-12-01T00:00:00Z')
                    """);
            statement.execute("""
                    INSERT INTO review_logs (card_id, rating, reviewed_at, previous_state, next_state,
                                             previous_stability, next_stability, previous_difficulty, next_difficulty,
                                             elapsed_days, scheduled_days, algorithm_version, parameter_version)
                    VALUES (10, 3, '2026-12-02T00:00:00Z', 'NEW', 'LEARNING',
                            0.0, 2.3, 0.0, 5.0, 0.0, 0.01, 'FSRS-6', 'fsrs-6-default-v1')
                    """);
        }

        DatabaseMigrator migrator = new DatabaseMigrator(
                connectionManager,
                DatabaseMigrator.DEFAULT_MIGRATION_LOCATION,
                FIXED_CLOCK
        );
        UpgradeSafetyResult result = migrator.migrateSafely();

        assertTrue(result.existingDatabaseDetected());
        assertNotNull(result.safetyBackupPath());
        assertTrue(Files.exists(result.safetyBackupPath()));
        assertEquals(1, result.migrationsExecuted());
        assertEquals("16", result.targetSchemaVersion());
        assertTrue(result.integrityVerified());

        // Dữ liệu V15 còn nguyên vẹn và bảng fsrs_parameter_sets cùng chỉ mục duy nhất từng phần hoạt động đúng
        assertEquals(1, countRows(connectionManager, "decks"));
        assertEquals(1, countRows(connectionManager, "cards"));
        assertEquals(1, countRows(connectionManager, "review_logs"));
        assertEquals(0, countRows(connectionManager, "fsrs_parameter_sets"));
        assertEquals("1", querySingleString(
                connectionManager,
                "SELECT COUNT(*) FROM sqlite_master WHERE type = 'index' AND name = 'idx_fsrs_parameter_sets_active'"
        ));
        DatabaseMigrator.verifyIntegrityPragma(result.safetyBackupPath());
    }

    private void copyAllDefaultMigrations(Path targetDir) throws IOException {
        List<String> files = List.of(
                "V1__create_core_schema.sql",
                "V2__add_card_content_tables.sql",
                "V3__add_fsrs_review_history.sql",
                "V4__add_study_sessions.sql",
                "V5__add_application_settings.sql",
                "V6__add_kanji_cache.sql",
                "V7__add_offline_dictionary.sql",
                "V8__add_installed_curriculum_packs.sql",
                "V9__add_dictionary_online_cache.sql",
                "V10__add_radical_progress.sql",
                "V11__expand_kanji_cache_metadata.sql",
                "V12__add_starred_and_practice_tables.sql",
                "V13__add_deck_folders.sql",
                "V14__extend_practice_modes.sql",
                "V15__add_leech_detection.sql",
                "V16__add_fsrs_parameter_sets.sql"
        );
        for (String fileName : files) {
            try (InputStream stream = getClass().getResourceAsStream("/db/migration/" + fileName)) {
                assertNotNull(stream, "Missing migration resource: " + fileName);
                Files.copy(stream, targetDir.resolve(fileName));
            }
        }
    }

    private void insertSampleV1DeckAndCard(
            SqliteConnectionManager connectionManager,
            String deckTitle,
            String cardTerm,
            String cardMeaning
    ) throws SQLException {
        String now = "2026-12-12T05:00:00Z";
        try (Connection connection = connectionManager.openConnection()) {
            long deckId;
            try (PreparedStatement deckStmt = connection.prepareStatement(
                    "INSERT INTO decks (title, target_language, definition_language, level, description, created_at, updated_at) "
                            + "VALUES (?, 'JA', 'en', 'JLPT_N5', 'Sample', ?, ?)",
                    Statement.RETURN_GENERATED_KEYS
            )) {
                deckStmt.setString(1, deckTitle);
                deckStmt.setString(2, now);
                deckStmt.setString(3, now);
                deckStmt.executeUpdate();
                try (ResultSet keys = deckStmt.getGeneratedKeys()) {
                    assertTrue(keys.next());
                    deckId = keys.getLong(1);
                }
            }

            try (PreparedStatement cardStmt = connection.prepareStatement(
                    "INSERT INTO cards (deck_id, card_type, term, reading, meaning, suspended, created_at, updated_at) "
                            + "VALUES (?, 'VOCABULARY', ?, '', ?, 0, ?, ?)"
            )) {
                cardStmt.setLong(1, deckId);
                cardStmt.setString(2, cardTerm);
                cardStmt.setString(3, cardMeaning);
                cardStmt.setString(4, now);
                cardStmt.setString(5, now);
                cardStmt.executeUpdate();
            }
        }
    }

    private int countRows(SqliteConnectionManager connectionManager, String tableName) throws SQLException {
        try (Connection connection = connectionManager.openConnection();
             Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT count(*) FROM " + tableName)) {
            assertTrue(rs.next());
            return rs.getInt(1);
        }
    }

    private String querySingleString(SqliteConnectionManager connectionManager, String sql) throws SQLException {
        try (Connection connection = connectionManager.openConnection();
             Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(sql)) {
            assertTrue(rs.next());
            return rs.getString(1);
        }
    }
}
