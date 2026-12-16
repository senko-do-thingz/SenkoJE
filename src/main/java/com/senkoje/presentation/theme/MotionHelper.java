package com.senkoje.presentation.theme;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import javafx.animation.Animation;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.ParallelTransition;
import javafx.animation.ScaleTransition;
import javafx.animation.SequentialTransition;
import javafx.animation.Timeline;
import javafx.animation.TranslateTransition;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Control;
import javafx.scene.control.DialogPane;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TitledPane;
import javafx.scene.control.skin.ComboBoxListViewSkin;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;
import javafx.stage.WindowEvent;
import javafx.util.Callback;
import javafx.util.Duration;

/**
 * Hệ thống chuyển động mượt 60fps (140ms - 220ms) cho toàn bộ giao diện Hanami Studio.
 * Mọi hiệu ứng đều được lưu theo từng Node và hủy sạch trước khi chạy lại để không bao giờ bị kẹt trạng thái
 * opacity, translateY hay scale khi người dùng nhấp liên tục hoặc chạy kiểm thử giao diện tự động.
 */
public final class MotionHelper {

    /** Đường cong giảm tốc mượt kiểu cubic ease-out cho cảm giác phản hồi sắc nét trên desktop. */
    public static final Interpolator EASE_OUT_CUBIC = Interpolator.SPLINE(0.22, 1.0, 0.36, 1.0);

    /** Thời lượng mặc định (ms) cho hiệu ứng xoay mũi tên và mở popup của ComboBox. */
    static final double DROPDOWN_ANIMATION_MS = 240.0;

    /** Thời lượng mặc định (ms) cho hiệu ứng mở mượt của ContextMenu. */
    static final double CONTEXT_MENU_ANIMATION_MS = 220.0;

    private static final double DROPDOWN_REVEAL_OFFSET_Y = -8.0;
    private static final double COMBO_BOX_START_SCALE_Y = 0.92;
    private static final double CONTEXT_MENU_START_SCALE_Y = 0.94;

    private static final String ACTIVE_ANIMATION_KEY = "senko.motion.activeAnimation";
    private static final String TACTILE_ANIMATION_KEY = "senko.motion.tactileAnimation";
    private static final String TACTILE_INSTALLED_KEY = "senko.motion.tactileInstalled";
    private static final String SMOOTH_DROPDOWN_INSTALLED_KEY = "senko.motion.smoothDropdownInstalled";
    private static final String SMOOTH_CONTEXT_MENU_INSTALLED_KEY = "senko.motion.smoothContextMenuInstalled";
    private static final String POPUP_LIST_ENHANCED_KEY = "senko.motion.popupListEnhanced";
    private static final String ARROW_ROTATION_KEY = "senko.motion.arrowRotation";

    private MotionHelper() {
    }

    /**
     * Dừng mọi hiệu ứng đang chạy trên Node và đặt lại toàn bộ thuộc tính hiển thị về trạng thái chuẩn.
     *
     * @param node nút giao diện cần dừng hiệu ứng và khôi phục
     */
    public static void cancelAndReset(Node node) {
        if (node == null) {
            return;
        }
        stopStoredAnimation(node, ACTIVE_ANIMATION_KEY);
        stopStoredAnimation(node, TACTILE_ANIMATION_KEY);
        resetVisualState(node);
    }

    /**
     * Hiệu ứng chuyển màn hình nhẹ nhàng: hiện dần kết hợp trượt lên 8px trong 160ms.
     *
     * @param node gốc màn hình vừa nạp
     */
    public static void animateScreenEnter(Node node) {
        if (node == null) {
            return;
        }
        stopStoredAnimation(node, ACTIVE_ANIMATION_KEY);

        node.setOpacity(0.0);
        node.setTranslateY(8.0);
        node.setTranslateX(0.0);
        node.setScaleX(1.0);
        node.setScaleY(1.0);

        FadeTransition fade = new FadeTransition(Duration.millis(160), node);
        fade.setFromValue(0.0);
        fade.setToValue(1.0);
        fade.setInterpolator(EASE_OUT_CUBIC);

        TranslateTransition glide = new TranslateTransition(Duration.millis(160), node);
        glide.setFromY(8.0);
        glide.setToY(0.0);
        glide.setInterpolator(EASE_OUT_CUBIC);

        ParallelTransition transition = new ParallelTransition(fade, glide);
        transition.setOnFinished(event -> {
            resetVisualState(node);
            clearStoredAnimation(node, ACTIVE_ANIMATION_KEY, transition);
        });
        storeAndPlay(node, ACTIVE_ANIMATION_KEY, transition);
    }

