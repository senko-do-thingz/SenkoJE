package com.senkoje.presentation.controller;

import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.Folder;
import com.senkoje.domain.service.FolderValidator;
import com.senkoje.presentation.i18n.LocalizationManager;
import com.senkoje.presentation.theme.MotionHelper;
import com.senkoje.presentation.theme.SmoothScrollHelper;
import com.senkoje.presentation.theme.ThemeManager;
import com.senkoje.presentation.theme.VectorIconHelper;
import com.senkoje.presentation.theme.VectorIconHelper.Icon;
import com.senkoje.presentation.util.BackgroundTaskExecutor;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

/**
 * Hộp thoại danh sách đánh dấu nhiều-nhiều (N-N) cho phép gắn một bộ thẻ vào 0, 1 hoặc nhiều thư mục cùng lúc.
 */
public final class ManageDeckFoldersDialog {

    private ManageDeckFoldersDialog() {
    }

    /**
     * Hiển thị hộp thoại quản lý danh sách thư mục cho một bộ thẻ và trả về tập mã thư mục được chọn.
     *
     * @param owner cửa sổ cha (có thể null)
     * @param deck bộ thẻ đang chỉnh sửa danh sách thư mục
     * @param availableFolders danh sách thư mục hiển thị hợp lệ cho ngôn ngữ của bộ thẻ
     * @param initiallyAssignedFolderIds tập mã thư mục hiện đang chứa bộ thẻ
     * @param quickCreateFolder hàm tạo nhanh thư mục mới trên luồng nền (có thể null)
     * @param backgroundTaskExecutor bộ thực thi tác vụ nền (cần thiết nếu hỗ trợ tạo nhanh thư mục)
     * @param localizationManager trình quản lý đa ngôn ngữ
     * @param themeManager trình quản lý chủ đề
     * @return danh sách mã thư mục đã chọn nếu người dùng bấm Lưu
     */
    public static Optional<List<Long>> showAndWait(
            Window owner,
            Deck deck,
            List<Folder> availableFolders,
            Set<Long> initiallyAssignedFolderIds,
            Function<String, Folder> quickCreateFolder,
            BackgroundTaskExecutor backgroundTaskExecutor,
            LocalizationManager localizationManager,
            ThemeManager themeManager
    ) {
        return createDialog(
                owner,
                deck,
                availableFolders,
                initiallyAssignedFolderIds,
                quickCreateFolder,
                backgroundTaskExecutor,
                localizationManager,
                themeManager
        ).showAndWait();
    }

