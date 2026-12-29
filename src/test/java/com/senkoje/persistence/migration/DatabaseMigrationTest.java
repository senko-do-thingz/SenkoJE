package com.senkoje.persistence.migration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.persistence.sqlite.SqliteConnectionManager;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Kiểm thử việc áp dụng đầy đủ các kịch bản di trú Flyway, chỉ mục, bảng ảo FTS5 và ràng buộc khóa ngoại trên SQLite.
 */
class DatabaseMigrationTest {

    @TempDir
    Path tempDir;

    @Test
    void shouldApplyAllMigrationsAndCreateExpectedTablesAndIndexes() throws SQLException {
        SqliteConnectionManager manager = new SqliteConnectionManager(tempDir.resolve("schema.db"));
        DatabaseMigrator migrator = new DatabaseMigrator(manager);

        MigrateResult result = migrator.migrate();
        assertTrue(result.success);
        assertEquals(16, result.migrationsExecuted);
        assertEquals("16", result.targetSchemaVersion);

        Set<String> tables = new HashSet<>();
        Set<String> indexes = new HashSet<>();
        Set<String> kanjiCacheColumns = new HashSet<>();
        Set<String> cardsColumns = new HashSet<>();
        Set<String> deckSettingsColumns = new HashSet<>();
        try (Connection connection = manager.openConnection();
             Statement statement = connection.createStatement()) {
            try (ResultSet rs = statement.executeQuery(
                    "SELECT name FROM sqlite_master WHERE type = 'table'")) {
                while (rs.next()) {
                    tables.add(rs.getString("name"));
                }
            }
            try (ResultSet rs = statement.executeQuery(
                    "SELECT name FROM sqlite_master WHERE type = 'index'")) {
                while (rs.next()) {
                    indexes.add(rs.getString("name"));
                }
            }
            try (ResultSet rs = statement.executeQuery("PRAGMA table_info(kanji_cache)")) {
                while (rs.next()) {
                    kanjiCacheColumns.add(rs.getString("name"));
                }
            }
            try (ResultSet rs = statement.executeQuery("PRAGMA table_info(cards)")) {
                while (rs.next()) {
                    cardsColumns.add(rs.getString("name"));
                }
            }
            try (ResultSet rs = statement.executeQuery("PRAGMA table_info(deck_settings)")) {
                while (rs.next()) {
                    deckSettingsColumns.add(rs.getString("name"));
                }
            }
        }

        // Xác minh cột starred từ V12 và leech_flagged_at từ V15 đã có trong bảng cards
        assertTrue(cardsColumns.contains("starred"));
        assertTrue(cardsColumns.contains("leech_flagged_at"));
        assertTrue(deckSettingsColumns.containsAll(Set.of("leech_threshold", "leech_action")));

        // Xác minh 6 cột mở rộng của V11 đã có đầy đủ trong bảng kanji_cache
        assertTrue(kanjiCacheColumns.containsAll(Set.of(
                "main_radical_number",
                "components_json",
                "han_viet_json",
                "radicals_vi_json",
                "meanings_vi_json",
                "stroke_paths_json"
        )));

        // Xác minh đầy đủ các bảng dữ liệu theo đặc tả lược đồ (bao gồm kanji_cache từ V6 và từ điển ngoại tuyến từ V7)
        assertTrue(tables.containsAll(Set.of(
                "decks",
                "deck_settings",
                "cards",
                "card_meanings",
                "card_examples",
                "review_states",
                "review_logs",
                "study_sessions",
                "app_settings",
                "kanji_cache",
                "dictionary_metadata",
                "dictionary_entries",
                "radical_progress",
                "dictionary_entries_fts",
                "installed_curriculum_packs",
                "dictionary_online_cache",
                "practice_sessions",
                "card_learn_progress",
                "folders",
                "deck_folders",
                "fsrs_parameter_sets"
        )));

        // Xác minh các chỉ mục cốt lõi cho thẻ, lịch ôn tập FSRS-6, từ điển ngoại tuyến, luyện tập V12 và thư mục V13
        assertTrue(indexes.containsAll(Set.of(
                "idx_cards_deck_id",
                "idx_cards_type",
                "idx_cards_deck_starred",
                "idx_cards_deck_leech",
                "idx_review_due",
                "idx_review_state",
                "idx_review_logs_card_date",
                "idx_review_logs_date",
                "idx_study_sessions_deck_id",
                "idx_review_logs_session_id",
                "idx_dictionary_entries_language_level",
                "idx_dictionary_entries_language_term",
                "idx_dictionary_entries_language_term_nocase",
                "idx_dictionary_entries_language_reading_hiragana",
                "idx_dictionary_entries_language_collapsed_kana",
                "idx_dictionary_entries_language_compact_romaji",
                "idx_installed_curriculum_packs_deck_id",
                "idx_dictionary_online_cache_lang_query",
                "idx_practice_sessions_lang_completed",
                "idx_practice_sessions_deck_mode",
                "idx_practice_sessions_match_best",
                "idx_folders_lang_sort",
                "idx_deck_folders_deck",
                "idx_fsrs_parameter_sets_active",
                "idx_fsrs_parameter_sets_lang_created"
        )));
    }

