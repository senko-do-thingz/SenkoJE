package com.senkoje.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.app.ApplicationContainer;
import com.senkoje.domain.model.RadicalMasteryStatus;
import com.senkoje.domain.model.RadicalPosition;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.infrastructure.config.AppDataPathResolver;
import com.senkoje.presentation.controller.MainShellController;
import com.senkoje.presentation.controller.RadicalsController;
import com.senkoje.presentation.controller.RadicalsController.ViewMode;
import com.senkoje.presentation.navigation.NavigationSection;
import com.senkoje.presentation.theme.ThemeManager;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.SnapshotParameters;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Kiểm thử giao diện JavaFX cho màn hình 214 Bộ thủ Khang Hy ở cả Chế độ tối và Chế độ sáng,
 * xác minh chuyển tab Bento <-> Giải phẫu 7 vị trí, nhấp sơ đồ thu nhỏ, chọn bộ thủ và quy tắc ngôn ngữ JA/EN.
 */
class RadicalsViewUiTest {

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
    void shouldLoadRadicalsViewSwitchTabsFilterByMiniDiagramAndRespectLanguageRule(@TempDir Path tempDir)
            throws Exception {
        Path dbPath = tempDir.resolve("radicals-ui.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            // Tạo một vài tiến độ mẫu để hiển thị trực quan cả vòng tròn Bento lẫn thanh Đang mở gần đây
            container.getRadicalService().setStatus(85, RadicalMasteryStatus.MASTERED);
            container.getRadicalService().setStatus(75, RadicalMasteryStatus.MASTERED);
            container.getRadicalService().setStatus(9, RadicalMasteryStatus.MASTERED);
            container.getRadicalService().setStatus(30, RadicalMasteryStatus.MASTERED);
            container.getRadicalService().setStatus(61, RadicalMasteryStatus.LEARNING);
            container.getRadicalService().setStatus(86, RadicalMasteryStatus.LEARNING);
            for (int num : new int[]{85, 75, 61, 9, 30, 86}) {
                container.getRadicalService().recordViewed(num);
            }

            AtomicReference<MainShellController> shellRef = new AtomicReference<>();
            AtomicReference<Parent> shellRootRef = new AtomicReference<>();
            AtomicReference<Scene> sceneRef = new AtomicReference<>();

            runOnFxThread(() -> {
                MainShellController shell = new MainShellController(container);
                FXMLLoader loader = new FXMLLoader(MainShellController.class.getResource("/fxml/main-shell.fxml"));
                loader.setControllerFactory(type -> shell);
                Parent root = loader.load();
                Scene scene = new Scene(root, 1280, 720);
                container.getThemeManager().registerScene(scene);

                shellRef.set(shell);
                shellRootRef.set(root);
                sceneRef.set(scene);

                // Ở chế độ học tiếng Nhật (JA), nút 214 Bộ thủ phải hiển thị trên thanh bên
                Button navRadicals = (Button) root.lookup("#navRadicalsButton");
                assertNotNull(navRadicals);
                assertTrue(navRadicals.isVisible());
                assertTrue(navRadicals.isManaged());

                shell.navigateTo(NavigationSection.RADICALS);
                assertEquals(NavigationSection.RADICALS, shell.getActiveSection());
                root.applyCss();
                root.layout();
                return null;
            });

            // Đợi tác vụ nền nạp xong dữ liệu 214 bộ thủ
            waitForFxCondition(() -> {
                Label masteryPill = (Label) shellRootRef.get().lookup("#masterySummaryPill");
                return masteryPill != null && masteryPill.getText() != null && masteryPill.getText().contains("4 / 214");
            });

            // Chụp ảnh Bento Dark Mode nếu bật cờ xuất ảnh kiểm chứng
            captureScreenshotIfRequested(sceneRef.get(), "radicals_bento_dark.png");

            // Chuyển sang tab Giải phẫu 7 vị trí
            runOnFxThread(() -> {
                Button anatomyTab = (Button) shellRootRef.get().lookup("#anatomyTabButton");
                assertNotNull(anatomyTab);
                anatomyTab.fire();
                shellRootRef.get().applyCss();
                shellRootRef.get().layout();
                return null;
            });

            waitForFxCondition(() -> {
                FlowPane grid = (FlowPane) shellRootRef.get().lookup("#anatomyGridPane");
                return grid != null && !grid.getChildren().isEmpty();
            });

            // Xác minh công thức ghép chữ, nhãn Nyō và thẻ được chọn đầu tiên (#9 Nhân) hiển thị ngay trên cùng
            runOnFxThread(() -> {
                VBox formulasList = (VBox) shellRootRef.get().lookup("#formulasListBox");
                assertNotNull(formulasList);
                assertFalse(formulasList.getChildren().isEmpty(), "Phải hiển thị công thức ghép chữ");

                Node nyoMini = shellRootRef.get().lookup("#miniDiagram_NYO");
                assertNotNull(nyoMini, "Phải có sơ đồ thu nhỏ NYO");
                assertTrue(nyoMini instanceof VBox v && v.getChildren().stream()
                        .anyMatch(child -> child instanceof Label lbl && "Nyō".equals(lbl.getText())),
                        "Nhãn sơ đồ thu nhỏ phải viết đúng chính tả Nyō");

                Node firstHenCard = shellRootRef.get().lookup("#anatomyCard_9");
                assertNotNull(firstHenCard, "Thẻ đầu tiên của vị trí Hen (#9) phải hiển thị");
                assertTrue(firstHenCard.getStyleClass().contains("radical-grid-card-selected"),
                        "Thẻ đầu tiên hiển thị trên lưới phải được chọn sẵn với viền hồng");
                return null;
            });

            captureScreenshotIfRequested(sceneRef.get(), "radicals_anatomy_dark.png");

            // Chuyển sang tab 3: Theo số nét (Dark Mode) và kiểm tra đồng bộ tiến độ 100% giữa 3 tab
            runOnFxThread(() -> {
                Button byStrokeTab = (Button) shellRootRef.get().lookup("#byStrokeTabButton");
                assertNotNull(byStrokeTab);
                byStrokeTab.fire();
                shellRootRef.get().applyCss();
                shellRootRef.get().layout();
                return null;
            });

            waitForFxCondition(() -> {
                Node group1 = shellRootRef.get().lookup("#strokeGroup_1");
                Node group17 = shellRootRef.get().lookup("#strokeGroup_17");
                return group1 != null && group17 != null;
            });

            captureScreenshotIfRequested(sceneRef.get(), "radicals_strokes_dark.png");

            // Nhấn nút đánh dấu cả 6 bộ 1 nét là đã học -> xác minh thanh tiêu đề và Bento cập nhật ngay lập tức
            runOnFxThread(() -> {
                Button markGroup1 = (Button) shellRootRef.get().lookup("#strokeGroupToggle_1");
                assertNotNull(markGroup1);
                markGroup1.fire();
                return null;
            });

            waitForFxCondition(() -> {
                Label masteryPill = (Label) shellRootRef.get().lookup("#masterySummaryPill");
                Label group1Prog = (Label) shellRootRef.get().lookup("#strokeGroupProgress_1");
                return masteryPill != null && masteryPill.getText().contains("10 / 214")
                        && group1Prog != null && group1Prog.getText().contains("6 / 6");
            });

            // Quay lại tab Giải phẫu để kiểm tra sơ đồ thu nhỏ KANMURI
            runOnFxThread(() -> {
                Button anatomyTab = (Button) shellRootRef.get().lookup("#anatomyTabButton");
                anatomyTab.fire();
                shellRootRef.get().applyCss();
                shellRootRef.get().layout();
                return null;
            });

            // Nhấp vào sơ đồ thu nhỏ KANMURI (Trên đầu) và xác minh lưới lọc sang vị trí KANMURI
            runOnFxThread(() -> {
                Node kanmuriMini = shellRootRef.get().lookup("#miniDiagram_KANMURI");
                assertNotNull(kanmuriMini, "Phải có sơ đồ thu nhỏ KANMURI");
                kanmuriMini.fireEvent(new javafx.scene.input.MouseEvent(
                        javafx.scene.input.MouseEvent.MOUSE_CLICKED,
                        10, 10, 10, 10,
                        javafx.scene.input.MouseButton.PRIMARY, 1,
                        false, false, false, false,
                        true, false, false, true, false, false, null
                ));
                return null;
            });

            waitForFxCondition(() -> {
                Label heading = (Label) shellRootRef.get().lookup("#anatomyGridHeadingLabel");
                return heading != null && heading.getText() != null && heading.getText().contains("Kanmuri");
            });

            // Chuyển sang Light Mode và xác minh tải sạch cả 2 tab
            runOnFxThread(() -> {
                container.getThemeManager().setTheme("light");
                assertTrue(sceneRef.get().getStylesheets().stream()
                        .anyMatch(url -> url.endsWith(ThemeManager.LIGHT_THEME_STYLESHEET)));
                // Chọn lại HEN để ảnh đối chiếu Dark/Light nhất quán
                Node henMini = shellRootRef.get().lookup("#miniDiagram_HEN");
                if (henMini != null) {
                    henMini.fireEvent(new javafx.scene.input.MouseEvent(
                            javafx.scene.input.MouseEvent.MOUSE_CLICKED,
                            10, 10, 10, 10,
                            javafx.scene.input.MouseButton.PRIMARY, 1,
                            false, false, false, false,
                            true, false, false, true, false, false, null
                    ));
                }
                return null;
            });

            waitForFxCondition(() -> {
                Label heading = (Label) shellRootRef.get().lookup("#anatomyGridHeadingLabel");
                return heading != null && heading.getText() != null && heading.getText().contains("Hen");
            });

            captureScreenshotIfRequested(sceneRef.get(), "radicals_anatomy_light.png");

            // Chụp tab Theo số nét ở Light Mode
            runOnFxThread(() -> {
                Button byStrokeTab = (Button) shellRootRef.get().lookup("#byStrokeTabButton");
                byStrokeTab.fire();
                shellRootRef.get().applyCss();
                shellRootRef.get().layout();
                return null;
            });
            Thread.sleep(150);
            captureScreenshotIfRequested(sceneRef.get(), "radicals_strokes_light.png");

            // Quay lại tab Tổng quan ở Light Mode và xác minh số lượng đã thuộc (10 / 214) đồng bộ từ Theo số nét
            runOnFxThread(() -> {
                Button overviewTab = (Button) shellRootRef.get().lookup("#overviewTabButton");
                overviewTab.fire();
                Label masteredVal = (Label) shellRootRef.get().lookup("#masteredCountValueLabel");
                assertNotNull(masteredVal);
                assertEquals("10", masteredVal.getText());
                return null;
            });
            Thread.sleep(180);
            captureScreenshotIfRequested(sceneRef.get(), "radicals_bento_light.png");

            // Kiểm tra quy tắc ngôn ngữ: khi đổi sang học Tiếng Anh (EN), mục 214 Bộ thủ tự ẩn và điều hướng về Tổng quan
            runOnFxThread(() -> {
                container.getAppSettingsService().setLearningLanguage(TargetLanguage.EN);
                return null;
            });

            waitForFxCondition(() -> {
                Button navRadicals = (Button) shellRootRef.get().lookup("#navRadicalsButton");
                return navRadicals != null && !navRadicals.isVisible() && !navRadicals.isManaged()
                        && shellRef.get().getActiveSection() == NavigationSection.DASHBOARD;
            });

            // Xác minh riêng RadicalsController trực tiếp (FXML + trạng thái khởi tạo)
            runOnFxThread(() -> {
                RadicalsController standalone = new RadicalsController(
                        container.getRadicalService(),
                        container.getKanjiLookupService(),
                        container.getDeckService(),
                        container.getCardService(),
                        container.getLocalizationManager(),
                        container.getThemeManager(),
                        container.getBackgroundTaskExecutor()
                );
                FXMLLoader fxml = new FXMLLoader(RadicalsController.class.getResource("/fxml/radicals-view.fxml"));
                fxml.setControllerFactory(type -> standalone);
                Parent view = fxml.load();
                assertNotNull(view);
                assertEquals(ViewMode.OVERVIEW, standalone.getActiveViewMode());
                standalone.handleShowAnatomyTab();
                assertEquals(ViewMode.ANATOMY, standalone.getActiveViewMode());
                standalone.selectAnatomyPosition(RadicalPosition.KAMAE);
                assertEquals(RadicalPosition.KAMAE, standalone.getActiveAnatomyPosition());
                return null;
            });
        }
    }

