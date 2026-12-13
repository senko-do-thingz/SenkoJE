package com.senkoje.infrastructure.nlp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.infrastructure.nlp.RomajiSearchNormalizer.SearchQueryProfile;
import org.junit.jupiter.api.Test;

/**
 * Kiểm thử đơn vị cho {@link RomajiSearchNormalizer}: xác minh chuyển đổi Romaji sang Kana,
 * rút gọn trường âm trên cả 5 hàng nguyên âm, biến thể Hepburn/Kunrei-shiki và nhận diện hệ chữ viết.
 */
class RomajiSearchNormalizerTest {

    @Test
    void shouldNormalizeTokyoVariantsToIdenticalKeys() {
        // Xác minh tokyo, toukyou, tōkyō và とうきょう đều cho cùng khóa tìm kiếm
        SearchQueryProfile shortRomaji = RomajiSearchNormalizer.buildSearchProfile("tokyo");
        SearchQueryProfile longRomaji = RomajiSearchNormalizer.buildSearchProfile("toukyou");
        SearchQueryProfile macronRomaji = RomajiSearchNormalizer.buildSearchProfile("t\u014Dky\u014D");
        SearchQueryProfile kanaInput = RomajiSearchNormalizer.buildSearchProfile("とうきょう");

        assertEquals("ときょ", shortRomaji.collapsedKanaKey());
        assertEquals("ときょ", longRomaji.collapsedKanaKey());
        assertEquals("ときょ", macronRomaji.collapsedKanaKey());
        assertEquals("ときょ", kanaInput.collapsedKanaKey());

        assertEquals("tokyo", shortRomaji.compactRomajiKey());
        assertEquals("tokyo", longRomaji.compactRomajiKey());
        assertEquals("tokyo", macronRomaji.compactRomajiKey());
        assertEquals("tokyo", kanaInput.compactRomajiKey());

        assertEquals("とうきょう", longRomaji.hiraganaCandidate());
        assertEquals("とうきょう", macronRomaji.hiraganaCandidate());
        assertEquals("トウキョウ", macronRomaji.katakanaCandidate());
    }

    @Test
    void shouldNormalizeCoreJapaneseVocabularyAndLongVowels() {
        // Xác minh koko so với koukou cùng rút gọn về một khóa mở rộng nhưng giữ ứng viên Kana chính xác
        assertEquals("ここ", RomajiSearchNormalizer.toHiragana("koko"));
        assertEquals("こうこう", RomajiSearchNormalizer.toHiragana("koukou"));
        assertEquals("ここ", RomajiSearchNormalizer.collapseLongVowelsKana("こうこう"));
        assertEquals("koko", RomajiSearchNormalizer.toNormalizedCompactRomajiKey("koko"));
        assertEquals("koko", RomajiSearchNormalizer.toNormalizedCompactRomajiKey("koukou"));
        assertEquals("koko", RomajiSearchNormalizer.toNormalizedCompactRomajiKey("こうこう"));

        // Xác minh toshokan, sensei, gakko/gakkou
        assertEquals("としょかん", RomajiSearchNormalizer.toHiragana("toshokan"));
        assertEquals("toshokan", RomajiSearchNormalizer.toNormalizedCompactRomajiKey("toshokan"));
        assertEquals("toshokan", RomajiSearchNormalizer.toNormalizedCompactRomajiKey("としょかん"));

        assertEquals("せんせい", RomajiSearchNormalizer.toHiragana("sensei"));
        assertEquals("せんせ", RomajiSearchNormalizer.collapseLongVowelsKana("せんせい"));
        assertEquals("sense", RomajiSearchNormalizer.toNormalizedCompactRomajiKey("sensei"));
        assertEquals("sense", RomajiSearchNormalizer.toNormalizedCompactRomajiKey("せんせい"));

        assertEquals("がっこ", RomajiSearchNormalizer.toHiragana("gakko"));
        assertEquals("がっこう", RomajiSearchNormalizer.toHiragana("gakkou"));
        assertEquals("がっこ", RomajiSearchNormalizer.collapseLongVowelsKana("がっこう"));
        assertEquals("gakko", RomajiSearchNormalizer.toNormalizedCompactRomajiKey("gakko"));
        assertEquals("gakko", RomajiSearchNormalizer.toNormalizedCompactRomajiKey("gakkou"));
        assertEquals("gakko", RomajiSearchNormalizer.toNormalizedCompactRomajiKey("がっこう"));
    }

