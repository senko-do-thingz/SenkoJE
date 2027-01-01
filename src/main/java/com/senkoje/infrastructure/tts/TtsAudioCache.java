package com.senkoje.infrastructure.tts;

import com.senkoje.domain.model.TargetLanguage;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Bộ nhớ đệm LRU an toàn đa luồng lưu các mảng byte WAV đã tổng hợp sẵn trong RAM,
 * tự động giới hạn theo cả số mục tối đa lẫn tổng dung lượng byte để không làm phình bộ nhớ.
 */
final class TtsAudioCache {

    static final int DEFAULT_MAX_ENTRIES = 24;
    static final long DEFAULT_MAX_TOTAL_BYTES = 8L * 1024L * 1024L;
    static final int DEFAULT_MAX_SINGLE_ENTRY_BYTES = 2 * 1024 * 1024;

    private final int maxEntries;
    private final long maxTotalBytes;
    private final int maxSingleEntryBytes;
    private final LinkedHashMap<CacheKey, byte[]> entries = new LinkedHashMap<>(32, 0.75f, true);
    private long totalBytes = 0L;

    /**
     * Khởi tạo bộ nhớ đệm WAV với các giới hạn mặc định an toàn (24 mục, 8 MB tổng, 2 MB/mục).
     */
    TtsAudioCache() {
        this(DEFAULT_MAX_ENTRIES, DEFAULT_MAX_TOTAL_BYTES, DEFAULT_MAX_SINGLE_ENTRY_BYTES);
    }

    /**
     * Khởi tạo bộ nhớ đệm WAV với giới hạn tùy chỉnh phục vụ kiểm thử đơn vị xác định.
     *
     * @param maxEntries số lượng mục tối đa trong bộ nhớ đệm
     * @param maxTotalBytes tổng dung lượng byte tối đa
     * @param maxSingleEntryBytes dung lượng tối đa cho một mục đơn lẻ
     */
    TtsAudioCache(int maxEntries, long maxTotalBytes, int maxSingleEntryBytes) {
        if (maxEntries <= 0) {
            throw new IllegalArgumentException("maxEntries must be positive");
        }
        if (maxTotalBytes <= 0L) {
            throw new IllegalArgumentException("maxTotalBytes must be positive");
        }
        if (maxSingleEntryBytes <= 0) {
            throw new IllegalArgumentException("maxSingleEntryBytes must be positive");
        }
        this.maxEntries = maxEntries;
        this.maxTotalBytes = maxTotalBytes;
        this.maxSingleEntryBytes = maxSingleEntryBytes;
    }

    /**
     * Tra cứu dữ liệu WAV theo khóa và đánh dấu mục là mới truy cập gần nhất (LRU).
     *
     * @param key khóa bộ nhớ đệm gồm văn bản, ngôn ngữ, giọng và tốc độ SAPI hiệu dụng
     * @return mảng byte WAV nếu trúng đệm, ngược lại trả về null
     */
    synchronized byte[] get(CacheKey key) {
        if (key == null) {
            return null;
        }
        return entries.get(key);
    }

    /**
     * Lưu dữ liệu WAV vào bộ nhớ đệm và tự động giải phóng các mục ít dùng nhất khi vượt ngưỡng.
     *
     * @param key khóa bộ nhớ đệm
     * @param wavBytes dữ liệu WAV hợp lệ (bỏ qua nếu null, rỗng hoặc vượt quá ngưỡng mỗi mục)
     */
    synchronized void put(CacheKey key, byte[] wavBytes) {
        if (key == null || wavBytes == null || wavBytes.length == 0 || wavBytes.length > maxSingleEntryBytes) {
            return;
        }
        byte[] previous = entries.put(key, wavBytes);
        if (previous != null) {
            totalBytes -= previous.length;
        }
        totalBytes += wavBytes.length;

        Iterator<Map.Entry<CacheKey, byte[]>> iterator = entries.entrySet().iterator();
        while (iterator.hasNext() && (entries.size() > maxEntries || totalBytes > maxTotalBytes)) {
            Map.Entry<CacheKey, byte[]> eldest = iterator.next();
            totalBytes -= eldest.getValue().length;
            iterator.remove();
        }
    }

    /**
     * Xóa sạch toàn bộ bộ nhớ đệm WAV.
     */
    synchronized void clear() {
        entries.clear();
        totalBytes = 0L;
    }

    /**
     * Trả về số lượng mục hiện đang lưu trong bộ nhớ đệm.
     *
     * @return số mục hiện có
     */
    synchronized int size() {
        return entries.size();
    }

    /**
     * Trả về tổng dung lượng byte WAV đang lưu trong bộ nhớ đệm.
     *
     * @return tổng số byte đang chiếm dụng
     */
    synchronized long totalBytes() {
        return totalBytes;
    }

    /**
     * Khóa định danh duy nhất một đoạn âm thanh WAV đã tổng hợp.
     *
     * @param text nội dung văn bản gốc
     * @param language ngôn ngữ mục tiêu (JA hoặc EN)
     * @param voice giọng đọc ưu tiên đã chuẩn hóa (rỗng nếu dùng mặc định)
     * @param effectiveRate tốc độ đọc SAPI hiệu dụng sau khi hiệu chỉnh theo ngôn ngữ
     */
    record CacheKey(String text, TargetLanguage language, String voice, int effectiveRate) {

        CacheKey {
            Objects.requireNonNull(text, "text must not be null");
            Objects.requireNonNull(language, "language must not be null");
            voice = voice == null ? "" : voice.trim();
        }
    }
}
