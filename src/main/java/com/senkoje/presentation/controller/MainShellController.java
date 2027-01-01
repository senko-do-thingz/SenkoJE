package com.senkoje.presentation.controller;

import com.senkoje.app.ApplicationContainer;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.practice.PracticeMode;
import com.senkoje.presentation.controller.study.FreeFlashcardController;
import com.senkoje.presentation.i18n.LocalizationManager;
import com.senkoje.presentation.navigation.NavigationSection;
import com.senkoje.presentation.navigation.RefreshableView;
import com.senkoje.presentation.theme.AppIconHelper;
import com.senkoje.presentation.theme.MotionHelper;
import com.senkoje.presentation.theme.SakuraHoverEffectHelper;
import com.senkoje.presentation.theme.SmoothScrollHelper;
import com.senkoje.presentation.theme.VectorIconHelper;
import com.senkoje.presentation.theme.VectorIconHelper.Icon;
import java.io.IOException;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import javafx.beans.binding.Bindings;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.Parent;
import javafx.scene.shape.Circle;

/**
 * Bộ điều khiển khung ứng dụng chính theo ngôn ngữ thiết kế Hanami Studio,
 * hỗ trợ thanh điều hướng thu gọn mượt mà bằng biểu tượng vector và hiệu ứng chuyển màn hình.
 */
public class MainShellController {

    private static final double EXPANDED_SIDEBAR_WIDTH = 232.0;
    private static final double COLLAPSED_SIDEBAR_WIDTH = 72.0;

    private final ApplicationContainer container;
    private final LocalizationManager localizationManager;

    private final BooleanProperty sidebarCollapsed = new SimpleBooleanProperty(false);
    private final ObjectProperty<NavigationSection> activeSection = new SimpleObjectProperty<>();
    private final Map<NavigationSection, Button> navigationButtons = new EnumMap<>(NavigationSection.class);
    private final Map<NavigationSection, LoadedView> loadedViews = new EnumMap<>(NavigationSection.class);

    @FXML
    private BorderPane rootPane;

    @FXML
    private VBox sidebarPane;

    @FXML
    private VBox brandBox;

    @FXML
    private ImageView brandLogoImageView;

    @FXML
    private Label brandLabel;

    @FXML
    private Label versionPillLabel;

    @FXML
    private Button toggleSidebarButton;

    @FXML
    private Button navDashboardButton;

    @FXML
    private Button navStatisticsButton;

    @FXML
    private Button navDecksButton;

    @FXML
    private Button navStudyButton;

    @FXML
    private Button navReadingButton;

    @FXML
    private Button navDictionaryButton;

    @FXML
    private Button navRadicalsButton;

    @FXML
    private Button navLibraryButton;

    @FXML
    private Button navCardsButton;

    @FXML
    private Button navImportExportButton;

    @FXML
    private Button navSettingsButton;

    @FXML
    private StackPane navLayerHost;

    @FXML
    private Region sidebarHoverPill;

    @FXML
    private StackPane contentHost;

    private Region cursorAmbientAura;

    /**
     * Khởi tạo bộ điều khiển khung chính với bộ chứa phụ thuộc của ứng dụng.
     *
     * @param container bộ chứa dịch vụ và cấu hình ứng dụng
     */
    public MainShellController(ApplicationContainer container) {
        this.container = Objects.requireNonNull(container, "container must not be null");
        this.localizationManager = container.getLocalizationManager();
    }

    @FXML
    private void initialize() {
        localizationManager.bind(brandLabel, "app.title");
        if (versionPillLabel != null) {
            localizationManager.bind(versionPillLabel, "app.versionBadge");
        }
        if (brandLogoImageView != null) {
            Image sidebarLogo = AppIconHelper.loadSidebarLogo();
            if (sidebarLogo != null) {
                brandLogoImageView.setImage(sidebarLogo);
            }
            // Bo tròn huy hiệu logo 36x36 theo phong cách Hanami Studio
            Circle clip = new Circle(18.0, 18.0, 18.0);
            brandLogoImageView.setClip(clip);
        }

        navigationButtons.put(NavigationSection.DASHBOARD, navDashboardButton);
        navigationButtons.put(NavigationSection.STATISTICS, navStatisticsButton);
        navigationButtons.put(NavigationSection.DECKS, navDecksButton);
        navigationButtons.put(NavigationSection.STUDY, navStudyButton);
        navigationButtons.put(NavigationSection.READING_SANDBOX, navReadingButton);
        navigationButtons.put(NavigationSection.DICTIONARY, navDictionaryButton);
        navigationButtons.put(NavigationSection.RADICALS, navRadicalsButton);
        navigationButtons.put(NavigationSection.LIBRARY, navLibraryButton);
        navigationButtons.put(NavigationSection.CARD_BROWSER, navCardsButton);
        navigationButtons.put(NavigationSection.IMPORT_EXPORT, navImportExportButton);
        navigationButtons.put(NavigationSection.SETTINGS, navSettingsButton);

        configureNavigationIcons();
        configureSidebarBindings();
        SakuraHoverEffectHelper.bindThemeReset(container.getThemeManager());
        if (navLayerHost != null && sidebarHoverPill != null) {
            SakuraHoverEffectHelper.installSidebarHoverPill(
                    navLayerHost, sidebarHoverPill, List.copyOf(navigationButtons.values()));
        }
        cursorAmbientAura = SakuraHoverEffectHelper.installWorkspaceAmbientAura(contentHost);
        // Tự động làm mới toàn bộ màn hình đã nạp và cập nhật hiển thị mục 214 Bộ thủ khi đổi ngôn ngữ học
        applyLearningLanguageNavigationVisibility(container.getAppSettingsService().getLearningLanguage());
        container.getAppSettingsService().addLearningLanguageListener(
                lang -> javafx.application.Platform.runLater(() -> {
                    applyLearningLanguageNavigationVisibility(lang);
                    refreshAllLoadedViews();
                }));
        navigateTo(NavigationSection.DASHBOARD);
    }

