package com.senkoje.domain.practice;

import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.TargetLanguage;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Bộ sinh đề kiểm tra thuần miền cho chế độ Test Mode.
 * Hỗ trợ cấu hình số lượng câu hỏi và đủ 4 dạng (MULTIPLE_CHOICE, WRITTEN, TRUE_FALSE, MATCHING),
 * chiều hỏi cách đọc tiếng Nhật (TERM_TO_READING), điền khuyết câu ví dụ nguyên văn (Cloze),
 * đồng thời bảo vệ nghiêm ngặt Hợp đồng 6 bằng cách không bao giờ ép thẻ GRAMMAR sang dạng gõ công thức WRITTEN.
 */
public class TestGenerator {

    private static final int MAX_MATCHING_PAIRS_PER_BLOCK = 5;

    private static final List<TestQuestionType> NON_MATCHING_ORDER = List.of(
            TestQuestionType.WRITTEN,
            TestQuestionType.MULTIPLE_CHOICE,
            TestQuestionType.TRUE_FALSE
    );

    private final DistractorSelector distractorSelector;
    private final ClozePromptBuilder clozePromptBuilder;

    /**
     * Khởi tạo bộ sinh đề kiểm tra với các thành phần miền mặc định.
     */
    public TestGenerator() {
        this(new DistractorSelector(), new ClozePromptBuilder());
    }

    /**
     * Khởi tạo bộ sinh đề kiểm tra với bộ chọn đáp án nhiễu và bộ tạo Cloze được tiêm vào.
     *
     * @param distractorSelector bộ chọn đáp án nhiễu
     * @param clozePromptBuilder bộ tạo câu điền khuyết
     */
    public TestGenerator(DistractorSelector distractorSelector, ClozePromptBuilder clozePromptBuilder) {
        this.distractorSelector = distractorSelector == null ? new DistractorSelector() : distractorSelector;
        this.clozePromptBuilder = clozePromptBuilder == null ? new ClozePromptBuilder() : clozePromptBuilder;
    }