    /**
     * Hiệu ứng chuyển đổi nội dung mượt khi chọn mục mới trong Từ điển, Ngữ pháp hoặc Bộ kiểm tra từ.
     *
     * @param node vùng chi tiết vừa được cập nhật nội dung
     */
    public static void animateContentSwap(Node node) {
        if (node == null) {
            return;
        }
        stopStoredAnimation(node, ACTIVE_ANIMATION_KEY);

        node.setOpacity(0.25);
        node.setTranslateY(5.0);
        node.setScaleX(1.0);
        node.setScaleY(1.0);

        FadeTransition fade = new FadeTransition(Duration.millis(140), node);
        fade.setFromValue(0.25);
        fade.setToValue(1.0);
        fade.setInterpolator(EASE_OUT_CUBIC);

        TranslateTransition settle = new TranslateTransition(Duration.millis(140), node);
        settle.setFromY(5.0);
        settle.setToY(0.0);
        settle.setInterpolator(EASE_OUT_CUBIC);

        ParallelTransition transition = new ParallelTransition(fade, settle);
        transition.setOnFinished(event -> {
            resetVisualState(node);
            clearStoredAnimation(node, ACTIVE_ANIMATION_KEY, transition);
        });
        storeAndPlay(node, ACTIVE_ANIMATION_KEY, transition);
    }

    /**
     * Hiệu ứng xuất hiện lần lượt có độ trễ nhỏ (25ms) cho các thẻ KPI và thẻ Bento trên Bảng điều khiển.
     *
     * @param nodes danh sách các thẻ cần trình diễn xuất hiện
     */
    public static void animateStaggeredEntrance(List<? extends Node> nodes) {
        if (nodes == null || nodes.isEmpty()) {
            return;
        }
        int index = 0;
        for (Node node : nodes) {
            if (node == null) {
                continue;
            }
            stopStoredAnimation(node, ACTIVE_ANIMATION_KEY);
            // Bắt đầu từ opacity 0.88 và dịch nhẹ 6px để thẻ luôn hiển thị sắc nét ngay khi khởi động, không nhấp nháy rỗng
            node.setOpacity(0.88);
            node.setTranslateY(6.0);
            node.setScaleX(1.0);
            node.setScaleY(1.0);

            FadeTransition fade = new FadeTransition(Duration.millis(150), node);
            fade.setFromValue(0.88);
            fade.setToValue(1.0);
            fade.setInterpolator(EASE_OUT_CUBIC);

            TranslateTransition slide = new TranslateTransition(Duration.millis(150), node);
            slide.setFromY(6.0);
            slide.setToY(0.0);
            slide.setInterpolator(EASE_OUT_CUBIC);

            ParallelTransition transition = new ParallelTransition(fade, slide);
            transition.setDelay(Duration.millis(Math.min(index * 25.0, 150.0)));
            transition.setOnFinished(event -> {
                resetVisualState(node);
                clearStoredAnimation(node, ACTIVE_ANIMATION_KEY, transition);
            });
            storeAndPlay(node, ACTIVE_ANIMATION_KEY, transition);
            index++;
        }
    }

    /**
     * Hiệu ứng mở hộp thoại tinh tế: phóng nhẹ từ 0.96 lên 1.0 kết hợp hiện dần trong 150ms.
     *
     * @param dialogRoot vùng nội dung gốc của hộp thoại
     */
    public static void animateDialogOpen(Node dialogRoot) {
        if (dialogRoot == null) {
            return;
        }
        stopStoredAnimation(dialogRoot, ACTIVE_ANIMATION_KEY);

        dialogRoot.setOpacity(0.0);
        dialogRoot.setScaleX(0.96);
        dialogRoot.setScaleY(0.96);
        dialogRoot.setTranslateY(4.0);

        FadeTransition fade = new FadeTransition(Duration.millis(150), dialogRoot);
        fade.setFromValue(0.0);
        fade.setToValue(1.0);
        fade.setInterpolator(EASE_OUT_CUBIC);

        ScaleTransition scale = new ScaleTransition(Duration.millis(150), dialogRoot);
        scale.setFromX(0.96);
        scale.setFromY(0.96);
        scale.setToX(1.0);
        scale.setToY(1.0);
        scale.setInterpolator(EASE_OUT_CUBIC);

        TranslateTransition glide = new TranslateTransition(Duration.millis(150), dialogRoot);
        glide.setFromY(4.0);
        glide.setToY(0.0);
        glide.setInterpolator(EASE_OUT_CUBIC);

        ParallelTransition transition = new ParallelTransition(fade, scale, glide);
        transition.setOnFinished(event -> {
            resetVisualState(dialogRoot);
            clearStoredAnimation(dialogRoot, ACTIVE_ANIMATION_KEY, transition);
        });
        storeAndPlay(dialogRoot, ACTIVE_ANIMATION_KEY, transition);
    }

