package com.senkoje.presentation.controller;

import com.senkoje.application.service.AppSettingsService;
import com.senkoje.application.service.CardService;
import com.senkoje.application.service.DeckService;
import com.senkoje.domain.model.Card;
import com.senkoje.domain.model.CardExample;
import com.senkoje.domain.model.CardMeaning;
import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.DeckSettings;
import com.senkoje.domain.model.DefinitionLanguage;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.repository.CardRepository;
import com.senkoje.domain.repository.DeckRepository;
import com.senkoje.infrastructure.backup.BackupMetadata;
import com.senkoje.infrastructure.backup.RestoreResult;
import com.senkoje.infrastructure.backup.SqliteBackupService;
import com.senkoje.infrastructure.exporter.DeckJsonExporter;
import com.senkoje.infrastructure.exporter.ExportCardBundle;
import com.senkoje.infrastructure.exporter.StudySheetExporter;
import com.senkoje.infrastructure.exporter.VocabularyCsvExporter;
import com.senkoje.infrastructure.importer.AnkiApkgImporter;
import com.senkoje.infrastructure.importer.AtomicDeckImporter;
import com.senkoje.infrastructure.importer.DeckJsonImporter;
import com.senkoje.infrastructure.importer.DuplicateStrategy;
import com.senkoje.infrastructure.importer.ImportItemStatus;
import com.senkoje.infrastructure.importer.ImportPreviewItem;
import com.senkoje.infrastructure.importer.ImportPreviewReport;
import com.senkoje.infrastructure.importer.ImportResult;
import com.senkoje.infrastructure.importer.QuizletTextImporter;
import com.senkoje.infrastructure.importer.QuizletTextImporter.CardSeparator;
import com.senkoje.infrastructure.importer.QuizletTextImporter.ParseOptions;
import com.senkoje.infrastructure.importer.QuizletTextImporter.TermDelimiter;
import com.senkoje.infrastructure.importer.VocabularyCsvImporter;
import com.senkoje.presentation.i18n.LocalizationManager;
import com.senkoje.presentation.navigation.RefreshableView;
import com.senkoje.presentation.theme.MotionHelper;
import com.senkoje.presentation.theme.ThemeManager;
import com.senkoje.presentation.theme.VectorIconHelper;
import com.senkoje.presentation.theme.VectorIconHelper.Icon;
import com.senkoje.presentation.util.BackgroundTaskExecutor;
import com.senkoje.presentation.util.DialogHelper;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.text.MessageFormat;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.stage.FileChooser;
import javafx.stage.Window;
import javafx.util.StringConverter;

/**
 * Bộ điều khiển cho màn hình Nhập và Xuất dữ liệu của SenkoJE.
 * Hỗ trợ nhập tệp JSON/CSV/.apkg, xem trước dữ liệu, xuất bộ thẻ và sao lưu/phục hồi SQLite an toàn.
 */
public class ImportExportController implements RefreshableView {

    private final DeckService deckService;
    private final CardService cardService;
    private final DeckRepository deckRepository;
    private final CardRepository cardRepository;
    private final DeckJsonExporter deckJsonExporter;
    private final VocabularyCsvExporter vocabularyCsvExporter;
    private final DeckJsonImporter deckJsonImporter;
    private final VocabularyCsvImporter vocabularyCsvImporter;
    private final AtomicDeckImporter atomicDeckImporter;
    private final AnkiApkgImporter ankiApkgImporter;
    private final QuizletTextImporter quizletTextImporter;
    private final StudySheetExporter studySheetExporter;
    private final SqliteBackupService sqliteBackupService;
    private final LocalizationManager localizationManager;
    private final ThemeManager themeManager;
    private final BackgroundTaskExecutor backgroundTaskExecutor;
    private Runnable onDatabaseRestored;

    private AppSettingsService appSettingsService;
    private final ObjectProperty<TargetLanguage> activeLearningLanguageProperty =
            new SimpleObjectProperty<>(TargetLanguage.JA);
    private final Consumer<TargetLanguage> learningLanguageListener =
            lang -> Platform.runLater(() -> applyActiveLearningLanguage(lang));

    private Path selectedSourcePath;
    private ImportPreviewReport activePreviewReport;
    private ImportPreviewReport activeQuizletPreviewReport;
    private QuizletStatusMessage activeQuizletStatus;
    private StudySheetStatusMessage activeStudySheetStatus;
    private boolean updatingQuizletSelectors = false;

    @FXML
    private Label titleLabel;
    @FXML
    private Label subtitleLabel;

    // Các điều khiển khu vực nhập dữ liệu
    @FXML
    private Label importSectionTitleLabel;
    @FXML
    private Label importSectionDescLabel;
    @FXML
    private Label fileFieldLabel;
    @FXML
    private TextField filePathField;
    @FXML
    private Button chooseFileButton;
    @FXML
    private Label targetDeckFieldLabel;
    @FXML
    private ComboBox<DeckChoice> targetDeckComboBox;
    @FXML
    private Label duplicateStrategyFieldLabel;
    @FXML
    private ComboBox<DuplicateStrategyChoice> duplicateStrategyComboBox;
    @FXML
    private Button previewButton;
    @FXML
    private Button confirmImportButton;
    @FXML
    private Label importProgressLabel;
    @FXML
    private Label previewSummaryLabel;
    @FXML
    private javafx.scene.layout.VBox previewEmptyPlaceholder;
    @FXML
    private Label previewEmptyPlaceholderLabel;

    @FXML
    private TableView<ImportPreviewItem> previewTable;
    @FXML
    private TableColumn<ImportPreviewItem, String> colIndex;
    @FXML
    private TableColumn<ImportPreviewItem, ImportItemStatus> colStatus;
    @FXML
    private TableColumn<ImportPreviewItem, String> colTerm;
    @FXML
    private TableColumn<ImportPreviewItem, String> colReading;
    @FXML
    private TableColumn<ImportPreviewItem, String> colMeaning;
    @FXML
    private TableColumn<ImportPreviewItem, String> colType;
    @FXML
    private TableColumn<ImportPreviewItem, String> colLevel;
    @FXML
    private TableColumn<ImportPreviewItem, String> colMessage;

    // Các điều khiển khu vực dán nhanh Quizlet / TSV
    @FXML
    private Label quizletSectionTitleLabel;
    @FXML
    private Label quizletSectionDescLabel;
    @FXML
    private Label quizletTargetDeckLabel;
    @FXML
    private ComboBox<DeckChoice> quizletTargetDeckComboBox;
    @FXML
    private TextField quizletNewDeckTitleField;
    @FXML
    private Label quizletDelimiterLabel;
    @FXML
    private ComboBox<DelimiterChoice> quizletDelimiterComboBox;
    @FXML
    private TextField quizletCustomDelimiterField;
    @FXML
    private Label quizletCardSeparatorLabel;
    @FXML
    private ComboBox<CardSeparatorChoice> quizletCardSeparatorComboBox;
    @FXML
    private Label quizletDuplicateStrategyLabel;
    @FXML
    private ComboBox<DuplicateStrategyChoice> quizletDuplicateStrategyComboBox;
    @FXML
    private Label quizletInputLabel;
    @FXML
    private TextArea quizletInputArea;
    @FXML
    private Button quizletPreviewButton;
    @FXML
    private Button quizletConfirmImportButton;
    @FXML
    private Button quizletClearButton;
    @FXML
    private Label quizletProgressLabel;
    @FXML
    private Label quizletStatusLabel;
    @FXML
    private Label quizletPreviewSummaryLabel;
    @FXML
    private TableView<ImportPreviewItem> quizletPreviewTable;
    @FXML
    private TableColumn<ImportPreviewItem, String> quizletColIndex;
    @FXML
    private TableColumn<ImportPreviewItem, ImportItemStatus> quizletColStatus;
    @FXML
    private TableColumn<ImportPreviewItem, String> quizletColTerm;
    @FXML
    private TableColumn<ImportPreviewItem, String> quizletColReading;
    @FXML
    private TableColumn<ImportPreviewItem, String> quizletColMeaning;
    @FXML
    private TableColumn<ImportPreviewItem, String> quizletColMessage;

    // Các điều khiển khu vực xuất dữ liệu
    @FXML
    private Label exportSectionTitleLabel;
    @FXML
    private Label exportSectionDescLabel;
    @FXML
    private Label exportDeckFieldLabel;
    @FXML
    private ComboBox<DeckChoice> exportDeckComboBox;
    @FXML
    private Label exportFormatFieldLabel;
    @FXML
    private ComboBox<ExportFormatChoice> exportFormatComboBox;
    @FXML
    private Button exportButton;
    @FXML
    private Label exportProgressLabel;

    // Các điều khiển khu vực xuất bảng ôn tập in ấn (HTML / Markdown)
    @FXML
    private Label studySheetSectionTitleLabel;
    @FXML
    private Label studySheetSectionDescLabel;
    @FXML
    private Label studySheetLayoutFieldLabel;
    @FXML
    private ComboBox<StudySheetLayoutChoice> studySheetLayoutComboBox;
    @FXML
    private Label studySheetFormatFieldLabel;
    @FXML
    private ComboBox<StudySheetFormatChoice> studySheetFormatComboBox;
    @FXML
    private Label studySheetScopeFieldLabel;
    @FXML
    private ComboBox<StudySheetScopeChoice> studySheetScopeComboBox;
    @FXML
    private Button exportStudySheetButton;
    @FXML
    private Label studySheetProgressLabel;
    @FXML
    private Label studySheetStatusLabel;

    // Các điều khiển khu vực sao lưu và phục hồi
    @FXML
    private Label backupSectionTitleLabel;
    @FXML
    private Label backupSectionDescLabel;
    @FXML
    private Button createBackupButton;
    @FXML
    private Button restoreBackupButton;
    @FXML
    private Label backupProgressLabel;

