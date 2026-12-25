package com.senkoje.presentation.view;

import com.senkoje.application.service.DictionaryLookupService;
import com.senkoje.application.service.KanjiLookupService;
import com.senkoje.application.service.RadicalService;
import com.senkoje.application.service.RadicalService.RadicalItem;
import com.senkoje.domain.model.KangxiRadical;
import com.senkoje.domain.model.RadicalMasteryStatus;
import com.senkoje.infrastructure.tts.TtsManager;
import com.senkoje.presentation.i18n.LocalizationManager;
import com.senkoje.presentation.theme.AppIconHelper;
import com.senkoje.presentation.theme.MotionHelper;
import com.senkoje.presentation.theme.SmoothScrollHelper;
import com.senkoje.presentation.theme.ThemeManager;
import com.senkoje.presentation.theme.VectorIconHelper;
import com.senkoje.presentation.theme.VectorIconHelper.Icon;
import com.senkoje.presentation.util.BackgroundTaskExecutor;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Hộp thoại ôn tập chủ động nhanh (Radical Quick Drill) cho 214 Bộ thủ Khang Hy:
 * - Hỗ trợ 3 phạm vi: Đang học & Chưa thuộc, Bộ thủ phổ biến, hoặc Nhóm đang lọc hiện tại (mỗi phiên 10 câu).
 * - Luân phiên giữa nhận diện Ký tự -> Nghĩa/Hán-Việt và Nghĩa -> Ký tự (4 đáp án).
 * - Tự động cập nhật tiến độ học vào SQLite qua {@link RadicalService} và hiển thị màn hình tổng kết cuối phiên.
 */
public final class RadicalQuickDrillDialog {

    public static final int DEFAULT_SESSION_SIZE = 10;
    private static final Logger LOGGER = LoggerFactory.getLogger(RadicalQuickDrillDialog.class);
    private static final int OPTION_COUNT = 4;
    private static final double WINDOW_WIDTH = 620.0;
    private static final double WINDOW_HEIGHT = 600.0;
    private static final Color DARK_CANVAS_FILL = Color.web("#12101B");
    private static final Color LIGHT_CANVAS_FILL = Color.web("#FAF7FB");
    private static Stage activeDrillStage;

    /** Phạm vi tập bộ thủ dùng để tạo câu hỏi luyện tập nhanh. */
    public enum DrillScope {
        LEARNING_AND_UNLEARNED,
        COMMON_RADICALS,
        CURRENT_FILTER
    }

    /** Chiều kiểm tra gợi nhớ chủ động cho từng câu hỏi. */
    public enum QuestionDirection {
        GLYPH_TO_MEANING,
        MEANING_TO_GLYPH
    }

    /** Một câu hỏi trắc nghiệm 4 lựa chọn trong phiên ôn tập nhanh bộ thủ. */
    public record DrillQuestion(
            RadicalItem target,
            QuestionDirection direction,
            List<KangxiRadical> options,
            int correctIndex
    ) {
    }

    private RadicalQuickDrillDialog() {
    }

    /**
     * Đóng cửa sổ ôn tập nhanh bộ thủ đang mở (nếu có) khi thoát ứng dụng hoặc dọn dẹp kiểm thử.
     */
    public static void closeAll() {
        Stage current = activeDrillStage;
        activeDrillStage = null;
        if (current != null && current.isShowing()) {
            current.close();
        }
    }

    /**
     * Mở cửa sổ luyện tập nhanh bộ thủ Khang Hy (100% ngoại tuyến, hỗ trợ Dark/Light và song ngữ VI/EN).
     * Dùng chế độ không khóa toàn cục ({@link Modality#NONE}) kèm bảo vệ đơn cửa sổ để các cửa sổ
     * {@link RadicalDetailWindow} mở từ danh sách bộ thủ trả lời sai vẫn tương tác bình thường.
     */
    public static Stage show(
            Window owner,
            List<RadicalItem> currentFilteredItems,
            RadicalService radicalService,
            KanjiLookupService kanjiLookupService,
            DictionaryLookupService dictionaryLookupService,
            TtsManager ttsManager,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            Runnable onProgressChanged
    ) {
        return show(
                owner,
                currentFilteredItems,
                radicalService,
                kanjiLookupService,
                dictionaryLookupService,
                ttsManager,
                localizationManager,
                themeManager,
                backgroundTaskExecutor,
                null,
                onProgressChanged
        );
    }

