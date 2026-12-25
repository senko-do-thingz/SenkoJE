package com.senkoje.presentation.component;

import com.senkoje.application.service.CardService;
import com.senkoje.application.service.DeckService;
import com.senkoje.application.service.DictionaryLookupService;
import com.senkoje.application.service.KanjiLookupService;
import com.senkoje.application.service.RadicalService;
import com.senkoje.domain.model.KangxiRadical;
import com.senkoje.domain.model.KanjiInfo;
import com.senkoje.infrastructure.kanji.OfflineRadicalDatasetLoader;
import com.senkoje.infrastructure.tts.TtsManager;
import com.senkoje.presentation.i18n.LocalizationManager;
import com.senkoje.presentation.theme.MotionHelper;
import com.senkoje.presentation.theme.ThemeManager;
import com.senkoje.presentation.util.BackgroundTaskExecutor;
import com.senkoje.presentation.view.RadicalDetailWindow;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.stage.Window;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Tiện ích dựng chip liên kết hai chiều giữa Chữ Hán (Kanji) và 214 Bộ thủ Khang Hi:
 * - Dựng dải chip bộ thủ Khang Hi có thể nhấp (đánh dấu nổi bật bộ thủ chính) để mở {@link RadicalDetailWindow}.
 * - Dựng dải chip chữ Jouyou Kanji kèm huy hiệu JLPT cho màn hình Bộ thủ.
 */
public final class KanjiRadicalLinkChipHelper {

    private static final Logger LOGGER = LoggerFactory.getLogger(KanjiRadicalLinkChipHelper.class);
    private static volatile Map<Integer, KangxiRadical> fallbackByNumber;
    private static volatile Map<String, KangxiRadical> fallbackByGlyph;

    private KanjiRadicalLinkChipHelper() {
    }

    /**
     * Đổ danh sách chip bộ thủ và thành phần cấu tạo của một chữ Hán vào {@link FlowPane}.
     * Bộ thủ Khang Hi chính ({@code mainRadicalNumber}) được gắn nổi bật đầu tiên;
     * khi có {@link RadicalService}, nhấp vào bất kỳ chip bộ thủ Khang Hi nào sẽ mở {@link RadicalDetailWindow}.
     *
     * @param targetPane khung FlowPane đích để gắn chip
     * @param info thông tin chữ Hán cần phân giải bộ thủ
     * @param ownerSupplier hàm lấy cửa sổ cha hiện tại (có thể null)
     * @param radicalService dịch vụ bộ thủ tùy chọn (nếu null vẫn hiển thị chip dạng chỉ đọc)
     * @param kanjiLookupService dịch vụ tra cứu Kanji
     * @param dictionaryLookupService dịch vụ tra cứu từ điển tùy chọn
     * @param ttsManager trình phát âm TTS tùy chọn
     * @param localizationManager trình quản lý đa ngôn ngữ
     * @param themeManager trình quản lý chủ đề Dark/Light
     * @param backgroundTaskExecutor bộ thực thi tác vụ nền
     * @return true nếu đã dựng ít nhất một chip bộ thủ/thành phần, false nếu cần dùng nhãn văn bản dự phòng
     */
    public static boolean populateRadicalChips(
            FlowPane targetPane,
            KanjiInfo info,
            Supplier<Window> ownerSupplier,
            RadicalService radicalService,
            KanjiLookupService kanjiLookupService,
            DictionaryLookupService dictionaryLookupService,
            TtsManager ttsManager,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor
    ) {
        return populateRadicalChips(
                targetPane,
                info,
                ownerSupplier,
                radicalService,
                kanjiLookupService,
                dictionaryLookupService,
                ttsManager,
                null,
                null,
                localizationManager,
                themeManager,
                backgroundTaskExecutor
        );
    }

