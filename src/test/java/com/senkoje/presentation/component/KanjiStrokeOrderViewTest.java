package com.senkoje.presentation.component;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.infrastructure.kanji.OfflineKanjiDatasetService;
import com.senkoje.presentation.i18n.LocalizationManager;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Kiểm thử đơn vị cho thành phần KanjiStrokeOrderView:
 * xác minh trạng thái bước nét (tiến/lùi/đặt lại), trạng thái hoạt ảnh phát/tạm dừng,
 * trích xuất điểm bắt đầu nét SVG và thông báo khi không có dữ liệu nét viết.
 */
class KanjiStrokeOrderViewTest {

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
    void shouldStepPlayPauseResetAndHandleUnavailableStrokeData() throws Exception {
        OfflineKanjiDatasetService datasetService = new OfflineKanjiDatasetService();
        List<String> sunStrokes = datasetService.findStrokePaths("日");
        assertEquals(4, sunStrokes.size());

        runOnFxThread(() -> {
            LocalizationManager i18n = new LocalizationManager("vi");

            KanjiStrokeOrderView view = new KanjiStrokeOrderView(i18n);

            // Khi chưa có dữ liệu nét viết, hiển thị thông báo song ngữ, vô hiệu hóa nút hoạt ảnh
            // nhưng vẫn giữ bảng luyện viết tay hiển thị và vẽ được tự do
            assertEquals(0, view.getTotalStrokes());
            assertTrue(view.getUnavailableLabel().isVisible());
            assertTrue(view.getPlayPauseButton().isDisabled());
            assertTrue(view.getPracticeCanvas().isVisible());
            assertTrue(view.getPracticeCanvas().isManaged());
            assertTrue(view.getPracticeCanvas().getTraceGuideCheckBox().isDisabled());
            view.getPracticeCanvas().addStroke(15, 15, 95, 95);
            assertEquals(1, view.getPracticeCanvas().getUserStrokes().size());

            // Kiểm tra hiển thị và ẩn chú thích biến thể
            assertFalse(view.getVariantNoticeLabel().isVisible());
            view.setVariantNotice("Showing stroke order for variant: 辶");
            assertTrue(view.getVariantNoticeLabel().isVisible());
            assertTrue(view.getVariantNoticeLabel().isManaged());
            assertEquals("Showing stroke order for variant: 辶", view.getVariantNoticeLabel().getText());
            view.setVariantNotice(null);
            assertFalse(view.getVariantNoticeLabel().isVisible());
            assertFalse(view.getVariantNoticeLabel().isManaged());

            // Nạp 4 nét của chữ 日: mặc định hiển thị đủ 4/4 nét kèm số thứ tự
            view.setStrokePaths(sunStrokes);
            assertFalse(view.getUnavailableLabel().isVisible());
            assertEquals(4, view.getTotalStrokes());
            assertEquals(4, view.getVisibleStrokeCount());
            assertEquals(i18n.get("kanji.stroke.step", 4, 4), view.getStepLabel().getText());
            assertTrue(view.getNextButton().isDisabled());
            assertFalse(view.getPrevButton().isDisabled());

            // Đặt lại về nét 1 và kiểm tra tiến/lùi từng nét
            view.reset();
            assertEquals(1, view.getVisibleStrokeCount());
            assertEquals(i18n.get("kanji.stroke.step", 1, 4), view.getStepLabel().getText());
            assertTrue(view.getPrevButton().isDisabled());
            assertFalse(view.getNextButton().isDisabled());

            view.stepNext();
            assertEquals(2, view.getVisibleStrokeCount());
            assertEquals(i18n.get("kanji.stroke.step", 2, 4), view.getStepLabel().getText());

            view.stepPrevious();
            assertEquals(1, view.getVisibleStrokeCount());

            // Kiểm tra chuyển trạng thái Phát và Tạm dừng hoạt ảnh
            view.play();
            assertTrue(view.isPlaying());
            assertEquals(i18n.get("kanji.stroke.pause"), view.getPlayPauseButton().getText());

            view.pause();
            assertFalse(view.isPlaying());
            assertEquals(i18n.get("kanji.stroke.play"), view.getPlayPauseButton().getText());

            // Xác minh chuyển về danh sách rỗng sẽ hiển thị lại thông báo không có dữ liệu
            view.setStrokePaths(List.of());
            assertEquals(0, view.getTotalStrokes());
            assertTrue(view.getUnavailableLabel().isVisible());
            return null;
        });
    }