    @Test
    void shouldEnforceForeignKeysCheckConstraintsAndCascadeBehaviors() throws SQLException {
        SqliteConnectionManager manager = new SqliteConnectionManager(tempDir.resolve("constraints.db"));
        new DatabaseMigrator(manager).migrate();

        try (Connection connection = manager.openConnection();
             Statement statement = connection.createStatement()) {
            // Tạo bộ thẻ, cấu hình, thẻ, nghĩa bổ sung, ví dụ, phiên học, trạng thái và nhật ký ôn tập
            statement.execute("""
                    INSERT INTO decks (id, title, target_language, definition_language, level, description, created_at, updated_at)
                    VALUES (1, 'JLPT N5 Core', 'JA', 'vi', 'N5', 'Basic deck', '2026-01-01T00:00:00Z', '2026-01-01T00:00:00Z')
                    """);
            statement.execute("""
                    INSERT INTO deck_settings (deck_id, desired_retention, maximum_interval, new_cards_per_day,
                                               maximum_reviews_per_day, learning_steps, relearning_steps, enable_fuzzing)
                    VALUES (1, 0.90, 36500, 20, 200, '1m,10m', '10m', 1)
                    """);
            statement.execute("""
                    INSERT INTO cards (id, deck_id, card_type, term, reading, meaning, part_of_speech, level,
                                       extra_data, notes, suspended, created_at, updated_at)
                    VALUES (10, 1, 'VOCABULARY', '食べる', 'たべる', 'ăn', 'verb', 'N5',
                            '{"jlpt":"N5"}', 'Ichidan verb', 0, '2026-01-01T00:00:00Z', '2026-01-01T00:00:00Z')
                    """);
            statement.execute("""
                    INSERT INTO card_meanings (card_id, language_code, meaning, display_order)
                    VALUES (10, 'en', 'to eat', 1)
                    """);
            statement.execute("""
                    INSERT INTO card_examples (card_id, sentence, translation, translation_language, display_order)
                    VALUES (10, 'りんごを食べる。', 'Tôi ăn táo.', 'vi', 0)
                    """);
            statement.execute("""
                    INSERT INTO study_sessions (id, deck_id, started_at, completed_at, cards_reviewed, duration_seconds)
                    VALUES (100, 1, '2026-01-01T01:00:00Z', '2026-01-01T01:10:00Z', 1, 600)
                    """);
            statement.execute("""
                    INSERT INTO review_states (card_id, state, stability, difficulty, step, due_at, last_reviewed_at,
                                               scheduled_days, elapsed_days, repetitions, lapses, updated_at)
                    VALUES (10, 'LEARNING', 1.5, 4.2, 0, '2026-01-01T01:10:00Z', '2026-01-01T01:00:00Z',
                            0.0, 0.0, 1, 0, '2026-01-01T01:00:00Z')
                    """);
            statement.execute("""
                    INSERT INTO review_logs (id, card_id, session_id, rating, reviewed_at, response_time_ms,
                                             previous_state, next_state, previous_stability, next_stability,
                                             previous_difficulty, next_difficulty, elapsed_days, scheduled_days,
                                             algorithm_version, parameter_version)
                    VALUES (1000, 10, 100, 3, '2026-01-01T01:00:00Z', 1200,
                            'NEW', 'LEARNING', 0.0, 1.5, 0.0, 4.2, 0.0, 0.0, 'FSRS-6', 'default-v1')
                    """);

            // Xác minh ràng buộc CHECK từ chối mức đánh giá ngoài khoảng 1-4
            assertThrows(SQLException.class, () -> statement.execute("""
                    INSERT INTO review_logs (card_id, session_id, rating, reviewed_at, response_time_ms,
                                             previous_state, next_state, previous_stability, next_stability,
                                             previous_difficulty, next_difficulty, elapsed_days, scheduled_days,
                                             algorithm_version, parameter_version)
                    VALUES (10, 100, 5, '2026-01-01T01:05:00Z', 900,
                            'LEARNING', 'REVIEW', 1.5, 3.0, 4.2, 4.0, 0.0, 1.0, 'FSRS-6', 'default-v1')
                    """));

            // Xác minh ràng buộc khóa ngoại từ chối thẻ trỏ tới bộ thẻ không tồn tại
            assertThrows(SQLException.class, () -> statement.execute("""
                    INSERT INTO cards (deck_id, card_type, term, meaning, suspended, created_at, updated_at)
                    VALUES (999, 'VOCABULARY', '水', 'nước', 0, '2026-01-01T00:00:00Z', '2026-01-01T00:00:00Z')
                    """));

            // Xác minh cập nhật review_states không làm mất nhật ký ôn tập bất biến trong review_logs
            statement.execute("""
                    UPDATE review_states
                    SET state = 'REVIEW', stability = 4.5, updated_at = '2026-01-02T00:00:00Z'
                    WHERE card_id = 10
                    """);
            assertEquals(1, countRows(connection, "review_logs"));

            // Xác minh xóa study_sessions đặt session_id về NULL nhưng vẫn giữ nguyên review_logs
            statement.execute("DELETE FROM study_sessions WHERE id = 100");
            try (PreparedStatement ps = connection.prepareStatement("SELECT session_id FROM review_logs WHERE id = 1000");
                 ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertNull(rs.getObject("session_id"));
            }

            // Tạo thêm phiên học mới để kiểm tra ON DELETE SET NULL khi xóa bộ thẻ
            statement.execute("""
                    INSERT INTO study_sessions (id, deck_id, started_at, cards_reviewed, duration_seconds)
                    VALUES (101, 1, '2026-01-02T01:00:00Z', 5, 300)
                    """);

            // Xác minh xóa deck kéo theo xóa deck_settings, cards và toàn bộ bản ghi con của card
            statement.execute("DELETE FROM decks WHERE id = 1");
            assertEquals(0, countRows(connection, "deck_settings"));
            assertEquals(0, countRows(connection, "cards"));
            assertEquals(0, countRows(connection, "card_meanings"));
            assertEquals(0, countRows(connection, "card_examples"));
            assertEquals(0, countRows(connection, "review_states"));
            assertEquals(0, countRows(connection, "review_logs"));

            // Xác minh lịch sử phiên học vẫn được giữ lại với deck_id = NULL
            try (PreparedStatement ps = connection.prepareStatement("SELECT deck_id FROM study_sessions WHERE id = 101");
                 ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertNull(rs.getObject("deck_id"));
            }
        }
    }

