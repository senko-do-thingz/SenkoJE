package com.senkoje.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.app.ApplicationContainer;
import com.senkoje.infrastructure.config.AppDataPathResolver;
import com.senkoje.presentation.i18n.LocalizationManager;
import com.senkoje.presentation.theme.ThemeManager;
import com.senkoje.presentation.view.KanjiDetailDialog;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogPane;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Kiểm thử giao diện cho KanjiDetailDialog và dải chip chữ Hán:
 * xác minh hiển thị song ngữ Việt/Anh, chế độ tối/sáng, tra cứu ngoại tuyến bất đồng bộ
 * và trạng thái nút tải trực tuyến theo cài đặt opt-in.
 */
class KanjiDetailDialogUiTest {

    private static final Clock FIXED_CLOCK = Clock.fixed(
            Instant.parse("2026-12-13T05:00:00Z"),
            ZoneId.of("Asia/Ho_Chi_Minh")
    );

    @TempDir
    Path tempDir;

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
    void shouldRenderOfflineKanjiDetailsInDarkVietnameseAndLightEnglishModes() throws Exception {
        Path dbPath = tempDir.resolve("kanji-dialog-ui.db");
        AppDataPathResolver resolver = new AppDataPathResolver("Windows 11", tempDir.toString(), tempDir.toString());

        try (ApplicationContainer container = ApplicationContainer.createForDatabase(dbPath, resolver, FIXED_CLOCK)) {
            LocalizationManager i18n = container.getLocalizationManager();
            ThemeManager themeManager = container.getThemeManager();

            // 1. Chế độ tối + tiếng Việt + tra cứu trực tuyến đang tắt mặc định
            KanjiDetailDialog.KanjiInspectorContent viDarkContent = runOnFxThread(() -> {
                i18n.setLanguage("vi");
                themeManager.setTheme("dark");
                KanjiDetailDialog.KanjiInspectorContent content = KanjiDetailDialog.buildContent(
                        "学",
                        container.getKanjiLookupService(),
                        i18n,
                        container.getBackgroundTaskExecutor()
                );
                Scene scene = new Scene(content.root(), 540, 520);
                themeManager.registerScene(scene);
                return content;
            });

            waitUntil(() -> runOnFxThread(() -> viDarkContent.detailsBox().isVisible()), 5000);

            runOnFxThread(() -> {
                assertEquals("学", viDarkContent.heroLabel().getText());
                assertEquals(i18n.get("kanji.source.offline"), viDarkContent.sourceBadge().getText());
                assertEquals(i18n.get("kanji.dialog.strokes", 8), viDarkContent.strokesBadge().getText());
                assertTrue(viDarkContent.hanVietBadge().getText().contains("HỌC"));
                assertFalse(viDarkContent.radicalsValue().getText().contains("Viking"));
                assertFalse(viDarkContent.meaningsValue().getText().contains("Study"));
                assertTrue(viDarkContent.toggleEnglishButton().isVisible()
                        && viDarkContent.toggleEnglishButton().isManaged(),
                        "English toggle must be visible in vi mode");
                assertFalse(viDarkContent.toggleEnglishButton().isSelected(),
                        "English toggle must be OFF by default");
                assertFalse(viDarkContent.englishMeaningsValue().isVisible()
                        || viDarkContent.englishMeaningsValue().isManaged(),
                        "English meanings must be hidden by default in vi mode");

                // Bật nút Hiện nghĩa tiếng Anh trong KanjiDetailDialog
                viDarkContent.toggleEnglishButton().fire();
                assertTrue(viDarkContent.englishMeaningsValue().isVisible()
                        && viDarkContent.englishMeaningsValue().isManaged());
                assertTrue(viDarkContent.englishMeaningsValue().getText().toLowerCase().contains("study"),
                        "Expected English Kanji meaning when toggle ON: "
                                + viDarkContent.englishMeaningsValue().getText());

                // Tắt lại nút -> nghĩa tiếng Anh ẩn đi
                viDarkContent.toggleEnglishButton().fire();
                assertFalse(viDarkContent.englishMeaningsValue().isVisible()
                        || viDarkContent.englishMeaningsValue().isManaged());

                assertEquals(8, viDarkContent.strokeOrderView().getTotalStrokes());
                assertEquals(8, viDarkContent.strokeOrderView().getVisibleStrokeCount());
                viDarkContent.strokeOrderView().reset();
                assertEquals(1, viDarkContent.strokeOrderView().getVisibleStrokeCount());
                viDarkContent.strokeOrderView().stepNext();
                assertEquals(2, viDarkContent.strokeOrderView().getVisibleStrokeCount());
                assertFalse(viDarkContent.onyomiValue().getText().isBlank());
                assertFalse(viDarkContent.meaningsValue().getText().isBlank());
                assertTrue(viDarkContent.fetchOnlineButton().isDisabled());
                return null;
            });

            // 2. Chế độ sáng + tiếng Anh + bật tùy chọn tra cứu trực tuyến
            container.getAppSettingsService().setOnlineKanjiLookupEnabled(true);
            KanjiDetailDialog.KanjiInspectorContent enLightContent = runOnFxThread(() -> {
                i18n.setLanguage("en");
                themeManager.setTheme("light");
                KanjiDetailDialog.KanjiInspectorContent content = KanjiDetailDialog.buildContent(
                        "日",
                        container.getKanjiLookupService(),
                        i18n,
                        container.getBackgroundTaskExecutor()
                );
                Scene scene = new Scene(content.root(), 540, 520);
                themeManager.registerScene(scene);
                return content;
            });

            waitUntil(() -> runOnFxThread(() -> enLightContent.detailsBox().isVisible()), 5000);

            runOnFxThread(() -> {
                assertEquals("日", enLightContent.heroLabel().getText());
                assertEquals("Offline", enLightContent.sourceBadge().getText());
                assertEquals("4 strokes", enLightContent.strokesBadge().getText());
                assertEquals("JLPT N5", enLightContent.jlptBadge().getText());
                assertTrue(enLightContent.hanVietBadge().getText().isBlank());
                assertFalse(enLightContent.toggleEnglishButton().isVisible()
                        || enLightContent.toggleEnglishButton().isManaged(),
                        "English toggle must be hidden and unmanaged in en mode");
                assertFalse(enLightContent.englishMeaningsValue().isVisible()
                        || enLightContent.englishMeaningsValue().isManaged());
                assertTrue(enLightContent.radicalsValue().getText().contains("Sun"));
                assertTrue(enLightContent.meaningsValue().getText().contains("Day"));
                assertEquals(4, enLightContent.strokeOrderView().getTotalStrokes());
                assertFalse(enLightContent.fetchOnlineButton().isDisabled());

                // Kiểm tra tạo dải chip Kanji từ từ ghép tiếng Nhật
                VBox chipsSection = KanjiDetailDialog.createKanjiChipSection(
                        "日本語を勉強する",
                        () -> null,
                        container.getKanjiLookupService(),
                        i18n,
                        themeManager,
                        container.getBackgroundTaskExecutor()
                );
                assertNotNull(chipsSection);
                assertEquals(5, chipsSection.lookupAll(".kanji-chip").size());
                return null;
            });
        }
    }

