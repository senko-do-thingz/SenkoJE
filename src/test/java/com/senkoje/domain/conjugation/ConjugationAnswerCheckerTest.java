package com.senkoje.domain.conjugation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Kiểm thử đơn vị cho {@link ConjugationAnswerChecker}: xác minh đáp án chuẩn và phương án phụ
 * (bao gồm ら抜き, ではない, くありません, dạng bị động sai khiến rút gọn), bật/tắt dung sai Romaji
 * và đối chiếu đáp án Kanji với Kana.
 */
class ConjugationAnswerCheckerTest {

    // Bộ chuyển Romaji thuần kiểm thử để không kéo phụ thuộc tầng hạ tầng vào kiểm thử miền
    private static final Map<String, String> TEST_ROMAJI = Map.ofEntries(
            Map.entry("kaite", "かいて"),
            Map.entry("taberareru", "たべられる"),
            Map.entry("tabereru", "たべれる"),
            Map.entry("korareru", "こられる"),
            Map.entry("koreru", "これる"),
            Map.entry("shizukajanai", "しずかじゃない"),
            Map.entry("shizukadehanai", "しずかではない"),
            Map.entry("takakuarimasen", "たかくありません"),
            Map.entry("kakasareru", "かかされる"),
            Map.entry("benkyoushite", "べんきょうして")
    );

    private final ConjugationAnswerChecker checker = new ConjugationAnswerChecker(input -> {
        if (input == null) {
            return "";
        }
        String key = input.trim().toLowerCase(Locale.ROOT);
        return TEST_ROMAJI.getOrDefault(key, input);
    });

    @Test
    void shouldAcceptIchidanAndKuruRaNukiAsAlternativeOnlyNeverCanonical() {
        ConjugationTarget taberu = new ConjugationTarget("食べる", "たべる", WordClass.ICHIDAN);
        ConjugationResult canonical = new Conjugator().conjugate(taberu, ConjugationForm.POTENTIAL);
        assertEquals("食べられる", canonical.surface());
        assertEquals("たべられる", canonical.reading());

        List<String> accepted = checker.acceptedAnswers(taberu, ConjugationForm.POTENTIAL);
        assertEquals(List.of("食べられる", "たべられる", "食べれる", "たべれる"), accepted);

        List<String> acceptedKanaOnly = checker.acceptedAnswers(taberu, ConjugationForm.POTENTIAL, true);
        assertEquals(List.of("たべられる", "たべれる"), acceptedKanaOnly);

        // Đáp án chuẩn られる khớp với cờ canonicalMatch = true
        ConjugationAnswerChecker.CheckResult canonicalSurface =
                checker.check(taberu, ConjugationForm.POTENTIAL, "食べられる", false);
        assertTrue(canonicalSurface.correct());
        assertTrue(canonicalSurface.canonicalMatch());
        assertEquals("食べられる", canonicalSurface.matchedAnswer());

        ConjugationAnswerChecker.CheckResult canonicalKana =
                checker.check(taberu, ConjugationForm.POTENTIAL, "たべられる", false);
        assertTrue(canonicalKana.correct());
        assertTrue(canonicalKana.canonicalMatch());

        // Dạng lược ら (ら抜き) được chấp nhận nhưng đánh dấu là phương án phụ (canonicalMatch = false)
        ConjugationAnswerChecker.CheckResult raNukiSurface =
                checker.check(taberu, ConjugationForm.POTENTIAL, "食べれる", false);
        assertTrue(raNukiSurface.correct());
        assertFalse(raNukiSurface.canonicalMatch());
        assertEquals("食べれる", raNukiSurface.matchedAnswer());

        ConjugationAnswerChecker.CheckResult raNukiKana =
                checker.check(taberu, ConjugationForm.POTENTIAL, "たべれる", false);
        assertTrue(raNukiKana.correct());
        assertFalse(raNukiKana.canonicalMatch());

        // Động từ 来る cũng chấp nhận 来れる / これる làm phương án phụ
        ConjugationTarget kuru = new ConjugationTarget("来る", "くる", WordClass.KURU);
        assertEquals(List.of("来られる", "こられる", "来れる", "これる"),
                checker.acceptedAnswers(kuru, ConjugationForm.POTENTIAL));
        ConjugationAnswerChecker.CheckResult kuruRaNuki =
                checker.check(kuru, ConjugationForm.POTENTIAL, "来れる", false);
        assertTrue(kuruRaNuki.correct());
        assertFalse(kuruRaNuki.canonicalMatch());
    }

