package com.senkoje.domain.practice;

import java.util.List;
import java.util.Objects;

/**
 * Đề kiểm tra bất biến hoàn chỉnh do {@link TestGenerator} sinh ra.
 *
 * @param config cấu hình đã dùng để sinh đề
 * @param questions danh sách tuần tự các câu hỏi (đã đánh số từ 1)
 * @param totalItems tổng số mục thẻ được chấm điểm trên toàn đề
 */
public record TestSheet(
        TestConfig config,
        List<TestQuestion> questions,
        int totalItems
) {

    /**
     * Bảo vệ tính bất biến cho danh sách câu hỏi và cấu hình đề.
     */
    public TestSheet {
        Objects.requireNonNull(config, "config must not be null");
        questions = questions == null ? List.of() : List.copyOf(questions);
        if (totalItems < 0) {
            throw new IllegalArgumentException("totalItems must not be negative");
        }
    }

    /**
     * Kiểm tra đề kiểm tra có trống hay không.
     *
     * @return true nếu đề không có câu hỏi nào
     */
    public boolean isEmpty() {
        return questions.isEmpty();
    }
}
