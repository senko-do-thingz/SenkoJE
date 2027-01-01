package com.senkoje.presentation.controller.study;

import com.senkoje.application.service.CardService;
import com.senkoje.application.service.DeckService;
import com.senkoje.application.service.DictionaryLookupService;
import com.senkoje.application.service.KanjiLookupService;
import com.senkoje.application.service.PracticeSessionService;
import com.senkoje.application.service.RadicalService;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.PracticeSession;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.practice.PracticeCard;
import com.senkoje.domain.practice.PracticeExample;
import com.senkoje.domain.practice.PracticeMode;
import com.senkoje.domain.practice.PromptDirection;
import com.senkoje.infrastructure.nlp.FuriganaSegment;
import com.senkoje.infrastructure.nlp.FuriganaSegmentBuilder;
import com.senkoje.infrastructure.tts.TtsManager;
import com.senkoje.infrastructure.tts.TtsPlaybackResult;
import com.senkoje.infrastructure.tts.TtsVoice;
import com.senkoje.presentation.component.FuriganaView;
import com.senkoje.presentation.component.TtsSpeedSelector;
import com.senkoje.presentation.i18n.LocalizationManager;
import com.senkoje.presentation.theme.MotionHelper;
import com.senkoje.presentation.theme.SelectableTextHelper;
import com.senkoje.presentation.theme.ThemeManager;
import com.senkoje.presentation.theme.VectorIconHelper;
import com.senkoje.presentation.theme.VectorIconHelper.Icon;
import com.senkoje.presentation.util.BackgroundTaskExecutor;
import com.senkoje.presentation.util.DialogHelper;
import com.senkoje.presentation.util.StudyIntervalFormatter;
import com.senkoje.presentation.view.KanjiDetailDialog;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ComboBoxBase;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.SVGPath;
import javafx.stage.Window;

/**
 * Bộ điều khiển chế độ Thẻ ghi nhớ tự do kiểu Quizlet (Free Flashcards Mode):
 * cho phép lướt và phân loại Đã biết / Đang học toàn bộ thẻ trong một bộ thẻ hoặc Tất cả bộ thẻ
 * theo ngôn ngữ đang học mà không bị giới hạn hạn mức ngày FSRS-6, hỗ trợ trộn thẻ, đổi mặt trước/sau,
 * ẩn cách đọc mặc định ở mặt trước, Furigana riêng tiếng Nhật, tự động phát âm TTS theo giọng đọc khả dụng,
 * gắn sao lưu SQLite và lưu phiên luyện tập (kể cả khi thoát giữa chừng theo Hợp đồng 5).
 */
public class FreeFlashcardController implements StudyModePane {

    private static final String STAR_SVG_PATH =
            "M12 2l3.09 6.26L22 9.27l-5 4.87 1.18 6.88L12 17.77l-6.18 3.25L7 14.14 2 9.27l6.91-1.01L12 2z";

    private final PracticeSessionService practiceSessionService;
    private final DeckService deckService;
    private final CardService cardService;
    private final TtsManager ttsManager;
    private final KanjiLookupService kanjiLookupService;
    private final DictionaryLookupService dictionaryLookupService;
    private final RadicalService radicalService;
    private final FuriganaSegmentBuilder furiganaSegmentBuilder;
    private final LocalizationManager localizationManager;
    private final ThemeManager themeManager;
    private final BackgroundTaskExecutor backgroundTaskExecutor;
    private final Clock clock;
    private final Runnable onReturnToLauncher;
    private final BooleanSupplier learnModeAvailableSupplier;
    private final Consumer<Long> onLaunchLearnMode;
    private final Random shuffleRandom = new Random();

    private PracticeLaunchRequest currentRequest;
    private TargetLanguage activeLanguage = TargetLanguage.JA;
    private String resolvedDeckTitle;
    private List<PracticeCard> allSessionCards = List.of();
    private List<PracticeCard> roundSourceCards = List.of();
    private final List<PracticeCard> activeQueue = new ArrayList<>();
    private final List<PracticeCard> stillLearningCards = new ArrayList<>();
    private final Map<Long, Boolean> starStatesByCardId = new HashMap<>();

    private int currentIndex = 0;
    private int knowCount = 0;
    private int sortedCount = 0;
    private boolean cardFlipped = false;
    private boolean shuffleEnabled = false;
    private boolean meaningFirst = false;
    private boolean showReadingEnabled = false;
    private boolean autoPlayEnabled = false;
    private boolean furiganaEnabled = false;
    private boolean ttsVoiceAvailable = false;
    private boolean togglingStar = false;
    private boolean loaded = false;
    private boolean sessionActive = false;
    private boolean sessionCompleted = false;
    private boolean sessionSaved = false;
    private Instant startedAt;
    private long lastRoundDurationMs = 0L;
    private long loadGeneration = 0L;
    private long ttsPlaybackGeneration = 0L;

    @FXML
    private StackPane freeFlashRootPane;
    @FXML
    private VBox freeFlashActivePane;
    @FXML
    private Label freeFlashDeckTitleLabel;
    @FXML
    private Label freeFlashCardTypeBadge;
    @FXML
    private Label freeFlashCardLevelBadge;
    @FXML
    private Label freeFlashLearningTallyLabel;
    @FXML
    private Label freeFlashKnowTallyLabel;
    @FXML
    private Label freeFlashProgressCounterLabel;
    @FXML
    private Button freeFlashExitButton;
    @FXML
    private ProgressBar freeFlashProgressBar;
    @FXML
    private ToggleButton freeFlashShuffleButton;
    @FXML
    private ToggleButton freeFlashFlipSideButton;
    @FXML
    private ToggleButton freeFlashShowReadingButton;
    @FXML
    private ToggleButton freeFlashAutoPlayButton;
    @FXML
    private ToggleButton freeFlashFuriganaButton;
    @FXML
    private Button freeFlashStarButton;
    @FXML
    private Label freeFlashAudioStatusLabel;

    @FXML
    private VBox freeFlashcardPanel;
    @FXML
    private VBox freeFlashFrontPane;
    @FXML
    private Label freeFlashFrontCueLabel;
    @FXML
    private Label freeFlashFrontTermLabel;
    @FXML
    private StackPane freeFlashFuriganaHost;
    @FXML
    private Label freeFlashFrontReadingLabel;
    @FXML
    private Label freeFlashFrontPosLabel;
    @FXML
    private Label freeFlashFrontHintLabel;

    @FXML
    private VBox freeFlashBackPane;
    @FXML
    private Label freeFlashBackCueLabel;
    @FXML
    private HBox freeFlashBackAudioBar;
    @FXML
    private Button freeFlashReplayAudioButton;
    @FXML
    private HBox freeFlashTtsSpeedHost;
    @FXML
    private VBox freeFlashBackContentBox;

    @FXML
    private Button freeFlashStillLearningButton;
    @FXML
    private Button freeFlashFlipButton;
    @FXML
    private Button freeFlashKnowButton;
    @FXML
    private Label freeFlashShortcutFooterLabel;

    @FXML
    private VBox freeFlashCompletePane;
    @FXML
    private VBox freeFlashCompleteCard;
    @FXML
    private Label freeFlashCompleteTitleLabel;
    @FXML
    private Label freeFlashCompleteSubtitleLabel;
    @FXML
    private Label freeFlashSummaryKnowValueLabel;
    @FXML
    private Label freeFlashSummaryKnowCaptionLabel;
    @FXML
    private Label freeFlashSummaryLearningValueLabel;
    @FXML
    private Label freeFlashSummaryLearningCaptionLabel;
    @FXML
    private Label freeFlashSummaryDurationValueLabel;
    @FXML
    private Label freeFlashSummaryDurationCaptionLabel;
    @FXML
    private Button freeFlashReviewLearningButton;
    @FXML
    private Button freeFlashRestartAllButton;
    @FXML
    private Button freeFlashLaunchLearnButton;
    @FXML
    private Button freeFlashBackToHubButton;

    @FXML
    private VBox freeFlashEmptyPane;
    @FXML
    private Label freeFlashEmptyTitleLabel;
    @FXML
    private Label freeFlashEmptyDescriptionLabel;
    @FXML
    private Button freeFlashEmptyBackButton;

