package com.senkoje.presentation.controller;

import com.senkoje.application.dto.DeckPracticeSummary;
import com.senkoje.application.service.AppSettingsService;
import com.senkoje.application.service.CardService;
import com.senkoje.application.service.DeckService;
import com.senkoje.application.service.PracticeSessionService;
import com.senkoje.domain.model.Card;
import com.senkoje.domain.model.CardExample;
import com.senkoje.domain.model.CardMeaning;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.DeckSettings;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.practice.CardScope;
import com.senkoje.domain.practice.MasteryStatus;
import com.senkoje.domain.practice.PracticeCard;
import com.senkoje.domain.practice.PracticeMode;
import com.senkoje.domain.practice.PromptDirection;
import com.senkoje.domain.practice.TestConfig;
import com.senkoje.infrastructure.exporter.StudySheetExporter;
import com.senkoje.infrastructure.tts.TtsManager;
import com.senkoje.infrastructure.tts.TtsVoice;
import com.senkoje.presentation.i18n.LocalizationManager;
import com.senkoje.presentation.navigation.RefreshableView;
import com.senkoje.presentation.theme.MotionHelper;
import com.senkoje.presentation.theme.SakuraHoverEffectHelper;
import com.senkoje.presentation.theme.SmoothScrollHelper;
import com.senkoje.presentation.theme.ThemeManager;
import com.senkoje.presentation.theme.VectorIconHelper;
import com.senkoje.presentation.theme.VectorIconHelper.Icon;
import com.senkoje.presentation.util.BackgroundTaskExecutor;
import com.senkoje.presentation.util.DialogHelper;
import com.senkoje.presentation.view.MultiRowCardEditorDialog;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.collections.FXCollections;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Dialog;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.RowConstraints;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Window;
import javafx.util.StringConverter;

/**
 * Bộ điều khiển màn hình Chi tiết bộ thẻ (Deck Detail Hub) chuyên cho từng bộ thẻ đơn lẻ:
 * hiển thị điều hướng đường dẫn, các nút thao tác nhanh (Sửa hàng loạt, Thêm thẻ, Cài đặt),
 * dải ô khởi chạy 4 chế độ học cốt lõi (mở rộng sẵn sàng cho chế độ Ghép thẻ thứ 5),
 * thẻ ghi nhớ xem nhanh có lật mặt, phát âm TTS và gắn sao, cùng danh sách thuật ngữ
 * phân nhóm theo 4 trạng thái thành thạo thống nhất (Hợp đồng 1).
 */
public class DeckDetailController implements RefreshableView {

    /**
     * Bộ lọc danh sách thuật ngữ trong màn hình Chi tiết bộ thẻ.
     */
    public enum TermFilter {
        ALL,
        STARRED,
        UNSTUDIED,
        STILL_LEARNING,
        LEARN_COMPLETED,
        MASTERED
    }

    private static final int MAX_MODE_TILES_PER_ROW = 5;

    private static final List<MasteryStatus> GROUP_DISPLAY_ORDER = List.of(
            MasteryStatus.STILL_LEARNING,
            MasteryStatus.UNSTUDIED,
            MasteryStatus.LEARN_COMPLETED,
            MasteryStatus.MASTERED
    );

    private final DeckService deckService;
    private final CardService cardService;
    private final PracticeSessionService practiceSessionService;
    private final AppSettingsService appSettingsService;
    private final TtsManager ttsManager;
    private final LocalizationManager localizationManager;
    private final ThemeManager themeManager;
    private final BackgroundTaskExecutor backgroundTaskExecutor;
    private final Runnable onNavigateBackToDecks;
    private final BiConsumer<Long, PracticeMode> onOpenStudyMode;
    private Runnable onNavigateSettings;
    private Consumer<Long> onOpenDeckLeeches;

    private final ToggleGroup filterToggleGroup = new ToggleGroup();
    private final List<ModeTileHandle> modeTiles = new ArrayList<>();
    private final Set<Long> pendingStarCardIds = new HashSet<>();
    private final StudySheetExporter studySheetExporter = new StudySheetExporter();

    private final ChangeListener<Locale> localeListener = (obs, oldLocale, newLocale) -> updateAllLocalizedTexts();
    private final Consumer<TargetLanguage> learningLanguageListener = this::handleLearningLanguageChanged;

    private Long currentDeckId;
    private Deck currentDeck;
    private DeckPracticeSummary currentSummary;
    private List<DeckCardEntry> activeEntries = List.of();
    private List<DeckCardEntry> previewEntries = List.of();
    private TermFilter activeFilter = TermFilter.ALL;
    private int previewIndex = 0;
    private boolean previewFlipped = false;
    private boolean previewShuffled = false;
    private boolean previewMeaningFirst = false;
    private boolean ttsVoiceAvailable = false;
    private int currentLeechCount = 0;
    private long loadGeneration = 0L;
    private long ttsRequestGeneration = 0L;
    private boolean listenersAttached = false;

    private Label fsrsDueBadgeLabel;

    @FXML
    private VBox rootPane;
    @FXML
    private Button deckDetailBackButton;
    @FXML
    private Label deckDetailBreadcrumbCurrentLabel;
    @FXML
    private Label deckDetailTitleLabel;
    @FXML
    private Label deckDetailLevelPill;
    @FXML
    private Label deckDetailLanguagePill;
    @FXML
    private Label deckDetailCardCountLabel;
    @FXML
    private Button deckDetailLeechChip;
    @FXML
    private Label deckDetailDescriptionLabel;
    @FXML
    private Button deckDetailExportSheetButton;
    @FXML
    private Button deckDetailBulkEditButton;
    @FXML
    private Button deckDetailAddCardButton;
    @FXML
    private Button deckDetailSettingsButton;

    @FXML
    private ScrollPane deckDetailScrollPane;
    @FXML
    private VBox deckDetailContentBox;
    @FXML
    private GridPane modeLaunchStrip;

    @FXML
    private Label previewSectionTitleLabel;
    @FXML
    private Label previewStatusLabel;
    @FXML
    private VBox previewFlashcardPane;
    @FXML
    private Label previewSideBadge;
    @FXML
    private Label previewMasteryBadge;
    @FXML
    private Button previewTtsButton;
    @FXML
    private Button previewStarButton;
    @FXML
    private VBox previewBodyBox;
    @FXML
    private Label previewPrimaryLabel;
    @FXML
    private Label previewReadingLabel;
    @FXML
    private Label previewSecondaryLabel;
    @FXML
    private VBox previewEmptyBox;
    @FXML
    private Label previewEmptyTitleLabel;
    @FXML
    private Label previewEmptyDescriptionLabel;
    @FXML
    private Label previewFlipHintLabel;

    @FXML
    private Button previewFlipButton;
    @FXML
    private Button previewPrevButton;
    @FXML
    private Label previewCounterLabel;
    @FXML
    private Button previewNextButton;
    @FXML
    private ToggleButton previewShuffleButton;
    @FXML
    private ToggleButton previewFlipSideButton;

    @FXML
    private Label termsSectionTitleLabel;
    @FXML
    private Label deckDetailMatchCountLabel;
    @FXML
    private TextField deckDetailSearchField;
    @FXML
    private Button deckDetailClearSearchButton;
    @FXML
    private FlowPane masteryFilterBar;
    @FXML
    private ToggleButton filterAllPill;
    @FXML
    private ToggleButton filterStarredPill;
    @FXML
    private ToggleButton filterUnstudiedPill;
    @FXML
    private ToggleButton filterStillLearningPill;
    @FXML
    private ToggleButton filterLearnCompletedPill;
    @FXML
    private ToggleButton filterMasteredPill;
    @FXML
    private VBox termListEmptyBox;
    @FXML
    private Label termListEmptyTitleLabel;
    @FXML
    private Label termListEmptyDescriptionLabel;
    @FXML
    private VBox termListContainer;

    /**
     * Khởi tạo bộ điều khiển màn hình Chi tiết bộ thẻ với đầy đủ dịch vụ và hàm điều hướng.
     *
     * @param deckService dịch vụ quản lý bộ thẻ và cài đặt FSRS-6
     * @param cardService dịch vụ quản lý thẻ, nghĩa bổ sung, ví dụ và gắn sao
     * @param practiceSessionService dịch vụ tổng hợp 4 trạng thái thành thạo thống nhất
     * @param appSettingsService dịch vụ cài đặt ứng dụng (có thể null khi kiểm thử độc lập)
     * @param ttsManager trình điều phối phát âm TTS ngoại tuyến (có thể null)
     * @param localizationManager trình quản lý đa ngôn ngữ VI/EN
     * @param themeManager trình quản lý chủ đề Sáng/Tối
     * @param backgroundTaskExecutor bộ thực thi tác vụ nền ngoài luồng JavaFX
     * @param onNavigateBackToDecks hàm quay về Thư viện bộ thẻ (có thể null)
     * @param onOpenStudyMode hàm liên kết sâu vào Không gian ôn tập với (deckId, mode) (có thể null)
     */
    public DeckDetailController(
            DeckService deckService,
            CardService cardService,
            PracticeSessionService practiceSessionService,
            AppSettingsService appSettingsService,
            TtsManager ttsManager,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            Runnable onNavigateBackToDecks,
            BiConsumer<Long, PracticeMode> onOpenStudyMode
    ) {
        this.deckService = Objects.requireNonNull(deckService, "deckService must not be null");
        this.cardService = Objects.requireNonNull(cardService, "cardService must not be null");
        this.practiceSessionService = Objects.requireNonNull(
                practiceSessionService, "practiceSessionService must not be null");
        this.appSettingsService = appSettingsService;
        this.ttsManager = ttsManager;
        this.localizationManager = Objects.requireNonNull(
                localizationManager, "localizationManager must not be null");
        this.themeManager = Objects.requireNonNull(themeManager, "themeManager must not be null");
        this.backgroundTaskExecutor = Objects.requireNonNull(
                backgroundTaskExecutor, "backgroundTaskExecutor must not be null");
        this.onNavigateBackToDecks = onNavigateBackToDecks;
        this.onOpenStudyMode = onOpenStudyMode;
    }