    /**
     * Chuyển đổi trạng thái mở rộng hoặc thu gọn thanh điều hướng bên trái kèm hiệu ứng trượt mượt.
     */
    @FXML
    public void handleToggleSidebar() {
        boolean nextCollapsed = !sidebarCollapsed.get();
        sidebarCollapsed.set(nextCollapsed);
        applySidebarCollapsedState(nextCollapsed, true);
    }

    @FXML
    private void handleNavigateDashboard() {
        navigateTo(NavigationSection.DASHBOARD);
    }

    @FXML
    private void handleNavigateStatistics() {
        navigateTo(NavigationSection.STATISTICS);
    }

    @FXML
    private void handleNavigateDecks() {
        navigateTo(NavigationSection.DECKS);
    }

    @FXML
    private void handleNavigateStudy() {
        navigateTo(NavigationSection.STUDY);
    }

    @FXML
    private void handleNavigateReading() {
        navigateTo(NavigationSection.READING_SANDBOX);
    }

    @FXML
    private void handleNavigateDictionary() {
        navigateTo(NavigationSection.DICTIONARY);
    }

    @FXML
    private void handleNavigateRadicals() {
        navigateTo(NavigationSection.RADICALS);
    }

    @FXML
    private void handleNavigateLibrary() {
        navigateTo(NavigationSection.LIBRARY);
    }

    @FXML
    private void handleNavigateCards() {
        navigateTo(NavigationSection.CARD_BROWSER);
    }

    @FXML
    private void handleNavigateImportExport() {
        navigateTo(NavigationSection.IMPORT_EXPORT);
    }

    @FXML
    private void handleNavigateSettings() {
        navigateTo(NavigationSection.SETTINGS);
    }

    /**
     * Điều hướng đến một khu vực chức năng trong khung chính, áp dụng hiệu ứng chuyển cảnh và làm mới dữ liệu.
     * Khi rời khỏi Không gian ôn tập, sẽ kiểm tra xác nhận thoát phiên học an toàn (Hợp đồng 5).
     *
     * @param section mục điều hướng cần mở
     */
    public void navigateTo(NavigationSection section) {
        Objects.requireNonNull(section, "section must not be null");
        NavigationSection previous = activeSection.get();
        if (previous == NavigationSection.STUDY && section != NavigationSection.STUDY) {
            if (!requestCloseActiveSession()) {
                return;
            }
        }
        // Hủy an toàn tiến trình tối ưu hóa FSRS-6 đang chạy nếu người dùng rời màn hình Cài đặt
        if (previous == NavigationSection.SETTINGS && section != NavigationSection.SETTINGS) {
            cancelPendingSettingsOptimization();
        }
        LoadedView view = loadedViews.computeIfAbsent(section, this::loadSectionView);
        ensureLearnModeRegistered(view);
        ensureMatchModeRegistered(view);
        ensureConjugationModeRegistered(view);
        ensureListeningModeRegistered(view);
        if (cursorAmbientAura != null) {
            contentHost.getChildren().setAll(cursorAmbientAura, view.node());
        } else {
            contentHost.getChildren().setAll(view.node());
        }
        activeSection.set(section);
        updateActiveButtonStyles(section);
        SakuraHoverEffectHelper.fadeOutSidebarPill(sidebarHoverPill, false);

        if (previous != null && previous != section) {
            MotionHelper.animateScreenEnter(view.node());
        } else {
            MotionHelper.cancelAndReset(view.node());
        }

        ensureTestModeRegistered(view);
        if (view.controller() instanceof RefreshableView refreshable) {
            refreshable.refresh();
        }
        switch (section) {
            case STUDY, LIBRARY, DICTIONARY, RADICALS, READING_SANDBOX, SETTINGS, DECKS ->
                    container.getTtsManager().warmUpAsync();
            default -> { }
        }
    }

