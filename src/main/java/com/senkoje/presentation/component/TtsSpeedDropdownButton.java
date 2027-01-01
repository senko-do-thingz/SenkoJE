package com.senkoje.presentation.component;

import com.senkoje.infrastructure.tts.TtsManager;
import com.senkoje.presentation.i18n.LocalizationManager;
import com.senkoje.presentation.theme.MotionHelper;
import com.senkoje.presentation.theme.VectorIconHelper;
import com.senkoje.presentation.theme.VectorIconHelper.Icon;
import com.senkoje.presentation.util.BackgroundTaskExecutor;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.WeakChangeListener;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Nút mũi tên tam giác nhỏ gọn đi kèm ngay cạnh nút loa phát âm để chọn nhanh tốc độ đọc TTS
 * (0.5x - 2.0x và giữ nguyên tốc độ tùy chỉnh nếu có) thông qua ContextMenu mượt mà.
 * Mọi thao tác đọc/ghi cấu hình SQLite qua TtsManager đều chạy bất đồng bộ trên luồng nền.
 */
public class TtsSpeedDropdownButton extends Button {

    private static final Logger LOGGER = LoggerFactory.getLogger(TtsSpeedDropdownButton.class);
    private static final double EPSILON = 0.005;
    private static final String OPEN_STYLE_CLASS = "tts-speed-dropdown-btn-open";
    private static final String SPLIT_ELEVATION_INSTALLED_KEY = "senko.tts.splitElevationInstalled";

    private final LocalizationManager localizationManager;
    private final BackgroundTaskExecutor backgroundTaskExecutor;
    private final ContextMenu speedMenu;
    private final Tooltip speedTooltip;
    private final AtomicLong syncGeneration = new AtomicLong(0L);

    // Giữ tham chiếu mạnh để đăng ký WeakChangeListener tránh rò rỉ bộ nhớ ở các cửa sổ phụ
    private final ChangeListener<Locale> localeChangeListener =
            (obs, oldLocale, newLocale) -> updateTooltipAndAccessibleText();

    private TtsManager ttsManager;
    private Consumer<Double> onRateChanged;
    private double currentRate = 1.0;

    /**
     * Khởi tạo nút mũi tên thả xuống chọn tốc độ TTS.
     *
     * @param ttsManager trình điều phối TTS (có thể null khi được tiêm sau khởi tạo)
     * @param localizationManager trình quản lý đa ngôn ngữ VI/EN cho tooltip và nhãn hỗ trợ truy cập
     * @param backgroundTaskExecutor bộ thực thi luồng nền tránh chặn luồng JavaFX
     * @param compact true để khớp chiều cao nút nhỏ (.radical-speak-button), false để khớp .secondary-button
     */
    public TtsSpeedDropdownButton(
            TtsManager ttsManager,
            LocalizationManager localizationManager,
            BackgroundTaskExecutor backgroundTaskExecutor,
            boolean compact
    ) {
        this.ttsManager = ttsManager;
        this.localizationManager = Objects.requireNonNull(
                localizationManager, "localizationManager must not be null");
        this.backgroundTaskExecutor = Objects.requireNonNull(
                backgroundTaskExecutor, "backgroundTaskExecutor must not be null");

        setGraphic(VectorIconHelper.createIcon(Icon.CARET_DOWN, 12.0));
        setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        setAlignment(Pos.CENTER);
        setFocusTraversable(false);
        getStyleClass().addAll(
                "tts-speed-dropdown-btn",
                compact ? "tts-speed-dropdown-btn-compact" : "tts-speed-dropdown-btn-regular"
        );

        speedMenu = new ContextMenu();
        MotionHelper.installSmoothContextMenu(speedMenu);
        speedMenu.showingProperty().addListener((obs, wasShowing, isShowing) -> {
            if (Boolean.TRUE.equals(isShowing)) {
                if (!getStyleClass().contains(OPEN_STYLE_CLASS)) {
                    getStyleClass().add(OPEN_STYLE_CLASS);
                }
            } else {
                getStyleClass().remove(OPEN_STYLE_CLASS);
            }
        });

        speedTooltip = new Tooltip();
        setTooltip(speedTooltip);
        updateTooltipAndAccessibleText();
        rebuildMenuItems();

        this.localizationManager.localeProperty().addListener(new WeakChangeListener<>(localeChangeListener));

        // Chặn lan truyền sự kiện chuột lên hàng ví dụ chứa nút loa/tốc độ
        setOnMouseClicked(MouseEvent::consume);
        setOnAction(event -> {
            event.consume();
            toggleSpeedMenu();
        });

        if (this.ttsManager != null) {
            syncFromSettings();
        }
    }