    private void captureScreenshotIfRequested(Scene scene, String fileName) throws Exception {
        if (!Boolean.getBoolean("senkoje.captureRadicalsScreenshots")) {
            return;
        }
        Path outDir = Path.of("reports", "v1.2.0", "screenshots", "radicals");
        Files.createDirectories(outDir);
        Path target = outDir.resolve(fileName);

        runOnFxThread(() -> {
            scene.getRoot().applyCss();
            scene.getRoot().layout();
            WritableImage fxImage = scene.getRoot().snapshot(new SnapshotParameters(), null);
            int width = (int) Math.ceil(fxImage.getWidth());
            int height = (int) Math.ceil(fxImage.getHeight());
            BufferedImage buffered = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
            PixelReader reader = fxImage.getPixelReader();
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    buffered.setRGB(x, y, reader.getArgb(x, y));
                }
            }
            ImageIO.write(buffered, "png", target.toFile());
            return null;
        });
    }

    private static void waitForFxCondition(Callable<Boolean> condition) throws Exception {
        long deadline = System.currentTimeMillis() + 8000L;
        while (System.currentTimeMillis() < deadline) {
            if (Boolean.TRUE.equals(runOnFxThread(condition))) {
                return;
            }
            Thread.sleep(60L);
        }
        assertTrue(Boolean.TRUE.equals(runOnFxThread(condition)), "Condition did not become true within timeout");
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

        assertTrue(latch.await(15, TimeUnit.SECONDS), "Timed out waiting for JavaFX thread");
        if (failure.get() != null) {
            if (failure.get() instanceof Exception ex) {
                throw ex;
            }
            throw new AssertionError(failure.get());
        }
        return result.get();
    }
}
