-- Bảng lưu trữ thư mục nhóm bộ thẻ (hỗ trợ phạm vi ngôn ngữ JA, EN hoặc ALL dùng chung)
CREATE TABLE folders (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    name TEXT NOT NULL,
    description TEXT,
    target_language TEXT NOT NULL DEFAULT 'ALL' CHECK (target_language IN ('JA', 'EN', 'ALL')),
    sort_order INTEGER NOT NULL DEFAULT 0,
    created_at TEXT NOT NULL,
    updated_at TEXT NOT NULL
);

-- Chỉ mục tối ưu truy vấn danh sách thư mục theo phạm vi ngôn ngữ và thứ tự sắp xếp
CREATE INDEX idx_folders_lang_sort
ON folders(target_language, sort_order, id);

-- Bảng liên kết nhiều-nhiều (N-N) giữa thư mục và bộ thẻ, tự động xóa liên kết khi xóa thư mục hoặc bộ thẻ
CREATE TABLE deck_folders (
    folder_id INTEGER NOT NULL REFERENCES folders(id) ON DELETE CASCADE,
    deck_id INTEGER NOT NULL REFERENCES decks(id) ON DELETE CASCADE,
    sort_order INTEGER NOT NULL DEFAULT 0,
    added_at TEXT NOT NULL,
    PRIMARY KEY (folder_id, deck_id)
);

-- Chỉ mục tra cứu nhanh danh sách thư mục chứa một bộ thẻ cụ thể
CREATE INDEX idx_deck_folders_deck
ON deck_folders(deck_id);
