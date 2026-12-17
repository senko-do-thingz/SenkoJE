package com.senkoje.presentation.theme;

import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.paint.Paint;
import javafx.scene.text.Font;
import javafx.scene.text.Text;

/**
 * Tiện ích cho phép bôi đen và sao chép (Ctrl+C / Cmd+C / chuột phải Copy) trực tiếp trên mọi {@link Label}
 * nội dung học tập mà vẫn giữ nguyên 100% thực thể {@link Label}, ID FXML và thuộc tính {@code textProperty()}
 * cho toàn bộ bộ kiểm thử tự động và liên kết đa ngôn ngữ.
 */
public final class SelectableTextHelper {

    /** Lớp CSS nhận diện vùng văn bản chỉ đọc có thể bôi đen mượt mà không chặn cuộn trang. */
    public static final String SELECTABLE_TEXT_AREA_STYLE_CLASS = "selectable-text-area";

    private static final String SELECTABLE_INSTALLED_KEY = "senko.selectable.installed";
    private static final String SELECTABLE_TEXT_AREA_KEY = "senko.selectable.textArea";

    private static final double HORIZONTAL_TEXT_PADDING = 10.0;
    private static final double VERTICAL_TEXT_PADDING = 6.0;
    private static final double MIN_TEXT_HEIGHT = 20.0;

    private SelectableTextHelper() {
    }

