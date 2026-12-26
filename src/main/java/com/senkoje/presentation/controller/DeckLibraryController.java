package com.senkoje.presentation.controller;

import com.senkoje.application.service.AppSettingsService;
import com.senkoje.application.service.CardService;
import com.senkoje.application.service.DeckService;
import com.senkoje.application.service.FolderService;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.DeckSettings;
import com.senkoje.domain.model.Folder;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.repository.ReviewStateRepository;
import com.senkoje.presentation.i18n.LocalizationManager;
import com.senkoje.presentation.navigation.RefreshableView;
import com.senkoje.presentation.theme.MotionHelper;
import com.senkoje.presentation.theme.SakuraHoverEffectHelper;
import com.senkoje.presentation.theme.ThemeManager;
import com.senkoje.presentation.theme.VectorIconHelper;
import com.senkoje.presentation.theme.VectorIconHelper.Icon;
import com.senkoje.presentation.util.BackgroundTaskExecutor;
import com.senkoje.presentation.util.DialogHelper;
import com.senkoje.presentation.view.MultiRowCardEditorDialog;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import javafx.util.StringConverter;

/**
 * Bộ điều khiển màn hình Thư viện bộ thẻ hỗ trợ tìm kiếm, lọc theo ngôn ngữ đích và trình độ,
 * cùng các thao tác tạo mới, đổi tên, chỉnh sửa, nhân bản, cài đặt FSRS-6 và xóa bộ thẻ.
 */
public class DeckLibraryController implements RefreshableView {

    private static final String FILTER_ALL = "ALL";
    private static final String FILTER_CUSTOM = "CUSTOM";

    private enum FolderFilterMode {
        ALL,
        UNCATEGORIZED,
        FOLDER
    }

    private final DeckService deckService;
    private final CardService cardService;
    private final ReviewStateRepository reviewStateRepository;
    private final LocalizationManager localizationManager;
    private final ThemeManager themeManager;
    private final BackgroundTaskExecutor backgroundTaskExecutor;
    private final Clock clock;
    private final LongConsumer onStudyDeck;
    private Consumer<Long> openDeckDetailHandler;
    private AppSettingsService appSettingsService;
    private FolderService folderService;

    private List<DeckRowItem> latestRows = List.of();
    private List<FolderService.FolderSummary> latestFolderSummaries = List.of();
    private int latestAllDecksCount = 0;
    private int latestUncategorizedCount = 0;
    private FolderFilterMode activeFolderFilterMode = FolderFilterMode.ALL;
    private Long selectedFolderId = null;
    private final AtomicLong refreshSequence = new AtomicLong(0L);
    private boolean updatingFilterDisplays = false;

    @FXML
    private Label titleLabel;
    @FXML
    private Label subtitleLabel;
    @FXML
    private Button newDeckButton;

    @FXML
    private TextField searchField;
    @FXML
    private Label languageFilterLabel;
    @FXML
    private ComboBox<String> languageFilterBox;
    @FXML
    private Label levelFilterLabel;
    @FXML
    private ComboBox<String> levelFilterBox;

    @FXML
    private FlowPane folderFilterBar;
    @FXML
    private ToggleButton folderFilterAllButton;
    @FXML
    private ToggleButton folderFilterUncategorizedButton;
    @FXML
    private Button newFolderButton;

    @FXML
    private VBox emptyStateBox;
    @FXML
    private Label emptyTitleLabel;
    @FXML
    private Label emptyDescriptionLabel;
    @FXML
    private Button emptyCreateButton;

    @FXML
    private ScrollPane deckScrollPane;
    @FXML
    private VBox deckListContainer;

    /**
     * Khởi tạo bộ điều khiển Thư viện bộ thẻ với các dịch vụ ứng dụng và bộ thực thi nền.
     *
     * @param deckService dịch vụ quản lý bộ thẻ
     * @param cardService dịch vụ thẻ dùng để đếm thẻ trong từng bộ
     * @param reviewStateRepository kho lưu trữ trạng thái ôn tập để đếm thẻ đến hạn và thẻ mới
     * @param localizationManager trình quản lý đa ngôn ngữ
     * @param themeManager trình quản lý chủ đề
     * @param backgroundTaskExecutor bộ thực thi tác vụ nền
     * @param clock nguồn thời gian ứng dụng
     */
    public DeckLibraryController(
            DeckService deckService,
            CardService cardService,
            ReviewStateRepository reviewStateRepository,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            Clock clock
    ) {
        this(
                deckService,
                cardService,
                reviewStateRepository,
                localizationManager,
                themeManager,
                backgroundTaskExecutor,
                clock,
                null
        );
    }

