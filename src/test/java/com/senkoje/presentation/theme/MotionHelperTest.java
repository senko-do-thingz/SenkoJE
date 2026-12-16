package com.senkoje.presentation.theme;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URL;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressBar;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Kiểm thử đơn vị cho MotionHelper, VectorIconHelper và khả năng nạp stylesheet Hanami Studio
 * (Dark Mode và Light Mode) an toàn, không bị kẹt trạng thái hiển thị khi kích hoạt liên tục.
 */
class MotionHelperTest {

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
    void shouldCreateVectorIconsForEveryIconVariantAndKpiBadge() throws Exception {
        runOnFxThread(() -> {
            for (VectorIconHelper.Icon icon : VectorIconHelper.Icon.values()) {
                Node node = VectorIconHelper.createIcon(icon, 16.0);
                assertNotNull(node, "Icon node must not be null for " + icon);
            }
            StackPane badge = VectorIconHelper.createKpiIconBadge(
                    VectorIconHelper.Icon.DECKS, "kpi-icon-sakura", "vector-icon-sakura");
            assertNotNull(badge);
            assertTrue(badge.getStyleClass().contains("kpi-icon-badge"));
            assertTrue(badge.getStyleClass().contains("kpi-icon-sakura"));
            return null;
        });
    }

    @Test
    void shouldCancelAndResetCleanlyUnderRapidRetriggers() throws Exception {
        VBox box = runOnFxThread(() -> {
            VBox node = new VBox();
            // Kích hoạt liên tục nhiều hiệu ứng khác nhau trên cùng một Node
            MotionHelper.animateScreenEnter(node);
            MotionHelper.animateContentSwap(node);
            MotionHelper.animateDialogOpen(node);
            MotionHelper.animateCardAdvance(node);
            MotionHelper.animateCelebration(node);
            MotionHelper.cancelAndReset(node);

            assertEquals(1.0, node.getOpacity(), 1e-6);
            assertEquals(0.0, node.getTranslateX(), 1e-6);
            assertEquals(0.0, node.getTranslateY(), 1e-6);
            assertEquals(1.0, node.getScaleX(), 1e-6);
            assertEquals(1.0, node.getScaleY(), 1e-6);
            return node;
        });

        // Kiểm tra hiệu ứng lật thẻ chạy hoàn tất và gọi bước đổi mặt ở giữa
        AtomicBoolean swapped = new AtomicBoolean(false);
        runOnFxThread(() -> {
            MotionHelper.animateFlashcardFlip(box, () -> swapped.set(true));
            return null;
        });

        long deadline = System.currentTimeMillis() + 3000L;
        while (!swapped.get() && System.currentTimeMillis() < deadline) {
            Thread.sleep(25);
        }
        assertTrue(swapped.get(), "Flashcard midpoint swap must run");

        // Chờ hiệu ứng hoàn tất và xác minh không bị kẹt trạng thái
        Thread.sleep(220);
        runOnFxThread(() -> {
            assertEquals(1.0, box.getOpacity(), 1e-6);
            assertEquals(1.0, box.getScaleX(), 1e-6);
            assertEquals(1.0, box.getScaleY(), 1e-6);
            assertEquals(0.0, box.getTranslateY(), 1e-6);
            return null;
        });
    }

    @Test
    void shouldAnimateProgressBarAndSidebarWidthSafely() throws Exception {
        runOnFxThread(() -> {
            ProgressBar bar = new ProgressBar(0.0);
            MotionHelper.animateProgressBar(bar, 0.75);
            MotionHelper.cancelAndReset(bar);

            VBox sidebar = new VBox();
            sidebar.setPrefWidth(232.0);
            MotionHelper.animateSidebarWidth(sidebar, 72.0, null);
            MotionHelper.animateSidebarWidth(sidebar, 232.0, null);
            MotionHelper.cancelAndReset(sidebar);

            MotionHelper.animateStaggeredEntrance(List.of(bar, sidebar));
            MotionHelper.cancelAndReset(bar);
            MotionHelper.cancelAndReset(sidebar);
            assertEquals(1.0, sidebar.getOpacity(), 1e-6);
            return null;
        });
    }

