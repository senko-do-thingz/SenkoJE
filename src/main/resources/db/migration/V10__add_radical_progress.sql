-- Bảng theo dõi tiến độ học tập và lịch sử xem gần đây của 214 bộ thủ Khang Hy
CREATE TABLE radical_progress (
    radical_number INTEGER PRIMARY KEY CHECK (radical_number BETWEEN 1 AND 214),
    status TEXT NOT NULL DEFAULT 'UNLEARNED' CHECK (status IN ('UNLEARNED', 'LEARNING', 'MASTERED')),
    last_viewed_at TEXT,
    updated_at TEXT NOT NULL
);

-- Chỉ mục phục vụ truy vấn danh sách bộ thủ mở xem gần nhất trên bảng tổng quan Bento
CREATE INDEX idx_radical_progress_last_viewed_at
    ON radical_progress(last_viewed_at DESC);