    private FuriganaView frontFuriganaView;
    private TtsSpeedSelector ttsSpeedSelector;
    private Tooltip shuffleTooltip;
    private Tooltip flipSideTooltip;
    private Tooltip showReadingTooltip;
    private Tooltip autoPlayTooltip;
    private Tooltip furiganaTooltip;
    private Tooltip starTooltip;

    /**
     * Khởi tạo bộ điều khiển chế độ Thẻ ghi nhớ tự do với đầy đủ dịch vụ ứng dụng và hàm điều hướng.
     *
     * @param practiceSessionService dịch vụ nạp thẻ luyện tập và lưu phiên luyện tập
     * @param deckService dịch vụ bộ thẻ để lấy tiêu đề bộ thẻ (có thể null)
     * @param cardService dịch vụ thẻ học tập để lưu trạng thái gắn sao (có thể null)
     * @param ttsManager trình điều phối phát âm TTS ngoại tuyến (có thể null)
     * @param kanjiLookupService dịch vụ tra cứu Kanji cho dải chip chữ Hán ở mặt sau (có thể null)
     * @param dictionaryLookupService dịch vụ từ điển cho hộp thoại chi tiết Kanji (có thể null)
     * @param radicalService dịch vụ 214 bộ thủ Khang Hy cho hộp thoại chi tiết Kanji (có thể null)
     * @param furiganaSegmentBuilder bộ căn chỉnh Furigana cho tiếng Nhật (tự tạo mặc định nếu null)
     * @param localizationManager trình quản lý song ngữ VI/EN
     * @param themeManager trình quản lý chủ đề Dark/Light
     * @param backgroundTaskExecutor bộ thực thi tác vụ nền ngoài FX Application Thread
     * @param clock đồng hồ đo thời lượng học và mốc thời gian phiên luyện tập
     * @param onReturnToLauncher hành động quay về màn hình chọn chế độ của Không gian ôn tập
     * @param learnModeAvailableSupplier kiểm tra chế độ Học thích ứng đã được đăng ký hay chưa
     * @param onLaunchLearnMode hành động chuyển nhanh sang chế độ Học cho cùng bộ thẻ (có thể null)
     */
    public FreeFlashcardController(
            PracticeSessionService practiceSessionService,
            DeckService deckService,
            CardService cardService,
            TtsManager ttsManager,
            KanjiLookupService kanjiLookupService,
            DictionaryLookupService dictionaryLookupService,
            RadicalService radicalService,
            FuriganaSegmentBuilder furiganaSegmentBuilder,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            Clock clock,
            Runnable onReturnToLauncher,
            BooleanSupplier learnModeAvailableSupplier,
            Consumer<Long> onLaunchLearnMode
    ) {
        this.practiceSessionService = Objects.requireNonNull(
                practiceSessionService, "practiceSessionService must not be null");
        this.deckService = deckService;
        this.cardService = cardService;
        this.ttsManager = ttsManager;
        this.kanjiLookupService = kanjiLookupService;
        this.dictionaryLookupService = dictionaryLookupService;
        this.radicalService = radicalService;
        this.furiganaSegmentBuilder = furiganaSegmentBuilder == null
                ? new FuriganaSegmentBuilder()
                : furiganaSegmentBuilder;
        this.localizationManager = Objects.requireNonNull(
                localizationManager, "localizationManager must not be null");
        this.themeManager = Objects.requireNonNull(themeManager, "themeManager must not be null");
        this.backgroundTaskExecutor = Objects.requireNonNull(
                backgroundTaskExecutor, "backgroundTaskExecutor must not be null");
        this.clock = clock == null ? Clock.systemUTC() : clock;
        this.onReturnToLauncher = onReturnToLauncher;
        this.learnModeAvailableSupplier = learnModeAvailableSupplier == null ? () -> false : learnModeAvailableSupplier;
        this.onLaunchLearnMode = onLaunchLearnMode;
    }

    @FXML
    private void initialize() {
        configureIconsAndMotion();
        configureFuriganaView();
        configureTtsSpeedSelector();
        configureCardClickToFlip();
        SelectableTextHelper.makeSelectable(
                freeFlashFrontTermLabel, freeFlashFrontReadingLabel, freeFlashFrontPosLabel);
        bindStaticLabelsAndTooltips();
        syncToggleButtonsUi();
        updateStarButtonUi();
        updateFuriganaToggleVisibility();
    }

    /**
     * Khởi chạy phiên học Thẻ ghi nhớ tự do theo cấu hình yêu cầu, nạp toàn bộ thẻ và kiểm tra giọng TTS
     * bất đồng bộ ngoài luồng giao diện JavaFX.
     *
     * @param request yêu cầu khởi chạy chứa bộ thẻ (hoặc null cho Tất cả bộ thẻ), ngôn ngữ, phạm vi và chiều gợi ý
     */
    public void startSession(PracticeLaunchRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        this.currentRequest = request;
        this.activeLanguage = request.learningLanguage();
        this.meaningFirst = request.direction() == PromptDirection.MEANING_TO_TERM;
        this.shuffleEnabled = false;
        this.showReadingEnabled = false;
        this.furiganaEnabled = false;
        this.autoPlayEnabled = false;
        this.ttsVoiceAvailable = false;
        this.loaded = false;
        this.sessionActive = false;
        this.sessionCompleted = false;
        this.sessionSaved = false;
        this.resolvedDeckTitle = null;
        this.allSessionCards = List.of();
        this.roundSourceCards = List.of();
        this.activeQueue.clear();
        this.stillLearningCards.clear();
        this.starStatesByCardId.clear();
        this.currentIndex = 0;
        this.knowCount = 0;
        this.sortedCount = 0;
        this.cardFlipped = false;

        stopTtsPlayback();
        hideAudioStatus();
        if (ttsSpeedSelector != null) {
            ttsSpeedSelector.syncFromSettings();
        }
        updateFuriganaToggleVisibility();
        syncToggleButtonsUi();

        long generation = ++loadGeneration;
        backgroundTaskExecutor.runAsync(
                () -> {
                    Deck loadedDeck = (request.deckId() != null && deckService != null)
                            ? deckService.getDeck(request.deckId()).orElse(null)
                            : null;
                    // Với bộ thẻ cụ thể, ưu tiên ngôn ngữ đích thực tế của bộ thẻ để tránh lệch khi mở liên kết sâu sớm
                    TargetLanguage resolvedLanguage = loadedDeck != null
                            ? loadedDeck.targetLanguage()
                            : request.learningLanguage();
                    String deckTitle = loadedDeck == null ? null : loadedDeck.title();
                    List<PracticeCard> cards = practiceSessionService.loadPracticeCards(
                            request.deckId(),
                            resolvedLanguage,
                            request.scope(),
                            PracticeMode.FREE_FLASHCARD
                    );
                    boolean hasTtsVoice = false;
                    if (ttsManager != null) {
                        List<TtsVoice> voices = ttsManager.listActiveVoices(resolvedLanguage);
                        hasTtsVoice = voices != null && !voices.isEmpty();
                    }
                    return new SessionLoadPayload(cards, deckTitle, resolvedLanguage, hasTtsVoice);
                },
                payload -> {
                    if (generation != loadGeneration) {
                        return;
                    }
                    applyLoadedSession(payload);
                },
                error -> {
                    if (generation != loadGeneration) {
                        return;
                    }
                    loaded = true;
                    showEmptyPane();
                    showError(error);
                }
        );
    }

    @Override
    public Node getRootNode() {
        return freeFlashRootPane;
    }

    @Override
    public boolean hasActiveSession() {
        return sessionActive && !sessionCompleted;
    }

    @Override
    public boolean confirmExitIfNeeded() {
        // Phiên Thẻ ghi nhớ tự do cho phép rời đi tức thì và tự động lưu tiến độ dở dang nếu đã phân loại >= 1 thẻ
        return true;
    }

