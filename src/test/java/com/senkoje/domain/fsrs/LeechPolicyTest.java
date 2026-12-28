package com.senkoje.domain.fsrs;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.domain.model.CardState;
import com.senkoje.domain.model.DeckSettings;
import com.senkoje.domain.model.LeechAction;
import com.senkoje.domain.model.ReviewRating;
import com.senkoje.domain.service.DeckSettingsValidator;
import com.senkoje.domain.service.DomainValidationException;
import org.junit.jupiter.api.Test;

/**
 * Kiểm thử đơn vị cho LeechPolicy và kiểm tra tính hợp lệ cấu hình thẻ khó nhớ trong DeckSettingsValidator.
 */
class LeechPolicyTest {

    private final LeechPolicy policy = new LeechPolicy();
    private final DeckSettingsValidator validator = new DeckSettingsValidator();

    @Test
    void shouldNeverTriggerWhenThresholdIsZeroOrNegative() {
        assertFalse(policy.isLeechTriggered(CardState.REVIEW, ReviewRating.AGAIN, 1, 0));
        assertFalse(policy.isLeechTriggered(CardState.REVIEW, ReviewRating.AGAIN, 8, 0));
        assertFalse(policy.isLeechTriggered(CardState.REVIEW, ReviewRating.AGAIN, 100, 0));
        assertFalse(policy.isLeechTriggered(CardState.REVIEW, ReviewRating.AGAIN, 5, -3));
    }

    @Test
    void shouldTriggerOnEveryLapseWhenThresholdIsOne() {
        assertFalse(policy.isLeechTriggered(CardState.REVIEW, ReviewRating.AGAIN, 0, 1));
        assertTrue(policy.isLeechTriggered(CardState.REVIEW, ReviewRating.AGAIN, 1, 1));
        assertTrue(policy.isLeechTriggered(CardState.REVIEW, ReviewRating.AGAIN, 2, 1));
        assertTrue(policy.isLeechTriggered(CardState.REVIEW, ReviewRating.AGAIN, 3, 1));
    }

    @Test
    void shouldTriggerAtThresholdAndRepeatEveryHalfThresholdLapses() {
        // Ngưỡng mặc định 8 -> lặp mỗi max(1, 8 / 2) = 4 lần quên: 8, 12, 16, 20
        for (int lapses = 0; lapses <= 20; lapses++) {
            boolean expected = lapses == 8 || lapses == 12 || lapses == 16 || lapses == 20;
            assertTrue(
                    expected == policy.isLeechTriggered(CardState.REVIEW, ReviewRating.AGAIN, lapses, 8),
                    "Unexpected trigger result for threshold=8 at lapses=" + lapses
            );
        }

        // Ngưỡng lẻ 5 -> lặp mỗi max(1, 5 / 2) = 2 lần quên: 5, 7, 9
        assertFalse(policy.isLeechTriggered(CardState.REVIEW, ReviewRating.AGAIN, 4, 5));
        assertTrue(policy.isLeechTriggered(CardState.REVIEW, ReviewRating.AGAIN, 5, 5));
        assertFalse(policy.isLeechTriggered(CardState.REVIEW, ReviewRating.AGAIN, 6, 5));
        assertTrue(policy.isLeechTriggered(CardState.REVIEW, ReviewRating.AGAIN, 7, 5));
        assertFalse(policy.isLeechTriggered(CardState.REVIEW, ReviewRating.AGAIN, 8, 5));
        assertTrue(policy.isLeechTriggered(CardState.REVIEW, ReviewRating.AGAIN, 9, 5));

        // Ngưỡng 2 và 3 -> lặp mỗi max(1, threshold / 2) = 1 lần quên
        assertTrue(policy.isLeechTriggered(CardState.REVIEW, ReviewRating.AGAIN, 2, 2));
        assertTrue(policy.isLeechTriggered(CardState.REVIEW, ReviewRating.AGAIN, 3, 2));
        assertTrue(policy.isLeechTriggered(CardState.REVIEW, ReviewRating.AGAIN, 3, 3));
        assertTrue(policy.isLeechTriggered(CardState.REVIEW, ReviewRating.AGAIN, 4, 3));
    }

