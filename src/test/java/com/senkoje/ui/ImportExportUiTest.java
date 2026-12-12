package com.senkoje.ui;

import com.senkoje.app.ApplicationContainer;
import com.senkoje.domain.model.Card;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.DefinitionLanguage;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.infrastructure.config.AppDataPathResolver;
import com.senkoje.infrastructure.importer.DuplicateStrategy;
import com.senkoje.infrastructure.importer.ImportPreviewItem;
import com.senkoje.presentation.controller.ImportExportController;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Kiểm thử tích hợp giao diện cho màn hình Nhập và Xuất dữ liệu ImportExportController.
 */
class ImportExportUiTest {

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
    @DisplayName("Nạp thành công màn hình Nhập Xuất, liên kết đa ngôn ngữ, bảng xem trước và các nút thao tác")
    void shouldInitializeImportExportUiAndHandlePreview(@TempDir Path tempDir) throws Exception {
        Path dbPath = tempDir.resolve("import-export-ui.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            Deck testDeck = container.getDeckService().createDeck(
                    "Từ vựng N5 Mẫu",
                    TargetLanguage.JA,
                    DefinitionLanguage.VI,
                    ProficiencyLevel.JLPT_N5,
                    "Mô tả bộ thẻ mẫu"
            );

            AtomicReference<ImportExportController> controllerRef = new AtomicReference<>();
            AtomicReference<Parent> rootRef = new AtomicReference<>();
            AtomicReference<Scene> sceneRef = new AtomicReference<>();

            runOnFxThread(() -> {
                ImportExportController controller = new ImportExportController(
                        container.getDeckService(),
                        container.getCardService(),
                        container.getDeckRepository(),
                        container.getCardRepository(),
                        container.getDeckJsonExporter(),
                        container.getVocabularyCsvExporter(),
                        container.getDeckJsonImporter(),
                        container.getVocabularyCsvImporter(),
                        container.getAtomicDeckImporter(),
                        container.getAnkiApkgImporter(),
                        container.getSqliteBackupService(),
                        container.getLocalizationManager(),
                        container.getThemeManager(),
                        container.getBackgroundTaskExecutor()
                );
                FXMLLoader loader = new FXMLLoader(
                        ImportExportController.class.getResource("/fxml/import-export-view.fxml"));
                loader.setControllerFactory(type -> controller);
                Parent root = loader.load();
                Scene scene = new Scene(root, 1200, 800);
                container.getThemeManager().registerScene(scene);
                root.applyCss();
                root.layout();

                controllerRef.set(controller);
                rootRef.set(root);
                sceneRef.set(scene);
                return null;
            });

            Parent root = rootRef.get();
            Scene scene = sceneRef.get();
            ImportExportController controller = controllerRef.get();
            assertNotNull(root);
            assertNotNull(scene);
            assertNotNull(controller);

            // Kiểm tra các phần tử giao diện chính hiện diện
            Label titleLabel = (Label) root.lookup("#titleLabel");
            assertNotNull(titleLabel);
            assertFalse(titleLabel.getText().isBlank());

            TextField filePathField = (TextField) root.lookup("#filePathField");
            assertNotNull(filePathField);
            assertEquals("Chọn tệp .json, .csv hoặc .apkg...", filePathField.getPromptText());

            Button previewButton = (Button) root.lookup("#previewButton");
            assertNotNull(previewButton);

            Button confirmImportButton = (Button) root.lookup("#confirmImportButton");
            assertNotNull(confirmImportButton);
            assertTrue(confirmImportButton.isDisable(), "Nút xác nhận nhập phải bị vô hiệu khi chưa có dữ liệu xem trước");

            @SuppressWarnings("unchecked")
            ComboBox<ImportExportController.DeckChoice> targetDeckComboBox =
                    (ComboBox<ImportExportController.DeckChoice>) root.lookup("#targetDeckComboBox");
            @SuppressWarnings("unchecked")
            ComboBox<ImportExportController.DuplicateStrategyChoice> duplicateStrategyComboBox =
                    (ComboBox<ImportExportController.DuplicateStrategyChoice>) root.lookup("#duplicateStrategyComboBox");
            @SuppressWarnings("unchecked")
            ComboBox<ImportExportController.ExportFormatChoice> exportFormatComboBox =
                    (ComboBox<ImportExportController.ExportFormatChoice>) root.lookup("#exportFormatComboBox");
            Label previewSummaryLabel = (Label) root.lookup("#previewSummaryLabel");
            @SuppressWarnings("unchecked")
            TableView<ImportPreviewItem> previewTable = (TableView<ImportPreviewItem>) root.lookup("#previewTable");
            assertNotNull(targetDeckComboBox);
            assertNotNull(duplicateStrategyComboBox);
            assertNotNull(exportFormatComboBox);
            assertNotNull(previewSummaryLabel);
            assertNotNull(previewTable);
            assertEquals(8, previewTable.getColumns().size(), "Bảng xem trước phải có đủ 8 cột");

            // Chuẩn bị tệp CSV mẫu có đủ 3 trạng thái: hợp lệ, trùng lặp và lỗi
            Path csvPath = tempDir.resolve("live-i18n-preview.csv");
            Files.writeString(csvPath, """
                    term,reading,meaning,card_type,proficiency_level,example_sentence,example_sentence_reading,example_sentence_meaning,notes,tags
                    食べる,たべる,ăn,VOCABULARY,N5,朝ご飯を食べる。,,Ăn bữa sáng.,,
                    食べる,たべる,ăn (trùng),VOCABULARY,N5,,,,,
                    ,のむ,thiếu từ vựng,VOCABULARY,N5,,,,,
                    """, StandardCharsets.UTF_8);

            // Chọn các giá trị không mặc định trong ComboBox và chạy xem trước
            runOnFxThread(() -> {
                duplicateStrategyComboBox.getSelectionModel().select(1); // OVERWRITE
                exportFormatComboBox.getSelectionModel().select(1); // CSV
                controller.selectSourceFile(csvPath);
                controller.handlePreview();
                return null;
            });

            waitUntil(5000, () -> previewSummaryLabel.isVisible() && previewTable.getItems().size() == 3);

            // Xác nhận trạng thái tiếng Việt ban đầu khi đã tải dữ liệu xem trước
            runOnFxThread(() -> {
                root.applyCss();
                root.layout();
                scene.snapshot(null);
                return null;
            });
            assertEquals("Nhập & Xuất dữ liệu", titleLabel.getText());
            assertEquals("Chọn tệp .json, .csv hoặc .apkg...", filePathField.getPromptText());
            assertEquals("Tạo bộ thẻ mới (từ thông tin trong tệp)", targetDeckComboBox.getButtonCell().getText());
            assertEquals(DuplicateStrategy.OVERWRITE, duplicateStrategyComboBox.getValue().strategy());
            assertEquals("Cập nhật ghi đè lên thẻ cũ", duplicateStrategyComboBox.getButtonCell().getText());
            assertEquals(ImportExportController.ExportFormat.CSV, exportFormatComboBox.getValue().format());
            assertEquals("Danh sách từ vựng CSV chuẩn (.csv)", exportFormatComboBox.getButtonCell().getText());
            assertEquals("Tổng số: 3 | Hợp lệ: 1 | Trùng lặp: 1 | Lỗi: 1", previewSummaryLabel.getText());
            assertBadgeText(previewTable, ".status-badge-valid", "Hợp lệ");
            assertBadgeText(previewTable, ".status-badge-duplicate", "Trùng lặp");
            assertBadgeText(previewTable, ".status-badge-invalid", "Lỗi");

            // Chuyển đổi ngôn ngữ trực tiếp sang tiếng Anh và xác nhận toàn bộ giao diện cập nhật mà không mất trạng thái
            runOnFxThread(() -> {
                container.getLocalizationManager().setLanguage("en");
                root.applyCss();
                root.layout();
                scene.snapshot(null);
                return null;
            });
            assertEquals("Import & Export", titleLabel.getText());
            assertEquals("Choose a .json, .csv, or .apkg file...", filePathField.getPromptText());
            assertTrue(targetDeckComboBox.getValue().isNewDeck());
            assertEquals("Create New Deck (from file metadata)", targetDeckComboBox.getButtonCell().getText());
            assertEquals(DuplicateStrategy.OVERWRITE, duplicateStrategyComboBox.getValue().strategy());
            assertEquals("Overwrite existing cards", duplicateStrategyComboBox.getButtonCell().getText());
            assertEquals(ImportExportController.ExportFormat.CSV, exportFormatComboBox.getValue().format());
            assertEquals("Standard Vocabulary CSV (.csv)", exportFormatComboBox.getButtonCell().getText());
            assertEquals("Total: 3 | Valid: 1 | Duplicates: 1 | Errors: 1", previewSummaryLabel.getText());
            assertEquals(3, previewTable.getItems().size(), "Các dòng xem trước phải được giữ nguyên khi đổi ngôn ngữ");
            assertBadgeText(previewTable, ".status-badge-valid", "Valid");
            assertBadgeText(previewTable, ".status-badge-duplicate", "Duplicate");
            assertBadgeText(previewTable, ".status-badge-invalid", "Error");

            // Chuyển trực tiếp về tiếng Việt và xác nhận cập nhật ngược lại thành công
            runOnFxThread(() -> {
                container.getLocalizationManager().setLanguage("vi");
                root.applyCss();
                root.layout();
                scene.snapshot(null);
                return null;
            });
            assertEquals("Nhập & Xuất dữ liệu", titleLabel.getText());
            assertEquals("Chọn tệp .json, .csv hoặc .apkg...", filePathField.getPromptText());
            assertTrue(targetDeckComboBox.getValue().isNewDeck());
            assertEquals("Tạo bộ thẻ mới (từ thông tin trong tệp)", targetDeckComboBox.getButtonCell().getText());
            assertEquals(DuplicateStrategy.OVERWRITE, duplicateStrategyComboBox.getValue().strategy());
            assertEquals("Cập nhật ghi đè lên thẻ cũ", duplicateStrategyComboBox.getButtonCell().getText());
            assertEquals(ImportExportController.ExportFormat.CSV, exportFormatComboBox.getValue().format());
            assertEquals("Danh sách từ vựng CSV chuẩn (.csv)", exportFormatComboBox.getButtonCell().getText());
            assertEquals("Tổng số: 3 | Hợp lệ: 1 | Trùng lặp: 1 | Lỗi: 1", previewSummaryLabel.getText());
            assertEquals(3, previewTable.getItems().size());
            assertBadgeText(previewTable, ".status-badge-valid", "Hợp lệ");
            assertBadgeText(previewTable, ".status-badge-duplicate", "Trùng lặp");
            assertBadgeText(previewTable, ".status-badge-invalid", "Lỗi");
        }
    }

    private static void assertBadgeText(TableView<?> table, String styleSelector, String expectedText) {
        Set<Node> badges = table.lookupAll(styleSelector);
        assertFalse(badges.isEmpty(), "Phải tìm thấy huy hiệu trạng thái " + styleSelector);
        for (Node node : badges) {
            assertTrue(node instanceof Label);
            assertEquals(expectedText, ((Label) node).getText());
        }
    }

    private static void waitUntil(long timeoutMs, Callable<Boolean> condition) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            AtomicReference<Boolean> matched = new AtomicReference<>(false);
            runOnFxThread(() -> {
                matched.set(Boolean.TRUE.equals(condition.call()));
                return null;
            });
            if (Boolean.TRUE.equals(matched.get())) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("Điều kiện chờ trên giao diện JavaFX đã hết thời gian");
    }

    private static void runOnFxThread(Callable<Void> action) throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Platform.runLater(() -> {
            try {
                action.call();
            } catch (Throwable t) {
                failure.set(t);
            } finally {
                latch.countDown();
            }
        });
        assertTrue(latch.await(10, TimeUnit.SECONDS), "JavaFX operation timed out");
        if (failure.get() != null) {
            throw new AssertionError("Action failed on JavaFX thread", failure.get());
        }
    }
}