    /**
     * Đổ danh sách chip bộ thủ và thành phần cấu tạo của một chữ Hán vào {@link FlowPane},
     * truyền kèm {@link DeckService} và {@link CardService} (nếu có) để nút Thêm vào bộ thẻ trong
     * {@link RadicalDetailWindow} hoạt động đầy đủ khi người dùng nhấp mở bộ thủ từ chữ Hán.
     */
    public static boolean populateRadicalChips(
            FlowPane targetPane,
            KanjiInfo info,
            Supplier<Window> ownerSupplier,
            RadicalService radicalService,
            KanjiLookupService kanjiLookupService,
            DictionaryLookupService dictionaryLookupService,
            TtsManager ttsManager,
            DeckService deckService,
            CardService cardService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor
    ) {
        if (targetPane == null || info == null) {
            return false;
        }
        targetPane.getChildren().clear();

        boolean viLocale = "vi".equalsIgnoreCase(localizationManager.getCurrentLanguage());
        Set<Integer> renderedRadicalNumbers = new LinkedHashSet<>();
        int chipCount = 0;

        // 1. Chip bộ thủ Khang Hi chính (đánh dấu nổi bật bằng kiểu dáng accent)
        if (info.mainRadicalNumber() != null) {
            Optional<KangxiRadical> mainOpt = resolveByNumber(info.mainRadicalNumber(), radicalService);
            if (mainOpt.isPresent()) {
                KangxiRadical mainRadical = mainOpt.get();
                renderedRadicalNumbers.add(mainRadical.number());
                String displayGlyph = pickDisplayGlyph(mainRadical, info.components());
                String labelText = viLocale
                        ? localizationManager.get("kanji.radicalChip.mainVi", displayGlyph, mainRadical.sinoVietnamese())
                        : localizationManager.get("kanji.radicalChip.mainEn", displayGlyph, mainRadical.meaningEn());

                Button mainChip = createKangxiChipButton(
                        labelText,
                        mainRadical,
                        true,
                        viLocale,
                        ownerSupplier,
                        radicalService,
                        kanjiLookupService,
                        dictionaryLookupService,
                        ttsManager,
                        deckService,
                        cardService,
                        localizationManager,
                        themeManager,
                        backgroundTaskExecutor
                );
                targetPane.getChildren().add(mainChip);
                chipCount++;
            }
        }

        // 2. Các chip thành phần cấu tạo còn lại (ánh xạ sang bộ thủ Khang Hi nếu khớp, hoặc hiển thị chip phụ)
        Set<String> seenFallbackGlyphs = new LinkedHashSet<>();
        for (String componentGlyph : info.components()) {
            if (componentGlyph == null || componentGlyph.isBlank()) {
                continue;
            }
            String trimmed = componentGlyph.trim();
            Optional<KangxiRadical> matchedOpt = resolveBySymbolOrVariant(trimmed, radicalService);
            if (matchedOpt.isPresent()) {
                KangxiRadical radical = matchedOpt.get();
                if (renderedRadicalNumbers.add(radical.number())) {
                    String name = viLocale ? radical.sinoVietnamese() : radical.meaningEn();
                    String labelText = trimmed + " " + name;
                    Button chip = createKangxiChipButton(
                            labelText,
                            radical,
                            false,
                            viLocale,
                            ownerSupplier,
                            radicalService,
                            kanjiLookupService,
                            dictionaryLookupService,
                            ttsManager,
                            deckService,
                            cardService,
                            localizationManager,
                            themeManager,
                            backgroundTaskExecutor
                    );
                    targetPane.getChildren().add(chip);
                    chipCount++;
                }
            } else if (seenFallbackGlyphs.add(trimmed)) {
                Label mutedChip = new Label(trimmed);
                mutedChip.getStyleClass().addAll("kanji-radical-link-chip-muted", "japanese-text");
                mutedChip.setMinWidth(Region.USE_PREF_SIZE);
                targetPane.getChildren().add(mutedChip);
                chipCount++;
            }
        }

        return chipCount > 0;
    }

    /**
     * Tạo nút chip chữ Jouyou Kanji kèm huy hiệu trình độ JLPT nhỏ gọn (ví dụ: 海 N4) cho danh sách mở rộng
     * trên màn hình 214 Bộ thủ và cửa sổ chi tiết bộ thủ.
     *
     * @param info thông tin chữ Hán
     * @param onOpenKanji hàm xử lý khi người dùng nhấp vào chip chữ Hán
     * @return nút chip Kanji đã định dạng
     */
    public static Button createKanjiWithJlptChip(KanjiInfo info, Consumer<String> onOpenKanji) {
        Label glyphLabel = new Label(info.kanji());
        glyphLabel.getStyleClass().add("radical-all-kanji-glyph");

        HBox content = new HBox(5, glyphLabel);
        content.setAlignment(Pos.CENTER_LEFT);

        if (info.jlptLevel() != null) {
            Label jlptLabel = new Label("N" + info.jlptLevel());
            jlptLabel.getStyleClass().add("radical-all-kanji-jlpt");
            content.getChildren().add(jlptLabel);
        }

        Button chip = new Button();
        chip.setGraphic(content);
        chip.getStyleClass().add("radical-all-kanji-chip");
        chip.setMinWidth(Region.USE_PREF_SIZE);
        chip.setUserData(info.kanji());
        if (onOpenKanji != null) {
            chip.setOnAction(event -> onOpenKanji.accept(info.kanji()));
            MotionHelper.installTactileFeedback(chip);
        }
        return chip;
    }

