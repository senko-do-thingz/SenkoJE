package com.senkoje.domain.practice;

import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.ReviewRating;
import com.senkoje.domain.model.TargetLanguage;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Random;
import java.util.function.Supplier;

/**
 * Bộ máy điều phối vòng luyện tập thích ứng (Learn Mode) thuần miền.
 * Chia danh sách thẻ thành các vòng gọn (mặc định 7 thẻ/vòng), dẫn dắt từng thẻ qua
 * Giai đoạn 0 -> 1 (trắc nghiệm) rồi Giai đoạn 1 -> 2 (gõ chữ / cách đọc / nghe gõ / tự kiểm tra ngữ pháp),
 * đẩy lại các thẻ trả lời sai vào hàng đợi trong vòng và tính điểm bàn giao FSRS-6 theo Hợp đồng 2.
 */
public class LearnRoundEngine {

    private final List<List<PracticeCard>> rounds;
    private final List<PracticeCard> distractorPool;
    private final Map<Long, Integer> initialStages;
    private final LearnRoundConfig config;
    private final AnswerMatcher answerMatcher;
    private final DistractorSelector distractorSelector;
    private final ClozePromptBuilder clozePromptBuilder;
    private final Supplier<Optional<String>> fallbackDistractorSupplier;
    private final Random random;

    private int currentRoundIndex;
    private final Map<Long, CardRoundState> currentRoundStates = new LinkedHashMap<>();
    private final Deque<Long> queue = new ArrayDeque<>();
    private LearnPrompt cachedCurrentPrompt;
    private LastIncorrectRecord lastIncorrect;

    /**
     * Khởi tạo bộ máy Learn với cấu hình, bộ chấm đáp án, bộ chọn đáp án nhiễu và nguồn ngẫu nhiên xác định.
     *
     * @param sessionCards danh sách thẻ cần học trong phiên (thẻ suspended sẽ tự động bị loại)
     * @param distractorPool tập thẻ ứng viên cùng bộ để sinh đáp án nhiễu
     * @param initialStages bản đồ giai đoạn ban đầu theo cardId (0, 1 hoặc 2; có thể null hoặc rỗng)
     * @param config cấu hình vòng học (có thể null để dùng mặc định)
     * @param answerMatcher bộ chấm đáp án gõ tay (có thể null để tạo mới mặc định)
     * @param distractorSelector bộ chọn đáp án nhiễu (có thể null để tạo mới mặc định)
     * @param clozePromptBuilder bộ tạo câu điền khuyết (có thể null để tạo mới mặc định)
     * @param fallbackDistractorSupplier nguồn dự phòng cho thẻ VOCABULARY khi bộ thẻ nhỏ (có thể null)
     * @param random bộ sinh số ngẫu nhiên dùng xáo trộn phương án (có thể null để tạo mặc định)
     */
    public LearnRoundEngine(
            List<PracticeCard> sessionCards,
            List<PracticeCard> distractorPool,
            Map<Long, Integer> initialStages,
            LearnRoundConfig config,
            AnswerMatcher answerMatcher,
            DistractorSelector distractorSelector,
            ClozePromptBuilder clozePromptBuilder,
            Supplier<Optional<String>> fallbackDistractorSupplier,
            Random random
    ) {
        Objects.requireNonNull(sessionCards, "sessionCards must not be null");
        this.config = config == null ? LearnRoundConfig.defaults() : config;
        this.answerMatcher = answerMatcher == null ? new AnswerMatcher() : answerMatcher;
        this.distractorSelector = distractorSelector == null ? new DistractorSelector() : distractorSelector;
        this.clozePromptBuilder = clozePromptBuilder == null ? new ClozePromptBuilder() : clozePromptBuilder;
        this.fallbackDistractorSupplier = fallbackDistractorSupplier;
        this.random = random == null ? new Random() : random;
        this.initialStages = initialStages == null ? Map.of() : Map.copyOf(initialStages);

        List<PracticeCard> activeSessionCards = filterActiveCards(sessionCards);
        this.distractorPool = distractorPool == null
                ? List.copyOf(activeSessionCards)
                : List.copyOf(filterActiveCards(distractorPool));
        this.rounds = partitionIntoRounds(activeSessionCards, this.config.roundSize());
        this.currentRoundIndex = 0;

        if (!this.rounds.isEmpty()) {
            initializeRound(0);
        }
    }

