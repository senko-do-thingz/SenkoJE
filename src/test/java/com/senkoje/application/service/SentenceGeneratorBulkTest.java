package com.senkoje.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.app.ApplicationContainer;
import com.senkoje.domain.conjugation.Conjugator;
import com.senkoje.domain.generator.GeneratedSentence;
import com.senkoje.domain.generator.GenerationResult;
import com.senkoje.domain.generator.LexiconEntry;
import com.senkoje.domain.generator.ProficiencyLevelOrder;
import com.senkoje.domain.generator.SentenceTemplate;
import com.senkoje.domain.generator.SentenceToken;
import com.senkoje.domain.model.GrammarPoint;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.infrastructure.config.AppDataPathResolver;
import com.senkoje.infrastructure.curriculum.OfflineCurriculumDatasetLoader;
import com.senkoje.infrastructure.dictionary.OfflineDictionaryDatasetLoader;
import com.senkoje.infrastructure.generator.OfflineSentenceGeneratorDatasetLoader;
import com.senkoje.infrastructure.generator.SentenceGeneratorDataset;
import com.senkoje.infrastructure.nlp.FuriganaPart;
import com.senkoje.infrastructure.nlp.FuriganaSegment;
import com.senkoje.infrastructure.nlp.FuriganaSegmentBuilder;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Kiểm thử tích hợp dịch vụ {@link SentenceGeneratorService}, nối dây {@link ApplicationContainer}
 * và chạy 1.000 lượt sinh câu có seed cố định cho mỗi điểm ngữ pháp trên các mức N5, N4, N3.
 */
class SentenceGeneratorBulkTest {

    private static final int DRAWS_PER_MATRIX_CELL = 1_000;
    private static final int DRAWS_PER_N5_POINT_PER_LEVEL = 60;
    private static final int DRAWS_PER_N4_POINT_PER_LEVEL = 40;
    private static final int DRAWS_PER_N3_POINT_PER_LEVEL = 20;
    private static final int DRAWS_PER_EN_A1_POINT_PER_LEVEL = 60;
    private static final int DRAWS_PER_EN_A2_POINT_PER_LEVEL = 40;
    private static final int DRAWS_PER_EN_B1_POINT_PER_LEVEL = 20;
    private static final Set<String> ORPHAN_LEADING_PARTICLES = Set.of(
            "は", "を", "が", "に", "で", "へ", "の", "と", "も", "から", "まで"
    );
    private static final List<String> PROTOTYPE_GRAMMAR_POINTS = List.of(
            "ja_n5_tai_desu",
            "ja_n5_te_kudasai"
    );
    private static final List<ProficiencyLevel> TEST_LEVELS = List.of(
            ProficiencyLevel.JLPT_N5,
            ProficiencyLevel.JLPT_N4,
            ProficiencyLevel.JLPT_N3
    );
    private static final List<ProficiencyLevel> N4_TEST_LEVELS = List.of(
            ProficiencyLevel.JLPT_N4,
            ProficiencyLevel.JLPT_N3
    );
    private static final List<ProficiencyLevel> N3_TEST_LEVELS = List.of(
            ProficiencyLevel.JLPT_N4,
            ProficiencyLevel.JLPT_N3,
            ProficiencyLevel.JLPT_N2
    );
    private static final List<ProficiencyLevel> EN_TEST_LEVELS = List.of(
            ProficiencyLevel.CEFR_A1,
            ProficiencyLevel.CEFR_A2,
            ProficiencyLevel.CEFR_B1
    );
    private static final List<ProficiencyLevel> EN_A2_TEST_LEVELS = List.of(
            ProficiencyLevel.CEFR_A2,
            ProficiencyLevel.CEFR_B1
    );
    private static final List<ProficiencyLevel> EN_B1_TEST_LEVELS = List.of(
            ProficiencyLevel.CEFR_A2,
            ProficiencyLevel.CEFR_B1,
            ProficiencyLevel.CEFR_B2
    );

