package com.senkoje.presentation.view;

import com.senkoje.application.service.CardService;
import com.senkoje.application.service.DeckService;
import com.senkoje.application.service.DictionaryLookupService;
import com.senkoje.application.service.KanjiLookupService;
import com.senkoje.application.service.RadicalService;
import com.senkoje.application.service.RadicalService.RadicalItem;
import com.senkoje.domain.model.CardExample;
import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.DefinitionLanguage;
import com.senkoje.domain.model.KangxiRadical;
import com.senkoje.domain.model.KanjiInfo;
import com.senkoje.domain.model.RadicalFormula;
import com.senkoje.domain.model.RadicalMasteryStatus;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.infrastructure.tts.TtsManager;
import com.senkoje.presentation.component.KanjiRadicalLinkChipHelper;
import com.senkoje.presentation.component.KanjiStrokeOrderView;
import com.senkoje.presentation.component.RadicalPositionBadgeHelper;
import com.senkoje.presentation.controller.CardEditorDialog;
import com.senkoje.presentation.controller.DeckEditorDialog;
import com.senkoje.presentation.i18n.LocalizationManager;
import com.senkoje.presentation.theme.AppIconHelper;
import com.senkoje.presentation.theme.MotionHelper;
import com.senkoje.presentation.theme.SakuraHoverEffectHelper;
import com.senkoje.presentation.theme.SelectableTextHelper;
import com.senkoje.presentation.theme.SmoothScrollHelper;
import com.senkoje.presentation.theme.ThemeManager;
import com.senkoje.presentation.theme.VectorIconHelper;
import com.senkoje.presentation.theme.VectorIconHelper.Icon;
import com.senkoje.presentation.util.BackgroundTaskExecutor;
import com.senkoje.presentation.util.DialogHelper;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Cửa sổ nổi độc lập (non-modal multi-window) hiển thị chi tiết và bảng tập viết tay cho một Bộ thủ Khang Hy.
 * Hỗ trợ mở song song nhiều bộ thủ cùng lúc giống KanjiDetailDialog, đồng bộ trực tiếp Dark/Light Mode
 * và cập nhật trạng thái Đã học / Chưa học hai chiều với màn hình chính 214 Bộ thủ.
 */
public final class RadicalDetailWindow {

    public static final double WINDOW_PREF_WIDTH = 720.0;
    public static final double WINDOW_PREF_HEIGHT = 690.0;
    public static final double WINDOW_MIN_WIDTH = 560.0;
    public static final double WINDOW_MIN_HEIGHT = 500.0;

    private static final Logger LOGGER = LoggerFactory.getLogger(RadicalDetailWindow.class);
    private static final double CASCADE_OFFSET_PX = 28.0;
    private static final Color DARK_CANVAS_FILL = Color.web("#12101B");
    private static final Color LIGHT_CANVAS_FILL = Color.web("#FAF7FB");
    private static final Map<Integer, RadicalWindowHandle> OPEN_WINDOWS = new LinkedHashMap<>();

    private RadicalDetailWindow() {
    }

    /**
     * Mở cửa sổ nổi độc lập cho một bộ thủ. Nếu bộ thủ đã có cửa sổ đang mở, tự động đưa lên phía trước.
     */
    public static RadicalWindowHandle show(
            Window anchorOwner,
            RadicalItem item,
            RadicalService radicalService,
            KanjiLookupService kanjiLookupService,
            DictionaryLookupService dictionaryLookupService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            Consumer<KangxiRadical> onAddToDeck,
            Runnable onProgressChanged
    ) {
        return show(
                anchorOwner,
                item,
                radicalService,
                kanjiLookupService,
                dictionaryLookupService,
                null,
                localizationManager,
                themeManager,
                backgroundTaskExecutor,
                onAddToDeck,
                onProgressChanged
        );
    }

