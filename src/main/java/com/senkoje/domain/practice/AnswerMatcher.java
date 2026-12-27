package com.senkoje.domain.practice;

import com.senkoje.domain.model.TargetLanguage;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Bộ chấm đáp án thuần miền cho các chế độ luyện tập (Learn, Test), hỗ trợ đa chiều hỏi
 * (TERM_TO_MEANING, MEANING_TO_TERM, TERM_TO_READING, AUDIO_TO_TERM), chuẩn hóa Kana/Romaji,
 * bỏ dấu tiếng Việt, dung sai lỗi gõ nhẹ và tách dấu phân cách an toàn theo Hợp đồng 6.
 */
public class AnswerMatcher {

    public static final String FEEDBACK_EXACT_MATCH = "practice.match.exact";
    public static final String FEEDBACK_NORMALIZED_MATCH = "practice.match.normalized";
    public static final String FEEDBACK_READING_MATCH = "practice.match.reading";
    public static final String FEEDBACK_DIACRITIC_MATCH = "practice.match.diacritic";
    public static final String FEEDBACK_TYPO_NEAR_MATCH = "practice.match.typo";
    public static final String FEEDBACK_EMPTY_INPUT = "practice.match.empty";
    public static final String FEEDBACK_INCORRECT = "practice.match.incorrect";

    /**
     * Ngưỡng độ dài tối thiểu của từ/cụm đã chuẩn hóa để áp dụng dung sai lỗi gõ Levenshtein <= 1.
     */
    public static final int MIN_TYPO_TOLERANCE_LENGTH = 5;

    /**
     * Số từ tối đa trên mỗi phân đoạn dấu phẩy để cho phép tách danh sách đồng nghĩa an toàn.
     */
    public static final int MAX_COMMA_SEGMENT_WORDS = 3;

    private static final int KATAKANA_START = 0x30A1;
    private static final int KATAKANA_END = 0x30F6;
    private static final int HIRAGANA_START = 0x3041;
    private static final int KANA_OFFSET = KATAKANA_START - HIRAGANA_START;

    private static final List<String> PROSE_CONJUNCTION_PREFIXES = List.of(
            "or ",
            "and ",
            "nor ",
            "but ",
            "especially ",
            "such as ",
            "including ",
            "e.g.",
            "etc"
    );

    private final ReadingNormalizer readingNormalizer;

    /**
     * Khởi tạo bộ chấm đáp án với bộ chuẩn hóa cách đọc đồng nhất (không chuyển đổi Romaji).
     */
    public AnswerMatcher() {
        this(ReadingNormalizer.identity());
    }

    /**
     * Khởi tạo bộ chấm đáp án với bộ chuẩn hóa cách đọc được tiêm từ tầng ứng dụng.
     *
     * @param readingNormalizer bộ chuyển đổi Romaji/Kana (nếu null sẽ dùng bản đồng nhất)
     */
    public AnswerMatcher(ReadingNormalizer readingNormalizer) {
        this.readingNormalizer = readingNormalizer == null ? ReadingNormalizer.identity() : readingNormalizer;
    }

    /**
     * Chấm câu trả lời của người học bằng cấu hình mặc định {@link AnswerMatchOptions#defaults()}.
     *
     * @param card thẻ học tập đang được kiểm tra
     * @param direction chiều hỏi hiện tại
     * @param userInput chuỗi người học đã nhập
     * @return kết quả chấm bài chi tiết
     */
    public AnswerMatchResult match(PracticeCard card, PromptDirection direction, String userInput) {
        return match(card, direction, userInput, AnswerMatchOptions.defaults());
    }

