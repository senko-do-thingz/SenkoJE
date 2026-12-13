package com.senkoje.infrastructure.nlp;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Tiện ích chuyển đổi Romaji sang Hiragana/Katakana và chuẩn hóa khóa tìm kiếm
 * không phân biệt trường âm phục vụ tra cứu từ điển tiếng Nhật ngoại tuyến.
 */
public final class RomajiSearchNormalizer {

    private static final char CHOONPU = '\u30FC';
    private static final char SMALL_TSU = '\u3063';
    private static final char SYLLABIC_N = '\u3093';
    private static final int MAX_ROMAJI_TOKEN_LENGTH = 4;

    private static final Map<String, String> ROMAJI_TO_HIRAGANA = buildRomajiToHiraganaMap();
    private static final Map<String, String> HIRAGANA_TO_ROMAJI = buildHiraganaToRomajiMap();
    private static final Map<Character, Character> HIRAGANA_VOWEL_COLUMN = buildHiraganaVowelColumnMap();

    /**
     * Hồ sơ truy vấn tìm kiếm bất biến chứa kết quả nhận diện hệ chữ viết và
     * các khóa chuẩn hóa (chính xác và đã rút gọn trường âm) cho từ điển ngoại tuyến.
     *
     * @param rawTrimmed chuỗi truy vấn gốc đã cắt bỏ khoảng trắng hai đầu
     * @param containsKanji true nếu truy vấn chứa ít nhất một chữ Hán (Kanji)
     * @param containsKana true nếu truy vấn chứa ít nhất một ký tự Hiragana hoặc Katakana
     * @param romajiAsciiCandidate ứng viên chuỗi Romaji ASCII chữ thường (rỗng nếu có Kanji)
     * @param hiraganaCandidate ứng viên Hiragana tương ứng (rỗng nếu không phải Kana/Romaji hợp lệ)
     * @param katakanaCandidate ứng viên Katakana tương ứng (rỗng nếu không phải Kana/Romaji hợp lệ)
     * @param collapsedKanaKey khóa Hiragana đã rút gọn trường âm để khớp mở rộng
     * @param compactRomajiKey khóa Romaji ASCII gọn đã bỏ dấu trường âm và rút gọn nguyên âm dài
     */
    public record SearchQueryProfile(
            String rawTrimmed,
            boolean containsKanji,
            boolean containsKana,
            String romajiAsciiCandidate,
            String hiraganaCandidate,
            String katakanaCandidate,
            String collapsedKanaKey,
            String compactRomajiKey
    ) {

        /**
         * Kiểm tra hồ sơ truy vấn có rỗng hay không.
         *
         * @return true nếu truy vấn sau khi cắt khoảng trắng bị rỗng
         */
        public boolean isEmpty() {
            return rawTrimmed.isEmpty();
        }

        /**
         * Kiểm tra truy vấn gốc có chứa khoảng trắng ở giữa hay không.
         *
         * @return true nếu có ít nhất một ký tự khoảng trắng
         */
        public boolean containsWhitespace() {
            for (int i = 0; i < rawTrimmed.length(); i++) {
                if (Character.isWhitespace(rawTrimmed.charAt(i))) {
                    return true;
                }
            }
            return false;
        }

        /**
         * Kiểm tra truy vấn có phải ứng viên Romaji thuần ASCII (không chứa Kanji và Kana) hay không.
         *
         * @return true nếu có thể xử lý như truy vấn Romaji thuần
         */
        public boolean isPureRomajiCandidate() {
            return !containsKanji && !containsKana && !hiraganaCandidate.isEmpty();
        }
    }

    private RomajiSearchNormalizer() {
    }

