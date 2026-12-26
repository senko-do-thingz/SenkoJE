package com.senkoje.domain.practice;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.DefinitionLanguage;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.ReviewRating;
import com.senkoje.domain.model.TargetLanguage;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Kiểm thử đơn vị cho {@link TestGenerator} và {@link TestGrader} xác minh đủ 4 dạng câu hỏi,
 * bảo vệ thẻ GRAMMAR không bao giờ rơi vào WRITTEN, chế độ TERM_TO_READING / Cloze
 * và lọc điểm bàn giao FSRS-6 theo Hợp đồng 2.
 */
class TestGeneratorAndGraderTest {

    private final TestGenerator generator = new TestGenerator();
    private final TestGrader grader = new TestGrader();

    @Test
    void shouldGenerateAllFourQuestionTypesGradeAccuratelyAndEnforceContract2FsrsRatings() {
        List<PracticeCard> deck = createEnglishDeck(10);
        TestConfig config = new TestConfig(
                10,
                PromptDirection.TERM_TO_MEANING,
                EnumSet.allOf(TestQuestionType.class),
                false,
                AnswerMatchOptions.defaults()
        );

        TestSheet sheet = generator.generate(deck, deck, config, null, new Random(123L));
        assertEquals(10, sheet.totalItems());

        // Bảo đảm đề có đủ cả 4 dạng câu hỏi khi đủ thẻ
        Set<TestQuestionType> generatedTypes = EnumSet.noneOf(TestQuestionType.class);
        for (TestQuestion q : sheet.questions()) {
            generatedTypes.add(q.type());
        }
        assertEquals(EnumSet.allOf(TestQuestionType.class), generatedTypes);

        // Nộp bài đúng toàn bộ mọi câu hỏi để kiểm tra điểm 100% và quy tắc Hợp đồng 2
        TestSubmission.Builder submissionBuilder = TestSubmission.builder();
        List<Long> writtenCardIds = new ArrayList<>();
        List<Long> mcqCardIds = new ArrayList<>();
        List<Long> trueFalseCardIds = new ArrayList<>();
        List<Long> matchingCardIds = new ArrayList<>();

        for (TestQuestion q : sheet.questions()) {
            switch (q) {
                case TestQuestion.MultipleChoiceQuestion mcq -> {
                    submissionBuilder.multipleChoice(mcq.questionNumber(), mcq.correctAnswer());
                    mcqCardIds.add(mcq.card().cardId());
                }
                case TestQuestion.WrittenQuestion written -> {
                    submissionBuilder.written(written.questionNumber(), written.expectedAnswer());
                    writtenCardIds.add(written.card().cardId());
                }
                case TestQuestion.TrueFalseQuestion tf -> {
                    submissionBuilder.trueFalse(tf.questionNumber(), tf.statementTrue());
                    trueFalseCardIds.add(tf.card().cardId());
                }
                case TestQuestion.MatchingQuestion matching -> {
                    Map<Long, String> pairs = new LinkedHashMap<>();
                    for (MatchingPair pair : matching.pairs()) {
                        pairs.put(pair.cardId(), pair.answerText());
                        matchingCardIds.add(pair.cardId());
                    }
                    submissionBuilder.matching(matching.questionNumber(), pairs);
                }
            }
        }

        TestGradeReport report = grader.grade(sheet, submissionBuilder.build());
        assertEquals(10, report.totalItems());
        assertEquals(10, report.correctItems());
        assertEquals(100.0, report.scorePercent(), 0.001);
        assertTrue(report.missedCards().isEmpty());
        assertEquals(4, report.breakdownByType().size());

        // Xác minh Hợp đồng 2: WRITTEN -> GOOD, MULTIPLE_CHOICE bị trần ở HARD, TRUE_FALSE & MATCHING bị loại hoàn toàn
        Map<Long, ReviewRating> fsrsRatings = report.eligibleFsrsRatings();
        for (Long id : writtenCardIds) {
            assertEquals(ReviewRating.GOOD, fsrsRatings.get(id));
        }
        for (Long id : mcqCardIds) {
            assertEquals(ReviewRating.HARD, fsrsRatings.get(id));
        }
        for (Long id : trueFalseCardIds) {
            assertFalse(fsrsRatings.containsKey(id));
        }
        for (Long id : matchingCardIds) {
            assertFalse(fsrsRatings.containsKey(id));
        }
    }

