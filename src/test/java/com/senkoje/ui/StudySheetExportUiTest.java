package com.senkoje.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.app.ApplicationContainer;
import com.senkoje.application.service.AppSettingsService;
import com.senkoje.domain.model.Card;
import com.senkoje.domain.model.CardExample;
import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.DefinitionLanguage;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.infrastructure.config.AppDataPathResolver;
import com.senkoje.infrastructure.exporter.StudySheetExporter;
import com.senkoje.infrastructure.exporter.StudySheetExporter.Format;
import com.senkoje.infrastructure.exporter.StudySheetExporter.Layout;
import com.senkoje.infrastructure.exporter.StudySheetExporter.Options;
import com.senkoje.infrastructure.exporter.StudySheetExporter.Scope;
import com.senkoje.presentation.controller.DeckDetailController;
import com.senkoje.presentation.controller.ImportExportController;
import com.senkoje.presentation.controller.MainShellController;
import com.senkoje.presentation.theme.ThemeManager;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Bounds;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Kiểm thử tích hợp giao diện cho tính năng Xuất bảng ôn tập in ấn (Study Sheet Export)
 * trên cả hai màn hình {@link DeckDetailController} và {@link ImportExportController}
 * ở độ phân giải 1280x720 với đầy đủ ma trận VI/EN và Dark/Light theme.
 */
