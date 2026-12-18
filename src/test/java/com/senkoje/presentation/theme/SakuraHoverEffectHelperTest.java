package com.senkoje.presentation.theme;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.TableRow;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Background;
import javafx.scene.layout.BackgroundFill;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.RadialGradient;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Kiểm thử đơn vị cho SakuraHoverEffectHelper: xác minh vầng sáng hồng theo con trỏ không che khuất chữ,
 * viên thuốc trượt nền thanh bên nằm ở chỉ số 0 phía sau nút điều hướng, và đổi chủ đề xóa sạch nền đệm cũ.
 */
class SakuraHoverEffectHelperTest {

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
    void shouldApplyNonOccludingCursorGlowOnHoverAndResetOnExit() throws Exception {
        runOnFxThread(() -> {
            Label title = new Label("JLPT N5");
            VBox card = new VBox(title);
            card.getStyleClass().add("metric-card");
            card.setPrefSize(180, 96);

            StackPane root = new StackPane(card);
            Scene scene = new Scene(root, 400, 300);
            ThemeManager themeManager = new ThemeManager("dark");
            themeManager.registerScene(scene);

            SakuraHoverEffectHelper.installCursorGlow(card);
            root.applyCss();
            root.layout();

            // Mô phỏng di chuột vào và di chuyển trên thẻ
            Event.fireEvent(card, createMouseEvent(MouseEvent.MOUSE_ENTERED, 60, 36));
            Event.fireEvent(card, createMouseEvent(MouseEvent.MOUSE_MOVED, 90, 48));

            Background activeBg = card.getBackground();
            assertNotNull(activeBg, "Hover background with radial glow must be applied");
            assertTrue(
                    activeBg.getFills().stream().map(BackgroundFill::getFill).anyMatch(f -> f instanceof RadialGradient),
                    "Background must contain a cursor-centered RadialGradient fill"
            );

            // Đảm bảo văn bản phía trước không bao giờ bị che khuất hay mờ đi
            assertTrue(title.isVisible(), "Foreground label must remain visible");
            assertEquals(1.0, title.getOpacity(), 1e-6, "Foreground label opacity must remain 1.0");
            assertEquals(1, card.getChildren().size(), "No foreground overlay child may be inserted above text");

            // Mô phỏng rời chuột khỏi thẻ -> nền trả về null để CSS quản lý
            Event.fireEvent(card, createMouseEvent(MouseEvent.MOUSE_EXITED, 200, 120));
            assertNull(card.getBackground(), "Background must reset to null on MOUSE_EXITED");
            return null;
        });
    }

