package com.senkoje.infrastructure.generator;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.senkoje.domain.conjugation.ConjugationForm;
import com.senkoje.domain.conjugation.ConjugationTarget;
import com.senkoje.domain.conjugation.Conjugator;
import com.senkoje.domain.conjugation.WordClass;
import com.senkoje.domain.generator.EnglishInflectionForm;
import com.senkoje.domain.generator.EnglishInflector;
import com.senkoje.domain.generator.LexiconEntry;
import com.senkoje.domain.generator.SentenceGenerator;
import com.senkoje.domain.generator.SentenceTemplate;
import com.senkoje.domain.generator.SentenceToken;
import com.senkoje.domain.generator.TemplatePart;
import com.senkoje.domain.model.DictionaryEntry;
import com.senkoje.domain.model.GrammarPoint;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.infrastructure.curriculum.OfflineCurriculumDatasetLoader;
import com.senkoje.infrastructure.dictionary.OfflineDictionaryDataset;
import com.senkoje.infrastructure.dictionary.OfflineDictionaryDatasetLoader;
import com.senkoje.infrastructure.nlp.KanaConverter;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Bộ nạp tài nguyên sinh câu ngoại tuyến bằng Jackson, liên kết chỉ đọc với từ điển lõi
 * và thư viện ngữ pháp sẵn có, đồng thời kiểm tra nghiêm ngặt mọi ràng buộc ngay khi nạp.
 */
public class OfflineSentenceGeneratorDatasetLoader {

    private static final Logger LOGGER = LoggerFactory.getLogger(OfflineSentenceGeneratorDatasetLoader.class);

    public static final String DEFAULT_JA_LEXICON_RESOURCE = "/generator/ja_lexicon.json";
    public static final String DEFAULT_JA_TEMPLATES_RESOURCE = "/generator/ja_templates.json";
    public static final String DEFAULT_JA_TEMPLATES_N4_RESOURCE = "/generator/ja_templates_n4.json";
    public static final String DEFAULT_JA_TEMPLATES_N3_RESOURCE = "/generator/ja_templates_n3.json";
    public static final String DEFAULT_JA_FIXED_N2_RESOURCE = "/generator/ja_fixed_n2.json";
    public static final String DEFAULT_JA_FIXED_N1_RESOURCE = "/generator/ja_fixed_n1.json";
    public static final List<String> DEFAULT_JA_TEMPLATE_RESOURCES = List.of(
            DEFAULT_JA_TEMPLATES_RESOURCE,
            DEFAULT_JA_TEMPLATES_N4_RESOURCE,
            DEFAULT_JA_TEMPLATES_N3_RESOURCE,
            DEFAULT_JA_FIXED_N2_RESOURCE,
            DEFAULT_JA_FIXED_N1_RESOURCE
    );
    public static final String DEFAULT_JA_BLOCKLIST_RESOURCE = "/generator/ja_blocklist.json";

    public static final String DEFAULT_EN_LEXICON_RESOURCE = "/generator/en_lexicon.json";
    public static final String DEFAULT_EN_TEMPLATES_RESOURCE = "/generator/en_templates.json";
    public static final String DEFAULT_EN_TEMPLATES_A2_RESOURCE = "/generator/en_templates_a2.json";
    public static final String DEFAULT_EN_TEMPLATES_B1_RESOURCE = "/generator/en_templates_b1.json";
    public static final String DEFAULT_EN_FIXED_B2_RESOURCE = "/generator/en_fixed_b2.json";
    public static final String DEFAULT_EN_FIXED_C1_RESOURCE = "/generator/en_fixed_c1.json";
    public static final String DEFAULT_EN_FIXED_C2_RESOURCE = "/generator/en_fixed_c2.json";
    public static final List<String> DEFAULT_EN_TEMPLATE_RESOURCES = List.of(
            DEFAULT_EN_TEMPLATES_RESOURCE,
            DEFAULT_EN_TEMPLATES_A2_RESOURCE,
            DEFAULT_EN_TEMPLATES_B1_RESOURCE,
            DEFAULT_EN_FIXED_B2_RESOURCE,
            DEFAULT_EN_FIXED_C1_RESOURCE,
            DEFAULT_EN_FIXED_C2_RESOURCE
    );
    public static final String DEFAULT_EN_BLOCKLIST_RESOURCE = "/generator/en_blocklist.json";

    private static final Set<String> INFLECTABLE_JA_POS = Set.of("verb", "i_adjective", "na_adjective");
    private static final Pattern PLACEHOLDER_PATTERN = Pattern.compile("\\{([A-Za-z0-9_]+)(?:\\|([^}]*))?\\}");
    private static final Pattern FORBIDDEN_EMOJI_PATTERN = Pattern.compile(
            "[\\x{1F000}-\\x{1FBFF}]|[\\u2600-\\u27BF]"
    );

    private final OfflineDictionaryDatasetLoader dictionaryDatasetLoader;
    private final OfflineCurriculumDatasetLoader curriculumDatasetLoader;
    private final Conjugator conjugator;
    private final EnglishInflector englishInflector;
    private final String jaLexiconResourcePath;
    private final List<String> jaTemplateResourcePaths;
    private final String jaBlocklistResourcePath;
    private final String enLexiconResourcePath;
    private final List<String> enTemplateResourcePaths;
    private final String enBlocklistResourcePath;
    private final ObjectMapper objectMapper;

    /**
     * Khởi tạo bộ nạp với đường dẫn tài nguyên sinh câu tiếng Nhật mặc định trong classpath.
     *
     * @param dictionaryDatasetLoader bộ nạp từ điển ngoại tuyến (chỉ đọc)
     * @param curriculumDatasetLoader bộ nạp thư viện ngữ pháp ngoại tuyến (chỉ đọc)
     * @param conjugator bộ máy chia thể động từ và tính từ thuần miền
     */
    public OfflineSentenceGeneratorDatasetLoader(
            OfflineDictionaryDatasetLoader dictionaryDatasetLoader,
            OfflineCurriculumDatasetLoader curriculumDatasetLoader,
            Conjugator conjugator
    ) {
        this(
                dictionaryDatasetLoader,
                curriculumDatasetLoader,
                conjugator,
                DEFAULT_JA_LEXICON_RESOURCE,
                DEFAULT_JA_TEMPLATE_RESOURCES,
                DEFAULT_JA_BLOCKLIST_RESOURCE
        );
    }

    /**
     * Khởi tạo bộ nạp với đường dẫn tài nguyên tùy chỉnh (một tệp mẫu câu) phục vụ kiểm thử tự động.
     *
     * @param dictionaryDatasetLoader bộ nạp từ điển ngoại tuyến (chỉ đọc)
     * @param curriculumDatasetLoader bộ nạp thư viện ngữ pháp ngoại tuyến (chỉ đọc)
     * @param conjugator bộ máy chia thể động từ và tính từ thuần miền
     * @param jaLexiconResourcePath đường dẫn tệp kho từ vựng tiếng Nhật
     * @param jaTemplatesResourcePath đường dẫn tệp mẫu câu tiếng Nhật
     * @param jaBlocklistResourcePath đường dẫn tệp danh sách chặn tiếng Nhật
     */
    public OfflineSentenceGeneratorDatasetLoader(
            OfflineDictionaryDatasetLoader dictionaryDatasetLoader,
            OfflineCurriculumDatasetLoader curriculumDatasetLoader,
            Conjugator conjugator,
            String jaLexiconResourcePath,
            String jaTemplatesResourcePath,
            String jaBlocklistResourcePath
    ) {
        this(
                dictionaryDatasetLoader,
                curriculumDatasetLoader,
                conjugator,
                jaLexiconResourcePath,
                List.of(Objects.requireNonNull(jaTemplatesResourcePath, "jaTemplatesResourcePath must not be null")),
                jaBlocklistResourcePath
        );
    }

