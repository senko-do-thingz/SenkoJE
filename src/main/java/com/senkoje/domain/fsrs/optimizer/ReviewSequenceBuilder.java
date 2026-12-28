package com.senkoje.domain.fsrs.optimizer;

import com.senkoje.domain.fsrs.FsrsMath;
import com.senkoje.domain.fsrs.FsrsParameters;
import com.senkoje.domain.model.CardState;
import com.senkoje.domain.model.ReviewRating;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Bộ dựng chuỗi lịch sử ôn tập theo từng thẻ để chuẩn bị dữ liệu huấn luyện cho bộ tối ưu FSRS-6.
 *
 * <p>Bộ dựng thực hiện tuần tự các bước:
 * <ol>
 *   <li>Gom nhóm các lượt ôn tập theo {@code cardId} theo thứ tự tất định.</li>
 *   <li>Sắp xếp từng thẻ tăng dần theo mốc thời gian {@code reviewedAt}.</li>
 *   <li>Loại bỏ các thẻ có lịch sử không đầy đủ (lượt đầu tiên không xuất phát từ trạng thái {@link CardState#NEW}
 *       hoặc xuất hiện thêm trạng thái {@link CardState#NEW} ở các lượt về sau).</li>
 *   <li>Tính lại số ngày trôi qua {@code deltaDays} bằng {@link FsrsMath#elapsedDays} trực tiếp từ mốc thời gian,
 *       giữ nguyên các lượt ôn trong cùng ngày ({@code deltaDays < 1.0}) để mô hình hóa bằng công thức ngắn hạn FSRS-6.</li>
 *   <li>Sinh các mẫu huấn luyện {@code (historyPrefix, deltaDays, actualRecall)} cho mọi lượt ôn sau lượt đầu tiên.</li>
 * </ol>
 */
public final class ReviewSequenceBuilder {

    // Dùng FsrsMath mặc định chỉ để tái sử dụng phép tính elapsedDays độc lập với trọng số
    private static final FsrsMath ELAPSED_TIME_CALCULATOR = new FsrsMath(FsrsParameters.defaults());

    private static final Comparator<ReviewHistoryItem> CHRONOLOGICAL_ORDER = Comparator
            .comparing(ReviewHistoryItem::reviewedAt)
            // Khi trùng chính xác mốc thời gian, ưu tiên bản ghi bắt đầu từ thẻ NEW đứng trước
            .thenComparingInt(item -> item.previousState() == CardState.NEW ? 0 : 1);

    /**
     * Xây dựng tập dữ liệu hoàn chỉnh gồm danh sách chuỗi theo thẻ và danh sách mẫu huấn luyện mở rộng.
     *
     * @param items tập hợp các lượt ôn tập lịch sử đầu vào
     * @return tập dữ liệu bất biến sẵn sàng cho đánh giá mất mát và tối ưu hóa
     */
    public Dataset buildDataset(Collection<ReviewHistoryItem> items) {
        Objects.requireNonNull(items, "items must not be null");
        if (items.isEmpty()) {
            return new Dataset(List.of(), List.of(), 0, 0);
        }

        // Dùng TreeMap theo cardId để thứ tự duyệt các thẻ luôn tất định bất kể thứ tự đầu vào
        Map<Long, List<ReviewHistoryItem>> groupedByCard = new TreeMap<>();
        for (ReviewHistoryItem item : items) {
            if (item == null) {
                throw new IllegalArgumentException("items must not contain null elements");
            }
            groupedByCard.computeIfAbsent(item.cardId(), ignored -> new ArrayList<>()).add(item);
        }

        List<CardReviewSequence> sequences = new ArrayList<>();
        List<TrainingSample> samples = new ArrayList<>();
        int droppedIncomplete = 0;
        int droppedSingleReview = 0;

        for (Map.Entry<Long, List<ReviewHistoryItem>> entry : groupedByCard.entrySet()) {
            long cardId = entry.getKey();
            List<ReviewHistoryItem> cardItems = entry.getValue();
            cardItems.sort(CHRONOLOGICAL_ORDER);

            if (!hasCompleteHistory(cardItems)) {
                droppedIncomplete++;
                continue;
            }
            if (cardItems.size() < 2) {
                droppedSingleReview++;
                continue;
            }

            List<HistoryStep> steps = new ArrayList<>(cardItems.size());
            ReviewHistoryItem first = cardItems.getFirst();
            steps.add(new HistoryStep(0.0, first.rating()));

            for (int i = 1; i < cardItems.size(); i++) {
                ReviewHistoryItem previous = cardItems.get(i - 1);
                ReviewHistoryItem current = cardItems.get(i);
                double deltaDays = ELAPSED_TIME_CALCULATOR.elapsedDays(previous.reviewedAt(), current.reviewedAt());
                steps.add(new HistoryStep(deltaDays, current.rating()));
            }

            CardReviewSequence sequence = new CardReviewSequence(cardId, steps);
            sequences.add(sequence);
            samples.addAll(sequence.toTrainingSamples());
        }

        return new Dataset(sequences, samples, droppedIncomplete, droppedSingleReview);
    }

    /**
     * Xây dựng trực tiếp danh sách mẫu huấn luyện cho mọi lượt ôn tập sau lượt đầu tiên của từng thẻ hợp lệ.
     *
     * @param items tập hợp các lượt ôn tập lịch sử đầu vào
     * @return danh sách mẫu huấn luyện bất biến
     */
    public List<TrainingSample> buildSamples(Collection<ReviewHistoryItem> items) {
        return buildDataset(items).samples();
    }

    /**
     * Xây dựng trực tiếp danh sách chuỗi ôn tập theo từng thẻ hợp lệ để phục vụ đánh giá tuyến tính O(L).
     *
     * @param items tập hợp các lượt ôn tập lịch sử đầu vào
     * @return danh sách chuỗi ôn tập theo thẻ bất biến
     */
    public List<CardReviewSequence> buildSequences(Collection<ReviewHistoryItem> items) {
        return buildDataset(items).sequences();
    }

    private boolean hasCompleteHistory(List<ReviewHistoryItem> sortedCardItems) {
        ReviewHistoryItem first = sortedCardItems.getFirst();
        // Nếu biết trạng thái trước lượt đầu tiên và nó không phải NEW thì lịch sử bị cắt cụt
        if (first.previousState() != null && first.previousState() != CardState.NEW) {
            return false;
        }
        // Nếu xuất hiện một lượt NEW ở giữa chuỗi thì lịch sử của thẻ không liên tục từ lần học đầu tiên
        for (int i = 1; i < sortedCardItems.size(); i++) {
            if (sortedCardItems.get(i).previousState() == CardState.NEW) {
                return false;
            }
        }
        return true;
    }

    /**
     * Một bước trong chuỗi lịch sử ôn tập của một thẻ.
     *
     * @param elapsedDays số ngày thực tế đã trôi qua kể từ lượt ôn trước đó (bằng 0.0 ở lượt đầu tiên)
     * @param rating mức đánh giá tại bước này
     */
    public record HistoryStep(double elapsedDays, ReviewRating rating) {

        /**
         * Kiểm tra tính hợp lệ của số ngày trôi qua và mức đánh giá.
         */
        public HistoryStep {
            if (!Double.isFinite(elapsedDays) || elapsedDays < 0.0) {
                throw new IllegalArgumentException("elapsedDays must be finite and non-negative");
            }
            Objects.requireNonNull(rating, "rating must not be null");
        }

        /**
         * Cho biết bước ôn tập này có diễn ra trong cùng một ngày (dưới 1.0 ngày) hay không.
         *
         * @return true nếu elapsedDays nhỏ hơn 1.0 ngày
         */
        public boolean isSameDay() {
            return elapsedDays < 1.0;
        }
    }

    /**
     * Một mẫu huấn luyện đầy đủ gồm tiền tố lịch sử, khoảng thời gian chờ và kết quả nhớ lại nhị phân (0 hoặc 1).
     *
     * @param cardId mã thẻ chứa mẫu huấn luyện
     * @param historyPrefix chuỗi các lượt ôn trước thời điểm cần dự đoán (không rỗng)
     * @param deltaDays số ngày thực tế trôi qua từ lượt cuối của tiền tố đến lượt hiện tại
     * @param actualRecall nhãn thực tế: 1 nếu nhớ lại (Hard/Good/Easy), 0 nếu quên (Again)
     */
    public record TrainingSample(
            long cardId,
            List<HistoryStep> historyPrefix,
            double deltaDays,
            int actualRecall
    ) {

        /**
         * Kiểm tra bất biến và sao chép bất biến danh sách tiền tố lịch sử.
         */
        public TrainingSample {
            Objects.requireNonNull(historyPrefix, "historyPrefix must not be null");
            if (historyPrefix.isEmpty()) {
                throw new IllegalArgumentException("historyPrefix must not be empty");
            }
            if (!Double.isFinite(deltaDays) || deltaDays < 0.0) {
                throw new IllegalArgumentException("deltaDays must be finite and non-negative");
            }
            if (actualRecall != 0 && actualRecall != 1) {
                throw new IllegalArgumentException("actualRecall must be 0 or 1");
            }
            historyPrefix = List.copyOf(historyPrefix);
        }

        /**
         * Cho biết mẫu này có phải lượt ôn trong cùng ngày (deltaDays < 1.0) hay không.
         *
         * @return true nếu khoảng thời gian nhỏ hơn 1.0 ngày
         */
        public boolean isSameDay() {
            return deltaDays < 1.0;
        }
    }

    /**
     * Chuỗi lịch sử ôn tập đầy đủ và đã sắp xếp của một thẻ hợp lệ (có ít nhất 2 lượt ôn).
     *
     * @param cardId mã định danh thẻ
     * @param steps danh sách các bước ôn tập bất biến theo thứ tự thời gian
     */
    public record CardReviewSequence(long cardId, List<HistoryStep> steps) {

        /**
         * Kiểm tra thẻ có tối thiểu 2 bước ôn tập và lưu bản sao bất biến.
         */
        public CardReviewSequence {
            Objects.requireNonNull(steps, "steps must not be null");
            if (steps.size() < 2) {
                throw new IllegalArgumentException("CardReviewSequence requires at least 2 review steps");
            }
            steps = List.copyOf(steps);
        }

        /**
         * Trả về số mẫu huấn luyện sinh ra từ thẻ này (tất cả các lượt sau lượt đầu tiên).
         *
         * @return số mẫu huấn luyện bằng steps.size() - 1
         */
        public int trainingSampleCount() {
            return steps.size() - 1;
        }

        /**
         * Mở rộng chuỗi thẻ thành danh sách mẫu huấn luyện tường minh gồm tiền tố lịch sử cho từng lượt.
         *
         * @return danh sách mẫu huấn luyện bất biến của thẻ
         */
        public List<TrainingSample> toTrainingSamples() {
            List<TrainingSample> samples = new ArrayList<>(steps.size() - 1);
            for (int i = 1; i < steps.size(); i++) {
                HistoryStep target = steps.get(i);
                int recall = target.rating() == ReviewRating.AGAIN ? 0 : 1;
                samples.add(new TrainingSample(
                        cardId,
                        steps.subList(0, i),
                        target.elapsedDays(),
                        recall
                ));
            }
            return List.copyOf(samples);
        }
    }

    /**
     * Kết quả chuẩn hóa dữ liệu huấn luyện gồm các chuỗi thẻ hợp lệ, các mẫu huấn luyện và thống kê thẻ bị loại.
     *
     * @param sequences danh sách chuỗi ôn tập hợp lệ theo từng thẻ
     * @param samples danh sách mẫu huấn luyện tương ứng với mọi lượt ôn sau lượt đầu tiên
     * @param droppedIncompleteCardCount số thẻ bị loại do lịch sử không đầy đủ
     * @param droppedSingleReviewCardCount số thẻ bị loại do chỉ có đúng 1 lượt ôn
     */
    public record Dataset(
            List<CardReviewSequence> sequences,
            List<TrainingSample> samples,
            int droppedIncompleteCardCount,
            int droppedSingleReviewCardCount
    ) {

        /**
         * Bảo vệ tính bất biến cho các danh sách đầu ra.
         */
        public Dataset {
            sequences = List.copyOf(Objects.requireNonNull(sequences, "sequences must not be null"));
            samples = List.copyOf(Objects.requireNonNull(samples, "samples must not be null"));
        }

        /**
         * Trả về số thẻ hợp lệ có ít nhất 1 mẫu huấn luyện.
         *
         * @return số thẻ hợp lệ
         */
        public int cardCount() {
            return sequences.size();
        }

        /**
         * Trả về tổng số lượt ôn huấn luyện (các lượt sau lượt đầu tiên của từng thẻ hợp lệ).
         *
         * @return tổng số mẫu huấn luyện
         */
        public int reviewCount() {
            return samples.size();
        }
    }
}
