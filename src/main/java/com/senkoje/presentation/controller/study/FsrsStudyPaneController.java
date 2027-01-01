package com.senkoje.presentation.controller.study;

import com.senkoje.application.dto.CardExtraData;
import com.senkoje.application.dto.StudyCardItem;
import com.senkoje.application.dto.StudySessionSnapshot;
import com.senkoje.application.dto.StudySessionStatus;
import com.senkoje.application.dto.TypingPreferences;
import com.senkoje.application.service.AppSettingsService;
import com.senkoje.application.service.CardService;
import com.senkoje.application.service.DeckService;
import com.senkoje.application.service.DictionaryLookupService;
import com.senkoje.application.service.KanjiLookupService;
import com.senkoje.application.service.RadicalService;
import com.senkoje.application.service.StudySessionService;
import com.senkoje.domain.fsrs.SchedulingResult;
import com.senkoje.domain.model.Card;
import com.senkoje.domain.model.CardExample;
import com.senkoje.domain.model.CardMeaning;
import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.ReviewRating;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.service.TypingEvaluationOptions;
import com.senkoje.domain.service.TypingEvaluationResult;
import com.senkoje.domain.service.TypingEvaluator;
import com.senkoje.infrastructure.tts.TtsManager;
import com.senkoje.infrastructure.tts.TtsPlaybackResult;
import com.senkoje.infrastructure.tts.TtsVoice;
import com.senkoje.presentation.component.TtsSpeedSelector;
import com.senkoje.presentation.controller.CardEditorDialog;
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
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.SVGPath;
import javafx.stage.Window;

/**
 * Bộ điều khiển khung phiên ôn tập FSRS-6 chuyên biệt được tách từ StudyWorkspaceController:
 * quản lý hiển thị thẻ Vocabulary/Phrase/Grammar, lật thẻ, 4 nút chấm điểm FSRS-6 kèm xem trước khoảng cách,
 * gắn sao thẻ đang học (phím S), chế độ Dictation nâng cao (gợi ý từng ký tự, ghi đè đúng và nghe trước Audio-First),
 * chip Kanji có thể nhấp, tạm dừng/tiếp tục và màn hình tổng kết phiên học.
 */
public class FsrsStudyPaneController implements StudyModePane {

    private static final String STAR_SVG_PATH =
            "M12 2l3.09 6.26L22 9.27l-5 4.87 1.18 6.88L12 17.77l-6.18 3.25L7 14.14 2 9.27l6.91-1.01L12 2z";
    private static final String FEEDBACK_OVERRIDDEN = "dictation.feedback.overridden";

    private final StudySessionService studySessionService;
    private final DeckService deckService;
    private final AppSettingsService appSettingsService;
    private final TtsManager ttsManager;
    private final KanjiLookupService kanjiLookupService;
    private DictionaryLookupService dictionaryLookupService;
    private RadicalService radicalService;
    private CardService cardService;
    private final LocalizationManager localizationManager;
    private final ThemeManager themeManager;
    private final BackgroundTaskExecutor backgroundTaskExecutor;
    private final Runnable onReturnToLauncher;
    private final Runnable onNavigateDashboard;
    private final TypingEvaluator typingEvaluator = new TypingEvaluator();

    private StudySessionSnapshot currentSnapshot;
    private boolean answerRevealed = false;
    private boolean submittingReview = false;
    private boolean exitPendingAfterSubmit = false;
    private long ttsPlaybackGeneration = 0L;
    private long voiceProbeGeneration = 0L;
    private boolean dictationMode = false;
    private boolean audioFirstDictation = false;
    private boolean audioFirstRequestedOnStart = false;
    private TypingEvaluationResult lastDictationResult;
    private boolean dictationOverridden = false;
    private int dictationHintStep = 0;
    private TypingEvaluationOptions cachedTypingOptions = TypingEvaluationOptions.defaults();
    private final Map<TargetLanguage, Boolean> voiceAvailabilityByLanguage = new EnumMap<>(TargetLanguage.class);
    private final Map<Long, Boolean> cardStarOverrides = new HashMap<>();
    private boolean currentCardStarred = false;
    private boolean togglingStar = false;
    private long lastAutoPlayedPresentationSeq = -1L;
    private int displayedSeconds = 0;
    private Timeline sessionTimer;
    private Long leechBannerCardId;
    private String leechBannerCardTerm;
    private boolean leechBannerSuspended = false;

    @FXML
    private StackPane fsrsRootPane;
    @FXML
    private HBox leechBannerBox;
    @FXML
    private Label leechBannerLabel;
    @FXML
    private Button leechEditCardButton;
    @FXML
    private Button leechDismissButton;
    @FXML
    private VBox activeSessionPane;
    @FXML
    private Label sessionDeckTitleLabel;
    @FXML
    private Label cardTypeBadgeLabel;
    @FXML
    private Label cardLevelBadgeLabel;
    @FXML
    private Label progressSummaryLabel;
    @FXML
    private Label timerLabel;
    @FXML
    private Button toggleDictationButton;
    @FXML
    private ToggleButton dictationAudioFirstToggle;
    @FXML
    private Button replayAudioButton;
    @FXML
    private HBox ttsSpeedHost;
    private TtsSpeedSelector ttsSpeedSelector;
    @FXML
    private Button studyStarCardButton;
    @FXML
    private Button pauseResumeButton;
    @FXML
    private Button exitSessionButton;
    @FXML
    private Label audioStatusLabel;
    @FXML
    private HBox pausedBannerBox;
    @FXML
    private Label pausedBannerLabel;
    @FXML
    private Button resumeFromBannerButton;

    @FXML
    private VBox flashcardContainer;
    @FXML
    private VBox frontSectionBox;
    @FXML
    private Label frontTemplateCueLabel;
    @FXML
    private Label frontPrimaryLabel;
    @FXML
    private Label frontSecondaryLabel;
    @FXML
    private VBox dictationSectionBox;
    @FXML
    private TextField dictationInputField;
    @FXML
    private Button dictationHintButton;
    @FXML
    private Button checkDictationButton;
    @FXML
    private Label dictationHintLabel;
    @FXML
    private VBox dictationFeedbackBox;
    @FXML
    private Label dictationFeedbackTitleLabel;
    @FXML
    private Label dictationFeedbackDetailLabel;
    @FXML
    private Button dictationOverrideButton;
    @FXML
    private VBox backSectionBox;
    @FXML
    private VBox answerContentBox;

    @FXML
    private HBox revealButtonBox;
    @FXML
    private Button revealAnswerButton;
    @FXML
    private HBox ratingButtonsBox;
    @FXML
    private Button againButton;
    @FXML
    private Button hardButton;
    @FXML
    private Button goodButton;
    @FXML
    private Button easyButton;
    @FXML
    private Label activeShortcutFooterLabel;

    @FXML
    private VBox completePane;
    @FXML
    private Label completeTitleLabel;
    @FXML
    private Label completeSubtitleLabel;
    @FXML
    private Label summaryReviewedValueLabel;
    @FXML
    private Label summaryReviewedCaptionLabel;
    @FXML
    private Label summaryDurationValueLabel;
    @FXML
    private Label summaryDurationCaptionLabel;
    @FXML
    private HBox summaryBreakdownBox;
    @FXML
    private Button studyAnotherDeckButton;
    @FXML
    private Button backToDashboardButton;

    private Tooltip starButtonTooltip;
    private Tooltip audioFirstTooltip;

    /**
     * Khởi tạo bộ điều khiển khung ôn tập FSRS-6 với đầy đủ dịch vụ cần thiết.
     *
     * @param studySessionService dịch vụ quản lý phiên học FSRS-6
     * @param deckService dịch vụ bộ thẻ
     * @param appSettingsService dịch vụ cấu hình ứng dụng (có thể null)
     * @param ttsManager trình điều phối phát âm TTS ngoại tuyến (có thể null)
     * @param kanjiLookupService dịch vụ tra cứu Kanji (có thể null)
     * @param localizationManager trình quản lý đa ngôn ngữ
     * @param themeManager trình quản lý chủ đề
     * @param backgroundTaskExecutor bộ thực thi tác vụ nền
     * @param onReturnToLauncher hành động quay lại màn hình chọn chế độ
     * @param onNavigateDashboard hành động quay về Bảng điều khiển
     */
    public FsrsStudyPaneController(
            StudySessionService studySessionService,
            DeckService deckService,
            AppSettingsService appSettingsService,
            TtsManager ttsManager,
            KanjiLookupService kanjiLookupService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            Runnable onReturnToLauncher,
            Runnable onNavigateDashboard
    ) {
        this.studySessionService = Objects.requireNonNull(
                studySessionService, "studySessionService must not be null");
        this.deckService = Objects.requireNonNull(deckService, "deckService must not be null");
        this.appSettingsService = appSettingsService;
        this.ttsManager = ttsManager;
        this.kanjiLookupService = kanjiLookupService;
        this.localizationManager = Objects.requireNonNull(
                localizationManager, "localizationManager must not be null");
        this.themeManager = Objects.requireNonNull(themeManager, "themeManager must not be null");
        this.backgroundTaskExecutor = Objects.requireNonNull(
                backgroundTaskExecutor, "backgroundTaskExecutor must not be null");
        this.onReturnToLauncher = onReturnToLauncher;
        this.onNavigateDashboard = onNavigateDashboard;
    }

