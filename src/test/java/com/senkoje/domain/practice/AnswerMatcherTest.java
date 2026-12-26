package com.senkoje.domain.practice;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.DefinitionLanguage;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.TargetLanguage;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Kiểm thử đơn vị cho {@link AnswerMatcher} xác minh đầy đủ 4 chiều hỏi,
 * quy đổi Katakana/Romaji tiếng Nhật, bỏ dấu tiếng Việt, lỗi gõ nhẹ Levenshtein
 * và tách dấu phân cách an toàn theo Hợp đồng 6.
 */
class AnswerMatcherTest {

    // Bộ chuyển Romaji giả lập thuần kiểm thử để mô phỏng bộ chuyển được tiêm từ tầng ứng dụng
    private static final Map<String, String> TEST_ROMAJI = Map.of(
            "toshokan", "としょかん",
            "taberu", "たべる",
            "ko-hi-", "こーひー",
            "neko", "ねこ"
    );

    private final AnswerMatcher matcher = new AnswerMatcher(input -> {
        if (input == null) {
            return "";
        }
        String key = input.trim().toLowerCase(Locale.ROOT);
        return TEST_ROMAJI.getOrDefault(key, input);
    });

    @Test
    void shouldSupportJapaneseTermToReadingWithHiraganaKatakanaAndRomaji() {
        PracticeCard card = japaneseCard(1L, "図書館", "としょかん", "thư viện", List.of());

        AnswerMatchResult hiragana = matcher.match(card, PromptDirection.TERM_TO_READING, "としょかん");
        assertEquals(AnswerMatchResult.MatchKind.EXACT_MATCH, hiragana.kind());
        assertEquals("としょかん", hiragana.matchedAnswer());
        assertEquals(AnswerMatcher.FEEDBACK_EXACT_MATCH, hiragana.feedbackCode());

        // Chuyển đổi Katakana -> Hiragana bằng phép dịch mã Unicode thuần (0x30A1-0x30F6 -> 0x3041-0x3096)
        AnswerMatchResult katakana = matcher.match(card, PromptDirection.TERM_TO_READING, "トショカン");
        assertEquals(AnswerMatchResult.MatchKind.EXACT_MATCH, katakana.kind());
        assertEquals("としょかん", katakana.matchedAnswer());

        // Chấp nhận đầu vào Romaji thông qua ReadingNormalizer được tiêm vào
        AnswerMatchResult romaji = matcher.match(card, PromptDirection.TERM_TO_READING, "toshokan");
        assertEquals(AnswerMatchResult.MatchKind.EXACT_MATCH, romaji.kind());
        assertEquals("としょかん", romaji.matchedAnswer());

        // Không được chấp nhận sai 1 ký tự Kana trong cách đọc tiếng Nhật
        AnswerMatchResult wrongKana = matcher.match(card, PromptDirection.TERM_TO_READING, "としょけん");
        assertEquals(AnswerMatchResult.MatchKind.INCORRECT, wrongKana.kind());
        assertNull(wrongKana.matchedAnswer());
    }

    @Test
    void shouldRespectStrictOptionsForJapaneseMeaningToTermAndAudioToTerm() {
        PracticeCard card = japaneseCard(2L, "図書館", "としょかん", "thư viện", List.of());

        // Chế độ mặc định chấp nhận cả Kanji, Hiragana, Katakana và Romaji cho MEANING_TO_TERM & AUDIO_TO_TERM
        assertTrue(matcher.match(card, PromptDirection.MEANING_TO_TERM, "図書館").isExact());
        assertTrue(matcher.match(card, PromptDirection.MEANING_TO_TERM, "としょかん").isExact());
        assertTrue(matcher.match(card, PromptDirection.AUDIO_TO_TERM, "トショカン").isExact());
        assertTrue(matcher.match(card, PromptDirection.AUDIO_TO_TERM, "toshokan").isExact());

        // Khi tắt chấp nhận cách đọc, chỉ Kanji mới được công nhận
        AnswerMatchOptions kanjiOnly = AnswerMatchOptions.defaults().withAcceptReadingForJapaneseTerm(false);
        assertTrue(matcher.match(card, PromptDirection.MEANING_TO_TERM, "図書館", kanjiOnly).isExact());
        assertFalse(matcher.match(card, PromptDirection.MEANING_TO_TERM, "としょかん", kanjiOnly).isAccepted());

        // Khi tắt tương đương Kana ở chế độ nghiêm ngặt, Katakana không khớp với Hiragana
        PracticeCard kanaCard = japaneseCard(3L, "ねこ", "ねこ", "con mèo", List.of());
        assertFalse(matcher.match(kanaCard, PromptDirection.MEANING_TO_TERM, "ネコ", AnswerMatchOptions.strict()).isAccepted());
        assertTrue(matcher.match(kanaCard, PromptDirection.MEANING_TO_TERM, "ネコ", AnswerMatchOptions.defaults()).isExact());
    }

