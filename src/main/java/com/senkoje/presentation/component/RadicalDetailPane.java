package com.senkoje.presentation.component;

import com.senkoje.application.service.KanjiLookupService;
import com.senkoje.application.service.RadicalService.RadicalItem;
import com.senkoje.domain.model.KangxiRadical;
import com.senkoje.domain.model.KanjiInfo;
import com.senkoje.domain.model.RadicalFormula;
import com.senkoje.domain.model.RadicalMasteryStatus;
import com.senkoje.infrastructure.tts.TtsManager;
import com.senkoje.presentation.i18n.LocalizationManager;
import com.senkoje.presentation.theme.MotionHelper;
import com.senkoje.presentation.theme.SelectableTextHelper;
import com.senkoje.presentation.theme.ThemeManager;
import com.senkoje.presentation.theme.VectorIconHelper;
import com.senkoje.presentation.theme.VectorIconHelper.Icon;
import com.senkoje.presentation.util.BackgroundTaskExecutor;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Pos;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Thành phần giao diện dùng chung hiển thị trọn vẹn chi tiết một Bộ thủ Khang Hy:
 * thẻ Hero (ký tự, biến thể, số nét, vị trí, nghĩa song ngữ + công tắc EN, cách đọc Kana/Romaji + TTS,
 * nút 3 trạng thái nắm vững, nút Thêm vào bộ thẻ tùy chọn, nút Tách cửa sổ tùy chọn),
 * thẻ Mẹo ghi nhớ và Công thức ghép chữ, trình xem thứ tự nét + bảng luyện viết {@link KanjiStrokeOrderView},
 * cùng dải chữ Kanji tiêu biểu và danh sách mở rộng toàn bộ chữ Jouyou Kanji chứa bộ thủ.
 * Là nguồn sự thật duy nhất cho cả {@code RadicalsController} (Tab 1) và {@code RadicalDetailWindow}.
 */
public class RadicalDetailPane extends VBox {

    /**
     * Ngữ cảnh hiển thị để gắn đúng mã định danh node (node ID) và bề rộng nút hành động.
     */
    public enum PresentationMode {
        EMBEDDED_STUDY,
        DETACHED_WINDOW
    }

    private static final Logger LOGGER = LoggerFactory.getLogger(RadicalDetailPane.class);

    private final PresentationMode mode;
    private final KanjiLookupService kanjiLookupService;
    private final LocalizationManager localizationManager;
    private final ThemeManager themeManager;
    private final BackgroundTaskExecutor backgroundTaskExecutor;

    private final Consumer<RadicalItem> onToggleMastery;
    private final Consumer<KangxiRadical> onAddToDeck;
    private final Consumer<RadicalItem> onPopOut;
    private final Consumer<String> onOpenKanji;
    private final Consumer<KangxiRadical> onSpeakReading;

    private final Label heroGlyphLabel;
    private final FlowPane variantsPane;
    private final Label heroTitleLabel;
    private final Label strokeBadgeLabel;
    private final Canvas positionMiniCanvas;
    private final Label positionLabel;
    private final HBox positionBadgeBox;
    private final Label meaningPrefixLabel;
    private final Label meaningValueLabel;
    private final ToggleButton toggleEnglishButton;
    private final Label meaningEnLabel;
    private final Label readingPrefixLabel;
    private final Label readingValueLabel;
    private final Button speakReadingButton;
    private final TtsSpeedDropdownButton speakSpeedButton;
    private final Button toggleLearnedButton;
    private final Button addToDeckButton;
    private final Button popOutButton;

    private final Label mnemonicHeadingLabel;
    private final Label mnemonicValueLabel;
    private final VBox mnemonicCard;
    private final Label formulasHeadingLabel;
    private final FlowPane formulasPane;
    private final VBox formulasCard;

    private final KanjiStrokeOrderView strokeOrderView;

    private final Label exampleKanjiHeadingLabel;
    private final Button showAllKanjiButton;
    private final FlowPane exampleKanjiPane;
    private final FlowPane allRadicalKanjiPane;

    private final AtomicLong allKanjiSequence = new AtomicLong(0L);
    private final AtomicLong detailLoadSequence = new AtomicLong(0L);
    private final ChangeListener<String> themeListener;
    private final ChangeListener<Locale> localeListener;

    private RadicalItem boundItem;
    private int currentAllKanjiRadicalNumber = -1;
    private int currentTotalKanjiCount;
    private boolean allKanjiExpanded;
    private boolean disposed;

