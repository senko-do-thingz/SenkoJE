package com.senkoje.domain.conjugation;

/**
 * Phân loại nhóm từ tiếng Nhật phục vụ chia thể động từ và tính từ thuần miền.
 */
public enum WordClass {
    /** Động từ nhóm 1 (Ngũ đoạn - Godan). */
    GODAN,

    /** Động từ nhóm 2 (Nhất đoạn - Ichidan). */
    ICHIDAN,

    /** Động từ bất quy tắc する và động từ ghép danh từ + する. */
    SURU,

    /** Động từ bất quy tắc 来る (くる). */
    KURU,

    /** Tính từ đuôi い. */
    I_ADJECTIVE,

    /** Tính từ đuôi な (hình dung động từ). */
    NA_ADJECTIVE;

    /**
     * Kiểm tra nhóm từ có phải là động từ hay không.
     *
     * @return true nếu thuộc một trong bốn nhóm động từ (GODAN, ICHIDAN, SURU, KURU)
     */
    public boolean isVerb() {
        return this == GODAN || this == ICHIDAN || this == SURU || this == KURU;
    }

    /**
     * Kiểm tra nhóm từ có phải là tính từ hay không.
     *
     * @return true nếu là tính từ đuôi い hoặc tính từ đuôi な
     */
    public boolean isAdjective() {
        return this == I_ADJECTIVE || this == NA_ADJECTIVE;
    }
}
