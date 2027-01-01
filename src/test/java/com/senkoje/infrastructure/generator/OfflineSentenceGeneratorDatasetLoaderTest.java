package com.senkoje.infrastructure.generator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.domain.conjugation.ConjugationForm;
import com.senkoje.domain.conjugation.Conjugator;
import com.senkoje.domain.generator.LexiconEntry;
import com.senkoje.domain.generator.SentenceTemplate;
import com.senkoje.domain.generator.SentenceToken;
import com.senkoje.domain.generator.TemplatePart;
import com.senkoje.domain.model.GrammarPoint;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.infrastructure.curriculum.OfflineCurriculumDatasetLoader;
import com.senkoje.infrastructure.dictionary.OfflineDictionaryDatasetLoader;
import com.senkoje.infrastructure.nlp.FuriganaPart;
import com.senkoje.infrastructure.nlp.FuriganaSegmentBuilder;
import com.senkoje.infrastructure.nlp.KanaConverter;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * Kiểm thử tính toàn vẹn của bộ nạp dữ liệu sinh câu ngoại tuyến
 * {@link OfflineSentenceGeneratorDatasetLoader} và toàn bộ tài nguyên mẫu khởi đầu.
 */
class OfflineSentenceGeneratorDatasetLoaderTest {

    private static final String VALID_MINIMAL_LEXICON = """
            {
              "version": "1.0.0",
              "language": "JA",
              "entries": [
                {
                  "id": "ja_taberu",
                  "entry_key": "ja:taberu",
                  "word_class": "ICHIDAN",
                  "tags": ["desirable_action"],
                  "frames": { "obj_wo": ["food"] },
                  "gloss_vi": "ăn",
                  "gloss_en": "eat"
                },
                {
                  "id": "ja_raamen",
                  "entry_key": "ja:raamen",
                  "tags": ["food"],
                  "gloss_vi": "mì ramen",
                  "gloss_en": "ramen"
                }
              ]
            }
            """;

    private static final String VALID_MINIMAL_TEMPLATES = """
            {
              "version": "1.0.0",
              "language": "JA",
              "templates": [
                {
                  "id": "tpl_test_tai",
                  "grammar_point_id": "ja_n5_tai_desu",
                  "min_vocab_level": "N5",
                  "parts": [
                    { "type": "slot", "name": "OBJ", "pos": "noun", "from_frame_of": "VERB", "frame_role": "obj_wo" },
                    { "type": "literal", "text": "を" },
                    { "type": "slot", "name": "VERB", "pos": "verb", "required_tags": ["desirable_action"], "requires_frame_role": "obj_wo", "conjugation_form": "DESIRE_TAI" },
                    { "type": "literal", "text": "です。" }
                  ],
                  "translation_vi": "Tôi muốn {VERB} {OBJ}.",
                  "translation_en": "I want to {VERB} {OBJ}."
                }
              ]
            }
            """;

    private static final String VALID_MINIMAL_BLOCKLIST = """
            {
              "version": "1.0.0",
              "language": "JA",
              "blocked_sentences": []
            }
            """;

    private final OfflineSentenceGeneratorDatasetLoader loader = new OfflineSentenceGeneratorDatasetLoader(
            new OfflineDictionaryDatasetLoader(),
            new OfflineCurriculumDatasetLoader(),
            new Conjugator()
    );

