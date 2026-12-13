package com.senkoje.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
