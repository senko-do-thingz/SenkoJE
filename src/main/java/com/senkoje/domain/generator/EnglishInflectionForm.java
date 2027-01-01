package com.senkoje.domain.generator;

/**
 * Các dạng biến đổi hình thái tiếng Anh được hỗ trợ bởi {@link EnglishInflector}
 * khi hiện thực hóa các ô từ vựng trong mẫu câu sinh tự động.
 */
public enum EnglishInflectionForm {

    /** Giữ nguyên dạng nguyên mẫu của từ. */
    BASE,

    /** Dạng danh từ số nhiều (giữ nguyên nếu mang nhãn uncountable). */
    PLURAL,

    /** Động từ chia ngôi thứ ba số ít ở thì hiện tại đơn (ví dụ: drinks, watches, studies). */
    THIRD_PERSON_SINGULAR,

    /** Hiện tại phân từ / danh động từ dạng V-ing (ví dụ: running, writing, traveling). */
    PRESENT_PARTICIPLE,

    /** Động từ chia thì quá khứ đơn (ví dụ: went, ate, stopped, studied). */
    PAST_SIMPLE,

    /** Quá khứ phân từ V3/V-ed (ví dụ: gone, eaten, written, stopped). */
    PAST_PARTICIPLE,

    /** Chia động từ ở thì hiện tại đơn hòa hợp với chủ ngữ tham chiếu (be/do/have/động từ thường). */
    PRESENT_AGREE,

    /** Chia động từ to be ở thì quá khứ đơn (was/were) hòa hợp với chủ ngữ tham chiếu. */
    PAST_BE_AGREE,

    /** Gắn mạo từ bất định a/an theo âm đầu của danh từ (giữ nguyên nếu mang nhãn uncountable). */
    ARTICLE_INDEFINITE,

    /** Tính từ ở dạng so sánh hơn (ví dụ: bigger, happier, better, more interesting). */
    COMPARATIVE,

    /** Tính từ ở dạng so sánh nhất (ví dụ: biggest, happiest, best, most interesting). */
    SUPERLATIVE
}
