package com.senkoje.presentation.view;

import com.senkoje.application.service.CardService;
import com.senkoje.application.service.DeckService;
import com.senkoje.application.service.DictionaryLookupService;
import com.senkoje.application.service.KanjiLookupService;
import com.senkoje.application.service.RadicalService;
import com.senkoje.application.service.RadicalService.RadicalItem;
import com.senkoje.domain.model.CardExample;
import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.DefinitionLanguage;
import com.senkoje.domain.model.KangxiRadical;
import com.senkoje.domain.model.RadicalFormula;
import com.senkoje.domain.model.RadicalMasteryStatus;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.infrastructure.tts.TtsManager;
import com.senkoje.presentation.component.KanjiStrokeOrderView;
import com.senkoje.presentation.component.RadicalDetailPane;
import com.senkoje.presentation.component.RadicalDetailPane.PresentationMode;
import com.senkoje.presentation.controller.CardEditorDialog;
import com.senkoje.presentation.controller.DeckEditorDialog;
import com.senkoje.presentation.i18n.LocalizationManager;
import com.senkoje.presentation.theme.AppIconHelper;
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
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Insets;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Cửa sổ nổi độc lập (non-modal multi-window) hiển thị chi tiết và bảng tập viết tay cho một Bộ thủ Khang Hy.
 * Tái sử dụng trực tiếp {@link RadicalDetailPane} làm nguồn sự thật giao diện duy nhất,
 * đồng bộ trực tiếp Dark/Light Mode, VI/EN và dọn dẹp sạch mọi bộ lắng nghe khi đóng cửa sổ.
 */
public final class RadicalDetailWindow {

    public static final double WINDOW_PREF_WIDTH = 720.0;
    public static final double WINDOW_PREF_HEIGHT = 690.0;
    public static final double WINDOW_MIN_WIDTH = 560.0;
    public static final double WINDOW_MIN_HEIGHT = 500.0;

    private static final Logger LOGGER = LoggerFactory.getLogger(RadicalDetailWindow.class);
    private static final double CASCADE_OFFSET_PX = 28.0;
    private static final Color DARK_CANVAS_FILL = Color.web("#12101B");
    private static final Color LIGHT_CANVAS_FILL = Color.web("#FAF7FB");
    private static final Map<Integer, RadicalWindowHandle> OPEN_WINDOWS = new LinkedHashMap<>();

    private RadicalDetailWindow() {
    }

    /**
     * Mở cửa sổ nổi độc lập cho một bộ thủ. Nếu bộ thủ đã có cửa sổ đang mở, tự động đưa lên phía trước.
     */
    public static RadicalWindowHandle show(
            Window anchorOwner,
            RadicalItem item,
            RadicalService radicalService,
            KanjiLookupService kanjiLookupService,
            DictionaryLookupService dictionaryLookupService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            Consumer<KangxiRadical> onAddToDeck,
            Runnable onProgressChanged
    ) {
        return show(
                anchorOwner,
                item,
                radicalService,
                kanjiLookupService,
                dictionaryLookupService,
                null,
                localizationManager,
                themeManager,
                backgroundTaskExecutor,
                onAddToDeck,
                onProgressChanged
        );
    }

    /**
     * Mở cửa sổ nổi độc lập cho một bộ thủ kèm hỗ trợ phát âm TTS tiếng Nhật ngoại tuyến.
     * Nếu bộ thủ đã có cửa sổ đang mở, tự động đưa lên phía trước.
     */
    public static RadicalWindowHandle show(
            Window anchorOwner,
            RadicalItem item,
            RadicalService radicalService,
            KanjiLookupService kanjiLookupService,
            DictionaryLookupService dictionaryLookupService,
            TtsManager ttsManager,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            Consumer<KangxiRadical> onAddToDeck,
            Runnable onProgressChanged
    ) {
        Objects.requireNonNull(item, "item must not be null");
        Objects.requireNonNull(radicalService, "radicalService must not be null");
        Objects.requireNonNull(kanjiLookupService, "kanjiLookupService must not be null");
        Objects.requireNonNull(localizationManager, "localizationManager must not be null");
        Objects.requireNonNull(themeManager, "themeManager must not be null");
        Objects.requireNonNull(backgroundTaskExecutor, "backgroundTaskExecutor must not be null");

        int radicalNumber = item.radical().number();
        RadicalWindowHandle existing = OPEN_WINDOWS.get(radicalNumber);
        if (existing != null && existing.stage().isShowing()) {
            bringToFront(existing.stage());
            return existing;
        }
        OPEN_WINDOWS.remove(radicalNumber);

        int cascadeIndex = OPEN_WINDOWS.size();
        Window anchorWindow = findLastOpenWindow(anchorOwner);

        RadicalWindowHandle handle = createWindow(
                item,
                radicalService,
                kanjiLookupService,
                dictionaryLookupService,
                ttsManager,
                localizationManager,
                themeManager,
                backgroundTaskExecutor,
                onAddToDeck,
                onProgressChanged
        );
        OPEN_WINDOWS.put(radicalNumber, handle);
        if (cascadeIndex > 0) {
            applyCascadePosition(handle.stage(), anchorWindow, cascadeIndex);
        }
        handle.stage().show();
        return handle;
    }

