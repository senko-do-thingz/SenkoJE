package com.senkoje.presentation.view;

import com.senkoje.application.service.CardService;
import com.senkoje.application.service.DeckService;
import com.senkoje.application.service.DictionaryLookupService;
import com.senkoje.application.service.KanjiLookupService;
import com.senkoje.application.service.RadicalService;
import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.KanjiInfo;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.infrastructure.tts.TtsManager;
import com.senkoje.presentation.component.KanjiDetailPane;
import com.senkoje.presentation.component.KanjiDetailPane.PresentationMode;
import com.senkoje.presentation.component.KanjiStrokeOrderView;
import com.senkoje.presentation.controller.CardEditorDialog;
import com.senkoje.presentation.controller.DeckEditorDialog;
import com.senkoje.presentation.i18n.LocalizationManager;
import com.senkoje.presentation.theme.AppIconHelper;
import com.senkoje.presentation.theme.MotionHelper;
import com.senkoje.presentation.theme.SakuraHoverEffectHelper;
import com.senkoje.presentation.theme.SmoothScrollHelper;
import com.senkoje.presentation.theme.ThemeManager;
import com.senkoje.presentation.util.BackgroundTaskExecutor;
import com.senkoje.presentation.util.DialogHelper;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Hộp thoại tái sử dụng hiển thị thông tin chi tiết một chữ Hán (Kanji) song ngữ Việt/Anh,
 * ủy quyền toàn bộ giao diện cho thành phần dùng chung {@link KanjiDetailPane},
 * hỗ trợ mở nhiều cửa sổ song song (non-modal multi-window), Dark/Light Mode và dọn dẹp bộ lắng nghe khi đóng.
 */
public final class KanjiDetailDialog {

    public static final double DIALOG_PREF_WIDTH = 640.0;
    public static final double DIALOG_PREF_HEIGHT = 680.0;
    public static final double DIALOG_MIN_WIDTH = 480.0;
    public static final double DIALOG_MIN_HEIGHT = 460.0;
    public static final String DIALOG_PANE_STYLE_CLASS = "kanji-detail-dialog-pane";

    private static final Logger LOGGER = LoggerFactory.getLogger(KanjiDetailDialog.class);
    private static final double CASCADE_OFFSET_PX = 28.0;
    private static final Color DARK_CANVAS_FILL = Color.web("#12101B");
    private static final Color LIGHT_CANVAS_FILL = Color.web("#FAF7FB");
    private static final Map<String, KanjiDialogHandle> OPEN_DIALOGS = new LinkedHashMap<>();

    private KanjiDetailDialog() {
    }

    /**
     * Mở hộp thoại chi tiết chữ Hán cho một ký tự Kanji cụ thể.
     */
    public static void show(
            Window owner,
            String kanjiChar,
            KanjiLookupService kanjiLookupService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor
    ) {
        show(owner, kanjiChar, kanjiLookupService, localizationManager, themeManager, backgroundTaskExecutor, null);
    }

    /**
     * Mở cửa sổ chi tiết chữ Hán ở chế độ không khóa cửa sổ chính (non-modal multi-window).
     */
    public static void show(
            Window owner,
            String kanjiChar,
            KanjiLookupService kanjiLookupService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            DictionaryLookupService dictionaryLookupService
    ) {
        show(owner, kanjiChar, kanjiLookupService, localizationManager, themeManager,
                backgroundTaskExecutor, dictionaryLookupService, null, null);
    }

    /**
     * Mở cửa sổ chi tiết chữ Hán kèm chip bộ thủ Khang Hi hai chiều và phát âm TTS.
     */
    public static void show(
            Window owner,
            String kanjiChar,
            KanjiLookupService kanjiLookupService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            DictionaryLookupService dictionaryLookupService,
            RadicalService radicalService,
            TtsManager ttsManager
    ) {
        show(owner, kanjiChar, kanjiLookupService, localizationManager, themeManager,
                backgroundTaskExecutor, dictionaryLookupService, radicalService, ttsManager, null, null);
    }

