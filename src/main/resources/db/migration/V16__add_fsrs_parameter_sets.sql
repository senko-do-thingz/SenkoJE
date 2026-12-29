-- V16: Thêm bảng lưu trữ các bộ tham số FSRS-6 cá nhân hóa theo từng ngôn ngữ học (JA / EN)
-- Giá trị mặc định không lưu trong bảng; không có bản ghi is_active = 1 nghĩa là dùng FsrsParameters.defaults()

CREATE TABLE fsrs_parameter_sets (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    target_language TEXT NOT NULL CHECK (target_language IN ('JA', 'EN')),
    parameter_version TEXT NOT NULL UNIQUE,
    weights TEXT NOT NULL,
    source TEXT NOT NULL CHECK (source IN ('OPTIMIZED', 'MANUAL_IMPORT')),
    review_count INTEGER NOT NULL CHECK (review_count >= 0),
    card_count INTEGER NOT NULL CHECK (card_count >= 0),
    log_loss_before REAL,
    log_loss_after REAL,
    rmse_before REAL,
    rmse_after REAL,
    is_active INTEGER NOT NULL DEFAULT 0 CHECK (is_active IN (0, 1)),
    created_at TEXT NOT NULL
);

CREATE UNIQUE INDEX idx_fsrs_parameter_sets_active
    ON fsrs_parameter_sets(target_language) WHERE is_active = 1;

CREATE INDEX idx_fsrs_parameter_sets_lang_created
    ON fsrs_parameter_sets(target_language, created_at DESC);