    /**
     * Khởi tạo thành phần chi tiết bộ thủ dùng chung và tự động đồng bộ chủ đề Dark/Light cùng ngôn ngữ VI/EN.
     */
    public RadicalDetailPane(
            PresentationMode mode,
            KanjiLookupService kanjiLookupService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            Consumer<RadicalItem> onToggleMastery,
            Consumer<KangxiRadical> onAddToDeck,
            Consumer<RadicalItem> onPopOut,
            Consumer<String> onOpenKanji,
            Consumer<KangxiRadical> onSpeakReading
    ) {
        this.mode = Objects.requireNonNull(mode, "mode must not be null");
        this.kanjiLookupService = Objects.requireNonNull(
                kanjiLookupService, "kanjiLookupService must not be null");
        this.localizationManager = Objects.requireNonNull(
                localizationManager, "localizationManager must not be null");
        this.themeManager = Objects.requireNonNull(themeManager, "themeManager must not be null");
        this.backgroundTaskExecutor = Objects.requireNonNull(
                backgroundTaskExecutor, "backgroundTaskExecutor must not be null");
        this.onToggleMastery = onToggleMastery;
        this.onAddToDeck = onAddToDeck;
        this.onPopOut = onPopOut;
        this.onOpenKanji = onOpenKanji;
        this.onSpeakReading = onSpeakReading;

        boolean embedded = mode == PresentationMode.EMBEDDED_STUDY;
        double actionBtnWidth = embedded ? 156.0 : 152.0;

        setSpacing(12);

        // 1. Thẻ Hero: ký tự lớn, biến thể, tiêu đề, huy hiệu nét/vị trí, nghĩa song ngữ + EN toggle, đọc + TTS, nút hành động
        heroGlyphLabel = new Label();
        heroGlyphLabel.getStyleClass().addAll("radical-study-hero-glyph", "japanese-text");
        if (embedded) {
            heroGlyphLabel.setId("studyHeroGlyphLabel");
        }

        variantsPane = new FlowPane(4, 4);
        variantsPane.setAlignment(Pos.CENTER);
        variantsPane.setPrefWrapLength(92);
        variantsPane.setVisible(false);
        variantsPane.setManaged(false);

        VBox glyphCol = new VBox(6, heroGlyphLabel, variantsPane);
        glyphCol.setAlignment(Pos.CENTER);

        heroTitleLabel = new Label();
        heroTitleLabel.getStyleClass().add("radical-study-hero-title");
        if (embedded) {
            heroTitleLabel.setId("studyHeroTitleLabel");
        }

        strokeBadgeLabel = new Label();
        strokeBadgeLabel.getStyleClass().add("radical-stroke-badge");
        if (embedded) {
            strokeBadgeLabel.setId("studyHeroStrokeBadge");
        }

        positionMiniCanvas = new Canvas(16, 16);
        positionLabel = new Label();
        positionLabel.getStyleClass().add("radical-position-inline-text");
        if (embedded) {
            positionLabel.setId("studyHeroPositionLabel");
        }
        positionBadgeBox = new HBox(5, positionMiniCanvas, positionLabel);
        positionBadgeBox.setAlignment(Pos.CENTER_LEFT);
        positionBadgeBox.getStyleClass().add("radical-position-inline-badge");
        if (embedded) {
            positionBadgeBox.setId("studyPositionBadgeBox");
        }

        HBox titleRow = new HBox(8, heroTitleLabel, strokeBadgeLabel, positionBadgeBox);
        titleRow.setAlignment(Pos.CENTER_LEFT);

        meaningPrefixLabel = new Label();
        meaningPrefixLabel.getStyleClass().add("radical-meta-prefix");
        meaningPrefixLabel.setMinWidth(Region.USE_PREF_SIZE);
        configureSingleLineHeight(meaningPrefixLabel, 24.0);
        if (embedded) {
            meaningPrefixLabel.setId("studyMeaningPrefixLabel");
        }

        meaningValueLabel = new Label();
        meaningValueLabel.getStyleClass().add("radical-study-meaning");
        meaningValueLabel.setMinWidth(Region.USE_PREF_SIZE);
        configureSingleLineHeight(meaningValueLabel, 24.0);
        if (embedded) {
            meaningValueLabel.setId("studyMeaningValueLabel");
        }

        toggleEnglishButton = new ToggleButton("EN");
        toggleEnglishButton.setSelected(false);
        toggleEnglishButton.getStyleClass().add("radical-en-toggle-btn");
        toggleEnglishButton.setAlignment(Pos.CENTER);
        toggleEnglishButton.setMinWidth(Region.USE_PREF_SIZE);
        toggleEnglishButton.setMinHeight(24.0);
        toggleEnglishButton.setPrefHeight(24.0);
        toggleEnglishButton.setMaxHeight(24.0);
        toggleEnglishButton.setOnAction(event -> updateEnglishMeaningVisibility());
        MotionHelper.installTactileFeedback(toggleEnglishButton);
        if (embedded) {
            toggleEnglishButton.setId("studyToggleEnglishButton");
        }

        meaningEnLabel = new Label();
        meaningEnLabel.getStyleClass().add("radical-study-meaning-en");
        configureSingleLineHeight(meaningEnLabel, 24.0);
        meaningEnLabel.setVisible(false);
        meaningEnLabel.setManaged(false);
        if (embedded) {
            meaningEnLabel.setId("studyMeaningEnLabel");
        }

        HBox meaningRow = new HBox(8, meaningPrefixLabel, meaningValueLabel, toggleEnglishButton, meaningEnLabel);
        meaningRow.setAlignment(Pos.CENTER_LEFT);
        meaningRow.setMinWidth(0);

        readingPrefixLabel = new Label();
        readingPrefixLabel.getStyleClass().add("radical-meta-prefix");
        readingPrefixLabel.setMinWidth(Region.USE_PREF_SIZE);
        configureSingleLineHeight(readingPrefixLabel, 22.0);

        readingValueLabel = new Label();
        readingValueLabel.getStyleClass().add("radical-study-reading");
        configureSingleLineHeight(readingValueLabel, 22.0);

        speakReadingButton = new Button();
        speakReadingButton.setId(embedded ? "studySpeakReadingButton" : "detachedSpeakReadingButton");
        speakReadingButton.getStyleClass().addAll("radical-speak-button", "tts-split-speak-btn");
        speakReadingButton.setMinWidth(Region.USE_PREF_SIZE);
        speakReadingButton.setGraphic(VectorIconHelper.createIcon(Icon.SPEAKER, 14.0));
        speakReadingButton.setDisable(onSpeakReading == null);
        speakReadingButton.setOnAction(event -> {
            if (boundItem != null && onSpeakReading != null) {
                onSpeakReading.accept(boundItem.radical());
            }
        });
        MotionHelper.installTactileFeedback(speakReadingButton);

        speakSpeedButton = new TtsSpeedDropdownButton(
                null,
                localizationManager,
                backgroundTaskExecutor,
                true
        );
        speakSpeedButton.setId(embedded ? "studySpeakSpeedButton" : "detachedSpeakSpeedButton");
        speakSpeedButton.setDisable(onSpeakReading == null);

        HBox speakControlGroup = new HBox(0, speakReadingButton, speakSpeedButton);
        speakControlGroup.getStyleClass().add("tts-speak-split-group");
        speakControlGroup.setAlignment(Pos.CENTER_LEFT);

        HBox readingRow = new HBox(8, readingPrefixLabel, readingValueLabel, speakControlGroup);
        readingRow.setAlignment(Pos.CENTER_LEFT);
        readingRow.setMinWidth(0);

        VBox centerCol = new VBox(7, titleRow, meaningRow, readingRow);
        centerCol.setAlignment(Pos.CENTER_LEFT);
        centerCol.setMinWidth(0);
        HBox.setHgrow(centerCol, Priority.ALWAYS);

        toggleLearnedButton = new Button();
        toggleLearnedButton.setId(embedded ? "studyToggleLearnedButton" : "detachedToggleLearnedButton");
        toggleLearnedButton.getStyleClass().add("radical-study-learned-btn");
        toggleLearnedButton.setAlignment(Pos.CENTER);
        toggleLearnedButton.setMinWidth(actionBtnWidth);
        toggleLearnedButton.setPrefWidth(actionBtnWidth);
        toggleLearnedButton.setMaxWidth(actionBtnWidth);
        toggleLearnedButton.setOnAction(event -> {
            if (boundItem != null && onToggleMastery != null) {
                onToggleMastery.accept(boundItem);
            }
        });
        MotionHelper.installTactileFeedback(toggleLearnedButton);

        addToDeckButton = new Button();
        addToDeckButton.setId(embedded ? "studyAddToDeckButton" : "detachedAddToDeckButton");
        addToDeckButton.getStyleClass().add("secondary-button");
        addToDeckButton.setGraphic(VectorIconHelper.createIcon(Icon.PLUS, 13.0));
        addToDeckButton.setContentDisplay(ContentDisplay.LEFT);
        addToDeckButton.setAlignment(Pos.CENTER);
        addToDeckButton.setMinWidth(actionBtnWidth);
        addToDeckButton.setPrefWidth(actionBtnWidth);
        addToDeckButton.setMaxWidth(actionBtnWidth);
        boolean canAddToDeck = onAddToDeck != null;
        addToDeckButton.setVisible(canAddToDeck);
        addToDeckButton.setManaged(canAddToDeck);
        if (canAddToDeck) {
            MotionHelper.installTactileFeedback(addToDeckButton);
            addToDeckButton.setOnAction(event -> {
                if (boundItem != null) {
                    onAddToDeck.accept(boundItem.radical());
                }
            });
        }

        popOutButton = new Button();
        if (embedded) {
            popOutButton.setId("studyPopOutButton");
        }
        popOutButton.getStyleClass().add("secondary-button");
        popOutButton.setGraphic(VectorIconHelper.createIcon(Icon.EXTERNAL_LINK, 13.0));
        popOutButton.setContentDisplay(ContentDisplay.LEFT);
        popOutButton.setAlignment(Pos.CENTER);
        popOutButton.setMinWidth(actionBtnWidth);
        popOutButton.setPrefWidth(actionBtnWidth);
        popOutButton.setMaxWidth(actionBtnWidth);
        boolean canPopOut = onPopOut != null;
        popOutButton.setVisible(canPopOut);
        popOutButton.setManaged(canPopOut);
        if (canPopOut) {
            MotionHelper.installTactileFeedback(popOutButton);
            popOutButton.setOnAction(event -> {
                if (boundItem != null) {
                    onPopOut.accept(boundItem);
                }
            });
        }

        VBox actionCol = new VBox(embedded ? 7 : 8, toggleLearnedButton, addToDeckButton, popOutButton);
        actionCol.setAlignment(Pos.CENTER_RIGHT);
        actionCol.setMinWidth(Region.USE_PREF_SIZE);

        HBox heroInner = new HBox(16, glyphCol, centerCol, actionCol);
        heroInner.setAlignment(Pos.CENTER_LEFT);
        VBox heroCard = new VBox(10, heroInner);
        heroCard.getStyleClass().addAll("card-panel", "radical-study-hero-card");

        // 2. Hàng gọn 1 dòng: Mẹo ghi nhớ + Công thức ghép chữ
        mnemonicHeadingLabel = new Label();
        mnemonicHeadingLabel.getStyleClass().add("study-detail-heading");
        mnemonicValueLabel = new Label();
        mnemonicValueLabel.getStyleClass().add("radical-mnemonic-body");
        mnemonicValueLabel.setWrapText(true);
        mnemonicValueLabel.setMinHeight(Region.USE_PREF_SIZE);
        if (embedded) {
            mnemonicValueLabel.setId("studyMnemonicValueLabel");
        }
        SelectableTextHelper.makeSelectable(mnemonicValueLabel);

        mnemonicCard = new VBox(6, mnemonicHeadingLabel, mnemonicValueLabel);
        mnemonicCard.getStyleClass().addAll("card-panel", "radical-compact-info-card");
        mnemonicCard.setPrefWidth(260);
        mnemonicCard.setMinWidth(0);
        HBox.setHgrow(mnemonicCard, Priority.ALWAYS);
        if (embedded) {
            mnemonicCard.setId("studyMnemonicCard");
        }

        formulasHeadingLabel = new Label();
        formulasHeadingLabel.getStyleClass().add("study-detail-heading");
        formulasPane = new FlowPane(8, 6);
        if (embedded) {
            formulasPane.setId("studyFormulasPane");
        }

        formulasCard = new VBox(6, formulasHeadingLabel, formulasPane);
        formulasCard.getStyleClass().addAll("card-panel", "radical-compact-info-card");
        formulasCard.setPrefWidth(embedded ? 300 : 280);
        formulasCard.setMinWidth(0);
        HBox.setHgrow(formulasCard, Priority.ALWAYS);
        if (embedded) {
            formulasCard.setId("studyFormulasCard");
        }

        HBox infoRow = new HBox(12, mnemonicCard, formulasCard);
        infoRow.setFillHeight(true);

        // 3. Thứ tự nét viết & bảng tập viết tay
        strokeOrderView = new KanjiStrokeOrderView(localizationManager);
        strokeOrderView.setId(embedded ? "radicalStrokeOrderView" : "detachedStrokeOrderView");

        // 4. Chữ Kanji tiêu biểu + danh sách mở rộng tất cả chữ Jouyou Kanji chứa bộ thủ
        exampleKanjiHeadingLabel = new Label();
        exampleKanjiHeadingLabel.getStyleClass().add("study-detail-heading");
        Region examplesSpacer = new Region();
        HBox.setHgrow(examplesSpacer, Priority.ALWAYS);

        showAllKanjiButton = new Button();
        showAllKanjiButton.setId(embedded ? "studyShowAllKanjiButton" : "detachedShowAllKanjiButton");
        showAllKanjiButton.getStyleClass().add("radical-inline-link-button");
        showAllKanjiButton.setMinWidth(Region.USE_PREF_SIZE);
        showAllKanjiButton.setVisible(false);
        showAllKanjiButton.setManaged(false);
        showAllKanjiButton.setOnAction(event -> toggleShowAllKanji());

        HBox examplesHeaderRow = new HBox(10, exampleKanjiHeadingLabel, examplesSpacer, showAllKanjiButton);
        examplesHeaderRow.setAlignment(Pos.CENTER_LEFT);

        exampleKanjiPane = new FlowPane(8, 8);
        allRadicalKanjiPane = new FlowPane(7, 7);
        allRadicalKanjiPane.setId(embedded ? "studyAllRadicalKanjiPane" : "detachedAllRadicalKanjiPane");
        allRadicalKanjiPane.setVisible(false);
        allRadicalKanjiPane.setManaged(false);

        VBox examplesCard = new VBox(8, examplesHeaderRow, exampleKanjiPane, allRadicalKanjiPane);
        examplesCard.getStyleClass().addAll("card-panel", "radical-compact-info-card");

        getChildren().addAll(heroCard, infoRow, strokeOrderView, examplesCard);

        // Đăng ký bộ lắng nghe chủ đề và ngôn ngữ, sẽ được gỡ sạch trong dispose()
        themeListener = (obs, oldTheme, newTheme) -> applyTheme(!themeManager.isDarkTheme());
        localeListener = (obs, oldLocale, newLocale) -> refreshLocale();
        themeManager.themeProperty().addListener(themeListener);
        localizationManager.localeProperty().addListener(localeListener);

        refreshStaticLabels();
    }

