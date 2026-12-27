package com.senkoje.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.app.ApplicationContainer;
import com.senkoje.domain.kanji.HandwritingRecognizer;
import com.senkoje.domain.kanji.StrokeMatchEvaluator;
import com.senkoje.domain.kanji.StrokeMatchEvaluator.StrokePoint;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.infrastructure.config.AppDataPathResolver;
import com.senkoje.presentation.component.HandwritingInputPane;
import com.senkoje.presentation.component.KanjiRadicalPickerPane;
import com.senkoje.presentation.component.KanjiRadicalPickerPane.PickerTab;
import com.senkoje.presentation.controller.DictionaryController;
import com.senkoje.presentation.controller.MainShellController;
import com.senkoje.presentation.i18n.LocalizationManager;
import com.senkoje.presentation.navigation.NavigationSection;
import com.senkoje.presentation.util.BackgroundTaskExecutor;
import com.senkoje.presentation.view.KanjiDetailDialog;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.SnapshotParameters;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.paint.Paint;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Kiểm thử giao diện JavaFX cho tính năng nhập chữ Hán viết tay ngoại tuyến:
 * thành phần {@link HandwritingInputPane}, gom nhịp và hủy kết quả lỗi thời theo thế hệ,
 * phím tắt Ctrl+Z và Esc, điểm vào Từ điển Kanji, thẻ Vẽ chữ trong {@link KanjiRadicalPickerPane}
 * và màn hình 214 Bộ thủ, tách biệt ngôn ngữ JA/EN, chuyển đổi Dark/Light và VI/EN trực tiếp.
 */
