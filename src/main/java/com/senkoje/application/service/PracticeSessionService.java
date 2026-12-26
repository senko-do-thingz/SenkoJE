package com.senkoje.application.service;

import com.senkoje.application.dto.DeckPracticeSummary;
import com.senkoje.application.dto.FsrsHandoffResult;
import com.senkoje.domain.model.Card;
import com.senkoje.domain.model.CardExample;
import com.senkoje.domain.model.CardLearnProgress;
import com.senkoje.domain.model.CardMeaning;
import com.senkoje.domain.model.CardState;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.DefinitionLanguage;
import com.senkoje.domain.model.DictionaryEntry;
import com.senkoje.domain.model.DictionaryLanguage;
import com.senkoje.domain.model.PracticeSession;
import com.senkoje.domain.model.ProficiencyLevel;
import com.senkoje.domain.model.ReviewRating;
import com.senkoje.domain.model.ReviewState;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.practice.AnswerMatcher;
import com.senkoje.domain.practice.CardScope;
import com.senkoje.domain.practice.LearnCardOutcome;
import com.senkoje.domain.practice.LearnRoundSummary;
import com.senkoje.domain.practice.LearnStepType;
import com.senkoje.domain.practice.MasteryStatus;
import com.senkoje.domain.practice.MasteryStatusResolver;
import com.senkoje.domain.practice.PracticeCard;
import com.senkoje.domain.practice.PracticeExample;
import com.senkoje.domain.practice.PracticeMode;
import com.senkoje.domain.practice.ReadingNormalizer;
import com.senkoje.domain.practice.TestGradeReport;
import com.senkoje.domain.practice.TestGrader;
import com.senkoje.domain.practice.TestItemGrade;
import com.senkoje.domain.practice.TestQuestionType;
import com.senkoje.domain.repository.CardLearnProgressRepository;
import com.senkoje.domain.repository.CardRepository;
import com.senkoje.domain.repository.DeckRepository;
import com.senkoje.domain.repository.DictionaryRepository;
import com.senkoje.domain.repository.PracticeSessionRepository;
import com.senkoje.domain.repository.ReviewStateRepository;
import com.senkoje.infrastructure.nlp.KanaConverter;
import com.senkoje.infrastructure.nlp.RomajiSearchNormalizer;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * Dịch vụ ứng dụng điều phối toàn bộ các chế độ luyện tập đa dạng (Free Flashcards, Learn, Test, Match):
 * nạp hàng loạt thẻ học tập không gây truy vấn N+1, lọc theo phạm vi và ngôn ngữ đích,
 * cung cấp bộ chuẩn hóa đọc Kana/Romaji và nguồn đáp án nhiễu từ điển, lưu tiến độ tức thời
 * và bàn giao an toàn thẻ NEW/DUE sang FSRS-6 theo đúng Hợp đồng 1, 2 và 5.
 */
public class PracticeSessionService {

    private final DeckRepository deckRepository;
    private final CardRepository cardRepository;
    private final ReviewStateRepository reviewStateRepository;
    private final CardLearnProgressRepository cardLearnProgressRepository;
    private final PracticeSessionRepository practiceSessionRepository;
    private final DictionaryRepository dictionaryRepository;
    private final ReviewService reviewService;
    private final ReadingNormalizer readingNormalizer;
    private final MasteryStatusResolver masteryStatusResolver;
    private final Clock clock;

    /**
     * Khởi tạo dịch vụ luyện tập với bộ chuẩn hóa cách đọc mặc định và đồng hồ hệ thống UTC.
     *
     * @param deckRepository kho lưu trữ bộ thẻ
     * @param cardRepository kho lưu trữ thẻ
     * @param reviewStateRepository kho lưu trữ trạng thái FSRS-6
     * @param cardLearnProgressRepository kho lưu trữ tiến độ chế độ Learn
     * @param practiceSessionRepository kho lưu trữ lịch sử phiên luyện tập
     * @param dictionaryRepository kho lưu trữ từ điển ngoại tuyến dùng tạo đáp án nhiễu dự phòng
     * @param reviewService dịch vụ ghi nhận lượt ôn FSRS-6 khi người học xác nhận bàn giao
     */
    public PracticeSessionService(
            DeckRepository deckRepository,
            CardRepository cardRepository,
            ReviewStateRepository reviewStateRepository,
            CardLearnProgressRepository cardLearnProgressRepository,
            PracticeSessionRepository practiceSessionRepository,
            DictionaryRepository dictionaryRepository,
            ReviewService reviewService
    ) {
        this(
                deckRepository,
                cardRepository,
                reviewStateRepository,
                cardLearnProgressRepository,
                practiceSessionRepository,
                dictionaryRepository,
                reviewService,
                createDefaultReadingNormalizer(),
                Clock.systemUTC()
        );
    }

