package com.senkoje.presentation.theme;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import javafx.animation.AnimationTimer;
import javafx.geometry.Bounds;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Control;
import javafx.scene.control.DialogPane;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TitledPane;
import javafx.scene.control.skin.VirtualFlow;
import javafx.scene.input.ScrollEvent;

/**
 * Tiện ích cuộn quán tính mượt theo tần số quét màn hình (60Hz, 120Hz, 144Hz+) sử dụng nội suy hàm mũ
 * không phụ thuộc tốc độ khung hình trên {@link AnimationTimer} cho mọi ScrollPane, ListView và TableView.
 */
public final class SmoothScrollHelper {

    private static final String SMOOTH_SCROLL_INSTALLED_KEY = "senko.scroll.installed";
    private static final String SCROLL_PANE_STATE_KEY = "senko.scroll.paneState";
    private static final String VIRTUAL_FLOW_STATE_KEY = "senko.scroll.virtualFlowState";

    private static final double WHEEL_MULTIPLIER = 2.2;
    private static final double TRACKPAD_MULTIPLIER = 1.15;
    private static final double TRACKPAD_DELTA_THRESHOLD = 28.0;
    private static final double MAX_DT_SECONDS = 0.033;
    private static final double DEFAULT_FIRST_FRAME_DT = 1.0 / 60.0;

    private static final double SCROLL_PANE_DAMPING = 12.5;
    private static final double SCROLL_PANE_STOP_EPSILON = 0.00015;

    private static final double VIRTUAL_FLOW_DAMPING = 14.0;
    private static final double VIRTUAL_FLOW_STOP_PIXELS = 0.30;
    private static final double VIRTUAL_FLOW_MAX_PENDING_PIXELS = 1800.0;

    private SmoothScrollHelper() {
    }

