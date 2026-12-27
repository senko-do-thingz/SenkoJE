package com.senkoje.domain.practice;

import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.TargetLanguage;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Bộ chọn đáp án nhiễu thông minh theo Hợp đồng 6:
 * ưu tiên thẻ cùng bộ có trùng loại thẻ, trùng chữ Hán (đối với tiếng Nhật),
 * cùng từ loại và cùng trình độ; cấm tuyệt đối dùng nguồn từ điển dự phòng cho thẻ GRAMMAR
 * và luôn áp trần số lần gọi nguồn dự phòng cho thẻ VOCABULARY để không bao giờ lặp vô hạn.
 */
public class DistractorSelector {

    /**
     * Số đáp án nhiễu mặc định cho câu hỏi trắc nghiệm 4 lựa chọn.
     */
    public static final int DEFAULT_MAX_DISTRACTORS = 3;

    /**
     * Giới hạn cứng số lần gọi nguồn cung cấp đáp án dự phòng để tránh vòng lặp vô hạn.
     */
    public static final int MAX_FALLBACK_ATTEMPTS = 24;

    private static final int WEIGHT_CARD_TYPE = 1000;
    private static final int WEIGHT_SHARED_KANJI = 100;
    private static final int WEIGHT_PART_OF_SPEECH = 20;
    private static final int WEIGHT_LEVEL = 10;

    /**
     * Chọn tối đa 3 đáp án nhiễu từ danh sách thẻ cùng bộ mà không dùng nguồn dự phòng.
     *
     * @param target thẻ mục tiêu cần tạo câu hỏi
     * @param deckPool danh sách thẻ ứng viên trong cùng bộ thẻ
     * @param direction chiều hỏi hiện tại
     * @return danh sách tối đa 3 đáp án nhiễu khác biệt nhau
     */
    public List<String> selectDistractors(
            PracticeCard target,
            List<PracticeCard> deckPool,
            PromptDirection direction
    ) {
        return selectDistractors(target, deckPool, direction, DEFAULT_MAX_DISTRACTORS, null, null);
    }

    /**
     * Chọn tối đa {@code maxDistractors} đáp án nhiễu từ bộ thẻ và (chỉ khi là VOCABULARY)
     * bổ sung từ nguồn dự phòng có giới hạn số lần thử.
     *
     * @param target thẻ mục tiêu cần tạo câu hỏi
     * @param deckPool danh sách thẻ ứng viên trong cùng bộ thẻ
     * @param direction chiều hỏi hiện tại
     * @param maxDistractors số lượng đáp án nhiễu tối đa mong muốn (phải >= 0)
     * @param fallbackDistractorSupplier nguồn sinh đáp án dự phòng (chỉ được gọi cho VOCABULARY)
     * @param random bộ sinh số ngẫu nhiên dùng xáo trộn các ứng viên đồng điểm (có thể null)
     * @return danh sách bất biến các đáp án nhiễu không trùng lặp
     */
    public List<String> selectDistractors(
            PracticeCard target,
            List<PracticeCard> deckPool,
            PromptDirection direction,
            int maxDistractors,
            Supplier<Optional<String>> fallbackDistractorSupplier,
            Random random
    ) {
        Objects.requireNonNull(target, "target must not be null");
        Objects.requireNonNull(direction, "direction must not be null");
        if (maxDistractors < 0) {
            throw new IllegalArgumentException("maxDistractors must not be negative");
        }
        if (maxDistractors == 0) {
            return List.of();
        }

        PromptDirection effectiveDirection = resolveEffectiveDirection(target, direction);
        Set<String> seenNormalized = buildTargetExcludedNormalizedSet(target, effectiveDirection);

        List<ScoredCandidate> scoredCandidates = new ArrayList<>();
        if (deckPool != null) {
            List<PracticeCard> poolCopy = new ArrayList<>(deckPool);
            if (random != null) {
                Collections.shuffle(poolCopy, random);
            }
            for (PracticeCard candidate : poolCopy) {
                if (candidate == null
                        || candidate.suspended()
                        || candidate.cardId() == target.cardId()
                        || candidate.targetLanguage() != target.targetLanguage()) {
                    continue;
                }
                String displayText = extractChoiceText(candidate, effectiveDirection);
                if (displayText.isEmpty()) {
                    continue;
                }
                int score = scoreCandidate(target, candidate);
                scoredCandidates.add(new ScoredCandidate(displayText, score));
            }
        }

        // Sắp xếp ổn định theo điểm ưu tiên giảm dần (giữ nguyên thứ tự đã xáo trộn khi đồng điểm)
        scoredCandidates.sort(Comparator.comparingInt(ScoredCandidate::score).reversed());

        List<String> distractors = new ArrayList<>(maxDistractors);
        for (ScoredCandidate candidate : scoredCandidates) {
            if (distractors.size() >= maxDistractors) {
                break;
            }
            String normalized = normalizeChoiceKey(candidate.text(), target.targetLanguage(), effectiveDirection);
            if (!normalized.isEmpty() && seenNormalized.add(normalized)) {
                distractors.add(candidate.text());
            }
        }

        // Bảo vệ Hợp đồng 6: tuyệt đối KHÔNG gọi nguồn từ điển dự phòng cho thẻ GRAMMAR (và chỉ gọi cho VOCABULARY)
        if (distractors.size() < maxDistractors
                && target.cardType() == CardType.VOCABULARY
                && fallbackDistractorSupplier != null) {
            for (int attempt = 0; attempt < MAX_FALLBACK_ATTEMPTS && distractors.size() < maxDistractors; attempt++) {
                Optional<String> supplied = fallbackDistractorSupplier.get();
                if (supplied == null || supplied.isEmpty()) {
                    continue;
                }
                String rawValue = supplied.get();
                if (rawValue == null) {
                    continue;
                }
                String trimmed = rawValue.trim();
                if (trimmed.isEmpty()) {
                    continue;
                }
                String normalized = normalizeChoiceKey(trimmed, target.targetLanguage(), effectiveDirection);
                if (!normalized.isEmpty() && seenNormalized.add(normalized)) {
                    distractors.add(trimmed);
                }
            }
        }

        return List.copyOf(distractors);
    }