    @Test
    void bundledJapaneseResourcesLoadCleanlyAndCoverN5N4N3Levels() {
        SentenceGeneratorDataset dataset = loader.loadJapaneseDataset();

        assertTrue(dataset.lexicon().size() >= 30, "Expected at least 30 curated JA lexicon entries");
        assertTrue(dataset.templates().size() >= 4, "Expected at least 4 JA starter templates");

        Set<ProficiencyLevel> levelsPresent = dataset.lexicon().stream()
                .map(LexiconEntry::level)
                .collect(Collectors.toSet());
        assertTrue(levelsPresent.contains(ProficiencyLevel.JLPT_N5));
        assertTrue(levelsPresent.contains(ProficiencyLevel.JLPT_N4));
        assertTrue(levelsPresent.contains(ProficiencyLevel.JLPT_N3));

        // Kiểm tra mục từ ghi đè cấp độ (私: N4 trong từ điển -> N5 trong kho sinh câu) và mục từ nội tuyến (勉強する)
        LexiconEntry watashi = dataset.lexicon().stream()
                .filter(entry -> "ja_watashi".equals(entry.id()))
                .findFirst()
                .orElseThrow();
        assertEquals(ProficiencyLevel.JLPT_N5, watashi.level());
        assertEquals("ja:jm:1311110", watashi.entryKey());

        LexiconEntry benkyouSuru = dataset.lexicon().stream()
                .filter(entry -> "ja_benkyou_suru".equals(entry.id()))
                .findFirst()
                .orElseThrow();
        assertEquals(null, benkyouSuru.entryKey());
        assertEquals("勉強する", benkyouSuru.surface());
    }

    @Test
    void everyJapaneseLexiconReadingIsPureKanaAndAlignsRoundTripWithFuriganaSegmentBuilder() {
        SentenceGeneratorDataset dataset = loader.loadJapaneseDataset();
        FuriganaSegmentBuilder furiganaBuilder = new FuriganaSegmentBuilder();

        for (LexiconEntry entry : dataset.lexicon()) {
            assertFalse(entry.reading().isBlank(), "Reading must not be blank for " + entry.id());
            for (int i = 0; i < entry.reading().length(); i++) {
                char ch = entry.reading().charAt(i);
                assertTrue(
                        KanaConverter.isKana(ch),
                        "Reading for " + entry.id() + " contains non-Kana character '" + ch + "': " + entry.reading()
                );
            }

            List<FuriganaPart> parts = furiganaBuilder.alignParts(entry.surface(), entry.reading());
            String recombined = parts.stream().map(FuriganaPart::text).collect(Collectors.joining());
            assertEquals(
                    entry.surface(),
                    recombined,
                    "Furigana alignment must reconstruct surface verbatim for " + entry.id()
            );
        }
    }

    @Test
    void normalizesHyphenatedAdjectivePartOfSpeechInMemory() {
        assertEquals("i_adjective", OfflineSentenceGeneratorDatasetLoader.normalizePartOfSpeech("i-adjective"));
        assertEquals("na_adjective", OfflineSentenceGeneratorDatasetLoader.normalizePartOfSpeech("NA-ADJECTIVE"));
        assertEquals("verb", OfflineSentenceGeneratorDatasetLoader.normalizePartOfSpeech("  Verb "));
    }

    @Test
    void failsFastOnUnknownDictionaryEntryKey() {
        String badLexicon = VALID_MINIMAL_LEXICON.replace("ja:taberu", "ja:nonexistent_key_999");
        IllegalStateException ex = assertThrows(IllegalStateException.class, () ->
                loader.parseAndValidateJapaneseDataset(badLexicon, VALID_MINIMAL_TEMPLATES, VALID_MINIMAL_BLOCKLIST));
        assertTrue(ex.getMessage().contains("Unknown dictionary entry_key"));
    }

    @Test
    void failsFastOnUnknownGrammarPointId() {
        String badTemplates = VALID_MINIMAL_TEMPLATES.replace("ja_n5_tai_desu", "ja_n5_unknown_grammar_point");
        IllegalStateException ex = assertThrows(IllegalStateException.class, () ->
                loader.parseAndValidateJapaneseDataset(VALID_MINIMAL_LEXICON, badTemplates, VALID_MINIMAL_BLOCKLIST));
        assertTrue(ex.getMessage().contains("unknown grammar_point_id"));
    }

    @Test
    void failsFastOnInvalidOrMalformedTranslationPlaceholder() {
        String unknownPlaceholder = VALID_MINIMAL_TEMPLATES.replace("{OBJ}", "{MISSING_SLOT}");
        IllegalStateException unknownEx = assertThrows(IllegalStateException.class, () ->
                loader.parseAndValidateJapaneseDataset(VALID_MINIMAL_LEXICON, unknownPlaceholder, VALID_MINIMAL_BLOCKLIST));
        assertTrue(unknownEx.getMessage().contains("undeclared slot placeholder"));

        String malformedPlaceholder = VALID_MINIMAL_TEMPLATES.replace("{OBJ}", "{OBJ");
        IllegalStateException malformedEx = assertThrows(IllegalStateException.class, () ->
                loader.parseAndValidateJapaneseDataset(VALID_MINIMAL_LEXICON, malformedPlaceholder, VALID_MINIMAL_BLOCKLIST));
        assertTrue(malformedEx.getMessage().contains("malformed placeholder syntax"));
    }

