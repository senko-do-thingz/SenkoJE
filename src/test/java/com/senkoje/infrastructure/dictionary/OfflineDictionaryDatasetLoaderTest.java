package com.senkoje.infrastructure.dictionary;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.domain.model.DictionaryEntry;
import com.senkoje.domain.model.DictionaryLanguage;
import com.senkoje.domain.model.KanjiInfo;
import com.senkoje.infrastructure.kanji.OfflineKanjiDatasetService;
import java.util.ArrayList;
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
        assertEquals("1.2.0-vi-complete", dataset.version());
        assertTrue(dataset.entries().size() >= 2000,
                "Expected expanded Japanese dictionary with at least 2,000 entries");

        Set<String> seenKeys = new HashSet<>();
        Map<String, Integer> countsByLevel = new HashMap<>();
        Map<String, DictionaryEntry> byTerm = new HashMap<>();

        int missingViCount = 0;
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
            if (entry.meaningsVi().isEmpty()) {
                missingViCount++;
            } else {
                for (String viMeaning : entry.meaningsVi()) {
                    assertFalse(viMeaning.isBlank(), "Blank Vietnamese meaning on " + entry.term());
                    assertFalse(viMeaning.contains("\u2014") || viMeaning.contains("\u2013"),
                            "Em/en-dash detected in Vietnamese meaning for " + entry.term() + ": " + viMeaning);
                }
            }

            countsByLevel.merge(entry.level(), 1, Integer::sum);
            byTerm.putIfAbsent(entry.term(), entry);
        }

        assertEquals(0, missingViCount,
                "Expected 100% of Japanese dictionary entries to have non-empty meanings_vi");

        // Xác minh mẫu từ đại diện xuyên suốt N5-N1 đều có nghĩa tiếng Việt chuẩn khác với tiếng Anh
        for (String spotTerm : List.of("愛", "撃つ", "憂鬱", "学校", "経験", "影響", "把握", "概念", "妥当")) {
            DictionaryEntry spot = byTerm.get(spotTerm);
            assertNotNull(spot, "Missing spot-check JA entry: " + spotTerm);
            assertFalse(spot.meaningsVi().isEmpty(), "Missing meanings_vi for " + spotTerm);
            String viJoined = String.join("; ", spot.meaningsVi()).toLowerCase();
            String enJoined = String.join("; ", spot.meaningsEn()).toLowerCase();
            assertFalse(viJoined.equals(enJoined),
                    "Vietnamese meaning must not be an untranslated English copy for " + spotTerm);
        }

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
    void shouldCoverAll2136JouyouKanjiAndIncludeCuratedAiVocabulary() {
        OfflineDictionaryDataset dataset = loader.loadJapaneseDataset();
        OfflineKanjiDatasetService kanjiDatasetService = new OfflineKanjiDatasetService();

        Set<String> coveredKanji = new HashSet<>();
        Map<String, DictionaryEntry> byTerm = new HashMap<>();
        for (DictionaryEntry entry : dataset.entries()) {
            coveredKanji.addAll(entry.kanjiChars());
            byTerm.putIfAbsent(entry.term(), entry);
        }

        List<String> missingJouyou = new ArrayList<>();
        for (KanjiInfo kanjiInfo : kanjiDatasetService.findAll()) {
            if (!coveredKanji.contains(kanjiInfo.kanji())) {
                missingJouyou.add(kanjiInfo.kanji());
            }
        }

        assertEquals(2136, kanjiDatasetService.size(), "Expected full 2,136 Jouyou Kanji dataset");
        assertTrue(missingJouyou.isEmpty(),
                "Every Jouyou Kanji must appear in at least 1 JA dictionary word; missing ("
                        + missingJouyou.size() + "): " + missingJouyou);

        // Xác minh bộ từ vựng chữ 愛 (ÁI) đã được bổ sung chuẩn xác
        for (String aiTerm : List.of("愛", "愛する", "可愛い", "愛情", "恋愛")) {
            DictionaryEntry entry = byTerm.get(aiTerm);
            assertNotNull(entry, "Missing curated word for 愛: " + aiTerm);
            assertFalse(entry.meaningsVi().isEmpty(), "Expected verified Vietnamese meaning for " + aiTerm);
            assertFalse(entry.meaningsEn().isEmpty(), "Expected English meaning for " + aiTerm);
        }
        assertEquals("愛[あい]する", byTerm.get("愛する").furigana());
        assertEquals("可愛[かわい]い", byTerm.get("可愛い").furigana());
        assertEquals("ÁI TÌNH", byTerm.get("愛情").hanViet());
        assertEquals("LUYẾN ÁI", byTerm.get("恋愛").hanViet());
    }

    @Test
    void shouldLoadBundledEnglishDatasetCoveringAllCefrLevelsWithValidFields() {
        OfflineDictionaryDataset dataset = loader.loadEnglishDataset();

        assertEquals(DictionaryLanguage.EN, dataset.language());
        assertEquals("en_dictionary_core", dataset.datasetKey());
        assertEquals("1.2.0-en-complete", dataset.version());
        assertEquals(2400, dataset.entries().size(),
                "Expected full 2,400 offline English dictionary entries");

        Set<String> seenKeys = new HashSet<>();
        Map<String, Integer> countsByLevel = new HashMap<>();
        Map<String, DictionaryEntry> byTerm = new HashMap<>();

        int missingEnCount = 0;
        int duplicateExampleCount = 0;
        for (DictionaryEntry entry : dataset.entries()) {
            assertTrue(seenKeys.add(entry.entryKey()), "Duplicate EN entryKey: " + entry.entryKey());
            assertEquals(DictionaryLanguage.EN, entry.language());
            assertFalse(entry.term().isBlank(), "EN term must not be blank");
            assertFalse(entry.ipa().isBlank(), "EN IPA must not be blank for " + entry.term());
            assertFalse(entry.partOfSpeech().isBlank(), "EN partOfSpeech must not be blank for " + entry.term());
            assertFalse(entry.meaningsVi().isEmpty(), "EN meaningsVi must not be empty for " + entry.term());
            if (entry.meaningsEn().isEmpty()) {
                missingEnCount++;
            } else {
                for (String enMeaning : entry.meaningsEn()) {
                    assertFalse(enMeaning.isBlank(), "Blank English meaning on " + entry.term());
                    assertNoForbiddenDashOrEmoji(enMeaning, entry.term() + " meanings_en");
                }
            }
            for (String viMeaning : entry.meaningsVi()) {
                assertNoForbiddenDashOrEmoji(viMeaning, entry.term() + " meanings_vi");
            }
            assertNoForbiddenDashOrEmoji(entry.exampleSentence(), entry.term() + " example_sentence");
            assertNoForbiddenDashOrEmoji(entry.exampleMeaningVi(), entry.term() + " example_meaning_vi");
            assertNoForbiddenDashOrEmoji(entry.exampleMeaningEn(), entry.term() + " example_meaning_en");

            String exSentence = entry.exampleSentence().trim();
            String exMeaningEn = entry.exampleMeaningEn().trim();
            if (!exSentence.isEmpty() && !exMeaningEn.isEmpty() && exSentence.equalsIgnoreCase(exMeaningEn)) {
                duplicateExampleCount++;
            }

            // Đảm bảo không còn chuỗi giữ chỗ giả dạng "word (pos)" trong meanings_en
            String fakePlaceholder = entry.term() + " (" + entry.partOfSpeech() + ")";
            assertFalse(entry.meaningsEn().contains(fakePlaceholder),
                    "Placeholder English meaning found for " + entry.term());
            assertTrue(entry.kanjiChars().isEmpty(), "EN entry must not contain kanjiChars");

            countsByLevel.merge(entry.level(), 1, Integer::sum);
            byTerm.putIfAbsent(entry.term().toLowerCase(), entry);
        }

        assertEquals(0, missingEnCount,
                "Expected 100% of English dictionary entries to have non-empty meanings_en");
        assertEquals(0, duplicateExampleCount,
                "Expected 0 EN entries to repeat example_sentence verbatim in example_meaning_en");

        // Xác minh mẫu từ "aback" trước đây bị trống meanings_en nay đã có định nghĩa tiếng Anh ngoại tuyến chuẩn
        DictionaryEntry aback = byTerm.get("aback");
        assertNotNull(aback, "Missing expected EN entry: aback");
        assertFalse(aback.meaningsEn().isEmpty(), "Expected offline meanings_en for aback");
        assertTrue(aback.exampleMeaningEn().isBlank(), "Expected deduplicated blank example_meaning_en for aback");

        // Xác minh đủ cả 6 trình độ CEFR A1-C2
        for (String level : List.of("A1", "A2", "B1", "B2", "C1", "C2")) {
            assertTrue(countsByLevel.getOrDefault(level, 0) >= 15,
                    "Expected at least 15 EN entries for level " + level);
        }
    }

    private static void assertNoForbiddenDashOrEmoji(String value, String context) {
        if (value == null || value.isEmpty()) {
            return;
        }
        assertFalse(value.contains("\u2014") || value.contains("\u2013"),
                "Em/en-dash detected in " + context + ": " + value);
        value.codePoints().forEach(cp -> assertFalse(
                (cp >= 0x1F300 && cp <= 0x1FAFF) || (cp >= 0x2600 && cp <= 0x27BF),
                "Emoji detected in " + context + ": " + value
        ));
    }
}
