package com.senkoje.infrastructure.dictionary;

import com.senkoje.domain.model.DictionaryEntry;
import com.senkoje.domain.model.DictionaryLanguage;
import java.util.List;
import java.util.Objects;

/**
 * Gói dữ liệu từ điển ngoại tuyến đã được nạp từ tài nguyên JSON đóng gói sẵn trong ứng dụng.
 *
 * @param datasetKey khóa định danh bộ dữ liệu (ví dụ: "ja_dictionary_core")
 * @param version phiên bản dữ liệu dùng để kiểm tra nạp lặp lại an toàn
 * @param language ngôn ngữ của bộ từ điển (JA hoặc EN)
 * @param entries danh sách bất biến các mục từ đã được chuẩn hóa khóa tìm kiếm
 */
public record OfflineDictionaryDataset(
        String datasetKey,
        String version,
        DictionaryLanguage language,
        List<DictionaryEntry> entries
) {

    public OfflineDictionaryDataset {
        if (datasetKey == null || datasetKey.isBlank()) {
            throw new IllegalArgumentException("datasetKey must not be null or blank");
        }
        if (version == null || version.isBlank()) {
            throw new IllegalArgumentException("version must not be null or blank");
        }
        datasetKey = datasetKey.trim();
        version = version.trim();
        language = Objects.requireNonNull(language, "language must not be null");
        entries = entries == null ? List.of() : List.copyOf(entries);
    }
}
