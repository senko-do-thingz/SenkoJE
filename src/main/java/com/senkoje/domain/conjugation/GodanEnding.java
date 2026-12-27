package com.senkoje.domain.conjugation;

import java.util.Optional;

/**
 * Biểu diễn chín đuôi Kana cuối của động từ nhóm 1 (Ngũ đoạn - Godan)
 * cùng bảng ánh xạ năm hàng nguyên âm (a, i, u, e, o) và hậu tố biến âm thể て/た.
 */
public enum GodanEnding {
    U('う', 'わ', 'い', 'え', 'お', "って", "った"),
    KU('く', 'か', 'き', 'け', 'こ', "いて", "いた"),
    GU('ぐ', 'が', 'ぎ', 'げ', 'ご', "いで", "いだ"),
    SU('す', 'さ', 'し', 'せ', 'そ', "して", "した"),
    TSU('つ', 'た', 'ち', 'て', 'と', "って", "った"),
    NU('ぬ', 'な', 'に', 'ね', 'の', "んで", "んだ"),
    BU('ぶ', 'ば', 'び', 'べ', 'ぼ', "んで", "んだ"),
    MU('む', 'ま', 'み', 'め', 'も', "んで", "んだ"),
    RU('る', 'ら', 'り', 'れ', 'ろ', "って", "った");

    private final char dictionaryKana;
    private final char aRow;
    private final char iRow;
    private final char eRow;
    private final char oRow;
    private final String teSuffix;
    private final String taSuffix;

    GodanEnding(
            char dictionaryKana,
            char aRow,
            char iRow,
            char eRow,
            char oRow,
            String teSuffix,
            String taSuffix
    ) {
        this.dictionaryKana = dictionaryKana;
        this.aRow = aRow;
        this.iRow = iRow;
        this.eRow = eRow;
        this.oRow = oRow;
        this.teSuffix = teSuffix;
        this.taSuffix = taSuffix;
    }

    /**
     * Trả về ký tự Kana ở thể từ điển (hàng u).
     *
     * @return ký tự Kana cuối của động từ thể từ điển
     */
    public char dictionaryKana() {
        return dictionaryKana;
    }

    /**
     * Trả về ký tự Kana hàng a (dùng cho thể phủ định ない, bị động, sai khiến).
     *
     * @return ký tự Kana hàng a tương ứng (lưu ý う đổi thành わ)
     */
    public char aRow() {
        return aRow;
    }

    /**
     * Trả về ký tự Kana hàng i (dùng cho thể lịch sự ます và thể mong muốn たい).
     *
     * @return ký tự Kana hàng i tương ứng
     */
    public char iRow() {
        return iRow;
    }

    /**
     * Trả về ký tự Kana hàng e (dùng cho thể khả năng, mệnh lệnh, điều kiện ば).
     *
     * @return ký tự Kana hàng e tương ứng
     */
    public char eRow() {
        return eRow;
    }

    /**
     * Trả về ký tự Kana hàng o (dùng cho thể ý chí).
     *
     * @return ký tự Kana hàng o tương ứng
     */
    public char oRow() {
        return oRow;
    }

    /**
     * Trả về hậu tố thể て chuẩn (chưa tính ngoại lệ 行く và 問う/請う).
     *
     * @return hậu tố thể て
     */
    public String teSuffix() {
        return teSuffix;
    }

    /**
     * Trả về hậu tố thể quá khứ thông thường た chuẩn (chưa tính ngoại lệ 行く và 問う/請う).
     *
     * @return hậu tố thể た
     */
    public String taSuffix() {
        return taSuffix;
    }

    /**
     * Xác định đuôi Ngũ đoạn từ ký tự Kana cuối cùng.
     *
     * @param ch ký tự Kana cuối
     * @return Optional chứa {@link GodanEnding} nếu hợp lệ, ngược lại trả về rỗng
     */
    public static Optional<GodanEnding> fromFinalKana(char ch) {
        for (GodanEnding ending : values()) {
            if (ending.dictionaryKana == ch) {
                return Optional.of(ending);
            }
        }
        return Optional.empty();
    }

    /**
     * Xác định đuôi Ngũ đoạn từ ký tự cuối cùng của một từ thể từ điển.
     *
     * @param word từ tiếng Nhật cần kiểm tra
     * @return Optional chứa {@link GodanEnding} nếu ký tự cuối hợp lệ, ngược lại trả về rỗng
     */
    public static Optional<GodanEnding> fromWord(String word) {
        if (word == null || word.isEmpty()) {
            return Optional.empty();
        }
        return fromFinalKana(word.charAt(word.length() - 1));
    }
}
