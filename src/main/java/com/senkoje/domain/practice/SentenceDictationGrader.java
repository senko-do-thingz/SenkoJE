package com.senkoje.domain.practice;

import com.senkoje.domain.model.TargetLanguage;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Random;
import java.util.Set;

/**
 * Bộ chấm điểm và lọc câu thuần miền cho chế độ Luyện nghe câu (Sentence Listening Mode).
 * Hỗ trợ chấm nghe chép tiếng Anh theo cấp độ từ (không phân biệt hoa thường và dấu câu),
 * chấm nghe chép tiếng Nhật dựa trên chuỗi cách đọc Kana đã được tầng hạ tầng phân tích sẵn
 * (giữ tầng miền hoàn toàn độc lập với Kuromoji), đồng thời cung cấp bộ lọc câu ví dụ theo độ dài
 * và bộ chọn đáp án nhiễu bản dịch tương đồng độ dài không trùng lặp cho chế độ Nghe chọn nghĩa.
 */
public class SentenceDictationGrader {

    /**
     * Ngưỡng tỷ lệ tương đồng tối thiểu (90%) để tính là đạt cho mỗi câu nghe chép.
     */
    public static final double PASS_THRESHOLD = 0.90;

    /**
     * Độ dài ký tự tối thiểu của câu ví dụ tiếng Nhật hợp lệ.
     */
    public static final int JA_MIN_LENGTH = 4;

    /**
     * Độ dài ký tự tối đa của câu ví dụ tiếng Nhật hợp lệ.
     */
    public static final int JA_MAX_LENGTH = 60;

    /**
     * Số từ tối thiểu của câu ví dụ tiếng Anh hợp lệ.
     */
    public static final int EN_MIN_WORDS = 3;

    /**
     * Số từ tối đa của câu ví dụ tiếng Anh hợp lệ.
     */
    public static final int EN_MAX_WORDS = 25;

    /**
     * Số đáp án nhiễu mặc định cho câu hỏi chọn nghĩa 4 lựa chọn.
     */
    public static final int DEFAULT_MEANING_DISTRACTORS = 3;

    private static final int KATAKANA_START = 0x30A1;
    private static final int KATAKANA_END = 0x30F6;
    private static final int HIRAGANA_START = 0x3041;
    private static final int KANA_OFFSET = KATAKANA_START - HIRAGANA_START;
    private static final char PROLONGED_SOUND_MARK = '\u30FC';
    private static final double FLOAT_EPSILON = 1e-9;

    /**
     * Trạng thái đối chiếu của từng đoạn văn bản (từ tiếng Anh hoặc ký tự tiếng Nhật) trong kết quả chấm.
     */
    public enum DiffStatus {
        MATCH,
        MISSING,
        EXTRA
    }

    /**
     * Một đoạn hiển thị trong phần so sánh sự khác biệt giữa câu gốc và câu người học nhập.
     *
     * @param text nội dung hiển thị của đoạn
     * @param status trạng thái khớp, thiếu hoặc thừa
     */
    public record DiffSegment(String text, DiffStatus status) {
        public DiffSegment {
            text = text == null ? "" : text;
            status = Objects.requireNonNull(status, "status must not be null");
        }
    }

    /**
     * Ánh xạ thuần miền giữa một phân đoạn bề mặt của câu tiếng Nhật và cách đọc Kana tương ứng.
     *
     * @param surface chuỗi bề mặt xuất hiện trong câu gốc
     * @param reading cách đọc Kana tương ứng (rỗng nếu là dấu câu hoặc khoảng trắng)
     */
    public record ReadingSpan(String surface, String reading) {
        public ReadingSpan {
            surface = surface == null ? "" : surface;
            reading = reading == null ? "" : reading;
        }
    }

