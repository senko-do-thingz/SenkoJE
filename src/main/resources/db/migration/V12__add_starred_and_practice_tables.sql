-- Bổ sung cột đánh dấu sao cho thẻ học tập và chỉ mục lọc nhanh theo bộ thẻ
ALTER TABLE cards
ADD COLUMN starred INTEGER NOT NULL DEFAULT 0 CHECK (starred IN (0, 1));

CREATE INDEX idx_cards_deck_starred
ON cards(deck_id, starred);

-- Sửa chữa dữ liệu thẻ NEW cũ bị gán due_at khác NULL để tránh hiển thị nhầm là thẻ đến hạn ôn tập
UPDATE review_states
SET due_at = NULL
WHERE state = 'NEW' AND due_at IS NOT NULL;

-- Lưu lịch sử các phiên luyện tập đa chế độ (Flashcards tự do, Learn, Test, Match) tách biệt với lịch FSRS-6
CREATE TABLE practice_sessions (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    deck_id INTEGER REFERENCES decks(id) ON DELETE SET NULL,
    target_language TEXT NOT NULL CHECK (target_language IN ('JA', 'EN')),
    study_mode TEXT NOT NULL CHECK (study_mode IN ('FREE_FLASHCARD', 'LEARN', 'TEST', 'MATCH')),
    card_scope TEXT NOT NULL CHECK (card_scope IN ('FSRS_DUE', 'ALL_ACTIVE', 'STARRED_ONLY', 'UNMASTERED_ONLY')),
    prompt_direction TEXT NOT NULL CHECK (prompt_direction IN ('TERM_TO_MEANING', 'MEANING_TO_TERM', 'TERM_TO_READING', 'AUDIO_TO_TERM')),
    total_items INTEGER NOT NULL CHECK (total_items >= 0),
    correct_items INTEGER NOT NULL CHECK (correct_items >= 0),
    score_percent REAL NOT NULL CHECK (score_percent >= 0.0 AND score_percent <= 100.0),
    duration_ms INTEGER NOT NULL CHECK (duration_ms >= 0),
    started_at TEXT NOT NULL,
    completed_at TEXT NOT NULL
);

-- Tạo các chỉ mục tối ưu truy vấn phiên luyện tập theo ngôn ngữ, bộ thẻ, chế độ và thành tích Match tốt nhất
CREATE INDEX idx_practice_sessions_lang_completed
ON practice_sessions(target_language, completed_at);

CREATE INDEX idx_practice_sessions_deck_mode
ON practice_sessions(deck_id, study_mode);

CREATE INDEX idx_practice_sessions_match_best
ON practice_sessions(deck_id, study_mode, duration_ms);

-- Lưu tiến độ nắm vững ngắn hạn của từng thẻ trong chế độ Learn (0: chưa học, 1: quen thuộc, 2: hoàn thành Learn)
CREATE TABLE card_learn_progress (
    card_id INTEGER PRIMARY KEY REFERENCES cards(id) ON DELETE CASCADE,
    stage INTEGER NOT NULL DEFAULT 0 CHECK (stage IN (0, 1, 2)),
    consecutive_correct INTEGER NOT NULL DEFAULT 0 CHECK (consecutive_correct >= 0),
    total_attempts INTEGER NOT NULL DEFAULT 0 CHECK (total_attempts >= 0),
    total_correct INTEGER NOT NULL DEFAULT 0 CHECK (total_correct >= 0),
    last_practiced_at TEXT,
    updated_at TEXT NOT NULL
);