    @Test
    void shouldNeverGenerateWrittenQuestionsForGrammarCardsEvenWhenOnlyWrittenIsEnabled() {
        List<PracticeCard> grammarDeck = List.of(
                jaGrammar(1L, "N1 は N2 です", "N1 là N2"),
                jaGrammar(2L, "V(thể て) + ください", "Xin hãy làm V"),
                jaGrammar(3L, "V(thể ない) + でください", "Xin đừng làm V"),
                jaGrammar(4L, "A い + です", "Tính từ đuôi i lịch sự")
        );

        TestConfig writtenOnly = new TestConfig(
                4,
                PromptDirection.TERM_TO_MEANING,
                EnumSet.of(TestQuestionType.WRITTEN),
                true,
                AnswerMatchOptions.defaults()
        );

        TestSheet sheet = generator.generate(grammarDeck, grammarDeck, writtenOnly, null, new Random(7L));
        assertEquals(4, sheet.totalItems());
        for (TestQuestion question : sheet.questions()) {
            assertFalse(question instanceof TestQuestion.WrittenQuestion);
            assertTrue(question instanceof TestQuestion.MultipleChoiceQuestion
                    || question instanceof TestQuestion.TrueFalseQuestion);
        }
    }

    @Test
    void shouldSupportTermToReadingClozeAndTrackMissedCardsWithAgainRatings() {
        PracticeCard ja1 = new PracticeCard(
                10L,
                1L,
                CardType.VOCABULARY,
                TargetLanguage.JA,
                DefinitionLanguage.VI,
                "図書館",
                "としょかん",
                "thư viện",
                "noun",
                ProficiencyLevel.JLPT_N5,
                false,
                false,
                List.of(),
                List.of(new PracticeExample("私は図書館へ行きます。", "Tôi đi đến thư viện."))
        );
        PracticeCard ja2 = new PracticeCard(
                11L,
                1L,
                CardType.VOCABULARY,
                TargetLanguage.JA,
                DefinitionLanguage.VI,
                "学校",
                "がっこう",
                "trường học",
                "noun",
                ProficiencyLevel.JLPT_N5,
                false,
                false,
                List.of(),
                List.of(new PracticeExample("毎日学校に行きます。", "Mỗi ngày tôi đến trường."))
        );

        // Kiểm tra chiều TERM_TO_READING và chấm bằng Katakana
        TestConfig readingConfig = new TestConfig(
                2,
                PromptDirection.TERM_TO_READING,
                EnumSet.of(TestQuestionType.WRITTEN),
                false,
                AnswerMatchOptions.defaults()
        );
        TestSheet readingSheet = generator.generate(List.of(ja1, ja2), List.of(ja1, ja2), readingConfig, null, new Random(2L));
        TestSubmission.Builder readingSub = TestSubmission.builder();
        for (TestQuestion q : readingSheet.questions()) {
            TestQuestion.WrittenQuestion wq = (TestQuestion.WrittenQuestion) q;
            if (wq.card().cardId() == 10L) {
                readingSub.written(wq.questionNumber(), "トショカン");
            } else {
                readingSub.written(wq.questionNumber(), "まちがい");
            }
        }
        TestGradeReport readingReport = grader.grade(readingSheet, readingSub.build());
        assertEquals(2, readingReport.totalItems());
        assertEquals(1, readingReport.correctItems());
        assertEquals(50.0, readingReport.scorePercent(), 0.001);
        assertEquals(1, readingReport.missedCards().size());
        assertEquals(11L, readingReport.missedCards().get(0).cardId());
        assertEquals(ReviewRating.GOOD, readingReport.eligibleFsrsRatings().get(10L));
        assertEquals(ReviewRating.AGAIN, readingReport.eligibleFsrsRatings().get(11L));

        // Kiểm tra Cloze trong câu WRITTEN
        TestConfig clozeConfig = new TestConfig(
                2,
                PromptDirection.TERM_TO_MEANING,
                EnumSet.of(TestQuestionType.WRITTEN),
                true,
                AnswerMatchOptions.defaults()
        );
        TestSheet clozeSheet = generator.generate(List.of(ja1, ja2), List.of(ja1, ja2), clozeConfig, null, new Random(3L));
        TestSubmission.Builder clozeSub = TestSubmission.builder();
        for (TestQuestion q : clozeSheet.questions()) {
            TestQuestion.WrittenQuestion wq = (TestQuestion.WrittenQuestion) q;
            assertTrue(wq.isCloze());
            assertTrue(wq.promptText().contains(ClozePromptBuilder.BLANK_PLACEHOLDER));
            clozeSub.written(wq.questionNumber(), wq.card().term());
        }
        TestGradeReport clozeReport = grader.grade(clozeSheet, clozeSub.build());
        assertEquals(100.0, clozeReport.scorePercent(), 0.001);
    }

