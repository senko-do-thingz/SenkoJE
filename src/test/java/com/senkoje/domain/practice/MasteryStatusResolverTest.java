package com.senkoje.domain.practice;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.domain.model.CardState;
import com.senkoje.domain.model.ReviewState;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/**
 * Kiểm thử đơn vị cho {@link MasteryStatusResolver} xác minh thứ tự ưu tiên 4 trạng thái
 * thống nhất theo Hợp đồng 1 và bộ lọc {@link CardScope#UNMASTERED_ONLY}.
 */
class MasteryStatusResolverTest {

    private static final Instant NOW = Instant.parse("2026-04-01T10:00:00Z");

    private final MasteryStatusResolver resolver = new MasteryStatusResolver();

    @Test
    void shouldResolveMasteredOnlyForFsrsReviewWithStabilityAtLeast21Days() {
        ReviewState atThreshold = reviewState(CardState.REVIEW, 21.0, 4);
        ReviewState aboveThreshold = reviewState(CardState.REVIEW, 45.5, 6);
        ReviewState belowThreshold = reviewState(CardState.REVIEW, 20.99, 4);

        assertEquals(MasteryStatus.MASTERED, resolver.resolve(atThreshold, 0));
        assertEquals(MasteryStatus.MASTERED, resolver.resolve(aboveThreshold, null));
        assertEquals(MasteryStatus.STILL_LEARNING, resolver.resolve(belowThreshold, 2));
    }

    @Test
    void shouldPrioritizeFsrsHistoryOverLearnStageWhenRepetitionsGreaterThanZero() {
        // Thẻ vừa bàn giao từ Learn (stage = 2) sang FSRS ở trạng thái LEARNING không được báo MASTERED
        ReviewState fsrsLearning = reviewState(CardState.LEARNING, 30.0, 1);
        ReviewState fsrsRelearning = reviewState(CardState.RELEARNING, 28.0, 5);

        assertEquals(MasteryStatus.STILL_LEARNING, resolver.resolve(fsrsLearning, 2));
        assertEquals(MasteryStatus.STILL_LEARNING, resolver.resolve(fsrsRelearning, 2));
    }

    @Test
    void shouldFallbackToLearnStageWhenFsrsStateIsNullOrNewWithZeroRepetitions() {
        ReviewState fsrsNew = ReviewState.initialNew(10L, NOW);

        assertEquals(MasteryStatus.LEARN_COMPLETED, resolver.resolve(null, 2));
        assertEquals(MasteryStatus.LEARN_COMPLETED, resolver.resolve(fsrsNew, 2));
        assertEquals(MasteryStatus.STILL_LEARNING, resolver.resolve(null, 1));
        assertEquals(MasteryStatus.STILL_LEARNING, resolver.resolve(fsrsNew, 1));
        assertEquals(MasteryStatus.UNSTUDIED, resolver.resolve(null, 0));
        assertEquals(MasteryStatus.UNSTUDIED, resolver.resolve(null, null));
        assertEquals(MasteryStatus.UNSTUDIED, resolver.resolve(fsrsNew, 0));
        assertEquals(MasteryStatus.UNSTUDIED, resolver.resolve(fsrsNew, null));
    }

    @Test
    void shouldIdentifyUnmasteredStatusesConsistentlyForUnmasteredScope() {
        assertTrue(resolver.isUnmastered(MasteryStatus.UNSTUDIED));
        assertTrue(resolver.isUnmastered(MasteryStatus.STILL_LEARNING));
        assertFalse(resolver.isUnmastered(MasteryStatus.LEARN_COMPLETED));
        assertFalse(resolver.isUnmastered(MasteryStatus.MASTERED));

        assertTrue(resolver.isUnmastered(null, 0));
        assertTrue(resolver.isUnmastered(reviewState(CardState.LEARNING, 5.0, 1), 2));
        assertFalse(resolver.isUnmastered(ReviewState.initialNew(1L, NOW), 2));
        assertFalse(resolver.isUnmastered(reviewState(CardState.REVIEW, 21.0, 3), 0));

        assertThrows(NullPointerException.class, () -> resolver.isUnmastered(null));
    }

    private static ReviewState reviewState(CardState state, double stability, int repetitions) {
        return new ReviewState(
                1L,
                state,
                stability,
                5.0,
                null,
                NOW,
                NOW,
                stability,
                1.0,
                repetitions,
                0,
                NOW
        );
    }
}
