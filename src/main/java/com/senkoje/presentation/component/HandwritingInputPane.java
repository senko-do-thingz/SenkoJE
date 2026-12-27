package com.senkoje.presentation.component;

import com.senkoje.domain.kanji.HandwritingRecognizer;
import com.senkoje.domain.kanji.RecognitionCandidate;
import com.senkoje.domain.kanji.StrokeMatchEvaluator.StrokePoint;
import com.senkoje.presentation.i18n.LocalizationManager;
import com.senkoje.presentation.theme.MotionHelper;
import com.senkoje.presentation.theme.VectorIconHelper;
import com.senkoje.presentation.theme.VectorIconHelper.Icon;
import com.senkoje.presentation.util.BackgroundTaskExecutor;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javafx.animation.PauseTransition;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.WeakChangeListener;
import javafx.concurrent.Task;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

/**
 * Thành phần nhập chữ Hán bằng viết tay tái sử dụng (dùng trong Từ điển Kanji, bảng chọn bộ thủ và màn hình Bộ thủ).
 * Tái sử dụng trực tiếp {@link StrokeDrawingSurface} chung với {@link KanjiPracticeCanvas},
 * tự động gom nhịp (debounce) và chạy nhận diện ngoại tuyến trên {@link BackgroundTaskExecutor}
 * với cơ chế hủy kết quả lỗi thời theo bộ đếm thế hệ, hiển thị tối đa 10 ứng viên chữ Hán trực tiếp.
 */
public class HandwritingInputPane extends HBox {

    public static final double DEFAULT_CANVAS_SIZE = 160.0;
    public static final double SPACIOUS_CANVAS_SIZE = 210.0;
    public static final int MAX_CANDIDATES = 10;
    public static final double DEFAULT_DEBOUNCE_MILLIS = 120.0;

    private static final double DEFAULT_CANVAS_PADDING = 10.0;
    private static final double DEFAULT_PEN_WIDTH = 4.2;

    private enum StatusState {
        EMPTY,
        RECOGNIZING,
        RESULTS,
        NO_CANDIDATES,
        ERROR
    }

    private final Supplier<HandwritingRecognizer> recognizerSupplier;
    private final LocalizationManager localizationManager;
    private final BackgroundTaskExecutor backgroundTaskExecutor;
    private final Consumer<String> onCandidateSelected;
    private final Runnable onClose;

    private final StrokeDrawingSurface drawingSurface;
    private final Label titleLabel;
    private final Label strokeCountLabel;
    private final ProgressIndicator loadingIndicator;
    private final Button undoButton;
    private final Button clearButton;
    private final Button closeButton;
    private final Label hintLabel;
    private final FlowPane candidateStrip;
    private final Label shortcutsHintLabel;

    private final AtomicLong recognitionGeneration = new AtomicLong(0L);
    private final PauseTransition recognitionDebounce;
    private Task<List<RecognitionCandidate>> activeRecognitionTask;
    private List<RecognitionCandidate> latestCandidates = List.of();
    private StatusState statusState = StatusState.EMPTY;

    // Giữ tham chiếu mạnh để gắn WeakChangeListener cho sự kiện đổi ngôn ngữ trực tiếp VI <-> EN
    private final ChangeListener<Locale> localeChangeListener =
            (obs, oldLocale, newLocale) -> refreshLocalizedDynamicText();

    /**
     * Khởi tạo bảng vẽ tay nhận diện chữ Hán với kích thước khung vẽ mặc định (160x160).
     *
     * @param recognizerSupplier nguồn cung cấp bộ nhận diện ngoại tuyến (luôn được gọi trên luồng nền)
     * @param localizationManager trình quản lý đa ngôn ngữ VI/EN
     * @param backgroundTaskExecutor bộ thực thi tác vụ nền của ứng dụng
     * @param onCandidateSelected hàm gọi lại khi người dùng nhấp chọn một ứng viên Kanji
     * @param onClose hàm gọi lại khi đóng bảng vẽ hoặc nhấn phím Esc (có thể null nếu nhúng cố định)
     */
    public HandwritingInputPane(
            Supplier<HandwritingRecognizer> recognizerSupplier,
            LocalizationManager localizationManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            Consumer<String> onCandidateSelected,
            Runnable onClose
    ) {
        this(
                recognizerSupplier,
                localizationManager,
                backgroundTaskExecutor,
                onCandidateSelected,
                onClose,
                DEFAULT_CANVAS_SIZE
        );
    }

