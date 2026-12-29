package com.senkoje.domain.repository;

import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.statistics.CardMemorySnapshot;
import com.senkoje.domain.statistics.DailyDueCount;
import com.senkoje.domain.statistics.DailyReviewActivity;
import com.senkoje.domain.statistics.MaturityBreakdown;
import com.senkoje.domain.statistics.RetentionSummary;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

/**
 * Giao diện kho lưu trữ truy vấn dữ liệu tổng hợp thô phục vụ thống kê học tập FSRS-6.
 * Mọi phương thức đều hỗ trợ lọc theo ngôn ngữ đang học và mã bộ thẻ tùy chọn.
 */
public interface StatisticsRepository {

    /**
     * Tổng hợp số lượng thẻ đến hạn theo ngày địa phương trong phạm vi dự báo,
     * gộp toàn bộ thẻ quá hạn trước ngày hiện tại vào ngày 0 (today) và loại trừ thẻ tạm ngưng hoặc NEW.
     *
     * @param languageFilter ngôn ngữ mục tiêu cần lọc (có thể null để lấy mọi ngôn ngữ)
     * @param deckId mã bộ thẻ cần lọc (có thể null để lấy tất cả bộ thẻ)
     * @param today ngày hiện tại theo múi giờ địa phương
     * @param horizonEndExclusive mốc thời gian kết thúc (loại trừ) của phạm vi dự báo
     * @param zone múi giờ địa phương dùng để gom nhóm ngày
     * @return danh sách số lượng thẻ đến hạn theo ngày địa phương
     */
    List<DailyDueCount> findDailyDueCounts(
            TargetLanguage languageFilter,
            Long deckId,
            LocalDate today,
            Instant horizonEndExclusive,
            ZoneId zone
    );

    /**
     * Tính tổng hợp tỷ lệ ghi nhớ thực tế từ bảng review_logs trong khoảng thời gian chỉ định
     * cho các lượt ôn tập có previous_state = REVIEW.
     *
     * @param languageFilter ngôn ngữ mục tiêu cần lọc (có thể null để lấy mọi ngôn ngữ)
     * @param deckId mã bộ thẻ cần lọc (có thể null để lấy tất cả bộ thẻ)
     * @param startInclusive mốc bắt đầu (bao gồm), có thể null khi thống kê ALL_TIME
     * @param endExclusive mốc kết thúc (loại trừ)
     * @return bảng tổng hợp tỷ lệ ghi nhớ thực tế
     */
    RetentionSummary findRetentionSummary(
            TargetLanguage languageFilter,
            Long deckId,
            Instant startInclusive,
            Instant endExclusive
    );

    /**
     * Tổng hợp số lượt ôn tập FSRS-6 và tổng thời gian phản hồi theo từng ngày địa phương trong khoảng lọc.
     *
     * @param languageFilter ngôn ngữ mục tiêu cần lọc (có thể null để lấy mọi ngôn ngữ)
     * @param deckId mã bộ thẻ cần lọc (có thể null để lấy tất cả bộ thẻ)
     * @param startInclusive mốc bắt đầu (bao gồm), có thể null khi thống kê ALL_TIME
     * @param endExclusive mốc kết thúc (loại trừ)
     * @param zone múi giờ địa phương dùng để gom nhóm ngày
     * @return danh sách hoạt động ôn tập thô theo ngày địa phương
     */
    List<DailyReviewActivity> findDailyReviewActivity(
            TargetLanguage languageFilter,
            Long deckId,
            Instant startInclusive,
            Instant endExclusive,
            ZoneId zone
    );

    /**
     * Đếm phân bổ trạng thái trưởng thành của tập thẻ thành 6 nhóm loại trừ lẫn nhau.
     *
     * @param languageFilter ngôn ngữ mục tiêu cần lọc (có thể null để lấy mọi ngôn ngữ)
     * @param deckId mã bộ thẻ cần lọc (có thể null để lấy tất cả bộ thẻ)
     * @return bảng phân bổ trạng thái trưởng thành của thẻ
     */
    MaturityBreakdown findMaturityBreakdown(
            TargetLanguage languageFilter,
            Long deckId
    );

    /**
     * Tải ảnh chụp rút gọn (stability, difficulty, lastReviewedAt) của các thẻ đang hoạt động đã qua trạng thái NEW
     * để dựng các biểu đồ phân bố độ ổn định, độ khó và xác suất nhớ lại hiện tại bằng FsrsMath.
     *
     * @param languageFilter ngôn ngữ mục tiêu cần lọc (có thể null để lấy mọi ngôn ngữ)
     * @param deckId mã bộ thẻ cần lọc (có thể null để lấy tất cả bộ thẻ)
     * @return danh sách ảnh chụp trạng thái trí nhớ của các thẻ đang hoạt động
     */
    List<CardMemorySnapshot> findActiveCardMemorySnapshots(
            TargetLanguage languageFilter,
            Long deckId
    );

    /**
     * Đếm số lượng thẻ đang bị gắn cờ khó nhớ (leech_flagged_at IS NOT NULL) trong phạm vi lọc.
     *
     * @param languageFilter ngôn ngữ mục tiêu cần lọc (có thể null để tính mọi ngôn ngữ)
     * @param deckId mã bộ thẻ cần lọc (có thể null để tính tất cả bộ thẻ)
     * @return số lượng thẻ khó nhớ phù hợp
     */
    int countLeeches(
            TargetLanguage languageFilter,
            Long deckId
    );
}
