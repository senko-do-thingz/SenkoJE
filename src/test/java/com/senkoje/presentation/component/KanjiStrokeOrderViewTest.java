package com.senkoje.presentation.component;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.domain.kanji.StrokeMatchEvaluator;
import com.senkoje.domain.kanji.StrokeMatchEvaluator.FeedbackReason;
import com.senkoje.infrastructure.kanji.OfflineKanjiDatasetService;
import com.senkoje.presentation.component.KanjiPracticeCanvas.PracticeMode;
import com.senkoje.presentation.i18n.LocalizationManager;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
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

    @Test
    void shouldSupportSpeedLoopStrokeNumbersAndAdaptiveStrokeWidth() throws Exception {
        OfflineKanjiDatasetService datasetService = new OfflineKanjiDatasetService();
        List<String> sunStrokes = datasetService.findStrokePaths("日");
        List<String> loveStrokes = datasetService.findStrokePaths("愛");
        List<String> denseStrokes = datasetService.findStrokePaths("鬱");
        assertEquals(4, sunStrokes.size());
        assertEquals(13, loveStrokes.size());
        assertEquals(29, denseStrokes.size());

        // Thời lượng hoạt ảnh tỉ lệ thuận theo độ dài đường dẫn và nằm trong [260ms, 780ms] ở tốc độ 1x
        double shortMs = KanjiStrokeOrderView.calculateStrokeDurationMillis("M48,18c2,2,4,5,6,7", 1.0);
        double longMs = KanjiStrokeOrderView.calculateStrokeDurationMillis("M12,15 L96,15 L96,95", 1.0);
        assertTrue(shortMs >= 260.0 && shortMs <= 780.0);
        assertTrue(longMs >= 260.0 && longMs <= 780.0);
        assertTrue(longMs > shortMs);
        assertEquals(shortMs * 2.0, KanjiStrokeOrderView.calculateStrokeDurationMillis("M48,18c2,2,4,5,6,7", 0.5), 0.1);
        assertEquals(shortMs / 1.5, KanjiStrokeOrderView.calculateStrokeDurationMillis("M48,18c2,2,4,5,6,7", 1.5), 0.1);

        runOnFxThread(() -> {
            LocalizationManager i18n = new LocalizationManager("vi");
            KanjiStrokeOrderView view = new KanjiStrokeOrderView(i18n);

            // Kiểm tra độ dày nét thích ứng cho chữ ít nét (日), trung bình (愛) và dày nét (鬱)
            view.setStrokePaths(sunStrokes);
            assertEquals(3.4, view.getCurrentStrokeWidth(), 0.01);
            assertEquals(4.5, view.getPracticeCanvas().getCurrentPenStrokeWidth(), 0.01);

            view.setStrokePaths(loveStrokes);
            assertEquals(2.8, view.getCurrentStrokeWidth(), 0.01);
            assertEquals(3.6, view.getPracticeCanvas().getCurrentPenStrokeWidth(), 0.01);

            view.setStrokePaths(denseStrokes);
            assertEquals(2.2, view.getCurrentStrokeWidth(), 0.01);
            assertEquals(2.8, view.getPracticeCanvas().getCurrentPenStrokeWidth(), 0.01);

            // Kiểm tra tốc độ phát 0.5x / 1x / 1.5x và nút lặp lại
            assertEquals(1.0, view.getPlaybackSpeed(), 0.001);
            view.getSpeed05Button().fire();
            assertEquals(0.5, view.getPlaybackSpeed(), 0.001);
            view.getSpeed15Button().fire();
            assertEquals(1.5, view.getPlaybackSpeed(), 0.001);
            view.setPlaybackSpeed(1.0);
            assertEquals(1.0, view.getPlaybackSpeed(), 0.001);

            assertFalse(view.isLoopEnabled());
            view.getLoopToggle().fire();
            assertTrue(view.isLoopEnabled());
            view.setLoopEnabled(false);
            assertFalse(view.isLoopEnabled());

            // Kiểm tra bật/tắt nhãn số thứ tự nét 1..N (mặc định tắt, bật lên hiện đủ N nhãn)
            view.setStrokePaths(sunStrokes);
            assertFalse(view.isShowNumbersEnabled());
            assertEquals(0, view.lookupAll(".kanji-stroke-number-badge").size());

            view.setShowNumbersEnabled(true);
            assertEquals(4, view.lookupAll(".kanji-stroke-number-badge").size());

            view.jumpToStroke(2);
            assertEquals(2, view.lookupAll(".kanji-stroke-number-badge").size());

            view.setShowNumbersEnabled(false);
            assertEquals(0, view.lookupAll(".kanji-stroke-number-badge").size());

            // Đổi ngôn ngữ trực tiếp cập nhật các nút mới (Số thứ tự, Lặp lại, chế độ Tự do/Theo nét)
            i18n.setLanguage("en");
            assertEquals(i18n.get("kanji.stroke.showNumbers"), view.getShowNumbersToggle().getText());
            assertEquals(i18n.get("kanji.stroke.loop"), view.getLoopToggle().getText());
            assertEquals(i18n.get("kanji.practice.mode.freehand"),
                    view.getPracticeCanvas().getFreehandModeButton().getText());
            assertEquals(i18n.get("kanji.practice.mode.guided"),
                    view.getPracticeCanvas().getGuidedModeButton().getText());
            return null;
        });
    }

    @Test
    void shouldValidateGuidedTraceProgressionSkipAndCompletion() throws Exception {
        List<String> twoStrokes = List.of("M15,50 L95,50", "M55,15 L55,95");

        runOnFxThread(() -> {
            LocalizationManager i18n = new LocalizationManager("en");
            KanjiStrokeOrderView view = new KanjiStrokeOrderView(i18n);
            view.setStrokePaths(twoStrokes);

            KanjiPracticeCanvas practice = view.getPracticeCanvas();
            // Mặc định phải ở chế độ Tự do (Freehand) và hiển thị bộ đếm 0 / 2 strokes
            assertEquals(PracticeMode.FREEHAND, practice.getMode());
            assertEquals(i18n.get("kanji.practice.strokeCount", 0, 2), practice.getStrokeCountLabel().getText());
            assertFalse(practice.getGuidedStartDot().isVisible());

            // Chuyển sang chế độ Theo nét (Guided Trace)
            practice.setMode(PracticeMode.GUIDED);
            assertEquals(PracticeMode.GUIDED, practice.getMode());
            assertEquals(0, practice.getGuidedCompletedCount());
            assertTrue(practice.getGuidedStartDot().isVisible());
            assertFalse(practice.getSkipStrokeButton().isDisabled());

            // Vẽ sai điểm bắt đầu -> từ chối và hiện gợi ý "Start from the red dot."
            practice.addStroke(
                    KanjiPracticeCanvas.fromKanjiVgCoordinate(80),
                    KanjiPracticeCanvas.fromKanjiVgCoordinate(90),
                    KanjiPracticeCanvas.fromKanjiVgCoordinate(95),
                    KanjiPracticeCanvas.fromKanjiVgCoordinate(90)
            );
            assertEquals(0, practice.getGuidedCompletedCount());
            assertEquals(FeedbackReason.WRONG_START, practice.getLastEvaluationResult().reason());
            assertEquals(i18n.get("kanji.practice.guided.wrongStart"), practice.getFeedbackLabel().getText());

            // Vẽ ngược chiều nét 1 -> từ chối và hiện gợi ý hướng nét
            practice.addStroke(
                    KanjiPracticeCanvas.fromKanjiVgCoordinate(93),
                    KanjiPracticeCanvas.fromKanjiVgCoordinate(50),
                    KanjiPracticeCanvas.fromKanjiVgCoordinate(17),
                    KanjiPracticeCanvas.fromKanjiVgCoordinate(50)
            );
            assertEquals(0, practice.getGuidedCompletedCount());
            assertEquals(FeedbackReason.WRONG_DIRECTION, practice.getLastEvaluationResult().reason());
            assertEquals(i18n.get("kanji.practice.guided.wrongDirection"), practice.getFeedbackLabel().getText());

            // Vẽ đúng nét 1 -> khóa nét 1 và tiến sang nét 2
            practice.addStroke(
                    KanjiPracticeCanvas.fromKanjiVgCoordinate(16),
                    KanjiPracticeCanvas.fromKanjiVgCoordinate(51),
                    KanjiPracticeCanvas.fromKanjiVgCoordinate(55),
                    KanjiPracticeCanvas.fromKanjiVgCoordinate(49),
                    KanjiPracticeCanvas.fromKanjiVgCoordinate(93),
                    KanjiPracticeCanvas.fromKanjiVgCoordinate(50)
            );
            assertEquals(1, practice.getGuidedCompletedCount());
            assertEquals(FeedbackReason.MATCHED, practice.getLastEvaluationResult().reason());
            assertEquals(i18n.get("kanji.practice.strokeCount", 1, 2), practice.getStrokeCountLabel().getText());

            // Kiểm tra nút Undo lùi lại nét 0 rồi Skip tiến tới hoàn thành
            practice.undoLastStroke();
            assertEquals(0, practice.getGuidedCompletedCount());

            practice.getSkipStrokeButton().fire();
            assertEquals(1, practice.getGuidedCompletedCount());

            practice.getSkipStrokeButton().fire();
            assertEquals(2, practice.getGuidedCompletedCount());
            assertFalse(practice.getGuidedStartDot().isVisible());
            assertTrue(practice.getSkipStrokeButton().isDisabled());
            assertEquals(i18n.get("kanji.practice.guided.completed", 2), practice.getFeedbackLabel().getText());

            // Đổi ngôn ngữ trực tiếp EN -> VI cập nhật thông báo hoàn thành và bộ đếm
            i18n.setLanguage("vi");
            assertEquals(i18n.get("kanji.practice.guided.completed", 2), practice.getFeedbackLabel().getText());
            assertEquals(i18n.get("kanji.practice.strokeCount", 2, 2), practice.getStrokeCountLabel().getText());
            return null;
        });
    }

    @Test
    void shouldHidePlaybackOptionsOnSingleStrokeAndFitAllControlsCleanlyInViAndEn() throws Exception {
        OfflineKanjiDatasetService datasetService = new OfflineKanjiDatasetService();
        List<String> oneStroke = datasetService.findStrokePaths("一");
        List<String> twelveStrokes = datasetService.findStrokePaths("森");
        assertEquals(1, oneStroke.size());
        assertEquals(12, twelveStrokes.size());

        runOnFxThread(() -> {
            LocalizationManager i18n = new LocalizationManager("vi");
            KanjiStrokeOrderView view = new KanjiStrokeOrderView(i18n);
            javafx.scene.Scene scene = new javafx.scene.Scene(view, 620, 420);
            scene.getStylesheets().add(
                    getClass().getResource("/css/dark-theme.css").toExternalForm());

            // 1. Với chữ nhiều nét (森 - 12 nét): kiểm tra mọi nút ở VI và EN đều vừa khít previewColumn và không cắt chữ
            view.setStrokePaths(twelveStrokes);
            view.setLoopEnabled(true);
            for (String lang : List.of("vi", "en")) {
                i18n.setLanguage(lang);
                view.applyCss();
                view.layout();

                assertTrue(view.getPlaybackOptionsRow().isVisible() && view.getPlaybackOptionsRow().isManaged());
                double previewMaxX = view.getPreviewColumn()
                        .localToScene(view.getPreviewColumn().getBoundsInLocal()).getMaxX();
                double showNumbersMaxX = view.getShowNumbersToggle()
                        .localToScene(view.getShowNumbersToggle().getBoundsInLocal()).getMaxX();
                double loopMaxX = view.getLoopToggle()
                        .localToScene(view.getLoopToggle().getBoundsInLocal()).getMaxX();
                double resetMaxX = view.getResetButton()
                        .localToScene(view.getResetButton().getBoundsInLocal()).getMaxX();

                assertTrue(resetMaxX <= previewMaxX + 1.0,
                        "Row 1 Reset button clipped in " + lang + ": resetMaxX=" + resetMaxX + ", previewMaxX=" + previewMaxX);
                assertTrue(showNumbersMaxX <= previewMaxX + 1.0,
                        "Row 2 Numbers toggle clipped in " + lang + ": showNumbersMaxX=" + showNumbersMaxX + ", previewMaxX=" + previewMaxX);
                assertTrue(loopMaxX <= previewMaxX + 1.0,
                        "Row 3 Loop toggle clipped in " + lang + ": loopMaxX=" + loopMaxX + ", previewMaxX=" + previewMaxX);

                // Xác minh checkbox Nét mờ gợi ý và bộ đếm nét không bị co nhỏ gây dấu ba chấm
                KanjiPracticeCanvas practice = view.getPracticeCanvas();
                assertTrue(practice.getTraceGuideCheckBox().getWidth()
                        >= practice.getTraceGuideCheckBox().prefWidth(-1) - 1.0);
                assertTrue(practice.getStrokeCountLabel().getWidth()
                        >= practice.getStrokeCountLabel().prefWidth(-1) - 1.0);
            }

            // 2. Chuyển sang chữ 1 nét (一): ẩn sạch hàng tốc độ/lặp lại và tắt Loop
            view.setStrokePaths(oneStroke);
            view.applyCss();
            view.layout();
            assertFalse(view.getPlaybackOptionsRow().isVisible());
            assertFalse(view.getPlaybackOptionsRow().isManaged());
            assertFalse(view.isLoopEnabled());
            return null;
        });
    }

    @Test
    void shouldRenderStepArrowVectorButtonsWithoutClippingInBothThemes() throws Exception {
        OfflineKanjiDatasetService datasetService = new OfflineKanjiDatasetService();
        List<String> sunStrokes = datasetService.findStrokePaths("日");
        assertEquals(4, sunStrokes.size());

        runOnFxThread(() -> {
            LocalizationManager i18n = new LocalizationManager("vi");
            KanjiStrokeOrderView view = new KanjiStrokeOrderView(i18n);
            view.setStrokePaths(sunStrokes);
            view.jumpToStroke(2);

            Scene scene = new Scene(view, 620, 420);
            List<Button> stepButtons = List.of(view.getPrevButton(), view.getNextButton());

            for (String stylesheet : List.of("/css/dark-theme.css", "/css/light-theme.css")) {
                scene.getStylesheets().setAll(getClass().getResource(stylesheet).toExternalForm());
                view.applyCss();
                view.layout();

                for (Button button : stepButtons) {
                    assertEquals(ContentDisplay.GRAPHIC_ONLY, button.getContentDisplay());
                    assertTrue(button.getStyleClass().contains("kanji-stroke-step-btn"));
                    Node graphic = button.getGraphic();
                    assertNotNull(graphic, "Step button must have vector graphic in " + stylesheet);
                    assertFalse(graphic.lookupAll(".vector-icon").isEmpty(),
                            "Step button graphic must contain .vector-icon in " + stylesheet);

                    double innerWidth = button.getWidth()
                            - button.getInsets().getLeft()
                            - button.getInsets().getRight();
                    double graphicWidth = graphic.getLayoutBounds().getWidth();
                    assertTrue(innerWidth >= 14.0,
                            "Step button inner width too narrow in " + stylesheet + ": " + innerWidth);
                    assertTrue(innerWidth >= graphicWidth,
                            "Step button clipped vector graphic in " + stylesheet
                                    + ": innerWidth=" + innerWidth + " < graphicWidth=" + graphicWidth);
                }
            }

            // Xác minh accessibleText đồng bộ theo tooltip khi chuyển ngôn ngữ VI <-> EN
            assertEquals(i18n.get("kanji.stroke.previous"), view.getPrevButton().getAccessibleText());
            assertEquals(i18n.get("kanji.stroke.next"), view.getNextButton().getAccessibleText());
            i18n.setLanguage("en");
            assertEquals(i18n.get("kanji.stroke.previous"), view.getPrevButton().getAccessibleText());
            assertEquals(i18n.get("kanji.stroke.next"), view.getNextButton().getAccessibleText());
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
