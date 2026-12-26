package com.senkoje.domain.practice;

import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.DefinitionLanguage;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.TargetLanguage;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Ảnh chụp bất biến, thuần miền của một thẻ học tập cùng các nghĩa phụ và câu ví dụ
 * phục vụ chấm đáp án, sinh đáp án nhiễu, tạo bài điền khuyết và chạy các chế độ luyện tập.
 *
 * @param cardId mã định danh duy nhất của thẻ
 * @param deckId mã bộ thẻ sở hữu thẻ này
 * @param cardType phân loại nội dung thẻ (từ vựng, cụm từ hoặc ngữ pháp)
 * @param targetLanguage ngôn ngữ đích đang học (JA hoặc EN)
 * @param definitionLanguage ngôn ngữ giải nghĩa của thẻ (VI hoặc EN)
 * @param term nội dung chính cần ghi nhớ
 * @param reading cách đọc Kana (JA) hoặc phiên âm IPA (EN)
 * @param meaning nghĩa chính của thẻ
 * @param partOfSpeech từ loại của thẻ
 * @param level trình độ ngôn ngữ (có thể null)
 * @param starred trạng thái đánh dấu sao ưu tiên
 * @param suspended trạng thái tạm ngưng ôn tập
 * @param extraMeanings danh sách các nghĩa bổ sung đã được chuẩn hóa và bất biến
 * @param examples danh sách câu ví dụ minh họa của thẻ
 */
public record PracticeCard(
        long cardId,
        long deckId,
        CardType cardType,
        TargetLanguage targetLanguage,
        DefinitionLanguage definitionLanguage,
        String term,
        String reading,
        String meaning,
        String partOfSpeech,
        ProficiencyLevel level,
        boolean starred,
        boolean suspended,
        List<String> extraMeanings,
        List<PracticeExample> examples
) {

    /**
     * Đảm bảo các trường bắt buộc hợp lệ và toàn bộ danh sách đều bất biến, không chứa phần tử rỗng.
     */
    public PracticeCard {
        Objects.requireNonNull(cardType, "cardType must not be null");
        Objects.requireNonNull(targetLanguage, "targetLanguage must not be null");
        Objects.requireNonNull(definitionLanguage, "definitionLanguage must not be null");
        term = term == null ? "" : term.trim();
        reading = reading == null ? "" : reading.trim();
        meaning = meaning == null ? "" : meaning.trim();
        partOfSpeech = partOfSpeech == null ? "" : partOfSpeech.trim();
        extraMeanings = sanitizeExtraMeanings(extraMeanings);
        examples = sanitizeExamples(examples);
    }

    /**
     * Kiểm tra thẻ có chứa cách đọc hoặc phiên âm hay không.
     *
     * @return true nếu trường reading không rỗng
     */
    public boolean hasReading() {
        return !reading.isEmpty();
    }

    /**
     * Kiểm tra thẻ có thuộc loại ngữ pháp hay không.
     *
     * @return true nếu cardType là GRAMMAR
     */
    public boolean isGrammar() {
        return cardType == CardType.GRAMMAR;
    }

    /**
     * Kiểm tra thẻ có thuộc ngôn ngữ đích tiếng Nhật hay không.
     *
     * @return true nếu targetLanguage là JA
     */
    public boolean isJapanese() {
        return targetLanguage == TargetLanguage.JA;
    }

    /**
     * Trả về danh sách hợp nhất giữa nghĩa chính và toàn bộ nghĩa bổ sung,
     * giữ nguyên thứ tự và loại bỏ các chuỗi trùng lặp chính xác.
     *
     * @return danh sách bất biến các nghĩa của thẻ
     */
    public List<String> allMeanings() {
        Set<String> unique = new LinkedHashSet<>();
        if (!meaning.isEmpty()) {
            unique.add(meaning);
        }
        unique.addAll(extraMeanings);
        return List.copyOf(unique);
    }

    private static List<String> sanitizeExtraMeanings(List<String> raw) {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        List<String> cleaned = new ArrayList<>(raw.size());
        for (String item : raw) {
            if (item != null) {
                String trimmed = item.trim();
                if (!trimmed.isEmpty()) {
                    cleaned.add(trimmed);
                }
            }
        }
        return List.copyOf(cleaned);
    }

    private static List<PracticeExample> sanitizeExamples(List<PracticeExample> raw) {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        List<PracticeExample> cleaned = new ArrayList<>(raw.size());
        for (PracticeExample item : raw) {
            if (item != null && item.hasSentence()) {
                cleaned.add(item);
            }
        }
        return List.copyOf(cleaned);
    }
}