    @Test
    void shouldEnforceFolderCheckConstraintsPrimaryKeysAndManyToManyCascades() throws SQLException {
        SqliteConnectionManager manager = new SqliteConnectionManager(tempDir.resolve("folders-v13.db"));
        new DatabaseMigrator(manager).migrate();

        try (Connection connection = manager.openConnection();
             Statement statement = connection.createStatement()) {
            statement.execute("""
                    INSERT INTO decks (id, title, target_language, definition_language, level, created_at, updated_at)
                    VALUES (1, 'N5 Vocab', 'JA', 'vi', 'N5', '2026-01-01T00:00:00Z', '2026-01-01T00:00:00Z')
                    """);
            statement.execute("""
                    INSERT INTO decks (id, title, target_language, definition_language, level, created_at, updated_at)
                    VALUES (2, 'IELTS Core', 'EN', 'vi', 'B2', '2026-01-01T00:00:00Z', '2026-01-01T00:00:00Z')
                    """);
            statement.execute("""
                    INSERT INTO folders (id, name, description, target_language, sort_order, created_at, updated_at)
                    VALUES (10, 'Exam Prep', 'Shared exam folder', 'ALL', 0, '2026-01-01T00:00:00Z', '2026-01-01T00:00:00Z')
                    """);
            statement.execute("""
                    INSERT INTO folders (id, name, description, target_language, sort_order, created_at, updated_at)
                    VALUES (11, 'JLPT Track', 'JA only', 'JA', 1, '2026-01-01T00:00:00Z', '2026-01-01T00:00:00Z')
                    """);

            // Xác minh ràng buộc CHECK từ chối phạm vi ngôn ngữ ngoài tập JA, EN, ALL
            assertThrows(SQLException.class, () -> statement.execute("""
                    INSERT INTO folders (name, target_language, created_at, updated_at)
                    VALUES ('Invalid Scope', 'FR', '2026-01-01T00:00:00Z', '2026-01-01T00:00:00Z')
                    """));

            // Xác minh quan hệ nhiều-nhiều: bộ thẻ 1 nằm đồng thời trong thư mục 10 và 11; thư mục 10 chứa cả bộ thẻ 1 và 2
            statement.execute("""
                    INSERT INTO deck_folders (folder_id, deck_id, sort_order, added_at)
                    VALUES (10, 1, 0, '2026-01-01T00:00:00Z'),
                           (11, 1, 0, '2026-01-01T00:00:00Z'),
                           (10, 2, 1, '2026-01-01T00:00:00Z')
                    """);
            assertEquals(3, countRows(connection, "deck_folders"));

            // Xác minh khóa chính tổ hợp (folder_id, deck_id) ngăn bản ghi trùng lặp
            assertThrows(SQLException.class, () -> statement.execute("""
                    INSERT INTO deck_folders (folder_id, deck_id, sort_order, added_at)
                    VALUES (10, 1, 0, '2026-01-02T00:00:00Z')
                    """));

            // Xóa thư mục 10 tự động dọn liên kết deck_folders nhưng KHÔNG xóa các bộ thẻ
            statement.execute("DELETE FROM folders WHERE id = 10");
            assertEquals(1, countRows(connection, "deck_folders"));
            assertEquals(2, countRows(connection, "decks"));

            // Xóa bộ thẻ 1 tự động dọn liên kết còn lại nhưng KHÔNG xóa thư mục 11
            statement.execute("DELETE FROM decks WHERE id = 1");
            assertEquals(0, countRows(connection, "deck_folders"));
            assertEquals(1, countRows(connection, "folders"));
        }
    }

