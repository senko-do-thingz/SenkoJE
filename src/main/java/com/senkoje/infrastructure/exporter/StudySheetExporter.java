package com.senkoje.infrastructure.exporter;

import com.senkoje.domain.model.Card;
import com.senkoje.domain.model.CardExample;
import com.senkoje.domain.model.CardMeaning;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.practice.ClozePrompt;
import com.senkoje.domain.practice.MatchingPair;
import com.senkoje.domain.practice.PracticeCard;
import com.senkoje.domain.practice.PracticeExample;
import com.senkoje.domain.practice.PromptDirection;
import com.senkoje.domain.practice.TestConfig;
import com.senkoje.domain.practice.TestGenerator;
import com.senkoje.domain.practice.TestQuestion;
import com.senkoje.domain.practice.TestQuestionType;
import com.senkoje.domain.practice.TestSheet;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Random;

/**
 * Bộ xuất bảng ôn tập in ấn và đề kiểm tra ngoại tuyến sang định dạng HTML (@media print)
 * hoặc Markdown (.md) hoàn toàn không phụ thuộc tài nguyên mạng hay phông chữ CDN.
 * Hỗ trợ 2 bố cục (Bảng từ vựng/Chú giải và Đề kiểm tra in ấn kèm Đáp án tách trang),
 * lọc phạm vi tất cả thẻ hoạt động hoặc chỉ thẻ gắn sao, thích ứng cột đọc Kana (JA)
 * với phiên âm IPA (EN), mã hóa UTF-8 và thoát ký tự HTML nghiêm ngặt chống XSS.
 */
public class StudySheetExporter {

    private static final DateTimeFormatter ISO_DATE_FORMATTER = DateTimeFormatter.ISO_LOCAL_DATE;

    private final TestGenerator testGenerator;

    /**
     * Định dạng tệp xuất cho bảng ôn tập.
     */
    public enum Format {
        HTML("html"),
        MARKDOWN("md");

        private final String fileExtension;

        Format(String fileExtension) {
            this.fileExtension = fileExtension;
        }

        /**
         * Trả về phần mở rộng tệp chuẩn tương ứng với định dạng xuất.
         *
         * @return chuỗi phần mở rộng không chứa dấu chấm ("html" hoặc "md")
         */
        public String fileExtension() {
            return fileExtension;
        }
    }

    /**
     * Bố cục nội dung của bảng ôn tập xuất ra.
     */
    public enum Layout {
        GLOSSARY,
        PRACTICE_TEST
    }

    /**
     * Phạm vi lọc thẻ học tập đưa vào bảng ôn tập.
     */
    public enum Scope {
        ALL_ACTIVE,
        STARRED_ONLY
    }

    /**
     * Tập tùy chọn bất biến điều khiển định dạng, bố cục, phạm vi thẻ, ngôn ngữ tiêu đề
     * và tham số sinh đề kiểm tra cho {@link StudySheetExporter}.
     *
     * @param format định dạng tệp xuất (HTML hoặc MARKDOWN)
     * @param layout bố cục bảng từ vựng hoặc đề kiểm tra kèm đáp án
     * @param scope phạm vi lọc thẻ (tất cả thẻ hoạt động hoặc chỉ thẻ gắn sao)
     * @param locale ngôn ngữ hiển thị tiêu đề tài liệu (vi hoặc en)
     * @param maxTestQuestions số lượng câu hỏi tối đa cho bố cục đề kiểm tra (>= 1)
     * @param testDirection chiều gợi ý áp dụng cho đề kiểm tra
     * @param exportDate ngày xuất tài liệu (null sẽ tự động lấy ngày hiện tại)
     * @param random nguồn ngẫu nhiên dùng xáo trộn đề kiểm tra (null sẽ khởi tạo mới)
     */
    public record Options(
            Format format,
            Layout layout,
            Scope scope,
            Locale locale,
            int maxTestQuestions,
            PromptDirection testDirection,
            LocalDate exportDate,
            Random random
    ) {

        /**
         * Xác thực và chuẩn hóa các giá trị mặc định an toàn cho tùy chọn xuất bảng ôn tập.
         */
        public Options {
            format = format == null ? Format.HTML : format;
            layout = layout == null ? Layout.GLOSSARY : layout;
            scope = scope == null ? Scope.ALL_ACTIVE : scope;
            locale = locale == null ? Locale.forLanguageTag("vi") : locale;
            if (maxTestQuestions < 1) {
                throw new IllegalArgumentException("maxTestQuestions must be at least 1");
            }
            testDirection = testDirection == null ? PromptDirection.TERM_TO_MEANING : testDirection;
        }

        /**
         * Tạo tùy chọn xuất cơ bản sử dụng tất cả thẻ trong phạm vi cho đề kiểm tra và ngày hiện tại.
         *
         * @param format định dạng xuất
         * @param layout bố cục xuất
         * @param scope phạm vi lọc thẻ
         * @param locale ngôn ngữ giao diện
         * @return đối tượng {@link Options} hoàn chỉnh
         */
        public static Options of(Format format, Layout layout, Scope scope, Locale locale) {
            return new Options(
                    format,
                    layout,
                    scope,
                    locale,
                    TestConfig.ALL_QUESTIONS,
                    PromptDirection.TERM_TO_MEANING,
                    null,
                    null
            );
        }

        /**
         * Tạo tùy chọn xuất cơ bản theo mã ngôn ngữ ("vi" hoặc "en").
         *
         * @param format định dạng xuất
         * @param layout bố cục xuất
         * @param scope phạm vi lọc thẻ
         * @param languageCode mã ngôn ngữ ("vi" hoặc "en")
         * @return đối tượng {@link Options} hoàn chỉnh
         */
        public static Options of(Format format, Layout layout, Scope scope, String languageCode) {
            Locale resolved = (languageCode != null && languageCode.toLowerCase(Locale.ROOT).startsWith("en"))
                    ? Locale.ENGLISH
                    : Locale.forLanguageTag("vi");
            return of(format, layout, scope, resolved);
        }

        /**
         * Kiểm tra tài liệu có sử dụng ngôn ngữ tiêu đề tiếng Việt hay không.
         *
         * @return true nếu locale thuộc tiếng Việt
         */
        public boolean isVietnamese() {
            return "vi".equalsIgnoreCase(locale.getLanguage());
        }
    }

    /**
     * Kết quả thống kê gọn sau khi thực thi xuất bảng ôn tập ra tệp.
     *
     * @param outputPath đường dẫn tệp đã ghi
     * @param exportedCardCount số lượng thẻ đưa vào tài liệu xuất
     * @param questionCount số lượng câu hỏi trong đề (0 nếu là bảng từ vựng)
     */
    public record ExportSummary(
            Path outputPath,
            int exportedCardCount,
            int questionCount
    ) {
    }