    /**
     * Chuyển đổi chuỗi Romaji (hỗ trợ Hepburn, Kunrei-shiki, Wapuro và dấu trường âm macron)
     * hoặc chuỗi Katakana sang Hiragana. Các ký tự không nhận diện được giữ nguyên an toàn.
     *
     * @param input chuỗi đầu vào cần chuyển đổi
     * @return chuỗi Hiragana tương ứng (hoặc chuỗi rỗng nếu đầu vào null hoặc rỗng)
     */
    public static String toHiragana(String input) {
        if (input == null || input.isEmpty()) {
            return "";
        }

        String prepared = normalizeMacronsAndKatakana(input);
        StringBuilder result = new StringBuilder(prepared.length());
        int length = prepared.length();
        int i = 0;

        while (i < length) {
            char current = prepared.charAt(i);

            // Chuyển dấu nối ASCII sau nguyên âm thành dấu trường âm tiếng Nhật (ー)
            if (current == '-') {
                if (i > 0 && isLatinVowel(prepared.charAt(i - 1))) {
                    result.append(CHOONPU);
                }
                i++;
                continue;
            }

            // Bỏ qua dấu nháy đơn phân tách âm tiết (ví dụ: shin'ai -> しんあい)
            if (current == '\'') {
                i++;
                continue;
            }

            // Giữ nguyên các ký tự không phải chữ cái Latin ASCII (Hiragana, Kanji, khoảng trắng, dấu câu)
            if (!isAsciiLowerLetter(current)) {
                result.append(current);
                i++;
                continue;
            }

            // Xử lý tổ hợp sokuon đặc biệt "tch" (ví dụ: matcha -> まっちゃ)
            if (current == 't' && i + 2 < length
                    && prepared.charAt(i + 1) == 'c'
                    && prepared.charAt(i + 2) == 'h') {
                result.append(SMALL_TSU);
                i++;
                continue;
            }

            // Xử lý âm mũi "m" đồng hóa trước b, p, m (ví dụ: shimbun -> しんぶん, sempai -> せんぱい)
            if (current == 'm' && i + 1 < length) {
                char next = prepared.charAt(i + 1);
                if (next == 'b' || next == 'p' || next == 'm') {
                    result.append(SYLLABIC_N);
                    i++;
                    continue;
                }
            }

            // Xử lý phụ âm kép tạo sokuon (ví dụ: kk, tt, ss, pp -> っ + phụ âm tiếp theo)
            if (i + 1 < length && current == prepared.charAt(i + 1) && isSokuonConsonant(current)) {
                result.append(SMALL_TSU);
                i++;
                continue;
            }

            // Xử lý âm mũi "n" trước dấu nháy, cuối từ, hoặc trước phụ âm không ghép với n
            if (current == 'n') {
                if (i + 1 >= length) {
                    result.append(SYLLABIC_N);
                    i++;
                    continue;
                }
                char next = prepared.charAt(i + 1);
                if (next == '\'' || next == '-') {
                    result.append(SYLLABIC_N);
                    i += 2;
                    continue;
                }
                if (next == 'n') {
                    // Nếu sau "nn" là nguyên âm hoặc "y" (như konnichiwa, minna), chỉ tiêu thụ 1 chữ n
                    if (i + 2 < length && (isLatinVowel(prepared.charAt(i + 2)) || prepared.charAt(i + 2) == 'y')) {
                        result.append(SYLLABIC_N);
                        i++;
                    } else {
                        result.append(SYLLABIC_N);
                        i += 2;
                    }
                    continue;
                }
                if (!isLatinVowel(next) && next != 'y') {
                    result.append(SYLLABIC_N);
                    i++;
                    continue;
                }
            }

            // Khớp tham lam theo độ dài giảm dần từ 4 đến 1 ký tự
            String matchedKana = null;
            int matchedLen = 0;
            int maxLen = Math.min(MAX_ROMAJI_TOKEN_LENGTH, length - i);
            for (int len = maxLen; len >= 1; len--) {
                String candidate = prepared.substring(i, i + len);
                String kana = ROMAJI_TO_HIRAGANA.get(candidate);
                if (kana != null) {
                    matchedKana = kana;
                    matchedLen = len;
                    break;
                }
            }

            if (matchedKana != null) {
                result.append(matchedKana);
                i += matchedLen;
            } else {
                // Giữ nguyên ký tự Latin không khớp được để không làm mất dữ liệu truy vấn
                result.append(current);
                i++;
            }
        }

        return result.toString();
    }

    /**
     * Chuyển đổi chuỗi Romaji hoặc Hiragana sang Katakana bằng cách tái sử dụng {@link KanaConverter}.
     *
     * @param input chuỗi đầu vào cần chuyển đổi
     * @return chuỗi Katakana tương ứng (hoặc chuỗi rỗng nếu đầu vào null hoặc rỗng)
     */
    public static String toKatakana(String input) {
        if (input == null || input.isEmpty()) {
            return "";
        }
        String hiragana = toHiragana(input);
        return KanaConverter.hiraganaToKatakana(hiragana);
    }

