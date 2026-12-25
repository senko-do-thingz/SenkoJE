package com.senkoje.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.app.ApplicationContainer;
import com.senkoje.application.service.AppSettingsService;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.infrastructure.config.AppDataPathResolver;
import com.senkoje.infrastructure.tts.TtsAvailability;
import com.senkoje.infrastructure.tts.TtsManager;
import com.senkoje.infrastructure.tts.TtsPlaybackRequest;
import com.senkoje.infrastructure.tts.TtsPlaybackResult;
import com.senkoje.infrastructure.tts.TtsService;
import com.senkoje.infrastructure.tts.TtsVoice;
import com.senkoje.infrastructure.tts.UnsupportedTtsProvider;
import com.senkoje.persistence.migration.DatabaseMigrator;
import com.senkoje.persistence.repository.SqliteAppSettingRepository;
import com.senkoje.persistence.sqlite.SqliteConnectionManager;
import com.senkoje.presentation.controller.DictionaryController;
import com.senkoje.presentation.controller.SettingsController;
import com.senkoje.presentation.controller.SettingsController.VoiceOption;
import com.senkoje.presentation.i18n.LocalizationManager;
import com.senkoje.presentation.theme.ThemeManager;
import com.senkoje.presentation.util.BackgroundTaskExecutor;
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
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Kiểm thử tích hợp giao diện cho cơ chế cách ly ngôn ngữ đang học (JA/EN)
 * trên hai màn hình Từ điển và Cài đặt, đảm bảo chế độ học tiếng Anh không rò rỉ
 * nội dung đặc thù tiếng Nhật như Kanji, Kana, Jisho hay ghi chú gõ tiếng Nhật.
 */
