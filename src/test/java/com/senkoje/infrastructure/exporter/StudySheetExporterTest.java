package com.senkoje.infrastructure.exporter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.domain.model.Card;
import com.senkoje.domain.model.CardExample;
import com.senkoje.domain.model.CardMeaning;
import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.DefinitionLanguage;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.practice.PromptDirection;
import com.senkoje.domain.practice.TestConfig;
import com.senkoje.infrastructure.exporter.StudySheetExporter.ExportSummary;
import com.senkoje.infrastructure.exporter.StudySheetExporter.Format;
import com.senkoje.infrastructure.exporter.StudySheetExporter.Layout;
import com.senkoje.infrastructure.exporter.StudySheetExporter.Options;
import com.senkoje.infrastructure.exporter.StudySheetExporter.Scope;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Kiểm thử đơn vị cho {@link StudySheetExporter}:
 * bảng từ vựng HTML/Markdown chuẩn UTF-8 (Kanji/Kana + dấu tiếng Việt),
 * thích ứng cột Reading (Kana) cho JA và IPA / Pronunciation cho EN,
 * lọc phạm vi chỉ thẻ gắn sao và bỏ qua thẻ tạm ngưng,
 * đề kiểm tra in ấn tái sử dụng TestGenerator kèm phần Đáp án tách trang,
 * thoát ký tự HTML chống XSS toàn diện và không chứa emoji hay gạch ngang dài.
 */
class StudySheetExporterTest {

    private static final Instant FIXED_INSTANT = Instant.parse("2026-12-26T00:00:00Z");
    private static final LocalDate FIXED_DATE = LocalDate.of(2026, 12, 26);

    private final StudySheetExporter exporter = new StudySheetExporter();

    @Test
    void shouldExportJapaneseGlossaryHtmlWithUtf8KanaHeaderAndOfflinePrintCss(@TempDir Path tempDir)
            throws IOException {
        Deck jaDeck = sampleJapaneseDeck();
        List<ExportCardBundle> bundles = sampleJapaneseBundles(jaDeck.id());

        Path htmlPath = tempDir.resolve("jlpt-n5-glossary.html");
        Options viOptions = new Options(
                Format.HTML, Layout.GLOSSARY, Scope.ALL_ACTIVE,
                Locale.forLanguageTag("vi"), TestConfig.ALL_QUESTIONS,
                PromptDirection.TERM_TO_MEANING, FIXED_DATE, new Random(7L)
        );
        ExportSummary summary = exporter.export(jaDeck, bundles, viOptions, htmlPath);

        assertEquals(6, summary.exportedCardCount(), "Suspended card must be excluded from exported count");
        assertEquals(0, summary.questionCount());
        assertTrue(Files.isRegularFile(htmlPath));

        String viHtml = Files.readString(htmlPath, StandardCharsets.UTF_8);
        assertTrue(viHtml.contains("<meta charset=\"UTF-8\">"));
        assertTrue(viHtml.contains("@media print"));
        assertTrue(viHtml.contains("'Noto Sans JP'"));
        assertFalse(viHtml.contains("http://"), "Offline HTML must not reference external http resources");
        assertFalse(viHtml.contains("https://"), "Offline HTML must not reference external https CDN resources");
        assertTrue(viHtml.contains("Cách đọc (Kana)"));
        assertTrue(viHtml.contains("JLPT N5"));
        assertTrue(viHtml.contains("2026-12-26"));
        assertTrue(viHtml.contains("図書館"));
        assertTrue(viHtml.contains("としょかん"));
        assertTrue(viHtml.contains("thư viện"));
        assertTrue(viHtml.contains("毎日図書館で勉強します。"));
        assertTrue(viHtml.contains("Tôi học bài ở thư viện mỗi ngày."));
        assertFalse(viHtml.contains("秘密"), "Suspended card must not appear in output");

        // Kiểm tra tiêu đề tiếng Anh cho bộ thẻ tiếng Nhật
        Options enOptions = new Options(
                Format.HTML, Layout.GLOSSARY, Scope.ALL_ACTIVE,
                Locale.ENGLISH, TestConfig.ALL_QUESTIONS,
                PromptDirection.TERM_TO_MEANING, FIXED_DATE, new Random(7L)
        );
        String enHtml = exporter.exportToString(jaDeck, bundles, enOptions);
        assertTrue(enHtml.contains("Reading (Kana)"));
        assertTrue(enHtml.contains("Vocabulary Glossary"));
        assertNoEmojisOrLongDashes(viHtml);
        assertNoEmojisOrLongDashes(enHtml);
    }