    @Test
    void shouldCreateResizableScrollableDialogWithSufficientHeightAndNoClipping() throws Exception {
        Path dbPath = tempDir.resolve("kanji-dialog-real.db");
        AppDataPathResolver resolver = new AppDataPathResolver("Windows 11", tempDir.toString(), tempDir.toString());

        try (ApplicationContainer container = ApplicationContainer.createForDatabase(dbPath, resolver, FIXED_CLOCK)) {
            LocalizationManager i18n = container.getLocalizationManager();
            ThemeManager themeManager = container.getThemeManager();

            KanjiDetailDialog.KanjiDialogHandle handle = runOnFxThread(() -> {
                i18n.setLanguage("vi");
                themeManager.setTheme("dark");
                return KanjiDetailDialog.createDialog(
                        null,
                        "食",
                        container.getKanjiLookupService(),
                        i18n,
                        themeManager,
                        container.getBackgroundTaskExecutor()
                );
            });

            assertNotNull(handle);
            waitUntil(() -> runOnFxThread(() -> handle.content().detailsBox().isVisible()), 5000);

            runOnFxThread(() -> {
                Dialog<Void> dialog = handle.dialog();
                DialogPane dialogPane = dialog.getDialogPane();

                assertTrue(dialog.isResizable());
                assertEquals(KanjiDetailDialog.DIALOG_PREF_WIDTH, dialogPane.getPrefWidth());
                assertEquals(KanjiDetailDialog.DIALOG_PREF_HEIGHT, dialogPane.getPrefHeight());
                assertEquals(KanjiDetailDialog.DIALOG_MIN_WIDTH, dialogPane.getMinWidth());
                assertEquals(KanjiDetailDialog.DIALOG_MIN_HEIGHT, dialogPane.getMinHeight());

                assertTrue(dialogPane.getContent() instanceof ScrollPane);
                ScrollPane scrollPane = (ScrollPane) dialogPane.getContent();
                assertTrue(scrollPane.isFitToWidth());
                assertEquals(ScrollPane.ScrollBarPolicy.NEVER, scrollPane.getHbarPolicy());
                assertEquals(ScrollPane.ScrollBarPolicy.AS_NEEDED, scrollPane.getVbarPolicy());
                assertEquals(handle.content().root(), scrollPane.getContent());

                // Kiểm tra bố cục hoàn chỉnh của DialogPane sau khi tra cứu bất đồng bộ
                dialogPane.applyCss();
                dialogPane.resize(KanjiDetailDialog.DIALOG_PREF_WIDTH, KanjiDetailDialog.DIALOG_PREF_HEIGHT);
                dialogPane.layout();

                assertEquals(9, handle.content().strokeOrderView().getTotalStrokes());
                assertTrue(handle.content().hanVietBadge().getText().contains("THỰC"));
                assertTrue(handle.content().radicalsValue().getText().contains("Thực"));
                assertFalse(handle.content().meaningsValue().getText().contains("Eat, Food"));
                assertTrue(handle.content().meaningsValue().getText().contains("Ăn"));
                handle.content().strokeOrderView().getShowStepsToggle().setSelected(true);
                assertTrue(handle.content().strokeOrderView().getStepsStrip().isVisible());
                assertEquals(9, handle.content().strokeOrderView().getStepsStrip().getFrameCount());

                handle.content().strokeOrderView().getPracticeCanvas().addStroke(30, 30, 140, 40);
                assertEquals(1, handle.content().strokeOrderView().getPracticeCanvas().getUserStrokes().size());
                handle.content().strokeOrderView().getPracticeCanvas().undoLastStroke();
                assertEquals(0, handle.content().strokeOrderView().getPracticeCanvas().getUserStrokes().size());

                assertFalse(handle.content().kunyomiValue().getText().isBlank());
                assertFalse(handle.content().meaningsValue().getText().isBlank());
                assertTrue(handle.content().fetchOnlineButton().isVisible());
                assertTrue(handle.content().root().getBoundsInLocal().getHeight() > 0);
                return null;
            });
        }
    }