    /**
     * Rút gọn trường âm trong chuỗi Kana (Hiragana hoặc Katakana) về khóa Hiragana chuẩn hóa
     * không phân biệt trường âm trên toàn bộ 5 hàng nguyên âm a, i, u, e, o.
     *
     * @param input chuỗi Kana cần rút gọn trường âm
     * @return khóa Hiragana đã rút gọn trường âm (hoặc chuỗi rỗng nếu đầu vào null hoặc trống)
     */
    public static String collapseLongVowelsKana(String input) {
        if (input == null || input.isBlank()) {
            return "";
        }

        String hiragana = KanaConverter.katakanaToHiragana(input.trim());
        StringBuilder result = new StringBuilder(hiragana.length());
        char lastVowel = '\0';

        for (int i = 0; i < hiragana.length(); i++) {
            char ch = hiragana.charAt(i);

            // Loại bỏ dấu trường âm Katakana, khoảng trắng và dấu nối trong khóa tìm kiếm
            if (ch == CHOONPU || Character.isWhitespace(ch) || ch == '-' || ch == '\'') {
                continue;
            }

            // Kiểm tra ký tự hiện tại có kéo dài nguyên âm của ký tự trước đó hay không
            if (isKanaLongVowelExtender(lastVowel, ch)) {
                continue;
            }

            result.append(ch);
            lastVowel = HIRAGANA_VOWEL_COLUMN.getOrDefault(ch, '\0');
        }

        return result.toString();
    }

    /**
     * Rút gọn trường âm trực tiếp trên chuỗi Romaji (bỏ dấu macron, khoảng trắng, dấu gạch nối
     * và gom các tổ hợp nguyên âm dài như ou/oo/oh, aa, ii, uu, ee/ei).
     *
     * @param input chuỗi Romaji cần rút gọn
     * @return chuỗi Romaji ASCII chữ thường đã rút gọn trường âm
     */
    public static String collapseLongVowelsRomaji(String input) {
        if (input == null || input.isBlank()) {
            return "";
        }

        String stripped = stripMacronsToShortAscii(input.toLowerCase(Locale.ROOT));
        StringBuilder cleaned = new StringBuilder(stripped.length());
        for (int i = 0; i < stripped.length(); i++) {
            char ch = stripped.charAt(i);
            if (isAsciiLowerLetter(ch) || (ch >= '0' && ch <= '9')) {
                cleaned.append(ch);
            }
        }

        StringBuilder result = new StringBuilder(cleaned.length());
        int length = cleaned.length();
        int i = 0;
        while (i < length) {
            char ch = cleaned.charAt(i);
            result.append(ch);
            i++;

            if (isLatinVowel(ch)) {
                // Bỏ qua toàn bộ chuỗi kéo dài nguyên âm đứng ngay sau nguyên âm gốc
                while (i < length) {
                    char next = cleaned.charAt(i);
                    if (ch == 'a' && next == 'a') {
                        i++;
                    } else if (ch == 'i' && next == 'i') {
                        i++;
                    } else if (ch == 'u' && next == 'u') {
                        i++;
                    } else if (ch == 'e' && (next == 'e' || next == 'i')) {
                        i++;
                    } else if (ch == 'o' && (next == 'o' || next == 'u')) {
                        i++;
                    } else if (ch == 'o' && next == 'h'
                            && (i + 1 >= length || !isLatinVowel(cleaned.charAt(i + 1)))) {
                        // Chỉ rút gọn "oh" khi chữ h không mở đầu một âm tiết mới (như ohayo)
                        i++;
                    } else {
                        break;
                    }
                }
            }
        }

        return result.toString();
    }

    /**
     * Tạo khóa Romaji ASCII gọn, chữ thường, đã bỏ dấu trường âm và chuẩn hóa biến thể
     * Hepburn/Kunrei-shiki từ cả đầu vào Kana lẫn Romaji (ví dụ: とうきょう, tōkyō, toukyou -> tokyo).
     *
     * @param input chuỗi Kana hoặc Romaji đầu vào
     * @return khóa Romaji ASCII gọn (hoặc chuỗi rỗng nếu đầu vào null, trống hoặc chứa Kanji)
     */
    public static String toNormalizedCompactRomajiKey(String input) {
        if (input == null || input.isBlank()) {
            return "";
        }
        String trimmed = input.trim();
        if (KanaConverter.containsKanji(trimmed)) {
            return "";
        }

        String hiragana = toHiragana(trimmed);
        if (isPureKanaIgnoringSeparators(hiragana)) {
            String collapsedKana = collapseLongVowelsKana(hiragana);
            String romaji = hiraganaToRomaji(collapsedKana);
            return collapseLongVowelsRomaji(romaji);
        }

        return collapseLongVowelsRomaji(trimmed);
    }

