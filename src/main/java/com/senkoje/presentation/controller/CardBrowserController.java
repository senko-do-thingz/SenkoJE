package com.senkoje.presentation.controller;

import com.senkoje.application.dto.CardExtraData;
import com.senkoje.application.mapper.CardExtraDataCodec;
import com.senkoje.application.service.AppSettingsService;
import com.senkoje.application.service.CardService;
import com.senkoje.application.service.DeckService;
import com.senkoje.application.service.DictionaryLookupService;
import com.senkoje.application.service.KanjiLookupService;
import com.senkoje.application.service.RadicalService;
import com.senkoje.infrastructure.tts.TtsManager;
import com.senkoje.domain.model.Card;
import com.senkoje.domain.model.CardExample;
import com.senkoje.domain.model.CardMeaning;
import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.presentation.i18n.LocalizationManager;
import com.senkoje.presentation.navigation.RefreshableView;
import com.senkoje.presentation.theme.MotionHelper;
import com.senkoje.presentation.theme.SakuraHoverEffectHelper;
import com.senkoje.presentation.theme.SelectableTextHelper;
import com.senkoje.presentation.theme.ThemeManager;
import com.senkoje.presentation.theme.VectorIconHelper;
import com.senkoje.presentation.theme.VectorIconHelper.Icon;
import com.senkoje.presentation.util.BackgroundTaskExecutor;
import com.senkoje.presentation.util.DialogHelper;
import com.senkoje.presentation.view.KanjiDetailDialog;
import com.senkoje.presentation.view.MultiRowCardEditorDialog;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.fxml.FXML;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.Separator;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import javafx.util.StringConverter;

/**
 * Bộ điều khiển màn hình Trình duyệt thẻ hỗ trợ tìm kiếm, lọc theo bộ thẻ/loại thẻ/trình độ/trạng thái,
 * chọn hàng loạt để tạm ngưng/kích hoạt/xóa, xem trước chi tiết thẻ và mở hộp thoại chỉnh sửa thẻ.
 */
public class CardBrowserController implements RefreshableView {

    private static final String FILTER_ALL = "ALL";
    private static final String FILTER_ACTIVE = "ACTIVE";
    private static final String FILTER_SUSPENDED = "SUSPENDED";
    private static final String FILTER_CUSTOM = "CUSTOM";

    // Độ rộng tối thiểu an toàn cho 5 cột bảng thẻ (tổng 538px) để vừa khít 1280x720 cả khi có thanh cuộn dọc
    private static final double TERM_MIN_WIDTH = 100.0;
    private static final double READING_MIN_WIDTH = 95.0;
    private static final double MEANING_MIN_WIDTH = 135.0;
    private static final double LEVEL_MIN_WIDTH = 84.0;
    private static final double STATUS_MIN_WIDTH = 124.0;
    private static final double TOTAL_MIN_TABLE_WIDTH =
            TERM_MIN_WIDTH + READING_MIN_WIDTH + MEANING_MIN_WIDTH + LEVEL_MIN_WIDTH + STATUS_MIN_WIDTH;
    // Dự phòng chiều rộng thanh cuộn dọc khi vừa hiển thị nhưng chưa hoàn tất lượt bố cục
    private static final double DEFAULT_VERTICAL_SCROLLBAR_WIDTH = 14.0;
    // Vùng trễ 2px để tránh chuyển đổi qua lại chính sách chia cột khi kéo sát ngưỡng tối thiểu
    private static final double POLICY_HYSTERESIS_PX = 2.0;
    private static final double PREVIEW_MIN_WIDTH_FLOOR = 360.0;

    private final DeckService deckService;
    private final CardService cardService;
    private final KanjiLookupService kanjiLookupService;
    private DictionaryLookupService dictionaryLookupService;
    private RadicalService radicalService;
    private TtsManager ttsManager;
    private AppSettingsService appSettingsService;
    private final LocalizationManager localizationManager;
    private final ThemeManager themeManager;
    private final BackgroundTaskExecutor backgroundTaskExecutor;

    private List<Deck> cachedDecks = List.of();
    private Map<Long, String> deckTitlesById = new HashMap<>();
    private boolean updatingDeckFilter = false;
    private boolean unconstrainedTableMode = false;
    private boolean updatingResizePolicy = false;
    private boolean verticalScrollBarListenerBound = false;
    private Long pendingDeckFilterId;
    private boolean pendingLeechesOnly = false;
    private boolean clearLeechesOnNextRefresh = false;

    @FXML
    private Label titleLabel;
    @FXML
    private Label subtitleLabel;
    @FXML
    private Button bulkAddButton;
    @FXML
    private Button newCardButton;

    @FXML
    private TextField searchField;
    @FXML
    private ComboBox<DeckFilterOption> deckFilterBox;
    @FXML
    private ComboBox<String> typeFilterBox;
    @FXML
    private ComboBox<String> levelFilterBox;
    @FXML
    private ComboBox<String> statusFilterBox;
    @FXML
    private ToggleButton starredOnlyToggleButton;
    @FXML
    private ToggleButton leechesOnlyToggleButton;

    @FXML
    private Label selectionCountLabel;
    @FXML
    private Button editButton;
    @FXML
    private Button toggleSuspendButton;
    @FXML
    private Button deleteButton;
    @FXML
    private HBox starActionBar;
    @FXML
    private Button starCardButton;
    @FXML
    private Button bulkUnstarButton;
    @FXML
    private HBox leechActionBar;
    @FXML
    private Button clearLeechButton;

    @FXML
    private SplitPane browserSplitPane;
    @FXML
    private TableView<Card> cardsTable;
    @FXML
    private TableColumn<Card, String> termColumn;
    @FXML
    private TableColumn<Card, String> readingColumn;
    @FXML
    private TableColumn<Card, String> meaningColumn;
    @FXML
    private TableColumn<Card, String> levelColumn;
    @FXML
    private TableColumn<Card, String> statusColumn;

    @FXML
    private ScrollPane previewScrollPane;
    @FXML
    private VBox previewPane;
    @FXML
    private GridPane previewActionBar;
    @FXML
    private Label previewEmptyLabel;
    @FXML
    private VBox previewContentBox;

    /**
     * Khởi tạo bộ điều khiển Trình duyệt thẻ với các dịch vụ bộ thẻ, thẻ và bộ thực thi nền.
     *
     * @param deckService dịch vụ bộ thẻ
     * @param cardService dịch vụ thẻ
     * @param localizationManager trình quản lý đa ngôn ngữ
     * @param themeManager trình quản lý chủ đề
     * @param backgroundTaskExecutor bộ thực thi tác vụ nền
     */
    public CardBrowserController(
            DeckService deckService,
            CardService cardService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor
    ) {
        this(deckService, cardService, null, localizationManager, themeManager, backgroundTaskExecutor);
    }

