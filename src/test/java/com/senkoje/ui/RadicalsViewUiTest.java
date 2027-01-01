package com.senkoje.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.app.ApplicationContainer;
import com.senkoje.application.service.RadicalService.RadicalItem;
import com.senkoje.domain.model.RadicalCategory;
import com.senkoje.domain.model.RadicalMasteryStatus;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.infrastructure.config.AppDataPathResolver;
import com.senkoje.presentation.component.KanjiStrokeOrderView;
import com.senkoje.presentation.component.RadicalDetailPane;
import com.senkoje.presentation.component.RadicalDetailPane.PresentationMode;
import com.senkoje.presentation.controller.MainShellController;
import com.senkoje.presentation.controller.RadicalsController;
import com.senkoje.presentation.controller.RadicalsController.FilterMode;
import com.senkoje.presentation.controller.RadicalsController.FilterOption;
import com.senkoje.presentation.controller.RadicalsController.ViewMode;
import com.senkoje.presentation.navigation.NavigationSection;
import com.senkoje.presentation.theme.ThemeManager;
import com.senkoje.presentation.view.RadicalDetailWindow;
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
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.SnapshotParameters;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Kiểm thử giao diện JavaFX cho màn hình 214 Bộ thủ Khang Hy rút gọn 2 tab (Học bộ thủ + Tổng quan)
 * ở cả Chế độ tối và Chế độ sáng, xác minh KanjiStrokeOrderView nhúng trực tiếp và đồng bộ tiến độ 100%.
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
        Platform.setImplicitExit(false);
    }

    @Test
    void shouldLoadTwoTabStudyStudioUpdateStrokeOrderSyncBatchProgressAndRespectLanguageRule(@TempDir Path tempDir)
            throws Exception {
        Path dbPath = tempDir.resolve("radicals-ui.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            // Tạo tiến độ mẫu cho vòng tròn Bento và thanh Đang mở gần đây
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

            // Đợi Tab 1 (Học bộ thủ - mặc định) nạp xong danh sách bộ thủ và bộ đếm 4 / 214
            waitForFxCondition(() -> {
                Label masteryPill = (Label) shellRootRef.get().lookup("#masterySummaryPill");
                GridPane tileGrid = (GridPane) shellRootRef.get().lookup("#studyTileGridPane");
                return masteryPill != null && masteryPill.getText().contains("4 / 214")
                        && tileGrid != null && !tileGrid.getChildren().isEmpty();
            });

            // Chọn bộ #85 (水 - Thủy) để xác minh nghĩa, mẹo nhớ, vị trí, công thức và KanjiStrokeOrderView
            runOnFxThread(() -> {
                Node tile85 = shellRootRef.get().lookup("#studyTile_85");
                assertNotNull(tile85, "Ô bộ thủ #85 (Thủy) phải có mặt trong lưới cột trái");
                tile85.fireEvent(new javafx.scene.input.MouseEvent(
                        javafx.scene.input.MouseEvent.MOUSE_CLICKED,
                        10, 10, 10, 10,
                        javafx.scene.input.MouseButton.PRIMARY, 1,
                        false, false, false, false,
                        true, false, false, true, false, false, null
                ));
                shellRootRef.get().applyCss();
                shellRootRef.get().layout();
                return null;
            });

            waitForFxCondition(() -> {
                Label heroTitle = (Label) shellRootRef.get().lookup("#studyHeroTitleLabel");
                return heroTitle != null && heroTitle.getText().contains("#85");
            });

            runOnFxThread(() -> {
                Label heroGlyph = (Label) shellRootRef.get().lookup("#studyHeroGlyphLabel");
                Label meaningPrefix = (Label) shellRootRef.get().lookup("#studyMeaningPrefixLabel");
                Label meaning = (Label) shellRootRef.get().lookup("#studyMeaningValueLabel");
                ToggleButton toggleEn = (ToggleButton) shellRootRef.get().lookup("#studyToggleEnglishButton");
                Label meaningEn = (Label) shellRootRef.get().lookup("#studyMeaningEnLabel");
                Label mnemonic = (Label) shellRootRef.get().lookup("#studyMnemonicValueLabel");
                Label position = (Label) shellRootRef.get().lookup("#studyHeroPositionLabel");
                HBox positionBadgeBox = (HBox) shellRootRef.get().lookup("#studyPositionBadgeBox");
                FlowPane formulas = (FlowPane) shellRootRef.get().lookup("#studyFormulasPane");
                VBox mnemonicCard = (VBox) shellRootRef.get().lookup("#studyMnemonicCard");
                VBox formulasCard = (VBox) shellRootRef.get().lookup("#studyFormulasCard");
                Button learnedBtn = (Button) shellRootRef.get().lookup("#studyToggleLearnedButton");
                Button addDeckBtn = (Button) shellRootRef.get().lookup("#studyAddToDeckButton");
                KanjiStrokeOrderView strokeView = (KanjiStrokeOrderView) shellRootRef.get().lookup("#radicalStrokeOrderView");

                assertEquals("水", heroGlyph.getText());
                assertFalse(meaning.getText().isBlank());
                assertFalse(mnemonic.getText().isBlank());
                assertTrue(position.getText().contains("Hen"));
                assertFalse(formulas.getChildren().isEmpty(), "Phải hiển thị công thức ghép chữ");
                assertNotNull(strokeView, "Phải nhúng trực tiếp KanjiStrokeOrderView");
                assertEquals(4, strokeView.getTotalStrokes(), "Bộ 水 phải nạp đúng 4 nét từ KanjiVG");
                assertNotNull(strokeView.getPracticeCanvas(), "Phải có bảng luyện viết tay");

                // Kiểm tra nút EN mặc định TẮT ở chế độ tiếng Việt và các phần tử trên dòng Nghĩa thẳng đường tâm ngang (<= 2.5px)
                assertFalse(toggleEn.isSelected(), "Nút EN phải mặc định tắt ở chế độ tiếng Việt");
                assertFalse(meaningEn.isVisible(), "Nghĩa tiếng Anh phải ẩn mặc định khi chưa bật nút EN");
                assertCenterLinesAligned(2.5, meaningPrefix, meaning, toggleEn);

                // Bật EN -> meaningEn hiện ra và tất cả phần tử vẫn thẳng đường tâm ngang
                toggleEn.fire();
                shellRootRef.get().applyCss();
                shellRootRef.get().layout();
                assertTrue(toggleEn.isSelected());
                assertTrue(meaningEn.isVisible());
                assertCenterLinesAligned(2.5, meaningPrefix, meaning, toggleEn, meaningEn);

                // Tắt lại EN -> meaningEn ẩn sạch, đường tâm ngang không xê dịch
                toggleEn.fire();
                shellRootRef.get().applyCss();
                shellRootRef.get().layout();
                assertFalse(toggleEn.isSelected());
                assertFalse(meaningEn.isVisible());
                assertCenterLinesAligned(2.5, meaningPrefix, meaning, toggleEn);

                // Kiểm tra huy hiệu vị trí dùng hình chữ nhật bo góc (radius = 8), không phải viên thuốc 999
                assertNotNull(positionBadgeBox.getBackground());
                double badgeRadius = positionBadgeBox.getBackground().getFills().getFirst().getRadii().getTopLeftHorizontalRadius();
                assertTrue(badgeRadius >= 6.0 && badgeRadius <= 12.0,
                        "Huy hiệu vị trí phải dùng bo góc chữ nhật (8px), nhận được: " + badgeRadius);

                // Kiểm tra 2 thẻ Mẹo ghi nhớ và Công thức ghép chữ bằng đỉnh và bằng chiều cao
                Bounds mnemonicBounds = mnemonicCard.localToScene(mnemonicCard.getBoundsInLocal());
                Bounds formulasBounds = formulasCard.localToScene(formulasCard.getBoundsInLocal());
                assertEquals(mnemonicBounds.getMinY(), formulasBounds.getMinY(), 1.5,
                        "Thẻ Mẹo ghi nhớ và Công thức ghép chữ phải thẳng hàng cạnh trên");
                assertEquals(mnemonicBounds.getHeight(), formulasBounds.getHeight(), 1.5,
                        "Thẻ Mẹo ghi nhớ và Công thức ghép chữ phải có cùng chiều cao");

                // Kiểm tra 3 nút hành động Hero cùng bề rộng và thẳng cạnh phải
                Button popOutBtn = (Button) shellRootRef.get().lookup("#studyPopOutButton");
                assertNotNull(popOutBtn);
                Bounds learnedBounds = learnedBtn.localToScene(learnedBtn.getBoundsInLocal());
                Bounds addDeckBounds = addDeckBtn.localToScene(addDeckBtn.getBoundsInLocal());
                Bounds popOutBounds = popOutBtn.localToScene(popOutBtn.getBoundsInLocal());
                assertEquals(learnedBounds.getWidth(), addDeckBounds.getWidth(), 1.0,
                        "Hai nút hành động Hero phải có cùng bề rộng");
                assertEquals(learnedBounds.getWidth(), popOutBounds.getWidth(), 1.0,
                        "Nút mở cửa sổ riêng phải có cùng bề rộng");
                assertEquals(learnedBounds.getMaxX(), addDeckBounds.getMaxX(), 1.0,
                        "Hai nút hành động Hero phải thẳng cạnh phải");
                assertEquals(learnedBounds.getMaxX(), popOutBounds.getMaxX(), 1.0,
                        "Nút mở cửa sổ riêng phải thẳng cạnh phải");

                // Kiểm tra cố định bề rộng Phát <-> Tạm dừng: cột luyện viết tay KHÔNG dịch chuyển quá 0.5px
                double practiceXBefore = strokeView.getPracticeCanvas().localToScene(0, 0).getX();
                Bounds previewBoundsBefore = strokeView.getPreviewColumn().localToScene(
                        strokeView.getPreviewColumn().getBoundsInLocal());
                double gapBefore = practiceXBefore - previewBoundsBefore.getMaxX();

                // Kiểm tra Hiện bước viết và Quay lại nét / Tẩy hết thẳng hàng tâm ngang (<= 2.0px)
                assertCenterLinesAligned(
                        2.0,
                        strokeView.getShowStepsToggle(),
                        strokeView.getPracticeCanvas().getUndoButton(),
                        strokeView.getPracticeCanvas().getClearButton()
                );

                // Xác minh bộ nhiều nét (#85 水 - 4 nét) hiển thị đầy đủ 4 nút điều khiển nhiều nét (<, >, Đặt lại, Hiện bước viết)
                assertTrue(strokeView.getPrevButton().isVisible() && strokeView.getPrevButton().isManaged(),
                        "Bộ nhiều nét phải hiển thị nút lùi nét <");
                assertTrue(strokeView.getNextButton().isVisible() && strokeView.getNextButton().isManaged(),
                        "Bộ nhiều nét phải hiển thị nút tiến nét >");
                assertTrue(strokeView.getResetButton().isVisible() && strokeView.getResetButton().isManaged(),
                        "Bộ nhiều nét phải hiển thị nút Đặt lại");
                assertTrue(strokeView.getShowStepsToggle().isVisible() && strokeView.getShowStepsToggle().isManaged(),
                        "Bộ nhiều nét phải hiển thị nút Hiện bước viết");

                // Xác minh nút Phát cố định rộng >= 100px để không cắt chữ ở cả Phát và Tạm dừng
                assertTrue(strokeView.getPlayPauseButton().getWidth() >= 100.0);
                assertEquals("Phát", strokeView.getPlayPauseButton().getText());

                return null;
            });

            captureScreenshotIfRequested(sceneRef.get(), "radicals_study_dark.png");

            // Cuộn xuống khối Thứ tự nét để ảnh radicals_stroke_* hiển thị trọn vẹn 2 hàng nút điều khiển
            runOnFxThread(() -> {
                javafx.scene.control.ScrollPane detailScroll =
                        (javafx.scene.control.ScrollPane) shellRootRef.get().lookup("#studyDetailScrollPane");
                if (detailScroll != null) {
                    detailScroll.setVvalue(1.0);
                }
                shellRootRef.get().applyCss();
                shellRootRef.get().layout();
                return null;
            });
            captureScreenshotIfRequested(sceneRef.get(), "radicals_stroke_play_dark.png");

            // Bấm Phát -> chuyển sang trạng thái Tạm dừng và xác minh bảng luyện viết tay đứng yên tuyệt đối
            runOnFxThread(() -> {
                KanjiStrokeOrderView strokeView = (KanjiStrokeOrderView) shellRootRef.get().lookup("#radicalStrokeOrderView");
                double practiceXBefore = strokeView.getPracticeCanvas().localToScene(0, 0).getX();
                Bounds previewBoundsBefore = strokeView.getPreviewColumn().localToScene(
                        strokeView.getPreviewColumn().getBoundsInLocal());
                double gapBefore = practiceXBefore - previewBoundsBefore.getMaxX();

                strokeView.play();
                shellRootRef.get().applyCss();
                shellRootRef.get().layout();

                assertEquals("Tạm dừng", strokeView.getPlayPauseButton().getText());
                double practiceXAfter = strokeView.getPracticeCanvas().localToScene(0, 0).getX();
                Bounds previewBoundsAfter = strokeView.getPreviewColumn().localToScene(
                        strokeView.getPreviewColumn().getBoundsInLocal());
                double gapAfter = practiceXAfter - previewBoundsAfter.getMaxX();

                assertEquals(practiceXBefore, practiceXAfter, 0.5,
                        "Vị trí X của bảng luyện viết tay không được dịch chuyển khi đổi Phát <-> Tạm dừng");
                assertEquals(gapBefore, gapAfter, 0.5,
                        "Khoảng cách giữa 2 khung vẽ không được thay đổi khi đổi Phát <-> Tạm dừng");
                return null;
            });

            captureScreenshotIfRequested(sceneRef.get(), "radicals_stroke_pause_dark.png");

            // Dừng hoạt ảnh trước khi chuyển bộ thủ khác và kiểm tra tách cửa sổ nổi đa cửa sổ
            runOnFxThread(() -> {
                KanjiStrokeOrderView strokeView = (KanjiStrokeOrderView) shellRootRef.get().lookup("#radicalStrokeOrderView");
                strokeView.pause();
                Button popOutBtn = (Button) shellRootRef.get().lookup("#studyPopOutButton");
                popOutBtn.fire();
                assertEquals(1, RadicalDetailWindow.getOpenWindowCount(), "Phải mở được cửa sổ riêng cho bộ #85");
                return null;
            });

            // Chọn bộ 1 nét (#1 一 - Nhất) để xác minh ẩn nút < và > nhưng không làm dịch chuyển bảng luyện viết tay
            runOnFxThread(() -> {
                KanjiStrokeOrderView strokeView = (KanjiStrokeOrderView) shellRootRef.get().lookup("#radicalStrokeOrderView");
                double practiceXMultiStroke = strokeView.getPracticeCanvas().localToScene(0, 0).getX();
                Node tile1 = shellRootRef.get().lookup("#studyTile_1");
                assertNotNull(tile1, "Ô bộ thủ #1 (Nhất) phải có mặt trong lưới");
                tile1.fireEvent(new javafx.scene.input.MouseEvent(
                        javafx.scene.input.MouseEvent.MOUSE_CLICKED,
                        10, 10, 10, 10,
                        javafx.scene.input.MouseButton.PRIMARY, 1,
                        false, false, false, false,
                        true, false, false, true, false, false, null
                ));
                shellRootRef.get().applyCss();
                shellRootRef.get().layout();

                assertEquals(1, strokeView.getTotalStrokes(), "Bộ #1 一 phải có đúng 1 nét");
                assertFalse(strokeView.getPrevButton().isVisible(), "Bộ 1 nét phải ẩn nút lùi nét <");
                assertFalse(strokeView.getPrevButton().isManaged(), "Bộ 1 nét phải bỏ chiếm chỗ nút lùi nét <");
                assertFalse(strokeView.getNextButton().isVisible(), "Bộ 1 nét phải ẩn nút tiến nét >");
                assertFalse(strokeView.getNextButton().isManaged(), "Bộ 1 nét phải bỏ chiếm chỗ nút tiến nét >");
                assertFalse(strokeView.getResetButton().isVisible(), "Bộ 1 nét phải ẩn nút Đặt lại");
                assertFalse(strokeView.getResetButton().isManaged(), "Bộ 1 nét phải bỏ chiếm chỗ nút Đặt lại");
                assertFalse(strokeView.getShowStepsToggle().isVisible(), "Bộ 1 nét phải ẩn nút Hiện bước viết");
                assertFalse(strokeView.getShowStepsToggle().isManaged(), "Bộ 1 nét phải bỏ chiếm chỗ nút Hiện bước viết");
                assertFalse(strokeView.getPlaybackOptionsRow().isVisible(), "Bộ 1 nét phải ẩn hàng tốc độ và lặp lại");
                assertFalse(strokeView.getPlaybackOptionsRow().isManaged(), "Bộ 1 nét phải bỏ chiếm chỗ hàng tốc độ và lặp lại");
                assertFalse(strokeView.getStepsStrip().isVisible(), "Bộ 1 nét phải ẩn dải bước viết");
                double practiceXOneStroke = strokeView.getPracticeCanvas().localToScene(0, 0).getX();
                assertEquals(practiceXMultiStroke, practiceXOneStroke, 0.5,
                        "Bảng luyện viết tay không được dịch ngang khi chuyển từ bộ nhiều nét sang bộ 1 nét");
                return null;
            });

            // Chọn bộ #214 (龠 - Dược, 17 nét, không có dữ liệu KanjiVG) để xác minh căn dòng Nghĩa + thông báo dự phòng sạch
            runOnFxThread(() -> {
                Node tile214 = shellRootRef.get().lookup("#studyTile_214");
                assertNotNull(tile214, "Ô bộ thủ #214 (Dược) phải có mặt trong lưới");
                tile214.fireEvent(new javafx.scene.input.MouseEvent(
                        javafx.scene.input.MouseEvent.MOUSE_CLICKED,
                        10, 10, 10, 10,
                        javafx.scene.input.MouseButton.PRIMARY, 1,
                        false, false, false, false,
                        true, false, false, true, false, false, null
                ));
                shellRootRef.get().applyCss();
                shellRootRef.get().layout();
                return null;
            });

            waitForFxCondition(() -> {
                Label heroTitle = (Label) shellRootRef.get().lookup("#studyHeroTitleLabel");
                return heroTitle != null && heroTitle.getText().contains("#214");
            });

            runOnFxThread(() -> {
                shellRootRef.get().applyCss();
                shellRootRef.get().layout();
                Label meaningPrefix = (Label) shellRootRef.get().lookup("#studyMeaningPrefixLabel");
                Label meaning = (Label) shellRootRef.get().lookup("#studyMeaningValueLabel");
                ToggleButton toggleEn = (ToggleButton) shellRootRef.get().lookup("#studyToggleEnglishButton");
                assertFalse(toggleEn.isSelected());
                assertCenterLinesAligned(2.5, meaningPrefix, meaning, toggleEn);

                KanjiStrokeOrderView strokeView = (KanjiStrokeOrderView) shellRootRef.get().lookup("#radicalStrokeOrderView");
                assertEquals(17, strokeView.getTotalStrokes(),
                        "Bộ #214 龠 phải nạp đủ 17 nét từ radical_strokes.json");
                assertFalse(strokeView.getUnavailableLabel().isVisible(),
                        "Bộ #214 龠 đã có dữ liệu nét viết nên không còn hiển thị thông báo chưa có dữ liệu");
                assertTrue(strokeView.getPracticeCanvas().isVisible(),
                        "Bảng luyện viết tay phải hiển thị cho bộ #214 龠");
                return null;
            });

            captureScreenshotIfRequested(sceneRef.get(), "radicals_study_214_dark.png");

            // Mở thêm cửa sổ riêng cho #214 song song với #85 rồi đóng sạch toàn bộ cửa sổ nổi
            runOnFxThread(() -> {
                Button popOutBtn = (Button) shellRootRef.get().lookup("#studyPopOutButton");
                popOutBtn.fire();
                assertEquals(2, RadicalDetailWindow.getOpenWindowCount(),
                        "Phải hỗ trợ mở song song nhiều cửa sổ bộ thủ cùng lúc");
                RadicalDetailWindow.closeAllOpenWindows();
                assertEquals(0, RadicalDetailWindow.getOpenWindowCount());
                return null;
            });

            // Xác minh chuyển vòng 3 trạng thái trên nút Hero: bộ #214 từ UNLEARNED -> LEARNING cập nhật chấm hổ phách và Bento learningBigCountLabel (2 -> 3)
            runOnFxThread(() -> {
                Button learnedBtn = (Button) shellRootRef.get().lookup("#studyToggleLearnedButton");
                learnedBtn.fire();
                return null;
            });

            waitForFxCondition(() -> {
                Label learningBig = (Label) shellRootRef.get().lookup("#learningBigCountLabel");
                Node dot214 = shellRootRef.get().lookup("#studyTileDot_214");
                return learningBig != null && "3".equals(learningBig.getText())
                        && dot214 != null && dot214.getStyleClass().contains("radical-dot-learning");
            });

            // Xác minh bộ lọc trạng thái Đang học hiển thị đúng 3 bộ thủ (#61, #86, #214)
            runOnFxThread(() -> {
                Button learningFilterBtn = (Button) shellRootRef.get().lookup("#statusFilterLearningBtn");
                assertNotNull(learningFilterBtn);
                learningFilterBtn.fire();
                return null;
            });

            waitForFxCondition(() -> {
                GridPane tileGrid = (GridPane) shellRootRef.get().lookup("#studyTileGridPane");
                return tileGrid != null && tileGrid.getChildren().size() == 3
                        && shellRootRef.get().lookup("#studyTile_214") != null;
            });

            // Khôi phục lọc Tất cả trước khi chuyển sang Tab 2
            runOnFxThread(() -> {
                Button allFilterBtn = (Button) shellRootRef.get().lookup("#statusFilterAllBtn");
                allFilterBtn.fire();
                return null;
            });

            waitForFxCondition(() -> {
                GridPane tileGrid = (GridPane) shellRootRef.get().lookup("#studyTileGridPane");
                return tileGrid != null && tileGrid.getChildren().size() == 214;
            });

            // Chuyển sang Tab 2 (Tổng quan - Bento) ở Dark Mode và xác minh vừa khít 1280x720 cho cả VI và EN
            runOnFxThread(() -> {
                Button overviewTab = (Button) shellRootRef.get().lookup("#overviewTabButton");
                assertNotNull(overviewTab);
                overviewTab.fire();
                shellRootRef.get().applyCss();
                shellRootRef.get().layout();
                Label milestoneTitle = (Label) shellRootRef.get().lookup("#milestoneCardTitleLabel");
                Label milestoneCount = (Label) shellRootRef.get().lookup("#milestoneCountLabel");
                assertTrue(milestoneTitle.getText().contains("59"),
                        "Tiêu đề mục tiêu bộ phổ biến phải hiển thị đúng 59: " + milestoneTitle.getText());
                assertTrue(milestoneCount.getText().endsWith("/ 59"),
                        "Bộ đếm mục tiêu bộ phổ biến phải có mẫu số 59: " + milestoneCount.getText());

                javafx.scene.control.ScrollPane overviewScroll =
                        (javafx.scene.control.ScrollPane) shellRootRef.get().lookup("#overviewScrollPane");
                VBox overviewContent = (VBox) shellRootRef.get().lookup("#overviewContentBox");
                HBox recentBar = (HBox) shellRootRef.get().lookup("#recentBarBox");
                Button syncDeckBtn = (Button) shellRootRef.get().lookup("#syncCommonRadicalsDeckButton");
                assertNotNull(overviewScroll);
                assertNotNull(overviewContent);
                assertNotNull(recentBar);
                assertNotNull(syncDeckBtn);

                for (String lang : java.util.List.of("vi", "en")) {
                    container.getLocalizationManager().setLanguage(lang);
                    shellRootRef.get().applyCss();
                    shellRootRef.get().layout();
                    shellRootRef.get().applyCss();
                    shellRootRef.get().layout();

                    double contentHeight = overviewContent.getBoundsInLocal().getHeight();
                    double viewportHeight = overviewScroll.getViewportBounds().getHeight();
                    assertTrue(
                            contentHeight <= viewportHeight + 1.0,
                            "Bento overview content overflows viewport at 1280x720 in lang=" + lang
                                    + ": contentHeight=" + contentHeight + " > viewportHeight=" + viewportHeight
                    );

                    Bounds recentBounds = recentBar.localToScene(recentBar.getBoundsInLocal());
                    Bounds scrollBounds = overviewScroll.localToScene(overviewScroll.getBoundsInLocal());
                    assertTrue(
                            recentBounds.getMaxY() <= scrollBounds.getMaxY() + 1.0,
                            "Bottom recentBarBox clipped at 1280x720 in lang=" + lang
                                    + ": recentMaxY=" + recentBounds.getMaxY()
                                    + " > scrollMaxY=" + scrollBounds.getMaxY()
                    );
                    assertTrue(
                            syncDeckBtn.getWidth() + 0.5 >= syncDeckBtn.prefWidth(-1),
                            "syncCommonRadicalsDeckButton truncated in lang=" + lang
                    );
                }
                container.getLocalizationManager().setLanguage("vi");
                shellRootRef.get().applyCss();
                shellRootRef.get().layout();
                return null;
            });
            Thread.sleep(150);
            captureScreenshotIfRequested(sceneRef.get(), "radicals_bento_dark.png");

            // Nhấp thẻ mục tiêu bộ phổ biến trên Tab 2 -> nhảy thẳng sang Tab 1 bật lọc Phổ biến (59 bộ)
            runOnFxThread(() -> {
                Node milestoneCard = shellRootRef.get().lookup("#milestoneCardBox");
                assertNotNull(milestoneCard);
                milestoneCard.fireEvent(new javafx.scene.input.MouseEvent(
                        javafx.scene.input.MouseEvent.MOUSE_CLICKED,
                        10, 10, 10, 10,
                        javafx.scene.input.MouseButton.PRIMARY, 1,
                        false, false, false, false,
                        true, false, false, true, false, false, null
                ));
                return null;
            });

            waitForFxCondition(() -> {
                ToggleButton commonToggle = (ToggleButton) shellRootRef.get().lookup("#commonOnlyToggleBtn");
                GridPane tileGrid = (GridPane) shellRootRef.get().lookup("#studyTileGridPane");
                return commonToggle != null && commonToggle.isSelected()
                        && tileGrid != null && tileGrid.getChildren().size() == 59;
            });

            // Tắt bộ lọc Phổ biến, lọc nhóm "1 nét" và nhấn đánh dấu cả nhóm đã học -> xác minh đồng bộ tức thì
            runOnFxThread(() -> {
                ToggleButton commonToggle = (ToggleButton) shellRootRef.get().lookup("#commonOnlyToggleBtn");
                commonToggle.fire();
                @SuppressWarnings("unchecked")
                ComboBox<FilterOption> filterCombo = (ComboBox<FilterOption>) shellRootRef.get().lookup("#studyFilterComboBox");
                assertNotNull(filterCombo);
                filterCombo.getItems().stream()
                        .filter(opt -> "STROKE_1".equals(opt.key()))
                        .findFirst()
                        .ifPresent(filterCombo::setValue);
                return null;
            });

            waitForFxCondition(() -> {
                Button groupBtn = (Button) shellRootRef.get().lookup("#groupMarkLearnedButton");
                GridPane tileGrid = (GridPane) shellRootRef.get().lookup("#studyTileGridPane");
                return groupBtn != null && groupBtn.isVisible() && tileGrid != null && tileGrid.getChildren().size() == 6;
            });

            runOnFxThread(() -> {
                Button groupBtn = (Button) shellRootRef.get().lookup("#groupMarkLearnedButton");
                groupBtn.fire();
                return null;
            });

            // 4 bộ ban đầu + 6 bộ 1 nét = 10 / 214 đã học trên cả cột trái lẫn tiêu đề và Tab Tổng quan
            waitForFxCondition(() -> {
                Label masteryPill = (Label) shellRootRef.get().lookup("#masterySummaryPill");
                Label leftProgress = (Label) shellRootRef.get().lookup("#studyProgressLabel");
                Label overviewMastered = (Label) shellRootRef.get().lookup("#masteredCountValueLabel");
                return masteryPill != null && masteryPill.getText().contains("10 / 214")
                        && leftProgress != null && leftProgress.getText().contains("10 / 214")
                        && overviewMastered != null && "10".equals(overviewMastered.getText());
            });

            // Xác minh chính tả Nyō và tùy chọn STANDALONE (40 bộ thủ) trong bộ lọc Vị trí
            runOnFxThread(() -> {
                Button posModeBtn = (Button) shellRootRef.get().lookup("#filterModePositionBtn");
                posModeBtn.fire();
                @SuppressWarnings("unchecked")
                ComboBox<FilterOption> filterCombo = (ComboBox<FilterOption>) shellRootRef.get().lookup("#studyFilterComboBox");
                boolean hasNyo = filterCombo.getItems().stream()
                        .anyMatch(opt -> "NYO".equals(opt.key()));
                assertTrue(hasNyo, "Bộ lọc Vị trí phải có tùy chọn NYO");
                assertTrue(container.getLocalizationManager().get("radicals.position.nyo").contains("Nyō"),
                        "Nhãn vị trí NYO phải giữ đúng chính tả Nyō");
                boolean hasStandalone = filterCombo.getItems().stream()
                        .anyMatch(opt -> "STANDALONE".equals(opt.key()));
                assertTrue(hasStandalone, "Bộ lọc Vị trí phải có tùy chọn STANDALONE");
                filterCombo.getItems().stream()
                        .filter(opt -> "STANDALONE".equals(opt.key()))
                        .findFirst()
                        .ifPresent(filterCombo::setValue);
                return null;
            });

            waitForFxCondition(() -> {
                GridPane tileGrid = (GridPane) shellRootRef.get().lookup("#studyTileGridPane");
                return tileGrid != null && tileGrid.getChildren().size() == 40;
            });

            // Chuyển sang Light Mode, mở lại bộ #85 (水) để chụp ảnh đối chiếu Light Mode
            runOnFxThread(() -> {
                container.getThemeManager().setTheme("light");
                assertTrue(sceneRef.get().getStylesheets().stream()
                        .anyMatch(url -> url.endsWith(ThemeManager.LIGHT_THEME_STYLESHEET)));
                Button strokeModeBtn = (Button) shellRootRef.get().lookup("#filterModeStrokeBtn");
                strokeModeBtn.fire();
                return null;
            });

            waitForFxCondition(() -> shellRootRef.get().lookup("#studyTile_85") != null);

            runOnFxThread(() -> {
                Node tile85 = shellRootRef.get().lookup("#studyTile_85");
                tile85.fireEvent(new javafx.scene.input.MouseEvent(
                        javafx.scene.input.MouseEvent.MOUSE_CLICKED,
                        10, 10, 10, 10,
                        javafx.scene.input.MouseButton.PRIMARY, 1,
                        false, false, false, false,
                        true, false, false, true, false, false, null
                ));
                shellRootRef.get().applyCss();
                shellRootRef.get().layout();
                return null;
            });
            Thread.sleep(150);
            captureScreenshotIfRequested(sceneRef.get(), "radicals_study_light.png");
            runOnFxThread(() -> {
                javafx.scene.control.ScrollPane detailScroll =
                        (javafx.scene.control.ScrollPane) shellRootRef.get().lookup("#studyDetailScrollPane");
                if (detailScroll != null) {
                    detailScroll.setVvalue(1.0);
                }
                shellRootRef.get().applyCss();
                shellRootRef.get().layout();
                return null;
            });
            captureScreenshotIfRequested(sceneRef.get(), "radicals_stroke_play_light.png");

            // Chụp Tab 2 Tổng quan ở Light Mode (đã đồng bộ 10 / 214)
            runOnFxThread(() -> {
                Button overviewTab = (Button) shellRootRef.get().lookup("#overviewTabButton");
                overviewTab.fire();
                shellRootRef.get().applyCss();
                shellRootRef.get().layout();
                return null;
            });
            Thread.sleep(150);
            captureScreenshotIfRequested(sceneRef.get(), "radicals_bento_light.png");

            // Nhấp thẻ chủ đề Thiên nhiên & Thời tiết từ Tab 2 -> phải nhảy thẳng sang Tab 1 lọc theo chủ đề đó
            runOnFxThread(() -> {
                Node natureCard = shellRootRef.get().lookup("#categoryCard_" + RadicalCategory.NATURE_WEATHER.name());
                assertNotNull(natureCard);
                natureCard.fireEvent(new javafx.scene.input.MouseEvent(
                        javafx.scene.input.MouseEvent.MOUSE_CLICKED,
                        10, 10, 10, 10,
                        javafx.scene.input.MouseButton.PRIMARY, 1,
                        false, false, false, false,
                        true, false, false, true, false, false, null
                ));
                return null;
            });

            waitForFxCondition(() -> {
                Node studySplit = shellRootRef.get().lookup("#studySplitPane");
                return studySplit != null && studySplit.isVisible();
            });

            // Quy tắc ngôn ngữ: đổi sang học Tiếng Anh (EN) -> ẩn mục 214 Bộ thủ và quay về Tổng quan
            runOnFxThread(() -> {
                container.getAppSettingsService().setLearningLanguage(TargetLanguage.EN);
                return null;
            });

            waitForFxCondition(() -> {
                Button navRadicals = (Button) shellRootRef.get().lookup("#navRadicalsButton");
                return navRadicals != null && !navRadicals.isVisible() && !navRadicals.isManaged()
                        && shellRef.get().getActiveSection() == NavigationSection.DASHBOARD;
            });

            // Xác minh RadicalsController độc lập khởi tạo mặc định ở ViewMode.STUDY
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
                assertEquals(ViewMode.STUDY, standalone.getActiveViewMode());
                assertEquals(FilterMode.STROKE, standalone.getActiveFilterMode());
                assertNotNull(standalone.getStrokeOrderView());
                standalone.handleShowOverviewTab();
                assertEquals(ViewMode.OVERVIEW, standalone.getActiveViewMode());
                return null;
            });
        }
    }

    @Test
    void shouldExpandAllJouyouKanjiForRadicalAndInvokeOfflineJapaneseTts(@TempDir Path tempDir) throws Exception {
        Path dbPath = tempDir.resolve("radicals-ui-kanji-tts.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            AtomicReference<String> spokenTextRef = new AtomicReference<>();
            AtomicReference<TargetLanguage> spokenLangRef = new AtomicReference<>();
            com.senkoje.infrastructure.tts.TtsManager stubTts = new com.senkoje.infrastructure.tts.TtsManager(
                    container.getAppSettingsService(),
                    new com.senkoje.infrastructure.tts.UnsupportedTtsProvider(),
                    new com.senkoje.infrastructure.tts.UnsupportedTtsProvider(),
                    new com.senkoje.infrastructure.tts.UnsupportedTtsProvider()
            ) {
                @Override
                public com.senkoje.infrastructure.tts.TtsPlaybackResult speak(String text, TargetLanguage language) {
                    spokenTextRef.set(text);
                    spokenLangRef.set(language);
                    return new com.senkoje.infrastructure.tts.TtsPlaybackResult(
                            true, "stub", "tts.status.ok", "");
                }
            };

            AtomicReference<RadicalsController> controllerRef = new AtomicReference<>();
            AtomicReference<Parent> rootRef = new AtomicReference<>();

            runOnFxThread(() -> {
                container.getLocalizationManager().setLanguage("vi");
                RadicalsController controller = new RadicalsController(
                        container.getRadicalService(),
                        container.getKanjiLookupService(),
                        container.getDeckService(),
                        container.getCardService(),
                        container.getLocalizationManager(),
                        container.getThemeManager(),
                        container.getBackgroundTaskExecutor()
                );
                controller.setDictionaryLookupService(container.getDictionaryLookupService());
                controller.setTtsManager(stubTts);

                FXMLLoader loader = new FXMLLoader(RadicalsController.class.getResource("/fxml/radicals-view.fxml"));
                loader.setControllerFactory(type -> controller);
                Parent root = loader.load();
                Scene scene = new Scene(root, 1280, 720);
                container.getThemeManager().registerScene(scene);
                root.applyCss();
                root.layout();

                controllerRef.set(controller);
                rootRef.set(root);
                return null;
            });

            waitForFxCondition(() -> controllerRef.get().getSelectedRadical() != null);

            // Chọn bộ #85 (水 - Thủy) để kiểm tra nút mở rộng tất cả chữ Jouyou Kanji và nút nghe phát âm TTS
            runOnFxThread(() -> {
                var waterItem = container.getRadicalService().findByNumber(85).orElseThrow();
                controllerRef.get().selectRadical(waterItem);
                return null;
            });

            waitForFxCondition(() -> {
                Button showAllBtn = (Button) rootRef.get().lookup("#studyShowAllKanjiButton");
                return showAllBtn != null && showAllBtn.isVisible() && showAllBtn.getText().contains("Jouyou Kanji");
            });

            runOnFxThread(() -> {
                Button showAllBtn = (Button) rootRef.get().lookup("#studyShowAllKanjiButton");
                assertNotNull(showAllBtn);
                assertTrue(showAllBtn.isVisible() && showAllBtn.isManaged());
                showAllBtn.fire();

                Button speakBtn = (Button) rootRef.get().lookup("#studySpeakReadingButton");
                assertNotNull(speakBtn, "studySpeakReadingButton must exist next to reading row");
                assertFalse(speakBtn.isDisabled(), "studySpeakReadingButton must be enabled when TtsManager is set");
                speakBtn.fire();

                // Xác minh nút mũi tên chọn tốc độ TTS nằm ngay cạnh nút loa và lưu tốc độ bền vững
                com.senkoje.presentation.component.TtsSpeedDropdownButton speedBtn =
                        (com.senkoje.presentation.component.TtsSpeedDropdownButton)
                                rootRef.get().lookup("#studySpeakSpeedButton");
                assertNotNull(speedBtn, "studySpeakSpeedButton must exist next to studySpeakReadingButton");
                assertFalse(speedBtn.isDisabled(), "studySpeakSpeedButton must be enabled when TtsManager is set");
                assertEquals(speakBtn.getParent(), speedBtn.getParent(),
                        "Speaker button and speed dropdown must share the split-group container");
                HBox splitGroup = (HBox) speedBtn.getParent();
                splitGroup.applyCss();
                speedBtn.applyCss();
                assertEquals(-1.0, splitGroup.getSpacing(), 0.001,
                        "Split TTS button group must overlap shared 1px center border via CSS -fx-spacing: -1");
                assertNotNull(speedBtn.getBorder(), "Speed dropdown must render full 4-sided border");
                assertFalse(speedBtn.getBorder().getStrokes().isEmpty());
                assertEquals(1.0, speedBtn.getBorder().getStrokes().getFirst().getWidths().getLeft(), 0.001,
                        "Speed dropdown must keep 1px left border for hover/press/open states");

                // Xác minh nâng chiều sâu bằng viewOrder khi mở menu mà không làm đảo vị trí nút con trong HBox
                javafx.stage.Stage probeStage = new javafx.stage.Stage();
                probeStage.setOpacity(0.0);
                probeStage.setX(-10_000);
                probeStage.setY(-10_000);
                probeStage.setScene(rootRef.get().getScene());
                try {
                    probeStage.show();
                    speedBtn.getSpeedMenu().show(speedBtn, javafx.geometry.Side.BOTTOM, 0, 4);
                    assertTrue(speedBtn.getSpeedMenu().isShowing());
                    assertTrue(speedBtn.getStyleClass().contains("tts-speed-dropdown-btn-open"));
                    assertTrue(speedBtn.getViewOrder() < speakBtn.getViewOrder(),
                            "Opening speed dropdown must elevate speedBtn above speakBtn via viewOrder");
                    assertSame(speakBtn, splitGroup.getChildren().get(0));
                    assertSame(speedBtn, splitGroup.getChildren().get(1));
                } finally {
                    speedBtn.getSpeedMenu().hide();
                    probeStage.hide();
                    probeStage.setScene(null);
                }
                assertFalse(speedBtn.getStyleClass().contains("tts-speed-dropdown-btn-open"));

                assertNotNull(speedBtn.getGraphic());
                assertFalse(speedBtn.getGraphic().lookupAll(".vector-icon-solid").isEmpty(),
                        "Speed dropdown must render solid downward triangle vector icon");
                assertEquals(
                        java.util.List.of("0.5x", "0.6x", "0.75x", "0.85x", "1.0x", "1.25x", "1.5x", "2.0x"),
                        speedBtn.getSpeedMenu().getItems().stream()
                                .map(javafx.scene.control.MenuItem::getText)
                                .toList()
                );
                speedBtn.selectRate(1.5);
                return null;
            });

            waitForFxCondition(() -> {
                FlowPane allKanjiPane = (FlowPane) rootRef.get().lookup("#studyAllRadicalKanjiPane");
                return allKanjiPane != null && allKanjiPane.isVisible() && allKanjiPane.getChildren().size() >= 50
                        && "みず".equals(spokenTextRef.get())
                        && Math.abs(stubTts.getSpeechRate() - 1.5) < 0.005;
            });

            runOnFxThread(() -> {
                FlowPane allKanjiPane = (FlowPane) rootRef.get().lookup("#studyAllRadicalKanjiPane");
                assertTrue(allKanjiPane.getChildren().size() >= 50,
                        "Expected dynamic Jouyou Kanji list for radical #85 水 to contain >= 50 Kanji");
                assertTrue(allKanjiPane.getChildren().stream()
                        .anyMatch(node -> "海".equals(node.getUserData())),
                        "Expected 海 inside expanded Jouyou Kanji list for radical #85");
                assertEquals("みず", spokenTextRef.get(),
                        "Radical TTS must speak primary Kana reading before '/'");
                assertEquals(TargetLanguage.JA, spokenLangRef.get());
                assertEquals(1.5, stubTts.getSpeechRate(), 0.005);
                return null;
            });
        }
    }

    @Test
    void shouldRunRadicalQuickDrillUpdatingProgressAndSyncCommonRadicalsDeckWithoutDuplicates(@TempDir Path tempDir)
            throws Exception {
        Path dbPath = tempDir.resolve("radicals-ui-drill-and-deck.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            // Chuẩn bị trạng thái khởi đầu: #1 UNLEARNED, #85 LEARNING, #75 MASTERED
            container.getRadicalService().setStatus(85, RadicalMasteryStatus.LEARNING);
            container.getRadicalService().setStatus(75, RadicalMasteryStatus.MASTERED);

            var allRadicals = container.getRadicalService().listAllRadicals();
            var r1 = container.getRadicalService().findByNumber(1).orElseThrow();
            var r85 = container.getRadicalService().findByNumber(85).orElseThrow();
            var r75 = container.getRadicalService().findByNumber(75).orElseThrow();

            var presetQuestions = com.senkoje.presentation.view.RadicalQuickDrillDialog.generateQuestions(
                    java.util.List.of(r1, r85, r75),
                    allRadicals,
                    3,
                    new java.util.Random(42L)
            );
            assertEquals(3, presetQuestions.size());
            assertEquals(com.senkoje.presentation.view.RadicalQuickDrillDialog.QuestionDirection.GLYPH_TO_MEANING,
                    presetQuestions.get(0).direction());
            assertEquals(com.senkoje.presentation.view.RadicalQuickDrillDialog.QuestionDirection.MEANING_TO_GLYPH,
                    presetQuestions.get(1).direction());

            AtomicReference<com.senkoje.presentation.view.RadicalQuickDrillDialog.DrillSessionContent> drillRef =
                    new AtomicReference<>();

            runOnFxThread(() -> {
                container.getLocalizationManager().setLanguage("vi");
                var content = com.senkoje.presentation.view.RadicalQuickDrillDialog.buildContent(
                        java.util.List.of(r1, r85, r75),
                        container.getRadicalService(),
                        container.getKanjiLookupService(),
                        container.getDictionaryLookupService(),
                        container.getTtsManager(),
                        container.getLocalizationManager(),
                        container.getThemeManager(),
                        container.getBackgroundTaskExecutor(),
                        null,
                        null
                );
                content.startWithQuestions(presetQuestions);
                Scene scene = new Scene(content.root(), 620, 600);
                container.getThemeManager().registerScene(scene);
                drillRef.set(content);
                return null;
            });

            // Trả lời từng câu: đúng câu có mục tiêu #1 và #85, sai câu có mục tiêu #75
            for (int i = 0; i < presetQuestions.size(); i++) {
                var q = presetQuestions.get(i);
                int targetNum = q.target().radical().number();
                int chosenIndex = (targetNum == 75)
                        ? (q.correctIndex() + 1) % q.options().size()
                        : q.correctIndex();
                runOnFxThread(() -> {
                    drillRef.get().selectOption(chosenIndex);
                    drillRef.get().advanceQuestion();
                    return null;
                });
            }

            // Đợi màn hình tổng kết hiển thị và tiến độ SQLite được cập nhật đồng bộ
            waitForFxCondition(() -> drillRef.get().isSessionFinished()
                    && container.getRadicalService().findByNumber(1).orElseThrow().status()
                            == RadicalMasteryStatus.LEARNING
                    && container.getRadicalService().findByNumber(85).orElseThrow().status()
                            == RadicalMasteryStatus.MASTERED
                    && container.getRadicalService().findByNumber(75).orElseThrow().status()
                            == RadicalMasteryStatus.LEARNING);

            runOnFxThread(() -> {
                assertEquals(2, drillRef.get().getCorrectCount());
                Label summaryScore = (Label) drillRef.get().root().lookup("#drillSummaryScoreLabel");
                assertEquals("2 / 3", summaryScore.getText());
                FlowPane missedPane = (FlowPane) drillRef.get().root().lookup("#drillSummaryMissedPane");
                assertEquals(1, missedPane.getChildren().size(), "Expected exactly 1 missed radical chip (#75)");
                return null;
            });

            // Kiểm tra đồng bộ một chạm bộ thẻ FSRS-6 cho 59 bộ thủ phổ biến + chống trùng lặp thẻ
            RadicalsController controller = new RadicalsController(
                    container.getRadicalService(),
                    container.getKanjiLookupService(),
                    container.getDeckService(),
                    container.getCardService(),
                    container.getLocalizationManager(),
                    container.getThemeManager(),
                    container.getBackgroundTaskExecutor()
            );

            RadicalsController.CommonDeckSyncResult firstSync = controller.syncCommonRadicalsDeck();
            assertEquals(59, firstSync.addedCount(), "First sync must add all 59 common radicals");
            assertEquals(0, firstSync.skippedCount());
            assertTrue(container.getCardService().existsByDeckIdAndTerm(firstSync.deck().id(), "水"),
                    "existsByDeckIdAndTerm must detect newly created radical card");

            RadicalsController.CommonDeckSyncResult secondSync = controller.syncCommonRadicalsDeck();
            assertEquals(firstSync.deck().id(), secondSync.deck().id(),
                    "Second sync must reuse existing Common Radicals FSRS deck");
            assertEquals(0, secondSync.addedCount(), "Second sync must skip all duplicate radical cards");
            assertEquals(59, secondSync.skippedCount());
            assertEquals(59, container.getCardService().listCardsByDeck(firstSync.deck().id()).size());
        }
    }

    @Test
    void shouldPrioritizeLearningRadicalsUseSymmetricOptionGridHideDeadAddToDeckAndLocalizeMissedTooltip(
            @TempDir Path tempDir) throws Exception {
        Path dbPath = tempDir.resolve("radicals-ui-review-fixes.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            // Đánh dấu 2 bộ thủ Đang học (#85 水, #75 木) giữa tập hàng chục bộ Chưa thuộc
            container.getRadicalService().setStatus(85, RadicalMasteryStatus.LEARNING);
            container.getRadicalService().setStatus(75, RadicalMasteryStatus.LEARNING);
            var allRadicals = container.getRadicalService().listAllRadicals();
            var unmasteredPool = allRadicals.stream()
                    .filter(item -> item.status() != RadicalMasteryStatus.MASTERED)
                    .toList();

            // 1. Xác minh ưu tiên LEARNING lên đầu phiên ôn tập trước UNLEARNED
            var generated = com.senkoje.presentation.view.RadicalQuickDrillDialog.generateQuestions(
                    unmasteredPool, allRadicals, 10, new java.util.Random(7L));
            assertEquals(10, generated.size());
            java.util.Set<Integer> firstTwoNumbers = java.util.Set.of(
                    generated.get(0).target().radical().number(),
                    generated.get(1).target().radical().number()
            );
            assertEquals(java.util.Set.of(85, 75), firstTwoNumbers,
                    "LEARNING radicals must always be prioritized ahead of UNLEARNED radicals");

            // 2. Xác minh optionsGrid có đúng 2 cột đối xứng 50/50 và tooltip bộ trả lời sai ở chế độ EN dùng tiếng Anh
            var waterItem = container.getRadicalService().findByNumber(85).orElseThrow();
            var singleWaterQuestion = com.senkoje.presentation.view.RadicalQuickDrillDialog.generateQuestions(
                    java.util.List.of(waterItem), allRadicals, 1, new java.util.Random(11L));

            AtomicReference<com.senkoje.presentation.view.RadicalQuickDrillDialog.DrillSessionContent> enDrillRef =
                    new AtomicReference<>();
            runOnFxThread(() -> {
                container.getLocalizationManager().setLanguage("en");
                var content = com.senkoje.presentation.view.RadicalQuickDrillDialog.buildContent(
                        java.util.List.of(waterItem),
                        container.getRadicalService(),
                        container.getKanjiLookupService(),
                        container.getDictionaryLookupService(),
                        container.getTtsManager(),
                        container.getLocalizationManager(),
                        container.getThemeManager(),
                        container.getBackgroundTaskExecutor(),
                        null,
                        null
                );
                content.startWithQuestions(singleWaterQuestion);

                GridPane optionsGrid = content.getOptionsGrid();
                assertEquals(2, optionsGrid.getColumnConstraints().size(),
                        "optionsGrid must define 2 symmetric ColumnConstraints");
                assertEquals(50.0, optionsGrid.getColumnConstraints().get(0).getPercentWidth(), 0.01);
                assertEquals(50.0, optionsGrid.getColumnConstraints().get(1).getPercentWidth(), 0.01);

                // Trả lời sai để kiểm tra chip missed radical ở màn hình tổng kết dùng nghĩa tiếng Anh ("Water"), không lộ "Thủy"
                var q = singleWaterQuestion.getFirst();
                int wrongIdx = (q.correctIndex() + 1) % q.options().size();
                content.selectOption(wrongIdx);
                content.advanceQuestion();
                enDrillRef.set(content);
                return null;
            });

            waitForFxCondition(() -> enDrillRef.get().isSessionFinished());

            runOnFxThread(() -> {
                FlowPane missedPane = (FlowPane) enDrillRef.get().root().lookup("#drillSummaryMissedPane");
                assertEquals(1, missedPane.getChildren().size());
                Button missedChip = (Button) missedPane.getChildren().getFirst();
                assertNotNull(missedChip.getTooltip());
                String tooltipText = missedChip.getTooltip().getText();
                assertTrue(tooltipText.contains("Water"),
                        "Missed radical tooltip in EN locale must use English meaning: " + tooltipText);
                assertFalse(tooltipText.contains("Thủy"),
                        "Missed radical tooltip in EN locale must not leak Vietnamese Sino-Vietnamese: " + tooltipText);
                return null;
            });

            // 3. Xác minh RadicalDetailWindow ẩn sạch nút Thêm vào bộ thẻ khi onAddToDeck == null
            try {
                runOnFxThread(() -> {
                    RadicalDetailWindow.closeAllOpenWindows();
                    var handle = RadicalDetailWindow.show(
                            null,
                            waterItem,
                            container.getRadicalService(),
                            container.getKanjiLookupService(),
                            container.getDictionaryLookupService(),
                            container.getTtsManager(),
                            container.getLocalizationManager(),
                            container.getThemeManager(),
                            container.getBackgroundTaskExecutor(),
                            null,
                            null
                    );
                    Button detachedAddBtn = (Button) handle.stage().getScene().getRoot().lookup("#detachedAddToDeckButton");
                    assertNotNull(detachedAddBtn);
                    assertFalse(detachedAddBtn.isVisible() || detachedAddBtn.isManaged(),
                            "Add-to-Deck button in RadicalDetailWindow must be hidden when onAddToDeck is null");
                    return null;
                });
            } finally {
                runOnFxThread(() -> {
                    RadicalDetailWindow.closeAllOpenWindows();
                    return null;
                });
            }
        }
    }

    private static void assertCenterLinesAligned(double tolerancePx, Region... nodes) {
        double firstCenterY = Double.NaN;
        for (Region node : nodes) {
            Bounds bounds = node.localToScene(node.getBoundsInLocal());
            double centerY = (bounds.getMinY() + bounds.getMaxY()) / 2.0;
            if (Double.isNaN(firstCenterY)) {
                firstCenterY = centerY;
            } else {
                assertEquals(firstCenterY, centerY, tolerancePx,
                        "Đường tâm ngang của " + node.getId() + " bị lệch khỏi hàng: expected="
                                + firstCenterY + ", actual=" + centerY);
            }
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

    @Test
    void shouldShareRadicalLoaderInContainerAndLoadOfflineKanjiOffFxThread(@TempDir Path tempDir) throws Exception {
        Path dbPath = tempDir.resolve("radicals-async-dataset.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            // Xác minh ApplicationContainer chia sẻ duy nhất một OfflineRadicalDatasetLoader
            assertSame(
                    container.getOfflineRadicalDatasetLoader(),
                    container.getOfflineKanjiDatasetService().getRadicalDatasetLoader(),
                    "OfflineKanjiDatasetService must share ApplicationContainer's OfflineRadicalDatasetLoader"
            );
            assertFalse(
                    container.getKanjiLookupService().isOfflineDatasetLoaded(),
                    "Offline Kanji JSON datasets must stay lazy before background load"
            );

            RadicalItem waterRadical = container.getRadicalService().findByNumber(85).orElseThrow();
            AtomicReference<RadicalDetailPane> paneRef = new AtomicReference<>();

            runOnFxThread(() -> {
                RadicalDetailPane pane = new RadicalDetailPane(
                        PresentationMode.DETACHED_WINDOW,
                        container.getKanjiLookupService(),
                        container.getLocalizationManager(),
                        container.getThemeManager(),
                        container.getBackgroundTaskExecutor(),
                        null,
                        null,
                        null,
                        null,
                        null
                );
                paneRef.set(pane);
                pane.bindItem(waterRadical);
                return null;
            });

            // Đợi tác vụ nền nạp xong dữ liệu nét viết SVG và công thức Kanji ngoài luồng JavaFX
            waitForFxCondition(() -> container.getKanjiLookupService().isOfflineDatasetLoaded()
                    && paneRef.get().getStrokeOrderView().getTotalStrokes() > 0);

            runOnFxThread(() -> {
                assertTrue(container.getKanjiLookupService().isOfflineDatasetLoaded());
                assertTrue(paneRef.get().getStrokeOrderView().getTotalStrokes() > 0);
                paneRef.get().dispose();
                return null;
            });
        }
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
