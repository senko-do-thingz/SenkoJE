package com.senkoje.infrastructure.generator;

import com.senkoje.domain.generator.LexiconEntry;
import com.senkoje.domain.generator.SentenceTemplate;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Bản ghi bất biến chứa bộ dữ liệu sinh câu đã được nạp và xác thực đầy đủ,
 * gồm kho từ vựng, danh sách mẫu câu và tập câu bị chặn.
 *
 * @param version phiên bản dữ liệu mẫu câu
 * @param lexicon danh sách bất biến các mục từ vựng đã xác thực
 * @param templates danh sách bất biến các mẫu câu đã xác thực
 * @param blocklist tập bất biến các câu hoàn chỉnh bị chặn
 */
public record SentenceGeneratorDataset(
        String version,
        List<LexiconEntry> lexicon,
        List<SentenceTemplate> templates,
        Set<String> blocklist
) {

    /**
     * Kiểm tra các thành phần không null và sao chép bất biến toàn bộ tập hợp.
     */
    public SentenceGeneratorDataset {
        version = version == null || version.isBlank() ? "1.0.0" : version.trim();
        Objects.requireNonNull(lexicon, "lexicon must not be null");
        Objects.requireNonNull(templates, "templates must not be null");
        Objects.requireNonNull(blocklist, "blocklist must not be null");
        lexicon = List.copyOf(lexicon);
        templates = List.copyOf(templates);
        blocklist = Set.copyOf(blocklist);
    }
}
