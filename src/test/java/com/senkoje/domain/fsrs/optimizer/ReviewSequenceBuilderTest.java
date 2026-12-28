package com.senkoje.domain.fsrs.optimizer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.domain.fsrs.optimizer.ReviewSequenceBuilder.CardReviewSequence;
import com.senkoje.domain.fsrs.optimizer.ReviewSequenceBuilder.Dataset;
import com.senkoje.domain.fsrs.optimizer.ReviewSequenceBuilder.TrainingSample;
import com.senkoje.domain.model.CardState;
import com.senkoje.domain.model.ReviewRating;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Kiểm thử đơn vị cho {@link ReviewSequenceBuilder}: lọc lịch sử thiếu, sắp xếp thời gian và xử lý lượt ôn trong ngày.
 */
class ReviewSequenceBuilderTest {

    private static final double EPSILON = 1e-9;
    private static final Instant BASE_TIME = Instant.parse("2026-05-01T08:00:00Z");

    private final ReviewSequenceBuilder builder = new ReviewSequenceBuilder();

    @Test
    void shouldGroupSortByTimeAndBuildSamplesForEveryReviewAfterFirst() {
        // Đầu vào cố ý xáo trộn cả mã thẻ lẫn thứ tự thời gian
        List<ReviewHistoryItem> items = List.of(
                new ReviewHistoryItem(20L, BASE_TIME.plus(Duration.ofDays(4)), ReviewRating.AGAIN, CardState.REVIEW),
                new ReviewHistoryItem(10L, BASE_TIME.plus(Duration.ofDays(5)), ReviewRating.EASY, CardState.REVIEW),
                new ReviewHistoryItem(10L, BASE_TIME, ReviewRating.GOOD, CardState.NEW),
                new ReviewHistoryItem(20L, BASE_TIME, ReviewRating.HARD, CardState.NEW),
                new ReviewHistoryItem(10L, BASE_TIME.plus(Duration.ofDays(2)), ReviewRating.GOOD, CardState.REVIEW)
        );

        Dataset dataset = builder.buildDataset(items);

        assertEquals(2, dataset.cardCount());
        assertEquals(3, dataset.reviewCount());
        assertEquals(0, dataset.droppedIncompleteCardCount());
        assertEquals(0, dataset.droppedSingleReviewCardCount());

        // Thứ tự thẻ phải tất định tăng dần theo cardId (10 rồi đến 20)
        List<CardReviewSequence> sequences = dataset.sequences();
        assertEquals(10L, sequences.get(0).cardId());
        assertEquals(20L, sequences.get(1).cardId());

        List<TrainingSample> samples = dataset.samples();
        // Mẫu 0: thẻ 10, lượt thứ 2 sau 2 ngày, đánh giá GOOD -> recall = 1
        TrainingSample sample0 = samples.get(0);
        assertEquals(10L, sample0.cardId());
        assertEquals(1, sample0.historyPrefix().size());
        assertEquals(ReviewRating.GOOD, sample0.historyPrefix().get(0).rating());
        assertEquals(0.0, sample0.historyPrefix().get(0).elapsedDays(), EPSILON);
        assertEquals(2.0, sample0.deltaDays(), EPSILON);
        assertEquals(1, sample0.actualRecall());

        // Mẫu 1: thẻ 10, lượt thứ 3 sau thêm 3 ngày (từ ngày 2 đến ngày 5), đánh giá EASY -> recall = 1
        TrainingSample sample1 = samples.get(1);
        assertEquals(10L, sample1.cardId());
        assertEquals(2, sample1.historyPrefix().size());
        assertEquals(2.0, sample1.historyPrefix().get(1).elapsedDays(), EPSILON);
        assertEquals(3.0, sample1.deltaDays(), EPSILON);
        assertEquals(1, sample1.actualRecall());

        // Mẫu 2: thẻ 20, lượt thứ 2 sau 4 ngày, đánh giá AGAIN -> recall = 0
        TrainingSample sample2 = samples.get(2);
        assertEquals(20L, sample2.cardId());
        assertEquals(1, sample2.historyPrefix().size());
        assertEquals(ReviewRating.HARD, sample2.historyPrefix().get(0).rating());
        assertEquals(4.0, sample2.deltaDays(), EPSILON);
        assertEquals(0, sample2.actualRecall());
    }