    @Test
    void shouldExtractInitialMoveToCoordinatesFromKanjiVgPath() {
        double[] coords = KanjiStrokeOrderView.extractStartPoint(
                "M52.75,10.5c0.11,0.98-0.19,2.67-0.97,3.93");
        assertEquals(52.75, coords[0], 0.001);
        assertEquals(10.5, coords[1], 0.001);
    }

    @Test
    void shouldToggleJishoStrokeStepsStripWithRedStartDotsAndSupportPracticeWhiteboard() throws Exception {
        OfflineKanjiDatasetService datasetService = new OfflineKanjiDatasetService();
        List<String> eatStrokes = datasetService.findStrokePaths("食");
        assertEquals(9, eatStrokes.size());

        runOnFxThread(() -> {
            LocalizationManager i18n = new LocalizationManager("en");
            KanjiStrokeOrderView view = new KanjiStrokeOrderView(i18n);
            view.setStrokePaths(eatStrokes);

            // Khung phát hoạt ảnh sạch không còn huy hiệu số chồng lấn và hiển thị đúng chấm đỏ bắt đầu nét
            assertEquals(0, view.lookupAll(".kanji-stroke-number-badge").size());
            assertFalse(view.getShowStepsToggle().isSelected());
            assertFalse(view.getStepsStrip().isVisible());
            assertFalse(view.getStepsStrip().isManaged());
            assertTrue(view.getActiveStrokeStartDot().isVisible());

            // Bật dải bước viết kiểu Jisho.org: phải dựng đủ 9 khung và mỗi khung đều có chấm đỏ bắt đầu nét
            view.getShowStepsToggle().setSelected(true);
            assertTrue(view.getStepsStrip().isVisible());
            assertTrue(view.getStepsStrip().isManaged());
            assertEquals(9, view.getStepsStrip().getFrameCount());
            for (var frame : view.getStepsStrip().getFrames()) {
                assertEquals(1, frame.lookupAll(".kanji-stroke-start-dot").size());
            }

            // Nhảy trực tiếp đến nét 3 và tắt lại dải bước viết
            view.jumpToStroke(3);
            assertEquals(3, view.getVisibleStrokeCount());
            view.getShowStepsToggle().setSelected(false);
            assertFalse(view.getStepsStrip().isVisible());
            assertFalse(view.getStepsStrip().isManaged());

            // Kiểm thử bảng trắng luyện viết tay: nét mờ gợi ý, vẽ nhiều nét, Undo, Clear và Reset
            KanjiPracticeCanvas practice = view.getPracticeCanvas();
            assertTrue(practice.isTraceGuideVisible());
            assertTrue(practice.getUndoButton().isDisabled());
            assertTrue(practice.getClearButton().isDisabled());

            practice.addStroke(20, 20, 120, 25);
            practice.addStroke(70, 20, 72, 150);
            assertEquals(2, practice.getUserStrokes().size());
            assertFalse(practice.getUndoButton().isDisabled());
            assertFalse(practice.getClearButton().isDisabled());

            // Undo chỉ xóa nét gần nhất
            practice.undoLastStroke();
            assertEquals(1, practice.getUserStrokes().size());

            // Clear xóa toàn bộ nét và vô hiệu hóa lại nút Undo/Clear
            practice.clear();
            assertEquals(0, practice.getUserStrokes().size());
            assertTrue(practice.getUndoButton().isDisabled());
            assertTrue(practice.getClearButton().isDisabled());

            // Kiểm tra bật/tắt nét mờ gợi ý
            practice.setTraceGuideEnabled(false);
            assertFalse(practice.isTraceGuideVisible());
            practice.setTraceGuideEnabled(true);
            assertTrue(practice.isTraceGuideVisible());

            // Đặt lại trình xem thứ tự nét cũng làm sạch bảng luyện viết
            practice.addStroke(30, 40, 140, 140);
            assertEquals(1, practice.getUserStrokes().size());
            view.reset();
            assertEquals(0, practice.getUserStrokes().size());
            return null;
        });
    }

