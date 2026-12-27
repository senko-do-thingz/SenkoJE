package com.senkoje.domain.kanji;

import com.senkoje.domain.kanji.StrokeMatchEvaluator.StrokePoint;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Bộ nhận diện chữ Hán viết tay thuần Java, hoạt động hoàn toàn ngoại tuyến trên dữ liệu đường dẫn SVG KanjiVG.
 * Toàn bộ đặc trưng hình học của các ứng viên (số nét, điểm lấy mẫu chuẩn hóa theo khung bao, điểm đầu/cuối,
 * vector hướng và tỉ lệ độ dài từng nét) được tính trước một lần khi khởi tạo và giữ bất biến,
 * đảm bảo an toàn tuyệt đối khi truy vấn đồng thời trên nhiều luồng mà không có trạng thái dùng chung có thể thay đổi.
 */
public final class HandwritingRecognizer {

    /**
     * Biên độ chênh lệch số nét mặc định (+-2 nét) để lọc ứng viên khi nhận diện.
     */
    public static final int DEFAULT_STROKE_COUNT_TOLERANCE = 2;

    private static final double NORMALIZED_SPACE = 109.0;
    private static final double NORMALIZED_CENTER = NORMALIZED_SPACE / 2.0;
    private static final int RESAMPLE_POINT_COUNT = 16;
    private static final double MIN_BOUNDING_SPAN = 1e-4;
    private static final double MIN_DIRECTION_DISPLACEMENT = 3.0;

    // Trọng số các thành phần chi phí cục bộ giữa hai nét trong không gian chuẩn hóa 109x109
    private static final double WEIGHT_START = 0.20;
    private static final double WEIGHT_END = 0.20;
    private static final double WEIGHT_DIRECTION = 0.25;
    private static final double WEIGHT_PATH = 0.45;
    private static final double WEIGHT_LENGTH_RATIO = 0.15;

    // Tham số căn chỉnh dãy nét chấp nhận thiếu/thừa nét và hoán đổi thứ tự nét
    private static final double SKIP_PENALTY = 0.42;
    private static final double ADJACENT_SWAP_PENALTY = 0.025;
    private static final double ORDER_PENALTY_SCALE = 0.22;
    private static final double MAX_ORDER_PENALTY = 0.045;

    // Tham số quy đổi chi phí căn chỉnh sang điểm chuẩn hóa [0.0, 1.0] và thưởng khớp chính xác số nét
    private static final double SCORE_DECAY = 3.4;
    private static final double EXACT_STROKE_COUNT_BONUS = 0.06;

    private static final Comparator<RecognitionCandidate> CANDIDATE_ORDER = Comparator
            .comparingDouble(RecognitionCandidate::score).reversed()
            .thenComparing(RecognitionCandidate::kanji);

    private final int strokeCountTolerance;
    private final int candidateCount;
    private final CandidateTemplate[][] candidatesByStrokeCount;

    /**
     * Khởi tạo bộ nhận diện với tập đường dẫn SVG KanjiVG và biên độ lọc số nét mặc định (+-2).
     *
     * @param strokePathsByKanji bản đồ ánh xạ ký tự Kanji -> danh sách đường dẫn SVG theo thứ tự nét
     */
    public HandwritingRecognizer(Map<String, List<String>> strokePathsByKanji) {
        this(strokePathsByKanji, DEFAULT_STROKE_COUNT_TOLERANCE);
    }

