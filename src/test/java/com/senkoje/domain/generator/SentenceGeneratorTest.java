package com.senkoje.domain.generator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.domain.conjugation.ConjugationForm;
import com.senkoje.domain.conjugation.Conjugator;
import com.senkoje.domain.conjugation.WordClass;
import com.senkoje.domain.model.ProficiencyLevel;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SplittableRandom;
import org.junit.jupiter.api.Test;

/**
 * Kiểm thử đơn vị cho bộ máy sinh câu thuần miền {@link SentenceGenerator} và thứ tự trình độ
 * {@link ProficiencyLevelOrder}.
 */
class SentenceGeneratorTest {

    private final Conjugator conjugator = new Conjugator();

    @Test
    void proficiencyLevelOrderRespectsJlptAndCefrScalesWithoutMixing() {
        assertTrue(ProficiencyLevelOrder.isAtOrBelow(ProficiencyLevel.JLPT_N5, ProficiencyLevel.JLPT_N5));
        assertTrue(ProficiencyLevelOrder.isAtOrBelow(ProficiencyLevel.JLPT_N5, ProficiencyLevel.JLPT_N4));
        assertTrue(ProficiencyLevelOrder.isAtOrBelow(ProficiencyLevel.JLPT_N4, ProficiencyLevel.JLPT_N1));
        assertFalse(ProficiencyLevelOrder.isAtOrBelow(ProficiencyLevel.JLPT_N3, ProficiencyLevel.JLPT_N4));

        assertTrue(ProficiencyLevelOrder.isAtOrBelow(ProficiencyLevel.CEFR_A1, ProficiencyLevel.CEFR_B2));
        assertFalse(ProficiencyLevelOrder.isAtOrBelow(ProficiencyLevel.CEFR_C1, ProficiencyLevel.CEFR_B1));

        // Tuyệt đối không trộn thang đo JLPT và CEFR
        assertFalse(ProficiencyLevelOrder.isSameScale(ProficiencyLevel.JLPT_N5, ProficiencyLevel.CEFR_A1));
        assertFalse(ProficiencyLevelOrder.isAtOrBelow(ProficiencyLevel.JLPT_N5, ProficiencyLevel.CEFR_C2));
        assertThrows(IllegalArgumentException.class, () ->
                ProficiencyLevelOrder.compareWithinScale(ProficiencyLevel.JLPT_N5, ProficiencyLevel.CEFR_A1));
    }

    @Test
    void fixedSeedProducesDeterministicOutput() {
        SentenceGenerator generator = new SentenceGenerator(
                conjugator,
                List.of(taiDesuTemplate(0.5)),
                sampleLexicon(),
                Set.of()
        );

        GenerationResult first = generator.generate("ja_n5_tai_desu", ProficiencyLevel.JLPT_N4, new SplittableRandom(12345L));
        GenerationResult second = generator.generate("ja_n5_tai_desu", ProficiencyLevel.JLPT_N4, new SplittableRandom(12345L));

        assertEquals(first, second);
        GenerationResult.Success success = assertInstanceOf(GenerationResult.Success.class, first);
        assertFalse(success.sentence().surfaceText().isBlank());
        assertFalse(success.sentence().readingText().isBlank());
    }

