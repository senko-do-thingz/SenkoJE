package com.senkoje.presentation.component;

import com.senkoje.application.service.KanjiLookupService;
import com.senkoje.domain.model.KanjiInfo;
import com.senkoje.domain.model.KanjiLookupComponent;
import com.senkoje.domain.model.KanjiSearchFilter;
import com.senkoje.infrastructure.kanji.OfflineKanjiDatasetService;
import com.senkoje.presentation.i18n.LocalizationManager;
import com.senkoje.presentation.theme.SakuraHoverEffectHelper;
import com.senkoje.presentation.util.BackgroundTaskExecutor;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javafx.beans.binding.Bindings;
import javafx.geometry.Pos;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Bộ điều phối tách gọn logic chế độ tra cứu chữ Hán (Kanji) khỏi {@code DictionaryController}:
 * quản lý bộ lọc khối lớp (Grade), số nét (Strokes), bảng chọn đa bộ thủ ({@link KanjiRadicalPickerPane}),
 * tạo bộ lọc {@link KanjiSearchFilter} và dựng ô danh sách {@link KanjiInfo} tách rõ ON/KUN.
 */
public final class KanjiSearchCoordinator {

    public static final String GRADE_ALL = "ALL";
    public static final String STROKE_ALL = "ALL";
    public static final String STROKE_20_PLUS = "20+";

    private static final Logger LOGGER = LoggerFactory.getLogger(KanjiSearchCoordinator.class);
    private static final List<String> KANJI_GRADES = List.of(GRADE_ALL, "1", "2", "3", "4", "5", "6", "8");
    private static final List<String> KANJI_STROKES = List.of(
            STROKE_ALL, "1", "2", "3", "4", "5", "6", "7", "8", "9", "10",
            "11", "12", "13", "14", "15", "16", "17", "18", "19", STROKE_20_PLUS
    );
    private static final int KANJI_SEARCH_LIMIT = KanjiSearchFilter.DEFAULT_SEARCH_LIMIT;
    private static final int KANJI_BROWSE_LIMIT = KanjiSearchFilter.DEFAULT_BROWSE_LIMIT;

    private final KanjiLookupService kanjiLookupService;
    private final LocalizationManager localizationManager;
    private final BackgroundTaskExecutor backgroundTaskExecutor;

    private final ComboBox<String> gradeFilterComboBox;
    private final ComboBox<String> strokeFilterComboBox;
    private final ToggleButton radicalPickerToggleButton;
    private final VBox radicalPickerHost;
    private final Supplier<String> levelFilterSupplier;
    private final Supplier<Boolean> kanjiModeActiveSupplier;
    private final Runnable onFiltersChanged;
    private final Consumer<String> onHandwritingCandidateSelected;

    private KanjiRadicalPickerPane radicalPickerPane;
    private List<String> selectedRadicalComponents = List.of();
    private boolean radicalPickerLoading;
    private boolean updatingControls;

    /**
     * Khởi tạo bộ điều phối tra cứu chữ Hán cho màn hình Từ điển.
     */
    public KanjiSearchCoordinator(
            KanjiLookupService kanjiLookupService,
            LocalizationManager localizationManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            ComboBox<String> gradeFilterComboBox,
            ComboBox<String> strokeFilterComboBox,
            ToggleButton radicalPickerToggleButton,
            VBox radicalPickerHost,
            Supplier<String> levelFilterSupplier,
            Supplier<Boolean> kanjiModeActiveSupplier,
            Runnable onFiltersChanged
    ) {
        this(
                kanjiLookupService,
                localizationManager,
                backgroundTaskExecutor,
                gradeFilterComboBox,
                strokeFilterComboBox,
                radicalPickerToggleButton,
                radicalPickerHost,
                levelFilterSupplier,
                kanjiModeActiveSupplier,
                onFiltersChanged,
                null
        );
    }