    @Test
    void shouldAcceptNaAdjectiveAndIAdjectiveDocumentedAlternatives() {
        ConjugationTarget shizuka = new ConjugationTarget("静か", "しずか", WordClass.NA_ADJECTIVE);

        // Phủ định thông thường: じゃない chuẩn, ではない là phương án phụ
        assertEquals(
                List.of("静かじゃない", "しずかじゃない", "静かではない", "しずかではない"),
                checker.acceptedAnswers(shizuka, ConjugationForm.PLAIN_NEGATIVE)
        );
        assertTrue(checker.check(shizuka, ConjugationForm.PLAIN_NEGATIVE, "静かじゃない", false).canonicalMatch());
        ConjugationAnswerChecker.CheckResult dewaNai =
                checker.check(shizuka, ConjugationForm.PLAIN_NEGATIVE, "静かではない", false);
        assertTrue(dewaNai.correct());
        assertFalse(dewaNai.canonicalMatch());

        // Phủ định lịch sự: chấp nhận cả 4 biến thể じゃないです / じゃありません / ではないです / ではありません
        assertTrue(checker.isCorrect(shizuka, ConjugationForm.POLITE_NEGATIVE, "静かじゃないです", false));
        assertTrue(checker.isCorrect(shizuka, ConjugationForm.POLITE_NEGATIVE, "静かじゃありません", false));
        assertTrue(checker.isCorrect(shizuka, ConjugationForm.POLITE_NEGATIVE, "静かではないです", false));
        assertTrue(checker.isCorrect(shizuka, ConjugationForm.POLITE_NEGATIVE, "静かではありません", false));
        assertTrue(checker.isCorrect(shizuka, ConjugationForm.POLITE_NEGATIVE, "しずかではありません", false));

        // Quá khứ phủ định lịch sự: chấp nhận cả 4 biến thể
        assertTrue(checker.isCorrect(shizuka, ConjugationForm.POLITE_PAST_NEGATIVE, "静かじゃなかったです", false));
        assertTrue(checker.isCorrect(shizuka, ConjugationForm.POLITE_PAST_NEGATIVE, "静かじゃありませんでした", false));
        assertTrue(checker.isCorrect(shizuka, ConjugationForm.POLITE_PAST_NEGATIVE, "静かではなかったです", false));
        assertTrue(checker.isCorrect(shizuka, ConjugationForm.POLITE_PAST_NEGATIVE, "静かではありませんでした", false));

        // Điều kiện ば cho tính từ な: chấp nhận なら, ならば và であれば
        assertTrue(checker.check(shizuka, ConjugationForm.CONDITIONAL_BA, "静かなら", false).canonicalMatch());
        assertTrue(checker.isCorrect(shizuka, ConjugationForm.CONDITIONAL_BA, "静かならば", false));
        assertTrue(checker.isCorrect(shizuka, ConjugationForm.CONDITIONAL_BA, "静かであれば", false));

        // Tính từ đuôi い: chấp nhận くありません / くありませんでした bên cạnh くないです / くなかったです
        ConjugationTarget takai = new ConjugationTarget("高い", "たかい", WordClass.I_ADJECTIVE);
        assertTrue(checker.check(takai, ConjugationForm.POLITE_NEGATIVE, "高くないです", false).canonicalMatch());
        ConjugationAnswerChecker.CheckResult formalNeg =
                checker.check(takai, ConjugationForm.POLITE_NEGATIVE, "高くありません", false);
        assertTrue(formalNeg.correct());
        assertFalse(formalNeg.canonicalMatch());
        assertTrue(checker.isCorrect(takai, ConjugationForm.POLITE_PAST_NEGATIVE, "高くありませんでした", false));

        // Tính từ ngoại lệ いい chấp nhận よいです làm phương án phụ ở thể lịch sự hiện tại
        ConjugationTarget ii = new ConjugationTarget("いい", "いい", WordClass.I_ADJECTIVE);
        assertTrue(checker.check(ii, ConjugationForm.POLITE_PRESENT, "いいです", false).canonicalMatch());
        ConjugationAnswerChecker.CheckResult yoiDesu =
                checker.check(ii, ConjugationForm.POLITE_PRESENT, "よいです", false);
        assertTrue(yoiDesu.correct());
        assertFalse(yoiDesu.canonicalMatch());
    }

