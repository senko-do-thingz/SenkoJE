package com.senkoje.persistence.repository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.senkoje.domain.model.DictionaryEntry;
import com.senkoje.domain.model.DictionaryLanguage;
import com.senkoje.domain.model.DictionarySearchQuery;
import com.senkoje.domain.model.NormalizedDictionaryQuery;
import com.senkoje.domain.repository.DictionaryRepository;
import com.senkoje.domain.repository.PersistenceException;
import com.senkoje.persistence.sqlite.SqliteConnectionManager;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Triển khai SQLite và FTS5 cho kho lưu trữ từ điển song ngữ ngoại tuyến
 * (bảng dictionary_entries, dictionary_metadata và bảng ảo dictionary_entries_fts).
 */
public class SqliteDictionaryRepository implements DictionaryRepository {

    private static final TypeReference<List<String>> STRING_LIST_TYPE = new TypeReference<>() {
    };

    private static final String SELECT_COLUMNS = """
            e.entry_key, e.language, e.term, e.reading, e.furigana, e.ipa,
            e.han_viet, e.part_of_speech, e.level,
            e.meanings_vi_json, e.meanings_en_json,
            e.example_sentence, e.example_reading, e.example_meaning_vi, e.example_meaning_en,
            e.reading_hiragana, e.collapsed_kana_key, e.compact_romaji_key, e.kanji_chars_json
            """;

    private static final String UPSERT_ENTRY_SQL = """
            INSERT INTO dictionary_entries (
                entry_key, language, term, reading, furigana, ipa,
                han_viet, part_of_speech, level,
                meanings_vi_json, meanings_en_json, meanings_vi, meanings_en,
                example_sentence, example_reading, example_meaning_vi, example_meaning_en,
                reading_hiragana, collapsed_kana_key, compact_romaji_key, kanji_chars_json
            )
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(entry_key) DO UPDATE SET
                language = excluded.language,
                term = excluded.term,
                reading = excluded.reading,
                furigana = excluded.furigana,
                ipa = excluded.ipa,
                han_viet = excluded.han_viet,
                part_of_speech = excluded.part_of_speech,
                level = excluded.level,
                meanings_vi_json = excluded.meanings_vi_json,
                meanings_en_json = excluded.meanings_en_json,
                meanings_vi = excluded.meanings_vi,
                meanings_en = excluded.meanings_en,
                example_sentence = excluded.example_sentence,
                example_reading = excluded.example_reading,
                example_meaning_vi = excluded.example_meaning_vi,
                example_meaning_en = excluded.example_meaning_en,
                reading_hiragana = excluded.reading_hiragana,
                collapsed_kana_key = excluded.collapsed_kana_key,
                compact_romaji_key = excluded.compact_romaji_key,
                kanji_chars_json = excluded.kanji_chars_json
            """;

    private final SqliteConnectionManager connectionManager;
    private final ObjectMapper objectMapper;

    /**
     * Khởi tạo kho lưu trữ từ điển SQLite với trình quản lý kết nối cục bộ.
     *
     * @param connectionManager trình quản lý kết nối SQLite
     */
    public SqliteDictionaryRepository(SqliteConnectionManager connectionManager) {
        this.connectionManager = Objects.requireNonNull(connectionManager, "connectionManager must not be null");
        this.objectMapper = new ObjectMapper();
    }

