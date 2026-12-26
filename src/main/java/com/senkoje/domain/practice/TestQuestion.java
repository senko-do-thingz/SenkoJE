package com.senkoje.domain.practice;

import java.util.List;
import java.util.Objects;

/**
 * Hệ phân cấp giao diện kín (sealed interface) đại diện cho 4 dạng câu hỏi bất biến trong đề kiểm tra.
 */
public sealed interface TestQuestion
        permits TestQuestion.MultipleChoiceQuestion,
                TestQuestion.WrittenQuestion,
                TestQuestion.TrueFalseQuestion,
                TestQuestion.MatchingQuestion {

    /**
     * Số thứ tự câu hỏi trong đề kiểm tra (bắt đầu từ 1).
     *
     * @return số thứ tự câu hỏi
     */
    int questionNumber();

    /**
     * Phân loại dạng câu hỏi tương ứng.
     *
     * @return loại câu hỏi {@link TestQuestionType}
     */
    TestQuestionType type();

    /**
     * Chiều gợi ý thực tế áp dụng cho câu hỏi này.
     *
     * @return chiều gợi ý thực tế
     */
    PromptDirection effectiveDirection();

    /**
     * Danh sách thẻ học tập được đánh giá bởi câu hỏi này.
     *
     * @return danh sách bất biến các thẻ nguồn
     */
    List<PracticeCard> sourceCards();

    /**
     * Số mục chấm điểm tương ứng với câu hỏi (1 cho câu đơn, hoặc số cặp cho câu nối cặp).
     *
     * @return số mục chấm điểm
     */
    default int itemCount() {
        return sourceCards().size();
    }

    /**
     * Câu hỏi trắc nghiệm nhiều lựa chọn.
     *
     * @param questionNumber số thứ tự câu hỏi
     * @param card thẻ học tập nguồn
     * @param effectiveDirection chiều gợi ý thực tế
     * @param promptText nội dung câu hỏi hiển thị
     * @param options danh sách phương án lựa chọn đã xáo trộn
     * @param correctAnswer phương án đúng
     */
    record MultipleChoiceQuestion(
            int questionNumber,
            PracticeCard card,
            PromptDirection effectiveDirection,
            String promptText,
            List<String> options,
            String correctAnswer
    ) implements TestQuestion {

        public MultipleChoiceQuestion {
            Objects.requireNonNull(card, "card must not be null");
            Objects.requireNonNull(effectiveDirection, "effectiveDirection must not be null");
            promptText = promptText == null ? "" : promptText;
            options = options == null ? List.of() : List.copyOf(options);
            correctAnswer = correctAnswer == null ? "" : correctAnswer;
        }

        @Override
        public TestQuestionType type() {
            return TestQuestionType.MULTIPLE_CHOICE;
        }

        @Override
        public List<PracticeCard> sourceCards() {
            return List.of(card);
        }
    }

    /**
     * Câu hỏi tự luận gõ đáp án (bao gồm cả TERM_TO_READING và bài điền khuyết Cloze).
     * Không bao giờ được sinh cho thẻ GRAMMAR theo Hợp đồng 6.
     *
     * @param questionNumber số thứ tự câu hỏi
     * @param card thẻ học tập nguồn
     * @param effectiveDirection chiều gợi ý thực tế dùng khi chấm bằng AnswerMatcher
     * @param promptText nội dung câu hỏi hiển thị
     * @param expectedAnswer đáp án chuẩn để đối chiếu
     * @param clozePrompt dữ liệu điền khuyết nguyên văn nếu áp dụng (có thể null)
     */
    record WrittenQuestion(
            int questionNumber,
            PracticeCard card,
            PromptDirection effectiveDirection,
            String promptText,
            String expectedAnswer,
            ClozePrompt clozePrompt
    ) implements TestQuestion {

        public WrittenQuestion {
            Objects.requireNonNull(card, "card must not be null");
            Objects.requireNonNull(effectiveDirection, "effectiveDirection must not be null");
            promptText = promptText == null ? "" : promptText;
            expectedAnswer = expectedAnswer == null ? "" : expectedAnswer;
        }

        @Override
        public TestQuestionType type() {
            return TestQuestionType.WRITTEN;
        }

        @Override
        public List<PracticeCard> sourceCards() {
            return List.of(card);
        }

        /**
         * Kiểm tra câu tự luận này có sử dụng định dạng điền khuyết ngữ cảnh hay không.
         *
         * @return true nếu có đính kèm {@link ClozePrompt}
         */
        public boolean isCloze() {
            return clozePrompt != null;
        }
    }

    /**
     * Câu hỏi Đúng / Sai ghép giữa nội dung gợi ý và một đáp án hiển thị.
     * Không được phép bàn giao sang FSRS-6 theo Hợp đồng 2.
     *
     * @param questionNumber số thứ tự câu hỏi
     * @param card thẻ học tập nguồn
     * @param effectiveDirection chiều gợi ý thực tế
     * @param promptText nội dung gợi ý
     * @param displayedAnswer đáp án được ghép để người học nhận định Đúng hoặc Sai
     * @param statementTrue true nếu cặp ghép là chính xác, false nếu là đáp án nhiễu
     * @param actualCorrectAnswer đáp án đúng thực sự của thẻ để hiển thị khi xem lại
     */
    record TrueFalseQuestion(
            int questionNumber,
            PracticeCard card,
            PromptDirection effectiveDirection,
            String promptText,
            String displayedAnswer,
            boolean statementTrue,
            String actualCorrectAnswer
    ) implements TestQuestion {

        public TrueFalseQuestion {
            Objects.requireNonNull(card, "card must not be null");
            Objects.requireNonNull(effectiveDirection, "effectiveDirection must not be null");
            promptText = promptText == null ? "" : promptText;
            displayedAnswer = displayedAnswer == null ? "" : displayedAnswer;
            actualCorrectAnswer = actualCorrectAnswer == null ? "" : actualCorrectAnswer;
        }

        @Override
        public TestQuestionType type() {
            return TestQuestionType.TRUE_FALSE;
        }

        @Override
        public List<PracticeCard> sourceCards() {
            return List.of(card);
        }
    }

    /**
     * Khối câu hỏi nối cặp giữa danh sách mục gợi ý và danh sách đáp án đã xáo trộn.
     * Không được phép bàn giao sang FSRS-6 theo Hợp đồng 2.
     *
     * @param questionNumber số thứ tự khối câu hỏi
     * @param effectiveDirection chiều gợi ý thực tế
     * @param pairs danh sách các cặp ghép nối đúng thuộc khối này
     * @param shuffledAnswerChoices danh sách đáp án ở cột đối ứng đã được xáo trộn
     */
    record MatchingQuestion(
            int questionNumber,
            PromptDirection effectiveDirection,
            List<MatchingPair> pairs,
            List<String> shuffledAnswerChoices
    ) implements TestQuestion {

        public MatchingQuestion {
            Objects.requireNonNull(effectiveDirection, "effectiveDirection must not be null");
            pairs = pairs == null ? List.of() : List.copyOf(pairs);
            shuffledAnswerChoices = shuffledAnswerChoices == null ? List.of() : List.copyOf(shuffledAnswerChoices);
        }

        @Override
        public TestQuestionType type() {
            return TestQuestionType.MATCHING;
        }

        @Override
        public List<PracticeCard> sourceCards() {
            return pairs.stream().map(MatchingPair::card).toList();
        }
    }
}
