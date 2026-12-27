package com.senkoje.presentation.component;

import com.senkoje.domain.kanji.HandwritingRecognizer;
import com.senkoje.domain.model.KanjiLookupComponent;
import com.senkoje.presentation.i18n.LocalizationManager;
import com.senkoje.presentation.theme.MotionHelper;
import com.senkoje.presentation.theme.SmoothScrollHelper;
import com.senkoje.presentation.theme.VectorIconHelper;
import com.senkoje.presentation.theme.VectorIconHelper.Icon;
import com.senkoje.presentation.util.BackgroundTaskExecutor;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.WeakChangeListener;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/**
 * Thành phần giao diện JavaFX thuần cho phép chọn nhiều bộ thủ / thành phần cấu tạo cùng lúc
 * để thu hẹp nhanh danh sách chữ Hán theo hình dạng (nhóm theo số nét 1..17, tự động mờ/khóa
 * những thành phần không còn khả năng kết hợp với lựa chọn hiện tại).
 */
public class KanjiRadicalPickerPane extends VBox {

    /**
     * Hai thẻ chức năng của bảng tra cứu hình dạng chữ Hán: chọn đa bộ thủ hoặc vẽ tay trực tiếp.
     */
    public enum PickerTab {
        RADICALS,
        DRAW
    }

    private final LocalizationManager localizationManager;
    private final HBox tabBar;
    private final Button radicalsTabButton;
    private final Button drawTabButton;
    private final VBox radicalsContentBox;
    private final VBox drawContentBox;
    private final Label selectedHeadingLabel;
    private final FlowPane selectedChipsPane;
    private final Button clearButton;
    private final ScrollPane gridScrollPane;
    private final FlowPane componentsFlowPane;

    private final Map<String, ToggleButton> buttonsByGlyph = new LinkedHashMap<>();
    private final Map<String, KanjiLookupComponent> metadataByGlyph = new LinkedHashMap<>();
    private final Set<String> selectedGlyphs = new LinkedHashSet<>();

    private HandwritingInputPane handwritingInputPane;
    private PickerTab activeTab = PickerTab.RADICALS;
    private Consumer<List<String>> onSelectionChanged;
    private boolean updatingSelection;
    private final ChangeListener<Locale> localeListener;

