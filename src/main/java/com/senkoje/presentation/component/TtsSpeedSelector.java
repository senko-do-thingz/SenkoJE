package com.senkoje.presentation.component;

import com.senkoje.infrastructure.tts.TtsManager;
import com.senkoje.presentation.i18n.LocalizationManager;
import com.senkoje.presentation.theme.MotionHelper;
import com.senkoje.presentation.util.BackgroundTaskExecutor;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Tooltip;
import javafx.util.StringConverter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Bộ chọn tốc độ phát âm TTS nhỏ gọn có thể tái sử dụng trực tiếp cạnh các nút phát âm,
 * hỗ trợ các mức chuẩn 0.5x - 2.0x, giữ nguyên giá trị tùy chỉnh từ Cài đặt và lưu bất đồng bộ.
 */
public class TtsSpeedSelector extends ComboBox<Double> {

    private static final Logger LOGGER = LoggerFactory.getLogger(TtsSpeedSelector.class);
    public static final List<Double> PRESET_RATES = List.of(0.5, 0.6, 0.75, 0.85, 1.0, 1.25, 1.5, 2.0);
    private static final double EPSILON = 0.005;

    private final TtsManager ttsManager;
    private final BackgroundTaskExecutor backgroundTaskExecutor;
    private boolean syncing;

    /**
     * Khởi tạo bộ chọn tốc độ TTS gắn với trình quản lý TTS, bản địa hóa và bộ thực thi nền.
     *
     * @param ttsManager trình điều phối TTS lưu và đọc tốc độ
     * @param localizationManager trình quản lý đa ngôn ngữ cho tooltip
     * @param backgroundTaskExecutor bộ thực thi luồng nền tránh chặn FX Thread
     */
    public TtsSpeedSelector(
            TtsManager ttsManager,
            LocalizationManager localizationManager,
            BackgroundTaskExecutor backgroundTaskExecutor
    ) {
        this.ttsManager = Objects.requireNonNull(ttsManager, "ttsManager must not be null");
        this.backgroundTaskExecutor = Objects.requireNonNull(
                backgroundTaskExecutor, "backgroundTaskExecutor must not be null");
        Objects.requireNonNull(localizationManager, "localizationManager must not be null");

        getStyleClass().add("tts-speed-selector");
        setFocusTraversable(false);
        setMinWidth(82);
        setPrefWidth(88);

        setConverter(new StringConverter<>() {
            @Override
            public String toString(Double value) {
                return formatRate(value == null ? 1.0 : value);
            }

            @Override
            public Double fromString(String text) {
                if (text == null || text.isBlank()) {
                    return 1.0;
                }
                try {
                    return Double.parseDouble(text.replace("x", "").trim());
                } catch (NumberFormatException ignored) {
                    return 1.0;
                }
            }
        });

        Tooltip tooltip = new Tooltip();
        localizationManager.bindTooltip(tooltip, "tts.speed.tooltip");
        setTooltip(tooltip);

        getItems().setAll(PRESET_RATES);
        applySelectedRate(ttsManager.getSpeechRate());
        MotionHelper.installSmoothDropdown(this);

        valueProperty().addListener((obs, oldRate, newRate) -> {
            if (syncing || newRate == null) {
                return;
            }
            double targetRate = newRate;
            this.backgroundTaskExecutor.runAsync(
                    () -> this.ttsManager.setSpeechRate(targetRate),
                    savedRate -> { },
                    error -> LOGGER.warn("Failed to save TTS speech rate {}", targetRate, error)
            );
        });
    }

    /**
     * Đồng bộ lại tốc độ đang lưu từ cấu hình SQLite trên luồng nền (hữu ích khi chuyển màn hình hoặc sau khi chỉnh ở Cài đặt).
     */
    public void syncFromSettings() {
        backgroundTaskExecutor.runAsync(
                ttsManager::getSpeechRate,
                this::applySelectedRate,
                error -> LOGGER.warn("Failed to sync TTS speech rate from settings", error)
        );
    }

    /**
     * Đồng bộ trực tiếp một giá trị tốc độ lên giao diện mà không kích hoạt ghi lại xuống cơ sở dữ liệu.
     *
     * @param rate tốc độ đọc cần hiển thị
     */
    public void applySelectedRate(double rate) {
        syncing = true;
        try {
            List<Double> rates = new ArrayList<>(PRESET_RATES);
            Double matched = findMatchingRate(rates, rate);
            if (matched == null) {
                double rounded = Math.round(rate * 100.0) / 100.0;
                rates.add(rounded);
                Collections.sort(rates);
                matched = rounded;
            }
            getItems().setAll(rates);
            setValue(matched);
        } finally {
            syncing = false;
        }
    }

    /**
     * Định dạng tốc độ đọc thành nhãn gọn đẹp (ví dụ: 0.75x, 1.0x, 1.25x, 1.5x).
     *
     * @param rate tốc độ phát âm
     * @return chuỗi hiển thị kèm hậu tố x
     */
    public static String formatRate(double rate) {
        double rounded = Math.round(rate * 100.0) / 100.0;
        if (Math.abs(rounded * 10.0 - Math.rint(rounded * 10.0)) < 0.001) {
            return String.format(Locale.ROOT, "%.1fx", rounded);
        }
        return String.format(Locale.ROOT, "%.2fx", rounded);
    }

    private static Double findMatchingRate(List<Double> items, double target) {
        for (Double item : items) {
            if (Math.abs(item - target) < EPSILON) {
                return item;
            }
        }
        return null;
    }
}