class HandwritingInputUiTest {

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
    void shouldRecognizeMouseStrokesSupportUndoClearShortcutsThemeAndLocaleSwitching(@TempDir Path tempDir)
            throws Exception {
        Path dbPath = tempDir.resolve("handwriting-standalone.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            AtomicReference<String> selectedKanji = new AtomicReference<>();
            AtomicBoolean closed = new AtomicBoolean(false);
            AtomicReference<HandwritingInputPane> paneRef = new AtomicReference<>();
            AtomicReference<Scene> sceneRef = new AtomicReference<>();

            runOnFxThread(() -> {
                container.getLocalizationManager().setLanguage("vi");
                HandwritingInputPane pane = new HandwritingInputPane(
                        () -> container.getOfflineKanjiDatasetService().getHandwritingRecognizer(),
                        container.getLocalizationManager(),
                        container.getBackgroundTaskExecutor(),
                        selectedKanji::set,
                        () -> closed.set(true)
                );
                pane.setDebounceMillis(30.0);
                Scene scene = new Scene(pane, 780, 260);
                container.getThemeManager().registerScene(scene);
                pane.applyCss();
                pane.layout();
                paneRef.set(pane);
                sceneRef.set(scene);

                assertEquals(0, pane.getStrokeCount());
                assertTrue(pane.getUndoButton().isDisabled());
                assertTrue(pane.getClearButton().isDisabled());
                assertTrue(pane.getCandidateStrip().getChildren().isEmpty());

                // Vẽ nét ngang của chữ 一 bằng chuỗi sự kiện chuột thật trên bề mặt bảng vẽ
                Pane canvas = pane.getCanvasPane();
                fireMouseStroke(canvas, 22, 80, 80, 80, 138, 80);
                assertEquals(1, pane.getStrokeCount());
                assertFalse(pane.getUndoButton().isDisabled());
                assertFalse(pane.getClearButton().isDisabled());
                return null;
            });

            waitUntil(() -> !paneRef.get().getCandidateStrip().getChildren().isEmpty());

            runOnFxThread(() -> {
                HandwritingInputPane pane = paneRef.get();
                assertTrue(pane.getLatestCandidates().size() <= HandwritingInputPane.MAX_CANDIDATES);
                assertTrue(pane.getCandidateKanjiList().contains("一"),
                        "Horizontal stroke must recognize 一 in top candidates: " + pane.getCandidateKanjiList());

                // Nhấp vào chip ứng viên 一 -> kích hoạt callback onCandidateSelected
                Button targetChip = pane.getCandidateStrip().getChildren().stream()
                        .filter(Button.class::isInstance)
                        .map(Button.class::cast)
                        .filter(btn -> "一".equals(btn.getText()))
                        .findFirst()
                        .orElseThrow();
                targetChip.fire();
                assertEquals("一", selectedKanji.get());

                // Xác minh bảng màu chủ đề Dark và Light khác biệt rõ cho nền bảng vẽ và nét mực
                pane.applyCss();
                Paint darkBg = pane.getCanvasPane().getBackground().getFills().getFirst().getFill();
                javafx.scene.shape.Path darkInk = (javafx.scene.shape.Path) pane.getCanvasPane()
                        .lookup(".kanji-practice-ink");
                assertNotNull(darkInk, "Ink stroke Path must have .kanji-practice-ink style class");
                Paint darkInkStroke = darkInk.getStroke();

                container.getThemeManager().setTheme("light");
                pane.applyCss();
                Paint lightBg = pane.getCanvasPane().getBackground().getFills().getFirst().getFill();
                Paint lightInkStroke = darkInk.getStroke();
                assertNotEquals(darkBg, lightBg, "Canvas background must follow Dark and Light themes");
                assertNotEquals(darkInkStroke, lightInkStroke, "Canvas ink color must follow Dark and Light themes");
                assertEquals(Color.web("#FFFFFF"), lightBg);
                assertEquals(Color.web("#1E1630"), lightInkStroke);
                container.getThemeManager().setTheme("dark");

                // Kiểm tra đổi ngôn ngữ trực tiếp vi -> en -> vi
                assertEquals("Quay lại nét", pane.getUndoButton().getText());
                assertEquals("1 nét", pane.getStrokeCountLabel().getText());
                container.getLocalizationManager().setLanguage("en");
                assertEquals("Undo stroke", pane.getUndoButton().getText());
                assertEquals("Clear", pane.getClearButton().getText());
                assertEquals("1 stroke", pane.getStrokeCountLabel().getText());
                container.getLocalizationManager().setLanguage("vi");
                assertEquals("Quay lại nét", pane.getUndoButton().getText());

                // Vẽ thêm nét thứ 2 rồi dùng phím tắt Ctrl+Z để hoàn tác về 1 nét
                fireMouseStroke(pane.getCanvasPane(), 80, 22, 80, 138);
                assertEquals(2, pane.getStrokeCount());
                pane.getCanvasPane().fireEvent(new KeyEvent(
                        KeyEvent.KEY_PRESSED, "", "", KeyCode.Z, false, true, false, false));
                assertEquals(1, pane.getStrokeCount(), "Ctrl+Z must undo the last stroke");

                // Xóa toàn bộ bằng nút Clear -> dải ứng viên rỗng và nút bị vô hiệu hóa
                pane.getClearButton().fire();
                assertEquals(0, pane.getStrokeCount());
                assertTrue(pane.getCandidateStrip().getChildren().isEmpty());
                assertTrue(pane.getUndoButton().isDisabled());
                assertTrue(pane.getClearButton().isDisabled());

                // Phím Esc phải gọi callback đóng bảng vẽ
                assertFalse(closed.get());
                pane.getCanvasPane().fireEvent(new KeyEvent(
                        KeyEvent.KEY_PRESSED, "", "", KeyCode.ESCAPE, false, false, false, false));
                assertTrue(closed.get(), "Esc key must invoke onClose callback");
                return null;
            });
        }
    }

