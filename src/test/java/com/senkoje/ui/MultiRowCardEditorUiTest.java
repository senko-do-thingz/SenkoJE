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
import com.senkoje.presentation.controller.MainShellController;
import com.senkoje.presentation.navigation.NavigationSection;
import com.senkoje.presentation.theme.ThemeManager;
import com.senkoje.presentation.view.MultiRowCardEditorDialog;
import com.senkoje.presentation.view.MultiRowCardEditorDialog.DialogHandle;
import com.senkoje.presentation.view.MultiRowCardEditorDialog.EditorRow;
import com.senkoje.presentation.view.MultiRowCardEditorDialog.EditorView;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.stream.Collectors;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.paint.Color;
import javafx.scene.paint.Paint;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Kiểm thử giao diện JavaFX cho hộp thoại thêm nhanh nhiều thẻ {@link MultiRowCardEditorDialog}:
 * xác minh tiêu đề cột 2 thích ứng theo ngôn ngữ JA/EN ở cả hai ngôn ngữ giao diện VI/EN,
 * thêm hàng đến giới hạn 50 hàng, điều hướng phím Enter, kiểm tra hợp lệ hàng thiếu dữ liệu,
 * lưu hàng loạt trên luồng nền vào SQLite và hỗ trợ chủ đề Sáng/Tối.
 */
