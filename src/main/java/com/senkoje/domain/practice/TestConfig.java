package com.senkoje.domain.practice;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

/**
 * Cấu hình bất biến để sinh đề kiểm tra bằng {@link TestGenerator}.
 *
 * @param questionCount số lượng thẻ mục tiêu tối đa trong đề kiểm tra (phải >= 1)
 * @param direction chiều gợi ý của đề kiểm tra
 * @param enabledTypes tập các loại câu hỏi được bật (không được rỗng)
 * @param enableCloze bật chế độ điền khuyết ngữ cảnh từ câu ví dụ nguyên văn cho câu hỏi tự luận WRITTEN
 * @param matchOptions tùy chọn chấm đáp án gõ tay áp dụng cho câu hỏi WRITTEN
 */
public record TestConfig(
        int questionCount,
        PromptDirection direction,
        Set<TestQuestionType> enabledTypes,
        boolean enableCloze,
        AnswerMatchOptions matchOptions
) {

    /**
     * Số lượng câu hỏi mặc định của một đề kiểm tra.
     */
    public static final int DEFAULT_QUESTION_COUNT = 10;

    /**
     * Hằng số biểu thị yêu cầu kiểm tra toàn bộ thẻ hợp lệ hiện có trong phạm vi.
     */
    public static final int ALL_QUESTIONS = Integer.MAX_VALUE;

    /**
     * Kiểm tra tính hợp lệ và đảm bảo tập loại câu hỏi được sao chép bất biến.
     */
    public TestConfig {
        if (questionCount < 1) {
            throw new IllegalArgumentException("questionCount must be at least 1");
        }
        Objects.requireNonNull(direction, "direction must not be null");
        if (enabledTypes == null || enabledTypes.isEmpty()) {
            throw new IllegalArgumentException("At least one TestQuestionType must be enabled");
        }
        EnumSet<TestQuestionType> copy = EnumSet.copyOf(enabledTypes);
        enabledTypes = Collections.unmodifiableSet(copy);
        matchOptions = matchOptions == null ? AnswerMatchOptions.defaults() : matchOptions;
    }

    /**
     * Trả về cấu hình mặc định: 10 câu hỏi, chiều từ -> nghĩa, bật đủ 4 dạng câu hỏi, tắt Cloze.
     *
     * @return cấu hình kiểm tra mặc định
     */
    public static TestConfig defaults() {
        return new TestConfig(
                DEFAULT_QUESTION_COUNT,
                PromptDirection.TERM_TO_MEANING,
                EnumSet.allOf(TestQuestionType.class),
                false,
                AnswerMatchOptions.defaults()
        );
    }
}