    /**
     * Nâng cấp một {@link Label} để hỗ trợ bôi đen bằng chuột và sao chép bằng bàn phím/menu chuột phải
     * thông qua một {@link TextArea} chỉ đọc gắn vào thuộc tính graphic.
     * An toàn khi gọi nhiều lần (idempotent).
     *
     * @param label nhãn nội dung cần cho phép bôi đen
     */
    public static void makeSelectable(Label label) {
        if (label == null || Boolean.TRUE.equals(label.getProperties().get(SELECTABLE_INSTALLED_KEY))) {
            return;
        }
        label.getProperties().put(SELECTABLE_INSTALLED_KEY, Boolean.TRUE);

        TextArea textArea = new TextArea();
        textArea.setEditable(false);
        textArea.setWrapText(label.isWrapText());
        textArea.setFocusTraversable(false);
        textArea.setPrefRowCount(1);
        textArea.setPrefColumnCount(1);
        textArea.setMinWidth(0.0);
        textArea.setMaxWidth(Double.MAX_VALUE);
        textArea.setCursor(Cursor.TEXT);
        textArea.getStyleClass().add(SELECTABLE_TEXT_AREA_STYLE_CLASS);

        textArea.textProperty().bind(Bindings.createStringBinding(
                () -> label.getText() == null ? "" : label.getText(),
                label.textProperty()
        ));
        textArea.fontProperty().bind(label.fontProperty());
        textArea.wrapTextProperty().bind(label.wrapTextProperty());

        label.getProperties().put(SELECTABLE_TEXT_AREA_KEY, textArea);
        label.setGraphic(textArea);
        label.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        label.setGraphicTextGap(0.0);
        label.setMinHeight(Region.USE_PREF_SIZE);

        applyTextFillStyle(label, textArea);
        label.textFillProperty().addListener((obs, oldFill, newFill) -> applyTextFillStyle(label, textArea));

        // Cho phép nhận tiêu điểm khi người dùng bấm/kéo chuột để dùng Ctrl+C / Cmd+C và xóa bôi đen khi rời tiêu điểm
        textArea.addEventHandler(MouseEvent.MOUSE_PRESSED, event -> textArea.requestFocus());
        textArea.focusedProperty().addListener((obs, wasFocused, isFocused) -> {
            if (!Boolean.TRUE.equals(isFocused)) {
                textArea.deselect();
            }
        });

        Runnable updateMetrics = () -> updateAutoMetrics(label, textArea);
        label.textProperty().addListener((obs, oldText, newText) -> {
            textArea.deselect();
            updateMetrics.run();
        });
        label.fontProperty().addListener((obs, oldFont, newFont) -> updateMetrics.run());
        label.widthProperty().addListener((obs, oldWidth, newWidth) -> updateMetrics.run());
        label.wrapTextProperty().addListener((obs, oldWrap, newWrap) -> updateMetrics.run());
        label.parentProperty().addListener((obs, oldParent, newParent) -> {
            attachParentMetricListeners(newParent, updateMetrics);
            updateMetrics.run();
        });
        attachParentMetricListeners(label.getParent(), updateMetrics);
        label.visibleProperty().addListener((obs, oldVisible, newVisible) -> {
            if (Boolean.TRUE.equals(newVisible)) {
                updateMetrics.run();
            }
        });
        label.sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene != null) {
                Platform.runLater(() -> {
                    applyTextFillStyle(label, textArea);
                    updateMetrics.run();
                });
            }
        });

        updateMetrics.run();
    }

    /**
     * Nâng cấp hàng loạt nhiều {@link Label} nội dung để hỗ trợ bôi đen và sao chép.
     *
     * @param labels danh sách nhãn cần nâng cấp (bỏ qua phần tử null)
     */
    public static void makeSelectable(Label... labels) {
        if (labels == null) {
            return;
        }
        for (Label label : labels) {
            makeSelectable(label);
        }
    }

    /**
     * Lấy {@link TextArea} chỉ đọc được nhúng trong một {@link Label} đã gắn {@link #makeSelectable(Label)}.
     *
     * @param label nhãn cần tra cứu
     * @return TextArea nhúng hoặc null nếu nhãn chưa được nâng cấp
     */
    public static TextArea getSelectableTextArea(Label label) {
        if (label == null) {
            return null;
        }
        Object raw = label.getProperties().get(SELECTABLE_TEXT_AREA_KEY);
        return raw instanceof TextArea area ? area : null;
    }

    /**
     * Kiểm tra trong cây nút con có vùng văn bản bôi đen nào đang có đoạn chữ được chọn hay không
     * (hữu ích để không kích hoạt hành động nhấp hàng khi người dùng vừa kéo chuột bôi đen chữ).
     *
     * @param root nút gốc cần kiểm tra
     * @return true nếu có ít nhất một vùng văn bản đang được bôi đen
     */
    public static boolean hasActiveSelection(Node root) {
        if (root == null) {
            return false;
        }
        if (root instanceof TextArea area
                && area.getStyleClass().contains(SELECTABLE_TEXT_AREA_STYLE_CLASS)
                && area.getSelectedText() != null
                && !area.getSelectedText().isEmpty()) {
            return true;
        }
        if (root instanceof Label label) {
            TextArea embedded = getSelectableTextArea(label);
            if (embedded != null && embedded.getSelectedText() != null && !embedded.getSelectedText().isEmpty()) {
                return true;
            }
        }
        if (root instanceof Parent parent) {
            for (Node child : parent.getChildrenUnmodifiable()) {
                if (hasActiveSelection(child)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void applyTextFillStyle(Label label, TextArea textArea) {
        Paint fill = label.getTextFill();
        if (fill instanceof Color color) {
            int r = (int) Math.round(color.getRed() * 255.0);
            int g = (int) Math.round(color.getGreen() * 255.0);
            int b = (int) Math.round(color.getBlue() * 255.0);
            double a = color.getOpacity();
            textArea.setStyle(String.format(
                    java.util.Locale.ROOT,
                    "-fx-text-fill: rgba(%d, %d, %d, %.4f);",
                    r, g, b, a
            ));
        } else {
            textArea.setStyle("");
        }
    }

    private static void attachParentMetricListeners(Parent parent, Runnable updateMetrics) {
        if (parent instanceof FlowPane parentFlow) {
            parentFlow.widthProperty().addListener((obs, oldW, newW) -> updateMetrics.run());
            parentFlow.prefWrapLengthProperty().addListener((obs, oldWrap, newWrap) -> updateMetrics.run());
            return;
        }
        if (parent instanceof HBox parentHBox) {
            parentHBox.widthProperty().addListener((obs, oldW, newW) -> updateMetrics.run());
            parentHBox.parentProperty().addListener((obs, oldGp, newGp) -> {
                if (newGp instanceof FlowPane ancestorFlow) {
                    ancestorFlow.widthProperty().addListener((fObs, oldW, newW) -> updateMetrics.run());
                    ancestorFlow.prefWrapLengthProperty().addListener((fObs, oldWrap, newWrap) -> updateMetrics.run());
                    updateMetrics.run();
                }
            });
            if (parentHBox.getParent() instanceof FlowPane ancestorFlow) {
                ancestorFlow.widthProperty().addListener((fObs, oldW, newW) -> updateMetrics.run());
                ancestorFlow.prefWrapLengthProperty().addListener((fObs, oldWrap, newWrap) -> updateMetrics.run());
            }
            return;
        }
        if (parent instanceof Region parentRegion) {
            parentRegion.widthProperty().addListener((obs, oldW, newW) -> updateMetrics.run());
        }
    }

    private static double resolveFlowPaneAvailableWidth(FlowPane flowPane, Node child) {
        double flowWidth = flowPane.getWidth();
        if (flowWidth <= 20.0) {
            flowWidth = flowPane.getPrefWrapLength();
        }
        if (flowWidth <= 20.0) {
            return 0.0;
        }
        double insets = flowPane.snappedLeftInset() + flowPane.snappedRightInset();
        if (child instanceof Region childRegion) {
            insets += childRegion.snappedLeftInset() + childRegion.snappedRightInset();
        }
        return Math.max(0.0, flowWidth - insets);
    }

    private static double resolveInlineFlowCap(Label label) {
        Parent parent = label.getParent();
        if (parent instanceof FlowPane parentFlow) {
            return resolveFlowPaneAvailableWidth(parentFlow, label);
        }
        if (parent instanceof HBox parentHBox && parentHBox.getParent() instanceof FlowPane ancestorFlow) {
            double cap = resolveFlowPaneAvailableWidth(ancestorFlow, parentHBox);
            if (cap <= 20.0) {
                return 0.0;
            }
            double siblingsWidth = 0.0;
            int visibleCount = 0;
            for (Node sibling : parentHBox.getChildren()) {
                if (!sibling.isManaged() || !sibling.isVisible()) {
                    continue;
                }
                visibleCount++;
                if (sibling != label) {
                    double width = sibling.getLayoutBounds().getWidth();
                    if (width <= 0.0) {
                        width = sibling.prefWidth(-1);
                    }
                    siblingsWidth += Math.max(0.0, width);
                }
            }
            double spacing = visibleCount > 1 ? parentHBox.getSpacing() * (visibleCount - 1) : 0.0;
            return Math.max(24.0, cap - siblingsWidth - spacing
                    - label.snappedLeftInset() - label.snappedRightInset());
        }
        return 0.0;
    }

    private static void updateAutoMetrics(Label label, TextArea textArea) {
        String content = label.getText();
        Font font = label.getFont() != null ? label.getFont() : Font.getDefault();

        // Đo chiều rộng tự nhiên trên một dòng để các nhãn ngắn nằm trong FlowPane/HBox không chiếm hết hàng
        Text singleLineProbe = new Text(content == null || content.isEmpty() ? " " : content);
        singleLineProbe.setFont(font);
        double singleLineWidth = Math.ceil(singleLineProbe.getLayoutBounds().getWidth()) + HORIZONTAL_TEXT_PADDING;

        double inlineFlowCap = resolveInlineFlowCap(label);
        double effectiveWrapWidth = 0.0;

        if (inlineFlowCap > 20.0) {
            // Trong FlowPane/HBox nội tuyến: giữ chiều rộng gọn theo chữ khi đủ chỗ, chỉ xuống dòng khi vượt khung cha
            if (label.isWrapText() && singleLineWidth > inlineFlowCap) {
                effectiveWrapWidth = Math.max(24.0, inlineFlowCap - HORIZONTAL_TEXT_PADDING);
                textArea.setPrefWidth(inlineFlowCap);
            } else {
                textArea.setPrefWidth(singleLineWidth);
            }
        } else {
            double availableWidth = label.getWidth() - label.snappedLeftInset() - label.snappedRightInset();
            if (availableWidth <= 20.0 && label.getPrefWidth() > 20.0) {
                availableWidth = label.getPrefWidth() - label.snappedLeftInset() - label.snappedRightInset();
            }
            // Khi nhãn nằm trong VBox, ưu tiên chiều rộng thực tế của VBox cha để không bị khóa ở chiều rộng hẹp cũ
            if (label.isWrapText() && label.getParent() instanceof VBox parentVBox) {
                double parentWidth = parentVBox.getWidth()
                        - parentVBox.snappedLeftInset()
                        - parentVBox.snappedRightInset()
                        - label.snappedLeftInset()
                        - label.snappedRightInset();
                if (parentWidth > Math.max(20.0, availableWidth)) {
                    availableWidth = parentWidth;
                }
            }

            if (label.isWrapText() && availableWidth > 20.0 && singleLineWidth > availableWidth) {
                effectiveWrapWidth = Math.max(24.0, availableWidth - HORIZONTAL_TEXT_PADDING);
                textArea.setPrefWidth(availableWidth);
            } else {
                textArea.setPrefWidth(singleLineWidth);
            }
        }

        Text heightProbe = new Text(content == null || content.isEmpty() ? " " : content);
        heightProbe.setFont(font);
        if (effectiveWrapWidth > 0.0) {
            heightProbe.setWrappingWidth(effectiveWrapWidth);
        }

        double measuredHeight = Math.ceil(heightProbe.getLayoutBounds().getHeight());
        double totalHeight = Math.max(MIN_TEXT_HEIGHT, measuredHeight + VERTICAL_TEXT_PADDING);
        textArea.setPrefHeight(totalHeight);
        textArea.setMinHeight(Region.USE_PREF_SIZE);
        textArea.setMaxHeight(Region.USE_PREF_SIZE);
    }
}