    /**
     * Lấy câu hỏi hiện tại ở đầu hàng đợi của vòng đang diễn ra.
     * Lệnh gọi lặp lại khi chưa nộp đáp án sẽ trả về cùng một câu hỏi đã lưu đệm (không xáo trộn lại phương án).
     *
     * @return {@link Optional} chứa {@link LearnPrompt} hiện tại, hoặc rỗng nếu vòng đã hoàn tất
     */
    public Optional<LearnPrompt> currentPrompt() {
        if (queue.isEmpty()) {
            return Optional.empty();
        }
        if (cachedCurrentPrompt == null) {
            long cardId = queue.peekFirst();
            CardRoundState state = currentRoundStates.get(cardId);
            cachedCurrentPrompt = buildPromptForState(state);
        }
        return Optional.of(cachedCurrentPrompt);
    }

    /**
     * Ghi nhận người học đã mở gợi ý (Hint) cho thẻ ở đầu hàng đợi hiện tại.
     */
    public void markHintUsed() {
        if (queue.isEmpty()) {
            return;
        }
        CardRoundState state = currentRoundStates.get(queue.peekFirst());
        if (state != null) {
            state.usedHint = true;
        }
    }

    /**
     * Nộp phương án lựa chọn cho câu hỏi trắc nghiệm {@link LearnStepType#MULTIPLE_CHOICE}.
     *
     * @param selectedChoice nội dung phương án người học đã chọn
     * @return phản hồi chi tiết sau khi chấm
     */
    public LearnAnswerFeedback submitChoice(String selectedChoice) {
        LearnPrompt prompt = requireActivePrompt();
        if (prompt.stepType() != LearnStepType.MULTIPLE_CHOICE) {
            throw new IllegalStateException("Current prompt is not MULTIPLE_CHOICE: " + prompt.stepType());
        }
        boolean correct = selectedChoice != null
                && selectedChoice.trim().equals(prompt.expectedAnswer().trim());
        return processOutcome(prompt, correct, null, false);
    }

    /**
     * Nộp câu trả lời gõ tay cho các bước WRITTEN, READING_INPUT hoặc AUDIO_INPUT.
     *
     * @param userInput chuỗi người học đã gõ
     * @return phản hồi chi tiết kèm {@link AnswerMatchResult}
     */
    public LearnAnswerFeedback submitWrittenAnswer(String userInput) {
        LearnPrompt prompt = requireActivePrompt();
        if (prompt.stepType() != LearnStepType.WRITTEN
                && prompt.stepType() != LearnStepType.READING_INPUT
                && prompt.stepType() != LearnStepType.AUDIO_INPUT) {
            throw new IllegalStateException("Current prompt does not accept written input: " + prompt.stepType());
        }
        AnswerMatchResult matchResult = answerMatcher.match(
                prompt.card(),
                prompt.effectiveDirection(),
                userInput,
                config.matchOptions()
        );
        return processOutcome(prompt, matchResult.isAccepted(), matchResult, matchResult.isNearMatch());
    }

    /**
     * Nộp kết quả tự đánh giá cho bước {@link LearnStepType#SELF_CHECK} (áp dụng cho thẻ GRAMMAR).
     *
     * @param knewIt true nếu người học tự xác nhận đã nhớ cấu trúc và cách dùng
     * @return phản hồi chi tiết sau khi cập nhật trạng thái
     */
    public LearnAnswerFeedback submitSelfCheck(boolean knewIt) {
        LearnPrompt prompt = requireActivePrompt();
        if (prompt.stepType() != LearnStepType.SELF_CHECK) {
            throw new IllegalStateException("Current prompt is not SELF_CHECK: " + prompt.stepType());
        }
        return processOutcome(prompt, knewIt, null, false);
    }

    /**
     * Xử lý hành động "Bỏ qua / Không nhớ" bằng cách ghi nhận một lượt sai và đẩy thẻ về cuối hàng đợi.
     *
     * @return phản hồi ghi nhận thẻ được đẩy lại vào vòng
     */
    public LearnAnswerFeedback skipCurrent() {
        LearnPrompt prompt = requireActivePrompt();
        return processOutcome(prompt, false, null, false);
    }

