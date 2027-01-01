package com.senkoje.application.service;

import com.senkoje.application.dto.CardExtraData;
import com.senkoje.application.mapper.CardExtraDataCodec;
import com.senkoje.domain.model.Card;
import com.senkoje.domain.model.CardExample;
import com.senkoje.domain.model.CardMeaning;
import com.senkoje.domain.model.CardType;
import com.senkoje.domain.model.CurriculumPack;
import com.senkoje.domain.model.Deck;
import com.senkoje.domain.model.DefinitionLanguage;
import com.senkoje.domain.model.GrammarExample;
import com.senkoje.domain.model.GrammarPoint;
import com.senkoje.domain.model.InstalledCurriculumPack;
import com.senkoje.domain.model.TargetLanguage;
import com.senkoje.domain.repository.CurriculumPackRepository;
import com.senkoje.domain.repository.DeckRepository;
import com.senkoje.infrastructure.curriculum.OfflineCurriculumDatasetLoader;
import com.senkoje.infrastructure.importer.AtomicDeckImporter;
import com.senkoje.infrastructure.importer.DeckJsonImporter;
import com.senkoje.infrastructure.importer.DuplicateStrategy;
import com.senkoje.infrastructure.importer.ImportCandidateCard;
import com.senkoje.infrastructure.importer.ImportPreviewItem;
import com.senkoje.infrastructure.importer.ImportPreviewReport;
import com.senkoje.infrastructure.importer.ImportResult;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Dịch vụ ứng dụng điều phối thư viện lý thuyết ngữ pháp ngoại tuyến (N5-N1, A1-C2),
 * tra cứu danh mục gói từ vựng có sẵn, cài đặt gói nguyên tử một chạm và chuyển điểm ngữ pháp thành thẻ ôn tập FSRS-6.
 */
public class CurriculumLibraryService {

    public static final List<String> DEFAULT_STARTER_PACK_IDS = List.of(
            "pack_ja_n5_vocab",
            "pack_en_a1_vocab"
    );

    private final OfflineCurriculumDatasetLoader datasetLoader;
    private final CurriculumPackRepository curriculumPackRepository;
    private final DeckRepository deckRepository;
    private final CardService cardService;
    private final DeckJsonImporter deckJsonImporter;
    private final AtomicDeckImporter atomicDeckImporter;
    private final Clock clock;

    private volatile List<GrammarPoint> cachedGrammarPoints;
    private volatile List<CurriculumPack> cachedPacks;
    private final Map<String, List<CurriculumPackCardPreview>> cachedPackCards = new ConcurrentHashMap<>();