    @Test
    void shouldLoadBothHanamiDarkAndLightStylesheetsCleanly() throws Exception {
        URL darkUrl = getClass().getResource(ThemeManager.DARK_THEME_STYLESHEET);
        URL lightUrl = getClass().getResource(ThemeManager.LIGHT_THEME_STYLESHEET);
        assertNotNull(darkUrl, "dark-theme.css must exist");
        assertNotNull(lightUrl, "light-theme.css must exist");

        runOnFxThread(() -> {
            StackPane root = new StackPane();
            Scene scene = new Scene(root, 800, 600);
            ThemeManager themeManager = new ThemeManager("dark");
            themeManager.registerScene(scene);
            assertFalse(scene.getStylesheets().isEmpty());
            root.applyCss();

            themeManager.setTheme("light");
            assertTrue(scene.getStylesheets().stream().anyMatch(s -> s.endsWith("light-theme.css")));
            root.applyCss();

            themeManager.setTheme("dark");
            assertTrue(scene.getStylesheets().stream().anyMatch(s -> s.endsWith("dark-theme.css")));
            root.applyCss();
            return null;
        });
    }

    @Test
    void shouldInstallSmoothDropdownAndContextMenuIdempotentlyAndFinishCleanly() throws Exception {
        ComboBox<String> comboBox = runOnFxThread(() -> {
            ComboBox<String> box = new ComboBox<>();
            box.getItems().setAll("N5", "N4", "N3");
            box.setValue("N5");
            box.setConverter(new StringConverter<>() {
                @Override
                public String toString(String value) {
                    return value == null ? "" : "JLPT " + value;
                }

                @Override
                public String fromString(String string) {
                    return string;
                }
            });

            ContextMenu menu = new ContextMenu(new MenuItem("Edit"), new MenuItem("Delete"));
            box.setContextMenu(menu);

            VBox root = new VBox(box);
            new Scene(root, 400, 300);
            root.applyCss();
            root.layout();

            // Kiểm tra tính idempotent khi gắn nhiều lần và duyệt theo cây con
            MotionHelper.installSmoothDropdown(box);
            MotionHelper.installSmoothDropdown(box);
            MotionHelper.installSmoothContextMenu(menu);
            MotionHelper.installSmoothContextMenu(menu);
            MotionHelper.installSmoothDropdownsInSubtree(root);

            assertEquals("JLPT N5", box.getConverter().toString(box.getValue()),
                    "Existing StringConverter must remain intact");
            assertEquals(240.0, MotionHelper.DROPDOWN_ANIMATION_MS, 1e-6,
                    "Dropdown animation duration must use smooth 240ms timing");
            assertEquals(220.0, MotionHelper.CONTEXT_MENU_ANIMATION_MS, 1e-6,
                    "ContextMenu animation duration must use smooth 220ms timing");

            // Kích hoạt xoay mũi tên mở (0 -> 180)
            MotionHelper.animateDropdownArrow(box, true);
            return box;
        });

        Thread.sleep(380);

        VBox[] popupNodes = runOnFxThread(() -> {
            Node arrow = comboBox.lookup(".arrow-button > .arrow");
            if (arrow == null) {
                arrow = comboBox.lookup(".arrow");
            }
            assertNotNull(arrow, "ComboBox arrow node must exist after layout");
            assertEquals(180.0, arrow.getRotate(), 1e-2, "Arrow must rotate to 180 degrees when shown");

            // Đóng lại về 0 độ
            MotionHelper.animateDropdownArrow(comboBox, false);

            // Chạy hiệu ứng trượt hiện popup cho cả ComboBox (240ms) và ContextMenu (220ms)
            VBox comboPopup = new VBox();
            VBox contextPopup = new VBox();
            MotionHelper.animatePopupReveal(comboPopup, MotionHelper.DROPDOWN_ANIMATION_MS, 0.92);
            MotionHelper.animatePopupReveal(contextPopup, MotionHelper.CONTEXT_MENU_ANIMATION_MS, 0.94);
            return new VBox[] { comboPopup, contextPopup };
        });

        Thread.sleep(380);

        runOnFxThread(() -> {
            Node arrow = comboBox.lookup(".arrow-button > .arrow");
            if (arrow == null) {
                arrow = comboBox.lookup(".arrow");
            }
            assertNotNull(arrow);
            assertEquals(0.0, arrow.getRotate(), 1e-2, "Arrow must return to 0 degrees when hidden");

            for (VBox popupNode : popupNodes) {
                assertEquals(1.0, popupNode.getOpacity(), 1e-6);
                assertEquals(0.0, popupNode.getTranslateY(), 1e-6);
                assertEquals(1.0, popupNode.getScaleY(), 1e-6);
            }
            return null;
        });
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
        assertTrue(latch.await(15, TimeUnit.SECONDS), "Timed out waiting for FX Application Thread");
        if (failure.get() != null) {
            if (failure.get() instanceof Exception exception) {
                throw exception;
            }
            throw new AssertionError(failure.get());
        }
        return result.get();
    }
}
