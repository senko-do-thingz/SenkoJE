package com.senkoje.domain.conjugation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Kiểm thử đơn vị toàn diện cho {@link Conjugator} phủ đủ mọi ô {@code WordClass x ConjugationForm}
 * cùng toàn bộ các động từ, tính từ chuẩn và ngoại lệ bắt buộc. Mọi giá trị kỳ vọng trong lớp kiểm thử
 * đều được viết tay trực tiếp, không bao giờ suy ra từ mã triển khai.
 */
class ConjugatorTest {

    private final Conjugator conjugator = new Conjugator();

    @ParameterizedTest(name = "{0} ({2}) -> {3} = {4} [{5}]")
    @MethodSource("fullConjugationMatrix")
    void shouldConjugateEveryWordClassAndFormAccurately(
            String term,
            String reading,
            WordClass wordClass,
            ConjugationForm form,
            String expectedSurface,
            String expectedReading,
            ConjugationRule expectedRule
    ) {
        ConjugationTarget target = new ConjugationTarget(term, reading, wordClass);
        ConjugationResult actual = conjugator.conjugate(target, form);

        assertEquals(expectedSurface, actual.surface());
        assertEquals(expectedReading, actual.reading());
        assertEquals(expectedRule, actual.rule());
    }

    private static Stream<Arguments> fullConjugationMatrix() {
        return Stream.of(
                // 1. 書く (かく, GODAN - KU)
                row("書く", "かく", WordClass.GODAN, ConjugationForm.POLITE_PRESENT, "書きます", "かきます", ConjugationRule.GODAN_I_STEM_MASU),
                row("書く", "かく", WordClass.GODAN, ConjugationForm.POLITE_NEGATIVE, "書きません", "かきません", ConjugationRule.GODAN_I_STEM_MASU),
                row("書く", "かく", WordClass.GODAN, ConjugationForm.POLITE_PAST, "書きました", "かきました", ConjugationRule.GODAN_I_STEM_MASU),
                row("書く", "かく", WordClass.GODAN, ConjugationForm.POLITE_PAST_NEGATIVE, "書きませんでした", "かきませんでした", ConjugationRule.GODAN_I_STEM_MASU),
                row("書く", "かく", WordClass.GODAN, ConjugationForm.PLAIN_NEGATIVE, "書かない", "かかない", ConjugationRule.GODAN_A_STEM_NAI),
                row("書く", "かく", WordClass.GODAN, ConjugationForm.PLAIN_PAST, "書いた", "かいた", ConjugationRule.GODAN_KU_TA_ITA),
                row("書く", "かく", WordClass.GODAN, ConjugationForm.PLAIN_PAST_NEGATIVE, "書かなかった", "かかなかった", ConjugationRule.GODAN_A_STEM_NAI),
                row("書く", "かく", WordClass.GODAN, ConjugationForm.TE_FORM, "書いて", "かいて", ConjugationRule.GODAN_KU_TE_ITE),
                row("書く", "かく", WordClass.GODAN, ConjugationForm.POTENTIAL, "書ける", "かける", ConjugationRule.GODAN_E_STEM_POTENTIAL),
                row("書く", "かく", WordClass.GODAN, ConjugationForm.PASSIVE, "書かれる", "かかれる", ConjugationRule.GODAN_A_STEM_PASSIVE),
                row("書く", "かく", WordClass.GODAN, ConjugationForm.CAUSATIVE, "書かせる", "かかせる", ConjugationRule.GODAN_A_STEM_CAUSATIVE),
                row("書く", "かく", WordClass.GODAN, ConjugationForm.CAUSATIVE_PASSIVE, "書かせられる", "かかせられる", ConjugationRule.GODAN_A_STEM_CAUSATIVE_PASSIVE),
                row("書く", "かく", WordClass.GODAN, ConjugationForm.VOLITIONAL, "書こう", "かこう", ConjugationRule.GODAN_O_STEM_VOLITIONAL),
                row("書く", "かく", WordClass.GODAN, ConjugationForm.IMPERATIVE, "書け", "かけ", ConjugationRule.GODAN_E_STEM_IMPERATIVE),
                row("書く", "かく", WordClass.GODAN, ConjugationForm.CONDITIONAL_BA, "書けば", "かけば", ConjugationRule.GODAN_E_STEM_BA),
                row("書く", "かく", WordClass.GODAN, ConjugationForm.CONDITIONAL_TARA, "書いたら", "かいたら", ConjugationRule.GODAN_KU_TA_ITA),
                row("書く", "かく", WordClass.GODAN, ConjugationForm.DESIRE_TAI, "書きたい", "かきたい", ConjugationRule.GODAN_I_STEM_TAI),

                // 2. 泳ぐ (およぐ, GODAN - GU)
                row("泳ぐ", "およぐ", WordClass.GODAN, ConjugationForm.POLITE_PRESENT, "泳ぎます", "およぎます", ConjugationRule.GODAN_I_STEM_MASU),
                row("泳ぐ", "およぐ", WordClass.GODAN, ConjugationForm.POLITE_NEGATIVE, "泳ぎません", "およぎません", ConjugationRule.GODAN_I_STEM_MASU),
                row("泳ぐ", "およぐ", WordClass.GODAN, ConjugationForm.POLITE_PAST, "泳ぎました", "およぎました", ConjugationRule.GODAN_I_STEM_MASU),
                row("泳ぐ", "およぐ", WordClass.GODAN, ConjugationForm.POLITE_PAST_NEGATIVE, "泳ぎませんでした", "およぎませんでした", ConjugationRule.GODAN_I_STEM_MASU),
                row("泳ぐ", "およぐ", WordClass.GODAN, ConjugationForm.PLAIN_NEGATIVE, "泳がない", "およがない", ConjugationRule.GODAN_A_STEM_NAI),
                row("泳ぐ", "およぐ", WordClass.GODAN, ConjugationForm.PLAIN_PAST, "泳いだ", "およいだ", ConjugationRule.GODAN_GU_TA_IDA),
                row("泳ぐ", "およぐ", WordClass.GODAN, ConjugationForm.PLAIN_PAST_NEGATIVE, "泳がなかった", "およがなかった", ConjugationRule.GODAN_A_STEM_NAI),
                row("泳ぐ", "およぐ", WordClass.GODAN, ConjugationForm.TE_FORM, "泳いで", "およいで", ConjugationRule.GODAN_GU_TE_IDE),
                row("泳ぐ", "およぐ", WordClass.GODAN, ConjugationForm.POTENTIAL, "泳げる", "およげる", ConjugationRule.GODAN_E_STEM_POTENTIAL),
                row("泳ぐ", "およぐ", WordClass.GODAN, ConjugationForm.PASSIVE, "泳がれる", "およがれる", ConjugationRule.GODAN_A_STEM_PASSIVE),
                row("泳ぐ", "およぐ", WordClass.GODAN, ConjugationForm.CAUSATIVE, "泳がせる", "およがせる", ConjugationRule.GODAN_A_STEM_CAUSATIVE),
                row("泳ぐ", "およぐ", WordClass.GODAN, ConjugationForm.CAUSATIVE_PASSIVE, "泳がせられる", "およがせられる", ConjugationRule.GODAN_A_STEM_CAUSATIVE_PASSIVE),
                row("泳ぐ", "およぐ", WordClass.GODAN, ConjugationForm.VOLITIONAL, "泳ごう", "およごう", ConjugationRule.GODAN_O_STEM_VOLITIONAL),
                row("泳ぐ", "およぐ", WordClass.GODAN, ConjugationForm.IMPERATIVE, "泳げ", "およげ", ConjugationRule.GODAN_E_STEM_IMPERATIVE),
                row("泳ぐ", "およぐ", WordClass.GODAN, ConjugationForm.CONDITIONAL_BA, "泳げば", "およげば", ConjugationRule.GODAN_E_STEM_BA),
                row("泳ぐ", "およぐ", WordClass.GODAN, ConjugationForm.CONDITIONAL_TARA, "泳いだら", "およいだら", ConjugationRule.GODAN_GU_TA_IDA),
                row("泳ぐ", "およぐ", WordClass.GODAN, ConjugationForm.DESIRE_TAI, "泳ぎたい", "およぎたい", ConjugationRule.GODAN_I_STEM_TAI),

                // 3. 話す (はなす, GODAN - SU)
                row("話す", "はなす", WordClass.GODAN, ConjugationForm.POLITE_PRESENT, "話します", "はなします", ConjugationRule.GODAN_I_STEM_MASU),
                row("話す", "はなす", WordClass.GODAN, ConjugationForm.POLITE_NEGATIVE, "話しません", "はなしません", ConjugationRule.GODAN_I_STEM_MASU),
                row("話す", "はなす", WordClass.GODAN, ConjugationForm.POLITE_PAST, "話しました", "はなしました", ConjugationRule.GODAN_I_STEM_MASU),
                row("話す", "はなす", WordClass.GODAN, ConjugationForm.POLITE_PAST_NEGATIVE, "話しませんでした", "はなしませんでした", ConjugationRule.GODAN_I_STEM_MASU),
                row("話す", "はなす", WordClass.GODAN, ConjugationForm.PLAIN_NEGATIVE, "話さない", "はなさない", ConjugationRule.GODAN_A_STEM_NAI),
                row("話す", "はなす", WordClass.GODAN, ConjugationForm.PLAIN_PAST, "話した", "はなした", ConjugationRule.GODAN_SU_TA_SHITA),
                row("話す", "はなす", WordClass.GODAN, ConjugationForm.PLAIN_PAST_NEGATIVE, "話さなかった", "はなさなかった", ConjugationRule.GODAN_A_STEM_NAI),
                row("話す", "はなす", WordClass.GODAN, ConjugationForm.TE_FORM, "話して", "はなして", ConjugationRule.GODAN_SU_TE_SHITE),
                row("話す", "はなす", WordClass.GODAN, ConjugationForm.POTENTIAL, "話せる", "はなせる", ConjugationRule.GODAN_E_STEM_POTENTIAL),
                row("話す", "はなす", WordClass.GODAN, ConjugationForm.PASSIVE, "話される", "はなされる", ConjugationRule.GODAN_A_STEM_PASSIVE),
                row("話す", "はなす", WordClass.GODAN, ConjugationForm.CAUSATIVE, "話させる", "はなさせる", ConjugationRule.GODAN_A_STEM_CAUSATIVE),
                row("話す", "はなす", WordClass.GODAN, ConjugationForm.CAUSATIVE_PASSIVE, "話させられる", "はなさせられる", ConjugationRule.GODAN_A_STEM_CAUSATIVE_PASSIVE),
                row("話す", "はなす", WordClass.GODAN, ConjugationForm.VOLITIONAL, "話そう", "はなそう", ConjugationRule.GODAN_O_STEM_VOLITIONAL),
                row("話す", "はなす", WordClass.GODAN, ConjugationForm.IMPERATIVE, "話せ", "はなせ", ConjugationRule.GODAN_E_STEM_IMPERATIVE),
                row("話す", "はなす", WordClass.GODAN, ConjugationForm.CONDITIONAL_BA, "話せば", "はなせば", ConjugationRule.GODAN_E_STEM_BA),
                row("話す", "はなす", WordClass.GODAN, ConjugationForm.CONDITIONAL_TARA, "話したら", "はなしたら", ConjugationRule.GODAN_SU_TA_SHITA),
                row("話す", "はなす", WordClass.GODAN, ConjugationForm.DESIRE_TAI, "話したい", "はなしたい", ConjugationRule.GODAN_I_STEM_TAI),

                // 4. 待つ (まつ, GODAN - TSU)
                row("待つ", "まつ", WordClass.GODAN, ConjugationForm.POLITE_PRESENT, "待ちます", "まちます", ConjugationRule.GODAN_I_STEM_MASU),
                row("待つ", "まつ", WordClass.GODAN, ConjugationForm.POLITE_NEGATIVE, "待ちません", "まちません", ConjugationRule.GODAN_I_STEM_MASU),
                row("待つ", "まつ", WordClass.GODAN, ConjugationForm.POLITE_PAST, "待ちました", "まちました", ConjugationRule.GODAN_I_STEM_MASU),
                row("待つ", "まつ", WordClass.GODAN, ConjugationForm.POLITE_PAST_NEGATIVE, "待ちませんでした", "まちませんでした", ConjugationRule.GODAN_I_STEM_MASU),
                row("待つ", "まつ", WordClass.GODAN, ConjugationForm.PLAIN_NEGATIVE, "待たない", "またない", ConjugationRule.GODAN_A_STEM_NAI),
                row("待つ", "まつ", WordClass.GODAN, ConjugationForm.PLAIN_PAST, "待った", "まった", ConjugationRule.GODAN_U_TSU_RU_TA_TTA),
                row("待つ", "まつ", WordClass.GODAN, ConjugationForm.PLAIN_PAST_NEGATIVE, "待たなかった", "またなかった", ConjugationRule.GODAN_A_STEM_NAI),
                row("待つ", "まつ", WordClass.GODAN, ConjugationForm.TE_FORM, "待って", "まって", ConjugationRule.GODAN_U_TSU_RU_TE_TTE),
                row("待つ", "まつ", WordClass.GODAN, ConjugationForm.POTENTIAL, "待てる", "まてる", ConjugationRule.GODAN_E_STEM_POTENTIAL),
                row("待つ", "まつ", WordClass.GODAN, ConjugationForm.PASSIVE, "待たれる", "またれる", ConjugationRule.GODAN_A_STEM_PASSIVE),
                row("待つ", "まつ", WordClass.GODAN, ConjugationForm.CAUSATIVE, "待たせる", "またせる", ConjugationRule.GODAN_A_STEM_CAUSATIVE),
                row("待つ", "まつ", WordClass.GODAN, ConjugationForm.CAUSATIVE_PASSIVE, "待たせられる", "またせられる", ConjugationRule.GODAN_A_STEM_CAUSATIVE_PASSIVE),
                row("待つ", "まつ", WordClass.GODAN, ConjugationForm.VOLITIONAL, "待とう", "まとう", ConjugationRule.GODAN_O_STEM_VOLITIONAL),
                row("待つ", "まつ", WordClass.GODAN, ConjugationForm.IMPERATIVE, "待て", "まて", ConjugationRule.GODAN_E_STEM_IMPERATIVE),
                row("待つ", "まつ", WordClass.GODAN, ConjugationForm.CONDITIONAL_BA, "待てば", "まてば", ConjugationRule.GODAN_E_STEM_BA),
                row("待つ", "まつ", WordClass.GODAN, ConjugationForm.CONDITIONAL_TARA, "待ったら", "まったら", ConjugationRule.GODAN_U_TSU_RU_TA_TTA),
                row("待つ", "まつ", WordClass.GODAN, ConjugationForm.DESIRE_TAI, "待ちたい", "まちたい", ConjugationRule.GODAN_I_STEM_TAI),

                // 5. 死ぬ (しぬ, GODAN - NU)
                row("死ぬ", "しぬ", WordClass.GODAN, ConjugationForm.POLITE_PRESENT, "死にます", "しにます", ConjugationRule.GODAN_I_STEM_MASU),
                row("死ぬ", "しぬ", WordClass.GODAN, ConjugationForm.POLITE_NEGATIVE, "死にません", "しにません", ConjugationRule.GODAN_I_STEM_MASU),
                row("死ぬ", "しぬ", WordClass.GODAN, ConjugationForm.POLITE_PAST, "死にました", "しにました", ConjugationRule.GODAN_I_STEM_MASU),
                row("死ぬ", "しぬ", WordClass.GODAN, ConjugationForm.POLITE_PAST_NEGATIVE, "死にませんでした", "しにませんでした", ConjugationRule.GODAN_I_STEM_MASU),
                row("死ぬ", "しぬ", WordClass.GODAN, ConjugationForm.PLAIN_NEGATIVE, "死なない", "しなない", ConjugationRule.GODAN_A_STEM_NAI),
                row("死ぬ", "しぬ", WordClass.GODAN, ConjugationForm.PLAIN_PAST, "死んだ", "しんだ", ConjugationRule.GODAN_NU_BU_MU_TA_NDA),
                row("死ぬ", "しぬ", WordClass.GODAN, ConjugationForm.PLAIN_PAST_NEGATIVE, "死ななかった", "しななかった", ConjugationRule.GODAN_A_STEM_NAI),
                row("死ぬ", "しぬ", WordClass.GODAN, ConjugationForm.TE_FORM, "死んで", "しんで", ConjugationRule.GODAN_NU_BU_MU_TE_NDE),
                row("死ぬ", "しぬ", WordClass.GODAN, ConjugationForm.POTENTIAL, "死ねる", "しねる", ConjugationRule.GODAN_E_STEM_POTENTIAL),
                row("死ぬ", "しぬ", WordClass.GODAN, ConjugationForm.PASSIVE, "死なれる", "しなれる", ConjugationRule.GODAN_A_STEM_PASSIVE),
                row("死ぬ", "しぬ", WordClass.GODAN, ConjugationForm.CAUSATIVE, "死なせる", "しなせる", ConjugationRule.GODAN_A_STEM_CAUSATIVE),
                row("死ぬ", "しぬ", WordClass.GODAN, ConjugationForm.CAUSATIVE_PASSIVE, "死なせられる", "しなせられる", ConjugationRule.GODAN_A_STEM_CAUSATIVE_PASSIVE),
                row("死ぬ", "しぬ", WordClass.GODAN, ConjugationForm.VOLITIONAL, "死のう", "しのう", ConjugationRule.GODAN_O_STEM_VOLITIONAL),
                row("死ぬ", "しぬ", WordClass.GODAN, ConjugationForm.IMPERATIVE, "死ね", "しね", ConjugationRule.GODAN_E_STEM_IMPERATIVE),
                row("死ぬ", "しぬ", WordClass.GODAN, ConjugationForm.CONDITIONAL_BA, "死ねば", "しねば", ConjugationRule.GODAN_E_STEM_BA),
                row("死ぬ", "しぬ", WordClass.GODAN, ConjugationForm.CONDITIONAL_TARA, "死んだら", "しんだら", ConjugationRule.GODAN_NU_BU_MU_TA_NDA),
                row("死ぬ", "しぬ", WordClass.GODAN, ConjugationForm.DESIRE_TAI, "死にたい", "しにたい", ConjugationRule.GODAN_I_STEM_TAI),

                // 6. 遊ぶ (あそぶ, GODAN - BU)
                row("遊ぶ", "あそぶ", WordClass.GODAN, ConjugationForm.POLITE_PRESENT, "遊びます", "あそびます", ConjugationRule.GODAN_I_STEM_MASU),
                row("遊ぶ", "あそぶ", WordClass.GODAN, ConjugationForm.POLITE_NEGATIVE, "遊びません", "あそびません", ConjugationRule.GODAN_I_STEM_MASU),
                row("遊ぶ", "あそぶ", WordClass.GODAN, ConjugationForm.POLITE_PAST, "遊びました", "あそびました", ConjugationRule.GODAN_I_STEM_MASU),
                row("遊ぶ", "あそぶ", WordClass.GODAN, ConjugationForm.POLITE_PAST_NEGATIVE, "遊びませんでした", "あそびませんでした", ConjugationRule.GODAN_I_STEM_MASU),
                row("遊ぶ", "あそぶ", WordClass.GODAN, ConjugationForm.PLAIN_NEGATIVE, "遊ばない", "あそばない", ConjugationRule.GODAN_A_STEM_NAI),
                row("遊ぶ", "あそぶ", WordClass.GODAN, ConjugationForm.PLAIN_PAST, "遊んだ", "あそんだ", ConjugationRule.GODAN_NU_BU_MU_TA_NDA),
                row("遊ぶ", "あそぶ", WordClass.GODAN, ConjugationForm.PLAIN_PAST_NEGATIVE, "遊ばなかった", "あそばなかった", ConjugationRule.GODAN_A_STEM_NAI),
                row("遊ぶ", "あそぶ", WordClass.GODAN, ConjugationForm.TE_FORM, "遊んで", "あそんで", ConjugationRule.GODAN_NU_BU_MU_TE_NDE),
                row("遊ぶ", "あそぶ", WordClass.GODAN, ConjugationForm.POTENTIAL, "遊べる", "あそべる", ConjugationRule.GODAN_E_STEM_POTENTIAL),
                row("遊ぶ", "あそぶ", WordClass.GODAN, ConjugationForm.PASSIVE, "遊ばれる", "あそばれる", ConjugationRule.GODAN_A_STEM_PASSIVE),
                row("遊ぶ", "あそぶ", WordClass.GODAN, ConjugationForm.CAUSATIVE, "遊ばせる", "あそばせる", ConjugationRule.GODAN_A_STEM_CAUSATIVE),
                row("遊ぶ", "あそぶ", WordClass.GODAN, ConjugationForm.CAUSATIVE_PASSIVE, "遊ばせられる", "あそばせられる", ConjugationRule.GODAN_A_STEM_CAUSATIVE_PASSIVE),
                row("遊ぶ", "あそぶ", WordClass.GODAN, ConjugationForm.VOLITIONAL, "遊ぼう", "あそぼう", ConjugationRule.GODAN_O_STEM_VOLITIONAL),
                row("遊ぶ", "あそぶ", WordClass.GODAN, ConjugationForm.IMPERATIVE, "遊べ", "あそべ", ConjugationRule.GODAN_E_STEM_IMPERATIVE),
                row("遊ぶ", "あそぶ", WordClass.GODAN, ConjugationForm.CONDITIONAL_BA, "遊べば", "あそべば", ConjugationRule.GODAN_E_STEM_BA),
                row("遊ぶ", "あそぶ", WordClass.GODAN, ConjugationForm.CONDITIONAL_TARA, "遊んだら", "あそんだら", ConjugationRule.GODAN_NU_BU_MU_TA_NDA),
                row("遊ぶ", "あそぶ", WordClass.GODAN, ConjugationForm.DESIRE_TAI, "遊びたい", "あそびたい", ConjugationRule.GODAN_I_STEM_TAI),

                // 7. 読む (よむ, GODAN - MU)
                row("読む", "よむ", WordClass.GODAN, ConjugationForm.POLITE_PRESENT, "読みます", "よみます", ConjugationRule.GODAN_I_STEM_MASU),
                row("読む", "よむ", WordClass.GODAN, ConjugationForm.POLITE_NEGATIVE, "読みません", "よみません", ConjugationRule.GODAN_I_STEM_MASU),
                row("読む", "よむ", WordClass.GODAN, ConjugationForm.POLITE_PAST, "読みました", "よみました", ConjugationRule.GODAN_I_STEM_MASU),
                row("読む", "よむ", WordClass.GODAN, ConjugationForm.POLITE_PAST_NEGATIVE, "読みませんでした", "よみませんでした", ConjugationRule.GODAN_I_STEM_MASU),
                row("読む", "よむ", WordClass.GODAN, ConjugationForm.PLAIN_NEGATIVE, "読まない", "よまない", ConjugationRule.GODAN_A_STEM_NAI),
                row("読む", "よむ", WordClass.GODAN, ConjugationForm.PLAIN_PAST, "読んだ", "よんだ", ConjugationRule.GODAN_NU_BU_MU_TA_NDA),
                row("読む", "よむ", WordClass.GODAN, ConjugationForm.PLAIN_PAST_NEGATIVE, "読まなかった", "よまなかった", ConjugationRule.GODAN_A_STEM_NAI),
                row("読む", "よむ", WordClass.GODAN, ConjugationForm.TE_FORM, "読んで", "よんで", ConjugationRule.GODAN_NU_BU_MU_TE_NDE),
                row("読む", "よむ", WordClass.GODAN, ConjugationForm.POTENTIAL, "読める", "よめる", ConjugationRule.GODAN_E_STEM_POTENTIAL),
                row("読む", "よむ", WordClass.GODAN, ConjugationForm.PASSIVE, "読まれる", "よまれる", ConjugationRule.GODAN_A_STEM_PASSIVE),
                row("読む", "よむ", WordClass.GODAN, ConjugationForm.CAUSATIVE, "読ませる", "よませる", ConjugationRule.GODAN_A_STEM_CAUSATIVE),
                row("読む", "よむ", WordClass.GODAN, ConjugationForm.CAUSATIVE_PASSIVE, "読ませられる", "よませられる", ConjugationRule.GODAN_A_STEM_CAUSATIVE_PASSIVE),
                row("読む", "よむ", WordClass.GODAN, ConjugationForm.VOLITIONAL, "読もう", "よもう", ConjugationRule.GODAN_O_STEM_VOLITIONAL),
                row("読む", "よむ", WordClass.GODAN, ConjugationForm.IMPERATIVE, "読め", "よめ", ConjugationRule.GODAN_E_STEM_IMPERATIVE),
                row("読む", "よむ", WordClass.GODAN, ConjugationForm.CONDITIONAL_BA, "読めば", "よめば", ConjugationRule.GODAN_E_STEM_BA),
                row("読む", "よむ", WordClass.GODAN, ConjugationForm.CONDITIONAL_TARA, "読んだら", "よんだら", ConjugationRule.GODAN_NU_BU_MU_TA_NDA),
                row("読む", "よむ", WordClass.GODAN, ConjugationForm.DESIRE_TAI, "読みたい", "よみたい", ConjugationRule.GODAN_I_STEM_TAI),

                // 8. 帰る (かえる, GODAN - RU)
                row("帰る", "かえる", WordClass.GODAN, ConjugationForm.POLITE_PRESENT, "帰ります", "かえります", ConjugationRule.GODAN_I_STEM_MASU),
                row("帰る", "かえる", WordClass.GODAN, ConjugationForm.POLITE_NEGATIVE, "帰りません", "かえりません", ConjugationRule.GODAN_I_STEM_MASU),
                row("帰る", "かえる", WordClass.GODAN, ConjugationForm.POLITE_PAST, "帰りました", "かえりました", ConjugationRule.GODAN_I_STEM_MASU),
                row("帰る", "かえる", WordClass.GODAN, ConjugationForm.POLITE_PAST_NEGATIVE, "帰りませんでした", "かえりませんでした", ConjugationRule.GODAN_I_STEM_MASU),
                row("帰る", "かえる", WordClass.GODAN, ConjugationForm.PLAIN_NEGATIVE, "帰らない", "かえらない", ConjugationRule.GODAN_A_STEM_NAI),
                row("帰る", "かえる", WordClass.GODAN, ConjugationForm.PLAIN_PAST, "帰った", "かえった", ConjugationRule.GODAN_U_TSU_RU_TA_TTA),
                row("帰る", "かえる", WordClass.GODAN, ConjugationForm.PLAIN_PAST_NEGATIVE, "帰らなかった", "かえらなかった", ConjugationRule.GODAN_A_STEM_NAI),
                row("帰る", "かえる", WordClass.GODAN, ConjugationForm.TE_FORM, "帰って", "かえって", ConjugationRule.GODAN_U_TSU_RU_TE_TTE),
                row("帰る", "かえる", WordClass.GODAN, ConjugationForm.POTENTIAL, "帰れる", "かえれる", ConjugationRule.GODAN_E_STEM_POTENTIAL),
                row("帰る", "かえる", WordClass.GODAN, ConjugationForm.PASSIVE, "帰られる", "かえられる", ConjugationRule.GODAN_A_STEM_PASSIVE),
                row("帰る", "かえる", WordClass.GODAN, ConjugationForm.CAUSATIVE, "帰らせる", "かえらせる", ConjugationRule.GODAN_A_STEM_CAUSATIVE),
                row("帰る", "かえる", WordClass.GODAN, ConjugationForm.CAUSATIVE_PASSIVE, "帰らせられる", "かえらせられる", ConjugationRule.GODAN_A_STEM_CAUSATIVE_PASSIVE),
                row("帰る", "かえる", WordClass.GODAN, ConjugationForm.VOLITIONAL, "帰ろう", "かえろう", ConjugationRule.GODAN_O_STEM_VOLITIONAL),
                row("帰る", "かえる", WordClass.GODAN, ConjugationForm.IMPERATIVE, "帰れ", "かえれ", ConjugationRule.GODAN_E_STEM_IMPERATIVE),
                row("帰る", "かえる", WordClass.GODAN, ConjugationForm.CONDITIONAL_BA, "帰れば", "かえれば", ConjugationRule.GODAN_E_STEM_BA),
                row("帰る", "かえる", WordClass.GODAN, ConjugationForm.CONDITIONAL_TARA, "帰ったら", "かえったら", ConjugationRule.GODAN_U_TSU_RU_TA_TTA),
                row("帰る", "かえる", WordClass.GODAN, ConjugationForm.DESIRE_TAI, "帰りたい", "かえりたい", ConjugationRule.GODAN_I_STEM_TAI),

                // 9. 買う (かう, GODAN - U)
                row("買う", "かう", WordClass.GODAN, ConjugationForm.POLITE_PRESENT, "買います", "かいます", ConjugationRule.GODAN_I_STEM_MASU),
                row("買う", "かう", WordClass.GODAN, ConjugationForm.POLITE_NEGATIVE, "買いません", "かいません", ConjugationRule.GODAN_I_STEM_MASU),
                row("買う", "かう", WordClass.GODAN, ConjugationForm.POLITE_PAST, "買いました", "かいました", ConjugationRule.GODAN_I_STEM_MASU),
                row("買う", "かう", WordClass.GODAN, ConjugationForm.POLITE_PAST_NEGATIVE, "買いませんでした", "かいませんでした", ConjugationRule.GODAN_I_STEM_MASU),
                row("買う", "かう", WordClass.GODAN, ConjugationForm.PLAIN_NEGATIVE, "買わない", "かわない", ConjugationRule.GODAN_A_STEM_NAI),
                row("買う", "かう", WordClass.GODAN, ConjugationForm.PLAIN_PAST, "買った", "かった", ConjugationRule.GODAN_U_TSU_RU_TA_TTA),
                row("買う", "かう", WordClass.GODAN, ConjugationForm.PLAIN_PAST_NEGATIVE, "買わなかった", "かわなかった", ConjugationRule.GODAN_A_STEM_NAI),
                row("買う", "かう", WordClass.GODAN, ConjugationForm.TE_FORM, "買って", "かって", ConjugationRule.GODAN_U_TSU_RU_TE_TTE),
                row("買う", "かう", WordClass.GODAN, ConjugationForm.POTENTIAL, "買える", "かえる", ConjugationRule.GODAN_E_STEM_POTENTIAL),
                row("買う", "かう", WordClass.GODAN, ConjugationForm.PASSIVE, "買われる", "かわれる", ConjugationRule.GODAN_A_STEM_PASSIVE),
                row("買う", "かう", WordClass.GODAN, ConjugationForm.CAUSATIVE, "買わせる", "かわせる", ConjugationRule.GODAN_A_STEM_CAUSATIVE),
                row("買う", "かう", WordClass.GODAN, ConjugationForm.CAUSATIVE_PASSIVE, "買わせられる", "かわせられる", ConjugationRule.GODAN_A_STEM_CAUSATIVE_PASSIVE),
                row("買う", "かう", WordClass.GODAN, ConjugationForm.VOLITIONAL, "買おう", "かおう", ConjugationRule.GODAN_O_STEM_VOLITIONAL),
                row("買う", "かう", WordClass.GODAN, ConjugationForm.IMPERATIVE, "買え", "かえ", ConjugationRule.GODAN_E_STEM_IMPERATIVE),
                row("買う", "かう", WordClass.GODAN, ConjugationForm.CONDITIONAL_BA, "買えば", "かえば", ConjugationRule.GODAN_E_STEM_BA),
                row("買う", "かう", WordClass.GODAN, ConjugationForm.CONDITIONAL_TARA, "買ったら", "かったら", ConjugationRule.GODAN_U_TSU_RU_TA_TTA),
                row("買う", "かう", WordClass.GODAN, ConjugationForm.DESIRE_TAI, "買いたい", "かいたい", ConjugationRule.GODAN_I_STEM_TAI),

                // 10. 食べる (たべる, ICHIDAN)
                row("食べる", "たべる", WordClass.ICHIDAN, ConjugationForm.POLITE_PRESENT, "食べます", "たべます", ConjugationRule.ICHIDAN_DROP_RU),
                row("食べる", "たべる", WordClass.ICHIDAN, ConjugationForm.POLITE_NEGATIVE, "食べません", "たべません", ConjugationRule.ICHIDAN_DROP_RU),
                row("食べる", "たべる", WordClass.ICHIDAN, ConjugationForm.POLITE_PAST, "食べました", "たべました", ConjugationRule.ICHIDAN_DROP_RU),
                row("食べる", "たべる", WordClass.ICHIDAN, ConjugationForm.POLITE_PAST_NEGATIVE, "食べませんでした", "たべませんでした", ConjugationRule.ICHIDAN_DROP_RU),
                row("食べる", "たべる", WordClass.ICHIDAN, ConjugationForm.PLAIN_NEGATIVE, "食べない", "たべない", ConjugationRule.ICHIDAN_DROP_RU),
                row("食べる", "たべる", WordClass.ICHIDAN, ConjugationForm.PLAIN_PAST, "食べた", "たべた", ConjugationRule.ICHIDAN_DROP_RU),
                row("食べる", "たべる", WordClass.ICHIDAN, ConjugationForm.PLAIN_PAST_NEGATIVE, "食べなかった", "たべなかった", ConjugationRule.ICHIDAN_DROP_RU),
                row("食べる", "たべる", WordClass.ICHIDAN, ConjugationForm.TE_FORM, "食べて", "たべて", ConjugationRule.ICHIDAN_DROP_RU),
                row("食べる", "たべる", WordClass.ICHIDAN, ConjugationForm.POTENTIAL, "食べられる", "たべられる", ConjugationRule.ICHIDAN_POTENTIAL_RARERU),
                row("食べる", "たべる", WordClass.ICHIDAN, ConjugationForm.PASSIVE, "食べられる", "たべられる", ConjugationRule.ICHIDAN_DROP_RU),
                row("食べる", "たべる", WordClass.ICHIDAN, ConjugationForm.CAUSATIVE, "食べさせる", "たべさせる", ConjugationRule.ICHIDAN_DROP_RU),
                row("食べる", "たべる", WordClass.ICHIDAN, ConjugationForm.CAUSATIVE_PASSIVE, "食べさせられる", "たべさせられる", ConjugationRule.ICHIDAN_DROP_RU),
                row("食べる", "たべる", WordClass.ICHIDAN, ConjugationForm.VOLITIONAL, "食べよう", "たべよう", ConjugationRule.ICHIDAN_DROP_RU),
                row("食べる", "たべる", WordClass.ICHIDAN, ConjugationForm.IMPERATIVE, "食べろ", "たべろ", ConjugationRule.ICHIDAN_DROP_RU),
                row("食べる", "たべる", WordClass.ICHIDAN, ConjugationForm.CONDITIONAL_BA, "食べれば", "たべれば", ConjugationRule.ICHIDAN_DROP_RU),
                row("食べる", "たべる", WordClass.ICHIDAN, ConjugationForm.CONDITIONAL_TARA, "食べたら", "たべたら", ConjugationRule.ICHIDAN_DROP_RU),
                row("食べる", "たべる", WordClass.ICHIDAN, ConjugationForm.DESIRE_TAI, "食べたい", "たべたい", ConjugationRule.ICHIDAN_DROP_RU),

                // 11. 見る (みる, ICHIDAN)
                row("見る", "みる", WordClass.ICHIDAN, ConjugationForm.POLITE_PRESENT, "見ます", "みます", ConjugationRule.ICHIDAN_DROP_RU),
                row("見る", "みる", WordClass.ICHIDAN, ConjugationForm.POLITE_NEGATIVE, "見ません", "みません", ConjugationRule.ICHIDAN_DROP_RU),
                row("見る", "みる", WordClass.ICHIDAN, ConjugationForm.POLITE_PAST, "見ました", "みました", ConjugationRule.ICHIDAN_DROP_RU),
                row("見る", "みる", WordClass.ICHIDAN, ConjugationForm.POLITE_PAST_NEGATIVE, "見ませんでした", "みませんでした", ConjugationRule.ICHIDAN_DROP_RU),
                row("見る", "みる", WordClass.ICHIDAN, ConjugationForm.PLAIN_NEGATIVE, "見ない", "みない", ConjugationRule.ICHIDAN_DROP_RU),
                row("見る", "みる", WordClass.ICHIDAN, ConjugationForm.PLAIN_PAST, "見た", "みた", ConjugationRule.ICHIDAN_DROP_RU),
                row("見る", "みる", WordClass.ICHIDAN, ConjugationForm.PLAIN_PAST_NEGATIVE, "見なかった", "みなかった", ConjugationRule.ICHIDAN_DROP_RU),
                row("見る", "みる", WordClass.ICHIDAN, ConjugationForm.TE_FORM, "見て", "みて", ConjugationRule.ICHIDAN_DROP_RU),
                row("見る", "みる", WordClass.ICHIDAN, ConjugationForm.POTENTIAL, "見られる", "みられる", ConjugationRule.ICHIDAN_POTENTIAL_RARERU),
                row("見る", "みる", WordClass.ICHIDAN, ConjugationForm.PASSIVE, "見られる", "みられる", ConjugationRule.ICHIDAN_DROP_RU),
                row("見る", "みる", WordClass.ICHIDAN, ConjugationForm.CAUSATIVE, "見させる", "みさせる", ConjugationRule.ICHIDAN_DROP_RU),
                row("見る", "みる", WordClass.ICHIDAN, ConjugationForm.CAUSATIVE_PASSIVE, "見させられる", "みさせられる", ConjugationRule.ICHIDAN_DROP_RU),
                row("見る", "みる", WordClass.ICHIDAN, ConjugationForm.VOLITIONAL, "見よう", "みよう", ConjugationRule.ICHIDAN_DROP_RU),
                row("見る", "みる", WordClass.ICHIDAN, ConjugationForm.IMPERATIVE, "見ろ", "みろ", ConjugationRule.ICHIDAN_DROP_RU),
                row("見る", "みる", WordClass.ICHIDAN, ConjugationForm.CONDITIONAL_BA, "見れば", "みれば", ConjugationRule.ICHIDAN_DROP_RU),
                row("見る", "みる", WordClass.ICHIDAN, ConjugationForm.CONDITIONAL_TARA, "見たら", "みたら", ConjugationRule.ICHIDAN_DROP_RU),
                row("見る", "みる", WordClass.ICHIDAN, ConjugationForm.DESIRE_TAI, "見たい", "みたい", ConjugationRule.ICHIDAN_DROP_RU),

                // 12. する (する, SURU)
                row("する", "する", WordClass.SURU, ConjugationForm.POLITE_PRESENT, "します", "します", ConjugationRule.SURU_IRREGULAR),
                row("する", "する", WordClass.SURU, ConjugationForm.POLITE_NEGATIVE, "しません", "しません", ConjugationRule.SURU_IRREGULAR),
                row("する", "する", WordClass.SURU, ConjugationForm.POLITE_PAST, "しました", "しました", ConjugationRule.SURU_IRREGULAR),
                row("する", "する", WordClass.SURU, ConjugationForm.POLITE_PAST_NEGATIVE, "しませんでした", "しませんでした", ConjugationRule.SURU_IRREGULAR),
                row("する", "する", WordClass.SURU, ConjugationForm.PLAIN_NEGATIVE, "しない", "しない", ConjugationRule.SURU_IRREGULAR),
                row("する", "する", WordClass.SURU, ConjugationForm.PLAIN_PAST, "した", "した", ConjugationRule.SURU_IRREGULAR),
                row("する", "する", WordClass.SURU, ConjugationForm.PLAIN_PAST_NEGATIVE, "しなかった", "しなかった", ConjugationRule.SURU_IRREGULAR),
                row("する", "する", WordClass.SURU, ConjugationForm.TE_FORM, "して", "して", ConjugationRule.SURU_IRREGULAR),
                row("する", "する", WordClass.SURU, ConjugationForm.POTENTIAL, "できる", "できる", ConjugationRule.SURU_IRREGULAR),
                row("する", "する", WordClass.SURU, ConjugationForm.PASSIVE, "される", "される", ConjugationRule.SURU_IRREGULAR),
                row("する", "する", WordClass.SURU, ConjugationForm.CAUSATIVE, "させる", "させる", ConjugationRule.SURU_IRREGULAR),
                row("する", "する", WordClass.SURU, ConjugationForm.CAUSATIVE_PASSIVE, "させられる", "させられる", ConjugationRule.SURU_IRREGULAR),
                row("する", "する", WordClass.SURU, ConjugationForm.VOLITIONAL, "しよう", "しよう", ConjugationRule.SURU_IRREGULAR),
                row("する", "する", WordClass.SURU, ConjugationForm.IMPERATIVE, "しろ", "しろ", ConjugationRule.SURU_IRREGULAR),
                row("する", "する", WordClass.SURU, ConjugationForm.CONDITIONAL_BA, "すれば", "すれば", ConjugationRule.SURU_IRREGULAR),
                row("する", "する", WordClass.SURU, ConjugationForm.CONDITIONAL_TARA, "したら", "したら", ConjugationRule.SURU_IRREGULAR),
                row("する", "する", WordClass.SURU, ConjugationForm.DESIRE_TAI, "したい", "したい", ConjugationRule.SURU_IRREGULAR),

                // 13. 勉強する (べんきょうする, SURU)
                row("勉強する", "べんきょうする", WordClass.SURU, ConjugationForm.POLITE_PRESENT, "勉強します", "べんきょうします", ConjugationRule.SURU_IRREGULAR),
                row("勉強する", "べんきょうする", WordClass.SURU, ConjugationForm.POLITE_NEGATIVE, "勉強しません", "べんきょうしません", ConjugationRule.SURU_IRREGULAR),
                row("勉強する", "べんきょうする", WordClass.SURU, ConjugationForm.POLITE_PAST, "勉強しました", "べんきょうしました", ConjugationRule.SURU_IRREGULAR),
                row("勉強する", "べんきょうする", WordClass.SURU, ConjugationForm.POLITE_PAST_NEGATIVE, "勉強しませんでした", "べんきょうしませんでした", ConjugationRule.SURU_IRREGULAR),
                row("勉強する", "べんきょうする", WordClass.SURU, ConjugationForm.PLAIN_NEGATIVE, "勉強しない", "べんきょうしない", ConjugationRule.SURU_IRREGULAR),
                row("勉強する", "べんきょうする", WordClass.SURU, ConjugationForm.PLAIN_PAST, "勉強した", "べんきょうした", ConjugationRule.SURU_IRREGULAR),
                row("勉強する", "べんきょうする", WordClass.SURU, ConjugationForm.PLAIN_PAST_NEGATIVE, "勉強しなかった", "べんきょうしなかった", ConjugationRule.SURU_IRREGULAR),
                row("勉強する", "べんきょうする", WordClass.SURU, ConjugationForm.TE_FORM, "勉強して", "べんきょうして", ConjugationRule.SURU_IRREGULAR),
                row("勉強する", "べんきょうする", WordClass.SURU, ConjugationForm.POTENTIAL, "勉強できる", "べんきょうできる", ConjugationRule.SURU_IRREGULAR),
                row("勉強する", "べんきょうする", WordClass.SURU, ConjugationForm.PASSIVE, "勉強される", "べんきょうされる", ConjugationRule.SURU_IRREGULAR),
                row("勉強する", "べんきょうする", WordClass.SURU, ConjugationForm.CAUSATIVE, "勉強させる", "べんきょうさせる", ConjugationRule.SURU_IRREGULAR),
                row("勉強する", "べんきょうする", WordClass.SURU, ConjugationForm.CAUSATIVE_PASSIVE, "勉強させられる", "べんきょうさせられる", ConjugationRule.SURU_IRREGULAR),
                row("勉強する", "べんきょうする", WordClass.SURU, ConjugationForm.VOLITIONAL, "勉強しよう", "べんきょうしよう", ConjugationRule.SURU_IRREGULAR),
                row("勉強する", "べんきょうする", WordClass.SURU, ConjugationForm.IMPERATIVE, "勉強しろ", "べんきょうしろ", ConjugationRule.SURU_IRREGULAR),
                row("勉強する", "べんきょうする", WordClass.SURU, ConjugationForm.CONDITIONAL_BA, "勉強すれば", "べんきょうすれば", ConjugationRule.SURU_IRREGULAR),
                row("勉強する", "べんきょうする", WordClass.SURU, ConjugationForm.CONDITIONAL_TARA, "勉強したら", "べんきょうしたら", ConjugationRule.SURU_IRREGULAR),
                row("勉強する", "べんきょうする", WordClass.SURU, ConjugationForm.DESIRE_TAI, "勉強したい", "べんきょうしたい", ConjugationRule.SURU_IRREGULAR),

                // 14. 来る (くる, KURU - giữ nguyên chữ Hán 来 trong khi cách đọc đổi く/こ/き)
                row("来る", "くる", WordClass.KURU, ConjugationForm.POLITE_PRESENT, "来ます", "きます", ConjugationRule.KURU_IRREGULAR),
                row("来る", "くる", WordClass.KURU, ConjugationForm.POLITE_NEGATIVE, "来ません", "きません", ConjugationRule.KURU_IRREGULAR),
                row("来る", "くる", WordClass.KURU, ConjugationForm.POLITE_PAST, "来ました", "きました", ConjugationRule.KURU_IRREGULAR),
                row("来る", "くる", WordClass.KURU, ConjugationForm.POLITE_PAST_NEGATIVE, "来ませんでした", "きませんでした", ConjugationRule.KURU_IRREGULAR),
                row("来る", "くる", WordClass.KURU, ConjugationForm.PLAIN_NEGATIVE, "来ない", "こない", ConjugationRule.KURU_IRREGULAR),
                row("来る", "くる", WordClass.KURU, ConjugationForm.PLAIN_PAST, "来た", "きた", ConjugationRule.KURU_IRREGULAR),
                row("来る", "くる", WordClass.KURU, ConjugationForm.PLAIN_PAST_NEGATIVE, "来なかった", "こなかった", ConjugationRule.KURU_IRREGULAR),
                row("来る", "くる", WordClass.KURU, ConjugationForm.TE_FORM, "来て", "きて", ConjugationRule.KURU_IRREGULAR),
                row("来る", "くる", WordClass.KURU, ConjugationForm.POTENTIAL, "来られる", "こられる", ConjugationRule.KURU_IRREGULAR),
                row("来る", "くる", WordClass.KURU, ConjugationForm.PASSIVE, "来られる", "こられる", ConjugationRule.KURU_IRREGULAR),
                row("来る", "くる", WordClass.KURU, ConjugationForm.CAUSATIVE, "来させる", "こさせる", ConjugationRule.KURU_IRREGULAR),
                row("来る", "くる", WordClass.KURU, ConjugationForm.CAUSATIVE_PASSIVE, "来させられる", "こさせられる", ConjugationRule.KURU_IRREGULAR),
                row("来る", "くる", WordClass.KURU, ConjugationForm.VOLITIONAL, "来よう", "こよう", ConjugationRule.KURU_IRREGULAR),
                row("来る", "くる", WordClass.KURU, ConjugationForm.IMPERATIVE, "来い", "こい", ConjugationRule.KURU_IRREGULAR),
                row("来る", "くる", WordClass.KURU, ConjugationForm.CONDITIONAL_BA, "来れば", "くれば", ConjugationRule.KURU_IRREGULAR),
                row("来る", "くる", WordClass.KURU, ConjugationForm.CONDITIONAL_TARA, "来たら", "きたら", ConjugationRule.KURU_IRREGULAR),
                row("来る", "くる", WordClass.KURU, ConjugationForm.DESIRE_TAI, "来たい", "きたい", ConjugationRule.KURU_IRREGULAR),

                // 15. 行く (いく, GODAN - ngoại lệ て/た/たら thành って/った/ったら)
                row("行く", "いく", WordClass.GODAN, ConjugationForm.POLITE_PRESENT, "行きます", "いきます", ConjugationRule.GODAN_I_STEM_MASU),
                row("行く", "いく", WordClass.GODAN, ConjugationForm.POLITE_NEGATIVE, "行きません", "いきません", ConjugationRule.GODAN_I_STEM_MASU),
                row("行く", "いく", WordClass.GODAN, ConjugationForm.POLITE_PAST, "行きました", "いきました", ConjugationRule.GODAN_I_STEM_MASU),
                row("行く", "いく", WordClass.GODAN, ConjugationForm.POLITE_PAST_NEGATIVE, "行きませんでした", "いきませんでした", ConjugationRule.GODAN_I_STEM_MASU),
                row("行く", "いく", WordClass.GODAN, ConjugationForm.PLAIN_NEGATIVE, "行かない", "いかない", ConjugationRule.GODAN_A_STEM_NAI),
                row("行く", "いく", WordClass.GODAN, ConjugationForm.PLAIN_PAST, "行った", "いった", ConjugationRule.EXCEPTION_IKU_TE_TA),
                row("行く", "いく", WordClass.GODAN, ConjugationForm.PLAIN_PAST_NEGATIVE, "行かなかった", "いかなかった", ConjugationRule.GODAN_A_STEM_NAI),
                row("行く", "いく", WordClass.GODAN, ConjugationForm.TE_FORM, "行って", "いって", ConjugationRule.EXCEPTION_IKU_TE_TA),
                row("行く", "いく", WordClass.GODAN, ConjugationForm.POTENTIAL, "行ける", "いける", ConjugationRule.GODAN_E_STEM_POTENTIAL),
                row("行く", "いく", WordClass.GODAN, ConjugationForm.PASSIVE, "行かれる", "いかれる", ConjugationRule.GODAN_A_STEM_PASSIVE),
                row("行く", "いく", WordClass.GODAN, ConjugationForm.CAUSATIVE, "行かせる", "いかせる", ConjugationRule.GODAN_A_STEM_CAUSATIVE),
                row("行く", "いく", WordClass.GODAN, ConjugationForm.CAUSATIVE_PASSIVE, "行かせられる", "いかせられる", ConjugationRule.GODAN_A_STEM_CAUSATIVE_PASSIVE),
                row("行く", "いく", WordClass.GODAN, ConjugationForm.VOLITIONAL, "行こう", "いこう", ConjugationRule.GODAN_O_STEM_VOLITIONAL),
                row("行く", "いく", WordClass.GODAN, ConjugationForm.IMPERATIVE, "行け", "いけ", ConjugationRule.GODAN_E_STEM_IMPERATIVE),
                row("行く", "いく", WordClass.GODAN, ConjugationForm.CONDITIONAL_BA, "行けば", "いけば", ConjugationRule.GODAN_E_STEM_BA),
                row("行く", "いく", WordClass.GODAN, ConjugationForm.CONDITIONAL_TARA, "行ったら", "いったら", ConjugationRule.EXCEPTION_IKU_TE_TA),
                row("行く", "いく", WordClass.GODAN, ConjugationForm.DESIRE_TAI, "行きたい", "いきたい", ConjugationRule.GODAN_I_STEM_TAI),

                // 16. ある (ある, GODAN - ngoại lệ phủ định ない / なかった)
                row("ある", "ある", WordClass.GODAN, ConjugationForm.POLITE_PRESENT, "あります", "あります", ConjugationRule.GODAN_I_STEM_MASU),
                row("ある", "ある", WordClass.GODAN, ConjugationForm.POLITE_NEGATIVE, "ありません", "ありません", ConjugationRule.GODAN_I_STEM_MASU),
                row("ある", "ある", WordClass.GODAN, ConjugationForm.POLITE_PAST, "ありました", "ありました", ConjugationRule.GODAN_I_STEM_MASU),
                row("ある", "ある", WordClass.GODAN, ConjugationForm.POLITE_PAST_NEGATIVE, "ありませんでした", "ありませんでした", ConjugationRule.GODAN_I_STEM_MASU),
                row("ある", "ある", WordClass.GODAN, ConjugationForm.PLAIN_NEGATIVE, "ない", "ない", ConjugationRule.EXCEPTION_ARU_NEGATIVE),
                row("ある", "ある", WordClass.GODAN, ConjugationForm.PLAIN_PAST, "あった", "あった", ConjugationRule.GODAN_U_TSU_RU_TA_TTA),
                row("ある", "ある", WordClass.GODAN, ConjugationForm.PLAIN_PAST_NEGATIVE, "なかった", "なかった", ConjugationRule.EXCEPTION_ARU_NEGATIVE),
                row("ある", "ある", WordClass.GODAN, ConjugationForm.TE_FORM, "あって", "あって", ConjugationRule.GODAN_U_TSU_RU_TE_TTE),
                row("ある", "ある", WordClass.GODAN, ConjugationForm.POTENTIAL, "あれる", "あれる", ConjugationRule.GODAN_E_STEM_POTENTIAL),
                row("ある", "ある", WordClass.GODAN, ConjugationForm.PASSIVE, "あられる", "あられる", ConjugationRule.GODAN_A_STEM_PASSIVE),
                row("ある", "ある", WordClass.GODAN, ConjugationForm.CAUSATIVE, "あらせる", "あらせる", ConjugationRule.GODAN_A_STEM_CAUSATIVE),
                row("ある", "ある", WordClass.GODAN, ConjugationForm.CAUSATIVE_PASSIVE, "あらせられる", "あらせられる", ConjugationRule.GODAN_A_STEM_CAUSATIVE_PASSIVE),
                row("ある", "ある", WordClass.GODAN, ConjugationForm.VOLITIONAL, "あろう", "あろう", ConjugationRule.GODAN_O_STEM_VOLITIONAL),
                row("ある", "ある", WordClass.GODAN, ConjugationForm.IMPERATIVE, "あれ", "あれ", ConjugationRule.GODAN_E_STEM_IMPERATIVE),
                row("ある", "ある", WordClass.GODAN, ConjugationForm.CONDITIONAL_BA, "あれば", "あれば", ConjugationRule.GODAN_E_STEM_BA),
                row("ある", "ある", WordClass.GODAN, ConjugationForm.CONDITIONAL_TARA, "あったら", "あったら", ConjugationRule.GODAN_U_TSU_RU_TA_TTA),
                row("ある", "ある", WordClass.GODAN, ConjugationForm.DESIRE_TAI, "ありたい", "ありたい", ConjugationRule.GODAN_I_STEM_TAI),

                // 17. 問う (とう, GODAN - ngoại lệ u-onbin 問うて / 問うた / 問うたら)
                row("問う", "とう", WordClass.GODAN, ConjugationForm.POLITE_PRESENT, "問います", "といます", ConjugationRule.GODAN_I_STEM_MASU),
                row("問う", "とう", WordClass.GODAN, ConjugationForm.POLITE_NEGATIVE, "問いません", "といません", ConjugationRule.GODAN_I_STEM_MASU),
                row("問う", "とう", WordClass.GODAN, ConjugationForm.POLITE_PAST, "問いました", "といました", ConjugationRule.GODAN_I_STEM_MASU),
                row("問う", "とう", WordClass.GODAN, ConjugationForm.POLITE_PAST_NEGATIVE, "問いませんでした", "といませんでした", ConjugationRule.GODAN_I_STEM_MASU),
                row("問う", "とう", WordClass.GODAN, ConjugationForm.PLAIN_NEGATIVE, "問わない", "とわない", ConjugationRule.GODAN_A_STEM_NAI),
                row("問う", "とう", WordClass.GODAN, ConjugationForm.PLAIN_PAST, "問うた", "とうた", ConjugationRule.EXCEPTION_TOU_KOU_U_ONBIN),
                row("問う", "とう", WordClass.GODAN, ConjugationForm.PLAIN_PAST_NEGATIVE, "問わなかった", "とわなかった", ConjugationRule.GODAN_A_STEM_NAI),
                row("問う", "とう", WordClass.GODAN, ConjugationForm.TE_FORM, "問うて", "とうて", ConjugationRule.EXCEPTION_TOU_KOU_U_ONBIN),
                row("問う", "とう", WordClass.GODAN, ConjugationForm.POTENTIAL, "問える", "とえる", ConjugationRule.GODAN_E_STEM_POTENTIAL),
                row("問う", "とう", WordClass.GODAN, ConjugationForm.PASSIVE, "問われる", "とわれる", ConjugationRule.GODAN_A_STEM_PASSIVE),
                row("問う", "とう", WordClass.GODAN, ConjugationForm.CAUSATIVE, "問わせる", "とわせる", ConjugationRule.GODAN_A_STEM_CAUSATIVE),
                row("問う", "とう", WordClass.GODAN, ConjugationForm.CAUSATIVE_PASSIVE, "問わせられる", "とわせられる", ConjugationRule.GODAN_A_STEM_CAUSATIVE_PASSIVE),
                row("問う", "とう", WordClass.GODAN, ConjugationForm.VOLITIONAL, "問おう", "とおう", ConjugationRule.GODAN_O_STEM_VOLITIONAL),
                row("問う", "とう", WordClass.GODAN, ConjugationForm.IMPERATIVE, "問え", "とえ", ConjugationRule.GODAN_E_STEM_IMPERATIVE),
                row("問う", "とう", WordClass.GODAN, ConjugationForm.CONDITIONAL_BA, "問えば", "とえば", ConjugationRule.GODAN_E_STEM_BA),
                row("問う", "とう", WordClass.GODAN, ConjugationForm.CONDITIONAL_TARA, "問うたら", "とうたら", ConjugationRule.EXCEPTION_TOU_KOU_U_ONBIN),
                row("問う", "とう", WordClass.GODAN, ConjugationForm.DESIRE_TAI, "問いたい", "といたい", ConjugationRule.GODAN_I_STEM_TAI),

                // 18. いらっしゃる (いらっしゃる, GODAN - ngoại lệ kính ngữ gốc lịch sự い và mệnh lệnh い)
                row("いらっしゃる", "いらっしゃる", WordClass.GODAN, ConjugationForm.POLITE_PRESENT, "いらっしゃいます", "いらっしゃいます", ConjugationRule.EXCEPTION_HONORIFIC_GODAN_POLITE),
                row("いらっしゃる", "いらっしゃる", WordClass.GODAN, ConjugationForm.POLITE_NEGATIVE, "いらっしゃいません", "いらっしゃいません", ConjugationRule.EXCEPTION_HONORIFIC_GODAN_POLITE),
                row("いらっしゃる", "いらっしゃる", WordClass.GODAN, ConjugationForm.POLITE_PAST, "いらっしゃいました", "いらっしゃいました", ConjugationRule.EXCEPTION_HONORIFIC_GODAN_POLITE),
                row("いらっしゃる", "いらっしゃる", WordClass.GODAN, ConjugationForm.POLITE_PAST_NEGATIVE, "いらっしゃいませんでした", "いらっしゃいませんでした", ConjugationRule.EXCEPTION_HONORIFIC_GODAN_POLITE),
                row("いらっしゃる", "いらっしゃる", WordClass.GODAN, ConjugationForm.PLAIN_NEGATIVE, "いらっしゃらない", "いらっしゃらない", ConjugationRule.GODAN_A_STEM_NAI),
                row("いらっしゃる", "いらっしゃる", WordClass.GODAN, ConjugationForm.PLAIN_PAST, "いらっしゃった", "いらっしゃった", ConjugationRule.GODAN_U_TSU_RU_TA_TTA),
                row("いらっしゃる", "いらっしゃる", WordClass.GODAN, ConjugationForm.PLAIN_PAST_NEGATIVE, "いらっしゃらなかった", "いらっしゃらなかった", ConjugationRule.GODAN_A_STEM_NAI),
                row("いらっしゃる", "いらっしゃる", WordClass.GODAN, ConjugationForm.TE_FORM, "いらっしゃって", "いらっしゃって", ConjugationRule.GODAN_U_TSU_RU_TE_TTE),
                row("いらっしゃる", "いらっしゃる", WordClass.GODAN, ConjugationForm.POTENTIAL, "いらっしゃれる", "いらっしゃれる", ConjugationRule.GODAN_E_STEM_POTENTIAL),
                row("いらっしゃる", "いらっしゃる", WordClass.GODAN, ConjugationForm.PASSIVE, "いらっしゃられる", "いらっしゃられる", ConjugationRule.GODAN_A_STEM_PASSIVE),
                row("いらっしゃる", "いらっしゃる", WordClass.GODAN, ConjugationForm.CAUSATIVE, "いらっしゃらせる", "いらっしゃらせる", ConjugationRule.GODAN_A_STEM_CAUSATIVE),
                row("いらっしゃる", "いらっしゃる", WordClass.GODAN, ConjugationForm.CAUSATIVE_PASSIVE, "いらっしゃらせられる", "いらっしゃらせられる", ConjugationRule.GODAN_A_STEM_CAUSATIVE_PASSIVE),
                row("いらっしゃる", "いらっしゃる", WordClass.GODAN, ConjugationForm.VOLITIONAL, "いらっしゃろう", "いらっしゃろう", ConjugationRule.GODAN_O_STEM_VOLITIONAL),
                row("いらっしゃる", "いらっしゃる", WordClass.GODAN, ConjugationForm.IMPERATIVE, "いらっしゃい", "いらっしゃい", ConjugationRule.EXCEPTION_HONORIFIC_GODAN_IMPERATIVE),
                row("いらっしゃる", "いらっしゃる", WordClass.GODAN, ConjugationForm.CONDITIONAL_BA, "いらっしゃれば", "いらっしゃれば", ConjugationRule.GODAN_E_STEM_BA),
                row("いらっしゃる", "いらっしゃる", WordClass.GODAN, ConjugationForm.CONDITIONAL_TARA, "いらっしゃったら", "いらっしゃったら", ConjugationRule.GODAN_U_TSU_RU_TA_TTA),
                row("いらっしゃる", "いらっしゃる", WordClass.GODAN, ConjugationForm.DESIRE_TAI, "いらっしゃりたい", "いらっしゃりたい", ConjugationRule.GODAN_I_STEM_TAI),

                // 19. 高い (たかい, I_ADJECTIVE - 10 thể)
                row("高い", "たかい", WordClass.I_ADJECTIVE, ConjugationForm.POLITE_PRESENT, "高いです", "たかいです", ConjugationRule.I_ADJECTIVE_POLITE_DESU),
                row("高い", "たかい", WordClass.I_ADJECTIVE, ConjugationForm.POLITE_NEGATIVE, "高くないです", "たかくないです", ConjugationRule.I_ADJECTIVE_DROP_I),
                row("高い", "たかい", WordClass.I_ADJECTIVE, ConjugationForm.POLITE_PAST, "高かったです", "たかかったです", ConjugationRule.I_ADJECTIVE_DROP_I),
                row("高い", "たかい", WordClass.I_ADJECTIVE, ConjugationForm.POLITE_PAST_NEGATIVE, "高くなかったです", "たかくなかったです", ConjugationRule.I_ADJECTIVE_DROP_I),
                row("高い", "たかい", WordClass.I_ADJECTIVE, ConjugationForm.PLAIN_NEGATIVE, "高くない", "たかくない", ConjugationRule.I_ADJECTIVE_DROP_I),
                row("高い", "たかい", WordClass.I_ADJECTIVE, ConjugationForm.PLAIN_PAST, "高かった", "たかかった", ConjugationRule.I_ADJECTIVE_DROP_I),
                row("高い", "たかい", WordClass.I_ADJECTIVE, ConjugationForm.PLAIN_PAST_NEGATIVE, "高くなかった", "たかくなかった", ConjugationRule.I_ADJECTIVE_DROP_I),
                row("高い", "たかい", WordClass.I_ADJECTIVE, ConjugationForm.TE_FORM, "高くて", "たかくて", ConjugationRule.I_ADJECTIVE_DROP_I),
                row("高い", "たかい", WordClass.I_ADJECTIVE, ConjugationForm.CONDITIONAL_BA, "高ければ", "たかければ", ConjugationRule.I_ADJECTIVE_DROP_I),
                row("高い", "たかい", WordClass.I_ADJECTIVE, ConjugationForm.CONDITIONAL_TARA, "高かったら", "たかかったら", ConjugationRule.I_ADJECTIVE_DROP_I),

                // 20. いい (いい, I_ADJECTIVE - ngoại lệ gốc よ)
                row("いい", "いい", WordClass.I_ADJECTIVE, ConjugationForm.POLITE_PRESENT, "いいです", "いいです", ConjugationRule.I_ADJECTIVE_POLITE_DESU),
                row("いい", "いい", WordClass.I_ADJECTIVE, ConjugationForm.POLITE_NEGATIVE, "よくないです", "よくないです", ConjugationRule.EXCEPTION_II_YO_STEM),
                row("いい", "いい", WordClass.I_ADJECTIVE, ConjugationForm.POLITE_PAST, "よかったです", "よかったです", ConjugationRule.EXCEPTION_II_YO_STEM),
                row("いい", "いい", WordClass.I_ADJECTIVE, ConjugationForm.POLITE_PAST_NEGATIVE, "よくなかったです", "よくなかったです", ConjugationRule.EXCEPTION_II_YO_STEM),
                row("いい", "いい", WordClass.I_ADJECTIVE, ConjugationForm.PLAIN_NEGATIVE, "よくない", "よくない", ConjugationRule.EXCEPTION_II_YO_STEM),
                row("いい", "いい", WordClass.I_ADJECTIVE, ConjugationForm.PLAIN_PAST, "よかった", "よかった", ConjugationRule.EXCEPTION_II_YO_STEM),
                row("いい", "いい", WordClass.I_ADJECTIVE, ConjugationForm.PLAIN_PAST_NEGATIVE, "よくなかった", "よくなかった", ConjugationRule.EXCEPTION_II_YO_STEM),
                row("いい", "いい", WordClass.I_ADJECTIVE, ConjugationForm.TE_FORM, "よくて", "よくて", ConjugationRule.EXCEPTION_II_YO_STEM),
                row("いい", "いい", WordClass.I_ADJECTIVE, ConjugationForm.CONDITIONAL_BA, "よければ", "よければ", ConjugationRule.EXCEPTION_II_YO_STEM),
                row("いい", "いい", WordClass.I_ADJECTIVE, ConjugationForm.CONDITIONAL_TARA, "よかったら", "よかったら", ConjugationRule.EXCEPTION_II_YO_STEM),

                // 21. 静か (しずか, NA_ADJECTIVE - 10 thể, sinh じゃない làm dạng chuẩn)
                row("静か", "しずか", WordClass.NA_ADJECTIVE, ConjugationForm.POLITE_PRESENT, "静かです", "しずかです", ConjugationRule.NA_ADJECTIVE_COPULA),
                row("静か", "しずか", WordClass.NA_ADJECTIVE, ConjugationForm.POLITE_NEGATIVE, "静かじゃないです", "しずかじゃないです", ConjugationRule.NA_ADJECTIVE_COPULA),
                row("静か", "しずか", WordClass.NA_ADJECTIVE, ConjugationForm.POLITE_PAST, "静かでした", "しずかでした", ConjugationRule.NA_ADJECTIVE_COPULA),
                row("静か", "しずか", WordClass.NA_ADJECTIVE, ConjugationForm.POLITE_PAST_NEGATIVE, "静かじゃなかったです", "しずかじゃなかったです", ConjugationRule.NA_ADJECTIVE_COPULA),
                row("静か", "しずか", WordClass.NA_ADJECTIVE, ConjugationForm.PLAIN_NEGATIVE, "静かじゃない", "しずかじゃない", ConjugationRule.NA_ADJECTIVE_COPULA),
                row("静か", "しずか", WordClass.NA_ADJECTIVE, ConjugationForm.PLAIN_PAST, "静かだった", "しずかだった", ConjugationRule.NA_ADJECTIVE_COPULA),
                row("静か", "しずか", WordClass.NA_ADJECTIVE, ConjugationForm.PLAIN_PAST_NEGATIVE, "静かじゃなかった", "しずかじゃなかった", ConjugationRule.NA_ADJECTIVE_COPULA),
                row("静か", "しずか", WordClass.NA_ADJECTIVE, ConjugationForm.TE_FORM, "静かで", "しずかで", ConjugationRule.NA_ADJECTIVE_COPULA),
                row("静か", "しずか", WordClass.NA_ADJECTIVE, ConjugationForm.CONDITIONAL_BA, "静かなら", "しずかなら", ConjugationRule.NA_ADJECTIVE_COPULA),
                row("静か", "しずか", WordClass.NA_ADJECTIVE, ConjugationForm.CONDITIONAL_TARA, "静かだったら", "しずかだったら", ConjugationRule.NA_ADJECTIVE_COPULA)
        );
    }

