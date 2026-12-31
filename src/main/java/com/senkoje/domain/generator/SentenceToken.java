package com.senkoje.domain.generator;

import com.senkoje.domain.model.ProficiencyLevel;

/**
 * Bản ghi bất biến biểu diễn một đơn vị từ hoặc đoạn chữ trong câu đã sinh,
 * mang sẵn mặt chữ, cách đọc, khóa từ điển tùy chọn và siêu dữ liệu từ vựng
 * để tầng ứng dụng dựng Furigana hoặc tra cứu tương tác mà không cần gọi Kuromoji.
 *
 * @param surface mặt chữ hiển thị của token (đã chia thể nếu là động từ/tính từ)
 * @param reading cách đọc tương ứng của token
 * @param entryKey khóa mục từ trong từ điển lõi (null đối với văn bản cố định hoặc từ nội tuyến)
 * @param baseForm dạng nguyên thể từ điển của từ (mặc định bằng surface nếu không có)
 * @param baseReading cách đọc dạng nguyên thể từ điển (mặc định bằng reading nếu không có)
 * @param partOfSpeech từ loại đã chuẩn hóa của token (null đối với văn bản cố định)
 * @param level trình độ ngôn ngữ của từ vựng (null đối với văn bản cố định)
 * @param glossVi nghĩa ngắn tiếng Việt của từ vựng (có thể null)
 * @param glossEn nghĩa ngắn tiếng Anh của từ vựng (có thể null)
 * @param literal cờ cho biết token là văn bản cố định trong mẫu câu (true) hay là từ từ ô slot (false)
 */
public record SentenceToken(
        String surface,
        String reading,
        String entryKey,
        String baseForm,
        String baseReading,
        String partOfSpeech,
        ProficiencyLevel level,
        String glossVi,
        String glossEn,
        boolean literal
) {

    /**
     * Xác thực mặt chữ và cách đọc không rỗng, đồng thời chuẩn hóa các trường tùy chọn
     * và đặt mặc định baseForm/baseReading khi rỗng.
     */
    public SentenceToken {
        if (surface == null || surface.isEmpty()) {
            throw new IllegalArgumentException("SentenceToken surface must not be null or empty");
        }
        if (reading == null || reading.isEmpty()) {
            throw new IllegalArgumentException("SentenceToken reading must not be null or empty");
        }
        entryKey = normalizeToNull(entryKey);
        baseForm = (baseForm == null || baseForm.isBlank()) ? surface : baseForm.trim();
        baseReading = (baseReading == null || baseReading.isBlank()) ? reading : baseReading.trim();
        partOfSpeech = normalizeToNull(partOfSpeech);
        glossVi = normalizeToNull(glossVi);
        glossEn = normalizeToNull(glossEn);
    }

    /**
     * Hàm khởi tạo tương thích ngược chỉ nhận mặt chữ, cách đọc và khóa từ điển tùy chọn.
     *
     * @param surface mặt chữ hiển thị của token
     * @param reading cách đọc tương ứng của token
     * @param entryKey khóa mục từ trong từ điển lõi (có thể null)
     */
    public SentenceToken(String surface, String reading, String entryKey) {
        this(surface, reading, entryKey, surface, reading, null, null, null, null,
                entryKey == null || entryKey.isBlank());
    }

    /**
     * Kiểm tra token này có thể nhấp chọn để tra cứu từ vựng/chữ Hán hay không.
     *
     * @return true nếu là từ được điền từ ô slot (không phải văn bản cố định)
     */
    public boolean isInspectable() {
        return !literal;
    }

    private static String normalizeToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