    @Test
    void optionalGroupPartIsAtomicWhenIncludedOrOmittedAndNeverLeavesOrphanParticle() {
        // Xác suất 1.0: nhóm tùy chọn chủ ngữ và trợ từ は luôn đi cùng nhau
        SentenceGenerator alwaysInclude = new SentenceGenerator(
                conjugator,
                List.of(taiDesuTemplate(1.0)),
                sampleLexicon(),
                Set.of()
        );
        GenerationResult includedResult = alwaysInclude.generate("ja_n5_tai_desu", ProficiencyLevel.JLPT_N5, new SplittableRandom(7L));
        GeneratedSentence includedSentence = assertInstanceOf(GenerationResult.Success.class, includedResult).sentence();
        assertTrue(includedSentence.surfaceText().startsWith("私は"));
        assertTrue(includedSentence.readingText().startsWith("わたしは"));
        assertEquals("Tôi muốn", includedSentence.translationVi().substring(0, "Tôi muốn".length()));
        assertTrue(includedSentence.translationEn().startsWith("I want to "));

        // Xác suất 0.0: lược bỏ nguyên tử cả chủ ngữ lẫn trợ từ は, đồng thời dùng giá trị mặc định trong {SUBJ|...}
        SentenceGenerator alwaysOmit = new SentenceGenerator(
                conjugator,
                List.of(taiDesuTemplate(0.0)),
                sampleLexicon(),
                Set.of()
        );
        GenerationResult omittedResult = alwaysOmit.generate("ja_n5_tai_desu", ProficiencyLevel.JLPT_N5, new SplittableRandom(7L));
        GeneratedSentence omittedSentence = assertInstanceOf(GenerationResult.Success.class, omittedResult).sentence();
        assertFalse(omittedSentence.surfaceText().startsWith("は"));
        assertFalse(omittedSentence.surfaceText().contains("私"));
        assertTrue(omittedSentence.translationVi().startsWith("Mình muốn "));
        assertTrue(omittedSentence.translationEn().startsWith("I want to "));

        // Khi không có từ vựng nào thỏa mãn ô bên trong nhóm tùy chọn ở cấp N5, nhóm phải bị bỏ qua nguyên tử không gây lỗi
        List<LexiconEntry> withoutPronounAtN5 = List.of(
                new LexiconEntry("ja_watashi", "ja:jm:1311110", "私", "わたし", ProficiencyLevel.JLPT_N4, "pronoun", null,
                        Set.of("first_person"), Map.of(), "tôi", "I"),
                new LexiconEntry("ja_taberu", "ja:taberu", "食べる", "たべる", ProficiencyLevel.JLPT_N5, "verb", WordClass.ICHIDAN,
                        Set.of("desirable_action"), Map.of("obj_wo", Set.of("food")), "ăn", "eat"),
                new LexiconEntry("ja_raamen", "ja:raamen", "ラーメン", "ラーメン", ProficiencyLevel.JLPT_N5, "noun", null,
                        Set.of("food"), Map.of(), "mì ramen", "ramen")
        );
        SentenceGenerator missingOptionalCandidate = new SentenceGenerator(
                conjugator,
                List.of(taiDesuTemplate(1.0)),
                withoutPronounAtN5,
                Set.of()
        );
        GenerationResult fallbackResult = missingOptionalCandidate.generate("ja_n5_tai_desu", ProficiencyLevel.JLPT_N5, new SplittableRandom(1L));
        GeneratedSentence fallbackSentence = assertInstanceOf(GenerationResult.Success.class, fallbackResult).sentence();
        assertEquals("ラーメンを食べたいです。", fallbackSentence.surfaceText());
        assertFalse(fallbackSentence.surfaceText().startsWith("は"));
    }

    @Test
    void verbFrameResolutionAndFirstPersonConstraintHoldAcrossAllDraws() {
        List<LexiconEntry> lexicon = List.of(
                new LexiconEntry("ja_watashi", "ja:jm:1311110", "私", "わたし", ProficiencyLevel.JLPT_N5, "pronoun", null,
                        Set.of("first_person"), Map.of(), "tôi", "I"),
                new LexiconEntry("ja_kare", null, "彼", "かれ", ProficiencyLevel.JLPT_N5, "pronoun", null,
                        Set.of("third_person"), Map.of(), "anh ấy", "he"),
                new LexiconEntry("ja_taberu", "ja:taberu", "食べる", "たべる", ProficiencyLevel.JLPT_N5, "verb", WordClass.ICHIDAN,
                        Set.of("desirable_action"), Map.of("obj_wo", Set.of("food")), "ăn", "eat"),
                new LexiconEntry("ja_nomu", "ja:nomu", "飲む", "のむ", ProficiencyLevel.JLPT_N5, "verb", WordClass.GODAN,
                        Set.of("desirable_action"), Map.of("obj_wo", Set.of("drink")), "uống", "drink"),
                new LexiconEntry("ja_raamen", "ja:raamen", "ラーメン", "ラーメン", ProficiencyLevel.JLPT_N5, "noun", null,
                        Set.of("food"), Map.of(), "mì ramen", "ramen"),
                new LexiconEntry("ja_mizu", "ja:mizu", "水", "みず", ProficiencyLevel.JLPT_N5, "noun", null,
                        Set.of("drink"), Map.of(), "nước", "water")
        );

        SentenceGenerator generator = new SentenceGenerator(
                conjugator,
                List.of(taiDesuTemplate(1.0)),
                lexicon,
                Set.of()
        );

        SplittableRandom random = new SplittableRandom(99L);
        for (int i = 0; i < 100; i++) {
            GeneratedSentence sentence = assertInstanceOf(
                    GenerationResult.Success.class,
                    generator.generate("ja_n5_tai_desu", ProficiencyLevel.JLPT_N5, random)
            ).sentence();

            String surface = sentence.surfaceText();
            assertFalse(surface.contains("彼"), "Third person pronoun must never satisfy first_person slot");
            assertTrue(
                    "私はラーメンを食べたいです。".equals(surface) || "私は水を飲みたいです。".equals(surface),
                    "Unexpected cross-frame sentence: " + surface
            );
        }
    }