    /**
     * Gắn tùy chọn dịch vụ tra cứu từ điển cho hộp thoại chi tiết Kanji.
     *
     * @param dictionaryLookupService dịch vụ tra cứu từ điển (có thể null)
     */
    public void setDictionaryLookupService(DictionaryLookupService dictionaryLookupService) {
        this.dictionaryLookupService = dictionaryLookupService;
    }

    /**
     * Gắn tùy chọn dịch vụ 214 Bộ thủ Khang Hy cho hộp thoại chi tiết Kanji.
     *
     * @param radicalService dịch vụ bộ thủ (có thể null)
     */
    public void setRadicalService(RadicalService radicalService) {
        this.radicalService = radicalService;
    }

    /**
     * Gắn tùy chọn dịch vụ thẻ để hỗ trợ gắn sao thẻ trực tiếp và thêm thẻ từ hộp thoại Kanji.
     *
     * @param cardService dịch vụ thẻ học tập (có thể null)
     */
    public void setCardService(CardService cardService) {
        this.cardService = cardService;
        if (studyStarCardButton != null) {
            updateStarButtonUi();
        }
        if (leechBannerBox != null && leechBannerCardId != null) {
            updateLeechBannerUi();
        }
    }

    @FXML
    private void initialize() {
        configureIconsAndMotion();
        SelectableTextHelper.makeSelectable(frontPrimaryLabel, frontSecondaryLabel);
        bindLocalizedLabels();
        configureTtsSpeedSelector();
        configureSessionTimer();
        updateStarButtonUi();
        updateAudioFirstToggleUi(null);
    }

    @Override
    public Node getRootNode() {
        return fsrsRootPane;
    }

    @Override
    public boolean hasActiveSession() {
        return currentSnapshot != null && !currentSnapshot.isCompleted();
    }

    @Override
    public boolean confirmExitIfNeeded() {
        // Phiên ôn tập FSRS-6 lưu từng lượt đánh giá ngay lập tức nên luôn thoát an toàn không cần hỏi chặn
        return true;
    }

    @Override
    public void finishAndCleanup() {
        if (currentSnapshot == null || currentSnapshot.isCompleted()) {
            stopSessionTimer();
            stopTtsPlayback();
            return;
        }
        long sessionId = currentSnapshot.session().id();
        stopSessionTimer();
        stopTtsPlayback();
        currentSnapshot = null;
        answerRevealed = false;
        submittingReview = false;
        exitPendingAfterSubmit = false;
        cardStarOverrides.clear();
        clearLeechBanner();
        backgroundTaskExecutor.submitFireAndForget(() -> studySessionService.finishSession(sessionId));
    }

    @Override
    public boolean handleKeyEvent(KeyEvent event) {
        if (!activeSessionPane.isVisible() || fsrsRootPane == null || fsrsRootPane.getScene() == null) {
            return false;
        }
        if (event.getCode() == KeyCode.ESCAPE) {
            event.consume();
            if (submittingReview) {
                // Hoãn thoát phiên cho đến khi lượt đánh giá đang gửi hoàn tất để không làm mất dữ liệu
                exitPendingAfterSubmit = true;
            } else {
                handleExitSession();
            }
            return true;
        }

        // Phòng vệ kép đề phòng phương thức được gọi trực tiếp ngoài bộ lọc tập trung của StudyWorkspaceController
        if (isTypingInTextInput(event)
                || event.isControlDown()
                || event.isMetaDown()
                || event.isShortcutDown()
                || event.isAltDown()
                || currentSnapshot == null
                || currentSnapshot.isCompleted()) {
            return false;
        }
        if (currentSnapshot.status() == StudySessionStatus.PAUSED || submittingReview) {
            return false;
        }

        switch (event.getCode()) {
            case SPACE -> {
                // Luôn chặn Space lan xuống nút đang giữ tiêu điểm và chỉ lật thẻ khi đáp án chưa mở
                event.consume();
                if (!answerRevealed) {
                    handleRevealAnswer();
                }
                return true;
            }
            case DIGIT1, NUMPAD1 -> {
                if (answerRevealed) {
                    event.consume();
                    submitRating(ReviewRating.AGAIN);
                    return true;
                }
                return false;
            }
            case DIGIT2, NUMPAD2 -> {
                if (answerRevealed) {
                    event.consume();
                    submitRating(ReviewRating.HARD);
                    return true;
                }
                return false;
            }
            case DIGIT3, NUMPAD3 -> {
                if (answerRevealed) {
                    event.consume();
                    submitRating(ReviewRating.GOOD);
                    return true;
                }
                return false;
            }
            case DIGIT4, NUMPAD4 -> {
                if (answerRevealed) {
                    event.consume();
                    submitRating(ReviewRating.EASY);
                    return true;
                }
                return false;
            }
            case R -> {
                event.consume();
                handleReplayAudio();
                return true;
            }
            case S -> {
                event.consume();
                handleToggleStarCard();
                return true;
            }
            default -> {
                return false;
            }
        }
    }

    @Override
    public void refreshLocalization() {
        if (currentSnapshot != null) {
            if (currentSnapshot.isCompleted()) {
                renderCompletedSummary(currentSnapshot);
            } else {
                renderActiveSnapshot(currentSnapshot);
            }
        } else {
            updateStarButtonUi();
            updateAudioFirstToggleUi(null);
        }
        if (leechBannerCardId != null) {
            updateLeechBannerUi();
        }
    }

    /**
     * Đồng bộ thanh chọn tốc độ phát âm TTS từ cài đặt hiện hành.
     */
    public void syncTtsSpeedFromSettings() {
        if (ttsSpeedSelector != null) {
            ttsSpeedSelector.syncFromSettings();
        }
    }

    /**
     * Bắt đầu trực tiếp phiên ôn tập FSRS-6 cho một bộ thẻ chỉ định hoặc toàn bộ bộ thẻ.
     *
     * @param deckId mã bộ thẻ cần học (null để học toàn bộ bộ thẻ của ngôn ngữ đang học)
     * @param requestAudioFirst true nếu người dùng yêu cầu bật Nghe trước khi vào chế độ Dictation
     * @param onStartCompleted hàm gọi lại sau khi tác vụ khởi chạy kết thúc (có thể null)
     */
    public void startStudyForDeck(Long deckId, boolean requestAudioFirst, Runnable onStartCompleted) {
        syncTtsSpeedFromSettings();
        this.audioFirstRequestedOnStart = requestAudioFirst && dictationMode;
        this.audioFirstDictation = false;
        this.voiceAvailabilityByLanguage.clear();
        this.cardStarOverrides.clear();
        this.lastAutoPlayedPresentationSeq = -1L;

        Long previousId = currentSnapshot != null && !currentSnapshot.isCompleted()
                ? currentSnapshot.session().id()
                : null;
        if (previousId != null) {
            stopSessionTimer();
            stopTtsPlayback();
        }

        backgroundTaskExecutor.runAsync(
                () -> {
                    if (previousId != null) {
                        studySessionService.finishSession(previousId);
                    }
                    refreshTypingOptionsOffFxThread();
                    // Chỉ truyền bộ lọc ngôn ngữ đang học khi bắt đầu phiên tổng hợp Toàn bộ bộ thẻ
                    TargetLanguage languageFilter = deckId == null && appSettingsService != null
                            ? appSettingsService.getLearningLanguage()
                            : null;
                    return studySessionService.startSession(deckId, languageFilter);
                },
                snapshot -> {
                    if (onStartCompleted != null) {
                        onStartCompleted.run();
                    }
                    applyStartedSession(snapshot);
                },
                error -> {
                    if (onStartCompleted != null) {
                        onStartCompleted.run();
                    }
                    showError(error);
                }
        );
    }