class StudySheetExportUiTest {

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
    void shouldDisplayExportSheetActionAndDialogInDeckDetailAcrossThemesLocalesAndExportOffFx(@TempDir Path tempDir)
            throws Exception {
        Path dbPath = tempDir.resolve("study-sheet-deck-detail.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            container.getAppSettingsService().setLearningLanguage(TargetLanguage.JA);
            Deck jaDeck = container.getDeckService().createDeck(
                    "JLPT N5 Export Set",
                    TargetLanguage.JA,
                    DefinitionLanguage.VI,
                    ProficiencyLevel.JLPT_N5,
                    "Core vocabulary"
            );
            Card starredCard = container.getCardService().createCard(
                    jaDeck.id(), CardType.VOCABULARY, "図書館", "としょかん", "thư viện",
                    "noun", ProficiencyLevel.JLPT_N5, null, null, List.of(),
                    List.of(new CardExample(null, null, "図書館で読みます。", "Tôi đọc ở thư viện.",
                            DefinitionLanguage.VI, 1))
            );
            container.getCardService().createCard(
                    jaDeck.id(), CardType.VOCABULARY, "学校", "がっこう", "trường học",
                    "noun", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of()
            );
            container.getCardService().createCard(
                    jaDeck.id(), CardType.VOCABULARY, "先生", "せんせい", "giáo viên",
                    "noun", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of()
            );
            container.getCardService().createCard(
                    jaDeck.id(), CardType.VOCABULARY, "食べる", "たべる", "ăn",
                    "verb", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of()
            );
            container.getCardService().setStarred(starredCard.id(), true);

            // 1. Kiểm tra bố cục nút #deckDetailExportSheetButton bên trong MainShell 1280x720 (thanh bên mở rộng 232px)
            MainShellController shell = new MainShellController(container);
            Scene shellScene = runOnFxThread(() -> {
                FXMLLoader loader = new FXMLLoader(
                        MainShellController.class.getResource("/fxml/main-shell.fxml"));
                loader.setControllerFactory(type -> shell);
                Parent root = loader.load();
                Scene created = new Scene(root, 1280, 720);
                container.getThemeManager().registerScene(created);
                shell.openDeckDetail(jaDeck.id());
                return created;
            });

            waitUntil(() -> runOnFxThread(() -> {
                Button exportBtn = (Button) shellScene.getRoot().lookup("#deckDetailExportSheetButton");
                return exportBtn != null && !exportBtn.isDisabled();
            }));

            for (String theme : List.of(AppSettingsService.THEME_DARK, AppSettingsService.THEME_LIGHT)) {
                for (String lang : List.of("vi", "en")) {
                    runOnFxThread(() -> {
                        container.getThemeManager().setTheme(theme);
                        container.getLocalizationManager().setLanguage(lang);
                        Parent root = shellScene.getRoot();
                        root.applyCss();
                        root.layout();

                        Button exportBtn = (Button) root.lookup("#deckDetailExportSheetButton");
                        Button settingsBtn = (Button) root.lookup("#deckDetailSettingsButton");
                        assertNotNull(exportBtn);
                        assertNotNull(settingsBtn);
                        assertFalse(exportBtn.isDisabled());
                        assertEquals("vi".equals(lang) ? "Xuất bảng ôn" : "Export Sheet", exportBtn.getText());

                        Bounds exportBounds = exportBtn.localToScene(exportBtn.getLayoutBounds());
                        Bounds settingsBounds = settingsBtn.localToScene(settingsBtn.getLayoutBounds());
                        assertTrue(exportBounds.getWidth() > 70.0);
                        assertTrue(settingsBounds.getMaxX() <= 1280.0,
                                "DeckDetail header actions must fit within 1280px in " + lang + "/" + theme);
                        return null;
                    });
                }
            }

            // 2. Kiểm tra hộp thoại cấu hình và luồng xuất tệp nền của DeckDetailController
            DeckDetailController directController = new DeckDetailController(
                    container.getDeckService(),
                    container.getCardService(),
                    container.getPracticeSessionService(),
                    container.getAppSettingsService(),
                    null,
                    container.getLocalizationManager(),
                    container.getThemeManager(),
                    container.getBackgroundTaskExecutor(),
                    () -> {
                    },
                    (id, mode) -> {
                    }
            );
            Scene directScene = runOnFxThread(() -> {
                FXMLLoader loader = new FXMLLoader(
                        DeckDetailController.class.getResource("/fxml/deck-detail-view.fxml"));
                loader.setControllerFactory(type -> directController);
                Parent root = loader.load();
                Scene created = new Scene(root, 1048, 720);
                container.getThemeManager().registerScene(created);
                directController.openDeck(jaDeck.id());
                root.applyCss();
                root.layout();
                return created;
            });

            waitUntil(() -> runOnFxThread(() -> directController.getCurrentSummary() != null
                    && directController.getCurrentSummary().totalActiveCount() == 4));

            for (String theme : List.of(AppSettingsService.THEME_DARK, AppSettingsService.THEME_LIGHT)) {
                for (String lang : List.of("vi", "en")) {
                    runOnFxThread(() -> {
                        container.getThemeManager().setTheme(theme);
                        container.getLocalizationManager().setLanguage(lang);
                        Dialog<Options> dialog = directController.createExportStudySheetDialog();
                        assertNotNull(dialog);
                        String expectedCss = AppSettingsService.THEME_DARK.equals(theme)
                                ? ThemeManager.DARK_THEME_STYLESHEET
                                : ThemeManager.LIGHT_THEME_STYLESHEET;
                        assertTrue(dialog.getDialogPane().getStylesheets().stream()
                                .anyMatch(url -> url.endsWith(expectedCss)));

                        @SuppressWarnings("unchecked")
                        ComboBox<Layout> layoutCombo = (ComboBox<Layout>) dialog.getDialogPane()
                                .lookup("#studySheetLayoutComboBox");
                        @SuppressWarnings("unchecked")
                        ComboBox<Format> formatCombo = (ComboBox<Format>) dialog.getDialogPane()
                                .lookup("#studySheetFormatComboBox");
                        @SuppressWarnings("unchecked")
                        ComboBox<Scope> scopeCombo = (ComboBox<Scope>) dialog.getDialogPane()
                                .lookup("#studySheetScopeComboBox");
                        @SuppressWarnings("unchecked")
                        ComboBox<Integer> countCombo = (ComboBox<Integer>) dialog.getDialogPane()
                                .lookup("#studySheetQuestionCountComboBox");
                        Label hintLabel = (Label) dialog.getDialogPane().lookup("#studySheetHintLabel");

                        assertNotNull(layoutCombo);
                        assertNotNull(formatCombo);
                        assertNotNull(scopeCombo);
                        assertNotNull(countCombo);
                        assertNotNull(hintLabel);

                        assertEquals(Layout.GLOSSARY, layoutCombo.getValue());
                        assertFalse(countCombo.isVisible(), "Question count selector stays hidden for Glossary layout");
                        assertTrue(hintLabel.getText().contains("Kana"));

                        layoutCombo.setValue(Layout.PRACTICE_TEST);
                        assertTrue(countCombo.isVisible(), "Question count selector shows for Practice Test layout");
                        return null;
                    });
                }
            }

            // Thực thi xuất HTML bảng từ vựng ngoài luồng FX và xác minh trạng thái xác nhận bản địa hóa
            Path exportedHtml = tempDir.resolve("deck-detail-exported.html");
            AtomicBoolean completed = new AtomicBoolean(false);
            runOnFxThread(() -> {
                container.getLocalizationManager().setLanguage("en");
                directController.exportStudySheetToPath(
                        Options.of(Format.HTML, Layout.GLOSSARY, Scope.STARRED_ONLY, "en"),
                        exportedHtml,
                        () -> completed.set(true)
                );
                return null;
            });

            waitUntil(completed::get);
            assertTrue(Files.isRegularFile(exportedHtml));
            String exportedContent = Files.readString(exportedHtml, StandardCharsets.UTF_8);
            assertTrue(exportedContent.contains("Reading (Kana)"));
            assertTrue(exportedContent.contains("図書館"));
            assertFalse(exportedContent.contains("学校"));

            runOnFxThread(() -> {
                directScene.getRoot().applyCss();
                directScene.getRoot().layout();
                Label statusLabel = (Label) directScene.getRoot().lookup("#previewStatusLabel");
                assertNotNull(statusLabel);
                assertTrue(statusLabel.isVisible());
                assertTrue(statusLabel.getText().contains("deck-detail-exported.html"));
                return null;
            });
        }
    }

