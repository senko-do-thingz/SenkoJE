package com.senkoje.domain.conjugation;

import java.util.Optional;

/**
 * Giao diện thuần miền phân loại nhóm từ tiếng Nhật ({@link WordClass}) từ dạng thể từ điển.
 * Tầng hạ tầng NLP (như Kuromoji) triển khai giao diện này mà không làm rò rỉ phụ thuộc vào tầng miền.
 */
@FunctionalInterface
public interface WordClassResolver {

    /**
     * Xác định nhóm từ tiếng Nhật của một từ thể từ điển.
     * Trả về {@link Optional#empty()} khi đầu vào mơ hồ, nhiều từ, đã chia thể hoặc không thể xác định chắc chắn.
     *
     * @param term mặt chữ tiếng Nhật cần phân loại
     * @return nhóm từ đã xác định chắc chắn hoặc rỗng nếu không hỗ trợ
     */
    Optional<WordClass> resolve(String term);

    /**
     * Xác định nhóm từ tiếng Nhật có đối chiếu thêm cách đọc Kana của thẻ để phát hiện từ đồng hình khác đọc.
     * Mặc định ủy quyền về {@link #resolve(String)} cho các triển khai đơn giản.
     *
     * @param term mặt chữ tiếng Nhật cần phân loại
     * @param reading cách đọc Kana của thẻ (có thể null hoặc rỗng nếu không có)
     * @return nhóm từ đã xác định chắc chắn hoặc rỗng nếu không khớp cách đọc hoặc không hỗ trợ
     */
    default Optional<WordClass> resolve(String term, String reading) {
        return resolve(term);
    }
}