    @Test
    void shouldFoldVietnameseDiacriticsIncludingDStrokeAndRespectToggle() {
        PracticeCard card = japaneseCard(4L, "図書館", "としょかん", "thư viện", List.of("phòng đọc sách", "đi học"));

        AnswerMatchResult folded = matcher.match(card, PromptDirection.TERM_TO_MEANING, "thu vien");
        assertEquals(AnswerMatchResult.MatchKind.EXACT_MATCH, folded.kind());
        assertEquals("thư viện", folded.matchedAnswer());
        assertEquals(AnswerMatcher.FEEDBACK_DIACRITIC_MATCH, folded.feedbackCode());

        // Kiểm tra quy đổi chữ đ/Đ sang d/D và khớp nghĩa bổ sung trong extraMeanings
        AnswerMatchResult dStroke = matcher.match(card, PromptDirection.TERM_TO_MEANING, "Di hoc");
        assertEquals(AnswerMatchResult.MatchKind.EXACT_MATCH, dStroke.kind());
        assertEquals("đi học", dStroke.matchedAnswer());

        // Khi tắt bỏ dấu tiếng Việt, chuỗi thiếu dấu phải bị từ chối
        AnswerMatchOptions keepDiacritics = AnswerMatchOptions.defaults()
                .withIgnoreVietnameseDiacritics(false)
                .withAllowTypoTolerance(false);
        assertEquals(
                AnswerMatchResult.MatchKind.INCORRECT,
                matcher.match(card, PromptDirection.TERM_TO_MEANING, "thu vien", keepDiacritics).kind()
        );

        // Xác minh hàm bỏ dấu tiếng Việt không bao giờ làm hỏng dấu đục (dakuten) của tiếng Nhật
        assertEquals("がっこう", AnswerMatcher.foldVietnameseDiacritics("がっこう"));
    }

    @Test
    void shouldApplyLightTypoToleranceOnlyForWordsWithAtLeast5Chars() {
        PracticeCard longWordCard = englishCard(5L, "resilient", "kiên cường", List.of("library"));
        PracticeCard shortWordCard = englishCard(6L, "book", "sách", List.of("cat"));

        // Lỗi gõ 1 ký tự với từ >= 5 ký tự trả về NEAR_MATCH
        AnswerMatchResult nearTerm = matcher.match(longWordCard, PromptDirection.MEANING_TO_TERM, "resilent");
        assertEquals(AnswerMatchResult.MatchKind.NEAR_MATCH, nearTerm.kind());
        assertEquals(1, nearTerm.editDistance());
        assertEquals("resilient", nearTerm.matchedAnswer());
        assertTrue(nearTerm.isAccepted());

        AnswerMatchResult nearMeaning = matcher.match(longWordCard, PromptDirection.TERM_TO_MEANING, "libary");
        assertEquals(AnswerMatchResult.MatchKind.NEAR_MATCH, nearMeaning.kind());
        assertEquals("library", nearMeaning.matchedAnswer());

        // Sai 2 ký tự phải bị đánh INCORRECT
        AnswerMatchResult twoTypos = matcher.match(longWordCard, PromptDirection.MEANING_TO_TERM, "reslent");
        assertEquals(AnswerMatchResult.MatchKind.INCORRECT, twoTypos.kind());

        // Từ ngắn (< 5 ký tự) không được hưởng dung sai lỗi gõ (book vs boot, cat vs bat)
        assertEquals(
                AnswerMatchResult.MatchKind.INCORRECT,
                matcher.match(shortWordCard, PromptDirection.MEANING_TO_TERM, "boot").kind()
        );
        assertEquals(
                AnswerMatchResult.MatchKind.INCORRECT,
                matcher.match(shortWordCard, PromptDirection.TERM_TO_MEANING, "bat").kind()
        );
    }