    @Test
    void shouldHandleRemainingMandatoryExceptionsAndKanjiVariants() {
        // 請う (こう) -> 請うて / 請うた / 請うたら
        ConjugationTarget kou = new ConjugationTarget("請う", "こう", WordClass.GODAN);
        assertEquals(new ConjugationResult("請うて", "こうて", ConjugationRule.EXCEPTION_TOU_KOU_U_ONBIN),
                conjugator.conjugate(kou, ConjugationForm.TE_FORM));
        assertEquals(new ConjugationResult("請うた", "こうた", ConjugationRule.EXCEPTION_TOU_KOU_U_ONBIN),
                conjugator.conjugate(kou, ConjugationForm.PLAIN_PAST));
        assertEquals(new ConjugationResult("請うたら", "こうたら", ConjugationRule.EXCEPTION_TOU_KOU_U_ONBIN),
                conjugator.conjugate(kou, ConjugationForm.CONDITIONAL_TARA));

        // Các động từ kính ngữ Ngũ đoạn còn lại: おっしゃる, くださる/下さる, なさる, ござる
        ConjugationTarget ossharu = new ConjugationTarget("おっしゃる", "おっしゃる", WordClass.GODAN);
        assertEquals("おっしゃいます", conjugator.conjugate(ossharu, ConjugationForm.POLITE_PRESENT).surface());
        assertEquals("おっしゃい", conjugator.conjugate(ossharu, ConjugationForm.IMPERATIVE).surface());

        ConjugationTarget kudasaru = new ConjugationTarget("下さる", "くださる", WordClass.GODAN);
        assertEquals(new ConjugationResult("下さいます", "くださいます", ConjugationRule.EXCEPTION_HONORIFIC_GODAN_POLITE),
                conjugator.conjugate(kudasaru, ConjugationForm.POLITE_PRESENT));
        assertEquals(new ConjugationResult("下さい", "ください", ConjugationRule.EXCEPTION_HONORIFIC_GODAN_IMPERATIVE),
                conjugator.conjugate(kudasaru, ConjugationForm.IMPERATIVE));

        ConjugationTarget nasaru = new ConjugationTarget("なさる", "なさる", WordClass.GODAN);
        assertEquals("なさいます", conjugator.conjugate(nasaru, ConjugationForm.POLITE_PRESENT).surface());
        assertEquals("なさい", conjugator.conjugate(nasaru, ConjugationForm.IMPERATIVE).surface());

        ConjugationTarget gozaru = new ConjugationTarget("ござる", "ござる", WordClass.GODAN);
        assertEquals("ございます", conjugator.conjugate(gozaru, ConjugationForm.POLITE_PRESENT).surface());
        assertEquals("ございません", conjugator.conjugate(gozaru, ConjugationForm.POLITE_NEGATIVE).surface());
        assertEquals("ござい", conjugator.conjugate(gozaru, ConjugationForm.IMPERATIVE).surface());

        // 良い (đọc いい) bảo toàn chữ Hán 良 trong khi đọc đổi sang よ
        ConjugationTarget yoiKanji = new ConjugationTarget("良い", "いい", WordClass.I_ADJECTIVE);
        assertEquals(new ConjugationResult("良いです", "いいです", ConjugationRule.I_ADJECTIVE_POLITE_DESU),
                conjugator.conjugate(yoiKanji, ConjugationForm.POLITE_PRESENT));
        assertEquals(new ConjugationResult("良くない", "よくない", ConjugationRule.EXCEPTION_II_YO_STEM),
                conjugator.conjugate(yoiKanji, ConjugationForm.PLAIN_NEGATIVE));
        assertEquals(new ConjugationResult("良かった", "よかった", ConjugationRule.EXCEPTION_II_YO_STEM),
                conjugator.conjugate(yoiKanji, ConjugationForm.PLAIN_PAST));
        assertEquals(new ConjugationResult("良くて", "よくて", ConjugationRule.EXCEPTION_II_YO_STEM),
                conjugator.conjugate(yoiKanji, ConjugationForm.TE_FORM));
        assertEquals(new ConjugationResult("良ければ", "よければ", ConjugationRule.EXCEPTION_II_YO_STEM),
                conjugator.conjugate(yoiKanji, ConjugationForm.CONDITIONAL_BA));
        assertEquals(new ConjugationResult("良かったら", "よかったら", ConjugationRule.EXCEPTION_II_YO_STEM),
                conjugator.conjugate(yoiKanji, ConjugationForm.CONDITIONAL_TARA));

        // Đảm bảo tính từ thường kết thúc bằng いい như かわいい KHÔNG bị đổi nhầm thành かわよくない
        ConjugationTarget kawaii = new ConjugationTarget("かわいい", "かわいい", WordClass.I_ADJECTIVE);
        assertEquals(new ConjugationResult("かわいくない", "かわいくない", ConjugationRule.I_ADJECTIVE_DROP_I),
                conjugator.conjugate(kawaii, ConjugationForm.PLAIN_NEGATIVE));
        assertEquals(new ConjugationResult("かわいかった", "かわいかった", ConjugationRule.I_ADJECTIVE_DROP_I),
                conjugator.conjugate(kawaii, ConjugationForm.PLAIN_PAST));

        // くる viết bằng Kana thuần và động từ ghép 持って来る
        ConjugationTarget kuruKana = new ConjugationTarget("くる", "くる", WordClass.KURU);
        assertEquals("こない", conjugator.conjugate(kuruKana, ConjugationForm.PLAIN_NEGATIVE).surface());
        assertEquals("きます", conjugator.conjugate(kuruKana, ConjugationForm.POLITE_PRESENT).surface());
        assertEquals("くれば", conjugator.conjugate(kuruKana, ConjugationForm.CONDITIONAL_BA).surface());

        ConjugationTarget mottekuru = new ConjugationTarget("持って来る", "もってくる", WordClass.KURU);
        assertEquals(new ConjugationResult("持って来ない", "もってこない", ConjugationRule.KURU_IRREGULAR),
                conjugator.conjugate(mottekuru, ConjugationForm.PLAIN_NEGATIVE));
        assertEquals(new ConjugationResult("持って来ました", "もってきました", ConjugationRule.KURU_IRREGULAR),
                conjugator.conjugate(mottekuru, ConjugationForm.POLITE_PAST));

        // Ngoại lệ mệnh lệnh của くれる là くれ (không phải くれろ)
        ConjugationTarget kureru = new ConjugationTarget("くれる", "くれる", WordClass.ICHIDAN);
        assertEquals(new ConjugationResult("くれ", "くれ", ConjugationRule.EXCEPTION_KURERU_IMPERATIVE),
                conjugator.conjugate(kureru, ConjugationForm.IMPERATIVE));
    }

