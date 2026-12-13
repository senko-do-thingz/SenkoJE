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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Bộ nạp tài nguyên học liệu ngoại tuyến tích hợp sẵn trong SenkoJE từ classpath,
 * bao gồm thư viện lý thuyết ngữ pháp (N5-N1, A1-C2) và danh mục các gói từ vựng chuẩn.
 */
public class OfflineCurriculumDatasetLoader {

    private static final Logger LOGGER = LoggerFactory.getLogger(OfflineCurriculumDatasetLoader.class);

    public static final String DEFAULT_JA_GRAMMAR_RESOURCE = "/curriculum/grammar_ja.json";
    public static final String DEFAULT_EN_GRAMMAR_RESOURCE = "/curriculum/grammar_en.json";
    public static final String DEFAULT_PACK_CATALOG_RESOURCE = "/curriculum/packs/catalog.json";

    private final String jaGrammarResourcePath;
    private final String enGrammarResourcePath;
    private final String packCatalogResourcePath;
    private final ObjectMapper objectMapper;

    /**
     * Khởi tạo bộ nạp học liệu với đường dẫn tài nguyên JSON mặc định trong classpath.
     */
    public OfflineCurriculumDatasetLoader() {
        this(DEFAULT_JA_GRAMMAR_RESOURCE, DEFAULT_EN_GRAMMAR_RESOURCE, DEFAULT_PACK_CATALOG_RESOURCE);
    }

    /**
     * Khởi tạo bộ nạp học liệu với đường dẫn tài nguyên tùy chỉnh phục vụ kiểm thử tự động.
     *
     * @param jaGrammarResourcePath đường dẫn tệp ngữ pháp tiếng Nhật
     * @param enGrammarResourcePath đường dẫn tệp ngữ pháp tiếng Anh
     * @param packCatalogResourcePath đường dẫn tệp danh mục gói bộ thẻ
     */
    public OfflineCurriculumDatasetLoader(
            String jaGrammarResourcePath,
            String enGrammarResourcePath,
            String packCatalogResourcePath
    ) {
        this.jaGrammarResourcePath = Objects.requireNonNull(jaGrammarResourcePath, "jaGrammarResourcePath must not be null");
        this.enGrammarResourcePath = Objects.requireNonNull(enGrammarResourcePath, "enGrammarResourcePath must not be null");
        this.packCatalogResourcePath = Objects.requireNonNull(packCatalogResourcePath, "packCatalogResourcePath must not be null");
        this.objectMapper = new ObjectMapper();
    }

    /**
     * Nạp danh sách điểm ngữ pháp tiếng Nhật (JLPT N5-N1) từ tài nguyên ngoại tuyến.
     *
     * @return danh sách bất biến các điểm ngữ pháp tiếng Nhật
     */
    public List<GrammarPoint> loadJapaneseGrammarPoints() {
        return loadGrammarFile(jaGrammarResourcePath, TargetLanguage.JA);
    }

    /**
     * Nạp danh sách điểm ngữ pháp tiếng Anh (CEFR A1-C2) từ tài nguyên ngoại tuyến.
     *
     * @return danh sách bất biến các điểm ngữ pháp tiếng Anh
     */
    public List<GrammarPoint> loadEnglishGrammarPoints() {
        return loadGrammarFile(enGrammarResourcePath, TargetLanguage.EN);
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

    private List<GrammarPoint> loadGrammarFile(String resourcePath, TargetLanguage expectedLanguage) {
        try (InputStream stream = getClass().getResourceAsStream(resourcePath)) {
            if (stream == null) {
                throw new IllegalStateException("Bundled grammar resource not found: " + resourcePath);
            }
            RawGrammarPayload payload = objectMapper.readValue(stream, RawGrammarPayload.class);
            if (payload == null || payload.points() == null) {
                throw new IllegalStateException("Bundled grammar resource is empty: " + resourcePath);
            }

            TargetLanguage fileLanguage = TargetLanguage.fromCode(payload.language());
            if (fileLanguage != expectedLanguage) {
                throw new IllegalStateException(
                        "Grammar resource language mismatch for " + resourcePath
                                + ": expected " + expectedLanguage + " but found " + fileLanguage);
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
                        ProficiencyLevel.of(raw.level()),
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

            LOGGER.info("Loaded {} offline {} grammar points from {}", points.size(), expectedLanguage, resourcePath);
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
