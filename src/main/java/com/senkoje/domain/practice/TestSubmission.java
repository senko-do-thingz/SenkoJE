package com.senkoje.domain.practice;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Bài làm bất biến do người học nộp cho {@link TestGrader} chấm điểm.
 *
 * @param selectedChoices ánh xạ questionNumber -> lựa chọn cho câu trắc nghiệm MULTIPLE_CHOICE
 * @param writtenAnswers ánh xạ questionNumber -> chuỗi người học gõ cho câu WRITTEN
 * @param trueFalseAnswers ánh xạ questionNumber -> giá trị Đúng/Sai cho câu TRUE_FALSE
 * @param matchingAnswers ánh xạ questionNumber -> (cardId -> chuỗi đáp án được nối) cho câu MATCHING
 */
public record TestSubmission(
        Map<Integer, String> selectedChoices,
        Map<Integer, String> writtenAnswers,
        Map<Integer, Boolean> trueFalseAnswers,
        Map<Integer, Map<Long, String>> matchingAnswers
) {

    /**
     * Đảm bảo toàn bộ bản đồ đáp án đều bất biến và không chứa null ở cấp ngoài cùng.
     */
    public TestSubmission {
        selectedChoices = copyImmutableMap(selectedChoices);
        writtenAnswers = copyImmutableMap(writtenAnswers);
        trueFalseAnswers = copyImmutableMap(trueFalseAnswers);
        matchingAnswers = copyImmutableNestedMap(matchingAnswers);
    }

    /**
     * Tạo bộ dựng {@link Builder} giúp gom câu trả lời thuận tiện theo từng câu hỏi.
     *
     * @return đối tượng Builder mới
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Trả về bài làm trống (không trả lời câu nào).
     *
     * @return bài làm rỗng
     */
    public static TestSubmission empty() {
        return new TestSubmission(Map.of(), Map.of(), Map.of(), Map.of());
    }

    private static <K, V> Map<K, V> copyImmutableMap(Map<K, V> source) {
        if (source == null || source.isEmpty()) {
            return Map.of();
        }
        return Collections.unmodifiableMap(new LinkedHashMap<>(source));
    }

    private static Map<Integer, Map<Long, String>> copyImmutableNestedMap(Map<Integer, Map<Long, String>> source) {
        if (source == null || source.isEmpty()) {
            return Map.of();
        }
        Map<Integer, Map<Long, String>> copy = new LinkedHashMap<>();
        for (Map.Entry<Integer, Map<Long, String>> entry : source.entrySet()) {
            copy.put(entry.getKey(), copyImmutableMap(entry.getValue()));
        }
        return Collections.unmodifiableMap(copy);
    }

    /**
     * Bộ dựng từng bước cho {@link TestSubmission}.
     */
    public static final class Builder {
        private final Map<Integer, String> selectedChoices = new LinkedHashMap<>();
        private final Map<Integer, String> writtenAnswers = new LinkedHashMap<>();
        private final Map<Integer, Boolean> trueFalseAnswers = new LinkedHashMap<>();
        private final Map<Integer, Map<Long, String>> matchingAnswers = new LinkedHashMap<>();

        /**
         * Ghi nhận đáp án chọn cho câu trắc nghiệm.
         *
         * @param questionNumber số thứ tự câu hỏi
         * @param choice phương án đã chọn
         * @return chính đối tượng Builder này
         */
        public Builder multipleChoice(int questionNumber, String choice) {
            selectedChoices.put(questionNumber, choice);
            return this;
        }

        /**
         * Ghi nhận đáp án gõ tay cho câu tự luận.
         *
         * @param questionNumber số thứ tự câu hỏi
         * @param answer chuỗi đã nhập
         * @return chính đối tượng Builder này
         */
        public Builder written(int questionNumber, String answer) {
            writtenAnswers.put(questionNumber, answer);
            return this;
        }

        /**
         * Ghi nhận lựa chọn Đúng/Sai cho câu TRUE_FALSE.
         *
         * @param questionNumber số thứ tự câu hỏi
         * @param value true nếu chọn Đúng, false nếu chọn Sai
         * @return chính đối tượng Builder này
         */
        public Builder trueFalse(int questionNumber, boolean value) {
            trueFalseAnswers.put(questionNumber, value);
            return this;
        }

        /**
         * Ghi nhận bảng ghép cặp cho câu hỏi MATCHING.
         *
         * @param questionNumber số thứ tự khối câu hỏi nối cặp
         * @param cardToAnswer ánh xạ cardId -> đáp án người học nối
         * @return chính đối tượng Builder này
         */
        public Builder matching(int questionNumber, Map<Long, String> cardToAnswer) {
            matchingAnswers.put(questionNumber, cardToAnswer == null ? Map.of() : new LinkedHashMap<>(cardToAnswer));
            return this;
        }

        /**
         * Xây dựng đối tượng {@link TestSubmission} bất biến.
         *
         * @return bài làm hoàn chỉnh
         */
        public TestSubmission build() {
            return new TestSubmission(selectedChoices, writtenAnswers, trueFalseAnswers, matchingAnswers);
        }
    }
}
