package com.senkoje.infrastructure.tts;

import com.senkoje.application.dto.TtsPreferences;
import com.senkoje.application.service.AppSettingsService;
import com.senkoje.domain.model.TargetLanguage;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Trình điều phối TTS ngoại tuyến chọn đúng nhà cung cấp (System, Bundled hoặc Unsupported)
 * theo cấu hình người dùng lưu trong AppSettingsService.
 */
public class TtsManager implements AutoCloseable {

    private final AppSettingsService appSettingsService;
    private final TtsService systemProvider;
    private final TtsService bundledProvider;
    private final TtsService unsupportedProvider;

    /**
     * Khởi tạo trình điều phối TTS với đầy đủ ba nhà cung cấp theo kiến trúc ứng dụng.
     *
     * @param appSettingsService dịch vụ cấu hình ứng dụng
     * @param systemProvider nhà cung cấp TTS của hệ điều hành
     * @param bundledProvider nhà cung cấp TTS tài nguyên ngoại tuyến tích hợp
     * @param unsupportedProvider nhà cung cấp dự phòng an toàn
     */
    public TtsManager(
            AppSettingsService appSettingsService,
            TtsService systemProvider,
            TtsService bundledProvider,
            TtsService unsupportedProvider
    ) {
        this.appSettingsService = Objects.requireNonNull(
                appSettingsService, "appSettingsService must not be null");
        this.systemProvider = Objects.requireNonNull(systemProvider, "systemProvider must not be null");
        this.bundledProvider = Objects.requireNonNull(bundledProvider, "bundledProvider must not be null");
        this.unsupportedProvider = Objects.requireNonNull(
                unsupportedProvider, "unsupportedProvider must not be null");
    }

    /**
     * Xác định nhà cung cấp TTS hiện đang được kích hoạt theo cấu hình hiện tại.
     *
     * @return nhà cung cấp TTS đang hoạt động (luôn trả về UnsupportedTtsProvider nếu TTS bị tắt)
     */
    public TtsService resolveActiveProvider() {
        TtsPreferences prefs = appSettingsService.getTtsPreferences();
        if (!prefs.enabled()) {
            return unsupportedProvider;
        }
        String providerKey = prefs.provider() == null
                ? ""
                : prefs.provider().trim().toLowerCase(Locale.ROOT);
        return switch (providerKey) {
            case SystemTtsProvider.PROVIDER_ID -> systemProvider;
            case BundledOfflineTtsProvider.PROVIDER_ID -> bundledProvider;
            default -> unsupportedProvider;
        };
    }

    /**
     * Kiểm tra trạng thái sẵn sàng của nhà cung cấp TTS đang được chọn.
     *
     * @return trạng thái sẵn sàng TTS hiện tại
     */
    public TtsAvailability checkActiveAvailability() {
        return resolveActiveProvider().checkAvailability();
    }

    /**
     * Liệt kê giọng đọc khả dụng của nhà cung cấp hiện tại cho một ngôn ngữ.
     *
     * @param language ngôn ngữ mục tiêu (JA hoặc EN)
     * @return danh sách giọng đọc khả dụng
     */
    public List<TtsVoice> listActiveVoices(TargetLanguage language) {
        return resolveActiveProvider().listVoices(language);
    }

    /**
     * Liệt kê giọng đọc khả dụng theo mã nhà cung cấp chỉ định (dùng khi người dùng đổi bộ chọn trong Cài đặt).
     *
     * @param providerId mã nhà cung cấp ("system", "bundled", "unsupported")
     * @param language ngôn ngữ mục tiêu (JA hoặc EN)
     * @return danh sách giọng đọc khả dụng
     */
    public List<TtsVoice> listVoicesForProvider(String providerId, TargetLanguage language) {
        Objects.requireNonNull(language, "language must not be null");
        String normalized = providerId == null ? "" : providerId.trim().toLowerCase(Locale.ROOT);
        TtsService provider = switch (normalized) {
            case SystemTtsProvider.PROVIDER_ID -> systemProvider;
            case BundledOfflineTtsProvider.PROVIDER_ID -> bundledProvider;
            default -> unsupportedProvider;
        };
        return provider.listVoices(language);
    }

    /**
     * Phát âm một đoạn văn bản theo ngôn ngữ đích sử dụng tốc độ đọc và giọng ưu tiên trong cấu hình.
     *
     * @param text nội dung văn bản cần đọc
     * @param language ngôn ngữ đích của văn bản
     * @return kết quả phát âm có cấu trúc
     */
    public TtsPlaybackResult speak(String text, TargetLanguage language) {
        Objects.requireNonNull(language, "language must not be null");
        TtsPreferences prefs = appSettingsService.getTtsPreferences();
        return speak(text, language, prefs.speechRate());
    }

