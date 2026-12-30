package com.senkoje.infrastructure.curriculum;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.senkoje.domain.model.CurriculumPack;
import com.senkoje.domain.model.CurriculumPackCategory;
import com.senkoje.domain.model.GrammarExample;
import com.senkoje.domain.model.GrammarPoint;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.TargetLanguage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Bộ nạp tài nguyên học liệu ngoại tuyến tích hợp sẵn trong SenkoJE từ classpath,
 * bao gồm thư viện lý thuyết ngữ pháp tách theo từng trình độ (N5-N1, A1-C2)
 * và danh mục các gói từ vựng chuẩn.
 */
public class OfflineCurriculumDatasetLoader {

    private static final Logger LOGGER = LoggerFactory.getLogger(OfflineCurriculumDatasetLoader.class);

    public static final Map<ProficiencyLevel, String> DEFAULT_JA_GRAMMAR_RESOURCES = buildDefaultJaGrammarResources();
    public static final Map<ProficiencyLevel, String> DEFAULT_EN_GRAMMAR_RESOURCES = buildDefaultEnGrammarResources();
    public static final String DEFAULT_PACK_CATALOG_RESOURCE = "/curriculum/packs/catalog.json";

    private final Map<ProficiencyLevel, String> jaGrammarResources;
    private final Map<ProficiencyLevel, String> enGrammarResources;
    private final String packCatalogResourcePath;
    private final ObjectMapper objectMapper;

    /**
     * Khởi tạo bộ nạp học liệu với danh sách đường dẫn tài nguyên JSON mặc định theo từng trình độ trong classpath.
     */
    public OfflineCurriculumDatasetLoader() {
        this(DEFAULT_JA_GRAMMAR_RESOURCES, DEFAULT_EN_GRAMMAR_RESOURCES, DEFAULT_PACK_CATALOG_RESOURCE);
    }

    /**
     * Khởi tạo bộ nạp học liệu với danh sách tệp tài nguyên tùy chỉnh theo trình độ phục vụ kiểm thử tự động.
     *
     * @param jaGrammarResources ánh xạ có thứ tự từ trình độ JLPT sang đường dẫn tệp ngữ pháp tiếng Nhật
     * @param enGrammarResources ánh xạ có thứ tự từ trình độ CEFR sang đường dẫn tệp ngữ pháp tiếng Anh
     * @param packCatalogResourcePath đường dẫn tệp danh mục gói bộ thẻ
     */
    public OfflineCurriculumDatasetLoader(
            Map<ProficiencyLevel, String> jaGrammarResources,
            Map<ProficiencyLevel, String> enGrammarResources,
            String packCatalogResourcePath
    ) {
        this.jaGrammarResources = copyGrammarResources(jaGrammarResources, "jaGrammarResources");
        this.enGrammarResources = copyGrammarResources(enGrammarResources, "enGrammarResources");
        this.packCatalogResourcePath = Objects.requireNonNull(packCatalogResourcePath, "packCatalogResourcePath must not be null");
        this.objectMapper = new ObjectMapper();
    }

    /**
     * Nạp danh sách điểm ngữ pháp tiếng Nhật (JLPT N5-N1) từ các tệp tài nguyên tách theo trình độ.
     *
     * @return danh sách bất biến các điểm ngữ pháp tiếng Nhật theo đúng thứ tự chuẩn
     */
    public List<GrammarPoint> loadJapaneseGrammarPoints() {
        return loadGrammarFiles(jaGrammarResources, TargetLanguage.JA);
    }

    /**
     * Nạp danh sách điểm ngữ pháp tiếng Anh (CEFR A1-C2) từ các tệp tài nguyên tách theo trình độ.
     *
     * @return danh sách bất biến các điểm ngữ pháp tiếng Anh theo đúng thứ tự chuẩn
     */
    public List<GrammarPoint> loadEnglishGrammarPoints() {
        return loadGrammarFiles(enGrammarResources, TargetLanguage.EN);
    }

