package com.senkoje.domain.model;

import java.time.Instant;

/**
 * Thực thể miền đại diện cho một thư mục phân loại bộ thẻ theo quan hệ nhiều-nhiều (N-N).
 *
 * @param id mã định danh duy nhất của thư mục (có thể null khi chưa lưu)
 * @param name tên hiển thị của thư mục
 * @param description mô tả ngắn về mục đích sử dụng của thư mục (có thể null)
 * @param targetLanguage ngôn ngữ đích của thư mục (JA, EN hoặc null để áp dụng cho mọi ngôn ngữ ALL)
 * @param sortOrder thứ tự ưu tiên hiển thị của thư mục
 * @param createdAt thời điểm tạo thư mục
 * @param updatedAt thời điểm cập nhật gần nhất
 */
public record Folder(
        Long id,
        String name,
        String description,
        TargetLanguage targetLanguage,
        int sortOrder,
        Instant createdAt,
        Instant updatedAt
) {

    // Giá trị chuỗi lưu trong cơ sở dữ liệu khi thư mục dùng chung cho cả tiếng Nhật và tiếng Anh
    public static final String SCOPE_ALL = "ALL";

    /**
     * Trả về mã phạm vi ngôn ngữ hợp lệ theo ràng buộc lược đồ (JA, EN hoặc ALL).
     *
     * @return chuỗi mã phạm vi ngôn ngữ của thư mục
     */
    public String targetLanguageCode() {
        return targetLanguage == null ? SCOPE_ALL : targetLanguage.name();
    }

    /**
     * Kiểm tra thư mục có được phép hiển thị với ngôn ngữ đang học hiện tại hay không.
     *
     * @param activeLanguage ngôn ngữ đang học hiện tại (JA hoặc EN); nếu null thì mọi thư mục đều hiển thị
     * @return true nếu thư mục dùng chung ALL hoặc khớp ngôn ngữ đang học
     */
    public boolean isVisibleFor(TargetLanguage activeLanguage) {
        return activeLanguage == null || targetLanguage == null || targetLanguage == activeLanguage;
    }

    /**
     * Chuyển đổi mã chuỗi phạm vi ngôn ngữ từ cơ sở dữ liệu sang TargetLanguage (null tương ứng với ALL).
     *
     * @param code chuỗi mã ngôn ngữ (JA, EN hoặc ALL)
     * @return TargetLanguage tương ứng hoặc null nếu là phạm vi dùng chung ALL
     */
    public static TargetLanguage parseTargetLanguageCode(String code) {
        if (code == null || code.isBlank() || SCOPE_ALL.equalsIgnoreCase(code.trim())) {
            return null;
        }
        return TargetLanguage.fromCode(code);
    }
}