    @Override
    public List<DictionaryEntry> search(NormalizedDictionaryQuery normalizedQuery) {
        Objects.requireNonNull(normalizedQuery, "normalizedQuery must not be null");
        DictionarySearchQuery query = normalizedQuery.query();
        if (query.isBlankQuery()) {
            return List.of();
        }

        int fetchCap = Math.min(DictionarySearchQuery.MAX_LIMIT * 3, Math.max(query.limit() * 4, 60));
        Map<String, DictionaryEntry> candidates = new LinkedHashMap<>();

        try (Connection connection = connectionManager.openConnection()) {
            if (query.language() == DictionaryLanguage.JA) {
                collectJapaneseExactAndPrefixCandidates(connection, normalizedQuery, fetchCap, candidates);
            } else {
                collectEnglishExactAndPrefixCandidates(connection, normalizedQuery, fetchCap, candidates);
            }

            collectFtsCandidates(connection, normalizedQuery, fetchCap, candidates);

            if (candidates.size() < query.limit()) {
                collectSubstringFallbackCandidates(connection, normalizedQuery, fetchCap, candidates);
            }
        } catch (SQLException exception) {
            throw new PersistenceException(
                    "Failed to search offline dictionary for query: " + query.rawQuery(), exception);
        }

        if (candidates.isEmpty()) {
            return List.of();
        }

        List<DictionaryEntry> ranked = new ArrayList<>(candidates.values());
        ranked.sort(buildRankComparator(normalizedQuery));
        if (ranked.size() > query.limit()) {
            return List.copyOf(ranked.subList(0, query.limit()));
        }
        return List.copyOf(ranked);
    }

