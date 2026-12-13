package com.senkoje.persistence.repository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.senkoje.domain.model.DictionaryEntry;
import com.senkoje.domain.model.DictionaryLanguage;
import com.senkoje.domain.repository.DictionaryOnlineCacheRepository;
import com.senkoje.domain.repository.PersistenceException;
import com.senkoje.infrastructure.dictionary.OfflineDictionaryDatasetLoader;
import com.senkoje.infrastructure.nlp.KanaConverter;
import com.senkoje.infrastructure.nlp.RomajiSearchNormalizer;
import com.senkoje.persistence.sqlite.SqliteConnectionManager;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Triển khai SQLite cho bộ nhớ đệm tra cứu từ điển trực tuyến tùy chọn (bảng dictionary_online_cache).
 */
public class SqliteDictionaryOnlineCacheRepository implements DictionaryOnlineCacheRepository {

    private static final TypeReference<List<String>> STRING_LIST_TYPE = new TypeReference<>() {
    };

    private final SqliteConnectionManager connectionManager;
    private final ObjectMapper objectMapper;

    /**
     * Khởi tạo kho lưu trữ bộ nhớ đệm từ điển trực tuyến SQLite.
     *
     * @param connectionManager trình quản lý kết nối SQLite
     */
    public SqliteDictionaryOnlineCacheRepository(SqliteConnectionManager connectionManager) {
        this.connectionManager = Objects.requireNonNull(connectionManager, "connectionManager must not be null");
        this.objectMapper = new ObjectMapper();
    }