    /**
     * Kết quả chấm điểm cho một câu nghe chép (Dictation).
     *
     * @param similarity tỷ lệ tương đồng trong khoảng [0.0, 1.0]
     * @param passed true nếu tỷ lệ tương đồng đạt ngưỡng {@link #PASS_THRESHOLD}
     * @param diffSegments danh sách các đoạn đối chiếu để tô màu trên giao diện
     * @param normalizedExpected chuỗi đích đã chuẩn hóa dùng khi tính điểm
     * @param normalizedActual chuỗi người học nhập đã chuẩn hóa dùng khi tính điểm
     */
    public record DictationGrade(
            double similarity,
            boolean passed,
            List<DiffSegment> diffSegments,
            String normalizedExpected,
            String normalizedActual
    ) {
        public DictationGrade {
            similarity = Double.isFinite(similarity) ? Math.max(0.0, Math.min(1.0, similarity)) : 0.0;
            diffSegments = diffSegments == null ? List.of() : List.copyOf(diffSegments);
            normalizedExpected = normalizedExpected == null ? "" : normalizedExpected;
            normalizedActual = normalizedActual == null ? "" : normalizedActual;
        }

        /**
         * Trả về tỷ lệ tương đồng làm tròn thành phần trăm nguyên (0 đến 100).
         *
         * @return điểm phần trăm nguyên
         */
        public int similarityPercent() {
            return (int) Math.round(similarity * 100.0);
        }
    }

    /**
     * Kiểm tra một câu ví dụ có đạt điều kiện độ dài theo ngôn ngữ đích hay không:
     * 4 đến 60 ký tự với tiếng Nhật (JA), hoặc 3 đến 25 từ với tiếng Anh (EN).
     *
     * @param sentence câu ví dụ cần kiểm tra
     * @param language ngôn ngữ đích của bộ thẻ
     * @return true nếu câu đạt chuẩn độ dài cho chế độ Luyện nghe câu
     */
    public static boolean isEligibleSentence(String sentence, TargetLanguage language) {
        Objects.requireNonNull(language, "language must not be null");
        if (sentence == null || sentence.isBlank()) {
            return false;
        }
        if (language == TargetLanguage.JA) {
            int length = countJapaneseCharacters(sentence);
            return length >= JA_MIN_LENGTH && length <= JA_MAX_LENGTH;
        }
        int wordCount = countEnglishWords(sentence);
        return wordCount >= EN_MIN_WORDS && wordCount <= EN_MAX_WORDS;
    }

    /**
     * Kiểm tra một câu ví dụ có hợp lệ cho phân chế độ Nghe chọn nghĩa hay không
     * (đạt điều kiện độ dài và có bản dịch không rỗng).
     *
     * @param example câu ví dụ nguồn
     * @param language ngôn ngữ đích
     * @return true nếu đủ điều kiện cho phân chế độ Nghe chọn nghĩa
     */
    public static boolean isEligibleForMeaning(PracticeExample example, TargetLanguage language) {
        if (example == null || !example.hasSentence()) {
            return false;
        }
        return isEligibleSentence(example.sentence(), language)
                && example.translation() != null
                && !example.translation().isBlank();
    }

    /**
     * Lọc và khử trùng lặp danh sách câu ví dụ đủ điều kiện cho chế độ Luyện nghe câu.
     *
     * @param examples danh sách câu ví dụ gốc của bộ thẻ
     * @param language ngôn ngữ đích (JA hoặc EN)
     * @param requireTranslation true nếu yêu cầu có bản dịch (cho chế độ Nghe chọn nghĩa)
     * @return danh sách bất biến các câu ví dụ hợp lệ không trùng lặp
     */
    public static List<PracticeExample> filterEligibleExamples(
            List<PracticeExample> examples,
            TargetLanguage language,
            boolean requireTranslation
    ) {
        Objects.requireNonNull(language, "language must not be null");
        if (examples == null || examples.isEmpty()) {
            return List.of();
        }
        Set<String> seenSentences = new HashSet<>();
        List<PracticeExample> filtered = new ArrayList<>();
        for (PracticeExample example : examples) {
            if (example == null || !example.hasSentence()) {
                continue;
            }
            if (!isEligibleSentence(example.sentence(), language)) {
                continue;
            }
            if (requireTranslation && (example.translation() == null || example.translation().isBlank())) {
                continue;
            }
            String key = normalizeDedupKey(example.sentence());
            if (!key.isEmpty() && seenSentences.add(key)) {
                filtered.add(example);
            }
        }
        return List.copyOf(filtered);
    }

    /**
     * Đếm số lượng điểm mã ký tự của câu tiếng Nhật sau khi loại khoảng trắng đầu cuối.
     *
     * @param sentence câu tiếng Nhật
     * @return số ký tự của câu
     */
    public static int countJapaneseCharacters(String sentence) {
        if (sentence == null) {
            return 0;
        }
        String trimmed = sentence.trim();
        return trimmed.codePointCount(0, trimmed.length());
    }

