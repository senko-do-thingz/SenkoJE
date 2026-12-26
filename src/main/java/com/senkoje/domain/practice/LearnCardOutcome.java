package com.senkoje.domain.practice;

import com.senkoje.domain.model.ReviewRating;
import java.util.Objects;
import java.util.Optional;

/**
 * Kết quả tổng hợp theo từng thẻ sau khi chạy qua vòng Learn, kèm logic tính điểm bàn giao FSRS-6
 * tất định theo Hợp đồng 2.
 *
 * @param card thẻ học tập tương ứng
 * @param initialStage giai đoạn ban đầu của thẻ khi bắt đầu vòng (0, 1 hoặc 2)
 * @param currentStage giai đoạn hiện tại của thẻ (0, 1 hoặc 2)
 * @param stage2CompletedInRound true nếu thẻ đã hoàn tất bước hồi tưởng Giai đoạn 2 trong chính vòng này
 * @param stage2StepType loại bước đã dùng ở Giai đoạn 2 (null nếu chưa thực hiện)
 * @param stage1Required true nếu thẻ phải đi qua Giai đoạn 1 (trắc nghiệm) trong vòng này
 * @param stage1FirstAttemptCorrect kết quả lần thử đầu tiên của Giai đoạn 1 (null nếu không trải qua)
 * @param stage2FirstAttemptCorrect kết quả lần thử đầu tiên của Giai đoạn 2 (null nếu chưa thực hiện)
 * @param stage2OverriddenOnFirstAttempt true nếu người học bấm ghi đè ngay sau lần sai đầu tiên ở Giai đoạn 2
 * @param stage2NearMatch true nếu đáp án Giai đoạn 2 được chấp nhận dạng gần đúng (NEAR_MATCH)
 * @param usedHint true nếu người học đã sử dụng gợi ý cho thẻ này trong vòng
 * @param usedOverride true nếu người học đã sử dụng chức năng ghi đè "Tôi trả lời đúng"
 * @param totalAttempts tổng số lượt trả lời cho thẻ trong vòng
 * @param totalCorrect tổng số lượt trả lời đúng (hoặc được ghi đè đúng) cho thẻ trong vòng
 */
public record LearnCardOutcome(
        PracticeCard card,
        int initialStage,
        int currentStage,
        boolean stage2CompletedInRound,
        LearnStepType stage2StepType,
        boolean stage1Required,
        Boolean stage1FirstAttemptCorrect,
        Boolean stage2FirstAttemptCorrect,
        boolean stage2OverriddenOnFirstAttempt,
        boolean stage2NearMatch,
        boolean usedHint,
        boolean usedOverride,
        int totalAttempts,
        int totalCorrect
) {

    /**
     * Đảm bảo thẻ học tập không bị null.
     */
    public LearnCardOutcome {
        Objects.requireNonNull(card, "card must not be null");
    }

    /**
     * Tính mức đánh giá đề xuất để bàn giao sang FSRS-6 theo đúng Hợp đồng 2:
     * không bao giờ xếp hạng thẻ mới chỉ qua trắc nghiệm; trả về AGAIN nếu sai ngay lần đầu ở Giai đoạn 2;
     * giới hạn tối đa HARD cho thẻ GRAMMAR dùng SELF_CHECK, hoặc thẻ dùng gợi ý / gần đúng / ghi đè /
     * phải làm lại Giai đoạn 1; trả về GOOD khi vượt qua sạch lần đầu ở cả hai giai đoạn.
     *
     * @return {@link Optional} chứa {@link ReviewRating} nếu đủ điều kiện bàn giao, ngược lại rỗng
     */
    public Optional<ReviewRating> suggestedFsrsRating() {
        // Không bao giờ tạo đánh giá FSRS-6 cho thẻ chưa hoàn thành bước hồi tưởng Giai đoạn 2 trong vòng này
        if (!stage2CompletedInRound || stage2FirstAttemptCorrect == null) {
            return Optional.empty();
        }

        // Sai lần đầu ở bước hồi tưởng chủ động hoặc tự kiểm tra ngữ pháp (không phải ghi đè ngay lần đầu) -> AGAIN
        if (!stage2FirstAttemptCorrect && !stage2OverriddenOnFirstAttempt) {
            return Optional.of(ReviewRating.AGAIN);
        }

        // Thẻ ngữ pháp đánh giá qua SELF_CHECK luôn bị giới hạn tối đa ở mức HARD theo Hợp đồng 2
        if (stage2StepType == LearnStepType.SELF_CHECK) {
            return Optional.of(ReviewRating.HARD);
        }

        // Các trường hợp cần hỗ trợ hoặc sai ở Giai đoạn 1 đều hạ xuống mức HARD
        boolean missedStage1 = stage1Required && Boolean.FALSE.equals(stage1FirstAttemptCorrect);
        if (usedHint || stage2NearMatch || usedOverride || missedStage1) {
            return Optional.of(ReviewRating.HARD);
        }

        return Optional.of(ReviewRating.GOOD);
    }
}