    @Test
    void shouldHandleSokuonAndNAndMAssimilation() {
        // Xác minh sokuon (kk, tt, ss, pp, tch)
        assertEquals("おちゃ", RomajiSearchNormalizer.toHiragana("ocha"));
        assertEquals("まっちゃ", RomajiSearchNormalizer.toHiragana("matcha"));
        assertEquals("ocha", RomajiSearchNormalizer.toNormalizedCompactRomajiKey("ocha"));
        assertEquals("matcha", RomajiSearchNormalizer.toNormalizedCompactRomajiKey("matcha"));
        assertEquals("きって", RomajiSearchNormalizer.toHiragana("kitte"));
        assertEquals("ざっし", RomajiSearchNormalizer.toHiragana("zasshi"));
        assertEquals("きっぷ", RomajiSearchNormalizer.toHiragana("kippu"));

        // Xác minh đồng hóa m trước b/p/m và các dạng âm mũi n
        assertEquals("しんぶん", RomajiSearchNormalizer.toHiragana("shimbun"));
        assertEquals("しんぶん", RomajiSearchNormalizer.toHiragana("shinbun"));
        assertEquals("shinbun", RomajiSearchNormalizer.toNormalizedCompactRomajiKey("shimbun"));
        assertEquals("shinbun", RomajiSearchNormalizer.toNormalizedCompactRomajiKey("shinbun"));

        assertEquals("せんぱい", RomajiSearchNormalizer.toHiragana("sempai"));
        assertEquals("せんぱい", RomajiSearchNormalizer.toHiragana("senpai"));
        assertEquals("さんま", RomajiSearchNormalizer.toHiragana("samma"));

        // Xác minh nn, n', n- và trường hợp konnichiwa
        assertEquals("こんにちわ", RomajiSearchNormalizer.toHiragana("konnichiwa"));
        assertEquals("しんあい", RomajiSearchNormalizer.toHiragana("shin'ai"));
        assertEquals("しんあい", RomajiSearchNormalizer.toHiragana("shin-ai"));
        assertEquals("ほん", RomajiSearchNormalizer.toHiragana("hon"));
        assertEquals("ほん", RomajiSearchNormalizer.toHiragana("honn"));
    }

    @Test
    void shouldHandleKatakanaLoanwordsAndChoonpu() {
        // Xác minh ramen / raamen / ra-men / ラーメン
        assertEquals("ラーメン", RomajiSearchNormalizer.toKatakana("ra-men"));
        assertEquals("らめん", RomajiSearchNormalizer.collapseLongVowelsKana("ラーメン"));
        assertEquals("ramen", RomajiSearchNormalizer.toNormalizedCompactRomajiKey("ramen"));
        assertEquals("ramen", RomajiSearchNormalizer.toNormalizedCompactRomajiKey("raamen"));
        assertEquals("ramen", RomajiSearchNormalizer.toNormalizedCompactRomajiKey("r\u0101men"));
        assertEquals("ramen", RomajiSearchNormalizer.toNormalizedCompactRomajiKey("ラーメン"));

        // Xác minh koohii / kohi / kōhī / ko-hi- / コーヒー
        assertEquals("コーヒー", RomajiSearchNormalizer.toKatakana("ko-hi-"));
        assertEquals("こひ", RomajiSearchNormalizer.collapseLongVowelsKana("コーヒー"));
        assertEquals("kohi", RomajiSearchNormalizer.toNormalizedCompactRomajiKey("koohii"));
        assertEquals("kohi", RomajiSearchNormalizer.toNormalizedCompactRomajiKey("kohi"));
        assertEquals("kohi", RomajiSearchNormalizer.toNormalizedCompactRomajiKey("k\u014Dh\u012B"));
        assertEquals("kohi", RomajiSearchNormalizer.toNormalizedCompactRomajiKey("コーヒー"));

        // Xác minh các tổ hợp Katakana mở rộng
        assertEquals("ファフィフェフォ", RomajiSearchNormalizer.toKatakana("fafifefo"));
        assertEquals("ヴァヴィヴェヴォ", RomajiSearchNormalizer.toKatakana("vavivevo"));
        assertEquals("ウィウェヲ", RomajiSearchNormalizer.toKatakana("wiwewo"));
        assertEquals("シェチェジェ", RomajiSearchNormalizer.toKatakana("shecheje"));
        assertEquals("ティディ", RomajiSearchNormalizer.toKatakana("thidhi"));
    }