    /**
     * Chấm câu trả lời của người học theo chiều hỏi và tập tùy chọn chấm điểm cụ thể.
     *
     * @param card thẻ học tập đang được kiểm tra
     * @param direction chiều hỏi hiện tại
     * @param userInput chuỗi người học đã nhập
     * @param options tùy chọn chấm điểm (nếu null sẽ dùng mặc định)
     * @return kết quả chấm bài chi tiết
     */
    public AnswerMatchResult match(
            PracticeCard card,
            PromptDirection direction,
            String userInput,
            AnswerMatchOptions options
    ) {
        Objects.requireNonNull(card, "card must not be null");
        Objects.requireNonNull(direction, "direction must not be null");
        AnswerMatchOptions effectiveOptions = options == null ? AnswerMatchOptions.defaults() : options;

        List<String> acceptedAnswers = buildAcceptedAnswers(card, direction, effectiveOptions);
        String trimmedInput = trimUnicodeWhitespace(userInput);
        if (trimmedInput.isEmpty()) {
            return new AnswerMatchResult(
                    AnswerMatchResult.MatchKind.INCORRECT,
                    "",
                    null,
                    acceptedAnswers,
                    FEEDBACK_EMPTY_INPUT,
                    -1
            );
        }

        if (acceptedAnswers.isEmpty()) {
            return new AnswerMatchResult(
                    AnswerMatchResult.MatchKind.INCORRECT,
                    toNfc(trimmedInput),
                    null,
                    acceptedAnswers,
                    FEEDBACK_INCORRECT,
                    -1
            );
        }

        return switch (direction) {
            case TERM_TO_MEANING -> matchDefinition(trimmedInput, acceptedAnswers, effectiveOptions);
            case TERM_TO_READING -> matchReading(card, trimmedInput, acceptedAnswers, effectiveOptions);
            case MEANING_TO_TERM, AUDIO_TO_TERM -> matchTerm(card, trimmedInput, acceptedAnswers, effectiveOptions);
            case DICTIONARY_TO_FORM, AUDIO_TO_SENTENCE, AUDIO_TO_MEANING ->
                    throw new IllegalArgumentException("Unsupported prompt direction for AnswerMatcher: " + direction);
        };
    }

    /**
     * Xây dựng danh sách đáp án chuẩn được phép cho thẻ theo chiều hỏi và tùy chọn hiện tại.
     *
     * @param card thẻ học tập nguồn
     * @param direction chiều hỏi
     * @param options tùy chọn chấm bài
     * @return danh sách bất biến các chuỗi đáp án hợp lệ
     */
    public List<String> buildAcceptedAnswers(
            PracticeCard card,
            PromptDirection direction,
            AnswerMatchOptions options
    ) {
        Objects.requireNonNull(card, "card must not be null");
        Objects.requireNonNull(direction, "direction must not be null");
        AnswerMatchOptions effectiveOptions = options == null ? AnswerMatchOptions.defaults() : options;

        Set<String> answers = new LinkedHashSet<>();
        switch (direction) {
            case TERM_TO_MEANING -> {
                for (String rawMeaning : card.allMeanings()) {
                    answers.addAll(splitMeaningCandidates(rawMeaning));
                }
            }
            case TERM_TO_READING -> {
                if (card.hasReading()) {
                    answers.addAll(splitReadingCandidates(card.reading()));
                } else if (!card.term().isEmpty()) {
                    answers.add(card.term());
                }
            }
            case MEANING_TO_TERM, AUDIO_TO_TERM -> {
                if (!card.term().isEmpty()) {
                    answers.add(card.term());
                }
                if (card.targetLanguage() == TargetLanguage.JA
                        && effectiveOptions.acceptReadingForJapaneseTerm()
                        && card.hasReading()) {
                    answers.addAll(splitReadingCandidates(card.reading()));
                }
            }
            case DICTIONARY_TO_FORM, AUDIO_TO_SENTENCE, AUDIO_TO_MEANING ->
                    throw new IllegalArgumentException("Unsupported prompt direction for AnswerMatcher: " + direction);
        }
        return List.copyOf(answers);
    }