    /**
     * Đếm số lượng từ tiếng Anh đã chuẩn hóa (bỏ dấu câu) trong câu.
     *
     * @param sentence câu tiếng Anh
     * @return số từ trong câu
     */
    public static int countEnglishWords(String sentence) {
        return extractEnglishWords(sentence).size();
    }

    /**
     * Chấm bài nghe chép tiếng Anh: không phân biệt chữ hoa chữ thường, bỏ qua dấu câu,
     * tính tỷ lệ tương đồng theo khoảng cách chỉnh sửa cấp độ từ và trả về danh sách diff theo từ.
     *
     * @param expectedSentence câu tiếng Anh gốc
     * @param userInput câu người học nhập vào
     * @return kết quả chấm điểm {@link DictationGrade}
     */
    public DictationGrade gradeEnglish(String expectedSentence, String userInput) {
        List<EnglishWord> expectedWords = extractEnglishWords(expectedSentence);
        List<EnglishWord> userWords = extractEnglishWords(userInput);

        String normalizedExpected = joinNormalizedWords(expectedWords);
        String normalizedActual = joinNormalizedWords(userWords);

        if (expectedWords.isEmpty()) {
            return new DictationGrade(0.0, false, List.of(), normalizedExpected, normalizedActual);
        }

        if (userWords.isEmpty()) {
            List<DiffSegment> missingAll = new ArrayList<>(expectedWords.size());
            for (EnglishWord word : expectedWords) {
                missingAll.add(new DiffSegment(word.display(), DiffStatus.MISSING));
            }
            return new DictationGrade(0.0, false, missingAll, normalizedExpected, normalizedActual);
        }

        int m = expectedWords.size();
        int n = userWords.size();
        int[][] dp = new int[m + 1][n + 1];
        for (int i = 0; i <= m; i++) {
            dp[i][0] = i;
        }
        for (int j = 0; j <= n; j++) {
            dp[0][j] = j;
        }
        for (int i = 1; i <= m; i++) {
            for (int j = 1; j <= n; j++) {
                int cost = expectedWords.get(i - 1).normalized().equals(userWords.get(j - 1).normalized()) ? 0 : 1;
                int replace = dp[i - 1][j - 1] + cost;
                int delete = dp[i - 1][j] + 1;
                int insert = dp[i][j - 1] + 1;
                dp[i][j] = Math.min(replace, Math.min(delete, insert));
            }
        }

        int editDistance = dp[m][n];
        int maxLen = Math.max(m, n);
        double similarity = Math.max(0.0, 1.0 - ((double) editDistance / maxLen));
        boolean passed = similarity + FLOAT_EPSILON >= PASS_THRESHOLD;

        // Truy vết bảng quy hoạch động để tạo danh sách đối chiếu từng từ
        List<DiffSegment> reversed = new ArrayList<>();
        int i = m;
        int j = n;
        while (i > 0 || j > 0) {
            if (i > 0 && j > 0
                    && expectedWords.get(i - 1).normalized().equals(userWords.get(j - 1).normalized())
                    && dp[i][j] == dp[i - 1][j - 1]) {
                reversed.add(new DiffSegment(expectedWords.get(i - 1).display(), DiffStatus.MATCH));
                i--;
                j--;
            } else if (i > 0 && j > 0 && dp[i][j] == dp[i - 1][j - 1] + 1) {
                // Từ bị gõ sai: hiển thị từ thừa của người học và từ đúng bị thiếu
                reversed.add(new DiffSegment(userWords.get(j - 1).display(), DiffStatus.EXTRA));
                reversed.add(new DiffSegment(expectedWords.get(i - 1).display(), DiffStatus.MISSING));
                i--;
                j--;
            } else if (i > 0 && dp[i][j] == dp[i - 1][j] + 1) {
                reversed.add(new DiffSegment(expectedWords.get(i - 1).display(), DiffStatus.MISSING));
                i--;
            } else {
                reversed.add(new DiffSegment(userWords.get(j - 1).display(), DiffStatus.EXTRA));
                j--;
            }
        }
        Collections.reverse(reversed);
        return new DictationGrade(similarity, passed, reversed, normalizedExpected, normalizedActual);
    }