    @ParameterizedTest(name = "Extended {0} ({2}) -> {3} = {4} [{5}]")
    @MethodSource("extendedFormsMatrix")
    void shouldConjugateDictionaryMasuStemAdverbialAndPrenominalForms(
            String term,
            String reading,
            WordClass wordClass,
            ConjugationForm form,
            String expectedSurface,
            String expectedReading,
            ConjugationRule expectedRule
    ) {
        ConjugationTarget target = new ConjugationTarget(term, reading, wordClass);
        ConjugationResult actual = conjugator.conjugate(target, form);

        assertEquals(expectedSurface, actual.surface());
        assertEquals(expectedReading, actual.reading());
        assertEquals(expectedRule, actual.rule());
    }

    private static Stream<Arguments> extendedFormsMatrix() {
        return Stream.of(
                // 9 đuôi Ngũ đoạn chuẩn: DICTIONARY và MASU_STEM
                row("書く", "かく", WordClass.GODAN, ConjugationForm.DICTIONARY, "書く", "かく", ConjugationRule.DICTIONARY_BASE),
                row("書く", "かく", WordClass.GODAN, ConjugationForm.MASU_STEM, "書き", "かき", ConjugationRule.GODAN_I_STEM_RENYOUKEI),
                row("泳ぐ", "およぐ", WordClass.GODAN, ConjugationForm.DICTIONARY, "泳ぐ", "およぐ", ConjugationRule.DICTIONARY_BASE),
                row("泳ぐ", "およぐ", WordClass.GODAN, ConjugationForm.MASU_STEM, "泳ぎ", "およぎ", ConjugationRule.GODAN_I_STEM_RENYOUKEI),
                row("話す", "はなす", WordClass.GODAN, ConjugationForm.DICTIONARY, "話す", "はなす", ConjugationRule.DICTIONARY_BASE),
                row("話す", "はなす", WordClass.GODAN, ConjugationForm.MASU_STEM, "話し", "はなし", ConjugationRule.GODAN_I_STEM_RENYOUKEI),
                row("待つ", "まつ", WordClass.GODAN, ConjugationForm.DICTIONARY, "待つ", "まつ", ConjugationRule.DICTIONARY_BASE),
                row("待つ", "まつ", WordClass.GODAN, ConjugationForm.MASU_STEM, "待ち", "まち", ConjugationRule.GODAN_I_STEM_RENYOUKEI),
                row("死ぬ", "しぬ", WordClass.GODAN, ConjugationForm.DICTIONARY, "死ぬ", "しぬ", ConjugationRule.DICTIONARY_BASE),
                row("死ぬ", "しぬ", WordClass.GODAN, ConjugationForm.MASU_STEM, "死に", "しに", ConjugationRule.GODAN_I_STEM_RENYOUKEI),
                row("遊ぶ", "あそぶ", WordClass.GODAN, ConjugationForm.DICTIONARY, "遊ぶ", "あそぶ", ConjugationRule.DICTIONARY_BASE),
                row("遊ぶ", "あそぶ", WordClass.GODAN, ConjugationForm.MASU_STEM, "遊び", "あそび", ConjugationRule.GODAN_I_STEM_RENYOUKEI),
                row("読む", "よむ", WordClass.GODAN, ConjugationForm.DICTIONARY, "読む", "よむ", ConjugationRule.DICTIONARY_BASE),
                row("読む", "よむ", WordClass.GODAN, ConjugationForm.MASU_STEM, "読み", "よみ", ConjugationRule.GODAN_I_STEM_RENYOUKEI),
                row("帰る", "かえる", WordClass.GODAN, ConjugationForm.DICTIONARY, "帰る", "かえる", ConjugationRule.DICTIONARY_BASE),
                row("帰る", "かえる", WordClass.GODAN, ConjugationForm.MASU_STEM, "帰り", "かえり", ConjugationRule.GODAN_I_STEM_RENYOUKEI),
                row("買う", "かう", WordClass.GODAN, ConjugationForm.DICTIONARY, "買う", "かう", ConjugationRule.DICTIONARY_BASE),
                row("買う", "かう", WordClass.GODAN, ConjugationForm.MASU_STEM, "買い", "かい", ConjugationRule.GODAN_I_STEM_RENYOUKEI),

                // Ngoại lệ Ngũ đoạn: 行く, ある, 問う và 5 động từ kính ngữ Ngũ đoạn
                row("行く", "いく", WordClass.GODAN, ConjugationForm.DICTIONARY, "行く", "いく", ConjugationRule.DICTIONARY_BASE),
                row("行く", "いく", WordClass.GODAN, ConjugationForm.MASU_STEM, "行き", "いき", ConjugationRule.GODAN_I_STEM_RENYOUKEI),
                row("ある", "ある", WordClass.GODAN, ConjugationForm.DICTIONARY, "ある", "ある", ConjugationRule.DICTIONARY_BASE),
                row("ある", "ある", WordClass.GODAN, ConjugationForm.MASU_STEM, "あり", "あり", ConjugationRule.GODAN_I_STEM_RENYOUKEI),
                row("問う", "とう", WordClass.GODAN, ConjugationForm.DICTIONARY, "問う", "とう", ConjugationRule.DICTIONARY_BASE),
                row("問う", "とう", WordClass.GODAN, ConjugationForm.MASU_STEM, "問い", "とい", ConjugationRule.GODAN_I_STEM_RENYOUKEI),
                row("いらっしゃる", "いらっしゃる", WordClass.GODAN, ConjugationForm.DICTIONARY, "いらっしゃる", "いらっしゃる", ConjugationRule.DICTIONARY_BASE),
                row("いらっしゃる", "いらっしゃる", WordClass.GODAN, ConjugationForm.MASU_STEM, "いらっしゃい", "いらっしゃい", ConjugationRule.EXCEPTION_HONORIFIC_GODAN_POLITE),
                row("くださる", "くださる", WordClass.GODAN, ConjugationForm.MASU_STEM, "ください", "ください", ConjugationRule.EXCEPTION_HONORIFIC_GODAN_POLITE),
                row("下さる", "くださる", WordClass.GODAN, ConjugationForm.MASU_STEM, "下さい", "ください", ConjugationRule.EXCEPTION_HONORIFIC_GODAN_POLITE),
                row("おっしゃる", "おっしゃる", WordClass.GODAN, ConjugationForm.MASU_STEM, "おっしゃい", "おっしゃい", ConjugationRule.EXCEPTION_HONORIFIC_GODAN_POLITE),
                row("なさる", "なさる", WordClass.GODAN, ConjugationForm.MASU_STEM, "なさい", "なさい", ConjugationRule.EXCEPTION_HONORIFIC_GODAN_POLITE),
                row("ござる", "ござる", WordClass.GODAN, ConjugationForm.MASU_STEM, "ござい", "ござい", ConjugationRule.EXCEPTION_HONORIFIC_GODAN_POLITE),

                // Nhất đoạn: 食べる, 見る, くれる
                row("食べる", "たべる", WordClass.ICHIDAN, ConjugationForm.DICTIONARY, "食べる", "たべる", ConjugationRule.DICTIONARY_BASE),
                row("食べる", "たべる", WordClass.ICHIDAN, ConjugationForm.MASU_STEM, "食べ", "たべ", ConjugationRule.ICHIDAN_DROP_RU),
                row("見る", "みる", WordClass.ICHIDAN, ConjugationForm.DICTIONARY, "見る", "みる", ConjugationRule.DICTIONARY_BASE),
                row("見る", "みる", WordClass.ICHIDAN, ConjugationForm.MASU_STEM, "見", "み", ConjugationRule.ICHIDAN_DROP_RU),
                row("くれる", "くれる", WordClass.ICHIDAN, ConjugationForm.DICTIONARY, "くれる", "くれる", ConjugationRule.DICTIONARY_BASE),
                row("くれる", "くれる", WordClass.ICHIDAN, ConjugationForm.MASU_STEM, "くれ", "くれ", ConjugationRule.ICHIDAN_DROP_RU),

                // Bất quy tắc する và ghép danh từ + する
                row("する", "する", WordClass.SURU, ConjugationForm.DICTIONARY, "する", "する", ConjugationRule.DICTIONARY_BASE),
                row("する", "する", WordClass.SURU, ConjugationForm.MASU_STEM, "し", "し", ConjugationRule.SURU_IRREGULAR),
                row("勉強する", "べんきょうする", WordClass.SURU, ConjugationForm.DICTIONARY, "勉強する", "べんきょうする", ConjugationRule.DICTIONARY_BASE),
                row("勉強する", "べんきょうする", WordClass.SURU, ConjugationForm.MASU_STEM, "勉強し", "べんきょうし", ConjugationRule.SURU_IRREGULAR),

                // Bất quy tắc 来る, くる và 持って来る (bảo toàn chữ Hán 来 trong khi đọc đổi sang き)
                row("来る", "くる", WordClass.KURU, ConjugationForm.DICTIONARY, "来る", "くる", ConjugationRule.DICTIONARY_BASE),
                row("来る", "くる", WordClass.KURU, ConjugationForm.MASU_STEM, "来", "き", ConjugationRule.KURU_IRREGULAR),
                row("くる", "くる", WordClass.KURU, ConjugationForm.DICTIONARY, "くる", "くる", ConjugationRule.DICTIONARY_BASE),
                row("くる", "くる", WordClass.KURU, ConjugationForm.MASU_STEM, "き", "き", ConjugationRule.KURU_IRREGULAR),
                row("持って来る", "もってくる", WordClass.KURU, ConjugationForm.DICTIONARY, "持って来る", "もってくる", ConjugationRule.DICTIONARY_BASE),
                row("持って来る", "もってくる", WordClass.KURU, ConjugationForm.MASU_STEM, "持って来", "もってき", ConjugationRule.KURU_IRREGULAR),

                // Tính từ đuôi い: thường và ngoại lệ いい / 良い / かっこいい / かわいい
                row("高い", "たかい", WordClass.I_ADJECTIVE, ConjugationForm.DICTIONARY, "高い", "たかい", ConjugationRule.DICTIONARY_BASE),
                row("高い", "たかい", WordClass.I_ADJECTIVE, ConjugationForm.ADVERBIAL, "高く", "たかく", ConjugationRule.I_ADJECTIVE_ADVERBIAL_KU),
                row("高い", "たかい", WordClass.I_ADJECTIVE, ConjugationForm.PRENOMINAL, "高い", "たかい", ConjugationRule.I_ADJECTIVE_PRENOMINAL),
                row("速い", "はやい", WordClass.I_ADJECTIVE, ConjugationForm.DICTIONARY, "速い", "はやい", ConjugationRule.DICTIONARY_BASE),
                row("速い", "はやい", WordClass.I_ADJECTIVE, ConjugationForm.ADVERBIAL, "速く", "はやく", ConjugationRule.I_ADJECTIVE_ADVERBIAL_KU),
                row("速い", "はやい", WordClass.I_ADJECTIVE, ConjugationForm.PRENOMINAL, "速い", "はやい", ConjugationRule.I_ADJECTIVE_PRENOMINAL),
                row("いい", "いい", WordClass.I_ADJECTIVE, ConjugationForm.DICTIONARY, "いい", "いい", ConjugationRule.DICTIONARY_BASE),
                row("いい", "いい", WordClass.I_ADJECTIVE, ConjugationForm.ADVERBIAL, "よく", "よく", ConjugationRule.EXCEPTION_II_YO_STEM),
                row("いい", "いい", WordClass.I_ADJECTIVE, ConjugationForm.PRENOMINAL, "いい", "いい", ConjugationRule.I_ADJECTIVE_PRENOMINAL),
                row("良い", "いい", WordClass.I_ADJECTIVE, ConjugationForm.DICTIONARY, "良い", "いい", ConjugationRule.DICTIONARY_BASE),
                row("良い", "いい", WordClass.I_ADJECTIVE, ConjugationForm.ADVERBIAL, "良く", "よく", ConjugationRule.EXCEPTION_II_YO_STEM),
                row("良い", "いい", WordClass.I_ADJECTIVE, ConjugationForm.PRENOMINAL, "良い", "いい", ConjugationRule.I_ADJECTIVE_PRENOMINAL),
                row("かっこいい", "かっこいい", WordClass.I_ADJECTIVE, ConjugationForm.DICTIONARY, "かっこいい", "かっこいい", ConjugationRule.DICTIONARY_BASE),
                row("かっこいい", "かっこいい", WordClass.I_ADJECTIVE, ConjugationForm.ADVERBIAL, "かっこよく", "かっこよく", ConjugationRule.EXCEPTION_II_YO_STEM),
                row("かっこいい", "かっこいい", WordClass.I_ADJECTIVE, ConjugationForm.PRENOMINAL, "かっこいい", "かっこいい", ConjugationRule.I_ADJECTIVE_PRENOMINAL),
                row("かわいい", "かわいい", WordClass.I_ADJECTIVE, ConjugationForm.DICTIONARY, "かわいい", "かわいい", ConjugationRule.DICTIONARY_BASE),
                row("かわいい", "かわいい", WordClass.I_ADJECTIVE, ConjugationForm.ADVERBIAL, "かわいく", "かわいく", ConjugationRule.I_ADJECTIVE_ADVERBIAL_KU),
                row("かわいい", "かわいい", WordClass.I_ADJECTIVE, ConjugationForm.PRENOMINAL, "かわいい", "かわいい", ConjugationRule.I_ADJECTIVE_PRENOMINAL),

                // Tính từ đuôi な: 静か, 元気 (DICTIONARY trả về gốc từ nhất quán với ConjugationTarget)
                row("静か", "しずか", WordClass.NA_ADJECTIVE, ConjugationForm.DICTIONARY, "静か", "しずか", ConjugationRule.DICTIONARY_BASE),
                row("静か", "しずか", WordClass.NA_ADJECTIVE, ConjugationForm.ADVERBIAL, "静かに", "しずかに", ConjugationRule.NA_ADJECTIVE_ADVERBIAL_NI),
                row("静か", "しずか", WordClass.NA_ADJECTIVE, ConjugationForm.PRENOMINAL, "静かな", "しずかな", ConjugationRule.NA_ADJECTIVE_PRENOMINAL_NA),
                row("元気", "げんき", WordClass.NA_ADJECTIVE, ConjugationForm.DICTIONARY, "元気", "げんき", ConjugationRule.DICTIONARY_BASE),
                row("元気", "げんき", WordClass.NA_ADJECTIVE, ConjugationForm.ADVERBIAL, "元気に", "げんきに", ConjugationRule.NA_ADJECTIVE_ADVERBIAL_NI),
                row("元気", "げんき", WordClass.NA_ADJECTIVE, ConjugationForm.PRENOMINAL, "元気な", "げんきな", ConjugationRule.NA_ADJECTIVE_PRENOMINAL_NA)
        );
    }