    @Test
    void shouldKeepSidebarHoverPillBehindNavButtonsAndTrackHoveredItem() throws Exception {
        runOnFxThread(() -> {
            Button navActive = new Button("Tổng quan");
            navActive.getStyleClass().addAll("nav-button", "nav-button-active");
            Button navDecks = new Button("Bộ thẻ");
            navDecks.getStyleClass().add("nav-button");
            Button navDict = new Button("Từ điển");
            navDict.getStyleClass().add("nav-button");

            VBox navList = new VBox(6, navActive, navDecks, navDict);
            Region pill = new Region();
            StackPane navHost = new StackPane(navList);

            SakuraHoverEffectHelper.installSidebarHoverPill(navHost, pill, List.of(navActive, navDecks, navDict));

            Scene scene = new Scene(navHost, 232, 400);
            ThemeManager themeManager = new ThemeManager("dark");
            themeManager.registerScene(scene);
            navHost.applyCss();
            navHost.layout();

            // Viên thuốc phải nằm ở chỉ số 0 phía sau toàn bộ nút và bỏ qua sự kiện chuột
            assertEquals(0, navHost.getChildren().indexOf(pill), "sidebarHoverPill must be at index 0 behind nav list");
            assertTrue(pill.isMouseTransparent(), "sidebarHoverPill must be mouseTransparent");
            assertFalse(pill.isManaged(), "sidebarHoverPill must be unmanaged");
            assertEquals(0.0, pill.getOpacity(), 1e-6);

            // Di chuột sang nút chưa kích hoạt -> viên thuốc hiện lên và bám theo vị trí nút
            Event.fireEvent(navDecks, createMouseEvent(MouseEvent.MOUSE_ENTERED, 40, 18));
            assertEquals(1.0, pill.getOpacity(), 1e-6, "sidebarHoverPill must become visible on inactive nav hover");
            double decksY = pill.getTranslateY();

            Event.fireEvent(navDict, createMouseEvent(MouseEvent.MOUSE_ENTERED, 40, 18));
            assertTrue(pill.getTranslateY() > decksY, "sidebarHoverPill must move downward to follow hovered item");

            // Di chuột lên nút đang kích hoạt -> viên thuốc ẩn đi
            Event.fireEvent(navActive, createMouseEvent(MouseEvent.MOUSE_ENTERED, 40, 18));
            assertEquals(0.0, pill.getOpacity(), 1e-6, "sidebarHoverPill must hide on active nav button");

            // Di chuột lại nút chưa kích hoạt rồi rời khỏi thanh bên -> viên thuốc ẩn đi
            Event.fireEvent(navDecks, createMouseEvent(MouseEvent.MOUSE_ENTERED, 40, 18));
            assertEquals(1.0, pill.getOpacity(), 1e-6);
            Event.fireEvent(navHost, createMouseEvent(MouseEvent.MOUSE_EXITED, -10, 10));
            assertEquals(0.0, pill.getOpacity(), 1e-6, "sidebarHoverPill must fade out on MOUSE_EXITED");
            return null;
        });
    }

    @Test
    void shouldResetCachedGlowBackgroundsCleanlyOnThemeSwitch() throws Exception {
        runOnFxThread(() -> {
            VBox card = new VBox(new Label("Dictionary Card"));
            card.getStyleClass().add("dictionary-list-card");
            card.setPrefSize(240, 80);

            StackPane contentHost = new StackPane(card);
            Region aura = SakuraHoverEffectHelper.installWorkspaceAmbientAura(contentHost);
            assertEquals(0, contentHost.getChildren().indexOf(aura), "cursorAmbientAura must be at index 0");
            assertTrue(aura.isMouseTransparent(), "cursorAmbientAura must be mouseTransparent");

            Scene scene = new Scene(contentHost, 600, 400);
            ThemeManager themeManager = new ThemeManager("dark");
            themeManager.registerScene(scene);
            SakuraHoverEffectHelper.bindThemeReset(themeManager);
            SakuraHoverEffectHelper.installCursorGlow(card);

            contentHost.applyCss();
            contentHost.layout();

            Event.fireEvent(card, createMouseEvent(MouseEvent.MOUSE_MOVED, 80, 30));
            assertNotNull(card.getBackground(), "Dark mode cursor glow must be active");

            // Chuyển từ Dark sang Light -> xóa sạch nền đệm cũ ngay lập tức
            themeManager.setTheme("light");
            assertNull(card.getBackground(), "Cached dark background must be cleared immediately on theme switch");

            // Chuyển lại Light -> Dark sau khi di chuột ở Light Mode
            contentHost.applyCss();
            contentHost.layout();
            Event.fireEvent(card, createMouseEvent(MouseEvent.MOUSE_MOVED, 90, 35));
            assertNotNull(card.getBackground(), "Light mode cursor glow must be applied cleanly");

            themeManager.setTheme("dark");
            assertNull(card.getBackground(), "Cached light background must be cleared on switch back to dark");
            return null;
        });
    }