    /**
     * Chấm bài nghe chép tiếng Nhật dựa trên cặp chuỗi cách đọc Kana đã trích xuất sẵn
     * (chấp nhận cả Kanji lẫn Kana, bỏ qua dấu câu và khác biệt toàn giác/bán giác),
     * đồng thời chiếu kết quả đối chiếu cấp độ ký tự lên câu tiếng Nhật gốc.
     *
     * @param expectedSentence câu tiếng Nhật gốc (có thể chứa Kanji và dấu câu)
     * @param expectedKanaReading chuỗi cách đọc Kana của câu gốc
     * @param userInput chuỗi người học đã gõ
     * @param userKanaReading chuỗi cách đọc Kana của câu người học gõ
     * @return kết quả chấm điểm {@link DictationGrade}
     */
    public DictationGrade gradeJapanese(
            String expectedSentence,
            String expectedKanaReading,
            String userInput,
            String userKanaReading
    ) {
        String safeExpected = expectedSentence == null ? "" : expectedSentence.trim();
        String normExpected = normalizeJapaneseReading(
                expectedKanaReading == null || expectedKanaReading.isBlank() ? safeExpected : expectedKanaReading);
        String normActual = normalizeJapaneseReading(
                userKanaReading == null || userKanaReading.isBlank() ? userInput : userKanaReading);

        if (normExpected.isEmpty()) {
            return new DictationGrade(0.0, false, List.of(), normExpected, normActual);
        }

        CharAlignment alignment = alignCharacters(normExpected, normActual);
        double similarity = computeSimilarity(alignment.editDistance(), normExpected.length(), normActual.length());
        boolean passed = similarity + FLOAT_EPSILON >= PASS_THRESHOLD;

        List<DiffSegment> diffSegments = buildJapaneseDiffWithoutSpans(
                safeExpected, normExpected, normActual, alignment.expectedMatched());
        return new DictationGrade(similarity, passed, diffSegments, normExpected, normActual);
    }

    /**
     * Chấm bài nghe chép tiếng Nhật có kèm danh sách ánh xạ phân đoạn bề mặt và cách đọc Kana
     * (tạo từ Kuromoji ở tầng ứng dụng/giao diện trên luồng nền), giúp tô màu chính xác
     * từng ký tự hoặc từ Kanji bị thiếu/sai trực tiếp trên câu gốc.
     *
     * @param expectedSentence câu tiếng Nhật gốc
     * @param expectedSpans danh sách cặp (bề mặt, cách đọc Kana) theo đúng thứ tự câu gốc
     * @param userInput chuỗi người học nhập
     * @param userKanaReading chuỗi cách đọc Kana của câu người học nhập
     * @return kết quả chấm điểm {@link DictationGrade}
     */
    public DictationGrade gradeJapaneseWithSpans(
            String expectedSentence,
            List<ReadingSpan> expectedSpans,
            String userInput,
            String userKanaReading
    ) {
        if (expectedSpans == null || expectedSpans.isEmpty()) {
            return gradeJapanese(expectedSentence, expectedSentence, userInput, userKanaReading);
        }

        StringBuilder expectedReadingBuilder = new StringBuilder();
        List<NormalizedSpan> normalizedSpans = new ArrayList<>(expectedSpans.size());
        for (ReadingSpan span : expectedSpans) {
            if (span == null || span.surface().isEmpty()) {
                continue;
            }
            String normSpanReading = normalizeJapaneseReading(span.reading());
            int start = expectedReadingBuilder.length();
            expectedReadingBuilder.append(normSpanReading);
            normalizedSpans.add(new NormalizedSpan(span.surface(), normSpanReading, start, normSpanReading.length()));
        }

        String normExpected = expectedReadingBuilder.toString();
        String normActual = normalizeJapaneseReading(
                userKanaReading == null || userKanaReading.isBlank() ? userInput : userKanaReading);

        if (normExpected.isEmpty()) {
            return gradeJapanese(expectedSentence, expectedSentence, userInput, userKanaReading);
        }

        CharAlignment alignment = alignCharacters(normExpected, normActual);
        double similarity = computeSimilarity(alignment.editDistance(), normExpected.length(), normActual.length());
        boolean passed = similarity + FLOAT_EPSILON >= PASS_THRESHOLD;

        List<DiffSegment> diffSegments = buildJapaneseDiffWithSpans(
                normalizedSpans, alignment.expectedMatched());
        return new DictationGrade(similarity, passed, diffSegments, normExpected, normActual);
    }