    /**
     * Khởi tạo bộ nạp với danh sách nhiều tệp mẫu câu/câu cố định tiếng Nhật theo từng cấp độ,
     * sử dụng đường dẫn mặc định cho tài nguyên tiếng Anh.
     *
     * @param dictionaryDatasetLoader bộ nạp từ điển ngoại tuyến (chỉ đọc)
     * @param curriculumDatasetLoader bộ nạp thư viện ngữ pháp ngoại tuyến (chỉ đọc)
     * @param conjugator bộ máy chia thể động từ và tính từ thuần miền
     * @param jaLexiconResourcePath đường dẫn tệp kho từ vựng tiếng Nhật
     * @param jaTemplateResourcePaths danh sách đường dẫn các tệp mẫu câu tiếng Nhật
     * @param jaBlocklistResourcePath đường dẫn tệp danh sách chặn tiếng Nhật
     */
    public OfflineSentenceGeneratorDatasetLoader(
            OfflineDictionaryDatasetLoader dictionaryDatasetLoader,
            OfflineCurriculumDatasetLoader curriculumDatasetLoader,
            Conjugator conjugator,
            String jaLexiconResourcePath,
            List<String> jaTemplateResourcePaths,
            String jaBlocklistResourcePath
    ) {
        this(
                dictionaryDatasetLoader,
                curriculumDatasetLoader,
                conjugator,
                jaLexiconResourcePath,
                jaTemplateResourcePaths,
                jaBlocklistResourcePath,
                DEFAULT_EN_LEXICON_RESOURCE,
                DEFAULT_EN_TEMPLATE_RESOURCES,
                DEFAULT_EN_BLOCKLIST_RESOURCE
        );
    }

    /**
     * Khởi tạo bộ nạp đầy đủ cho cả tài nguyên sinh câu tiếng Nhật và tiếng Anh.
     *
     * @param dictionaryDatasetLoader bộ nạp từ điển ngoại tuyến (chỉ đọc)
     * @param curriculumDatasetLoader bộ nạp thư viện ngữ pháp ngoại tuyến (chỉ đọc)
     * @param conjugator bộ máy chia thể tiếng Nhật thuần miền
     * @param jaLexiconResourcePath đường dẫn tệp kho từ vựng tiếng Nhật
     * @param jaTemplateResourcePaths danh sách đường dẫn các tệp mẫu câu tiếng Nhật
     * @param jaBlocklistResourcePath đường dẫn tệp danh sách chặn tiếng Nhật
     * @param enLexiconResourcePath đường dẫn tệp kho từ vựng tiếng Anh
     * @param enTemplateResourcePaths danh sách đường dẫn các tệp mẫu câu tiếng Anh
     * @param enBlocklistResourcePath đường dẫn tệp danh sách chặn tiếng Anh
     */
    public OfflineSentenceGeneratorDatasetLoader(
            OfflineDictionaryDatasetLoader dictionaryDatasetLoader,
            OfflineCurriculumDatasetLoader curriculumDatasetLoader,
            Conjugator conjugator,
            String jaLexiconResourcePath,
            List<String> jaTemplateResourcePaths,
            String jaBlocklistResourcePath,
            String enLexiconResourcePath,
            List<String> enTemplateResourcePaths,
            String enBlocklistResourcePath
    ) {
        this.dictionaryDatasetLoader = Objects.requireNonNull(
                dictionaryDatasetLoader, "dictionaryDatasetLoader must not be null"
        );
        this.curriculumDatasetLoader = Objects.requireNonNull(
                curriculumDatasetLoader, "curriculumDatasetLoader must not be null"
        );
        this.conjugator = Objects.requireNonNull(conjugator, "conjugator must not be null");
        this.englishInflector = new EnglishInflector();
        this.jaLexiconResourcePath = Objects.requireNonNull(
                jaLexiconResourcePath, "jaLexiconResourcePath must not be null"
        );
        this.jaTemplateResourcePaths = validateResourcePathList(jaTemplateResourcePaths, "jaTemplateResourcePaths");
        this.jaBlocklistResourcePath = Objects.requireNonNull(
                jaBlocklistResourcePath, "jaBlocklistResourcePath must not be null"
        );
        this.enLexiconResourcePath = Objects.requireNonNull(
                enLexiconResourcePath, "enLexiconResourcePath must not be null"
        );
        this.enTemplateResourcePaths = validateResourcePathList(enTemplateResourcePaths, "enTemplateResourcePaths");
        this.enBlocklistResourcePath = Objects.requireNonNull(
                enBlocklistResourcePath, "enBlocklistResourcePath must not be null"
        );
        this.objectMapper = new ObjectMapper();
    }

    private static List<String> validateResourcePathList(List<String> paths, String fieldName) {
        Objects.requireNonNull(paths, fieldName + " must not be null");
        if (paths.isEmpty()) {
            throw new IllegalArgumentException(fieldName + " must not be empty");
        }
        List<String> validatedPaths = new ArrayList<>(paths.size());
        for (String path : paths) {
            if (path == null || path.isBlank()) {
                throw new IllegalArgumentException(fieldName + " must not contain null or blank paths");
            }
            validatedPaths.add(path.trim());
        }
        return List.copyOf(validatedPaths);
    }

    /**
     * Nạp và xác thực toàn bộ dữ liệu sinh câu tiếng Nhật từ các tài nguyên trong classpath.
     *
     * @return gói dữ liệu sinh câu đã xác thực đầy đủ
     */
    public SentenceGeneratorDataset loadJapaneseDataset() {
        String lexiconJson = readClasspathUtf8(jaLexiconResourcePath);
        List<String> templateJsons = new ArrayList<>(jaTemplateResourcePaths.size());
        for (String path : jaTemplateResourcePaths) {
            templateJsons.add(readClasspathUtf8(path));
        }
        String blocklistJson = readClasspathUtf8(jaBlocklistResourcePath);

        SentenceGeneratorDataset dataset = parseAndValidateJapaneseDataset(lexiconJson, templateJsons, blocklistJson);
        LOGGER.info(
                "Loaded sentence generator JA dataset (version {}): {} lexicon entries, {} templates, {} blocked sentences",
                dataset.version(),
                dataset.lexicon().size(),
                dataset.templates().size(),
                dataset.blocklist().size()
        );
        return dataset;
    }

    /**
     * Nạp dữ liệu tiếng Nhật đã xác thực và khởi tạo ngay bộ máy {@link SentenceGenerator}.
     *
     * @return bộ máy sinh câu tiếng Nhật bất biến sẵn sàng phục vụ
     */
    public SentenceGenerator buildJapaneseGenerator() {
        SentenceGeneratorDataset dataset = loadJapaneseDataset();
        return new SentenceGenerator(
                conjugator,
                englishInflector,
                dataset.templates(),
                dataset.lexicon(),
                dataset.blocklist()
        );
    }

    /**
     * Nạp và xác thực toàn bộ dữ liệu sinh câu tiếng Anh từ các tài nguyên trong classpath.
     *
     * @return gói dữ liệu sinh câu tiếng Anh đã xác thực đầy đủ
     */
    public SentenceGeneratorDataset loadEnglishDataset() {
        String lexiconJson = readClasspathUtf8(enLexiconResourcePath);
        List<String> templateJsons = new ArrayList<>(enTemplateResourcePaths.size());
        for (String path : enTemplateResourcePaths) {
            templateJsons.add(readClasspathUtf8(path));
        }
        String blocklistJson = readClasspathUtf8(enBlocklistResourcePath);

        SentenceGeneratorDataset dataset = parseAndValidateEnglishDataset(lexiconJson, templateJsons, blocklistJson);
        LOGGER.info(
                "Loaded sentence generator EN dataset (version {}): {} lexicon entries, {} templates, {} blocked sentences",
                dataset.version(),
                dataset.lexicon().size(),
                dataset.templates().size(),
                dataset.blocklist().size()
        );
        return dataset;
    }

