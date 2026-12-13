package com.senkoje.presentation.view;

import com.senkoje.application.service.KanjiLookupService;
import com.senkoje.domain.model.KanjiDataSource;
import com.senkoje.domain.model.KanjiInfo;
import com.senkoje.presentation.i18n.LocalizationManager;
import com.senkoje.presentation.theme.ThemeManager;
import com.senkoje.presentation.util.BackgroundTaskExecutor;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.Separator;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Window;

/**
 * Hộp thoại tái sử dụng hiển thị thông tin chi tiết một chữ Hán (Kanji) song ngữ Việt/Anh,
 * hỗ trợ cả Chế độ tối/sáng và thực hiện mọi tra cứu bất đồng bộ qua BackgroundTaskExecutor.
 * Đồng thời cung cấp thành phần tạo dải nút chip Kanji có thể nhấp để tích hợp vào các màn hình.
 */
public final class KanjiDetailDialog {

    private KanjiDetailDialog() {
    }

    /**
     * Mở hộp thoại chi tiết chữ Hán cho một ký tự Kanji cụ thể.
     *
     * @param owner cửa sổ cha (có thể null)
     * @param kanjiChar ký tự chữ Hán cần tra cứu
     * @param kanjiLookupService dịch vụ tra cứu Kanji ưu tiên ngoại tuyến
     * @param localizationManager trình quản lý đa ngôn ngữ
     * @param themeManager trình quản lý chủ đề Dark/Light
     * @param backgroundTaskExecutor bộ thực thi tác vụ nền
     */
    public static void show(
            Window owner,
            String kanjiChar,
            KanjiLookupService kanjiLookupService,
            LocalizationManager localizationManager,
            ThemeManager themeManager,
            BackgroundTaskExecutor backgroundTaskExecutor
    ) {
        Objects.requireNonNull(kanjiLookupService, "kanjiLookupService must not be null");
        Objects.requireNonNull(localizationManager, "localizationManager must not be null");
        Objects.requireNonNull(themeManager, "themeManager must not be null");
        Objects.requireNonNull(backgroundTaskExecutor, "backgroundTaskExecutor must not be null");

        if (kanjiChar == null || kanjiChar.isBlank()) {
            return;
        }
        String trimmedKanji = kanjiChar.trim();

        Dialog<Void> dialog = new Dialog<>();
        dialog.setTitle(localizationManager.get("kanji.dialog.title", trimmedKanji));
        dialog.initModality(Modality.WINDOW_MODAL);
        if (owner != null) {
            dialog.initOwner(owner);
        }

        DialogPane dialogPane = dialog.getDialogPane();
        themeManager.applyTheme(dialogPane);

        ButtonType closeType = new ButtonType(
                localizationManager.get("common.close"), ButtonBar.ButtonData.CANCEL_CLOSE);
        dialogPane.getButtonTypes().setAll(closeType);

        KanjiInspectorContent content = buildContent(
                trimmedKanji,
                kanjiLookupService,
                localizationManager,
                backgroundTaskExecutor
        );
        dialogPane.setContent(content.root());
        dialogPane.setPrefWidth(520);
        dialog.showAndWait();
    }

