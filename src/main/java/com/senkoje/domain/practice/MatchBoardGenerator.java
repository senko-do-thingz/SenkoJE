package com.senkoje.domain.practice;

import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.TargetLanguage;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Random;
import java.util.Set;

/**
 * Bộ sinh bảng chơi nối cặp thuần miền cho chế độ Match Mode.
 * Hỗ trợ mặc định 6 cặp (12 ô) và tự động thu gọn về 2-5 cặp cho các bộ thẻ nhỏ,
 * hỗ trợ ghép Từ <-> Nghĩa hoặc Từ <-> Cách đọc (JA), cảnh báo khi bộ thẻ có >= 50% là GRAMMAR
 * và bảo đảm thứ tự các ô luôn được xáo trộn tất định theo hạt giống {@link Random}.
 */
public class MatchBoardGenerator {

    /**
     * Số cặp mặc định cho mỗi ván Match (6 cặp = 12 ô).
     */
    public static final int DEFAULT_PAIR_COUNT = 6;

    /**
     * Số cặp tối thiểu cần có để tạo thành một ván Match hợp lệ.
     */
    public static final int MIN_PAIR_COUNT = 2;

    private static final int MAX_SHUFFLE_ATTEMPTS = 12;

    /**
     * Sinh bảng chơi nối cặp với cấu hình mặc định 6 cặp (12 ô) và nguồn ngẫu nhiên mặc định.
     *
     * @param deckCards danh sách thẻ của bộ thẻ
     * @param pairMode kiểu ghép cặp mong muốn (Từ <-> Nghĩa hoặc Từ <-> Cách đọc)
     * @return bảng chơi bất biến {@link MatchBoard}
     */
    public MatchBoard generate(List<PracticeCard> deckCards, MatchPairMode pairMode) {
        return generate(deckCards, pairMode, DEFAULT_PAIR_COUNT, new Random());
    }

    /**
     * Sinh bảng chơi nối cặp với số lượng cặp tối đa và bộ sinh số ngẫu nhiên chỉ định.
     *
     * @param deckCards danh sách thẻ của bộ thẻ (thẻ suspended tự động bị bỏ qua)
     * @param pairMode kiểu ghép cặp mong muốn
     * @param maxPairs số cặp tối đa mong muốn (tối thiểu 2)
     * @param random bộ sinh số ngẫu nhiên dùng chọn thẻ và xáo trộn ô (nếu null sẽ tạo mới)
     * @return bảng chơi bất biến {@link MatchBoard}
     */
    public MatchBoard generate(
            List<PracticeCard> deckCards,
            MatchPairMode pairMode,
            int maxPairs,
            Random random
    ) {
        Objects.requireNonNull(deckCards, "deckCards must not be null");
        Objects.requireNonNull(pairMode, "pairMode must not be null");
        if (maxPairs < MIN_PAIR_COUNT) {
            throw new IllegalArgumentException("maxPairs must be at least " + MIN_PAIR_COUNT);
        }
        Random effectiveRandom = random == null ? new Random() : random;

        List<PracticeCard> activeCards = new ArrayList<>();
        int grammarCount = 0;
        boolean hasJapaneseCard = false;
        for (PracticeCard card : deckCards) {
            if (card == null || card.suspended()) {
                continue;
            }
            activeCards.add(card);
            if (card.cardType() == CardType.GRAMMAR) {
                grammarCount++;
            }
            if (card.targetLanguage() == TargetLanguage.JA) {
                hasJapaneseCard = true;
            }
        }

        // Cảnh báo theo Hợp đồng 6 khi >= 50% số thẻ hoạt động trong bộ thẻ thuộc loại GRAMMAR
        boolean predominantlyLongGrammar = !activeCards.isEmpty() && (grammarCount * 2 >= activeCards.size());

        // Chế độ Từ <-> Cách đọc chỉ áp dụng cho bộ thẻ tiếng Nhật; bộ thẻ EN tự hạ về Từ <-> Nghĩa
        MatchPairMode effectiveMode = (pairMode == MatchPairMode.TERM_TO_READING && !hasJapaneseCard)
                ? MatchPairMode.TERM_TO_MEANING
                : pairMode;

        List<PracticeCard> candidates = new ArrayList<>(activeCards);
        Collections.shuffle(candidates, effectiveRandom);

        List<MatchTile> canonicalTiles = new ArrayList<>(maxPairs * 2);
        Set<String> seenPrompts = new HashSet<>();
        Set<String> seenAnswers = new HashSet<>();
        int selectedPairs = 0;

        for (PracticeCard card : candidates) {
            if (selectedPairs >= maxPairs) {
                break;
            }
            String promptText = card.term();
            String answerText = extractAnswerText(card, effectiveMode);
            if (promptText.isEmpty() || answerText.isEmpty()) {
                continue;
            }

            String promptKey = normalizeKey(promptText, effectiveMode);
            String answerKey = normalizeKey(answerText, effectiveMode);
            // Loại bỏ cặp trùng văn bản gợi ý hoặc trùng văn bản đáp án để bảng không gây nhập nhằng khi nối
            if (seenPrompts.contains(promptKey) || seenAnswers.contains(answerKey)) {
                continue;
            }

            seenPrompts.add(promptKey);
            seenAnswers.add(answerKey);
            canonicalTiles.add(new MatchTile(
                    card.cardId() + ":P",
                    card.cardId(),
                    MatchTile.TileSide.PROMPT,
                    promptText,
                    card.cardType()
            ));
            canonicalTiles.add(new MatchTile(
                    card.cardId() + ":A",
                    card.cardId(),
                    MatchTile.TileSide.ANSWER,
                    answerText,
                    card.cardType()
            ));
            selectedPairs++;
        }

        if (selectedPairs < MIN_PAIR_COUNT) {
            return new MatchBoard(effectiveMode, 0, List.of(), predominantlyLongGrammar);
        }

        List<MatchTile> shuffledTiles = shuffleGuaranteeingDifferentOrder(canonicalTiles, effectiveRandom);
        return new MatchBoard(effectiveMode, selectedPairs, shuffledTiles, predominantlyLongGrammar);
    }