    @Test
    void vocabularyLevelFilteringEnforcesCapsAndReportsMinimumRequiredLevel() {
        SentenceTemplate n4OnlyTemplate = new SentenceTemplate(
                "ja_n4_only_template",
                "ja_n4_custom_grammar",
                ProficiencyLevel.JLPT_N4,
                List.of(
                        new TemplatePart.SlotPart("OBJ", "noun", Set.of(), "VERB", "obj_wo", null, null),
                        new TemplatePart.LiteralPart("を"),
                        new TemplatePart.SlotPart("VERB", "verb", Set.of("study_verb"), null, null, "obj_wo", ConjugationForm.DESIRE_TAI),
                        new TemplatePart.LiteralPart("です。")
                ),
                "Tôi muốn {VERB} {OBJ}.",
                "I want to {VERB} {OBJ}."
        );

        SentenceGenerator generator = new SentenceGenerator(
                conjugator,
                List.of(taiDesuTemplate(0.0), n4OnlyTemplate),
                sampleLexicon(),
                Set.of()
        );

        // Kiểm tra điểm ngữ pháp không được hỗ trợ
        assertFalse(generator.hasSupport("ja_unknown_point"));
        assertEquals(Optional.empty(), generator.minimumVocabularyLevel("ja_unknown_point"));
        GenerationResult unsupported = generator.generate("ja_unknown_point", ProficiencyLevel.JLPT_N5, new SplittableRandom(1L));
        GenerationResult.Unavailable unsupportedUnavailable = assertInstanceOf(GenerationResult.Unavailable.class, unsupported);
        assertEquals(GenerationResult.UnavailableReason.UNSUPPORTED_GRAMMAR_POINT, unsupportedUnavailable.reason());
        assertNull(unsupportedUnavailable.minimumRequiredLevel());

        // Cấp N5 không đủ cho mẫu yêu cầu từ vựng N4 -> trả về INSUFFICIENT_VOCABULARY kèm mức tối thiểu N4
        assertEquals(Optional.of(ProficiencyLevel.JLPT_N4), generator.minimumVocabularyLevel("ja_n4_custom_grammar"));
        GenerationResult tooLow = generator.generate("ja_n4_custom_grammar", ProficiencyLevel.JLPT_N5, new SplittableRandom(1L));
        GenerationResult.Unavailable tooLowUnavailable = assertInstanceOf(GenerationResult.Unavailable.class, tooLow);
        assertEquals(GenerationResult.UnavailableReason.INSUFFICIENT_VOCABULARY, tooLowUnavailable.reason());
        assertEquals(ProficiencyLevel.JLPT_N4, tooLowUnavailable.minimumRequiredLevel());

        // Cấp N4 thành công với mẫu N4
        GenerationResult unlocked = generator.generate("ja_n4_custom_grammar", ProficiencyLevel.JLPT_N4, new SplittableRandom(1L));
        GeneratedSentence n4Sentence = assertInstanceOf(GenerationResult.Success.class, unlocked).sentence();
        assertEquals("歴史を学びたいです。", n4Sentence.surfaceText());

        // Với trần N5 cho ja_n5_tai_desu, tuyệt đối không dùng từ vựng N4 (天ぷら) hay N3 (情報)
        SplittableRandom random = new SplittableRandom(42L);
        for (int i = 0; i < 60; i++) {
            GeneratedSentence sentence = assertInstanceOf(
                    GenerationResult.Success.class,
                    generator.generate("ja_n5_tai_desu", ProficiencyLevel.JLPT_N5, random)
            ).sentence();
            assertFalse(sentence.surfaceText().contains("天ぷら"));
            assertFalse(sentence.surfaceText().contains("歴史"));
            assertFalse(sentence.surfaceText().contains("情報"));
        }
    }

