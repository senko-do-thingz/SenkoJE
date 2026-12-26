package com.senkoje.domain.practice;

/**
 * Giao diện hàm thuần miền dùng để chuẩn hóa chuỗi cách đọc tiếng Nhật (ví dụ Romaji sang Kana)
 * mà không tạo phụ thuộc trực tiếp từ tầng miền sang tầng hạ tầng NLP.
 */
@FunctionalInterface
public interface ReadingNormalizer {

    /**
     * Chuyển đổi chuỗi đầu vào (có thể là Romaji, Katakana hoặc Hiragana) sang dạng Kana chuẩn hóa.
     *
     * @param input chuỗi đầu vào cần chuẩn hóa
     * @return chuỗi sau khi chuẩn hóa sang Kana
     */
    String normalizeToKana(String input);

    /**
     * Trả về bộ chuẩn hóa đồng nhất không biến đổi chuỗi (dùng làm mặc định an toàn).
     *
     * @return đối tượng {@link ReadingNormalizer} trả về chính chuỗi đầu vào
     */
    static ReadingNormalizer identity() {
        return input -> input == null ? "" : input;
    }
}