    @Test
    void shouldDebounceRapidStrokesAndDiscardStaleGenerationResults() throws Exception {
        HandwritingRecognizer fastRecognizer = new HandwritingRecognizer(Map.of(
                "一", List.of("M15,54 L94,54"),
                "十", List.of("M15,54 L94,54", "M54,15 L54,94")
        ));

        CountDownLatch firstCallEntered = new CountDownLatch(1);
        CountDownLatch allowFirstCallFinish = new CountDownLatch(1);
        AtomicInteger callCount = new AtomicInteger(0);

        try (BackgroundTaskExecutor executor = new BackgroundTaskExecutor()) {
            LocalizationManager i18n = new LocalizationManager("en");
            AtomicReference<HandwritingInputPane> paneRef = new AtomicReference<>();

            runOnFxThread(() -> {
                HandwritingInputPane pane = new HandwritingInputPane(
                        () -> {
                            int invocation = callCount.incrementAndGet();
                            if (invocation == 1) {
                                firstCallEntered.countDown();
                                try {
                                    allowFirstCallFinish.await(5, TimeUnit.SECONDS);
                                } catch (InterruptedException ignored) {
                                    Thread.currentThread().interrupt();
                                }
                            }
                            return fastRecognizer;
                        },
                        i18n,
                        executor,
                        null,
                        null
                );
                pane.setDebounceMillis(40.0);
                new Scene(pane, 700, 220);
                paneRef.set(pane);

                // Giai đoạn 1: vẽ 1 nét -> đợi tác vụ thế hệ 1 chạy vào luồng nền rồi bị giữ lại trên latch
                pane.addNormalizedStroke(List.of(new StrokePoint(15, 54), new StrokePoint(94, 54)));
                return null;
            });

            assertTrue(firstCallEntered.await(5, TimeUnit.SECONDS),
                    "First background recognition call should start after debounce");

            // Giai đoạn 2: trước khi tác vụ 1 xong, vẽ thêm nét thứ 2 (thế hệ 2 -> nhận diện 十)
            runOnFxThread(() -> {
                paneRef.get().addNormalizedStroke(List.of(new StrokePoint(54, 15), new StrokePoint(54, 94)));
                return null;
            });

            waitUntil(() -> !paneRef.get().getCandidateKanjiList().isEmpty()
                    && "十".equals(paneRef.get().getCandidateKanjiList().getFirst()));

            // Thả tác vụ thế hệ 1 lỗi thời (chỉ có 1 nét -> 一): tuyệt đối không được ghi đè kết quả 十
            allowFirstCallFinish.countDown();
            Thread.sleep(150L);

            runOnFxThread(() -> {
                assertEquals("十", paneRef.get().getCandidateKanjiList().getFirst(),
                        "Stale recognition result must never overwrite newer generation candidates");
                return null;
            });
        }
    }