    /**
     * Nạp toàn bộ điểm ngữ pháp tiếng Nhật và tiếng Anh, đồng thời đảm bảo không trùng mã định danh.
     *
     * @return danh sách bất biến toàn bộ điểm ngữ pháp
     */
    public List<GrammarPoint> loadAllGrammarPoints() {
        List<GrammarPoint> jaPoints = loadJapaneseGrammarPoints();
        List<GrammarPoint> enPoints = loadEnglishGrammarPoints();

        List<GrammarPoint> combined = new ArrayList<>(jaPoints.size() + enPoints.size());
        Set<String> seenIds = new LinkedHashSet<>();
        for (GrammarPoint point : jaPoints) {
            if (!seenIds.add(point.id())) {
                throw new IllegalStateException("Duplicate grammar point ID detected: " + point.id());
            }
            combined.add(point);
        }
        for (GrammarPoint point : enPoints) {
            if (!seenIds.add(point.id())) {
                throw new IllegalStateException("Duplicate grammar point ID detected: " + point.id());
            }
            combined.add(point);
        }
        return List.copyOf(combined);
    }

    /**
     * Nạp danh mục toàn bộ gói bộ thẻ học liệu có sẵn từ tệp catalog.json.
     *
     * @return danh sách bất biến các gói học liệu có sẵn
     */
    public List<CurriculumPack> loadCurriculumPacks() {
        try (InputStream stream = getClass().getResourceAsStream(packCatalogResourcePath)) {
            if (stream == null) {
                throw new IllegalStateException("Bundled curriculum pack catalog not found: " + packCatalogResourcePath);
            }
            RawPackCatalogPayload payload = objectMapper.readValue(stream, RawPackCatalogPayload.class);
            if (payload == null || payload.packs() == null) {
                throw new IllegalStateException("Bundled curriculum pack catalog is empty: " + packCatalogResourcePath);
            }

            List<CurriculumPack> packs = new ArrayList<>(payload.packs().size());
            Set<String> seenPackIds = new LinkedHashSet<>();
            for (RawPackEntry raw : payload.packs()) {
                if (raw == null) {
                    continue;
                }
                CurriculumPack pack = new CurriculumPack(
                        raw.packId(),
                        raw.version(),
                        CurriculumPackCategory.fromCode(raw.category()),
                        TargetLanguage.fromCode(raw.language()),
                        ProficiencyLevel.of(raw.level()),
                        raw.titleVi(),
                        raw.titleEn(),
                        raw.descriptionVi(),
                        raw.descriptionEn(),
                        raw.cardCount(),
                        raw.resourcePath()
                );
                if (!seenPackIds.add(pack.packId())) {
                    throw new IllegalStateException("Duplicate curriculum pack_id detected: " + pack.packId());
                }
                packs.add(pack);
            }

            LOGGER.info("Loaded {} offline curriculum packs from {}", packs.size(), packCatalogResourcePath);
            return List.copyOf(packs);
        } catch (IOException exception) {
            throw new IllegalStateException(
                    "Failed to load bundled curriculum pack catalog: " + packCatalogResourcePath, exception);
        }
    }