    /**
     * Yêu cầu đóng phiên học đang hoạt động trong Không gian ôn tập (nếu có) trước khi điều hướng
     * hoặc đóng cửa sổ ứng dụng.
     *
     * @return true nếu được phép đóng hoặc không có phiên đang chạy; false nếu người dùng hủy bỏ
     */
    public boolean requestCloseActiveSession() {
        cancelPendingSettingsOptimization();
        LoadedView studyView = loadedViews.get(NavigationSection.STUDY);
        if (studyView != null && studyView.controller() instanceof StudyWorkspaceController studyController) {
            return studyController.requestCloseActiveSession();
        }
        return true;
    }

    private void cancelPendingSettingsOptimization() {
        LoadedView settingsView = loadedViews.get(NavigationSection.SETTINGS);
        if (settingsView != null && settingsView.controller() instanceof SettingsController settingsController) {
            settingsController.cancelPendingOptimization();
        }
    }

    private void ensureLearnModeRegistered(LoadedView view) {
        if (view == null || !(view.controller() instanceof StudyWorkspaceController studyController)) {
            return;
        }
        if (studyController.isPracticeModeRegistered(PracticeMode.LEARN)) {
            return;
        }
        studyController.registerPracticeMode(PracticeMode.LEARN, (request, onReturnToLauncher) -> {
            com.senkoje.presentation.controller.study.LearnModeController learnController =
                    new com.senkoje.presentation.controller.study.LearnModeController(
                            container.getPracticeSessionService(),
                            container.getDeckService(),
                            container.getCardService(),
                            container.getAppSettingsService(),
                            container.getTtsManager(),
                            container.getKanjiLookupService(),
                            container.getDictionaryLookupService(),
                            container.getRadicalService(),
                            localizationManager,
                            container.getThemeManager(),
                            container.getBackgroundTaskExecutor(),
                            container.getClock(),
                            onReturnToLauncher
                    );
            loadFxml("/fxml/study-learn-pane.fxml", learnController);
            learnController.startSession(request);
            return learnController;
        });
    }

    private void ensureMatchModeRegistered(LoadedView view) {
        if (view == null || !(view.controller() instanceof StudyWorkspaceController studyController)) {
            return;
        }
        if (studyController.isPracticeModeRegistered(PracticeMode.MATCH)) {
            return;
        }
        // Đăng ký bộ khởi chạy Chế độ Ghép cặp tính giờ vào bộ định tuyến Không gian ôn tập
        studyController.registerPracticeMode(PracticeMode.MATCH, (request, onReturnToLauncher) -> {
            com.senkoje.presentation.controller.study.MatchModeController matchController =
                    new com.senkoje.presentation.controller.study.MatchModeController(
                            container.getPracticeSessionService(),
                            container.getDeckService(),
                            localizationManager,
                            container.getThemeManager(),
                            container.getBackgroundTaskExecutor(),
                            container.getClock(),
                            onReturnToLauncher
                    );
            loadFxml("/fxml/study-match-pane.fxml", matchController);
            matchController.startSession(request);
            return matchController;
        });
    }

    private void ensureListeningModeRegistered(LoadedView view) {
        if (view == null || !(view.controller() instanceof StudyWorkspaceController studyController)) {
            return;
        }
        if (studyController.isPracticeModeRegistered(PracticeMode.LISTENING)) {
            return;
        }
        // Đăng ký bộ khởi chạy Chế độ Luyện nghe câu (JA và EN) vào bộ định tuyến Không gian ôn tập
        studyController.registerPracticeMode(PracticeMode.LISTENING, (request, onReturnToLauncher) -> {
            com.senkoje.presentation.controller.study.SentenceListeningController listeningController =
                    new com.senkoje.presentation.controller.study.SentenceListeningController(
                            container.getPracticeSessionService(),
                            container.getDeckService(),
                            container.getAppSettingsService(),
                            container.getTtsManager(),
                            container.getJapaneseTokenizerService(),
                            localizationManager,
                            container.getThemeManager(),
                            container.getBackgroundTaskExecutor(),
                            container.getClock(),
                            onReturnToLauncher,
                            () -> navigateTo(NavigationSection.SETTINGS)
                    );
            loadFxml("/fxml/study-listening-pane.fxml", listeningController);
            listeningController.initializeForLaunch(request);
            return listeningController;
        });
    }

    /**
     * Chuyển đến Không gian ôn tập và bắt đầu ngay phiên học FSRS-6 cho bộ thẻ được chọn.
     *
     * @param deckId mã bộ thẻ cần ôn tập
     */
    public void openStudyForDeck(long deckId) {
        openStudyForDeck(Long.valueOf(deckId), null);
    }

