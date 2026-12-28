package com.senkoje.domain.statistics;

import com.senkoje.domain.fsrs.FsrsMath;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Biểu đồ phân bố bất biến gồm danh sách các ngăn (bucket) cho độ ổn định, độ khó và xác suất nhớ lại hiện tại.
 *
 * @param buckets danh sách bất biến các ngăn phân bố theo thứ tự tăng dần
 */
public record Histogram(List<HistogramBucket> buckets) {

    // Các mốc ngăn phân bố độ ổn định theo ngày dạng gần logarit: 0-1, 1-3, 3-7, 7-21, 21-90, 90-365, 365+
    private static final double[] STABILITY_BOUNDS = {
            0.0, 1.0, 3.0, 7.0, 21.0, 90.0, 365.0, Double.POSITIVE_INFINITY
    };

    // Các mốc ngăn phân bố độ khó từ 1 đến 10 gồm 9 ngăn: [1,2), [2,3), ..., [9,10]
    private static final double[] DIFFICULTY_BOUNDS = {
            1.0, 2.0, 3.0, 4.0, 5.0, 6.0, 7.0, 8.0, 9.0, 10.0
    };

    // Các mốc ngăn phân bố xác suất nhớ lại từ 0% đến 100% gồm 10 ngăn mỗi ngăn 10%
    private static final double[] RETRIEVABILITY_BOUNDS = {
            0.0, 0.1, 0.2, 0.3, 0.4, 0.5, 0.6, 0.7, 0.8, 0.9, 1.0
    };

    /**
     * Tạo bản sao bất biến cho danh sách ngăn phân bố.
     */
    public Histogram {
        Objects.requireNonNull(buckets, "buckets must not be null");
        buckets = List.copyOf(buckets);
    }

    /**
     * Dựng biểu đồ phân bố độ ổn định trí nhớ (tính theo ngày) với 7 ngăn chuẩn:
     * 0-1, 1-3, 3-7, 7-21, 21-90, 90-365 và 365+.
     *
     * @param stabilityDays danh sách giá trị độ ổn định theo ngày
     * @return biểu đồ phân bố độ ổn định
     */
    public static Histogram forStability(List<Double> stabilityDays) {
        Objects.requireNonNull(stabilityDays, "stabilityDays must not be null");
        int bucketCount = STABILITY_BOUNDS.length - 1;
        int[] counts = new int[bucketCount];
        for (Double rawValue : stabilityDays) {
            if (rawValue == null || !Double.isFinite(rawValue) || rawValue < 0.0) {
                continue;
            }
            int index = findStabilityBucketIndex(rawValue);
            counts[index]++;
        }
        return buildHistogram(STABILITY_BOUNDS, counts, false);
    }

    /**
     * Dựng biểu đồ phân bố độ ổn định trí nhớ từ danh sách ảnh chụp trạng thái thẻ đang hoạt động.
     *
     * @param snapshots danh sách ảnh chụp trạng thái thẻ
     * @return biểu đồ phân bố độ ổn định
     */
    public static Histogram forStabilityFromSnapshots(List<CardMemorySnapshot> snapshots) {
        Objects.requireNonNull(snapshots, "snapshots must not be null");
        int bucketCount = STABILITY_BOUNDS.length - 1;
        int[] counts = new int[bucketCount];
        for (CardMemorySnapshot snapshot : snapshots) {
            Objects.requireNonNull(snapshot, "snapshots must not contain null elements");
            if (snapshot.stability() <= 0.0) {
                continue;
            }
            counts[findStabilityBucketIndex(snapshot.stability())]++;
        }
        return buildHistogram(STABILITY_BOUNDS, counts, false);
    }

    /**
     * Dựng biểu đồ phân bố độ khó thẻ trong đoạn [1.0, 10.0] với 9 ngăn đều nhau.
     *
     * @param difficulties danh sách giá trị độ khó
     * @return biểu đồ phân bố độ khó
     */
    public static Histogram forDifficulty(List<Double> difficulties) {
        Objects.requireNonNull(difficulties, "difficulties must not be null");
        int bucketCount = DIFFICULTY_BOUNDS.length - 1;
        int[] counts = new int[bucketCount];
        for (Double rawValue : difficulties) {
            if (rawValue == null || !Double.isFinite(rawValue) || rawValue < 1.0 || rawValue > 10.0) {
                continue;
            }
            int index = findDifficultyBucketIndex(rawValue);
            counts[index]++;
        }
        return buildHistogram(DIFFICULTY_BOUNDS, counts, true);
    }

    /**
     * Dựng biểu đồ phân bố độ khó từ danh sách ảnh chụp trạng thái thẻ đang hoạt động.
     *
     * @param snapshots danh sách ảnh chụp trạng thái thẻ
     * @return biểu đồ phân bố độ khó
     */
    public static Histogram forDifficultyFromSnapshots(List<CardMemorySnapshot> snapshots) {
        Objects.requireNonNull(snapshots, "snapshots must not be null");
        int bucketCount = DIFFICULTY_BOUNDS.length - 1;
        int[] counts = new int[bucketCount];
        for (CardMemorySnapshot snapshot : snapshots) {
            Objects.requireNonNull(snapshot, "snapshots must not contain null elements");
            double difficulty = snapshot.difficulty();
            if (difficulty < 1.0 || difficulty > 10.0) {
                continue;
            }
            counts[findDifficultyBucketIndex(difficulty)]++;
        }
        return buildHistogram(DIFFICULTY_BOUNDS, counts, true);
    }

