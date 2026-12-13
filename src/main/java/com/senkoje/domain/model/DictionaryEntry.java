package com.senkoje.domain.model;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Bản ghi bất biến biểu diễn một mục từ trong từ điển song ngữ ngoại tuyến (tiếng Nhật hoặc tiếng Anh),
 * kèm các khóa tìm kiếm đã chuẩn hóa và danh sách chữ Hán phục vụ liên kết tra cứu Kanji.
 *
 * @param entryKey khóa định danh duy nhất của mục từ trong kho từ điển
 * @param language ngôn ngữ của mục từ (JA hoặc EN)
 * @param term từ hoặc cụm từ chính
 * @param reading cách đọc (Kana đối với tiếng Nhật, có thể rỗng với tiếng Anh)
 * @param furigana chuỗi Furigana hiển thị cho mục từ tiếng Nhật
 * @param ipa phiên âm quốc tế IPA cho mục từ tiếng Anh
 * @param hanViet âm Hán-Việt tham khảo cho mục từ có chữ Hán
 * @param partOfSpeech từ loại (danh từ, động từ, tính từ, cụm từ...)
 * @param level trình độ JLPT (N5-N1) hoặc CEFR (A1-C2)
 * @param meaningsVi danh sách nghĩa tiếng Việt tự nhiên có đầy đủ dấu
 * @param meaningsEn danh sách nghĩa giải thích bằng tiếng Anh
 * @param exampleSentence câu ví dụ minh họa
 * @param exampleReading cách đọc của câu ví dụ (nếu có)
 * @param exampleMeaningVi nghĩa tiếng Việt của câu ví dụ
 * @param exampleMeaningEn nghĩa tiếng Anh của câu ví dụ
 * @param readingHiragana cách đọc tiếng Nhật đã chuẩn hóa về Hiragana
 * @param collapsedKanaKey khóa Kana đã rút gọn trường âm để khớp mở rộng
 * @param compactRomajiKey khóa Romaji ASCII gọn không phân biệt trường âm
 * @param kanjiChars danh sách các chữ Hán duy nhất xuất hiện trong mục từ
 */
public record DictionaryEntry(
        String entryKey,
        DictionaryLanguage language,
        String term,
        String reading,
        String furigana,
        String ipa,
        String hanViet,
        String partOfSpeech,
        String level,
        List<String> meaningsVi,
        List<String> meaningsEn,
        String exampleSentence,
        String exampleReading,
        String exampleMeaningVi,
        String exampleMeaningEn,
        String readingHiragana,
        String collapsedKanaKey,
        String compactRomajiKey,
        List<String> kanjiChars
) {

    public DictionaryEntry {
        entryKey = requireNonBlank(entryKey, "entryKey");
        language = Objects.requireNonNull(language, "language must not be null");
        term = requireNonBlank(term, "term");
        reading = normalizeText(reading);
        furigana = normalizeText(furigana);
        ipa = normalizeText(ipa);
        hanViet = normalizeText(hanViet);
        partOfSpeech = normalizeText(partOfSpeech);
        level = normalizeText(level);
        meaningsVi = normalizeList(meaningsVi);
        meaningsEn = normalizeList(meaningsEn);
        exampleSentence = normalizeText(exampleSentence);
        exampleReading = normalizeText(exampleReading);
        exampleMeaningVi = normalizeText(exampleMeaningVi);
        exampleMeaningEn = normalizeText(exampleMeaningEn);
        readingHiragana = normalizeText(readingHiragana);
        collapsedKanaKey = normalizeText(collapsedKanaKey);
        compactRomajiKey = normalizeText(compactRomajiKey);
        kanjiChars = normalizeUniqueList(kanjiChars);
    }

    private static String requireNonBlank(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " must not be null or blank");
        }
        return value.trim();
    }

    private static String normalizeText(String value) {
        return value == null ? "" : value.trim();
    }

    private static List<String> normalizeList(List<String> values) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        List<String> cleaned = new ArrayList<>(values.size());
        for (String item : values) {
            if (item != null && !item.isBlank()) {
                cleaned.add(item.trim());
            }
        }
        return List.copyOf(cleaned);
    }

    private static List<String> normalizeUniqueList(List<String> values) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        Set<String> unique = new LinkedHashSet<>();
        for (String item : values) {
            if (item != null && !item.isBlank()) {
                unique.add(item.trim());
            }
        }
        return List.copyOf(unique);
    }
}
