package com.senkoje.infrastructure.curriculum;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.domain.model.CurriculumPack;
import com.senkoje.domain.model.GrammarExample;
import com.senkoje.domain.model.GrammarPoint;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.infrastructure.importer.DeckJsonImporter;
import com.senkoje.infrastructure.importer.ImportPreviewReport;
import java.io.IOException;
import java.util.HashSet;
import java.util.LinkedHashMap;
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
    private static final List<String> LEGACY_JA_IDS = List.of(
            "ja_n5_wa_desu", "ja_n5_no_possession", "ja_n5_masu_form", "ja_n5_wo_object", "ja_n5_ni_de_location",
            "ja_n5_te_kudasai", "ja_n5_te_imasu", "ja_n5_tai_desu", "ja_n5_naide_kudasai", "ja_n5_kara_reason",
            "ja_n4_ta_koto_ga_aru", "ja_n4_tari_tari_suru", "ja_n4_koto_ga_dekiru", "ja_n4_nakereba_naranai",
            "ja_n4_hou_ga_ii", "ja_n4_to_omou", "ja_n4_node_reason", "ja_n4_te_miru", "ja_n4_nagara",
            "ja_n4_you_ni_naru",
            "ja_n3_tame_ni", "ja_n3_wake_dewa_nai", "ja_n3_koto_ni_suru", "ja_n3_koto_ni_naru", "ja_n3_ba_hodo",
            "ja_n3_okage_de", "ja_n3_sei_de", "ja_n3_toori_ni", "ja_n3_ni_taishite", "ja_n3_you_to_suru",
            "ja_n2_ni_shite_wa", "ja_n2_koto_wa_nai", "ja_n2_ni_tsurete", "ja_n2_ni_kagiru", "ja_n2_mono_da",
            "ja_n2_zaru_wo_enai", "ja_n2_koto_kara", "ja_n2_ni_motozuite", "ja_n2_kara_to_itte", "ja_n2_ue_de",
            "ja_n1_ni_itatte_wa", "ja_n1_wo_kagiri_ni", "ja_n1_ni_hoka_naranai", "ja_n1_wo_yo_gi_naku_sareru",
            "ja_n1_to_itte_mo_kagon_dewa_nai", "ja_n1_nara_dewa", "ja_n1_to_aimatte", "ja_n1_koto_naku",
            "ja_n1_ni_taeru", "ja_n1_wo_kawakiri_ni"
    );
    private static final List<String> LEGACY_EN_IDS = List.of(
            "en_a1_present_simple", "en_a1_verb_to_be", "en_a1_present_continuous", "en_a1_articles_a_an_the",
            "en_a1_there_is_are", "en_a1_can_ability", "en_a1_prepositions_in_on_at", "en_a1_wh_questions",
            "en_a2_past_simple", "en_a2_comparatives_superlatives", "en_a2_be_going_to",
            "en_a2_present_perfect_intro", "en_a2_past_continuous", "en_a2_countable_quantifiers",
            "en_a2_modals_obligation", "en_a2_first_conditional",
            "en_b1_present_perfect_continuous", "en_b1_second_conditional", "en_b1_passive_voice",
            "en_b1_defining_relative_clauses", "en_b1_used_to", "en_b1_reported_speech",
            "en_b1_gerund_vs_infinitive", "en_b1_past_perfect",
            "en_b2_third_conditional", "en_b2_mixed_conditionals", "en_b2_modals_of_deduction",
            "en_b2_wish_if_only", "en_b2_non_defining_relative", "en_b2_participle_clauses",
            "en_b2_concession_contrast", "en_b2_causative_have_get",
            "en_c1_negative_inversion", "en_c1_cleft_sentences", "en_c1_subjunctive_mood",
            "en_c1_inverted_conditionals", "en_c1_future_perfect_continuous", "en_c1_complex_passive_reporting",
            "en_c1_ellipsis_substitution", "en_c1_participle_preposition_fronting",
            "en_c2_fronting_and_locative_inversion", "en_c2_concessive_as_though", "en_c2_absolutes_nominative",
            "en_c2_were_it_not_for", "en_c2_hedging_and_distancing", "en_c2_correlative_no_sooner_scarcely",
            "en_c2_be_it_whether", "en_c2_it_is_high_time"
    );
    private static final Pattern GRAMMAR_ID_PATTERN = Pattern.compile("^(ja|en)_(n[1-5]|[abc][1-2])_[a-z0-9_]+$");
    private static final Pattern FORBIDDEN_EMOJI_PATTERN = Pattern.compile("[\\uD83C-\\uD83E][\\uDC00-\\uDFFF]|[\\u2600-\\u27BF]");

    @Test
    void japaneseGrammarCoversAllJlptLevelsWithWaveN5N4N3N2CountsAndExamples() {
        OfflineCurriculumDatasetLoader loader = new OfflineCurriculumDatasetLoader();
        List<GrammarPoint> points = loader.loadJapaneseGrammarPoints();

        assertTrue(points.size() >= 340, "Expected at least 340 Japanese grammar points but found " + points.size());
        Set<String> loadedIds = points.stream().map(GrammarPoint::id).collect(Collectors.toSet());
        assertTrue(
                loadedIds.containsAll(LEGACY_JA_IDS),
                "All 50 legacy JA grammar point IDs must remain preserved"
        );
        assertCanonicalLevelOrder(points, JLPT_LEVELS);
        Map<String, Long> countsByLevel = points.stream()
                .collect(Collectors.groupingBy(p -> p.level().code(), Collectors.counting()));

        assertTrue(countsByLevel.getOrDefault("N5", 0L) >= 55L,
                "Expected at least 55 JA N5 grammar points but found " + countsByLevel.getOrDefault("N5", 0L));
        assertTrue(countsByLevel.getOrDefault("N4", 0L) >= 75L,
                "Expected at least 75 JA N4 grammar points but found " + countsByLevel.getOrDefault("N4", 0L));
        assertTrue(countsByLevel.getOrDefault("N3", 0L) >= 100L,
                "Expected at least 100 JA N3 grammar points but found " + countsByLevel.getOrDefault("N3", 0L));
        assertTrue(countsByLevel.getOrDefault("N2", 0L) >= 100L,
                "Expected at least 100 JA N2 grammar points but found " + countsByLevel.getOrDefault("N2", 0L));
        for (String level : JLPT_LEVELS) {
            long count = countsByLevel.getOrDefault(level, 0L);
            assertTrue(count >= 10L, "Expected at least 10 JA grammar points for level " + level + " but found " + count);
        }

        for (GrammarPoint point : points) {
            assertEquals(TargetLanguage.JA, point.language());
            assertCommonGrammarPointInvariants(point);
            if (ProficiencyLevel.JLPT_N5.equals(point.level())
                    || ProficiencyLevel.JLPT_N4.equals(point.level())
                    || ProficiencyLevel.JLPT_N3.equals(point.level())
                    || ProficiencyLevel.JLPT_N2.equals(point.level())) {
                assertTrue(
                        point.examples().size() >= 3,
                        "Expected at least 3 bilingual examples for " + point.level().code()
                                + " grammar point " + point.id() + " but found " + point.examples().size()
                );
            }
            for (GrammarExample example : point.examples()) {
                assertFalse(example.reading().isBlank(), "JA example should include Furigana reading: " + point.id());
            }
        }
    }

    @Test
    void englishGrammarCoversAllCefrLevelsWithWaveA1A2B1B2CountsAndExamples() {
        OfflineCurriculumDatasetLoader loader = new OfflineCurriculumDatasetLoader();
        List<GrammarPoint> points = loader.loadEnglishGrammarPoints();

        assertTrue(points.size() >= 134, "Expected at least 134 English grammar points but found " + points.size());
        Set<String> loadedIds = points.stream().map(GrammarPoint::id).collect(Collectors.toSet());
        assertTrue(
                loadedIds.containsAll(LEGACY_EN_IDS),
                "All 48 legacy EN grammar point IDs must remain preserved"
        );
        assertCanonicalLevelOrder(points, CEFR_LEVELS);
        Map<String, Long> countsByLevel = points.stream()
                .collect(Collectors.groupingBy(p -> p.level().code(), Collectors.counting()));

        assertTrue(countsByLevel.getOrDefault("A1", 0L) >= 24L,
                "Expected at least 24 EN A1 grammar points but found " + countsByLevel.getOrDefault("A1", 0L));
        assertTrue(countsByLevel.getOrDefault("A2", 0L) >= 30L,
                "Expected at least 30 EN A2 grammar points but found " + countsByLevel.getOrDefault("A2", 0L));
        assertTrue(countsByLevel.getOrDefault("B1", 0L) >= 32L,
                "Expected at least 32 EN B1 grammar points but found " + countsByLevel.getOrDefault("B1", 0L));
        assertTrue(countsByLevel.getOrDefault("B2", 0L) >= 32L,
                "Expected at least 32 EN B2 grammar points but found " + countsByLevel.getOrDefault("B2", 0L));
        for (String level : CEFR_LEVELS) {
            long count = countsByLevel.getOrDefault(level, 0L);
            assertTrue(count >= 8L, "Expected at least 8 EN grammar points for level " + level + " but found " + count);
        }

        for (GrammarPoint point : points) {
            assertEquals(TargetLanguage.EN, point.language());
            assertCommonGrammarPointInvariants(point);
            if (ProficiencyLevel.CEFR_A1.equals(point.level())
                    || ProficiencyLevel.CEFR_A2.equals(point.level())
                    || ProficiencyLevel.CEFR_B1.equals(point.level())
                    || ProficiencyLevel.CEFR_B2.equals(point.level())) {
                assertTrue(
                        point.examples().size() >= 3,
                        "Expected at least 3 bilingual examples for " + point.level().code()
                                + " grammar point " + point.id() + " but found " + point.examples().size()
                );
            }
        }
    }

    @Test
    void allGrammarPointIdsAreGloballyUnique() {
        OfflineCurriculumDatasetLoader loader = new OfflineCurriculumDatasetLoader();
        List<GrammarPoint> all = loader.loadAllGrammarPoints();

        assertTrue(all.size() >= 474, "Expected at least 474 combined grammar points but found " + all.size());
        Set<String> uniqueIds = new HashSet<>();
        for (GrammarPoint point : all) {
            assertTrue(uniqueIds.add(point.id()), "Duplicate grammar ID: " + point.id());
        }
    }

    @Test
    void rejectsResourceWhoseTopLevelDoesNotMatchExpectedLevel() {
        // Nạp tệp N4 dưới khóa kỳ vọng N5 phải ném IllegalStateException
        Map<ProficiencyLevel, String> mismatchedJaResources = new LinkedHashMap<>();
        mismatchedJaResources.put(ProficiencyLevel.JLPT_N5, "/curriculum/grammar/ja_n4.json");
        OfflineCurriculumDatasetLoader loader = new OfflineCurriculumDatasetLoader(
                mismatchedJaResources,
                OfflineCurriculumDatasetLoader.DEFAULT_EN_GRAMMAR_RESOURCES,
                OfflineCurriculumDatasetLoader.DEFAULT_PACK_CATALOG_RESOURCE
        );

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                loader::loadJapaneseGrammarPoints
        );
        assertTrue(exception.getMessage().contains("level mismatch"), "Unexpected error message: " + exception.getMessage());
    }

    @Test
    void rejectsGrammarPointWhoseLevelDoesNotMatchExpectedFileLevel() {
        // Tệp có metadata cấp gốc là N5 nhưng chứa một điểm ngữ pháp N4 đặt nhầm chỗ phải bị từ chối
        Map<ProficiencyLevel, String> misplacedPointResources = new LinkedHashMap<>();
        misplacedPointResources.put(
                ProficiencyLevel.JLPT_N5,
                "/curriculum/grammar/test_ja_n5_misplaced_n4_point.json"
        );
        OfflineCurriculumDatasetLoader loader = new OfflineCurriculumDatasetLoader(
                misplacedPointResources,
                OfflineCurriculumDatasetLoader.DEFAULT_EN_GRAMMAR_RESOURCES,
                OfflineCurriculumDatasetLoader.DEFAULT_PACK_CATALOG_RESOURCE
        );

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                loader::loadJapaneseGrammarPoints
        );
        assertTrue(
                exception.getMessage().contains("ja_n4_misplaced_sample"),
                "Error message should identify misplaced point ID: " + exception.getMessage()
        );
    }

    @Test
    void rejectsDuplicateGrammarPointIdsAcrossPerLevelFiles() {
        // Hai tệp trình độ khác nhau nhưng chứa trùng mã định danh điểm ngữ pháp phải bị từ chối
        Map<ProficiencyLevel, String> duplicateAcrossFiles = new LinkedHashMap<>();
        duplicateAcrossFiles.put(ProficiencyLevel.JLPT_N5, "/curriculum/grammar/ja_n5.json");
        duplicateAcrossFiles.put(ProficiencyLevel.JLPT_N4, "/curriculum/grammar/test_ja_n4_duplicate_id.json");
        OfflineCurriculumDatasetLoader loader = new OfflineCurriculumDatasetLoader(
                duplicateAcrossFiles,
                OfflineCurriculumDatasetLoader.DEFAULT_EN_GRAMMAR_RESOURCES,
                OfflineCurriculumDatasetLoader.DEFAULT_PACK_CATALOG_RESOURCE
        );

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                loader::loadJapaneseGrammarPoints
        );
        assertTrue(
                exception.getMessage().contains("ja_n5_wa_desu"),
                "Error message should identify duplicate point ID: " + exception.getMessage()
        );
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

    // Kiểm tra thứ tự trình độ chuẩn không bao giờ giảm ngược trong danh sách điểm ngữ pháp đã nạp
    private static void assertCanonicalLevelOrder(List<GrammarPoint> points, List<String> canonicalLevels) {
        int lastRank = -1;
        for (GrammarPoint point : points) {
            int currentRank = canonicalLevels.indexOf(point.level().code());
            assertTrue(currentRank >= 0, "Unexpected proficiency level " + point.level().code() + " in " + point.id());
            assertTrue(
                    currentRank >= lastRank,
                    "Grammar points are out of canonical level order at " + point.id()
                            + " (level " + point.level().code() + ")"
            );
            lastRank = currentRank;
        }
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