    @Test
    void shouldAdaptEnglishGlossaryColumnToIpaAndEnforceJaEnIsolation() {
        Deck enDeck = sampleEnglishDeck();
        List<ExportCardBundle> bundles = sampleEnglishBundles(enDeck.id());

        String enHtml = exporter.exportToString(enDeck, bundles, new Options(
                Format.HTML, Layout.GLOSSARY, Scope.ALL_ACTIVE,
                Locale.ENGLISH, TestConfig.ALL_QUESTIONS,
                PromptDirection.TERM_TO_MEANING, FIXED_DATE, new Random(11L)
        ));
        String viMarkdown = exporter.exportToString(enDeck, bundles, new Options(
                Format.MARKDOWN, Layout.GLOSSARY, Scope.ALL_ACTIVE,
                Locale.forLanguageTag("vi"), TestConfig.ALL_QUESTIONS,
                PromptDirection.TERM_TO_MEANING, FIXED_DATE, new Random(11L)
        ));

        assertTrue(enHtml.contains("IPA / Pronunciation"));
        assertTrue(enHtml.contains("CEFR B1"));
        assertTrue(enHtml.contains("/səˈsteɪ.nə.bəl/"));
        assertFalse(enHtml.contains("Kana"));
        assertFalse(enHtml.contains("Kanji"));
        assertFalse(enHtml.contains("JLPT"));
        assertFalse(enHtml.contains("Furigana"));

        assertTrue(viMarkdown.contains("| # | Thuật ngữ | Phiên âm (IPA) | Nghĩa | Câu ví dụ |"));
        assertTrue(viMarkdown.contains("sustainable"));
        assertTrue(viMarkdown.contains("/səˈsteɪ.nə.bəl/"));
        assertTrue(viMarkdown.contains("bền vững"));
        assertFalse(viMarkdown.contains("Kana"));
        assertFalse(viMarkdown.contains("JLPT"));
        assertNoEmojisOrLongDashes(enHtml);
        assertNoEmojisOrLongDashes(viMarkdown);
    }

    @Test
    void shouldFilterStarredOnlyCardsInGlossaryHtmlAndMarkdown() {
        Deck jaDeck = sampleJapaneseDeck();
        List<ExportCardBundle> bundles = sampleJapaneseBundles(jaDeck.id());

        Options htmlStarred = new Options(
                Format.HTML, Layout.GLOSSARY, Scope.STARRED_ONLY,
                Locale.ENGLISH, TestConfig.ALL_QUESTIONS,
                PromptDirection.TERM_TO_MEANING, FIXED_DATE, new Random(5L)
        );
        Options mdStarred = new Options(
                Format.MARKDOWN, Layout.GLOSSARY, Scope.STARRED_ONLY,
                Locale.forLanguageTag("vi"), TestConfig.ALL_QUESTIONS,
                PromptDirection.TERM_TO_MEANING, FIXED_DATE, new Random(5L)
        );

        String html = exporter.exportToString(jaDeck, bundles, htmlStarred);
        String markdown = exporter.exportToString(jaDeck, bundles, mdStarred);

        assertTrue(html.contains("Starred Cards Only"));
        assertTrue(html.contains("図書館"));
        assertTrue(html.contains("先生"));
        assertFalse(html.contains("学校"), "Unstarred card must be filtered out");
        assertFalse(html.contains("秘密"), "Suspended starred card must remain excluded");

        assertTrue(markdown.contains("Chỉ thẻ gắn sao"));
        assertTrue(markdown.contains("図書館"));
        assertTrue(markdown.contains("先生"));
        assertFalse(markdown.contains("学校"));
        assertFalse(markdown.contains("秘密"));
    }