    /**
     * Khởi tạo bộ điều khiển Thư viện bộ thẻ kèm hành động mở nhanh Chế độ ôn tập cho từng bộ thẻ.
     *
     * @param deckService dịch vụ quản lý bộ thẻ
     * @param cardService dịch vụ thẻ dùng để đếm thẻ trong từng bộ
     * @param reviewStateRepository kho lưu trữ trạng thái ôn tập để đếm thẻ đến hạn và thẻ mới
     * @param localizationManager trình quản lý đa ngôn ngữ
     * @param themeManager trình quản lý chủ đề
     * @param backgroundTaskExecutor bộ thực thi tác vụ nền
     * @param clock nguồn thời gian ứng dụng
     * @param onStudyDeck hàm gọi lại khi người dùng nhấn nút Ôn tập trên một bộ thẻ (có thể null)
     */
    public DeckLibraryController(
            DeckService deckService,
            CardService cardService,
            ReviewStateRepository reviewStateRepository,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            Clock clock,
            LongConsumer onStudyDeck
    ) {
        this.deckService = Objects.requireNonNull(deckService, "deckService must not be null");
        this.cardService = Objects.requireNonNull(cardService, "cardService must not be null");
        this.reviewStateRepository = Objects.requireNonNull(
                reviewStateRepository, "reviewStateRepository must not be null");
        this.localizationManager = Objects.requireNonNull(
                localizationManager, "localizationManager must not be null");
        this.themeManager = Objects.requireNonNull(themeManager, "themeManager must not be null");
        this.backgroundTaskExecutor = Objects.requireNonNull(
                backgroundTaskExecutor, "backgroundTaskExecutor must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.onStudyDeck = onStudyDeck;
    }

    @FXML
    private void initialize() {
        newDeckButton.setGraphic(VectorIconHelper.createIcon(Icon.PLUS, 15.0, "vector-icon-white"));
        emptyCreateButton.setGraphic(VectorIconHelper.createIcon(Icon.PLUS, 15.0, "vector-icon-white"));
        MotionHelper.installTactileFeedback(newDeckButton);
        MotionHelper.installTactileFeedback(emptyCreateButton);
        configureFolderFilterBar();
        bindLocalizedLabels();
        configureFilters();
        localizationManager.localeProperty().addListener((obs, oldVal, newVal) -> {
            refreshFilterComboBoxDisplays();
            renderFolderFilterBar();
            renderDecks(latestRows);
        });
    }

    /**
     * Gắn dịch vụ cài đặt để khóa Thư viện bộ thẻ theo Ngôn ngữ đang học hiện hành (JA hoặc EN).
     *
     * @param appSettingsService dịch vụ cài đặt ứng dụng (có thể null)
     */
    public void setAppSettingsService(AppSettingsService appSettingsService) {
        this.appSettingsService = appSettingsService;
        applyActiveLearningLanguageControl();
    }

    /**
     * Gắn dịch vụ thư mục để kích hoạt thanh lọc thư mục và thao tác Quản lý thư mục nhiều-nhiều (N-N).
     *
     * @param folderService dịch vụ thư mục bộ thẻ (có thể null)
     */
    public void setFolderService(FolderService folderService) {
        this.folderService = folderService;
        updateFolderFilterBarVisibility();
        renderFolderFilterBar();
    }

    /**
     * Gắn hàm xử lý khi người dùng nhấp vào thân thẻ bộ thẻ để mở màn hình Chi tiết bộ thẻ (Deck Detail Hub).
     *
     * @param handler hàm nhận mã bộ thẻ cần mở chi tiết (có thể null)
     */
    public void setOpenDeckDetailHandler(Consumer<Long> handler) {
        this.openDeckDetailHandler = handler;
    }

    /**
     * Trả về danh sách mã bộ thẻ hiện đang hiển thị trên lưới bộ thẻ (hữu ích cho kiểm thử tích hợp).
     *
     * @return danh sách mã bộ thẻ đang hiển thị
     */
    public List<Long> getVisibleDeckIds() {
        return latestRows.stream().map(row -> row.deck().id()).toList();
    }

    /**
     * Trả về danh sách bản tóm tắt thư mục đang hiển thị trên thanh lọc thư mục.
     *
     * @return danh sách tóm tắt thư mục kèm số bộ thẻ
     */
    public List<FolderService.FolderSummary> getVisibleFolderSummaries() {
        return latestFolderSummaries;
    }

    /**
     * Trả về mã thư mục đang được chọn để lọc (null nếu đang ở Tất cả bộ thẻ hoặc Chưa phân loại).
     *
     * @return mã thư mục đang chọn hoặc null
     */
    public Long getSelectedFolderId() {
        return selectedFolderId;
    }

    /**
     * Trả về tên chế độ lọc thư mục hiện hành (ALL, UNCATEGORIZED hoặc FOLDER).
     *
     * @return tên chế độ lọc thư mục
     */
    public String getActiveFolderFilterModeName() {
        return activeFolderFilterMode.name();
    }

    private void applyActiveLearningLanguageControl() {
        if (appSettingsService == null || languageFilterBox == null) {
            return;
        }
        TargetLanguage activeLang = appSettingsService.getLearningLanguage();
        languageFilterBox.setVisible(false);
        languageFilterBox.setManaged(false);
        if (languageFilterLabel != null) {
            languageFilterLabel.setVisible(false);
            languageFilterLabel.setManaged(false);
        }
        updatingFilterDisplays = true;
        try {
            languageFilterBox.setValue(activeLang.name());
        } finally {
            updatingFilterDisplays = false;
        }
    }

    @FXML
    private void handleCreateDeck() {
        TargetLanguage defaultLang = appSettingsService == null
                ? TargetLanguage.JA
                : appSettingsService.getLearningLanguage();
        DeckEditorDialog.showAndWait(getWindow(), null, defaultLang, localizationManager, themeManager)
                .ifPresent(form -> backgroundTaskExecutor.runAsync(
                        () -> deckService.createDeck(
                                form.title(),
                                form.targetLanguage(),
                                form.definitionLanguage(),
                                form.level(),
                                form.description()
                        ),
                        created -> {
                            // Nếu đang lọc một thư mục cụ thể thì quay về Tất cả bộ thẻ để bộ thẻ mới hiện ngay
                            if (activeFolderFilterMode == FolderFilterMode.FOLDER) {
                                activeFolderFilterMode = FolderFilterMode.ALL;
                                selectedFolderId = null;
                            }
                            refresh();
                        },
                        error -> showError(error)
                ));
    }

    @FXML
    private void handleSelectAllFolders() {
        activeFolderFilterMode = FolderFilterMode.ALL;
        selectedFolderId = null;
        renderFolderFilterBar();
        refresh();
    }

    @FXML
    private void handleSelectUncategorizedFolders() {
        activeFolderFilterMode = FolderFilterMode.UNCATEGORIZED;
        selectedFolderId = null;
        renderFolderFilterBar();
        refresh();
    }

    @FXML
    private void handleCreateFolder() {
        if (folderService == null) {
            return;
        }
        TargetLanguage defaultLanguage = resolveEffectiveTargetLanguage();
        if (defaultLanguage == null) {
            defaultLanguage = TargetLanguage.JA;
        }
        FolderEditorDialog.showAndWait(getWindow(), null, defaultLanguage, localizationManager, themeManager)
                .ifPresent(form -> backgroundTaskExecutor.runAsync(
                        () -> folderService.createFolder(form.name(), form.description(), form.targetLanguage()),
                        created -> refresh(),
                        this::showError
                ));
    }

    @Override
    public void refresh() {
        applyActiveLearningLanguageControl();
        updateFolderFilterBarVisibility();
        String query = searchField.getText();
        TargetLanguage targetLanguage = resolveEffectiveTargetLanguage();
        String levelFilter = levelFilterBox.getValue();

        boolean filterCustomOnly = FILTER_CUSTOM.equals(levelFilter);
        ProficiencyLevel exactLevel = (levelFilter == null || FILTER_ALL.equals(levelFilter) || filterCustomOnly)
                ? null
                : ProficiencyLevel.of(levelFilter);

        FolderFilterMode requestedMode = activeFolderFilterMode;
        Long requestedFolderId = selectedFolderId;
        long requestId = refreshSequence.incrementAndGet();

        backgroundTaskExecutor.runAsync(() -> {
            List<FolderService.FolderSummary> summaries = List.of();
            int allDecksCount = 0;
            int uncategorizedCount = 0;
            FolderFilterMode effectiveMode = requestedMode;
            Long effectiveFolderId = requestedFolderId;
            Set<Long> allowedDeckIds = null;

            if (folderService != null) {
                summaries = folderService.listVisibleFolderSummaries(targetLanguage);
                allDecksCount = deckService.searchDecks(null, targetLanguage, null).size();
                uncategorizedCount = folderService.countUncategorizedDecks(targetLanguage);

                if (effectiveMode == FolderFilterMode.FOLDER) {
                    boolean stillVisible = requestedFolderId != null && summaries.stream()
                            .anyMatch(summary -> Objects.equals(summary.folder().id(), requestedFolderId));
                    if (!stillVisible) {
                        effectiveMode = FolderFilterMode.ALL;
                        effectiveFolderId = null;
                    } else {
                        List<Deck> folderDecks = folderService.listDecksInFolder(requestedFolderId, targetLanguage);
                        Set<Long> deckIds = new LinkedHashSet<>(folderDecks.size());
                        for (Deck folderDeck : folderDecks) {
                            deckIds.add(folderDeck.id());
                        }
                        allowedDeckIds = deckIds;
                    }
                } else if (effectiveMode == FolderFilterMode.UNCATEGORIZED) {
                    allowedDeckIds = new LinkedHashSet<>(folderService.findUncategorizedDeckIds(targetLanguage));
                }
            } else {
                effectiveMode = FolderFilterMode.ALL;
                effectiveFolderId = null;
            }

            List<Deck> decks = deckService.searchDecks(query, targetLanguage, exactLevel);
            Instant now = clock.instant();
            List<DeckRowItem> rows = new ArrayList<>();
            for (Deck deck : decks) {
                if (filterCustomOnly && !deck.level().isCustom()) {
                    continue;
                }
                if (allowedDeckIds != null && !allowedDeckIds.contains(deck.id())) {
                    continue;
                }
                int totalCards = cardService.listCardsByDeck(deck.id()).size();
                int dueCards = reviewStateRepository.findDueByDeckId(deck.id(), now).size();
                int newCards = reviewStateRepository.findNewByDeckId(deck.id(), Integer.MAX_VALUE).size();
                rows.add(new DeckRowItem(deck, totalCards, dueCards, newCards));
            }
            return new LibraryRefreshResult(
                    List.copyOf(rows),
                    summaries,
                    allDecksCount,
                    uncategorizedCount,
                    effectiveMode,
                    effectiveFolderId
            );
        }, result -> {
            if (requestId != refreshSequence.get()) {
                return;
            }
            activeFolderFilterMode = result.effectiveMode();
            selectedFolderId = result.effectiveFolderId();
            latestFolderSummaries = result.folderSummaries();
            latestAllDecksCount = result.allDecksCount();
            latestUncategorizedCount = result.uncategorizedCount();
            latestRows = result.rows();
            renderFolderFilterBar();
            renderDecks(result.rows());
        }, this::showError);
    }

    private void bindLocalizedLabels() {
        localizationManager.bind(titleLabel, "decks.title");
        localizationManager.bind(subtitleLabel, "decks.subtitle");
        localizationManager.bind(newDeckButton, "decks.action.new");

        localizationManager.bindPrompt(searchField, "decks.search.prompt");
        localizationManager.bind(languageFilterLabel, "decks.filter.language");
        localizationManager.bind(levelFilterLabel, "decks.filter.level");

        localizationManager.bind(emptyTitleLabel, "decks.empty.title");
        localizationManager.bind(emptyCreateButton, "decks.action.new");
        updateEmptyStateDescription();
    }

    private void configureFolderFilterBar() {
        if (folderFilterAllButton != null) {
            MotionHelper.installTactileFeedback(folderFilterAllButton);
        }
        if (folderFilterUncategorizedButton != null) {
            MotionHelper.installTactileFeedback(folderFilterUncategorizedButton);
        }
        if (newFolderButton != null) {
            newFolderButton.setGraphic(VectorIconHelper.createIcon(Icon.PLUS, 13.0));
            MotionHelper.installTactileFeedback(newFolderButton);
        }
        updateFolderFilterBarVisibility();
        renderFolderFilterBar();
    }

    private void updateFolderFilterBarVisibility() {
        if (folderFilterBar == null) {
            return;
        }
        boolean enabled = folderService != null;
        folderFilterBar.setVisible(enabled);
        folderFilterBar.setManaged(enabled);
    }

    private void renderFolderFilterBar() {
        if (folderFilterBar == null || folderService == null) {
            return;
        }
        List<Node> barChildren = new ArrayList<>();
        if (folderFilterAllButton != null) {
            folderFilterAllButton.setText(localizationManager.get("folders.filter.all", latestAllDecksCount));
            folderFilterAllButton.setSelected(activeFolderFilterMode == FolderFilterMode.ALL);
            barChildren.add(folderFilterAllButton);
        }
        if (folderFilterUncategorizedButton != null) {
            folderFilterUncategorizedButton.setText(
                    localizationManager.get("folders.filter.uncategorized", latestUncategorizedCount));
            folderFilterUncategorizedButton.setSelected(activeFolderFilterMode == FolderFilterMode.UNCATEGORIZED);
            barChildren.add(folderFilterUncategorizedButton);
        }
        for (FolderService.FolderSummary summary : latestFolderSummaries) {
            barChildren.add(createFolderChip(summary));
        }
        if (newFolderButton != null) {
            newFolderButton.setText(localizationManager.get("folders.action.new"));
            barChildren.add(newFolderButton);
        }
        folderFilterBar.getChildren().setAll(barChildren);
    }

    private ToggleButton createFolderChip(FolderService.FolderSummary summary) {
        Folder folder = summary.folder();
        ToggleButton chip = new ToggleButton(
                localizationManager.get("folders.chip.label", folder.name(), summary.deckCount()));
        chip.setId("folderChip-" + folder.id());
        chip.getStyleClass().add("folder-chip");
        chip.setGraphic(VectorIconHelper.createIcon(Icon.FOLDER, 13.0));
        chip.setMinWidth(Region.USE_PREF_SIZE);
        chip.setSelected(activeFolderFilterMode == FolderFilterMode.FOLDER
                && Objects.equals(selectedFolderId, folder.id()));

        String contextHint = localizationManager.get("folders.chip.contextHint");
        String tooltipText = (folder.description() == null || folder.description().isBlank())
                ? contextHint
                : folder.description() + "\n" + contextHint;
        chip.setTooltip(new Tooltip(tooltipText));
        chip.setContextMenu(createFolderContextMenu(folder));
        chip.setOnAction(event -> {
            activeFolderFilterMode = FolderFilterMode.FOLDER;
            selectedFolderId = folder.id();
            renderFolderFilterBar();
            refresh();
        });
        MotionHelper.installTactileFeedback(chip);
        return chip;
    }

    private ContextMenu createFolderContextMenu(Folder folder) {
        MenuItem renameItem = new MenuItem(
                localizationManager.get("folders.action.rename"),
                VectorIconHelper.createIcon(Icon.EDIT, 14.0)
        );
        renameItem.setId("folderContextRename-" + folder.id());
        renameItem.setOnAction(event -> handleRenameFolder(folder));

        MenuItem editItem = new MenuItem(
                localizationManager.get("folders.action.edit"),
                VectorIconHelper.createIcon(Icon.SETTINGS, 14.0)
        );
        editItem.setId("folderContextEdit-" + folder.id());
        editItem.setOnAction(event -> handleEditFolder(folder));

        MenuItem deleteItem = new MenuItem(
                localizationManager.get("folders.action.delete"),
                VectorIconHelper.createIcon(Icon.TRASH, 14.0, "vector-icon-danger")
        );
        deleteItem.setId("folderContextDelete-" + folder.id());
        deleteItem.getStyleClass().add("danger-menu-item");
        deleteItem.setOnAction(event -> handleDeleteFolder(folder));

        ContextMenu menu = new ContextMenu(
                renameItem,
                editItem,
                new SeparatorMenuItem(),
                deleteItem
        );
        menu.getStyleClass().add("senko-context-menu");
        MotionHelper.installSmoothContextMenu(menu);
        return menu;
    }

    private TargetLanguage resolveEffectiveTargetLanguage() {
        String langFilter = appSettingsService != null
                ? appSettingsService.getLearningLanguage().name()
                : (languageFilterBox == null ? FILTER_ALL : languageFilterBox.getValue());
        if (langFilter == null || FILTER_ALL.equals(langFilter)) {
            return null;
        }
        return TargetLanguage.valueOf(langFilter);
    }

    private void updateEmptyStateDescription() {
        if (emptyDescriptionLabel == null) {
            return;
        }
        String query = searchField == null || searchField.getText() == null ? "" : searchField.getText().trim();
        if (query.isEmpty() && activeFolderFilterMode == FolderFilterMode.FOLDER) {
            emptyDescriptionLabel.setText(localizationManager.get("folders.empty.folderDescription"));
        } else if (query.isEmpty() && activeFolderFilterMode == FolderFilterMode.UNCATEGORIZED) {
            emptyDescriptionLabel.setText(localizationManager.get("folders.empty.uncategorizedDescription"));
        } else {
            emptyDescriptionLabel.setText(localizationManager.get("decks.empty.description"));
        }
    }

    private void configureFilters() {
        // Định dạng bản địa hóa cho bộ lọc ngôn ngữ đích và trình độ
        StringConverter<String> languageConverter = new StringConverter<>() {
            @Override
            public String toString(String code) {
                return formatLanguageFilter(code);
            }

            @Override
            public String fromString(String string) {
                return null;
            }
        };
        languageFilterBox.setConverter(languageConverter);
        languageFilterBox.setCellFactory(listView -> createLocalizedFilterCell(this::formatLanguageFilter));
        languageFilterBox.setButtonCell(createLocalizedFilterCell(this::formatLanguageFilter));
        languageFilterBox.getItems().setAll(FILTER_ALL, TargetLanguage.JA.name(), TargetLanguage.EN.name());
        languageFilterBox.setValue(FILTER_ALL);

        StringConverter<String> levelConverter = new StringConverter<>() {
            @Override
            public String toString(String code) {
                return formatLevelFilter(code);
            }

            @Override
            public String fromString(String string) {
                return null;
            }
        };
        levelFilterBox.setConverter(levelConverter);
        levelFilterBox.setCellFactory(listView -> createLocalizedFilterCell(this::formatLevelFilter));
        levelFilterBox.setButtonCell(createLocalizedFilterCell(this::formatLevelFilter));
        levelFilterBox.getItems().setAll(
                FILTER_ALL, "N5", "N4", "N3", "N2", "N1", "A1", "A2", "B1", "B2", "C1", "C2", FILTER_CUSTOM
        );
        levelFilterBox.setValue(FILTER_ALL);

        searchField.textProperty().addListener((obs, oldVal, newVal) -> refresh());
        languageFilterBox.valueProperty().addListener((obs, oldVal, newVal) -> {
            if (!updatingFilterDisplays) {
                refresh();
            }
        });
        levelFilterBox.valueProperty().addListener((obs, oldVal, newVal) -> {
            if (!updatingFilterDisplays) {
                refresh();
            }
        });
    }

    private void refreshFilterComboBoxDisplays() {
        updatingFilterDisplays = true;
        try {
            String lang = languageFilterBox.getValue();
            languageFilterBox.setValue(null);
            languageFilterBox.setValue(lang);

            String level = levelFilterBox.getValue();
            levelFilterBox.setValue(null);
            levelFilterBox.setValue(level);
        } finally {
            updatingFilterDisplays = false;
        }
    }

    private String formatLanguageFilter(String code) {
        if (code == null || FILTER_ALL.equals(code)) {
            return localizationManager.get("common.all");
        }
        return localizationManager.get("targetLang." + code);
    }

    private String formatLevelFilter(String code) {
        if (code == null || FILTER_ALL.equals(code)) {
            return localizationManager.get("common.all");
        }
        if (FILTER_CUSTOM.equals(code)) {
            return localizationManager.get("level.CUSTOM");
        }
        return code;
    }

    private ListCell<String> createLocalizedFilterCell(java.util.function.Function<String, String> formatter) {
        return new ListCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : formatter.apply(item));
            }
        };
    }

    private void renderDecks(List<DeckRowItem> rows) {
        updateEmptyStateDescription();
        boolean empty = rows.isEmpty();
        emptyStateBox.setVisible(empty);
        emptyStateBox.setManaged(empty);
        deckScrollPane.setVisible(!empty);
        deckScrollPane.setManaged(!empty);

        deckListContainer.getChildren().clear();
        if (rows.isEmpty()) {
            return;
        }
        GridPane bentoGrid = new GridPane();
        bentoGrid.setHgap(16);
        bentoGrid.setVgap(16);
        ColumnConstraints leftCol = new ColumnConstraints();
        leftCol.setPercentWidth(50.0);
        leftCol.setHgrow(Priority.ALWAYS);
        ColumnConstraints rightCol = new ColumnConstraints();
        rightCol.setPercentWidth(50.0);
        rightCol.setHgrow(Priority.ALWAYS);
        bentoGrid.getColumnConstraints().addAll(leftCol, rightCol);

        List<VBox> createdCards = new ArrayList<>(rows.size());
        for (int i = 0; i < rows.size(); i++) {
            VBox cardNode = createDeckCardNode(rows.get(i));
            bentoGrid.add(cardNode, i % 2, i / 2);
            createdCards.add(cardNode);
        }
        deckListContainer.getChildren().add(bentoGrid);
        MotionHelper.animateStaggeredEntrance(createdCards);
    }

    private VBox createDeckCardNode(DeckRowItem item) {
        Deck deck = item.deck();

        Label nameLabel = new Label(deck.title());
        nameLabel.getStyleClass().add("deck-card-title");
        nameLabel.setWrapText(true);

        Label langBadge = new Label(deck.targetLanguage().name());
        langBadge.getStyleClass().addAll("badge", "badge-accent");
        langBadge.setMinWidth(Region.USE_PREF_SIZE);

        Label levelBadge = new Label(deck.level().code());
        levelBadge.getStyleClass().addAll("badge", "badge-pos");
        levelBadge.setMinWidth(Region.USE_PREF_SIZE);

        Region headerSpacer = new Region();
        HBox.setHgrow(headerSpacer, Priority.ALWAYS);

        // Nút ba chấm ngang mở menu thao tác phụ (Quản lý thư mục, Thêm nhiều thẻ, Cài đặt, Chỉnh sửa, Nhân bản, Xóa)
        Button overflowButton = new Button();
        overflowButton.setId("deckOverflowButton-" + deck.id());
        overflowButton.getStyleClass().add("deck-overflow-button");
        overflowButton.setGraphic(VectorIconHelper.createIcon(Icon.MORE_HORIZONTAL, 16.0));
        overflowButton.setTooltip(new Tooltip(localizationManager.get("decks.action.moreTooltip")));
        ContextMenu overflowMenu = createDeckOverflowMenu(deck);
        overflowButton.setContextMenu(overflowMenu);
        overflowButton.setOnAction(event -> {
            if (overflowMenu.isShowing()) {
                overflowMenu.hide();
            } else {
                overflowMenu.show(overflowButton, Side.BOTTOM, -138, 6);
            }
        });

        HBox headerRow = new HBox(8, nameLabel, langBadge, levelBadge, headerSpacer, overflowButton);
        headerRow.setAlignment(Pos.CENTER_LEFT);

        String descriptionText = deck.description() == null || deck.description().isBlank()
                ? localizationManager.get("decks.field.definitionLanguage") + ": " + deck.definitionLanguage().getCode()
                : deck.description();
        Label descriptionLabel = new Label(descriptionText);
        descriptionLabel.getStyleClass().add("muted-label");
        descriptionLabel.setWrapText(true);

        Label cardCountBadge = new Label(localizationManager.get("decks.cardCount", item.totalCards()));
        cardCountBadge.getStyleClass().add("badge");
        Label dueCountBadge = new Label(localizationManager.get("decks.dueCount", item.dueCards()));
        dueCountBadge.getStyleClass().addAll("badge", "badge-warning");
        Label newCountBadge = new Label(localizationManager.get("decks.newCount", item.newCards()));
        newCountBadge.getStyleClass().addAll("badge", "badge-sakura");
        FlowPane statsRow = new FlowPane(8, 6, cardCountBadge, dueCountBadge, newCountBadge);
        statsRow.setAlignment(Pos.CENTER_LEFT);

        double learnedRatio = item.totalCards() <= 0
                ? 0.0
                : Math.max(0.0, Math.min(1.0, (double) (item.totalCards() - item.newCards()) / item.totalCards()));
        ProgressBar masteryBar = new ProgressBar(learnedRatio);
        masteryBar.getStyleClass().add("focus-progress-bar");
        masteryBar.setMaxWidth(Double.MAX_VALUE);

        // Duy nhất 1 nút CTA chính kéo giãn toàn chiều rộng thẻ theo bố cục tinh giản
        Button studyButton = new Button(localizationManager.get("decks.action.studyNow"));
        studyButton.getStyleClass().addAll("primary-button", "deck-primary-cta");
        studyButton.setGraphic(VectorIconHelper.createIcon(Icon.PLAY_SOLID, 13.0, "vector-icon-solid-white"));
        studyButton.setMaxWidth(Double.MAX_VALUE);
        studyButton.setDisable(onStudyDeck == null);
        studyButton.setOnAction(event -> {
            if (onStudyDeck != null) {
                onStudyDeck.accept(deck.id());
            }
        });
        MotionHelper.installTactileFeedback(studyButton);

        Region verticalSpacer = new Region();
        VBox.setVgrow(verticalSpacer, Priority.ALWAYS);

        VBox cardBox = new VBox(12, headerRow, descriptionLabel, statsRow, masteryBar, verticalSpacer, studyButton);
        cardBox.setId("deckCard-" + deck.id());
        cardBox.getStyleClass().add("deck-bento-card");
        if (openDeckDetailHandler != null) {
            cardBox.getStyleClass().add("deck-bento-card-clickable");
        }
        cardBox.setMaxWidth(Double.MAX_VALUE);
        // Nhấp vào thân thẻ bộ thẻ sẽ mở màn hình Chi tiết bộ thẻ mà vẫn giữ nguyên nút Ôn tập ngay FSRS
        cardBox.setOnMouseClicked(event -> {
            if (event.getButton() != MouseButton.PRIMARY
                    || openDeckDetailHandler == null
                    || isInsideButtonChild(event.getTarget(), cardBox)) {
                return;
            }
            openDeckDetailHandler.accept(deck.id());
        });
        SakuraHoverEffectHelper.installCursorGlow(cardBox);
        SakuraHoverEffectHelper.installCursorGlow(overflowButton);
        return cardBox;
    }

    private boolean isInsideButtonChild(Object target, Node boundary) {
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

    private ContextMenu createDeckOverflowMenu(Deck deck) {
        List<MenuItem> items = new ArrayList<>();

        if (folderService != null) {
            MenuItem manageFoldersItem = new MenuItem(
                    localizationManager.get("folders.action.manageForDeck"),
                    VectorIconHelper.createIcon(Icon.FOLDER, 14.0)
            );
            manageFoldersItem.setId("deckOverflowManageFolders-" + deck.id());
            manageFoldersItem.setOnAction(event -> handleManageDeckFolders(deck));
            items.add(manageFoldersItem);
        }

        MenuItem bulkAddItem = new MenuItem(
                localizationManager.get("decks.action.bulkAddCards"),
                VectorIconHelper.createIcon(Icon.PLUS, 14.0)
        );
        bulkAddItem.setOnAction(event -> handleBulkAddCards(deck));
        items.add(bulkAddItem);
        items.add(new SeparatorMenuItem());

        MenuItem settingsItem = new MenuItem(
                localizationManager.get("decks.action.settings"),
                VectorIconHelper.createIcon(Icon.SETTINGS, 14.0)
        );
        settingsItem.setOnAction(event -> handleDeckSettings(deck));
        items.add(settingsItem);

        MenuItem editItem = new MenuItem(
                localizationManager.get("decks.action.editAndRename"),
                VectorIconHelper.createIcon(Icon.EDIT, 14.0)
        );
        editItem.setOnAction(event -> handleEditDeck(deck));
        items.add(editItem);

        MenuItem duplicateItem = new MenuItem(
                localizationManager.get("decks.action.duplicate"),
                VectorIconHelper.createIcon(Icon.COPY, 14.0)
        );
        duplicateItem.setOnAction(event -> handleDuplicateDeck(deck));
        items.add(duplicateItem);
        items.add(new SeparatorMenuItem());

        MenuItem deleteItem = new MenuItem(
                localizationManager.get("decks.action.delete"),
                VectorIconHelper.createIcon(Icon.TRASH, 14.0, "vector-icon-danger")
        );
        deleteItem.getStyleClass().add("danger-menu-item");
        deleteItem.setOnAction(event -> handleDeleteDeck(deck));
        items.add(deleteItem);

        ContextMenu menu = new ContextMenu();
        menu.getItems().setAll(items);
        menu.getStyleClass().add("senko-context-menu");
        MotionHelper.installSmoothContextMenu(menu);
        return menu;
    }

    // Mở hộp thoại chọn nhiều thư mục (N-N) cho bộ thẻ, tải và lưu hoàn toàn trên luồng nền
    private void handleManageDeckFolders(Deck deck) {
        if (folderService == null) {
            return;
        }
        backgroundTaskExecutor.runAsync(() -> {
            List<Folder> visibleFolders = folderService.listVisibleFolders(deck.targetLanguage());
            Set<Long> assignedIds = new LinkedHashSet<>(folderService.getFolderIdsForDeck(deck.id()));
            return new ManageFoldersLoadData(visibleFolders, assignedIds);
        }, loaded -> {
            AtomicBoolean quickCreatedAny = new AtomicBoolean(false);
            ManageDeckFoldersDialog.showAndWait(
                    getWindow(),
                    deck,
                    loaded.availableFolders(),
                    loaded.assignedFolderIds(),
                    newFolderName -> {
                        Folder created = folderService.createFolder(newFolderName, null, deck.targetLanguage());
                        quickCreatedAny.set(true);
                        return created;
                    },
                    backgroundTaskExecutor,
                    localizationManager,
                    themeManager
            ).ifPresentOrElse(
                    selectedFolderIds -> backgroundTaskExecutor.runAsync(
                            () -> {
                                folderService.setDeckFolders(deck.id(), selectedFolderIds);
                                return null;
                            },
                            ignored -> refresh(),
                            this::showError
                    ),
                    () -> {
                        if (quickCreatedAny.get()) {
                            refresh();
                        }
                    }
            );
        }, this::showError);
    }

    private void handleRenameFolder(Folder folder) {
        if (folderService == null) {
            return;
        }
        DialogHelper.showTextInput(
                getWindow(),
                localizationManager.get("folders.dialog.renameTitle"),
                localizationManager.get("folders.field.name"),
                folder.name(),
                localizationManager,
                themeManager
        ).ifPresent(newName -> backgroundTaskExecutor.runAsync(
                () -> folderService.renameFolder(folder.id(), newName),
                updated -> refresh(),
                this::showError
        ));
    }

    private void handleEditFolder(Folder folder) {
        if (folderService == null) {
            return;
        }
        FolderEditorDialog.showAndWait(getWindow(), folder, folder.targetLanguage(), localizationManager, themeManager)
                .ifPresent(form -> backgroundTaskExecutor.runAsync(
                        () -> folderService.updateFolder(
                                folder.id(),
                                form.name(),
                                form.description(),
                                form.targetLanguage()
                        ),
                        updated -> refresh(),
                        this::showError
                ));
    }

    private void handleDeleteFolder(Folder folder) {
        if (folderService == null) {
            return;
        }
        boolean confirmed = DialogHelper.showConfirmation(
                getWindow(),
                localizationManager.get("folders.dialog.deleteTitle"),
                localizationManager.get("folders.dialog.deleteConfirm", folder.name()),
                localizationManager,
                themeManager
        );
        if (!confirmed) {
            return;
        }
        backgroundTaskExecutor.runAsync(
                () -> folderService.deleteFolder(folder.id()),
                deleted -> {
                    if (activeFolderFilterMode == FolderFilterMode.FOLDER
                            && Objects.equals(selectedFolderId, folder.id())) {
                        activeFolderFilterMode = FolderFilterMode.ALL;
                        selectedFolderId = null;
                    }
                    refresh();
                },
                this::showError
        );
    }

    // Mở hộp thoại thêm nhanh nhiều thẻ với bộ thẻ hiện tại được chọn sẵn
    private void handleBulkAddCards(Deck deck) {
        TargetLanguage activeLang = appSettingsService == null ? null : appSettingsService.getLearningLanguage();
        backgroundTaskExecutor.runAsync(() -> {
            List<Deck> allDecks = deckService.listAllDecks();
            if (activeLang == null) {
                return allDecks;
            }
            List<Deck> filtered = allDecks.stream()
                    .filter(item -> item.targetLanguage() == activeLang)
                    .toList();
            return filtered.isEmpty() ? List.of(deck) : filtered;
        }, decks -> MultiRowCardEditorDialog.showAndWait(
                getWindow(),
                decks,
                deck.id(),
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

    private void handleRenameDeck(Deck deck) {
        DialogHelper.showTextInput(
                getWindow(),
                localizationManager.get("decks.dialog.renameTitle"),
                localizationManager.get("decks.field.title"),
                deck.title(),
                localizationManager,
                themeManager
        ).ifPresent(newTitle -> backgroundTaskExecutor.runAsync(
                () -> deckService.renameDeck(deck.id(), newTitle),
                updated -> refresh(),
                this::showError
        ));
    }

    private void handleEditDeck(Deck deck) {
        DeckEditorDialog.showAndWait(getWindow(), deck, localizationManager, themeManager)
                .ifPresent(form -> backgroundTaskExecutor.runAsync(
                        () -> deckService.updateDeck(
                                deck.id(),
                                form.title(),
                                form.targetLanguage(),
                                form.definitionLanguage(),
                                form.level(),
                                form.description()
                        ),
                        updated -> refresh(),
                        this::showError
                ));
    }

    private void handleDuplicateDeck(Deck deck) {
        String suggestedTitle = localizationManager.get("decks.duplicate.suffix", deck.title());
        DialogHelper.showTextInput(
                getWindow(),
                localizationManager.get("decks.dialog.duplicateTitle"),
                localizationManager.get("decks.field.title"),
                suggestedTitle,
                localizationManager,
                themeManager
        ).ifPresent(copyTitle -> backgroundTaskExecutor.runAsync(
                () -> deckService.duplicateDeck(deck.id(), copyTitle),
                duplicated -> refresh(),
                this::showError
        ));
    }

    private void handleDeckSettings(Deck deck) {
        backgroundTaskExecutor.runAsync(
                () -> deckService.getDeckSettings(deck.id()).orElse(DeckSettings.defaults(deck.id())),
                currentSettings -> DeckSettingsDialog.showAndWait(
                                getWindow(), deck, currentSettings, localizationManager, themeManager)
                        .ifPresent(updatedSettings -> backgroundTaskExecutor.runAsync(
                                () -> deckService.updateDeckSettings(updatedSettings),
                                saved -> refresh(),
                                this::showError
                        )),
                this::showError
        );
    }

    private void handleDeleteDeck(Deck deck) {
        boolean confirmed = DialogHelper.showConfirmation(
                getWindow(),
                localizationManager.get("decks.dialog.deleteTitle"),
                localizationManager.get("decks.dialog.deleteConfirm", deck.title()),
                localizationManager,
                themeManager
        );
        if (!confirmed) {
            return;
        }
        backgroundTaskExecutor.runAsync(
                () -> deckService.deleteDeck(deck.id()),
                deleted -> refresh(),
                this::showError
        );
    }

    private Window getWindow() {
        return titleLabel != null && titleLabel.getScene() != null ? titleLabel.getScene().getWindow() : null;
    }

    private void showError(Throwable error) {
        String message = error == null || error.getMessage() == null
                ? localizationManager.get("common.error")
                : error.getMessage();
        DialogHelper.showError(getWindow(), message, localizationManager, themeManager);
    }

    private record DeckRowItem(Deck deck, int totalCards, int dueCards, int newCards) {
    }

    private record LibraryRefreshResult(
            List<DeckRowItem> rows,
            List<FolderService.FolderSummary> folderSummaries,
            int allDecksCount,
            int uncategorizedCount,
            FolderFilterMode effectiveMode,
            Long effectiveFolderId
    ) {
    }

    private record ManageFoldersLoadData(List<Folder> availableFolders, Set<Long> assignedFolderIds) {
    }
}
