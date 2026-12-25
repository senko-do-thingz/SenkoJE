package com.senkoje.domain.kanji;

import java.util.ArrayList;
import java.util.List;

/**
 * Bộ đánh giá hình học thuần Java cho nét viết tay chữ Hán trong hệ tọa độ chuẩn KanjiVG (109x109).
 * Không phụ thuộc JavaFX hay SQLite để dễ kiểm thử đơn vị và tách biệt hoàn toàn tầng nghiệp vụ.
 * Hỗ trợ phân tích đường dẫn SVG (M/m, L/l, H/h, V/v, C/c, S/s, Q/q, T/t, Z/z),
 * lấy mẫu đều theo độ dài cung và đối chiếu điểm bắt đầu, hướng nét cùng độ bám đường mẫu.
 */
public final class StrokeMatchEvaluator {

    private static final int RESAMPLE_COUNT = 32;
    private static final int CUBIC_SUBDIVISIONS = 16;
    private static final int QUADRATIC_SUBDIVISIONS = 12;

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
        List<StrokePoint> rawRef = sampleSvgPath(referenceSvgPath);
        if (rawRef.isEmpty() || userPolyline == null || userPolyline.isEmpty()) {
            return new StrokeEvaluationResult(false, FeedbackReason.OFF_PATH);
        }

        double refLength = polylineLength(rawRef);
        double userLength = polylineLength(userPolyline);
        StrokePoint refStart = rawRef.get(0);
        StrokePoint refEnd = rawRef.get(rawRef.size() - 1);
        StrokePoint userStart = userPolyline.get(0);
        StrokePoint userEnd = userPolyline.get(userPolyline.size() - 1);

        List<StrokePoint> refResampled = resample(rawRef, RESAMPLE_COUNT);
        List<StrokePoint> userResampled = resample(userPolyline, RESAMPLE_COUNT);