    @Test
    void shouldConjugateDesireTaiAndChainedInflectionsAccurately() {
        // Chia chuỗi DESIRE_TAI cho 食べる trên đầy đủ các thể tính từ đuôi い
        ConjugationTarget taberu = new ConjugationTarget("食べる", "たべる", WordClass.ICHIDAN);
        assertEquals(new ConjugationResult("食べたくない", "たべたくない", ConjugationRule.I_ADJECTIVE_DROP_I),
                conjugator.conjugateDesireTai(taberu, ConjugationForm.PLAIN_NEGATIVE));
        assertEquals(new ConjugationResult("食べたかった", "たべたかった", ConjugationRule.I_ADJECTIVE_DROP_I),
                conjugator.conjugateDesireTai(taberu, ConjugationForm.PLAIN_PAST));
        assertEquals(new ConjugationResult("食べたくなかった", "たべたくなかった", ConjugationRule.I_ADJECTIVE_DROP_I),
                conjugator.conjugateDesireTai(taberu, ConjugationForm.PLAIN_PAST_NEGATIVE));
        assertEquals(new ConjugationResult("食べたいです", "たべたいです", ConjugationRule.I_ADJECTIVE_POLITE_DESU),
                conjugator.conjugateDesireTai(taberu, ConjugationForm.POLITE_PRESENT));
        assertEquals(new ConjugationResult("食べたくないです", "たべたくないです", ConjugationRule.I_ADJECTIVE_DROP_I),
                conjugator.conjugateDesireTai(taberu, ConjugationForm.POLITE_NEGATIVE));
        assertEquals(new ConjugationResult("食べたかったです", "たべたかったです", ConjugationRule.I_ADJECTIVE_DROP_I),
                conjugator.conjugateDesireTai(taberu, ConjugationForm.POLITE_PAST));
        assertEquals(new ConjugationResult("食べたくなかったです", "たべたくなかったです", ConjugationRule.I_ADJECTIVE_DROP_I),
                conjugator.conjugateDesireTai(taberu, ConjugationForm.POLITE_PAST_NEGATIVE));
        assertEquals(new ConjugationResult("食べたくて", "たべたくて", ConjugationRule.I_ADJECTIVE_DROP_I),
                conjugator.conjugateDesireTai(taberu, ConjugationForm.TE_FORM));
        assertEquals(new ConjugationResult("食べたければ", "たべたければ", ConjugationRule.I_ADJECTIVE_DROP_I),
                conjugator.conjugateDesireTai(taberu, ConjugationForm.CONDITIONAL_BA));
        assertEquals(new ConjugationResult("食べたかったら", "たべたかったら", ConjugationRule.I_ADJECTIVE_DROP_I),
                conjugator.conjugateDesireTai(taberu, ConjugationForm.CONDITIONAL_TARA));
        assertEquals(new ConjugationResult("食べたく", "たべたく", ConjugationRule.I_ADJECTIVE_ADVERBIAL_KU),
                conjugator.conjugateDesireTai(taberu, ConjugationForm.ADVERBIAL));

        // Chia chuỗi cho động từ Ngũ đoạn, 来る và 勉強する (DESIRE_TAI và các thể phái sinh Nhất đoạn)
        ConjugationTarget kaku = new ConjugationTarget("書く", "かく", WordClass.GODAN);
        ConjugationTarget kuru = new ConjugationTarget("来る", "くる", WordClass.KURU);
        ConjugationTarget benkyouSuru = new ConjugationTarget("勉強する", "べんきょうする", WordClass.SURU);

        assertEquals(new ConjugationResult("書きたくない", "かきたくない", ConjugationRule.I_ADJECTIVE_DROP_I),
                conjugator.conjugateDesireTai(kaku, ConjugationForm.PLAIN_NEGATIVE));
        assertEquals(new ConjugationResult("来たかった", "きたかった", ConjugationRule.I_ADJECTIVE_DROP_I),
                conjugator.conjugateDesireTai(kuru, ConjugationForm.PLAIN_PAST));
        assertEquals(new ConjugationResult("勉強したくないです", "べんきょうしたくないです", ConjugationRule.I_ADJECTIVE_DROP_I),
                conjugator.conjugateDesireTai(benkyouSuru, ConjugationForm.POLITE_NEGATIVE));

        assertEquals(new ConjugationResult("書けます", "かけます", ConjugationRule.ICHIDAN_DROP_RU),
                conjugator.conjugateChained(kaku, List.of(ConjugationForm.POTENTIAL, ConjugationForm.POLITE_PRESENT)));
        assertEquals(new ConjugationResult("来られない", "こられない", ConjugationRule.ICHIDAN_DROP_RU),
                conjugator.conjugateChained(kuru, List.of(ConjugationForm.PASSIVE, ConjugationForm.PLAIN_NEGATIVE)));
        assertEquals(new ConjugationResult("勉強させられた", "べんきょうさせられた", ConjugationRule.ICHIDAN_DROP_RU),
                conjugator.conjugateChained(
                        benkyouSuru, List.of(ConjugationForm.CAUSATIVE_PASSIVE, ConjugationForm.PLAIN_PAST)));
        assertEquals(new ConjugationResult("勉強させました", "べんきょうさせました", ConjugationRule.ICHIDAN_DROP_RU),
                conjugator.conjugateChained(
                        benkyouSuru, List.of(ConjugationForm.CAUSATIVE, ConjugationForm.POLITE_PAST)));

        // Chuỗi 3 bước (sai khiến -> mong muốn -> phủ định thông thường) và chuỗi 1 bước hợp lệ
        assertEquals(new ConjugationResult("食べさせたくない", "たべさせたくない", ConjugationRule.I_ADJECTIVE_DROP_I),
                conjugator.conjugateChained(
                        taberu,
                        List.of(ConjugationForm.CAUSATIVE, ConjugationForm.DESIRE_TAI, ConjugationForm.PLAIN_NEGATIVE)));
        assertEquals(new ConjugationResult("食べて", "たべて", ConjugationRule.ICHIDAN_DROP_RU),
                conjugator.conjugateChained(taberu, List.of(ConjugationForm.TE_FORM)));
    }

