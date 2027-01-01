package com.senkoje.infrastructure.tts;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.domain.model.TargetLanguage;
import org.junit.jupiter.api.Test;

/**
 * Kiểm thử bộ dựng SSML cho tiếng Nhật và tiếng Anh:
 * xác minh mã hóa XML an toàn, lọc ký tự điều khiển, chống lặp thẻ nghỉ và giữ nguyên số thập phân/viết tắt.
 */
class TtsSsmlBuilderTest {

    @Test
    void shouldWrapWithValidSsmlHeaderAndLeadingAntiClipBreak() {
        String ja = TtsSsmlBuilder.buildSsml("図書館", TargetLanguage.JA);
        assertEquals(
                "<speak version=\"1.0\" xmlns=\"http://www.w3.org/2001/10/synthesis\" xml:lang=\"ja-JP\">"
                        + "<break time=\"60ms\"/>図書館</speak>",
                ja
        );

        String en = TtsSsmlBuilder.buildSsml("Hello", TargetLanguage.EN);
        assertEquals(
                "<speak version=\"1.0\" xmlns=\"http://www.w3.org/2001/10/synthesis\" xml:lang=\"en-US\">"
                        + "<break time=\"60ms\"/>Hello</speak>",
                en
        );
    }

    @Test
    void shouldEscapeXmlEntitiesAndStripIllegalControlChars() {
        String tricky = "A & B < C > \"D\" 'E'\u0000\u0007\uFFFE\uFFFF\r\nNext";
        String ssml = TtsSsmlBuilder.buildSsml(tricky, TargetLanguage.EN);

        assertTrue(ssml.contains("A &amp; B &lt; C &gt; &quot;D&quot; &apos;E&apos;"));
        assertFalse(ssml.contains("\u0000"));
        assertFalse(ssml.contains("\u0007"));
        assertFalse(ssml.contains("\uFFFE"));
        assertFalse(ssml.contains("\uFFFF"));
        assertFalse(ssml.contains("\r"));
        assertTrue(ssml.contains("<break time=\"240ms\"/>Next"));
    }

    @Test
    void shouldInsertJapaneseClauseSentenceAndMiddotBreaksWithoutTrailingOrDuplicateBreaks() {
        String text = "東京・大阪、京都。本当に！？ すごい。。。";
        String ssml = TtsSsmlBuilder.buildSsml(text, TargetLanguage.JA);

        assertTrue(ssml.contains("東京・<break time=\"110ms\"/>大阪、"), ssml);
        assertTrue(ssml.contains("大阪、<break time=\"170ms\"/>京都。"), ssml);
        assertTrue(ssml.contains("京都。<break time=\"280ms\"/>本当に！？"), ssml);
        assertTrue(ssml.contains("本当に！？<break time=\"280ms\"/> すごい。。。"), ssml);
        // Tuyệt đối không chèn thẻ break liên tiếp hoặc ở cuối câu
        assertFalse(ssml.contains("/><break"), ssml);
        assertTrue(ssml.endsWith("すごい。。。</speak>"), ssml);
    }

    @Test
    void shouldInsertEnglishPausesWhilePreservingDecimalsAndAbbreviations() {
        String text = "Pi is 3.14, e.g. circles! Next sentence. Final.";
        String ssml = TtsSsmlBuilder.buildSsml(text, TargetLanguage.EN);

        // Số thập phân 3.14 và viết tắt e.g. không được tách bằng break câu
        assertTrue(ssml.contains("Pi is 3.14,<break time=\"130ms\"/> e.g. circles!"), ssml);
        assertTrue(ssml.contains("circles!<break time=\"240ms\"/> Next sentence."), ssml);
        assertTrue(ssml.contains("Next sentence.<break time=\"240ms\"/> Final.</speak>"), ssml);
        assertFalse(ssml.contains("3.<break"), ssml);
        assertFalse(ssml.contains(" e.<break"), ssml);
        assertFalse(ssml.contains("e.g.<break"), ssml);
        assertFalse(ssml.contains("/><break"), ssml);
    }
}