    /**
     * Bật hoặc tắt chế độ luyện nghe chép / gõ đáp án (Dictation) trong phiên FSRS-6.
     *
     * @param enabled true để bật Dictation, false để quay về thẻ ghi nhớ thường
     */
    public void setDictationMode(boolean enabled) {
        this.dictationMode = enabled;
        if (!enabled) {
            this.audioFirstDictation = false;
            this.audioFirstRequestedOnStart = false;
        }
        resetDictationInputState();
        if (currentSnapshot != null && !currentSnapshot.isCompleted()) {
            renderActiveSnapshot(currentSnapshot);
            if (enabled && currentSnapshot.currentCard() != null) {
                probeVoicesForLanguageAsync(currentSnapshot.currentCard().deck().targetLanguage());
            }
        }
    }

    /**
     * Kiểm tra chế độ Dictation có đang bật hay không.
     *
     * @return true nếu đang ở chế độ Dictation
     */
    public boolean isDictationMode() {
        return dictationMode;
    }

    /**
     * Kiểm tra chế độ Nghe trước (Audio-First) trong Dictation có đang kích hoạt hay không.
     *
     * @return true nếu Audio-First đang bật
     */
    public boolean isAudioFirstDictation() {
        return audioFirstDictation;
    }

    /**
     * Kiểm tra trạng thái đánh dấu sao hiện tại của thẻ đang hiển thị.
     *
     * @return true nếu thẻ đang hiển thị được gắn sao
     */
    public boolean isCurrentCardStarred() {
        return currentCardStarred;
    }

    /**
     * Truy xuất kết quả chấm bài Dictation gần nhất (phục vụ kiểm thử tích hợp UI).
     *
     * @return kết quả chấm bài gần nhất hoặc null
     */
    public TypingEvaluationResult getLastDictationResult() {
        return lastDictationResult;
    }

    /**
     * Truy xuất ảnh chụp phiên học hiện tại (phục vụ kiểm thử tích hợp UI).
     *
     * @return ảnh chụp phiên học hiện tại hoặc null nếu chưa bắt đầu
     */
    public StudySessionSnapshot getCurrentSnapshot() {
        return currentSnapshot;
    }

    /**
     * Kiểm tra mặt sau của thẻ hiện tại đã được lật hay chưa.
     *
     * @return true nếu đáp án đã được hiển thị
     */
    public boolean isAnswerRevealed() {
        return answerRevealed;
    }

    @FXML
    private void handleToggleDictationMode() {
        setDictationMode(!dictationMode);
    }

    @FXML
    private void handleToggleAudioFirstDictation() {
        if (!dictationMode || dictationAudioFirstToggle == null) {
            return;
        }
        StudyCardItem item = currentSnapshot == null ? null : currentSnapshot.currentCard();
        TargetLanguage lang = item == null ? null : item.deck().targetLanguage();
        boolean voiceReady = lang != null && Boolean.TRUE.equals(voiceAvailabilityByLanguage.get(lang));
        if (!voiceReady) {
            audioFirstDictation = false;
            dictationAudioFirstToggle.setSelected(false);
            showAudioStatus(localizationManager.get("study.direction.audioFallbackNotice"), true);
            return;
        }
        audioFirstDictation = dictationAudioFirstToggle.isSelected();
        if (item != null) {
            renderCardFront(item);
            if (audioFirstDictation && !answerRevealed && currentSnapshot.status() == StudySessionStatus.ACTIVE) {
                handleReplayAudio();
            }
        }
    }

    @FXML
    public void handleToggleStarCard() {
        if (currentSnapshot == null
                || currentSnapshot.isCompleted()
                || currentSnapshot.currentCard() == null
                || cardService == null
                || togglingStar) {
            return;
        }
        Card card = currentSnapshot.currentCard().card();
        long cardId = card.id();
        boolean previousStarred = currentCardStarred;
        boolean nextStarred = !previousStarred;

        // Cập nhật giao diện tức thì theo hướng lạc quan và lưu bền vững xuống SQLite ở luồng nền
        togglingStar = true;
        currentCardStarred = nextStarred;
        cardStarOverrides.put(cardId, nextStarred);
        updateStarButtonUi();
        if (studyStarCardButton != null) {
            studyStarCardButton.setDisable(true);
        }

        backgroundTaskExecutor.runAsync(
                () -> cardService.setStarred(cardId, nextStarred),
                updated -> {
                    togglingStar = false;
                    if (!Boolean.TRUE.equals(updated)) {
                        cardStarOverrides.put(cardId, previousStarred);
                        if (isDisplayingCard(cardId)) {
                            currentCardStarred = previousStarred;
                        }
                    }
                    updateStarButtonUi();
                },
                error -> {
                    togglingStar = false;
                    cardStarOverrides.put(cardId, previousStarred);
                    if (isDisplayingCard(cardId)) {
                        currentCardStarred = previousStarred;
                    }
                    updateStarButtonUi();
                    showError(error);
                }
        );
    }

    @FXML
    public void handleShowDictationHint() {
        if (!dictationMode
                || currentSnapshot == null
                || currentSnapshot.isCompleted()
                || currentSnapshot.status() == StudySessionStatus.PAUSED
                || currentSnapshot.currentCard() == null
                || answerRevealed) {
            return;
        }
        dictationHintStep++;
        renderDictationHint(currentSnapshot.currentCard());
    }

    @FXML
    public void handleOverrideDictationCorrect() {
        if (!dictationMode
                || lastDictationResult == null
                || lastDictationResult.correct()
                || dictationOverridden) {
            return;
        }
        dictationOverridden = true;
        String primaryExpected = lastDictationResult.acceptedAnswers().isEmpty()
                ? ""
                : lastDictationResult.acceptedAnswers().getFirst();
        lastDictationResult = new TypingEvaluationResult(
                true,
                lastDictationResult.normalizedInput(),
                primaryExpected,
                lastDictationResult.acceptedAnswers(),
                FEEDBACK_OVERRIDDEN
        );
        renderDictationFeedback(lastDictationResult);
    }

    @FXML
    public void handleSubmitDictation() {
        if (!dictationMode
                || currentSnapshot == null
                || currentSnapshot.isCompleted()
                || currentSnapshot.status() == StudySessionStatus.PAUSED
                || currentSnapshot.currentCard() == null) {
            return;
        }
        StudyCardItem item = currentSnapshot.currentCard();
        List<String> acceptedAnswers = buildExplicitAcceptedAnswers(item);
        dictationOverridden = false;
        lastDictationResult = typingEvaluator.evaluate(
                item.deck().targetLanguage(),
                dictationInputField.getText(),
                acceptedAnswers,
                cachedTypingOptions
        );
        renderDictationFeedback(lastDictationResult);
        answerRevealed = true;
        updateRevealStateUi();
        // Chuyển tiêu điểm về vùng thẻ trung tính để Space không vô tình bấm đánh giá
        flashcardContainer.requestFocus();
    }

    @FXML
    public void handleRevealAnswer() {
        if (currentSnapshot == null
                || currentSnapshot.isCompleted()
                || currentSnapshot.status() == StudySessionStatus.PAUSED
                || answerRevealed) {
            return;
        }
        answerRevealed = true;
        if (flashcardContainer.getScene() != null) {
            MotionHelper.animateFlashcardFlip(flashcardContainer, this::updateRevealStateUi);
        } else {
            updateRevealStateUi();
        }
    }

    @FXML
    private void handleRateAgain() {
        submitRating(ReviewRating.AGAIN);
    }

    @FXML
    private void handleRateHard() {
        submitRating(ReviewRating.HARD);
    }

    @FXML
    private void handleRateGood() {
        submitRating(ReviewRating.GOOD);
    }

    @FXML
    private void handleRateEasy() {
        submitRating(ReviewRating.EASY);
    }

    @FXML
    public void handleReplayAudio() {
        if (currentSnapshot == null || currentSnapshot.currentCard() == null) {
            return;
        }
        if (ttsManager == null) {
            showAudioStatus(localizationManager.get("tts.status.disabled"), true);
            return;
        }
        StudyCardItem item = currentSnapshot.currentCard();
        String textToSpeak = item.card().term();
        TargetLanguage language = item.deck().targetLanguage();

        long generation = ++ttsPlaybackGeneration;
        replayAudioButton.setDisable(true);
        showAudioStatus(localizationManager.get("study.audio.playing"), false);
        backgroundTaskExecutor.runAsync(
                () -> ttsManager.speak(textToSpeak, language),
                result -> handleTtsPlaybackResult(generation, result),
                error -> {
                    if (generation != ttsPlaybackGeneration) {
                        return;
                    }
                    replayAudioButton.setDisable(false);
                    showAudioStatus(localizationManager.get("tts.status.failed"), true);
                }
        );
    }