    /**
     * Chuyển đến Không gian ôn tập và liên kết sâu vào một bộ thẻ theo chế độ FSRS-6 hoặc chế độ luyện tập chỉ định.
     *
     * @param deckId mã bộ thẻ cần học (có thể null với các chế độ hỗ trợ toàn bộ bộ thẻ)
     * @param mode chế độ luyện tập mong muốn (null để mở chế độ ôn tập FSRS-6)
     */
    public void openStudyForDeck(Long deckId, PracticeMode mode) {
        navigateTo(NavigationSection.STUDY);
        LoadedView studyView = loadedViews.get(NavigationSection.STUDY);
        if (studyView != null && studyView.controller() instanceof StudyWorkspaceController studyController) {
            studyController.openStudyForDeck(deckId, mode);
        }
    }

    /**
     * Mở màn hình Chi tiết bộ thẻ (Deck Detail Hub) cho một bộ thẻ cụ thể,
     * giữ nổi bật mục Thư viện bộ thẻ trên thanh điều hướng và hỗ trợ quay lại danh sách bộ thẻ.
     *
     * @param deckId mã bộ thẻ cần mở màn hình chi tiết
     */
    public void openDeckDetail(long deckId) {
        NavigationSection previous = activeSection.get();
        if (previous == NavigationSection.STUDY && !requestCloseActiveSession()) {
            return;
        }
        LoadedView detailView = (LoadedView) contentHost.getProperties().computeIfAbsent(
                "senko.deckDetailView",
                key -> {
                    DeckDetailController detailController = new DeckDetailController(
                            container.getDeckService(),
                            container.getCardService(),
                            container.getPracticeSessionService(),
                            container.getAppSettingsService(),
                            container.getTtsManager(),
                            localizationManager,
                            container.getThemeManager(),
                            container.getBackgroundTaskExecutor(),
                            () -> navigateTo(NavigationSection.DECKS),
                            this::openStudyForDeck
                    );
                    LoadedView loaded = loadFxml("/fxml/deck-detail-view.fxml", detailController);
                    detailController.setOnNavigateSettings(() -> navigateTo(NavigationSection.SETTINGS));
                    detailController.setOnOpenDeckLeeches(this::openCardBrowserForDeckLeeches);
                    // Gắn ô khởi chạy thứ 5 (Ghép cặp tính giờ) và ô thứ 6 (Luyện nghe câu cho cả JA và EN)
                    detailController.registerExtraModeTile(
                            PracticeMode.MATCH,
                            "practice.match.deckTile.title",
                            "practice.match.deckTile.subtitle",
                            Icon.SHUFFLE,
                            "vector-icon-amber",
                            "kpi-icon-amber"
                    );
                    // Gắn ô khởi chạy Luyện chia thể (chỉ hiển thị cho bộ thẻ tiếng Nhật JA)
                    detailController.registerExtraModeTile(
                            PracticeMode.CONJUGATION,
                            "deckDetail.mode.conjugation.title",
                            "deckDetail.mode.conjugation.subtitle",
                            Icon.EDIT,
                            "vector-icon-cyan",
                            "kpi-icon-cyan",
                            true
                    );
                    // Gắn ô khởi chạy Luyện nghe câu (hiển thị cho cả bộ thẻ tiếng Nhật JA và tiếng Anh EN)
                    detailController.registerExtraModeTile(
                            PracticeMode.LISTENING,
                            "listening.deckTile.title",
                            "listening.deckTile.subtitle",
                            Icon.SPEAKER,
                            "vector-icon-blue",
                            "kpi-icon-blue",
                            false
                    );
                    return loaded;
                }
        );
        if (cursorAmbientAura != null) {
            contentHost.getChildren().setAll(cursorAmbientAura, detailView.node());
        } else {
            contentHost.getChildren().setAll(detailView.node());
        }
        activeSection.set(NavigationSection.DECKS);
        updateActiveButtonStyles(NavigationSection.DECKS);
        SakuraHoverEffectHelper.fadeOutSidebarPill(sidebarHoverPill, false);
        MotionHelper.animateScreenEnter(detailView.node());
        if (detailView.controller() instanceof DeckDetailController detailController) {
            detailController.openDeck(deckId);
        }
    }

    /**
     * Trả về bộ điều khiển Không gian ôn tập nếu màn hình này đã được nạp.
     *
     * @return bộ điều khiển StudyWorkspaceController hoặc null nếu chưa nạp
     */
    public StudyWorkspaceController getStudyWorkspaceController() {
        LoadedView studyView = loadedViews.get(NavigationSection.STUDY);
        if (studyView != null && studyView.controller() instanceof StudyWorkspaceController studyController) {
            return studyController;
        }
        return null;
    }

    /**
     * Điều hướng sang Trình duyệt thẻ và lọc sẵn theo một bộ thẻ cụ thể.
     *
     * @param deckId mã bộ thẻ cần duyệt thẻ
     */
    public void openCardBrowserForDeck(long deckId) {
        navigateTo(NavigationSection.CARD_BROWSER);
        LoadedView browserView = loadedViews.get(NavigationSection.CARD_BROWSER);
        if (browserView != null && browserView.controller() instanceof CardBrowserController browserController) {
            browserController.selectDeckFilter(deckId);
        }
    }