    /**
     * Dựng biểu đồ phân bố xác suất nhớ lại hiện tại (10 ngăn mỗi ngăn 10%) bằng công thức FsrsMath sẵn có.
     *
     * @param snapshots danh sách ảnh chụp trạng thái thẻ đang hoạt động
     * @param asOf mốc thời gian tính toán hiện tại
     * @param fsrsMath bộ công thức FSRS-6 đang sử dụng
     * @return biểu đồ phân bố xác suất nhớ lại gồm 10 ngăn
     */
    public static Histogram forRetrievability(
            List<CardMemorySnapshot> snapshots,
            Instant asOf,
            FsrsMath fsrsMath
    ) {
        Objects.requireNonNull(snapshots, "snapshots must not be null");
        Objects.requireNonNull(asOf, "asOf must not be null");
        Objects.requireNonNull(fsrsMath, "fsrsMath must not be null");

        int bucketCount = RETRIEVABILITY_BOUNDS.length - 1;
        int[] counts = new int[bucketCount];
        for (CardMemorySnapshot snapshot : snapshots) {
            Objects.requireNonNull(snapshot, "snapshots must not contain null elements");
            if (snapshot.stability() <= 0.0 || snapshot.lastReviewedAt() == null) {
                continue;
            }
            double elapsedDays = fsrsMath.elapsedDays(snapshot.lastReviewedAt(), asOf);
            double retrievability = fsrsMath.retrievability(elapsedDays, snapshot.stability());
            if (!Double.isFinite(retrievability)) {
                continue;
            }
            double clamped = Math.max(0.0, Math.min(1.0, retrievability));
            counts[findRetrievabilityBucketIndex(clamped)]++;
        }
        return buildHistogram(RETRIEVABILITY_BOUNDS, counts, true);
    }

    /**
     * Dựng biểu đồ phân bố xác suất nhớ lại từ danh sách giá trị xác suất trong đoạn [0.0, 1.0].
     *
     * @param retrievabilities danh sách xác suất nhớ lại trong [0.0, 1.0]
     * @return biểu đồ phân bố gồm 10 ngăn mỗi ngăn 10%
     */
    public static Histogram forRetrievabilityValues(List<Double> retrievabilities) {
        Objects.requireNonNull(retrievabilities, "retrievabilities must not be null");
        int bucketCount = RETRIEVABILITY_BOUNDS.length - 1;
        int[] counts = new int[bucketCount];
        for (Double rawValue : retrievabilities) {
            if (rawValue == null || !Double.isFinite(rawValue) || rawValue < 0.0 || rawValue > 1.0) {
                continue;
            }
            counts[findRetrievabilityBucketIndex(rawValue)]++;
        }
        return buildHistogram(RETRIEVABILITY_BOUNDS, counts, true);
    }

    /**
     * Trả về số lượng ngăn trong biểu đồ.
     *
     * @return số ngăn
     */
    public int bucketCount() {
        return buckets.size();
    }

    /**
     * Trả về tổng số phần tử trên toàn bộ các ngăn.
     *
     * @return tổng số phần tử
     */
    public int totalCount() {
        int total = 0;
        for (HistogramBucket bucket : buckets) {
            total += bucket.count();
        }
        return total;
    }

    /**
     * Kiểm tra xem biểu đồ có rỗng (mọi ngăn đều bằng 0) hay không.
     *
     * @return true nếu tổng số phần tử bằng 0
     */
    public boolean isEmpty() {
        return totalCount() == 0;
    }

    private static int findStabilityBucketIndex(double stabilityDays) {
        // Kiểm tra tuần tự trên 7 ngăn tăng dần, ngăn cuối là [365, +inf)
        for (int i = 0; i < STABILITY_BOUNDS.length - 2; i++) {
            if (stabilityDays < STABILITY_BOUNDS[i + 1]) {
                return i;
            }
        }
        return STABILITY_BOUNDS.length - 2;
    }

    private static int findDifficultyBucketIndex(double difficulty) {
        // Đưa giá trị 10.0 vào ngăn cuối [9, 10]
        int index = (int) Math.floor(difficulty - 1.0);
        return Math.max(0, Math.min(DIFFICULTY_BOUNDS.length - 2, index));
    }

    private static int findRetrievabilityBucketIndex(double retrievability) {
        // Đưa giá trị 1.0 vào ngăn cuối [0.9, 1.0]
        int index = (int) Math.floor(retrievability * 10.0);
        return Math.max(0, Math.min(RETRIEVABILITY_BOUNDS.length - 2, index));
    }

    private static Histogram buildHistogram(double[] bounds, int[] counts, boolean lastUpperInclusive) {
        List<HistogramBucket> result = new ArrayList<>(counts.length);
        for (int i = 0; i < counts.length; i++) {
            boolean isLast = i == counts.length - 1;
            boolean upperInclusive = isLast && lastUpperInclusive && Double.isFinite(bounds[i + 1]);
            result.add(new HistogramBucket(bounds[i], bounds[i + 1], upperInclusive, counts[i]));
        }
        return new Histogram(result);
    }
}