    @Test
    void shouldRenderExampleWordsInKanjiDetailDialogWhenDictionaryServiceProvided() throws Exception {
        Path dbPath = tempDir.resolve("kanji-dialog-examples.db");
        AppDataPathResolver resolver = new AppDataPathResolver("Windows 11", tempDir.toString(), tempDir.toString());

        try (ApplicationContainer container = ApplicationContainer.createForDatabase(dbPath, resolver, FIXED_CLOCK)) {
            LocalizationManager i18n = container.getLocalizationManager();
            ThemeManager themeManager = container.getThemeManager();

            KanjiDetailDialog.KanjiInspectorContent content = runOnFxThread(() -> {
                i18n.setLanguage("vi");
                themeManager.setTheme("dark");
                KanjiDetailDialog.KanjiInspectorContent built = KanjiDetailDialog.buildContent(
                        "愛",
                        container.getKanjiLookupService(),
                        i18n,
                        container.getBackgroundTaskExecutor(),
                        container.getDictionaryLookupService()
                );
                Scene scene = new Scene(built.root(), 540, 620);
                themeManager.registerScene(scene);
                return built;
            });

            waitUntil(() -> runOnFxThread(() -> {
                VBox rows = (VBox) content.root().lookup("#kanjiDialogExampleWordsRows");
                return content.detailsBox().isVisible() && rows != null && !rows.getChildren().isEmpty();
            }), 10_000);

            runOnFxThread(() -> {
                VBox section = (VBox) content.root().lookup("#kanjiDialogExampleWordsBox");
                VBox rows = (VBox) content.root().lookup("#kanjiDialogExampleWordsRows");
                assertNotNull(section);
                assertNotNull(rows);
                assertTrue(section.isVisible());
                assertTrue(rows.getChildren().size() >= 3,
                        "Expected at least 3 example words for 愛 in KanjiDetailDialog, got " + rows.getChildren().size());

                // Xác minh ô chữ Hán tiêu đề (heroLabel) căn giữa thuần Label, không bị bọc TextArea
                assertEquals(javafx.geometry.Pos.CENTER, content.heroLabel().getAlignment());
                assertNull(com.senkoje.presentation.theme.SelectableTextHelper.getSelectableTextArea(content.heroLabel()),
                        "Kanji heroLabel must remain a centered Label without embedded TextArea");
                assertNotNull(content.heroLabel().getContextMenu(),
                        "Kanji heroLabel should expose a right-click Copy context menu");
                return null;
            });
        }
    }

