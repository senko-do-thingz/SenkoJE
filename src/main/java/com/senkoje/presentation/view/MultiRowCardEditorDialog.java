package com.senkoje.presentation.view;

import com.senkoje.application.service.CardService;
import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.service.CardValidator;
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
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.function.IntConsumer;
import java.util.stream.Collectors;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.util.StringConverter;

/**
 * Hộp thoại thêm nhanh nhiều thẻ học tập theo dạng bảng nhiều hàng (tối đa 50 hàng mỗi lượt).
 * Tự động thích ứng cột thứ hai theo ngôn ngữ đích của bộ thẻ (Cách đọc Kana cho tiếng Nhật,
 * Phiên âm IPA cho tiếng Anh), hỗ trợ điều hướng bàn phím mượt mà, kiểm tra lỗi tại chỗ
 * và lưu hàng loạt trên luồng nền thông qua {@link BackgroundTaskExecutor}.
 */
public final class MultiRowCardEditorDialog {

    public static final int INITIAL_ROW_COUNT = 5;
    public static final int MAX_ROW_COUNT = 50;
    public static final double DIALOG_PREF_WIDTH = 920.0;
    public static final double DIALOG_PREF_HEIGHT = 620.0;
    public static final double DIALOG_MIN_WIDTH = 760.0;
    public static final double DIALOG_MIN_HEIGHT = 480.0;

    public static final String ROW_ERROR_STYLE_CLASS = "bulk-editor-row-error";
    public static final String FIELD_ERROR_STYLE_CLASS = "bulk-editor-field-error";

    private static final List<String> JA_LEVELS = List.of("", "N5", "N4", "N3", "N2", "N1");
    private static final List<String> EN_LEVELS = List.of("", "A1", "A2", "B1", "B2", "C1", "C2");
    private static final double INDEX_COL_WIDTH = 36.0;
    private static final double DELETE_COL_WIDTH = 36.0;
    private static final Color DARK_CANVAS_FILL = Color.web("#12101B");
    private static final Color LIGHT_CANVAS_FILL = Color.web("#FAF7FB");

    private MultiRowCardEditorDialog() {
    }

    /**
     * Mở hộp thoại thêm nhanh nhiều thẻ ở chế độ chặn cửa sổ cha (modal) và chờ người dùng hoàn tất.
     *
     * @param owner cửa sổ cha (có thể null)
     * @param availableDecks danh sách bộ thẻ hiện có
     * @param preselectedDeckId mã bộ thẻ cần chọn sẵn (có thể null)
     * @param activeLearningLanguage ngôn ngữ đang học để giới hạn danh sách bộ thẻ (có thể null)
     * @param cardService dịch vụ tạo thẻ học tập
     * @param localizationManager trình quản lý đa ngôn ngữ VI/EN
     * @param themeManager trình quản lý chủ đề Sáng/Tối
     * @param backgroundTaskExecutor bộ thực thi tác vụ nền cho thao tác ghi SQLite
     * @return số lượng thẻ đã tạo thành công, hoặc rỗng nếu người dùng hủy
     */
    public static Optional<Integer> showAndWait(
            Window owner,
            List<Deck> availableDecks,
            Long preselectedDeckId,
            TargetLanguage activeLearningLanguage,
            CardService cardService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor
    ) {
        DialogHandle handle = createModalStage(
                owner,
                availableDecks,
                preselectedDeckId,
                activeLearningLanguage,
                cardService,
                localizationManager,
                themeManager,
                backgroundTaskExecutor
        );
        handle.stage().showAndWait();
        return handle.view().getSavedCount();
    }

    /**
     * Mở hộp thoại thêm nhanh nhiều thẻ không giới hạn bộ lọc ngôn ngữ đang học.
     */
    public static Optional<Integer> showAndWait(
            Window owner,
            List<Deck> availableDecks,
            Long preselectedDeckId,
            CardService cardService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor
    ) {
        return showAndWait(
                owner,
                availableDecks,
                preselectedDeckId,
                null,
                cardService,
                localizationManager,
                themeManager,
                backgroundTaskExecutor
        );
    }

    /**
     * Khởi tạo cửa sổ Stage modal hoàn chỉnh cho hộp thoại thêm nhanh nhiều thẻ (chưa hiển thị).
     * Tách riêng khỏi {@code showAndWait} để dễ kiểm thử kích thước, chủ đề và vòng đời cửa sổ.
     */
    public static DialogHandle createModalStage(
            Window owner,
            List<Deck> availableDecks,
            Long preselectedDeckId,
            TargetLanguage activeLearningLanguage,
            CardService cardService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor
    ) {
        Objects.requireNonNull(cardService, "cardService must not be null");
        Objects.requireNonNull(localizationManager, "localizationManager must not be null");
        Objects.requireNonNull(themeManager, "themeManager must not be null");
        Objects.requireNonNull(backgroundTaskExecutor, "backgroundTaskExecutor must not be null");

        Stage stage = new Stage();
        if (owner != null) {
            stage.initOwner(owner);
            stage.initModality(Modality.WINDOW_MODAL);
        } else {
            stage.initModality(Modality.APPLICATION_MODAL);
        }
        stage.setTitle(localizationManager.get("multiRowEditor.title"));
        stage.setResizable(true);
        stage.setWidth(DIALOG_PREF_WIDTH);
        stage.setHeight(DIALOG_PREF_HEIGHT);
        stage.setMinWidth(DIALOG_MIN_WIDTH);
        stage.setMinHeight(DIALOG_MIN_HEIGHT);
        AppIconHelper.applyAppIcons(stage);

        EditorView view = buildEditorView(
                availableDecks,
                preselectedDeckId,
                activeLearningLanguage,
                cardService,
                localizationManager,
                backgroundTaskExecutor,
                createdCount -> stage.close(),
                stage::close
        );

        Scene scene = new Scene(view.root(), DIALOG_PREF_WIDTH, DIALOG_PREF_HEIGHT);
        scene.setFill(themeManager.isDarkTheme() ? DARK_CANVAS_FILL : LIGHT_CANVAS_FILL);
        themeManager.registerScene(scene);
        stage.setScene(scene);

        ChangeListener<String> themeListener = (obs, oldTheme, newTheme) ->
                scene.setFill(themeManager.isDarkTheme() ? DARK_CANVAS_FILL : LIGHT_CANVAS_FILL);
        ChangeListener<Locale> localeListener = (obs, oldLocale, newLocale) ->
                stage.setTitle(localizationManager.get("multiRowEditor.title"));
        themeManager.themeProperty().addListener(themeListener);
        localizationManager.localeProperty().addListener(localeListener);

        // Chặn đóng cửa sổ giữa chừng khi luồng nền đang ghi thẻ vào SQLite
        stage.setOnCloseRequest(event -> {
            if (view.isSaving()) {
                event.consume();
            }
        });
        stage.setOnShown(event -> {
            MotionHelper.animateDialogOpen(view.root());
            if (!view.rows().isEmpty()) {
                Platform.runLater(() -> view.rows().getFirst().termField().requestFocus());
            }
        });
        stage.setOnHidden(event -> {
            view.dispose();
            themeManager.themeProperty().removeListener(themeListener);
            localizationManager.localeProperty().removeListener(localeListener);
            themeManager.unregisterScene(scene);
        });

        return new DialogHandle(stage, scene, view);
    }