    @Test
    void shouldDropCardsWithIncompleteHistoryOrOnlyOneReview() {
        List<ReviewHistoryItem> items = List.of(
                // Thẻ 1: lịch sử đầy đủ từ NEW -> giữ lại (2 mẫu)
                new ReviewHistoryItem(1L, BASE_TIME, ReviewRating.GOOD, CardState.NEW),
                new ReviewHistoryItem(1L, BASE_TIME.plus(Duration.ofDays(1)), ReviewRating.GOOD, CardState.REVIEW),
                new ReviewHistoryItem(1L, BASE_TIME.plus(Duration.ofDays(4)), ReviewRating.AGAIN, CardState.REVIEW),

                // Thẻ 2: lượt đầu tiên đã ở REVIEW (không phải lượt học đầu tiên) -> loại bỏ
                new ReviewHistoryItem(2L, BASE_TIME, ReviewRating.GOOD, CardState.REVIEW),
                new ReviewHistoryItem(2L, BASE_TIME.plus(Duration.ofDays(3)), ReviewRating.GOOD, CardState.REVIEW),

                // Thẻ 3: lượt đầu tiên ở LEARNING -> loại bỏ
                new ReviewHistoryItem(3L, BASE_TIME, ReviewRating.HARD, CardState.LEARNING),
                new ReviewHistoryItem(3L, BASE_TIME.plus(Duration.ofDays(1)), ReviewRating.GOOD, CardState.REVIEW),

                // Thẻ 4: lượt đầu ở NEW nhưng xuất hiện thêm NEW ở lượt sau -> lịch sử không liên tục, loại bỏ
                new ReviewHistoryItem(4L, BASE_TIME, ReviewRating.GOOD, CardState.NEW),
                new ReviewHistoryItem(4L, BASE_TIME.plus(Duration.ofDays(2)), ReviewRating.GOOD, CardState.NEW),

                // Thẻ 5: chỉ có duy nhất 1 lượt ôn -> không có mẫu huấn luyện sau lượt đầu
                new ReviewHistoryItem(5L, BASE_TIME, ReviewRating.EASY, CardState.NEW)
        );

        Dataset dataset = builder.buildDataset(items);

        assertEquals(1, dataset.cardCount());
        assertEquals(2, dataset.reviewCount());
        assertEquals(3, dataset.droppedIncompleteCardCount());
        assertEquals(1, dataset.droppedSingleReviewCardCount());
        assertEquals(1L, dataset.sequences().getFirst().cardId());
    }

    @Test
    void shouldPreserveSameDayElapsedFractionsAndOrderEqualTimestampsWithNewFirst() {
        // Thẻ 100 có 1 lượt học ngắn hạn sau 6 giờ (0.25 ngày) rồi ôn tiếp sau 36 giờ (1.5 ngày)
        List<ReviewHistoryItem> items = List.of(
                new ReviewHistoryItem(100L, BASE_TIME, ReviewRating.AGAIN, CardState.NEW),
                new ReviewHistoryItem(100L, BASE_TIME.plus(Duration.ofHours(6)), ReviewRating.GOOD, CardState.LEARNING),
                new ReviewHistoryItem(100L, BASE_TIME.plus(Duration.ofHours(42)), ReviewRating.GOOD, CardState.REVIEW),
                // Thẻ 200 có 2 bản ghi trùng chính xác mốc thời gian nhưng đứng ngược thứ tự đầu vào
                new ReviewHistoryItem(200L, BASE_TIME, ReviewRating.GOOD, CardState.LEARNING),
                new ReviewHistoryItem(200L, BASE_TIME, ReviewRating.AGAIN, CardState.NEW)
        );

        Dataset dataset = builder.buildDataset(items);

        assertEquals(2, dataset.cardCount());
        assertEquals(3, dataset.reviewCount());

        TrainingSample sameDaySample = dataset.samples().get(0);
        assertEquals(100L, sameDaySample.cardId());
        assertEquals(0.25, sameDaySample.deltaDays(), EPSILON);
        assertTrue(sameDaySample.isSameDay());
        assertEquals(1, sameDaySample.actualRecall());

        TrainingSample multiDaySample = dataset.samples().get(1);
        assertEquals(100L, multiDaySample.cardId());
        assertEquals(2, multiDaySample.historyPrefix().size());
        assertTrue(multiDaySample.historyPrefix().get(1).isSameDay());
        assertEquals(0.25, multiDaySample.historyPrefix().get(1).elapsedDays(), EPSILON);
        assertEquals(1.5, multiDaySample.deltaDays(), EPSILON);
        assertFalse(multiDaySample.isSameDay());

        // Thẻ 200 phải sắp xếp NEW trước LEARNING khi trùng thời điểm
        TrainingSample tieSample = dataset.samples().get(2);
        assertEquals(200L, tieSample.cardId());
        assertEquals(ReviewRating.AGAIN, tieSample.historyPrefix().getFirst().rating());
        assertEquals(0.0, tieSample.deltaDays(), EPSILON);
        assertEquals(1, tieSample.actualRecall());
    }

    @Test
    void shouldAcceptThreeArgReviewHistoryItemWithoutPreviousStateMetadata() {
        List<ReviewHistoryItem> items = List.of(
                new ReviewHistoryItem(7L, BASE_TIME, ReviewRating.GOOD),
                new ReviewHistoryItem(7L, BASE_TIME.plus(Duration.ofDays(3)), ReviewRating.HARD)
        );

        List<TrainingSample> samples = builder.buildSamples(items);
        assertEquals(1, samples.size());
        assertEquals(3.0, samples.getFirst().deltaDays(), EPSILON);
        assertEquals(1, samples.getFirst().actualRecall());
    }
}