    /**
     * Tách chuỗi nghĩa thành các ứng viên hợp lệ theo quy tắc Hợp đồng 6:
     * luôn tách theo dấu chấm phẩy (;) và dấu gạch chéo (/); chỉ tách theo dấu phẩy (,)
     * khi mọi phân đoạn đều ngắn (<= 3 từ) và không phải mệnh đề liệt kê ngữ pháp.
     *
     * @param rawMeaning chuỗi nghĩa gốc cần phân tích
     * @return danh sách ứng viên nghĩa đã làm sạch, giữ nguyên thứ tự ưu tiên
     */
    public static List<String> splitMeaningCandidates(String rawMeaning) {
        String trimmed = trimUnicodeWhitespace(rawMeaning);
        if (trimmed.isEmpty()) {
            return List.of();
        }

        Set<String> candidates = new LinkedHashSet<>();
        candidates.add(trimmed);

        // Luôn tách vô điều kiện theo dấu chấm phẩy và dấu gạch chéo (ASCII lẫn toàn chiều rộng)
        String[] majorParts = trimmed.split("[;/\\uFF1B\\uFF0F]");
        for (String majorPart : majorParts) {
            String cleanedMajor = trimUnicodeWhitespace(majorPart);
            if (cleanedMajor.isEmpty()) {
                continue;
            }
            candidates.add(cleanedMajor);

            // Chỉ tách theo dấu phẩy nếu thỏa mãn quy tắc an toàn cho danh sách từ đồng nghĩa ngắn
            if (cleanedMajor.indexOf(',') >= 0) {
                List<String> commaSegments = splitSafeCommaSegments(cleanedMajor);
                candidates.addAll(commaSegments);
            }
        }
        return List.copyOf(candidates);
    }

