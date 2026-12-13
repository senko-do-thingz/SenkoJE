-- Lưu bộ nhớ đệm siêu dữ liệu chữ Hán cục bộ (ưu tiên ngoại tuyến và lưu đệm kết quả API tùy chọn)
CREATE TABLE kanji_cache (
    kanji_char TEXT PRIMARY KEY,
    strokes INTEGER NOT NULL,
    jlpt_level INTEGER,
    grade INTEGER,
    radicals_json TEXT NOT NULL,
    onyomi_json TEXT NOT NULL,
    kunyomi_json TEXT NOT NULL,
    meanings_json TEXT NOT NULL,
    source TEXT NOT NULL,
    fetched_at TEXT NOT NULL
);
