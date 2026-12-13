-- Bảng theo dõi các gói học liệu tích hợp sẵn đã được cài đặt vào cơ sở dữ liệu người dùng
CREATE TABLE installed_curriculum_packs (
    pack_id TEXT PRIMARY KEY,
    pack_version TEXT NOT NULL,
    deck_id INTEGER NOT NULL,
    installed_card_count INTEGER NOT NULL CHECK (installed_card_count >= 0),
    installed_at TEXT NOT NULL,
    FOREIGN KEY (deck_id) REFERENCES decks(id) ON DELETE CASCADE
);

-- Chỉ mục hỗ trợ tra cứu nhanh theo bộ thẻ mục tiêu
CREATE INDEX idx_installed_curriculum_packs_deck_id
    ON installed_curriculum_packs(deck_id);
