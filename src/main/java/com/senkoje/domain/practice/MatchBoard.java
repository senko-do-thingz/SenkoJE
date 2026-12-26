package com.senkoje.domain.practice;

import java.util.List;
import java.util.Objects;

/**
 * Bảng chơi nối cặp bất biến do {@link MatchBoardGenerator} sinh ra.
 *
 * @param pairMode kiểu ghép cặp thực tế áp dụng cho bảng
 * @param pairCount số lượng cặp hợp lệ trên bảng (tối đa 6 cặp = 12 ô theo mặc định)
 * @param tiles danh sách toàn bộ ô đã được xáo trộn sẵn (có độ dài bằng pairCount * 2)
 * @param predominantlyLongGrammar cờ cảnh báo khi >= 50% số thẻ hoạt động của bộ thẻ thuộc loại GRAMMAR
 */
public record MatchBoard(
        MatchPairMode pairMode,
        int pairCount,
        List<MatchTile> tiles,
        boolean predominantlyLongGrammar
) {

    /**
     * Đảm bảo dữ liệu bảng chơi bất biến và nhất quán.
     */
    public MatchBoard {
        Objects.requireNonNull(pairMode, "pairMode must not be null");
        if (pairCount < 0) {
            throw new IllegalArgumentException("pairCount must not be negative");
        }
        tiles = tiles == null ? List.of() : List.copyOf(tiles);
    }

    /**
     * Kiểm tra bảng hiện tại có đủ số cặp tối thiểu để bắt đầu chơi hay không.
     *
     * @return true nếu bảng có ít nhất {@link MatchBoardGenerator#MIN_PAIR_COUNT} cặp
     */
    public boolean playable() {
        return pairCount >= MatchBoardGenerator.MIN_PAIR_COUNT
                && tiles.size() == pairCount * 2;
    }

    /**
     * Kiểm tra hai ô người học vừa chọn có tạo thành một cặp ghép đúng hay không.
     *
     * @param first ô chọn thứ nhất
     * @param second ô chọn thứ hai
     * @return true nếu hai ô khác mã ô, cùng cardId và thuộc hai vế đối ứng PROMPT/ANSWER
     */
    public boolean isMatch(MatchTile first, MatchTile second) {
        if (first == null || second == null) {
            return false;
        }
        return !first.tileId().equals(second.tileId())
                && first.cardId() == second.cardId()
                && first.side() != second.side();
    }
}