    /**
     * Nạp dữ liệu tiếng Anh đã xác thực và khởi tạo ngay bộ máy {@link SentenceGenerator}.
     *
     * @return bộ máy sinh câu tiếng Anh bất biến sẵn sàng phục vụ
     */
    public SentenceGenerator buildEnglishGenerator() {
        SentenceGeneratorDataset dataset = loadEnglishDataset();
        return new SentenceGenerator(
                conjugator,
                englishInflector,
                dataset.templates(),
                dataset.lexicon(),
                dataset.blocklist()
        );
    }

    /**
     * Phân tích và kiểm tra nghiêm ngặt ba chuỗi JSON kho từ vựng, mẫu câu và danh sách chặn tiếng Anh.
     *
     * @param lexiconJson nội dung JSON của kho từ vựng tiếng Anh
     * @param templatesJson nội dung JSON của danh sách mẫu câu tiếng Anh
     * @param blocklistJson nội dung JSON của danh sách chặn tiếng Anh
     * @return gói dữ liệu sinh câu tiếng Anh đã xác thực
     */
    public SentenceGeneratorDataset parseAndValidateEnglishDataset(
            String lexiconJson,
            String templatesJson,
            String blocklistJson
    ) {
        Objects.requireNonNull(templatesJson, "templatesJson must not be null");
        return parseAndValidateEnglishDataset(lexiconJson, List.of(templatesJson), blocklistJson);
    }

    /**
     * Phân tích và kiểm tra nghiêm ngặt kho từ vựng, danh sách nhiều tệp mẫu câu và danh sách chặn tiếng Anh.
     *
     * @param lexiconJson nội dung JSON của kho từ vựng tiếng Anh
     * @param templateJsons danh sách nội dung JSON các tệp mẫu câu tiếng Anh
     * @param blocklistJson nội dung JSON của danh sách chặn tiếng Anh
     * @return gói dữ liệu sinh câu tiếng Anh đã xác thực
     */
    public SentenceGeneratorDataset parseAndValidateEnglishDataset(
            String lexiconJson,
            List<String> templateJsons,
            String blocklistJson
    ) {
        Objects.requireNonNull(lexiconJson, "lexiconJson must not be null");
        Objects.requireNonNull(templateJsons, "templateJsons must not be null");
        Objects.requireNonNull(blocklistJson, "blocklistJson must not be null");
        if (templateJsons.isEmpty()) {
            throw new IllegalStateException("At least one EN template JSON payload is required");
        }

        validateNoForbiddenTypography(lexiconJson, "en_lexicon");
        validateNoForbiddenTypography(blocklistJson, "en_blocklist");

        RawLexiconPayload lexiconPayload = readJson(lexiconJson, RawLexiconPayload.class, "en_lexicon");
        List<RawTemplatesPayload> templatePayloads = new ArrayList<>(templateJsons.size());
        for (int i = 0; i < templateJsons.size(); i++) {
            String json = Objects.requireNonNull(templateJsons.get(i), "templateJson must not be null");
            String sourceLabel = templateJsons.size() == 1 ? "en_templates" : "en_templates[" + i + "]";
            validateNoForbiddenTypography(json, sourceLabel);
            templatePayloads.add(readJson(json, RawTemplatesPayload.class, sourceLabel));
        }
        RawBlocklistPayload blocklistPayload = readJson(blocklistJson, RawBlocklistPayload.class, "en_blocklist");

        Map<String, DictionaryEntry> dictionaryByKey = indexEnglishDictionary();
        Set<String> knownGrammarPointIds = indexEnglishGrammarPointIds();

        List<LexiconEntry> lexiconEntries = validateAndMapEnglishLexicon(lexiconPayload, dictionaryByKey);
        List<SentenceTemplate> templates = validateAndMapEnglishTemplates(templatePayloads, knownGrammarPointIds);
        Set<String> blocklist = validateAndMapBlocklist(blocklistPayload, "EN");

        validateParsedTypography(lexiconEntries, templates, blocklist);

        return new SentenceGeneratorDataset(
                templatePayloads.getFirst().version(),
                lexiconEntries,
                templates,
                blocklist
        );
    }

    /**
     * Phân tích và kiểm tra nghiêm ngặt ba chuỗi JSON kho từ vựng, mẫu câu và danh sách chặn tiếng Nhật.
     * Phương thức hữu ích cho cả quy trình nạp chuẩn và kiểm thử báo lỗi sớm với dữ liệu bất hợp lệ.
     *
     * @param lexiconJson nội dung JSON của kho từ vựng tiếng Nhật
     * @param templatesJson nội dung JSON của danh sách mẫu câu tiếng Nhật
     * @param blocklistJson nội dung JSON của danh sách chặn tiếng Nhật
     * @return gói dữ liệu sinh câu đã xác thực
     */
    public SentenceGeneratorDataset parseAndValidateJapaneseDataset(
            String lexiconJson,
            String templatesJson,
            String blocklistJson
    ) {
        Objects.requireNonNull(templatesJson, "templatesJson must not be null");
        return parseAndValidateJapaneseDataset(lexiconJson, List.of(templatesJson), blocklistJson);
    }

    /**
     * Phân tích và kiểm tra nghiêm ngặt kho từ vựng, danh sách nhiều tệp mẫu câu và danh sách chặn tiếng Nhật.
     *
     * @param lexiconJson nội dung JSON của kho từ vựng tiếng Nhật
     * @param templateJsons danh sách nội dung JSON các tệp mẫu câu tiếng Nhật
     * @param blocklistJson nội dung JSON của danh sách chặn tiếng Nhật
     * @return gói dữ liệu sinh câu đã xác thực
     */
    public SentenceGeneratorDataset parseAndValidateJapaneseDataset(
            String lexiconJson,
            List<String> templateJsons,
            String blocklistJson
    ) {
        Objects.requireNonNull(lexiconJson, "lexiconJson must not be null");
        Objects.requireNonNull(templateJsons, "templateJsons must not be null");
        Objects.requireNonNull(blocklistJson, "blocklistJson must not be null");
        if (templateJsons.isEmpty()) {
            throw new IllegalStateException("At least one JA template JSON payload is required");
        }

        validateNoForbiddenTypography(lexiconJson, "ja_lexicon");
        validateNoForbiddenTypography(blocklistJson, "ja_blocklist");

        RawLexiconPayload lexiconPayload = readJson(lexiconJson, RawLexiconPayload.class, "ja_lexicon");
        List<RawTemplatesPayload> templatePayloads = new ArrayList<>(templateJsons.size());
        for (int i = 0; i < templateJsons.size(); i++) {
            String json = Objects.requireNonNull(templateJsons.get(i), "templateJson must not be null");
            String sourceLabel = templateJsons.size() == 1 ? "ja_templates" : "ja_templates[" + i + "]";
            validateNoForbiddenTypography(json, sourceLabel);
            templatePayloads.add(readJson(json, RawTemplatesPayload.class, sourceLabel));
        }
        RawBlocklistPayload blocklistPayload = readJson(blocklistJson, RawBlocklistPayload.class, "ja_blocklist");

        JapaneseDictionaryIndex dictionaryIndex = indexJapaneseDictionary();
        Set<String> knownGrammarPointIds = indexJapaneseGrammarPointIds();

        List<LexiconEntry> lexiconEntries = validateAndMapLexicon(lexiconPayload, dictionaryIndex.byKey());
        List<SentenceTemplate> templates = validateAndMapTemplates(
                templatePayloads,
                knownGrammarPointIds,
                dictionaryIndex.byTermAndReading()
        );
        Set<String> blocklist = validateAndMapBlocklist(blocklistPayload, "JA");

        // Quét lại toàn bộ văn bản sau giải mã JSON để chặn cả chuỗi thoát Unicode (\u2014, \uD83D\uDE00...)
        validateParsedTypography(lexiconEntries, templates, blocklist);

        return new SentenceGeneratorDataset(
                templatePayloads.getFirst().version(),
                lexiconEntries,
                templates,
                blocklist
        );
    }