    /**
     * Gắn và hiển thị toàn bộ thông tin chi tiết cho một {@link RadicalItem}.
     *
     * @param item bản ghi bộ thủ kèm trạng thái nắm vững
     */
    public void bindItem(RadicalItem item) {
        if (item == null || disposed) {
            return;
        }
        boolean switchedRadical = boundItem == null
                || boundItem.radical().number() != item.radical().number();
        this.boundItem = item;
        if (switchedRadical) {
            toggleEnglishButton.setSelected(false);
        }
        speakSpeedButton.syncFromSettings();
        renderBoundItem(switchedRadical);
    }

    /**
     * Cập nhật riêng trạng thái nút 3 bậc nắm vững (Chưa học / Đang học / Đã học) khi đồng bộ hai chiều.
     *
     * @param status trạng thái nắm vững mới
     */
    public void updateMasteryStatus(RadicalMasteryStatus status) {
        if (disposed) {
            return;
        }
        if (boundItem != null) {
            boundItem = new RadicalItem(boundItem.radical(), status, boundItem.lastViewedAt());
        }
        applyMasteryButtonVisual(status);
    }

    /**
     * Đồng bộ lại màu sắc của biểu tượng vị trí mini khi người dùng chuyển Dark Mode / Light Mode.
     *
     * @param lightTheme true nếu đang ở Chế độ sáng
     */
    public void applyTheme(boolean lightTheme) {
        if (boundItem != null) {
            RadicalPositionBadgeHelper.drawCompactPositionBadge(
                    positionMiniCanvas, boundItem.radical().position(), lightTheme);
        }
    }