    @Test
    void shouldEnforceExtendedV14PracticeSessionsConstraintsIndexesAndDeckSetNull() throws SQLException {
        SqliteConnectionManager manager = new SqliteConnectionManager(tempDir.resolve("practice-v14.db"));
        new DatabaseMigrator(manager).migrate();

        try (Connection connection = manager.openConnection();
             Statement statement = connection.createStatement()) {
            statement.execute("""
                    INSERT INTO decks (id, title, target_language, definition_language, level, created_at, updated_at)
                    VALUES (1, 'N4 Verbs', 'JA', 'vi', 'N4', '2026-01-01T00:00:00Z', '2026-01-01T00:00:00Z')
                    """);
            statement.execute("""
                    INSERT INTO decks (id, title, target_language, definition_language, level, created_at, updated_at)
                    VALUES (2, 'IELTS Listening', 'EN', 'vi', 'B2', '2026-01-01T00:00:00Z', '2026-01-01T00:00:00Z')
                    """);

            // Chấp nhận 2 chế độ mới CONJUGATION, LISTENING và 3 chiều gợi ý mới từ V14
            statement.execute("""
                    INSERT INTO practice_sessions (
                        id, deck_id, target_language, study_mode, card_scope, prompt_direction,
                        total_items, correct_items, score_percent, duration_ms, started_at, completed_at
                    ) VALUES (
                        10, 1, 'JA', 'CONJUGATION', 'ALL_ACTIVE', 'DICTIONARY_TO_FORM',
                        10, 9, 90.0, 65000, '2026-01-02T08:00:00Z', '2026-01-02T08:01:05Z'
                    )
                    """);
            statement.execute("""
                    INSERT INTO practice_sessions (
                        id, deck_id, target_language, study_mode, card_scope, prompt_direction,
                        total_items, correct_items, score_percent, duration_ms, started_at, completed_at
                    ) VALUES (
                        11, 1, 'JA', 'LISTENING', 'ALL_ACTIVE', 'AUDIO_TO_SENTENCE',
                        8, 7, 87.5, 95000, '2026-01-02T09:00:00Z', '2026-01-02T09:01:35Z'
                    )
                    """);
            statement.execute("""
                    INSERT INTO practice_sessions (
                        id, deck_id, target_language, study_mode, card_scope, prompt_direction,
                        total_items, correct_items, score_percent, duration_ms, started_at, completed_at
                    ) VALUES (
                        12, 2, 'EN', 'LISTENING', 'STARRED_ONLY', 'AUDIO_TO_MEANING',
                        6, 6, 100.0, 48000, '2026-01-02T10:00:00Z', '2026-01-02T10:00:48Z'
                    )
                    """);
            assertEquals(3, countRows(connection, "practice_sessions"));

            // Từ chối study_mode và prompt_direction không hợp lệ
            assertThrows(SQLException.class, () -> statement.execute("""
                    INSERT INTO practice_sessions (
                        deck_id, target_language, study_mode, card_scope, prompt_direction,
                        total_items, correct_items, score_percent, duration_ms, started_at, completed_at
                    ) VALUES (
                        1, 'JA', 'INVALID_MODE', 'ALL_ACTIVE', 'DICTIONARY_TO_FORM',
                        5, 5, 100.0, 1000, '2026-01-02T11:00:00Z', '2026-01-02T11:00:01Z'
                    )
                    """));
            assertThrows(SQLException.class, () -> statement.execute("""
                    INSERT INTO practice_sessions (
                        deck_id, target_language, study_mode, card_scope, prompt_direction,
                        total_items, correct_items, score_percent, duration_ms, started_at, completed_at
                    ) VALUES (
                        1, 'JA', 'LISTENING', 'ALL_ACTIVE', 'INVALID_DIRECTION',
                        5, 5, 100.0, 1000, '2026-01-02T11:00:00Z', '2026-01-02T11:00:01Z'
                    )
                    """));

            // Xác minh đủ 3 chỉ mục đã được tái tạo đúng cột trên bảng practice_sessions
            assertEquals(List.of("target_language", "completed_at"),
                    listIndexColumns(connection, "idx_practice_sessions_lang_completed"));
            assertEquals(List.of("deck_id", "study_mode"),
                    listIndexColumns(connection, "idx_practice_sessions_deck_mode"));
            assertEquals(List.of("deck_id", "study_mode", "duration_ms"),
                    listIndexColumns(connection, "idx_practice_sessions_match_best"));

            // Xóa bộ thẻ 1 phải giữ nguyên phiên luyện tập và đặt deck_id về NULL theo ON DELETE SET NULL
            statement.execute("DELETE FROM decks WHERE id = 1");
            try (PreparedStatement ps = connection.prepareStatement(
                    "SELECT deck_id, study_mode, prompt_direction FROM practice_sessions WHERE id = 10");
                 ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertNull(rs.getObject("deck_id"));
                assertEquals("CONJUGATION", rs.getString("study_mode"));
                assertEquals("DICTIONARY_TO_FORM", rs.getString("prompt_direction"));
            }
        }
    }