    @Test
    void applicationContainerWiresSentenceGeneratorServiceCleanly(@TempDir Path tempDir) throws Exception {
        Path dbPath = tempDir.resolve("senkoje-generator-test.db");
        Clock fixedClock = Clock.fixed(Instant.parse("2026-12-30T00:00:00Z"), ApplicationContainer.DEFAULT_TIMEZONE);

        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                fixedClock
        )) {
            SentenceGeneratorService service = container.getSentenceGeneratorService();
            assertNotNull(service);
            assertTrue(service.hasGeneratorSupport("ja_n5_tai_desu"));
            assertTrue(service.hasGeneratorSupport("ja_n5_te_kudasai"));
            assertTrue(service.hasGeneratorSupport("ja_n4_ta_koto_ga_aru"));
            assertTrue(service.hasGeneratorSupport("ja_n4_potential_form"));
            assertTrue(service.hasGeneratorSupport("ja_n3_tame_ni"));
            assertTrue(service.hasGeneratorSupport("ja_n3_tsumori_de"));
            assertTrue(service.hasGeneratorSupport("en_a1_present_simple"));
            assertTrue(service.hasGeneratorSupport("en_a1_verb_to_be"));
            assertTrue(service.hasGeneratorSupport("en_a2_past_simple"));
            assertTrue(service.hasGeneratorSupport("en_a2_future_will"));
            assertTrue(service.hasGeneratorSupport("en_b1_present_perfect_continuous"));
            assertTrue(service.hasGeneratorSupport("en_b1_noun_clauses_that_what"));
            assertTrue(service.supportedGrammarPointIds(TargetLanguage.JA).size() >= 230);
            assertTrue(service.supportedGrammarPointIds(TargetLanguage.EN).size() >= 86);
            assertTrue(service.supportedGrammarPointIds(null).isEmpty());
            assertFalse(service.hasGeneratorSupport("ja_nonexistent_point"));
            assertFalse(service.hasGeneratorSupport("en_nonexistent_point"));
            assertEquals(Optional.of(ProficiencyLevel.JLPT_N5), service.minimumVocabularyLevel("ja_n5_tai_desu"));
            assertEquals(Optional.of(ProficiencyLevel.JLPT_N5), service.minimumVocabularyLevel("ja_n5_te_kudasai"));
            assertEquals(Optional.of(ProficiencyLevel.CEFR_A1), service.minimumVocabularyLevel("en_a1_present_simple"));
            assertEquals(Optional.empty(), service.minimumVocabularyLevel("ja_nonexistent_point"));

            SentenceGeneratorService.GeneratedSentenceView view = service.generateSentence(
                    "ja_n5_tai_desu",
                    ProficiencyLevel.JLPT_N5,
                    42L
            );
            assertTrue(view.isSuccess());
            assertFalse(view.furiganaSegments().isEmpty());

            SentenceGeneratorService.GeneratedSentenceView enView = service.generateSentence(
                    "en_a1_present_simple",
                    ProficiencyLevel.CEFR_A1,
                    42L
            );
            assertTrue(enView.isSuccess());
            assertTrue(enView.furiganaSegments().isEmpty(), "English generation must not emit Japanese Furigana segments");

            SentenceGeneratorService.GeneratedSentenceView unsupportedView = service.generateSentence(
                    "ja_nonexistent_point",
                    ProficiencyLevel.JLPT_N5,
                    42L
            );
            assertFalse(unsupportedView.isSuccess());
            assertTrue(unsupportedView.furiganaSegments().isEmpty());
            GenerationResult.Unavailable unavailable = assertInstanceOf(
                    GenerationResult.Unavailable.class,
                    unsupportedView.result()
            );
            assertEquals(GenerationResult.UnavailableReason.UNSUPPORTED_GRAMMAR_POINT, unavailable.reason());
        }
    }

    @Test
    void bulkSeededGenerationAcrossLevelMatrixMaintainsInvariantsAndUnlocksHigherLevelVocab() {
        OfflineSentenceGeneratorDatasetLoader loader = new OfflineSentenceGeneratorDatasetLoader(
                new OfflineDictionaryDatasetLoader(),
                new OfflineCurriculumDatasetLoader(),
                new Conjugator()
        );
        SentenceGeneratorDataset dataset = loader.loadJapaneseDataset();
        Map<String, ProficiencyLevel> levelByEntryKey = new HashMap<>();
        for (LexiconEntry entry : dataset.lexicon()) {
            if (entry.entryKey() != null) {
                levelByEntryKey.put(entry.entryKey(), entry.level());
            }
        }

        SentenceGeneratorService service = new SentenceGeneratorService(loader, new FuriganaSegmentBuilder());

        for (String grammarPointId : PROTOTYPE_GRAMMAR_POINTS) {
            Set<ProficiencyLevel> observedLevelsAtN5 = new HashSet<>();
            Set<ProficiencyLevel> observedLevelsAtN4 = new HashSet<>();
            Set<ProficiencyLevel> observedLevelsAtN3 = new HashSet<>();

            for (ProficiencyLevel cap : TEST_LEVELS) {
                for (int i = 0; i < DRAWS_PER_MATRIX_CELL; i++) {
                    long seed = (grammarPointId.hashCode() * 31_337L) + (cap.code().hashCode() * 1_009L) + i;
                    SentenceGeneratorService.GeneratedSentenceView view = service.generateSentence(grammarPointId, cap, seed);

                    assertTrue(view.isSuccess(), "Expected success for " + grammarPointId + " at " + cap.code());
                    GeneratedSentence sentence = assertInstanceOf(GenerationResult.Success.class, view.result()).sentence();

                    String surface = sentence.surfaceText();
                    String reading = sentence.readingText();
                    assertFalse(surface.isBlank(), "Surface must not be blank");
                    assertFalse(reading.isBlank(), "Reading must not be blank");
                    assertFalse(surface.startsWith("は"), "Orphaned particle は detected: " + surface);

                    assertNotNull(sentence.translationVi());
                    assertNotNull(sentence.translationEn());
                    assertFalse(sentence.translationVi().contains("{") || sentence.translationVi().contains("}"),
                            "Unresolved placeholder in translationVi: " + sentence.translationVi());
                    assertFalse(sentence.translationEn().contains("{") || sentence.translationEn().contains("}"),
                            "Unresolved placeholder in translationEn: " + sentence.translationEn());

                    // Kiểm tra tính toàn vẹn khứ hồi và cờ isInspectable khớp 1-1 giữa SentenceToken và FuriganaSegment
                    assertEquals(sentence.tokens().size(), view.furiganaSegments().size());
                    for (int idx = 0; idx < sentence.tokens().size(); idx++) {
                        SentenceToken token = sentence.tokens().get(idx);
                        FuriganaSegment segment = view.furiganaSegments().get(idx);
                        assertEquals(token.isInspectable(), segment.isInspectable(),
                                "Inspectable mismatch at token " + idx + " (" + token.surface() + ")");
                        if (token.isInspectable()) {
                            assertNotNull(token.baseForm());
                            assertNotNull(token.baseReading());
                            assertNotNull(token.partOfSpeech());
                            assertNotNull(token.level());
                            assertNotNull(segment.token());
                        } else {
                            assertTrue(token.literal());
                        }
                    }
                    String recombinedFromFurigana = view.furiganaSegments().stream()
                            .flatMap(segment -> segment.parts().stream())
                            .map(FuriganaPart::text)
                            .collect(Collectors.joining());
                    assertEquals(surface, recombinedFromFurigana, "Furigana round-trip mismatch for " + surface);

                    // Kiểm tra mọi token có entryKey đều tuân thủ nghiêm ngặt giới hạn cấp độ từ vựng
                    for (SentenceToken token : sentence.tokens()) {
                        assertFalse(token.reading().isBlank());
                        if (token.entryKey() != null) {
                            ProficiencyLevel tokenLevel = levelByEntryKey.get(token.entryKey());
                            assertNotNull(tokenLevel, "Missing lexicon level for entryKey " + token.entryKey());
                            assertTrue(
                                    ProficiencyLevelOrder.isAtOrBelow(tokenLevel, cap),
                                    "Token " + token.entryKey() + " (" + tokenLevel.code()
                                            + ") exceeded cap " + cap.code()
                            );
                            if (cap.equals(ProficiencyLevel.JLPT_N5)) {
                                observedLevelsAtN5.add(tokenLevel);
                            } else if (cap.equals(ProficiencyLevel.JLPT_N4)) {
                                observedLevelsAtN4.add(tokenLevel);
                            } else if (cap.equals(ProficiencyLevel.JLPT_N3)) {
                                observedLevelsAtN3.add(tokenLevel);
                            }
                        }
                    }
                }
            }

            // Trần N5 chỉ sinh từ N5; trần N4 mở khóa thêm từ N4; trần N3 mở khóa thêm từ N3
            assertEquals(Set.of(ProficiencyLevel.JLPT_N5), observedLevelsAtN5,
                    "N5 cap must only emit N5 tokens for " + grammarPointId);
            assertTrue(observedLevelsAtN4.contains(ProficiencyLevel.JLPT_N4),
                    "N4 cap should unlock N4 vocabulary for " + grammarPointId);
            assertTrue(observedLevelsAtN3.contains(ProficiencyLevel.JLPT_N3),
                    "N3 cap should unlock N3 vocabulary for " + grammarPointId);
        }
    }

    @Test
    void bulkSeededGenerationCoversAll55N5GrammarPointsAcrossN5N4N3WithStrictInvariants() {
        OfflineCurriculumDatasetLoader curriculumLoader = new OfflineCurriculumDatasetLoader();
        List<String> allN5GrammarPoints = curriculumLoader.loadJapaneseGrammarPoints().stream()
                .filter(point -> ProficiencyLevel.JLPT_N5.equals(point.level()))
                .map(GrammarPoint::id)
                .toList();
        assertEquals(55, allN5GrammarPoints.size(), "Expected all 55 JLPT N5 grammar points");

        OfflineSentenceGeneratorDatasetLoader loader = new OfflineSentenceGeneratorDatasetLoader(
                new OfflineDictionaryDatasetLoader(),
                curriculumLoader,
                new Conjugator()
        );
        SentenceGeneratorDataset dataset = loader.loadJapaneseDataset();
        Map<String, SentenceTemplate> templatesById = new HashMap<>(dataset.templates().size());
        for (SentenceTemplate template : dataset.templates()) {
            templatesById.put(template.id(), template);
        }

        SentenceGeneratorService service = new SentenceGeneratorService(loader, new FuriganaSegmentBuilder());

        for (String grammarPointId : allN5GrammarPoints) {
            assertTrue(service.hasGeneratorSupport(grammarPointId),
                    "Expected generator support for N5 point: " + grammarPointId);
            assertEquals(Optional.of(ProficiencyLevel.JLPT_N5), service.minimumVocabularyLevel(grammarPointId),
                    "Every N5 grammar point must be satisfiable at N5 vocabulary cap: " + grammarPointId);

            for (ProficiencyLevel cap : TEST_LEVELS) {
                for (int i = 0; i < DRAWS_PER_N5_POINT_PER_LEVEL; i++) {
                    long seed = (grammarPointId.hashCode() * 65_537L) + (cap.code().hashCode() * 2_053L) + i;
                    SentenceGeneratorService.GeneratedSentenceView view = service.generateSentence(grammarPointId, cap, seed);

                    assertTrue(view.isSuccess(), "Expected success for " + grammarPointId + " at " + cap.code());
                    GeneratedSentence sentence = assertInstanceOf(GenerationResult.Success.class, view.result()).sentence();

                    String surface = sentence.surfaceText();
                    String reading = sentence.readingText();
                    assertFalse(surface.isBlank(), "Surface must not be blank for " + grammarPointId);
                    assertFalse(reading.isBlank(), "Reading must not be blank for " + grammarPointId);
                    SentenceToken firstToken = sentence.tokens().getFirst();
                    assertFalse(
                            firstToken.literal() && ORPHAN_LEADING_PARTICLES.contains(firstToken.surface()),
                            "Orphaned leading particle token '" + firstToken.surface()
                                    + "' in " + grammarPointId + ": " + surface
                    );

                    assertNotNull(sentence.translationVi(), "Missing translationVi for " + grammarPointId);
                    assertNotNull(sentence.translationEn(), "Missing translationEn for " + grammarPointId);
                    assertFalse(sentence.translationVi().isBlank(), "Blank translationVi for " + grammarPointId);
                    assertFalse(sentence.translationEn().isBlank(), "Blank translationEn for " + grammarPointId);
                    assertFalse(sentence.translationVi().contains("{") || sentence.translationVi().contains("}"),
                            "Unresolved placeholder in translationVi: " + sentence.translationVi());
                    assertFalse(sentence.translationEn().contains("{") || sentence.translationEn().contains("}"),
                            "Unresolved placeholder in translationEn: " + sentence.translationEn());

                    // Kiểm tra parity 1-1 giữa SentenceToken và FuriganaSegment
                    assertEquals(sentence.tokens().size(), view.furiganaSegments().size());
                    SentenceTemplate template = templatesById.get(sentence.templateId());
                    assertNotNull(template, "Missing template metadata for " + sentence.templateId());
                    boolean isSlotBasedTemplate = !template.declaredSlotNames().isEmpty();

                    for (int idx = 0; idx < sentence.tokens().size(); idx++) {
                        SentenceToken token = sentence.tokens().get(idx);
                        FuriganaSegment segment = view.furiganaSegments().get(idx);
                        assertFalse(token.reading().isBlank());
                        assertEquals(token.isInspectable(), segment.isInspectable(),
                                "Inspectable mismatch at token " + idx + " in " + sentence.templateId());
                        if (token.isInspectable()) {
                            assertNotNull(token.baseForm());
                            assertNotNull(token.baseReading());
                            assertNotNull(segment.token());
                            if (isSlotBasedTemplate) {
                                assertNotNull(token.level(),
                                        "Slot token must carry level in " + sentence.templateId());
                                assertTrue(
                                        ProficiencyLevelOrder.isAtOrBelow(token.level(), cap),
                                        "Slot token " + token.surface() + " (" + token.level().code()
                                                + ") exceeded cap " + cap.code() + " in " + sentence.templateId()
                                );
                            }
                        } else {
                            assertTrue(token.literal());
                        }
                    }

                    // Khứ hồi Furigana phải khớp tuyệt đối với văn bản gốc
                    String recombined = view.furiganaSegments().stream()
                            .flatMap(segment -> segment.parts().stream())
                            .map(FuriganaPart::text)
                            .collect(Collectors.joining());
                    assertEquals(surface, recombined, "Furigana round-trip mismatch for " + surface);

                    // Chắc chắn mẫu câu được chọn tôn trọng ngưỡng minVocabLevel
                    assertTrue(
                            ProficiencyLevelOrder.isAtOrBelow(template.minVocabLevel(), cap),
                            "Template " + template.id() + " minVocabLevel exceeded cap " + cap.code()
                    );
                }
            }
        }
    }

    @Test
    void bulkSeededGenerationCoversAll24EnA1GrammarPointsAcrossA1A2B1WithStrictInvariants() {
        OfflineCurriculumDatasetLoader curriculumLoader = new OfflineCurriculumDatasetLoader();
        List<String> allEnA1GrammarPoints = curriculumLoader.loadEnglishGrammarPoints().stream()
                .filter(point -> ProficiencyLevel.CEFR_A1.equals(point.level()))
                .map(GrammarPoint::id)
                .toList();
        assertEquals(24, allEnA1GrammarPoints.size(), "Expected all 24 CEFR A1 grammar points");

        OfflineSentenceGeneratorDatasetLoader loader = new OfflineSentenceGeneratorDatasetLoader(
                new OfflineDictionaryDatasetLoader(),
                curriculumLoader,
                new Conjugator()
        );
        SentenceGeneratorDataset dataset = loader.loadEnglishDataset();
        Map<String, SentenceTemplate> templatesById = new HashMap<>(dataset.templates().size());
        for (SentenceTemplate template : dataset.templates()) {
            templatesById.put(template.id(), template);
        }

        SentenceGeneratorService service = new SentenceGeneratorService(loader, new FuriganaSegmentBuilder());

        Set<ProficiencyLevel> observedAtA1 = new HashSet<>();
        Set<ProficiencyLevel> observedAtA2 = new HashSet<>();
        Set<ProficiencyLevel> observedAtB1 = new HashSet<>();

        for (String grammarPointId : allEnA1GrammarPoints) {
            assertTrue(service.hasGeneratorSupport(grammarPointId),
                    "Expected generator support for EN A1 point: " + grammarPointId);
            assertEquals(Optional.of(ProficiencyLevel.CEFR_A1), service.minimumVocabularyLevel(grammarPointId),
                    "Every EN A1 grammar point must be satisfiable at A1 vocabulary cap: " + grammarPointId);

            for (ProficiencyLevel cap : EN_TEST_LEVELS) {
                for (int i = 0; i < DRAWS_PER_EN_A1_POINT_PER_LEVEL; i++) {
                    long seed = (grammarPointId.hashCode() * 52_427L) + (cap.code().hashCode() * 1_993L) + i;
                    SentenceGeneratorService.GeneratedSentenceView view = service.generateSentence(grammarPointId, cap, seed);

                    assertTrue(view.isSuccess(), "Expected success for " + grammarPointId + " at " + cap.code());
                    assertTrue(view.furiganaSegments().isEmpty(),
                            "English generation must never produce Furigana segments for " + grammarPointId);

                    GeneratedSentence sentence = assertInstanceOf(GenerationResult.Success.class, view.result()).sentence();
                    String surface = sentence.surfaceText();
                    assertFalse(surface.isBlank(), "Surface must not be blank for " + grammarPointId);
                    assertFalse(surface.contains("  "), "Double spaces detected in " + grammarPointId + ": " + surface);
                    assertFalse(surface.contains("{") || surface.contains("}"),
                            "Unresolved placeholder in surface: " + surface);
                    assertTrue(Character.isUpperCase(surface.codePointAt(0)),
                            "English sentence must start with a capital letter: " + surface);

                    assertNotNull(sentence.translationVi(), "Missing translationVi for " + grammarPointId);
                    assertNotNull(sentence.translationEn(), "Missing translationEn for " + grammarPointId);
                    assertFalse(sentence.translationVi().isBlank(), "Blank translationVi for " + grammarPointId);
                    assertFalse(sentence.translationEn().isBlank(), "Blank translationEn for " + grammarPointId);
                    assertFalse(sentence.translationVi().contains("{") || sentence.translationVi().contains("}"),
                            "Unresolved placeholder in translationVi: " + sentence.translationVi());
                    assertFalse(sentence.translationEn().contains("{") || sentence.translationEn().contains("}"),
                            "Unresolved placeholder in translationEn: " + sentence.translationEn());

                    SentenceTemplate template = templatesById.get(sentence.templateId());
                    assertNotNull(template, "Missing template metadata for " + sentence.templateId());
                    assertTrue(
                            ProficiencyLevelOrder.isAtOrBelow(template.minVocabLevel(), cap),
                            "Template " + template.id() + " minVocabLevel exceeded cap " + cap.code()
                    );

                    for (SentenceToken token : sentence.tokens()) {
                        if (token.isInspectable()) {
                            assertNotNull(token.level(), "Slot token must carry CEFR level in " + sentence.templateId());
                            assertTrue(token.level().isCefr(), "EN token must carry CEFR level: " + token.level());
                            assertTrue(
                                    ProficiencyLevelOrder.isAtOrBelow(token.level(), cap),
                                    "Slot token " + token.surface() + " (" + token.level().code()
                                            + ") exceeded cap " + cap.code() + " in " + sentence.templateId()
                            );
                            if (cap.equals(ProficiencyLevel.CEFR_A1)) {
                                observedAtA1.add(token.level());
                            } else if (cap.equals(ProficiencyLevel.CEFR_A2)) {
                                observedAtA2.add(token.level());
                            } else if (cap.equals(ProficiencyLevel.CEFR_B1)) {
                                observedAtB1.add(token.level());
                            }
                        }
                    }
                }
            }
        }

        // Trần A1 chỉ sinh từ A1; trần A2 mở khóa thêm từ A2; trần B1 mở khóa thêm từ B1
        assertEquals(Set.of(ProficiencyLevel.CEFR_A1), observedAtA1,
                "A1 cap must only emit A1 English tokens");
        assertTrue(observedAtA2.contains(ProficiencyLevel.CEFR_A2),
                "A2 cap must unlock A2 English vocabulary");
        assertTrue(observedAtB1.contains(ProficiencyLevel.CEFR_B1),
                "B1 cap must unlock B1 English vocabulary");
    }

    @Test
    void bulkSeededGenerationCoversAll75N4GrammarPointsAcrossN4N3WithStrictInvariants() {
        OfflineCurriculumDatasetLoader curriculumLoader = new OfflineCurriculumDatasetLoader();
        List<String> allN4GrammarPoints = curriculumLoader.loadJapaneseGrammarPoints().stream()
                .filter(point -> ProficiencyLevel.JLPT_N4.equals(point.level()))
                .map(GrammarPoint::id)
                .toList();
        assertEquals(75, allN4GrammarPoints.size(), "Expected all 75 JLPT N4 grammar points");

        OfflineSentenceGeneratorDatasetLoader loader = new OfflineSentenceGeneratorDatasetLoader(
                new OfflineDictionaryDatasetLoader(),
                curriculumLoader,
                new Conjugator()
        );
        SentenceGeneratorDataset dataset = loader.loadJapaneseDataset();
        Map<String, SentenceTemplate> templatesById = new HashMap<>(dataset.templates().size());
        for (SentenceTemplate template : dataset.templates()) {
            templatesById.put(template.id(), template);
        }
        Map<String, ProficiencyLevel> levelByEntryKey = new HashMap<>();
        for (LexiconEntry entry : dataset.lexicon()) {
            if (entry.entryKey() != null) {
                levelByEntryKey.put(entry.entryKey(), entry.level());
            }
        }

        SentenceGeneratorService service = new SentenceGeneratorService(loader, new FuriganaSegmentBuilder());

        for (String grammarPointId : allN4GrammarPoints) {
            assertTrue(service.hasGeneratorSupport(grammarPointId),
                    "Expected generator support for N4 point: " + grammarPointId);
            Optional<ProficiencyLevel> minLevel = service.minimumVocabularyLevel(grammarPointId);
            assertTrue(minLevel.isPresent(),
                    "Every N4 grammar point must have a satisfiable vocabulary level: " + grammarPointId);
            assertTrue(
                    ProficiencyLevelOrder.isAtOrBelow(minLevel.get(), ProficiencyLevel.JLPT_N4),
                    "Every N4 grammar point must be satisfiable at N4 cap or below: " + grammarPointId
                            + " (found " + minLevel.get().code() + ")"
            );

            for (ProficiencyLevel cap : N4_TEST_LEVELS) {
                for (int i = 0; i < DRAWS_PER_N4_POINT_PER_LEVEL; i++) {
                    long seed = (grammarPointId.hashCode() * 73_939L) + (cap.code().hashCode() * 3_571L) + i;
                    SentenceGeneratorService.GeneratedSentenceView view = service.generateSentence(grammarPointId, cap, seed);

                    assertTrue(view.isSuccess(), "Expected success for " + grammarPointId + " at " + cap.code());
                    GeneratedSentence sentence = assertInstanceOf(GenerationResult.Success.class, view.result()).sentence();

                    String surface = sentence.surfaceText();
                    String reading = sentence.readingText();
                    assertFalse(surface.isBlank(), "Surface must not be blank for " + grammarPointId);
                    assertFalse(reading.isBlank(), "Reading must not be blank for " + grammarPointId);
                    SentenceToken firstToken = sentence.tokens().getFirst();
                    assertFalse(
                            firstToken.literal() && ORPHAN_LEADING_PARTICLES.contains(firstToken.surface()),
                            "Orphaned leading particle token '" + firstToken.surface()
                                    + "' in " + grammarPointId + ": " + surface
                    );

                    assertNotNull(sentence.translationVi(), "Missing translationVi for " + grammarPointId);
                    assertNotNull(sentence.translationEn(), "Missing translationEn for " + grammarPointId);
                    assertFalse(sentence.translationVi().isBlank(), "Blank translationVi for " + grammarPointId);
                    assertFalse(sentence.translationEn().isBlank(), "Blank translationEn for " + grammarPointId);
                    assertFalse(sentence.translationVi().contains("{") || sentence.translationVi().contains("}"),
                            "Unresolved placeholder in translationVi: " + sentence.translationVi());
                    assertFalse(sentence.translationEn().contains("{") || sentence.translationEn().contains("}"),
                            "Unresolved placeholder in translationEn: " + sentence.translationEn());

                    assertEquals(sentence.tokens().size(), view.furiganaSegments().size());
                    SentenceTemplate template = templatesById.get(sentence.templateId());
                    assertNotNull(template, "Missing template metadata for " + sentence.templateId());
                    boolean isSlotBasedTemplate = !template.declaredSlotNames().isEmpty();

                    // Câu cố định tuyển chọn kiểm tra theo minVocabLevel; mẫu có ô kiểm tra nghiêm ngặt từng token từ vựng
                    assertTrue(
                            ProficiencyLevelOrder.isAtOrBelow(template.minVocabLevel(), cap),
                            "Template " + template.id() + " minVocabLevel exceeded cap " + cap.code()
                    );

                    for (int idx = 0; idx < sentence.tokens().size(); idx++) {
                        SentenceToken token = sentence.tokens().get(idx);
                        FuriganaSegment segment = view.furiganaSegments().get(idx);
                        assertFalse(token.reading().isBlank());
                        assertEquals(token.isInspectable(), segment.isInspectable(),
                                "Inspectable mismatch at token " + idx + " in " + sentence.templateId());
                        if (token.isInspectable()) {
                            assertNotNull(token.baseForm());
                            assertNotNull(token.baseReading());
                            assertNotNull(segment.token());
                            if (isSlotBasedTemplate) {
                                assertNotNull(token.level(),
                                        "Slot token must carry level in " + sentence.templateId());
                                assertTrue(
                                        ProficiencyLevelOrder.isAtOrBelow(token.level(), cap),
                                        "Slot token " + token.surface() + " (" + token.level().code()
                                                + ") exceeded cap " + cap.code() + " in " + sentence.templateId()
                                );
                                if (token.entryKey() != null) {
                                    ProficiencyLevel lexiconLevel = levelByEntryKey.get(token.entryKey());
                                    assertNotNull(lexiconLevel,
                                            "Missing JA lexicon level for entryKey " + token.entryKey());
                                    assertTrue(
                                            ProficiencyLevelOrder.isAtOrBelow(lexiconLevel, cap),
                                            "Lexicon entry " + token.entryKey() + " exceeded cap " + cap.code()
                                    );
                                }
                            }
                        } else {
                            assertTrue(token.literal());
                        }
                    }

                    String recombined = view.furiganaSegments().stream()
                            .flatMap(segment -> segment.parts().stream())
                            .map(FuriganaPart::text)
                            .collect(Collectors.joining());
                    assertEquals(surface, recombined, "Furigana round-trip mismatch for " + surface);
                }
            }
        }
    }

    @Test
    void bulkSeededGenerationCoversAll30EnA2GrammarPointsAcrossA2B1WithStrictInvariants() {
        OfflineCurriculumDatasetLoader curriculumLoader = new OfflineCurriculumDatasetLoader();
        List<String> allEnA2GrammarPoints = curriculumLoader.loadEnglishGrammarPoints().stream()
                .filter(point -> ProficiencyLevel.CEFR_A2.equals(point.level()))
                .map(GrammarPoint::id)
                .toList();
        assertEquals(30, allEnA2GrammarPoints.size(), "Expected all 30 CEFR A2 grammar points");

        OfflineSentenceGeneratorDatasetLoader loader = new OfflineSentenceGeneratorDatasetLoader(
                new OfflineDictionaryDatasetLoader(),
                curriculumLoader,
                new Conjugator()
        );
        SentenceGeneratorDataset dataset = loader.loadEnglishDataset();
        Map<String, SentenceTemplate> templatesById = new HashMap<>(dataset.templates().size());
        for (SentenceTemplate template : dataset.templates()) {
            templatesById.put(template.id(), template);
        }

        SentenceGeneratorService service = new SentenceGeneratorService(loader, new FuriganaSegmentBuilder());

        for (String grammarPointId : allEnA2GrammarPoints) {
            assertTrue(service.hasGeneratorSupport(grammarPointId),
                    "Expected generator support for EN A2 point: " + grammarPointId);
            Optional<ProficiencyLevel> minLevel = service.minimumVocabularyLevel(grammarPointId);
            assertTrue(minLevel.isPresent(),
                    "Every EN A2 grammar point must have a satisfiable vocabulary level: " + grammarPointId);
            assertTrue(
                    ProficiencyLevelOrder.isAtOrBelow(minLevel.get(), ProficiencyLevel.CEFR_A2),
                    "Every EN A2 grammar point must be satisfiable at A2 cap or below: " + grammarPointId
                            + " (found " + minLevel.get().code() + ")"
            );

            for (ProficiencyLevel cap : EN_A2_TEST_LEVELS) {
                for (int i = 0; i < DRAWS_PER_EN_A2_POINT_PER_LEVEL; i++) {
                    long seed = (grammarPointId.hashCode() * 61_331L) + (cap.code().hashCode() * 2_903L) + i;
                    SentenceGeneratorService.GeneratedSentenceView view = service.generateSentence(grammarPointId, cap, seed);

                    assertTrue(view.isSuccess(), "Expected success for " + grammarPointId + " at " + cap.code());
                    assertTrue(view.furiganaSegments().isEmpty(),
                            "English generation must never produce Furigana segments for " + grammarPointId);

                    GeneratedSentence sentence = assertInstanceOf(GenerationResult.Success.class, view.result()).sentence();
                    String surface = sentence.surfaceText();
                    assertFalse(surface.isBlank(), "Surface must not be blank for " + grammarPointId);
                    assertFalse(surface.contains("  "), "Double spaces detected in " + grammarPointId + ": " + surface);
                    assertFalse(surface.contains("{") || surface.contains("}"),
                            "Unresolved placeholder in surface: " + surface);
                    assertTrue(Character.isUpperCase(surface.codePointAt(0)),
                            "English sentence must start with a capital letter: " + surface);

                    assertNotNull(sentence.translationVi(), "Missing translationVi for " + grammarPointId);
                    assertNotNull(sentence.translationEn(), "Missing translationEn for " + grammarPointId);
                    assertFalse(sentence.translationVi().isBlank(), "Blank translationVi for " + grammarPointId);
                    assertFalse(sentence.translationEn().isBlank(), "Blank translationEn for " + grammarPointId);
                    assertFalse(sentence.translationVi().contains("{") || sentence.translationVi().contains("}"),
                            "Unresolved placeholder in translationVi: " + sentence.translationVi());
                    assertFalse(sentence.translationEn().contains("{") || sentence.translationEn().contains("}"),
                            "Unresolved placeholder in translationEn: " + sentence.translationEn());

                    SentenceTemplate template = templatesById.get(sentence.templateId());
                    assertNotNull(template, "Missing template metadata for " + sentence.templateId());
                    assertTrue(
                            ProficiencyLevelOrder.isAtOrBelow(template.minVocabLevel(), cap),
                            "Template " + template.id() + " minVocabLevel exceeded cap " + cap.code()
                    );

                    boolean isSlotBasedTemplate = !template.declaredSlotNames().isEmpty();
                    if (isSlotBasedTemplate) {
                        for (SentenceToken token : sentence.tokens()) {
                            if (token.isInspectable()) {
                                assertNotNull(token.level(), "Slot token must carry CEFR level in " + sentence.templateId());
                                assertTrue(token.level().isCefr(), "EN token must carry CEFR level: " + token.level());
                                assertTrue(
                                        ProficiencyLevelOrder.isAtOrBelow(token.level(), cap),
                                        "Slot token " + token.surface() + " (" + token.level().code()
                                                + ") exceeded cap " + cap.code() + " in " + sentence.templateId()
                                );
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    void bulkSeededGenerationCoversAll100N3GrammarPointsAcrossN4N3N2WithStrictInvariants() {
        OfflineCurriculumDatasetLoader curriculumLoader = new OfflineCurriculumDatasetLoader();
        List<String> allN3GrammarPoints = curriculumLoader.loadJapaneseGrammarPoints().stream()
                .filter(point -> ProficiencyLevel.JLPT_N3.equals(point.level()))
                .map(GrammarPoint::id)
                .toList();
        assertEquals(100, allN3GrammarPoints.size(), "Expected all 100 JLPT N3 grammar points");

        OfflineSentenceGeneratorDatasetLoader loader = new OfflineSentenceGeneratorDatasetLoader(
                new OfflineDictionaryDatasetLoader(),
                curriculumLoader,
                new Conjugator()
        );
        SentenceGeneratorDataset dataset = loader.loadJapaneseDataset();
        Map<String, SentenceTemplate> templatesById = new HashMap<>(dataset.templates().size());
        Map<String, List<SentenceTemplate>> templatesByPoint = new HashMap<>();
        for (SentenceTemplate template : dataset.templates()) {
            templatesById.put(template.id(), template);
            templatesByPoint.computeIfAbsent(template.grammarPointId(), ignored -> new java.util.ArrayList<>())
                    .add(template);
        }

        SentenceGeneratorService service = new SentenceGeneratorService(loader, new FuriganaSegmentBuilder());

        for (String grammarPointId : allN3GrammarPoints) {
            assertTrue(service.hasGeneratorSupport(grammarPointId),
                    "Expected generator support for N3 point: " + grammarPointId);
            Optional<ProficiencyLevel> minLevel = service.minimumVocabularyLevel(grammarPointId);
            assertTrue(minLevel.isPresent(),
                    "Every N3 grammar point must have a satisfiable vocabulary level: " + grammarPointId);
            assertTrue(
                    ProficiencyLevelOrder.isAtOrBelow(minLevel.get(), ProficiencyLevel.JLPT_N4),
                    "Every N3 grammar point must be satisfiable at N4 cap or below: " + grammarPointId
                            + " (found " + minLevel.get().code() + ")"
            );

            // Xác minh toàn bộ mẫu cố định tuyển chọn của điểm ngữ pháp đều có bản dịch song ngữ sạch và khớp cấp độ
            List<SentenceTemplate> pointTemplates = templatesByPoint.getOrDefault(grammarPointId, List.of());
            assertTrue(pointTemplates.size() >= 5,
                    "Expected at least 5 templates/curated sentences for N3 point " + grammarPointId);
            for (SentenceTemplate tpl : pointTemplates) {
                assertNotNull(tpl.translationVi(), "Missing translationVi in " + tpl.id());
                assertNotNull(tpl.translationEn(), "Missing translationEn in " + tpl.id());
                assertFalse(tpl.translationVi().isBlank(), "Blank translationVi in " + tpl.id());
                assertFalse(tpl.translationEn().isBlank(), "Blank translationEn in " + tpl.id());
            }

            for (ProficiencyLevel cap : N3_TEST_LEVELS) {
                for (int i = 0; i < DRAWS_PER_N3_POINT_PER_LEVEL; i++) {
                    long seed = (grammarPointId.hashCode() * 81_919L) + (cap.code().hashCode() * 4_093L) + i;
                    SentenceGeneratorService.GeneratedSentenceView view = service.generateSentence(grammarPointId, cap, seed);

                    assertTrue(view.isSuccess(), "Expected success for " + grammarPointId + " at " + cap.code());
                    GeneratedSentence sentence = assertInstanceOf(GenerationResult.Success.class, view.result()).sentence();

                    String surface = sentence.surfaceText();
                    String reading = sentence.readingText();
                    assertFalse(surface.isBlank(), "Surface must not be blank for " + grammarPointId);
                    assertFalse(reading.isBlank(), "Reading must not be blank for " + grammarPointId);
                    SentenceToken firstToken = sentence.tokens().getFirst();
                    assertFalse(
                            firstToken.literal() && ORPHAN_LEADING_PARTICLES.contains(firstToken.surface()),
                            "Orphaned leading particle token '" + firstToken.surface()
                                    + "' in " + grammarPointId + ": " + surface
                    );

                    assertNotNull(sentence.translationVi());
                    assertNotNull(sentence.translationEn());
                    assertFalse(sentence.translationVi().isBlank());
                    assertFalse(sentence.translationEn().isBlank());
                    assertFalse(sentence.translationVi().contains("{") || sentence.translationVi().contains("}"));
                    assertFalse(sentence.translationEn().contains("{") || sentence.translationEn().contains("}"));

                    assertEquals(sentence.tokens().size(), view.furiganaSegments().size());
                    SentenceTemplate template = templatesById.get(sentence.templateId());
                    assertNotNull(template, "Missing template metadata for " + sentence.templateId());
                    assertTrue(
                            ProficiencyLevelOrder.isAtOrBelow(template.minVocabLevel(), cap),
                            "Template " + template.id() + " minVocabLevel exceeded cap " + cap.code()
                    );

                    boolean isSlotBasedTemplate = !template.declaredSlotNames().isEmpty();
                    for (int idx = 0; idx < sentence.tokens().size(); idx++) {
                        SentenceToken token = sentence.tokens().get(idx);
                        FuriganaSegment segment = view.furiganaSegments().get(idx);
                        assertFalse(token.reading().isBlank());
                        assertEquals(token.isInspectable(), segment.isInspectable());
                        if (token.isInspectable() && isSlotBasedTemplate) {
                            assertNotNull(token.level());
                            assertTrue(ProficiencyLevelOrder.isAtOrBelow(token.level(), cap));
                        }
                    }

                    String recombined = view.furiganaSegments().stream()
                            .flatMap(segment -> segment.parts().stream())
                            .map(FuriganaPart::text)
                            .collect(Collectors.joining());
                    assertEquals(surface, recombined, "Furigana round-trip mismatch for " + surface);
                }
            }
        }
    }

    @Test
    void bulkSeededGenerationCoversAll32EnB1GrammarPointsAcrossA2B1B2WithStrictInvariants() {
        OfflineCurriculumDatasetLoader curriculumLoader = new OfflineCurriculumDatasetLoader();
        List<String> allEnB1GrammarPoints = curriculumLoader.loadEnglishGrammarPoints().stream()
                .filter(point -> ProficiencyLevel.CEFR_B1.equals(point.level()))
                .map(GrammarPoint::id)
                .toList();
        assertEquals(32, allEnB1GrammarPoints.size(), "Expected all 32 CEFR B1 grammar points");

        OfflineSentenceGeneratorDatasetLoader loader = new OfflineSentenceGeneratorDatasetLoader(
                new OfflineDictionaryDatasetLoader(),
                curriculumLoader,
                new Conjugator()
        );
        SentenceGeneratorDataset dataset = loader.loadEnglishDataset();
        Map<String, SentenceTemplate> templatesById = new HashMap<>(dataset.templates().size());
        Map<String, List<SentenceTemplate>> templatesByPoint = new HashMap<>();
        for (SentenceTemplate template : dataset.templates()) {
            templatesById.put(template.id(), template);
            templatesByPoint.computeIfAbsent(template.grammarPointId(), ignored -> new java.util.ArrayList<>())
                    .add(template);
        }

        SentenceGeneratorService service = new SentenceGeneratorService(loader, new FuriganaSegmentBuilder());

        for (String grammarPointId : allEnB1GrammarPoints) {
            assertTrue(service.hasGeneratorSupport(grammarPointId),
                    "Expected generator support for EN B1 point: " + grammarPointId);
            Optional<ProficiencyLevel> minLevel = service.minimumVocabularyLevel(grammarPointId);
            assertTrue(minLevel.isPresent(),
                    "Every EN B1 grammar point must have a satisfiable vocabulary level: " + grammarPointId);
            assertTrue(
                    ProficiencyLevelOrder.isAtOrBelow(minLevel.get(), ProficiencyLevel.CEFR_A2),
                    "Every EN B1 grammar point must be satisfiable at A2 cap or below: " + grammarPointId
                            + " (found " + minLevel.get().code() + ")"
            );

            List<SentenceTemplate> pointTemplates = templatesByPoint.getOrDefault(grammarPointId, List.of());
            assertTrue(pointTemplates.size() >= 5,
                    "Expected at least 5 templates/curated sentences for EN B1 point " + grammarPointId);
            for (SentenceTemplate tpl : pointTemplates) {
                assertNotNull(tpl.translationVi(), "Missing translationVi in " + tpl.id());
                assertNotNull(tpl.translationEn(), "Missing translationEn in " + tpl.id());
                assertFalse(tpl.translationVi().isBlank());
                assertFalse(tpl.translationEn().isBlank());
            }

            for (ProficiencyLevel cap : EN_B1_TEST_LEVELS) {
                for (int i = 0; i < DRAWS_PER_EN_B1_POINT_PER_LEVEL; i++) {
                    long seed = (grammarPointId.hashCode() * 91_193L) + (cap.code().hashCode() * 5_003L) + i;
                    SentenceGeneratorService.GeneratedSentenceView view = service.generateSentence(grammarPointId, cap, seed);

                    assertTrue(view.isSuccess(), "Expected success for " + grammarPointId + " at " + cap.code());
                    assertTrue(view.furiganaSegments().isEmpty());

                    GeneratedSentence sentence = assertInstanceOf(GenerationResult.Success.class, view.result()).sentence();
                    String surface = sentence.surfaceText();
                    assertFalse(surface.isBlank());
                    assertFalse(surface.contains("  "), "Double spaces detected in " + grammarPointId + ": " + surface);
                    assertFalse(surface.contains("{") || surface.contains("}"));
                    assertTrue(Character.isUpperCase(surface.codePointAt(0)),
                            "English sentence must start with a capital letter: " + surface);

                    assertNotNull(sentence.translationVi());
                    assertNotNull(sentence.translationEn());
                    assertFalse(sentence.translationVi().isBlank());
                    assertFalse(sentence.translationEn().isBlank());
                    assertFalse(sentence.translationVi().contains("{") || sentence.translationVi().contains("}"));
                    assertFalse(sentence.translationEn().contains("{") || sentence.translationEn().contains("}"));

                    SentenceTemplate template = templatesById.get(sentence.templateId());
                    assertNotNull(template);
                    assertTrue(ProficiencyLevelOrder.isAtOrBelow(template.minVocabLevel(), cap));

                    boolean isSlotBasedTemplate = !template.declaredSlotNames().isEmpty();
                    if (isSlotBasedTemplate) {
                        for (SentenceToken token : sentence.tokens()) {
                            if (token.isInspectable()) {
                                assertNotNull(token.level());
                                assertTrue(token.level().isCefr());
                                assertTrue(ProficiencyLevelOrder.isAtOrBelow(token.level(), cap));
                            }
                        }
                    }
                }
            }
        }
    }
}
