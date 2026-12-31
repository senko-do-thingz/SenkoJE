package com.senkoje.infrastructure.nlp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.domain.model.ProficiencyLevel;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * Kiểm thử đơn vị cho bộ lọc Furigana theo cấp độ JLPT {@link JlptFuriganaFilter}:
 * ánh xạ cấp độ 5..1 sang N5..N1, ẩn/hiện theo ngưỡng, từ ghép đa cấp độ,
 * chữ không rõ cấp độ, dấu lặp chữ Hán 々, phân đoạn thuần Kana và bảo toàn metadata token.
 */
class JlptFuriganaFilterTest {

    private final FuriganaSegmentBuilder builder = new FuriganaSegmentBuilder();

    private static final Map<String, Integer> SAMPLE_JLPT_MAP = Map.ofEntries(
            Map.entry("食", 5),
            Map.entry("水", 5),
            Map.entry("本", 5),
            Map.entry("人", 5),
            Map.entry("日", 5),
            Map.entry("勉", 4),
            Map.entry("強", 4),
            Map.entry("私", 4),
            Map.entry("経", 3),
            Map.entry("験", 3),
            Map.entry("記", 3),
            Map.entry("歴", 2),
            Map.entry("史", 2),
            Map.entry("刀", 1)
    );

    private static final Function<String, Optional<Integer>> SAMPLE_LOOKUP =
            kanji -> Optional.ofNullable(SAMPLE_JLPT_MAP.get(kanji));

    @Test
    void toJlptProficiencyLevelMapsIntegersFiveThroughOneAndRejectsInvalidValues() {
        assertEquals(Optional.of(ProficiencyLevel.JLPT_N5), JlptFuriganaFilter.toJlptProficiencyLevel(5));
        assertEquals(Optional.of(ProficiencyLevel.JLPT_N4), JlptFuriganaFilter.toJlptProficiencyLevel(4));
        assertEquals(Optional.of(ProficiencyLevel.JLPT_N3), JlptFuriganaFilter.toJlptProficiencyLevel(3));
        assertEquals(Optional.of(ProficiencyLevel.JLPT_N2), JlptFuriganaFilter.toJlptProficiencyLevel(2));
        assertEquals(Optional.of(ProficiencyLevel.JLPT_N1), JlptFuriganaFilter.toJlptProficiencyLevel(1));
        assertEquals(Optional.empty(), JlptFuriganaFilter.toJlptProficiencyLevel(null));
        assertEquals(Optional.empty(), JlptFuriganaFilter.toJlptProficiencyLevel(0));
        assertEquals(Optional.empty(), JlptFuriganaFilter.toJlptProficiencyLevel(6));
    }

    @Test
    void nullNonJlptOrNullLookupReturnsSegmentsUnchanged() {
        List<FuriganaSegment> original = List.of(
                builder.buildSegment("食べる", "たべる"),
                builder.buildSegment("歴史", "れきし")
        );

        assertEquals(List.of(), JlptFuriganaFilter.filterSegments(null, ProficiencyLevel.JLPT_N5, SAMPLE_LOOKUP));
        assertEquals(List.of(), JlptFuriganaFilter.filterSegments(List.of(), ProficiencyLevel.JLPT_N5, SAMPLE_LOOKUP));
        assertEquals(original, JlptFuriganaFilter.filterSegments(original, null, SAMPLE_LOOKUP));
        assertEquals(original, JlptFuriganaFilter.filterSegments(original, ProficiencyLevel.CEFR_A1, SAMPLE_LOOKUP));
        assertEquals(original, JlptFuriganaFilter.filterSegments(original, ProficiencyLevel.JLPT_N5, null));
    }

    @Test
    void hidesN5KanjiAtN5ThresholdWhileKeepingN4AndHigherReadings() {
        List<FuriganaSegment> segments = List.of(
                builder.buildSegment("食べる", "たべる"),
                builder.buildSegment("勉強", "べんきょう"),
                builder.buildSegment("経験", "けいけん"),
                builder.buildSegment("歴史", "れきし")
        );

        List<FuriganaSegment> filteredN5 = JlptFuriganaFilter.filterSegments(
                segments, ProficiencyLevel.JLPT_N5, SAMPLE_LOOKUP);

        assertFalse(filteredN5.get(0).hasFurigana(), "N5 Kanji 食 must hide reading at N5 threshold");
        assertTrue(filteredN5.get(1).hasFurigana(), "N4 compound 勉強 must keep reading at N5 threshold");
        assertTrue(filteredN5.get(2).hasFurigana(), "N3 compound 経験 must keep reading at N5 threshold");
        assertTrue(filteredN5.get(3).hasFurigana(), "N2 compound 歴史 must keep reading at N5 threshold");

        // Tại ngưỡng N4: ẩn cả N5 lẫn N4 nhưng vẫn giữ nguyên N3 trở lên
        List<FuriganaSegment> filteredN4 = JlptFuriganaFilter.filterSegments(
                segments, ProficiencyLevel.JLPT_N4, SAMPLE_LOOKUP);

        assertFalse(filteredN4.get(0).hasFurigana(), "N5 Kanji 食 must hide reading at N4 threshold");
        assertFalse(filteredN4.get(1).hasFurigana(), "N4 compound 勉強 must hide reading at N4 threshold");
        assertTrue(filteredN4.get(2).hasFurigana(), "N3 compound 経験 must keep reading at N4 threshold");
        assertTrue(filteredN4.get(3).hasFurigana(), "N2 compound 歴史 must keep reading at N4 threshold");
    }

