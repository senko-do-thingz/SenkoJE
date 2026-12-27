package com.senkoje.domain.conjugation;

import com.senkoje.domain.practice.ReadingNormalizer;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Bộ kiểm tra đáp án chia thể tiếng Nhật thuần miền.
 * Tổng hợp đầy đủ đáp án chuẩn (canonical) cùng các biến thể được tài liệu hóa
 * ở cả dạng chữ Hán-Kana và dạng Kana thuần, đồng thời hỗ trợ dung sai nhập Romaji
 * thông qua {@link ReadingNormalizer} khi tùy chọn được bật.
 */
public class ConjugationAnswerChecker {

    private static final int KATAKANA_START = 0x30A1;
    private static final int KATAKANA_END = 0x30F6;
    private static final int HIRAGANA_START = 0x3041;
    private static final int KANA_OFFSET = KATAKANA_START - HIRAGANA_START;

    private final Conjugator conjugator;
    private final ReadingNormalizer readingNormalizer;

    /**
     * Bản ghi bất biến biểu diễn một biến thể mặt chữ và cách đọc Hiragana hợp lệ.
     *
     * @param surface dạng bề mặt (có thể chứa Kanji)
     * @param reading cách đọc Hiragana tương ứng
     */
    private record Variant(String surface, String reading) {
    }

    /**
     * Kết quả chấm câu trả lời chia thể của người học.
     *
     * @param correct true nếu câu trả lời khớp đáp án chuẩn hoặc một phương án phụ được chấp nhận
     * @param canonicalMatch true nếu câu trả lời khớp chính xác phương án chuẩn (không phải phương án phụ)
     * @param matchedAnswer chuỗi đáp án hợp lệ đã khớp (null nếu trả lời sai)
     * @param canonical kết quả chia thể chuẩn kèm quy tắc ngữ pháp áp dụng
     * @param acceptedAnswers danh sách toàn bộ đáp án được chấp nhận theo chế độ chữ viết đã chọn
     * @param alternativeAnswers danh sách các đáp án phụ ngoài đáp án chuẩn (dùng hiển thị phản hồi)
     */
    public record CheckResult(
            boolean correct,
            boolean canonicalMatch,
            String matchedAnswer,
            ConjugationResult canonical,
            List<String> acceptedAnswers,
            List<String> alternativeAnswers
    ) {
        public CheckResult {
            Objects.requireNonNull(canonical, "canonical must not be null");
            acceptedAnswers = List.copyOf(Objects.requireNonNull(acceptedAnswers, "acceptedAnswers must not be null"));
            alternativeAnswers = List.copyOf(
                    Objects.requireNonNull(alternativeAnswers, "alternativeAnswers must not be null")
            );
        }
    }

    /**
     * Khởi tạo bộ chấm đáp án với bộ chuẩn hóa đồng nhất (không chuyển đổi Romaji).
     */
    public ConjugationAnswerChecker() {
        this(new Conjugator(), ReadingNormalizer.identity());
    }

    /**
     * Khởi tạo bộ chấm đáp án với {@link ReadingNormalizer} được tiêm từ tầng ứng dụng.
     *
     * @param readingNormalizer bộ chuyển đổi Romaji/Kana sang Hiragana (nếu null dùng bản đồng nhất)
     */
    public ConjugationAnswerChecker(ReadingNormalizer readingNormalizer) {
        this(new Conjugator(), readingNormalizer);
    }

    /**
     * Khởi tạo bộ chấm đáp án với {@link Conjugator} và {@link ReadingNormalizer} tùy chỉnh.
     *
     * @param conjugator bộ máy chia thể
     * @param readingNormalizer bộ chuyển đổi Romaji/Kana sang Hiragana (nếu null dùng bản đồng nhất)
     */
    public ConjugationAnswerChecker(Conjugator conjugator, ReadingNormalizer readingNormalizer) {
        this.conjugator = Objects.requireNonNull(conjugator, "conjugator must not be null");
        this.readingNormalizer = readingNormalizer == null ? ReadingNormalizer.identity() : readingNormalizer;
    }

    /**
     * Trả về danh sách bất biến toàn bộ đáp án được chấp nhận (chuẩn và phương án phụ)
     * ở cả dạng mặt chữ có Kanji lẫn dạng đọc Hiragana.
     *
     * @param target từ mục tiêu thể từ điển
     * @param form thể chia yêu cầu
     * @return danh sách chuỗi đáp án hợp lệ theo thứ tự ưu tiên, không trùng lặp
     */
    public List<String> acceptedAnswers(ConjugationTarget target, ConjugationForm form) {
        return acceptedAnswers(target, form, false);
    }