    @Test
    void shouldGradeNearMatchAsHardMcqWrongAsAgainSplitMatchingBlocksAndExcludeSuspended() {
        List<PracticeCard> cards = new ArrayList<>(createEnglishDeck(6));
        cards.add(new PracticeCard(
                99L,
                1L,
                CardType.VOCABULARY,
                TargetLanguage.EN,
                DefinitionLanguage.EN,
                "suspendedTerm",
                "",
                "suspendedDef",
                "noun",
                ProficiencyLevel.CEFR_B1,
                false,
                true,
                List.of(),
                List.of()
        ));

        // Kiểm tra cấu hình chỉ bật MATCHING trên 6 thẻ hoạt động -> chia thành các khối >= 2 cặp và bỏ thẻ suspended
        TestConfig matchingOnly = new TestConfig(
                10,
                PromptDirection.TERM_TO_MEANING,
                EnumSet.of(TestQuestionType.MATCHING),
                false,
                AnswerMatchOptions.defaults()
        );
        TestSheet matchingSheet = generator.generate(cards, cards, matchingOnly, null, new Random(19L));
        assertEquals(6, matchingSheet.totalItems());
        assertTrue(matchingSheet.questions().stream().allMatch(q -> q instanceof TestQuestion.MatchingQuestion));
        assertTrue(matchingSheet.questions().stream().allMatch(q -> q.itemCount() >= 2));

        // Kiểm tra WRITTEN NEAR_MATCH -> HARD và MULTIPLE_CHOICE sai -> AGAIN
        TestConfig writtenMcq = new TestConfig(
                2,
                PromptDirection.TERM_TO_MEANING,
                EnumSet.of(TestQuestionType.WRITTEN, TestQuestionType.MULTIPLE_CHOICE),
                false,
                AnswerMatchOptions.defaults()
        );
        TestSheet sheet = generator.generate(cards.subList(0, 2), cards, writtenMcq, null, new Random(21L));
        TestSubmission.Builder sub = TestSubmission.builder();
        long writtenId = -1L;
        long mcqId = -1L;
        for (TestQuestion q : sheet.questions()) {
            if (q instanceof TestQuestion.WrittenQuestion wq) {
                writtenId = wq.card().cardId();
                // Thay đổi 1 ký tự trong đáp án >= 5 ký tự ("definitionX" -> "defintionX") để tạo NEAR_MATCH
                String expected = wq.expectedAnswer();
                String typo = expected.substring(0, 5) + expected.substring(6);
                sub.written(wq.questionNumber(), typo);
            } else if (q instanceof TestQuestion.MultipleChoiceQuestion mcq) {
                mcqId = mcq.card().cardId();
                sub.multipleChoice(mcq.questionNumber(), "definitely wrong");
            }
        }
        TestGradeReport report = grader.grade(sheet, sub.build());
        assertEquals(ReviewRating.HARD, report.eligibleFsrsRatings().get(writtenId));
        assertEquals(ReviewRating.AGAIN, report.eligibleFsrsRatings().get(mcqId));
    }

    private static List<PracticeCard> createEnglishDeck(int count) {
        List<PracticeCard> cards = new ArrayList<>(count);
        for (int i = 1; i <= count; i++) {
            cards.add(new PracticeCard(
                    i,
                    1L,
                    CardType.VOCABULARY,
                    TargetLanguage.EN,
                    DefinitionLanguage.EN,
                    "term" + i,
                    "",
                    "definition" + i,
                    "noun",
                    ProficiencyLevel.CEFR_B1,
                    false,
                    false,
                    List.of(),
                    List.of()
            ));
        }
        return cards;
    }

    private static PracticeCard jaGrammar(long id, String term, String meaning) {
        return new PracticeCard(
                id,
                2L,
                CardType.GRAMMAR,
                TargetLanguage.JA,
                DefinitionLanguage.VI,
                term,
                "",
                meaning,
                "grammar",
                ProficiencyLevel.JLPT_N5,
                false,
                false,
                List.of(),
                List.of()
        );
    }
}
