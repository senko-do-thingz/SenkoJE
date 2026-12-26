package com.senkoje.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.app.ApplicationContainer;
import com.senkoje.application.service.AppSettingsService;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.DefinitionLanguage;
import com.senkoje.domain.model.Folder;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.infrastructure.config.AppDataPathResolver;
import com.senkoje.presentation.controller.DeckLibraryController;
import com.senkoje.presentation.controller.FolderEditorDialog;
import com.senkoje.presentation.controller.MainShellController;
import com.senkoje.presentation.controller.ManageDeckFoldersDialog;
import com.senkoje.presentation.navigation.NavigationSection;
import com.senkoje.presentation.theme.ThemeManager;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Bounds;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.FlowPane;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Kiểm thử tích hợp giao diện cho tính năng Thư mục bộ thẻ (V13):
 * tạo thư mục, gắn 1 bộ thẻ vào 2 thư mục (N-N), lọc Tất cả / Chưa phân loại / theo thư mục,
 * menu ngữ cảnh Đổi tên / Sửa / Xóa, mục "Quản lý thư mục..." trên thẻ bộ thẻ,
 * cách ly ngôn ngữ JA/EN, chuyển đổi VI/EN và Dark/Light theme trên khung 1280x720.
 */
class DeckFoldersUiTest {

    @BeforeAll
    static void initJavaFxToolkit() throws InterruptedException {
        CountDownLatch latch = new CountDownLatch(1);
        try {
            Platform.startup(latch::countDown);
        } catch (IllegalStateException alreadyStarted) {
            latch.countDown();
        }
        assertTrue(latch.await(15, TimeUnit.SECONDS), "JavaFX toolkit failed to start");
    }