    @Test
    void failsFastOnForbiddenDashesAndEmojis() {
        String emDashLexicon = VALID_MINIMAL_LEXICON.replace("mì ramen", "mì \u2014 ramen");
        assertThrows(IllegalStateException.class, () ->
                loader.parseAndValidateJapaneseDataset(emDashLexicon, VALID_MINIMAL_TEMPLATES, VALID_MINIMAL_BLOCKLIST));

        String enDashTemplates = VALID_MINIMAL_TEMPLATES.replace("I want to", "I want \u2013 to");
        assertThrows(IllegalStateException.class, () ->
                loader.parseAndValidateJapaneseDataset(VALID_MINIMAL_LEXICON, enDashTemplates, VALID_MINIMAL_BLOCKLIST));

        String emojiBlocklist = VALID_MINIMAL_BLOCKLIST.replace("[]", "[\"テスト\uD83D\uDE00\"]");
        assertThrows(IllegalStateException.class, () ->
                loader.parseAndValidateJapaneseDataset(VALID_MINIMAL_LEXICON, VALID_MINIMAL_TEMPLATES, emojiBlocklist));
    }

    @Test
    void failsFastOnConjugationMismatchAndDuplicateIds() {
        // 読む là GODAN nhưng khai báo sai thành ICHIDAN (không kết thúc bằng る)
        String badWordClassLexicon = """
                {
                  "version": "1.0.0",
                  "language": "JA",
                  "entries": [
                    {
                      "id": "ja_yomu_bad",
                      "entry_key": "ja:yomu",
                      "word_class": "ICHIDAN",
                      "tags": ["desirable_action"],
                      "frames": { "obj_wo": ["food"] },
                      "gloss_vi": "đọc",
                      "gloss_en": "read"
                    }
                  ]
                }
                """;
        IllegalStateException conjEx = assertThrows(IllegalStateException.class, () ->
                loader.parseAndValidateJapaneseDataset(badWordClassLexicon, VALID_MINIMAL_TEMPLATES, VALID_MINIMAL_BLOCKLIST));
        assertTrue(conjEx.getMessage().contains("failed conjugation verification"));

        String duplicateLexicon = """
                {
                  "version": "1.0.0",
                  "language": "JA",
                  "entries": [
                    { "id": "dup_id", "entry_key": "ja:raamen", "tags": ["food"] },
                    { "id": "dup_id", "entry_key": "ja:mizu", "tags": ["drink"] }
                  ]
                }
                """;
        IllegalStateException dupEx = assertThrows(IllegalStateException.class, () ->
                loader.parseAndValidateJapaneseDataset(duplicateLexicon, VALID_MINIMAL_TEMPLATES, VALID_MINIMAL_BLOCKLIST));
        assertTrue(dupEx.getMessage().contains("Duplicate lexicon entry id"));
    }