    /**
     * Khởi tạo bộ xuất bảng ôn tập với bộ sinh đề kiểm tra mặc định {@link TestGenerator}.
     */
    public StudySheetExporter() {
        this(new TestGenerator());
    }

    /**
     * Khởi tạo bộ xuất bảng ôn tập với {@link TestGenerator} được tiêm vào.
     *
     * @param testGenerator bộ sinh đề kiểm tra thuần miền
     */
    public StudySheetExporter(TestGenerator testGenerator) {
        this.testGenerator = Objects.requireNonNull(testGenerator, "testGenerator must not be null");
    }

    /**
     * Xuất danh sách {@link ExportCardBundle} của một bộ thẻ ra tệp cục bộ theo mã hóa UTF-8.
     *
     * @param deck thông tin bộ thẻ
     * @param bundles danh sách gói thẻ kèm nghĩa phụ và câu ví dụ
     * @param options tùy chọn định dạng, bố cục và phạm vi
     * @param targetPath đường dẫn tệp đích
     * @return bản tóm tắt kết quả xuất gồm số thẻ và số câu hỏi
     * @throws IOException nếu phát sinh lỗi ghi tệp
     */
    public ExportSummary export(
            Deck deck,
            List<ExportCardBundle> bundles,
            Options options,
            Path targetPath
    ) throws IOException {
        Objects.requireNonNull(deck, "deck must not be null");
        Objects.requireNonNull(bundles, "bundles must not be null");
        Objects.requireNonNull(targetPath, "targetPath must not be null");
        List<PracticeCard> practiceCards = toPracticeCards(deck, bundles);
        return exportPracticeCards(deck, practiceCards, options, targetPath);
    }

    /**
     * Xuất danh sách {@link ExportCardBundle} ra luồng ghi ký tự {@link Writer}.
     *
     * @param deck thông tin bộ thẻ
     * @param bundles danh sách gói thẻ kèm nghĩa phụ và câu ví dụ
     * @param options tùy chọn định dạng, bố cục và phạm vi
     * @param writer luồng ghi ký tự đích
     * @throws IOException nếu phát sinh lỗi ghi luồng
     */
    public void export(
            Deck deck,
            List<ExportCardBundle> bundles,
            Options options,
            Writer writer
    ) throws IOException {
        Objects.requireNonNull(writer, "writer must not be null");
        String content = exportToString(deck, bundles, options);
        writer.write(content);
        writer.flush();
    }

    /**
     * Tạo chuỗi nội dung HTML hoặc Markdown hoàn chỉnh từ danh sách {@link ExportCardBundle}.
     *
     * @param deck thông tin bộ thẻ
     * @param bundles danh sách gói thẻ kèm nghĩa phụ và câu ví dụ
     * @param options tùy chọn định dạng, bố cục và phạm vi
     * @return nội dung tài liệu UTF-8 hoàn chỉnh
     */
    public String exportToString(Deck deck, List<ExportCardBundle> bundles, Options options) {
        Objects.requireNonNull(deck, "deck must not be null");
        Objects.requireNonNull(bundles, "bundles must not be null");
        return exportPracticeCardsToString(deck, toPracticeCards(deck, bundles), options);
    }

    /**
     * Xuất danh sách {@link PracticeCard} ra tệp cục bộ theo mã hóa UTF-8.
     *
     * @param deck thông tin bộ thẻ
     * @param cards danh sách thẻ luyện tập (hệ thống tự lọc thẻ tạm ngưng và phạm vi gắn sao)
     * @param options tùy chọn định dạng, bố cục và phạm vi
     * @param targetPath đường dẫn tệp đích
     * @return bản tóm tắt kết quả xuất
     * @throws IOException nếu phát sinh lỗi tạo thư mục hoặc ghi tệp
     */
    public ExportSummary exportPracticeCards(
            Deck deck,
            List<PracticeCard> cards,
            Options options,
            Path targetPath
    ) throws IOException {
        Objects.requireNonNull(deck, "deck must not be null");
        Objects.requireNonNull(cards, "cards must not be null");
        Objects.requireNonNull(targetPath, "targetPath must not be null");

        Options effectiveOptions = options == null
                ? Options.of(Format.HTML, Layout.GLOSSARY, Scope.ALL_ACTIVE, Locale.forLanguageTag("vi"))
                : options;
        RenderedDocument rendered = renderDocument(deck, cards, effectiveOptions);

        Path parent = targetPath.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        try (BufferedWriter writer = Files.newBufferedWriter(targetPath, StandardCharsets.UTF_8)) {
            writer.write(rendered.content());
        }
        return new ExportSummary(targetPath, rendered.exportedCardCount(), rendered.questionCount());
    }

    /**
     * Tạo chuỗi nội dung HTML hoặc Markdown hoàn chỉnh từ danh sách {@link PracticeCard}.
     *
     * @param deck thông tin bộ thẻ
     * @param cards danh sách thẻ luyện tập
     * @param options tùy chọn định dạng, bố cục và phạm vi
     * @return nội dung tài liệu UTF-8 hoàn chỉnh
     */
    public String exportPracticeCardsToString(Deck deck, List<PracticeCard> cards, Options options) {
        Objects.requireNonNull(deck, "deck must not be null");
        Objects.requireNonNull(cards, "cards must not be null");
        Options effectiveOptions = options == null
                ? Options.of(Format.HTML, Layout.GLOSSARY, Scope.ALL_ACTIVE, Locale.forLanguageTag("vi"))
                : options;
        return renderDocument(deck, cards, effectiveOptions).content();
    }

    /**
     * Lọc danh sách thẻ hoạt động theo phạm vi yêu cầu (loại bỏ hoàn toàn thẻ bị tạm ngưng).
     *
     * @param cards danh sách thẻ nguồn
     * @param scope phạm vi lọc thẻ
     * @return danh sách bất biến các thẻ khớp phạm vi
     */
    public static List<PracticeCard> filterByScope(List<PracticeCard> cards, Scope scope) {
        if (cards == null || cards.isEmpty()) {
            return List.of();
        }
        Scope effectiveScope = scope == null ? Scope.ALL_ACTIVE : scope;
        List<PracticeCard> filtered = new ArrayList<>();
        for (PracticeCard card : cards) {
            if (card == null || card.suspended()) {
                continue;
            }
            if (effectiveScope == Scope.STARRED_ONLY && !card.starred()) {
                continue;
            }
            filtered.add(card);
        }
        return List.copyOf(filtered);
    }