    /**
     * Sinh đề kiểm tra hoàn chỉnh dựa trên danh sách thẻ nguồn, tập ứng viên nhiễu và cấu hình.
     *
     * @param sourceCards danh sách thẻ trong phạm vi kiểm tra (thẻ suspended sẽ bị loại)
     * @param distractorPool toàn bộ thẻ hoạt động trong cùng bộ thẻ để chọn đáp án nhiễu
     * @param config cấu hình đề kiểm tra
     * @param fallbackDistractorSupplier nguồn dự phòng cho thẻ VOCABULARY khi bộ thẻ nhỏ (có thể null)
     * @param random bộ sinh số ngẫu nhiên dùng xáo trộn (có thể null để tạo mới)
     * @return đề kiểm tra bất biến {@link TestSheet}
     */
    public TestSheet generate(
            List<PracticeCard> sourceCards,
            List<PracticeCard> distractorPool,
            TestConfig config,
            Supplier<Optional<String>> fallbackDistractorSupplier,
            Random random
    ) {
        Objects.requireNonNull(sourceCards, "sourceCards must not be null");
        TestConfig effectiveConfig = config == null ? TestConfig.defaults() : config;
        Random effectiveRandom = random == null ? new Random() : random;

        List<PracticeCard> activeSource = filterActiveCards(sourceCards);
        if (activeSource.isEmpty()) {
            return new TestSheet(effectiveConfig, List.of(), 0);
        }

        List<PracticeCard> activePool = distractorPool == null
                ? activeSource
                : filterActiveCards(distractorPool);

        List<PracticeCard> shuffled = new ArrayList<>(activeSource);
        Collections.shuffle(shuffled, effectiveRandom);
        int selectedCount = Math.min(effectiveConfig.questionCount(), shuffled.size());
        List<PracticeCard> selectedCards = new ArrayList<>(shuffled.subList(0, selectedCount));

        Set<TestQuestionType> enabled = effectiveConfig.enabledTypes();
        List<TestQuestionType> enabledNonMatching = new ArrayList<>();
        for (TestQuestionType type : NON_MATCHING_ORDER) {
            if (enabled.contains(type)) {
                enabledNonMatching.add(type);
            }
        }

        boolean matchingEnabled = enabled.contains(TestQuestionType.MATCHING);
        List<PracticeCard> matchingCards = new ArrayList<>();
        List<PracticeCard> singleCards = new ArrayList<>();

        if (matchingEnabled && selectedCards.size() >= 2) {
            int desiredMatchingCount = computeMatchingAllocation(
                    selectedCards.size(),
                    enabled.size(),
                    enabledNonMatching.size()
            );
            List<PracticeCard> remaining = new ArrayList<>();
            Set<String> usedNormalizedAnswersInBlock = new HashSet<>();
            for (PracticeCard card : selectedCards) {
                PromptDirection effectiveDir = resolveEffectiveDirection(card, effectiveConfig.direction());
                String answerText = DistractorSelector.extractCorrectAnswerText(card, effectiveDir);
                String answerKey = normalizeKey(answerText);
                if (matchingCards.size() < desiredMatchingCount
                        && !answerKey.isEmpty()
                        && (enabledNonMatching.isEmpty() || usedNormalizedAnswersInBlock.add(answerKey))) {
                    matchingCards.add(card);
                } else {
                    remaining.add(card);
                }
            }
            if (matchingCards.size() < 2) {
                // Không đủ tối thiểu 2 cặp để lập khối nối cặp, trả toàn bộ về câu hỏi đơn
                singleCards.addAll(matchingCards);
                singleCards.addAll(remaining);
                matchingCards.clear();
            } else {
                singleCards.addAll(remaining);
            }
        } else {
            singleCards.addAll(selectedCards);
        }

        List<TestQuestion> questions = new ArrayList<>();
        int nextQuestionNumber = 1;

        // Sinh các câu hỏi đơn (WRITTEN, MULTIPLE_CHOICE, TRUE_FALSE)
        for (int i = 0; i < singleCards.size(); i++) {
            PracticeCard card = singleCards.get(i);
            TestQuestionType assignedType = enabledNonMatching.isEmpty()
                    ? fallbackTypeForSingleCard(card)
                    : enabledNonMatching.get(i % enabledNonMatching.size());

            TestQuestion question = buildSingleQuestion(
                    nextQuestionNumber,
                    card,
                    assignedType,
                    effectiveConfig,
                    activePool,
                    fallbackDistractorSupplier,
                    effectiveRandom
            );
            questions.add(question);
            nextQuestionNumber++;
        }

        // Sinh các khối câu hỏi nối cặp (MATCHING), mỗi khối 2 đến 5 cặp có đáp án không trùng nhau
        if (!matchingCards.isEmpty()) {
            List<List<PracticeCard>> matchingBlocks = splitMatchingBlocks(matchingCards, effectiveConfig.direction());
            for (List<PracticeCard> block : matchingBlocks) {
                if (block.size() >= 2) {
                    questions.add(buildMatchingQuestion(
                            nextQuestionNumber,
                            block,
                            effectiveConfig.direction(),
                            effectiveRandom
                    ));
                    nextQuestionNumber++;
                } else {
                    // Thẻ lẻ không thể tạo khối nối cặp (ví dụ trùng đáp án) sẽ được chuyển thành câu đơn an toàn
                    for (PracticeCard leftover : block) {
                        TestQuestionType fallbackType = enabledNonMatching.isEmpty()
                                ? fallbackTypeForSingleCard(leftover)
                                : enabledNonMatching.get(0);
                        questions.add(buildSingleQuestion(
                                nextQuestionNumber,
                                leftover,
                                fallbackType,
                                effectiveConfig,
                                activePool,
                                fallbackDistractorSupplier,
                                effectiveRandom
                        ));
                        nextQuestionNumber++;
                    }
                }
            }
        }

        int totalItems = 0;
        for (TestQuestion question : questions) {
            totalItems += question.itemCount();
        }
        return new TestSheet(effectiveConfig, questions, totalItems);
    }