    @Test
    void blocklistSkipsBlockedSentenceAndReportsExhaustedWhenAllCandidatesBlocked() {
        List<LexiconEntry> minimalLexicon = List.of(
                new LexiconEntry("ja_taberu", "ja:taberu", "食べる", "たべる", ProficiencyLevel.JLPT_N5, "verb", WordClass.ICHIDAN,
                        Set.of("desirable_action"), Map.of("obj_wo", Set.of("food")), "ăn", "eat"),
                new LexiconEntry("ja_raamen", "ja:raamen", "ラーメン", "ラーメン", ProficiencyLevel.JLPT_N5, "noun", null,
                        Set.of("food"), Map.of(), "mì ramen", "ramen"),
                new LexiconEntry("ja_sakana", "ja:sakana", "魚", "さかな", ProficiencyLevel.JLPT_N5, "noun", null,
                        Set.of("food"), Map.of(), "cá", "fish")
        );

        // Chặn 1 trong 2 câu -> bộ sinh phải né câu bị chặn và trả về câu còn lại
        SentenceGenerator partialBlock = new SentenceGenerator(
                conjugator,
                List.of(taiDesuTemplate(0.0)),
                minimalLexicon,
                Set.of("ラーメンを食べたいです。")
        );
        SplittableRandom random = new SplittableRandom(2026L);
        for (int i = 0; i < 20; i++) {
            GeneratedSentence sentence = assertInstanceOf(
                    GenerationResult.Success.class,
                    partialBlock.generate("ja_n5_tai_desu", ProficiencyLevel.JLPT_N5, random)
            ).sentence();
            assertNotEquals("ラーメンを食べたいです。", sentence.surfaceText());
            assertEquals("魚を食べたいです。", sentence.surfaceText());
        }

        // Chặn toàn bộ câu có thể sinh -> trả về BLOCKLIST_EXHAUSTED
        SentenceGenerator fullBlock = new SentenceGenerator(
                conjugator,
                List.of(taiDesuTemplate(0.0)),
                minimalLexicon,
                Set.of("ラーメンを食べたいです。", "魚を食べたいです。")
        );
        GenerationResult exhausted = fullBlock.generate("ja_n5_tai_desu", ProficiencyLevel.JLPT_N5, new SplittableRandom(2026L));
        GenerationResult.Unavailable unavailable = assertInstanceOf(GenerationResult.Unavailable.class, exhausted);
        assertEquals(GenerationResult.UnavailableReason.BLOCKLIST_EXHAUSTED, unavailable.reason());
        assertNull(unavailable.minimumRequiredLevel());
    }

    @Test
    void optionalTranslationsCanBeNullWithoutFailingGeneration() {
        SentenceTemplate noTranslationTemplate = new SentenceTemplate(
                "ja_n5_te_no_trans",
                "ja_n5_te_kudasai",
                ProficiencyLevel.JLPT_N5,
                List.of(
                        new TemplatePart.SlotPart("OBJ", "noun", Set.of(), "VERB", "obj_wo", null, null),
                        new TemplatePart.LiteralPart("を"),
                        new TemplatePart.SlotPart("VERB", "verb", Set.of("desirable_action"), null, null, "obj_wo", ConjugationForm.TE_FORM),
                        new TemplatePart.LiteralPart("ください。")
                ),
                null,
                null
        );

        SentenceGenerator generator = new SentenceGenerator(
                conjugator,
                List.of(noTranslationTemplate),
                sampleLexicon(),
                Set.of()
        );

        GenerationResult result = generator.generate("ja_n5_te_kudasai", ProficiencyLevel.JLPT_N5, new SplittableRandom(5L));
        GeneratedSentence sentence = assertInstanceOf(GenerationResult.Success.class, result).sentence();
        assertNull(sentence.translationVi());
        assertNull(sentence.translationEn());
        assertTrue(sentence.surfaceText().endsWith("ください。"));
    }