    /**
     * Xây dựng nội dung tương tác của trình soạn thảo nhiều hàng độc lập với Stage để phục vụ tái sử dụng và kiểm thử UI.
     */
    public static EditorView buildEditorView(
            List<Deck> availableDecks,
            Long preselectedDeckId,
            TargetLanguage activeLearningLanguage,
            CardService cardService,
            LocalizationManager localizationManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            IntConsumer onSavedCallback,
            Runnable onCancelRequested
    ) {
        Objects.requireNonNull(cardService, "cardService must not be null");
        Objects.requireNonNull(localizationManager, "localizationManager must not be null");
        Objects.requireNonNull(backgroundTaskExecutor, "backgroundTaskExecutor must not be null");
        return new EditorView(
                availableDecks == null ? List.of() : availableDecks,
                preselectedDeckId,
                activeLearningLanguage,
                cardService,
                localizationManager,
                backgroundTaskExecutor,
                onSavedCallback,
                onCancelRequested
        );
    }

    /**
     * Gói tham chiếu cửa sổ Stage, Scene và nội dung trình soạn thảo nhiều hàng.
     */
    public record DialogHandle(Stage stage, Scene scene, EditorView view) {
    }

    /**
     * Đại diện cho một hàng nhập liệu trong bảng tạo thẻ hàng loạt.
     */
    public static final class EditorRow {

        private final HBox container;
        private final Label indexBadge;
        private final TextField termField;
        private final TextField readingField;
        private final TextField meaningField;
        private final TextField partOfSpeechField;
        private final Button deleteButton;
        private final Tooltip deleteTooltip;

        private EditorRow(
                HBox container,
                Label indexBadge,
                TextField termField,
                TextField readingField,
                TextField meaningField,
                TextField partOfSpeechField,
                Button deleteButton,
                Tooltip deleteTooltip
        ) {
            this.container = container;
            this.indexBadge = indexBadge;
            this.termField = termField;
            this.readingField = readingField;
            this.meaningField = meaningField;
            this.partOfSpeechField = partOfSpeechField;
            this.deleteButton = deleteButton;
            this.deleteTooltip = deleteTooltip;
        }

        public HBox container() {
            return container;
        }

        public Label indexBadge() {
            return indexBadge;
        }

        public TextField termField() {
            return termField;
        }

        public TextField readingField() {
            return readingField;
        }

        public TextField meaningField() {
            return meaningField;
        }

        public TextField partOfSpeechField() {
            return partOfSpeechField;
        }

        public Button deleteButton() {
            return deleteButton;
        }

        private Tooltip deleteTooltip() {
            return deleteTooltip;
        }

        private boolean isBlank() {
            return isBlankText(termField.getText())
                    && isBlankText(readingField.getText())
                    && isBlankText(meaningField.getText())
                    && isBlankText(partOfSpeechField.getText());
        }

        private boolean isCompleteRequired() {
            return !isBlankText(termField.getText()) && !isBlankText(meaningField.getText());
        }

        private void clearTextFields() {
            termField.clear();
            readingField.clear();
            meaningField.clear();
            partOfSpeechField.clear();
        }

        private void clearValidationStyles() {
            container.getStyleClass().remove(ROW_ERROR_STYLE_CLASS);
            termField.getStyleClass().remove(FIELD_ERROR_STYLE_CLASS);
            readingField.getStyleClass().remove(FIELD_ERROR_STYLE_CLASS);
            meaningField.getStyleClass().remove(FIELD_ERROR_STYLE_CLASS);
            partOfSpeechField.getStyleClass().remove(FIELD_ERROR_STYLE_CLASS);
        }

        private boolean hasFieldErrors() {
            return termField.getStyleClass().contains(FIELD_ERROR_STYLE_CLASS)
                    || readingField.getStyleClass().contains(FIELD_ERROR_STYLE_CLASS)
                    || meaningField.getStyleClass().contains(FIELD_ERROR_STYLE_CLASS)
                    || partOfSpeechField.getStyleClass().contains(FIELD_ERROR_STYLE_CLASS);
        }

        private void setInputsDisabled(boolean disabled) {
            termField.setDisable(disabled);
            readingField.setDisable(disabled);
            meaningField.setDisable(disabled);
            partOfSpeechField.setDisable(disabled);
            deleteButton.setDisable(disabled);
        }
    }

    /**
     * Khối giao diện và trạng thái tương tác của hộp thoại thêm nhanh nhiều thẻ.
     */
    public static final class EditorView {

        private final CardService cardService;
        private final LocalizationManager localizationManager;
        private final BackgroundTaskExecutor backgroundTaskExecutor;
        private final TargetLanguage activeLearningLanguage;
        private final IntConsumer onSavedCallback;
        private final Runnable onCancelRequested;

        private final VBox root;
        private final Label titleLabel;
        private final Label subtitleLabel;
        private final Label rowCounterLabel;

        private final Label deckFieldLabel;
        private final ComboBox<Deck> deckComboBox;
        private final Label typeFieldLabel;
        private final ComboBox<CardType> cardTypeComboBox;
        private final Label levelFieldLabel;
        private final ComboBox<String> defaultLevelComboBox;

        private final Button addRowButton;
        private final Button addFiveRowsButton;
        private final Button clearEmptyRowsButton;

        private final Label colIndexHeader;
        private final Label colTermHeader;
        private final Label columnTwoHeaderLabel;
        private final Label colMeaningHeader;
        private final Label colPosHeader;

        private final VBox rowsContainer;
        private final ScrollPane rowsScrollPane;
        private final List<EditorRow> rows = new ArrayList<>();

        private final ProgressIndicator savingIndicator;
        private final Label statusLabel;
        private final Button cancelButton;
        private final Button saveButton;

        private final ChangeListener<Locale> localeListener;

        private boolean updatingSelectors = false;
        private boolean saving = false;
        private Integer savedCount = null;
        private StatusBanner activeStatus = null;