    @Test
    void shouldSupportKunreiAndHepburnVariantsAndSmallKana() {
        // Xác minh biến thể Kunrei-shiki khớp hoàn toàn với Hepburn
        assertEquals(RomajiSearchNormalizer.toHiragana("shi"), RomajiSearchNormalizer.toHiragana("si"));
        assertEquals(RomajiSearchNormalizer.toHiragana("chi"), RomajiSearchNormalizer.toHiragana("ti"));
        assertEquals(RomajiSearchNormalizer.toHiragana("tsu"), RomajiSearchNormalizer.toHiragana("tu"));
        assertEquals(RomajiSearchNormalizer.toHiragana("fu"), RomajiSearchNormalizer.toHiragana("hu"));
        assertEquals(RomajiSearchNormalizer.toHiragana("ji"), RomajiSearchNormalizer.toHiragana("zi"));

        assertEquals("しゃしゅしょ", RomajiSearchNormalizer.toHiragana("syasyusyo"));
        assertEquals("ちゃちゅちょ", RomajiSearchNormalizer.toHiragana("tyatyutyo"));
        assertEquals("じゃじゅじょ", RomajiSearchNormalizer.toHiragana("zyazyuzyo"));
        assertEquals("ぢゃぢゅぢょ", RomajiSearchNormalizer.toHiragana("dyadyudyo"));

        // Xác minh khóa Romaji chuẩn hóa thống nhất giữa Kunrei và Hepburn
        assertEquals("shi", RomajiSearchNormalizer.toNormalizedCompactRomajiKey("si"));
        assertEquals("chi", RomajiSearchNormalizer.toNormalizedCompactRomajiKey("ti"));
        assertEquals("tsu", RomajiSearchNormalizer.toNormalizedCompactRomajiKey("tu"));
        assertEquals("fu", RomajiSearchNormalizer.toNormalizedCompactRomajiKey("hu"));
        assertEquals("ji", RomajiSearchNormalizer.toNormalizedCompactRomajiKey("zi"));

        // Xác minh ký tự Kana nhỏ kiểu l/x
        assertEquals("ぁぃぅぇぉ", RomajiSearchNormalizer.toHiragana("lalilulelo"));
        assertEquals("ぁっ", RomajiSearchNormalizer.toHiragana("xaxtu"));
        assertEquals("っ", RomajiSearchNormalizer.toHiragana("ltsu"));
    }

    @Test
    void shouldCollapseAllFiveVowelColumnsSystematically() {
        // Kiểm tra rút gọn trường âm trên toàn bộ 5 cột nguyên âm a, i, u, e, o
        assertEquals("あ", RomajiSearchNormalizer.collapseLongVowelsKana("あー"));
        assertEquals("あ", RomajiSearchNormalizer.collapseLongVowelsKana("ああ"));
        assertEquals("か", RomajiSearchNormalizer.collapseLongVowelsKana("かあ"));
        assertEquals("い", RomajiSearchNormalizer.collapseLongVowelsKana("いい"));
        assertEquals("き", RomajiSearchNormalizer.collapseLongVowelsKana("きい"));
        assertEquals("う", RomajiSearchNormalizer.collapseLongVowelsKana("うう"));
        assertEquals("く", RomajiSearchNormalizer.collapseLongVowelsKana("くう"));
        assertEquals("え", RomajiSearchNormalizer.collapseLongVowelsKana("えい"));
        assertEquals("え", RomajiSearchNormalizer.collapseLongVowelsKana("ええ"));
        assertEquals("お", RomajiSearchNormalizer.collapseLongVowelsKana("おう"));
        assertEquals("お", RomajiSearchNormalizer.collapseLongVowelsKana("おお"));
        assertEquals("こ", RomajiSearchNormalizer.collapseLongVowelsKana("こう"));
        assertEquals("そ", RomajiSearchNormalizer.collapseLongVowelsKana("そう"));
        assertEquals("と", RomajiSearchNormalizer.collapseLongVowelsKana("とう"));

        // Kiểm tra rút gọn trực tiếp trên Romaji bao gồm cả "oh" cuối từ nhưng giữ nguyên "ohayo"
        assertEquals("tokyo", RomajiSearchNormalizer.collapseLongVowelsRomaji("t\u00F4ky\u00F4"));
        assertEquals("sato", RomajiSearchNormalizer.collapseLongVowelsRomaji("satoh"));
        assertEquals("ohayo", RomajiSearchNormalizer.collapseLongVowelsRomaji("ohayou"));
    }

