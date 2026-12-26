package com.senkoje.domain.practice;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.DefinitionLanguage;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.TargetLanguage;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * Kiểm thử đơn vị cho {@link DistractorSelector} xác minh xếp hạng trùng chữ Hán (Kanji),
 * lọc thẻ tạm ngưng và đáp án trùng, cấm tuyệt đối gọi nguồn dự phòng cho thẻ GRAMMAR
 * và giới hạn cứng số lần gọi nguồn dự phòng cho thẻ VOCABULARY.
 */
class DistractorSelectorTest {

    private final DistractorSelector selector = new DistractorSelector();

    @Test
    void shouldRankSameCardTypeSharedKanjiPartOfSpeechAndLevelFirst() {
        PracticeCard target = jaCard(1L, CardType.VOCABULARY, "図書館", "としょかん", "thư viện", "noun", ProficiencyLevel.JLPT_N4, false);

        // Trùng 2 chữ Hán (図, 書) + cùng loại + cùng từ loại + cùng trình độ -> điểm cao nhất
        PracticeCard twoSharedKanji = jaCard(2L, CardType.VOCABULARY, "図書室", "としょしつ", "phòng đọc sách", "noun", ProficiencyLevel.JLPT_N4, false);
        // Trùng 1 chữ Hán (図) + cùng loại
        PracticeCard oneSharedKanji = jaCard(3L, CardType.VOCABULARY, "地図", "ちず", "bản đồ", "noun", ProficiencyLevel.JLPT_N5, false);
        // Không trùng chữ Hán nhưng cùng loại + cùng từ loại + cùng trình độ
        PracticeCard samePosAndLevel = jaCard(4L, CardType.VOCABULARY, "駅", "えき", "nhà ga", "noun", ProficiencyLevel.JLPT_N4, false);
        // Khác từ loại và trình độ
        PracticeCard unrelatedVocab = jaCard(5L, CardType.VOCABULARY, "食べる", "たべる", "ăn", "verb", ProficiencyLevel.JLPT_N5, false);
        // Khác loại thẻ (PHRASE) dù có chung chữ Hán
        PracticeCard differentType = jaCard(6L, CardType.PHRASE, "図書館へ行く", "としょかんへいく", "đi đến thư viện", "phrase", ProficiencyLevel.JLPT_N4, false);

        List<String> distractors = selector.selectDistractors(
                target,
                List.of(differentType, unrelatedVocab, samePosAndLevel, oneSharedKanji, twoSharedKanji),
                PromptDirection.TERM_TO_MEANING
        );

        assertEquals(List.of("phòng đọc sách", "bản đồ", "nhà ga"), distractors);
        assertEquals(2, DistractorSelector.countSharedKanji("図書館", "図書室"));
        assertEquals(1, DistractorSelector.countSharedKanji("図書館", "地図"));
    }

    @Test
    void shouldExcludeSuspendedCardsTargetDuplicatesAndExtraMeanings() {
        PracticeCard target = new PracticeCard(
                1L,
                1L,
                CardType.VOCABULARY,
                TargetLanguage.EN,
                DefinitionLanguage.EN,
                "house",
                "",
                "home",
                "noun",
                ProficiencyLevel.CEFR_A1,
                false,
                false,
                List.of("residence"),
                List.of()
        );
        PracticeCard suspended = enCard(2L, CardType.VOCABULARY, "car", "vehicle", true);
        PracticeCard duplicateMeaning = enCard(3L, CardType.VOCABULARY, "abode", "  HOME  ", false);
        PracticeCard matchesExtraMeaning = enCard(4L, CardType.VOCABULARY, "villa", "Residence", false);
        PracticeCard valid1 = enCard(5L, CardType.VOCABULARY, "school", "academy", false);
        PracticeCard validDuplicate = enCard(6L, CardType.VOCABULARY, "college", "Academy", false);
        PracticeCard valid2 = enCard(7L, CardType.VOCABULARY, "park", "garden", false);

        List<String> distractors = selector.selectDistractors(
                target,
                List.of(target, suspended, duplicateMeaning, matchesExtraMeaning, valid1, validDuplicate, valid2),
                PromptDirection.TERM_TO_MEANING
        );

        assertEquals(List.of("academy", "garden"), distractors);
    }