    /**
     * Trả về danh sách bất biến toàn bộ đáp án được chấp nhận cho thể chia đã chọn.
     *
     * @param target từ mục tiêu thể từ điển
     * @param form thể chia yêu cầu
     * @param kanaOnly nếu true chỉ chấp nhận các đáp án Kana (cách đọc Hiragana)
     * @return danh sách chuỗi đáp án hợp lệ theo thứ tự ưu tiên, không trùng lặp
     */
    public List<String> acceptedAnswers(ConjugationTarget target, ConjugationForm form, boolean kanaOnly) {
        ConjugationResult canonical = conjugator.conjugate(target, form);
        List<Variant> alternatives = buildAlternatives(target, form);
        return flattenAccepted(canonical, alternatives, kanaOnly);
    }

    /**
     * Trả về danh sách các đáp án phụ ngoài đáp án chuẩn (cả dạng mặt chữ lẫn Kana).
     *
     * @param target từ mục tiêu thể từ điển
     * @param form thể chia yêu cầu
     * @return danh sách đáp án phụ không bao gồm chuỗi đã nằm trong đáp án chuẩn
     */
    public List<String> alternativeAnswers(ConjugationTarget target, ConjugationForm form) {
        return alternativeAnswers(target, form, false);
    }

    /**
     * Trả về danh sách các đáp án phụ ngoài đáp án chuẩn theo chế độ chữ viết đã chọn.
     *
     * @param target từ mục tiêu thể từ điển
     * @param form thể chia yêu cầu
     * @param kanaOnly nếu true chỉ trả về đáp án phụ ở dạng Kana
     * @return danh sách đáp án phụ không trùng với đáp án chuẩn
     */
    public List<String> alternativeAnswers(ConjugationTarget target, ConjugationForm form, boolean kanaOnly) {
        ConjugationResult canonical = conjugator.conjugate(target, form);
        List<Variant> alternatives = buildAlternatives(target, form);
        return flattenAlternatives(canonical, alternatives, kanaOnly);
    }

    /**
     * Kiểm tra nhanh câu trả lời của người học ở chế độ chấp nhận cả Kanji và Kana.
     *
     * @param target từ mục tiêu thể từ điển
     * @param form thể chia yêu cầu
     * @param userInput chuỗi người học nhập
     * @param allowRomaji true để bật dung sai chuyển đổi Romaji sang Kana qua {@link ReadingNormalizer}
     * @return true nếu câu trả lời được chấp nhận
     */
    public boolean isCorrect(
            ConjugationTarget target,
            ConjugationForm form,
            String userInput,
            boolean allowRomaji
    ) {
        return check(target, form, userInput, allowRomaji, false).correct();
    }

    /**
     * Chấm chi tiết câu trả lời của người học ở chế độ chấp nhận cả Kanji và Kana.
     *
     * @param target từ mục tiêu thể từ điển
     * @param form thể chia yêu cầu
     * @param userInput chuỗi người học nhập
     * @param allowRomaji true để bật dung sai chuyển đổi Romaji sang Kana
     * @return kết quả chấm chi tiết {@link CheckResult}
     */
    public CheckResult check(
            ConjugationTarget target,
            ConjugationForm form,
            String userInput,
            boolean allowRomaji
    ) {
        return check(target, form, userInput, allowRomaji, false);
    }

    /**
     * Chấm chi tiết câu trả lời của người học với đầy đủ tùy chọn Romaji và chế độ Kana thuần.
     *
     * @param target từ mục tiêu thể từ điển
     * @param form thể chia yêu cầu
     * @param userInput chuỗi người học nhập
     * @param allowRomaji true để bật dung sai chuyển đổi Romaji sang Kana
     * @param kanaOnly true nếu chỉ chấp nhận đáp án dạng Kana (từ chối dạng chứa Kanji)
     * @return kết quả chấm chi tiết {@link CheckResult}
     */
    public CheckResult check(
            ConjugationTarget target,
            ConjugationForm form,
            String userInput,
            boolean allowRomaji,
            boolean kanaOnly
    ) {
        ConjugationResult canonical = conjugator.conjugate(target, form);
        List<Variant> alternatives = buildAlternatives(target, form);
        List<String> canonicalCandidates = collectCanonicalCandidates(canonical, kanaOnly);
        List<String> accepted = flattenAccepted(canonical, alternatives, kanaOnly);
        List<String> alternativeList = flattenAlternatives(canonical, alternatives, kanaOnly);

        String trimmed = stripAllUnicodeWhitespace(toNfc(userInput));
        if (trimmed.isEmpty()) {
            return new CheckResult(false, false, null, canonical, accepted, alternativeList);
        }

        // Lượt 1: so khớp chính xác tuyệt đối với đáp án chuẩn
        for (String expected : canonicalCandidates) {
            if (trimmed.equals(toNfc(expected))) {
                return new CheckResult(true, true, expected, canonical, accepted, alternativeList);
            }
        }

        // Lượt 2: so khớp đáp án chuẩn sau khi áp dụng chuyển đổi Romaji (nếu bật) và tương đương Kana
        String normalizedInput = normalizeInput(trimmed, allowRomaji);
        for (String expected : canonicalCandidates) {
            if (normalizedInput.equals(normalizeExpected(expected))) {
                return new CheckResult(true, true, expected, canonical, accepted, alternativeList);
            }
        }

        // Lượt 3: so khớp chính xác với các phương án phụ được tài liệu hóa
        for (String expected : alternativeList) {
            if (trimmed.equals(toNfc(expected))) {
                return new CheckResult(true, false, expected, canonical, accepted, alternativeList);
            }
        }

        // Lượt 4: so khớp phương án phụ sau khi chuẩn hóa Romaji và Kana
        for (String expected : alternativeList) {
            if (normalizedInput.equals(normalizeExpected(expected))) {
                return new CheckResult(true, false, expected, canonical, accepted, alternativeList);
            }
        }

        return new CheckResult(false, false, null, canonical, accepted, alternativeList);
    }

