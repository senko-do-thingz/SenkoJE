package com.senkoje.presentation.controller.study;

import com.senkoje.application.service.DeckService;
import com.senkoje.application.service.PracticeSessionService;
import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.PracticeSession;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.practice.MatchBoard;
import com.senkoje.domain.practice.MatchBoardGenerator;
import com.senkoje.domain.practice.MatchPairMode;
import com.senkoje.domain.practice.MatchTile;
import com.senkoje.domain.practice.PracticeCard;
import com.senkoje.domain.practice.PracticeMode;
import com.senkoje.domain.practice.PromptDirection;
import com.senkoje.presentation.i18n.LocalizationManager;
import com.senkoje.presentation.theme.MotionHelper;
import com.senkoje.presentation.theme.SakuraHoverEffectHelper;
import com.senkoje.presentation.theme.ThemeManager;
import com.senkoje.presentation.theme.VectorIconHelper;
import com.senkoje.presentation.theme.VectorIconHelper.Icon;
import com.senkoje.presentation.util.BackgroundTaskExecutor;
import com.senkoje.presentation.util.DialogHelper;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import javafx.animation.Animation;
import javafx.animation.FadeTransition;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.ParallelTransition;
import javafx.animation.PauseTransition;
import javafx.animation.ScaleTransition;
import javafx.animation.Timeline;
import javafx.animation.TranslateTransition;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.RowConstraints;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.TextAlignment;
import javafx.stage.Window;
import javafx.util.Duration;

/**
 * Bộ điều khiển chế độ Trò chơi ghép cặp tính giờ (Timed Match Mode) triển khai hợp đồng {@link StudyModePane}:
 * sinh bảng 6 cặp (12 ô xáo trộn, tự co giãn 2-5 cặp cho bộ thẻ nhỏ) bằng {@link MatchBoardGenerator},
 * vận hành đồng hồ bấm giờ JavaFX {@link Timeline} hiển thị phần mười giây (00.0s),
 * phạt +1.0s kèm hiệu ứng rung và chỉ báo nổi khi ghép sai, giới hạn chiều cao 2-3 dòng kèm chú giải toàn văn
 * và biểu ngữ khuyến nghị cho thẻ ngữ pháp dài (Hợp đồng 6), cách ly tùy chọn Thuật ngữ <-> Cách đọc Kana
 * chỉ hiển thị ở chế độ học tiếng Nhật (JA), lưu kỷ lục cá nhân và Top 5 ngoài luồng JavaFX,
 * đồng thời dừng ngay bộ đếm khi thoát mà không lưu lượt chơi dở dang (Hợp đồng 5).
 */
public class MatchModeController implements StudyModePane {

    /**
     * Thời gian phạt mỗi lần ghép sai cặp ô (1.0 giây = 1000 mili giây).
     */
    public static final long MISMATCH_PENALTY_MS = 1_000L;

    private static final int LEADERBOARD_LIMIT = 5;
    private static final double TILE_MIN_HEIGHT = 94.0;
    private static final double TILE_PREF_HEIGHT = 114.0;
    private static final double TILE_MAX_HEIGHT = 124.0;
    private static final double MATCHED_TILE_FINAL_OPACITY = 0.22;

    private final PracticeSessionService practiceSessionService;
    private final DeckService deckService;
    private final LocalizationManager localizationManager;
    private final ThemeManager themeManager;
    private final BackgroundTaskExecutor backgroundTaskExecutor;
    private final Clock clock;
    private final Runnable onReturnToLauncher;
    private final MatchBoardGenerator boardGenerator;
    private final Random random;

    private final Map<String, Button> tileButtonsById = new LinkedHashMap<>();
    private final Map<String, MatchTile> tilesById = new HashMap<>();
    private final Map<String, Animation> tileAnimationsById = new HashMap<>();
    private final Set<String> matchedTileIds = new HashSet<>();
    private final List<Animation> activeAnimations = new ArrayList<>();

    private PracticeLaunchRequest currentRequest;
    private TargetLanguage activeLanguage = TargetLanguage.JA;
    private String deckTitle = "";
    private List<PracticeCard> loadedCards = List.of();
    private MatchPairMode selectedPairMode = MatchPairMode.TERM_TO_MEANING;
    private MatchBoard currentBoard;
    private MatchTile selectedTile;

    private Timeline stopwatchTimeline;
    private Animation penaltyBadgeAnimation;
    private PauseTransition timerPenaltyFlashTransition;

    private boolean sessionActive = false;
    private boolean sessionCompleted = false;
    private boolean stopwatchRunning = false;
    private Instant roundStartedAt;
    private long roundStartNanos = 0L;
    private long penaltyMs = 0L;
    private long lastCompletedDurationMs = 0L;
    private int matchedPairsCount = 0;
    private int mismatchCount = 0;
    private Long currentPersonalBestMs = null;
    private boolean lastRunWasNewBest = false;
    private boolean leaderboardLoading = false;
    private List<Long> topMatchDurationsMs = List.of();
    private long sessionGeneration = 0L;

    @FXML
    private StackPane matchRootPane;
    @FXML
    private VBox matchLoadingBox;
    @FXML
    private Label matchLoadingLabel;
    @FXML
    private VBox matchEmptyPane;
    @FXML
    private Label matchEmptyTitleLabel;
    @FXML
    private Label matchEmptyDescriptionLabel;
    @FXML
    private Button matchEmptySwitchModeButton;
    @FXML
    private Button matchEmptyBackButton;

    @FXML
    private VBox matchActivePane;
    @FXML
    private Label matchDeckTitleLabel;
    @FXML
    private Label matchModeBadgeLabel;
    @FXML
    private StackPane matchTimerOverlayHost;
    @FXML
    private HBox matchTimerBox;
    @FXML
    private StackPane matchTimerIconHost;
    @FXML
    private Label matchTimerLabel;
    @FXML
    private Label matchPenaltyBadgeLabel;
    @FXML
    private Button matchExitButton;
    @FXML
    private Label matchPairsCounterLabel;
    @FXML
    private Label matchBestTimeLabel;
    @FXML
    private ToggleButton matchPairModeToggle;
    @FXML
    private Button matchRestartButton;
    @FXML
    private Label matchGrammarNoticeLabel;
    @FXML
    private ScrollPane matchBoardScrollPane;
    @FXML
    private GridPane matchBoardGrid;
    @FXML
    private Label matchShortcutFooterLabel;