    /**
     * Khởi tạo bộ điều phối tra cứu chữ Hán kèm hàm mở chi tiết Kanji khi chọn ứng viên từ thẻ Vẽ chữ.
     */
    public KanjiSearchCoordinator(
            KanjiLookupService kanjiLookupService,
            LocalizationManager localizationManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            ComboBox<String> gradeFilterComboBox,
            ComboBox<String> strokeFilterComboBox,
            ToggleButton radicalPickerToggleButton,
            VBox radicalPickerHost,
            Supplier<String> levelFilterSupplier,
            Supplier<Boolean> kanjiModeActiveSupplier,
            Runnable onFiltersChanged,
            Consumer<String> onHandwritingCandidateSelected
    ) {
        this.kanjiLookupService = kanjiLookupService;
        this.localizationManager = Objects.requireNonNull(
                localizationManager, "localizationManager must not be null");
        this.backgroundTaskExecutor = Objects.requireNonNull(
                backgroundTaskExecutor, "backgroundTaskExecutor must not be null");
        this.gradeFilterComboBox = gradeFilterComboBox;
        this.strokeFilterComboBox = strokeFilterComboBox;
        this.radicalPickerToggleButton = radicalPickerToggleButton;
        this.radicalPickerHost = radicalPickerHost;
        this.levelFilterSupplier = Objects.requireNonNull(
                levelFilterSupplier, "levelFilterSupplier must not be null");
        this.kanjiModeActiveSupplier = Objects.requireNonNull(
                kanjiModeActiveSupplier, "kanjiModeActiveSupplier must not be null");
        this.onFiltersChanged = Objects.requireNonNull(
                onFiltersChanged, "onFiltersChanged must not be null");
        this.onHandwritingCandidateSelected = onHandwritingCandidateSelected;
    }

    /**
     * Cấu hình các ComboBox lọc khối lớp, số nét và khởi tạo bảng chọn đa bộ thủ.
     */
    public void initializeFilters() {
        if (gradeFilterComboBox != null) {
            gradeFilterComboBox.getItems().setAll(KANJI_GRADES);
            gradeFilterComboBox.setValue(GRADE_ALL);
            gradeFilterComboBox.valueProperty().addListener((obs, oldVal, newVal) -> {
                if (!updatingControls && Boolean.TRUE.equals(kanjiModeActiveSupplier.get())) {
                    onFiltersChanged.run();
                }
            });
        }
        if (strokeFilterComboBox != null) {
            strokeFilterComboBox.getItems().setAll(KANJI_STROKES);
            strokeFilterComboBox.setValue(STROKE_ALL);
            strokeFilterComboBox.valueProperty().addListener((obs, oldVal, newVal) -> {
                if (!updatingControls && Boolean.TRUE.equals(kanjiModeActiveSupplier.get())) {
                    onFiltersChanged.run();
                }
            });
        }
        if (radicalPickerHost != null) {
            radicalPickerPane = new KanjiRadicalPickerPane(localizationManager);
            radicalPickerPane.setId("kanjiRadicalPickerPane");
            radicalPickerPane.setOnSelectionChanged(this::handleRadicalSelectionChanged);
            if (kanjiLookupService != null && onHandwritingCandidateSelected != null) {
                radicalPickerPane.enableHandwritingTab(
                        kanjiLookupService::getHandwritingRecognizer,
                        backgroundTaskExecutor,
                        onHandwritingCandidateSelected,
                        this::collapseRadicalPicker
                );
            }
            radicalPickerHost.getChildren().setAll(radicalPickerPane);
        }
        if (gradeFilterComboBox != null) {
            com.senkoje.presentation.theme.MotionHelper.installSmoothDropdown(gradeFilterComboBox);
        }
        if (strokeFilterComboBox != null) {
            com.senkoje.presentation.theme.MotionHelper.installSmoothDropdown(strokeFilterComboBox);
        }
        refreshLocalization();
    }

    /**
     * Cập nhật nhãn song ngữ cho ComboBox khối lớp, số nét và bảng chọn đa bộ thủ.
     */
    public void refreshLocalization() {
        updatingControls = true;
        try {
            if (gradeFilterComboBox != null) {
                String currentGrade = getSelectedGradeFilter();
                gradeFilterComboBox.setConverter(new StringConverter<>() {
                    @Override
                    public String toString(String value) {
                        return formatKanjiGradeOption(value);
                    }

                    @Override
                    public String fromString(String string) {
                        return GRADE_ALL;
                    }
                });
                gradeFilterComboBox.setCellFactory(view -> new ListCell<>() {
                    @Override
                    protected void updateItem(String item, boolean empty) {
                        super.updateItem(item, empty);
                        setText(empty || item == null ? null : formatKanjiGradeOption(item));
                    }
                });
                gradeFilterComboBox.setButtonCell(new ListCell<>() {
                    @Override
                    protected void updateItem(String item, boolean empty) {
                        super.updateItem(item, empty);
                        setText(empty || item == null ? null : formatKanjiGradeOption(item));
                    }
                });
                gradeFilterComboBox.setValue(currentGrade);
            }
            if (strokeFilterComboBox != null) {
                String currentStroke = getSelectedStrokeFilter();
                strokeFilterComboBox.setConverter(new StringConverter<>() {
                    @Override
                    public String toString(String value) {
                        return formatKanjiStrokeOption(value);
                    }

                    @Override
                    public String fromString(String string) {
                        return STROKE_ALL;
                    }
                });
                strokeFilterComboBox.setCellFactory(view -> new ListCell<>() {
                    @Override
                    protected void updateItem(String item, boolean empty) {
                        super.updateItem(item, empty);
                        setText(empty || item == null ? null : formatKanjiStrokeOption(item));
                    }
                });
                strokeFilterComboBox.setButtonCell(new ListCell<>() {
                    @Override
                    protected void updateItem(String item, boolean empty) {
                        super.updateItem(item, empty);
                        setText(empty || item == null ? null : formatKanjiStrokeOption(item));
                    }
                });
                strokeFilterComboBox.setValue(currentStroke);
            }
        } finally {
            updatingControls = false;
        }
        updateRadicalPickerToggleText();
    }

