package com.senkoje.domain.kanji;

import java.util.List;

/**
 * Bộ đánh giá hình học thuần Java cho nét viết tay chữ Hán trong hệ tọa độ chuẩn KanjiVG (109x109).
 * Không phụ thuộc JavaFX hay SQLite để dễ kiểm thử đơn vị và tách biệt hoàn toàn tầng nghiệp vụ.
 * Tái sử dụng {@link SvgStrokeSampler} để phân tích đường dẫn SVG (M/m, L/l, H/h, V/v, C/c, S/s, Q/q, T/t, Z/z),
 * lấy mẫu đều theo độ dài cung và đối chiếu điểm bắt đầu, hướng nét cùng độ bám đường mẫu.
 */
public final class StrokeMatchEvaluator {

    private static final int RESAMPLE_COUNT = 32;

    // Ngưỡng dung sai thân thiện với thao tác chuột trong không gian chuẩn hóa 109x109
    private static final double SHORT_STROKE_LENGTH = 18.0;
    private static final double BASE_START_TOLERANCE = 24.0;
    private static final double MAX_START_TOLERANCE = 30.0;
    private static final double REVERSE_DETECT_MEAN_DIST = 23.0;
    private static final double REVERSE_DETECT_RATIO = 0.75;
    private static final double MIN_DIRECTION_COSINE = 0.25;
    private static final double END_DIRECTION_COSINE = 0.50;
    private static final double BASE_END_TOLERANCE = 26.0;
    private static final double MAX_END_TOLERANCE = 35.0;
    private static final double BASE_MEAN_PATH_TOLERANCE = 16.5;
    private static final double MAX_MEAN_PATH_TOLERANCE = 19.5;
    private static final double MAX_CHAMFER_TOLERANCE = 17.5;
    private static final double MAX_PEAK_DEVIATION = 28.0;

    /**
     * Tọa độ 2 chiều thuần Java trong không gian chuẩn hóa 109x109 của KanjiVG.
     *
     * @param x hoành độ
     * @param y tung độ
     */
    public record StrokePoint(double x, double y) {
    }

    /**
     * Lý do phản hồi cho nét viết tay của người học ở chế độ luyện tô có hướng dẫn.
     */
    public enum FeedbackReason {
        MATCHED,
        WRONG_START,
        WRONG_DIRECTION,
        OFF_PATH
    }

    /**
     * Kết quả đánh giá một nét viết tay so với đường dẫn SVG chuẩn.
     *
     * @param accepted true nếu nét vẽ đạt yêu cầu để khóa và chuyển sang nét tiếp theo
     * @param reason nguyên nhân chi tiết để hiển thị gợi ý thân thiện cho người học
     */
    public record StrokeEvaluationResult(boolean accepted, FeedbackReason reason) {
    }

    private StrokeMatchEvaluator() {
    }