    /**
     * Phân tích truy vấn tìm kiếm thô của người dùng, nhận diện hệ chữ viết và sinh đầy đủ
     * ứng viên Hiragana/Katakana cùng các khóa đã rút gọn trường âm cho bộ máy từ điển.
     *
     * @param rawQuery chuỗi truy vấn thô từ thanh tìm kiếm
     * @return hồ sơ truy vấn bất biến {@link SearchQueryProfile}
     */
    public static SearchQueryProfile buildSearchProfile(String rawQuery) {
        if (rawQuery == null || rawQuery.isBlank()) {
            return new SearchQueryProfile("", false, false, "", "", "", "", "");
        }

        String rawTrimmed = rawQuery.trim();
        boolean containsKanji = KanaConverter.containsKanji(rawTrimmed);
        boolean containsKana = containsAnyKana(rawTrimmed);

        if (containsKanji) {
            return new SearchQueryProfile(rawTrimmed, true, containsKana, "", "", "", "", "");
        }

        if (containsKana) {
            String hiragana = toHiragana(rawTrimmed);
            if (isPureKanaIgnoringSeparators(hiragana)) {
                String katakana = KanaConverter.hiraganaToKatakana(hiragana);
                String collapsedKana = collapseLongVowelsKana(hiragana);
                String romajiCandidate = hiraganaToRomaji(hiragana);
                String compactRomaji = collapseLongVowelsRomaji(hiraganaToRomaji(collapsedKana));
                return new SearchQueryProfile(
                        rawTrimmed,
                        false,
                        true,
                        romajiCandidate,
                        hiragana,
                        katakana,
                        collapsedKana,
                        compactRomaji
                );
            }
            return new SearchQueryProfile(rawTrimmed, false, true, "", "", "", "", "");
        }

        // Trường hợp truy vấn không chứa Kanji và Kana (Romaji ASCII hoặc từ khóa nghĩa tiếng Anh/Việt)
        String romajiAsciiCandidate = expandMacronsToRomajiAscii(rawTrimmed);
        String convertedHiragana = toHiragana(rawTrimmed);
        if (isPureKanaIgnoringSeparators(convertedHiragana)) {
            String katakana = KanaConverter.hiraganaToKatakana(convertedHiragana);
            String collapsedKana = collapseLongVowelsKana(convertedHiragana);
            String compactRomaji = collapseLongVowelsRomaji(hiraganaToRomaji(collapsedKana));
            return new SearchQueryProfile(
                    rawTrimmed,
                    false,
                    false,
                    romajiAsciiCandidate,
                    convertedHiragana,
                    katakana,
                    collapsedKana,
                    compactRomaji
            );
        }

        String compactRomaji = collapseLongVowelsRomaji(rawTrimmed);
        return new SearchQueryProfile(
                rawTrimmed,
                false,
                false,
                romajiAsciiCandidate,
                "",
                "",
                "",
                compactRomaji
        );
    }

    /**
     * Chuyển đổi chuỗi Hiragana sang Romaji chuẩn Hepburn (phục vụ sinh khóa tìm kiếm nhất quán).
     *
     * @param hiragana chuỗi Hiragana cần chuyển sang Romaji
     * @return chuỗi Romaji chữ thường
     */
    static String hiraganaToRomaji(String hiragana) {
        if (hiragana == null || hiragana.isEmpty()) {
            return "";
        }

        StringBuilder result = new StringBuilder(hiragana.length() * 2);
        int length = hiragana.length();
        int i = 0;

        while (i < length) {
            char current = hiragana.charAt(i);

            if (Character.isWhitespace(current) || current == '-' || current == '\'') {
                i++;
                continue;
            }

            // Chuyển dấu trường âm (ー) bằng cách lặp lại nguyên âm cuối vừa ghi
            if (current == CHOONPU) {
                if (!result.isEmpty()) {
                    char last = result.charAt(result.length() - 1);
                    if (isLatinVowel(last)) {
                        result.append(last);
                    }
                }
                i++;
                continue;
            }

            // Xử lý âm ngắt (っ) bằng cách gấp đôi phụ âm đầu của âm tiết kế tiếp
            if (current == SMALL_TSU) {
                if (i + 1 < length) {
                    String nextRomaji = lookupNextHiraganaRomaji(hiragana, i + 1);
                    if (nextRomaji != null && !nextRomaji.isEmpty()) {
                        if (nextRomaji.startsWith("ch")) {
                            result.append('t');
                        } else if (!isLatinVowel(nextRomaji.charAt(0))) {
                            result.append(nextRomaji.charAt(0));
                        }
                    }
                }
                i++;
                continue;
            }

            // Ưu tiên khớp âm ghép 2 ký tự (như きょ, しゃ, ちゃ, ふぁ, てぃ)
            if (i + 1 < length) {
                String pair = hiragana.substring(i, i + 2);
                String mappedPair = HIRAGANA_TO_ROMAJI.get(pair);
                if (mappedPair != null) {
                    result.append(mappedPair);
                    i += 2;
                    continue;
                }
            }

            String single = HIRAGANA_TO_ROMAJI.get(String.valueOf(current));
            if (single != null) {
                result.append(single);
            } else if (isAsciiLowerLetter(current) || (current >= '0' && current <= '9')) {
                result.append(current);
            }
            i++;
        }

        return result.toString();
    }

