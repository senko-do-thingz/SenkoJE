package com.senkoje.persistence.migration;

import com.senkoje.persistence.sqlite.SqliteConnectionManager;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Objects;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.output.MigrateResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Thực thi quản lý phiên bản lược đồ cơ sở dữ liệu SQLite bằng Flyway kèm cơ chế nâng cấp an toàn.
 * Tự động phát hiện cơ sở dữ liệu hiện có, tạo bản sao lưu trực tuyến trước khi di trú,
 * kiểm tra PRAGMA integrity_check và hoàn tác nguyên vẹn nếu nâng cấp gặp sự cố.
 */
public class DatabaseMigrator {

    public static final String DEFAULT_MIGRATION_LOCATION = "classpath:db/migration";
    public static final String SAFETY_BACKUP_DIR_NAME = "backups";

    private static final Logger LOGGER = LoggerFactory.getLogger(DatabaseMigrator.class);
    private static final String JDBC_PREFIX = "jdbc:sqlite:";
    private static final DateTimeFormatter BACKUP_TIMESTAMP_FORMAT =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS").withZone(ZoneOffset.UTC);

    /**
     * Giao diện hàm kiểm tra tính toàn vẹn sau di trú, cho phép tiêm giả lập trong kiểm thử tự động.
     */
    @FunctionalInterface
    interface IntegrityChecker {
        void verify(Path databasePath) throws SQLException;
    }

    private final SqliteConnectionManager connectionManager;
    private final String migrationLocation;
    private final Clock clock;
    private final IntegrityChecker integrityChecker;

    /**
     * Khởi tạo trình di trú với thư mục tệp SQL mặc định của ứng dụng.
     *
     * @param connectionManager trình quản lý kết nối SQLite cục bộ
     */
    public DatabaseMigrator(SqliteConnectionManager connectionManager) {
        this(connectionManager, DEFAULT_MIGRATION_LOCATION, Clock.systemUTC(), DatabaseMigrator::verifyIntegrityPragma);
    }

    /**
     * Khởi tạo trình di trú với đường dẫn kịch bản Flyway tùy chỉnh.
     *
     * @param connectionManager trình quản lý kết nối SQLite cục bộ
     * @param migrationLocation vị trí nạp kịch bản di trú Flyway
     */
    public DatabaseMigrator(SqliteConnectionManager connectionManager, String migrationLocation) {
        this(connectionManager, migrationLocation, Clock.systemUTC(), DatabaseMigrator::verifyIntegrityPragma);
    }

    /**
     * Khởi tạo trình di trú với đồng hồ tùy chỉnh phục vụ kiểm thử tất định.
     *
     * @param connectionManager trình quản lý kết nối SQLite cục bộ
     * @param migrationLocation vị trí nạp kịch bản di trú Flyway
     * @param clock nguồn cung cấp thời gian để đặt tên tệp sao lưu an toàn
     */
    public DatabaseMigrator(SqliteConnectionManager connectionManager, String migrationLocation, Clock clock) {
        this(connectionManager, migrationLocation, clock, DatabaseMigrator::verifyIntegrityPragma);
    }

