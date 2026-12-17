package com.senkoje.presentation.theme;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.geometry.Bounds;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.Font;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Kiểm thử đơn vị cho SelectableTextHelper: xác minh giữ nguyên thực thể Label và getText(),
 * nhúng TextArea chỉ đọc hỗ trợ bôi đen và tự tính chiều cao nhiều dòng, xử lý an toàn chuỗi rỗng/null,
 * và đảm bảo SmoothScrollHelper không bị chặn khi cuộn chuột trên vùng .selectable-text-area.
 */
class SelectableTextHelperTest {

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
    void shouldKeepLabelIdentityAndSupportSelectionAndAutoHeight() throws Exception {
        runOnFxThread(() -> {
            Label label = new Label("Học tiếng Nhật mỗi ngày giúp nhớ lâu hơn và đọc hiểu tự nhiên hơn rất nhiều.");
            label.setId("primaryMeaningsLabel");
            label.setWrapText(true);
            label.setFont(Font.font(14));
            label.setPrefWidth(180);

            VBox root = new VBox(label);
            root.setPrefWidth(180);
            new Scene(root, 200, 300);

            // Gọi gắn 2 lần để kiểm tra tính idempotent
            SelectableTextHelper.makeSelectable(label);
            SelectableTextHelper.makeSelectable(label);

            root.applyCss();
            root.layout();

            assertInstanceOf(Label.class, root.lookup("#primaryMeaningsLabel"));
            assertEquals("Học tiếng Nhật mỗi ngày giúp nhớ lâu hơn và đọc hiểu tự nhiên hơn rất nhiều.",
                    label.getText());
            assertEquals(ContentDisplay.GRAPHIC_ONLY, label.getContentDisplay());

            TextArea embedded = SelectableTextHelper.getSelectableTextArea(label);
            assertNotNull(embedded, "Embedded read-only TextArea must be attached");
            assertFalse(embedded.isEditable(), "Embedded TextArea must be read-only");
            assertTrue(embedded.getStyleClass().contains(SelectableTextHelper.SELECTABLE_TEXT_AREA_STYLE_CLASS));
            assertEquals(label.getText(), embedded.getText());

            // Kiểm tra bôi đen văn bản bằng selectRange
            embedded.selectRange(4, 14);
            assertEquals("tiếng Nhật", embedded.getSelectedText());
            assertTrue(SelectableTextHelper.hasActiveSelection(root));

            // Đo chiều cao nhiều dòng phải lớn hơn chiều cao 1 dòng ngắn
            double multiLineHeight = embedded.getPrefHeight();
            assertTrue(multiLineHeight > 40.0,
                    "Wrapped multi-line selectable text must expand vertically, got " + multiLineHeight);

            // Kiểm tra xử lý an toàn với chuỗi rỗng và null
            label.setText("");
            assertEquals("", embedded.getText());
            assertFalse(SelectableTextHelper.hasActiveSelection(root));

            label.setText(null);
            assertEquals("", embedded.getText());
            assertTrue(embedded.getPrefHeight() >= 20.0);
            return null;
        });
    }

