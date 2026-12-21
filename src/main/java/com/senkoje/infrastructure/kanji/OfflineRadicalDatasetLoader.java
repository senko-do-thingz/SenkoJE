package com.senkoje.infrastructure.kanji;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.senkoje.domain.model.KangxiRadical;
import com.senkoje.domain.model.RadicalCategory;
import com.senkoje.domain.model.RadicalFormula;
import com.senkoje.domain.model.RadicalPosition;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Bộ nạp tập dữ liệu ngoại tuyến 214 bộ thủ Khang Hy từ tài nguyên JSON đóng gói sẵn.
 * Tập dữ liệu được nạp lười một lần an toàn đa luồng và lưu bất biến trong bộ nhớ.
 */
public class OfflineRadicalDatasetLoader {

    private static final Logger LOGGER = LoggerFactory.getLogger(OfflineRadicalDatasetLoader.class);
    public static final String DEFAULT_RESOURCE_PATH = "/kanji/kangxi_radicals.json";
    private static final TypeReference<List<RawRadicalEntry>> RADICAL_LIST_TYPE = new TypeReference<>() {
    };

    private final String resourcePath;
    private final ObjectMapper objectMapper;
    private volatile List<KangxiRadical> cachedRadicals;

    /**
     * Khởi tạo bộ nạp với đường dẫn tài nguyên mặc định của 214 bộ thủ Khang Hy.
     */
    public OfflineRadicalDatasetLoader() {
        this(DEFAULT_RESOURCE_PATH);
    }

    /**
     * Khởi tạo bộ nạp với đường dẫn tài nguyên JSON tùy chỉnh phục vụ kiểm thử.
     *
     * @param resourcePath đường dẫn tài nguyên trong classpath
     */
    public OfflineRadicalDatasetLoader(String resourcePath) {
        this.resourcePath = Objects.requireNonNull(resourcePath, "resourcePath must not be null");
        this.objectMapper = new ObjectMapper();
    }

    /**
     * Nạp và trả về danh sách bất biến 214 bộ thủ Khang Hy sắp xếp tăng dần theo số thứ tự 1..214.
     *
     * @return danh sách 214 bộ thủ Khang Hy
     */
    public List<KangxiRadical> loadAll() {
        List<KangxiRadical> existing = cachedRadicals;
        if (existing != null) {
            return existing;
        }
        synchronized (this) {
            if (cachedRadicals != null) {
                return cachedRadicals;
            }
            try (InputStream stream = getClass().getResourceAsStream(resourcePath)) {
                if (stream == null) {
                    throw new IllegalStateException("Bundled Kangxi radicals dataset not found: " + resourcePath);
                }
                List<RawRadicalEntry> rawEntries = objectMapper.readValue(stream, RADICAL_LIST_TYPE);
                List<KangxiRadical> parsed = new ArrayList<>(rawEntries.size());
                for (RawRadicalEntry raw : rawEntries) {
                    if (raw == null) {
                        continue;
                    }
                    List<RadicalFormula> formulas = new ArrayList<>();
                    if (raw.compositionFormulas() != null) {
                        for (RawFormula rawFormula : raw.compositionFormulas()) {
                            if (rawFormula == null) {
                                continue;
                            }
                            formulas.add(new RadicalFormula(
                                    rawFormula.radical(),
                                    rawFormula.radicalMeaningVi(),
                                    rawFormula.radicalMeaningEn(),
                                    rawFormula.other(),
                                    rawFormula.otherMeaningVi(),
                                    rawFormula.otherMeaningEn(),
                                    rawFormula.result(),
                                    rawFormula.resultMeaningVi(),
                                    rawFormula.resultMeaningEn(),
                                    Boolean.TRUE.equals(rawFormula.etymology())
                            ));
                        }
                    }
                    parsed.add(new KangxiRadical(
                            raw.number(),
                            raw.symbol(),
                            raw.variants() == null ? List.of() : raw.variants(),
                            raw.strokeCount(),
                            raw.traditionalStrokeCount(),
                            raw.sinoVietnamese(),
                            raw.meaningVi(),
                            raw.meaningEn(),
                            raw.readingJa(),
                            raw.readingJaKana(),
                            RadicalCategory.valueOf(raw.category()),
                            RadicalPosition.valueOf(raw.position()),
                            raw.common(),
                            raw.mnemonicVi(),
                            raw.mnemonicEn(),
                            raw.exampleKanji() == null ? List.of() : raw.exampleKanji(),
                            formulas
                    ));
                }
                parsed.sort(Comparator.comparingInt(KangxiRadical::number));
                cachedRadicals = List.copyOf(parsed);
                LOGGER.info("Loaded {} offline Kangxi radicals from {}", cachedRadicals.size(), resourcePath);
                return cachedRadicals;
            } catch (IOException exception) {
                throw new IllegalStateException(
                        "Failed to load bundled Kangxi radicals dataset: " + resourcePath, exception);
            }
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record RawRadicalEntry(
            int number,
            String symbol,
            List<String> variants,
            int strokeCount,
            Integer traditionalStrokeCount,
            String sinoVietnamese,
            String meaningVi,
            String meaningEn,
            String readingJa,
            String readingJaKana,
            String category,
            String position,
            boolean common,
            String mnemonicVi,
            String mnemonicEn,
            List<String> exampleKanji,
            List<RawFormula> compositionFormulas
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record RawFormula(
            String radical,
            String radicalMeaningVi,
            String radicalMeaningEn,
            String other,
            String otherMeaningVi,
            String otherMeaningEn,
            String result,
            String resultMeaningVi,
            String resultMeaningEn,
            Boolean etymology
    ) {
    }
}
