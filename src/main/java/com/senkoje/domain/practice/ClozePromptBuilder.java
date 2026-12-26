package com.senkoje.domain.practice;

import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.TargetLanguage;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Bộ tạo câu hỏi điền khuyết ngữ cảnh (Cloze) từ câu ví dụ nguyên văn theo Hợp đồng 6.
 * Chỉ áp dụng cho thẻ VOCABULARY và PHRASE có câu ví dụ chứa nguyên văn trường term;
 * không bao giờ tạo Cloze cho thẻ công thức GRAMMAR.
 */
public class ClozePromptBuilder {

    /**
     * Chuỗi đánh dấu vị trí chỗ trống thay thế cho từ cần điền trong câu ví dụ.
     */
    public static final String BLANK_PLACEHOLDER = "[____]";

    /**
     * Quét danh sách câu ví dụ của thẻ để tạo câu điền khuyết hợp lệ đầu tiên tìm thấy.
     *
     * @param card thẻ học tập cần tạo câu điền khuyết
     * @return {@link Optional} chứa {@link ClozePrompt} nếu tìm thấy câu ví dụ khớp nguyên văn, ngược lại rỗng
     */
    public Optional<ClozePrompt> build(PracticeCard card) {
        Objects.requireNonNull(card, "card must not be null");

        // Bảo vệ Hợp đồng 6: tuyệt đối không tạo bài điền khuyết cho thẻ ngữ pháp dạng công thức
        if (card.cardType() == CardType.GRAMMAR) {
            return Optional.empty();
        }
        if (card.term().isEmpty() || card.examples().isEmpty()) {
            return Optional.empty();
        }

        String term = card.term();
        if (card.targetLanguage() == TargetLanguage.JA) {
            return buildJapaneseCloze(card, term);
        }
        return buildEnglishCloze(card, term);
    }

    private Optional<ClozePrompt> buildJapaneseCloze(PracticeCard card, String term) {
        for (PracticeExample example : card.examples()) {
            String sentence = example.sentence();
            int index = sentence.indexOf(term);
            if (index >= 0) {
                String masked = sentence.substring(0, index)
                        + BLANK_PLACEHOLDER
                        + sentence.substring(index + term.length());
                return Optional.of(new ClozePrompt(masked, example.translation(), term));
            }
        }
        return Optional.empty();
    }

    private Optional<ClozePrompt> buildEnglishCloze(PracticeCard card, String term) {
        Pattern wholeWordPattern = compileEnglishWholeWordPattern(term);
        for (PracticeExample example : card.examples()) {
            String sentence = example.sentence();
            Matcher matcher = wholeWordPattern.matcher(sentence);
            if (matcher.find()) {
                String masked = sentence.substring(0, matcher.start())
                        + BLANK_PLACEHOLDER
                        + sentence.substring(matcher.end());
                return Optional.of(new ClozePrompt(masked, example.translation(), term));
            }
        }
        return Optional.empty();
    }

    private static Pattern compileEnglishWholeWordPattern(String term) {
        StringBuilder regex = new StringBuilder();
        if (isWordChar(term.charAt(0))) {
            regex.append("(?<![\\p{L}\\p{N}_])");
        }
        regex.append(Pattern.quote(term));
        if (isWordChar(term.charAt(term.length() - 1))) {
            regex.append("(?![\\p{L}\\p{N}_])");
        }
        return Pattern.compile(regex.toString(), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    }

    private static boolean isWordChar(char ch) {
        return Character.isLetterOrDigit(ch) || ch == '_';
    }
}