    /**
     * Cấu hình nhóm nút tách đôi loa phát âm và mũi tên tốc độ để dùng chung viền giữa 1px
     * mà vẫn nâng đúng nửa đang di chuột, nhấn giữ, tiêu điểm hoặc đang mở trình đơn lên trên
     * bằng viewOrder mà không làm đảo vị trí trái-phải của các nút con trong HBox.
     *
     * @param splitGroup hộp HBox chứa nút loa và nút tốc độ
     * @param speakButton nút loa phát âm bên trái
     * @param speedButton nút mũi tên chọn tốc độ bên phải
     */
    public static void configureSplitGroup(
            HBox splitGroup,
            Button speakButton,
            TtsSpeedDropdownButton speedButton
    ) {
        if (splitGroup == null || speakButton == null || speedButton == null) {
            return;
        }
        if (!splitGroup.getStyleClass().contains("tts-speak-split-group")) {
            splitGroup.getStyleClass().add("tts-speak-split-group");
        }
        splitGroup.setAlignment(Pos.CENTER_LEFT);
        if (splitGroup.getProperties().putIfAbsent(SPLIT_ELEVATION_INSTALLED_KEY, Boolean.TRUE) != null) {
            return;
        }

        Runnable updateElevation = () -> {
            speakButton.setViewOrder(
                    (speakButton.isPressed() || speakButton.isHover())
                            ? -2.0
                            : (speakButton.isFocused() ? -1.0 : 0.0)
            );
            speedButton.setViewOrder(
                    (speedButton.getSpeedMenu().isShowing() || speedButton.isPressed() || speedButton.isHover())
                            ? -2.0
                            : (speedButton.isFocused() ? -1.0 : 0.0)
            );
        };

        speakButton.hoverProperty().addListener((obs, oldVal, newVal) -> updateElevation.run());
        speakButton.pressedProperty().addListener((obs, oldVal, newVal) -> updateElevation.run());
        speakButton.focusedProperty().addListener((obs, oldVal, newVal) -> updateElevation.run());

        speedButton.hoverProperty().addListener((obs, oldVal, newVal) -> updateElevation.run());
        speedButton.pressedProperty().addListener((obs, oldVal, newVal) -> updateElevation.run());
        speedButton.focusedProperty().addListener((obs, oldVal, newVal) -> updateElevation.run());
        speedButton.getSpeedMenu().showingProperty().addListener((obs, oldVal, newVal) -> updateElevation.run());

        updateElevation.run();
    }

    /**
     * Gắn hoặc cập nhật trình điều phối TTS sau khi khởi tạo và đồng bộ lại tốc độ đang lưu trên luồng nền.
     *
     * @param ttsManager trình điều phối TTS (có thể null)
     */
    public void setTtsManager(TtsManager ttsManager) {
        this.ttsManager = ttsManager;
        if (ttsManager != null) {
            syncFromSettings();
        }
    }