    @Test
    void shouldSupportNonModalMultiWindowInspectionSeamlessPaneAndSafeHoverClick() throws Exception {
        Path dbPath = tempDir.resolve("kanji-dialog-multiwindow.db");
        AppDataPathResolver resolver = new AppDataPathResolver("Windows 11", tempDir.toString(), tempDir.toString());

        try (ApplicationContainer container = ApplicationContainer.createForDatabase(dbPath, resolver, FIXED_CLOCK)) {
            LocalizationManager i18n = container.getLocalizationManager();
            ThemeManager themeManager = container.getThemeManager();

            try {
                runOnFxThread(() -> {
                    KanjiDetailDialog.closeAllOpenDialogs();
                    i18n.setLanguage("en");
                    themeManager.setTheme("dark");

                    // Mở đồng thời 2 cửa sổ chữ Hán khác nhau ở chế độ non-modal (không chặn luồng)
                    KanjiDetailDialog.show(
                            null, "愛", container.getKanjiLookupService(), i18n, themeManager,
                            container.getBackgroundTaskExecutor(), container.getDictionaryLookupService());
                    KanjiDetailDialog.show(
                            null, "校", container.getKanjiLookupService(), i18n, themeManager,
                            container.getBackgroundTaskExecutor(), container.getDictionaryLookupService());

                    assertEquals(2, KanjiDetailDialog.getOpenDialogCount(),
                            "Two distinct Kanji windows must remain open simultaneously");

                    KanjiDetailDialog.KanjiDialogHandle aiHandle = KanjiDetailDialog.getOpenDialog("愛").orElseThrow();
                    KanjiDetailDialog.KanjiDialogHandle koHandle = KanjiDetailDialog.getOpenDialog("校").orElseThrow();

                    assertEquals(javafx.stage.Modality.NONE, aiHandle.dialog().getModality());
                    assertEquals(javafx.stage.Modality.NONE, koHandle.dialog().getModality());
                    assertNull(aiHandle.dialog().getOwner(),
                            "Kanji window must be an unowned top-level Stage so Minimize (-) and taskbar sub-tabs work");
                    assertNull(koHandle.dialog().getOwner());
                    assertTrue(aiHandle.dialog().isShowing());
                    assertTrue(koHandle.dialog().isShowing());
                    assertTrue(aiHandle.dialog().getDialogPane().getStyleClass()
                            .contains(KanjiDetailDialog.DIALOG_PANE_STYLE_CLASS));
                    javafx.scene.Scene aiScene = aiHandle.dialog().getDialogPane().getScene();
                    assertNotNull(aiScene);
                    assertEquals(javafx.scene.paint.Color.web("#12101B"), aiScene.getFill(),
                            "Dark mode Kanji window scene fill must match #12101B to prevent white open flash");
                    if (aiScene.getWindow() instanceof javafx.stage.Stage aiStage) {
                        assertFalse(aiStage.getIcons().isEmpty(), "Top-level Kanji Stage must carry app icons");
                    }

                    // Xác minh khối study-detail-block KHÔNG gắn hiệu ứng vầng sáng xám/hồng và giữ nền đen sạch #151220
                    javafx.scene.layout.Region meaningsBlock =
                            (javafx.scene.layout.Region) aiHandle.content().root().lookup("#kanjiDialogMeaningsBlock");
                    assertNotNull(meaningsBlock, "kanjiDialogMeaningsBlock must exist");
                    assertFalse(com.senkoje.presentation.theme.SakuraHoverEffectHelper.isCursorGlowInstalled(meaningsBlock),
                            "study-detail-block must not install radial cursor glow");
                    aiHandle.dialog().getDialogPane().applyCss();
                    aiHandle.dialog().getDialogPane().layout();
                    assertNotNull(meaningsBlock.getBackground(), "study-detail-block must have solid dark background");
                    assertFalse(meaningsBlock.getBackground().getFills().isEmpty());
                    assertEquals(javafx.scene.paint.Color.web("#151220"),
                            meaningsBlock.getBackground().getFills().getFirst().getFill(),
                            "Dark mode study-detail-block must render deep dark #151220 surface without gray tint");

                    // Gọi show lại với "愛" phải tái sử dụng cửa sổ hiện có, không mở cửa sổ thứ 3
                    KanjiDetailDialog.show(
                            null, "愛", container.getKanjiLookupService(), i18n, themeManager,
                            container.getBackgroundTaskExecutor(), container.getDictionaryLookupService());
                    assertEquals(2, KanjiDetailDialog.getOpenDialogCount());
                    assertEquals(aiHandle, KanjiDetailDialog.getOpenDialog("愛").orElseThrow());

                    // Đóng sạch tất cả cửa sổ đang mở
                    KanjiDetailDialog.closeAllOpenDialogs();
                    assertEquals(0, KanjiDetailDialog.getOpenDialogCount());
                    assertFalse(aiHandle.dialog().isShowing());
                    assertFalse(koHandle.dialog().isShowing());
                    return null;
                });
            } finally {
                runOnFxThread(() -> {
                    KanjiDetailDialog.closeAllOpenDialogs();
                    return null;
                });
            }
        }
    }