    DatabaseMigrator(
            SqliteConnectionManager connectionManager,
            String migrationLocation,
            Clock clock,
            IntegrityChecker integrityChecker
    ) {
        this.connectionManager = Objects.requireNonNull(connectionManager, "connectionManager must not be null");
        this.migrationLocation = Objects.requireNonNull(migrationLocation, "migrationLocation must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.integrityChecker = Objects.requireNonNull(integrityChecker, "integrityChecker must not be null");
    }

    /**
     * Chạy toàn bộ kịch bản di trú Flyway chưa được áp dụng lên cơ sở dữ liệu SQLite.
     *
     * @return kết quả thực thi di trú của Flyway
     * @throws SQLException nếu di trú hoặc kiểm tra toàn vẹn thất bại
     */
    public MigrateResult migrate() throws SQLException {
        UpgradeSafetyResult safetyResult = migrateSafely();
        MigrateResult result = new MigrateResult(
                null,
                null,
                null,
                null
        );
        result.migrationsExecuted = safetyResult.migrationsExecuted();
        result.targetSchemaVersion = safetyResult.targetSchemaVersion();
        return result;
    }

    /**
     * Thực hiện quy trình nâng cấp an toàn 5 bước trước và sau khi chạy di trú Flyway:
     * 1. Phát hiện cơ sở dữ liệu hiện có.
     * 2. Tạo bản sao lưu an toàn có dấu thời gian khi cần nâng cấp.
     * 3. Chạy di trú lược đồ Flyway.
     * 4. Kiểm tra PRAGMA integrity_check.
     * 5. Hoàn tác nguyên vẹn cơ sở dữ liệu gốc và giữ nguyên bản sao lưu nếu có lỗi.
     *
     * @return kết quả chi tiết của quá trình nâng cấp an toàn
     * @throws DatabaseUpgradeException nếu di trú hoặc kiểm tra toàn vẹn thất bại
     */
    public UpgradeSafetyResult migrateSafely() throws DatabaseUpgradeException {
        Path databasePath = connectionManager.getDatabasePath().toAbsolutePath().normalize();
        try {
            connectionManager.ensureParentDirectoryExists();
        } catch (SQLException exception) {
            throw new DatabaseUpgradeException(
                    "Failed to prepare database directory: " + databasePath.getParent(),
                    databasePath,
                    null,
                    false,
                    exception
            );
        }

        boolean existingDatabase = isExistingNonEmptyDatabase(databasePath);
        Flyway flyway = Flyway.configure()
                .dataSource(connectionManager.getJdbcUrl(), null, null)
                .locations(migrationLocation)
                .load();

        Path safetyBackupPath = null;
        if (existingDatabase && requiresPreUpgradeSafetyBackup(flyway)) {
            safetyBackupPath = createPreUpgradeSafetyBackup(databasePath);
        }

        try {
            LOGGER.info("Running Flyway database migrations from {} against {}",
                    migrationLocation, databasePath);
            MigrateResult migrateResult = flyway.migrate();

            // Kiểm tra tính toàn vẹn của cơ sở dữ liệu SQLite ngay sau khi di trú
            integrityChecker.verify(databasePath);

            LOGGER.info("Completed Flyway migrations safely: {} executed, target schema version {}, integrity ok",
                    migrateResult.migrationsExecuted, migrateResult.targetSchemaVersion);
            return new UpgradeSafetyResult(
                    existingDatabase,
                    safetyBackupPath,
                    migrateResult.migrationsExecuted,
                    migrateResult.targetSchemaVersion,
                    true
            );
        } catch (Exception exception) {
            LOGGER.error("Database upgrade failed for {}. Preserving original database.", databasePath, exception);
            boolean restored = false;
            if (safetyBackupPath != null && Files.exists(safetyBackupPath)) {
                restored = restoreFromSafetyBackup(databasePath, safetyBackupPath, exception);
            }
            throw new DatabaseUpgradeException(
                    "Database migration or integrity verification failed for " + databasePath
                            + (safetyBackupPath != null ? ". Safety backup preserved at: " + safetyBackupPath : ""),
                    databasePath,
                    safetyBackupPath,
                    restored,
                    exception
            );
        }
    }

    private boolean isExistingNonEmptyDatabase(Path databasePath) {
        try {
            return Files.exists(databasePath) && Files.isRegularFile(databasePath) && Files.size(databasePath) > 0;
        } catch (IOException exception) {
            LOGGER.warn("Unable to inspect existing database file size: {}", databasePath, exception);
            return Files.exists(databasePath);
        }
    }

    private boolean requiresPreUpgradeSafetyBackup(Flyway flyway) {
        try {
            MigrationInfo[] pending = flyway.info().pending();
            return pending != null && pending.length > 0;
        } catch (Exception exception) {
            // Nếu không thể đọc trạng thái Flyway (ví dụ xung đột checksum hoặc bảng cũ), vẫn chủ động sao lưu an toàn
            LOGGER.warn("Unable to inspect pending Flyway migrations; creating safety backup defensively", exception);
            return true;
        }
    }

    private Path createPreUpgradeSafetyBackup(Path databasePath) throws DatabaseUpgradeException {
        Instant now = clock.instant();
        String timestamp = BACKUP_TIMESTAMP_FORMAT.format(now);
        Path backupDir = databasePath.getParent().resolve(SAFETY_BACKUP_DIR_NAME);
        String backupFileName = "senkoje-pre-upgrade-" + timestamp + ".db";
        Path safetyBackupPath = backupDir.resolve(backupFileName).toAbsolutePath().normalize();

        try {
            Files.createDirectories(backupDir);
            Files.deleteIfExists(safetyBackupPath);
        } catch (IOException exception) {
            throw new DatabaseUpgradeException(
                    "Failed to prepare pre-upgrade safety backup directory: " + backupDir,
                    databasePath,
                    null,
                    false,
                    exception
            );
        }

        // Dùng SQLite VACUUM INTO để sao lưu trực tuyến an toàn kể cả khi tệp ở chế độ WAL
        String escapedPath = safetyBackupPath.toString().replace("\\", "/").replace("'", "''");
        String vacuumSql = "VACUUM INTO '" + escapedPath + "'";
        try (Connection connection = connectionManager.openConnection();
             Statement statement = connection.createStatement()) {
            LOGGER.info("Creating pre-upgrade safety backup via VACUUM INTO at {}", safetyBackupPath);
            statement.execute(vacuumSql);
            verifyIntegrityPragma(safetyBackupPath);
            LOGGER.info("Pre-upgrade safety backup created and verified at {}", safetyBackupPath);
            return safetyBackupPath;
        } catch (SQLException exception) {
            try {
                Files.deleteIfExists(safetyBackupPath);
            } catch (IOException ignored) {
            }
            throw new DatabaseUpgradeException(
                    "Failed to create pre-upgrade safety backup before running migrations",
                    databasePath,
                    null,
                    false,
                    exception
            );
        }
    }

    private boolean restoreFromSafetyBackup(Path databasePath, Path safetyBackupPath, Exception originalError) {
        try {
            cleanupCompanionFiles(databasePath);
            Files.copy(safetyBackupPath, databasePath, StandardCopyOption.REPLACE_EXISTING);
            verifyIntegrityPragma(databasePath);
            LOGGER.info("Original database restored cleanly from pre-upgrade safety backup: {}", safetyBackupPath);
            return true;
        } catch (Exception restoreException) {
            originalError.addSuppressed(restoreException);
            LOGGER.error("Failed to restore original database from safety backup: {}", safetyBackupPath, restoreException);
            return false;
        }
    }

    private void cleanupCompanionFiles(Path databasePath) {
        deleteIfExistsQuietly(Path.of(databasePath.toString() + "-wal"));
        deleteIfExistsQuietly(Path.of(databasePath.toString() + "-shm"));
        deleteIfExistsQuietly(Path.of(databasePath.toString() + "-journal"));
    }

    private void deleteIfExistsQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException exception) {
            LOGGER.warn("Unable to delete SQLite companion file during rollback: {}", path, exception);
        }
    }

    static void verifyIntegrityPragma(Path databasePath) throws SQLException {
        String jdbcUrl = JDBC_PREFIX + databasePath.toAbsolutePath().normalize().toString().replace("\\", "/");
        try (Connection connection = DriverManager.getConnection(jdbcUrl);
             Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("PRAGMA integrity_check")) {
            if (!rs.next() || !"ok".equalsIgnoreCase(rs.getString(1))) {
                String resultText = rs.getRow() > 0 ? rs.getString(1) : "empty result";
                throw new SQLException("SQLite PRAGMA integrity_check failed: " + resultText);
            }
        }
    }
}