    /**
     * Cập nhật toàn bộ nhãn tĩnh, tooltip và nội dung song ngữ khi chuyển trực tiếp VI <-> EN.
     */
    public void refreshLocale() {
        if (disposed) {
            return;
        }
        refreshStaticLabels();
        if (boundItem != null) {
            renderBoundItem(false);
        }
    }

    /**
     * Gắn trình quản lý phát âm TTS cho cả nút loa và nút mũi tên chọn tốc độ đọc.
     *
     * @param ttsManager trình quản lý phát âm TTS ngoại tuyến (có thể null)
     */
    public void setTtsManager(TtsManager ttsManager) {
        speakSpeedButton.setTtsManager(ttsManager);
        setSpeakEnabled(ttsManager != null);
    }

    /**
     * Bật hoặc tắt trạng thái nút phát âm TTS và nút chọn tốc độ khi dịch vụ TTS được gắn sau khi khởi tạo.
     *
     * @param enabled true để kích hoạt nút phát âm
     */
    public void setSpeakEnabled(boolean enabled) {
        boolean disabled = !enabled || onSpeakReading == null;
        speakReadingButton.setDisable(disabled);
        speakSpeedButton.setDisable(disabled);
    }

    /**
     * Trả về thành phần xem thứ tự nét & bảng luyện viết nhúng bên trong.
     *
     * @return KanjiStrokeOrderView
     */
    public KanjiStrokeOrderView getStrokeOrderView() {
        return strokeOrderView;
    }