    /**
     * Chuẩn hóa nhãn từ loại trong bộ nhớ (ví dụ i-adjective -> i_adjective, na-adjective -> na_adjective)
     * mà không chỉnh sửa tệp từ điển lõi.
     *
     * @param rawPos chuỗi từ loại gốc từ từ điển hoặc tệp cấu hình
     * @return chuỗi từ loại đã chuẩn hóa
     */
    public static String normalizePartOfSpeech(String rawPos) {
        if (rawPos == null || rawPos.isBlank()) {
            return "";
        }
        String normalized = rawPos.trim().toLowerCase(Locale.ROOT);
        if ("i-adjective".equals(normalized)) {
            return "i_adjective";
        }
        if ("na-adjective".equals(normalized)) {
            return "na_adjective";
        }
        return normalized;
    }

    private JapaneseDictionaryIndex indexJapaneseDictionary() {
        OfflineDictionaryDataset dataset = dictionaryDatasetLoader.loadJapaneseDataset();
        Map<String, DictionaryEntry> byKey = new LinkedHashMap<>(dataset.entries().size());
        Map<String, DictionaryEntry> byTermAndReading = new LinkedHashMap<>(dataset.entries().size());
        for (DictionaryEntry entry : dataset.entries()) {
            byKey.put(entry.entryKey(), entry);
            String hiraReading = firstNonBlank(entry.readingHiragana(), entry.reading());
            if (!hiraReading.isEmpty()) {
                byTermAndReading.putIfAbsent(
                        entry.term() + "|" + KanaConverter.katakanaToHiragana(hiraReading),
                        entry
                );
            }
            if (!entry.reading().isEmpty()) {
                byTermAndReading.putIfAbsent(
                        entry.term() + "|" + KanaConverter.katakanaToHiragana(entry.reading()),
                        entry
                );
            }
        }
        return new JapaneseDictionaryIndex(byKey, byTermAndReading);
    }

    private Set<String> indexJapaneseGrammarPointIds() {
        List<GrammarPoint> points = curriculumDatasetLoader.loadJapaneseGrammarPoints();
        Set<String> ids = new LinkedHashSet<>(points.size());
        for (GrammarPoint point : points) {
            ids.add(point.id());
        }
        return ids;
    }

    private Map<String, DictionaryEntry> indexEnglishDictionary() {
        OfflineDictionaryDataset dataset = dictionaryDatasetLoader.loadEnglishDataset();
        Map<String, DictionaryEntry> byKey = new LinkedHashMap<>(dataset.entries().size());
        for (DictionaryEntry entry : dataset.entries()) {
            byKey.put(entry.entryKey(), entry);
        }
        return byKey;
    }

    private Set<String> indexEnglishGrammarPointIds() {
        List<GrammarPoint> points = curriculumDatasetLoader.loadEnglishGrammarPoints();
        Set<String> ids = new LinkedHashSet<>(points.size());
        for (GrammarPoint point : points) {
            ids.add(point.id());
        }
        return ids;
    }

    private List<LexiconEntry> validateAndMapEnglishLexicon(
            RawLexiconPayload payload,
            Map<String, DictionaryEntry> dictionaryByKey
    ) {
        if (payload.entries() == null || payload.entries().isEmpty()) {
            throw new IllegalStateException("English sentence generator lexicon must contain at least one entry");
        }
        if (!"EN".equalsIgnoreCase(safeTrim(payload.language()))) {
            throw new IllegalStateException("Expected EN lexicon language but found: " + payload.language());
        }

        List<LexiconEntry> result = new ArrayList<>(payload.entries().size());
        Set<String> seenIds = new LinkedHashSet<>(payload.entries().size());

        for (RawLexiconEntry raw : payload.entries()) {
            if (raw == null) {
                throw new IllegalStateException("Null entry encountered in English sentence generator lexicon");
            }
            String id = requireNonBlank(raw.id(), "lexicon.id");
            if (!seenIds.add(id)) {
                throw new IllegalStateException("Duplicate lexicon entry id detected: " + id);
            }

            String entryKey = trimToNull(raw.entryKey());
            String surface;
            String reading;
            String levelCode;
            String pos;

            if (entryKey != null) {
                DictionaryEntry dictEntry = dictionaryByKey.get(entryKey);
                if (dictEntry == null) {
                    throw new IllegalStateException(
                            "Unknown English dictionary entry_key referenced by lexicon entry " + id + ": " + entryKey
                    );
                }
                surface = firstNonBlank(raw.surface(), dictEntry.term());
                reading = firstNonBlank(raw.reading(), surface);
                levelCode = firstNonBlank(raw.levelOverride(), firstNonBlank(raw.level(), dictEntry.level()));
                pos = normalizePartOfSpeech(firstNonBlank(raw.posOverride(), firstNonBlank(raw.pos(), dictEntry.partOfSpeech())));
            } else {
                // Mục từ tiếng Anh nội tuyến tự khai báo surface, level, pos; reading mặc định bằng surface
                surface = requireNonBlank(raw.surface(), "inline EN lexicon surface for " + id);
                reading = firstNonBlank(raw.reading(), surface);
                levelCode = requireNonBlank(firstNonBlank(raw.levelOverride(), raw.level()), "inline EN lexicon level for " + id);
                pos = normalizePartOfSpeech(requireNonBlank(firstNonBlank(raw.posOverride(), raw.pos()), "inline EN lexicon pos for " + id));
            }

            ProficiencyLevel level = ProficiencyLevel.of(levelCode);
            if (!level.isCefr()) {
                throw new IllegalStateException(
                        "English lexicon entry " + id + " must use a valid CEFR level, found: " + levelCode
                );
            }

            Set<String> tags = raw.tags() == null ? Set.of() : new LinkedHashSet<>(raw.tags());
            Map<String, Set<String>> frames = convertFrames(raw.frames());

            result.add(new LexiconEntry(
                    id,
                    entryKey,
                    surface,
                    reading,
                    level,
                    pos,
                    null,
                    tags,
                    frames,
                    raw.glossVi(),
                    raw.glossEn()
            ));
        }

        return List.copyOf(result);
    }