    /**
     * Mở cửa sổ nổi độc lập cho một bộ thủ kèm hỗ trợ phát âm TTS tiếng Nhật ngoại tuyến.
     * Nếu bộ thủ đã có cửa sổ đang mở, tự động đưa lên phía trước.
     */
    public static RadicalWindowHandle show(
            Window anchorOwner,
            RadicalItem item,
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
        Objects.requireNonNull(item, "item must not be null");
        Objects.requireNonNull(radicalService, "radicalService must not be null");
        Objects.requireNonNull(kanjiLookupService, "kanjiLookupService must not be null");
        Objects.requireNonNull(localizationManager, "localizationManager must not be null");
        Objects.requireNonNull(themeManager, "themeManager must not be null");
        Objects.requireNonNull(backgroundTaskExecutor, "backgroundTaskExecutor must not be null");

        int radicalNumber = item.radical().number();
        RadicalWindowHandle existing = OPEN_WINDOWS.get(radicalNumber);
        if (existing != null && existing.stage().isShowing()) {
            bringToFront(existing.stage());
            return existing;
        }
        OPEN_WINDOWS.remove(radicalNumber);

        int cascadeIndex = OPEN_WINDOWS.size();
        Window anchorWindow = findLastOpenWindow(anchorOwner);

        RadicalWindowHandle handle = createWindow(
                item,
                radicalService,
                kanjiLookupService,
                dictionaryLookupService,
                ttsManager,
                localizationManager,
                themeManager,
                backgroundTaskExecutor,
                onAddToDeck,
                onProgressChanged
        );
        OPEN_WINDOWS.put(radicalNumber, handle);
        if (cascadeIndex > 0) {
            applyCascadePosition(handle.stage(), anchorWindow, cascadeIndex);
        }
        handle.stage().show();
        return handle;
    }

    /**
     * Trả về số lượng cửa sổ chi tiết bộ thủ đang mở đồng thời.
     */
    public static int getOpenWindowCount() {
        return OPEN_WINDOWS.size();
    }

    /**
     * Tra cứu cửa sổ bộ thủ đang mở theo số thứ tự bộ thủ (1..214).
     */
    public static Optional<RadicalWindowHandle> getOpenWindow(int radicalNumber) {
        return Optional.ofNullable(OPEN_WINDOWS.get(radicalNumber));
    }

    /**
     * Đồng bộ lại nút Đã học của cửa sổ đang mở nếu trạng thái thay đổi từ màn hình chính.
     */
    public static void syncMasteryStatus(int radicalNumber, RadicalMasteryStatus status) {
        RadicalWindowHandle handle = OPEN_WINDOWS.get(radicalNumber);
        if (handle != null && status != null) {
            handle.updateStatus(status);
        }
    }

    /**
     * Đóng sạch toàn bộ cửa sổ bộ thủ đang mở khi thoát ứng dụng hoặc dọn dẹp kiểm thử.
     */
    public static void closeAllOpenWindows() {
        List<RadicalWindowHandle> snapshot = new ArrayList<>(OPEN_WINDOWS.values());
        OPEN_WINDOWS.clear();
        for (RadicalWindowHandle handle : snapshot) {
            handle.strokeOrderView().stopAnimation();
            if (handle.stage().isShowing()) {
                handle.stage().close();
            }
        }
    }