    /**
     * Xây dựng danh sách lựa chọn trắc nghiệm đầy đủ (gồm 1 đáp án đúng và tối đa 3 đáp án nhiễu)
     * đã được xáo trộn sẵn.
     *
     * @param target thẻ mục tiêu
     * @param deckPool danh sách thẻ ứng viên trong bộ thẻ
     * @param direction chiều hỏi hiện tại
     * @param fallbackDistractorSupplier nguồn dự phòng cho thẻ VOCABULARY (có thể null)
     * @param random bộ sinh số ngẫu nhiên dùng xáo trộn thứ tự lựa chọn (có thể null)
     * @return danh sách bất biến các phương án trả lời
     */
    public List<String> buildShuffledOptions(
            PracticeCard target,
            List<PracticeCard> deckPool,
            PromptDirection direction,
            Supplier<Optional<String>> fallbackDistractorSupplier,
            Random random
    ) {
        Objects.requireNonNull(target, "target must not be null");
        Objects.requireNonNull(direction, "direction must not be null");

        PromptDirection effectiveDirection = resolveEffectiveDirection(target, direction);
        String correctAnswer = extractCorrectAnswerText(target, effectiveDirection);
        if (correctAnswer.isEmpty()) {
            return List.of();
        }

        List<String> distractors = selectDistractors(
                target,
                deckPool,
                effectiveDirection,
                DEFAULT_MAX_DISTRACTORS,
                fallbackDistractorSupplier,
                random
        );

        List<String> options = new ArrayList<>(1 + distractors.size());
        options.add(correctAnswer);
        options.addAll(distractors);
        if (random != null) {
            Collections.shuffle(options, random);
        }
        return List.copyOf(options);
    }

    /**
     * Trích xuất chuỗi đáp án đúng chuẩn hóa để hiển thị cho thẻ theo chiều hỏi tương ứng.
     *
     * @param card thẻ học tập
     * @param direction chiều hỏi
     * @return chuỗi đáp án hiển thị (rỗng nếu thẻ thiếu dữ liệu tương ứng)
     */
    public static String extractCorrectAnswerText(PracticeCard card, PromptDirection direction) {
        Objects.requireNonNull(card, "card must not be null");
        Objects.requireNonNull(direction, "direction must not be null");
        PromptDirection effective = resolveEffectiveDirection(card, direction);
        return switch (effective) {
            case TERM_TO_MEANING -> card.meaning();
            case MEANING_TO_TERM, AUDIO_TO_TERM -> card.term();
            case TERM_TO_READING -> card.hasReading() ? card.reading() : card.term();
            case DICTIONARY_TO_FORM, AUDIO_TO_SENTENCE, AUDIO_TO_MEANING ->
                    throw new IllegalArgumentException("Unsupported prompt direction for DistractorSelector: " + effective);
        };
    }

    /**
     * Kiểm tra một ký tự có thuộc khối chữ Hán chuẩn CJK Unified Ideographs
     * (0x4E00..0x9FFF hoặc Extension A 0x3400..0x4DBF) hay không.
     *
     * @param ch ký tự cần kiểm tra
     * @return true nếu là chữ Hán (Kanji)
     */
    public static boolean isKanji(char ch) {
        return (ch >= 0x4E00 && ch <= 0x9FFF)
                || (ch >= 0x3400 && ch <= 0x4DBF);
    }

    /**
     * Đếm số chữ Hán (Kanji) phân biệt xuất hiện đồng thời trong cả hai chuỗi.
     *
     * @param first chuỗi thứ nhất
     * @param second chuỗi thứ hai
     * @return số lượng chữ Hán trùng nhau
     */
    public static int countSharedKanji(String first, String second) {
        if (first == null || first.isEmpty() || second == null || second.isEmpty()) {
            return 0;
        }
        Set<Character> firstKanji = extractKanjiSet(first);
        if (firstKanji.isEmpty()) {
            return 0;
        }
        Set<Character> matched = new HashSet<>();
        for (int i = 0; i < second.length(); i++) {
            char ch = second.charAt(i);
            if (firstKanji.contains(ch)) {
                matched.add(ch);
            }
        }
        return matched.size();
    }