    @FXML
    private void handleTogglePause() {
        if (currentSnapshot == null || currentSnapshot.isCompleted() || submittingReview) {
            return;
        }
        long sessionId = currentSnapshot.session().id();
        boolean currentlyPaused = currentSnapshot.status() == StudySessionStatus.PAUSED;
        setSessionControlsDisabled(true);
        backgroundTaskExecutor.runAsync(
                () -> currentlyPaused
                        ? studySessionService.resumeSession(sessionId)
                        : studySessionService.pauseSession(sessionId),
                snapshot -> {
                    currentSnapshot = snapshot;
                    displayedSeconds = snapshot.activeDurationSeconds();
                    renderActiveSnapshot(snapshot);
                    if (snapshot.status() == StudySessionStatus.PAUSED) {
                        stopSessionTimer();
                    } else {
                        startSessionTimer();
                    }
                    setSessionControlsDisabled(false);
                },
                error -> {
                    setSessionControlsDisabled(false);
                    showError(error);
                }
        );
    }

    @FXML
    public void handleExitSession() {
        if (currentSnapshot == null || currentSnapshot.isCompleted()) {
            if (onReturnToLauncher != null) {
                onReturnToLauncher.run();
            }
            return;
        }
        long sessionId = currentSnapshot.session().id();
        stopSessionTimer();
        stopTtsPlayback();
        setSessionControlsDisabled(true);
        backgroundTaskExecutor.runAsync(
                () -> studySessionService.finishSession(sessionId),
                finished -> {
                    currentSnapshot = finished;
                    setSessionControlsDisabled(false);
                    renderCompletedSummary(finished);
                    showCompletePane();
                },
                error -> {
                    setSessionControlsDisabled(false);
                    showError(error);
                }
        );
    }

    @FXML
    private void handleReturnToLauncher() {
        currentSnapshot = null;
        answerRevealed = false;
        submittingReview = false;
        cardStarOverrides.clear();
        clearLeechBanner();
        if (onReturnToLauncher != null) {
            onReturnToLauncher.run();
        }
    }

    @FXML
    private void handleBackToDashboard() {
        currentSnapshot = null;
        answerRevealed = false;
        submittingReview = false;
        cardStarOverrides.clear();
        clearLeechBanner();
        if (onNavigateDashboard != null) {
            onNavigateDashboard.run();
        }
    }

    @FXML
    public void handleDismissLeechBanner() {
        clearLeechBanner();
    }

    @FXML
    public void handleEditLeechCard() {
        if (leechBannerCardId == null || cardService == null) {
            return;
        }
        long targetCardId = leechBannerCardId;
        backgroundTaskExecutor.runAsync(() -> {
            Card card = cardService.getCard(targetCardId).orElse(null);
            if (card == null) {
                return null;
            }
            List<Deck> decks = deckService.listAllDecks();
            List<CardMeaning> meanings = cardService.getMeanings(targetCardId);
            List<CardExample> examples = cardService.getExamples(targetCardId);
            return new EditableLeechCard(card, decks, meanings, examples);
        }, details -> {
            if (details == null) {
                clearLeechBanner();
                return;
            }
            CardEditorDialog.showAndWait(
                    getWindow(),
                    details.decks(),
                    details.card(),
                    details.meanings(),
                    details.examples(),
                    localizationManager,
                    themeManager
            ).ifPresent(form -> backgroundTaskExecutor.runAsync(
                    () -> {
                        Card edited = cardService.editCard(
                                details.card().id(),
                                form.cardType(),
                                form.term(),
                                form.reading(),
                                form.meaning(),
                                form.partOfSpeech(),
                                form.level(),
                                form.extraDataJson(),
                                form.notes()
                        );
                        cardService.replaceMeanings(details.card().id(), form.meanings());
                        cardService.replaceExamples(details.card().id(), form.examples());
                        StudySessionSnapshot refreshedSnapshot = currentSnapshot != null && !currentSnapshot.isCompleted()
                                ? studySessionService.getSessionSnapshot(currentSnapshot.session().id())
                                : null;
                        return new EditedLeechResult(edited, refreshedSnapshot);
                    },
                    result -> {
                        if (Objects.equals(leechBannerCardId, result.card().id())) {
                            leechBannerCardTerm = result.card().term();
                            updateLeechBannerUi();
                        }
                        if (result.refreshedSnapshot() != null
                                && currentSnapshot != null
                                && !currentSnapshot.isCompleted()) {
                            currentSnapshot = result.refreshedSnapshot();
                            renderActiveSnapshot(currentSnapshot);
                        }
                    },
                    this::showError
            ));
        }, this::showError);
    }

    /**
     * Trả về mã thẻ đang hiển thị trong biểu ngữ thẻ khó nhớ (phục vụ kiểm thử giao diện).
     *
     * @return mã thẻ khó nhớ vừa kích hoạt hoặc null nếu biểu ngữ đang ẩn
     */
    public Long getLeechBannerCardId() {
        return leechBannerCardId;
    }

    private void applyStartedSession(StudySessionSnapshot snapshot) {
        currentSnapshot = snapshot;
        displayedSeconds = snapshot.activeDurationSeconds();
        answerRevealed = false;
        submittingReview = false;
        exitPendingAfterSubmit = false;
        resetDictationInputState();
        hideAudioStatus();
        clearLeechBanner();

        if (snapshot.isCompleted()) {
            stopSessionTimer();
            renderCompletedSummary(snapshot);
            showCompletePane();
        } else {
            showActiveSessionPane();
            renderActiveSnapshot(snapshot);
            startSessionTimer();
            if (dictationMode && snapshot.currentCard() != null) {
                probeVoicesForLanguageAsync(snapshot.currentCard().deck().targetLanguage());
            }
        }
    }

    private void submitRating(ReviewRating rating) {
        if (currentSnapshot == null
                || currentSnapshot.isCompleted()
                || currentSnapshot.status() == StudySessionStatus.PAUSED
                || currentSnapshot.currentCard() == null
                || !answerRevealed
                || submittingReview) {
            return;
        }

        long sessionId = currentSnapshot.session().id();
        Card reviewedCard = currentSnapshot.currentCard().card();
        long expectedCardId = reviewedCard.id();
        String reviewedCardTerm = reviewedCard.term();
        long expectedPresentationSeq = currentSnapshot.presentationSeq();

        // Khóa nút đánh giá và phím tắt ngay khi bắt đầu gửi để chặn gửi trùng lặp
        submittingReview = true;
        exitPendingAfterSubmit = false;
        stopTtsPlayback();
        setRatingButtonsDisabled(true);

        backgroundTaskExecutor.runAsync(
                () -> studySessionService.submitCurrentCardReview(
                        sessionId, expectedCardId, expectedPresentationSeq, rating),
                outcome -> {
                    submittingReview = false;
                    boolean shouldExitNow = exitPendingAfterSubmit;
                    exitPendingAfterSubmit = false;

                    // Giữ đúng mã thẻ vừa đánh giá nếu lượt ôn này kích hoạt cờ thẻ khó nhớ
                    if (outcome.schedulingResult().leechTriggered()) {
                        showLeechBanner(
                                expectedCardId,
                                reviewedCardTerm,
                                outcome.schedulingResult().leechSuspended()
                        );
                    }

                    StudySessionSnapshot nextSnapshot = outcome.sessionSnapshot();
                    currentSnapshot = nextSnapshot;
                    displayedSeconds = nextSnapshot.activeDurationSeconds();
                    answerRevealed = false;
                    resetDictationInputState();
                    hideAudioStatus();

                    if (nextSnapshot.isCompleted()) {
                        stopSessionTimer();
                        renderCompletedSummary(nextSnapshot);
                        showCompletePane();
                    } else if (shouldExitNow) {
                        handleExitSession();
                    } else {
                        renderActiveSnapshot(nextSnapshot);
                        if (dictationMode && nextSnapshot.currentCard() != null) {
                            probeVoicesForLanguageAsync(nextSnapshot.currentCard().deck().targetLanguage());
                        }
                        MotionHelper.animateCardAdvance(flashcardContainer);
                    }
                },
                error -> {
                    submittingReview = false;
                    exitPendingAfterSubmit = false;
                    setRatingButtonsDisabled(false);
                    showError(error);
                }
        );
    }

