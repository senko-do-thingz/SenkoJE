package com.senkoje.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.app.ApplicationContainer;
import com.senkoje.application.service.AppSettingsService;
import com.senkoje.domain.model.Card;
import com.senkoje.domain.model.CardLearnProgress;
import com.senkoje.domain.model.CardState;
import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.DefinitionLanguage;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.ReviewState;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.practice.PracticeMode;
import com.senkoje.infrastructure.config.AppDataPathResolver;
import com.senkoje.infrastructure.tts.TtsAvailability;
import com.senkoje.infrastructure.tts.TtsManager;
import com.senkoje.infrastructure.tts.TtsPlaybackRequest;
import com.senkoje.infrastructure.tts.TtsPlaybackResult;
import com.senkoje.infrastructure.tts.TtsService;
import com.senkoje.infrastructure.tts.TtsVoice;
import com.senkoje.infrastructure.tts.UnsupportedTtsProvider;
import com.senkoje.presentation.controller.DeckDetailController;
import com.senkoje.presentation.controller.MainShellController;
import com.senkoje.presentation.controller.StudyWorkspaceController;
import com.senkoje.presentation.navigation.NavigationSection;
import com.senkoje.presentation.theme.ThemeManager;
import com.senkoje.presentation.theme.VectorIconHelper.Icon;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.GridPane;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Kiểm thử tích hợp giao diện cho màn hình Chi tiết bộ thẻ (DeckDetailController):
 * điều hướng từ Thư viện bộ thẻ, breadcrumb quay lại, liên kết sâu 4 chế độ học,
 * thẻ ghi nhớ xem nhanh (lật mặt ẩn/hiện cách đọc, trước/sau, trộn thẻ, đảo chiều, gắn sao lưu SQLite, TTS nền),
 * phân nhóm 4 trạng thái thành thạo thống nhất, lọc gắn sao, tìm kiếm tức thời,
 * cách ly ngôn ngữ JA/EN, giới hạn bố cục 1280x720 ở cả VI/EN và Dark/Light theme.
 */
