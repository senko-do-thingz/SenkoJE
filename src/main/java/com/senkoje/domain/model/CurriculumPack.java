package com.senkoje.domain.model;

import java.util.Objects;

/**
 * Siêu dữ liệu mô tả một gói bộ thẻ học liệu có sẵn (từ vựng hoặc ngữ pháp) đóng gói ngoại tuyến.
 *
 * @param packId mã định danh duy nhất của gói học liệu
 * @param version phiên bản gói học liệu để theo dõi cập nhật
 * @param category phân loại gói (VOCABULARY hoặc GRAMMAR)
 * @param language ngôn ngữ đích (JA hoặc EN)
 * @param level trình độ chuẩn (N5-N1 hoặc A1-C2)
 * @param titleVi tên hiển thị tiếng Việt
 * @param titleEn tên hiển thị tiếng Anh
 * @param descriptionVi mô tả ngắn bằng tiếng Việt
 * @param descriptionEn mô tả ngắn bằng tiếng Anh
 * @param cardCount tổng số thẻ có trong gói học liệu
 * @param resourcePath đường dẫn tài nguyên JSON chuẩn DeckExportPackage trong classpath
 */
public record CurriculumPack(
        String packId,
        String version,
        CurriculumPackCategory category,
        TargetLanguage language,
        ProficiencyLevel level,
        String titleVi,
        String titleEn,
        String descriptionVi,
        String descriptionEn,
        int cardCount,
        String resourcePath
) {

    public CurriculumPack {
        if (packId == null || packId.isBlank()) {
            throw new IllegalArgumentException("CurriculumPack packId must not be blank");
        }
        if (version == null || version.isBlank()) {
            throw new IllegalArgumentException("CurriculumPack version must not be blank");
        }
        Objects.requireNonNull(category, "CurriculumPack category must not be null");
        Objects.requireNonNull(language, "CurriculumPack language must not be null");
        Objects.requireNonNull(level, "CurriculumPack level must not be null");
        if (titleVi == null || titleVi.isBlank()) {
            throw new IllegalArgumentException("CurriculumPack titleVi must not be blank");
        }
        if (titleEn == null || titleEn.isBlank()) {
            throw new IllegalArgumentException("CurriculumPack titleEn must not be blank");
        }
        if (descriptionVi == null || descriptionVi.isBlank()) {
            throw new IllegalArgumentException("CurriculumPack descriptionVi must not be blank");
        }
        if (descriptionEn == null || descriptionEn.isBlank()) {
            throw new IllegalArgumentException("CurriculumPack descriptionEn must not be blank");
        }
        if (cardCount < 0) {
            throw new IllegalArgumentException("CurriculumPack cardCount must not be negative");
        }
        if (resourcePath == null || resourcePath.isBlank()) {
            throw new IllegalArgumentException("CurriculumPack resourcePath must not be blank");
        }

        packId = packId.trim();
        version = version.trim();
        titleVi = titleVi.trim();
        titleEn = titleEn.trim();
        descriptionVi = descriptionVi.trim();
        descriptionEn = descriptionEn.trim();
        resourcePath = resourcePath.trim();
    }
}
