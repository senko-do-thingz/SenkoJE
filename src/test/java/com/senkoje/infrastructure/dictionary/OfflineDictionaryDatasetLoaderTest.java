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
        assertTrue(dataset.entries().size() >= 150,
                "Expected substantial curated Japanese dictionary entries");

        Set<String> seenKeys = new HashSet<>();
        Map<String, Integer> countsByLevel = new HashMap<>();
        Map<String, DictionaryEntry> byTerm = new HashMap<>();

        for (DictionaryEntry entry : dataset.entries()) {
            assertTrue(seenKeys.add(entry.entryKey()), "Duplicate JA entryKey: " + entry.entryKey());
            assertEquals(DictionaryLanguage.JA, entry.language());
            assertFalse(entry.term().isBlank(), "JA term must not be blank");
            assertFalse(entry.reading().isBlank(), "JA reading must not be blank for " + entry.term());
            assertFalse(entry.readingHiragana().isBlank(), "JA readingHiragana must not be blank for " + entry.term());
            assertFalse(entry.collapsedKanaKey().isBlank(), "JA collapsedKanaKey must not be blank for " + entry.term());
            assertFalse(entry.compactRomajiKey().isBlank(), "JA compactRomajiKey must not be blank for " + entry.term());
            assertFalse(entry.meaningsVi().isEmpty(), "JA meaningsVi must not be empty for " + entry.term());
            assertFalse(entry.meaningsEn().isEmpty(), "JA meaningsEn must not be empty for " + entry.term());
            assertFalse(entry.exampleSentence().isBlank(), "JA exampleSentence must not be blank for " + entry.term());
            assertFalse(entry.exampleMeaningVi().isBlank(), "JA exampleMeaningVi must not be blank for " + entry.term());

            countsByLevel.merge(entry.level(), 1, Integer::sum);
            byTerm.putIfAbsent(entry.term(), entry);
        }

        // Xác minh đủ cả 5 trình độ JLPT N5-N1
        for (String level : List.of("N5", "N4", "N3", "N2", "N1")) {
            assertTrue(countsByLevel.getOrDefault(level, 0) >= 20,
                    "Expected at least 20 JA entries for level " + level);
        }

        // Xác minh các mục từ cốt lõi bắt buộc có mặt và chuẩn hóa khóa tìm kiếm chính xác
        for (String requiredTerm : List.of("東京", "図書館", "ここ", "高校", "先生", "学校",
                "新聞", "コーヒー", "ラーメン", "食べる", "学ぶ", "市場")) {
            assertNotNull(byTerm.get(requiredTerm), "Missing required JA dictionary entry: " + requiredTerm);
        }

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
        assertTrue(dataset.entries().size() >= 100,
                "Expected substantial curated English dictionary entries");

        Set<String> seenKeys = new HashSet<>();
        Map<String, Integer> countsByLevel = new HashMap<>();

        for (DictionaryEntry entry : dataset.entries()) {
            assertTrue(seenKeys.add(entry.entryKey()), "Duplicate EN entryKey: " + entry.entryKey());
            assertEquals(DictionaryLanguage.EN, entry.language());
            assertFalse(entry.term().isBlank(), "EN term must not be blank");
            assertFalse(entry.ipa().isBlank(), "EN IPA must not be blank for " + entry.term());
            assertFalse(entry.partOfSpeech().isBlank(), "EN partOfSpeech must not be blank for " + entry.term());
            assertFalse(entry.meaningsVi().isEmpty(), "EN meaningsVi must not be empty for " + entry.term());
            assertFalse(entry.meaningsEn().isEmpty(), "EN meaningsEn must not be empty for " + entry.term());
            assertFalse(entry.exampleSentence().isBlank(), "EN exampleSentence must not be blank for " + entry.term());
            assertFalse(entry.exampleMeaningVi().isBlank(), "EN exampleMeaningVi must not be blank for " + entry.term());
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