    @Override
    public void finishAndCleanup() {
        stopTtsPlayback();
        if (freeFlashcardPanel != null) {
            MotionHelper.cancelAndReset(freeFlashcardPanel);
        }
        if (!sessionSaved && sortedCount >= 1 && currentRequest != null) {
            PracticeSession partialSession = buildPracticeSessionSnapshot();
            sessionSaved = true;
            backgroundTaskExecutor.submitFireAndForget(
                    () -> practiceSessionService.savePracticeSession(partialSession));
        }
        sessionActive = false;
    }

    @Override
    public boolean handleKeyEvent(KeyEvent event) {
        if (freeFlashRootPane == null || !freeFlashRootPane.isVisible() || freeFlashRootPane.getScene() == null) {
            return false;
        }
        if (event.getCode() == KeyCode.ESCAPE) {
            event.consume();
            handleExitSession();
            return true;
        }
        if (!freeFlashActivePane.isVisible()
                || !sessionActive
                || sessionCompleted
                || getCurrentCard() == null
                || isTypingInTextInput(event)
                || event.isControlDown()
                || event.isMetaDown()
                || event.isShortcutDown()
                || event.isAltDown()) {
            return false;
        }

        return switch (event.getCode()) {
            case SPACE -> {
                event.consume();
                handleFlipCard();
                yield true;
            }
            case DIGIT1, NUMPAD1, LEFT -> {
                event.consume();
                handleMarkStillLearning();
                yield true;
            }
            case DIGIT2, NUMPAD2, RIGHT -> {
                event.consume();
                handleMarkKnow();
                yield true;
            }
            case R -> {
                event.consume();
                handleReplayAudio();
                yield true;
            }
            case S -> {
                event.consume();
                handleToggleStar();
                yield true;
            }
            default -> false;
        };
    }

    @Override
    public void refreshLocalization() {
        updateHeaderDeckTitle();
        syncToggleButtonsUi();
        updateStarButtonUi();
        updateTooltipsText();
        if (sessionCompleted) {
            renderCompletionScreen();
        } else if (sessionActive && getCurrentCard() != null) {
            renderCurrentCard(false);
        }
    }

    /**
     * Lật giữa mặt trước và mặt sau của thẻ hiện tại bằng hiệu ứng lật mượt của MotionHelper.
     */
    @FXML
    public void handleFlipCard() {
        if (!sessionActive || sessionCompleted || getCurrentCard() == null) {
            return;
        }
        cardFlipped = !cardFlipped;
        if (freeFlashcardPanel.getScene() != null) {
            MotionHelper.animateFlashcardFlip(freeFlashcardPanel, this::applyFlipVisibility);
        } else {
            applyFlipVisibility();
        }
    }

    /**
     * Đánh dấu thẻ hiện tại là Đang học (Still Learning) để có thể ôn lại sau lượt này và chuyển sang thẻ tiếp theo.
     */
    @FXML
    public void handleMarkStillLearning() {
        PracticeCard card = getCurrentCard();
        if (!sessionActive || sessionCompleted || card == null) {
            return;
        }
        stillLearningCards.add(card);
        sortedCount++;
        advanceToNextCard();
    }

    /**
     * Đánh dấu thẻ hiện tại là Đã biết (Know) và chuyển sang thẻ tiếp theo.
     */
    @FXML
    public void handleMarkKnow() {
        PracticeCard card = getCurrentCard();
        if (!sessionActive || sessionCompleted || card == null) {
            return;
        }
        knowCount++;
        sortedCount++;
        advanceToNextCard();
    }

    /**
     * Bật hoặc tắt chế độ trộn thứ tự các thẻ còn lại trong lượt luyện tập hiện tại.
     */
    @FXML
    public void handleToggleShuffle() {
        if (freeFlashShuffleButton == null) {
            return;
        }
        shuffleEnabled = freeFlashShuffleButton.isSelected();
        if (!sessionActive || sessionCompleted || activeQueue.isEmpty() || currentIndex >= activeQueue.size()) {
            return;
        }

        List<PracticeCard> remaining = new ArrayList<>(activeQueue.subList(currentIndex, activeQueue.size()));
        if (remaining.size() >= 2) {
            if (shuffleEnabled) {
                List<PracticeCard> originalOrder = List.copyOf(remaining);
                shuffleDistinctOrder(remaining, originalOrder);
            } else {
                // Khôi phục thứ tự gốc của các thẻ chưa phân loại theo đúng danh sách nguồn của lượt
                Set<Long> remainingIds = new HashSet<>(remaining.size());
                for (PracticeCard card : remaining) {
                    remainingIds.add(card.cardId());
                }
                List<PracticeCard> restored = new ArrayList<>(remaining.size());
                for (PracticeCard card : roundSourceCards) {
                    if (remainingIds.remove(card.cardId())) {
                        restored.add(card);
                    }
                }
                remaining = restored;
            }
            for (int i = 0; i < remaining.size(); i++) {
                activeQueue.set(currentIndex + i, remaining.get(i));
            }
        }

        stopTtsPlayback();
        cardFlipped = false;
        renderCurrentCard(false);
        if (autoPlayEnabled && ttsVoiceAvailable) {
            handleReplayAudio();
        }
    }

    /**
     * Chuyển đổi chiều hiển thị giữa Thuật ngữ trước (Term first) và Nghĩa trước (Meaning first).
     */
    @FXML
    public void handleToggleFlipSide() {
        if (freeFlashFlipSideButton == null) {
            return;
        }
        meaningFirst = freeFlashFlipSideButton.isSelected();
        updateFlipSideButtonText();
        if (sessionActive && !sessionCompleted && getCurrentCard() != null) {
            cardFlipped = false;
            renderCurrentCard(false);
        }
    }

    /**
     * Bật hoặc tắt hiển thị cách đọc / phiên âm IPA ngay ở mặt trước thẻ.
     */
    @FXML
    public void handleToggleShowReading() {
        if (freeFlashShowReadingButton == null) {
            return;
        }
        showReadingEnabled = freeFlashShowReadingButton.isSelected();
        if (sessionActive && !sessionCompleted && getCurrentCard() != null) {
            renderCardFront(getCurrentCard());
        }
    }

    /**
     * Bật hoặc tắt tự động phát âm TTS ngoại tuyến khi chuyển thẻ (chỉ bật khi có giọng đọc khả dụng).
     */
    @FXML
    public void handleToggleAutoPlay() {
        if (freeFlashAutoPlayButton == null) {
            return;
        }
        if (!ttsVoiceAvailable) {
            autoPlayEnabled = false;
            freeFlashAutoPlayButton.setSelected(false);
            showAudioStatus(localizationManager.get("study.direction.audioUnavailableTooltip"), true);
            return;
        }
        autoPlayEnabled = freeFlashAutoPlayButton.isSelected();
        if (autoPlayEnabled && sessionActive && !sessionCompleted && getCurrentCard() != null) {
            handleReplayAudio();
        }
    }

    /**
     * Bật hoặc tắt hiển thị Furigana phía trên chữ Hán (chỉ khả dụng khi ngôn ngữ học là tiếng Nhật JA).
     */
    @FXML
    public void handleToggleFurigana() {
        if (freeFlashFuriganaButton == null) {
            return;
        }
        if (activeLanguage != TargetLanguage.JA) {
            furiganaEnabled = false;
            freeFlashFuriganaButton.setSelected(false);
            return;
        }
        furiganaEnabled = freeFlashFuriganaButton.isSelected();
        if (sessionActive && !sessionCompleted && getCurrentCard() != null) {
            renderCardFront(getCurrentCard());
            renderCardBack(getCurrentCard());
            applyFlipVisibility();
        }
    }

    /**
     * Đánh dấu sao hoặc bỏ gắn sao thẻ hiện tại và lưu bền vững xuống SQLite ở luồng nền.
     */
    @FXML
    public void handleToggleStar() {
        PracticeCard currentCard = getCurrentCard();
        if (!sessionActive || sessionCompleted || currentCard == null || cardService == null || togglingStar) {
            return;
        }
        long cardId = currentCard.cardId();
        boolean previousStarred = isCurrentCardStarred();
        boolean nextStarred = !previousStarred;

        togglingStar = true;
        starStatesByCardId.put(cardId, nextStarred);
        updateStarButtonUi();
        if (freeFlashStarButton != null) {
            freeFlashStarButton.setDisable(true);
        }

        backgroundTaskExecutor.runAsync(
                () -> cardService.setStarred(cardId, nextStarred),
                updated -> {
                    togglingStar = false;
                    if (!Boolean.TRUE.equals(updated)) {
                        starStatesByCardId.put(cardId, previousStarred);
                    }
                    updateStarButtonUi();
                },
                error -> {
                    togglingStar = false;
                    starStatesByCardId.put(cardId, previousStarred);
                    updateStarButtonUi();
                    showError(error);
                }
        );
    }

