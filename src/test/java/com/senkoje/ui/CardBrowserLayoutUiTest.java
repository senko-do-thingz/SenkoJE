package com.senkoje.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.app.ApplicationContainer;
import com.senkoje.domain.model.Card;
import com.senkoje.domain.model.CardState;
import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.DeckSettings;
import com.senkoje.domain.model.DefinitionLanguage;
import com.senkoje.domain.model.LeechAction;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.ReviewRating;
import com.senkoje.domain.model.ReviewState;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.infrastructure.config.AppDataPathResolver;
import com.senkoje.presentation.controller.MainShellController;
import com.senkoje.presentation.navigation.NavigationSection;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Bounds;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Kiểm thử hồi quy bố cục SplitPane và bảng thẻ trên Trình duyệt thẻ, Từ điển và Thư viện:
 * xác minh thanh cuộn ngang chỉ hiện khi bảng thật sự hẹp hơn 538px và khung chi tiết bên phải
 * không bao giờ bị cắt cụt nội dung khi kéo thanh chia hết cỡ sang phải.
 */
class CardBrowserLayoutUiTest {

    private static final double TOTAL_MIN_TABLE_WIDTH = 538.0;
    private static final double POLICY_HYSTERESIS_PX = 2.0;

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
    void shouldAllocateSufficientColumnWidthsForVietnameseHeadersAndStatus(@TempDir Path tempDir) throws Exception {
        Path dbPath = tempDir.resolve("card-browser-layout.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            Deck deck = container.getDeckService().createDeck(
                    "JLPT N5 Cơ bản", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, "Core");
            container.getCardService().createCard(
                    deck.id(), CardType.VOCABULARY, "食べる", "たべる", "ăn", "verb",
                    ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of());

            Parent root = runOnFxThread(() -> {
                container.getLocalizationManager().setLanguage("vi");
                container.getThemeManager().setTheme("light");
                MainShellController controller = new MainShellController(container);
                FXMLLoader loader = new FXMLLoader(
                        MainShellController.class.getResource("/fxml/main-shell.fxml"));
                loader.setControllerFactory(type -> controller);
                Parent loadedRoot = loader.load();
                Scene scene = new Scene(loadedRoot, 1280, 820);
                container.getThemeManager().registerScene(scene);
                controller.navigateTo(NavigationSection.CARD_BROWSER);
                return loadedRoot;
            });

            waitUntil(() -> runOnFxThread(() -> {
                layoutRoot(root);
                TableView<?> table = (TableView<?>) root.lookup("#cardsTable");
                return table != null && !table.getItems().isEmpty();
            }));

            runOnFxThread(() -> {
                layoutRoot(root);

                TableView<?> table = (TableView<?>) root.lookup("#cardsTable");
                assertNotNull(table, "Card browser TableView must exist");
                assertEquals(5, table.getColumns().size(), "Expected 5 streamlined columns in card browser table");
                assertEquals(
                        TableView.CONSTRAINED_RESIZE_POLICY_ALL_COLUMNS,
                        table.getColumnResizePolicy(),
                        "Wide Card browser TableView must use CONSTRAINED_RESIZE_POLICY_ALL_COLUMNS"
                );
                assertTrue(
                        table.getMinWidth() >= 360.0,
                        "Card browser TableView minWidth must protect table side: " + table.getMinWidth()
                );

                // Xác minh khung xem trước bên phải của SplitPane có minWidth bảo vệ và thống nhất styleClass
                SplitPane splitPane = (SplitPane) root.lookup("#browserSplitPane");
                assertNotNull(splitPane, "Card browser SplitPane must exist");
                assertTrue(
                        splitPane.getStyleClass().contains("dictionary-split-pane"),
                        "Card browser SplitPane must share dictionary-split-pane divider styling"
                );
                assertEquals(2, splitPane.getItems().size(), "Card browser SplitPane must have 2 sides");
                assertTrue(splitPane.getItems().get(1) instanceof ScrollPane, "Right side must be preview ScrollPane");
                ScrollPane previewScroll = (ScrollPane) splitPane.getItems().get(1);
                assertTrue(
                        previewScroll.getMinWidth() >= 360.0,
                        "Card browser preview ScrollPane minWidth must be >= 360px: " + previewScroll.getMinWidth()
                );

                TableColumn<?, ?> termColumn = table.getColumns().get(0);
                TableColumn<?, ?> readingColumn = table.getColumns().get(1);
                TableColumn<?, ?> meaningColumn = table.getColumns().get(2);
                TableColumn<?, ?> levelColumn = table.getColumns().get(3);
                TableColumn<?, ?> statusColumn = table.getColumns().get(4);
                assertTrue(
                        levelColumn.getWidth() >= 84.0,
                        "Level column too narrow for Vietnamese header: " + levelColumn.getWidth()
                );
                assertTrue(
                        statusColumn.getWidth() >= 124.0,
                        "Status column too narrow for Vietnamese active label: " + statusColumn.getWidth()
                );

                // Xác minh tổng chiều rộng 5 cột ở kích thước 1280x820 vừa khít khung bảng (không cần thanh cuộn ngang)
                double wideTotalWidth = sumColumnWidths(table);
                assertTrue(
                        wideTotalWidth <= table.getWidth(),
                        "Wide table columns must fit viewport without horizontal scroll: sum="
                                + wideTotalWidth + ", tableWidth=" + table.getWidth()
                );
                assertFalse(
                        isHorizontalScrollBarVisible(table),
                        "Wide table must not show horizontal scrollbar"
                );

                // Xác minh không có nhãn tiêu đề cột nào bị thu hẹp nhỏ hơn chiều rộng ưu tiên
                Set<Node> headerLabels = table.lookupAll(".column-header .label");
                assertTrue(headerLabels.size() >= 5, "Expected header labels for all 5 columns");
                for (Node node : headerLabels) {
                    if (node instanceof Label label && label.getText() != null && !label.getText().isBlank()) {
                        double prefWidth = label.prefWidth(-1);
                        double actualWidth = label.getWidth();
                        assertTrue(
                                actualWidth + 0.5 >= prefWidth,
                                "Column header truncated: '" + label.getText()
                                        + "' actualWidth=" + actualWidth + " < prefWidth=" + prefWidth
                        );
                    }
                }

                // Kéo thanh chia SplitPane sát trái về minWidth (~360px): chuyển sang UNCONSTRAINED để bật cuộn ngang
                splitPane.setDividerPositions(0.20);
                layoutRoot(root);

                assertEquals(
                        TableView.UNCONSTRAINED_RESIZE_POLICY,
                        table.getColumnResizePolicy(),
                        "Narrowed table must switch to UNCONSTRAINED_RESIZE_POLICY"
                );
                double narrowTableWidth = table.getWidth();
                double narrowTotalWidth = sumColumnWidths(table);
                assertTrue(
                        narrowTableWidth < 500.0,
                        "Expected narrowed table width near minWidth, got " + narrowTableWidth
                );
                assertTrue(termColumn.getWidth() >= 100.0, "Term minWidth violated: " + termColumn.getWidth());
                assertTrue(readingColumn.getWidth() >= 95.0, "Reading minWidth violated: " + readingColumn.getWidth());
                assertTrue(meaningColumn.getWidth() >= 135.0, "Meaning minWidth violated: " + meaningColumn.getWidth());
                assertTrue(levelColumn.getWidth() >= 84.0, "Level minWidth violated: " + levelColumn.getWidth());
                assertTrue(statusColumn.getWidth() >= 124.0, "Status minWidth violated: " + statusColumn.getWidth());
                assertTrue(
                        narrowTotalWidth > narrowTableWidth,
                        "Narrowed table columns must exceed viewport width to trigger horizontal scrollbar: sum="
                                + narrowTotalWidth + ", narrowTableWidth=" + narrowTableWidth
                );
                assertTrue(
                        isHorizontalScrollBarVisible(table),
                        "Narrowed table (< 538px) must show horizontal scrollbar"
                );

                // Kéo thanh chia SplitPane trở lại vị trí 0.67: 5 cột phải mở rộng vừa khít và ẩn thanh cuộn ngang
                splitPane.setDividerPositions(0.67);
                layoutRoot(root);

                assertEquals(
                        TableView.CONSTRAINED_RESIZE_POLICY_ALL_COLUMNS,
                        table.getColumnResizePolicy(),
                        "Restored wide table must switch back to CONSTRAINED_RESIZE_POLICY_ALL_COLUMNS"
                );
                double restoredTableWidth = table.getWidth();
                double restoredTotalWidth = sumColumnWidths(table);
                assertTrue(
                        restoredTotalWidth <= restoredTableWidth,
                        "Restored columns must fit viewport cleanly: sum="
                                + restoredTotalWidth + ", tableWidth=" + restoredTableWidth
                );
                assertTrue(
                        restoredTotalWidth >= restoredTableWidth - 28.0,
                        "Restored columns must expand without leaving empty gap: sum="
                                + restoredTotalWidth + ", tableWidth=" + restoredTableWidth
                );
                assertFalse(
                        isHorizontalScrollBarVisible(table),
                        "Restored wide table must hide horizontal scrollbar"
                );
                return null;
            });
        }
    }

    @Test
    void shouldNeverClipPreviewContentOrShowStrayHorizontalScrollbarAcrossDividerPositions(@TempDir Path tempDir)
            throws Exception {
        Path dbPath = tempDir.resolve("card-browser-divider-sweep.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            Deck deck = container.getDeckService().createDeck(
                    "JLPT N5 Cơ bản", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, "Core");
            container.getCardService().createCard(
                    deck.id(),
                    CardType.VOCABULARY,
                    "食べる",
                    "たべる",
                    "ăn uống mỗi ngày với gia đình và bạn bè",
                    "verb",
                    ProficiencyLevel.JLPT_N5,
                    null,
                    "Đây là ghi chú rất dài để kiểm tra khả năng tự xuống dòng khi khung xem trước bị thu hẹp tối đa về phía bên phải.",
                    List.of(),
                    List.of()
            );

            Parent root = runOnFxThread(() -> {
                container.getLocalizationManager().setLanguage("vi");
                container.getThemeManager().setTheme("dark");
                MainShellController controller = new MainShellController(container);
                FXMLLoader loader = new FXMLLoader(
                        MainShellController.class.getResource("/fxml/main-shell.fxml"));
                loader.setControllerFactory(type -> controller);
                Parent loadedRoot = loader.load();
                Scene scene = new Scene(loadedRoot, 1440, 860);
                container.getThemeManager().registerScene(scene);
                controller.navigateTo(NavigationSection.CARD_BROWSER);
                return loadedRoot;
            });

            waitUntil(() -> runOnFxThread(() -> {
                layoutRoot(root);
                TableView<?> table = (TableView<?>) root.lookup("#cardsTable");
                if (table == null || table.getItems().isEmpty()) {
                    return false;
                }
                if (table.getSelectionModel().isEmpty()) {
                    table.getSelectionModel().select(0);
                }
                VBox previewContentBox = (VBox) root.lookup("#previewContentBox");
                return previewContentBox != null && previewContentBox.isVisible();
            }));

            runOnFxThread(() -> {
                SplitPane splitPane = (SplitPane) root.lookup("#browserSplitPane");
                TableView<?> table = (TableView<?>) root.lookup("#cardsTable");
                ScrollPane previewScroll = (ScrollPane) root.lookup("#previewScrollPane");
                VBox previewPane = (VBox) root.lookup("#previewPane");
                Button editButton = (Button) root.lookup("#editButton");
                Button toggleSuspendButton = (Button) root.lookup("#toggleSuspendButton");
                Button deleteButton = (Button) root.lookup("#deleteButton");

                assertNotNull(splitPane);
                assertNotNull(table);
                assertNotNull(previewScroll);
                assertNotNull(previewPane);
                assertNotNull(editButton);
                assertNotNull(toggleSuspendButton);
                assertNotNull(deleteButton);

                // Kéo thanh chia hết cỡ sang phải (1.0): khung xem trước phải giữ đủ chiều rộng, không cắt nút hay nhãn
                splitPane.setDividerPositions(1.0);
                layoutRoot(root);

                double measuredContentMin = previewPane.minWidth(-1);
                assertTrue(
                        previewScroll.getWidth() + 0.5 >= measuredContentMin,
                        "Preview ScrollPane width must be >= measured content minWidth: width="
                                + previewScroll.getWidth() + ", minWidth=" + measuredContentMin
                );
                assertNodeNotClippedHorizontally(editButton, previewPane, "editButton");
                assertNodeNotClippedHorizontally(toggleSuspendButton, previewPane, "toggleSuspendButton");
                assertNodeNotClippedHorizontally(deleteButton, previewPane, "deleteButton");
                assertFalse(
                        isHorizontalScrollBarVisible(table),
                        "Horizontal scrollbar must not be visible when divider is at 1.0 (wide table)"
                );

                // Quét qua nhiều vị trí thanh chia và kéo qua lại từ hẹp -> rộng -> hẹp -> rộng (chống lỗi thanh cuộn lạc)
                // Đồng thời xác minh viền hồng cạnh phải của dòng đang chọn nằm trọn trong khung nhìn VirtualFlow
                Region clippedContainer = (Region) table.lookup(".clipped-container");
                assertNotNull(clippedContainer, "TableView clipped-container must exist");
                Node selectedRow = table.lookup(".table-row-cell:filled:selected");
                assertNotNull(selectedRow, "Selected table row must exist");
                Bounds rowInClip = clippedContainer.sceneToLocal(
                        selectedRow.localToScene(selectedRow.getLayoutBounds()));
                assertTrue(
                        rowInClip.getMaxX() <= clippedContainer.getWidth() + 0.5,
                        "Selected row right pink border clipped by VirtualFlow: rowMaxX="
                                + rowInClip.getMaxX() + " > clippedContainerWidth=" + clippedContainer.getWidth()
                );

                double[] dividerPositions = {0.30, 0.50, 0.67, 0.80, 1.0, 0.25, 0.85, 1.0, 0.25, 0.67};
                for (double pos : dividerPositions) {
                    splitPane.setDividerPositions(pos);
                    layoutRoot(root);

                    double viewportWidth = getTableViewportWidth(table);
                    boolean hbarVisible = isHorizontalScrollBarVisible(table);
                    if (viewportWidth < TOTAL_MIN_TABLE_WIDTH - POLICY_HYSTERESIS_PX) {
                        assertTrue(
                                hbarVisible,
                                "Expected horizontal scrollbar visible at pos=" + pos
                                        + " with viewportWidth=" + viewportWidth
                        );
                    } else if (viewportWidth >= TOTAL_MIN_TABLE_WIDTH + POLICY_HYSTERESIS_PX) {
                        assertFalse(
                                hbarVisible,
                                "Expected horizontal scrollbar hidden at pos=" + pos
                                        + " with viewportWidth=" + viewportWidth
                        );
                    }
                }
                return null;
            });
        }
    }

    @Test
    void shouldKeepPreviewMinWidthAndDeleteButtonStableDuringSmoothDividerDrag(@TempDir Path tempDir)
            throws Exception {
        Path dbPath = tempDir.resolve("card-browser-drag-stability.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            Deck deck = container.getDeckService().createDeck(
                    "JLPT N5 Cơ bản", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, "Core");
            container.getCardService().createCard(
                    deck.id(),
                    CardType.VOCABULARY,
                    "食べる",
                    "たべる",
                    "ăn uống mỗi ngày",
                    "verb",
                    ProficiencyLevel.JLPT_N5,
                    null,
                    "Ghi chú dài kiểm tra ổn định bố cục khi kéo thanh chia mượt mà.",
                    List.of(),
                    List.of()
            );

            Parent root = runOnFxThread(() -> {
                container.getLocalizationManager().setLanguage("vi");
                container.getThemeManager().setTheme("dark");
                MainShellController controller = new MainShellController(container);
                FXMLLoader loader = new FXMLLoader(
                        MainShellController.class.getResource("/fxml/main-shell.fxml"));
                loader.setControllerFactory(type -> controller);
                Parent loadedRoot = loader.load();
                Scene scene = new Scene(loadedRoot, 1440, 860);
                container.getThemeManager().registerScene(scene);
                controller.navigateTo(NavigationSection.CARD_BROWSER);
                return loadedRoot;
            });

            waitUntil(() -> runOnFxThread(() -> {
                layoutRoot(root);
                TableView<?> table = (TableView<?>) root.lookup("#cardsTable");
                if (table == null || table.getItems().isEmpty()) {
                    return false;
                }
                if (table.getSelectionModel().isEmpty()) {
                    table.getSelectionModel().select(0);
                }
                VBox previewContentBox = (VBox) root.lookup("#previewContentBox");
                return previewContentBox != null && previewContentBox.isVisible();
            }));

            // Cho phép một nhịp JavaFX hoàn tất đồng bộ minWidth ban đầu trước khi mô phỏng kéo thanh chia
            runOnFxThread(() -> {
                layoutRoot(root);
                return null;
            });

            runOnFxThread(() -> {
                SplitPane splitPane = (SplitPane) root.lookup("#browserSplitPane");
                ScrollPane previewScroll = (ScrollPane) root.lookup("#previewScrollPane");
                Button deleteButton = (Button) root.lookup("#deleteButton");
                assertNotNull(splitPane);
                assertNotNull(previewScroll);
                assertNotNull(deleteButton);

                splitPane.setDividerPositions(0.50);
                layoutRoot(root);
                double baselineMinWidth = previewScroll.getMinWidth();
                double baselineDeleteHeight = deleteButton.getHeight();
                assertTrue(baselineMinWidth >= 360.0, "Baseline minWidth must be >= 360px: " + baselineMinWidth);
                assertTrue(baselineDeleteHeight > 0.0, "Delete button height must be positive");

                // Mô phỏng kéo mượt thanh chia qua nhiều vị trí liên tiếp: minWidth không được dao động và nút Xóa ổn định
                double[] smoothDragSteps = {
                        0.50, 0.55, 0.60, 0.65, 0.70, 0.75, 0.80, 0.85, 0.90, 0.95, 1.0, 0.75, 0.50
                };
                for (double pos : smoothDragSteps) {
                    splitPane.setDividerPositions(pos);
                    layoutRoot(root);

                    assertEquals(
                            baselineMinWidth,
                            previewScroll.getMinWidth(),
                            0.001,
                            "previewScrollPane minWidth must stay 100% constant during drag at pos=" + pos
                    );
                    assertNodeNotClippedHorizontally(deleteButton, previewScroll, "deleteButton@pos=" + pos);
                    assertEquals(
                            baselineDeleteHeight,
                            deleteButton.getHeight(),
                            0.5,
                            "deleteButton height must remain stable during drag at pos=" + pos
                    );
                }
                return null;
            });
        }
    }

    @Test
    void shouldNeverClipRightPaneContentInDictionaryAndLibrarySplitPanes(@TempDir Path tempDir) throws Exception {
        Path dbPath = tempDir.resolve("dictionary-library-splitpane.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            AtomicReference<MainShellController> controllerRef = new AtomicReference<>();
            Parent root = runOnFxThread(() -> {
                container.getLocalizationManager().setLanguage("vi");
                container.getThemeManager().setTheme("dark");
                MainShellController controller = new MainShellController(container);
                controllerRef.set(controller);
                FXMLLoader loader = new FXMLLoader(
                        MainShellController.class.getResource("/fxml/main-shell.fxml"));
                loader.setControllerFactory(type -> controller);
                Parent loadedRoot = loader.load();
                Scene scene = new Scene(loadedRoot, 1440, 860);
                container.getThemeManager().registerScene(scene);
                controller.navigateTo(NavigationSection.DICTIONARY);
                layoutRoot(loadedRoot);
                javafx.scene.control.TextField searchField =
                        (javafx.scene.control.TextField) loadedRoot.lookup("#searchField");
                Button searchButton = (Button) loadedRoot.lookup("#searchButton");
                if (searchField != null && searchButton != null) {
                    searchField.setText("食べる");
                    searchButton.fire();
                }
                return loadedRoot;
            });

            waitUntil(() -> runOnFxThread(() -> {
                layoutRoot(root);
                ListView<?> results = (ListView<?>) root.lookup("#resultsListView");
                if (results == null || results.getItems().isEmpty()) {
                    return false;
                }
                if (results.getSelectionModel().isEmpty()) {
                    results.getSelectionModel().select(0);
                }
                Node detailContent = root.lookup("#detailContentBox");
                return detailContent != null && detailContent.isVisible();
            }));

            // Kiểm tra màn hình Từ điển khi kéo thanh chia hết cỡ sang phải (1.0)
            runOnFxThread(() -> {
                SplitPane mainSplitPane = (SplitPane) root.lookup("#mainSplitPane");
                ScrollPane detailScrollPane = (ScrollPane) root.lookup("#detailScrollPane");
                Region detailHostPane = (Region) root.lookup("#detailHostPane");
                Button addToDeckButton = (Button) root.lookup("#addToDeckButton");
                Button speakTermButton = (Button) root.lookup("#speakTermButton");

                assertNotNull(mainSplitPane);
                assertNotNull(detailScrollPane);
                assertNotNull(detailHostPane);

                mainSplitPane.setDividerPositions(1.0);
                layoutRoot(root);

                double measuredMin = detailHostPane.minWidth(-1);
                assertTrue(
                        detailScrollPane.getWidth() + 0.5 >= measuredMin,
                        "Dictionary detailScrollPane width must be >= measured content minWidth: width="
                                + detailScrollPane.getWidth() + ", minWidth=" + measuredMin
                );
                assertNodeNotClippedHorizontally(speakTermButton, detailScrollPane, "dictionary speakTermButton");
                assertNodeNotClippedHorizontally(addToDeckButton, detailScrollPane, "dictionary addToDeckButton");

                // Chuyển sang màn hình Thư viện & Ngữ pháp
                controllerRef.get().navigateTo(NavigationSection.LIBRARY);
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> {
                layoutRoot(root);
                ListView<?> grammarList = (ListView<?>) root.lookup("#grammarListView");
                if (grammarList == null || grammarList.getItems().isEmpty()) {
                    return false;
                }
                if (grammarList.getSelectionModel().isEmpty()) {
                    grammarList.getSelectionModel().select(0);
                }
                Node grammarDetail = root.lookup("#grammarDetailContentBox");
                ScrollPane grammarDetailScrollPane = (ScrollPane) root.lookup("#grammarDetailScrollPane");
                Region grammarDetailHost = (Region) root.lookup("#grammarDetailHost");
                return grammarDetail != null
                        && grammarDetail.isVisible()
                        && grammarDetailScrollPane != null
                        && grammarDetailHost != null
                        && grammarDetailScrollPane.getMinWidth() + 0.5 >= grammarDetailHost.minWidth(-1);
            }));

            // Kiểm tra tab Ngữ pháp của Thư viện khi kéo thanh chia hết cỡ sang phải (1.0)
            runOnFxThread(() -> {
                SplitPane grammarSplitPane = (SplitPane) root.lookup("#grammarSplitPane");
                ScrollPane grammarDetailScrollPane = (ScrollPane) root.lookup("#grammarDetailScrollPane");
                Region grammarDetailHost = (Region) root.lookup("#grammarDetailHost");
                Button addGrammarCardButton = (Button) root.lookup("#addGrammarCardButton");

                assertNotNull(grammarSplitPane);
                assertNotNull(grammarDetailScrollPane);
                assertNotNull(grammarDetailHost);

                grammarSplitPane.setDividerPositions(1.0);
                layoutRoot(root);

                double measuredMin = grammarDetailHost.minWidth(-1);
                assertTrue(
                        grammarDetailScrollPane.getWidth() + 0.5 >= measuredMin,
                        "Grammar detailScrollPane width must be >= measured content minWidth: width="
                                + grammarDetailScrollPane.getWidth() + ", minWidth=" + measuredMin
                );
                assertNodeNotClippedHorizontally(
                        addGrammarCardButton, grammarDetailScrollPane, "addGrammarCardButton");

                // Chuyển sang tab Gói bài học (Packs)
                TabPane tabPane = (TabPane) root.lookup("#libraryTabPane");
                assertNotNull(tabPane);
                tabPane.getSelectionModel().select(1);
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> {
                layoutRoot(root);
                ListView<?> packsList = (ListView<?>) root.lookup("#packsListView");
                if (packsList == null || packsList.getItems().isEmpty()) {
                    return false;
                }
                if (packsList.getSelectionModel().isEmpty()) {
                    packsList.getSelectionModel().select(0);
                }
                Node packDetail = root.lookup("#packDetailContentBox");
                ScrollPane packDetailScrollPane = (ScrollPane) root.lookup("#packDetailScrollPane");
                Region packDetailHost = (Region) root.lookup("#packDetailHost");
                return packDetail != null
                        && packDetail.isVisible()
                        && packDetailScrollPane != null
                        && packDetailHost != null
                        && packDetailScrollPane.getMinWidth() + 0.5 >= packDetailHost.minWidth(-1);
            }));

            // Kiểm tra tab Gói bài học khi kéo thanh chia hết cỡ sang phải (1.0)
            runOnFxThread(() -> {
                SplitPane packsSplitPane = (SplitPane) root.lookup("#packsSplitPane");
                ScrollPane packDetailScrollPane = (ScrollPane) root.lookup("#packDetailScrollPane");
                Region packDetailHost = (Region) root.lookup("#packDetailHost");
                Button packInstallButton = (Button) root.lookup("#packInstallButton");

                assertNotNull(packsSplitPane);
                assertNotNull(packDetailScrollPane);
                assertNotNull(packDetailHost);

                packsSplitPane.setDividerPositions(1.0);
                layoutRoot(root);

                double measuredMin = packDetailHost.minWidth(-1);
                assertTrue(
                        packDetailScrollPane.getWidth() + 0.5 >= measuredMin,
                        "Pack detailScrollPane width must be >= measured content minWidth: width="
                                + packDetailScrollPane.getWidth() + ", minWidth=" + measuredMin
                );
                if (packInstallButton != null && packInstallButton.isVisible()) {
                    assertNodeNotClippedHorizontally(packInstallButton, packDetailScrollPane, "packInstallButton");
                }
                return null;
            });
        }
    }

    @Test
    void shouldFit45CardsAt1280x720WithoutHorizontalScrollOrVerticalScrollCollision(@TempDir Path tempDir)
            throws Exception {
        Path dbPath = tempDir.resolve("card-browser-45-cards-1280x720.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            Deck deck = container.getDeckService().createDeck(
                    "JLPT N5 Cơ bản", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, "Core");
            for (int i = 1; i <= 45; i++) {
                container.getCardService().createCard(
                        deck.id(),
                        CardType.VOCABULARY,
                        "学生" + i,
                        "がくせい",
                        "học sinh, sinh viên",
                        "noun",
                        ProficiencyLevel.JLPT_N5,
                        null,
                        null,
                        List.of(),
                        List.of()
                );
            }

            Parent root = runOnFxThread(() -> {
                container.getLocalizationManager().setLanguage("vi");
                container.getThemeManager().setTheme("dark");
                MainShellController controller = new MainShellController(container);
                FXMLLoader loader = new FXMLLoader(
                        MainShellController.class.getResource("/fxml/main-shell.fxml"));
                loader.setControllerFactory(type -> controller);
                Parent loadedRoot = loader.load();
                Scene scene = new Scene(loadedRoot, 1280, 720);
                container.getThemeManager().registerScene(scene);
                controller.navigateTo(NavigationSection.CARD_BROWSER);
                return loadedRoot;
            });

            waitUntil(() -> runOnFxThread(() -> {
                layoutRoot(root);
                TableView<?> table = (TableView<?>) root.lookup("#cardsTable");
                return table != null && table.getItems().size() == 45;
            }));

            // Đợi thêm một nhịp FX để thanh cuộn dọc và chính sách co giãn cột đồng bộ hoàn toàn
            runOnFxThread(() -> {
                layoutRoot(root);
                return null;
            });

            runOnFxThread(() -> {
                layoutRoot(root);

                TableView<?> table = (TableView<?>) root.lookup("#cardsTable");
                assertNotNull(table, "Card browser TableView must exist");
                assertEquals(
                        TableView.CONSTRAINED_RESIZE_POLICY_ALL_COLUMNS,
                        table.getColumnResizePolicy(),
                        "Default 1280x720 table with 45 cards must stay in CONSTRAINED_RESIZE_POLICY_ALL_COLUMNS"
                );
                assertFalse(
                        isHorizontalScrollBarVisible(table),
                        "Default 1280x720 table with 45 cards must not show horizontal scrollbar"
                );

                ScrollBar verticalBar = findScrollBar(table, Orientation.VERTICAL);
                assertNotNull(verticalBar, "Vertical scrollbar must exist on cardsTable");
                assertTrue(verticalBar.isVisible(), "Vertical scrollbar must be visible with 45 cards at 1280x720");

                // Xác minh ô trạng thái và dòng đang chọn không đè lên hoặc bị cắt bởi thanh cuộn dọc
                Region clippedContainer = (Region) table.lookup(".clipped-container");
                assertNotNull(clippedContainer, "TableView clipped-container must exist");
                Node selectedRow = table.lookup(".table-row-cell:filled:selected");
                assertNotNull(selectedRow, "Selected table row must exist");
                Bounds rowInTable = table.sceneToLocal(selectedRow.localToScene(selectedRow.getLayoutBounds()));
                Bounds vbarInTable = table.sceneToLocal(verticalBar.localToScene(verticalBar.getLayoutBounds()));
                assertTrue(
                        rowInTable.getMaxX() <= vbarInTable.getMinX() + 0.5,
                        "Selected row must stay left of vertical scrollbar: rowMaxX="
                                + rowInTable.getMaxX() + " > vbarMinX=" + vbarInTable.getMinX()
                );

                Node statusCell = null;
                for (Node cell : selectedRow.lookupAll(".table-cell")) {
                    if (cell instanceof Labeled labeled && "Đang hoạt động".equals(labeled.getText())) {
                        statusCell = cell;
                        break;
                    }
                }
                assertNotNull(statusCell, "Selected row status cell ('Đang hoạt động') must exist");
                Bounds statusInTable = table.sceneToLocal(statusCell.localToScene(statusCell.getLayoutBounds()));
                assertTrue(
                        statusInTable.getMaxX() <= vbarInTable.getMinX() + 0.5,
                        "Status cell must not overlap vertical scrollbar: statusMaxX="
                                + statusInTable.getMaxX() + " > vbarMinX=" + vbarInTable.getMinX()
                );

                // Xác minh hộp lọc Trình độ hiển thị trọn vẹn 'Trình độ: Tất cả' không cắt dấu ba chấm
                @SuppressWarnings("unchecked")
                ComboBox<String> levelFilterBox = (ComboBox<String>) root.lookup("#levelFilterBox");
                assertNotNull(levelFilterBox, "levelFilterBox must exist");
                ListCell<String> buttonCell = levelFilterBox.getButtonCell();
                assertNotNull(buttonCell, "levelFilterBox buttonCell must exist");
                assertEquals("Trình độ: Tất cả", buttonCell.getText());
                double textPrefWidth = buttonCell.prefWidth(-1);
                double buttonCellWidth = buttonCell.getWidth();
                assertTrue(
                        buttonCellWidth + 0.5 >= textPrefWidth,
                        "levelFilterBox buttonCell truncated 'Trình độ: Tất cả': actualWidth="
                                + buttonCellWidth + " < prefWidth=" + textPrefWidth
                );
                return null;
            });
        }
    }

    @Test
    void shouldFilterDisplayBadgeBulkClearLeechesAndOpenFromDeckDetailChip(@TempDir Path tempDir) throws Exception {
        Path dbPath = tempDir.resolve("card-browser-leech-ui.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            Deck deck = container.getDeckService().createDeck(
                    "JLPT N3 Leech Deck", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N3, "Core");
            container.getDeckService().updateDeckSettings(new DeckSettings(
                    deck.id(), 0.90, 36500, 20, 200, "1m,10m", "10m", false, 2, LeechAction.TAG_ONLY));

            Card leech1 = container.getCardService().createCard(
                    deck.id(), CardType.VOCABULARY, "曖昧", "あいまい", "mơ hồ", "na-adj",
                    ProficiencyLevel.JLPT_N3, null, null, List.of(), List.of());
            Card leech2 = container.getCardService().createCard(
                    deck.id(), CardType.VOCABULARY, "躊躇", "ちゅうちょ", "do dự", "noun",
                    ProficiencyLevel.JLPT_N3, null, null, List.of(), List.of());
            container.getCardService().createCard(
                    deck.id(), CardType.VOCABULARY, "普通", "ふつう", "bình thường", "noun",
                    ProficiencyLevel.JLPT_N4, null, null, List.of(), List.of());

            // Kích hoạt cờ leech thật qua ReviewService cho 2 thẻ
            Instant now = container.getClock().instant();
            Instant past = now.minus(Duration.ofDays(3));
            for (Card candidate : List.of(leech1, leech2)) {
                container.getReviewStateRepository().save(new ReviewState(
                        candidate.id(), CardState.REVIEW, 4.0, 6.0, null,
                        now.minus(Duration.ofHours(1)), past, 3.0, 2.0, 3, 1, past));
                container.getReviewService().submitReview(candidate.id(), ReviewRating.AGAIN, null, 900, now);
            }

            AtomicReference<MainShellController> shellRef = new AtomicReference<>();
            Parent root = runOnFxThread(() -> {
                container.getLocalizationManager().setLanguage("en");
                container.getThemeManager().setTheme("dark");
                MainShellController controller = new MainShellController(container);
                shellRef.set(controller);
                FXMLLoader loader = new FXMLLoader(
                        MainShellController.class.getResource("/fxml/main-shell.fxml"));
                loader.setControllerFactory(type -> controller);
                Parent loadedRoot = loader.load();
                Scene scene = new Scene(loadedRoot, 1280, 720);
                container.getThemeManager().registerScene(scene);
                controller.openDeckDetail(deck.id());
                return loadedRoot;
            });

            // Xác minh chip số lượng leech xuất hiện trên Deck Detail và nhấp vào sẽ mở Card Browser lọc sẵn leech
            waitUntil(() -> runOnFxThread(() -> {
                layoutRoot(root);
                Button chip = (Button) root.lookup("#deckDetailLeechChip");
                return chip != null && chip.isVisible() && "2 leeches".equals(chip.getText());
            }));

            runOnFxThread(() -> {
                Button chip = (Button) root.lookup("#deckDetailLeechChip");
                chip.fire();
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> {
                layoutRoot(root);
                TableView<?> table = (TableView<?>) root.lookup("#cardsTable");
                ToggleButton leechesToggle = (ToggleButton) root.lookup("#leechesOnlyToggleButton");
                return table != null
                        && leechesToggle != null
                        && leechesToggle.isSelected()
                        && table.getItems().size() == 2;
            }));

            // Xác minh huy hiệu leech trong khung xem trước và thao tác xóa cờ leech hàng loạt
            runOnFxThread(() -> {
                layoutRoot(root);
                Label previewLeechBadge = (Label) root.lookup("#previewLeechBadge");
                assertNotNull(previewLeechBadge, "Preview leech badge must be visible for leech card");
                assertEquals("Leech", previewLeechBadge.getText());

                @SuppressWarnings("unchecked")
                TableView<Card> table = (TableView<Card>) root.lookup("#cardsTable");
                table.getSelectionModel().selectAll();
                layoutRoot(root);

                Button clearLeechButton = (Button) root.lookup("#clearLeechButton");
                assertNotNull(clearLeechButton, "Bulk clear leech button must exist");
                assertTrue(clearLeechButton.isVisible(), "Clear leech button must be visible when leeches selected");
                assertTrue(clearLeechButton.getText().contains("2"));
                clearLeechButton.fire();
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> {
                layoutRoot(root);
                TableView<?> table = (TableView<?>) root.lookup("#cardsTable");
                return table != null && table.getItems().isEmpty();
            }));

            assertEquals(0, container.getCardService().countLeechesByDeck(deck.id()));
            // Quay lại Deck Detail: chip leech phải tự ẩn khi số leech bằng 0
            runOnFxThread(() -> {
                shellRef.get().openDeckDetail(deck.id());
                return null;
            });
            waitUntil(() -> runOnFxThread(() -> {
                layoutRoot(root);
                Button chip = (Button) root.lookup("#deckDetailLeechChip");
                Label title = (Label) root.lookup("#deckDetailTitleLabel");
                return title != null && "JLPT N3 Leech Deck".equals(title.getText())
                        && chip != null && !chip.isVisible();
            }));
        }
    }

    private static void layoutRoot(Parent root) {
        root.applyCss();
        root.layout();
        root.applyCss();
        root.layout();
    }

    private static void assertNodeNotClippedHorizontally(Node node, Region container, String label) {
        assertNotNull(node, label + " must exist");
        Bounds inContainer = container.sceneToLocal(node.localToScene(node.getLayoutBounds()));
        assertTrue(
                inContainer.getMinX() >= -0.5,
                label + " clipped on left edge: minX=" + inContainer.getMinX()
        );
        assertTrue(
                inContainer.getMaxX() <= container.getWidth() + 0.5,
                label + " clipped on right edge: maxX=" + inContainer.getMaxX()
                        + " > containerWidth=" + container.getWidth()
        );
    }

    private static ScrollBar findScrollBar(TableView<?> table, Orientation orientation) {
        for (Node node : table.lookupAll(".scroll-bar")) {
            if (node instanceof ScrollBar scrollBar && scrollBar.getOrientation() == orientation) {
                return scrollBar;
            }
        }
        return null;
    }

    private static boolean isHorizontalScrollBarVisible(TableView<?> table) {
        ScrollBar horizontalBar = findScrollBar(table, Orientation.HORIZONTAL);
        return horizontalBar != null && horizontalBar.isVisible();
    }

    private static double getTableViewportWidth(TableView<?> table) {
        Insets insets = table.getInsets();
        double horizontalInsets = insets != null ? insets.getLeft() + insets.getRight() : 0.0;
        ScrollBar verticalBar = findScrollBar(table, Orientation.VERTICAL);
        double verticalBarWidth = (verticalBar != null && verticalBar.isVisible()) ? verticalBar.getWidth() : 0.0;
        return table.getWidth() - horizontalInsets - verticalBarWidth;
    }

    private static double sumColumnWidths(TableView<?> table) {
        double sum = 0.0;
        for (TableColumn<?, ?> column : table.getColumns()) {
            sum += column.getWidth();
        }
        return sum;
    }

    private static void waitUntil(Callable<Boolean> condition) throws Exception {
        long deadline = System.currentTimeMillis() + 10_000L;
        while (System.currentTimeMillis() < deadline) {
            if (Boolean.TRUE.equals(condition.call())) {
                return;
            }
            Thread.sleep(40);
        }
        throw new AssertionError("Timed out waiting for UI view to populate");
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
