package com.senkoje.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.app.ApplicationContainer;
import com.senkoje.application.service.AppSettingsService;
import com.senkoje.application.service.CardService;
import com.senkoje.application.service.DeckService;
import com.senkoje.application.service.FsrsOptimizationService;
import com.senkoje.application.service.FsrsSchedulerProvider;
import com.senkoje.domain.fsrs.FsrsMath;
import com.senkoje.domain.fsrs.FsrsMemoryState;
import com.senkoje.domain.fsrs.FsrsParameters;
import com.senkoje.domain.fsrs.optimizer.FsrsOptimizer;
import com.senkoje.domain.fsrs.optimizer.ReviewHistoryItem;
import com.senkoje.domain.model.Card;
import com.senkoje.domain.model.CardState;
import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.DefinitionLanguage;
import com.senkoje.domain.model.FsrsParameterSet;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.ReviewLog;
import com.senkoje.domain.model.ReviewRating;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.repository.FsrsParameterSetRepository;
import com.senkoje.domain.service.CardValidator;
import com.senkoje.domain.service.DeckSettingsValidator;
import com.senkoje.domain.service.DeckValidator;
import com.senkoje.infrastructure.config.AppDataPathResolver;
import com.senkoje.persistence.migration.DatabaseMigrator;
import com.senkoje.persistence.repository.SqliteAppSettingRepository;
import com.senkoje.persistence.repository.SqliteCardRepository;
import com.senkoje.persistence.repository.SqliteDeckRepository;
import com.senkoje.persistence.repository.SqliteFsrsParameterSetRepository;
import com.senkoje.persistence.repository.SqliteReviewLogRepository;
import com.senkoje.persistence.sqlite.SqliteConnectionManager;
import com.senkoje.presentation.controller.MainShellController;
import com.senkoje.presentation.controller.SettingsController;
import com.senkoje.presentation.i18n.LocalizationManager;
import com.senkoje.presentation.navigation.NavigationSection;
import com.senkoje.presentation.theme.ThemeManager;
import com.senkoje.presentation.util.BackgroundTaskExecutor;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Kiểm thử giao diện JavaFX cho mục Cá nhân hóa FSRS-6 trong SettingsController:
 * xác minh trạng thái thiếu dữ liệu, chạy tối ưu hóa trên luồng nền kèm tiến độ và hủy hợp tác,
 * thẻ kết quả (chấp nhận và từ chối), xác nhận kích hoạt, bỏ qua, lịch sử 10 bản ghi,
 * khôi phục mặc định, chuyển đổi Dark/Light và vi/en và giới hạn bố cục 1280x720.
 */
class SettingsFsrsPersonalizationUiTest {