    @Test
    void shouldHandleGodanCausativePassiveShortFormAndSuruImperativeAlternatives() {
        // Động từ Ngũ đoạn không kết thúc bằng す chấp nhận dạng rút gọn 〜される
        ConjugationTarget kaku = new ConjugationTarget("書く", "かく", WordClass.GODAN);
        assertTrue(checker.check(kaku, ConjugationForm.CAUSATIVE_PASSIVE, "書かせられる", false).canonicalMatch());
        ConjugationAnswerChecker.CheckResult shortForm =
                checker.check(kaku, ConjugationForm.CAUSATIVE_PASSIVE, "書かされる", false);
        assertTrue(shortForm.correct());
        assertFalse(shortForm.canonicalMatch());

        // Động từ Ngũ đoạn đuôi す KHÔNG ĐƯỢC chấp nhận dạng sai ngữ pháp 話さされる
        ConjugationTarget hanasu = new ConjugationTarget("話す", "はなす", WordClass.GODAN);
        assertTrue(checker.isCorrect(hanasu, ConjugationForm.CAUSATIVE_PASSIVE, "話させられる", false));
        assertFalse(checker.isCorrect(hanasu, ConjugationForm.CAUSATIVE_PASSIVE, "話さされる", false));

        // Động từ する chấp nhận 出来る ở thể khả năng và せよ ở thể mệnh lệnh
        ConjugationTarget benkyou = new ConjugationTarget("勉強する", "べんきょうする", WordClass.SURU);
        assertTrue(checker.isCorrect(benkyou, ConjugationForm.POTENTIAL, "勉強できる", false));
        assertTrue(checker.isCorrect(benkyou, ConjugationForm.POTENTIAL, "勉強出来る", false));
        assertTrue(checker.isCorrect(benkyou, ConjugationForm.IMPERATIVE, "勉強しろ", false));
        assertTrue(checker.isCorrect(benkyou, ConjugationForm.IMPERATIVE, "勉強せよ", false));

        // Động từ Nhất đoạn chấp nhận dạng văn viết 〜よ ở thể mệnh lệnh, riêng くれる chỉ nhận くれ
        ConjugationTarget taberu = new ConjugationTarget("食べる", "たべる", WordClass.ICHIDAN);
        assertTrue(checker.isCorrect(taberu, ConjugationForm.IMPERATIVE, "食べろ", false));
        assertTrue(checker.isCorrect(taberu, ConjugationForm.IMPERATIVE, "食べよ", false));

        ConjugationTarget kureru = new ConjugationTarget("くれる", "くれる", WordClass.ICHIDAN);
        assertTrue(checker.isCorrect(kureru, ConjugationForm.IMPERATIVE, "くれ", false));
        assertFalse(checker.isCorrect(kureru, ConjugationForm.IMPERATIVE, "くれろ", false));
        assertFalse(checker.isCorrect(kureru, ConjugationForm.IMPERATIVE, "くれよ", false));
    }

