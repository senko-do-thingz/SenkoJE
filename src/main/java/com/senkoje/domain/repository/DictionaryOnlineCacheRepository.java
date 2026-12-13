package com.senkoje.domain.repository;

import com.senkoje.domain.model.DictionaryEntry;
import com.senkoje.domain.model.DictionaryLanguage;
import java.time.Instant;
import java.util.List;

/**
 * Giao diện kho lưu trữ bộ nhớ đệm cục bộ cho các mục từ tra cứu từ điển trực tuyến (tùy chọn).
 * Tách biệt khỏi bảng từ điển ngoại tuyến để các lần cập nhật dữ liệu ngoại tuyến không xóa bộ đệm.
 */
public interface DictionaryOnlineCacheRepository {

    /**
     * Tìm các mục từ đã được lưu đệm cho một ngôn ngữ và chuỗi truy vấn đã chuẩn hóa.
     *
     * @param language ngôn ngữ từ điển (JA hoặc EN)
     * @param normalizedQuery chuỗi truy vấn đã chuẩn hóa (trim, chữ thường)
     * @return danh sách mục từ đã lưu đệm (rỗng nếu chưa có)
     */
    List<DictionaryEntry> findByLanguageAndQuery(DictionaryLanguage language, String normalizedQuery);

    /**
     * Lưu các mục từ vừa tải từ API trực tuyến vào bộ nhớ đệm cục bộ một cách lũy đẳng.
     *
     * @param language ngôn ngữ từ điển
     * @param normalizedQuery chuỗi truy vấn đã chuẩn hóa
     * @param entries danh sách mục từ cần lưu đệm
     * @param sourceProvider tên nhà cung cấp API (ví dụ: jisho, freedictionary)
     * @param fetchedAt thời điểm tải dữ liệu theo chuẩn UTC
     */
    void saveEntries(
            DictionaryLanguage language,
            String normalizedQuery,
            List<DictionaryEntry> entries,
            String sourceProvider,
            Instant fetchedAt
    );

    /**
     * Đếm tổng số mục từ đang được lưu trong bảng bộ nhớ đệm trực tuyến.
     *
     * @return số lượng bản ghi đã lưu đệm
     */
    long countCachedEntries();
}
