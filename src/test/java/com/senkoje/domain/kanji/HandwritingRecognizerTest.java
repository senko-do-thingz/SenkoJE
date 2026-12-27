package com.senkoje.domain.kanji;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.domain.kanji.StrokeMatchEvaluator.StrokePoint;
import com.senkoje.domain.model.KanjiInfo;
import com.senkoje.infrastructure.kanji.OfflineKanjiDatasetService;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Kiểm thử đơn vị và độ chính xác cho bộ nhận diện chữ Hán viết tay ngoại tuyến {@link HandwritingRecognizer}:
 * xác minh độ chính xác top-1 / top-5 trên 200 chữ Hán mẫu có nhiễu ngẫu nhiên cố định hạt giống,
 * khả năng chịu lỗi hoán đổi thứ tự nét, xử lý đầu vào rỗng/1 nét/cực mảnh, bộ lọc số nét,
 * tính an toàn đa luồng và việc khởi tạo lười dùng chung qua {@link OfflineKanjiDatasetService}
 * mà không phân tích lại tệp {@code kanji_strokes.json} hai lần.
 */
class HandwritingRecognizerTest {

    private static OfflineKanjiDatasetService sharedDatasetService;
    private static HandwritingRecognizer sharedRecognizer;
    private static List<String> sortedKanjiList;

    @BeforeAll
    static void setUpSharedRecognizer() {
        sharedDatasetService = new OfflineKanjiDatasetService();
        sharedRecognizer = sharedDatasetService.getHandwritingRecognizer();
        sortedKanjiList = sharedDatasetService.findAll().stream()
                .map(KanjiInfo::kanji)
                .filter(kanji -> !sharedDatasetService.findStrokePaths(kanji).isEmpty())
                .sorted(Comparator.naturalOrder())
                .toList();
    }

    @Test
    void shouldAchieveHighTop1AndTop5AccuracyOn200DeterministicJitteredKanji() {
        assertEquals(2136, sharedRecognizer.getCandidateCount(),
                "Bộ nhận diện phải nạp đầy đủ 2.136 chữ Jouyou Kanji từ kanji_strokes.json");
        assertTrue(sortedKanjiList.size() >= 200);

        List<String> sampleKanji = selectDeterministicSample(sortedKanjiList, 200);
        SplittableRandom random = new SplittableRandom(20260417L);

        // Khởi động nhẹ JIT trước khi đo thời gian nhận diện trung bình
        for (int i = 0; i < 10; i++) {
            String warmKanji = sampleKanji.get(i);
            sharedRecognizer.recognize(
                    buildJitteredStrokes(sharedDatasetService.findStrokePaths(warmKanji), new SplittableRandom(i)),
                    5
            );
        }

        int top1Hits = 0;
        int top5Hits = 0;
        long totalNanos = 0L;
        long tenStrokeNanos = 0L;
        int tenStrokeCount = 0;
        List<String> top5Misses = new ArrayList<>();

        for (String targetKanji : sampleKanji) {
            List<String> svgPaths = sharedDatasetService.findStrokePaths(targetKanji);
            List<List<StrokePoint>> syntheticInput = buildJitteredStrokes(svgPaths, random);

            long startNanos = System.nanoTime();
            List<RecognitionCandidate> results = sharedRecognizer.recognize(syntheticInput, 5);
            long elapsedNanos = System.nanoTime() - startNanos;
            totalNanos += elapsedNanos;

            if (svgPaths.size() == 10) {
                tenStrokeNanos += elapsedNanos;
                tenStrokeCount++;
            }

            assertFalse(results.isEmpty(), "Phải trả về ứng viên cho chữ mẫu " + targetKanji);
            assertSortedAndNormalized(results);

            if (targetKanji.equals(results.get(0).kanji())) {
                top1Hits++;
            }
            boolean inTop5 = results.stream().anyMatch(c -> targetKanji.equals(c.kanji()));
            if (inTop5) {
                top5Hits++;
            } else {
                top5Misses.add(targetKanji + " -> " + results);
            }
        }

        // Đo thêm thời gian trung bình riêng trên tập chữ đúng 10 nét (để báo cáo hiệu năng)
        if (tenStrokeCount < 20) {
            List<String> tenStrokeKanji = sortedKanjiList.stream()
                    .filter(k -> sharedDatasetService.findStrokePaths(k).size() == 10)
                    .limit(20)
                    .toList();
            tenStrokeNanos = 0L;
            tenStrokeCount = 0;
            SplittableRandom tenRandom = new SplittableRandom(101010L);
            for (String kanji : tenStrokeKanji) {
                List<List<StrokePoint>> input = buildJitteredStrokes(
                        sharedDatasetService.findStrokePaths(kanji), tenRandom);
                long start = System.nanoTime();
                List<RecognitionCandidate> res = sharedRecognizer.recognize(input, 5);
                tenStrokeNanos += System.nanoTime() - start;
                tenStrokeCount++;
                assertFalse(res.isEmpty());
            }
        }

        double top1Accuracy = (100.0 * top1Hits) / sampleKanji.size();
        double top5Accuracy = (100.0 * top5Hits) / sampleKanji.size();
        double avgMs = (totalNanos / 1_000_000.0) / sampleKanji.size();
        double avg10StrokeMs = tenStrokeCount == 0 ? 0.0 : (tenStrokeNanos / 1_000_000.0) / tenStrokeCount;

        System.out.printf(
                "HandwritingRecognizer benchmark (n=%d): top-1=%.2f%% (%d/%d), top-5=%.2f%% (%d/%d), "
                        + "avg=%.2f ms, 10-stroke-avg=%.2f ms (samples=%d)%n",
                sampleKanji.size(), top1Accuracy, top1Hits, sampleKanji.size(),
                top5Accuracy, top5Hits, sampleKanji.size(), avgMs, avg10StrokeMs, tenStrokeCount
        );

        assertTrue(top1Accuracy >= 80.0,
                String.format("Độ chính xác top-1 (%.2f%%) phải đạt tối thiểu 80%%", top1Accuracy));
        assertTrue(top5Accuracy >= 95.0,
                String.format("Độ chính xác top-5 (%.2f%%) phải đạt tối thiểu 95%%; bỏ sót: %s",
                        top5Accuracy, top5Misses));
    }

