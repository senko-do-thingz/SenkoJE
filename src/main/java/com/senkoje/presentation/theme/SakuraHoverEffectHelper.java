package com.senkoje.presentation.theme;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;
import javafx.animation.Animation;
import javafx.animation.FadeTransition;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.ParallelTransition;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.collections.ListChangeListener;
import javafx.geometry.Bounds;
import javafx.geometry.Insets;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.IndexedCell;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Background;
import javafx.scene.layout.BackgroundFill;
import javafx.scene.layout.CornerRadii;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.RadialGradient;
import javafx.scene.paint.Stop;
import javafx.scene.shape.Rectangle;
import javafx.stage.Window;
import javafx.util.Duration;

/**
 * Tiện ích hiệu ứng ánh hồng hoa anh đào (Sakura) mượt theo con trỏ chuột trên toàn bộ ứng dụng SenkoJE.
 * Quy tắc tuyệt đối: mọi lớp ánh sáng đều vẽ ở lớp nền (index 0 hoặc thuộc tính Background của Region),
 * không bao giờ đặt lớp phủ lên trên văn bản, biểu tượng hay phần tử con để giữ độ tương phản sắc nét 100%.
 */
public final class SakuraHoverEffectHelper {

    public static final String SIDEBAR_HOVER_PILL_ID = "sidebarHoverPill";
    public static final String CURSOR_AMBIENT_AURA_ID = "cursorAmbientAura";

    private static final String CURSOR_GLOW_INSTALLED_KEY = "senko.sakura.cursorGlowInstalled";
    private static final String BASE_BACKGROUND_KEY = "senko.sakura.baseBackground";
    private static final String PILL_ANIMATION_KEY = "senko.sakura.pillAnimation";
    private static final String AURA_FADE_KEY = "senko.sakura.auraFade";
    private static final String SCENE_WATCHED_KEY = "senko.sakura.sceneStylesheetWatched";
    private static final String WINDOW_WATCHED_KEY = "senko.sakura.windowFocusWatched";
    private static final String BOUNDS_CLIP_INSTALLED_KEY = "senko.sakura.boundsClipInstalled";
    private static final String AMBIENT_AURA_INSTALLED_KEY = "senko.sakura.ambientAuraInstalled";
    private static final String ROUNDED_CLIP_INSTALLED_KEY = "senko.sakura.roundedClipInstalled";
    private static final String VIEWPORT_CLIP_INSTALLED_KEY = "senko.sakura.viewportClipInstalled";
    private static final String AUTO_MIN_WIDTH_INSTALLED_KEY = "senko.sakura.autoMinWidthInstalled";
    private static final String AUTO_MIN_WIDTH_PENDING_KEY = "senko.sakura.autoMinWidthPending";

    private static final double DEFAULT_CORNER_RADIUS = 12.0;
    private static final double AURA_DIAMETER = 560.0;
    // Vùng trễ 2px tránh dao động minWidth do làm tròn bán điểm ảnh khi kéo thanh chia
    private static final double AUTO_MIN_WIDTH_HYSTERESIS_PX = 2.0;

    private static final Set<Region> TRACKED_GLOW_REGIONS =
            Collections.newSetFromMap(new WeakHashMap<>());

    private SakuraHoverEffectHelper() {
    }

    /**
     * Đăng ký lắng nghe sự kiện đổi chủ đề Sáng/Tối từ ThemeManager để đặt lại ngay nền đệm
     * của toàn bộ thẻ đang gắn hiệu ứng ánh hồng, tránh tồn đọng màu nền của chủ đề cũ.
     *
     * @param themeManager trình quản lý chủ đề ứng dụng
     */
    public static void bindThemeReset(ThemeManager themeManager) {
        if (themeManager == null) {
            return;
        }
        themeManager.themeProperty().addListener((obs, oldTheme, newTheme) -> resetAllTrackedGlows());
    }

    /**
     * Đặt lại toàn bộ nền ánh hồng đang hoạt động về null để CSS chủ đề mới nắm quyền điều khiển sạch sẽ.
     */
    public static void resetAllTrackedGlows() {
        Iterator<Region> iterator = TRACKED_GLOW_REGIONS.iterator();
        while (iterator.hasNext()) {
            Region region = iterator.next();
            if (region != null) {
                clearCursorGlow(region);
            }
        }
    }

    /**
     * Gắn hiệu ứng vầng sáng hồng xuyên tâm theo con trỏ cho ô danh sách hoặc hàng bảng ({@link IndexedCell}).
     * Tự động bỏ qua và xóa nền ánh hồng ngay lập tức khi ô trống hoặc không có dữ liệu.
     *
     * @param cell hàng bảng hoặc ô danh sách cần gắn hiệu ứng ánh hồng
     */
    public static void installCellCursorGlow(IndexedCell<?> cell) {
        installCursorGlow(cell);
    }

