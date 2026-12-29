package com.senkoje.infrastructure.generator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.domain.conjugation.Conjugator;
import com.senkoje.domain.generator.LexiconEntry;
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
}
