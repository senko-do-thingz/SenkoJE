package com.senkoje.domain.practice;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.DefinitionLanguage;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.TargetLanguage;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * Kiểm thử đơn vị cho {@link ClozePromptBuilder} xác minh quy tắc điền khuyết câu ví dụ nguyên văn
 * cho thẻ VOCABULARY / PHRASE và loại trừ tuyệt đối thẻ công thức GRAMMAR theo Hợp đồng 6.
 */
class ClozePromptBuilderTest {

    private final ClozePromptBuilder builder = new ClozePromptBuilder();

    @Test
    void shouldBuildJapaneseVerbatimClozeForVocabularyCard() {
        PracticeCard card = new PracticeCard(
                1L,
                1L,
                CardType.VOCABULARY,
                TargetLanguage.JA,
                DefinitionLanguage.VI,
                "学生",
                "がくせい",
                "học sinh, sinh viên",
                "noun",
                ProficiencyLevel.JLPT_N5,
                false,
                false,
                List.of(),
                List.of(
                        new PracticeExample("今日はいい天気ですね。", "Hôm nay thời tiết đẹp nhỉ."),
                        new PracticeExample("私は大学の学生です。", "Tôi là sinh viên đại học.")
                )
        );

        Optional<ClozePrompt> result = builder.build(card);
        assertTrue(result.isPresent());
        assertEquals("私は大学の[____]です。", result.get().maskedSentence());
        assertEquals("Tôi là sinh viên đại học.", result.get().translation());
        assertEquals("学生", result.get().expectedAnswer());
    }

    @Test
    void shouldBuildCaseInsensitiveWholeWordEnglishClozeForPhraseAndAvoidSubstringCollisions() {
        PracticeCard phraseCard = new PracticeCard(
                2L,
                2L,
                CardType.PHRASE,
                TargetLanguage.EN,
                DefinitionLanguage.VI,
                "break the ice",
                "",
                "phá tan bầu không khí ngượng ngùng",
                "phrase",
                ProficiencyLevel.CEFR_B1,
                false,
                false,
                List.of(),
                List.of(new PracticeExample("She told a joke to Break The Ice at dinner.", "Cô ấy kể chuyện cười để phá tan sự ngượng ngùng."))
        );

        Optional<ClozePrompt> phraseCloze = builder.build(phraseCard);
        assertTrue(phraseCloze.isPresent());
        assertEquals("She told a joke to [____] at dinner.", phraseCloze.get().maskedSentence());
        assertEquals("break the ice", phraseCloze.get().expectedAnswer());

        // Không được thay thế chuỗi con nằm trong từ khác (cat trong caterpillar)
        PracticeCard catCard = new PracticeCard(
                3L,
                2L,
                CardType.VOCABULARY,
                TargetLanguage.EN,
                DefinitionLanguage.VI,
                "cat",
                "",
                "con mèo",
                "noun",
                ProficiencyLevel.CEFR_A1,
                false,
                false,
                List.of(),
                List.of(
                        new PracticeExample("A caterpillar crawled on the leaf.", "Một con sâu bướm bò trên lá."),
                        new PracticeExample("The black Cat slept all afternoon.", "Con mèo đen ngủ suốt buổi chiều.")
                )
        );

        Optional<ClozePrompt> catCloze = builder.build(catCard);
        assertTrue(catCloze.isPresent());
        assertEquals("The black [____] slept all afternoon.", catCloze.get().maskedSentence());
        assertEquals("cat", catCloze.get().expectedAnswer());
    }

    @Test
    void shouldNeverBuildClozeForGrammarCardsEvenWhenSentenceContainsTerm() {
        PracticeCard grammarCard = new PracticeCard(
                4L,
                1L,
                CardType.GRAMMAR,
                TargetLanguage.JA,
                DefinitionLanguage.VI,
                "ください",
                "",
                "xin hãy",
                "grammar",
                ProficiencyLevel.JLPT_N5,
                false,
                false,
                List.of(),
                List.of(new PracticeExample("ここに名前を書いてください。", "Xin hãy viết tên vào đây."))
        );

        assertTrue(builder.build(grammarCard).isEmpty());
    }

    @Test
    void shouldReturnEmptyWhenNoExampleMatchesTermVerbatim() {
        PracticeCard card = new PracticeCard(
                5L,
                2L,
                CardType.VOCABULARY,
                TargetLanguage.EN,
                DefinitionLanguage.VI,
                "ice",
                "",
                "nước đá",
                "noun",
                ProficiencyLevel.CEFR_A1,
                false,
                false,
                List.of(),
                List.of(new PracticeExample("What a nice day to walk outside!", "Thật là một ngày đẹp trời để đi dạo!"))
        );

        assertTrue(builder.build(card).isEmpty());
    }
}
