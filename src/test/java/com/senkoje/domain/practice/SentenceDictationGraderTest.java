package com.senkoje.domain.practice;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.practice.SentenceDictationGrader.DictationGrade;
import com.senkoje.domain.practice.SentenceDictationGrader.DiffSegment;
import com.senkoje.domain.practice.SentenceDictationGrader.DiffStatus;
import com.senkoje.domain.practice.SentenceDictationGrader.ReadingSpan;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * Kiểm thử đơn vị cho bộ chấm nghe chép câu và lọc câu thuần miền {@link SentenceDictationGrader}.
 */
class SentenceDictationGraderTest {

    private final SentenceDictationGrader grader = new SentenceDictationGrader();

    @Test
    void shouldFilterSentenceEligibilityByLanguageLengthRules() {
        // Tiếng Nhật: hợp lệ từ 4 đến 60 ký tự
        assertFalse(SentenceDictationGrader.isEligibleSentence("本です", TargetLanguage.JA));
        assertTrue(SentenceDictationGrader.isEligibleSentence("本を読み", TargetLanguage.JA));
        assertTrue(SentenceDictationGrader.isEligibleSentence("あ".repeat(60), TargetLanguage.JA));
        assertFalse(SentenceDictationGrader.isEligibleSentence("あ".repeat(61), TargetLanguage.JA));
        assertFalse(SentenceDictationGrader.isEligibleSentence("   ", TargetLanguage.JA));

        // Tiếng Anh: hợp lệ từ 3 đến 25 từ
        assertFalse(SentenceDictationGrader.isEligibleSentence("Hello world!", TargetLanguage.EN));
        assertTrue(SentenceDictationGrader.isEligibleSentence("I love learning.", TargetLanguage.EN));
        String twentyFiveWords = String.join(" ", java.util.Collections.nCopies(25, "word"));
        String twentySixWords = String.join(" ", java.util.Collections.nCopies(26, "word"));
        assertTrue(SentenceDictationGrader.isEligibleSentence(twentyFiveWords, TargetLanguage.EN));
        assertFalse(SentenceDictationGrader.isEligibleSentence(twentySixWords, TargetLanguage.EN));
    }

    @Test
    void shouldSkipExamplesWithoutTranslationWhenFilteringForMeaningMode() {
        List<PracticeExample> examples = List.of(
                new PracticeExample("今日は図書館で本を読みます。", "Hôm nay tôi đọc sách ở thư viện."),
                new PracticeExample("毎日日本語を勉強しています。", ""),
                new PracticeExample("本です", "Đây là sách."),
                new PracticeExample("今日は図書館で本を読みます。", "Bản trùng câu")
        );

        List<PracticeExample> dictationPool = SentenceDictationGrader.filterEligibleExamples(
                examples, TargetLanguage.JA, false);
        assertEquals(2, dictationPool.size());

        List<PracticeExample> meaningPool = SentenceDictationGrader.filterEligibleExamples(
                examples, TargetLanguage.JA, true);
        assertEquals(1, meaningPool.size());
        assertEquals("今日は図書館で本を読みます。", meaningPool.get(0).sentence());
    }

    @Test
    void shouldGradeEnglishCaseInsensitiveAndPunctuationInsensitiveWithWordLevelDiff() {
        DictationGrade exact = grader.gradeEnglish(
                "I don't know, honestly! It's a well-known fact.",
                "i dont know honestly its a well known fact"
        );
        assertTrue(exact.passed());
        assertEquals(1.0, exact.similarity(), 1e-6);
        assertTrue(exact.diffSegments().stream().allMatch(s -> s.status() == DiffStatus.MATCH));

        // 10 từ, đúng 9/10 từ -> 90% đạt ngưỡng PASS_THRESHOLD
        DictationGrade boundaryPass = grader.gradeEnglish(
                "The quick brown fox jumps over the lazy sleeping dog.",
                "the quick brown fox jumps over the lazy dog"
        );
        assertEquals(0.90, boundaryPass.similarity(), 1e-6);
        assertTrue(boundaryPass.passed());
        assertTrue(boundaryPass.diffSegments().stream()
                .anyMatch(s -> s.status() == DiffStatus.MISSING && s.text().equalsIgnoreCase("sleeping")));

        // Thiếu 2 từ trong câu 6 từ -> dưới 90% không đạt
        DictationGrade failed = grader.gradeEnglish(
                "She reads many books every morning.",
                "She reads extra books"
        );
        assertFalse(failed.passed());
        assertTrue(failed.similarity() < SentenceDictationGrader.PASS_THRESHOLD);
        assertTrue(failed.diffSegments().stream().anyMatch(s -> s.status() == DiffStatus.MISSING));
        assertTrue(failed.diffSegments().stream().anyMatch(s -> s.status() == DiffStatus.EXTRA));
    }