    /**
     * Chuyển đổi các ký tự Katakana toàn chiều rộng (0x30A1-0x30F6) sang Hiragana tương ứng
     * bằng phép trừ mã Unicode thuần Java, không phụ thuộc tầng hạ tầng.
     *
     * @param input chuỗi đầu vào cần chuyển đổi
     * @return chuỗi sau khi chuyển Katakana sang Hiragana
     */
    public static String katakanaToHiragana(String input) {
        if (input == null || input.isEmpty()) {
            return "";
        }
        StringBuilder builder = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); i++) {
            char ch = input.charAt(i);
            if (ch >= KATAKANA_START && ch <= KATAKANA_END) {
                builder.append((char) (ch - KANA_OFFSET));
            } else {
                builder.append(ch);
            }
        }
        return builder.toString();
    }

    /**
     * Loại bỏ dấu thanh và dấu phụ tiếng Việt (bao gồm chuyển đ/Đ sang d/D)
     * mà vẫn bảo toàn nguyên vẹn ký tự Kana và dấu đục tiếng Nhật.
     *
     * @param input chuỗi đầu vào cần bỏ dấu
     * @return chuỗi đã loại bỏ dấu tiếng Việt
     */
    public static String foldVietnameseDiacritics(String input) {
        if (input == null || input.isEmpty()) {
            return "";
        }
        String replacedD = input.replace('\u0111', 'd').replace('\u0110', 'D');
        String decomposed = Normalizer.normalize(replacedD, Normalizer.Form.NFD);
        StringBuilder builder = new StringBuilder(decomposed.length());
        for (int i = 0; i < decomposed.length(); i++) {
            char ch = decomposed.charAt(i);
            if (!isLatinCombiningDiacritic(ch)) {
                builder.append(ch);
            }
        }
        return Normalizer.normalize(builder.toString(), Normalizer.Form.NFC);
    }

    /**
     * Tính khoảng cách chỉnh sửa Levenshtein giữa hai chuỗi bất kỳ.
     *
     * @param left chuỗi thứ nhất
     * @param right chuỗi thứ hai
     * @return số phép chèn, xóa hoặc thay thế tối thiểu để biến đổi chuỗi này thành chuỗi kia
     */
    public static int levenshteinDistance(String left, String right) {
        String a = left == null ? "" : left;
        String b = right == null ? "" : right;
        int lenA = a.length();
        int lenB = b.length();
        if (lenA == 0) {
            return lenB;
        }
        if (lenB == 0) {
            return lenA;
        }

        int[] prev = new int[lenB + 1];
        int[] curr = new int[lenB + 1];
        for (int j = 0; j <= lenB; j++) {
            prev[j] = j;
        }
        for (int i = 1; i <= lenA; i++) {
            curr[0] = i;
            char chA = a.charAt(i - 1);
            for (int j = 1; j <= lenB; j++) {
                int cost = chA == b.charAt(j - 1) ? 0 : 1;
                int deletion = prev[j] + 1;
                int insertion = curr[j - 1] + 1;
                int substitution = prev[j - 1] + cost;
                curr[j] = Math.min(Math.min(deletion, insertion), substitution);
            }
            int[] swap = prev;
            prev = curr;
            curr = swap;
        }
        return prev[lenB];
    }

    private AnswerMatchResult matchDefinition(
            String trimmedInput,
            List<String> acceptedAnswers,
            AnswerMatchOptions options
    ) {
        String nfcInput = toNfc(trimmedInput);
        String baseInput = normalizeLatin(nfcInput, options, false);
        String foldedInput = options.ignoreVietnameseDiacritics()
                ? normalizeLatin(nfcInput, options, true)
                : baseInput;

        // Lượt 1: ưu tiên khớp chính xác tuyệt đối theo NFC gốc
        for (String expected : acceptedAnswers) {
            if (nfcInput.equals(toNfc(expected))) {
                return new AnswerMatchResult(
                        AnswerMatchResult.MatchKind.EXACT_MATCH,
                        baseInput,
                        expected,
                        acceptedAnswers,
                        FEEDBACK_EXACT_MATCH,
                        0
                );
            }
        }

        // Lượt 2: khớp sau khi chuẩn hóa hoa thường và dấu câu (vẫn giữ dấu tiếng Việt)
        for (String expected : acceptedAnswers) {
            String baseExpected = normalizeLatin(toNfc(expected), options, false);
            if (!baseInput.isEmpty() && baseInput.equals(baseExpected)) {
                return new AnswerMatchResult(
                        AnswerMatchResult.MatchKind.EXACT_MATCH,
                        baseInput,
                        expected,
                        acceptedAnswers,
                        FEEDBACK_NORMALIZED_MATCH,
                        0
                );
            }
        }

        // Lượt 3: khớp sau khi bỏ dấu tiếng Việt nếu tùy chọn cho phép
        if (options.ignoreVietnameseDiacritics()) {
            for (String expected : acceptedAnswers) {
                String foldedExpected = normalizeLatin(toNfc(expected), options, true);
                if (!foldedInput.isEmpty() && foldedInput.equals(foldedExpected)) {
                    return new AnswerMatchResult(
                            AnswerMatchResult.MatchKind.EXACT_MATCH,
                            foldedInput,
                            expected,
                            acceptedAnswers,
                            FEEDBACK_DIACRITIC_MATCH,
                            0
                    );
                }
            }
        }

        // Lượt 4: kiểm tra lỗi gõ nhẹ (Levenshtein <= 1 cho đáp án chuẩn hóa dài >= 5 ký tự)
        String compareInput = options.ignoreVietnameseDiacritics() ? foldedInput : baseInput;
        return evaluateTypoOrIncorrect(
                compareInput,
                acceptedAnswers,
                options,
                options.ignoreVietnameseDiacritics()
        );
    }

    private AnswerMatchResult matchReading(
            PracticeCard card,
            String trimmedInput,
            List<String> acceptedAnswers,
            AnswerMatchOptions options
    ) {
        String nfcInput = toNfc(trimmedInput);

        // Khớp trực tiếp theo NFC gốc
        for (String expected : acceptedAnswers) {
            if (nfcInput.equals(toNfc(expected))) {
                return new AnswerMatchResult(
                        AnswerMatchResult.MatchKind.EXACT_MATCH,
                        nfcInput,
                        expected,
                        acceptedAnswers,
                        FEEDBACK_EXACT_MATCH,
                        0
                );
            }
        }

        if (card.targetLanguage() == TargetLanguage.JA) {
            String normalizedInput = normalizeJapaneseReading(nfcInput, options);
            for (String expected : acceptedAnswers) {
                String normalizedExpected = normalizeJapaneseReading(toNfc(expected), options);
                if (!normalizedInput.isEmpty() && normalizedInput.equals(normalizedExpected)) {
                    return new AnswerMatchResult(
                            AnswerMatchResult.MatchKind.EXACT_MATCH,
                            normalizedInput,
                            expected,
                            acceptedAnswers,
                            FEEDBACK_NORMALIZED_MATCH,
                            0
                    );
                }
            }
            return new AnswerMatchResult(
                    AnswerMatchResult.MatchKind.INCORRECT,
                    normalizedInput,
                    null,
                    acceptedAnswers,
                    FEEDBACK_INCORRECT,
                    -1
            );
        }

        // Dự phòng an toàn nếu TERM_TO_READING được gọi trên thẻ EN (so khớp phiên âm)
        String baseInput = normalizeLatin(nfcInput, options, false);
        for (String expected : acceptedAnswers) {
            if (!baseInput.isEmpty() && baseInput.equals(normalizeLatin(toNfc(expected), options, false))) {
                return new AnswerMatchResult(
                        AnswerMatchResult.MatchKind.EXACT_MATCH,
                        baseInput,
                        expected,
                        acceptedAnswers,
                        FEEDBACK_NORMALIZED_MATCH,
                        0
                );
            }
        }
        return new AnswerMatchResult(
                AnswerMatchResult.MatchKind.INCORRECT,
                baseInput,
                null,
                acceptedAnswers,
                FEEDBACK_INCORRECT,
                -1
        );
    }

    private AnswerMatchResult matchTerm(
            PracticeCard card,
            String trimmedInput,
            List<String> acceptedAnswers,
            AnswerMatchOptions options
    ) {
        String nfcInput = toNfc(trimmedInput);

        if (card.targetLanguage() == TargetLanguage.JA) {
            return matchJapaneseTerm(card, nfcInput, acceptedAnswers, options);
        }

        // Thẻ tiếng Anh: áp dụng quy tắc chuẩn hóa Latin và dung sai lỗi gõ nhẹ
        String baseInput = normalizeLatin(nfcInput, options, false);
        for (String expected : acceptedAnswers) {
            if (nfcInput.equals(toNfc(expected))) {
                return new AnswerMatchResult(
                        AnswerMatchResult.MatchKind.EXACT_MATCH,
                        baseInput,
                        expected,
                        acceptedAnswers,
                        FEEDBACK_EXACT_MATCH,
                        0
                );
            }
        }
        for (String expected : acceptedAnswers) {
            String baseExpected = normalizeLatin(toNfc(expected), options, false);
            if (!baseInput.isEmpty() && baseInput.equals(baseExpected)) {
                return new AnswerMatchResult(
                        AnswerMatchResult.MatchKind.EXACT_MATCH,
                        baseInput,
                        expected,
                        acceptedAnswers,
                        FEEDBACK_NORMALIZED_MATCH,
                        0
                );
            }
        }
        return evaluateTypoOrIncorrect(baseInput, acceptedAnswers, options, false);
    }

    private AnswerMatchResult matchJapaneseTerm(
            PracticeCard card,
            String nfcInput,
            List<String> acceptedAnswers,
            AnswerMatchOptions options
    ) {
        String canonicalTerm = toNfc(card.term());

        // Lượt 1: khớp chính xác tuyệt đối với mặt chữ term gốc
        if (!canonicalTerm.isEmpty() && nfcInput.equals(canonicalTerm)) {
            return new AnswerMatchResult(
                    AnswerMatchResult.MatchKind.EXACT_MATCH,
                    nfcInput,
                    card.term(),
                    acceptedAnswers,
                    FEEDBACK_EXACT_MATCH,
                    0
            );
        }

        // Lượt 2: khớp chính xác tuyệt đối với cách đọc nếu được cho phép
        List<String> readingCandidates = options.acceptReadingForJapaneseTerm() && card.hasReading()
                ? splitReadingCandidates(card.reading())
                : List.of();
        for (String readingCandidate : readingCandidates) {
            if (nfcInput.equals(toNfc(readingCandidate))) {
                return new AnswerMatchResult(
                        AnswerMatchResult.MatchKind.EXACT_MATCH,
                        nfcInput,
                        readingCandidate,
                        acceptedAnswers,
                        FEEDBACK_READING_MATCH,
                        0
                );
            }
        }

        // Lượt 3: so khớp sau khi áp dụng quy đổi Romaji và tương đương Hiragana/Katakana
        String normalizedInput = normalizeJapaneseReading(nfcInput, options);
        if (!canonicalTerm.isEmpty()) {
            String normalizedTerm = normalizeJapaneseReading(canonicalTerm, options);
            if (!normalizedInput.isEmpty() && normalizedInput.equals(normalizedTerm)) {
                return new AnswerMatchResult(
                        AnswerMatchResult.MatchKind.EXACT_MATCH,
                        normalizedInput,
                        card.term(),
                        acceptedAnswers,
                        FEEDBACK_NORMALIZED_MATCH,
                        0
                );
            }
        }

        for (String readingCandidate : readingCandidates) {
            String normalizedReading = normalizeJapaneseReading(toNfc(readingCandidate), options);
            if (!normalizedInput.isEmpty() && normalizedInput.equals(normalizedReading)) {
                return new AnswerMatchResult(
                        AnswerMatchResult.MatchKind.EXACT_MATCH,
                        normalizedInput,
                        readingCandidate,
                        acceptedAnswers,
                        FEEDBACK_READING_MATCH,
                        0
                );
            }
        }

        return new AnswerMatchResult(
                AnswerMatchResult.MatchKind.INCORRECT,
                normalizedInput,
                null,
                acceptedAnswers,
                FEEDBACK_INCORRECT,
                -1
        );
    }

    private AnswerMatchResult evaluateTypoOrIncorrect(
            String normalizedInput,
            List<String> acceptedAnswers,
            AnswerMatchOptions options,
            boolean foldDiacritics
    ) {
        int bestDistance = Integer.MAX_VALUE;
        String bestNearMatch = null;

        for (String expected : acceptedAnswers) {
            String normalizedExpected = normalizeLatin(toNfc(expected), options, foldDiacritics);
            if (normalizedExpected.isEmpty()) {
                continue;
            }
            int distance = levenshteinDistance(normalizedInput, normalizedExpected);
            if (distance < bestDistance) {
                bestDistance = distance;
            }
            if (options.allowTypoTolerance()
                    && normalizedExpected.length() >= MIN_TYPO_TOLERANCE_LENGTH
                    && distance == 1
                    && bestNearMatch == null) {
                bestNearMatch = expected;
            }
        }

        if (bestNearMatch != null) {
            return new AnswerMatchResult(
                    AnswerMatchResult.MatchKind.NEAR_MATCH,
                    normalizedInput,
                    bestNearMatch,
                    acceptedAnswers,
                    FEEDBACK_TYPO_NEAR_MATCH,
                    1
            );
        }

        int reportedDistance = bestDistance == Integer.MAX_VALUE ? -1 : bestDistance;
        return new AnswerMatchResult(
                AnswerMatchResult.MatchKind.INCORRECT,
                normalizedInput,
                null,
                acceptedAnswers,
                FEEDBACK_INCORRECT,
                reportedDistance
        );
    }

    private String normalizeJapaneseReading(String nfcText, AnswerMatchOptions options) {
        String current = nfcText;
        if (options.allowRomajiInput() && containsAsciiLetter(current)) {
            String converted = readingNormalizer.normalizeToKana(current);
            if (converted != null && !converted.isBlank()) {
                current = toNfc(trimUnicodeWhitespace(converted));
            }
        }
        if (options.allowKanaEquivalence()) {
            current = katakanaToHiragana(current);
        }
        return stripAllUnicodeWhitespace(current);
    }

    private static List<String> splitReadingCandidates(String rawReading) {
        String trimmed = trimUnicodeWhitespace(rawReading);
        if (trimmed.isEmpty()) {
            return List.of();
        }
        Set<String> candidates = new LinkedHashSet<>();
        candidates.add(trimmed);
        String[] parts = trimmed.split("[;/\\uFF1B\\uFF0F\\u3001,]");
        for (String part : parts) {
            String cleaned = trimUnicodeWhitespace(part);
            if (!cleaned.isEmpty()) {
                candidates.add(cleaned);
            }
        }
        return List.copyOf(candidates);
    }

    private static List<String> splitSafeCommaSegments(String input) {
        String[] rawSegments = input.split(",");
        List<String> segments = new ArrayList<>(rawSegments.length);
        for (String segment : rawSegments) {
            String trimmed = trimUnicodeWhitespace(segment);
            if (trimmed.isEmpty()) {
                return List.of();
            }
            if (countWords(trimmed) > MAX_COMMA_SEGMENT_WORDS) {
                return List.of();
            }
            if (startsWithProseConjunction(trimmed)) {
                return List.of();
            }
            segments.add(trimmed);
        }
        return segments.size() >= 2 ? segments : List.of();
    }

    private static boolean startsWithProseConjunction(String segment) {
        String lower = segment.toLowerCase(Locale.ROOT);
        for (String prefix : PROSE_CONJUNCTION_PREFIXES) {
            if (lower.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private static int countWords(String segment) {
        int count = 0;
        boolean inWord = false;
        for (int i = 0; i < segment.length(); i++) {
            char ch = segment.charAt(i);
            if (isUnicodeSpace(ch)) {
                inWord = false;
            } else if (!inWord) {
                count++;
                inWord = true;
            }
        }
        return count;
    }

    private static String normalizeLatin(String nfcText, AnswerMatchOptions options, boolean foldDiacritics) {
        String current = nfcText;
        if (foldDiacritics) {
            current = foldVietnameseDiacritics(current);
        }
        if (options.ignorePunctuation()) {
            current = stripPunctuation(current);
        }
        if (options.caseInsensitive()) {
            current = current.toLowerCase(Locale.ROOT);
        }
        return collapseWhitespace(current);
    }

    private static String stripPunctuation(String input) {
        StringBuilder builder = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); i++) {
            char ch = input.charAt(i);
            if (isIgnorablePunctuation(ch)) {
                builder.append(' ');
            } else {
                builder.append(ch);
            }
        }
        return builder.toString();
    }

    private static boolean isIgnorablePunctuation(char ch) {
        return ch == '.' || ch == ',' || ch == '!' || ch == '?' || ch == ';' || ch == ':'
                || ch == '"' || ch == '\'' || ch == '(' || ch == ')' || ch == '-'
                || ch == '\u3001' || ch == '\u3002' || ch == '\uFF01' || ch == '\uFF1F';
    }

    private static boolean isLatinCombiningDiacritic(char ch) {
        return (ch >= 0x0300 && ch <= 0x036F)
                || (ch >= 0x1AB0 && ch <= 0x1AFF)
                || (ch >= 0x1DC0 && ch <= 0x1DFF)
                || (ch >= 0xFE20 && ch <= 0xFE2F);
    }

    private static boolean containsAsciiLetter(String text) {
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if ((ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z')) {
                return true;
            }
        }
        return false;
    }

    private static String stripAllUnicodeWhitespace(String input) {
        StringBuilder builder = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); i++) {
            char ch = input.charAt(i);
            if (!isUnicodeSpace(ch)) {
                builder.append(ch);
            }
        }
        return builder.toString();
    }

    private static String collapseWhitespace(String input) {
        StringBuilder builder = new StringBuilder(input.length());
        boolean inWhitespace = false;
        for (int i = 0; i < input.length(); i++) {
            char ch = input.charAt(i);
            if (isUnicodeSpace(ch)) {
                if (!inWhitespace && !builder.isEmpty()) {
                    builder.append(' ');
                    inWhitespace = true;
                }
            } else {
                builder.append(ch);
                inWhitespace = false;
            }
        }
        int len = builder.length();
        if (len > 0 && builder.charAt(len - 1) == ' ') {
            builder.deleteCharAt(len - 1);
        }
        return builder.toString();
    }

    private static String trimUnicodeWhitespace(String input) {
        if (input == null || input.isEmpty()) {
            return "";
        }
        int start = 0;
        int end = input.length();
        while (start < end && isUnicodeSpace(input.charAt(start))) {
            start++;
        }
        while (end > start && isUnicodeSpace(input.charAt(end - 1))) {
            end--;
        }
        return input.substring(start, end);
    }

    private static boolean isUnicodeSpace(char ch) {
        return Character.isWhitespace(ch) || ch == '\u3000';
    }

    private static String toNfc(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFC);
    }
}
