package com.senkoje.domain.generator;

import com.senkoje.domain.model.ProficiencyLevel;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Bản ghi bất biến biểu diễn một mẫu câu cho một điểm ngữ pháp cụ thể,
 * kèm cấp độ từ vựng tối thiểu và khuôn mẫu dịch song ngữ tùy chọn.
 *
 * @param id mã định danh duy nhất của mẫu câu
 * @param grammarPointId mã điểm ngữ pháp tương ứng trong thư viện học liệu
 * @param minVocabLevel cấp độ từ vựng tối thiểu yêu cầu để dùng mẫu câu này
 * @param parts danh sách thứ tự các thành phần tạo câu
 * @param translationVi khuôn mẫu dịch tiếng Việt có chứa chỗ trống {SLOT} hoặc {SLOT|mặc định} (có thể null)
 * @param translationEn khuôn mẫu dịch tiếng Anh có chứa chỗ trống {SLOT} hoặc {SLOT|default} (có thể null)
 */
public record SentenceTemplate(
        String id,
        String grammarPointId,
        ProficiencyLevel minVocabLevel,
        List<TemplatePart> parts,
        String translationVi,
        String translationEn
) {

    /**
     * Kiểm tra các điều kiện bất biến và chuẩn hóa danh sách thành phần bất biến.
     */
    public SentenceTemplate {
        id = requireNonBlank(id, "id");
        grammarPointId = requireNonBlank(grammarPointId, "grammarPointId");
        Objects.requireNonNull(minVocabLevel, "minVocabLevel must not be null");
        Objects.requireNonNull(parts, "parts must not be null");
        if (parts.isEmpty()) {
            throw new IllegalArgumentException("SentenceTemplate parts must not be empty");
        }
        for (TemplatePart part : parts) {
            Objects.requireNonNull(part, "SentenceTemplate part must not be null");
        }
        parts = List.copyOf(parts);
        translationVi = trimToNull(translationVi);
        translationEn = trimToNull(translationEn);
    }

    /**
     * Trả về tập toàn bộ tên ô từ vựng được khai báo trong mẫu câu (cả bắt buộc lẫn tùy chọn).
     *
     * @return tập bất biến tên các ô từ vựng
     */
    public Set<String> declaredSlotNames() {
        Set<String> names = new LinkedHashSet<>();
        for (TemplatePart part : parts) {
            part.collectSlotNames(names);
        }
        return Set.copyOf(names);
    }

    private static String requireNonBlank(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " must not be null or blank");
        }
        return value.trim();
    }

    private static String trimToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
