package com.senkoje.domain.conjugation;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

/**
 * Các thể chia ngữ pháp tiếng Nhật được hỗ trợ trong phạm vi phiên bản 1
 * của bộ máy chia thể động từ và tính từ.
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
    DESIRE_TAI;

    private static final Set<ConjugationForm> VERB_FORMS = Collections.unmodifiableSet(
            EnumSet.allOf(ConjugationForm.class)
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
                    CONDITIONAL_TARA
            )
    );

    /**
     * Trả về tập chính xác các thể chia hợp lệ cho nhóm từ đã cho theo thứ tự khai báo.
     * Động từ hỗ trợ toàn bộ 17 thể; tính từ chỉ hỗ trợ 10 thể áp dụng được
     * (hiện tại/quá khứ, khẳng định/phủ định, thông thường/lịch sự, thể て, ば, たら).
     *
     * @param wordClass nhóm từ tiếng Nhật
     * @return tập bất biến các thể chia được hỗ trợ
     */
    public static Set<ConjugationForm> supportedForms(WordClass wordClass) {
        Objects.requireNonNull(wordClass, "wordClass must not be null");
        return wordClass.isAdjective() ? ADJECTIVE_FORMS : VERB_FORMS;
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