    /**
     * Trả về nút 3 trạng thái nắm vững (phục vụ tay cầm cửa sổ nổi và kiểm thử).
     *
     * @return nút chuyển trạng thái nắm vững
     */
    public Button getToggleLearnedButton() {
        return toggleLearnedButton;
    }

    /**
     * Giải phóng hoàn toàn hoạt ảnh nét viết, tác vụ bất đồng bộ đang chờ và bộ lắng nghe theme/locale
     * để tránh rò rỉ bộ nhớ khi đóng nhiều cửa sổ chi tiết bộ thủ.
     */
    public void dispose() {
        if (disposed) {
            return;
        }
        disposed = true;
        allKanjiSequence.incrementAndGet();
        detailLoadSequence.incrementAndGet();
        strokeOrderView.stopAnimation();
        themeManager.themeProperty().removeListener(themeListener);
        localizationManager.localeProperty().removeListener(localeListener);
    }

    private void refreshStaticLabels() {
        meaningPrefixLabel.setText(localizationManager.get("radicals.study.meaningPrefix"));
        readingPrefixLabel.setText(localizationManager.get("radicals.study.readingPrefix"));
        toggleEnglishButton.setTooltip(new Tooltip(localizationManager.get("radicals.study.toggleEnglishTooltip")));
        speakReadingButton.setTooltip(new Tooltip(localizationManager.get("radicals.action.listenTooltip")));
        toggleLearnedButton.setTooltip(new Tooltip(localizationManager.get("radicals.action.cycleStatusTooltip")));
        addToDeckButton.setText(localizationManager.get("radicals.action.addToDeck"));
        popOutButton.setText(localizationManager.get("radicals.action.popOut"));
        popOutButton.setTooltip(new Tooltip(localizationManager.get("radicals.action.popOutTooltip")));
        mnemonicHeadingLabel.setText(localizationManager.get("radicals.study.mnemonicTitle"));
        formulasHeadingLabel.setText(localizationManager.get("radicals.study.formulasTitle"));
        exampleKanjiHeadingLabel.setText(localizationManager.get("radicals.study.exampleKanjiTitle"));
        strokeOrderView.setUnavailableMessage(localizationManager.get("radicals.stroke.unavailable"));
    }

