package com.senkoje.domain.fsrs.optimizer;

import com.senkoje.domain.fsrs.FsrsParameters;
import java.util.Arrays;

/**
 * Định nghĩa cận dưới và cận trên hợp lệ cho toàn bộ 21 trọng số FSRS-6 (w0 đến w20) trong quá trình tối ưu hóa.
 *
 * <p>Nguồn tham chiếu các cận trọng số:
 * <ul>
 *   <li>open-spaced-repetition/py-fsrs phiên bản v6.3.5 (tệp {@code fsrs/scheduler.py},
 *       hằng số {@code LOWER_BOUNDS_PARAMETERS} và {@code UPPER_BOUNDS_PARAMETERS})</li>
 *   <li>open-spaced-repetition/fsrs-rs phiên bản v7.0.0 (tệp {@code src/parameter_clipper_v6.rs},
 *       hàm {@code clip_fsrs6_parameters} với {@code S_MIN = 0.001}, {@code INIT_S_MAX = 100.0},
 *       {@code D_MIN = 1.0}, {@code D_MAX = 10.0} và trần tĩnh 2.0 cho w17, w18; cận dưới w19 giữ ở 0.0 theo py-fsrs v6.3.5)</li>
 * </ul>
 *
 * <p>Mọi cận đều bảo toàn toàn bộ bất biến khởi tạo của {@link FsrsParameters}:
 * w0 đến w3 luôn dương ({@code >= 0.001}) và trọng số suy giảm w20 luôn dương ({@code >= 0.1}).
 */
public final class FsrsParameterBounds {

    public static final String REFERENCE_SOURCE =
            "open-spaced-repetition/py-fsrs v6.3.5 & open-spaced-repetition/fsrs-rs v7.0.0 (parameter_clipper_v6.rs)";

    private static final double INITIAL_STABILITY_MAX = 100.0;

    // Cận dưới chuẩn cho 21 trọng số FSRS-6 (w0..w20)
    private static final double[] LOWER_BOUNDS = {
            FsrsParameters.STABILITY_MIN,  // w0: độ ổn định khởi đầu Again
            FsrsParameters.STABILITY_MIN,  // w1: độ ổn định khởi đầu Hard
            FsrsParameters.STABILITY_MIN,  // w2: độ ổn định khởi đầu Good
            FsrsParameters.STABILITY_MIN,  // w3: độ ổn định khởi đầu Easy
            FsrsParameters.MIN_DIFFICULTY, // w4: nền độ khó khởi đầu
            0.001,                         // w5: hệ số mũ độ khó khởi đầu
            0.001,                         // w6: hệ số thay đổi độ khó
            0.001,                         // w7: hệ số hồi quy trung bình độ khó
            0.0,                           // w8: hệ số tăng trưởng độ ổn định khi nhớ
            0.0,                           // w9: số mũ suy giảm theo độ ổn định khi nhớ
            0.001,                         // w10: hệ số ảnh hưởng của xác suất nhớ khi nhớ
            0.001,                         // w11: hệ số nền độ ổn định sau khi quên
            0.001,                         // w12: số mũ độ khó sau khi quên
            0.001,                         // w13: số mũ độ ổn định sau khi quên
            0.0,                           // w14: hệ số ảnh hưởng của xác suất nhớ sau khi quên
            0.0,                           // w15: hệ số phạt đánh giá Hard
            1.0,                           // w16: hệ số thưởng đánh giá Easy
            0.0,                           // w17: hệ số tăng trưởng ngắn hạn trong ngày
            0.0,                           // w18: độ dịch đánh giá ngắn hạn trong ngày
            0.0,                           // w19: số mũ suy giảm hiệu quả ôn lặp trong ngày
            0.1                            // w20: hệ số suy giảm đường cong quên FSRS-6
    };

    // Cận trên chuẩn cho 21 trọng số FSRS-6 (w0..w20)
    private static final double[] UPPER_BOUNDS = {
            INITIAL_STABILITY_MAX,         // w0
            INITIAL_STABILITY_MAX,         // w1
            INITIAL_STABILITY_MAX,         // w2
            INITIAL_STABILITY_MAX,         // w3
            FsrsParameters.MAX_DIFFICULTY, // w4
            4.0,                           // w5
            4.0,                           // w6
            0.75,                          // w7
            4.5,                           // w8
            0.8,                           // w9
            3.5,                           // w10
            5.0,                           // w11
            0.25,                          // w12
            0.9,                           // w13
            4.0,                           // w14
            1.0,                           // w15
            6.0,                           // w16
            2.0,                           // w17
            2.0,                           // w18
            0.8,                           // w19
            0.8                            // w20
    };

    private FsrsParameterBounds() {
    }