    /**
     * Khởi tạo bộ điều khiển Trình duyệt thẻ kèm dịch vụ tra cứu chữ Hán Kanji.
     */
    public CardBrowserController(
            DeckService deckService,
            CardService cardService,
            KanjiLookupService kanjiLookupService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor
    ) {
        this.deckService = Objects.requireNonNull(deckService, "deckService must not be null");
        this.cardService = Objects.requireNonNull(cardService, "cardService must not be null");
        this.kanjiLookupService = kanjiLookupService;
        this.localizationManager = Objects.requireNonNull(
                localizationManager, "localizationManager must not be null");
        this.themeManager = Objects.requireNonNull(themeManager, "themeManager must not be null");
        this.backgroundTaskExecutor = Objects.requireNonNull(
                backgroundTaskExecutor, "backgroundTaskExecutor must not be null");
    }

    /**
     * Gắn dịch vụ tra cứu từ điển tùy chọn để hiển thị từ vựng ví dụ trong hộp thoại chi tiết Kanji.
     *
     * @param dictionaryLookupService dịch vụ tra cứu từ điển (có thể null)
     */
    public void setDictionaryLookupService(DictionaryLookupService dictionaryLookupService) {
        this.dictionaryLookupService = dictionaryLookupService;
    }

    /**
     * Gắn tùy chọn dịch vụ 214 Bộ thủ Khang Hi để hộp thoại KanjiDetailDialog hiển thị chip bộ thủ có thể nhấp.
     */
    public void setRadicalService(RadicalService radicalService) {
        this.radicalService = radicalService;
    }

    /**
     * Gắn tùy chọn trình phát âm TTS để hộp thoại KanjiDetailDialog phát âm các từ vựng ví dụ.
     */
    public void setTtsManager(TtsManager ttsManager) {
        this.ttsManager = ttsManager;
    }

    /**
     * Gắn dịch vụ cài đặt để lọc Trình duyệt thẻ theo Ngôn ngữ đang học hiện hành (JA hoặc EN).
     *
     * @param appSettingsService dịch vụ cài đặt ứng dụng (có thể null)
     */
    public void setAppSettingsService(AppSettingsService appSettingsService) {
        this.appSettingsService = appSettingsService;
    }

    /**
     * Lọc danh sách thẻ theo một mã bộ thẻ cụ thể (dùng khi mở từ Thư viện học liệu).
     *
     * @param deckId mã bộ thẻ cần lọc hiển thị
     */
    public void selectDeckFilter(long deckId) {
        this.pendingDeckFilterId = deckId;
        this.pendingLeechesOnly = false;
        this.clearLeechesOnNextRefresh = true;
        refresh();
    }

    /**
     * Lọc danh sách thẻ theo một bộ thẻ cụ thể và bật sẵn bộ lọc Chỉ thẻ khó nhớ
     * (dùng khi nhấp chip thẻ khó nhớ từ màn hình Chi tiết bộ thẻ).
     *
     * @param deckId mã bộ thẻ cần lọc thẻ khó nhớ
     */
    public void selectDeckLeechFilter(long deckId) {
        this.pendingDeckFilterId = deckId;
        this.pendingLeechesOnly = true;
        this.clearLeechesOnNextRefresh = false;
        refresh();
    }

    @FXML
    private void initialize() {
        if (bulkAddButton != null) {
            bulkAddButton.setGraphic(VectorIconHelper.createIcon(Icon.CARD_BROWSER, 15.0));
            MotionHelper.installTactileFeedback(bulkAddButton);
        }
        newCardButton.setGraphic(VectorIconHelper.createIcon(Icon.PLUS, 15.0, "vector-icon-white"));
        editButton.setGraphic(VectorIconHelper.createIcon(Icon.EDIT, 14.0));
        toggleSuspendButton.setGraphic(VectorIconHelper.createIcon(Icon.PAUSE, 14.0));
        deleteButton.setGraphic(VectorIconHelper.createIcon(Icon.TRASH, 14.0));
        if (starCardButton != null) {
            starCardButton.setGraphic(VectorIconHelper.createIcon(Icon.STAR, 14.0));
            MotionHelper.installTactileFeedback(starCardButton);
        }
        if (bulkUnstarButton != null) {
            bulkUnstarButton.setGraphic(VectorIconHelper.createIcon(Icon.STAR_SOLID, 14.0, "vector-icon-star-filled"));
            MotionHelper.installTactileFeedback(bulkUnstarButton);
        }
        if (starredOnlyToggleButton != null) {
            updateStarredFilterGraphic(false);
            MotionHelper.installTactileFeedback(starredOnlyToggleButton);
        }
        if (leechesOnlyToggleButton != null) {
            leechesOnlyToggleButton.setGraphic(VectorIconHelper.createIcon(Icon.FLAME, 13.0));
            MotionHelper.installTactileFeedback(leechesOnlyToggleButton);
        }
        if (clearLeechButton != null) {
            clearLeechButton.setGraphic(VectorIconHelper.createIcon(Icon.CLEAR, 13.0));
            MotionHelper.installTactileFeedback(clearLeechButton);
        }
        MotionHelper.installTactileFeedback(newCardButton);
        bindLocalizedLabels();
        configureFilters();
        configureTable();
        SakuraHoverEffectHelper.installScrollPaneAutoMinWidth(
                previewScrollPane, previewPane, PREVIEW_MIN_WIDTH_FLOOR);

        localizationManager.localeProperty().addListener((obs, oldVal, newVal) -> {
            refreshFilterDisplays();
            updateSelectionState();
            syncTableResizePolicy();
            SakuraHoverEffectHelper.syncScrollPaneMinWidthToContent(
                    previewScrollPane, previewPane, PREVIEW_MIN_WIDTH_FLOOR);
            SakuraHoverEffectHelper.scheduleScrollPaneMinWidthSync(
                    previewScrollPane, previewPane, PREVIEW_MIN_WIDTH_FLOOR);
            cardsTable.refresh();
            Card selected = cardsTable.getSelectionModel().getSelectedItem();
            if (selected != null) {
                loadCardPreview(selected);
            }
        });
    }

    @FXML
    private void handleBulkCreateCards() {
        if (cachedDecks.isEmpty()) {
            DialogHelper.showInfo(
                    getWindow(),
                    localizationManager.get("common.info"),
                    localizationManager.get("cards.noDecksWarning"),
                    themeManager
            );
            return;
        }
        DeckFilterOption selectedFilter = deckFilterBox == null ? null : deckFilterBox.getValue();
        Long preselectedDeckId = selectedFilter == null ? null : selectedFilter.deckId();
        TargetLanguage activeLang = appSettingsService == null ? null : appSettingsService.getLearningLanguage();
        MultiRowCardEditorDialog.showAndWait(
                getWindow(),
                cachedDecks,
                preselectedDeckId,
                activeLang,
                cardService,
                localizationManager,
                themeManager,
                backgroundTaskExecutor
        ).ifPresent(createdCount -> {
            if (createdCount > 0) {
                loadCards();
            }
        });
    }

