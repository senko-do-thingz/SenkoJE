package com.senkoje.domain.practice;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.DefinitionLanguage;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.TargetLanguage;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * Kiểm thử đơn vị cho {@link MatchBoardGenerator} xác minh kích thước mặc định 6 cặp (12 ô),
 * co giãn 2-5 cặp cho bộ thẻ nhỏ, chế độ Từ <-> Nghĩa và Từ <-> Cách đọc (JA),
 * cảnh báo {@code predominantlyLongGrammar} và tính tất định của thứ tự xáo trộn theo hạt giống Random.
 */
class MatchBoardGeneratorTest {

    private final MatchBoardGenerator generator = new MatchBoardGenerator();

    @Test
    void shouldBuildDefaultSixPairBoardWithDeterministicShuffledOrder() {
        List<PracticeCard> deck = createJapaneseDeck(8, 0);

        MatchBoard boardA = generator.generate(deck, MatchPairMode.TERM_TO_MEANING, 6, new Random(2026L));
        MatchBoard boardB = generator.generate(deck, MatchPairMode.TERM_TO_MEANING, 6, new Random(2026L));

        assertTrue(boardA.playable());
        assertEquals(6, boardA.pairCount());
        assertEquals(12, boardA.tiles().size());
        assertFalse(boardA.predominantlyLongGrammar());

        // Cùng hạt giống Random phải sinh ra chính xác cùng một bảng
        assertEquals(boardA.tiles(), boardB.tiles());

        // Bảo đảm các ô đã được xáo trộn và không nằm liền kề thành từng cặp nguyên vẹn
        boolean hasAdjacentMismatch = false;
        for (int i = 0; i < boardA.tiles().size(); i += 2) {
            if (boardA.tiles().get(i).cardId() != boardA.tiles().get(i + 1).cardId()) {
                hasAdjacentMismatch = true;
                break;
            }
        }
        assertTrue(hasAdjacentMismatch);

        // Xác minh hàm kiểm tra ghép cặp đúng/sai giữa hai ô
        MatchTile firstPrompt = boardA.tiles().stream()
                .filter(tile -> tile.side() == MatchTile.TileSide.PROMPT)
                .findFirst()
                .orElseThrow();
        MatchTile matchingAnswer = boardA.tiles().stream()
                .filter(tile -> tile.cardId() == firstPrompt.cardId() && tile.side() == MatchTile.TileSide.ANSWER)
                .findFirst()
                .orElseThrow();
        MatchTile otherAnswer = boardA.tiles().stream()
                .filter(tile -> tile.cardId() != firstPrompt.cardId() && tile.side() == MatchTile.TileSide.ANSWER)
                .findFirst()
                .orElseThrow();

        assertTrue(boardA.isMatch(firstPrompt, matchingAnswer));
        assertFalse(boardA.isMatch(firstPrompt, firstPrompt));
        assertFalse(boardA.isMatch(firstPrompt, otherAnswer));
    }

    @Test
    void shouldScaleCleanlyForSmallDecksAndReturnUnplayableWhenBelowTwoPairs() {
        for (int size = 2; size <= 5; size++) {
            List<PracticeCard> smallDeck = createJapaneseDeck(size, 0);
            MatchBoard board = generator.generate(smallDeck, MatchPairMode.TERM_TO_MEANING, 6, new Random(size));
            assertTrue(board.playable());
            assertEquals(size, board.pairCount());
            assertEquals(size * 2, board.tiles().size());
        }

        List<PracticeCard> singleCardDeck = createJapaneseDeck(1, 0);
        MatchBoard unplayable = generator.generate(singleCardDeck, MatchPairMode.TERM_TO_MEANING, 6, new Random(1L));
        assertFalse(unplayable.playable());
        assertEquals(0, unplayable.pairCount());
        assertTrue(unplayable.tiles().isEmpty());
    }