    /**
     * Bật hoặc tắt hiển thị bảng chọn đa bộ thủ theo trạng thái nút gạt và chế độ hiện tại.
     */
    public void toggleRadicalPicker() {
        if (radicalPickerToggleButton == null || radicalPickerHost == null) {
            return;
        }
        boolean show = Boolean.TRUE.equals(kanjiModeActiveSupplier.get()) && radicalPickerToggleButton.isSelected();
        radicalPickerHost.setVisible(show);
        radicalPickerHost.setManaged(show);
        if (show) {
            ensureRadicalPickerLoaded();
        }
    }

    /**
     * Đồng bộ khả năng hiển thị của bảng chọn đa bộ thủ khi chuyển chế độ JA / KANJI / EN.
     *
     * @param kanjiMode true nếu đang ở chế độ tra cứu chữ Hán
     */
    public void syncRadicalPickerVisibility(boolean kanjiMode) {
        if (radicalPickerHost == null || radicalPickerToggleButton == null) {
            return;
        }
        boolean show = kanjiMode && radicalPickerToggleButton.isSelected();
        radicalPickerHost.setVisible(show);
        radicalPickerHost.setManaged(show);
        if (show) {
            ensureRadicalPickerLoaded();
        }
    }

    /**
     * Nạp dữ liệu bảng chọn đa bộ thủ hoặc cập nhật danh sách thành phần tương thích trên luồng nền.
     */
    public void ensureRadicalPickerLoaded() {
        if (radicalPickerPane == null || kanjiLookupService == null) {
            return;
        }
        KanjiSearchFilter currentFilter = buildFilter("");
        if (radicalPickerPane.isLoaded()) {
            backgroundTaskExecutor.runAsync(
                    () -> kanjiLookupService.findCompatibleComponents(
                            currentFilter.requiredComponents(),
                            currentFilter.jlptLevel(),
                            currentFilter.grade(),
                            currentFilter.minStrokes(),
                            currentFilter.maxStrokes()
                    ),
                    compatible -> radicalPickerPane.applyCompatibleComponents(compatible),
                    error -> LOGGER.warn("Failed to refresh compatible radical components for Kanji filter", error)
            );
            return;
        }
        if (radicalPickerLoading) {
            return;
        }
        radicalPickerLoading = true;
        backgroundTaskExecutor.runAsync(
                () -> {
                    Map<Integer, List<KanjiLookupComponent>> grouped =
                            kanjiLookupService.listAvailableLookupComponents();
                    Set<String> compatible = kanjiLookupService.findCompatibleComponents(
                            currentFilter.requiredComponents(),
                            currentFilter.jlptLevel(),
                            currentFilter.grade(),
                            currentFilter.minStrokes(),
                            currentFilter.maxStrokes()
                    );
                    return new RadicalPickerInitPayload(grouped, compatible);
                },
                payload -> {
                    radicalPickerLoading = false;
                    radicalPickerPane.setComponentsByStroke(payload.groupedComponents());
                    radicalPickerPane.applyCompatibleComponents(payload.compatibleComponents());
                },
                error -> {
                    radicalPickerLoading = false;
                    LOGGER.warn("Failed to load multi-radical lookup components", error);
                }
        );
    }