    @Test
    void shouldNeverTriggerForNonReviewStatesOrNonAgainRatings() {
        assertFalse(policy.isLeechTriggered(CardState.NEW, ReviewRating.AGAIN, 8, 8));
        assertFalse(policy.isLeechTriggered(CardState.LEARNING, ReviewRating.AGAIN, 8, 8));
        assertFalse(policy.isLeechTriggered(CardState.RELEARNING, ReviewRating.AGAIN, 8, 8));
        assertFalse(policy.isLeechTriggered(null, ReviewRating.AGAIN, 8, 8));

        assertFalse(policy.isLeechTriggered(CardState.REVIEW, ReviewRating.HARD, 8, 8));
        assertFalse(policy.isLeechTriggered(CardState.REVIEW, ReviewRating.GOOD, 8, 8));
        assertFalse(policy.isLeechTriggered(CardState.REVIEW, ReviewRating.EASY, 8, 8));
        assertFalse(policy.isLeechTriggered(CardState.REVIEW, null, 8, 8));
    }

    @Test
    void shouldEvaluateActionAndHandleNullSettingsOrNullActionSafely() {
        DeckSettings tagOnly = new DeckSettings(
                1L, 0.90, 36500, 20, 200, "1m,10m", "10m", true, 4, LeechAction.TAG_ONLY);
        LeechPolicy.LeechEvaluation tagEval = policy.evaluate(CardState.REVIEW, ReviewRating.AGAIN, 4, tagOnly);
        assertTrue(tagEval.triggered());
        assertFalse(tagEval.shouldSuspend());

        DeckSettings suspend = new DeckSettings(
                1L, 0.90, 36500, 20, 200, "1m,10m", "10m", true, 4, LeechAction.SUSPEND);
        LeechPolicy.LeechEvaluation suspendEval = policy.evaluate(CardState.REVIEW, ReviewRating.AGAIN, 4, suspend);
        assertTrue(suspendEval.triggered());
        assertTrue(suspendEval.shouldSuspend());

        // Bảo vệ null cho settings và settings.leechAction()
        LeechPolicy.LeechEvaluation nullSettingsEval = policy.evaluate(CardState.REVIEW, ReviewRating.AGAIN, 8, null);
        assertFalse(nullSettingsEval.triggered());
        assertFalse(nullSettingsEval.shouldSuspend());

        DeckSettings nullAction = new DeckSettings(
                1L, 0.90, 36500, 20, 200, "1m,10m", "10m", true, 4, null);
        LeechPolicy.LeechEvaluation nullActionEval = policy.evaluate(CardState.REVIEW, ReviewRating.AGAIN, 4, nullAction);
        assertTrue(nullActionEval.triggered());
        assertFalse(nullActionEval.shouldSuspend());
    }

    @Test
    void shouldValidateLeechSettingsBoundsAndNullActionInDeckSettingsValidator() {
        assertDoesNotThrow(() -> validator.validate(new DeckSettings(
                1L, 0.90, 36500, 20, 200, "1m,10m", "10m", true, 0, LeechAction.TAG_ONLY)));
        assertDoesNotThrow(() -> validator.validate(new DeckSettings(
                1L, 0.90, 36500, 20, 200, "1m,10m", "10m", true, 99, LeechAction.SUSPEND)));

        assertThrows(DomainValidationException.class, () -> validator.validate(new DeckSettings(
                1L, 0.90, 36500, 20, 200, "1m,10m", "10m", true, -1, LeechAction.TAG_ONLY)));
        assertThrows(DomainValidationException.class, () -> validator.validate(new DeckSettings(
                1L, 0.90, 36500, 20, 200, "1m,10m", "10m", true, 100, LeechAction.TAG_ONLY)));
        assertThrows(DomainValidationException.class, () -> validator.validate(new DeckSettings(
                1L, 0.90, 36500, 20, 200, "1m,10m", "10m", true, 8, null)));
    }
}