    @Test
    void shouldRespectRomajiToleranceOnAndOff() {
        ConjugationTarget kaku = new ConjugationTarget("書く", "かく", WordClass.GODAN);
        ConjugationTarget taberu = new ConjugationTarget("食べる", "たべる", WordClass.ICHIDAN);
        ConjugationTarget shizuka = new ConjugationTarget("静か", "しずか", WordClass.NA_ADJECTIVE);

        // Khi bật dung sai Romaji: chấp nhận cả đáp án chuẩn lẫn phương án phụ dạng Romaji
        assertTrue(checker.check(kaku, ConjugationForm.TE_FORM, "kaite", true).canonicalMatch());
        assertTrue(checker.check(kaku, ConjugationForm.TE_FORM, "  KAITE  ", true).canonicalMatch());

        ConjugationAnswerChecker.CheckResult raNukiRomaji =
                checker.check(taberu, ConjugationForm.POTENTIAL, "tabereru", true);
        assertTrue(raNukiRomaji.correct());
        assertFalse(raNukiRomaji.canonicalMatch());

        assertTrue(checker.isCorrect(shizuka, ConjugationForm.PLAIN_NEGATIVE, "shizukadehanai", true));
        assertTrue(checker.isCorrect(kaku, ConjugationForm.CAUSATIVE_PASSIVE, "kakasareru", true));

        // Khi tắt dung sai Romaji: từ chối toàn bộ đầu vào Romaji
        assertFalse(checker.isCorrect(kaku, ConjugationForm.TE_FORM, "kaite", false));
        assertFalse(checker.isCorrect(taberu, ConjugationForm.POTENTIAL, "taberareru", false));
        assertFalse(checker.isCorrect(shizuka, ConjugationForm.PLAIN_NEGATIVE, "shizukajanai", false));
    }

    @Test
    void shouldDistinguishKanjiAndKanaAnswersAndRejectInvalidInputs() {
        ConjugationTarget kaku = new ConjugationTarget("書く", "かく", WordClass.GODAN);

        // Chế độ mặc định (kanaOnly = false) chấp nhận Kanji, Hiragana và Katakana tương đương
        assertTrue(checker.check(kaku, ConjugationForm.TE_FORM, "書いて", false, false).correct());
        assertTrue(checker.check(kaku, ConjugationForm.TE_FORM, "かいて", false, false).correct());
        assertTrue(checker.check(kaku, ConjugationForm.TE_FORM, "カイテ", false, false).correct());
        assertTrue(checker.check(kaku, ConjugationForm.TE_FORM, "　書いて　", false, false).correct());

        // Chế độ chỉ Kana (kanaOnly = true) chấp nhận Hiragana/Katakana nhưng từ chối dạng chứa Kanji
        assertFalse(checker.check(kaku, ConjugationForm.TE_FORM, "書いて", false, true).correct());
        assertTrue(checker.check(kaku, ConjugationForm.TE_FORM, "かいて", false, true).correct());
        assertTrue(checker.check(kaku, ConjugationForm.TE_FORM, "kaite", true, true).correct());

        // Từ chối đầu vào rỗng, null hoặc sai thể chia
        ConjugationAnswerChecker.CheckResult blankResult = checker.check(kaku, ConjugationForm.TE_FORM, "   ", true);
        assertFalse(blankResult.correct());
        assertFalse(blankResult.canonicalMatch());
        assertNull(blankResult.matchedAnswer());

        assertFalse(checker.isCorrect(kaku, ConjugationForm.TE_FORM, null, true));
        assertFalse(checker.isCorrect(kaku, ConjugationForm.TE_FORM, "書った", true));
        assertFalse(checker.isCorrect(kaku, ConjugationForm.TE_FORM, "書く", true));
    }
}
