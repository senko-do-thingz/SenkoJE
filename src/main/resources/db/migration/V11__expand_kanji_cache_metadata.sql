-- Mở rộng bảng kanji_cache để lưu trọn vẹn bộ thủ chính Khang Hi, thành phần cấu tạo,
-- dữ liệu song ngữ Việt/Anh (Hán-Việt, bộ thủ tiếng Việt, nghĩa tiếng Việt) và đường dẫn nét viết SVG.
ALTER TABLE kanji_cache ADD COLUMN main_radical_number INTEGER;
ALTER TABLE kanji_cache ADD COLUMN components_json TEXT NOT NULL DEFAULT '[]';
ALTER TABLE kanji_cache ADD COLUMN han_viet_json TEXT NOT NULL DEFAULT '[]';
ALTER TABLE kanji_cache ADD COLUMN radicals_vi_json TEXT NOT NULL DEFAULT '[]';
ALTER TABLE kanji_cache ADD COLUMN meanings_vi_json TEXT NOT NULL DEFAULT '[]';
ALTER TABLE kanji_cache ADD COLUMN stroke_paths_json TEXT NOT NULL DEFAULT '[]';