    @Test
    void shouldCreateFoldersAssignDeckToTwoFoldersAndFilterCorrectly(@TempDir Path tempDir) throws Exception {
        Path dbPath = tempDir.resolve("deck-folders-ui-flow.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            container.getAppSettingsService().setLearningLanguage(TargetLanguage.JA);
            container.getLocalizationManager().setLanguage("en");

            Deck deck1 = container.getDeckService().createDeck(
                    "JLPT N5 Vocabulary", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, "Core");
            Deck deck2 = container.getDeckService().createDeck(
                    "JLPT N5 Kanji", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, "Kanji");

            // 1. Kiểm tra hộp thoại FolderEditorDialog: kiểm tra lỗi bỏ trống và tạo dữ liệu hợp lệ
            FolderEditorDialog.FolderFormData createdForm = runOnFxThread(() -> {
                Dialog<FolderEditorDialog.FolderFormData> dialog = FolderEditorDialog.createDialog(
                        null, null, TargetLanguage.JA, container.getLocalizationManager(), container.getThemeManager());
                TextField nameField = (TextField) dialog.getDialogPane().lookup("#folderEditorNameField");
                TextArea descArea = (TextArea) dialog.getDialogPane().lookup("#folderEditorDescriptionArea");
                @SuppressWarnings("unchecked")
                ComboBox<String> scopeBox = (ComboBox<String>) dialog.getDialogPane().lookup("#folderEditorLanguageBox");
                Label errorLabel = (Label) dialog.getDialogPane().lookup("#folderEditorErrorLabel");

                assertEquals("JA", scopeBox.getValue());
                ButtonType saveType = dialog.getDialogPane().getButtonTypes().stream()
                        .filter(bt -> bt.getButtonData() == ButtonBar.ButtonData.OK_DONE)
                        .findFirst()
                        .orElseThrow();
                Button saveBtn = (Button) dialog.getDialogPane().lookupButton(saveType);

                // Tên rỗng phải bị chặn và hiện nhãn lỗi
                nameField.setText("   ");
                saveBtn.fire();
                assertTrue(errorLabel.isVisible());

                // Điền tên hợp lệ và kiểm tra kết quả chuyển đổi
                nameField.setText("  Exam Prep  ");
                descArea.setText("Priority decks for JLPT");
                return dialog.getResultConverter().call(saveType);
            });
            assertNotNull(createdForm);
            assertEquals("Exam Prep", createdForm.name());
            assertEquals("Priority decks for JLPT", createdForm.description());
            assertEquals(TargetLanguage.JA, createdForm.targetLanguage());

            Folder folder1 = container.getFolderService().createFolder(
                    createdForm.name(), createdForm.description(), createdForm.targetLanguage());
            Folder folder2 = container.getFolderService().createFolder(
                    "Daily Review", "Reviewed every morning", TargetLanguage.JA);

            // 2. Kiểm tra hộp thoại danh sách đánh dấu nhiều-nhiều ManageDeckFoldersDialog: chọn đồng thời 2 thư mục cho 1 bộ thẻ
            List<Long> chosenFolderIds = runOnFxThread(() -> {
                Dialog<List<Long>> manageDialog = ManageDeckFoldersDialog.createDialog(
                        null,
                        deck1,
                        container.getFolderService().listVisibleFolders(TargetLanguage.JA),
                        Set.of(),
                        null,
                        null,
                        container.getLocalizationManager(),
                        container.getThemeManager()
                );
                // Kích hoạt CSS và bố cục trên DialogPane vốn đã có sẵn Scene của Dialog để khởi tạo ScrollPaneSkin
                manageDialog.getDialogPane().applyCss();
                manageDialog.getDialogPane().layout();

                CheckBox check1 = (CheckBox) manageDialog.getDialogPane().lookup("#manageFolderCheck-" + folder1.id());
                CheckBox check2 = (CheckBox) manageDialog.getDialogPane().lookup("#manageFolderCheck-" + folder2.id());
                assertNotNull(check1);
                assertNotNull(check2);
                assertFalse(check1.isSelected());
                assertFalse(check2.isSelected());

                check1.setSelected(true);
                check2.setSelected(true);

                ButtonType saveType = manageDialog.getDialogPane().getButtonTypes().stream()
                        .filter(bt -> bt.getButtonData() == ButtonBar.ButtonData.OK_DONE)
                        .findFirst()
                        .orElseThrow();
                return manageDialog.getResultConverter().call(saveType);
            });
            assertEquals(List.of(folder1.id(), folder2.id()), chosenFolderIds);

            container.getFolderService().setDeckFolders(deck1.id(), chosenFolderIds);

            // 3. Khởi chạy DeckLibraryController để kiểm tra thanh lọc thư mục, đếm số và menu ngữ cảnh
            DeckLibraryController controller = new DeckLibraryController(
                    container.getDeckService(),
                    container.getCardService(),
                    container.getReviewStateRepository(),
                    container.getLocalizationManager(),
                    container.getThemeManager(),
                    container.getBackgroundTaskExecutor(),
                    container.getClock()
            );
            controller.setAppSettingsService(container.getAppSettingsService());
            controller.setFolderService(container.getFolderService());

            Scene scene = runOnFxThread(() -> {
                FXMLLoader loader = new FXMLLoader(
                        DeckLibraryController.class.getResource("/fxml/deck-library-view.fxml"));
                loader.setControllerFactory(type -> controller);
                Parent root = loader.load();
                Scene created = new Scene(root, 1048, 720);
                container.getThemeManager().registerScene(created);
                controller.refresh();
                return created;
            });

            waitUntil(() -> runOnFxThread(() -> {
                scene.getRoot().applyCss();
                scene.getRoot().layout();
                return controller.getVisibleDeckIds().size() == 2
                        && scene.getRoot().lookup("#folderChip-" + folder1.id()) != null
                        && scene.getRoot().lookup("#folderChip-" + folder2.id()) != null
                        && scene.getRoot().lookup("#deckOverflowButton-" + deck1.id()) != null;
            }));

            // Xác minh số lượng hiển thị trên các nút lọc và kiểm tra menu ba chấm trên thẻ bộ thẻ
            runOnFxThread(() -> {
                Parent root = scene.getRoot();
                ToggleButton allBtn = (ToggleButton) root.lookup("#folderFilterAllButton");
                ToggleButton uncatBtn = (ToggleButton) root.lookup("#folderFilterUncategorizedButton");
                ToggleButton chip1 = (ToggleButton) root.lookup("#folderChip-" + folder1.id());
                ToggleButton chip2 = (ToggleButton) root.lookup("#folderChip-" + folder2.id());
                Button newFolderBtn = (Button) root.lookup("#newFolderButton");

                assertEquals("All Decks (2)", allBtn.getText());
                assertEquals("Uncategorized (1)", uncatBtn.getText());
                assertEquals("Exam Prep (1)", chip1.getText());
                assertEquals("Daily Review (1)", chip2.getText());
                assertEquals("New Folder", newFolderBtn.getText());

                // Kiểm tra menu ngữ cảnh chuột phải trên chip thư mục có đủ Đổi tên, Chỉnh sửa và Xóa
                ContextMenu chipMenu = chip1.getContextMenu();
                assertNotNull(chipMenu);
                List<String> chipMenuIds = chipMenu.getItems().stream()
                        .map(MenuItem::getId)
                        .filter(id -> id != null)
                        .toList();
                assertTrue(chipMenuIds.contains("folderContextRename-" + folder1.id()));
                assertTrue(chipMenuIds.contains("folderContextEdit-" + folder1.id()));
                assertTrue(chipMenuIds.contains("folderContextDelete-" + folder1.id()));

                // Kiểm tra menu ba chấm trên thẻ bộ thẻ có mục "Manage Folders..." (không dùng "Move to Folder")
                Button overflowBtn = (Button) root.lookup("#deckOverflowButton-" + deck1.id());
                assertNotNull(overflowBtn);
                ContextMenu deckMenu = overflowBtn.getContextMenu();
                assertNotNull(deckMenu);
                MenuItem manageItem = deckMenu.getItems().stream()
                        .filter(item -> ("deckOverflowManageFolders-" + deck1.id()).equals(item.getId()))
                        .findFirst()
                        .orElse(null);
                assertNotNull(manageItem);
                assertEquals("Manage Folders...", manageItem.getText());
                assertFalse(manageItem.getText().toLowerCase().contains("move to folder"));

                // Lọc theo Thư mục 1 -> chỉ hiện deck1
                chip1.fire();
                return null;
            });

            waitUntil(() -> runOnFxThread(() ->
                    "FOLDER".equals(controller.getActiveFolderFilterModeName())
                            && folder1.id().equals(controller.getSelectedFolderId())
                            && List.of(deck1.id()).equals(controller.getVisibleDeckIds())
            ));

            // Lọc theo Thư mục 2 -> vẫn hiện deck1 nhờ quan hệ nhiều-nhiều (N-N)
            runOnFxThread(() -> {
                ToggleButton chip2 = (ToggleButton) scene.getRoot().lookup("#folderChip-" + folder2.id());
                chip2.fire();
                return null;
            });

            waitUntil(() -> runOnFxThread(() ->
                    folder2.id().equals(controller.getSelectedFolderId())
                            && List.of(deck1.id()).equals(controller.getVisibleDeckIds())
            ));

            // Lọc theo Chưa phân loại -> chỉ hiện deck2
            runOnFxThread(() -> {
                ToggleButton uncatBtn = (ToggleButton) scene.getRoot().lookup("#folderFilterUncategorizedButton");
                uncatBtn.fire();
                return null;
            });

            waitUntil(() -> runOnFxThread(() ->
                    "UNCATEGORIZED".equals(controller.getActiveFolderFilterModeName())
                            && List.of(deck2.id()).equals(controller.getVisibleDeckIds())
            ));

            // Quay lại Tất cả bộ thẻ -> hiện cả deck1 và deck2
            runOnFxThread(() -> {
                ToggleButton allBtn = (ToggleButton) scene.getRoot().lookup("#folderFilterAllButton");
                allBtn.fire();
                return null;
            });

            waitUntil(() -> runOnFxThread(() ->
                    "ALL".equals(controller.getActiveFolderFilterModeName())
                            && List.of(deck1.id(), deck2.id()).equals(controller.getVisibleDeckIds())
            ));
        }
    }

