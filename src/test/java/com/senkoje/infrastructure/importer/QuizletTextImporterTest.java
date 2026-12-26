package com.senkoje.infrastructure.importer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.senkoje.domain.model.Card;
import com.senkoje.domain.model.CardState;
import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.DefinitionLanguage;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.ReviewState;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.repository.CardRepository;
import com.senkoje.domain.repository.DeckRepository;
import com.senkoje.domain.repository.ReviewStateRepository;
import com.senkoje.infrastructure.importer.QuizletTextImporter.CardSeparator;
import com.senkoje.infrastructure.importer.QuizletTextImporter.ParseOptions;
import com.senkoje.infrastructure.importer.QuizletTextImporter.TermDelimiter;
import com.senkoje.persistence.migration.DatabaseMigrator;
import com.senkoje.persistence.repository.SqliteCardRepository;
import com.senkoje.persistence.repository.SqliteDeckRepository;
import com.senkoje.persistence.repository.SqliteReviewStateRepository;
import com.senkoje.persistence.sqlite.SqliteConnectionManager;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Kiểm thử đơn vị và tích hợp cho bộ phân tích dán nhanh QuizletTextImporter
 * kết hợp với AtomicDeckImporter.
 */
class QuizletTextImporterTest {

    private QuizletTextImporter importer;

    @BeforeEach
    void setUp() {
        importer = new QuizletTextImporter();
    }

    @Test
    @DisplayName("Phân tích định dạng 2 cột mặc định bằng Tab, bỏ qua dòng trống và cắt khoảng trắng thừa")
    void shouldParseTwoColumnTabSeparatedRows() {
        String raw = "\n  猫 \t con mèo  \r\n\r\n  犬\tcon chó \n   \n";
        ImportPreviewReport report = importer.generatePreviewFromString(raw, Set.of());

        assertEquals(2, report.totalCount());
        assertEquals(2, report.validCount());
        assertEquals(0, report.duplicateCount());
        assertEquals(0, report.malformedCount());
        assertTrue(report.canImport());

        ImportCandidateCard first = report.items().get(0).card();
        assertEquals("猫", first.term());
        assertNull(first.reading());
        assertEquals("con mèo", first.meaning());
        assertEquals(CardType.VOCABULARY, first.cardType());
        assertFalse(first.starred());

        ImportCandidateCard second = report.items().get(1).card();
        assertEquals("犬", second.term());
        assertNull(second.reading());
        assertEquals("con chó", second.meaning());
    }

    @Test
    @DisplayName("Phân tích định dạng 3 cột tiếng Nhật (thuật ngữ - cách đọc Kana - nghĩa) và tiếng Anh (thuật ngữ - IPA - nghĩa)")
    void shouldParseThreeColumnJapaneseAndEnglishRows() {
        String jaText = """
                食べる\tたべる\tăn
                図書館\tとしょかん\tthư viện
                コーヒー\t\tcà phê
                """;
        ImportPreviewReport jaReport = importer.generatePreviewFromString(jaText, Set.of());

        assertEquals(3, jaReport.validCount());
        assertEquals("食べる", jaReport.items().get(0).card().term());
        assertEquals("たべる", jaReport.items().get(0).card().reading());
        assertEquals("ăn", jaReport.items().get(0).card().meaning());
        assertNull(jaReport.items().get(2).card().reading(), "Cột đọc bỏ trống phải được chuẩn hóa về null");
        assertEquals("cà phê", jaReport.items().get(2).card().meaning());

        String enText = """
                morning\t/ˈmɔːr.nɪŋ/\tbuổi sáng
                library\t/ˈlaɪ.brər.i/\tthư viện
                """;
        ImportPreviewReport enReport = importer.generatePreviewFromString(enText, Set.of());

        assertEquals(2, enReport.validCount());
        assertEquals("morning", enReport.items().get(0).card().term());
        assertEquals("/ˈmɔːr.nɪŋ/", enReport.items().get(0).card().reading());
        assertEquals("buổi sáng", enReport.items().get(0).card().meaning());
        assertEquals("/ˈlaɪ.brər.i/", enReport.items().get(1).card().reading());
    }