    /**
     * Khởi tạo bảng chọn đa bộ thủ với hỗ trợ chuyển đổi ngôn ngữ VI/EN trực tiếp và cuộn mượt.
     *
     * @param localizationManager trình quản lý đa ngôn ngữ của ứng dụng
     */
    public KanjiRadicalPickerPane(LocalizationManager localizationManager) {
        this.localizationManager = Objects.requireNonNull(
                localizationManager, "localizationManager must not be null");

        setSpacing(8);
        getStyleClass().add("kanji-radical-picker-pane");

        // Thanh chuyển thẻ Bộ thủ / Vẽ chữ (chỉ hiện khi được bật qua enableHandwritingTab)
        radicalsTabButton = new Button();
        radicalsTabButton.setId("radicalPickerRadicalsTabButton");
        radicalsTabButton.getStyleClass().addAll("kanji-picker-tab-button", "kanji-picker-tab-button-active");
        radicalsTabButton.setMinWidth(Region.USE_PREF_SIZE);
        localizationManager.bind(radicalsTabButton, "handwriting.tab.radicals");
        radicalsTabButton.setOnAction(event -> selectTab(PickerTab.RADICALS));
        MotionHelper.installTactileFeedback(radicalsTabButton);

        drawTabButton = new Button();
        drawTabButton.setId("radicalPickerDrawTabButton");
        drawTabButton.getStyleClass().add("kanji-picker-tab-button");
        drawTabButton.setGraphic(VectorIconHelper.createIcon(Icon.EDIT, 13.0));
        drawTabButton.setMinWidth(Region.USE_PREF_SIZE);
        localizationManager.bind(drawTabButton, "handwriting.tab.draw");
        drawTabButton.setOnAction(event -> selectTab(PickerTab.DRAW));
        MotionHelper.installTactileFeedback(drawTabButton);

        tabBar = new HBox(6, radicalsTabButton, drawTabButton);
        tabBar.setId("radicalPickerTabBar");
        tabBar.setAlignment(Pos.CENTER_LEFT);
        tabBar.getStyleClass().add("kanji-picker-tab-bar");
        tabBar.setVisible(false);
        tabBar.setManaged(false);

        // Thanh đầu: hiển thị các chip bộ thủ đang chọn và nút Xóa bộ thủ
        HBox headerRow = new HBox(8);
        headerRow.setAlignment(Pos.CENTER_LEFT);

        selectedHeadingLabel = new Label();
        selectedHeadingLabel.getStyleClass().add("dictionary-sub-heading");
        selectedHeadingLabel.setMinWidth(Region.USE_PREF_SIZE);
        localizationManager.bind(selectedHeadingLabel, "dictionary.kanji.radicalPicker.selectedHeading");

        selectedChipsPane = new FlowPane(6, 6);
        selectedChipsPane.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(selectedChipsPane, Priority.ALWAYS);

        clearButton = new Button();
        clearButton.getStyleClass().add("secondary-button");
        clearButton.setMinWidth(Region.USE_PREF_SIZE);
        clearButton.setDisable(true);
        localizationManager.bind(clearButton, "dictionary.kanji.radicalPicker.clear");
        clearButton.setOnAction(event -> clearSelection());
        MotionHelper.installTactileFeedback(clearButton);

        headerRow.getChildren().addAll(selectedHeadingLabel, selectedChipsPane, clearButton);

        // Lưới các bộ thủ nhóm liên tiếp theo số nét (1..17) nằm trong ScrollPane gọn để không tràn ở 1280x720
        componentsFlowPane = new FlowPane(5, 5);
        componentsFlowPane.setAlignment(Pos.CENTER_LEFT);
        componentsFlowPane.getStyleClass().add("kanji-radical-picker-grid");

        gridScrollPane = new ScrollPane(componentsFlowPane);
        gridScrollPane.setFitToWidth(true);
        gridScrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        gridScrollPane.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        gridScrollPane.setPrefViewportHeight(152);
        gridScrollPane.setMaxHeight(170);
        gridScrollPane.getStyleClass().add("kanji-radical-picker-scroll");
        SmoothScrollHelper.install(gridScrollPane);

        radicalsContentBox = new VBox(8, headerRow, gridScrollPane);
        drawContentBox = new VBox();
        drawContentBox.setVisible(false);
        drawContentBox.setManaged(false);

        getChildren().addAll(tabBar, radicalsContentBox, drawContentBox);

        this.localeListener = (obs, oldLocale, newLocale) -> refreshLocalizedText();
        localizationManager.localeProperty().addListener(new WeakChangeListener<>(localeListener));

        renderSelectedChips();
    }

    /**
     * Bật thẻ "Vẽ chữ" bên cạnh bộ chọn đa bộ thủ, tái sử dụng {@link HandwritingInputPane}.
     * Khi người dùng nhấp vào ứng viên Kanji nhận diện được, hàm {@code onKanjiCandidateSelected}
     * sẽ được gọi (ví dụ để mở hộp thoại chi tiết chữ Hán).
     *
     * @param recognizerSupplier nguồn cung cấp bộ nhận diện ngoại tuyến (gọi trên luồng nền)
     * @param backgroundTaskExecutor bộ thực thi tác vụ nền
     * @param onKanjiCandidateSelected hàm gọi lại khi nhấp chọn ứng viên Kanji
     * @param onClose hàm gọi lại khi đóng bằng phím Esc hoặc nút đóng (có thể null)
     */
    public void enableHandwritingTab(
            Supplier<HandwritingRecognizer> recognizerSupplier,
            BackgroundTaskExecutor backgroundTaskExecutor,
            Consumer<String> onKanjiCandidateSelected,
            Runnable onClose
    ) {
        Objects.requireNonNull(recognizerSupplier, "recognizerSupplier must not be null");
        Objects.requireNonNull(backgroundTaskExecutor, "backgroundTaskExecutor must not be null");

        Runnable closeAction = onClose != null ? onClose : () -> selectTab(PickerTab.RADICALS);
        handwritingInputPane = new HandwritingInputPane(
                recognizerSupplier,
                localizationManager,
                backgroundTaskExecutor,
                onKanjiCandidateSelected,
                closeAction,
                HandwritingInputPane.DEFAULT_CANVAS_SIZE
        );
        handwritingInputPane.setId("radicalPickerHandwritingPane");
        handwritingInputPane.getStyleClass().add("handwriting-input-pane-embedded");
        drawContentBox.getChildren().setAll(handwritingInputPane);

        tabBar.setVisible(true);
        tabBar.setManaged(true);
        selectTab(PickerTab.RADICALS);
    }

