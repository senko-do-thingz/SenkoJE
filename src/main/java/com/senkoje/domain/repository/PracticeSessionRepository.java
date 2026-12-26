package com.senkoje.domain.repository;

import com.senkoje.domain.model.PracticeSession;
import com.senkoje.domain.model.TargetLanguage;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Giao diện kho lưu trữ cho lịch sử các phiên luyện tập đa chế độ (Flashcards tự do, Learn, Test, Match).
 */
public interface PracticeSessionRepository {

    /**
     * Lưu mới một bản ghi phiên luyện tập và trả về thực thể kèm mã định danh sinh tự động.
     *
     * @param session thông tin phiên luyện tập cần lưu
     * @return phiên luyện tập đã lưu kèm mã định danh
     */
    PracticeSession save(PracticeSession session);

    /**
     * Tìm phiên luyện tập theo mã định danh duy nhất.
     *
     * @param id mã phiên luyện tập
     * @return phiên luyện tập nếu tồn tại
     */
    Optional<PracticeSession> findById(long id);

    /**
     * Lấy danh sách phiên luyện tập gắn với một bộ thẻ cụ thể theo thứ tự mới nhất trước.
     *
     * @param deckId mã bộ thẻ
     * @return danh sách phiên luyện tập của bộ thẻ
     */
    List<PracticeSession> findByDeckId(long deckId);

    /**
     * Lấy danh sách các phiên luyện tập gần nhất theo ngôn ngữ đích (hoặc toàn bộ nếu targetLanguage là null).
     *
     * @param targetLanguage ngôn ngữ đích cần lọc (có thể null để lấy mọi ngôn ngữ)
     * @param limit số lượng phiên luyện tập tối đa cần lấy
     * @return danh sách phiên luyện tập sắp xếp theo thời điểm hoàn thành giảm dần
     */
    List<PracticeSession> findRecentByLanguage(TargetLanguage targetLanguage, int limit);

    /**
     * Lấy danh sách các phiên luyện tập bắt đầu trong khoảng thời gian chỉ định theo ngôn ngữ đích.
     *
     * @param targetLanguage ngôn ngữ đích cần lọc (có thể null để lấy mọi ngôn ngữ)
     * @param startInclusive thời điểm bắt đầu (bao gồm)
     * @param endExclusive thời điểm kết thúc (không bao gồm)
     * @return danh sách phiên luyện tập khớp điều kiện sắp xếp theo thời điểm bắt đầu tăng dần
     */
    List<PracticeSession> findStartedBetweenByLanguage(
            TargetLanguage targetLanguage,
            Instant startInclusive,
            Instant endExclusive
    );

    /**
     * Lấy danh sách các phiên luyện tập hoàn thành trong khoảng thời gian chỉ định theo ngôn ngữ đích.
     *
     * @param targetLanguage ngôn ngữ đích cần lọc (có thể null để lấy mọi ngôn ngữ)
     * @param startInclusive thời điểm bắt đầu (bao gồm)
     * @param endExclusive thời điểm kết thúc (không bao gồm)
     * @return danh sách phiên luyện tập khớp điều kiện sắp xếp theo thời điểm hoàn thành tăng dần
     */
    List<PracticeSession> findCompletedBetweenByLanguage(
            TargetLanguage targetLanguage,
            Instant startInclusive,
            Instant endExclusive
    );

    /**
     * Tìm thời gian hoàn thành nhanh nhất (mili giây) ở chế độ Match cho một bộ thẻ cụ thể.
     *
     * @param deckId mã bộ thẻ
     * @return thời gian hoàn thành tốt nhất tính bằng mili giây nếu đã có kỷ lục
     */
    Optional<Long> findBestMatchDurationMs(long deckId);

    /**
     * Lấy danh sách các thành tích thời gian hoàn thành nhanh nhất (mili giây) ở chế độ Match của một bộ thẻ.
     *
     * @param deckId mã bộ thẻ
     * @param limit số lượng thành tích tối đa cần lấy
     * @return danh sách thời lượng tính bằng mili giây tăng dần (nhanh nhất trước)
     */
    List<Long> findTopMatchDurations(long deckId, int limit);

    /**
     * Xóa một bản ghi phiên luyện tập theo mã định danh.
     *
     * @param id mã phiên luyện tập cần xóa
     * @return true nếu có bản ghi bị xóa
     */
    boolean deleteById(long id);
}
