package com.senkoje.infrastructure.dictionary;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.domain.model.DictionaryEntry;
import com.senkoje.domain.model.DictionaryLanguage;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Kiểm thử bộ nạp dữ liệu từ điển song ngữ ngoại tuyến (ja_dictionary_core.json và en_dictionary_core.json),
 * xác minh độ phủ trình độ JLPT N5-N1, CEFR A1-C2, tính duy nhất của khóa và các khóa Romaji/Kana chuẩn hóa.
 */
class OfflineDictionaryDatasetLoaderTest {

    private final OfflineDictionaryDatasetLoader loader = new OfflineDictionaryDatasetLoader();

    @Test
    void shouldLoadBundledJapaneseDatasetCoveringAllJlptLevelsWithValidFields() {
        OfflineDictionaryDataset dataset = loader.loadJapaneseDataset();

        assertEquals(DictionaryLanguage.JA, dataset.language());
        assertEquals("ja_dictionary_core", dataset.datasetKey());
        assertFalse(dataset.version().isBlank());
        assertTrue(dataset.entries().size() >= 2000,
                "Expected expanded Japanese dictionary with at least 2,000 entries");

        Set<String> seenKeys = new HashSet<>();
        Map<String, Integer> countsByLevel = new HashMap<>();
        Map<String, DictionaryEntry> byTerm = new HashMap<>();

        int jaWithVietnameseCount = 0;
        for (DictionaryEntry entry : dataset.entries()) {
            assertTrue(seenKeys.add(entry.entryKey()), "Duplicate JA entryKey: " + entry.entryKey());
            assertEquals(DictionaryLanguage.JA, entry.language());
            assertFalse(entry.term().isBlank(), "JA term must not be blank");
            assertFalse(entry.reading().isBlank(), "JA reading must not be blank for " + entry.term());
            assertFalse(entry.readingHiragana().isBlank(), "JA readingHiragana must not be blank for " + entry.term());
            assertFalse(entry.collapsedKanaKey().isBlank(), "JA collapsedKanaKey must not be blank for " + entry.term());
            assertFalse(entry.compactRomajiKey().isBlank(), "JA compactRomajiKey must not be blank for " + entry.term());
            assertTrue(!entry.meaningsVi().isEmpty() || !entry.meaningsEn().isEmpty(),
                    "JA entry must have at least one non-empty meaning: " + entry.term());
            if (!entry.meaningsVi().isEmpty()) {
                jaWithVietnameseCount++;
            }

            countsByLevel.merge(entry.level(), 1, Integer::sum);
            byTerm.putIfAbsent(entry.term(), entry);
        }

        assertTrue(jaWithVietnameseCount >= 229,
                "Expected at least 229 curated JA entries with verified Vietnamese meanings");

        // Xác minh đủ cả 5 trình độ JLPT N5-N1
        for (String level : List.of("N5", "N4", "N3", "N2", "N1")) {
            assertTrue(countsByLevel.getOrDefault(level, 0) >= 20,
                    "Expected at least 20 JA entries for level " + level);
        }

        // Xác minh các mục từ cốt lõi và từ ghép Jouyou bắt buộc có mặt
        for (String requiredTerm : List.of("東京", "図書館", "ここ", "高校", "先生", "学校",
                "新聞", "コーヒー", "ラーメン", "食べる", "学ぶ", "市場",
                "撃つ", "一撃", "迎撃", "攻撃", "射撃", "憂鬱", "鬱病")) {
            assertNotNull(byTerm.get(requiredTerm), "Missing required JA dictionary entry: " + requiredTerm);
        }

        // Xác minh không còn nghĩa dịch sai do pivot tiếng Anh-Việt và đúng Furigana / Hán-Việt
        DictionaryEntry utsu = byTerm.get("撃つ");
        assertEquals("撃[う]つ", utsu.furigana());
        String utsuVi = String.join("; ", utsu.meaningsVi());
        assertFalse(utsuVi.contains("cành non") || utsuVi.contains("cái măng"), "Corrupted pivot gloss on 撃つ: " + utsuVi);

        DictionaryEntry shageki = byTerm.get("射撃");
        assertEquals("XẠ KÍCH", shageki.hanViet());
        assertFalse(String.join("; ", shageki.meaningsVi()).contains("nung gạch"));

        DictionaryEntry geigeki = byTerm.get("迎撃");
        assertFalse(String.join("; ", geigeki.meaningsVi()).contains("toán học"));

        DictionaryEntry yuuutsu = byTerm.get("憂鬱");
        assertFalse(String.join("; ", yuuutsu.meaningsVi()).contains("chỗ đất lún"));

        DictionaryEntry ichigeki = byTerm.get("一撃");
        assertFalse(String.join("; ", ichigeki.meaningsVi()).contains("nung nóng"));

        assertEquals("食[た]べる", byTerm.get("食べる").furigana());
        assertEquals("学[まな]ぶ", byTerm.get("学ぶ").furigana());

        DictionaryEntry tokyo = byTerm.get("東京");
        assertEquals("とうきょう", tokyo.readingHiragana());
        assertEquals("ときょ", tokyo.collapsedKanaKey());
        assertEquals("tokyo", tokyo.compactRomajiKey());
        assertEquals(List.of("東", "京"), tokyo.kanjiChars());

        DictionaryEntry coffee = byTerm.get("コーヒー");
        assertEquals("こーひー", coffee.readingHiragana());
        assertEquals("こひ", coffee.collapsedKanaKey());
        assertEquals("kohi", coffee.compactRomajiKey());
        assertTrue(coffee.kanjiChars().isEmpty());
    }