    /**
     * Xây dựng khối nội dung chi tiết chữ Hán và kích hoạt tra cứu nền ngay lập tức.
     * Tách riêng khỏi Dialog để thuận tiện cho kiểm thử giao diện và chụp ảnh xác minh.
     *
     * @param kanjiChar ký tự chữ Hán cần hiển thị
     * @param kanjiLookupService dịch vụ tra cứu Kanji
     * @param localizationManager trình quản lý đa ngôn ngữ
     * @param backgroundTaskExecutor bộ thực thi tác vụ nền
     * @return đối tượng gói nút gốc và các điều khiển trạng thái chính
     */
    public static KanjiInspectorContent buildContent(
            String kanjiChar,
            KanjiLookupService kanjiLookupService,
            LocalizationManager localizationManager,
            BackgroundTaskExecutor backgroundTaskExecutor
    ) {
        Objects.requireNonNull(kanjiLookupService, "kanjiLookupService must not be null");
        Objects.requireNonNull(localizationManager, "localizationManager must not be null");
        Objects.requireNonNull(backgroundTaskExecutor, "backgroundTaskExecutor must not be null");

        String trimmedKanji = kanjiChar == null ? "" : kanjiChar.trim();

        VBox root = new VBox(14);
        root.getStyleClass().add("kanji-dialog-root");
        root.setPrefWidth(480);

        // Khối tiêu đề: chữ Hán lớn bằng Noto Sans JP bên trái và nhóm huy hiệu siêu dữ liệu bên phải
        Label heroLabel = new Label(trimmedKanji);
        heroLabel.getStyleClass().add("kanji-dialog-hero");

        FlowPane badgeFlow = new FlowPane(8, 8);
        badgeFlow.setAlignment(Pos.CENTER_LEFT);

        Label sourceBadge = new Label();
        sourceBadge.getStyleClass().add("badge");

        Label strokesBadge = new Label();
        strokesBadge.getStyleClass().add("badge");

        Label jlptBadge = new Label();
        jlptBadge.getStyleClass().addAll("badge", "badge-accent");

        Label gradeBadge = new Label();
        gradeBadge.getStyleClass().add("badge");

        VBox headerMetaBox = new VBox(10);
        headerMetaBox.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(headerMetaBox, Priority.ALWAYS);

        Label titleHeading = new Label(localizationManager.get("kanji.dialog.title", trimmedKanji));
        titleHeading.getStyleClass().add("section-title");
        titleHeading.setWrapText(true);

        headerMetaBox.getChildren().addAll(titleHeading, badgeFlow);

        HBox headerRow = new HBox(16, heroLabel, headerMetaBox);
        headerRow.setAlignment(Pos.CENTER_LEFT);

        // Thanh tải dữ liệu bất đồng bộ
        ProgressIndicator spinner = new ProgressIndicator();
        spinner.setPrefSize(18, 18);
        Label loadingLabel = new Label(localizationManager.get("kanji.dialog.loading"));
        loadingLabel.getStyleClass().add("muted-label");
        HBox loadingRow = new HBox(8, spinner, loadingLabel);
        loadingRow.setAlignment(Pos.CENTER_LEFT);

        // Nhãn thông báo trạng thái hoặc không tìm thấy
        Label statusMessageLabel = new Label();
        statusMessageLabel.getStyleClass().add("muted-label");
        statusMessageLabel.setWrapText(true);
        statusMessageLabel.setVisible(false);
        statusMessageLabel.setManaged(false);

        // Khối chi tiết: bộ thủ, âm On, âm Kun và nghĩa
        VBox detailsBox = new VBox(10);
        detailsBox.setVisible(false);
        detailsBox.setManaged(false);

        Label radicalsHeading = new Label(localizationManager.get("kanji.dialog.radicals"));
        radicalsHeading.getStyleClass().add("study-detail-heading");
        Label radicalsValue = new Label();
        radicalsValue.getStyleClass().addAll("study-detail-body", "japanese-text");
        radicalsValue.setWrapText(true);
        VBox radicalsBlock = new VBox(4, radicalsHeading, radicalsValue);
        radicalsBlock.getStyleClass().add("study-detail-block");

        Label onyomiHeading = new Label(localizationManager.get("kanji.dialog.onyomi"));
        onyomiHeading.getStyleClass().add("study-detail-heading");
        Label onyomiValue = new Label();
        onyomiValue.getStyleClass().addAll("study-detail-body", "japanese-text");
        onyomiValue.setWrapText(true);
        VBox onyomiBlock = new VBox(4, onyomiHeading, onyomiValue);
        onyomiBlock.getStyleClass().add("study-detail-block");

        Label kunyomiHeading = new Label(localizationManager.get("kanji.dialog.kunyomi"));
        kunyomiHeading.getStyleClass().add("study-detail-heading");
        Label kunyomiValue = new Label();
        kunyomiValue.getStyleClass().addAll("study-detail-body", "japanese-text");
        kunyomiValue.setWrapText(true);
        VBox kunyomiBlock = new VBox(4, kunyomiHeading, kunyomiValue);
        kunyomiBlock.getStyleClass().add("study-detail-block");

        Label meaningsHeading = new Label(localizationManager.get("kanji.dialog.meanings"));
        meaningsHeading.getStyleClass().add("study-detail-heading");
        Label meaningsValue = new Label();
        meaningsValue.getStyleClass().add("study-detail-body");
        meaningsValue.setWrapText(true);
        VBox meaningsBlock = new VBox(4, meaningsHeading, meaningsValue);
        meaningsBlock.getStyleClass().add("study-detail-block");

        detailsBox.getChildren().addAll(radicalsBlock, onyomiBlock, kunyomiBlock, meaningsBlock);

        // Thanh hành động: nút tải chi tiết trực tuyến (chỉ bật khi người dùng đã bật opt-in trong Cài đặt)
        Button fetchOnlineButton = new Button(localizationManager.get("kanji.dialog.fetchOnline"));
        fetchOnlineButton.getStyleClass().add("secondary-button");

        boolean onlineEnabled = kanjiLookupService.isOnlineLookupEnabled();
        fetchOnlineButton.setDisable(!onlineEnabled);
        if (!onlineEnabled) {
            fetchOnlineButton.setTooltip(new Tooltip(localizationManager.get("kanji.dialog.onlineDisabledHint")));
        }

        Label onlineHintLabel = new Label(localizationManager.get("kanji.dialog.onlineDisabledHint"));
        onlineHintLabel.getStyleClass().add("muted-label");
        onlineHintLabel.setWrapText(true);
        onlineHintLabel.setVisible(!onlineEnabled);
        onlineHintLabel.setManaged(!onlineEnabled);

        HBox actionRow = new HBox(10, fetchOnlineButton);
        actionRow.setAlignment(Pos.CENTER_LEFT);

        root.getChildren().addAll(
                headerRow,
                new Separator(),
                loadingRow,
                statusMessageLabel,
                detailsBox,
                actionRow,
                onlineHintLabel
        );

        Runnable setLoadingState = () -> {
            loadingRow.setVisible(true);
            loadingRow.setManaged(true);
            statusMessageLabel.setVisible(false);
            statusMessageLabel.setManaged(false);
            if (onlineEnabled) {
                fetchOnlineButton.setDisable(true);
            }
        };

        java.util.function.Consumer<Optional<KanjiInfo>> applyResult = resultOpt -> {
            loadingRow.setVisible(false);
            loadingRow.setManaged(false);
            fetchOnlineButton.setDisable(!kanjiLookupService.isOnlineLookupEnabled());

            if (resultOpt.isEmpty()) {
                detailsBox.setVisible(false);
                detailsBox.setManaged(false);
                badgeFlow.getChildren().clear();
                statusMessageLabel.setText(localizationManager.get("kanji.dialog.notFound"));
                statusMessageLabel.setVisible(true);
                statusMessageLabel.setManaged(true);
                return;
            }

            KanjiInfo info = resultOpt.get();
            badgeFlow.getChildren().clear();

            applySourceBadge(sourceBadge, info.source(), localizationManager);
            badgeFlow.getChildren().add(sourceBadge);

            if (info.strokes() > 0) {
                strokesBadge.setText(localizationManager.get("kanji.dialog.strokes", info.strokes()));
                badgeFlow.getChildren().add(strokesBadge);
            }
            if (info.jlptLevel() != null) {
                jlptBadge.setText(localizationManager.get("kanji.dialog.jlpt", info.jlptLevel()));
                badgeFlow.getChildren().add(jlptBadge);
            }
            if (info.grade() != null) {
                gradeBadge.setText(localizationManager.get("kanji.dialog.grade", info.grade()));
                badgeFlow.getChildren().add(gradeBadge);
            }

            String none = localizationManager.get("common.none");
            radicalsValue.setText(formatList(info.radicals(), ", ", none));
            onyomiValue.setText(formatList(info.onyomi(), " / ", none));
            kunyomiValue.setText(formatList(info.kunyomi(), " / ", none));
            meaningsValue.setText(formatList(info.meanings(), ", ", none));

            detailsBox.setVisible(true);
            detailsBox.setManaged(true);
        };

        fetchOnlineButton.setOnAction(event -> {
            setLoadingState.run();
            backgroundTaskExecutor.runAsync(
                    () -> kanjiLookupService.refreshOnline(trimmedKanji),
                    refreshed -> {
                        applyResult.accept(refreshed);
                        if (refreshed.isEmpty() || refreshed.get().source() != KanjiDataSource.ONLINE_API) {
                            statusMessageLabel.setText(localizationManager.get("kanji.dialog.onlineFailed"));
                            statusMessageLabel.setVisible(true);
                            statusMessageLabel.setManaged(true);
                        }
                    },
                    error -> {
                        loadingRow.setVisible(false);
                        loadingRow.setManaged(false);
                        fetchOnlineButton.setDisable(!kanjiLookupService.isOnlineLookupEnabled());
                        statusMessageLabel.setText(localizationManager.get("kanji.dialog.onlineFailed"));
                        statusMessageLabel.setVisible(true);
                        statusMessageLabel.setManaged(true);
                    }
            );
        });

        // Chạy tra cứu ban đầu hoàn toàn trên luồng nền (không bao giờ chặn luồng giao diện JavaFX)
        setLoadingState.run();
        backgroundTaskExecutor.runAsync(
                () -> kanjiLookupService.lookup(trimmedKanji),
                applyResult,
                error -> {
                    loadingRow.setVisible(false);
                    loadingRow.setManaged(false);
                    fetchOnlineButton.setDisable(!kanjiLookupService.isOnlineLookupEnabled());
                    statusMessageLabel.setText(localizationManager.get("kanji.dialog.notFound"));
                    statusMessageLabel.setVisible(true);
                    statusMessageLabel.setManaged(true);
                }
        );

        return new KanjiInspectorContent(
                root,
                heroLabel,
                sourceBadge,
                strokesBadge,
                jlptBadge,
                onyomiValue,
                kunyomiValue,
                meaningsValue,
                fetchOnlineButton,
                detailsBox,
                statusMessageLabel
        );
    }