    /**
     * Thoát toàn bộ ký tự đặc biệt HTML (&amp;, &lt;, &gt;, &quot;, &#39;) trên mọi trường do người dùng nhập
     * để ngăn chặn triệt để mã độc XSS và lỗi vỡ cấu trúc thẻ HTML.
     *
     * @param raw chuỗi văn bản gốc (có thể null)
     * @return chuỗi đã thoát thực thể HTML an toàn
     */
    public static String escapeHtml(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder(raw.length() + 16);
        for (int i = 0; i < raw.length(); i++) {
            char ch = raw.charAt(i);
            switch (ch) {
                case '&' -> sb.append("&amp;");
                case '<' -> sb.append("&lt;");
                case '>' -> sb.append("&gt;");
                case '"' -> sb.append("&quot;");
                case '\'' -> sb.append("&#39;");
                default -> sb.append(ch);
            }
        }
        return sb.toString();
    }

    /**
     * Chuẩn hóa nội dung ô bảng Markdown bằng cách thay xuống dòng bằng khoảng trắng
     * và thoát dấu sổ thẳng (|) để không bao giờ làm lệch cột bảng Markdown.
     *
     * @param raw chuỗi văn bản gốc (có thể null)
     * @return chuỗi an toàn cho ô bảng Markdown
     */
    public static String escapeMarkdownCell(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String collapsed = raw.replace("\r\n", " ")
                .replace('\r', ' ')
                .replace('\n', ' ')
                .trim();
        return collapsed.replace("|", "\\|");
    }

    /**
     * Chuyển đổi danh sách {@link ExportCardBundle} sang {@link PracticeCard} phục vụ thống nhất
     * luồng xuất bảng từ vựng và sinh đề kiểm tra bằng {@link TestGenerator}.
     *
     * @param deck bộ thẻ sở hữu các thẻ
     * @param bundles danh sách gói thẻ
     * @return danh sách {@link PracticeCard} tương ứng
     */
    public static List<PracticeCard> toPracticeCards(Deck deck, List<ExportCardBundle> bundles) {
        Objects.requireNonNull(deck, "deck must not be null");
        if (bundles == null || bundles.isEmpty()) {
            return List.of();
        }
        long deckId = deck.id() == null ? 0L : deck.id();
        List<PracticeCard> result = new ArrayList<>(bundles.size());
        long syntheticId = 1L;
        for (ExportCardBundle bundle : bundles) {
            if (bundle == null || bundle.card() == null) {
                continue;
            }
            Card card = bundle.card();
            long cardId = card.id() != null ? card.id() : syntheticId++;
            List<String> extraMeanings = new ArrayList<>();
            for (CardMeaning meaning : bundle.meanings()) {
                if (meaning != null && meaning.meaning() != null && !meaning.meaning().isBlank()) {
                    extraMeanings.add(meaning.meaning().trim());
                }
            }
            List<PracticeExample> examples = new ArrayList<>();
            for (CardExample example : bundle.examples()) {
                if (example != null && example.sentence() != null && !example.sentence().isBlank()) {
                    examples.add(new PracticeExample(example.sentence(), example.translation()));
                }
            }
            ProficiencyLevel effectiveLevel = card.level() != null ? card.level() : deck.level();
            result.add(new PracticeCard(
                    cardId,
                    deckId,
                    card.cardType(),
                    deck.targetLanguage(),
                    deck.definitionLanguage(),
                    card.term(),
                    card.reading(),
                    card.meaning(),
                    card.partOfSpeech(),
                    effectiveLevel,
                    card.starred(),
                    card.suspended(),
                    extraMeanings,
                    examples
            ));
        }
        return List.copyOf(result);
    }

    private RenderedDocument renderDocument(Deck deck, List<PracticeCard> rawCards, Options options) {
        List<PracticeCard> activePool = filterByScope(rawCards, Scope.ALL_ACTIVE);
        List<PracticeCard> scopedCards = filterByScope(activePool, options.scope());
        LocalDate effectiveDate = options.exportDate() != null ? options.exportDate() : LocalDate.now();
        SheetLabels labels = SheetLabels.forLocale(options.isVietnamese(), deck.targetLanguage());

        if (options.layout() == Layout.GLOSSARY) {
            String output = options.format() == Format.HTML
                    ? renderGlossaryHtml(deck, scopedCards, options, effectiveDate, labels)
                    : renderGlossaryMarkdown(deck, scopedCards, options, effectiveDate, labels);
            return new RenderedDocument(output, scopedCards.size(), 0);
        }

        TestSheet testSheet = buildPracticeTestSheet(scopedCards, activePool, options);
        String output = options.format() == Format.HTML
                ? renderPracticeTestHtml(deck, testSheet, options, effectiveDate, labels)
                : renderPracticeTestMarkdown(deck, testSheet, options, effectiveDate, labels);
        return new RenderedDocument(output, scopedCards.size(), testSheet.questions().size());
    }

    private TestSheet buildPracticeTestSheet(
            List<PracticeCard> scopedCards,
            List<PracticeCard> activePool,
            Options options
    ) {
        if (scopedCards.isEmpty()) {
            TestConfig emptyConfig = new TestConfig(
                    1,
                    options.testDirection(),
                    EnumSet.allOf(TestQuestionType.class),
                    false,
                    null
            );
            return new TestSheet(emptyConfig, List.of(), 0);
        }
        int questionCount = Math.max(1, Math.min(options.maxTestQuestions(), scopedCards.size()));
        TestConfig config = new TestConfig(
                questionCount,
                options.testDirection(),
                EnumSet.allOf(TestQuestionType.class),
                false,
                null
        );
        Random effectiveRandom = options.random() != null ? options.random() : new Random();
        return testGenerator.generate(scopedCards, activePool, config, null, effectiveRandom);
    }