    private List<Variant> buildAlternatives(ConjugationTarget target, ConjugationForm form) {
        List<Variant> variants = new ArrayList<>();
        String term = target.term();
        String reading = target.reading();

        switch (target.wordClass()) {
            case GODAN -> {
                GodanEnding ending = Conjugator.requireValidGodanEnding(term, reading);
                // Bị động sai khiến rút gọn (〜される) chỉ hợp lệ cho động từ Ngũ đoạn không kết thúc bằng す
                if (form == ConjugationForm.CAUSATIVE_PASSIVE && ending != GodanEnding.SU) {
                    String stemT = term.substring(0, term.length() - 1);
                    String stemR = reading.substring(0, reading.length() - 1);
                    String suffix = ending.aRow() + "される";
                    variants.add(new Variant(stemT + suffix, stemR + suffix));
                }
            }
            case ICHIDAN -> {
                String stemT = term.substring(0, term.length() - 1);
                String stemR = reading.substring(0, reading.length() - 1);
                if (form == ConjugationForm.POTENTIAL) {
                    // Chấp nhận dạng lược ら (ら抜き: 〜れる) làm phương án phụ, không bao giờ sinh làm chuẩn
                    variants.add(new Variant(stemT + "れる", stemR + "れる"));
                } else if (form == ConjugationForm.IMPERATIVE && !Conjugator.isKureru(term, reading)) {
                    // Chấp nhận dạng mệnh lệnh văn viết 〜よ
                    variants.add(new Variant(stemT + "よ", stemR + "よ"));
                }
            }
            case SURU -> {
                String prefixT = term.substring(0, term.length() - 2);
                String prefixR = reading.substring(0, reading.length() - 2);
                if (form == ConjugationForm.POTENTIAL) {
                    // Chấp nhận cách viết chữ Hán 出来る bên cạnh できる
                    variants.add(new Variant(prefixT + "出来る", prefixR + "できる"));
                } else if (form == ConjugationForm.IMPERATIVE) {
                    // Chấp nhận dạng mệnh lệnh trang trọng せよ bên cạnh しろ
                    variants.add(new Variant(prefixT + "せよ", prefixR + "せよ"));
                }
            }
            case KURU -> {
                if (form == ConjugationForm.POTENTIAL) {
                    boolean usesKanjiStem = term.endsWith("来る");
                    String prefixT = term.substring(0, term.length() - 2);
                    String prefixR = reading.substring(0, reading.length() - 2);
                    // Chấp nhận dạng lược ら (来れる / これる) làm phương án phụ
                    String altSurface = prefixT + (usesKanjiStem ? "来れる" : "これる");
                    String altReading = prefixR + "これる";
                    variants.add(new Variant(altSurface, altReading));
                }
            }
            case I_ADJECTIVE -> {
                boolean iiException = Conjugator.isIiException(term, reading);
                if (form == ConjugationForm.POLITE_PRESENT && iiException && reading.endsWith("いい")) {
                    String altSurface = term.endsWith("いい")
                            ? term.substring(0, term.length() - 2) + "よいです"
                            : term + "です";
                    String altReading = reading.substring(0, reading.length() - 2) + "よいです";
                    variants.add(new Variant(altSurface, altReading));
                } else if (form == ConjugationForm.POLITE_NEGATIVE) {
                    String stemT = iiException
                            ? Conjugator.iiInflectedTermStem(term)
                            : term.substring(0, term.length() - 1);
                    String stemR = iiException
                            ? Conjugator.iiInflectedReadingStem(reading)
                            : reading.substring(0, reading.length() - 1);
                    // Chấp nhận dạng lịch sự trang trọng 〜くありません bên cạnh 〜くないです
                    variants.add(new Variant(stemT + "くありません", stemR + "くありません"));
                } else if (form == ConjugationForm.POLITE_PAST_NEGATIVE) {
                    String stemT = iiException
                            ? Conjugator.iiInflectedTermStem(term)
                            : term.substring(0, term.length() - 1);
                    String stemR = iiException
                            ? Conjugator.iiInflectedReadingStem(reading)
                            : reading.substring(0, reading.length() - 1);
                    // Chấp nhận dạng lịch sự trang trọng 〜くありませんでした bên cạnh 〜くなかったです
                    variants.add(new Variant(stemT + "くありませんでした", stemR + "くありませんでした"));
                }
            }
            case NA_ADJECTIVE -> {
                switch (form) {
                    case PLAIN_NEGATIVE -> variants.add(new Variant(term + "ではない", reading + "ではない"));
                    case PLAIN_PAST_NEGATIVE -> variants.add(new Variant(term + "ではなかった", reading + "ではなかった"));
                    case POLITE_NEGATIVE -> {
                        variants.add(new Variant(term + "じゃありません", reading + "じゃありません"));
                        variants.add(new Variant(term + "ではないです", reading + "ではないです"));
                        variants.add(new Variant(term + "ではありません", reading + "ではありません"));
                    }
                    case POLITE_PAST_NEGATIVE -> {
                        variants.add(new Variant(term + "じゃありませんでした", reading + "じゃありませんでした"));
                        variants.add(new Variant(term + "ではなかったです", reading + "ではなかったです"));
                        variants.add(new Variant(term + "ではありませんでした", reading + "ではありませんでした"));
                    }
                    case CONDITIONAL_BA -> {
                        variants.add(new Variant(term + "ならば", reading + "ならば"));
                        variants.add(new Variant(term + "であれば", reading + "であれば"));
                    }
                    default -> {
                        // Không có biến thể phụ nào khác cho thể này
                    }
                }
            }
        }
        return variants;
    }

