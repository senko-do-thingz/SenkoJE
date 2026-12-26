package com.senkoje.infrastructure.importer;

import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.service.CardValidator;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Tiện ích phân tích văn bản dán nhanh kiểu Quizlet hoặc tệp TSV/TXT trước khi nhập vào bộ thẻ.
 * Hỗ trợ định dạng 2 cột (thuật ngữ - nghĩa) và 3 cột (thuật ngữ - cách đọc/IPA - nghĩa)
 * với ký tự phân tách cột và ký tự ngăn cách thẻ tùy chỉnh, tương thích trực tiếp với AtomicDeckImporter.
 */
public class QuizletTextImporter {

    private static final Pattern BLANK_LINE_SPLIT_PATTERN = Pattern.compile("\\n[ \\t]*\\n+");

    private final Clock clock;

    /**
     * Khởi tạo bộ phân tích dán nhanh Quizlet sử dụng đồng hồ UTC mặc định của hệ thống.
     */
    public QuizletTextImporter() {
        this(Clock.systemUTC());
    }

    /**
     * Khởi tạo bộ phân tích dán nhanh Quizlet với đồng hồ được tiêm vào phục vụ kiểm thử.
     *
     * @param clock nguồn cung cấp thời gian
     */
    public QuizletTextImporter(Clock clock) {
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * Ký tự phân tách giữa thuật ngữ, cách đọc tùy chọn và nghĩa chính trên mỗi bản ghi.
     */
    public enum TermDelimiter {
        TAB("\t"),
        COMMA(","),
        SEMICOLON(";"),
        HYPHEN(" - "),
        CUSTOM(null);

        private final String fixedToken;

        TermDelimiter(String fixedToken) {
            this.fixedToken = fixedToken;
        }

        /**
         * Lấy chuỗi phân tách cố định nếu không phải chế độ tùy chỉnh.
         *
         * @return chuỗi phân tách cố định hoặc null với CUSTOM
         */
        public String fixedToken() {
            return fixedToken;
        }
    }

    /**
     * Ký tự ngăn cách giữa các thẻ học tập trong văn bản nguồn.
     */
    public enum CardSeparator {
        NEWLINE,
        BLANK_LINE
    }

    /**
     * Tập tùy chọn cấu hình cách tách thẻ và thông tin bộ thẻ đích khi phân tích văn bản dán nhanh.
     *
     * @param termDelimiter loại ký tự phân tách cột
     * @param customDelimiter chuỗi phân tách tùy chỉnh khi termDelimiter là CUSTOM
     * @param cardSeparator kiểu ngăn cách giữa các thẻ (xuống dòng hoặc dòng trống)
     * @param defaultCardType loại thẻ mặc định áp dụng cho các dòng phân tích được
     * @param defaultLevel trình độ mặc định tùy chọn áp dụng cho thẻ mới
     * @param candidateDeck thông tin bộ thẻ gợi ý khi nhập vào bộ thẻ mới (có thể null)
     */
    public record ParseOptions(
            TermDelimiter termDelimiter,
            String customDelimiter,
            CardSeparator cardSeparator,
            CardType defaultCardType,
            ProficiencyLevel defaultLevel,
            Deck candidateDeck
    ) {

        public ParseOptions {
            termDelimiter = termDelimiter == null ? TermDelimiter.TAB : termDelimiter;
            cardSeparator = cardSeparator == null ? CardSeparator.NEWLINE : cardSeparator;
            defaultCardType = defaultCardType == null ? CardType.VOCABULARY : defaultCardType;
        }

        /**
         * Trả về tùy chọn mặc định chuẩn Quizlet (phân tách bằng Tab, ngăn cách thẻ bằng xuống dòng).
         *
         * @return tùy chọn mặc định
         */
        public static ParseOptions defaults() {
            return new ParseOptions(
                    TermDelimiter.TAB,
                    null,
                    CardSeparator.NEWLINE,
                    CardType.VOCABULARY,
                    null,
                    null
            );
        }

        /**
         * Khởi tạo tùy chọn nhanh với kiểu phân tách cột chuẩn và kiểu ngăn cách thẻ.
         *
         * @param delimiter loại ký tự phân tách cột
         * @param separator loại ký tự ngăn cách giữa các thẻ
         * @return tùy chọn phân tích tương ứng
         */
        public static ParseOptions of(TermDelimiter delimiter, CardSeparator separator) {
            return new ParseOptions(delimiter, null, separator, CardType.VOCABULARY, null, null);
        }

        /**
         * Khởi tạo tùy chọn nhanh với chuỗi phân tách tùy chỉnh do người dùng nhập.
         *
         * @param customDelimiter chuỗi phân tách tùy chỉnh không rỗng
         * @param separator loại ký tự ngăn cách giữa các thẻ
         * @return tùy chọn phân tích tương ứng
         */
        public static ParseOptions custom(String customDelimiter, CardSeparator separator) {
            return new ParseOptions(
                    TermDelimiter.CUSTOM,
                    customDelimiter,
                    separator,
                    CardType.VOCABULARY,
                    null,
                    null
            );
        }

        /**
         * Giải mã chuỗi phân tách thực tế dùng để tách từng cột trong bản ghi.
         *
         * @return chuỗi phân tách hợp lệ không rỗng
         */
        public String resolveDelimiter() {
            if (termDelimiter != TermDelimiter.CUSTOM) {
                return termDelimiter.fixedToken();
            }
            if (customDelimiter == null || customDelimiter.isEmpty()) {
                throw new IllegalArgumentException("Custom delimiter must not be empty");
            }
            // Hỗ trợ người dùng gõ chuỗi thoát \t hoặc \n trong ô ký tự phân tách tùy chỉnh
            return unescapeDelimiterSequence(customDelimiter);
        }
    }

    /**
     * Phân tích tệp TSV hoặc TXT bằng tùy chọn mặc định (Tab và xuống dòng) và tạo báo cáo xem trước.
     *
     * @param filePath đường dẫn tệp văn bản UTF-8
     * @param existingTerms tập thuật ngữ đã có trong bộ thẻ đích để phát hiện trùng lặp
     * @return báo cáo xem trước dữ liệu nhập
     * @throws IOException nếu không thể đọc tệp nguồn
     */
    public ImportPreviewReport generatePreview(Path filePath, Set<String> existingTerms) throws IOException {
        return generatePreview(filePath, ParseOptions.defaults(), existingTerms);
    }

    /**
     * Phân tích tệp TSV hoặc TXT với tùy chọn phân tách cấu hình trước và tạo báo cáo xem trước.
     *
     * @param filePath đường dẫn tệp văn bản UTF-8
     * @param options tùy chọn phân tách cột và ngăn cách thẻ
     * @param existingTerms tập thuật ngữ đã có trong bộ thẻ đích
     * @return báo cáo xem trước dữ liệu nhập
     * @throws IOException nếu không thể đọc tệp nguồn
     */
    public ImportPreviewReport generatePreview(
            Path filePath,
            ParseOptions options,
            Set<String> existingTerms
    ) throws IOException {
        Objects.requireNonNull(filePath, "filePath must not be null");
        String content = Files.readString(filePath, StandardCharsets.UTF_8);
        return generatePreviewFromString(content, options, existingTerms);
    }

    /**
     * Phân tích chuỗi văn bản dán nhanh bằng tùy chọn mặc định (Tab và xuống dòng).
     *
     * @param rawText nội dung văn bản thô
     * @param existingTerms tập thuật ngữ đã có trong bộ thẻ đích
     * @return báo cáo xem trước dữ liệu nhập
     */
    public ImportPreviewReport generatePreviewFromString(String rawText, Set<String> existingTerms) {
        return generatePreviewFromString(rawText, ParseOptions.defaults(), existingTerms);
    }

    /**
     * Phân tích chuỗi văn bản dán nhanh với tùy chọn phân tách tùy chỉnh và tạo báo cáo xem trước.
     *
     * @param rawText nội dung văn bản thô
     * @param options tùy chọn phân tách cột và ngăn cách thẻ
     * @param existingTerms tập thuật ngữ đã có trong bộ thẻ đích
     * @return báo cáo xem trước dữ liệu nhập
     */
    public ImportPreviewReport generatePreviewFromString(
            String rawText,
            ParseOptions options,
            Set<String> existingTerms
    ) {
        Objects.requireNonNull(rawText, "rawText must not be null");
        ParseOptions effectiveOptions = options == null ? ParseOptions.defaults() : options;
        String delimiter = effectiveOptions.resolveDelimiter();

        String normalized = normalizeLineEndings(stripUtf8Bom(rawText));
        if (normalized.isBlank()) {
            return ImportPreviewReport.of(List.of(), effectiveOptions.candidateDeck(), null);
        }

        Set<String> normalizedExisting = normalizeExistingTerms(existingTerms);
        Set<String> seenInBatch = new HashSet<>();
        List<String> rawRecords = splitIntoRawRecords(normalized, effectiveOptions.cardSeparator());
        List<ImportPreviewItem> previewItems = new ArrayList<>(rawRecords.size());

        int index = 1;
        for (String record : rawRecords) {
            previewItems.add(parseRecord(
                    record,
                    index++,
                    delimiter,
                    effectiveOptions,
                    normalizedExisting,
                    seenInBatch
            ));
        }

        return ImportPreviewReport.of(previewItems, effectiveOptions.candidateDeck(), null);
    }

    /**
     * Phân tích luồng đọc ký tự Reader với tùy chọn phân tách tùy chỉnh và tạo báo cáo xem trước.
     *
     * @param reader luồng đọc ký tự nguồn
     * @param options tùy chọn phân tách cột và ngăn cách thẻ
     * @param existingTerms tập thuật ngữ đã có trong bộ thẻ đích
     * @return báo cáo xem trước dữ liệu nhập
     * @throws IOException nếu phát sinh lỗi vào ra khi đọc luồng ký tự
     */
    public ImportPreviewReport generatePreview(
            Reader reader,
            ParseOptions options,
            Set<String> existingTerms
    ) throws IOException {
        Objects.requireNonNull(reader, "reader must not be null");
        StringBuilder content = new StringBuilder();
        try (BufferedReader buffered = reader instanceof BufferedReader br ? br : new BufferedReader(reader)) {
            char[] buffer = new char[4096];
            int read;
            while ((read = buffered.read(buffer)) != -1) {
                content.append(buffer, 0, read);
            }
        }
        return generatePreviewFromString(content.toString(), options, existingTerms);
    }

    /**
     * Phân tích chuỗi văn bản thông qua StringReader để đồng nhất giao diện với các bộ nhập khác.
     *
     * @param rawText nội dung văn bản nguồn
     * @param options tùy chọn phân tách
     * @param existingTerms tập thuật ngữ đã có
     * @return báo cáo xem trước
     * @throws IOException nếu có lỗi đọc luồng ký tự
     */
    public ImportPreviewReport generatePreviewViaReader(
            String rawText,
            ParseOptions options,
            Set<String> existingTerms
    ) throws IOException {
        Objects.requireNonNull(rawText, "rawText must not be null");
        return generatePreview(new StringReader(rawText), options, existingTerms);
    }

    /**
     * Trả về đồng hồ đang được sử dụng bởi bộ phân tích.
     *
     * @return đồng hồ hiện tại
     */
    public Clock getClock() {
        return clock;
    }

    private ImportPreviewItem parseRecord(
            String rawRecord,
            int index,
            String delimiter,
            ParseOptions options,
            Set<String> existingTerms,
            Set<String> seenInBatch
    ) {
        // Giữ nguyên ký tự Tab hoặc khoảng trắng ở biên khi tách cột, chỉ cắt ký tự xuống dòng thừa ở đầu và cuối khối
        String cleanedRecord = stripEdgeNewlines(rawRecord);
        String[] parts = cleanedRecord.split(Pattern.quote(delimiter), -1);

        if (parts.length < 2) {
            return new ImportPreviewItem(
                    index,
                    null,
                    ImportItemStatus.INVALID,
                    "Missing delimiter between term and meaning"
            );
        }

        if (parts.length > 3) {
            return new ImportPreviewItem(
                    index,
                    null,
                    ImportItemStatus.INVALID,
                    "Expected 2 or 3 columns separated by delimiter, found " + parts.length
            );
        }

        String term;
        String reading;
        String meaning;
        if (parts.length == 2) {
            term = trimToNull(parts[0]);
            reading = null;
            meaning = trimToNull(parts[1]);
        } else {
            term = trimToNull(parts[0]);
            reading = trimToNull(parts[1]);
            meaning = trimToNull(parts[2]);
        }

        if (term == null) {
            return new ImportPreviewItem(index, null, ImportItemStatus.INVALID, "Missing required column 'term'");
        }
        if (meaning == null) {
            return new ImportPreviewItem(index, null, ImportItemStatus.INVALID, "Missing required column 'meaning'");
        }
        if (term.length() > CardValidator.MAX_TERM_LENGTH) {
            return new ImportPreviewItem(
                    index,
                    null,
                    ImportItemStatus.INVALID,
                    "Term exceeds maximum length (" + CardValidator.MAX_TERM_LENGTH + ")"
            );
        }
        if (reading != null && reading.length() > CardValidator.MAX_READING_LENGTH) {
            return new ImportPreviewItem(
                    index,
                    null,
                    ImportItemStatus.INVALID,
                    "Reading exceeds maximum length (" + CardValidator.MAX_READING_LENGTH + ")"
            );
        }
        if (meaning.length() > CardValidator.MAX_MEANING_LENGTH) {
            return new ImportPreviewItem(
                    index,
                    null,
                    ImportItemStatus.INVALID,
                    "Meaning exceeds maximum length (" + CardValidator.MAX_MEANING_LENGTH + ")"
            );
        }

        ImportCandidateCard candidateCard = new ImportCandidateCard(
                term,
                reading,
                meaning,
                options.defaultCardType(),
                options.defaultLevel(),
                null,
                null,
                null,
                List.of(),
                List.of(),
                false
        );

        String normalizedTerm = term.toLowerCase(Locale.ROOT);
        if (existingTerms.contains(normalizedTerm)) {
            return new ImportPreviewItem(
                    index,
                    candidateCard,
                    ImportItemStatus.DUPLICATE,
                    "Duplicate term already in deck: " + term
            );
        }
        if (seenInBatch.contains(normalizedTerm)) {
            return new ImportPreviewItem(
                    index,
                    candidateCard,
                    ImportItemStatus.DUPLICATE,
                    "Duplicate term within import batch: " + term
            );
        }

        seenInBatch.add(normalizedTerm);
        return new ImportPreviewItem(index, candidateCard, ImportItemStatus.VALID, null);
    }

    private static List<String> splitIntoRawRecords(String normalizedText, CardSeparator separator) {
        String[] segments = separator == CardSeparator.BLANK_LINE
                ? BLANK_LINE_SPLIT_PATTERN.split(normalizedText)
                : normalizedText.split("\n", -1);
        List<String> records = new ArrayList<>();
        for (String segment : segments) {
            if (segment != null && !segment.trim().isEmpty()) {
                records.add(segment);
            }
        }
        return records;
    }

    private static Set<String> normalizeExistingTerms(Set<String> existingTerms) {
        Set<String> normalized = new HashSet<>();
        if (existingTerms != null) {
            for (String term : existingTerms) {
                if (term != null && !term.isBlank()) {
                    normalized.add(term.trim().toLowerCase(Locale.ROOT));
                }
            }
        }
        return normalized;
    }

    private static String stripUtf8Bom(String text) {
        if (!text.isEmpty() && text.charAt(0) == '\uFEFF') {
            return text.substring(1);
        }
        return text;
    }

    private static String normalizeLineEndings(String text) {
        return text.replace("\r\n", "\n").replace('\r', '\n');
    }

    private static String stripEdgeNewlines(String text) {
        int start = 0;
        int end = text.length();
        while (start < end && text.charAt(start) == '\n') {
            start++;
        }
        while (end > start && text.charAt(end - 1) == '\n') {
            end--;
        }
        return text.substring(start, end);
    }

    private static String unescapeDelimiterSequence(String raw) {
        return raw.replace("\\t", "\t").replace("\\n", "\n");
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