    private List<SentenceTemplate> validateAndMapEnglishTemplates(
            List<RawTemplatesPayload> payloads,
            Set<String> knownGrammarPointIds
    ) {
        List<SentenceTemplate> templates = new ArrayList<>();
        Set<String> seenTemplateIds = new LinkedHashSet<>();

        for (RawTemplatesPayload payload : payloads) {
            if (payload.templates() == null || payload.templates().isEmpty()) {
                throw new IllegalStateException("English sentence generator templates must contain at least one template");
            }
            if (!"EN".equalsIgnoreCase(safeTrim(payload.language()))) {
                throw new IllegalStateException("Expected EN templates language but found: " + payload.language());
            }

            for (RawTemplate raw : payload.templates()) {
                if (raw == null) {
                    throw new IllegalStateException("Null template encountered in English sentence generator templates");
                }
                String templateId = requireNonBlank(raw.id(), "template.id");
                if (!seenTemplateIds.add(templateId)) {
                    throw new IllegalStateException("Duplicate template id detected: " + templateId);
                }

                String grammarPointId = requireNonBlank(
                        raw.grammarPointId(), "template.grammar_point_id for " + templateId
                );
                if (!knownGrammarPointIds.contains(grammarPointId)) {
                    throw new IllegalStateException(
                            "Template " + templateId + " references unknown English grammar_point_id: " + grammarPointId
                    );
                }

                ProficiencyLevel minVocabLevel = ProficiencyLevel.of(
                        requireNonBlank(raw.minVocabLevel(), "template.min_vocab_level for " + templateId)
                );
                if (!minVocabLevel.isCefr()) {
                    throw new IllegalStateException(
                            "English template " + templateId + " must declare a CEFR min_vocab_level, found: "
                                    + minVocabLevel.code()
                    );
                }

                boolean hasParts = raw.parts() != null && !raw.parts().isEmpty();
                boolean hasSentence = raw.sentence() != null && !raw.sentence().isBlank();
                if (hasParts && hasSentence) {
                    throw new IllegalStateException(
                            "English template " + templateId + " must not declare both parts and sentence"
                    );
                }
                if (!hasParts && !hasSentence) {
                    throw new IllegalStateException(
                            "English template " + templateId + " must declare non-empty parts or sentence"
                    );
                }

                Set<String> declaredSlotNames = new LinkedHashSet<>();
                List<TemplatePart.SlotPart> allSlots = new ArrayList<>();
                List<TemplatePart> mappedParts;
                if (hasParts) {
                    mappedParts = mapTemplateParts(templateId, raw.parts(), declaredSlotNames, allSlots);
                } else {
                    String fixedSentence = raw.sentence().trim();
                    mappedParts = List.of(new TemplatePart.LiteralPart(fixedSentence, fixedSentence));
                }

                Set<String> requiredSlotNames = new LinkedHashSet<>();
                for (TemplatePart part : mappedParts) {
                    if (part instanceof TemplatePart.SlotPart slot) {
                        requiredSlotNames.add(slot.name());
                    }
                }

                for (TemplatePart.SlotPart slot : allSlots) {
                    if (slot.isFrameDependent() && !declaredSlotNames.contains(slot.fromFrameOf())) {
                        throw new IllegalStateException(
                                "Template " + templateId + " slot " + slot.name()
                                        + " references undeclared anchor slot: " + slot.fromFrameOf()
                        );
                    }
                    if (slot.agreeWithSlot() != null) {
                        if (!declaredSlotNames.contains(slot.agreeWithSlot())) {
                            throw new IllegalStateException(
                                    "Template " + templateId + " slot " + slot.name()
                                            + " references undeclared agree_with_slot: " + slot.agreeWithSlot()
                            );
                        }
                        if (requiredSlotNames.contains(slot.name()) && !requiredSlotNames.contains(slot.agreeWithSlot())) {
                            throw new IllegalStateException(
                                    "Template " + templateId + " required slot " + slot.name()
                                            + " cannot agree with optional slot: " + slot.agreeWithSlot()
                            );
                        }
                    }
                }

                validatePlaceholders(templateId, "translation_vi", raw.translationVi(), declaredSlotNames);
                validatePlaceholders(templateId, "translation_en", raw.translationEn(), declaredSlotNames);

                templates.add(new SentenceTemplate(
                        templateId,
                        grammarPointId,
                        minVocabLevel,
                        mappedParts,
                        raw.translationVi(),
                        raw.translationEn()
                ));
            }
        }

        if (templates.isEmpty()) {
            throw new IllegalStateException("English sentence generator templates must contain at least one template");
        }
        return List.copyOf(templates);
    }

    private List<LexiconEntry> validateAndMapLexicon(
            RawLexiconPayload payload,
            Map<String, DictionaryEntry> dictionaryByKey
    ) {
        if (payload.entries() == null || payload.entries().isEmpty()) {
            throw new IllegalStateException("Sentence generator lexicon must contain at least one entry");
        }
        if (!"JA".equalsIgnoreCase(safeTrim(payload.language()))) {
            throw new IllegalStateException("Expected JA lexicon language but found: " + payload.language());
        }

        List<LexiconEntry> result = new ArrayList<>(payload.entries().size());
        Set<String> seenIds = new LinkedHashSet<>(payload.entries().size());

        for (RawLexiconEntry raw : payload.entries()) {
            if (raw == null) {
                throw new IllegalStateException("Null entry encountered in sentence generator lexicon");
            }
            String id = requireNonBlank(raw.id(), "lexicon.id");
            if (!seenIds.add(id)) {
                throw new IllegalStateException("Duplicate lexicon entry id detected: " + id);
            }

            String entryKey = trimToNull(raw.entryKey());
            String surface;
            String reading;
            String levelCode;
            String pos;

            if (entryKey != null) {
                DictionaryEntry dictEntry = dictionaryByKey.get(entryKey);
                if (dictEntry == null) {
                    throw new IllegalStateException(
                            "Unknown dictionary entry_key referenced by lexicon entry " + id + ": " + entryKey
                    );
                }
                surface = firstNonBlank(raw.surface(), dictEntry.term());
                reading = firstNonBlank(raw.reading(), firstNonBlank(dictEntry.reading(), dictEntry.readingHiragana()));
                levelCode = firstNonBlank(raw.levelOverride(), firstNonBlank(raw.level(), dictEntry.level()));
                pos = normalizePartOfSpeech(firstNonBlank(raw.posOverride(), firstNonBlank(raw.pos(), dictEntry.partOfSpeech())));
            } else {
                // Mục từ nội tuyến bắt buộc tự khai báo đầy đủ mặt chữ, cách đọc, trình độ và từ loại
                surface = requireNonBlank(raw.surface(), "inline lexicon surface for " + id);
                reading = requireNonBlank(raw.reading(), "inline lexicon reading for " + id);
                levelCode = requireNonBlank(firstNonBlank(raw.levelOverride(), raw.level()), "inline lexicon level for " + id);
                pos = normalizePartOfSpeech(requireNonBlank(firstNonBlank(raw.posOverride(), raw.pos()), "inline lexicon pos for " + id));
            }

            ProficiencyLevel level = ProficiencyLevel.of(levelCode);
            if (!level.isJlpt()) {
                throw new IllegalStateException(
                        "Japanese lexicon entry " + id + " must use a valid JLPT level, found: " + levelCode
                );
            }

            WordClass wordClass = parseOptionalWordClass(raw.wordClass(), id);
            if (INFLECTABLE_JA_POS.contains(pos)) {
                if (wordClass == null) {
                    throw new IllegalStateException(
                            "Japanese inflectable lexicon entry " + id + " (pos=" + pos + ") must declare word_class"
                    );
                }
                // Xác minh mục từ chia thể an toàn bằng Conjugator ngay lúc nạp
                verifyConjugatable(id, surface, reading, wordClass);
            }

            Set<String> tags = raw.tags() == null ? Set.of() : new LinkedHashSet<>(raw.tags());
            Map<String, Set<String>> frames = convertFrames(raw.frames());

            result.add(new LexiconEntry(
                    id,
                    entryKey,
                    surface,
                    reading,
                    level,
                    pos,
                    wordClass,
                    tags,
                    frames,
                    raw.glossVi(),
                    raw.glossEn()
            ));
        }

        return List.copyOf(result);
    }

    private void verifyConjugatable(String id, String surface, String reading, WordClass wordClass) {
        try {
            conjugator.conjugate(new ConjugationTarget(surface, reading, wordClass), ConjugationForm.POLITE_PRESENT);
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException(
                    "Lexicon entry " + id + " (" + surface + "/" + reading + ", " + wordClass
                            + ") failed conjugation verification: " + exception.getMessage(),
                    exception
            );
        }
    }