    /**
     * Kiểm tra một Region có đang được gắn hiệu ứng ánh hồng theo con trỏ hay không.
     *
     * @param target vùng giao diện cần kiểm tra
     * @return true nếu đã gắn hiệu ứng ánh hồng theo con trỏ
     */
    public static boolean isCursorGlowInstalled(Region target) {
        return target != null && Boolean.TRUE.equals(target.getProperties().get(CURSOR_GLOW_INSTALLED_KEY));
    }

    /**
     * Gắn hiệu ứng vầng sáng hồng xuyên tâm chạy theo con trỏ chuột vào lớp Background phía sau nội dung của Region.
     * An toàn khi gọi nhiều lần (idempotent) và không ghi đè các bộ lắng nghe chuột hiện có của Region.
     * Tự động chặn hiệu ứng đối với các ô/hàng rỗng ({@link IndexedCell}) để không bao giờ phát sáng vùng trống.
     *
     * @param target thẻ, nút hoặc hàng giao diện cần gắn ánh hồng theo con trỏ
     */
    public static void installCursorGlow(Region target) {
        if (target == null || Boolean.TRUE.equals(target.getProperties().get(CURSOR_GLOW_INSTALLED_KEY))) {
            return;
        }
        target.getProperties().put(CURSOR_GLOW_INSTALLED_KEY, Boolean.TRUE);
        TRACKED_GLOW_REGIONS.add(target);

        // Nếu là TableRow, TableCell hoặc ListCell thì tự động xóa ánh hồng ngay khi ô bị tái chế thành rỗng
        if (target instanceof IndexedCell<?> cell) {
            cell.emptyProperty().addListener((obs, wasEmpty, isNowEmpty) -> {
                if (Boolean.TRUE.equals(isNowEmpty) || cell.getItem() == null) {
                    clearCursorGlow(cell);
                }
            });
            cell.itemProperty().addListener((obs, oldItem, newItem) -> {
                if (newItem == null || cell.isEmpty()) {
                    clearCursorGlow(cell);
                }
            });
            if (cell.isEmpty() || cell.getItem() == null) {
                clearCursorGlow(cell);
            }
        }

        // Theo dõi thay đổi stylesheet trên Scene để tự động xóa nền đệm khi đổi Dark/Light Mode
        WeakReference<Region> targetRef = new WeakReference<>(target);
        target.sceneProperty().addListener((obs, oldScene, newScene) -> {
            Region current = targetRef.get();
            if (current != null) {
                clearCursorGlow(current);
                if (newScene != null) {
                    watchSceneStylesheets(newScene);
                }
            }
        });
        if (target.getScene() != null) {
            watchSceneStylesheets(target.getScene());
        }

        // Xóa ngay ánh hồng khi mất trạng thái di chuột, bị vô hiệu hóa hoặc mở menu ngữ cảnh
        target.hoverProperty().addListener((obs, wasHovered, isNowHovered) -> {
            if (!Boolean.TRUE.equals(isNowHovered)) {
                clearCursorGlow(target);
            }
        });
        target.disabledProperty().addListener((obs, wasDisabled, isNowDisabled) -> {
            if (Boolean.TRUE.equals(isNowDisabled)) {
                clearCursorGlow(target);
            }
        });
        target.addEventFilter(ContextMenuEvent.CONTEXT_MENU_REQUESTED, event -> clearCursorGlow(target));

        // Dùng bộ lọc sự kiện (addEventFilter) để các nút/vùng con không nuốt sự kiện nhấn hoặc thả chuột
        target.addEventFilter(MouseEvent.MOUSE_ENTERED, event -> {
            if (!target.isDisabled() && isWindowFocusedOrDetached(target)) {
                applyCursorGlowAt(target, event.getX(), event.getY());
            }
        });
        target.addEventFilter(MouseEvent.MOUSE_MOVED, event -> {
            if (!target.isDisabled() && target.isHover() && isWindowFocusedOrDetached(target)) {
                applyCursorGlowAt(target, event.getX(), event.getY());
            }
        });
        // Giữ vầng sáng hồng xuyên suốt thao tác nhấn/kéo bôi đen văn bản (không giật về nền xám phẳng)
        target.addEventFilter(MouseEvent.MOUSE_PRESSED, event -> {
            if (!target.isDisabled()
                    && !event.isPopupTrigger()
                    && target.isHover()
                    && isWindowFocusedOrDetached(target)) {
                applyCursorGlowAt(target, event.getX(), event.getY());
            }
        });
        target.addEventFilter(MouseEvent.MOUSE_DRAGGED, event -> {
            if (!target.isDisabled()
                    && (target.isHover() || isPointWithinRegion(target, event.getX(), event.getY()))
                    && isWindowFocusedOrDetached(target)) {
                applyCursorGlowAt(target, event.getX(), event.getY());
            }
        });
        target.addEventFilter(MouseEvent.MOUSE_RELEASED, event -> {
            if (!target.isDisabled()
                    && target.isHover()
                    && !event.isPopupTrigger()
                    && isWindowFocusedOrDetached(target)) {
                applyCursorGlowAt(target, event.getX(), event.getY());
            } else {
                clearCursorGlow(target);
            }
        });
        target.addEventFilter(MouseEvent.MOUSE_EXITED, event -> clearCursorGlow(target));
    }