    /**
     * Phát lại âm thanh TTS ngoại tuyến cho thuật ngữ của thẻ hiện tại ngoài luồng giao diện JavaFX.
     */
    @FXML
    public void handleReplayAudio() {
        PracticeCard currentCard = getCurrentCard();
        if (currentCard == null) {
            return;
        }
        if (ttsManager == null) {
            showAudioStatus(localizationManager.get("tts.status.disabled"), true);
            return;
        }
        String textToSpeak = currentCard.term();
        TargetLanguage language = currentCard.targetLanguage();
        long generation = ++ttsPlaybackGeneration;
        if (freeFlashReplayAudioButton != null) {
            freeFlashReplayAudioButton.setDisable(true);
        }
        showAudioStatus(localizationManager.get("study.audio.playing"), false);

        backgroundTaskExecutor.runAsync(
                () -> ttsManager.speak(textToSpeak, language),
                result -> handleTtsPlaybackResult(generation, result),
                error -> {
                    if (generation != ttsPlaybackGeneration) {
                        return;
                    }
                    if (freeFlashReplayAudioButton != null) {
                        freeFlashReplayAudioButton.setDisable(false);
                    }
                    showAudioStatus(localizationManager.get("tts.status.failed"), true);
                }
        );
    }

    /**
     * Bắt đầu lượt ôn mới chỉ chứa các thẻ người học vừa đánh dấu Đang học (Still Learning).
     */
    @FXML
    public void handleReviewStillLearning() {
        if (stillLearningCards.isEmpty()) {
            return;
        }
        beginRound(List.copyOf(stillLearningCards));
    }

    /**
     * Khởi động lại lượt học với toàn bộ thẻ ban đầu của phiên.
     */
    @FXML
    public void handleRestartAll() {
        if (allSessionCards.isEmpty()) {
            return;
        }
        beginRound(allSessionCards);
    }

    /**
     * Chuyển nhanh sang chế độ Học thích ứng (Learn Mode) cho bộ thẻ đơn hiện tại nếu chế độ đã được đăng ký.
     */
    @FXML
    public void handleLaunchLearnMode() {
        if (currentRequest == null
                || currentRequest.deckId() == null
                || onLaunchLearnMode == null
                || !learnModeAvailableSupplier.getAsBoolean()) {
            return;
        }
        Long targetDeckId = currentRequest.deckId();
        finishAndCleanup();
        onLaunchLearnMode.accept(targetDeckId);
    }

    /**
     * Thoát phiên học hiện tại (lưu tiến độ dở dang nếu đã phân loại ít nhất 1 thẻ) và quay về màn hình chọn chế độ.
     */
    @FXML
    public void handleExitSession() {
        finishAndCleanup();
        if (onReturnToLauncher != null) {
            onReturnToLauncher.run();
        }
    }

    @FXML
    private void handleBackToHub() {
        handleExitSession();
    }

    /**
     * Kiểm tra dữ liệu thẻ ban đầu của phiên đã tải xong hay chưa.
     *
     * @return true nếu luồng nạp thẻ đã hoàn tất
     */
    public boolean isLoaded() {
        return loaded;
    }

    /**
     * Kiểm tra thẻ hiện tại có đang mở ở mặt sau hay không.
     *
     * @return true nếu mặt sau đang được hiển thị
     */
    public boolean isCardFlipped() {
        return cardFlipped;
    }

    /**
     * Kiểm tra lượt thẻ hiện tại đã hoàn thành và chuyển sang màn hình tổng kết hay chưa.
     *
     * @return true nếu đã hoàn thành lượt
     */
    public boolean isSessionCompleted() {
        return sessionCompleted;
    }

    /**
     * Kiểm tra tùy chọn trộn thẻ có đang bật hay không.
     *
     * @return true nếu đang bật trộn thẻ
     */
    public boolean isShuffleEnabled() {
        return shuffleEnabled;
    }

    /**
     * Kiểm tra chiều hiển thị có đang là Nghĩa trước hay không.
     *
     * @return true nếu Nghĩa hiển thị ở mặt trước
     */
    public boolean isMeaningFirst() {
        return meaningFirst;
    }

    /**
     * Kiểm tra tùy chọn hiện cách đọc trên mặt trước có đang bật hay không.
     *
     * @return true nếu đang bật hiện cách đọc
     */
    public boolean isShowReadingEnabled() {
        return showReadingEnabled;
    }

    /**
     * Kiểm tra tùy chọn tự động phát âm TTS có đang bật hay không.
     *
     * @return true nếu đang bật tự động phát âm
     */
    public boolean isAutoPlayEnabled() {
        return autoPlayEnabled;
    }

    /**
     * Kiểm tra tùy chọn Furigana (chỉ tiếng Nhật) có đang bật hay không.
     *
     * @return true nếu Furigana đang bật
     */
    public boolean isFuriganaEnabled() {
        return furiganaEnabled;
    }

    /**
     * Kiểm tra thẻ đang hiển thị có được gắn sao hay không.
     *
     * @return true nếu thẻ hiện tại đang được gắn sao
     */
    public boolean isCurrentCardStarred() {
        PracticeCard card = getCurrentCard();
        if (card == null) {
            return false;
        }
        return starStatesByCardId.getOrDefault(card.cardId(), card.starred());
    }

    /**
     * Trả về chỉ số 0-based của thẻ đang hiển thị trong lượt hiện tại.
     *
     * @return chỉ số thẻ hiện tại
     */
    public int getCurrentCardIndex() {
        return currentIndex;
    }

    /**
     * Trả về tổng số thẻ trong lượt học hiện tại.
     *
     * @return tổng số thẻ của lượt
     */
    public int getTotalCardsInRound() {
        return activeQueue.size();
    }

    /**
     * Trả về số thẻ đã đánh dấu Đã biết (Know) trong lượt hiện tại.
     *
     * @return số thẻ Đã biết
     */
    public int getKnowCount() {
        return knowCount;
    }

    /**
     * Trả về số thẻ đã đánh dấu Đang học (Still Learning) trong lượt hiện tại.
     *
     * @return số thẻ Đang học
     */
    public int getStillLearningCount() {
        return stillLearningCards.size();
    }

    /**
     * Trả về thẻ đang hiển thị hiện tại hoặc null nếu phiên chưa sẵn sàng hoặc đã hoàn thành.
     *
     * @return thẻ hiện tại hoặc null
     */
    public PracticeCard getCurrentCard() {
        if (currentIndex < 0 || currentIndex >= activeQueue.size()) {
            return null;
        }
        return activeQueue.get(currentIndex);
    }

    /**
     * Trả về bản sao bất biến của hàng đợi thẻ trong lượt hiện tại (hữu ích cho kiểm thử trộn thẻ).
     *
     * @return danh sách thẻ theo thứ tự hiện hành
     */
    public List<PracticeCard> getActiveQueueSnapshot() {
        return List.copyOf(activeQueue);
    }

    /**
     * Trả về ngôn ngữ đang học của phiên hiện tại.
     *
     * @return ngôn ngữ đích (JA hoặc EN)
     */
    public TargetLanguage getActiveLanguage() {
        return activeLanguage;
    }

    private void applyLoadedSession(SessionLoadPayload payload) {
        this.activeLanguage = payload.resolvedLanguage();
        this.resolvedDeckTitle = payload.deckTitle();
        this.ttsVoiceAvailable = payload.hasTtsVoice();
        this.autoPlayEnabled = currentRequest != null
                && currentRequest.direction() == PromptDirection.AUDIO_TO_TERM
                && ttsVoiceAvailable;
        this.loaded = true;

        updateHeaderDeckTitle();
        updateFuriganaToggleVisibility();
        syncToggleButtonsUi();
        updateTooltipsText();

        if (payload.cards().isEmpty()) {
            showEmptyPane();
            return;
        }

        this.allSessionCards = List.copyOf(payload.cards());
        this.starStatesByCardId.clear();
        for (PracticeCard card : allSessionCards) {
            starStatesByCardId.put(card.cardId(), card.starred());
        }
        beginRound(allSessionCards);
    }

