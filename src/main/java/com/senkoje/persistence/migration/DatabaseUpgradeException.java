package com.senkoje.persistence.migration;

import java.nio.file.Path;
import java.sql.SQLException;

/**
 * Ngoại lệ xảy ra khi quá trình nâng cấp lược đồ cơ sở dữ liệu hoặc kiểm tra toàn vẹn thất bại.
 * Lưu giữ thông tin đường dẫn cơ sở dữ liệu gốc và tệp sao lưu an toàn để hiển thị hướng dẫn khôi phục.
 */
public class DatabaseUpgradeException extends SQLException {

    private final Path databasePath;
    private final Path safetyBackupPath;
    private final boolean originalDatabaseRestored;

    /**
     * Khởi tạo ngoại lệ nâng cấp cơ sở dữ liệu kèm thông tin phục hồi an toàn.
     *
     * @param message thông điệp lỗi kỹ thuật
     * @param databasePath đường dẫn tệp cơ sở dữ liệu chính
     * @param safetyBackupPath đường dẫn tệp sao lưu an toàn trước nâng cấp (có thể null)
     * @param originalDatabaseRestored true nếu cơ sở dữ liệu gốc đã được hoàn tác từ bản sao lưu an toàn
     * @param cause nguyên nhân gốc gây thất bại
     */
    public DatabaseUpgradeException(
            String message,
            Path databasePath,
            Path safetyBackupPath,
            boolean originalDatabaseRestored,
            Throwable cause
    ) {
        super(message, cause);
        this.databasePath = databasePath;
        this.safetyBackupPath = safetyBackupPath;
        this.originalDatabaseRestored = originalDatabaseRestored;
    }

    /**
     * Trả về đường dẫn tệp cơ sở dữ liệu chính của ứng dụng.
     *
     * @return đường dẫn tệp senkoje.db
     */
    public Path getDatabasePath() {
        return databasePath;
    }

    /**
     * Trả về đường dẫn tệp sao lưu an toàn được tạo trước khi chạy di trú (nếu có).
     *
     * @return đường dẫn tệp sao lưu an toàn hoặc null
     */
    public Path getSafetyBackupPath() {
        return safetyBackupPath;
    }

    /**
     * Cho biết cơ sở dữ liệu gốc trước khi nâng cấp có được khôi phục nguyên vẹn hay không.
     *
     * @return true nếu cơ sở dữ liệu gốc đã được hoàn tác thành công
     */
    public boolean isOriginalDatabaseRestored() {
        return originalDatabaseRestored;
    }
}