    /**
     * Chuẩn hóa chuỗi cách đọc tiếng Nhật để so sánh công bằng:
     * NFKC (gom toàn giác/bán giác), chuyển Katakana sang Hiragana, chữ thường cho Latin,
     * bỏ mọi khoảng trắng và dấu câu trong khi vẫn giữ dấu trường âm tiếng Nhật (ー).
     *
     * @param input chuỗi cần chuẩn hóa
     * @return chuỗi Kana chuẩn hóa gọn sạch
     */
    public static String normalizeJapaneseReading(String input) {
        if (input == null || input.isBlank()) {
            return "";
        }
        String nfkc = Normalizer.normalize(input, Normalizer.Form.NFKC);
        StringBuilder builder = new StringBuilder(nfkc.length());
        for (int i = 0; i < nfkc.length(); i++) {
            char ch = nfkc.charAt(i);
            if (Character.isWhitespace(ch) || Character.isSpaceChar(ch) || ch == '\u3000') {
                continue;
            }
            if (ch == PROLONGED_SOUND_MARK) {
                builder.append(ch);
                continue;
            }
            if (isJapaneseIgnorablePunctuation(ch)) {
                continue;
            }
            if (ch >= KATAKANA_START && ch <= KATAKANA_END) {
                builder.append((char) (ch - KANA_OFFSET));
            } else if (Character.isLetterOrDigit(ch)) {
                builder.append(Character.toLowerCase(ch));
            }
        }
        return builder.toString();
    }

    /**
     * Chọn các bản dịch nhiễu từ các câu ví dụ khác trong cùng bộ thẻ cho phân chế độ Nghe chọn nghĩa.
     * Tuân thủ nguyên tắc của {@link DistractorSelector}: không trùng đáp án đúng, không trùng lặp nhau,
     * và ưu tiên các bản dịch có độ dài tương đương với bản dịch đích.
     *
     * @param target câu ví dụ mục tiêu
     * @param deckExamples toàn bộ danh sách câu ví dụ của bộ thẻ
     * @param maxDistractors số lượng đáp án nhiễu tối đa cần chọn (thường là 3)
     * @param random bộ sinh số ngẫu nhiên dùng xáo trộn khi đồng điểm độ dài (có thể null)
     * @return danh sách bất biến các chuỗi bản dịch nhiễu khác biệt nhau
     */
    public List<String> selectMeaningDistractors(
            PracticeExample target,
            List<PracticeExample> deckExamples,
            int maxDistractors,
            Random random
    ) {
        Objects.requireNonNull(target, "target must not be null");
        if (maxDistractors < 0) {
            throw new IllegalArgumentException("maxDistractors must not be negative");
        }
        if (maxDistractors == 0 || deckExamples == null || deckExamples.isEmpty()) {
            return List.of();
        }

        String targetTranslation = target.translation() == null ? "" : target.translation().trim();
        String targetTranslationKey = normalizeDedupKey(targetTranslation);
        String targetSentenceKey = normalizeDedupKey(target.sentence());

        Set<String> seenTranslations = new HashSet<>();
        if (!targetTranslationKey.isEmpty()) {
            seenTranslations.add(targetTranslationKey);
        }

        List<PracticeExample> shuffledPool = new ArrayList<>(deckExamples);
        if (random != null) {
            Collections.shuffle(shuffledPool, random);
        }

        List<CandidateTranslation> candidates = new ArrayList<>();
        for (PracticeExample candidate : shuffledPool) {
            if (candidate == null || candidate.translation() == null || candidate.translation().isBlank()) {
                continue;
            }
            String candidateSentenceKey = normalizeDedupKey(candidate.sentence());
            if (!targetSentenceKey.isEmpty() && targetSentenceKey.equals(candidateSentenceKey)) {
                continue;
            }
            String trimmedTranslation = candidate.translation().trim();
            int lengthDelta = Math.abs(trimmedTranslation.length() - targetTranslation.length());
            candidates.add(new CandidateTranslation(trimmedTranslation, lengthDelta));
        }

        // Sắp xếp ổn định theo độ chênh lệch độ dài tăng dần để ưu tiên câu dịch có độ dài tương đồng
        candidates.sort(Comparator.comparingInt(CandidateTranslation::lengthDelta));

        List<String> distractors = new ArrayList<>(maxDistractors);
        for (CandidateTranslation candidate : candidates) {
            if (distractors.size() >= maxDistractors) {
                break;
            }
            String key = normalizeDedupKey(candidate.text());
            if (!key.isEmpty() && seenTranslations.add(key)) {
                distractors.add(candidate.text());
            }
        }
        return List.copyOf(distractors);
    }