    private void beginRound(List<PracticeCard> sourceCards) {
        stopTtsPlayback();
        hideAudioStatus();

        this.roundSourceCards = List.copyOf(sourceCards);
        this.activeQueue.clear();
        this.activeQueue.addAll(this.roundSourceCards);
        if (shuffleEnabled && activeQueue.size() >= 2) {
            List<PracticeCard> originalOrder = List.copyOf(activeQueue);
            shuffleDistinctOrder(activeQueue, originalOrder);
        }

        this.stillLearningCards.clear();
        this.currentIndex = 0;
        this.knowCount = 0;
        this.sortedCount = 0;
        this.cardFlipped = false;
        this.sessionCompleted = false;
        this.sessionSaved = false;
        this.sessionActive = true;
        this.startedAt = clock.instant();
        this.lastRoundDurationMs = 0L;

        showActivePane();
        renderCurrentCard(false);
        if (autoPlayEnabled && ttsVoiceAvailable) {
            handleReplayAudio();
        }
    }

    private void advanceToNextCard() {
        stopTtsPlayback();
        hideAudioStatus();
        if (freeFlashcardPanel != null) {
            MotionHelper.cancelAndReset(freeFlashcardPanel);
        }
        cardFlipped = false;
        currentIndex++;

        if (currentIndex >= activeQueue.size()) {
            completeRound();
            return;
        }
        renderCurrentCard(true);
        if (autoPlayEnabled && ttsVoiceAvailable) {
            handleReplayAudio();
        }
    }

    private void completeRound() {
        sessionCompleted = true;
        sessionActive = false;
        updateProgressUi();

        PracticeSession completedSession = buildPracticeSessionSnapshot();
        lastRoundDurationMs = completedSession.durationMs();
        if (!sessionSaved && completedSession.totalItems() > 0) {
            sessionSaved = true;
            backgroundTaskExecutor.runAsync(
                    () -> practiceSessionService.savePracticeSession(completedSession),
                    saved -> { },
                    this::showError
            );
        }

        renderCompletionScreen();
        showCompletePane();
        if (freeFlashCompleteCard != null && freeFlashCompleteCard.getScene() != null) {
            MotionHelper.animateCelebration(freeFlashCompleteCard);
        }
    }

    private PracticeSession buildPracticeSessionSnapshot() {
        Instant now = clock.instant();
        Instant safeStart = startedAt == null ? now : startedAt;
        Instant safeEnd = now.isBefore(safeStart) ? safeStart : now;
        long durationMs = Math.max(0L, Duration.between(safeStart, safeEnd).toMillis());
        double scorePercent = sortedCount <= 0
                ? 0.0
                : Math.min(100.0, Math.max(0.0, (knowCount * 100.0) / sortedCount));

        return new PracticeSession(
                null,
                currentRequest == null ? null : currentRequest.deckId(),
                activeLanguage,
                PracticeSession.MODE_FREE_FLASHCARD,
                currentRequest == null ? PracticeSession.SCOPE_ALL_ACTIVE : currentRequest.scope().name(),
                resolveSavedPromptDirection(),
                sortedCount,
                knowCount,
                scorePercent,
                durationMs,
                safeStart,
                safeEnd
        );
    }

    private String resolveSavedPromptDirection() {
        if (meaningFirst) {
            return PromptDirection.MEANING_TO_TERM.name();
        }
        if (currentRequest != null) {
            PromptDirection initial = currentRequest.direction();
            if (initial == PromptDirection.TERM_TO_READING && activeLanguage == TargetLanguage.JA) {
                return PromptDirection.TERM_TO_READING.name();
            }
            if (initial == PromptDirection.AUDIO_TO_TERM && autoPlayEnabled) {
                return PromptDirection.AUDIO_TO_TERM.name();
            }
        }
        return PromptDirection.TERM_TO_MEANING.name();
    }

    private void renderCurrentCard(boolean animateAdvance) {
        PracticeCard card = getCurrentCard();
        if (card == null) {
            return;
        }

        updateHeaderDeckTitle();
        freeFlashCardTypeBadge.setText(localizationManager.get("cardType." + card.cardType().name()));
        if (card.level() != null) {
            freeFlashCardLevelBadge.setText(card.level().code());
            freeFlashCardLevelBadge.setVisible(true);
            freeFlashCardLevelBadge.setManaged(true);
        } else {
            freeFlashCardLevelBadge.setText("");
            freeFlashCardLevelBadge.setVisible(false);
            freeFlashCardLevelBadge.setManaged(false);
        }

        updateProgressUi();
        updateStarButtonUi();
        renderCardFront(card);
        renderCardBack(card);
        applyFlipVisibility();
        if (ttsManager != null && !autoPlayEnabled) {
            ttsManager.prefetchAsync(card.term(), card.targetLanguage());
        }

        if (animateAdvance && freeFlashcardPanel != null && freeFlashcardPanel.getScene() != null) {
            MotionHelper.animateCardAdvance(freeFlashcardPanel);
        }
    }

    private void renderCardFront(PracticeCard card) {
        if (meaningFirst) {
            freeFlashFrontCueLabel.setText(localizationManager.get("practice.flashcards.frontCueMeaning"));
            freeFlashFuriganaHost.setVisible(false);
            freeFlashFuriganaHost.setManaged(false);
            freeFlashFrontTermLabel.setText(card.meaning());
            freeFlashFrontTermLabel.setVisible(true);
            freeFlashFrontTermLabel.setManaged(true);

            // Chiều Nghĩa trước không bao giờ hiển thị cách đọc trên mặt trước để tránh lộ đáp án
            freeFlashFrontReadingLabel.setText("");
            freeFlashFrontReadingLabel.setVisible(false);
            freeFlashFrontReadingLabel.setManaged(false);
        } else {
            freeFlashFrontCueLabel.setText(localizationManager.get("practice.flashcards.frontCueTerm"));
            boolean useFurigana = activeLanguage == TargetLanguage.JA
                    && furiganaEnabled
                    && card.isJapanese();
            if (useFurigana) {
                populateFuriganaView(frontFuriganaView, card);
                freeFlashFuriganaHost.setVisible(true);
                freeFlashFuriganaHost.setManaged(true);
                freeFlashFrontTermLabel.setVisible(false);
                freeFlashFrontTermLabel.setManaged(false);
            } else {
                freeFlashFuriganaHost.setVisible(false);
                freeFlashFuriganaHost.setManaged(false);
                freeFlashFrontTermLabel.setText(card.term());
                freeFlashFrontTermLabel.setVisible(true);
                freeFlashFrontTermLabel.setManaged(true);
            }

            // Mặc định ẩn hoàn toàn cách đọc ở mặt trước cho đến khi người dùng bật Hiện cách đọc
            boolean showReadingNow = showReadingEnabled && card.hasReading();
            freeFlashFrontReadingLabel.setText(showReadingNow ? card.reading() : "");
            freeFlashFrontReadingLabel.setVisible(showReadingNow);
            freeFlashFrontReadingLabel.setManaged(showReadingNow);
        }

        boolean hasPos = !card.partOfSpeech().isBlank();
        freeFlashFrontPosLabel.setText(hasPos ? card.partOfSpeech() : "");
        freeFlashFrontPosLabel.setVisible(hasPos);
        freeFlashFrontPosLabel.setManaged(hasPos);
        freeFlashFrontHintLabel.setText(localizationManager.get("practice.flashcards.clickToFlip"));
    }