    @Test
    void shouldLocalizeStudySheetSectionAndExportOffFxInImportExportView(@TempDir Path tempDir) throws Exception {
        Path dbPath = tempDir.resolve("study-sheet-import-export.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            Deck enDeck = container.getDeckService().createDeck(
                    "IELTS Core B2",
                    TargetLanguage.EN,
                    DefinitionLanguage.VI,
                    ProficiencyLevel.CEFR_B2,
                    "Academic terms"
            );
            Card card1 = container.getCardService().createCard(
                    enDeck.id(), CardType.VOCABULARY, "mitigate", "/ˈmɪt.ɪ.ɡeɪt/", "giảm nhẹ",
                    "verb", ProficiencyLevel.CEFR_B2, null, null, List.of(),
                    List.of(new CardExample(null, null, "Policies mitigate climate risks.",
                            "Các chính sách giảm nhẹ rủi ro khí hậu.", DefinitionLanguage.VI, 1))
            );
            container.getCardService().createCard(
                    enDeck.id(), CardType.VOCABULARY, "pragmatic", "/præɡˈmæt.ɪk/", "thực dụng",
                    "adjective", ProficiencyLevel.CEFR_B2, null, null, List.of(), List.of()
            );
            container.getCardService().createCard(
                    enDeck.id(), CardType.VOCABULARY, "ubiquitous", "/juːˈbɪk.wɪ.təs/", "phổ biến khắp nơi",
                    "adjective", ProficiencyLevel.CEFR_B2, null, null, List.of(), List.of()
            );
            container.getCardService().createCard(
                    enDeck.id(), CardType.VOCABULARY, "scrutinize", "/ˈskruː.tɪ.naɪz/", "xem xét kỹ lưỡng",
                    "verb", ProficiencyLevel.CEFR_B2, null, null, List.of(), List.of()
            );
            container.getCardService().setStarred(card1.id(), true);

            AtomicReference<ImportExportController> controllerRef = new AtomicReference<>();
            Scene scene = runOnFxThread(() -> {
                ImportExportController controller = new ImportExportController(
                        container.getDeckService(),
                        container.getCardService(),
                        container.getDeckRepository(),
                        container.getCardRepository(),
                        container.getDeckJsonExporter(),
                        container.getVocabularyCsvExporter(),
                        container.getDeckJsonImporter(),
                        container.getVocabularyCsvImporter(),
                        container.getAtomicDeckImporter(),
                        container.getAnkiApkgImporter(),
                        container.getSqliteBackupService(),
                        container.getLocalizationManager(),
                        container.getThemeManager(),
                        container.getBackgroundTaskExecutor()
                );
                FXMLLoader loader = new FXMLLoader(
                        ImportExportController.class.getResource("/fxml/import-export-view.fxml"));
                loader.setControllerFactory(type -> controller);
                Parent root = loader.load();
                Scene created = new Scene(root, 1280, 720);
                container.getThemeManager().registerScene(created);
                root.applyCss();
                root.layout();
                controllerRef.set(controller);
                return created;
            });

            ImportExportController controller = controllerRef.get();
            assertNotNull(controller);

            for (String theme : List.of(AppSettingsService.THEME_DARK, AppSettingsService.THEME_LIGHT)) {
                for (String lang : List.of("vi", "en")) {
                    runOnFxThread(() -> {
                        container.getThemeManager().setTheme(theme);
                        container.getLocalizationManager().setLanguage(lang);
                        Parent root = scene.getRoot();
                        root.applyCss();
                        root.layout();

                        Label sectionTitle = (Label) root.lookup("#studySheetSectionTitleLabel");
                        Button exportBtn = (Button) root.lookup("#exportStudySheetButton");
                        @SuppressWarnings("unchecked")
                        ComboBox<ImportExportController.StudySheetLayoutChoice> layoutCombo =
                                (ComboBox<ImportExportController.StudySheetLayoutChoice>) root
                                        .lookup("#studySheetLayoutComboBox");
                        @SuppressWarnings("unchecked")
                        ComboBox<ImportExportController.StudySheetFormatChoice> formatCombo =
                                (ComboBox<ImportExportController.StudySheetFormatChoice>) root
                                        .lookup("#studySheetFormatComboBox");
                        @SuppressWarnings("unchecked")
                        ComboBox<ImportExportController.StudySheetScopeChoice> scopeCombo =
                                (ComboBox<ImportExportController.StudySheetScopeChoice>) root
                                        .lookup("#studySheetScopeComboBox");

                        assertNotNull(sectionTitle);
                        assertNotNull(exportBtn);
                        assertNotNull(layoutCombo);
                        assertNotNull(formatCombo);
                        assertNotNull(scopeCombo);

                        assertEquals(
                                "vi".equals(lang)
                                        ? "Xuất bảng ôn tập (HTML / Markdown)"
                                        : "Export Study Sheet (HTML / Markdown)",
                                sectionTitle.getText()
                        );
                        assertEquals(
                                "vi".equals(lang) ? "Xuất bảng ôn tập..." : "Export Study Sheet...",
                                exportBtn.getText()
                        );
                        assertEquals(
                                "vi".equals(lang) ? "Bảng từ vựng / Bảng chú giải" : "Glossary / Vocabulary Table",
                                layoutCombo.getButtonCell().getText()
                        );
                        assertEquals(
                                "vi".equals(lang) ? "HTML in ấn (.html)" : "Printable HTML (.html)",
                                formatCombo.getButtonCell().getText()
                        );
                        assertEquals(
                                "vi".equals(lang) ? "Tất cả thẻ hoạt động" : "All active cards",
                                scopeCombo.getButtonCell().getText()
                        );
                        return null;
                    });
                }
            }

            // Xuất Đề kiểm tra Markdown từ ImportExportController ngoài luồng FX và xác minh trạng thái động
            Path testMdPath = tempDir.resolve("ielts-practice-test.md");
            AtomicBoolean exported = new AtomicBoolean(false);
            runOnFxThread(() -> {
                container.getLocalizationManager().setLanguage("vi");
                controller.exportStudySheetToPath(
                        enDeck,
                        Options.of(Format.MARKDOWN, Layout.PRACTICE_TEST, Scope.ALL_ACTIVE, "vi"),
                        testMdPath,
                        () -> exported.set(true)
                );
                return null;
            });

            waitUntil(exported::get);
            assertTrue(Files.isRegularFile(testMdPath));
            String mdContent = Files.readString(testMdPath, StandardCharsets.UTF_8);
            assertTrue(mdContent.contains("IELTS Core B2"));
            assertTrue(mdContent.contains("Đề kiểm tra in ấn"));
            assertTrue(mdContent.contains("## Đáp án"));
            assertFalse(mdContent.contains("JLPT"));

            // Xác minh thông báo kết quả tự cập nhật trực tiếp khi đổi VI -> EN
            runOnFxThread(() -> {
                Label statusLabel = (Label) scene.getRoot().lookup("#studySheetStatusLabel");
                assertTrue(statusLabel.isVisible());
                assertTrue(statusLabel.getText().contains("Đã xuất bảng ôn tập (4 thẻ)"));

                container.getLocalizationManager().setLanguage("en");
                assertTrue(statusLabel.getText().contains("Exported study sheet (4 cards)"));
                return null;
            });
        }
    }

    private static void waitUntil(Callable<Boolean> condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(12);
        while (System.nanoTime() < deadline) {
            if (Boolean.TRUE.equals(condition.call())) {
                return;
            }
            Thread.sleep(35);
        }
        assertTrue(Boolean.TRUE.equals(condition.call()), "Timed out waiting for expected UI state");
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
            throw new AssertionError("FX thread failure", failure.get());
        }
        return result.get();
    }
}