    /**
     * Hiệu ứng lật thẻ ghi nhớ hai pha (scaleX 1.0 -> 0.0 -> 1.0 trong ~190ms) với bước đổi mặt ở giữa.
     *
     * @param cardNode khung thẻ ghi nhớ
     * @param onMidpointSwap hành động chuyển nội dung mặt trước sang mặt sau ở điểm giữa
     */
    public static void animateFlashcardFlip(Node cardNode, Runnable onMidpointSwap) {
        if (cardNode == null) {
            if (onMidpointSwap != null) {
                onMidpointSwap.run();
            }
            return;
        }
        stopStoredAnimation(cardNode, ACTIVE_ANIMATION_KEY);
        resetVisualState(cardNode);

        ScaleTransition flipOut = new ScaleTransition(Duration.millis(95), cardNode);
        flipOut.setFromX(1.0);
        flipOut.setToX(0.0);
        flipOut.setInterpolator(Interpolator.EASE_IN);
        flipOut.setOnFinished(event -> {
            if (onMidpointSwap != null) {
                onMidpointSwap.run();
            }
        });

        ScaleTransition flipIn = new ScaleTransition(Duration.millis(95), cardNode);
        flipIn.setFromX(0.0);
        flipIn.setToX(1.0);
        flipIn.setInterpolator(EASE_OUT_CUBIC);

        SequentialTransition sequence = new SequentialTransition(flipOut, flipIn);
        sequence.setOnFinished(event -> {
            resetVisualState(cardNode);
            clearStoredAnimation(cardNode, ACTIVE_ANIMATION_KEY, sequence);
        });
        storeAndPlay(cardNode, ACTIVE_ANIMATION_KEY, sequence);
    }

    /**
     * Hiệu ứng trượt sang thẻ tiếp theo sau khi chấm điểm FSRS trong 160ms.
     *
     * @param cardNode khung thẻ ghi nhớ
     */
    public static void animateCardAdvance(Node cardNode) {
        if (cardNode == null) {
            return;
        }
        stopStoredAnimation(cardNode, ACTIVE_ANIMATION_KEY);

        cardNode.setOpacity(0.35);
        cardNode.setTranslateX(14.0);
        cardNode.setTranslateY(0.0);
        cardNode.setScaleX(1.0);
        cardNode.setScaleY(1.0);

        FadeTransition fade = new FadeTransition(Duration.millis(160), cardNode);
        fade.setFromValue(0.35);
        fade.setToValue(1.0);
        fade.setInterpolator(EASE_OUT_CUBIC);

        TranslateTransition slide = new TranslateTransition(Duration.millis(160), cardNode);
        slide.setFromX(14.0);
        slide.setToX(0.0);
        slide.setInterpolator(EASE_OUT_CUBIC);

        ParallelTransition transition = new ParallelTransition(fade, slide);
        transition.setOnFinished(event -> {
            resetVisualState(cardNode);
            clearStoredAnimation(cardNode, ACTIVE_ANIMATION_KEY, transition);
        });
        storeAndPlay(cardNode, ACTIVE_ANIMATION_KEY, transition);
    }