    @Test
    void shouldSupportJapaneseTermToReadingAndFallbackToMeaningForEnglish() {
        List<PracticeCard> jaDeck = createJapaneseDeck(4, 0);
        MatchBoard jaReadingBoard = generator.generate(jaDeck, MatchPairMode.TERM_TO_READING, 6, new Random(15L));
        assertTrue(jaReadingBoard.playable());
        assertEquals(MatchPairMode.TERM_TO_READING, jaReadingBoard.pairMode());
        assertEquals(4, jaReadingBoard.pairCount());
        assertTrue(jaReadingBoard.tiles().stream()
                .filter(t -> t.side() == MatchTile.TileSide.ANSWER)
                .allMatch(t -> t.text().startsWith("よみ")));

        // Bộ thẻ tiếng Anh tự động hạ về TERM_TO_MEANING khi nhận yêu cầu TERM_TO_READING
        List<PracticeCard> enDeck = List.of(
                enCard(1L, "apple", "quả táo"),
                enCard(2L, "book", "quyển sách"),
                enCard(3L, "water", "nước")
        );
        MatchBoard enFallbackBoard = generator.generate(enDeck, MatchPairMode.TERM_TO_READING, 6, new Random(15L));
        assertTrue(enFallbackBoard.playable());
        assertEquals(MatchPairMode.TERM_TO_MEANING, enFallbackBoard.pairMode());
    }

    @Test
    void shouldWarnWhenAtLeastHalfOfActiveDeckCardsAreGrammar() {
        // 2/4 thẻ GRAMMAR (= 50%) -> cảnh báo true
        List<PracticeCard> exactHalfGrammar = createJapaneseDeck(4, 2);
        assertTrue(generator.generate(exactHalfGrammar, MatchPairMode.TERM_TO_MEANING, 6, new Random(3L))
                .predominantlyLongGrammar());

        // 3/5 thẻ GRAMMAR (= 60%) -> cảnh báo true
        List<PracticeCard> majorityGrammar = createJapaneseDeck(5, 3);
        assertTrue(generator.generate(majorityGrammar, MatchPairMode.TERM_TO_MEANING, 6, new Random(3L))
                .predominantlyLongGrammar());

        // 2/5 thẻ GRAMMAR (= 40%) -> cảnh báo false
        List<PracticeCard> minorityGrammar = createJapaneseDeck(5, 2);
        assertFalse(generator.generate(minorityGrammar, MatchPairMode.TERM_TO_MEANING, 6, new Random(3L))
                .predominantlyLongGrammar());
    }

    @Test
    void shouldExcludeSuspendedCardsAndDuplicateNormalizedAnswers() {
        PracticeCard active1 = enCard(1L, "apple", "fruit");
        PracticeCard duplicateMeaning = enCard(2L, "pear", "  FRUIT  ");
        PracticeCard active2 = enCard(3L, "water", "liquid");
        PracticeCard suspended = new PracticeCard(
                4L,
                2L,
                CardType.VOCABULARY,
                TargetLanguage.EN,
                DefinitionLanguage.EN,
                "stone",
                "",
                "rock",
                "noun",
                ProficiencyLevel.CEFR_A1,
                false,
                true,
                List.of(),
                List.of()
        );

        MatchBoard board = generator.generate(
                List.of(active1, duplicateMeaning, active2, suspended),
                MatchPairMode.TERM_TO_MEANING,
                6,
                new Random(5L)
        );
        assertTrue(board.playable());
        assertEquals(2, board.pairCount());
        assertTrue(board.tiles().stream().noneMatch(t -> t.cardId() == 4L));
    }

    private static List<PracticeCard> createJapaneseDeck(int totalCards, int grammarCount) {
        List<PracticeCard> cards = new ArrayList<>(totalCards);
        for (int i = 1; i <= totalCards; i++) {
            CardType type = i <= grammarCount ? CardType.GRAMMAR : CardType.VOCABULARY;
            cards.add(new PracticeCard(
                    i,
                    1L,
                    type,
                    TargetLanguage.JA,
                    DefinitionLanguage.VI,
                    "言葉" + i,
                    "よみ" + i,
                    "nghĩa " + i,
                    type == CardType.GRAMMAR ? "grammar" : "noun",
                    ProficiencyLevel.JLPT_N5,
                    false,
                    false,
                    List.of(),
                    List.of()
            ));
        }
        return cards;
    }

    private static PracticeCard enCard(long id, String term, String meaning) {
        return new PracticeCard(
                id,
                2L,
                CardType.VOCABULARY,
                TargetLanguage.EN,
                DefinitionLanguage.VI,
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
}