    /**
     * Khởi tạo bộ nhận diện với tập đường dẫn SVG KanjiVG và biên độ lọc số nét tùy chỉnh.
     *
     * @param strokePathsByKanji bản đồ ánh xạ ký tự Kanji -> danh sách đường dẫn SVG theo thứ tự nét
     * @param strokeCountTolerance chênh lệch số nét tối đa cho phép khi lọc ứng viên (>= 0)
     */
    public HandwritingRecognizer(Map<String, List<String>> strokePathsByKanji, int strokeCountTolerance) {
        Objects.requireNonNull(strokePathsByKanji, "strokePathsByKanji must not be null");
        if (strokeCountTolerance < 0) {
            throw new IllegalArgumentException("strokeCountTolerance must be >= 0");
        }
        this.strokeCountTolerance = strokeCountTolerance;

        List<CandidateTemplate> parsedTemplates = new ArrayList<>(strokePathsByKanji.size());
        Set<String> seenKanji = new HashSet<>(strokePathsByKanji.size());
        int maxStrokes = 0;

        for (Map.Entry<String, List<String>> entry : strokePathsByKanji.entrySet()) {
            String kanji = entry.getKey();
            List<String> svgPaths = entry.getValue();
            if (kanji == null || kanji.isBlank() || svgPaths == null || svgPaths.isEmpty()) {
                continue;
            }
            String trimmedKanji = kanji.trim();
            if (!seenKanji.add(trimmedKanji)) {
                continue;
            }
            List<List<StrokePoint>> sampledStrokes = new ArrayList<>(svgPaths.size());
            for (String svgPath : svgPaths) {
                List<StrokePoint> sampled = SvgStrokeSampler.sampleSvgPath(svgPath);
                if (!sampled.isEmpty()) {
                    sampledStrokes.add(sampled);
                }
            }
            StrokeFeature[] features = extractNormalizedFeatures(sampledStrokes);
            if (features == null || features.length == 0) {
                seenKanji.remove(trimmedKanji);
                continue;
            }
            parsedTemplates.add(new CandidateTemplate(trimmedKanji, features));
            if (features.length > maxStrokes) {
                maxStrokes = features.length;
            }
        }

        // Phân nhóm ứng viên bất biến theo số nét để thu hẹp nhanh phạm vi quét theo bộ lọc +-tolerance
        List<List<CandidateTemplate>> buckets = new ArrayList<>(maxStrokes + 1);
        for (int i = 0; i <= maxStrokes; i++) {
            buckets.add(new ArrayList<>());
        }
        for (CandidateTemplate template : parsedTemplates) {
            buckets.get(template.strokeCount()).add(template);
        }

        CandidateTemplate[][] immutableBuckets = new CandidateTemplate[maxStrokes + 1][];
        for (int i = 0; i <= maxStrokes; i++) {
            immutableBuckets[i] = buckets.get(i).toArray(new CandidateTemplate[0]);
        }

        this.candidateCount = parsedTemplates.size();
        this.candidatesByStrokeCount = immutableBuckets;
    }

    /**
     * Trả về tổng số chữ Hán ứng viên hợp lệ đã được tính sẵn đặc trưng trong bộ nhận diện.
     *
     * @return số lượng ứng viên Kanji
     */
    public int getCandidateCount() {
        return candidateCount;
    }

    /**
     * Trả về biên độ lọc chênh lệch số nét mặc định của bộ nhận diện.
     *
     * @return giá trị biên độ số nét (>= 0)
     */
    public int getStrokeCountTolerance() {
        return strokeCountTolerance;
    }

    /**
     * Nhận diện các chữ Hán khớp nhất với danh sách nét vẽ tay tự do bằng biên độ lọc số nét mặc định.
     *
     * @param inputStrokes danh sách các nét viết tay của người dùng (mỗi nét là danh sách tọa độ 2 chiều)
     * @param limit số lượng ứng viên tối đa cần trả về
     * @return danh sách bất biến các ứng viên sắp xếp theo điểm tương đồng giảm dần
     */
    public List<RecognitionCandidate> recognize(List<List<StrokePoint>> inputStrokes, int limit) {
        return recognize(inputStrokes, limit, strokeCountTolerance);
    }