    /**
     * Mở cửa sổ chi tiết chữ Hán đầy đủ tính năng: thứ tự nét, bảng luyện viết, chip bộ thủ hai chiều,
     * nút Thêm vào bộ thẻ FSRS-6 và hàng từ vựng ví dụ tương tác có TTS.
     */
    public static void show(
            Window owner,
            String kanjiChar,
            KanjiLookupService kanjiLookupService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            DictionaryLookupService dictionaryLookupService,
            RadicalService radicalService,
            TtsManager ttsManager,
            DeckService deckService,
            CardService cardService
    ) {
        if (kanjiChar == null || kanjiChar.isBlank()) {
            return;
        }
        String trimmedKanji = kanjiChar.trim();
        KanjiDialogHandle existing = OPEN_DIALOGS.get(trimmedKanji);
        if (existing != null && existing.dialog().isShowing()) {
            bringDialogToFront(existing.dialog());
            return;
        }
        OPEN_DIALOGS.remove(trimmedKanji);

        int cascadeIndex = OPEN_DIALOGS.size();
        Window anchorWindow = findLastOpenWindow(owner);

        KanjiDialogHandle handle = createDialog(
                owner,
                trimmedKanji,
                kanjiLookupService,
                localizationManager,
                themeManager,
                backgroundTaskExecutor,
                dictionaryLookupService,
                radicalService,
                ttsManager,
                deckService,
                cardService
        );
        if (handle == null) {
            return;
        }

        OPEN_DIALOGS.put(trimmedKanji, handle);
        if (cascadeIndex > 0) {
            applyCascadePosition(handle.dialog(), anchorWindow, cascadeIndex);
        }
        handle.dialog().show();
    }

    /**
     * Trả về số lượng cửa sổ chi tiết chữ Hán đang mở đồng thời.
     */
    public static int getOpenDialogCount() {
        return OPEN_DIALOGS.size();
    }

