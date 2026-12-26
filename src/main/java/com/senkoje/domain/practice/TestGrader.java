package com.senkoje.domain.practice;

import com.senkoje.domain.model.ReviewRating;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Bộ chấm điểm thuần miền cho đề kiểm tra {@link TestSheet}.
 * Chấm đầy đủ 4 dạng câu hỏi (MULTIPLE_CHOICE, WRITTEN, TRUE_FALSE, MATCHING),
 * tổng hợp danh sách thẻ sai và tính ánh xạ điểm bàn giao FSRS-6 theo đúng Hợp đồng 2
 * (loại bỏ hoàn toàn TRUE_FALSE và MATCHING, giới hạn MULTIPLE_CHOICE tối đa ở HARD).
 */
public class TestGrader {

    private final AnswerMatcher answerMatcher;

    /**
     * Khởi tạo bộ chấm đề kiểm tra với {@link AnswerMatcher} mặc định.
     */
    public TestGrader() {
        this(new AnswerMatcher());
    }

    /**
     * Khởi tạo bộ chấm đề kiểm tra với bộ chấm đáp án gõ tay được tiêm vào.
     *
     * @param answerMatcher bộ chấm đáp án gõ tay dùng cho câu WRITTEN
     */
    public TestGrader(AnswerMatcher answerMatcher) {
        this.answerMatcher = answerMatcher == null ? new AnswerMatcher() : answerMatcher;
    }

    /**
     * Chấm toàn bộ bài làm của người học dựa trên đề kiểm tra đã sinh.
     *
     * @param sheet đề kiểm tra gốc
     * @param submission bài làm người học đã nộp (nếu null sẽ coi như bài làm trống)
     * @return báo cáo chấm điểm chi tiết {@link TestGradeReport}
     */
    public TestGradeReport grade(TestSheet sheet, TestSubmission submission) {
        Objects.requireNonNull(sheet, "sheet must not be null");
        TestSubmission effectiveSubmission = submission == null ? TestSubmission.empty() : submission;

        List<TestItemGrade> itemGrades = new ArrayList<>(sheet.totalItems());
        Map<Long, PracticeCard> missedById = new LinkedHashMap<>();
        Map<TestQuestionType, int[]> countsByType = new EnumMap<>(TestQuestionType.class);
        Map<Long, ReviewRating> eligibleFsrsRatings = new LinkedHashMap<>();

        int totalItems = 0;
        int correctItems = 0;

        for (TestQuestion question : sheet.questions()) {
            List<TestItemGrade> grades = gradeQuestion(question, sheet.config(), effectiveSubmission);
            for (TestItemGrade itemGrade : grades) {
                itemGrades.add(itemGrade);
                totalItems++;
                int[] bucket = countsByType.computeIfAbsent(itemGrade.questionType(), ignored -> new int[2]);
                bucket[0]++;
                if (itemGrade.correct()) {
                    correctItems++;
                    bucket[1]++;
                } else {
                    missedById.putIfAbsent(itemGrade.card().cardId(), itemGrade.card());
                }
                itemGrade.eligibleFsrsRating().ifPresent(
                        rating -> eligibleFsrsRatings.put(itemGrade.card().cardId(), rating)
                );
            }
        }

        Map<TestQuestionType, TestGradeReport.TypeScoreBreakdown> breakdown = new LinkedHashMap<>();
        for (Map.Entry<TestQuestionType, int[]> entry : countsByType.entrySet()) {
            int[] values = entry.getValue();
            breakdown.put(entry.getKey(), new TestGradeReport.TypeScoreBreakdown(values[0], values[1]));
        }

        double scorePercent = totalItems == 0 ? 0.0 : (correctItems * 100.0) / totalItems;
        return new TestGradeReport(
                totalItems,
                correctItems,
                scorePercent,
                itemGrades,
                List.copyOf(missedById.values()),
                breakdown,
                eligibleFsrsRatings
        );
    }

    private List<TestItemGrade> gradeQuestion(
            TestQuestion question,
            TestConfig config,
            TestSubmission submission
    ) {
        return switch (question) {
            case TestQuestion.MultipleChoiceQuestion mcq -> List.of(gradeMultipleChoice(mcq, submission));
            case TestQuestion.WrittenQuestion written -> List.of(gradeWritten(written, config, submission));
            case TestQuestion.TrueFalseQuestion tf -> List.of(gradeTrueFalse(tf, submission));
            case TestQuestion.MatchingQuestion matching -> gradeMatching(matching, submission);
        };
    }