    private void renderBoundItem(boolean resetAllKanjiSection) {
        KangxiRadical radical = boundItem.radical();
        boolean viLocale = isVietnameseLocale();

        heroGlyphLabel.setText(radical.symbol());
        renderVariantChips(radical.variants());

        heroTitleLabel.setText("#" + radical.number() + "  " + radical.sinoVietnamese());
        String strokeText = localizationManager.get("radicals.strokes.short", radical.strokeCount());
        if (radical.traditionalStrokeCount() != null
                && !radical.traditionalStrokeCount().equals(radical.strokeCount())) {
            strokeText = strokeText + " (" + radical.traditionalStrokeCount() + ")";
            strokeBadgeLabel.setTooltip(new Tooltip(
                    localizationManager.get(
                            "radicals.strokes.traditionalTooltip", radical.traditionalStrokeCount())));
        } else {
            strokeBadgeLabel.setTooltip(null);
        }
        strokeBadgeLabel.setText(strokeText);

        positionLabel.setText(localizationManager.get(radical.position().getLabelKey()));
        RadicalPositionBadgeHelper.drawCompactPositionBadge(
                positionMiniCanvas, radical.position(), !themeManager.isDarkTheme());

        if (viLocale) {
            meaningValueLabel.setText(radical.meaningVi());
            meaningEnLabel.setText(radical.meaningEn() == null ? "" : radical.meaningEn());
        } else {
            meaningValueLabel.setText(radical.meaningEn());
            meaningEnLabel.setText("");
            toggleEnglishButton.setSelected(false);
        }
        updateEnglishMeaningVisibility();

        readingValueLabel.setText(radical.formattedJapaneseReading());
        applyMasteryButtonVisual(boundItem.status());

        String mnemonic = viLocale ? radical.mnemonicVi() : radical.mnemonicEn();
        mnemonicValueLabel.setText(mnemonic == null ? "" : mnemonic);

        refreshDynamicRadicalKanjiCount(radical, resetAllKanjiSection);

        long detailReqId = detailLoadSequence.incrementAndGet();
        if (kanjiLookupService.isOfflineDatasetLoaded()) {
            applyKanjiExtras(radical, computeKanjiExtras(radical), resetAllKanjiSection);
        } else {
            // Đẩy bước nạp JSON Jouyou Kanji và nét viết SVG sang luồng nền khi dữ liệu ngoại tuyến chưa ấm
            backgroundTaskExecutor.runAsync(
                    () -> {
                        kanjiLookupService.warmUpOfflineDatasets();
                        return computeKanjiExtras(radical);
                    },
                    extras -> {
                        if (disposed || detailReqId != detailLoadSequence.get()
                                || boundItem == null
                                || boundItem.radical().number() != radical.number()) {
                            return;
                        }
                        applyKanjiExtras(radical, extras, resetAllKanjiSection);
                    },
                    error -> LOGGER.warn(
                            "Failed to load offline kanji extras for radical #{}", radical.number(), error)
            );
        }
    }

    private RadicalKanjiExtras computeKanjiExtras(KangxiRadical radical) {
        Set<String> availableFormulas = new HashSet<>();
        List<RadicalFormula> formulas = radical.compositionFormulas();
        if (formulas != null) {
            int limit = Math.min(2, formulas.size());
            for (int i = 0; i < limit; i++) {
                String resultKanji = formulas.get(i).result();
                if (kanjiLookupService.hasOfflineKanji(resultKanji)) {
                    availableFormulas.add(resultKanji);
                }
            }
        }

        Set<String> availableExamples = new HashSet<>();
        List<String> examples = radical.exampleKanji();
        if (examples != null) {
            for (String kanji : examples) {
                if (kanjiLookupService.hasOfflineKanji(kanji)) {
                    availableExamples.add(kanji);
                }
            }
        }

        ResolvedStrokePaths resolved = resolveStrokePaths(radical);
        return new RadicalKanjiExtras(Set.copyOf(availableFormulas), Set.copyOf(availableExamples), resolved);
    }

    private void applyKanjiExtras(
            KangxiRadical radical,
            RadicalKanjiExtras extras,
            boolean resetAllKanjiSection
    ) {
        renderCompactFormulas(radical.compositionFormulas(), extras.availableFormulaKanji());
        renderExampleKanjiChips(radical.exampleKanji(), extras.availableExampleKanji());

        ResolvedStrokePaths resolved = extras.strokePaths();
        if (resetAllKanjiSection || strokeOrderView.getTotalStrokes() == 0) {
            strokeOrderView.setStrokePaths(resolved.paths());
        }
        strokeOrderView.setVariantNotice(resolved.variantFallback()
                ? localizationManager.get("radicals.stroke.variantNotice", resolved.glyph())
                : null);
    }

