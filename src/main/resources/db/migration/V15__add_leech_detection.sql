-- V15: Bổ sung tính năng phát hiện thẻ khó nhớ (leech detection) theo từng bộ thẻ
-- Thêm ngưỡng số lần quên và hành động xử lý vào deck_settings, cùng dấu thời gian đánh dấu leech trên bảng cards

ALTER TABLE deck_settings
    ADD COLUMN leech_threshold INTEGER NOT NULL DEFAULT 8 CHECK (leech_threshold BETWEEN 0 AND 99);

ALTER TABLE deck_settings
    ADD COLUMN leech_action TEXT NOT NULL DEFAULT 'TAG_ONLY' CHECK (leech_action IN ('TAG_ONLY', 'SUSPEND'));

ALTER TABLE cards
    ADD COLUMN leech_flagged_at TEXT;

CREATE INDEX idx_cards_deck_leech ON cards(deck_id, leech_flagged_at);