class DeckDetailUiTest {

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
    void shouldOpenFromDeckLibraryNavigateBackAndDeepLinkAllFourModes(@TempDir Path tempDir) throws Exception {
        Path dbPath = tempDir.resolve("deck-detail-navigation.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            container.getAppSettingsService().setLearningLanguage(TargetLanguage.JA);
            Deck deck = container.getDeckService().createDeck(
                    "JLPT N5 Starter",
                    TargetLanguage.JA,
                    DefinitionLanguage.VI,
                    ProficiencyLevel.JLPT_N5,
                    "Core N5 deck"
            );
            container.getCardService().createCard(
                    deck.id(), CardType.VOCABULARY, "図書館", "としょかん", "thư viện",
                    "noun", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of()
            );
            container.getCardService().createCard(
                    deck.id(), CardType.VOCABULARY, "学校", "がっこう", "trường học",
                    "noun", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of()
            );

            MainShellController shell = new MainShellController(container);
            Scene scene = runOnFxThread(() -> {
                FXMLLoader loader = new FXMLLoader(
                        MainShellController.class.getResource("/fxml/main-shell.fxml"));
                loader.setControllerFactory(type -> shell);
                Parent root = loader.load();
                Scene created = new Scene(root, 1280, 720);
                container.getThemeManager().registerScene(created);
                shell.navigateTo(NavigationSection.DECKS);
                root.applyCss();
                root.layout();
                return created;
            });

            // Chờ thẻ bộ thẻ xuất hiện trong Thư viện bộ thẻ
            waitUntil(() -> runOnFxThread(() -> {
                scene.getRoot().applyCss();
                scene.getRoot().layout();
                return scene.getRoot().lookup("#deckCard-" + deck.id()) != null;
            }));

            // 1. Nhấp vào thân thẻ bộ thẻ để mở Deck Detail Hub
            runOnFxThread(() -> {
                Node deckCard = scene.getRoot().lookup("#deckCard-" + deck.id());
                assertNotNull(deckCard);
                deckCard.fireEvent(new MouseEvent(
                        MouseEvent.MOUSE_CLICKED, 20, 20, 20, 20,
                        MouseButton.PRIMARY, 1,
                        false, false, false, false,
                        true, false, false, true, false, false, null
                ));
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> {
                scene.getRoot().applyCss();
                scene.getRoot().layout();
                Label title = (Label) scene.getRoot().lookup("#deckDetailTitleLabel");
                return title != null && "JLPT N5 Starter".equals(title.getText());
            }));

            runOnFxThread(() -> {
                assertEquals(NavigationSection.DECKS, shell.getActiveSection());
                assertNotNull(scene.getRoot().lookup("#deckDetailRoot"));
                assertNotNull(scene.getRoot().lookup("#deckDetailBulkEditButton"));
                assertNotNull(scene.getRoot().lookup("#deckDetailAddCardButton"));
                assertNotNull(scene.getRoot().lookup("#deckDetailSettingsButton"));

                Label levelPill = (Label) scene.getRoot().lookup("#deckDetailLevelPill");
                assertEquals("JLPT N5", levelPill.getText());

                Label dueBadge = (Label) scene.getRoot().lookup("#modeTileFsrsDueBadge");
                assertNotNull(dueBadge);
                assertTrue(dueBadge.getText().contains("2"));

                // 2. Nhấp breadcrumb quay lại Thư viện bộ thẻ
                Button backButton = (Button) scene.getRoot().lookup("#deckDetailBackButton");
                backButton.fire();
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> {
                scene.getRoot().applyCss();
                scene.getRoot().layout();
                return scene.getRoot().lookup("#deckDetailRoot") == null
                        && scene.getRoot().lookup("#deckCard-" + deck.id()) != null;
            }));

            // 2b. Xác minh nút Ôn tập ngay trực tiếp trên thẻ bộ thẻ vẫn nhảy thẳng vào phiên FSRS-6
            runOnFxThread(() -> {
                Node deckCard = scene.getRoot().lookup("#deckCard-" + deck.id());
                Button studyNowBtn = (Button) deckCard.lookup(".deck-primary-cta");
                assertNotNull(studyNowBtn);
                studyNowBtn.fire();
                return null;
            });
            waitUntil(() -> runOnFxThread(() -> {
                StudyWorkspaceController study = shell.getStudyWorkspaceController();
                return shell.getActiveSection() == NavigationSection.STUDY
                        && study != null
                        && study.getSelectedPracticeMode() == null
                        && study.getCurrentSnapshot() != null;
            }));
            runOnFxThread(() -> {
                shell.requestCloseActiveSession();
                return null;
            });

            // 3. Kiểm tra liên kết sâu cả 4 chế độ học: FSRS Review, Flashcards, Learn, Test
            verifyDeepLinkTile(shell, scene, deck.id(), "#modeTileFlashcardsButton", PracticeMode.FREE_FLASHCARD);
            verifyDeepLinkTile(shell, scene, deck.id(), "#modeTileLearnButton", PracticeMode.LEARN);
            verifyDeepLinkTile(shell, scene, deck.id(), "#modeTileTestButton", PracticeMode.TEST);

            // Liên kết sâu vào FSRS Review (mode == null) khởi chạy ngay phiên ôn tập FSRS-6
            runOnFxThread(() -> {
                shell.openDeckDetail(deck.id());
                return null;
            });
            waitUntil(() -> runOnFxThread(() -> {
                scene.getRoot().applyCss();
                scene.getRoot().layout();
                Button fsrsButton = (Button) scene.getRoot().lookup("#modeTileFsrsButton");
                return fsrsButton != null && !fsrsButton.isDisabled();
            }));
            runOnFxThread(() -> {
                Button fsrsButton = (Button) scene.getRoot().lookup("#modeTileFsrsButton");
                fsrsButton.fire();
                return null;
            });
            waitUntil(() -> runOnFxThread(() -> {
                StudyWorkspaceController study = shell.getStudyWorkspaceController();
                return shell.getActiveSection() == NavigationSection.STUDY
                        && study != null
                        && study.getSelectedPracticeMode() == null
                        && study.getCurrentSnapshot() != null;
            }));
            runOnFxThread(() -> {
                shell.requestCloseActiveSession();
                return null;
            });
        }
    }