    private void probeVoicesForLanguageAsync(TargetLanguage language) {
        if (language == null) {
            updateAudioFirstToggleUi(null);
            return;
        }
        if (ttsManager == null) {
            voiceAvailabilityByLanguage.put(language, Boolean.FALSE);
            applyVoiceAvailabilityResult(language, false);
            return;
        }
        Boolean cached = voiceAvailabilityByLanguage.get(language);
        if (cached != null) {
            applyVoiceAvailabilityResult(language, cached);
            return;
        }
        long generation = ++voiceProbeGeneration;
        if (dictationAudioFirstToggle != null) {
            dictationAudioFirstToggle.setDisable(true);
        }
        backgroundTaskExecutor.runAsync(
                () -> {
                    List<TtsVoice> voices = ttsManager.listActiveVoices(language);
                    return voices != null && !voices.isEmpty();
                },
                available -> {
                    if (generation != voiceProbeGeneration) {
                        return;
                    }
                    boolean hasVoice = Boolean.TRUE.equals(available);
                    voiceAvailabilityByLanguage.put(language, hasVoice);
                    applyVoiceAvailabilityResult(language, hasVoice);
                },
                error -> {
                    if (generation != voiceProbeGeneration) {
                        return;
                    }
                    voiceAvailabilityByLanguage.put(language, Boolean.FALSE);
                    applyVoiceAvailabilityResult(language, false);
                }
        );
    }

    private void applyVoiceAvailabilityResult(TargetLanguage language, boolean hasVoice) {
        if (audioFirstRequestedOnStart) {
            audioFirstRequestedOnStart = false;
            if (hasVoice) {
                audioFirstDictation = true;
            } else {
                audioFirstDictation = false;
                showAudioStatus(localizationManager.get("study.direction.audioFallbackNotice"), true);
            }
        } else if (!hasVoice && audioFirstDictation) {
            audioFirstDictation = false;
            showAudioStatus(localizationManager.get("study.direction.audioFallbackNotice"), true);
        }
        updateAudioFirstToggleUi(language);
        if (currentSnapshot != null && !currentSnapshot.isCompleted() && currentSnapshot.currentCard() != null) {
            renderCardFront(currentSnapshot.currentCard());
            maybeAutoPlayAudioFirst(currentSnapshot);
        }
    }

    private void maybeAutoPlayAudioFirst(StudySessionSnapshot snapshot) {
        if (!dictationMode
                || !audioFirstDictation
                || answerRevealed
                || snapshot == null
                || snapshot.isCompleted()
                || snapshot.status() != StudySessionStatus.ACTIVE
                || snapshot.currentCard() == null) {
            return;
        }
        long seq = snapshot.presentationSeq();
        if (seq == lastAutoPlayedPresentationSeq) {
            return;
        }
        lastAutoPlayedPresentationSeq = seq;
        handleReplayAudio();
    }

    private void renderActiveSnapshot(StudySessionSnapshot snapshot) {
        StudyCardItem item = snapshot.currentCard();
        if (item == null) {
            return;
        }

        Card card = item.card();
        Deck deck = item.deck();
        currentCardStarred = cardStarOverrides.getOrDefault(card.id(), card.starred());

        sessionDeckTitleLabel.setText(deck.title());
        cardTypeBadgeLabel.setText(localizationManager.get("cardType." + card.cardType().name()));
        cardLevelBadgeLabel.setText(card.level() != null ? card.level().code() : deck.level().code());
        progressSummaryLabel.setText(localizationManager.get(
                "study.progress", snapshot.completedReviews(), snapshot.remainingCards()));
        timerLabel.setText(StudyIntervalFormatter.formatTimer(displayedSeconds));

        boolean paused = snapshot.status() == StudySessionStatus.PAUSED;
        pausedBannerBox.setVisible(paused);
        pausedBannerBox.setManaged(paused);
        pauseResumeButton.setText(localizationManager.get(paused ? "study.action.resume" : "study.action.pause"));
        toggleDictationButton.setText(localizationManager.get(
                dictationMode ? "study.mode.switchToFlashcard" : "study.mode.switchToDictation"));

        updateStarButtonUi();
        updateAudioFirstToggleUi(deck.targetLanguage());
        renderCardFront(item);
        renderCardBack(item);
        renderDictationSection(item, paused);
        updateRatingButtonLabels(item.ratingPreviews());
        updateRevealStateUi();
        if (ttsManager != null && !(dictationMode && audioFirstDictation)) {
            ttsManager.prefetchAsync(card.term(), deck.targetLanguage());
        }
    }

    private void renderCardFront(StudyCardItem item) {
        Card card = item.card();
        CardExtraData extra = item.extraData();

        if (dictationMode) {
            if (audioFirstDictation) {
                frontTemplateCueLabel.setText(localizationManager.get("study.direction.audioFirstCue"));
                frontPrimaryLabel.setText(localizationManager.get("study.direction.audioFirstPrompt"));
                String langHint = localizationManager.get("targetLang." + item.deck().targetLanguage().name());
                setOptionalLabel(frontSecondaryLabel, langHint);
                return;
            }
            frontTemplateCueLabel.setText(localizationManager.get("study.dictation.promptCue"));
            frontPrimaryLabel.setText(card.meaning());
            String langHint = localizationManager.get("targetLang." + item.deck().targetLanguage().name());
            setOptionalLabel(frontSecondaryLabel, langHint);
            return;
        }

        switch (card.cardType()) {
            case VOCABULARY -> {
                frontTemplateCueLabel.setText(localizationManager.get("study.template.vocabulary"));
                frontPrimaryLabel.setText(card.term());
                String secondary = card.partOfSpeech() != null && !card.partOfSpeech().isBlank()
                        ? card.partOfSpeech()
                        : null;
                setOptionalLabel(frontSecondaryLabel, secondary);
            }
            case PHRASE -> {
                frontTemplateCueLabel.setText(localizationManager.get("study.template.phrase"));
                frontPrimaryLabel.setText(card.term());
                String register = extra.register();
                setOptionalLabel(frontSecondaryLabel, register);
            }
            case GRAMMAR -> {
                frontTemplateCueLabel.setText(localizationManager.get("study.template.grammar"));
                String pattern = extra.grammarPattern() != null && !extra.grammarPattern().isBlank()
                        ? extra.grammarPattern()
                        : card.term();
                frontPrimaryLabel.setText(pattern);
                String levelHint = card.level() != null ? card.level().code() : item.deck().level().code();
                setOptionalLabel(frontSecondaryLabel, levelHint);
            }
        }
    }

    private void renderCardBack(StudyCardItem item) {
        answerContentBox.getChildren().clear();
        Card card = item.card();
        Deck deck = item.deck();
        CardExtraData extra = item.extraData();

        if (dictationMode) {
            Label expectedTermLabel = new Label(card.term());
            expectedTermLabel.getStyleClass().add("study-back-meaning");
            expectedTermLabel.setWrapText(true);
            SelectableTextHelper.makeSelectable(expectedTermLabel);
            answerContentBox.getChildren().add(expectedTermLabel);
        }

        if (card.cardType() == CardType.GRAMMAR) {
            renderGrammarBackTemplate(card, extra);
        } else if (card.cardType() == CardType.PHRASE) {
            renderPhraseBackTemplate(card, deck, extra);
        } else {
            renderVocabularyBackTemplate(card, deck, extra);
        }

        // Hiển thị dải chip chữ Hán có thể nhấp ở mặt sau của thẻ tiếng Nhật
        if (deck.targetLanguage() == TargetLanguage.JA) {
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
                answerContentBox.getChildren().add(kanjiChipSection);
            }
        }

        if (!item.additionalMeanings().isEmpty()) {
            StringBuilder meaningsText = new StringBuilder();
            for (CardMeaning meaning : item.additionalMeanings()) {
                if (!meaningsText.isEmpty()) {
                    meaningsText.append("\n");
                }
                meaningsText.append("- ").append(meaning.meaning());
            }
            addDetailSection(localizationManager.get("cards.preview.meanings"), meaningsText.toString());
        }

        if (!item.examples().isEmpty()) {
            VBox examplesBox = new VBox(8);
            Label heading = new Label(localizationManager.get("cards.preview.examples"));
            heading.getStyleClass().add("study-detail-heading");
            examplesBox.getChildren().add(heading);

            for (CardExample example : item.examples()) {
                VBox exRow = new VBox(2);
                exRow.getStyleClass().add("study-example-row");
                Label sentenceLabel = new Label(example.sentence());
                sentenceLabel.getStyleClass().add("study-example-sentence");
                sentenceLabel.setWrapText(true);
                SelectableTextHelper.makeSelectable(sentenceLabel);
                exRow.getChildren().add(sentenceLabel);

                if (example.translation() != null && !example.translation().isBlank()) {
                    Label transLabel = new Label(example.translation());
                    transLabel.getStyleClass().add("muted-label");
                    transLabel.setWrapText(true);
                    SelectableTextHelper.makeSelectable(transLabel);
                    exRow.getChildren().add(transLabel);
                }
                examplesBox.getChildren().add(exRow);
            }
            answerContentBox.getChildren().add(examplesBox);
        }