    private static String extractAnswerText(PracticeCard card, MatchPairMode mode) {
        if (mode == MatchPairMode.TERM_TO_READING) {
            if (card.targetLanguage() != TargetLanguage.JA || !card.hasReading()) {
                return "";
            }
            return card.reading();
        }
        return card.meaning();
    }

    private static String normalizeKey(String text, MatchPairMode mode) {
        String nfc = Normalizer.normalize(text.trim(), Normalizer.Form.NFC);
        if (mode == MatchPairMode.TERM_TO_READING) {
            return AnswerMatcher.katakanaToHiragana(nfc);
        }
        return nfc.toLowerCase(Locale.ROOT);
    }

    private static List<MatchTile> shuffleGuaranteeingDifferentOrder(List<MatchTile> canonical, Random random) {
        List<MatchTile> shuffled = new ArrayList<>(canonical);
        for (int attempt = 0; attempt < MAX_SHUFFLE_ATTEMPTS; attempt++) {
            Collections.shuffle(shuffled, random);
            if (!isTrivialPairedOrder(shuffled, canonical)) {
                return shuffled;
            }
        }
        // Trường hợp cực hiếm sau mọi lượt xáo trộn vẫn trùng thứ tự cặp gốc: xoay vòng bảo đảm khác biệt
        Collections.rotate(shuffled, 1);
        return shuffled;
    }

    private static boolean isTrivialPairedOrder(List<MatchTile> candidate, List<MatchTile> canonical) {
        if (candidate.equals(canonical)) {
            return true;
        }
        // Kiểm tra trường hợp mọi cặp (2*i, 2*i+1) vẫn nằm sát nhau theo đúng từng cặp thẻ
        for (int i = 0; i < candidate.size(); i += 2) {
            if (candidate.get(i).cardId() != candidate.get(i + 1).cardId()) {
                return false;
            }
        }
        return true;
    }
}