    /**
     * Xây dựng danh sách tối đa 4 phương án bản dịch (gồm 1 đáp án đúng và tối đa 3 đáp án nhiễu)
     * đã được xáo trộn sẵn cho câu hỏi Nghe chọn nghĩa.
     *
     * @param target câu ví dụ mục tiêu (phải có bản dịch không rỗng)
     * @param deckExamples toàn bộ danh sách câu ví dụ của bộ thẻ
     * @param random bộ sinh số ngẫu nhiên để xáo trộn thứ tự phương án (có thể null)
     * @return danh sách bất biến các phương án bản dịch
     */
    public List<String> buildMeaningOptions(
            PracticeExample target,
            List<PracticeExample> deckExamples,
            Random random
    ) {
        Objects.requireNonNull(target, "target must not be null");
        String correctTranslation = target.translation() == null ? "" : target.translation().trim();
        if (correctTranslation.isEmpty()) {
            return List.of();
        }
        List<String> distractors = selectMeaningDistractors(
                target, deckExamples, DEFAULT_MEANING_DISTRACTORS, random);
        List<String> options = new ArrayList<>(1 + distractors.size());
        options.add(correctTranslation);
        options.addAll(distractors);
        if (random != null) {
            Collections.shuffle(options, random);
        }
        return List.copyOf(options);
    }

    /**
     * Đếm số lượng bản dịch phân biệt có mặt trong tập câu ví dụ đủ điều kiện cho chế độ Nghe chọn nghĩa.
     *
     * @param examples danh sách câu ví dụ
     * @return số lượng bản dịch không trùng lặp
     */
    public static int countDistinctTranslations(List<PracticeExample> examples) {
        if (examples == null || examples.isEmpty()) {
            return 0;
        }
        Set<String> distinct = new LinkedHashSet<>();
        for (PracticeExample example : examples) {
            if (example != null && example.translation() != null && !example.translation().isBlank()) {
                String key = normalizeDedupKey(example.translation());
                if (!key.isEmpty()) {
                    distinct.add(key);
                }
            }
        }
        return distinct.size();
    }

    private static List<DiffSegment> buildJapaneseDiffWithoutSpans(
            String expectedSentence,
            String normExpected,
            String normActual,
            boolean[] expectedMatched
    ) {
        if (expectedSentence.isEmpty()) {
            return List.of();
        }
        if (normExpected.equals(normActual)) {
            return List.of(new DiffSegment(expectedSentence, DiffStatus.MATCH));
        }

        // Phân loại từng ký tự của câu gốc: dấu câu giữ MATCH, ký tự nội dung ánh xạ theo tỉ lệ vị trí trên chuỗi đọc
        int contentCharCount = 0;
        for (int i = 0; i < expectedSentence.length(); i++) {
            if (!isJapaneseIgnoredInSurface(expectedSentence.charAt(i))) {
                contentCharCount++;
            }
        }
        if (contentCharCount == 0) {
            return List.of(new DiffSegment(expectedSentence, DiffStatus.MATCH));
        }

        List<DiffSegment> rawSegments = new ArrayList<>(expectedSentence.length());
        int contentIndex = 0;
        int readingLen = expectedMatched.length;
        for (int i = 0; i < expectedSentence.length(); i++) {
            char ch = expectedSentence.charAt(i);
            if (isJapaneseIgnoredInSurface(ch)) {
                rawSegments.add(new DiffSegment(String.valueOf(ch), DiffStatus.MATCH));
                continue;
            }
            int sliceStart = (contentIndex * readingLen) / contentCharCount;
            int sliceEnd = Math.max(sliceStart + 1, ((contentIndex + 1) * readingLen) / contentCharCount);
            sliceEnd = Math.min(readingLen, sliceEnd);
            boolean matched = sliceStart < readingLen;
            for (int r = sliceStart; r < sliceEnd; r++) {
                if (!expectedMatched[r]) {
                    matched = false;
                    break;
                }
            }
            rawSegments.add(new DiffSegment(String.valueOf(ch), matched ? DiffStatus.MATCH : DiffStatus.MISSING));
            contentIndex++;
        }
        return mergeAdjacentSegments(rawSegments);
    }