    /**
     * Nhận diện các chữ Hán khớp nhất với danh sách nét vẽ tay tự do và biên độ lọc số nét chỉ định.
     *
     * @param inputStrokes danh sách các nét viết tay của người dùng (mỗi nét là danh sách tọa độ 2 chiều)
     * @param limit số lượng ứng viên tối đa cần trả về
     * @param tolerance biên độ chênh lệch số nét cho phép (>= 0)
     * @return danh sách bất biến các ứng viên sắp xếp theo điểm tương đồng giảm dần
     */
    public List<RecognitionCandidate> recognize(List<List<StrokePoint>> inputStrokes, int limit, int tolerance) {
        if (tolerance < 0) {
            throw new IllegalArgumentException("tolerance must be >= 0");
        }
        if (inputStrokes == null || inputStrokes.isEmpty() || limit <= 0 || candidateCount == 0) {
            return List.of();
        }

        StrokeFeature[] inputFeatures = extractNormalizedFeatures(inputStrokes);
        if (inputFeatures == null || inputFeatures.length == 0) {
            return List.of();
        }

        int inputStrokeCount = inputFeatures.length;
        int maxBucket = candidatesByStrokeCount.length - 1;
        int minStrokes = Math.max(1, inputStrokeCount - tolerance);
        int maxStrokes = Math.min(maxBucket, inputStrokeCount + tolerance);
        if (minStrokes > maxStrokes) {
            return List.of();
        }

        // Cấp phát bộ đệm cục bộ riêng cho từng lời gọi để tránh chia sẻ trạng thái và giảm cấp phát lặp lại
        int maxDimension = Math.max(inputStrokeCount, maxStrokes);
        AlignmentScratch scratch = new AlignmentScratch(inputStrokeCount, maxStrokes, maxDimension);

        List<RecognitionCandidate> scored = new ArrayList<>();
        for (int strokeCount = minStrokes; strokeCount <= maxStrokes; strokeCount++) {
            CandidateTemplate[] bucket = candidatesByStrokeCount[strokeCount];
            boolean exactCount = (strokeCount == inputStrokeCount);
            for (CandidateTemplate candidate : bucket) {
                double score = scoreCandidate(inputFeatures, candidate.strokes(), exactCount, scratch);
                scored.add(new RecognitionCandidate(candidate.kanji(), score));
            }
        }

        if (scored.isEmpty()) {
            return List.of();
        }
        scored.sort(CANDIDATE_ORDER);
        int resultSize = Math.min(limit, scored.size());
        return List.copyOf(scored.subList(0, resultSize));
    }

    /**
     * Chuẩn hóa toàn bộ nét vẽ vào không gian 109x109 có bảo toàn tỉ lệ khung hình và trích xuất đặc trưng từng nét.
     * Xử lý an toàn nét đơn, nét cực mảnh (như 一 hoặc 丨) và chấm đơn suy biến.
     */
    private static StrokeFeature[] extractNormalizedFeatures(List<List<StrokePoint>> rawStrokes) {
        List<List<StrokePoint>> validStrokes = new ArrayList<>(rawStrokes.size());
        double minX = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;

        for (List<StrokePoint> stroke : rawStrokes) {
            if (stroke == null || stroke.isEmpty()) {
                continue;
            }
            List<StrokePoint> cleaned = new ArrayList<>(stroke.size());
            for (StrokePoint point : stroke) {
                if (point != null && Double.isFinite(point.x()) && Double.isFinite(point.y())) {
                    cleaned.add(point);
                    if (point.x() < minX) {
                        minX = point.x();
                    }
                    if (point.x() > maxX) {
                        maxX = point.x();
                    }
                    if (point.y() < minY) {
                        minY = point.y();
                    }
                    if (point.y() > maxY) {
                        maxY = point.y();
                    }
                }
            }
            if (!cleaned.isEmpty()) {
                validStrokes.add(cleaned);
            }
        }

        if (validStrokes.isEmpty()) {
            return null;
        }

        double width = maxX - minX;
        double height = maxY - minY;
        double span = Math.max(width, height);
        double centerX = 0.5 * (minX + maxX);
        double centerY = 0.5 * (minY + maxY);
        double scale = (span < MIN_BOUNDING_SPAN) ? 0.0 : (NORMALIZED_SPACE / span);

        int count = validStrokes.size();
        List<List<StrokePoint>> normalizedStrokes = new ArrayList<>(count);
        double[] lengths = new double[count];
        double totalLength = 0.0;

        for (int i = 0; i < count; i++) {
            List<StrokePoint> stroke = validStrokes.get(i);
            List<StrokePoint> normalized = new ArrayList<>(stroke.size());
            for (StrokePoint point : stroke) {
                double nx = (point.x() - centerX) * scale + NORMALIZED_CENTER;
                double ny = (point.y() - centerY) * scale + NORMALIZED_CENTER;
                normalized.add(new StrokePoint(nx, ny));
            }
            normalizedStrokes.add(normalized);
            double length = SvgStrokeSampler.polylineLength(normalized);
            lengths[i] = length;
            totalLength += length;
        }

        double safeTotalLength = totalLength > 1e-6 ? totalLength : 1.0;
        StrokeFeature[] features = new StrokeFeature[count];
        for (int i = 0; i < count; i++) {
            List<StrokePoint> resampled = SvgStrokeSampler.resample(normalizedStrokes.get(i), RESAMPLE_POINT_COUNT);
            double[] xs = new double[RESAMPLE_POINT_COUNT];
            double[] ys = new double[RESAMPLE_POINT_COUNT];
            for (int k = 0; k < RESAMPLE_POINT_COUNT; k++) {
                StrokePoint point = resampled.get(k);
                xs[k] = point.x();
                ys[k] = point.y();
            }

            double startX = xs[0];
            double startY = ys[0];
            double endX = xs[RESAMPLE_POINT_COUNT - 1];
            double endY = ys[RESAMPLE_POINT_COUNT - 1];
            double dx = endX - startX;
            double dy = endY - startY;
            double displacement = Math.sqrt(dx * dx + dy * dy);
            boolean hasDirection = displacement >= MIN_DIRECTION_DISPLACEMENT;
            double dirX = hasDirection ? (dx / displacement) : 0.0;
            double dirY = hasDirection ? (dy / displacement) : 0.0;
            double lengthRatio = lengths[i] / safeTotalLength;

            features[i] = new StrokeFeature(
                    xs, ys, startX, startY, endX, endY, dirX, dirY, hasDirection, lengthRatio);
        }
        return features;
    }

