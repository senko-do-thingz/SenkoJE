package com.senkoje.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.app.ApplicationContainer;
import com.senkoje.application.service.CurriculumLibraryService.CurriculumPackStatus;
import com.senkoje.application.service.SentenceGeneratorService;
import com.senkoje.domain.conjugation.Conjugator;
import com.senkoje.domain.generator.GeneratedSentence;
import com.senkoje.domain.generator.GenerationResult;
import com.senkoje.domain.generator.SentenceToken;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.infrastructure.config.AppDataPathResolver;
import com.senkoje.infrastructure.generator.OfflineSentenceGeneratorDatasetLoader;
import com.senkoje.infrastructure.nlp.FuriganaSegment;
import com.senkoje.presentation.component.FuriganaView;
import com.senkoje.presentation.component.TtsSpeedSelector;
import com.senkoje.presentation.controller.CurriculumLibraryController;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Set;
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
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TabPane;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;
import javax.imageio.ImageIO;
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
                controller.setSentenceGeneratorService(container.getSentenceGeneratorService());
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

    @Test
    void shouldDisplayRandomSentenceGeneratorForSupportedJaPointsWithVocabFilterFuriganaAndLiveLocalization(
            @TempDir Path tempDir
    ) throws Exception {
        Path dbPath = tempDir.resolve("library-generator-ui-test.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            AtomicReference<CurriculumLibraryController> controllerRef = new AtomicReference<>();
            AtomicReference<Parent> rootRef = new AtomicReference<>();
            AtomicReference<Scene> sceneRef = new AtomicReference<>();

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
                controller.setSentenceGeneratorService(container.getSentenceGeneratorService());
                FXMLLoader loader = new FXMLLoader(
                        CurriculumLibraryController.class.getResource("/fxml/curriculum-library-view.fxml"));
                loader.setControllerFactory(type -> controller);
                Parent root = loader.load();

                Scene scene = new Scene(root, 1280, 720);
                container.getThemeManager().registerScene(scene);
                root.applyCss();
                root.layout();

                controllerRef.set(controller);
                rootRef.set(root);
                sceneRef.set(scene);
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> !controllerRef.get().getDisplayedGrammarPoints().isEmpty()), 10_000);

            // 1. Điểm ngữ pháp chưa hỗ trợ (ja_n5_wa_desu) phải ẩn sạch khối sinh câu
            runOnFxThread(() -> {
                controllerRef.get().selectGrammarPointById("ja_n5_wa_desu");
                return null;
            });
            waitUntil(() -> runOnFxThread(() -> {
                Node tabContent = grammarTabContent(rootRef.get());
                Button generateBtn = (Button) tabContent.lookup("#grammarGeneratorButton");
                return generateBtn != null && !generateBtn.isDisabled();
            }), 10_000);

            runOnFxThread(() -> {
                VBox generatorBox = (VBox) grammarTabContent(rootRef.get()).lookup("#grammarGeneratorSectionBox");
                assertNotNull(generatorBox);
                assertFalse(generatorBox.isVisible());
                assertFalse(generatorBox.isManaged());
                return null;
            });

            // 2. Điểm ngữ pháp được hỗ trợ (ja_n5_tai_desu) hiển thị khối sinh câu, Furigana, bản dịch VI và thang JLPT
            runOnFxThread(() -> {
                controllerRef.get().selectGrammarPointById("ja_n5_tai_desu");
                return null;
            });
            waitUntil(() -> runOnFxThread(() -> {
                Node tabContent = grammarTabContent(rootRef.get());
                VBox generatorBox = (VBox) tabContent.lookup("#grammarGeneratorSectionBox");
                FuriganaView furiganaView = (FuriganaView) tabContent.lookup("#grammarGeneratorFuriganaView");
                Button generateBtn = (Button) tabContent.lookup("#grammarGeneratorButton");
                return generatorBox != null && generatorBox.isVisible() && generatorBox.isManaged()
                        && furiganaView != null && !furiganaView.getSegments().isEmpty()
                        && generateBtn != null && !generateBtn.isDisabled();
            }), 15_000);

            runOnFxThread(() -> {
                Node tabContent = grammarTabContent(rootRef.get());
                FuriganaView furiganaView = (FuriganaView) tabContent.lookup("#grammarGeneratorFuriganaView");
                Label translationLabel = (Label) tabContent.lookup("#grammarGeneratorTranslationLabel");
                @SuppressWarnings("unchecked")
                ComboBox<ProficiencyLevel> vocabCombo =
                        (ComboBox<ProficiencyLevel>) tabContent.lookup("#grammarGeneratorVocabLevelComboBox");
                CheckBox furiganaCheckBox = (CheckBox) tabContent.lookup("#grammarGeneratorFuriganaCheckBox");

                assertNotNull(furiganaView);
                assertFalse(furiganaView.getSegments().isEmpty());
                assertTrue(translationLabel.isVisible());
                assertTrue(translationLabel.isManaged());
                assertFalse(translationLabel.getText().isBlank());
                assertEquals(
                        List.of(
                                ProficiencyLevel.JLPT_N5,
                                ProficiencyLevel.JLPT_N4,
                                ProficiencyLevel.JLPT_N3,
                                ProficiencyLevel.JLPT_N2,
                                ProficiencyLevel.JLPT_N1
                        ),
                        List.copyOf(vocabCombo.getItems())
                );
                assertEquals(ProficiencyLevel.JLPT_N5, vocabCombo.getValue());
                assertTrue(furiganaCheckBox.isVisible());
                assertTrue(furiganaCheckBox.isManaged());
                assertTrue(furiganaCheckBox.isSelected());
                return null;
            });

            // 3. Nhấn nút Câu ngẫu nhiên 3 lần liên tiếp: mỗi lần sinh câu mới không lặp câu ngay trước đó
            for (int click = 0; click < 3; click++) {
                String previousSurface = runOnFxThread(() -> {
                    Node tabContent = grammarTabContent(rootRef.get());
                    FuriganaView furiganaView = (FuriganaView) tabContent.lookup("#grammarGeneratorFuriganaView");
                    String current = joinFuriganaSurface(furiganaView);
                    Button generateBtn = (Button) tabContent.lookup("#grammarGeneratorButton");
                    generateBtn.fire();
                    return current;
                });

                waitUntil(() -> runOnFxThread(() -> {
                    Node tabContent = grammarTabContent(rootRef.get());
                    Button generateBtn = (Button) tabContent.lookup("#grammarGeneratorButton");
                    FuriganaView furiganaView = (FuriganaView) tabContent.lookup("#grammarGeneratorFuriganaView");
                    return !generateBtn.isDisabled()
                            && !furiganaView.getSegments().isEmpty()
                            && !previousSurface.equals(joinFuriganaSurface(furiganaView));
                }), 10_000);
            }

            // 4. Bật/tắt hộp kiểm Hiện Furigana phải ẩn và hiện toàn bộ nhãn .furigana-ruby
            runOnFxThread(() -> {
                Node tabContent = grammarTabContent(rootRef.get());
                CheckBox furiganaCheckBox = (CheckBox) tabContent.lookup("#grammarGeneratorFuriganaCheckBox");
                FuriganaView furiganaView = (FuriganaView) tabContent.lookup("#grammarGeneratorFuriganaView");

                furiganaCheckBox.setSelected(false);
                assertFalse(furiganaView.isShowFurigana());
                Set<Node> rubyNodes = furiganaView.lookupAll(".furigana-ruby");
                assertFalse(rubyNodes.isEmpty(), "Expected at least one Furigana ruby label for JA sentence");
                for (Node ruby : rubyNodes) {
                    assertFalse(ruby.isVisible());
                    assertFalse(ruby.isManaged());
                }

                furiganaCheckBox.setSelected(true);
                assertTrue(furiganaView.isShowFurigana());
                for (Node ruby : rubyNodes) {
                    assertTrue(ruby.isVisible());
                    assertTrue(ruby.isManaged());
                }
                return null;
            });

            // 5. Đổi giới hạn từ vựng sang N4 và chuyển sang điểm ngữ pháp khác (ja_n5_te_kudasai) phải giữ nguyên N4
            runOnFxThread(() -> {
                Node tabContent = grammarTabContent(rootRef.get());
                @SuppressWarnings("unchecked")
                ComboBox<ProficiencyLevel> vocabCombo =
                        (ComboBox<ProficiencyLevel>) tabContent.lookup("#grammarGeneratorVocabLevelComboBox");
                vocabCombo.setValue(ProficiencyLevel.JLPT_N4);
                return null;
            });
            waitUntil(() -> runOnFxThread(() -> {
                Node tabContent = grammarTabContent(rootRef.get());
                Button generateBtn = (Button) tabContent.lookup("#grammarGeneratorButton");
                FuriganaView furiganaView = (FuriganaView) tabContent.lookup("#grammarGeneratorFuriganaView");
                return !generateBtn.isDisabled() && !furiganaView.getSegments().isEmpty();
            }), 10_000);

            runOnFxThread(() -> {
                controllerRef.get().selectGrammarPointById("ja_n5_te_kudasai");
                return null;
            });
            waitUntil(() -> runOnFxThread(() -> {
                Node tabContent = grammarTabContent(rootRef.get());
                VBox generatorBox = (VBox) tabContent.lookup("#grammarGeneratorSectionBox");
                Button generateBtn = (Button) tabContent.lookup("#grammarGeneratorButton");
                FuriganaView furiganaView = (FuriganaView) tabContent.lookup("#grammarGeneratorFuriganaView");
                return generatorBox.isVisible()
                        && !generateBtn.isDisabled()
                        && joinFuriganaSurface(furiganaView).contains("ください");
            }), 10_000);

            String sentenceBeforeLocaleSwitch = runOnFxThread(() -> {
                Node tabContent = grammarTabContent(rootRef.get());
                @SuppressWarnings("unchecked")
                ComboBox<ProficiencyLevel> vocabCombo =
                        (ComboBox<ProficiencyLevel>) tabContent.lookup("#grammarGeneratorVocabLevelComboBox");
                assertEquals(ProficiencyLevel.JLPT_N4, vocabCombo.getValue());
                assertEquals("Từ vựng: N4 trở xuống", vocabCombo.getButtonCell().getText());

                scrollGeneratorSectionIntoView(tabContent);
                FuriganaView furiganaView = (FuriganaView) tabContent.lookup("#grammarGeneratorFuriganaView");
                return joinFuriganaSurface(furiganaView);
            });
            String viTranslationBeforeSwitch = runOnFxThread(() -> {
                Label translationLabel = (Label) grammarTabContent(rootRef.get())
                        .lookup("#grammarGeneratorTranslationLabel");
                assertFalse(translationLabel.getText().isBlank());
                return translationLabel.getText();
            });
            captureScreenshotIfRequested(sceneRef.get(), "phase22a_dark_vi.png");

            // 6. Đổi ngôn ngữ trực tiếp vi -> en không được đổi câu hiện tại và phải cập nhật sạch mọi nhãn
            runOnFxThread(() -> {
                container.getLocalizationManager().setLanguage("en");
                Node tabContent = grammarTabContent(rootRef.get());
                FuriganaView furiganaView = (FuriganaView) tabContent.lookup("#grammarGeneratorFuriganaView");
                Label heading = (Label) tabContent.lookup("#grammarGeneratorHeadingLabel");
                Button generateBtn = (Button) tabContent.lookup("#grammarGeneratorButton");
                CheckBox furiganaCheckBox = (CheckBox) tabContent.lookup("#grammarGeneratorFuriganaCheckBox");
                @SuppressWarnings("unchecked")
                ComboBox<ProficiencyLevel> vocabCombo =
                        (ComboBox<ProficiencyLevel>) tabContent.lookup("#grammarGeneratorVocabLevelComboBox");
                Label translationLabel = (Label) tabContent.lookup("#grammarGeneratorTranslationLabel");

                assertEquals(sentenceBeforeLocaleSwitch, joinFuriganaSurface(furiganaView));
                assertEquals("Random Sentence Practice", heading.getText());
                assertEquals("Random Sentence", generateBtn.getText());
                assertEquals("Show Furigana", furiganaCheckBox.getText());
                assertEquals("Vocabulary: N4 and below", vocabCombo.getButtonCell().getText());
                assertNotEquals(viTranslationBeforeSwitch, translationLabel.getText());
                assertTrue(translationLabel.getText().contains("Please"),
                        "Expected English translation for ja_n5_te_kudasai: " + translationLabel.getText());
                assertFalse(translationLabel.getText().contains("library.grammar.generator."));

                scrollGeneratorSectionIntoView(tabContent);
                return null;
            });
            captureScreenshotIfRequested(sceneRef.get(), "phase22a_dark_en.png");

            // 7. Chuyển chủ đề sang Sáng (light) và đổi ngôn ngữ en -> vi trực tiếp
            runOnFxThread(() -> {
                container.getThemeManager().setTheme("light");
                scrollGeneratorSectionIntoView(grammarTabContent(rootRef.get()));
                return null;
            });
            captureScreenshotIfRequested(sceneRef.get(), "phase22a_light_en.png");

            runOnFxThread(() -> {
                container.getLocalizationManager().setLanguage("vi");
                Node tabContent = grammarTabContent(rootRef.get());
                FuriganaView furiganaView = (FuriganaView) tabContent.lookup("#grammarGeneratorFuriganaView");
                Label heading = (Label) tabContent.lookup("#grammarGeneratorHeadingLabel");
                Button generateBtn = (Button) tabContent.lookup("#grammarGeneratorButton");
                CheckBox furiganaCheckBox = (CheckBox) tabContent.lookup("#grammarGeneratorFuriganaCheckBox");
                @SuppressWarnings("unchecked")
                ComboBox<ProficiencyLevel> vocabCombo =
                        (ComboBox<ProficiencyLevel>) tabContent.lookup("#grammarGeneratorVocabLevelComboBox");
                Label translationLabel = (Label) tabContent.lookup("#grammarGeneratorTranslationLabel");

                assertEquals(sentenceBeforeLocaleSwitch, joinFuriganaSurface(furiganaView));
                assertEquals("Luyện câu ví dụ ngẫu nhiên", heading.getText());
                assertEquals("Câu ngẫu nhiên", generateBtn.getText());
                assertEquals("Hiện Furigana", furiganaCheckBox.getText());
                assertEquals("Từ vựng: N4 trở xuống", vocabCombo.getButtonCell().getText());
                assertEquals(viTranslationBeforeSwitch, translationLabel.getText());

                scrollGeneratorSectionIntoView(tabContent);
                return null;
            });
            captureScreenshotIfRequested(sceneRef.get(), "phase22a_light_vi.png");
        }
    }

    @Test
    void shouldShowLocalizedUnavailableSuggestionHideOmittedTranslationAndScopeEnScale(
            @TempDir Path tempDir
    ) throws Exception {
        Path dbPath = tempDir.resolve("library-generator-stub-ui-test.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            CountDownLatch delayedEnteredLatch = new CountDownLatch(1);
            CountDownLatch delayedReleaseLatch = new CountDownLatch(1);
            CountDownLatch delayedFinishedLatch = new CountDownLatch(1);

            // Tạo dịch vụ giả lập có kiểm soát để xác minh trạng thái thiếu từ vựng, ẩn bản dịch trống, thang CEFR và hủy yêu cầu cũ
            SentenceGeneratorService controlledService = new SentenceGeneratorService(
                    new OfflineSentenceGeneratorDatasetLoader(
                            container.getOfflineDictionaryDatasetLoader(),
                            container.getOfflineCurriculumDatasetLoader(),
                            new Conjugator()
                    ),
                    container.getFuriganaSegmentBuilder()
            ) {
                @Override
                public boolean hasGeneratorSupport(String grammarPointId) {
                    if ("ja_n5_te_kudasai".equals(grammarPointId)) {
                        delayedEnteredLatch.countDown();
                        try {
                            delayedReleaseLatch.await(10, TimeUnit.SECONDS);
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                        }
                        return true;
                    }
                    return "ja_n5_tai_desu".equals(grammarPointId) || "en_a1_verb_to_be".equals(grammarPointId);
                }

                @Override
                public GeneratedSentenceView generateSentence(
                        String grammarPointId,
                        ProficiencyLevel maxVocabLevel,
                        Long seed
                ) {
                    if ("ja_n5_tai_desu".equals(grammarPointId)) {
                        if (maxVocabLevel == ProficiencyLevel.JLPT_N5) {
                            return new GeneratedSentenceView(
                                    new GenerationResult.Unavailable(
                                            GenerationResult.UnavailableReason.INSUFFICIENT_VOCABULARY,
                                            ProficiencyLevel.JLPT_N4
                                    ),
                                    List.of()
                            );
                        }
                        GeneratedSentence sentence = new GeneratedSentence(
                                "ja_n5_tai_desu",
                                "stub_no_translation",
                                List.of(
                                        new SentenceToken("本", "ほん", null),
                                        new SentenceToken("を", "を", null),
                                        new SentenceToken("読みたいです。", "よみたいです。", null)
                                ),
                                null,
                                null
                        );
                        List<FuriganaSegment> segments = List.of(
                                container.getFuriganaSegmentBuilder().buildSegment("本", "ほん"),
                                container.getFuriganaSegmentBuilder().buildSegment("を", "を"),
                                container.getFuriganaSegmentBuilder().buildSegment("読みたいです。", "よみたいです。")
                        );
                        return new GeneratedSentenceView(new GenerationResult.Success(sentence), segments);
                    }
                    if ("en_a1_verb_to_be".equals(grammarPointId)) {
                        GeneratedSentence sentence = new GeneratedSentence(
                                "en_a1_verb_to_be",
                                "stub_en_be",
                                List.of(
                                        new SentenceToken("She ", "She ", null),
                                        new SentenceToken("is ", "is ", null),
                                        new SentenceToken("a student.", "a student.", null)
                                ),
                                "Cô ấy là một học sinh.",
                                "She is a student."
                        );
                        return new GeneratedSentenceView(new GenerationResult.Success(sentence), List.of());
                    }
                    if ("ja_n5_te_kudasai".equals(grammarPointId)) {
                        try {
                            GeneratedSentence sentence = new GeneratedSentence(
                                    "ja_n5_te_kudasai",
                                    "stub_delayed",
                                    List.of(new SentenceToken("見てください。", "みてください。", null)),
                                    "Xin hãy xem.",
                                    "Please look."
                            );
                            return new GeneratedSentenceView(
                                    new GenerationResult.Success(sentence),
                                    List.of(container.getFuriganaSegmentBuilder().buildSegment("見てください。", "みてください。"))
                            );
                        } finally {
                            delayedFinishedLatch.countDown();
                        }
                    }
                    return new GeneratedSentenceView(
                            new GenerationResult.Unavailable(
                                    GenerationResult.UnavailableReason.UNSUPPORTED_GRAMMAR_POINT, null
                            ),
                            List.of()
                    );
                }
            };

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
                controller.setSentenceGeneratorService(controlledService);
                FXMLLoader loader = new FXMLLoader(
                        CurriculumLibraryController.class.getResource("/fxml/curriculum-library-view.fxml"));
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

            waitUntil(() -> runOnFxThread(() -> !controllerRef.get().getDisplayedGrammarPoints().isEmpty()), 10_000);

            // 1. Trạng thái INSUFFICIENT_VOCABULARY ở N5 hiển thị gợi ý nâng lên N4 song ngữ VI <-> EN
            runOnFxThread(() -> {
                controllerRef.get().selectGrammarPointById("ja_n5_tai_desu");
                return null;
            });
            waitUntil(() -> runOnFxThread(() -> {
                Node tabContent = grammarTabContent(rootRef.get());
                VBox generatorBox = (VBox) tabContent.lookup("#grammarGeneratorSectionBox");
                Label unavailableLabel = (Label) tabContent.lookup("#grammarGeneratorUnavailableLabel");
                return generatorBox.isVisible() && unavailableLabel.isVisible() && !unavailableLabel.getText().isBlank();
            }), 10_000);

            runOnFxThread(() -> {
                Node tabContent = grammarTabContent(rootRef.get());
                Label unavailableLabel = (Label) tabContent.lookup("#grammarGeneratorUnavailableLabel");
                VBox furiganaHost = (VBox) tabContent.lookup("#grammarGeneratorFuriganaHost");
                Label translationLabel = (Label) tabContent.lookup("#grammarGeneratorTranslationLabel");

                assertTrue(unavailableLabel.getText().contains("N5"), unavailableLabel.getText());
                assertTrue(unavailableLabel.getText().contains("N4"), unavailableLabel.getText());
                assertFalse(furiganaHost.isVisible());
                assertFalse(furiganaHost.isManaged());
                assertFalse(translationLabel.isVisible());
                assertFalse(translationLabel.isManaged());

                container.getLocalizationManager().setLanguage("en");
                assertTrue(unavailableLabel.getText().contains("N5"), unavailableLabel.getText());
                assertTrue(unavailableLabel.getText().contains("N4"), unavailableLabel.getText());
                assertTrue(unavailableLabel.getText().contains("Raise the vocabulary level"), unavailableLabel.getText());
                assertFalse(furiganaHost.isVisible());
                assertFalse(translationLabel.isVisible());

                container.getLocalizationManager().setLanguage("vi");
                return null;
            });

            // 2. Nâng giới hạn từ vựng lên N4 -> sinh câu thành công với bản dịch null phải ẩn sạch nhãn bản dịch (D8)
            runOnFxThread(() -> {
                Node tabContent = grammarTabContent(rootRef.get());
                @SuppressWarnings("unchecked")
                ComboBox<ProficiencyLevel> vocabCombo =
                        (ComboBox<ProficiencyLevel>) tabContent.lookup("#grammarGeneratorVocabLevelComboBox");
                vocabCombo.setValue(ProficiencyLevel.JLPT_N4);
                return null;
            });
            waitUntil(() -> runOnFxThread(() -> {
                Node tabContent = grammarTabContent(rootRef.get());
                VBox furiganaHost = (VBox) tabContent.lookup("#grammarGeneratorFuriganaHost");
                Label unavailableLabel = (Label) tabContent.lookup("#grammarGeneratorUnavailableLabel");
                return furiganaHost.isVisible() && !unavailableLabel.isVisible();
            }), 10_000);

            runOnFxThread(() -> {
                Node tabContent = grammarTabContent(rootRef.get());
                FuriganaView furiganaView = (FuriganaView) tabContent.lookup("#grammarGeneratorFuriganaView");
                Label translationLabel = (Label) tabContent.lookup("#grammarGeneratorTranslationLabel");
                assertEquals("本を読みたいです。", joinFuriganaSurface(furiganaView));
                assertFalse(translationLabel.isVisible());
                assertFalse(translationLabel.isManaged());
                assertEquals("", translationLabel.getText());
                return null;
            });

            // 3. Chuyển sang EN và chọn en_a1_verb_to_be -> thang CEFR thuần A1..C2, ẩn Furigana, hiển thị nhãn câu EN
            runOnFxThread(() -> {
                controllerRef.get().selectGrammarLanguage(TargetLanguage.EN);
                return null;
            });
            waitUntil(() -> runOnFxThread(() -> controllerRef.get().getDisplayedGrammarPoints().stream()
                    .anyMatch(p -> "en_a1_verb_to_be".equals(p.id()))), 10_000);

            runOnFxThread(() -> {
                controllerRef.get().selectGrammarPointById("en_a1_verb_to_be");
                return null;
            });
            waitUntil(() -> runOnFxThread(() -> {
                Node tabContent = grammarTabContent(rootRef.get());
                VBox generatorBox = (VBox) tabContent.lookup("#grammarGeneratorSectionBox");
                Label plainSentence = (Label) tabContent.lookup("#grammarGeneratorPlainSentenceLabel");
                return generatorBox.isVisible() && plainSentence.isVisible()
                        && "She is a student.".equals(plainSentence.getText());
            }), 10_000);

            runOnFxThread(() -> {
                Node tabContent = grammarTabContent(rootRef.get());
                @SuppressWarnings("unchecked")
                ComboBox<ProficiencyLevel> vocabCombo =
                        (ComboBox<ProficiencyLevel>) tabContent.lookup("#grammarGeneratorVocabLevelComboBox");
                CheckBox furiganaCheckBox = (CheckBox) tabContent.lookup("#grammarGeneratorFuriganaCheckBox");
                VBox furiganaHost = (VBox) tabContent.lookup("#grammarGeneratorFuriganaHost");
                Label plainSentence = (Label) tabContent.lookup("#grammarGeneratorPlainSentenceLabel");
                Label translationLabel = (Label) tabContent.lookup("#grammarGeneratorTranslationLabel");

                assertEquals(
                        List.of(
                                ProficiencyLevel.CEFR_A1,
                                ProficiencyLevel.CEFR_A2,
                                ProficiencyLevel.CEFR_B1,
                                ProficiencyLevel.CEFR_B2,
                                ProficiencyLevel.CEFR_C1,
                                ProficiencyLevel.CEFR_C2
                        ),
                        List.copyOf(vocabCombo.getItems())
                );
                assertFalse(furiganaCheckBox.isVisible());
                assertFalse(furiganaCheckBox.isManaged());
                assertFalse(furiganaHost.isVisible());
                assertFalse(furiganaHost.isManaged());
                assertEquals("She is a student.", plainSentence.getText());
                assertTrue(translationLabel.isVisible());
                assertEquals("Cô ấy là một học sinh.", translationLabel.getText());
                return null;
            });

            // 4. Hủy yêu cầu cũ khi chuyển nhanh từ điểm hỗ trợ phản hồi chậm sang điểm chưa hỗ trợ
            runOnFxThread(() -> {
                controllerRef.get().selectGrammarLanguage(TargetLanguage.JA);
                return null;
            });
            waitUntil(() -> runOnFxThread(() -> controllerRef.get().getDisplayedGrammarPoints().stream()
                    .anyMatch(p -> "ja_n5_te_kudasai".equals(p.id()))), 10_000);

            runOnFxThread(() -> {
                controllerRef.get().selectGrammarPointById("ja_n5_te_kudasai");
                return null;
            });
            assertTrue(delayedEnteredLatch.await(10, TimeUnit.SECONDS),
                    "Background generator worker did not enter delayed grammar check");

            runOnFxThread(() -> {
                controllerRef.get().selectGrammarPointById("ja_n5_wa_desu");
                return null;
            });
            delayedReleaseLatch.countDown();
            assertTrue(delayedFinishedLatch.await(10, TimeUnit.SECONDS),
                    "Delayed background generator task did not complete");

            waitUntil(() -> runOnFxThread(() -> {
                Node tabContent = grammarTabContent(rootRef.get());
                Button generateBtn = (Button) tabContent.lookup("#grammarGeneratorButton");
                return !generateBtn.isDisabled();
            }), 10_000);

            runOnFxThread(() -> {
                VBox generatorBox = (VBox) grammarTabContent(rootRef.get()).lookup("#grammarGeneratorSectionBox");
                assertFalse(generatorBox.isVisible(), "Stale generator response must not show box for unsupported point");
                assertFalse(generatorBox.isManaged(), "Stale generator response must keep box unmanaged");
                return null;
            });
        }
    }

    private static Node grammarTabContent(Parent root) {
        TabPane tabPane = (TabPane) root.lookup("#libraryTabPane");
        assertNotNull(tabPane);
        return tabPane.getTabs().get(0).getContent();
    }

    private static String joinFuriganaSurface(FuriganaView furiganaView) {
        StringBuilder sb = new StringBuilder();
        for (FuriganaSegment segment : furiganaView.getSegments()) {
            sb.append(segment.surface());
        }
        return sb.toString();
    }

    private static void scrollGeneratorSectionIntoView(Node tabContent) {
        ScrollPane scrollPane = (ScrollPane) tabContent.lookup("#grammarDetailScrollPane");
        VBox detailContent = (VBox) tabContent.lookup("#grammarDetailContentBox");
        VBox generatorSection = (VBox) tabContent.lookup("#grammarGeneratorSectionBox");
        if (scrollPane == null || detailContent == null || generatorSection == null) {
            return;
        }
        tabContent.applyCss();
        if (tabContent instanceof Parent parent) {
            parent.layout();
        }
        double contentHeight = detailContent.getBoundsInLocal().getHeight();
        double viewportHeight = scrollPane.getViewportBounds().getHeight();
        if (contentHeight > viewportHeight && viewportHeight > 0.0) {
            Bounds sectionBounds = generatorSection.getBoundsInParent();
            double targetY = Math.max(0.0, sectionBounds.getMinY() - 80.0);
            double maxScroll = contentHeight - viewportHeight;
            scrollPane.setVvalue(Math.min(1.0, Math.max(0.0, targetY / maxScroll)));
        } else {
            scrollPane.setVvalue(1.0);
        }
    }

    private static void captureScreenshotIfRequested(Scene scene, String fileName) throws Exception {
        String outputDir = System.getProperty("senkoje.libraryGeneratorScreenshotDir");
        if (outputDir == null || outputDir.isBlank()) {
            return;
        }
        Path dirPath = Path.of(outputDir);
        Files.createDirectories(dirPath);
        Path target = dirPath.resolve(fileName);

        runOnFxThread(() -> {
            // Tắt bộ đệm bitmap trên viewport ScrollPane (nếu có) để ảnh chụp phản ánh chính xác văn bản sau khi đổi ngôn ngữ trực tiếp
            for (Node viewport : scene.getRoot().lookupAll(".viewport")) {
                viewport.setCache(false);
            }
            scene.getRoot().applyCss();
            scene.getRoot().layout();
            WritableImage fxImage = scene.snapshot(null);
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