    /**
     * Đánh giá nét vẽ tay của người dùng so với đường dẫn SVG KanjiVG chuẩn.
     *
     * @param referenceSvgPath chuỗi đường dẫn SVG của nét mục tiêu trong hệ 109x109
     * @param userPolyline danh sách điểm người dùng đã vẽ đã quy đổi về hệ 109x109
     * @return kết quả đánh giá gồm trạng thái đạt và lý do phản hồi
     */
    public static StrokeEvaluationResult evaluate(String referenceSvgPath, List<StrokePoint> userPolyline) {
        List<StrokePoint> rawRef = SvgStrokeSampler.sampleSvgPath(referenceSvgPath);
        if (rawRef.isEmpty() || userPolyline == null || userPolyline.isEmpty()) {
            return new StrokeEvaluationResult(false, FeedbackReason.OFF_PATH);
        }

        double refLength = SvgStrokeSampler.polylineLength(rawRef);
        double userLength = SvgStrokeSampler.polylineLength(userPolyline);
        StrokePoint refStart = rawRef.get(0);
        StrokePoint refEnd = rawRef.get(rawRef.size() - 1);
        StrokePoint userStart = userPolyline.get(0);
        StrokePoint userEnd = userPolyline.get(userPolyline.size() - 1);

        List<StrokePoint> refResampled = SvgStrokeSampler.resample(rawRef, RESAMPLE_COUNT);
        List<StrokePoint> userResampled = SvgStrokeSampler.resample(userPolyline, RESAMPLE_COUNT);

        double startDist = SvgStrokeSampler.distance(userStart, refStart);
        double endDist = SvgStrokeSampler.distance(userEnd, refEnd);
        double forwardMeanDist = meanCorrespondingDistance(userResampled, refResampled);
        double reverseMeanDist = meanReversedDistance(userResampled, refResampled);

        // Ưu tiên phát hiện trường hợp người học tô đúng hình nhưng ngược hoàn toàn từ cuối về đầu
        if (refLength >= 14.0 && userLength >= 8.0
                && reverseMeanDist <= REVERSE_DETECT_MEAN_DIST
                && reverseMeanDist < forwardMeanDist * REVERSE_DETECT_RATIO) {
            return new StrokeEvaluationResult(false, FeedbackReason.WRONG_DIRECTION);
        }

        double startTolerance = clamp(Math.max(BASE_START_TOLERANCE, refLength * 0.42),
                BASE_START_TOLERANCE, MAX_START_TOLERANCE);
        if (startDist > startTolerance) {
            return new StrokeEvaluationResult(false, FeedbackReason.WRONG_START);
        }

        // Nét chấm hoặc móc rất ngắn (như bộ 丶, phẩy nhỏ): dung sai rộng rãi để thao tác chuột dễ vượt qua
        if (refLength < SHORT_STROKE_LENGTH) {
            if (userLength > Math.max(42.0, refLength * 3.4)) {
                return new StrokeEvaluationResult(false, FeedbackReason.OFF_PATH);
            }
            if (userLength >= 14.0 && refLength >= 6.0) {
                double cosine = SvgStrokeSampler.directionCosine(refStart, refEnd, userStart, userEnd);
                if (cosine < -0.25) {
                    return new StrokeEvaluationResult(false, FeedbackReason.WRONG_DIRECTION);
                }
            }
            double chamfer = bidirectionalChamferDistance(userResampled, refResampled);
            if (forwardMeanDist <= 22.0 || chamfer <= 18.0) {
                return new StrokeEvaluationResult(true, FeedbackReason.MATCHED);
            }
            return new StrokeEvaluationResult(false, FeedbackReason.OFF_PATH);
        }

        // Kiểm tra hướng tổng thể của nét viết để bắt lỗi đi lệch hướng từ điểm bắt đầu đúng
        double refDisp = SvgStrokeSampler.distance(refStart, refEnd);
        double userDisp = SvgStrokeSampler.distance(userStart, userEnd);
        double cosine = SvgStrokeSampler.directionCosine(refStart, refEnd, userStart, userEnd);
        if (refDisp >= 12.0 && userDisp >= 8.0 && cosine < MIN_DIRECTION_COSINE) {
            return new StrokeEvaluationResult(false, FeedbackReason.WRONG_DIRECTION);
        }

        double endTolerance = clamp(Math.max(BASE_END_TOLERANCE, refLength * 0.45),
                BASE_END_TOLERANCE, MAX_END_TOLERANCE);
        if (endDist > endTolerance && refDisp >= 12.0 && cosine < END_DIRECTION_COSINE) {
            return new StrokeEvaluationResult(false, FeedbackReason.WRONG_DIRECTION);
        }

        // Kiểm tra độ dài tương đối và độ bám sát hình dạng đường cong chuẩn
        if (userLength < refLength * 0.38 || userLength > refLength * 2.35) {
            return new StrokeEvaluationResult(false, FeedbackReason.OFF_PATH);
        }

        double maxMeanDist = clamp(Math.max(BASE_MEAN_PATH_TOLERANCE, refLength * 0.24),
                BASE_MEAN_PATH_TOLERANCE, MAX_MEAN_PATH_TOLERANCE);
        double chamfer = bidirectionalChamferDistance(userResampled, refResampled);
        double peakDeviation = maxMinDistance(userResampled, refResampled);
        if (forwardMeanDist > maxMeanDist
                || chamfer > MAX_CHAMFER_TOLERANCE
                || peakDeviation > MAX_PEAK_DEVIATION
                || endDist > endTolerance + 8.0) {
            return new StrokeEvaluationResult(false, FeedbackReason.OFF_PATH);
        }

        return new StrokeEvaluationResult(true, FeedbackReason.MATCHED);
    }