    /**
     * Chuyển đổi giữa thẻ chọn đa bộ thủ ({@link PickerTab#RADICALS}) và thẻ vẽ tay ({@link PickerTab#DRAW}).
     *
     * @param tab thẻ mục tiêu cần hiển thị
     */
    public void selectTab(PickerTab tab) {
        PickerTab resolved = tab == null ? PickerTab.RADICALS : tab;
        if (resolved == PickerTab.DRAW && handwritingInputPane == null) {
            resolved = PickerTab.RADICALS;
        }
        this.activeTab = resolved;

        boolean isRadicals = resolved == PickerTab.RADICALS;
        radicalsContentBox.setVisible(isRadicals);
        radicalsContentBox.setManaged(isRadicals);
        drawContentBox.setVisible(!isRadicals);
        drawContentBox.setManaged(!isRadicals);

        radicalsTabButton.getStyleClass().remove("kanji-picker-tab-button-active");
        drawTabButton.getStyleClass().remove("kanji-picker-tab-button-active");
        if (isRadicals) {
            radicalsTabButton.getStyleClass().add("kanji-picker-tab-button-active");
            if (handwritingInputPane != null) {
                handwritingInputPane.cancelPendingRecognition();
            }
        } else {
            drawTabButton.getStyleClass().add("kanji-picker-tab-button-active");
        }
    }

    /**
     * Trả về thẻ đang kích hoạt trong bảng tra cứu chữ Hán.
     */
    public PickerTab getActiveTab() {
        return activeTab;
    }

    /**
     * Hủy mọi tác vụ nhận diện vẽ tay đang chờ khi bảng chọn bị thu gọn hoặc ẩn đi.
     */
    public void cancelPendingHandwritingRecognition() {
        if (handwritingInputPane != null) {
            handwritingInputPane.cancelPendingRecognition();
        }
    }

    public Button getRadicalsTabButton() {
        return radicalsTabButton;
    }

    public Button getDrawTabButton() {
        return drawTabButton;
    }

    public HandwritingInputPane getHandwritingInputPane() {
        return handwritingInputPane;
    }

    /**
     * Đăng ký hàm lắng nghe mỗi khi danh sách bộ thủ đang chọn thay đổi.
     *
     * @param listener hàm nhận danh sách bất biến các ký tự bộ thủ đang chọn
     */
    public void setOnSelectionChanged(Consumer<List<String>> listener) {
        this.onSelectionChanged = listener;
    }