    /**
     * Điều hướng sang Trình duyệt thẻ và lọc sẵn các thẻ khó nhớ thuộc một bộ thẻ cụ thể.
     *
     * @param deckId mã bộ thẻ cần xem danh sách thẻ khó nhớ
     */
    public void openCardBrowserForDeckLeeches(long deckId) {
        navigateTo(NavigationSection.CARD_BROWSER);
        LoadedView browserView = loadedViews.get(NavigationSection.CARD_BROWSER);
        if (browserView != null && browserView.controller() instanceof CardBrowserController browserController) {
            browserController.selectDeckLeechFilter(deckId);
        }
    }

    private void registerFreeFlashcardsMode(StudyWorkspaceController studyController) {
        studyController.registerPracticeMode(PracticeMode.FREE_FLASHCARD, (request, onReturnToLauncher) -> {
            FreeFlashcardController freeFlashcardController = new FreeFlashcardController(
                    container.getPracticeSessionService(),
                    container.getDeckService(),
                    container.getCardService(),
                    container.getTtsManager(),
                    container.getKanjiLookupService(),
                    container.getDictionaryLookupService(),
                    container.getRadicalService(),
                    container.getFuriganaSegmentBuilder(),
                    localizationManager,
                    container.getThemeManager(),
                    container.getBackgroundTaskExecutor(),
                    container.getClock(),
                    onReturnToLauncher,
                    () -> studyController.isPracticeModeRegistered(PracticeMode.LEARN),
                    deckId -> studyController.openStudyForDeck(deckId, PracticeMode.LEARN)
            );
            loadFxml("/fxml/study-free-flashcard-pane.fxml", freeFlashcardController);
            freeFlashcardController.startSession(request);
            return freeFlashcardController;
        });
    }

    /**
     * Thuộc tính chỉ đọc cho biết thanh bên đang thu gọn hay mở rộng.
     *
     * @return thuộc tính trạng thái thu gọn
     */
    public ReadOnlyBooleanProperty sidebarCollapsedProperty() {
        return sidebarCollapsed;
    }

    /**
     * Thuộc tính chỉ đọc đại diện cho mục điều hướng đang được hiển thị.
     *
     * @return thuộc tính mục điều hướng hiện tại
     */
    public ReadOnlyObjectProperty<NavigationSection> activeSectionProperty() {
        return activeSection;
    }

    /**
     * Lấy mục điều hướng đang được hiển thị.
     *
     * @return mục điều hướng hiện tại
     */
    public NavigationSection getActiveSection() {
        return activeSection.get();
    }

    /**
     * Kiểm tra thanh điều hướng bên trái đang ở trạng thái thu gọn hay không.
     *
     * @return true nếu thanh bên đang thu gọn
     */
    public boolean isSidebarCollapsed() {
        return sidebarCollapsed.get();
    }

    private void configureNavigationIcons() {
        setNavIcon(NavigationSection.DASHBOARD, Icon.DASHBOARD);
        setNavIcon(NavigationSection.STATISTICS, Icon.STATISTICS);
        setNavIcon(NavigationSection.DECKS, Icon.DECKS);
        setNavIcon(NavigationSection.STUDY, Icon.STUDY);
        setNavIcon(NavigationSection.READING_SANDBOX, Icon.READING);
        setNavIcon(NavigationSection.DICTIONARY, Icon.DICTIONARY);
        setNavIcon(NavigationSection.RADICALS, Icon.RADICALS);
        setNavIcon(NavigationSection.LIBRARY, Icon.LIBRARY);
        setNavIcon(NavigationSection.CARD_BROWSER, Icon.CARD_BROWSER);
        setNavIcon(NavigationSection.IMPORT_EXPORT, Icon.IMPORT_EXPORT);
        setNavIcon(NavigationSection.SETTINGS, Icon.SETTINGS);
    }

    private void setNavIcon(NavigationSection section, Icon icon) {
        Button button = navigationButtons.get(section);
        if (button != null) {
            button.setGraphic(VectorIconHelper.createIcon(icon, 16.0));
            button.setContentDisplay(ContentDisplay.LEFT);
            MotionHelper.installTactileFeedback(button);
        }
    }

    private void configureSidebarBindings() {
        Tooltip toggleTooltip = new Tooltip();
        toggleTooltip.textProperty().bind(Bindings.createStringBinding(
                () -> localizationManager.get(sidebarCollapsed.get() ? "nav.expand" : "nav.collapse"),
                sidebarCollapsed,
                localizationManager.localeProperty()
        ));
        toggleSidebarButton.setTooltip(toggleTooltip);
        toggleSidebarButton.setText("");
        toggleSidebarButton.setGraphic(VectorIconHelper.createIcon(Icon.CHEVRON_LEFT, 15.0));

        for (Map.Entry<NavigationSection, Button> entry : navigationButtons.entrySet()) {
            NavigationSection section = entry.getKey();
            Button button = entry.getValue();
            button.textProperty().bind(Bindings.createStringBinding(
                    () -> sidebarCollapsed.get()
                            ? section.getCompactCode()
                            : localizationManager.get(section.getLabelKey()),
                    sidebarCollapsed,
                    localizationManager.localeProperty()
            ));
            Tooltip tooltip = new Tooltip();
            localizationManager.bindTooltip(tooltip, section.getLabelKey());
            button.setTooltip(tooltip);
        }

        applySidebarCollapsedState(false, false);
    }