    @Test
    @DisplayName("Hỗ trợ đầy đủ ký tự phân tách dấu phẩy, chấm phẩy, gạch ngang và chuỗi tùy chỉnh")
    void shouldSupportCommaSemicolonHyphenAndCustomDelimiters() {
        ImportPreviewReport commaReport = importer.generatePreviewFromString(
                "apple, quả táo\nbanana, /bəˈnɑː.nə/, quả chuối",
                ParseOptions.of(TermDelimiter.COMMA, CardSeparator.NEWLINE),
                Set.of()
        );
        assertEquals(2, commaReport.validCount());
        assertNull(commaReport.items().get(0).card().reading());
        assertEquals("/bəˈnɑː.nə/", commaReport.items().get(1).card().reading());

        ImportPreviewReport semiReport = importer.generatePreviewFromString(
                "水; みず; nước",
                ParseOptions.of(TermDelimiter.SEMICOLON, CardSeparator.NEWLINE),
                Set.of()
        );
        assertEquals(1, semiReport.validCount());
        assertEquals("みず", semiReport.items().get(0).card().reading());

        ImportPreviewReport hyphenReport = importer.generatePreviewFromString(
                "勉強 - べんきょう - học tập",
                ParseOptions.of(TermDelimiter.HYPHEN, CardSeparator.NEWLINE),
                Set.of()
        );
        assertEquals(1, hyphenReport.validCount());
        assertEquals("勉強", hyphenReport.items().get(0).card().term());
        assertEquals("べんきょう", hyphenReport.items().get(0).card().reading());
        assertEquals("học tập", hyphenReport.items().get(0).card().meaning());

        ImportPreviewReport customReport = importer.generatePreviewFromString(
                "sakura :: さくら :: hoa anh đào",
                ParseOptions.custom("::", CardSeparator.NEWLINE),
                Set.of()
        );
        assertEquals(1, customReport.validCount());
        assertEquals("sakura", customReport.items().get(0).card().term());
        assertEquals("さくら", customReport.items().get(0).card().reading());
        assertEquals("hoa anh đào", customReport.items().get(0).card().meaning());

        // Hỗ trợ chuỗi thoát \t khi người dùng nhập vào ô phân tách tùy chỉnh
        ImportPreviewReport escapedTabReport = importer.generatePreviewFromString(
                "風\tかぜ\tgió",
                ParseOptions.custom("\\t", CardSeparator.NEWLINE),
                Set.of()
        );
        assertEquals(1, escapedTabReport.validCount());
        assertEquals("かぜ", escapedTabReport.items().get(0).card().reading());

        assertThrows(IllegalArgumentException.class, () -> importer.generatePreviewFromString(
                "a::b",
                ParseOptions.custom("", CardSeparator.NEWLINE),
                Set.of()
        ));
    }

    @Test
    @DisplayName("Hỗ trợ ngăn cách thẻ bằng dòng trống bao gồm cả định dạng mỗi trường trên một dòng")
    void shouldSupportBlankLineCardSeparator() {
        String blankLineTabs = """
                食べる\tたべる\tăn

                飲む\tのむ\tuống


                走る\tはしる\tchạy
                """;
        ImportPreviewReport report = importer.generatePreviewFromString(
                blankLineTabs,
                ParseOptions.of(TermDelimiter.TAB, CardSeparator.BLANK_LINE),
                Set.of()
        );
        assertEquals(3, report.validCount());
        assertEquals("走る", report.items().get(2).card().term());
        assertEquals("はしる", report.items().get(2).card().reading());

        // Trường hợp mỗi thẻ cách nhau bởi dòng trống và thuật ngữ/cách đọc/nghĩa cách nhau bởi ký tự xuống dòng
        String newlineInsideBlock = """
                journey
                /ˈdʒɜːr.ni/
                hành trình

                focus
                /ˈfoʊ.kəs/
                sự tập trung
                """;
        ImportPreviewReport multiLineCardReport = importer.generatePreviewFromString(
                newlineInsideBlock,
                ParseOptions.custom("\\n", CardSeparator.BLANK_LINE),
                Set.of()
        );
        assertEquals(2, multiLineCardReport.validCount());
        assertEquals("journey", multiLineCardReport.items().get(0).card().term());
        assertEquals("/ˈdʒɜːr.ni/", multiLineCardReport.items().get(0).card().reading());
        assertEquals("hành trình", multiLineCardReport.items().get(0).card().meaning());
        assertEquals("focus", multiLineCardReport.items().get(1).card().term());
    }

    @Test
    @DisplayName("Báo lỗi rõ ràng các dòng sai định dạng và phát hiện trùng lặp trong bộ thẻ lẫn trong cùng lô")
    void shouldReportMalformedLinesAndDuplicatesCleanly() {
        String mixed = """
                validLine\tnghĩa hợp lệ
                missingDelimiterOnlyTerm
                \tthiếu thuật ngữ
                onlyTermNoMeaning\t
                a\tb\tc\tquá nhiều cột
                existingTerm\ttrùng với thẻ đã có
                validLine\ttrùng ngay trong lô
                """;
        ImportPreviewReport report = importer.generatePreviewFromString(mixed, Set.of("EXISTINGTERM"));

        assertEquals(7, report.totalCount());
        assertEquals(1, report.validCount());
        assertEquals(2, report.duplicateCount());
        assertEquals(4, report.malformedCount());
        assertTrue(report.hasErrors());
        assertTrue(report.hasDuplicates());
        assertTrue(report.canImport());

        assertEquals(ImportItemStatus.VALID, report.items().get(0).status());
        assertEquals(ImportItemStatus.INVALID, report.items().get(1).status());
        assertEquals(ImportItemStatus.INVALID, report.items().get(2).status());
        assertEquals(ImportItemStatus.INVALID, report.items().get(3).status());
        assertEquals(ImportItemStatus.INVALID, report.items().get(4).status());
        assertEquals(ImportItemStatus.DUPLICATE, report.items().get(5).status());
        assertEquals(ImportItemStatus.DUPLICATE, report.items().get(6).status());
    }