    @Test
    void failsFastOnKanjiInsideLiteralReadingAndSupportsExplicitLiteralReading() {
        // Văn bản cố định có chữ Hán nhưng không khai báo trường reading phải báo lỗi ngay khi nạp
        String missingReadingTemplate = """
                {
                  "version": "1.0.0",
                  "language": "JA",
                  "templates": [
                    {
                      "id": "tpl_missing_literal_reading",
                      "grammar_point_id": "ja_n5_mae_ni",
                      "min_vocab_level": "N5",
                      "parts": [
                        { "type": "literal", "text": "前に、" },
                        { "type": "literal", "text": "やすみます。" }
                      ]
                    }
                  ]
                }
                """;
        IllegalStateException missingEx = assertThrows(IllegalStateException.class, () ->
                loader.parseAndValidateJapaneseDataset(VALID_MINIMAL_LEXICON, missingReadingTemplate, VALID_MINIMAL_BLOCKLIST));
        assertTrue(missingEx.getMessage().contains("tpl_missing_literal_reading"));
        assertTrue(missingEx.getMessage().contains("Kanji"));

        // Khai báo đầy đủ reading thuần Kana phải nạp thành công
        String validReadingTemplate = """
                {
                  "version": "1.0.0",
                  "language": "JA",
                  "templates": [
                    {
                      "id": "tpl_valid_literal_reading",
                      "grammar_point_id": "ja_n5_mae_ni",
                      "min_vocab_level": "N5",
                      "parts": [
                        { "type": "literal", "text": "前に、", "reading": "まえに、" },
                        { "type": "literal", "text": "休みます。", "reading": "やすみます。" }
                      ]
                    }
                  ]
                }
                """;
        SentenceGeneratorDataset parsed = loader.parseAndValidateJapaneseDataset(
                VALID_MINIMAL_LEXICON, validReadingTemplate, VALID_MINIMAL_BLOCKLIST
        );
        TemplatePart.LiteralPart first = (TemplatePart.LiteralPart) parsed.templates().getFirst().parts().getFirst();
        assertEquals("前に、", first.text());
        assertEquals("まえに、", first.reading());
    }

    @Test
    void loadsConjugationChainAndRejectsConflictingConjugationForm() {
        String chainedTemplates = """
                {
                  "version": "1.0.0",
                  "language": "JA",
                  "templates": [
                    {
                      "id": "tpl_chained_tai_neg",
                      "grammar_point_id": "ja_n5_tai_desu",
                      "min_vocab_level": "N5",
                      "parts": [
                        { "type": "slot", "name": "OBJ", "pos": "noun", "from_frame_of": "VERB", "frame_role": "obj_wo" },
                        { "type": "literal", "text": "を" },
                        {
                          "type": "slot",
                          "name": "VERB",
                          "pos": "verb",
                          "required_tags": ["desirable_action"],
                          "requires_frame_role": "obj_wo",
                          "conjugation_chain": ["DESIRE_TAI", "POLITE_NEGATIVE"]
                        },
                        { "type": "literal", "text": "。" }
                      ],
                      "translation_vi": "Tôi không muốn {VERB} {OBJ}.",
                      "translation_en": "I do not want to {VERB} {OBJ}."
                    }
                  ]
                }
                """;
        SentenceGeneratorDataset parsed = loader.parseAndValidateJapaneseDataset(
                VALID_MINIMAL_LEXICON, chainedTemplates, VALID_MINIMAL_BLOCKLIST
        );
        TemplatePart.SlotPart verbSlot = (TemplatePart.SlotPart) parsed.templates().getFirst().parts().get(2);
        assertEquals(List.of(ConjugationForm.DESIRE_TAI, ConjugationForm.POLITE_NEGATIVE), verbSlot.conjugationChain());
        assertEquals(ConjugationForm.DESIRE_TAI, verbSlot.conjugationForm());

        String conflictingTemplate = chainedTemplates.replace(
                "\"conjugation_chain\": [\"DESIRE_TAI\", \"POLITE_NEGATIVE\"]",
                "\"conjugation_form\": \"TE_FORM\", \"conjugation_chain\": [\"DESIRE_TAI\", \"POLITE_NEGATIVE\"]"
        );
        IllegalStateException conflictEx = assertThrows(IllegalStateException.class, () ->
                loader.parseAndValidateJapaneseDataset(VALID_MINIMAL_LEXICON, conflictingTemplate, VALID_MINIMAL_BLOCKLIST));
        assertTrue(conflictEx.getMessage().contains("Conflicting conjugation_form"));
    }