    /**
     * Thực hiện chức năng ghi đè "Tôi trả lời đúng" cho lượt trả lời sai gần nhất vừa xảy ra.
     * Thẻ sẽ được thăng bậc ngay lập tức và gắn cờ {@code usedOverride = true} để tính điểm FSRS-6 thận trọng.
     *
     * @return phản hồi mới sau khi đã ghi đè trạng thái thẻ
     */
    public LearnAnswerFeedback overrideLastIncorrect() {
        if (lastIncorrect == null) {
            throw new IllegalStateException("No recent incorrect submission is available to override");
        }
        LastIncorrectRecord record = lastIncorrect;
        lastIncorrect = null;

        CardRoundState state = currentRoundStates.get(record.cardId());
        if (state == null) {
            throw new IllegalStateException("Card for override does not belong to current round");
        }

        int previousStage = state.currentStage;
        state.usedOverride = true;
        state.totalCorrect++;

        if (record.stageAtSubmission() == 0 && record.stepType() == LearnStepType.MULTIPLE_CHOICE) {
            state.currentStage = 1;
            // Thẻ đã nằm sẵn ở cuối hàng đợi từ lượt sai trước đó, chỉ cần chuyển sang Giai đoạn 1
        } else {
            state.currentStage = 2;
            state.stage2CompletedInRound = true;
            state.stage2StepType = record.stepType();
            if (record.attemptNumberInStage() == 1) {
                state.stage2OverriddenOnFirstAttempt = true;
            }
            // Xóa thẻ khỏi hàng đợi vì đã hoàn tất Giai đoạn 2 sau khi ghi đè
            queue.removeLastOccurrence(record.cardId());
        }

        // Xóa đệm câu hỏi nếu thẻ ở đầu hàng đợi vừa bị thay đổi trạng thái hoặc bị gỡ bỏ
        if (cachedCurrentPrompt != null && cachedCurrentPrompt.card().cardId() == record.cardId()) {
            cachedCurrentPrompt = null;
        }

        return new LearnAnswerFeedback(
                state.card.cardId(),
                record.stepType(),
                true,
                null,
                record.expectedAnswer(),
                previousStage,
                state.currentStage,
                false,
                queue.isEmpty()
        );
    }

    /**
     * Xây dựng bản tổng kết cho vòng hiện tại (có thể gọi khi kết thúc vòng hoặc khi thoát giữa chừng).
     *
     * @return bản tổng kết {@link LearnRoundSummary} kèm ánh xạ điểm bàn giao FSRS-6 theo Hợp đồng 2
     */
    public LearnRoundSummary buildRoundSummary() {
        List<LearnCardOutcome> outcomes = new ArrayList<>(currentRoundStates.size());
        Map<Long, ReviewRating> handoffRatings = new LinkedHashMap<>();
        int mastered = 0;
        int totalAttempts = 0;
        int totalCorrect = 0;

        for (CardRoundState state : currentRoundStates.values()) {
            LearnCardOutcome outcome = state.toOutcome();
            outcomes.add(outcome);
            if (state.currentStage >= 2) {
                mastered++;
            }
            totalAttempts += state.totalAttempts;
            totalCorrect += state.totalCorrect;
            outcome.suggestedFsrsRating().ifPresent(rating -> handoffRatings.put(state.card.cardId(), rating));
        }

        double accuracy = totalAttempts == 0 ? 0.0 : (totalCorrect * 100.0) / totalAttempts;
        return new LearnRoundSummary(
                currentRoundIndex,
                rounds.size(),
                currentRoundStates.size(),
                mastered,
                totalAttempts,
                totalCorrect,
                accuracy,
                outcomes,
                handoffRatings
        );
    }

    /**
     * Kiểm tra vòng hiện tại đã hoàn tất toàn bộ thẻ hay chưa.
     *
     * @return true nếu hàng đợi vòng hiện tại đã rỗng
     */
    public boolean isRoundComplete() {
        return queue.isEmpty();
    }