    @Test
    void shouldClipAmbientAuraSoContentHostNeverStealsSidebarMouseEvents() throws Exception {
        runOnFxThread(() -> {
            Button navBtn = new Button("Bộ thẻ");
            navBtn.getStyleClass().add("nav-button");
            navBtn.setPrefSize(200, 42);
            javafx.scene.layout.VBox sidebar = new javafx.scene.layout.VBox(navBtn);
            sidebar.setPrefWidth(232);

            StackPane contentHost = new StackPane(new javafx.scene.layout.VBox(new Label("Dashboard")));
            Region aura = SakuraHoverEffectHelper.installWorkspaceAmbientAura(contentHost);

            javafx.scene.layout.BorderPane shell = new javafx.scene.layout.BorderPane();
            shell.setLeft(sidebar);
            shell.setCenter(contentHost);

            Scene scene = new Scene(shell, 1200, 800);
            shell.applyCss();
            shell.layout();

            // Mô phỏng di chuyển chuột sát mép trái contentHost khiến hào quang dịch về tọa độ âm (-270, -260)
            SakuraHoverEffectHelper.updateAuraPosition(aura, 10.0, 20.0);
            assertTrue(aura.getTranslateX() < -200.0, "Aura must translate left around pointer");

            // contentHost tuyệt đối không được nhận tọa độ nằm bên trong thanh bên trái
            javafx.geometry.Point2D pointInsideSidebar = contentHost.sceneToLocal(80.0, 20.0);
            assertFalse(contentHost.contains(pointInsideSidebar),
                    "Clipped contentHost must never intercept mouse hits inside sidebar");
            return null;
        });
    }

    @Test
    void shouldNeverApplyPinkCursorGlowOnEmptyTableRowOrListCell() throws Exception {
        runOnFxThread(() -> {
            // Tạo hàng bảng rỗng (empty == true, item == null)
            var row = new TableRow<String>() {
                void assign(String value, boolean empty) {
                    updateItem(value, empty);
                }
            };
            row.setPrefSize(420, 40);

            // Tạo ô danh sách rỗng
            var listCell = new ListCell<String>() {
                void assign(String value, boolean empty) {
                    updateItem(value, empty);
                }
            };
            listCell.setPrefSize(280, 56);

            VBox container = new VBox(row, listCell);
            Scene scene = new Scene(container, 500, 300);
            ThemeManager themeManager = new ThemeManager("dark");
            themeManager.registerScene(scene);

            SakuraHoverEffectHelper.installCellCursorGlow(row);
            SakuraHoverEffectHelper.installCellCursorGlow(listCell);
            container.applyCss();
            container.layout();

            // Mô phỏng di chuột vào hàng bảng và ô danh sách đang trống -> nền phải luôn là null
            Event.fireEvent(row, createMouseEvent(MouseEvent.MOUSE_ENTERED, 100, 20));
            Event.fireEvent(row, createMouseEvent(MouseEvent.MOUSE_MOVED, 150, 22));
            assertNull(row.getBackground(), "Empty TableRow must never receive pink hover background");

            Event.fireEvent(listCell, createMouseEvent(MouseEvent.MOUSE_ENTERED, 80, 24));
            Event.fireEvent(listCell, createMouseEvent(MouseEvent.MOUSE_MOVED, 120, 28));
            assertNull(listCell.getBackground(), "Empty ListCell must never receive pink hover background");

            // Khi hàng có dữ liệu -> ánh hồng được áp dụng bình thường
            row.assign("学校", false);
            Event.fireEvent(row, createMouseEvent(MouseEvent.MOUSE_ENTERED, 100, 20));
            Event.fireEvent(row, createMouseEvent(MouseEvent.MOUSE_MOVED, 150, 22));
            assertNotNull(row.getBackground(), "Filled TableRow must receive radial hover glow");

            // Khi hàng được tái chế thành rỗng (empty = true) -> ánh hồng phải bị xóa ngay lập tức
            row.assign(null, true);
            assertNull(row.getBackground(), "Recycled TableRow transitioning to empty must clear glow immediately");
            return null;
        });
    }