    /**
     * Tính điểm tương đồng chuẩn hóa trong [0.0, 1.0] giữa tập nét đầu vào và một ứng viên chữ Hán.
     * Kết hợp căn chỉnh quy hoạch động theo thứ tự nét (cho phép bỏ qua/chèn nét và hoán đổi liền kề)
     * với đối sánh ghép cặp tối ưu không phụ thuộc thứ tự để dung thứ cả hoán đổi nét không liền kề.
     */
    private static double scoreCandidate(
            StrokeFeature[] input,
            StrokeFeature[] candidate,
            boolean exactStrokeCount,
            AlignmentScratch scratch
    ) {
        int m = input.length;
        int n = candidate.length;
        double[][] costMatrix = scratch.costMatrix;

        for (int i = 0; i < m; i++) {
            StrokeFeature inputStroke = input[i];
            double[] costRow = costMatrix[i];
            for (int j = 0; j < n; j++) {
                costRow[j] = computeLocalStrokeCost(inputStroke, candidate[j]);
            }
        }

        double denom = Math.max(m, n);
        double meanDpCost = computeSequenceDpCost(costMatrix, m, n, scratch.dp) / denom;
        double meanUnorderedCost = computeMinAssignmentCost(costMatrix, m, n, scratch) / denom;

        // Giữ ưu thế nhẹ cho chữ đúng thứ tự nét nhưng không loại bỏ chữ bị hoán đổi vị trí hai nét
        double orderDeviation = Math.max(0.0, meanDpCost - meanUnorderedCost);
        double effectiveCost = meanUnorderedCost + Math.min(MAX_ORDER_PENALTY, ORDER_PENALTY_SCALE * orderDeviation);

        double baseScore = Math.exp(-SCORE_DECAY * effectiveCost);
        double adjustedScore = baseScore * (1.0 - EXACT_STROKE_COUNT_BONUS)
                + (exactStrokeCount ? EXACT_STROKE_COUNT_BONUS : 0.0);
        return clamp01(adjustedScore);
    }