    /**
     * Trả về số lượng cửa sổ chi tiết bộ thủ đang mở đồng thời.
     */
    public static int getOpenWindowCount() {
        return OPEN_WINDOWS.size();
    }

    /**
     * Tra cứu cửa sổ bộ thủ đang mở theo số thứ tự bộ thủ (1..214).
     */
    public static Optional<RadicalWindowHandle> getOpenWindow(int radicalNumber) {
        return Optional.ofNullable(OPEN_WINDOWS.get(radicalNumber));
    }

    /**
     * Đồng bộ lại nút trạng thái nắm vững của cửa sổ đang mở nếu trạng thái thay đổi từ màn hình chính.
     */
    public static void syncMasteryStatus(int radicalNumber, RadicalMasteryStatus status) {
        RadicalWindowHandle handle = OPEN_WINDOWS.get(radicalNumber);
        if (handle != null && status != null) {
            handle.updateStatus(status);
        }
    }

    /**
     * Đóng sạch toàn bộ cửa sổ bộ thủ đang mở khi thoát ứng dụng hoặc dọn dẹp kiểm thử.
     */
    public static void closeAllOpenWindows() {
        List<RadicalWindowHandle> snapshot = new ArrayList<>(OPEN_WINDOWS.values());
        OPEN_WINDOWS.clear();
        for (RadicalWindowHandle handle : snapshot) {
            handle.strokeOrderView().stopAnimation();
            if (handle.stage().isShowing()) {
                handle.stage().close();
            }
        }
    }