    @Test
    void shouldPreserveSolidBaseBackgroundAcrossClickAndSuppressTabFocusIndicator() throws Exception {
        // 1. Xác minh cả dark-theme.css và light-theme.css đều triệt tiêu viền .focus-indicator trên .library-tab-pane
        for (String cssPath : List.of("/css/dark-theme.css", "/css/light-theme.css")) {
            try (var stream = SakuraHoverEffectHelper.class.getResourceAsStream(cssPath)) {
                assertNotNull(stream, "Missing stylesheet: " + cssPath);
                String css = new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                assertTrue(css.contains(".library-tab-pane:focused > .tab-header-area > .headers-region > .tab:selected .focus-indicator"),
                        "Expected explicit .focus-indicator suppression in " + cssPath);
                assertTrue(css.contains(".kanji-detail-dialog-pane"),
                        "Expected unified .kanji-detail-dialog-pane rules in " + cssPath);
            }
        }

        // 2. Xác minh chu trình MOUSE_ENTERED -> MOUSE_PRESSED -> MOUSE_RELEASED -> MOUSE_MOVED không bao giờ làm mất nền đặc gốc
        runOnFxThread(() -> {
            VBox detailBlock = new VBox(new Label("Meanings"));
            detailBlock.getStyleClass().add("study-detail-block");
            detailBlock.setPrefSize(260, 90);

            VBox emptyNoCssCard = new VBox(new Label("Transparent"));
            emptyNoCssCard.setPrefSize(180, 60);

            VBox root = new VBox(10, detailBlock, emptyNoCssCard);
            Scene scene = new Scene(root, 400, 300);
            ThemeManager themeManager = new ThemeManager("dark");
            themeManager.registerScene(scene);

            SakuraHoverEffectHelper.installCursorGlowInSubtree(
                    root, "study-detail-block", "secondary-button", "kanji-step-frame", "kanji-chip");
            assertTrue(SakuraHoverEffectHelper.isCursorGlowInstalled(detailBlock),
                    "study-detail-block should have cursor glow installed");

            root.applyCss();
            root.layout();

            Background originalBg = detailBlock.getBackground();
            assertNotNull(originalBg, "CSS must provide solid base background for study-detail-block");
            int baseFillCount = originalBg.getFills().size();
            assertTrue(baseFillCount >= 1);

            // Di chuột vào: lớp nền đặc gốc được giữ nguyên kèm lớp ánh hồng xuyên tâm phía sau
            Event.fireEvent(detailBlock, createMouseEvent(MouseEvent.MOUSE_ENTERED, 60, 30));
            assertNotNull(detailBlock.getBackground());
            assertEquals(baseFillCount + 1, detailBlock.getBackground().getFills().size());

            // Nhấn, kéo và thả chuột: giữ nguyên nền đặc gốc + ánh hồng mượt mà (không giật về nền xám phẳng)
            Event.fireEvent(detailBlock, createMouseEvent(MouseEvent.MOUSE_PRESSED, 60, 30));
            assertNotNull(detailBlock.getBackground(), "MOUSE_PRESSED must preserve solid base background");
            assertFalse(detailBlock.getBackground().getFills().getFirst().getFill() instanceof RadialGradient,
                    "Base fill must remain solid CSS color, never spotlight-only");

            Event.fireEvent(detailBlock, createMouseEvent(MouseEvent.MOUSE_DRAGGED, 75, 34));
            assertNotNull(detailBlock.getBackground());
            assertFalse(detailBlock.getBackground().getFills().getFirst().getFill() instanceof RadialGradient,
                    "MOUSE_DRAGGED must preserve solid base fill");

            Event.fireEvent(detailBlock, createMouseEvent(MouseEvent.MOUSE_RELEASED, 75, 34));
            if (detailBlock.getBackground() != null) {
                assertFalse(detailBlock.getBackground().getFills().getFirst().getFill() instanceof RadialGradient,
                        "MOUSE_RELEASED must never produce a spotlight-only background without base fill");
            }

            // Rời chuột: trả về null để CSS quản lý sạch sẽ
            Event.fireEvent(detailBlock, createMouseEvent(MouseEvent.MOUSE_EXITED, 0, 0));
            assertNull(detailBlock.getBackground(), "MOUSE_EXITED must clear background back to CSS");

            // Vùng không có nền CSS đặc gốc thì applyCursorGlowAt phải bỏ qua an toàn
            SakuraHoverEffectHelper.applyCursorGlowAt(emptyNoCssCard, 20, 20);
            assertNull(emptyNoCssCard.getBackground(),
                    "Region without solid CSS base fill must never receive a spotlight-only background");

            // Khi Region bị vô hiệu hóa -> ánh hồng phải bị xóa ngay
            SakuraHoverEffectHelper.applyCursorGlowAt(detailBlock, 60, 30);
            assertNotNull(detailBlock.getBackground());
            detailBlock.setDisable(true);
            assertNull(detailBlock.getBackground(), "Disabling Region must clear cursor glow immediately");
            return null;
        });
    }

