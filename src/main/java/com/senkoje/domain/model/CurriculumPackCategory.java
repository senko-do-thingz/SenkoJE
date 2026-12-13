package com.senkoje.domain.model;

import java.util.Locale;

/**
 * Phân loại gói học liệu tích hợp sẵn trong thư viện SenkoJE.
 */
public enum CurriculumPackCategory {
    VOCABULARY,
    GRAMMAR;

    /**
     * Chuyển đổi chuỗi mã danh mục sang giá trị enum tương ứng.
     *
     * @param code chuỗi mã danh mục (VOCABULARY hoặc GRAMMAR)
     * @return giá trị CurriculumPackCategory hợp lệ
     */
    public static CurriculumPackCategory fromCode(String code) {
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("Curriculum pack category code must not be blank");
        }
        return CurriculumPackCategory.valueOf(code.trim().toUpperCase(Locale.ROOT));
    }
}
