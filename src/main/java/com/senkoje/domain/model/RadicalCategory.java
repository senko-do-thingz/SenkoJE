package com.senkoje.domain.model;

/**
 * Sáu nhóm chủ đề ngữ nghĩa phân loại 214 bộ thủ Khang Hy trong bảng tổng quan Bento.
 */
public enum RadicalCategory {
    NATURE_WEATHER("radicals.category.natureWeather"),
    PEOPLE_BODY("radicals.category.peopleBody"),
    ANIMALS_CREATURES("radicals.category.animalsCreatures"),
    PLANTS_BOTANY("radicals.category.plantsBotany"),
    DAILY_LIFE_TOOLS("radicals.category.dailyLifeTools"),
    ACTION_ABSTRACT("radicals.category.actionAbstract");

    private final String labelKey;

    RadicalCategory(String labelKey) {
        this.labelKey = labelKey;
    }

    /**
     * Trả về khóa bản địa hóa i18n cho tên chủ đề bộ thủ.
     *
     * @return khóa bản địa hóa
     */
    public String getLabelKey() {
        return labelKey;
    }
}
