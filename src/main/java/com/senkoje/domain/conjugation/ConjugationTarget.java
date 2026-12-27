package com.senkoje.domain.conjugation;

import java.util.Objects;

/**
 * Bản ghi bất biến biểu diễn từ mục tiêu thể từ điển cần chia thể,
 * gồm mặt chữ gốc (có thể chứa Kanji), cách đọc Hiragana và nhóm từ đã xác định chắc chắn.
 *
 * @param term mặt chữ thể từ điển (có thể chứa chữ Hán và okurigana)
 * @param reading cách đọc Hiragana tương ứng với mặt chữ
 * @param wordClass nhóm từ tiếng Nhật của từ mục tiêu
 */
public record ConjugationTarget(
        String term,
        String reading,
        WordClass wordClass
) {

    private static final int KATAKANA_START = 0x30A1;
    private static final int KATAKANA_END = 0x30F6;
    private static final int HIRAGANA_START = 0x3041;
    private static final int KANA_OFFSET = KATAKANA_START - HIRAGANA_START;

    /**
     * Chuẩn hóa khoảng trắng hai đầu, đưa cách đọc về Hiragana và kiểm tra điều kiện bất biến.
     */
    public ConjugationTarget {
        Objects.requireNonNull(wordClass, "wordClass must not be null");
        term = trimUnicodeWhitespace(term);
        reading = katakanaToHiragana(trimUnicodeWhitespace(reading));
        if (term.isEmpty()) {
            throw new IllegalArgumentException("term must not be blank");
        }
        if (reading.isEmpty()) {
            throw new IllegalArgumentException("reading must not be blank");
        }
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

    private static String katakanaToHiragana(String input) {
        if (input.isEmpty()) {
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
}