    private static RadicalWindowHandle createWindow(
            RadicalItem initialItem,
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
        KangxiRadical radical = initialItem.radical();
        AtomicReference<RadicalMasteryStatus> statusRef = new AtomicReference<>(initialItem.status());

        Stage stage = new Stage();
        stage.setTitle(localizationManager.get(
                "radicals.window.title",
                radical.number(),
                radical.symbol(),
                radical.sinoVietnamese()));
        stage.setResizable(true);
        stage.setMinWidth(WINDOW_MIN_WIDTH);
        stage.setMinHeight(WINDOW_MIN_HEIGHT);
        AppIconHelper.applyAppIcons(stage);

        VBox contentBox = new VBox(12);
        contentBox.setPadding(new Insets(14, 16, 18, 16));
        contentBox.getStyleClass().add("screen-container");

        // 1. Hero card
        Label glyphLabel = new Label(radical.symbol());
        glyphLabel.getStyleClass().addAll("radical-study-hero-glyph", "japanese-text");

        VBox glyphCol = new VBox(6, glyphLabel);
        glyphCol.setAlignment(Pos.CENTER);
        if (!radical.variants().isEmpty()) {
            FlowPane variantsPane = new FlowPane(4, 4);
            variantsPane.setAlignment(Pos.CENTER);
            variantsPane.setPrefWrapLength(92);
            for (String v : radical.variants()) {
                Label chip = new Label(v);
                chip.getStyleClass().addAll("radical-variant-chip", "japanese-text");
                variantsPane.getChildren().add(chip);
            }
            glyphCol.getChildren().add(variantsPane);
        }

        Label titleLabel = new Label("#" + radical.number() + "  " + radical.sinoVietnamese());
        titleLabel.getStyleClass().add("radical-study-hero-title");

        boolean viLocale = isVietnameseLocale(localizationManager);
        String strokeText = localizationManager.get("radicals.strokes.short", radical.strokeCount());
        Label strokeBadge = new Label(strokeText);
        if (radical.traditionalStrokeCount() != null
                && !radical.traditionalStrokeCount().equals(radical.strokeCount())) {
            strokeBadge.setText(strokeText + " (" + radical.traditionalStrokeCount() + ")");
            strokeBadge.setTooltip(new Tooltip(
                    localizationManager.get(
                            "radicals.strokes.traditionalTooltip", radical.traditionalStrokeCount())));
        }
        strokeBadge.getStyleClass().add("radical-stroke-badge");

        Canvas miniPosCanvas = new Canvas(16, 16);
        RadicalPositionBadgeHelper.drawCompactPositionBadge(
                miniPosCanvas, radical.position(), !themeManager.isDarkTheme());
        Label posLabel = new Label(localizationManager.get(radical.position().getLabelKey()));
        posLabel.getStyleClass().add("radical-position-inline-text");
        HBox posBadgeBox = new HBox(5, miniPosCanvas, posLabel);
        posBadgeBox.setAlignment(Pos.CENTER_LEFT);
        posBadgeBox.getStyleClass().add("radical-position-inline-badge");

        HBox titleRow = new HBox(8, titleLabel, strokeBadge, posBadgeBox);
        titleRow.setAlignment(Pos.CENTER_LEFT);

        Label meaningPrefix = new Label(localizationManager.get("radicals.study.meaningPrefix"));
        meaningPrefix.getStyleClass().add("radical-meta-prefix");
        configureSingleLineHeight(meaningPrefix, 24.0);

        Label meaningValue = new Label(viLocale ? radical.meaningVi() : radical.meaningEn());
        meaningValue.getStyleClass().add("radical-study-meaning");
        configureSingleLineHeight(meaningValue, 24.0);

        ToggleButton toggleEnBtn = new ToggleButton("EN");
        toggleEnBtn.setSelected(false);
        toggleEnBtn.getStyleClass().add("radical-en-toggle-btn");
        toggleEnBtn.setAlignment(Pos.CENTER);
        toggleEnBtn.setMinHeight(24.0);
        toggleEnBtn.setPrefHeight(24.0);
        toggleEnBtn.setMaxHeight(24.0);
        toggleEnBtn.setTooltip(new Tooltip(localizationManager.get("radicals.study.toggleEnglishTooltip")));
        MotionHelper.installTactileFeedback(toggleEnBtn);

        Label meaningEn = new Label(radical.meaningEn() == null ? "" : radical.meaningEn());
        meaningEn.getStyleClass().add("radical-study-meaning-en");
        configureSingleLineHeight(meaningEn, 24.0);

        boolean hasInlineEn = viLocale && radical.meaningEn() != null && !radical.meaningEn().isBlank();
        toggleEnBtn.setVisible(hasInlineEn);
        toggleEnBtn.setManaged(hasInlineEn);
        meaningEn.setVisible(false);
        meaningEn.setManaged(false);
        toggleEnBtn.setOnAction(event -> {
            boolean show = hasInlineEn && toggleEnBtn.isSelected();
            meaningEn.setVisible(show);
            meaningEn.setManaged(show);
        });

        HBox meaningRow = new HBox(8, meaningPrefix, meaningValue, toggleEnBtn, meaningEn);
        meaningRow.setAlignment(Pos.CENTER_LEFT);

        Label readingPrefix = new Label(localizationManager.get("radicals.study.readingPrefix"));
        readingPrefix.getStyleClass().add("radical-meta-prefix");
        configureSingleLineHeight(readingPrefix, 22.0);

        Label readingValue = new Label(radical.formattedJapaneseReading());
        readingValue.getStyleClass().add("radical-study-reading");
        configureSingleLineHeight(readingValue, 22.0);

        AtomicLong ttsGeneration = new AtomicLong(0L);
        Button speakBtn = new Button();
        speakBtn.setId("detachedSpeakReadingButton");
        speakBtn.getStyleClass().add("radical-speak-button");
        speakBtn.setGraphic(VectorIconHelper.createIcon(Icon.SPEAKER, 14.0));
        speakBtn.setTooltip(new Tooltip(localizationManager.get("radicals.action.listenTooltip")));
        speakBtn.setDisable(ttsManager == null);
        MotionHelper.installTactileFeedback(speakBtn);
        speakBtn.setOnAction(event -> {
            if (ttsManager == null) {
                return;
            }
            String kana = radical.primaryJapaneseKanaReading();
            long gen = ttsGeneration.incrementAndGet();
            backgroundTaskExecutor.runAsync(
                    () -> ttsManager.speak(kana, TargetLanguage.JA),
                    result -> {
                        if (gen == ttsGeneration.get() && result != null
                                && !result.cancelled() && !result.succeeded()) {
                            LOGGER.warn("Radical TTS playback failed for #{} ({}): {}",
                                    radical.number(), kana, result.statusCode());
                        }
                    },
                    error -> {
                        if (gen == ttsGeneration.get()) {
                            LOGGER.warn("Radical TTS playback threw error for #{} ({})",
                                    radical.number(), kana, error);
                        }
                    }
            );
        });

        HBox readingRow = new HBox(8, readingPrefix, readingValue, speakBtn);
        readingRow.setAlignment(Pos.CENTER_LEFT);

        VBox centerCol = new VBox(7, titleRow, meaningRow, readingRow);
        centerCol.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(centerCol, Priority.ALWAYS);

        Button learnedBtn = new Button();
        learnedBtn.setId("detachedToggleLearnedButton");
        learnedBtn.getStyleClass().add("radical-study-learned-btn");
        learnedBtn.setAlignment(Pos.CENTER);
        learnedBtn.setMinWidth(152.0);
        learnedBtn.setPrefWidth(152.0);
        learnedBtn.setMaxWidth(152.0);
        learnedBtn.setTooltip(new Tooltip(localizationManager.get("radicals.action.cycleStatusTooltip")));
        MotionHelper.installTactileFeedback(learnedBtn);

        Consumer<RadicalMasteryStatus> applyLearnedVisual = status -> {
            RadicalMasteryStatus effective = status == null ? RadicalMasteryStatus.UNLEARNED : status;
            statusRef.set(effective);
            learnedBtn.getStyleClass().removeAll(
                    "radical-study-learned-btn-active",
                    "radical-study-learned-btn-learning");
            switch (effective) {
                case MASTERED -> {
                    learnedBtn.setText(localizationManager.get("radicals.action.statusLearned"));
                    learnedBtn.getStyleClass().add("radical-study-learned-btn-active");
                    learnedBtn.setGraphic(VectorIconHelper.createIcon(Icon.CHECK, 13.0, "vector-icon-white"));
                }
                case LEARNING -> {
                    learnedBtn.setText(localizationManager.get("radicals.action.statusLearning"));
                    learnedBtn.getStyleClass().add("radical-study-learned-btn-learning");
                    Region dot = new Region();
                    dot.getStyleClass().addAll("radical-tile-dot", "radical-dot-learning");
                    learnedBtn.setGraphic(dot);
                }
                case UNLEARNED -> {
                    learnedBtn.setText(localizationManager.get("radicals.action.statusUnlearned"));
                    Region dot = new Region();
                    dot.getStyleClass().addAll("radical-tile-dot", "radical-dot-unlearned");
                    learnedBtn.setGraphic(dot);
                }
            }
            learnedBtn.setContentDisplay(ContentDisplay.LEFT);
        };
        applyLearnedVisual.accept(initialItem.status());

        learnedBtn.setOnAction(event -> backgroundTaskExecutor.runAsync(
                () -> radicalService.toggleStatus(radical.number()).status(),
                updated -> {
                    applyLearnedVisual.accept(updated);
                    if (onProgressChanged != null) {
                        onProgressChanged.run();
                    }
                },
                error -> LOGGER.warn("Failed to toggle radical #{} mastery status", radical.number(), error)
        ));

        Button addToDeckBtn = new Button(localizationManager.get("radicals.action.addToDeck"));
        addToDeckBtn.setId("detachedAddToDeckButton");
        addToDeckBtn.getStyleClass().add("secondary-button");
        addToDeckBtn.setGraphic(VectorIconHelper.createIcon(Icon.PLUS, 13.0));
        addToDeckBtn.setContentDisplay(ContentDisplay.LEFT);
        addToDeckBtn.setAlignment(Pos.CENTER);
        addToDeckBtn.setMinWidth(152.0);
        addToDeckBtn.setPrefWidth(152.0);
        addToDeckBtn.setMaxWidth(152.0);
        boolean canAddToDeck = onAddToDeck != null;
        addToDeckBtn.setVisible(canAddToDeck);
        addToDeckBtn.setManaged(canAddToDeck);
        if (canAddToDeck) {
            MotionHelper.installTactileFeedback(addToDeckBtn);
            addToDeckBtn.setOnAction(event -> onAddToDeck.accept(radical));
        }

        VBox actionCol = new VBox(8, learnedBtn, addToDeckBtn);
        actionCol.setAlignment(Pos.CENTER_RIGHT);

        HBox heroInner = new HBox(16, glyphCol, centerCol, actionCol);
        heroInner.setAlignment(Pos.CENTER_LEFT);
        VBox heroCard = new VBox(heroInner);
        heroCard.getStyleClass().addAll("card-panel", "radical-study-hero-card");

        // 2. Mnemonic & Formulas row
        Label mnemonicHeading = new Label(localizationManager.get("radicals.study.mnemonicTitle"));
        mnemonicHeading.getStyleClass().add("study-detail-heading");
        Label mnemonicValue = new Label(viLocale ? radical.mnemonicVi() : radical.mnemonicEn());
        mnemonicValue.getStyleClass().add("radical-mnemonic-body");
        mnemonicValue.setWrapText(true);
        SelectableTextHelper.makeSelectable(mnemonicValue);
        VBox mnemonicCard = new VBox(6, mnemonicHeading, mnemonicValue);
        mnemonicCard.getStyleClass().addAll("card-panel", "radical-compact-info-card");
        HBox.setHgrow(mnemonicCard, Priority.ALWAYS);
        mnemonicCard.setPrefWidth(260);

        Label formulasHeading = new Label(localizationManager.get("radicals.study.formulasTitle"));
        formulasHeading.getStyleClass().add("study-detail-heading");
        FlowPane formulasPane = new FlowPane(8, 6);
        List<RadicalFormula> formulas = radical.compositionFormulas();
        if (formulas == null || formulas.isEmpty()) {
            Label empty = new Label(localizationManager.get("radicals.anatomy.noFormulas"));
            empty.getStyleClass().add("screen-subtitle");
            empty.setWrapText(true);
            formulasPane.getChildren().add(empty);
        } else {
            int limit = Math.min(2, formulas.size());
            for (int i = 0; i < limit; i++) {
                RadicalFormula f = formulas.get(i);
                Label expr = new Label(f.radical() + " + " + f.other() + " =");
                expr.getStyleClass().addAll("radical-formula-chip-expr", "japanese-text");
                expr.setMinHeight(26.0);
                expr.setAlignment(Pos.CENTER_LEFT);

                String resMeaning = f.localizedResultMeaning(viLocale);
                boolean availableOffline = kanjiLookupService.hasOfflineKanji(f.result());

                Button resBtn = new Button(f.result());
                resBtn.getStyleClass().addAll("radical-formula-chip-result", "japanese-text");
                resBtn.setMinHeight(26.0);
                resBtn.setAlignment(Pos.CENTER);
                resBtn.setTooltip(new Tooltip(f.localizedTooltip(viLocale)));
                if (availableOffline) {
                    resBtn.setOnAction(ev -> KanjiDetailDialog.show(
                            stage, f.result(), kanjiLookupService, localizationManager,
                            themeManager, backgroundTaskExecutor, dictionaryLookupService,
                            radicalService, ttsManager));
                    MotionHelper.installTactileFeedback(resBtn);
                } else {
                    resBtn.setDisable(true);
                }

                Label cap = new Label(resMeaning);
                cap.getStyleClass().add("radical-formula-chip-caption");
                cap.setMinHeight(26.0);
                cap.setAlignment(Pos.CENTER_LEFT);

                HBox chip = new HBox(7.0, expr, resBtn, cap);
                chip.setAlignment(Pos.CENTER_LEFT);
                chip.getStyleClass().add("radical-formula-chip");
                formulasPane.getChildren().add(chip);
            }
        }
        VBox formulasCard = new VBox(6, formulasHeading, formulasPane);
        formulasCard.getStyleClass().addAll("card-panel", "radical-compact-info-card");
        HBox.setHgrow(formulasCard, Priority.ALWAYS);
        formulasCard.setPrefWidth(280);

        HBox infoRow = new HBox(12, mnemonicCard, formulasCard);
        infoRow.setFillHeight(true);

        // 3. Embedded KanjiStrokeOrderView
        KanjiStrokeOrderView strokeOrderView = new KanjiStrokeOrderView(localizationManager);
        strokeOrderView.setId("detachedStrokeOrderView");
        strokeOrderView.setUnavailableMessage(localizationManager.get("radicals.stroke.unavailable"));
        ResolvedStrokePaths resolvedStrokes = resolveStrokePaths(radical, kanjiLookupService);
        strokeOrderView.setStrokePaths(resolvedStrokes.paths());
        strokeOrderView.setVariantNotice(resolvedStrokes.variantFallback()
                ? localizationManager.get("radicals.stroke.variantNotice", resolvedStrokes.glyph())
                : null);

        // 4. Example Kanji row + expandable "Show all N Jouyou Kanji"
        Label examplesHeading = new Label(localizationManager.get("radicals.study.exampleKanjiTitle"));
        examplesHeading.getStyleClass().add("study-detail-heading");
        Region examplesSpacer = new Region();
        HBox.setHgrow(examplesSpacer, Priority.ALWAYS);

        Button showAllKanjiBtn = new Button();
        showAllKanjiBtn.setId("detachedShowAllKanjiButton");
        showAllKanjiBtn.getStyleClass().add("radical-inline-link-button");
        showAllKanjiBtn.setMinWidth(Region.USE_PREF_SIZE);
        showAllKanjiBtn.setVisible(false);
        showAllKanjiBtn.setManaged(false);

        HBox examplesHeaderRow = new HBox(10, examplesHeading, examplesSpacer, showAllKanjiBtn);
        examplesHeaderRow.setAlignment(Pos.CENTER_LEFT);

        FlowPane examplesPane = new FlowPane(8, 8);
        for (String kanji : radical.exampleKanji()) {
            Button chip = new Button(kanji);
            chip.getStyleClass().addAll("radical-example-chip", "japanese-text");
            if (kanjiLookupService.hasOfflineKanji(kanji)) {
                chip.setOnAction(ev -> KanjiDetailDialog.show(
                        stage, kanji, kanjiLookupService, localizationManager,
                        themeManager, backgroundTaskExecutor, dictionaryLookupService,
                        radicalService, ttsManager));
                MotionHelper.installTactileFeedback(chip);
            } else {
                chip.setDisable(true);
            }
            examplesPane.getChildren().add(chip);
        }

        FlowPane allKanjiPane = new FlowPane(7, 7);
        allKanjiPane.setId("detachedAllRadicalKanjiPane");
        allKanjiPane.setVisible(false);
        allKanjiPane.setManaged(false);

        AtomicBoolean expandedRef = new AtomicBoolean(false);
        AtomicInteger totalCountRef = new AtomicInteger(0);
        List<String> allGlyphs = radical.allGlyphs();

        backgroundTaskExecutor.runAsync(
                () -> kanjiLookupService.countKanjiByRadical(radical.number(), allGlyphs),
                count -> {
                    totalCountRef.set(count);
                    if (count > 0) {
                        showAllKanjiBtn.setText(localizationManager.get("radicals.study.showAllKanji", count));
                        showAllKanjiBtn.setVisible(true);
                        showAllKanjiBtn.setManaged(true);
                    }
                },
                error -> LOGGER.warn("Failed to count Jouyou Kanji for radical #{}", radical.number(), error)
        );

        showAllKanjiBtn.setOnAction(ev -> {
            boolean nextExpanded = !expandedRef.get();
            expandedRef.set(nextExpanded);
            int total = totalCountRef.get();
            if (!nextExpanded) {
                allKanjiPane.setVisible(false);
                allKanjiPane.setManaged(false);
                showAllKanjiBtn.setText(localizationManager.get("radicals.study.showAllKanji", total));
                return;
            }
            showAllKanjiBtn.setText(localizationManager.get("radicals.study.hideAllKanji", total));
            if (!allKanjiPane.getChildren().isEmpty()) {
                allKanjiPane.setVisible(true);
                allKanjiPane.setManaged(true);
                return;
            }
            backgroundTaskExecutor.runAsync(
                    () -> kanjiLookupService.findKanjiByRadical(radical.number(), allGlyphs, 500),
                    kanjiList -> {
                        allKanjiPane.getChildren().clear();
                        for (KanjiInfo info : kanjiList) {
                            Button kChip = KanjiRadicalLinkChipHelper.createKanjiWithJlptChip(
                                    info,
                                    k -> KanjiDetailDialog.show(
                                            stage, k, kanjiLookupService, localizationManager,
                                            themeManager, backgroundTaskExecutor, dictionaryLookupService,
                                            radicalService, ttsManager)
                            );
                            allKanjiPane.getChildren().add(kChip);
                        }
                        allKanjiPane.setVisible(expandedRef.get() && !kanjiList.isEmpty());
                        allKanjiPane.setManaged(expandedRef.get() && !kanjiList.isEmpty());
                    },
                    error -> LOGGER.warn("Failed to load Jouyou Kanji list for radical #{}", radical.number(), error)
            );
        });

        VBox examplesCard = new VBox(8, examplesHeaderRow, examplesPane, allKanjiPane);
        examplesCard.getStyleClass().addAll("card-panel", "radical-compact-info-card");

        contentBox.getChildren().addAll(heroCard, infoRow, strokeOrderView, examplesCard);

        ScrollPane scrollPane = new ScrollPane(contentBox);
        scrollPane.setFitToWidth(true);
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scrollPane.getStyleClass().add("transparent-scroll-pane");
        SmoothScrollHelper.install(scrollPane);

        Scene scene = new Scene(scrollPane, WINDOW_PREF_WIDTH, WINDOW_PREF_HEIGHT);
        scene.setFill(resolveThemeCanvasFill(themeManager));
        themeManager.registerScene(scene);
        stage.setScene(scene);

        ChangeListener<String> themeListener = (obs, oldTheme, newTheme) -> {
            scene.setFill(resolveThemeCanvasFill(themeManager));
            RadicalPositionBadgeHelper.drawCompactPositionBadge(
                    miniPosCanvas, radical.position(), !themeManager.isDarkTheme());
            SakuraHoverEffectHelper.resetAllTrackedGlows();
        };
        themeManager.themeProperty().addListener(themeListener);

        RadicalWindowHandle handle = new RadicalWindowHandle(
                stage, strokeOrderView, learnedBtn, applyLearnedVisual);

        stage.setOnHidden(event -> {
            strokeOrderView.stopAnimation();
            themeManager.themeProperty().removeListener(themeListener);
            OPEN_WINDOWS.remove(radical.number(), handle);
        });

        return handle;
    }