    @Test
    void generatedTokensCarryEnrichedSlotMetadataAndDistinguishLiterals() {
        SentenceGenerator generator = new SentenceGenerator(
                conjugator,
                List.of(taiDesuTemplate(1.0)),
                sampleLexicon(),
                Set.of()
        );

        GeneratedSentence sentence = assertInstanceOf(
                GenerationResult.Success.class,
                generator.generate("ja_n5_tai_desu", ProficiencyLevel.JLPT_N5, new SplittableRandom(7L))
        ).sentence();

        // Mẫu taiDesuTemplate(1.0): [SUBJ(私), Literal(は), OBJ(ラーメン), Literal(を), VERB(食べたい), Literal(です。)]
        List<SentenceToken> tokens = sentence.tokens();
        assertEquals(6, tokens.size());

        SentenceToken subj = tokens.get(0);
        assertEquals("私", subj.surface());
        assertEquals("私", subj.baseForm());
        assertEquals("わたし", subj.reading());
        assertEquals("わたし", subj.baseReading());
        assertEquals("ja:jm:1311110", subj.entryKey());
        assertEquals("pronoun", subj.partOfSpeech());
        assertEquals(ProficiencyLevel.JLPT_N5, subj.level());
        assertEquals("tôi", subj.glossVi());
        assertEquals("I", subj.glossEn());
        assertFalse(subj.literal());
        assertTrue(subj.isInspectable());

        SentenceToken literalWa = tokens.get(1);
        assertEquals("は", literalWa.surface());
        assertNull(literalWa.entryKey());
        assertNull(literalWa.partOfSpeech());
        assertNull(literalWa.level());
        assertTrue(literalWa.literal());
        assertFalse(literalWa.isInspectable());

        SentenceToken verb = tokens.get(4);
        assertEquals("食べたい", verb.surface());
        assertEquals("たべたい", verb.reading());
        assertEquals("食べる", verb.baseForm());
        assertEquals("たべる", verb.baseReading());
        assertEquals("ja:taberu", verb.entryKey());
        assertEquals("verb", verb.partOfSpeech());
        assertEquals(ProficiencyLevel.JLPT_N5, verb.level());
        assertEquals("ăn", verb.glossVi());
        assertEquals("eat", verb.glossEn());
        assertFalse(verb.literal());
        assertTrue(verb.isInspectable());

        // Kiểm tra hàm khởi tạo tương thích ngược 3 tham số
        SentenceToken legacyInspectable = new SentenceToken("食べる", "たべる", "ja:taberu");
        assertTrue(legacyInspectable.isInspectable());
        assertFalse(legacyInspectable.literal());
        assertEquals("食べる", legacyInspectable.baseForm());

        SentenceToken legacyLiteral = new SentenceToken("です。", "です。", null);
        assertTrue(legacyLiteral.literal());
        assertFalse(legacyLiteral.isInspectable());
    }