    private void renderCardBack(PracticeCard card) {
        freeFlashBackContentBox.getChildren().clear();

        if (meaningFirst) {
            freeFlashBackCueLabel.setText(localizationManager.get("practice.flashcards.backCueTerm"));
            if (activeLanguage == TargetLanguage.JA && furiganaEnabled && card.isJapanese()) {
                FuriganaView backFurigana = new FuriganaView();
                backFurigana.setId("freeFlashBackFuriganaView");
                backFurigana.getStyleClass().add("free-flashcard-furigana");
                backFurigana.setAlignment(Pos.CENTER_LEFT);
                backFurigana.setShowFurigana(true);
                populateFuriganaView(backFurigana, card, Pos.BOTTOM_LEFT);
                freeFlashBackContentBox.getChildren().add(backFurigana);
            } else {
                Label termLabel = new Label(card.term());
                termLabel.setId("freeFlashBackTermLabel");
                termLabel.getStyleClass().add("study-back-meaning");
                termLabel.setWrapText(true);
                SelectableTextHelper.makeSelectable(termLabel);
                freeFlashBackContentBox.getChildren().add(termLabel);
            }
            addBackReadingIfPresent(card);
        } else {
            freeFlashBackCueLabel.setText(localizationManager.get("practice.flashcards.backCueMeaning"));
            addBackReadingIfPresent(card);
            Label meaningLabel = new Label(card.meaning());
            meaningLabel.setId("freeFlashBackMeaningLabel");
            meaningLabel.getStyleClass().add("study-back-meaning");
            meaningLabel.setWrapText(true);
            SelectableTextHelper.makeSelectable(meaningLabel);
            freeFlashBackContentBox.getChildren().add(meaningLabel);
        }

        if (!card.extraMeanings().isEmpty()) {
            StringBuilder extraBuilder = new StringBuilder();
            for (String extra : card.extraMeanings()) {
                if (!extraBuilder.isEmpty()) {
                    extraBuilder.append("\n");
                }
                extraBuilder.append("- ").append(extra);
            }
            addBackDetailSection(
                    localizationManager.get("cards.preview.meanings"),
                    extraBuilder.toString(),
                    "freeFlashExtraMeaningsBlock"
            );
        }

        if (!card.examples().isEmpty()) {
            VBox examplesBox = new VBox(8);
            examplesBox.setId("freeFlashExamplesBlock");
            Label heading = new Label(localizationManager.get("cards.preview.examples"));
            heading.getStyleClass().add("study-detail-heading");
            examplesBox.getChildren().add(heading);

            for (PracticeExample example : card.examples()) {
                VBox exRow = new VBox(2);
                exRow.getStyleClass().add("study-example-row");
                Label sentenceLabel = new Label(example.sentence());
                sentenceLabel.getStyleClass().add("study-example-sentence");
                sentenceLabel.setWrapText(true);
                SelectableTextHelper.makeSelectable(sentenceLabel);
                exRow.getChildren().add(sentenceLabel);

                if (!example.translation().isBlank()) {
                    Label translationLabel = new Label(example.translation());
                    translationLabel.getStyleClass().add("muted-label");
                    translationLabel.setWrapText(true);
                    SelectableTextHelper.makeSelectable(translationLabel);
                    exRow.getChildren().add(translationLabel);
                }
                examplesBox.getChildren().add(exRow);
            }
            freeFlashBackContentBox.getChildren().add(examplesBox);
        }

        // Chỉ hiển thị dải chip chữ Hán Kanji ở chế độ tiếng Nhật (JA)
        if (activeLanguage == TargetLanguage.JA && card.isJapanese()) {
            VBox kanjiChipSection = KanjiDetailDialog.createKanjiChipSection(
                    card.term(),
                    this::getWindow,
                    kanjiLookupService,
                    dictionaryLookupService,
                    radicalService,
                    ttsManager,
                    deckService,
                    cardService,
                    localizationManager,
                    themeManager,
                    backgroundTaskExecutor
            );
            if (kanjiChipSection != null) {
                kanjiChipSection.setId("freeFlashKanjiChipsSection");
                freeFlashBackContentBox.getChildren().add(kanjiChipSection);
            }
        }
    }

    private void addBackReadingIfPresent(PracticeCard card) {
        if (!card.hasReading()) {
            return;
        }
        Label readingLabel = new Label(card.reading());
        readingLabel.setId("freeFlashBackReadingLabel");
        readingLabel.getStyleClass().add("study-back-reading");
        readingLabel.setWrapText(true);
        SelectableTextHelper.makeSelectable(readingLabel);
        freeFlashBackContentBox.getChildren().add(readingLabel);
    }

    private void addBackDetailSection(String headingText, String bodyText, String blockId) {
        VBox section = new VBox(4);
        section.setId(blockId);
        section.getStyleClass().add("study-detail-block");
        Label heading = new Label(headingText);
        heading.getStyleClass().add("study-detail-heading");
        Label body = new Label(bodyText);
        body.getStyleClass().add("study-detail-body");
        body.setWrapText(true);
        SelectableTextHelper.makeSelectable(body);
        section.getChildren().addAll(heading, body);
        freeFlashBackContentBox.getChildren().add(section);
    }

    private void populateFuriganaView(FuriganaView view, PracticeCard card) {
        populateFuriganaView(view, card, Pos.BOTTOM_CENTER);
    }

    private void populateFuriganaView(FuriganaView view, PracticeCard card, Pos lineAlignment) {
        FuriganaSegment segment = furiganaSegmentBuilder.buildSegment(card.term(), card.reading());
        view.setShowFurigana(true);
        view.setSegments(List.of(segment));
        for (Node child : view.getChildren()) {
            if (child instanceof FlowPane linePane) {
                linePane.setAlignment(lineAlignment);
            }
        }
    }

    private void applyFlipVisibility() {
        freeFlashFrontPane.setVisible(!cardFlipped);
        freeFlashFrontPane.setManaged(!cardFlipped);
        freeFlashBackPane.setVisible(cardFlipped);
        freeFlashBackPane.setManaged(cardFlipped);
    }

    private void updateProgressUi() {
        int total = activeQueue.size();
        int displayIndex = total == 0 ? 0 : Math.min(currentIndex + 1, total);
        freeFlashProgressCounterLabel.setText(displayIndex + " / " + total);
        freeFlashKnowTallyLabel.setText(localizationManager.get("practice.flashcards.tallyKnow", knowCount));
        freeFlashLearningTallyLabel.setText(
                localizationManager.get("practice.flashcards.tallyLearning", stillLearningCards.size()));

        double progress = total <= 0 ? 0.0 : Math.min(1.0, (double) sortedCount / total);
        if (freeFlashProgressBar.getScene() != null && sortedCount > 0) {
            MotionHelper.animateProgressBar(freeFlashProgressBar, progress);
        } else {
            freeFlashProgressBar.setProgress(progress);
        }
    }

    private void renderCompletionScreen() {
        int learningCount = stillLearningCards.size();
        int total = activeQueue.size();
        int seconds = (int) Math.max(0L, lastRoundDurationMs / 1000L);

        freeFlashCompleteTitleLabel.setText(localizationManager.get("practice.flashcards.completeTitle"));
        if (learningCount == 0) {
            freeFlashCompleteSubtitleLabel.setText(
                    localizationManager.get("practice.flashcards.completeSubtitleAllKnown", total));
        } else {
            freeFlashCompleteSubtitleLabel.setText(
                    localizationManager.get("practice.flashcards.completeSubtitleMixed",
                            knowCount, total, learningCount));
        }

        freeFlashSummaryKnowValueLabel.setText(Integer.toString(knowCount));
        freeFlashSummaryLearningValueLabel.setText(Integer.toString(learningCount));
        freeFlashSummaryDurationValueLabel.setText(StudyIntervalFormatter.formatTimer(seconds));

        boolean hasStillLearning = learningCount > 0;
        freeFlashReviewLearningButton.setText(
                localizationManager.get("practice.flashcards.reviewStillLearning", learningCount));
        freeFlashReviewLearningButton.setVisible(hasStillLearning);
        freeFlashReviewLearningButton.setManaged(hasStillLearning);

        // Nếu không còn thẻ Đang học nào, nâng nút Học lại tất cả thành nút hành động chính nổi bật
        freeFlashRestartAllButton.getStyleClass().removeAll("primary-button", "secondary-button");
        freeFlashRestartAllButton.getStyleClass().add(hasStillLearning ? "secondary-button" : "primary-button");

        boolean showLearnCta = currentRequest != null
                && currentRequest.deckId() != null
                && onLaunchLearnMode != null
                && learnModeAvailableSupplier.getAsBoolean();
        freeFlashLaunchLearnButton.setVisible(showLearnCta);
        freeFlashLaunchLearnButton.setManaged(showLearnCta);
    }

