-- Bảng lưu đệm cục bộ các kết quả tra cứu từ điển trực tuyến tùy chọn (Jisho / Free Dictionary API)
-- Tách biệt hoàn toàn với dictionary_entries để nâng cấp bộ từ điển ngoại tuyến không làm mất dữ liệu đã lưu đệm
CREATE TABLE dictionary_online_cache (
    cache_key TEXT PRIMARY KEY,
    language TEXT NOT NULL CHECK (language IN ('JA', 'EN')),
    query_normalized TEXT NOT NULL,
    entry_key TEXT NOT NULL,
    term TEXT NOT NULL,
    reading TEXT,
    furigana TEXT,
    ipa TEXT,
    han_viet TEXT,
    part_of_speech TEXT,
    level TEXT,
    meanings_vi_json TEXT NOT NULL,
    meanings_en_json TEXT NOT NULL,
    example_sentence TEXT,
    example_reading TEXT,
    example_meaning_vi TEXT,
    example_meaning_en TEXT,
    source_provider TEXT NOT NULL,
    fetched_at TEXT NOT NULL
);

-- Chỉ mục tra cứu nhanh theo ngôn ngữ và từ khóa đã chuẩn hóa
CREATE INDEX idx_dictionary_online_cache_lang_query
    ON dictionary_online_cache(language, query_normalized);