    @Test
    void shouldStillReturnTargetInTop5WhenTwoStrokesAreSwapped() {
        SplittableRandom random = new SplittableRandom(998877L);

        // Kiểm tra cả hoán đổi hai nét liền kề và hai nét không liền kề ở nhiều mức số nét khác nhau
        List<int[]> swapCases = List.of(
                new int[] { 0, 1 },
                new int[] { 0, 2 },
                new int[] { 1, 2 },
                new int[] { 0, 3 },
                new int[] { 2, 5 },
                new int[] { 1, 7 },
                new int[] { 3, 8 }
        );
        List<String> kanjiCases = List.of("人", "大", "日", "木", "学", "食", "漢");

        for (int i = 0; i < kanjiCases.size(); i++) {
            String targetKanji = kanjiCases.get(i);
            int idxA = swapCases.get(i)[0];
            int idxB = swapCases.get(i)[1];

            List<String> svgPaths = sharedDatasetService.findStrokePaths(targetKanji);
            List<List<StrokePoint>> orderedInput = buildJitteredStrokes(svgPaths, random);
            List<List<StrokePoint>> swappedInput = new ArrayList<>(orderedInput);
            List<StrokePoint> tmp = swappedInput.get(idxA);
            swappedInput.set(idxA, swappedInput.get(idxB));
            swappedInput.set(idxB, tmp);

            List<RecognitionCandidate> swappedResults = sharedRecognizer.recognize(swappedInput, 5);
            assertSortedAndNormalized(swappedResults);
            assertTrue(
                    swappedResults.stream().anyMatch(c -> targetKanji.equals(c.kanji())),
                    "Chữ " + targetKanji + " khi hoán đổi nét " + idxA + " và " + idxB
                            + " phải vẫn nằm trong top-5, nhưng nhận được: " + swappedResults
            );

            // Chữ vẽ đúng thứ tự nét không bao giờ bị điểm thấp hơn khi hoán đổi trên cùng tập nét sạch
            List<List<StrokePoint>> cleanOrdered = svgPaths.stream()
                    .map(SvgStrokeSampler::sampleSvgPath)
                    .toList();
            List<List<StrokePoint>> cleanSwapped = new ArrayList<>(cleanOrdered);
            cleanSwapped.set(idxA, cleanOrdered.get(idxB));
            cleanSwapped.set(idxB, cleanOrdered.get(idxA));

            double orderedScore = findScoreForKanji(sharedRecognizer.recognize(cleanOrdered, 10), targetKanji);
            double swappedScore = findScoreForKanji(sharedRecognizer.recognize(cleanSwapped, 10), targetKanji);
            assertTrue(orderedScore >= swappedScore,
                    "Đúng thứ tự nét phải có điểm >= hoán đổi cho chữ " + targetKanji);
        }
    }

