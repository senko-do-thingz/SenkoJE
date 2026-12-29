package com.senkoje.domain.generator;

/**
 * Bản ghi bất biến biểu diễn một đơn vị từ hoặc đoạn chữ trong câu đã sinh,
 * mang sẵn mặt chữ, cách đọc và khóa từ điển tùy chọn để tầng ứng dụng dựng Furigana hoặc tra từ.
 *
 * @param surface mặt chữ hiển thị của token (đã chia thể nếu là động từ/tính từ)
 * @param reading cách đọc tương ứng của token
 * @param entryKey khóa mục từ trong từ điển lõi (null đối với văn bản cố định hoặc từ nội tuyến)
 */
public record SentenceToken(
        String surface,
        String reading,
        String entryKey
) {

    /**
     * Xác thực mặt chữ và cách đọc không rỗng, đồng thời chuẩn hóa entryKey rỗng về null.
     */
    public SentenceToken {
        if (surface == null || surface.isEmpty()) {
            throw new IllegalArgumentException("SentenceToken surface must not be null or empty");
        }
        if (reading == null || reading.isEmpty()) {
            throw new IllegalArgumentException("SentenceToken reading must not be null or empty");
        }
        entryKey = (entryKey == null || entryKey.isBlank()) ? null : entryKey.trim();
    }
}
