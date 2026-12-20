package com.senkoje.presentation.theme;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Scene;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Kiểm thử đơn vị cho SmoothScrollHelper: xác minh cuộn quán tính mượt theo bước khung hình,
 * hủy quán tính sạch sẽ khi đặt vvalue thủ công, không chặn sự kiện khi ScrollPane không tràn,
 * và gắn an toàn trên ListView/TableView cả trước và sau khi khởi tạo skin.
 */
class SmoothScrollHelperTest {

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
    void shouldSmoothlyInterpolateScrollPaneAndStopAtTarget() throws Exception {
        runOnFxThread(() -> {
            Region tallContent = new Region();
            tallContent.setPrefSize(400, 1400);
            tallContent.setMinSize(400, 1400);

            ScrollPane scrollPane = new ScrollPane(tallContent);
            scrollPane.setPrefViewportWidth(400);
            scrollPane.setPrefViewportHeight(400);
            scrollPane.setPrefSize(400, 400);

            AtomicBoolean parentReceivedScroll = new AtomicBoolean(false);
            StackPane root = new StackPane(scrollPane);
            root.addEventHandler(ScrollEvent.SCROLL, event -> parentReceivedScroll.set(true));
            Scene scene = new Scene(root, 400, 400);
            assertTrue(scene.getWidth() > 0);
            root.applyCss();
            root.layout();

            // Gọi gắn 2 lần để kiểm tra tính idempotent
            SmoothScrollHelper.install(scrollPane);
            SmoothScrollHelper.install(scrollPane);

            ScrollEvent wheelDown = createVerticalScrollEvent(scrollPane, -40.0);
            Event.fireEvent(scrollPane, wheelDown);

            assertFalse(parentReceivedScroll.get(), "Scrollable ScrollPane must consume vertical wheel event");
            assertTrue(SmoothScrollHelper.isScrollPaneAnimating(scrollPane), "Inertia timer must be active");

            double target = SmoothScrollHelper.getScrollPaneTargetVvalue(scrollPane);
            assertTrue(target > 0.01 && target <= 1.0, "Target vvalue must advance within valid range");

            // Một khung 16ms phải dịch chuyển từng phần mượt mà chứ không nhảy tức thì tới đích
            boolean stillRunningAfterFirstFrame = SmoothScrollHelper.stepScrollPaneFrame(scrollPane, 0.016);
            double afterFirstFrame = scrollPane.getVvalue();
            assertTrue(stillRunningAfterFirstFrame, "Animation should continue smoothly after first frame");
            assertTrue(afterFirstFrame > 0.0 && afterFirstFrame < target,
                    "First frame must advance partially toward target");

            // Chạy thêm các khung cho tới khi hội tụ sạch về đích và tự dừng
            int guard = 0;
            while (SmoothScrollHelper.isScrollPaneAnimating(scrollPane) && guard < 120) {
                SmoothScrollHelper.stepScrollPaneFrame(scrollPane, 0.016);
                guard++;
            }

            assertFalse(SmoothScrollHelper.isScrollPaneAnimating(scrollPane),
                    "Inertia must stop once within threshold");
            assertEquals(target, scrollPane.getVvalue(), 1e-4,
                    "Final vvalue must converge cleanly to target");
            return null;
        });
    }

