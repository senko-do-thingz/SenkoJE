package com.senkoje.domain.kanji;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.domain.kanji.StrokeMatchEvaluator.FeedbackReason;
import com.senkoje.domain.kanji.StrokeMatchEvaluator.StrokeEvaluationResult;
import com.senkoje.domain.kanji.StrokeMatchEvaluator.StrokePoint;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Kiểm thử đơn vị thuần Java cho StrokeMatchEvaluator:
 * xác minh phân tích cú pháp đường dẫn SVG tuyệt đối/tương đối của KanjiVG,
 * chấm điểm nét ngang, nét dọc, nét cong, phát hiện đi ngược chiều, sai điểm bắt đầu,
 * lệch đường mẫu và dung sai thân thiện cho nét chấm ngắn.
 */
class StrokeMatchEvaluatorTest {

    @Test
    void shouldAcceptHorizontalVerticalAndRelativeSvgStrokes() {
        // Nét ngang tuyệt đối (M, L) với chút rung nhẹ giống thao tác chuột
        StrokeEvaluationResult horizontal = StrokeMatchEvaluator.evaluate(
                "M15,50 L95,50",
                List.of(new StrokePoint(19, 53), new StrokePoint(55, 47), new StrokePoint(91, 52))
        );
        assertTrue(horizontal.accepted());
        assertEquals(FeedbackReason.MATCHED, horizontal.reason());

        // Nét dọc dùng lệnh tương đối (v)
        StrokeEvaluationResult vertical = StrokeMatchEvaluator.evaluate(
                "M54,14 v78",
                List.of(new StrokePoint(52, 17), new StrokePoint(56, 54), new StrokePoint(53, 89))
        );
        assertTrue(vertical.accepted());
        assertEquals(FeedbackReason.MATCHED, vertical.reason());

        // Nét ngang dùng lệnh tương đối (h) và bậc hai (q)
        StrokeEvaluationResult quad = StrokeMatchEvaluator.evaluate(
                "M20,25 h30 q20,20 35,55",
                List.of(
                        new StrokePoint(21, 26),
                        new StrokePoint(48, 27),
                        new StrokePoint(68, 52),
                        new StrokePoint(83, 78)
                )
        );
        assertTrue(quad.accepted());
        assertEquals(FeedbackReason.MATCHED, quad.reason());
    }

    @Test
    void shouldParseAndAcceptKanjiVgRelativeCubicAndSmoothCubicPaths() {
        // Đường dẫn KanjiVG thực tế có chuỗi số âm dính liền và lệnh c/s tương đối
        String kanjiVgCurve = "M52.75,10.5c0.11,0.98-0.19,2.67-0.97,3.93s-9.89,14.87-20.03,22.32";
        List<StrokePoint> sampled = StrokeMatchEvaluator.sampleSvgPath(kanjiVgCurve);
        assertTrue(sampled.size() >= 10, "Đường cong KanjiVG phải lấy mẫu được đầy đủ các điểm trung gian");
        assertEquals(52.75, sampled.get(0).x(), 0.01);
        assertEquals(10.5, sampled.get(0).y(), 0.01);

        // Mô phỏng nét vẽ người dùng bám gần đường cong với độ lệch chuột nhẹ
        List<StrokePoint> userCurve = new ArrayList<>();
        for (int i = 0; i < sampled.size(); i += 3) {
            StrokePoint p = sampled.get(i);
            userCurve.add(new StrokePoint(p.x() + 2.5, p.y() - 2.0));
        }
        userCurve.add(sampled.get(sampled.size() - 1));

        StrokeEvaluationResult result = StrokeMatchEvaluator.evaluate(kanjiVgCurve, userCurve);
        assertTrue(result.accepted());
        assertEquals(FeedbackReason.MATCHED, result.reason());
    }