    private TestItemGrade gradeMultipleChoice(
            TestQuestion.MultipleChoiceQuestion question,
            TestSubmission submission
    ) {
        String submitted = submission.selectedChoices().get(question.questionNumber());
        String trimmedSubmitted = submitted == null ? "" : submitted.trim();
        boolean correct = !trimmedSubmitted.isEmpty()
                && trimmedSubmitted.equals(question.correctAnswer().trim());

        // Hợp đồng 2: trắc nghiệm chỉ giới hạn tối đa ở HARD khi đúng, và AGAIN khi sai
        ReviewRating rating = correct ? ReviewRating.HARD : ReviewRating.AGAIN;
        return new TestItemGrade(
                question.questionNumber(),
                TestQuestionType.MULTIPLE_CHOICE,
                question.card(),
                correct,
                trimmedSubmitted,
                question.correctAnswer(),
                null,
                Optional.of(rating)
        );
    }

    private TestItemGrade gradeWritten(
            TestQuestion.WrittenQuestion question,
            TestConfig config,
            TestSubmission submission
    ) {
        String submitted = submission.writtenAnswers().get(question.questionNumber());
        String rawSubmitted = submitted == null ? "" : submitted.trim();

        AnswerMatchResult matchResult = answerMatcher.match(
                question.card(),
                question.effectiveDirection(),
                rawSubmitted,
                config.matchOptions()
        );
        boolean correct = matchResult.isAccepted();

        // Hợp đồng 2: tự luận chính xác -> GOOD, gần đúng -> HARD, sai -> AGAIN
        ReviewRating rating;
        if (matchResult.isExact()) {
            rating = ReviewRating.GOOD;
        } else if (matchResult.isNearMatch()) {
            rating = ReviewRating.HARD;
        } else {
            rating = ReviewRating.AGAIN;
        }

        return new TestItemGrade(
                question.questionNumber(),
                TestQuestionType.WRITTEN,
                question.card(),
                correct,
                rawSubmitted,
                question.expectedAnswer(),
                matchResult,
                Optional.of(rating)
        );
    }

    private TestItemGrade gradeTrueFalse(
            TestQuestion.TrueFalseQuestion question,
            TestSubmission submission
    ) {
        Boolean submitted = submission.trueFalseAnswers().get(question.questionNumber());
        boolean correct = submitted != null && submitted == question.statementTrue();
        String submittedLabel = submitted == null ? "" : Boolean.toString(submitted);
        String expectedLabel = Boolean.toString(question.statementTrue());

        // Hợp đồng 2: loại bỏ hoàn toàn câu Đúng/Sai khỏi bàn giao FSRS-6 (tỷ lệ đoán 50%)
        return new TestItemGrade(
                question.questionNumber(),
                TestQuestionType.TRUE_FALSE,
                question.card(),
                correct,
                submittedLabel,
                expectedLabel,
                null,
                Optional.empty()
        );
    }

    private List<TestItemGrade> gradeMatching(
            TestQuestion.MatchingQuestion question,
            TestSubmission submission
    ) {
        Map<Long, String> submittedPairs = submission.matchingAnswers()
                .getOrDefault(question.questionNumber(), Map.of());
        List<TestItemGrade> grades = new ArrayList<>(question.pairs().size());

        for (MatchingPair pair : question.pairs()) {
            String submitted = submittedPairs.get(pair.cardId());
            String trimmedSubmitted = submitted == null ? "" : submitted.trim();
            boolean correct = !trimmedSubmitted.isEmpty()
                    && trimmedSubmitted.equals(pair.answerText().trim());

            // Hợp đồng 2: loại bỏ hoàn toàn câu nối cặp khỏi bàn giao FSRS-6 (có thể đoán bằng loại trừ)
            grades.add(new TestItemGrade(
                    question.questionNumber(),
                    TestQuestionType.MATCHING,
                    pair.card(),
                    correct,
                    trimmedSubmitted,
                    pair.answerText(),
                    null,
                    Optional.empty()
            ));
        }
        return grades;
    }
}