    private TestQuestion buildSingleQuestion(
            int questionNumber,
            PracticeCard card,
            TestQuestionType requestedType,
            TestConfig config,
            List<PracticeCard> distractorPool,
            Supplier<Optional<String>> fallbackDistractorSupplier,
            Random random
    ) {
        PromptDirection effectiveDirection = resolveEffectiveDirection(card, config.direction());

        // Bảo vệ Hợp đồng 6: tuyệt đối định tuyến thẻ GRAMMAR ra khỏi câu tự luận gõ công thức WRITTEN
        TestQuestionType resolvedType = requestedType;
        if (resolvedType == TestQuestionType.WRITTEN && card.cardType() == CardType.GRAMMAR) {
            resolvedType = rerouteGrammarFromWritten(card, config, distractorPool, random);
        }

        if (resolvedType == TestQuestionType.MULTIPLE_CHOICE) {
            List<String> options = distractorSelector.buildShuffledOptions(
                    card,
                    distractorPool,
                    effectiveDirection,
                    fallbackDistractorSupplier,
                    random
            );
            if (options.size() >= 2) {
                String correctAnswer = DistractorSelector.extractCorrectAnswerText(card, effectiveDirection);
                String promptText = extractPromptText(card, effectiveDirection);
                return new TestQuestion.MultipleChoiceQuestion(
                        questionNumber,
                        card,
                        effectiveDirection,
                        promptText,
                        options,
                        correctAnswer
                );
            }
            // Không đủ 2 phương án phân biệt để tạo câu trắc nghiệm -> hạ cấp an toàn
            resolvedType = card.cardType() == CardType.GRAMMAR
                    ? TestQuestionType.TRUE_FALSE
                    : TestQuestionType.WRITTEN;
        }

        if (resolvedType == TestQuestionType.TRUE_FALSE) {
            return buildTrueFalseQuestion(
                    questionNumber,
                    card,
                    effectiveDirection,
                    distractorPool,
                    fallbackDistractorSupplier,
                    random
            );
        }

        // Dạng WRITTEN (chỉ áp dụng cho VOCABULARY và PHRASE; hỗ trợ tùy chọn điền khuyết Cloze)
        return buildWrittenQuestion(questionNumber, card, effectiveDirection, config.enableCloze());
    }

    private TestQuestionType rerouteGrammarFromWritten(
            PracticeCard card,
            TestConfig config,
            List<PracticeCard> distractorPool,
            Random random
    ) {
        PromptDirection effectiveDirection = resolveEffectiveDirection(card, config.direction());
        boolean preferTrueFalse = !config.enabledTypes().contains(TestQuestionType.MULTIPLE_CHOICE)
                && config.enabledTypes().contains(TestQuestionType.TRUE_FALSE);
        if (preferTrueFalse) {
            return TestQuestionType.TRUE_FALSE;
        }

        // Kiểm tra bộ thẻ có đủ phương án nhiễu cho thẻ GRAMMAR hay không (không gọi fallback từ điển)
        List<String> options = distractorSelector.buildShuffledOptions(
                card,
                distractorPool,
                effectiveDirection,
                null,
                random
        );
        return options.size() >= 2 ? TestQuestionType.MULTIPLE_CHOICE : TestQuestionType.TRUE_FALSE;
    }

    private TestQuestion.WrittenQuestion buildWrittenQuestion(
            int questionNumber,
            PracticeCard card,
            PromptDirection effectiveDirection,
            boolean enableCloze
    ) {
        if (enableCloze) {
            Optional<ClozePrompt> cloze = clozePromptBuilder.build(card);
            if (cloze.isPresent()) {
                ClozePrompt clozePrompt = cloze.get();
                return new TestQuestion.WrittenQuestion(
                        questionNumber,
                        card,
                        PromptDirection.MEANING_TO_TERM,
                        clozePrompt.maskedSentence(),
                        clozePrompt.expectedAnswer(),
                        clozePrompt
                );
            }
        }
        String promptText = extractPromptText(card, effectiveDirection);
        String expectedAnswer = DistractorSelector.extractCorrectAnswerText(card, effectiveDirection);
        return new TestQuestion.WrittenQuestion(
                questionNumber,
                card,
                effectiveDirection,
                promptText,
                expectedAnswer,
                null
        );
    }