    /**
     * Khởi tạo bộ điều khiển với đầy đủ các dịch vụ và thành phần hạ tầng cần thiết.
     */
    public ImportExportController(
            DeckService deckService,
            CardService cardService,
            DeckRepository deckRepository,
            CardRepository cardRepository,
            DeckJsonExporter deckJsonExporter,
            VocabularyCsvExporter vocabularyCsvExporter,
            DeckJsonImporter deckJsonImporter,
            VocabularyCsvImporter vocabularyCsvImporter,
            AtomicDeckImporter atomicDeckImporter,
            AnkiApkgImporter ankiApkgImporter,
            SqliteBackupService sqliteBackupService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor
    ) {
        this.deckService = Objects.requireNonNull(deckService, "deckService must not be null");
        this.cardService = Objects.requireNonNull(cardService, "cardService must not be null");
        this.deckRepository = Objects.requireNonNull(deckRepository, "deckRepository must not be null");
        this.cardRepository = Objects.requireNonNull(cardRepository, "cardRepository must not be null");
        this.deckJsonExporter = Objects.requireNonNull(deckJsonExporter, "deckJsonExporter must not be null");
        this.vocabularyCsvExporter = Objects.requireNonNull(vocabularyCsvExporter, "vocabularyCsvExporter must not be null");
        this.deckJsonImporter = Objects.requireNonNull(deckJsonImporter, "deckJsonImporter must not be null");
        this.vocabularyCsvImporter = Objects.requireNonNull(vocabularyCsvImporter, "vocabularyCsvImporter must not be null");
        this.atomicDeckImporter = Objects.requireNonNull(atomicDeckImporter, "atomicDeckImporter must not be null");
        this.ankiApkgImporter = Objects.requireNonNull(ankiApkgImporter, "ankiApkgImporter must not be null");
        this.quizletTextImporter = new QuizletTextImporter();
        this.studySheetExporter = new StudySheetExporter();
        this.sqliteBackupService = Objects.requireNonNull(sqliteBackupService, "sqliteBackupService must not be null");
        this.localizationManager = Objects.requireNonNull(localizationManager, "localizationManager must not be null");
        this.themeManager = Objects.requireNonNull(themeManager, "themeManager must not be null");
        this.backgroundTaskExecutor = Objects.requireNonNull(backgroundTaskExecutor, "backgroundTaskExecutor must not be null");
        this.appSettingsService = localizationManager.getAppSettingsService();
    }

    /**
     * Gắn dịch vụ cài đặt ứng dụng để đồng bộ ngôn ngữ đang học hiện hành (JA hoặc EN)
     * cho khu vực Dán nhanh Quizlet / TSV (tiêu đề cột đọc/IPA và phạm vi bộ thẻ đích).
     *
     * @param appSettingsService dịch vụ cài đặt ứng dụng (có thể null)
     */
    public void setAppSettingsService(AppSettingsService appSettingsService) {
        if (this.appSettingsService != null) {
            this.appSettingsService.removeLearningLanguageListener(learningLanguageListener);
        }
        this.appSettingsService = appSettingsService;
        if (this.appSettingsService != null) {
            this.appSettingsService.addLearningLanguageListener(learningLanguageListener);
            applyActiveLearningLanguage(this.appSettingsService.getLearningLanguage());
        } else {
            applyActiveLearningLanguage(TargetLanguage.JA);
        }
    }

    @FXML
    private void initialize() {
        chooseFileButton.setGraphic(VectorIconHelper.createIcon(Icon.FOLDER, 15.0));
        previewButton.setGraphic(VectorIconHelper.createIcon(Icon.SEARCH, 15.0));
        confirmImportButton.setGraphic(VectorIconHelper.createIcon(Icon.UPLOAD, 15.0, "vector-icon-white"));
        if (quizletPreviewButton != null) {
            quizletPreviewButton.setGraphic(VectorIconHelper.createIcon(Icon.SEARCH, 15.0));
        }
        if (quizletConfirmImportButton != null) {
            quizletConfirmImportButton.setGraphic(VectorIconHelper.createIcon(Icon.UPLOAD, 15.0, "vector-icon-white"));
            MotionHelper.installTactileFeedback(quizletConfirmImportButton);
        }
        if (quizletClearButton != null) {
            quizletClearButton.setGraphic(VectorIconHelper.createIcon(Icon.CLEAR, 14.0));
        }
        exportButton.setGraphic(VectorIconHelper.createIcon(Icon.DOWNLOAD, 15.0, "vector-icon-white"));
        if (exportStudySheetButton != null) {
            exportStudySheetButton.setGraphic(VectorIconHelper.createIcon(Icon.DOWNLOAD, 15.0));
            MotionHelper.installTactileFeedback(exportStudySheetButton);
        }
        createBackupButton.setGraphic(VectorIconHelper.createIcon(Icon.FOLDER, 15.0, "vector-icon-white"));
        restoreBackupButton.setGraphic(VectorIconHelper.createIcon(Icon.REFRESH, 15.0));
        MotionHelper.installTactileFeedback(confirmImportButton);
        MotionHelper.installTactileFeedback(exportButton);
        MotionHelper.installTactileFeedback(createBackupButton);

        activeLearningLanguageProperty.set(resolveActiveLearningLanguage());
        if (appSettingsService != null) {
            appSettingsService.addLearningLanguageListener(learningLanguageListener);
        }

        bindLocalization();
        configureTableColumns();
        configureQuizletTableColumns();
        configureDuplicateStrategies();
        configureQuizletControls();
        configureExportFormats();
        configureStudySheetControls();
        configureDeckSelectors();
        localizationManager.localeProperty().addListener((obs, oldLocale, newLocale) -> refreshLocalizedState());
        refresh();
    }

    @Override
    public void refresh() {
        activeLearningLanguageProperty.set(resolveActiveLearningLanguage());
        populateDeckChoices();
    }

    private void bindLocalization() {
        localizationManager.bind(titleLabel, "importExport.title");
        localizationManager.bind(subtitleLabel, "importExport.subtitle");

        localizationManager.bind(importSectionTitleLabel, "importExport.importSection");
        localizationManager.bind(importSectionDescLabel, "importExport.importSectionDesc");
        localizationManager.bind(fileFieldLabel, "importExport.fileLabel");
        localizationManager.bindPrompt(filePathField, "importExport.filePrompt");
        localizationManager.bind(chooseFileButton, "importExport.chooseFile");
        localizationManager.bind(targetDeckFieldLabel, "importExport.targetDeckLabel");
        localizationManager.bind(duplicateStrategyFieldLabel, "importExport.duplicateStrategyLabel");
        localizationManager.bind(previewButton, "importExport.previewButton");
        localizationManager.bind(confirmImportButton, "importExport.confirmImportButton");

        localizationManager.bindColumn(colIndex, "importExport.col.index");
        localizationManager.bindColumn(colStatus, "importExport.col.status");
        localizationManager.bindColumn(colTerm, "importExport.col.term");
        localizationManager.bindColumn(colReading, "importExport.col.reading");
        localizationManager.bindColumn(colMeaning, "importExport.col.meaning");
        localizationManager.bindColumn(colType, "importExport.col.cardType");
        localizationManager.bindColumn(colLevel, "importExport.col.level");
        localizationManager.bindColumn(colMessage, "importExport.col.message");

        Label emptyTableLabel = new Label();
        emptyTableLabel.getStyleClass().add("muted-label");
        localizationManager.bind(emptyTableLabel, "importExport.previewTableEmpty");
        previewTable.setPlaceholder(emptyTableLabel);
        if (previewEmptyPlaceholderLabel != null) {
            localizationManager.bind(previewEmptyPlaceholderLabel, "importExport.previewTableEmpty");
        }
        updatePreviewTableVisibility(false);

        if (quizletSectionTitleLabel != null) {
            localizationManager.bind(quizletSectionTitleLabel, "importExport.quizlet.sectionTitle");
            localizationManager.bind(quizletSectionDescLabel, "importExport.quizlet.sectionDesc");
            localizationManager.bind(quizletTargetDeckLabel, "importExport.quizlet.targetDeckLabel");
            localizationManager.bindPrompt(quizletNewDeckTitleField, "importExport.quizlet.newDeckTitlePrompt");
            localizationManager.bind(quizletDelimiterLabel, "importExport.quizlet.delimiterLabel");
            localizationManager.bindPrompt(quizletCustomDelimiterField, "importExport.quizlet.customDelimiterPrompt");
            localizationManager.bind(quizletCardSeparatorLabel, "importExport.quizlet.separatorLabel");
            localizationManager.bind(quizletDuplicateStrategyLabel, "importExport.duplicateStrategyLabel");
            localizationManager.bind(quizletInputLabel, "importExport.quizlet.inputLabel");
            localizationManager.bind(quizletPreviewButton, "importExport.quizlet.previewButton");
            localizationManager.bind(quizletConfirmImportButton, "importExport.quizlet.importButton");
            localizationManager.bind(quizletClearButton, "importExport.quizlet.clearButton");

            // Văn bản gợi ý và tiêu đề cột 2 thích ứng động theo ngôn ngữ đang học (JA: Kana / EN: IPA)
            quizletInputArea.promptTextProperty().bind(Bindings.createStringBinding(
                    () -> activeLearningLanguageProperty.get() == TargetLanguage.EN
                            ? localizationManager.get("importExport.quizlet.inputPromptEn")
                            : localizationManager.get("importExport.quizlet.inputPromptJa"),
                    activeLearningLanguageProperty,
                    localizationManager.localeProperty()
            ));

            localizationManager.bindColumn(quizletColIndex, "importExport.col.index");
            localizationManager.bindColumn(quizletColStatus, "importExport.col.status");
            localizationManager.bindColumn(quizletColTerm, "importExport.col.term");
            quizletColReading.textProperty().bind(Bindings.createStringBinding(
                    () -> activeLearningLanguageProperty.get() == TargetLanguage.EN
                            ? localizationManager.get("importExport.quizlet.col.readingEn")
                            : localizationManager.get("importExport.quizlet.col.readingJa"),
                    activeLearningLanguageProperty,
                    localizationManager.localeProperty()
            ));
            localizationManager.bindColumn(quizletColMeaning, "importExport.col.meaning");
            localizationManager.bindColumn(quizletColMessage, "importExport.col.message");

            Label emptyQuizletTableLabel = new Label();
            emptyQuizletTableLabel.getStyleClass().add("muted-label");
            localizationManager.bind(emptyQuizletTableLabel, "importExport.previewTableEmpty");
            quizletPreviewTable.setPlaceholder(emptyQuizletTableLabel);
        }

        localizationManager.bind(exportSectionTitleLabel, "importExport.exportSection");
        localizationManager.bind(exportSectionDescLabel, "importExport.exportSectionDesc");
        localizationManager.bind(exportDeckFieldLabel, "importExport.exportDeckLabel");
        localizationManager.bind(exportFormatFieldLabel, "importExport.exportFormatLabel");
        localizationManager.bind(exportButton, "importExport.exportButton");

        if (studySheetSectionTitleLabel != null) {
            localizationManager.bind(studySheetSectionTitleLabel, "studySheet.section.title");
            localizationManager.bind(studySheetSectionDescLabel, "studySheet.section.desc");
            localizationManager.bind(studySheetLayoutFieldLabel, "studySheet.field.layout");
            localizationManager.bind(studySheetFormatFieldLabel, "studySheet.field.format");
            localizationManager.bind(studySheetScopeFieldLabel, "studySheet.field.scope");
            localizationManager.bind(exportStudySheetButton, "studySheet.button.exportFull");
            Tooltip studySheetTooltip = new Tooltip();
            localizationManager.bindTooltip(studySheetTooltip, "studySheet.button.exportTooltip");
            exportStudySheetButton.setTooltip(studySheetTooltip);
        }

        localizationManager.bind(backupSectionTitleLabel, "importExport.backupSection");
        localizationManager.bind(backupSectionDescLabel, "importExport.backupSectionDesc");
        localizationManager.bind(createBackupButton, "importExport.createBackupButton");
        localizationManager.bind(restoreBackupButton, "importExport.restoreBackupButton");
    }