    /**
     * Hiệu ứng phóng nhẹ chúc mừng khi hoàn thành phiên ôn tập.
     *
     * @param summaryNode khung tổng kết phiên học
     */
    public static void animateCelebration(Node summaryNode) {
        if (summaryNode == null) {
            return;
        }
        stopStoredAnimation(summaryNode, ACTIVE_ANIMATION_KEY);

        summaryNode.setOpacity(0.0);
        summaryNode.setScaleX(0.92);
        summaryNode.setScaleY(0.92);
        summaryNode.setTranslateY(8.0);

        FadeTransition fade = new FadeTransition(Duration.millis(200), summaryNode);
        fade.setFromValue(0.0);
        fade.setToValue(1.0);
        fade.setInterpolator(EASE_OUT_CUBIC);

        ScaleTransition scale = new ScaleTransition(Duration.millis(200), summaryNode);
        scale.setFromX(0.92);
        scale.setFromY(0.92);
        scale.setToX(1.0);
        scale.setToY(1.0);
        scale.setInterpolator(EASE_OUT_CUBIC);

        TranslateTransition glide = new TranslateTransition(Duration.millis(200), summaryNode);
        glide.setFromY(8.0);
        glide.setToY(0.0);
        glide.setInterpolator(EASE_OUT_CUBIC);

        ParallelTransition transition = new ParallelTransition(fade, scale, glide);
        transition.setOnFinished(event -> {
            resetVisualState(summaryNode);
            clearStoredAnimation(summaryNode, ACTIVE_ANIMATION_KEY, transition);
        });
        storeAndPlay(summaryNode, ACTIVE_ANIMATION_KEY, transition);
    }

    /**
     * Hiệu ứng thu gọn hoặc mở rộng độ rộng thanh điều hướng bên trái mượt mà trong 180ms.
     *
     * @param sidebar vùng thanh bên cần thay đổi độ rộng
     * @param targetWidth độ rộng đích (pixel)
     * @param onFinished hành động tùy chọn sau khi hoàn tất
     */
    public static void animateSidebarWidth(Region sidebar, double targetWidth, Runnable onFinished) {
        if (sidebar == null) {
            return;
        }
        stopStoredAnimation(sidebar, ACTIVE_ANIMATION_KEY);

        double startWidth = sidebar.getPrefWidth() > 0 ? sidebar.getPrefWidth() : sidebar.getWidth();
        if (startWidth <= 0) {
            sidebar.setPrefWidth(targetWidth);
            sidebar.setMinWidth(targetWidth);
            sidebar.setMaxWidth(targetWidth);
            if (onFinished != null) {
                onFinished.run();
            }
            return;
        }

        Timeline timeline = new Timeline(
                new KeyFrame(Duration.ZERO,
                        new KeyValue(sidebar.prefWidthProperty(), startWidth),
                        new KeyValue(sidebar.minWidthProperty(), startWidth),
                        new KeyValue(sidebar.maxWidthProperty(), startWidth)),
                new KeyFrame(Duration.millis(180),
                        new KeyValue(sidebar.prefWidthProperty(), targetWidth, EASE_OUT_CUBIC),
                        new KeyValue(sidebar.minWidthProperty(), targetWidth, EASE_OUT_CUBIC),
                        new KeyValue(sidebar.maxWidthProperty(), targetWidth, EASE_OUT_CUBIC))
        );
        timeline.setOnFinished(event -> {
            sidebar.setPrefWidth(targetWidth);
            sidebar.setMinWidth(targetWidth);
            sidebar.setMaxWidth(targetWidth);
            clearStoredAnimation(sidebar, ACTIVE_ANIMATION_KEY, timeline);
            if (onFinished != null) {
                onFinished.run();
            }
        });
        storeAndPlay(sidebar, ACTIVE_ANIMATION_KEY, timeline);
    }

    /**
     * Hiệu ứng quét mượt cho thanh tiến độ ôn tập hôm nay trong 220ms.
     *
     * @param progressBar thanh tiến độ JavaFX
     * @param targetProgress giá trị tiến độ đích trong khoảng [0.0, 1.0]
     */
    public static void animateProgressBar(ProgressBar progressBar, double targetProgress) {
        if (progressBar == null) {
            return;
        }
        stopStoredAnimation(progressBar, ACTIVE_ANIMATION_KEY);
        double clamped = Math.max(0.0, Math.min(1.0, targetProgress));
        double start = Math.max(0.0, Math.min(1.0, progressBar.getProgress()));

        Timeline timeline = new Timeline(
                new KeyFrame(Duration.ZERO, new KeyValue(progressBar.progressProperty(), start)),
                new KeyFrame(Duration.millis(220), new KeyValue(progressBar.progressProperty(), clamped, EASE_OUT_CUBIC))
        );
        timeline.setOnFinished(event -> {
            progressBar.setProgress(clamped);
            clearStoredAnimation(progressBar, ACTIVE_ANIMATION_KEY, timeline);
        });
        storeAndPlay(progressBar, ACTIVE_ANIMATION_KEY, timeline);
    }

