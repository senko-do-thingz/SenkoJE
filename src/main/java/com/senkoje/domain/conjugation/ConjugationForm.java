package com.senkoje.domain.conjugation;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

/**
 * Các thể chia ngữ pháp tiếng Nhật được hỗ trợ bởi bộ máy chia thể động từ và tính từ.
 * Phân tách rõ tập thể chia đầy đủ cho bộ máy sinh ngữ pháp ({@link #supportedForms(WordClass)})
 * với phạm vi 17 thể luyện chia thể phiên bản 1 ({@link #drillForms(WordClass)}).
 */
public enum ConjugationForm {
    /** Thể lịch sự hiện tại khẳng định (ます / です). */
    POLITE_PRESENT,

    /** Thể lịch sự hiện tại phủ định (ません / くないです / じゃないです). */
    POLITE_NEGATIVE,

    /** Thể lịch sự quá khứ khẳng định (ました / かったです / でした). */
    POLITE_PAST,

    /** Thể lịch sự quá khứ phủ định (ませんでした / くなかったです / じゃなかったです). */
    POLITE_PAST_NEGATIVE,

    /** Thể thông thường hiện tại phủ định (ない / くない / じゃない). */
    PLAIN_NEGATIVE,

    /** Thể thông thường quá khứ khẳng định (た / かった / だった). */
    PLAIN_PAST,

    /** Thể thông thường quá khứ phủ định (なかった / くなかった / じゃなかった). */
    PLAIN_PAST_NEGATIVE,

    /** Thể て nối câu (て / くて / で). */
    TE_FORM,

    /** Thể khả năng (chỉ áp dụng cho động từ). */
    POTENTIAL,

    /** Thể bị động (chỉ áp dụng cho động từ). */
    PASSIVE,

    /** Thể sai khiến (chỉ áp dụng cho động từ). */
    CAUSATIVE,

    /** Thể bị động sai khiến (chỉ áp dụng cho động từ). */
    CAUSATIVE_PASSIVE,

    /** Thể ý chí (chỉ áp dụng cho động từ). */
    VOLITIONAL,

    /** Thể mệnh lệnh (chỉ áp dụng cho động từ). */
    IMPERATIVE,

    /** Thể điều kiện ば (ば / ければ / なら). */
    CONDITIONAL_BA,

    /** Thể điều kiện たら (たら / かったら / だったら). */
    CONDITIONAL_TARA,

    /** Thể mong muốn たい (chỉ áp dụng cho động từ). */
    DESIRE_TAI,

    /** Thể từ điển / nguyên thể. */
    DICTIONARY,

    /** Gốc thể ます / liên dụng hình (chỉ áp dụng cho động từ). */
    MASU_STEM,

    /** Thể trạng từ く / に (chỉ áp dụng cho tính từ). */
    ADVERBIAL,

    /** Thể bổ nghĩa danh từ い / な (chỉ áp dụng cho tính từ). */
    PRENOMINAL;

    private static final Set<ConjugationForm> DRILL_VERB_FORMS = Collections.unmodifiableSet(
            EnumSet.of(
                    POLITE_PRESENT,
                    POLITE_NEGATIVE,
                    POLITE_PAST,
                    POLITE_PAST_NEGATIVE,
                    PLAIN_NEGATIVE,
                    PLAIN_PAST,
                    PLAIN_PAST_NEGATIVE,
                    TE_FORM,
                    POTENTIAL,
                    PASSIVE,
                    CAUSATIVE,
                    CAUSATIVE_PASSIVE,
                    VOLITIONAL,
                    IMPERATIVE,
                    CONDITIONAL_BA,
                    CONDITIONAL_TARA,
                    DESIRE_TAI
            )
    );

    private static final Set<ConjugationForm> DRILL_ADJECTIVE_FORMS = Collections.unmodifiableSet(
            EnumSet.of(
                    POLITE_PRESENT,
                    POLITE_NEGATIVE,
                    POLITE_PAST,
                    POLITE_PAST_NEGATIVE,
                    PLAIN_NEGATIVE,
                    PLAIN_PAST,
                    PLAIN_PAST_NEGATIVE,
                    TE_FORM,
                    CONDITIONAL_BA,
                    CONDITIONAL_TARA
            )
    );