    @FXML
    private ScrollPane matchSummaryScrollPane;
    @FXML
    private VBox matchSummaryPane;
    @FXML
    private VBox matchSummaryCard;
    @FXML
    private Label matchNewBestBanner;
    @FXML
    private Label matchSummaryTitleLabel;
    @FXML
    private Label matchSummarySubtitleLabel;
    @FXML
    private Label matchSummaryFinalTimeLabel;
    @FXML
    private Label matchSummaryFinalTimeCaptionLabel;
    @FXML
    private Label matchSummaryPairsLabel;
    @FXML
    private Label matchSummaryPairsCaptionLabel;
    @FXML
    private Label matchSummaryPenaltyLabel;
    @FXML
    private Label matchSummaryPenaltyCaptionLabel;
    @FXML
    private Label matchLeaderboardTitleLabel;
    @FXML
    private VBox matchLeaderboardBox;
    @FXML
    private Button matchPlayAgainButton;
    @FXML
    private Button matchBackToHubButton;

    private Tooltip pairModeToggleTooltip;

    /**
     * Khởi tạo bộ điều khiển chế độ Ghép cặp tính giờ với bộ sinh bảng mặc định.
     *
     * @param practiceSessionService dịch vụ luyện tập dùng nạp thẻ, truy vấn kỷ lục và lưu phiên hoàn thành
     * @param deckService dịch vụ bộ thẻ dùng lấy tiêu đề và thông tin ngôn ngữ bộ thẻ
     * @param localizationManager trình quản lý đa ngôn ngữ VI/EN
     * @param themeManager trình quản lý chủ đề Sáng/Tối
     * @param backgroundTaskExecutor bộ thực thi tác vụ nền ngoài luồng JavaFX
     * @param clock nguồn đồng hồ chuẩn
     * @param onReturnToLauncher hành động gọi lại để quay về màn hình chọn chế độ
     */
    public MatchModeController(
            PracticeSessionService practiceSessionService,
            DeckService deckService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            Clock clock,
            Runnable onReturnToLauncher
    ) {
        this(
                practiceSessionService,
                deckService,
                localizationManager,
                themeManager,
                backgroundTaskExecutor,
                clock,
                onReturnToLauncher,
                new MatchBoardGenerator(),
                new Random()
        );
    }