    /**
     * Gắn đệ quy hiệu ứng ánh hồng theo con trỏ cho tất cả Region trong cây con khớp ít nhất một lớp CSS chỉ định.
     *
     * @param root nút gốc cần duyệt
     * @param matchingStyleClasses danh sách lớp CSS mục tiêu (ví dụ metric-card, card-panel, secondary-button)
     */
    public static void installCursorGlowInSubtree(Parent root, String... matchingStyleClasses) {
        if (root == null || matchingStyleClasses == null || matchingStyleClasses.length == 0) {
            return;
        }
        List<String> targetClasses = Arrays.asList(matchingStyleClasses);
        walkAndInstall(root, targetClasses);
    }

    /**
     * Áp dụng tức thì vầng sáng hồng xuyên tâm tại tọa độ cục bộ (localX, localY) vào Background của Region.
     * Giữ nguyên toàn bộ BackgroundFill và CornerRadii gốc từ CSS và chỉ nối thêm lớp ánh hồng ở phía sau chữ.
     *
     * @param target vùng giao diện cần vẽ vầng sáng nền
     * @param localX tọa độ X của con trỏ trong hệ tọa độ cục bộ của target
     * @param localY tọa độ Y của con trỏ trong hệ tọa độ cục bộ của target
     */
    public static void applyCursorGlowAt(Region target, double localX, double localY) {
        if (target == null) {
            return;
        }
        if (isEmptyCell(target)) {
            clearCursorGlow(target);
            return;
        }
        Background baseBackground = (Background) target.getProperties().get(BASE_BACKGROUND_KEY);
        if (baseBackground == null) {
            if (target.getBackground() == null) {
                target.applyCss();
            }
            baseBackground = target.getBackground();
            // Tuyệt đối không phủ vầng sáng đơn độc khi chưa có nền CSS đặc gốc (tránh thẻ bị xám/trong suốt)
            if (baseBackground == null || baseBackground.getFills().isEmpty()) {
                return;
            }
            target.getProperties().put(BASE_BACKGROUND_KEY, baseBackground);
        }

        double width = target.getWidth() > 0 ? target.getWidth() : Math.max(target.getPrefWidth(), 160.0);
        double height = target.getHeight() > 0 ? target.getHeight() : Math.max(target.getPrefHeight(), 48.0);
        double radius = Math.max(56.0, 0.65 * Math.max(width, height));

        boolean lightMode = isLightThemeActive(target);
        Color centerColor = lightMode
                ? Color.rgb(236, 72, 153, 0.10)
                : Color.rgb(255, 107, 157, 0.13);
        Color midColor = lightMode
                ? Color.rgb(244, 114, 182, 0.03)
                : Color.rgb(255, 107, 157, 0.04);

        RadialGradient spotlight = new RadialGradient(
                0.0,
                0.0,
                localX,
                localY,
                radius,
                false,
                CycleMethod.NO_CYCLE,
                new Stop(0.0, centerColor),
                new Stop(0.45, midColor),
                new Stop(1.0, Color.TRANSPARENT)
        );

        List<BackgroundFill> mergedFills = new ArrayList<>();
        CornerRadii radii = new CornerRadii(DEFAULT_CORNER_RADIUS);
        Insets insets = Insets.EMPTY;

        if (baseBackground != null && !baseBackground.getFills().isEmpty()) {
            mergedFills.addAll(baseBackground.getFills());
            BackgroundFill referenceFill = baseBackground.getFills().getLast();
            if (referenceFill.getRadii() != null) {
                radii = referenceFill.getRadii();
            }
            if (referenceFill.getInsets() != null) {
                insets = referenceFill.getInsets();
            }
        }

        mergedFills.add(new BackgroundFill(spotlight, radii, insets));
        Background nextBackground = baseBackground != null && !baseBackground.getImages().isEmpty()
                ? new Background(mergedFills, baseBackground.getImages())
                : new Background(mergedFills.toArray(new BackgroundFill[0]));
        target.setBackground(nextBackground);
    }

    /**
     * Khôi phục nền đặc gốc đã lưu đệm trong lúc nhấn chuột mà không xóa bộ đệm,
     * đảm bảo thẻ giữ nguyên màu nền tối/sáng đặc và không bao giờ nhấp nháy trong suốt.
     */
    private static void restoreBaseBackgroundPreservingCache(Region target) {
        if (target == null) {
            return;
        }
        Background baseBackground = (Background) target.getProperties().get(BASE_BACKGROUND_KEY);
        if (baseBackground != null && !baseBackground.getFills().isEmpty()) {
            target.setBackground(baseBackground);
        }
    }

    /**
     * Xóa lớp ánh hồng nền và trả lại toàn quyền điều khiển nền cho stylesheet CSS.
     *
     * @param target vùng giao diện cần khôi phục nền CSS
     */
    public static void clearCursorGlow(Region target) {
        if (target == null) {
            return;
        }
        target.getProperties().remove(BASE_BACKGROUND_KEY);
        target.setBackground(null);
    }

