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
import com.senkoje.domain.model.Card;
import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.DefinitionLanguage;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.infrastructure.config.AppDataPathResolver;
import com.senkoje.infrastructure.generator.OfflineSentenceGeneratorDatasetLoader;
import com.senkoje.infrastructure.nlp.FuriganaSegment;
import com.senkoje.infrastructure.nlp.JapaneseToken;
import com.senkoje.infrastructure.nlp.KanaConverter;
import com.senkoje.infrastructure.tts.TtsAvailability;
import com.senkoje.infrastructure.tts.TtsManager;
import com.senkoje.infrastructure.tts.TtsPlaybackRequest;
import com.senkoje.infrastructure.tts.TtsPlaybackResult;
import com.senkoje.infrastructure.tts.TtsService;
import com.senkoje.infrastructure.tts.TtsVoice;
import com.senkoje.presentation.component.FuriganaView;
import com.senkoje.presentation.component.TtsSpeedDropdownButton;
import com.senkoje.presentation.component.TtsSpeedSelector;
import com.senkoje.presentation.controller.CardEditorDialog;
import com.senkoje.presentation.controller.CurriculumLibraryController;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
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
        Platform.setImplicitExit(false);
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
                root.setStyle("-fx-background-color: -senko-bg-app;");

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

            // 1. Điểm ngữ pháp N5 mới được hỗ trợ (ja_n5_wa_desu) phải hiển thị khối sinh câu cùng Furigana và bản dịch
            runOnFxThread(() -> {
                controllerRef.get().selectGrammarPointById("ja_n5_wa_desu");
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
                VBox generatorBox = (VBox) tabContent.lookup("#grammarGeneratorSectionBox");
                FuriganaView furiganaView = (FuriganaView) tabContent.lookup("#grammarGeneratorFuriganaView");
                Label translationLabel = (Label) tabContent.lookup("#grammarGeneratorTranslationLabel");
                assertNotNull(generatorBox);
                assertTrue(generatorBox.isVisible());
                assertTrue(generatorBox.isManaged());
                assertTrue(joinFuriganaSurface(furiganaView).contains("です"));
                assertFalse(translationLabel.getText().isBlank());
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
                root.setStyle("-fx-background-color: -senko-bg-app;");

                Scene scene = new Scene(root, 1280, 720);
                container.getThemeManager().registerScene(scene);
                root.applyCss();
                root.layout();

                controllerRef.set(controller);
                rootRef.set(root);
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> !controllerRef.get().getDisplayedGrammarPoints().isEmpty()), 10_000);

            // 0. Điểm ngữ pháp chưa hỗ trợ trên dịch vụ có kiểm soát (ja_n5_wa_desu) phải ẩn sạch khối sinh câu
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

    @Test
    void shouldGateTtsStopOnRegenerateOrSwitchInspectTokensSavePhraseCardAndFilterJlptFurigana(
            @TempDir Path tempDir
    ) throws Exception {
        Path dbPath = tempDir.resolve("library-generator-phase22b-ui-test.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            // Tạo cả bộ thẻ JA và EN để xác minh bộ lọc bộ thẻ theo ngôn ngữ đích khi lưu câu
            Deck jaDeck = container.getDeckService().createDeck(
                    "JLPT N5 Sentences",
                    TargetLanguage.JA,
                    DefinitionLanguage.VI,
                    ProficiencyLevel.JLPT_N5,
                    "Deck for generated Japanese sentences"
            );
            container.getDeckService().createDeck(
                    "English A1 Deck",
                    TargetLanguage.EN,
                    DefinitionLanguage.VI,
                    ProficiencyLevel.CEFR_A1,
                    "Deck for English cards"
            );

            // Nhà cung cấp TTS giả lập cho phép kiểm soát trạng thái có/không giọng đọc và theo dõi speak/stop
            AtomicBoolean jaVoiceEnabled = new AtomicBoolean(false);
            AtomicBoolean speakingInFlight = new AtomicBoolean(false);
            AtomicBoolean failNextSpeak = new AtomicBoolean(false);
            AtomicInteger stopCalls = new AtomicInteger(0);
            AtomicReference<String> lastSpokenText = new AtomicReference<>();
            AtomicReference<CountDownLatch> speakEnteredLatchRef = new AtomicReference<>();
            AtomicReference<CountDownLatch> speakReleaseLatchRef = new AtomicReference<>();

            TtsService controlledTtsProvider = new TtsService() {
                @Override
                public String getProviderId() {
                    return "system";
                }

                @Override
                public TtsAvailability checkAvailability() {
                    return new TtsAvailability(true, "system", "tts.status.ready", "");
                }

                @Override
                public List<TtsVoice> listVoices(TargetLanguage language) {
                    if (language == TargetLanguage.JA && jaVoiceEnabled.get()) {
                        return List.of(new TtsVoice("ja-test-voice", "Test Japanese Voice", TargetLanguage.JA));
                    }
                    return List.of();
                }

                @Override
                public TtsPlaybackResult speak(TtsPlaybackRequest request) {
                    lastSpokenText.set(request.text());
                    speakingInFlight.set(true);
                    try {
                        CountDownLatch entered = speakEnteredLatchRef.get();
                        if (entered != null) {
                            entered.countDown();
                        }
                        CountDownLatch release = speakReleaseLatchRef.get();
                        if (release != null) {
                            try {
                                release.await(10, TimeUnit.SECONDS);
                            } catch (InterruptedException interrupted) {
                                Thread.currentThread().interrupt();
                            }
                        }
                    } finally {
                        speakingInFlight.set(false);
                    }
                    if (failNextSpeak.getAndSet(false)) {
                        return new TtsPlaybackResult(false, "system", "tts.status.failed", "stub failure");
                    }
                    return new TtsPlaybackResult(true, "system", "tts.status.ready", "");
                }

                @Override
                public void stop() {
                    stopCalls.incrementAndGet();
                    // Chỉ nhả chốt chờ khi speak() đang thực sự chạy (không nhả do stop() dọn trước khi phát)
                    if (speakingInFlight.get()) {
                        CountDownLatch release = speakReleaseLatchRef.get();
                        if (release != null) {
                            release.countDown();
                        }
                    }
                }
            };

            TtsManager controlledTtsManager = new TtsManager(
                    container.getAppSettingsService(),
                    controlledTtsProvider,
                    controlledTtsProvider,
                    controlledTtsProvider
            );

            AtomicInteger generationCounter = new AtomicInteger(0);
            SentenceGeneratorService controlledGenerator = new SentenceGeneratorService(
                    new OfflineSentenceGeneratorDatasetLoader(
                            container.getOfflineDictionaryDatasetLoader(),
                            container.getOfflineCurriculumDatasetLoader(),
                            new Conjugator()
                    ),
                    container.getFuriganaSegmentBuilder()
            ) {
                @Override
                public boolean hasGeneratorSupport(String grammarPointId) {
                    return "ja_n5_tai_desu".equals(grammarPointId) || "ja_n5_te_kudasai".equals(grammarPointId);
                }

                @Override
                public GeneratedSentenceView generateSentence(
                        String grammarPointId,
                        ProficiencyLevel maxVocabLevel,
                        Long seed
                ) {
                    if ("ja_n5_tai_desu".equals(grammarPointId)) {
                        int call = generationCounter.incrementAndGet();
                        List<SentenceToken> tokens;
                        String vi;
                        String en;
                        if (call == 1) {
                            // Gồm: từ có entryKey (私 N4), từ Kanji N5 (本), và từ nội tuyến chia thể (勉強したい N4)
                            tokens = List.of(
                                    new SentenceToken("私", "わたし", "ja:jm:1311110", "私", "わたし",
                                            "pronoun", ProficiencyLevel.JLPT_N5, "tôi", "I", false),
                                    new SentenceToken("は", "は", null, "は", "は",
                                            null, null, null, null, true),
                                    new SentenceToken("本", "ほん", null, "本", "ほん",
                                            "noun", ProficiencyLevel.JLPT_N5, "sách", "book", false),
                                    new SentenceToken("を", "を", null, "を", "を",
                                            null, null, null, null, true),
                                    new SentenceToken("勉強したい", "べんきょうしたい", null, "勉強する", "べんきょうする",
                                            "verb", ProficiencyLevel.JLPT_N5, "học tập", "study", false),
                                    new SentenceToken("です。", "です。", null, "です。", "です。",
                                            null, null, null, null, true)
                            );
                            vi = "Tôi muốn học sách.";
                            en = "I want to study books.";
                        } else {
                            tokens = List.of(
                                    new SentenceToken("水", "みず", null, "水", "みず",
                                            "noun", ProficiencyLevel.JLPT_N5, "nước", "water", false),
                                    new SentenceToken("を", "を", null, "を", "を",
                                            null, null, null, null, true),
                                    new SentenceToken("飲みたい", "のみたい", null, "飲む", "のむ",
                                            "verb", ProficiencyLevel.JLPT_N5, "uống", "drink", false),
                                    new SentenceToken("です。", "です。", null, "です。", "です。",
                                            null, null, null, null, true)
                            );
                            vi = "Tôi muốn uống nước.";
                            en = "I want to drink water.";
                        }
                        GeneratedSentence sentence = new GeneratedSentence(
                                "ja_n5_tai_desu", "stub_22b_" + call, tokens, vi, en);
                        return new GeneratedSentenceView(
                                new GenerationResult.Success(sentence),
                                buildSyntheticSegments(container, tokens)
                        );
                    }
                    if ("ja_n5_te_kudasai".equals(grammarPointId)) {
                        List<SentenceToken> tokens = List.of(
                                new SentenceToken("本", "ほん", null, "本", "ほん",
                                        "noun", ProficiencyLevel.JLPT_N5, "sách", "book", false),
                                new SentenceToken("を", "を", null, "を", "を",
                                        null, null, null, null, true),
                                new SentenceToken("読んで", "よんで", null, "読む", "よむ",
                                        "verb", ProficiencyLevel.JLPT_N5, "đọc", "read", false),
                                new SentenceToken("ください。", "ください。", null, "ください。", "ください。",
                                        null, null, null, null, true)
                        );
                        GeneratedSentence sentence = new GeneratedSentence(
                                "ja_n5_te_kudasai", "stub_22b_te", tokens, "Xin hãy đọc sách.", "Please read the book.");
                        return new GeneratedSentenceView(
                                new GenerationResult.Success(sentence),
                                buildSyntheticSegments(container, tokens)
                        );
                    }
                    return new GeneratedSentenceView(
                            new GenerationResult.Unavailable(
                                    GenerationResult.UnavailableReason.UNSUPPORTED_GRAMMAR_POINT, null),
                            List.of()
                    );
                }
            };

            AtomicReference<CurriculumLibraryController> controllerRef = new AtomicReference<>();
            AtomicReference<Parent> rootRef = new AtomicReference<>();
            AtomicReference<Scene> sceneRef = new AtomicReference<>();

            runOnFxThread(() -> {
                CurriculumLibraryController controller = new CurriculumLibraryController(
                        container.getCurriculumLibraryService(),
                        container.getKanjiLookupService(),
                        container.getDeckService(),
                        container.getCardService(),
                        controlledTtsManager,
                        container.getLocalizationManager(),
                        container.getThemeManager(),
                        container.getBackgroundTaskExecutor(),
                        deckId -> { }
                );
                controller.setDictionaryLookupService(container.getDictionaryLookupService());
                controller.setSentenceGeneratorService(controlledGenerator);

                FXMLLoader loader = new FXMLLoader(
                        CurriculumLibraryController.class.getResource("/fxml/curriculum-library-view.fxml"));
                loader.setControllerFactory(type -> controller);
                Parent root = loader.load();
                root.setStyle("-fx-background-color: -senko-bg-app;");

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

            // 1. Khi chưa có giọng đọc JA: vô hiệu hóa cả nút Nghe lẫn nút tốc độ và hiện lý do bản địa hóa VI/EN
            runOnFxThread(() -> {
                controllerRef.get().selectGrammarPointById("ja_n5_tai_desu");
                return null;
            });
            waitUntil(() -> runOnFxThread(() -> {
                Node tabContent = grammarTabContent(rootRef.get());
                Label ttsNote = (Label) tabContent.lookup("#grammarGeneratorTtsUnavailableLabel");
                FuriganaView fv = (FuriganaView) tabContent.lookup("#grammarGeneratorFuriganaView");
                return fv != null && !fv.getSegments().isEmpty()
                        && ttsNote != null && ttsNote.isVisible() && !ttsNote.getText().isBlank();
            }), 10_000);

            runOnFxThread(() -> {
                Node tabContent = grammarTabContent(rootRef.get());
                Button speakBtn = (Button) tabContent.lookup("#grammarGeneratorSpeakButton");
                TtsSpeedDropdownButton speedBtn =
                        (TtsSpeedDropdownButton) tabContent.lookup("#grammarGeneratorTtsSpeedButton");
                Label ttsNote = (Label) tabContent.lookup("#grammarGeneratorTtsUnavailableLabel");

                assertTrue(speakBtn.isDisabled());
                assertTrue(speedBtn.isDisabled());
                assertTrue(ttsNote.isVisible());
                assertTrue(ttsNote.getText().contains("TTS"), ttsNote.getText());

                container.getLocalizationManager().setLanguage("en");
                assertTrue(ttsNote.getText().contains("No offline"), ttsNote.getText());
                container.getLocalizationManager().setLanguage("vi");
                return null;
            });

            // 2. Bật giọng đọc JA và gọi refresh(): mở khóa nút Nghe + nút tốc độ, ẩn thông báo thiếu giọng
            jaVoiceEnabled.set(true);
            runOnFxThread(() -> {
                controllerRef.get().refresh();
                return null;
            });
            waitUntil(() -> runOnFxThread(() -> {
                Node tabContent = grammarTabContent(rootRef.get());
                Button speakBtn = (Button) tabContent.lookup("#grammarGeneratorSpeakButton");
                TtsSpeedDropdownButton speedBtn =
                        (TtsSpeedDropdownButton) tabContent.lookup("#grammarGeneratorTtsSpeedButton");
                Label ttsNote = (Label) tabContent.lookup("#grammarGeneratorTtsUnavailableLabel");
                return !speakBtn.isDisabled() && !speedBtn.isDisabled() && !ttsNote.isVisible();
            }), 10_000);

            // Đảm bảo câu đầu tiên (私は本を勉強したいです。) đang hiển thị ổn định trước khi kiểm tra lọc và tra cứu
            waitUntil(() -> runOnFxThread(() -> {
                FuriganaView fv = (FuriganaView) grammarTabContent(rootRef.get())
                        .lookup("#grammarGeneratorFuriganaView");
                return "私は本を勉強したいです。".equals(joinFuriganaSurface(fv));
            }), 10_000);

            // 3. Bộ lọc Furigana theo JLPT: chọn N5 ẩn ほん (本 là N5) nhưng giữ nguyên わたし (私 N4) và べんきょう (勉強 N4)
            runOnFxThread(() -> {
                Node tabContent = grammarTabContent(rootRef.get());
                Button speakBtn = (Button) tabContent.lookup("#grammarGeneratorSpeakButton");
                TtsSpeedDropdownButton speedBtn =
                        (TtsSpeedDropdownButton) tabContent.lookup("#grammarGeneratorTtsSpeedButton");
                javafx.scene.layout.HBox splitGroup =
                        (javafx.scene.layout.HBox) tabContent.lookup("#grammarGeneratorTtsGroup");
                splitGroup.applyCss();
                speedBtn.applyCss();
                assertEquals(-1.0, splitGroup.getSpacing(), 0.001,
                        "Grammar generator split TTS group must use CSS -fx-spacing: -1");
                assertNotNull(speedBtn.getBorder());
                assertFalse(speedBtn.getBorder().getStrokes().isEmpty());
                assertEquals(1.0, speedBtn.getBorder().getStrokes().getFirst().getWidths().getLeft(), 0.001,
                        "Grammar generator regular speed dropdown must preserve 1px left border");

                javafx.stage.Stage probeStage = new javafx.stage.Stage();
                probeStage.setOpacity(0.0);
                probeStage.setX(-10_000);
                probeStage.setY(-10_000);
                probeStage.setScene(sceneRef.get());
                try {
                    probeStage.show();
                    speedBtn.getSpeedMenu().show(speedBtn, javafx.geometry.Side.BOTTOM, 0, 4);
                    assertTrue(speedBtn.getSpeedMenu().isShowing());
                    assertTrue(speedBtn.getStyleClass().contains("tts-speed-dropdown-btn-open"));
                    assertTrue(speedBtn.getViewOrder() < speakBtn.getViewOrder(),
                            "Opening speed dropdown must elevate speedBtn above speakBtn via viewOrder");
                    assertEquals(speakBtn, splitGroup.getChildren().get(0));
                    assertEquals(speedBtn, splitGroup.getChildren().get(1));
                } finally {
                    speedBtn.getSpeedMenu().hide();
                    probeStage.hide();
                    probeStage.setScene(null);
                }
                assertFalse(speedBtn.getStyleClass().contains("tts-speed-dropdown-btn-open"));

                FuriganaView fv = (FuriganaView) tabContent.lookup("#grammarGeneratorFuriganaView");
                Set<String> allRubies = collectVisibleRubyTexts(fv);
                assertTrue(allRubies.contains("ほん"), "Expected ほん before filter: " + allRubies);
                assertTrue(allRubies.contains("わたし"), "Expected わたし before filter: " + allRubies);
                assertTrue(allRubies.contains("べんきょう"), "Expected べんきょう before filter: " + allRubies);

                @SuppressWarnings("unchecked")
                ComboBox<String> filterCombo =
                        (ComboBox<String>) tabContent.lookup("#grammarGeneratorFuriganaFilterComboBox");
                filterCombo.setValue("N5");
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> {
                FuriganaView fv = (FuriganaView) grammarTabContent(rootRef.get())
                        .lookup("#grammarGeneratorFuriganaView");
                Set<String> rubies = collectVisibleRubyTexts(fv);
                return !rubies.contains("ほん") && rubies.contains("わたし") && rubies.contains("べんきょう");
            }), 10_000);

            // Chọn lại NONE phải khôi phục đủ nhãn Furigana mà không sinh câu mới
            runOnFxThread(() -> {
                Node tabContent = grammarTabContent(rootRef.get());
                @SuppressWarnings("unchecked")
                ComboBox<String> filterCombo =
                        (ComboBox<String>) tabContent.lookup("#grammarGeneratorFuriganaFilterComboBox");
                filterCombo.setValue(CurriculumLibraryController.FURIGANA_HIDE_NONE);

                FuriganaView fv = (FuriganaView) tabContent.lookup("#grammarGeneratorFuriganaView");
                assertEquals("私は本を勉強したいです。", joinFuriganaSurface(fv));
                Set<String> restoredRubies = collectVisibleRubyTexts(fv);
                assertTrue(restoredRubies.contains("ほん"), "Expected ほん restored: " + restoredRubies);
                assertTrue(restoredRubies.contains("わたし"));
                assertTrue(restoredRubies.contains("べんきょう"));
                assertEquals(1, generationCounter.get(), "Furigana filter must never regenerate the sentence");
                return null;
            });

            // 4. Lưu câu ví dụ vào bộ thẻ dạng PHRASE: lọc đúng bộ thẻ JA, kiểm tra prefill, lưu SQLite và xác nhận VI/EN
            AtomicReference<List<Deck>> capturedDecks = new AtomicReference<>();
            AtomicReference<CardEditorDialog.CardPrefillData> capturedPrefill = new AtomicReference<>();
            runOnFxThread(() -> {
                controllerRef.get().setSaveGeneratedSentenceDialogHandler((decks, prefill) -> {
                    capturedDecks.set(List.copyOf(decks));
                    capturedPrefill.set(prefill);
                    return Optional.of(new CardEditorDialog.CardFormData(
                            jaDeck.id(),
                            prefill.cardType(),
                            prefill.term(),
                            prefill.reading(),
                            prefill.meaning(),
                            prefill.partOfSpeech(),
                            ProficiencyLevel.of(prefill.level()),
                            null,
                            prefill.furigana(),
                            List.of(),
                            prefill.examples()
                    ));
                });
                Button saveBtn = (Button) grammarTabContent(rootRef.get()).lookup("#grammarGeneratorSaveCardButton");
                saveBtn.fire();
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> {
                Label feedback = (Label) grammarTabContent(rootRef.get()).lookup("#grammarGeneratorFeedbackLabel");
                return feedback != null && feedback.isVisible() && feedback.getText().contains("JLPT N5 Sentences");
            }), 10_000);

            assertEquals(1, capturedDecks.get().size(), "Only JA decks should be passed to Save to Deck dialog");
            assertEquals(jaDeck.id(), capturedDecks.get().getFirst().id());
            CardEditorDialog.CardPrefillData prefill = capturedPrefill.get();
            assertEquals(TargetLanguage.JA, prefill.preferredLanguage());
            assertEquals(CardType.PHRASE, prefill.cardType());
            assertEquals("私は本を勉強したいです。", prefill.term());
            assertEquals("わたしはほんをべんきょうしたいです。", prefill.reading());
            assertEquals("Tôi muốn học sách.", prefill.meaning());
            assertTrue(prefill.furigana().contains("私[わたし]"), prefill.furigana());
            assertTrue(prefill.furigana().contains("本[ほん]"), prefill.furigana());
            assertTrue(prefill.furigana().contains("勉強[べんきょう]"), prefill.furigana());
            assertEquals("N5", prefill.level());

            List<Card> savedCards = container.getCardService().listCardsByDeck(jaDeck.id());
            assertEquals(1, savedCards.size());
            assertEquals(CardType.PHRASE, savedCards.getFirst().cardType());
            assertEquals("私は本を勉強したいです。", savedCards.getFirst().term());

            // 5. Nhấp chọn token gắn từ điển (私, entryKey = ja:jm:1311110) -> tra từ điển và hiện chip Kanji 私
            runOnFxThread(() -> {
                FuriganaView fv = (FuriganaView) grammarTabContent(rootRef.get())
                        .lookup("#grammarGeneratorFuriganaView");
                fv.selectSegment(0);
                return null;
            });
            waitUntil(() -> runOnFxThread(() -> {
                Node tabContent = grammarTabContent(rootRef.get());
                VBox inspectorBox = (VBox) tabContent.lookup("#grammarGeneratorInspectorBox");
                Label termLabel = (Label) tabContent.lookup("#grammarGeneratorInspectorTermLabel");
                return inspectorBox != null && inspectorBox.isVisible() && "私".equals(termLabel.getText());
            }), 10_000);

            runOnFxThread(() -> {
                Node tabContent = grammarTabContent(rootRef.get());
                Label readingLabel = (Label) tabContent.lookup("#grammarGeneratorInspectorReadingLabel");
                Label meaningLabel = (Label) tabContent.lookup("#grammarGeneratorInspectorMeaningLabel");
                FlowPane kanjiPane = (FlowPane) tabContent.lookup("#grammarGeneratorInspectorKanjiPane");

                assertEquals("わたし", readingLabel.getText());
                assertFalse(meaningLabel.getText().isBlank());
                List<String> chips = collectKanjiChipTexts(kanjiPane);
                assertEquals(List.of("私"), chips);
                return null;
            });

            // 6. Nhấp chọn token nội tuyến đã chia thể (勉強したい, entryKey == null) -> dự phòng sạch kèm chip 勉, 強 và đổi VI <-> EN trực tiếp
            runOnFxThread(() -> {
                FuriganaView fv = (FuriganaView) grammarTabContent(rootRef.get())
                        .lookup("#grammarGeneratorFuriganaView");
                fv.selectSegment(4);

                Node tabContent = grammarTabContent(rootRef.get());
                VBox inspectorBox = (VBox) tabContent.lookup("#grammarGeneratorInspectorBox");
                Label termLabel = (Label) tabContent.lookup("#grammarGeneratorInspectorTermLabel");
                Label readingLabel = (Label) tabContent.lookup("#grammarGeneratorInspectorReadingLabel");
                Label formNoteLabel = (Label) tabContent.lookup("#grammarGeneratorInspectorFormNoteLabel");
                Label meaningLabel = (Label) tabContent.lookup("#grammarGeneratorInspectorMeaningLabel");
                FlowPane badgesPane = (FlowPane) tabContent.lookup("#grammarGeneratorInspectorBadgesPane");
                FlowPane kanjiPane = (FlowPane) tabContent.lookup("#grammarGeneratorInspectorKanjiPane");

                assertTrue(inspectorBox.isVisible());
                assertEquals("勉強したい", termLabel.getText());
                assertEquals("べんきょうしたい", readingLabel.getText());
                assertTrue(formNoteLabel.isVisible());
                assertTrue(formNoteLabel.getText().contains("勉強する"), formNoteLabel.getText());
                assertEquals("học tập", meaningLabel.getText());
                String badgesVi = collectBadgeTexts(badgesPane);
                assertTrue(badgesVi.contains("Động từ"), badgesVi);
                assertTrue(badgesVi.contains("N5"), badgesVi);
                assertTrue(badgesVi.contains("Kho sinh câu"), badgesVi);
                assertEquals(List.of("勉", "強"), collectKanjiChipTexts(kanjiPane));

                scrollGeneratorWithInspectorIntoView(tabContent);
                return null;
            });
            capturePhase22bScreenshotIfRequested(sceneRef.get(), "phase22b_dark_vi.png");

            // Đổi ngôn ngữ trực tiếp vi -> en: khung tra cứu + thông báo lưu câu + bộ lọc đều cập nhật tức thì
            runOnFxThread(() -> {
                container.getLocalizationManager().setLanguage("en");
                Node tabContent = grammarTabContent(rootRef.get());
                Label meaningLabel = (Label) tabContent.lookup("#grammarGeneratorInspectorMeaningLabel");
                Label formNoteLabel = (Label) tabContent.lookup("#grammarGeneratorInspectorFormNoteLabel");
                FlowPane badgesPane = (FlowPane) tabContent.lookup("#grammarGeneratorInspectorBadgesPane");
                Label feedback = (Label) tabContent.lookup("#grammarGeneratorFeedbackLabel");

                assertEquals("study", meaningLabel.getText());
                assertTrue(formNoteLabel.getText().contains("dictionary form: 勉強する"), formNoteLabel.getText());
                String badgesEn = collectBadgeTexts(badgesPane);
                assertTrue(badgesEn.contains("Verb"), badgesEn);
                assertTrue(badgesEn.contains("Generator lexicon"), badgesEn);
                assertTrue(feedback.getText().contains("Saved example sentence to deck"), feedback.getText());

                scrollGeneratorWithInspectorIntoView(tabContent);
                return null;
            });
            capturePhase22bScreenshotIfRequested(sceneRef.get(), "phase22b_dark_en.png");

            // Chuyển sang chủ đề Sáng cho ảnh chụp kiểm định light_en và light_vi
            runOnFxThread(() -> {
                container.getThemeManager().setTheme("light");
                scrollGeneratorWithInspectorIntoView(grammarTabContent(rootRef.get()));
                return null;
            });
            capturePhase22bScreenshotIfRequested(sceneRef.get(), "phase22b_light_en.png");

            runOnFxThread(() -> {
                container.getLocalizationManager().setLanguage("vi");
                scrollGeneratorWithInspectorIntoView(grammarTabContent(rootRef.get()));
                return null;
            });
            capturePhase22bScreenshotIfRequested(sceneRef.get(), "phase22b_light_vi.png");

            // Nút đóng ẩn khung tra cứu
            runOnFxThread(() -> {
                Node tabContent = grammarTabContent(rootRef.get());
                Button closeBtn = (Button) tabContent.lookup("#grammarGeneratorInspectorCloseButton");
                VBox inspectorBox = (VBox) tabContent.lookup("#grammarGeneratorInspectorBox");
                closeBtn.fire();
                assertFalse(inspectorBox.isVisible());
                assertFalse(inspectorBox.isManaged());

                // Mở lại khung tra cứu để kiểm tra tự đóng khi nhấn Câu ngẫu nhiên
                FuriganaView fv = (FuriganaView) tabContent.lookup("#grammarGeneratorFuriganaView");
                fv.selectSegment(4);
                assertTrue(inspectorBox.isVisible());
                return null;
            });

            // 7. Phát âm TTS câu vừa sinh và xác minh stop() được gọi khi nhấn Câu ngẫu nhiên trong lúc đang phát
            CountDownLatch firstSpeakEntered = new CountDownLatch(1);
            CountDownLatch firstSpeakRelease = new CountDownLatch(1);
            speakEnteredLatchRef.set(firstSpeakEntered);
            speakReleaseLatchRef.set(firstSpeakRelease);

            runOnFxThread(() -> {
                Button speakBtn = (Button) grammarTabContent(rootRef.get()).lookup("#grammarGeneratorSpeakButton");
                speakBtn.fire();
                return null;
            });
            assertTrue(firstSpeakEntered.await(10, TimeUnit.SECONDS), "TTS speak was not invoked");
            assertEquals("私は本を勉強したいです。", lastSpokenText.get());

            int stopsBeforeRegen = stopCalls.get();
            runOnFxThread(() -> {
                Button generateBtn = (Button) grammarTabContent(rootRef.get()).lookup("#grammarGeneratorButton");
                generateBtn.fire();
                return null;
            });

            waitUntil(() -> stopCalls.get() > stopsBeforeRegen, 10_000);
            waitUntil(() -> runOnFxThread(() -> {
                Node tabContent = grammarTabContent(rootRef.get());
                FuriganaView fv = (FuriganaView) tabContent.lookup("#grammarGeneratorFuriganaView");
                VBox inspectorBox = (VBox) tabContent.lookup("#grammarGeneratorInspectorBox");
                return "水を飲みたいです。".equals(joinFuriganaSurface(fv)) && !inspectorBox.isVisible();
            }), 10_000);

            // 8. Phát âm câu mới và xác minh stop() được gọi khi chuyển sang điểm ngữ pháp khác
            CountDownLatch secondSpeakEntered = new CountDownLatch(1);
            CountDownLatch secondSpeakRelease = new CountDownLatch(1);
            speakEnteredLatchRef.set(secondSpeakEntered);
            speakReleaseLatchRef.set(secondSpeakRelease);

            runOnFxThread(() -> {
                Button speakBtn = (Button) grammarTabContent(rootRef.get()).lookup("#grammarGeneratorSpeakButton");
                speakBtn.fire();
                return null;
            });
            assertTrue(secondSpeakEntered.await(10, TimeUnit.SECONDS), "Second TTS speak was not invoked");
            assertEquals("水を飲みたいです。", lastSpokenText.get());

            int stopsBeforeSwitch = stopCalls.get();
            runOnFxThread(() -> {
                controllerRef.get().selectGrammarPointById("ja_n5_te_kudasai");
                return null;
            });
            waitUntil(() -> stopCalls.get() > stopsBeforeSwitch, 10_000);
            waitUntil(() -> runOnFxThread(() -> {
                FuriganaView fv = (FuriganaView) grammarTabContent(rootRef.get())
                        .lookup("#grammarGeneratorFuriganaView");
                return "本を読んでください。".equals(joinFuriganaSurface(fv));
            }), 10_000);

            // 9. Khi phát âm TTS thất bại -> hiển thị thông báo bản địa hóa (không lộ khóa thô) và cập nhật trực tiếp VI <-> EN
            speakEnteredLatchRef.set(null);
            speakReleaseLatchRef.set(null);
            failNextSpeak.set(true);
            runOnFxThread(() -> {
                Button speakBtn = (Button) grammarTabContent(rootRef.get()).lookup("#grammarGeneratorSpeakButton");
                speakBtn.fire();
                return null;
            });
            waitUntil(() -> runOnFxThread(() -> {
                Label feedback = (Label) grammarTabContent(rootRef.get()).lookup("#grammarGeneratorFeedbackLabel");
                return feedback != null && feedback.isVisible() && !feedback.getText().isBlank();
            }), 10_000);

            runOnFxThread(() -> {
                Node tabContent = grammarTabContent(rootRef.get());
                Label feedback = (Label) tabContent.lookup("#grammarGeneratorFeedbackLabel");
                Label actionStatus = (Label) tabContent.lookup("#grammarActionStatusLabel");

                assertEquals("Phát âm TTS ngoại tuyến thất bại.", feedback.getText());
                assertEquals("Phát âm TTS ngoại tuyến thất bại.", actionStatus.getText());
                assertFalse(feedback.getText().contains("tts.status."));

                container.getLocalizationManager().setLanguage("en");
                assertEquals("Offline TTS playback failed.", feedback.getText());
                assertEquals("Offline TTS playback failed.", actionStatus.getText());
                assertFalse(feedback.getText().contains("tts.status."));

                container.getLocalizationManager().setLanguage("vi");
                assertEquals("Phát âm TTS ngoại tuyến thất bại.", feedback.getText());
                return null;
            });
        }
    }

    @Test
    void shouldDisplayBundledEnglishGeneratorWithCefrScaleHiddenFuriganaAndLiveLocalization(
            @TempDir Path tempDir
    ) throws Exception {
        Path dbPath = tempDir.resolve("library-en-generator-ui-test.db");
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
                root.setStyle("-fx-background-color: -senko-bg-app;");

                Scene scene = new Scene(root, 1280, 720);
                container.getThemeManager().registerScene(scene);
                root.applyCss();
                root.layout();

                controllerRef.set(controller);
                rootRef.set(root);
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> !controllerRef.get().getDisplayedGrammarPoints().isEmpty()), 10_000);

            // 1. Chuyển sang ngôn ngữ đích EN và chọn điểm ngữ pháp thực tế en_a1_present_simple
            runOnFxThread(() -> {
                controllerRef.get().selectGrammarLanguage(TargetLanguage.EN);
                return null;
            });
            waitUntil(() -> runOnFxThread(() -> controllerRef.get().getDisplayedGrammarPoints().stream()
                    .anyMatch(p -> "en_a1_present_simple".equals(p.id()))), 10_000);

            runOnFxThread(() -> {
                controllerRef.get().selectGrammarPointById("en_a1_present_simple");
                return null;
            });
            waitUntil(() -> runOnFxThread(() -> {
                Node tabContent = grammarTabContent(rootRef.get());
                VBox generatorBox = (VBox) tabContent.lookup("#grammarGeneratorSectionBox");
                Label plainSentence = (Label) tabContent.lookup("#grammarGeneratorPlainSentenceLabel");
                Button generateBtn = (Button) tabContent.lookup("#grammarGeneratorButton");
                return generatorBox != null && generatorBox.isVisible() && generatorBox.isManaged()
                        && plainSentence != null && plainSentence.isVisible() && !plainSentence.getText().isBlank()
                        && generateBtn != null && !generateBtn.isDisabled();
            }), 15_000);

            String presentSimpleSurface = runOnFxThread(() -> {
                Node tabContent = grammarTabContent(rootRef.get());
                @SuppressWarnings("unchecked")
                ComboBox<ProficiencyLevel> vocabCombo =
                        (ComboBox<ProficiencyLevel>) tabContent.lookup("#grammarGeneratorVocabLevelComboBox");
                CheckBox furiganaCheckBox = (CheckBox) tabContent.lookup("#grammarGeneratorFuriganaCheckBox");
                @SuppressWarnings("unchecked")
                ComboBox<String> furiganaFilterCombo =
                        (ComboBox<String>) tabContent.lookup("#grammarGeneratorFuriganaFilterComboBox");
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
                assertEquals(ProficiencyLevel.CEFR_A1, vocabCombo.getValue());
                assertFalse(furiganaCheckBox.isVisible());
                assertFalse(furiganaCheckBox.isManaged());
                assertFalse(furiganaFilterCombo.isVisible());
                assertFalse(furiganaFilterCombo.isManaged());
                assertFalse(furiganaHost.isVisible());
                assertFalse(furiganaHost.isManaged());
                assertTrue(plainSentence.isVisible());
                assertFalse(plainSentence.getText().isBlank());
                assertTrue(translationLabel.isVisible());
                assertFalse(translationLabel.getText().isBlank());
                return plainSentence.getText();
            });

            String viTranslation = runOnFxThread(() ->
                    ((Label) grammarTabContent(rootRef.get()).lookup("#grammarGeneratorTranslationLabel")).getText()
            );

            // 2. Đổi ngôn ngữ giao diện trực tiếp vi <-> en phải cập nhật bản dịch mà không sinh lại câu
            runOnFxThread(() -> {
                container.getLocalizationManager().setLanguage("en");
                Node tabContent = grammarTabContent(rootRef.get());
                Label plainSentence = (Label) tabContent.lookup("#grammarGeneratorPlainSentenceLabel");
                Label translationLabel = (Label) tabContent.lookup("#grammarGeneratorTranslationLabel");
                assertEquals(presentSimpleSurface, plainSentence.getText());
                assertNotEquals(viTranslation, translationLabel.getText());
                assertFalse(translationLabel.getText().isBlank());

                container.getLocalizationManager().setLanguage("vi");
                assertEquals(presentSimpleSurface, plainSentence.getText());
                assertEquals(viTranslation, translationLabel.getText());
                return null;
            });

            // 3. Chuyển sang en_a1_verb_to_be cũng sinh câu thực tế sạch từ bộ dữ liệu tiếng Anh tích hợp
            runOnFxThread(() -> {
                controllerRef.get().selectGrammarPointById("en_a1_verb_to_be");
                return null;
            });
            waitUntil(() -> runOnFxThread(() -> {
                Node tabContent = grammarTabContent(rootRef.get());
                Label plainSentence = (Label) tabContent.lookup("#grammarGeneratorPlainSentenceLabel");
                Button generateBtn = (Button) tabContent.lookup("#grammarGeneratorButton");
                return plainSentence != null && plainSentence.isVisible()
                        && !plainSentence.getText().isBlank()
                        && !presentSimpleSurface.equals(plainSentence.getText())
                        && generateBtn != null && !generateBtn.isDisabled();
            }), 15_000);

            runOnFxThread(() -> {
                Node tabContent = grammarTabContent(rootRef.get());
                Label plainSentence = (Label) tabContent.lookup("#grammarGeneratorPlainSentenceLabel");
                Label translationLabel = (Label) tabContent.lookup("#grammarGeneratorTranslationLabel");
                assertTrue(Character.isUpperCase(plainSentence.getText().codePointAt(0)));
                assertFalse(translationLabel.getText().isBlank());
                return null;
            });
        }
    }

    private static List<FuriganaSegment> buildSyntheticSegments(
            ApplicationContainer container,
            List<SentenceToken> tokens
    ) {
        List<FuriganaSegment> segments = new ArrayList<>(tokens.size());
        int offset = 0;
        for (SentenceToken token : tokens) {
            int endOffset = offset + token.surface().length();
            if (token.isInspectable()) {
                String readingHira = KanaConverter.katakanaToHiragana(token.reading());
                JapaneseToken synthetic = new JapaneseToken(
                        token.surface(),
                        token.baseForm(),
                        KanaConverter.hiraganaToKatakana(readingHira),
                        readingHira,
                        token.partOfSpeech() == null ? "word" : token.partOfSpeech(),
                        "generator",
                        "",
                        offset,
                        endOffset,
                        token.entryKey() != null
                );
                segments.add(container.getFuriganaSegmentBuilder().buildSegment(synthetic));
            } else {
                segments.add(container.getFuriganaSegmentBuilder().buildSegment(token.surface(), token.reading()));
            }
            offset = endOffset;
        }
        return List.copyOf(segments);
    }

    private static Set<String> collectVisibleRubyTexts(FuriganaView furiganaView) {
        return furiganaView.lookupAll(".furigana-ruby").stream()
                .filter(Label.class::isInstance)
                .map(Label.class::cast)
                .filter(Node::isVisible)
                .map(Label::getText)
                .collect(Collectors.toSet());
    }

    private static List<String> collectKanjiChipTexts(FlowPane kanjiPane) {
        return kanjiPane.getChildren().stream()
                .filter(Button.class::isInstance)
                .map(Button.class::cast)
                .map(Button::getText)
                .toList();
    }

    private static String collectBadgeTexts(FlowPane badgesPane) {
        return badgesPane.getChildren().stream()
                .filter(Label.class::isInstance)
                .map(Label.class::cast)
                .map(Label::getText)
                .collect(Collectors.joining(" | "));
    }

    private static void capturePhase22bScreenshotIfRequested(Scene scene, String fileName) throws Exception {
        String outputDir = System.getProperty("senkoje.libraryGeneratorPhase22bScreenshotDir");
        if (outputDir == null || outputDir.isBlank()) {
            return;
        }
        captureScreenshotToDirectory(scene, Path.of(outputDir), fileName);
    }

    private static void scrollGeneratorWithInspectorIntoView(Node tabContent) {
        ScrollPane scrollPane = (ScrollPane) tabContent.lookup("#grammarDetailScrollPane");
        VBox detailContent = (VBox) tabContent.lookup("#grammarDetailContentBox");
        VBox generatorSection = (VBox) tabContent.lookup("#grammarGeneratorSectionBox");
        VBox outputCard = (VBox) tabContent.lookup("#grammarGeneratorOutputCard");
        VBox furiganaHost = (VBox) tabContent.lookup("#grammarGeneratorFuriganaHost");
        if (scrollPane == null || detailContent == null || generatorSection == null) {
            return;
        }
        // Chạy 2 vòng applyCss/layout trên toàn bộ Scene root để kích thước khung tra cứu ổn định trước khi tính vị trí cuộn
        Parent layoutRoot = scrollPane.getScene() != null
                ? scrollPane.getScene().getRoot()
                : (tabContent instanceof Parent parent ? parent : null);
        for (int pass = 0; pass < 3; pass++) {
            if (layoutRoot != null) {
                layoutRoot.applyCss();
                layoutRoot.layout();
            } else {
                tabContent.applyCss();
            }
        }
        double contentHeight = detailContent.getBoundsInLocal().getHeight();
        double viewportHeight = scrollPane.getViewportBounds().getHeight();
        if (contentHeight > viewportHeight && viewportHeight > 0.0) {
            Bounds sectionBounds = generatorSection.getBoundsInParent();
            double outputTopInContent = outputCard != null
                    ? sectionBounds.getMinY() + outputCard.getBoundsInParent().getMinY()
                    : sectionBounds.getMinY();
            double furiganaTopInContent = (outputCard != null && furiganaHost != null)
                    ? outputTopInContent + furiganaHost.getBoundsInParent().getMinY()
                    : outputTopInContent;
            // Căn đỉnh vùng Furigana cách mép trên viewport 6px để hiển thị trọn cả hàng ruby lẫn chip Kanji
            double targetY = Math.max(0.0, furiganaTopInContent - 6.0);
            double maxScroll = contentHeight - viewportHeight;
            scrollPane.setVvalue(Math.min(1.0, Math.max(0.0, targetY / maxScroll)));
        } else {
            scrollPane.setVvalue(1.0);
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

    @Test
    void shouldDisplayPerLevelCountsGeneratorBadgesAndUpdateLiveAcrossLocalesAndThemes(
            @TempDir Path tempDir
    ) throws Exception {
        Path dbPath = tempDir.resolve("library-phase24-ux-test.db");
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
                root.setStyle("-fx-background-color: -senko-bg-app;");

                Scene scene = new Scene(root, 1280, 720);
                container.getThemeManager().registerScene(scene);
                root.applyCss();
                root.layout();

                controllerRef.set(controller);
                rootRef.set(root);
                sceneRef.set(scene);
                return null;
            });

            // 1. Đợi danh sách 430 điểm JA nạp xong kèm số lượng từng trình độ và huy hiệu hỗ trợ sinh câu
            waitUntil(() -> runOnFxThread(() -> {
                Node tabContent = grammarTabContent(rootRef.get());
                @SuppressWarnings("unchecked")
                ComboBox<String> levelCombo = (ComboBox<String>) tabContent.lookup("#grammarLevelComboBox");
                return controllerRef.get().getDisplayedGrammarPoints().size() == 430
                        && levelCombo != null
                        && levelCombo.getButtonCell() != null
                        && "Tất cả (430)".equals(levelCombo.getButtonCell().getText());
            }), 15_000);

            runOnFxThread(() -> {
                Parent root = rootRef.get();
                root.applyCss();
                root.layout();
                Node tabContent = grammarTabContent(root);
                @SuppressWarnings("unchecked")
                ComboBox<String> levelCombo = (ComboBox<String>) tabContent.lookup("#grammarLevelComboBox");
                assertEquals("Tất cả (430)", levelCombo.getButtonCell().getText());
                assertEquals("N5 (55)", levelCombo.getConverter().toString("N5"));
                assertEquals("N4 (75)", levelCombo.getConverter().toString("N4"));
                assertEquals("N3 (100)", levelCombo.getConverter().toString("N3"));
                assertEquals("N2 (100)", levelCombo.getConverter().toString("N2"));
                assertEquals("N1 (100)", levelCombo.getConverter().toString("N1"));

                // Huy hiệu Tạo câu phải xuất hiện trong danh sách điểm ngữ pháp được hỗ trợ
                Set<Node> badgesVi = tabContent.lookupAll(".library-generator-supported-badge");
                assertFalse(badgesVi.isEmpty(), "Expected generator-supported badges in JA grammar list");
                for (Node badgeNode : badgesVi) {
                    Label badge = (Label) badgeNode;
                    assertEquals("Tạo câu", badge.getText());
                    assertNotNull(badge.getTooltip());
                    assertFalse(badge.getTooltip().getText().isBlank());
                }

                // Chuyển sang lọc N3 (100) và nâng trần từ vựng sinh câu lên N3 để hiển thị trọn vẹn câu N3 có Furigana
                @SuppressWarnings("unchecked")
                ComboBox<ProficiencyLevel> genVocabCombo =
                        (ComboBox<ProficiencyLevel>) tabContent.lookup("#grammarGeneratorVocabLevelComboBox");
                if (genVocabCombo != null) {
                    genVocabCombo.setValue(ProficiencyLevel.JLPT_N3);
                }
                controllerRef.get().selectGrammarLevel("N3");
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> {
                Node tabContent = grammarTabContent(rootRef.get());
                @SuppressWarnings("unchecked")
                ComboBox<String> levelCombo = (ComboBox<String>) tabContent.lookup("#grammarLevelComboBox");
                FuriganaView furiganaView = (FuriganaView) tabContent.lookup("#grammarGeneratorFuriganaView");
                return controllerRef.get().getDisplayedGrammarPoints().size() == 100
                        && "N3 (100)".equals(levelCombo.getButtonCell().getText())
                        && furiganaView != null
                        && !furiganaView.getSegments().isEmpty();
            }), 15_000);

            capturePhase24UxScreenshotIfRequested(sceneRef.get(), "phase24_ux_dark_vi.png");

            // 2. Chuyển ngôn ngữ trực tiếp vi -> en: nhãn bộ lọc và huy hiệu cập nhật ngay không cần khởi động lại
            runOnFxThread(() -> {
                container.getLocalizationManager().setLanguage("en");
                Parent root = rootRef.get();
                root.applyCss();
                root.layout();
                Node tabContent = grammarTabContent(root);
                @SuppressWarnings("unchecked")
                ComboBox<String> levelCombo = (ComboBox<String>) tabContent.lookup("#grammarLevelComboBox");
                assertEquals("N3 (100)", levelCombo.getButtonCell().getText());
                assertEquals("All (430)", levelCombo.getConverter().toString(CurriculumLibraryController.LEVEL_ALL));
                assertEquals("N5 (55)", levelCombo.getConverter().toString("N5"));

                Set<Node> badgesEn = tabContent.lookupAll(".library-generator-supported-badge");
                assertFalse(badgesEn.isEmpty(), "Expected generator-supported badges after EN switch");
                for (Node badgeNode : badgesEn) {
                    assertEquals("Generator", ((Label) badgeNode).getText());
                }
                return null;
            });

            capturePhase24UxScreenshotIfRequested(sceneRef.get(), "phase24_ux_dark_en.png");

            // 3. Chuyển chủ đề sang Light (EN) rồi chuyển lại VI để xác minh cả hai chủ đề và hai ngôn ngữ
            runOnFxThread(() -> {
                container.getThemeManager().setTheme("light");
                return null;
            });
            capturePhase24UxScreenshotIfRequested(sceneRef.get(), "phase24_ux_light_en.png");

            runOnFxThread(() -> {
                container.getLocalizationManager().setLanguage("vi");
                Parent root = rootRef.get();
                root.applyCss();
                root.layout();
                Node tabContent = grammarTabContent(root);
                @SuppressWarnings("unchecked")
                ComboBox<String> levelCombo = (ComboBox<String>) tabContent.lookup("#grammarLevelComboBox");
                assertEquals("Tất cả (430)", levelCombo.getConverter().toString(CurriculumLibraryController.LEVEL_ALL));
                Set<Node> badgesBackVi = tabContent.lookupAll(".library-generator-supported-badge");
                assertFalse(badgesBackVi.isEmpty());
                for (Node badgeNode : badgesBackVi) {
                    assertEquals("Tạo câu", ((Label) badgeNode).getText());
                }
                return null;
            });
            capturePhase24UxScreenshotIfRequested(sceneRef.get(), "phase24_ux_light_vi.png");

            // 4. Kiểm tra dịch vụ có kiểm soát: huy hiệu chỉ hiện ở điểm được hỗ trợ và vắng mặt ở điểm chưa hỗ trợ
            SentenceGeneratorService partialService = new SentenceGeneratorService(
                    new OfflineSentenceGeneratorDatasetLoader(
                            container.getOfflineDictionaryDatasetLoader(),
                            container.getOfflineCurriculumDatasetLoader(),
                            new Conjugator()
                    ),
                    container.getFuriganaSegmentBuilder()
            ) {
                @Override
                public Set<String> supportedGrammarPointIds(TargetLanguage language) {
                    if (language == TargetLanguage.JA) {
                        return Set.of("ja_n5_tai_desu");
                    }
                    return Set.of();
                }

                @Override
                public boolean hasGeneratorSupport(String grammarPointId) {
                    return "ja_n5_tai_desu".equals(grammarPointId);
                }
            };

            runOnFxThread(() -> {
                controllerRef.get().setSentenceGeneratorService(partialService);
                controllerRef.get().selectGrammarLevel("N5");
                controllerRef.get().setGrammarSearchText("たいです");
                return null;
            });
            waitUntil(() -> runOnFxThread(() -> {
                Parent root = rootRef.get();
                root.applyCss();
                root.layout();
                Node tabContent = grammarTabContent(root);
                return controllerRef.get().getDisplayedGrammarPoints().stream()
                        .anyMatch(p -> "ja_n5_tai_desu".equals(p.id()))
                        && !tabContent.lookupAll(".library-generator-supported-badge").isEmpty();
            }), 10_000);

            runOnFxThread(() -> {
                controllerRef.get().selectGrammarLevel("N2");
                controllerRef.get().setGrammarSearchText("");
                return null;
            });
            waitUntil(() -> runOnFxThread(() -> {
                Parent root = rootRef.get();
                root.applyCss();
                root.layout();
                Node tabContent = grammarTabContent(root);
                return controllerRef.get().getDisplayedGrammarPoints().size() == 100
                        && tabContent.lookupAll(".library-generator-supported-badge").isEmpty();
            }), 10_000);
        }
    }

    @Test
    void shouldNavigateComplete596PointLibraryWithN1AndC2GeneratorAndCaptureFinalScreenshots(
            @TempDir Path tempDir
    ) throws Exception {
        Path dbPath = tempDir.resolve("library-phase24-final-test.db");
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
                root.setStyle("-fx-background-color: -senko-bg-app;");

                Scene scene = new Scene(root, 1280, 720);
                container.getThemeManager().registerScene(scene);
                root.applyCss();
                root.layout();

                controllerRef.set(controller);
                rootRef.set(root);
                sceneRef.set(scene);
                return null;
            });

            // 1. Đợi toàn bộ 430 điểm ngữ pháp JA nạp xong rồi lọc sang N1 (100) với trình sinh câu Furigana ở trần N1
            waitUntil(() -> runOnFxThread(() -> {
                Node tabContent = grammarTabContent(rootRef.get());
                @SuppressWarnings("unchecked")
                ComboBox<String> levelCombo = (ComboBox<String>) tabContent.lookup("#grammarLevelComboBox");
                return controllerRef.get().getDisplayedGrammarPoints().size() == 430
                        && levelCombo != null
                        && levelCombo.getButtonCell() != null
                        && "Tất cả (430)".equals(levelCombo.getButtonCell().getText());
            }), 15_000);

            runOnFxThread(() -> {
                Node tabContent = grammarTabContent(rootRef.get());
                @SuppressWarnings("unchecked")
                ComboBox<ProficiencyLevel> genVocabCombo =
                        (ComboBox<ProficiencyLevel>) tabContent.lookup("#grammarGeneratorVocabLevelComboBox");
                if (genVocabCombo != null) {
                    genVocabCombo.setValue(ProficiencyLevel.JLPT_N1);
                }
                controllerRef.get().selectGrammarLevel("N1");
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> {
                Node tabContent = grammarTabContent(rootRef.get());
                @SuppressWarnings("unchecked")
                ComboBox<String> levelCombo = (ComboBox<String>) tabContent.lookup("#grammarLevelComboBox");
                FuriganaView furiganaView = (FuriganaView) tabContent.lookup("#grammarGeneratorFuriganaView");
                Button generateBtn = (Button) tabContent.lookup("#grammarGeneratorButton");
                return controllerRef.get().getDisplayedGrammarPoints().size() == 100
                        && "N1 (100)".equals(levelCombo.getButtonCell().getText())
                        && furiganaView != null
                        && !furiganaView.getSegments().isEmpty()
                        && generateBtn != null
                        && !generateBtn.isDisabled();
            }), 15_000);

            runOnFxThread(() -> {
                Parent root = rootRef.get();
                root.applyCss();
                root.layout();
                Node tabContent = grammarTabContent(root);
                Set<Node> badgesVi = tabContent.lookupAll(".library-generator-supported-badge");
                assertFalse(badgesVi.isEmpty(), "Expected generator badges on N1 grammar list");
                for (Node badgeNode : badgesVi) {
                    assertEquals("Tạo câu", ((Label) badgeNode).getText());
                }
                Label translationLabel = (Label) tabContent.lookup("#grammarGeneratorTranslationLabel");
                assertNotNull(translationLabel);
                assertFalse(translationLabel.getText().isBlank());
                scrollGeneratorSectionIntoView(tabContent);
                return null;
            });
            capturePhase24FinalScreenshotIfRequested(sceneRef.get(), "phase24_final_dark_vi.png");

            // 2. Chuyển sang chủ đề Sáng (Light) ở chế độ tiếng Việt cho thư viện N1 (100)
            runOnFxThread(() -> {
                container.getThemeManager().setTheme("light");
                Parent root = rootRef.get();
                root.applyCss();
                root.layout();
                scrollGeneratorSectionIntoView(grammarTabContent(root));
                return null;
            });
            capturePhase24FinalScreenshotIfRequested(sceneRef.get(), "phase24_final_light_vi.png");

            // 3. Chuyển về Dark + giao diện EN, chuyển ngôn ngữ học sang EN (166 điểm) rồi lọc C2 (20) và sinh câu C2
            runOnFxThread(() -> {
                container.getThemeManager().setTheme("dark");
                container.getLocalizationManager().setLanguage("en");
                controllerRef.get().selectGrammarLanguage(TargetLanguage.EN);
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> {
                Node tabContent = grammarTabContent(rootRef.get());
                @SuppressWarnings("unchecked")
                ComboBox<String> levelCombo = (ComboBox<String>) tabContent.lookup("#grammarLevelComboBox");
                return controllerRef.get().getDisplayedGrammarPoints().size() == 166
                        && levelCombo != null
                        && levelCombo.getButtonCell() != null
                        && "All (166)".equals(levelCombo.getButtonCell().getText());
            }), 15_000);

            runOnFxThread(() -> {
                Node tabContent = grammarTabContent(rootRef.get());
                @SuppressWarnings("unchecked")
                ComboBox<String> levelCombo = (ComboBox<String>) tabContent.lookup("#grammarLevelComboBox");
                assertEquals("A1 (24)", levelCombo.getConverter().toString("A1"));
                assertEquals("A2 (30)", levelCombo.getConverter().toString("A2"));
                assertEquals("B1 (32)", levelCombo.getConverter().toString("B1"));
                assertEquals("B2 (32)", levelCombo.getConverter().toString("B2"));
                assertEquals("C1 (28)", levelCombo.getConverter().toString("C1"));
                assertEquals("C2 (20)", levelCombo.getConverter().toString("C2"));

                @SuppressWarnings("unchecked")
                ComboBox<ProficiencyLevel> genVocabCombo =
                        (ComboBox<ProficiencyLevel>) tabContent.lookup("#grammarGeneratorVocabLevelComboBox");
                if (genVocabCombo != null) {
                    genVocabCombo.setValue(ProficiencyLevel.CEFR_C2);
                }
                controllerRef.get().selectGrammarLevel("C2");
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> {
                Node tabContent = grammarTabContent(rootRef.get());
                @SuppressWarnings("unchecked")
                ComboBox<String> levelCombo = (ComboBox<String>) tabContent.lookup("#grammarLevelComboBox");
                Label plainSentence = (Label) tabContent.lookup("#grammarGeneratorPlainSentenceLabel");
                Button generateBtn = (Button) tabContent.lookup("#grammarGeneratorButton");
                return controllerRef.get().getDisplayedGrammarPoints().size() == 20
                        && "C2 (20)".equals(levelCombo.getButtonCell().getText())
                        && plainSentence != null
                        && plainSentence.isVisible()
                        && !plainSentence.getText().isBlank()
                        && generateBtn != null
                        && !generateBtn.isDisabled();
            }), 15_000);

            runOnFxThread(() -> {
                Parent root = rootRef.get();
                root.applyCss();
                root.layout();
                Node tabContent = grammarTabContent(root);
                Set<Node> badgesEn = tabContent.lookupAll(".library-generator-supported-badge");
                assertFalse(badgesEn.isEmpty(), "Expected generator badges on C2 grammar list");
                for (Node badgeNode : badgesEn) {
                    assertEquals("Generator", ((Label) badgeNode).getText());
                }
                Label translationLabel = (Label) tabContent.lookup("#grammarGeneratorTranslationLabel");
                assertNotNull(translationLabel);
                assertFalse(translationLabel.getText().isBlank());
                scrollGeneratorSectionIntoView(tabContent);
                return null;
            });
            capturePhase24FinalScreenshotIfRequested(sceneRef.get(), "phase24_final_dark_en.png");

            // 4. Chuyển sang chủ đề Sáng (Light) ở chế độ tiếng Anh cho thư viện C2 (20)
            runOnFxThread(() -> {
                container.getThemeManager().setTheme("light");
                Parent root = rootRef.get();
                root.applyCss();
                root.layout();
                scrollGeneratorSectionIntoView(grammarTabContent(root));
                return null;
            });
            capturePhase24FinalScreenshotIfRequested(sceneRef.get(), "phase24_final_light_en.png");

            // 5. Chuyển ngược về JA để xác minh phản hồi nhanh giữa 430 điểm JA và 166 điểm EN
            runOnFxThread(() -> {
                controllerRef.get().selectGrammarLanguage(TargetLanguage.JA);
                return null;
            });
            waitUntil(() -> runOnFxThread(() -> controllerRef.get().getDisplayedGrammarPoints().size() == 430), 15_000);
        }
    }

    private static void capturePhase24FinalScreenshotIfRequested(Scene scene, String fileName) throws Exception {
        String outputDir = System.getProperty("senkoje.capturePhase24FinalScreenshots");
        if (outputDir == null || outputDir.isBlank()) {
            return;
        }
        captureScreenshotToDirectory(scene, Path.of(outputDir), fileName);
    }

    private static void capturePhase24UxScreenshotIfRequested(Scene scene, String fileName) throws Exception {
        String outputDir = System.getProperty("senkoje.capturePhase24UxScreenshots");
        if (outputDir == null || outputDir.isBlank()) {
            return;
        }
        captureScreenshotToDirectory(scene, Path.of(outputDir), fileName);
    }

    private static void captureScreenshotIfRequested(Scene scene, String fileName) throws Exception {
        String outputDir = System.getProperty("senkoje.libraryGeneratorScreenshotDir");
        if (outputDir == null || outputDir.isBlank()) {
            return;
        }
        captureScreenshotToDirectory(scene, Path.of(outputDir), fileName);
    }

    private static void captureScreenshotToDirectory(Scene scene, Path dirPath, String fileName) throws Exception {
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