    /**
     * Tính chi phí hình học cục bộ giữa một nét vẽ tay và một nét mẫu dựa trên điểm đầu/cuối,
     * cosin hướng nét, khoảng cách trung bình dọc theo đường mẫu và độ lệch tỉ lệ độ dài.
     */
    private static double computeLocalStrokeCost(StrokeFeature a, StrokeFeature b) {
        double startDist = euclidean(a.startX, a.startY, b.startX, b.startY) / NORMALIZED_SPACE;
        double endDist = euclidean(a.endX, a.endY, b.endX, b.endY) / NORMALIZED_SPACE;

        double dirCost;
        if (a.hasDirection && b.hasDirection) {
            double cos = a.dirX * b.dirX + a.dirY * b.dirY;
            if (cos > 1.0) {
                cos = 1.0;
            } else if (cos < -1.0) {
                cos = -1.0;
            }
            dirCost = 0.5 * (1.0 - cos);
        } else if (!a.hasDirection && !b.hasDirection) {
            dirCost = 0.0;
        } else {
            dirCost = 0.25;
        }

        double pathSum = 0.0;
        double[] axs = a.xs;
        double[] ays = a.ys;
        double[] bxs = b.xs;
        double[] bys = b.ys;
        for (int k = 0; k < RESAMPLE_POINT_COUNT; k++) {
            double dx = axs[k] - bxs[k];
            double dy = ays[k] - bys[k];
            pathSum += Math.sqrt(dx * dx + dy * dy);
        }
        double meanPathDist = (pathSum / RESAMPLE_POINT_COUNT) / NORMALIZED_SPACE;
        double lengthRatioDiff = Math.abs(a.lengthRatio - b.lengthRatio);

        return WEIGHT_START * startDist
                + WEIGHT_END * endDist
                + WEIGHT_DIRECTION * dirCost
                + WEIGHT_PATH * meanPathDist
                + WEIGHT_LENGTH_RATIO * lengthRatioDiff;
    }

    /**
     * Quy hoạch động căn chỉnh hai chuỗi nét (kiểu Damerau-Levenshtein), hỗ trợ khớp nét,
     * bỏ qua/chèn nét với hình phạt và hoán đổi hai nét liền kề.
     */
    private static double computeSequenceDpCost(double[][] costMatrix, int m, int n, double[][] dp) {
        dp[0][0] = 0.0;
        for (int i = 1; i <= m; i++) {
            dp[i][0] = i * SKIP_PENALTY;
        }
        for (int j = 1; j <= n; j++) {
            dp[0][j] = j * SKIP_PENALTY;
        }

        for (int i = 1; i <= m; i++) {
            double[] dpRow = dp[i];
            double[] prevRow = dp[i - 1];
            double[] costRow = costMatrix[i - 1];
            for (int j = 1; j <= n; j++) {
                double best = prevRow[j - 1] + costRow[j - 1];
                double skipInput = prevRow[j] + SKIP_PENALTY;
                if (skipInput < best) {
                    best = skipInput;
                }
                double skipCandidate = dpRow[j - 1] + SKIP_PENALTY;
                if (skipCandidate < best) {
                    best = skipCandidate;
                }
                if (i >= 2 && j >= 2) {
                    double swap = dp[i - 2][j - 2]
                            + costMatrix[i - 2][j - 1]
                            + costRow[j - 2]
                            + ADJACENT_SWAP_PENALTY;
                    if (swap < best) {
                        best = swap;
                    }
                }
                dpRow[j] = best;
            }
        }
        return dp[m][n];
    }