    @Test
    void literalPartSupportsExplicitKanaReadingAndFixedTokenPartEmitsInspectableToken() {
        SentenceToken fixedKanjiToken = new SentenceToken(
                "勉強",
                "べんきょう",
                "ja:benkyou",
                "勉強",
                "べんきょう",
                "noun",
                ProficiencyLevel.JLPT_N5,
                "học tập",
                "study",
                false
        );

        SentenceTemplate template = new SentenceTemplate(
                "ja_n5_literal_and_fixed_test",
                "ja_n5_mae_ni",
                ProficiencyLevel.JLPT_N5,
                List.of(
                        new TemplatePart.FixedTokenPart(fixedKanjiToken),
                        new TemplatePart.LiteralPart("の前に、", "のまえに、"),
                        new TemplatePart.LiteralPart("休みます。", "やすみます。")
                ),
                "Trước khi học, tôi nghỉ ngơi.",
                "Before studying, I take a rest."
        );

        SentenceGenerator generator = new SentenceGenerator(
                conjugator,
                List.of(template),
                sampleLexicon(),
                Set.of()
        );

        GeneratedSentence sentence = assertInstanceOf(
                GenerationResult.Success.class,
                generator.generate("ja_n5_mae_ni", ProficiencyLevel.JLPT_N5, new SplittableRandom(11L))
        ).sentence();

        assertEquals("勉強の前に、休みます。", sentence.surfaceText());
        assertEquals("べんきょうのまえに、やすみます。", sentence.readingText());
        assertEquals(3, sentence.tokens().size());

        SentenceToken fixedOut = sentence.tokens().get(0);
        assertEquals(fixedKanjiToken, fixedOut);
        assertTrue(fixedOut.isInspectable());
        assertFalse(fixedOut.literal());

        SentenceToken literalOut = sentence.tokens().get(1);
        assertEquals("の前に、", literalOut.surface());
        assertEquals("のまえに、", literalOut.reading());
        assertTrue(literalOut.literal());
        assertFalse(literalOut.isInspectable());
    }

    @Test
    void slotPartWithConjugationChainInflectsChainedFormsAndFiltersUnsupportedWordClasses() {
        SentenceTemplate chainedNegTemplate = new SentenceTemplate(
                "ja_n5_tai_neg_chain",
                "ja_n5_tai_desu",
                ProficiencyLevel.JLPT_N5,
                List.of(
                        new TemplatePart.SlotPart("OBJ", "noun", Set.of(), "VERB", "obj_wo", null, null),
                        new TemplatePart.LiteralPart("を"),
                        new TemplatePart.SlotPart(
                                "VERB",
                                "verb",
                                Set.of("desirable_action"),
                                null,
                                null,
                                "obj_wo",
                                null,
                                List.of(ConjugationForm.DESIRE_TAI, ConjugationForm.POLITE_NEGATIVE)
                        ),
                        new TemplatePart.LiteralPart("。")
                ),
                "Tôi không muốn {VERB} {OBJ}.",
                "I do not want to {VERB} {OBJ}."
        );

        SentenceTemplate chainedPastTemplate = new SentenceTemplate(
                "ja_n5_tai_past_chain",
                "ja_n5_tai_past_test",
                ProficiencyLevel.JLPT_N5,
                List.of(
                        new TemplatePart.SlotPart("OBJ", "noun", Set.of(), "VERB", "obj_wo", null, null),
                        new TemplatePart.LiteralPart("を"),
                        new TemplatePart.SlotPart(
                                "VERB",
                                "verb",
                                Set.of("desirable_action"),
                                null,
                                null,
                                "obj_wo",
                                ConjugationForm.DESIRE_TAI,
                                List.of(ConjugationForm.DESIRE_TAI, ConjugationForm.POLITE_PAST)
                        ),
                        new TemplatePart.LiteralPart("。")
                ),
                "Tôi đã muốn {VERB} {OBJ}.",
                "I wanted to {VERB} {OBJ}."
        );

        // Chuỗi chia thể không hợp lệ (POLITE_PRESENT không thể nối tiếp) phải không khớp ứng viên nào
        SentenceTemplate invalidChainTemplate = new SentenceTemplate(
                "ja_invalid_chain",
                "ja_invalid_chain_point",
                ProficiencyLevel.JLPT_N5,
                List.of(
                        new TemplatePart.SlotPart(
                                "VERB",
                                "verb",
                                Set.of("desirable_action"),
                                null,
                                null,
                                null,
                                null,
                                List.of(ConjugationForm.POLITE_PRESENT, ConjugationForm.POLITE_PAST)
                        )
                ),
                null,
                null
        );

        SentenceGenerator generator = new SentenceGenerator(
                conjugator,
                List.of(chainedNegTemplate, chainedPastTemplate, invalidChainTemplate),
                sampleLexicon(),
                Set.of()
        );

        GeneratedSentence negSentence = assertInstanceOf(
                GenerationResult.Success.class,
                generator.generate("ja_n5_tai_desu", ProficiencyLevel.JLPT_N5, new SplittableRandom(1L))
        ).sentence();
        assertEquals("ラーメンを食べたくないです。", negSentence.surfaceText());
        assertEquals("ラーメンをたべたくないです。", negSentence.readingText());
        assertEquals("食べる", negSentence.tokens().get(2).baseForm());
        assertEquals("食べたくないです", negSentence.tokens().get(2).surface());

        GeneratedSentence pastSentence = assertInstanceOf(
                GenerationResult.Success.class,
                generator.generate("ja_n5_tai_past_test", ProficiencyLevel.JLPT_N5, new SplittableRandom(1L))
        ).sentence();
        assertEquals("ラーメンを食べたかったです。", pastSentence.surfaceText());
        assertEquals("ラーメンをたべたかったです。", pastSentence.readingText());

        GenerationResult invalidChainResult = generator.generate(
                "ja_invalid_chain_point",
                ProficiencyLevel.JLPT_N5,
                new SplittableRandom(1L)
        );
        GenerationResult.Unavailable unavailable = assertInstanceOf(
                GenerationResult.Unavailable.class,
                invalidChainResult
        );
        assertEquals(GenerationResult.UnavailableReason.INSUFFICIENT_VOCABULARY, unavailable.reason());
    }