    /**
     * Cấu hình viên thuốc ánh hồng trượt mượt (#sidebarHoverPill) nằm tuyệt đối ở chỉ số 0 phía sau
     * danh sách 9 nút điều hướng thanh bên.
     *
     * @param navLayerHost khung StackPane bọc cả viên thuốc nền và cột nút điều hướng
     * @param hoverPill nút Region đại diện cho viên thuốc ánh hồng trượt nền
     * @param navButtons danh sách các nút điều hướng cần theo dõi khi di chuột
     */
    public static void installSidebarHoverPill(
            StackPane navLayerHost,
            Region hoverPill,
            List<Button> navButtons
    ) {
        Objects.requireNonNull(navLayerHost, "navLayerHost must not be null");
        Objects.requireNonNull(hoverPill, "hoverPill must not be null");
        Objects.requireNonNull(navButtons, "navButtons must not be null");

        hoverPill.setId(SIDEBAR_HOVER_PILL_ID);
        if (!hoverPill.getStyleClass().contains("sidebar-hover-pill")) {
            hoverPill.getStyleClass().add("sidebar-hover-pill");
        }
        hoverPill.setMouseTransparent(true);
        hoverPill.setManaged(false);
        hoverPill.setOpacity(0.0);
        // Cắt vùng hiển thị/bắt sự kiện chuột gọn trong navLayerHost để viên thuốc trượt không bao giờ tràn biên
        installBoundsClip(navLayerHost);

        // Đảm bảo tuyệt đối viên thuốc trượt luôn nằm ở chỉ số 0 phía sau mọi nút điều hướng
        if (!navLayerHost.getChildren().contains(hoverPill)) {
            navLayerHost.getChildren().add(0, hoverPill);
        } else if (navLayerHost.getChildren().indexOf(hoverPill) != 0) {
            navLayerHost.getChildren().remove(hoverPill);
            navLayerHost.getChildren().add(0, hoverPill);
        }

        for (Button button : navButtons) {
            if (button == null) {
                continue;
            }
            button.addEventHandler(MouseEvent.MOUSE_ENTERED,
                    event -> glideSidebarPillTo(navLayerHost, hoverPill, button, true));
            button.addEventHandler(MouseEvent.MOUSE_MOVED,
                    event -> {
                        if (button.getStyleClass().contains("nav-button-active")) {
                            fadeOutSidebarPill(hoverPill, true);
                        } else if (hoverPill.getOpacity() < 0.05) {
                            glideSidebarPillTo(navLayerHost, hoverPill, button, true);
                        }
                    });
        }

        navLayerHost.addEventHandler(MouseEvent.MOUSE_EXITED, event -> fadeOutSidebarPill(hoverPill, true));
    }

    /**
     * Di chuyển viên thuốc ánh hồng nền tới đúng vị trí của nút điều hướng đang được di chuột qua.
     * Nếu nút đó đang ở trạng thái kích hoạt (nav-button-active), viên thuốc sẽ tự mờ dần để tránh trùng lặp.
     *
     * @param navLayerHost khung StackPane chứa viên thuốc nền
     * @param hoverPill viên thuốc nền (#sidebarHoverPill)
     * @param targetButton nút điều hướng mục tiêu
     * @param animated true để trượt mượt 125ms, false để đặt tức thì
     */
    public static void glideSidebarPillTo(
            StackPane navLayerHost,
            Region hoverPill,
            Button targetButton,
            boolean animated
    ) {
        if (navLayerHost == null || hoverPill == null || targetButton == null) {
            return;
        }
        if (targetButton.getStyleClass().contains("nav-button-active")) {
            fadeOutSidebarPill(hoverPill, animated);
            return;
        }

        Point2D origin = computeRelativeOrigin(navLayerHost, targetButton);
        double width = targetButton.getWidth() > 0 ? targetButton.getWidth() : Math.max(targetButton.prefWidth(-1), 48.0);
        double height = targetButton.getHeight() > 0 ? targetButton.getHeight() : Math.max(targetButton.prefHeight(-1), 38.0);

        stopStoredAnimation(hoverPill, PILL_ANIMATION_KEY);
        hoverPill.resize(width, height);
        hoverPill.setPrefWidth(width);
        hoverPill.setMinWidth(width);
        hoverPill.setMaxWidth(width);

        boolean shouldAnimate = animated
                && hoverPill.getOpacity() > 0.05
                && isShowingInWindow(navLayerHost);

        if (!shouldAnimate) {
            hoverPill.setPrefHeight(height);
            hoverPill.setMinHeight(height);
            hoverPill.setMaxHeight(height);
            hoverPill.setTranslateX(origin.getX());
            hoverPill.setTranslateY(origin.getY());
            if (animated && isShowingInWindow(navLayerHost)) {
                FadeTransition fadeIn = new FadeTransition(Duration.millis(110), hoverPill);
                fadeIn.setFromValue(hoverPill.getOpacity());
                fadeIn.setToValue(1.0);
                fadeIn.setInterpolator(MotionHelper.EASE_OUT_CUBIC);
                fadeIn.setOnFinished(event -> {
                    hoverPill.setOpacity(1.0);
                    clearStoredAnimation(hoverPill, PILL_ANIMATION_KEY, fadeIn);
                });
                storeAndPlay(hoverPill, PILL_ANIMATION_KEY, fadeIn);
            } else {
                hoverPill.setOpacity(1.0);
            }
            return;
        }

        Timeline glide = new Timeline(
                new KeyFrame(Duration.ZERO,
                        new KeyValue(hoverPill.translateXProperty(), hoverPill.getTranslateX()),
                        new KeyValue(hoverPill.translateYProperty(), hoverPill.getTranslateY()),
                        new KeyValue(hoverPill.prefHeightProperty(), hoverPill.getPrefHeight()),
                        new KeyValue(hoverPill.opacityProperty(), hoverPill.getOpacity())),
                new KeyFrame(Duration.millis(125),
                        new KeyValue(hoverPill.translateXProperty(), origin.getX(), MotionHelper.EASE_OUT_CUBIC),
                        new KeyValue(hoverPill.translateYProperty(), origin.getY(), MotionHelper.EASE_OUT_CUBIC),
                        new KeyValue(hoverPill.prefHeightProperty(), height, MotionHelper.EASE_OUT_CUBIC),
                        new KeyValue(hoverPill.opacityProperty(), 1.0, MotionHelper.EASE_OUT_CUBIC))
        );
        glide.setOnFinished(event -> {
            hoverPill.setTranslateX(origin.getX());
            hoverPill.setTranslateY(origin.getY());
            hoverPill.setPrefHeight(height);
            hoverPill.setMinHeight(height);
            hoverPill.setMaxHeight(height);
            hoverPill.resize(width, height);
            hoverPill.setOpacity(1.0);
            clearStoredAnimation(hoverPill, PILL_ANIMATION_KEY, glide);
        });
        storeAndPlay(hoverPill, PILL_ANIMATION_KEY, glide);
    }