    @Test
    void shouldGradeJapaneseByNormalizedKanaReadingsAcceptingKanjiKanaAndFullWidthVariants() {
        // Người học gõ toàn bộ Hiragana cho câu có Kanji và dấu câu -> đạt 100%
        DictationGrade kanaInput = grader.gradeJapanese(
                "今日は図書館で本を読みます。",
                "きょうはとしょかんでほんをよみます",
                "きょうは としょかんで ほんをよみます！",
                "きょうはとしょかんでほんをよみます"
        );
        assertTrue(kanaInput.passed());
        assertEquals(1.0, kanaInput.similarity(), 1e-6);
        assertEquals(1, kanaInput.diffSegments().size());
        assertEquals(DiffStatus.MATCH, kanaInput.diffSegments().get(0).status());

        // Kiểm tra chuẩn hóa Katakana bán giác/toàn giác và chữ số toàn giác
        DictationGrade widthAndKatakana = grader.gradeJapanese(
                "コーヒーを２杯飲みます。",
                "コーヒーを２はいののみます",
                "ｺｰﾋｰを2はいののみます",
                "ｺｰﾋｰを2はいののみます"
        );
        assertTrue(widthAndKatakana.passed());
        assertEquals(1.0, widthAndKatakana.similarity(), 1e-6);
    }

    @Test
    void shouldBuildAccurateCharacterDiffOnOriginalJapaneseSentenceWithSpans() {
        List<ReadingSpan> spans = List.of(
                new ReadingSpan("今日", "きょう"),
                new ReadingSpan("は", "は"),
                new ReadingSpan("図書館", "としょかん"),
                new ReadingSpan("で", "で"),
                new ReadingSpan("本", "ほん"),
                new ReadingSpan("を", "を"),
                new ReadingSpan("読み", "よみ"),
                new ReadingSpan("ます", "ます"),
                new ReadingSpan("。", "")
        );

        // Người học gõ sai động từ cuối (よみました thay vì よみます)
        DictationGrade grade = grader.gradeJapaneseWithSpans(
                "今日は図書館で本を読みます。",
                spans,
                "今日は図書館で本を読みました",
                "きょうはとしょかんでほんをよみました"
        );
        assertFalse(grade.passed());
        assertTrue(grade.similarity() < SentenceDictationGrader.PASS_THRESHOLD);

        String reconstructed = grade.diffSegments().stream()
                .map(DiffSegment::text)
                .collect(Collectors.joining());
        assertEquals("今日は図書館で本を読みます。", reconstructed);

        // Phần đầu câu khớp, phần cuối (す) bị đánh dấu MISSING
        assertTrue(grade.diffSegments().stream()
                .anyMatch(s -> s.status() == DiffStatus.MATCH && s.text().contains("図書館")));
        assertTrue(grade.diffSegments().stream()
                .anyMatch(s -> s.status() == DiffStatus.MISSING && s.text().contains("す")));
    }

    @Test
    void shouldHandleEmptyUserInputCleanly() {
        DictationGrade enEmpty = grader.gradeEnglish("We study every evening together.", "   ");
        assertFalse(enEmpty.passed());
        assertEquals(0.0, enEmpty.similarity(), 1e-6);
        assertEquals(5, enEmpty.diffSegments().size());
        assertTrue(enEmpty.diffSegments().stream().allMatch(s -> s.status() == DiffStatus.MISSING));

        DictationGrade jaEmpty = grader.gradeJapanese("明日は雨です。", "あしたはあめです", "", "");
        assertFalse(jaEmpty.passed());
        assertEquals(0.0, jaEmpty.similarity(), 1e-6);
        assertTrue(jaEmpty.diffSegments().stream().anyMatch(s -> s.status() == DiffStatus.MISSING));
    }

    @Test
    void shouldSelectUniqueSimilarLengthMeaningDistractors() {
        PracticeExample target = new PracticeExample(
                "今日は図書館で本を読みます。",
                "Today I read a book at the library."
        );
        List<PracticeExample> pool = List.of(
                target,
                new PracticeExample("別の文1", "today i read a book at the library."), // Trùng nghĩa đích (hoa thường)
                new PracticeExample("別の文2", "She drinks coffee every morning now."), // Độ dài gần nhất (36)
                new PracticeExample("別の文3", "They walk to the train station daily."), // Độ dài gần (37)
                new PracticeExample("別の文4", "We study Japanese grammar each week."), // Độ dài gần (36)
                new PracticeExample("別の文5", "She drinks coffee every morning now."), // Trùng lặp nhiễu
                new PracticeExample("別の文6", "Hi."), // Quá ngắn, ưu tiên thấp hơn
                new PracticeExample("別の文7", "This is an extraordinarily long translation sentence meant to test length preference sorting.") // Quá dài
        );

        List<String> distractors = grader.selectMeaningDistractors(target, pool, 3, new Random(42));
        assertEquals(3, distractors.size());
        assertEquals(3, Set.copyOf(distractors).size());
        assertFalse(distractors.contains(target.translation()));
        // Ba câu có độ dài tương đương nhất phải được ưu tiên chọn thay vì câu quá ngắn hoặc quá dài
        assertTrue(distractors.contains("She drinks coffee every morning now."));
        assertTrue(distractors.contains("They walk to the train station daily."));
        assertTrue(distractors.contains("We study Japanese grammar each week."));

        List<String> options = grader.buildMeaningOptions(target, pool, new Random(42));
        assertEquals(4, options.size());
        assertTrue(options.contains(target.translation()));
    }
}