    private static List<DiffSegment> buildJapaneseDiffWithSpans(
            List<NormalizedSpan> spans,
            boolean[] expectedMatched
    ) {
        List<DiffSegment> rawSegments = new ArrayList<>();
        for (NormalizedSpan span : spans) {
            if (span.readingLength() == 0) {
                rawSegments.add(new DiffSegment(span.surface(), DiffStatus.MATCH));
                continue;
            }
            int matchedCount = 0;
            for (int k = 0; k < span.readingLength(); k++) {
                if (expectedMatched[span.readingStart() + k]) {
                    matchedCount++;
                }
            }
            if (matchedCount == span.readingLength()) {
                rawSegments.add(new DiffSegment(span.surface(), DiffStatus.MATCH));
            } else if (matchedCount == 0) {
                rawSegments.add(new DiffSegment(span.surface(), DiffStatus.MISSING));
            } else {
                // Phân đoạn khớp một phần: chiếu chi tiết đến từng ký tự của bề mặt
                String surface = span.surface();
                int sLen = surface.length();
                int rLen = span.readingLength();
                for (int c = 0; c < sLen; c++) {
                    int rStart = span.readingStart() + (c * rLen) / sLen;
                    int rEnd = span.readingStart() + Math.max((c * rLen) / sLen + 1, ((c + 1) * rLen) / sLen);
                    rEnd = Math.min(span.readingStart() + rLen, rEnd);
                    boolean charMatched = true;
                    for (int r = rStart; r < rEnd; r++) {
                        if (!expectedMatched[r]) {
                            charMatched = false;
                            break;
                        }
                    }
                    rawSegments.add(new DiffSegment(
                            String.valueOf(surface.charAt(c)),
                            charMatched ? DiffStatus.MATCH : DiffStatus.MISSING
                    ));
                }
            }
        }
        return mergeAdjacentSegments(rawSegments);
    }

    private static List<DiffSegment> mergeAdjacentSegments(List<DiffSegment> segments) {
        if (segments.isEmpty()) {
            return List.of();
        }
        List<DiffSegment> merged = new ArrayList<>();
        DiffStatus currentStatus = segments.get(0).status();
        StringBuilder currentText = new StringBuilder(segments.get(0).text());
        for (int i = 1; i < segments.size(); i++) {
            DiffSegment next = segments.get(i);
            if (next.status() == currentStatus) {
                currentText.append(next.text());
            } else {
                merged.add(new DiffSegment(currentText.toString(), currentStatus));
                currentStatus = next.status();
                currentText.setLength(0);
                currentText.append(next.text());
            }
        }
        merged.add(new DiffSegment(currentText.toString(), currentStatus));
        return List.copyOf(merged);
    }

    private static CharAlignment alignCharacters(String expected, String actual) {
        int m = expected.length();
        int n = actual.length();
        int[][] dp = new int[m + 1][n + 1];
        for (int i = 0; i <= m; i++) {
            dp[i][0] = i;
        }
        for (int j = 0; j <= n; j++) {
            dp[0][j] = j;
        }
        for (int i = 1; i <= m; i++) {
            char expCh = expected.charAt(i - 1);
            for (int j = 1; j <= n; j++) {
                int cost = expCh == actual.charAt(j - 1) ? 0 : 1;
                int replace = dp[i - 1][j - 1] + cost;
                int delete = dp[i - 1][j] + 1;
                int insert = dp[i][j - 1] + 1;
                dp[i][j] = Math.min(replace, Math.min(delete, insert));
            }
        }

        boolean[] expectedMatched = new boolean[m];
        int i = m;
        int j = n;
        while (i > 0 || j > 0) {
            if (i > 0 && j > 0
                    && expected.charAt(i - 1) == actual.charAt(j - 1)
                    && dp[i][j] == dp[i - 1][j - 1]) {
                expectedMatched[i - 1] = true;
                i--;
                j--;
            } else if (i > 0 && j > 0 && dp[i][j] == dp[i - 1][j - 1] + 1) {
                i--;
                j--;
            } else if (i > 0 && dp[i][j] == dp[i - 1][j] + 1) {
                i--;
            } else {
                j--;
            }
        }
        return new CharAlignment(dp[m][n], expectedMatched);
    }