    private void applySidebarCollapsedState(boolean collapsed, boolean animated) {
        double targetWidth = collapsed ? COLLAPSED_SIDEBAR_WIDTH : EXPANDED_SIDEBAR_WIDTH;
        SakuraHoverEffectHelper.fadeOutSidebarPill(sidebarHoverPill, false);
        toggleSidebarButton.setGraphic(VectorIconHelper.createIcon(
                collapsed ? Icon.CHEVRON_RIGHT : Icon.CHEVRON_LEFT, 15.0));

        if (brandLogoImageView != null) {
            brandLogoImageView.setVisible(!collapsed);
            brandLogoImageView.setManaged(!collapsed);
        }
        brandBox.setVisible(!collapsed);
        brandBox.setManaged(!collapsed);

        for (Button button : navigationButtons.values()) {
            button.setContentDisplay(collapsed ? ContentDisplay.GRAPHIC_ONLY : ContentDisplay.LEFT);
            button.getStyleClass().remove("nav-button-collapsed");
            if (collapsed) {
                button.getStyleClass().add("nav-button-collapsed");
            }
        }

        if (animated) {
            MotionHelper.animateSidebarWidth(sidebarPane, targetWidth, null);
        } else {
            sidebarPane.setPrefWidth(targetWidth);
            sidebarPane.setMinWidth(targetWidth);
            sidebarPane.setMaxWidth(targetWidth);
        }
    }

    private void updateActiveButtonStyles(NavigationSection current) {
        for (Map.Entry<NavigationSection, Button> entry : navigationButtons.entrySet()) {
            Button button = entry.getValue();
            button.getStyleClass().remove("nav-button-active");
            if (entry.getKey() == current) {
                button.getStyleClass().add("nav-button-active");
            }
        }
    }

    private void applyLearningLanguageNavigationVisibility(TargetLanguage learningLanguage) {
        boolean showJapaneseOnly = learningLanguage != TargetLanguage.EN;
        if (navRadicalsButton != null) {
            navRadicalsButton.setVisible(showJapaneseOnly);
            navRadicalsButton.setManaged(showJapaneseOnly);
        }
        if (!showJapaneseOnly && activeSection.get() == NavigationSection.RADICALS) {
            navigateTo(NavigationSection.DASHBOARD);
        }
    }

    private void refreshAllLoadedViews() {
        for (LoadedView view : loadedViews.values()) {
            if (view != null && view.controller() instanceof RefreshableView refreshable) {
                refreshable.refresh();
            }
        }
    }

