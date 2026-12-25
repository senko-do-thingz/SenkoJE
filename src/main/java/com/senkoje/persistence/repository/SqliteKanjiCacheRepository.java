package com.senkoje.persistence.repository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.senkoje.domain.model.KanjiDataSource;
import com.senkoje.domain.model.KanjiInfo;
import com.senkoje.domain.repository.KanjiCacheRepository;
import com.senkoje.domain.repository.PersistenceException;
import com.senkoje.persistence.sqlite.SqliteConnectionManager;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Triển khai SQLite cho kho lưu trữ bộ nhớ đệm siêu dữ liệu chữ Hán (bảng kanji_cache),
 * lưu trọn vẹn bộ thủ chính Khang Hi, danh sách thành phần KRADFILE, dữ liệu tiếng Việt và đường dẫn nét viết SVG.
 */
public class SqliteKanjiCacheRepository implements KanjiCacheRepository {

    private static final TypeReference<List<String>> STRING_LIST_TYPE = new TypeReference<>() {
    };

    private static final String SELECT_COLUMNS = """
            kanji_char, strokes, jlpt_level, grade,
            radicals_json, onyomi_json, kunyomi_json, meanings_json,
            source, fetched_at,
            main_radical_number, components_json, han_viet_json,
            radicals_vi_json, meanings_vi_json, stroke_paths_json
            """;

    private final SqliteConnectionManager connectionManager;
    private final ObjectMapper objectMapper;

    /**
     * Khởi tạo kho lưu trữ bộ nhớ đệm Kanji với trình quản lý kết nối SQLite.
     *
     * @param connectionManager trình quản lý kết nối SQLite
     */
    public SqliteKanjiCacheRepository(SqliteConnectionManager connectionManager) {
        this.connectionManager = Objects.requireNonNull(connectionManager, "connectionManager must not be null");
        this.objectMapper = new ObjectMapper();
    }