    @Test
    void shouldEnforceV15LeechDetectionDefaultsIndexAndCheckConstraints() throws SQLException {
        SqliteConnectionManager manager = new SqliteConnectionManager(tempDir.resolve("leech-v15.db"));
        new DatabaseMigrator(manager).migrate();

        try (Connection connection = manager.openConnection();
             Statement statement = connection.createStatement()) {
            statement.execute("""
                    INSERT INTO decks (id, title, target_language, definition_language, level, created_at, updated_at)
                    VALUES (1, 'N5 Core', 'JA', 'vi', 'N5', '2026-01-01T00:00:00Z', '2026-01-01T00:00:00Z')
                    """);
            statement.execute("""
                    INSERT INTO deck_settings (deck_id, desired_retention, maximum_interval, new_cards_per_day,
                                               maximum_reviews_per_day, learning_steps, relearning_steps, enable_fuzzing)
                    VALUES (1, 0.90, 36500, 20, 200, '1m,10m', '10m', 1)
                    """);
            statement.execute("""
                    INSERT INTO cards (id, deck_id, card_type, term, meaning, suspended, created_at, updated_at)
                    VALUES (10, 1, 'VOCABULARY', '食べる', 'ăn', 0, '2026-01-01T00:00:00Z', '2026-01-01T00:00:00Z')
                    """);

            // Xác minh giá trị mặc định của V15: leech_threshold = 8, leech_action = TAG_ONLY, leech_flagged_at = NULL
            try (ResultSet rs = statement.executeQuery(
                    "SELECT leech_threshold, leech_action FROM deck_settings WHERE deck_id = 1")) {
                assertTrue(rs.next());
                assertEquals(8, rs.getInt("leech_threshold"));
                assertEquals("TAG_ONLY", rs.getString("leech_action"));
            }
            try (ResultSet rs = statement.executeQuery("SELECT leech_flagged_at FROM cards WHERE id = 10")) {
                assertTrue(rs.next());
                assertNull(rs.getString("leech_flagged_at"));
            }
            assertEquals(List.of("deck_id", "leech_flagged_at"),
                    listIndexColumns(connection, "idx_cards_deck_leech"));

            // Xác minh ràng buộc CHECK từ chối leech_threshold ngoài [0, 99] và leech_action không hợp lệ
            assertThrows(SQLException.class, () -> statement.execute(
                    "UPDATE deck_settings SET leech_threshold = -1 WHERE deck_id = 1"));
            assertThrows(SQLException.class, () -> statement.execute(
                    "UPDATE deck_settings SET leech_threshold = 100 WHERE deck_id = 1"));
            assertThrows(SQLException.class, () -> statement.execute(
                    "UPDATE deck_settings SET leech_action = 'DELETE' WHERE deck_id = 1"));

            // Chấp nhận giá trị biên hợp lệ 0, 99 và hành động SUSPEND
            statement.execute("UPDATE deck_settings SET leech_threshold = 0, leech_action = 'SUSPEND' WHERE deck_id = 1");
            statement.execute("UPDATE deck_settings SET leech_threshold = 99 WHERE deck_id = 1");
            statement.execute("UPDATE cards SET leech_flagged_at = '2026-01-05T10:00:00Z' WHERE id = 10");
        }
    }