    private List<SentenceTemplate> validateAndMapTemplates(
            List<RawTemplatesPayload> payloads,
            Set<String> knownGrammarPointIds,
            Map<String, DictionaryEntry> dictionaryByTermAndReading
    ) {
        List<SentenceTemplate> templates = new ArrayList<>();
        Set<String> seenTemplateIds = new LinkedHashSet<>();

        for (RawTemplatesPayload payload : payloads) {
            if (payload.templates() == null || payload.templates().isEmpty()) {
                throw new IllegalStateException("Sentence generator templates must contain at least one template");
            }
            if (!"JA".equalsIgnoreCase(safeTrim(payload.language()))) {
                throw new IllegalStateException("Expected JA templates language but found: " + payload.language());
            }

            for (RawTemplate raw : payload.templates()) {
                if (raw == null) {
                    throw new IllegalStateException("Null template encountered in sentence generator templates");
                }
                String templateId = requireNonBlank(raw.id(), "template.id");
                if (!seenTemplateIds.add(templateId)) {
                    throw new IllegalStateException("Duplicate template id detected: " + templateId);
                }

                String grammarPointId = requireNonBlank(
                        raw.grammarPointId(), "template.grammar_point_id for " + templateId
                );
                if (!knownGrammarPointIds.contains(grammarPointId)) {
                    throw new IllegalStateException(
                            "Template " + templateId + " references unknown grammar_point_id: " + grammarPointId
                    );
                }

                ProficiencyLevel minVocabLevel = ProficiencyLevel.of(
                        requireNonBlank(raw.minVocabLevel(), "template.min_vocab_level for " + templateId)
                );
                if (!minVocabLevel.isJlpt()) {
                    throw new IllegalStateException(
                            "Japanese template " + templateId + " must declare a JLPT min_vocab_level, found: "
                                    + minVocabLevel.code()
                    );
                }

                boolean hasParts = raw.parts() != null && !raw.parts().isEmpty();
                boolean hasFurigana = raw.furigana() != null && !raw.furigana().isBlank();
                if (hasParts && hasFurigana) {
                    throw new IllegalStateException(
                            "Template " + templateId + " must not declare both parts and furigana"
                    );
                }
                if (!hasParts && !hasFurigana) {
                    throw new IllegalStateException(
                            "Template " + templateId + " must declare non-empty parts or furigana"
                    );
                }

                Set<String> declaredSlotNames = new LinkedHashSet<>();
                List<TemplatePart.SlotPart> allSlots = new ArrayList<>();
                List<TemplatePart> mappedParts = hasParts
                        ? mapTemplateParts(templateId, raw.parts(), declaredSlotNames, allSlots)
                        : parseCuratedJapaneseFurigana(templateId, raw.furigana().trim(), dictionaryByTermAndReading);

                // Xác minh không có bất kỳ LiteralPart nào chứa chữ Hán trong trường reading
                validateLiteralReadings(templateId, mappedParts);

                // Kiểm tra mọi ô phụ thuộc khung đều tham chiếu đến một ô neo tồn tại trong mẫu câu
                for (TemplatePart.SlotPart slot : allSlots) {
                    if (slot.isFrameDependent() && !declaredSlotNames.contains(slot.fromFrameOf())) {
                        throw new IllegalStateException(
                                "Template " + templateId + " slot " + slot.name()
                                        + " references undeclared anchor slot: " + slot.fromFrameOf()
                        );
                    }
                }

                validatePlaceholders(templateId, "translation_vi", raw.translationVi(), declaredSlotNames);
                validatePlaceholders(templateId, "translation_en", raw.translationEn(), declaredSlotNames);

                templates.add(new SentenceTemplate(
                        templateId,
                        grammarPointId,
                        minVocabLevel,
                        mappedParts,
                        raw.translationVi(),
                        raw.translationEn()
                ));
            }
        }

        if (templates.isEmpty()) {
            throw new IllegalStateException("Sentence generator templates must contain at least one template");
        }
        return List.copyOf(templates);
    }

    /**
     * Phân tích cú pháp Furigana đóng ngoặc vuông dạng {@code 漢字[かんじ]} cho câu mẫu cố định tuyển chọn.
     * Mỗi cặp ngoặc vuông {@code [cách_đọc]} gắn liền vào chuỗi chữ Hán/dấu lặp đứng ngay trước nó,
     * đồng thời tra cứu chỉ đọc trong từ điển lõi để nâng cấp thành {@link TemplatePart.FixedTokenPart}
     * có thể nhấp tra cứu khi khớp chính xác mặt chữ và cách đọc.
     *
     * @param templateId mã mẫu câu phục vụ thông báo lỗi rõ ràng
     * @param furigana chuỗi câu tiếng Nhật có chú thích Furigana dạng {@code 漢字[reading]}
     * @param dictionaryByTermAndReading bảng chỉ mục chỉ đọc theo khóa {@code term|readingHiragana}
     * @return danh sách bất biến các thành phần mẫu câu ({@link TemplatePart.FixedTokenPart} và {@link TemplatePart.LiteralPart})
     */
    List<TemplatePart> parseCuratedJapaneseFurigana(
            String templateId,
            String furigana,
            Map<String, DictionaryEntry> dictionaryByTermAndReading
    ) {
        if (furigana == null || furigana.isBlank()) {
            throw new IllegalStateException("Curated furigana must not be blank in template " + templateId);
        }

        List<TemplatePart> parts = new ArrayList<>();
        StringBuilder plainBuffer = new StringBuilder();
        int i = 0;
        int len = furigana.length();

        while (i < len) {
            char ch = furigana.charAt(i);
            if (ch == '[' || ch == ']') {
                throw new IllegalStateException(
                        "Unexpected bracket '" + ch + "' without preceding Kanji run in template "
                                + templateId + ": " + furigana
                );
            }

            if (isKanjiOrIterationMark(ch)) {
                if (!plainBuffer.isEmpty()) {
                    String plainRun = plainBuffer.toString();
                    parts.add(new TemplatePart.LiteralPart(plainRun, plainRun));
                    plainBuffer.setLength(0);
                }

                int kanjiStart = i;
                while (i < len && isKanjiOrIterationMark(furigana.charAt(i))) {
                    i++;
                }
                String kanjiRun = furigana.substring(kanjiStart, i);

                if (i >= len || furigana.charAt(i) != '[') {
                    throw new IllegalStateException(
                            "Unannotated Kanji run '" + kanjiRun + "' missing [reading] in template "
                                    + templateId + ": " + furigana
                    );
                }

                int closeIndex = furigana.indexOf(']', i + 1);
                if (closeIndex < 0) {
                    throw new IllegalStateException(
                            "Unmatched '[' for Kanji run '" + kanjiRun + "' in template "
                                    + templateId + ": " + furigana
                    );
                }

                String reading = furigana.substring(i + 1, closeIndex);
                if (reading.isEmpty()) {
                    throw new IllegalStateException(
                            "Empty furigana reading [] for Kanji run '" + kanjiRun + "' in template "
                                    + templateId + ": " + furigana
                    );
                }
                for (int r = 0; r < reading.length(); r++) {
                    char rch = reading.charAt(r);
                    if (!KanaConverter.isKana(rch)) {
                        throw new IllegalStateException(
                                "Non-Kana character '" + rch + "' inside furigana [" + reading
                                        + "] in template " + templateId + ": " + furigana
                        );
                    }
                }

                String readingHira = KanaConverter.katakanaToHiragana(reading);
                DictionaryEntry dict = dictionaryByTermAndReading.get(kanjiRun + "|" + readingHira);
                if (dict != null) {
                    ProficiencyLevel tokenLevel = (dict.level() != null && !dict.level().isBlank())
                            ? ProficiencyLevel.of(dict.level())
                            : null;
                    parts.add(new TemplatePart.FixedTokenPart(new SentenceToken(
                            kanjiRun,
                            reading,
                            dict.entryKey(),
                            dict.term(),
                            readingHira,
                            normalizePartOfSpeech(dict.partOfSpeech()),
                            tokenLevel,
                            firstMeaning(dict.meaningsVi()),
                            firstMeaning(dict.meaningsEn()),
                            false
                    )));
                } else {
                    parts.add(new TemplatePart.LiteralPart(kanjiRun, reading));
                }

                i = closeIndex + 1;
            } else {
                plainBuffer.append(ch);
                i++;
            }
        }

        if (!plainBuffer.isEmpty()) {
            String plainRun = plainBuffer.toString();
            parts.add(new TemplatePart.LiteralPart(plainRun, plainRun));
        }

        if (parts.isEmpty()) {
            throw new IllegalStateException("Curated furigana produced no parts in template " + templateId);
        }
        return List.copyOf(parts);
    }