    private String renderGlossaryHtml(
            Deck deck,
            List<PracticeCard> cards,
            Options options,
            LocalDate exportDate,
            SheetLabels labels
    ) {
        StringBuilder html = new StringBuilder(4096);
        appendHtmlDocumentStart(
                html,
                deck.title() + " - " + labels.glossaryDocSuffix(),
                options.isVietnamese() ? "vi" : "en"
        );
        appendHtmlHeader(html, deck, labels.glossaryBadge(), cards.size(), options.scope(), exportDate, labels);

        if (cards.isEmpty()) {
            html.append("    <p class=\"empty-notice\">")
                    .append(escapeHtml(labels.emptyCardsNotice()))
                    .append("</p>\n");
        } else {
            html.append("    <table class=\"glossary-table\">\n");
            html.append("      <thead>\n");
            html.append("        <tr>\n");
            html.append("          <th class=\"col-index\">#</th>\n");
            html.append("          <th class=\"col-term\">").append(escapeHtml(labels.colTerm())).append("</th>\n");
            html.append("          <th class=\"col-reading\">").append(escapeHtml(labels.colReading())).append("</th>\n");
            html.append("          <th class=\"col-meaning\">").append(escapeHtml(labels.colMeaning())).append("</th>\n");
            html.append("          <th class=\"col-example\">").append(escapeHtml(labels.colExample())).append("</th>\n");
            html.append("        </tr>\n");
            html.append("      </thead>\n");
            html.append("      <tbody>\n");

            for (int i = 0; i < cards.size(); i++) {
                PracticeCard card = cards.get(i);
                html.append("        <tr>\n");
                html.append("          <td class=\"col-index\">").append(i + 1).append("</td>\n");
                html.append("          <td class=\"col-term\"><div class=\"term-main\">")
                        .append(escapeHtml(card.term()))
                        .append("</div>");
                if (!card.partOfSpeech().isEmpty()) {
                    html.append("<div class=\"term-pos\">")
                            .append(escapeHtml(card.partOfSpeech()))
                            .append("</div>");
                }
                html.append("</td>\n");
                html.append("          <td class=\"col-reading\">")
                        .append(card.hasReading() ? escapeHtml(card.reading()) : "-")
                        .append("</td>\n");
                html.append("          <td class=\"col-meaning\">")
                        .append(escapeHtml(formatAllMeanings(card)))
                        .append("</td>\n");
                html.append("          <td class=\"col-example\">");
                if (card.examples().isEmpty()) {
                    html.append("-");
                } else {
                    PracticeExample first = card.examples().get(0);
                    html.append("<div class=\"example-sentence\">")
                            .append(escapeHtml(first.sentence()))
                            .append("</div>");
                    if (!first.translation().isEmpty()) {
                        html.append("<div class=\"example-translation\">")
                                .append(escapeHtml(first.translation()))
                                .append("</div>");
                    }
                }
                html.append("</td>\n");
                html.append("        </tr>\n");
            }

            html.append("      </tbody>\n");
            html.append("    </table>\n");
        }

        appendHtmlFooterAndClose(html, labels);
        return html.toString();
    }

    private String renderGlossaryMarkdown(
            Deck deck,
            List<PracticeCard> cards,
            Options options,
            LocalDate exportDate,
            SheetLabels labels
    ) {
        StringBuilder md = new StringBuilder(2048);
        appendMarkdownHeader(md, deck, labels.glossaryBadge(), cards.size(), options.scope(), exportDate, labels);

        if (cards.isEmpty()) {
            md.append(labels.emptyCardsNotice()).append("\n");
            return md.toString();
        }

        md.append("| # | ")
                .append(labels.colTerm())
                .append(" | ")
                .append(labels.colReading())
                .append(" | ")
                .append(labels.colMeaning())
                .append(" | ")
                .append(labels.colExample())
                .append(" |\n");
        md.append("| --- | --- | --- | --- | --- |\n");

        for (int i = 0; i < cards.size(); i++) {
            PracticeCard card = cards.get(i);
            String termCell = escapeMarkdownCell(card.term());
            if (!card.partOfSpeech().isEmpty()) {
                termCell = termCell + " (" + escapeMarkdownCell(card.partOfSpeech()) + ")";
            }
            String readingCell = card.hasReading() ? escapeMarkdownCell(card.reading()) : "-";
            String meaningCell = escapeMarkdownCell(formatAllMeanings(card));
            String exampleCell = formatFirstExampleInline(card);
            md.append("| ")
                    .append(i + 1)
                    .append(" | ")
                    .append(termCell)
                    .append(" | ")
                    .append(readingCell)
                    .append(" | ")
                    .append(meaningCell)
                    .append(" | ")
                    .append(exampleCell.isEmpty() ? "-" : escapeMarkdownCell(exampleCell))
                    .append(" |\n");
        }
        return md.toString();
    }

    private String renderPracticeTestHtml(
            Deck deck,
            TestSheet testSheet,
            Options options,
            LocalDate exportDate,
            SheetLabels labels
    ) {
        StringBuilder html = new StringBuilder(6144);
        appendHtmlDocumentStart(
                html,
                deck.title() + " - " + labels.testDocSuffix(),
                options.isVietnamese() ? "vi" : "en"
        );
        appendHtmlHeader(
                html,
                deck,
                labels.testBadge(),
                testSheet.totalItems(),
                options.scope(),
                exportDate,
                labels
        );

        // Dòng điền thông tin học viên phục vụ in giấy kiểm tra trực tiếp
        html.append("    <div class=\"student-info-bar\">\n");
        html.append("      <div class=\"student-field\"><span class=\"field-label\">")
                .append(escapeHtml(labels.studentNameLabel()))
                .append(":</span><span class=\"fill-line fill-line-wide\"></span></div>\n");
        html.append("      <div class=\"student-field\"><span class=\"field-label\">")
                .append(escapeHtml(labels.studentDateLabel()))
                .append(":</span><span class=\"fill-line fill-line-medium\"></span></div>\n");
        html.append("      <div class=\"student-field\"><span class=\"field-label\">")
                .append(escapeHtml(labels.studentScoreLabel()))
                .append(":</span><span class=\"fill-line fill-line-short\"></span><span>/ ")
                .append(testSheet.totalItems())
                .append("</span></div>\n");
        html.append("    </div>\n");

        if (testSheet.isEmpty()) {
            html.append("    <p class=\"empty-notice\">")
                    .append(escapeHtml(labels.emptyCardsNotice()))
                    .append("</p>\n");
            appendHtmlFooterAndClose(html, labels);
            return html.toString();
        }

        html.append("    <section class=\"test-questions-section\">\n");
        for (TestQuestion question : testSheet.questions()) {
            appendHtmlQuestionBlock(html, question, labels);
        }
        html.append("    </section>\n");

        // Phần đáp án luôn tự động ngắt sang trang mới khi in ấn (page-break-before: always)
        html.append("    <section class=\"answer-key-section\">\n");
        html.append("      <h2 class=\"answer-key-heading\">")
                .append(escapeHtml(labels.answerKeyHeading()))
                .append(" - ")
                .append(escapeHtml(deck.title()))
                .append("</h2>\n");
        html.append("      <ol class=\"answer-key-list\">\n");
        for (TestQuestion question : testSheet.questions()) {
            html.append("        <li><span class=\"answer-key-qnum\">")
                    .append(escapeHtml(labels.questionPrefix()))
                    .append(question.questionNumber())
                    .append(".</span> ")
                    .append(escapeHtml(formatAnswerKeySummary(question, labels)))
                    .append("</li>\n");
        }
        html.append("      </ol>\n");
        html.append("    </section>\n");

        appendHtmlFooterAndClose(html, labels);
        return html.toString();
    }