    @FXML
    private void initialize() {
        configureHeaderIcons();
        configureModeLaunchStrip();
        configurePreviewControls();
        configureFilterAndSearchControls();
        SmoothScrollHelper.install(deckDetailScrollPane);
        SakuraHoverEffectHelper.installCursorGlow(previewFlashcardPane);

        // Quản lý vòng đời bộ lắng nghe đa ngôn ngữ, ngôn ngữ đang học và dừng TTS khi rời khỏi Scene
        rootPane.sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene != null) {
                attachLifecycleListeners();
                updateAllLocalizedTexts();
            } else {
                detachLifecycleListeners();
                stopTtsOffFxThread();
            }
        });
        if (rootPane.getScene() != null) {
            attachLifecycleListeners();
        }
        updateAllLocalizedTexts();
    }

    /**
     * Mở và nạp dữ liệu cho một bộ thẻ cụ thể, đồng thời đặt lại trạng thái lọc, tìm kiếm và xem nhanh.
     *
     * @param deckId mã bộ thẻ cần hiển thị
     */
    public void openDeck(long deckId) {
        stopTtsOffFxThread();
        this.currentDeckId = deckId;
        this.activeFilter = TermFilter.ALL;
        this.previewIndex = 0;
        this.previewFlipped = false;
        this.previewShuffled = false;
        this.previewMeaningFirst = false;
        if (previewShuffleButton != null) {
            previewShuffleButton.setSelected(false);
        }
        if (previewFlipSideButton != null) {
            previewFlipSideButton.setSelected(false);
        }
        if (deckDetailSearchField != null) {
            deckDetailSearchField.clear();
        }
        if (filterAllPill != null) {
            filterAllPill.setSelected(true);
        }
        clearTransientStatus();
        loadDeckDataAsync(deckId, null);
    }

    @Override
    public void refresh() {
        if (currentDeckId == null) {
            return;
        }
        Long preferredPreviewCardId = getCurrentPreviewCardId();
        loadDeckDataAsync(currentDeckId, preferredPreviewCardId);
    }

    /**
     * Đăng ký thêm một ô chế độ học mở rộng (ví dụ chế độ Ghép thẻ Match ở Giai đoạn 15)
     * vào dải khởi chạy {@code #modeLaunchStrip} và chia lại độ rộng cột đồng đều.
     *
     * @param mode chế độ luyện tập cần liên kết sâu
     * @param titleKey khóa bản địa hóa cho tiêu đề ô
     * @param subtitleKey khóa bản địa hóa cho mô tả ngắn của ô
     * @param icon biểu tượng vector đại diện
     * @param iconTintClass lớp CSS màu nét biểu tượng (có thể null)
     * @param badgeTintClass lớp CSS màu nền huy hiệu biểu tượng (có thể null)
     * @return nút ô chế độ vừa được gắn vào dải khởi chạy
     */
    public Button registerExtraModeTile(
            PracticeMode mode,
            String titleKey,
            String subtitleKey,
            Icon icon,
            String iconTintClass,
            String badgeTintClass
    ) {
        return registerExtraModeTile(mode, titleKey, subtitleKey, icon, iconTintClass, badgeTintClass, false);
    }

    /**
     * Đăng ký thêm một ô chế độ học mở rộng với tùy chọn cách ly riêng cho bộ thẻ tiếng Nhật (JA).
     *
     * @param mode chế độ luyện tập cần liên kết sâu
     * @param titleKey khóa bản địa hóa cho tiêu đề ô
     * @param subtitleKey khóa bản địa hóa cho mô tả ngắn của ô
     * @param icon biểu tượng vector đại diện
     * @param iconTintClass lớp CSS màu nét biểu tượng (có thể null)
     * @param badgeTintClass lớp CSS màu nền huy hiệu biểu tượng (có thể null)
     * @param japaneseOnly true nếu ô chế độ chỉ hiển thị cho bộ thẻ tiếng Nhật (ẩn hoàn toàn với bộ thẻ EN)
     * @return nút ô chế độ vừa được gắn vào dải khởi chạy
     */
    public Button registerExtraModeTile(
            PracticeMode mode,
            String titleKey,
            String subtitleKey,
            Icon icon,
            String iconTintClass,
            String badgeTintClass,
            boolean japaneseOnly
    ) {
        Objects.requireNonNull(mode, "mode must not be null");
        Objects.requireNonNull(titleKey, "titleKey must not be null");
        Objects.requireNonNull(subtitleKey, "subtitleKey must not be null");
        Objects.requireNonNull(icon, "icon must not be null");

        String tileId = "modeTileExtra" + mode.name() + "Button";
        ModeTileHandle handle = createModeTile(
                tileId,
                mode,
                titleKey,
                subtitleKey,
                icon,
                iconTintClass == null ? "vector-icon-accent" : iconTintClass,
                badgeTintClass == null ? "kpi-icon-sakura" : badgeTintClass,
                false,
                japaneseOnly
        );
        modeTiles.add(handle);
        rebuildModeLaunchStripLayout();
        updateModeTilesState();
        return handle.button();
    }

    /**
     * Gắn hành động điều hướng sang màn hình Cài đặt TTS khi ô Luyện nghe câu thiếu giọng đọc ngoại tuyến.
     *
     * @param onNavigateSettings hàm mở màn hình Cài đặt (có thể null)
     */
    public void setOnNavigateSettings(Runnable onNavigateSettings) {
        this.onNavigateSettings = onNavigateSettings;
        if (rootPane != null) {
            if (Platform.isFxApplicationThread()) {
                updateModeTilesState();
            } else {
                Platform.runLater(this::updateModeTilesState);
            }
        }
    }

    /**
     * Gắn hành động điều hướng sang Trình duyệt thẻ đã lọc sẵn các thẻ khó nhớ của bộ thẻ hiện tại.
     *
     * @param onOpenDeckLeeches hàm mở Trình duyệt thẻ theo mã bộ thẻ (có thể null)
     */
    public void setOnOpenDeckLeeches(Consumer<Long> onOpenDeckLeeches) {
        this.onOpenDeckLeeches = onOpenDeckLeeches;
    }

    /**
     * Trả về số lượng thẻ khó nhớ hiện có trong bộ thẻ (bao gồm cả thẻ tạm ngưng).
     *
     * @return số thẻ khó nhớ của bộ thẻ hiện tại
     */
    public int getCurrentLeechCount() {
        return currentLeechCount;
    }

    /**
     * Trả về bộ thẻ hiện đang được hiển thị (phục vụ kiểm thử giao diện và kiểm tra trạng thái).
     *
     * @return bộ thẻ hiện tại hoặc null nếu chưa nạp xong
     */
    public Deck getCurrentDeck() {
        return currentDeck;
    }

    /**
     * Trả về bản tóm tắt luyện tập hiện hành của bộ thẻ (bao gồm số thẻ đến hạn và 4 nhóm thành thạo).
     *
     * @return bản tóm tắt luyện tập hoặc null nếu chưa nạp xong
     */
    public DeckPracticeSummary getCurrentSummary() {
        return currentSummary;
    }

    /**
     * Kiểm tra thẻ ghi nhớ xem nhanh hiện đang lật sang mặt sau hay chưa.
     *
     * @return true nếu mặt sau đang được hiển thị
     */
    public boolean isPreviewFlipped() {
        return previewFlipped;
    }

    /**
     * Kiểm tra chế độ trộn ngẫu nhiên thẻ xem nhanh đang bật hay tắt.
     *
     * @return true nếu đang trộn thẻ xem nhanh
     */
    public boolean isPreviewShuffled() {
        return previewShuffled;
    }

    /**
     * Kiểm tra thẻ xem nhanh đang hiển thị Nghĩa trước hay Thuật ngữ trước.
     *
     * @return true nếu đang ở chế độ Nghĩa trước
     */
    public boolean isPreviewMeaningFirst() {
        return previewMeaningFirst;
    }

    /**
     * Trả về bộ lọc danh sách thuật ngữ đang kích hoạt.
     *
     * @return bộ lọc hiện hành
     */
    public TermFilter getActiveFilter() {
        return activeFilter;
    }

    /**
     * Trả về mã thẻ hiện đang hiển thị ở khung thẻ xem nhanh (hoặc null nếu bộ thẻ rỗng).
     *
     * @return mã thẻ đang xem nhanh hoặc null
     */
    public Long getCurrentPreviewCardId() {
        DeckCardEntry entry = getCurrentPreviewEntry();
        return entry == null ? null : entry.card().id();
    }

    /**
     * Trả về danh sách bất biến các mã thẻ đang hiển thị sau khi áp dụng bộ lọc và từ khóa tìm kiếm.
     *
     * @return danh sách mã thẻ khớp bộ lọc hiện tại
     */
    public List<Long> getVisibleFilteredCardIds() {
        return filterEntries(activeEntries).stream()
                .map(entry -> entry.card().id())
                .toList();
    }

    /**
     * Trả về số lượng ô chế độ học hiện có trên dải khởi chạy.
     *
     * @return số lượng ô trong {@code #modeLaunchStrip}
     */
    public int getModeTileCount() {
        return modeTiles.size();
    }

    @FXML
    public void handleBackToDecks() {
        stopTtsOffFxThread();
        if (onNavigateBackToDecks != null) {
            onNavigateBackToDecks.run();
        }
    }

    @FXML
    public void handleOpenDeckLeeches() {
        if (currentDeck == null || currentDeck.id() == null || onOpenDeckLeeches == null) {
            return;
        }
        stopTtsOffFxThread();
        onOpenDeckLeeches.accept(currentDeck.id());
    }

    @FXML
    public void handleExportStudySheet() {
        if (currentDeck == null || activeEntries.isEmpty()) {
            showTransientStatus(localizationManager.get("studySheet.error.noActiveCards"), false);
            return;
        }
        createExportStudySheetDialog().showAndWait().ifPresent(options -> {
            FileChooser chooser = new FileChooser();
            chooser.setTitle(localizationManager.get("studySheet.fileChooser.title"));
            if (options.format() == StudySheetExporter.Format.HTML) {
                chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(
                        localizationManager.get("studySheet.fileChooser.htmlFilter"), "*.html"));
            } else {
                chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(
                        localizationManager.get("studySheet.fileChooser.markdownFilter"), "*.md"));
            }
            String layoutSuffix = options.layout() == StudySheetExporter.Layout.PRACTICE_TEST
                    ? "test"
                    : "study_sheet";
            chooser.setInitialFileName(
                    sanitizeFileName(currentDeck.title()) + "_" + layoutSuffix + "." + options.format().fileExtension());

            File targetFile = chooser.showSaveDialog(getWindow());
            if (targetFile != null) {
                exportStudySheetToPath(options, targetFile.toPath(), null);
            }
        });
    }

    /**
     * Khởi tạo hộp thoại cấu hình xuất bảng ôn tập in ấn (bố cục, định dạng, phạm vi thẻ và số câu hỏi)
     * với chủ đề Sáng/Tối và nhãn bản địa hóa hiện hành, đồng thời hỗ trợ kiểm thử giao diện trực tiếp.
     *
     * @return đối tượng {@link Dialog} trả về {@link StudySheetExporter.Options} khi xác nhận
     */
    public Dialog<StudySheetExporter.Options> createExportStudySheetDialog() {
        Deck snapshotDeck = currentDeck;
        int activeCount = currentSummary != null ? currentSummary.totalActiveCount() : activeEntries.size();
        int starredCount = currentSummary != null ? currentSummary.starredCount() : countStarredEntries();

        Dialog<StudySheetExporter.Options> dialog = new Dialog<>();
        Window owner = getWindow();
        if (owner != null) {
            dialog.initOwner(owner);
        }
        dialog.setTitle(localizationManager.get("studySheet.dialog.title"));
        themeManager.applyTheme(dialog.getDialogPane());
        dialog.setOnShown(event -> MotionHelper.animateDialogOpen(dialog.getDialogPane()));
        dialog.getDialogPane().setMinWidth(500);
        dialog.getDialogPane().setPrefWidth(520);

        ButtonType confirmButtonType = new ButtonType(
                localizationManager.get("studySheet.dialog.confirmButton"), ButtonBar.ButtonData.OK_DONE);
        ButtonType cancelButtonType = new ButtonType(
                localizationManager.get("common.cancel"), ButtonBar.ButtonData.CANCEL_CLOSE);
        dialog.getDialogPane().getButtonTypes().setAll(confirmButtonType, cancelButtonType);

        Label subtitleLabel = new Label();
        subtitleLabel.setId("studySheetDialogSubtitleLabel");
        subtitleLabel.getStyleClass().add("study-sheet-dialog-subtitle");
        if (snapshotDeck != null) {
            subtitleLabel.setText(localizationManager.get(
                    "studySheet.dialog.subtitle", snapshotDeck.title(), snapshotDeck.targetLanguage().name()));
        }

        ComboBox<StudySheetExporter.Layout> layoutCombo = new ComboBox<>(FXCollections.observableArrayList(
                StudySheetExporter.Layout.GLOSSARY,
                StudySheetExporter.Layout.PRACTICE_TEST
        ));
        layoutCombo.setId("studySheetLayoutComboBox");
        layoutCombo.setMaxWidth(Double.MAX_VALUE);
        configureOptionComboBox(layoutCombo, layout -> localizationManager.get(
                layout == StudySheetExporter.Layout.PRACTICE_TEST
                        ? "studySheet.layout.practiceTest"
                        : "studySheet.layout.glossary"));
        layoutCombo.getSelectionModel().selectFirst();

        ComboBox<StudySheetExporter.Format> formatCombo = new ComboBox<>(FXCollections.observableArrayList(
                StudySheetExporter.Format.HTML,
                StudySheetExporter.Format.MARKDOWN
        ));
        formatCombo.setId("studySheetFormatComboBox");
        formatCombo.setMaxWidth(Double.MAX_VALUE);
        configureOptionComboBox(formatCombo, format -> localizationManager.get(
                format == StudySheetExporter.Format.MARKDOWN
                        ? "studySheet.format.markdown"
                        : "studySheet.format.html"));
        formatCombo.getSelectionModel().selectFirst();

        ComboBox<StudySheetExporter.Scope> scopeCombo = new ComboBox<>(FXCollections.observableArrayList(
                StudySheetExporter.Scope.ALL_ACTIVE,
                StudySheetExporter.Scope.STARRED_ONLY
        ));
        scopeCombo.setId("studySheetScopeComboBox");
        scopeCombo.setMaxWidth(Double.MAX_VALUE);
        configureOptionComboBox(scopeCombo, scope -> scope == StudySheetExporter.Scope.STARRED_ONLY
                ? localizationManager.get("studySheet.scope.starredWithCount", starredCount)
                : localizationManager.get("studySheet.scope.allWithCount", activeCount));
        scopeCombo.getSelectionModel().selectFirst();

        Label questionCountLabel = new Label(localizationManager.get("studySheet.field.questionCount"));
        questionCountLabel.setId("studySheetQuestionCountLabel");
        ComboBox<Integer> questionCountCombo = new ComboBox<>(FXCollections.observableArrayList(
                10, 20, TestConfig.ALL_QUESTIONS
        ));
        questionCountCombo.setId("studySheetQuestionCountComboBox");
        questionCountCombo.setMaxWidth(Double.MAX_VALUE);
        configureOptionComboBox(questionCountCombo, count -> count == TestConfig.ALL_QUESTIONS
                ? localizationManager.get("studySheet.questionCount.all", activeCount)
                : localizationManager.get("studySheet.questionCount.option", count));
        questionCountCombo.getSelectionModel().select(Integer.valueOf(TestConfig.ALL_QUESTIONS));

        Label hintLabel = new Label();
        hintLabel.setId("studySheetHintLabel");
        hintLabel.getStyleClass().add("study-sheet-dialog-hint");
        hintLabel.setWrapText(true);
        hintLabel.setMaxWidth(Double.MAX_VALUE);

        Label errorLabel = new Label();
        errorLabel.setId("studySheetDialogErrorLabel");
        errorLabel.getStyleClass().add("study-sheet-status-error");
        errorLabel.setWrapText(true);
        errorLabel.setVisible(false);
        errorLabel.setManaged(false);

        Runnable syncDynamicFields = () -> {
            StudySheetExporter.Layout selectedLayout = layoutCombo.getValue();
            boolean isTest = selectedLayout == StudySheetExporter.Layout.PRACTICE_TEST;
            questionCountLabel.setVisible(isTest);
            questionCountLabel.setManaged(isTest);
            questionCountCombo.setVisible(isTest);
            questionCountCombo.setManaged(isTest);

            if (isTest) {
                hintLabel.setText(localizationManager.get("studySheet.hint.practiceTest"));
            } else {
                boolean isEn = snapshotDeck != null && snapshotDeck.targetLanguage() == TargetLanguage.EN;
                hintLabel.setText(localizationManager.get(
                        isEn ? "studySheet.hint.glossaryEn" : "studySheet.hint.glossaryJa"));
            }

            boolean emptyStarred = scopeCombo.getValue() == StudySheetExporter.Scope.STARRED_ONLY && starredCount == 0;
            errorLabel.setText(emptyStarred ? localizationManager.get("studySheet.error.emptyScope") : "");
            errorLabel.setVisible(emptyStarred);
            errorLabel.setManaged(emptyStarred);
        };
        layoutCombo.valueProperty().addListener((obs, oldVal, newVal) -> syncDynamicFields.run());
        scopeCombo.valueProperty().addListener((obs, oldVal, newVal) -> syncDynamicFields.run());
        syncDynamicFields.run();

        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(10);
        grid.setPadding(new Insets(6, 0, 4, 0));
        // Cố định cột nhãn đủ chiều rộng ưu tiên để nhãn VI/EN không bị cắt dấu ba chấm
        ColumnConstraints labelColumn = new ColumnConstraints();
        labelColumn.setMinWidth(Region.USE_PREF_SIZE);
        labelColumn.setHgrow(Priority.NEVER);
        ColumnConstraints inputColumn = new ColumnConstraints();
        inputColumn.setHgrow(Priority.ALWAYS);
        inputColumn.setFillWidth(true);
        grid.getColumnConstraints().addAll(labelColumn, inputColumn);

        grid.add(new Label(localizationManager.get("studySheet.field.layout")), 0, 0);
        grid.add(layoutCombo, 1, 0);
        grid.add(new Label(localizationManager.get("studySheet.field.format")), 0, 1);
        grid.add(formatCombo, 1, 1);
        grid.add(new Label(localizationManager.get("studySheet.field.scope")), 0, 2);
        grid.add(scopeCombo, 1, 2);
        grid.add(questionCountLabel, 0, 3);
        grid.add(questionCountCombo, 1, 3);

        VBox content = new VBox(10, subtitleLabel, grid, hintLabel, errorLabel);
        content.getStyleClass().add("study-sheet-dialog-root");
        dialog.getDialogPane().setContent(content);
        MotionHelper.installSmoothDropdownsInSubtree(dialog.getDialogPane());

        Button confirmButton = (Button) dialog.getDialogPane().lookupButton(confirmButtonType);
        confirmButton.getStyleClass().add("primary-button");
        Button cancelButton = (Button) dialog.getDialogPane().lookupButton(cancelButtonType);
        cancelButton.getStyleClass().add("secondary-button");

        confirmButton.addEventFilter(ActionEvent.ACTION, event -> {
            if (scopeCombo.getValue() == StudySheetExporter.Scope.STARRED_ONLY && starredCount == 0) {
                errorLabel.setText(localizationManager.get("studySheet.error.emptyScope"));
                errorLabel.setVisible(true);
                errorLabel.setManaged(true);
                event.consume();
            }
        });

        dialog.setResultConverter(buttonType -> {
            if (buttonType != confirmButtonType) {
                return null;
            }
            int maxQuestions = questionCountCombo.getValue() != null
                    ? questionCountCombo.getValue()
                    : TestConfig.ALL_QUESTIONS;
            return new StudySheetExporter.Options(
                    formatCombo.getValue(),
                    layoutCombo.getValue(),
                    scopeCombo.getValue(),
                    localizationManager.getLocale(),
                    maxQuestions,
                    PromptDirection.TERM_TO_MEANING,
                    null,
                    null
            );
        });
        return dialog;
    }

    /**
     * Thực thi đọc dữ liệu thẻ từ SQLite và xuất bảng ôn tập ra tệp cục bộ hoàn toàn ngoài luồng JavaFX.
     *
     * @param options tùy chọn định dạng, bố cục và phạm vi thẻ
     * @param targetPath đường dẫn tệp đích
     * @param onCompleted hàm gọi lại tùy chọn trên luồng JavaFX sau khi xuất thành công (có thể null)
     */
    public void exportStudySheetToPath(
            StudySheetExporter.Options options,
            Path targetPath,
            Runnable onCompleted
    ) {
        if (currentDeck == null || currentDeck.id() == null) {
            return;
        }
        Objects.requireNonNull(options, "options must not be null");
        Objects.requireNonNull(targetPath, "targetPath must not be null");

        Deck snapshotDeck = currentDeck;
        String noActiveCardsMessage = localizationManager.get("studySheet.error.noActiveCards");
        String emptyScopeMessage = localizationManager.get("studySheet.error.emptyScope");
        if (deckDetailExportSheetButton != null) {
            deckDetailExportSheetButton.setDisable(true);
        }
        showTransientStatus(localizationManager.get("studySheet.status.exporting"), false);

        backgroundTaskExecutor.runAsync(
                () -> {
                    List<PracticeCard> activeCards = practiceSessionService.loadPracticeCards(
                            snapshotDeck.id(),
                            null,
                            CardScope.ALL_ACTIVE,
                            PracticeMode.FREE_FLASHCARD
                    );
                    List<PracticeCard> scoped = StudySheetExporter.filterByScope(activeCards, options.scope());
                    if (scoped.isEmpty()) {
                        throw new IllegalStateException(activeCards.isEmpty() ? noActiveCardsMessage : emptyScopeMessage);
                    }
                    return studySheetExporter.exportPracticeCards(snapshotDeck, activeCards, options, targetPath);
                },
                summary -> {
                    updateExportButtonState();
                    String fileName = summary.outputPath().getFileName() != null
                            ? summary.outputPath().getFileName().toString()
                            : summary.outputPath().toString();
                    showTransientStatus(
                            localizationManager.get(
                                    "studySheet.status.exportSuccess",
                                    summary.exportedCardCount(),
                                    fileName
                            ),
                            true
                    );
                    if (onCompleted != null) {
                        onCompleted.run();
                    }
                },
                error -> {
                    updateExportButtonState();
                    clearTransientStatus();
                    showError(error);
                }
        );
    }

    @FXML
    private void handleBulkEdit() {
        if (currentDeck == null) {
            return;
        }
        TargetLanguage activeLang = appSettingsService != null
                ? appSettingsService.getLearningLanguage()
                : currentDeck.targetLanguage();
        Deck snapshotDeck = currentDeck;
        backgroundTaskExecutor.runAsync(() -> {
            List<Deck> allDecks = deckService.listAllDecks();
            List<Deck> scoped = allDecks.stream()
                    .filter(item -> item.targetLanguage() == snapshotDeck.targetLanguage())
                    .toList();
            return scoped.isEmpty() ? List.of(snapshotDeck) : scoped;
        }, decks -> MultiRowCardEditorDialog.showAndWait(
                getWindow(),
                decks,
                snapshotDeck.id(),
                activeLang,
                cardService,
                localizationManager,
                themeManager,
                backgroundTaskExecutor
        ).ifPresent(createdCount -> {
            if (createdCount > 0) {
                refresh();
            }
        }), this::showError);
    }

    @FXML
    private void handleAddCard() {
        if (currentDeck == null) {
            return;
        }
        Deck snapshotDeck = currentDeck;
        CardEditorDialog.showAndWait(
                getWindow(),
                List.of(snapshotDeck),
                null,
                List.of(),
                List.of(),
                localizationManager,
                themeManager
        ).ifPresent(form -> backgroundTaskExecutor.runAsync(
                () -> cardService.createCard(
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
                ),
                created -> refresh(),
                this::showError
        ));
    }

    @FXML
    private void handleDeckSettings() {
        if (currentDeck == null) {
            return;
        }
        Deck snapshotDeck = currentDeck;
        backgroundTaskExecutor.runAsync(
                () -> deckService.getDeckSettings(snapshotDeck.id())
                        .orElse(DeckSettings.defaults(snapshotDeck.id())),
                currentSettings -> DeckSettingsDialog.showAndWait(
                        getWindow(), snapshotDeck, currentSettings, localizationManager, themeManager
                ).ifPresent(updatedSettings -> backgroundTaskExecutor.runAsync(
                        () -> deckService.updateDeckSettings(updatedSettings),
                        saved -> refresh(),
                        this::showError
                )),
                this::showError
        );
    }

    @FXML
    private void handlePreviewCardClicked(MouseEvent event) {
        if (event == null || event.getButton() != MouseButton.PRIMARY) {
            return;
        }
        if (isInsideInteractiveControl(event.getTarget(), previewFlashcardPane)) {
            return;
        }
        handlePreviewFlip();
    }

    @FXML
    public void handlePreviewFlip() {
        if (previewEntries.isEmpty()) {
            return;
        }
        previewFlipped = !previewFlipped;
        if (previewFlashcardPane != null && previewFlashcardPane.getScene() != null) {
            MotionHelper.animateFlashcardFlip(previewFlashcardPane, this::renderPreviewCardContent);
        } else {
            renderPreviewCardContent();
        }
    }

    @FXML
    public void handlePreviewPrev() {
        if (previewEntries.isEmpty() || previewIndex <= 0) {
            return;
        }
        previewIndex--;
        previewFlipped = false;
        MotionHelper.cancelAndReset(previewFlashcardPane);
        renderPreviewCard();
        MotionHelper.animateContentSwap(previewBodyBox);
    }

    @FXML
    public void handlePreviewNext() {
        if (previewEntries.isEmpty() || previewIndex >= previewEntries.size() - 1) {
            return;
        }
        previewIndex++;
        previewFlipped = false;
        MotionHelper.cancelAndReset(previewFlashcardPane);
        renderPreviewCard();
        MotionHelper.animateCardAdvance(previewBodyBox);
    }

    @FXML
    public void handlePreviewShuffleToggle() {
        if (activeEntries.isEmpty()) {
            previewShuffled = false;
            if (previewShuffleButton != null) {
                previewShuffleButton.setSelected(false);
            }
            return;
        }
        previewShuffled = previewShuffleButton != null && previewShuffleButton.isSelected();
        rebuildPreviewOrder(previewShuffled ? null : getCurrentPreviewCardId());
        previewFlipped = false;
        MotionHelper.cancelAndReset(previewFlashcardPane);
        renderPreviewCard();
    }

    @FXML
    public void handlePreviewFlipSideToggle() {
        previewMeaningFirst = previewFlipSideButton != null && previewFlipSideButton.isSelected();
        previewFlipped = false;
        updateFlipSideButtonText();
        MotionHelper.cancelAndReset(previewFlashcardPane);
        renderPreviewCard();
    }

    @FXML
    public void handlePreviewSpeak() {
        DeckCardEntry entry = getCurrentPreviewEntry();
        if (entry != null) {
            speakCardTerm(entry.card());
        }
    }

    @FXML
    public void handlePreviewToggleStar() {
        DeckCardEntry entry = getCurrentPreviewEntry();
        if (entry != null && entry.card().id() != null) {
            toggleCardStar(entry.card().id());
        }
    }

    @FXML
    private void handleClearSearch() {
        if (deckDetailSearchField != null) {
            deckDetailSearchField.clear();
            deckDetailSearchField.requestFocus();
        }
    }

    private void configureHeaderIcons() {
        deckDetailBackButton.setGraphic(VectorIconHelper.createIcon(Icon.CHEVRON_LEFT, 14.0));
        if (deckDetailExportSheetButton != null) {
            deckDetailExportSheetButton.setGraphic(VectorIconHelper.createIcon(Icon.DOWNLOAD, 14.0));
            MotionHelper.installTactileFeedback(deckDetailExportSheetButton);
        }
        deckDetailBulkEditButton.setGraphic(VectorIconHelper.createIcon(Icon.CARD_BROWSER, 14.0));
        deckDetailAddCardButton.setGraphic(VectorIconHelper.createIcon(Icon.PLUS, 14.0, "vector-icon-white"));
        deckDetailSettingsButton.setGraphic(VectorIconHelper.createIcon(Icon.SETTINGS, 14.0));
        if (deckDetailLeechChip != null) {
            MotionHelper.installTactileFeedback(deckDetailLeechChip);
        }
        MotionHelper.installTactileFeedback(deckDetailBackButton);
        MotionHelper.installTactileFeedback(deckDetailBulkEditButton);
        MotionHelper.installTactileFeedback(deckDetailAddCardButton);
        MotionHelper.installTactileFeedback(deckDetailSettingsButton);
    }

    private void configureModeLaunchStrip() {
        modeTiles.clear();
        modeTiles.add(createModeTile(
                "modeTileFsrsButton",
                null,
                "deckDetail.mode.fsrs.title",
                "deckDetail.mode.fsrs.subtitle",
                Icon.PLAY_SOLID,
                "vector-icon-sakura",
                "kpi-icon-sakura",
                true,
                false
        ));
        modeTiles.add(createModeTile(
                "modeTileFlashcardsButton",
                PracticeMode.FREE_FLASHCARD,
                "deckDetail.mode.flashcards.title",
                "deckDetail.mode.flashcards.subtitle",
                Icon.DECKS,
                "vector-icon-violet",
                "kpi-icon-violet",
                false,
                false
        ));
        modeTiles.add(createModeTile(
                "modeTileLearnButton",
                PracticeMode.LEARN,
                "deckDetail.mode.learn.title",
                "deckDetail.mode.learn.subtitle",
                Icon.SPARKLES,
                "vector-icon-emerald",
                "kpi-icon-emerald",
                false,
                false
        ));
        modeTiles.add(createModeTile(
                "modeTileTestButton",
                PracticeMode.TEST,
                "deckDetail.mode.test.title",
                "deckDetail.mode.test.subtitle",
                Icon.GRADUATION,
                "vector-icon-blue",
                "kpi-icon-blue",
                false,
                false
        ));
        rebuildModeLaunchStripLayout();
    }

    private ModeTileHandle createModeTile(
            String buttonId,
            PracticeMode mode,
            String titleKey,
            String subtitleKey,
            Icon icon,
            String iconTintClass,
            String badgeTintClass,
            boolean isFsrsTile,
            boolean japaneseOnly
    ) {
        StackPane iconBadge = VectorIconHelper.createKpiIconBadge(icon, badgeTintClass, iconTintClass);

        HBox topRow = new HBox(8, iconBadge);
        topRow.setAlignment(Pos.CENTER_LEFT);
        if (isFsrsTile) {
            Region spacer = new Region();
            HBox.setHgrow(spacer, Priority.ALWAYS);
            Label dueBadge = new Label();
            dueBadge.setId("modeTileFsrsDueBadge");
            dueBadge.getStyleClass().addAll("deck-detail-due-badge", "deck-detail-due-badge-zero");
            dueBadge.setMinWidth(Region.USE_PREF_SIZE);
            topRow.getChildren().addAll(spacer, dueBadge);
            this.fsrsDueBadgeLabel = dueBadge;
        }

        Label titleLabel = new Label();
        titleLabel.setId(buttonId + "Title");
        titleLabel.getStyleClass().add("deck-detail-mode-tile-title");
        titleLabel.setMinWidth(Region.USE_PREF_SIZE);

        Label subtitleLabel = new Label();
        subtitleLabel.setId(buttonId + "Subtitle");
        subtitleLabel.getStyleClass().add("deck-detail-mode-tile-subtitle");
        subtitleLabel.setWrapText(true);
        subtitleLabel.setMaxWidth(Double.MAX_VALUE);

        VBox content = new VBox(6, topRow, titleLabel, subtitleLabel);
        content.setAlignment(Pos.TOP_LEFT);
        content.setPrefWidth(165.0);
        content.setMaxWidth(Double.MAX_VALUE);

        Button tileButton = new Button();
        tileButton.setId(buttonId);
        tileButton.getStyleClass().add("deck-detail-mode-tile");
        if (isFsrsTile) {
            tileButton.getStyleClass().add("deck-detail-mode-tile-fsrs");
        }
        tileButton.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        tileButton.setGraphic(content);
        tileButton.setMaxWidth(Double.MAX_VALUE);
        tileButton.setMinHeight(104.0);
        tileButton.setPrefHeight(112.0);
        tileButton.setMaxHeight(128.0);
        tileButton.setOnAction(event -> handleLaunchStudyMode(mode));
        MotionHelper.installTactileFeedback(tileButton);
        SakuraHoverEffectHelper.installCursorGlow(tileButton);

        boolean requiresTtsVoice = mode == PracticeMode.LISTENING;
        Node cellNode = tileButton;
        Hyperlink settingsLink = null;
        if (requiresTtsVoice) {
            Hyperlink link = new Hyperlink();
            link.setId("modeTileListeningSettingsLink");
            link.getStyleClass().add("deck-detail-settings-link");
            link.setVisible(false);
            link.setManaged(false);
            link.setMaxWidth(Double.MAX_VALUE);
            link.setOnAction(event -> {
                stopTtsOffFxThread();
                if (onNavigateSettings != null) {
                    onNavigateSettings.run();
                }
            });
            VBox cellBox = new VBox(4, tileButton, link);
            cellBox.setMaxWidth(Double.MAX_VALUE);
            cellBox.setMaxHeight(Double.MAX_VALUE);
            VBox.setVgrow(tileButton, Priority.ALWAYS);
            cellNode = cellBox;
            settingsLink = link;
        }

        return new ModeTileHandle(
                mode,
                tileButton,
                cellNode,
                settingsLink,
                titleLabel,
                subtitleLabel,
                titleKey,
                subtitleKey,
                isFsrsTile,
                japaneseOnly,
                requiresTtsVoice
        );
    }

    private boolean isTileVisibleForCurrentDeck(ModeTileHandle handle) {
        if (!handle.japaneseOnly()) {
            return true;
        }
        TargetLanguage effectiveLanguage = currentDeck != null
                ? currentDeck.targetLanguage()
                : (appSettingsService != null ? appSettingsService.getLearningLanguage() : TargetLanguage.JA);
        return effectiveLanguage == TargetLanguage.JA;
    }

    private void rebuildModeLaunchStripLayout() {
        modeLaunchStrip.getChildren().clear();
        modeLaunchStrip.getColumnConstraints().clear();
        modeLaunchStrip.getRowConstraints().clear();
        if (modeTiles.isEmpty()) {
            return;
        }
        List<ModeTileHandle> visibleTiles = new ArrayList<>();
        for (ModeTileHandle handle : modeTiles) {
            boolean visible = isTileVisibleForCurrentDeck(handle);
            handle.cellNode().setVisible(visible);
            handle.cellNode().setManaged(visible);
            handle.button().setVisible(visible);
            handle.button().setManaged(visible);
            if (visible) {
                visibleTiles.add(handle);
            }
        }
        if (visibleTiles.isEmpty()) {
            return;
        }

        // Giữ tối đa 5 ô cốt lõi trên hàng đầu để đảm bảo độ rộng >= 175px ở 1280x720; các ô mở rộng nằm gọn ở hàng 2
        int primaryRowCount = Math.min(MAX_MODE_TILES_PER_ROW, visibleTiles.size());
        double percentWidth = 100.0 / primaryRowCount;
        RowConstraints primaryRow = new RowConstraints();
        primaryRow.setVgrow(Priority.NEVER);
        primaryRow.setFillHeight(true);
        modeLaunchStrip.getRowConstraints().add(primaryRow);

        for (int index = 0; index < primaryRowCount; index++) {
            ColumnConstraints col = new ColumnConstraints();
            col.setPercentWidth(percentWidth);
            col.setHgrow(Priority.ALWAYS);
            col.setFillWidth(true);
            modeLaunchStrip.getColumnConstraints().add(col);

            Node cellNode = visibleTiles.get(index).cellNode();
            GridPane.setHgrow(cellNode, Priority.ALWAYS);
            GridPane.setVgrow(cellNode, Priority.NEVER);
            GridPane.setFillWidth(cellNode, true);
            GridPane.setFillHeight(cellNode, true);
            modeLaunchStrip.add(cellNode, index, 0);
        }

        if (visibleTiles.size() > MAX_MODE_TILES_PER_ROW) {
            RowConstraints secondaryRow = new RowConstraints();
            secondaryRow.setVgrow(Priority.NEVER);
            secondaryRow.setFillHeight(true);
            modeLaunchStrip.getRowConstraints().add(secondaryRow);

            HBox extraRow = new HBox(12);
            extraRow.setAlignment(Pos.TOP_LEFT);
            extraRow.setMaxWidth(Double.MAX_VALUE);
            for (int index = MAX_MODE_TILES_PER_ROW; index < visibleTiles.size(); index++) {
                Node extraCell = visibleTiles.get(index).cellNode();
                if (extraCell instanceof Region region) {
                    region.setMaxWidth(Double.MAX_VALUE);
                }
                HBox.setHgrow(extraCell, Priority.ALWAYS);
                extraRow.getChildren().add(extraCell);
            }
            GridPane.setColumnSpan(extraRow, primaryRowCount);
            GridPane.setHgrow(extraRow, Priority.ALWAYS);
            GridPane.setVgrow(extraRow, Priority.NEVER);
            GridPane.setFillWidth(extraRow, true);
            modeLaunchStrip.add(extraRow, 0, 1);
        }
    }

    private void configurePreviewControls() {
        previewTtsButton.setGraphic(VectorIconHelper.createIcon(Icon.SPEAKER, 15.0));
        previewStarButton.setGraphic(VectorIconHelper.createIcon(Icon.STAR, 15.0, "study-star-icon-outline"));
        previewPrevButton.setGraphic(VectorIconHelper.createIcon(Icon.CHEVRON_LEFT, 15.0));
        previewNextButton.setGraphic(VectorIconHelper.createIcon(Icon.CHEVRON_RIGHT, 15.0));
        previewFlipButton.setGraphic(VectorIconHelper.createIcon(Icon.REFRESH, 14.0));
        previewShuffleButton.setGraphic(VectorIconHelper.createIcon(Icon.SHUFFLE, 14.0));
        previewFlipSideButton.setGraphic(VectorIconHelper.createIcon(Icon.IMPORT_EXPORT, 14.0));

        MotionHelper.installTactileFeedback(previewTtsButton);
        MotionHelper.installTactileFeedback(previewStarButton);
        MotionHelper.installTactileFeedback(previewPrevButton);
        MotionHelper.installTactileFeedback(previewNextButton);
        MotionHelper.installTactileFeedback(previewFlipButton);
        MotionHelper.installTactileFeedback(previewShuffleButton);
        MotionHelper.installTactileFeedback(previewFlipSideButton);
    }

    private void configureFilterAndSearchControls() {
        bindFilterPill(filterAllPill, TermFilter.ALL);
        bindFilterPill(filterStarredPill, TermFilter.STARRED);
        bindFilterPill(filterUnstudiedPill, TermFilter.UNSTUDIED);
        bindFilterPill(filterStillLearningPill, TermFilter.STILL_LEARNING);
        bindFilterPill(filterLearnCompletedPill, TermFilter.LEARN_COMPLETED);
        bindFilterPill(filterMasteredPill, TermFilter.MASTERED);
        filterStarredPill.setGraphic(VectorIconHelper.createIcon(Icon.STAR_SOLID, 12.0, "study-star-icon-filled"));
        filterAllPill.setSelected(true);

        // Giữ luôn có đúng 1 viên bộ lọc đang chọn khi người dùng nhấp lại vào bộ lọc hiện hành
        filterToggleGroup.selectedToggleProperty().addListener((obs, oldToggle, newToggle) -> {
            if (newToggle == null) {
                if (oldToggle != null) {
                    oldToggle.setSelected(true);
                }
                return;
            }
            Object userData = newToggle.getUserData();
            if (userData instanceof TermFilter filter) {
                activeFilter = filter;
                renderTermList();
            }
        });

        deckDetailClearSearchButton.setGraphic(VectorIconHelper.createIcon(Icon.CLEAR, 14.0));
        MotionHelper.installTactileFeedback(deckDetailClearSearchButton);
        deckDetailSearchField.textProperty().addListener((obs, oldVal, newVal) -> {
            boolean hasQuery = newVal != null && !newVal.isBlank();
            deckDetailClearSearchButton.setVisible(hasQuery);
            deckDetailClearSearchButton.setManaged(hasQuery);
            renderTermList();
        });
    }

    private void bindFilterPill(ToggleButton pill, TermFilter filter) {
        pill.setToggleGroup(filterToggleGroup);
        pill.setUserData(filter);
        MotionHelper.installTactileFeedback(pill);
    }

    private void attachLifecycleListeners() {
        if (listenersAttached) {
            return;
        }
        listenersAttached = true;
        localizationManager.localeProperty().addListener(localeListener);
        if (appSettingsService != null) {
            appSettingsService.addLearningLanguageListener(learningLanguageListener);
        }
    }

    private void detachLifecycleListeners() {
        if (!listenersAttached) {
            return;
        }
        listenersAttached = false;
        localizationManager.localeProperty().removeListener(localeListener);
        if (appSettingsService != null) {
            appSettingsService.removeLearningLanguageListener(learningLanguageListener);
        }
    }

    private void handleLearningLanguageChanged(TargetLanguage newLanguage) {
        Platform.runLater(() -> {
            if (!listenersAttached || currentDeck == null || newLanguage == null) {
                return;
            }
            // Cách ly nghiêm JA/EN: nếu người dùng đổi ngôn ngữ học không khớp bộ thẻ hiện tại thì quay về danh sách bộ thẻ
            if (currentDeck.targetLanguage() != newLanguage) {
                handleBackToDecks();
            }
        });
    }

    private void loadDeckDataAsync(long deckId, Long preferredPreviewCardId) {
        long generation = ++loadGeneration;
        backgroundTaskExecutor.runAsync(() -> {
            Optional<Deck> deckOpt = deckService.getDeck(deckId);
            if (deckOpt.isEmpty()) {
                return null;
            }
            Deck deck = deckOpt.get();
            boolean hasVoice = false;
            if (ttsManager != null) {
                List<TtsVoice> voices = ttsManager.listActiveVoices(deck.targetLanguage());
                hasVoice = voices != null && !voices.isEmpty();
            }
            DeckPracticeSummary summary = practiceSessionService.loadDeckPracticeSummary(deckId);
            int leechCount = cardService.countLeechesByDeck(deckId);
            List<Card> cards = cardService.listCardsByDeck(deckId);
            List<DeckCardEntry> active = new ArrayList<>();
            for (Card card : cards) {
                if (card == null || card.id() == null || card.suspended()) {
                    continue;
                }
                MasteryStatus status = summary.masteryByCardId()
                        .getOrDefault(card.id(), MasteryStatus.UNSTUDIED);
                active.add(new DeckCardEntry(card, status));
            }
            return new LoadedDeckSnapshot(deck, summary, List.copyOf(active), hasVoice, leechCount);
        }, snapshot -> {
            if (generation != loadGeneration) {
                return;
            }
            if (snapshot == null) {
                handleBackToDecks();
                return;
            }
            applyLoadedSnapshot(snapshot, preferredPreviewCardId);
        }, this::showError);
    }

    private void applyLoadedSnapshot(LoadedDeckSnapshot snapshot, Long preferredPreviewCardId) {
        this.currentDeck = snapshot.deck();
        this.currentSummary = snapshot.summary();
        this.activeEntries = new ArrayList<>(snapshot.activeEntries());
        this.ttsVoiceAvailable = snapshot.ttsVoiceAvailable();
        this.currentLeechCount = snapshot.leechCount();

        rebuildPreviewOrder(preferredPreviewCardId);
        renderHeader();
        rebuildModeLaunchStripLayout();
        updateModeTilesState();
        updateSearchPrompt();
        updateFilterPillLabels();
        renderPreviewCard();
        renderTermList();
    }

    private void rebuildPreviewOrder(Long preferredCardId) {
        if (activeEntries.isEmpty()) {
            previewEntries = List.of();
            previewIndex = 0;
            previewFlipped = false;
            return;
        }
        List<DeckCardEntry> ordered = new ArrayList<>(activeEntries);
        if (previewShuffled && ordered.size() > 1) {
            List<Long> beforeOrder = ordered.stream().map(e -> e.card().id()).toList();
            Collections.shuffle(ordered);
            List<Long> afterOrder = ordered.stream().map(e -> e.card().id()).toList();
            // Đảm bảo thứ tự sau khi trộn luôn thay đổi rõ rệt ngay cả với bộ thẻ nhỏ (2-3 thẻ)
            if (beforeOrder.equals(afterOrder)) {
                Collections.rotate(ordered, 1);
            }
        }
        previewEntries = ordered;
        if (preferredCardId != null) {
            int foundIndex = findIndexByCardId(previewEntries, preferredCardId);
            previewIndex = foundIndex >= 0 ? foundIndex : Math.min(previewIndex, previewEntries.size() - 1);
        } else {
            previewIndex = 0;
        }
    }

    private void renderHeader() {
        if (currentDeck == null) {
            deckDetailBreadcrumbCurrentLabel.setText("");
            deckDetailTitleLabel.setText("");
            deckDetailLevelPill.setVisible(false);
            deckDetailLevelPill.setManaged(false);
            deckDetailLanguagePill.setVisible(false);
            deckDetailLanguagePill.setManaged(false);
            deckDetailCardCountLabel.setText("");
            if (deckDetailLeechChip != null) {
                deckDetailLeechChip.setVisible(false);
                deckDetailLeechChip.setManaged(false);
            }
            deckDetailDescriptionLabel.setVisible(false);
            deckDetailDescriptionLabel.setManaged(false);
            updateExportButtonState();
            return;
        }
        deckDetailBreadcrumbCurrentLabel.setText(currentDeck.title());
        deckDetailTitleLabel.setText(currentDeck.title());

        String levelText = formatDeckLevelPill(currentDeck);
        boolean hasLevel = !levelText.isBlank();
        deckDetailLevelPill.setText(levelText);
        deckDetailLevelPill.setVisible(hasLevel);
        deckDetailLevelPill.setManaged(hasLevel);

        deckDetailLanguagePill.setText(currentDeck.targetLanguage().name());
        deckDetailLanguagePill.setVisible(true);
        deckDetailLanguagePill.setManaged(true);

        int activeCount = currentSummary == null ? activeEntries.size() : currentSummary.totalActiveCount();
        deckDetailCardCountLabel.setText(localizationManager.get("deckDetail.cardCount", activeCount));

        if (deckDetailLeechChip != null) {
            boolean hasLeeches = currentLeechCount > 0;
            deckDetailLeechChip.setVisible(hasLeeches);
            deckDetailLeechChip.setManaged(hasLeeches);
            if (hasLeeches) {
                deckDetailLeechChip.setText(currentLeechCount == 1
                        ? localizationManager.get("leech.deckDetail.chipSingular")
                        : localizationManager.get("leech.deckDetail.chip", currentLeechCount));
                deckDetailLeechChip.setTooltip(new Tooltip(
                        localizationManager.get("leech.deckDetail.chipTooltip")));
            }
        }

        String description = currentDeck.description();
        boolean hasDescription = description != null && !description.isBlank();
        deckDetailDescriptionLabel.setText(hasDescription ? description.trim() : "");
        deckDetailDescriptionLabel.setVisible(hasDescription);
        deckDetailDescriptionLabel.setManaged(hasDescription);
        updateExportButtonState();
    }

    private void updateExportButtonState() {
        if (deckDetailExportSheetButton != null) {
            boolean hasActiveCards = currentDeck != null && !activeEntries.isEmpty();
            deckDetailExportSheetButton.setDisable(!hasActiveCards);
        }
    }

    private String formatDeckLevelPill(Deck deck) {
        ProficiencyLevel level = deck.level();
        if (level == null) {
            return "";
        }
        // Cách ly ngôn ngữ JA/EN: chỉ gắn tiền tố JLPT cho bộ thẻ tiếng Nhật và CEFR cho chuẩn CEFR
        if (deck.targetLanguage() == TargetLanguage.JA && level.isJlpt()) {
            return "JLPT " + level.code();
        }
        if (level.isCefr()) {
            return "CEFR " + level.code();
        }
        return level.code();
    }

    private void updateModeTilesState() {
        int activeCount = currentSummary == null ? activeEntries.size() : currentSummary.totalActiveCount();
        int dueCount = currentSummary == null ? 0 : currentSummary.fsrsDueCount();
        boolean hasCards = activeCount > 0 && currentDeck != null;

        if (fsrsDueBadgeLabel != null) {
            fsrsDueBadgeLabel.setText(localizationManager.get("deckDetail.mode.fsrs.dueBadge", dueCount));
            fsrsDueBadgeLabel.getStyleClass().removeAll("deck-detail-due-badge-active", "deck-detail-due-badge-zero");
            fsrsDueBadgeLabel.getStyleClass().add(
                    dueCount > 0 ? "deck-detail-due-badge-active" : "deck-detail-due-badge-zero");
        }

        String emptyTooltipText = localizationManager.get("deckDetail.empty.noCardsModeTooltip");
        for (ModeTileHandle handle : modeTiles) {
            String title = localizationManager.get(handle.titleKey());
            String subtitle = localizationManager.get(handle.subtitleKey());
            handle.titleLabel().setText(title);
            handle.button().setAccessibleText(title);

            if (handle.requiresTtsVoice() && currentDeck != null && !ttsVoiceAvailable) {
                String reason = localizationManager.get(
                        "listening.tts.noVoiceTileReason", currentDeck.targetLanguage().name());
                handle.subtitleLabel().setText(reason);
                handle.button().setDisable(true);
                if (!handle.button().getStyleClass().contains("deck-detail-mode-tile-tts-disabled")) {
                    handle.button().getStyleClass().add("deck-detail-mode-tile-tts-disabled");
                }
                handle.button().setTooltip(new Tooltip(reason));
                if (handle.settingsLink() != null) {
                    handle.settingsLink().setText(localizationManager.get("listening.tts.openSettingsLink"));
                    boolean showLink = onNavigateSettings != null;
                    handle.settingsLink().setVisible(showLink);
                    handle.settingsLink().setManaged(showLink);
                }
                continue;
            }

            handle.button().getStyleClass().remove("deck-detail-mode-tile-tts-disabled");
            handle.subtitleLabel().setText(subtitle);
            handle.button().setDisable(!hasCards);
            handle.button().setTooltip(hasCards ? null : new Tooltip(emptyTooltipText));
            if (handle.settingsLink() != null) {
                handle.settingsLink().setVisible(false);
                handle.settingsLink().setManaged(false);
            }
        }
    }

    private void handleLaunchStudyMode(PracticeMode mode) {
        if (currentDeck == null || currentDeck.id() == null || onOpenStudyMode == null) {
            return;
        }
        stopTtsOffFxThread();
        onOpenStudyMode.accept(currentDeck.id(), mode);
    }

    private void renderPreviewCard() {
        boolean empty = previewEntries.isEmpty();
        previewBodyBox.setVisible(!empty);
        previewBodyBox.setManaged(!empty);
        previewEmptyBox.setVisible(empty);
        previewEmptyBox.setManaged(empty);
        previewSideBadge.setVisible(!empty);
        previewSideBadge.setManaged(!empty);
        previewMasteryBadge.setVisible(!empty);
        previewMasteryBadge.setManaged(!empty);
        previewFlipHintLabel.setVisible(!empty);
        previewFlipHintLabel.setManaged(!empty);

        previewTtsButton.setDisable(empty || ttsManager == null);
        previewStarButton.setDisable(empty);
        previewFlipButton.setDisable(empty);
        previewShuffleButton.setDisable(activeEntries.size() <= 1);
        previewFlipSideButton.setDisable(empty);

        if (empty) {
            previewCounterLabel.setText("0 / 0");
            previewPrevButton.setDisable(true);
            previewNextButton.setDisable(true);
            previewFlashcardPane.getStyleClass().remove("deck-detail-preview-card-flipped");
            updateStarIconButton(previewStarButton, false);
            return;
        }

        previewIndex = Math.max(0, Math.min(previewIndex, previewEntries.size() - 1));
        previewCounterLabel.setText((previewIndex + 1) + " / " + previewEntries.size());
        previewPrevButton.setDisable(previewIndex <= 0);
        previewNextButton.setDisable(previewIndex >= previewEntries.size() - 1);
        renderPreviewCardContent();
    }

    private void renderPreviewCardContent() {
        DeckCardEntry entry = getCurrentPreviewEntry();
        if (entry == null) {
            return;
        }
        Card card = entry.card();
        boolean showingTermAsPrimary = (!previewMeaningFirst && !previewFlipped)
                || (previewMeaningFirst && previewFlipped);

        previewFlashcardPane.getStyleClass().remove("deck-detail-preview-card-flipped");
        if (previewFlipped) {
            previewFlashcardPane.getStyleClass().add("deck-detail-preview-card-flipped");
        }

        previewSideBadge.setText(localizationManager.get(
                showingTermAsPrimary ? "deckDetail.preview.side.term" : "deckDetail.preview.side.meaning"));
        applyMasteryBadge(previewMasteryBadge, entry.masteryStatus());
        updateStarIconButton(previewStarButton, card.starred());
        previewStarButton.setDisable(pendingStarCardIds.contains(card.id()));

        previewPrimaryLabel.getStyleClass().removeAll("deck-detail-preview-term", "deck-detail-preview-meaning");
        if (showingTermAsPrimary) {
            previewPrimaryLabel.getStyleClass().add("deck-detail-preview-term");
            previewPrimaryLabel.setText(card.term());
        } else {
            previewPrimaryLabel.getStyleClass().add("deck-detail-preview-meaning");
            previewPrimaryLabel.setText(card.meaning());
        }

        // Quy tắc bắt buộc: cách đọc/IPA luôn bị ẩn ở mặt trước và chỉ hiện sau khi lật sang mặt sau
        String reading = card.reading() == null ? "" : card.reading().trim();
        boolean showReading = previewFlipped && !reading.isEmpty();
        previewReadingLabel.setText(showReading ? reading : "");
        previewReadingLabel.setVisible(showReading);
        previewReadingLabel.setManaged(showReading);

        if (previewFlipped) {
            String contextText = previewMeaningFirst ? card.meaning() : card.term();
            String pos = card.partOfSpeech() == null ? "" : card.partOfSpeech().trim();
            String secondary = pos.isEmpty() ? contextText : contextText + "  -  " + pos;
            previewSecondaryLabel.setText(secondary);
            previewSecondaryLabel.setVisible(true);
            previewSecondaryLabel.setManaged(true);
        } else {
            previewSecondaryLabel.setText("");
            previewSecondaryLabel.setVisible(false);
            previewSecondaryLabel.setManaged(false);
        }

        previewFlipHintLabel.setText(localizationManager.get(
                previewFlipped ? "deckDetail.preview.hint.clickToFront" : "deckDetail.preview.hint.clickToFlip"));
    }

    private void updateFilterPillLabels() {
        int total = currentSummary == null ? activeEntries.size() : currentSummary.totalActiveCount();
        int starred = currentSummary == null ? 0 : currentSummary.starredCount();
        int unstudied = currentSummary == null ? 0 : currentSummary.unstudiedCount();
        int stillLearning = currentSummary == null ? 0 : currentSummary.stillLearningCount();
        int learnCompleted = currentSummary == null ? 0 : currentSummary.learnCompletedCount();
        int mastered = currentSummary == null ? 0 : currentSummary.masteredCount();

        filterAllPill.setText(localizationManager.get("deckDetail.filter.all", total));
        filterStarredPill.setText(localizationManager.get("deckDetail.filter.starred", starred));
        filterUnstudiedPill.setText(localizationManager.get("deckDetail.filter.unstudied", unstudied));
        filterStillLearningPill.setText(localizationManager.get("deckDetail.filter.stillLearning", stillLearning));
        filterLearnCompletedPill.setText(localizationManager.get("deckDetail.filter.learnCompleted", learnCompleted));
        filterMasteredPill.setText(localizationManager.get("deckDetail.filter.mastered", mastered));
    }

    private void renderTermList() {
        List<DeckCardEntry> filtered = filterEntries(activeEntries);
        int total = activeEntries.size();
        deckDetailMatchCountLabel.setText(localizationManager.get(
                "deckDetail.terms.showingCount", filtered.size(), total));

        termListContainer.getChildren().clear();
        boolean empty = filtered.isEmpty();
        termListEmptyBox.setVisible(empty);
        termListEmptyBox.setManaged(empty);
        termListContainer.setVisible(!empty);
        termListContainer.setManaged(!empty);
        if (empty) {
            return;
        }

        // Nhóm danh sách thuật ngữ theo 4 trạng thái thành thạo thống nhất (Hợp đồng 1)
        Map<MasteryStatus, List<DeckCardEntry>> grouped = new EnumMap<>(MasteryStatus.class);
        for (MasteryStatus status : GROUP_DISPLAY_ORDER) {
            grouped.put(status, new ArrayList<>());
        }
        for (DeckCardEntry entry : filtered) {
            grouped.get(entry.masteryStatus()).add(entry);
        }

        for (MasteryStatus status : GROUP_DISPLAY_ORDER) {
            List<DeckCardEntry> groupEntries = grouped.get(status);
            if (groupEntries == null || groupEntries.isEmpty()) {
                continue;
            }
            VBox groupSection = new VBox(8);
            groupSection.setId("masteryGroup-" + status.name());
            groupSection.getChildren().add(createGroupHeaderNode(status, groupEntries.size()));
            for (DeckCardEntry entry : groupEntries) {
                groupSection.getChildren().add(createTermRowNode(entry));
            }
            termListContainer.getChildren().add(groupSection);
        }
    }

    private HBox createGroupHeaderNode(MasteryStatus status, int count) {
        Region dot = new Region();
        dot.getStyleClass().addAll("deck-detail-group-dot", masteryDotStyleClass(status));

        Label titleLabel = new Label(localizationManager.get(masteryGroupKey(status)));
        titleLabel.getStyleClass().add("deck-detail-group-title");

        Label countBadge = new Label(Integer.toString(count));
        countBadge.getStyleClass().addAll("deck-detail-mastery-badge", masteryBadgeStyleClass(status));

        HBox header = new HBox(8, dot, titleLabel, countBadge);
        header.getStyleClass().add("deck-detail-group-header");
        header.setAlignment(Pos.CENTER_LEFT);
        return header;
    }

    private HBox createTermRowNode(DeckCardEntry entry) {
        Card card = entry.card();
        long cardId = card.id();

        Label termLabel = new Label(card.term());
        termLabel.getStyleClass().add("deck-detail-row-term");
        termLabel.setWrapText(true);

        VBox termCol = new VBox(3, termLabel);
        termCol.setPrefWidth(220);
        termCol.setMinWidth(160);
        String reading = card.reading() == null ? "" : card.reading().trim();
        if (!reading.isEmpty()) {
            Label readingLabel = new Label(reading);
            readingLabel.getStyleClass().add("deck-detail-row-reading");
            readingLabel.setWrapText(true);
            termCol.getChildren().add(readingLabel);
        }

        Region divider = new Region();
        divider.getStyleClass().add("deck-detail-row-divider");

        Label meaningLabel = new Label(card.meaning());
        meaningLabel.getStyleClass().add("deck-detail-row-meaning");
        meaningLabel.setWrapText(true);

        VBox meaningCol = new VBox(3, meaningLabel);
        HBox.setHgrow(meaningCol, Priority.ALWAYS);
        String partOfSpeech = card.partOfSpeech() == null ? "" : card.partOfSpeech().trim();
        if (!partOfSpeech.isEmpty()) {
            Label posLabel = new Label(partOfSpeech);
            posLabel.getStyleClass().add("muted-label");
            meaningCol.getChildren().add(posLabel);
        }

        Label statusBadge = new Label();
        statusBadge.setId("termRowStatusBadge-" + cardId);
        statusBadge.setMinWidth(Region.USE_PREF_SIZE);
        applyMasteryBadge(statusBadge, entry.masteryStatus());

        Button starButton = new Button();
        starButton.setId("termRowStarButton-" + cardId);
        starButton.getStyleClass().add("deck-detail-icon-btn");
        updateStarIconButton(starButton, card.starred());
        starButton.setDisable(pendingStarCardIds.contains(cardId));
        starButton.setOnAction(event -> toggleCardStar(cardId));
        MotionHelper.installTactileFeedback(starButton);

        Button ttsButton = new Button();
        ttsButton.setId("termRowTtsButton-" + cardId);
        ttsButton.getStyleClass().add("deck-detail-icon-btn");
        ttsButton.setGraphic(VectorIconHelper.createIcon(Icon.SPEAKER, 14.0));
        ttsButton.setTooltip(new Tooltip(localizationManager.get("deckDetail.action.listenTooltip")));
        ttsButton.setDisable(ttsManager == null);
        ttsButton.setOnAction(event -> speakCardTerm(card));
        MotionHelper.installTactileFeedback(ttsButton);

        Button editButton = new Button();
        editButton.setId("termRowEditButton-" + cardId);
        editButton.getStyleClass().add("deck-detail-icon-btn");
        editButton.setGraphic(VectorIconHelper.createIcon(Icon.EDIT, 14.0));
        editButton.setTooltip(new Tooltip(localizationManager.get("deckDetail.action.editCard")));
        editButton.setOnAction(event -> handleEditCard(card));
        MotionHelper.installTactileFeedback(editButton);

        HBox actionsBox = new HBox(6, starButton, ttsButton, editButton);
        actionsBox.setAlignment(Pos.CENTER_RIGHT);
        actionsBox.setMinWidth(Region.USE_PREF_SIZE);

        HBox row = new HBox(12, termCol, divider, meaningCol, statusBadge, actionsBox);
        row.setId("termRow-" + cardId);
        row.getStyleClass().add("deck-detail-term-row");
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    private void handleEditCard(Card card) {
        if (currentDeck == null || card == null || card.id() == null) {
            return;
        }
        Deck snapshotDeck = currentDeck;
        backgroundTaskExecutor.runAsync(() -> new EditableCardDetails(
                card,
                cardService.getMeanings(card.id()),
                cardService.getExamples(card.id())
        ), details -> CardEditorDialog.showAndWait(
                getWindow(),
                List.of(snapshotDeck),
                details.card(),
                details.meanings(),
                details.examples(),
                localizationManager,
                themeManager
        ).ifPresent(form -> backgroundTaskExecutor.runAsyncVoid(() -> {
            cardService.editCard(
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
        }, this::refresh, this::showError)), this::showError);
    }

    private void toggleCardStar(long cardId) {
        if (pendingStarCardIds.contains(cardId)) {
            return;
        }
        int entryIdx = findIndexByCardId(activeEntries, cardId);
        if (entryIdx < 0) {
            return;
        }
        DeckCardEntry existing = activeEntries.get(entryIdx);
        boolean previousStarred = existing.card().starred();
        boolean nextStarred = !previousStarred;

        // Cập nhật lạc quan đồng bộ cả thẻ xem nhanh, danh sách thuật ngữ và bộ đếm bộ lọc Gắn sao
        pendingStarCardIds.add(cardId);
        applyInMemoryStarChange(cardId, nextStarred);

        backgroundTaskExecutor.runAsync(
                () -> cardService.setStarred(cardId, nextStarred),
                updated -> {
                    pendingStarCardIds.remove(cardId);
                    if (!Boolean.TRUE.equals(updated)) {
                        applyInMemoryStarChange(cardId, previousStarred);
                    } else {
                        renderPreviewCardContent();
                        renderTermList();
                    }
                },
                error -> {
                    pendingStarCardIds.remove(cardId);
                    applyInMemoryStarChange(cardId, previousStarred);
                    showError(error);
                }
        );
    }

    private void applyInMemoryStarChange(long cardId, boolean starred) {
        List<DeckCardEntry> updatedActive = new ArrayList<>(activeEntries.size());
        int starredCount = 0;
        for (DeckCardEntry entry : activeEntries) {
            DeckCardEntry nextEntry = Objects.equals(entry.card().id(), cardId)
                    ? new DeckCardEntry(entry.card().withStarred(starred), entry.masteryStatus())
                    : entry;
            if (nextEntry.card().starred()) {
                starredCount++;
            }
            updatedActive.add(nextEntry);
        }
        this.activeEntries = updatedActive;

        List<DeckCardEntry> updatedPreview = new ArrayList<>(previewEntries.size());
        for (DeckCardEntry entry : previewEntries) {
            updatedPreview.add(Objects.equals(entry.card().id(), cardId)
                    ? new DeckCardEntry(entry.card().withStarred(starred), entry.masteryStatus())
                    : entry);
        }
        this.previewEntries = updatedPreview;

        if (currentSummary != null) {
            this.currentSummary = new DeckPracticeSummary(
                    currentSummary.deckId(),
                    currentSummary.totalActiveCount(),
                    starredCount,
                    currentSummary.fsrsDueCount(),
                    currentSummary.unstudiedCount(),
                    currentSummary.stillLearningCount(),
                    currentSummary.learnCompletedCount(),
                    currentSummary.masteredCount(),
                    new LinkedHashMap<>(currentSummary.masteryByCardId())
            );
        }

        updateFilterPillLabels();
        renderPreviewCardContent();
        renderTermList();
    }

    private void speakCardTerm(Card card) {
        if (ttsManager == null || card == null || currentDeck == null) {
            return;
        }
        String text = card.term();
        if (text == null || text.isBlank()) {
            return;
        }
        TargetLanguage language = currentDeck.targetLanguage();
        long generation = ++ttsRequestGeneration;
        clearTransientStatus();
        backgroundTaskExecutor.runAsync(
                () -> {
                    ttsManager.stop();
                    return ttsManager.speak(text, language);
                },
                result -> {
                    if (generation != ttsRequestGeneration) {
                        return;
                    }
                    if (result != null && !result.succeeded() && !result.cancelled()
                            && result.statusCode() != null && !result.statusCode().isBlank()) {
                        showTransientStatus(localizationManager.get(result.statusCode()));
                    }
                },
                error -> {
                    if (generation == ttsRequestGeneration) {
                        showTransientStatus(localizationManager.get("tts.status.failed"));
                    }
                }
        );
    }

    private void stopTtsOffFxThread() {
        ttsRequestGeneration++;
        if (ttsManager != null) {
            backgroundTaskExecutor.submitFireAndForget(ttsManager::stop);
        }
    }

    private List<DeckCardEntry> filterEntries(List<DeckCardEntry> source) {
        if (source == null || source.isEmpty()) {
            return List.of();
        }
        String rawQuery = deckDetailSearchField == null ? "" : deckDetailSearchField.getText();
        String query = rawQuery == null ? "" : rawQuery.trim().toLowerCase(Locale.ROOT);

        List<DeckCardEntry> result = new ArrayList<>();
        for (DeckCardEntry entry : source) {
            if (!matchesFilter(entry, activeFilter)) {
                continue;
            }
            if (!query.isEmpty() && !matchesSearch(entry.card(), query)) {
                continue;
            }
            result.add(entry);
        }
        return result;
    }

    private boolean matchesFilter(DeckCardEntry entry, TermFilter filter) {
        return switch (filter) {
            case ALL -> true;
            case STARRED -> entry.card().starred();
            case UNSTUDIED -> entry.masteryStatus() == MasteryStatus.UNSTUDIED;
            case STILL_LEARNING -> entry.masteryStatus() == MasteryStatus.STILL_LEARNING;
            case LEARN_COMPLETED -> entry.masteryStatus() == MasteryStatus.LEARN_COMPLETED;
            case MASTERED -> entry.masteryStatus() == MasteryStatus.MASTERED;
        };
    }

    private boolean matchesSearch(Card card, String normalizedQuery) {
        return containsIgnoreCase(card.term(), normalizedQuery)
                || containsIgnoreCase(card.reading(), normalizedQuery)
                || containsIgnoreCase(card.meaning(), normalizedQuery)
                || containsIgnoreCase(card.partOfSpeech(), normalizedQuery)
                || containsIgnoreCase(card.notes(), normalizedQuery);
    }

    private boolean containsIgnoreCase(String field, String normalizedQuery) {
        return field != null && field.toLowerCase(Locale.ROOT).contains(normalizedQuery);
    }

    private void updateAllLocalizedTexts() {
        deckDetailBackButton.setText(localizationManager.get("deckDetail.breadcrumb.decks"));
        if (deckDetailExportSheetButton != null) {
            deckDetailExportSheetButton.setText(localizationManager.get("studySheet.button.exportCompact"));
            deckDetailExportSheetButton.setTooltip(new Tooltip(
                    localizationManager.get("studySheet.button.exportTooltip")));
        }
        deckDetailBulkEditButton.setText(localizationManager.get("deckDetail.action.bulkEdit"));
        deckDetailAddCardButton.setText(localizationManager.get("deckDetail.action.addCard"));
        deckDetailSettingsButton.setText(localizationManager.get("deckDetail.action.settings"));

        previewSectionTitleLabel.setText(localizationManager.get("deckDetail.preview.sectionTitle"));
        previewEmptyTitleLabel.setText(localizationManager.get("deckDetail.preview.emptyTitle"));
        previewEmptyDescriptionLabel.setText(localizationManager.get("deckDetail.preview.emptyDescription"));
        previewFlipButton.setText(localizationManager.get("deckDetail.preview.action.flip"));
        previewShuffleButton.setText(localizationManager.get("deckDetail.preview.action.shuffle"));
        updateFlipSideButtonText();

        previewTtsButton.setTooltip(new Tooltip(localizationManager.get("deckDetail.action.listenTooltip")));
        previewPrevButton.setTooltip(new Tooltip(localizationManager.get("deckDetail.preview.action.prevTooltip")));
        previewNextButton.setTooltip(new Tooltip(localizationManager.get("deckDetail.preview.action.nextTooltip")));

        termsSectionTitleLabel.setText(localizationManager.get("deckDetail.terms.sectionTitle"));
        deckDetailClearSearchButton.setTooltip(new Tooltip(localizationManager.get("deckDetail.action.clearSearch")));
        termListEmptyTitleLabel.setText(localizationManager.get("deckDetail.terms.emptyTitle"));
        termListEmptyDescriptionLabel.setText(localizationManager.get("deckDetail.terms.emptyDescription"));

        updateSearchPrompt();
        renderHeader();
        updateModeTilesState();
        updateFilterPillLabels();
        renderPreviewCard();
        renderTermList();
    }

    private void updateSearchPrompt() {
        TargetLanguage language = currentDeck != null
                ? currentDeck.targetLanguage()
                : (appSettingsService != null ? appSettingsService.getLearningLanguage() : TargetLanguage.JA);
        String key = language == TargetLanguage.EN
                ? "deckDetail.terms.searchPromptEn"
                : "deckDetail.terms.searchPromptJa";
        deckDetailSearchField.setPromptText(localizationManager.get(key));
    }

    private void updateFlipSideButtonText() {
        previewFlipSideButton.setText(localizationManager.get(
                previewMeaningFirst
                        ? "deckDetail.preview.action.meaningFirst"
                        : "deckDetail.preview.action.termFirst"));
    }

    private void updateStarIconButton(Button button, boolean starred) {
        button.getStyleClass().remove("deck-detail-icon-btn-starred");
        if (starred) {
            button.getStyleClass().add("deck-detail-icon-btn-starred");
            button.setGraphic(VectorIconHelper.createIcon(Icon.STAR_SOLID, 15.0, "study-star-icon-filled"));
            button.setTooltip(new Tooltip(localizationManager.get("deckDetail.action.unstarTooltip")));
        } else {
            button.setGraphic(VectorIconHelper.createIcon(Icon.STAR, 15.0, "study-star-icon-outline"));
            button.setTooltip(new Tooltip(localizationManager.get("deckDetail.action.starTooltip")));
        }
    }

    private void applyMasteryBadge(Label badge, MasteryStatus status) {
        badge.getStyleClass().removeAll(
                "deck-detail-mastery-mastered",
                "deck-detail-mastery-learned",
                "deck-detail-mastery-learning",
                "deck-detail-mastery-unstudied"
        );
        badge.getStyleClass().add(masteryBadgeStyleClass(status));
        badge.setText(localizationManager.get(masteryBadgeKey(status)));
    }

    private String masteryBadgeStyleClass(MasteryStatus status) {
        return switch (status) {
            case MASTERED -> "deck-detail-mastery-mastered";
            case LEARN_COMPLETED -> "deck-detail-mastery-learned";
            case STILL_LEARNING -> "deck-detail-mastery-learning";
            case UNSTUDIED -> "deck-detail-mastery-unstudied";
        };
    }

    private String masteryDotStyleClass(MasteryStatus status) {
        return switch (status) {
            case MASTERED -> "deck-detail-dot-mastered";
            case LEARN_COMPLETED -> "deck-detail-dot-learned";
            case STILL_LEARNING -> "deck-detail-dot-learning";
            case UNSTUDIED -> "deck-detail-dot-unstudied";
        };
    }

    private String masteryBadgeKey(MasteryStatus status) {
        return switch (status) {
            case MASTERED -> "deckDetail.badge.mastered";
            case LEARN_COMPLETED -> "deckDetail.badge.learnCompleted";
            case STILL_LEARNING -> "deckDetail.badge.stillLearning";
            case UNSTUDIED -> "deckDetail.badge.unstudied";
        };
    }

    private String masteryGroupKey(MasteryStatus status) {
        return switch (status) {
            case MASTERED -> "deckDetail.group.mastered";
            case LEARN_COMPLETED -> "deckDetail.group.learnCompleted";
            case STILL_LEARNING -> "deckDetail.group.stillLearning";
            case UNSTUDIED -> "deckDetail.group.unstudied";
        };
    }

    private DeckCardEntry getCurrentPreviewEntry() {
        if (previewEntries.isEmpty() || previewIndex < 0 || previewIndex >= previewEntries.size()) {
            return null;
        }
        return previewEntries.get(previewIndex);
    }

    private int findIndexByCardId(List<DeckCardEntry> entries, long cardId) {
        for (int index = 0; index < entries.size(); index++) {
            if (Objects.equals(entries.get(index).card().id(), cardId)) {
                return index;
            }
        }
        return -1;
    }

    private boolean isInsideInteractiveControl(Object target, Node boundary) {
        if (!(target instanceof Node node)) {
            return false;
        }
        Node cursor = node;
        while (cursor != null && cursor != boundary) {
            if (cursor instanceof ButtonBase) {
                return true;
            }
            cursor = cursor.getParent();
        }
        return false;
    }

    private void showTransientStatus(String message) {
        showTransientStatus(message, false);
    }

    private void showTransientStatus(String message, boolean successHighlight) {
        if (previewStatusLabel == null) {
            return;
        }
        boolean visible = message != null && !message.isBlank();
        previewStatusLabel.getStyleClass().remove("study-sheet-status-success");
        if (visible && successHighlight) {
            previewStatusLabel.getStyleClass().add("study-sheet-status-success");
        }
        previewStatusLabel.setText(visible ? message : "");
        previewStatusLabel.setVisible(visible);
        previewStatusLabel.setManaged(visible);
    }

    private void clearTransientStatus() {
        showTransientStatus(null, false);
    }

    private int countStarredEntries() {
        int count = 0;
        for (DeckCardEntry entry : activeEntries) {
            if (entry.card().starred()) {
                count++;
            }
        }
        return count;
    }

    private <T> void configureOptionComboBox(ComboBox<T> comboBox, java.util.function.Function<T, String> labeler) {
        StringConverter<T> converter = new StringConverter<>() {
            @Override
            public String toString(T value) {
                return value == null ? "" : labeler.apply(value);
            }

            @Override
            public T fromString(String text) {
                return null;
            }
        };
        comboBox.setConverter(converter);
        comboBox.setButtonCell(createComboCell(converter));
        comboBox.setCellFactory(listView -> createComboCell(converter));
    }

    private <T> ListCell<T> createComboCell(StringConverter<T> converter) {
        return new ListCell<>() {
            @Override
            protected void updateItem(T item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : converter.toString(item));
            }
        };
    }

    private static String sanitizeFileName(String name) {
        if (name == null || name.isBlank()) {
            return "deck";
        }
        return name.replaceAll("[^a-zA-Z0-9._-]", "_");
    }

    private Window getWindow() {
        return rootPane != null && rootPane.getScene() != null ? rootPane.getScene().getWindow() : null;
    }

    private void showError(Throwable error) {
        String message = error == null || error.getMessage() == null
                ? localizationManager.get("common.error")
                : error.getMessage();
        DialogHelper.showError(getWindow(), message, localizationManager, themeManager);
    }

    private record ModeTileHandle(
            PracticeMode mode,
            Button button,
            Node cellNode,
            Hyperlink settingsLink,
            Label titleLabel,
            Label subtitleLabel,
            String titleKey,
            String subtitleKey,
            boolean fsrsTile,
            boolean japaneseOnly,
            boolean requiresTtsVoice
    ) {
    }

    private record DeckCardEntry(Card card, MasteryStatus masteryStatus) {
    }

    private record LoadedDeckSnapshot(
            Deck deck,
            DeckPracticeSummary summary,
            List<DeckCardEntry> activeEntries,
            boolean ttsVoiceAvailable,
            int leechCount
    ) {
    }

    private record EditableCardDetails(
            Card card,
            List<CardMeaning> meanings,
            List<CardExample> examples
    ) {
    }
}
