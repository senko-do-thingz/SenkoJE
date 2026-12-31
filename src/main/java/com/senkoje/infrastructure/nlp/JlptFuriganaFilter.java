package com.senkoje.infrastructure.nlp;

import com.senkoje.domain.generator.ProficiencyLevelOrder;
import com.senkoje.domain.model.ProficiencyLevel;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * Bộ lọc Furigana theo cấp độ JLPT của chữ Hán (Kanji) hoàn toàn ngoại tuyến.
 * Ẩn nhãn đọc Furigana cho các cụm chữ Hán mà mọi ký tự Kanji đều nằm từ cấp độ ngưỡng trở xuống
 * (ví dụ: ẩn Kanji N5 trở xuống nhưng giữ nguyên Furigana cho chữ N4-N1 và chữ không rõ cấp độ).
 */
public final class JlptFuriganaFilter {

    private static final char KANJI_ITERATION_MARK = '\u3005';

    private JlptFuriganaFilter() {
    }

    /**
     * Chuyển đổi mã số JLPT nguyên trong bộ Jouyou Kanji (5 = N5 dễ nhất đến 1 = N1 khó nhất)
     * sang đối tượng {@link ProficiencyLevel} tương ứng.
     *
     * @param jlptNumber số cấp độ JLPT (1..5 hoặc null)
     * @return trình độ JLPT tương ứng, hoặc rỗng nếu không hợp lệ
     */
    public static Optional<ProficiencyLevel> toJlptProficiencyLevel(Integer jlptNumber) {
        if (jlptNumber == null) {
            return Optional.empty();
        }
        return switch (jlptNumber) {
            case 5 -> Optional.of(ProficiencyLevel.JLPT_N5);
            case 4 -> Optional.of(ProficiencyLevel.JLPT_N4);
            case 3 -> Optional.of(ProficiencyLevel.JLPT_N3);
            case 2 -> Optional.of(ProficiencyLevel.JLPT_N2);
            case 1 -> Optional.of(ProficiencyLevel.JLPT_N1);
            default -> Optional.empty();
        };
    }

    /**
     * Lọc danh sách phân đoạn Furigana theo ngưỡng cấp độ JLPT cần ẩn cách đọc.
     * Giữ nguyên mặt chữ, metadata token, trạng thái chỉnh sửa thủ công và toàn bộ cấu trúc phân đoạn.
     *
     * @param segments danh sách phân đoạn Furigana gốc
     * @param hideAtOrBelowLevel ngưỡng JLPT cần ẩn Furigana (null hoặc không thuộc thang JLPT sẽ giữ nguyên)
     * @param kanjiJlptLookup hàm tra cứu cấp độ JLPT dạng số nguyên (5..1) cho từng ký tự Kanji
     * @return danh sách bất biến các phân đoạn Furigana sau khi áp dụng bộ lọc
     */
    public static List<FuriganaSegment> filterSegments(
            List<FuriganaSegment> segments,
            ProficiencyLevel hideAtOrBelowLevel,
            Function<String, Optional<Integer>> kanjiJlptLookup
    ) {
        if (segments == null || segments.isEmpty()) {
            return List.of();
        }
        if (hideAtOrBelowLevel == null || !hideAtOrBelowLevel.isJlpt() || kanjiJlptLookup == null) {
            return List.copyOf(segments);
        }

        List<FuriganaSegment> filtered = new ArrayList<>(segments.size());
        for (FuriganaSegment segment : segments) {
            filtered.add(filterSegment(segment, hideAtOrBelowLevel, kanjiJlptLookup));
        }
        return List.copyOf(filtered);
    }

    private static FuriganaSegment filterSegment(
            FuriganaSegment segment,
            ProficiencyLevel hideAtOrBelowLevel,
            Function<String, Optional<Integer>> kanjiJlptLookup
    ) {
        if (segment == null || segment.parts().isEmpty()) {
            return segment;
        }
        List<FuriganaPart> originalParts = segment.parts();
        List<FuriganaPart> updatedParts = new ArrayList<>(originalParts.size());
        boolean changed = false;

        for (FuriganaPart part : originalParts) {
            if (!part.hasReading()) {
                updatedParts.add(part);
                continue;
            }
            if (shouldHideReading(part.text(), hideAtOrBelowLevel, kanjiJlptLookup)) {
                updatedParts.add(new FuriganaPart(part.text(), null));
                changed = true;
            } else {
                updatedParts.add(part);
            }
        }

        if (!changed) {
            return segment;
        }
        return new FuriganaSegment(
                segment.token(),
                segment.surface(),
                segment.effectiveReading(),
                updatedParts,
                segment.customEdited()
        );
    }

    private static boolean shouldHideReading(
            String text,
            ProficiencyLevel hideAtOrBelowLevel,
            Function<String, Optional<Integer>> kanjiJlptLookup
    ) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        boolean foundKanji = false;
        ProficiencyLevel previousKanjiLevel = null;

        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (!KanaConverter.isKanji(ch)) {
                continue;
            }
            foundKanji = true;
            ProficiencyLevel kanjiLevel;
            if (ch == KANJI_ITERATION_MARK) {
                // Dấu lặp chữ Hán 々 kế thừa cấp độ JLPT của chữ Hán ngay trước nó
                if (previousKanjiLevel == null) {
                    return false;
                }
                kanjiLevel = previousKanjiLevel;
            } else {
                Optional<Integer> rawLevel = kanjiJlptLookup.apply(String.valueOf(ch));
                Optional<ProficiencyLevel> resolved = rawLevel == null
                        ? Optional.empty()
                        : rawLevel.flatMap(JlptFuriganaFilter::toJlptProficiencyLevel);
                if (resolved.isEmpty()) {
                    return false;
                }
                kanjiLevel = resolved.get();
                previousKanjiLevel = kanjiLevel;
            }

            if (!ProficiencyLevelOrder.isAtOrBelow(kanjiLevel, hideAtOrBelowLevel)) {
                return false;
            }
        }
        return foundKanji;
    }
}