    private static final Set<ConjugationForm> VERB_FORMS = Collections.unmodifiableSet(
            EnumSet.of(
                    POLITE_PRESENT,
                    POLITE_NEGATIVE,
                    POLITE_PAST,
                    POLITE_PAST_NEGATIVE,
                    PLAIN_NEGATIVE,
                    PLAIN_PAST,
                    PLAIN_PAST_NEGATIVE,
                    TE_FORM,
                    POTENTIAL,
                    PASSIVE,
                    CAUSATIVE,
                    CAUSATIVE_PASSIVE,
                    VOLITIONAL,
                    IMPERATIVE,
                    CONDITIONAL_BA,
                    CONDITIONAL_TARA,
                    DESIRE_TAI,
                    DICTIONARY,
                    MASU_STEM
            )
    );

    private static final Set<ConjugationForm> ADJECTIVE_FORMS = Collections.unmodifiableSet(
            EnumSet.of(
                    POLITE_PRESENT,
                    POLITE_NEGATIVE,
                    POLITE_PAST,
                    POLITE_PAST_NEGATIVE,
                    PLAIN_NEGATIVE,
                    PLAIN_PAST,
                    PLAIN_PAST_NEGATIVE,
                    TE_FORM,
                    CONDITIONAL_BA,
                    CONDITIONAL_TARA,
                    DICTIONARY,
                    ADVERBIAL,
                    PRENOMINAL
            )
    );

    /**
     * Trả về tập chính xác các thể chia hợp lệ cho nhóm từ đã cho trong toàn bộ bộ máy {@link Conjugator}.
     * Động từ hỗ trợ 19 thể (17 thể luyện tập cùng {@link #DICTIONARY} và {@link #MASU_STEM});
     * tính từ hỗ trợ 13 thể (10 thể luyện tập cùng {@link #DICTIONARY}, {@link #ADVERBIAL} và {@link #PRENOMINAL}).
     *
     * @param wordClass nhóm từ tiếng Nhật
     * @return tập bất biến các thể chia được hỗ trợ
     */
    public static Set<ConjugationForm> supportedForms(WordClass wordClass) {
        Objects.requireNonNull(wordClass, "wordClass must not be null");
        return wordClass.isAdjective() ? ADJECTIVE_FORMS : VERB_FORMS;
    }

    /**
     * Trả về tập các thể chia thuộc phạm vi Chế độ Luyện chia thể phiên bản 1 cho nhóm từ đã cho.
     * Động từ gồm 17 thể luyện tập; tính từ gồm 10 thể luyện tập áp dụng được.
     *
     * @param wordClass nhóm từ tiếng Nhật
     * @return tập bất biến các thể luyện chia thể phiên bản 1
     */
    public static Set<ConjugationForm> drillForms(WordClass wordClass) {
        Objects.requireNonNull(wordClass, "wordClass must not be null");
        return wordClass.isAdjective() ? DRILL_ADJECTIVE_FORMS : DRILL_VERB_FORMS;
    }

    /**
     * Trả về toàn bộ 17 thể chia thuộc phạm vi Chế độ Luyện chia thể phiên bản 1.
     *
     * @return tập bất biến gồm 17 thể luyện chia thể
     */
    public static Set<ConjugationForm> allDrillForms() {
        return DRILL_VERB_FORMS;
    }

    /**
     * Kiểm tra thể chia hiện tại có nằm trong phạm vi Chế độ Luyện chia thể phiên bản 1 hay không.
     *
     * @return true nếu thuộc 17 thể luyện chia thể phiên bản 1
     */
    public boolean isDrillForm() {
        return DRILL_VERB_FORMS.contains(this);
    }

    /**
     * Kiểm tra thể chia hiện tại có được hỗ trợ cho nhóm từ đã cho hay không.
     *
     * @param wordClass nhóm từ cần kiểm tra
     * @return true nếu thể chia này áp dụng được cho nhóm từ
     */
    public boolean isSupportedFor(WordClass wordClass) {
        return supportedForms(wordClass).contains(this);
    }
}