    @Test
    void shouldRejectInvalidChainedConjugations() {
        ConjugationTarget taberu = new ConjugationTarget("食べる", "たべる", WordClass.ICHIDAN);
        ConjugationTarget takai = new ConjugationTarget("高い", "たかい", WordClass.I_ADJECTIVE);
        ConjugationTarget shizuka = new ConjugationTarget("静か", "しずか", WordClass.NA_ADJECTIVE);

        assertThrows(IllegalArgumentException.class, () -> conjugator.conjugateChained(taberu, List.of()));
        assertThrows(NullPointerException.class,
                () -> conjugator.conjugateChained(taberu, Arrays.asList(ConjugationForm.POTENTIAL, null)));
        assertThrows(IllegalArgumentException.class,
                () -> conjugator.conjugateDesireTai(takai, ConjugationForm.PLAIN_NEGATIVE));
        assertThrows(IllegalArgumentException.class,
                () -> conjugator.conjugateDesireTai(shizuka, ConjugationForm.PLAIN_NEGATIVE));
        assertThrows(IllegalArgumentException.class,
                () -> conjugator.conjugateDesireTai(taberu, ConjugationForm.IMPERATIVE));
        assertThrows(IllegalArgumentException.class,
                () -> conjugator.conjugateChained(taberu, List.of(ConjugationForm.TE_FORM, ConjugationForm.PLAIN_PAST)));
        assertThrows(IllegalArgumentException.class,
                () -> conjugator.conjugateChained(
                        taberu, List.of(ConjugationForm.POLITE_PRESENT, ConjugationForm.PLAIN_NEGATIVE)));
        assertThrows(IllegalArgumentException.class,
                () -> conjugator.conjugateChained(
                        takai, List.of(ConjugationForm.PLAIN_PAST, ConjugationForm.POLITE_PRESENT)));
    }