    /**
     * Kiểm tra còn vòng tiếp theo sau vòng hiện tại hay không.
     *
     * @return true nếu còn ít nhất một vòng phía sau
     */
    public boolean hasNextRound() {
        return !rounds.isEmpty() && currentRoundIndex + 1 < rounds.size();
    }

    /**
     * Chuyển sang vòng luyện tập kế tiếp sau khi vòng hiện tại đã hoàn thành.
     *
     * @return true nếu đã chuyển sang vòng mới thành công, false nếu đã hết vòng
     */
    public boolean advanceToNextRound() {
        if (!hasNextRound()) {
            return false;
        }
        currentRoundIndex++;
        initializeRound(currentRoundIndex);
        return true;
    }

    /**
     * Kiểm tra toàn bộ phiên Learn (mọi vòng) đã hoàn thành hay chưa.
     *
     * @return true nếu vòng hiện tại đã xong và không còn vòng kế tiếp
     */
    public boolean isSessionComplete() {
        return isRoundComplete() && !hasNextRound();
    }

    /**
     * Trả về chỉ số vòng hiện tại (bắt đầu từ 0).
     *
     * @return chỉ số vòng hiện tại
     */
    public int getCurrentRoundIndex() {
        return currentRoundIndex;
    }

    /**
     * Trả về tổng số vòng đã được chia cho phiên hiện tại.
     *
     * @return tổng số vòng
     */
    public int getTotalRounds() {
        return rounds.size();
    }

    /**
     * Trả về tổng số thẻ có trong vòng hiện tại.
     *
     * @return số thẻ trong vòng hiện tại
     */
    public int getRoundCardCount() {
        return currentRoundStates.size();
    }

    /**
     * Đếm số thẻ đang ở Giai đoạn 0 (chưa quen) trong vòng hiện tại.
     *
     * @return số thẻ ở Giai đoạn 0
     */
    public int getUnseenCountInRound() {
        return countStageInRound(0);
    }

    /**
     * Đếm số thẻ đang ở Giai đoạn 1 (đã quen qua trắc nghiệm) trong vòng hiện tại.
     *
     * @return số thẻ ở Giai đoạn 1
     */
    public int getFamiliarCountInRound() {
        return countStageInRound(1);
    }

    /**
     * Đếm số thẻ đã đạt Giai đoạn 2 (hoàn tất trong vòng) của vòng hiện tại.
     *
     * @return số thẻ ở Giai đoạn 2
     */
    public int getMasteredCountInRound() {
        return countStageInRound(2);
    }

    private int countStageInRound(int stage) {
        int count = 0;
        for (CardRoundState state : currentRoundStates.values()) {
            if (state.currentStage == stage) {
                count++;
            }
        }
        return count;
    }

    private LearnAnswerFeedback processOutcome(
            LearnPrompt prompt,
            boolean correct,
            AnswerMatchResult matchResult,
            boolean nearMatch
    ) {
        long cardId = queue.removeFirst();
        cachedCurrentPrompt = null;
        CardRoundState state = currentRoundStates.get(cardId);

        int previousStage = state.currentStage;
        state.totalAttempts++;

        boolean isStage1Mcq = prompt.stepType() == LearnStepType.MULTIPLE_CHOICE;
        int attemptNumberInStage;

        if (isStage1Mcq) {
            state.stage1Required = true;
            state.stage1Attempts++;
            attemptNumberInStage = state.stage1Attempts;
            if (state.stage1FirstAttemptCorrect == null) {
                state.stage1FirstAttemptCorrect = correct;
            }
        } else {
            state.stage2StepType = prompt.stepType();
            state.stage2Attempts++;
            attemptNumberInStage = state.stage2Attempts;
            if (state.stage2FirstAttemptCorrect == null) {
                state.stage2FirstAttemptCorrect = correct;
            }
            if (nearMatch) {
                state.stage2NearMatch = true;
            }
        }

        boolean requeued;
        if (correct) {
            state.totalCorrect++;
            lastIncorrect = null;
            if (isStage1Mcq) {
                state.currentStage = 1;
                // Sau khi qua Giai đoạn 1 (MCQ), đưa thẻ về cuối hàng đợi để ôn tiếp Giai đoạn 2
                queue.addLast(cardId);
                requeued = false;
            } else {
                state.currentStage = 2;
                state.stage2CompletedInRound = true;
                requeued = false;
            }
        } else {
            // Trả lời sai: giữ nguyên giai đoạn và đẩy lại cuối hàng đợi của vòng hiện tại
            queue.addLast(cardId);
            requeued = true;
            lastIncorrect = new LastIncorrectRecord(
                    cardId,
                    previousStage,
                    prompt.stepType(),
                    prompt.expectedAnswer(),
                    attemptNumberInStage
            );
        }

        return new LearnAnswerFeedback(
                cardId,
                prompt.stepType(),
                correct,
                matchResult,
                prompt.expectedAnswer(),
                previousStage,
                state.currentStage,
                requeued,
                queue.isEmpty()
        );
    }

