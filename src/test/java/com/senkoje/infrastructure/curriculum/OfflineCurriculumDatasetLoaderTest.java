package com.senkoje.infrastructure.curriculum;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.domain.model.CurriculumPack;
import com.senkoje.domain.model.GrammarExample;
import com.senkoje.domain.model.GrammarPoint;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.infrastructure.importer.DeckJsonImporter;
import com.senkoje.infrastructure.importer.ImportPreviewReport;
import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * Kiểm thử tính toàn vẹn của kho học liệu ngữ pháp (N5-N1, A1-C2) và các gói bộ thẻ từ vựng ngoại tuyến.
 */
class OfflineCurriculumDatasetLoaderTest {

    private static final List<String> JLPT_LEVELS = List.of("N5", "N4", "N3", "N2", "N1");
    private static final List<String> CEFR_LEVELS = List.of("A1", "A2", "B1", "B2", "C1", "C2");

    @Test
    void japaneseGrammarCoversAllJlptLevelsWithAtLeastTenPointsEach() {
        OfflineCurriculumDatasetLoader loader = new OfflineCurriculumDatasetLoader();
        List<GrammarPoint> points = loader.loadJapaneseGrammarPoints();

        assertTrue(points.size() >= 50, "Expected at least 50 Japanese grammar points");
        Map<String, Long> countsByLevel = points.stream()
                .collect(Collectors.groupingBy(p -> p.level().code(), Collectors.counting()));

        for (String level : JLPT_LEVELS) {
            long count = countsByLevel.getOrDefault(level, 0L);
            assertTrue(count >= 10, "Expected at least 10 JA grammar points for level " + level + " but found " + count);
        }

        for (GrammarPoint point : points) {
            assertEquals(TargetLanguage.JA, point.language());
            assertFalse(point.summaryVi().isBlank());
            assertFalse(point.explanationVi().isBlank());
            assertFalse(point.examples().isEmpty());
            assertNoForbiddenDashes(point);
            for (GrammarExample example : point.examples()) {
                assertFalse(example.reading().isBlank(), "JA example should include Furigana reading: " + point.id());
                assertFalse(example.meaningVi().isBlank());
                assertFalse(example.meaningEn().isBlank());
            }
        }
    }

    @Test
    void englishGrammarCoversAllCefrLevelsWithAtLeastEightPointsEach() {
        OfflineCurriculumDatasetLoader loader = new OfflineCurriculumDatasetLoader();
        List<GrammarPoint> points = loader.loadEnglishGrammarPoints();

        assertTrue(points.size() >= 48, "Expected at least 48 English grammar points");
        Map<String, Long> countsByLevel = points.stream()
                .collect(Collectors.groupingBy(p -> p.level().code(), Collectors.counting()));

        for (String level : CEFR_LEVELS) {
            long count = countsByLevel.getOrDefault(level, 0L);
            assertTrue(count >= 8, "Expected at least 8 EN grammar points for level " + level + " but found " + count);
        }

        for (GrammarPoint point : points) {
            assertEquals(TargetLanguage.EN, point.language());
            assertFalse(point.summaryVi().isBlank());
            assertFalse(point.explanationVi().isBlank());
            assertFalse(point.examples().isEmpty());
            assertNoForbiddenDashes(point);
        }
    }

    @Test
    void allGrammarPointIdsAreGloballyUnique() {
        OfflineCurriculumDatasetLoader loader = new OfflineCurriculumDatasetLoader();
        List<GrammarPoint> all = loader.loadAllGrammarPoints();

        Set<String> uniqueIds = new HashSet<>();
        for (GrammarPoint point : all) {
            assertTrue(uniqueIds.add(point.id()), "Duplicate grammar ID: " + point.id());
        }
    }

    @Test
    void allCuratedVocabularyPacksSpanEveryLevelAndAreCompatibleWithDeckJsonImporter() throws IOException {
        OfflineCurriculumDatasetLoader loader = new OfflineCurriculumDatasetLoader();
        DeckJsonImporter importer = new DeckJsonImporter();

        List<CurriculumPack> packs = loader.loadCurriculumPacks();
        assertEquals(11, packs.size(), "Expected 11 curated packs covering N5-N1 and A1-C2");

        Set<String> jaLevels = new HashSet<>();
        Set<String> enLevels = new HashSet<>();
        Set<String> seenPackIds = new HashSet<>();

        for (CurriculumPack pack : packs) {
            assertTrue(seenPackIds.add(pack.packId()), "Duplicate pack_id: " + pack.packId());
            if (pack.language() == TargetLanguage.JA) {
                jaLevels.add(pack.level().code());
            } else if (pack.language() == TargetLanguage.EN) {
                enLevels.add(pack.level().code());
            }

            String json = loader.readPackJson(pack);
            assertFalse(json.contains("\u2014"), "Em-dash found in pack " + pack.packId());
            assertFalse(json.contains("\u2013"), "En-dash found in pack " + pack.packId());

            ImportPreviewReport report = importer.generatePreviewFromString(json, Set.of());
            assertNotNull(report.candidateDeck(), "Pack must define valid deck metadata: " + pack.packId());
            assertEquals(0, report.malformedCount(), "Pack must have zero invalid cards: " + pack.packId());
            assertEquals(0, report.duplicateCount(), "Pack must have zero duplicate cards: " + pack.packId());
            assertEquals(pack.cardCount(), report.validCount(), "Catalog card_count must match actual valid cards: " + pack.packId());
            assertTrue(report.validCount() >= 10, "Pack should contain at least 10 curated cards: " + pack.packId());

            report.items().forEach(item -> {
                assertNotNull(item.card());
                assertFalse(item.card().meaning().isBlank(), "Card meaning must not be blank in " + pack.packId());
                assertFalse(item.card().examples().isEmpty(), "Card should include an example in " + pack.packId());
            });
        }

        assertEquals(Set.copyOf(JLPT_LEVELS), jaLevels, "JA packs must cover all JLPT N5-N1 levels");
        assertEquals(Set.copyOf(CEFR_LEVELS), enLevels, "EN packs must cover all CEFR A1-C2 levels");
    }

    private static void assertNoForbiddenDashes(GrammarPoint point) {
        String combined = point.title() + point.pattern() + point.summaryVi() + point.summaryEn()
                + point.explanationVi() + point.explanationEn() + point.usageNotesVi() + point.usageNotesEn();
        assertFalse(combined.contains("\u2014"), "Em-dash found in grammar point " + point.id());
        assertFalse(combined.contains("\u2013"), "En-dash found in grammar point " + point.id());
    }
}