    /**
     * Khởi tạo bộ điều khiển chế độ Ghép cặp tính giờ với bộ sinh bảng và nguồn ngẫu nhiên tùy chỉnh
     * phục vụ kiểm thử tất định.
     */
    public MatchModeController(
            PracticeSessionService practiceSessionService,
            DeckService deckService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            Clock clock,
            Runnable onReturnToLauncher,
            MatchBoardGenerator boardGenerator,
            Random random
    ) {
        this.practiceSessionService = Objects.requireNonNull(
                practiceSessionService, "practiceSessionService must not be null");
        this.deckService = Objects.requireNonNull(deckService, "deckService must not be null");
        this.localizationManager = Objects.requireNonNull(
                localizationManager, "localizationManager must not be null");
        this.themeManager = Objects.requireNonNull(themeManager, "themeManager must not be null");
        this.backgroundTaskExecutor = Objects.requireNonNull(
                backgroundTaskExecutor, "backgroundTaskExecutor must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.onReturnToLauncher = onReturnToLauncher;
        this.boardGenerator = boardGenerator == null ? new MatchBoardGenerator() : boardGenerator;
        this.random = random == null ? new Random() : random;
    }

    @FXML
    private void initialize() {
        configureIconsAndMotion();
        // Bảo đảm giải phóng bộ đếm thời gian ngay khi khung bị tách khỏi Scene ngoài ý muốn
        matchRootPane.sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene == null) {
                stopStopwatchAndAnimations();
            }
        });
        refreshLocalization();
    }

    /**
     * Bắt đầu phiên chế độ Ghép cặp tính giờ theo yêu cầu khởi chạy từ bộ định tuyến.
     * Toàn bộ truy vấn bộ thẻ, danh sách thẻ và kỷ lục cá nhân đều chạy ngoài luồng JavaFX.
     *
     * @param request yêu cầu khởi chạy luyện tập (bắt buộc có deckId cụ thể theo Hợp đồng 5)
     */
    public void startSession(PracticeLaunchRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        stopStopwatchAndAnimations();
        long generation = ++sessionGeneration;
        this.currentRequest = request;
        this.activeLanguage = request.learningLanguage();
        this.sessionActive = false;
        this.sessionCompleted = false;
        this.currentBoard = null;
        this.selectedTile = null;
        this.loadedCards = List.of();
        this.currentPersonalBestMs = null;
        this.topMatchDurationsMs = List.of();
        this.lastRunWasNewBest = false;
        this.leaderboardLoading = false;

        // Thực thi phòng vệ Hợp đồng 5: chế độ Ghép cặp yêu cầu một bộ thẻ đơn lẻ cụ thể
        if (request.deckId() == null) {
            showEmptyState(false);
            return;
        }

        showLoadingState();
        long deckId = request.deckId();

        backgroundTaskExecutor.runAsync(() -> {
            Optional<Deck> deckOpt = deckService.getDeck(deckId);
            if (deckOpt.isEmpty()) {
                return null;
            }
            Deck deck = deckOpt.get();
            List<PracticeCard> cards = practiceSessionService.loadPracticeCards(
                    deckId,
                    deck.targetLanguage(),
                    request.scope(),
                    PracticeMode.MATCH
            );
            Optional<Long> bestDuration = practiceSessionService.findBestMatchDurationMs(deckId);
            List<Long> topDurations = practiceSessionService.findTopMatchDurations(deckId, LEADERBOARD_LIMIT);
            return new MatchSessionLoadData(deck, cards, bestDuration.orElse(null), topDurations);
        }, loadData -> {
            if (generation != sessionGeneration) {
                return;
            }
            if (loadData == null) {
                showEmptyState(false);
                return;
            }
            this.deckTitle = loadData.deck().title();
            this.activeLanguage = loadData.deck().targetLanguage();
            this.loadedCards = loadData.cards();
            this.currentPersonalBestMs = loadData.bestDurationMs();
            this.topMatchDurationsMs = loadData.topDurationsMs();

            // Chỉ cho phép khởi động bằng Thuật ngữ <-> Cách đọc Kana khi đang ở chế độ tiếng Nhật (JA)
            if (activeLanguage == TargetLanguage.JA
                    && request.direction() == PromptDirection.TERM_TO_READING) {
                this.selectedPairMode = MatchPairMode.TERM_TO_READING;
            } else {
                this.selectedPairMode = MatchPairMode.TERM_TO_MEANING;
            }

            syncPairModeToggleForLanguage();
            startNewBoardRound();
        }, error -> {
            if (generation != sessionGeneration) {
                return;
            }
            showError(error);
            showEmptyState(false);
        });
    }

    @Override
    public Node getRootNode() {
        return matchRootPane;
    }

    @Override
    public boolean hasActiveSession() {
        return sessionActive && !sessionCompleted;
    }

    @Override
    public boolean confirmExitIfNeeded() {
        // Hợp đồng 5: chế độ Ghép cặp thoát tức thì không cần hộp thoại xác nhận
        return true;
    }

    @Override
    public void finishAndCleanup() {
        // Hợp đồng 5: hủy ngay đồng hồ bấm giờ Timeline và không bao giờ lưu lượt chơi dở dang làm kỷ lục
        sessionGeneration++;
        stopStopwatchAndAnimations();
        sessionActive = false;
        selectedTile = null;
    }

    @Override
    public boolean handleKeyEvent(KeyEvent event) {
        if (event == null) {
            return false;
        }
        if (event.getCode() == KeyCode.ESCAPE) {
            event.consume();
            handleExitSession();
            return true;
        }
        return false;
    }

    @Override
    public void refreshLocalization() {
        if (matchRootPane == null) {
            return;
        }
        matchLoadingLabel.setText(localizationManager.get("practice.match.loading"));
        matchModeBadgeLabel.setText(localizationManager.get("practice.match.badge"));
        matchExitButton.setText(localizationManager.get("practice.match.exit"));
        matchRestartButton.setText(localizationManager.get("practice.match.restart"));
        matchPairModeToggle.setText(localizationManager.get("practice.match.pairMode.readingToggle"));
        if (pairModeToggleTooltip == null) {
            pairModeToggleTooltip = new Tooltip();
            matchPairModeToggle.setTooltip(pairModeToggleTooltip);
        }
        pairModeToggleTooltip.setText(localizationManager.get("practice.match.pairMode.readingTooltip"));
        matchPenaltyBadgeLabel.setText(localizationManager.get("practice.match.penaltyFlash"));
        matchGrammarNoticeLabel.setText(localizationManager.get("practice.match.grammarNotice"));
        matchShortcutFooterLabel.setText(localizationManager.get("practice.match.shortcutFooter"));

        matchEmptyTitleLabel.setText(localizationManager.get("practice.match.empty.title"));
        matchEmptySwitchModeButton.setText(localizationManager.get("practice.match.empty.switchToMeaning"));
        matchEmptyBackButton.setText(localizationManager.get("practice.match.empty.backToHub"));
        updateEmptyDescriptionText();

        matchNewBestBanner.setText(localizationManager.get("practice.match.summary.newBest"));
        matchSummaryTitleLabel.setText(localizationManager.get("practice.match.summary.title"));
        matchSummaryFinalTimeCaptionLabel.setText(localizationManager.get("practice.match.summary.finalTimeCaption"));
        matchSummaryPairsCaptionLabel.setText(localizationManager.get("practice.match.summary.pairsCaption"));
        matchSummaryPenaltyCaptionLabel.setText(localizationManager.get("practice.match.summary.mistakesCaption"));
        matchLeaderboardTitleLabel.setText(localizationManager.get("practice.match.summary.leaderboardTitle"));
        matchPlayAgainButton.setText(localizationManager.get("practice.match.summary.playAgain"));
        matchBackToHubButton.setText(localizationManager.get("practice.match.summary.backToHub"));

        matchDeckTitleLabel.setText(deckTitle == null ? "" : deckTitle);
        updatePairsCounterLabel();
        updateBestTimeLabel();
        if (sessionCompleted) {
            renderSummaryTexts();
            renderLeaderboard();
        }
    }

    /**
     * Kiểm tra đồng hồ bấm giờ {@link Timeline} hiện có đang chạy hay không (phục vụ kiểm thử Hợp đồng 5).
     *
     * @return true nếu đồng hồ đang chạy
     */
    public boolean isTimerRunning() {
        return stopwatchTimeline != null && stopwatchTimeline.getStatus() == Animation.Status.RUNNING;
    }

    /**
     * Truy xuất thời lượng hiện hành (bao gồm thời gian đã trôi qua và tổng thời gian phạt) tính bằng mili giây.
     *
     * @return thời lượng hiện tại tính bằng mili giây
     */
    public long getCurrentElapsedMs() {
        return computeCurrentDurationMs();
    }

    /**
     * Truy xuất tổng thời gian phạt ghép sai đã cộng dồn trong ván hiện tại (mili giây).
     *
     * @return tổng thời gian phạt tính bằng mili giây
     */
    public long getPenaltyMs() {
        return penaltyMs;
    }

    /**
     * Truy xuất số lần ghép sai trong ván hiện tại.
     *
     * @return số lần ghép sai
     */
    public int getMismatchCount() {
        return mismatchCount;
    }

    /**
     * Truy xuất bảng chơi hiện hành (hoặc null nếu chưa sinh bảng).
     *
     * @return bản ghi {@link MatchBoard} hiện tại
     */
    public MatchBoard getCurrentBoard() {
        return currentBoard;
    }

    /**
     * Truy xuất kiểu ghép cặp hiện hành (Từ <-> Nghĩa hoặc Từ <-> Cách đọc Kana).
     *
     * @return kiểu ghép cặp hiện tại
     */
    public MatchPairMode getSelectedPairMode() {
        return selectedPairMode;
    }

    /**
     * Truy xuất thành tích nhanh nhất hiện tại (mili giây) hoặc null nếu bộ thẻ chưa có kỷ lục.
     *
     * @return thời gian kỷ lục tính bằng mili giây hoặc null
     */
    public Long getCurrentPersonalBestMs() {
        return currentPersonalBestMs;
    }

    /**
     * Tạo mã định danh nút JavaFX hợp lệ với bộ chọn CSS (không chứa dấu hai chấm) cho từng ô ghép cặp.
     *
     * @param tileId mã ô gốc từ {@link MatchTile#tileId()}
     * @return mã định danh nút JavaFX dạng {@code matchTile_<cardId>_<side>}
     */
    public static String tileNodeId(String tileId) {
        String safe = tileId == null ? "" : tileId.replace(':', '_');
        return "matchTile_" + safe;
    }

    /**
     * Định dạng thời lượng mili giây sang dạng phần mười giây gọn gàng (ví dụ 00.0s, 04.2s, 14.5s).
     *
     * @param durationMs thời lượng tính bằng mili giây
     * @return chuỗi thời gian đã định dạng
     */
    public static String formatDurationTenths(long durationMs) {
        long clamped = Math.max(0L, durationMs);
        double seconds = clamped / 1000.0;
        return String.format(Locale.US, "%04.1fs", seconds);
    }

    @FXML
    private void handleTogglePairMode() {
        // Cách ly nghiêm JA/EN: trong chế độ EN luôn khóa ở Từ <-> Nghĩa
        if (activeLanguage != TargetLanguage.JA) {
            selectedPairMode = MatchPairMode.TERM_TO_MEANING;
            matchPairModeToggle.setSelected(false);
            return;
        }
        selectedPairMode = matchPairModeToggle.isSelected()
                ? MatchPairMode.TERM_TO_READING
                : MatchPairMode.TERM_TO_MEANING;
        startNewBoardRound();
    }

    @FXML
    private void handleRestartBoard() {
        startNewBoardRound();
    }

    @FXML
    private void handlePlayAgain() {
        startNewBoardRound();
    }

    @FXML
    private void handleSwitchEmptyToMeaning() {
        selectedPairMode = MatchPairMode.TERM_TO_MEANING;
        if (matchPairModeToggle != null) {
            matchPairModeToggle.setSelected(false);
        }
        startNewBoardRound();
    }

    @FXML
    public void handleExitSession() {
        finishAndCleanup();
        if (onReturnToLauncher != null) {
            onReturnToLauncher.run();
        }
    }

    private void startNewBoardRound() {
        stopStopwatchAndAnimations();
        this.selectedTile = null;
        this.matchedTileIds.clear();
        this.tileButtonsById.clear();
        this.tilesById.clear();
        this.matchedPairsCount = 0;
        this.mismatchCount = 0;
        this.penaltyMs = 0L;
        this.lastCompletedDurationMs = 0L;
        this.sessionCompleted = false;
        this.lastRunWasNewBest = false;
        this.leaderboardLoading = false;

        MatchPairMode requestedMode = activeLanguage == TargetLanguage.JA
                ? selectedPairMode
                : MatchPairMode.TERM_TO_MEANING;
        MatchBoard generated = boardGenerator.generate(
                loadedCards,
                requestedMode,
                MatchBoardGenerator.DEFAULT_PAIR_COUNT,
                random
        );
        this.currentBoard = generated;

        if (!generated.playable()) {
            this.sessionActive = false;
            showEmptyState(requestedMode == MatchPairMode.TERM_TO_READING);
            return;
        }

        matchDeckTitleLabel.setText(deckTitle == null ? "" : deckTitle);
        syncPairModeToggleForLanguage();
        renderBoardTiles(generated);

        // Hợp đồng 6: hiển thị biểu ngữ khuyến nghị nếu >= 50% thẻ là ngữ pháp dài nhưng vẫn cho phép chơi
        boolean showGrammarNotice = generated.predominantlyLongGrammar();
        matchGrammarNoticeLabel.setVisible(showGrammarNotice);
        matchGrammarNoticeLabel.setManaged(showGrammarNotice);

        updatePairsCounterLabel();
        updateBestTimeLabel();
        hidePenaltyBadgeImmediate();
        matchTimerLabel.setText(formatDurationTenths(0L));

        showActiveBoardPane();
        startStopwatch();
        this.sessionActive = true;
    }

    private void renderBoardTiles(MatchBoard board) {
        matchBoardGrid.getChildren().clear();
        matchBoardGrid.getColumnConstraints().clear();
        matchBoardGrid.getRowConstraints().clear();

        List<MatchTile> tiles = board.tiles();
        int totalTiles = tiles.size();
        int columns = resolveColumnCount(board.pairCount());
        int rows = (int) Math.ceil(totalTiles / (double) columns);

        double percentWidth = 100.0 / columns;
        for (int col = 0; col < columns; col++) {
            ColumnConstraints colConstraints = new ColumnConstraints();
            colConstraints.setPercentWidth(percentWidth);
            colConstraints.setHgrow(Priority.ALWAYS);
            colConstraints.setFillWidth(true);
            matchBoardGrid.getColumnConstraints().add(colConstraints);
        }

        for (int row = 0; row < rows; row++) {
            RowConstraints rowConstraints = new RowConstraints();
            rowConstraints.setMinHeight(TILE_MIN_HEIGHT);
            rowConstraints.setPrefHeight(TILE_PREF_HEIGHT);
            rowConstraints.setMaxHeight(TILE_MAX_HEIGHT);
            rowConstraints.setFillHeight(true);
            matchBoardGrid.getRowConstraints().add(rowConstraints);
        }

        for (int index = 0; index < totalTiles; index++) {
            MatchTile tile = tiles.get(index);
            Button tileButton = createTileButton(tile);
            tileButtonsById.put(tile.tileId(), tileButton);
            tilesById.put(tile.tileId(), tile);

            int col = index % columns;
            int row = index / columns;
            GridPane.setHgrow(tileButton, Priority.ALWAYS);
            GridPane.setVgrow(tileButton, Priority.ALWAYS);
            GridPane.setFillWidth(tileButton, true);
            GridPane.setFillHeight(tileButton, true);
            matchBoardGrid.add(tileButton, col, row);
        }
    }

    private Button createTileButton(MatchTile tile) {
        Button button = new Button(tile.text());
        button.setId(tileNodeId(tile.tileId()));
        button.setUserData(tile);
        button.setFocusTraversable(false);
        button.setWrapText(true);
        button.setTextOverrun(OverrunStyle.ELLIPSIS);
        button.setTextAlignment(TextAlignment.CENTER);
        button.setAlignment(Pos.CENTER);

        // Hợp đồng 6: giới hạn chiều cao cố định (2-3 dòng) để thẻ ngữ pháp hoặc cụm từ dài không làm vỡ lưới
        button.setMinHeight(TILE_MIN_HEIGHT);
        button.setPrefHeight(TILE_PREF_HEIGHT);
        button.setMaxHeight(TILE_MAX_HEIGHT);
        button.setMaxWidth(Double.MAX_VALUE);

        button.getStyleClass().add("match-mode-tile");
        button.getStyleClass().add(tile.side() == MatchTile.TileSide.PROMPT
                ? "match-mode-tile-prompt"
                : "match-mode-tile-answer");
        if (tile.cardType() == CardType.GRAMMAR) {
            button.getStyleClass().add("match-mode-tile-grammar");
        }

        // Gắn Tooltip toàn văn cho mọi ô để người học di chuột đọc trọn nội dung bị thu gọn
        Tooltip fullTextTooltip = new Tooltip(tile.text());
        fullTextTooltip.setWrapText(true);
        fullTextTooltip.setMaxWidth(360.0);
        button.setTooltip(fullTextTooltip);

        button.setOnAction(event -> handleTileClicked(tile));
        MotionHelper.installTactileFeedback(button);
        SakuraHoverEffectHelper.installCursorGlow(button);
        return button;
    }

    private void handleTileClicked(MatchTile clickedTile) {
        if (!sessionActive || sessionCompleted || currentBoard == null || clickedTile == null) {
            return;
        }
        String clickedId = clickedTile.tileId();
        if (matchedTileIds.contains(clickedId)) {
            return;
        }
        Button clickedButton = tileButtonsById.get(clickedId);
        if (clickedButton == null || clickedButton.isDisabled()) {
            return;
        }

        // Hủy trạng thái nháy đỏ ghép sai nếu người dùng chọn nhanh lại ô này
        clearMismatchStateForTile(clickedId, clickedButton);

        // Nhấp lại chính ô đang chọn sẽ hủy chọn ô đó
        if (selectedTile != null && selectedTile.tileId().equals(clickedId)) {
            clickedButton.getStyleClass().remove("match-tile-selected");
            selectedTile = null;
            return;
        }

        // Lần chọn thứ nhất: làm nổi bật ô bằng màu hồng Sakura
        if (selectedTile == null) {
            selectedTile = clickedTile;
            if (!clickedButton.getStyleClass().contains("match-tile-selected")) {
                clickedButton.getStyleClass().add("match-tile-selected");
            }
            return;
        }

        // Lần chọn thứ hai: kiểm tra ghép đúng hoặc ghép sai
        MatchTile firstTile = selectedTile;
        Button firstButton = tileButtonsById.get(firstTile.tileId());
        selectedTile = null;
        if (firstButton != null) {
            firstButton.getStyleClass().remove("match-tile-selected");
        }

        if (currentBoard.isMatch(firstTile, clickedTile)) {
            handleMatchedPair(firstTile, firstButton, clickedTile, clickedButton);
        } else {
            handleMismatchedPair(firstTile, firstButton, clickedTile, clickedButton);
        }
    }

    private void handleMatchedPair(
            MatchTile firstTile,
            Button firstButton,
            MatchTile secondTile,
            Button secondButton
    ) {
        matchedTileIds.add(firstTile.tileId());
        matchedTileIds.add(secondTile.tileId());
        matchedPairsCount++;
        updatePairsCounterLabel();

        applyMatchedTileTransition(firstTile.tileId(), firstButton);
        applyMatchedTileTransition(secondTile.tileId(), secondButton);

        if (currentBoard != null && matchedPairsCount >= currentBoard.pairCount()) {
            handleBoardCompleted();
        }
    }

    private void applyMatchedTileTransition(String tileId, Button button) {
        if (button == null) {
            return;
        }
        stopTileAnimation(tileId);
        button.getStyleClass().removeAll("match-tile-selected", "match-tile-mismatch");
        if (!button.getStyleClass().contains("match-tile-matched")) {
            button.getStyleClass().add("match-tile-matched");
        }
        button.setDisable(true);
        button.setTranslateX(0.0);

        FadeTransition fade = new FadeTransition(Duration.millis(260), button);
        fade.setFromValue(1.0);
        fade.setToValue(MATCHED_TILE_FINAL_OPACITY);
        fade.setInterpolator(MotionHelper.EASE_OUT_CUBIC);

        ScaleTransition shrink = new ScaleTransition(Duration.millis(260), button);
        shrink.setFromX(1.0);
        shrink.setFromY(1.0);
        shrink.setToX(0.95);
        shrink.setToY(0.95);
        shrink.setInterpolator(MotionHelper.EASE_OUT_CUBIC);

        ParallelTransition matchAnim = new ParallelTransition(fade, shrink);
        matchAnim.setOnFinished(event -> {
            button.setOpacity(MATCHED_TILE_FINAL_OPACITY);
            button.setScaleX(0.95);
            button.setScaleY(0.95);
            clearTrackedTileAnimation(tileId, matchAnim);
        });
        trackTileAnimation(tileId, matchAnim);
        matchAnim.play();
    }

    private void handleMismatchedPair(
            MatchTile firstTile,
            Button firstButton,
            MatchTile secondTile,
            Button secondButton
    ) {
        mismatchCount++;
        penaltyMs += MISMATCH_PENALTY_MS;
        updateTimerDisplay();
        triggerPenaltyFeedback();

        applyMismatchShake(firstTile.tileId(), firstButton);
        applyMismatchShake(secondTile.tileId(), secondButton);
    }

    private void applyMismatchShake(String tileId, Button button) {
        if (button == null) {
            return;
        }
        stopTileAnimation(tileId);
        button.getStyleClass().remove("match-tile-selected");
        if (!button.getStyleClass().contains("match-tile-mismatch")) {
            button.getStyleClass().add("match-tile-mismatch");
        }

        // Hiệu ứng lắc ngang nhẹ 260ms kết hợp giữ viền đỏ san hô trong 360ms rồi tự khôi phục
        Timeline shake = new Timeline(
                new KeyFrame(Duration.ZERO, new KeyValue(button.translateXProperty(), 0.0)),
                new KeyFrame(Duration.millis(45), new KeyValue(button.translateXProperty(), -6.0)),
                new KeyFrame(Duration.millis(95), new KeyValue(button.translateXProperty(), 6.0)),
                new KeyFrame(Duration.millis(145), new KeyValue(button.translateXProperty(), -4.0)),
                new KeyFrame(Duration.millis(195), new KeyValue(button.translateXProperty(), 4.0)),
                new KeyFrame(Duration.millis(240), new KeyValue(button.translateXProperty(), 0.0)),
                new KeyFrame(Duration.millis(360), new KeyValue(button.translateXProperty(), 0.0))
        );
        shake.setOnFinished(event -> {
            button.setTranslateX(0.0);
            button.getStyleClass().remove("match-tile-mismatch");
            clearTrackedTileAnimation(tileId, shake);
        });
        trackTileAnimation(tileId, shake);
        shake.play();
    }

    private void clearMismatchStateForTile(String tileId, Button button) {
        stopTileAnimation(tileId);
        button.setTranslateX(0.0);
        button.getStyleClass().remove("match-tile-mismatch");
    }

    private void triggerPenaltyFeedback() {
        // Nháy nhẹ khung đồng hồ bằng viền đỏ san hô
        if (timerPenaltyFlashTransition != null) {
            timerPenaltyFlashTransition.stop();
        }
        if (!matchTimerBox.getStyleClass().contains("match-mode-timer-pill-penalty")) {
            matchTimerBox.getStyleClass().add("match-mode-timer-pill-penalty");
        }
        timerPenaltyFlashTransition = new PauseTransition(Duration.millis(420));
        timerPenaltyFlashTransition.setOnFinished(event -> {
            matchTimerBox.getStyleClass().remove("match-mode-timer-pill-penalty");
            timerPenaltyFlashTransition = null;
        });
        timerPenaltyFlashTransition.play();

        // Hiển thị chỉ báo nổi "+1.0s" trượt nhẹ lên trên và mờ dần
        if (penaltyBadgeAnimation != null) {
            penaltyBadgeAnimation.stop();
        }
        matchPenaltyBadgeLabel.setText(localizationManager.get("practice.match.penaltyFlash"));
        matchPenaltyBadgeLabel.setVisible(true);
        matchPenaltyBadgeLabel.setOpacity(1.0);
        matchPenaltyBadgeLabel.setTranslateY(-2.0);

        TranslateTransition floatUp = new TranslateTransition(Duration.millis(720), matchPenaltyBadgeLabel);
        floatUp.setFromY(-2.0);
        floatUp.setToY(-22.0);
        floatUp.setInterpolator(MotionHelper.EASE_OUT_CUBIC);

        FadeTransition fadeOut = new FadeTransition(Duration.millis(720), matchPenaltyBadgeLabel);
        fadeOut.setFromValue(1.0);
        fadeOut.setToValue(0.0);
        fadeOut.setDelay(Duration.millis(180));

        ParallelTransition badgeAnim = new ParallelTransition(floatUp, fadeOut);
        badgeAnim.setOnFinished(event -> {
            matchPenaltyBadgeLabel.setVisible(false);
            matchPenaltyBadgeLabel.setOpacity(1.0);
            matchPenaltyBadgeLabel.setTranslateY(0.0);
            if (penaltyBadgeAnimation == badgeAnim) {
                penaltyBadgeAnimation = null;
            }
        });
        penaltyBadgeAnimation = badgeAnim;
        badgeAnim.play();
    }

    private void handleBoardCompleted() {
        long finalDurationMs = computeCurrentDurationMs();
        stopStopwatch();
        this.lastCompletedDurationMs = finalDurationMs;
        this.sessionActive = false;
        this.sessionCompleted = true;
        this.selectedTile = null;
        matchTimerLabel.setText(formatDurationTenths(finalDurationMs));

        boolean isNewBest = currentPersonalBestMs == null || finalDurationMs < currentPersonalBestMs;
        this.lastRunWasNewBest = isNewBest;
        if (isNewBest) {
            this.currentPersonalBestMs = finalDurationMs;
            updateBestTimeLabel();
        }

        this.leaderboardLoading = true;
        renderSummaryTexts();
        renderLeaderboard();
        showSummaryOverlay();
        MotionHelper.animateCelebration(matchSummaryCard);

        persistCompletedSessionAsync(finalDurationMs);
    }

    private void persistCompletedSessionAsync(long finalDurationMs) {
        if (currentRequest == null || currentRequest.deckId() == null || currentBoard == null) {
            this.leaderboardLoading = false;
            renderLeaderboard();
            return;
        }
        long generation = this.sessionGeneration;
        long deckId = currentRequest.deckId();
        Instant started = roundStartedAt == null ? clock.instant() : roundStartedAt;
        Instant completed = clock.instant();
        if (completed.isBefore(started)) {
            completed = started.plusMillis(finalDurationMs);
        }

        String promptDirectionCode = currentBoard.pairMode() == MatchPairMode.TERM_TO_READING
                ? PracticeSession.DIRECTION_TERM_TO_READING
                : PracticeSession.DIRECTION_TERM_TO_MEANING;
        PracticeSession sessionToSave = new PracticeSession(
                null,
                deckId,
                activeLanguage,
                PracticeSession.MODE_MATCH,
                currentRequest.scope().name(),
                promptDirectionCode,
                currentBoard.pairCount(),
                currentBoard.pairCount(),
                100.0,
                finalDurationMs,
                started,
                completed
        );

        backgroundTaskExecutor.runAsync(() -> {
            PracticeSession saved = practiceSessionService.savePracticeSession(sessionToSave);
            Optional<Long> bestMs = practiceSessionService.findBestMatchDurationMs(deckId);
            List<Long> topDurations = practiceSessionService.findTopMatchDurations(deckId, LEADERBOARD_LIMIT);
            return new MatchCompletionSaveData(saved, bestMs.orElse(finalDurationMs), topDurations);
        }, saveData -> {
            if (generation != sessionGeneration) {
                return;
            }
            this.currentPersonalBestMs = saveData.bestDurationMs();
            this.topMatchDurationsMs = saveData.topDurationsMs();
            this.leaderboardLoading = false;
            updateBestTimeLabel();
            renderLeaderboard();
        }, error -> {
            if (generation != sessionGeneration) {
                return;
            }
            this.leaderboardLoading = false;
            renderLeaderboard();
            showError(error);
        });
    }

    private void renderSummaryTexts() {
        matchNewBestBanner.setVisible(lastRunWasNewBest);
        matchNewBestBanner.setManaged(lastRunWasNewBest);
        matchNewBestBanner.setText(localizationManager.get("practice.match.summary.newBest"));

        int pairs = currentBoard == null ? 0 : currentBoard.pairCount();
        matchSummaryTitleLabel.setText(localizationManager.get("practice.match.summary.title"));
        matchSummarySubtitleLabel.setText(localizationManager.get(
                "practice.match.summary.subtitle", pairs, deckTitle));
        matchSummaryFinalTimeLabel.setText(formatDurationTenths(lastCompletedDurationMs));
        matchSummaryPairsLabel.setText(Integer.toString(pairs));
        if (mismatchCount == 0) {
            matchSummaryPenaltyLabel.setText(localizationManager.get("practice.match.summary.mistakesNone"));
        } else {
            matchSummaryPenaltyLabel.setText(localizationManager.get(
                    "practice.match.summary.mistakesWithPenalty",
                    mismatchCount,
                    formatDurationTenths(penaltyMs)
            ));
        }
    }

    private void renderLeaderboard() {
        matchLeaderboardBox.getChildren().clear();
        if (leaderboardLoading) {
            Label loading = new Label(localizationManager.get("practice.match.summary.leaderboardLoading"));
            loading.getStyleClass().add("muted-label");
            matchLeaderboardBox.getChildren().add(loading);
            return;
        }
        if (topMatchDurationsMs.isEmpty()) {
            Label empty = new Label(localizationManager.get("practice.match.summary.leaderboardEmpty"));
            empty.getStyleClass().add("muted-label");
            matchLeaderboardBox.getChildren().add(empty);
            return;
        }

        boolean highlightedCurrent = false;
        for (int index = 0; index < topMatchDurationsMs.size(); index++) {
            long durationMs = topMatchDurationsMs.get(index);
            int rank = index + 1;
            boolean isCurrentRun = !highlightedCurrent && durationMs == lastCompletedDurationMs;
            if (isCurrentRun) {
                highlightedCurrent = true;
            }

            Label rankLabel = new Label(localizationManager.get("practice.match.summary.leaderboardRank", rank));
            rankLabel.getStyleClass().add("match-mode-leaderboard-rank");
            if (rank == 1) {
                rankLabel.getStyleClass().add("match-mode-leaderboard-rank-gold");
            }

            Label timeLabel = new Label(formatDurationTenths(durationMs));
            timeLabel.getStyleClass().add("match-mode-leaderboard-time");

            Region spacer = new Region();
            HBox.setHgrow(spacer, Priority.ALWAYS);

            HBox row = new HBox(10, rankLabel, timeLabel, spacer);
            row.setId("matchLeaderboardRow_" + rank);
            row.setAlignment(Pos.CENTER_LEFT);
            row.getStyleClass().add("match-mode-leaderboard-row");
            if (isCurrentRun) {
                row.getStyleClass().add("match-mode-leaderboard-row-current");
                Label currentTag = new Label(localizationManager.get("practice.match.summary.leaderboardCurrentTag"));
                currentTag.getStyleClass().addAll("badge", "badge-sakura");
                row.getChildren().add(currentTag);
            }
            matchLeaderboardBox.getChildren().add(row);
        }
    }

    private void startStopwatch() {
        stopStopwatch();
        this.roundStartedAt = clock.instant();
        this.roundStartNanos = System.nanoTime();
        this.stopwatchRunning = true;
        updateTimerDisplay();

        // Cập nhật mượt mỗi 50ms để hiển thị chính xác phần mười giây (00.0s)
        stopwatchTimeline = new Timeline(new KeyFrame(Duration.millis(50), event -> updateTimerDisplay()));
        stopwatchTimeline.setCycleCount(Animation.INDEFINITE);
        stopwatchTimeline.play();
    }

    private void stopStopwatch() {
        stopwatchRunning = false;
        if (stopwatchTimeline != null) {
            stopwatchTimeline.stop();
            stopwatchTimeline = null;
        }
    }

    private void stopStopwatchAndAnimations() {
        stopStopwatch();
        if (penaltyBadgeAnimation != null) {
            penaltyBadgeAnimation.stop();
            penaltyBadgeAnimation = null;
        }
        if (timerPenaltyFlashTransition != null) {
            timerPenaltyFlashTransition.stop();
            timerPenaltyFlashTransition = null;
        }
        if (matchTimerBox != null) {
            matchTimerBox.getStyleClass().remove("match-mode-timer-pill-penalty");
        }
        hidePenaltyBadgeImmediate();
        for (Animation anim : new ArrayList<>(tileAnimationsById.values())) {
            anim.stop();
        }
        tileAnimationsById.clear();
        for (Animation anim : new ArrayList<>(activeAnimations)) {
            anim.stop();
        }
        activeAnimations.clear();
    }

    private void hidePenaltyBadgeImmediate() {
        if (matchPenaltyBadgeLabel != null) {
            matchPenaltyBadgeLabel.setVisible(false);
            matchPenaltyBadgeLabel.setOpacity(1.0);
            matchPenaltyBadgeLabel.setTranslateY(0.0);
        }
    }

    private long computeCurrentDurationMs() {
        if (sessionCompleted) {
            return lastCompletedDurationMs;
        }
        if (!stopwatchRunning) {
            return penaltyMs;
        }
        long elapsedWallMs = Math.max(0L, (System.nanoTime() - roundStartNanos) / 1_000_000L);
        return elapsedWallMs + penaltyMs;
    }

    private void updateTimerDisplay() {
        if (matchTimerLabel != null) {
            matchTimerLabel.setText(formatDurationTenths(computeCurrentDurationMs()));
        }
    }

    private void updatePairsCounterLabel() {
        if (matchPairsCounterLabel == null) {
            return;
        }
        int totalPairs = currentBoard == null ? 0 : currentBoard.pairCount();
        matchPairsCounterLabel.setText(localizationManager.get(
                "practice.match.pairsCounter", matchedPairsCount, totalPairs));
    }

    private void updateBestTimeLabel() {
        if (matchBestTimeLabel == null) {
            return;
        }
        if (currentPersonalBestMs == null) {
            matchBestTimeLabel.setText(localizationManager.get("practice.match.bestEmpty"));
        } else {
            matchBestTimeLabel.setText(localizationManager.get(
                    "practice.match.bestValue", formatDurationTenths(currentPersonalBestMs)));
        }
    }

    private void syncPairModeToggleForLanguage() {
        if (matchPairModeToggle == null) {
            return;
        }
        // Cách ly ngôn ngữ JA/EN: chỉ hiển thị tùy chọn Thuật ngữ <-> Cách đọc Kana khi đang học tiếng Nhật
        boolean showReadingToggle = activeLanguage == TargetLanguage.JA;
        matchPairModeToggle.setVisible(showReadingToggle);
        matchPairModeToggle.setManaged(showReadingToggle);
        if (!showReadingToggle) {
            selectedPairMode = MatchPairMode.TERM_TO_MEANING;
            matchPairModeToggle.setSelected(false);
        } else {
            matchPairModeToggle.setSelected(selectedPairMode == MatchPairMode.TERM_TO_READING);
        }
    }

    private void updateEmptyDescriptionText() {
        if (matchEmptyDescriptionLabel == null) {
            return;
        }
        boolean readingUnavailable = activeLanguage == TargetLanguage.JA
                && selectedPairMode == MatchPairMode.TERM_TO_READING;
        matchEmptyDescriptionLabel.setText(localizationManager.get(
                readingUnavailable
                        ? "practice.match.empty.readingDescription"
                        : "practice.match.empty.description"));
    }

    private void showLoadingState() {
        setVisibleManaged(matchLoadingBox, true);
        setVisibleManaged(matchEmptyPane, false);
        setVisibleManaged(matchActivePane, false);
        setVisibleManaged(matchSummaryPane, false);
    }

    private void showEmptyState(boolean allowSwitchToMeaning) {
        updateEmptyDescriptionText();
        setVisibleManaged(matchEmptySwitchModeButton, allowSwitchToMeaning);
        setVisibleManaged(matchLoadingBox, false);
        setVisibleManaged(matchEmptyPane, true);
        setVisibleManaged(matchActivePane, false);
        setVisibleManaged(matchSummaryPane, false);
    }

    private void showActiveBoardPane() {
        setVisibleManaged(matchLoadingBox, false);
        setVisibleManaged(matchEmptyPane, false);
        setVisibleManaged(matchActivePane, true);
        setVisibleManaged(matchSummaryPane, false);
    }

    private void showSummaryOverlay() {
        setVisibleManaged(matchLoadingBox, false);
        setVisibleManaged(matchEmptyPane, false);
        setVisibleManaged(matchActivePane, false);
        setVisibleManaged(matchSummaryPane, true);
    }

    private static void setVisibleManaged(Node node, boolean visible) {
        if (node != null) {
            node.setVisible(visible);
            node.setManaged(visible);
        }
    }

    private static int resolveColumnCount(int pairCount) {
        return switch (pairCount) {
            case 2 -> 2;
            case 3 -> 3;
            case 5 -> 5;
            default -> 4;
        };
    }

    private void trackTileAnimation(String tileId, Animation animation) {
        tileAnimationsById.put(tileId, animation);
        activeAnimations.add(animation);
    }

    private void stopTileAnimation(String tileId) {
        Animation existing = tileAnimationsById.remove(tileId);
        if (existing != null) {
            existing.stop();
            activeAnimations.remove(existing);
        }
    }

    private void clearTrackedTileAnimation(String tileId, Animation expected) {
        if (tileAnimationsById.get(tileId) == expected) {
            tileAnimationsById.remove(tileId);
        }
        activeAnimations.remove(expected);
    }

    private void configureIconsAndMotion() {
        if (matchTimerIconHost != null) {
            matchTimerIconHost.getChildren().setAll(VectorIconHelper.createIcon(Icon.CLOCK, 15.0, "vector-icon-accent"));
        }
        matchExitButton.setGraphic(VectorIconHelper.createIcon(Icon.EXIT, 14.0));
        matchRestartButton.setGraphic(VectorIconHelper.createIcon(Icon.REFRESH, 14.0));
        matchPlayAgainButton.setGraphic(VectorIconHelper.createIcon(Icon.REFRESH, 14.0, "vector-icon-white"));
        matchBackToHubButton.setGraphic(VectorIconHelper.createIcon(Icon.CHEVRON_LEFT, 14.0));
        matchEmptyBackButton.setGraphic(VectorIconHelper.createIcon(Icon.CHEVRON_LEFT, 14.0));

        MotionHelper.installTactileFeedback(matchExitButton);
        MotionHelper.installTactileFeedback(matchRestartButton);
        MotionHelper.installTactileFeedback(matchPairModeToggle);
        MotionHelper.installTactileFeedback(matchPlayAgainButton);
        MotionHelper.installTactileFeedback(matchBackToHubButton);
        MotionHelper.installTactileFeedback(matchEmptySwitchModeButton);
        MotionHelper.installTactileFeedback(matchEmptyBackButton);
    }

    private Window getWindow() {
        return matchRootPane != null && matchRootPane.getScene() != null
                ? matchRootPane.getScene().getWindow()
                : null;
    }

    private void showError(Throwable error) {
        String message = error == null || error.getMessage() == null
                ? localizationManager.get("common.error")
                : error.getMessage();
        DialogHelper.showError(getWindow(), message, localizationManager, themeManager);
    }

    private record MatchSessionLoadData(
            Deck deck,
            List<PracticeCard> cards,
            Long bestDurationMs,
            List<Long> topDurationsMs
    ) {
    }

    private record MatchCompletionSaveData(
            PracticeSession savedSession,
            long bestDurationMs,
            List<Long> topDurationsMs
    ) {
    }
}