    @Test
    void shouldEnforceSafeDelimiterSplittingContract6() {
        // Luôn tách theo ; và /
        PracticeCard multiDelimiter = englishCard(
                7L,
                "fast",
                "quick; rapid / swift",
                List.of()
        );
        assertTrue(matcher.match(multiDelimiter, PromptDirection.TERM_TO_MEANING, "quick").isExact());
        assertTrue(matcher.match(multiDelimiter, PromptDirection.TERM_TO_MEANING, "rapid").isExact());
        assertTrue(matcher.match(multiDelimiter, PromptDirection.TERM_TO_MEANING, "swift").isExact());

        // Tách theo dấu phẩy khi mọi phân đoạn ngắn <= 3 từ và không phải cụm liên từ liệt kê
        PracticeCard shortSynonyms = englishCard(
                8L,
                "house",
                "home, residence, dwelling place",
                List.of()
        );
        assertTrue(matcher.match(shortSynonyms, PromptDirection.TERM_TO_MEANING, "home").isExact());
        assertTrue(matcher.match(shortSynonyms, PromptDirection.TERM_TO_MEANING, "residence").isExact());
        assertTrue(matcher.match(shortSynonyms, PromptDirection.TERM_TO_MEANING, "dwelling place").isExact());

        // Tuyệt đối KHÔNG tách mệnh đề định nghĩa ngữ pháp tiếng Anh có dấu phẩy kiểu "a person, place, or thing"
        PracticeCard grammaticalGloss = englishCard(
                9L,
                "noun",
                "a person, place, or thing",
                List.of()
        );
        assertEquals(
                AnswerMatchResult.MatchKind.INCORRECT,
                matcher.match(grammaticalGloss, PromptDirection.TERM_TO_MEANING, "place").kind()
        );
        assertEquals(
                AnswerMatchResult.MatchKind.INCORRECT,
                matcher.match(grammaticalGloss, PromptDirection.TERM_TO_MEANING, "a person").kind()
        );
        assertTrue(matcher.match(grammaticalGloss, PromptDirection.TERM_TO_MEANING, "a person, place, or thing").isExact());

        // Tuyệt đối KHÔNG tách khi có phân đoạn dài hơn 3 từ
        PracticeCard longClauseGloss = englishCard(
                10L,
                "sprint",
                "to run quickly, especially when racing at full speed",
                List.of()
        );
        assertEquals(
                AnswerMatchResult.MatchKind.INCORRECT,
                matcher.match(longClauseGloss, PromptDirection.TERM_TO_MEANING, "to run quickly").kind()
        );
        assertTrue(
                matcher.match(longClauseGloss, PromptDirection.TERM_TO_MEANING, "to run quickly, especially when racing at full speed").isExact()
        );
    }

    @Test
    void shouldReturnEmptyInputFeedbackForBlankSubmission() {
        PracticeCard card = englishCard(11L, "apple", "quả táo", List.of());
        AnswerMatchResult result = matcher.match(card, PromptDirection.TERM_TO_MEANING, "   \u3000  ");
        assertEquals(AnswerMatchResult.MatchKind.INCORRECT, result.kind());
        assertEquals(AnswerMatcher.FEEDBACK_EMPTY_INPUT, result.feedbackCode());
    }

    private static PracticeCard japaneseCard(
            long id,
            String term,
            String reading,
            String meaning,
            List<String> extraMeanings
    ) {
        return new PracticeCard(
                id,
                1L,
                CardType.VOCABULARY,
                TargetLanguage.JA,
                DefinitionLanguage.VI,
                term,
                reading,
                meaning,
                "noun",
                ProficiencyLevel.JLPT_N5,
                false,
                false,
                extraMeanings,
                List.of()
        );
    }

    private static PracticeCard englishCard(
            long id,
            String term,
            String meaning,
            List<String> extraMeanings
    ) {
        return new PracticeCard(
                id,
                2L,
                CardType.VOCABULARY,
                TargetLanguage.EN,
                DefinitionLanguage.EN,
                term,
                "",
                meaning,
                "noun",
                ProficiencyLevel.CEFR_B1,
                false,
                false,
                extraMeanings,
                List.of()
        );
    }
}