    @Override
    public Optional<DictionaryEntry> findByEntryKey(String entryKey) {
        if (entryKey == null || entryKey.isBlank()) {
            return Optional.empty();
        }
        String normalizedKey = entryKey.trim();
        String sql = "SELECT " + SELECT_COLUMNS
                + " FROM dictionary_entries e"
                + " WHERE e.entry_key = ?"
                + " LIMIT 1";
        try (Connection connection = connectionManager.openConnection();
             PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, normalizedKey);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapRow(rs));
                }
                return Optional.empty();
            }
        } catch (SQLException exception) {
            throw new PersistenceException(
                    "Failed to find dictionary entry by entryKey: " + normalizedKey, exception);
        }
    }

    @Override
    public List<DictionaryEntry> findWordsContainingKanji(String kanjiChar, int limit) {
        if (kanjiChar == null || kanjiChar.isBlank() || limit <= 0) {
            return List.of();
        }
        String target = kanjiChar.trim();
        String sql = "SELECT " + SELECT_COLUMNS
                + " FROM dictionary_entries e"
                + " WHERE e.language = 'JA' AND e.term LIKE ?"
                + " LIMIT 150";
        List<DictionaryEntry> candidates = new ArrayList<>();
        try (Connection connection = connectionManager.openConnection();
             PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, "%" + target + "%");
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    candidates.add(mapRow(rs));
                }
            }
        } catch (SQLException exception) {
            throw new PersistenceException("Failed to find Japanese words containing Kanji: " + target, exception);
        }

        candidates.sort(Comparator
                .comparingInt((DictionaryEntry e) -> e.term().equals(target) ? 0 : 1)
                .thenComparingInt(e -> e.meaningsVi().isEmpty() ? 1 : 0)
                .thenComparingInt(e -> levelOrder(e.level()))
                .thenComparingInt(e -> e.term().length())
                .thenComparing(DictionaryEntry::entryKey));

        return List.copyOf(candidates.subList(0, Math.min(limit, candidates.size())));
    }

    @Override
    public Optional<DictionaryEntry> findRandomEntry(
            DictionaryLanguage language,
            String levelCode,
            String excludeEntryKey
    ) {
        Objects.requireNonNull(language, "language must not be null");
        String normalizedLevel = (levelCode == null || levelCode.isBlank() || "ALL".equalsIgnoreCase(levelCode.trim()))
                ? null
                : levelCode.trim().toUpperCase(Locale.ROOT);
        String normalizedExclude = (excludeEntryKey == null || excludeEntryKey.isBlank())
                ? null
                : excludeEntryKey.trim();

        try (Connection connection = connectionManager.openConnection()) {
            // Ưu tiên loại trừ mục từ đang hiển thị để tránh lặp lại liên tiếp khi có >= 2 mục từ khớp
            if (normalizedExclude != null) {
                Optional<DictionaryEntry> distinct = querySingleRandomEntry(
                        connection, language, normalizedLevel, normalizedExclude);
                if (distinct.isPresent()) {
                    return distinct;
                }
            }
            // Dự phòng khi tập lọc chỉ có duy nhất 1 mục từ hoặc không truyền khóa loại trừ
            return querySingleRandomEntry(connection, language, normalizedLevel, null);
        } catch (SQLException exception) {
            throw new PersistenceException(
                    "Failed to pick random dictionary entry for language " + language, exception);
        }
    }

    private Optional<DictionaryEntry> querySingleRandomEntry(
            Connection connection,
            DictionaryLanguage language,
            String levelCode,
            String excludeEntryKey
    ) throws SQLException {
        StringBuilder sql = new StringBuilder();
        sql.append("SELECT ").append(SELECT_COLUMNS)
                .append("FROM dictionary_entries e ")
                .append("WHERE e.language = ? ");

        List<String> params = new ArrayList<>();
        params.add(language.name());

        if (levelCode != null) {
            sql.append("AND e.level = ? ");
            params.add(levelCode);
        }
        if (excludeEntryKey != null) {
            sql.append("AND e.entry_key <> ? ");
            params.add(excludeEntryKey);
        }
        sql.append("ORDER BY RANDOM() LIMIT 1");

        try (PreparedStatement statement = connection.prepareStatement(sql.toString())) {
            for (int i = 0; i < params.size(); i++) {
                statement.setString(i + 1, params.get(i));
            }
            try (ResultSet rs = statement.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapRow(rs));
                }
                return Optional.empty();
            }
        }
    }

    @Override
    public long countByLanguage(DictionaryLanguage language) {
        Objects.requireNonNull(language, "language must not be null");
        String sql = "SELECT COUNT(*) FROM dictionary_entries WHERE language = ?";
        try (Connection connection = connectionManager.openConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, language.name());
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        } catch (SQLException exception) {
            throw new PersistenceException("Failed to count dictionary entries for " + language, exception);
        }
    }

    @Override
    public Optional<String> findDatasetVersion(String datasetKey) {
        if (datasetKey == null || datasetKey.isBlank()) {
            return Optional.empty();
        }
        String sql = "SELECT dataset_version FROM dictionary_metadata WHERE dataset_key = ?";
        try (Connection connection = connectionManager.openConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, datasetKey.trim());
            try (ResultSet rs = statement.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                return Optional.ofNullable(rs.getString("dataset_version"));
            }
        } catch (SQLException exception) {
            throw new PersistenceException("Failed to read dictionary dataset version for " + datasetKey, exception);
        }
    }

    @Override
    public boolean seedIfOutdated(
            String datasetKey,
            String datasetVersion,
            DictionaryLanguage language,
            List<DictionaryEntry> entries
    ) {
        if (datasetKey == null || datasetKey.isBlank()) {
            throw new IllegalArgumentException("datasetKey must not be null or blank");
        }
        if (datasetVersion == null || datasetVersion.isBlank()) {
            throw new IllegalArgumentException("datasetVersion must not be null or blank");
        }
        Objects.requireNonNull(language, "language must not be null");
        Objects.requireNonNull(entries, "entries must not be null");

        String normalizedKey = datasetKey.trim();
        String normalizedVersion = datasetVersion.trim();

        Optional<String> existingVersion = findDatasetVersion(normalizedKey);
        if (existingVersion.isPresent()
                && existingVersion.get().equals(normalizedVersion)
                && countByLanguage(language) > 0) {
            return false;
        }

        try (Connection connection = connectionManager.openConnection()) {
            boolean previousAutoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try {
                // Xóa các mục từ cũ của cùng ngôn ngữ để đồng bộ sạch bảng chính và chỉ mục FTS5
                try (PreparedStatement deleteStmt = connection.prepareStatement(
                        "DELETE FROM dictionary_entries WHERE language = ?")) {
                    deleteStmt.setString(1, language.name());
                    deleteStmt.executeUpdate();
                }

                // Chèn toàn bộ mục từ mới theo lô trong cùng một giao dịch duy nhất
                try (PreparedStatement insertStmt = connection.prepareStatement(UPSERT_ENTRY_SQL)) {
                    for (DictionaryEntry entry : entries) {
                        bindEntryParameters(insertStmt, entry);
                        insertStmt.addBatch();
                    }
                    insertStmt.executeBatch();
                }

                // Cập nhật siêu dữ liệu phiên bản bộ từ điển để các lần khởi động sau không nạp lại
                String upsertMetaSql = """
                        INSERT INTO dictionary_metadata (dataset_key, dataset_version, entry_count, updated_at)
                        VALUES (?, ?, ?, ?)
                        ON CONFLICT(dataset_key) DO UPDATE SET
                            dataset_version = excluded.dataset_version,
                            entry_count = excluded.entry_count,
                            updated_at = excluded.updated_at
                        """;
                try (PreparedStatement metaStmt = connection.prepareStatement(upsertMetaSql)) {
                    metaStmt.setString(1, normalizedKey);
                    metaStmt.setString(2, normalizedVersion);
                    metaStmt.setInt(3, entries.size());
                    metaStmt.setString(4, Instant.now().toString());
                    metaStmt.executeUpdate();
                }

                connection.commit();
                return true;
            } catch (SQLException exception) {
                rollbackQuietly(connection, exception);
                throw exception;
            } finally {
                connection.setAutoCommit(previousAutoCommit);
            }
        } catch (SQLException exception) {
            throw new PersistenceException(
                    "Failed to seed offline dictionary dataset " + normalizedKey + " v" + normalizedVersion, exception);
        }
    }

    @Override
    public void upsertBatch(List<DictionaryEntry> entries) {
        Objects.requireNonNull(entries, "entries must not be null");
        if (entries.isEmpty()) {
            return;
        }
        try (Connection connection = connectionManager.openConnection()) {
            boolean previousAutoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try (PreparedStatement statement = connection.prepareStatement(UPSERT_ENTRY_SQL)) {
                for (DictionaryEntry entry : entries) {
                    bindEntryParameters(statement, entry);
                    statement.addBatch();
                }
                statement.executeBatch();
                connection.commit();
            } catch (SQLException exception) {
                rollbackQuietly(connection, exception);
                throw exception;
            } finally {
                connection.setAutoCommit(previousAutoCommit);
            }
        } catch (SQLException exception) {
            throw new PersistenceException("Failed to batch upsert dictionary entries", exception);
        }
    }

    private void collectJapaneseExactAndPrefixCandidates(
            Connection connection,
            NormalizedDictionaryQuery normalizedQuery,
            int fetchCap,
            Map<String, DictionaryEntry> candidates
    ) throws SQLException {
        DictionarySearchQuery query = normalizedQuery.query();
        String raw = query.rawQuery();
        String rawPrefix = escapeLikePrefix(raw) + "%";

        StringBuilder sql = new StringBuilder();
        sql.append("SELECT ").append(SELECT_COLUMNS)
                .append("FROM dictionary_entries e ")
                .append("WHERE e.language = ? ");

        List<Object> params = new ArrayList<>();
        params.add(DictionaryLanguage.JA.name());

        if (query.levelFilter() != null) {
            sql.append("AND e.level = ? ");
            params.add(query.levelFilter());
        }

        List<String> predicates = new ArrayList<>();
        predicates.add("e.term = ?");
        params.add(raw);
        predicates.add("e.reading = ?");
        params.add(raw);
        predicates.add("e.reading_hiragana = ?");
        params.add(raw);
        predicates.add("e.term LIKE ? ESCAPE '\\'");
        params.add(rawPrefix);
        predicates.add("e.reading LIKE ? ESCAPE '\\'");
        params.add(rawPrefix);

        if (!normalizedQuery.hiraganaCandidate().isEmpty()) {
            String hira = normalizedQuery.hiraganaCandidate();
            String hiraPrefix = escapeLikePrefix(hira) + "%";
            predicates.add("e.term = ?");
            params.add(hira);
            predicates.add("e.reading = ?");
            params.add(hira);
            predicates.add("e.reading_hiragana = ?");
            params.add(hira);
            predicates.add("e.reading_hiragana LIKE ? ESCAPE '\\'");
            params.add(hiraPrefix);
        }

        if (!normalizedQuery.katakanaCandidate().isEmpty()) {
            String kata = normalizedQuery.katakanaCandidate();
            String kataPrefix = escapeLikePrefix(kata) + "%";
            predicates.add("e.term = ?");
            params.add(kata);
            predicates.add("e.reading = ?");
            params.add(kata);
            predicates.add("e.term LIKE ? ESCAPE '\\'");
            params.add(kataPrefix);
        }

        if (!normalizedQuery.collapsedKanaKey().isEmpty()) {
            String collapsed = normalizedQuery.collapsedKanaKey();
            predicates.add("e.collapsed_kana_key = ?");
            params.add(collapsed);
            predicates.add("e.collapsed_kana_key LIKE ? ESCAPE '\\'");
            params.add(escapeLikePrefix(collapsed) + "%");
        }

        if (!normalizedQuery.compactRomajiKey().isEmpty()) {
            String compact = normalizedQuery.compactRomajiKey();
            predicates.add("e.compact_romaji_key = ?");
            params.add(compact);
            predicates.add("e.compact_romaji_key LIKE ? ESCAPE '\\'");
            params.add(escapeLikePrefix(compact) + "%");
        }

        sql.append("AND (").append(String.join(" OR ", predicates)).append(") LIMIT ?");
        params.add(fetchCap);

        executeCandidateQuery(connection, sql.toString(), params, candidates);
    }

    private void collectEnglishExactAndPrefixCandidates(
            Connection connection,
            NormalizedDictionaryQuery normalizedQuery,
            int fetchCap,
            Map<String, DictionaryEntry> candidates
    ) throws SQLException {
        DictionarySearchQuery query = normalizedQuery.query();
        String raw = query.rawQuery();
        String rawPrefix = escapeLikePrefix(raw) + "%";

        StringBuilder sql = new StringBuilder();
        sql.append("SELECT ").append(SELECT_COLUMNS)
                .append("FROM dictionary_entries e ")
                .append("WHERE e.language = ? ");

        List<Object> params = new ArrayList<>();
        params.add(DictionaryLanguage.EN.name());

        if (query.levelFilter() != null) {
            sql.append("AND e.level = ? ");
            params.add(query.levelFilter());
        }

        sql.append("AND (e.term = ? COLLATE NOCASE OR e.term LIKE ? ESCAPE '\\' COLLATE NOCASE) LIMIT ?");
        params.add(raw);
        params.add(rawPrefix);
        params.add(fetchCap);

        executeCandidateQuery(connection, sql.toString(), params, candidates);
    }

    private void collectFtsCandidates(
            Connection connection,
            NormalizedDictionaryQuery normalizedQuery,
            int fetchCap,
            Map<String, DictionaryEntry> candidates
    ) throws SQLException {
        DictionarySearchQuery query = normalizedQuery.query();
        String safeFtsQuery = buildSafeFtsQuery(query.rawQuery());
        if (safeFtsQuery.isEmpty()) {
            return;
        }

        StringBuilder sql = new StringBuilder();
        sql.append("SELECT ").append(SELECT_COLUMNS)
                .append("FROM dictionary_entries_fts fts ")
                .append("JOIN dictionary_entries e ON e.id = fts.rowid ")
                .append("WHERE dictionary_entries_fts MATCH ? ")
                .append("AND e.language = ? ");

        List<Object> params = new ArrayList<>();
        params.add(safeFtsQuery);
        params.add(query.language().name());

        if (query.levelFilter() != null) {
            sql.append("AND e.level = ? ");
            params.add(query.levelFilter());
        }

        sql.append("ORDER BY bm25(dictionary_entries_fts) LIMIT ?");
        params.add(fetchCap);

        executeCandidateQuery(connection, sql.toString(), params, candidates);
    }

    private void collectSubstringFallbackCandidates(
            Connection connection,
            NormalizedDictionaryQuery normalizedQuery,
            int fetchCap,
            Map<String, DictionaryEntry> candidates
    ) throws SQLException {
        DictionarySearchQuery query = normalizedQuery.query();
        String raw = query.rawQuery();
        // Bỏ qua truy vấn chuỗi con nếu chỉ có 1 ký tự Latin không phải chữ Hán để tránh kết quả nhiễu
        if (raw.length() < 2 && !normalizedQuery.containsKanji()) {
            return;
        }
        String pattern = "%" + escapeLikePrefix(raw) + "%";

        StringBuilder sql = new StringBuilder();
        sql.append("SELECT ").append(SELECT_COLUMNS)
                .append("FROM dictionary_entries e ")
                .append("WHERE e.language = ? ");

        List<Object> params = new ArrayList<>();
        params.add(query.language().name());

        if (query.levelFilter() != null) {
            sql.append("AND e.level = ? ");
            params.add(query.levelFilter());
        }

        sql.append("AND (")
                .append("e.term LIKE ? ESCAPE '\\' COLLATE NOCASE ")
                .append("OR e.meanings_vi LIKE ? ESCAPE '\\' COLLATE NOCASE ")
                .append("OR e.meanings_en LIKE ? ESCAPE '\\' COLLATE NOCASE ")
                .append("OR e.han_viet LIKE ? ESCAPE '\\' COLLATE NOCASE")
                .append(") LIMIT ?");
        params.add(pattern);
        params.add(pattern);
        params.add(pattern);
        params.add(pattern);
        params.add(fetchCap);

        executeCandidateQuery(connection, sql.toString(), params, candidates);
    }

    private void executeCandidateQuery(
            Connection connection,
            String sql,
            List<Object> params,
            Map<String, DictionaryEntry> candidates
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int i = 0; i < params.size(); i++) {
                Object param = params.get(i);
                if (param instanceof Integer intVal) {
                    statement.setInt(i + 1, intVal);
                } else {
                    statement.setString(i + 1, String.valueOf(param));
                }
            }
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    DictionaryEntry entry = mapRow(rs);
                    candidates.putIfAbsent(entry.entryKey(), entry);
                }
            }
        }
    }

    /**
     * Xây dựng biểu thức tìm kiếm FTS5 an toàn từ chuỗi người dùng nhập,
     * loại bỏ toàn bộ ký tự đặc biệt/toán tử có thể gây lỗi cú pháp FTS5.
     *
     * @param rawQuery chuỗi truy vấn thô
     * @return biểu thức FTS5 hợp lệ (hoặc chuỗi rỗng nếu không có token chữ/số nào)
     */
    static String buildSafeFtsQuery(String rawQuery) {
        if (rawQuery == null || rawQuery.isBlank()) {
            return "";
        }
        List<String> tokens = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (int i = 0; i < rawQuery.length(); i++) {
            char ch = rawQuery.charAt(i);
            if (Character.isLetterOrDigit(ch)) {
                current.append(ch);
            } else if (!current.isEmpty()) {
                tokens.add(current.toString());
                current.setLength(0);
            }
        }
        if (!current.isEmpty()) {
            tokens.add(current.toString());
        }
        if (tokens.isEmpty()) {
            return "";
        }

        // Bọc từng token trong dấu ngoặc kép và gắn hậu tố * để hỗ trợ khớp tiền tố an toàn
        StringBuilder fts = new StringBuilder();
        int maxTokens = Math.min(tokens.size(), 8);
        for (int i = 0; i < maxTokens; i++) {
            if (i > 0) {
                fts.append(' ');
            }
            String escaped = tokens.get(i).replace("\"", "\"\"");
            fts.append('"').append(escaped).append("\"*");
        }
        return fts.toString();
    }

    private Comparator<DictionaryEntry> buildRankComparator(NormalizedDictionaryQuery normalizedQuery) {
        return Comparator
                .comparingInt((DictionaryEntry entry) -> computeRankTier(entry, normalizedQuery))
                .thenComparingInt(entry -> levelOrder(entry.level()))
                .thenComparingInt(entry -> entry.term().length())
                .thenComparing(DictionaryEntry::entryKey);
    }

    private int computeRankTier(DictionaryEntry entry, NormalizedDictionaryQuery normalizedQuery) {
        DictionarySearchQuery query = normalizedQuery.query();
        String raw = query.rawQuery();
        String rawLower = raw.toLowerCase(Locale.ROOT);

        if (query.language() == DictionaryLanguage.JA) {
            // Hạng 1: Khớp chính xác từ gốc, cách đọc hoặc Hiragana/Katakana chính xác
            if (isExactJapaneseMatch(entry, normalizedQuery)) {
                return 1;
            }
            // Hạng 2: Khớp chính xác khóa rút gọn trường âm Kana hoặc Romaji gọn (ví dụ: tokyo -> とうきょう, koko -> こうこう)
            if (isExactRelaxedJapaneseMatch(entry, normalizedQuery)) {
                return 2;
            }
            // Hạng 3: Khớp tiền tố trên từ gốc, cách đọc hoặc khóa chuẩn hóa
            if (isPrefixJapaneseMatch(entry, normalizedQuery)) {
                return 3;
            }
            // Hạng 4: Khớp chính xác nghĩa tiếng Việt hoặc tiếng Anh
            if (hasExactMeaningMatch(entry, rawLower)) {
                return 4;
            }
            // Hạng 5: Khớp toàn văn FTS5 hoặc chuỗi con trong nghĩa / Hán-Việt
            return 5;
        }

        // Xếp hạng cho tiếng Anh (EN): khớp chính xác từ -> tiền tố từ -> khớp chính xác nghĩa -> FTS5
        if (entry.term().equalsIgnoreCase(raw)) {
            return 1;
        }
        if (entry.term().toLowerCase(Locale.ROOT).startsWith(rawLower)) {
            return 2;
        }
        if (hasExactMeaningMatch(entry, rawLower)) {
            return 3;
        }
        return 4;
    }

    private static boolean isExactJapaneseMatch(DictionaryEntry entry, NormalizedDictionaryQuery normalizedQuery) {
        String raw = normalizedQuery.query().rawQuery();
        if (entry.term().equals(raw)
                || entry.reading().equals(raw)
                || entry.readingHiragana().equals(raw)) {
            return true;
        }
        String hira = normalizedQuery.hiraganaCandidate();
        if (!hira.isEmpty()
                && (entry.term().equals(hira)
                || entry.reading().equals(hira)
                || entry.readingHiragana().equals(hira))) {
            return true;
        }
        String kata = normalizedQuery.katakanaCandidate();
        return !kata.isEmpty() && (entry.term().equals(kata) || entry.reading().equals(kata));
    }

    private static boolean isExactRelaxedJapaneseMatch(DictionaryEntry entry, NormalizedDictionaryQuery normalizedQuery) {
        String collapsed = normalizedQuery.collapsedKanaKey();
        if (!collapsed.isEmpty() && entry.collapsedKanaKey().equals(collapsed)) {
            return true;
        }
        String compact = normalizedQuery.compactRomajiKey();
        return !compact.isEmpty() && entry.compactRomajiKey().equals(compact);
    }

    private static boolean isPrefixJapaneseMatch(DictionaryEntry entry, NormalizedDictionaryQuery normalizedQuery) {
        String raw = normalizedQuery.query().rawQuery();
        if (entry.term().startsWith(raw)
                || entry.reading().startsWith(raw)
                || entry.readingHiragana().startsWith(raw)) {
            return true;
        }
        String hira = normalizedQuery.hiraganaCandidate();
        if (!hira.isEmpty()
                && (entry.term().startsWith(hira)
                || entry.reading().startsWith(hira)
                || entry.readingHiragana().startsWith(hira))) {
            return true;
        }
        String kata = normalizedQuery.katakanaCandidate();
        if (!kata.isEmpty() && (entry.term().startsWith(kata) || entry.reading().startsWith(kata))) {
            return true;
        }
        String collapsed = normalizedQuery.collapsedKanaKey();
        if (!collapsed.isEmpty() && entry.collapsedKanaKey().startsWith(collapsed)) {
            return true;
        }
        String compact = normalizedQuery.compactRomajiKey();
        return !compact.isEmpty() && entry.compactRomajiKey().startsWith(compact);
    }

    private static boolean hasExactMeaningMatch(DictionaryEntry entry, String rawLower) {
        for (String meaning : entry.meaningsVi()) {
            if (meaning.toLowerCase(Locale.ROOT).equals(rawLower)) {
                return true;
            }
        }
        for (String meaning : entry.meaningsEn()) {
            if (meaning.toLowerCase(Locale.ROOT).equals(rawLower)) {
                return true;
            }
        }
        return false;
    }

    private static int levelOrder(String level) {
        if (level == null || level.isBlank()) {
            return 99;
        }
        return switch (level.toUpperCase(Locale.ROOT)) {
            case "N5", "A1" -> 1;
            case "N4", "A2" -> 2;
            case "N3", "B1" -> 3;
            case "N2", "B2" -> 4;
            case "N1", "C1" -> 5;
            case "C2" -> 6;
            default -> 50;
        };
    }

    private static String escapeLikePrefix(String input) {
        return input
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
    }

    private void bindEntryParameters(PreparedStatement statement, DictionaryEntry entry) throws SQLException {
        statement.setString(1, entry.entryKey());
        statement.setString(2, entry.language().name());
        statement.setString(3, entry.term());
        statement.setString(4, entry.reading());
        statement.setString(5, entry.furigana());
        statement.setString(6, entry.ipa());
        statement.setString(7, entry.hanViet());
        statement.setString(8, entry.partOfSpeech());
        statement.setString(9, entry.level());
        statement.setString(10, writeStringList(entry.meaningsVi()));
        statement.setString(11, writeStringList(entry.meaningsEn()));
        statement.setString(12, String.join("; ", entry.meaningsVi()));
        statement.setString(13, String.join("; ", entry.meaningsEn()));
        statement.setString(14, entry.exampleSentence());
        statement.setString(15, entry.exampleReading());
        statement.setString(16, entry.exampleMeaningVi());
        statement.setString(17, entry.exampleMeaningEn());
        statement.setString(18, entry.readingHiragana());
        statement.setString(19, entry.collapsedKanaKey());
        statement.setString(20, entry.compactRomajiKey());
        statement.setString(21, writeStringList(entry.kanjiChars()));
    }

    private DictionaryEntry mapRow(ResultSet rs) throws SQLException {
        return new DictionaryEntry(
                rs.getString("entry_key"),
                DictionaryLanguage.valueOf(rs.getString("language")),
                rs.getString("term"),
                rs.getString("reading"),
                rs.getString("furigana"),
                rs.getString("ipa"),
                rs.getString("han_viet"),
                rs.getString("part_of_speech"),
                rs.getString("level"),
                readStringList(rs.getString("meanings_vi_json")),
                readStringList(rs.getString("meanings_en_json")),
                rs.getString("example_sentence"),
                rs.getString("example_reading"),
                rs.getString("example_meaning_vi"),
                rs.getString("example_meaning_en"),
                rs.getString("reading_hiragana"),
                rs.getString("collapsed_kana_key"),
                rs.getString("compact_romaji_key"),
                readStringList(rs.getString("kanji_chars_json"))
        );
    }

    private String writeStringList(List<String> values) {
        try {
            return objectMapper.writeValueAsString(values == null ? List.of() : values);
        } catch (JsonProcessingException exception) {
            throw new PersistenceException("Failed to serialize dictionary list field to JSON", exception);
        }
    }

    private List<String> readStringList(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            List<String> parsed = objectMapper.readValue(json, STRING_LIST_TYPE);
            return parsed == null ? List.of() : parsed;
        } catch (JsonProcessingException exception) {
            throw new PersistenceException("Failed to deserialize dictionary list field from JSON", exception);
        }
    }

    private static void rollbackQuietly(Connection connection, SQLException originalException) {
        try {
            connection.rollback();
        } catch (SQLException rollbackException) {
            originalException.addSuppressed(rollbackException);
        }
    }
}