    /**
     * Làm mờ dần viên thuốc ánh hồng nền thanh bên khi rời chuột hoặc nhấn chọn mục đang hoạt động.
     *
     * @param hoverPill viên thuốc nền (#sidebarHoverPill)
     * @param animated true để mờ dần trong 125ms, false để ẩn ngay lập tức
     */
    public static void fadeOutSidebarPill(Region hoverPill, boolean animated) {
        if (hoverPill == null) {
            return;
        }
        stopStoredAnimation(hoverPill, PILL_ANIMATION_KEY);
        if (!animated || !isShowingInWindow(hoverPill)) {
            hoverPill.setOpacity(0.0);
            hoverPill.setMinWidth(0.0);
            hoverPill.setPrefWidth(0.0);
            hoverPill.resize(0.0, hoverPill.getHeight());
            return;
        }
        FadeTransition fadeOut = new FadeTransition(Duration.millis(125), hoverPill);
        fadeOut.setFromValue(hoverPill.getOpacity());
        fadeOut.setToValue(0.0);
        fadeOut.setInterpolator(MotionHelper.EASE_OUT_CUBIC);
        fadeOut.setOnFinished(event -> {
            hoverPill.setOpacity(0.0);
            clearStoredAnimation(hoverPill, PILL_ANIMATION_KEY, fadeOut);
        });
        storeAndPlay(hoverPill, PILL_ANIMATION_KEY, fadeOut);
    }

    /**
     * Gắn vầng hào quang ánh hồng nền dịu nhẹ (#cursorAmbientAura) ở chỉ số 0 phía sau vùng nội dung chính,
     * di chuyển mượt theo tọa độ chuột trên nền không gian làm việc mà không che phủ bất kỳ thẻ hay chữ nào.
     *
     * @param contentHost vùng StackPane chứa màn hình nội dung chính
     * @return nút Region đại diện cho vầng hào quang nền đã gắn tại chỉ số 0
     */
    public static Region installWorkspaceAmbientAura(StackPane contentHost) {
        Objects.requireNonNull(contentHost, "contentHost must not be null");
        Region existing = findExistingAura(contentHost);
        Region aura = existing != null ? existing : new Region();
        aura.setId(CURSOR_AMBIENT_AURA_ID);
        if (!aura.getStyleClass().contains("cursor-ambient-aura")) {
            aura.getStyleClass().add("cursor-ambient-aura");
        }
        aura.setMouseTransparent(true);
        aura.setPickOnBounds(false);
        aura.setManaged(false);
        aura.resize(AURA_DIAMETER, AURA_DIAMETER);
        aura.setPrefSize(AURA_DIAMETER, AURA_DIAMETER);
        aura.setOpacity(0.0);

        // Bắt buộc cắt vùng giới hạn của contentHost để hào quang nền không mở rộng bounds sang chặn chuột thanh bên
        installBoundsClip(contentHost);

        if (!contentHost.getChildren().contains(aura)) {
            contentHost.getChildren().add(0, aura);
        } else if (contentHost.getChildren().indexOf(aura) != 0) {
            contentHost.getChildren().remove(aura);
            contentHost.getChildren().add(0, aura);
        }

        if (!Boolean.TRUE.equals(contentHost.getProperties().get(AMBIENT_AURA_INSTALLED_KEY))) {
            contentHost.getProperties().put(AMBIENT_AURA_INSTALLED_KEY, Boolean.TRUE);
            contentHost.addEventFilter(MouseEvent.MOUSE_MOVED, event -> updateAuraPosition(aura, event.getX(), event.getY()));
            contentHost.addEventFilter(MouseEvent.MOUSE_ENTERED, event -> updateAuraPosition(aura, event.getX(), event.getY()));
            contentHost.addEventFilter(MouseEvent.MOUSE_PRESSED, event -> updateAuraPosition(aura, event.getX(), event.getY()));
            contentHost.addEventFilter(MouseEvent.MOUSE_DRAGGED, event -> updateAuraPosition(aura, event.getX(), event.getY()));
            contentHost.addEventHandler(MouseEvent.MOUSE_EXITED, event -> fadeAura(aura, 0.0));
        }
        return aura;
    }