    /**
     * Làm mới tập bộ thủ tương thích nếu bảng chọn đa bộ thủ đang hiển thị.
     */
    public void refreshCompatibleRadicalsIfVisible() {
        if (radicalPickerHost != null && radicalPickerHost.isVisible()) {
            ensureRadicalPickerLoaded();
        }
    }

    /**
     * Đặt lại toàn bộ bộ lọc khối lớp, số nét và các bộ thủ đang chọn về trạng thái mặc định mà không kích hoạt tìm lại.
     */
    public void resetFiltersSilently() {
        boolean previous = updatingControls;
        updatingControls = true;
        try {
            if (gradeFilterComboBox != null) {
                gradeFilterComboBox.setValue(GRADE_ALL);
            }
            if (strokeFilterComboBox != null) {
                strokeFilterComboBox.setValue(STROKE_ALL);
            }
            selectedRadicalComponents = List.of();
            if (radicalPickerPane != null) {
                radicalPickerPane.clearSelection(false);
            }
            updateRadicalPickerToggleText();
        } finally {
            updatingControls = previous;
        }
    }

    /**
     * Đóng bảng chọn đa bộ thủ khi rời khỏi chế độ tra cứu chữ Hán.
     */
    public void collapseRadicalPicker() {
        if (radicalPickerToggleButton != null) {
            radicalPickerToggleButton.setSelected(false);
        }
        if (radicalPickerHost != null) {
            radicalPickerHost.setVisible(false);
            radicalPickerHost.setManaged(false);
        }
        if (radicalPickerPane != null) {
            radicalPickerPane.cancelPendingHandwritingRecognition();
            radicalPickerPane.selectTab(KanjiRadicalPickerPane.PickerTab.RADICALS);
        }
    }

    /**
     * Kiểm tra bảng chọn bộ thủ đang mở ở thẻ Vẽ chữ hay không.
     */
    public boolean isRadicalPickerDrawTabActive() {
        return radicalPickerHost != null
                && radicalPickerHost.isVisible()
                && radicalPickerPane != null
                && radicalPickerPane.getActiveTab() == KanjiRadicalPickerPane.PickerTab.DRAW;
    }

    /**
     * Hoàn tác nét vẽ gần nhất trong thẻ Vẽ chữ của bảng chọn bộ thủ (nếu đang mở).
     */
    public void undoRadicalPickerHandwritingStroke() {
        if (isRadicalPickerDrawTabActive() && radicalPickerPane.getHandwritingInputPane() != null) {
            radicalPickerPane.getHandwritingInputPane().undoLastStroke();
        }
    }

    /**
     * Xây dựng {@link KanjiSearchFilter} theo từ khóa và toàn bộ bộ lọc hiện tại (JLPT, khối lớp, số nét, bộ thủ).
     *
     * @param rawQuery từ khóa tìm kiếm (có thể rỗng khi duyệt)
     * @return bộ lọc chữ Hán có cấu trúc
     */
    public KanjiSearchFilter buildFilter(String rawQuery) {
        String normalized = rawQuery == null ? "" : rawQuery.trim();
        int limit = normalized.isEmpty() ? KANJI_BROWSE_LIMIT : KANJI_SEARCH_LIMIT;
        return buildFilter(normalized, limit);
    }

    /**
     * Xây dựng {@link KanjiSearchFilter} với giới hạn số lượng kết quả tùy chỉnh.
     *
     * @param rawQuery từ khóa tìm kiếm
     * @param limit giới hạn số kết quả tối đa
     * @return bộ lọc chữ Hán có cấu trúc
     */
    public KanjiSearchFilter buildFilter(String rawQuery, int limit) {
        Integer jlptLevel = OfflineKanjiDatasetService.parseJlptLevel(levelFilterSupplier.get());
        Integer grade = parseSelectedGrade();
        Integer minStrokes = null;
        Integer maxStrokes = null;
        String strokeValue = getSelectedStrokeFilter();
        if (STROKE_20_PLUS.equals(strokeValue)) {
            minStrokes = 20;
        } else if (!STROKE_ALL.equals(strokeValue)) {
            try {
                int parsed = Integer.parseInt(strokeValue);
                if (parsed >= 1) {
                    minStrokes = parsed;
                    maxStrokes = parsed;
                }
            } catch (NumberFormatException ignored) {
                // Bỏ qua giá trị số nét không hợp lệ
            }
        }
        return new KanjiSearchFilter(
                rawQuery, jlptLevel, grade, minStrokes, maxStrokes, selectedRadicalComponents, limit);
    }

    public KanjiRadicalPickerPane getRadicalPickerPane() {
        return radicalPickerPane;
    }