    private static String lookupNextHiraganaRomaji(String hiragana, int index) {
        if (index + 1 < hiragana.length()) {
            String pair = hiragana.substring(index, index + 2);
            String mappedPair = HIRAGANA_TO_ROMAJI.get(pair);
            if (mappedPair != null) {
                return mappedPair;
            }
        }
        return HIRAGANA_TO_ROMAJI.get(String.valueOf(hiragana.charAt(index)));
    }

    private static boolean isKanaLongVowelExtender(char lastVowel, char currentKana) {
        if (lastVowel == '\0') {
            return false;
        }
        return switch (lastVowel) {
            case 'a' -> currentKana == 'あ';
            case 'i' -> currentKana == 'い';
            case 'u' -> currentKana == 'う';
            case 'e' -> currentKana == 'え' || currentKana == 'い';
            case 'o' -> currentKana == 'お' || currentKana == 'う';
            default -> false;
        };
    }

    private static String normalizeMacronsAndKatakana(String input) {
        String hiraganaBase = KanaConverter.katakanaToHiragana(input);
        String lower = hiraganaBase.toLowerCase(Locale.ROOT);
        StringBuilder builder = new StringBuilder(lower.length() + 4);
        for (int i = 0; i < lower.length(); i++) {
            char ch = lower.charAt(i);
            switch (ch) {
                case '\u0101', '\u00E2' -> builder.append("aa");
                case '\u012B', '\u00EE' -> builder.append("ii");
                case '\u016B', '\u00FB' -> builder.append("uu");
                case '\u0113', '\u00EA' -> builder.append("ee");
                case '\u014D', '\u00F4' -> builder.append("ou");
                default -> builder.append(ch);
            }
        }
        return builder.toString();
    }

    private static String expandMacronsToRomajiAscii(String input) {
        String lower = input.toLowerCase(Locale.ROOT);
        StringBuilder builder = new StringBuilder(lower.length() + 4);
        for (int i = 0; i < lower.length(); i++) {
            char ch = lower.charAt(i);
            switch (ch) {
                case '\u0101', '\u00E2' -> builder.append("aa");
                case '\u012B', '\u00EE' -> builder.append("ii");
                case '\u016B', '\u00FB' -> builder.append("uu");
                case '\u0113', '\u00EA' -> builder.append("ee");
                case '\u014D', '\u00F4' -> builder.append("ou");
                default -> {
                    if (isAsciiLowerLetter(ch) || (ch >= '0' && ch <= '9')
                            || ch == ' ' || ch == '-' || ch == '\'') {
                        builder.append(ch);
                    }
                }
            }
        }
        return builder.toString().trim();
    }

    private static String stripMacronsToShortAscii(String lowerInput) {
        StringBuilder builder = new StringBuilder(lowerInput.length());
        for (int i = 0; i < lowerInput.length(); i++) {
            char ch = lowerInput.charAt(i);
            switch (ch) {
                case '\u0101', '\u00E2' -> builder.append('a');
                case '\u012B', '\u00EE' -> builder.append('i');
                case '\u016B', '\u00FB' -> builder.append('u');
                case '\u0113', '\u00EA' -> builder.append('e');
                case '\u014D', '\u00F4' -> builder.append('o');
                default -> builder.append(ch);
            }
        }
        return builder.toString();
    }