    /**
     * Khởi tạo dịch vụ luyện tập với nguồn đồng hồ được tiêm vào và bộ chuẩn hóa cách đọc mặc định.
     *
     * @param deckRepository kho lưu trữ bộ thẻ
     * @param cardRepository kho lưu trữ thẻ
     * @param reviewStateRepository kho lưu trữ trạng thái FSRS-6
     * @param cardLearnProgressRepository kho lưu trữ tiến độ chế độ Learn
     * @param practiceSessionRepository kho lưu trữ lịch sử phiên luyện tập
     * @param dictionaryRepository kho lưu trữ từ điển ngoại tuyến
     * @param reviewService dịch vụ ghi nhận lượt ôn FSRS-6
     * @param clock nguồn thời gian và múi giờ chuẩn
     */
    public PracticeSessionService(
            DeckRepository deckRepository,
            CardRepository cardRepository,
            ReviewStateRepository reviewStateRepository,
            CardLearnProgressRepository cardLearnProgressRepository,
            PracticeSessionRepository practiceSessionRepository,
            DictionaryRepository dictionaryRepository,
            ReviewService reviewService,
            Clock clock
    ) {
        this(
                deckRepository,
                cardRepository,
                reviewStateRepository,
                cardLearnProgressRepository,
                practiceSessionRepository,
                dictionaryRepository,
                reviewService,
                createDefaultReadingNormalizer(),
                clock
        );
    }