    private static SentenceTemplate taiDesuTemplate(double subjectProbability) {
        return new SentenceTemplate(
                "ja_n5_tai_desu_test",
                "ja_n5_tai_desu",
                ProficiencyLevel.JLPT_N5,
                List.of(
                        new TemplatePart.OptionalGroupPart(
                                "opt_subj",
                                subjectProbability,
                                List.of(
                                        new TemplatePart.SlotPart("SUBJ", "pronoun", Set.of("first_person"), null, null, null, null),
                                        new TemplatePart.LiteralPart("は")
                                )
                        ),
                        new TemplatePart.SlotPart("OBJ", "noun", Set.of(), "VERB", "obj_wo", null, null),
                        new TemplatePart.LiteralPart("を"),
                        new TemplatePart.SlotPart("VERB", "verb", Set.of("desirable_action"), null, null, "obj_wo", ConjugationForm.DESIRE_TAI),
                        new TemplatePart.LiteralPart("です。")
                ),
                "{SUBJ|Mình} muốn {VERB} {OBJ}.",
                "{SUBJ|I} want to {VERB} {OBJ}."
        );
    }

    private static List<LexiconEntry> sampleLexicon() {
        return List.of(
                new LexiconEntry("ja_watashi", "ja:jm:1311110", "私", "わたし", ProficiencyLevel.JLPT_N5, "pronoun", null,
                        Set.of("first_person"), Map.of(), "tôi", "I"),
                new LexiconEntry("ja_taberu", "ja:taberu", "食べる", "たべる", ProficiencyLevel.JLPT_N5, "verb", WordClass.ICHIDAN,
                        Set.of("desirable_action"), Map.of("obj_wo", Set.of("food")), "ăn", "eat"),
                new LexiconEntry("ja_manabu", "ja:manabu", "学ぶ", "まなぶ", ProficiencyLevel.JLPT_N4, "verb", WordClass.GODAN,
                        Set.of("study_verb"), Map.of("obj_wo", Set.of("study_subject")), "học hỏi", "learn"),
                new LexiconEntry("ja_raamen", "ja:raamen", "ラーメン", "ラーメン", ProficiencyLevel.JLPT_N5, "noun", null,
                        Set.of("food"), Map.of(), "mì ramen", "ramen"),
                new LexiconEntry("ja_tenpura", "ja:tenpura", "天ぷら", "てんぷら", ProficiencyLevel.JLPT_N4, "noun", null,
                        Set.of("food"), Map.of(), "tempura", "tempura"),
                new LexiconEntry("ja_rekishi", "ja:rekishi", "歴史", "れきし", ProficiencyLevel.JLPT_N4, "noun", null,
                        Set.of("study_subject"), Map.of(), "lịch sử", "history"),
                new LexiconEntry("ja_jyouhou", "ja:jyouhou", "情報", "じょうほう", ProficiencyLevel.JLPT_N3, "noun", null,
                        Set.of("research_topic"), Map.of(), "thông tin", "information")
        );
    }
}