    /**
     * Đọc toàn bộ nội dung chuỗi JSON UTF-8 của một gói học liệu chuẩn DeckExportPackage.
     *
     * @param pack gói học liệu cần đọc nội dung
     * @return chuỗi JSON nguyên bản của gói học liệu
     */
    public String readPackJson(CurriculumPack pack) {
        Objects.requireNonNull(pack, "pack must not be null");
        String resourcePath = pack.resourcePath();
        try (InputStream stream = getClass().getResourceAsStream(resourcePath)) {
            if (stream == null) {
                throw new IllegalStateException("Bundled curriculum pack resource not found: " + resourcePath);
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new IllegalStateException("Failed to read curriculum pack resource: " + resourcePath, exception);
        }
    }

    // Tạo ánh xạ mặc định theo thứ tự chuẩn JLPT từ N5 đến N1 cho các tệp ngữ pháp tiếng Nhật
    private static Map<ProficiencyLevel, String> buildDefaultJaGrammarResources() {
        Map<ProficiencyLevel, String> resources = new LinkedHashMap<>();
        resources.put(ProficiencyLevel.JLPT_N5, "/curriculum/grammar/ja_n5.json");
        resources.put(ProficiencyLevel.JLPT_N4, "/curriculum/grammar/ja_n4.json");
        resources.put(ProficiencyLevel.JLPT_N3, "/curriculum/grammar/ja_n3.json");
        resources.put(ProficiencyLevel.JLPT_N2, "/curriculum/grammar/ja_n2.json");
        resources.put(ProficiencyLevel.JLPT_N1, "/curriculum/grammar/ja_n1.json");
        return Collections.unmodifiableMap(resources);
    }

    // Tạo ánh xạ mặc định theo thứ tự chuẩn CEFR từ A1 đến C2 cho các tệp ngữ pháp tiếng Anh
    private static Map<ProficiencyLevel, String> buildDefaultEnGrammarResources() {
        Map<ProficiencyLevel, String> resources = new LinkedHashMap<>();
        resources.put(ProficiencyLevel.CEFR_A1, "/curriculum/grammar/en_a1.json");
        resources.put(ProficiencyLevel.CEFR_A2, "/curriculum/grammar/en_a2.json");
        resources.put(ProficiencyLevel.CEFR_B1, "/curriculum/grammar/en_b1.json");
        resources.put(ProficiencyLevel.CEFR_B2, "/curriculum/grammar/en_b2.json");
        resources.put(ProficiencyLevel.CEFR_C1, "/curriculum/grammar/en_c1.json");
        resources.put(ProficiencyLevel.CEFR_C2, "/curriculum/grammar/en_c2.json");
        return Collections.unmodifiableMap(resources);
    }

    // Sao chép phòng thủ ánh xạ tài nguyên ngữ pháp theo đúng thứ tự duyệt và kiểm tra không có giá trị rỗng
    private static Map<ProficiencyLevel, String> copyGrammarResources(
            Map<ProficiencyLevel, String> resources,
            String parameterName
    ) {
        Objects.requireNonNull(resources, parameterName + " must not be null");
        Map<ProficiencyLevel, String> copy = new LinkedHashMap<>(resources.size());
        for (Map.Entry<ProficiencyLevel, String> entry : resources.entrySet()) {
            ProficiencyLevel level = Objects.requireNonNull(
                    entry.getKey(), parameterName + " must not contain null proficiency level keys");
            String path = Objects.requireNonNull(
                    entry.getValue(), parameterName + " must not contain null resource paths");
            if (path.isBlank()) {
                throw new IllegalArgumentException(
                        parameterName + " must not contain blank resource path for level " + level.code());
            }
            copy.put(level, path);
        }
        return Collections.unmodifiableMap(copy);
    }

    // Nạp nối tiếp danh sách tệp ngữ pháp theo từng trình độ và chặn trùng mã định danh xuyên tệp
    private List<GrammarPoint> loadGrammarFiles(
            Map<ProficiencyLevel, String> grammarResources,
            TargetLanguage expectedLanguage
    ) {
        List<GrammarPoint> combined = new ArrayList<>();
        Set<String> seenIds = new LinkedHashSet<>();

        for (Map.Entry<ProficiencyLevel, String> entry : grammarResources.entrySet()) {
            ProficiencyLevel expectedLevel = entry.getKey();
            String resourcePath = entry.getValue();
            List<GrammarPoint> levelPoints = loadGrammarFile(resourcePath, expectedLanguage, expectedLevel);
            for (GrammarPoint point : levelPoints) {
                if (!seenIds.add(point.id())) {
                    throw new IllegalStateException(
                            "Duplicate grammar point ID across " + expectedLanguage
                                    + " grammar resources: " + point.id());
                }
                combined.add(point);
            }
        }

        LOGGER.info(
                "Loaded {} offline {} grammar points across {} level files",
                combined.size(), expectedLanguage, grammarResources.size());
        return List.copyOf(combined);
    }

    // Đọc và kiểm tra chặt chẽ ngôn ngữ, trình độ cấp tệp và trình độ từng điểm ngữ pháp trong một tệp
    private List<GrammarPoint> loadGrammarFile(
            String resourcePath,
            TargetLanguage expectedLanguage,
            ProficiencyLevel expectedLevel
    ) {
        try (InputStream stream = getClass().getResourceAsStream(resourcePath)) {
            if (stream == null) {
                throw new IllegalStateException("Bundled grammar resource not found: " + resourcePath);
            }
            RawGrammarPayload payload = objectMapper.readValue(stream, RawGrammarPayload.class);
            if (payload == null || payload.points() == null) {
                throw new IllegalStateException("Bundled grammar resource is empty: " + resourcePath);
            }

            if (payload.language() == null || payload.language().isBlank()) {
                throw new IllegalStateException(
                        "Grammar resource language is missing for " + resourcePath);
            }
            TargetLanguage fileLanguage = TargetLanguage.fromCode(payload.language());
            if (fileLanguage != expectedLanguage) {
                throw new IllegalStateException(
                        "Grammar resource language mismatch for " + resourcePath
                                + ": expected " + expectedLanguage + " but found " + fileLanguage);
            }

            // Nếu tệp khai báo trình độ ở cấp gốc, bắt buộc phải khớp chính xác với trình độ kỳ vọng
            if (payload.level() != null && !payload.level().isBlank()) {
                ProficiencyLevel fileLevel = ProficiencyLevel.of(payload.level());
                if (!fileLevel.equals(expectedLevel)) {
                    throw new IllegalStateException(
                            "Grammar resource level mismatch for " + resourcePath
                                    + ": expected " + expectedLevel.code() + " but found " + fileLevel.code());
                }
            }

            List<GrammarPoint> points = new ArrayList<>(payload.points().size());
            Set<String> seenIds = new LinkedHashSet<>();
            for (RawGrammarPoint raw : payload.points()) {
                if (raw == null) {
                    continue;
                }
                TargetLanguage pointLanguage = raw.language() == null || raw.language().isBlank()
                        ? expectedLanguage
                        : TargetLanguage.fromCode(raw.language());
                if (pointLanguage != expectedLanguage) {
                    throw new IllegalStateException(
                            "Grammar point language mismatch for " + raw.id()
                                    + ": expected " + expectedLanguage + " but found " + pointLanguage);
                }

                // Kiểm tra nghiêm ngặt trình độ của từng điểm ngữ pháp để phát hiện điểm đặt nhầm tệp
                if (raw.level() == null || raw.level().isBlank()) {
                    throw new IllegalStateException(
                            "Grammar point level is missing for " + raw.id() + " in " + resourcePath);
                }
                ProficiencyLevel pointLevel = ProficiencyLevel.of(raw.level());
                if (!pointLevel.equals(expectedLevel)) {
                    throw new IllegalStateException(
                            "Grammar point level mismatch for " + raw.id() + " in " + resourcePath
                                    + ": expected " + expectedLevel.code() + " but found " + pointLevel.code());
                }

                List<GrammarExample> examples = new ArrayList<>();
                if (raw.examples() != null) {
                    for (RawGrammarExample rawEx : raw.examples()) {
                        if (rawEx != null) {
                            examples.add(new GrammarExample(
                                    rawEx.sentence(),
                                    rawEx.reading(),
                                    rawEx.meaningVi(),
                                    rawEx.meaningEn()
                            ));
                        }
                    }
                }

                GrammarPoint point = new GrammarPoint(
                        raw.id(),
                        pointLanguage,
                        pointLevel,
                        raw.title(),
                        raw.pattern(),
                        raw.summaryVi(),
                        raw.summaryEn(),
                        raw.explanationVi(),
                        raw.explanationEn(),
                        raw.usageNotesVi(),
                        raw.usageNotesEn(),
                        examples
                );
                if (!seenIds.add(point.id())) {
                    throw new IllegalStateException("Duplicate grammar point ID in " + resourcePath + ": " + point.id());
                }
                points.add(point);
            }

            LOGGER.debug(
                    "Loaded {} offline {} {} grammar points from {}",
                    points.size(), expectedLanguage, expectedLevel.code(), resourcePath);
            return List.copyOf(points);
        } catch (IOException exception) {
            throw new IllegalStateException("Failed to load bundled grammar resource: " + resourcePath, exception);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record RawGrammarPayload(
            @JsonProperty("dataset_key") String datasetKey,
            String version,
            String language,
            String level,
            List<RawGrammarPoint> points
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record RawGrammarPoint(
            String id,
            String language,
            String level,
            String title,
            String pattern,
            @JsonProperty("summary_vi") String summaryVi,
            @JsonProperty("summary_en") String summaryEn,
            @JsonProperty("explanation_vi") String explanationVi,
            @JsonProperty("explanation_en") String explanationEn,
            @JsonProperty("usage_notes_vi") String usageNotesVi,
            @JsonProperty("usage_notes_en") String usageNotesEn,
            List<RawGrammarExample> examples
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record RawGrammarExample(
            String sentence,
            String reading,
            @JsonProperty("meaning_vi") String meaningVi,
            @JsonProperty("meaning_en") String meaningEn
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record RawPackCatalogPayload(
            @JsonProperty("catalog_version") String catalogVersion,
            List<RawPackEntry> packs
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record RawPackEntry(
            @JsonProperty("pack_id") String packId,
            String version,
            String category,
            String language,
            String level,
            @JsonProperty("title_vi") String titleVi,
            @JsonProperty("title_en") String titleEn,
            @JsonProperty("description_vi") String descriptionVi,
            @JsonProperty("description_en") String descriptionEn,
            @JsonProperty("card_count") int cardCount,
            @JsonProperty("resource_path") String resourcePath
    ) {
    }
}
