-- Tái tạo bảng practice_sessions để mở rộng ràng buộc CHECK cho study_mode (CONJUGATION, LISTENING)
-- và prompt_direction (DICTIONARY_TO_FORM, AUDIO_TO_SENTENCE, AUDIO_TO_MEANING)
CREATE TABLE practice_sessions_new (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    deck_id INTEGER REFERENCES decks(id) ON DELETE SET NULL,
    target_language TEXT NOT NULL CHECK (target_language IN ('JA', 'EN')),
    study_mode TEXT NOT NULL CHECK (study_mode IN ('FREE_FLASHCARD', 'LEARN', 'TEST', 'MATCH', 'CONJUGATION', 'LISTENING')),
    card_scope TEXT NOT NULL CHECK (card_scope IN ('FSRS_DUE', 'ALL_ACTIVE', 'STARRED_ONLY', 'UNMASTERED_ONLY')),
    prompt_direction TEXT NOT NULL CHECK (prompt_direction IN (
        'TERM_TO_MEANING',
        'MEANING_TO_TERM',
        'TERM_TO_READING',
        'AUDIO_TO_TERM',
        'DICTIONARY_TO_FORM',
        'AUDIO_TO_SENTENCE',
        'AUDIO_TO_MEANING'
    )),
    total_items INTEGER NOT NULL CHECK (total_items >= 0),
    correct_items INTEGER NOT NULL CHECK (correct_items >= 0),
    score_percent REAL NOT NULL CHECK (score_percent >= 0.0 AND score_percent <= 100.0),
    duration_ms INTEGER NOT NULL CHECK (duration_ms >= 0),
    started_at TEXT NOT NULL,
    completed_at TEXT NOT NULL
);

-- Sao chép toàn bộ dữ liệu lịch sử phiên luyện tập hiện có với danh sách cột tường minh
INSERT INTO practice_sessions_new (
    id,
    deck_id,
    target_language,
    study_mode,
    card_scope,
    prompt_direction,
    total_items,
    correct_items,
    score_percent,
    duration_ms,
    started_at,
    completed_at
)
SELECT
    id,
    deck_id,
    target_language,
    study_mode,
    card_scope,
    prompt_direction,
    total_items,
    correct_items,
    score_percent,
    duration_ms,
    started_at,
    completed_at
FROM practice_sessions;

-- Thay thế bảng cũ bằng bảng mới đã mở rộng ràng buộc
DROP TABLE practice_sessions;
ALTER TABLE practice_sessions_new RENAME TO practice_sessions;

-- Tái tạo đầy đủ 3 chỉ mục gốc của bảng practice_sessions
CREATE INDEX idx_practice_sessions_lang_completed
ON practice_sessions(target_language, completed_at);

CREATE INDEX idx_practice_sessions_deck_mode
ON practice_sessions(deck_id, study_mode);

CREATE INDEX idx_practice_sessions_match_best
ON practice_sessions(deck_id, study_mode, duration_ms);