    /**
     * Mở cửa sổ luyện tập nhanh bộ thủ Khang Hy kèm hàm gọi lại thêm bộ thủ vào bộ thẻ tùy chọn.
     */
    public static Stage show(
            Window owner,
            List<RadicalItem> currentFilteredItems,
            RadicalService radicalService,
            KanjiLookupService kanjiLookupService,
            DictionaryLookupService dictionaryLookupService,
            TtsManager ttsManager,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            Consumer<KangxiRadical> onAddToDeck,
            Runnable onProgressChanged
    ) {
        Objects.requireNonNull(radicalService, "radicalService must not be null");
        Objects.requireNonNull(localizationManager, "localizationManager must not be null");
        Objects.requireNonNull(themeManager, "themeManager must not be null");
        Objects.requireNonNull(backgroundTaskExecutor, "backgroundTaskExecutor must not be null");

        if (activeDrillStage != null && activeDrillStage.isShowing()) {
            if (activeDrillStage.isIconified()) {
                activeDrillStage.setIconified(false);
            }
            activeDrillStage.toFront();
            activeDrillStage.requestFocus();
            return activeDrillStage;
        }

        Stage stage = new Stage();
        stage.initModality(Modality.NONE);
        stage.setTitle(localizationManager.get("radicals.drill.windowTitle"));
        stage.setResizable(true);
        stage.setMinWidth(520.0);
        stage.setMinHeight(500.0);
        AppIconHelper.applyAppIcons(stage);

        DrillSessionContent content = buildContent(
                currentFilteredItems,
                radicalService,
                kanjiLookupService,
                dictionaryLookupService,
                ttsManager,
                localizationManager,
                themeManager,
                backgroundTaskExecutor,
                onAddToDeck,
                onProgressChanged,
                stage::close
        );

        ScrollPane scrollPane = new ScrollPane(content.root());
        scrollPane.setFitToWidth(true);
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scrollPane.getStyleClass().add("transparent-scroll-pane");
        SmoothScrollHelper.install(scrollPane);

        Scene scene = new Scene(scrollPane, WINDOW_WIDTH, WINDOW_HEIGHT);
        scene.setFill(themeManager.isDarkTheme() ? DARK_CANVAS_FILL : LIGHT_CANVAS_FILL);
        themeManager.registerScene(scene);
        stage.setScene(scene);

        ChangeListener<String> themeListener = (obs, oldTheme, newTheme) ->
                scene.setFill(themeManager.isDarkTheme() ? DARK_CANVAS_FILL : LIGHT_CANVAS_FILL);
        themeManager.themeProperty().addListener(themeListener);
        activeDrillStage = stage;
        stage.setOnHidden(event -> {
            themeManager.themeProperty().removeListener(themeListener);
            if (activeDrillStage == stage) {
                activeDrillStage = null;
            }
            if (onProgressChanged != null) {
                onProgressChanged.run();
            }
        });

        stage.show();
        return stage;
    }

    /**
     * Xây dựng nội dung tương tác của phiên luyện tập nhanh bộ thủ (tách khỏi Stage để dễ kiểm thử UI).
     */
    public static DrillSessionContent buildContent(
            List<RadicalItem> currentFilteredItems,
            RadicalService radicalService,
            KanjiLookupService kanjiLookupService,
            DictionaryLookupService dictionaryLookupService,
            TtsManager ttsManager,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            Runnable onProgressChanged,
            Runnable onCloseRequested
    ) {
        return buildContent(
                currentFilteredItems,
                radicalService,
                kanjiLookupService,
                dictionaryLookupService,
                ttsManager,
                localizationManager,
                themeManager,
                backgroundTaskExecutor,
                null,
                onProgressChanged,
                onCloseRequested
        );
    }

    /**
     * Xây dựng nội dung tương tác của phiên luyện tập nhanh bộ thủ kèm hàm thêm vào bộ thẻ tùy chọn.
     */
    public static DrillSessionContent buildContent(
            List<RadicalItem> currentFilteredItems,
            RadicalService radicalService,
            KanjiLookupService kanjiLookupService,
            DictionaryLookupService dictionaryLookupService,
            TtsManager ttsManager,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            Consumer<KangxiRadical> onAddToDeck,
            Runnable onProgressChanged,
            Runnable onCloseRequested
    ) {
        return new DrillSessionContent(
                currentFilteredItems,
                radicalService,
                kanjiLookupService,
                dictionaryLookupService,
                ttsManager,
                localizationManager,
                themeManager,
                backgroundTaskExecutor,
                onAddToDeck,
                onProgressChanged,
                onCloseRequested
        );
    }

    /**
     * Ưu tiên xếp các bộ thủ đang ở trạng thái {@link RadicalMasteryStatus#LEARNING} lên trước
     * các bộ thủ {@link RadicalMasteryStatus#UNLEARNED} và các trạng thái khác, trộn ngẫu nhiên riêng từng nhóm.
     *
     * @param items danh sách bộ thủ ứng viên
     * @param random bộ sinh số ngẫu nhiên
     * @return danh sách mới với toàn bộ bộ thủ Đang học nằm trước các bộ thủ Chưa thuộc
     */
    public static List<RadicalItem> prioritizeLearningFirst(List<RadicalItem> items, Random random) {
        if (items == null || items.isEmpty()) {
            return List.of();
        }
        List<RadicalItem> learning = new ArrayList<>();
        List<RadicalItem> unlearned = new ArrayList<>();
        List<RadicalItem> others = new ArrayList<>();
        for (RadicalItem item : items) {
            if (item == null) {
                continue;
            }
            if (item.status() == RadicalMasteryStatus.LEARNING) {
                learning.add(item);
            } else if (item.status() == RadicalMasteryStatus.UNLEARNED) {
                unlearned.add(item);
            } else {
                others.add(item);
            }
        }
        Collections.shuffle(learning, random);
        Collections.shuffle(unlearned, random);
        Collections.shuffle(others, random);

        List<RadicalItem> prioritized = new ArrayList<>(learning.size() + unlearned.size() + others.size());
        prioritized.addAll(learning);
        prioritized.addAll(unlearned);
        prioritized.addAll(others);
        return List.copyOf(prioritized);
    }