    @Test
    void shouldLoadBundledEnglishDatasetCoveringAllCefrLevelsWithValidFields() {
        OfflineDictionaryDataset dataset = loader.loadEnglishDataset();

        assertEquals(DictionaryLanguage.EN, dataset.language());
        assertEquals("en_dictionary_core", dataset.datasetKey());
        assertFalse(dataset.version().isBlank());
        assertTrue(dataset.entries().size() >= 1500,
                "Expected expanded English dictionary with at least 1,500 entries");

        Set<String> seenKeys = new HashSet<>();
        Map<String, Integer> countsByLevel = new HashMap<>();

        for (DictionaryEntry entry : dataset.entries()) {
            assertTrue(seenKeys.add(entry.entryKey()), "Duplicate EN entryKey: " + entry.entryKey());
            assertEquals(DictionaryLanguage.EN, entry.language());
            assertFalse(entry.term().isBlank(), "EN term must not be blank");
            assertFalse(entry.ipa().isBlank(), "EN IPA must not be blank for " + entry.term());
            assertFalse(entry.partOfSpeech().isBlank(), "EN partOfSpeech must not be blank for " + entry.term());
            assertFalse(entry.meaningsVi().isEmpty(), "EN meaningsVi must not be empty for " + entry.term());
            // Đảm bảo không còn chuỗi giữ chỗ giả dạng "word (pos)" trong meanings_en
            String fakePlaceholder = entry.term() + " (" + entry.partOfSpeech() + ")";
            assertFalse(entry.meaningsEn().contains(fakePlaceholder),
                    "Placeholder English meaning found for " + entry.term());
            assertTrue(entry.kanjiChars().isEmpty(), "EN entry must not contain kanjiChars");

            countsByLevel.merge(entry.level(), 1, Integer::sum);
        }

        // Xác minh đủ cả 6 trình độ CEFR A1-C2
        for (String level : List.of("A1", "A2", "B1", "B2", "C1", "C2")) {
            assertTrue(countsByLevel.getOrDefault(level, 0) >= 15,
                    "Expected at least 15 EN entries for level " + level);
        }
    }
}