    @Test
    void shouldHandleEmptySingleStrokeThinAndDegenerateInputsGracefully() {
        // Đầu vào rỗng, null hoặc giới hạn không dương -> trả về danh sách rỗng
        assertTrue(sharedRecognizer.recognize(null, 5).isEmpty());
        assertTrue(sharedRecognizer.recognize(List.of(), 5).isEmpty());
        assertTrue(sharedRecognizer.recognize(List.of(List.of()), 5).isEmpty());
        assertTrue(sharedRecognizer.recognize(List.of(List.of(new StrokePoint(10, 50), new StrokePoint(90, 50))), 0)
                .isEmpty());
        assertTrue(sharedRecognizer.recognize(List.of(List.of(new StrokePoint(10, 50), new StrokePoint(90, 50))), -3)
                .isEmpty());

        // Chữ 1 nét 一 (đường ngang cực mảnh, chiều cao = 0)
        List<List<StrokePoint>> flatOne = List.of(List.of(
                new StrokePoint(12.0, 52.0),
                new StrokePoint(54.0, 52.0),
                new StrokePoint(96.0, 52.0)
        ));
        List<RecognitionCandidate> oneResults = sharedRecognizer.recognize(flatOne, 5);
        assertFalse(oneResults.isEmpty());
        assertSortedAndNormalized(oneResults);
        assertEquals("一", oneResults.get(0).kanji(), "Nét ngang đơn phẳng phải nhận diện đứng đầu là 一");

        // Chữ 1 nét 乙 có đường cong và móc phức tạp
        List<List<StrokePoint>> otsuInput = buildJitteredStrokes(
                sharedDatasetService.findStrokePaths("乙"), new SplittableRandom(42L));
        List<RecognitionCandidate> otsuResults = sharedRecognizer.recognize(otsuInput, 5);
        assertFalse(otsuResults.isEmpty());
        assertSortedAndNormalized(otsuResults);
        assertEquals("乙", otsuResults.get(0).kanji(), "Nét đơn 乙 phải nhận diện đứng đầu là 乙");

        // Nét dọc cực mảnh 丨 (chiều rộng = 0): không chia cho 0, không NaN/Infinity
        List<List<StrokePoint>> thinVertical = List.of(List.of(
                new StrokePoint(55.0, 10.0),
                new StrokePoint(55.0, 54.0),
                new StrokePoint(55.0, 98.0)
        ));
        List<RecognitionCandidate> verticalResults = sharedRecognizer.recognize(thinVertical, 5);
        assertFalse(verticalResults.isEmpty());
        assertSortedAndNormalized(verticalResults);

        // Chấm đơn suy biến (khung bao 0x0) và tọa độ không hữu hạn được lọc an toàn
        List<List<StrokePoint>> singleDot = List.of(List.of(new StrokePoint(45.0, 45.0)));
        List<RecognitionCandidate> dotResults = sharedRecognizer.recognize(singleDot, 5);
        assertFalse(dotResults.isEmpty());
        assertSortedAndNormalized(dotResults);

        List<List<StrokePoint>> nonFiniteOnly = List.of(List.of(
                new StrokePoint(Double.NaN, 10.0),
                new StrokePoint(20.0, Double.POSITIVE_INFINITY)
        ));
        assertTrue(sharedRecognizer.recognize(nonFiniteOnly, 5).isEmpty());
    }