    @Test
    void shouldExportPrintablePracticeTestWithSeparateAnswerKeyInHtmlAndMarkdown(@TempDir Path tempDir)
            throws IOException {
        Deck jaDeck = sampleJapaneseDeck();
        List<ExportCardBundle> bundles = sampleJapaneseBundles(jaDeck.id());

        Path testHtmlPath = tempDir.resolve("practice-test.html");
        Options htmlOptions = new Options(
                Format.HTML, Layout.PRACTICE_TEST, Scope.ALL_ACTIVE,
                Locale.ENGLISH, 6,
                PromptDirection.TERM_TO_MEANING, FIXED_DATE, new Random(42L)
        );
        ExportSummary htmlSummary = exporter.export(jaDeck, bundles, htmlOptions, testHtmlPath);
        assertEquals(6, htmlSummary.exportedCardCount());
        assertTrue(htmlSummary.questionCount() >= 4, "Expected mixed question blocks from TestGenerator");

        String html = Files.readString(testHtmlPath, StandardCharsets.UTF_8);
        assertTrue(html.contains("Printable Practice Test"));
        assertTrue(html.contains("page-break-before: always"));
        assertTrue(html.contains("class=\"answer-key-section\""));
        assertTrue(html.contains("Answer Key"));
        assertTrue(html.contains("Multiple Choice"));
        assertTrue(html.contains("Written"));
        assertTrue(html.contains("True / False"));
        assertTrue(html.contains("Matching"));
        assertTrue(html.contains("Q1."));
        assertNoEmojisOrLongDashes(html);

        Path testMdPath = tempDir.resolve("practice-test.md");
        Options mdOptions = new Options(
                Format.MARKDOWN, Layout.PRACTICE_TEST, Scope.ALL_ACTIVE,
                Locale.forLanguageTag("vi"), 6,
                PromptDirection.TERM_TO_MEANING, FIXED_DATE, new Random(42L)
        );
        ExportSummary mdSummary = exporter.export(jaDeck, bundles, mdOptions, testMdPath);
        assertEquals(6, mdSummary.exportedCardCount());
        assertTrue(mdSummary.questionCount() >= 4);

        String markdown = Files.readString(testMdPath, StandardCharsets.UTF_8);
        assertTrue(markdown.contains("Đề kiểm tra in ấn"));
        assertTrue(markdown.contains("Trắc nghiệm"));
        assertTrue(markdown.contains("Tự luận"));
        assertTrue(markdown.contains("Đúng / Sai"));
        assertTrue(markdown.contains("Nối cặp"));
        assertTrue(markdown.contains("---\n\n## Đáp án"));
        assertTrue(markdown.contains("1. **Câu 1:**"));
        assertNoEmojisOrLongDashes(markdown);
    }