    @Test
    void parsesCuratedBracketedFuriganaEnrichesDictionaryTokensAndFailsFastOnMalformedSyntax() {
        String curatedTemplates = """
                {
                  "version": "1.0.0",
                  "language": "JA",
                  "templates": [
                    {
                      "id": "tpl_curated_hibi",
                      "grammar_point_id": "ja_n5_wa_desu",
                      "min_vocab_level": "N5",
                      "furigana": "日々[ひび]の勉強[べんきょう]が大切[たいせつ]です。",
                      "translation_vi": "Việc học hằng ngày rất quan trọng.",
                      "translation_en": "Daily study is important."
                    }
                  ]
                }
                """;
        SentenceGeneratorDataset parsed = loader.parseAndValidateJapaneseDataset(
                VALID_MINIMAL_LEXICON, curatedTemplates, VALID_MINIMAL_BLOCKLIST
        );
        List<TemplatePart> parts = parsed.templates().getFirst().parts();
        // 日々 (LiteralPart) + の (LiteralPart) + 勉強 (FixedTokenPart từ từ điển ja:benkyou) + が (LiteralPart) + 大切 (LiteralPart) + です。 (LiteralPart)
        assertEquals(6, parts.size());

        TemplatePart.LiteralPart hibi = (TemplatePart.LiteralPart) parts.get(0);
        assertEquals("日々", hibi.text());
        assertEquals("ひび", hibi.reading());

        TemplatePart.FixedTokenPart benkyou = (TemplatePart.FixedTokenPart) parts.get(2);
        SentenceToken token = benkyou.token();
        assertEquals("勉強", token.surface());
        assertEquals("べんきょう", token.reading());
        assertEquals("ja:benkyou", token.entryKey());
        assertTrue(token.isInspectable());

        // Chữ Hán không có [reading] -> lỗi ngay
        String unannotatedKanji = curatedTemplates.replace("日々[ひび]", "日々");
        assertThrows(IllegalStateException.class, () ->
                loader.parseAndValidateJapaneseDataset(VALID_MINIMAL_LEXICON, unannotatedKanji, VALID_MINIMAL_BLOCKLIST));

        // Ký tự không phải Kana bên trong ngoặc vuông -> lỗi ngay
        String nonKanaReading = curatedTemplates.replace("日々[ひび]", "日々[hibi]");
        assertThrows(IllegalStateException.class, () ->
                loader.parseAndValidateJapaneseDataset(VALID_MINIMAL_LEXICON, nonKanaReading, VALID_MINIMAL_BLOCKLIST));

        // Ngoặc vuông đóng mở không khớp hoặc không đứng sau chữ Hán -> lỗi ngay
        String unmatchedBracket = curatedTemplates.replace("日々[ひび]", "日々[ひび");
        assertThrows(IllegalStateException.class, () ->
                loader.parseAndValidateJapaneseDataset(VALID_MINIMAL_LEXICON, unmatchedBracket, VALID_MINIMAL_BLOCKLIST));

        String orphanBracket = curatedTemplates.replace("日々[ひび]の", "ひび[ひび]の");
        assertThrows(IllegalStateException.class, () ->
                loader.parseAndValidateJapaneseDataset(VALID_MINIMAL_LEXICON, orphanBracket, VALID_MINIMAL_BLOCKLIST));
    }

