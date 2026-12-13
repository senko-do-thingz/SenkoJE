package com.senkoje.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.app.ApplicationContainer;
import com.senkoje.domain.model.DictionaryLanguage;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.infrastructure.config.AppDataPathResolver;
import com.senkoje.presentation.controller.CardEditorDialog;
import com.senkoje.presentation.controller.DictionaryController;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Kiểm thử giao diện JavaFX cho {@link DictionaryController}:
 * tra cứu Romaji không dấu trường âm (tokyo, koko), tra cứu tiếng Anh (library),
 * trích xuất chip chữ Hán, chuyển đổi ngôn ngữ vi/en trực tiếp và dữ liệu điền sẵn Thêm vào bộ thẻ.
 */
class DictionaryControllerUiTest {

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
    void shouldSearchJapaneseWithNonMacronRomajiDisplayKanjiChipsAndSwitchLocaleLive(@TempDir Path tempDir)
            throws Exception {
        Path dbPath = tempDir.resolve("dictionary-ui-ja.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            LoadedDictionaryView loaded = runOnFxThread(() -> loadDictionaryView(container));
            DictionaryController controller = loaded.controller();
            Parent root = loaded.root();

            // 1. Tra cứu "tokyo" không cần dấu trường âm trong chế độ Tiếng Nhật
            runOnFxThread(() -> {
                controller.search("tokyo");
                return null;
            });
            waitUntil(() -> controller.getLastSearchResult() != null
                    && !controller.getResultsListView().getItems().isEmpty());

            runOnFxThread(() -> {
                assertEquals("東京", controller.getResultsListView().getItems().getFirst().term());
                assertEquals("東京", controller.getSelectedEntry().term());

                Label relaxedHint = (Label) root.lookup("#relaxedMatchHintLabel");
                assertNotNull(relaxedHint);
                assertTrue(relaxedHint.isVisible(), "Relaxed Romaji hint should be visible for 'tokyo'");

                Label hanVietBadge = (Label) root.lookup("#detailHanVietBadge");
                assertNotNull(hanVietBadge);
                assertTrue(hanVietBadge.isVisible());
                assertTrue(hanVietBadge.getText().contains("ĐÔNG KINH"));

                // Xác minh 2 chip chữ Hán 東 và 京 được tạo sẵn
                List<String> chipTexts = controller.getKanjiChipsPane().getChildren().stream()
                        .filter(Button.class::isInstance)
                        .map(node -> ((Button) node).getText())
                        .toList();
                assertEquals(List.of("東", "京"), chipTexts);

                // Xác minh dữ liệu điền sẵn cho hộp thoại Thêm vào bộ thẻ
                CardEditorDialog.CardPrefillData prefill = controller.buildAddToDeckPrefill();
                assertNotNull(prefill);
                assertEquals(TargetLanguage.JA, prefill.preferredLanguage());
                assertEquals("東京", prefill.term());
                assertEquals("とうきょう", prefill.reading());
                assertEquals("東京[とうきょう]", prefill.furigana());
                assertEquals("N5", prefill.level());
                assertFalse(prefill.meaning().isBlank());
                assertFalse(prefill.examples().isEmpty());
                return null;
            });

            // 2. Tra cứu "koko" phải trả về cả ここ (xếp trước) và 高校
            runOnFxThread(() -> {
                controller.search("koko");
                return null;
            });
            waitUntil(() -> controller.getLastSearchResult() != null
                    && "koko".equals(controller.getLastSearchResult().query().rawQuery()));

            runOnFxThread(() -> {
                List<String> terms = controller.getResultsListView().getItems().stream()
                        .map(entry -> entry.term())
                        .toList();
                assertTrue(terms.size() >= 2);
                assertEquals("ここ", terms.get(0));
                assertTrue(terms.contains("高校"));
                assertEquals("ここ", controller.getSelectedEntry().term());

                // 3. Chuyển đổi ngôn ngữ trực tiếp vi -> en -> vi phải giữ nguyên kết quả và mục đang chọn
                Label titleLabel = (Label) root.lookup("#titleLabel");
                assertEquals("Từ điển song ngữ ngoại tuyến", titleLabel.getText());

                container.getLocalizationManager().setLanguage("en");
                assertEquals("Offline Bilingual Dictionary", titleLabel.getText());
                assertEquals("ここ", controller.getSelectedEntry().term());
                assertEquals(terms, controller.getResultsListView().getItems().stream()
                        .map(entry -> entry.term())
                        .toList());

                container.getLocalizationManager().setLanguage("vi");
                assertEquals("Từ điển song ngữ ngoại tuyến", titleLabel.getText());
                assertEquals("ここ", controller.getSelectedEntry().term());
                return null;
            });
        }
    }