    @Test
    void shouldUpdateAllLabelsDynamicallyWhenSwitchingLocaleLive() throws Exception {
        OfflineKanjiDatasetService datasetService = new OfflineKanjiDatasetService();
        List<String> sunStrokes = datasetService.findStrokePaths("日");
        assertEquals(4, sunStrokes.size());

        runOnFxThread(() -> {
            LocalizationManager i18n = new LocalizationManager("vi");
            KanjiStrokeOrderView view = new KanjiStrokeOrderView(i18n);
            KanjiPracticeCanvas practice = view.getPracticeCanvas();

            // Kiểm tra ngôn ngữ tiếng Việt ban đầu khi chưa nạp nét viết
            assertEquals(i18n.get("kanji.stroke.heading"), view.getHeadingLabel().getText());
            assertEquals(i18n.get("kanji.stroke.unavailable"), view.getUnavailableLabel().getText());
            assertEquals(i18n.get("kanji.stroke.play"), view.getPlayPauseButton().getText());
            assertEquals(i18n.get("kanji.stroke.reset"), view.getResetButton().getText());
            assertEquals(i18n.get("kanji.stroke.showSteps"), view.getShowStepsToggle().getText());
            assertEquals(i18n.get("kanji.stroke.previous"), view.getPrevButton().getTooltip().getText());
            assertEquals(i18n.get("kanji.stroke.next"), view.getNextButton().getTooltip().getText());
            assertEquals(i18n.get("kanji.practice.title"), practice.getTitleLabel().getText());
            assertEquals(i18n.get("kanji.practice.traceGuide"), practice.getTraceGuideCheckBox().getText());
            assertEquals(i18n.get("kanji.practice.undo"), practice.getUndoButton().getText());
            assertEquals(i18n.get("kanji.practice.clear"), practice.getClearButton().getText());

            // Chuyển trực tiếp VI -> EN: mọi nhãn tĩnh, tooltip, nút và thông báo mặc định phải cập nhật ngay
            i18n.setLanguage("en");
            assertEquals(i18n.get("kanji.stroke.heading"), view.getHeadingLabel().getText());
            assertEquals(i18n.get("kanji.stroke.unavailable"), view.getUnavailableLabel().getText());
            assertEquals(i18n.get("kanji.stroke.play"), view.getPlayPauseButton().getText());
            assertEquals(i18n.get("kanji.stroke.reset"), view.getResetButton().getText());
            assertEquals(i18n.get("kanji.stroke.showSteps"), view.getShowStepsToggle().getText());
            assertEquals(i18n.get("kanji.stroke.previous"), view.getPrevButton().getTooltip().getText());
            assertEquals(i18n.get("kanji.stroke.next"), view.getNextButton().getTooltip().getText());
            assertEquals(i18n.get("kanji.practice.title"), practice.getTitleLabel().getText());
            assertEquals(i18n.get("kanji.practice.traceGuide"), practice.getTraceGuideCheckBox().getText());
            assertEquals(i18n.get("kanji.practice.undo"), practice.getUndoButton().getText());
            assertEquals(i18n.get("kanji.practice.clear"), practice.getClearButton().getText());

            // Nạp dữ liệu 4 nét của chữ 日 và kiểm tra stepLabel + nút Pause cập nhật trực tiếp EN -> VI -> EN
            view.setStrokePaths(sunStrokes);
            assertEquals(i18n.get("kanji.stroke.step", 4, 4), view.getStepLabel().getText());

            view.play();
            assertEquals(i18n.get("kanji.stroke.pause"), view.getPlayPauseButton().getText());

            i18n.setLanguage("vi");
            assertEquals(i18n.get("kanji.stroke.heading"), view.getHeadingLabel().getText());
            assertEquals(i18n.get("kanji.stroke.step", view.getVisibleStrokeCount(), 4), view.getStepLabel().getText());
            assertEquals(i18n.get("kanji.stroke.pause"), view.getPlayPauseButton().getText());
            assertEquals(i18n.get("kanji.practice.traceGuide"), practice.getTraceGuideCheckBox().getText());

            view.pause();
            assertEquals(i18n.get("kanji.stroke.play"), view.getPlayPauseButton().getText());

            // Xác minh thông báo tùy chỉnh qua setUnavailableMessage không bị ghi đè khi đổi ngôn ngữ
            view.setStrokePaths(List.of());
            view.setUnavailableMessage("Custom radical stroke message");
            i18n.setLanguage("en");
            assertEquals("Custom radical stroke message", view.getUnavailableLabel().getText());
            return null;
        });
    }

    private static <T> T runOnFxThread(Callable<T> action) throws Exception {
        AtomicReference<T> result = new AtomicReference<>();
        AtomicReference<Throwable> error = new AtomicReference<>();
        CountDownLatch latch = new CountDownLatch(1);
        Platform.runLater(() -> {
            try {
                result.set(action.call());
            } catch (Throwable throwable) {
                error.set(throwable);
            } finally {
                latch.countDown();
            }
        });
        assertTrue(latch.await(15, TimeUnit.SECONDS), "Timed out waiting for FX thread");
        if (error.get() != null) {
            if (error.get() instanceof Exception exception) {
                throw exception;
            }
            throw new AssertionError(error.get());
        }
        return result.get();
    }
}