    @Test
    void bundledDatasetCoversAll430JapaneseGrammarPointsAndAlignsEveryTemplateTokenRoundTrip() {
        SentenceGeneratorDataset dataset = loader.loadJapaneseDataset();
        OfflineCurriculumDatasetLoader curriculumLoader = new OfflineCurriculumDatasetLoader();
        List<GrammarPoint> jaPoints = curriculumLoader.loadJapaneseGrammarPoints();

        assertEquals(430, jaPoints.size(), "Expected all 430 JA N5-N1 grammar points");
        assertTrue(dataset.templates().size() >= 1900,
                "Expected at least 1900 JA N5-N1 templates/curated sentences but found "
                        + dataset.templates().size());

        Set<String> allJaIds = jaPoints.stream().map(GrammarPoint::id).collect(Collectors.toSet());
        Set<String> allN5Ids = jaPoints.stream()
                .filter(point -> ProficiencyLevel.JLPT_N5.equals(point.level()))
                .map(GrammarPoint::id)
                .collect(Collectors.toSet());
        assertEquals(55, allN5Ids.size(), "Expected exactly 55 N5 grammar points in ja_n5.json");

        Set<String> allN4Ids = jaPoints.stream()
                .filter(point -> ProficiencyLevel.JLPT_N4.equals(point.level()))
                .map(GrammarPoint::id)
                .collect(Collectors.toSet());
        assertEquals(75, allN4Ids.size(), "Expected exactly 75 N4 grammar points in ja_n4.json");

        Set<String> allN3Ids = jaPoints.stream()
                .filter(point -> ProficiencyLevel.JLPT_N3.equals(point.level()))
                .map(GrammarPoint::id)
                .collect(Collectors.toSet());
        assertEquals(100, allN3Ids.size(), "Expected exactly 100 N3 grammar points in ja_n3.json");

        Set<String> allN2Ids = jaPoints.stream()
                .filter(point -> ProficiencyLevel.JLPT_N2.equals(point.level()))
                .map(GrammarPoint::id)
                .collect(Collectors.toSet());
        assertEquals(100, allN2Ids.size(), "Expected exactly 100 N2 grammar points in ja_n2.json");

        Set<String> allN1Ids = jaPoints.stream()
                .filter(point -> ProficiencyLevel.JLPT_N1.equals(point.level()))
                .map(GrammarPoint::id)
                .collect(Collectors.toSet());
        assertEquals(100, allN1Ids.size(), "Expected exactly 100 N1 grammar points in ja_n1.json");

        Set<String> coveredIds = dataset.templates().stream()
                .map(SentenceTemplate::grammarPointId)
                .collect(Collectors.toSet());
        assertEquals(allJaIds.size(), coveredIds.size(), "Expected 100% JA generator coverage (430/430)");
        assertTrue(coveredIds.containsAll(allJaIds),
                "Missing JA grammar point coverage: " + allJaIds.stream()
                        .filter(id -> !coveredIds.contains(id))
                        .collect(Collectors.toList()));

        FuriganaSegmentBuilder furiganaBuilder = new FuriganaSegmentBuilder();
        for (SentenceTemplate template : dataset.templates()) {
            assertJapaneseTemplatePartsAlignRoundTrip(template.id(), template.parts(), furiganaBuilder);
        }
    }

    @Test
    void bundledEnglishDatasetLoadsCleanlyAndCoversAll166EnglishGrammarPoints() {
        SentenceGeneratorDataset dataset = loader.loadEnglishDataset();
        OfflineCurriculumDatasetLoader curriculumLoader = new OfflineCurriculumDatasetLoader();
        List<GrammarPoint> enPoints = curriculumLoader.loadEnglishGrammarPoints();

        assertEquals(166, enPoints.size(), "Expected all 166 EN A1-C2 grammar points");
        assertTrue(dataset.lexicon().size() >= 165, "Expected at least 165 curated EN lexicon entries");
        assertTrue(dataset.templates().size() >= 730,
                "Expected at least 730 EN A1-C2 templates/curated sentences but found "
                        + dataset.templates().size());

        Set<ProficiencyLevel> levelsPresent = dataset.lexicon().stream()
                .map(LexiconEntry::level)
                .collect(Collectors.toSet());
        assertTrue(levelsPresent.contains(ProficiencyLevel.CEFR_A1));
        assertTrue(levelsPresent.contains(ProficiencyLevel.CEFR_A2));
        assertTrue(levelsPresent.contains(ProficiencyLevel.CEFR_B1));

        Set<String> allEnIds = enPoints.stream().map(GrammarPoint::id).collect(Collectors.toSet());
        Set<String> allA1Ids = enPoints.stream()
                .filter(point -> ProficiencyLevel.CEFR_A1.equals(point.level()))
                .map(GrammarPoint::id)
                .collect(Collectors.toSet());
        assertEquals(24, allA1Ids.size(), "Expected exactly 24 A1 grammar points in en_a1.json");

        Set<String> allA2Ids = enPoints.stream()
                .filter(point -> ProficiencyLevel.CEFR_A2.equals(point.level()))
                .map(GrammarPoint::id)
                .collect(Collectors.toSet());
        assertEquals(30, allA2Ids.size(), "Expected exactly 30 A2 grammar points in en_a2.json");

        Set<String> allB1Ids = enPoints.stream()
                .filter(point -> ProficiencyLevel.CEFR_B1.equals(point.level()))
                .map(GrammarPoint::id)
                .collect(Collectors.toSet());
        assertEquals(32, allB1Ids.size(), "Expected exactly 32 B1 grammar points in en_b1.json");

        Set<String> allB2Ids = enPoints.stream()
                .filter(point -> ProficiencyLevel.CEFR_B2.equals(point.level()))
                .map(GrammarPoint::id)
                .collect(Collectors.toSet());
        assertEquals(32, allB2Ids.size(), "Expected exactly 32 B2 grammar points in en_b2.json");

        Set<String> allC1Ids = enPoints.stream()
                .filter(point -> ProficiencyLevel.CEFR_C1.equals(point.level()))
                .map(GrammarPoint::id)
                .collect(Collectors.toSet());
        assertEquals(28, allC1Ids.size(), "Expected exactly 28 C1 grammar points in en_c1.json");

        Set<String> allC2Ids = enPoints.stream()
                .filter(point -> ProficiencyLevel.CEFR_C2.equals(point.level()))
                .map(GrammarPoint::id)
                .collect(Collectors.toSet());
        assertEquals(20, allC2Ids.size(), "Expected exactly 20 C2 grammar points in en_c2.json");

        Set<String> coveredIds = dataset.templates().stream()
                .map(SentenceTemplate::grammarPointId)
                .collect(Collectors.toSet());
        assertEquals(allEnIds.size(), coveredIds.size(), "Expected 100% EN generator coverage (166/166)");
        assertTrue(coveredIds.containsAll(allEnIds),
                "Missing EN grammar point coverage: " + allEnIds.stream()
                        .filter(id -> !coveredIds.contains(id))
                        .collect(Collectors.toList()));
    }