    private static ResolvedStrokePaths resolveStrokePaths(
            KangxiRadical radical,
            KanjiLookupService kanjiLookupService
    ) {
        List<String> primary = kanjiLookupService.findStrokePaths(radical.symbol());
        if (!primary.isEmpty()) {
            return new ResolvedStrokePaths(radical.symbol(), primary, false);
        }
        for (String variant : radical.variants()) {
            List<String> fallback = kanjiLookupService.findStrokePaths(variant);
            if (!fallback.isEmpty()) {
                return new ResolvedStrokePaths(variant, fallback, true);
            }
        }
        return new ResolvedStrokePaths(radical.symbol(), List.of(), false);
    }

    private record ResolvedStrokePaths(String glyph, List<String> paths, boolean variantFallback) {
    }

    private static void configureSingleLineHeight(Label label, double height) {
        label.setAlignment(Pos.CENTER_LEFT);
        label.setMinHeight(height);
        label.setPrefHeight(height);
        label.setMaxHeight(height);
    }

    private static boolean isVietnameseLocale(LocalizationManager localizationManager) {
        Locale locale = localizationManager.getLocale();
        return locale == null || "vi".equalsIgnoreCase(locale.getLanguage());
    }

    private static Color resolveThemeCanvasFill(ThemeManager themeManager) {
        return themeManager != null && !themeManager.isDarkTheme() ? LIGHT_CANVAS_FILL : DARK_CANVAS_FILL;
    }

