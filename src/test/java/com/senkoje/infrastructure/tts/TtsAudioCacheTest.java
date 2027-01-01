package com.senkoje.infrastructure.tts;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.senkoje.domain.model.TargetLanguage;
import org.junit.jupiter.api.Test;

/**
 * Kiểm thử bộ nhớ đệm LRU trong RAM cho dữ liệu WAV của TTS:
 * xác minh giới hạn số mục, giới hạn tổng byte, bỏ qua mục quá lớn và thứ tự loại bỏ ít dùng nhất.
 */
class TtsAudioCacheTest {

    @Test
    void shouldEvictLeastRecentlyUsedByEntryCountAndRefreshOnGet() {
        TtsAudioCache cache = new TtsAudioCache(2, 1024, 512);
        TtsAudioCache.CacheKey k1 = new TtsAudioCache.CacheKey("一", TargetLanguage.JA, "", -2);
        TtsAudioCache.CacheKey k2 = new TtsAudioCache.CacheKey("二", TargetLanguage.JA, "", -2);
        TtsAudioCache.CacheKey k3 = new TtsAudioCache.CacheKey("三", TargetLanguage.JA, "", -2);

        cache.put(k1, new byte[]{1, 2, 3});
        cache.put(k2, new byte[]{4, 5, 6});
        assertEquals(2, cache.size());
        assertEquals(6L, cache.totalBytes());

        // Truy cập k1 khiến k2 trở thành mục cũ nhất
        assertArrayEquals(new byte[]{1, 2, 3}, cache.get(k1));

        cache.put(k3, new byte[]{7, 8, 9, 10});
        assertEquals(2, cache.size());
        assertNull(cache.get(k2), "Least recently used entry k2 must be evicted");
        assertArrayEquals(new byte[]{1, 2, 3}, cache.get(k1));
        assertArrayEquals(new byte[]{7, 8, 9, 10}, cache.get(k3));
        assertEquals(7L, cache.totalBytes());
    }

    @Test
    void shouldEnforceTotalByteBudgetSkipOversizedAndResetOnClear() {
        TtsAudioCache cache = new TtsAudioCache(10, 10, 6);
        TtsAudioCache.CacheKey k1 = new TtsAudioCache.CacheKey("a", TargetLanguage.EN, "Zira", 0);
        TtsAudioCache.CacheKey k2 = new TtsAudioCache.CacheKey("b", TargetLanguage.EN, "Zira", 0);
        TtsAudioCache.CacheKey k3 = new TtsAudioCache.CacheKey("c", TargetLanguage.EN, "Zira", 0);

        // Bỏ qua giá trị null, rỗng hoặc vượt ngưỡng từng mục (> 6 byte)
        cache.put(k1, null);
        cache.put(k1, new byte[0]);
        cache.put(k1, new byte[7]);
        assertEquals(0, cache.size());
        assertEquals(0L, cache.totalBytes());

        cache.put(k1, new byte[5]);
        cache.put(k2, new byte[5]);
        assertEquals(2, cache.size());
        assertEquals(10L, cache.totalBytes());

        // Ghi đè k2 bằng 3 byte -> tổng còn 8 byte
        cache.put(k2, new byte[3]);
        assertEquals(2, cache.size());
        assertEquals(8L, cache.totalBytes());

        // Thêm k3 (5 byte) vượt ngân sách 10 byte -> phải loại bỏ k1 (5 byte)
        cache.put(k3, new byte[5]);
        assertNull(cache.get(k1));
        assertEquals(2, cache.size());
        assertEquals(8L, cache.totalBytes());

        cache.clear();
        assertEquals(0, cache.size());
        assertEquals(0L, cache.totalBytes());
        assertNull(cache.get(k2));
    }
}