    @Test
    void shouldEnforceJaEnIsolationAndSupportViEnDarkLightInMainShell(@TempDir Path tempDir) throws Exception {
        Path dbPath = tempDir.resolve("deck-folders-isolation-ui.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            container.getAppSettingsService().setLearningLanguage(TargetLanguage.JA);

            Deck jaDeck = container.getDeckService().createDeck(
                    "JLPT N4 Core", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N4, null);
            Deck enDeck = container.getDeckService().createDeck(
                    "Business English B2", TargetLanguage.EN, DefinitionLanguage.VI, ProficiencyLevel.CEFR_B2, null);

            Folder jaOnlyFolder = container.getFolderService().createFolder("JLPT Only", null, TargetLanguage.JA, 1);
            Folder enOnlyFolder = container.getFolderService().createFolder("IELTS Only", null, TargetLanguage.EN, 2);
            Folder sharedAllFolder = container.getFolderService().createFolder("Shared Favorites", null, null, 3);

            container.getFolderService().setDeckFolders(jaDeck.id(), List.of(jaOnlyFolder.id(), sharedAllFolder.id()));
            container.getFolderService().setDeckFolders(enDeck.id(), List.of(enOnlyFolder.id(), sharedAllFolder.id()));

            MainShellController shell = new MainShellController(container);
            Scene scene = runOnFxThread(() -> {
                FXMLLoader loader = new FXMLLoader(
                        MainShellController.class.getResource("/fxml/main-shell.fxml"));
                loader.setControllerFactory(type -> shell);
                Parent root = loader.load();
                Scene created = new Scene(root, 1280, 720);
                container.getThemeManager().registerScene(created);
                shell.navigateTo(NavigationSection.DECKS);
                return created;
            });

            // 1. Ở chế độ JA: chỉ thấy thư mục JA + ALL, KHÔNG thấy thư mục EN; chọn thư mục ALL chỉ hiện jaDeck
            waitUntil(() -> runOnFxThread(() -> {
                scene.getRoot().applyCss();
                scene.getRoot().layout();
                return scene.getRoot().lookup("#folderChip-" + sharedAllFolder.id()) != null
                        && scene.getRoot().lookup("#folderChip-" + jaOnlyFolder.id()) != null
                        && scene.getRoot().lookup("#deckCard-" + jaDeck.id()) != null;
            }));

            runOnFxThread(() -> {
                Parent root = scene.getRoot();
                assertNull(root.lookup("#folderChip-" + enOnlyFolder.id()));
                assertNull(root.lookup("#deckCard-" + enDeck.id()));
                ToggleButton sharedChip = (ToggleButton) root.lookup("#folderChip-" + sharedAllFolder.id());
                assertEquals("Shared Favorites (1)", sharedChip.getText());
                sharedChip.fire();
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> {
                scene.getRoot().applyCss();
                scene.getRoot().layout();
                ToggleButton sharedChip = (ToggleButton) scene.getRoot().lookup("#folderChip-" + sharedAllFolder.id());
                return sharedChip != null
                        && sharedChip.isSelected()
                        && scene.getRoot().lookup("#deckCard-" + jaDeck.id()) != null
                        && scene.getRoot().lookup("#deckCard-" + enDeck.id()) == null;
            }));

            // 2. Chuyển sang chế độ EN: thư mục JA biến mất, thư mục EN xuất hiện, thư mục ALL chỉ còn enDeck
            container.getAppSettingsService().setLearningLanguage(TargetLanguage.EN);

            waitUntil(() -> runOnFxThread(() -> {
                scene.getRoot().applyCss();
                scene.getRoot().layout();
                return scene.getRoot().lookup("#folderChip-" + enOnlyFolder.id()) != null
                        && scene.getRoot().lookup("#folderChip-" + jaOnlyFolder.id()) == null
                        && scene.getRoot().lookup("#deckCard-" + enDeck.id()) != null
                        && scene.getRoot().lookup("#deckCard-" + jaDeck.id()) == null;
            }));

            // 3. Xác minh VI/EN và Dark/Light trên khung 1280x720 không tràn ngang
            for (String theme : List.of(AppSettingsService.THEME_DARK, AppSettingsService.THEME_LIGHT)) {
                for (String lang : List.of("vi", "en")) {
                    runOnFxThread(() -> {
                        container.getThemeManager().setTheme(theme);
                        container.getLocalizationManager().setLanguage(lang);
                        Parent root = scene.getRoot();
                        root.applyCss();
                        root.layout();

                        String expectedCss = AppSettingsService.THEME_DARK.equals(theme)
                                ? ThemeManager.DARK_THEME_STYLESHEET
                                : ThemeManager.LIGHT_THEME_STYLESHEET;
                        assertTrue(scene.getStylesheets().stream().anyMatch(url -> url.endsWith(expectedCss)));

                        FlowPane folderBar = (FlowPane) root.lookup("#folderFilterBar");
                        assertNotNull(folderBar);
                        assertTrue(folderBar.isVisible());
                        Bounds barBounds = folderBar.localToScene(folderBar.getLayoutBounds());
                        assertTrue(barBounds.getMaxX() <= 1280.0,
                                "Folder filter bar must not overflow 1280px viewport in " + lang + "/" + theme);

                        ToggleButton allBtn = (ToggleButton) root.lookup("#folderFilterAllButton");
                        ToggleButton uncatBtn = (ToggleButton) root.lookup("#folderFilterUncategorizedButton");
                        Button newFolderBtn = (Button) root.lookup("#newFolderButton");
                        assertEquals("vi".equals(lang) ? "Tất cả bộ thẻ (1)" : "All Decks (1)", allBtn.getText());
                        assertEquals("vi".equals(lang) ? "Chưa phân loại (0)" : "Uncategorized (0)", uncatBtn.getText());
                        assertEquals("vi".equals(lang) ? "Thư mục mới" : "New Folder", newFolderBtn.getText());

                        Button overflowBtn = (Button) root.lookup("#deckOverflowButton-" + enDeck.id());
                        assertNotNull(overflowBtn);
                        MenuItem manageItem = overflowBtn.getContextMenu().getItems().stream()
                                .filter(item -> ("deckOverflowManageFolders-" + enDeck.id()).equals(item.getId()))
                                .findFirst()
                                .orElseThrow();
                        assertEquals(
                                "vi".equals(lang) ? "Quản lý thư mục..." : "Manage Folders...",
                                manageItem.getText()
                        );
                        return null;
                    });
                }
            }
        }
    }

    private static void waitUntil(Callable<Boolean> condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(12);
        while (System.nanoTime() < deadline) {
            if (Boolean.TRUE.equals(condition.call())) {
                return;
            }
            Thread.sleep(35);
        }
        assertTrue(Boolean.TRUE.equals(condition.call()), "Timed out waiting for expected UI state");
    }

    private static <T> T runOnFxThread(Callable<T> action) throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<T> result = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();

        Platform.runLater(() -> {
            try {
                result.set(action.call());
            } catch (Throwable throwable) {
                failure.set(throwable);
            } finally {
                latch.countDown();
            }
        });

        assertTrue(latch.await(20, TimeUnit.SECONDS), "Timed out waiting for FX Application Thread");
        if (failure.get() != null) {
            if (failure.get() instanceof Exception exception) {
                throw exception;
            }
            if (failure.get() instanceof Error error) {
                throw error;
            }
            throw new RuntimeException(failure.get());
        }
        return result.get();
    }
}