    /**
     * Khởi tạo bảng vẽ tay nhận diện chữ Hán với kích thước khung vẽ tùy chỉnh.
     *
     * @param recognizerSupplier nguồn cung cấp bộ nhận diện ngoại tuyến (luôn được gọi trên luồng nền)
     * @param localizationManager trình quản lý đa ngôn ngữ VI/EN
     * @param backgroundTaskExecutor bộ thực thi tác vụ nền của ứng dụng
     * @param onCandidateSelected hàm gọi lại khi người dùng nhấp chọn một ứng viên Kanji
     * @param onClose hàm gọi lại khi đóng bảng vẽ hoặc nhấn phím Esc (có thể null nếu nhúng cố định)
     * @param canvasSize kích thước cạnh bảng vẽ vuông (pixel)
     */
    public HandwritingInputPane(
            Supplier<HandwritingRecognizer> recognizerSupplier,
            LocalizationManager localizationManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            Consumer<String> onCandidateSelected,
            Runnable onClose,
            double canvasSize
    ) {
        this.recognizerSupplier = Objects.requireNonNull(
                recognizerSupplier, "recognizerSupplier must not be null");
        this.localizationManager = Objects.requireNonNull(
                localizationManager, "localizationManager must not be null");
        this.backgroundTaskExecutor = Objects.requireNonNull(
                backgroundTaskExecutor, "backgroundTaskExecutor must not be null");
        this.onCandidateSelected = onCandidateSelected;
        this.onClose = onClose;

        setSpacing(14);
        setAlignment(Pos.TOP_LEFT);
        getStyleClass().add("handwriting-input-pane");

        drawingSurface = new StrokeDrawingSurface(
                Math.max(120.0, canvasSize),
                DEFAULT_CANVAS_PADDING,
                DEFAULT_PEN_WIDTH
        );
        drawingSurface.setId("handwritingCanvasPane");
        drawingSurface.setOnStrokeStarted(this::refreshButtonStatesAndCount);
        drawingSurface.setOnStrokesChanged(this::handleStrokesMutated);

        recognitionDebounce = new PauseTransition(Duration.millis(DEFAULT_DEBOUNCE_MILLIS));

        // Cột phải: thanh tiêu đề + nút điều khiển + dải tối đa 10 ứng viên chữ Hán + gợi ý phím tắt
        VBox rightColumn = new VBox(8);
        rightColumn.setAlignment(Pos.TOP_LEFT);
        HBox.setHgrow(rightColumn, Priority.ALWAYS);

        titleLabel = new Label();
        titleLabel.getStyleClass().add("handwriting-header-title");
        titleLabel.setMinWidth(Region.USE_PREF_SIZE);
        localizationManager.bind(titleLabel, "handwriting.title");

        strokeCountLabel = new Label();
        strokeCountLabel.setId("handwritingStrokeCountLabel");
        strokeCountLabel.getStyleClass().add("handwriting-stroke-count");
        strokeCountLabel.setMinWidth(Region.USE_PREF_SIZE);

        loadingIndicator = new ProgressIndicator();
        loadingIndicator.setId("handwritingLoadingIndicator");
        loadingIndicator.setMaxSize(14, 14);
        loadingIndicator.setPrefSize(14, 14);
        loadingIndicator.setVisible(false);
        loadingIndicator.setManaged(false);

        Region headerSpacer = new Region();
        HBox.setHgrow(headerSpacer, Priority.ALWAYS);

        undoButton = new Button();
        undoButton.setId("handwritingUndoButton");
        undoButton.getStyleClass().add("secondary-button");
        undoButton.setMinWidth(Region.USE_PREF_SIZE);
        localizationManager.bind(undoButton, "handwriting.undo");
        Tooltip undoTip = new Tooltip();
        localizationManager.bindTooltip(undoTip, "handwriting.undoTooltip");
        undoButton.setTooltip(undoTip);
        undoButton.setOnAction(event -> undoLastStroke());
        MotionHelper.installTactileFeedback(undoButton);

        clearButton = new Button();
        clearButton.setId("handwritingClearButton");
        clearButton.getStyleClass().add("secondary-button");
        clearButton.setMinWidth(Region.USE_PREF_SIZE);
        localizationManager.bind(clearButton, "handwriting.clear");
        Tooltip clearTip = new Tooltip();
        localizationManager.bindTooltip(clearTip, "handwriting.clearTooltip");
        clearButton.setTooltip(clearTip);
        clearButton.setOnAction(event -> clear());
        MotionHelper.installTactileFeedback(clearButton);

        closeButton = new Button();
        closeButton.setId("handwritingCloseButton");
        closeButton.getStyleClass().add("handwriting-close-button");
        closeButton.setGraphic(VectorIconHelper.createIcon(Icon.CLEAR, 13.0));
        closeButton.setMinWidth(Region.USE_PREF_SIZE);
        Tooltip closeTip = new Tooltip();
        localizationManager.bindTooltip(closeTip, "handwriting.closeTooltip");
        closeButton.setTooltip(closeTip);
        boolean closable = onClose != null;
        closeButton.setVisible(closable);
        closeButton.setManaged(closable);
        closeButton.setOnAction(event -> {
            cancelPendingRecognition();
            if (this.onClose != null) {
                this.onClose.run();
            }
        });
        MotionHelper.installTactileFeedback(closeButton);

        HBox headerRow = new HBox(
                8,
                titleLabel,
                strokeCountLabel,
                loadingIndicator,
                headerSpacer,
                undoButton,
                clearButton,
                closeButton
        );
        headerRow.setAlignment(Pos.CENTER_LEFT);

        hintLabel = new Label();
        hintLabel.setId("handwritingHintLabel");
        hintLabel.getStyleClass().add("handwriting-hint-label");
        hintLabel.setWrapText(true);
        hintLabel.setMinHeight(Region.USE_PREF_SIZE);

        candidateStrip = new FlowPane(8, 8);
        candidateStrip.setId("handwritingCandidateStrip");
        candidateStrip.setAlignment(Pos.CENTER_LEFT);
        candidateStrip.getStyleClass().add("handwriting-candidate-strip");
        VBox.setVgrow(candidateStrip, Priority.ALWAYS);

        shortcutsHintLabel = new Label();
        shortcutsHintLabel.setId("handwritingShortcutsHintLabel");
        shortcutsHintLabel.getStyleClass().add("handwriting-shortcut-hint");
        shortcutsHintLabel.setWrapText(true);
        localizationManager.bind(
                shortcutsHintLabel,
                closable ? "handwriting.shortcutsHint" : "handwriting.shortcutsHintNoClose"
        );

        rightColumn.getChildren().addAll(headerRow, hintLabel, candidateStrip, shortcutsHintLabel);
        getChildren().addAll(drawingSurface, rightColumn);

        installKeyboardShortcuts();
        localizationManager.localeProperty().addListener(new WeakChangeListener<>(localeChangeListener));

        refreshButtonStatesAndCount();
        refreshLocalizedDynamicText();
    }