class LearningLanguageIsolationUiTest {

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
    void shouldIsolateEnglishLearningModeFromJapaneseCopyAcrossDictionary(@TempDir Path tempDir) throws Exception {
        Path dbPath = tempDir.resolve("dictionary-ui-en-isolation.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            container.getAppSettingsService().setLearningLanguage(TargetLanguage.EN);
            container.getLocalizationManager().setLanguage("en");

            LoadedDictionaryView loaded = runOnFxThread(() -> {
                LoadedDictionaryView view = loadDictionaryView(container);
                view.controller().setAppSettingsService(container.getAppSettingsService());
                view.controller().refresh();
                return view;
            });
            DictionaryController controller = loaded.controller();
            Parent root = loaded.root();

            runOnFxThread(() -> {
                Label subtitleLabel = (Label) root.lookup("#subtitleLabel");
                Label detailEmptyDesc = (Label) root.lookup("#detailEmptyDescriptionLabel");
                Node placeholder = controller.getResultsListView().getPlaceholder();
                assertNotNull(subtitleLabel);
                assertNotNull(detailEmptyDesc);
                assertNotNull(placeholder);

                String placeholderText = placeholder.lookupAll(".label").stream()
                        .filter(Label.class::isInstance)
                        .map(node -> ((Label) node).getText())
                        .reduce("", (a, b) -> a + " " + b);

                String combinedVisibleText = subtitleLabel.getText() + " " + detailEmptyDesc.getText()
                        + " " + placeholderText;
                String lower = combinedVisibleText.toLowerCase();

                // Chế độ học tiếng Anh tuyệt đối không rò rỉ chuỗi Kanji, Kana, tokyo hoặc toshokan
                assertFalse(lower.contains("kanji"), "Unexpected Kanji copy in EN mode: " + combinedVisibleText);
                assertFalse(lower.contains("kana"), "Unexpected Kana copy in EN mode: " + combinedVisibleText);
                assertFalse(lower.contains("tokyo"), "Unexpected tokyo example in EN mode: " + combinedVisibleText);
                assertFalse(lower.contains("toshokan"), "Unexpected toshokan example in EN mode: " + combinedVisibleText);
                assertFalse(lower.contains("japanese"), "Unexpected Japanese copy in EN mode: " + combinedVisibleText);
                assertTrue(placeholderText.contains("hello") && placeholderText.contains("library"));

                // Kiểm tra chuyển ngôn ngữ giao diện sang tiếng Việt vẫn giữ cách ly hoàn toàn cho chế độ EN
                container.getLocalizationManager().setLanguage("vi");
                String viPlaceholderText = controller.getResultsListView().getPlaceholder().lookupAll(".label")
                        .stream()
                        .filter(Label.class::isInstance)
                        .map(node -> ((Label) node).getText())
                        .reduce("", (a, b) -> a + " " + b);
                String viCombined = subtitleLabel.getText() + " " + detailEmptyDesc.getText() + " " + viPlaceholderText;
                String viLower = viCombined.toLowerCase();
                assertFalse(viLower.contains("kanji"), "Unexpected Kanji copy in VI/EN mode: " + viCombined);
                assertFalse(viLower.contains("kana"), "Unexpected Kana copy in VI/EN mode: " + viCombined);
                assertFalse(viLower.contains("tokyo"), "Unexpected tokyo example in VI/EN mode: " + viCombined);
                assertFalse(viLower.contains("toshokan"), "Unexpected toshokan example in VI/EN mode: " + viCombined);
                assertFalse(viLower.contains("tiếng nhật"), "Unexpected Japanese copy in VI/EN mode: " + viCombined);
                return null;
            });
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldIsolateEnglishLearningModeAcrossSettingsTabsAndLiveSwitch(@TempDir Path tempDir) throws Exception {
        Path dbPath = tempDir.resolve("settings-ui-en-isolation.db");
        SqliteConnectionManager manager = new SqliteConnectionManager(dbPath);
        new DatabaseMigrator(manager).migrate();
        AppSettingsService settingsService = new AppSettingsService(new SqliteAppSettingRepository(manager));

        TtsService fakeSystem = new TtsService() {
            @Override
            public String getProviderId() {
                return "system";
            }

            @Override
            public TtsAvailability checkAvailability() {
                return new TtsAvailability(true, "system", "tts.status.ready", "Fake System");
            }

            @Override
            public List<TtsVoice> listVoices(TargetLanguage language) {
                if (language == TargetLanguage.JA) {
                    return List.of(new TtsVoice("Fake Haruka", "Fake Haruka (ja-JP)", TargetLanguage.JA));
                }
                return List.of(new TtsVoice("Fake David", "Fake David (en-US)", TargetLanguage.EN));
            }

            @Override
            public TtsPlaybackResult speak(TtsPlaybackRequest request) {
                return new TtsPlaybackResult(true, "system", "tts.status.played", "");
            }

            @Override
            public void stop() {
            }
        };

        TtsManager ttsManager = new TtsManager(
                settingsService, fakeSystem, new UnsupportedTtsProvider(), new UnsupportedTtsProvider());
        LocalizationManager localizationManager = new LocalizationManager(settingsService);
        ThemeManager themeManager = new ThemeManager(settingsService);

        try (BackgroundTaskExecutor executor = new BackgroundTaskExecutor()) {
            SettingsController controller = new SettingsController(
                    settingsService, ttsManager, localizationManager, themeManager, executor, dbPath);

            Scene scene = runOnFxThread(() -> {
                FXMLLoader loader = new FXMLLoader(
                        SettingsController.class.getResource("/fxml/settings-view.fxml"));
                loader.setControllerFactory(type -> controller);
                Parent root = loader.load();
                Scene created = new Scene(root, 1000, 760);
                themeManager.registerScene(created);
                controller.refresh();
                return created;
            });

            // Chờ tác vụ nền nạp danh sách giọng đọc hoàn tất trước khi kiểm tra giao diện
            waitUntil(() -> runOnFxThread(() -> {
                Parent root = scene.getRoot();
                root.applyCss();
                root.layout();
                ComboBox<VoiceOption> jaBox = (ComboBox<VoiceOption>) root.lookup("#jaVoiceComboBox");
                return jaBox != null && jaBox.getItems().size() >= 2;
            }));

            runOnFxThread(() -> {
                Parent root = scene.getRoot();
                ComboBox<TargetLanguage> learningBox =
                        (ComboBox<TargetLanguage>) root.lookup("#learningLanguageComboBox");
                ToggleButton dictionaryTab = (ToggleButton) root.lookup("#dictionaryTabButton");
                ToggleButton ttsTab = (ToggleButton) root.lookup("#ttsTabButton");
                CheckBox onlineDictCheck = (CheckBox) root.lookup("#onlineDictionaryLookupCheckBox");
                Label typingNote = (Label) root.lookup("#typingNoteLabel");
                Node kanjiHeaderRow = root.lookup("#kanjiHeaderRow");
                Node kanjiToggleRow = root.lookup("#kanjiToggleRow");
                Node jaVoiceRow = root.lookup("#jaVoiceRow");
                Node enVoiceRow = root.lookup("#enVoiceRow");

                assertNotNull(learningBox);
                assertNotNull(dictionaryTab);
                assertNotNull(ttsTab);
                assertNotNull(onlineDictCheck);
                assertNotNull(typingNote);
                assertNotNull(kanjiHeaderRow);
                assertNotNull(kanjiToggleRow);
                assertNotNull(jaVoiceRow);
                assertNotNull(enVoiceRow);

                // Trong chế độ học JA: hiển thị Từ điển & Kanji, khối Kanji, ghi chú gõ tiếng Nhật và giọng đọc JA
                localizationManager.setLanguage("en");
                assertEquals(TargetLanguage.JA, learningBox.getValue());
                assertEquals("Dictionary & Kanji", dictionaryTab.getText());

                // Mở chủ động tab Từ điển để không phụ thuộc tab mặc định ban đầu
                dictionaryTab.fire();
                assertTrue(kanjiHeaderRow.isVisible() && kanjiHeaderRow.isManaged());
                assertTrue(kanjiToggleRow.isVisible() && kanjiToggleRow.isManaged());

                // Mở chủ động tab Phát âm TTS để kiểm tra ghi chú gõ và hàng giọng đọc JA/EN
                ttsTab.fire();
                assertTrue(typingNote.isVisible() && typingNote.isManaged());
                assertTrue(jaVoiceRow.isVisible() && jaVoiceRow.isManaged());
                assertFalse(enVoiceRow.isVisible());

                // Chuyển trực tiếp sang EN: tab đổi thành Dictionary, ẩn khối Kanji, bỏ Jisho và ẩn ghi chú gõ tiếng Nhật
                learningBox.setValue(TargetLanguage.EN);
                assertEquals("Dictionary", dictionaryTab.getText());
                assertFalse(dictionaryTab.getText().contains("Kanji"));
                assertFalse(kanjiHeaderRow.isVisible());
                assertFalse(kanjiHeaderRow.isManaged());
                assertFalse(kanjiToggleRow.isVisible());
                assertFalse(kanjiToggleRow.isManaged());
                assertFalse(onlineDictCheck.getText().contains("Jisho"));
                assertFalse(typingNote.isVisible());
                assertFalse(typingNote.isManaged());
                assertFalse(jaVoiceRow.isVisible());
                assertTrue(enVoiceRow.isVisible() && enVoiceRow.isManaged());

                // Chuyển qua tab Từ điển trong chế độ EN để đảm bảo các khối Kanji vẫn bị ẩn hoàn toàn
                dictionaryTab.fire();
                assertFalse(kanjiHeaderRow.isVisible());
                assertFalse(kanjiToggleRow.isVisible());

                // Chuyển ngôn ngữ giao diện sang tiếng Việt vẫn giữ tiêu đề tab chỉ là "Từ điển" trong chế độ EN
                localizationManager.setLanguage("vi");
                assertEquals("Từ điển", dictionaryTab.getText());
                assertFalse(dictionaryTab.getText().contains("Kanji"));
                assertFalse(onlineDictCheck.getText().contains("Jisho"));

                // Chuyển lại JA: khôi phục tiêu đề Từ điển & Kanji, khối Kanji, ghi chú gõ tiếng Nhật và giọng đọc JA
                learningBox.setValue(TargetLanguage.JA);
                assertEquals("Từ điển & Kanji", dictionaryTab.getText());
                assertTrue(kanjiHeaderRow.isVisible() && kanjiHeaderRow.isManaged());
                assertTrue(kanjiToggleRow.isVisible() && kanjiToggleRow.isManaged());
                ttsTab.fire();
                assertTrue(typingNote.isVisible() && typingNote.isManaged());
                assertTrue(jaVoiceRow.isVisible() && jaVoiceRow.isManaged());
                assertFalse(enVoiceRow.isVisible());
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

    private static void waitUntil(Callable<Boolean> condition) throws Exception {
        long deadline = System.currentTimeMillis() + 10_000L;
        while (System.currentTimeMillis() < deadline) {
            if (Boolean.TRUE.equals(condition.call())) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("Timed out waiting for async UI condition");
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