    private static double computeSimilarity(int editDistance, int expectedLength, int actualLength) {
        int maxLen = Math.max(expectedLength, actualLength);
        if (maxLen == 0) {
            return 0.0;
        }
        return Math.max(0.0, 1.0 - ((double) editDistance / maxLen));
    }

    private static List<EnglishWord> extractEnglishWords(String sentence) {
        if (sentence == null || sentence.isBlank()) {
            return List.of();
        }
        String nfkc = Normalizer.normalize(sentence, Normalizer.Form.NFKC);
        List<EnglishWord> words = new ArrayList<>();
        StringBuilder displayBuf = new StringBuilder();
        StringBuilder normBuf = new StringBuilder();

        for (int i = 0; i < nfkc.length(); i++) {
            char ch = nfkc.charAt(i);
            if (Character.isLetterOrDigit(ch)) {
                displayBuf.append(ch);
                normBuf.append(Character.toLowerCase(ch));
            } else if (isApostrophe(ch) && !normBuf.isEmpty() && i + 1 < nfkc.length()
                    && Character.isLetterOrDigit(nfkc.charAt(i + 1))) {
                // Giữ nguyên dấu nháy đơn nội từ (ví dụ don't) cho phần hiển thị nhưng gom liền khi so sánh
                displayBuf.append(ch);
            } else {
                if (!normBuf.isEmpty()) {
                    words.add(new EnglishWord(displayBuf.toString(), normBuf.toString()));
                    displayBuf.setLength(0);
                    normBuf.setLength(0);
                }
            }
        }
        if (!normBuf.isEmpty()) {
            words.add(new EnglishWord(displayBuf.toString(), normBuf.toString()));
        }
        return words;
    }

    private static String joinNormalizedWords(List<EnglishWord> words) {
        if (words.isEmpty()) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < words.size(); i++) {
            if (i > 0) {
                builder.append(' ');
            }
            builder.append(words.get(i).normalized());
        }
        return builder.toString();
    }

    private static boolean isApostrophe(char ch) {
        return ch == '\'' || ch == '\u2019' || ch == '\u2018';
    }

    private static boolean isJapaneseIgnoredInSurface(char ch) {
        return Character.isWhitespace(ch) || Character.isSpaceChar(ch) || ch == '\u3000'
                || isJapaneseIgnorablePunctuation(ch);
    }

    private static boolean isJapaneseIgnorablePunctuation(char ch) {
        if (ch == PROLONGED_SOUND_MARK) {
            return false;
        }
        int type = Character.getType(ch);
        return type == Character.CONNECTOR_PUNCTUATION
                || type == Character.DASH_PUNCTUATION
                || type == Character.START_PUNCTUATION
                || type == Character.END_PUNCTUATION
                || type == Character.INITIAL_QUOTE_PUNCTUATION
                || type == Character.FINAL_QUOTE_PUNCTUATION
                || type == Character.OTHER_PUNCTUATION
                || type == Character.MATH_SYMBOL
                || type == Character.CURRENCY_SYMBOL
                || type == Character.MODIFIER_SYMBOL
                || type == Character.OTHER_SYMBOL;
    }

    private static String normalizeDedupKey(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        String nfc = Normalizer.normalize(text.trim(), Normalizer.Form.NFC);
        StringBuilder builder = new StringBuilder(nfc.length());
        boolean inSpace = false;
        for (int i = 0; i < nfc.length(); i++) {
            char ch = nfc.charAt(i);
            if (Character.isWhitespace(ch) || ch == '\u3000') {
                if (!inSpace && !builder.isEmpty()) {
                    builder.append(' ');
                    inSpace = true;
                }
            } else {
                builder.append(Character.toLowerCase(ch));
                inSpace = false;
            }
        }
        int len = builder.length();
        if (len > 0 && builder.charAt(len - 1) == ' ') {
            builder.deleteCharAt(len - 1);
        }
        return builder.toString();
    }

    private record EnglishWord(String display, String normalized) {
    }

    private record NormalizedSpan(String surface, String reading, int readingStart, int readingLength) {
    }

    private record CharAlignment(int editDistance, boolean[] expectedMatched) {
    }

    private record CandidateTranslation(String text, int lengthDelta) {
    }
}
