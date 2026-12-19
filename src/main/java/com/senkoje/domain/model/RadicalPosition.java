package com.senkoje.domain.model;

/**
 * Bảy vị trí ghép chữ kinh điển trong cấu trúc Kanji cùng trạng thái đứng độc lập.
 */
public enum RadicalPosition {
    HEN("radicals.position.hen", "Hen"),
    TSUKURI("radicals.position.tsukuri", "Tsukuri"),
    KANMURI("radicals.position.kanmuri", "Kanmuri"),
    ASHI("radicals.position.ashi", "Ashi"),
    TARE("radicals.position.tare", "Tare"),
    NYO("radicals.position.nyo", "Nyō"),
    KAMAE("radicals.position.kamae", "Kamae"),
    STANDALONE("radicals.position.standalone", "Standalone");

    private final String labelKey;
    private final String japaneseName;

    RadicalPosition(String labelKey, String japaneseName) {
        this.labelKey = labelKey;
        this.japaneseName = japaneseName;
    }

    /**
     * Khóa bản địa hóa cho nhãn hiển thị vị trí ghép chữ.
     *
     * @return khóa bản địa hóa
     */
    public String getLabelKey() {
        return labelKey;
    }

    /**
     * Tên gọi ngắn gọn theo thuật ngữ tiếng Nhật (Hen, Tsukuri, Kanmuri...).
     *
     * @return tên thuật ngữ ngắn
     */
    public String getJapaneseName() {
        return japaneseName;
    }

    /**
     * Kiểm tra vị trí có thuộc 7 vị trí giải phẫu tiêu chuẩn trên sơ đồ hay không.
     *
     * @return true nếu là một trong 7 vị trí chính (không tính STANDALONE)
     */
    public boolean isClassicAnatomyPosition() {
        return this != STANDALONE;
    }
}