    @Test
    void shouldApplyStrokeCountFilterExactCountBonusAndTolerateMissingOrExtraStroke() {
        // Kiểm tra bộ lọc số nét tùy chỉnh và thưởng điểm cho khớp chính xác số nét
        Map<String, List<String>> miniTemplates = new LinkedHashMap<>();
        miniTemplates.put("二", List.of("M20,30 L85,30", "M15,75 L90,75"));
        miniTemplates.put("三", List.of("M20,30 L85,30", "M25,52 L80,52", "M15,75 L90,75"));
        miniTemplates.put("川", List.of("M25,15 L25,90", "M55,15 L55,90", "M85,15 L85,90"));
        miniTemplates.put("日", List.of("M25,20 L25,85", "M25,20 L80,20 L80,85", "M25,52 L80,52", "M25,85 L80,85"));
        miniTemplates.put("田", List.of(
                "M20,20 L20,85", "M20,20 L85,20 L85,85", "M52,20 L52,85", "M20,52 L85,52", "M20,85 L85,85"));

        HandwritingRecognizer exactOnly = new HandwritingRecognizer(miniTemplates, 0);
        List<List<StrokePoint>> twoHorizontals = List.of(
                SvgStrokeSampler.sampleSvgPath("M20,30 L85,30"),
                SvgStrokeSampler.sampleSvgPath("M15,75 L90,75")
        );
        List<RecognitionCandidate> exactResults = exactOnly.recognize(twoHorizontals, 10);
        assertEquals(1, exactResults.size(), "Biên độ 0 chỉ được phép giữ lại ứng viên đúng 2 nét");
        assertEquals("二", exactResults.get(0).kanji());

        // Với biên độ +-2 trên 2 nét: chỉ giữ 2, 3, 4 nét (loại 田 có 5 nét) và 二 có thưởng đúng số nét cao hơn 三
        HandwritingRecognizer defaultTol = new HandwritingRecognizer(miniTemplates);
        List<RecognitionCandidate> tolResults = defaultTol.recognize(twoHorizontals, 10);
        assertTrue(tolResults.stream().noneMatch(c -> "田".equals(c.kanji())),
                "Chữ 5 nét phải bị lọc bỏ khi đầu vào có 2 nét với biên độ +-2");
        assertEquals("二", tolResults.get(0).kanji());
        assertTrue(tolResults.get(0).score() > findScoreForKanji(tolResults, "三"));

        // Kiểm tra trên toàn bộ tập 2.136 chữ khi người dùng vẽ thiếu 1 nét của chữ 漢 (12/13 nét)
        List<String> kanPaths = sharedDatasetService.findStrokePaths("漢");
        List<List<StrokePoint>> missingOneStroke = buildJitteredStrokes(
                kanPaths.subList(0, kanPaths.size() - 1), new SplittableRandom(777L));
        List<RecognitionCandidate> missingResults = sharedRecognizer.recognize(missingOneStroke, 5);
        assertTrue(missingResults.stream().anyMatch(c -> "漢".equals(c.kanji())),
                "Vẽ thiếu 1 nét của 漢 vẫn phải trả về 漢 trong top-5, nhận được: " + missingResults);

        // Kiểm tra khi người dùng lỡ vẽ dư thêm 1 nét thừa nhỏ trên chữ 学 (9 nét so với 8 nét chuẩn)
        List<List<StrokePoint>> extraOneStroke = new ArrayList<>(
                buildJitteredStrokes(sharedDatasetService.findStrokePaths("学"), new SplittableRandom(888L)));
        extraOneStroke.add(List.of(new StrokePoint(50.0, 50.0), new StrokePoint(56.0, 54.0)));
        List<RecognitionCandidate> extraResults = sharedRecognizer.recognize(extraOneStroke, 5);
        assertTrue(extraResults.stream().anyMatch(c -> "学".equals(c.kanji())),
                "Vẽ dư 1 nét nhỏ của 学 vẫn phải trả về 学 trong top-5, nhận được: " + extraResults);

        // Kiểm tra tham số không hợp lệ bị từ chối rõ ràng
        assertThrows(NullPointerException.class, () -> new HandwritingRecognizer(null));
        assertThrows(IllegalArgumentException.class, () -> new HandwritingRecognizer(miniTemplates, -1));
        assertThrows(IllegalArgumentException.class, () -> defaultTol.recognize(twoHorizontals, 5, -1));
    }