    private LearnPrompt buildPromptForState(CardRoundState state) {
        PracticeCard card = state.card;
        PromptDirection baseDirection = resolveEffectiveDirection(card, config.direction());

        if (state.currentStage == 0) {
            // Giai đoạn 0 -> 1 ưu tiên trắc nghiệm nếu có ít nhất 2 phương án phân biệt
            PromptDirection mcqDirection = baseDirection == PromptDirection.AUDIO_TO_TERM
                    ? PromptDirection.MEANING_TO_TERM
                    : baseDirection;
            List<String> options = distractorSelector.buildShuffledOptions(
                    card,
                    distractorPool,
                    mcqDirection,
                    fallbackDistractorSupplier,
                    random
            );
            if (options.size() >= 2) {
                String expected = DistractorSelector.extractCorrectAnswerText(card, mcqDirection);
                String promptText = extractPromptText(card, mcqDirection);
                return new LearnPrompt(
                        card,
                        0,
                        LearnStepType.MULTIPLE_CHOICE,
                        mcqDirection,
                        promptText,
                        options,
                        expected,
                        null
                );
            }
            // Nếu bộ thẻ quá nhỏ không thể tạo tối thiểu 2 lựa chọn (ví dụ bộ 1 thẻ GRAMMAR), chuyển thẳng sang Giai đoạn 2
        }

        // Giai đoạn 1 -> 2: định tuyến thẻ GRAMMAR sang SELF_CHECK thay vì bắt gõ công thức thô (Hợp đồng 6)
        if (card.cardType() == CardType.GRAMMAR) {
            String expected = DistractorSelector.extractCorrectAnswerText(card, baseDirection);
            String promptText = extractPromptText(card, baseDirection);
            return new LearnPrompt(
                    card,
                    state.currentStage,
                    LearnStepType.SELF_CHECK,
                    baseDirection,
                    promptText,
                    List.of(),
                    expected,
                    null
            );
        }

        if (baseDirection == PromptDirection.TERM_TO_READING) {
            String expected = DistractorSelector.extractCorrectAnswerText(card, PromptDirection.TERM_TO_READING);
            return new LearnPrompt(
                    card,
                    state.currentStage,
                    LearnStepType.READING_INPUT,
                    PromptDirection.TERM_TO_READING,
                    card.term(),
                    List.of(),
                    expected,
                    null
            );
        }

        if (baseDirection == PromptDirection.AUDIO_TO_TERM) {
            return new LearnPrompt(
                    card,
                    state.currentStage,
                    LearnStepType.AUDIO_INPUT,
                    PromptDirection.AUDIO_TO_TERM,
                    card.term(),
                    List.of(),
                    card.term(),
                    null
            );
        }

        // Hỗ trợ bài điền khuyết ngữ cảnh Cloze cho VOCABULARY / PHRASE khi được bật và có ví dụ nguyên văn
        if (config.enableCloze()) {
            Optional<ClozePrompt> cloze = clozePromptBuilder.build(card);
            if (cloze.isPresent()) {
                ClozePrompt clozePrompt = cloze.get();
                return new LearnPrompt(
                        card,
                        state.currentStage,
                        LearnStepType.WRITTEN,
                        PromptDirection.MEANING_TO_TERM,
                        clozePrompt.maskedSentence(),
                        List.of(),
                        clozePrompt.expectedAnswer(),
                        clozePrompt
                );
            }
        }

        String expected = DistractorSelector.extractCorrectAnswerText(card, baseDirection);
        String promptText = extractPromptText(card, baseDirection);
        return new LearnPrompt(
                card,
                state.currentStage,
                LearnStepType.WRITTEN,
                baseDirection,
                promptText,
                List.of(),
                expected,
                null
        );
    }

