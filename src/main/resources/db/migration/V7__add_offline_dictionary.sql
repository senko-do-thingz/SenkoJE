-- Lưu siêu dữ liệu phiên bản các bộ từ điển ngoại tuyến để nạp lặp lại an toàn (idempotent)
CREATE TABLE dictionary_metadata (
    dataset_key TEXT PRIMARY KEY,
    dataset_version TEXT NOT NULL,
    entry_count INTEGER NOT NULL DEFAULT 0,
    updated_at TEXT NOT NULL
);

-- Lưu toàn bộ mục từ của từ điển song ngữ ngoại tuyến (JA và EN) kèm khóa tìm kiếm đã chuẩn hóa
CREATE TABLE dictionary_entries (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    entry_key TEXT NOT NULL UNIQUE,
    language TEXT NOT NULL CHECK (language IN ('JA', 'EN')),
    term TEXT NOT NULL,
    reading TEXT NOT NULL DEFAULT '',
    furigana TEXT NOT NULL DEFAULT '',
    ipa TEXT NOT NULL DEFAULT '',
    han_viet TEXT NOT NULL DEFAULT '',
    part_of_speech TEXT NOT NULL DEFAULT '',
    level TEXT NOT NULL DEFAULT '',
    meanings_vi_json TEXT NOT NULL,
    meanings_en_json TEXT NOT NULL,
    meanings_vi TEXT NOT NULL DEFAULT '',
    meanings_en TEXT NOT NULL DEFAULT '',
    example_sentence TEXT NOT NULL DEFAULT '',
    example_reading TEXT NOT NULL DEFAULT '',
    example_meaning_vi TEXT NOT NULL DEFAULT '',
    example_meaning_en TEXT NOT NULL DEFAULT '',
    reading_hiragana TEXT NOT NULL DEFAULT '',
    collapsed_kana_key TEXT NOT NULL DEFAULT '',
    compact_romaji_key TEXT NOT NULL DEFAULT '',
    kanji_chars_json TEXT NOT NULL DEFAULT '[]'
);

-- Các chỉ mục tăng tốc tra cứu chính xác, tiền tố và lọc theo ngôn ngữ/trình độ
CREATE INDEX idx_dictionary_entries_language_level
    ON dictionary_entries(language, level);

CREATE INDEX idx_dictionary_entries_language_term
    ON dictionary_entries(language, term);

CREATE INDEX idx_dictionary_entries_language_term_nocase
    ON dictionary_entries(language, term COLLATE NOCASE);

CREATE INDEX idx_dictionary_entries_language_reading_hiragana
    ON dictionary_entries(language, reading_hiragana);

CREATE INDEX idx_dictionary_entries_language_collapsed_kana
    ON dictionary_entries(language, collapsed_kana_key);

CREATE INDEX idx_dictionary_entries_language_compact_romaji
    ON dictionary_entries(language, compact_romaji_key);

-- Bảng ảo SQLite FTS5 tăng tốc tìm kiếm toàn văn theo nghĩa tiếng Việt, nghĩa tiếng Anh và khóa chuẩn hóa
CREATE VIRTUAL TABLE dictionary_entries_fts USING fts5(
    term,
    reading,
    han_viet,
    meanings_vi,
    meanings_en,
    collapsed_kana_key,
    compact_romaji_key,
    content='dictionary_entries',
    content_rowid='id',
    tokenize='unicode61'
);

-- Trigger đồng bộ tự động bảng ảo FTS5 khi thêm, xóa hoặc cập nhật mục từ
CREATE TRIGGER trg_dictionary_entries_ai AFTER INSERT ON dictionary_entries BEGIN
    INSERT INTO dictionary_entries_fts(
        rowid,
        term,
        reading,
        han_viet,
        meanings_vi,
        meanings_en,
        collapsed_kana_key,
        compact_romaji_key
    )
    VALUES (
        new.id,
        new.term,
        new.reading,
        new.han_viet,
        new.meanings_vi,
        new.meanings_en,
        new.collapsed_kana_key,
        new.compact_romaji_key
    );
END;

CREATE TRIGGER trg_dictionary_entries_ad AFTER DELETE ON dictionary_entries BEGIN
    INSERT INTO dictionary_entries_fts(
        dictionary_entries_fts,
        rowid,
        term,
        reading,
        han_viet,
        meanings_vi,
        meanings_en,
        collapsed_kana_key,
        compact_romaji_key
    )
    VALUES (
        'delete',
        old.id,
        old.term,
        old.reading,
        old.han_viet,
        old.meanings_vi,
        old.meanings_en,
        old.collapsed_kana_key,
        old.compact_romaji_key
    );
END;

CREATE TRIGGER trg_dictionary_entries_au AFTER UPDATE ON dictionary_entries BEGIN
    INSERT INTO dictionary_entries_fts(
        dictionary_entries_fts,
        rowid,
        term,
        reading,
        han_viet,
        meanings_vi,
        meanings_en,
        collapsed_kana_key,
        compact_romaji_key
    )
    VALUES (
        'delete',
        old.id,
        old.term,
        old.reading,
        old.han_viet,
        old.meanings_vi,
        old.meanings_en,
        old.collapsed_kana_key,
        old.compact_romaji_key
    );
    INSERT INTO dictionary_entries_fts(
        rowid,
        term,
        reading,
        han_viet,
        meanings_vi,
        meanings_en,
        collapsed_kana_key,
        compact_romaji_key
    )
    VALUES (
        new.id,
        new.term,
        new.reading,
        new.han_viet,
        new.meanings_vi,
        new.meanings_en,
        new.collapsed_kana_key,
        new.compact_romaji_key
    );
END;