    private void updateHeaderDeckTitle() {
        if (freeFlashDeckTitleLabel == null) {
            return;
        }
        if (resolvedDeckTitle != null && !resolvedDeckTitle.isBlank()) {
            freeFlashDeckTitleLabel.setText(resolvedDeckTitle);
        } else {
            freeFlashDeckTitleLabel.setText(localizationManager.get("practice.flashcards.allDecksTitle"));
        }
    }

    private void updateFuriganaToggleVisibility() {
        if (freeFlashFuriganaButton == null) {
            return;
        }
        // Cách ly nghiêm ngặt ngôn ngữ học JA/EN: ẩn hoàn toàn nút Furigana ở chế độ tiếng Anh
        boolean isJapanese = activeLanguage == TargetLanguage.JA;
        freeFlashFuriganaButton.setVisible(isJapanese);
        freeFlashFuriganaButton.setManaged(isJapanese);
        if (!isJapanese) {
            furiganaEnabled = false;
            freeFlashFuriganaButton.setSelected(false);
        }
    }

    private void syncToggleButtonsUi() {
        if (freeFlashShuffleButton != null) {
            freeFlashShuffleButton.setSelected(shuffleEnabled);
        }
        if (freeFlashFlipSideButton != null) {
            freeFlashFlipSideButton.setSelected(meaningFirst);
            updateFlipSideButtonText();
        }
        if (freeFlashShowReadingButton != null) {
            freeFlashShowReadingButton.setSelected(showReadingEnabled);
        }
        if (freeFlashAutoPlayButton != null) {
            freeFlashAutoPlayButton.setDisable(!ttsVoiceAvailable);
            freeFlashAutoPlayButton.setSelected(ttsVoiceAvailable && autoPlayEnabled);
        }
        if (freeFlashFuriganaButton != null) {
            freeFlashFuriganaButton.setSelected(activeLanguage == TargetLanguage.JA && furiganaEnabled);
        }
    }

    private void updateFlipSideButtonText() {
        if (freeFlashFlipSideButton == null) {
            return;
        }
        freeFlashFlipSideButton.setText(localizationManager.get(
                meaningFirst
                        ? "practice.flashcards.flipSideMeaningFirst"
                        : "practice.flashcards.flipSideTermFirst"));
    }

    private void updateStarButtonUi() {
        if (freeFlashStarButton == null) {
            return;
        }
        boolean starred = isCurrentCardStarred();
        freeFlashStarButton.getStyleClass().remove("study-star-button-active");
        if (starred) {
            freeFlashStarButton.getStyleClass().add("study-star-button-active");
        }
        freeFlashStarButton.setGraphic(createStarIcon(starred));
        freeFlashStarButton.setText(localizationManager.get(
                starred ? "study.star.remove" : "study.star.add"));
        if (starTooltip == null) {
            starTooltip = new Tooltip();
            freeFlashStarButton.setTooltip(starTooltip);
        }
        starTooltip.setText(localizationManager.get(
                starred ? "study.star.tooltipRemove" : "study.star.tooltipAdd"));

        boolean canToggle = cardService != null
                && !togglingStar
                && sessionActive
                && !sessionCompleted
                && getCurrentCard() != null;
        freeFlashStarButton.setDisable(!canToggle);
    }

    private void updateTooltipsText() {
        if (shuffleTooltip != null) {
            shuffleTooltip.setText(localizationManager.get("practice.flashcards.shuffleTooltip"));
        }
        if (flipSideTooltip != null) {
            flipSideTooltip.setText(localizationManager.get("practice.flashcards.flipSideTooltip"));
        }
        if (showReadingTooltip != null) {
            showReadingTooltip.setText(localizationManager.get("practice.flashcards.showReadingTooltip"));
        }
        if (autoPlayTooltip != null) {
            autoPlayTooltip.setText(localizationManager.get(
                    ttsVoiceAvailable
                            ? "practice.flashcards.autoPlayTooltip"
                            : "study.direction.audioUnavailableTooltip"));
        }
        if (furiganaTooltip != null) {
            furiganaTooltip.setText(localizationManager.get("practice.flashcards.furiganaTooltip"));
        }
    }

    private void configureIconsAndMotion() {
        freeFlashShuffleButton.setGraphic(VectorIconHelper.createIcon(Icon.SHUFFLE, 14.0));
        freeFlashFlipSideButton.setGraphic(VectorIconHelper.createIcon(Icon.REFRESH, 14.0));
        freeFlashAutoPlayButton.setGraphic(VectorIconHelper.createIcon(Icon.SPEAKER, 14.0));
        freeFlashExitButton.setGraphic(VectorIconHelper.createIcon(Icon.EXIT, 14.0));
        freeFlashReplayAudioButton.setGraphic(VectorIconHelper.createIcon(Icon.SPEAKER, 15.0));
        freeFlashStillLearningButton.setGraphic(VectorIconHelper.createIcon(Icon.ARROW_LEFT, 15.0));
        freeFlashKnowButton.setGraphic(VectorIconHelper.createIcon(Icon.CHECK, 15.0));
        freeFlashReviewLearningButton.setGraphic(VectorIconHelper.createIcon(Icon.REFRESH, 15.0, "vector-icon-white"));
        freeFlashRestartAllButton.setGraphic(VectorIconHelper.createIcon(Icon.REFRESH, 15.0));
        freeFlashLaunchLearnButton.setGraphic(VectorIconHelper.createIcon(Icon.SPARKLES, 15.0));
        freeFlashBackToHubButton.setGraphic(VectorIconHelper.createIcon(Icon.STUDY, 15.0));
        freeFlashEmptyBackButton.setGraphic(VectorIconHelper.createIcon(Icon.STUDY, 15.0, "vector-icon-white"));

        MotionHelper.installTactileFeedback(freeFlashStillLearningButton);
        MotionHelper.installTactileFeedback(freeFlashFlipButton);
        MotionHelper.installTactileFeedback(freeFlashKnowButton);
        MotionHelper.installTactileFeedback(freeFlashReviewLearningButton);
        MotionHelper.installTactileFeedback(freeFlashRestartAllButton);
        MotionHelper.installTactileFeedback(freeFlashLaunchLearnButton);
        MotionHelper.installTactileFeedback(freeFlashBackToHubButton);
        MotionHelper.installTactileFeedback(freeFlashEmptyBackButton);
    }

    private void configureFuriganaView() {
        frontFuriganaView = new FuriganaView();
        frontFuriganaView.setId("freeFlashFuriganaView");
        frontFuriganaView.getStyleClass().add("free-flashcard-furigana");
        frontFuriganaView.setAlignment(Pos.CENTER);
        frontFuriganaView.setShowFurigana(true);
        freeFlashFuriganaHost.getChildren().setAll(frontFuriganaView);
    }

    private void configureTtsSpeedSelector() {
        if (ttsManager == null || freeFlashTtsSpeedHost == null) {
            return;
        }
        ttsSpeedSelector = new TtsSpeedSelector(ttsManager, localizationManager, backgroundTaskExecutor);
        ttsSpeedSelector.getStyleClass().add("free-flashcard-no-flip");
        freeFlashTtsSpeedHost.getChildren().setAll(ttsSpeedSelector);
    }

    private void configureCardClickToFlip() {
        freeFlashcardPanel.setCursor(Cursor.HAND);
        freeFlashcardPanel.addEventHandler(MouseEvent.MOUSE_CLICKED, event -> {
            if (event.getButton() != MouseButton.PRIMARY || !event.isStillSincePress()) {
                return;
            }
            if (isClickInsideInteractiveChild(event.getTarget())) {
                return;
            }
            handleFlipCard();
        });
    }

