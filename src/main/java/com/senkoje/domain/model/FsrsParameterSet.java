package com.senkoje.domain.model;

import com.senkoje.domain.fsrs.FsrsParameters;
import java.time.Instant;
import java.util.Arrays;
import java.util.Locale;
import java.util.Objects;

/**
 * Thực thể miền bất biến đại diện cho một bộ 21 trọng số FSRS-6 cá nhân hóa
 * được lưu cho từng ngôn ngữ đang học (JA hoặc EN) kèm các chỉ số đánh giá kiểm định.
 *
 * <p>Bộ trọng số mặc định ({@link FsrsParameters#DEFAULT_PARAMETER_VERSION}) không bao giờ lưu
 * trong bảng {@code fsrs_parameter_sets}; không có bản ghi đang kích hoạt nghĩa là dùng mặc định.
 *
 * @param id mã định danh tự tăng trong SQLite (null trước khi lưu)
 * @param targetLanguage ngôn ngữ mục tiêu áp dụng bộ tham số (JA hoặc EN)
 * @param parameterVersion mã phiên bản bộ tham số duy nhất (ví dụ fsrs-6-user-ja-20260501120000)
 * @param weights mảng 21 trọng số FSRS-6 (w0 đến w20) đã kiểm tra bất biến hợp lệ
 * @param source nguồn gốc tạo bộ tham số (OPTIMIZED hoặc MANUAL_IMPORT)
 * @param reviewCount số lượt ôn huấn luyện hợp lệ được sử dụng
 * @param cardCount số thẻ hợp lệ được sử dụng
 * @param logLossBefore giá trị log loss kiểm định trước tối ưu (có thể null)
 * @param logLossAfter giá trị log loss kiểm định sau tối ưu (có thể null)
 * @param rmseBefore giá trị RMSE 20 nhóm kiểm định trước tối ưu (có thể null)
 * @param rmseAfter giá trị RMSE 20 nhóm kiểm định sau tối ưu (có thể null)
 * @param active cho biết bộ tham số này có đang được kích hoạt cho ngôn ngữ tương ứng hay không
 * @param createdAt thời điểm tạo bản ghi theo UTC
 */
