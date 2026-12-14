package com.senkoje.presentation.theme;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javafx.application.Platform;
import javafx.scene.image.Image;
import javafx.stage.Stage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Kiểm thử đơn vị cho {@link AppIconHelper}, xác minh toàn bộ tài nguyên logo
 * được nạp sạch sẽ ở các độ phân giải và gắn thành công lên cửa sổ Stage JavaFX.
 */
class AppIconHelperTest {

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
    void shouldLoadAllBundledWindowAndSidebarIcons() {
        List<Image> icons = AppIconHelper.loadWindowIcons();
        assertEquals(3, icons.size(), "Expected 32px, 64px, and 256px window icon resolutions");
        for (Image icon : icons) {
            assertFalse(icon.isError());
            assertTrue(icon.getWidth() > 0);
        }

        Image sidebarLogo = AppIconHelper.loadSidebarLogo();
        assertNotNull(sidebarLogo);
        assertEquals(64.0, sidebarLogo.getWidth());
        assertEquals(64.0, sidebarLogo.getHeight());
    }

    @Test
    void shouldApplyIconsOntoJavaFxStageSafely() throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        Platform.runLater(() -> {
            try {
                Stage stage = new Stage();
                AppIconHelper.applyAppIcons(stage);
                assertEquals(3, stage.getIcons().size());
                AppIconHelper.applyAppIcons(null);
            } finally {
                latch.countDown();
            }
        });
        assertTrue(latch.await(15, TimeUnit.SECONDS), "FX icon test timed out");
    }
}