    @Test
    void shouldExposeExactSupportedFormsPerWordClassAndRejectUnsupportedForms() {
        Set<ConjugationForm> expectedDrillAdjectiveForms = Set.of(
                ConjugationForm.POLITE_PRESENT,
                ConjugationForm.POLITE_NEGATIVE,
                ConjugationForm.POLITE_PAST,
                ConjugationForm.POLITE_PAST_NEGATIVE,
                ConjugationForm.PLAIN_NEGATIVE,
                ConjugationForm.PLAIN_PAST,
                ConjugationForm.PLAIN_PAST_NEGATIVE,
                ConjugationForm.TE_FORM,
                ConjugationForm.CONDITIONAL_BA,
                ConjugationForm.CONDITIONAL_TARA
        );
        Set<ConjugationForm> expectedSupportedAdjectiveForms = Set.of(
                ConjugationForm.POLITE_PRESENT,
                ConjugationForm.POLITE_NEGATIVE,
                ConjugationForm.POLITE_PAST,
                ConjugationForm.POLITE_PAST_NEGATIVE,
                ConjugationForm.PLAIN_NEGATIVE,
                ConjugationForm.PLAIN_PAST,
                ConjugationForm.PLAIN_PAST_NEGATIVE,
                ConjugationForm.TE_FORM,
                ConjugationForm.CONDITIONAL_BA,
                ConjugationForm.CONDITIONAL_TARA,
                ConjugationForm.DICTIONARY,
                ConjugationForm.ADVERBIAL,
                ConjugationForm.PRENOMINAL
        );

        assertEquals(17, ConjugationForm.allDrillForms().size());
        for (ConjugationForm drillForm : ConjugationForm.allDrillForms()) {
            assertTrue(drillForm.isDrillForm());
        }
        for (ConjugationForm nonDrillForm : Set.of(
                ConjugationForm.DICTIONARY,
                ConjugationForm.MASU_STEM,
                ConjugationForm.ADVERBIAL,
                ConjugationForm.PRENOMINAL
        )) {
            assertFalse(nonDrillForm.isDrillForm());
        }

        for (WordClass verbClass : Set.of(WordClass.GODAN, WordClass.ICHIDAN, WordClass.SURU, WordClass.KURU)) {
            assertEquals(17, ConjugationForm.drillForms(verbClass).size());
            assertEquals(19, ConjugationForm.supportedForms(verbClass).size());
            assertTrue(verbClass.isVerb());
            assertFalse(verbClass.isAdjective());
            assertFalse(ConjugationForm.ADVERBIAL.isSupportedFor(verbClass));
            assertFalse(ConjugationForm.PRENOMINAL.isSupportedFor(verbClass));
        }

        assertEquals(expectedDrillAdjectiveForms, ConjugationForm.drillForms(WordClass.I_ADJECTIVE));
        assertEquals(expectedDrillAdjectiveForms, ConjugationForm.drillForms(WordClass.NA_ADJECTIVE));
        assertEquals(13, ConjugationForm.supportedForms(WordClass.I_ADJECTIVE).size());
        assertEquals(13, ConjugationForm.supportedForms(WordClass.NA_ADJECTIVE).size());
        assertEquals(expectedSupportedAdjectiveForms, ConjugationForm.supportedForms(WordClass.I_ADJECTIVE));
        assertEquals(expectedSupportedAdjectiveForms, ConjugationForm.supportedForms(WordClass.NA_ADJECTIVE));

        ConjugationTarget takai = new ConjugationTarget("高い", "たかい", WordClass.I_ADJECTIVE);
        ConjugationTarget shizuka = new ConjugationTarget("静か", "しずか", WordClass.NA_ADJECTIVE);

        for (ConjugationForm verbOnlyForm : Set.of(
                ConjugationForm.POTENTIAL,
                ConjugationForm.PASSIVE,
                ConjugationForm.CAUSATIVE,
                ConjugationForm.CAUSATIVE_PASSIVE,
                ConjugationForm.VOLITIONAL,
                ConjugationForm.IMPERATIVE,
                ConjugationForm.DESIRE_TAI,
                ConjugationForm.MASU_STEM
        )) {
            assertFalse(verbOnlyForm.isSupportedFor(WordClass.I_ADJECTIVE));
            assertFalse(verbOnlyForm.isSupportedFor(WordClass.NA_ADJECTIVE));
            assertThrows(IllegalArgumentException.class, () -> conjugator.conjugate(takai, verbOnlyForm));
            assertThrows(IllegalArgumentException.class, () -> conjugator.conjugate(shizuka, verbOnlyForm));
        }

        List<ConjugationTarget> verbTargets = List.of(
                new ConjugationTarget("書く", "かく", WordClass.GODAN),
                new ConjugationTarget("食べる", "たべる", WordClass.ICHIDAN),
                new ConjugationTarget("する", "する", WordClass.SURU),
                new ConjugationTarget("来る", "くる", WordClass.KURU)
        );
        for (ConjugationTarget verbTarget : verbTargets) {
            for (ConjugationForm adjectiveOnlyForm : Set.of(ConjugationForm.ADVERBIAL, ConjugationForm.PRENOMINAL)) {
                assertThrows(IllegalArgumentException.class, () -> conjugator.conjugate(verbTarget, adjectiveOnlyForm));
            }
        }
    }

