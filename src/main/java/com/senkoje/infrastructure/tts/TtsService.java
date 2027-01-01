package com.senkoje.infrastructure.tts;

import com.senkoje.domain.model.TargetLanguage;
import java.util.List;

/**
 * Giao diện trừu tượng cho các nhà cung cấp đọc văn bản thành giọng nói ngoại tuyến (TTS) của SenkoJE.
 */
public interface TtsService extends AutoCloseable {

    /**
     * Trả về mã định danh ổn định của nhà cung cấp TTS ("system", "bundled", "unsupported").
     *
     * @return mã định danh nhà cung cấp
     */
    String getProviderId();

    /**
     * Kiểm tra nhà cung cấp TTS có sẵn sàng hoạt động ngoại tuyến trên máy hiện tại hay không.
     *
     * @return thông tin trạng thái sẵn sàng
     */
    TtsAvailability checkAvailability();

    /**
     * Liệt kê các giọng đọc khả dụng cho một ngôn ngữ mục tiêu.
     *
     * @param language ngôn ngữ cần lọc giọng đọc (JA hoặc EN)
     * @return danh sách giọng đọc khả dụng (rỗng nếu không có hoặc không hỗ trợ)
     */
    List<TtsVoice> listVoices(TargetLanguage language);

    /**
     * Xóa bộ nhớ đệm danh sách giọng đọc (nếu có) để dò tìm lại giọng đọc hệ điều hành mới cài đặt.
     */
    default void invalidateVoiceCache() {
        // Mặc định không làm gì đối với các nhà cung cấp không sử dụng bộ nhớ đệm giọng đọc
    }

    /**
     * Cho biết nhà cung cấp này có thực sự hỗ trợ khởi động sẵn nền (warmUp) hoặc tổng hợp đệm (prefetch) hay không.
     * Mặc định trả về false để TtsManager bỏ qua luồng nền và truy vấn SQLite không cần thiết.
     *
     * @return true nếu nhà cung cấp có thao tác chuẩn bị nền thực tế
     */
    default boolean supportsBackgroundPreparation() {
        return false;
    }

    /**
     * Khởi động sẵn tài nguyên nền (nếu có) để rút ngắn độ trễ ở lượt phát âm đầu tiên.
     */
    default void warmUp() {
        // Mặc định không làm gì đối với các nhà cung cấp không có tiến trình nền ấm
    }

    /**
     * Tổng hợp trước âm thanh cho một mục trọng tâm vào bộ nhớ đệm (nếu hỗ trợ) mà không phát ra loa.
     *
     * @param request yêu cầu cần tổng hợp trước
     */
    default void prefetch(TtsPlaybackRequest request) {
        // Mặc định không làm gì đối với các nhà cung cấp không hỗ trợ tổng hợp đệm
    }

    /**
     * Thực hiện phát âm văn bản ngoại tuyến theo yêu cầu.
     *
     * @param request yêu cầu phát âm gồm nội dung, ngôn ngữ, tốc độ và giọng ưu tiên
     * @return kết quả phát âm có cấu trúc (không ném ngoại lệ thô ra UI)
     */
    TtsPlaybackResult speak(TtsPlaybackRequest request);

    /**
     * Hủy bỏ ngay tiến trình phát âm đang chạy nếu có.
     */
    void stop();

    /**
     * Dừng phát âm và giải phóng mọi tài nguyên nền của nhà cung cấp TTS khi đóng ứng dụng.
     */
    @Override
    default void close() {
        stop();
    }
}