    @Test
    void shouldStrictlyEscapeHtmlEntitiesAcrossAllUserControlledFields() {
        String xssPayload = "<script>alert(\"x\")</script>";
        Deck hostileDeck = new Deck(
                99L,
                "Deck " + xssPayload + " & 'Title'",
                TargetLanguage.JA,
                DefinitionLanguage.EN,
                ProficiencyLevel.JLPT_N5,
                "<img src=x onerror=\"alert('desc')\"> & description",
                FIXED_INSTANT,
                FIXED_INSTANT
        );

        Card card1 = new Card(
                101L, 99L, CardType.VOCABULARY,
                "term " + xssPayload,
                "reading <b>&\"'</b>",
                "meaning & <script>alert(\"m\")</script> 'ok'",
                "noun & <tag>",
                ProficiencyLevel.JLPT_N5,
                null, null, false, true, FIXED_INSTANT, FIXED_INSTANT
        );
        Card card2 = new Card(
                102L, 99L, CardType.VOCABULARY,
                "second & <term>",
                "read '2'",
                "meaning \"2\" < 3",
                "verb",
                ProficiencyLevel.JLPT_N5,
                null, null, false, true, FIXED_INSTANT, FIXED_INSTANT
        );
        Card card3 = new Card(
                103L, 99L, CardType.VOCABULARY,
                "third > 'term'",
                "read \"3\"",
                "meaning & '3'",
                "adj",
                ProficiencyLevel.JLPT_N5,
                null, null, false, true, FIXED_INSTANT, FIXED_INSTANT
        );
        Card card4 = new Card(
                104L, 99L, CardType.VOCABULARY,
                "fourth <\"&'>",
                "read & 4",
                "meaning 4 <script>bad()</script>",
                "adv",
                ProficiencyLevel.JLPT_N5,
                null, null, false, true, FIXED_INSTANT, FIXED_INSTANT
        );

        List<ExportCardBundle> bundles = List.of(
                new ExportCardBundle(
                        card1,
                        List.of(new CardMeaning(1L, 101L, DefinitionLanguage.EN, "extra <script>alert(\"e\")</script>", 1)),
                        List.of(new CardExample(1L, 101L, "Ex <script>alert(\"s\")</script>", "Trans & \"'<>", DefinitionLanguage.EN, 1))
                ),
                ExportCardBundle.ofSingleCard(card2),
                ExportCardBundle.ofSingleCard(card3),
                ExportCardBundle.ofSingleCard(card4)
        );

        String glossaryHtml = exporter.exportToString(hostileDeck, bundles, new Options(
                Format.HTML, Layout.GLOSSARY, Scope.ALL_ACTIVE,
                Locale.ENGLISH, TestConfig.ALL_QUESTIONS,
                PromptDirection.TERM_TO_MEANING, FIXED_DATE, new Random(1L)
        ));
        String testHtml = exporter.exportToString(hostileDeck, bundles, new Options(
                Format.HTML, Layout.PRACTICE_TEST, Scope.ALL_ACTIVE,
                Locale.ENGLISH, 4,
                PromptDirection.TERM_TO_MEANING, FIXED_DATE, new Random(1L)
        ));

        for (String html : List.of(glossaryHtml, testHtml)) {
            assertFalse(html.contains("<script>"), "Raw <script> tag must never appear in HTML output");
            assertFalse(html.contains("<img "), "Raw <img> tag must never appear in HTML output");
            assertFalse(html.contains("<b>"), "Raw user <b> tag must be escaped");
            assertTrue(html.contains("&lt;script&gt;alert(&quot;x&quot;)&lt;/script&gt;"));
            assertTrue(html.contains("&amp;"));
            assertTrue(html.contains("&#39;"));
        }
        assertTrue(glossaryHtml.contains("&lt;img src=x onerror=&quot;alert(&#39;desc&#39;)&quot;&gt;"));
        assertTrue(glossaryHtml.contains("Ex &lt;script&gt;alert(&quot;s&quot;)&lt;/script&gt;"));
    }

    @Test
    void shouldProduceZeroEmojisAndZeroLongDashesAcrossAllFormatLayoutLocaleCombinations() {
        List<Deck> decks = List.of(sampleJapaneseDeck(), sampleEnglishDeck());
        for (Deck deck : decks) {
            List<ExportCardBundle> bundles = deck.targetLanguage() == TargetLanguage.JA
                    ? sampleJapaneseBundles(deck.id())
                    : sampleEnglishBundles(deck.id());
            for (Format format : Format.values()) {
                for (Layout layout : Layout.values()) {
                    for (Scope scope : Scope.values()) {
                        for (Locale locale : List.of(Locale.forLanguageTag("vi"), Locale.ENGLISH)) {
                            String output = exporter.exportToString(deck, bundles, new Options(
                                    format, layout, scope, locale,
                                    6, PromptDirection.TERM_TO_MEANING, FIXED_DATE, new Random(99L)
                            ));
                            assertFalse(output.isBlank());
                            assertNoEmojisOrLongDashes(output);
                        }
                    }
                }
            }
        }
    }