    @Test
    void shouldNeverCallFallbackSupplierForGrammarCards() {
        PracticeCard grammarTarget = jaCard(
                10L,
                CardType.GRAMMAR,
                "N1 は N2 です",
                "",
                "N1 là N2",
                "grammar",
                ProficiencyLevel.JLPT_N5,
                false
        );
        PracticeCard anotherGrammar = jaCard(
                11L,
                CardType.GRAMMAR,
                "V(thể て) + ください",
                "",
                "Xin hãy làm V",
                "grammar",
                ProficiencyLevel.JLPT_N5,
                false
        );

        AtomicInteger fallbackCalls = new AtomicInteger();
        List<String> distractors = selector.selectDistractors(
                grammarTarget,
                List.of(grammarTarget, anotherGrammar),
                PromptDirection.TERM_TO_MEANING,
                3,
                () -> {
                    fallbackCalls.incrementAndGet();
                    return Optional.of("dictionary word");
                },
                new Random(7L)
        );

        assertEquals(List.of("Xin hãy làm V"), distractors);
        assertEquals(0, fallbackCalls.get());
    }

    @Test
    void shouldUseBoundedFallbackSupplierForSmallVocabularyDecksWithoutInfiniteLoop() {
        PracticeCard target = enCard(20L, CardType.VOCABULARY, "apple", "táo", false);
        PracticeCard peer = enCard(21L, CardType.VOCABULARY, "banana", "chuối", false);

        // Kiểm tra nguồn dự phòng trả về hỗn hợp null, rỗng, trùng lặp và giá trị hợp lệ
        List<Optional<String>> scripted = List.of(
                Optional.empty(),
                Optional.of("   "),
                Optional.of("táo"),
                Optional.of("chuối"),
                Optional.of("cam"),
                Optional.of("Cam"),
                Optional.of("xoài")
        );
        AtomicInteger idx = new AtomicInteger();
        List<String> filled = selector.selectDistractors(
                target,
                List.of(target, peer),
                PromptDirection.TERM_TO_MEANING,
                3,
                () -> {
                    int i = idx.getAndIncrement();
                    return i < scripted.size() ? scripted.get(i) : Optional.empty();
                },
                new Random(11L)
        );
        assertEquals(List.of("chuối", "cam", "xoài"), filled);

        // Kiểm tra nguồn dự phòng luôn trả về trùng lặp/rỗng bị chặn đúng trần MAX_FALLBACK_ATTEMPTS
        AtomicInteger badSupplierCalls = new AtomicInteger();
        List<String> bounded = selector.selectDistractors(
                target,
                List.of(target, peer),
                PromptDirection.TERM_TO_MEANING,
                3,
                () -> {
                    badSupplierCalls.incrementAndGet();
                    return Optional.of("táo");
                },
                new Random(11L)
        );
        assertEquals(List.of("chuối"), bounded);
        assertEquals(DistractorSelector.MAX_FALLBACK_ATTEMPTS, badSupplierCalls.get());
    }

    @Test
    void shouldSkipKanjiOnlyCandidatesWithoutReadingInTermToReadingMode() {
        PracticeCard target = jaCard(30L, CardType.VOCABULARY, "学校", "がっこう", "trường học", "noun", ProficiencyLevel.JLPT_N5, false);
        PracticeCard noReadingKanji = jaCard(31L, CardType.VOCABULARY, "学生", "", "học sinh", "noun", ProficiencyLevel.JLPT_N5, false);
        PracticeCard validWithReading = jaCard(32L, CardType.VOCABULARY, "先生", "せんせい", "giáo viên", "noun", ProficiencyLevel.JLPT_N5, false);
        PracticeCard pureKanaCard = jaCard(33L, CardType.VOCABULARY, "ありがとう", "", "cảm ơn", "phrase", ProficiencyLevel.JLPT_N5, false);

        List<String> readingDistractors = selector.selectDistractors(
                target,
                List.of(target, noReadingKanji, validWithReading, pureKanaCard),
                PromptDirection.TERM_TO_READING
        );

        assertTrue(readingDistractors.contains("せんせい"));
        assertTrue(readingDistractors.contains("ありがとう"));
        assertFalse(readingDistractors.contains("学生"));
    }

    private static PracticeCard jaCard(
            long id,
            CardType type,
            String term,
            String reading,
            String meaning,
            String pos,
            ProficiencyLevel level,
            boolean suspended
    ) {
        return new PracticeCard(
                id,
                1L,
                type,
                TargetLanguage.JA,
                DefinitionLanguage.VI,
                term,
                reading,
                meaning,
                pos,
                level,
                false,
                suspended,
                List.of(),
                List.of()
        );
    }

    private static PracticeCard enCard(
            long id,
            CardType type,
            String term,
            String meaning,
            boolean suspended
    ) {
        return new PracticeCard(
                id,
                2L,
                type,
                TargetLanguage.EN,
                DefinitionLanguage.EN,
                term,
                "",
                meaning,
                "noun",
                ProficiencyLevel.CEFR_A1,
                false,
                suspended,
                List.of(),
                List.of()
        );
    }
}