    private void appendHtmlQuestionBlock(StringBuilder html, TestQuestion question, SheetLabels labels) {
        html.append("      <article class=\"question-card\">\n");
        html.append("        <div class=\"question-header\">\n");
        html.append("          <span class=\"question-number\">")
                .append(escapeHtml(labels.questionPrefix()))
                .append(question.questionNumber())
                .append("</span>\n");
        html.append("          <span class=\"question-type-badge\">")
                .append(escapeHtml(labels.questionTypeLabel(question.type())))
                .append("</span>\n");
        html.append("        </div>\n");

        if (question instanceof TestQuestion.MultipleChoiceQuestion mcq) {
            html.append("        <p class=\"question-prompt\">")
                    .append(escapeHtml(mcq.promptText()))
                    .append("</p>\n");
            html.append("        <ul class=\"mcq-options\">\n");
            for (int i = 0; i < mcq.options().size(); i++) {
                String letter = optionLetter(i);
                html.append("          <li><span class=\"choice-box\"></span><strong>")
                        .append(letter)
                        .append(".</strong> ")
                        .append(escapeHtml(mcq.options().get(i)))
                        .append("</li>\n");
            }
            html.append("        </ul>\n");
        } else if (question instanceof TestQuestion.WrittenQuestion written) {
            html.append("        <p class=\"question-prompt\">")
                    .append(escapeHtml(written.promptText()))
                    .append("</p>\n");
            ClozePrompt cloze = written.clozePrompt();
            if (cloze != null && !cloze.translation().isEmpty()) {
                html.append("        <p class=\"question-hint\">")
                        .append(escapeHtml(cloze.translation()))
                        .append("</p>\n");
            }
            html.append("        <div class=\"written-answer-line\"><span class=\"written-label\">")
                    .append(escapeHtml(labels.writtenAnswerLabel()))
                    .append(":</span><span class=\"fill-line fill-line-full\"></span></div>\n");
        } else if (question instanceof TestQuestion.TrueFalseQuestion tf) {
            html.append("        <p class=\"question-prompt\">")
                    .append(escapeHtml(tf.promptText()))
                    .append(" -&gt; ")
                    .append(escapeHtml(tf.displayedAnswer()))
                    .append("</p>\n");
            html.append("        <div class=\"tf-options\">\n");
            html.append("          <span><span class=\"choice-box\"></span>")
                    .append(escapeHtml(labels.trueLabel()))
                    .append("</span>\n");
            html.append("          <span><span class=\"choice-box\"></span>")
                    .append(escapeHtml(labels.falseLabel()))
                    .append("</span>\n");
            html.append("        </div>\n");
        } else if (question instanceof TestQuestion.MatchingQuestion matching) {
            html.append("        <p class=\"question-hint\">")
                    .append(escapeHtml(labels.matchingInstruction()))
                    .append("</p>\n");
            html.append("        <table class=\"matching-table\">\n");
            html.append("          <tbody>\n");
            int rows = Math.max(matching.pairs().size(), matching.shuffledAnswerChoices().size());
            for (int i = 0; i < rows; i++) {
                html.append("            <tr>\n");
                html.append("              <td class=\"matching-left\">");
                if (i < matching.pairs().size()) {
                    MatchingPair pair = matching.pairs().get(i);
                    html.append("<span class=\"matching-blank\"></span><strong>")
                            .append(i + 1)
                            .append(".</strong> ")
                            .append(escapeHtml(pair.promptText()));
                }
                html.append("</td>\n");
                html.append("              <td class=\"matching-right\">");
                if (i < matching.shuffledAnswerChoices().size()) {
                    html.append("<strong>")
                            .append(optionLetter(i))
                            .append(".</strong> ")
                            .append(escapeHtml(matching.shuffledAnswerChoices().get(i)));
                }
                html.append("</td>\n");
                html.append("            </tr>\n");
            }
            html.append("          </tbody>\n");
            html.append("        </table>\n");
        }

        html.append("      </article>\n");
    }

    private String renderPracticeTestMarkdown(
            Deck deck,
            TestSheet testSheet,
            Options options,
            LocalDate exportDate,
            SheetLabels labels
    ) {
        StringBuilder md = new StringBuilder(3072);
        appendMarkdownHeader(
                md,
                deck,
                labels.testBadge(),
                testSheet.totalItems(),
                options.scope(),
                exportDate,
                labels
        );

        md.append("**")
                .append(labels.studentNameLabel())
                .append(":** ________________________   **")
                .append(labels.studentDateLabel())
                .append(":** ______________   **")
                .append(labels.studentScoreLabel())
                .append(":** ______ / ")
                .append(testSheet.totalItems())
                .append("\n\n");

        if (testSheet.isEmpty()) {
            md.append(labels.emptyCardsNotice()).append("\n");
            return md.toString();
        }

        for (TestQuestion question : testSheet.questions()) {
            md.append("### ")
                    .append(labels.questionPrefix())
                    .append(question.questionNumber())
                    .append(" (")
                    .append(labels.questionTypeLabel(question.type()))
                    .append(")\n\n");

            if (question instanceof TestQuestion.MultipleChoiceQuestion mcq) {
                md.append(mcq.promptText()).append("\n\n");
                for (int i = 0; i < mcq.options().size(); i++) {
                    md.append("- [ ] ")
                            .append(optionLetter(i))
                            .append(". ")
                            .append(mcq.options().get(i))
                            .append("\n");
                }
                md.append("\n");
            } else if (question instanceof TestQuestion.WrittenQuestion written) {
                md.append(written.promptText()).append("\n\n");
                ClozePrompt cloze = written.clozePrompt();
                if (cloze != null && !cloze.translation().isEmpty()) {
                    md.append("_").append(cloze.translation()).append("_\n\n");
                }
                md.append(labels.writtenAnswerLabel())
                        .append(": ________________________________________\n\n");
            } else if (question instanceof TestQuestion.TrueFalseQuestion tf) {
                md.append(tf.promptText())
                        .append(" -> ")
                        .append(tf.displayedAnswer())
                        .append("\n\n");
                md.append("- [ ] ").append(labels.trueLabel()).append("\n");
                md.append("- [ ] ").append(labels.falseLabel()).append("\n\n");
            } else if (question instanceof TestQuestion.MatchingQuestion matching) {
                md.append(labels.matchingInstruction()).append("\n\n");
                md.append("| # | ")
                        .append(labels.matchingPromptCol())
                        .append(" | ")
                        .append(labels.matchingChoiceCol())
                        .append(" |\n");
                md.append("| --- | --- | --- |\n");
                int rows = Math.max(matching.pairs().size(), matching.shuffledAnswerChoices().size());
                for (int i = 0; i < rows; i++) {
                    String left = i < matching.pairs().size()
                            ? "[ ] " + (i + 1) + ". " + escapeMarkdownCell(matching.pairs().get(i).promptText())
                            : "";
                    String right = i < matching.shuffledAnswerChoices().size()
                            ? optionLetter(i) + ". " + escapeMarkdownCell(matching.shuffledAnswerChoices().get(i))
                            : "";
                    md.append("| ").append(i + 1).append(" | ").append(left).append(" | ").append(right).append(" |\n");
                }
                md.append("\n");
            }
        }

        // Ngăn cách rõ ràng phần Đáp án riêng biệt ở cuối tài liệu Markdown
        md.append("---\n\n");
        md.append("## ").append(labels.answerKeyHeading()).append("\n\n");
        for (TestQuestion question : testSheet.questions()) {
            md.append(question.questionNumber())
                    .append(". **")
                    .append(labels.questionPrefix())
                    .append(question.questionNumber())
                    .append(":** ")
                    .append(formatAnswerKeySummary(question, labels))
                    .append("\n");
        }
        return md.toString();
    }