    @Test
    void shouldEnforceV16FsrsParameterSetsConstraintsAndPartialUniqueActiveIndex() throws SQLException {
        SqliteConnectionManager manager = new SqliteConnectionManager(tempDir.resolve("fsrs-params-v16.db"));
        new DatabaseMigrator(manager).migrate();

        String sampleWeights = "0.212,1.2931,2.3065,8.2956,6.4133,0.8334,3.0194,0.001,1.8722,0.1666,"
                + "0.796,1.4835,0.0614,0.2629,1.6483,0.6014,1.8729,0.5425,0.0912,0.0658,0.1542";

        try (Connection connection = manager.openConnection();
             Statement statement = connection.createStatement()) {
            // Cho phép nhiều dòng không kích hoạt (is_active = 0) cho cùng ngôn ngữ JA
            statement.execute("""
                    INSERT INTO fsrs_parameter_sets (
                        target_language, parameter_version, weights, source, review_count, card_count,
                        log_loss_before, log_loss_after, rmse_before, rmse_after, is_active, created_at
                    ) VALUES
                        ('JA', 'fsrs-6-user-ja-20260501000001', '%s', 'OPTIMIZED', 1200, 120,
                         0.45, 0.40, 0.06, 0.04, 0, '2026-05-01T00:00:01Z'),
                        ('JA', 'fsrs-6-user-ja-20260501000002', '%s', 'MANUAL_IMPORT', 1300, 130,
                         NULL, NULL, NULL, NULL, 0, '2026-05-01T00:00:02Z')
                    """.formatted(sampleWeights, sampleWeights));

            // Cho phép đồng thời tối đa 1 dòng kích hoạt cho JA và 1 dòng kích hoạt cho EN
            statement.execute("""
                    INSERT INTO fsrs_parameter_sets (
                        target_language, parameter_version, weights, source, review_count, card_count,
                        is_active, created_at
                    ) VALUES
                        ('JA', 'fsrs-6-user-ja-20260501000003', '%s', 'OPTIMIZED', 1400, 140, 1, '2026-05-01T00:00:03Z'),
                        ('EN', 'fsrs-6-user-en-20260501000004', '%s', 'OPTIMIZED', 1100, 110, 1, '2026-05-01T00:00:04Z')
                    """.formatted(sampleWeights, sampleWeights));

            // Chỉ mục duy nhất từng phần idx_fsrs_parameter_sets_active phải từ chối dòng kích hoạt thứ 2 cho JA
            assertThrows(SQLException.class, () -> statement.execute("""
                    INSERT INTO fsrs_parameter_sets (
                        target_language, parameter_version, weights, source, review_count, card_count,
                        is_active, created_at
                    ) VALUES ('JA', 'fsrs-6-user-ja-20260501000005', '%s', 'OPTIMIZED', 1500, 150, 1, '2026-05-01T00:00:05Z')
                    """.formatted(sampleWeights)));

            // Ràng buộc UNIQUE trên parameter_version
            assertThrows(SQLException.class, () -> statement.execute("""
                    INSERT INTO fsrs_parameter_sets (
                        target_language, parameter_version, weights, source, review_count, card_count,
                        is_active, created_at
                    ) VALUES ('EN', 'fsrs-6-user-ja-20260501000001', '%s', 'OPTIMIZED', 1000, 100, 0, '2026-05-01T00:00:06Z')
                    """.formatted(sampleWeights)));

            // Ràng buộc CHECK cho target_language, source, review_count, card_count và is_active
            assertThrows(SQLException.class, () -> statement.execute("""
                    INSERT INTO fsrs_parameter_sets (
                        target_language, parameter_version, weights, source, review_count, card_count,
                        is_active, created_at
                    ) VALUES ('FR', 'fsrs-6-user-fr-1', '%s', 'OPTIMIZED', 1000, 100, 0, '2026-05-01T00:00:07Z')
                    """.formatted(sampleWeights)));
            assertThrows(SQLException.class, () -> statement.execute("""
                    INSERT INTO fsrs_parameter_sets (
                        target_language, parameter_version, weights, source, review_count, card_count,
                        is_active, created_at
                    ) VALUES ('JA', 'fsrs-6-user-ja-bad-source', '%s', 'DEFAULT', 1000, 100, 0, '2026-05-01T00:00:08Z')
                    """.formatted(sampleWeights)));
            assertThrows(SQLException.class, () -> statement.execute("""
                    INSERT INTO fsrs_parameter_sets (
                        target_language, parameter_version, weights, source, review_count, card_count,
                        is_active, created_at
                    ) VALUES ('JA', 'fsrs-6-user-ja-neg-rev', '%s', 'OPTIMIZED', -1, 100, 0, '2026-05-01T00:00:09Z')
                    """.formatted(sampleWeights)));
            assertThrows(SQLException.class, () -> statement.execute("""
                    INSERT INTO fsrs_parameter_sets (
                        target_language, parameter_version, weights, source, review_count, card_count,
                        is_active, created_at
                    ) VALUES ('JA', 'fsrs-6-user-ja-bad-active', '%s', 'OPTIMIZED', 1000, 100, 2, '2026-05-01T00:00:10Z')
                    """.formatted(sampleWeights)));
        }
    }

    private List<String> listIndexColumns(Connection connection, String indexName) throws SQLException {
        List<String> columns = new ArrayList<>();
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("PRAGMA index_info(" + indexName + ")")) {
            while (rs.next()) {
                columns.add(rs.getString("name"));
            }
        }
        return columns;
    }

    private int countRows(Connection connection, String tableName) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT COUNT(*) FROM " + tableName)) {
            assertTrue(rs.next());
            return rs.getInt(1);
        }
    }
}