    /**
     * Cập nhật vị trí vầng hào quang nền theo tọa độ con trỏ chuột trong khung contentHost.
     *
     * @param aura vùng hào quang nền (#cursorAmbientAura)
     * @param localX tọa độ X trong contentHost
     * @param localY tọa độ Y trong contentHost
     */
    public static void updateAuraPosition(Region aura, double localX, double localY) {
        if (aura == null) {
            return;
        }
        aura.resize(AURA_DIAMETER, AURA_DIAMETER);
        aura.setTranslateX(localX - (AURA_DIAMETER / 2.0));
        aura.setTranslateY(localY - (AURA_DIAMETER / 2.0));
        if (aura.getOpacity() < 0.99) {
            fadeAura(aura, 1.0);
        }
    }

    private static void fadeAura(Region aura, double targetOpacity) {
        stopStoredAnimation(aura, AURA_FADE_KEY);
        if (!isShowingInWindow(aura)) {
            aura.setOpacity(targetOpacity);
            return;
        }
        FadeTransition fade = new FadeTransition(Duration.millis(140), aura);
        fade.setFromValue(aura.getOpacity());
        fade.setToValue(targetOpacity);
        fade.setInterpolator(MotionHelper.EASE_OUT_CUBIC);
        fade.setOnFinished(event -> {
            aura.setOpacity(targetOpacity);
            clearStoredAnimation(aura, AURA_FADE_KEY, fade);
        });
        storeAndPlay(aura, AURA_FADE_KEY, fade);
    }

    private static void installBoundsClip(Region container) {
        if (container == null || Boolean.TRUE.equals(container.getProperties().get(BOUNDS_CLIP_INSTALLED_KEY))) {
            return;
        }
        container.getProperties().put(BOUNDS_CLIP_INSTALLED_KEY, Boolean.TRUE);
        Rectangle clip = new Rectangle();
        clip.widthProperty().bind(container.widthProperty());
        clip.heightProperty().bind(container.heightProperty());
        container.setClip(clip);
    }

    /**
     * Gắn khung cắt bo tròn bám theo kích thước của Region để nội dung bên trong không bao giờ tràn góc vuông
     * đè lên đường viền bo tròn. An toàn khi gọi nhiều lần (idempotent).
     *
     * @param region vùng giao diện cần cắt bo tròn
     * @param radius bán kính bo tròn tính bằng pixel
     */
    public static void installRoundedClip(Region region, double radius) {
        if (region == null) {
            return;
        }
        double safeRadius = Math.max(0.0, radius);
        double arc = safeRadius * 2.0;
        if (Boolean.TRUE.equals(region.getProperties().get(ROUNDED_CLIP_INSTALLED_KEY))
                && region.getClip() instanceof Rectangle existingClip) {
            existingClip.setArcWidth(arc);
            existingClip.setArcHeight(arc);
            return;
        }
        region.getProperties().put(ROUNDED_CLIP_INSTALLED_KEY, Boolean.TRUE);
        Rectangle clip = new Rectangle();
        clip.widthProperty().bind(region.widthProperty());
        clip.heightProperty().bind(region.heightProperty());
        clip.setArcWidth(arc);
        clip.setArcHeight(arc);
        region.setClip(clip);
    }

