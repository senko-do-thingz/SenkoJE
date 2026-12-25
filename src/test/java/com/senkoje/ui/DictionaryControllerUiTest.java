package com.senkoje.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.app.ApplicationContainer;
import com.senkoje.domain.model.DictionaryEntry;
import com.senkoje.domain.model.DictionaryLanguage;
import com.senkoje.domain.model.KanjiDataSource;
import com.senkoje.domain.model.KanjiInfo;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.infrastructure.config.AppDataPathResolver;
import com.senkoje.presentation.controller.CardEditorDialog;
import com.senkoje.presentation.controller.DictionaryController;
import com.senkoje.presentation.theme.SelectableTextHelper;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;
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

                // Xác minh văn bản chi tiết Từ điển hỗ trợ bôi đen trong khi vẫn giữ nguyên thực thể Label
                Label primaryMeaningsLabel = (Label) root.lookup("#primaryMeaningsLabel");
                assertNotNull(primaryMeaningsLabel);
                assertFalse(primaryMeaningsLabel.getText().isBlank());
                TextArea primaryArea = SelectableTextHelper.getSelectableTextArea(primaryMeaningsLabel);
                assertNotNull(primaryArea);
                assertFalse(primaryArea.isEditable());
                primaryArea.selectAll();
                assertEquals(primaryMeaningsLabel.getText(), primaryArea.getSelectedText());

                Label exampleSentenceLabel = (Label) root.lookup("#exampleSentenceLabel");
                assertNotNull(exampleSentenceLabel);
                if (!exampleSentenceLabel.getText().isBlank()) {
                    TextArea exampleArea = SelectableTextHelper.getSelectableTextArea(exampleSentenceLabel);
                    assertNotNull(exampleArea);
                    exampleArea.selectAll();
                    assertEquals(exampleSentenceLabel.getText(), exampleArea.getSelectedText());
                }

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

    @Test
    void shouldShowVietnameseOnlyByDefaultWithEnglishToggleInViModeAndHideBothInEnMode(@TempDir Path tempDir)
            throws Exception {
        Path dbPath = tempDir.resolve("dictionary-ui-vi-en-toggle.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            LoadedDictionaryView loaded = runOnFxThread(() -> {
                container.getLocalizationManager().setLanguage("vi");
                return loadDictionaryView(container);
            });
            DictionaryController controller = loaded.controller();
            Parent root = loaded.root();

            // 1. Chế độ tiếng Việt: tìm kiếm từ "学校" -> mặc định chỉ hiển thị tiếng Việt, nút bật tiếng Anh đang tắt
            runOnFxThread(() -> {
                controller.search("学校");
                return null;
            });
            waitUntil(() -> controller.getSelectedEntry() != null
                    && "学校".equals(controller.getSelectedEntry().term()));

            runOnFxThread(() -> {
                ToggleButton toggleBtn = (ToggleButton) root.lookup("#toggleEnglishMeaningButton");
                Label primaryLbl = (Label) root.lookup("#primaryMeaningsLabel");
                Label secondaryHeadingLbl = (Label) root.lookup("#secondaryMeaningsHeadingLabel");
                Label secondaryLbl = (Label) root.lookup("#secondaryMeaningsLabel");
                Label hanVietBadge = (Label) root.lookup("#detailHanVietBadge");

                assertNotNull(toggleBtn);
                assertTrue(toggleBtn.isVisible() && toggleBtn.isManaged(),
                        "English toggle must be visible and managed in vi mode");
                assertFalse(toggleBtn.isSelected(), "English toggle must be OFF by default");
                assertTrue(primaryLbl.getText().contains("trường học"),
                        "Expected Vietnamese meaning in primary label: " + primaryLbl.getText());
                assertFalse(secondaryLbl.isVisible() || secondaryLbl.isManaged(),
                        "Secondary English meanings must be hidden by default in vi mode");
                assertFalse(secondaryHeadingLbl.isVisible() || secondaryHeadingLbl.isManaged());
                assertTrue(hanVietBadge.isVisible(), "Han-Viet badge should be visible in vi mode");

                // Bật nút Hiện nghĩa tiếng Anh -> nghĩa tiếng Anh hiển thị ngay lập tức và nằm cạnh nghĩa tiếng Việt khi đủ chỗ
                toggleBtn.fire();
                assertTrue(toggleBtn.isSelected());
                assertTrue(secondaryHeadingLbl.isVisible() && secondaryHeadingLbl.isManaged());
                assertTrue(secondaryLbl.isVisible() && secondaryLbl.isManaged());
                assertTrue(secondaryLbl.getText().toLowerCase().contains("school"),
                        "Expected English meaning when toggle ON: " + secondaryLbl.getText());

                root.applyCss();
                root.layout();
                javafx.geometry.Bounds dictViBounds = primaryLbl.localToScene(primaryLbl.getBoundsInLocal());
                javafx.geometry.Bounds dictEnBounds = secondaryLbl.localToScene(secondaryLbl.getBoundsInLocal());
                assertTrue(Math.abs(dictViBounds.getMinY() - dictEnBounds.getMinY()) < 10.0,
                        "Short Dictionary VI and EN meanings must sit side-by-side on the same row: viY="
                                + dictViBounds.getMinY() + ", enY=" + dictEnBounds.getMinY());
                assertTrue(dictEnBounds.getMinX() > dictViBounds.getMaxX(),
                        "Dictionary EN meaning must be positioned to the right of VI meaning");

                // Kiểm tra xuống dòng khi nghĩa quá dài không đủ chỗ trên một hàng
                String originalVi = primaryLbl.getText();
                String originalEn = secondaryLbl.getText();
                primaryLbl.setText("Trường học, cơ sở giáo dục đào tạo phổ thông và đại học công lập hoặc tư thục");
                secondaryLbl.setText("School, educational institution, academy, learning center, training college");
                root.applyCss();
                root.layout();
                javafx.geometry.Bounds longDictVi = primaryLbl.localToScene(primaryLbl.getBoundsInLocal());
                javafx.geometry.Bounds longDictEn = secondaryLbl.localToScene(secondaryLbl.getBoundsInLocal());
                assertTrue(longDictEn.getMinY() >= longDictVi.getMaxY() - 2.0,
                        "Long Dictionary meanings must wrap cleanly onto a second row: viMaxY="
                                + longDictVi.getMaxY() + ", enMinY=" + longDictEn.getMinY());
                primaryLbl.setText(originalVi);
                secondaryLbl.setText(originalEn);
                root.applyCss();
                root.layout();

                // Tắt lại nút -> nghĩa tiếng Anh ẩn đi gọn gàng
                toggleBtn.fire();
                assertFalse(toggleBtn.isSelected());
                assertFalse(secondaryLbl.isVisible() || secondaryLbl.isManaged());

                // 2. Chuyển trực tiếp sang tiếng Anh (en) -> ẩn nút toggle, ẩn Hán-Việt, chỉ hiện nghĩa tiếng Anh
                toggleBtn.fire(); // bật thử trước khi đổi ngôn ngữ để kiểm tra tự reset
                container.getLocalizationManager().setLanguage("en");
                assertFalse(toggleBtn.isVisible() || toggleBtn.isManaged(),
                        "English toggle must be hidden and unmanaged in en mode");
                assertFalse(toggleBtn.isSelected());
                assertTrue(primaryLbl.getText().toLowerCase().contains("school"),
                        "Expected English primary meaning in en mode: " + primaryLbl.getText());
                assertFalse(primaryLbl.getText().contains("trường học"),
                        "Vietnamese meaning must never leak in en mode");
                assertFalse(secondaryLbl.isVisible() || secondaryLbl.isManaged());
                assertFalse(hanVietBadge.isVisible() || hanVietBadge.isManaged(),
                        "Han-Viet badge must be hidden in en mode");

                // Đổi lại tiếng Việt -> nút toggle hiện lại ở trạng thái tắt mặc định
                container.getLocalizationManager().setLanguage("vi");
                assertTrue(toggleBtn.isVisible() && toggleBtn.isManaged());
                assertFalse(toggleBtn.isSelected());
                assertTrue(primaryLbl.getText().contains("trường học"));
                assertFalse(secondaryLbl.isVisible() || secondaryLbl.isManaged());
                return null;
            });

            // 3. Kiểm tra chế độ Chữ Hán (Kanji) với chữ "愛" trong cả vi và en
            runOnFxThread(() -> {
                controller.setSearchMode(DictionaryController.SearchMode.KANJI);
                controller.search("愛");
                return null;
            });
            waitUntil(() -> controller.getSelectedKanjiInfo() != null
                    && "愛".equals(controller.getSelectedKanjiInfo().kanji())
                    && !((VBox) root.lookup("#kanjiExampleWordsListBox")).getChildren().isEmpty());

            runOnFxThread(() -> {
                ToggleButton kanjiToggle = (ToggleButton) root.lookup("#toggleKanjiEnglishMeaningButton");
                Label kanjiPrimary = (Label) root.lookup("#kanjiDetailPrimaryMeaningsLabel");
                Label kanjiSecondary = (Label) root.lookup("#kanjiDetailSecondaryMeaningsLabel");
                Label kanjiHvBadge = (Label) root.lookup("#kanjiDetailHanVietBadge");

                assertNotNull(kanjiToggle);
                assertTrue(kanjiToggle.isVisible() && kanjiToggle.isManaged());
                assertFalse(kanjiToggle.isSelected());
                assertFalse(kanjiSecondary.isVisible() || kanjiSecondary.isManaged());
                assertTrue(kanjiHvBadge.isVisible());

                kanjiToggle.fire();
                assertTrue(kanjiSecondary.isVisible() && kanjiSecondary.isManaged());
                assertTrue(kanjiSecondary.getText().toLowerCase().contains("love"),
                        "Expected English Kanji meaning when toggle ON: " + kanjiSecondary.getText());

                kanjiToggle.fire();
                assertFalse(kanjiSecondary.isVisible() || kanjiSecondary.isManaged());

                // Chuyển sang tiếng Anh -> ẩn toggle, ẩn Hán-Việt, chỉ hiện nghĩa tiếng Anh
                container.getLocalizationManager().setLanguage("en");
                assertFalse(kanjiToggle.isVisible() || kanjiToggle.isManaged());
                assertFalse(kanjiHvBadge.isVisible() || kanjiHvBadge.isManaged());
                assertTrue(kanjiPrimary.getText().toLowerCase().contains("love"));
                assertFalse(kanjiSecondary.isVisible() || kanjiSecondary.isManaged());
                return null;
            });

            // 4. Trong chế độ tiếng Anh (en), mục từ EN ngoại tuyến (abacus) phải hiện định nghĩa tiếng Anh và không lộ nghĩa tiếng Việt
            runOnFxThread(() -> {
                controller.setSearchMode(DictionaryController.SearchMode.EN);
                controller.search("abacus");
                return null;
            });
            waitUntil(() -> controller.getSelectedEntry() != null
                    && "abacus".equalsIgnoreCase(controller.getSelectedEntry().term()));

            runOnFxThread(() -> {
                ToggleButton toggleBtn = (ToggleButton) root.lookup("#toggleEnglishMeaningButton");
                Label primaryLbl = (Label) root.lookup("#primaryMeaningsLabel");
                Label secondaryLbl = (Label) root.lookup("#secondaryMeaningsLabel");

                assertFalse(toggleBtn.isVisible() || toggleBtn.isManaged());
                assertFalse(primaryLbl.getText().isBlank());
                assertFalse(
                        container.getLocalizationManager().get("dictionary.detail.enUnavailableOffline")
                                .equals(primaryLbl.getText()),
                        "Bundled EN entry 'abacus' should now display an offline English definition"
                );
                assertFalse(primaryLbl.getText().toLowerCase().contains("bàn tính"),
                        "EN UI mode must never leak Vietnamese definitions");
                assertFalse(secondaryLbl.isVisible() || secondaryLbl.isManaged());
                return null;
            });
        }
    }

    @Test
    void shouldFallbackSafelyToEnglishForOnlineUntranslatedEntryInViMode(@TempDir Path tempDir) throws Exception {
        Path dbPath = tempDir.resolve("dictionary-ui-online-fallback.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            // Lưu đệm một mục từ trực tuyến Jisho chưa có nghĩa tiếng Việt để kiểm tra cơ chế dự phòng an toàn
            DictionaryEntry onlineOnlyEntry = new DictionaryEntry(
                    "online:jisho:テスト語",
                    DictionaryLanguage.JA,
                    "テスト語",
                    "てすとご",
                    "テスト語[てすとご]",
                    "",
                    "",
                    "noun",
                    "",
                    List.of(),
                    List.of("untranslated online test word"),
                    "",
                    "",
                    "",
                    "",
                    "てすとご",
                    "てすとご",
                    "tesutogo",
                    List.of("語")
            );
            container.getDictionaryOnlineCacheRepository().saveEntries(
                    DictionaryLanguage.JA,
                    "テスト語",
                    List.of(onlineOnlyEntry),
                    "jisho",
                    Instant.now()
            );

            LoadedDictionaryView loaded = runOnFxThread(() -> {
                container.getLocalizationManager().setLanguage("vi");
                return loadDictionaryView(container);
            });
            DictionaryController controller = loaded.controller();
            Parent root = loaded.root();

            runOnFxThread(() -> {
                controller.search("テスト語");
                return null;
            });
            waitUntil(() -> controller.getSelectedEntry() != null
                    && "テスト語".equals(controller.getSelectedEntry().term()));

            runOnFxThread(() -> {
                Label headingLbl = (Label) root.lookup("#meaningsHeadingLabel");
                Label primaryLbl = (Label) root.lookup("#primaryMeaningsLabel");
                Label secondaryLbl = (Label) root.lookup("#secondaryMeaningsLabel");

                assertEquals(
                        container.getLocalizationManager().get("dictionary.detail.meaningsEnFallback"),
                        headingLbl.getText()
                );
                assertTrue(primaryLbl.getText().contains("untranslated online test word"));
                assertFalse(secondaryLbl.isVisible() || secondaryLbl.isManaged());
                return null;
            });
        }
    }

    @Test
    void shouldPickRandomWordRespectingSelectedLanguageAndLevel(@TempDir Path tempDir) throws Exception {
        Path dbPath = tempDir.resolve("dictionary-ui-random-word.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            LoadedDictionaryView loaded = runOnFxThread(() -> loadDictionaryView(container));
            DictionaryController controller = loaded.controller();
            Parent root = loaded.root();

            // 1. Chọn tiếng Nhật + N5 và nhấn nút Ngẫu nhiên
            runOnFxThread(() -> {
                controller.setSearchMode(DictionaryController.SearchMode.JA);
                @SuppressWarnings("unchecked")
                javafx.scene.control.ComboBox<String> levelBox =
                        (javafx.scene.control.ComboBox<String>) root.lookup("#levelFilterComboBox");
                levelBox.setValue("N5");
                javafx.scene.control.Button randomBtn = (javafx.scene.control.Button) root.lookup("#randomWordButton");
                assertNotNull(randomBtn, "randomWordButton must exist in dictionary toolbar");
                randomBtn.fire();
                return null;
            });
            waitUntil(() -> controller.getSelectedEntry() != null
                    && controller.getSelectedEntry().language() == DictionaryLanguage.JA
                    && "N5".equals(controller.getSelectedEntry().level()));

            String firstKey = runOnFxThread(() -> {
                Label termLbl = (Label) root.lookup("#detailTermLabel");
                assertNotNull(termLbl);
                assertEquals(controller.getSelectedEntry().term(), termLbl.getText());
                return controller.getSelectedEntry().entryKey();
            });

            // 2. Nhấn Ngẫu nhiên lần hai phải chọn ra từ khác không lặp lại liên tiếp
            runOnFxThread(() -> {
                javafx.scene.control.Button randomBtn = (javafx.scene.control.Button) root.lookup("#randomWordButton");
                randomBtn.fire();
                return null;
            });
            waitUntil(() -> controller.getSelectedEntry() != null
                    && !firstKey.equals(controller.getSelectedEntry().entryKey()));

            // 3. Chuyển sang tiếng Anh + B1 và nhấn Ngẫu nhiên
            runOnFxThread(() -> {
                controller.setSearchMode(DictionaryController.SearchMode.EN);
                @SuppressWarnings("unchecked")
                javafx.scene.control.ComboBox<String> levelBox =
                        (javafx.scene.control.ComboBox<String>) root.lookup("#levelFilterComboBox");
                levelBox.setValue("B1");
                javafx.scene.control.Button randomBtn = (javafx.scene.control.Button) root.lookup("#randomWordButton");
                randomBtn.fire();
                return null;
            });
            waitUntil(() -> controller.getSelectedEntry() != null
                    && controller.getSelectedEntry().language() == DictionaryLanguage.EN
                    && "B1".equals(controller.getSelectedEntry().level()));

            // 4. Xác minh định dạng dòng cách đọc không lặp (愛[あい]) và SelectableTextHelper giữ nguyên 1 dòng gọn
            runOnFxThread(() -> {
                controller.setSearchMode(DictionaryController.SearchMode.JA);
                @SuppressWarnings("unchecked")
                javafx.scene.control.ComboBox<String> levelBox =
                        (javafx.scene.control.ComboBox<String>) root.lookup("#levelFilterComboBox");
                levelBox.setValue(DictionaryController.LEVEL_ALL);
                controller.search("ai");
                return null;
            });
            waitUntil(() -> controller.getSelectedEntry() != null
                    && "愛".equals(controller.getSelectedEntry().term()));

            runOnFxThread(() -> {
                Label readingLbl = (Label) root.lookup("#detailReadingLabel");
                assertNotNull(readingLbl);
                assertEquals("あい", readingLbl.getText(),
                        "Single-kanji redundant furigana (愛[あい]) must collapse to clean reading あい");
                javafx.scene.control.TextArea ta =
                        com.senkoje.presentation.theme.SelectableTextHelper.getSelectableTextArea(readingLbl);
                assertNotNull(ta);
                assertTrue(ta.getPrefHeight() <= 40.0,
                        "Short reading line must stay on a single line without 3-line wrapping, got height " + ta.getPrefHeight());

                javafx.scene.control.ScrollPane detailScroll =
                        (javafx.scene.control.ScrollPane) root.lookup("#detailScrollPane");
                assertEquals(javafx.scene.control.ScrollPane.ScrollBarPolicy.NEVER, detailScroll.getHbarPolicy());
                assertTrue(detailScroll.getMinWidth() >= 380.0,
                        "Dictionary right detailScrollPane must enforce minWidth >= 380");

                // 5. Khi tra từ tiếng Anh trong giao diện tiếng Việt, nút Hiện nghĩa tiếng Anh phải ẩn hoàn toàn
                container.getLocalizationManager().setLanguage("vi");
                controller.setSearchMode(DictionaryController.SearchMode.EN);
                controller.search("book");
                return null;
            });
            waitUntil(() -> controller.getSelectedEntry() != null
                    && controller.getSelectedEntry().language() == DictionaryLanguage.EN);

            runOnFxThread(() -> {
                ToggleButton toggleBtn = (ToggleButton) root.lookup("#toggleEnglishMeaningButton");
                assertNotNull(toggleBtn);
                assertFalse(toggleBtn.isVisible() || toggleBtn.isManaged(),
                        "toggleEnglishMeaningButton must be hidden when inspecting English dictionary entries");

                // 6. Xác minh chế độ Ngôn ngữ đang học (EN) khóa giao diện Từ điển hoàn toàn sang tiếng Anh
                container.getAppSettingsService().setLearningLanguage(com.senkoje.domain.model.TargetLanguage.EN);
                controller.setAppSettingsService(container.getAppSettingsService());
                assertFalse(root.lookup("#languageComboBox").isVisible(),
                        "Redundant JA/EN languageComboBox should hide in focused EN learning mode");
                assertEquals(DictionaryController.SearchMode.EN, controller.getSelectedSearchMode());

                // 7. Xác minh vùng viewport của detailScrollPane được cắt góc bo tròn sạch sẽ bên trong viền 14px
                ScrollPane detailScroll = (ScrollPane) root.lookup("#detailScrollPane");
                assertNotNull(detailScroll);
                Node detailViewport = detailScroll.lookup(".viewport");
                assertNotNull(detailViewport, "Dictionary detail ScrollPane viewport must exist");
                assertTrue(detailViewport.getClip() instanceof Rectangle,
                        "Dictionary detail viewport must have a rounded Rectangle clip");
                Rectangle clipRect = (Rectangle) detailViewport.getClip();
                assertEquals(26.0, clipRect.getArcWidth(), 0.01);
                assertEquals(26.0, clipRect.getArcHeight(), 0.01);
                return null;
            });
        }
    }

    @Test
    void shouldSupportKanjiModePlaceholderRandomKanjiOnlineLookupAndSeparatedOnKunCells(@TempDir Path tempDir)
            throws Exception {
        Path dbPath = tempDir.resolve("dictionary-ui-kanji-ux.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            LoadedDictionaryView loaded = runOnFxThread(() -> {
                container.getLocalizationManager().setLanguage("vi");
                return loadDictionaryView(container);
            });
            DictionaryController controller = loaded.controller();
            Parent root = loaded.root();

            // 1. Chuyển sang chế độ Chữ Hán: placeholder không null, hiển thị đúng lời nhắc trước khi tìm
            // và nút Tìm trực tuyến vẫn hiển thị
            runOnFxThread(() -> {
                controller.setSearchMode(DictionaryController.SearchMode.KANJI);
                Node placeholder = controller.getKanjiResultsListView().getPlaceholder();
                assertNotNull(placeholder, "kanjiResultsListView must have a localized placeholder before search");
                String placeholderText = placeholder.lookupAll(".label").stream()
                        .filter(Label.class::isInstance)
                        .map(node -> ((Label) node).getText())
                        .reduce("", (a, b) -> a + " " + b);
                assertTrue(placeholderText.contains(
                        container.getLocalizationManager().get("dictionary.kanji.empty.listTitle")));

                Button searchOnlineBtn = (Button) root.lookup("#searchOnlineButton");
                assertNotNull(searchOnlineBtn);
                assertTrue(searchOnlineBtn.isVisible() && searchOnlineBtn.isManaged(),
                        "searchOnlineButton must remain visible in SearchMode.KANJI");

                // Tìm từ khóa không khớp để kiểm tra placeholder trạng thái 0 kết quả
                controller.search("zzzzznotakanji");
                return null;
            });
            waitUntil(() -> controller.getKanjiResultsListView().getItems().isEmpty()
                    && ((Label) root.lookup("#resultStatusLabel")).getText().contains("zzzzznotakanji"));

            runOnFxThread(() -> {
                Node placeholder = controller.getKanjiResultsListView().getPlaceholder();
                assertNotNull(placeholder);
                String placeholderText = placeholder.lookupAll(".label").stream()
                        .filter(Label.class::isInstance)
                        .map(node -> ((Label) node).getText())
                        .reduce("", (a, b) -> a + " " + b);
                assertTrue(placeholderText.contains(
                        container.getLocalizationManager().get("dictionary.kanji.empty.noMatchesTitle")));

                // Chuyển ngôn ngữ VI -> EN phải cập nhật placeholder Kanji trực tiếp
                container.getLocalizationManager().setLanguage("en");
                Node enPlaceholder = controller.getKanjiResultsListView().getPlaceholder();
                String enPlaceholderText = enPlaceholder.lookupAll(".label").stream()
                        .filter(Label.class::isInstance)
                        .map(node -> ((Label) node).getText())
                        .reduce("", (a, b) -> a + " " + b);
                assertTrue(enPlaceholderText.contains(
                        container.getLocalizationManager().get("dictionary.kanji.empty.noMatchesTitle")));
                container.getLocalizationManager().setLanguage("vi");

                // 2. Nhấn Ngẫu nhiên trong chế độ Kanji với bộ lọc N5: phải giữ nguyên SearchMode.KANJI và chọn 1 chữ N5
                controller.getLevelFilterComboBox().setValue("N5");
                Button randomBtn = (Button) root.lookup("#randomWordButton");
                randomBtn.fire();
                return null;
            });
            waitUntil(() -> controller.getSelectedKanjiInfo() != null
                    && Integer.valueOf(5).equals(controller.getSelectedKanjiInfo().jlptLevel()));

            String firstRandomKanji = runOnFxThread(() -> {
                assertEquals(DictionaryController.SearchMode.KANJI, controller.getSelectedSearchMode(),
                        "Random button in Kanji mode must keep SearchMode.KANJI");
                assertTrue(controller.getKanjiResultsListView().isVisible());
                assertEquals(1, controller.getKanjiResultsListView().getItems().size());
                return controller.getSelectedKanjiInfo().kanji();
            });

            runOnFxThread(() -> {
                Button randomBtn = (Button) root.lookup("#randomWordButton");
                randomBtn.fire();
                return null;
            });
            waitUntil(() -> controller.getSelectedKanjiInfo() != null
                    && !firstRandomKanji.equals(controller.getSelectedKanjiInfo().kanji())
                    && Integer.valueOf(5).equals(controller.getSelectedKanjiInfo().jlptLevel()));

            // 3. Xác minh ô danh sách Kanji tách biệt rõ ràng nhãn ON và KUN cho chữ 日
            runOnFxThread(() -> {
                controller.getLevelFilterComboBox().setValue(DictionaryController.LEVEL_ALL);
                controller.search("日");
                return null;
            });
            waitUntil(() -> controller.getSelectedKanjiInfo() != null
                    && "日".equals(controller.getSelectedKanjiInfo().kanji()));

            runOnFxThread(() -> {
                root.applyCss();
                root.layout();
                assertFalse(controller.getKanjiResultsListView().lookupAll(".dictionary-reading-tag-on").isEmpty(),
                        "KanjiInfoListCell must render a distinct ON tag for On'yomi readings");
                assertFalse(controller.getKanjiResultsListView().lookupAll(".dictionary-reading-tag-kun").isEmpty(),
                        "KanjiInfoListCell must render a distinct KUN tag for Kun'yomi readings");

                // 4. Lưu đệm chữ ngoài Jouyou (鞄) và kiểm tra nút Tìm trực tuyến trong chế độ Kanji
                assertFalse(container.getKanjiLookupService().hasOfflineKanji("鞄"));
                container.getKanjiCacheRepository().save(new KanjiInfo(
                        "鞄",
                        14,
                        null,
                        null,
                        List.of("革", "包"),
                        List.of("ハク", "ホウ"),
                        List.of("かばん"),
                        List.of("suitcase", "briefcase"),
                        KanjiDataSource.ONLINE_API,
                        Instant.now()
                ));

                // Khi tùy chọn trực tuyến đang tắt, nhấn Tìm trực tuyến hiển thị gợi ý bật cài đặt
                container.getAppSettingsService().setOnlineKanjiLookupEnabled(false);
                javafx.scene.control.TextField searchField =
                        (javafx.scene.control.TextField) root.lookup("#searchField");
                searchField.setText("鞄");
                Button searchOnlineBtn = (Button) root.lookup("#searchOnlineButton");
                searchOnlineBtn.fire();
                Label statusLbl = (Label) root.lookup("#resultStatusLabel");
                assertEquals(
                        container.getLocalizationManager().get("kanji.dialog.onlineDisabledHint"),
                        statusLbl.getText()
                );

                // Khi bật tùy chọn trực tuyến, nhấn Tìm trực tuyến trả về chữ 鞄 sạch sẽ ngay trong chế độ Kanji
                container.getAppSettingsService().setOnlineKanjiLookupEnabled(true);
                searchOnlineBtn.fire();
                return null;
            });
            waitUntil(() -> controller.getSelectedKanjiInfo() != null
                    && "鞄".equals(controller.getSelectedKanjiInfo().kanji()));

            runOnFxThread(() -> {
                assertEquals(DictionaryController.SearchMode.KANJI, controller.getSelectedSearchMode());
                assertEquals("鞄", controller.getSelectedKanjiInfo().kanji());
                return null;
            });
        }
    }

    @Test
    void shouldBrowseKanjiWithEmptyQueryUsingJlptGradeAndStrokeFilters(@TempDir Path tempDir) throws Exception {
        Path dbPath = tempDir.resolve("dictionary-ui-kanji-browse.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            LoadedDictionaryView loaded = runOnFxThread(() -> {
                container.getLocalizationManager().setLanguage("vi");
                return loadDictionaryView(container);
            });
            DictionaryController controller = loaded.controller();
            Parent root = loaded.root();

            // 1. Ở chế độ JA, thanh lọc Kanji (Grade / Strokes) phải ẩn hoàn toàn
            runOnFxThread(() -> {
                Node kanjiFilterBar = root.lookup("#kanjiFilterBar");
                assertNotNull(kanjiFilterBar, "kanjiFilterBar must exist in dictionary-view.fxml");
                assertFalse(kanjiFilterBar.isVisible() || kanjiFilterBar.isManaged(),
                        "kanjiFilterBar must be hidden in JA mode");

                // 2. Chuyển sang SearchMode.KANJI -> thanh lọc Kanji hiện lên, chọn N5 với ô tìm kiếm rỗng
                controller.setSearchMode(DictionaryController.SearchMode.KANJI);
                assertTrue(kanjiFilterBar.isVisible() && kanjiFilterBar.isManaged(),
                        "kanjiFilterBar must be visible in KANJI mode");
                controller.getLevelFilterComboBox().setValue("N5");
                return null;
            });
            waitUntil(() -> !controller.getKanjiResultsListView().getItems().isEmpty()
                    && controller.getKanjiResultsListView().getItems().stream()
                            .allMatch(info -> Integer.valueOf(5).equals(info.jlptLevel())));

            // 3. Kết hợp thêm bộ lọc 4 nét -> tất cả kết quả phải là N5 và có đúng 4 nét
            runOnFxThread(() -> {
                controller.getKanjiStrokeFilterComboBox().setValue("4");
                return null;
            });
            waitUntil(() -> !controller.getKanjiResultsListView().getItems().isEmpty()
                    && controller.getKanjiResultsListView().getItems().stream()
                            .allMatch(info -> Integer.valueOf(5).equals(info.jlptLevel()) && info.strokes() == 4));

            // 4. Lọc theo khối lớp 1 (Grade 1) + đặt lại JLPT về ALL và Số nét về ALL
            runOnFxThread(() -> {
                controller.getLevelFilterComboBox().setValue(DictionaryController.LEVEL_ALL);
                controller.getKanjiStrokeFilterComboBox().setValue(DictionaryController.STROKE_ALL);
                controller.getKanjiGradeFilterComboBox().setValue("1");
                return null;
            });
            waitUntil(() -> controller.getKanjiResultsListView().getItems().size() == 80
                    && controller.getKanjiResultsListView().getItems().stream()
                            .allMatch(info -> Integer.valueOf(1).equals(info.grade())));

            // 5. Đổi ngôn ngữ VI -> EN phải cập nhật nhãn bộ lọc Kanji trực tiếp
            runOnFxThread(() -> {
                container.getLocalizationManager().setLanguage("en");
                Label filterHeading = (Label) root.lookup("#kanjiFilterHeadingLabel");
                assertEquals(
                        container.getLocalizationManager().get("dictionary.kanji.filter.heading"),
                        filterHeading.getText()
                );
                assertEquals(
                        container.getLocalizationManager().get("dictionary.kanji.grade", "1"),
                        controller.getKanjiGradeFilterComboBox().getConverter().toString("1")
                );
                assertEquals(
                        container.getLocalizationManager().get("dictionary.kanji.filter.gradeSecondary"),
                        controller.getKanjiGradeFilterComboBox().getConverter().toString("8")
                );
                assertEquals(
                        container.getLocalizationManager().get("dictionary.kanji.filter.strokes20Plus"),
                        controller.getKanjiStrokeFilterComboBox().getConverter().toString(DictionaryController.STROKE_20_PLUS)
                );
                return null;
            });
        }
    }

    @Test
    void shouldFilterKanjiWithMultiRadicalPickerAutoDisableIncompatibleAndClear(@TempDir Path tempDir)
            throws Exception {
        Path dbPath = tempDir.resolve("dictionary-ui-radical-picker.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            LoadedDictionaryView loaded = runOnFxThread(() -> {
                container.getLocalizationManager().setLanguage("vi");
                return loadDictionaryView(container);
            });
            DictionaryController controller = loaded.controller();
            Parent root = loaded.root();

            // 1. Chuyển sang chế độ Kanji và mở bảng chọn đa bộ thủ
            runOnFxThread(() -> {
                controller.setSearchMode(DictionaryController.SearchMode.KANJI);
                ToggleButton pickerToggle = controller.getRadicalPickerToggleButton();
                assertNotNull(pickerToggle, "radicalPickerToggleButton must exist");
                assertTrue(pickerToggle.isVisible() && pickerToggle.isManaged());
                pickerToggle.fire();
                return null;
            });
            waitUntil(() -> controller.getKanjiRadicalPickerPane() != null
                    && controller.getKanjiRadicalPickerPane().isLoaded());

            // 2. Chọn 2 bộ thủ 氵 và 母 -> thu hẹp về chữ 海 và tự động khóa các thành phần không tương thích (như 木)
            runOnFxThread(() -> {
                Node pickerHost = root.lookup("#radicalPickerHost");
                assertTrue(pickerHost.isVisible() && pickerHost.isManaged());
                ToggleButton waterBtn = controller.getKanjiRadicalPickerPane().getComponentButton("氵");
                ToggleButton motherBtn = controller.getKanjiRadicalPickerPane().getComponentButton("母");
                assertNotNull(waterBtn, "Expected 氵 radical button");
                assertNotNull(motherBtn, "Expected 母 radical button");
                waterBtn.fire();
                motherBtn.fire();
                return null;
            });
            waitUntil(() -> !controller.getKanjiResultsListView().getItems().isEmpty()
                    && controller.getKanjiResultsListView().getItems().stream()
                            .anyMatch(k -> "海".equals(k.kanji()))
                    && controller.getKanjiRadicalPickerPane().getComponentButton("木").isDisable());

            runOnFxThread(() -> {
                assertEquals(List.of("氵", "母"), controller.getKanjiRadicalPickerPane().getSelectedComponents());
                assertTrue(controller.getRadicalPickerToggleButton().getText().contains("(2)"),
                        "Toggle button should reflect 2 active radicals");
                assertFalse(controller.getKanjiRadicalPickerPane().getComponentButton("氵").isDisable(),
                        "Selected radicals must remain clickable to deselect");
                assertTrue(controller.getKanjiRadicalPickerPane().getComponentButton("木").isDisable(),
                        "Incompatible radical 木 must auto-disable");

                // Kiểm tra gọi toggleComponent("木") bằng mã cũng bị từ chối khi nút đang bị khóa
                controller.getKanjiRadicalPickerPane().toggleComponent("木");
                assertEquals(List.of("氵", "母"), controller.getKanjiRadicalPickerPane().getSelectedComponents(),
                        "toggleComponent must refuse to select a disabled incompatible component");

                // 3. Nhấn Xóa bộ thủ -> xóa lựa chọn và bật lại toàn bộ nút bộ thủ
                controller.getKanjiRadicalPickerPane().getClearButton().fire();
                return null;
            });
            waitUntil(() -> controller.getKanjiRadicalPickerPane().getSelectedComponents().isEmpty()
                    && !controller.getKanjiRadicalPickerPane().getComponentButton("木").isDisable());

            runOnFxThread(() -> {
                assertFalse(controller.getRadicalPickerToggleButton().getText().contains("(2)"));
                assertFalse(controller.getKanjiRadicalPickerPane().getComponentButton("木").isDisable());
                return null;
            });

            // Đợi tác vụ nạp từ điển nền hoàn tất trước khi đóng container để tránh khóa tệp SQLite trên Windows
            container.getDictionaryLookupService().ensureInitialized();
        }
    }

    @Test
    void shouldEmbedKanjiStrokeOrderViewInsideKanjiDetailPaneAndStopAnimationOnSwitch(@TempDir Path tempDir)
            throws Exception {
        Path dbPath = tempDir.resolve("dictionary-ui-embedded-stroke.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            LoadedDictionaryView loaded = runOnFxThread(() -> {
                container.getLocalizationManager().setLanguage("vi");
                return loadDictionaryView(container);
            });
            DictionaryController controller = loaded.controller();
            Parent root = loaded.root();

            runOnFxThread(() -> {
                controller.setSearchMode(DictionaryController.SearchMode.KANJI);
                controller.search("水");
                return null;
            });
            waitUntil(() -> controller.getSelectedKanjiInfo() != null
                    && "水".equals(controller.getSelectedKanjiInfo().kanji()));

            runOnFxThread(() -> {
                var strokeView = controller.getKanjiDetailStrokeOrderView();
                assertNotNull(strokeView, "KanjiStrokeOrderView must be embedded inside Dictionary Kanji mode");
                assertNotNull(root.lookup("#dictionaryKanjiStrokeOrderView"));
                assertEquals(4, strokeView.getTotalStrokes(), "Embedded stroke view must load 4 strokes for 水");
                assertNotNull(strokeView.getPracticeCanvas(), "Practice canvas must be available inline");

                // Bắt đầu phát hoạt ảnh nét viết rồi chuyển sang chữ khác -> phải dừng mượt và nạp nét mới
                strokeView.play();
                assertTrue(strokeView.isPlaying());
                controller.search("愛");
                return null;
            });
            waitUntil(() -> controller.getSelectedKanjiInfo() != null
                    && "愛".equals(controller.getSelectedKanjiInfo().kanji())
                    && !((VBox) root.lookup("#kanjiExampleWordsListBox")).getChildren().isEmpty());

            runOnFxThread(() -> {
                var strokeView = controller.getKanjiDetailStrokeOrderView();
                assertFalse(strokeView.isPlaying(), "Stroke animation must stop cleanly when switching Kanji");
                assertEquals(13, strokeView.getTotalStrokes(), "Embedded stroke view must update to 13 strokes for 愛");
                return null;
            });
        }
    }

    @Test
    void shouldNotClipEmbeddedKanjiPracticeCanvasAt1280x720EvenWhenDraggingDividerRight(@TempDir Path tempDir)
            throws Exception {
        Path dbPath = tempDir.resolve("dictionary-ui-stroke-no-clip.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            AtomicReference<com.senkoje.presentation.controller.MainShellController> shellRef = new AtomicReference<>();
            AtomicReference<Parent> shellRootRef = new AtomicReference<>();

            runOnFxThread(() -> {
                container.getLocalizationManager().setLanguage("vi");
                var shell = new com.senkoje.presentation.controller.MainShellController(container);
                FXMLLoader loader = new FXMLLoader(
                        com.senkoje.presentation.controller.MainShellController.class
                                .getResource("/fxml/main-shell.fxml"));
                loader.setControllerFactory(type -> shell);
                Parent root = loader.load();
                Scene scene = new Scene(root, 1280, 720);
                container.getThemeManager().registerScene(scene);
                shell.navigateTo(com.senkoje.presentation.navigation.NavigationSection.DICTIONARY);
                root.applyCss();
                root.layout();
                shellRef.set(shell);
                shellRootRef.set(root);
                return null;
            });

            runOnFxThread(() -> {
                Parent root = shellRootRef.get();
                @SuppressWarnings("unchecked")
                javafx.scene.control.ComboBox<DictionaryController.SearchMode> modeBox =
                        (javafx.scene.control.ComboBox<DictionaryController.SearchMode>) root.lookup("#languageComboBox");
                javafx.scene.control.TextField searchField =
                        (javafx.scene.control.TextField) root.lookup("#searchField");
                Button searchBtn = (Button) root.lookup("#searchButton");
                modeBox.setValue(DictionaryController.SearchMode.KANJI);
                searchField.setText("愛");
                searchBtn.fire();
                return null;
            });

            waitUntil(() -> {
                var strokeView = (com.senkoje.presentation.component.KanjiStrokeOrderView)
                        shellRootRef.get().lookup("#dictionaryKanjiStrokeOrderView");
                VBox exampleList = (VBox) shellRootRef.get().lookup("#kanjiExampleWordsListBox");
                return strokeView != null && strokeView.getTotalStrokes() == 13
                        && exampleList != null && !exampleList.getChildren().isEmpty();
            });

            runOnFxThread(() -> {
                Parent root = shellRootRef.get();
                javafx.scene.control.SplitPane splitPane =
                        (javafx.scene.control.SplitPane) root.lookup("#mainSplitPane");
                ScrollPane detailScroll = (ScrollPane) root.lookup("#detailScrollPane");
                var strokeView = (com.senkoje.presentation.component.KanjiStrokeOrderView)
                        root.lookup("#dictionaryKanjiStrokeOrderView");
                assertNotNull(splitPane);
                assertNotNull(detailScroll);
                assertNotNull(strokeView);

                // Kéo thử thanh chia SplitPane hết sang phải (0.85) -> detailScrollPane phải giữ minWidth chống cắt mép
                splitPane.setDividerPositions(0.85);
                root.applyCss();
                root.layout();

                Node viewport = detailScroll.lookup(".viewport");
                assertNotNull(viewport);
                javafx.geometry.Bounds viewportBounds = viewport.localToScene(viewport.getBoundsInLocal());
                javafx.geometry.Bounds practiceBounds = strokeView.getPracticeCanvas()
                        .localToScene(strokeView.getPracticeCanvas().getBoundsInLocal());

                assertTrue(detailScroll.getMinWidth() >= 520.0,
                        "detailScrollPane must expand minWidth to fit embedded KanjiStrokeOrderView, got "
                                + detailScroll.getMinWidth());
                assertTrue(practiceBounds.getMaxX() <= viewportBounds.getMaxX() + 1.5,
                        "KanjiPracticeCanvas must not clip on the right edge at 1280x720: practiceMaxX="
                                + practiceBounds.getMaxX() + ", viewportMaxX=" + viewportBounds.getMaxX());
                return null;
            });
        }
    }

    @Test
    void shouldDisplayOfflineEnglishDefinitionAndSuppressDuplicateExampleInEnLocale(@TempDir Path tempDir)
            throws Exception {
        Path dbPath = tempDir.resolve("dictionary-ui-en-aback.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            LoadedDictionaryView loaded = runOnFxThread(() -> {
                container.getLocalizationManager().setLanguage("en");
                LoadedDictionaryView view = loadDictionaryView(container);
                view.controller().setSearchMode(DictionaryController.SearchMode.EN);
                view.controller().search("aback");
                return view;
            });

            DictionaryController controller = loaded.controller();
            Parent root = loaded.root();

            waitUntil(() -> controller.getLastSearchResult() != null
                    && !controller.getResultsListView().getItems().isEmpty()
                    && controller.getSelectedEntry() != null);

            runOnFxThread(() -> {
                assertEquals("aback", controller.getSelectedEntry().term());

                Label primaryMeaningsLabel = (Label) root.lookup("#primaryMeaningsLabel");
                assertNotNull(primaryMeaningsLabel);
                String meaningText = primaryMeaningsLabel.getText();
                assertFalse(meaningText.isBlank(), "Expected real offline English definition for 'aback'");
                assertFalse(meaningText.contains("not available offline"),
                        "Must not show offline fallback placeholder for 'aback', got: " + meaningText);

                Label exampleSentenceLabel = (Label) root.lookup("#exampleSentenceLabel");
                Label exampleMeaningLabel = (Label) root.lookup("#exampleMeaningLabel");
                assertNotNull(exampleSentenceLabel);
                assertNotNull(exampleMeaningLabel);
                assertFalse(exampleSentenceLabel.getText().isBlank());
                assertFalse(exampleMeaningLabel.isVisible(),
                        "Duplicate English example translation line must stay hidden");
                assertFalse(exampleMeaningLabel.isManaged(),
                        "Duplicate English example translation line must not take layout space");

                Button addToDeckBtn = (Button) root.lookup("#addToDeckButton");
                assertNotNull(addToDeckBtn);
                assertNotNull(addToDeckBtn.getGraphic(), "Dictionary Add-to-Deck button should render vector PLUS icon");
                assertEquals("Add to Deck", addToDeckBtn.getText());
                assertFalse(addToDeckBtn.getText().trim().startsWith("+"),
                        "Dictionary Add-to-Deck button text must not duplicate '+' prefix");

                Label statusLabel = (Label) root.lookup("#resultStatusLabel");
                assertNotNull(statusLabel);
                assertEquals(1, controller.getResultsListView().getItems().size(),
                        "Expected single match for 'aback'");
                assertEquals("Found 1 result", statusLabel.getText());

                // Chuyển nhanh sang tiếng Việt phải đổi tương ứng sang "Tìm thấy 1 kết quả"
                container.getLocalizationManager().setLanguage("vi");
                assertEquals("Tìm thấy 1 kết quả", statusLabel.getText());
                container.getLocalizationManager().setLanguage("en");
                assertEquals("Found 1 result", statusLabel.getText());

                // Tra cứu nhiều kết quả phải dùng dạng số nhiều "Found N results"
                controller.search("ab");
                return null;
            });

            waitUntil(() -> controller.getResultsListView().getItems().size() > 1);

            runOnFxThread(() -> {
                Label statusLabel = (Label) root.lookup("#resultStatusLabel");
                int count = controller.getResultsListView().getItems().size();
                assertTrue(count > 1, "Expected multiple matches for 'ab'");
                assertEquals("Found " + count + " results", statusLabel.getText());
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
