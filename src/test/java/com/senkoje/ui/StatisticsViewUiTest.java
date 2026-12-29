package com.senkoje.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.app.ApplicationContainer;
import com.senkoje.domain.fsrs.FsrsParameters;
import com.senkoje.domain.model.Card;
import com.senkoje.domain.model.CardState;
import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.DefinitionLanguage;
import com.senkoje.domain.model.FsrsParameterSet;
import com.senkoje.domain.model.FsrsParameterSet.Source;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.ReviewLog;
import com.senkoje.domain.model.ReviewRating;
import com.senkoje.domain.model.ReviewState;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.statistics.StatisticsPeriod;
import com.senkoje.infrastructure.config.AppDataPathResolver;
import com.senkoje.presentation.controller.MainShellController;
import com.senkoje.presentation.controller.StatisticsController.DeckFilterOption;
import com.senkoje.presentation.navigation.NavigationSection;
import com.senkoje.presentation.theme.ThemeManager;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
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
import javafx.scene.chart.BarChart;
import javafx.scene.chart.StackedBarChart;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Kiểm thử giao diện JavaFX cho màn hình Thống kê FSRS-6 (StatisticsController):
 * xác minh điều hướng thanh bên, trạng thái trống khi chưa có lượt ôn tập, lọc bộ thẻ và khoảng thời gian,
 * cô lập ngôn ngữ đang học JA/EN, chuyển đổi trực tiếp Dark/Light và vi/en, hiển thị số thẻ khó nhớ thực tế
 * và giới hạn bố cục 1280x720 không tràn ngang.
 */
class StatisticsViewUiTest {

