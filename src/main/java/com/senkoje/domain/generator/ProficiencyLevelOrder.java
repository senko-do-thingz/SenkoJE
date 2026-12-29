package com.senkoje.domain.generator;

import com.senkoje.domain.model.ProficiencyLevel;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Tiện ích xác định thứ tự tăng dần nghiêm ngặt giữa các cấp độ trình độ trong cùng một thang đo:
 * JLPT (N5 < N4 < N3 < N2 < N1) và CEFR (A1 < A2 < B1 < B2 < C1 < C2), tuyệt đối không trộn hai thang đo.
 */
public final class ProficiencyLevelOrder {

    private static final List<ProficiencyLevel> JLPT_ORDERED = List.of(
            ProficiencyLevel.JLPT_N5,
            ProficiencyLevel.JLPT_N4,
            ProficiencyLevel.JLPT_N3,
            ProficiencyLevel.JLPT_N2,
            ProficiencyLevel.JLPT_N1
    );

    private static final List<ProficiencyLevel> CEFR_ORDERED = List.of(
            ProficiencyLevel.CEFR_A1,
            ProficiencyLevel.CEFR_A2,
            ProficiencyLevel.CEFR_B1,
            ProficiencyLevel.CEFR_B2,
            ProficiencyLevel.CEFR_C1,
            ProficiencyLevel.CEFR_C2
    );

    private static final Map<String, Integer> JLPT_RANKS = Map.of(
            "N5", 1,
            "N4", 2,
            "N3", 3,
            "N2", 4,
            "N1", 5
    );

    private static final Map<String, Integer> CEFR_RANKS = Map.of(
            "A1", 1,
            "A2", 2,
            "B1", 3,
            "B2", 4,
            "C1", 5,
            "C2", 6
    );

    private ProficiencyLevelOrder() {
    }

    /**
     * Kiểm tra hai trình độ có thuộc cùng một thang đo chuẩn (cùng JLPT hoặc cùng CEFR) hay không.
     *
     * @param first trình độ thứ nhất
     * @param second trình độ thứ hai
     * @return true nếu cả hai thuộc cùng một thang đo chuẩn
     */
    public static boolean isSameScale(ProficiencyLevel first, ProficiencyLevel second) {
        Objects.requireNonNull(first, "first must not be null");
        Objects.requireNonNull(second, "second must not be null");
        return (first.isJlpt() && second.isJlpt()) || (first.isCefr() && second.isCefr());
    }

    /**
     * Kiểm tra trình độ ứng viên có nhỏ hơn hoặc bằng trần trình độ cho phép trong cùng thang đo hay không.
     * Trả về false nếu khác thang đo hoặc chứa trình độ tùy chỉnh không nằm trong thang chuẩn.
     *
     * @param candidate trình độ cần kiểm tra
     * @param maxLevel trần trình độ tối đa cho phép
     * @return true nếu cùng thang đo và candidate <= maxLevel
     */
    public static boolean isAtOrBelow(ProficiencyLevel candidate, ProficiencyLevel maxLevel) {
        Objects.requireNonNull(candidate, "candidate must not be null");
        Objects.requireNonNull(maxLevel, "maxLevel must not be null");
        if (candidate.isJlpt() && maxLevel.isJlpt()) {
            return JLPT_RANKS.get(candidate.code()) <= JLPT_RANKS.get(maxLevel.code());
        }
        if (candidate.isCefr() && maxLevel.isCefr()) {
            return CEFR_RANKS.get(candidate.code()) <= CEFR_RANKS.get(maxLevel.code());
        }
        return false;
    }

    /**
     * So sánh thứ bậc hai trình độ trong cùng một thang đo chuẩn.
     *
     * @param first trình độ thứ nhất
     * @param second trình độ thứ hai
     * @return số âm nếu first < second, 0 nếu bằng nhau, số dương nếu first > second
     * @throws IllegalArgumentException nếu hai trình độ khác thang đo hoặc là trình độ tùy chỉnh
     */
    public static int compareWithinScale(ProficiencyLevel first, ProficiencyLevel second) {
        Objects.requireNonNull(first, "first must not be null");
        Objects.requireNonNull(second, "second must not be null");
        if (first.isJlpt() && second.isJlpt()) {
            return Integer.compare(JLPT_RANKS.get(first.code()), JLPT_RANKS.get(second.code()));
        }
        if (first.isCefr() && second.isCefr()) {
            return Integer.compare(CEFR_RANKS.get(first.code()), CEFR_RANKS.get(second.code()));
        }
        throw new IllegalArgumentException(
                "Cannot compare proficiency levels across incompatible scales: " + first.code() + " vs " + second.code()
        );
    }

    /**
     * Trả về danh sách toàn bộ cấp độ theo thứ tự tăng dần trong thang đo chứa trình độ tham chiếu.
     *
     * @param reference trình độ tham chiếu dùng để xác định thang đo JLPT hay CEFR
     * @return danh sách bất biến theo thứ tự từ dễ đến khó, hoặc danh sách rỗng nếu là trình độ tùy chỉnh
     */
    public static List<ProficiencyLevel> orderedScaleLevels(ProficiencyLevel reference) {
        Objects.requireNonNull(reference, "reference must not be null");
        if (reference.isJlpt()) {
            return JLPT_ORDERED;
        }
        if (reference.isCefr()) {
            return CEFR_ORDERED;
        }
        return List.of();
    }
}