    @Test
    void shouldCancelPendingInertiaOnManualOrProgrammaticVvalueJump() throws Exception {
        runOnFxThread(() -> {
            Region tallContent = new Region();
            tallContent.setPrefSize(400, 1400);
            tallContent.setMinSize(400, 1400);

            ScrollPane scrollPane = new ScrollPane(tallContent);
            scrollPane.setPrefViewportWidth(400);
            scrollPane.setPrefViewportHeight(400);
            scrollPane.setPrefSize(400, 400);

            StackPane root = new StackPane(scrollPane);
            new Scene(root, 400, 400);
            root.applyCss();
            root.layout();

            SmoothScrollHelper.install(scrollPane);

            ScrollEvent wheelDown = createVerticalScrollEvent(scrollPane, -80.0);
            Event.fireEvent(scrollPane, wheelDown);
            assertTrue(SmoothScrollHelper.isScrollPaneAnimating(scrollPane));

            // Đặt vvalue trực tiếp (mô phỏng kéo thanh cuộn hoặc controller reset về đầu trang)
            scrollPane.setVvalue(0.62);

            assertFalse(SmoothScrollHelper.isScrollPaneAnimating(scrollPane),
                    "External vvalue change must immediately stop pending inertia");
            assertEquals(0.62, SmoothScrollHelper.getScrollPaneTargetVvalue(scrollPane), 1e-6,
                    "Target vvalue must sync immediately with external jump");
            assertEquals(0.62, scrollPane.getVvalue(), 1e-6);
            return null;
        });
    }

    @Test
    void shouldNotConsumeScrollEventWhenScrollPaneDoesNotOverflow() throws Exception {
        runOnFxThread(() -> {
            Region shortContent = new Region();
            shortContent.setPrefSize(400, 180);
            shortContent.setMinSize(400, 180);

            ScrollPane scrollPane = new ScrollPane(shortContent);
            scrollPane.setPrefViewportWidth(400);
            scrollPane.setPrefViewportHeight(400);
            scrollPane.setPrefSize(400, 400);

            AtomicBoolean parentReceivedScroll = new AtomicBoolean(false);
            StackPane parent = new StackPane(scrollPane);
            parent.addEventHandler(ScrollEvent.SCROLL, event -> parentReceivedScroll.set(true));

            new Scene(parent, 400, 400);
            parent.applyCss();
            parent.layout();

            SmoothScrollHelper.install(scrollPane);

            ScrollEvent wheelDown = createVerticalScrollEvent(scrollPane, -40.0);
            Event.fireEvent(scrollPane, wheelDown);

            assertFalse(wheelDown.isConsumed(), "Non-overflowing ScrollPane must not consume scroll events");
            assertTrue(parentReceivedScroll.get(), "Parent container must receive unconsumed scroll event");
            return null;
        });
    }

    @Test
    void shouldAccumulateRapidConsecutiveWheelTicksSmoothlyWithoutSnapping() throws Exception {
        runOnFxThread(() -> {
            VBox content = new VBox(12.0);
            content.setPrefSize(400, 2200);
            content.setMinSize(400, 2200);

            ScrollPane scrollPane = new ScrollPane(content);
            scrollPane.setPrefViewportWidth(400);
            scrollPane.setPrefViewportHeight(400);
            scrollPane.setPrefSize(400, 400);

            StackPane root = new StackPane(scrollPane);
            new Scene(root, 400, 400);
            root.applyCss();
            root.layout();

            SmoothScrollHelper.install(scrollPane);

            // Bắn 4 nấc cuộn chuột liên tiếp nhanh trong lúc hoạt ảnh đang chạy
            double previousTarget = 0.0;
            for (int i = 0; i < 4; i++) {
                Event.fireEvent(scrollPane, createVerticalScrollEvent(scrollPane, -40.0));
                double nextTarget = SmoothScrollHelper.getScrollPaneTargetVvalue(scrollPane);
                assertTrue(nextTarget > previousTarget, "Mỗi nấc cuộn liên tiếp phải cộng dồn đích cuộn mượt");
                previousTarget = nextTarget;
                SmoothScrollHelper.stepScrollPaneFrame(scrollPane, 0.016);
            }

            // Bước dần từng khung 16ms phải tăng đơn điệu mượt mà không giật ngược hay nhảy đột ngột
            double prevV = scrollPane.getVvalue();
            int steps = 0;
            while (SmoothScrollHelper.isScrollPaneAnimating(scrollPane) && steps < 180) {
                SmoothScrollHelper.stepScrollPaneFrame(scrollPane, 0.016);
                double currV = scrollPane.getVvalue();
                assertTrue(currV >= prevV - 1e-6, "Vị trí cuộn phải tiến đều không giật ngược");
                assertTrue(currV - prevV < 0.25, "Không được nhảy quá lớn trong một khung 16ms");
                prevV = currV;
                steps++;
            }

            assertFalse(SmoothScrollHelper.isScrollPaneAnimating(scrollPane));
            assertEquals(previousTarget, scrollPane.getVvalue(), 1e-3);

            // resetToTop phải hủy sạch quán tính và đưa ngay về đầu trang không còn targetVvalue tồn đọng
            Event.fireEvent(scrollPane, createVerticalScrollEvent(scrollPane, -60.0));
            assertTrue(SmoothScrollHelper.isScrollPaneAnimating(scrollPane));
            SmoothScrollHelper.resetToTop(scrollPane);
            assertFalse(SmoothScrollHelper.isScrollPaneAnimating(scrollPane));
            assertEquals(0.0, scrollPane.getVvalue(), 1e-6);
            assertEquals(0.0, SmoothScrollHelper.getScrollPaneTargetVvalue(scrollPane), 1e-6);
            return null;
        });
    }