class MultiRowCardEditorUiTest {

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
    void shouldSwitchColumnTwoHeaderAndPromptsBetweenJaAndEnInBothLocales(@TempDir Path tempDir) throws Exception {
        Path dbPath = tempDir.resolve("multi-row-col2-switch.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            Deck jaDeck = container.getDeckService().createDeck(
                    "JLPT N5 Từ vựng", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, "Core JA");
            Deck enDeck = container.getDeckService().createDeck(
                    "IELTS Core", TargetLanguage.EN, DefinitionLanguage.VI, ProficiencyLevel.CEFR_B1, "Core EN");

            runOnFxThread(() -> {
                container.getLocalizationManager().setLanguage("vi");
                EditorView view = MultiRowCardEditorDialog.buildEditorView(
                        List.of(jaDeck, enDeck),
                        jaDeck.id(),
                        null,
                        container.getCardService(),
                        container.getLocalizationManager(),
                        container.getBackgroundTaskExecutor(),
                        null,
                        null
                );
                Scene scene = new Scene(
                        view.root(),
                        MultiRowCardEditorDialog.DIALOG_PREF_WIDTH,
                        MultiRowCardEditorDialog.DIALOG_PREF_HEIGHT
                );
                container.getThemeManager().registerScene(scene);
                layoutRoot(view.root());

                // Chế độ giao diện tiếng Việt + bộ thẻ JA
                assertEquals(jaDeck, view.deckComboBox().getValue());
                assertEquals("Cách đọc (Kana)", view.columnTwoHeaderLabel().getText());
                assertTrue(view.rows().getFirst().readingField().getPromptText().contains("たべる"));
                assertTrue(view.defaultLevelComboBox().getItems().contains("N5"));
                assertFalse(view.defaultLevelComboBox().getItems().contains("A1"));

                // Chuyển sang bộ thẻ EN trong giao diện tiếng Việt
                view.deckComboBox().setValue(enDeck);
                assertEquals("Phiên âm (IPA)", view.columnTwoHeaderLabel().getText());
                assertTrue(view.rows().getFirst().readingField().getPromptText().contains("/ˈmɔːr.nɪŋ/"));
                assertTrue(view.defaultLevelComboBox().getItems().contains("A1"));
                assertFalse(view.defaultLevelComboBox().getItems().contains("N5"));

                // Chuyển ngôn ngữ giao diện trực tiếp sang tiếng Anh khi đang chọn bộ thẻ EN
                container.getLocalizationManager().setLanguage("en");
                assertEquals("IPA / Pronunciation", view.columnTwoHeaderLabel().getText());
                assertEquals(
                        "None (optional)",
                        view.defaultLevelComboBox().getConverter().toString("")
                );

                // Chuyển lại sang bộ thẻ JA trong giao diện tiếng Anh
                view.deckComboBox().setValue(jaDeck);
                assertEquals("Reading (Kana)", view.columnTwoHeaderLabel().getText());
                assertTrue(view.rows().getFirst().readingField().getPromptText().contains("たべる"));

                // Xác minh bộ lọc ngôn ngữ đang học chỉ hiển thị đúng các bộ thẻ thuộc ngôn ngữ EN
                EditorView scopedEnView = MultiRowCardEditorDialog.buildEditorView(
                        List.of(jaDeck, enDeck),
                        null,
                        TargetLanguage.EN,
                        container.getCardService(),
                        container.getLocalizationManager(),
                        container.getBackgroundTaskExecutor(),
                        null,
                        null
                );
                assertEquals(1, scopedEnView.deckComboBox().getItems().size());
                assertEquals(enDeck.id(), scopedEnView.deckComboBox().getValue().id());
                assertEquals("IPA / Pronunciation", scopedEnView.columnTwoHeaderLabel().getText());

                view.dispose();
                scopedEnView.dispose();
                container.getThemeManager().unregisterScene(scene);
                return null;
            });
        }
    }

    @Test
    void shouldAddRowsUpToCap50SupportKeyboardEnterFlowAndClearEmptyRows(@TempDir Path tempDir) throws Exception {
        Path dbPath = tempDir.resolve("multi-row-cap-and-flow.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            Deck jaDeck = container.getDeckService().createDeck(
                    "JLPT N5", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, "Core");

            AtomicReference<Scene> sceneRef = new AtomicReference<>();
            EditorView view = runOnFxThread(() -> {
                container.getLocalizationManager().setLanguage("en");
                EditorView created = MultiRowCardEditorDialog.buildEditorView(
                        List.of(jaDeck),
                        jaDeck.id(),
                        TargetLanguage.JA,
                        container.getCardService(),
                        container.getLocalizationManager(),
                        container.getBackgroundTaskExecutor(),
                        null,
                        null
                );
                Scene scene = new Scene(
                        created.root(),
                        MultiRowCardEditorDialog.DIALOG_PREF_WIDTH,
                        MultiRowCardEditorDialog.DIALOG_PREF_HEIGHT
                );
                sceneRef.set(scene);
                container.getThemeManager().registerScene(scene);
                layoutRoot(created.root());

                // Khởi đầu đúng 5 hàng trống đánh số 1..5
                assertEquals(MultiRowCardEditorDialog.INITIAL_ROW_COUNT, created.rows().size());
                assertEquals("1", created.rows().getFirst().indexBadge().getText());
                assertEquals("5", created.rows().getLast().indexBadge().getText());

                // Thêm 1 hàng và thêm 5 hàng
                created.addRowButton().fire();
                assertEquals(6, created.rows().size());
                created.addFiveRowsButton().fire();
                assertEquals(11, created.rows().size());

                // Nhấn phím Enter tại ô cuối cùng của hàng đáy phải tự động thêm đúng 1 hàng mới
                EditorRow bottomRow = created.rows().getLast();
                bottomRow.partOfSpeechField().fireEvent(new KeyEvent(
                        KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false));
                assertEquals(12, created.rows().size());
                assertEquals("12", created.rows().getLast().indexBadge().getText());
                return created;
            });

            // Nhịp FX kế tiếp xác nhận tiêu điểm bàn phím đã tự động chuyển sang ô Thuật ngữ của hàng mới
            runOnFxThread(() -> {
                assertEquals(view.rows().getLast().termField(), sceneRef.get().getFocusOwner(),
                        "Pressing Enter in the bottom row last field must focus the new row's Term field");

                // Điền dữ liệu hàng 1 và bấm Xóa hàng trống: giữ đúng 1 hàng có dữ liệu
                view.rows().getFirst().termField().setText("食べる");
                view.rows().getFirst().meaningField().setText("to eat");
                view.clearEmptyRowsButton().fire();
                assertEquals(1, view.rows().size());
                assertEquals("1", view.rows().getFirst().indexBadge().getText());
                assertEquals("食べる", view.rows().getFirst().termField().getText());

                // Thêm liên tiếp cho tới giới hạn cứng 50 hàng
                for (int i = 0; i < 12; i++) {
                    view.addFiveRowsButton().fire();
                }
                assertEquals(MultiRowCardEditorDialog.MAX_ROW_COUNT, view.rows().size());
                assertTrue(view.addRowButton().isDisabled(), "Add Row must be disabled at 50-row cap");
                assertTrue(view.addFiveRowsButton().isDisabled(), "Add 5 Rows must be disabled at 50-row cap");

                // Nhấn Enter ở hàng thứ 50 không được vượt quá giới hạn 50 hàng
                view.rows().getLast().partOfSpeechField().fireEvent(new KeyEvent(
                        KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false));
                assertEquals(MultiRowCardEditorDialog.MAX_ROW_COUNT, view.rows().size());
                assertTrue(view.statusLabel().isVisible());

                // Xóa 1 hàng giúp đánh số lại 1..49 và kích hoạt lại nút thêm hàng
                view.rows().get(10).deleteButton().fire();
                assertEquals(49, view.rows().size());
                assertEquals("49", view.rows().getLast().indexBadge().getText());
                assertFalse(view.addRowButton().isDisabled());

                view.dispose();
                container.getThemeManager().unregisterScene(sceneRef.get());
                return null;
            });
        }
    }

    @Test
    void shouldValidatePartialRowsWithoutLosingInputAndBatchSaveOffFxThreadToSqlite(@TempDir Path tempDir)
            throws Exception {
        Path dbPath = tempDir.resolve("multi-row-validation-and-save.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            Deck jaDeck = container.getDeckService().createDeck(
                    "JLPT N5 Verbs", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, "Verbs");
            CountDownLatch savedLatch = new CountDownLatch(1);
            AtomicInteger savedCountRef = new AtomicInteger(-1);

            EditorView view = runOnFxThread(() -> {
                container.getLocalizationManager().setLanguage("vi");
                EditorView created = MultiRowCardEditorDialog.buildEditorView(
                        List.of(jaDeck),
                        jaDeck.id(),
                        TargetLanguage.JA,
                        container.getCardService(),
                        container.getLocalizationManager(),
                        container.getBackgroundTaskExecutor(),
                        count -> {
                            savedCountRef.set(count);
                            savedLatch.countDown();
                        },
                        null
                );
                Scene scene = new Scene(
                        created.root(),
                        MultiRowCardEditorDialog.DIALOG_PREF_WIDTH,
                        MultiRowCardEditorDialog.DIALOG_PREF_HEIGHT
                );
                container.getThemeManager().registerScene(scene);
                layoutRoot(created.root());

                created.cardTypeComboBox().setValue(CardType.VOCABULARY);
                created.defaultLevelComboBox().setValue("N5");

                // Hàng 1 đầy đủ, hàng 2 thiếu nghĩa, hàng 3 trống hoàn toàn, hàng 4 thiếu thuật ngữ, hàng 5 đầy đủ
                EditorRow row1 = created.rows().get(0);
                row1.termField().setText("食べる");
                row1.readingField().setText("たべる");
                row1.meaningField().setText("ăn");
                row1.partOfSpeechField().setText("verb");

                EditorRow row2 = created.rows().get(1);
                row2.termField().setText("飲む");
                row2.readingField().setText("のむ");
                row2.partOfSpeechField().setText("verb");

                EditorRow row4 = created.rows().get(3);
                row4.meaningField().setText("đọc sách");

                EditorRow row5 = created.rows().get(4);
                row5.termField().setText("書く");
                row5.readingField().setText("かく");
                row5.meaningField().setText("viết");

                // Bấm Lưu khi còn hàng điền dở: phải đánh dấu lỗi hàng 2 và hàng 4 mà không làm mất dữ liệu đã nhập
                created.saveButton().fire();

                assertTrue(created.statusLabel().isVisible());
                assertTrue(created.statusLabel().getStyleClass().contains("status-error"));
                assertTrue(created.statusLabel().getText().contains("2, 4"),
                        "Expected status to list rows 2 and 4, got: " + created.statusLabel().getText());

                assertTrue(row2.container().getStyleClass().contains(MultiRowCardEditorDialog.ROW_ERROR_STYLE_CLASS));
                assertTrue(row2.meaningField().getStyleClass().contains(
                        MultiRowCardEditorDialog.FIELD_ERROR_STYLE_CLASS));
                assertFalse(row2.termField().getStyleClass().contains(
                        MultiRowCardEditorDialog.FIELD_ERROR_STYLE_CLASS));

                assertTrue(row4.container().getStyleClass().contains(MultiRowCardEditorDialog.ROW_ERROR_STYLE_CLASS));
                assertTrue(row4.termField().getStyleClass().contains(
                        MultiRowCardEditorDialog.FIELD_ERROR_STYLE_CLASS));
                assertFalse(row4.meaningField().getStyleClass().contains(
                        MultiRowCardEditorDialog.FIELD_ERROR_STYLE_CLASS));

                assertEquals("飲む", row2.termField().getText());
                assertEquals("đọc sách", row4.meaningField().getText());
                assertEquals(0, container.getCardService().listCardsByDeck(jaDeck.id()).size());

                // Điền bổ sung các ô thiếu: viền lỗi tự gỡ bỏ ngay lập tức
                row2.meaningField().setText("uống");
                row4.termField().setText("読む");
                row4.readingField().setText("よむ");
                row4.partOfSpeechField().setText("verb");

                assertFalse(row2.meaningField().getStyleClass().contains(
                        MultiRowCardEditorDialog.FIELD_ERROR_STYLE_CLASS));
                assertFalse(row2.container().getStyleClass().contains(
                        MultiRowCardEditorDialog.ROW_ERROR_STYLE_CLASS));
                assertFalse(row4.termField().getStyleClass().contains(
                        MultiRowCardEditorDialog.FIELD_ERROR_STYLE_CLASS));
                assertFalse(row4.container().getStyleClass().contains(
                        MultiRowCardEditorDialog.ROW_ERROR_STYLE_CLASS));
                assertTrue(created.saveButton().getText().contains("4"));

                // Kích hoạt lưu hàng loạt trên luồng nền BackgroundTaskExecutor
                created.saveButton().fire();
                return created;
            });

            assertTrue(savedLatch.await(15, TimeUnit.SECONDS), "Timed out waiting for off-FX batch card save");
            assertEquals(4, savedCountRef.get(), "Expected 4 valid cards created (skipping blank row 3)");
            assertEquals(4, view.getSavedCount().orElse(-1));

            // Xác minh 4 thẻ đã được lưu bền vững vào SQLite với đầy đủ trường dữ liệu
            List<Card> savedCards = container.getCardService().listCardsByDeck(jaDeck.id());
            assertEquals(4, savedCards.size());
            Map<String, Card> byTerm = savedCards.stream()
                    .collect(Collectors.toMap(Card::term, Function.identity()));
            assertEquals("たべる", byTerm.get("食べる").reading());
            assertEquals("ăn", byTerm.get("食べる").meaning());
            assertEquals("verb", byTerm.get("食べる").partOfSpeech());
            assertEquals(ProficiencyLevel.JLPT_N5, byTerm.get("食べる").level());
            assertEquals("のむ", byTerm.get("飲む").reading());
            assertEquals("uống", byTerm.get("飲む").meaning());
            assertEquals("よむ", byTerm.get("読む").reading());
            assertEquals("đọc sách", byTerm.get("読む").meaning());
            assertEquals("かく", byTerm.get("書く").reading());
            assertEquals("viết", byTerm.get("書く").meaning());

            runOnFxThread(() -> {
                view.dispose();
                return null;
            });
        }
    }

    @Test
    void shouldApplyDarkAndLightThemesCleanlyAndExposeLaunchPoints(@TempDir Path tempDir) throws Exception {
        Path dbPath = tempDir.resolve("multi-row-theme-and-entry.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            Deck enDeck = container.getDeckService().createDeck(
                    "English Business", TargetLanguage.EN, DefinitionLanguage.VI, ProficiencyLevel.CEFR_B2, "Core");

            runOnFxThread(() -> {
                container.getLocalizationManager().setLanguage("vi");
                container.getThemeManager().setTheme("dark");

                DialogHandle handle = MultiRowCardEditorDialog.createModalStage(
                        null,
                        List.of(enDeck),
                        enDeck.id(),
                        TargetLanguage.EN,
                        container.getCardService(),
                        container.getLocalizationManager(),
                        container.getThemeManager(),
                        container.getBackgroundTaskExecutor()
                );
                assertTrue(handle.stage().getWidth() <= 1280.0);
                assertTrue(handle.stage().getHeight() <= 720.0);
                assertTrue(handle.scene().getStylesheets().stream()
                        .anyMatch(url -> url.endsWith(ThemeManager.DARK_THEME_STYLESHEET)));
                layoutRoot(handle.view().root());

                // Chuyển trực tiếp sang Chế độ sáng và xác minh màu chữ tiêu đề cột đọc rõ trên nền sáng
                container.getThemeManager().setTheme("light");
                assertTrue(handle.scene().getStylesheets().stream()
                        .anyMatch(url -> url.endsWith(ThemeManager.LIGHT_THEME_STYLESHEET)));
                assertFalse(handle.scene().getStylesheets().stream()
                        .anyMatch(url -> url.endsWith(ThemeManager.DARK_THEME_STYLESHEET)));
                layoutRoot(handle.view().root());

                Paint headerFill = handle.view().columnTwoHeaderLabel().getTextFill();
                assertTrue(headerFill instanceof Color, "Column header textFill must resolve to Color in Light Mode");
                Color color = (Color) headerFill;
                double luminance = 0.2126 * color.getRed()
                        + 0.7152 * color.getGreen()
                        + 0.0722 * color.getBlue();
                assertTrue(luminance < 0.35, "Expected dark readable header text in Light Mode, got " + color);

                // Xác minh tiêu đề cột 2 hiển thị trọn vẹn không cắt chữ ở kích thước 920x620 cho cả VI và EN
                double viHeaderPref = handle.view().columnTwoHeaderLabel().prefWidth(-1);
                assertTrue(handle.view().columnTwoHeaderLabel().getWidth() + 0.5 >= viHeaderPref,
                        "Column 2 header truncated in VI mode");
                container.getLocalizationManager().setLanguage("en");
                layoutRoot(handle.view().root());
                double enHeaderPref = handle.view().columnTwoHeaderLabel().prefWidth(-1);
                assertTrue(handle.view().columnTwoHeaderLabel().getWidth() + 0.5 >= enHeaderPref,
                        "Column 2 header truncated in EN mode");
                container.getLocalizationManager().setLanguage("vi");

                handle.view().dispose();
                container.getThemeManager().unregisterScene(handle.scene());

                // Kiểm tra nút mở nhanh Thêm nhiều thẻ hiện diện và bản địa hóa đúng trên Trình duyệt thẻ
                MainShellController shellController = new MainShellController(container);
                FXMLLoader loader = new FXMLLoader(
                        MainShellController.class.getResource("/fxml/main-shell.fxml"));
                loader.setControllerFactory(type -> shellController);
                Parent shellRoot = loader.load();
                Scene shellScene = new Scene(shellRoot, 1280, 720);
                container.getThemeManager().registerScene(shellScene);

                shellController.navigateTo(NavigationSection.CARD_BROWSER);
                layoutRoot(shellRoot);
                Button bulkAddButton = (Button) shellRoot.lookup("#bulkAddButton");
                assertNotNull(bulkAddButton, "Card Browser must expose #bulkAddButton");
                assertEquals("Thêm nhiều thẻ", bulkAddButton.getText());

                container.getLocalizationManager().setLanguage("en");
                assertEquals("Bulk Add", bulkAddButton.getText());

                shellController.navigateTo(NavigationSection.DECKS);
                layoutRoot(shellRoot);
                container.getThemeManager().unregisterScene(shellScene);
                return null;
            });
        }
    }

    private static void layoutRoot(Parent root) {
        root.applyCss();
        root.layout();
        root.applyCss();
        root.layout();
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