    private void configureTableColumns() {
        colIndex.setCellValueFactory(cell -> new SimpleStringProperty(String.valueOf(cell.getValue().index())));
        colStatus.setCellValueFactory(cell -> cell.getValue().status() != null
                ? new javafx.beans.property.SimpleObjectProperty<>(cell.getValue().status())
                : null);
        colStatus.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(ImportItemStatus item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setGraphic(null);
                    setStyle(null);
                } else {
                    String labelText = localizationManager.get("importExport.status." + item.name());
                    Label badge = new Label(labelText);
                    badge.getStyleClass().add(switch (item) {
                        case VALID -> "status-badge-valid";
                        case DUPLICATE -> "status-badge-duplicate";
                        case INVALID -> "status-badge-invalid";
                    });
                    setGraphic(badge);
                    setText(null);
                }
            }
        });

        colTerm.setCellValueFactory(cell -> new SimpleStringProperty(
                cell.getValue().card() != null ? cell.getValue().card().term() : ""));
        colReading.setCellValueFactory(cell -> new SimpleStringProperty(
                cell.getValue().card() != null && cell.getValue().card().reading() != null
                        ? cell.getValue().card().reading() : ""));
        colMeaning.setCellValueFactory(cell -> new SimpleStringProperty(
                cell.getValue().card() != null ? cell.getValue().card().meaning() : ""));
        colType.setCellValueFactory(cell -> new SimpleStringProperty(
                cell.getValue().card() != null && cell.getValue().card().cardType() != null
                        ? cell.getValue().card().cardType().name() : ""));
        colLevel.setCellValueFactory(cell -> new SimpleStringProperty(
                cell.getValue().card() != null && cell.getValue().card().level() != null
                        ? cell.getValue().card().level().code() : ""));
        colMessage.setCellValueFactory(cell -> new SimpleStringProperty(
                cell.getValue().message() != null ? cell.getValue().message() : ""));
    }

    private void configureQuizletTableColumns() {
        if (quizletPreviewTable == null) {
            return;
        }
        quizletPreviewTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_ALL_COLUMNS);
        quizletColIndex.setCellValueFactory(cell -> new SimpleStringProperty(String.valueOf(cell.getValue().index())));
        quizletColStatus.setCellValueFactory(cell -> cell.getValue().status() != null
                ? new SimpleObjectProperty<>(cell.getValue().status())
                : null);
        quizletColStatus.setCellFactory(col -> createStatusBadgeCell());
        quizletColTerm.setCellValueFactory(cell -> new SimpleStringProperty(
                cell.getValue().card() != null ? cell.getValue().card().term() : ""));
        quizletColReading.setCellValueFactory(cell -> new SimpleStringProperty(
                cell.getValue().card() != null && cell.getValue().card().reading() != null
                        ? cell.getValue().card().reading() : ""));
        quizletColMeaning.setCellValueFactory(cell -> new SimpleStringProperty(
                cell.getValue().card() != null ? cell.getValue().card().meaning() : ""));
        quizletColMessage.setCellValueFactory(cell -> new SimpleStringProperty(
                cell.getValue().message() != null ? cell.getValue().message() : ""));
    }

    private TableCell<ImportPreviewItem, ImportItemStatus> createStatusBadgeCell() {
        return new TableCell<>() {
            @Override
            protected void updateItem(ImportItemStatus item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setGraphic(null);
                    setStyle(null);
                } else {
                    String labelText = localizationManager.get("importExport.status." + item.name());
                    Label badge = new Label(labelText);
                    badge.getStyleClass().add(switch (item) {
                        case VALID -> "status-badge-valid";
                        case DUPLICATE -> "status-badge-duplicate";
                        case INVALID -> "status-badge-invalid";
                    });
                    setGraphic(badge);
                    setText(null);
                }
            }
        };
    }

    private void configureQuizletControls() {
        if (quizletDelimiterComboBox == null) {
            return;
        }

        quizletDelimiterComboBox.setItems(FXCollections.observableArrayList(
                new DelimiterChoice(TermDelimiter.TAB, "importExport.quizlet.delimiter.tab"),
                new DelimiterChoice(TermDelimiter.COMMA, "importExport.quizlet.delimiter.comma"),
                new DelimiterChoice(TermDelimiter.SEMICOLON, "importExport.quizlet.delimiter.semicolon"),
                new DelimiterChoice(TermDelimiter.HYPHEN, "importExport.quizlet.delimiter.hyphen"),
                new DelimiterChoice(TermDelimiter.CUSTOM, "importExport.quizlet.delimiter.custom")
        ));
        StringConverter<DelimiterChoice> delimiterConverter = new StringConverter<>() {
            @Override
            public String toString(DelimiterChoice object) {
                return object != null ? localizationManager.get(object.labelKey()) : "";
            }

            @Override
            public DelimiterChoice fromString(String string) {
                return null;
            }
        };
        quizletDelimiterComboBox.setConverter(delimiterConverter);
        quizletDelimiterComboBox.setButtonCell(createComboBoxCell(delimiterConverter));
        quizletDelimiterComboBox.setCellFactory(listView -> createComboBoxCell(delimiterConverter));
        quizletDelimiterComboBox.getSelectionModel().selectFirst();
        quizletDelimiterComboBox.valueProperty().addListener((obs, oldVal, newVal) -> {
            boolean custom = newVal != null && newVal.delimiter() == TermDelimiter.CUSTOM;
            quizletCustomDelimiterField.setVisible(custom);
            quizletCustomDelimiterField.setManaged(custom);
            invalidateQuizletPreview();
        });

        quizletCardSeparatorComboBox.setItems(FXCollections.observableArrayList(
                new CardSeparatorChoice(CardSeparator.NEWLINE, "importExport.quizlet.separator.newline"),
                new CardSeparatorChoice(CardSeparator.BLANK_LINE, "importExport.quizlet.separator.blankLine")
        ));
        StringConverter<CardSeparatorChoice> separatorConverter = new StringConverter<>() {
            @Override
            public String toString(CardSeparatorChoice object) {
                return object != null ? localizationManager.get(object.labelKey()) : "";
            }

            @Override
            public CardSeparatorChoice fromString(String string) {
                return null;
            }
        };
        quizletCardSeparatorComboBox.setConverter(separatorConverter);
        quizletCardSeparatorComboBox.setButtonCell(createComboBoxCell(separatorConverter));
        quizletCardSeparatorComboBox.setCellFactory(listView -> createComboBoxCell(separatorConverter));
        quizletCardSeparatorComboBox.getSelectionModel().selectFirst();
        quizletCardSeparatorComboBox.valueProperty().addListener((obs, oldVal, newVal) -> invalidateQuizletPreview());

        quizletDuplicateStrategyComboBox.setItems(FXCollections.observableArrayList(
                new DuplicateStrategyChoice(DuplicateStrategy.SKIP, "importExport.duplicate.skip"),
                new DuplicateStrategyChoice(DuplicateStrategy.OVERWRITE, "importExport.duplicate.overwrite"),
                new DuplicateStrategyChoice(DuplicateStrategy.IMPORT_AS_DUPLICATE, "importExport.duplicate.importAsDuplicate")
        ));
        StringConverter<DuplicateStrategyChoice> dupConverter = new StringConverter<>() {
            @Override
            public String toString(DuplicateStrategyChoice object) {
                return object != null ? localizationManager.get(object.labelKey()) : "";
            }

            @Override
            public DuplicateStrategyChoice fromString(String string) {
                return null;
            }
        };
        quizletDuplicateStrategyComboBox.setConverter(dupConverter);
        quizletDuplicateStrategyComboBox.setButtonCell(createComboBoxCell(dupConverter));
        quizletDuplicateStrategyComboBox.setCellFactory(listView -> createComboBoxCell(dupConverter));
        quizletDuplicateStrategyComboBox.getSelectionModel().selectFirst();

        StringConverter<DeckChoice> quizletDeckConverter = new StringConverter<>() {
            @Override
            public String toString(DeckChoice object) {
                if (object == null) {
                    return "";
                }
                if (object.isNewDeck()) {
                    return localizationManager.get(
                            "importExport.quizlet.newDeckOption",
                            activeLearningLanguageProperty.get().name()
                    );
                }
                return object.displayText();
            }

            @Override
            public DeckChoice fromString(String string) {
                return null;
            }
        };
        quizletTargetDeckComboBox.setConverter(quizletDeckConverter);
        quizletTargetDeckComboBox.setButtonCell(createComboBoxCell(quizletDeckConverter));
        quizletTargetDeckComboBox.setCellFactory(listView -> createComboBoxCell(quizletDeckConverter));
        quizletTargetDeckComboBox.valueProperty().addListener((obs, oldVal, newVal) -> {
            updateQuizletNewDeckTitleVisibility(newVal);
            if (!updatingQuizletSelectors) {
                invalidateQuizletPreview();
            }
        });

        quizletCustomDelimiterField.textProperty().addListener((obs, oldVal, newVal) -> invalidateQuizletPreview());
        quizletInputArea.textProperty().addListener((obs, oldVal, newVal) -> invalidateQuizletPreview());
    }

    private void configureDuplicateStrategies() {
        duplicateStrategyComboBox.setItems(FXCollections.observableArrayList(
                new DuplicateStrategyChoice(DuplicateStrategy.SKIP, "importExport.duplicate.skip"),
                new DuplicateStrategyChoice(DuplicateStrategy.OVERWRITE, "importExport.duplicate.overwrite"),
                new DuplicateStrategyChoice(DuplicateStrategy.IMPORT_AS_DUPLICATE, "importExport.duplicate.importAsDuplicate")
        ));
        StringConverter<DuplicateStrategyChoice> converter = new StringConverter<>() {
            @Override
            public String toString(DuplicateStrategyChoice object) {
                return object != null ? localizationManager.get(object.labelKey()) : "";
            }

            @Override
            public DuplicateStrategyChoice fromString(String string) {
                return null;
            }
        };
        duplicateStrategyComboBox.setConverter(converter);
        duplicateStrategyComboBox.setButtonCell(createComboBoxCell(converter));
        duplicateStrategyComboBox.setCellFactory(listView -> createComboBoxCell(converter));
        duplicateStrategyComboBox.getSelectionModel().selectFirst();
    }

    private void configureExportFormats() {
        exportFormatComboBox.setItems(FXCollections.observableArrayList(
                new ExportFormatChoice(ExportFormat.JSON, "importExport.format.json"),
                new ExportFormatChoice(ExportFormat.CSV, "importExport.format.csv")
        ));
        StringConverter<ExportFormatChoice> converter = new StringConverter<>() {
            @Override
            public String toString(ExportFormatChoice object) {
                return object != null ? localizationManager.get(object.labelKey()) : "";
            }

            @Override
            public ExportFormatChoice fromString(String string) {
                return null;
            }
        };
        exportFormatComboBox.setConverter(converter);
        exportFormatComboBox.setButtonCell(createComboBoxCell(converter));
        exportFormatComboBox.setCellFactory(listView -> createComboBoxCell(converter));
        exportFormatComboBox.getSelectionModel().selectFirst();
    }

    private void configureStudySheetControls() {
        if (studySheetLayoutComboBox == null) {
            return;
        }
        studySheetLayoutComboBox.setItems(FXCollections.observableArrayList(
                new StudySheetLayoutChoice(StudySheetExporter.Layout.GLOSSARY, "studySheet.layout.glossary"),
                new StudySheetLayoutChoice(StudySheetExporter.Layout.PRACTICE_TEST, "studySheet.layout.practiceTest")
        ));
        StringConverter<StudySheetLayoutChoice> layoutConverter = new StringConverter<>() {
            @Override
            public String toString(StudySheetLayoutChoice object) {
                return object != null ? localizationManager.get(object.labelKey()) : "";
            }

            @Override
            public StudySheetLayoutChoice fromString(String string) {
                return null;
            }
        };
        studySheetLayoutComboBox.setConverter(layoutConverter);
        studySheetLayoutComboBox.setButtonCell(createComboBoxCell(layoutConverter));
        studySheetLayoutComboBox.setCellFactory(listView -> createComboBoxCell(layoutConverter));
        studySheetLayoutComboBox.getSelectionModel().selectFirst();

        studySheetFormatComboBox.setItems(FXCollections.observableArrayList(
                new StudySheetFormatChoice(StudySheetExporter.Format.HTML, "studySheet.format.html"),
                new StudySheetFormatChoice(StudySheetExporter.Format.MARKDOWN, "studySheet.format.markdown")
        ));
        StringConverter<StudySheetFormatChoice> formatConverter = new StringConverter<>() {
            @Override
            public String toString(StudySheetFormatChoice object) {
                return object != null ? localizationManager.get(object.labelKey()) : "";
            }

            @Override
            public StudySheetFormatChoice fromString(String string) {
                return null;
            }
        };
        studySheetFormatComboBox.setConverter(formatConverter);
        studySheetFormatComboBox.setButtonCell(createComboBoxCell(formatConverter));
        studySheetFormatComboBox.setCellFactory(listView -> createComboBoxCell(formatConverter));
        studySheetFormatComboBox.getSelectionModel().selectFirst();

        studySheetScopeComboBox.setItems(FXCollections.observableArrayList(
                new StudySheetScopeChoice(StudySheetExporter.Scope.ALL_ACTIVE, "studySheet.scope.all"),
                new StudySheetScopeChoice(StudySheetExporter.Scope.STARRED_ONLY, "studySheet.scope.starred")
        ));
        StringConverter<StudySheetScopeChoice> scopeConverter = new StringConverter<>() {
            @Override
            public String toString(StudySheetScopeChoice object) {
                return object != null ? localizationManager.get(object.labelKey()) : "";
            }

            @Override
            public StudySheetScopeChoice fromString(String string) {
                return null;
            }
        };
        studySheetScopeComboBox.setConverter(scopeConverter);
        studySheetScopeComboBox.setButtonCell(createComboBoxCell(scopeConverter));
        studySheetScopeComboBox.setCellFactory(listView -> createComboBoxCell(scopeConverter));
        studySheetScopeComboBox.getSelectionModel().selectFirst();
    }

    private void configureDeckSelectors() {
        StringConverter<DeckChoice> targetConverter = new StringConverter<>() {
            @Override
            public String toString(DeckChoice object) {
                if (object == null) {
                    return "";
                }
                return object.isNewDeck()
                        ? localizationManager.get("importExport.newDeckOption")
                        : object.displayText();
            }

            @Override
            public DeckChoice fromString(String string) {
                return null;
            }
        };
        targetDeckComboBox.setConverter(targetConverter);
        targetDeckComboBox.setButtonCell(createComboBoxCell(targetConverter));
        targetDeckComboBox.setCellFactory(listView -> createComboBoxCell(targetConverter));

        StringConverter<DeckChoice> exportConverter = new StringConverter<>() {
            @Override
            public String toString(DeckChoice object) {
                return object != null ? object.displayText() : "";
            }

            @Override
            public DeckChoice fromString(String string) {
                return null;
            }
        };
        exportDeckComboBox.setConverter(exportConverter);
        exportDeckComboBox.setButtonCell(createComboBoxCell(exportConverter));
        exportDeckComboBox.setCellFactory(listView -> createComboBoxCell(exportConverter));
    }

    private void populateDeckChoices() {
        applyDeckChoices(deckRepository.findAll());
    }

    private void applyDeckChoices(List<Deck> decks) {
        DeckChoice previousTarget = targetDeckComboBox.getValue();
        DeckChoice previousExport = exportDeckComboBox.getValue();

        List<DeckChoice> choices = new ArrayList<>();
        choices.add(DeckChoice.newDeckOption());
        for (Deck deck : decks) {
            choices.add(DeckChoice.existingDeck(deck));
        }

        targetDeckComboBox.setItems(FXCollections.observableArrayList(choices));
        DeckChoice restoredTarget = findMatchingDeckChoice(choices, previousTarget);
        if (restoredTarget != null) {
            targetDeckComboBox.setValue(restoredTarget);
        } else {
            targetDeckComboBox.getSelectionModel().selectFirst();
        }

        List<DeckChoice> exportChoices = new ArrayList<>();
        for (Deck deck : decks) {
            exportChoices.add(DeckChoice.existingDeck(deck));
        }
        exportDeckComboBox.setItems(FXCollections.observableArrayList(exportChoices));
        DeckChoice restoredExport = findMatchingDeckChoice(exportChoices, previousExport);
        if (restoredExport != null) {
            exportDeckComboBox.setValue(restoredExport);
        } else if (!exportChoices.isEmpty()) {
            exportDeckComboBox.getSelectionModel().selectFirst();
        }

        populateQuizletDeckChoices(decks);
    }

    private void populateQuizletDeckChoices(List<Deck> allDecks) {
        if (quizletTargetDeckComboBox == null) {
            return;
        }
        updatingQuizletSelectors = true;
        try {
            DeckChoice previousQuizletTarget = quizletTargetDeckComboBox.getValue();
            TargetLanguage activeLang = activeLearningLanguageProperty.get();

            List<DeckChoice> scopedChoices = new ArrayList<>();
            scopedChoices.add(DeckChoice.newDeckOption());
            for (Deck deck : allDecks) {
                if (deck.targetLanguage() == activeLang) {
                    scopedChoices.add(DeckChoice.existingDeck(deck));
                }
            }

            quizletTargetDeckComboBox.setItems(FXCollections.observableArrayList(scopedChoices));
            DeckChoice restored = findMatchingDeckChoice(scopedChoices, previousQuizletTarget);
            if (restored != null) {
                quizletTargetDeckComboBox.setValue(restored);
            } else {
                quizletTargetDeckComboBox.getSelectionModel().selectFirst();
            }
            updateQuizletNewDeckTitleVisibility(quizletTargetDeckComboBox.getValue());
        } finally {
            updatingQuizletSelectors = false;
        }
    }

    private void applyActiveLearningLanguage(TargetLanguage language) {
        TargetLanguage effective = language == null ? TargetLanguage.JA : language;
        activeLearningLanguageProperty.set(effective);
        if (quizletTargetDeckComboBox != null) {
            // Đọc danh sách bộ thẻ trên luồng nền để không chạy SQLite trên luồng giao diện JavaFX
            backgroundTaskExecutor.runAsync(
                    deckRepository::findAll,
                    decks -> {
                        populateQuizletDeckChoices(decks);
                        refreshComboBoxDisplay(quizletTargetDeckComboBox);
                    },
                    throwable -> {
                        // Bỏ qua nếu màn hình chưa gắn vào cửa sổ hoặc bị đóng trong lúc làm mới
                    }
            );
        }
    }

    private TargetLanguage resolveActiveLearningLanguage() {
        if (appSettingsService != null) {
            return appSettingsService.getLearningLanguage();
        }
        return TargetLanguage.JA;
    }

    private void updateQuizletNewDeckTitleVisibility(DeckChoice selectedChoice) {
        if (quizletNewDeckTitleField == null) {
            return;
        }
        boolean creatingNew = selectedChoice == null || selectedChoice.isNewDeck();
        quizletNewDeckTitleField.setVisible(creatingNew);
        quizletNewDeckTitleField.setManaged(creatingNew);
    }

    /**
     * Làm mới toàn bộ chuỗi hiển thị theo ngôn ngữ mới mà vẫn giữ nguyên dữ liệu xem trước và lựa chọn hiện tại.
     */
    private void refreshLocalizedState() {
        refreshComboBoxDisplay(targetDeckComboBox);
        refreshComboBoxDisplay(duplicateStrategyComboBox);
        refreshComboBoxDisplay(exportFormatComboBox);
        if (studySheetLayoutComboBox != null) {
            refreshComboBoxDisplay(studySheetLayoutComboBox);
            refreshComboBoxDisplay(studySheetFormatComboBox);
            refreshComboBoxDisplay(studySheetScopeComboBox);
        }

        if (quizletTargetDeckComboBox != null) {
            updatingQuizletSelectors = true;
            try {
                refreshComboBoxDisplay(quizletTargetDeckComboBox);
                refreshComboBoxDisplay(quizletDelimiterComboBox);
                refreshComboBoxDisplay(quizletCardSeparatorComboBox);
                refreshComboBoxDisplay(quizletDuplicateStrategyComboBox);
            } finally {
                updatingQuizletSelectors = false;
            }
        }

        if (activePreviewReport != null && previewSummaryLabel.isVisible()) {
            updatePreviewSummary();
        }
        if (activeQuizletPreviewReport != null && quizletPreviewSummaryLabel != null
                && quizletPreviewSummaryLabel.isVisible()) {
            updateQuizletPreviewSummary();
        }
        if (activeQuizletStatus != null && quizletStatusLabel != null && quizletStatusLabel.isVisible()) {
            renderQuizletStatus(activeQuizletStatus);
        }
        if (activeStudySheetStatus != null && studySheetStatusLabel != null && studySheetStatusLabel.isVisible()) {
            renderStudySheetStatus(activeStudySheetStatus);
        }

        previewTable.refresh();
        if (quizletPreviewTable != null) {
            quizletPreviewTable.refresh();
        }
    }

    private <T> void refreshComboBoxDisplay(ComboBox<T> comboBox) {
        T selected = comboBox.getValue();
        List<T> items = new ArrayList<>(comboBox.getItems());
        StringConverter<T> converter = comboBox.getConverter();
        comboBox.setButtonCell(createComboBoxCell(converter));
        comboBox.setCellFactory(listView -> createComboBoxCell(converter));
        comboBox.getItems().setAll(items);
        comboBox.setValue(null);
        comboBox.setValue(selected);
    }

    private <T> ListCell<T> createComboBoxCell(StringConverter<T> converter) {
        return new ListCell<>() {
            @Override
            protected void updateItem(T item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else {
                    setText(converter != null ? converter.toString(item) : item.toString());
                }
            }
        };
    }

    private static DeckChoice findMatchingDeckChoice(List<DeckChoice> choices, DeckChoice previous) {
        if (previous == null) {
            return null;
        }
        for (DeckChoice choice : choices) {
            if (previous.isNewDeck() && choice.isNewDeck()) {
                return choice;
            }
            if (!previous.isNewDeck() && !choice.isNewDeck() && Objects.equals(previous.id(), choice.id())) {
                return choice;
            }
        }
        return null;
    }

    private void updatePreviewTableVisibility(boolean hasRows) {
        previewTable.setVisible(hasRows);
        previewTable.setManaged(hasRows);
        if (previewEmptyPlaceholder != null) {
            previewEmptyPlaceholder.setVisible(!hasRows);
            previewEmptyPlaceholder.setManaged(!hasRows);
        }
    }

    private void updatePreviewSummary() {
        if (activePreviewReport == null) {
            return;
        }
        String summary = MessageFormat.format(
                localizationManager.get("importExport.previewSummary"),
                activePreviewReport.totalCount(),
                activePreviewReport.validCount(),
                activePreviewReport.duplicateCount(),
                activePreviewReport.malformedCount()
        );
        previewSummaryLabel.setText(summary);
    }

    @FXML
    public void handleChooseFile() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(localizationManager.get("importExport.chooseFile"));
        chooser.getExtensionFilters().addAll(
                new FileChooser.ExtensionFilter(
                        "Supported Files (*.json, *.csv, *.apkg, *.tsv, *.txt)",
                        "*.json", "*.csv", "*.apkg", "*.tsv", "*.txt"
                ),
                new FileChooser.ExtensionFilter("SenkoJE JSON (*.json)", "*.json"),
                new FileChooser.ExtensionFilter("Vocabulary CSV (*.csv)", "*.csv"),
                new FileChooser.ExtensionFilter("Anki Deck Package (*.apkg)", "*.apkg"),
                new FileChooser.ExtensionFilter("Quizlet Text / TSV (*.tsv, *.txt)", "*.tsv", "*.txt")
        );

        Window window = chooseFileButton.getScene() != null ? chooseFileButton.getScene().getWindow() : null;
        File selected = chooser.showOpenDialog(window);
        if (selected != null) {
            selectSourceFile(selected.toPath());
        }
    }

    /**
     * Gán tệp nguồn được chọn để xem trước và xóa trạng thái xem trước cũ.
     *
     * @param sourcePath đường dẫn tệp nguồn (.json, .csv hoặc .apkg)
     */
    public void selectSourceFile(Path sourcePath) {
        selectedSourcePath = Objects.requireNonNull(sourcePath, "sourcePath must not be null");
        filePathField.setText(selectedSourcePath.toAbsolutePath().toString());
        activePreviewReport = null;
        previewTable.getItems().clear();
        updatePreviewTableVisibility(false);
        confirmImportButton.setDisable(true);
        previewSummaryLabel.setVisible(false);
        previewSummaryLabel.setManaged(false);
    }

    @FXML
    public void handlePreview() {
        if (selectedSourcePath == null) {
            DialogHelper.showError(getWindow(), localizationManager.get("importExport.noFileSelected"),
                    localizationManager, themeManager);
            return;
        }

        String fileName = selectedSourcePath.getFileName().toString().toLowerCase(Locale.ROOT);
        Set<String> existingTerms = extractExistingTermsForTarget();

        importProgressLabel.setText(localizationManager.get("importExport.status.processing"));
        previewButton.setDisable(true);

        backgroundTaskExecutor.runAsync(
                () -> {
                    if (fileName.endsWith(".json")) {
                        return deckJsonImporter.generatePreview(selectedSourcePath, existingTerms);
                    } else if (fileName.endsWith(".csv")) {
                        return vocabularyCsvImporter.generatePreview(selectedSourcePath, existingTerms);
                    } else if (fileName.endsWith(".apkg")) {
                        return ankiApkgImporter.generatePreview(selectedSourcePath, existingTerms);
                    } else if (fileName.endsWith(".tsv") || fileName.endsWith(".txt")) {
                        return quizletTextImporter.generatePreview(selectedSourcePath, existingTerms);
                    } else {
                        throw new IllegalArgumentException(localizationManager.get("importExport.unsupportedFormat"));
                    }
                },
                report -> {
                    previewButton.setDisable(false);
                    importProgressLabel.setText("");
                    activePreviewReport = report;
                    previewTable.setItems(FXCollections.observableArrayList(report.items()));
                    updatePreviewTableVisibility(!report.items().isEmpty());

                    updatePreviewSummary();
                    previewSummaryLabel.setVisible(true);
                    previewSummaryLabel.setManaged(true);

                    confirmImportButton.setDisable(!report.canImport());
                },
                throwable -> {
                    previewButton.setDisable(false);
                    importProgressLabel.setText("");
                    DialogHelper.showError(getWindow(), throwable.getMessage(), localizationManager, themeManager);
                }
        );
    }

    @FXML
    public void handleConfirmImport() {
        if (activePreviewReport == null || !activePreviewReport.canImport()) {
            DialogHelper.showError(getWindow(), localizationManager.get("importExport.noValidCardsToImport"),
                    localizationManager, themeManager);
            return;
        }

        DeckChoice choice = targetDeckComboBox.getSelectionModel().getSelectedItem();
        Long targetDeckId = (choice != null && !choice.isNewDeck()) ? choice.deck().id() : null;
        DuplicateStrategy strategy = duplicateStrategyComboBox.getSelectionModel().getSelectedItem() != null
                ? duplicateStrategyComboBox.getSelectionModel().getSelectedItem().strategy()
                : DuplicateStrategy.SKIP;

        confirmImportButton.setDisable(true);
        importProgressLabel.setText(localizationManager.get("importExport.status.processing"));

        backgroundTaskExecutor.runAsync(
                () -> atomicDeckImporter.executeImport(activePreviewReport, targetDeckId, strategy),
                result -> {
                    confirmImportButton.setDisable(false);
                    importProgressLabel.setText("");
                    refresh();

                    String msg = MessageFormat.format(
                            localizationManager.get("importExport.importSuccessMessage"),
                            result.importedCount(),
                            result.skippedCount(),
                            result.rejectedCount()
                    );
                    DialogHelper.showInfo(getWindow(), localizationManager.get("importExport.importSuccessTitle"),
                            msg, themeManager);
                },
                throwable -> {
                    confirmImportButton.setDisable(false);
                    importProgressLabel.setText("");
                    DialogHelper.showError(getWindow(), throwable.getMessage(), localizationManager, themeManager);
                }
        );
    }

    /**
     * Phân tích văn bản dán nhanh kiểu Quizlet/TSV trên luồng nền và hiển thị bảng xem trước.
     */
    @FXML
    public void handleQuizletPreview() {
        if (quizletInputArea == null) {
            return;
        }
        String rawText = quizletInputArea.getText();
        if (rawText == null || rawText.isBlank()) {
            clearQuizletPreviewDisplay();
            showQuizletStatus(new QuizletStatusMessage("importExport.quizlet.emptyInput", null, true));
            return;
        }

        DelimiterChoice delimiterChoice = quizletDelimiterComboBox.getValue();
        TermDelimiter termDelimiter = delimiterChoice != null ? delimiterChoice.delimiter() : TermDelimiter.TAB;
        String customDelimiter = quizletCustomDelimiterField.getText();
        if (termDelimiter == TermDelimiter.CUSTOM && (customDelimiter == null || customDelimiter.isEmpty())) {
            clearQuizletPreviewDisplay();
            showQuizletStatus(new QuizletStatusMessage("importExport.quizlet.emptyCustomDelimiter", null, true));
            return;
        }

        CardSeparatorChoice separatorChoice = quizletCardSeparatorComboBox.getValue();
        CardSeparator cardSeparator = separatorChoice != null ? separatorChoice.separator() : CardSeparator.NEWLINE;

        DeckChoice targetDeckChoice = quizletTargetDeckComboBox.getValue();
        Long targetDeckId = (targetDeckChoice != null && !targetDeckChoice.isNewDeck() && targetDeckChoice.deck() != null)
                ? targetDeckChoice.deck().id()
                : null;
        TargetLanguage activeLang = activeLearningLanguageProperty.get();
        Deck candidateDeck = targetDeckId == null ? buildQuizletCandidateDeck(activeLang) : null;
        ProficiencyLevel defaultLevel = targetDeckChoice != null && targetDeckChoice.deck() != null
                ? targetDeckChoice.deck().level()
                : (activeLang == TargetLanguage.EN ? ProficiencyLevel.CEFR_A1 : ProficiencyLevel.JLPT_N5);

        ParseOptions options = new ParseOptions(
                termDelimiter,
                customDelimiter,
                cardSeparator,
                CardType.VOCABULARY,
                defaultLevel,
                candidateDeck
        );

        clearQuizletStatus();
        quizletProgressLabel.setText(localizationManager.get("importExport.status.processing"));
        quizletPreviewButton.setDisable(true);
        quizletConfirmImportButton.setDisable(true);

        backgroundTaskExecutor.runAsync(
                () -> {
                    Set<String> existingTerms = loadExistingTermsOffFx(targetDeckId);
                    return quizletTextImporter.generatePreviewFromString(rawText, options, existingTerms);
                },
                report -> {
                    quizletPreviewButton.setDisable(false);
                    quizletProgressLabel.setText("");
                    activeQuizletPreviewReport = report;
                    quizletPreviewTable.setItems(FXCollections.observableArrayList(report.items()));
                    boolean hasRows = !report.items().isEmpty();
                    quizletPreviewTable.setVisible(hasRows);
                    quizletPreviewTable.setManaged(hasRows);

                    updateQuizletPreviewSummary();
                    quizletPreviewSummaryLabel.setVisible(true);
                    quizletPreviewSummaryLabel.setManaged(true);

                    quizletConfirmImportButton.setDisable(!report.canImport());
                    if (!report.canImport()) {
                        showQuizletStatus(new QuizletStatusMessage("importExport.quizlet.noValidCards", null, true));
                    }
                },
                throwable -> {
                    quizletPreviewButton.setDisable(false);
                    quizletProgressLabel.setText("");
                    String errorText = throwable.getMessage() != null
                            ? throwable.getMessage()
                            : localizationManager.get("common.error");
                    showQuizletRawError(errorText);
                }
        );
    }

    /**
     * Thực thi nhập nguyên tử danh sách thẻ đã xem trước từ khung Dán nhanh Quizlet/TSV trên luồng nền.
     */
    @FXML
    public void handleQuizletConfirmImport() {
        if (activeQuizletPreviewReport == null || !activeQuizletPreviewReport.canImport()) {
            showQuizletStatus(new QuizletStatusMessage("importExport.quizlet.noValidCards", null, true));
            return;
        }

        DeckChoice choice = quizletTargetDeckComboBox.getValue();
        Long targetDeckId = (choice != null && !choice.isNewDeck() && choice.deck() != null)
                ? choice.deck().id()
                : null;
        DuplicateStrategyChoice strategyChoice = quizletDuplicateStrategyComboBox.getValue();
        DuplicateStrategy strategy = strategyChoice != null ? strategyChoice.strategy() : DuplicateStrategy.SKIP;
        ImportPreviewReport reportToImport = activeQuizletPreviewReport;

        quizletConfirmImportButton.setDisable(true);
        quizletPreviewButton.setDisable(true);
        quizletProgressLabel.setText(localizationManager.get("importExport.status.processing"));
        clearQuizletStatus();

        backgroundTaskExecutor.runAsync(
                () -> {
                    ImportResult result = atomicDeckImporter.executeImport(reportToImport, targetDeckId, strategy);
                    List<Deck> updatedDecks = deckRepository.findAll();
                    return new QuizletImportOutcome(result, updatedDecks);
                },
                outcome -> {
                    quizletPreviewButton.setDisable(false);
                    quizletProgressLabel.setText("");
                    activeQuizletPreviewReport = null;
                    applyDeckChoices(outcome.updatedDecks());
                    showQuizletStatus(new QuizletStatusMessage(
                            "importExport.quizlet.importSuccess",
                            new Object[] {
                                    outcome.result().importedCount(),
                                    outcome.result().skippedCount(),
                                    outcome.result().rejectedCount()
                            },
                            false
                    ));
                },
                throwable -> {
                    quizletPreviewButton.setDisable(false);
                    quizletConfirmImportButton.setDisable(activeQuizletPreviewReport == null
                            || !activeQuizletPreviewReport.canImport());
                    quizletProgressLabel.setText("");
                    String errorText = throwable.getMessage() != null
                            ? throwable.getMessage()
                            : localizationManager.get("common.error");
                    showQuizletRawError(errorText);
                }
        );
    }

    /**
     * Xóa nội dung văn bản đã dán và đặt lại khung xem trước Dán nhanh Quizlet/TSV.
     */
    @FXML
    public void handleQuizletClear() {
        if (quizletInputArea != null) {
            quizletInputArea.clear();
        }
        clearQuizletPreviewDisplay();
        clearQuizletStatus();
    }

    private Deck buildQuizletCandidateDeck(TargetLanguage activeLang) {
        String customTitle = quizletNewDeckTitleField != null ? quizletNewDeckTitleField.getText() : null;
        String effectiveTitle = (customTitle != null && !customTitle.isBlank())
                ? customTitle.trim()
                : localizationManager.get("importExport.quizlet.defaultDeckTitle", activeLang.name());
        DefinitionLanguage defLang = "en".equalsIgnoreCase(localizationManager.getCurrentLanguage())
                ? DefinitionLanguage.EN
                : DefinitionLanguage.VI;
        ProficiencyLevel defaultLevel = activeLang == TargetLanguage.EN
                ? ProficiencyLevel.CEFR_A1
                : ProficiencyLevel.JLPT_N5;
        Instant now = Instant.now();
        return new Deck(null, effectiveTitle, activeLang, defLang, defaultLevel, null, now, now);
    }

    private Set<String> loadExistingTermsOffFx(Long deckId) {
        if (deckId == null) {
            return Set.of();
        }
        List<Card> cards = cardRepository.findByDeckId(deckId);
        Set<String> terms = new HashSet<>();
        for (Card card : cards) {
            if (card.term() != null) {
                terms.add(card.term().trim().toLowerCase(Locale.ROOT));
            }
        }
        return terms;
    }

    private void invalidateQuizletPreview() {
        activeQuizletPreviewReport = null;
        if (quizletConfirmImportButton != null) {
            quizletConfirmImportButton.setDisable(true);
        }
    }

    private void clearQuizletPreviewDisplay() {
        activeQuizletPreviewReport = null;
        if (quizletConfirmImportButton != null) {
            quizletConfirmImportButton.setDisable(true);
        }
        if (quizletPreviewTable != null) {
            quizletPreviewTable.getItems().clear();
            quizletPreviewTable.setVisible(false);
            quizletPreviewTable.setManaged(false);
        }
        if (quizletPreviewSummaryLabel != null) {
            quizletPreviewSummaryLabel.setVisible(false);
            quizletPreviewSummaryLabel.setManaged(false);
        }
    }

    private void updateQuizletPreviewSummary() {
        if (activeQuizletPreviewReport == null || quizletPreviewSummaryLabel == null) {
            return;
        }
        String summary = MessageFormat.format(
                localizationManager.get("importExport.previewSummary"),
                activeQuizletPreviewReport.totalCount(),
                activeQuizletPreviewReport.validCount(),
                activeQuizletPreviewReport.duplicateCount(),
                activeQuizletPreviewReport.malformedCount()
        );
        quizletPreviewSummaryLabel.setText(summary);
    }

    private void showQuizletStatus(QuizletStatusMessage status) {
        activeQuizletStatus = status;
        renderQuizletStatus(status);
    }

    private void showQuizletRawError(String message) {
        activeQuizletStatus = null;
        if (quizletStatusLabel == null) {
            return;
        }
        quizletStatusLabel.getStyleClass().removeAll("quizlet-status-success", "quizlet-status-error");
        quizletStatusLabel.getStyleClass().add("quizlet-status-error");
        quizletStatusLabel.setText(message);
        quizletStatusLabel.setVisible(true);
        quizletStatusLabel.setManaged(true);
    }

    private void renderQuizletStatus(QuizletStatusMessage status) {
        if (quizletStatusLabel == null || status == null) {
            return;
        }
        quizletStatusLabel.getStyleClass().removeAll("quizlet-status-success", "quizlet-status-error");
        quizletStatusLabel.getStyleClass().add(status.isError() ? "quizlet-status-error" : "quizlet-status-success");
        String text = (status.args() == null || status.args().length == 0)
                ? localizationManager.get(status.messageKey())
                : localizationManager.get(status.messageKey(), status.args());
        quizletStatusLabel.setText(text);
        quizletStatusLabel.setVisible(true);
        quizletStatusLabel.setManaged(true);
    }

    private void clearQuizletStatus() {
        activeQuizletStatus = null;
        if (quizletStatusLabel == null) {
            return;
        }
        quizletStatusLabel.setText("");
        quizletStatusLabel.setVisible(false);
        quizletStatusLabel.setManaged(false);
    }

    @FXML
    public void handleExport() {
        DeckChoice selectedChoice = exportDeckComboBox.getSelectionModel().getSelectedItem();
        if (selectedChoice == null || selectedChoice.deck() == null) {
            DialogHelper.showError(getWindow(), localizationManager.get("importExport.noDeckSelected"),
                    localizationManager, themeManager);
            return;
        }

        Deck deck = selectedChoice.deck();
        ExportFormatChoice formatChoice = exportFormatComboBox.getSelectionModel().getSelectedItem();
        ExportFormat format = formatChoice != null ? formatChoice.format() : ExportFormat.JSON;

        FileChooser chooser = new FileChooser();
        chooser.setTitle(localizationManager.get("importExport.exportButton"));
        if (format == ExportFormat.JSON) {
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("SenkoJE JSON (*.json)", "*.json"));
            chooser.setInitialFileName(sanitizeFileName(deck.title()) + ".json");
        } else {
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Vocabulary CSV (*.csv)", "*.csv"));
            chooser.setInitialFileName(sanitizeFileName(deck.title()) + ".csv");
        }

        File targetFile = chooser.showSaveDialog(getWindow());
        if (targetFile == null) {
            return;
        }

        Path targetPath = targetFile.toPath();
        exportProgressLabel.setText(localizationManager.get("importExport.status.processing"));
        exportButton.setDisable(true);

        backgroundTaskExecutor.runAsync(
                () -> {
                    List<Card> cards = cardRepository.findByDeckId(deck.id());
                    List<ExportCardBundle> bundles = new ArrayList<>(cards.size());
                    for (Card card : cards) {
                        List<CardMeaning> meanings = cardRepository.findMeaningsByCardId(card.id());
                        List<CardExample> examples = cardRepository.findExamplesByCardId(card.id());
                        bundles.add(new ExportCardBundle(card, meanings, examples));
                    }

                    if (format == ExportFormat.JSON) {
                        DeckSettings settings = deckRepository.findSettingsByDeckId(deck.id()).orElse(null);
                        deckJsonExporter.exportDeck(deck, settings, bundles, targetPath);
                    } else {
                        vocabularyCsvExporter.exportCards(bundles, targetPath);
                    }
                    return targetPath;
                },
                path -> {
                    exportButton.setDisable(false);
                    exportProgressLabel.setText("");
                    String msg = MessageFormat.format(
                            localizationManager.get("importExport.exportSuccessMessage"),
                            path.toAbsolutePath().toString()
                    );
                    DialogHelper.showInfo(getWindow(), localizationManager.get("importExport.exportSuccessTitle"),
                            msg, themeManager);
                },
                throwable -> {
                    exportButton.setDisable(false);
                    exportProgressLabel.setText("");
                    DialogHelper.showError(getWindow(), throwable.getMessage(), localizationManager, themeManager);
                }
        );
    }

    /**
     * Mở hộp thoại chọn tệp và xuất bảng ôn tập in ấn (HTML hoặc Markdown) cho bộ thẻ đang chọn.
     */
    @FXML
    public void handleExportStudySheet() {
        DeckChoice selectedChoice = exportDeckComboBox.getSelectionModel().getSelectedItem();
        if (selectedChoice == null || selectedChoice.deck() == null) {
            showStudySheetStatus(new StudySheetStatusMessage("importExport.noDeckSelected", null, true));
            return;
        }

        Deck deck = selectedChoice.deck();
        StudySheetExporter.Layout layout = studySheetLayoutComboBox != null && studySheetLayoutComboBox.getValue() != null
                ? studySheetLayoutComboBox.getValue().layout()
                : StudySheetExporter.Layout.GLOSSARY;
        StudySheetExporter.Format format = studySheetFormatComboBox != null && studySheetFormatComboBox.getValue() != null
                ? studySheetFormatComboBox.getValue().format()
                : StudySheetExporter.Format.HTML;
        StudySheetExporter.Scope scope = studySheetScopeComboBox != null && studySheetScopeComboBox.getValue() != null
                ? studySheetScopeComboBox.getValue().scope()
                : StudySheetExporter.Scope.ALL_ACTIVE;

        StudySheetExporter.Options options = StudySheetExporter.Options.of(
                format,
                layout,
                scope,
                localizationManager.getLocale()
        );

        FileChooser chooser = new FileChooser();
        chooser.setTitle(localizationManager.get("studySheet.fileChooser.title"));
        if (format == StudySheetExporter.Format.HTML) {
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(
                    localizationManager.get("studySheet.fileChooser.htmlFilter"), "*.html"));
        } else {
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(
                    localizationManager.get("studySheet.fileChooser.markdownFilter"), "*.md"));
        }
        String layoutSuffix = layout == StudySheetExporter.Layout.PRACTICE_TEST ? "test" : "study_sheet";
        chooser.setInitialFileName(sanitizeFileName(deck.title()) + "_" + layoutSuffix + "." + format.fileExtension());

        File targetFile = chooser.showSaveDialog(getWindow());
        if (targetFile == null) {
            return;
        }
        exportStudySheetToPath(deck, options, targetFile.toPath(), null);
    }

    /**
     * Thực thi nạp hàng loạt dữ liệu thẻ từ SQLite và xuất bảng ôn tập ra tệp cục bộ ngoài luồng JavaFX.
     *
     * @param deck bộ thẻ cần xuất
     * @param options tùy chọn định dạng, bố cục và phạm vi thẻ
     * @param targetPath đường dẫn tệp đích
     * @param onCompleted hàm gọi lại tùy chọn trên luồng JavaFX sau khi xuất xong (có thể null)
     */
    public void exportStudySheetToPath(
            Deck deck,
            StudySheetExporter.Options options,
            Path targetPath,
            Runnable onCompleted
    ) {
        Objects.requireNonNull(deck, "deck must not be null");
        Objects.requireNonNull(options, "options must not be null");
        Objects.requireNonNull(targetPath, "targetPath must not be null");

        clearStudySheetStatus();
        String noActiveCardsMessage = localizationManager.get("studySheet.error.noActiveCards");
        String emptyScopeMessage = localizationManager.get("studySheet.error.emptyScope");
        if (studySheetProgressLabel != null) {
            studySheetProgressLabel.setText(localizationManager.get("studySheet.status.exporting"));
        }
        if (exportStudySheetButton != null) {
            exportStudySheetButton.setDisable(true);
        }

        backgroundTaskExecutor.runAsync(
                () -> {
                    // Nạp hàng loạt bằng đúng 3 truy vấn SQLite ngoài luồng giao diện (không N+1)
                    List<Card> cards = cardRepository.findByDeckId(deck.id());
                    Map<Long, List<CardMeaning>> meaningsByCard = cardRepository.findMeaningsByDeckId(deck.id());
                    Map<Long, List<CardExample>> examplesByCard = cardRepository.findExamplesByDeckId(deck.id());

                    List<ExportCardBundle> bundles = new ArrayList<>(cards.size());
                    for (Card card : cards) {
                        List<CardMeaning> meanings = meaningsByCard.getOrDefault(card.id(), List.of());
                        List<CardExample> examples = examplesByCard.getOrDefault(card.id(), List.of());
                        bundles.add(new ExportCardBundle(card, meanings, examples));
                    }

                    var activeCards = StudySheetExporter.filterByScope(
                            StudySheetExporter.toPracticeCards(deck, bundles),
                            StudySheetExporter.Scope.ALL_ACTIVE
                    );
                    var scopedCards = StudySheetExporter.filterByScope(activeCards, options.scope());
                    if (scopedCards.isEmpty()) {
                        throw new IllegalStateException(activeCards.isEmpty() ? noActiveCardsMessage : emptyScopeMessage);
                    }
                    return studySheetExporter.exportPracticeCards(deck, activeCards, options, targetPath);
                },
                summary -> {
                    if (exportStudySheetButton != null) {
                        exportStudySheetButton.setDisable(false);
                    }
                    if (studySheetProgressLabel != null) {
                        studySheetProgressLabel.setText("");
                    }
                    String fileName = summary.outputPath().getFileName() != null
                            ? summary.outputPath().getFileName().toString()
                            : summary.outputPath().toString();
                    showStudySheetStatus(new StudySheetStatusMessage(
                            "studySheet.status.exportSuccess",
                            new Object[] { summary.exportedCardCount(), fileName },
                            false
                    ));
                    if (onCompleted != null) {
                        onCompleted.run();
                    }
                },
                throwable -> {
                    if (exportStudySheetButton != null) {
                        exportStudySheetButton.setDisable(false);
                    }
                    if (studySheetProgressLabel != null) {
                        studySheetProgressLabel.setText("");
                    }
                    String errorText = throwable != null && throwable.getMessage() != null
                            ? throwable.getMessage()
                            : localizationManager.get("common.error");
                    showStudySheetRawError(errorText);
                }
        );
    }

    private void showStudySheetStatus(StudySheetStatusMessage status) {
        activeStudySheetStatus = status;
        renderStudySheetStatus(status);
    }

    private void showStudySheetRawError(String message) {
        activeStudySheetStatus = null;
        if (studySheetStatusLabel == null) {
            return;
        }
        studySheetStatusLabel.getStyleClass().removeAll("study-sheet-status-success", "study-sheet-status-error");
        studySheetStatusLabel.getStyleClass().add("study-sheet-status-error");
        studySheetStatusLabel.setText(message);
        studySheetStatusLabel.setVisible(true);
        studySheetStatusLabel.setManaged(true);
    }

    private void renderStudySheetStatus(StudySheetStatusMessage status) {
        if (studySheetStatusLabel == null || status == null) {
            return;
        }
        studySheetStatusLabel.getStyleClass().removeAll("study-sheet-status-success", "study-sheet-status-error");
        studySheetStatusLabel.getStyleClass().add(
                status.isError() ? "study-sheet-status-error" : "study-sheet-status-success");
        String text = (status.args() == null || status.args().length == 0)
                ? localizationManager.get(status.messageKey())
                : localizationManager.get(status.messageKey(), status.args());
        studySheetStatusLabel.setText(text);
        studySheetStatusLabel.setVisible(true);
        studySheetStatusLabel.setManaged(true);
    }

    private void clearStudySheetStatus() {
        activeStudySheetStatus = null;
        if (studySheetStatusLabel == null) {
            return;
        }
        studySheetStatusLabel.setText("");
        studySheetStatusLabel.setVisible(false);
        studySheetStatusLabel.setManaged(false);
    }

    @FXML
    public void handleCreateBackup() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(localizationManager.get("importExport.createBackupButton"));
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("SQLite Database (*.db)", "*.db"));
        chooser.setInitialFileName("senkoje_backup_" + Instant.now().toEpochMilli() + ".db");

        File targetFile = chooser.showSaveDialog(getWindow());
        if (targetFile == null) {
            return;
        }

        Path targetPath = targetFile.toPath();
        backupProgressLabel.setText(localizationManager.get("importExport.status.processing"));
        createBackupButton.setDisable(true);

        backgroundTaskExecutor.runAsync(
                () -> sqliteBackupService.createBackup(targetPath),
                metadata -> {
                    createBackupButton.setDisable(false);
                    backupProgressLabel.setText("");
                    String msg = MessageFormat.format(
                            localizationManager.get("importExport.backupSuccessMessage"),
                            metadata.backupPath().toAbsolutePath().toString(),
                            metadata.fileSizeBytes(),
                            metadata.deckCount(),
                            metadata.cardCount()
                    );
                    DialogHelper.showInfo(getWindow(), localizationManager.get("importExport.backupSuccessTitle"),
                            msg, themeManager);
                },
                throwable -> {
                    createBackupButton.setDisable(false);
                    backupProgressLabel.setText("");
                    DialogHelper.showError(getWindow(), throwable.getMessage(), localizationManager, themeManager);
                }
        );
    }

    /**
     * Đăng ký hàm gọi lại chạy ngay sau khi phục hồi bản sao lưu SQLite thành công
     * (ví dụ để xóa bộ đệm bộ lập lịch FSRS-6 theo ngôn ngữ).
     *
     * @param onDatabaseRestored hàm gọi lại sau khi phục hồi cơ sở dữ liệu
     */
    public void setOnDatabaseRestored(Runnable onDatabaseRestored) {
        this.onDatabaseRestored = onDatabaseRestored;
    }

    @FXML
    public void handleRestoreBackup() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(localizationManager.get("importExport.restoreBackupButton"));
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("SQLite Database (*.db, *.sqlite)", "*.db", "*.sqlite"));

        File sourceFile = chooser.showOpenDialog(getWindow());
        if (sourceFile == null) {
            return;
        }

        boolean confirmed = DialogHelper.showConfirmation(
                getWindow(),
                localizationManager.get("importExport.restoreConfirmTitle"),
                localizationManager.get("importExport.restoreConfirmMessage"),
                localizationManager,
                themeManager
        );
        if (!confirmed) {
            return;
        }

        Path sourcePath = sourceFile.toPath();
        backupProgressLabel.setText(localizationManager.get("importExport.status.processing"));
        restoreBackupButton.setDisable(true);

        backgroundTaskExecutor.runAsync(
                () -> sqliteBackupService.restoreBackup(sourcePath),
                result -> {
                    restoreBackupButton.setDisable(false);
                    backupProgressLabel.setText("");
                    if (onDatabaseRestored != null) {
                        onDatabaseRestored.run();
                    }
                    refresh();

                    String msg = MessageFormat.format(
                            localizationManager.get("importExport.restoreSuccessMessage"),
                            result.restoredFromPath().toAbsolutePath().toString(),
                            result.safetyBackupPath().toAbsolutePath().toString(),
                            result.deckCount(),
                            result.cardCount()
                    );
                    DialogHelper.showInfo(getWindow(), localizationManager.get("importExport.restoreSuccessTitle"),
                            msg, themeManager);
                },
                throwable -> {
                    restoreBackupButton.setDisable(false);
                    backupProgressLabel.setText("");
                    DialogHelper.showError(getWindow(), throwable.getMessage(), localizationManager, themeManager);
                }
        );
    }

    private Set<String> extractExistingTermsForTarget() {
        DeckChoice choice = targetDeckComboBox.getSelectionModel().getSelectedItem();
        if (choice == null || choice.isNewDeck() || choice.deck() == null) {
            return Set.of();
        }
        List<Card> cards = cardRepository.findByDeckId(choice.deck().id());
        Set<String> terms = new HashSet<>();
        for (Card card : cards) {
            if (card.term() != null) {
                terms.add(card.term().trim().toLowerCase(Locale.ROOT));
            }
        }
        return terms;
    }

    private Window getWindow() {
        return chooseFileButton.getScene() != null ? chooseFileButton.getScene().getWindow() : null;
    }

    private static String sanitizeFileName(String name) {
        if (name == null || name.isBlank()) {
            return "deck";
        }
        return name.replaceAll("[^a-zA-Z0-9._-]", "_");
    }

    public record DeckChoice(Long id, String displayText, Deck deck, boolean isNewDeck) {
        public static DeckChoice newDeckOption() {
            return new DeckChoice(null, "", null, true);
        }

        public static DeckChoice existingDeck(Deck deck) {
            return new DeckChoice(deck.id(), deck.title() + " (" + deck.targetLanguage() + " / " + deck.level().code() + ")", deck, false);
        }
    }

    public record DuplicateStrategyChoice(DuplicateStrategy strategy, String labelKey) {
    }

    public record DelimiterChoice(TermDelimiter delimiter, String labelKey) {
    }

    public record CardSeparatorChoice(CardSeparator separator, String labelKey) {
    }

    private record QuizletImportOutcome(ImportResult result, List<Deck> updatedDecks) {
    }

    private record QuizletStatusMessage(String messageKey, Object[] args, boolean isError) {
    }

    public enum ExportFormat {
        JSON,
        CSV
    }

    public record ExportFormatChoice(ExportFormat format, String labelKey) {
    }

    public record StudySheetLayoutChoice(StudySheetExporter.Layout layout, String labelKey) {
    }

    public record StudySheetFormatChoice(StudySheetExporter.Format format, String labelKey) {
    }

    public record StudySheetScopeChoice(StudySheetExporter.Scope scope, String labelKey) {
    }

    private record StudySheetStatusMessage(String messageKey, Object[] args, boolean isError) {
    }
}