    private static RadicalWindowHandle createWindow(
            RadicalItem initialItem,
            RadicalService radicalService,
            KanjiLookupService kanjiLookupService,
            DictionaryLookupService dictionaryLookupService,
            TtsManager ttsManager,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            Consumer<KangxiRadical> onAddToDeck,
            Runnable onProgressChanged
    ) {
        KangxiRadical radical = initialItem.radical();

        Stage stage = new Stage();
        stage.setTitle(localizationManager.get(
                "radicals.window.title",
                radical.number(),
                radical.symbol(),
                radical.sinoVietnamese()));
        stage.setResizable(true);
        stage.setMinWidth(WINDOW_MIN_WIDTH);
        stage.setMinHeight(WINDOW_MIN_HEIGHT);
        AppIconHelper.applyAppIcons(stage);

        AtomicLong ttsGeneration = new AtomicLong(0L);
        Consumer<KangxiRadical> speakCallback = ttsManager == null
                ? null
                : r -> {
                    String kana = r.primaryJapaneseKanaReading();
                    long gen = ttsGeneration.incrementAndGet();
                    backgroundTaskExecutor.runAsync(
                            () -> ttsManager.speak(kana, TargetLanguage.JA),
                            result -> {
                                if (gen == ttsGeneration.get() && result != null
                                        && !result.cancelled() && !result.succeeded()) {
                                    LOGGER.warn("Radical TTS playback failed for #{} ({}): {}",
                                            r.number(), kana, result.statusCode());
                                }
                            },
                            error -> {
                                if (gen == ttsGeneration.get()) {
                                    LOGGER.warn("Radical TTS playback threw error for #{} ({})",
                                            r.number(), kana, error);
                                }
                            }
                    );
                };

        RadicalDetailPane[] paneHolder = new RadicalDetailPane[1];
        RadicalDetailPane detailPane = new RadicalDetailPane(
                PresentationMode.DETACHED_WINDOW,
                kanjiLookupService,
                localizationManager,
                themeManager,
                backgroundTaskExecutor,
                item -> backgroundTaskExecutor.runAsync(
                        () -> radicalService.toggleStatus(radical.number()).status(),
                        updated -> {
                            if (paneHolder[0] != null) {
                                paneHolder[0].updateMasteryStatus(updated);
                            }
                            if (onProgressChanged != null) {
                                onProgressChanged.run();
                            }
                        },
                        error -> LOGGER.warn("Failed to toggle radical #{} mastery status", radical.number(), error)
                ),
                onAddToDeck,
                null,
                kanjiChar -> KanjiDetailDialog.show(
                        stage, kanjiChar, kanjiLookupService, localizationManager,
                        themeManager, backgroundTaskExecutor, dictionaryLookupService,
                        radicalService, ttsManager),
                speakCallback
        );
        paneHolder[0] = detailPane;
        detailPane.setTtsManager(ttsManager);
        detailPane.bindItem(initialItem);

        VBox contentBox = new VBox(detailPane);
        contentBox.setPadding(new Insets(14, 16, 18, 16));
        contentBox.getStyleClass().add("screen-container");

        ScrollPane scrollPane = new ScrollPane(contentBox);
        scrollPane.setFitToWidth(true);
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scrollPane.getStyleClass().add("transparent-scroll-pane");
        SmoothScrollHelper.install(scrollPane);

        Scene scene = new Scene(scrollPane, WINDOW_PREF_WIDTH, WINDOW_PREF_HEIGHT);
        scene.setFill(resolveThemeCanvasFill(themeManager));
        themeManager.registerScene(scene);
        stage.setScene(scene);

        ChangeListener<String> themeListener = (obs, oldTheme, newTheme) -> {
            scene.setFill(resolveThemeCanvasFill(themeManager));
            SakuraHoverEffectHelper.resetAllTrackedGlows();
        };
        ChangeListener<Locale> localeListener = (obs, oldLocale, newLocale) ->
                stage.setTitle(localizationManager.get(
                        "radicals.window.title",
                        radical.number(),
                        radical.symbol(),
                        radical.sinoVietnamese()));
        themeManager.themeProperty().addListener(themeListener);
        localizationManager.localeProperty().addListener(localeListener);

        RadicalWindowHandle handle = new RadicalWindowHandle(
                stage,
                detailPane.getStrokeOrderView(),
                detailPane.getToggleLearnedButton(),
                detailPane::updateMasteryStatus
        );

        stage.setOnHidden(event -> {
            detailPane.dispose();
            themeManager.themeProperty().removeListener(themeListener);
            localizationManager.localeProperty().removeListener(localeListener);
            OPEN_WINDOWS.remove(radical.number(), handle);
        });

        return handle;
    }

    private static boolean isVietnameseLocale(LocalizationManager localizationManager) {
        Locale locale = localizationManager.getLocale();
        return locale == null || "vi".equalsIgnoreCase(locale.getLanguage());
    }

    private static Color resolveThemeCanvasFill(ThemeManager themeManager) {
        return themeManager != null && !themeManager.isDarkTheme() ? LIGHT_CANVAS_FILL : DARK_CANVAS_FILL;
    }

    private static void bringToFront(Stage stage) {
        if (stage.isIconified()) {
            stage.setIconified(false);
        }
        stage.toFront();
        stage.requestFocus();
    }

    private static Window findLastOpenWindow(Window fallbackOwner) {
        Window latest = null;
        for (RadicalWindowHandle handle : OPEN_WINDOWS.values()) {
            if (handle.stage().isShowing()) {
                latest = handle.stage();
            }
        }
        return latest != null ? latest : fallbackOwner;
    }