    @Test
    void shouldDisplayEnglishMeaningSideBySideWhenShortAndWrapWhenLongOrNarrow() throws Exception {
        Path dbPath = tempDir.resolve("kanji-dialog-inline-en.db");
        AppDataPathResolver resolver = new AppDataPathResolver("Windows 11", tempDir.toString(), tempDir.toString());

        try (ApplicationContainer container = ApplicationContainer.createForDatabase(dbPath, resolver, FIXED_CLOCK)) {
            LocalizationManager i18n = container.getLocalizationManager();
            ThemeManager themeManager = container.getThemeManager();

            KanjiDetailDialog.KanjiInspectorContent content = runOnFxThread(() -> {
                i18n.setLanguage("vi");
                themeManager.setTheme("dark");
                KanjiDetailDialog.KanjiInspectorContent built = KanjiDetailDialog.buildContent(
                        "同",
                        container.getKanjiLookupService(),
                        i18n,
                        container.getBackgroundTaskExecutor()
                );
                Scene scene = new Scene(built.root(), KanjiDetailDialog.DIALOG_PREF_WIDTH, 620);
                themeManager.registerScene(scene);
                return built;
            });

            waitUntil(() -> runOnFxThread(() -> content.detailsBox().isVisible()), 5000);

            runOnFxThread(() -> {
                content.toggleEnglishButton().fire();
                content.meaningsValue().setText("Cùng nhau");
                content.englishMeaningsValue().setText("Same, Agree, Equal");
                content.root().resize(KanjiDetailDialog.DIALOG_PREF_WIDTH, 620);
                content.root().applyCss();
                content.root().layout();

                javafx.geometry.Bounds viBounds = content.meaningsValue()
                        .localToScene(content.meaningsValue().getBoundsInLocal());
                javafx.geometry.Bounds enBounds = content.englishMeaningsValue()
                        .localToScene(content.englishMeaningsValue().getBoundsInLocal());

                assertTrue(Math.abs(viBounds.getMinY() - enBounds.getMinY()) < 10.0,
                        "Short VI and EN meanings must share the same horizontal row at 640px: viY="
                                + viBounds.getMinY() + ", enY=" + enBounds.getMinY());
                assertTrue(enBounds.getMinX() > viBounds.getMaxX(),
                        "English meaning must appear to the right of Vietnamese meaning when space permits");

                // Khi nghĩa dài vượt chiều rộng hộp thoại -> nghĩa tiếng Anh phải tự xuống hàng 2
                content.meaningsValue().setText(
                        "Cùng nhau, đồng nhất, tương đồng, giống nhau, đồng thời, chung một ý kiến");
                content.englishMeaningsValue().setText(
                        "Same, Agree, Equal, Identical, Simultaneous, Common, Together, Alike");
                content.root().applyCss();
                content.root().layout();

                javafx.geometry.Bounds longViBounds = content.meaningsValue()
                        .localToScene(content.meaningsValue().getBoundsInLocal());
                javafx.geometry.Bounds longEnBounds = content.englishMeaningsValue()
                        .localToScene(content.englishMeaningsValue().getBoundsInLocal());

                assertTrue(longEnBounds.getMinY() >= longViBounds.getMaxY() - 2.0,
                        "Long VI and EN meanings must wrap cleanly onto the second row: viMaxY="
                                + longViBounds.getMaxY() + ", enMinY=" + longEnBounds.getMinY());
                return null;
            });
        }
    }

