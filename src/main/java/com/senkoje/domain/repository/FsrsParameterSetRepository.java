package com.senkoje.domain.repository;

import com.senkoje.domain.fsrs.optimizer.ReviewHistoryItem;
import com.senkoje.domain.model.FsrsParameterSet;
import com.senkoje.domain.model.TargetLanguage;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Giao diện kho lưu trữ miền thuần JDK cho các bộ tham số FSRS-6 cá nhân hóa theo ngôn ngữ
 * và luồng đọc lịch sử ôn tập phục vụ động cơ tối ưu hóa ngoại tuyến.
 */
public interface FsrsParameterSetRepository {

    /**
     * Chèn một bộ tham số FSRS-6 mới vào kho lưu trữ (thường ở trạng thái chưa kích hoạt).
     *
     * @param parameterSet bộ tham số cần lưu
     * @return bộ tham số đã lưu kèm mã định danh sinh tự động
     */
    FsrsParameterSet insert(FsrsParameterSet parameterSet);

    /**
     * Tìm một bộ tham số FSRS-6 theo mã định danh duy nhất.
     *
     * @param id mã định danh bản ghi
     * @return bộ tham số nếu tồn tại
     */
    Optional<FsrsParameterSet> findById(long id);

    /**
     * Tìm bộ tham số FSRS-6 đang kích hoạt cho một ngôn ngữ mục tiêu cụ thể.
     * Nếu kết quả rỗng nghĩa là ngôn ngữ đó đang dùng bộ tham số mặc định.
     *
     * @param targetLanguage ngôn ngữ mục tiêu (JA hoặc EN)
     * @return bộ tham số đang kích hoạt nếu có
     */
    Optional<FsrsParameterSet> findActiveByLanguage(TargetLanguage targetLanguage);

    /**
     * Lấy danh sách các bộ tham số gần nhất của một ngôn ngữ mục tiêu theo thứ tự mới nhất trước.
     *
     * @param targetLanguage ngôn ngữ mục tiêu (JA hoặc EN)
     * @param limit số bản ghi tối đa cần trả về (phải lớn hơn hoặc bằng 1)
     * @return danh sách các bộ tham số gần nhất
     */
    List<FsrsParameterSet> findRecentByLanguage(TargetLanguage targetLanguage, int limit);

    /**
     * Kiểm tra mã phiên bản bộ tham số đã tồn tại trong cơ sở dữ liệu hay chưa.
     *
     * @param parameterVersion mã phiên bản bộ tham số cần kiểm tra
     * @return true nếu mã phiên bản đã tồn tại
     */
    boolean existsByParameterVersion(String parameterVersion);

    /**
     * Kích hoạt nguyên tử một bộ tham số đã lưu cho ngôn ngữ tương ứng trong một giao dịch duy nhất,
     * đồng thời hủy kích hoạt bộ tham số cũ (nếu có) trước khi đặt cờ kích hoạt mới.
     *
     * @param id mã định danh bộ tham số cần kích hoạt
     * @return bộ tham số đã được kích hoạt
     */
    FsrsParameterSet activate(long id);

    /**
     * Hủy kích hoạt mọi bộ tham số của một ngôn ngữ mục tiêu trong một giao dịch duy nhất
     * để quay về bộ tham số FSRS-6 mặc định.
     *
     * @param targetLanguage ngôn ngữ mục tiêu cần đặt lại mặc định
     * @return số bản ghi đã được hủy kích hoạt
     */
    int deactivateAllForLanguage(TargetLanguage targetLanguage);

    /**
     * Đọc tuần tự theo luồng (streaming) toàn bộ lịch sử ôn tập FSRS-6 thuộc một ngôn ngữ mục tiêu,
     * sắp xếp theo mã thẻ và thứ tự thời gian, hỗ trợ dừng sớm khi có tín hiệu hủy hợp tác.
     *
     * @param targetLanguage ngôn ngữ mục tiêu cần lọc qua decks.target_language
     * @param consumer hàm tiêu thụ từng bản ghi ReviewHistoryItem
     * @param isCancelled hàm kiểm tra yêu cầu hủy hợp tác (có thể null)
     */
    void streamReviewHistoryByLanguage(
            TargetLanguage targetLanguage,
            Consumer<ReviewHistoryItem> consumer,
            BooleanSupplier isCancelled
    );
}