    @Test
    void failsFastOnInvalidEnglishDatasetInputsAndParsesCuratedSentenceShorthand() {
        String validEnLexicon = """
                {
                  "version": "1.0.0",
                  "language": "EN",
                  "entries": [
                    {
                      "id": "en_she",
                      "entry_key": null,
                      "surface": "she",
                      "level": "A1",
                      "pos": "pronoun",
                      "tags": ["subj", "third_person_singular"],
                      "gloss_vi": "cô ấy",
                      "gloss_en": "she"
                    },
                    {
                      "id": "en_read",
                      "entry_key": "en:read",
                      "tags": ["action"],
                      "gloss_vi": "đọc",
                      "gloss_en": "read"
                    }
                  ]
                }
                """;
        String validEnTemplates = """
                {
                  "version": "1.0.0",
                  "language": "EN",
                  "templates": [
                    {
                      "id": "en_tpl_curated_fixed",
                      "grammar_point_id": "en_a1_present_simple",
                      "min_vocab_level": "A1",
                      "sentence": "She reads a quiet book every evening.",
                      "translation_vi": "Cô ấy đọc một cuốn sách yên tĩnh mỗi tối.",
                      "translation_en": "She reads a quiet book every evening."
                    }
                  ]
                }
                """;
        String validEnBlocklist = """
                {
                  "version": "1.0.0",
                  "language": "EN",
                  "blocked_sentences": []
                }
                """;

        // Kiểm tra cú pháp câu cố định tiếng Anh ("sentence")
        SentenceGeneratorDataset parsed = loader.parseAndValidateEnglishDataset(
                validEnLexicon, validEnTemplates, validEnBlocklist
        );
        assertEquals(1, parsed.templates().size());
        TemplatePart.LiteralPart fixedPart = (TemplatePart.LiteralPart) parsed.templates().getFirst().parts().getFirst();
        assertEquals("She reads a quiet book every evening.", fixedPart.text());

        // Khóa từ điển tiếng Anh không tồn tại -> lỗi ngay
        String badEntryKey = validEnLexicon.replace("en:read", "en:nonexistent_word_999");
        IllegalStateException keyEx = assertThrows(IllegalStateException.class, () ->
                loader.parseAndValidateEnglishDataset(badEntryKey, validEnTemplates, validEnBlocklist));
        assertTrue(keyEx.getMessage().contains("Unknown English dictionary entry_key"));

        // Cấp độ không phải CEFR (N5) trong kho từ vựng hoặc mẫu câu tiếng Anh -> lỗi ngay
        String nonCefrLexicon = validEnLexicon.replace("\"level\": \"A1\"", "\"level\": \"N5\"");
        IllegalStateException levelEx = assertThrows(IllegalStateException.class, () ->
                loader.parseAndValidateEnglishDataset(nonCefrLexicon, validEnTemplates, validEnBlocklist));
        assertTrue(levelEx.getMessage().contains("CEFR"));

        String nonCefrTemplate = validEnTemplates.replace("\"min_vocab_level\": \"A1\"", "\"min_vocab_level\": \"N5\"");
        IllegalStateException tplLevelEx = assertThrows(IllegalStateException.class, () ->
                loader.parseAndValidateEnglishDataset(validEnLexicon, nonCefrTemplate, validEnBlocklist));
        assertTrue(tplLevelEx.getMessage().contains("CEFR"));

        // agree_with_slot tham chiếu tới ô không tồn tại -> lỗi ngay
        String undeclaredAgree = """
                {
                  "version": "1.0.0",
                  "language": "EN",
                  "templates": [
                    {
                      "id": "en_tpl_bad_agree",
                      "grammar_point_id": "en_a1_present_simple",
                      "min_vocab_level": "A1",
                      "parts": [
                        {
                          "type": "slot",
                          "name": "VERB",
                          "pos": "verb",
                          "english_form": "PRESENT_AGREE",
                          "agree_with_slot": "MISSING_SUBJ"
                        }
                      ]
                    }
                  ]
                }
                """;
        IllegalStateException agreeEx = assertThrows(IllegalStateException.class, () ->
                loader.parseAndValidateEnglishDataset(validEnLexicon, undeclaredAgree, validEnBlocklist));
        assertTrue(agreeEx.getMessage().contains("undeclared agree_with_slot"));

        // Cấm gạch dài U+2014 và emoji trong dữ liệu EN
        String emDashEn = validEnTemplates.replace("quiet book", "quiet \u2014 book");
        assertThrows(IllegalStateException.class, () ->
                loader.parseAndValidateEnglishDataset(validEnLexicon, emDashEn, validEnBlocklist));
    }

