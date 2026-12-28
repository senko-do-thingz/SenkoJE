package com.senkoje.domain.fsrs.optimizer;

import com.senkoje.domain.fsrs.FsrsParameters;
import java.util.Objects;

/**
 * Kết quả bất biến của một phiên tối ưu hóa tham số FSRS-6.
 *
 * <p>Mã phiên bản tham số (ví dụ {@code fsrs-6-user-<language>-<yyyyMMddHHmmss>}) do lớp gọi tạo ra và
 * truyền vào bộ tối ưu, không do động cơ miền tự sinh.
 *
 * @param status trạng thái kết thúc của phiên tối ưu hóa (hoàn tất, thiếu dữ liệu hoặc đã hủy)
 * @param parameters bộ tham số FSRS-6 kết quả (là bộ mặc định khi thiếu dữ liệu hoặc bị hủy)
 * @param reviewCount tổng số lượt ôn huấn luyện hợp lệ sau lượt đầu tiên của từng thẻ
 * @param cardCount tổng số thẻ hợp lệ tham gia tập dữ liệu
 * @param logLossBefore mất mát log loss trên tập kiểm định với tham số mặc định (NaN nếu chưa đánh giá)
 * @param logLossAfter mất mát log loss trên tập kiểm định với tham số sau tối ưu (NaN nếu chưa đánh giá)
 * @param rmseBefore chỉ số RMSE theo 20 nhóm xác suất trên tập kiểm định trước tối ưu (NaN nếu chưa đánh giá)
 * @param rmseAfter chỉ số RMSE theo 20 nhóm xác suất trên tập kiểm định sau tối ưu (NaN nếu chưa đánh giá)
 * @param accepted true chỉ khi quá trình tối ưu hoàn tất và log loss kiểm định cải thiện tương đối tối thiểu 1%
 */
public record OptimizationResult(
        Status status,
        FsrsParameters parameters,
        int reviewCount,
        int cardCount,
        double logLossBefore,
        double logLossAfter,
        double rmseBefore,
        double rmseAfter,
        boolean accepted
) {

    /**
     * Kiểm tra các bất biến cơ bản của kết quả tối ưu hóa.
     */
    public OptimizationResult {
        Objects.requireNonNull(status, "status must not be null");
        Objects.requireNonNull(parameters, "parameters must not be null");
        if (reviewCount < 0) {
            throw new IllegalArgumentException("reviewCount must not be negative");
        }
        if (cardCount < 0) {
            throw new IllegalArgumentException("cardCount must not be negative");
        }
        if (status != Status.OPTIMIZED && accepted) {
            throw new IllegalArgumentException("accepted can only be true when status is OPTIMIZED");
        }
    }

    /**
     * Tạo kết quả khi quá trình tối ưu hóa hoàn tất đầy đủ trên tập huấn luyện và tập kiểm định.
     *
     * @param parameters bộ tham số FSRS-6 đã tối ưu hóa
     * @param reviewCount số lượt ôn huấn luyện hợp lệ
     * @param cardCount số thẻ hợp lệ
     * @param logLossBefore log loss kiểm định trước tối ưu
     * @param logLossAfter log loss kiểm định sau tối ưu
     * @param rmseBefore RMSE 20 nhóm kiểm định trước tối ưu
     * @param rmseAfter RMSE 20 nhóm kiểm định sau tối ưu
     * @param accepted true nếu đạt ngưỡng cải thiện tối thiểu
     * @return kết quả tối ưu hóa hoàn tất
     */
    public static OptimizationResult completed(
            FsrsParameters parameters,
            int reviewCount,
            int cardCount,
            double logLossBefore,
            double logLossAfter,
            double rmseBefore,
            double rmseAfter,
            boolean accepted
    ) {
        return new OptimizationResult(
                Status.OPTIMIZED,
                parameters,
                reviewCount,
                cardCount,
                logLossBefore,
                logLossAfter,
                rmseBefore,
                rmseAfter,
                accepted
        );
    }

    /**
     * Tạo kết quả khi dữ liệu chưa đạt ngưỡng tối thiểu và không chạy bước khớp tham số.
     *
     * @param reviewCount số lượt ôn hợp lệ hiện có
     * @param cardCount số thẻ hợp lệ hiện có
     * @return kết quả mang trạng thái INSUFFICIENT_DATA
     */
    public static OptimizationResult insufficientData(int reviewCount, int cardCount) {
        return new OptimizationResult(
                Status.INSUFFICIENT_DATA,
                FsrsParameters.defaults(),
                reviewCount,
                cardCount,
                Double.NaN,
                Double.NaN,
                Double.NaN,
                Double.NaN,
                false
        );
    }

    /**
     * Tạo kết quả khi người dùng hoặc lớp điều phối hủy phiên tối ưu hóa sớm.
     *
     * @param reviewCount số lượt ôn hợp lệ hiện có
     * @param cardCount số thẻ hợp lệ hiện có
     * @return kết quả mang trạng thái CANCELLED
     */
    public static OptimizationResult cancelled(int reviewCount, int cardCount) {
        return new OptimizationResult(
                Status.CANCELLED,
                FsrsParameters.defaults(),
                reviewCount,
                cardCount,
                Double.NaN,
                Double.NaN,
                Double.NaN,
                Double.NaN,
                false
        );
    }

    /**
     * Cho biết phiên tối ưu hóa có dừng do không đủ dữ liệu tối thiểu hay không.
     *
     * @return true nếu trạng thái là INSUFFICIENT_DATA
     */
    public boolean isInsufficientData() {
        return status == Status.INSUFFICIENT_DATA;
    }

    /**
     * Cho biết phiên tối ưu hóa có bị hủy giữa chừng hay không.
     *
     * @return true nếu trạng thái là CANCELLED
     */
    public boolean isCancelled() {
        return status == Status.CANCELLED;
    }

    /**
     * Tính mức cải thiện tương đối của log loss trên tập kiểm định: (before - after) / before.
     *
     * @return tỷ lệ cải thiện tương đối (dương là tốt hơn), hoặc 0.0 nếu chưa đánh giá
     */
    public double relativeLogLossImprovement() {
        if (!Double.isFinite(logLossBefore) || !Double.isFinite(logLossAfter) || logLossBefore <= 0.0) {
            return 0.0;
        }
        return (logLossBefore - logLossAfter) / logLossBefore;
    }

    /**
     * Trạng thái kết thúc của phiên tối ưu hóa FSRS-6.
     */
    public enum Status {
        OPTIMIZED,
        INSUFFICIENT_DATA,
        CANCELLED
    }
}