        private EditorView(
                List<Deck> availableDecks,
                Long preselectedDeckId,
                TargetLanguage activeLearningLanguage,
                CardService cardService,
                LocalizationManager localizationManager,
                BackgroundTaskExecutor backgroundTaskExecutor,
                IntConsumer onSavedCallback,
                Runnable onCancelRequested
        ) {
            this.cardService = cardService;
            this.localizationManager = localizationManager;
            this.backgroundTaskExecutor = backgroundTaskExecutor;
            this.activeLearningLanguage = activeLearningLanguage;
            this.onSavedCallback = onSavedCallback;
            this.onCancelRequested = onCancelRequested;

            // Tiêu đề và bộ đếm hàng ở đỉnh hộp thoại
            this.titleLabel = new Label();
            this.titleLabel.getStyleClass().add("screen-title");
            this.subtitleLabel = new Label();
            this.subtitleLabel.getStyleClass().add("muted-label");
            this.subtitleLabel.setWrapText(true);
            this.subtitleLabel.setMaxWidth(Double.MAX_VALUE);

            VBox titleBlock = new VBox(3, titleLabel, subtitleLabel);
            HBox.setHgrow(titleBlock, Priority.ALWAYS);

            this.rowCounterLabel = new Label();
            this.rowCounterLabel.getStyleClass().addAll("badge", "badge-sakura");
            this.rowCounterLabel.setMinWidth(Region.USE_PREF_SIZE);

            HBox headerBar = new HBox(12, titleBlock, rowCounterLabel);
            headerBar.setAlignment(Pos.CENTER_LEFT);

            // Khu vực chọn Bộ thẻ, Loại thẻ và Trình độ mặc định
            this.deckFieldLabel = new Label();
            this.deckFieldLabel.getStyleClass().add("bulk-editor-field-label");
            this.deckComboBox = new ComboBox<>();
            this.deckComboBox.setId("bulkDeckComboBox");
            this.deckComboBox.setMaxWidth(Double.MAX_VALUE);
            configureDeckComboBox(availableDecks, preselectedDeckId);
            VBox deckGroup = new VBox(4, deckFieldLabel, deckComboBox);
            HBox.setHgrow(deckGroup, Priority.ALWAYS);

            this.typeFieldLabel = new Label();
            this.typeFieldLabel.getStyleClass().add("bulk-editor-field-label");
            this.cardTypeComboBox = new ComboBox<>();
            this.cardTypeComboBox.setId("bulkCardTypeComboBox");
            this.cardTypeComboBox.setPrefWidth(175);
            this.cardTypeComboBox.setMaxWidth(Double.MAX_VALUE);
            configureCardTypeComboBox();
            VBox typeGroup = new VBox(4, typeFieldLabel, cardTypeComboBox);
            typeGroup.setMinWidth(160);

            this.levelFieldLabel = new Label();
            this.levelFieldLabel.getStyleClass().add("bulk-editor-field-label");
            this.defaultLevelComboBox = new ComboBox<>();
            this.defaultLevelComboBox.setId("bulkDefaultLevelComboBox");
            this.defaultLevelComboBox.setPrefWidth(195);
            this.defaultLevelComboBox.setMaxWidth(Double.MAX_VALUE);
            configureDefaultLevelComboBox();
            VBox levelGroup = new VBox(4, levelFieldLabel, defaultLevelComboBox);
            levelGroup.setMinWidth(180);

            HBox controlsPanel = new HBox(12, deckGroup, typeGroup, levelGroup);
            controlsPanel.getStyleClass().add("bulk-editor-controls-panel");
            controlsPanel.setAlignment(Pos.CENTER_LEFT);

            // Thanh thao tác nhanh thêm hàng / xóa hàng trống
            this.addRowButton = new Button();
            this.addRowButton.setId("bulkAddRowButton");
            this.addRowButton.getStyleClass().addAll("secondary-button", "compact-action-button");
            this.addRowButton.setGraphic(VectorIconHelper.createIcon(Icon.PLUS, 14.0));
            this.addRowButton.setOnAction(event -> addRows(1, true));
            MotionHelper.installTactileFeedback(addRowButton);

            this.addFiveRowsButton = new Button();
            this.addFiveRowsButton.setId("bulkAddFiveRowsButton");
            this.addFiveRowsButton.getStyleClass().addAll("secondary-button", "compact-action-button");
            this.addFiveRowsButton.setGraphic(VectorIconHelper.createIcon(Icon.PLUS, 14.0));
            this.addFiveRowsButton.setOnAction(event -> addRows(5, true));
            MotionHelper.installTactileFeedback(addFiveRowsButton);

            this.clearEmptyRowsButton = new Button();
            this.clearEmptyRowsButton.setId("bulkClearEmptyRowsButton");
            this.clearEmptyRowsButton.getStyleClass().addAll("secondary-button", "compact-action-button");
            this.clearEmptyRowsButton.setGraphic(VectorIconHelper.createIcon(Icon.CLEAR, 14.0));
            this.clearEmptyRowsButton.setOnAction(event -> clearEmptyRows());
            MotionHelper.installTactileFeedback(clearEmptyRowsButton);

            HBox rowActionBar = new HBox(8, addRowButton, addFiveRowsButton, clearEmptyRowsButton);
            rowActionBar.setAlignment(Pos.CENTER_LEFT);

            // Dòng tiêu đề cột cố định khớp chính xác tỷ lệ 4 cột nhập liệu bên dưới
            this.colIndexHeader = new Label();
            this.colIndexHeader.getStyleClass().add("bulk-editor-header-label");
            this.colIndexHeader.setMinWidth(INDEX_COL_WIDTH);
            this.colIndexHeader.setPrefWidth(INDEX_COL_WIDTH);
            this.colIndexHeader.setMaxWidth(INDEX_COL_WIDTH);
            this.colIndexHeader.setAlignment(Pos.CENTER);

            this.colTermHeader = new Label();
            this.colTermHeader.getStyleClass().add("bulk-editor-header-label");
            this.columnTwoHeaderLabel = new Label();
            this.columnTwoHeaderLabel.setId("bulkColumnTwoHeaderLabel");
            this.columnTwoHeaderLabel.getStyleClass().add("bulk-editor-header-label");
            this.colMeaningHeader = new Label();
            this.colMeaningHeader.getStyleClass().add("bulk-editor-header-label");
            this.colPosHeader = new Label();
            this.colPosHeader.getStyleClass().add("bulk-editor-header-label");

            GridPane headerColumns = createFourColumnGrid();
            headerColumns.add(colTermHeader, 0, 0);
            headerColumns.add(columnTwoHeaderLabel, 1, 0);
            headerColumns.add(colMeaningHeader, 2, 0);
            headerColumns.add(colPosHeader, 3, 0);
            HBox.setHgrow(headerColumns, Priority.ALWAYS);

            Region headerRightSpacer = new Region();
            headerRightSpacer.setMinWidth(DELETE_COL_WIDTH);
            headerRightSpacer.setPrefWidth(DELETE_COL_WIDTH);
            headerRightSpacer.setMaxWidth(DELETE_COL_WIDTH);

            HBox gridHeaderRow = new HBox(8, colIndexHeader, headerColumns, headerRightSpacer);
            gridHeaderRow.getStyleClass().add("bulk-editor-header-row");
            gridHeaderRow.setAlignment(Pos.CENTER_LEFT);

            // Vùng cuộn chứa các hàng nhập liệu động
            this.rowsContainer = new VBox(6);
            this.rowsContainer.setPadding(new Insets(8, 10, 8, 10));

            this.rowsScrollPane = new ScrollPane(rowsContainer);
            this.rowsScrollPane.setId("bulkRowsScrollPane");
            this.rowsScrollPane.setFitToWidth(true);
            this.rowsScrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
            this.rowsScrollPane.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
            this.rowsScrollPane.getStyleClass().add("bulk-editor-scroll");
            VBox.setVgrow(rowsScrollPane, Priority.ALWAYS);
            SmoothScrollHelper.install(rowsScrollPane);

            VBox gridCard = new VBox(0, gridHeaderRow, rowsScrollPane);
            gridCard.getStyleClass().add("bulk-editor-grid-card");
            VBox.setVgrow(gridCard, Priority.ALWAYS);

            // Thanh trạng thái và hai nút Hủy / Lưu ở chân hộp thoại
            this.savingIndicator = new ProgressIndicator();
            this.savingIndicator.setId("bulkSavingIndicator");
            this.savingIndicator.getStyleClass().add("bulk-editor-saving-indicator");
            this.savingIndicator.setPrefSize(18, 18);
            this.savingIndicator.setMaxSize(18, 18);
            this.savingIndicator.setVisible(false);
            this.savingIndicator.setManaged(false);

            this.statusLabel = new Label();
            this.statusLabel.setId("bulkStatusLabel");
            this.statusLabel.setWrapText(true);
            this.statusLabel.setMaxWidth(Double.MAX_VALUE);
            this.statusLabel.setVisible(false);
            this.statusLabel.setManaged(false);
            HBox.setHgrow(statusLabel, Priority.ALWAYS);

            Region footerSpacer = new Region();
            HBox.setHgrow(footerSpacer, Priority.SOMETIMES);

            this.cancelButton = new Button();
            this.cancelButton.setId("bulkCancelButton");
            this.cancelButton.getStyleClass().add("secondary-button");
            this.cancelButton.setCancelButton(true);
            this.cancelButton.setMinWidth(Region.USE_PREF_SIZE);
            this.cancelButton.setOnAction(event -> {
                if (!saving && onCancelRequested != null) {
                    onCancelRequested.run();
                }
            });

            this.saveButton = new Button();
            this.saveButton.setId("bulkSaveButton");
            this.saveButton.getStyleClass().add("primary-button");
            this.saveButton.setGraphic(VectorIconHelper.createIcon(Icon.CHECK, 15.0, "vector-icon-white"));
            this.saveButton.setMinWidth(Region.USE_PREF_SIZE);
            this.saveButton.setOnAction(event -> attemptSave());
            MotionHelper.installTactileFeedback(saveButton);

            HBox footerBar = new HBox(10, savingIndicator, statusLabel, footerSpacer, cancelButton, saveButton);
            footerBar.getStyleClass().add("bulk-editor-footer");
            footerBar.setAlignment(Pos.CENTER_LEFT);

            this.root = new VBox(12, headerBar, controlsPanel, rowActionBar, gridCard, footerBar);
            this.root.getStyleClass().add("bulk-editor-root");
            this.root.setPadding(new Insets(18, 20, 16, 20));

            bindStaticLocalization();
            populateInitialRows();
            updateLanguageDependentUi();
            updateCountersAndButtons();

            MotionHelper.installSmoothDropdownsInSubtree(root);

            this.localeListener = (obs, oldLocale, newLocale) -> refreshDynamicLocalization();
            localizationManager.localeProperty().addListener(localeListener);
        }