    private static final ZoneId VIETNAM_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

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
    void shouldRenderEmptyStateWhenNoReviewsExistWhileKeepingFiltersUsable(@TempDir Path tempDir) throws Exception {
        LocalDate today = LocalDate.of(2026, 11, 22);
        Instant asOf = today.atTime(10, 0).atZone(VIETNAM_ZONE).toInstant();
        Clock fixedClock = Clock.fixed(asOf, VIETNAM_ZONE);

        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                tempDir.resolve("statistics-empty-ui.db"), new AppDataPathResolver(), fixedClock)) {
            container.getDeckService().createDeck(
                    "JLPT N5 Starter", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, "Empty");

            LoadedShell shell = bootShellAt1280x720(container);

            runOnFxThread(() -> {
                Button navStatisticsButton = (Button) shell.root().lookup("#navStatisticsButton");
                assertNotNull(navStatisticsButton, "navStatisticsButton must exist in sidebar");
                navStatisticsButton.fire();
                assertEquals(NavigationSection.STATISTICS, shell.controller().getActiveSection());
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> {
                shell.root().applyCss();
                shell.root().layout();
                Node emptyBox = shell.root().lookup("#emptyStateBox");
                return emptyBox != null && emptyBox.isVisible();
            }));

            runOnFxThread(() -> {
                Node emptyBox = shell.root().lookup("#emptyStateBox");
                Node contentBox = shell.root().lookup("#contentBox");
                Node filterToolbar = shell.root().lookup("#filterToolbar");
                assertNotNull(emptyBox);
                assertNotNull(contentBox);
                assertNotNull(filterToolbar);
                assertTrue(emptyBox.isVisible() && emptyBox.isManaged());
                assertFalse(contentBox.isVisible());
                assertTrue(filterToolbar.isVisible() && !filterToolbar.isDisabled());
                return null;
            });
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldFilterByDeckPeriodLanguageSwitchThemeLocaleAndFit1280x720Bounds(@TempDir Path tempDir)
            throws Exception {
        LocalDate today = LocalDate.of(2026, 11, 22);
        Instant asOf = today.atTime(10, 0).atZone(VIETNAM_ZONE).toInstant();
        Clock fixedClock = Clock.fixed(asOf, VIETNAM_ZONE);

        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                tempDir.resolve("statistics-seeded-ui.db"), new AppDataPathResolver(), fixedClock)) {
            Deck jaDeck1 = container.getDeckService().createDeck(
                    "JLPT N5 Core", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, "Core");
            Deck jaDeck2 = container.getDeckService().createDeck(
                    "JLPT N4 Verbs", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N4, "Verbs");
            Deck enDeck = container.getDeckService().createDeck(
                    "CEFR B1 Idioms", TargetLanguage.EN, DefinitionLanguage.VI, ProficiencyLevel.CEFR_B1, "Idioms");

            Card jaNew = createCard(container, jaDeck1.id(), "水", "みず", "nước");
            Card jaLearning = createCard(container, jaDeck1.id(), "火", "ひ", "lửa");
            Card jaRelearning = createCard(container, jaDeck1.id(), "木", "き", "cây");
            Card jaYoung = createCard(container, jaDeck1.id(), "金", "きん", "vàng");
            Card jaMature = createCard(container, jaDeck1.id(), "土", "つち", "đất");
            Card jaSuspended = createCard(container, jaDeck1.id(), "日", "ひ", "mặt trời");
            Card jaDeck2Card = createCard(container, jaDeck2.id(), "食べる", "たべる", "ăn");
            Card enCard = createCard(container, enDeck.id(), "break the ice", null, "phá băng");

            container.getCardService().suspendCard(jaSuspended.id());
            flagAsLeech(container, jaRelearning, asOf.minusSeconds(3600));
            flagAsLeech(container, jaSuspended, asOf.minusSeconds(1800));
            flagAsLeech(container, enCard, asOf.minusSeconds(900));

            saveState(container, jaLearning.id(), CardState.LEARNING, 0.9, 6.3, 0,
                    today.atTime(15, 0).atZone(VIETNAM_ZONE).toInstant(), asOf.minusSeconds(1800), 0.1);
            saveState(container, jaRelearning.id(), CardState.RELEARNING, 2.2, 8.6, 0,
                    today.minusDays(1).atTime(9, 0).atZone(VIETNAM_ZONE).toInstant(),
                    today.minusDays(1).atTime(8, 0).atZone(VIETNAM_ZONE).toInstant(), 0.02);
            saveState(container, jaYoung.id(), CardState.REVIEW, 12.0, 4.4, null,
                    today.plusDays(2).atTime(8, 0).atZone(VIETNAM_ZONE).toInstant(),
                    today.minusDays(4).atTime(8, 0).atZone(VIETNAM_ZONE).toInstant(), 12.0);
            saveState(container, jaMature.id(), CardState.REVIEW, 48.0, 2.6, null,
                    today.plusDays(6).atTime(8, 0).atZone(VIETNAM_ZONE).toInstant(),
                    today.minusDays(6).atTime(8, 0).atZone(VIETNAM_ZONE).toInstant(), 48.0);
            saveState(container, jaDeck2Card.id(), CardState.REVIEW, 30.0, 3.2, null,
                    today.plusDays(10).atTime(8, 0).atZone(VIETNAM_ZONE).toInstant(),
                    today.minusDays(3).atTime(8, 0).atZone(VIETNAM_ZONE).toInstant(), 30.0);
            saveState(container, enCard.id(), CardState.REVIEW, 15.0, 5.1, null,
                    today.plusDays(1).atTime(9, 0).atZone(VIETNAM_ZONE).toInstant(),
                    today.minusDays(2).atTime(9, 0).atZone(VIETNAM_ZONE).toInstant(), 15.0);

            // Lượt ôn cho JA Deck 1 (3 lượt trong 7 ngày gần nhất, 1 lượt cách đây 15 ngày -> tổng 4 lượt trong 30 ngày)
            appendLog(container, jaYoung.id(), ReviewRating.GOOD,
                    today.minusDays(15).atTime(9, 0).atZone(VIETNAM_ZONE).toInstant(), 5000,
                    CardState.REVIEW, CardState.REVIEW, 8.0, 12.0);
            appendLog(container, jaYoung.id(), ReviewRating.AGAIN,
                    today.minusDays(3).atTime(9, 0).atZone(VIETNAM_ZONE).toInstant(), 4000,
                    CardState.REVIEW, CardState.RELEARNING, 10.0, 2.0);
            appendLog(container, jaMature.id(), ReviewRating.GOOD,
                    today.minusDays(1).atTime(9, 0).atZone(VIETNAM_ZONE).toInstant(), 3000,
                    CardState.REVIEW, CardState.REVIEW, 35.0, 48.0);
            appendLog(container, jaLearning.id(), ReviewRating.GOOD,
                    today.atTime(9, 0).atZone(VIETNAM_ZONE).toInstant(), 2000,
                    CardState.LEARNING, CardState.REVIEW, 0.9, 2.5);

            // Lượt ôn cho JA Deck 2 (1 lượt trong 7 ngày gần nhất -> tổng JA 30 ngày = 5 lượt)
            appendLog(container, jaDeck2Card.id(), ReviewRating.EASY,
                    today.atTime(9, 30).atZone(VIETNAM_ZONE).toInstant(), 3500,
                    CardState.REVIEW, CardState.REVIEW, 25.0, 35.0);

            // Lượt ôn cho EN Deck (2 lượt trong 7 ngày gần nhất)
            appendLog(container, enCard.id(), ReviewRating.GOOD,
                    today.minusDays(2).atTime(11, 0).atZone(VIETNAM_ZONE).toInstant(), 4500,
                    CardState.REVIEW, CardState.REVIEW, 12.0, 15.0);
            appendLog(container, enCard.id(), ReviewRating.HARD,
                    today.atTime(9, 15).atZone(VIETNAM_ZONE).toInstant(), 5500,
                    CardState.REVIEW, CardState.REVIEW, 15.0, 18.0);

            LoadedShell shell = bootShellAt1280x720(container);
            runOnFxThread(() -> {
                shell.controller().navigateTo(NavigationSection.STATISTICS);
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> {
                shell.root().applyCss();
                shell.root().layout();
                Label reviewsValue = (Label) shell.root().lookup("#reviewsCountValue");
                Node contentBox = shell.root().lookup("#contentBox");
                return contentBox != null && contentBox.isVisible()
                        && reviewsValue != null && "5".equals(reviewsValue.getText());
            }));

            // 1. Xác minh KPI (bao gồm số thẻ khó nhớ thực tế = 2 của JA), biểu đồ và tính không có animation
            runOnFxThread(() -> {
                Parent root = shell.root();
                assertEquals("5", ((Label) root.lookup("#reviewsCountValue")).getText());
                assertEquals("2", ((Label) root.lookup("#leechCountValue")).getText());
                assertEquals("75.0%", ((Label) root.lookup("#overallRetentionValue")).getText());
                assertEquals(
                        FsrsParameters.DEFAULT_PARAMETER_VERSION,
                        ((Label) root.lookup("#activeParameterVersionValue")).getText()
                );

                ComboBox<DeckFilterOption> deckBox =
                        (ComboBox<DeckFilterOption>) root.lookup("#deckFilterComboBox");
                // Bộ lọc bộ thẻ chỉ chứa "Tất cả bộ thẻ" + 2 bộ JA, tuyệt đối không rò rỉ bộ EN
                assertEquals(3, deckBox.getItems().size());
                assertTrue(deckBox.getItems().stream().noneMatch(o -> "CEFR B1 Idioms".equals(o.title())));

                StackedBarChart<String, Number> forecastChart =
                        (StackedBarChart<String, Number>) root.lookup("#dueForecastChart");
                BarChart<String, Number> activityChart =
                        (BarChart<String, Number>) root.lookup("#reviewActivityChart");
                BarChart<String, Number> stabilityChart =
                        (BarChart<String, Number>) root.lookup("#stabilityChart");
                BarChart<String, Number> difficultyChart =
                        (BarChart<String, Number>) root.lookup("#difficultyChart");
                BarChart<String, Number> retrievabilityChart =
                        (BarChart<String, Number>) root.lookup("#retrievabilityChart");

                assertFalse(forecastChart.getAnimated());
                assertFalse(activityChart.getAnimated());
                assertFalse(stabilityChart.getAnimated());
                assertFalse(difficultyChart.getAnimated());
                assertFalse(retrievabilityChart.getAnimated());

                assertEquals(2, forecastChart.getData().size());
                assertEquals(30, forecastChart.getData().get(0).getData().size());
                assertEquals(30, activityChart.getData().get(0).getData().size());
                assertEquals(7, stabilityChart.getData().get(0).getData().size());
                assertEquals(9, difficultyChart.getData().get(0).getData().size());
                assertEquals(10, retrievabilityChart.getData().get(0).getData().size());

                GridPane maturityLegendGrid = (GridPane) root.lookup("#maturityLegendGrid");
                assertEquals(6, maturityLegendGrid.getChildren().size());

                // Xác minh thanh phân bổ trưởng thành có chiều cao thực dương để các đoạn màu hiển thị rõ ràng
                Node matureSegment = root.lookup("#maturityMatureSegment");
                assertNotNull(matureSegment);
                assertTrue(matureSegment.isVisible());
                assertTrue(matureSegment.getBoundsInLocal().getHeight() >= 16.0,
                        "Maturity segment height must be visible (>= 16px), actual="
                                + matureSegment.getBoundsInLocal().getHeight());
                return null;
            });

            // 2. Kiểm tra lọc theo khoảng thời gian LAST_7_DAYS (JA giảm từ 5 xuống 4 lượt vì loại lượt ngày -15)
            runOnFxThread(() -> {
                ComboBox<StatisticsPeriod> periodBox =
                        (ComboBox<StatisticsPeriod>) shell.root().lookup("#periodFilterComboBox");
                periodBox.setValue(StatisticsPeriod.LAST_7_DAYS);
                return null;
            });
            waitUntil(() -> runOnFxThread(() -> {
                Label reviewsValue = (Label) shell.root().lookup("#reviewsCountValue");
                return reviewsValue != null && "4".equals(reviewsValue.getText());
            }));

            // 3. Kiểm tra lọc theo bộ thẻ cụ thể (JA Deck 2 -> 1 lượt ôn, 0 thẻ khó nhớ)
            runOnFxThread(() -> {
                ComboBox<DeckFilterOption> deckBox =
                        (ComboBox<DeckFilterOption>) shell.root().lookup("#deckFilterComboBox");
                DeckFilterOption deck2Option = deckBox.getItems().stream()
                        .filter(o -> jaDeck2.id().equals(o.deckId()))
                        .findFirst()
                        .orElseThrow();
                deckBox.setValue(deck2Option);
                return null;
            });
            waitUntil(() -> runOnFxThread(() -> {
                Label reviewsValue = (Label) shell.root().lookup("#reviewsCountValue");
                Label leechValue = (Label) shell.root().lookup("#leechCountValue");
                return reviewsValue != null && "1".equals(reviewsValue.getText())
                        && leechValue != null && "0".equals(leechValue.getText());
            }));

            // 4. Kích hoạt bộ tham số FSRS-6 cá nhân hóa cho JA -> kiểm tra KPI cập nhật ngay và cô lập với EN
            double[] customJaWeights = FsrsParameters.defaults().weightsCopy();
            customJaWeights[20] = 0.25;
            FsrsParameterSet savedJaParams = container.getFsrsParameterSetRepository().insert(new FsrsParameterSet(
                    null,
                    TargetLanguage.JA,
                    "fsrs-6-user-ja-20261122100000",
                    customJaWeights,
                    Source.OPTIMIZED,
                    1250,
                    130,
                    0.47,
                    0.41,
                    0.06,
                    0.04,
                    false,
                    asOf
            ));
            container.getFsrsOptimizationService().activate(savedJaParams.id());
            runOnFxThread(() -> {
                ((Button) shell.root().lookup("#refreshButton")).fire();
                return null;
            });
            waitUntil(() -> runOnFxThread(() -> {
                Label paramLabel = (Label) shell.root().lookup("#activeParameterVersionValue");
                return paramLabel != null && "fsrs-6-user-ja-20261122100000".equals(paramLabel.getText());
            }));

            // 5. Kiểm tra chuyển ngôn ngữ đang học JA -> EN: tự làm mới sang bộ EN (2 lượt ôn, 1 thẻ khó nhớ, tham số mặc định)
            runOnFxThread(() -> {
                container.getAppSettingsService().setLearningLanguage(TargetLanguage.EN);
                return null;
            });
            waitUntil(() -> runOnFxThread(() -> {
                Label reviewsValue = (Label) shell.root().lookup("#reviewsCountValue");
                Label leechValue = (Label) shell.root().lookup("#leechCountValue");
                Label paramLabel = (Label) shell.root().lookup("#activeParameterVersionValue");
                ComboBox<DeckFilterOption> deckBox =
                        (ComboBox<DeckFilterOption>) shell.root().lookup("#deckFilterComboBox");
                return reviewsValue != null && "2".equals(reviewsValue.getText())
                        && leechValue != null && "1".equals(leechValue.getText())
                        && paramLabel != null && FsrsParameters.DEFAULT_PARAMETER_VERSION.equals(paramLabel.getText())
                        && deckBox.getItems().size() == 2
                        && deckBox.getValue().isAllDecks();
            }));

            // Chuyển lại JA để kiểm tra toàn bộ bố cục 1280x720 với dữ liệu đầy đủ và mã tham số dài ở cả Dark/Light và vi/en
            runOnFxThread(() -> {
                container.getAppSettingsService().setLearningLanguage(TargetLanguage.JA);
                ComboBox<StatisticsPeriod> periodBox =
                        (ComboBox<StatisticsPeriod>) shell.root().lookup("#periodFilterComboBox");
                periodBox.setValue(StatisticsPeriod.LAST_30_DAYS);
                return null;
            });
            waitUntil(() -> runOnFxThread(() -> {
                Label reviewsValue = (Label) shell.root().lookup("#reviewsCountValue");
                Label paramLabel = (Label) shell.root().lookup("#activeParameterVersionValue");
                return reviewsValue != null && "5".equals(reviewsValue.getText())
                        && paramLabel != null && "fsrs-6-user-ja-20261122100000".equals(paramLabel.getText());
            }));

            // 5. Xác minh chuyển đổi chủ đề Dark/Light, chuyển đổi ngôn ngữ vi/en và giới hạn bố cục 1280x720
            for (String theme : List.of("dark", "light")) {
                for (String lang : List.of("vi", "en")) {
                    runOnFxThread(() -> {
                        container.getThemeManager().setTheme(theme);
                        container.getLocalizationManager().setLanguage(lang);
                        shell.root().applyCss();
                        shell.root().layout();
                        shell.root().applyCss();
                        shell.root().layout();

                        String expectedSheet = "dark".equals(theme)
                                ? ThemeManager.DARK_THEME_STYLESHEET
                                : ThemeManager.LIGHT_THEME_STYLESHEET;
                        assertTrue(shell.scene().getStylesheets().stream()
                                .anyMatch(url -> url.endsWith(expectedSheet)));

                        Label title = (Label) shell.root().lookup("#titleLabel");
                        assertEquals("vi".equals(lang) ? "Thống kê FSRS-6" : "FSRS-6 Statistics", title.getText());

                        ComboBox<DeckFilterOption> deckBox =
                                (ComboBox<DeckFilterOption>) shell.root().lookup("#deckFilterComboBox");
                        assertEquals(
                                "vi".equals(lang) ? "Tất cả bộ thẻ" : "All decks",
                                deckBox.getButtonCell().getText()
                        );

                        ComboBox<StatisticsPeriod> periodBox =
                                (ComboBox<StatisticsPeriod>) shell.root().lookup("#periodFilterComboBox");
                        assertEquals(
                                "vi".equals(lang) ? "30 ngày qua" : "Last 30 days",
                                periodBox.getButtonCell().getText()
                        );

                        // Xác minh chỉ có đúng 1 ScrollPane duy nhất (không lồng ScrollPane) và không tràn ngang ở 1280x720
                        ScrollPane scrollPane = (ScrollPane) shell.root().lookup("#statisticsScrollPane");
                        assertNotNull(scrollPane);
                        assertEquals(ScrollPane.ScrollBarPolicy.NEVER, scrollPane.getHbarPolicy());
                        Set<Node> nestedScrollPanes = scrollPane.getContent().lookupAll(".scroll-pane");
                        assertTrue(nestedScrollPanes.isEmpty(), "Must not nest ScrollPanes inside Statistics view");

                        Bounds viewportBounds = scrollPane.getViewportBounds();
                        double contentWidth = scrollPane.getContent().getBoundsInLocal().getWidth();
                        assertTrue(
                                contentWidth <= viewportBounds.getWidth() + 1.5,
                                "Horizontal overflow detected for theme=" + theme + ", lang=" + lang
                                        + ": contentWidth=" + contentWidth
                                        + " > viewportWidth=" + viewportBounds.getWidth()
                        );

                        // Xác minh 6 thẻ KPI nằm trên cùng 1 hàng ngang với chiều rộng đồng đều và không cắt nhãn
                        Set<Node> metricCards = shell.root().lookupAll("#kpiGrid .metric-card");
                        assertEquals(6, metricCards.size());
                        Label activeParamVersionLabel = (Label) shell.root().lookup("#activeParameterVersionValue");
                        assertNotNull(activeParamVersionLabel);
                        assertEquals("fsrs-6-user-ja-20261122100000", activeParamVersionLabel.getText());
                        assertTrue(
                                activeParamVersionLabel.getWidth() + 0.5 >= activeParamVersionLabel.prefWidth(-1),
                                "Active parameter version label truncated in theme=" + theme + ", lang=" + lang
                        );
                        List<VBox> cards = new ArrayList<>();
                        for (Node node : metricCards) {
                            cards.add((VBox) node);
                        }
                        double firstMinY = cards.getFirst().localToScene(cards.getFirst().getBoundsInLocal()).getMinY();
                        double firstWidth = cards.getFirst().getWidth();
                        for (VBox cardBox : cards) {
                            Bounds bounds = cardBox.localToScene(cardBox.getBoundsInLocal());
                            assertTrue(Math.abs(bounds.getMinY() - firstMinY) <= 2.0,
                                    "KPI card wrapped in theme=" + theme + ", lang=" + lang);
                            assertTrue(Math.abs(cardBox.getWidth() - firstWidth) <= 3.0,
                                    "KPI card width uneven in theme=" + theme + ", lang=" + lang);
                            for (Node child : cardBox.getChildren()) {
                                if (child instanceof Label label && label.isVisible()) {
                                    assertTrue(
                                            label.getWidth() + 0.5 >= label.prefWidth(-1),
                                            "KPI label truncated in theme=" + theme + ", lang=" + lang
                                                    + ": '" + label.getText() + "'"
                                    );
                                }
                            }
                        }
                        return null;
                    });
                }
            }
        }
    }

    private static LoadedShell bootShellAt1280x720(ApplicationContainer container) throws Exception {
        return runOnFxThread(() -> {
            container.getThemeManager().setTheme("dark");
            container.getLocalizationManager().setLanguage("vi");
            MainShellController controller = new MainShellController(container);
            FXMLLoader loader = new FXMLLoader(MainShellController.class.getResource("/fxml/main-shell.fxml"));
            loader.setControllerFactory(type -> controller);
            Parent root = loader.load();
            Scene scene = new Scene(root, 1280, 720);
            container.getThemeManager().registerScene(scene);
            root.applyCss();
            root.layout();
            return new LoadedShell(root, scene, controller);
        });
    }

    private static Card createCard(
            ApplicationContainer container,
            long deckId,
            String term,
            String reading,
            String meaning
    ) {
        return container.getCardService().createCard(
                deckId,
                CardType.VOCABULARY,
                term,
                reading,
                meaning,
                "noun",
                ProficiencyLevel.JLPT_N5,
                null,
                null,
                List.of(),
                List.of()
        );
    }

    private static void flagAsLeech(ApplicationContainer container, Card card, Instant flaggedAt) {
        Card reloaded = container.getCardRepository().findById(card.id()).orElseThrow();
        container.getCardRepository().update(reloaded.withLeechFlaggedAt(Optional.of(flaggedAt)));
    }

    private static void saveState(
            ApplicationContainer container,
            long cardId,
            CardState state,
            double stability,
            double difficulty,
            Integer step,
            Instant dueAt,
            Instant lastReviewedAt,
            double scheduledDays
    ) {
        container.getReviewStateRepository().save(new ReviewState(
                cardId,
                state,
                stability,
                difficulty,
                step,
                dueAt,
                lastReviewedAt,
                scheduledDays,
                1.0,
                3,
                0,
                lastReviewedAt
        ));
    }

    private static void appendLog(
            ApplicationContainer container,
            long cardId,
            ReviewRating rating,
            Instant reviewedAt,
            Integer responseTimeMs,
            CardState previousState,
            CardState nextState,
            double previousStability,
            double nextStability
    ) {
        container.getReviewLogRepository().append(new ReviewLog(
                null,
                cardId,
                null,
                rating,
                reviewedAt,
                responseTimeMs,
                previousState,
                nextState,
                previousStability,
                nextStability,
                5.0,
                5.0,
                1.0,
                nextStability,
                FsrsParameters.ALGORITHM_VERSION,
                FsrsParameters.DEFAULT_PARAMETER_VERSION
        ));
    }

    private static void waitUntil(Callable<Boolean> condition) throws Exception {
        long deadline = System.currentTimeMillis() + 10_000L;
        while (System.currentTimeMillis() < deadline) {
            if (Boolean.TRUE.equals(condition.call())) {
                return;
            }
            Thread.sleep(40);
        }
        throw new AssertionError("Timed out waiting for Statistics view condition");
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

    private record LoadedShell(Parent root, Scene scene, MainShellController controller) {
    }
}
