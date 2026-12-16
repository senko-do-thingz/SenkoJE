package com.senkoje.presentation.view;

import com.senkoje.persistence.migration.DatabaseUpgradeException;
import com.senkoje.presentation.i18n.LocalizationManager;
import com.senkoje.presentation.theme.AppIconHelper;
import com.senkoje.presentation.theme.MotionHelper;
import com.senkoje.presentation.theme.SmoothScrollHelper;
import com.senkoje.presentation.theme.ThemeManager;
import java.nio.file.Path;
import java.util.Objects;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;

/**
 * Hộp thoại khôi phục song ngữ (tiếng Việt / tiếng Anh) hiển thị khi quá trình nâng cấp
 * cơ sở dữ liệu SQLite gặp sự cố lúc khởi động ứng dụng.
 */
public final class StartupRecoveryDialog {

    private StartupRecoveryDialog() {
    }

    /**
     * Xây dựng nội dung giao diện của hộp thoại khôi phục với hỗ trợ chuyển đổi ngôn ngữ trực tiếp.
     *
     * @param exception ngoại lệ nâng cấp cơ sở dữ liệu chứa đường dẫn DB và bản sao lưu an toàn
     * @param localizationManager trình quản lý đa ngôn ngữ
     * @param onClose hành động thực thi khi người dùng nhấn nút đóng ứng dụng (có thể null)
     * @return vùng chứa gốc VBox đã được gắn ràng buộc đa ngôn ngữ
     */
    public static VBox buildContent(
            DatabaseUpgradeException exception,
            LocalizationManager localizationManager,
            Runnable onClose
    ) {
        Objects.requireNonNull(exception, "exception must not be null");
        Objects.requireNonNull(localizationManager, "localizationManager must not be null");

        VBox root = new VBox(14);
        root.setPadding(new Insets(24));
        root.getStyleClass().add("card-surface");
        root.setPrefWidth(680);

        // Thanh tiêu đề kèm nút chuyển đổi nhanh ngôn ngữ vi / en
        HBox headerRow = new HBox(12);
        headerRow.setAlignment(Pos.CENTER_LEFT);

        Label headerLabel = new Label();
        headerLabel.getStyleClass().add("section-title");
        headerLabel.setWrapText(true);
        localizationManager.bind(headerLabel, "upgrade.failure.header");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button langToggleButton = new Button();
        langToggleButton.getStyleClass().add("secondary-button");
        localizationManager.bind(langToggleButton, "upgrade.failure.switchLanguage");
        langToggleButton.setOnAction(event -> {
            String nextLang = "vi".equalsIgnoreCase(localizationManager.getCurrentLanguage()) ? "en" : "vi";
            localizationManager.setLanguage(nextLang);
        });
        headerRow.getChildren().addAll(headerLabel, spacer, langToggleButton);

        // Thông báo tóm tắt trạng thái bảo toàn và hoàn tác dữ liệu
        Label summaryLabel = new Label();
        summaryLabel.setWrapText(true);
        summaryLabel.getStyleClass().add("body-text");
        String summaryKey = exception.isOriginalDatabaseRestored()
                ? "upgrade.failure.restoredSummary"
                : "upgrade.failure.unrestoredSummary";
        localizationManager.bind(summaryLabel, summaryKey);

        // Đường dẫn cơ sở dữ liệu chính
        Label dbPathLabel = new Label();
        dbPathLabel.getStyleClass().add("field-label");
        localizationManager.bind(dbPathLabel, "upgrade.failure.databasePathLabel");

        Path dbPath = exception.getDatabasePath();
        TextField dbPathField = createReadOnlyPathField(dbPath == null ? "-" : dbPath.toString());

        // Đường dẫn bản sao lưu an toàn trước khi nâng cấp
        Label backupPathLabel = new Label();
        backupPathLabel.getStyleClass().add("field-label");
        localizationManager.bind(backupPathLabel, "upgrade.failure.backupPathLabel");

        Path backupPath = exception.getSafetyBackupPath();
        TextField backupPathField;
        if (backupPath != null) {
            backupPathField = createReadOnlyPathField(backupPath.toString());
        } else {
            backupPathField = createReadOnlyPathField("");
            backupPathField.textProperty().bind(localizationManager.createStringBinding("upgrade.failure.backupUnavailable"));
        }

        // Hướng dẫn từng bước khôi phục dữ liệu cho người dùng cuối
        Label instructionsTitleLabel = new Label();
        instructionsTitleLabel.getStyleClass().add("field-label");
        localizationManager.bind(instructionsTitleLabel, "upgrade.failure.instructionsTitle");

        Label instructionsBodyLabel = new Label();
        instructionsBodyLabel.setWrapText(true);
        instructionsBodyLabel.setMinHeight(Region.USE_PREF_SIZE);
        instructionsBodyLabel.getStyleClass().add("muted-label");
        localizationManager.bind(instructionsBodyLabel, "upgrade.failure.instructionsBody");

        // Chi tiết lỗi kỹ thuật giúp chẩn đoán nguyên nhân di trú
        Label detailsLabel = new Label();
        detailsLabel.getStyleClass().add("field-label");
        localizationManager.bind(detailsLabel, "upgrade.failure.detailsLabel");

        TextArea detailsArea = new TextArea(formatTechnicalDetails(exception));
        detailsArea.setEditable(false);
        detailsArea.setWrapText(true);
        detailsArea.setPrefRowCount(4);
        detailsArea.setMaxHeight(110);

        // Thanh hành động phía dưới cùng
        HBox footerRow = new HBox(10);
        footerRow.setAlignment(Pos.CENTER_RIGHT);
        Button closeButton = new Button();
        closeButton.getStyleClass().add("primary-button");
        localizationManager.bind(closeButton, "upgrade.failure.closeButton");
        closeButton.setOnAction(event -> {
            if (onClose != null) {
                onClose.run();
            }
        });
        footerRow.getChildren().add(closeButton);

        root.getChildren().addAll(
                headerRow,
                summaryLabel,
                dbPathLabel,
                dbPathField,
                backupPathLabel,
                backupPathField,
                instructionsTitleLabel,
                instructionsBodyLabel,
                detailsLabel,
                detailsArea,
                footerRow
        );
        MotionHelper.installSmoothDropdownsInSubtree(root);
        SmoothScrollHelper.installInSubtree(root);
        return root;
    }