        if (card.notes() != null && !card.notes().isBlank()) {
            addDetailSection(localizationManager.get("cards.preview.notes"), card.notes());
        }
    }

    private void renderVocabularyBackTemplate(Card card, Deck deck, CardExtraData extra) {
        addReadingAndPrimaryMeaning(card, deck, extra);

        List<String> languageDetails = new ArrayList<>();
        if (deck.targetLanguage() == TargetLanguage.JA) {
            appendIfPresent(languageDetails, "cardEditor.field.ja.furigana", extra.furigana());
            appendIfPresent(languageDetails, "cardEditor.field.ja.kanjiComponents", extra.kanjiComponents());
            appendIfPresent(languageDetails, "cardEditor.field.ja.onyomi", extra.onyomi());
            appendIfPresent(languageDetails, "cardEditor.field.ja.kunyomi", extra.kunyomi());
            appendIfPresent(languageDetails, "cardEditor.field.ja.pitchAccent", extra.pitchAccent());
        } else {
            appendIfPresent(languageDetails, "cardEditor.field.en.collocations", extra.collocations());
            appendIfPresent(languageDetails, "cardEditor.field.en.register", extra.register());
        }
        if (!languageDetails.isEmpty()) {
            addDetailSection(localizationManager.get("cards.preview.extraFields"), String.join("\n", languageDetails));
        }
    }

    private void renderPhraseBackTemplate(Card card, Deck deck, CardExtraData extra) {
        addReadingAndPrimaryMeaning(card, deck, extra);

        List<String> phraseDetails = new ArrayList<>();
        appendIfPresent(phraseDetails, "cardEditor.field.en.register", extra.register());
        appendIfPresent(phraseDetails, "cardEditor.field.en.collocations", extra.collocations());
        if (deck != null && deck.targetLanguage() == TargetLanguage.JA) {
            appendIfPresent(phraseDetails, "cardEditor.field.ja.furigana", extra.furigana());
        }
        if (!phraseDetails.isEmpty()) {
            addDetailSection(localizationManager.get("study.template.phraseDetails"), String.join("\n", phraseDetails));
        }
    }

    private void renderGrammarBackTemplate(Card card, CardExtraData extra) {
        Label meaningLabel = new Label(card.meaning());
        meaningLabel.getStyleClass().add("study-back-meaning");
        meaningLabel.setWrapText(true);
        SelectableTextHelper.makeSelectable(meaningLabel);
        answerContentBox.getChildren().add(meaningLabel);

        if (extra.formationRules() != null && !extra.formationRules().isBlank()) {
            addDetailSection(localizationManager.get("cardEditor.field.grammar.formation"), extra.formationRules());
        }
        if (extra.usageNotes() != null && !extra.usageNotes().isBlank()) {
            addDetailSection(localizationManager.get("cardEditor.field.grammar.usage"), extra.usageNotes());
        }
        if (extra.relatedVocabulary() != null && !extra.relatedVocabulary().isBlank()) {
            addDetailSection(
                    localizationManager.get("cardEditor.field.grammar.relatedVocabulary"), extra.relatedVocabulary());
        }
    }

    private void addReadingAndPrimaryMeaning(Card card, Deck deck, CardExtraData extra) {
        String readingText = card.reading();
        if (deck.targetLanguage() == TargetLanguage.EN && extra.ipa() != null && !extra.ipa().isBlank()) {
            String trimmedIpa = extra.ipa().trim();
            if (readingText == null || readingText.isBlank()) {
                readingText = trimmedIpa;
            } else if (!readingText.contains(trimmedIpa)) {
                readingText = readingText + "  " + trimmedIpa;
            }
        }
        if (readingText != null && !readingText.isBlank()) {
            Label readingLabel = new Label(readingText);
            readingLabel.getStyleClass().add("study-back-reading");
            readingLabel.setWrapText(true);
            SelectableTextHelper.makeSelectable(readingLabel);
            answerContentBox.getChildren().add(readingLabel);
        }

        Label meaningLabel = new Label(card.meaning());
        meaningLabel.getStyleClass().add("study-back-meaning");
        meaningLabel.setWrapText(true);
        SelectableTextHelper.makeSelectable(meaningLabel);
        answerContentBox.getChildren().add(meaningLabel);
    }

    private void addDetailSection(String headingText, String bodyText) {
        VBox section = new VBox(4);
        section.getStyleClass().add("study-detail-block");
        Label heading = new Label(headingText);
        heading.getStyleClass().add("study-detail-heading");
        Label body = new Label(bodyText);
        body.getStyleClass().add("study-detail-body");
        body.setWrapText(true);
        SelectableTextHelper.makeSelectable(body);
        section.getChildren().addAll(heading, body);
        answerContentBox.getChildren().add(section);
    }

    private void appendIfPresent(List<String> lines, String labelKey, String value) {
        if (value != null && !value.isBlank()) {
            lines.add(localizationManager.get(labelKey) + ": " + value.trim());
        }
    }

    private void updateRatingButtonLabels(Map<ReviewRating, SchedulingResult> previews) {
        setRatingButtonText(againButton, "1", "study.rating.again", previews.get(ReviewRating.AGAIN));
        setRatingButtonText(hardButton, "2", "study.rating.hard", previews.get(ReviewRating.HARD));
        setRatingButtonText(goodButton, "3", "study.rating.good", previews.get(ReviewRating.GOOD));
        setRatingButtonText(easyButton, "4", "study.rating.easy", previews.get(ReviewRating.EASY));
    }

    private void setRatingButtonText(Button button, String keyHint, String labelKey, SchedulingResult preview) {
        Duration interval = preview == null ? null : preview.scheduledInterval();
        String formattedInterval = StudyIntervalFormatter.format(interval, localizationManager);
        button.setWrapText(false);
        button.setText("[" + keyHint + "] " + localizationManager.get(labelKey) + " (" + formattedInterval + ")");
    }

    private void updateRevealStateUi() {
        boolean paused = currentSnapshot != null && currentSnapshot.status() == StudySessionStatus.PAUSED;
        backSectionBox.setVisible(answerRevealed);
        backSectionBox.setManaged(answerRevealed);

        revealButtonBox.setVisible(!answerRevealed);
        revealButtonBox.setManaged(!answerRevealed);
        revealAnswerButton.setDisable(paused);

        ratingButtonsBox.setVisible(answerRevealed);
        ratingButtonsBox.setManaged(answerRevealed);
        setRatingButtonsDisabled(paused || submittingReview);

        if (dictationMode) {
            dictationInputField.setDisable(paused || answerRevealed);
            checkDictationButton.setDisable(paused || answerRevealed);
            if (dictationHintButton != null) {
                dictationHintButton.setDisable(paused || answerRevealed || isHintExhausted());
            }
        }
    }

    private void renderDictationSection(StudyCardItem item, boolean paused) {
        dictationSectionBox.setVisible(dictationMode);
        dictationSectionBox.setManaged(dictationMode);
        dictationInputField.setDisable(paused || answerRevealed);
        checkDictationButton.setDisable(paused || answerRevealed);
        if (dictationMode && dictationHintStep > 0) {
            renderDictationHint(item);
        } else if (dictationHintLabel != null) {
            dictationHintLabel.setText("");
            dictationHintLabel.setVisible(false);
            dictationHintLabel.setManaged(false);
        }
        if (dictationHintButton != null) {
            dictationHintButton.setDisable(paused || answerRevealed || isHintExhausted());
        }
        if (dictationMode && lastDictationResult != null) {
            renderDictationFeedback(lastDictationResult);
        } else {
            dictationFeedbackBox.setVisible(false);
            dictationFeedbackBox.setManaged(false);
            if (dictationOverrideButton != null) {
                dictationOverrideButton.setVisible(false);
                dictationOverrideButton.setManaged(false);
            }
        }
    }

    private void renderDictationHint(StudyCardItem item) {
        if (dictationHintLabel == null || item == null) {
            return;
        }
        List<String> accepted = buildExplicitAcceptedAnswers(item);
        if (accepted.isEmpty()) {
            return;
        }
        String primaryTarget = accepted.getFirst();
        boolean hasDistinctJaReading = hasDistinctJapaneseReading(item, primaryTarget);
        String hintText;
        if (hasDistinctJaReading) {
            String readingCue = localizationManager.get(
                    "study.override.hintReading", item.card().reading().trim());
            if (dictationHintStep == 1) {
                hintText = readingCue;
            } else {
                String prefixMask = buildProgressivePrefixMask(primaryTarget, dictationHintStep - 1);
                hintText = readingCue + "  |  " + prefixMask;
            }
        } else {
            String prefixMask = buildProgressivePrefixMask(primaryTarget, dictationHintStep);
            hintText = localizationManager.get("study.override.hintPrefix", prefixMask);
        }
        dictationHintLabel.setText(hintText);
        dictationHintLabel.setVisible(true);
        dictationHintLabel.setManaged(true);
        if (dictationHintButton != null) {
            dictationHintButton.setDisable(isHintExhausted());
        }
    }

    private boolean isHintExhausted() {
        if (currentSnapshot == null || currentSnapshot.currentCard() == null) {
            return true;
        }
        StudyCardItem item = currentSnapshot.currentCard();
        List<String> accepted = buildExplicitAcceptedAnswers(item);
        if (accepted.isEmpty()) {
            return true;
        }
        String primaryTarget = accepted.getFirst();
        int nonSpaceCount = countNonWhitespaceCodePoints(primaryTarget);
        int maxSteps = nonSpaceCount + (hasDistinctJapaneseReading(item, primaryTarget) ? 1 : 0);
        return dictationHintStep >= maxSteps;
    }

    private boolean hasDistinctJapaneseReading(StudyCardItem item, String primaryTarget) {
        if (item == null || item.deck().targetLanguage() != TargetLanguage.JA) {
            return false;
        }
        String reading = item.card().reading();
        return reading != null && !reading.isBlank() && !reading.trim().equals(primaryTarget);
    }

    private static String buildProgressivePrefixMask(String target, int revealedCharacters) {
        int[] codePoints = target.codePoints().toArray();
        StringBuilder builder = new StringBuilder(codePoints.length);
        int revealedSoFar = 0;
        for (int cp : codePoints) {
            if (Character.isWhitespace(cp) || cp == '\u3000') {
                builder.appendCodePoint(cp);
            } else if (revealedSoFar < revealedCharacters) {
                builder.appendCodePoint(cp);
                revealedSoFar++;
            } else {
                builder.append('_');
            }
        }
        return builder.toString();
    }

    private static int countNonWhitespaceCodePoints(String target) {
        int count = 0;
        int[] codePoints = target.codePoints().toArray();
        for (int cp : codePoints) {
            if (!Character.isWhitespace(cp) && cp != '\u3000') {
                count++;
            }
        }
        return count;
    }

    private void renderDictationFeedback(TypingEvaluationResult result) {
        dictationFeedbackBox.getStyleClass().removeAll("dictation-feedback-correct", "dictation-feedback-incorrect");
        dictationFeedbackBox.getStyleClass().add(
                result.correct() ? "dictation-feedback-correct" : "dictation-feedback-incorrect");

        String expectedJoined = String.join(" / ", result.acceptedAnswers());
        if (dictationOverridden && result.correct()) {
            dictationFeedbackTitleLabel.setText(localizationManager.get("study.override.acceptedTitle"));
            dictationFeedbackDetailLabel.setText(
                    localizationManager.get("study.override.acceptedDetail", expectedJoined));
        } else {
            dictationFeedbackTitleLabel.setText(localizationManager.get(
                    result.correct() ? "study.dictation.correct" : "study.dictation.incorrect"));
            String detail = result.correct()
                    ? localizationManager.get("study.dictation.detailCorrect", result.matchedExpected())
                    : localizationManager.get("study.dictation.detailIncorrect",
                            result.normalizedInput().isEmpty() ? "-" : result.normalizedInput(),
                            expectedJoined);
            dictationFeedbackDetailLabel.setText(detail);
        }

        boolean showOverride = !result.correct() && !dictationOverridden;
        if (dictationOverrideButton != null) {
            dictationOverrideButton.setVisible(showOverride);
            dictationOverrideButton.setManaged(showOverride);
        }

        dictationFeedbackBox.setVisible(true);
        dictationFeedbackBox.setManaged(true);
    }

    private void resetDictationInputState() {
        lastDictationResult = null;
        dictationOverridden = false;
        dictationHintStep = 0;
        if (dictationInputField != null) {
            dictationInputField.clear();
            dictationInputField.setDisable(false);
        }
        if (checkDictationButton != null) {
            checkDictationButton.setDisable(false);
        }
        if (dictationHintButton != null) {
            dictationHintButton.setDisable(false);
        }
        if (dictationHintLabel != null) {
            dictationHintLabel.setText("");
            dictationHintLabel.setVisible(false);
            dictationHintLabel.setManaged(false);
        }
        if (dictationOverrideButton != null) {
            dictationOverrideButton.setVisible(false);
            dictationOverrideButton.setManaged(false);
        }
        if (dictationFeedbackBox != null) {
            dictationFeedbackBox.setVisible(false);
            dictationFeedbackBox.setManaged(false);
        }
    }

    private void updateStarButtonUi() {
        if (studyStarCardButton == null) {
            return;
        }
        studyStarCardButton.getStyleClass().remove("study-star-button-active");
        if (currentCardStarred) {
            studyStarCardButton.getStyleClass().add("study-star-button-active");
        }
        studyStarCardButton.setGraphic(createStarIcon(currentCardStarred));
        studyStarCardButton.setText(localizationManager.get(
                currentCardStarred ? "study.star.remove" : "study.star.add"));
        if (starButtonTooltip == null) {
            starButtonTooltip = new Tooltip();
            studyStarCardButton.setTooltip(starButtonTooltip);
        }
        starButtonTooltip.setText(localizationManager.get(
                currentCardStarred ? "study.star.tooltipRemove" : "study.star.tooltipAdd"));

        boolean canToggle = cardService != null
                && !togglingStar
                && currentSnapshot != null
                && !currentSnapshot.isCompleted()
                && currentSnapshot.currentCard() != null;
        studyStarCardButton.setDisable(!canToggle);
    }

    private void updateAudioFirstToggleUi(TargetLanguage language) {
        if (dictationAudioFirstToggle == null) {
            return;
        }
        dictationAudioFirstToggle.setVisible(dictationMode);
        dictationAudioFirstToggle.setManaged(dictationMode);
        dictationAudioFirstToggle.setText(localizationManager.get("study.direction.audioFirstToggle"));
        if (audioFirstTooltip == null) {
            audioFirstTooltip = new Tooltip();
            dictationAudioFirstToggle.setTooltip(audioFirstTooltip);
        }
        boolean voiceReady = language != null && Boolean.TRUE.equals(voiceAvailabilityByLanguage.get(language));
        dictationAudioFirstToggle.setDisable(!voiceReady);
        if (!voiceReady) {
            dictationAudioFirstToggle.setSelected(false);
            audioFirstTooltip.setText(localizationManager.get("study.direction.audioUnavailableTooltip"));
        } else {
            dictationAudioFirstToggle.setSelected(audioFirstDictation);
            audioFirstTooltip.setText(localizationManager.get("study.direction.audioFirstTooltip"));
        }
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

    private void handleTtsPlaybackResult(long generation, TtsPlaybackResult result) {
        if (generation != ttsPlaybackGeneration) {
            return;
        }
        replayAudioButton.setDisable(false);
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

    private void renderCompletedSummary(StudySessionSnapshot snapshot) {
        completeTitleLabel.setText(localizationManager.get("study.complete.title"));
        completeSubtitleLabel.setText(snapshot.completedReviews() == 0
                ? localizationManager.get("study.complete.emptySubtitle")
                : localizationManager.get("study.complete.subtitle"));
        summaryReviewedValueLabel.setText(Integer.toString(snapshot.completedReviews()));
        summaryDurationValueLabel.setText(StudyIntervalFormatter.formatTimer(snapshot.activeDurationSeconds()));

        summaryBreakdownBox.getChildren().clear();
        Map<ReviewRating, Integer> breakdown = snapshot.ratingBreakdown();
        for (ReviewRating rating : ReviewRating.values()) {
            int count = breakdown.getOrDefault(rating, 0);
            String ratingName = switch (rating) {
                case AGAIN -> localizationManager.get("study.rating.again");
                case HARD -> localizationManager.get("study.rating.hard");
                case GOOD -> localizationManager.get("study.rating.good");
                case EASY -> localizationManager.get("study.rating.easy");
            };
            Label badge = new Label(ratingName + ": " + count);
            badge.getStyleClass().add("badge");
            summaryBreakdownBox.getChildren().add(badge);
        }
    }

    private void configureIconsAndMotion() {
        replayAudioButton.setGraphic(VectorIconHelper.createIcon(Icon.SPEAKER, 15.0));
        pauseResumeButton.setGraphic(VectorIconHelper.createIcon(Icon.PAUSE, 15.0));
        exitSessionButton.setGraphic(VectorIconHelper.createIcon(Icon.EXIT, 15.0));
        studyAnotherDeckButton.setGraphic(VectorIconHelper.createIcon(Icon.STUDY, 15.0, "vector-icon-white"));
        backToDashboardButton.setGraphic(VectorIconHelper.createIcon(Icon.DASHBOARD, 15.0));

        if (leechEditCardButton != null) {
            leechEditCardButton.setGraphic(VectorIconHelper.createIcon(Icon.EDIT, 13.0));
            MotionHelper.installTactileFeedback(leechEditCardButton);
        }
        if (leechDismissButton != null) {
            MotionHelper.installTactileFeedback(leechDismissButton);
        }
        MotionHelper.installTactileFeedback(revealAnswerButton);
        MotionHelper.installTactileFeedback(againButton);
        MotionHelper.installTactileFeedback(hardButton);
        MotionHelper.installTactileFeedback(goodButton);
        MotionHelper.installTactileFeedback(easyButton);
    }

    private void configureTtsSpeedSelector() {
        if (ttsSpeedHost != null && ttsManager != null) {
            ttsSpeedSelector = new TtsSpeedSelector(ttsManager, localizationManager, backgroundTaskExecutor);
            ttsSpeedSelector.setId("studyTtsSpeedSelector");
            ttsSpeedHost.getChildren().setAll(ttsSpeedSelector);
        }
    }

    private void configureSessionTimer() {
        sessionTimer = new Timeline(new KeyFrame(javafx.util.Duration.seconds(1), event -> {
            if (currentSnapshot != null && currentSnapshot.status() == StudySessionStatus.ACTIVE) {
                displayedSeconds++;
                timerLabel.setText(StudyIntervalFormatter.formatTimer(displayedSeconds));
            }
        }));
        sessionTimer.setCycleCount(Animation.INDEFINITE);
    }

    private void startSessionTimer() {
        if (sessionTimer != null) {
            sessionTimer.play();
        }
    }

    private void stopSessionTimer() {
        if (sessionTimer != null) {
            sessionTimer.stop();
        }
    }

    private void stopTtsPlayback() {
        ttsPlaybackGeneration++;
        if (replayAudioButton != null) {
            replayAudioButton.setDisable(false);
        }
        if (ttsManager != null) {
            backgroundTaskExecutor.submitFireAndForget(ttsManager::stop);
        }
    }

    private void showActiveSessionPane() {
        activeSessionPane.setVisible(true);
        activeSessionPane.setManaged(true);
        completePane.setVisible(false);
        completePane.setManaged(false);
    }

    private void showCompletePane() {
        activeSessionPane.setVisible(false);
        activeSessionPane.setManaged(false);
        completePane.setVisible(true);
        completePane.setManaged(true);
        MotionHelper.animateCelebration(completePane);
    }

    private void setRatingButtonsDisabled(boolean disabled) {
        againButton.setDisable(disabled);
        hardButton.setDisable(disabled);
        goodButton.setDisable(disabled);
        easyButton.setDisable(disabled);
    }

    private void setSessionControlsDisabled(boolean disabled) {
        pauseResumeButton.setDisable(disabled);
        exitSessionButton.setDisable(disabled);
        revealAnswerButton.setDisable(disabled);
        setRatingButtonsDisabled(disabled);
    }

    private void showAudioStatus(String message, boolean error) {
        audioStatusLabel.setText(message);
        audioStatusLabel.getStyleClass().removeAll("status-success", "status-error");
        audioStatusLabel.getStyleClass().add(error ? "status-error" : "muted-label");
        audioStatusLabel.setVisible(true);
        audioStatusLabel.setManaged(true);
    }

    private void hideAudioStatus() {
        audioStatusLabel.setVisible(false);
        audioStatusLabel.setManaged(false);
    }

    private void showLeechBanner(long cardId, String cardTerm, boolean suspended) {
        this.leechBannerCardId = cardId;
        this.leechBannerCardTerm = cardTerm == null ? "" : cardTerm;
        this.leechBannerSuspended = suspended;
        updateLeechBannerUi();
    }

    private void updateLeechBannerUi() {
        if (leechBannerBox == null || leechBannerLabel == null) {
            return;
        }
        if (leechBannerCardId == null) {
            leechBannerBox.setVisible(false);
            leechBannerBox.setManaged(false);
            return;
        }
        String messageKey = leechBannerSuspended ? "leech.banner.suspended" : "leech.banner.detected";
        leechBannerLabel.setText(localizationManager.get(messageKey, leechBannerCardTerm));
        if (leechEditCardButton != null) {
            boolean canEdit = cardService != null;
            leechEditCardButton.setVisible(canEdit);
            leechEditCardButton.setManaged(canEdit);
            leechEditCardButton.setDisable(!canEdit);
        }
        leechBannerBox.setVisible(true);
        leechBannerBox.setManaged(true);
    }

    private void clearLeechBanner() {
        this.leechBannerCardId = null;
        this.leechBannerCardTerm = null;
        this.leechBannerSuspended = false;
        if (leechBannerBox != null) {
            leechBannerBox.setVisible(false);
            leechBannerBox.setManaged(false);
        }
    }

    private void setOptionalLabel(Label label, String text) {
        boolean present = text != null && !text.isBlank();
        label.setText(present ? text : "");
        label.setVisible(present);
        label.setManaged(present);
    }

    private void bindLocalizedLabels() {
        localizationManager.bind(replayAudioButton, "study.action.replayAudio");
        localizationManager.bind(exitSessionButton, "study.action.exit");
        localizationManager.bind(pausedBannerLabel, "study.paused.banner");
        localizationManager.bind(resumeFromBannerButton, "study.action.resume");
        localizationManager.bindPrompt(dictationInputField, "study.dictation.inputPrompt");
        localizationManager.bind(dictationHintButton, "study.override.hintButton");
        localizationManager.bind(checkDictationButton, "study.dictation.check");
        localizationManager.bind(dictationOverrideButton, "study.override.iWasRight");
        localizationManager.bind(revealAnswerButton, "study.action.reveal");
        localizationManager.bind(activeShortcutFooterLabel, "study.shortcuts.footer");

        localizationManager.bind(summaryReviewedCaptionLabel, "study.complete.reviewed");
        localizationManager.bind(summaryDurationCaptionLabel, "study.complete.duration");
        localizationManager.bind(studyAnotherDeckButton, "study.complete.studyAnother");
        localizationManager.bind(backToDashboardButton, "study.complete.backDashboard");
        if (leechEditCardButton != null) {
            localizationManager.bind(leechEditCardButton, "leech.banner.editCard");
        }
        if (leechDismissButton != null) {
            localizationManager.bind(leechDismissButton, "leech.banner.dismiss");
        }
    }

    private void refreshTypingOptionsOffFxThread() {
        if (appSettingsService != null) {
            TypingPreferences prefs = appSettingsService.getTypingPreferences();
            cachedTypingOptions = prefs.toEvaluationOptions();
        }
    }

    private List<String> buildExplicitAcceptedAnswers(StudyCardItem item) {
        List<String> accepted = new ArrayList<>();
        Card card = item.card();
        if (card.cardType() == CardType.GRAMMAR
                && item.extraData().grammarPattern() != null
                && !item.extraData().grammarPattern().isBlank()) {
            accepted.add(item.extraData().grammarPattern().trim());
        }
        if (card.term() != null && !card.term().isBlank() && !accepted.contains(card.term().trim())) {
            accepted.add(card.term().trim());
        }
        return accepted;
    }

    private boolean isDisplayingCard(long cardId) {
        return currentSnapshot != null
                && !currentSnapshot.isCompleted()
                && currentSnapshot.currentCard() != null
                && Objects.equals(currentSnapshot.currentCard().card().id(), cardId);
    }

    private boolean isTypingInTextInput(KeyEvent event) {
        Scene scene = fsrsRootPane == null ? null : fsrsRootPane.getScene();
        Node focusOwner = scene == null ? null : scene.getFocusOwner();
        boolean focusInEditableInput = focusOwner instanceof TextInputControl input && input.isEditable();
        boolean targetInEditableInput = event.getTarget() instanceof TextInputControl targetInput
                && targetInput.isEditable();
        return focusInEditableInput || targetInEditableInput;
    }

    private Window getWindow() {
        return fsrsRootPane != null && fsrsRootPane.getScene() != null
                ? fsrsRootPane.getScene().getWindow()
                : null;
    }

    private void showError(Throwable error) {
        String message = error == null || error.getMessage() == null
                ? localizationManager.get("common.error")
                : error.getMessage();
        DialogHelper.showError(getWindow(), message, localizationManager, themeManager);
    }

    private record EditableLeechCard(
            Card card,
            List<Deck> decks,
            List<CardMeaning> meanings,
            List<CardExample> examples
    ) {
    }

    private record EditedLeechResult(
            Card card,
            StudySessionSnapshot refreshedSnapshot
    ) {
    }
}