    @Test
    void shouldDetectScriptsAccuratelyInSearchProfile() {
        // Truy vấn Kanji thuần
        SearchQueryProfile kanjiProfile = RomajiSearchNormalizer.buildSearchProfile("東京");
        assertTrue(kanjiProfile.containsKanji());
        assertFalse(kanjiProfile.containsKana());
        assertFalse(kanjiProfile.isPureRomajiCandidate());
        assertEquals("", kanjiProfile.hiraganaCandidate());
        assertEquals("", kanjiProfile.compactRomajiKey());

        // Truy vấn trộn Kanji và Kana
        SearchQueryProfile mixedProfile = RomajiSearchNormalizer.buildSearchProfile("食べる");
        assertTrue(mixedProfile.containsKanji());
        assertTrue(mixedProfile.containsKana());
        assertEquals("", mixedProfile.compactRomajiKey());

        // Truy vấn Romaji có khoảng trắng
        SearchQueryProfile spacedRomaji = RomajiSearchNormalizer.buildSearchProfile("  tou kyou  ");
        assertEquals("tou kyou", spacedRomaji.rawTrimmed());
        assertTrue(spacedRomaji.containsWhitespace());
        assertTrue(spacedRomaji.isPureRomajiCandidate());
        assertEquals("ときょ", spacedRomaji.collapsedKanaKey());
        assertEquals("tokyo", spacedRomaji.compactRomajiKey());

        // Truy vấn tiếng Anh không phải Romaji hợp lệ
        SearchQueryProfile englishProfile = RomajiSearchNormalizer.buildSearchProfile("school");
        assertFalse(englishProfile.containsKanji());
        assertFalse(englishProfile.containsKana());
        assertFalse(englishProfile.isPureRomajiCandidate());
        assertEquals("", englishProfile.hiraganaCandidate());
        assertEquals("school", englishProfile.romajiAsciiCandidate());
    }

    @Test
    void shouldHandleNullBlankPunctuationAndNonAsciiSafely() {
        // Đảm bảo không bao giờ ném ngoại lệ với đầu vào null, rỗng, dấu câu hoặc ký tự ngoài ASCII
        assertEquals("", RomajiSearchNormalizer.toHiragana(null));
        assertEquals("", RomajiSearchNormalizer.toHiragana(""));
        assertEquals("", RomajiSearchNormalizer.toKatakana(null));
        assertEquals("", RomajiSearchNormalizer.collapseLongVowelsKana(null));
        assertEquals("", RomajiSearchNormalizer.collapseLongVowelsKana("   "));
        assertEquals("", RomajiSearchNormalizer.collapseLongVowelsRomaji(null));
        assertEquals("", RomajiSearchNormalizer.toNormalizedCompactRomajiKey("   "));

        SearchQueryProfile nullProfile = RomajiSearchNormalizer.buildSearchProfile(null);
        assertNotNull(nullProfile);
        assertTrue(nullProfile.isEmpty());
        assertFalse(nullProfile.containsKanji());
        assertFalse(nullProfile.containsKana());

        SearchQueryProfile blankProfile = RomajiSearchNormalizer.buildSearchProfile("   ");
        assertTrue(blankProfile.isEmpty());

        SearchQueryProfile punctuationProfile = RomajiSearchNormalizer.buildSearchProfile("...?! 123");
        assertFalse(punctuationProfile.isEmpty());
        assertFalse(punctuationProfile.containsKanji());
        assertFalse(punctuationProfile.containsKana());
        assertEquals("", punctuationProfile.hiraganaCandidate());

        // Chuỗi tiếng Việt có dấu được xử lý an toàn không gây lỗi
        SearchQueryProfile vietnameseProfile = RomajiSearchNormalizer.buildSearchProfile("thư viện");
        assertFalse(vietnameseProfile.containsKanji());
        assertFalse(vietnameseProfile.containsKana());
        assertEquals("", vietnameseProfile.hiraganaCandidate());
    }
}