    private void updateEnglishMeaningVisibility() {
        boolean showToggle = isVietnameseLocale()
                && boundItem != null
                && boundItem.radical().meaningEn() != null
                && !boundItem.radical().meaningEn().isBlank();
        toggleEnglishButton.setVisible(showToggle);
        toggleEnglishButton.setManaged(showToggle);

        boolean showEnText = showToggle && toggleEnglishButton.isSelected();
        meaningEnLabel.setVisible(showEnText);
        meaningEnLabel.setManaged(showEnText);
    }

    private void renderVariantChips(List<String> variants) {
        variantsPane.getChildren().clear();
        boolean hasVariants = variants != null && !variants.isEmpty();
        variantsPane.setVisible(hasVariants);
        variantsPane.setManaged(hasVariants);
        if (!hasVariants) {
            return;
        }
        for (String variant : variants) {
            Label chip = new Label(variant);
            chip.getStyleClass().addAll("radical-variant-chip", "japanese-text");
            variantsPane.getChildren().add(chip);
        }
    }

    private void applyMasteryButtonVisual(RadicalMasteryStatus status) {
        RadicalMasteryStatus effective = status == null ? RadicalMasteryStatus.UNLEARNED : status;
        toggleLearnedButton.getStyleClass().removeAll(
                "radical-study-learned-btn-active",
                "radical-study-learned-btn-learning");
        switch (effective) {
            case MASTERED -> {
                toggleLearnedButton.setText(localizationManager.get("radicals.action.statusLearned"));
                toggleLearnedButton.getStyleClass().add("radical-study-learned-btn-active");
                toggleLearnedButton.setGraphic(VectorIconHelper.createIcon(Icon.CHECK, 13.0, "vector-icon-white"));
            }
            case LEARNING -> {
                toggleLearnedButton.setText(localizationManager.get("radicals.action.statusLearning"));
                toggleLearnedButton.getStyleClass().add("radical-study-learned-btn-learning");
                Region dot = new Region();
                dot.getStyleClass().addAll("radical-tile-dot", "radical-dot-learning");
                toggleLearnedButton.setGraphic(dot);
            }
            case UNLEARNED -> {
                toggleLearnedButton.setText(localizationManager.get("radicals.action.statusUnlearned"));
                Region dot = new Region();
                dot.getStyleClass().addAll("radical-tile-dot", "radical-dot-unlearned");
                toggleLearnedButton.setGraphic(dot);
            }
        }
        toggleLearnedButton.setContentDisplay(ContentDisplay.LEFT);
    }

    private void renderCompactFormulas(List<RadicalFormula> formulas, Set<String> availableFormulaKanji) {
        formulasPane.getChildren().clear();
        if (formulas == null || formulas.isEmpty()) {
            Label empty = new Label(localizationManager.get("radicals.anatomy.noFormulas"));
            empty.getStyleClass().add("screen-subtitle");
            empty.setWrapText(true);
            formulasPane.getChildren().add(empty);
            return;
        }
        int limit = Math.min(2, formulas.size());
        boolean viLocale = isVietnameseLocale();
        for (int i = 0; i < limit; i++) {
            RadicalFormula formula = formulas.get(i);
            Label exprLabel = new Label(formula.radical() + " + " + formula.other() + " =");
            exprLabel.getStyleClass().addAll("radical-formula-chip-expr", "japanese-text");
            exprLabel.setAlignment(Pos.CENTER_LEFT);
            exprLabel.setMinHeight(26.0);

            String resultMeaning = formula.localizedResultMeaning(viLocale);
            boolean availableOffline = availableFormulaKanji.contains(formula.result());

            Button resultBtn = new Button(formula.result());
            resultBtn.getStyleClass().addAll("radical-formula-chip-result", "japanese-text");
            resultBtn.setAlignment(Pos.CENTER);
            resultBtn.setMinHeight(26.0);
            resultBtn.setTooltip(new Tooltip(formula.localizedTooltip(viLocale)));
            if (availableOffline && onOpenKanji != null) {
                resultBtn.setOnAction(event -> onOpenKanji.accept(formula.result()));
                MotionHelper.installTactileFeedback(resultBtn);
            } else {
                resultBtn.setDisable(true);
            }

            Label meaningLbl = new Label(resultMeaning);
            meaningLbl.getStyleClass().add("radical-formula-chip-caption");
            meaningLbl.setAlignment(Pos.CENTER_LEFT);
            meaningLbl.setMinHeight(26.0);

            HBox chip = new HBox(7.0, exprLabel, resultBtn, meaningLbl);
            chip.setAlignment(Pos.CENTER_LEFT);
            chip.getStyleClass().add("radical-formula-chip");
            formulasPane.getChildren().add(chip);
        }
    }

