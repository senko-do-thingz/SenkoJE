package com.senkoje.domain.generator;

import java.util.List;
import java.util.Objects;

/**
 * Bản ghi bất biến chứa kết quả một câu ví dụ đã được sinh hoàn chỉnh,
 * gồm danh sách token có trật tự cùng bản dịch tiếng Việt và tiếng Anh tùy chọn.
 *
 * @param grammarPointId mã điểm ngữ pháp của câu ví dụ
 * @param templateId mã mẫu câu đã được chọn để sinh câu này
 * @param tokens danh sách bất biến các token theo đúng thứ tự xuất hiện trong câu
 * @param translationVi bản dịch tiếng Việt (có thể null nếu mẫu câu không cung cấp)
 * @param translationEn bản dịch tiếng Anh (có thể null nếu mẫu câu không cung cấp)
 */
public record GeneratedSentence(
        String grammarPointId,
        String templateId,
        List<SentenceToken> tokens,
        String translationVi,
        String translationEn
) {

    /**
     * Kiểm tra điều kiện bất biến của câu đã sinh và sao chép bất biến danh sách token.
     */
    public GeneratedSentence {
        if (grammarPointId == null || grammarPointId.isBlank()) {
            throw new IllegalArgumentException("grammarPointId must not be null or blank");
        }
        if (templateId == null || templateId.isBlank()) {
            throw new IllegalArgumentException("templateId must not be null or blank");
        }
        Objects.requireNonNull(tokens, "tokens must not be null");
        if (tokens.isEmpty()) {
            throw new IllegalArgumentException("tokens must not be empty");
        }
        for (SentenceToken token : tokens) {
            Objects.requireNonNull(token, "token must not be null");
        }
        grammarPointId = grammarPointId.trim();
        templateId = templateId.trim();
        tokens = List.copyOf(tokens);
    }

    /**
     * Ghép toàn bộ mặt chữ của các token thành chuỗi câu hoàn chỉnh.
     *
     * @return chuỗi mặt chữ hoàn chỉnh của câu
     */
    public String surfaceText() {
        StringBuilder builder = new StringBuilder();
        for (SentenceToken token : tokens) {
            builder.append(token.surface());
        }
        return builder.toString();
    }

    /**
     * Ghép toàn bộ cách đọc của các token thành chuỗi cách đọc hoàn chỉnh.
     *
     * @return chuỗi cách đọc hoàn chỉnh của câu
     */
    public String readingText() {
        StringBuilder builder = new StringBuilder();
        for (SentenceToken token : tokens) {
            builder.append(token.reading());
        }
        return builder.toString();
    }
}