    /**
     * Tra cứu thực thể cửa sổ chi tiết chữ Hán đang mở theo ký tự Kanji.
     */
    public static Optional<KanjiDialogHandle> getOpenDialog(String kanjiChar) {
        if (kanjiChar == null || kanjiChar.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(OPEN_DIALOGS.get(kanjiChar.trim()));
    }

    /**
     * Đóng sạch toàn bộ cửa sổ chi tiết chữ Hán đang mở khi thoát ứng dụng hoặc dọn dẹp kiểm thử.
     */
    public static void closeAllOpenDialogs() {
        List<KanjiDialogHandle> snapshot = new ArrayList<>(OPEN_DIALOGS.values());
        OPEN_DIALOGS.clear();
        for (KanjiDialogHandle handle : snapshot) {
            if (handle.content().root() instanceof KanjiDetailPane pane) {
                pane.dispose();
            } else {
                handle.content().strokeOrderView().stopAnimation();
            }
            if (handle.dialog().isShowing()) {
                handle.dialog().close();
            }
        }
    }

    /**
     * Khởi tạo hộp thoại chi tiết chữ Hán hoàn chỉnh có hỗ trợ thay đổi kích thước và cuộn dọc.
     */
    public static KanjiDialogHandle createDialog(
            Window owner,
            String kanjiChar,
            KanjiLookupService kanjiLookupService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor
    ) {
        return createDialog(
                owner, kanjiChar, kanjiLookupService, localizationManager, themeManager, backgroundTaskExecutor, null);
    }

    /**
     * Khởi tạo hộp thoại chi tiết chữ Hán kèm dịch vụ từ điển ngoại tuyến tùy chọn để hiển thị từ vựng ví dụ.
     */
    public static KanjiDialogHandle createDialog(
            Window owner,
            String kanjiChar,
            KanjiLookupService kanjiLookupService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            DictionaryLookupService dictionaryLookupService
    ) {
        return createDialog(
                owner, kanjiChar, kanjiLookupService, localizationManager, themeManager,
                backgroundTaskExecutor, dictionaryLookupService, null, null);
    }

    /**
     * Khởi tạo hộp thoại chi tiết chữ Hán kèm dịch vụ từ điển, bộ thủ Khang Hi và TTS tùy chọn.
     */
    public static KanjiDialogHandle createDialog(
            Window owner,
            String kanjiChar,
            KanjiLookupService kanjiLookupService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            DictionaryLookupService dictionaryLookupService,
            RadicalService radicalService,
            TtsManager ttsManager
    ) {
        return createDialog(
                owner, kanjiChar, kanjiLookupService, localizationManager, themeManager,
                backgroundTaskExecutor, dictionaryLookupService, radicalService, ttsManager, null, null);
    }

    /**
     * Khởi tạo hộp thoại chi tiết chữ Hán đầy đủ tính năng lưu thẻ và liên kết hai chiều.
     */
    public static KanjiDialogHandle createDialog(
            Window owner,
            String kanjiChar,
            KanjiLookupService kanjiLookupService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            DictionaryLookupService dictionaryLookupService,
            RadicalService radicalService,
            TtsManager ttsManager,
            DeckService deckService,
            CardService cardService
    ) {
        Objects.requireNonNull(kanjiLookupService, "kanjiLookupService must not be null");
        Objects.requireNonNull(localizationManager, "localizationManager must not be null");
        Objects.requireNonNull(themeManager, "themeManager must not be null");
        Objects.requireNonNull(backgroundTaskExecutor, "backgroundTaskExecutor must not be null");

        if (kanjiChar == null || kanjiChar.isBlank()) {
            return null;
        }
        String trimmedKanji = kanjiChar.trim();

        Dialog<Void> dialog = new Dialog<>();
        dialog.setTitle(localizationManager.get("kanji.dialog.title", trimmedKanji));
        dialog.setResizable(true);
        dialog.initModality(Modality.NONE);

        DialogPane dialogPane = dialog.getDialogPane();
        if (!dialogPane.getStyleClass().contains(DIALOG_PANE_STYLE_CLASS)) {
            dialogPane.getStyleClass().add(DIALOG_PANE_STYLE_CLASS);
        }
        themeManager.applyTheme(dialogPane);

        Runnable syncSceneAndIcons = () -> {
            Scene dialogScene = dialogPane.getScene();
            if (dialogScene != null) {
                dialogScene.setFill(resolveThemeCanvasFill(themeManager));
                if (dialogScene.getWindow() instanceof Stage stage) {
                    AppIconHelper.applyAppIcons(stage);
                }
            }
        };
        dialogPane.sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene != null) {
                newScene.setFill(resolveThemeCanvasFill(themeManager));
                newScene.windowProperty().addListener((wObs, oldWin, newWin) -> {
                    if (newWin instanceof Stage stage) {
                        AppIconHelper.applyAppIcons(stage);
                    }
                });
                syncSceneAndIcons.run();
            }
        });
        syncSceneAndIcons.run();

        ButtonType closeType = new ButtonType(
                localizationManager.get("common.close"), ButtonBar.ButtonData.CANCEL_CLOSE);
        dialogPane.getButtonTypes().setAll(closeType);

        KanjiInspectorContent content = buildContent(
                trimmedKanji,
                kanjiLookupService,
                localizationManager,
                backgroundTaskExecutor,
                dictionaryLookupService,
                radicalService,
                themeManager,
                ttsManager,
                deckService,
                cardService
        );

        ScrollPane scrollPane = new ScrollPane(content.root());
        scrollPane.setFitToWidth(true);
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scrollPane.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        scrollPane.getStyleClass().add("kanji-dialog-scroll");

        dialogPane.setContent(scrollPane);
        SakuraHoverEffectHelper.installCursorGlowInSubtree(
                content.root(), "secondary-button", "kanji-step-frame", "kanji-chip");
        MotionHelper.installSmoothDropdownsInSubtree(dialogPane);
        SmoothScrollHelper.installInSubtree(dialogPane);
        dialogPane.setPrefWidth(DIALOG_PREF_WIDTH);
        dialogPane.setPrefHeight(DIALOG_PREF_HEIGHT);
        dialogPane.setMinWidth(DIALOG_MIN_WIDTH);
        dialogPane.setMinHeight(DIALOG_MIN_HEIGHT);

        KanjiDialogHandle handle = new KanjiDialogHandle(dialog, scrollPane, content);

        ChangeListener<String> themeListener = (obs, oldTheme, newTheme) -> {
            themeManager.applyTheme(dialogPane);
            syncSceneAndIcons.run();
            SakuraHoverEffectHelper.resetAllTrackedGlows();
        };
        ChangeListener<Locale> localeListener = (obs, oldLocale, newLocale) ->
                dialog.setTitle(localizationManager.get("kanji.dialog.title", trimmedKanji));
        themeManager.themeProperty().addListener(themeListener);
        localizationManager.localeProperty().addListener(localeListener);

        dialog.setOnShowing(event -> syncSceneAndIcons.run());
        dialog.setOnShown(event -> {
            syncSceneAndIcons.run();
            MotionHelper.animateDialogOpen(dialogPane);
        });
        dialog.setOnHidden(event -> {
            if (content.root() instanceof KanjiDetailPane pane) {
                pane.dispose();
            } else {
                content.strokeOrderView().stopAnimation();
            }
            themeManager.themeProperty().removeListener(themeListener);
            localizationManager.localeProperty().removeListener(localeListener);
            OPEN_DIALOGS.remove(trimmedKanji, handle);
        });
        return handle;
    }

    /**
     * Xây dựng khối nội dung chi tiết chữ Hán bằng {@link KanjiDetailPane} và kích hoạt tra cứu nền ngay lập tức.
     */
    public static KanjiInspectorContent buildContent(
            String kanjiChar,
            KanjiLookupService kanjiLookupService,
            LocalizationManager localizationManager,
            BackgroundTaskExecutor backgroundTaskExecutor
    ) {
        return buildContent(kanjiChar, kanjiLookupService, localizationManager, backgroundTaskExecutor, null);
    }

    /**
     * Xây dựng khối nội dung chi tiết chữ Hán kèm danh sách từ vựng ví dụ từ DictionaryLookupService (tùy chọn).
     */
    public static KanjiInspectorContent buildContent(
            String kanjiChar,
            KanjiLookupService kanjiLookupService,
            LocalizationManager localizationManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            DictionaryLookupService dictionaryLookupService
    ) {
        return buildContent(
                kanjiChar, kanjiLookupService, localizationManager, backgroundTaskExecutor,
                dictionaryLookupService, null, null, null);
    }

    /**
     * Xây dựng khối nội dung chi tiết chữ Hán kèm danh sách từ vựng ví dụ và liên kết bộ thủ Khang Hi.
     */
    public static KanjiInspectorContent buildContent(
            String kanjiChar,
            KanjiLookupService kanjiLookupService,
            LocalizationManager localizationManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            DictionaryLookupService dictionaryLookupService,
            RadicalService radicalService,
            ThemeManager themeManager,
            TtsManager ttsManager
    ) {
        return buildContent(
                kanjiChar, kanjiLookupService, localizationManager, backgroundTaskExecutor,
                dictionaryLookupService, radicalService, themeManager, ttsManager, null, null);
    }

    /**
     * Xây dựng khối nội dung chi tiết chữ Hán đầy đủ tính năng thông qua thành phần dùng chung {@link KanjiDetailPane}.
     */
    public static KanjiInspectorContent buildContent(
            String kanjiChar,
            KanjiLookupService kanjiLookupService,
            LocalizationManager localizationManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            DictionaryLookupService dictionaryLookupService,
            RadicalService radicalService,
            ThemeManager themeManager,
            TtsManager ttsManager,
            DeckService deckService,
            CardService cardService
    ) {
        Objects.requireNonNull(kanjiLookupService, "kanjiLookupService must not be null");
        Objects.requireNonNull(localizationManager, "localizationManager must not be null");
        Objects.requireNonNull(backgroundTaskExecutor, "backgroundTaskExecutor must not be null");

        String trimmedKanji = kanjiChar == null ? "" : kanjiChar.trim();
        KanjiDetailPane[] paneHolder = new KanjiDetailPane[1];

        Consumer<KanjiInfo> addToDeckCallback = (deckService != null && cardService != null)
                ? info -> {
                    CardEditorDialog.CardPrefillData prefill = buildKanjiCardPrefill(info, localizationManager);
                    backgroundTaskExecutor.runAsync(
                            deckService::listAllDecks,
                            decks -> {
                                KanjiDetailPane pane = paneHolder[0];
                                Window owner = (pane == null || pane.getScene() == null)
                                        ? null : pane.getScene().getWindow();
                                openAddKanjiCardDialog(
                                        owner,
                                        decks,
                                        prefill,
                                        deckService,
                                        cardService,
                                        localizationManager,
                                        themeManager,
                                        backgroundTaskExecutor,
                                        pane == null ? null : pane.getStatusMessageLabel()
                                );
                            },
                            err -> {
                                LOGGER.warn("Failed to load decks for KanjiDetailDialog Add-to-Deck", err);
                                if (paneHolder[0] != null) {
                                    paneHolder[0].showStatusMessage(
                                            localizationManager.get("dictionary.status.saveFailed"));
                                }
                            }
                    );
                }
                : null;

        KanjiDetailPane pane = new KanjiDetailPane(
                PresentationMode.DIALOG,
                kanjiLookupService,
                dictionaryLookupService,
                radicalService,
                ttsManager,
                deckService,
                cardService,
                localizationManager,
                themeManager,
                backgroundTaskExecutor,
                () -> {
                    KanjiDetailPane p = paneHolder[0];
                    return (p == null || p.getScene() == null) ? null : p.getScene().getWindow();
                },
                null,
                addToDeckCallback,
                otherKanji -> {
                    KanjiDetailPane p = paneHolder[0];
                    Window ownerWin = (p == null || p.getScene() == null) ? null : p.getScene().getWindow();
                    show(ownerWin, otherKanji, kanjiLookupService, localizationManager,
                            themeManager, backgroundTaskExecutor, dictionaryLookupService,
                            radicalService, ttsManager, deckService, cardService);
                },
                null,
                null,
                null
        );
        paneHolder[0] = pane;
        pane.loadKanjiAsync(trimmedKanji);

        return new KanjiInspectorContent(
                pane,
                pane.getHeroLabel(),
                pane.getSourceBadge(),
                pane.getStrokesBadge(),
                pane.getJlptBadge(),
                pane.getHanVietBadge(),
                pane.getStrokeOrderView(),
                pane.getRadicalsValueLabel(),
                pane.getOnyomiValueLabel(),
                pane.getKunyomiValueLabel(),
                pane.getMeaningsValueLabel(),
                pane.getToggleEnglishButton(),
                pane.getEnglishMeaningsValueLabel(),
                pane.getFetchOnlineButton(),
                pane.getDetailsBox(),
                pane.getStatusMessageLabel()
        );
    }

    /**
     * Tạo khối dải chip chữ Hán có thể nhấp để tra cứu chi tiết từng ký tự Kanji trong một chuỗi tiếng Nhật.
     */
    public static VBox createKanjiChipSection(
            String sourceText,
            Supplier<Window> ownerSupplier,
            KanjiLookupService kanjiLookupService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor
    ) {
        return createKanjiChipSection(
                sourceText,
                ownerSupplier,
                kanjiLookupService,
                null,
                localizationManager,
                themeManager,
                backgroundTaskExecutor
        );
    }

    /**
     * Tạo khối dải chip chữ Hán có thể nhấp để tra cứu chi tiết từng ký tự Kanji kèm danh sách từ vựng ví dụ.
     */
    public static VBox createKanjiChipSection(
            String sourceText,
            Supplier<Window> ownerSupplier,
            KanjiLookupService kanjiLookupService,
            DictionaryLookupService dictionaryLookupService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor
    ) {
        return createKanjiChipSection(
                sourceText,
                ownerSupplier,
                kanjiLookupService,
                dictionaryLookupService,
                null,
                null,
                null,
                null,
                localizationManager,
                themeManager,
                backgroundTaskExecutor
        );
    }

    /**
     * Tạo khối dải chip chữ Hán đầy đủ tính năng (từ vựng ví dụ có TTS, liên kết bộ thủ Khang Hi
     * và nút Thêm vào bộ thẻ FSRS-6 khi được truyền dịch vụ tương ứng).
     */
    public static VBox createKanjiChipSection(
            String sourceText,
            Supplier<Window> ownerSupplier,
            KanjiLookupService kanjiLookupService,
            DictionaryLookupService dictionaryLookupService,
            RadicalService radicalService,
            TtsManager ttsManager,
            DeckService deckService,
            CardService cardService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor
    ) {
        if (kanjiLookupService == null || sourceText == null || sourceText.isBlank()) {
            return null;
        }
        List<String> kanjiChars = KanjiLookupService.extractUniqueKanji(sourceText);
        if (kanjiChars.isEmpty()) {
            return null;
        }

        VBox sectionBox = new VBox(8);
        sectionBox.getStyleClass().add("study-detail-block");

        Label heading = new Label(localizationManager.get("kanji.chips.heading"));
        heading.getStyleClass().add("study-detail-heading");
        heading.setWrapText(true);
        heading.setMaxWidth(Double.MAX_VALUE);
        heading.setMinHeight(Region.USE_PREF_SIZE);

        FlowPane chipsPane = new FlowPane(8, 8);
        chipsPane.setAlignment(Pos.CENTER_LEFT);
        for (String kanji : kanjiChars) {
            Button chip = new Button(kanji);
            chip.getStyleClass().add("kanji-chip");
            chip.setTooltip(new Tooltip(localizationManager.get("kanji.chips.tooltip", kanji)));
            chip.setOnAction(event -> show(
                    ownerSupplier == null ? null : ownerSupplier.get(),
                    kanji,
                    kanjiLookupService,
                    localizationManager,
                    themeManager,
                    backgroundTaskExecutor,
                    dictionaryLookupService,
                    radicalService,
                    ttsManager,
                    deckService,
                    cardService
            ));
            chipsPane.getChildren().add(chip);
        }

        sectionBox.getChildren().addAll(heading, chipsPane);
        return sectionBox;
    }

    /**
     * Xây dựng dữ liệu điền sẵn {@link CardEditorDialog.CardPrefillData} từ một bản ghi {@link KanjiInfo},
     * dùng chung giữa {@link KanjiDetailDialog} và {@link com.senkoje.presentation.controller.DictionaryController}.
     */
    public static CardEditorDialog.CardPrefillData buildKanjiCardPrefill(
            KanjiInfo info,
            LocalizationManager localizationManager
    ) {
        Objects.requireNonNull(info, "info must not be null");
        boolean viLocale = localizationManager != null
                && "vi".equalsIgnoreCase(localizationManager.getCurrentLanguage());
        List<String> readings = new ArrayList<>();
        readings.addAll(info.onyomi());
        readings.addAll(info.kunyomi());
        String reading = String.join(", ", readings);
        String viMeaning = String.join("; ", info.meaningsVi());
        String enMeaning = String.join("; ", info.meanings());
        String meaning = viLocale
                ? (!viMeaning.isBlank() ? viMeaning : enMeaning)
                : enMeaning;
        String level = info.jlptLevel() != null ? "N" + info.jlptLevel() : "";
        return new CardEditorDialog.CardPrefillData(
                TargetLanguage.JA,
                CardType.VOCABULARY,
                info.kanji(),
                reading,
                meaning,
                "Kanji",
                "",
                level,
                List.of()
        );
    }

    private static void openAddKanjiCardDialog(
            Window owner,
            List<Deck> availableDecks,
            CardEditorDialog.CardPrefillData prefill,
            DeckService deckService,
            CardService cardService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            Label statusMessageLabel
    ) {
        Optional<CardEditorDialog.CardFormData> formOpt = CardEditorDialog.showForNewCard(
                owner,
                availableDecks,
                prefill,
                () -> {
                    Optional<DeckEditorDialog.DeckFormData> deckForm = DeckEditorDialog.showAndWait(
                            owner, null, localizationManager, themeManager);
                    if (deckForm.isEmpty()) {
                        return Optional.empty();
                    }
                    DeckEditorDialog.DeckFormData df = deckForm.get();
                    try {
                        return Optional.of(deckService.createDeck(
                                df.title(), df.targetLanguage(), df.definitionLanguage(),
                                df.level(), df.description()));
                    } catch (RuntimeException exception) {
                        DialogHelper.showError(owner, exception.getMessage(), localizationManager, themeManager);
                        return Optional.empty();
                    }
                },
                localizationManager,
                themeManager
        );
        formOpt.ifPresent(form -> backgroundTaskExecutor.runAsync(
                () -> {
                    cardService.createCard(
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
                    );
                    return deckService.getDeck(form.deckId()).map(Deck::title).orElse("#" + form.deckId());
                },
                deckTitle -> {
                    if (statusMessageLabel != null) {
                        statusMessageLabel.setText(localizationManager.get(
                                "dictionary.status.cardSaved", form.term(), deckTitle));
                        statusMessageLabel.setVisible(true);
                        statusMessageLabel.setManaged(true);
                    }
                },
                error -> {
                    LOGGER.warn("Failed to save Kanji card '{}' from KanjiDetailDialog", form.term(), error);
                    if (statusMessageLabel != null) {
                        statusMessageLabel.setText(localizationManager.get("dictionary.status.saveFailed"));
                        statusMessageLabel.setVisible(true);
                        statusMessageLabel.setManaged(true);
                    }
                }
        ));
    }

    private static Color resolveThemeCanvasFill(ThemeManager themeManager) {
        return themeManager != null && "light".equalsIgnoreCase(themeManager.getCurrentTheme())
                ? LIGHT_CANVAS_FILL
                : DARK_CANVAS_FILL;
    }

    private static void bringDialogToFront(Dialog<Void> dialog) {
        if (dialog == null || dialog.getDialogPane() == null || dialog.getDialogPane().getScene() == null) {
            return;
        }
        Window window = dialog.getDialogPane().getScene().getWindow();
        if (window instanceof Stage stage) {
            if (stage.isIconified()) {
                stage.setIconified(false);
            }
            stage.toFront();
            stage.requestFocus();
        } else if (window != null) {
            window.requestFocus();
        }
    }

    private static Window findLastOpenWindow(Window fallbackOwner) {
        Window latest = null;
        for (KanjiDialogHandle handle : OPEN_DIALOGS.values()) {
            if (handle.dialog().isShowing()
                    && handle.dialog().getDialogPane() != null
                    && handle.dialog().getDialogPane().getScene() != null) {
                latest = handle.dialog().getDialogPane().getScene().getWindow();
            }
        }
        return latest != null ? latest : fallbackOwner;
    }

    private static void applyCascadePosition(Dialog<Void> dialog, Window anchorWindow, int cascadeIndex) {
        Rectangle2D bounds = Screen.getPrimary().getVisualBounds();
        double baseX = anchorWindow != null && !Double.isNaN(anchorWindow.getX())
                ? anchorWindow.getX() + CASCADE_OFFSET_PX
                : bounds.getMinX() + 80.0 + (cascadeIndex * CASCADE_OFFSET_PX);
        double baseY = anchorWindow != null && !Double.isNaN(anchorWindow.getY())
                ? anchorWindow.getY() + CASCADE_OFFSET_PX
                : bounds.getMinY() + 60.0 + (cascadeIndex * CASCADE_OFFSET_PX);

        double maxX = Math.max(bounds.getMinX(), bounds.getMaxX() - DIALOG_PREF_WIDTH);
        double maxY = Math.max(bounds.getMinY(), bounds.getMaxY() - DIALOG_PREF_HEIGHT);
        double clampedX = Math.max(bounds.getMinX() + 16.0, Math.min(baseX, maxX));
        double clampedY = Math.max(bounds.getMinY() + 16.0, Math.min(baseY, maxY));

        dialog.setX(clampedX);
        dialog.setY(clampedY);
    }

    /**
     * Bản ghi gói các thành phần chính của nội dung hộp thoại Kanji phục vụ kiểm thử tự động.
     */
    public record KanjiInspectorContent(
            VBox root,
            Label heroLabel,
            Label sourceBadge,
            Label strokesBadge,
            Label jlptBadge,
            Label hanVietBadge,
            KanjiStrokeOrderView strokeOrderView,
            Label radicalsValue,
            Label onyomiValue,
            Label kunyomiValue,
            Label meaningsValue,
            ToggleButton toggleEnglishButton,
            Label englishMeaningsValue,
            Button fetchOnlineButton,
            VBox detailsBox,
            Label statusMessageLabel
    ) {
    }

    /**
     * Bản ghi gói thực thể Dialog, ScrollPane và nội dung chi tiết Kanji phục vụ hiển thị và kiểm thử.
     */
    public record KanjiDialogHandle(
            Dialog<Void> dialog,
            ScrollPane scrollPane,
            KanjiInspectorContent content
    ) {
    }
}