    private static List<String> collectCanonicalCandidates(ConjugationResult canonical, boolean kanaOnly) {
        Set<String> set = new LinkedHashSet<>();
        if (!kanaOnly) {
            set.add(canonical.surface());
        }
        set.add(canonical.reading());
        return List.copyOf(set);
    }

    private static List<String> flattenAccepted(
            ConjugationResult canonical,
            List<Variant> alternatives,
            boolean kanaOnly
    ) {
        Set<String> accepted = new LinkedHashSet<>();
        if (!kanaOnly) {
            accepted.add(canonical.surface());
        }
        accepted.add(canonical.reading());
        for (Variant variant : alternatives) {
            if (!kanaOnly) {
                accepted.add(variant.surface());
            }
            accepted.add(variant.reading());
        }
        return List.copyOf(accepted);
    }

    private static List<String> flattenAlternatives(
            ConjugationResult canonical,
            List<Variant> alternatives,
            boolean kanaOnly
    ) {
        Set<String> canonicalSet = new LinkedHashSet<>(collectCanonicalCandidates(canonical, kanaOnly));
        Set<String> result = new LinkedHashSet<>();
        for (Variant variant : alternatives) {
            if (!kanaOnly && !canonicalSet.contains(variant.surface())) {
                result.add(variant.surface());
            }
            if (!canonicalSet.contains(variant.reading())) {
                result.add(variant.reading());
            }
        }
        return List.copyOf(result);
    }

    private String normalizeInput(String strippedNfc, boolean allowRomaji) {
        String current = strippedNfc;
        if (allowRomaji && containsAsciiLetter(current)) {
            String converted = readingNormalizer.normalizeToKana(current);
            if (converted != null && !converted.isBlank()) {
                current = stripAllUnicodeWhitespace(toNfc(converted));
            }
        }
        return katakanaToHiragana(current);
    }

    private static String normalizeExpected(String expected) {
        return katakanaToHiragana(stripAllUnicodeWhitespace(toNfc(expected)));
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

    private static String katakanaToHiragana(String input) {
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

    private static String stripAllUnicodeWhitespace(String input) {
        if (input == null || input.isEmpty()) {
            return "";
        }
        StringBuilder builder = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); i++) {
            char ch = input.charAt(i);
            if (!Character.isWhitespace(ch) && ch != '\u3000') {
                builder.append(ch);
            }
        }
        return builder.toString();
    }

    private static String toNfc(String input) {
        if (input == null) {
            return "";
        }
        return Normalizer.normalize(input, Normalizer.Form.NFC);
    }
}