    /**
     * Đăng ký hàm gọi lại tùy chọn mỗi khi người dùng chọn tốc độ mới từ trình đơn thả xuống.
     *
     * @param onRateChanged hàm nhận giá trị tốc độ vừa chọn (có thể null)
     */
    public void setOnRateChanged(Consumer<Double> onRateChanged) {
        this.onRateChanged = onRateChanged;
    }

    /**
     * Đồng bộ bất đồng bộ tốc độ đọc TTS từ cấu hình SQLite mà không bao giờ chặn luồng JavaFX.
     */
    public void syncFromSettings() {
        TtsManager manager = this.ttsManager;
        if (manager == null) {
            return;
        }
        long generation = syncGeneration.incrementAndGet();
        backgroundTaskExecutor.runAsync(
                manager::getSpeechRate,
                rate -> {
                    if (generation == syncGeneration.get() && rate != null) {
                        applyRateLocally(rate);
                    }
                },
                error -> LOGGER.warn("Failed to sync TTS speech rate for dropdown button", error)
        );
    }

    /**
     * Chọn tốc độ đọc mới, cập nhật giao diện ngay lập tức và lưu bất đồng bộ vào TtsManager.
     *
     * @param rate tốc độ đọc cần áp dụng
     */
    public void selectRate(double rate) {
        double rounded = Math.round(rate * 100.0) / 100.0;
        syncGeneration.incrementAndGet();
        applyRateLocally(rounded);

        TtsManager manager = this.ttsManager;
        if (manager != null) {
            backgroundTaskExecutor.runAsync(
                    () -> manager.setSpeechRate(rounded),
                    savedRate -> { },
                    error -> LOGGER.warn("Failed to persist TTS speech rate {}", rounded, error)
            );
        }
        if (onRateChanged != null) {
            onRateChanged.accept(rounded);
        }
    }

    /**
     * Trả về ContextMenu chọn tốc độ đọc (phục vụ kiểm thử tự động).
     *
     * @return trình đơn tốc độ TTS
     */
    public ContextMenu getSpeedMenu() {
        return speedMenu;
    }

    /**
     * Trả về tốc độ đọc hiện đang lưu đệm trên nút.
     *
     * @return tốc độ đọc hiện tại
     */
    public double getCurrentRate() {
        return currentRate;
    }

    private void toggleSpeedMenu() {
        if (speedMenu.isShowing()) {
            speedMenu.hide();
            return;
        }
        rebuildMenuItems();
        if (getScene() != null && getScene().getWindow() != null) {
            speedMenu.show(this, Side.BOTTOM, 0, 4);
        }
        syncFromSettings();
    }

    private void applyRateLocally(double rate) {
        this.currentRate = Math.round(rate * 100.0) / 100.0;
        updateTooltipAndAccessibleText();
        rebuildMenuItems();
    }

    private void updateTooltipAndAccessibleText() {
        String text = localizationManager.get("tts.speed.tooltip")
                + " (" + TtsSpeedSelector.formatRate(currentRate) + ")";
        speedTooltip.setText(text);
        setAccessibleText(text);
    }

    private void rebuildMenuItems() {
        List<Double> rates = new ArrayList<>(TtsSpeedSelector.PRESET_RATES);
        boolean matchedPreset = false;
        for (Double preset : rates) {
            if (Math.abs(preset - currentRate) < EPSILON) {
                matchedPreset = true;
                break;
            }
        }
        if (!matchedPreset) {
            rates.add(currentRate);
            Collections.sort(rates);
        }

        ToggleGroup group = new ToggleGroup();
        List<RadioMenuItem> items = new ArrayList<>(rates.size());
        for (Double rate : rates) {
            RadioMenuItem item = new RadioMenuItem(TtsSpeedSelector.formatRate(rate));
            item.setToggleGroup(group);
            item.setUserData(rate);
            item.setSelected(Math.abs(rate - currentRate) < EPSILON);
            item.setOnAction(event -> selectRate(rate));
            items.add(item);
        }
        speedMenu.getItems().setAll(items);
    }
}
