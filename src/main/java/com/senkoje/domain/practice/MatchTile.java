package com.senkoje.domain.practice;

import com.senkoje.domain.model.CardType;
import java.util.Objects;

/**
 * Một ô thẻ bất biến trên bảng trò chơi nối cặp (Match Mode).
 *
 * @param tileId mã định danh duy nhất của ô trên bảng hiện tại
 * @param cardId mã thẻ nguồn sở hữu ô này
 * @param side vế ghép cặp của ô (PROMPT là vế từ gốc, ANSWER là vế nghĩa hoặc cách đọc)
 * @param text nội dung văn bản hiển thị trên ô
 * @param cardType phân loại thẻ nguồn (phục vụ cắt dòng hoặc gợi ý giao diện)
 */
public record MatchTile(
        String tileId,
        long cardId,
        TileSide side,
        String text,
        CardType cardType
) {

    /**
     * Phân biệt hai vế đối ứng của một cặp trên bảng nối cặp.
     */
    public enum TileSide {
        PROMPT,
        ANSWER
    }

    /**
     * Đảm bảo các trường bắt buộc của ô không bị null hoặc rỗng bất hợp lệ.
     */
    public MatchTile {
        Objects.requireNonNull(tileId, "tileId must not be null");
        Objects.requireNonNull(side, "side must not be null");
        Objects.requireNonNull(cardType, "cardType must not be null");
        text = text == null ? "" : text;
    }
}
