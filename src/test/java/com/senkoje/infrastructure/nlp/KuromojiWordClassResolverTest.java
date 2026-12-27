package com.senkoje.infrastructure.nlp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.domain.conjugation.ConjugationAnswerChecker;
import com.senkoje.domain.conjugation.ConjugationForm;
import com.senkoje.domain.conjugation.ConjugationTarget;
import com.senkoje.domain.conjugation.WordClass;
import com.senkoje.domain.conjugation.WordClassResolver;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Kiểm thử đơn vị cho {@link KuromojiWordClassResolver} và thông tin chia thể mở rộng
 * trên {@link JapaneseToken}: xác minh phân loại chính xác các cặp từ dễ nhầm lẫn
 * (帰る/変える, 切る/着る), động từ ghép する, tính từ và từ chối an toàn mọi đầu vào mơ hồ.
 */
class KuromojiWordClassResolverTest {

    private static final JapaneseTokenizerService TOKENIZER_SERVICE = new JapaneseTokenizerService();
    private static final WordClassResolver RESOLVER = new KuromojiWordClassResolver(TOKENIZER_SERVICE);

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({
            "帰る, GODAN",
            "変える, ICHIDAN",
            "切る, GODAN",
            "着る, ICHIDAN",
            "書く, GODAN",
            "泳ぐ, GODAN",
            "話す, GODAN",
            "待つ, GODAN",
            "死ぬ, GODAN",
            "遊ぶ, GODAN",
            "読む, GODAN",
            "買う, GODAN",
            "行く, GODAN",
            "ある, GODAN",
            "問う, GODAN",
            "請う, GODAN",
            "いらっしゃる, GODAN",
            "おっしゃる, GODAN",
            "くださる, GODAN",
            "なさる, GODAN",
            "ござる, GODAN",
            "食べる, ICHIDAN",
            "見る, ICHIDAN",
            "くれる, ICHIDAN",
            "する, SURU",
            "勉強する, SURU",
            "練習する, SURU",
            "料理する, SURU",
            "ログインする, SURU",
            "来る, KURU",
            "高い, I_ADJECTIVE",
            "新しい, I_ADJECTIVE",
            "いい, I_ADJECTIVE",
            "良い, I_ADJECTIVE",
            "静か, NA_ADJECTIVE",
            "元気, NA_ADJECTIVE",
            "綺麗, NA_ADJECTIVE",
            "きれい, NA_ADJECTIVE",
            "好き, NA_ADJECTIVE",
            "便利, NA_ADJECTIVE"
    })
    void shouldResolveUnambiguousDictionaryWordsToExactWordClass(String term, WordClass expected) {
        assertEquals(Optional.of(expected), RESOLVER.resolve(term));
    }

    @ParameterizedTest(name = "không hỗ trợ / mơ hồ: {0}")
    @ValueSource(strings = {
            // Cụm nhiều từ
            "学校へ行く",
            "本を読む",
            "食べている",
            "持って来る",
            "静かだ",
            "静かな",
            "食べるな",
            "書く 本",
            // Đầu vào đã chia thể (không phải thể từ điển 基本形)
            "食べて",
            "食べます",
            "食べた",
            "食べない",
            "行きます",
            "行った",
            "書きました",
            "書け",
            "書けば",
            "書いたら",
            "高く",
            "高かった",
            "高くない",
            "勉強します",
            "勉強した",
            "勉強して",
            // Từ đồng âm Kana thuần giao cắt nhiều nhóm từ (tuyệt đối không đoán)
            "かえる",
            "きる",
            "いる",
            "くる",
            // Từ đồng hình Kanji giao cắt nhóm từ trong IPADIC
            "過ぎる",
            "居る",
            "為る",
            // Không phải động từ hay tính từ chia thể được
            "犬",
            "東京",
            "勉強",
            "大きな",
            "小さな",
            "同じ",
            "とても",
            "は",
            "です",
            "ます",
            // Từ không có trong từ điển kết thúc bằng いる/える (xác minh không dùng mẹo đoán ichidan)
            "ぞびる",
            "ぽける",
            "asdfする",
            // Chứa dấu câu
            "食べる。",
            "書く！"
    })
    void shouldReturnEmptyForMultiTokenConjugatedAmbiguousOrUnknownInputs(String input) {
        assertEquals(Optional.empty(), RESOLVER.resolve(input));
    }

    @Test
    void shouldReturnEmptyForNullOrBlankInputs() {
        assertEquals(Optional.empty(), RESOLVER.resolve(null));
        assertEquals(Optional.empty(), RESOLVER.resolve(""));
        assertEquals(Optional.empty(), RESOLVER.resolve("   "));
        assertEquals(Optional.empty(), RESOLVER.resolve("　"));
    }

    @Test
    void shouldVerifyOptionalReadingCompatibilityWhenProvided() {
        assertEquals(Optional.of(WordClass.GODAN), RESOLVER.resolve("帰る", "かえる"));
        assertEquals(Optional.of(WordClass.ICHIDAN), RESOLVER.resolve("変える", "カエル"));
        assertEquals(Optional.of(WordClass.SURU), RESOLVER.resolve("勉強する", "べんきょうする"));
        assertEquals(Optional.of(WordClass.I_ADJECTIVE), RESOLVER.resolve("良い", "いい"));
        assertEquals(Optional.of(WordClass.I_ADJECTIVE), RESOLVER.resolve("良い", "よい"));
        assertEquals(Optional.of(WordClass.GODAN), RESOLVER.resolve("行く", "いく"));
        assertEquals(Optional.of(WordClass.GODAN), RESOLVER.resolve("行く", "ゆく"));

        // Khi cách đọc cung cấp không khớp với cách đọc IPADIC của token thì trả về rỗng
        assertEquals(Optional.empty(), RESOLVER.resolve("帰る", "かわる"));
        assertEquals(Optional.empty(), RESOLVER.resolve("勉強する", "れんしゅうする"));
        assertEquals(Optional.empty(), RESOLVER.resolve("する", "こする"));
    }

    @Test
    void shouldExposeConjugationMetadataOnJapaneseTokenWithoutBreakingOldConstructor() {
        List<JapaneseToken> tokens = TOKENIZER_SERVICE.tokenize("書く");
        assertEquals(1, tokens.size());
        JapaneseToken kaku = tokens.getFirst();
        assertEquals("五段・カ行イ音便", kaku.conjugationType());
        assertEquals("基本形", kaku.conjugationForm());

        // Xác minh hàm khởi tạo 10 tham số tương thích ngược vẫn hoạt động bình thường
        JapaneseToken legacy = new JapaneseToken(
                "書く",
                "書く",
                "カク",
                "かく",
                "動詞-自立",
                "動詞",
                "自立",
                0,
                2,
                true
        );
        assertEquals("書く", legacy.surface());
        assertNull(legacy.conjugationType());
        assertNull(legacy.conjugationForm());
        assertTrue(legacy.hasKanji());
        assertFalse(legacy.isPunctuationOrWhitespace());
    }

    @Test
    void shouldIntegrateCleanlyWithRomajiSearchNormalizerAndAnswerChecker() {
        ConjugationAnswerChecker checker = new ConjugationAnswerChecker(RomajiSearchNormalizer::toHiragana);
        WordClass wordClass = RESOLVER.resolve("勉強する").orElseThrow();
        ConjugationTarget target = new ConjugationTarget("勉強する", "べんきょうする", wordClass);

        assertTrue(checker.isCorrect(target, ConjugationForm.TE_FORM, "benkyoushite", true));
        assertFalse(checker.isCorrect(target, ConjugationForm.TE_FORM, "benkyoushite", false));
    }
}