    private static final ZoneId VIETNAM_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private static final double[] SYNTHETIC_TRUE_WEIGHTS = {
            0.08, 0.45, 0.90, 3.20,
            7.40, 1.15, 2.20, 0.08,
            1.15, 0.35, 0.55, 0.85,
            0.12, 0.38, 1.10, 0.45,
            1.50, 0.40, 0.15, 0.10,
            0.42
    };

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
    void shouldShowInsufficientDataStateAndFit1280x720InBothThemesAndLocales(@TempDir Path tempDir) throws Exception {
        Instant baseTime = Instant.parse("2026-06-15T08:00:00Z");
        Clock fixedClock = Clock.fixed(baseTime, VIETNAM_ZONE);

        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                tempDir.resolve("settings-fsrs-empty.db"), new AppDataPathResolver(), fixedClock)) {
            LoadedShell shell = bootShellAt1280x720(container);

            runOnFxThread(() -> {
                shell.controller().navigateTo(NavigationSection.SETTINGS);
                ToggleButton srsTab = (ToggleButton) shell.root().lookup("#srsTabButton");
                assertNotNull(srsTab);
                srsTab.fire();
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> {
                shell.root().applyCss();
                shell.root().layout();
                Label eligibility = (Label) shell.root().lookup("#fsrsEligibilityValue");
                return eligibility != null && eligibility.getText() != null && !eligibility.getText().isBlank();
            }));

            for (String theme : List.of("dark", "light")) {
                for (String lang : List.of("vi", "en")) {
                    runOnFxThread(() -> {
                        container.getThemeManager().setTheme(theme);
                        container.getLocalizationManager().setLanguage(lang);
                        shell.root().applyCss();
                        shell.root().layout();
                        shell.root().applyCss();
                        shell.root().layout();

                        VBox section = (VBox) shell.root().lookup("#fsrsPersonalizationSection");
                        assertNotNull(section);
                        assertTrue(section.isVisible() && section.isManaged());

                        Label activeVersion = (Label) shell.root().lookup("#fsrsActiveVersionValue");
                        Button optimizeBtn = (Button) shell.root().lookup("#optimizeFsrsButton");
                        Button resetBtn = (Button) shell.root().lookup("#resetFsrsParametersButton");
                        Label historyEmpty = (Label) shell.root().lookup("#fsrsHistoryEmptyLabel");
                        assertEquals(FsrsParameters.DEFAULT_PARAMETER_VERSION, activeVersion.getText());
                        assertTrue(optimizeBtn.isDisabled(), "Optimize button must be disabled when data is insufficient");
                        assertTrue(resetBtn.isDisabled(), "Reset button must be disabled when defaults are active");
                        assertTrue(historyEmpty.isVisible());

                        // Kiểm tra không có thanh cuộn lồng và không tràn ngang ở 1280x720 với thanh bên 232px
                        ScrollPane scrollPane = (ScrollPane) shell.root().lookup("#settingsScrollPane");
                        assertNotNull(scrollPane);
                        assertEquals(ScrollPane.ScrollBarPolicy.NEVER, scrollPane.getHbarPolicy());
                        Set<Node> nestedScrollPanes = scrollPane.getContent().lookupAll(".scroll-pane");
                        assertTrue(nestedScrollPanes.isEmpty(), "Must not nest ScrollPanes in Settings view");

                        Bounds viewportBounds = scrollPane.getViewportBounds();
                        double contentWidth = scrollPane.getContent().getBoundsInLocal().getWidth();
                        assertTrue(
                                contentWidth <= viewportBounds.getWidth() + 1.5,
                                "Horizontal overflow in Settings for theme=" + theme + ", lang=" + lang
                                        + ": contentWidth=" + contentWidth
                                        + " > viewportWidth=" + viewportBounds.getWidth()
                        );
                        return null;
                    });
                }
            }
        }
    }

    @Test
    void shouldOptimizeDiscardApplyRollbackAndResetWithConfirmation(@TempDir Path tempDir) throws Exception {
        Path dbPath = tempDir.resolve("settings-fsrs-workflow.db");
        Instant baseTime = Instant.parse("2026-06-20T09:00:00Z");
        Clock fixedClock = Clock.fixed(baseTime, ZoneOffset.UTC);

        SqliteConnectionManager manager = new SqliteConnectionManager(dbPath);
        new DatabaseMigrator(manager).migrate();

        AppSettingsService settingsService = new AppSettingsService(new SqliteAppSettingRepository(manager), fixedClock);
        SqliteDeckRepository deckRepo = new SqliteDeckRepository(manager);
        SqliteCardRepository cardRepo = new SqliteCardRepository(manager);
        SqliteReviewLogRepository logRepo = new SqliteReviewLogRepository(manager);
        SqliteFsrsParameterSetRepository paramRepo = new SqliteFsrsParameterSetRepository(manager);
        FsrsSchedulerProvider schedulerProvider = new FsrsSchedulerProvider(paramRepo, fixedClock);

        DeckService deckService = new DeckService(deckRepo, new DeckValidator(), new DeckSettingsValidator(), fixedClock);
        CardService cardService = new CardService(cardRepo, new CardValidator(), fixedClock);
        Deck jaDeck = deckService.createDeck(
                "JA Personalize", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N4, null);

        seedSyntheticHistory(
                cardService, logRepo, jaDeck.id(), FsrsParameters.of("synthetic", SYNTHETIC_TRUE_WEIGHTS),
                baseTime, 120, 9, 101L
        );

        FsrsOptimizer.Config fastConfig = new FsrsOptimizer.Config(
                5, 256, 0.04, 1e-4, 42L, 0.20, 500, 50, 0.01);
        FsrsOptimizationService optimizationService = new FsrsOptimizationService(
                paramRepo, schedulerProvider, new FsrsOptimizer(fastConfig), fixedClock);

        LocalizationManager localizationManager = new LocalizationManager(settingsService);
        ThemeManager themeManager = new ThemeManager(settingsService);
        AtomicBoolean allowConfirm = new AtomicBoolean(false);
        AtomicInteger confirmCalls = new AtomicInteger(0);

        try (BackgroundTaskExecutor executor = new BackgroundTaskExecutor()) {
            SettingsController controller = new SettingsController(
                    settingsService, null, optimizationService, localizationManager, themeManager, executor, dbPath);
            controller.setConfirmationHandler((title, message) -> {
                confirmCalls.incrementAndGet();
                return allowConfirm.get();
            });

            Scene scene = runOnFxThread(() -> {
                FXMLLoader loader = new FXMLLoader(SettingsController.class.getResource("/fxml/settings-view.fxml"));
                loader.setControllerFactory(type -> controller);
                Parent root = loader.load();
                Scene created = new Scene(root, 1048, 720);
                themeManager.registerScene(created);
                root.applyCss();
                root.layout();
                controller.refresh();
                ((ToggleButton) root.lookup("#srsTabButton")).fire();
                return created;
            });

            // Chờ tải dữ liệu đủ điều kiện xong -> nút Tối ưu ngay phải khả dụng
            waitUntil(() -> runOnFxThread(() -> {
                Button optimizeBtn = (Button) scene.getRoot().lookup("#optimizeFsrsButton");
                return optimizeBtn != null && !optimizeBtn.isDisabled();
            }));

            // 1. Chạy tối ưu lần 1 -> hiển thị thẻ kết quả và lưu bản ghi chưa kích hoạt vào lịch sử
            runOnFxThread(() -> {
                ((Button) scene.getRoot().lookup("#optimizeFsrsButton")).fire();
                return null;
            });
            waitUntil(() -> runOnFxThread(() -> {
                VBox resultCard = (VBox) scene.getRoot().lookup("#fsrsOptimizeResultCard");
                VBox historyList = (VBox) scene.getRoot().lookup("#fsrsHistoryListContainer");
                return resultCard != null && resultCard.isVisible()
                        && historyList != null && historyList.getChildren().size() == 1;
            }));

            // 2. Nhấn Bỏ qua (Discard) -> đóng thẻ kết quả nhưng giữ nguyên bản ghi chưa kích hoạt trong lịch sử
            runOnFxThread(() -> {
                ((Button) scene.getRoot().lookup("#discardOptimizedFsrsButton")).fire();
                assertFalse(scene.getRoot().lookup("#fsrsOptimizeResultCard").isVisible());
                VBox historyList = (VBox) scene.getRoot().lookup("#fsrsHistoryListContainer");
                assertEquals(1, historyList.getChildren().size());
                assertEquals(FsrsParameters.DEFAULT_PARAMETER_VERSION,
                        ((Label) scene.getRoot().lookup("#fsrsActiveVersionValue")).getText());
                return null;
            });

            // 3. Chạy tối ưu lần 2 -> nhấn Áp dụng nhưng từ chối xác nhận -> KHÔNG kích hoạt
            runOnFxThread(() -> {
                ((Button) scene.getRoot().lookup("#optimizeFsrsButton")).fire();
                return null;
            });
            waitUntil(() -> runOnFxThread(() -> {
                VBox resultCard = (VBox) scene.getRoot().lookup("#fsrsOptimizeResultCard");
                VBox historyList = (VBox) scene.getRoot().lookup("#fsrsHistoryListContainer");
                return resultCard != null && resultCard.isVisible()
                        && historyList != null && historyList.getChildren().size() == 2;
            }));

            allowConfirm.set(false);
            runOnFxThread(() -> {
                Button applyBtn = (Button) scene.getRoot().lookup("#applyOptimizedFsrsButton");
                assertFalse(applyBtn.isDisabled());
                applyBtn.fire();
                assertEquals(1, confirmCalls.get());
                assertEquals(FsrsParameters.DEFAULT_PARAMETER_VERSION,
                        schedulerProvider.getActiveParameterVersion(TargetLanguage.JA));
                return null;
            });

            // 4. Đồng ý xác nhận Áp dụng -> kích hoạt bộ tham số lần 2 (-2), cập nhật ngay không cần khởi động lại
            allowConfirm.set(true);
            runOnFxThread(() -> {
                ((Button) scene.getRoot().lookup("#applyOptimizedFsrsButton")).fire();
                return null;
            });
            waitUntil(() -> runOnFxThread(() -> {
                Label activeLabel = (Label) scene.getRoot().lookup("#fsrsActiveVersionValue");
                return activeLabel != null && "fsrs-6-user-ja-20260620090000-2".equals(activeLabel.getText());
            }));
            assertEquals("fsrs-6-user-ja-20260620090000-2",
                    schedulerProvider.getActiveParameterVersion(TargetLanguage.JA));

            // 5. Kích hoạt lại bản ghi cũ (lần 1) từ danh sách lịch sử (hoàn nguyên)
            runOnFxThread(() -> {
                VBox historyList = (VBox) scene.getRoot().lookup("#fsrsHistoryListContainer");
                // Hàng thứ 2 (index 1) là bản ghi cũ hơn (lần 1)
                HBox olderRow = (HBox) historyList.getChildren().get(1);
                Button activateOlderBtn = (Button) olderRow.getChildren().getLast();
                assertFalse(activateOlderBtn.isDisabled());
                activateOlderBtn.fire();
                return null;
            });
            waitUntil(() -> runOnFxThread(() -> {
                Label activeLabel = (Label) scene.getRoot().lookup("#fsrsActiveVersionValue");
                return activeLabel != null && "fsrs-6-user-ja-20260620090000".equals(activeLabel.getText());
            }));
            assertEquals("fsrs-6-user-ja-20260620090000",
                    schedulerProvider.getActiveParameterVersion(TargetLanguage.JA));

            // 6. Khôi phục mặc định -> quay về fsrs-6-default-v1, lịch sử vẫn còn đủ 2 mục
            runOnFxThread(() -> {
                Button resetBtn = (Button) scene.getRoot().lookup("#resetFsrsParametersButton");
                assertFalse(resetBtn.isDisabled());
                resetBtn.fire();
                return null;
            });
            waitUntil(() -> runOnFxThread(() -> {
                Label activeLabel = (Label) scene.getRoot().lookup("#fsrsActiveVersionValue");
                Button resetBtn = (Button) scene.getRoot().lookup("#resetFsrsParametersButton");
                return activeLabel != null
                        && FsrsParameters.DEFAULT_PARAMETER_VERSION.equals(activeLabel.getText())
                        && resetBtn.isDisabled();
            }));
            assertEquals(2, optimizationService.listHistory(TargetLanguage.JA).size());
        }
    }

    @Test
    void shouldDisableApplyOnRejectedOptimizationAndCancelSafelyOnCancelOrNavigateAway(@TempDir Path tempDir)
            throws Exception {
        Path dbPath = tempDir.resolve("settings-fsrs-reject-cancel.db");
        Instant baseTime = Instant.parse("2026-06-21T09:00:00Z");
        Clock fixedClock = Clock.fixed(baseTime, ZoneOffset.UTC);

        SqliteConnectionManager manager = new SqliteConnectionManager(dbPath);
        new DatabaseMigrator(manager).migrate();

        AppSettingsService settingsService = new AppSettingsService(new SqliteAppSettingRepository(manager), fixedClock);
        SqliteDeckRepository deckRepo = new SqliteDeckRepository(manager);
        SqliteCardRepository cardRepo = new SqliteCardRepository(manager);
        SqliteReviewLogRepository logRepo = new SqliteReviewLogRepository(manager);
        SqliteFsrsParameterSetRepository delegateRepo = new SqliteFsrsParameterSetRepository(manager);
        FsrsSchedulerProvider schedulerProvider = new FsrsSchedulerProvider(delegateRepo, fixedClock);

        DeckService deckService = new DeckService(deckRepo, new DeckValidator(), new DeckSettingsValidator(), fixedClock);
        CardService cardService = new CardService(cardRepo, new CardValidator(), fixedClock);
        Deck jaDeck = deckService.createDeck(
                "JA Reject", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, null);
        seedSyntheticHistory(cardService, logRepo, jaDeck.id(), FsrsParameters.defaults(), baseTime, 30, 6, 303L);

        // 1. Trường hợp accepted == false -> thẻ kết quả hiển thị với nút Áp dụng bị vô hiệu hóa
        FsrsOptimizer.Config impossibleConfig = new FsrsOptimizer.Config(
                3, 128, 0.04, 1e-4, 42L, 0.20, 100, 20, 0.95);
        FsrsOptimizationService rejectService = new FsrsOptimizationService(
                delegateRepo, schedulerProvider, new FsrsOptimizer(impossibleConfig), fixedClock);

        LocalizationManager localizationManager = new LocalizationManager(settingsService);
        ThemeManager themeManager = new ThemeManager(settingsService);

        try (BackgroundTaskExecutor executor = new BackgroundTaskExecutor()) {
            SettingsController rejectController = new SettingsController(
                    settingsService, null, rejectService, localizationManager, themeManager, executor, dbPath);
            Scene rejectScene = runOnFxThread(() -> {
                FXMLLoader loader = new FXMLLoader(SettingsController.class.getResource("/fxml/settings-view.fxml"));
                loader.setControllerFactory(type -> rejectController);
                Parent root = loader.load();
                Scene created = new Scene(root, 1048, 720);
                themeManager.registerScene(created);
                root.applyCss();
                root.layout();
                rejectController.refresh();
                ((ToggleButton) root.lookup("#srsTabButton")).fire();
                return created;
            });

            waitUntil(() -> runOnFxThread(() -> {
                rejectScene.getRoot().applyCss();
                rejectScene.getRoot().layout();
                Node btn = rejectScene.getRoot().lookup("#optimizeFsrsButton");
                return btn != null && !btn.isDisabled();
            }));

            runOnFxThread(() -> {
                ((Button) rejectScene.getRoot().lookup("#optimizeFsrsButton")).fire();
                return null;
            });
            waitUntil(() -> runOnFxThread(() ->
                    rejectScene.getRoot().lookup("#fsrsOptimizeResultCard").isVisible()));

            runOnFxThread(() -> {
                Button applyBtn = (Button) rejectScene.getRoot().lookup("#applyOptimizedFsrsButton");
                assertTrue(applyBtn.isDisabled(), "Apply must stay disabled when optimization is not accepted");
                assertTrue(rejectService.listHistory(TargetLanguage.JA).isEmpty());
                return null;
            });

            // 2. Trường hợp hủy hợp tác qua nút Hủy và khi rời màn hình (cancelPendingOptimization)
            CountDownLatch optimizeLatch = new CountDownLatch(1);
            AtomicBoolean cancelledInOptimize = new AtomicBoolean(false);
            FsrsParameterSetRepository cancelTestRepo = new FsrsParameterSetRepository() {
                private final AtomicBoolean firstEligibilityDone = new AtomicBoolean(false);

                @Override
                public FsrsParameterSet insert(FsrsParameterSet p) {
                    return delegateRepo.insert(p);
                }

                @Override
                public Optional<FsrsParameterSet> findById(long id) {
                    return delegateRepo.findById(id);
                }

                @Override
                public Optional<FsrsParameterSet> findActiveByLanguage(TargetLanguage l) {
                    return delegateRepo.findActiveByLanguage(l);
                }

                @Override
                public List<FsrsParameterSet> findRecentByLanguage(TargetLanguage l, int limit) {
                    return delegateRepo.findRecentByLanguage(l, limit);
                }

                @Override
                public boolean existsByParameterVersion(String v) {
                    return delegateRepo.existsByParameterVersion(v);
                }

                @Override
                public FsrsParameterSet activate(long id) {
                    return delegateRepo.activate(id);
                }

                @Override
                public int deactivateAllForLanguage(TargetLanguage l) {
                    return delegateRepo.deactivateAllForLanguage(l);
                }

                @Override
                public void streamReviewHistoryByLanguage(
                        TargetLanguage l,
                        Consumer<ReviewHistoryItem> c,
                        BooleanSupplier isCancelled
                ) {
                    if (firstEligibilityDone.compareAndSet(false, true)) {
                        delegateRepo.streamReviewHistoryByLanguage(l, c, isCancelled);
                        return;
                    }
                    delegateRepo.streamReviewHistoryByLanguage(l, c, () -> false);
                    optimizeLatch.countDown();
                    long deadline = System.currentTimeMillis() + 5000L;
                    while (System.currentTimeMillis() < deadline) {
                        if (isCancelled != null && isCancelled.getAsBoolean()) {
                            cancelledInOptimize.set(true);
                            return;
                        }
                        try {
                            Thread.sleep(20);
                        } catch (InterruptedException ignored) {
                            cancelledInOptimize.set(true);
                            return;
                        }
                    }
                }
            };

            FsrsOptimizationService cancelTestService = new FsrsOptimizationService(
                    cancelTestRepo,
                    schedulerProvider,
                    new FsrsOptimizer(impossibleConfig),
                    fixedClock
            );

            SettingsController liveCancelController = new SettingsController(
                    settingsService, null, cancelTestService, localizationManager, themeManager, executor, dbPath);
            Scene liveCancelScene = runOnFxThread(() -> {
                FXMLLoader loader = new FXMLLoader(SettingsController.class.getResource("/fxml/settings-view.fxml"));
                loader.setControllerFactory(type -> liveCancelController);
                Parent root = loader.load();
                Scene created = new Scene(root, 1048, 720);
                themeManager.registerScene(created);
                root.applyCss();
                root.layout();
                liveCancelController.refresh();
                ((ToggleButton) root.lookup("#srsTabButton")).fire();
                return created;
            });

            waitUntil(() -> runOnFxThread(() -> {
                liveCancelScene.getRoot().applyCss();
                liveCancelScene.getRoot().layout();
                Node btn = liveCancelScene.getRoot().lookup("#optimizeFsrsButton");
                return btn != null && !btn.isDisabled();
            }));

            runOnFxThread(() -> {
                ((Button) liveCancelScene.getRoot().lookup("#optimizeFsrsButton")).fire();
                return null;
            });
            assertTrue(optimizeLatch.await(5, TimeUnit.SECONDS), "Optimizer task did not enter streaming loop");

            runOnFxThread(() -> {
                assertTrue(liveCancelScene.getRoot().lookup("#fsrsOptimizeProgressBox").isVisible());
                Button cancelBtn = (Button) liveCancelScene.getRoot().lookup("#cancelOptimizeFsrsButton");
                assertTrue(cancelBtn.isVisible());
                cancelBtn.fire();
                assertFalse(liveCancelScene.getRoot().lookup("#fsrsOptimizeProgressBox").isVisible());
                return null;
            });

            waitUntil(cancelledInOptimize::get);
            assertTrue(cancelledInOptimize.get(), "Cooperative cancellation flag must propagate to running optimizer");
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

    private static void seedSyntheticHistory(
            CardService cardService,
            SqliteReviewLogRepository reviewLogRepository,
            long deckId,
            FsrsParameters generatingParams,
            Instant baseTime,
            int cardCount,
            int reviewsPerCard,
            long seed
    ) {
        FsrsMath math = new FsrsMath(generatingParams);
        Random random = new Random(seed);
        for (int c = 0; c < cardCount; c++) {
            Card card = cardService.createCard(
                    deckId, CardType.VOCABULARY, "word-" + c, null, "meaning-" + c,
                    "noun", ProficiencyLevel.JLPT_N4, null, null, List.of(), List.of()
            );
            Instant ts = baseTime.minus(Duration.ofDays(120)).plus(Duration.ofMinutes(c));
            ReviewRating firstRating = ReviewRating.values()[1 + random.nextInt(3)];
            FsrsMemoryState memory = math.initialMemoryState(firstRating);
            reviewLogRepository.append(new ReviewLog(
                    null, card.id(), null, firstRating, ts, 1400,
                    CardState.NEW, CardState.REVIEW, 0.0, memory.stability(), 0.0, memory.difficulty(),
                    0.0, 1.0, FsrsParameters.ALGORITHM_VERSION, FsrsParameters.DEFAULT_PARAMETER_VERSION
            ));
            for (int r = 1; r < reviewsPerCard; r++) {
                double deltaDays = 1.0 + random.nextInt(14);
                ts = ts.plus(Duration.ofHours(Math.round(deltaDays * 24.0)));
                double retrievability = math.retrievability(deltaDays, memory.stability());
                boolean recalled = random.nextDouble() < retrievability;
                ReviewRating rating = recalled
                        ? (random.nextDouble() < 0.75 ? ReviewRating.GOOD : ReviewRating.HARD)
                        : ReviewRating.AGAIN;
                FsrsMemoryState next = math.nextMemoryState(memory, deltaDays, rating);
                reviewLogRepository.append(new ReviewLog(
                        null, card.id(), null, rating, ts, 1400,
                        CardState.REVIEW, CardState.REVIEW, memory.stability(), next.stability(),
                        memory.difficulty(), next.difficulty(), deltaDays, next.stability(),
                        FsrsParameters.ALGORITHM_VERSION, FsrsParameters.DEFAULT_PARAMETER_VERSION
                ));
                memory = next;
            }
        }
    }

    private static void waitUntil(Callable<Boolean> condition) throws Exception {
        long deadline = System.currentTimeMillis() + 10_000L;
        while (System.currentTimeMillis() < deadline) {
            if (Boolean.TRUE.equals(condition.call())) {
                return;
            }
            Thread.sleep(40);
        }
        throw new AssertionError("Timed out waiting for Settings FSRS personalization condition");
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