        public VBox root() {
            return root;
        }

        public ComboBox<Deck> deckComboBox() {
            return deckComboBox;
        }

        public ComboBox<CardType> cardTypeComboBox() {
            return cardTypeComboBox;
        }

        public ComboBox<String> defaultLevelComboBox() {
            return defaultLevelComboBox;
        }

        public Button addRowButton() {
            return addRowButton;
        }

        public Button addFiveRowsButton() {
            return addFiveRowsButton;
        }

        public Button clearEmptyRowsButton() {
            return clearEmptyRowsButton;
        }

        public Button saveButton() {
            return saveButton;
        }

        public Button cancelButton() {
            return cancelButton;
        }

        public Label columnTwoHeaderLabel() {
            return columnTwoHeaderLabel;
        }

        public Label rowCounterLabel() {
            return rowCounterLabel;
        }

        public Label statusLabel() {
            return statusLabel;
        }

        public ProgressIndicator savingIndicator() {
            return savingIndicator;
        }

        public ScrollPane rowsScrollPane() {
            return rowsScrollPane;
        }

        public List<EditorRow> rows() {
            return Collections.unmodifiableList(rows);
        }

        public boolean isSaving() {
            return saving;
        }

        public Optional<Integer> getSavedCount() {
            return Optional.ofNullable(savedCount);
        }

        /**
         * Gỡ bộ lắng nghe đa ngôn ngữ để tránh rò rỉ bộ nhớ khi đóng hộp thoại.
         */
        public void dispose() {
            localizationManager.localeProperty().removeListener(localeListener);
        }