    @Test
    void shouldTrackAmbientAuraAcrossEnteredPressedDraggedAndFadeOnExited() throws Exception {
        runOnFxThread(() -> {
            StackPane contentHost = new StackPane(new Label("Nội dung"));
            contentHost.setPrefSize(800, 600);
            new Scene(contentHost, 800, 600);
            contentHost.applyCss();
            contentHost.layout();

            // Gọi gắn 2 lần để xác minh tính idempotent (không chồng bộ lọc trùng lặp)
            Region aura = SakuraHoverEffectHelper.installWorkspaceAmbientAura(contentHost);
            Region secondAura = SakuraHoverEffectHelper.installWorkspaceAmbientAura(contentHost);
            assertEquals(aura, secondAura, "Repeated installWorkspaceAmbientAura must reuse existing aura node");
            assertEquals(0, contentHost.getChildren().indexOf(aura), "Ambient aura must stay at index 0");

            // Di chuột vào: cập nhật tọa độ tâm hào quang và hiện rõ
            Event.fireEvent(contentHost, createMouseEvent(MouseEvent.MOUSE_ENTERED, 120, 140));
            assertEquals(120.0 - 280.0, aura.getTranslateX(), 0.01);
            assertEquals(140.0 - 280.0, aura.getTranslateY(), 0.01);
            assertEquals(1.0, aura.getOpacity(), 0.01);

            // Nhấn giữ chuột: hào quang bám đúng tọa độ nhấn
            Event.fireEvent(contentHost, createMouseEvent(MouseEvent.MOUSE_PRESSED, 260, 200));
            assertEquals(260.0 - 280.0, aura.getTranslateX(), 0.01);
            assertEquals(200.0 - 280.0, aura.getTranslateY(), 0.01);
            assertEquals(1.0, aura.getOpacity(), 0.01);

            // Kéo chuột khi đang giữ nút (ví dụ kéo SplitPane, thanh cuộn hoặc bôi đen văn bản): tiếp tục bám mượt
            Event.fireEvent(contentHost, createMouseEvent(MouseEvent.MOUSE_DRAGGED, 480, 310));
            assertEquals(480.0 - 280.0, aura.getTranslateX(), 0.01);
            assertEquals(310.0 - 280.0, aura.getTranslateY(), 0.01);
            assertEquals(1.0, aura.getOpacity(), 0.01);

            // Rời chuột khỏi không gian làm việc: làm mờ hào quang về 0
            Event.fireEvent(contentHost, createMouseEvent(MouseEvent.MOUSE_EXITED, 0, 0));
            assertEquals(0.0, aura.getOpacity(), 0.01);
            return null;
        });
    }

    @Test
    void shouldHighlightScrollbarThumbsInSakuraPinkWhenPressedInBothThemes() throws Exception {
        for (String cssPath : List.of("/css/dark-theme.css", "/css/light-theme.css")) {
            try (var stream = SakuraHoverEffectHelper.class.getResourceAsStream(cssPath)) {
                assertNotNull(stream, "Missing stylesheet: " + cssPath);
                String css = new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                assertTrue(css.contains(".scroll-bar .thumb:pressed"),
                        "Expected .scroll-bar .thumb:pressed rule in " + cssPath);
                assertTrue(css.contains(".table-view .scroll-bar:horizontal .thumb:pressed"),
                        "Expected .table-view .scroll-bar:horizontal .thumb:pressed rule in " + cssPath);
            }
        }
    }

    private static MouseEvent createMouseEvent(javafx.event.EventType<MouseEvent> type, double x, double y) {
        return new MouseEvent(
                type,
                x, y, x, y,
                MouseButton.NONE,
                0,
                false, false, false, false,
                false, false, false,
                true, false, false,
                null
        );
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