    private TestQuestion.TrueFalseQuestion buildTrueFalseQuestion(
            int questionNumber,
            PracticeCard card,
            PromptDirection effectiveDirection,
            List<PracticeCard> distractorPool,
            Supplier<Optional<String>> fallbackDistractorSupplier,
            Random random
    ) {
        String promptText = extractPromptText(card, effectiveDirection);
        String actualCorrect = DistractorSelector.extractCorrectAnswerText(card, effectiveDirection);
        boolean shouldBeTrue = random.nextBoolean();

        if (!shouldBeTrue) {
            List<String> distractors = distractorSelector.selectDistractors(
                    card,
                    distractorPool,
                    effectiveDirection,
                    1,
                    fallbackDistractorSupplier,
                    random
            );
            if (!distractors.isEmpty()) {
                return new TestQuestion.TrueFalseQuestion(
                        questionNumber,
                        card,
                        effectiveDirection,
                        promptText,
                        distractors.get(0),
                        false,
                        actualCorrect
                );
            }
        }

        return new TestQuestion.TrueFalseQuestion(
                questionNumber,
                card,
                effectiveDirection,
                promptText,
                actualCorrect,
                true,
                actualCorrect
        );
    }

    private TestQuestion.MatchingQuestion buildMatchingQuestion(
            int questionNumber,
            List<PracticeCard> blockCards,
            PromptDirection configuredDirection,
            Random random
    ) {
        PromptDirection blockDirection = resolveEffectiveDirection(blockCards.get(0), configuredDirection);
        List<MatchingPair> pairs = new ArrayList<>(blockCards.size());
        List<String> answerChoices = new ArrayList<>(blockCards.size());
        for (PracticeCard card : blockCards) {
            PromptDirection cardDir = resolveEffectiveDirection(card, configuredDirection);
            String prompt = extractPromptText(card, cardDir);
            String answer = DistractorSelector.extractCorrectAnswerText(card, cardDir);
            pairs.add(new MatchingPair(card, prompt, answer));
            answerChoices.add(answer);
        }

        List<String> shuffledAnswers = new ArrayList<>(answerChoices);
        Collections.shuffle(shuffledAnswers, random);
        if (shuffledAnswers.size() >= 2 && shuffledAnswers.equals(answerChoices)) {
            Collections.rotate(shuffledAnswers, 1);
        }
        return new TestQuestion.MatchingQuestion(questionNumber, blockDirection, pairs, shuffledAnswers);
    }

    private static int computeMatchingAllocation(int totalCards, int totalEnabledTypes, int nonMatchingCount) {
        if (nonMatchingCount == 0) {
            return totalCards;
        }
        int fairShare = Math.max(2, (totalCards + totalEnabledTypes - 1) / totalEnabledTypes);
        int reservedForOthers = Math.min(nonMatchingCount, Math.max(0, totalCards - 2));
        int maxAllowed = Math.max(2, totalCards - reservedForOthers);
        return Math.min(MAX_MATCHING_PAIRS_PER_BLOCK, Math.min(fairShare, maxAllowed));
    }

    private static List<List<PracticeCard>> splitMatchingBlocks(
            List<PracticeCard> matchingCards,
            PromptDirection direction
    ) {
        List<List<PracticeCard>> blocks = new ArrayList<>();
        List<PracticeCard> currentBlock = new ArrayList<>();
        Set<String> seenAnswers = new HashSet<>();

        for (PracticeCard card : matchingCards) {
            PromptDirection effectiveDir = resolveEffectiveDirection(card, direction);
            String answerKey = normalizeKey(DistractorSelector.extractCorrectAnswerText(card, effectiveDir));
            if (currentBlock.size() >= MAX_MATCHING_PAIRS_PER_BLOCK || !seenAnswers.add(answerKey)) {
                blocks.add(currentBlock);
                currentBlock = new ArrayList<>();
                seenAnswers = new HashSet<>();
                seenAnswers.add(answerKey);
            }
            currentBlock.add(card);
        }
        if (!currentBlock.isEmpty()) {
            blocks.add(currentBlock);
        }

        // Tránh khối cuối chỉ còn đúng 1 thẻ nếu khối liền trước có thể chia lại cân đối (>= 3 thẻ)
        if (blocks.size() >= 2) {
            List<PracticeCard> last = blocks.get(blocks.size() - 1);
            List<PracticeCard> prev = blocks.get(blocks.size() - 2);
            if (last.size() == 1 && prev.size() >= 3) {
                PracticeCard moved = prev.remove(prev.size() - 1);
                last.add(0, moved);
            }
        }

        return blocks;
    }

    private static TestQuestionType fallbackTypeForSingleCard(PracticeCard card) {
        return card.cardType() == CardType.GRAMMAR ? TestQuestionType.TRUE_FALSE : TestQuestionType.WRITTEN;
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

    private static String normalizeKey(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        return Normalizer.normalize(text.trim(), Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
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
}