    private static boolean isKanjiOrIterationMark(char ch) {
        return (ch >= 0x4E00 && ch <= 0x9FFF)
                || (ch >= 0x3400 && ch <= 0x4DBF)
                || ch == '\u3005'
                || ch == '\u3006'
                || ch == '\u30F6';
    }

    private static void validateLiteralReadings(String templateId, List<TemplatePart> parts) {
        for (TemplatePart part : parts) {
            if (part instanceof TemplatePart.LiteralPart literal) {
                if (KanaConverter.containsKanji(literal.reading())) {
                    throw new IllegalStateException(
                            "Literal part reading must not contain Kanji in template " + templateId
                                    + " (text='" + literal.text() + "', reading='" + literal.reading() + "')"
                    );
                }
            } else if (part instanceof TemplatePart.OptionalGroupPart group) {
                validateLiteralReadings(templateId, group.parts());
            }
        }
    }

    private List<TemplatePart> mapTemplateParts(
            String templateId,
            List<RawTemplatePart> rawParts,
            Set<String> declaredSlotNames,
            List<TemplatePart.SlotPart> allSlots
    ) {
        List<TemplatePart> mapped = new ArrayList<>(rawParts.size());
        for (RawTemplatePart raw : rawParts) {
            if (raw == null) {
                throw new IllegalStateException("Null template part in template " + templateId);
            }
            String type = requireNonBlank(raw.type(), "part.type in template " + templateId).toLowerCase(Locale.ROOT);
            switch (type) {
                case "literal" -> {
                    String text = raw.text();
                    if (text == null || text.isEmpty()) {
                        throw new IllegalStateException("Literal part text must not be empty in template " + templateId);
                    }
                    String reading = (raw.reading() == null || raw.reading().isEmpty()) ? text : raw.reading();
                    mapped.add(new TemplatePart.LiteralPart(text, reading));
                }
                case "slot" -> {
                    String slotName = requireNonBlank(raw.name(), "slot.name in template " + templateId);
                    if (!declaredSlotNames.add(slotName)) {
                        throw new IllegalStateException(
                                "Duplicate slot name " + slotName + " in template " + templateId
                        );
                    }
                    String pos = normalizePartOfSpeech(requireNonBlank(raw.pos(), "slot.pos in template " + templateId));
                    Set<String> requiredTags = raw.requiredTags() == null ? Set.of() : new LinkedHashSet<>(raw.requiredTags());
                    ConjugationForm form = parseOptionalConjugationForm(raw.conjugationForm(), templateId, slotName);
                    List<ConjugationForm> chain = parseOptionalConjugationChain(
                            raw.conjugationChain(), templateId, slotName
                    );
                    EnglishInflectionForm englishForm = parseOptionalEnglishForm(raw.englishForm(), templateId, slotName);
                    String agreeWithSlot = trimToNull(raw.agreeWithSlot());
                    if (form != null && !chain.isEmpty() && !chain.getFirst().equals(form)) {
                        throw new IllegalStateException(
                                "Conflicting conjugation_form (" + form + ") and conjugation_chain (" + chain
                                        + ") for slot " + slotName + " in template " + templateId
                        );
                    }
                    TemplatePart.SlotPart slot;
                    try {
                        slot = new TemplatePart.SlotPart(
                                slotName,
                                pos,
                                requiredTags,
                                raw.fromFrameOf(),
                                raw.frameRole(),
                                raw.requiresFrameRole(),
                                form,
                                chain,
                                englishForm,
                                agreeWithSlot
                        );
                    } catch (IllegalArgumentException exception) {
                        throw new IllegalStateException(
                                "Invalid slot " + slotName + " in template " + templateId + ": " + exception.getMessage(),
                                exception
                        );
                    }
                    allSlots.add(slot);
                    mapped.add(slot);
                }
                case "optional_group" -> {
                    String groupId = requireNonBlank(raw.groupId(), "optional_group.group_id in template " + templateId);
                    double probability = raw.probability() == null ? 0.5 : raw.probability();
                    if (raw.parts() == null || raw.parts().isEmpty()) {
                        throw new IllegalStateException(
                                "Optional group " + groupId + " must declare non-empty parts in template " + templateId
                        );
                    }
                    List<TemplatePart> childParts = mapTemplateParts(templateId, raw.parts(), declaredSlotNames, allSlots);
                    mapped.add(new TemplatePart.OptionalGroupPart(groupId, probability, childParts));
                }
                default -> throw new IllegalStateException(
                        "Unsupported template part type '" + type + "' in template " + templateId
                );
            }
        }
        return List.copyOf(mapped);
    }

    private static void validatePlaceholders(
            String templateId,
            String fieldName,
            String translationTemplate,
            Set<String> declaredSlotNames
    ) {
        if (translationTemplate == null || translationTemplate.isBlank()) {
            return;
        }
        Matcher matcher = PLACEHOLDER_PATTERN.matcher(translationTemplate);
        StringBuilder remainder = new StringBuilder();
        while (matcher.find()) {
            String slotName = matcher.group(1);
            if (!declaredSlotNames.contains(slotName)) {
                throw new IllegalStateException(
                        "Template " + templateId + " " + fieldName
                                + " references undeclared slot placeholder: {" + slotName + "}"
                );
            }
            matcher.appendReplacement(remainder, "");
        }
        matcher.appendTail(remainder);

        // Chặn mọi dấu ngoặc nhọn dư thừa hoặc sai cú pháp không khớp {SLOT} / {SLOT|default}
        if (remainder.indexOf("{") >= 0 || remainder.indexOf("}") >= 0) {
            throw new IllegalStateException(
                    "Template " + templateId + " " + fieldName + " contains malformed placeholder syntax: " + translationTemplate
            );
        }
    }

    private Set<String> validateAndMapBlocklist(RawBlocklistPayload payload, String expectedLanguage) {
        if (!expectedLanguage.equalsIgnoreCase(safeTrim(payload.language()))) {
            throw new IllegalStateException(
                    "Expected " + expectedLanguage + " blocklist language but found: " + payload.language()
            );
        }
        if (payload.blockedSentences() == null || payload.blockedSentences().isEmpty()) {
            return Set.of();
        }
        Set<String> blocked = new LinkedHashSet<>(payload.blockedSentences().size());
        for (String sentence : payload.blockedSentences()) {
            if (sentence != null && !sentence.isBlank()) {
                blocked.add(sentence.trim());
            }
        }
        return Set.copyOf(blocked);
    }

    private static void validateParsedTypography(
            List<LexiconEntry> lexiconEntries,
            List<SentenceTemplate> templates,
            Set<String> blocklist
    ) {
        for (LexiconEntry entry : lexiconEntries) {
            validateOptionalTypography(entry.surface(), "lexicon:" + entry.id());
            validateOptionalTypography(entry.reading(), "lexicon:" + entry.id());
            validateOptionalTypography(entry.glossVi(), "lexicon:" + entry.id());
            validateOptionalTypography(entry.glossEn(), "lexicon:" + entry.id());
        }
        for (SentenceTemplate template : templates) {
            validateTemplatePartsTypography(template.id(), template.parts());
            validateOptionalTypography(template.translationVi(), "template:" + template.id());
            validateOptionalTypography(template.translationEn(), "template:" + template.id());
        }
        for (String blocked : blocklist) {
            validateOptionalTypography(blocked, "ja_blocklist");
        }
    }

