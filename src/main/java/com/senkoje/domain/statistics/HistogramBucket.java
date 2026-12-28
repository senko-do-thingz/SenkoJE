package com.senkoje.domain.statistics;

/**
 * Một ngăn (bucket) trong biểu đồ phân bố gồm cận dưới, cận trên, quy tắc bao gồm cận trên và số lượng phần tử.
 *
 * @param lowerBound cận dưới bao gồm (hữu hạn)
 * @param upperBound cận trên (có thể là Double.POSITIVE_INFINITY cho ngăn mở như 365+)
 * @param upperInclusive true nếu bao gồm cả giá trị bằng đúng upperBound (thường dùng cho ngăn cuối hữu hạn)
 * @param count số lượng phần tử rơi vào ngăn này
 */
public record HistogramBucket(
        double lowerBound,
        double upperBound,
        boolean upperInclusive,
        int count
) {

    /**
     * Kiểm tra tính hợp lệ của các cận và số lượng không âm.
     */
    public HistogramBucket {
        if (!Double.isFinite(lowerBound)) {
            throw new IllegalArgumentException("lowerBound must be finite");
        }
        if (Double.isNaN(upperBound) || upperBound == Double.NEGATIVE_INFINITY) {
            throw new IllegalArgumentException("upperBound must be finite or positive infinity");
        }
        if (upperBound <= lowerBound) {
            throw new IllegalArgumentException("upperBound must be strictly greater than lowerBound");
        }
        if (Double.isInfinite(upperBound) && upperInclusive) {
            throw new IllegalArgumentException("Unbounded upper bucket cannot be upperInclusive");
        }
        if (count < 0) {
            throw new IllegalArgumentException("count must not be negative");
        }
    }

    /**
     * Kiểm tra xem ngăn này có mở vô hạn về phía trên hay không (ví dụ 365+).
     *
     * @return true nếu upperBound là dương vô cực
     */
    public boolean isUpperUnbounded() {
        return Double.isInfinite(upperBound);
    }

    /**
     * Kiểm tra xem một giá trị số thực có thuộc phạm vi của ngăn này hay không.
     *
     * @param value giá trị cần kiểm tra
     * @return true nếu giá trị nằm trong ngăn
     */
    public boolean contains(double value) {
        if (!Double.isFinite(value) || value < lowerBound) {
            return false;
        }
        if (isUpperUnbounded()) {
            return true;
        }
        return upperInclusive ? value <= upperBound : value < upperBound;
    }
}