    /**
     * Nạp toàn bộ danh sách thành phần bộ thủ đã phân nhóm theo số nét (1..17) vào bảng chọn.
     *
     * @param groupedComponents bản đồ số nét -> danh sách thành phần tương ứng
     */
    public void setComponentsByStroke(Map<Integer, List<KanjiLookupComponent>> groupedComponents) {
        componentsFlowPane.getChildren().clear();
        buttonsByGlyph.clear();
        metadataByGlyph.clear();

        if (groupedComponents == null || groupedComponents.isEmpty()) {
            renderSelectedChips();
            return;
        }

        for (Map.Entry<Integer, List<KanjiLookupComponent>> entry : groupedComponents.entrySet()) {
            int strokeCount = entry.getKey();
            List<KanjiLookupComponent> group = entry.getValue();
            if (group == null || group.isEmpty()) {
                continue;
            }

            Label strokeBadge = new Label(String.valueOf(strokeCount));
            strokeBadge.getStyleClass().add("kanji-radical-stroke-badge");
            strokeBadge.setMinWidth(Region.USE_PREF_SIZE);
            componentsFlowPane.getChildren().add(strokeBadge);

            for (KanjiLookupComponent component : group) {
                ToggleButton button = new ToggleButton(component.glyph());
                button.getStyleClass().add("kanji-radical-pick-button");
                button.setMinWidth(Region.USE_PREF_SIZE);
                button.setUserData(component);
                button.setSelected(selectedGlyphs.contains(component.glyph()));
                button.setTooltip(new Tooltip(buildComponentTooltip(component)));
                button.setOnAction(event -> handleButtonToggle(component.glyph(), button.isSelected()));

                buttonsByGlyph.put(component.glyph(), button);
                metadataByGlyph.put(component.glyph(), component);
                componentsFlowPane.getChildren().add(button);
            }
        }

        renderSelectedChips();
    }

    /**
     * Cập nhật trạng thái bật/khóa cho từng nút bộ thủ dựa trên tập thành phần còn khả năng kết hợp.
     * Các bộ thủ đang được chọn luôn giữ trạng thái bật để người dùng có thể nhấp bỏ chọn bất kỳ lúc nào.
     *
     * @param compatibleGlyphs tập ký tự thành phần còn ít nhất một chữ Hán khớp (null nghĩa là bật tất cả)
     */
    public void applyCompatibleComponents(Set<String> compatibleGlyphs) {
        for (Map.Entry<String, ToggleButton> entry : buttonsByGlyph.entrySet()) {
            String glyph = entry.getKey();
            ToggleButton button = entry.getValue();
            boolean isSelected = selectedGlyphs.contains(glyph);
            boolean isCompatible = compatibleGlyphs == null || compatibleGlyphs.contains(glyph);
            button.setDisable(!isSelected && !isCompatible);
        }
    }

    /**
     * Trả về danh sách bất biến các ký tự thành phần hiện đang được chọn theo đúng thứ tự chọn.
     *
     * @return danh sách ký tự bộ thủ đang chọn
     */
    public List<String> getSelectedComponents() {
        return List.copyOf(new ArrayList<>(selectedGlyphs));
    }

    /**
     * Kiểm tra bảng chọn đã được nạp danh sách thành phần hay chưa.
     *
     * @return true nếu đã nạp ít nhất một thành phần
     */
    public boolean isLoaded() {
        return !buttonsByGlyph.isEmpty();
    }

    /**
     * Bật hoặc tắt chọn một ký tự bộ thủ bằng mã (thuận tiện cho tương tác lập trình và kiểm thử giao diện).
     *
     * @param glyph ký tự bộ thủ cần chuyển đổi trạng thái chọn
     */
    public void toggleComponent(String glyph) {
        if (glyph == null || glyph.isBlank()) {
            return;
        }
        String trimmed = glyph.trim();
        ToggleButton button = buttonsByGlyph.get(trimmed);
        boolean nextSelected = !selectedGlyphs.contains(trimmed);
        if (button != null && button.isDisable() && nextSelected) {
            return;
        }
        if (button != null) {
            button.setSelected(nextSelected);
        }
        handleButtonToggle(trimmed, nextSelected);
    }

    /**
     * Xóa toàn bộ bộ thủ đang chọn và phát sự kiện cập nhật (nếu đang có mục chọn).
     */
    public void clearSelection() {
        clearSelection(true);
    }

    /**
     * Xóa toàn bộ bộ thủ đang chọn với tùy chọn có phát sự kiện ra bên ngoài hay không.
     *
     * @param notifyListener true nếu cần kích hoạt callback thông báo thay đổi
     */
    public void clearSelection(boolean notifyListener) {
        boolean hadSelection = !selectedGlyphs.isEmpty();
        updatingSelection = true;
        try {
            selectedGlyphs.clear();
            for (ToggleButton button : buttonsByGlyph.values()) {
                button.setSelected(false);
                button.setDisable(false);
            }
            renderSelectedChips();
        } finally {
            updatingSelection = false;
        }
        if (notifyListener && hadSelection) {
            notifySelectionChanged();
        }
    }

