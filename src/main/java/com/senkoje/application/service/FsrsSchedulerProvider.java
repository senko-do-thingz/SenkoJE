package com.senkoje.application.service;

import com.senkoje.domain.fsrs.FsrsParameters;
import com.senkoje.domain.fsrs.FsrsScheduler;
import com.senkoje.domain.model.FsrsParameterSet;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.repository.FsrsParameterSetRepository;
import java.time.Clock;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Nhà cung cấp bộ lập lịch {@link FsrsScheduler} theo từng ngôn ngữ mục tiêu ({@link TargetLanguage}).
 *
 * <p>Mỗi ngôn ngữ (JA, EN) được lưu đệm một thể hiện {@link FsrsScheduler} độc lập nạp từ bảng
 * {@code fsrs_parameter_sets} (hoặc rơi về {@link FsrsParameters#defaults()} khi chưa có bộ tham số kích hoạt)
 * và được làm mới ngay khi người dùng kích hoạt hoặc đặt lại bộ tham số mà không cần khởi động lại ứng dụng.
 */
public class FsrsSchedulerProvider {

    private final FsrsParameterSetRepository parameterSetRepository;
    private final Clock clock;
    private final FsrsScheduler fixedScheduler;
    private final FsrsScheduler defaultFallbackScheduler;

    private final ConcurrentHashMap<TargetLanguage, FsrsScheduler> cache = new ConcurrentHashMap<>();
    // Khóa đồng bộ hóa thao tác nạp từ SQLite và xóa bộ đệm để tránh tranh chấp điền lại dữ liệu cũ sau khi hủy đệm
    private final Object reloadLock = new Object();

    /**
     * Khởi tạo nhà cung cấp bộ lập lịch đọc bộ tham số kích hoạt từ kho lưu trữ với đồng hồ chỉ định.
     *
     * @param parameterSetRepository kho lưu trữ bộ tham số FSRS-6 cá nhân hóa
     * @param clock nguồn đồng hồ dùng để tạo FsrsScheduler
     */
    public FsrsSchedulerProvider(FsrsParameterSetRepository parameterSetRepository, Clock clock) {
        this.parameterSetRepository = Objects.requireNonNull(
                parameterSetRepository,
                "parameterSetRepository must not be null"
        );
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.fixedScheduler = null;
        this.defaultFallbackScheduler = new FsrsScheduler(FsrsParameters.defaults(), this.clock);
    }

    private FsrsSchedulerProvider(FsrsScheduler fixedScheduler) {
        this.parameterSetRepository = null;
        this.clock = null;
        this.fixedScheduler = Objects.requireNonNull(fixedScheduler, "fixedScheduler must not be null");
        this.defaultFallbackScheduler = fixedScheduler;
    }

    /**
     * Tạo nhà cung cấp tương thích ngược luôn trả về cùng một thể hiện {@link FsrsScheduler} cố định
     * cho mọi ngôn ngữ mà không truy vấn cơ sở dữ liệu (hữu ích cho các hàm tạo và kiểm thử hiện có).
     *
     * @param scheduler bộ lập lịch FSRS-6 cố định
     * @return nhà cung cấp bọc bộ lập lịch cố định
     */
    public static FsrsSchedulerProvider fixed(FsrsScheduler scheduler) {
        return new FsrsSchedulerProvider(scheduler);
    }

    /**
     * Lấy bộ lập lịch {@link FsrsScheduler} đang áp dụng cho ngôn ngữ mục tiêu chỉ định.
     * Nếu {@code targetLanguage} là null, trả về bộ lập lịch mặc định an toàn.
     *
     * @param targetLanguage ngôn ngữ mục tiêu (JA, EN hoặc null)
     * @return bộ lập lịch FSRS-6 tương ứng
     */
    public FsrsScheduler getScheduler(TargetLanguage targetLanguage) {
        if (fixedScheduler != null) {
            return fixedScheduler;
        }
        if (targetLanguage == null) {
            return defaultFallbackScheduler;
        }
        // Đường dẫn nhanh không khóa khi bộ đệm đã sẵn sàng
        FsrsScheduler cached = cache.get(targetLanguage);
        if (cached != null) {
            return cached;
        }
        synchronized (reloadLock) {
            FsrsScheduler rechecked = cache.get(targetLanguage);
            if (rechecked != null) {
                return rechecked;
            }
            FsrsParameters activeParameters = parameterSetRepository.findActiveByLanguage(targetLanguage)
                    .map(FsrsParameterSet::toFsrsParameters)
                    .orElseGet(FsrsParameters::defaults);
            FsrsScheduler loaded = new FsrsScheduler(activeParameters, clock);
            cache.put(targetLanguage, loaded);
            return loaded;
        }
    }

    /**
     * Lấy bộ tham số FSRS-6 đang có hiệu lực cho một ngôn ngữ mục tiêu.
     *
     * @param targetLanguage ngôn ngữ mục tiêu (JA, EN hoặc null)
     * @return bộ tham số FSRS-6 đang áp dụng
     */
    public FsrsParameters getActiveParameters(TargetLanguage targetLanguage) {
        return getScheduler(targetLanguage).parameters();
    }

    /**
     * Lấy mã phiên bản bộ tham số FSRS-6 đang có hiệu lực cho một ngôn ngữ mục tiêu.
     *
     * @param targetLanguage ngôn ngữ mục tiêu (JA, EN hoặc null)
     * @return chuỗi parameter_version đang áp dụng (ví dụ fsrs-6-default-v1 hoặc fsrs-6-user-ja-...)
     */
    public String getActiveParameterVersion(TargetLanguage targetLanguage) {
        return getActiveParameters(targetLanguage).parameterVersion();
    }

    /**
     * Hủy bộ đệm bộ lập lịch của một ngôn ngữ mục tiêu cụ thể để lượt gọi tiếp theo nạp lại từ SQLite.
     *
     * @param targetLanguage ngôn ngữ mục tiêu cần xóa bộ đệm
     */
    public void invalidate(TargetLanguage targetLanguage) {
        if (fixedScheduler != null || targetLanguage == null) {
            return;
        }
        synchronized (reloadLock) {
            cache.remove(targetLanguage);
        }
    }

    /**
     * Hủy toàn bộ bộ đệm bộ lập lịch của tất cả ngôn ngữ (ví dụ ngay sau khi phục hồi tệp sao lưu SQLite).
     */
    public void invalidateAll() {
        if (fixedScheduler != null) {
            return;
        }
        synchronized (reloadLock) {
            cache.clear();
        }
    }
}