    /**
     * Điều chỉnh thời gian gom nhịp nhận diện (mặc định 120 ms, hữu ích cho kiểm thử tự động).
     *
     * @param debounceMillis thời gian trì hoãn theo mili-giây (>= 0)
     */
    public void setDebounceMillis(double debounceMillis) {
        recognitionDebounce.setDuration(Duration.millis(Math.max(0.0, debounceMillis)));
    }

    /**
     * Thêm một nét vẽ theo cặp tọa độ pixel [x0, y0, x1, y1, ...] trên bảng vẽ và kích hoạt nhận diện nền.
     *
     * @param xyPairs mảng cặp tọa độ chẵn trong khung bảng vẽ
     */
    public void addStroke(double... xyPairs) {
        drawingSurface.addStroke(xyPairs);
    }

    /**
     * Thêm một nét vẽ theo hệ tọa độ chuẩn hóa 109x109 của KanjiVG và kích hoạt nhận diện nền.
     *
     * @param normalizedPoints danh sách điểm chuẩn hóa 109x109
     */
    public void addNormalizedStroke(List<StrokePoint> normalizedPoints) {
        drawingSurface.addNormalizedStroke(normalizedPoints);
    }

    /**
     * Hoàn tác nét vẽ gần nhất và tự động nhận diện lại phần nét còn lại (hoặc xóa sạch ứng viên nếu hết nét).
     */
    public void undoLastStroke() {
        drawingSurface.undoLastStroke();
    }