    /**
     * Tạo khối dải chip chữ Hán có thể nhấp để tra cứu chi tiết từng ký tự Kanji trong một chuỗi tiếng Nhật.
     *
     * @param sourceText văn bản nguồn (ví dụ: từ vựng của thẻ hoặc token đang chọn)
     * @param ownerSupplier hàm lấy cửa sổ cha khi người dùng nhấp mở hộp thoại
     * @param kanjiLookupService dịch vụ tra cứu Kanji (nếu null sẽ trả về null)
     * @param localizationManager trình quản lý đa ngôn ngữ
     * @param themeManager trình quản lý chủ đề
     * @param backgroundTaskExecutor bộ thực thi tác vụ nền
     * @return VBox chứa dải chip Kanji hoặc null nếu văn bản không có chữ Hán
     */
    public static VBox createKanjiChipSection(
            String sourceText,
            Supplier<Window> ownerSupplier,
            KanjiLookupService kanjiLookupService,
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
                    backgroundTaskExecutor
            ));
            chipsPane.getChildren().add(chip);
        }

        sectionBox.getChildren().addAll(heading, chipsPane);
        return sectionBox;
    }

    private static void applySourceBadge(
            Label badge,
            KanjiDataSource source,
            LocalizationManager localizationManager
    ) {
        badge.getStyleClass().removeAll("kanji-badge-offline", "kanji-badge-cache", "kanji-badge-online");
        switch (source) {
            case OFFLINE_DATASET -> {
                badge.setText(localizationManager.get("kanji.source.offline"));
                badge.getStyleClass().add("kanji-badge-offline");
            }
            case ONLINE_CACHE -> {
                badge.setText(localizationManager.get("kanji.source.cache"));
                badge.getStyleClass().add("kanji-badge-cache");
            }
            case ONLINE_API -> {
                badge.setText(localizationManager.get("kanji.source.online"));
                badge.getStyleClass().add("kanji-badge-online");
            }
        }
    }

    private static String formatList(List<String> values, String delimiter, String fallback) {
        if (values == null || values.isEmpty()) {
            return fallback;
        }
        return String.join(delimiter, values);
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
            Label onyomiValue,
            Label kunyomiValue,
            Label meaningsValue,
            Button fetchOnlineButton,
            VBox detailsBox,
            Label statusMessageLabel
    ) {
    }
}