    public List<String> getSelectedRadicalComponents() {
        return selectedRadicalComponents;
    }

    /**
     * Tạo ô hiển thị danh sách kết quả chữ Hán có nhãn tách biệt ON (Katakana) và KUN (Hiragana).
     *
     * @param listView danh sách kết quả Kanji
     * @return ListCell cho KanjiInfo
     */
    public ListCell<KanjiInfo> createKanjiListCell(ListView<KanjiInfo> listView) {
        return new KanjiInfoListCell(listView);
    }

    private void handleRadicalSelectionChanged(List<String> selected) {
        selectedRadicalComponents = selected == null ? List.of() : List.copyOf(selected);
        updateRadicalPickerToggleText();
        if (Boolean.TRUE.equals(kanjiModeActiveSupplier.get())) {
            onFiltersChanged.run();
        }
    }

    private void updateRadicalPickerToggleText() {
        if (radicalPickerToggleButton == null) {
            return;
        }
        if (selectedRadicalComponents.isEmpty()) {
            radicalPickerToggleButton.setText(localizationManager.get("dictionary.kanji.radicalPicker.toggle"));
        } else {
            radicalPickerToggleButton.setText(localizationManager.get(
                    "dictionary.kanji.radicalPicker.toggleCount", selectedRadicalComponents.size()));
        }
    }