    /**
     * Tạo danh sách câu hỏi luyện tập nhanh (luân phiên Ký tự -> Nghĩa và Nghĩa -> Ký tự)
     * với 4 phương án phân biệt hoàn toàn, ưu tiên các bộ thủ Đang học ({@code LEARNING}) lên đầu phiên.
     */
    public static List<DrillQuestion> generateQuestions(
            List<RadicalItem> candidatePool,
            List<RadicalItem> allRadicals,
            int sessionSize,
            Random random
    ) {
        List<RadicalItem> pool = (candidatePool == null || candidatePool.isEmpty())
                ? (allRadicals == null ? List.of() : allRadicals)
                : candidatePool;
        if (pool.isEmpty() || sessionSize <= 0) {
            return List.of();
        }
        List<RadicalItem> universe = (allRadicals == null || allRadicals.isEmpty()) ? pool : allRadicals;
        List<RadicalItem> orderedPool = prioritizeLearningFirst(pool, random);

        int count = Math.min(sessionSize, orderedPool.size());
        List<DrillQuestion> questions = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            RadicalItem target = orderedPool.get(i);
            QuestionDirection direction = (i % 2 == 0)
                    ? QuestionDirection.GLYPH_TO_MEANING
                    : QuestionDirection.MEANING_TO_GLYPH;
            List<KangxiRadical> options = buildDistinctOptions(target.radical(), universe, random);
            int correctIndex = 0;
            for (int idx = 0; idx < options.size(); idx++) {
                if (options.get(idx).number() == target.radical().number()) {
                    correctIndex = idx;
                    break;
                }
            }
            questions.add(new DrillQuestion(target, direction, List.copyOf(options), correctIndex));
        }
        return List.copyOf(questions);
    }

    /**
     * Tính trạng thái nắm vững mới sau khi người học trả lời một câu hỏi ôn tập nhanh.
     * - Trả lời đúng: UNLEARNED -> LEARNING, LEARNING -> MASTERED, MASTERED giữ nguyên MASTERED.
     * - Trả lời sai: luôn đánh dấu LEARNING để ưu tiên ôn lại.
     */
    public static RadicalMasteryStatus computeNextMasteryStatus(
            RadicalMasteryStatus currentStatus,
            boolean answeredCorrectly
    ) {
        RadicalMasteryStatus safeCurrent = currentStatus == null ? RadicalMasteryStatus.UNLEARNED : currentStatus;
        if (!answeredCorrectly) {
            return RadicalMasteryStatus.LEARNING;
        }
        return switch (safeCurrent) {
            case UNLEARNED -> RadicalMasteryStatus.LEARNING;
            case LEARNING, MASTERED -> RadicalMasteryStatus.MASTERED;
        };
    }

    private static List<KangxiRadical> buildDistinctOptions(
            KangxiRadical correct,
            List<RadicalItem> universe,
            Random random
    ) {
        List<KangxiRadical> distractors = new ArrayList<>(universe.size());
        for (RadicalItem item : universe) {
            KangxiRadical r = item.radical();
            if (r.number() != correct.number()
                    && !r.symbol().equals(correct.symbol())
                    && !r.meaningEn().equalsIgnoreCase(correct.meaningEn())) {
                distractors.add(r);
            }
        }
        Collections.shuffle(distractors, random);

        List<KangxiRadical> options = new ArrayList<>(OPTION_COUNT);
        options.add(correct);
        Set<String> usedMeanings = new LinkedHashSet<>();
        usedMeanings.add(correct.meaningEn().toLowerCase(Locale.ROOT));
        for (KangxiRadical candidate : distractors) {
            if (options.size() >= OPTION_COUNT) {
                break;
            }
            if (usedMeanings.add(candidate.meaningEn().toLowerCase(Locale.ROOT))) {
                options.add(candidate);
            }
        }
        Collections.shuffle(options, random);
        return options;
    }

    /**
     * Khối giao diện và trạng thái tương tác của một phiên Radical Quick Drill (hỗ trợ kiểm thử tự động).
     */
    public static final class DrillSessionContent {

        private final List<RadicalItem> currentFilteredItems;
        private final RadicalService radicalService;
        private final KanjiLookupService kanjiLookupService;
        private final DictionaryLookupService dictionaryLookupService;
        private final TtsManager ttsManager;
        private final LocalizationManager localizationManager;
        private final ThemeManager themeManager;
        private final BackgroundTaskExecutor backgroundTaskExecutor;
        private final Consumer<KangxiRadical> onAddToDeck;
        private final Runnable onProgressChanged;
        private final Runnable onCloseRequested;
        private final AtomicLong sessionSequence = new AtomicLong(0L);

        private final VBox root;
        private final Button scopeUnlearnedBtn;
        private final Button scopeCommonBtn;
        private final Button scopeFilteredBtn;
        private final Label progressLabel;
        private final Label scoreLabel;
        private final ProgressBar progressBar;

        private final VBox questionCard;
        private final Label directionBadge;
        private final Label promptMainLabel;
        private final Label promptSubLabel;
        private final GridPane optionsGrid;
        private final List<Button> optionButtons = new ArrayList<>(OPTION_COUNT);
        private final VBox feedbackBox;
        private final Label feedbackTitleLabel;
        private final Label feedbackDetailLabel;
        private final Button nextQuestionButton;

        private final VBox summaryCard;
        private final Label summaryScoreLabel;
        private final Label summaryAccuracyLabel;
        private final Label summaryMissedHeadingLabel;
        private final FlowPane summaryMissedPane;
        private final Button drillAgainButton;
        private final Button closeButton;

        private DrillScope activeScope = DrillScope.LEARNING_AND_UNLEARNED;
        private List<DrillQuestion> questions = List.of();
        private int currentIndex;
        private int correctCount;
        private boolean answeredCurrent;
        private final Map<Integer, KangxiRadical> missedByNumber = new LinkedHashMap<>();

        private DrillSessionContent(
                List<RadicalItem> currentFilteredItems,
                RadicalService radicalService,
                KanjiLookupService kanjiLookupService,
                DictionaryLookupService dictionaryLookupService,
                TtsManager ttsManager,
                LocalizationManager localizationManager,
                ThemeManager themeManager,
                BackgroundTaskExecutor backgroundTaskExecutor,
                Consumer<KangxiRadical> onAddToDeck,
                Runnable onProgressChanged,
                Runnable onCloseRequested
        ) {
            this.currentFilteredItems = currentFilteredItems == null ? List.of() : List.copyOf(currentFilteredItems);
            this.radicalService = radicalService;
            this.kanjiLookupService = kanjiLookupService;
            this.dictionaryLookupService = dictionaryLookupService;
            this.ttsManager = ttsManager;
            this.localizationManager = localizationManager;
            this.themeManager = themeManager;
            this.backgroundTaskExecutor = backgroundTaskExecutor;
            this.onAddToDeck = onAddToDeck;
            this.onProgressChanged = onProgressChanged;
            this.onCloseRequested = onCloseRequested;

            root = new VBox(12);
            root.setId("radicalQuickDrillRoot");
            root.setPadding(new Insets(16, 18, 18, 18));
            root.getStyleClass().add("screen-container");

            Label titleLabel = new Label(localizationManager.get("radicals.drill.title"));
            titleLabel.getStyleClass().add("screen-title");
            Label subtitleLabel = new Label(localizationManager.get("radicals.drill.subtitle"));
            subtitleLabel.getStyleClass().add("screen-subtitle");
            subtitleLabel.setWrapText(true);

            // Thanh chọn phạm vi ôn tập
            scopeUnlearnedBtn = new Button(localizationManager.get("radicals.drill.scope.unlearned"));
            scopeUnlearnedBtn.setId("drillScopeUnlearnedBtn");
            scopeUnlearnedBtn.getStyleClass().add("radical-status-pill");
            scopeUnlearnedBtn.setOnAction(ev -> startSession(DrillScope.LEARNING_AND_UNLEARNED));

            scopeCommonBtn = new Button(localizationManager.get("radicals.drill.scope.common"));
            scopeCommonBtn.setId("drillScopeCommonBtn");
            scopeCommonBtn.getStyleClass().add("radical-status-pill");
            scopeCommonBtn.setOnAction(ev -> startSession(DrillScope.COMMON_RADICALS));

            scopeFilteredBtn = new Button(localizationManager.get("radicals.drill.scope.filtered"));
            scopeFilteredBtn.setId("drillScopeFilteredBtn");
            scopeFilteredBtn.getStyleClass().add("radical-status-pill");
            scopeFilteredBtn.setDisable(this.currentFilteredItems.isEmpty());
            scopeFilteredBtn.setOnAction(ev -> startSession(DrillScope.CURRENT_FILTER));

            MotionHelper.installTactileFeedback(scopeUnlearnedBtn);
            MotionHelper.installTactileFeedback(scopeCommonBtn);
            MotionHelper.installTactileFeedback(scopeFilteredBtn);

            HBox scopeRow = new HBox(8, scopeUnlearnedBtn, scopeCommonBtn, scopeFilteredBtn);
            scopeRow.setAlignment(Pos.CENTER_LEFT);

            // Thanh tiến độ phiên ôn tập
            progressLabel = new Label();
            progressLabel.setId("drillProgressLabel");
            progressLabel.getStyleClass().add("radical-sidebar-progress-text");
            Region progressSpacer = new Region();
            HBox.setHgrow(progressSpacer, Priority.ALWAYS);
            scoreLabel = new Label();
            scoreLabel.setId("drillScoreLabel");
            scoreLabel.getStyleClass().add("radical-stroke-badge");
            HBox progressHeader = new HBox(8, progressLabel, progressSpacer, scoreLabel);
            progressHeader.setAlignment(Pos.CENTER_LEFT);

            progressBar = new ProgressBar(0.0);
            progressBar.setMaxWidth(Double.MAX_VALUE);
            progressBar.getStyleClass().add("radical-pink-progress");

            // Thẻ câu hỏi hiện tại
            directionBadge = new Label();
            directionBadge.getStyleClass().add("radical-stroke-badge");

            promptMainLabel = new Label();
            promptMainLabel.setId("drillPromptMainLabel");
            promptMainLabel.setWrapText(true);
            promptMainLabel.setAlignment(Pos.CENTER);

            promptSubLabel = new Label();
            promptSubLabel.getStyleClass().add("screen-subtitle");
            promptSubLabel.setWrapText(true);
            promptSubLabel.setAlignment(Pos.CENTER);

            VBox promptBox = new VBox(8, directionBadge, promptMainLabel, promptSubLabel);
            promptBox.setAlignment(Pos.CENTER);
            promptBox.setPadding(new Insets(10, 12, 10, 12));

            optionsGrid = new GridPane();
            optionsGrid.setId("drillOptionsGrid");
            optionsGrid.setHgap(10);
            optionsGrid.setVgap(10);
            ColumnConstraints leftOptionCol = new ColumnConstraints();
            leftOptionCol.setPercentWidth(50.0);
            leftOptionCol.setHgrow(Priority.ALWAYS);
            ColumnConstraints rightOptionCol = new ColumnConstraints();
            rightOptionCol.setPercentWidth(50.0);
            rightOptionCol.setHgrow(Priority.ALWAYS);
            optionsGrid.getColumnConstraints().addAll(leftOptionCol, rightOptionCol);
            for (int i = 0; i < OPTION_COUNT; i++) {
                final int optionIdx = i;
                Button btn = new Button();
                btn.setId("drillOptionBtn_" + i);
                btn.getStyleClass().add("radical-drill-option-btn");
                btn.setMaxWidth(Double.MAX_VALUE);
                btn.setMinHeight(58.0);
                btn.setWrapText(true);
                GridPane.setHgrow(btn, Priority.ALWAYS);
                btn.setOnAction(ev -> selectOption(optionIdx));
                MotionHelper.installTactileFeedback(btn);
                optionButtons.add(btn);
                optionsGrid.add(btn, i % 2, i / 2);
            }

            feedbackTitleLabel = new Label();
            feedbackTitleLabel.getStyleClass().add("study-detail-heading");
            feedbackDetailLabel = new Label();
            feedbackDetailLabel.getStyleClass().add("radical-mnemonic-body");
            feedbackDetailLabel.setWrapText(true);
            feedbackDetailLabel.setMinHeight(Region.USE_PREF_SIZE);

            nextQuestionButton = new Button();
            nextQuestionButton.setId("drillNextButton");
            nextQuestionButton.getStyleClass().add("primary-button");
            nextQuestionButton.setOnAction(ev -> advanceQuestion());
            MotionHelper.installTactileFeedback(nextQuestionButton);

            HBox feedbackFooter = new HBox(nextQuestionButton);
            feedbackFooter.setAlignment(Pos.CENTER_RIGHT);

            feedbackBox = new VBox(8, feedbackTitleLabel, feedbackDetailLabel, feedbackFooter);
            feedbackBox.setId("drillFeedbackBox");
            feedbackBox.getStyleClass().add("radical-drill-feedback-box");
            feedbackBox.setVisible(false);
            feedbackBox.setManaged(false);

            questionCard = new VBox(14, promptBox, optionsGrid, feedbackBox);
            questionCard.setId("drillQuestionCard");
            questionCard.getStyleClass().addAll("card-panel", "radical-compact-info-card");

            // Thẻ tổng kết cuối phiên
            Label summaryTitle = new Label(localizationManager.get("radicals.drill.summaryTitle"));
            summaryTitle.getStyleClass().add("screen-title");
            summaryScoreLabel = new Label();
            summaryScoreLabel.setId("drillSummaryScoreLabel");
            summaryScoreLabel.getStyleClass().add("radical-big-stat-number");
            summaryAccuracyLabel = new Label();
            summaryAccuracyLabel.setId("drillSummaryAccuracyLabel");
            summaryAccuracyLabel.getStyleClass().add("radical-stroke-badge");

            HBox summaryMetrics = new HBox(12, summaryScoreLabel, summaryAccuracyLabel);
            summaryMetrics.setAlignment(Pos.CENTER_LEFT);

            summaryMissedHeadingLabel = new Label(localizationManager.get("radicals.drill.missedHeading"));
            summaryMissedHeadingLabel.getStyleClass().add("study-detail-heading");
            summaryMissedPane = new FlowPane(8, 8);
            summaryMissedPane.setId("drillSummaryMissedPane");

            drillAgainButton = new Button(localizationManager.get("radicals.drill.again"));
            drillAgainButton.setId("drillAgainButton");
            drillAgainButton.getStyleClass().add("primary-button");
            drillAgainButton.setGraphic(VectorIconHelper.createIcon(Icon.REFRESH, 13.0, "vector-icon-white"));
            drillAgainButton.setOnAction(ev -> startSession(activeScope));
            MotionHelper.installTactileFeedback(drillAgainButton);

            closeButton = new Button(localizationManager.get("common.close"));
            closeButton.setId("drillCloseButton");
            closeButton.getStyleClass().add("secondary-button");
            closeButton.setOnAction(ev -> {
                if (onCloseRequested != null) {
                    onCloseRequested.run();
                }
            });
            MotionHelper.installTactileFeedback(closeButton);

            HBox summaryActions = new HBox(10, drillAgainButton, closeButton);
            summaryActions.setAlignment(Pos.CENTER_RIGHT);

            summaryCard = new VBox(12, summaryTitle, summaryMetrics, summaryMissedHeadingLabel,
                    summaryMissedPane, summaryActions);
            summaryCard.setId("drillSummaryCard");
            summaryCard.getStyleClass().addAll("card-panel", "radical-compact-info-card");
            summaryCard.setVisible(false);
            summaryCard.setManaged(false);

            root.getChildren().addAll(
                    new VBox(2, titleLabel, subtitleLabel),
                    scopeRow,
                    new VBox(5, progressHeader, progressBar),
                    questionCard,
                    summaryCard
            );

            startSession(DrillScope.LEARNING_AND_UNLEARNED);
        }

        public VBox root() {
            return root;
        }

        public List<DrillQuestion> getQuestions() {
            return questions;
        }

        public int getCurrentIndex() {
            return currentIndex;
        }

        public int getCorrectCount() {
            return correctCount;
        }

        public List<Button> getOptionButtons() {
            return List.copyOf(optionButtons);
        }

        public GridPane getOptionsGrid() {
            return optionsGrid;
        }

        public Button getNextQuestionButton() {
            return nextQuestionButton;
        }

        public VBox getSummaryCard() {
            return summaryCard;
        }

        public boolean isSessionFinished() {
            return summaryCard.isVisible();
        }

        /**
         * Khởi tạo bất đồng bộ một phiên ôn tập 10 câu hỏi mới trên luồng nền (không chặn luồng JavaFX)
         * với bộ đếm thế hệ để chống tranh chấp khi người dùng bấm đổi phạm vi liên tục.
         */
        public void startSession(DrillScope scope) {
            DrillScope targetScope = scope == null ? DrillScope.LEARNING_AND_UNLEARNED : scope;
            this.activeScope = targetScope;
            updateScopeButtonStyles();
            setScopeButtonsDisabled(true);

            long seq = sessionSequence.incrementAndGet();
            backgroundTaskExecutor.runAsync(
                    () -> {
                        List<RadicalItem> allItems = radicalService.listAllRadicals();
                        List<RadicalItem> candidatePool = switch (targetScope) {
                            case LEARNING_AND_UNLEARNED -> allItems.stream()
                                    .filter(item -> item.status() != RadicalMasteryStatus.MASTERED)
                                    .toList();
                            case COMMON_RADICALS -> allItems.stream()
                                    .filter(item -> item.radical().common())
                                    .toList();
                            case CURRENT_FILTER -> currentFilteredItems;
                        };
                        if (candidatePool.isEmpty()) {
                            candidatePool = allItems;
                        }
                        return generateQuestions(
                                candidatePool, allItems, DEFAULT_SESSION_SIZE, ThreadLocalRandom.current());
                    },
                    generated -> {
                        if (seq != sessionSequence.get()) {
                            return;
                        }
                        setScopeButtonsDisabled(false);
                        applyQuestions(generated);
                    },
                    error -> {
                        if (seq != sessionSequence.get()) {
                            return;
                        }
                        setScopeButtonsDisabled(false);
                        LOGGER.warn("Failed to load radical quick drill session for scope {}", targetScope, error);
                    }
            );
        }

        /**
         * Nạp danh sách câu hỏi xác định trước đồng bộ (thuận tiện cho kiểm thử tất định)
         * và hủy mọi tác vụ tải phiên nền đang chờ để tránh ghi đè.
         */
        public void startWithQuestions(List<DrillQuestion> presetQuestions) {
            sessionSequence.incrementAndGet();
            setScopeButtonsDisabled(false);
            applyQuestions(presetQuestions);
        }

        private void applyQuestions(List<DrillQuestion> nextQuestions) {
            this.questions = nextQuestions == null ? List.of() : List.copyOf(nextQuestions);
            this.currentIndex = 0;
            this.correctCount = 0;
            this.answeredCurrent = false;
            this.missedByNumber.clear();

            summaryCard.setVisible(false);
            summaryCard.setManaged(false);
            questionCard.setVisible(!questions.isEmpty());
            questionCard.setManaged(!questions.isEmpty());

            if (!questions.isEmpty()) {
                renderCurrentQuestion();
            }
        }

        private void setScopeButtonsDisabled(boolean loading) {
            scopeUnlearnedBtn.setDisable(loading);
            scopeCommonBtn.setDisable(loading);
            scopeFilteredBtn.setDisable(loading || currentFilteredItems.isEmpty());
        }

        /**
         * Xử lý người học chọn một trong 4 phương án trả lời và cập nhật tiến độ vào SQLite.
         */
        public void selectOption(int optionIndex) {
            if (answeredCurrent || currentIndex >= questions.size()
                    || optionIndex < 0 || optionIndex >= optionButtons.size()) {
                return;
            }
            answeredCurrent = true;
            DrillQuestion q = questions.get(currentIndex);
            boolean correct = optionIndex == q.correctIndex();
            if (correct) {
                correctCount++;
            } else {
                missedByNumber.put(q.target().radical().number(), q.target().radical());
            }

            // Tô màu đáp án đúng/sai và khóa 4 nút phương án
            for (int i = 0; i < optionButtons.size(); i++) {
                Button btn = optionButtons.get(i);
                btn.setDisable(true);
                btn.getStyleClass().removeAll("radical-drill-option-correct", "radical-drill-option-wrong");
                if (i == q.correctIndex()) {
                    btn.getStyleClass().add("radical-drill-option-correct");
                } else if (i == optionIndex) {
                    btn.getStyleClass().add("radical-drill-option-wrong");
                }
            }

            // Cập nhật tiến độ nắm vững trong SQLite theo kết quả trả lời
            KangxiRadical target = q.target().radical();
            RadicalMasteryStatus nextStatus = computeNextMasteryStatus(q.target().status(), correct);
            backgroundTaskExecutor.runAsync(
                    () -> {
                        radicalService.setStatus(target.number(), nextStatus);
                        radicalService.recordViewed(target.number());
                        return null;
                    },
                    ignored -> {
                        if (onProgressChanged != null) {
                            onProgressChanged.run();
                        }
                    },
                    error -> LOGGER.warn("Failed to update radical #{} progress during quick drill",
                            target.number(), error)
            );

            boolean viLocale = isVietnameseLocale();
            feedbackTitleLabel.setText(localizationManager.get(
                    correct ? "radicals.drill.feedback.correct" : "radicals.drill.feedback.wrong"));
            String meaning = viLocale
                    ? target.sinoVietnamese() + " - " + target.meaningVi()
                    : target.meaningEn() + " (" + target.sinoVietnamese() + ")";
            String mnemonic = viLocale ? target.mnemonicVi() : target.mnemonicEn();
            feedbackDetailLabel.setText(target.symbol() + "  #" + target.number() + "  " + meaning
                    + (mnemonic == null || mnemonic.isBlank() ? "" : "\n" + mnemonic));

            boolean isLast = currentIndex + 1 >= questions.size();
            nextQuestionButton.setText(localizationManager.get(
                    isLast ? "radicals.drill.viewSummary" : "radicals.drill.nextQuestion"));

            feedbackBox.setVisible(true);
            feedbackBox.setManaged(true);
            updateProgressHeader();
        }

        /**
         * Chuyển sang câu hỏi tiếp theo hoặc mở màn hình tổng kết nếu đã hoàn thành toàn bộ phiên.
         */
        public void advanceQuestion() {
            if (!answeredCurrent) {
                return;
            }
            if (currentIndex + 1 >= questions.size()) {
                showSummary();
                return;
            }
            currentIndex++;
            answeredCurrent = false;
            renderCurrentQuestion();
        }

        private void renderCurrentQuestion() {
            DrillQuestion q = questions.get(currentIndex);
            KangxiRadical target = q.target().radical();
            boolean viLocale = isVietnameseLocale();

            updateProgressHeader();
            feedbackBox.setVisible(false);
            feedbackBox.setManaged(false);

            promptMainLabel.getStyleClass().removeAll(
                    "radical-drill-prompt-glyph", "radical-drill-prompt-meaning", "japanese-text");
            if (q.direction() == QuestionDirection.GLYPH_TO_MEANING) {
                directionBadge.setText(localizationManager.get("radicals.drill.mode.glyphToMeaning"));
                promptMainLabel.setText(target.symbol());
                promptMainLabel.getStyleClass().addAll("radical-drill-prompt-glyph", "japanese-text");
                String variantHint = target.variants().isEmpty()
                        ? ""
                        : "  |  " + String.join(" ", target.variants());
                promptSubLabel.setText(localizationManager.get(
                        "radicals.strokes.short", target.strokeCount()) + variantHint);
            } else {
                directionBadge.setText(localizationManager.get("radicals.drill.mode.meaningToGlyph"));
                String meaningPrompt = viLocale
                        ? target.sinoVietnamese() + " - " + target.meaningVi()
                        : target.meaningEn();
                promptMainLabel.setText(meaningPrompt);
                promptMainLabel.getStyleClass().add("radical-drill-prompt-meaning");
                promptSubLabel.setText(localizationManager.get("radicals.strokes.short", target.strokeCount())
                        + "  |  " + target.formattedJapaneseReading());
            }

            for (int i = 0; i < optionButtons.size(); i++) {
                Button btn = optionButtons.get(i);
                btn.getStyleClass().removeAll(
                        "radical-drill-option-correct",
                        "radical-drill-option-wrong",
                        "radical-drill-option-glyph",
                        "japanese-text");
                if (i < q.options().size()) {
                    KangxiRadical opt = q.options().get(i);
                    btn.setVisible(true);
                    btn.setManaged(true);
                    btn.setDisable(false);
                    if (q.direction() == QuestionDirection.GLYPH_TO_MEANING) {
                        btn.setText(viLocale
                                ? opt.sinoVietnamese() + " - " + opt.meaningVi()
                                : opt.meaningEn() + " (" + opt.sinoVietnamese() + ")");
                    } else {
                        btn.setText(opt.symbol());
                        btn.getStyleClass().addAll("radical-drill-option-glyph", "japanese-text");
                    }
                } else {
                    btn.setVisible(false);
                    btn.setManaged(false);
                }
            }
            MotionHelper.animateContentSwap(questionCard);
        }

        private void showSummary() {
            questionCard.setVisible(false);
            questionCard.setManaged(false);
            summaryCard.setVisible(true);
            summaryCard.setManaged(true);

            int total = questions.size();
            int accuracy = total == 0 ? 0 : (int) Math.round((correctCount * 100.0) / total);
            summaryScoreLabel.setText(correctCount + " / " + total);
            summaryAccuracyLabel.setText(localizationManager.get("radicals.drill.accuracy", accuracy));
            progressBar.setProgress(1.0);
            progressLabel.setText(localizationManager.get("radicals.drill.completed"));
            scoreLabel.setText(correctCount + " / " + total);

            summaryMissedPane.getChildren().clear();
            if (missedByNumber.isEmpty()) {
                summaryMissedHeadingLabel.setText(localizationManager.get("radicals.drill.perfectScore"));
            } else {
                summaryMissedHeadingLabel.setText(localizationManager.get("radicals.drill.missedHeading"));
                boolean viLocale = isVietnameseLocale();
                for (KangxiRadical missed : missedByNumber.values()) {
                    String displayName = viLocale ? missed.sinoVietnamese() : missed.meaningEn();
                    String label = missed.symbol() + " " + displayName;
                    Button chip = new Button(label);
                    chip.getStyleClass().addAll("kanji-radical-link-chip", "japanese-text");
                    chip.setTooltip(new Tooltip(localizationManager.get(
                            "kanji.radicalChip.clickTooltip", missed.number(), displayName)));
                    if (kanjiLookupService != null) {
                        chip.setOnAction(ev -> backgroundTaskExecutor.runAsync(
                                () -> radicalService.findByNumber(missed.number()).orElse(null),
                                item -> {
                                    if (item != null) {
                                        Window owner = root.getScene() == null ? null : root.getScene().getWindow();
                                        RadicalDetailWindow.show(
                                                owner, item, radicalService, kanjiLookupService,
                                                dictionaryLookupService, ttsManager, localizationManager,
                                                themeManager, backgroundTaskExecutor, onAddToDeck, onProgressChanged);
                                    }
                                },
                                error -> LOGGER.warn("Failed to load missed radical #{} from drill summary",
                                        missed.number(), error)
                        ));
                    }
                    summaryMissedPane.getChildren().add(chip);
                }
            }
            MotionHelper.animateContentSwap(summaryCard);
        }

        private void updateProgressHeader() {
            int total = questions.size();
            int displayIndex = Math.min(currentIndex + 1, total);
            progressLabel.setText(localizationManager.get("radicals.drill.questionProgress", displayIndex, total));
            scoreLabel.setText(localizationManager.get("radicals.drill.score", correctCount, total));
            double ratio = total == 0 ? 0.0 : (double) (answeredCurrent ? currentIndex + 1 : currentIndex) / total;
            progressBar.setProgress(ratio);
        }

        private void updateScopeButtonStyles() {
            scopeUnlearnedBtn.getStyleClass().remove("radical-status-pill-active");
            scopeCommonBtn.getStyleClass().remove("radical-status-pill-active");
            scopeFilteredBtn.getStyleClass().remove("radical-status-pill-active");
            switch (activeScope) {
                case LEARNING_AND_UNLEARNED -> scopeUnlearnedBtn.getStyleClass().add("radical-status-pill-active");
                case COMMON_RADICALS -> scopeCommonBtn.getStyleClass().add("radical-status-pill-active");
                case CURRENT_FILTER -> scopeFilteredBtn.getStyleClass().add("radical-status-pill-active");
            }
        }

        private boolean isVietnameseLocale() {
            Locale locale = localizationManager.getLocale();
            return locale == null || "vi".equalsIgnoreCase(locale.getLanguage());
        }
    }
}
