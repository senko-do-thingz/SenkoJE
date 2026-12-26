package com.senkoje.domain.practice;

import java.util.Objects;

/**
 * Cấu hình bất biến cho một phiên luyện tập theo vòng trong {@link LearnRoundEngine}.
 *
 * @param roundSize số thẻ tối đa trong mỗi vòng (mặc định 7 thẻ/vòng)
 * @param direction chiều gợi ý mong muốn cho các bước luyện tập
 * @param enableCloze bật chế độ điền khuyết ngữ cảnh từ câu ví dụ nguyên văn ở Giai đoạn 2 (nếu có)
 * @param matchOptions tùy chọn chấm đáp án gõ tay dùng cho {@link AnswerMatcher}
 */
public record LearnRoundConfig(
        int roundSize,
        PromptDirection direction,
        boolean enableCloze,
        AnswerMatchOptions matchOptions
) {

    /**
     * Số thẻ mặc định trong mỗi vòng của chế độ Learn.
     */
    public static final int DEFAULT_ROUND_SIZE = 7;

    /**
     * Kiểm tra tính hợp lệ của kích thước vòng và các đối tượng cấu hình bắt buộc.
     */
    public LearnRoundConfig {
        if (roundSize < 1) {
            throw new IllegalArgumentException("roundSize must be at least 1");
        }
        Objects.requireNonNull(direction, "direction must not be null");
        matchOptions = matchOptions == null ? AnswerMatchOptions.defaults() : matchOptions;
    }

    /**
     * Trả về cấu hình mặc định: 7 thẻ/vòng, chiều từ -> nghĩa, tắt Cloze, chấm bài mặc định.
     *
     * @return cấu hình Learn mặc định
     */
    public static LearnRoundConfig defaults() {
        return new LearnRoundConfig(
                DEFAULT_ROUND_SIZE,
                PromptDirection.TERM_TO_MEANING,
                false,
                AnswerMatchOptions.defaults()
        );
    }
}