    /**
     * Hiển thị hộp thoại khôi phục lỗi nâng cấp theo chủ đề hiện hành (mặc định Chế độ tối).
     *
     * @param ownerStage cửa sổ cha (có thể null)
     * @param exception ngoại lệ nâng cấp cơ sở dữ liệu
     * @param languageCode mã ngôn ngữ ban đầu ("vi" hoặc "en")
     * @param theme tên chủ đề giao diện ("dark" hoặc "light")
     */
    public static void showAndWait(
            Stage ownerStage,
            DatabaseUpgradeException exception,
            String languageCode,
            String theme
    ) {
        LocalizationManager localizationManager = new LocalizationManager(languageCode);
        ThemeManager themeManager = new ThemeManager(theme);

        Stage dialogStage = new Stage();
        AppIconHelper.applyAppIcons(dialogStage);
        if (ownerStage != null && ownerStage.isShowing()) {
            dialogStage.initOwner(ownerStage);
            dialogStage.initModality(Modality.WINDOW_MODAL);
        } else {
            dialogStage.initModality(Modality.APPLICATION_MODAL);
        }

        dialogStage.titleProperty().bind(localizationManager.createStringBinding("upgrade.failure.title"));
        VBox content = buildContent(exception, localizationManager, dialogStage::close);
        Scene scene = new Scene(content, 720, 600);
        themeManager.registerScene(scene);

        dialogStage.setScene(scene);
        dialogStage.setResizable(false);
        dialogStage.setOnShown(event -> MotionHelper.animateDialogOpen(content));
        dialogStage.showAndWait();
    }

    private static TextField createReadOnlyPathField(String text) {
        TextField field = new TextField(text);
        field.setEditable(false);
        field.setFocusTraversable(false);
        return field;
    }

    private static String formatTechnicalDetails(DatabaseUpgradeException exception) {
        StringBuilder builder = new StringBuilder();
        if (exception.getMessage() != null && !exception.getMessage().isBlank()) {
            builder.append(exception.getMessage());
        }
        Throwable cause = exception.getCause();
        if (cause != null && cause.getMessage() != null && !cause.getMessage().isBlank()) {
            if (!builder.isEmpty()) {
                builder.append("\n");
            }
            builder.append("Cause: ").append(cause.getClass().getSimpleName()).append(": ").append(cause.getMessage());
        }
        return builder.toString();
    }
}
