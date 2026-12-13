package com.senkoje.domain.model;

/**
 * Câu ví dụ minh họa cho một điểm ngữ pháp trong thư viện lý thuyết tích hợp sẵn.
 *
 * @param sentence câu ví dụ bằng ngôn ngữ đích
 * @param reading cách đọc hoặc Furigana cho câu ví dụ tiếng Nhật (có thể rỗng với tiếng Anh)
 * @param meaningVi bản dịch tiếng Việt có dấu đầy đủ
 * @param meaningEn bản dịch tiếng Anh tương ứng
 */
public record GrammarExample(
        String sentence,
        String reading,
        String meaningVi,
        String meaningEn
) {

    public GrammarExample {
        if (sentence == null || sentence.isBlank()) {
            throw new IllegalArgumentException("Grammar example sentence must not be blank");
        }
        if (meaningVi == null || meaningVi.isBlank()) {
            throw new IllegalArgumentException("Grammar example Vietnamese meaning must not be blank");
        }
        if (meaningEn == null || meaningEn.isBlank()) {
            throw new IllegalArgumentException("Grammar example English meaning must not be blank");
        }
        sentence = sentence.trim();
        reading = reading == null ? "" : reading.trim();
        meaningVi = meaningVi.trim();
        meaningEn = meaningEn.trim();
    }
}