    /**
     * Tạo đối tượng Dialog danh sách đánh dấu thư mục cho bộ thẻ (hữu ích cho cả hiển thị thực tế và kiểm thử UI).
     *
     * @param owner cửa sổ cha (có thể null)
     * @param deck bộ thẻ mục tiêu
     * @param availableFolders danh sách thư mục hợp lệ cho ngôn ngữ bộ thẻ
     * @param initiallyAssignedFolderIds tập mã thư mục hiện đã được gắn
     * @param quickCreateFolder hàm tạo nhanh thư mục chạy trên luồng nền (có thể null)
     * @param backgroundTaskExecutor bộ thực thi tác vụ nền (có thể null nếu quickCreateFolder là null)
     * @param localizationManager trình quản lý đa ngôn ngữ
     * @param themeManager trình quản lý chủ đề
     * @return đối tượng Dialog sẵn sàng sử dụng
     */
    public static Dialog<List<Long>> createDialog(
            Window owner,
            Deck deck,
            List<Folder> availableFolders,
            Set<Long> initiallyAssignedFolderIds,
            Function<String, Folder> quickCreateFolder,
            BackgroundTaskExecutor backgroundTaskExecutor,
            LocalizationManager localizationManager,
            ThemeManager themeManager
    ) {
        Objects.requireNonNull(deck, "deck must not be null");
        Objects.requireNonNull(localizationManager, "localizationManager must not be null");
        Objects.requireNonNull(themeManager, "themeManager must not be null");

        Dialog<List<Long>> dialog = new Dialog<>();
        if (owner != null) {
            dialog.initOwner(owner);
        }
        dialog.setTitle(localizationManager.get("folders.manage.title", deck.title()));
        themeManager.applyTheme(dialog.getDialogPane());
        dialog.setOnShown(event -> MotionHelper.animateDialogOpen(dialog.getDialogPane()));
        dialog.getDialogPane().setMinWidth(460);
        dialog.getDialogPane().setPrefWidth(500);

        ButtonType saveButtonType = new ButtonType(
                localizationManager.get("common.save"), ButtonBar.ButtonData.OK_DONE);
        ButtonType cancelButtonType = new ButtonType(
                localizationManager.get("common.cancel"), ButtonBar.ButtonData.CANCEL_CLOSE);
        dialog.getDialogPane().getButtonTypes().setAll(saveButtonType, cancelButtonType);

        Label subtitleLabel = new Label(localizationManager.get("folders.manage.subtitle"));
        subtitleLabel.setId("manageFoldersSubtitleLabel");
        subtitleLabel.getStyleClass().add("muted-label");
        subtitleLabel.setWrapText(true);

        VBox listBox = new VBox(8);
        listBox.setId("manageFoldersListBox");
        listBox.setPadding(new Insets(4));

        Label emptyLabel = new Label(localizationManager.get("folders.manage.empty"));
        emptyLabel.setId("manageFoldersEmptyLabel");
        emptyLabel.getStyleClass().add("muted-label");
        emptyLabel.setWrapText(true);
        emptyLabel.setPadding(new Insets(12));

        Map<Long, CheckBox> checkBoxesByFolderId = new LinkedHashMap<>();
        Set<Long> assignedSet = initiallyAssignedFolderIds == null ? Set.of() : initiallyAssignedFolderIds;
        if (availableFolders != null) {
            for (Folder folder : availableFolders) {
                boolean selected = assignedSet.contains(folder.id());
                addFolderChecklistRow(folder, selected, listBox, checkBoxesByFolderId, localizationManager);
            }
        }
        updateEmptyNotice(listBox, emptyLabel, checkBoxesByFolderId.isEmpty());

        ScrollPane listScrollPane = new ScrollPane(listBox);
        listScrollPane.getStyleClass().add("folder-checklist-container");
        listScrollPane.setFitToWidth(true);
        listScrollPane.setPrefViewportHeight(220);
        listScrollPane.setMaxHeight(260);
        listScrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);

        Label errorLabel = new Label();
        errorLabel.setId("manageFoldersErrorLabel");
        errorLabel.getStyleClass().add("status-error");
        errorLabel.setVisible(false);
        errorLabel.setManaged(false);
        errorLabel.setWrapText(true);

        VBox content = new VBox(12, subtitleLabel, listScrollPane);
        content.setPadding(new Insets(8, 6, 4, 6));

        // Cho phép người dùng tạo nhanh một thư mục mới ngay trong hộp thoại mà không cần đóng cửa sổ
        if (quickCreateFolder != null && backgroundTaskExecutor != null) {
            TextField quickAddField = new TextField();
            quickAddField.setId("manageFoldersQuickAddField");
            quickAddField.setPromptText(localizationManager.get("folders.manage.quickAddPrompt"));
            HBox.setHgrow(quickAddField, Priority.ALWAYS);

            Button quickAddButton = new Button(localizationManager.get("folders.manage.quickAddButton"));
            quickAddButton.setId("manageFoldersQuickAddButton");
            quickAddButton.getStyleClass().add("secondary-button");
            quickAddButton.setGraphic(VectorIconHelper.createIcon(Icon.PLUS, 13.0));
            quickAddButton.setMinWidth(Region.USE_PREF_SIZE);

            Runnable submitQuickCreate = () -> {
                String trimmedName = quickAddField.getText() == null ? "" : quickAddField.getText().trim();
                if (trimmedName.isBlank()) {
                    showError(errorLabel, localizationManager.get("folders.validation.nameRequired"));
                    return;
                }
                if (trimmedName.length() > FolderValidator.MAX_NAME_LENGTH) {
                    showError(errorLabel, localizationManager.get(
                            "folders.validation.nameTooLong", FolderValidator.MAX_NAME_LENGTH));
                    return;
                }
                clearError(errorLabel);
                quickAddButton.setDisable(true);
                quickAddField.setDisable(true);
                backgroundTaskExecutor.runAsync(
                        () -> quickCreateFolder.apply(trimmedName),
                        createdFolder -> {
                            quickAddButton.setDisable(false);
                            quickAddField.setDisable(false);
                            quickAddField.clear();
                            if (createdFolder != null && createdFolder.id() != null
                                    && !checkBoxesByFolderId.containsKey(createdFolder.id())) {
                                addFolderChecklistRow(
                                        createdFolder, true, listBox, checkBoxesByFolderId, localizationManager);
                                updateEmptyNotice(listBox, emptyLabel, false);
                            }
                        },
                        error -> {
                            quickAddButton.setDisable(false);
                            quickAddField.setDisable(false);
                            String msg = error == null || error.getMessage() == null
                                    ? localizationManager.get("common.error")
                                    : error.getMessage();
                            showError(errorLabel, msg);
                        }
                );
            };

            quickAddButton.setOnAction(event -> submitQuickCreate.run());
            quickAddField.setOnAction(event -> submitQuickCreate.run());

            HBox quickAddRow = new HBox(8, quickAddField, quickAddButton);
            quickAddRow.setAlignment(Pos.CENTER_LEFT);
            content.getChildren().addAll(quickAddRow, errorLabel);
        }