        double startDist = distance(userStart, refStart);
        double endDist = distance(userEnd, refEnd);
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
                double cosine = directionCosine(refStart, refEnd, userStart, userEnd);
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
        double refDisp = distance(refStart, refEnd);
        double userDisp = distance(userStart, userEnd);
        double cosine = directionCosine(refStart, refEnd, userStart, userEnd);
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
        List<StrokePoint> points = sampleSvgPath(svgPath);
        return polylineLength(points);
    }

    /**
     * Phân tích cú pháp đường dẫn SVG KanjiVG (hỗ trợ cả lệnh tuyệt đối và tương đối)
     * và lấy mẫu thành chuỗi tọa độ liên tục.
     *
     * @param svgPath chuỗi lệnh đường dẫn SVG
     * @return danh sách điểm dọc theo đường dẫn
     */
    public static List<StrokePoint> sampleSvgPath(String svgPath) {
        List<StrokePoint> points = new ArrayList<>();
        if (svgPath == null || svgPath.isBlank()) {
            return points;
        }

        SvgTokenizer tokenizer = new SvgTokenizer(svgPath);
        double curX = 0.0;
        double curY = 0.0;
        double subStartX = 0.0;
        double subStartY = 0.0;
        double lastCubicCtrlX = 0.0;
        double lastCubicCtrlY = 0.0;
        double lastQuadCtrlX = 0.0;
        double lastQuadCtrlY = 0.0;
        char lastCommand = 0;
        char activeCommand = 0;

        while (tokenizer.hasNext()) {
            if (tokenizer.peekIsCommand()) {
                activeCommand = tokenizer.nextCommand();
            } else if (activeCommand == 0) {
                break;
            }

            switch (activeCommand) {
                case 'M', 'm' -> {
                    if (!tokenizer.hasNumberPair()) {
                        return List.of();
                    }
                    double x = tokenizer.nextNumber();
                    double y = tokenizer.nextNumber();
                    if (activeCommand == 'm') {
                        x += curX;
                        y += curY;
                    }
                    curX = x;
                    curY = y;
                    subStartX = x;
                    subStartY = y;
                    addPointIfDistinct(points, curX, curY);
                    lastCommand = activeCommand;
                    // Theo chuẩn SVG, các cặp tọa độ theo sau M/m được hiểu ngầm là L/l
                    activeCommand = (activeCommand == 'M') ? 'L' : 'l';
                }
                case 'L', 'l' -> {
                    if (!tokenizer.hasNumberPair()) {
                        return List.of();
                    }
                    double x = tokenizer.nextNumber();
                    double y = tokenizer.nextNumber();
                    if (activeCommand == 'l') {
                        x += curX;
                        y += curY;
                    }
                    appendLine(points, curX, curY, x, y);
                    curX = x;
                    curY = y;
                    lastCommand = activeCommand;
                }
                case 'H', 'h' -> {
                    if (!tokenizer.hasNumber()) {
                        return List.of();
                    }
                    double x = tokenizer.nextNumber();
                    if (activeCommand == 'h') {
                        x += curX;
                    }
                    appendLine(points, curX, curY, x, curY);
                    curX = x;
                    lastCommand = activeCommand;
                }
                case 'V', 'v' -> {
                    if (!tokenizer.hasNumber()) {
                        return List.of();
                    }
                    double y = tokenizer.nextNumber();
                    if (activeCommand == 'v') {
                        y += curY;
                    }
                    appendLine(points, curX, curY, curX, y);
                    curY = y;
                    lastCommand = activeCommand;
                }
                case 'C', 'c' -> {
                    if (!tokenizer.hasNumbers(6)) {
                        return List.of();
                    }
                    double x1 = tokenizer.nextNumber();
                    double y1 = tokenizer.nextNumber();
                    double x2 = tokenizer.nextNumber();
                    double y2 = tokenizer.nextNumber();
                    double x = tokenizer.nextNumber();
                    double y = tokenizer.nextNumber();
                    if (activeCommand == 'c') {
                        x1 += curX;
                        y1 += curY;
                        x2 += curX;
                        y2 += curY;
                        x += curX;
                        y += curY;
                    }
                    appendCubic(points, curX, curY, x1, y1, x2, y2, x, y);
                    lastCubicCtrlX = x2;
                    lastCubicCtrlY = y2;
                    curX = x;
                    curY = y;
                    lastCommand = activeCommand;
                }
                case 'S', 's' -> {
                    if (!tokenizer.hasNumbers(4)) {
                        return List.of();
                    }
                    double x1;
                    double y1;
                    if (lastCommand == 'C' || lastCommand == 'c' || lastCommand == 'S' || lastCommand == 's') {
                        x1 = 2.0 * curX - lastCubicCtrlX;
                        y1 = 2.0 * curY - lastCubicCtrlY;
                    } else {
                        x1 = curX;
                        y1 = curY;
                    }
                    double x2 = tokenizer.nextNumber();
                    double y2 = tokenizer.nextNumber();
                    double x = tokenizer.nextNumber();
                    double y = tokenizer.nextNumber();
                    if (activeCommand == 's') {
                        x2 += curX;
                        y2 += curY;
                        x += curX;
                        y += curY;
                    }
                    appendCubic(points, curX, curY, x1, y1, x2, y2, x, y);
                    lastCubicCtrlX = x2;
                    lastCubicCtrlY = y2;
                    curX = x;
                    curY = y;
                    lastCommand = activeCommand;
                }
                case 'Q', 'q' -> {
                    if (!tokenizer.hasNumbers(4)) {
                        return List.of();
                    }
                    double x1 = tokenizer.nextNumber();
                    double y1 = tokenizer.nextNumber();
                    double x = tokenizer.nextNumber();
                    double y = tokenizer.nextNumber();
                    if (activeCommand == 'q') {
                        x1 += curX;
                        y1 += curY;
                        x += curX;
                        y += curY;
                    }
                    appendQuadratic(points, curX, curY, x1, y1, x, y);
                    lastQuadCtrlX = x1;
                    lastQuadCtrlY = y1;
                    curX = x;
                    curY = y;
                    lastCommand = activeCommand;
                }
                case 'T', 't' -> {
                    if (!tokenizer.hasNumberPair()) {
                        return List.of();
                    }
                    double x1;
                    double y1;
                    if (lastCommand == 'Q' || lastCommand == 'q' || lastCommand == 'T' || lastCommand == 't') {
                        x1 = 2.0 * curX - lastQuadCtrlX;
                        y1 = 2.0 * curY - lastQuadCtrlY;
                    } else {
                        x1 = curX;
                        y1 = curY;
                    }
                    double x = tokenizer.nextNumber();
                    double y = tokenizer.nextNumber();
                    if (activeCommand == 't') {
                        x += curX;
                        y += curY;
                    }
                    appendQuadratic(points, curX, curY, x1, y1, x, y);
                    lastQuadCtrlX = x1;
                    lastQuadCtrlY = y1;
                    curX = x;
                    curY = y;
                    lastCommand = activeCommand;
                }
                case 'A', 'a' -> {
                    if (!tokenizer.hasNumbers(7)) {
                        return List.of();
                    }
                    // Bỏ qua 5 tham số cung tròn và nối thẳng tới điểm cuối nếu dữ liệu SVG có lệnh A/a
                    tokenizer.nextNumber();
                    tokenizer.nextNumber();
                    tokenizer.nextNumber();
                    tokenizer.nextNumber();
                    tokenizer.nextNumber();
                    double x = tokenizer.nextNumber();
                    double y = tokenizer.nextNumber();
                    if (activeCommand == 'a') {
                        x += curX;
                        y += curY;
                    }
                    appendLine(points, curX, curY, x, y);
                    curX = x;
                    curY = y;
                    lastCommand = activeCommand;
                }
                case 'Z', 'z' -> {
                    appendLine(points, curX, curY, subStartX, subStartY);
                    curX = subStartX;
                    curY = subStartY;
                    lastCommand = activeCommand;
                    activeCommand = 0;
                }
                default -> {
                    return points;
                }
            }
        }
        return points;
    }

    private static void appendLine(List<StrokePoint> out, double x0, double y0, double x1, double y1) {
        double dist = Math.hypot(x1 - x0, y1 - y0);
        int steps = Math.max(2, (int) Math.ceil(dist / 3.0));
        for (int i = 1; i <= steps; i++) {
            double t = (double) i / steps;
            addPointIfDistinct(out, x0 + (x1 - x0) * t, y0 + (y1 - y0) * t);
        }
    }

    private static void appendCubic(
            List<StrokePoint> out,
            double x0, double y0,
            double x1, double y1,
            double x2, double y2,
            double x3, double y3
    ) {
        for (int i = 1; i <= CUBIC_SUBDIVISIONS; i++) {
            double t = (double) i / CUBIC_SUBDIVISIONS;
            double mt = 1.0 - t;
            double mt2 = mt * mt;
            double t2 = t * t;
            double x = mt2 * mt * x0 + 3.0 * mt2 * t * x1 + 3.0 * mt * t2 * x2 + t2 * t * x3;
            double y = mt2 * mt * y0 + 3.0 * mt2 * t * y1 + 3.0 * mt * t2 * y2 + t2 * t * y3;
            addPointIfDistinct(out, x, y);
        }
    }

    private static void appendQuadratic(
            List<StrokePoint> out,
            double x0, double y0,
            double x1, double y1,
            double x2, double y2
    ) {
        for (int i = 1; i <= QUADRATIC_SUBDIVISIONS; i++) {
            double t = (double) i / QUADRATIC_SUBDIVISIONS;
            double mt = 1.0 - t;
            double x = mt * mt * x0 + 2.0 * mt * t * x1 + t * t * x2;
            double y = mt * mt * y0 + 2.0 * mt * t * y1 + t * t * y2;
            addPointIfDistinct(out, x, y);
        }
    }

    private static void addPointIfDistinct(List<StrokePoint> out, double x, double y) {
        if (out.isEmpty()) {
            out.add(new StrokePoint(x, y));
            return;
        }
        StrokePoint last = out.get(out.size() - 1);
        if (Math.hypot(x - last.x(), y - last.y()) > 1e-4) {
            out.add(new StrokePoint(x, y));
        }
    }

    private static List<StrokePoint> resample(List<StrokePoint> points, int targetCount) {
        List<StrokePoint> result = new ArrayList<>(targetCount);
        if (points.isEmpty()) {
            return result;
        }
        double totalLength = polylineLength(points);
        if (points.size() == 1 || totalLength < 1e-4) {
            StrokePoint single = points.get(0);
            for (int i = 0; i < targetCount; i++) {
                result.add(single);
            }
            return result;
        }

        double stepLength = totalLength / (targetCount - 1);
        result.add(points.get(0));
        double accumulated = 0.0;
        int index = 1;
        StrokePoint prev = points.get(0);

        while (index < points.size() && result.size() < targetCount) {
            StrokePoint curr = points.get(index);
            double segLen = distance(prev, curr);
            if (accumulated + segLen >= stepLength && segLen > 1e-6) {
                double ratio = (stepLength - accumulated) / segLen;
                StrokePoint interpolated = new StrokePoint(
                        prev.x() + ratio * (curr.x() - prev.x()),
                        prev.y() + ratio * (curr.y() - prev.y())
                );
                result.add(interpolated);
                prev = interpolated;
                accumulated = 0.0;
            } else {
                accumulated += segLen;
                prev = curr;
                index++;
            }
        }
        StrokePoint last = points.get(points.size() - 1);
        while (result.size() < targetCount) {
            result.add(last);
        }
        return result;
    }

    private static double polylineLength(List<StrokePoint> points) {
        double length = 0.0;
        for (int i = 1; i < points.size(); i++) {
            length += distance(points.get(i - 1), points.get(i));
        }
        return length;
    }

    private static double meanCorrespondingDistance(List<StrokePoint> a, List<StrokePoint> b) {
        int count = Math.min(a.size(), b.size());
        if (count == 0) {
            return Double.MAX_VALUE;
        }
        double sum = 0.0;
        for (int i = 0; i < count; i++) {
            sum += distance(a.get(i), b.get(i));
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
            sum += distance(user.get(count - 1 - i), ref.get(i));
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
                double d = distance(p, q);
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
                double d = distance(p, q);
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

    private static double directionCosine(
            StrokePoint refStart, StrokePoint refEnd,
            StrokePoint userStart, StrokePoint userEnd
    ) {
        double rx = refEnd.x() - refStart.x();
        double ry = refEnd.y() - refStart.y();
        double ux = userEnd.x() - userStart.x();
        double uy = userEnd.y() - userStart.y();
        double rNorm = Math.hypot(rx, ry);
        double uNorm = Math.hypot(ux, uy);
        if (rNorm < 1e-6 || uNorm < 1e-6) {
            return 1.0;
        }
        return (rx * ux + ry * uy) / (rNorm * uNorm);
    }

    private static double distance(StrokePoint a, StrokePoint b) {
        return Math.hypot(a.x() - b.x(), a.y() - b.y());
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    /**
     * Bộ tách mã nguồn đường dẫn SVG gọn nhẹ, xử lý đúng chuỗi số liền kề (như 0.98-0.19 hoặc .5.25).
     */
    private static final class SvgTokenizer {

        private final String input;
        private final int length;
        private int pos;

        SvgTokenizer(String input) {
            this.input = input;
            this.length = input.length();
        }

        boolean hasNext() {
            skipSeparators();
            return pos < length;
        }

        boolean peekIsCommand() {
            skipSeparators();
            if (pos >= length) {
                return false;
            }
            char c = input.charAt(pos);
            return (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z');
        }

        char nextCommand() {
            skipSeparators();
            return input.charAt(pos++);
        }

        boolean hasNumber() {
            return hasNumbers(1);
        }

        boolean hasNumberPair() {
            return hasNumbers(2);
        }

        boolean hasNumbers(int count) {
            int saved = pos;
            for (int i = 0; i < count; i++) {
                if (!consumeNumberToken()) {
                    pos = saved;
                    return false;
                }
            }
            pos = saved;
            return true;
        }

        double nextNumber() {
            skipSeparators();
            int start = pos;
            if (!consumeNumberToken()) {
                return 0.0;
            }
            try {
                return Double.parseDouble(input.substring(start, pos));
            } catch (NumberFormatException exception) {
                return 0.0;
            }
        }

        /**
         * Đọc một mã số hợp lệ trong đường dẫn SVG; chỉ trả về true nếu tiêu thụ được ít nhất 1 chữ số
         * để tránh lỗi NumberFormatException với các ký tự rời rạc như '-', '+' hoặc '.'.
         */
        private boolean consumeNumberToken() {
            skipSeparators();
            int start = pos;
            if (pos >= length) {
                return false;
            }
            if (input.charAt(pos) == '+' || input.charAt(pos) == '-') {
                pos++;
            }
            int intStart = pos;
            while (pos < length && Character.isDigit(input.charAt(pos))) {
                pos++;
            }
            boolean hasDigits = pos > intStart;
            if (pos < length && input.charAt(pos) == '.') {
                pos++;
                int fracStart = pos;
                while (pos < length && Character.isDigit(input.charAt(pos))) {
                    pos++;
                }
                hasDigits = hasDigits || (pos > fracStart);
            }
            if (!hasDigits) {
                pos = start;
                return false;
            }
            if (pos < length && (input.charAt(pos) == 'e' || input.charAt(pos) == 'E')) {
                int expStart = pos;
                pos++;
                if (pos < length && (input.charAt(pos) == '+' || input.charAt(pos) == '-')) {
                    pos++;
                }
                int digitsStart = pos;
                while (pos < length && Character.isDigit(input.charAt(pos))) {
                    pos++;
                }
                if (pos == digitsStart) {
                    pos = expStart;
                }
            }
            return true;
        }

        private void skipSeparators() {
            while (pos < length) {
                char c = input.charAt(pos);
                if (c == ' ' || c == '\t' || c == '\r' || c == '\n' || c == ',') {
                    pos++;
                } else {
                    break;
                }
            }
        }
    }
}
