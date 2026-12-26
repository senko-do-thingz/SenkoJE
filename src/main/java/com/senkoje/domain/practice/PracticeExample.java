package com.senkoje.domain.practice;

/**
 * Bản ghi câu ví dụ gọn nhẹ dùng trong các bộ máy luyện tập miền thuần Java.
 *
 * @param sentence câu ví dụ bằng ngôn ngữ đích
 * @param translation bản dịch nghĩa của câu ví dụ (chuỗi rỗng nếu không có)
 */
public record PracticeExample(
        String sentence,
        String translation
) {

    /**
     * Chuẩn hóa dữ liệu đầu vào để đảm bảo không bao giờ chứa giá trị null.
     */
    public PracticeExample {
        sentence = sentence == null ? "" : sentence.trim();
        translation = translation == null ? "" : translation.trim();
    }

    /**
     * Kiểm tra câu ví dụ có nội dung không rỗng hay không.
     *
     * @return true nếu câu ví dụ có ít nhất một ký tự không phải khoảng trắng
     */
    public boolean hasSentence() {
        return !sentence.isEmpty();
    }
}