    @Test
    void shouldBeThreadSafeUnderConcurrentRecognitionCalls() throws Exception {
        List<String> sampleTargets = List.of("日", "水", "木", "学", "食", "語", "漢", "鬱");
        List<List<List<StrokePoint>>> inputs = new ArrayList<>();
        List<List<RecognitionCandidate>> expected = new ArrayList<>();
        SplittableRandom random = new SplittableRandom(556677L);

        for (String target : sampleTargets) {
            List<List<StrokePoint>> input = buildJitteredStrokes(
                    sharedDatasetService.findStrokePaths(target), random);
            inputs.add(input);
            expected.add(sharedRecognizer.recognize(input, 5));
        }

        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Callable<Boolean>> tasks = new ArrayList<>();
            for (int round = 0; round < 3; round++) {
                for (int i = 0; i < sampleTargets.size(); i++) {
                    final int index = i;
                    tasks.add(() -> expected.get(index).equals(sharedRecognizer.recognize(inputs.get(index), 5)));
                }
            }
            List<Future<Boolean>> futures = pool.invokeAll(tasks);
            for (Future<Boolean> future : futures) {
                assertTrue(future.get(), "Kết quả nhận diện song song phải khớp hoàn toàn kết quả tuần tự");
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void shouldLazilyExposeSharedRecognizerInOfflineKanjiDatasetServiceWithoutParsingStrokesJsonTwice()
            throws Exception {
        // Trường hợp 1: warmUp() trước -> bộ nhận diện vẫn chưa dựng (lười), sau đó gọi getHandwritingRecognizer()
        // phải tái sử dụng bản đồ nét đã đệm và chỉ mở tệp kanji_strokes.json đúng 1 lần
        AtomicInteger parseCountAfterWarmUp = new AtomicInteger(0);
        OfflineKanjiDatasetService warmFirstService = new OfflineKanjiDatasetService() {
            @Override
            protected InputStream openStrokesResourceStream() {
                parseCountAfterWarmUp.incrementAndGet();
                return super.openStrokesResourceStream();
            }
        };

        assertFalse(warmFirstService.isHandwritingRecognizerLoaded());
        warmFirstService.warmUp();
        assertEquals(1, parseCountAfterWarmUp.get());
        assertFalse(warmFirstService.isHandwritingRecognizerLoaded(),
                "warmUp() không được dựng sẵn HandwritingRecognizer trước khi có nhu cầu sử dụng");

        HandwritingRecognizer recognizer1 = warmFirstService.getHandwritingRecognizer();
        assertTrue(warmFirstService.isHandwritingRecognizerLoaded());
        assertEquals(2136, recognizer1.getCandidateCount());
        assertSame(recognizer1, warmFirstService.getHandwritingRecognizer());
        assertEquals(1, parseCountAfterWarmUp.get(),
                "Không được phân tích lại kanji_strokes.json lần thứ hai khi khởi tạo HandwritingRecognizer");

        // Trường hợp 2: gọi getHandwritingRecognizer() song song trước khi gọi findStrokePaths()
        // vẫn chỉ mở kanji_strokes.json đúng 1 lần và mọi luồng đều nhận cùng một thể hiện dùng chung
        AtomicInteger parseCountRecognizerFirst = new AtomicInteger(0);
        OfflineKanjiDatasetService recognizerFirstService = new OfflineKanjiDatasetService() {
            @Override
            protected InputStream openStrokesResourceStream() {
                parseCountRecognizerFirst.incrementAndGet();
                return super.openStrokesResourceStream();
            }
        };

        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Callable<HandwritingRecognizer>> calls = List.of(
                    recognizerFirstService::getHandwritingRecognizer,
                    recognizerFirstService::getHandwritingRecognizer,
                    recognizerFirstService::getHandwritingRecognizer,
                    recognizerFirstService::getHandwritingRecognizer
            );
            List<Future<HandwritingRecognizer>> futures = pool.invokeAll(calls);
            HandwritingRecognizer first = futures.get(0).get();
            for (Future<HandwritingRecognizer> future : futures) {
                assertSame(first, future.get(), "Mọi luồng phải nhận cùng một thể hiện HandwritingRecognizer dùng chung");
            }
        } finally {
            pool.shutdownNow();
        }

        assertEquals(4, recognizerFirstService.findStrokePaths("日").size());
        assertEquals(2136, recognizerFirstService.strokeDatasetSize());
        assertEquals(1, parseCountRecognizerFirst.get(),
                "kanji_strokes.json chỉ được phép phân tích duy nhất 1 lần ngay cả khi gọi đồng thời");
    }

    private static List<String> selectDeterministicSample(List<String> sortedKanji, int sampleSize) {
        List<String> selected = new ArrayList<>(sampleSize);
        int total = sortedKanji.size();
        for (int i = 0; i < sampleSize; i++) {
            int index = (int) (((long) i * total) / sampleSize);
            selected.add(sortedKanji.get(index));
        }
        return selected;
    }

    /**
     * Tạo tập nét viết tay giả lập từ đường dẫn KanjiVG với phép tịnh tiến, co giãn, biến dạng tỉ lệ,
     * xoay nhẹ, dịch chuyển từng nét và nhiễu điểm có kiểm soát để mô phỏng thao tác vẽ chuột thực tế.
     */
    private static List<List<StrokePoint>> buildJitteredStrokes(List<String> svgPaths, SplittableRandom random) {
        double globalShiftX = random.nextDouble(-20.0, 20.0);
        double globalShiftY = random.nextDouble(-20.0, 20.0);
        double scaleX = random.nextDouble(0.75, 1.30);
        double scaleY = scaleX * random.nextDouble(0.88, 1.14);
        double angle = Math.toRadians(random.nextDouble(-5.0, 5.0));
        double cos = Math.cos(angle);
        double sin = Math.sin(angle);

        List<List<StrokePoint>> strokes = new ArrayList<>(svgPaths.size());
        for (String svgPath : svgPaths) {
            List<StrokePoint> sampled = SvgStrokeSampler.sampleSvgPath(svgPath);
            if (sampled.isEmpty()) {
                continue;
            }
            double strokeDriftX = random.nextDouble(-3.2, 3.2);
            double strokeDriftY = random.nextDouble(-3.2, 3.2);
            List<StrokePoint> jittered = new ArrayList<>(sampled.size());
            int step = sampled.size() > 12 ? 2 : 1;
            for (int i = 0; i < sampled.size(); i += step) {
                jittered.add(jitterPoint(sampled.get(i), cos, sin, scaleX, scaleY,
                        globalShiftX + strokeDriftX, globalShiftY + strokeDriftY, random));
            }
            StrokePoint last = sampled.get(sampled.size() - 1);
            if ((sampled.size() - 1) % step != 0) {
                jittered.add(jitterPoint(last, cos, sin, scaleX, scaleY,
                        globalShiftX + strokeDriftX, globalShiftY + strokeDriftY, random));
            }
            strokes.add(jittered);
        }
        return strokes;
    }

    private static StrokePoint jitterPoint(
            StrokePoint point,
            double cos,
            double sin,
            double scaleX,
            double scaleY,
            double offsetX,
            double offsetY,
            SplittableRandom random
    ) {
        double cx = point.x() - 54.5;
        double cy = point.y() - 54.5;
        double rx = cx * cos - cy * sin + 54.5;
        double ry = cx * sin + cy * cos + 54.5;
        double nx = rx * scaleX + offsetX + random.nextDouble(-2.2, 2.2);
        double ny = ry * scaleY + offsetY + random.nextDouble(-2.2, 2.2);
        return new StrokePoint(nx, ny);
    }

    private static void assertSortedAndNormalized(List<RecognitionCandidate> candidates) {
        double prevScore = Double.POSITIVE_INFINITY;
        for (RecognitionCandidate candidate : candidates) {
            assertTrue(Double.isFinite(candidate.score()), "Điểm phải hữu hạn");
            assertTrue(candidate.score() >= 0.0 && candidate.score() <= 1.0,
                    "Điểm phải nằm trong [0.0, 1.0], nhận được: " + candidate.score());
            assertTrue(candidate.score() <= prevScore,
                    "Danh sách ứng viên phải sắp xếp giảm dần theo điểm");
            prevScore = candidate.score();
        }
    }

    private static double findScoreForKanji(List<RecognitionCandidate> candidates, String kanji) {
        return candidates.stream()
                .filter(c -> kanji.equals(c.kanji()))
                .findFirst()
                .map(RecognitionCandidate::score)
                .orElseThrow(() -> new AssertionError("Không tìm thấy chữ " + kanji + " trong " + candidates));
    }
}