    /**
     * Xóa toàn bộ nét vẽ trên bảng, hủy mọi tác vụ nhận diện đang chạy và đặt lại dải ứng viên về rỗng.
     */
    public void clear() {
        cancelPendingRecognition();
        latestCandidates = List.of();
        statusState = StatusState.EMPTY;
        candidateStrip.getChildren().clear();
        drawingSurface.clearStrokes();
        refreshButtonStatesAndCount();
        refreshLocalizedDynamicText();
    }

    /**
     * Hủy mọi tác vụ nhận diện đang chờ hoặc đang chạy ở nền để kết quả lỗi thời không ghi đè giao diện.
     */
    public void cancelPendingRecognition() {
        recognitionGeneration.incrementAndGet();
        recognitionDebounce.stop();
        if (activeRecognitionTask != null) {
            activeRecognitionTask.cancel(false);
            activeRecognitionTask = null;
        }
        setRecognizing(false);
    }

    /**
     * Trả về bề mặt bảng vẽ (phục vụ kiểm thử sự kiện chuột và kiểm tra CSS).
     */
    public Pane getCanvasPane() {
        return drawingSurface;
    }

    /**
     * Trả về danh sách bất biến các nét đã vẽ theo hệ tọa độ chuẩn hóa 109x109.
     */
    public List<List<StrokePoint>> getNormalizedStrokes() {
        return drawingSurface.getNormalizedStrokes();
    }

    /**
     * Trả về số nét hiện đang có trên bảng vẽ.
     */
    public int getStrokeCount() {
        return drawingSurface.getStrokeCount();
    }

    /**
     * Trả về danh sách ứng viên chữ Hán gần nhất đã được nhận diện (tối đa 10 phần tử).
     */
    public List<RecognitionCandidate> getLatestCandidates() {
        return latestCandidates;
    }

    /**
     * Trả về danh sách ký tự Kanji đang hiển thị trong dải ứng viên.
     */
    public List<String> getCandidateKanjiList() {
        List<String> kanjiList = new ArrayList<>(latestCandidates.size());
        for (RecognitionCandidate candidate : latestCandidates) {
            kanjiList.add(candidate.kanji());
        }
        return List.copyOf(kanjiList);
    }

    public FlowPane getCandidateStrip() {
        return candidateStrip;
    }

    public Button getUndoButton() {
        return undoButton;
    }

    public Button getClearButton() {
        return clearButton;
    }

    public Button getCloseButton() {
        return closeButton;
    }

    public Label getHintLabel() {
        return hintLabel;
    }

    public Label getStrokeCountLabel() {
        return strokeCountLabel;
    }