    private static void bringToFront(Stage stage) {
        if (stage.isIconified()) {
            stage.setIconified(false);
        }
        stage.toFront();
        stage.requestFocus();
    }

    private static Window findLastOpenWindow(Window fallbackOwner) {
        Window latest = null;
        for (RadicalWindowHandle handle : OPEN_WINDOWS.values()) {
            if (handle.stage().isShowing()) {
                latest = handle.stage();
            }
        }
        return latest != null ? latest : fallbackOwner;
    }

    private static void applyCascadePosition(Stage stage, Window anchorWindow, int cascadeIndex) {
        Rectangle2D bounds = Screen.getPrimary().getVisualBounds();
        double baseX = anchorWindow != null && !Double.isNaN(anchorWindow.getX())
                ? anchorWindow.getX() + CASCADE_OFFSET_PX
                : bounds.getMinX() + 80.0 + (cascadeIndex * CASCADE_OFFSET_PX);
        double baseY = anchorWindow != null && !Double.isNaN(anchorWindow.getY())
                ? anchorWindow.getY() + CASCADE_OFFSET_PX
                : bounds.getMinY() + 60.0 + (cascadeIndex * CASCADE_OFFSET_PX);

        double maxX = Math.max(bounds.getMinX(), bounds.getMaxX() - WINDOW_PREF_WIDTH);
        double maxY = Math.max(bounds.getMinY(), bounds.getMaxY() - WINDOW_PREF_HEIGHT);
        stage.setX(Math.max(bounds.getMinX() + 16.0, Math.min(baseX, maxX)));
        stage.setY(Math.max(bounds.getMinY() + 16.0, Math.min(baseY, maxY)));
    }