    @Test
    void shouldRejectMalformedTargetsForWordClass() {
        assertThrows(IllegalArgumentException.class, () -> new ConjugationTarget("", "かく", WordClass.GODAN));
        assertThrows(IllegalArgumentException.class, () -> new ConjugationTarget("書く", "  ", WordClass.GODAN));

        ConjugationTarget invalidIchidan = new ConjugationTarget("書く", "かく", WordClass.ICHIDAN);
        assertThrows(IllegalArgumentException.class, () -> conjugator.conjugate(invalidIchidan, ConjugationForm.TE_FORM));

        ConjugationTarget invalidSuru = new ConjugationTarget("勉強", "べんきょう", WordClass.SURU);
        assertThrows(IllegalArgumentException.class, () -> conjugator.conjugate(invalidSuru, ConjugationForm.TE_FORM));

        ConjugationTarget invalidIAdj = new ConjugationTarget("静か", "しずか", WordClass.I_ADJECTIVE);
        assertThrows(IllegalArgumentException.class, () -> conjugator.conjugate(invalidIAdj, ConjugationForm.PLAIN_PAST));
    }

    private static Arguments row(
            String term,
            String reading,
            WordClass wordClass,
            ConjugationForm form,
            String expectedSurface,
            String expectedReading,
            ConjugationRule expectedRule
    ) {
        return Arguments.of(term, reading, wordClass, form, expectedSurface, expectedReading, expectedRule);
    }
}