    private void renderExampleKanjiChips(List<String> examples, Set<String> availableExampleKanji) {
        exampleKanjiPane.getChildren().clear();
        if (examples == null || examples.isEmpty()) {
            return;
        }
        for (String kanji : examples) {
            Button chip = new Button(kanji);
            chip.getStyleClass().addAll("radical-example-chip", "japanese-text");
            if (availableExampleKanji.contains(kanji) && onOpenKanji != null) {
                chip.setOnAction(event -> onOpenKanji.accept(kanji));
                MotionHelper.installTactileFeedback(chip);
            } else {
                chip.setDisable(true);
            }
            exampleKanjiPane.getChildren().add(chip);
        }
    }

    private void refreshDynamicRadicalKanjiCount(KangxiRadical radical, boolean forceReset) {
        if (forceReset || currentAllKanjiRadicalNumber != radical.number()) {
            currentAllKanjiRadicalNumber = radical.number();
            allKanjiExpanded = false;
            currentTotalKanjiCount = 0;
            allRadicalKanjiPane.getChildren().clear();
            allRadicalKanjiPane.setVisible(false);
            allRadicalKanjiPane.setManaged(false);
            showAllKanjiButton.setVisible(false);
            showAllKanjiButton.setManaged(false);

            long reqId = allKanjiSequence.incrementAndGet();
            List<String> glyphs = radical.allGlyphs();
            backgroundTaskExecutor.runAsync(
                    () -> kanjiLookupService.countKanjiByRadical(radical.number(), glyphs),
                    count -> {
                        if (disposed || reqId != allKanjiSequence.get()
                                || boundItem == null
                                || boundItem.radical().number() != radical.number()) {
                            return;
                        }
                        currentTotalKanjiCount = count;
                        updateShowAllKanjiButtonText();
                    },
                    error -> LOGGER.warn("Failed to count Jouyou Kanji for radical #{}", radical.number(), error)
            );
        } else {
            updateShowAllKanjiButtonText();
        }
    }

    private void toggleShowAllKanji() {
        if (boundItem == null || disposed) {
            return;
        }
        if (allKanjiExpanded) {
            allKanjiExpanded = false;
            allRadicalKanjiPane.setVisible(false);
            allRadicalKanjiPane.setManaged(false);
            updateShowAllKanjiButtonText();
            return;
        }

        allKanjiExpanded = true;
        updateShowAllKanjiButtonText();
        if (!allRadicalKanjiPane.getChildren().isEmpty()) {
            allRadicalKanjiPane.setVisible(true);
            allRadicalKanjiPane.setManaged(true);
            return;
        }

        KangxiRadical radical = boundItem.radical();
        long reqId = allKanjiSequence.incrementAndGet();
        List<String> glyphs = radical.allGlyphs();
        backgroundTaskExecutor.runAsync(
                () -> kanjiLookupService.findKanjiByRadical(radical.number(), glyphs, 500),
                kanjiList -> {
                    if (disposed || reqId != allKanjiSequence.get()
                            || boundItem == null
                            || boundItem.radical().number() != radical.number()) {
                        return;
                    }
                    allRadicalKanjiPane.getChildren().clear();
                    for (KanjiInfo info : kanjiList) {
                        Button chip = KanjiRadicalLinkChipHelper.createKanjiWithJlptChip(
                                info,
                                kanjiChar -> {
                                    if (onOpenKanji != null) {
                                        onOpenKanji.accept(kanjiChar);
                                    }
                                }
                        );
                        allRadicalKanjiPane.getChildren().add(chip);
                    }
                    boolean show = allKanjiExpanded && !kanjiList.isEmpty();
                    allRadicalKanjiPane.setVisible(show);
                    allRadicalKanjiPane.setManaged(show);
                },
                error -> LOGGER.warn("Failed to load Jouyou Kanji list for radical #{}", radical.number(), error)
        );
    }

    private void updateShowAllKanjiButtonText() {
        if (currentTotalKanjiCount <= 0) {
            showAllKanjiButton.setVisible(false);
            showAllKanjiButton.setManaged(false);
            return;
        }
        String key = allKanjiExpanded ? "radicals.study.hideAllKanji" : "radicals.study.showAllKanji";
        showAllKanjiButton.setText(localizationManager.get(key, currentTotalKanjiCount));
        showAllKanjiButton.setVisible(true);
        showAllKanjiButton.setManaged(true);
    }

    private ResolvedStrokePaths resolveStrokePaths(KangxiRadical radical) {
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

    private record RadicalKanjiExtras(
            Set<String> availableFormulaKanji,
            Set<String> availableExampleKanji,
            ResolvedStrokePaths strokePaths
    ) {
    }

    private boolean isVietnameseLocale() {
        Locale locale = localizationManager.getLocale();
        return locale == null || "vi".equalsIgnoreCase(locale.getLanguage());
    }

    private static void configureSingleLineHeight(Label label, double height) {
        label.setAlignment(Pos.CENTER_LEFT);
        label.setMinHeight(height);
        label.setPrefHeight(height);
        label.setMaxHeight(height);
    }
}