    /**
     * Hiệu ứng bật/tắt mượt cho các khối phụ (như nghĩa tiếng Anh hoặc dải nét viết từng bước).
     *
     * @param node khối giao diện cần hiện hoặc ẩn
     * @param visible trạng thái hiển thị đích
     */
    public static void animateVisibility(Node node, boolean visible) {
        if (node == null) {
            return;
        }
        stopStoredAnimation(node, ACTIVE_ANIMATION_KEY);
        if (visible) {
            node.setManaged(true);
            node.setVisible(true);
            animateContentSwap(node);
        } else {
            node.setVisible(false);
            node.setManaged(false);
            resetVisualState(node);
        }
    }

    /**
     * Gắn phản hồi xúc giác tinh tế khi di chuột và nhấn (scale 0.985) cho nút CTA hoặc thẻ tương tác.
     *
     * @param node nút hoặc thẻ cần gắn phản hồi
     */
    public static void installTactileFeedback(Node node) {
        if (node == null || Boolean.TRUE.equals(node.getProperties().get(TACTILE_INSTALLED_KEY))) {
            return;
        }
        node.getProperties().put(TACTILE_INSTALLED_KEY, Boolean.TRUE);
        node.addEventHandler(MouseEvent.MOUSE_PRESSED, event -> playTactileScale(node, 0.985, 80));
        node.addEventHandler(MouseEvent.MOUSE_RELEASED, event -> playTactileScale(node, 1.0, 120));
        node.addEventHandler(MouseEvent.MOUSE_EXITED, event -> {
            if (node.getScaleX() != 1.0 || node.getScaleY() != 1.0) {
                playTactileScale(node, 1.0, 120);
            }
        });
    }

    /**
     * Gắn hiệu ứng mở/đóng mượt cho ComboBox: xoay mũi tên 0 độ <-> 180 độ (240ms) và trượt hiện popup mượt,
     * đồng thời giữ nguyên hoàn toàn cellFactory, buttonCell và StringConverter hiện có.
     * An toàn khi gọi nhiều lần (idempotent).
     *
     * @param comboBox hộp chọn cần gắn chuyển động mượt
     */
    public static void installSmoothDropdown(ComboBox<?> comboBox) {
        if (comboBox == null || Boolean.TRUE.equals(comboBox.getProperties().get(SMOOTH_DROPDOWN_INSTALLED_KEY))) {
            return;
        }
        comboBox.getProperties().put(SMOOTH_DROPDOWN_INSTALLED_KEY, Boolean.TRUE);

        comboBox.showingProperty().addListener((obs, wasShowing, isShowing) ->
                animateDropdownArrow(comboBox, Boolean.TRUE.equals(isShowing)));

        comboBox.skinProperty().addListener((obs, oldSkin, newSkin) -> {
            if (newSkin != null) {
                syncDropdownArrowRotation(comboBox);
                enhanceComboBoxPopup(comboBox);
            }
        });

        comboBox.addEventHandler(ComboBox.ON_SHOWN, event -> {
            animateDropdownArrow(comboBox, true);
            Node popupNode = enhanceComboBoxPopup(comboBox);
            if (popupNode != null) {
                animatePopupReveal(popupNode, DROPDOWN_ANIMATION_MS, COMBO_BOX_START_SCALE_Y);
            }
        });

        if (comboBox.getSkin() != null) {
            syncDropdownArrowRotation(comboBox);
            enhanceComboBoxPopup(comboBox);
        }
    }

    /**
     * Gắn hiệu ứng mở mượt (220ms) cho ContextMenu bằng cách làm mượt độ mờ, vị trí trượt và tỷ lệ dọc của popup.
     * An toàn khi gọi nhiều lần (idempotent) và không ghi đè bộ lắng nghe onShown hiện có.
     *
     * @param menu trình đơn ngữ cảnh cần gắn hiệu ứng mượt
     */
    public static void installSmoothContextMenu(ContextMenu menu) {
        if (menu == null || Boolean.TRUE.equals(menu.getProperties().get(SMOOTH_CONTEXT_MENU_INSTALLED_KEY))) {
            return;
        }
        menu.getProperties().put(SMOOTH_CONTEXT_MENU_INSTALLED_KEY, Boolean.TRUE);

        menu.addEventHandler(WindowEvent.WINDOW_SHOWN, event -> {
            Node popupRoot = resolveContextMenuNode(menu);
            if (popupRoot != null) {
                animatePopupReveal(popupRoot, CONTEXT_MENU_ANIMATION_MS, CONTEXT_MENU_START_SCALE_Y);
            }
        });
    }