    @Override
    public List<DictionaryEntry> findByLanguageAndQuery(DictionaryLanguage language, String normalizedQuery) {
        if (language == null || normalizedQuery == null || normalizedQuery.isBlank()) {
            return List.of();
        }
        String queryKey = normalizeQueryKey(normalizedQuery);
        String sql = """
                SELECT entry_key, language, term, reading, furigana, ipa, han_viet,
                       part_of_speech, level, meanings_vi_json, meanings_en_json,
                       example_sentence, example_reading, example_meaning_vi, example_meaning_en
                FROM dictionary_online_cache
                WHERE language = ? AND query_normalized = ?
                ORDER BY cache_key ASC
                """;
        try (Connection connection = connectionManager.openConnection();
             PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, language.name());
            ps.setString(2, queryKey);
            try (ResultSet rs = ps.executeQuery()) {
                List<DictionaryEntry> entries = new ArrayList<>();
                while (rs.next()) {
                    entries.add(mapRow(rs));
                }
                return List.copyOf(entries);
            }
        } catch (SQLException exception) {
            throw new PersistenceException("Failed to read dictionary online cache", exception);
        }
    }

    @Override
    public void saveEntries(
            DictionaryLanguage language,
            String normalizedQuery,
            List<DictionaryEntry> entries,
            String sourceProvider,
            Instant fetchedAt
    ) {
        Objects.requireNonNull(language, "language must not be null");
        Objects.requireNonNull(fetchedAt, "fetchedAt must not be null");
        if (normalizedQuery == null || normalizedQuery.isBlank() || entries == null || entries.isEmpty()) {
            return;
        }
        String queryKey = normalizeQueryKey(normalizedQuery);
        String provider = (sourceProvider == null || sourceProvider.isBlank()) ? "online" : sourceProvider.trim();

        String sql = """
                INSERT INTO dictionary_online_cache (
                    cache_key, language, query_normalized, entry_key, term, reading, furigana, ipa, han_viet,
                    part_of_speech, level, meanings_vi_json, meanings_en_json,
                    example_sentence, example_reading, example_meaning_vi, example_meaning_en,
                    source_provider, fetched_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(cache_key) DO UPDATE SET
                    term = excluded.term,
                    reading = excluded.reading,
                    furigana = excluded.furigana,
                    ipa = excluded.ipa,
                    han_viet = excluded.han_viet,
                    part_of_speech = excluded.part_of_speech,
                    level = excluded.level,
                    meanings_vi_json = excluded.meanings_vi_json,
                    meanings_en_json = excluded.meanings_en_json,
                    example_sentence = excluded.example_sentence,
                    example_reading = excluded.example_reading,
                    example_meaning_vi = excluded.example_meaning_vi,
                    example_meaning_en = excluded.example_meaning_en,
                    source_provider = excluded.source_provider,
                    fetched_at = excluded.fetched_at
                """;
        try (Connection connection = connectionManager.openConnection()) {
            boolean previousAutoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                int idx = 0;
                for (DictionaryEntry entry : entries) {
                    String cacheKey = language.name() + ":" + queryKey + ":" + String.format(Locale.ROOT, "%02d", idx++) + ":" + entry.entryKey();
                    ps.setString(1, cacheKey);
                    ps.setString(2, language.name());
                    ps.setString(3, queryKey);
                    ps.setString(4, entry.entryKey());
                    ps.setString(5, entry.term());
                    ps.setString(6, entry.reading());
                    ps.setString(7, entry.furigana());
                    ps.setString(8, entry.ipa());
                    ps.setString(9, entry.hanViet());
                    ps.setString(10, entry.partOfSpeech());
                    ps.setString(11, entry.level());
                    ps.setString(12, toJson(entry.meaningsVi()));
                    ps.setString(13, toJson(entry.meaningsEn()));
                    ps.setString(14, entry.exampleSentence());
                    ps.setString(15, entry.exampleReading());
                    ps.setString(16, entry.exampleMeaningVi());
                    ps.setString(17, entry.exampleMeaningEn());
                    ps.setString(18, provider);
                    ps.setString(19, fetchedAt.toString());
                    ps.addBatch();
                }
                ps.executeBatch();
                connection.commit();
            } catch (SQLException exception) {
                try {
                    connection.rollback();
                } catch (SQLException rollbackEx) {
                    exception.addSuppressed(rollbackEx);
                }
                throw exception;
            } finally {
                connection.setAutoCommit(previousAutoCommit);
            }
        } catch (SQLException exception) {
            throw new PersistenceException("Failed to save dictionary online cache entries", exception);
        }
    }

    @Override
    public long countCachedEntries() {
        String sql = "SELECT COUNT(*) FROM dictionary_online_cache";
        try (Connection connection = connectionManager.openConnection();
             PreparedStatement ps = connection.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        } catch (SQLException exception) {
            throw new PersistenceException("Failed to count dictionary online cache entries", exception);
        }
    }

    private DictionaryEntry mapRow(ResultSet rs) throws SQLException {
        DictionaryLanguage language = DictionaryLanguage.valueOf(rs.getString("language"));
        String term = safe(rs.getString("term"));
        String reading = safe(rs.getString("reading"));
        String readingHira = "";
        String collapsedKana = "";
        String compactRomaji = "";
        List<String> kanjiChars = List.of();
        if (language == DictionaryLanguage.JA) {
            String kanaSource = reading.isEmpty() ? term : reading;
            readingHira = KanaConverter.katakanaToHiragana(kanaSource);
            collapsedKana = RomajiSearchNormalizer.collapseLongVowelsKana(readingHira);
            compactRomaji = RomajiSearchNormalizer.toNormalizedCompactRomajiKey(readingHira);
            kanjiChars = OfflineDictionaryDatasetLoader.extractUniqueKanji(term);
        }
        return new DictionaryEntry(
                rs.getString("entry_key"),
                language,
                term,
                reading,
                safe(rs.getString("furigana")),
                safe(rs.getString("ipa")),
                safe(rs.getString("han_viet")),
                safe(rs.getString("part_of_speech")),
                safe(rs.getString("level")),
                fromJson(rs.getString("meanings_vi_json")),
                fromJson(rs.getString("meanings_en_json")),
                safe(rs.getString("example_sentence")),
                safe(rs.getString("example_reading")),
                safe(rs.getString("example_meaning_vi")),
                safe(rs.getString("example_meaning_en")),
                readingHira,
                collapsedKana,
                compactRomaji,
                kanjiChars
        );
    }

    private String toJson(List<String> values) {
        try {
            return objectMapper.writeValueAsString(values == null ? List.of() : values);
        } catch (JsonProcessingException exception) {
            return "[]";
        }
    }

    private List<String> fromJson(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, STRING_LIST_TYPE);
        } catch (JsonProcessingException exception) {
            return List.of();
        }
    }

    private static String normalizeQueryKey(String query) {
        return query.trim().toLowerCase(Locale.ROOT);
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }
}