    /**
     * Tạo hàm gọi lại thêm bộ thủ vào bộ thẻ FSRS-6 (có kiểm tra chống trùng lặp thẻ) dùng chung
     * cho các cửa sổ {@link RadicalDetailWindow} mở từ Từ điển, hộp thoại Kanji hoặc Ôn tập nhanh.
     *
     * @param ownerSupplier hàm lấy cửa sổ cha hiện tại (có thể null)
     * @param deckService dịch vụ bộ thẻ (nếu null sẽ trả về null để ẩn nút Thêm vào bộ thẻ)
     * @param cardService dịch vụ thẻ học tập (nếu null sẽ trả về null để ẩn nút Thêm vào bộ thẻ)
     * @param localizationManager trình quản lý đa ngôn ngữ
     * @param themeManager trình quản lý chủ đề Dark/Light
     * @param backgroundTaskExecutor bộ thực thi tác vụ nền
     * @return hàm xử lý thêm bộ thủ vào bộ thẻ hoặc null nếu thiếu DeckService/CardService
     */
    public static Consumer<KangxiRadical> createAddToDeckCallback(
            java.util.function.Supplier<Window> ownerSupplier,
            DeckService deckService,
            CardService cardService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor
    ) {
        if (deckService == null || cardService == null || localizationManager == null
                || themeManager == null || backgroundTaskExecutor == null) {
            return null;
        }
        return radical -> {
            if (radical == null) {
                return;
            }
            boolean viLocale = isVietnameseLocale(localizationManager);
            String meaning = viLocale
                    ? radical.sinoVietnamese() + " - " + radical.meaningVi()
                    : radical.meaningEn() + " (" + radical.sinoVietnamese() + ")";
            List<CardExample> examples = new ArrayList<>();
            if (!radical.compositionFormulas().isEmpty()) {
                RadicalFormula first = radical.compositionFormulas().getFirst();
                examples.add(new CardExample(
                        null,
                        null,
                        first.radical() + " + " + first.other() + " = " + first.result(),
                        first.localizedResultMeaning(viLocale),
                        viLocale ? DefinitionLanguage.VI : DefinitionLanguage.EN,
                        0
                ));
            }
            CardEditorDialog.CardPrefillData prefill = new CardEditorDialog.CardPrefillData(
                    TargetLanguage.JA,
                    CardType.VOCABULARY,
                    radical.symbol(),
                    radical.formattedJapaneseReading(),
                    meaning,
                    "Radical #" + radical.number(),
                    "",
                    radical.common() ? "N5" : "N3",
                    examples
            );
            backgroundTaskExecutor.runAsync(
                    deckService::listAllDecks,
                    decks -> {
                        Window owner = ownerSupplier == null ? null : ownerSupplier.get();
                        Optional<CardEditorDialog.CardFormData> formOpt = CardEditorDialog.showForNewCard(
                                owner,
                                decks,
                                prefill,
                                () -> {
                                    Optional<DeckEditorDialog.DeckFormData> deckForm = DeckEditorDialog.showAndWait(
                                            owner, null, localizationManager, themeManager);
                                    if (deckForm.isEmpty()) {
                                        return Optional.empty();
                                    }
                                    DeckEditorDialog.DeckFormData df = deckForm.get();
                                    try {
                                        return Optional.of(deckService.createDeck(
                                                df.title(), df.targetLanguage(), df.definitionLanguage(),
                                                df.level(), df.description()));
                                    } catch (RuntimeException exception) {
                                        DialogHelper.showError(owner, exception.getMessage(),
                                                localizationManager, themeManager);
                                        return Optional.empty();
                                    }
                                },
                                localizationManager,
                                themeManager
                        );
                        formOpt.ifPresent(form -> backgroundTaskExecutor.runAsync(
                                () -> {
                                    String deckTitle = deckService.getDeck(form.deckId())
                                            .map(Deck::title)
                                            .orElse("#" + form.deckId());
                                    if (cardService.existsByDeckIdAndTerm(form.deckId(), form.term())) {
                                        LOGGER.info("Skipped duplicate radical card '{}' in deck '{}'",
                                                form.term(), deckTitle);
                                        return null;
                                    }
                                    cardService.createCard(
                                            form.deckId(),
                                            form.cardType(),
                                            form.term(),
                                            form.reading(),
                                            form.meaning(),
                                            form.partOfSpeech(),
                                            form.level(),
                                            form.extraDataJson(),
                                            form.notes(),
                                            form.meanings(),
                                            form.examples()
                                    );
                                    return null;
                                },
                                ignored -> { },
                                err -> LOGGER.warn("Failed to save radical card '{}' from RadicalDetailWindow",
                                        form.term(), err)
                        ));
                    },
                    err -> LOGGER.warn("Failed to load decks for RadicalDetailWindow Add-to-Deck", err)
            );
        };
    }

    /**
     * Tay cầm cửa sổ chi tiết bộ thủ đang mở (hỗ trợ đồng bộ trạng thái học và kiểm thử giao diện).
     */
    public record RadicalWindowHandle(
            Stage stage,
            KanjiStrokeOrderView strokeOrderView,
            Button toggleLearnedButton,
            Consumer<RadicalMasteryStatus> statusUpdater
    ) {
        void updateStatus(RadicalMasteryStatus status) {
            statusUpdater.accept(status);
        }
    }
}