    @Test
    void shouldIntegrateDrawButtonAndRadicalPickerDrawTabInDictionaryAndRespectEnIsolation(@TempDir Path tempDir)
            throws Exception {
        Path dbPath = tempDir.resolve("handwriting-dictionary.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            LoadedDictionary loaded = runOnFxThread(() -> loadDictionaryView(container));
            DictionaryController controller = loaded.controller();
            Parent root = loaded.root();

            // 1. Ở chế độ JA từ vựng, nút Vẽ chữ phải ẩn hoàn toàn
            runOnFxThread(() -> {
                ToggleButton drawBtn = controller.getHandwritingToggleButton();
                assertNotNull(drawBtn, "handwritingToggleButton must exist in dictionary-view.fxml");
                assertFalse(drawBtn.isVisible() || drawBtn.isManaged(),
                        "Draw button must be hidden in JA vocabulary mode");

                // 2. Chuyển sang chế độ Kanji -> nút Vẽ chữ hiển thị bên cạnh ô tìm kiếm
                controller.setSearchMode(DictionaryController.SearchMode.KANJI);
                assertTrue(drawBtn.isVisible() && drawBtn.isManaged(),
                        "Draw button must be visible in KANJI mode");

                // Mở bảng vẽ tay và nạp nét mẫu chữ 水
                drawBtn.fire();
                assertTrue(controller.isHandwritingPaneOpen());
                HandwritingInputPane hwPane = controller.getHandwritingInputPane();
                assertNotNull(hwPane);
                hwPane.setDebounceMillis(25.0);
                List<String> waterPaths = container.getOfflineKanjiDatasetService().findStrokePaths("水");
                assertEquals(4, waterPaths.size());
                for (String svgPath : waterPaths) {
                    hwPane.addNormalizedStroke(StrokeMatchEvaluator.sampleSvgPath(svgPath));
                }
                return null;
            });

            waitUntil(() -> controller.getHandwritingInputPane() != null
                    && controller.getHandwritingInputPane().getCandidateKanjiList().contains("水"));

            // Nhấp vào ứng viên 水 -> chèn vào ô tìm kiếm và tự chạy tìm kiếm Kanji
            runOnFxThread(() -> {
                Button waterChip = controller.getHandwritingInputPane().getCandidateStrip().getChildren().stream()
                        .filter(Button.class::isInstance)
                        .map(Button.class::cast)
                        .filter(btn -> "水".equals(btn.getText()))
                        .findFirst()
                        .orElseThrow();
                waterChip.fire();
                return null;
            });

            waitUntil(() -> controller.getSelectedKanjiInfo() != null
                    && "水".equals(controller.getSelectedKanjiInfo().kanji()));

            runOnFxThread(() -> {
                TextField searchField = (TextField) root.lookup("#searchField");
                assertEquals("水", searchField.getText(),
                        "Clicking handwriting candidate must insert Kanji into search field");

                // Kiểm tra bảo vệ tiêu điểm TextInputControl: Ctrl+Z khi đang ở trong searchField không xóa nét vẽ
                int strokesBefore = controller.getHandwritingInputPane().getStrokeCount();
                searchField.fireEvent(new KeyEvent(
                        KeyEvent.KEY_PRESSED, "", "", KeyCode.Z, false, true, false, false));
                assertEquals(strokesBefore, controller.getHandwritingInputPane().getStrokeCount(),
                        "Ctrl+Z inside searchField must not undo handwriting strokes");

                // Phím Esc đóng bảng vẽ tay
                root.fireEvent(new KeyEvent(
                        KeyEvent.KEY_PRESSED, "", "", KeyCode.ESCAPE, false, false, false, false));
                assertFalse(controller.isHandwritingPaneOpen(), "Esc must close handwriting pane in Dictionary");

                // 3. Mở bảng chọn đa bộ thủ (KanjiRadicalPickerPane) -> chuyển sang thẻ Vẽ chữ và nhấp ứng viên mở KanjiDetailDialog
                controller.getRadicalPickerToggleButton().fire();
                KanjiRadicalPickerPane picker = controller.getKanjiRadicalPickerPane();
                assertNotNull(picker);
                assertTrue(picker.getDrawTabButton().isVisible());
                picker.getDrawTabButton().fire();
                assertEquals(PickerTab.DRAW, picker.getActiveTab());
                assertNotNull(picker.getHandwritingInputPane());
                picker.getHandwritingInputPane().setDebounceMillis(25.0);
                picker.getHandwritingInputPane().addNormalizedStroke(
                        List.of(new StrokePoint(15, 54), new StrokePoint(94, 54)));
                return null;
            });

            waitUntil(() -> controller.getKanjiRadicalPickerPane().getHandwritingInputPane()
                    .getCandidateKanjiList().contains("一"));

            try {
                runOnFxThread(() -> {
                    KanjiDetailDialog.closeAllOpenDialogs();
                    Button oneChip = controller.getKanjiRadicalPickerPane().getHandwritingInputPane()
                            .getCandidateStrip().getChildren().stream()
                            .filter(Button.class::isInstance)
                            .map(Button.class::cast)
                            .filter(btn -> "一".equals(btn.getText()))
                            .findFirst()
                            .orElseThrow();
                    oneChip.fire();
                    assertTrue(KanjiDetailDialog.getOpenDialog("一").isPresent(),
                            "Clicking candidate in KanjiRadicalPickerPane Draw tab must open KanjiDetailDialog");
                    return null;
                });
            } finally {
                runOnFxThread(() -> {
                    KanjiDetailDialog.closeAllOpenDialogs();
                    return null;
                });
            }

            // 4. Chuyển ngôn ngữ học sang EN -> ẩn sạch nút Vẽ chữ và đóng mọi bảng vẽ
            runOnFxThread(() -> {
                container.getAppSettingsService().setLearningLanguage(TargetLanguage.EN);
                controller.setAppSettingsService(container.getAppSettingsService());
                assertFalse(controller.getHandwritingToggleButton().isVisible());
                assertFalse(controller.getHandwritingToggleButton().isManaged());
                assertFalse(controller.isHandwritingPaneOpen());
                assertFalse(root.lookup("#radicalPickerHost").isVisible());
                return null;
            });
        }
    }

