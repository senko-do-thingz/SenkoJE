package com.senkoje.presentation.view;

import com.senkoje.application.service.CardService;
import com.senkoje.application.service.DeckService;
import com.senkoje.application.service.DictionaryLookupService;
import com.senkoje.application.service.KanjiLookupService;
import com.senkoje.application.service.RadicalService;
import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.DictionaryEntry;
import com.senkoje.domain.model.KanjiDataSource;
import com.senkoje.domain.model.KanjiInfo;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.infrastructure.tts.TtsManager;
import com.senkoje.presentation.component.KanjiRadicalLinkChipHelper;
import com.senkoje.presentation.component.KanjiStrokeOrderView;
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
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.geometry.VPos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Separator;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Hộp thoại tái sử dụng hiển thị thông tin chi tiết một chữ Hán (Kanji) song ngữ Việt/Anh,
 * hỗ trợ cả Chế độ tối/sáng và thực hiện mọi tra cứu bất đồng bộ qua BackgroundTaskExecutor.
 * Đồng thời cung cấp thành phần tạo dải nút chip Kanji có thể nhấp để tích hợp vào các màn hình.
 */
public final class KanjiDetailDialog {

    public static final double DIALOG_PREF_WIDTH = 640.0;
    public static final double DIALOG_PREF_HEIGHT = 680.0;
    public static final double DIALOG_MIN_WIDTH = 480.0;
    public static final double DIALOG_MIN_HEIGHT = 460.0;
    public static final String DIALOG_PANE_STYLE_CLASS = "kanji-detail-dialog-pane";

    private static final Logger LOGGER = LoggerFactory.getLogger(KanjiDetailDialog.class);
    private static final double CASCADE_OFFSET_PX = 28.0;
    private static final Color DARK_CANVAS_FILL = Color.web("#12101B");
    private static final Color LIGHT_CANVAS_FILL = Color.web("#FAF7FB");
    private static final Map<String, KanjiDialogHandle> OPEN_DIALOGS = new LinkedHashMap<>();

    private KanjiDetailDialog() {
    }

    /**
     * Mở hộp thoại chi tiết chữ Hán cho một ký tự Kanji cụ thể.
     *
     * @param owner cửa sổ cha (có thể null)
     * @param kanjiChar ký tự chữ Hán cần tra cứu
     * @param kanjiLookupService dịch vụ tra cứu Kanji ưu tiên ngoại tuyến
     * @param localizationManager trình quản lý đa ngôn ngữ
     * @param themeManager trình quản lý chủ đề Dark/Light
     * @param backgroundTaskExecutor bộ thực thi tác vụ nền
     */
    public static void show(
            Window owner,
            String kanjiChar,
            KanjiLookupService kanjiLookupService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor
    ) {
        show(owner, kanjiChar, kanjiLookupService, localizationManager, themeManager, backgroundTaskExecutor, null);
    }

    /**
     * Mở cửa sổ chi tiết chữ Hán ở chế độ không khóa cửa sổ chính (non-modal multi-window).
     * Nếu chữ Hán đã có cửa sổ đang mở, tự động đưa cửa sổ đó lên phía trước thay vì tạo bản sao;
     * nếu là chữ Hán mới, mở cửa sổ riêng biệt lệch bậc gọn gàng để đối chiếu song song.
     */
    public static void show(
            Window owner,
            String kanjiChar,
            KanjiLookupService kanjiLookupService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            DictionaryLookupService dictionaryLookupService
    ) {
        show(owner, kanjiChar, kanjiLookupService, localizationManager, themeManager,
                backgroundTaskExecutor, dictionaryLookupService, null, null);
    }

    /**
     * Mở cửa sổ chi tiết chữ Hán ở chế độ không khóa cửa sổ chính (non-modal multi-window),
     * hỗ trợ chip bộ thủ Khang Hi có thể nhấp để mở {@link RadicalDetailWindow} và phát âm bộ thủ qua TTS.
     */
    public static void show(
            Window owner,
            String kanjiChar,
            KanjiLookupService kanjiLookupService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            DictionaryLookupService dictionaryLookupService,
            RadicalService radicalService,
            TtsManager ttsManager
    ) {
        show(owner, kanjiChar, kanjiLookupService, localizationManager, themeManager,
                backgroundTaskExecutor, dictionaryLookupService, radicalService, ttsManager, null, null);
    }

    /**
     * Mở cửa sổ chi tiết chữ Hán đầy đủ tính năng: thứ tự nét, bảng luyện viết, chip bộ thủ hai chiều,
     * nút Thêm vào bộ thẻ FSRS-6 và hàng từ vựng ví dụ tương tác có TTS.
     */
    public static void show(
            Window owner,
            String kanjiChar,
            KanjiLookupService kanjiLookupService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            DictionaryLookupService dictionaryLookupService,
            RadicalService radicalService,
            TtsManager ttsManager,
            DeckService deckService,
            CardService cardService
    ) {
        if (kanjiChar == null || kanjiChar.isBlank()) {
            return;
        }
        String trimmedKanji = kanjiChar.trim();
        KanjiDialogHandle existing = OPEN_DIALOGS.get(trimmedKanji);
        if (existing != null && existing.dialog().isShowing()) {
            bringDialogToFront(existing.dialog());
            return;
        }
        OPEN_DIALOGS.remove(trimmedKanji);

        int cascadeIndex = OPEN_DIALOGS.size();
        Window anchorWindow = findLastOpenWindow(owner);

        KanjiDialogHandle handle = createDialog(
                owner,
                trimmedKanji,
                kanjiLookupService,
                localizationManager,
                themeManager,
                backgroundTaskExecutor,
                dictionaryLookupService,
                radicalService,
                ttsManager,
                deckService,
                cardService
        );
        if (handle == null) {
            return;
        }

        OPEN_DIALOGS.put(trimmedKanji, handle);
        if (cascadeIndex > 0) {
            applyCascadePosition(handle.dialog(), anchorWindow, cascadeIndex);
        }
        handle.dialog().show();
    }

    /**
     * Trả về số lượng cửa sổ chi tiết chữ Hán đang mở đồng thời.
     *
     * @return số cửa sổ Kanji đang hiển thị trong bộ theo dõi
     */
    public static int getOpenDialogCount() {
        return OPEN_DIALOGS.size();
    }