    private static Button createKangxiChipButton(
            String text,
            KangxiRadical radical,
            boolean primary,
            boolean viLocale,
            Supplier<Window> ownerSupplier,
            RadicalService radicalService,
            KanjiLookupService kanjiLookupService,
            DictionaryLookupService dictionaryLookupService,
            TtsManager ttsManager,
            DeckService deckService,
            CardService cardService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor
    ) {
        Button chip = new Button(text);
        chip.getStyleClass().addAll("kanji-radical-link-chip", "japanese-text");
        if (primary) {
            chip.getStyleClass().add("kanji-radical-link-chip-main");
        }
        chip.setMinWidth(Region.USE_PREF_SIZE);
        chip.setUserData(radical.number());

        String displayName = viLocale ? radical.sinoVietnamese() : radical.meaningEn();
        if (radicalService != null && kanjiLookupService != null && themeManager != null
                && backgroundTaskExecutor != null) {
            Consumer<KangxiRadical> addToDeckCallback = RadicalDetailWindow.createAddToDeckCallback(
                    ownerSupplier, deckService, cardService, localizationManager, themeManager, backgroundTaskExecutor);
            chip.setTooltip(new Tooltip(localizationManager.get(
                    "kanji.radicalChip.clickTooltip", radical.number(), displayName)));
            chip.setOnAction(event -> backgroundTaskExecutor.runAsync(
                    () -> radicalService.findByNumber(radical.number()).orElse(null),
                    item -> {
                        if (item == null) {
                            return;
                        }
                        Window owner = ownerSupplier == null ? null : ownerSupplier.get();
                        RadicalDetailWindow.show(
                                owner,
                                item,
                                radicalService,
                                kanjiLookupService,
                                dictionaryLookupService,
                                ttsManager,
                                localizationManager,
                                themeManager,
                                backgroundTaskExecutor,
                                addToDeckCallback,
                                null
                        );
                    },
                    error -> LOGGER.warn("Failed to load radical #{} from Kanji radical chip", radical.number(), error)
            ));
            MotionHelper.installTactileFeedback(chip);
        } else {
            chip.setDisable(true);
        }
        return chip;
    }

    private static String pickDisplayGlyph(KangxiRadical radical, List<String> components) {
        if (components != null && !components.isEmpty()) {
            for (String variant : radical.variants()) {
                if (components.contains(variant)) {
                    return variant;
                }
            }
        }
        return radical.symbol();
    }

    private static Optional<KangxiRadical> resolveByNumber(int number, RadicalService radicalService) {
        if (radicalService != null) {
            return radicalService.findRadicalDefinitionByNumber(number);
        }
        ensureFallbackMapsLoaded();
        return Optional.ofNullable(fallbackByNumber.get(number));
    }

    private static Optional<KangxiRadical> resolveBySymbolOrVariant(String glyph, RadicalService radicalService) {
        if (radicalService != null) {
            return radicalService.findRadicalDefinitionBySymbolOrVariant(glyph);
        }
        ensureFallbackMapsLoaded();
        return Optional.ofNullable(fallbackByGlyph.get(glyph));
    }

    private static void ensureFallbackMapsLoaded() {
        if (fallbackByNumber != null && fallbackByGlyph != null) {
            return;
        }
        synchronized (KanjiRadicalLinkChipHelper.class) {
            if (fallbackByNumber != null && fallbackByGlyph != null) {
                return;
            }
            List<KangxiRadical> all = new OfflineRadicalDatasetLoader().loadAll();
            Map<Integer, KangxiRadical> byNum = new HashMap<>(all.size());
            Map<String, KangxiRadical> byGlyph = new LinkedHashMap<>(all.size() * 2);
            for (KangxiRadical radical : all) {
                byNum.put(radical.number(), radical);
                byGlyph.putIfAbsent(radical.symbol(), radical);
            }
            for (KangxiRadical radical : all) {
                for (String variant : radical.variants()) {
                    if (variant != null && !variant.isBlank()) {
                        byGlyph.putIfAbsent(variant.trim(), radical);
                    }
                }
            }
            fallbackByNumber = Collections.unmodifiableMap(byNum);
            fallbackByGlyph = Collections.unmodifiableMap(byGlyph);
        }
    }
}