    @Test
    void shouldSupportDrawTabInRadicalsScreenAndFitAt1280x720WithExpandedSidebar(@TempDir Path tempDir)
            throws Exception {
        Path dbPath = tempDir.resolve("handwriting-radicals-shell.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            AtomicReference<MainShellController> shellRef = new AtomicReference<>();
            AtomicReference<Parent> shellRootRef = new AtomicReference<>();
            AtomicReference<Scene> sceneRef = new AtomicReference<>();

            runOnFxThread(() -> {
                container.getLocalizationManager().setLanguage("vi");
                MainShellController shell = new MainShellController(container);
                FXMLLoader loader = new FXMLLoader(MainShellController.class.getResource("/fxml/main-shell.fxml"));
                loader.setControllerFactory(type -> shell);
                Parent root = loader.load();
                Scene scene = new Scene(root, 1280, 720);
                container.getThemeManager().registerScene(scene);

                shellRef.set(shell);
                shellRootRef.set(root);
                sceneRef.set(scene);

                // 1. Điều hướng sang màn hình Bộ thủ -> mở thẻ Vẽ chữ, vẽ chữ 木 và nhấp mở KanjiDetailDialog
                shell.navigateTo(NavigationSection.RADICALS);
                root.applyCss();
                root.layout();
                Button drawTab = (Button) root.lookup("#drawTabButton");
                assertNotNull(drawTab, "drawTabButton must exist in radicals-view.fxml");
                assertTrue(drawTab.isVisible() && drawTab.isManaged());
                drawTab.fire();
                root.applyCss();
                root.layout();

                HandwritingInputPane radicalsHw =
                        (HandwritingInputPane) root.lookup("#radicalsHandwritingInputPane");
                assertNotNull(radicalsHw);
                assertTrue(radicalsHw.isVisible());
                radicalsHw.setDebounceMillis(25.0);
                for (String svgPath : container.getOfflineKanjiDatasetService().findStrokePaths("木")) {
                    radicalsHw.addNormalizedStroke(StrokeMatchEvaluator.sampleSvgPath(svgPath));
                }
                return null;
            });

            waitUntil(() -> {
                HandwritingInputPane radicalsHw =
                        (HandwritingInputPane) shellRootRef.get().lookup("#radicalsHandwritingInputPane");
                return radicalsHw != null && radicalsHw.getCandidateKanjiList().contains("木");
            });

            try {
                runOnFxThread(() -> {
                    KanjiDetailDialog.closeAllOpenDialogs();
                    HandwritingInputPane radicalsHw =
                            (HandwritingInputPane) shellRootRef.get().lookup("#radicalsHandwritingInputPane");
                    Button treeChip = radicalsHw.getCandidateStrip().getChildren().stream()
                            .filter(Button.class::isInstance)
                            .map(Button.class::cast)
                            .filter(btn -> "木".equals(btn.getText()))
                            .findFirst()
                            .orElseThrow();
                    treeChip.fire();
                    assertTrue(KanjiDetailDialog.getOpenDialog("木").isPresent(),
                            "Clicking candidate in Radicals Draw tab must open KanjiDetailDialog");

                    // Phím Esc thoát tab Vẽ chữ quay về tab Học bộ thủ
                    radicalsHw.getCanvasPane().fireEvent(new KeyEvent(
                            KeyEvent.KEY_PRESSED, "", "", KeyCode.ESCAPE, false, false, false, false));
                    assertTrue(shellRootRef.get().lookup("#studySplitPane").isVisible(),
                            "Esc in Radicals Draw tab must return to Study Radicals tab");
                    return null;
                });
            } finally {
                runOnFxThread(() -> {
                    KanjiDetailDialog.closeAllOpenDialogs();
                    return null;
                });
            }

            // 2. Xác minh bố cục 1280x720 với thanh bên mở rộng cho Từ điển Kanji + Handwriting ở Dark/Light và vi/en
            runOnFxThread(() -> {
                shellRef.get().navigateTo(NavigationSection.DICTIONARY);
                Parent root = shellRootRef.get();
                root.applyCss();
                root.layout();

                @SuppressWarnings("unchecked")
                ComboBox<DictionaryController.SearchMode> modeBox =
                        (ComboBox<DictionaryController.SearchMode>) root.lookup("#languageComboBox");
                modeBox.setValue(DictionaryController.SearchMode.KANJI);
                ToggleButton drawBtn = (ToggleButton) root.lookup("#handwritingToggleButton");
                assertNotNull(drawBtn);
                assertTrue(drawBtn.isVisible());
                drawBtn.fire();

                HandwritingInputPane dictHw =
                        (HandwritingInputPane) root.lookup("#dictionaryHandwritingInputPane");
                assertNotNull(dictHw);
                dictHw.setDebounceMillis(25.0);
                for (String svgPath : container.getOfflineKanjiDatasetService().findStrokePaths("水")) {
                    dictHw.addNormalizedStroke(StrokeMatchEvaluator.sampleSvgPath(svgPath));
                }
                return null;
            });

            waitUntil(() -> {
                HandwritingInputPane dictHw =
                        (HandwritingInputPane) shellRootRef.get().lookup("#dictionaryHandwritingInputPane");
                return dictHw != null && dictHw.getCandidateKanjiList().contains("水");
            });

            // Nhấp vào ứng viên 水 để màn hình hiển thị trọn vẹn cả bảng vẽ, ứng viên và kết quả tra cứu chữ 水
            runOnFxThread(() -> {
                HandwritingInputPane dictHw =
                        (HandwritingInputPane) shellRootRef.get().lookup("#dictionaryHandwritingInputPane");
                Button waterChip = dictHw.getCandidateStrip().getChildren().stream()
                        .filter(Button.class::isInstance)
                        .map(Button.class::cast)
                        .filter(btn -> "水".equals(btn.getText()))
                        .findFirst()
                        .orElseThrow();
                waterChip.fire();
                return null;
            });

            waitUntil(() -> {
                Node strokeView = shellRootRef.get().lookup("#dictionaryKanjiStrokeOrderView");
                TextField searchField = (TextField) shellRootRef.get().lookup("#searchField");
                return strokeView != null && strokeView.isVisible() && "水".equals(searchField.getText());
            });

            // Kiểm tra không tràn biên ở 1280x720 cho cả 4 tổ hợp (Dark/Light x vi/en) và chụp ảnh minh chứng nếu được yêu cầu
            for (String theme : List.of("dark", "light")) {
                for (String lang : List.of("vi", "en")) {
                    runOnFxThread(() -> {
                        container.getThemeManager().setTheme(theme);
                        container.getLocalizationManager().setLanguage(lang);
                        Parent root = shellRootRef.get();
                        root.applyCss();
                        root.layout();
                        root.applyCss();
                        root.layout();

                        ToggleButton drawBtn = (ToggleButton) root.lookup("#handwritingToggleButton");
                        HandwritingInputPane dictHw =
                                (HandwritingInputPane) root.lookup("#dictionaryHandwritingInputPane");
                        Bounds rootBounds = root.localToScene(root.getBoundsInLocal());
                        Bounds drawBtnBounds = drawBtn.localToScene(drawBtn.getBoundsInLocal());
                        Bounds hwBounds = dictHw.localToScene(dictHw.getBoundsInLocal());

                        assertTrue(drawBtnBounds.getMaxX() <= rootBounds.getMaxX() + 1.0,
                                "Draw button clipped at 1280x720 (" + theme + "/" + lang + ")");
                        assertTrue(drawBtn.getWidth() + 0.5 >= drawBtn.prefWidth(-1),
                                "Draw button text truncated at 1280x720 (" + theme + "/" + lang + ")");
                        assertTrue(hwBounds.getMaxX() <= rootBounds.getMaxX() + 1.0,
                                "HandwritingInputPane clipped horizontally at 1280x720 (" + theme + "/" + lang + ")");
                        assertTrue(hwBounds.getMaxY() <= rootBounds.getMaxY() + 1.0,
                                "HandwritingInputPane clipped vertically at 1280x720 (" + theme + "/" + lang + ")");
                        assertTrue(dictHw.getUndoButton().getWidth() + 0.5 >= dictHw.getUndoButton().prefWidth(-1),
                                "Undo button truncated at 1280x720 (" + theme + "/" + lang + ")");
                        assertTrue(dictHw.getClearButton().getWidth() + 0.5 >= dictHw.getClearButton().prefWidth(-1),
                                "Clear button truncated at 1280x720 (" + theme + "/" + lang + ")");
                        return null;
                    });
                    if (System.getProperty("senkoje.handwritingScreenshotDir") != null) {
                        Thread.sleep(250L);
                    }
                    captureScreenshotIfRequested(sceneRef.get(), theme + "-" + lang + ".png");
                }
            }

            // 3. Quy tắc tách biệt ngôn ngữ EN: chuyển sang EN ẩn cả nút điều hướng Bộ thủ lẫn nút Vẽ chữ Từ điển
            runOnFxThread(() -> {
                container.getAppSettingsService().setLearningLanguage(TargetLanguage.EN);
                return null;
            });

            waitUntil(() -> {
                Button navRadicals = (Button) shellRootRef.get().lookup("#navRadicalsButton");
                ToggleButton drawBtn = (ToggleButton) shellRootRef.get().lookup("#handwritingToggleButton");
                return navRadicals != null && !navRadicals.isVisible() && !navRadicals.isManaged()
                        && (drawBtn == null || (!drawBtn.isVisible() && !drawBtn.isManaged()));
            });
        }
    }

