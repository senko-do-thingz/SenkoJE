package com.senkoje.domain.practice;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.DefinitionLanguage;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.ReviewRating;
import com.senkoje.domain.model.TargetLanguage;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * Kiểm thử đơn vị cho {@link LearnRoundEngine} xác minh chia vòng mặc định 7 thẻ,
 * chuyển trạng thái Giai đoạn 0 -> 1 -> 2, đẩy lại câu sai vào vòng, định tuyến GRAMMAR
 * sang SELF_CHECK, chiều đọc TERM_TO_READING / AUDIO_TO_TERM / Cloze và quy tắc bàn giao FSRS-6 Hợp đồng 2.
 */
class LearnRoundEngineTest {

    @Test
    void shouldSplitCardsIntoDefaultRoundsOf7AndAdvanceRounds() {
        List<PracticeCard> deck = createEnglishDeck(10);
        LearnRoundEngine engine = new LearnRoundEngine(
                deck,
                deck,
                Map.of(),
                LearnRoundConfig.defaults(),
                new AnswerMatcher(),
                new DistractorSelector(),
                new ClozePromptBuilder(),
                null,
                new Random(42L)
        );

        assertEquals(2, engine.getTotalRounds());
        assertEquals(0, engine.getCurrentRoundIndex());
        assertEquals(7, engine.getRoundCardCount());
        assertEquals(7, engine.getUnseenCountInRound());
        assertTrue(engine.hasNextRound());

        // Hoàn thành toàn bộ vòng 1 (7 thẻ x 2 giai đoạn = 14 lượt trả lời đúng liên tiếp)
        int steps = 0;
        while (!engine.isRoundComplete()) {
            LearnPrompt prompt = engine.currentPrompt().orElseThrow();
            if (prompt.stepType() == LearnStepType.MULTIPLE_CHOICE) {
                LearnAnswerFeedback fb = engine.submitChoice(prompt.expectedAnswer());
                assertTrue(fb.correct());
                assertEquals(1, fb.newStage());
            } else {
                LearnAnswerFeedback fb = engine.submitWrittenAnswer(prompt.expectedAnswer());
                assertTrue(fb.correct());
                assertEquals(2, fb.newStage());
            }
            steps++;
        }
        assertEquals(14, steps);
        assertEquals(7, engine.getMasteredCountInRound());

        LearnRoundSummary round1Summary = engine.buildRoundSummary();
        assertEquals(7, round1Summary.masteredInRound());
        assertEquals(100.0, round1Summary.accuracyPercent(), 0.001);
        assertEquals(7, round1Summary.fsrsHandoffRatings().size());
        round1Summary.fsrsHandoffRatings().values()
                .forEach(rating -> assertEquals(ReviewRating.GOOD, rating));

        // Chuyển sang vòng 2 gồm 3 thẻ còn lại
        assertTrue(engine.advanceToNextRound());
        assertEquals(1, engine.getCurrentRoundIndex());
        assertEquals(3, engine.getRoundCardCount());
        assertFalse(engine.hasNextRound());
    }