    private String formatAnswerKeySummary(TestQuestion question, SheetLabels labels) {
        if (question instanceof TestQuestion.MultipleChoiceQuestion mcq) {
            int correctIndex = mcq.options().indexOf(mcq.correctAnswer());
            if (correctIndex >= 0) {
                return optionLetter(correctIndex) + ") " + mcq.correctAnswer();
            }
            return mcq.correctAnswer();
        }
        if (question instanceof TestQuestion.WrittenQuestion written) {
            if (written.effectiveDirection() == PromptDirection.MEANING_TO_TERM
                    && written.card().hasReading()) {
                return written.expectedAnswer() + " (" + written.card().reading() + ")";
            }
            return written.expectedAnswer();
        }
        if (question instanceof TestQuestion.TrueFalseQuestion tf) {
            if (tf.statementTrue()) {
                return labels.trueLabel();
            }
            return labels.falseLabel() + " (" + labels.correctAnswerPrefix() + ": " + tf.actualCorrectAnswer() + ")";
        }
        if (question instanceof TestQuestion.MatchingQuestion matching) {
            List<String> pairAnswers = new ArrayList<>(matching.pairs().size());
            List<String> choices = matching.shuffledAnswerChoices();
            for (int i = 0; i < matching.pairs().size(); i++) {
                MatchingPair pair = matching.pairs().get(i);
                int choiceIdx = choices.indexOf(pair.answerText());
                String letter = choiceIdx >= 0 ? optionLetter(choiceIdx) : "?";
                pairAnswers.add((i + 1) + " -> " + letter + " (" + pair.answerText() + ")");
            }
            return String.join("; ", pairAnswers);
        }
        return "";
    }