        private void configureDeckComboBox(List<Deck> availableDecks, Long preselectedDeckId) {
            List<Deck> scopedDecks = activeLearningLanguage == null
                    ? List.copyOf(availableDecks)
                    : availableDecks.stream()
                            .filter(deck -> deck.targetLanguage() == activeLearningLanguage)
                            .toList();

            deckComboBox.setConverter(new StringConverter<>() {
                @Override
                public String toString(Deck deck) {
                    return formatDeckLabel(deck);
                }

                @Override
                public Deck fromString(String string) {
                    return null;
                }
            });
            deckComboBox.setCellFactory(listView -> new ListCell<>() {
                @Override
                protected void updateItem(Deck item, boolean empty) {
                    super.updateItem(item, empty);
                    setText(empty || item == null ? null : formatDeckLabel(item));
                }
            });
            deckComboBox.setButtonCell(new ListCell<>() {
                @Override
                protected void updateItem(Deck item, boolean empty) {
                    super.updateItem(item, empty);
                    setText(empty || item == null ? null : formatDeckLabel(item));
                }
            });
            deckComboBox.getItems().setAll(scopedDecks);

            if (!scopedDecks.isEmpty()) {
                Deck selected = null;
                if (preselectedDeckId != null) {
                    selected = scopedDecks.stream()
                            .filter(deck -> preselectedDeckId.equals(deck.id()))
                            .findFirst()
                            .orElse(null);
                }
                deckComboBox.setValue(selected != null ? selected : scopedDecks.getFirst());
            }

            deckComboBox.valueProperty().addListener((obs, oldDeck, newDeck) -> {
                if (!updatingSelectors) {
                    updateLanguageDependentUi();
                }
            });
        }

        private void configureCardTypeComboBox() {
            cardTypeComboBox.setConverter(new StringConverter<>() {
                @Override
                public String toString(CardType type) {
                    return formatCardType(type);
                }

                @Override
                public CardType fromString(String string) {
                    return null;
                }
            });
            cardTypeComboBox.setCellFactory(listView -> new ListCell<>() {
                @Override
                protected void updateItem(CardType item, boolean empty) {
                    super.updateItem(item, empty);
                    setText(empty || item == null ? null : formatCardType(item));
                }
            });
            cardTypeComboBox.setButtonCell(new ListCell<>() {
                @Override
                protected void updateItem(CardType item, boolean empty) {
                    super.updateItem(item, empty);
                    setText(empty || item == null ? null : formatCardType(item));
                }
            });
            cardTypeComboBox.getItems().setAll(CardType.VOCABULARY, CardType.PHRASE, CardType.GRAMMAR);
            cardTypeComboBox.setValue(CardType.VOCABULARY);
        }

        private void configureDefaultLevelComboBox() {
            defaultLevelComboBox.setConverter(new StringConverter<>() {
                @Override
                public String toString(String level) {
                    return formatLevelOption(level);
                }

                @Override
                public String fromString(String string) {
                    return null;
                }
            });
            defaultLevelComboBox.setCellFactory(listView -> new ListCell<>() {
                @Override
                protected void updateItem(String item, boolean empty) {
                    super.updateItem(item, empty);
                    setText(empty || item == null ? null : formatLevelOption(item));
                }
            });
            defaultLevelComboBox.setButtonCell(new ListCell<>() {
                @Override
                protected void updateItem(String item, boolean empty) {
                    super.updateItem(item, empty);
                    setText(empty || item == null ? null : formatLevelOption(item));
                }
            });
            refreshLevelOptionsForLanguage(resolveSelectedLanguage());
        }

        private void bindStaticLocalization() {
            localizationManager.bind(titleLabel, "multiRowEditor.title");
            localizationManager.bind(subtitleLabel, "multiRowEditor.subtitle");
            localizationManager.bind(deckFieldLabel, "multiRowEditor.field.deck");
            localizationManager.bind(typeFieldLabel, "multiRowEditor.field.type");
            localizationManager.bind(levelFieldLabel, "multiRowEditor.field.defaultLevel");
            localizationManager.bind(addRowButton, "multiRowEditor.action.addRow");
            localizationManager.bind(addFiveRowsButton, "multiRowEditor.action.addFiveRows");
            localizationManager.bind(clearEmptyRowsButton, "multiRowEditor.action.clearEmpty");
            localizationManager.bind(colIndexHeader, "multiRowEditor.col.index");
            localizationManager.bind(colTermHeader, "multiRowEditor.col.term");
            localizationManager.bind(colMeaningHeader, "multiRowEditor.col.meaning");
            localizationManager.bind(colPosHeader, "multiRowEditor.col.partOfSpeech");
            localizationManager.bind(cancelButton, "common.cancel");
        }

        private void refreshDynamicLocalization() {
            updatingSelectors = true;
            try {
                CardType selectedType = cardTypeComboBox.getValue();
                cardTypeComboBox.setValue(null);
                cardTypeComboBox.setValue(selectedType);

                String selectedLevel = defaultLevelComboBox.getValue();
                defaultLevelComboBox.setValue(null);
                defaultLevelComboBox.setValue(selectedLevel);
            } finally {
                updatingSelectors = false;
            }
            updateLanguageDependentUi();
            updateCountersAndButtons();
            if (activeStatus != null) {
                renderStatusBanner();
            }
        }

        private void populateInitialRows() {
            for (int i = 0; i < INITIAL_ROW_COUNT; i++) {
                appendSingleRow();
            }
            renumberRows();
        }

        private void addRows(int count, boolean focusFirstAdded) {
            if (saving || count <= 0) {
                return;
            }
            int remaining = MAX_ROW_COUNT - rows.size();
            if (remaining <= 0) {
                showStatus("multiRowEditor.hint.maxRows", new Object[] {MAX_ROW_COUNT}, false);
                return;
            }
            int toAdd = Math.min(count, remaining);
            EditorRow firstAdded = null;
            for (int i = 0; i < toAdd; i++) {
                EditorRow created = appendSingleRow();
                if (firstAdded == null) {
                    firstAdded = created;
                }
            }
            renumberRows();
            updateCountersAndButtons();
            if (rows.size() >= MAX_ROW_COUNT) {
                showStatus("multiRowEditor.hint.maxRows", new Object[] {MAX_ROW_COUNT}, false);
            } else if (activeStatus != null && !activeStatus.isError()) {
                clearStatus();
            }
            if (focusFirstAdded && firstAdded != null) {
                EditorRow target = firstAdded;
                Platform.runLater(() -> {
                    rowsScrollPane.layout();
                    rowsScrollPane.setVvalue(1.0);
                    target.termField().requestFocus();
                });
            }
        }