public record FsrsParameterSet(
        Long id,
        TargetLanguage targetLanguage,
        String parameterVersion,
        double[] weights,
        Source source,
        int reviewCount,
        int cardCount,
        Double logLossBefore,
        Double logLossAfter,
        Double rmseBefore,
        Double rmseAfter,
        boolean active,
        Instant createdAt
) {

    /**
     * Nguồn gốc hình thành của một bộ tham số FSRS-6 đã lưu.
     */
    public enum Source {
        OPTIMIZED,
        MANUAL_IMPORT;

        /**
         * Chuyển đổi mã chuỗi trong cơ sở dữ liệu sang giá trị enum Source tương ứng.
         *
         * @param code mã nguồn tham số
         * @return giá trị Source hợp lệ
         */
        public static Source fromCode(String code) {
            if (code == null || code.isBlank()) {
                throw new IllegalArgumentException("FsrsParameterSet source must not be blank");
            }
            return Source.valueOf(code.trim().toUpperCase(Locale.ROOT));
        }
    }

    /**
     * Kiểm tra toàn bộ bất biến dữ liệu và sao chép phòng thủ mảng 21 trọng số FSRS-6.
     */
    public FsrsParameterSet {
        Objects.requireNonNull(targetLanguage, "targetLanguage must not be null");
        if (parameterVersion == null || parameterVersion.isBlank()) {
            throw new IllegalArgumentException("parameterVersion must not be blank");
        }
        parameterVersion = parameterVersion.trim();
        Objects.requireNonNull(weights, "weights must not be null");
        weights = Arrays.copyOf(weights, weights.length);
        // Xác thực 21 trọng số đúng chuẩn FSRS-6 (hữu hạn, w0..w3 > 0, w20 > 0)
        FsrsParameters.of(parameterVersion, weights);

        Objects.requireNonNull(source, "source must not be null");
        if (reviewCount < 0) {
            throw new IllegalArgumentException("reviewCount must not be negative");
        }
        if (cardCount < 0) {
            throw new IllegalArgumentException("cardCount must not be negative");
        }
        validateOptionalMetric("logLossBefore", logLossBefore);
        validateOptionalMetric("logLossAfter", logLossAfter);
        validateOptionalMetric("rmseBefore", rmseBefore);
        validateOptionalMetric("rmseAfter", rmseAfter);
        Objects.requireNonNull(createdAt, "createdAt must not be null");
    }

    /**
     * Trả về bản sao phòng thủ của mảng 21 trọng số FSRS-6 để bảo vệ tính bất biến.
     *
     * @return bản sao mảng 21 trọng số
     */
    @Override
    public double[] weights() {
        return Arrays.copyOf(weights, weights.length);
    }

    /**
     * Chuyển đổi thực thể này sang đối tượng {@link FsrsParameters} dùng trực tiếp cho bộ lập lịch.
     *
     * @return đối tượng FsrsParameters tương ứng
     */
    public FsrsParameters toFsrsParameters() {
        return FsrsParameters.of(parameterVersion, weights);
    }

    /**
     * Trả về bản sao của thực thể với cờ kích hoạt được cập nhật.
     *
     * @param nextActive trạng thái kích hoạt mới
     * @return thực thể FsrsParameterSet mới
     */
    public FsrsParameterSet withActive(boolean nextActive) {
        return new FsrsParameterSet(
                id,
                targetLanguage,
                parameterVersion,
                weights,
                source,
                reviewCount,
                cardCount,
                logLossBefore,
                logLossAfter,
                rmseBefore,
                rmseAfter,
                nextActive,
                createdAt
        );
    }

    /**
     * Tuần tự hóa mảng 21 trọng số FSRS-6 thành chuỗi ngăn cách bởi dấu phẩy theo chuẩn Locale.ROOT đầy đủ độ chính xác.
     *
     * @param weights mảng chính xác 21 trọng số FSRS-6
     * @return chuỗi tuần tự hóa an toàn để lưu trong cột TEXT
     */
    public static String serializeWeights(double[] weights) {
        if (weights == null || weights.length != FsrsParameters.PARAMETER_COUNT) {
            throw new IllegalArgumentException(
                    "FSRS-6 requires exactly " + FsrsParameters.PARAMETER_COUNT + " parameters"
            );
        }
        StringBuilder builder = new StringBuilder(256);
        for (int i = 0; i < weights.length; i++) {
            double value = weights[i];
            if (!Double.isFinite(value)) {
                throw new IllegalArgumentException("FSRS-6 weight at index " + i + " must be finite");
            }
            if (i > 0) {
                builder.append(',');
            }
            // Dùng Double.toString (độc lập Locale, giữ nguyên độ chính xác IEEE-754 để khôi phục không mất mát)
            builder.append(Double.toString(value));
        }
        return builder.toString();
    }

    /**
     * Giải mã chuỗi 21 trọng số ngăn cách bằng dấu phẩy thành mảng double hợp lệ.
     *
     * @param serialized chuỗi trọng số đọc từ cơ sở dữ liệu
     * @return mảng gồm chính xác 21 trọng số FSRS-6
     */
    public static double[] parseWeights(String serialized) {
        if (serialized == null || serialized.isBlank()) {
            throw new IllegalArgumentException("Serialized FSRS-6 weights must not be blank");
        }
        String[] parts = serialized.trim().split(",");
        if (parts.length != FsrsParameters.PARAMETER_COUNT) {
            throw new IllegalArgumentException(
                    "Expected " + FsrsParameters.PARAMETER_COUNT + " FSRS-6 weights but found " + parts.length
            );
        }
        double[] parsed = new double[FsrsParameters.PARAMETER_COUNT];
        for (int i = 0; i < parts.length; i++) {
            double value = Double.parseDouble(parts[i].trim());
            if (!Double.isFinite(value)) {
                throw new IllegalArgumentException("Parsed FSRS-6 weight at index " + i + " must be finite");
            }
            parsed[i] = value;
        }
        return parsed;
    }

    private static void validateOptionalMetric(String name, Double value) {
        if (value != null && !Double.isFinite(value)) {
            throw new IllegalArgumentException(name + " must be finite when provided");
        }
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof FsrsParameterSet that)) {
            return false;
        }
        return reviewCount == that.reviewCount
                && cardCount == that.cardCount
                && active == that.active
                && Objects.equals(id, that.id)
                && targetLanguage == that.targetLanguage
                && parameterVersion.equals(that.parameterVersion)
                && Arrays.equals(weights, that.weights)
                && source == that.source
                && Objects.equals(logLossBefore, that.logLossBefore)
                && Objects.equals(logLossAfter, that.logLossAfter)
                && Objects.equals(rmseBefore, that.rmseBefore)
                && Objects.equals(rmseAfter, that.rmseAfter)
                && createdAt.equals(that.createdAt);
    }

    @Override
    public int hashCode() {
        int result = Objects.hash(
                id,
                targetLanguage,
                parameterVersion,
                source,
                reviewCount,
                cardCount,
                logLossBefore,
                logLossAfter,
                rmseBefore,
                rmseAfter,
                active,
                createdAt
        );
        result = 31 * result + Arrays.hashCode(weights);
        return result;
    }

    @Override
    public String toString() {
        return "FsrsParameterSet["
                + "id=" + id
                + ", targetLanguage=" + targetLanguage
                + ", parameterVersion=" + parameterVersion
                + ", source=" + source
                + ", reviewCount=" + reviewCount
                + ", cardCount=" + cardCount
                + ", logLossBefore=" + logLossBefore
                + ", logLossAfter=" + logLossAfter
                + ", rmseBefore=" + rmseBefore
                + ", rmseAfter=" + rmseAfter
                + ", active=" + active
                + ", createdAt=" + createdAt
                + "]";
    }
}