    @Test
    void shouldEnforceContract2RatingsForRetryHintNearMatchOverrideAndMcqOnly() {
        List<PracticeCard> deck = List.of(
                enVocab(1L, "apple", "library"),
                enVocab(2L, "river", "mountain"),
                enVocab(3L, "garden", "sunlight"),
                enVocab(4L, "bridge", "notebook"),
                enVocab(5L, "window", "umbrella")
        );

        LearnRoundEngine engine = new LearnRoundEngine(
                deck,
                deck,
                Map.of(),
                new LearnRoundConfig(5, PromptDirection.TERM_TO_MEANING, false, AnswerMatchOptions.defaults()),
                new AnswerMatcher(),
                new DistractorSelector(),
                new ClozePromptBuilder(),
                null,
                new Random(99L)
        );

        // Thẻ 1: sai MCQ lần đầu -> đẩy lại -> đúng MCQ -> đúng Written sạch => HARD
        LearnPrompt p1 = engine.currentPrompt().orElseThrow();
        assertEquals(1L, p1.card().cardId());
        assertEquals(LearnStepType.MULTIPLE_CHOICE, p1.stepType());
        LearnAnswerFeedback miss1 = engine.submitChoice("wrong option");
        assertFalse(miss1.correct());
        assertTrue(miss1.requeued());
        assertEquals(0, miss1.newStage());

        // Thẻ 2: đúng MCQ lần đầu -> ở Giai đoạn 2 sẽ dùng Hint => HARD
        assertTrue(engine.submitChoice(engine.currentPrompt().orElseThrow().expectedAnswer()).correct());
        // Thẻ 3: đúng MCQ lần đầu -> ở Giai đoạn 2 sẽ gõ gần đúng (NEAR_MATCH) => HARD
        assertTrue(engine.submitChoice(engine.currentPrompt().orElseThrow().expectedAnswer()).correct());
        // Thẻ 4: đúng MCQ lần đầu -> ở Giai đoạn 2 sẽ sai lần đầu rồi đúng => AGAIN
        assertTrue(engine.submitChoice(engine.currentPrompt().orElseThrow().expectedAnswer()).correct());
        // Thẻ 5: đúng MCQ lần đầu -> ở Giai đoạn 2 sẽ sai lần đầu rồi bấm Override => HARD
        assertTrue(engine.submitChoice(engine.currentPrompt().orElseThrow().expectedAnswer()).correct());

        // Kiểm tra giữa chừng: chưa thẻ nào xong Giai đoạn 2 -> fsrsHandoffRatings phải hoàn toàn rỗng (không xếp hạng thẻ mới qua MCQ)
        LearnRoundSummary midSummary = engine.buildRoundSummary();
        assertTrue(midSummary.fsrsHandoffRatings().isEmpty());

        // Tiếp tục chạy vòng cho tới khi hoàn thành với kịch bản riêng cho từng thẻ
        boolean card4FailedOnce = false;
        while (!engine.isRoundComplete()) {
            LearnPrompt prompt = engine.currentPrompt().orElseThrow();
            long cardId = prompt.card().cardId();
            if (prompt.stepType() == LearnStepType.MULTIPLE_CHOICE) {
                assertTrue(engine.submitChoice(prompt.expectedAnswer()).correct());
            } else if (cardId == 1L) {
                assertTrue(engine.submitWrittenAnswer("library").correct());
            } else if (cardId == 2L) {
                engine.markHintUsed();
                assertTrue(engine.submitWrittenAnswer("mountain").correct());
            } else if (cardId == 3L) {
                // Sai 1 ký tự với từ >= 5 ký tự ("sunliht" vs "sunlight") -> NEAR_MATCH -> HARD
                LearnAnswerFeedback nearFb = engine.submitWrittenAnswer("sunliht");
                assertTrue(nearFb.correct());
                assertTrue(nearFb.matchResult().isNearMatch());
            } else if (cardId == 4L) {
                if (!card4FailedOnce) {
                    card4FailedOnce = true;
                    LearnAnswerFeedback failFb = engine.submitWrittenAnswer("totally wrong");
                    assertFalse(failFb.correct());
                    assertTrue(failFb.requeued());
                } else {
                    assertTrue(engine.submitWrittenAnswer("notebook").correct());
                }
            } else if (cardId == 5L) {
                LearnAnswerFeedback failFb = engine.submitWrittenAnswer("paraguas");
                assertFalse(failFb.correct());
                LearnAnswerFeedback overrideFb = engine.overrideLastIncorrect();
                assertTrue(overrideFb.correct());
                assertEquals(2, overrideFb.newStage());
            }
        }

        LearnRoundSummary finalSummary = engine.buildRoundSummary();
        Map<Long, ReviewRating> ratings = finalSummary.fsrsHandoffRatings();
        assertEquals(ReviewRating.HARD, ratings.get(1L));
        assertEquals(ReviewRating.HARD, ratings.get(2L));
        assertEquals(ReviewRating.HARD, ratings.get(3L));
        assertEquals(ReviewRating.AGAIN, ratings.get(4L));
        assertEquals(ReviewRating.HARD, ratings.get(5L));
    }