    /**
     * Tính chi phí ghép cặp 1-1 tối ưu không phụ thuộc thứ tự nét bằng thuật toán Hungarian (Kuhn-Munkres),
     * cho phép bỏ qua nét dư/thiếu với cùng hình phạt {@code SKIP_PENALTY}.
     */
    private static double computeMinAssignmentCost(
            double[][] costMatrix,
            int m,
            int n,
            AlignmentScratch scratch
    ) {
        int size = Math.max(m, n);
        double[] u = scratch.u;
        double[] v = scratch.v;
        int[] p = scratch.p;
        int[] way = scratch.way;
        double[] minv = scratch.minv;
        boolean[] used = scratch.used;

        Arrays.fill(u, 0, size + 1, 0.0);
        Arrays.fill(v, 0, size + 1, 0.0);
        Arrays.fill(p, 0, size + 1, 0);
        Arrays.fill(way, 0, size + 1, 0);

        double twoSkip = 2.0 * SKIP_PENALTY;

        for (int i = 1; i <= size; i++) {
            p[0] = i;
            int j0 = 0;
            Arrays.fill(minv, 0, size + 1, Double.POSITIVE_INFINITY);
            Arrays.fill(used, 0, size + 1, false);
            do {
                used[j0] = true;
                int i0 = p[j0];
                double delta = Double.POSITIVE_INFINITY;
                int j1 = 0;
                for (int j = 1; j <= size; j++) {
                    if (!used[j]) {
                        double cell = (i0 <= m && j <= n)
                                ? Math.min(costMatrix[i0 - 1][j - 1], twoSkip)
                                : SKIP_PENALTY;
                        double cur = cell - u[i0] - v[j];
                        if (cur < minv[j]) {
                            minv[j] = cur;
                            way[j] = j0;
                        }
                        if (minv[j] < delta) {
                            delta = minv[j];
                            j1 = j;
                        }
                    }
                }
                for (int j = 0; j <= size; j++) {
                    if (used[j]) {
                        u[p[j]] += delta;
                        v[j] -= delta;
                    } else {
                        minv[j] -= delta;
                    }
                }
                j0 = j1;
            } while (p[j0] != 0);

            do {
                int j1 = way[j0];
                p[j0] = p[j1];
                j0 = j1;
            } while (j0 != 0);
        }

        double total = 0.0;
        for (int j = 1; j <= size; j++) {
            int i = p[j];
            total += (i <= m && j <= n)
                    ? Math.min(costMatrix[i - 1][j - 1], twoSkip)
                    : SKIP_PENALTY;
        }
        return total;
    }

    private static double euclidean(double x1, double y1, double x2, double y2) {
        double dx = x1 - x2;
        double dy = y1 - y2;
        return Math.sqrt(dx * dx + dy * dy);
    }

    private static double clamp01(double value) {
        if (!Double.isFinite(value) || value < 0.0) {
            return 0.0;
        }
        return Math.min(1.0, value);
    }

    /**
     * Đặc trưng hình học bất biến đã tính trước cho một nét viết trong không gian chuẩn hóa 109x109.
     */
    private static final class StrokeFeature {

        private final double[] xs;
        private final double[] ys;
        private final double startX;
        private final double startY;
        private final double endX;
        private final double endY;
        private final double dirX;
        private final double dirY;
        private final boolean hasDirection;
        private final double lengthRatio;

        private StrokeFeature(
                double[] xs,
                double[] ys,
                double startX,
                double startY,
                double endX,
                double endY,
                double dirX,
                double dirY,
                boolean hasDirection,
                double lengthRatio
        ) {
            this.xs = xs;
            this.ys = ys;
            this.startX = startX;
            this.startY = startY;
            this.endX = endX;
            this.endY = endY;
            this.dirX = dirX;
            this.dirY = dirY;
            this.hasDirection = hasDirection;
            this.lengthRatio = lengthRatio;
        }
    }

    /**
     * Mẫu đặc trưng bất biến của một chữ Hán ứng viên trong tập dữ liệu KanjiVG.
     */
    private record CandidateTemplate(String kanji, StrokeFeature[] strokes) {

        private int strokeCount() {
            return strokes.length;
        }
    }

    /**
     * Bộ đệm tính toán cục bộ chỉ tồn tại trong phạm vi một lời gọi {@code recognize},
     * giúp loại bỏ cấp phát thừa trong vòng lặp ứng viên mà vẫn giữ hoàn toàn an toàn đa luồng.
     */
    private static final class AlignmentScratch {

        private final double[][] costMatrix;
        private final double[][] dp;
        private final double[] u;
        private final double[] v;
        private final int[] p;
        private final int[] way;
        private final double[] minv;
        private final boolean[] used;

        private AlignmentScratch(int inputStrokes, int maxCandidateStrokes, int maxDimension) {
            this.costMatrix = new double[inputStrokes][maxCandidateStrokes];
            this.dp = new double[inputStrokes + 1][maxCandidateStrokes + 1];
            this.u = new double[maxDimension + 1];
            this.v = new double[maxDimension + 1];
            this.p = new int[maxDimension + 1];
            this.way = new int[maxDimension + 1];
            this.minv = new double[maxDimension + 1];
            this.used = new boolean[maxDimension + 1];
        }
    }
}