    @Test
    @DisplayName("Đọc tệp TSV có UTF-8 BOM và nhập nguyên tử vào SQLite với đầy đủ chiến lược trùng lặp")
    void shouldReadTsvFileAndImportAtomically(@TempDir Path tempDir) throws IOException, SQLException {
        Path tsvPath = tempDir.resolve("quizlet_en.tsv");
        Files.writeString(
                tsvPath,
                "\uFEFFmorning\t/ˈmɔːr.nɪŋ/\tbuổi sáng\r\n"
                        + "evening\t/ˈiːv.nɪŋ/\tbuổi tối\r\n"
                        + "malformed_row_without_tab\r\n",
                StandardCharsets.UTF_8
        );

        Path dbPath = tempDir.resolve("quizlet_atomic.db");
        SqliteConnectionManager connectionManager = new SqliteConnectionManager(dbPath);
        new DatabaseMigrator(connectionManager).migrate();

        DeckRepository deckRepository = new SqliteDeckRepository(connectionManager);
        CardRepository cardRepository = new SqliteCardRepository(connectionManager);
        ReviewStateRepository reviewStateRepository = new SqliteReviewStateRepository(connectionManager);
        AtomicDeckImporter atomicImporter = new AtomicDeckImporter(connectionManager);

        Instant now = Instant.now();
        Deck candidateEnDeck = new Deck(
                null,
                "Quizlet EN Starter",
                TargetLanguage.EN,
                DefinitionLanguage.VI,
                ProficiencyLevel.CEFR_A1,
                null,
                now,
                now
        );
        ParseOptions options = new ParseOptions(
                TermDelimiter.TAB,
                null,
                CardSeparator.NEWLINE,
                CardType.VOCABULARY,
                ProficiencyLevel.CEFR_A1,
                candidateEnDeck
        );

        ImportPreviewReport preview = importer.generatePreview(tsvPath, options, Set.of());
        assertEquals(3, preview.totalCount());
        assertEquals(2, preview.validCount());
        assertEquals(1, preview.malformedCount());

        ImportResult firstImport = atomicImporter.executeImport(preview, null, DuplicateStrategy.SKIP);
        assertEquals(2, firstImport.importedCount());
        assertEquals(0, firstImport.skippedCount());
        assertEquals(1, firstImport.rejectedCount());

        Deck createdDeck = deckRepository.findById(firstImport.targetDeckId()).orElseThrow();
        assertEquals("Quizlet EN Starter", createdDeck.title());
        assertEquals(TargetLanguage.EN, createdDeck.targetLanguage());
        assertEquals(ProficiencyLevel.CEFR_A1, createdDeck.level());

        List<Card> cards = cardRepository.findByDeckId(createdDeck.id());
        assertEquals(2, cards.size());
        assertEquals("/ˈmɔːr.nɪŋ/", cards.get(0).reading());
        for (Card card : cards) {
            ReviewState state = reviewStateRepository.findByCardId(card.id()).orElseThrow();
            assertEquals(CardState.NEW, state.state());
            assertNull(state.dueAt(), "Thẻ mới nhập phải có due_at = NULL");
        }

        // Nhập lại với chiến lược OVERWRITE để cập nhật nghĩa của thẻ trùng
        ImportPreviewReport overwritePreview = importer.generatePreviewFromString(
                "morning\t/ˈmɔːr.nɪŋ/\tbuổi sáng sớm",
                options,
                Set.of("morning")
        );
        assertEquals(1, overwritePreview.duplicateCount());
        ImportResult overwriteResult = atomicImporter.executeImport(
                overwritePreview, createdDeck.id(), DuplicateStrategy.OVERWRITE);
        assertEquals(1, overwriteResult.importedCount());
        assertEquals(0, overwriteResult.skippedCount());

        List<Card> updatedCards = cardRepository.findByDeckId(createdDeck.id());
        assertEquals(2, updatedCards.size());
        assertEquals("buổi sáng sớm", updatedCards.stream()
                .filter(c -> "morning".equals(c.term()))
                .findFirst()
                .orElseThrow()
                .meaning());

        // Nhập lại với chiến lược IMPORT_AS_DUPLICATE để thêm bản sao mới
        ImportResult dupImport = atomicImporter.executeImport(
                overwritePreview, createdDeck.id(), DuplicateStrategy.IMPORT_AS_DUPLICATE);
        assertEquals(1, dupImport.importedCount());
        assertEquals(3, cardRepository.findByDeckId(createdDeck.id()).size());
    }
}