    /**
     * Gắn hiệu ứng cuộn quán tính mượt cho một {@link ScrollPane}.
     * Bảo toàn hoàn toàn hành vi kéo thanh cuộn bằng tay, nhảy vị trí bằng mã và truyền sự kiện cho vùng chứa ngoài.
     * An toàn khi gọi nhiều lần (idempotent).
     *
     * @param scrollPane khung cuộn cần nâng cấp
     */
    public static void install(ScrollPane scrollPane) {
        if (scrollPane == null || Boolean.TRUE.equals(scrollPane.getProperties().get(SMOOTH_SCROLL_INSTALLED_KEY))) {
            return;
        }
        scrollPane.getProperties().put(SMOOTH_SCROLL_INSTALLED_KEY, Boolean.TRUE);

        ScrollPaneSmoothState state = new ScrollPaneSmoothState(scrollPane);
        scrollPane.getProperties().put(SCROLL_PANE_STATE_KEY, state);

        // Đồng bộ ngay lập tức và dừng quán tính khi người dùng kéo thanh cuộn hoặc mã đặt vvalue trực tiếp
        scrollPane.vvalueProperty().addListener((obs, oldVal, newVal) -> {
            if (!state.updatingFromTimer && newVal != null) {
                state.syncExternalVvalue(newVal.doubleValue());
            }
        });

        scrollPane.sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene == null) {
                state.stopAndSync();
            }
        });

        // Đồng bộ an toàn khi nội dung hoặc chiều cao bên trong ScrollPane thay đổi (lọc, chuyển tab, nạp thẻ mới)
        scrollPane.contentProperty().addListener((obs, oldContent, newContent) -> state.bindContentHeightGuard(newContent));
        if (scrollPane.getContent() != null) {
            state.bindContentHeightGuard(scrollPane.getContent());
        }

        scrollPane.addEventFilter(ScrollEvent.SCROLL, event -> handleScrollPaneEvent(scrollPane, state, event));
    }

    /**
     * Gắn hiệu ứng cuộn quán tính mượt cho một {@link ListView} thông qua {@link VirtualFlow} nội bộ.
     * Tự động xử lý cả trường hợp skin chưa được gắn tại thời điểm khởi tạo.
     * An toàn khi gọi nhiều lần (idempotent).
     *
     * @param listView danh sách cần nâng cấp cuộn mượt
     */
    public static void install(ListView<?> listView) {
        installVirtualControl(listView);
    }

    /**
     * Gắn hiệu ứng cuộn quán tính mượt cho một {@link TableView} thông qua {@link VirtualFlow} nội bộ.
     * Tự động xử lý cả trường hợp skin chưa được gắn tại thời điểm khởi tạo.
     * An toàn khi gọi nhiều lần (idempotent).
     *
     * @param tableView bảng dữ liệu cần nâng cấp cuộn mượt
     */
    public static void install(TableView<?> tableView) {
        installVirtualControl(tableView);
    }

    /**
     * Duyệt đệ quy toàn bộ cây giao diện con (bao gồm nội dung bên trong ScrollPane, SplitPane, TabPane,
     * TitledPane và DialogPane) để gắn tự động cuộn mượt cho mọi ScrollPane, ListView và TableView.
     *
     * @param root nút gốc cần duyệt
     */
    public static void installInSubtree(Parent root) {
        if (root == null) {
            return;
        }
        Set<Node> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        walkScrollSubtree(root, visited);
    }

    /**
     * Dừng mọi quán tính cuộn đang chạy và đặt sạch khung cuộn về đầu trang (vvalue = vmin)
     * mà không còn tồn đọng targetVvalue cũ khi chuyển mục hoặc đổi bộ lọc.
     *
     * @param scrollPane khung cuộn cần đặt lại vị trí
     */
    public static void resetToTop(ScrollPane scrollPane) {
        if (scrollPane == null) {
            return;
        }
        Object raw = scrollPane.getProperties().get(SCROLL_PANE_STATE_KEY);
        if (raw instanceof ScrollPaneSmoothState state) {
            state.resetToTop();
        } else {
            scrollPane.setVvalue(scrollPane.getVmin());
        }
    }

    /**
     * Bước một khung nội suy thử nghiệm cho ScrollPane (dùng trong kiểm thử đơn vị xác định).
     */
    static boolean stepScrollPaneFrame(ScrollPane scrollPane, double dtSeconds) {
        if (scrollPane == null) {
            return false;
        }
        Object raw = scrollPane.getProperties().get(SCROLL_PANE_STATE_KEY);
        if (raw instanceof ScrollPaneSmoothState state) {
            return state.stepFrame(dtSeconds);
        }
        return false;
    }

    /**
     * Kiểm tra ScrollPane có đang chạy quán tính cuộn hay không (dùng trong kiểm thử đơn vị).
     */
    static boolean isScrollPaneAnimating(ScrollPane scrollPane) {
        if (scrollPane == null) {
            return false;
        }
        Object raw = scrollPane.getProperties().get(SCROLL_PANE_STATE_KEY);
        return raw instanceof ScrollPaneSmoothState state && state.active;
    }

    /**
     * Lấy giá trị vvalue đích hiện tại của ScrollPane (dùng trong kiểm thử đơn vị).
     */
    static double getScrollPaneTargetVvalue(ScrollPane scrollPane) {
        if (scrollPane == null) {
            return 0.0;
        }
        Object raw = scrollPane.getProperties().get(SCROLL_PANE_STATE_KEY);
        if (raw instanceof ScrollPaneSmoothState state) {
            return state.targetVvalue;
        }
        return scrollPane.getVvalue();
    }

    private static void installVirtualControl(Control control) {
        if (control == null || Boolean.TRUE.equals(control.getProperties().get(SMOOTH_SCROLL_INSTALLED_KEY))) {
            return;
        }
        control.getProperties().put(SMOOTH_SCROLL_INSTALLED_KEY, Boolean.TRUE);

        VirtualFlowSmoothState state = new VirtualFlowSmoothState(control);
        control.getProperties().put(VIRTUAL_FLOW_STATE_KEY, state);

        control.skinProperty().addListener((obs, oldSkin, newSkin) -> state.refreshVirtualFlow());
        control.sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene == null) {
                state.stopAndClear();
            }
        });
        if (control.getSkin() != null) {
            state.refreshVirtualFlow();
        }

        control.addEventFilter(ScrollEvent.SCROLL, event -> handleVirtualFlowEvent(control, state, event));
    }

    private static void handleScrollPaneEvent(ScrollPane scrollPane, ScrollPaneSmoothState state, ScrollEvent event) {
        if (event.isConsumed() || event.isControlDown() || event.isShortcutDown()) {
            return;
        }
        double deltaY = event.getDeltaY();
        if (Math.abs(deltaY) < 1e-6) {
            return;
        }

        // Không chặn sự kiện nếu mục tiêu nằm trong TextArea hoặc vùng cuộn lồng nhau vẫn còn cuộn tiếp được
        if (isDescendantScrollableInDirection(event.getTarget(), scrollPane, deltaY)) {
            return;
        }

        double overflow = computeVerticalOverflow(scrollPane);
        if (overflow <= 1.0) {
            return;
        }

        double vmin = scrollPane.getVmin();
        double vmax = scrollPane.getVmax();
        double vRange = vmax - vmin;
        if (vRange <= 0.0) {
            return;
        }

        double multiplier = resolveScrollMultiplier(event);
        double deltaPixels = -deltaY * multiplier;
        double deltaV = (deltaPixels / overflow) * vRange;

        double baseTarget = state.active ? state.targetVvalue : scrollPane.getVvalue();
        double nextTarget = clamp(baseTarget + deltaV, vmin, vmax);

        // Nếu đã chạm biên trên/dưới và không còn khoảng dịch chuyển hợp lệ, nhường sự kiện cho vùng chứa ngoài
        if (Math.abs(nextTarget - baseTarget) < 1e-6) {
            return;
        }

        state.targetVvalue = nextTarget;
        event.consume();
        state.startOrWake();
    }

    private static void handleVirtualFlowEvent(Control control, VirtualFlowSmoothState state, ScrollEvent event) {
        if (event.isConsumed() || event.isControlDown() || event.isShortcutDown()) {
            return;
        }
        double deltaY = event.getDeltaY();
        if (Math.abs(deltaY) < 1e-6) {
            return;
        }

        VirtualFlow<?> flow = state.ensureVirtualFlow();
        if (flow == null) {
            return;
        }

        ScrollBar vbar = findVerticalScrollBar(flow);
        if (vbar != null) {
            if (!vbar.isVisible() || vbar.getMax() <= vbar.getMin()) {
                return;
            }
            if (deltaY > 0 && vbar.getValue() <= vbar.getMin() + 1e-6 && state.pendingDeltaPixels <= 0.0) {
                return;
            }
            if (deltaY < 0 && vbar.getValue() >= vbar.getMax() - 1e-6 && state.pendingDeltaPixels >= 0.0) {
                return;
            }
        }

        double multiplier = resolveScrollMultiplier(event);
        double deltaPixels = -deltaY * multiplier;
        state.pendingDeltaPixels = clamp(
                state.pendingDeltaPixels + deltaPixels,
                -VIRTUAL_FLOW_MAX_PENDING_PIXELS,
                VIRTUAL_FLOW_MAX_PENDING_PIXELS
        );
        event.consume();
        state.startOrWake();
    }

    private static boolean isDescendantScrollableInDirection(Object target, Node ancestorBoundary, double deltaY) {
        if (!(target instanceof Node node)) {
            return false;
        }
        Node current = node;
        while (current != null && current != ancestorBoundary) {
            if (current instanceof TextArea textArea) {
                if (textArea.getStyleClass().contains(SelectableTextHelper.SELECTABLE_TEXT_AREA_STYLE_CLASS)) {
                    current = current.getParent();
                    continue;
                }
                if (canTextAreaScroll(textArea, deltaY)) {
                    return true;
                }
            } else if (current instanceof ScrollPane innerScrollPane) {
                // Bỏ qua ScrollPane nội bộ của TextArea chỉ đọc (SelectableTextHelper) để ScrollPane cha luôn cuộn mượt
                if (isInsideSelectableTextArea(innerScrollPane)) {
                    current = current.getParent();
                    continue;
                }
                if (canScrollPaneScroll(innerScrollPane, deltaY)) {
                    return true;
                }
            } else if (current instanceof ListView<?> || current instanceof TableView<?>) {
                if (canVirtualControlScroll((Control) current, deltaY)) {
                    return true;
                }
            }
            current = current.getParent();
        }
        return false;
    }

    private static boolean isInsideSelectableTextArea(Node node) {
        Node ancestor = node.getParent();
        int depth = 0;
        while (ancestor != null && depth < 6) {
            if (ancestor instanceof TextArea area
                    && area.getStyleClass().contains(SelectableTextHelper.SELECTABLE_TEXT_AREA_STYLE_CLASS)) {
                return true;
            }
            ancestor = ancestor.getParent();
            depth++;
        }
        return false;
    }

    private static boolean canTextAreaScroll(TextArea textArea, double deltaY) {
        ScrollBar vbar = findVerticalScrollBar(textArea);
        if (vbar != null) {
            if (!vbar.isVisible() || vbar.getMax() <= vbar.getMin()) {
                return false;
            }
            return deltaY < 0
                    ? vbar.getValue() < vbar.getMax() - 1e-6
                    : vbar.getValue() > vbar.getMin() + 1e-6;
        }
        // Trường hợp TextArea chưa gắn skin hoàn chỉnh: kiểm tra sơ bộ theo số dòng văn bản
        String text = textArea.getText();
        if (text == null || text.isEmpty()) {
            return false;
        }
        long lines = text.chars().filter(ch -> ch == '\n').count() + 1;
        return lines > Math.max(1, textArea.getPrefRowCount());
    }

    private static boolean canScrollPaneScroll(ScrollPane scrollPane, double deltaY) {
        if (computeVerticalOverflow(scrollPane) <= 1.0) {
            return false;
        }
        return deltaY < 0
                ? scrollPane.getVvalue() < scrollPane.getVmax() - 1e-6
                : scrollPane.getVvalue() > scrollPane.getVmin() + 1e-6;
    }

    private static boolean canVirtualControlScroll(Control control, double deltaY) {
        ScrollBar vbar = findVerticalScrollBar(control);
        if (vbar == null || !vbar.isVisible() || vbar.getMax() <= vbar.getMin()) {
            return false;
        }
        return deltaY < 0
                ? vbar.getValue() < vbar.getMax() - 1e-6
                : vbar.getValue() > vbar.getMin() + 1e-6;
    }

    private static double computeVerticalOverflow(ScrollPane scrollPane) {
        Node content = scrollPane.getContent();
        if (content == null) {
            return 0.0;
        }
        Bounds viewportBounds = scrollPane.getViewportBounds();
        double viewportHeight = viewportBounds != null && viewportBounds.getHeight() > 0.0
                ? viewportBounds.getHeight()
                : scrollPane.getHeight();
        if (viewportHeight <= 0.0) {
            viewportHeight = scrollPane.getPrefViewportHeight();
        }
        Bounds contentBounds = content.getLayoutBounds();
        double contentHeight = contentBounds != null ? contentBounds.getHeight() : 0.0;
        if (contentHeight <= 0.0) {
            double widthHint = viewportBounds != null && viewportBounds.getWidth() > 0.0
                    ? viewportBounds.getWidth()
                    : -1.0;
            contentHeight = content.prefHeight(widthHint);
        }
        return Math.max(0.0, contentHeight - viewportHeight);
    }

    private static ScrollBar findVerticalScrollBar(Node root) {
        if (root == null) {
            return null;
        }
        for (Node candidate : root.lookupAll(".scroll-bar")) {
            if (candidate instanceof ScrollBar bar && bar.getOrientation() == Orientation.VERTICAL) {
                return bar;
            }
        }
        return null;
    }

    private static double resolveScrollMultiplier(ScrollEvent event) {
        boolean isTrackpad = event.getTextDeltaYUnits() == ScrollEvent.VerticalTextScrollUnits.NONE
                && Math.abs(event.getDeltaY()) < TRACKPAD_DELTA_THRESHOLD;
        return isTrackpad ? TRACKPAD_MULTIPLIER : WHEEL_MULTIPLIER;
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private static void walkScrollSubtree(Node node, Set<Node> visited) {
        if (node == null || !visited.add(node)) {
            return;
        }
        if (node instanceof ScrollPane scrollPane) {
            install(scrollPane);
            if (scrollPane.getContent() != null) {
                walkScrollSubtree(scrollPane.getContent(), visited);
            }
        } else if (node instanceof ListView<?> listView) {
            install(listView);
        } else if (node instanceof TableView<?> tableView) {
            install(tableView);
        }

        if (node instanceof SplitPane splitPane) {
            for (Node item : splitPane.getItems()) {
                walkScrollSubtree(item, visited);
            }
        }
        if (node instanceof TabPane tabPane) {
            for (Tab tab : tabPane.getTabs()) {
                if (tab != null && tab.getContent() != null) {
                    walkScrollSubtree(tab.getContent(), visited);
                }
            }
        }
        if (node instanceof TitledPane titledPane && titledPane.getContent() != null) {
            walkScrollSubtree(titledPane.getContent(), visited);
        }
        if (node instanceof DialogPane dialogPane) {
            walkScrollSubtree(dialogPane.getHeader(), visited);
            walkScrollSubtree(dialogPane.getContent(), visited);
            walkScrollSubtree(dialogPane.getExpandableContent(), visited);
        }
        if (node instanceof Parent parent) {
            for (Node child : parent.getChildrenUnmodifiable()) {
                walkScrollSubtree(child, visited);
            }
        }
    }

    /**
     * Trạng thái cuộn quán tính độc lập cho từng {@link ScrollPane}.
     */
    private static final class ScrollPaneSmoothState {

        private final ScrollPane scrollPane;
        private double targetVvalue;
        private boolean active;
        private boolean updatingFromTimer;
        private long lastNanos;
        private double lastObservedOverflow = -1.0;

        private final AnimationTimer timer = new AnimationTimer() {
            @Override
            public void handle(long now) {
                if (!active || scrollPane.getScene() == null || !scrollPane.isVisible()) {
                    stopAndSync();
                    return;
                }
                ScrollBar vbar = findVerticalScrollBar(scrollPane);
                if (vbar != null && vbar.isPressed()) {
                    stopAndSync();
                    return;
                }
                double dtSeconds = lastNanos == 0L
                        ? DEFAULT_FIRST_FRAME_DT
                        : Math.min(MAX_DT_SECONDS, Math.max(0.0, (now - lastNanos) / 1_000_000_000.0));
                lastNanos = now;
                stepFrame(dtSeconds);
            }
        };

        private ScrollPaneSmoothState(ScrollPane scrollPane) {
            this.scrollPane = scrollPane;
            this.targetVvalue = scrollPane.getVvalue();
        }

        private void bindContentHeightGuard(Node content) {
            stopAndSync();
            lastObservedOverflow = computeVerticalOverflow(scrollPane);
            if (content == null) {
                return;
            }
            content.layoutBoundsProperty().addListener((obs, oldBounds, newBounds) -> {
                double newOverflow = computeVerticalOverflow(scrollPane);
                if (newOverflow <= 1.0) {
                    stopAndSync();
                } else if (!active) {
                    targetVvalue = clamp(scrollPane.getVvalue(), scrollPane.getVmin(), scrollPane.getVmax());
                } else if (lastObservedOverflow > 1.0 && Math.abs(newOverflow - lastObservedOverflow) > 2.0) {
                    // Quy đổi lại đích cuộn theo tỉ lệ chiều cao mới để tránh giật đột ngột khi nội dung co giãn
                    double vmin = scrollPane.getVmin();
                    double vmax = scrollPane.getVmax();
                    double vRange = vmax - vmin;
                    if (vRange > 0.0) {
                        double targetPixels = ((targetVvalue - vmin) / vRange) * lastObservedOverflow;
                        targetVvalue = clamp(vmin + (targetPixels / newOverflow) * vRange, vmin, vmax);
                    }
                }
                lastObservedOverflow = newOverflow;
            });
        }

        private void startOrWake() {
            if (!active) {
                active = true;
                lastNanos = 0L;
                timer.start();
            }
        }

        private void syncExternalVvalue(double value) {
            targetVvalue = clamp(value, scrollPane.getVmin(), scrollPane.getVmax());
            if (active) {
                active = false;
                lastNanos = 0L;
                timer.stop();
            }
        }

        private void stopAndSync() {
            active = false;
            lastNanos = 0L;
            targetVvalue = scrollPane.getVvalue();
            timer.stop();
        }

        private void resetToTop() {
            active = false;
            lastNanos = 0L;
            timer.stop();
            double top = scrollPane.getVmin();
            targetVvalue = top;
            updatingFromTimer = true;
            try {
                scrollPane.setVvalue(top);
            } finally {
                updatingFromTimer = false;
            }
        }

        private boolean stepFrame(double rawDtSeconds) {
            if (!active) {
                return false;
            }
            double dtSeconds = Math.min(MAX_DT_SECONDS, Math.max(0.0, rawDtSeconds));
            double current = scrollPane.getVvalue();
            double clampedTarget = clamp(targetVvalue, scrollPane.getVmin(), scrollPane.getVmax());
            double diff = clampedTarget - current;

            updatingFromTimer = true;
            try {
                if (Math.abs(diff) < SCROLL_PANE_STOP_EPSILON) {
                    scrollPane.setVvalue(clampedTarget);
                    targetVvalue = clampedTarget;
                    active = false;
                    lastNanos = 0L;
                    timer.stop();
                    return false;
                }
                double alpha = 1.0 - Math.exp(-SCROLL_PANE_DAMPING * dtSeconds);
                double next = clamp(current + (diff * alpha), scrollPane.getVmin(), scrollPane.getVmax());
                scrollPane.setVvalue(next);
                return true;
            } finally {
                updatingFromTimer = false;
            }
        }
    }

    /**
     * Trạng thái cuộn quán tính độc lập cho {@link ListView} và {@link TableView} qua {@link VirtualFlow}.
     */
    private static final class VirtualFlowSmoothState {

        private final Control control;
        private VirtualFlow<?> virtualFlow;
        private ScrollBar boundVerticalScrollBar;
        private double pendingDeltaPixels;
        private boolean active;
        private long lastNanos;

        private final AnimationTimer timer = new AnimationTimer() {
            @Override
            public void handle(long now) {
                if (!active || control.getScene() == null || !control.isVisible()) {
                    stopAndClear();
                    return;
                }
                VirtualFlow<?> flow = ensureVirtualFlow();
                if (flow == null) {
                    stopAndClear();
                    return;
                }
                if (boundVerticalScrollBar != null && boundVerticalScrollBar.isPressed()) {
                    stopAndClear();
                    return;
                }

                double dtSeconds = lastNanos == 0L
                        ? DEFAULT_FIRST_FRAME_DT
                        : Math.min(MAX_DT_SECONDS, Math.max(0.0, (now - lastNanos) / 1_000_000_000.0));
                lastNanos = now;

                double alpha = 1.0 - Math.exp(-VIRTUAL_FLOW_DAMPING * dtSeconds);
                double step = pendingDeltaPixels * alpha;
                double remainder = flow.scrollPixels(step);
                pendingDeltaPixels -= step;

                if (Math.abs(remainder) > 0.5) {
                    // Đã chạm biên đầu hoặc cuối danh sách
                    stopAndClear();
                } else if (Math.abs(pendingDeltaPixels) < VIRTUAL_FLOW_STOP_PIXELS) {
                    if (Math.abs(pendingDeltaPixels) > 1e-4) {
                        flow.scrollPixels(pendingDeltaPixels);
                    }
                    stopAndClear();
                }
            }
        };

        private VirtualFlowSmoothState(Control control) {
            this.control = control;
        }

        private void refreshVirtualFlow() {
            stopAndClear();
            virtualFlow = null;
            boundVerticalScrollBar = null;
            ensureVirtualFlow();
        }

        private VirtualFlow<?> ensureVirtualFlow() {
            if (virtualFlow == null) {
                Node node = control.lookup(".virtual-flow");
                if (node instanceof VirtualFlow<?> found) {
                    virtualFlow = found;
                    attachScrollBarDragGuard(found);
                }
            }
            return virtualFlow;
        }

        private void attachScrollBarDragGuard(VirtualFlow<?> flow) {
            ScrollBar vbar = findVerticalScrollBar(flow);
            if (vbar != null && vbar != boundVerticalScrollBar) {
                boundVerticalScrollBar = vbar;
                vbar.pressedProperty().addListener((obs, wasPressed, isPressed) -> {
                    if (Boolean.TRUE.equals(isPressed)) {
                        stopAndClear();
                    }
                });
            }
        }

        private void startOrWake() {
            if (!active) {
                active = true;
                lastNanos = 0L;
                timer.start();
            }
        }

        private void stopAndClear() {
            active = false;
            pendingDeltaPixels = 0.0;
            lastNanos = 0L;
            timer.stop();
        }
    }
}