    /**
     * Phát âm một đoạn văn bản theo ngôn ngữ đích với tốc độ đọc ghi đè tạm thời
     * (ví dụ phát chậm 0.75x trong chế độ Luyện nghe câu) mà không thay đổi tốc độ mặc định đã lưu.
     *
     * @param text nội dung văn bản cần đọc
     * @param language ngôn ngữ đích của văn bản
     * @param speechRate tốc độ đọc mong muốn (sẽ tự chuẩn hóa trong [0.5, 2.0])
     * @return kết quả phát âm có cấu trúc
     */
    public TtsPlaybackResult speak(String text, TargetLanguage language, double speechRate) {
        Objects.requireNonNull(language, "language must not be null");
        TtsPreferences prefs = appSettingsService.getTtsPreferences();
        double clampedRate = clampSpeechRate(speechRate);
        if (!prefs.enabled()) {
            return unsupportedProvider.speak(new TtsPlaybackRequest(text, language, clampedRate, ""));
        }
        String preferredVoice = language == TargetLanguage.JA ? prefs.japaneseVoice() : prefs.englishVoice();
        TtsService provider = resolveActiveProvider();
        return provider.speak(new TtsPlaybackRequest(text, language, clampedRate, preferredVoice));
    }

    /**
     * Nghe thử trực tiếp một giọng đọc và tốc độ cụ thể (kể cả khi chưa nhấn Lưu cài đặt),
     * tự động dừng phát âm đang chạy trước đó để tránh chồng âm thanh.
     *
     * @param providerId mã nhà cung cấp ("system", "bundled", "unsupported")
     * @param text câu mẫu cần phát thử
     * @param language ngôn ngữ đích (JA hoặc EN)
     * @param speechRate tốc độ đọc mong muốn (sẽ tự chuẩn hóa trong [0.5, 2.0])
     * @param voiceId mã giọng đọc cần thử (rỗng nếu dùng giọng mặc định hệ thống)
     * @return kết quả phát âm thử
     */
    public TtsPlaybackResult previewVoice(
            String providerId,
            String text,
            TargetLanguage language,
            double speechRate,
            String voiceId
    ) {
        Objects.requireNonNull(language, "language must not be null");
        stop();
        String normalized = providerId == null ? "" : providerId.trim().toLowerCase(Locale.ROOT);
        TtsService provider = switch (normalized) {
            case SystemTtsProvider.PROVIDER_ID -> systemProvider;
            case BundledOfflineTtsProvider.PROVIDER_ID -> bundledProvider;
            default -> unsupportedProvider;
        };
        double clampedRate = clampSpeechRate(speechRate);
        String safeVoiceId = voiceId == null ? "" : voiceId.trim();
        return provider.speak(new TtsPlaybackRequest(text, language, clampedRate, safeVoiceId));
    }

    /**
     * Đọc tốc độ phát âm TTS hiện tại từ cấu hình ứng dụng.
     *
     * @return tốc độ đọc hiện tại (trong khoảng 0.5 đến 2.0)
     */
    public double getSpeechRate() {
        double rate = appSettingsService.getTtsPreferences().speechRate();
        return clampSpeechRate(rate);
    }

    /**
     * Cập nhật tốc độ phát âm TTS (tự động giới hạn trong [0.5, 2.0]) và lưu bền vững vào app_settings
     * mà vẫn giữ nguyên trạng thái bật/tắt, nhà cung cấp và giọng đọc đã chọn.
     *
     * @param rate tốc độ đọc mong muốn
     * @return tốc độ đọc hợp lệ sau khi chuẩn hóa và lưu
     */
    public double setSpeechRate(double rate) {
        double clamped = clampSpeechRate(rate);
        TtsPreferences current = appSettingsService.getTtsPreferences();
        TtsPreferences updated = new TtsPreferences(
                current.enabled(),
                current.provider(),
                clamped,
                current.japaneseVoice(),
                current.englishVoice()
        );
        appSettingsService.saveTtsPreferences(updated);
        return clamped;
    }

    private static double clampSpeechRate(double rate) {
        if (!Double.isFinite(rate)) {
            return AppSettingsService.DEFAULT_TTS_SPEECH_RATE;
        }
        double clamped = Math.max(
                AppSettingsService.MIN_TTS_SPEECH_RATE,
                Math.min(AppSettingsService.MAX_TTS_SPEECH_RATE, rate)
        );
        return Math.round(clamped * 100.0) / 100.0;
    }

    /**
     * Xóa bộ nhớ đệm danh sách giọng đọc trên toàn bộ các nhà cung cấp TTS
     * để phát hiện các giọng đọc hệ điều hành vừa cài thêm mà không cần khởi động lại ứng dụng.
     */
    public void invalidateVoiceCache() {
        systemProvider.invalidateVoiceCache();
        bundledProvider.invalidateVoiceCache();
        unsupportedProvider.invalidateVoiceCache();
    }

    /**
     * Dừng mọi tiến trình phát âm đang chạy trên tất cả nhà cung cấp.
     */
    public void stop() {
        systemProvider.stop();
        bundledProvider.stop();
        unsupportedProvider.stop();
    }

    /**
     * Dừng phát âm và đóng toàn bộ tài nguyên nền của các nhà cung cấp TTS một cách an toàn.
     */
    @Override
    public void close() {
        closeProviderQuietly(systemProvider);
        closeProviderQuietly(bundledProvider);
        closeProviderQuietly(unsupportedProvider);
    }

    private static void closeProviderQuietly(TtsService provider) {
        try {
            provider.close();
        } catch (RuntimeException ignored) {
            // Tiếp tục đóng các nhà cung cấp còn lại để tránh rò rỉ tiến trình nền khi thoát ứng dụng
        }
    }
}
