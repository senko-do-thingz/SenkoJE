package com.senkoje.domain.repository;

import com.senkoje.domain.model.StudySession;
import com.senkoje.domain.model.TargetLanguage;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Giao diện kho lưu trữ cho các phiên học tập cục bộ của người dùng.
 */
public interface StudySessionRepository {

    /**
     * Tạo mới một bản ghi phiên học tập.
     *
     * @param session thông tin phiên học mới
     * @return phiên học đã lưu kèm mã định danh sinh tự động
     */
    StudySession create(StudySession session);

    /**
     * Tìm phiên học tập theo mã định danh.
     *
     * @param id mã phiên học
     * @return phiên học nếu tồn tại
     */
    Optional<StudySession> findById(long id);

    /**
     * Lấy danh sách phiên học gắn với một bộ thẻ cụ thể.
     *
     * @param deckId mã bộ thẻ
     * @return danh sách phiên học theo thứ tự mới nhất trước
     */
    List<StudySession> findByDeckId(long deckId);

    /**
     * Lấy danh sách các phiên học gần nhất trên toàn bộ hệ thống theo giới hạn số lượng.
     *
     * @param limit số phiên học tối đa cần lấy
     * @return danh sách phiên học theo thứ tự thời gian giảm dần
     */
    List<StudySession> findRecent(int limit);

    /**
     * Lấy danh sách các phiên học gần nhất khớp ngôn ngữ mục tiêu theo giới hạn số lượng.
     * Bao gồm cả phiên gắn bộ thẻ cụ thể lẫn phiên học toàn bộ bộ thẻ (deck_id IS NULL) thông qua nhật ký ôn tập.
     *
     * @param limit số phiên học tối đa cần lấy
     * @param language ngôn ngữ mục tiêu cần lọc (JA hoặc EN)
     * @return danh sách phiên học khớp ngôn ngữ theo thứ tự thời gian giảm dần
     */
    List<StudySession> findRecentByLanguage(int limit, TargetLanguage language);

    /**
     * Tính tổng thời lượng học tập (giây) của toàn bộ phiên học bắt đầu trong khoảng thời gian chỉ định,
     * có thể lọc tùy chọn theo ngôn ngữ mục tiêu mà không bị giới hạn số phiên gần đây.
     *
     * @param startInclusive thời điểm bắt đầu (bao gồm)
     * @param endExclusive thời điểm kết thúc (không bao gồm)
     * @param languageFilter ngôn ngữ mục tiêu cần lọc (null để tính tổng trên mọi ngôn ngữ)
     * @return tổng thời lượng học theo giây
     */
    int sumDurationSecondsBetween(Instant startInclusive, Instant endExclusive, TargetLanguage languageFilter);

    /**
     * Cập nhật tiến độ hoặc thời điểm hoàn thành của một phiên học đã tồn tại.
     *
     * @param session thông tin phiên học cần cập nhật
     * @return phiên học sau khi cập nhật
     */
    StudySession update(StudySession session);

    /**
     * Xóa phiên học theo mã định danh (nhật ký ôn tập liên quan sẽ được đặt session_id về NULL).
     *
     * @param id mã phiên học cần xóa
     * @return true nếu có phiên học bị xóa
     */
    boolean deleteById(long id);
}