    /**
     * Lấy nút ToggleButton tương ứng với một ký tự bộ thủ cụ thể (phục vụ kiểm thử giao diện).
     *
     * @param glyph ký tự bộ thủ
     * @return nút ToggleButton tương ứng hoặc null nếu không tồn tại
     */
    public ToggleButton getComponentButton(String glyph) {
        return glyph == null ? null : buttonsByGlyph.get(glyph.trim());
    }

    /**
     * Lấy nút Xóa bộ thủ (phục vụ kiểm thử giao diện).
     *
     * @return nút Xóa bộ thủ
     */
    public Button getClearButton() {
        return clearButton;
    }

    private void handleButtonToggle(String glyph, boolean selected) {
        if (updatingSelection) {
            return;
        }
        if (selected) {
            selectedGlyphs.add(glyph);
        } else {
            selectedGlyphs.remove(glyph);
        }
        ToggleButton btn = buttonsByGlyph.get(glyph);
        if (btn != null && btn.isSelected() != selected) {
            btn.setSelected(selected);
        }
        renderSelectedChips();
        notifySelectionChanged();
    }

    private void renderSelectedChips() {
        selectedChipsPane.getChildren().clear();
        clearButton.setDisable(selectedGlyphs.isEmpty());
        if (selectedGlyphs.isEmpty()) {
            Label hint = new Label(localizationManager.get("dictionary.kanji.radicalPicker.emptyHint"));
            hint.getStyleClass().add("dictionary-sub-heading");
            hint.setWrapText(true);
            selectedChipsPane.getChildren().add(hint);
            return;
        }
        for (String glyph : selectedGlyphs) {
            Button chip = new Button(glyph + "  x");
            chip.getStyleClass().add("kanji-radical-selected-chip");
            chip.setMinWidth(Region.USE_PREF_SIZE);
            chip.setTooltip(new Tooltip(
                    localizationManager.get("dictionary.kanji.radicalPicker.removeChipTooltip", glyph)));
            chip.setOnAction(event -> handleButtonToggle(glyph, false));
            selectedChipsPane.getChildren().add(chip);
        }
    }

    private void refreshLocalizedText() {
        for (Map.Entry<String, ToggleButton> entry : buttonsByGlyph.entrySet()) {
            KanjiLookupComponent meta = metadataByGlyph.get(entry.getKey());
            if (meta != null) {
                Tooltip tip = entry.getValue().getTooltip();
                String text = buildComponentTooltip(meta);
                if (tip == null) {
                    entry.getValue().setTooltip(new Tooltip(text));
                } else {
                    tip.setText(text);
                }
            }
        }
        renderSelectedChips();
    }

    private String buildComponentTooltip(KanjiLookupComponent component) {
        boolean viLocale = "vi".equalsIgnoreCase(localizationManager.getCurrentLanguage());
        if (component.isKangxiRadical()) {
            if (viLocale) {
                return localizationManager.get(
                        "dictionary.kanji.radicalPicker.tooltipKangxi",
                        component.glyph(),
                        component.kangxiNumber(),
                        component.sinoVietnamese(),
                        component.meaningVi(),
                        component.strokeCount()
                );
            }
            return localizationManager.get(
                    "dictionary.kanji.radicalPicker.tooltipKangxi",
                    component.glyph(),
                    component.kangxiNumber(),
                    component.meaningEn(),
                    component.strokeCount()
            );
        }
        return localizationManager.get(
                "dictionary.kanji.radicalPicker.tooltipComponent",
                component.glyph(),
                component.strokeCount()
        );
    }

    private void notifySelectionChanged() {
        if (onSelectionChanged != null) {
            onSelectionChanged.accept(getSelectedComponents());
        }
    }
}
