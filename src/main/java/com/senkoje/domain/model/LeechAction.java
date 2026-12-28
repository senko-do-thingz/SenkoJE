package com.senkoje.domain.model;

import java.util.Locale;

/**
 * Hành động tự động áp dụng khi một thẻ vượt ngưỡng phát hiện thẻ khó nhớ (leech).
 */
public enum LeechAction {
    // Chỉ gắn cờ thẻ khó nhớ để người học xem lại hoặc chỉnh sửa
    TAG_ONLY,
    // Vừa gắn cờ thẻ khó nhớ vừa tạm ngưng đưa thẻ vào phiên ôn tập
    SUSPEND;

    /**
     * Chuyển đổi chuỗi mã lưu trong cơ sở dữ liệu sang giá trị enum LeechAction tương ứng.
     *
     * @param code chuỗi mã hành động (TAG_ONLY hoặc SUSPEND)
     * @return giá trị LeechAction hợp lệ
     */
    public static LeechAction fromCode(String code) {
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("LeechAction code must not be blank");
        }
        return LeechAction.valueOf(code.trim().toUpperCase(Locale.ROOT));
    }
}