    @Test
    void shouldRouteGrammarCardsToSelfCheckAndCapRatingAtHard() {
        PracticeCard g1 = jaGrammar(101L, "N1 は N2 です", "N1 là N2");
        PracticeCard g2 = jaGrammar(102L, "V(thể て) + ください", "Xin hãy làm V");
        List<PracticeCard> deck = List.of(g1, g2);

        LearnRoundEngine engine = new LearnRoundEngine(
                deck,
                deck,
                Map.of(101L, 1, 102L, 1),
                LearnRoundConfig.defaults(),
                new AnswerMatcher(),
                new DistractorSelector(),
                new ClozePromptBuilder(),
                null,
                new Random(5L)
        );

        // Thẻ ngữ pháp 101: tự đánh giá nhớ ngay lần đầu -> bị trần ở mức HARD (không bao giờ GOOD)
        LearnPrompt p1 = engine.currentPrompt().orElseThrow();
        assertEquals(LearnStepType.SELF_CHECK, p1.stepType());
        assertTrue(engine.submitSelfCheck(true).correct());

        // Thẻ ngữ pháp 102: tự đánh giá không nhớ lần đầu -> đẩy lại -> nhớ ở lần hai -> AGAIN
        LearnPrompt p2 = engine.currentPrompt().orElseThrow();
        assertEquals(LearnStepType.SELF_CHECK, p2.stepType());
        assertFalse(engine.submitSelfCheck(false).correct());
        assertTrue(engine.submitSelfCheck(true).correct());

        LearnRoundSummary summary = engine.buildRoundSummary();
        assertEquals(ReviewRating.HARD, summary.fsrsHandoffRatings().get(101L));
        assertEquals(ReviewRating.AGAIN, summary.fsrsHandoffRatings().get(102L));
    }

    @Test
    void shouldSupportJapaneseTermToReadingAudioFirstAndClozeInStage2() {
        PracticeCard jaCard = new PracticeCard(
                201L,
                1L,
                CardType.VOCABULARY,
                TargetLanguage.JA,
                DefinitionLanguage.VI,
                "図書館",
                "としょかん",
                "thư viện",
                "noun",
                ProficiencyLevel.JLPT_N5,
                false,
                false,
                List.of(),
                List.of(new PracticeExample("毎日図書館で勉強します。", "Mỗi ngày tôi học ở thư viện."))
        );
        PracticeCard jaCard2 = new PracticeCard(
                202L,
                1L,
                CardType.VOCABULARY,
                TargetLanguage.JA,
                DefinitionLanguage.VI,
                "学校",
                "がっこう",
                "trường học",
                "noun",
                ProficiencyLevel.JLPT_N5,
                false,
                false,
                List.of(),
                List.of()
        );

        // Kiểm tra TERM_TO_READING chuyển sang READING_INPUT ở Giai đoạn 2 và chấp nhận Katakana
        LearnRoundEngine readingEngine = new LearnRoundEngine(
                List.of(jaCard),
                List.of(jaCard, jaCard2),
                Map.of(201L, 1),
                new LearnRoundConfig(7, PromptDirection.TERM_TO_READING, false, AnswerMatchOptions.defaults()),
                new AnswerMatcher(),
                new DistractorSelector(),
                new ClozePromptBuilder(),
                null,
                new Random(1L)
        );
        LearnPrompt readingPrompt = readingEngine.currentPrompt().orElseThrow();
        assertEquals(LearnStepType.READING_INPUT, readingPrompt.stepType());
        assertTrue(readingEngine.submitWrittenAnswer("トショカン").correct());
        assertEquals(ReviewRating.GOOD, readingEngine.buildRoundSummary().fsrsHandoffRatings().get(201L));

        // Kiểm tra AUDIO_TO_TERM chuyển sang AUDIO_INPUT ở Giai đoạn 2
        LearnRoundEngine audioEngine = new LearnRoundEngine(
                List.of(jaCard),
                List.of(jaCard, jaCard2),
                Map.of(201L, 1),
                new LearnRoundConfig(7, PromptDirection.AUDIO_TO_TERM, false, AnswerMatchOptions.defaults()),
                new AnswerMatcher(),
                new DistractorSelector(),
                new ClozePromptBuilder(),
                null,
                new Random(1L)
        );
        LearnPrompt audioPrompt = audioEngine.currentPrompt().orElseThrow();
        assertEquals(LearnStepType.AUDIO_INPUT, audioPrompt.stepType());
        assertTrue(audioEngine.submitWrittenAnswer("図書館").correct());

        // Kiểm tra Cloze trong Giai đoạn 2
        LearnRoundEngine clozeEngine = new LearnRoundEngine(
                List.of(jaCard),
                List.of(jaCard, jaCard2),
                Map.of(201L, 1),
                new LearnRoundConfig(7, PromptDirection.TERM_TO_MEANING, true, AnswerMatchOptions.defaults()),
                new AnswerMatcher(),
                new DistractorSelector(),
                new ClozePromptBuilder(),
                null,
                new Random(1L)
        );
        LearnPrompt clozePrompt = clozeEngine.currentPrompt().orElseThrow();
        assertTrue(clozePrompt.isCloze());
        assertNotNull(clozePrompt.clozePrompt());
        assertEquals("毎日[____]で勉強します。", clozePrompt.promptText());
        assertTrue(clozeEngine.submitWrittenAnswer("図書館").correct());
    }

