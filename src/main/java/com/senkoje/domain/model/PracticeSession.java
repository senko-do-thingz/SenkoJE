package com.senkoje.domain.model;

import java.time.Instant;
import java.util.Objects;
import java.util.Set;

/**
 * Thực thể miền đại diện cho một phiên luyện tập đa chế độ tách biệt với lịch lập lịch FSRS-6.
 *
 * @param id mã định danh duy nhất của phiên luyện tập (có thể null khi chưa lưu)
 * @param deckId mã bộ thẻ liên quan (có thể null với chế độ toàn bộ thẻ hoặc khi bộ thẻ đã bị xóa)
 * @param targetLanguage ngôn ngữ đích của phiên luyện tập (JA hoặc EN)
 * @param studyMode mã chế độ luyện tập (FREE_FLASHCARD, LEARN, TEST, MATCH, CONJUGATION hoặc LISTENING)
 * @param cardScope phạm vi chọn thẻ (FSRS_DUE, ALL_ACTIVE, STARRED_ONLY hoặc UNMASTERED_ONLY)
 * @param promptDirection chiều câu hỏi (TERM_TO_MEANING, MEANING_TO_TERM, TERM_TO_READING, AUDIO_TO_TERM, DICTIONARY_TO_FORM, AUDIO_TO_SENTENCE hoặc AUDIO_TO_MEANING)
 * @param totalItems tổng số mục đã luyện tập trong phiên
 * @param correctItems số mục trả lời đúng trong phiên
 * @param scorePercent tỷ lệ điểm đạt được trong khoảng 0.0 đến 100.0
 * @param durationMs tổng thời lượng phiên luyện tập tính bằng mili giây
 * @param startedAt thời điểm bắt đầu phiên luyện tập
 * @param completedAt thời điểm hoàn thành phiên luyện tập
 */
public record PracticeSession(
        Long id,
        Long deckId,
        TargetLanguage targetLanguage,
        String studyMode,
        String cardScope,
        String promptDirection,
        int totalItems,
        int correctItems,
        double scorePercent,
        long durationMs,
        Instant startedAt,
        Instant completedAt
) {

    public static final String MODE_FREE_FLASHCARD = "FREE_FLASHCARD";
    public static final String MODE_LEARN = "LEARN";
    public static final String MODE_TEST = "TEST";
    public static final String MODE_MATCH = "MATCH";
    public static final String MODE_CONJUGATION = "CONJUGATION";
    public static final String MODE_LISTENING = "LISTENING";

    public static final String SCOPE_FSRS_DUE = "FSRS_DUE";
    public static final String SCOPE_ALL_ACTIVE = "ALL_ACTIVE";
    public static final String SCOPE_STARRED_ONLY = "STARRED_ONLY";
    public static final String SCOPE_UNMASTERED_ONLY = "UNMASTERED_ONLY";

    public static final String DIRECTION_TERM_TO_MEANING = "TERM_TO_MEANING";
    public static final String DIRECTION_MEANING_TO_TERM = "MEANING_TO_TERM";
    public static final String DIRECTION_TERM_TO_READING = "TERM_TO_READING";
    public static final String DIRECTION_AUDIO_TO_TERM = "AUDIO_TO_TERM";
    public static final String DIRECTION_DICTIONARY_TO_FORM = "DICTIONARY_TO_FORM";
    public static final String DIRECTION_AUDIO_TO_SENTENCE = "AUDIO_TO_SENTENCE";
    public static final String DIRECTION_AUDIO_TO_MEANING = "AUDIO_TO_MEANING";

    public static final Set<String> ALLOWED_STUDY_MODES = Set.of(
            MODE_FREE_FLASHCARD,
            MODE_LEARN,
            MODE_TEST,
            MODE_MATCH,
            MODE_CONJUGATION,
            MODE_LISTENING
    );

    public static final Set<String> ALLOWED_CARD_SCOPES = Set.of(
            SCOPE_FSRS_DUE,
            SCOPE_ALL_ACTIVE,
            SCOPE_STARRED_ONLY,
            SCOPE_UNMASTERED_ONLY
    );

    public static final Set<String> ALLOWED_PROMPT_DIRECTIONS = Set.of(
            DIRECTION_TERM_TO_MEANING,
            DIRECTION_MEANING_TO_TERM,
            DIRECTION_TERM_TO_READING,
            DIRECTION_AUDIO_TO_TERM,
            DIRECTION_DICTIONARY_TO_FORM,
            DIRECTION_AUDIO_TO_SENTENCE,
            DIRECTION_AUDIO_TO_MEANING
    );

    /**
     * Xác thực toàn bộ ràng buộc miền tương ứng với lược đồ bảng practice_sessions.
     */
    public PracticeSession {
        targetLanguage = Objects.requireNonNull(targetLanguage, "targetLanguage must not be null");
        studyMode = Objects.requireNonNull(studyMode, "studyMode must not be null");
        cardScope = Objects.requireNonNull(cardScope, "cardScope must not be null");
        promptDirection = Objects.requireNonNull(promptDirection, "promptDirection must not be null");
        startedAt = Objects.requireNonNull(startedAt, "startedAt must not be null");
        completedAt = Objects.requireNonNull(completedAt, "completedAt must not be null");

        if (!ALLOWED_STUDY_MODES.contains(studyMode)) {
            throw new IllegalArgumentException("Unsupported studyMode: " + studyMode);
        }
        if (!ALLOWED_CARD_SCOPES.contains(cardScope)) {
            throw new IllegalArgumentException("Unsupported cardScope: " + cardScope);
        }
        if (!ALLOWED_PROMPT_DIRECTIONS.contains(promptDirection)) {
            throw new IllegalArgumentException("Unsupported promptDirection: " + promptDirection);
        }
        if (totalItems < 0) {
            throw new IllegalArgumentException("totalItems must not be negative: " + totalItems);
        }
        if (correctItems < 0) {
            throw new IllegalArgumentException("correctItems must not be negative: " + correctItems);
        }
        if (Double.isNaN(scorePercent) || scorePercent < 0.0 || scorePercent > 100.0) {
            throw new IllegalArgumentException("scorePercent must be between 0.0 and 100.0: " + scorePercent);
        }
        if (durationMs < 0) {
            throw new IllegalArgumentException("durationMs must not be negative: " + durationMs);
        }
    }
}