        dialog.getDialogPane().setContent(content);
        SmoothScrollHelper.installInSubtree(dialog.getDialogPane());

        Button saveButton = (Button) dialog.getDialogPane().lookupButton(saveButtonType);
        saveButton.getStyleClass().add("primary-button");
        Button cancelButton = (Button) dialog.getDialogPane().lookupButton(cancelButtonType);
        cancelButton.getStyleClass().add("secondary-button");

        dialog.setResultConverter(buttonType -> {
            if (buttonType != saveButtonType) {
                return null;
            }
            List<Long> selectedIds = new ArrayList<>();
            for (Map.Entry<Long, CheckBox> entry : checkBoxesByFolderId.entrySet()) {
                if (entry.getValue().isSelected()) {
                    selectedIds.add(entry.getKey());
                }
            }
            return List.copyOf(selectedIds);
        });

        return dialog;
    }

    private static void addFolderChecklistRow(
            Folder folder,
            boolean selected,
            VBox listBox,
            Map<Long, CheckBox> checkBoxesByFolderId,
            LocalizationManager localizationManager
    ) {
        CheckBox checkBox = new CheckBox(folder.name());
        checkBox.setId("manageFolderCheck-" + folder.id());
        checkBox.getStyleClass().add("folder-checklist-item");
        checkBox.setSelected(selected);
        checkBox.setWrapText(true);
        HBox.setHgrow(checkBox, Priority.ALWAYS);

        HBox topRow = new HBox(8, VectorIconHelper.createIcon(Icon.FOLDER, 14.0), checkBox);
        topRow.setAlignment(Pos.CENTER_LEFT);
        if (folder.targetLanguage() == null) {
            Label scopeBadge = new Label(localizationManager.get("folders.scope.badgeAll"));
            scopeBadge.getStyleClass().addAll("badge", "badge-accent");
            scopeBadge.setMinWidth(Region.USE_PREF_SIZE);
            topRow.getChildren().add(scopeBadge);
        }

        VBox rowBox = new VBox(4, topRow);
        rowBox.getStyleClass().add("folder-checklist-row");
        if (folder.description() != null && !folder.description().isBlank()) {
            Label descLabel = new Label(folder.description());
            descLabel.getStyleClass().add("folder-checklist-desc");
            descLabel.setWrapText(true);
            descLabel.setPadding(new Insets(0, 0, 0, 22));
            rowBox.getChildren().add(descLabel);
        }

        listBox.getChildren().add(rowBox);
        checkBoxesByFolderId.put(folder.id(), checkBox);
    }

    private static void updateEmptyNotice(VBox listBox, Label emptyLabel, boolean empty) {
        listBox.getChildren().remove(emptyLabel);
        if (empty) {
            listBox.getChildren().add(emptyLabel);
        }
    }

    private static void showError(Label errorLabel, String message) {
        errorLabel.setText(message);
        errorLabel.setVisible(true);
        errorLabel.setManaged(true);
    }

    private static void clearError(Label errorLabel) {
        errorLabel.setText("");
        errorLabel.setVisible(false);
        errorLabel.setManaged(false);
    }
}