    @Test
    void shouldFlipPreviewCardHideReadingUntilFlippedNavigateShuffleAndPersistStar(@TempDir Path tempDir)
            throws Exception {
        Path dbPath = tempDir.resolve("deck-detail-preview.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            Deck deck = container.getDeckService().createDeck(
                    "Preview Deck", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N5, null);
            Card card1 = container.getCardService().createCard(
                    deck.id(), CardType.VOCABULARY, "図書館", "としょかん", "thư viện",
                    "noun", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of()
            );
            Card card2 = container.getCardService().createCard(
                    deck.id(), CardType.VOCABULARY, "学校", "がっこう", "trường học",
                    "noun", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of()
            );
            Card card3 = container.getCardService().createCard(
                    deck.id(), CardType.VOCABULARY, "先生", "せんせい", "giáo viên",
                    "noun", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of()
            );

            // Nhà cung cấp TTS giả ghi nhận lời gọi phát âm chạy ngoài luồng JavaFX
            AtomicReference<String> spokenText = new AtomicReference<>();
            AtomicBoolean spokenOffFx = new AtomicBoolean(false);
            TtsService fakeTtsService = new TtsService() {
                @Override
                public String getProviderId() {
                    return "system";
                }

                @Override
                public TtsAvailability checkAvailability() {
                    return new TtsAvailability(true, "system", "tts.status.ready", "Fake");
                }

                @Override
                public List<TtsVoice> listVoices(TargetLanguage language) {
                    return List.of(new TtsVoice("Haruka", "Haruka (ja-JP)", TargetLanguage.JA));
                }

                @Override
                public TtsPlaybackResult speak(TtsPlaybackRequest request) {
                    spokenOffFx.set(!Platform.isFxApplicationThread());
                    spokenText.set(request.text());
                    return new TtsPlaybackResult(true, "system", "tts.status.played", "");
                }

                @Override
                public void stop() {
                }
            };
            TtsManager fakeTtsManager = new TtsManager(
                    container.getAppSettingsService(),
                    fakeTtsService,
                    new UnsupportedTtsProvider(),
                    new UnsupportedTtsProvider()
            );

            List<PracticeMode> launchedModes = new ArrayList<>();
            DeckDetailController controller = new DeckDetailController(
                    container.getDeckService(),
                    container.getCardService(),
                    container.getPracticeSessionService(),
                    container.getAppSettingsService(),
                    fakeTtsManager,
                    container.getLocalizationManager(),
                    container.getThemeManager(),
                    container.getBackgroundTaskExecutor(),
                    () -> {
                    },
                    (deckId, mode) -> launchedModes.add(mode)
            );

            Scene scene = runOnFxThread(() -> {
                FXMLLoader loader = new FXMLLoader(
                        DeckDetailController.class.getResource("/fxml/deck-detail-view.fxml"));
                loader.setControllerFactory(type -> controller);
                Parent root = loader.load();
                Scene created = new Scene(root, 1048, 720);
                container.getThemeManager().registerScene(created);
                controller.openDeck(deck.id());
                root.applyCss();
                root.layout();
                return created;
            });

            waitUntil(() -> runOnFxThread(() -> {
                scene.getRoot().applyCss();
                scene.getRoot().layout();
                return controller.getCurrentSummary() != null
                        && controller.getCurrentSummary().totalActiveCount() == 3
                        && scene.getRoot().lookup("#previewPrimaryLabel") != null;
            }));

            // 1. Mặt trước hiển thị Thuật ngữ, cách đọc PHẢI bị ẩn trước khi lật
            runOnFxThread(() -> {
                Label primary = (Label) scene.getRoot().lookup("#previewPrimaryLabel");
                Label reading = (Label) scene.getRoot().lookup("#previewReadingLabel");
                Label counter = (Label) scene.getRoot().lookup("#previewCounterLabel");
                assertEquals("図書館", primary.getText());
                assertFalse(reading.isVisible());
                assertFalse(reading.isManaged());
                assertEquals("", reading.getText());
                assertEquals("1 / 3", counter.getText());

                // Kiểm tra phát âm TTS chạy ở luồng nền
                Button ttsButton = (Button) scene.getRoot().lookup("#previewTtsButton");
                ttsButton.fire();

                // Lật sang mặt sau để kiểm tra hiện Nghĩa + Cách đọc
                Button flipButton = (Button) scene.getRoot().lookup("#previewFlipButton");
                flipButton.fire();
                assertTrue(controller.isPreviewFlipped());
                return null;
            });

            waitUntil(() -> "図書館".equals(spokenText.get()));
            assertTrue(spokenOffFx.get(), "TTS playback must run off the JavaFX Application Thread");

            waitUntil(() -> runOnFxThread(() -> {
                Label reading = (Label) scene.getRoot().lookup("#previewReadingLabel");
                return reading.isVisible() && "としょかん".equals(reading.getText());
            }));

            runOnFxThread(() -> {
                Label primary = (Label) scene.getRoot().lookup("#previewPrimaryLabel");
                Label reading = (Label) scene.getRoot().lookup("#previewReadingLabel");
                assertEquals("thư viện", primary.getText());
                assertTrue(reading.isVisible());
                assertEquals("としょかん", reading.getText());

                // 2. Chuyển sang thẻ tiếp theo và quay lại thẻ trước
                Button nextButton = (Button) scene.getRoot().lookup("#previewNextButton");
                nextButton.fire();
                assertFalse(controller.isPreviewFlipped());
                assertEquals("学校", primary.getText());
                assertFalse(reading.isVisible());
                assertEquals("2 / 3", ((Label) scene.getRoot().lookup("#previewCounterLabel")).getText());

                Button prevButton = (Button) scene.getRoot().lookup("#previewPrevButton");
                prevButton.fire();
                assertEquals("図書館", primary.getText());
                assertEquals("1 / 3", ((Label) scene.getRoot().lookup("#previewCounterLabel")).getText());

                // 3. Đảo mặt hiển thị (Nghĩa trước): cách đọc vẫn ẩn ở mặt trước và chỉ hiện khi lật
                ToggleButton flipSideButton = (ToggleButton) scene.getRoot().lookup("#previewFlipSideButton");
                flipSideButton.fire();
                assertTrue(controller.isPreviewMeaningFirst());
                assertEquals("thư viện", primary.getText());
                assertFalse(reading.isVisible());

                Button flipButton = (Button) scene.getRoot().lookup("#previewFlipButton");
                flipButton.fire();
                return null;
            });

            waitUntil(() -> runOnFxThread(() -> {
                Label reading = (Label) scene.getRoot().lookup("#previewReadingLabel");
                Label primary = (Label) scene.getRoot().lookup("#previewPrimaryLabel");
                return reading.isVisible()
                        && "としょかん".equals(reading.getText())
                        && "図書館".equals(primary.getText());
            }));

            // 4. Kiểm tra nút Trộn thẻ thay đổi thứ tự hiển thị và tắt trộn khôi phục thứ tự ban đầu
            List<Long> originalOrder = List.of(card1.id(), card2.id(), card3.id());
            List<Long> shuffledOrder = runOnFxThread(() -> {
                ToggleButton shuffleButton = (ToggleButton) scene.getRoot().lookup("#previewShuffleButton");
                shuffleButton.fire();
                assertTrue(controller.isPreviewShuffled());
                List<Long> seen = new ArrayList<>();
                seen.add(controller.getCurrentPreviewCardId());
                Button nextButton = (Button) scene.getRoot().lookup("#previewNextButton");
                nextButton.fire();
                seen.add(controller.getCurrentPreviewCardId());
                nextButton.fire();
                seen.add(controller.getCurrentPreviewCardId());
                return seen;
            });
            assertNotEquals(originalOrder, shuffledOrder, "Shuffling preview cards must change display order");

            runOnFxThread(() -> {
                ToggleButton shuffleButton = (ToggleButton) scene.getRoot().lookup("#previewShuffleButton");
                shuffleButton.fire();
                assertFalse(controller.isPreviewShuffled());
                // 5. Gắn sao từ thẻ xem nhanh và xác minh đồng bộ với bộ lọc Gắn sao và SQLite
                Button starButton = (Button) scene.getRoot().lookup("#previewStarButton");
                starButton.fire();
                ToggleButton starredPill = (ToggleButton) scene.getRoot().lookup("#filterStarredPill");
                assertTrue(starredPill.getText().contains("1"));
                return null;
            });

            Long starredPreviewCardId = runOnFxThread(controller::getCurrentPreviewCardId);
            assertNotNull(starredPreviewCardId);
            waitUntil(() -> container.getCardService().getCard(starredPreviewCardId).orElseThrow().starred());

            // 6. Đăng ký thêm ô chế độ mở rộng thứ 5 (Phase 15 Match hook)
            runOnFxThread(() -> {
                assertEquals(4, controller.getModeTileCount());
                Button extraTile = controller.registerExtraModeTile(
                        PracticeMode.MATCH,
                        "dashboard.sessionMode.match",
                        "deckDetail.mode.test.subtitle",
                        Icon.SHUFFLE,
                        "vector-icon-amber",
                        "kpi-icon-amber"
                );
                assertEquals(5, controller.getModeTileCount());
                extraTile.fire();
                assertEquals(List.of(PracticeMode.MATCH), launchedModes);
                return null;
            });
        }
    }

    @Test
    void shouldGroupAndFilterByFourStateUnifiedMasteryStarredAndLiveSearch(@TempDir Path tempDir) throws Exception {
        Path dbPath = tempDir.resolve("deck-detail-mastery.db");
        Instant now = Instant.now();
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            Deck deck = container.getDeckService().createDeck(
                    "Mastery Grouping Deck", TargetLanguage.JA, DefinitionLanguage.VI, ProficiencyLevel.JLPT_N4, null);

            Card unstudiedCard = container.getCardService().createCard(
                    deck.id(), CardType.VOCABULARY, "食べる", "たべる", "ăn",
                    "verb", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of()
            );
            Card stillLearningCard = container.getCardService().createCard(
                    deck.id(), CardType.VOCABULARY, "飲む", "のむ", "uống",
                    "verb", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of()
            );
            Card learnCompletedCard = container.getCardService().createCard(
                    deck.id(), CardType.VOCABULARY, "読む", "よむ", "đọc sách",
                    "verb", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of()
            );
            Card masteredCard = container.getCardService().createCard(
                    deck.id(), CardType.VOCABULARY, "書く", "かく", "viết chữ",
                    "verb", ProficiencyLevel.JLPT_N5, null, null, List.of(), List.of()
            );

            // Thiết lập chính xác 4 trạng thái theo Hợp đồng 1 (MasteryStatusResolver):
            // 1. unstudiedCard: NEW + chưa có CardLearnProgress -> UNSTUDIED
            // 2. Thẻ stillLearningCard: CardLearnProgress ở bước 1 -> STILL_LEARNING
            container.getCardLearnProgressRepository().upsert(new CardLearnProgress(
                    stillLearningCard.id(), 1, 1, 1, 1, now, now
            ));
            // 3. Thẻ learnCompletedCard: FSRS chưa ôn (repetitions == 0) + CardLearnProgress bước 2 -> LEARN_COMPLETED
            container.getCardLearnProgressRepository().upsert(new CardLearnProgress(
                    learnCompletedCard.id(), 2, 2, 2, 2, now, now
            ));
            // 4. masteredCard: FSRS REVIEW && stability >= 21.0 && gắn sao -> MASTERED + STARRED
            container.getReviewStateRepository().save(new ReviewState(
                    masteredCard.id(),
                    CardState.REVIEW,
                    30.0,
                    4.5,
                    null,
                    now.plus(27, ChronoUnit.DAYS),
                    now.minus(3, ChronoUnit.DAYS),
                    30.0,
                    3.0,
                    5,
                    0,
                    now
            ));
            container.getCardService().setStarred(masteredCard.id(), true);

            DeckDetailController controller = new DeckDetailController(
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
                    (deckId, mode) -> {
                    }
            );

            Scene scene = runOnFxThread(() -> {
                FXMLLoader loader = new FXMLLoader(
                        DeckDetailController.class.getResource("/fxml/deck-detail-view.fxml"));
                loader.setControllerFactory(type -> controller);
                Parent root = loader.load();
                Scene created = new Scene(root, 1048, 720);
                container.getThemeManager().registerScene(created);
                controller.openDeck(deck.id());
                root.applyCss();
                root.layout();
                return created;
            });

            waitUntil(() -> runOnFxThread(() -> {
                scene.getRoot().applyCss();
                scene.getRoot().layout();
                return controller.getCurrentSummary() != null
                        && controller.getCurrentSummary().totalActiveCount() == 4
                        && scene.getRoot().lookup("#filterAllPill") != null;
            }));

            runOnFxThread(() -> {
                Parent root = scene.getRoot();
                assertTrue(((ToggleButton) root.lookup("#filterAllPill")).getText().contains("(4)"));
                assertTrue(((ToggleButton) root.lookup("#filterStarredPill")).getText().contains("(1)"));
                assertTrue(((ToggleButton) root.lookup("#filterUnstudiedPill")).getText().contains("(1)"));
                assertTrue(((ToggleButton) root.lookup("#filterStillLearningPill")).getText().contains("(1)"));
                assertTrue(((ToggleButton) root.lookup("#filterLearnCompletedPill")).getText().contains("(1)"));
                assertTrue(((ToggleButton) root.lookup("#filterMasteredPill")).getText().contains("(1)"));

                // Cả 4 nhóm thành thạo đều hiển thị khi lọc Tất cả
                assertNotNull(root.lookup("#masteryGroup-UNSTUDIED"));
                assertNotNull(root.lookup("#masteryGroup-STILL_LEARNING"));
                assertNotNull(root.lookup("#masteryGroup-LEARN_COMPLETED"));
                assertNotNull(root.lookup("#masteryGroup-MASTERED"));

                // Lọc từng trạng thái một
                ((ToggleButton) root.lookup("#filterUnstudiedPill")).fire();
                assertEquals(List.of(unstudiedCard.id()), controller.getVisibleFilteredCardIds());

                ((ToggleButton) root.lookup("#filterStillLearningPill")).fire();
                assertEquals(List.of(stillLearningCard.id()), controller.getVisibleFilteredCardIds());

                ((ToggleButton) root.lookup("#filterLearnCompletedPill")).fire();
                assertEquals(List.of(learnCompletedCard.id()), controller.getVisibleFilteredCardIds());

                ((ToggleButton) root.lookup("#filterMasteredPill")).fire();
                assertEquals(List.of(masteredCard.id()), controller.getVisibleFilteredCardIds());

                ((ToggleButton) root.lookup("#filterStarredPill")).fire();
                assertEquals(List.of(masteredCard.id()), controller.getVisibleFilteredCardIds());

                // Quay về Tất cả và kiểm tra tìm kiếm tức thời theo thuật ngữ, cách đọc và nghĩa
                ((ToggleButton) root.lookup("#filterAllPill")).fire();
                assertEquals(4, controller.getVisibleFilteredCardIds().size());

                TextField searchField = (TextField) root.lookup("#deckDetailSearchField");
                searchField.setText("よむ");
                assertEquals(List.of(learnCompletedCard.id()), controller.getVisibleFilteredCardIds());

                searchField.setText("viết chữ");
                assertEquals(List.of(masteredCard.id()), controller.getVisibleFilteredCardIds());

                // Gắn sao trực tiếp trên hàng danh sách thuật ngữ
                Button clearButton = (Button) root.lookup("#deckDetailClearSearchButton");
                clearButton.fire();
                assertEquals(4, controller.getVisibleFilteredCardIds().size());

                Button rowStarBtn = (Button) root.lookup("#termRowStarButton-" + unstudiedCard.id());
                assertNotNull(rowStarBtn);
                rowStarBtn.fire();
                assertTrue(((ToggleButton) root.lookup("#filterStarredPill")).getText().contains("(2)"));
                return null;
            });

            waitUntil(() -> container.getCardService().getCard(unstudiedCard.id()).orElseThrow().starred());
        }
    }

    @Test
    void shouldFit1280x720WithoutOverflowOrTruncationInViEnDarkLightAndEnIsolation(@TempDir Path tempDir)
            throws Exception {
        Path dbPath = tempDir.resolve("deck-detail-layout.db");
        try (ApplicationContainer container = ApplicationContainer.createForDatabase(
                dbPath,
                new AppDataPathResolver(),
                Clock.system(ApplicationContainer.DEFAULT_TIMEZONE)
        )) {
            container.getAppSettingsService().setLearningLanguage(TargetLanguage.EN);
            Deck enDeck = container.getDeckService().createDeck(
                    "Academic English B1",
                    TargetLanguage.EN,
                    DefinitionLanguage.VI,
                    ProficiencyLevel.CEFR_B1,
                    "Essential academic vocabulary"
            );
            container.getCardService().createCard(
                    enDeck.id(), CardType.VOCABULARY, "sustainable", "/səˈsteɪ.nə.bəl/", "bền vững",
                    "adjective", ProficiencyLevel.CEFR_B1, null, null, List.of(), List.of()
            );
            container.getCardService().createCard(
                    enDeck.id(), CardType.VOCABULARY, "resilient", "/rɪˈzɪl.jənt/", "kiên cường",
                    "adjective", ProficiencyLevel.CEFR_B1, null, null, List.of(), List.of()
            );

            MainShellController shell = new MainShellController(container);
            Scene scene = runOnFxThread(() -> {
                FXMLLoader loader = new FXMLLoader(
                        MainShellController.class.getResource("/fxml/main-shell.fxml"));
                loader.setControllerFactory(type -> shell);
                Parent root = loader.load();
                Scene created = new Scene(root, 1280, 720);
                container.getThemeManager().registerScene(created);
                assertFalse(shell.isSidebarCollapsed(), "Sidebar must be expanded (232px) during layout verification");
                shell.openDeckDetail(enDeck.id());
                return created;
            });

            waitUntil(() -> runOnFxThread(() -> {
                Label title = (Label) scene.getRoot().lookup("#deckDetailTitleLabel");
                return title != null && "Academic English B1".equals(title.getText());
            }));

            // Kiểm tra đồng thời cả VI + EN và Dark + Light theme tại 1280x720 với thanh bên 232px mở rộng
            for (String theme : List.of(AppSettingsService.THEME_DARK, AppSettingsService.THEME_LIGHT)) {
                for (String lang : List.of("vi", "en")) {
                    runOnFxThread(() -> {
                        container.getThemeManager().setTheme(theme);
                        container.getLocalizationManager().setLanguage(lang);
                        Parent root = scene.getRoot();
                        root.applyCss();
                        root.layout();

                        // 1. Xác minh tệp stylesheet đúng theo chủ đề Dark/Light
                        String expectedCss = AppSettingsService.THEME_DARK.equals(theme)
                                ? ThemeManager.DARK_THEME_STYLESHEET
                                : ThemeManager.LIGHT_THEME_STYLESHEET;
                        assertTrue(scene.getStylesheets().stream().anyMatch(url -> url.endsWith(expectedCss)));

                        // 2. Cách ly nghiêm EN: không rò rỉ nhãn JLPT/Kanji/Kana/Furigana trong bộ thẻ tiếng Anh
                        Label levelPill = (Label) root.lookup("#deckDetailLevelPill");
                        TextField searchField = (TextField) root.lookup("#deckDetailSearchField");
                        assertEquals("CEFR B1", levelPill.getText());
                        assertFalse(levelPill.getText().contains("JLPT"));
                        String prompt = searchField.getPromptText();
                        assertFalse(prompt.toLowerCase().contains("kanji"));
                        assertFalse(prompt.toLowerCase().contains("kana"));
                        assertFalse(prompt.toLowerCase().contains("furigana"));

                        // 3. Kiểm tra 4 ô chế độ vừa khít 1280x720 không tràn ngang và không cắt chữ dấu ba chấm
                        ScrollPane scrollPane = (ScrollPane) root.lookup("#deckDetailScrollPane");
                        GridPane strip = (GridPane) root.lookup("#modeLaunchStrip");
                        assertNotNull(scrollPane);
                        assertNotNull(strip);

                        Bounds scrollBounds = scrollPane.localToScene(scrollPane.getLayoutBounds());
                        Bounds stripBounds = strip.localToScene(strip.getLayoutBounds());
                        assertTrue(stripBounds.getMaxX() <= scrollBounds.getMaxX() + 1.5,
                                "Mode launch strip must not overflow viewport horizontally in "
                                        + lang + "/" + theme + " (stripMaxX=" + stripBounds.getMaxX()
                                        + ", viewportMaxX=" + scrollBounds.getMaxX() + ")");

                        List<String> tileIds = List.of(
                                "#modeTileFsrsButton",
                                "#modeTileFlashcardsButton",
                                "#modeTileLearnButton",
                                "#modeTileTestButton"
                        );
                        double previousMaxX = -1.0;
                        for (String tileId : tileIds) {
                            Button tile = (Button) root.lookup(tileId);
                            assertNotNull(tile, "Missing mode tile: " + tileId);
                            Bounds tileBounds = tile.localToScene(tile.getLayoutBounds());
                            assertTrue(tileBounds.getWidth() >= 180.0,
                                    "Mode tile " + tileId + " too narrow in " + lang + "/" + theme
                                            + ": " + tileBounds.getWidth());
                            assertTrue(tileBounds.getMinX() >= previousMaxX - 0.5,
                                    "Mode tile " + tileId + " overlaps previous tile in " + lang + "/" + theme);
                            assertTrue(tileBounds.getMaxX() <= stripBounds.getMaxX() + 1.5,
                                    "Mode tile " + tileId + " overflows strip in " + lang + "/" + theme);
                            previousMaxX = tileBounds.getMaxX();

                            Label tileTitle = (Label) root.lookup(tileId + "Title");
                            assertNotNull(tileTitle);
                            double requiredTitleWidth = tileTitle.prefWidth(-1);
                            assertTrue(requiredTitleWidth <= tileTitle.getWidth() + 2.0,
                                    "Tile title truncated for " + tileId + " in " + lang + "/" + theme
                                            + " (pref=" + requiredTitleWidth + ", actual=" + tileTitle.getWidth() + ")");
                        }

                        Label dueBadge = (Label) root.lookup("#modeTileFsrsDueBadge");
                        assertNotNull(dueBadge);
                        assertTrue(dueBadge.prefWidth(-1) <= dueBadge.getWidth() + 2.0,
                                "FSRS due badge truncated in " + lang + "/" + theme);

                        // 4. Kiểm tra cụm nút thao tác nhanh trên đầu màn hình không tràn mép phải 1280px
                        Button settingsBtn = (Button) root.lookup("#deckDetailSettingsButton");
                        Bounds settingsBounds = settingsBtn.localToScene(settingsBtn.getLayoutBounds());
                        assertTrue(settingsBounds.getMaxX() <= 1280.0,
                                "Header action buttons must stay inside 1280px viewport in " + lang + "/" + theme);

                        // 5. Xác minh văn bản bản địa hóa đã cập nhật chính xác theo vi / en
                        Button backBtn = (Button) root.lookup("#deckDetailBackButton");
                        Button bulkBtn = (Button) root.lookup("#deckDetailBulkEditButton");
                        assertEquals("vi".equals(lang) ? "Bộ thẻ" : "Decks", backBtn.getText());
                        assertEquals("vi".equals(lang) ? "Sửa hàng loạt" : "Bulk Edit", bulkBtn.getText());
                        return null;
                    });
                }
            }
        }
    }

    private void verifyDeepLinkTile(
            MainShellController shell,
            Scene scene,
            long deckId,
            String tileSelector,
            PracticeMode expectedMode
    ) throws Exception {
        runOnFxThread(() -> {
            shell.openDeckDetail(deckId);
            return null;
        });
        waitUntil(() -> runOnFxThread(() -> {
            scene.getRoot().applyCss();
            scene.getRoot().layout();
            Button tile = (Button) scene.getRoot().lookup(tileSelector);
            return tile != null && !tile.isDisabled();
        }));
        runOnFxThread(() -> {
            Button tile = (Button) scene.getRoot().lookup(tileSelector);
            tile.fire();
            return null;
        });
        waitUntil(() -> runOnFxThread(() -> {
            StudyWorkspaceController study = shell.getStudyWorkspaceController();
            return shell.getActiveSection() == NavigationSection.STUDY
                    && study != null
                    && study.getSelectedPracticeMode() == expectedMode;
        }));
        runOnFxThread(() -> {
            shell.requestCloseActiveSession();
            return null;
        });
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
            throw new AssertionError(failure.get());
        }
        return result.get();
    }
}