    /**
     * Duyệt đệ quy toàn bộ cây giao diện con (kể cả nội dung bên trong ScrollPane, SplitPane, TabPane,
     * TitledPane và DialogPane) để gắn tự động hiệu ứng mượt cho mọi ComboBox và ContextMenu.
     *
     * @param root nút gốc cần duyệt
     */
    public static void installSmoothDropdownsInSubtree(Parent root) {
        if (root == null) {
            return;
        }
        Set<Node> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        walkDropdownSubtree(root, visited);
    }

    /**
     * Xoay mượt mũi tên của ComboBox giữa 0 độ (đóng) và 180 độ (mở) trong 240ms.
     */
    static void animateDropdownArrow(ComboBox<?> comboBox, boolean showing) {
        if (comboBox == null) {
            return;
        }
        Node arrow = resolveComboBoxArrow(comboBox);
        if (arrow == null) {
            return;
        }
        double targetAngle = showing ? 180.0 : 0.0;
        stopStoredAnimation(arrow, ARROW_ROTATION_KEY);

        double startAngle = arrow.getRotate();
        if (Math.abs(targetAngle - startAngle) < 0.01) {
            arrow.setRotate(targetAngle);
            return;
        }

        Timeline timeline = new Timeline(
                new KeyFrame(Duration.ZERO, new KeyValue(arrow.rotateProperty(), startAngle)),
                new KeyFrame(Duration.millis(DROPDOWN_ANIMATION_MS),
                        new KeyValue(arrow.rotateProperty(), targetAngle, EASE_OUT_CUBIC))
        );
        timeline.setOnFinished(event -> {
            arrow.setRotate(targetAngle);
            clearStoredAnimation(arrow, ARROW_ROTATION_KEY, timeline);
        });
        storeAndPlay(arrow, ARROW_ROTATION_KEY, timeline);
    }

    /**
     * Chạy hiệu ứng trượt hiện mượt cho khung popup của ComboBox hoặc ContextMenu,
     * luôn đặt lại sạch sẽ opacity, translateY và scaleY khi hoàn tất.
     */
    static void animatePopupReveal(Node popupNode, double durationMs, double startScaleY) {
        if (popupNode == null) {
            return;
        }
        stopStoredAnimation(popupNode, ACTIVE_ANIMATION_KEY);

        popupNode.setOpacity(0.0);
        popupNode.setTranslateX(0.0);
        popupNode.setTranslateY(DROPDOWN_REVEAL_OFFSET_Y);
        popupNode.setScaleX(1.0);
        popupNode.setScaleY(startScaleY);

        FadeTransition fade = new FadeTransition(Duration.millis(durationMs), popupNode);
        fade.setFromValue(0.0);
        fade.setToValue(1.0);
        fade.setInterpolator(EASE_OUT_CUBIC);

        TranslateTransition glide = new TranslateTransition(Duration.millis(durationMs), popupNode);
        glide.setFromY(DROPDOWN_REVEAL_OFFSET_Y);
        glide.setToY(0.0);
        glide.setInterpolator(EASE_OUT_CUBIC);

        ScaleTransition scale = new ScaleTransition(Duration.millis(durationMs), popupNode);
        scale.setFromY(startScaleY);
        scale.setToY(1.0);
        scale.setInterpolator(EASE_OUT_CUBIC);

        ParallelTransition transition = new ParallelTransition(fade, glide, scale);
        transition.setOnFinished(event -> {
            resetVisualState(popupNode);
            clearStoredAnimation(popupNode, ACTIVE_ANIMATION_KEY, transition);
        });
        storeAndPlay(popupNode, ACTIVE_ANIMATION_KEY, transition);
    }