    @Test
    void shouldAttachSafelyToListViewAndTableViewBeforeAndAfterSkinCreation() throws Exception {
        runOnFxThread(() -> {
            // Gắn trước khi có skin và Scene
            ListView<String> preSkinList = new ListView<>();
            for (int i = 0; i < 40; i++) {
                preSkinList.getItems().add("Item " + i);
            }
            SmoothScrollHelper.install(preSkinList);
            SmoothScrollHelper.install(preSkinList);

            TableView<String> preSkinTable = new TableView<>();
            TableColumn<String, String> col = new TableColumn<>("Term");
            preSkinTable.getColumns().add(col);
            for (int i = 0; i < 40; i++) {
                preSkinTable.getItems().add("Row " + i);
            }
            SmoothScrollHelper.install(preSkinTable);
            SmoothScrollHelper.install(preSkinTable);

            VBox container = new VBox(8, preSkinList, preSkinTable);
            preSkinList.setPrefSize(320, 180);
            preSkinTable.setPrefSize(320, 180);
            new Scene(container, 400, 420);
            container.applyCss();
            container.layout();

            // Gắn lại sau khi skin đã được khởi tạo và kiểm tra installInSubtree
            ListView<String> postSkinList = new ListView<>();
            postSkinList.getItems().addAll("A", "B", "C");
            TableView<String> postSkinTable = new TableView<>();
            postSkinTable.getItems().addAll("X", "Y", "Z");
            VBox postContainer = new VBox(8, postSkinList, postSkinTable);
            new Scene(postContainer, 400, 400);
            postContainer.applyCss();
            postContainer.layout();

            SmoothScrollHelper.installInSubtree(postContainer);
            SmoothScrollHelper.install(postSkinList);
            SmoothScrollHelper.install(postSkinTable);

            // Gửi sự kiện cuộn sau khi skin đã sẵn sàng để bảo đảm không phát sinh ngoại lệ
            Event.fireEvent(preSkinList, createVerticalScrollEvent(preSkinList, -40.0));
            Event.fireEvent(preSkinTable, createVerticalScrollEvent(preSkinTable, -40.0));
            return null;
        });
    }

    private static ScrollEvent createVerticalScrollEvent(javafx.scene.Node target, double deltaY) {
        return new ScrollEvent(
                target,
                target,
                ScrollEvent.SCROLL,
                100.0,
                100.0,
                100.0,
                100.0,
                false,
                false,
                false,
                false,
                false,
                false,
                0.0,
                deltaY,
                0.0,
                deltaY,
                ScrollEvent.HorizontalTextScrollUnits.NONE,
                0.0,
                ScrollEvent.VerticalTextScrollUnits.LINES,
                deltaY / 40.0,
                0,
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
