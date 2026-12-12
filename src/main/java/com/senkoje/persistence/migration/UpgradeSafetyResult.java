package com.senkoje.persistence.migration;

import java.nio.file.Path;

/**
 * Kết quả thực thi quy trình nâng cấp cơ sở dữ liệu an toàn khi khởi động ứng dụng.
 *
 * @param existingDatabaseDetected true nếu phát hiện tệp senkoje.db đã tồn tại trước khi di trú
 * @param safetyBackupPath đường dẫn tệp sao lưu an toàn trước nâng cấp (null nếu cài mới hoặc không có bản di trú chờ)
 * @param migrationsExecuted số kịch bản Flyway vừa được áp dụng
 * @param targetSchemaVersion phiên bản lược đồ đích sau khi hoàn tất
 * @param integrityVerified true nếu PRAGMA integrity_check trả về ok
 */
public record UpgradeSafetyResult(
        boolean existingDatabaseDetected,
        Path safetyBackupPath,
        int migrationsExecuted,
        String targetSchemaVersion,
        boolean integrityVerified
) {
}