    /**
     * Gắn khung cắt bo tròn lên vùng hiển thị bên trong (.viewport) của ScrollPane ngay khi skin được tạo,
     * giữ nguyên viền 1px bên ngoài sắc nét đồng thời ngăn nội dung cuộn tràn khỏi bốn góc bo tròn.
     *
     * @param scrollPane khung cuộn cần cắt bo tròn phần viewport bên trong
     * @param radius bán kính bo tròn cho viewport bên trong (thường nhỏ hơn viền ngoài 1px)
     */
    public static void installScrollPaneViewportRoundedClip(ScrollPane scrollPane, double radius) {
        if (scrollPane == null) {
            return;
        }
        double safeRadius = Math.max(0.0, radius);
        Runnable applyToViewport = () -> {
            Region viewport = findScrollPaneViewport(scrollPane);
            if (viewport != null) {
                installRoundedClip(viewport, safeRadius);
            }
        };
        applyToViewport.run();
        if (Boolean.TRUE.equals(scrollPane.getProperties().get(VIEWPORT_CLIP_INSTALLED_KEY))) {
            return;
        }
        scrollPane.getProperties().put(VIEWPORT_CLIP_INSTALLED_KEY, Boolean.TRUE);
        scrollPane.skinProperty().addListener((obs, oldSkin, newSkin) -> {
            if (newSkin != null) {
                applyToViewport.run();
            }
        });
        scrollPane.sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene != null) {
                applyToViewport.run();
            }
        });
    }

    private static Region findScrollPaneViewport(ScrollPane scrollPane) {
        Node lookedUp = scrollPane.lookup(".viewport");
        if (lookedUp instanceof Region viewportRegion) {
            return viewportRegion;
        }
        for (Node child : scrollPane.getChildrenUnmodifiable()) {
            if (child instanceof Region region && region.getStyleClass().contains("viewport")) {
                return region;
            }
        }
        return null;
    }

    /**
     * Tự động đồng bộ chiều rộng tối thiểu (minWidth) của ScrollPane với chiều rộng tối thiểu thực tế
     * của vùng nội dung bên trong (cộng thêm lề và khoảng dự phòng thanh cuộn dọc) trên các sự kiện ngữ nghĩa
     * ổn định (gắn vào Scene, thay đổi insets hoặc yêu cầu tường minh từ controller), tuyệt đối không lắng nghe
     * needsLayoutProperty() để tránh vòng lặp phản hồi bố cục gây nhấp nháy khi người dùng kéo thanh chia SplitPane.
     *
     * @param scrollPane khung cuộn bên phải của SplitPane
     * @param content vùng nội dung chính bên trong ScrollPane
     * @param floorMinWidth ngưỡng chiều rộng tối thiểu sàn tính bằng pixel
     */
    public static void installScrollPaneAutoMinWidth(
            ScrollPane scrollPane,
            Region content,
            double floorMinWidth
    ) {
        if (scrollPane == null || content == null) {
            return;
        }
        scrollPane.setSnapToPixel(true);
        content.setSnapToPixel(true);
        syncScrollPaneMinWidthToContent(scrollPane, content, floorMinWidth);
        if (Boolean.TRUE.equals(scrollPane.getProperties().get(AUTO_MIN_WIDTH_INSTALLED_KEY))) {
            return;
        }
        scrollPane.getProperties().put(AUTO_MIN_WIDTH_INSTALLED_KEY, Boolean.TRUE);
        scrollPane.sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene != null) {
                scheduleScrollPaneMinWidthSync(scrollPane, content, floorMinWidth);
            }
        });
        scrollPane.insetsProperty().addListener((obs, oldInsets, newInsets) ->
                scheduleScrollPaneMinWidthSync(scrollPane, content, floorMinWidth));
    }

    /**
     * Lên lịch gom (coalesce) một lượt đồng bộ minWidth duy nhất trên mỗi nhịp xung JavaFX
     * để nhiều cập nhật liên tiếp (chọn mục, đổi ngôn ngữ, thay đổi nội dung) không gây bố cục lại dư thừa.
     *
     * @param scrollPane khung cuộn cần cập nhật minWidth
     * @param content vùng nội dung bên trong ScrollPane
     * @param floorMinWidth ngưỡng chiều rộng tối thiểu sàn tính bằng pixel
     */
    public static void scheduleScrollPaneMinWidthSync(
            ScrollPane scrollPane,
            Region content,
            double floorMinWidth
    ) {
        if (scrollPane == null || content == null) {
            return;
        }
        if (Boolean.TRUE.equals(scrollPane.getProperties().get(AUTO_MIN_WIDTH_PENDING_KEY))) {
            return;
        }
        scrollPane.getProperties().put(AUTO_MIN_WIDTH_PENDING_KEY, Boolean.TRUE);
        Platform.runLater(() -> {
            scrollPane.getProperties().put(AUTO_MIN_WIDTH_PENDING_KEY, Boolean.FALSE);
            syncScrollPaneMinWidthToContent(scrollPane, content, floorMinWidth);
        });
    }

    /**
     * Đo và cập nhật tức thì chiều rộng tối thiểu của ScrollPane theo chiều rộng tối thiểu thực tế
     * của nội dung bên trong cộng thêm lề ngang và 16px dự phòng cho thanh cuộn dọc, kèm vùng trễ 2px.
     *
     * @param scrollPane khung cuộn cần cập nhật minWidth
     * @param content vùng nội dung bên trong ScrollPane
     * @param floorMinWidth ngưỡng chiều rộng tối thiểu sàn tính bằng pixel
     */
    public static void syncScrollPaneMinWidthToContent(
            ScrollPane scrollPane,
            Region content,
            double floorMinWidth
    ) {
        if (scrollPane == null || content == null) {
            return;
        }
        if (scrollPane.getScene() != null) {
            content.applyCss();
        }
        Insets insets = scrollPane.getInsets();
        double horizontalInsets = insets != null ? insets.getLeft() + insets.getRight() : 4.0;
        double measuredContentMin = content.minWidth(-1);
        if (Double.isNaN(measuredContentMin) || Double.isInfinite(measuredContentMin) || measuredContentMin < 0.0) {
            measuredContentMin = 0.0;
        }
        double targetMinWidth = Math.max(floorMinWidth, Math.ceil(measuredContentMin + horizontalInsets + 16.0));
        if (Math.abs(scrollPane.getMinWidth() - targetMinWidth) >= AUTO_MIN_WIDTH_HYSTERESIS_PX) {
            scrollPane.setMinWidth(targetMinWidth);
        }
    }

    private static Region findExistingAura(StackPane contentHost) {
        for (Node child : contentHost.getChildren()) {
            if (child instanceof Region region && CURSOR_AMBIENT_AURA_ID.equals(region.getId())) {
                return region;
            }
        }
        return null;
    }

    private static Point2D computeRelativeOrigin(StackPane host, Node child) {
        Bounds childSceneBounds = child.localToScene(child.getBoundsInLocal());
        if (childSceneBounds != null && host.getScene() != null) {
            Point2D localPoint = host.sceneToLocal(childSceneBounds.getMinX(), childSceneBounds.getMinY());
            if (localPoint != null) {
                return localPoint;
            }
        }
        return new Point2D(child.getLayoutX(), child.getLayoutY());
    }

    private static void walkAndInstall(Parent parent, List<String> targetClasses) {
        if (parent instanceof Region region && hasAnyStyleClass(region, targetClasses)) {
            installCursorGlow(region);
        }
        for (Node child : parent.getChildrenUnmodifiable()) {
            if (child instanceof Parent childParent) {
                walkAndInstall(childParent, targetClasses);
            } else if (child instanceof Region childRegion && hasAnyStyleClass(childRegion, targetClasses)) {
                installCursorGlow(childRegion);
            }
        }
    }

    private static boolean hasAnyStyleClass(Node node, List<String> targetClasses) {
        for (String styleClass : node.getStyleClass()) {
            if (targetClasses.contains(styleClass)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isEmptyCell(Region target) {
        return target instanceof IndexedCell<?> cell && (cell.isEmpty() || cell.getItem() == null);
    }

    private static boolean isPointWithinRegion(Region target, double localX, double localY) {
        if (target == null) {
            return false;
        }
        double width = target.getWidth() > 0.0 ? target.getWidth() : target.getPrefWidth();
        double height = target.getHeight() > 0.0 ? target.getHeight() : target.getPrefHeight();
        return localX >= 0.0 && localY >= 0.0 && localX <= width && localY <= height;
    }

    private static boolean isLightThemeActive(Node node) {
        Scene scene = node == null ? null : node.getScene();
        if (scene == null) {
            return false;
        }
        for (String sheet : scene.getStylesheets()) {
            if (sheet != null && sheet.contains("light-theme.css")) {
                return true;
            }
        }
        return false;
    }

    private static void watchSceneStylesheets(Scene scene) {
        if (Boolean.TRUE.equals(scene.getProperties().get(SCENE_WATCHED_KEY))) {
            return;
        }
        scene.getProperties().put(SCENE_WATCHED_KEY, Boolean.TRUE);
        scene.getStylesheets().addListener((ListChangeListener<String>) change -> resetAllTrackedGlows());
        scene.windowProperty().addListener((obs, oldWindow, newWindow) -> {
            resetAllTrackedGlows();
            if (newWindow != null) {
                watchWindowFocus(newWindow);
            }
        });
        if (scene.getWindow() != null) {
            watchWindowFocus(scene.getWindow());
        }
    }

    private static void watchWindowFocus(Window window) {
        if (window == null || Boolean.TRUE.equals(window.getProperties().get(WINDOW_WATCHED_KEY))) {
            return;
        }
        window.getProperties().put(WINDOW_WATCHED_KEY, Boolean.TRUE);
        window.focusedProperty().addListener((obs, wasFocused, isNowFocused) -> {
            if (!Boolean.TRUE.equals(isNowFocused)) {
                resetAllTrackedGlows();
            }
        });
    }

    private static boolean isWindowFocusedOrDetached(Node node) {
        if (node == null || node.getScene() == null || node.getScene().getWindow() == null) {
            return true;
        }
        Window window = node.getScene().getWindow();
        return !window.isShowing() || window.isFocused();
    }

    private static boolean isShowingInWindow(Node node) {
        return node != null
                && node.getScene() != null
                && node.getScene().getWindow() != null
                && node.getScene().getWindow().isShowing();
    }

    private static void storeAndPlay(Node node, String key, Animation animation) {
        node.getProperties().put(key, animation);
        animation.play();
    }

    private static void stopStoredAnimation(Node node, String key) {
        Object existing = node.getProperties().remove(key);
        if (existing instanceof Animation animation) {
            animation.stop();
        }
    }

    private static void clearStoredAnimation(Node node, String key, Animation expected) {
        if (node.getProperties().get(key) == expected) {
            node.getProperties().remove(key);
        }
    }
}