    @Test
    void shouldSkipSuspendedCardsFallbackEnReadingDirectionAndRequeueOnSkip() {
        PracticeCard active1 = enVocab(301L, "morning", "buổi sáng");
        PracticeCard active2 = enVocab(302L, "evening", "buổi tối");
        PracticeCard suspended = new PracticeCard(
                303L,
                1L,
                CardType.VOCABULARY,
                TargetLanguage.EN,
                DefinitionLanguage.VI,
                "night",
                "",
                "ban đêm",
                "noun",
                ProficiencyLevel.CEFR_A1,
                false,
                true,
                List.of(),
                List.of()
        );

        LearnRoundEngine engine = new LearnRoundEngine(
                List.of(active1, suspended, active2),
                List.of(active1, suspended, active2),
                Map.of(301L, 1, 302L, 1),
                new LearnRoundConfig(7, PromptDirection.TERM_TO_READING, false, AnswerMatchOptions.defaults()),
                new AnswerMatcher(),
                new DistractorSelector(),
                new ClozePromptBuilder(),
                null,
                new Random(7L)
        );

        // Thẻ suspended không được đưa vào vòng học
        assertEquals(2, engine.getRoundCardCount());

        // Thẻ tiếng Anh với cấu hình TERM_TO_READING phải tự động hạ về WRITTEN (TERM_TO_MEANING)
        LearnPrompt first = engine.currentPrompt().orElseThrow();
        assertEquals(LearnStepType.WRITTEN, first.stepType());
        assertEquals(PromptDirection.TERM_TO_MEANING, first.effectiveDirection());

        // Bấm bỏ qua sẽ đẩy thẻ lại cuối hàng đợi và khiến kết quả bàn giao FSRS-6 là AGAIN
        LearnAnswerFeedback skipFb = engine.skipCurrent();
        assertFalse(skipFb.correct());
        assertTrue(skipFb.requeued());

        while (!engine.isRoundComplete()) {
            LearnPrompt prompt = engine.currentPrompt().orElseThrow();
            assertTrue(engine.submitWrittenAnswer(prompt.expectedAnswer()).correct());
        }

        LearnRoundSummary summary = engine.buildRoundSummary();
        assertEquals(ReviewRating.AGAIN, summary.fsrsHandoffRatings().get(301L));
        assertEquals(ReviewRating.GOOD, summary.fsrsHandoffRatings().get(302L));
    }

    private static List<PracticeCard> createEnglishDeck(int count) {
        List<PracticeCard> cards = new ArrayList<>(count);
        for (int i = 1; i <= count; i++) {
            cards.add(enVocab(i, "word" + i, "meaning" + i));
        }
        return cards;
    }

    private static PracticeCard enVocab(long id, String term, String meaning) {
        return new PracticeCard(
                id,
                1L,
                CardType.VOCABULARY,
                TargetLanguage.EN,
                DefinitionLanguage.EN,
                term,
                "",
                meaning,
                "noun",
                ProficiencyLevel.CEFR_A1,
                false,
                false,
                List.of(),
                List.of()
        );
    }

    private static PracticeCard jaGrammar(long id, String term, String meaning) {
        return new PracticeCard(
                id,
                2L,
                CardType.GRAMMAR,
                TargetLanguage.JA,
                DefinitionLanguage.VI,
                term,
                "",
                meaning,
                "grammar",
                ProficiencyLevel.JLPT_N5,
                false,
                false,
                List.of(),
                List.of()
        );
    }
}