    private void installKeyboardShortcuts() {
        addEventHandler(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ESCAPE && onClose != null) {
                cancelPendingRecognition();
                onClose.run();
                event.consume();
                return;
            }
            if ((event.isControlDown() || event.isMetaDown())
                    && !event.isShiftDown()
                    && event.getCode() == KeyCode.Z) {
                if (event.getTarget() instanceof TextInputControl) {
                    return;
                }
                undoLastStroke();
                event.consume();
            }
        });
    }

    private void handleStrokesMutated() {
        refreshButtonStatesAndCount();
        long generation = recognitionGeneration.incrementAndGet();
        recognitionDebounce.stop();
        if (activeRecognitionTask != null) {
            activeRecognitionTask.cancel(false);
            activeRecognitionTask = null;
        }

        if (drawingSurface.isEmpty()) {
            setRecognizing(false);
            latestCandidates = List.of();
            candidateStrip.getChildren().clear();
            statusState = StatusState.EMPTY;
            refreshLocalizedDynamicText();
            return;
        }

        statusState = StatusState.RECOGNIZING;
        setRecognizing(true);
        refreshLocalizedDynamicText();

        recognitionDebounce.setOnFinished(event -> launchRecognitionAsync(generation));
        recognitionDebounce.playFromStart();
    }

    private void launchRecognitionAsync(long generation) {
        if (generation != recognitionGeneration.get()) {
            return;
        }
        List<List<StrokePoint>> strokesSnapshot = drawingSurface.getNormalizedStrokes();
        if (strokesSnapshot.isEmpty()) {
            setRecognizing(false);
            return;
        }

        activeRecognitionTask = backgroundTaskExecutor.runAsync(
                () -> {
                    if (generation != recognitionGeneration.get() || Thread.currentThread().isInterrupted()) {
                        return List.<RecognitionCandidate>of();
                    }
                    HandwritingRecognizer recognizer = recognizerSupplier.get();
                    if (recognizer == null || generation != recognitionGeneration.get()) {
                        return List.<RecognitionCandidate>of();
                    }
                    return recognizer.recognize(strokesSnapshot, MAX_CANDIDATES);
                },
                candidates -> {
                    if (generation != recognitionGeneration.get()) {
                        return;
                    }
                    activeRecognitionTask = null;
                    setRecognizing(false);
                    applyRecognitionResults(candidates);
                },
                error -> {
                    if (generation != recognitionGeneration.get()) {
                        return;
                    }
                    activeRecognitionTask = null;
                    setRecognizing(false);
                    latestCandidates = List.of();
                    candidateStrip.getChildren().clear();
                    statusState = StatusState.ERROR;
                    refreshLocalizedDynamicText();
                }
        );
    }

    private void applyRecognitionResults(List<RecognitionCandidate> candidates) {
        if (candidates == null || candidates.isEmpty()) {
            latestCandidates = List.of();
            candidateStrip.getChildren().clear();
            statusState = StatusState.NO_CANDIDATES;
            refreshLocalizedDynamicText();
            return;
        }

        int cappedSize = Math.min(MAX_CANDIDATES, candidates.size());
        latestCandidates = List.copyOf(candidates.subList(0, cappedSize));
        statusState = StatusState.RESULTS;
        renderCandidateChips();
        refreshLocalizedDynamicText();
    }

    private void renderCandidateChips() {
        candidateStrip.getChildren().clear();
        for (int i = 0; i < latestCandidates.size(); i++) {
            RecognitionCandidate candidate = latestCandidates.get(i);
            Button chip = new Button(candidate.kanji());
            chip.setId("handwritingCandidateChip_" + i);
            chip.getStyleClass().addAll("handwriting-candidate-chip", "japanese-text");
            chip.setMinWidth(Region.USE_PREF_SIZE);
            chip.setTooltip(new Tooltip(
                    localizationManager.get("handwriting.candidate.tooltip", candidate.kanji())));
            chip.setOnAction(event -> {
                if (onCandidateSelected != null) {
                    onCandidateSelected.accept(candidate.kanji());
                }
            });
            MotionHelper.installTactileFeedback(chip);
            candidateStrip.getChildren().add(chip);
        }
    }

    private void setRecognizing(boolean recognizing) {
        loadingIndicator.setVisible(recognizing);
        loadingIndicator.setManaged(recognizing);
    }

    private void refreshButtonStatesAndCount() {
        int strokeCount = drawingSurface.getStrokeCount();
        boolean empty = strokeCount == 0;
        undoButton.setDisable(empty);
        clearButton.setDisable(empty);
        updateStrokeCountLabel(strokeCount);
    }

    private void updateStrokeCountLabel(int strokeCount) {
        if (strokeCount == 1) {
            strokeCountLabel.setText(localizationManager.get("handwriting.strokeCountSingular"));
        } else {
            strokeCountLabel.setText(localizationManager.get("handwriting.strokeCount", strokeCount));
        }
    }

    private void refreshLocalizedDynamicText() {
        updateStrokeCountLabel(drawingSurface.getStrokeCount());
        hintLabel.getStyleClass().remove("handwriting-hint-error");
        switch (statusState) {
            case EMPTY -> hintLabel.setText(localizationManager.get("handwriting.hint.empty"));
            case RECOGNIZING -> hintLabel.setText(localizationManager.get("handwriting.status.recognizing"));
            case RESULTS -> hintLabel.setText(localizationManager.get("handwriting.candidates.heading"));
            case NO_CANDIDATES -> hintLabel.setText(localizationManager.get("handwriting.status.noCandidates"));
            case ERROR -> {
                hintLabel.setText(localizationManager.get("handwriting.status.error"));
                hintLabel.getStyleClass().add("handwriting-hint-error");
            }
        }
        if (!latestCandidates.isEmpty()) {
            renderCandidateChips();
        }
    }
}
