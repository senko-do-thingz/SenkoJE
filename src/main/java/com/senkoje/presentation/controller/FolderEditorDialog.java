package com.senkoje.presentation.controller;

import com.senkoje.domain.model.Folder;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.service.FolderValidator;
import com.senkoje.presentation.i18n.LocalizationManager;
import com.senkoje.presentation.theme.MotionHelper;
import com.senkoje.presentation.theme.SmoothScrollHelper;
import com.senkoje.presentation.theme.ThemeManager;
import java.util.Optional;
import javafx.event.ActionEvent;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import javafx.util.StringConverter;

/**
 * Hộp thoại tạo mới hoặc chỉnh sửa thông tin thư mục bộ thẻ (tên, phạm vi ngôn ngữ và mô tả tùy chọn).
 */
public final class FolderEditorDialog {

    private FolderEditorDialog() {
    }

    /**
     * Dữ liệu biểu mẫu thư mục trả về khi người dùng xác nhận lưu.
     *
     * @param name tên thư mục đã cắt khoảng trắng hai đầu
     * @param description mô tả ngắn (có thể null nếu để trống)
     * @param targetLanguage phạm vi ngôn ngữ của thư mục (JA, EN hoặc null đại diện cho ALL)
     */
    public record FolderFormData(
            String name,
            String description,
            TargetLanguage targetLanguage
    ) {
    }

    /**
     * Mở hộp thoại tạo mới hoặc chỉnh sửa thư mục và chờ người dùng xác nhận.
     *
     * @param owner cửa sổ cha (có thể null)
     * @param existingFolder thư mục hiện có nếu đang chỉnh sửa (null nếu tạo mới)
     * @param defaultLanguage phạm vi ngôn ngữ mặc định khi tạo mới (JA, EN hoặc null cho ALL)
     * @param localizationManager trình quản lý đa ngôn ngữ
     * @param themeManager trình quản lý chủ đề
     * @return dữ liệu biểu mẫu thư mục nếu người dùng bấm Lưu
     */
    public static Optional<FolderFormData> showAndWait(
            Window owner,
            Folder existingFolder,
            TargetLanguage defaultLanguage,
            LocalizationManager localizationManager,
            ThemeManager themeManager
    ) {
        return createDialog(owner, existingFolder, defaultLanguage, localizationManager, themeManager).showAndWait();
    }