    private void initializeRound(int roundIndex) {
        currentRoundStates.clear();
        queue.clear();
        cachedCurrentPrompt = null;
        lastIncorrect = null;

        List<PracticeCard> roundCards = rounds.get(roundIndex);
        for (PracticeCard card : roundCards) {
            int rawStage = initialStages.getOrDefault(card.cardId(), 0);
            int clampedStage = Math.max(0, Math.min(2, rawStage));
            CardRoundState state = new CardRoundState(card, clampedStage);
            currentRoundStates.put(card.cardId(), state);
            if (clampedStage < 2) {
                queue.addLast(card.cardId());
            }
        }
    }

    private LearnPrompt requireActivePrompt() {
        return currentPrompt().orElseThrow(
                () -> new IllegalStateException("Current Learn round has no active prompt remaining")
        );
    }

    private static PromptDirection resolveEffectiveDirection(PracticeCard card, PromptDirection configured) {
        if (configured == PromptDirection.DICTIONARY_TO_FORM
                || configured == PromptDirection.AUDIO_TO_SENTENCE
                || configured == PromptDirection.AUDIO_TO_MEANING) {
            return PromptDirection.TERM_TO_MEANING;
        }
        if (configured == PromptDirection.TERM_TO_READING && card.targetLanguage() != TargetLanguage.JA) {
            return PromptDirection.TERM_TO_MEANING;
        }
        return configured;
    }

    private static String extractPromptText(PracticeCard card, PromptDirection effectiveDirection) {
        return switch (effectiveDirection) {
            case TERM_TO_MEANING, TERM_TO_READING, AUDIO_TO_TERM,
                    DICTIONARY_TO_FORM, AUDIO_TO_SENTENCE, AUDIO_TO_MEANING -> card.term();
            case MEANING_TO_TERM -> card.meaning();
        };
    }

    private static List<PracticeCard> filterActiveCards(List<PracticeCard> cards) {
        List<PracticeCard> active = new ArrayList<>();
        for (PracticeCard card : cards) {
            if (card != null && !card.suspended()) {
                active.add(card);
            }
        }
        return active;
    }

    private static List<List<PracticeCard>> partitionIntoRounds(List<PracticeCard> cards, int roundSize) {
        if (cards.isEmpty()) {
            return List.of();
        }
        List<List<PracticeCard>> partitioned = new ArrayList<>();
        for (int start = 0; start < cards.size(); start += roundSize) {
            int end = Math.min(start + roundSize, cards.size());
            partitioned.add(List.copyOf(cards.subList(start, end)));
        }
        return List.copyOf(partitioned);
    }

    private static final class CardRoundState {
        final PracticeCard card;
        final int initialStage;
        int currentStage;
        boolean stage2CompletedInRound;
        LearnStepType stage2StepType;
        boolean stage1Required;
        int stage1Attempts;
        Boolean stage1FirstAttemptCorrect;
        int stage2Attempts;
        Boolean stage2FirstAttemptCorrect;
        boolean stage2OverriddenOnFirstAttempt;
        boolean stage2NearMatch;
        boolean usedHint;
        boolean usedOverride;
        int totalAttempts;
        int totalCorrect;

        CardRoundState(PracticeCard card, int initialStage) {
            this.card = card;
            this.initialStage = initialStage;
            this.currentStage = initialStage;
        }

        LearnCardOutcome toOutcome() {
            return new LearnCardOutcome(
                    card,
                    initialStage,
                    currentStage,
                    stage2CompletedInRound,
                    stage2StepType,
                    stage1Required,
                    stage1FirstAttemptCorrect,
                    stage2FirstAttemptCorrect,
                    stage2OverriddenOnFirstAttempt,
                    stage2NearMatch,
                    usedHint,
                    usedOverride,
                    totalAttempts,
                    totalCorrect
            );
        }
    }

    private record LastIncorrectRecord(
            long cardId,
            int stageAtSubmission,
            LearnStepType stepType,
            String expectedAnswer,
            int attemptNumberInStage
    ) {
    }
}