    @Override
    public Optional<KanjiInfo> findByKanji(String kanjiChar) {
        if (kanjiChar == null || kanjiChar.isBlank()) {
            return Optional.empty();
        }
        String sql = "SELECT " + SELECT_COLUMNS + " FROM kanji_cache WHERE kanji_char = ?";
        try (Connection connection = connectionManager.openConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, kanjiChar.trim());
            try (ResultSet rs = statement.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                return Optional.of(mapRow(rs));
            }
        } catch (SQLException exception) {
            throw new PersistenceException("Failed to read kanji cache entry for " + kanjiChar, exception);
        }
    }

    @Override
    public void save(KanjiInfo kanjiInfo) {
        Objects.requireNonNull(kanjiInfo, "kanjiInfo must not be null");
        String sql = """
                INSERT INTO kanji_cache (
                    kanji_char, strokes, jlpt_level, grade,
                    radicals_json, onyomi_json, kunyomi_json, meanings_json,
                    source, fetched_at,
                    main_radical_number, components_json, han_viet_json,
                    radicals_vi_json, meanings_vi_json, stroke_paths_json
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(kanji_char) DO UPDATE SET
                    strokes = excluded.strokes,
                    jlpt_level = excluded.jlpt_level,
                    grade = excluded.grade,
                    radicals_json = excluded.radicals_json,
                    onyomi_json = excluded.onyomi_json,
                    kunyomi_json = excluded.kunyomi_json,
                    meanings_json = excluded.meanings_json,
                    source = excluded.source,
                    fetched_at = excluded.fetched_at,
                    main_radical_number = excluded.main_radical_number,
                    components_json = excluded.components_json,
                    han_viet_json = excluded.han_viet_json,
                    radicals_vi_json = excluded.radicals_vi_json,
                    meanings_vi_json = excluded.meanings_vi_json,
                    stroke_paths_json = excluded.stroke_paths_json
                """;
        Instant fetchedAt = kanjiInfo.fetchedAt() == null ? Instant.now() : kanjiInfo.fetchedAt();
        // Lưu nguồn là ONLINE_CACHE để lần đọc sau biết rõ bản ghi đến từ bộ nhớ đệm SQLite cục bộ
        KanjiDataSource storedSource = kanjiInfo.source() == KanjiDataSource.ONLINE_API
                ? KanjiDataSource.ONLINE_CACHE
                : kanjiInfo.source();

        try (Connection connection = connectionManager.openConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, kanjiInfo.kanji());
            statement.setInt(2, kanjiInfo.strokes());
            setNullableInteger(statement, 3, kanjiInfo.jlptLevel());
            setNullableInteger(statement, 4, kanjiInfo.grade());
            statement.setString(5, writeStringList(kanjiInfo.radicals()));
            statement.setString(6, writeStringList(kanjiInfo.onyomi()));
            statement.setString(7, writeStringList(kanjiInfo.kunyomi()));
            statement.setString(8, writeStringList(kanjiInfo.meanings()));
            statement.setString(9, storedSource.name());
            statement.setString(10, fetchedAt.toString());
            setNullableInteger(statement, 11, kanjiInfo.mainRadicalNumber());
            statement.setString(12, writeStringList(kanjiInfo.components()));
            statement.setString(13, writeStringList(kanjiInfo.hanViet()));
            statement.setString(14, writeStringList(kanjiInfo.radicalsVi()));
            statement.setString(15, writeStringList(kanjiInfo.meaningsVi()));
            statement.setString(16, writeStringList(kanjiInfo.strokePaths()));
            statement.executeUpdate();
        } catch (SQLException exception) {
            throw new PersistenceException("Failed to save kanji cache entry for " + kanjiInfo.kanji(), exception);
        }
    }

    @Override
    public boolean deleteByKanji(String kanjiChar) {
        if (kanjiChar == null || kanjiChar.isBlank()) {
            return false;
        }
        String sql = "DELETE FROM kanji_cache WHERE kanji_char = ?";
        try (Connection connection = connectionManager.openConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, kanjiChar.trim());
            return statement.executeUpdate() > 0;
        } catch (SQLException exception) {
            throw new PersistenceException("Failed to delete kanji cache entry for " + kanjiChar, exception);
        }
    }

    @Override
    public List<KanjiInfo> findAll() {
        String sql = "SELECT " + SELECT_COLUMNS + " FROM kanji_cache ORDER BY fetched_at DESC";
        List<KanjiInfo> results = new ArrayList<>();
        try (Connection connection = connectionManager.openConnection();
             PreparedStatement statement = connection.prepareStatement(sql);
             ResultSet rs = statement.executeQuery()) {
            while (rs.next()) {
                results.add(mapRow(rs));
            }
            return List.copyOf(results);
        } catch (SQLException exception) {
            throw new PersistenceException("Failed to list cached kanji entries", exception);
        }
    }

    @Override
    public long countCached() {
        String sql = "SELECT COUNT(*) FROM kanji_cache";
        try (Connection connection = connectionManager.openConnection();
             PreparedStatement statement = connection.prepareStatement(sql);
             ResultSet rs = statement.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        } catch (SQLException exception) {
            throw new PersistenceException("Failed to count kanji cache entries", exception);
        }
    }

    private KanjiInfo mapRow(ResultSet rs) throws SQLException {
        String kanji = rs.getString("kanji_char");
        int strokes = rs.getInt("strokes");
        Integer jlptLevel = getNullableInteger(rs, "jlpt_level");
        Integer grade = getNullableInteger(rs, "grade");
        List<String> radicals = readStringList(rs.getString("radicals_json"));
        List<String> onyomi = readStringList(rs.getString("onyomi_json"));
        List<String> kunyomi = readStringList(rs.getString("kunyomi_json"));
        List<String> meanings = readStringList(rs.getString("meanings_json"));
        KanjiDataSource source = parseSource(rs.getString("source"));
        String fetchedAtRaw = rs.getString("fetched_at");
        Instant fetchedAt = (fetchedAtRaw == null || fetchedAtRaw.isBlank())
                ? null
                : Instant.parse(fetchedAtRaw);

        Integer rawMainRadical = getNullableInteger(rs, "main_radical_number");
        Integer mainRadicalNumber = (rawMainRadical != null && rawMainRadical >= 1 && rawMainRadical <= 214)
                ? rawMainRadical
                : null;
        List<String> components = readStringList(rs.getString("components_json"));
        List<String> hanViet = readStringList(rs.getString("han_viet_json"));
        List<String> radicalsVi = readStringList(rs.getString("radicals_vi_json"));
        List<String> meaningsVi = readStringList(rs.getString("meanings_vi_json"));
        List<String> strokePaths = readStringList(rs.getString("stroke_paths_json"));

        return new KanjiInfo(
                kanji,
                strokes,
                jlptLevel,
                grade,
                radicals,
                onyomi,
                kunyomi,
                meanings,
                source,
                fetchedAt,
                strokePaths,
                hanViet,
                radicalsVi,
                meaningsVi,
                mainRadicalNumber,
                components
        );
    }

    private KanjiDataSource parseSource(String raw) {
        if (raw == null || raw.isBlank()) {
            return KanjiDataSource.ONLINE_CACHE;
        }
        try {
            return KanjiDataSource.valueOf(raw.trim());
        } catch (IllegalArgumentException exception) {
            return KanjiDataSource.ONLINE_CACHE;
        }
    }

    private String writeStringList(List<String> values) {
        try {
            return objectMapper.writeValueAsString(values == null ? List.of() : values);
        } catch (JsonProcessingException exception) {
            throw new PersistenceException("Failed to serialize kanji list field to JSON", exception);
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
            throw new PersistenceException("Failed to deserialize kanji list field from JSON", exception);
        }
    }

    private static void setNullableInteger(PreparedStatement statement, int index, Integer value) throws SQLException {
        if (value == null) {
            statement.setNull(index, Types.INTEGER);
        } else {
            statement.setInt(index, value);
        }
    }

    private static Integer getNullableInteger(ResultSet rs, String column) throws SQLException {
        int value = rs.getInt(column);
        return rs.wasNull() ? null : value;
    }
}