    @Test
    void shouldHandleEmptyScopedResultCleanlyInBothFormats() {
        Deck enDeck = sampleEnglishDeck();
        List<ExportCardBundle> unstarredOnly = List.of(ExportCardBundle.ofSingleCard(new Card(
                201L, enDeck.id(), CardType.VOCABULARY, "clarity", "/ˈklær.ə.ti/", "sự rõ ràng",
                "noun", ProficiencyLevel.CEFR_B1, null, null, false, false, FIXED_INSTANT, FIXED_INSTANT
        )));

        String emptyHtml = exporter.exportToString(
                enDeck, unstarredOnly, Options.of(Format.HTML, Layout.GLOSSARY, Scope.STARRED_ONLY, Locale.ENGLISH));
        String emptyMd = exporter.exportToString(
                enDeck, unstarredOnly, Options.of(Format.MARKDOWN, Layout.PRACTICE_TEST, Scope.STARRED_ONLY, "vi"));

        assertTrue(emptyHtml.contains("No cards match the selected scope."));
        assertTrue(emptyMd.contains("Không có thẻ nào khớp phạm vi đã chọn."));
        assertNoEmojisOrLongDashes(emptyHtml);
        assertNoEmojisOrLongDashes(emptyMd);
    }

    private static Deck sampleJapaneseDeck() {
        return new Deck(
                1L,
                "JLPT N5 Từ vựng cốt lõi",
                TargetLanguage.JA,
                DefinitionLanguage.VI,
                ProficiencyLevel.JLPT_N5,
                "Bộ thẻ ôn tập từ vựng tiếng Nhật cơ bản",
                FIXED_INSTANT,
                FIXED_INSTANT
        );
    }

    private static List<ExportCardBundle> sampleJapaneseBundles(long deckId) {
        return List.of(
                new ExportCardBundle(
                        new Card(1L, deckId, CardType.VOCABULARY, "図書館", "としょかん", "thư viện",
                                "noun", ProficiencyLevel.JLPT_N5, null, null, false, true, FIXED_INSTANT, FIXED_INSTANT),
                        List.of(new CardMeaning(1L, 1L, DefinitionLanguage.VI, "nhà sách công cộng", 1)),
                        List.of(new CardExample(1L, 1L, "毎日図書館で勉強します。",
                                "Tôi học bài ở thư viện mỗi ngày.", DefinitionLanguage.VI, 1))
                ),
                new ExportCardBundle(
                        new Card(2L, deckId, CardType.VOCABULARY, "先生", "せんせい", "giáo viên",
                                "noun", ProficiencyLevel.JLPT_N5, null, null, false, true, FIXED_INSTANT, FIXED_INSTANT),
                        List.of(),
                        List.of(new CardExample(2L, 2L, "先生に質問します。",
                                "Tôi đặt câu hỏi cho giáo viên.", DefinitionLanguage.VI, 1))
                ),
                ExportCardBundle.ofSingleCard(new Card(
                        3L, deckId, CardType.VOCABULARY, "学校", "がっこう", "trường học",
                        "noun", ProficiencyLevel.JLPT_N5, null, null, false, false, FIXED_INSTANT, FIXED_INSTANT)),
                ExportCardBundle.ofSingleCard(new Card(
                        4L, deckId, CardType.VOCABULARY, "食べる", "たべる", "ăn",
                        "verb", ProficiencyLevel.JLPT_N5, null, null, false, false, FIXED_INSTANT, FIXED_INSTANT)),
                ExportCardBundle.ofSingleCard(new Card(
                        5L, deckId, CardType.VOCABULARY, "飲む", "のむ", "uống",
                        "verb", ProficiencyLevel.JLPT_N5, null, null, false, false, FIXED_INSTANT, FIXED_INSTANT)),
                ExportCardBundle.ofSingleCard(new Card(
                        6L, deckId, CardType.VOCABULARY, "読む", "よむ", "đọc sách",
                        "verb", ProficiencyLevel.JLPT_N5, null, null, false, false, FIXED_INSTANT, FIXED_INSTANT)),
                // Thẻ bị tạm ngưng dù có gắn sao vẫn phải bị loại bỏ hoàn toàn
                ExportCardBundle.ofSingleCard(new Card(
                        7L, deckId, CardType.VOCABULARY, "秘密", "ひみつ", "bí mật",
                        "noun", ProficiencyLevel.JLPT_N5, null, null, true, true, FIXED_INSTANT, FIXED_INSTANT))
        );
    }

