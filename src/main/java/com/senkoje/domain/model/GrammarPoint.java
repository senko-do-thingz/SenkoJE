package com.senkoje.domain.model;

import java.util.List;
import java.util.Objects;

/**
 * Mô hình miền bất biến đại diện cho một điểm lý thuyết ngữ pháp tiếng Nhật (N5-N1) hoặc tiếng Anh (A1-C2).
 *
 * @param id mã định danh duy nhất của điểm ngữ pháp
 * @param language ngôn ngữ đích (JA hoặc EN)
 * @param level trình độ chuẩn (N5-N1 hoặc A1-C2)
 * @param title tiêu đề ngắn gọn của điểm ngữ pháp
 * @param pattern công thức hoặc cấu trúc ngữ pháp
 * @param summaryVi tóm tắt ý nghĩa bằng tiếng Việt
 * @param summaryEn tóm tắt ý nghĩa bằng tiếng Anh
 * @param explanationVi giải thích chi tiết cách dùng bằng tiếng Việt
 * @param explanationEn giải thích chi tiết cách dùng bằng tiếng Anh
 * @param usageNotesVi lưu ý sử dụng và lỗi thường gặp bằng tiếng Việt
 * @param usageNotesEn lưu ý sử dụng và lỗi thường gặp bằng tiếng Anh
 * @param examples danh sách câu ví dụ minh họa bất biến
 */
public record GrammarPoint(
        String id,
        TargetLanguage language,
        ProficiencyLevel level,
        String title,
        String pattern,
        String summaryVi,
        String summaryEn,
        String explanationVi,
        String explanationEn,
        String usageNotesVi,
        String usageNotesEn,
        List<GrammarExample> examples
) {

    public GrammarPoint {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("GrammarPoint id must not be blank");
        }
        Objects.requireNonNull(language, "GrammarPoint language must not be null");
        Objects.requireNonNull(level, "GrammarPoint level must not be null");
        if (title == null || title.isBlank()) {
            throw new IllegalArgumentException("GrammarPoint title must not be blank");
        }
        if (pattern == null || pattern.isBlank()) {
            throw new IllegalArgumentException("GrammarPoint pattern must not be blank");
        }
        if (summaryVi == null || summaryVi.isBlank()) {
            throw new IllegalArgumentException("GrammarPoint summaryVi must not be blank");
        }
        if (summaryEn == null || summaryEn.isBlank()) {
            throw new IllegalArgumentException("GrammarPoint summaryEn must not be blank");
        }
        if (explanationVi == null || explanationVi.isBlank()) {
            throw new IllegalArgumentException("GrammarPoint explanationVi must not be blank");
        }
        if (explanationEn == null || explanationEn.isBlank()) {
            throw new IllegalArgumentException("GrammarPoint explanationEn must not be blank");
        }
        if (examples == null || examples.isEmpty()) {
            throw new IllegalArgumentException("GrammarPoint must contain at least one example");
        }

        id = id.trim();
        title = title.trim();
        pattern = pattern.trim();
        summaryVi = summaryVi.trim();
        summaryEn = summaryEn.trim();
        explanationVi = explanationVi.trim();
        explanationEn = explanationEn.trim();
        usageNotesVi = usageNotesVi == null ? "" : usageNotesVi.trim();
        usageNotesEn = usageNotesEn == null ? "" : usageNotesEn.trim();
        examples = List.copyOf(examples);
    }
}