    /**
     * Trả về cận dưới hợp lệ của trọng số tại chỉ số xác định từ 0 đến 20.
     *
     * @param index chỉ số trọng số (0 đến 20)
     * @return giá trị cận dưới
     */
    public static double lowerBound(int index) {
        validateIndex(index);
        return LOWER_BOUNDS[index];
    }

    /**
     * Trả về cận trên hợp lệ của trọng số tại chỉ số xác định từ 0 đến 20.
     *
     * @param index chỉ số trọng số (0 đến 20)
     * @return giá trị cận trên
     */
    public static double upperBound(int index) {
        validateIndex(index);
        return UPPER_BOUNDS[index];
    }

    /**
     * Trả về bản sao phòng thủ của mảng 21 cận dưới.
     *
     * @return mảng gồm 21 cận dưới
     */
    public static double[] lowerBoundsCopy() {
        return Arrays.copyOf(LOWER_BOUNDS, LOWER_BOUNDS.length);
    }

    /**
     * Trả về bản sao phòng thủ của mảng 21 cận trên.
     *
     * @return mảng gồm 21 cận trên
     */
    public static double[] upperBoundsCopy() {
        return Arrays.copyOf(UPPER_BOUNDS, UPPER_BOUNDS.length);
    }

    /**
     * Giới hạn một trọng số đơn lẻ vào đúng đoạn [cận dưới, cận trên] tương ứng.
     * Nếu giá trị là NaN sẽ thay bằng trọng số mặc định trước khi kẹp biên để tránh lan truyền lỗi số học.
     *
     * @param index chỉ số trọng số (0 đến 20)
     * @param value giá trị trọng số cần kẹp biên
     * @return giá trị hợp lệ nằm trong đoạn biên
     */
    public static double clamp(int index, double value) {
        validateIndex(index);
        double safeValue = Double.isNaN(value) ? FsrsParameters.defaults().weight(index) : value;
        return Math.max(LOWER_BOUNDS[index], Math.min(UPPER_BOUNDS[index], safeValue));
    }

    /**
     * Trả về mảng mới gồm 21 trọng số đã được kẹp biên hợp lệ.
     *
     * @param weights mảng 21 trọng số đầu vào
     * @return mảng mới gồm 21 trọng số đã kẹp biên
     */
    public static double[] clampAll(double[] weights) {
        validateWeightArray(weights);
        double[] clamped = new double[FsrsParameters.PARAMETER_COUNT];
        for (int i = 0; i < FsrsParameters.PARAMETER_COUNT; i++) {
            clamped[i] = clamp(i, weights[i]);
        }
        return clamped;
    }

    /**
     * Kẹp biên trực tiếp trên mảng 21 trọng số đầu vào để giảm cấp phát bộ nhớ trong vòng lặp tối ưu.
     *
     * @param weights mảng 21 trọng số cần kẹp biên tại chỗ
     */
    public static void clampInPlace(double[] weights) {
        validateWeightArray(weights);
        for (int i = 0; i < FsrsParameters.PARAMETER_COUNT; i++) {
            weights[i] = clamp(i, weights[i]);
        }
    }

    /**
     * Kiểm tra toàn bộ 21 trọng số có hữu hạn và nằm trong đoạn biên cho phép hay không.
     *
     * @param weights mảng 21 trọng số cần kiểm tra
     * @return true nếu tất cả trọng số đều hợp lệ trong biên
     */
    public static boolean isWithinBounds(double[] weights) {
        validateWeightArray(weights);
        for (int i = 0; i < FsrsParameters.PARAMETER_COUNT; i++) {
            double value = weights[i];
            if (!Double.isFinite(value) || value < LOWER_BOUNDS[i] || value > UPPER_BOUNDS[i]) {
                return false;
            }
        }
        return true;
    }

    /**
     * Kiểm tra toàn bộ 21 trọng số của một đối tượng FsrsParameters có nằm trong đoạn biên hay không.
     *
     * @param parameters bộ tham số FSRS-6 cần kiểm tra
     * @return true nếu toàn bộ trọng số nằm trong đoạn biên chuẩn
     */
    public static boolean isWithinBounds(FsrsParameters parameters) {
        if (parameters == null) {
            throw new IllegalArgumentException("parameters must not be null");
        }
        return isWithinBounds(parameters.weightsCopy());
    }

    private static void validateIndex(int index) {
        if (index < 0 || index >= FsrsParameters.PARAMETER_COUNT) {
            throw new IllegalArgumentException(
                    "Parameter index must be between 0 and " + (FsrsParameters.PARAMETER_COUNT - 1)
            );
        }
    }

    private static void validateWeightArray(double[] weights) {
        if (weights == null || weights.length != FsrsParameters.PARAMETER_COUNT) {
            throw new IllegalArgumentException(
                    "FSRS-6 requires exactly " + FsrsParameters.PARAMETER_COUNT + " parameters"
            );
        }
    }
}