    @Test
    void shouldRenderClickableRadicalChipsAndOpenRadicalDetailWindow() throws Exception {
        Path dbPath = tempDir.resolve("kanji-dialog-radical-links.db");
        AppDataPathResolver resolver = new AppDataPathResolver("Windows 11", tempDir.toString(), tempDir.toString());

        try (ApplicationContainer container = ApplicationContainer.createForDatabase(dbPath, resolver, FIXED_CLOCK)) {
            LocalizationManager i18n = container.getLocalizationManager();
            ThemeManager themeManager = container.getThemeManager();

            try {
                KanjiDetailDialog.KanjiInspectorContent content = runOnFxThread(() -> {
                    com.senkoje.presentation.view.RadicalDetailWindow.closeAllOpenWindows();
                    i18n.setLanguage("vi");
                    themeManager.setTheme("dark");
                    KanjiDetailDialog.KanjiInspectorContent built = KanjiDetailDialog.buildContent(
                            "海",
                            container.getKanjiLookupService(),
                            i18n,
                            container.getBackgroundTaskExecutor(),
                            container.getDictionaryLookupService(),
                            container.getRadicalService(),
                            themeManager,
                            container.getTtsManager()
                    );
                    Scene scene = new Scene(built.root(), 640, 620);
                    themeManager.registerScene(scene);
                    return built;
                });

                waitUntil(() -> runOnFxThread(() -> content.detailsBox().isVisible()), 5000);

                runOnFxThread(() -> {
                    javafx.scene.layout.FlowPane chipsPane =
                            (javafx.scene.layout.FlowPane) content.root().lookup("#kanjiDialogRadicalsChipsPane");
                    assertNotNull(chipsPane, "kanjiDialogRadicalsChipsPane must exist");
                    assertTrue(chipsPane.isVisible() && chipsPane.isManaged());
                    assertTrue(chipsPane.getChildren().size() >= 2,
                            "Expected clickable main + secondary radical chips for 海");

                    javafx.scene.control.Button mainChip = (javafx.scene.control.Button) chipsPane.getChildren().getFirst();
                    assertTrue(mainChip.getStyleClass().contains("kanji-radical-link-chip-main"),
                            "First chip must highlight main Kangxi radical #85");
                    assertTrue(mainChip.getText().contains("氵") && mainChip.getText().contains("Thủy"),
                            "Expected main radical chip text for 海: " + mainChip.getText());
                    assertFalse(mainChip.isDisabled(), "Main radical chip must be clickable when RadicalService is wired");

                    mainChip.fire();
                    return null;
                });

                waitUntil(() -> runOnFxThread(() ->
                        com.senkoje.presentation.view.RadicalDetailWindow.getOpenWindow(85).isPresent()), 5000);

                runOnFxThread(() -> {
                    var winHandle = com.senkoje.presentation.view.RadicalDetailWindow.getOpenWindow(85).orElseThrow();
                    assertTrue(winHandle.stage().isShowing(), "Clicking radical chip must open RadicalDetailWindow #85");
                    return null;
                });
            } finally {
                runOnFxThread(() -> {
                    com.senkoje.presentation.view.RadicalDetailWindow.closeAllOpenWindows();
                    return null;
                });
            }
        }
    }

