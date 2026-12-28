package com.senkoje.domain.model;

/**
 * Cấu hình thuật toán lập lịch FSRS-6, giới hạn học hằng ngày và phát hiện thẻ khó nhớ cho từng bộ thẻ.
 *
 * @param deckId mã định danh bộ thẻ sở hữu cấu hình
 * @param desiredRetention xác suất ghi nhớ mục tiêu
 * @param maximumInterval khoảng cách ôn tập tối đa tính theo ngày
 * @param newCardsPerDay số thẻ mới tối đa mỗi ngày
 * @param maximumReviewsPerDay số lượt ôn tập tối đa mỗi ngày
 * @param learningSteps chuỗi cấu hình các bước học ngắn hạn (ví dụ "1m,10m")
 * @param relearningSteps chuỗi cấu hình các bước học lại sau khi quên (ví dụ "10m")
 * @param enableFuzzing bật hoặc tắt độ nhiễu phân tán ngày ôn tập
 * @param leechThreshold ngưỡng số lần quên kích hoạt thẻ khó nhớ (0 để tắt, từ 0 đến 99)
 * @param leechAction hành động áp dụng khi thẻ đạt ngưỡng khó nhớ (TAG_ONLY hoặc SUSPEND)
 */
public record DeckSettings(
        Long deckId,
        double desiredRetention,
        int maximumInterval,
        int newCardsPerDay,
        int maximumReviewsPerDay,
        String learningSteps,
        String relearningSteps,
        boolean enableFuzzing,
        int leechThreshold,
        LeechAction leechAction
) {

    public static final double DEFAULT_DESIRED_RETENTION = 0.90;
    public static final int DEFAULT_MAXIMUM_INTERVAL = 36500;
    public static final int DEFAULT_NEW_CARDS_PER_DAY = 20;
    public static final int DEFAULT_MAXIMUM_REVIEWS_PER_DAY = 200;
    public static final String DEFAULT_LEARNING_STEPS = "1m,10m";
    public static final String DEFAULT_RELEARNING_STEPS = "10m";
    public static final boolean DEFAULT_ENABLE_FUZZING = true;
    public static final int DEFAULT_LEECH_THRESHOLD = 8;
    public static final LeechAction DEFAULT_LEECH_ACTION = LeechAction.TAG_ONLY;
    public static final int MIN_LEECH_THRESHOLD = 0;
    public static final int MAX_LEECH_THRESHOLD = 99;

    /**
     * Hàm khởi tạo tương thích ngược với cấu hình thẻ khó nhớ mặc định (ngưỡng 8, chỉ gắn cờ).
     */
    public DeckSettings(
            Long deckId,
            double desiredRetention,
            int maximumInterval,
            int newCardsPerDay,
            int maximumReviewsPerDay,
            String learningSteps,
            String relearningSteps,
            boolean enableFuzzing
    ) {
        this(
                deckId,
                desiredRetention,
                maximumInterval,
                newCardsPerDay,
                maximumReviewsPerDay,
                learningSteps,
                relearningSteps,
                enableFuzzing,
                DEFAULT_LEECH_THRESHOLD,
                DEFAULT_LEECH_ACTION
        );
    }

    /**
     * Khởi tạo bộ cấu hình mặc định an toàn cho một bộ thẻ mới.
     *
     * @param deckId mã bộ thẻ tương ứng (có thể null trước khi lưu)
     * @return cấu hình DeckSettings mặc định
     */
    public static DeckSettings defaults(Long deckId) {
        return new DeckSettings(
                deckId,
                DEFAULT_DESIRED_RETENTION,
                DEFAULT_MAXIMUM_INTERVAL,
                DEFAULT_NEW_CARDS_PER_DAY,
                DEFAULT_MAXIMUM_REVIEWS_PER_DAY,
                DEFAULT_LEARNING_STEPS,
                DEFAULT_RELEARNING_STEPS,
                DEFAULT_ENABLE_FUZZING,
                DEFAULT_LEECH_THRESHOLD,
                DEFAULT_LEECH_ACTION
        );
    }
}