    private static void applyCascadePosition(Stage stage, Window anchorWindow, int cascadeIndex) {
        Rectangle2D bounds = Screen.getPrimary().getVisualBounds();
        double baseX = anchorWindow != null && !Double.isNaN(anchorWindow.getX())
                ? anchorWindow.getX() + CASCADE_OFFSET_PX
                : bounds.getMinX() + 80.0 + (cascadeIndex * CASCADE_OFFSET_PX);
        double baseY = anchorWindow != null && !Double.isNaN(anchorWindow.getY())
                ? anchorWindow.getY() + CASCADE_OFFSET_PX
                : bounds.getMinY() + 60.0 + (cascadeIndex * CASCADE_OFFSET_PX);

        double maxX = Math.max(bounds.getMinX(), bounds.getMaxX() - WINDOW_PREF_WIDTH);
        double maxY = Math.max(bounds.getMinY(), bounds.getMaxY() - WINDOW_PREF_HEIGHT);
        stage.setX(Math.max(bounds.getMinX() + 16.0, Math.min(baseX, maxX)));
        stage.setY(Math.max(bounds.getMinY() + 16.0, Math.min(baseY, maxY)));
    }

    /**
     * Tạo hàm gọi lại thêm bộ thủ vào bộ thẻ FSRS-6 (có kiểm tra chống trùng lặp thẻ) dùng chung
     * cho các cửa sổ {@link RadicalDetailWindow} mở từ Từ điển, hộp thoại Kanji hoặc Ôn tập nhanh.
     */
    public static Consumer<KangxiRadical> createAddToDeckCallback(
            Supplier<Window> ownerSupplier,
            DeckService deckService,
            CardService cardService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor
    ) {
        if (deckService == null || cardService == null || localizationManager == null
                || themeManager == null || backgroundTaskExecutor == null) {
            return null;
        }
        return radical -> {
            if (radical == null) {
                return;
            }
            boolean viLocale = isVietnameseLocale(localizationManager);
            String meaning = viLocale
                    ? radical.sinoVietnamese() + " - " + radical.meaningVi()
                    : radical.meaningEn() + " (" + radical.sinoVietnamese() + ")";
            List<CardExample> examples = new ArrayList<>();
            if (!radical.compositionFormulas().isEmpty()) {
                RadicalFormula first = radical.compositionFormulas().getFirst();
                examples.add(new CardExample(
                        null,
                        null,
                        first.radical() + " + " + first.other() + " = " + first.result(),
                        first.localizedResultMeaning(viLocale),
                        viLocale ? DefinitionLanguage.VI : DefinitionLanguage.EN,
                        0
                ));
            }
            CardEditorDialog.CardPrefillData prefill = new CardEditorDialog.CardPrefillData(
                    TargetLanguage.JA,
                    CardType.VOCABULARY,
                    radical.symbol(),
                    radical.formattedJapaneseReading(),
                    meaning,
                    "Radical #" + radical.number(),
                    "",
                    radical.common() ? "N5" : "N3",
                    examples
            );
            backgroundTaskExecutor.runAsync(
                    deckService::listAllDecks,
                    decks -> {
                        Window owner = ownerSupplier == null ? null : ownerSupplier.get();
                        Optional<CardEditorDialog.CardFormData> formOpt = CardEditorDialog.showForNewCard(
                                owner,
                                decks,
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
                                        DialogHelper.showError(owner, exception.getMessage(),
                                                localizationManager, themeManager);
                                        return Optional.empty();
                                    }
                                },
                                localizationManager,
                                themeManager
                        );
                        formOpt.ifPresent(form -> backgroundTaskExecutor.runAsync(
                                () -> {
                                    String deckTitle = deckService.getDeck(form.deckId())
                                            .map(Deck::title)
                                            .orElse("#" + form.deckId());
                                    if (cardService.existsByDeckIdAndTerm(form.deckId(), form.term())) {
                                        LOGGER.info("Skipped duplicate radical card '{}' in deck '{}'",
                                                form.term(), deckTitle);
                                        return null;
                                    }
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
                                    return null;
                                },
                                ignored -> { },
                                err -> LOGGER.warn("Failed to save radical card '{}' from RadicalDetailWindow",
                                        form.term(), err)
                        ));
                    },
                    err -> LOGGER.warn("Failed to load decks for RadicalDetailWindow Add-to-Deck", err)
            );
        };
    }

    /**
     * Tay cầm cửa sổ chi tiết bộ thủ đang mở (hỗ trợ đồng bộ trạng thái học và kiểm thử giao diện).
     */
    public record RadicalWindowHandle(
            Stage stage,
            KanjiStrokeOrderView strokeOrderView,
            Button toggleLearnedButton,
            Consumer<RadicalMasteryStatus> statusUpdater
    ) {
        void updateStatus(RadicalMasteryStatus status) {
            statusUpdater.accept(status);
        }
    }
}
