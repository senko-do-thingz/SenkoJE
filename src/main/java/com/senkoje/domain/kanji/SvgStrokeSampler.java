package com.senkoje.domain.kanji;

import com.senkoje.domain.kanji.StrokeMatchEvaluator.StrokePoint;
import java.util.ArrayList;
import java.util.List;

/**
 * Tiện ích nội bộ gói dùng chung cho tầng nghiệp vụ Kanji nhằm phân tích cú pháp đường dẫn SVG KanjiVG,
 * lấy mẫu đều theo độ dài cung và tính các đại lượng hình học cơ bản trên đường gấp khúc.
 */
final class SvgStrokeSampler {

    private static final int CUBIC_SUBDIVISIONS = 16;
    private static final int QUADRATIC_SUBDIVISIONS = 12;

    private SvgStrokeSampler() {
    }

    /**
     * Phân tích cú pháp đường dẫn SVG KanjiVG (hỗ trợ cả lệnh tuyệt đối và tương đối)
     * và lấy mẫu thành chuỗi tọa độ liên tục.
     *
     * @param svgPath chuỗi lệnh đường dẫn SVG
     * @return danh sách điểm dọc theo đường dẫn
     */
    static List<StrokePoint> sampleSvgPath(String svgPath) {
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

    /**
     * Lấy mẫu lại đường gấp khúc thành đúng {@code targetCount} điểm cách đều theo độ dài cung.
     *
     * @param points danh sách điểm ban đầu của nét vẽ
     * @param targetCount số lượng điểm mục tiêu cần lấy mẫu
     * @return danh sách điểm đã lấy mẫu đều theo độ dài cung
     */
    static List<StrokePoint> resample(List<StrokePoint> points, int targetCount) {
        List<StrokePoint> result = new ArrayList<>(targetCount);
        if (points.isEmpty() || targetCount <= 0) {
            return result;
        }
        double totalLength = polylineLength(points);
        if (points.size() == 1 || targetCount == 1 || totalLength < 1e-4) {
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

    /**
     * Tính tổng độ dài đường gấp khúc đi qua danh sách điểm theo thứ tự.
     *
     * @param points danh sách tọa độ của nét
     * @return tổng độ dài Euclidean
     */
    static double polylineLength(List<StrokePoint> points) {
        double length = 0.0;
        for (int i = 1; i < points.size(); i++) {
            length += distance(points.get(i - 1), points.get(i));
        }
        return length;
    }

    /**
     * Tính cosin góc lệch giữa hướng tổng thể của hai nét viết.
     *
     * @param refStart điểm đầu nét chuẩn
     * @param refEnd điểm cuối nét chuẩn
     * @param userStart điểm đầu nét người dùng
     * @param userEnd điểm cuối nét người dùng
     * @return giá trị cosin trong [-1.0, 1.0] (trả về 1.0 nếu một trong hai nét quá ngắn)
     */
    static double directionCosine(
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

    /**
     * Tính khoảng cách Euclidean giữa hai điểm trong mặt phẳng 2 chiều.
     *
     * @param a điểm thứ nhất
     * @param b điểm thứ hai
     * @return khoảng cách giữa hai điểm
     */
    static double distance(StrokePoint a, StrokePoint b) {
        return Math.hypot(a.x() - b.x(), a.y() - b.y());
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
