package com.senkoje.domain.generator;

import com.senkoje.domain.model.ProficiencyLevel;
import java.util.Objects;

/**
 * Giao diện niêm phong biểu diễn kết quả của một lần yêu cầu sinh câu ví dụ:
 * thành công với câu cụ thể hoặc không khả dụng kèm lý do tường minh.
 */
public sealed interface GenerationResult permits GenerationResult.Success, GenerationResult.Unavailable {

    /**
     * Lý do bộ sinh câu không thể tạo ra câu ví dụ hợp lệ cho yêu cầu hiện tại.
     */
    enum UnavailableReason {
        /** Điểm ngữ pháp chưa có mẫu câu nào được đăng ký. */
        UNSUPPORTED_GRAMMAR_POINT,

        /** Giới hạn trình độ từ vựng hiện tại chưa đủ để thỏa mãn bất kỳ mẫu câu nào. */
        INSUFFICIENT_VOCABULARY,

        /** Đã thử đủ số lần cho phép nhưng mọi câu sinh ra đều nằm trong danh sách chặn. */
        BLOCKLIST_EXHAUSTED
    }

    /**
     * Kết quả sinh câu thành công.
     *
     * @param sentence câu ví dụ đã sinh hoàn chỉnh
     */
    record Success(GeneratedSentence sentence) implements GenerationResult {

        /**
         * Xác thực câu đã sinh không được null.
         */
        public Success {
            Objects.requireNonNull(sentence, "sentence must not be null");
        }
    }

    /**
     * Kết quả không thể sinh câu kèm nguyên nhân và cấp độ từ vựng tối thiểu cần thiết (nếu có).
     *
     * @param reason nguyên nhân không thể sinh câu
     * @param minimumRequiredLevel cấp độ từ vựng thấp nhất có thể sinh câu (chủ yếu khi INSUFFICIENT_VOCABULARY, có thể null)
     */
    record Unavailable(
            UnavailableReason reason,
            ProficiencyLevel minimumRequiredLevel
    ) implements GenerationResult {

        /**
         * Xác thực lý do không khả dụng không được null.
         */
        public Unavailable {
            Objects.requireNonNull(reason, "reason must not be null");
        }
    }
}