    private static boolean containsAnyKana(String text) {
        for (int i = 0; i < text.length(); i++) {
            if (KanaConverter.isKana(text.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    private static boolean isPureKanaIgnoringSeparators(String text) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        boolean hasKana = false;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (Character.isWhitespace(ch) || ch == '-' || ch == '\'') {
                continue;
            }
            if (KanaConverter.isKana(ch)) {
                hasKana = true;
            } else {
                return false;
            }
        }
        return hasKana;
    }

    private static boolean isAsciiLowerLetter(char ch) {
        return ch >= 'a' && ch <= 'z';
    }

    private static boolean isLatinVowel(char ch) {
        return ch == 'a' || ch == 'i' || ch == 'u' || ch == 'e' || ch == 'o';
    }

    private static boolean isSokuonConsonant(char ch) {
        return isAsciiLowerLetter(ch)
                && !isLatinVowel(ch)
                && ch != 'n'
                && ch != 'm'
                && ch != 'l'
                && ch != 'x';
    }

    private static Map<String, String> buildRomajiToHiraganaMap() {
        Map<String, String> map = new HashMap<>(256);

        // Nguyên âm cơ bản
        map.put("a", "あ");
        map.put("i", "い");
        map.put("u", "う");
        map.put("e", "え");
        map.put("o", "お");

        // Hàng K và G
        map.put("ka", "か");
        map.put("ki", "き");
        map.put("ku", "く");
        map.put("ke", "け");
        map.put("ko", "こ");
        map.put("ga", "が");
        map.put("gi", "ぎ");
        map.put("gu", "ぐ");
        map.put("ge", "げ");
        map.put("go", "ご");

        // Hàng S và Z (hỗ trợ cả Hepburn và Kunrei-shiki)
        map.put("sa", "さ");
        map.put("shi", "し");
        map.put("si", "し");
        map.put("su", "す");
        map.put("se", "せ");
        map.put("so", "そ");
        map.put("za", "ざ");
        map.put("ji", "じ");
        map.put("zi", "じ");
        map.put("zu", "ず");
        map.put("ze", "ぜ");
        map.put("zo", "ぞ");

        // Hàng T và D (hỗ trợ cả Hepburn và Kunrei-shiki)
        map.put("ta", "た");
        map.put("chi", "ち");
        map.put("ti", "ち");
        map.put("tsu", "つ");
        map.put("tu", "つ");
        map.put("te", "て");
        map.put("to", "と");
        map.put("da", "だ");
        map.put("di", "ぢ");
        map.put("du", "づ");
        map.put("de", "で");
        map.put("do", "ど");

        // Hàng N
        map.put("na", "な");
        map.put("ni", "に");
        map.put("nu", "ぬ");
        map.put("ne", "ね");
        map.put("no", "の");

        // Hàng H, B, P
        map.put("ha", "は");
        map.put("hi", "ひ");
        map.put("fu", "ふ");
        map.put("hu", "ふ");
        map.put("he", "へ");
        map.put("ho", "ほ");
        map.put("ba", "ば");
        map.put("bi", "び");
        map.put("bu", "ぶ");
        map.put("be", "べ");
        map.put("bo", "ぼ");
        map.put("pa", "ぱ");
        map.put("pi", "ぴ");
        map.put("pu", "ぷ");
        map.put("pe", "ぺ");
        map.put("po", "ぽ");

        // Hàng M, Y, R, W
        map.put("ma", "ま");
        map.put("mi", "み");
        map.put("mu", "む");
        map.put("me", "め");
        map.put("mo", "も");
        map.put("ya", "や");
        map.put("yu", "ゆ");
        map.put("yo", "よ");
        map.put("ra", "ら");
        map.put("ri", "り");
        map.put("ru", "る");
        map.put("re", "れ");
        map.put("ro", "ろ");
        map.put("wa", "わ");
        map.put("wo", "を");

        // Âm ghép Yoon (Hepburn và Kunrei-shiki)
        map.put("kya", "きゃ");
        map.put("kyu", "きゅ");
        map.put("kyo", "きょ");
        map.put("gya", "ぎゃ");
        map.put("gyu", "ぎゅ");
        map.put("gyo", "ぎょ");
        map.put("sha", "しゃ");
        map.put("shu", "しゅ");
        map.put("sho", "しょ");
        map.put("sya", "しゃ");
        map.put("syu", "しゅ");
        map.put("syo", "しょ");
        map.put("ja", "じゃ");
        map.put("ju", "じゅ");
        map.put("jo", "じょ");
        map.put("jya", "じゃ");
        map.put("jyu", "じゅ");
        map.put("jyo", "じょ");
        map.put("zya", "じゃ");
        map.put("zyu", "じゅ");
        map.put("zyo", "じょ");
        map.put("cha", "ちゃ");
        map.put("chu", "ちゅ");
        map.put("cho", "ちょ");
        map.put("tya", "ちゃ");
        map.put("tyu", "ちゅ");
        map.put("tyo", "ちょ");
        map.put("cya", "ちゃ");
        map.put("cyu", "ちゅ");
        map.put("cyo", "ちょ");
        map.put("dya", "ぢゃ");
        map.put("dyu", "ぢゅ");
        map.put("dyo", "ぢょ");
        map.put("nya", "にゃ");
        map.put("nyu", "にゅ");
        map.put("nyo", "にょ");
        map.put("hya", "ひゃ");
        map.put("hyu", "ひゅ");
        map.put("hyo", "ひょ");
        map.put("bya", "びゃ");
        map.put("byu", "びゅ");
        map.put("byo", "びょ");
        map.put("pya", "ぴゃ");
        map.put("pyu", "ぴゅ");
        map.put("pyo", "ぴょ");
        map.put("mya", "みゃ");
        map.put("myu", "みゅ");
        map.put("myo", "みょ");
        map.put("rya", "りゃ");
        map.put("ryu", "りゅ");
        map.put("ryo", "りょ");

        // Tổ hợp mở rộng cho từ ngoại lai Katakana
        map.put("fa", "ふぁ");
        map.put("fi", "ふぃ");
        map.put("fe", "ふぇ");
        map.put("fo", "ふぉ");
        map.put("fyu", "ふゅ");
        map.put("va", "ゔぁ");
        map.put("vi", "ゔぃ");
        map.put("vu", "ゔ");
        map.put("ve", "ゔぇ");
        map.put("vo", "ゔぉ");
        map.put("wi", "うぃ");
        map.put("we", "うぇ");
        map.put("wha", "うぁ");
        map.put("whi", "うぃ");
        map.put("whe", "うぇ");
        map.put("who", "うぉ");
        map.put("she", "しぇ");
        map.put("sye", "しぇ");
        map.put("che", "ちぇ");
        map.put("tye", "ちぇ");
        map.put("cye", "ちぇ");
        map.put("je", "じぇ");
        map.put("jye", "じぇ");
        map.put("zye", "じぇ");
        map.put("thi", "てぃ");
        map.put("thu", "てゅ");
        map.put("dhi", "でぃ");
        map.put("dhu", "でゅ");
        map.put("twu", "とぅ");
        map.put("dwu", "どぅ");
        map.put("tsa", "つぁ");
        map.put("tsi", "つぃ");
        map.put("tse", "つぇ");
        map.put("tso", "つぉ");

        // Ký tự Kana nhỏ kiểu Wapuro (l/x)
        map.put("la", "ぁ");
        map.put("li", "ぃ");
        map.put("lu", "ぅ");
        map.put("le", "ぇ");
        map.put("lo", "ぉ");
        map.put("xa", "ぁ");
        map.put("xi", "ぃ");
        map.put("xu", "ぅ");
        map.put("xe", "ぇ");
        map.put("xo", "ぉ");
        map.put("lya", "ゃ");
        map.put("lyu", "ゅ");
        map.put("lyo", "ょ");
        map.put("xya", "ゃ");
        map.put("xyu", "ゅ");
        map.put("xyo", "ょ");
        map.put("ltsu", "っ");
        map.put("ltu", "っ");
        map.put("xtsu", "っ");
        map.put("xtu", "っ");
        map.put("lwa", "ゎ");
        map.put("xwa", "ゎ");

        return Map.copyOf(map);
    }

    private static Map<String, String> buildHiraganaToRomajiMap() {
        Map<String, String> map = new HashMap<>(256);

        // Nguyên âm và ký tự đơn cơ bản theo chuẩn Hepburn
        map.put("あ", "a");
        map.put("い", "i");
        map.put("う", "u");
        map.put("え", "e");
        map.put("お", "o");
        map.put("か", "ka");
        map.put("き", "ki");
        map.put("く", "ku");
        map.put("け", "ke");
        map.put("こ", "ko");
        map.put("が", "ga");
        map.put("ぎ", "gi");
        map.put("ぐ", "gu");
        map.put("げ", "ge");
        map.put("ご", "go");
        map.put("さ", "sa");
        map.put("し", "shi");
        map.put("す", "su");
        map.put("せ", "se");
        map.put("そ", "so");
        map.put("ざ", "za");
        map.put("じ", "ji");
        map.put("ず", "zu");
        map.put("ぜ", "ze");
        map.put("ぞ", "zo");
        map.put("た", "ta");
        map.put("ち", "chi");
        map.put("つ", "tsu");
        map.put("て", "te");
        map.put("と", "to");
        map.put("だ", "da");
        map.put("ぢ", "di");
        map.put("づ", "du");
        map.put("で", "de");
        map.put("ど", "do");
        map.put("な", "na");
        map.put("に", "ni");
        map.put("ぬ", "nu");
        map.put("ね", "ne");
        map.put("の", "no");
        map.put("は", "ha");
        map.put("ひ", "hi");
        map.put("ふ", "fu");
        map.put("へ", "he");
        map.put("ほ", "ho");
        map.put("ば", "ba");
        map.put("び", "bi");
        map.put("ぶ", "bu");
        map.put("べ", "be");
        map.put("ぼ", "bo");
        map.put("ぱ", "pa");
        map.put("ぴ", "pi");
        map.put("ぷ", "pu");
        map.put("ぺ", "pe");
        map.put("ぽ", "po");
        map.put("ま", "ma");
        map.put("み", "mi");
        map.put("む", "mu");
        map.put("め", "me");
        map.put("も", "mo");
        map.put("や", "ya");
        map.put("ゆ", "yu");
        map.put("よ", "yo");
        map.put("ら", "ra");
        map.put("り", "ri");
        map.put("る", "ru");
        map.put("れ", "re");
        map.put("ろ", "ro");
        map.put("わ", "wa");
        map.put("を", "wo");
        map.put("ん", "n");
        map.put("ゔ", "vu");

        // Ký tự nhỏ đơn lẻ
        map.put("ぁ", "a");
        map.put("ぃ", "i");
        map.put("ぅ", "u");
        map.put("ぇ", "e");
        map.put("ぉ", "o");
        map.put("ゃ", "ya");
        map.put("ゅ", "yu");
        map.put("ょ", "yo");
        map.put("ゎ", "wa");

        // Âm ghép Yoon và tổ hợp Katakana phổ biến
        map.put("きゃ", "kya");
        map.put("きゅ", "kyu");
        map.put("きょ", "kyo");
        map.put("ぎゃ", "gya");
        map.put("ぎゅ", "gyu");
        map.put("ぎょ", "gyo");
        map.put("しゃ", "sha");
        map.put("しゅ", "shu");
        map.put("しょ", "sho");
        map.put("じゃ", "ja");
        map.put("じゅ", "ju");
        map.put("じょ", "jo");
        map.put("ちゃ", "cha");
        map.put("ちゅ", "chu");
        map.put("ちょ", "cho");
        map.put("ぢゃ", "dya");
        map.put("ぢゅ", "dyu");
        map.put("ぢょ", "dyo");
        map.put("にゃ", "nya");
        map.put("にゅ", "nyu");
        map.put("にょ", "nyo");
        map.put("ひゃ", "hya");
        map.put("ひゅ", "hyu");
        map.put("ひょ", "hyo");
        map.put("びゃ", "bya");
        map.put("びゅ", "byu");
        map.put("びょ", "byo");
        map.put("ぴゃ", "pya");
        map.put("ぴゅ", "pyu");
        map.put("ぴょ", "pyo");
        map.put("みゃ", "mya");
        map.put("みゅ", "myu");
        map.put("みょ", "myo");
        map.put("りゃ", "rya");
        map.put("りゅ", "ryu");
        map.put("りょ", "ryo");
        map.put("ふぁ", "fa");
        map.put("ふぃ", "fi");
        map.put("ふぇ", "fe");
        map.put("ふぉ", "fo");
        map.put("ふゅ", "fyu");
        map.put("ゔぁ", "va");
        map.put("ゔぃ", "vi");
        map.put("ゔぇ", "ve");
        map.put("ゔぉ", "vo");
        map.put("うぁ", "wha");
        map.put("うぃ", "wi");
        map.put("うぇ", "we");
        map.put("うぉ", "who");
        map.put("しぇ", "she");
        map.put("ちぇ", "che");
        map.put("じぇ", "je");
        map.put("てぃ", "thi");
        map.put("てゅ", "thu");
        map.put("でぃ", "dhi");
        map.put("でゅ", "dhu");
        map.put("とぅ", "twu");
        map.put("どぅ", "dwu");
        map.put("つぁ", "tsa");
        map.put("つぃ", "tsi");
        map.put("つぇ", "tse");
        map.put("つぉ", "tso");

        return Map.copyOf(map);
    }

    private static Map<Character, Character> buildHiraganaVowelColumnMap() {
        Map<Character, Character> map = new HashMap<>(128);

        // Ánh xạ có hệ thống toàn bộ 5 cột nguyên âm Hiragana (a, i, u, e, o)
        registerVowelColumn(map, 'a', "あかさたなはまやらわがざだばぱぁゃゎ");
        registerVowelColumn(map, 'i', "いきしちにひみりゐぎじぢびぴぃ");
        registerVowelColumn(map, 'u', "うくすつぬふむゆるぐずづぶぷゔぅゅ");
        registerVowelColumn(map, 'e', "えけせてねへめれゑげぜでべぺぇ");
        registerVowelColumn(map, 'o', "おこそとのほもよろをごぞどぼぽぉょ");

        return Map.copyOf(map);
    }

    private static void registerVowelColumn(Map<Character, Character> map, char vowel, String chars) {
        for (int i = 0; i < chars.length(); i++) {
            map.put(chars.charAt(i), vowel);
        }
    }
}