    @Test
    void mixedLevelCompoundRequiresAllKanjiAtOrBelowThresholdAndUnknownKanjiKeepsReading() {
        // 日 (N5) + 記 (N3) trong cùng một phần FuriganaPart
        FuriganaSegment mixed = builder.buildSegment("日記", "にっき");
        // 分 không có trong bản đồ -> cấp độ không xác định -> luôn giữ nguyên Furigana kể cả ở N1
        FuriganaSegment unknown = builder.buildSegment("自分", "じぶん");

        List<FuriganaSegment> atN5 = JlptFuriganaFilter.filterSegments(
                List.of(mixed, unknown), ProficiencyLevel.JLPT_N5, SAMPLE_LOOKUP);
        assertTrue(atN5.get(0).hasFurigana(), "Mixed N5+N3 compound must keep reading at N5");
        assertTrue(atN5.get(1).hasFurigana(), "Compound with unknown Kanji must keep reading at N5");

        List<FuriganaSegment> atN3 = JlptFuriganaFilter.filterSegments(
                List.of(mixed, unknown), ProficiencyLevel.JLPT_N3, SAMPLE_LOOKUP);
        assertFalse(atN3.get(0).hasFurigana(), "Mixed N5+N3 compound must hide reading at N3");
        assertTrue(atN3.get(1).hasFurigana(), "Compound with unknown Kanji must keep reading at N3");

        List<FuriganaSegment> atN1 = JlptFuriganaFilter.filterSegments(
                List.of(unknown), ProficiencyLevel.JLPT_N1, SAMPLE_LOOKUP);
        assertTrue(atN1.get(0).hasFurigana(), "Unknown JLPT Kanji must keep reading even at N1");
    }

    @Test
    void handlesKanjiIterationMarkByInheritingPreviousKanjiLevel() {
        // 人々: 人 là N5 -> 々 kế thừa N5 -> ẩn ở N5
        FuriganaSegment hitobito = builder.buildSegment("人々", "ひとびと");
        // 経々: 経 là N3 -> 々 kế thừa N3 -> giữ ở N4, ẩn ở N3
        FuriganaSegment n3Repeat = builder.buildSegment("経々", "けいけい");
        // 々 đứng đầu không có chữ Hán trước -> không xác định -> luôn giữ
        FuriganaSegment orphanMark = new FuriganaSegment(
                null, "々", "のま", List.of(new FuriganaPart("々", "のま")), false);

        List<FuriganaSegment> atN5 = JlptFuriganaFilter.filterSegments(
                List.of(hitobito, n3Repeat, orphanMark), ProficiencyLevel.JLPT_N5, SAMPLE_LOOKUP);
        assertFalse(atN5.get(0).hasFurigana(), "人々 must hide reading at N5");
        assertTrue(atN5.get(1).hasFurigana(), "N3 iteration compound must keep reading at N5");
        assertTrue(atN5.get(2).hasFurigana(), "Leading 々 without preceding Kanji must keep reading");

        List<FuriganaSegment> atN3 = JlptFuriganaFilter.filterSegments(
                List.of(n3Repeat, orphanMark), ProficiencyLevel.JLPT_N3, SAMPLE_LOOKUP);
        assertFalse(atN3.get(0).hasFurigana(), "N3 iteration compound must hide reading at N3");
        assertTrue(atN3.get(1).hasFurigana(), "Leading 々 must still keep reading at N3");
    }

    @Test
    void preservesInspectabilityTokenMetadataCustomEditedFlagKanaPartsAndSurfaceRoundTrip() {
        JapaneseToken syntheticToken = new JapaneseToken(
                "食べたい",
                "食べる",
                "タベタイ",
                "たべたい",
                "verb",
                "generator",
                "",
                0,
                4,
                true
        );
        FuriganaSegment inspectableEdited = builder.withCustomReading(
                builder.buildSegment(syntheticToken), "たべたい");
        FuriganaSegment kanaOnly = builder.buildSegment("ください。", "ください。");

        List<FuriganaSegment> filtered = JlptFuriganaFilter.filterSegments(
                List.of(inspectableEdited, kanaOnly),
                ProficiencyLevel.JLPT_N5,
                SAMPLE_LOOKUP
        );

        FuriganaSegment first = filtered.get(0);
        assertTrue(first.isInspectable());
        assertSame(syntheticToken, first.token());
        assertEquals("食べたい", first.surface());
        assertEquals("たべたい", first.effectiveReading());
        assertTrue(first.customEdited());
        assertFalse(first.hasFurigana());
        String reconstructed = first.parts().stream()
                .map(FuriganaPart::text)
                .collect(Collectors.joining());
        assertEquals("食べたい", reconstructed);

        FuriganaSegment second = filtered.get(1);
        assertFalse(second.isInspectable());
        assertFalse(second.hasFurigana());
        assertEquals("ください。", second.surface());
    }
}