    private void appendHtmlDocumentStart(StringBuilder html, String documentTitle, String htmlLang) {
        html.append("<!DOCTYPE html>\n");
        html.append("<html lang=\"").append(escapeHtml(htmlLang)).append("\">\n");
        html.append("<head>\n");
        html.append("  <meta charset=\"UTF-8\">\n");
        html.append("  <meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">\n");
        html.append("  <title>").append(escapeHtml(documentTitle)).append("</title>\n");
        html.append("  <style>\n");
        html.append(OFFLINE_PRINT_CSS);
        html.append("  </style>\n");
        html.append("</head>\n");
        html.append("<body>\n");
        html.append("  <main class=\"sheet-container\">\n");
    }

    private void appendHtmlHeader(
            StringBuilder html,
            Deck deck,
            String layoutBadge,
            int itemCount,
            Scope scope,
            LocalDate exportDate,
            SheetLabels labels
    ) {
        html.append("    <header class=\"sheet-header\">\n");
        html.append("      <div class=\"sheet-title-row\">\n");
        html.append("        <h1>").append(escapeHtml(deck.title())).append("</h1>\n");
        html.append("        <span class=\"layout-badge\">").append(escapeHtml(layoutBadge)).append("</span>\n");
        html.append("      </div>\n");
        if (deck.description() != null && !deck.description().isBlank()) {
            html.append("      <p class=\"deck-description\">")
                    .append(escapeHtml(deck.description().trim()))
                    .append("</p>\n");
        }
        html.append("      <div class=\"meta-row\">\n");
        html.append("        <span class=\"meta-item\"><strong>")
                .append(escapeHtml(labels.metaLanguageLabel()))
                .append(":</strong> ")
                .append(escapeHtml(labels.languageDisplayName()))
                .append("</span>\n");
        String levelText = formatDeckLevel(deck);
        if (!levelText.isEmpty()) {
            html.append("        <span class=\"meta-item\"><strong>")
                    .append(escapeHtml(labels.metaLevelLabel()))
                    .append(":</strong> ")
                    .append(escapeHtml(levelText))
                    .append("</span>\n");
        }
        html.append("        <span class=\"meta-item\"><strong>")
                .append(escapeHtml(labels.metaScopeLabel()))
                .append(":</strong> ")
                .append(escapeHtml(labels.scopeDisplayName(scope)))
                .append("</span>\n");
        html.append("        <span class=\"meta-item\"><strong>")
                .append(escapeHtml(labels.metaCountLabel()))
                .append(":</strong> ")
                .append(itemCount)
                .append("</span>\n");
        html.append("        <span class=\"meta-item\"><strong>")
                .append(escapeHtml(labels.metaDateLabel()))
                .append(":</strong> ")
                .append(ISO_DATE_FORMATTER.format(exportDate))
                .append("</span>\n");
        html.append("      </div>\n");
        html.append("    </header>\n");
    }

    private void appendHtmlFooterAndClose(StringBuilder html, SheetLabels labels) {
        html.append("    <footer class=\"sheet-footer\">")
                .append(escapeHtml(labels.footerText()))
                .append("</footer>\n");
        html.append("  </main>\n");
        html.append("</body>\n");
        html.append("</html>\n");
    }

    private void appendMarkdownHeader(
            StringBuilder md,
            Deck deck,
            String layoutBadge,
            int itemCount,
            Scope scope,
            LocalDate exportDate,
            SheetLabels labels
    ) {
        md.append("# ").append(deck.title()).append(" - ").append(layoutBadge).append("\n\n");
        if (deck.description() != null && !deck.description().isBlank()) {
            md.append("> ").append(deck.description().trim()).append("\n\n");
        }
        List<String> metaParts = new ArrayList<>();
        metaParts.add("**" + labels.metaLanguageLabel() + ":** " + labels.languageDisplayName());
        String levelText = formatDeckLevel(deck);
        if (!levelText.isEmpty()) {
            metaParts.add("**" + labels.metaLevelLabel() + ":** " + levelText);
        }
        metaParts.add("**" + labels.metaScopeLabel() + ":** " + labels.scopeDisplayName(scope));
        metaParts.add("**" + labels.metaCountLabel() + ":** " + itemCount);
        metaParts.add("**" + labels.metaDateLabel() + ":** " + ISO_DATE_FORMATTER.format(exportDate));
        md.append(String.join(" | ", metaParts)).append("\n\n");
    }

    private static String formatDeckLevel(Deck deck) {
        ProficiencyLevel level = deck.level();
        if (level == null) {
            return "";
        }
        // Cách ly nghiêm JA/EN: chỉ gắn tiền tố JLPT cho bộ thẻ tiếng Nhật và CEFR cho trình độ CEFR
        if (deck.targetLanguage() == TargetLanguage.JA && level.isJlpt()) {
            return "JLPT " + level.code();
        }
        if (level.isCefr()) {
            return "CEFR " + level.code();
        }
        return level.code();
    }

    private static String formatAllMeanings(PracticeCard card) {
        List<String> all = card.allMeanings();
        return all.isEmpty() ? "-" : String.join("; ", all);
    }

    private static String formatFirstExampleInline(PracticeCard card) {
        if (card.examples().isEmpty()) {
            return "";
        }
        PracticeExample first = card.examples().get(0);
        if (first.translation().isEmpty()) {
            return first.sentence();
        }
        return first.sentence() + " - " + first.translation();
    }

    private static String optionLetter(int index) {
        if (index >= 0 && index < 26) {
            return String.valueOf((char) ('A' + index));
        }
        return String.valueOf(index + 1);
    }

    private record RenderedDocument(
            String content,
            int exportedCardCount,
            int questionCount
    ) {
    }

    /**
     * Bộ nhãn bản địa hóa nội bộ (tiếng Việt và tiếng Anh) thích ứng theo ngôn ngữ đích của bộ thẻ.
     */
    private record SheetLabels(
            String glossaryDocSuffix,
            String glossaryBadge,
            String testDocSuffix,
            String testBadge,
            String metaLanguageLabel,
            String languageDisplayName,
            String metaLevelLabel,
            String metaScopeLabel,
            String scopeAllLabel,
            String scopeStarredLabel,
            String metaCountLabel,
            String metaDateLabel,
            String colTerm,
            String colReading,
            String colMeaning,
            String colExample,
            String emptyCardsNotice,
            String studentNameLabel,
            String studentDateLabel,
            String studentScoreLabel,
            String questionPrefix,
            String typeMcq,
            String typeWritten,
            String typeTrueFalse,
            String typeMatching,
            String writtenAnswerLabel,
            String trueLabel,
            String falseLabel,
            String matchingInstruction,
            String matchingPromptCol,
            String matchingChoiceCol,
            String answerKeyHeading,
            String correctAnswerPrefix,
            String footerText
    ) {

        static SheetLabels forLocale(boolean vietnamese, TargetLanguage targetLanguage) {
            boolean isJapanese = targetLanguage == TargetLanguage.JA;
            if (vietnamese) {
                return new SheetLabels(
                        "Bảng từ vựng",
                        "Bảng từ vựng",
                        "Đề kiểm tra in ấn",
                        "Đề kiểm tra in ấn",
                        "Ngôn ngữ",
                        isJapanese ? "Tiếng Nhật (JA)" : "Tiếng Anh (EN)",
                        "Trình độ",
                        "Phạm vi",
                        "Tất cả thẻ hoạt động",
                        "Chỉ thẻ gắn sao",
                        "Số thẻ",
                        "Ngày xuất",
                        "Thuật ngữ",
                        isJapanese ? "Cách đọc (Kana)" : "Phiên âm (IPA)",
                        "Nghĩa",
                        "Câu ví dụ",
                        "Không có thẻ nào khớp phạm vi đã chọn.",
                        "Họ và tên",
                        "Ngày",
                        "Điểm",
                        "Câu ",
                        "Trắc nghiệm",
                        "Tự luận",
                        "Đúng / Sai",
                        "Nối cặp",
                        "Trả lời",
                        "Đúng",
                        "Sai",
                        "Điền chữ cái tương ứng ở cột phải vào ô trống bên trái.",
                        "Mục gợi ý",
                        "Lựa chọn",
                        "Đáp án",
                        "Đáp án đúng",
                        "Tạo ngoại tuyến bởi SenkoJE"
                );
            }
            return new SheetLabels(
                    "Study Sheet",
                    "Vocabulary Glossary",
                    "Practice Test",
                    "Printable Practice Test",
                    "Language",
                    isJapanese ? "Japanese (JA)" : "English (EN)",
                    "Level",
                    "Scope",
                    "All Active Cards",
                    "Starred Cards Only",
                    "Cards",
                    "Exported",
                    "Term",
                    isJapanese ? "Reading (Kana)" : "IPA / Pronunciation",
                    "Meaning",
                    "Example",
                    "No cards match the selected scope.",
                    "Name",
                    "Date",
                    "Score",
                    "Q",
                    "Multiple Choice",
                    "Written",
                    "True / False",
                    "Matching",
                    "Answer",
                    "True",
                    "False",
                    "Write the matching letter from the right column next to each item on the left.",
                    "Prompt",
                    "Choice",
                    "Answer Key",
                    "Correct",
                    "Generated offline by SenkoJE"
            );
        }

        String scopeDisplayName(Scope scope) {
            return scope == Scope.STARRED_ONLY ? scopeStarredLabel : scopeAllLabel;
        }

        String questionTypeLabel(TestQuestionType type) {
            return switch (type) {
                case MULTIPLE_CHOICE -> typeMcq;
                case WRITTEN -> typeWritten;
                case TRUE_FALSE -> typeTrueFalse;
                case MATCHING -> typeMatching;
            };
        }
    }

    // Bảng định dạng CSS thuần ngoại tuyến tối ưu cho xem màn hình lẫn in giấy A4 (@media print)
    private static final String OFFLINE_PRINT_CSS = """
                * {
                  box-sizing: border-box;
                }
                body {
                  margin: 0;
                  padding: 24px;
                  background: #ffffff;
                  color: #18181b;
                  font-family: 'Noto Sans JP', 'Yu Gothic', 'Meiryo', 'Hiragino Kaku Gothic ProN', system-ui, -apple-system, 'Segoe UI', sans-serif;
                  font-size: 14px;
                  line-height: 1.55;
                }
                .sheet-container {
                  max-width: 960px;
                  margin: 0 auto;
                }
                .sheet-header {
                  border-bottom: 2px solid #27272a;
                  padding-bottom: 12px;
                  margin-bottom: 18px;
                }
                .sheet-title-row {
                  display: flex;
                  flex-wrap: wrap;
                  align-items: baseline;
                  justify-content: space-between;
                  gap: 10px;
                }
                .sheet-header h1 {
                  margin: 0;
                  font-size: 22px;
                  line-height: 1.3;
                }
                .layout-badge {
                  display: inline-block;
                  padding: 3px 10px;
                  border: 1px solid #3f3f46;
                  border-radius: 4px;
                  font-size: 12px;
                  font-weight: 600;
                }
                .deck-description {
                  margin: 6px 0 0 0;
                  color: #52525b;
                  font-size: 13px;
                }
                .meta-row {
                  display: flex;
                  flex-wrap: wrap;
                  gap: 14px;
                  margin-top: 10px;
                  font-size: 12.5px;
                  color: #3f3f46;
                }
                .empty-notice {
                  padding: 16px;
                  border: 1px dashed #a1a1aa;
                  border-radius: 6px;
                  color: #52525b;
                }
                .glossary-table {
                  width: 100%;
                  border-collapse: collapse;
                  table-layout: auto;
                }
                .glossary-table thead {
                  display: table-header-group;
                }
                .glossary-table th,
                .glossary-table td {
                  border: 1px solid #d4d4d8;
                  padding: 8px 10px;
                  vertical-align: top;
                  text-align: left;
                }
                .glossary-table th {
                  background: #f4f4f5;
                  font-weight: 700;
                  font-size: 13px;
                }
                .glossary-table tr {
                  break-inside: avoid;
                  page-break-inside: avoid;
                }
                .col-index {
                  width: 40px;
                  text-align: center;
                  color: #52525b;
                }
                .col-term {
                  width: 22%;
                }
                .col-reading {
                  width: 18%;
                  color: #27272a;
                }
                .col-meaning {
                  width: 26%;
                }
                .col-example {
                  width: 30%;
                }
                .term-main {
                  font-weight: 700;
                  font-size: 15px;
                }
                .term-pos {
                  font-size: 11.5px;
                  color: #52525b;
                  margin-top: 2px;
                }
                .example-sentence {
                  font-size: 13px;
                }
                .example-translation {
                  font-size: 12px;
                  color: #52525b;
                  margin-top: 2px;
                }
                .student-info-bar {
                  display: flex;
                  flex-wrap: wrap;
                  gap: 18px;
                  margin-bottom: 18px;
                  padding: 10px 12px;
                  border: 1px solid #d4d4d8;
                  border-radius: 6px;
                  font-size: 13px;
                }
                .student-field {
                  display: flex;
                  align-items: baseline;
                  gap: 6px;
                }
                .field-label {
                  font-weight: 600;
                }
                .fill-line {
                  display: inline-block;
                  border-bottom: 1px solid #52525b;
                  height: 16px;
                }
                .fill-line-wide {
                  width: 200px;
                }
                .fill-line-medium {
                  width: 110px;
                }
                .fill-line-short {
                  width: 48px;
                }
                .fill-line-full {
                  flex: 1;
                  min-width: 200px;
                }
                .question-card {
                  border: 1px solid #d4d4d8;
                  border-radius: 6px;
                  padding: 12px 14px;
                  margin-bottom: 12px;
                  break-inside: avoid;
                  page-break-inside: avoid;
                }
                .question-header {
                  display: flex;
                  justify-content: space-between;
                  align-items: center;
                  margin-bottom: 6px;
                }
                .question-number {
                  font-weight: 700;
                  font-size: 14px;
                }
                .question-type-badge {
                  font-size: 11.5px;
                  color: #52525b;
                  border: 1px solid #d4d4d8;
                  border-radius: 4px;
                  padding: 1px 7px;
                }
                .question-prompt {
                  margin: 4px 0 8px 0;
                  font-size: 15px;
                  font-weight: 600;
                }
                .question-hint {
                  margin: 0 0 8px 0;
                  font-size: 12.5px;
                  color: #52525b;
                }
                .mcq-options {
                  list-style: none;
                  margin: 0;
                  padding: 0;
                  display: grid;
                  grid-template-columns: repeat(2, minmax(0, 1fr));
                  gap: 6px 16px;
                }
                .mcq-options li {
                  display: flex;
                  align-items: baseline;
                  gap: 6px;
                }
                .choice-box {
                  display: inline-block;
                  width: 12px;
                  height: 12px;
                  border: 1.5px solid #3f3f46;
                  border-radius: 2px;
                  flex-shrink: 0;
                  margin-right: 4px;
                  vertical-align: middle;
                }
                .written-answer-line {
                  display: flex;
                  align-items: baseline;
                  gap: 8px;
                  margin-top: 8px;
                }
                .written-label {
                  font-size: 13px;
                  font-weight: 600;
                  color: #3f3f46;
                }
                .tf-options {
                  display: flex;
                  gap: 28px;
                  margin-top: 6px;
                }
                .matching-table {
                  width: 100%;
                  border-collapse: collapse;
                }
                .matching-table td {
                  border: 1px solid #e4e4e7;
                  padding: 6px 9px;
                  vertical-align: top;
                  width: 50%;
                }
                .matching-blank {
                  display: inline-block;
                  width: 24px;
                  border-bottom: 1px solid #3f3f46;
                  margin-right: 6px;
                }
                .answer-key-section {
                  margin-top: 28px;
                  padding-top: 14px;
                  border-top: 2px solid #27272a;
                  page-break-before: always;
                  break-before: page;
                }
                .answer-key-heading {
                  margin: 0 0 12px 0;
                  font-size: 18px;
                }
                .answer-key-list {
                  margin: 0;
                  padding-left: 20px;
                }
                .answer-key-list li {
                  margin-bottom: 6px;
                  break-inside: avoid;
                  page-break-inside: avoid;
                }
                .answer-key-qnum {
                  font-weight: 700;
                }
                .sheet-footer {
                  margin-top: 20px;
                  padding-top: 8px;
                  border-top: 1px solid #e4e4e7;
                  font-size: 11.5px;
                  color: #71717a;
                  text-align: right;
                }
                @page {
                  size: A4;
                  margin: 15mm;
                }
                @media print {
                  body {
                    padding: 0;
                    font-size: 11pt;
                    font-family: 'Noto Sans JP', 'Yu Gothic', 'Meiryo', sans-serif;
                    color: #000000;
                    background: #ffffff;
                  }
                  .sheet-container {
                    max-width: none;
                  }
                  .glossary-table th {
                    background: #f4f4f5 !important;
                    -webkit-print-color-adjust: exact;
                    print-color-adjust: exact;
                  }
                  .answer-key-section {
                    page-break-before: always;
                    break-before: page;
                  }
                }
            """;
}
