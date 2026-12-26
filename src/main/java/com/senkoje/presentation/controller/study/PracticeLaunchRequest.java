package com.senkoje.presentation.controller.study;

import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.practice.CardScope;
import com.senkoje.domain.practice.PracticeMode;
import com.senkoje.domain.practice.PromptDirection;
import java.util.Objects;

/**
 * Yêu cầu khởi chạy bất biến cho một chế độ luyện tập từ màn hình chọn hoặc liên kết sâu.
 *
 * @param deckId mã bộ thẻ cần luyện tập (có thể null chỉ với chế độ hỗ trợ toàn bộ bộ thẻ)
 * @param learningLanguage ngôn ngữ đang học hiện hành (JA hoặc EN)
 * @param mode chế độ luyện tập cần khởi chạy
 * @param scope phạm vi lọc thẻ đầu vào
 * @param direction chiều gợi ý và đáp án cần hồi tưởng
 */
public record PracticeLaunchRequest(
        Long deckId,
        TargetLanguage learningLanguage,
        PracticeMode mode,
        CardScope scope,
        PromptDirection direction
) {

    /**
     * Kiểm tra chế độ bắt buộc khác null và gán giá trị mặc định an toàn cho các tham số tùy chọn.
     */
    public PracticeLaunchRequest {
        Objects.requireNonNull(mode, "mode must not be null");
        learningLanguage = learningLanguage == null ? TargetLanguage.JA : learningLanguage;
        scope = scope == null ? CardScope.ALL_ACTIVE : scope;
        direction = direction == null ? PromptDirection.TERM_TO_MEANING : direction;
    }
}