    /**
     * Khởi tạo dịch vụ luyện tập đầy đủ với bộ chuẩn hóa cách đọc và nguồn đồng hồ tường minh.
     *
     * @param deckRepository kho lưu trữ bộ thẻ
     * @param cardRepository kho lưu trữ thẻ
     * @param reviewStateRepository kho lưu trữ trạng thái FSRS-6
     * @param cardLearnProgressRepository kho lưu trữ tiến độ chế độ Learn
     * @param practiceSessionRepository kho lưu trữ lịch sử phiên luyện tập
     * @param dictionaryRepository kho lưu trữ từ điển ngoại tuyến
     * @param reviewService dịch vụ ghi nhận lượt ôn FSRS-6
     * @param readingNormalizer bộ chuẩn hóa Romaji/Kana sang Hiragana
     * @param clock nguồn thời gian và múi giờ chuẩn
     */
    public PracticeSessionService(
            DeckRepository deckRepository,
            CardRepository cardRepository,
            ReviewStateRepository reviewStateRepository,
            CardLearnProgressRepository cardLearnProgressRepository,
            PracticeSessionRepository practiceSessionRepository,
            DictionaryRepository dictionaryRepository,
            ReviewService reviewService,
            ReadingNormalizer readingNormalizer,
            Clock clock
    ) {
        this.deckRepository = Objects.requireNonNull(deckRepository, "deckRepository must not be null");
        this.cardRepository = Objects.requireNonNull(cardRepository, "cardRepository must not be null");
        this.reviewStateRepository = Objects.requireNonNull(
                reviewStateRepository, "reviewStateRepository must not be null");
        this.cardLearnProgressRepository = Objects.requireNonNull(
                cardLearnProgressRepository, "cardLearnProgressRepository must not be null");
        this.practiceSessionRepository = Objects.requireNonNull(
                practiceSessionRepository, "practiceSessionRepository must not be null");
        this.dictionaryRepository = Objects.requireNonNull(
                dictionaryRepository, "dictionaryRepository must not be null");
        this.reviewService = Objects.requireNonNull(reviewService, "reviewService must not be null");
        this.readingNormalizer = readingNormalizer == null
                ? createDefaultReadingNormalizer()
                : readingNormalizer;
        this.masteryStatusResolver = new MasteryStatusResolver();
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * Tạo bộ chuẩn hóa cách đọc mặc định kết hợp {@link RomajiSearchNormalizer} và {@link KanaConverter},
     * chuyển đổi mọi chuỗi Romaji hoặc Katakana sang Hiragana thống nhất cho bộ chấm đáp án.
     *
     * @return thể hiện {@link ReadingNormalizer} đã kết nối với tầng NLP ngoại tuyến
     */
    public static ReadingNormalizer createDefaultReadingNormalizer() {
        return input -> {
            if (input == null || input.isBlank()) {
                return "";
            }
            String hiragana = RomajiSearchNormalizer.toHiragana(input.trim());
            return KanaConverter.katakanaToHiragana(hiragana);
        };
    }

    /**
     * Trả về bộ chuẩn hóa cách đọc Kana/Romaji đã kết nối để tầng giao diện truyền vào
     * {@link AnswerMatcher}, {@link com.senkoje.domain.practice.LearnRoundEngine} hoặc {@link TestGrader}.
     *
     * @return bộ chuẩn hóa cách đọc hiện hành
     */
    public ReadingNormalizer getReadingNormalizer() {
        return readingNormalizer;
    }

    /**
     * Tạo nhanh một {@link AnswerMatcher} đã gắn sẵn {@link ReadingNormalizer} của ứng dụng.
     *
     * @return bộ chấm đáp án gõ tay đã kết nối chuẩn hóa Romaji/Kana
     */
    public AnswerMatcher createAnswerMatcher() {
        return new AnswerMatcher(readingNormalizer);
    }

    /**
     * Tạo nhanh một {@link TestGrader} đã gắn sẵn {@link AnswerMatcher} chuẩn hóa Romaji/Kana.
     *
     * @return bộ chấm đề kiểm tra đã kết nối đầy đủ
     */
    public TestGrader createTestGrader() {
        return new TestGrader(createAnswerMatcher());
    }

    /**
     * Nạp hàng loạt danh sách thẻ luyện tập đang hoạt động (không bị tạm ngưng) tại thời điểm hiện tại,
     * thực thi nghiêm Hợp đồng 5 (chỉ chế độ FREE_FLASHCARD cho phép deckId == null)
     * và lọc theo ngôn ngữ đích cùng phạm vi thẻ yêu cầu.
     *
     * @param deckId mã bộ thẻ cần nạp (hoặc null cho chế độ Toàn bộ bộ thẻ chỉ với FREE_FLASHCARD)
     * @param language ngôn ngữ đích cần lọc (JA hoặc EN; có thể null để lấy mọi ngôn ngữ)
     * @param scope phạm vi lọc thẻ theo Hợp đồng 1
     * @param mode chế độ luyện tập dự định khởi chạy
     * @return danh sách bất biến các {@link PracticeCard} thỏa mãn điều kiện
     */
    public List<PracticeCard> loadPracticeCards(
            Long deckId,
            TargetLanguage language,
            CardScope scope,
            PracticeMode mode
    ) {
        return loadPracticeCards(deckId, language, scope, mode, clock.instant());
    }

    /**
     * Nạp hàng loạt danh sách thẻ luyện tập tại một mốc thời gian tường minh phục vụ kiểm thử tất định.
     *
     * @param deckId mã bộ thẻ cần nạp (hoặc null cho Toàn bộ bộ thẻ chỉ với FREE_FLASHCARD)
     * @param language ngôn ngữ đích cần lọc (JA hoặc EN; có thể null)
     * @param scope phạm vi lọc thẻ
     * @param mode chế độ luyện tập dự định khởi chạy
     * @param asOf mốc thời gian dùng đánh giá hạn ôn FSRS-6 cho phạm vi {@link CardScope#FSRS_DUE}
     * @return danh sách bất biến các {@link PracticeCard} khớp bộ lọc
     */
    public List<PracticeCard> loadPracticeCards(
            Long deckId,
            TargetLanguage language,
            CardScope scope,
            PracticeMode mode,
            Instant asOf
    ) {
        Objects.requireNonNull(scope, "scope must not be null");
        Objects.requireNonNull(mode, "mode must not be null");
        Objects.requireNonNull(asOf, "asOf must not be null");

        // Thực thi Hợp đồng 5: các chế độ LEARN, TEST, MATCH bắt buộc phải chọn một bộ thẻ cụ thể
        if (deckId == null && !mode.supportsAllDecks()) {
            throw new IllegalArgumentException(
                    "All-Decks scope (deckId == null) is only supported for FREE_FLASHCARD, not: " + mode);
        }

        if (deckId != null) {
            Deck deck = requireDeck(deckId);
            if (language != null && deck.targetLanguage() != language) {
                return List.of();
            }
            return List.copyOf(loadDeckPracticeCardsBatch(deck, scope, asOf));
        }

        // Chế độ FREE_FLASHCARD trên toàn bộ bộ thẻ: gom theo từng bộ thẻ bằng truy vấn hàng loạt
        List<Deck> matchingDecks = deckRepository.findAll().stream()
                .filter(deck -> deck.id() != null
                        && (language == null || deck.targetLanguage() == language))
                .toList();
        if (matchingDecks.isEmpty()) {
            return List.of();
        }

        List<PracticeCard> combined = new ArrayList<>();
        for (Deck deck : matchingDecks) {
            combined.addAll(loadDeckPracticeCardsBatch(deck, scope, asOf));
        }
        return List.copyOf(combined);
    }

    /**
     * Tải bản tóm tắt luyện tập và phân bố 4 trạng thái thành thạo của một bộ thẻ tại thời điểm hiện tại.
     *
     * @param deckId mã bộ thẻ cần thống kê
     * @return đối tượng {@link DeckPracticeSummary} chứa số lượng thẻ hoạt động, gắn sao và bản đồ trạng thái
     */
    public DeckPracticeSummary loadDeckPracticeSummary(long deckId) {
        return loadDeckPracticeSummary(deckId, clock.instant());
    }

    /**
     * Tải bản tóm tắt luyện tập và phân bố 4 trạng thái thành thạo của một bộ thẻ tại mốc thời gian tường minh.
     *
     * @param deckId mã bộ thẻ cần thống kê
     * @param asOf mốc thời gian tính số thẻ đến hạn FSRS-6
     * @return đối tượng {@link DeckPracticeSummary}
     */
    public DeckPracticeSummary loadDeckPracticeSummary(long deckId, Instant asOf) {
        Objects.requireNonNull(asOf, "asOf must not be null");
        Deck deck = requireDeck(deckId);
        long resolvedDeckId = deck.id();

        List<Card> cards = cardRepository.findByDeckId(resolvedDeckId);
        Map<Long, ReviewState> reviewStatesByCard = reviewStateRepository.findByDeckId(resolvedDeckId);
        Map<Long, CardLearnProgress> learnProgressByCard = cardLearnProgressRepository.findByDeckId(resolvedDeckId);

        int totalActiveCount = 0;
        int starredCount = 0;
        int fsrsDueCount = 0;
        int unstudiedCount = 0;
        int stillLearningCount = 0;
        int learnCompletedCount = 0;
        int masteredCount = 0;
        Map<Long, MasteryStatus> masteryByCardId = new LinkedHashMap<>();

        for (Card card : cards) {
            if (card == null || card.id() == null || card.suspended()) {
                continue;
            }
            totalActiveCount++;
            if (card.starred()) {
                starredCount++;
            }

            ReviewState reviewState = reviewStatesByCard.get(card.id());
            if (isReviewStateNewOrDue(reviewState, asOf)) {
                fsrsDueCount++;
            }

            CardLearnProgress progress = learnProgressByCard.get(card.id());
            Integer learnStage = progress == null ? null : progress.stage();
            MasteryStatus status = masteryStatusResolver.resolve(reviewState, learnStage);
            masteryByCardId.put(card.id(), status);

            switch (status) {
                case UNSTUDIED -> unstudiedCount++;
                case STILL_LEARNING -> stillLearningCount++;
                case LEARN_COMPLETED -> learnCompletedCount++;
                case MASTERED -> masteredCount++;
            }
        }

        return new DeckPracticeSummary(
                resolvedDeckId,
                totalActiveCount,
                starredCount,
                fsrsDueCount,
                unstudiedCount,
                stillLearningCount,
                learnCompletedCount,
                masteredCount,
                masteryByCardId
        );
    }

    /**
     * Nạp hàng loạt giai đoạn chế độ Learn hiện có (0, 1 hoặc 2) của các thẻ trong một bộ thẻ
     * để truyền trực tiếp vào {@link com.senkoje.domain.practice.LearnRoundEngine}.
     *
     * @param deckId mã bộ thẻ
     * @return bản đồ bất biến ánh xạ cardId sang giai đoạn Learn hiện tại
     */
    public Map<Long, Integer> loadLearnStagesByDeckId(long deckId) {
        requireDeck(deckId);
        Map<Long, CardLearnProgress> progressMap = cardLearnProgressRepository.findByDeckId(deckId);
        if (progressMap.isEmpty()) {
            return Map.of();
        }
        Map<Long, Integer> stages = new LinkedHashMap<>(progressMap.size());
        for (Map.Entry<Long, CardLearnProgress> entry : progressMap.entrySet()) {
            stages.put(entry.getKey(), entry.getValue().stage());
        }
        return Collections.unmodifiableMap(stages);
    }

    /**
     * Tạo nguồn cung cấp đáp án nhiễu dự phòng lấy từ kho từ điển ngoại tuyến, khớp đúng ngôn ngữ đích
     * và ngôn ngữ giải nghĩa ({@code meaningsVi} cho VI, {@code meaningsEn} cho EN), luôn chọn nghĩa
     * ngắn gọn nhất và bỏ qua an toàn các mục từ trống nghĩa.
     *
     * @param targetLang ngôn ngữ đích của bộ thẻ (JA hoặc EN)
     * @param defLang ngôn ngữ giải nghĩa của bộ thẻ (VI hoặc EN)
     * @param level trình độ ưu tiên (có thể null hoặc trình độ tùy chỉnh)
     * @return nguồn cung cấp {@link Supplier} trả về nghĩa ngắn gọn ngẫu nhiên nếu có
     */
    public Supplier<Optional<String>> createDictionaryDistractorSupplier(
            TargetLanguage targetLang,
            DefinitionLanguage defLang,
            ProficiencyLevel level
    ) {
        Objects.requireNonNull(targetLang, "targetLang must not be null");
        Objects.requireNonNull(defLang, "defLang must not be null");

        DictionaryLanguage dictionaryLanguage = targetLang == TargetLanguage.JA
                ? DictionaryLanguage.JA
                : DictionaryLanguage.EN;
        String levelCode = (level != null && (level.isJlpt() || level.isCefr()))
                ? level.code()
                : null;
        AtomicReference<String> lastEntryKey = new AtomicReference<>(null);

        return () -> {
            String excludeKey = lastEntryKey.get();
            Optional<DictionaryEntry> entryOpt = dictionaryRepository.findRandomEntry(
                    dictionaryLanguage, levelCode, excludeKey);
            // Nếu không có mục từ khớp trình độ cụ thể, mở rộng sang mọi trình độ trong cùng ngôn ngữ đích
            if (entryOpt.isEmpty() && levelCode != null) {
                entryOpt = dictionaryRepository.findRandomEntry(dictionaryLanguage, null, excludeKey);
            }
            if (entryOpt.isEmpty()) {
                return Optional.empty();
            }

            DictionaryEntry entry = entryOpt.get();
            lastEntryKey.set(entry.entryKey());
            List<String> glosses = defLang == DefinitionLanguage.VI
                    ? entry.meaningsVi()
                    : entry.meaningsEn();
            return selectShortestConciseGloss(glosses);
        };
    }

    /**
     * Ghi nhận tức thời tiến độ chế độ Learn của một thẻ vào SQLite ngay sau mỗi câu trả lời.
     *
     * @param cardId mã thẻ vừa luyện tập
     * @param newStage giai đoạn mới (0, 1 hoặc 2)
     * @param answeredCorrectly true nếu người học vừa trả lời đúng (hoặc ghi đè đúng)
     * @return bản ghi {@link CardLearnProgress} đã được lưu bền vững
     */
    public CardLearnProgress recordCardLearnProgress(long cardId, int newStage, boolean answeredCorrectly) {
        return recordCardLearnProgress(cardId, newStage, answeredCorrectly, clock.instant());
    }

    /**
     * Ghi nhận tức thời tiến độ chế độ Learn của một thẻ tại mốc thời gian tường minh.
     *
     * @param cardId mã thẻ vừa luyện tập
     * @param newStage giai đoạn mới (0, 1 hoặc 2)
     * @param answeredCorrectly true nếu câu trả lời được chấp nhận là đúng
     * @param practicedAt thời điểm ghi nhận câu trả lời
     * @return bản ghi {@link CardLearnProgress} sau khi cập nhật
     */
    public CardLearnProgress recordCardLearnProgress(
            long cardId,
            int newStage,
            boolean answeredCorrectly,
            Instant practicedAt
    ) {
        Objects.requireNonNull(practicedAt, "practicedAt must not be null");
        if (cardId <= 0) {
            throw new IllegalArgumentException("cardId must be positive: " + cardId);
        }
        if (newStage < CardLearnProgress.STAGE_UNSEEN || newStage > CardLearnProgress.STAGE_MASTERED) {
            throw new IllegalArgumentException("newStage must be between 0 and 2: " + newStage);
        }

        CardLearnProgress existing = cardLearnProgressRepository.findByCardId(cardId).orElse(null);
        int totalAttempts = (existing == null ? 0 : existing.totalAttempts()) + 1;
        int totalCorrect = (existing == null ? 0 : existing.totalCorrect()) + (answeredCorrectly ? 1 : 0);
        int consecutiveCorrect = answeredCorrectly
                ? (existing == null ? 0 : existing.consecutiveCorrect()) + 1
                : 0;

        CardLearnProgress updated = new CardLearnProgress(
                cardId,
                newStage,
                consecutiveCorrect,
                totalAttempts,
                totalCorrect,
                practicedAt,
                practicedAt
        );
        return cardLearnProgressRepository.upsert(updated);
    }

    /**
     * Đặt lại toàn bộ tiến độ chế độ Learn của mọi thẻ thuộc một bộ thẻ xác định.
     *
     * @param deckId mã bộ thẻ cần đặt lại tiến độ
     * @return số bản ghi tiến độ Learn đã được xóa
     */
    public int resetDeckLearnProgress(long deckId) {
        if (deckId <= 0) {
            throw new IllegalArgumentException("deckId must be positive: " + deckId);
        }
        return cardLearnProgressRepository.resetByDeckId(deckId);
    }

    /**
     * Xác thực và lưu một bản ghi phiên luyện tập hoàn tất hoặc thoát giữa chừng vào SQLite,
     * luôn bảo toàn chính xác {@code targetLanguage} và ràng buộc bộ thẻ theo Hợp đồng 5.
     *
     * @param session đối tượng phiên luyện tập cần lưu
     * @return phiên luyện tập đã lưu kèm mã định danh sinh tự động
     */
    public PracticeSession savePracticeSession(PracticeSession session) {
        Objects.requireNonNull(session, "session must not be null");
        PracticeMode mode = PracticeMode.fromCode(session.studyMode());
        if (session.deckId() == null && !mode.supportsAllDecks()) {
            throw new IllegalArgumentException(
                    "Practice session without deckId is only allowed for FREE_FLASHCARD, not: " + mode);
        }
        if (session.completedAt().isBefore(session.startedAt())) {
            throw new IllegalArgumentException("Practice session completedAt must not be before startedAt");
        }
        if (session.correctItems() > session.totalItems()) {
            throw new IllegalArgumentException("correctItems must not exceed totalItems");
        }
        if (session.deckId() != null) {
            Deck deck = requireDeck(session.deckId());
            if (deck.targetLanguage() != session.targetLanguage()) {
                throw new IllegalArgumentException(
                        "Practice session targetLanguage (" + session.targetLanguage()
                                + ") does not match deck targetLanguage (" + deck.targetLanguage() + ")");
            }
        }
        return practiceSessionRepository.save(session);
    }

    /**
     * Tìm thời lượng hoàn thành nhanh nhất (mili giây) ở chế độ Match của một bộ thẻ.
     *
     * @param deckId mã bộ thẻ
     * @return thời gian kỷ lục tính bằng mili giây nếu bộ thẻ đã từng có phiên Match hoàn thành
     */
    public Optional<Long> findBestMatchDurationMs(long deckId) {
        return practiceSessionRepository.findBestMatchDurationMs(deckId);
    }

    /**
     * Lấy danh sách các thành tích thời gian nhanh nhất (mili giây) ở chế độ Match của một bộ thẻ.
     *
     * @param deckId mã bộ thẻ
     * @param limit số lượng thành tích tối đa cần lấy
     * @return danh sách thời lượng tính bằng mili giây tăng dần
     */
    public List<Long> findTopMatchDurations(long deckId, int limit) {
        return practiceSessionRepository.findTopMatchDurations(deckId, limit);
    }

    /**
     * Đếm số lượng thẻ duy nhất đủ điều kiện bàn giao FSRS-6 (NEW hoặc due_at <= now và không tạm ngưng)
     * tại thời điểm hiện tại để hiển thị chính xác nút kêu gọi hành động sau vòng Learn hoặc Test.
     *
     * @param cardIds tập mã thẻ ứng viên cần kiểm tra
     * @return số lượng thẻ đủ điều kiện bàn giao FSRS-6
     */
    public int countEligibleFsrsCards(Collection<Long> cardIds) {
        return countEligibleFsrsCards(cardIds, clock.instant());
    }

    /**
     * Đếm số lượng thẻ duy nhất đủ điều kiện bàn giao FSRS-6 tại mốc thời gian tường minh.
     *
     * @param cardIds tập mã thẻ ứng viên cần kiểm tra
     * @param asOf mốc thời gian kiểm tra đến hạn
     * @return số lượng thẻ đủ điều kiện bàn giao FSRS-6
     */
    public int countEligibleFsrsCards(Collection<Long> cardIds, Instant asOf) {
        Objects.requireNonNull(asOf, "asOf must not be null");
        if (cardIds == null || cardIds.isEmpty()) {
            return 0;
        }
        Set<Long> uniqueIds = new LinkedHashSet<>(cardIds);
        int eligible = 0;
        for (Long cardId : uniqueIds) {
            if (cardId != null && cardId > 0 && isCardEligibleForFsrsHandoff(cardId, asOf)) {
                eligible++;
            }
        }
        return eligible;
    }

    /**
     * Bàn giao an toàn các thẻ ứng viên đủ điều kiện sang FSRS-6 tại thời điểm hiện tại theo Hợp đồng 2:
     * chỉ cho phép thẻ NEW hoặc đã đến hạn due_at <= now, tuyệt đối không ôn sớm thẻ REVIEW,
     * luôn truyền sessionId = null và bắt gọn ngoại lệ vượt hạn mức ngày trên từng thẻ.
     *
     * @param candidateRatings bản đồ ánh xạ cardId sang mức đánh giá FSRS-6 đề xuất
     * @return báo cáo kết quả bàn giao {@link FsrsHandoffResult}
     */
    public FsrsHandoffResult handoffEligibleCardsToFsrs(Map<Long, ReviewRating> candidateRatings) {
        return handoffEligibleCardsToFsrs(candidateRatings, clock.instant());
    }

    /**
     * Bàn giao an toàn các thẻ ứng viên đủ điều kiện sang FSRS-6 tại mốc thời gian tường minh.
     *
     * @param candidateRatings bản đồ ánh xạ cardId sang mức đánh giá FSRS-6 đề xuất
     * @param asOf thời điểm ghi nhận lượt ôn FSRS-6
     * @return báo cáo kết quả bàn giao {@link FsrsHandoffResult}
     */
    public FsrsHandoffResult handoffEligibleCardsToFsrs(Map<Long, ReviewRating> candidateRatings, Instant asOf) {
        Objects.requireNonNull(asOf, "asOf must not be null");
        if (candidateRatings == null || candidateRatings.isEmpty()) {
            return FsrsHandoffResult.empty();
        }

        // Khử trùng lặp bằng LinkedHashSet để đảm bảo mỗi thẻ nhận tối đa 1 lượt ôn trong một lần bàn giao
        Set<Long> processedCardIds = new LinkedHashSet<>();
        int eligibleCount = 0;
        int syncedCount = 0;
        int quotaSkippedCount = 0;
        int ineligibleSkippedCount = 0;

        for (Map.Entry<Long, ReviewRating> entry : candidateRatings.entrySet()) {
            Long cardId = entry.getKey();
            ReviewRating rating = entry.getValue();
            if (cardId == null || cardId <= 0) {
                ineligibleSkippedCount++;
                continue;
            }
            if (!processedCardIds.add(cardId)) {
                continue;
            }
            if (rating == null || !isCardEligibleForFsrsHandoff(cardId, asOf)) {
                ineligibleSkippedCount++;
                continue;
            }

            eligibleCount++;
            try {
                // Bắt buộc truyền sessionId = null theo Hợp đồng 2 vì review_logs.session_id chỉ trỏ tới study_sessions
                reviewService.submitReview(cardId, rating, null, null, asOf);
                syncedCount++;
            } catch (DailyLimitExceededException quotaReached) {
                // Bắt gọn lỗi vượt hạn mức trên từng thẻ để các thẻ còn lại vẫn được xử lý bình thường
                quotaSkippedCount++;
            }
        }

        return new FsrsHandoffResult(eligibleCount, syncedCount, quotaSkippedCount, ineligibleSkippedCount);
    }

    /**
     * Bàn giao an toàn danh sách kết quả từng thẻ của chế độ Learn sang FSRS-6 tại thời điểm hiện tại.
     * Tự động loại trừ thẻ chỉ mới vượt qua Giai đoạn 1 trắc nghiệm và giới hạn thẻ GRAMMAR tự kiểm tra tối đa ở HARD.
     *
     * @param outcomes danh sách {@link LearnCardOutcome} từ vòng Learn
     * @return báo cáo kết quả bàn giao {@link FsrsHandoffResult}
     */
    public FsrsHandoffResult handoffLearnOutcomes(List<LearnCardOutcome> outcomes) {
        return handoffLearnOutcomes(outcomes, clock.instant());
    }

    /**
     * Bàn giao an toàn danh sách kết quả từng thẻ của chế độ Learn sang FSRS-6 tại mốc thời gian tường minh.
     *
     * @param outcomes danh sách {@link LearnCardOutcome} từ vòng Learn
     * @param asOf thời điểm ghi nhận lượt ôn FSRS-6
     * @return báo cáo kết quả bàn giao {@link FsrsHandoffResult}
     */
    public FsrsHandoffResult handoffLearnOutcomes(List<LearnCardOutcome> outcomes, Instant asOf) {
        Objects.requireNonNull(asOf, "asOf must not be null");
        if (outcomes == null || outcomes.isEmpty()) {
            return FsrsHandoffResult.empty();
        }

        Set<Long> seenCardIds = new LinkedHashSet<>();
        Map<Long, ReviewRating> candidates = new LinkedHashMap<>();
        int pedagogicallyExcludedCount = 0;

        for (LearnCardOutcome outcome : outcomes) {
            if (outcome == null) {
                continue;
            }
            long cardId = outcome.card().cardId();
            if (!seenCardIds.add(cardId)) {
                continue;
            }

            // Hợp đồng 2: không bao giờ bàn giao thẻ chỉ mới vượt qua Giai đoạn 1 MCQ
            if (!outcome.stage2CompletedInRound()) {
                pedagogicallyExcludedCount++;
                continue;
            }

            Optional<ReviewRating> suggested = outcome.suggestedFsrsRating();
            if (suggested.isEmpty()) {
                pedagogicallyExcludedCount++;
                continue;
            }

            ReviewRating rating = suggested.get();
            // Bảo vệ bổ sung Hợp đồng 2: thẻ tự kiểm tra ngữ pháp (SELF_CHECK) luôn giới hạn tối đa ở HARD
            if ((outcome.stage2StepType() == LearnStepType.SELF_CHECK || outcome.card().isGrammar())
                    && (rating == ReviewRating.GOOD || rating == ReviewRating.EASY)) {
                rating = ReviewRating.HARD;
            }
            candidates.put(cardId, rating);
        }

        FsrsHandoffResult baseResult = handoffEligibleCardsToFsrs(candidates, asOf);
        return new FsrsHandoffResult(
                baseResult.eligibleCount(),
                baseResult.syncedCount(),
                baseResult.quotaSkippedCount(),
                baseResult.ineligibleSkippedCount() + pedagogicallyExcludedCount
        );
    }

    /**
     * Bàn giao an toàn toàn bộ bản tổng kết vòng Learn sang FSRS-6 tại thời điểm hiện tại.
     *
     * @param summary bản tổng kết vòng học {@link LearnRoundSummary}
     * @return báo cáo kết quả bàn giao {@link FsrsHandoffResult}
     */
    public FsrsHandoffResult handoffLearnRound(LearnRoundSummary summary) {
        return handoffLearnRound(summary, clock.instant());
    }

    /**
     * Bàn giao an toàn toàn bộ bản tổng kết vòng Learn sang FSRS-6 tại mốc thời gian tường minh.
     *
     * @param summary bản tổng kết vòng học {@link LearnRoundSummary}
     * @param asOf thời điểm ghi nhận lượt ôn FSRS-6
     * @return báo cáo kết quả bàn giao {@link FsrsHandoffResult}
     */
    public FsrsHandoffResult handoffLearnRound(LearnRoundSummary summary, Instant asOf) {
        Objects.requireNonNull(asOf, "asOf must not be null");
        if (summary == null) {
            return FsrsHandoffResult.empty();
        }
        if (!summary.outcomes().isEmpty()) {
            return handoffLearnOutcomes(summary.outcomes(), asOf);
        }
        return handoffEligibleCardsToFsrs(summary.fsrsHandoffRatings(), asOf);
    }

    /**
     * Bàn giao an toàn kết quả bài kiểm tra sang FSRS-6 tại thời điểm hiện tại theo Hợp đồng 2:
     * loại trừ tuyệt đối câu Đúng/Sai (TRUE_FALSE) và Nối cặp (MATCHING), giới hạn trắc nghiệm tối đa ở HARD.
     *
     * @param report báo cáo chấm điểm {@link TestGradeReport}
     * @return báo cáo kết quả bàn giao {@link FsrsHandoffResult}
     */
    public FsrsHandoffResult handoffTestReport(TestGradeReport report) {
        return handoffTestReport(report, clock.instant());
    }

    /**
     * Bàn giao an toàn kết quả bài kiểm tra sang FSRS-6 tại mốc thời gian tường minh.
     *
     * @param report báo cáo chấm điểm {@link TestGradeReport}
     * @param asOf thời điểm ghi nhận lượt ôn FSRS-6
     * @return báo cáo kết quả bàn giao {@link FsrsHandoffResult}
     */
    public FsrsHandoffResult handoffTestReport(TestGradeReport report, Instant asOf) {
        Objects.requireNonNull(asOf, "asOf must not be null");
        if (report == null) {
            return FsrsHandoffResult.empty();
        }

        if (report.itemGrades().isEmpty()) {
            return handoffEligibleCardsToFsrs(report.eligibleFsrsRatings(), asOf);
        }

        Map<Long, ReviewRating> candidates = new LinkedHashMap<>();
        Set<Long> acceptedCardIds = new LinkedHashSet<>();
        Set<Long> excludedCardIds = new LinkedHashSet<>();

        for (TestItemGrade item : report.itemGrades()) {
            if (item == null) {
                continue;
            }
            long cardId = item.card().cardId();
            // Hợp đồng 2: tuyệt đối không đồng bộ câu hỏi Đúng/Sai và Nối cặp
            if (item.questionType() == TestQuestionType.TRUE_FALSE
                    || item.questionType() == TestQuestionType.MATCHING) {
                if (!acceptedCardIds.contains(cardId)) {
                    excludedCardIds.add(cardId);
                }
                continue;
            }

            if (acceptedCardIds.contains(cardId)) {
                continue;
            }

            Optional<ReviewRating> rawRating = item.eligibleFsrsRating();
            if (rawRating.isEmpty()) {
                excludedCardIds.add(cardId);
                continue;
            }

            ReviewRating rating = rawRating.get();
            // Bảo vệ bổ sung Hợp đồng 2: câu trắc nghiệm trong Test luôn bị trần ở HARD khi đúng
            if (item.questionType() == TestQuestionType.MULTIPLE_CHOICE
                    && (rating == ReviewRating.GOOD || rating == ReviewRating.EASY)) {
                rating = ReviewRating.HARD;
            }

            acceptedCardIds.add(cardId);
            excludedCardIds.remove(cardId);
            candidates.put(cardId, rating);
        }

        FsrsHandoffResult baseResult = handoffEligibleCardsToFsrs(candidates, asOf);
        return new FsrsHandoffResult(
                baseResult.eligibleCount(),
                baseResult.syncedCount(),
                baseResult.quotaSkippedCount(),
                baseResult.ineligibleSkippedCount() + excludedCardIds.size()
        );
    }

    private List<PracticeCard> loadDeckPracticeCardsBatch(Deck deck, CardScope scope, Instant asOf) {
        long deckId = deck.id();
        // Nạp toàn bộ dữ liệu bộ thẻ chỉ với đúng 5 truy vấn hàng loạt (không có truy vấn N+1 theo từng thẻ)
        List<Card> cards = cardRepository.findByDeckId(deckId);
        if (cards.isEmpty()) {
            return List.of();
        }
        Map<Long, List<CardMeaning>> meaningsByCard = cardRepository.findMeaningsByDeckId(deckId);
        Map<Long, List<CardExample>> examplesByCard = cardRepository.findExamplesByDeckId(deckId);
        Map<Long, CardLearnProgress> learnProgressByCard = cardLearnProgressRepository.findByDeckId(deckId);
        Map<Long, ReviewState> reviewStatesByCard = reviewStateRepository.findByDeckId(deckId);

        List<PracticeCard> results = new ArrayList<>(cards.size());
        for (Card card : cards) {
            if (card == null || card.id() == null || card.suspended()) {
                continue;
            }
            ReviewState reviewState = reviewStatesByCard.get(card.id());
            CardLearnProgress learnProgress = learnProgressByCard.get(card.id());
            if (!matchesScope(card, reviewState, learnProgress, scope, asOf)) {
                continue;
            }

            List<CardMeaning> rawMeanings = meaningsByCard.getOrDefault(card.id(), List.of());
            List<String> extraMeanings = new ArrayList<>(rawMeanings.size());
            for (CardMeaning cardMeaning : rawMeanings) {
                if (cardMeaning != null && cardMeaning.meaning() != null && !cardMeaning.meaning().isBlank()) {
                    extraMeanings.add(cardMeaning.meaning());
                }
            }

            List<CardExample> rawExamples = examplesByCard.getOrDefault(card.id(), List.of());
            List<PracticeExample> practiceExamples = new ArrayList<>(rawExamples.size());
            for (CardExample example : rawExamples) {
                if (example != null && example.sentence() != null && !example.sentence().isBlank()) {
                    practiceExamples.add(new PracticeExample(example.sentence(), example.translation()));
                }
            }

            ProficiencyLevel effectiveLevel = card.level() != null ? card.level() : deck.level();
            results.add(new PracticeCard(
                    card.id(),
                    deckId,
                    card.cardType(),
                    deck.targetLanguage(),
                    deck.definitionLanguage(),
                    card.term(),
                    card.reading(),
                    card.meaning(),
                    card.partOfSpeech(),
                    effectiveLevel,
                    card.starred(),
                    false,
                    extraMeanings,
                    practiceExamples
            ));
        }
        return results;
    }

    private boolean matchesScope(
            Card card,
            ReviewState reviewState,
            CardLearnProgress learnProgress,
            CardScope scope,
            Instant asOf
    ) {
        return switch (scope) {
            case ALL_ACTIVE -> true;
            case STARRED_ONLY -> card.starred();
            case UNMASTERED_ONLY -> {
                Integer learnStage = learnProgress == null ? null : learnProgress.stage();
                yield masteryStatusResolver.isUnmastered(reviewState, learnStage);
            }
            case FSRS_DUE -> isReviewStateNewOrDue(reviewState, asOf);
        };
    }

    private boolean isCardEligibleForFsrsHandoff(long cardId, Instant asOf) {
        Optional<Card> cardOpt = cardRepository.findById(cardId);
        if (cardOpt.isEmpty() || cardOpt.get().suspended()) {
            return false;
        }
        Optional<ReviewState> stateOpt = reviewStateRepository.findByCardId(cardId);
        if (stateOpt.isEmpty()) {
            return false;
        }
        return isReviewStateNewOrDue(stateOpt.get(), asOf);
    }

    private boolean isReviewStateNewOrDue(ReviewState reviewState, Instant asOf) {
        if (reviewState == null) {
            return true;
        }
        if (reviewState.state() == CardState.NEW) {
            return true;
        }
        return reviewState.dueAt() != null && !reviewState.dueAt().isAfter(asOf);
    }

    private static Optional<String> selectShortestConciseGloss(List<String> glosses) {
        if (glosses == null || glosses.isEmpty()) {
            return Optional.empty();
        }
        String shortest = null;
        for (String raw : glosses) {
            if (raw == null) {
                continue;
            }
            String trimmed = raw.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            if (shortest == null || trimmed.length() < shortest.length()) {
                shortest = trimmed;
            }
        }
        return Optional.ofNullable(shortest);
    }

    private Deck requireDeck(long deckId) {
        return deckRepository.findById(deckId)
                .orElseThrow(() -> new IllegalArgumentException("Deck not found: " + deckId));
    }
}