    private static Deck sampleEnglishDeck() {
        return new Deck(
                2L,
                "Academic English B1",
                TargetLanguage.EN,
                DefinitionLanguage.VI,
                ProficiencyLevel.CEFR_B1,
                "Core vocabulary for academic reading",
                FIXED_INSTANT,
                FIXED_INSTANT
        );
    }

    private static List<ExportCardBundle> sampleEnglishBundles(long deckId) {
        return List.of(
                new ExportCardBundle(
                        new Card(11L, deckId, CardType.VOCABULARY, "sustainable", "/səˈsteɪ.nə.bəl/", "bền vững",
                                "adjective", ProficiencyLevel.CEFR_B1, null, null, false, true, FIXED_INSTANT, FIXED_INSTANT),
                        List.of(),
                        List.of(new CardExample(11L, 11L, "We invest in sustainable energy.",
                                "Chúng tôi đầu tư vào năng lượng bền vững.", DefinitionLanguage.VI, 1))
                ),
                ExportCardBundle.ofSingleCard(new Card(
                        12L, deckId, CardType.VOCABULARY, "resilient", "/rɪˈzɪl.jənt/", "kiên cường",
                        "adjective", ProficiencyLevel.CEFR_B1, null, null, false, true, FIXED_INSTANT, FIXED_INSTANT)),
                ExportCardBundle.ofSingleCard(new Card(
                        13L, deckId, CardType.VOCABULARY, "hypothesis", "/haɪˈpɒθ.ə.sɪs/", "giả thuyết",
                        "noun", ProficiencyLevel.CEFR_B1, null, null, false, false, FIXED_INSTANT, FIXED_INSTANT)),
                ExportCardBundle.ofSingleCard(new Card(
                        14L, deckId, CardType.VOCABULARY, "coherent", "/kəʊˈhɪə.rənt/", "mạch lạc",
                        "adjective", ProficiencyLevel.CEFR_B1, null, null, false, false, FIXED_INSTANT, FIXED_INSTANT)),
                ExportCardBundle.ofSingleCard(new Card(
                        15L, deckId, CardType.VOCABULARY, "analyze", "/ˈæn.ə.laɪz/", "phân tích",
                        "verb", ProficiencyLevel.CEFR_B1, null, null, false, false, FIXED_INSTANT, FIXED_INSTANT))
        );
    }

    private static void assertNoEmojisOrLongDashes(String content) {
        assertFalse(content.contains("\u2013"), "Output must not contain en-dash (U+2013)");
        assertFalse(content.contains("\u2014"), "Output must not contain em-dash (U+2014)");
        content.codePoints().forEach(cp -> {
            boolean isEmojiRange = (cp >= 0x1F000 && cp <= 0x1FAFF)
                    || (cp >= 0x2600 && cp <= 0x27BF);
            assertFalse(isEmojiRange, "Output must not contain emoji or decorative symbol codepoint: U+"
                    + Integer.toHexString(cp));
        });
    }
}