    private LoadedView loadSectionView(NavigationSection section) {
        return switch (section) {
            case DASHBOARD -> {
                DashboardController dashboardController = new DashboardController(
                        container.getAnalyticsService(),
                        localizationManager,
                        container.getBackgroundTaskExecutor(),
                        container.getClock().getZone(),
                        () -> navigateTo(NavigationSection.DECKS),
                        () -> navigateTo(NavigationSection.STUDY)
                );
                dashboardController.setAppSettingsService(container.getAppSettingsService());
                yield loadFxml("/fxml/dashboard-view.fxml", dashboardController);
            }
            case STATISTICS -> {
                StatisticsController statisticsController = new StatisticsController(
                        container.getStatisticsService(),
                        container.getDeckService(),
                        container.getAppSettingsService(),
                        localizationManager,
                        container.getBackgroundTaskExecutor(),
                        container.getClock()
                );
                yield loadFxml("/fxml/statistics-view.fxml", statisticsController);
            }
            case DECKS -> {
                DeckLibraryController deckLibraryController = new DeckLibraryController(
                        container.getDeckService(),
                        container.getCardService(),
                        container.getReviewStateRepository(),
                        localizationManager,
                        container.getThemeManager(),
                        container.getBackgroundTaskExecutor(),
                        container.getClock(),
                        this::openStudyForDeck
                );
                deckLibraryController.setAppSettingsService(container.getAppSettingsService());
                deckLibraryController.setFolderService(container.getFolderService());
                deckLibraryController.setOpenDeckDetailHandler(this::openDeckDetail);
                yield loadFxml("/fxml/deck-library-view.fxml", deckLibraryController);
            }
            case STUDY -> {
                StudyWorkspaceController studyController = new StudyWorkspaceController(
                        container.getStudySessionService(),
                        container.getDeckService(),
                        container.getAppSettingsService(),
                        container.getTtsManager(),
                        container.getKanjiLookupService(),
                        localizationManager,
                        container.getThemeManager(),
                        container.getBackgroundTaskExecutor(),
                        () -> navigateTo(NavigationSection.DASHBOARD)
                );
                studyController.setDictionaryLookupService(container.getDictionaryLookupService());
                studyController.setRadicalService(container.getRadicalService());
                studyController.setCardService(container.getCardService());
                studyController.setOnNavigateSettings(() -> navigateTo(NavigationSection.SETTINGS));
                registerFreeFlashcardsMode(studyController);
                yield loadFxml("/fxml/study-workspace-view.fxml", studyController);
            }
            case READING_SANDBOX -> {
                ReadingSandboxController readingController = new ReadingSandboxController(
                        container.getJapaneseTokenizerService(),
                        container.getFuriganaSegmentBuilder(),
                        container.getEnglishTextTokenizer(),
                        container.getDeckService(),
                        container.getCardService(),
                        container.getTtsManager(),
                        container.getKanjiLookupService(),
                        localizationManager,
                        container.getThemeManager(),
                        container.getBackgroundTaskExecutor()
                );
                readingController.setDictionaryLookupService(container.getDictionaryLookupService());
                readingController.setRadicalService(container.getRadicalService());
                readingController.setAppSettingsService(container.getAppSettingsService());
                yield loadFxml("/fxml/reading-sandbox-view.fxml", readingController);
            }
            case DICTIONARY -> {
                DictionaryController dictionaryController = new DictionaryController(
                        container.getDictionaryLookupService(),
                        container.getKanjiLookupService(),
                        container.getDeckService(),
                        container.getCardService(),
                        container.getTtsManager(),
                        localizationManager,
                        container.getThemeManager(),
                        container.getBackgroundTaskExecutor()
                );
                dictionaryController.setAppSettingsService(container.getAppSettingsService());
                dictionaryController.setRadicalService(container.getRadicalService());
                yield loadFxml("/fxml/dictionary-view.fxml", dictionaryController);
            }
            case RADICALS -> {
                RadicalsController radicalsController = new RadicalsController(
                        container.getRadicalService(),
                        container.getKanjiLookupService(),
                        container.getDeckService(),
                        container.getCardService(),
                        localizationManager,
                        container.getThemeManager(),
                        container.getBackgroundTaskExecutor()
                );
                radicalsController.setDictionaryLookupService(container.getDictionaryLookupService());
                radicalsController.setTtsManager(container.getTtsManager());
                yield loadFxml("/fxml/radicals-view.fxml", radicalsController);
            }
            case LIBRARY -> {
                CurriculumLibraryController libraryController = new CurriculumLibraryController(
                        container.getCurriculumLibraryService(),
                        container.getKanjiLookupService(),
                        container.getDeckService(),
                        container.getCardService(),
                        container.getTtsManager(),
                        localizationManager,
                        container.getThemeManager(),
                        container.getBackgroundTaskExecutor(),
                        this::openStudyForDeck
                );
                libraryController.setDictionaryLookupService(container.getDictionaryLookupService());
                libraryController.setRadicalService(container.getRadicalService());
                libraryController.setOpenBrowserHandler(this::openCardBrowserForDeck);
                libraryController.setReviewStateRepository(container.getReviewStateRepository());
                libraryController.setAppSettingsService(container.getAppSettingsService());
                libraryController.setSentenceGeneratorService(container.getSentenceGeneratorService());
                yield loadFxml("/fxml/curriculum-library-view.fxml", libraryController);
            }
            case CARD_BROWSER -> {
                CardBrowserController cardBrowserController = new CardBrowserController(
                        container.getDeckService(),
                        container.getCardService(),
                        container.getKanjiLookupService(),
                        localizationManager,
                        container.getThemeManager(),
                        container.getBackgroundTaskExecutor()
                );
                cardBrowserController.setDictionaryLookupService(container.getDictionaryLookupService());
                cardBrowserController.setRadicalService(container.getRadicalService());
                cardBrowserController.setTtsManager(container.getTtsManager());
                cardBrowserController.setAppSettingsService(container.getAppSettingsService());
                yield loadFxml("/fxml/card-browser-view.fxml", cardBrowserController);
            }
            case IMPORT_EXPORT -> {
                ImportExportController importExportController = new ImportExportController(
                        container.getDeckService(),
                        container.getCardService(),
                        container.getDeckRepository(),
                        container.getCardRepository(),
                        container.getDeckJsonExporter(),
                        container.getVocabularyCsvExporter(),
                        container.getDeckJsonImporter(),
                        container.getVocabularyCsvImporter(),
                        container.getAtomicDeckImporter(),
                        container.getAnkiApkgImporter(),
                        container.getSqliteBackupService(),
                        localizationManager,
                        container.getThemeManager(),
                        container.getBackgroundTaskExecutor()
                );
                // Xóa bộ đệm bộ lập lịch FSRS-6 ngay sau khi phục hồi bản sao lưu SQLite thành công
                importExportController.setOnDatabaseRestored(container.getFsrsSchedulerProvider()::invalidateAll);
                yield loadFxml("/fxml/import-export-view.fxml", importExportController);
            }
            case SETTINGS -> loadFxml("/fxml/settings-view.fxml", new SettingsController(
                    container.getAppSettingsService(),
                    container.getTtsManager(),
                    container.getFsrsOptimizationService(),
                    localizationManager,
                    container.getThemeManager(),
                    container.getBackgroundTaskExecutor(),
                    container.getConnectionManager().getDatabasePath()
            ));
        };
    }