    /**
     * Khởi tạo dịch vụ thư viện học liệu ngoại tuyến.
     *
     * @param datasetLoader bộ nạp tài nguyên ngữ pháp và gói bộ thẻ từ classpath
     * @param curriculumPackRepository kho lưu trữ trạng thái cài đặt gói học liệu
     * @param deckRepository kho lưu trữ bộ thẻ để xác minh bộ thẻ tồn tại
     * @param cardService dịch vụ tạo thẻ ngữ pháp từ điểm lý thuyết
     * @param deckJsonImporter bộ phân tích JSON chuẩn DeckExportPackage
     * @param atomicDeckImporter bộ nhập bộ thẻ nguyên tử theo giao dịch SQLite
     * @param clock nguồn thời gian chuẩn
     */
    public CurriculumLibraryService(
            OfflineCurriculumDatasetLoader datasetLoader,
            CurriculumPackRepository curriculumPackRepository,
            DeckRepository deckRepository,
            CardService cardService,
            DeckJsonImporter deckJsonImporter,
            AtomicDeckImporter atomicDeckImporter,
            Clock clock
    ) {
        this.datasetLoader = Objects.requireNonNull(datasetLoader, "datasetLoader must not be null");
        this.curriculumPackRepository = Objects.requireNonNull(curriculumPackRepository, "curriculumPackRepository must not be null");
        this.deckRepository = Objects.requireNonNull(deckRepository, "deckRepository must not be null");
        this.cardService = Objects.requireNonNull(cardService, "cardService must not be null");
        this.deckJsonImporter = Objects.requireNonNull(deckJsonImporter, "deckJsonImporter must not be null");
        this.atomicDeckImporter = Objects.requireNonNull(atomicDeckImporter, "atomicDeckImporter must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * Trạng thái tổng hợp của một gói học liệu có sẵn kèm thông tin đã cài đặt vào bộ thẻ nào.
     *
     * @param pack thông tin siêu dữ liệu gói học liệu
     * @param installed true nếu gói đã được cài đặt và bộ thẻ đích vẫn tồn tại
     * @param installedDeckId mã bộ thẻ tương ứng nếu đã cài đặt (null nếu chưa cài)
     * @param installedVersion phiên bản gói đã cài đặt (null nếu chưa cài)
     * @param installedCardCount số thẻ đã cài đặt thực tế (0 nếu chưa cài)
     */
    public record CurriculumPackStatus(
            CurriculumPack pack,
            boolean installed,
            Long installedDeckId,
            String installedVersion,
            int installedCardCount
    ) {
    }

    /**
     * Kết quả thực thi thao tác cài đặt một gói học liệu vào cơ sở dữ liệu người dùng.
     *
     * @param packId mã gói học liệu
     * @param deckId mã bộ thẻ được tạo hoặc đã ánh xạ sẵn
     * @param importedCards số thẻ mới được thêm vào
     * @param skippedCards số thẻ bị bỏ qua do trùng lặp
     * @param alreadyInstalled true nếu gói đã được cài đặt từ trước và thao tác mang tính lũy đẳng
     */
    public record PackInstallResult(
            String packId,
            long deckId,
            int importedCards,
            int skippedCards,
            boolean alreadyInstalled
    ) {
    }

    /**
     * Bản ghi xem trước một thẻ từ vựng nằm trong gói học liệu có sẵn (phân tích từ DeckJsonImporter).
     *
     * @param term từ vựng chính
     * @param reading cách đọc Hiragana/Katakana hoặc phiên âm IPA
     * @param meaningVi nghĩa tiếng Việt
     * @param meaningEn nghĩa tiếng Anh (có thể rỗng)
     * @param partOfSpeech từ loại
     * @param levelCode mã trình độ ngôn ngữ
     * @param notes ghi chú bổ sung (ví dụ Hán-Việt)
     * @param exampleSentence câu ví dụ minh họa đầu tiên (có thể rỗng)
     * @param exampleTranslationVi bản dịch tiếng Việt của câu ví dụ đầu tiên (có thể rỗng)
     * @param exampleTranslationEn bản dịch tiếng Anh của câu ví dụ đầu tiên (có thể rỗng)
     * @param extraDataJson chuỗi JSON dữ liệu mở rộng để chuyển sang CardEditorDialog
     * @param meanings danh sách nghĩa song ngữ đầy đủ
     * @param examples danh sách câu ví dụ đầy đủ
     */
    public record CurriculumPackCardPreview(
            String term,
            String reading,
            String meaningVi,
            String meaningEn,
            String partOfSpeech,
            String levelCode,
            String notes,
            String exampleSentence,
            String exampleTranslationVi,
            String exampleTranslationEn,
            String extraDataJson,
            List<CardMeaning> meanings,
            List<CardExample> examples
    ) {
        public CurriculumPackCardPreview {
            term = term == null ? "" : term;
            reading = reading == null ? "" : reading;
            meaningVi = meaningVi == null ? "" : meaningVi;
            meaningEn = meaningEn == null ? "" : meaningEn;
            partOfSpeech = partOfSpeech == null ? "" : partOfSpeech;
            levelCode = levelCode == null ? "" : levelCode;
            notes = notes == null ? "" : notes;
            exampleSentence = exampleSentence == null ? "" : exampleSentence;
            exampleTranslationVi = exampleTranslationVi == null ? "" : exampleTranslationVi;
            exampleTranslationEn = exampleTranslationEn == null ? "" : exampleTranslationEn;
            meanings = meanings == null ? List.of() : List.copyOf(meanings);
            examples = examples == null ? List.of() : List.copyOf(examples);
        }
    }

    /**
     * Truy vấn danh sách điểm lý thuyết ngữ pháp có lọc theo ngôn ngữ, trình độ và từ khóa tìm kiếm.
     *
     * @param language ngôn ngữ đích (null để lấy cả JA và EN)
     * @param levelCode mã trình độ như N5..N1 hoặc A1..C2 (null hoặc rỗng để lấy tất cả)
     * @param searchText từ khóa tìm kiếm không phân biệt hoa thường (null hoặc rỗng để không lọc)
     * @return danh sách bất biến các điểm ngữ pháp phù hợp
     */
    public List<GrammarPoint> listGrammarPoints(TargetLanguage language, String levelCode, String searchText) {
        List<GrammarPoint> allPoints = getAllGrammarPoints();
        String normalizedLevel = levelCode == null ? "" : levelCode.trim().toUpperCase(Locale.ROOT);
        String normalizedQuery = searchText == null ? "" : searchText.trim().toLowerCase(Locale.ROOT);

        List<GrammarPoint> filtered = new ArrayList<>();
        for (GrammarPoint point : allPoints) {
            if (language != null && point.language() != language) {
                continue;
            }
            if (!normalizedLevel.isEmpty()
                    && !point.level().code().equalsIgnoreCase(normalizedLevel)) {
                continue;
            }
            if (!normalizedQuery.isEmpty() && !matchesSearch(point, normalizedQuery)) {
                continue;
            }
            filtered.add(point);
        }
        return List.copyOf(filtered);
    }

    /**
     * Đếm số lượng điểm ngữ pháp theo từng trình độ theo đúng thứ tự chuẩn cho một ngôn ngữ đích
     * (N5..N1 cho tiếng Nhật hoặc A1..C2 cho tiếng Anh).
     *
     * @param language ngôn ngữ đích cần thống kê (null để thống kê cả JA và EN)
     * @return ánh xạ bất biến giữ đúng thứ tự trình độ từ mã trình độ sang số lượng điểm ngữ pháp
     */
    public Map<String, Integer> countGrammarPointsByLevel(TargetLanguage language) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        if (language == null || language == TargetLanguage.JA) {
            for (String code : List.of("N5", "N4", "N3", "N2", "N1")) {
                counts.put(code, 0);
            }
        }
        if (language == null || language == TargetLanguage.EN) {
            for (String code : List.of("A1", "A2", "B1", "B2", "C1", "C2")) {
                counts.put(code, 0);
            }
        }

        for (GrammarPoint point : getAllGrammarPoints()) {
            if (language != null && point.language() != language) {
                continue;
            }
            String code = point.level().code();
            counts.merge(code, 1, Integer::sum);
        }
        return Collections.unmodifiableMap(counts);
    }

    /**
     * Tìm kiếm một điểm lý thuyết ngữ pháp theo mã định danh duy nhất.
     *
     * @param grammarId mã điểm ngữ pháp
     * @return điểm ngữ pháp nếu tồn tại
     */
    public Optional<GrammarPoint> findGrammarPointById(String grammarId) {
        if (grammarId == null || grammarId.isBlank()) {
            return Optional.empty();
        }
        String target = grammarId.trim();
        return getAllGrammarPoints().stream()
                .filter(point -> point.id().equals(target))
                .findFirst();
    }

    /**
     * Lấy danh sách gói bộ thẻ có sẵn kèm trạng thái đã cài đặt theo thời gian thực từ SQLite.
     *
     * @param language lọc theo ngôn ngữ đích (null để lấy tất cả)
     * @param levelCode lọc theo trình độ (null hoặc rỗng để lấy tất cả)
     * @return danh sách trạng thái các gói học liệu
     */
    public List<CurriculumPackStatus> listCurriculumPacks(TargetLanguage language, String levelCode) {
        return listCurriculumPacks(language, levelCode, null);
    }

    /**
     * Lấy danh sách gói bộ thẻ có sẵn kèm trạng thái cài đặt, hỗ trợ lọc theo ngôn ngữ, trình độ
     * và từ khóa tìm kiếm (khớp tiêu đề, mô tả, chủ đề hoặc từ vựng bên trong gói).
     *
     * @param language lọc theo ngôn ngữ đích (null để lấy tất cả)
     * @param levelCode lọc theo trình độ (null hoặc rỗng để lấy tất cả)
     * @param searchText từ khóa tìm kiếm tùy chọn (null hoặc rỗng để không lọc)
     * @return danh sách trạng thái các gói học liệu phù hợp
     */
    public List<CurriculumPackStatus> listCurriculumPacks(
            TargetLanguage language,
            String levelCode,
            String searchText
    ) {
        List<CurriculumPack> packs = getAllPacks();
        Map<String, InstalledCurriculumPack> installedByPackId = new HashMap<>();
        for (InstalledCurriculumPack record : curriculumPackRepository.findAll()) {
            installedByPackId.put(record.packId(), record);
        }

        // Thu thập tập mã bộ thẻ hiện có để bảo đảm bản ghi theo dõi không trỏ tới bộ thẻ đã bị xóa
        Map<Long, Deck> existingDecks = new HashMap<>();
        for (Deck deck : deckRepository.findAll()) {
            if (deck.id() != null) {
                existingDecks.put(deck.id(), deck);
            }
        }

        String normalizedLevel = levelCode == null ? "" : levelCode.trim().toUpperCase(Locale.ROOT);
        String normalizedQuery = searchText == null ? "" : searchText.trim().toLowerCase(Locale.ROOT);
        List<CurriculumPackStatus> statuses = new ArrayList<>();
        for (CurriculumPack pack : packs) {
            if (language != null && pack.language() != language) {
                continue;
            }
            if (!normalizedLevel.isEmpty() && !pack.level().code().equalsIgnoreCase(normalizedLevel)) {
                continue;
            }
            if (!normalizedQuery.isEmpty() && !matchesPackSearch(pack, normalizedQuery)) {
                continue;
            }

            InstalledCurriculumPack installed = installedByPackId.get(pack.packId());
            if (installed != null && existingDecks.containsKey(installed.deckId())) {
                statuses.add(new CurriculumPackStatus(
                        pack,
                        true,
                        installed.deckId(),
                        installed.packVersion(),
                        installed.installedCardCount()
                ));
            } else {
                statuses.add(new CurriculumPackStatus(pack, false, null, null, 0));
            }
        }
        return List.copyOf(statuses);
    }

    /**
     * Tìm kiếm siêu dữ liệu một gói học liệu theo mã gói.
     *
     * @param packId mã gói học liệu
     * @return gói học liệu nếu tồn tại
     */
    public Optional<CurriculumPack> findPackById(String packId) {
        if (packId == null || packId.isBlank()) {
            return Optional.empty();
        }
        String normalized = packId.trim();
        return getAllPacks().stream()
                .filter(candidate -> candidate.packId().equals(normalized))
                .findFirst();
    }

    /**
     * Nạp lười và lưu đệm danh sách thẻ xem trước bên trong một gói học liệu bằng bộ phân tích DeckJsonImporter sẵn có.
     *
     * @param packId mã gói học liệu cần xem trước
     * @return danh sách bất biến các thẻ xem trước trong gói
     */
    public List<CurriculumPackCardPreview> loadPackCardsPreview(String packId) {
        if (packId == null || packId.isBlank()) {
            return List.of();
        }
        String normalizedPackId = packId.trim();
        List<CurriculumPackCardPreview> cached = cachedPackCards.get(normalizedPackId);
        if (cached != null) {
            return cached;
        }
        CurriculumPack pack = findPackById(normalizedPackId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown curriculum pack: " + normalizedPackId));

        String packJson = datasetLoader.readPackJson(pack);
        ImportPreviewReport previewReport;
        try {
            previewReport = deckJsonImporter.generatePreviewFromString(packJson, Set.of());
        } catch (IOException exception) {
            throw new IllegalStateException(
                    "Failed to parse bundled curriculum pack preview JSON: " + normalizedPackId, exception);
        }

        List<CurriculumPackCardPreview> previews = new ArrayList<>(previewReport.items().size());
        for (ImportPreviewItem item : previewReport.items()) {
            ImportCandidateCard card = item.card();
            if (card == null || !item.isValid()) {
                continue;
            }
            previews.add(toCardPreview(card, pack.level().code()));
        }
        List<CurriculumPackCardPreview> immutable = List.copyOf(previews);
        cachedPackCards.put(normalizedPackId, immutable);
        return immutable;
    }

    /**
     * Cài đặt nguyên tử một gói học liệu vào cơ sở dữ liệu người dùng.
     * Thao tác hoàn toàn lũy đẳng: nếu gói đã được cài đặt và bộ thẻ đích còn tồn tại,
     * trả về mã bộ thẻ cũ mà không tạo bản sao hay ghi đè thẻ do người dùng chỉnh sửa.
     *
     * @param packId mã gói học liệu cần cài đặt
     * @return kết quả cài đặt bao gồm mã bộ thẻ đích và số thẻ đã nhập
     */
    public PackInstallResult installPack(String packId) {
        if (packId == null || packId.isBlank()) {
            throw new IllegalArgumentException("packId must not be blank");
        }
        String normalizedPackId = packId.trim();
        CurriculumPack pack = getAllPacks().stream()
                .filter(candidate -> candidate.packId().equals(normalizedPackId))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown curriculum pack: " + normalizedPackId));

        // Kiểm tra tính lũy đẳng: nếu gói đã được cài và bộ thẻ vẫn tồn tại thì không nhập trùng
        Optional<InstalledCurriculumPack> existingRecord = curriculumPackRepository.findByPackId(normalizedPackId);
        if (existingRecord.isPresent()) {
            InstalledCurriculumPack installed = existingRecord.get();
            if (deckRepository.findById(installed.deckId()).isPresent()) {
                return new PackInstallResult(
                        normalizedPackId,
                        installed.deckId(),
                        0,
                        0,
                        true
                );
            }
            // Nếu bộ thẻ cũ đã bị người dùng xóa, dọn bản ghi theo dõi cũ để cho phép cài lại sạch sẽ
            curriculumPackRepository.deleteByPackId(normalizedPackId);
        }

        String packJson = datasetLoader.readPackJson(pack);
        ImportPreviewReport previewReport;
        try {
            previewReport = deckJsonImporter.generatePreviewFromString(packJson, Set.of());
        } catch (IOException exception) {
            throw new IllegalStateException("Failed to parse bundled curriculum pack JSON: " + normalizedPackId, exception);
        }

        if (previewReport.hasErrors() || !previewReport.canImport()) {
            throw new IllegalStateException("Bundled curriculum pack failed validation: " + normalizedPackId);
        }

        // Nhập nguyên tử bằng DuplicateStrategy.SKIP, đồng thời khử trùng lặp câu ví dụ song ngữ cho thẻ FSRS
        ImportPreviewReport deduplicatedReport = deduplicateExamplesForImport(previewReport);
        ImportResult importResult = atomicDeckImporter.executeImport(deduplicatedReport, null, DuplicateStrategy.SKIP);
        Instant now = clock.instant();
        curriculumPackRepository.upsert(new InstalledCurriculumPack(
                pack.packId(),
                pack.version(),
                importResult.targetDeckId(),
                importResult.importedCount(),
                now
        ));

        return new PackInstallResult(
                pack.packId(),
                importResult.targetDeckId(),
                importResult.importedCount(),
                importResult.skippedCount(),
                false
        );
    }

    /**
     * Cài đặt bộ đôi gói khởi đầu nhẹ (JA N5 và EN A1) chỉ khi cơ sở dữ liệu hiện tại hoàn toàn chưa có bộ thẻ nào.
     * Phương thức này phải được gọi chủ động từ người dùng hoặc luồng khởi tạo tường minh,
     * không tự động ghi đè cơ sở dữ liệu hiện có.
     *
     * @return danh sách kết quả cài đặt (rỗng nếu người dùng đã có ít nhất một bộ thẻ)
     */
    public List<PackInstallResult> installStarterPackIfEmpty() {
        if (!deckRepository.findAll().isEmpty()) {
            return List.of();
        }
        List<PackInstallResult> results = new ArrayList<>();
        for (String starterPackId : DEFAULT_STARTER_PACK_IDS) {
            results.add(installPack(starterPackId));
        }
        return List.copyOf(results);
    }

    /**
     * Chuyển trực tiếp một điểm lý thuyết ngữ pháp thành thẻ CardType.GRAMMAR trong bộ thẻ mục tiêu
     * kèm đầy đủ công thức, ghi chú sử dụng, nghĩa song ngữ và các câu ví dụ minh họa.
     *
     * @param deckId mã bộ thẻ mục tiêu
     * @param grammarPoint điểm ngữ pháp nguồn
     * @param preferEnglishMeaning true nếu đặt nghĩa chính bằng tiếng Anh, false để ưu tiên tiếng Việt
     * @return thẻ ngữ pháp đã được lưu vào cơ sở dữ liệu với trạng thái FSRS-6 NEW
     */
    public Card createGrammarCardFromPoint(long deckId, GrammarPoint grammarPoint, boolean preferEnglishMeaning) {
        Objects.requireNonNull(grammarPoint, "grammarPoint must not be null");

        String primaryMeaning = preferEnglishMeaning ? grammarPoint.summaryEn() : grammarPoint.summaryVi();
        String explanation = preferEnglishMeaning ? grammarPoint.explanationEn() : grammarPoint.explanationVi();
        String usageNotes = preferEnglishMeaning ? grammarPoint.usageNotesEn() : grammarPoint.usageNotesVi();

        CardExtraData extraData = new CardExtraData(
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                grammarPoint.pattern(),
                usageNotes.isBlank() ? null : usageNotes,
                explanation,
                null
        );

        List<CardMeaning> meanings = List.of(
                new CardMeaning(null, null, DefinitionLanguage.VI, grammarPoint.summaryVi(), 1),
                new CardMeaning(null, null, DefinitionLanguage.EN, grammarPoint.summaryEn(), 2)
        );

        List<CardExample> examples = new ArrayList<>(grammarPoint.examples().size());
        int order = 1;
        for (GrammarExample example : grammarPoint.examples()) {
            String sentenceWithReading = example.reading().isBlank()
                    ? example.sentence()
                    : example.sentence() + " (" + example.reading() + ")";
            String translation = preferEnglishMeaning ? example.meaningEn() : example.meaningVi();
            DefinitionLanguage translationLang = preferEnglishMeaning ? DefinitionLanguage.EN : DefinitionLanguage.VI;
            examples.add(new CardExample(null, null, sentenceWithReading, translation, translationLang, order++));
        }

        String notes = usageNotes.isBlank()
                ? explanation
                : explanation + "\n\n" + usageNotes;

        return cardService.createCard(
                deckId,
                CardType.GRAMMAR,
                grammarPoint.title(),
                grammarPoint.pattern(),
                primaryMeaning,
                "Grammar",
                grammarPoint.level(),
                CardExtraDataCodec.toJson(extraData),
                notes,
                meanings,
                examples
        );
    }

    private List<GrammarPoint> getAllGrammarPoints() {
        List<GrammarPoint> points = cachedGrammarPoints;
        if (points == null) {
            synchronized (this) {
                points = cachedGrammarPoints;
                if (points == null) {
                    points = datasetLoader.loadAllGrammarPoints();
                    cachedGrammarPoints = points;
                }
            }
        }
        return points;
    }

    private List<CurriculumPack> getAllPacks() {
        List<CurriculumPack> packs = cachedPacks;
        if (packs == null) {
            synchronized (this) {
                packs = cachedPacks;
                if (packs == null) {
                    packs = datasetLoader.loadCurriculumPacks();
                    cachedPacks = packs;
                }
            }
        }
        return packs;
    }

    private static boolean matchesSearch(GrammarPoint point, String queryLower) {
        return containsIgnoreCase(point.title(), queryLower)
                || containsIgnoreCase(point.pattern(), queryLower)
                || containsIgnoreCase(point.summaryVi(), queryLower)
                || containsIgnoreCase(point.summaryEn(), queryLower)
                || containsIgnoreCase(point.explanationVi(), queryLower)
                || containsIgnoreCase(point.explanationEn(), queryLower)
                || containsIgnoreCase(point.level().code(), queryLower);
    }

    private static boolean containsIgnoreCase(String value, String queryLower) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(queryLower);
    }

    private boolean matchesPackSearch(CurriculumPack pack, String queryLower) {
        if (containsIgnoreCase(pack.titleVi(), queryLower)
                || containsIgnoreCase(pack.titleEn(), queryLower)
                || containsIgnoreCase(pack.descriptionVi(), queryLower)
                || containsIgnoreCase(pack.descriptionEn(), queryLower)
                || containsIgnoreCase(pack.level().code(), queryLower)
                || containsIgnoreCase(pack.category().name(), queryLower)) {
            return true;
        }
        // Cho phép tìm kiếm cả từ vựng nằm bên trong gói bộ thẻ (đã lưu đệm lười)
        for (CurriculumPackCardPreview card : loadPackCardsPreview(pack.packId())) {
            if (containsIgnoreCase(card.term(), queryLower)
                    || containsIgnoreCase(card.reading(), queryLower)
                    || containsIgnoreCase(card.meaningVi(), queryLower)
                    || containsIgnoreCase(card.meaningEn(), queryLower)) {
                return true;
            }
        }
        return false;
    }

    private static CurriculumPackCardPreview toCardPreview(ImportCandidateCard card, String defaultLevelCode) {
        String meaningVi = "";
        String meaningEn = "";
        for (CardMeaning m : card.meanings()) {
            if (m.languageCode() == DefinitionLanguage.VI && meaningVi.isEmpty()) {
                meaningVi = m.meaning();
            } else if (m.languageCode() == DefinitionLanguage.EN && meaningEn.isEmpty()) {
                meaningEn = m.meaning();
            }
        }
        if (meaningVi.isEmpty()) {
            meaningVi = card.meaning() == null ? "" : card.meaning();
        }
        String exampleSentence = "";
        String exampleTranslationVi = "";
        String exampleTranslationEn = "";
        if (!card.examples().isEmpty()) {
            CardExample firstExample = card.examples().getFirst();
            exampleSentence = firstExample.sentence() == null ? "" : firstExample.sentence();
            for (CardExample ex : card.examples()) {
                if (ex.sentence() == null || !ex.sentence().equals(exampleSentence)) {
                    continue;
                }
                String trans = ex.translation() == null ? "" : ex.translation();
                if (ex.translationLanguage() == DefinitionLanguage.VI && exampleTranslationVi.isEmpty()) {
                    exampleTranslationVi = trans;
                } else if (ex.translationLanguage() == DefinitionLanguage.EN && exampleTranslationEn.isEmpty()) {
                    exampleTranslationEn = trans;
                }
            }
            if (exampleTranslationVi.isEmpty() && firstExample.translationLanguage() != DefinitionLanguage.EN) {
                exampleTranslationVi = firstExample.translation() == null ? "" : firstExample.translation();
            }
        }
        String extraJson = card.extraData() == null ? null : CardExtraDataCodec.toJson(card.extraData());
        String levelCode = card.level() != null ? card.level().code() : defaultLevelCode;
        return new CurriculumPackCardPreview(
                card.term(),
                card.reading(),
                meaningVi,
                meaningEn,
                card.partOfSpeech(),
                levelCode,
                card.notes(),
                exampleSentence,
                exampleTranslationVi,
                exampleTranslationEn,
                extraJson,
                card.meanings(),
                card.examples()
        );
    }

    private static ImportPreviewReport deduplicateExamplesForImport(ImportPreviewReport report) {
        DefinitionLanguage preferredLang = report.candidateDeck() != null
                && report.candidateDeck().definitionLanguage() != null
                ? report.candidateDeck().definitionLanguage()
                : DefinitionLanguage.VI;

        List<ImportPreviewItem> cleanedItems = new ArrayList<>(report.items().size());
        for (ImportPreviewItem item : report.items()) {
            ImportCandidateCard card = item.card();
            if (card == null || card.examples().size() <= 1) {
                cleanedItems.add(item);
                continue;
            }
            // Giữ duy nhất 1 bản dịch ưu tiên cho mỗi câu ví dụ giống nhau khi nhập vào bộ thẻ FSRS
            Map<String, CardExample> uniqueBySentence = new java.util.LinkedHashMap<>();
            for (CardExample ex : card.examples()) {
                String sentenceKey = ex.sentence() == null ? "" : ex.sentence().trim();
                CardExample existing = uniqueBySentence.get(sentenceKey);
                if (existing == null || (ex.translationLanguage() == preferredLang
                        && existing.translationLanguage() != preferredLang)) {
                    uniqueBySentence.put(sentenceKey, ex);
                }
            }
            List<CardExample> reindexed = new ArrayList<>(uniqueBySentence.size());
            int order = 1;
            for (CardExample ex : uniqueBySentence.values()) {
                reindexed.add(new CardExample(
                        ex.id(), ex.cardId(), ex.sentence(), ex.translation(), ex.translationLanguage(), order++));
            }
            ImportCandidateCard cleanedCard = new ImportCandidateCard(
                    card.term(),
                    card.reading(),
                    card.meaning(),
                    card.cardType(),
                    card.level(),
                    card.partOfSpeech(),
                    card.notes(),
                    card.extraData(),
                    card.meanings(),
                    reindexed
            );
            cleanedItems.add(new ImportPreviewItem(item.index(), cleanedCard, item.status(), item.message()));
        }
        return ImportPreviewReport.of(cleanedItems, report.candidateDeck(), report.candidateSettings());
    }
}