    private static int scoreCandidate(PracticeCard target, PracticeCard candidate) {
        int score = 0;

        // Tiêu chí (a): cùng loại thẻ (VOCABULARY / PHRASE / GRAMMAR)
        if (candidate.cardType() == target.cardType()) {
            score += WEIGHT_CARD_TYPE;
        }

        // Tiêu chí (b): trùng chữ Hán trong trường term đối với thẻ tiếng Nhật
        if (target.targetLanguage() == TargetLanguage.JA) {
            score += countSharedKanji(target.term(), candidate.term()) * WEIGHT_SHARED_KANJI;
        }

        // Tiêu chí (c): cùng từ loại (partOfSpeech)
        if (!target.partOfSpeech().isEmpty()
                && target.partOfSpeech().equalsIgnoreCase(candidate.partOfSpeech())) {
            score += WEIGHT_PART_OF_SPEECH;
        }

        // Tiêu chí (d): cùng trình độ (JLPT / CEFR)
        if (target.level() != null && target.level().equals(candidate.level())) {
            score += WEIGHT_LEVEL;
        }

        return score;
    }

    private static Set<String> buildTargetExcludedNormalizedSet(
            PracticeCard target,
            PromptDirection effectiveDirection
    ) {
        Set<String> excluded = new HashSet<>();
        String correctAnswer = extractCorrectAnswerText(target, effectiveDirection);
        String normalizedCorrect = normalizeChoiceKey(correctAnswer, target.targetLanguage(), effectiveDirection);
        if (!normalizedCorrect.isEmpty()) {
            excluded.add(normalizedCorrect);
        }

        // Loại trừ luôn các nghĩa phụ của thẻ mục tiêu để tránh hai đáp án đều đúng trong câu trắc nghiệm
        if (effectiveDirection == PromptDirection.TERM_TO_MEANING) {
            for (String extra : target.extraMeanings()) {
                String normalizedExtra = normalizeChoiceKey(extra, target.targetLanguage(), effectiveDirection);
                if (!normalizedExtra.isEmpty()) {
                    excluded.add(normalizedExtra);
                }
            }
        }
        return excluded;
    }

    private static String extractChoiceText(PracticeCard candidate, PromptDirection effectiveDirection) {
        return switch (effectiveDirection) {
            case TERM_TO_MEANING -> candidate.meaning();
            case MEANING_TO_TERM, AUDIO_TO_TERM -> candidate.term();
            case TERM_TO_READING -> {
                if (candidate.hasReading()) {
                    yield candidate.reading();
                }
                // Tránh đưa chữ Hán thô làm phương án nhiễu khi đang kiểm tra cách đọc Kana
                if (!candidate.term().isEmpty() && !containsKanji(candidate.term())) {
                    yield candidate.term();
                }
                yield "";
            }
            case DICTIONARY_TO_FORM, AUDIO_TO_SENTENCE, AUDIO_TO_MEANING ->
                    throw new IllegalArgumentException(
                            "Unsupported prompt direction for DistractorSelector: " + effectiveDirection);
        };
    }

    private static PromptDirection resolveEffectiveDirection(PracticeCard target, PromptDirection direction) {
        if (direction == PromptDirection.TERM_TO_READING && target.targetLanguage() != TargetLanguage.JA) {
            return PromptDirection.TERM_TO_MEANING;
        }
        return direction;
    }

    private static String normalizeChoiceKey(
            String text,
            TargetLanguage targetLanguage,
            PromptDirection effectiveDirection
    ) {
        if (text == null || text.isBlank()) {
            return "";
        }
        String nfc = Normalizer.normalize(text.trim(), Normalizer.Form.NFC);
        String collapsed = collapseSpaces(nfc);
        if (effectiveDirection == PromptDirection.TERM_TO_READING && targetLanguage == TargetLanguage.JA) {
            return AnswerMatcher.katakanaToHiragana(collapsed);
        }
        return collapsed.toLowerCase(Locale.ROOT);
    }

    private static Set<Character> extractKanjiSet(String text) {
        Set<Character> result = new HashSet<>();
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (isKanji(ch)) {
                result.add(ch);
            }
        }
        return result;
    }

    private static boolean containsKanji(String text) {
        for (int i = 0; i < text.length(); i++) {
            if (isKanji(text.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    private static String collapseSpaces(String input) {
        StringBuilder builder = new StringBuilder(input.length());
        boolean inSpace = false;
        for (int i = 0; i < input.length(); i++) {
            char ch = input.charAt(i);
            if (Character.isWhitespace(ch) || ch == '\u3000') {
                if (!inSpace && !builder.isEmpty()) {
                    builder.append(' ');
                    inSpace = true;
                }
            } else {
                builder.append(ch);
                inSpace = false;
            }
        }
        int len = builder.length();
        if (len > 0 && builder.charAt(len - 1) == ' ') {
            builder.deleteCharAt(len - 1);
        }
        return builder.toString();
    }

    private record ScoredCandidate(String text, int score) {
    }
}