    private boolean isClickInsideInteractiveChild(Object target) {
        if (!(target instanceof Node node)) {
            return false;
        }
        Node cursor = node;
        while (cursor != null && cursor != freeFlashcardPanel) {
            if (cursor instanceof ButtonBase
                    || cursor instanceof ComboBoxBase<?>
                    || cursor.getStyleClass().contains("kanji-chip")
                    || cursor.getStyleClass().contains("free-flashcard-no-flip")) {
                return true;
            }
            cursor = cursor.getParent();
        }
        return false;
    }

    private void bindStaticLabelsAndTooltips() {
        localizationManager.bind(freeFlashExitButton, "study.action.exit");
        localizationManager.bind(freeFlashShuffleButton, "practice.flashcards.shuffle");
        localizationManager.bind(freeFlashShowReadingButton, "practice.flashcards.showReading");
        localizationManager.bind(freeFlashAutoPlayButton, "practice.flashcards.autoPlay");
        localizationManager.bind(freeFlashFuriganaButton, "practice.flashcards.furigana");
        localizationManager.bind(freeFlashReplayAudioButton, "study.action.replayAudio");
        localizationManager.bind(freeFlashStillLearningButton, "practice.flashcards.stillLearningShortcut");
        localizationManager.bind(freeFlashFlipButton, "practice.flashcards.flipAction");
        localizationManager.bind(freeFlashKnowButton, "practice.flashcards.knowShortcut");
        localizationManager.bind(freeFlashShortcutFooterLabel, "practice.flashcards.shortcutsFooter");

        localizationManager.bind(freeFlashSummaryKnowCaptionLabel, "practice.flashcards.summaryKnow");
        localizationManager.bind(freeFlashSummaryLearningCaptionLabel, "practice.flashcards.summaryLearning");
        localizationManager.bind(freeFlashSummaryDurationCaptionLabel, "practice.flashcards.summaryDuration");
        localizationManager.bind(freeFlashRestartAllButton, "practice.flashcards.restartAll");
        localizationManager.bind(freeFlashLaunchLearnButton, "practice.flashcards.practiceInLearn");
        localizationManager.bind(freeFlashBackToHubButton, "practice.flashcards.backToHub");

        localizationManager.bind(freeFlashEmptyTitleLabel, "practice.flashcards.emptyTitle");
        localizationManager.bind(freeFlashEmptyDescriptionLabel, "practice.flashcards.emptyDescription");
        localizationManager.bind(freeFlashEmptyBackButton, "practice.flashcards.backToHub");

        shuffleTooltip = new Tooltip();
        freeFlashShuffleButton.setTooltip(shuffleTooltip);
        flipSideTooltip = new Tooltip();
        freeFlashFlipSideButton.setTooltip(flipSideTooltip);
        showReadingTooltip = new Tooltip();
        freeFlashShowReadingButton.setTooltip(showReadingTooltip);
        autoPlayTooltip = new Tooltip();
        freeFlashAutoPlayButton.setTooltip(autoPlayTooltip);
        furiganaTooltip = new Tooltip();
        freeFlashFuriganaButton.setTooltip(furiganaTooltip);
        updateTooltipsText();
    }

    private void shuffleDistinctOrder(List<PracticeCard> mutableList, List<PracticeCard> previousOrder) {
        if (mutableList.size() < 2) {
            return;
        }
        for (int attempt = 0; attempt < 5; attempt++) {
            Collections.shuffle(mutableList, shuffleRandom);
            if (!hasSameCardIdOrder(mutableList, previousOrder)) {
                return;
            }
        }
        // Bảo đảm thứ tự thay đổi rõ ràng khi danh sách rất nhỏ (2-3 thẻ) gặp hoán vị trùng ngẫu nhiên
        Collections.rotate(mutableList, 1);
    }

    private static boolean hasSameCardIdOrder(List<PracticeCard> first, List<PracticeCard> second) {
        if (first.size() != second.size()) {
            return false;
        }
        for (int i = 0; i < first.size(); i++) {
            if (first.get(i).cardId() != second.get(i).cardId()) {
                return false;
            }
        }
        return true;
    }

    private void handleTtsPlaybackResult(long generation, TtsPlaybackResult result) {
        if (generation != ttsPlaybackGeneration) {
            return;
        }
        if (freeFlashReplayAudioButton != null) {
            freeFlashReplayAudioButton.setDisable(false);
        }
        if (result == null) {
            showAudioStatus(localizationManager.get("tts.status.failed"), true);
            return;
        }
        if (result.cancelled() || result.succeeded()) {
            hideAudioStatus();
        } else {
            showAudioStatus(localizationManager.get(result.statusCode()), true);
        }
    }

    private void stopTtsPlayback() {
        ttsPlaybackGeneration++;
        if (ttsManager != null) {
            backgroundTaskExecutor.submitFireAndForget(ttsManager::stop);
        }
        if (freeFlashReplayAudioButton != null) {
            freeFlashReplayAudioButton.setDisable(false);
        }
    }

    private void showAudioStatus(String message, boolean errorStyle) {
        if (freeFlashAudioStatusLabel == null) {
            return;
        }
        freeFlashAudioStatusLabel.getStyleClass().removeAll("study-status-error", "study-status-info");
        freeFlashAudioStatusLabel.getStyleClass().add(errorStyle ? "study-status-error" : "study-status-info");
        freeFlashAudioStatusLabel.setText(message);
        freeFlashAudioStatusLabel.setVisible(true);
        freeFlashAudioStatusLabel.setManaged(true);
    }

    private void hideAudioStatus() {
        if (freeFlashAudioStatusLabel == null) {
            return;
        }
        freeFlashAudioStatusLabel.setText("");
        freeFlashAudioStatusLabel.setVisible(false);
        freeFlashAudioStatusLabel.setManaged(false);
    }

    private void showActivePane() {
        setPaneVisible(freeFlashActivePane, true);
        setPaneVisible(freeFlashCompletePane, false);
        setPaneVisible(freeFlashEmptyPane, false);
    }

    private void showCompletePane() {
        setPaneVisible(freeFlashActivePane, false);
        setPaneVisible(freeFlashCompletePane, true);
        setPaneVisible(freeFlashEmptyPane, false);
    }

    private void showEmptyPane() {
        setPaneVisible(freeFlashActivePane, false);
        setPaneVisible(freeFlashCompletePane, false);
        setPaneVisible(freeFlashEmptyPane, true);
    }

    private static void setPaneVisible(Node pane, boolean visible) {
        if (pane != null) {
            pane.setVisible(visible);
            pane.setManaged(visible);
        }
    }

    private boolean isTypingInTextInput(KeyEvent event) {
        Scene scene = freeFlashRootPane == null ? null : freeFlashRootPane.getScene();
        Node focusOwner = scene == null ? null : scene.getFocusOwner();
        boolean focusInEditableInput = focusOwner instanceof TextInputControl input && input.isEditable();
        boolean targetInEditableInput = event.getTarget() instanceof TextInputControl targetInput
                && targetInput.isEditable();
        return focusInEditableInput || targetInEditableInput;
    }

    private Window getWindow() {
        return freeFlashRootPane != null && freeFlashRootPane.getScene() != null
                ? freeFlashRootPane.getScene().getWindow()
                : null;
    }

    private void showError(Throwable error) {
        String message = error == null || error.getMessage() == null
                ? localizationManager.get("common.error")
                : error.getMessage();
        DialogHelper.showError(getWindow(), message, localizationManager, themeManager);
    }

    private static Node createStarIcon(boolean filled) {
        SVGPath path = new SVGPath();
        path.setContent(STAR_SVG_PATH);
        path.getStyleClass().add(filled ? "study-star-icon-filled" : "study-star-icon-outline");
        double scale = 15.0 / 24.0;
        path.setScaleX(scale);
        path.setScaleY(scale);

        Group scaledGroup = new Group(path);
        StackPane container = new StackPane(scaledGroup);
        container.setAlignment(Pos.CENTER);
        container.setMinSize(15.0, 15.0);
        container.setPrefSize(15.0, 15.0);
        container.setMaxSize(15.0, 15.0);
        container.setMouseTransparent(true);
        return container;
    }

    private record SessionLoadPayload(
            List<PracticeCard> cards,
            String deckTitle,
            TargetLanguage resolvedLanguage,
            boolean hasTtsVoice
    ) {
    }
}