    private static void validateTemplatePartsTypography(String templateId, List<TemplatePart> parts) {
        for (TemplatePart part : parts) {
            if (part instanceof TemplatePart.LiteralPart literal) {
                validateOptionalTypography(literal.text(), "template:" + templateId);
                validateOptionalTypography(literal.reading(), "template:" + templateId);
            } else if (part instanceof TemplatePart.FixedTokenPart fixed) {
                SentenceToken token = fixed.token();
                validateOptionalTypography(token.surface(), "template:" + templateId);
                validateOptionalTypography(token.reading(), "template:" + templateId);
                validateOptionalTypography(token.glossVi(), "template:" + templateId);
                validateOptionalTypography(token.glossEn(), "template:" + templateId);
            } else if (part instanceof TemplatePart.OptionalGroupPart group) {
                validateTemplatePartsTypography(templateId, group.parts());
            }
        }
    }

    private static void validateOptionalTypography(String content, String sourceLabel) {
        if (content != null && !content.isEmpty()) {
            validateNoForbiddenTypography(content, sourceLabel);
        }
    }

    private static void validateNoForbiddenTypography(String content, String sourceLabel) {
        if (content.indexOf('\u2014') >= 0) {
            throw new IllegalStateException("Forbidden em-dash (U+2014) detected in " + sourceLabel);
        }
        if (content.indexOf('\u2013') >= 0) {
            throw new IllegalStateException("Forbidden en-dash (U+2013) detected in " + sourceLabel);
        }
        if (FORBIDDEN_EMOJI_PATTERN.matcher(content).find()) {
            throw new IllegalStateException("Forbidden emoji or decorative symbol detected in " + sourceLabel);
        }
    }

    private <T> T readJson(String json, Class<T> targetType, String sourceLabel) {
        try {
            T parsed = objectMapper.readValue(json, targetType);
            if (parsed == null) {
                throw new IllegalStateException("Empty JSON payload in " + sourceLabel);
            }
            return parsed;
        } catch (IOException exception) {
            throw new IllegalStateException("Failed to parse JSON payload in " + sourceLabel, exception);
        }
    }

    private String readClasspathUtf8(String resourcePath) {
        try (InputStream stream = getClass().getResourceAsStream(resourcePath)) {
            if (stream == null) {
                throw new IllegalStateException("Bundled sentence generator resource not found: " + resourcePath);
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new IllegalStateException("Failed to read bundled sentence generator resource: " + resourcePath, exception);
        }
    }

    private static WordClass parseOptionalWordClass(String rawWordClass, String entryId) {
        String trimmed = trimToNull(rawWordClass);
        if (trimmed == null) {
            return null;
        }
        try {
            return WordClass.valueOf(trimmed.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException(
                    "Invalid word_class '" + trimmed + "' for lexicon entry " + entryId, exception
            );
        }
    }

    private static ConjugationForm parseOptionalConjugationForm(
            String rawForm,
            String templateId,
            String slotName
    ) {
        String trimmed = trimToNull(rawForm);
        if (trimmed == null) {
            return null;
        }
        try {
            return ConjugationForm.valueOf(trimmed.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException(
                    "Invalid conjugation_form '" + trimmed + "' for slot " + slotName + " in template " + templateId,
                    exception
            );
        }
    }

    private static EnglishInflectionForm parseOptionalEnglishForm(
            String rawForm,
            String templateId,
            String slotName
    ) {
        String trimmed = trimToNull(rawForm);
        if (trimmed == null) {
            return null;
        }
        try {
            return EnglishInflectionForm.valueOf(trimmed.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException(
                    "Invalid english_form '" + trimmed + "' for slot " + slotName + " in template " + templateId,
                    exception
            );
        }
    }

    private static List<ConjugationForm> parseOptionalConjugationChain(
            List<String> rawChain,
            String templateId,
            String slotName
    ) {
        if (rawChain == null || rawChain.isEmpty()) {
            return List.of();
        }
        List<ConjugationForm> forms = new ArrayList<>(rawChain.size());
        for (String rawForm : rawChain) {
            ConjugationForm parsed = parseOptionalConjugationForm(rawForm, templateId, slotName);
            if (parsed == null) {
                throw new IllegalStateException(
                        "Blank element in conjugation_chain for slot " + slotName + " in template " + templateId
                );
            }
            forms.add(parsed);
        }
        return List.copyOf(forms);
    }

    private static String firstMeaning(List<String> meanings) {
        if (meanings == null || meanings.isEmpty()) {
            return null;
        }
        return meanings.getFirst();
    }

    private static Map<String, Set<String>> convertFrames(Map<String, List<String>> rawFrames) {
        if (rawFrames == null || rawFrames.isEmpty()) {
            return Map.of();
        }
        Map<String, Set<String>> converted = new LinkedHashMap<>(rawFrames.size());
        for (Map.Entry<String, List<String>> entry : rawFrames.entrySet()) {
            List<String> values = entry.getValue();
            converted.put(entry.getKey(), values == null ? Set.of() : new LinkedHashSet<>(values));
        }
        return converted;
    }

    private static String requireNonBlank(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Missing required non-blank field: " + fieldName);
        }
        return value.trim();
    }

    private static String firstNonBlank(String preferred, String fallback) {
        if (preferred != null && !preferred.isBlank()) {
            return preferred.trim();
        }
        return fallback == null ? "" : fallback.trim();
    }

    private static String safeTrim(String value) {
        return value == null ? "" : value.trim();
    }

    private static String trimToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record RawLexiconPayload(
            String version,
            String language,
            List<RawLexiconEntry> entries
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record RawLexiconEntry(
            String id,
            @JsonProperty("entry_key") String entryKey,
            String surface,
            String reading,
            String level,
            @JsonProperty("level_override") String levelOverride,
            String pos,
            @JsonProperty("pos_override") String posOverride,
            @JsonProperty("word_class") String wordClass,
            List<String> tags,
            Map<String, List<String>> frames,
            @JsonProperty("gloss_vi") String glossVi,
            @JsonProperty("gloss_en") String glossEn
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record RawTemplatesPayload(
            String version,
            String language,
            List<RawTemplate> templates
    ) {
    }

    private record JapaneseDictionaryIndex(
            Map<String, DictionaryEntry> byKey,
            Map<String, DictionaryEntry> byTermAndReading
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record RawTemplate(
            String id,
            @JsonProperty("grammar_point_id") String grammarPointId,
            @JsonProperty("min_vocab_level") String minVocabLevel,
            List<RawTemplatePart> parts,
            String furigana,
            String sentence,
            @JsonProperty("translation_vi") String translationVi,
            @JsonProperty("translation_en") String translationEn
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record RawTemplatePart(
            String type,
            String text,
            String reading,
            String name,
            String pos,
            @JsonProperty("required_tags") List<String> requiredTags,
            @JsonProperty("from_frame_of") String fromFrameOf,
            @JsonProperty("frame_role") String frameRole,
            @JsonProperty("requires_frame_role") String requiresFrameRole,
            @JsonProperty("conjugation_form") String conjugationForm,
            @JsonProperty("conjugation_chain") List<String> conjugationChain,
            @JsonProperty("english_form") String englishForm,
            @JsonProperty("agree_with_slot") String agreeWithSlot,
            @JsonProperty("group_id") String groupId,
            Double probability,
            List<RawTemplatePart> parts
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record RawBlocklistPayload(
            String version,
            String language,
            @JsonProperty("blocked_sentences") List<String> blockedSentences
    ) {
    }
}