    /**
     * Tạo đối tượng Dialog chỉnh sửa thư mục với bố cục chuẩn Hanami Studio và kiểm tra hợp lệ tức thời.
     *
     * @param owner cửa sổ cha (có thể null)
     * @param existingFolder thư mục hiện có nếu đang chỉnh sửa (null nếu tạo mới)
     * @param defaultLanguage phạm vi ngôn ngữ mặc định khi tạo mới
     * @param localizationManager trình quản lý đa ngôn ngữ
     * @param themeManager trình quản lý chủ đề
     * @return đối tượng Dialog sẵn sàng hiển thị hoặc kiểm thử
     */
    public static Dialog<FolderFormData> createDialog(
            Window owner,
            Folder existingFolder,
            TargetLanguage defaultLanguage,
            LocalizationManager localizationManager,
            ThemeManager themeManager
    ) {
        Dialog<FolderFormData> dialog = new Dialog<>();
        if (owner != null) {
            dialog.initOwner(owner);
        }
        dialog.setTitle(localizationManager.get(
                existingFolder == null ? "folders.dialog.createTitle" : "folders.dialog.editTitle"));
        themeManager.applyTheme(dialog.getDialogPane());
        dialog.setOnShown(event -> MotionHelper.animateDialogOpen(dialog.getDialogPane()));
        dialog.getDialogPane().setMinWidth(480);
        dialog.getDialogPane().setPrefWidth(510);

        ButtonType saveButtonType = new ButtonType(
                localizationManager.get("common.save"), ButtonBar.ButtonData.OK_DONE);
        ButtonType cancelButtonType = new ButtonType(
                localizationManager.get("common.cancel"), ButtonBar.ButtonData.CANCEL_CLOSE);
        dialog.getDialogPane().getButtonTypes().setAll(saveButtonType, cancelButtonType);

        TextField nameField = new TextField(existingFolder == null ? "" : existingFolder.name());
        nameField.setId("folderEditorNameField");
        nameField.setPromptText(localizationManager.get("folders.field.namePrompt"));

        ComboBox<String> languageBox = new ComboBox<>();
        languageBox.setId("folderEditorLanguageBox");
        languageBox.getItems().setAll(TargetLanguage.JA.name(), TargetLanguage.EN.name(), Folder.SCOPE_ALL);
        String initialScope = existingFolder != null
                ? existingFolder.targetLanguageCode()
                : (defaultLanguage != null ? defaultLanguage.name() : Folder.SCOPE_ALL);
        languageBox.setValue(initialScope);
        languageBox.setMaxWidth(Double.MAX_VALUE);
        configureScopeComboBox(languageBox, localizationManager);

        TextArea descriptionArea = new TextArea(
                existingFolder == null || existingFolder.description() == null ? "" : existingFolder.description());
        descriptionArea.setId("folderEditorDescriptionArea");
        descriptionArea.setPromptText(localizationManager.get("folders.field.descriptionPrompt"));
        descriptionArea.setPrefRowCount(3);
        descriptionArea.setWrapText(true);

        Label errorLabel = new Label();
        errorLabel.setId("folderEditorErrorLabel");
        errorLabel.getStyleClass().add("status-error");
        errorLabel.setVisible(false);
        errorLabel.setManaged(false);
        errorLabel.setWrapText(true);

        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(10);
        grid.setPadding(new Insets(12));
        ColumnConstraints labelCol = new ColumnConstraints();
        labelCol.setMinWidth(Region.USE_PREF_SIZE);
        labelCol.setHgrow(Priority.NEVER);
        ColumnConstraints inputCol = new ColumnConstraints();
        inputCol.setHgrow(Priority.ALWAYS);
        inputCol.setFillWidth(true);
        grid.getColumnConstraints().addAll(labelCol, inputCol);

        grid.add(new Label(localizationManager.get("folders.field.name")), 0, 0);
        grid.add(nameField, 1, 0);
        grid.add(new Label(localizationManager.get("folders.field.language")), 0, 1);
        grid.add(languageBox, 1, 1);
        grid.add(new Label(localizationManager.get("folders.field.description")), 0, 2);
        grid.add(descriptionArea, 1, 2);

        GridPane.setHgrow(nameField, Priority.ALWAYS);
        GridPane.setHgrow(languageBox, Priority.ALWAYS);
        GridPane.setHgrow(descriptionArea, Priority.ALWAYS);

        VBox content = new VBox(8, grid, errorLabel);
        dialog.getDialogPane().setContent(content);
        MotionHelper.installSmoothDropdownsInSubtree(dialog.getDialogPane());
        SmoothScrollHelper.installInSubtree(dialog.getDialogPane());

        Button saveButton = (Button) dialog.getDialogPane().lookupButton(saveButtonType);
        saveButton.getStyleClass().add("primary-button");
        Button cancelButton = (Button) dialog.getDialogPane().lookupButton(cancelButtonType);
        cancelButton.getStyleClass().add("secondary-button");

        // Chặn đóng hộp thoại khi tên thư mục trống hoặc vượt giới hạn độ dài hợp lệ
        saveButton.addEventFilter(ActionEvent.ACTION, event -> {
            String trimmedName = nameField.getText() == null ? "" : nameField.getText().trim();
            String rawDescription = descriptionArea.getText() == null ? "" : descriptionArea.getText().trim();
            if (trimmedName.isBlank()) {
                showValidationError(errorLabel, localizationManager.get("folders.validation.nameRequired"));
                event.consume();
                return;
            }
            if (trimmedName.length() > FolderValidator.MAX_NAME_LENGTH) {
                showValidationError(errorLabel, localizationManager.get(
                        "folders.validation.nameTooLong", FolderValidator.MAX_NAME_LENGTH));
                event.consume();
                return;
            }
            if (rawDescription.length() > FolderValidator.MAX_DESCRIPTION_LENGTH) {
                showValidationError(errorLabel, localizationManager.get(
                        "folders.validation.descriptionTooLong", FolderValidator.MAX_DESCRIPTION_LENGTH));
                event.consume();
            }
        });

        dialog.setResultConverter(buttonType -> {
            if (buttonType != saveButtonType) {
                return null;
            }
            String trimmedName = nameField.getText().trim();
            String rawDesc = descriptionArea.getText() == null ? "" : descriptionArea.getText().trim();
            String description = rawDesc.isEmpty() ? null : rawDesc;
            TargetLanguage scope = Folder.parseTargetLanguageCode(languageBox.getValue());
            return new FolderFormData(trimmedName, description, scope);
        });

        return dialog;
    }

    private static void configureScopeComboBox(ComboBox<String> languageBox, LocalizationManager localizationManager) {
        languageBox.setConverter(new StringConverter<>() {
            @Override
            public String toString(String code) {
                return formatScope(code, localizationManager);
            }

            @Override
            public String fromString(String string) {
                return null;
            }
        });
        languageBox.setCellFactory(listView -> createScopeCell(localizationManager));
        languageBox.setButtonCell(createScopeCell(localizationManager));
    }

    private static ListCell<String> createScopeCell(LocalizationManager localizationManager) {
        return new ListCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : formatScope(item, localizationManager));
            }
        };
    }

    private static String formatScope(String code, LocalizationManager localizationManager) {
        if (code == null || Folder.SCOPE_ALL.equals(code)) {
            return localizationManager.get("folders.scope.all");
        }
        return localizationManager.get("targetLang." + code);
    }

    private static void showValidationError(Label errorLabel, String message) {
        errorLabel.setText(message);
        errorLabel.setVisible(true);
        errorLabel.setManaged(true);
    }
}