    @Test
    void shouldSwitchToEnglishSearchLibraryAndBuildEnglishAddToDeckPrefill(@TempDir Path tempDir) throws Exception {
        Path dbPath = tempDir.resolve("dictionary-ui-en.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            LoadedDictionaryView loaded = runOnFxThread(() -> loadDictionaryView(container));
            DictionaryController controller = loaded.controller();
            Parent root = loaded.root();

            runOnFxThread(() -> {
                controller.getLanguageComboBox().setValue(DictionaryController.SearchMode.EN);
                assertTrue(controller.getLevelFilterComboBox().getItems().containsAll(
                        List.of("ALL", "A1", "A2", "B1", "B2", "C1", "C2")));
                controller.search("library");
                return null;
            });

            waitUntil(() -> controller.getLastSearchResult() != null
                    && controller.getLastSearchResult().query().language() == DictionaryLanguage.EN
                    && !controller.getResultsListView().getItems().isEmpty());

            runOnFxThread(() -> {
                assertEquals("library", controller.getSelectedEntry().term());
                Label readingLabel = (Label) root.lookup("#detailReadingLabel");
                assertTrue(readingLabel.getText().contains("/"), "Expected IPA notation for English entry");
                assertTrue(controller.getKanjiChipsPane().getChildren().isEmpty());

                CardEditorDialog.CardPrefillData prefill = controller.buildAddToDeckPrefill();
                assertNotNull(prefill);
                assertEquals(TargetLanguage.EN, prefill.preferredLanguage());
                assertEquals("library", prefill.term());
                assertTrue(prefill.reading().contains("/"));
                assertEquals("A1", prefill.level());
                assertTrue(prefill.meaning().contains("thư viện"));
                assertFalse(prefill.examples().isEmpty());
                return null;
            });
        }
    }

    @Test
    void shouldResolveDirectKanjiMatchesAndKanjiModeQueriesOffline(@TempDir Path tempDir) throws Exception {
        Path dbPath = tempDir.resolve("dictionary-ui-kanji.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            LoadedDictionaryView loaded = runOnFxThread(() -> loadDictionaryView(container));
            DictionaryController controller = loaded.controller();

            // 1. Tra cứu "撃" trong chế độ JA luôn hiển thị dải Kanji khớp truy vấn ngay cả khi chưa có từ vựng
            runOnFxThread(() -> {
                controller.search("撃");
                return null;
            });
            waitUntil(() -> !controller.getLastQueryKanjiMatches().isEmpty());

            runOnFxThread(() -> {
                assertEquals("撃", controller.getLastQueryKanjiMatches().getFirst().kanji());
                assertFalse(controller.getQueryKanjiChipsPane().getChildren().isEmpty());
                return null;
            });

            // 2. Chuyển sang chế độ Chữ Hán (Kanji) và tra cứu theo Kanji, Hán-Việt không dấu và Romaji
            runOnFxThread(() -> {
                controller.setSearchMode(DictionaryController.SearchMode.KANJI);
                controller.search("utsu");
                return null;
            });
            waitUntil(() -> !controller.getLastKanjiModeResults().isEmpty());

            runOnFxThread(() -> {
                assertTrue(controller.getLastKanjiModeResults().stream().anyMatch(k -> "鬱".equals(k.kanji())));
                assertNotNull(controller.getSelectedKanjiInfo());
                return null;
            });
        }
    }

    @Test
    void shouldRenderExampleWordsForKanjiAiAndSwitchToWordOnRowClick(@TempDir Path tempDir) throws Exception {
        Path dbPath = tempDir.resolve("dictionary-ui-kanji-examples.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            LoadedDictionaryView loaded = runOnFxThread(() -> loadDictionaryView(container));
            DictionaryController controller = loaded.controller();
            Parent root = loaded.root();

            runOnFxThread(() -> {
                controller.setSearchMode(DictionaryController.SearchMode.KANJI);
                controller.search("愛");
                return null;
            });
            waitUntil(() -> controller.getSelectedKanjiInfo() != null
                    && "愛".equals(controller.getSelectedKanjiInfo().kanji())
                    && !((VBox) root.lookup("#kanjiExampleWordsListBox")).getChildren().isEmpty());

            runOnFxThread(() -> {
                VBox section = (VBox) root.lookup("#kanjiExampleWordsBox");
                VBox listBox = (VBox) root.lookup("#kanjiExampleWordsListBox");
                assertNotNull(section);
                assertNotNull(listBox);
                assertTrue(section.isVisible(), "Example words section should be visible for 愛");
                assertTrue(listBox.getChildren().size() >= 5,
                        "Expected at least 5 example words for 愛, got " + listBox.getChildren().size());

                // Kiểm tra văn bản hiển thị có chứa các từ vựng tiêu biểu của chữ 愛
                String allRowText = listBox.lookupAll(".label").stream()
                        .filter(Label.class::isInstance)
                        .map(node -> ((Label) node).getText())
                        .reduce("", (a, b) -> a + " " + b);
                assertTrue(allRowText.contains("愛する"), "Expected 愛する in example words: " + allRowText);
                assertTrue(allRowText.contains("可愛い"), "Expected 可愛い in example words: " + allRowText);
                assertTrue(allRowText.contains("愛情"), "Expected 愛情 in example words: " + allRowText);
                return null;
            });
        }
    }

    private static LoadedDictionaryView loadDictionaryView(ApplicationContainer container) throws Exception {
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
        FXMLLoader loader = new FXMLLoader(DictionaryController.class.getResource("/fxml/dictionary-view.fxml"));
        loader.setControllerFactory(type -> controller);
        Parent root = loader.load();
        Scene scene = new Scene(root, 1200, 800);
        container.getThemeManager().registerScene(scene);
        root.applyCss();
        root.layout();
        return new LoadedDictionaryView(root, controller);
    }

    private static void waitUntil(BooleanSupplier condition) throws Exception {
        long deadline = System.currentTimeMillis() + 15_000L;
        while (System.currentTimeMillis() < deadline) {
            boolean met = runOnFxThread(condition::getAsBoolean);
            if (met) {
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

    private record LoadedDictionaryView(Parent root, DictionaryController controller) {
    }
}