        private EditorRow appendSingleRow() {
            Label indexBadge = new Label(String.valueOf(rows.size() + 1));
            indexBadge.getStyleClass().add("bulk-editor-index-badge");
            indexBadge.setMinWidth(INDEX_COL_WIDTH);
            indexBadge.setPrefWidth(INDEX_COL_WIDTH);
            indexBadge.setMaxWidth(INDEX_COL_WIDTH);
            indexBadge.setMinHeight(30);

            TextField termField = createRowInputField();
            TextField readingField = createRowInputField();
            TextField meaningField = createRowInputField();
            TextField partOfSpeechField = createRowInputField();

            GridPane inputGrid = createFourColumnGrid();
            inputGrid.add(termField, 0, 0);
            inputGrid.add(readingField, 1, 0);
            inputGrid.add(meaningField, 2, 0);
            inputGrid.add(partOfSpeechField, 3, 0);
            HBox.setHgrow(inputGrid, Priority.ALWAYS);

            Tooltip deleteTooltip = new Tooltip(localizationManager.get("multiRowEditor.action.deleteRowTooltip"));
            Button deleteButton = new Button();
            deleteButton.getStyleClass().add("bulk-editor-delete-btn");
            deleteButton.setGraphic(VectorIconHelper.createIcon(Icon.TRASH, 14.0));
            deleteButton.setTooltip(deleteTooltip);
            deleteButton.setMinSize(DELETE_COL_WIDTH, 30);
            deleteButton.setPrefSize(DELETE_COL_WIDTH, 30);
            deleteButton.setMaxSize(DELETE_COL_WIDTH, 30);
            // Bỏ qua nút xóa khi nhấn Tab để chuyển thẳng từ ô Từ loại sang ô Thuật ngữ của hàng kế tiếp
            deleteButton.setFocusTraversable(false);

            HBox rowContainer = new HBox(8, indexBadge, inputGrid, deleteButton);
            rowContainer.getStyleClass().add("bulk-editor-row");
            rowContainer.setAlignment(Pos.CENTER_LEFT);

            EditorRow row = new EditorRow(
                    rowContainer,
                    indexBadge,
                    termField,
                    readingField,
                    meaningField,
                    partOfSpeechField,
                    deleteButton,
                    deleteTooltip
            );
            applyRowPrompts(row, resolveSelectedLanguage());

            // Lắng nghe thay đổi nội dung để xóa viền lỗi ngay khi người dùng sửa hợp lệ và cập nhật bộ đếm
            ChangeListener<String> editListener = (obs, oldVal, newVal) -> handleRowTextChanged(row);
            termField.textProperty().addListener(editListener);
            readingField.textProperty().addListener(editListener);
            meaningField.textProperty().addListener(editListener);
            partOfSpeechField.textProperty().addListener(editListener);

            // Điều hướng phím Enter mượt qua từng ô và tự thêm hàng mới ở ô cuối cùng của hàng đáy
            installEnterFocusAdvance(termField, readingField);
            installEnterFocusAdvance(readingField, meaningField);
            installEnterFocusAdvance(meaningField, partOfSpeechField);
            partOfSpeechField.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
                if (event.getCode() == KeyCode.ENTER) {
                    event.consume();
                    handleLastFieldEnter(row);
                }
            });
            partOfSpeechField.setOnAction(event -> handleLastFieldEnter(row));

            deleteButton.setOnAction(event -> deleteRow(row));

