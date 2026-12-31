package com.senkoje.domain.conjugation;

import java.util.Locale;

/**
 * Định danh quy tắc chia thể đã được áp dụng để giao diện hiển thị giải thích ngữ pháp bản địa hóa.
 */
public enum ConjugationRule {
    /** Động từ Ngũ đoạn chuyển đuôi sang hàng i rồi gắn ます/ません/ました/ませんでした. */
    GODAN_I_STEM_MASU,

    /** Động từ Ngũ đoạn chuyển đuôi sang hàng a (う -> わ) rồi gắn ない/なかった. */
    GODAN_A_STEM_NAI,

    /** Động từ Ngũ đoạn đuôi う/つ/る đổi thành って ở thể て. */
    GODAN_U_TSU_RU_TE_TTE,

    /** Động từ Ngũ đoạn đuôi う/つ/る đổi thành った/ったら ở thể た và たら. */
    GODAN_U_TSU_RU_TA_TTA,

    /** Động từ Ngũ đoạn đuôi く đổi thành いて ở thể て. */
    GODAN_KU_TE_ITE,

    /** Động từ Ngũ đoạn đuôi く đổi thành いた/いたら ở thể た và たら. */
    GODAN_KU_TA_ITA,

    /** Động từ Ngũ đoạn đuôi ぐ đổi thành いで ở thể て. */
    GODAN_GU_TE_IDE,

    /** Động từ Ngũ đoạn đuôi ぐ đổi thành いだ/いだら ở thể た và たら. */
    GODAN_GU_TA_IDA,

    /** Động từ Ngũ đoạn đuôi す đổi thành して ở thể て. */
    GODAN_SU_TE_SHITE,

    /** Động từ Ngũ đoạn đuôi す đổi thành した/したら ở thể た và たら. */
    GODAN_SU_TA_SHITA,

    /** Động từ Ngũ đoạn đuôi ぬ/ぶ/む đổi thành んで ở thể て. */
    GODAN_NU_BU_MU_TE_NDE,

    /** Động từ Ngũ đoạn đuôi ぬ/ぶ/む đổi thành んだ/んだら ở thể た và たら. */
    GODAN_NU_BU_MU_TA_NDA,

    /** Động từ Ngũ đoạn chuyển đuôi sang hàng e rồi gắn る cho thể khả năng. */
    GODAN_E_STEM_POTENTIAL,

    /** Động từ Ngũ đoạn chuyển đuôi sang hàng a rồi gắn れる cho thể bị động. */
    GODAN_A_STEM_PASSIVE,

    /** Động từ Ngũ đoạn chuyển đuôi sang hàng a rồi gắn せる cho thể sai khiến. */
    GODAN_A_STEM_CAUSATIVE,

    /** Động từ Ngũ đoạn chuyển đuôi sang hàng a rồi gắn せられる cho thể bị động sai khiến. */
    GODAN_A_STEM_CAUSATIVE_PASSIVE,

    /** Động từ Ngũ đoạn chuyển đuôi sang hàng o rồi gắn う cho thể ý chí. */
    GODAN_O_STEM_VOLITIONAL,

    /** Động từ Ngũ đoạn chuyển đuôi sang hàng e cho thể mệnh lệnh. */
    GODAN_E_STEM_IMPERATIVE,

    /** Động từ Ngũ đoạn chuyển đuôi sang hàng e rồi gắn ば cho thể điều kiện ば. */
    GODAN_E_STEM_BA,

    /** Động từ Ngũ đoạn chuyển đuôi sang hàng i rồi gắn たい cho thể mong muốn. */
    GODAN_I_STEM_TAI,

    /** Ngoại lệ 行く ở thể て/た/たら biến âm thành 行って/行った/行ったら. */
    EXCEPTION_IKU_TE_TA,

    /** Ngoại lệ ある ở thể phủ định thông thường thành ない và quá khứ phủ định thành なかった. */
    EXCEPTION_ARU_NEGATIVE,

    /** Ngoại lệ 問う/請う biến âm u-onbin thành 問うて/問うた/問うたら. */
    EXCEPTION_TOU_KOU_U_ONBIN,

    /** Ngoại lệ nhóm kính ngữ Ngũ đoạn (いらっしゃる, おっしゃる, くださる, なさる, ござる) dùng gốc い trước ます. */
    EXCEPTION_HONORIFIC_GODAN_POLITE,

    /** Ngoại lệ nhóm kính ngữ Ngũ đoạn dùng đuôi い cho thể mệnh lệnh. */
    EXCEPTION_HONORIFIC_GODAN_IMPERATIVE,

    /** Động từ Nhất đoạn bỏ đuôi る rồi gắn hậu tố tương ứng. */
    ICHIDAN_DROP_RU,

    /** Động từ Nhất đoạn bỏ る rồi gắn られる cho thể khả năng (chấp nhận dạng lược ら là phương án phụ). */
    ICHIDAN_POTENTIAL_RARERU,

    /** Ngoại lệ động từ Nhất đoạn くれる có thể mệnh lệnh là くれ. */
    EXCEPTION_KURERU_IMPERATIVE,

    /** Động từ bất quy tắc する và động từ ghép danh từ + する. */
    SURU_IRREGULAR,

    /** Động từ bất quy tắc 来る với cách đọc gốc biến đổi giữa く, こ và き. */
    KURU_IRREGULAR,

    /** Tính từ đuôi い gắn trực tiếp です ở thể lịch sự hiện tại khẳng định. */
    I_ADJECTIVE_POLITE_DESU,

    /** Tính từ đuôi い bỏ い rồi gắn hậu tố chia thể tương ứng. */
    I_ADJECTIVE_DROP_I,

    /** Ngoại lệ tính từ いい/良い chuyển gốc sang よ ở các thể chia biến đổi. */
    EXCEPTION_II_YO_STEM,

    /** Tính từ đuôi な gắn hệ từ だ/です và các dạng chia tương ứng. */
    NA_ADJECTIVE_COPULA,

    /** Giữ nguyên dạng thể từ điển (hoặc gốc từ đối với tính từ đuôi な). */
    DICTIONARY_BASE,

    /** Động từ Ngũ đoạn chuyển đuôi sang hàng i để tạo gốc thể ます (liên dụng hình). */
    GODAN_I_STEM_RENYOUKEI,

    /** Tính từ đuôi い đổi đuôi い thành く để tạo thể trạng từ. */
    I_ADJECTIVE_ADVERBIAL_KU,

    /** Tính từ đuôi な giữ nguyên gốc từ và gắn に để tạo thể trạng từ. */
    NA_ADJECTIVE_ADVERBIAL_NI,

    /** Tính từ đuôi い giữ nguyên dạng đuôi い khi bổ nghĩa danh từ. */
    I_ADJECTIVE_PRENOMINAL,

    /** Tính từ đuôi な giữ nguyên gốc từ và gắn な khi bổ nghĩa danh từ. */
    NA_ADJECTIVE_PRENOMINAL_NA;

    /**
     * Trả về khóa bản địa hóa i18n chuẩn dùng cho tầng giao diện.
     *
     * @return chuỗi khóa theo mẫu {@code conjugation.rule.<tên_chữ_thường>}
     */
    public String localizationKey() {
        return "conjugation.rule." + name().toLowerCase(Locale.ROOT);
    }
}