    @FXML
    private void handleCreateCard() {
        if (cachedDecks.isEmpty()) {
            DialogHelper.showInfo(
                    getWindow(),
                    localizationManager.get("common.info"),
                    localizationManager.get("cards.noDecksWarning"),
                    themeManager
            );
            return;
        }
        CardEditorDialog.showAndWait(
                        getWindow(), cachedDecks, null, List.of(), List.of(), localizationManager, themeManager)
                .ifPresent(form -> backgroundTaskExecutor.runAsync(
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
                        created -> loadCards(),
                        this::showError
                ));
    }

    @FXML
    private void handleEditSelected() {
        Card selected = cardsTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            return;
        }
        backgroundTaskExecutor.runAsync(() -> new CardDetails(
                selected,
                cardService.getMeanings(selected.id()),
                cardService.getExamples(selected.id())
        ), details -> CardEditorDialog.showAndWait(
                        getWindow(),
                        cachedDecks,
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
                }, this::loadCards, this::showError)),
                this::showError);
    }

    @FXML
    private void handleToggleSuspendSelected() {
        List<Card> selectedCards = List.copyOf(cardsTable.getSelectionModel().getSelectedItems());
        if (selectedCards.isEmpty()) {
            return;
        }
        boolean allSuspended = selectedCards.stream().allMatch(Card::suspended);
        backgroundTaskExecutor.runAsyncVoid(() -> {
            for (Card card : selectedCards) {
                if (allSuspended) {
                    cardService.unsuspendCard(card.id());
                } else {
                    cardService.suspendCard(card.id());
                }
            }
        }, this::loadCards, this::showError);
    }

    @FXML
    private void handleToggleStarSelected() {
        List<Card> selectedCards = List.copyOf(cardsTable.getSelectionModel().getSelectedItems());
        if (selectedCards.isEmpty()) {
            return;
        }
        boolean allStarred = selectedCards.stream().allMatch(Card::starred);
        boolean nextStarred = !allStarred;
        applyStarredStateToSelection(selectedCards, nextStarred);
    }

    @FXML
    private void handleBulkUnstarSelected() {
        List<Card> selectedCards = List.copyOf(cardsTable.getSelectionModel().getSelectedItems());
        if (selectedCards.isEmpty()) {
            return;
        }
        applyStarredStateToSelection(selectedCards, false);
    }

    @FXML
    private void handleClearLeechSelected() {
        List<Long> leechIds = cardsTable.getSelectionModel().getSelectedItems().stream()
                .filter(card -> card != null && card.id() != null && card.isLeech())
                .map(Card::id)
                .toList();
        if (leechIds.isEmpty()) {
            return;
        }
        backgroundTaskExecutor.runAsyncVoid(
                () -> cardService.clearLeechFlagsBatch(leechIds),
                this::loadCards,
                this::showError
        );
    }

    private void applyStarredStateToSelection(List<Card> selectedCards, boolean targetStarred) {
        if (selectedCards.size() == 1) {
            long cardId = selectedCards.getFirst().id();
            backgroundTaskExecutor.runAsyncVoid(
                    () -> cardService.setStarred(cardId, targetStarred),
                    this::loadCards,
                    this::showError
            );
            return;
        }
        List<Long> cardIds = selectedCards.stream()
                .map(Card::id)
                .filter(Objects::nonNull)
                .toList();
        backgroundTaskExecutor.runAsyncVoid(
                () -> cardService.setStarredBatch(cardIds, targetStarred),
                this::loadCards,
                this::showError
        );
    }

    @FXML
    private void handleDeleteSelected() {
        List<Card> selectedCards = List.copyOf(cardsTable.getSelectionModel().getSelectedItems());
        if (selectedCards.isEmpty()) {
            return;
        }
        boolean confirmed = DialogHelper.showConfirmation(
                getWindow(),
                localizationManager.get("cards.dialog.deleteTitle"),
                localizationManager.get("cards.dialog.deleteConfirm", selectedCards.size()),
                localizationManager,
                themeManager
        );
        if (!confirmed) {
            return;
        }
        backgroundTaskExecutor.runAsyncVoid(() -> {
            for (Card card : selectedCards) {
                cardService.deleteCard(card.id());
            }
        }, this::loadCards, this::showError);
    }

    @Override
    public void refresh() {
        backgroundTaskExecutor.runAsync(() -> {
            List<Deck> allDecks = deckService.listAllDecks();
            if (appSettingsService == null) {
                return allDecks;
            }
            TargetLanguage activeLang = appSettingsService.getLearningLanguage();
            return allDecks.stream()
                    .filter(d -> d.targetLanguage() == activeLang)
                    .toList();
        }, decks -> {
            cachedDecks = decks;
            deckTitlesById = new HashMap<>();
            for (Deck deck : decks) {
                deckTitlesById.put(deck.id(), deck.title());
            }
            populateDeckFilter(decks);
            loadCards();
        }, this::showError);
    }

    private void loadCards() {
        DeckFilterOption selectedDeckOption = deckFilterBox.getValue();
        Long deckId = selectedDeckOption == null ? null : selectedDeckOption.deckId();
        String query = searchField.getText();
        String typeValue = typeFilterBox.getValue();
        CardType cardType = (typeValue == null || FILTER_ALL.equals(typeValue))
                ? null
                : CardType.valueOf(typeValue);
        String statusValue = statusFilterBox.getValue();
        Boolean suspendedFilter = FILTER_ACTIVE.equals(statusValue)
                ? Boolean.FALSE
                : (FILTER_SUSPENDED.equals(statusValue) ? Boolean.TRUE : null);
        Boolean starredFilter = (starredOnlyToggleButton != null && starredOnlyToggleButton.isSelected())
                ? Boolean.TRUE
                : null;
        Boolean leechFilter = (leechesOnlyToggleButton != null && leechesOnlyToggleButton.isSelected())
                ? Boolean.TRUE
                : null;
        String levelValue = levelFilterBox.getValue();

        // Ghi nhớ các thẻ đang chọn để giữ nguyên vùng chọn sau khi nạp lại bảng (ví dụ sau khi gắn sao)
        Set<Long> previousSelectedIds = new HashSet<>();
        for (Card selectedCard : cardsTable.getSelectionModel().getSelectedItems()) {
            if (selectedCard != null && selectedCard.id() != null) {
                previousSelectedIds.add(selectedCard.id());
            }
        }
        Card primarySelected = cardsTable.getSelectionModel().getSelectedItem();
        Long previousPrimaryId = primarySelected != null ? primarySelected.id() : null;

        Set<Long> allowedDeckIds = new HashSet<>(deckTitlesById.keySet());
        boolean filterByLanguage = appSettingsService != null;

        backgroundTaskExecutor.runAsync(() -> {
            List<Card> rawCards = cardService.searchCards(
                    deckId, query, cardType, suspendedFilter, starredFilter, leechFilter);
            if (filterByLanguage) {
                rawCards = rawCards.stream()
                        .filter(c -> c.deckId() != null && allowedDeckIds.contains(c.deckId()))
                        .toList();
            }
            if (levelValue == null || FILTER_ALL.equals(levelValue)) {
                return rawCards;
            }
            List<Card> filtered = new ArrayList<>();
            for (Card card : rawCards) {
                if (card.level() == null) {
                    continue;
                }
                if (FILTER_CUSTOM.equals(levelValue)) {
                    if (card.level().isCustom()) {
                        filtered.add(card);
                    }
                } else if (levelValue.equalsIgnoreCase(card.level().code())) {
                    filtered.add(card);
                }
            }
            return List.copyOf(filtered);
        }, cards -> {
            cardsTable.setItems(FXCollections.observableArrayList(cards));
            restoreCardSelection(cards, previousSelectedIds, previousPrimaryId);
            syncTableResizePolicy();
            Platform.runLater(this::syncTableResizePolicy);
            updateSelectionState();
            if (cards.isEmpty()) {
                clearPreview();
            } else {
                Card selected = cardsTable.getSelectionModel().getSelectedItem();
                loadCardPreview(selected != null ? selected : cards.getFirst());
            }
        }, this::showError);
    }

    private void restoreCardSelection(List<Card> cards, Set<Long> previousSelectedIds, Long previousPrimaryId) {
        cardsTable.getSelectionModel().clearSelection();
        if (cards.isEmpty()) {
            return;
        }
        List<Integer> matchedIndices = new ArrayList<>();
        int primaryIndex = -1;
        for (int i = 0; i < cards.size(); i++) {
            Long id = cards.get(i).id();
            if (id != null && previousSelectedIds.contains(id)) {
                matchedIndices.add(i);
                if (id.equals(previousPrimaryId)) {
                    primaryIndex = i;
                }
            }
        }
        if (matchedIndices.isEmpty()) {
            cardsTable.getSelectionModel().selectFirst();
            return;
        }
        for (int index : matchedIndices) {
            if (index != primaryIndex) {
                cardsTable.getSelectionModel().select(index);
            }
        }
        if (primaryIndex >= 0) {
            cardsTable.getSelectionModel().select(primaryIndex);
        }
    }

    private void bindLocalizedLabels() {
        localizationManager.bind(titleLabel, "cards.title");
        localizationManager.bind(subtitleLabel, "cards.subtitle");
        if (bulkAddButton != null) {
            localizationManager.bind(bulkAddButton, "cards.action.bulkAdd");
        }
        localizationManager.bind(newCardButton, "cards.action.new");

        localizationManager.bindPrompt(searchField, "cards.search.prompt");

        localizationManager.bind(editButton, "common.edit");
        localizationManager.bind(deleteButton, "common.delete");
        if (starredOnlyToggleButton != null) {
            localizationManager.bind(starredOnlyToggleButton, "cards.starred.filterOnly");
            Tooltip starredTooltip = new Tooltip();
            localizationManager.bindTooltip(starredTooltip, "cards.starred.filterTooltip");
            starredOnlyToggleButton.setTooltip(starredTooltip);
        }
        if (leechesOnlyToggleButton != null) {
            localizationManager.bind(leechesOnlyToggleButton, "leech.browser.filterOnly");
            Tooltip leechTooltip = new Tooltip();
            localizationManager.bindTooltip(leechTooltip, "leech.browser.filterTooltip");
            leechesOnlyToggleButton.setTooltip(leechTooltip);
        }

        localizationManager.bindColumn(termColumn, "cards.col.term");
        localizationManager.bindColumn(readingColumn, "cards.col.reading");
        localizationManager.bindColumn(meaningColumn, "cards.col.meaning");
        localizationManager.bindColumn(levelColumn, "cards.col.level");
        localizationManager.bindColumn(statusColumn, "cards.col.status");

        localizationManager.bind(previewEmptyLabel, "cards.preview.empty");

        Label emptyTableLabel = new Label();
        emptyTableLabel.getStyleClass().add("muted-label");
        localizationManager.bind(emptyTableLabel, "cards.empty.title");
        cardsTable.setPlaceholder(emptyTableLabel);
    }

    private void configureFilters() {
        // Định dạng bản địa hóa cho toàn bộ hộp chọn bộ lọc bộ thẻ, loại thẻ, trình độ và trạng thái
        deckFilterBox.setConverter(new StringConverter<>() {
            @Override
            public String toString(DeckFilterOption option) {
                return formatDeckFilter(option);
            }

            @Override
            public DeckFilterOption fromString(String string) {
                return null;
            }
        });
        deckFilterBox.setCellFactory(listView -> new ListCell<>() {
            @Override
            protected void updateItem(DeckFilterOption item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : formatDeckFilter(item));
            }
        });
        deckFilterBox.setButtonCell(new ListCell<>() {
            @Override
            protected void updateItem(DeckFilterOption item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : formatDeckFilter(item));
            }
        });

        typeFilterBox.setConverter(new StringConverter<>() {
            @Override
            public String toString(String code) {
                return formatTypeFilter(code);
            }

            @Override
            public String fromString(String string) {
                return null;
            }
        });
        typeFilterBox.setCellFactory(listView -> createLocalizedFilterCell(this::formatTypeFilter));
        typeFilterBox.setButtonCell(createLocalizedFilterCell(this::formatTypeFilter));
        typeFilterBox.getItems().setAll(
                FILTER_ALL, CardType.VOCABULARY.name(), CardType.PHRASE.name(), CardType.GRAMMAR.name()
        );
        typeFilterBox.setValue(FILTER_ALL);

        levelFilterBox.setConverter(new StringConverter<>() {
            @Override
            public String toString(String code) {
                return formatLevelFilter(code);
            }

            @Override
            public String fromString(String string) {
                return null;
            }
        });
        levelFilterBox.setCellFactory(listView -> createLocalizedFilterCell(this::formatLevelFilter));
        levelFilterBox.setButtonCell(createLocalizedFilterCell(this::formatLevelFilter));
        levelFilterBox.getItems().setAll(
                FILTER_ALL, "N5", "N4", "N3", "N2", "N1", "A1", "A2", "B1", "B2", "C1", "C2", FILTER_CUSTOM
        );
        levelFilterBox.setValue(FILTER_ALL);

        statusFilterBox.setConverter(new StringConverter<>() {
            @Override
            public String toString(String code) {
                return formatStatusFilter(code);
            }

            @Override
            public String fromString(String string) {
                return null;
            }
        });
        statusFilterBox.setCellFactory(listView -> createLocalizedFilterCell(this::formatStatusFilter));
        statusFilterBox.setButtonCell(createLocalizedFilterCell(this::formatStatusFilter));
        statusFilterBox.getItems().setAll(FILTER_ALL, FILTER_ACTIVE, FILTER_SUSPENDED);
        statusFilterBox.setValue(FILTER_ALL);

        searchField.textProperty().addListener((obs, oldVal, newVal) -> loadCards());
        deckFilterBox.valueProperty().addListener((obs, oldVal, newVal) -> {
            if (!updatingDeckFilter) {
                loadCards();
            }
        });
        typeFilterBox.valueProperty().addListener((obs, oldVal, newVal) -> {
            if (!updatingDeckFilter) {
                loadCards();
            }
        });
        levelFilterBox.valueProperty().addListener((obs, oldVal, newVal) -> {
            if (!updatingDeckFilter) {
                loadCards();
            }
        });
        statusFilterBox.valueProperty().addListener((obs, oldVal, newVal) -> {
            if (!updatingDeckFilter) {
                loadCards();
            }
        });
        if (starredOnlyToggleButton != null) {
            starredOnlyToggleButton.selectedProperty().addListener((obs, oldVal, newVal) -> {
                updateStarredFilterGraphic(Boolean.TRUE.equals(newVal));
                if (!updatingDeckFilter) {
                    loadCards();
                }
            });
        }
        if (leechesOnlyToggleButton != null) {
            leechesOnlyToggleButton.selectedProperty().addListener((obs, oldVal, newVal) -> {
                if (!updatingDeckFilter) {
                    loadCards();
                }
            });
        }
    }

    private void updateStarredFilterGraphic(boolean selected) {
        if (starredOnlyToggleButton == null) {
            return;
        }
        starredOnlyToggleButton.setGraphic(selected
                ? VectorIconHelper.createIcon(Icon.STAR_SOLID, 13.0, "vector-icon-star-filled")
                : VectorIconHelper.createIcon(Icon.STAR, 13.0));
    }

    private void refreshFilterDisplays() {
        updatingDeckFilter = true;
        try {
            DeckFilterOption deckOption = deckFilterBox.getValue();
            deckFilterBox.setValue(null);
            deckFilterBox.setValue(deckOption);

            String typeVal = typeFilterBox.getValue();
            typeFilterBox.setValue(null);
            typeFilterBox.setValue(typeVal);

            String levelVal = levelFilterBox.getValue();
            levelFilterBox.setValue(null);
            levelFilterBox.setValue(levelVal);

            String statusVal = statusFilterBox.getValue();
            statusFilterBox.setValue(null);
            statusFilterBox.setValue(statusVal);
        } finally {
            updatingDeckFilter = false;
        }
    }

    private String formatDeckFilter(DeckFilterOption option) {
        if (option == null || option.deckId() == null) {
            return localizationManager.get("cards.filter.deck") + ": " + localizationManager.get("common.all");
        }
        return option.label();
    }

    private String formatTypeFilter(String code) {
        if (code == null || FILTER_ALL.equals(code)) {
            return localizationManager.get("cards.filter.type") + ": " + localizationManager.get("common.all");
        }
        return localizationManager.get("cardType." + code);
    }

    private String formatLevelFilter(String code) {
        if (code == null || FILTER_ALL.equals(code)) {
            return localizationManager.get("cards.filter.level") + ": " + localizationManager.get("common.all");
        }
        if (FILTER_CUSTOM.equals(code)) {
            return localizationManager.get("level.CUSTOM");
        }
        return code;
    }

    private String formatStatusFilter(String code) {
        if (code == null || FILTER_ALL.equals(code)) {
            return localizationManager.get("cards.filter.status") + ": " + localizationManager.get("common.all");
        }
        if (FILTER_ACTIVE.equals(code)) {
            return localizationManager.get("common.active");
        }
        if (FILTER_SUSPENDED.equals(code)) {
            return localizationManager.get("common.suspended");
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

    private void populateDeckFilter(List<Deck> decks) {
        updatingDeckFilter = true;
        try {
            Long previousDeckId = pendingDeckFilterId != null
                    ? pendingDeckFilterId
                    : (deckFilterBox.getValue() == null ? null : deckFilterBox.getValue().deckId());
            pendingDeckFilterId = null;
            List<DeckFilterOption> options = new ArrayList<>();
            options.add(new DeckFilterOption(null, localizationManager.get("common.all")));
            DeckFilterOption restored = options.getFirst();
            for (Deck deck : decks) {
                DeckFilterOption option = new DeckFilterOption(deck.id(), deck.title());
                options.add(option);
                if (previousDeckId != null && previousDeckId.equals(deck.id())) {
                    restored = option;
                }
            }
            deckFilterBox.setItems(FXCollections.observableArrayList(options));
            deckFilterBox.setValue(restored);
            if (pendingLeechesOnly) {
                pendingLeechesOnly = false;
                if (leechesOnlyToggleButton != null) {
                    leechesOnlyToggleButton.setSelected(true);
                }
                // Đặt bộ lọc trạng thái về Tất cả để hiện đủ cả thẻ khó nhớ đang hoạt động lẫn đã tạm ngưng
                statusFilterBox.setValue(FILTER_ALL);
            } else if (clearLeechesOnNextRefresh) {
                clearLeechesOnNextRefresh = false;
                if (leechesOnlyToggleButton != null) {
                    leechesOnlyToggleButton.setSelected(false);
                }
            }
        } finally {
            updatingDeckFilter = false;
        }
    }

    private void configureTable() {
        cardsTable.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        // Chuyển động giữa CONSTRAINED (ẩn tuyệt đối thanh cuộn ngang khi đủ rộng) và UNCONSTRAINED (khi kéo hẹp < 538px)
        unconstrainedTableMode = false;
        cardsTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_ALL_COLUMNS);
        termColumn.setMinWidth(TERM_MIN_WIDTH);
        readingColumn.setMinWidth(READING_MIN_WIDTH);
        meaningColumn.setMinWidth(MEANING_MIN_WIDTH);
        levelColumn.setMinWidth(LEVEL_MIN_WIDTH);
        statusColumn.setMinWidth(STATUS_MIN_WIDTH);
        cardsTable.widthProperty().addListener((obs, oldWidth, newWidth) -> syncTableResizePolicy());
        cardsTable.skinProperty().addListener((obs, oldSkin, newSkin) -> {
            verticalScrollBarListenerBound = false;
            if (newSkin != null) {
                Platform.runLater(this::syncTableResizePolicy);
            }
        });
        cardsTable.sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene != null) {
                Platform.runLater(this::syncTableResizePolicy);
            }
        });
        cardsTable.setRowFactory(table -> {
            TableRow<Card> row = new TableRow<>();
            SakuraHoverEffectHelper.installCellCursorGlow(row);
            return row;
        });

        termColumn.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().term()));
        // Hiển thị biểu tượng ngôi sao vàng sắc nét ngay trước thuật ngữ đối với các thẻ đã gắn sao
        termColumn.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setGraphic(null);
                    return;
                }
                setText(item);
                int rowIndex = getIndex();
                Card rowCard = (getTableView() != null
                        && rowIndex >= 0
                        && rowIndex < getTableView().getItems().size())
                        ? getTableView().getItems().get(rowIndex)
                        : null;
                if (rowCard != null && rowCard.starred()) {
                    setGraphic(VectorIconHelper.createIcon(Icon.STAR_SOLID, 13.0, "vector-icon-star-filled"));
                    setContentDisplay(ContentDisplay.LEFT);
                    setGraphicTextGap(6.0);
                } else {
                    setGraphic(null);
                }
            }
        });
        readingColumn.setCellValueFactory(cell -> new SimpleStringProperty(
                cell.getValue().reading() == null ? "" : cell.getValue().reading()));
        meaningColumn.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().meaning()));
        levelColumn.setCellValueFactory(cell -> new SimpleStringProperty(
                cell.getValue().level() == null ? "-" : cell.getValue().level().code()));
        statusColumn.setCellValueFactory(cell -> new SimpleStringProperty(
                localizationManager.get(cell.getValue().suspended() ? "common.suspended" : "common.active")));
        // Giữ nguyên văn bản trạng thái (Đang hoạt động / Tạm ngưng) và gắn thêm chip Khó nhớ khi thẻ bị gắn cờ leech
        statusColumn.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setGraphic(null);
                    return;
                }
                setText(item);
                int rowIndex = getIndex();
                Card rowCard = (getTableView() != null
                        && rowIndex >= 0
                        && rowIndex < getTableView().getItems().size())
                        ? getTableView().getItems().get(rowIndex)
                        : null;
                if (rowCard != null && rowCard.isLeech()) {
                    Label chip = new Label(localizationManager.get("leech.badge"));
                    chip.getStyleClass().add("badge-leech-compact");
                    setGraphic(chip);
                    setContentDisplay(ContentDisplay.RIGHT);
                    setGraphicTextGap(6.0);
                } else {
                    setGraphic(null);
                }
            }
        });

        cardsTable.getSelectionModel().getSelectedItems().addListener(
                (ListChangeListener<Card>) change -> updateSelectionState());
        cardsTable.getSelectionModel().selectedItemProperty().addListener((obs, oldCard, newCard) -> {
            if (newCard == null) {
                clearPreview();
            } else {
                loadCardPreview(newCard);
            }
        });
        syncTableResizePolicy();
        updateSelectionState();
    }

    /**
     * Đồng bộ chính sách co giãn cột của bảng thẻ theo chiều rộng khung nhìn thực tế:
     * trừ cả viền/đệm ngang lẫn độ rộng thanh cuộn dọc khi đang hiển thị.
     * Khi đủ rộng (>= 538px) dùng CONSTRAINED_RESIZE_POLICY_ALL_COLUMNS để JavaFX tự căn khít
     * và ẩn tuyệt đối thanh cuộn ngang; khi kéo hẹp hơn 538px sẽ chuyển sang
     * UNCONSTRAINED_RESIZE_POLICY với từng cột giữ đúng minWidth để bật thanh cuộn ngang mượt mà.
     */
    private void syncTableResizePolicy() {
        if (updatingResizePolicy) {
            return;
        }
        bindVerticalScrollBarListenerIfPresent();
        double tableWidth = cardsTable.getWidth();
        if (tableWidth <= 0.0) {
            return;
        }
        Insets insets = cardsTable.getInsets();
        double horizontalInsets = insets != null ? insets.getLeft() + insets.getRight() : 6.0;
        double verticalScrollBarWidth = measureVerticalScrollBarWidth();
        double availableWidth = tableWidth - horizontalInsets - verticalScrollBarWidth;

        updatingResizePolicy = true;
        try {
            if (!unconstrainedTableMode && availableWidth < TOTAL_MIN_TABLE_WIDTH - POLICY_HYSTERESIS_PX) {
                unconstrainedTableMode = true;
                cardsTable.setColumnResizePolicy(TableView.UNCONSTRAINED_RESIZE_POLICY);
                applyMinimumColumnWidths();
                cardsTable.requestLayout();
            } else if (unconstrainedTableMode && availableWidth >= TOTAL_MIN_TABLE_WIDTH + POLICY_HYSTERESIS_PX) {
                unconstrainedTableMode = false;
                cardsTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_ALL_COLUMNS);
                cardsTable.requestLayout();
            }
        } finally {
            updatingResizePolicy = false;
        }
    }

    // Lắng nghe thay đổi trạng thái hiển thị của thanh cuộn dọc để đồng bộ lại chính sách cột ngay lập tức
    private void bindVerticalScrollBarListenerIfPresent() {
        if (verticalScrollBarListenerBound) {
            return;
        }
        for (Node node : cardsTable.lookupAll(".scroll-bar")) {
            if (node instanceof ScrollBar scrollBar && scrollBar.getOrientation() == Orientation.VERTICAL) {
                verticalScrollBarListenerBound = true;
                scrollBar.visibleProperty().addListener((obs, oldVisible, newVisible) -> syncTableResizePolicy());
                scrollBar.widthProperty().addListener((obs, oldWidth, newWidth) -> syncTableResizePolicy());
                break;
            }
        }
    }

    // Đo độ rộng thực tế của thanh cuộn dọc khi đang hiển thị nhằm tránh tràn ngang và đè viền dòng đang chọn
    private double measureVerticalScrollBarWidth() {
        for (Node node : cardsTable.lookupAll(".scroll-bar")) {
            if (node instanceof ScrollBar scrollBar
                    && scrollBar.getOrientation() == Orientation.VERTICAL
                    && scrollBar.isVisible()) {
                double actualWidth = scrollBar.getWidth();
                if (actualWidth > 0.0) {
                    return actualWidth;
                }
                double prefWidth = scrollBar.prefWidth(-1);
                return prefWidth > 0.0 ? prefWidth : DEFAULT_VERTICAL_SCROLLBAR_WIDTH;
            }
        }
        return 0.0;
    }

    private void applyMinimumColumnWidths() {
        termColumn.setPrefWidth(TERM_MIN_WIDTH);
        readingColumn.setPrefWidth(READING_MIN_WIDTH);
        meaningColumn.setPrefWidth(MEANING_MIN_WIDTH);
        levelColumn.setPrefWidth(LEVEL_MIN_WIDTH);
        statusColumn.setPrefWidth(STATUS_MIN_WIDTH);
    }

    private void updateSelectionState() {
        List<Card> selectedItems = List.copyOf(cardsTable.getSelectionModel().getSelectedItems());
        int count = selectedItems.size();
        boolean multiSelected = count > 1;
        selectionCountLabel.setText(localizationManager.get("cards.selectionCount", count));
        selectionCountLabel.setVisible(multiSelected);
        selectionCountLabel.setManaged(multiSelected);

        editButton.setDisable(count != 1);
        toggleSuspendButton.setDisable(count == 0);
        deleteButton.setDisable(count == 0);

        boolean allSuspended = count > 0 && selectedItems.stream().allMatch(Card::suspended);
        toggleSuspendButton.setText(localizationManager.get(
                allSuspended ? "cards.action.activate" : "cards.action.suspend"));
        toggleSuspendButton.setGraphic(VectorIconHelper.createIcon(
                allSuspended ? Icon.CHECK : Icon.PAUSE, 14.0));

        updateStarActionControls(selectedItems);
        updateLeechActionControls(selectedItems);

        SakuraHoverEffectHelper.scheduleScrollPaneMinWidthSync(
                previewScrollPane, previewPane, PREVIEW_MIN_WIDTH_FLOOR);
    }

    private void updateLeechActionControls(List<Card> selectedItems) {
        if (leechActionBar == null || clearLeechButton == null) {
            return;
        }
        long leechCount = selectedItems.stream().filter(Card::isLeech).count();
        boolean hasLeech = leechCount > 0;
        leechActionBar.setVisible(hasLeech);
        leechActionBar.setManaged(hasLeech);
        clearLeechButton.setDisable(!hasLeech);
        if (hasLeech) {
            clearLeechButton.setText(leechCount == 1
                    ? localizationManager.get("leech.browser.clearAction")
                    : localizationManager.get("leech.browser.clearSelected", leechCount));
        }
    }

    private void updateStarActionControls(List<Card> selectedItems) {
        if (starCardButton == null) {
            return;
        }
        int count = selectedItems.size();
        starCardButton.setDisable(count == 0);
        starCardButton.getStyleClass().remove("card-star-action-active");

        if (count == 0) {
            starCardButton.setText(localizationManager.get("cards.starred.action.star"));
            starCardButton.setGraphic(VectorIconHelper.createIcon(Icon.STAR, 14.0));
            setBulkUnstarVisible(false, 0);
            return;
        }

        boolean allStarred = selectedItems.stream().allMatch(Card::starred);
        boolean anyStarred = selectedItems.stream().anyMatch(Card::starred);

        if (count == 1) {
            if (allStarred) {
                starCardButton.setText(localizationManager.get("cards.starred.action.unstar"));
                starCardButton.setGraphic(VectorIconHelper.createIcon(Icon.STAR_SOLID, 14.0, "vector-icon-star-filled"));
                starCardButton.getStyleClass().add("card-star-action-active");
            } else {
                starCardButton.setText(localizationManager.get("cards.starred.action.star"));
                starCardButton.setGraphic(VectorIconHelper.createIcon(Icon.STAR, 14.0));
            }
            setBulkUnstarVisible(false, 0);
            return;
        }

        if (allStarred) {
            starCardButton.setText(localizationManager.get("cards.starred.action.unstarSelected", count));
            starCardButton.setGraphic(VectorIconHelper.createIcon(Icon.STAR_SOLID, 14.0, "vector-icon-star-filled"));
            starCardButton.getStyleClass().add("card-star-action-active");
            setBulkUnstarVisible(false, 0);
        } else {
            starCardButton.setText(localizationManager.get("cards.starred.action.starSelected", count));
            starCardButton.setGraphic(VectorIconHelper.createIcon(Icon.STAR, 14.0));
            // Hiển thị thêm nút Bỏ gắn sao hàng loạt khi tập chọn có cả thẻ đã gắn sao và chưa gắn sao
            setBulkUnstarVisible(anyStarred, count);
        }
    }

    private void setBulkUnstarVisible(boolean visible, int selectedCount) {
        if (bulkUnstarButton == null) {
            return;
        }
        bulkUnstarButton.setVisible(visible);
        bulkUnstarButton.setManaged(visible);
        bulkUnstarButton.setDisable(!visible);
        if (visible) {
            bulkUnstarButton.setText(localizationManager.get("cards.starred.action.unstarSelected", selectedCount));
        }
    }

    private void loadCardPreview(Card card) {
        backgroundTaskExecutor.runAsync(() -> new CardDetails(
                card,
                cardService.getMeanings(card.id()),
                cardService.getExamples(card.id())
        ), this::renderPreview, this::showError);
    }

    private void renderPreview(CardDetails details) {
        Card card = details.card();
        previewEmptyLabel.setVisible(false);
        previewEmptyLabel.setManaged(false);
        previewContentBox.setVisible(true);
        previewContentBox.setManaged(true);
        previewContentBox.getChildren().clear();

        Label termLabel = new Label(card.term());
        termLabel.getStyleClass().add("screen-title");
        configureWrappingLabel(termLabel);
        SelectableTextHelper.makeSelectable(termLabel);

        FlowPane badges = new FlowPane(6, 6);
        Label typeBadge = new Label(localizationManager.get("cardType." + card.cardType().name()));
        typeBadge.getStyleClass().addAll("badge", "badge-accent");
        badges.getChildren().add(typeBadge);
        if (card.level() != null) {
            Label levelBadge = new Label(card.level().code());
            levelBadge.getStyleClass().add("badge");
            badges.getChildren().add(levelBadge);
        }
        Label statusBadge = new Label(localizationManager.get(
                card.suspended() ? "common.suspended" : "common.active"));
        statusBadge.getStyleClass().add(card.suspended() ? "badge-warning" : "badge");
        badges.getChildren().add(statusBadge);
        if (card.starred()) {
            Label starredBadge = new Label(localizationManager.get("cards.starred.badge"));
            starredBadge.setId("previewStarredBadge");
            starredBadge.getStyleClass().addAll("badge", "badge-starred");
            starredBadge.setGraphic(VectorIconHelper.createIcon(Icon.STAR_SOLID, 11.0, "vector-icon-star-filled"));
            badges.getChildren().add(starredBadge);
        }
        if (card.isLeech()) {
            Label leechBadge = new Label(localizationManager.get("leech.badge"));
            leechBadge.setId("previewLeechBadge");
            leechBadge.getStyleClass().addAll("badge", "badge-leech");
            badges.getChildren().add(leechBadge);
        }

        previewContentBox.getChildren().addAll(termLabel, badges);

        if (card.reading() != null && !card.reading().isBlank()) {
            Label readingLabel = new Label(card.reading());
            readingLabel.getStyleClass().add("section-title");
            configureWrappingLabel(readingLabel);
            SelectableTextHelper.makeSelectable(readingLabel);
            previewContentBox.getChildren().add(readingLabel);
        }

        Label meaningLabel = new Label(card.meaning());
        configureWrappingLabel(meaningLabel);
        SelectableTextHelper.makeSelectable(meaningLabel);
        previewContentBox.getChildren().add(meaningLabel);

        // Chỉ hiển thị dải chip chữ Hán khi đang ở chế độ tiếng Nhật (ẩn hoàn toàn trong chế độ tiếng Anh)
        boolean allowKanjiChips = appSettingsService == null
                || appSettingsService.getLearningLanguage() == TargetLanguage.JA;
        VBox kanjiChipSection = allowKanjiChips
                ? KanjiDetailDialog.createKanjiChipSection(
                        card.term(),
                        this::getWindow,
                        kanjiLookupService,
                        dictionaryLookupService,
                        radicalService,
                        ttsManager,
                        deckService,
                        cardService,
                        localizationManager,
                        themeManager,
                        backgroundTaskExecutor
                )
                : null;
        if (kanjiChipSection != null) {
            previewContentBox.getChildren().add(kanjiChipSection);
        }

        if (card.partOfSpeech() != null && !card.partOfSpeech().isBlank()) {
            previewContentBox.getChildren().add(createFieldRow(
                    localizationManager.get("cards.preview.partOfSpeech"), card.partOfSpeech()));
        }

        CardExtraData extra = CardExtraDataCodec.fromJson(card.extraData());
        if (!extra.isEmpty()) {
            previewContentBox.getChildren().add(new Separator());
            Label extraHeader = new Label(localizationManager.get("cards.preview.extraFields"));
            extraHeader.getStyleClass().add("section-title");
            configureWrappingLabel(extraHeader);
            previewContentBox.getChildren().add(extraHeader);

            addIfPresent("cardEditor.field.ja.furigana", extra.furigana());
            addIfPresent("cardEditor.field.ja.kanjiComponents", extra.kanjiComponents());
            addIfPresent("cardEditor.field.ja.onyomi", extra.onyomi());
            addIfPresent("cardEditor.field.ja.kunyomi", extra.kunyomi());
            addIfPresent("cardEditor.field.ja.pitchAccent", extra.pitchAccent());
            addIfPresent("cardEditor.field.en.ipa", extra.ipa());
            addIfPresent("cardEditor.field.en.collocations", extra.collocations());
            addIfPresent("cardEditor.field.en.register", extra.register());
            addIfPresent("cardEditor.field.grammar.pattern", extra.grammarPattern());
            addIfPresent("cardEditor.field.grammar.usage", extra.usageNotes());
            addIfPresent("cardEditor.field.grammar.formation", extra.formationRules());
            addIfPresent("cardEditor.field.grammar.relatedVocabulary", extra.relatedVocabulary());
        }

        if (!details.meanings().isEmpty()) {
            previewContentBox.getChildren().add(new Separator());
            Label meaningsHeader = new Label(localizationManager.get("cards.preview.meanings"));
            meaningsHeader.getStyleClass().add("section-title");
            configureWrappingLabel(meaningsHeader);
            previewContentBox.getChildren().add(meaningsHeader);
            for (CardMeaning meaning : details.meanings()) {
                Label item = new Label("[" + meaning.languageCode().getCode() + "] " + meaning.meaning());
                configureWrappingLabel(item);
                SelectableTextHelper.makeSelectable(item);
                previewContentBox.getChildren().add(item);
            }
        }

        if (!details.examples().isEmpty()) {
            previewContentBox.getChildren().add(new Separator());
            Label examplesHeader = new Label(localizationManager.get("cards.preview.examples"));
            examplesHeader.getStyleClass().add("section-title");
            configureWrappingLabel(examplesHeader);
            previewContentBox.getChildren().add(examplesHeader);
            for (CardExample example : details.examples()) {
                Label sentence = new Label(example.sentence());
                configureWrappingLabel(sentence);
                SelectableTextHelper.makeSelectable(sentence);
                previewContentBox.getChildren().add(sentence);
                if (example.translation() != null && !example.translation().isBlank()) {
                    Label translation = new Label("  - " + example.translation());
                    translation.getStyleClass().add("muted-label");
                    configureWrappingLabel(translation);
                    SelectableTextHelper.makeSelectable(translation);
                    previewContentBox.getChildren().add(translation);
                }
            }
        }

        if (card.notes() != null && !card.notes().isBlank()) {
            previewContentBox.getChildren().add(new Separator());
            previewContentBox.getChildren().add(createFieldRow(
                    localizationManager.get("cards.preview.notes"), card.notes()));
        }
        SakuraHoverEffectHelper.scheduleScrollPaneMinWidthSync(
                previewScrollPane, previewPane, PREVIEW_MIN_WIDTH_FLOOR);
    }

    private void addIfPresent(String labelKey, String value) {
        if (value != null && !value.isBlank()) {
            previewContentBox.getChildren().add(createFieldRow(localizationManager.get(labelKey), value));
        }
    }

    private VBox createFieldRow(String labelText, String valueText) {
        Label keyLabel = new Label(labelText);
        keyLabel.getStyleClass().add("muted-label");
        configureWrappingLabel(keyLabel);
        Label valueLabel = new Label(valueText);
        configureWrappingLabel(valueLabel);
        SelectableTextHelper.makeSelectable(valueLabel);
        return new VBox(2, keyLabel, valueLabel);
    }

    private static void configureWrappingLabel(Label label) {
        label.setWrapText(true);
        label.setMaxWidth(Double.MAX_VALUE);
        label.setMinHeight(Region.USE_PREF_SIZE);
    }

    private void clearPreview() {
        previewEmptyLabel.setVisible(true);
        previewEmptyLabel.setManaged(true);
        previewContentBox.setVisible(false);
        previewContentBox.setManaged(false);
        previewContentBox.getChildren().clear();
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

    private record DeckFilterOption(Long deckId, String label) {
    }

    private record CardDetails(Card card, List<CardMeaning> meanings, List<CardExample> examples) {
    }
}