    /**
     * Ước lượng độ dài cung thực tế của đường dẫn SVG trong hệ tọa độ 109x109.
     *
     * @param svgPath chuỗi đường dẫn SVG KanjiVG
     * @return độ dài ước lượng (0.0 nếu đường dẫn rỗng hoặc không hợp lệ)
     */
    public static double estimatePathLength(String svgPath) {
        List<StrokePoint> points = SvgStrokeSampler.sampleSvgPath(svgPath);
        return SvgStrokeSampler.polylineLength(points);
    }

    /**
     * Phân tích cú pháp đường dẫn SVG KanjiVG (hỗ trợ cả lệnh tuyệt đối và tương đối)
     * và lấy mẫu thành chuỗi tọa độ liên tục.
     *
     * @param svgPath chuỗi lệnh đường dẫn SVG
     * @return danh sách điểm dọc theo đường dẫn
     */
    public static List<StrokePoint> sampleSvgPath(String svgPath) {
        return SvgStrokeSampler.sampleSvgPath(svgPath);
    }

    private static double meanCorrespondingDistance(List<StrokePoint> a, List<StrokePoint> b) {
        int count = Math.min(a.size(), b.size());
        if (count == 0) {
            return Double.MAX_VALUE;
        }
        double sum = 0.0;
        for (int i = 0; i < count; i++) {
            sum += SvgStrokeSampler.distance(a.get(i), b.get(i));
        }
        return sum / count;
    }

    private static double meanReversedDistance(List<StrokePoint> user, List<StrokePoint> ref) {
        int count = Math.min(user.size(), ref.size());
        if (count == 0) {
            return Double.MAX_VALUE;
        }
        double sum = 0.0;
        for (int i = 0; i < count; i++) {
            sum += SvgStrokeSampler.distance(user.get(count - 1 - i), ref.get(i));
        }
        return sum / count;
    }

    private static double bidirectionalChamferDistance(List<StrokePoint> a, List<StrokePoint> b) {
        return 0.5 * (directedMeanMinDistance(a, b) + directedMeanMinDistance(b, a));
    }

    private static double directedMeanMinDistance(List<StrokePoint> from, List<StrokePoint> to) {
        if (from.isEmpty() || to.isEmpty()) {
            return Double.MAX_VALUE;
        }
        double sum = 0.0;
        for (StrokePoint p : from) {
            double best = Double.MAX_VALUE;
            for (StrokePoint q : to) {
                double d = SvgStrokeSampler.distance(p, q);
                if (d < best) {
                    best = d;
                }
            }
            sum += best;
        }
        return sum / from.size();
    }

    private static double maxMinDistance(List<StrokePoint> from, List<StrokePoint> to) {
        if (from.isEmpty() || to.isEmpty()) {
            return Double.MAX_VALUE;
        }
        double maxDist = 0.0;
        for (StrokePoint p : from) {
            double best = Double.MAX_VALUE;
            for (StrokePoint q : to) {
                double d = SvgStrokeSampler.distance(p, q);
                if (d < best) {
                    best = d;
                }
            }
            if (best > maxDist) {
                maxDist = best;
            }
        }
        return maxDist;
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