    private static void fireMouseStroke(Pane canvas, double... xyPairs) {
        if (xyPairs.length < 2) {
            return;
        }
        canvas.fireEvent(new MouseEvent(
                MouseEvent.MOUSE_PRESSED,
                xyPairs[0], xyPairs[1], xyPairs[0], xyPairs[1],
                MouseButton.PRIMARY, 1,
                false, false, false, false,
                true, false, false, true, false, false, null
        ));
        for (int i = 2; i + 1 < xyPairs.length; i += 2) {
            canvas.fireEvent(new MouseEvent(
                    MouseEvent.MOUSE_DRAGGED,
                    xyPairs[i], xyPairs[i + 1], xyPairs[i], xyPairs[i + 1],
                    MouseButton.PRIMARY, 1,
                    false, false, false, false,
                    true, false, false, true, false, false, null
            ));
        }
        double endX = xyPairs[xyPairs.length - 2];
        double endY = xyPairs[xyPairs.length - 1];
        canvas.fireEvent(new MouseEvent(
                MouseEvent.MOUSE_RELEASED,
                endX, endY, endX, endY,
                MouseButton.PRIMARY, 1,
                false, false, false, false,
                false, false, false, true, false, false, null
        ));
    }

    private static void captureScreenshotIfRequested(Scene scene, String fileName) throws Exception {
        String outputDir = System.getProperty("senkoje.handwritingScreenshotDir");
        if (outputDir == null || outputDir.isBlank()) {
            return;
        }
        Path dirPath = Path.of(outputDir);
        Files.createDirectories(dirPath);
        Path target = dirPath.resolve(fileName);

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

    private static LoadedDictionary loadDictionaryView(ApplicationContainer container) throws Exception {
        DictionaryController controller = new DictionaryController(
                container.getDictionaryLookupService(),
                container.getKanjiLookupService(),
                container.getDeckService(),
                container.getCardService(),
                container.getTtsManager(),
                container.getLocalizationManager(),
                container.getThemeManager(),
                container.getBackgroundTaskExecutor()
        );
        controller.setAppSettingsService(container.getAppSettingsService());
        controller.setRadicalService(container.getRadicalService());
        FXMLLoader loader = new FXMLLoader(DictionaryController.class.getResource("/fxml/dictionary-view.fxml"));
        loader.setControllerFactory(type -> controller);
        Parent root = loader.load();
        Scene scene = new Scene(root, 1280, 720);
        container.getThemeManager().registerScene(scene);
        root.applyCss();
        root.layout();
        return new LoadedDictionary(root, controller);
    }

    private static void waitUntil(BooleanSupplier condition) throws Exception {
        long deadline = System.currentTimeMillis() + 15_000L;
        while (System.currentTimeMillis() < deadline) {
            if (runOnFxThread(condition::getAsBoolean)) {
                return;
            }
            Thread.sleep(50L);
        }
        assertTrue(runOnFxThread(condition::getAsBoolean), "Timed out waiting for async UI condition");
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
            throw new AssertionError(failure.get());
        }
        return result.get();
    }

    private record LoadedDictionary(Parent root, DictionaryController controller) {
    }
}