    // Xác minh mọi đoạn văn bản cố định và token tuyển chọn tiếng Nhật đều căn khớp khứ hồi với FuriganaSegmentBuilder
    private static void assertJapaneseTemplatePartsAlignRoundTrip(
            String templateId,
            List<TemplatePart> parts,
            FuriganaSegmentBuilder furiganaBuilder
    ) {
        for (TemplatePart part : parts) {
            if (part instanceof TemplatePart.LiteralPart literal) {
                assertFalse(KanaConverter.containsKanji(literal.reading()),
                        "LiteralPart reading contains Kanji in " + templateId + ": " + literal.reading());
                List<FuriganaPart> aligned = furiganaBuilder.alignParts(literal.text(), literal.reading());
                String recombined = aligned.stream().map(FuriganaPart::text).collect(Collectors.joining());
                assertEquals(literal.text(), recombined,
                        "LiteralPart Furigana round-trip mismatch in " + templateId + ": " + literal.text());
            } else if (part instanceof TemplatePart.FixedTokenPart fixed) {
                SentenceToken token = fixed.token();
                assertFalse(KanaConverter.containsKanji(token.reading()),
                        "FixedTokenPart reading contains Kanji in " + templateId + ": " + token.reading());
                List<FuriganaPart> aligned = furiganaBuilder.alignParts(token.surface(), token.reading());
                String recombined = aligned.stream().map(FuriganaPart::text).collect(Collectors.joining());
                assertEquals(token.surface(), recombined,
                        "FixedTokenPart Furigana round-trip mismatch in " + templateId + ": " + token.surface());
            } else if (part instanceof TemplatePart.OptionalGroupPart group) {
                assertJapaneseTemplatePartsAlignRoundTrip(templateId, group.parts(), furiganaBuilder);
            }
        }
    }
}