    @Test
    void shouldRejectReversedDirectionStrokesAsWrongDirection() {
        String horizontal = "M15,50 L95,50";
        StrokeEvaluationResult reversedLine = StrokeMatchEvaluator.evaluate(
                horizontal,
                List.of(new StrokePoint(93, 50), new StrokePoint(55, 51), new StrokePoint(17, 50))
        );
        assertFalse(reversedLine.accepted());
        assertEquals(FeedbackReason.WRONG_DIRECTION, reversedLine.reason());

        String kanjiVgCurve = "M52.75,10.5c0.11,0.98-0.19,2.67-0.97,3.93c-3.2,5.15-9.89,14.87-20.03,22.32";
        List<StrokePoint> reversedCurve = new ArrayList<>(StrokeMatchEvaluator.sampleSvgPath(kanjiVgCurve));
        Collections.reverse(reversedCurve);
        StrokeEvaluationResult reversedCurveResult = StrokeMatchEvaluator.evaluate(kanjiVgCurve, reversedCurve);
        assertFalse(reversedCurveResult.accepted());
        assertEquals(FeedbackReason.WRONG_DIRECTION, reversedCurveResult.reason());
    }

    @Test
    void shouldRejectWrongStartWrongHeadingAndOffPathDetours() {
        String horizontal = "M15,50 L95,50";

        // Bắt đầu hoàn toàn sai vị trí (ở góc dưới phải)
        StrokeEvaluationResult wrongStart = StrokeMatchEvaluator.evaluate(
                horizontal,
                List.of(new StrokePoint(60, 92), new StrokePoint(92, 92))
        );
        assertFalse(wrongStart.accepted());
        assertEquals(FeedbackReason.WRONG_START, wrongStart.reason());

        // Bắt đầu đúng chấm đỏ nhưng kéo thẳng xuống thay vì kéo ngang
        StrokeEvaluationResult wrongHeading = StrokeMatchEvaluator.evaluate(
                horizontal,
                List.of(new StrokePoint(16, 50), new StrokePoint(16, 95))
        );
        assertFalse(wrongHeading.accepted());
        assertEquals(FeedbackReason.WRONG_DIRECTION, wrongHeading.reason());

        // Bắt đầu và kết thúc đúng nhưng đi vòng quá xa đường mẫu
        StrokeEvaluationResult offPath = StrokeMatchEvaluator.evaluate(
                horizontal,
                List.of(new StrokePoint(15, 50), new StrokePoint(55, 5), new StrokePoint(95, 50))
        );
        assertFalse(offPath.accepted());
        assertEquals(FeedbackReason.OFF_PATH, offPath.reason());
    }

    @Test
    void shouldApplyForgivingToleranceForShortDotsAndEstimatePathLength() {
        String shortDot = "M48,18c2.2,2.5,4.8,5.5,6.5,8.2";
        double shortLength = StrokeMatchEvaluator.estimatePathLength(shortDot);
        double longLength = StrokeMatchEvaluator.estimatePathLength("M15,20 L95,20 L95,95");
        assertTrue(shortLength > 5.0 && shortLength < 18.0);
        assertTrue(longLength > 140.0);

        // Cú kéo chuột ngắn hoặc hơi lệch cho nét chấm vẫn phải được chấp nhận
        StrokeEvaluationResult dotOk = StrokeMatchEvaluator.evaluate(
                shortDot,
                List.of(new StrokePoint(51, 20), new StrokePoint(56, 27))
        );
        assertTrue(dotOk.accepted());
        assertEquals(FeedbackReason.MATCHED, dotOk.reason());

        // Chấm ở góc hoàn toàn khác vẫn bị từ chối vì sai điểm bắt đầu
        StrokeEvaluationResult dotFar = StrokeMatchEvaluator.evaluate(
                shortDot,
                List.of(new StrokePoint(92, 92), new StrokePoint(95, 95))
        );
        assertFalse(dotFar.accepted());
        assertEquals(FeedbackReason.WRONG_START, dotFar.reason());
    }

    @Test
    void shouldGracefullyRejectMalformedSvgTokensWithoutThrowing() {
        List<StrokePoint> sampleUserStroke = List.of(new StrokePoint(10, 20), new StrokePoint(80, 20));
        for (String malformed : List.of("M 10 -", "M . .", "C 1 2 +", "M 10 20 L 30 -", "-", ".", "M + -")) {
            assertTrue(StrokeMatchEvaluator.sampleSvgPath(malformed).isEmpty(),
                    "Đường dẫn SVG lỗi '" + malformed + "' phải trả về danh sách rỗng thay vì ném ngoại lệ");
            StrokeEvaluationResult result = StrokeMatchEvaluator.evaluate(malformed, sampleUserStroke);
            assertFalse(result.accepted());
            assertEquals(FeedbackReason.OFF_PATH, result.reason());
        }
    }
}