            rows.add(row);
            rowsContainer.getChildren().add(rowContainer);
            return row;
        }

        private void installEnterFocusAdvance(TextField currentField, TextField nextField) {
            currentField.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
                if (event.getCode() == KeyCode.ENTER) {
                    event.consume();
                    nextField.requestFocus();
                }
            });
        }

        private void handleLastFieldEnter(EditorRow row) {
            if (saving) {
                return;
            }
            int rowIndex = rows.indexOf(row);
            if (rowIndex < 0) {
                return;
            }
            if (rowIndex < rows.size() - 1) {
                rows.get(rowIndex + 1).termField().requestFocus();
                return;
            }
            if (rows.size() < MAX_ROW_COUNT) {
                EditorRow added = appendSingleRow();
                renumberRows();
                updateCountersAndButtons();
                if (rows.size() >= MAX_ROW_COUNT) {
                    showStatus("multiRowEditor.hint.maxRows", new Object[] {MAX_ROW_COUNT}, false);
                }
                Platform.runLater(() -> {
                    rowsScrollPane.layout();
                    rowsScrollPane.setVvalue(1.0);
                    added.termField().requestFocus();
                });
            } else {
                showStatus("multiRowEditor.hint.maxRows", new Object[] {MAX_ROW_COUNT}, false);
            }
        }

        private void deleteRow(EditorRow row) {
            if (saving) {
                return;
            }
            if (rows.size() <= 1) {
                row.clearTextFields();
                row.clearValidationStyles();
                updateCountersAndButtons();
                return;
            }
            rows.remove(row);
            rowsContainer.getChildren().remove(row.container());
            renumberRows();
            updateCountersAndButtons();
            if (activeStatus != null && !activeStatus.isError()) {
                clearStatus();
            }
        }

        private void clearEmptyRows() {
            if (saving) {
                return;
            }
            List<EditorRow> nonEmpty = new ArrayList<>();
            for (EditorRow row : rows) {
                if (!row.isBlank()) {
                    nonEmpty.add(row);
                }
            }
            rows.clear();
            rowsContainer.getChildren().clear();
            for (EditorRow row : nonEmpty) {
                rows.add(row);
                rowsContainer.getChildren().add(row.container());
            }
            // Luôn giữ lại tối thiểu 1 hàng trống để người dùng tiếp tục gõ ngay lập tức
            if (rows.isEmpty()) {
                appendSingleRow();
            }
            renumberRows();
            updateCountersAndButtons();
            if (activeStatus != null && !activeStatus.isError()) {
                clearStatus();
            }
        }

        private void handleRowTextChanged(EditorRow row) {
            if (row.isBlank()) {
                row.clearValidationStyles();
            } else {
                if (!isBlankText(row.termField().getText())
                        && row.termField().getText().trim().length() <= CardValidator.MAX_TERM_LENGTH) {
                    row.termField().getStyleClass().remove(FIELD_ERROR_STYLE_CLASS);
                }
                if (!isBlankText(row.meaningField().getText())
                        && row.meaningField().getText().trim().length() <= CardValidator.MAX_MEANING_LENGTH) {
                    row.meaningField().getStyleClass().remove(FIELD_ERROR_STYLE_CLASS);
                }
                if (row.readingField().getText() == null
                        || row.readingField().getText().trim().length() <= CardValidator.MAX_READING_LENGTH) {
                    row.readingField().getStyleClass().remove(FIELD_ERROR_STYLE_CLASS);
                }
                if (row.partOfSpeechField().getText() == null
                        || row.partOfSpeechField().getText().trim().length()
                                <= CardValidator.MAX_PART_OF_SPEECH_LENGTH) {
                    row.partOfSpeechField().getStyleClass().remove(FIELD_ERROR_STYLE_CLASS);
                }
                if (!row.hasFieldErrors()) {
                    row.container().getStyleClass().remove(ROW_ERROR_STYLE_CLASS);
                }
            }
            updateCountersAndButtons();
        }

        private void renumberRows() {
            for (int i = 0; i < rows.size(); i++) {
                rows.get(i).indexBadge().setText(String.valueOf(i + 1));
            }
        }

        private void updateLanguageDependentUi() {
            TargetLanguage language = resolveSelectedLanguage();
            String colTwoKey = language == TargetLanguage.EN
                    ? "multiRowEditor.col.readingEn"
                    : "multiRowEditor.col.readingJa";
            columnTwoHeaderLabel.setText(localizationManager.get(colTwoKey));

            for (EditorRow row : rows) {
                applyRowPrompts(row, language);
            }
            refreshLevelOptionsForLanguage(language);
        }

        private void applyRowPrompts(EditorRow row, TargetLanguage language) {
            boolean isEn = language == TargetLanguage.EN;
            row.termField().setPromptText(localizationManager.get(
                    isEn ? "multiRowEditor.prompt.termEn" : "multiRowEditor.prompt.termJa"));
            row.readingField().setPromptText(localizationManager.get(
                    isEn ? "multiRowEditor.prompt.readingEn" : "multiRowEditor.prompt.readingJa"));
            row.meaningField().setPromptText(localizationManager.get("multiRowEditor.prompt.meaning"));
            row.partOfSpeechField().setPromptText(localizationManager.get("multiRowEditor.prompt.partOfSpeech"));
            row.deleteTooltip().setText(localizationManager.get("multiRowEditor.action.deleteRowTooltip"));
        }

        private void refreshLevelOptionsForLanguage(TargetLanguage language) {
            List<String> targetLevels = language == TargetLanguage.EN ? EN_LEVELS : JA_LEVELS;
            String current = defaultLevelComboBox.getValue();
            updatingSelectors = true;
            try {
                defaultLevelComboBox.getItems().setAll(targetLevels);
                if (current != null && targetLevels.contains(current)) {
                    defaultLevelComboBox.setValue(current);
                } else {
                    defaultLevelComboBox.setValue("");
                }
            } finally {
                updatingSelectors = false;
            }
        }

        private void updateCountersAndButtons() {
            int readyCount = 0;
            for (EditorRow row : rows) {
                if (row.isCompleteRequired()) {
                    readyCount++;
                }
            }
            rowCounterLabel.setText(localizationManager.get(
                    "multiRowEditor.counter.summary", readyCount, rows.size(), MAX_ROW_COUNT));

            boolean atCap = rows.size() >= MAX_ROW_COUNT;
            addRowButton.setDisable(saving || atCap);
            addFiveRowsButton.setDisable(saving || atCap);
            clearEmptyRowsButton.setDisable(saving);

            if (saving) {
                saveButton.setText(localizationManager.get("multiRowEditor.action.saving"));
            } else if (readyCount > 0) {
                saveButton.setText(localizationManager.get("multiRowEditor.action.saveCount", readyCount));
            } else {
                saveButton.setText(localizationManager.get("multiRowEditor.action.save"));
            }
        }

        /**
         * Kiểm tra tính hợp lệ của toàn bộ hàng nhập liệu và gửi một tác vụ nền duy nhất
         * trên {@link BackgroundTaskExecutor} để lưu tuần tự các thẻ hợp lệ vào SQLite.
         */
        public void attemptSave() {
            if (saving) {
                return;
            }
            clearStatus();
            for (EditorRow row : rows) {
                row.clearValidationStyles();
            }

            Deck selectedDeck = deckComboBox.getValue();
            if (selectedDeck == null) {
                showStatus("multiRowEditor.validation.noDeck", null, true);
                deckComboBox.requestFocus();
                return;
            }
            CardType selectedType = cardTypeComboBox.getValue() == null
                    ? CardType.VOCABULARY
                    : cardTypeComboBox.getValue();
            String rawLevel = defaultLevelComboBox.getValue();
            ProficiencyLevel defaultLevel = isBlankText(rawLevel) ? null : ProficiencyLevel.of(rawLevel.trim());

            List<DraftCardRow> validDrafts = new ArrayList<>();
            List<Integer> partialRowNumbers = new ArrayList<>();
            List<Integer> tooLongRowNumbers = new ArrayList<>();
            TextField firstInvalidField = null;

            for (int i = 0; i < rows.size(); i++) {
                EditorRow row = rows.get(i);
                if (row.isBlank()) {
                    continue;
                }
                int displayIndex = i + 1;
                String term = trimToNull(row.termField().getText());
                String reading = trimToNull(row.readingField().getText());
                String meaning = trimToNull(row.meaningField().getText());
                String partOfSpeech = trimToNull(row.partOfSpeechField().getText());

                boolean missingTerm = term == null;
                boolean missingMeaning = meaning == null;
                if (missingTerm || missingMeaning) {
                    markRowError(row.container());
                    if (missingTerm) {
                        markFieldError(row.termField());
                        if (firstInvalidField == null) {
                            firstInvalidField = row.termField();
                        }
                    }
                    if (missingMeaning) {
                        markFieldError(row.meaningField());
                        if (firstInvalidField == null) {
                            firstInvalidField = row.meaningField();
                        }
                    }
                    partialRowNumbers.add(displayIndex);
                    continue;
                }

                boolean rowTooLong = false;
                if (term.length() > CardValidator.MAX_TERM_LENGTH) {
                    markFieldError(row.termField());
                    if (firstInvalidField == null) {
                        firstInvalidField = row.termField();
                    }
                    rowTooLong = true;
                }
                if (reading != null && reading.length() > CardValidator.MAX_READING_LENGTH) {
                    markFieldError(row.readingField());
                    if (firstInvalidField == null) {
                        firstInvalidField = row.readingField();
                    }
                    rowTooLong = true;
                }
                if (meaning.length() > CardValidator.MAX_MEANING_LENGTH) {
                    markFieldError(row.meaningField());
                    if (firstInvalidField == null) {
                        firstInvalidField = row.meaningField();
                    }
                    rowTooLong = true;
                }
                if (partOfSpeech != null && partOfSpeech.length() > CardValidator.MAX_PART_OF_SPEECH_LENGTH) {
                    markFieldError(row.partOfSpeechField());
                    if (firstInvalidField == null) {
                        firstInvalidField = row.partOfSpeechField();
                    }
                    rowTooLong = true;
                }
                if (rowTooLong) {
                    markRowError(row.container());
                    tooLongRowNumbers.add(displayIndex);
                    continue;
                }

                validDrafts.add(new DraftCardRow(term, reading, meaning, partOfSpeech));
            }

            if (!partialRowNumbers.isEmpty()) {
                String joined = partialRowNumbers.stream()
                        .map(String::valueOf)
                        .collect(Collectors.joining(", "));
                showStatus("multiRowEditor.validation.partialRows", new Object[] {joined}, true);
                if (firstInvalidField != null) {
                    firstInvalidField.requestFocus();
                }
                return;
            }

            if (!tooLongRowNumbers.isEmpty()) {
                String joined = tooLongRowNumbers.stream()
                        .map(String::valueOf)
                        .collect(Collectors.joining(", "));
                showStatus("multiRowEditor.validation.tooLong", new Object[] {joined}, true);
                if (firstInvalidField != null) {
                    firstInvalidField.requestFocus();
                }
                return;
            }

            if (validDrafts.isEmpty()) {
                showStatus("multiRowEditor.validation.noRows", null, true);
                if (!rows.isEmpty()) {
                    rows.getFirst().termField().requestFocus();
                }
                return;
            }

            // Chụp bản sao bất biến dữ liệu trước khi đẩy toàn bộ lượt lưu thẻ ra luồng nền SQLite
            long deckId = selectedDeck.id();
            List<DraftCardRow> batch = List.copyOf(validDrafts);
            setSavingState(true, batch.size());

            backgroundTaskExecutor.runAsync(() -> {
                int created = 0;
                for (DraftCardRow draft : batch) {
                    cardService.createCard(
                            deckId,
                            selectedType,
                            draft.term(),
                            draft.reading(),
                            draft.meaning(),
                            draft.partOfSpeech(),
                            defaultLevel,
                            null,
                            null,
                            List.of(),
                            List.of()
                    );
                    created++;
                }
                return created;
            }, createdCount -> {
                setSavingState(false, 0);
                savedCount = createdCount;
                if (onSavedCallback != null) {
                    onSavedCallback.accept(createdCount);
                }
            }, error -> {
                setSavingState(false, 0);
                String detail = error == null || error.getMessage() == null
                        ? localizationManager.get("common.error")
                        : error.getMessage();
                showStatus("multiRowEditor.status.saveFailed", new Object[] {detail}, true);
            });
        }

        private void setSavingState(boolean isSavingNow, int batchSize) {
            this.saving = isSavingNow;
            deckComboBox.setDisable(isSavingNow);
            cardTypeComboBox.setDisable(isSavingNow);
            defaultLevelComboBox.setDisable(isSavingNow);
            saveButton.setDisable(isSavingNow);
            cancelButton.setDisable(isSavingNow);
            for (EditorRow row : rows) {
                row.setInputsDisabled(isSavingNow);
            }
            savingIndicator.setVisible(isSavingNow);
            savingIndicator.setManaged(isSavingNow);
            updateCountersAndButtons();
            if (isSavingNow) {
                showStatus("multiRowEditor.status.saving", new Object[] {batchSize}, false);
            }
        }

        private void showStatus(String key, Object[] args, boolean isError) {
            this.activeStatus = new StatusBanner(key, args, isError);
            renderStatusBanner();
        }

        private void renderStatusBanner() {
            if (activeStatus == null) {
                clearStatus();
                return;
            }
            String text = activeStatus.args() == null || activeStatus.args().length == 0
                    ? localizationManager.get(activeStatus.key())
                    : localizationManager.get(activeStatus.key(), activeStatus.args());
            statusLabel.setText(text);
            statusLabel.getStyleClass().removeAll("status-error", "muted-label");
            statusLabel.getStyleClass().add(activeStatus.isError() ? "status-error" : "muted-label");
            statusLabel.setVisible(true);
            statusLabel.setManaged(true);
        }

        private void clearStatus() {
            this.activeStatus = null;
            statusLabel.setText("");
            statusLabel.setVisible(false);
            statusLabel.setManaged(false);
        }

        private TargetLanguage resolveSelectedLanguage() {
            Deck selected = deckComboBox.getValue();
            if (selected != null && selected.targetLanguage() != null) {
                return selected.targetLanguage();
            }
            return activeLearningLanguage != null ? activeLearningLanguage : TargetLanguage.JA;
        }

        private String formatDeckLabel(Deck deck) {
            if (deck == null) {
                return "";
            }
            return deck.title() + " (" + deck.targetLanguage().name() + ")";
        }

        private String formatCardType(CardType type) {
            if (type == null) {
                return "";
            }
            return localizationManager.get("cardType." + type.name());
        }

        private String formatLevelOption(String code) {
            if (code == null || code.isBlank()) {
                return localizationManager.get("multiRowEditor.level.none");
            }
            return code;
        }
    }

    private static GridPane createFourColumnGrid() {
        GridPane grid = new GridPane();
        grid.setHgap(8);

        ColumnConstraints termCol = new ColumnConstraints();
        termCol.setPercentWidth(27.0);
        termCol.setHgrow(Priority.ALWAYS);
        termCol.setFillWidth(true);

        ColumnConstraints readingCol = new ColumnConstraints();
        readingCol.setPercentWidth(23.0);
        readingCol.setHgrow(Priority.ALWAYS);
        readingCol.setFillWidth(true);

        ColumnConstraints meaningCol = new ColumnConstraints();
        meaningCol.setPercentWidth(32.0);
        meaningCol.setHgrow(Priority.ALWAYS);
        meaningCol.setFillWidth(true);

        ColumnConstraints posCol = new ColumnConstraints();
        posCol.setPercentWidth(18.0);
        posCol.setHgrow(Priority.ALWAYS);
        posCol.setFillWidth(true);

        grid.getColumnConstraints().addAll(termCol, readingCol, meaningCol, posCol);
        return grid;
    }

    private static TextField createRowInputField() {
        TextField field = new TextField();
        field.getStyleClass().add("bulk-editor-input");
        field.setMaxWidth(Double.MAX_VALUE);
        GridPane.setHgrow(field, Priority.ALWAYS);
        return field;
    }

    private static void markRowError(HBox rowContainer) {
        if (!rowContainer.getStyleClass().contains(ROW_ERROR_STYLE_CLASS)) {
            rowContainer.getStyleClass().add(ROW_ERROR_STYLE_CLASS);
        }
    }

    private static void markFieldError(TextField field) {
        if (!field.getStyleClass().contains(FIELD_ERROR_STYLE_CLASS)) {
            field.getStyleClass().add(FIELD_ERROR_STYLE_CLASS);
        }
    }

    private static boolean isBlankText(String value) {
        return value == null || value.isBlank();
    }

    private static String trimToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    private record DraftCardRow(String term, String reading, String meaning, String partOfSpeech) {
    }

    private record StatusBanner(String key, Object[] args, boolean isError) {
    }
}
