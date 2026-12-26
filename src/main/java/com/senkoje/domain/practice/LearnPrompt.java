package com.senkoje.domain.practice;

import java.util.List;
import java.util.Objects;

/**
 * Câu hỏi hiện tại mà {@link LearnRoundEngine} đưa ra cho người học trong vòng Learn.
 *
 * @param card thẻ học tập đang được hỏi
 * @param currentStage giai đoạn hiện tại của thẻ trước khi trả lời (0 hoặc 1)
 * @param stepType loại bước trả lời (trắc nghiệm, gõ chữ, gõ cách đọc, nghe gõ hoặc tự kiểm tra ngữ pháp)
 * @param effectiveDirection chiều hỏi thực tế áp dụng cho câu hỏi này
 * @param promptText nội dung gợi ý hiển thị cho người học
 * @param choices danh sách phương án chọn (chỉ có phần tử khi stepType là MULTIPLE_CHOICE)
 * @param expectedAnswer đáp án chuẩn để đối chiếu và hiển thị phản hồi
 * @param clozePrompt dữ liệu điền khuyết ngữ cảnh nếu áp dụng (null nếu là câu hỏi thông thường)
 */
public record LearnPrompt(
        PracticeCard card,
        int currentStage,
        LearnStepType stepType,
        PromptDirection effectiveDirection,
        String promptText,
        List<String> choices,
        String expectedAnswer,
        ClozePrompt clozePrompt
) {

    /**
     * Đảm bảo các trường bắt buộc không null và danh sách phương án là bất biến.
     */
    public LearnPrompt {
        Objects.requireNonNull(card, "card must not be null");
        Objects.requireNonNull(stepType, "stepType must not be null");
        Objects.requireNonNull(effectiveDirection, "effectiveDirection must not be null");
        promptText = promptText == null ? "" : promptText;
        choices = choices == null ? List.of() : List.copyOf(choices);
        expectedAnswer = expectedAnswer == null ? "" : expectedAnswer;
    }

    /**
     * Kiểm tra câu hỏi hiện tại có đang sử dụng định dạng điền khuyết câu ví dụ hay không.
     *
     * @return true nếu có đính kèm {@link ClozePrompt}
     */
    public boolean isCloze() {
        return clozePrompt != null;
    }
}