    private Integer parseSelectedGrade() {
        String gradeValue = getSelectedGradeFilter();
        if (GRADE_ALL.equals(gradeValue)) {
            return null;
        }
        try {
            int parsed = Integer.parseInt(gradeValue);
            return (parsed >= 1 && parsed <= 8) ? parsed : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private String getSelectedGradeFilter() {
        if (gradeFilterComboBox == null) {
            return GRADE_ALL;
        }
        String value = gradeFilterComboBox.getValue();
        return (value == null || value.isBlank()) ? GRADE_ALL : value;
    }

    private String getSelectedStrokeFilter() {
        if (strokeFilterComboBox == null) {
            return STROKE_ALL;
        }
        String value = strokeFilterComboBox.getValue();
        return (value == null || value.isBlank()) ? STROKE_ALL : value;
    }

    private String formatKanjiGradeOption(String value) {
        if (value == null || GRADE_ALL.equals(value)) {
            return localizationManager.get("dictionary.kanji.filter.gradeAll");
        }
        if ("8".equals(value)) {
            return localizationManager.get("dictionary.kanji.filter.gradeSecondary");
        }
        return localizationManager.get("dictionary.kanji.grade", value);
    }

    private String formatKanjiStrokeOption(String value) {
        if (value == null || STROKE_ALL.equals(value)) {
            return localizationManager.get("dictionary.kanji.filter.strokesAll");
        }
        if (STROKE_20_PLUS.equals(value)) {
            return localizationManager.get("dictionary.kanji.filter.strokes20Plus");
        }
        return localizationManager.get("dictionary.kanji.strokes", value);
    }

    private boolean isVietnameseLocale() {
        Locale locale = localizationManager.getLocale();
        return locale == null || "vi".equalsIgnoreCase(locale.getLanguage());
    }

    private record RadicalPickerInitPayload(
            Map<Integer, List<KanjiLookupComponent>> groupedComponents,
            Set<String> compatibleComponents
    ) {
    }

    /**
     * Ô hiển thị tùy chỉnh cho từng chữ Hán (KanjiInfo) khi tra cứu ở chế độ Chữ Hán (Kanji),
     * tách biệt rõ ràng âm On'yomi (Katakana) và Kun'yomi (Hiragana) bằng nhãn gọn.
     */
    private final class KanjiInfoListCell extends ListCell<KanjiInfo> {

        private final VBox container = new VBox(4);
        private final HBox topRow = new HBox(8);
        private final Label kanjiLabel = new Label();
        private final Label hanVietLabel = new Label();
        private final Region spacer = new Region();
        private final Label levelBadge = new Label();
        private final VBox readingsBox = new VBox(3);
        private final HBox onRow = new HBox(6);
        private final Label onTagLabel = new Label("ON");
        private final Label onValuesLabel = new Label();
        private final HBox kunRow = new HBox(6);
        private final Label kunTagLabel = new Label("KUN");
        private final Label kunValuesLabel = new Label();
        private final Label meaningLabel = new Label();

        private KanjiInfoListCell(ListView<KanjiInfo> listView) {
            container.getStyleClass().addAll("dictionary-result-cell", "dictionary-list-card");
            SakuraHoverEffectHelper.installCursorGlow(container);
            container.setMinWidth(0.0);
            container.prefWidthProperty().bind(Bindings.max(0.0, listView.widthProperty().subtract(32)));
            container.maxWidthProperty().bind(Bindings.max(0.0, listView.widthProperty().subtract(32)));

            topRow.setAlignment(Pos.CENTER_LEFT);
            HBox.setHgrow(spacer, Priority.ALWAYS);

            kanjiLabel.getStyleClass().add("dictionary-cell-term");
            kanjiLabel.setMinWidth(Region.USE_PREF_SIZE);
            hanVietLabel.getStyleClass().add("dictionary-hanviet-badge");
            hanVietLabel.setMinWidth(Region.USE_PREF_SIZE);
            levelBadge.getStyleClass().add("dictionary-level-badge");
            levelBadge.setMinWidth(Region.USE_PREF_SIZE);

            onRow.setAlignment(Pos.TOP_LEFT);
            onTagLabel.getStyleClass().add("dictionary-reading-tag-on");
            onTagLabel.setMinWidth(Region.USE_PREF_SIZE);
            onValuesLabel.getStyleClass().add("dictionary-cell-reading");
            onValuesLabel.setWrapText(true);
            onValuesLabel.setMinHeight(Region.USE_PREF_SIZE);
            onValuesLabel.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(onValuesLabel, Priority.ALWAYS);
            onRow.getChildren().addAll(onTagLabel, onValuesLabel);

            kunRow.setAlignment(Pos.TOP_LEFT);
            kunTagLabel.getStyleClass().add("dictionary-reading-tag-kun");
            kunTagLabel.setMinWidth(Region.USE_PREF_SIZE);
            kunValuesLabel.getStyleClass().add("dictionary-cell-reading");
            kunValuesLabel.setWrapText(true);
            kunValuesLabel.setMinHeight(Region.USE_PREF_SIZE);
            kunValuesLabel.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(kunValuesLabel, Priority.ALWAYS);
            kunRow.getChildren().addAll(kunTagLabel, kunValuesLabel);

            readingsBox.getChildren().addAll(onRow, kunRow);

            meaningLabel.getStyleClass().add("dictionary-cell-meaning");
            meaningLabel.setWrapText(true);
            meaningLabel.setMinHeight(Region.USE_PREF_SIZE);
            meaningLabel.setMaxWidth(Double.MAX_VALUE);

            topRow.getChildren().addAll(kanjiLabel, hanVietLabel, spacer, levelBadge);
            container.getChildren().addAll(topRow, readingsBox, meaningLabel);
        }

        @Override
        protected void updateItem(KanjiInfo info, boolean empty) {
            super.updateItem(info, empty);
            if (empty || info == null) {
                setText(null);
                setGraphic(null);
                return;
            }
            boolean viLocale = isVietnameseLocale();
            kanjiLabel.setText(info.kanji());
            String hv = viLocale ? String.join(", ", info.hanViet()) : "";
            hanVietLabel.setText(hv);
            hanVietLabel.setVisible(!hv.isBlank());
            hanVietLabel.setManaged(!hv.isBlank());

            boolean hasLevel = info.jlptLevel() != null;
            levelBadge.setText(hasLevel ? "N" + info.jlptLevel() : "");
            levelBadge.setVisible(hasLevel);
            levelBadge.setManaged(hasLevel);

            String onText = String.join(", ", info.onyomi());
            boolean hasOn = !onText.isBlank();
            onValuesLabel.setText(onText);
            onRow.setVisible(hasOn);
            onRow.setManaged(hasOn);

            String kunText = String.join(", ", info.kunyomi());
            boolean hasKun = !kunText.isBlank();
            kunValuesLabel.setText(kunText);
            kunRow.setVisible(hasKun);
            kunRow.setManaged(hasKun);

            boolean hasReadings = hasOn || hasKun;
            readingsBox.setVisible(hasReadings);
            readingsBox.setManaged(hasReadings);

            String viMeaning = info.meaningsVi().isEmpty() ? "" : String.join("; ", info.meaningsVi());
            String enMeaning = info.meanings().isEmpty() ? "" : String.join("; ", info.meanings());
            String meaning = viLocale
                    ? (!viMeaning.isBlank() ? viMeaning : enMeaning)
                    : enMeaning;
            meaningLabel.setText(meaning);

            setText(null);
            setGraphic(container);
        }
    }
}