    private static void syncDropdownArrowRotation(ComboBox<?> comboBox) {
        Node arrow = resolveComboBoxArrow(comboBox);
        if (arrow != null) {
            stopStoredAnimation(arrow, ARROW_ROTATION_KEY);
            arrow.setRotate(comboBox.isShowing() ? 180.0 : 0.0);
        }
    }

    private static Node resolveComboBoxArrow(ComboBox<?> comboBox) {
        Node arrow = comboBox.lookup(".arrow-button > .arrow");
        if (arrow != null) {
            return arrow;
        }
        return comboBox.lookup(".arrow");
    }

    private static Node enhanceComboBoxPopup(ComboBox<?> comboBox) {
        if (!(comboBox.getSkin() instanceof ComboBoxListViewSkin<?> skin)) {
            return null;
        }
        Node popupContent = skin.getPopupContent();
        if (popupContent instanceof ListView<?> popupListView) {
            enhancePopupListView(popupListView);
        }
        return popupContent;
    }

    private static <T> void enhancePopupListView(ListView<T> popupListView) {
        if (popupListView == null || Boolean.TRUE.equals(popupListView.getProperties().get(POPUP_LIST_ENHANCED_KEY))) {
            return;
        }
        popupListView.getProperties().put(POPUP_LIST_ENHANCED_KEY, Boolean.TRUE);
        SmoothScrollHelper.install(popupListView);

        Callback<ListView<T>, ListCell<T>> existingFactory = popupListView.getCellFactory();
        if (existingFactory != null) {
            popupListView.setCellFactory(listView -> {
                ListCell<T> cell = existingFactory.call(listView);
                if (cell != null) {
                    SakuraHoverEffectHelper.installCellCursorGlow(cell);
                }
                return cell;
            });
        }
    }

    private static Node resolveContextMenuNode(ContextMenu menu) {
        if (menu.getSkin() != null && menu.getSkin().getNode() != null) {
            return menu.getSkin().getNode();
        }
        if (menu.getScene() != null) {
            return menu.getScene().getRoot();
        }
        return null;
    }

    private static void walkDropdownSubtree(Node node, Set<Node> visited) {
        if (node == null || !visited.add(node)) {
            return;
        }
        if (node instanceof ComboBox<?> comboBox) {
            installSmoothDropdown(comboBox);
        }
        if (node instanceof Control control && control.getContextMenu() != null) {
            installSmoothContextMenu(control.getContextMenu());
        }
        if (node instanceof ScrollPane scrollPane && scrollPane.getContent() != null) {
            walkDropdownSubtree(scrollPane.getContent(), visited);
        }
        if (node instanceof SplitPane splitPane) {
            for (Node item : splitPane.getItems()) {
                walkDropdownSubtree(item, visited);
            }
        }
        if (node instanceof TabPane tabPane) {
            for (Tab tab : tabPane.getTabs()) {
                if (tab != null && tab.getContent() != null) {
                    walkDropdownSubtree(tab.getContent(), visited);
                }
            }
        }
        if (node instanceof TitledPane titledPane && titledPane.getContent() != null) {
            walkDropdownSubtree(titledPane.getContent(), visited);
        }
        if (node instanceof DialogPane dialogPane) {
            walkDropdownSubtree(dialogPane.getHeader(), visited);
            walkDropdownSubtree(dialogPane.getContent(), visited);
            walkDropdownSubtree(dialogPane.getExpandableContent(), visited);
        }
        if (node instanceof Parent parent) {
            for (Node child : parent.getChildrenUnmodifiable()) {
                walkDropdownSubtree(child, visited);
            }
        }
    }

    private static void playTactileScale(Node node, double targetScale, double durationMs) {
        stopStoredAnimation(node, TACTILE_ANIMATION_KEY);
        ScaleTransition scale = new ScaleTransition(Duration.millis(durationMs), node);
        scale.setToX(targetScale);
        scale.setToY(targetScale);
        scale.setInterpolator(EASE_OUT_CUBIC);
        scale.setOnFinished(event -> {
            node.setScaleX(targetScale);
            node.setScaleY(targetScale);
            clearStoredAnimation(node, TACTILE_ANIMATION_KEY, scale);
        });
        storeAndPlay(node, TACTILE_ANIMATION_KEY, scale);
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

    private static void resetVisualState(Node node) {
        node.setOpacity(1.0);
        node.setTranslateX(0.0);
        node.setTranslateY(0.0);
        node.setScaleX(1.0);
        node.setScaleY(1.0);
    }
}