    @Test
    void shouldExposeAddToDeckButtonAndInteractiveExampleWordRowsWithTts() throws Exception {
        Path dbPath = tempDir.resolve("kanji-dialog-parity.db");
        AppDataPathResolver resolver = new AppDataPathResolver("Windows 11", tempDir.toString(), tempDir.toString());

        try (ApplicationContainer container = ApplicationContainer.createForDatabase(dbPath, resolver, FIXED_CLOCK)) {
            LocalizationManager i18n = container.getLocalizationManager();
            ThemeManager themeManager = container.getThemeManager();
            AtomicReference<String> spokenTermRef = new AtomicReference<>();

            com.senkoje.infrastructure.tts.TtsManager stubTts = new com.senkoje.infrastructure.tts.TtsManager(
                    container.getAppSettingsService(),
                    new com.senkoje.infrastructure.tts.UnsupportedTtsProvider(),
                    new com.senkoje.infrastructure.tts.UnsupportedTtsProvider(),
                    new com.senkoje.infrastructure.tts.UnsupportedTtsProvider()
            ) {
                @Override
                public com.senkoje.infrastructure.tts.TtsPlaybackResult speak(
                        String text, com.senkoje.domain.model.TargetLanguage language) {
                    spokenTermRef.set(text);
                    return new com.senkoje.infrastructure.tts.TtsPlaybackResult(
                            true, "stub", "tts.status.ok", "");
                }
            };

            KanjiDetailDialog.KanjiInspectorContent content = runOnFxThread(() -> {
                i18n.setLanguage("vi");
                themeManager.setTheme("dark");
                KanjiDetailDialog.KanjiInspectorContent built = KanjiDetailDialog.buildContent(
                        "愛",
                        container.getKanjiLookupService(),
                        i18n,
                        container.getBackgroundTaskExecutor(),
                        container.getDictionaryLookupService(),
                        container.getRadicalService(),
                        themeManager,
                        stubTts,
                        container.getDeckService(),
                        container.getCardService()
                );
                Scene scene = new Scene(built.root(), 640, 680);
                themeManager.registerScene(scene);
                return built;
            });

            waitUntil(() -> runOnFxThread(() -> {
                VBox rows = (VBox) content.root().lookup("#kanjiDialogExampleWordsRows");
                return content.detailsBox().isVisible() && rows != null && !rows.getChildren().isEmpty();
            }), 10_000);

            runOnFxThread(() -> {
                javafx.scene.control.Button addBtn =
                        (javafx.scene.control.Button) content.root().lookup("#kanjiDialogAddToDeckButton");
                assertNotNull(addBtn, "Add-to-Deck button must be rendered when DeckService and CardService are provided");
                assertTrue(addBtn.isVisible() && addBtn.isManaged());
                assertNotNull(addBtn.getGraphic(), "Kanji Add-to-Deck button should render vector PLUS icon");
                assertFalse(addBtn.getText().trim().startsWith("+"),
                        "Kanji Add-to-Deck button text must not duplicate '+' prefix: " + addBtn.getText());

                VBox rows = (VBox) content.root().lookup("#kanjiDialogExampleWordsRows");
                assertTrue(rows.getChildren().getFirst() instanceof javafx.scene.layout.HBox,
                        "Example word rows must be upgraded to interactive HBox containers");
                javafx.scene.layout.HBox firstRow = (javafx.scene.layout.HBox) rows.getChildren().getFirst();
                var speakButtons = firstRow.lookupAll(".radical-speak-button").stream()
                        .filter(javafx.scene.control.Button.class::isInstance)
                        .map(javafx.scene.control.Button.class::cast)
                        .toList();
                assertTrue(speakButtons.size() >= 2,
                        "Each interactive example word row should include TTS Speak and Copy buttons");
                speakButtons.getFirst().fire();

                // Xác minh nút mũi tên chọn tốc độ TTS đi kèm cạnh nút loa của từ vựng ví dụ và lưu tốc độ bền vững
                var speedButtons = firstRow.lookupAll(".tts-speed-dropdown-btn").stream()
                        .filter(com.senkoje.presentation.component.TtsSpeedDropdownButton.class::isInstance)
                        .map(com.senkoje.presentation.component.TtsSpeedDropdownButton.class::cast)
                        .toList();
                assertEquals(1, speedButtons.size(),
                        "Each example word row with TtsManager must render one compact TTS speed dropdown");
                com.senkoje.presentation.component.TtsSpeedDropdownButton speedBtn = speedButtons.getFirst();
                assertEquals(speakButtons.getFirst().getParent(), speedBtn.getParent(),
                        "Example word speaker and speed dropdown must share the split-group container");
                javafx.scene.layout.HBox splitGroup = (javafx.scene.layout.HBox) speedBtn.getParent();
                splitGroup.applyCss();
                speedBtn.applyCss();
                assertEquals(-1.0, splitGroup.getSpacing(), 0.001,
                        "Kanji example split TTS group must overlap shared 1px center border");
                assertNotNull(speedBtn.getBorder());
                assertFalse(speedBtn.getBorder().getStrokes().isEmpty());
                assertEquals(1.0, speedBtn.getBorder().getStrokes().getFirst().getWidths().getLeft(), 0.001,
                        "Kanji compact speed dropdown must preserve full 1px left border");
                assertEquals(speakButtons.getFirst(), splitGroup.getChildren().get(0));
                assertEquals(speedBtn, splitGroup.getChildren().get(1));

                javafx.stage.Stage probeStage = new javafx.stage.Stage();
                probeStage.setOpacity(0.0);
                probeStage.setX(-10_000);
                probeStage.setY(-10_000);
                probeStage.setScene(content.root().getScene());
                try {
                    probeStage.show();
                    speedBtn.getSpeedMenu().show(speedBtn, javafx.geometry.Side.BOTTOM, 0, 4);
                    assertTrue(speedBtn.getSpeedMenu().isShowing());
                    assertTrue(speedBtn.getStyleClass().contains("tts-speed-dropdown-btn-open"));
                    assertTrue(speedBtn.getViewOrder() < speakButtons.getFirst().getViewOrder(),
                            "Opening speed dropdown must elevate speedBtn above speakBtn via viewOrder");
                    assertEquals(speakButtons.getFirst(), splitGroup.getChildren().get(0));
                    assertEquals(speedBtn, splitGroup.getChildren().get(1));
                } finally {
                    speedBtn.getSpeedMenu().hide();
                    probeStage.hide();
                    probeStage.setScene(null);
                }
                assertFalse(speedBtn.getStyleClass().contains("tts-speed-dropdown-btn-open"));
                assertNotNull(speedBtn.getGraphic());
                assertFalse(speedBtn.getGraphic().lookupAll(".vector-icon-solid").isEmpty());
                speedBtn.selectRate(1.25);

                // Kiểm tra bộ tạo dữ liệu điền sẵn dùng chung buildKanjiCardPrefill
                var aiInfo = container.getKanjiLookupService().lookup("愛").orElseThrow();
                var prefill = KanjiDetailDialog.buildKanjiCardPrefill(aiInfo, i18n);
                assertEquals("愛", prefill.term());
                assertEquals("Kanji", prefill.partOfSpeech());
                assertFalse(prefill.meaning().isBlank());
                return null;
            });

            waitUntil(() -> spokenTermRef.get() != null
                    && spokenTermRef.get().contains("愛")
                    && Math.abs(stubTts.getSpeechRate() - 1.25) < 0.005, 5000);
            assertEquals(1.25, stubTts.getSpeechRate(), 0.005);
        }
    }

    private static void waitUntil(Callable<Boolean> condition, long timeoutMs) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (Boolean.TRUE.equals(condition.call())) {
                return;
            }
            Thread.sleep(50);
        }
        assertTrue(Boolean.TRUE.equals(condition.call()), "Condition was not satisfied within timeout");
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
