package com.senkoje.domain.conjugation;

import java.util.Objects;

/**
 * Bản ghi bất biến biểu diễn kết quả chia thể chuẩn (canonical) gồm mặt chữ, cách đọc Hiragana
 * và mã quy tắc ngữ pháp đã áp dụng.
 *
 * @param surface dạng bề mặt sau khi chia thể (bảo toàn gốc chữ Hán nếu có)
 * @param reading cách đọc Hiragana sau khi chia thể
 * @param rule quy tắc ngữ pháp đã áp dụng
 */
public record ConjugationResult(
        String surface,
        String reading,
        ConjugationRule rule
) {

    /**
     * Xác thực toàn bộ trường của kết quả chia thể đều không null.
     */
    public ConjugationResult {
        Objects.requireNonNull(surface, "surface must not be null");
        Objects.requireNonNull(reading, "reading must not be null");
        Objects.requireNonNull(rule, "rule must not be null");
    }
}
