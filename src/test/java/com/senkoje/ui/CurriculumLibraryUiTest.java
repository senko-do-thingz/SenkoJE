package com.senkoje.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.app.ApplicationContainer;
import com.senkoje.application.service.CurriculumLibraryService.CurriculumPackStatus;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.infrastructure.config.AppDataPathResolver;
import com.senkoje.presentation.component.TtsSpeedSelector;
import com.senkoje.presentation.controller.CurriculumLibraryController;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.TabPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Kiểm thử giao diện JavaFX cho màn hình Thư viện học liệu và Lý thuyết ngữ pháp:
 * lọc ngữ pháp JA/EN theo trình độ, hiển thị Kanji chips, cài đặt bộ thẻ một chạm và đổi ngôn ngữ/chủ đề trực tiếp.
 */
class CurriculumLibraryUiTest {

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
    void shouldBrowseGrammarInstallPackAndSwitchLanguageAndThemeLive(@TempDir Path tempDir) throws Exception {
        Path dbPath = tempDir.resolve("library-ui-test.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            AtomicReference<CurriculumLibraryController> controllerRef = new AtomicReference<>();
            AtomicReference<Parent> rootRef = new AtomicReference<>();

            runOnFxThread(() -> {
                CurriculumLibraryController controller = new CurriculumLibraryController(
                        container.getCurriculumLibraryService(),
                        container.getKanjiLookupService(),
                        container.getDeckService(),
                        container.getCardService(),
                        container.getTtsManager(),
                        container.getLocalizationManager(),
                        container.getThemeManager(),
                        container.getBackgroundTaskExecutor(),
                        deckId -> { }
                );
                FXMLLoader loader = new FXMLLoader(
                        CurriculumLibraryController.class.getResource("/fxml/curriculum-library-view.fxml"));
                loader.setControllerFactory(type -> controller);
                Parent root = loader.load();

                Scene scene = new Scene(root, 1280, 820);
                container.getThemeManager().registerScene(scene);
                root.applyCss();
                root.layout();

                controllerRef.set(controller);
                rootRef.set(root);
                return null;
            });

            // Truy vấn kỳ vọng động từ dịch vụ để không phụ thuộc số lượng điểm ngữ pháp cứng
            int expectedJaTotal = container.getCurriculumLibraryService()
                    .listGrammarPoints(TargetLanguage.JA, null, null).size();
            int expectedJaN3 = container.getCurriculumLibraryService()
                    .listGrammarPoints(TargetLanguage.JA, "N3", null).size();
            int expectedEnTotal = container.getCurriculumLibraryService()
                    .listGrammarPoints(TargetLanguage.EN, null, null).size();
            int expectedEnC2 = container.getCurriculumLibraryService()
                    .listGrammarPoints(TargetLanguage.EN, "C2", null).size();

            assertTrue(expectedJaTotal >= 50, "Expected at least 50 Japanese grammar points");
            assertTrue(expectedJaN3 >= 10, "Expected at least 10 Japanese N3 grammar points");
            assertTrue(expectedEnTotal >= 48, "Expected at least 48 English grammar points");
            assertTrue(expectedEnC2 >= 8, "Expected at least 8 English C2 grammar points");

            // 1. Đợi thẻ Lý thuyết ngữ pháp nạp bất đồng bộ đủ danh sách điểm ngữ pháp tiếng Nhật ngoài luồng JavaFX
            waitUntil(() -> runOnFxThread(() -> controllerRef.get().getDisplayedGrammarPoints().size() == expectedJaTotal), 10_000);

            runOnFxThread(() -> {
                Parent root = rootRef.get();
                CurriculumLibraryController controller = controllerRef.get();
                TabPane tabPane = (TabPane) root.lookup("#libraryTabPane");
                assertNotNull(tabPane);
                assertEquals(expectedJaTotal, controller.getDisplayedGrammarPoints().size());
                Label detailTitle = (Label) tabPane.getTabs().get(0).getContent().lookup("#grammarDetailTitleLabel");
                assertNotNull(detailTitle);
                assertFalse(detailTitle.getText().isBlank());

                // Xác minh thẻ chip Kanji xuất hiện với ví dụ tiếng Nhật
                FlowPane kanjiChips = (FlowPane) tabPane.getTabs().get(0).getContent().lookup("#grammarKanjiChipsPane");
                assertNotNull(kanjiChips);
                assertFalse(kanjiChips.getChildren().isEmpty());

                // Xác minh bộ chọn tốc độ TTS tại chỗ hiển thị và đồng bộ được với cấu hình
                TtsSpeedSelector speedSelector = (TtsSpeedSelector) tabPane.getTabs().get(0)
                        .getContent().lookup("#libraryTtsSpeedSelector");
                assertNotNull(speedSelector);
                assertEquals(1.0, speedSelector.getValue(), 0.001);
                speedSelector.setValue(1.5);

                // 2. Lọc theo trình độ N3 bất đồng bộ
                controller.selectGrammarLevel("N3");
                return null;
            });
            waitUntil(() -> runOnFxThread(() -> controllerRef.get().getDisplayedGrammarPoints().size() == expectedJaN3), 10_000);

            runOnFxThread(() -> {
                controllerRef.get().selectGrammarLanguage(TargetLanguage.EN);
                return null;
            });
            waitUntil(() -> runOnFxThread(() -> controllerRef.get().getDisplayedGrammarPoints().size() == expectedEnTotal), 10_000);

            runOnFxThread(() -> {
                controllerRef.get().selectGrammarLevel("C2");
                return null;
            });
            waitUntil(() -> runOnFxThread(() -> controllerRef.get().getDisplayedGrammarPoints().size() == expectedEnC2), 10_000);

            runOnFxThread(() -> {
                Parent root = rootRef.get();
                CurriculumLibraryController controller = controllerRef.get();
                TabPane tabPane = (TabPane) root.lookup("#libraryTabPane");

                // 3. Chuyển sang thẻ Kho bộ thẻ có sẵn và kiểm tra ngôn ngữ trực tiếp vi -> en
                controller.selectTab(1);
                assertEquals(1, tabPane.getSelectionModel().getSelectedIndex());

                container.getLocalizationManager().setLanguage("en");
                assertEquals("Grammar Guide", tabPane.getTabs().get(0).getText());
                assertEquals("Built-in Decks", tabPane.getTabs().get(1).getText());

                container.getThemeManager().setTheme("light");
                container.getLocalizationManager().setLanguage("vi");
                assertEquals("Lý thuyết ngữ pháp", tabPane.getTabs().get(0).getText());
                assertEquals("Kho bộ thẻ có sẵn", tabPane.getTabs().get(1).getText());

                return null;
            });

            // 4. Đợi tải danh sách 11 gói bất đồng bộ hoàn tất và tự chọn xem trước gói đầu tiên
            waitUntil(() -> !controllerRef.get().getDisplayedPacks().isEmpty(), 10_000);
            assertEquals(11, controllerRef.get().getDisplayedPacks().size());

            waitUntil(() -> !controllerRef.get().getDisplayedPackPreviewCards().isEmpty(), 10_000);
            assertTrue(controllerRef.get().getDisplayedPackPreviewCards().size() >= 40,
                    "Expected >= 40 preview cards for selected built-in pack");

            // 5. Kiểm tra lọc tìm kiếm theo từ vựng bên trong gói và xóa bộ lọc
            runOnFxThread(() -> {
                controllerRef.get().setPackSearchText("学生");
                return null;
            });
            waitUntil(() -> controllerRef.get().getDisplayedPacks().stream()
                    .anyMatch(p -> "pack_ja_n5_vocab".equals(p.pack().packId()))
                    && controllerRef.get().getDisplayedPacks().size() < 11, 10_000);

            runOnFxThread(() -> {
                controllerRef.get().setPackSearchText("");
                return null;
            });
            waitUntil(() -> controllerRef.get().getDisplayedPacks().size() == 11, 10_000);

            // 6. Cài đặt 1 chạm gói JA N5 và xác minh trạng thái + ListView Master-Detail + nhãn có thể chọn chữ
            runOnFxThread(() -> {
                controllerRef.get().installPackAsync("pack_ja_n5_vocab");
                return null;
            });

            waitUntil(() -> {
                List<CurriculumPackStatus> packs = controllerRef.get().getDisplayedPacks();
                return packs.stream().anyMatch(p -> p.pack().packId().equals("pack_ja_n5_vocab") && p.installed());
            }, 10_000);

            runOnFxThread(() -> {
                TabPane tabPane = (TabPane) rootRef.get().lookup("#libraryTabPane");
                javafx.scene.control.ListView<?> packsList = (javafx.scene.control.ListView<?>) tabPane.getTabs().get(1)
                        .getContent().lookup("#packsListView");
                assertNotNull(packsList);
                assertEquals(11, packsList.getItems().size());

                javafx.scene.control.Label packTitle = (javafx.scene.control.Label) tabPane.getTabs().get(1)
                        .getContent().lookup("#packDetailTitleLabel");
                assertNotNull(packTitle);
                assertTrue(packTitle.getGraphic() instanceof javafx.scene.control.TextArea,
                        "Pack detail title must be selectable via SelectableTextHelper");

                // 7. Chuyển sang tiếng Anh (en): nhãn từ loại và bản dịch ví dụ phải 100% tiếng Anh (không lộ Danh từ / Động từ)
                container.getLocalizationManager().setLanguage("en");
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> {
                TabPane tabPane = (TabPane) rootRef.get().lookup("#libraryTabPane");
                javafx.scene.layout.FlowPane breakdown = (javafx.scene.layout.FlowPane) tabPane.getTabs().get(1)
                        .getContent().lookup("#packBreakdownPane");
                return breakdown != null && breakdown.getChildren().stream()
                        .filter(javafx.scene.control.Label.class::isInstance)
                        .map(n -> ((javafx.scene.control.Label) n).getText())
                        .anyMatch(t -> t.contains("Noun"));
            }), 10_000);

            runOnFxThread(() -> {
                TabPane tabPane = (TabPane) rootRef.get().lookup("#libraryTabPane");
                javafx.scene.layout.FlowPane breakdown = (javafx.scene.layout.FlowPane) tabPane.getTabs().get(1)
                        .getContent().lookup("#packBreakdownPane");
                String breakdownText = breakdown.getChildren().stream()
                        .filter(javafx.scene.control.Label.class::isInstance)
                        .map(n -> ((javafx.scene.control.Label) n).getText())
                        .reduce("", (a, b) -> a + " " + b);
                assertTrue(breakdownText.contains("Noun"), "Expected English POS 'Noun' in breakdown: " + breakdownText);
                assertFalse(breakdownText.contains("Danh từ"), "Must not leak Vietnamese 'Danh từ' in EN UI: " + breakdownText);

                VBox wordsBox = (VBox) tabPane.getTabs().get(1).getContent().lookup("#packWordsContainer");
                String wordsText = wordsBox.lookupAll(".label").stream()
                        .filter(javafx.scene.control.Label.class::isInstance)
                        .map(n -> ((javafx.scene.control.Label) n).getText())
                        .reduce("", (a, b) -> a + " " + b);
                assertFalse(wordsText.contains("Danh từ"), "Must not leak Vietnamese POS in EN word cards");
                assertFalse(wordsText.contains("Tôi là sinh viên đại học"), "Must not leak Vietnamese example in EN UI");
                assertTrue(wordsText.contains("student"), "Expected English meaning/translation in EN UI");

                // Chuyển lại tiếng Việt (vi): hiển thị Danh từ và bản dịch tiếng Việt có dấu
                container.getLocalizationManager().setLanguage("vi");
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> {
                TabPane tabPane = (TabPane) rootRef.get().lookup("#libraryTabPane");
                javafx.scene.layout.FlowPane breakdown = (javafx.scene.layout.FlowPane) tabPane.getTabs().get(1)
                        .getContent().lookup("#packBreakdownPane");
                return breakdown != null && breakdown.getChildren().stream()
                        .filter(javafx.scene.control.Label.class::isInstance)
                        .map(n -> ((javafx.scene.control.Label) n).getText())
                        .anyMatch(t -> t.contains("Danh từ"));
            }), 10_000);

            // 8. Xác minh SplitPane bảo vệ minWidth >= 380 và gắn khung cắt bo tròn cho viewport của cả 2 thẻ
            runOnFxThread(() -> {
                TabPane tabPane = (TabPane) rootRef.get().lookup("#libraryTabPane");
                javafx.scene.control.ScrollPane grammarDetail = (javafx.scene.control.ScrollPane) tabPane.getTabs().get(0)
                        .getContent().lookup("#grammarDetailScrollPane");
                javafx.scene.control.ScrollPane packDetail = (javafx.scene.control.ScrollPane) tabPane.getTabs().get(1)
                        .getContent().lookup("#packDetailScrollPane");
                assertNotNull(grammarDetail);
                assertNotNull(packDetail);
                assertTrue(grammarDetail.getMinWidth() >= 380.0);
                assertTrue(packDetail.getMinWidth() >= 380.0);

                Node grammarViewport = grammarDetail.lookup(".viewport");
                assertNotNull(grammarViewport, "Grammar detail viewport must exist");
                assertTrue(grammarViewport.getClip() instanceof Rectangle,
                        "Grammar detail viewport must have a rounded Rectangle clip");
                Rectangle grammarClip = (Rectangle) grammarViewport.getClip();
                assertEquals(26.0, grammarClip.getArcWidth(), 0.01);
                assertEquals(26.0, grammarClip.getArcHeight(), 0.01);

                Node packViewport = packDetail.lookup(".viewport");
                assertNotNull(packViewport, "Pack detail viewport must exist");
                assertTrue(packViewport.getClip() instanceof Rectangle,
                        "Pack detail viewport must have a rounded Rectangle clip");
                Rectangle packClip = (Rectangle) packViewport.getClip();
                assertEquals(26.0, packClip.getArcWidth(), 0.01);
                assertEquals(26.0, packClip.getArcHeight(), 0.01);
                return null;
            });
            assertEquals(1, container.getDeckService().listAllDecks().size());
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
        assertTrue(Boolean.TRUE.equals(condition.call()), "Condition was not met within " + timeoutMs + " ms");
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
}
