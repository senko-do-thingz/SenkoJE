package com.senkoje.application.dto;

import java.time.Instant;
import java.util.Locale;

/**
 * Bản tóm tắt một phiên học hoặc phiên luyện tập gần đây dùng để hiển thị trên màn hình Dashboard.
 *
 * @param sessionId mã định danh phiên học hoặc phiên luyện tập
 * @param deckId mã bộ thẻ liên quan (có thể null)
 * @param deckTitle tên bộ thẻ đã phân giải (có thể null nếu phiên học chung hoặc bộ thẻ đã xóa)
 * @param startedAt thời điểm bắt đầu phiên
 * @param completedAt thời điểm kết thúc phiên (có thể null)
 * @param cardsReviewed số thẻ hoặc số mục đã hoàn thành trong phiên
 * @param durationSeconds tổng thời lượng học tính bằng giây
 * @param studyMode mã chế độ học (FSRS, FREE_FLASHCARD, LEARN, TEST, MATCH, CONJUGATION hoặc LISTENING)
 */
public record RecentSessionSummary(
        long sessionId,
        Long deckId,
        String deckTitle,
        Instant startedAt,
        Instant completedAt,
        int cardsReviewed,
        int durationSeconds,
        String studyMode
) {

    public static final String MODE_FSRS = "FSRS";

    /**
     * Chuẩn hóa mã chế độ học, mặc định về FSRS nếu trống hoặc null.
     */
    public RecentSessionSummary {
        studyMode = (studyMode == null || studyMode.isBlank())
                ? MODE_FSRS
                : studyMode.trim().toUpperCase(Locale.ROOT);
    }

    /**
     * Hàm khởi tạo tương thích ngược mặc định chế độ học là FSRS cho các điểm gọi cũ.
     *
     * @param sessionId mã định danh phiên học
     * @param deckId mã bộ thẻ liên quan (có thể null)
     * @param deckTitle tên bộ thẻ đã phân giải (có thể null)
     * @param startedAt thời điểm bắt đầu phiên học
     * @param completedAt thời điểm kết thúc phiên học (có thể null)
     * @param cardsReviewed số thẻ đã ôn tập trong phiên
     * @param durationSeconds tổng thời lượng học tính bằng giây
     */
    public RecentSessionSummary(
            long sessionId,
            Long deckId,
            String deckTitle,
            Instant startedAt,
            Instant completedAt,
            int cardsReviewed,
            int durationSeconds
    ) {
        this(
                sessionId,
                deckId,
                deckTitle,
                startedAt,
                completedAt,
                cardsReviewed,
                durationSeconds,
                MODE_FSRS
        );
    }
}