    @Test
    void shouldNotBlockSmoothScrollPaneWhenWheelEventOriginatesInSelectableTextArea() throws Exception {
        runOnFxThread(() -> {
            Label paragraph = new Label("Đoạn văn bản có thể bôi đen nằm bên trong ScrollPane mượt mà.");
            paragraph.setWrapText(true);
            paragraph.setPrefWidth(360);
            SelectableTextHelper.makeSelectable(paragraph);

            Region spacer = new Region();
            spacer.setMinHeight(1200);
            spacer.setPrefHeight(1200);

            VBox content = new VBox(12, paragraph, spacer);
            content.setPrefSize(380, 1400);

            ScrollPane scrollPane = new ScrollPane(content);
            scrollPane.setPrefViewportWidth(400);
            scrollPane.setPrefViewportHeight(400);
            scrollPane.setPrefSize(400, 400);

            StackPane root = new StackPane(scrollPane);
            new Scene(root, 400, 400);
            root.applyCss();
            root.layout();

            SmoothScrollHelper.install(scrollPane);

            TextArea embedded = SelectableTextHelper.getSelectableTextArea(paragraph);
            assertNotNull(embedded);

            ScrollEvent wheelDown = new ScrollEvent(
                    embedded,
                    embedded,
                    ScrollEvent.SCROLL,
                    50.0,
                    10.0,
                    50.0,
                    10.0,
                    false,
                    false,
                    false,
                    false,
                    false,
                    false,
                    0.0,
                    -40.0,
                    0.0,
                    -40.0,
                    ScrollEvent.HorizontalTextScrollUnits.NONE,
                    0.0,
                    ScrollEvent.VerticalTextScrollUnits.LINES,
                    -1.0,
                    0,
                    null
            );

            Event.fireEvent(embedded, wheelDown);

            assertTrue(SmoothScrollHelper.isScrollPaneAnimating(scrollPane),
                    "SmoothScrollHelper must scroll enclosing ScrollPane when wheel fires over .selectable-text-area");
            assertTrue(SmoothScrollHelper.getScrollPaneTargetVvalue(scrollPane) > 0.0,
                    "Enclosing ScrollPane targetVvalue must advance smoothly");
            return null;
        });
    }

    @Test
    void shouldSizeInlineSelectableLabelsCompactlySideBySideInsideFlowPaneAndWrapWhenLong() throws Exception {
        runOnFxThread(() -> {
            Label viLabel = new Label("Cùng nhau");
            viLabel.setWrapText(true);
            viLabel.setFont(Font.font(14.5));

            Label enTag = new Label("EN");
            enTag.setMinWidth(Region.USE_PREF_SIZE);
            Label enLabel = new Label("Same, Agree, Equal");
            enLabel.setWrapText(true);
            enLabel.setFont(Font.font(14.0));

            HBox enGroup = new HBox(6, enTag, enLabel);
            enGroup.setAlignment(Pos.CENTER_LEFT);

            FlowPane flowPane = new FlowPane(12, 6, viLabel, enGroup);
            flowPane.setAlignment(Pos.CENTER_LEFT);
            flowPane.setPrefWrapLength(520);

            VBox root = new VBox(flowPane);
            root.setPrefWidth(520);
            new Scene(root, 540, 260);

            SelectableTextHelper.makeSelectable(viLabel, enLabel);
            root.applyCss();
            root.layout();

            // Khi nghĩa ngắn và đủ chiều rộng, hai nhãn phải nằm ngang trên cùng một hàng
            Bounds viBounds = viLabel.localToScene(viLabel.getBoundsInLocal());
            Bounds enBounds = enLabel.localToScene(enLabel.getBoundsInLocal());
            assertTrue(Math.abs(viBounds.getMinY() - enBounds.getMinY()) < 10.0,
                    "Short inline labels must sit on the same row: viY=" + viBounds.getMinY()
                            + ", enY=" + enBounds.getMinY());
            assertTrue(enBounds.getMinX() > viBounds.getMaxX(),
                    "English meaning must sit to the right of Vietnamese meaning on the same row");

            // Khi chuỗi dài vượt chiều rộng FlowPane, nhóm tiếng Anh phải xuống dòng gọn gàng
            viLabel.setText("Cùng nhau, đồng nhất, tương đồng, giống nhau về mặt tính chất và ý nghĩa cơ bản");
            enLabel.setText("Same, Agree, Equal, Identical, Common, Simultaneous, Together");
            root.applyCss();
            root.layout();

            Bounds wrappedVi = viLabel.localToScene(viLabel.getBoundsInLocal());
            Bounds wrappedEn = enLabel.localToScene(enLabel.getBoundsInLocal());
            assertTrue(wrappedEn.getMinY() >= wrappedVi.getMaxY() - 2.0,
                    "Long inline meanings must wrap onto the next row: viMaxY=" + wrappedVi.getMaxY()
                            + ", enMinY=" + wrappedEn.getMinY());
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
