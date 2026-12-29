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
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * Kiểm thử tính toàn vẹn của kho học liệu ngữ pháp (N5-N1, A1-C2) và các gói bộ thẻ từ vựng ngoại tuyến.
 */
class OfflineCurriculumDatasetLoaderTest {

    private static final List<String> JLPT_LEVELS = List.of("N5", "N4", "N3", "N2", "N1");
    private static final List<String> CEFR_LEVELS = List.of("A1", "A2", "B1", "B2", "C1", "C2");
    private static final Pattern GRAMMAR_ID_PATTERN = Pattern.compile("^(ja|en)_(n[1-5]|[abc][1-2])_[a-z0-9_]+$");
    private static final Pattern FORBIDDEN_EMOJI_PATTERN = Pattern.compile("[\\uD83C-\\uD83E][\\uDC00-\\uDFFF]|[\\u2600-\\u27BF]");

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
            assertCommonGrammarPointInvariants(point);
            for (GrammarExample example : point.examples()) {
                assertFalse(example.reading().isBlank(), "JA example should include Furigana reading: " + point.id());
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
            assertCommonGrammarPointInvariants(point);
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

    // Kiểm tra các bất biến bắt buộc cho cả điểm ngữ pháp tiếng Nhật và tiếng Anh
    private static void assertCommonGrammarPointInvariants(GrammarPoint point) {
        assertValidGrammarPointId(point);
        assertFalse(point.summaryVi().isBlank(), "Blank summaryVi in grammar point " + point.id());
        assertFalse(point.summaryEn().isBlank(), "Blank summaryEn in grammar point " + point.id());
        assertFalse(point.explanationVi().isBlank(), "Blank explanationVi in grammar point " + point.id());
        assertFalse(point.explanationEn().isBlank(), "Blank explanationEn in grammar point " + point.id());
        assertFalse(point.examples().isEmpty(), "Missing examples in grammar point " + point.id());

        for (GrammarExample example : point.examples()) {
            assertFalse(example.sentence().isBlank(), "Blank example sentence in grammar point " + point.id());
            assertFalse(example.meaningVi().isBlank(), "Blank example meaningVi in grammar point " + point.id());
            assertFalse(example.meaningEn().isBlank(), "Blank example meaningEn in grammar point " + point.id());
        }

        assertNoForbiddenDashes(point);
        assertNoForbiddenEmojis(point);
    }

    // Xác minh mã điểm ngữ pháp tuân thủ chuẩn snake_case và khớp tiền tố ngôn ngữ, trình độ
    private static void assertValidGrammarPointId(GrammarPoint point) {
        assertTrue(GRAMMAR_ID_PATTERN.matcher(point.id()).matches(),
                "Grammar ID does not match required pattern: " + point.id());
        String expectedPrefix = point.language().name().toLowerCase(Locale.ROOT)
                + "_" + point.level().code().toLowerCase(Locale.ROOT) + "_";
        assertTrue(point.id().startsWith(expectedPrefix),
                "Grammar ID " + point.id() + " must start with " + expectedPrefix);
    }

    // Quét toàn bộ trường của GrammarPoint và GrammarExample để chặn dấu gạch dài hoặc gạch nối ngắn
    private static void assertNoForbiddenDashes(GrammarPoint point) {
        String combined = collectAllGrammarText(point);
        assertFalse(combined.contains("\u2014"), "Em-dash found in grammar point " + point.id());
        assertFalse(combined.contains("\u2013"), "En-dash found in grammar point " + point.id());
    }

    // Quét toàn bộ trường của GrammarPoint và GrammarExample để chặn biểu tượng cảm xúc và ký hiệu trang trí
    private static void assertNoForbiddenEmojis(GrammarPoint point) {
        String combined = collectAllGrammarText(point);
        assertFalse(FORBIDDEN_EMOJI_PATTERN.matcher(combined).find(),
                "Forbidden emoji or decorative symbol found in grammar point " + point.id());
    }

    // Gom toàn bộ văn bản từ mọi trường của điểm ngữ pháp và các câu ví dụ để kiểm tra định dạng
    private static String collectAllGrammarText(GrammarPoint point) {
        StringBuilder builder = new StringBuilder();
        builder.append(point.id()).append('\n')
                .append(point.title()).append('\n')
                .append(point.pattern()).append('\n')
                .append(point.summaryVi()).append('\n')
                .append(point.summaryEn()).append('\n')
                .append(point.explanationVi()).append('\n')
                .append(point.explanationEn()).append('\n')
                .append(point.usageNotesVi()).append('\n')
                .append(point.usageNotesEn()).append('\n');
        for (GrammarExample example : point.examples()) {
            builder.append(example.sentence()).append('\n')
                    .append(example.reading()).append('\n')
                    .append(example.meaningVi()).append('\n')
                    .append(example.meaningEn()).append('\n');
        }
        return builder.toString();
    }
}
