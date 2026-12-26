package com.senkoje.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.app.ApplicationContainer;
import com.senkoje.domain.model.Card;
import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.DefinitionLanguage;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.infrastructure.config.AppDataPathResolver;
import com.senkoje.infrastructure.importer.ImportPreviewItem;
import com.senkoje.infrastructure.importer.QuizletTextImporter.CardSeparator;
import com.senkoje.infrastructure.importer.QuizletTextImporter.TermDelimiter;
import com.senkoje.presentation.controller.ImportExportController;
import com.senkoje.presentation.controller.MainShellController;
import com.senkoje.presentation.navigation.NavigationSection;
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
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Kiểm thử tích hợp giao diện cho tính năng gắn sao/lọc thẻ gắn sao trên Trình duyệt thẻ
 * và khung Dán nhanh (Quizlet / TSV) trên màn hình Nhập & Xuất dữ liệu (VI/EN, Sáng/Tối, JA/EN).
 */
class StarredAndQuizletPasteUiTest {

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
    @DisplayName("Trình duyệt thẻ hỗ trợ gắn sao đơn, gắn/bỏ sao hàng loạt, lọc Chỉ thẻ gắn sao và lưu bền vững xuống SQLite")
    void shouldToggleStarAndFilterStarredOnlyInCardBrowser(@TempDir Path tempDir) throws Exception {
        Path dbPath = tempDir.resolve("card-browser-starred.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            Deck deck = container.getDeckService().createDeck(
                    "JLPT N5 Starred Test",
                    TargetLanguage.JA,
                    DefinitionLanguage.VI,
                    ProficiencyLevel.JLPT_N5,
                    "Kiểm thử gắn sao"
            );
            Card card1 = container.getCardService().createCard(
                    deck.id(), CardType.VOCABULARY, "食べる", "たべる", "ăn", "verb",
                    ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of());
            Card card2 = container.getCardService().createCard(
                    deck.id(), CardType.VOCABULARY, "飲む", "のむ", "uống", "verb",
                    ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of());
            Card card3 = container.getCardService().createCard(
                    deck.id(), CardType.VOCABULARY, "読む", "よむ", "đọc", "verb",
                    ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of());

            Parent root = runOnFxThread(() -> {
                container.getLocalizationManager().setLanguage("vi");
                container.getThemeManager().setTheme("dark");
                MainShellController shell = new MainShellController(container);
                FXMLLoader loader = new FXMLLoader(
                        MainShellController.class.getResource("/fxml/main-shell.fxml"));
                loader.setControllerFactory(type -> shell);
                Parent loadedRoot = loader.load();
                Scene scene = new Scene(loadedRoot, 1280, 720);
                container.getThemeManager().registerScene(scene);
                shell.navigateTo(NavigationSection.CARD_BROWSER);
                return loadedRoot;
            });

            waitUntil(() -> runOnFxThread(() -> {
                layoutRoot(root);
                TableView<?> table = (TableView<?>) root.lookup("#cardsTable");
                return table != null && table.getItems().size() == 3;
            }));

            // Gắn sao cho thẻ đầu tiên và xác minh lưu SQLite + huy hiệu trong bảng và khung xem trước
            runOnFxThread(() -> {
                @SuppressWarnings("unchecked")
                TableView<Card> table = (TableView<Card>) root.lookup("#cardsTable");
                Button starCardButton = (Button) root.lookup("#starCardButton");
                ToggleButton starredOnlyToggle = (ToggleButton) root.lookup("#starredOnlyToggleButton");
                assertNotNull(table);
                assertNotNull(starCardButton);
                assertNotNull(starredOnlyToggle);
                assertEquals("Chỉ thẻ gắn sao", starredOnlyToggle.getText());
                assertEquals("Gắn sao", starCardButton.getText());

                table.getSelectionModel().clearAndSelect(0);
                starCardButton.fire();
                return null;
            });

            waitUntil(() -> container.getCardService().getCard(card1.id()).orElseThrow().starred());
            waitUntil(() -> runOnFxThread(() -> {
                layoutRoot(root);
                Button starCardButton = (Button) root.lookup("#starCardButton");
                Label starredBadge = (Label) root.lookup("#previewStarredBadge");
                return starCardButton != null
                        && "Bỏ gắn sao".equals(starCardButton.getText())
                        && starredBadge != null
                        && "Đã gắn sao".equals(starredBadge.getText());
            }));

            // Xác minh ô thuật ngữ trong bảng hiển thị biểu tượng ngôi sao cho thẻ đã gắn sao
            runOnFxThread(() -> {
                layoutRoot(root);
                TableView<?> table = (TableView<?>) root.lookup("#cardsTable");
                boolean foundStarredTermGraphic = false;
                for (Node cellNode : table.lookupAll(".table-cell")) {
                    if (cellNode instanceof TableCell<?, ?> cell
                            && "食べる".equals(cell.getText())
                            && cell.getGraphic() != null) {
                        foundStarredTermGraphic = true;
                        break;
                    }
                }
                assertTrue(foundStarredTermGraphic, "Ô thuật ngữ của thẻ gắn sao phải có biểu tượng ngôi sao");

                // Bật bộ lọc Chỉ thẻ gắn sao
                ToggleButton starredOnlyToggle = (ToggleButton) root.lookup("#starredOnlyToggleButton");
                starredOnlyToggle.setSelected(true);
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> {
                layoutRoot(root);
                @SuppressWarnings("unchecked")
                TableView<Card> table = (TableView<Card>) root.lookup("#cardsTable");
                return table.getItems().size() == 1
                        && card1.id().equals(table.getItems().getFirst().id());
            }));

            // Kiểm tra chuyển trực tiếp sang tiếng Anh và Chế độ sáng khi bộ lọc gắn sao đang bật
            runOnFxThread(() -> {
                container.getLocalizationManager().setLanguage("en");
                container.getThemeManager().setTheme("light");
                layoutRoot(root);
                ToggleButton starredOnlyToggle = (ToggleButton) root.lookup("#starredOnlyToggleButton");
                Button starCardButton = (Button) root.lookup("#starCardButton");
                assertEquals("Starred Only", starredOnlyToggle.getText());
                assertEquals("Unstar", starCardButton.getText());
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> {
                layoutRoot(root);
                Label starredBadge = (Label) root.lookup("#previewStarredBadge");
                return starredBadge != null && "Starred".equals(starredBadge.getText());
            }));

            // Tắt bộ lọc gắn sao, chọn cả 3 thẻ (1 gắn sao, 2 chưa gắn sao) và kiểm thử gắn/bỏ sao hàng loạt
            runOnFxThread(() -> {
                ToggleButton starredOnlyToggle = (ToggleButton) root.lookup("#starredOnlyToggleButton");
                starredOnlyToggle.setSelected(false);
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> {
                layoutRoot(root);
                TableView<?> table = (TableView<?>) root.lookup("#cardsTable");
                return table.getItems().size() == 3;
            }));

            runOnFxThread(() -> {
                @SuppressWarnings("unchecked")
                TableView<Card> table = (TableView<Card>) root.lookup("#cardsTable");
                Button starCardButton = (Button) root.lookup("#starCardButton");
                Button bulkUnstarButton = (Button) root.lookup("#bulkUnstarButton");
                table.getSelectionModel().selectAll();
                layoutRoot(root);
                assertEquals("Star (3)", starCardButton.getText());
                assertTrue(bulkUnstarButton.isVisible(), "Nút Bỏ gắn sao hàng loạt phải hiện khi chọn tập hỗn hợp");
                assertEquals("Unstar (3)", bulkUnstarButton.getText());
                // Gắn sao hàng loạt cho cả 3 thẻ
                starCardButton.fire();
                return null;
            });

            waitUntil(() -> container.getCardService().getCard(card1.id()).orElseThrow().starred()
                    && container.getCardService().getCard(card2.id()).orElseThrow().starred()
                    && container.getCardService().getCard(card3.id()).orElseThrow().starred());

            waitUntil(() -> runOnFxThread(() -> {
                layoutRoot(root);
                Button starCardButton = (Button) root.lookup("#starCardButton");
                return "Unstar (3)".equals(starCardButton.getText());
            }));

            // Bỏ gắn sao hàng loạt cho cả 3 thẻ
            runOnFxThread(() -> {
                Button starCardButton = (Button) root.lookup("#starCardButton");
                starCardButton.fire();
                return null;
            });

            waitUntil(() -> !container.getCardService().getCard(card1.id()).orElseThrow().starred()
                    && !container.getCardService().getCard(card2.id()).orElseThrow().starred()
                    && !container.getCardService().getCard(card3.id()).orElseThrow().starred());

            // Bật lại Chỉ thẻ gắn sao -> bảng rỗng hoàn toàn
            runOnFxThread(() -> {
                ToggleButton starredOnlyToggle = (ToggleButton) root.lookup("#starredOnlyToggleButton");
                starredOnlyToggle.setSelected(true);
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> {
                layoutRoot(root);
                TableView<?> table = (TableView<?>) root.lookup("#cardsTable");
                return table.getItems().isEmpty();
            }));
        }
    }

    @Test
    @DisplayName("Khung Dán nhanh Quizlet/TSV thích ứng tiêu đề cột 2 theo ngôn ngữ JA/EN, đổi VI/EN và Sáng/Tối mượt mà")
    void shouldPreviewAndImportQuizletPasteWithDynamicColumnTwoHeader(@TempDir Path tempDir) throws Exception {
        Path dbPath = tempDir.resolve("quizlet-paste-ui.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            Deck jaDeck = container.getDeckService().createDeck(
                    "JLPT N5 Core",
                    TargetLanguage.JA,
                    DefinitionLanguage.VI,
                    ProficiencyLevel.JLPT_N5,
                    "Bộ thẻ tiếng Nhật"
            );
            Deck enDeck = container.getDeckService().createDeck(
                    "English A1 Core",
                    TargetLanguage.EN,
                    DefinitionLanguage.VI,
                    ProficiencyLevel.CEFR_A1,
                    "Bộ thẻ tiếng Anh"
            );

            AtomicReference<Parent> rootRef = new AtomicReference<>();
            AtomicReference<Scene> sceneRef = new AtomicReference<>();

            runOnFxThread(() -> {
                container.getLocalizationManager().setLanguage("vi");
                container.getThemeManager().setTheme("dark");
                container.getAppSettingsService().setLearningLanguage(TargetLanguage.JA);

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
                Scene scene = new Scene(root, 1280, 720);
                container.getThemeManager().registerScene(scene);
                layoutRoot(root);

                rootRef.set(root);
                sceneRef.set(scene);
                return null;
            });

            Parent root = rootRef.get();
            Scene scene = sceneRef.get();
            assertNotNull(root);
            assertNotNull(scene);

            // Kiểm tra chế độ JA + VI + Tối: cột 2 phải là "Cách đọc (Kana)" và bộ chọn bộ thẻ chỉ hiện bộ thẻ JA
            runOnFxThread(() -> {
                Label sectionTitle = (Label) root.lookup("#quizletSectionTitleLabel");
                @SuppressWarnings("unchecked")
                TableView<ImportPreviewItem> previewTable =
                        (TableView<ImportPreviewItem>) root.lookup("#quizletPreviewTable");
                @SuppressWarnings("unchecked")
                ComboBox<ImportExportController.DeckChoice> deckBox =
                        (ComboBox<ImportExportController.DeckChoice>) root.lookup("#quizletTargetDeckComboBox");
                TextArea inputArea = (TextArea) root.lookup("#quizletInputArea");
                Button previewBtn = (Button) root.lookup("#quizletPreviewButton");
                Button importBtn = (Button) root.lookup("#quizletConfirmImportButton");

                assertEquals("Dán nhanh (Quizlet / TSV)", sectionTitle.getText());
                TableColumn<?, ?> readingCol = previewTable.getColumns().get(3);
                assertEquals("Cách đọc (Kana)", readingCol.getText());
                assertTrue(importBtn.isDisable());

                // Chỉ chứa tùy chọn tạo mới + bộ thẻ JA (cách ly tuyệt đối bộ thẻ EN)
                assertEquals(2, deckBox.getItems().size());
                assertTrue(deckBox.getItems().get(0).isNewDeck());
                assertEquals(jaDeck.id(), deckBox.getItems().get(1).id());

                // Chọn bộ thẻ JA có sẵn, dán 3 dòng (2 hợp lệ + 1 lỗi) và bấm Xem trước
                deckBox.getSelectionModel().select(1);
                inputArea.setText("""
                        食べる\tたべる\tăn
                        図書館\tとしょかん\tthư viện
                        invalid_line_without_delimiter
                        """);
                previewBtn.fire();
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> {
                @SuppressWarnings("unchecked")
                TableView<ImportPreviewItem> previewTable =
                        (TableView<ImportPreviewItem>) root.lookup("#quizletPreviewTable");
                Button importBtn = (Button) root.lookup("#quizletConfirmImportButton");
                return previewTable.isVisible()
                        && previewTable.getItems().size() == 3
                        && !importBtn.isDisable();
            }));

            // Thực thi nhập thẻ vào bộ thẻ JA
            runOnFxThread(() -> {
                Button importBtn = (Button) root.lookup("#quizletConfirmImportButton");
                importBtn.fire();
                return null;
            });

            waitUntil(() -> container.getCardService().listCardsByDeck(jaDeck.id()).size() == 2);
            List<Card> importedJaCards = container.getCardService().listCardsByDeck(jaDeck.id());
            assertEquals("食べる", importedJaCards.get(0).term());
            assertEquals("たべる", importedJaCards.get(0).reading());
            assertEquals("ăn", importedJaCards.get(0).meaning());
            assertEquals("図書館", importedJaCards.get(1).term());
            assertEquals("としょかん", importedJaCards.get(1).reading());

            // Chuyển ngôn ngữ giao diện sang EN -> cột 2 của JA trở thành "Reading (Kana)"
            runOnFxThread(() -> {
                container.getLocalizationManager().setLanguage("en");
                layoutRoot(root);
                Label sectionTitle = (Label) root.lookup("#quizletSectionTitleLabel");
                TableView<?> previewTable = (TableView<?>) root.lookup("#quizletPreviewTable");
                assertEquals("Quick Paste (Quizlet / TSV)", sectionTitle.getText());
                assertEquals("Reading (Kana)", previewTable.getColumns().get(3).getText());
                return null;
            });

            // Chuyển Ngôn ngữ đang học sang EN + Chế độ sáng -> cột 2 trở thành "IPA / Pronunciation"
            runOnFxThread(() -> {
                container.getThemeManager().setTheme("light");
                container.getAppSettingsService().setLearningLanguage(TargetLanguage.EN);
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> {
                layoutRoot(root);
                @SuppressWarnings("unchecked")
                ComboBox<ImportExportController.DeckChoice> deckBox =
                        (ComboBox<ImportExportController.DeckChoice>) root.lookup("#quizletTargetDeckComboBox");
                TableView<?> previewTable = (TableView<?>) root.lookup("#quizletPreviewTable");
                return "IPA / Pronunciation".equals(previewTable.getColumns().get(3).getText())
                        && deckBox.getItems().size() == 2
                        && enDeck.id().equals(deckBox.getItems().get(1).id());
            }));

            // Chuyển giao diện về VI trong chế độ học EN -> cột 2 trở thành "Phiên âm (IPA)"
            runOnFxThread(() -> {
                container.getLocalizationManager().setLanguage("vi");
                layoutRoot(root);
                TableView<?> previewTable = (TableView<?>) root.lookup("#quizletPreviewTable");
                assertEquals("Phiên âm (IPA)", previewTable.getColumns().get(3).getText());

                // Kiểm thử phân tách tùy chỉnh "::" + ngăn cách thẻ bằng dòng trống và tạo bộ thẻ EN mới
                @SuppressWarnings("unchecked")
                ComboBox<ImportExportController.DeckChoice> deckBox =
                        (ComboBox<ImportExportController.DeckChoice>) root.lookup("#quizletTargetDeckComboBox");
                TextField newDeckTitleField = (TextField) root.lookup("#quizletNewDeckTitleField");
                @SuppressWarnings("unchecked")
                ComboBox<ImportExportController.DelimiterChoice> delimiterBox =
                        (ComboBox<ImportExportController.DelimiterChoice>) root.lookup("#quizletDelimiterComboBox");
                TextField customDelimiterField = (TextField) root.lookup("#quizletCustomDelimiterField");
                @SuppressWarnings("unchecked")
                ComboBox<ImportExportController.CardSeparatorChoice> separatorBox =
                        (ComboBox<ImportExportController.CardSeparatorChoice>) root.lookup("#quizletCardSeparatorComboBox");
                TextArea inputArea = (TextArea) root.lookup("#quizletInputArea");
                Button previewBtn = (Button) root.lookup("#quizletPreviewButton");

                deckBox.getSelectionModel().selectFirst();
                assertTrue(newDeckTitleField.isVisible(), "Ô nhập tên bộ thẻ mới phải hiện khi chọn Tạo bộ thẻ mới");
                newDeckTitleField.setText("EN Quick Paste Set");

                delimiterBox.getItems().stream()
                        .filter(item -> item.delimiter() == TermDelimiter.CUSTOM)
                        .findFirst()
                        .ifPresent(delimiterBox::setValue);
                assertTrue(customDelimiterField.isVisible(), "Ô phân tách tùy chỉnh phải hiện khi chọn Tùy chỉnh");
                customDelimiterField.setText("::");

                separatorBox.getItems().stream()
                        .filter(item -> item.separator() == CardSeparator.BLANK_LINE)
                        .findFirst()
                        .ifPresent(separatorBox::setValue);

                inputArea.setText("""
                        morning :: /ˈmɔːr.nɪŋ/ :: buổi sáng

                        library :: /ˈlaɪ.brər.i/ :: thư viện
                        """);
                previewBtn.fire();
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> {
                @SuppressWarnings("unchecked")
                TableView<ImportPreviewItem> previewTable =
                        (TableView<ImportPreviewItem>) root.lookup("#quizletPreviewTable");
                Button importBtn = (Button) root.lookup("#quizletConfirmImportButton");
                return previewTable.getItems().size() == 2 && !importBtn.isDisable();
            }));

            runOnFxThread(() -> {
                Button importBtn = (Button) root.lookup("#quizletConfirmImportButton");
                importBtn.fire();
                return null;
            });

            waitUntil(() -> container.getDeckService().listAllDecks().stream()
                    .anyMatch(deck -> "EN Quick Paste Set".equals(deck.title())));

            Deck createdEnDeck = container.getDeckService().listAllDecks().stream()
                    .filter(deck -> "EN Quick Paste Set".equals(deck.title()))
                    .findFirst()
                    .orElseThrow();
            assertEquals(TargetLanguage.EN, createdEnDeck.targetLanguage());
            List<Card> enCards = container.getCardService().listCardsByDeck(createdEnDeck.id());
            assertEquals(2, enCards.size());
            assertEquals("morning", enCards.get(0).term());
            assertEquals("/ˈmɔːr.nɪŋ/", enCards.get(0).reading());
            assertEquals("library", enCards.get(1).term());
            assertEquals("/ˈlaɪ.brər.i/", enCards.get(1).reading());
        }
    }

    private static void layoutRoot(Parent root) {
        root.applyCss();
        root.layout();
        root.applyCss();
        root.layout();
    }

    private static void waitUntil(Callable<Boolean> condition) throws Exception {
        long deadline = System.currentTimeMillis() + 8000L;
        while (System.currentTimeMillis() < deadline) {
            if (Boolean.TRUE.equals(condition.call())) {
                return;
            }
            Thread.sleep(40);
        }
        throw new AssertionError("Condition did not become true within timeout");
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
        assertTrue(latch.await(12, TimeUnit.SECONDS), "JavaFX operation timed out");
        if (failure.get() != null) {
            throw new AssertionError("JavaFX operation failed", failure.get());
        }
        return result.get();
    }
}