    /**
     * Nạp tệp FXML với bộ điều khiển đã tiêm phụ thuộc thông qua constructor injection.
     *
     * @param fxmlPath đường dẫn tài nguyên FXML trong classpath
     * @param controller thể hiện bộ điều khiển cần gắn vào FXML
     * @return bản ghi gồm Node giao diện và bộ điều khiển tương ứng
     */
    protected LoadedView loadFxml(String fxmlPath, Object controller) {
        FXMLLoader loader = new FXMLLoader(getClass().getResource(fxmlPath));
        loader.setControllerFactory(type -> controller);
        try {
            Node root = loader.load();
            if (root instanceof Parent parentRoot) {
                SakuraHoverEffectHelper.installCursorGlowInSubtree(
                        parentRoot,
                        "metric-card",
                        "card-panel",
                        "focus-card",
                        "session-row-card",
                        "deck-bento-card",
                        "dictionary-list-card",
                        "library-pack-card",
                        "kanji-chip",
                        "secondary-button",
                        "study-rate-button"
                );
                MotionHelper.installSmoothDropdownsInSubtree(parentRoot);
                SmoothScrollHelper.installInSubtree(parentRoot);
            }
            return new LoadedView(root, controller);
        } catch (IOException exception) {
            throw new IllegalStateException("Failed to load FXML view: " + fxmlPath, exception);
        }
    }

    /**
     * Trả về bộ chứa ứng dụng để các màn hình con sử dụng khi cần.
     *
     * @return bộ chứa ứng dụng
     */
    protected ApplicationContainer getContainer() {
        return container;
    }

    protected record LoadedView(Node node, Object controller) {
    }

    private void ensureTestModeRegistered(LoadedView view) {
        if (view == null
                || !(view.controller() instanceof StudyWorkspaceController studyController)
                || studyController.isPracticeModeRegistered(PracticeMode.TEST)) {
            return;
        }
        // Đăng ký bộ khởi chạy Chế độ Kiểm tra tùy chỉnh vào bộ định tuyến Không gian ôn tập
        studyController.registerPracticeMode(PracticeMode.TEST, (request, onReturnToLauncher) -> {
            com.senkoje.presentation.controller.study.TestModeController controller =
                    new com.senkoje.presentation.controller.study.TestModeController(
                            container.getPracticeSessionService(),
                            container.getDeckService(),
                            container.getCardService(),
                            container.getAppSettingsService(),
                            container.getTtsManager(),
                            container.getKanjiLookupService(),
                            container.getDictionaryLookupService(),
                            container.getRadicalService(),
                            localizationManager,
                            container.getThemeManager(),
                            container.getBackgroundTaskExecutor(),
                            container.getClock(),
                            onReturnToLauncher,
                            deckId -> openStudyForDeck(deckId, PracticeMode.LEARN),
                            () -> studyController.isPracticeModeRegistered(PracticeMode.LEARN)
                    );
            loadFxml("/fxml/study-test-pane.fxml", controller);
            controller.initializeForLaunch(request);
            return controller;
        });
    }

    private void ensureConjugationModeRegistered(LoadedView view) {
        if (view == null
                || !(view.controller() instanceof StudyWorkspaceController studyController)
                || studyController.isPracticeModeRegistered(PracticeMode.CONJUGATION)) {
            return;
        }
        // Đăng ký bộ khởi chạy Chế độ Luyện chia thể tiếng Nhật vào bộ định tuyến Không gian ôn tập
        studyController.registerPracticeMode(PracticeMode.CONJUGATION, (request, onReturnToLauncher) -> {
            com.senkoje.presentation.controller.study.ConjugationDrillController controller =
                    new com.senkoje.presentation.controller.study.ConjugationDrillController(
                            container.getPracticeSessionService(),
                            container.getDeckService(),
                            container.getAppSettingsService(),
                            container.getTtsManager(),
                            container.getWordClassResolver(),
                            container.getFuriganaSegmentBuilder(),
                            localizationManager,
                            container.getThemeManager(),
                            container.getBackgroundTaskExecutor(),
                            container.getClock(),
                            onReturnToLauncher
                    );
            loadFxml("/fxml/study-conjugation-pane.fxml", controller);
            controller.initializeForLaunch(request);
            return controller;
        });
    }
}