    /**
     * Tra cứu thực thể cửa sổ chi tiết chữ Hán đang mở theo ký tự Kanji.
     *
     * @param kanjiChar ký tự chữ Hán cần tra cứu
     * @return tay cầm cửa sổ đang mở nếu tồn tại
     */
    public static Optional<KanjiDialogHandle> getOpenDialog(String kanjiChar) {
        if (kanjiChar == null || kanjiChar.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(OPEN_DIALOGS.get(kanjiChar.trim()));
    }

    /**
     * Đóng sạch toàn bộ cửa sổ chi tiết chữ Hán đang mở (thuận tiện cho dọn dẹp kiểm thử hoặc thoát ứng dụng).
     */
    public static void closeAllOpenDialogs() {
        List<KanjiDialogHandle> snapshot = new ArrayList<>(OPEN_DIALOGS.values());
        OPEN_DIALOGS.clear();
        for (KanjiDialogHandle handle : snapshot) {
            handle.content().strokeOrderView().stopAnimation();
            if (handle.dialog().isShowing()) {
                handle.dialog().close();
            }
        }
    }

    /**
     * Khởi tạo hộp thoại chi tiết chữ Hán hoàn chỉnh có hỗ trợ thay đổi kích thước và cuộn dọc
     * nhưng chưa gọi showAndWait() (thuận tiện cho kiểm thử hộp thoại thực tế).
     */
    public static KanjiDialogHandle createDialog(
            Window owner,
            String kanjiChar,
            KanjiLookupService kanjiLookupService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor
    ) {
        return createDialog(
                owner, kanjiChar, kanjiLookupService, localizationManager, themeManager, backgroundTaskExecutor, null);
    }

    /**
     * Khởi tạo hộp thoại chi tiết chữ Hán kèm dịch vụ từ điển ngoại tuyến tùy chọn để hiển thị từ vựng ví dụ.
     */
    public static KanjiDialogHandle createDialog(
            Window owner,
            String kanjiChar,
            KanjiLookupService kanjiLookupService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            DictionaryLookupService dictionaryLookupService
    ) {
        return createDialog(
                owner, kanjiChar, kanjiLookupService, localizationManager, themeManager,
                backgroundTaskExecutor, dictionaryLookupService, null, null);
    }

    /**
     * Khởi tạo hộp thoại chi tiết chữ Hán kèm dịch vụ từ điển, bộ thủ Khang Hi và TTS tùy chọn.
     */
    public static KanjiDialogHandle createDialog(
            Window owner,
            String kanjiChar,
            KanjiLookupService kanjiLookupService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            DictionaryLookupService dictionaryLookupService,
            RadicalService radicalService,
            TtsManager ttsManager
    ) {
        return createDialog(
                owner, kanjiChar, kanjiLookupService, localizationManager, themeManager,
                backgroundTaskExecutor, dictionaryLookupService, radicalService, ttsManager, null, null);
    }

    /**
     * Khởi tạo hộp thoại chi tiết chữ Hán kèm dịch vụ từ điển, bộ thủ Khang Hi, TTS và Thêm vào bộ thẻ.
     */
    public static KanjiDialogHandle createDialog(
            Window owner,
            String kanjiChar,
            KanjiLookupService kanjiLookupService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            DictionaryLookupService dictionaryLookupService,
            RadicalService radicalService,
            TtsManager ttsManager,
            DeckService deckService,
            CardService cardService
    ) {
        Objects.requireNonNull(kanjiLookupService, "kanjiLookupService must not be null");
        Objects.requireNonNull(localizationManager, "localizationManager must not be null");
        Objects.requireNonNull(themeManager, "themeManager must not be null");
        Objects.requireNonNull(backgroundTaskExecutor, "backgroundTaskExecutor must not be null");

        if (kanjiChar == null || kanjiChar.isBlank()) {
            return null;
        }
        String trimmedKanji = kanjiChar.trim();

        Dialog<Void> dialog = new Dialog<>();
        dialog.setTitle(localizationManager.get("kanji.dialog.title", trimmedKanji));
        dialog.setResizable(true);
        // Không gọi initOwner để mỗi cửa sổ Kanji là cửa sổ độc lập có nút Thu nhỏ (-) và thẻ phụ riêng trên thanh tác vụ
        dialog.initModality(Modality.NONE);

        DialogPane dialogPane = dialog.getDialogPane();
        if (!dialogPane.getStyleClass().contains(DIALOG_PANE_STYLE_CLASS)) {
            dialogPane.getStyleClass().add(DIALOG_PANE_STYLE_CLASS);
        }
        themeManager.applyTheme(dialogPane);

        // Đồng bộ ngay màu nền Scene và biểu tượng ứng dụng để tránh nháy trắng khi mở cửa sổ mới
        Runnable syncSceneAndIcons = () -> {
            Scene dialogScene = dialogPane.getScene();
            if (dialogScene != null) {
                dialogScene.setFill(resolveThemeCanvasFill(themeManager));
                if (dialogScene.getWindow() instanceof Stage stage) {
                    AppIconHelper.applyAppIcons(stage);
                }
            }
        };
        dialogPane.sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene != null) {
                newScene.setFill(resolveThemeCanvasFill(themeManager));
                newScene.windowProperty().addListener((wObs, oldWin, newWin) -> {
                    if (newWin instanceof Stage stage) {
                        AppIconHelper.applyAppIcons(stage);
                    }
                });
                syncSceneAndIcons.run();
            }
        });
        syncSceneAndIcons.run();

        ButtonType closeType = new ButtonType(
                localizationManager.get("common.close"), ButtonBar.ButtonData.CANCEL_CLOSE);
        dialogPane.getButtonTypes().setAll(closeType);

        KanjiInspectorContent content = buildContent(
                trimmedKanji,
                kanjiLookupService,
                localizationManager,
                backgroundTaskExecutor,
                dictionaryLookupService,
                radicalService,
                themeManager,
                ttsManager,
                deckService,
                cardService
        );

        // Bọc toàn bộ nội dung vào ScrollPane để không bao giờ bị cắt xén trên màn hình nhỏ hoặc sau khi tải bất đồng bộ
        ScrollPane scrollPane = new ScrollPane(content.root());
        scrollPane.setFitToWidth(true);
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scrollPane.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        scrollPane.getStyleClass().add("kanji-dialog-scroll");

        dialogPane.setContent(scrollPane);
        // Chỉ gắn vầng sáng con trỏ lên nút và khung tương tác, giữ các hộp chi tiết chỉ đọc nền đen sạch tuyệt đối
        SakuraHoverEffectHelper.installCursorGlowInSubtree(
                content.root(), "secondary-button", "kanji-step-frame", "kanji-chip");
        MotionHelper.installSmoothDropdownsInSubtree(dialogPane);
        SmoothScrollHelper.installInSubtree(dialogPane);
        dialogPane.setPrefWidth(DIALOG_PREF_WIDTH);
        dialogPane.setPrefHeight(DIALOG_PREF_HEIGHT);
        dialogPane.setMinWidth(DIALOG_MIN_WIDTH);
        dialogPane.setMinHeight(DIALOG_MIN_HEIGHT);

        KanjiDialogHandle handle = new KanjiDialogHandle(dialog, scrollPane, content);

        // Cập nhật chủ đề Sáng/Tối trực tiếp cho các cửa sổ Kanji đang mở và tự gỡ bỏ khi đóng
        ChangeListener<String> themeListener = (obs, oldTheme, newTheme) -> {
            themeManager.applyTheme(dialogPane);
            syncSceneAndIcons.run();
            SakuraHoverEffectHelper.resetAllTrackedGlows();
        };
        themeManager.themeProperty().addListener(themeListener);

        dialog.setOnShowing(event -> syncSceneAndIcons.run());
        dialog.setOnShown(event -> {
            syncSceneAndIcons.run();
            MotionHelper.animateDialogOpen(dialogPane);
        });
        dialog.setOnHidden(event -> {
            content.strokeOrderView().stopAnimation();
            themeManager.themeProperty().removeListener(themeListener);
            OPEN_DIALOGS.remove(trimmedKanji, handle);
        });
        return handle;
    }

    private static Color resolveThemeCanvasFill(ThemeManager themeManager) {
        return themeManager != null && "light".equalsIgnoreCase(themeManager.getCurrentTheme())
                ? LIGHT_CANVAS_FILL
                : DARK_CANVAS_FILL;
    }

    private static void bringDialogToFront(Dialog<Void> dialog) {
        if (dialog == null || dialog.getDialogPane() == null || dialog.getDialogPane().getScene() == null) {
            return;
        }
        Window window = dialog.getDialogPane().getScene().getWindow();
        if (window instanceof Stage stage) {
            if (stage.isIconified()) {
                stage.setIconified(false);
            }
            stage.toFront();
            stage.requestFocus();
        } else if (window != null) {
            window.requestFocus();
        }
    }

    private static Window findLastOpenWindow(Window fallbackOwner) {
        Window latest = null;
        for (KanjiDialogHandle handle : OPEN_DIALOGS.values()) {
            if (handle.dialog().isShowing()
                    && handle.dialog().getDialogPane() != null
                    && handle.dialog().getDialogPane().getScene() != null) {
                latest = handle.dialog().getDialogPane().getScene().getWindow();
            }
        }
        return latest != null ? latest : fallbackOwner;
    }

    private static void applyCascadePosition(Dialog<Void> dialog, Window anchorWindow, int cascadeIndex) {
        Rectangle2D bounds = Screen.getPrimary().getVisualBounds();
        double baseX = anchorWindow != null && !Double.isNaN(anchorWindow.getX())
                ? anchorWindow.getX() + CASCADE_OFFSET_PX
                : bounds.getMinX() + 80.0 + (cascadeIndex * CASCADE_OFFSET_PX);
        double baseY = anchorWindow != null && !Double.isNaN(anchorWindow.getY())
                ? anchorWindow.getY() + CASCADE_OFFSET_PX
                : bounds.getMinY() + 60.0 + (cascadeIndex * CASCADE_OFFSET_PX);

        double maxX = Math.max(bounds.getMinX(), bounds.getMaxX() - DIALOG_PREF_WIDTH);
        double maxY = Math.max(bounds.getMinY(), bounds.getMaxY() - DIALOG_PREF_HEIGHT);
        double clampedX = Math.max(bounds.getMinX() + 16.0, Math.min(baseX, maxX));
        double clampedY = Math.max(bounds.getMinY() + 16.0, Math.min(baseY, maxY));

        dialog.setX(clampedX);
        dialog.setY(clampedY);
    }

    /**
     * Xây dựng khối nội dung chi tiết chữ Hán và kích hoạt tra cứu nền ngay lập tức.
     * Tách riêng khỏi Dialog để thuận tiện cho kiểm thử giao diện và chụp ảnh xác minh.
     *
     * @param kanjiChar ký tự chữ Hán cần hiển thị
     * @param kanjiLookupService dịch vụ tra cứu Kanji
     * @param localizationManager trình quản lý đa ngôn ngữ
     * @param backgroundTaskExecutor bộ thực thi tác vụ nền
     * @return đối tượng gói nút gốc và các điều khiển trạng thái chính
     */
    public static KanjiInspectorContent buildContent(
            String kanjiChar,
            KanjiLookupService kanjiLookupService,
            LocalizationManager localizationManager,
            BackgroundTaskExecutor backgroundTaskExecutor
    ) {
        return buildContent(kanjiChar, kanjiLookupService, localizationManager, backgroundTaskExecutor, null);
    }

    /**
     * Xây dựng khối nội dung chi tiết chữ Hán kèm danh sách từ vựng ví dụ từ DictionaryLookupService (tùy chọn).
     */
    public static KanjiInspectorContent buildContent(
            String kanjiChar,
            KanjiLookupService kanjiLookupService,
            LocalizationManager localizationManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            DictionaryLookupService dictionaryLookupService
    ) {
        return buildContent(
                kanjiChar, kanjiLookupService, localizationManager, backgroundTaskExecutor,
                dictionaryLookupService, null, null, null);
    }

    /**
     * Xây dựng khối nội dung chi tiết chữ Hán kèm danh sách từ vựng ví dụ và liên kết bộ thủ Khang Hi.
     */
    public static KanjiInspectorContent buildContent(
            String kanjiChar,
            KanjiLookupService kanjiLookupService,
            LocalizationManager localizationManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            DictionaryLookupService dictionaryLookupService,
            RadicalService radicalService,
            ThemeManager themeManager,
            TtsManager ttsManager
    ) {
        return buildContent(
                kanjiChar, kanjiLookupService, localizationManager, backgroundTaskExecutor,
                dictionaryLookupService, radicalService, themeManager, ttsManager, null, null);
    }

    /**
     * Xây dựng khối nội dung chi tiết chữ Hán đầy đủ tính năng (từ vựng ví dụ tương tác có TTS,
     * chip bộ thủ hai chiều và nút Thêm vào bộ thẻ dùng chung với DictionaryController).
     */
    public static KanjiInspectorContent buildContent(
            String kanjiChar,
            KanjiLookupService kanjiLookupService,
            LocalizationManager localizationManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            DictionaryLookupService dictionaryLookupService,
            RadicalService radicalService,
            ThemeManager themeManager,
            TtsManager ttsManager,
            DeckService deckService,
            CardService cardService
    ) {
        Objects.requireNonNull(kanjiLookupService, "kanjiLookupService must not be null");
        Objects.requireNonNull(localizationManager, "localizationManager must not be null");
        Objects.requireNonNull(backgroundTaskExecutor, "backgroundTaskExecutor must not be null");

        String trimmedKanji = kanjiChar == null ? "" : kanjiChar.trim();

        VBox root = new VBox(14);
        root.getStyleClass().add("kanji-dialog-root");
        root.setMaxWidth(Double.MAX_VALUE);

        // Khối tiêu đề: chữ Hán lớn căn giữa trong khung vuông 84x84, hỗ trợ sao chép qua menu chuột phải
        Label heroLabel = new Label(trimmedKanji);
        heroLabel.getStyleClass().add("kanji-dialog-hero");
        heroLabel.setAlignment(Pos.CENTER);
        if (!trimmedKanji.isEmpty()) {
            MenuItem copyKanjiItem = new MenuItem(localizationManager.get("common.copy"));
            copyKanjiItem.setOnAction(event -> {
                ClipboardContent clipboardContent = new ClipboardContent();
                clipboardContent.putString(trimmedKanji);
                Clipboard.getSystemClipboard().setContent(clipboardContent);
            });
            heroLabel.setContextMenu(new ContextMenu(copyKanjiItem));
        }

        FlowPane badgeFlow = new FlowPane(8, 8);
        badgeFlow.setAlignment(Pos.CENTER_LEFT);

        Label sourceBadge = new Label();
        sourceBadge.getStyleClass().add("badge");

        Label strokesBadge = new Label();
        strokesBadge.getStyleClass().add("badge");

        Label jlptBadge = new Label();
        jlptBadge.getStyleClass().addAll("badge", "badge-accent");

        Label gradeBadge = new Label();
        gradeBadge.getStyleClass().add("badge");

        Label hanVietBadge = new Label();
        hanVietBadge.getStyleClass().addAll("badge", "badge-accent");

        VBox headerMetaBox = new VBox(10);
        headerMetaBox.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(headerMetaBox, Priority.ALWAYS);

        Label titleHeading = new Label(localizationManager.get("kanji.dialog.title", trimmedKanji));
        titleHeading.getStyleClass().add("section-title");
        titleHeading.setWrapText(true);

        headerMetaBox.getChildren().addAll(titleHeading, badgeFlow);

        HBox headerRow = new HBox(16, heroLabel, headerMetaBox);
        headerRow.setAlignment(Pos.CENTER_LEFT);

        // Thanh tải dữ liệu bất đồng bộ
        ProgressIndicator spinner = new ProgressIndicator();
        spinner.setPrefSize(18, 18);
        Label loadingLabel = new Label(localizationManager.get("kanji.dialog.loading"));
        loadingLabel.getStyleClass().add("muted-label");
        HBox loadingRow = new HBox(8, spinner, loadingLabel);
        loadingRow.setAlignment(Pos.CENTER_LEFT);

        // Nhãn thông báo trạng thái hoặc không tìm thấy
        Label statusMessageLabel = new Label();
        statusMessageLabel.getStyleClass().add("muted-label");
        statusMessageLabel.setWrapText(true);
        statusMessageLabel.setVisible(false);
        statusMessageLabel.setManaged(false);

        // Khối chi tiết: thứ tự nét viết tay tương tác, bộ thủ, âm On, âm Kun và nghĩa
        VBox detailsBox = new VBox(10);
        detailsBox.setVisible(false);
        detailsBox.setManaged(false);

        KanjiStrokeOrderView strokeOrderView = new KanjiStrokeOrderView(localizationManager);

        Label radicalsHeading = new Label(localizationManager.get("kanji.dialog.radicals"));
        radicalsHeading.getStyleClass().add("study-detail-heading");
        FlowPane radicalsChipsPane = new FlowPane(7, 7);
        radicalsChipsPane.setId("kanjiDialogRadicalsChipsPane");
        radicalsChipsPane.setAlignment(Pos.CENTER_LEFT);
        radicalsChipsPane.setVisible(false);
        radicalsChipsPane.setManaged(false);
        Label radicalsValue = new Label();
        radicalsValue.getStyleClass().addAll("study-detail-body", "japanese-text");
        radicalsValue.setWrapText(true);
        radicalsValue.setMinHeight(Region.USE_PREF_SIZE);
        VBox radicalsBlock = new VBox(6, radicalsHeading, radicalsChipsPane, radicalsValue);
        radicalsBlock.getStyleClass().add("study-detail-block");

        Label onyomiHeading = new Label(localizationManager.get("kanji.dialog.onyomi"));
        onyomiHeading.getStyleClass().add("study-detail-heading");
        Label onyomiValue = new Label();
        onyomiValue.getStyleClass().addAll("study-detail-body", "japanese-text");
        onyomiValue.setWrapText(true);
        onyomiValue.setMinHeight(Region.USE_PREF_SIZE);
        VBox onyomiBlock = new VBox(4, onyomiHeading, onyomiValue);
        onyomiBlock.getStyleClass().add("study-detail-block");

        Label kunyomiHeading = new Label(localizationManager.get("kanji.dialog.kunyomi"));
        kunyomiHeading.getStyleClass().add("study-detail-heading");
        Label kunyomiValue = new Label();
        kunyomiValue.getStyleClass().addAll("study-detail-body", "japanese-text");
        kunyomiValue.setWrapText(true);
        kunyomiValue.setMinHeight(Region.USE_PREF_SIZE);
        VBox kunyomiBlock = new VBox(4, kunyomiHeading, kunyomiValue);
        kunyomiBlock.getStyleClass().add("study-detail-block");

        boolean initialViLocale = "vi".equalsIgnoreCase(localizationManager.getLocale().getLanguage());

        Label meaningsHeading = new Label(localizationManager.get("kanji.dialog.meanings"));
        meaningsHeading.getStyleClass().add("study-detail-heading");
        Region meaningsHeaderSpacer = new Region();
        HBox.setHgrow(meaningsHeaderSpacer, Priority.ALWAYS);

        // Nút bật/tắt nghĩa tiếng Anh tham khảo (mặc định tắt ở chế độ tiếng Việt, ẩn hoàn toàn ở chế độ tiếng Anh)
        ToggleButton toggleEnglishButton = new ToggleButton(localizationManager.get("dictionary.action.showEnglish"));
        toggleEnglishButton.setId("kanjiDialogToggleEnglishButton");
        toggleEnglishButton.getStyleClass().add("dictionary-toggle-button");
        toggleEnglishButton.setMinWidth(Region.USE_PREF_SIZE);
        toggleEnglishButton.setSelected(false);
        toggleEnglishButton.setVisible(initialViLocale);
        toggleEnglishButton.setManaged(initialViLocale);

        HBox meaningsHeaderRow = new HBox(8, meaningsHeading, meaningsHeaderSpacer, toggleEnglishButton);
        meaningsHeaderRow.setAlignment(Pos.CENTER_LEFT);

        Label meaningsValue = new Label();
        meaningsValue.getStyleClass().add("study-detail-body");
        meaningsValue.setWrapText(true);
        meaningsValue.setMinHeight(Region.USE_PREF_SIZE);

        Label englishMeaningsHeading = new Label("EN");
        englishMeaningsHeading.getStyleClass().add("inline-meaning-lang-tag");
        englishMeaningsHeading.setMinWidth(Region.USE_PREF_SIZE);
        englishMeaningsHeading.setMinHeight(Region.USE_PREF_SIZE);
        englishMeaningsHeading.setVisible(false);
        englishMeaningsHeading.setManaged(false);

        Label englishMeaningsValue = new Label();
        englishMeaningsValue.setId("kanjiDialogEnglishMeaningsValue");
        englishMeaningsValue.getStyleClass().add("dictionary-secondary-meaning");
        englishMeaningsValue.setWrapText(true);
        englishMeaningsValue.setMinHeight(Region.USE_PREF_SIZE);
        englishMeaningsValue.setVisible(false);
        englishMeaningsValue.setManaged(false);

        // Gom nhãn EN và nghĩa tiếng Anh thành một nhóm để nằm cùng hàng với nghĩa tiếng Việt và chỉ xuống dòng khi thiếu chỗ
        HBox englishMeaningsBox = new HBox(6, englishMeaningsHeading, englishMeaningsValue);
        englishMeaningsBox.setId("kanjiDialogEnglishMeaningsBox");
        englishMeaningsBox.setAlignment(Pos.CENTER_LEFT);
        englishMeaningsBox.setVisible(false);
        englishMeaningsBox.setManaged(false);

        FlowPane meaningsFlowPane = new FlowPane(12, 6, meaningsValue, englishMeaningsBox);
        meaningsFlowPane.setId("kanjiDialogMeaningsFlowPane");
        meaningsFlowPane.setAlignment(Pos.CENTER_LEFT);
        meaningsFlowPane.setRowValignment(VPos.CENTER);

        VBox meaningsBlock = new VBox(
                6,
                meaningsHeaderRow,
                meaningsFlowPane
        );
        meaningsBlock.setId("kanjiDialogMeaningsBlock");
        meaningsBlock.getStyleClass().add("study-detail-block");
        meaningsBlock.widthProperty().addListener((obs, oldW, newW) -> {
            double inner = newW.doubleValue() - meaningsBlock.snappedLeftInset() - meaningsBlock.snappedRightInset();
            if (inner > 20.0) {
                meaningsFlowPane.setPrefWrapLength(inner);
            }
        });

        SelectableTextHelper.makeSelectable(
                radicalsValue,
                onyomiValue,
                kunyomiValue,
                meaningsValue,
                englishMeaningsValue
        );

        // Bố trí Âm On/Âm Kun song song hàng đầu, Bộ thủ và Nghĩa toàn chiều rộng để nghĩa Việt/Anh nằm cạnh nhau gọn gàng
        GridPane infoGrid = new GridPane();
        infoGrid.setHgap(10);
        infoGrid.setVgap(10);
        ColumnConstraints leftCol = new ColumnConstraints();
        leftCol.setPercentWidth(50);
        leftCol.setHgrow(Priority.ALWAYS);
        ColumnConstraints rightCol = new ColumnConstraints();
        rightCol.setPercentWidth(50);
        rightCol.setHgrow(Priority.ALWAYS);
        infoGrid.getColumnConstraints().addAll(leftCol, rightCol);

        GridPane.setHgrow(radicalsBlock, Priority.ALWAYS);
        GridPane.setHgrow(onyomiBlock, Priority.ALWAYS);
        GridPane.setHgrow(kunyomiBlock, Priority.ALWAYS);
        GridPane.setHgrow(meaningsBlock, Priority.ALWAYS);

        infoGrid.add(onyomiBlock, 0, 0);
        infoGrid.add(kunyomiBlock, 1, 0);
        infoGrid.add(radicalsBlock, 0, 1, 2, 1);
        infoGrid.add(meaningsBlock, 0, 2, 2, 1);

        // Khối từ vựng ví dụ chứa chữ Hán này (hiển thị khi có DictionaryLookupService)
        VBox exampleWordsBox = new VBox(6);
        exampleWordsBox.setId("kanjiDialogExampleWordsBox");
        exampleWordsBox.getStyleClass().add("study-detail-block");
        exampleWordsBox.setVisible(false);
        exampleWordsBox.setManaged(false);

        Label exampleWordsHeading = new Label(localizationManager.get("kanji.dialog.exampleWords"));
        exampleWordsHeading.getStyleClass().add("study-detail-heading");
        VBox exampleWordsRows = new VBox(4);
        exampleWordsRows.setId("kanjiDialogExampleWordsRows");
        exampleWordsBox.getChildren().addAll(exampleWordsHeading, exampleWordsRows);

        detailsBox.getChildren().addAll(strokeOrderView, infoGrid, exampleWordsBox);

        if (dictionaryLookupService != null && !trimmedKanji.isEmpty()) {
            boolean viLocale = "vi".equalsIgnoreCase(localizationManager.getLocale().getLanguage());
            AtomicLong ttsGeneration = new AtomicLong(0L);
            backgroundTaskExecutor.runAsync(
                    () -> dictionaryLookupService.findWordsContainingKanji(trimmedKanji, 6),
                    words -> {
                        exampleWordsRows.getChildren().clear();
                        if (words == null || words.isEmpty()) {
                            exampleWordsBox.setVisible(false);
                            exampleWordsBox.setManaged(false);
                            return;
                        }
                        for (DictionaryEntry word : words) {
                            HBox row = new HBox(8);
                            row.setAlignment(Pos.CENTER_LEFT);
                            row.getStyleClass().add("dictionary-example-word-row");

                            VBox textCol = new VBox(2);
                            HBox.setHgrow(textCol, Priority.ALWAYS);

                            HBox topLine = new HBox(6);
                            topLine.setAlignment(Pos.CENTER_LEFT);
                            Label termLbl = new Label(word.term());
                            termLbl.getStyleClass().addAll("dictionary-cell-term", "japanese-text");
                            termLbl.setMinWidth(Region.USE_PREF_SIZE);
                            topLine.getChildren().add(termLbl);

                            if (!word.reading().isBlank() && !word.reading().equals(word.term())) {
                                Label readingLbl = new Label(word.reading());
                                readingLbl.getStyleClass().addAll("dictionary-cell-reading", "japanese-text");
                                topLine.getChildren().add(readingLbl);
                            }
                            if (!word.level().isBlank()) {
                                Label levelLbl = new Label(word.level());
                                levelLbl.getStyleClass().add("dictionary-level-badge");
                                levelLbl.setMinWidth(Region.USE_PREF_SIZE);
                                topLine.getChildren().add(levelLbl);
                            }

                            String meaning = viLocale
                                    ? (!word.meaningsVi().isEmpty()
                                            ? String.join("; ", word.meaningsVi())
                                            : String.join("; ", word.meaningsEn()))
                                    : (!word.meaningsEn().isEmpty()
                                            ? String.join("; ", word.meaningsEn())
                                            : localizationManager.get("dictionary.detail.enUnavailableOffline"));
                            Label meaningLbl = new Label(meaning);
                            meaningLbl.getStyleClass().add("dictionary-cell-meaning");
                            meaningLbl.setWrapText(true);
                            meaningLbl.setMinHeight(Region.USE_PREF_SIZE);
                            SelectableTextHelper.makeSelectable(termLbl, meaningLbl);
                            textCol.getChildren().addAll(topLine, meaningLbl);

                            HBox rowActions = new HBox(6);
                            rowActions.setAlignment(Pos.CENTER_RIGHT);

                            // Hiển thị chip tra cứu nhanh cho các chữ Kanji liên quan khác xuất hiện trong cùng từ ghép
                            for (String otherKanji : KanjiLookupService.extractUniqueKanji(word.term())) {
                                if (!trimmedKanji.equals(otherKanji) && kanjiLookupService.hasOfflineKanji(otherKanji)) {
                                    Button miniKanjiBtn = new Button(otherKanji);
                                    miniKanjiBtn.getStyleClass().addAll("kanji-chip", "japanese-text");
                                    miniKanjiBtn.setMinWidth(Region.USE_PREF_SIZE);
                                    miniKanjiBtn.setTooltip(new Tooltip(
                                            localizationManager.get("kanji.chips.tooltip", otherKanji)));
                                    miniKanjiBtn.setOnAction(ev -> {
                                        Window ownerWin = root.getScene() == null ? null : root.getScene().getWindow();
                                        show(ownerWin, otherKanji, kanjiLookupService, localizationManager,
                                                themeManager, backgroundTaskExecutor, dictionaryLookupService,
                                                radicalService, ttsManager, deckService, cardService);
                                    });
                                    rowActions.getChildren().add(miniKanjiBtn);
                                }
                            }

                            if (ttsManager != null) {
                                Button speakBtn = new Button();
                                speakBtn.getStyleClass().add("radical-speak-button");
                                speakBtn.setGraphic(VectorIconHelper.createIcon(Icon.SPEAKER, 13.0));
                                speakBtn.setTooltip(new Tooltip(localizationManager.get("dictionary.action.listen")));
                                speakBtn.setOnAction(ev -> {
                                    long gen = ttsGeneration.incrementAndGet();
                                    backgroundTaskExecutor.runAsync(
                                            () -> ttsManager.speak(word.term(), TargetLanguage.JA),
                                            result -> {
                                                if (gen == ttsGeneration.get() && result != null
                                                        && !result.cancelled() && !result.succeeded()) {
                                                    LOGGER.warn("Kanji example word TTS failed for '{}': {}",
                                                            word.term(), result.statusCode());
                                                }
                                            },
                                            err -> {
                                                if (gen == ttsGeneration.get()) {
                                                    LOGGER.warn("Kanji example word TTS threw error for '{}'",
                                                            word.term(), err);
                                                }
                                            }
                                    );
                                });
                                MotionHelper.installTactileFeedback(speakBtn);
                                rowActions.getChildren().add(speakBtn);
                            }

                            Button copyBtn = new Button();
                            copyBtn.getStyleClass().add("radical-speak-button");
                            copyBtn.setGraphic(VectorIconHelper.createIcon(Icon.COPY, 13.0));
                            copyBtn.setTooltip(new Tooltip(localizationManager.get("common.copy")));
                            copyBtn.setOnAction(ev -> {
                                ClipboardContent clip = new ClipboardContent();
                                clip.putString(word.term());
                                Clipboard.getSystemClipboard().setContent(clip);
                            });
                            MotionHelper.installTactileFeedback(copyBtn);
                            rowActions.getChildren().add(copyBtn);

                            row.getChildren().addAll(textCol, rowActions);
                            exampleWordsRows.getChildren().add(row);
                        }
                        exampleWordsBox.setVisible(true);
                        exampleWordsBox.setManaged(true);
                    },
                    error -> LOGGER.warn("Failed to load example words for Kanji '{}'", trimmedKanji, error)
            );
        }

        // Thanh hành động: nút tải chi tiết trực tuyến + nút Thêm vào bộ thẻ FSRS-6 (tùy chọn)
        Button fetchOnlineButton = new Button(localizationManager.get("kanji.dialog.fetchOnline"));
        fetchOnlineButton.getStyleClass().add("secondary-button");

        boolean onlineEnabled = kanjiLookupService.isOnlineLookupEnabled();
        fetchOnlineButton.setDisable(!onlineEnabled);
        if (!onlineEnabled) {
            fetchOnlineButton.setTooltip(new Tooltip(localizationManager.get("kanji.dialog.onlineDisabledHint")));
        }

        Label onlineHintLabel = new Label(localizationManager.get("kanji.dialog.onlineDisabledHint"));
        onlineHintLabel.getStyleClass().add("muted-label");
        onlineHintLabel.setWrapText(true);
        onlineHintLabel.setMinHeight(Region.USE_PREF_SIZE);
        onlineHintLabel.setVisible(!onlineEnabled);
        onlineHintLabel.setManaged(!onlineEnabled);

        HBox actionRow = new HBox(10, fetchOnlineButton);
        actionRow.setAlignment(Pos.CENTER_LEFT);

        AtomicReference<KanjiInfo> currentInfoRef = new AtomicReference<>();

        if (deckService != null && cardService != null) {
            Button addToDeckButton = new Button(localizationManager.get("dictionary.action.addToDeck"));
            addToDeckButton.setId("kanjiDialogAddToDeckButton");
            addToDeckButton.getStyleClass().add("primary-button");
            addToDeckButton.setGraphic(VectorIconHelper.createIcon(Icon.PLUS, 13.0, "vector-icon-white"));
            addToDeckButton.setMinWidth(Region.USE_PREF_SIZE);
            MotionHelper.installTactileFeedback(addToDeckButton);
            addToDeckButton.setOnAction(event -> {
                KanjiInfo current = currentInfoRef.get();
                if (current == null) {
                    return;
                }
                CardEditorDialog.CardPrefillData prefill = buildKanjiCardPrefill(current, localizationManager);
                backgroundTaskExecutor.runAsync(
                        deckService::listAllDecks,
                        decks -> openAddKanjiCardDialog(
                                root.getScene() == null ? null : root.getScene().getWindow(),
                                decks,
                                prefill,
                                deckService,
                                cardService,
                                localizationManager,
                                themeManager,
                                backgroundTaskExecutor,
                                statusMessageLabel
                        ),
                        err -> {
                            statusMessageLabel.setText(localizationManager.get("dictionary.status.saveFailed"));
                            statusMessageLabel.setVisible(true);
                            statusMessageLabel.setManaged(true);
                        }
                );
            });
            actionRow.getChildren().add(addToDeckButton);
        }

        root.getChildren().addAll(
                headerRow,
                new Separator(),
                loadingRow,
                statusMessageLabel,
                detailsBox,
                actionRow,
                onlineHintLabel
        );

        Runnable setLoadingState = () -> {
            loadingRow.setVisible(true);
            loadingRow.setManaged(true);
            statusMessageLabel.setVisible(false);
            statusMessageLabel.setManaged(false);
            if (onlineEnabled) {
                fetchOnlineButton.setDisable(true);
            }
        };

        Runnable updateMeaningsDisplay = () -> {
            KanjiInfo info = currentInfoRef.get();
            if (info == null) {
                return;
            }
            boolean isVietnamese = "vi".equalsIgnoreCase(localizationManager.getLocale().getLanguage());
            String none = localizationManager.get("common.none");
            toggleEnglishButton.setVisible(isVietnamese);
            toggleEnglishButton.setManaged(isVietnamese);
            if (!isVietnamese) {
                toggleEnglishButton.setSelected(false);
                meaningsValue.setText(formatList(info.meanings(), ", ", none));
                englishMeaningsValue.setText("");
                englishMeaningsBox.setVisible(false);
                englishMeaningsBox.setManaged(false);
                englishMeaningsHeading.setVisible(false);
                englishMeaningsHeading.setManaged(false);
                englishMeaningsValue.setVisible(false);
                englishMeaningsValue.setManaged(false);
                return;
            }

            if (!info.meaningsVi().isEmpty()) {
                meaningsValue.setText(formatList(info.meaningsVi(), ", ", none));
                boolean showEn = toggleEnglishButton.isSelected() && !info.meanings().isEmpty();
                englishMeaningsValue.setText(showEn ? formatList(info.meanings(), ", ", none) : "");
                englishMeaningsBox.setVisible(showEn);
                englishMeaningsBox.setManaged(showEn);
                englishMeaningsHeading.setVisible(showEn);
                englishMeaningsHeading.setManaged(showEn);
                englishMeaningsValue.setVisible(showEn);
                englishMeaningsValue.setManaged(showEn);
            } else if (!info.meanings().isEmpty()) {
                meaningsValue.setText(formatList(info.meanings(), ", ", none)
                        + " " + localizationManager.get("kanji.dialog.englishFallbackNote"));
                englishMeaningsValue.setText("");
                englishMeaningsBox.setVisible(false);
                englishMeaningsBox.setManaged(false);
                englishMeaningsHeading.setVisible(false);
                englishMeaningsHeading.setManaged(false);
                englishMeaningsValue.setVisible(false);
                englishMeaningsValue.setManaged(false);
            } else {
                meaningsValue.setText(none);
                englishMeaningsValue.setText("");
                englishMeaningsBox.setVisible(false);
                englishMeaningsBox.setManaged(false);
                englishMeaningsHeading.setVisible(false);
                englishMeaningsHeading.setManaged(false);
                englishMeaningsValue.setVisible(false);
                englishMeaningsValue.setManaged(false);
            }
        };

        toggleEnglishButton.selectedProperty().addListener((obs, oldVal, newVal) -> updateMeaningsDisplay.run());

        java.util.function.Consumer<Optional<KanjiInfo>> applyResult = resultOpt -> {
            loadingRow.setVisible(false);
            loadingRow.setManaged(false);
            fetchOnlineButton.setDisable(!kanjiLookupService.isOnlineLookupEnabled());

            if (resultOpt.isEmpty()) {
                currentInfoRef.set(null);
                strokeOrderView.setStrokePaths(List.of());
                detailsBox.setVisible(false);
                detailsBox.setManaged(false);
                badgeFlow.getChildren().clear();
                statusMessageLabel.setText(localizationManager.get("kanji.dialog.notFound"));
                statusMessageLabel.setVisible(true);
                statusMessageLabel.setManaged(true);
                return;
            }

            KanjiInfo info = resultOpt.get();
            currentInfoRef.set(info);
            badgeFlow.getChildren().clear();

            applySourceBadge(sourceBadge, info.source(), localizationManager);
            badgeFlow.getChildren().add(sourceBadge);

            if (info.strokes() > 0) {
                strokesBadge.setText(localizationManager.get("kanji.dialog.strokes", info.strokes()));
                badgeFlow.getChildren().add(strokesBadge);
            }
            if (info.jlptLevel() != null) {
                jlptBadge.setText(localizationManager.get("kanji.dialog.jlpt", info.jlptLevel()));
                badgeFlow.getChildren().add(jlptBadge);
            }
            if (info.grade() != null) {
                gradeBadge.setText(localizationManager.get("kanji.dialog.grade", info.grade()));
                badgeFlow.getChildren().add(gradeBadge);
            }

            boolean isVietnamese = "vi".equalsIgnoreCase(localizationManager.getLocale().getLanguage());
            if (isVietnamese && !info.hanViet().isEmpty()) {
                hanVietBadge.setText(localizationManager.get(
                        "kanji.dialog.hanViet", String.join(", ", info.hanViet())));
                badgeFlow.getChildren().add(hanVietBadge);
            } else {
                hanVietBadge.setText("");
            }

            strokeOrderView.setStrokePaths(info.strokePaths());

            String none = localizationManager.get("common.none");
            if (isVietnamese) {
                List<String> displayRadicals = info.radicalsVi().isEmpty() ? info.radicals() : info.radicalsVi();
                radicalsValue.setText(formatList(displayRadicals, ", ", none));
            } else {
                radicalsValue.setText(formatList(info.radicals(), ", ", none));
            }
            boolean hasChips = KanjiRadicalLinkChipHelper.populateRadicalChips(
                    radicalsChipsPane,
                    info,
                    () -> root.getScene() == null ? null : root.getScene().getWindow(),
                    radicalService,
                    kanjiLookupService,
                    dictionaryLookupService,
                    ttsManager,
                    deckService,
                    cardService,
                    localizationManager,
                    themeManager,
                    backgroundTaskExecutor
            );
            radicalsChipsPane.setVisible(hasChips);
            radicalsChipsPane.setManaged(hasChips);
            radicalsValue.setVisible(!hasChips);
            radicalsValue.setManaged(!hasChips);
            updateMeaningsDisplay.run();
            onyomiValue.setText(formatList(info.onyomi(), " / ", none));
            kunyomiValue.setText(formatList(info.kunyomi(), " / ", none));

            detailsBox.setVisible(true);
            detailsBox.setManaged(true);
        };

        fetchOnlineButton.setOnAction(event -> {
            setLoadingState.run();
            backgroundTaskExecutor.runAsync(
                    () -> kanjiLookupService.refreshOnline(trimmedKanji),
                    refreshed -> {
                        applyResult.accept(refreshed);
                        if (refreshed.isEmpty() || refreshed.get().source() != KanjiDataSource.ONLINE_API) {
                            statusMessageLabel.setText(localizationManager.get("kanji.dialog.onlineFailed"));
                            statusMessageLabel.setVisible(true);
                            statusMessageLabel.setManaged(true);
                        }
                    },
                    error -> {
                        loadingRow.setVisible(false);
                        loadingRow.setManaged(false);
                        fetchOnlineButton.setDisable(!kanjiLookupService.isOnlineLookupEnabled());
                        statusMessageLabel.setText(localizationManager.get("kanji.dialog.onlineFailed"));
                        statusMessageLabel.setVisible(true);
                        statusMessageLabel.setManaged(true);
                    }
            );
        });

        // Chạy tra cứu ban đầu hoàn toàn trên luồng nền (không bao giờ chặn luồng giao diện JavaFX)
        setLoadingState.run();
        backgroundTaskExecutor.runAsync(
                () -> kanjiLookupService.lookup(trimmedKanji),
                applyResult,
                error -> {
                    loadingRow.setVisible(false);
                    loadingRow.setManaged(false);
                    fetchOnlineButton.setDisable(!kanjiLookupService.isOnlineLookupEnabled());
                    statusMessageLabel.setText(localizationManager.get("kanji.dialog.notFound"));
                    statusMessageLabel.setVisible(true);
                    statusMessageLabel.setManaged(true);
                }
        );

        return new KanjiInspectorContent(
                root,
                heroLabel,
                sourceBadge,
                strokesBadge,
                jlptBadge,
                hanVietBadge,
                strokeOrderView,
                radicalsValue,
                onyomiValue,
                kunyomiValue,
                meaningsValue,
                toggleEnglishButton,
                englishMeaningsValue,
                fetchOnlineButton,
                detailsBox,
                statusMessageLabel
        );
    }

    /**
     * Tạo khối dải chip chữ Hán có thể nhấp để tra cứu chi tiết từng ký tự Kanji trong một chuỗi tiếng Nhật.
     *
     * @param sourceText văn bản nguồn (ví dụ: từ vựng của thẻ hoặc token đang chọn)
     * @param ownerSupplier hàm lấy cửa sổ cha khi người dùng nhấp mở hộp thoại
     * @param kanjiLookupService dịch vụ tra cứu Kanji (nếu null sẽ trả về null)
     * @param localizationManager trình quản lý đa ngôn ngữ
     * @param themeManager trình quản lý chủ đề
     * @param backgroundTaskExecutor bộ thực thi tác vụ nền
     * @return VBox chứa dải chip Kanji hoặc null nếu văn bản không có chữ Hán
     */
    public static VBox createKanjiChipSection(
            String sourceText,
            Supplier<Window> ownerSupplier,
            KanjiLookupService kanjiLookupService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor
    ) {
        return createKanjiChipSection(
                sourceText,
                ownerSupplier,
                kanjiLookupService,
                null,
                localizationManager,
                themeManager,
                backgroundTaskExecutor
        );
    }

    /**
     * Tạo khối dải chip chữ Hán có thể nhấp để tra cứu chi tiết từng ký tự Kanji kèm danh sách từ vựng ví dụ.
     *
     * @param sourceText văn bản nguồn (ví dụ: từ vựng của thẻ hoặc token đang chọn)
     * @param ownerSupplier hàm lấy cửa sổ cha khi người dùng nhấp mở hộp thoại
     * @param kanjiLookupService dịch vụ tra cứu Kanji (nếu null sẽ trả về null)
     * @param dictionaryLookupService dịch vụ tra cứu từ điển tùy chọn để hiển thị từ vựng ví dụ (có thể null)
     * @param localizationManager trình quản lý đa ngôn ngữ
     * @param themeManager trình quản lý chủ đề
     * @param backgroundTaskExecutor bộ thực thi tác vụ nền
     * @return VBox chứa dải chip Kanji hoặc null nếu văn bản không có chữ Hán
     */
    public static VBox createKanjiChipSection(
            String sourceText,
            Supplier<Window> ownerSupplier,
            KanjiLookupService kanjiLookupService,
            DictionaryLookupService dictionaryLookupService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor
    ) {
        return createKanjiChipSection(
                sourceText,
                ownerSupplier,
                kanjiLookupService,
                dictionaryLookupService,
                null,
                null,
                null,
                null,
                localizationManager,
                themeManager,
                backgroundTaskExecutor
        );
    }

    /**
     * Tạo khối dải chip chữ Hán đầy đủ tính năng (từ vựng ví dụ có TTS, liên kết bộ thủ Khang Hi
     * và nút Thêm vào bộ thẻ FSRS-6 khi được truyền dịch vụ tương ứng).
     */
    public static VBox createKanjiChipSection(
            String sourceText,
            Supplier<Window> ownerSupplier,
            KanjiLookupService kanjiLookupService,
            DictionaryLookupService dictionaryLookupService,
            RadicalService radicalService,
            TtsManager ttsManager,
            DeckService deckService,
            CardService cardService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor
    ) {
        if (kanjiLookupService == null || sourceText == null || sourceText.isBlank()) {
            return null;
        }
        List<String> kanjiChars = KanjiLookupService.extractUniqueKanji(sourceText);
        if (kanjiChars.isEmpty()) {
            return null;
        }

        VBox sectionBox = new VBox(8);
        sectionBox.getStyleClass().add("study-detail-block");

        Label heading = new Label(localizationManager.get("kanji.chips.heading"));
        heading.getStyleClass().add("study-detail-heading");
        heading.setWrapText(true);
        heading.setMaxWidth(Double.MAX_VALUE);
        heading.setMinHeight(Region.USE_PREF_SIZE);

        FlowPane chipsPane = new FlowPane(8, 8);
        chipsPane.setAlignment(Pos.CENTER_LEFT);
        for (String kanji : kanjiChars) {
            Button chip = new Button(kanji);
            chip.getStyleClass().add("kanji-chip");
            chip.setTooltip(new Tooltip(localizationManager.get("kanji.chips.tooltip", kanji)));
            chip.setOnAction(event -> show(
                    ownerSupplier == null ? null : ownerSupplier.get(),
                    kanji,
                    kanjiLookupService,
                    localizationManager,
                    themeManager,
                    backgroundTaskExecutor,
                    dictionaryLookupService,
                    radicalService,
                    ttsManager,
                    deckService,
                    cardService
            ));
            chipsPane.getChildren().add(chip);
        }

        sectionBox.getChildren().addAll(heading, chipsPane);
        return sectionBox;
    }

    /**
     * Xây dựng dữ liệu điền sẵn {@link CardEditorDialog.CardPrefillData} từ một bản ghi {@link KanjiInfo},
     * dùng chung giữa {@link KanjiDetailDialog} và {@link com.senkoje.presentation.controller.DictionaryController}.
     *
     * @param info thông tin chữ Hán
     * @param localizationManager trình quản lý đa ngôn ngữ
     * @return dữ liệu điền sẵn cho hộp thoại Thêm vào bộ thẻ
     */
    public static CardEditorDialog.CardPrefillData buildKanjiCardPrefill(
            KanjiInfo info,
            LocalizationManager localizationManager
    ) {
        Objects.requireNonNull(info, "info must not be null");
        boolean viLocale = localizationManager != null
                && "vi".equalsIgnoreCase(localizationManager.getCurrentLanguage());
        List<String> readings = new ArrayList<>();
        readings.addAll(info.onyomi());
        readings.addAll(info.kunyomi());
        String reading = String.join(", ", readings);
        String viMeaning = String.join("; ", info.meaningsVi());
        String enMeaning = String.join("; ", info.meanings());
        String meaning = viLocale
                ? (!viMeaning.isBlank() ? viMeaning : enMeaning)
                : enMeaning;
        String level = info.jlptLevel() != null ? "N" + info.jlptLevel() : "";
        return new CardEditorDialog.CardPrefillData(
                TargetLanguage.JA,
                CardType.VOCABULARY,
                info.kanji(),
                reading,
                meaning,
                "Kanji",
                "",
                level,
                List.of()
        );
    }

    private static void openAddKanjiCardDialog(
            Window owner,
            List<Deck> availableDecks,
            CardEditorDialog.CardPrefillData prefill,
            DeckService deckService,
            CardService cardService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            Label statusMessageLabel
    ) {
        Optional<CardEditorDialog.CardFormData> formOpt = CardEditorDialog.showForNewCard(
                owner,
                availableDecks,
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
                        DialogHelper.showError(owner, exception.getMessage(), localizationManager, themeManager);
                        return Optional.empty();
                    }
                },
                localizationManager,
                themeManager
        );
        formOpt.ifPresent(form -> backgroundTaskExecutor.runAsync(
                () -> {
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
                    return deckService.getDeck(form.deckId()).map(Deck::title).orElse("#" + form.deckId());
                },
                deckTitle -> {
                    statusMessageLabel.setText(localizationManager.get(
                            "dictionary.status.cardSaved", form.term(), deckTitle));
                    statusMessageLabel.setVisible(true);
                    statusMessageLabel.setManaged(true);
                },
                error -> {
                    statusMessageLabel.setText(localizationManager.get("dictionary.status.saveFailed"));
                    statusMessageLabel.setVisible(true);
                    statusMessageLabel.setManaged(true);
                }
        ));
    }

    private static void applySourceBadge(
            Label badge,
            KanjiDataSource source,
            LocalizationManager localizationManager
    ) {
        badge.getStyleClass().removeAll("kanji-badge-offline", "kanji-badge-cache", "kanji-badge-online");
        switch (source) {
            case OFFLINE_DATASET -> {
                badge.setText(localizationManager.get("kanji.source.offline"));
                badge.getStyleClass().add("kanji-badge-offline");
            }
            case ONLINE_CACHE -> {
                badge.setText(localizationManager.get("kanji.source.cache"));
                badge.getStyleClass().add("kanji-badge-cache");
            }
            case ONLINE_API -> {
                badge.setText(localizationManager.get("kanji.source.online"));
                badge.getStyleClass().add("kanji-badge-online");
            }
        }
    }

    private static String formatList(List<String> values, String delimiter, String fallback) {
        if (values == null || values.isEmpty()) {
            return fallback;
        }
        return String.join(delimiter, values);
    }

    /**
     * Bản ghi gói các thành phần chính của nội dung hộp thoại Kanji phục vụ kiểm thử tự động.
     */
    public record KanjiInspectorContent(
            VBox root,
            Label heroLabel,
            Label sourceBadge,
            Label strokesBadge,
            Label jlptBadge,
            Label hanVietBadge,
            KanjiStrokeOrderView strokeOrderView,
            Label radicalsValue,
            Label onyomiValue,
            Label kunyomiValue,
            Label meaningsValue,
            ToggleButton toggleEnglishButton,
            Label englishMeaningsValue,
            Button fetchOnlineButton,
            VBox detailsBox,
            Label statusMessageLabel
    ) {
    }

    /**
     * Bản ghi gói thực thể Dialog, ScrollPane và nội dung chi tiết Kanji phục vụ hiển thị và kiểm thử.
     */
    public record KanjiDialogHandle(
            Dialog<Void> dialog,
            ScrollPane scrollPane,
            KanjiInspectorContent content
    ) {
    }
}
